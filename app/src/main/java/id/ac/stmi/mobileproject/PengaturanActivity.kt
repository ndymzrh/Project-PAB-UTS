package id.ac.stmi.mobileproject

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.CompoundButton
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import id.ac.stmi.mobileproject.databinding.ActivityPengaturanBinding

/**
 * Pengaturan notifikasi pelanggan. Pilihan disimpan di users/{uid} (notifStatus, notifPromo,
 * notifServis; kosong dianggap aktif). Worker membaca notifStatus dan notifServis sebelum
 * mengirim push; promo dikirim lewat topik FCM, jadi saklarnya berlangganan atau berhenti dari topik.
 */
class PengaturanActivity : AppCompatActivity() {

    private lateinit var b: ActivityPengaturanBinding
    private val uid get() = FirebaseAuth.getInstance().currentUser?.uid

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityPengaturanBinding.inflate(layoutInflater)
        setContentView(b.root)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        ViewCompat.setOnApplyWindowInsetsListener(b.main) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            b.header.setPadding(
                b.header.paddingLeft, bars.top + (12 * resources.displayMetrics.density).toInt(),
                b.header.paddingRight, b.header.paddingBottom
            )
            insets
        }

        b.btnBack.setOnClickListener { finish() }
        b.btnIzin.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        }
        muat()
    }

    override fun onResume() {
        super.onResume()
        // Kembali dari pengaturan HP: perbarui peringatan izin
        b.cardIzin.isVisible = !NotificationManagerCompat.from(this).areNotificationsEnabled()
    }

    private fun muat() {
        val id = uid ?: return finish()
        FirebaseFirestore.getInstance().collection("users").document(id).get()
            .addOnSuccessListener { d ->
                pasang(b.swStatus, "notifStatus", d.getBoolean("notifStatus") != false)
                pasang(b.swPromo, "notifPromo", d.getBoolean("notifPromo") != false) { aktif ->
                    val topik = FirebaseMessaging.getInstance()
                    if (aktif) topik.subscribeToTopic("promo") else topik.unsubscribeFromTopic("promo")
                }
                pasang(b.swServis, "notifServis", d.getBoolean("notifServis") != false)
            }
            .addOnFailureListener {
                Toast.makeText(this, "Gagal memuat pengaturan. Periksa koneksi Anda.", Toast.LENGTH_SHORT).show()
            }
    }

    /** Isi saklar dari data lalu simpan tiap perubahan. Bila gagal menyimpan, saklar dikembalikan. */
    private fun pasang(
        saklar: CompoundButton, field: String, nilai: Boolean, sesudah: ((Boolean) -> Unit)? = null,
    ) {
        saklar.isChecked = nilai
        saklar.isEnabled = true
        saklar.setOnCheckedChangeListener { tombol, aktif ->
            val id = uid ?: return@setOnCheckedChangeListener
            FirebaseFirestore.getInstance().collection("users").document(id).update(field, aktif)
                .addOnSuccessListener { sesudah?.invoke(aktif) }
                .addOnFailureListener {
                    tombol.setOnCheckedChangeListener(null)
                    tombol.isChecked = !aktif
                    pasang(tombol, field, !aktif, sesudah)
                    Toast.makeText(this, "Gagal menyimpan. Coba lagi.", Toast.LENGTH_SHORT).show()
                }
        }
    }
}
