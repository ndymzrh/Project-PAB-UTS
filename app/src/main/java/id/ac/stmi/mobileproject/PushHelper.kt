package id.ac.stmi.mobileproject

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Push notification status servis.
 *
 * Token perangkat disimpan di users/{uid}/fcmTokens/{token}. Petugas berlangganan topik "staf"
 * (booking baru) dan pelanggan topik "promo" (promo baru). Semua pengiriman lewat server
 * Cloudflare Worker (push-server/worker.js) yang meneruskannya ke FCM.
 */
object PushHelper {

    /** URL Cloudflare Worker. Selama kosong, notifikasi tidak dikirim. */
    const val SERVER_URL = "https://annova-notifikasi.adriyanfrx.workers.dev"

    const val CHANNEL_ID = "status_servis"
    private const val MAKS_PERCOBAAN = 3
    private const val TAG = "PushHelper"
    private const val TOPIK_STAF = "staf"
    private const val TOPIK_STAF_SEMUA = "staf_semua"
    private const val KEY_TOPIK_STAF = "topik_staf"

    /** Harus sama dengan push-server/worker.js (topikBengkel). */
    private fun namaTopikBengkel(workshopId: String) =
        "staf_" + workshopId.replace(Regex("[^A-Za-z0-9_-]"), "_")
    private const val TOPIK_PROMO = "promo"

    fun siapkanChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Status servis", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    /** Android 13 ke atas: minta izin menampilkan notifikasi. */
    fun mintaIzin(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val izin = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(activity, izin) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, arrayOf(izin), 71)
        }
    }

    /** Catat token perangkat ini untuk akun yang sedang login. */
    fun daftarkan(context: Context) {
        siapkanChannel(context)
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { simpanToken(it) }
            .addOnFailureListener { Log.w(TAG, "Gagal mengambil token", it) }
        ikutiTopik(context)
    }

    /** Topik mengikuti role akun yang sedang login. */
    private fun ikutiTopik(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        FirebaseFirestore.getInstance().collection("users").document(uid).get()
            .addOnSuccessListener { dokumen ->
                val role = dokumen.getString("role")?.trim()?.lowercase()
                val staf = role in setOf("petugas", "pemilik") && dokumen.getBoolean("aktif") != false
                val messaging = FirebaseMessaging.getInstance()
                messaging.unsubscribeFromTopic(TOPIK_STAF) // topik lama, sebelum dipisah per bengkel
                // Pemilik menerima booking semua bengkel; petugas hanya bengkelnya
                val topikStaf = when {
                    !staf -> null
                    role == "pemilik" -> TOPIK_STAF_SEMUA
                    else -> dokumen.getString("workshopId").orEmpty().takeIf { it.isNotBlank() }
                        ?.let { namaTopikBengkel(it) }
                }
                val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                val lama = prefs.getString(KEY_TOPIK_STAF, null)
                if (lama != null && lama != topikStaf) messaging.unsubscribeFromTopic(lama)
                if (topikStaf != null) messaging.subscribeToTopic(topikStaf)
                prefs.edit().putString(KEY_TOPIK_STAF, topikStaf).apply()
                val promoAktif = !staf && dokumen.getBoolean("notifPromo") != false
                if (promoAktif) messaging.subscribeToTopic(TOPIK_PROMO) else messaging.unsubscribeFromTopic(TOPIK_PROMO)
            }
    }

    fun simpanToken(token: String) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        tokenRef(uid, token).set(mapOf("diperbarui" to FieldValue.serverTimestamp()))
            .addOnFailureListener { Log.w(TAG, "Gagal menyimpan token", it) }
    }

    /** Panggil SEBELUM signOut(), supaya akun yang keluar tidak lagi menerima notifikasi. */
    fun lepaskan() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val messaging = FirebaseMessaging.getInstance()
        messaging.unsubscribeFromTopic(TOPIK_STAF)
        messaging.unsubscribeFromTopic(TOPIK_STAF_SEMUA)
        messaging.unsubscribeFromTopic(TOPIK_PROMO)
        messaging.token.addOnSuccessListener { token ->
            // Kalau sudah signOut, penghapusan dokumen ditolak rules; deleteToken() tetap berlaku.
            tokenRef(uid, token).delete()
            messaging.deleteToken()
        }
    }

    private fun tokenRef(uid: String, token: String) =
        FirebaseFirestore.getInstance()
            .collection("users").document(uid)
            .collection("fcmTokens").document(token)

    /** Petugas mengubah status booking: kabari pelanggannya. */
    fun kirimStatus(bookingId: String) = kirim(JSONObject().put("bookingId", bookingId))

    /** Pelanggan membuat booking: kabari petugas. */
    fun kirimBookingBaru(bookingId: String) =
        kirim(JSONObject().put("bookingId", bookingId).put("baru", true))

    /** Petugas menambah promo: kabari pelanggan. */
    fun kirimPromo(promoId: String) = kirim(JSONObject().put("promoId", promoId))

    private fun kirim(permintaan: JSONObject) {
        if (SERVER_URL.isBlank()) return
        val user = FirebaseAuth.getInstance().currentUser ?: return
        user.getIdToken(false).addOnSuccessListener { hasil ->
            val idToken = hasil.token ?: return@addOnSuccessListener
            thread {
                // Gangguan jaringan sesaat dicoba ulang. Kalau tetap gagal, perubahan status
                // tidak dibatalkan; cukup dicatat.
                for (percobaan in 1..MAKS_PERCOBAAN) {
                    val berhasil = runCatching { panggilServer(idToken, permintaan) }
                        .onFailure { Log.w(TAG, "Percobaan $percobaan gagal menghubungi server", it) }
                        .isSuccess
                    if (berhasil) break
                    if (percobaan < MAKS_PERCOBAAN) Thread.sleep(3_000L * percobaan)
                }
            }
        }
    }

    private fun panggilServer(idToken: String, permintaan: JSONObject) {
        val koneksi = URL(SERVER_URL).openConnection() as HttpURLConnection
        try {
            koneksi.requestMethod = "POST"
            koneksi.connectTimeout = 10_000
            koneksi.readTimeout = 10_000
            koneksi.doOutput = true
            koneksi.setRequestProperty("Authorization", "Bearer $idToken")
            koneksi.setRequestProperty("Content-Type", "application/json")
            koneksi.outputStream.use { it.write(permintaan.toString().toByteArray()) }
            Log.i(TAG, "Server notifikasi membalas ${koneksi.responseCode}")
        } finally {
            koneksi.disconnect()
        }
    }
}
