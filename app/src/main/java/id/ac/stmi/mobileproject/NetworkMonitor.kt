package id.ac.stmi.mobileproject

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Memberi tahu pengguna saat koneksi internet hilang atau kembali. Firestore tetap menampilkan
 * data tersimpan saat offline tanpa galat, jadi tanpa ini layar terlihat normal padahal datanya
 * bisa usang dan perubahan baru tertahan.
 */
object NetworkMonitor {
    private val main = Handler(Looper.getMainLooper())
    private var terpasang = false
    private var sempatOffline = false

    fun mulai(context: Context) {
        if (terpasang) return
        val app = context.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        terpasang = true
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    sempatOffline = true
                    tampilkan(app, "Tidak ada koneksi internet. Data mungkin belum terbaru.", Toast.LENGTH_LONG)
                }

                override fun onAvailable(network: Network) {
                    if (!sempatOffline) return
                    sempatOffline = false
                    tampilkan(app, "Koneksi kembali.", Toast.LENGTH_SHORT)
                }
            })
        }
    }

    private fun tampilkan(context: Context, pesan: String, lama: Int) {
        main.post { Toast.makeText(context, pesan, lama).show() }
    }

    fun tersambung(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}
