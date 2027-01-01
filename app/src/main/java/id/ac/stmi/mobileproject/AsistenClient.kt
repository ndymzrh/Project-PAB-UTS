package id.ac.stmi.mobileproject

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Satu gelembung di layar obrolan.
 * [ikutKonteks] true hanya untuk pertanyaan pengguna dan jawaban asli asisten; sapaan awal,
 * indikator mengetik, dan pesan galat tidak dikirim ulang ke server.
 */
data class PesanChat(
    val id: Long,
    val dariPengguna: Boolean,
    val teks: String,
    val memuat: Boolean = false,
    val tawarkanCs: Boolean = false,
    val ikutKonteks: Boolean = false,
)

sealed interface HasilAsisten {
    data class Jawaban(val teks: String) : HasilAsisten
    data class Gagal(val pesan: String) : HasilAsisten
}

/** Batas yang sama dengan worker (MAKS_PESAN dan MAKS_HURUF di push-server/worker.js). */
const val CHAT_MAKS_PESAN = 10
const val CHAT_MAKS_HURUF = 500

/** Pesan yang dikirim ke server: hanya yang ikut konteks, paling baru [CHAT_MAKS_PESAN], teks dipotong. */
fun riwayatUntukServer(semua: List<PesanChat>): List<Pair<Boolean, String>> =
    semua.filter { it.ikutKonteks }
        .takeLast(CHAT_MAKS_PESAN)
        .map { it.dariPengguna to it.teks.trim().take(CHAT_MAKS_HURUF) }

/**
 * Bicara dengan endpoint /chat di Cloudflare Worker. Kunci Gemini ada di Worker, bukan di aplikasi;
 * aplikasi hanya mengirim token login Firebase.
 */
object AsistenClient {

    private const val TAG = "AsistenClient"
    private val utama = Handler(Looper.getMainLooper())

    /** [selesai] selalu dipanggil di thread utama. */
    fun tanya(riwayat: List<Pair<Boolean, String>>, selesai: (HasilAsisten) -> Unit) {
        fun lapor(hasil: HasilAsisten) { utama.post { selesai(hasil) } }

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            lapor(HasilAsisten.Gagal("Silakan masuk dulu untuk memakai asisten."))
            return
        }
        user.getIdToken(false)
            .addOnFailureListener { lapor(HasilAsisten.Gagal(PESAN_JARINGAN)) }
            .addOnSuccessListener { hasil ->
                val token = hasil.token
                if (token == null) {
                    lapor(HasilAsisten.Gagal("Sesi tidak valid, silakan masuk lagi."))
                    return@addOnSuccessListener
                }
                thread {
                    lapor(runCatching { panggil(token, riwayat) }.getOrElse {
                        Log.w(TAG, "Gagal menghubungi asisten", it)
                        HasilAsisten.Gagal(PESAN_JARINGAN)
                    })
                }
            }
    }

    private const val PESAN_JARINGAN = "Tidak bisa terhubung ke asisten. Periksa koneksi internet Anda."

    @Throws(IOException::class)
    private fun panggil(idToken: String, riwayat: List<Pair<Boolean, String>>): HasilAsisten {
        val isi = JSONObject().put("pesan", JSONArray().also { larik ->
            riwayat.forEach { (pengguna, teks) ->
                larik.put(JSONObject().put("peran", if (pengguna) "user" else "model").put("teks", teks))
            }
        })
        val koneksi = URL(PushHelper.SERVER_URL.trimEnd('/') + "/chat").openConnection() as HttpURLConnection
        try {
            koneksi.requestMethod = "POST"
            koneksi.connectTimeout = 10_000
            koneksi.readTimeout = 30_000
            koneksi.doOutput = true
            koneksi.setRequestProperty("Authorization", "Bearer $idToken")
            koneksi.setRequestProperty("Content-Type", "application/json")
            koneksi.outputStream.use { it.write(isi.toString().toByteArray()) }

            val kode = koneksi.responseCode
            val badan = (if (kode in 200..299) koneksi.inputStream else koneksi.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(badan) }.getOrNull()
            if (kode in 200..299) {
                val jawaban = json?.optString("jawaban").orEmpty().trim()
                return if (jawaban.isNotEmpty()) HasilAsisten.Jawaban(jawaban)
                else HasilAsisten.Gagal("Asisten tidak memberi jawaban. Coba tanyakan dengan kalimat lain.")
            }
            Log.w(TAG, "Server membalas $kode")
            return HasilAsisten.Gagal(
                when (kode) {
                    401 -> "Sesi Anda berakhir. Silakan masuk lagi."
                    429 -> json?.optString("pesan").orEmpty()
                        .ifBlank { "Terlalu banyak pertanyaan, coba lagi nanti." }
                    503 -> "Asisten belum aktif. Silakan hubungi CS."
                    else -> "Asisten sedang tidak tersedia. Silakan coba lagi atau hubungi CS."
                }
            )
        } finally {
            koneksi.disconnect()
        }
    }
}
