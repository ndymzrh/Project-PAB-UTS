package id.ac.stmi.mobileproject

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Potongan peta kecil di sekitar titik bengkel (Mapbox Static Images API), untuk kotak gambar
 * di daftar bengkel. Hasil disimpan di memori supaya menggulir daftar tidak mengunduh ulang.
 */
object PetaStatis {
    private val cache = object : LruCache<String, Bitmap>(24) {}
    private val kerja = Executors.newFixedThreadPool(2)
    private val utama = Handler(Looper.getMainLooper())

    /** [onSiap] dipanggil di thread utama; tidak dipanggil bila unduhan gagal (penanda pin tetap tampil). */
    fun muat(context: Context, lat: Double, lng: Double, px: Int, gelap: Boolean, onSiap: (Bitmap) -> Unit) {
        val kunci = "%.5f,%.5f,%d,%b".format(lat, lng, px, gelap)
        cache.get(kunci)?.let { onSiap(it); return }
        val token = context.applicationContext.getString(R.string.mapbox_access_token)
        val gaya = if (gelap) "dark-v11" else "streets-v12"
        // Tanpa pin bawaan Mapbox: pin aplikasi digambar di atas gambar oleh layout
        val alamat = "https://api.mapbox.com/styles/v1/mapbox/$gaya/static/" +
            "${"%.6f".format(java.util.Locale.US, lng)},${"%.6f".format(java.util.Locale.US, lat)},15.2,0/" +
            "${px}x$px@2x?logo=false&attribution=false&access_token=$token"
        kerja.execute {
            val bmp = try {
                val k = URL(alamat).openConnection() as HttpURLConnection
                k.connectTimeout = 8000
                k.readTimeout = 8000
                try {
                    if (k.responseCode == HttpURLConnection.HTTP_OK) BitmapFactory.decodeStream(k.inputStream) else null
                } finally {
                    k.disconnect()
                }
            } catch (_: Exception) {
                null
            }
            if (bmp != null) {
                cache.put(kunci, bmp)
                utama.post { onSiap(bmp) }
            }
        }
    }
}
