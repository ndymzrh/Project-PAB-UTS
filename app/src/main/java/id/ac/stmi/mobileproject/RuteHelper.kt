package id.ac.stmi.mobileproject

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.mapbox.geojson.Point
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Rute berkendara hasil Mapbox Directions. */
data class Rute(val titik: List<Point>, val meter: Double, val detik: Double) {
    /** Contoh: "2,4 km \u00b7 8 menit". */
    fun ringkas(): String {
        val jarak = if (meter < 1000) "${meter.roundToInt()} m"
        else String.format(Locale("id", "ID"), "%.1f km", meter / 1000)
        val menit = (detik / 60).roundToInt().coerceAtLeast(1)
        val waktu = if (menit < 60) "$menit menit" else "${menit / 60} jam ${menit % 60} menit"
        return "$jarak \u00b7 $waktu"
    }
}

/**
 * Meminta rute mobil (memperhitungkan lalu lintas) ke Mapbox Directions API v5.
 * Network berjalan di thread latar; callback selalu dipanggil di thread utama.
 */
object RuteHelper {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun cari(ctx: Context, asal: Point, tujuan: Point, onHasil: (Rute) -> Unit, onGagal: () -> Unit) {
        val token = ctx.getString(R.string.mapbox_access_token)
        executor.execute {
            val hasil = runCatching { ambil(asal, tujuan, token) }.getOrNull()
            main.post { if (hasil == null) onGagal() else onHasil(hasil) }
        }
    }

    private fun ambil(asal: Point, tujuan: Point, token: String): Rute? {
        val url = URL(
            String.format(
                Locale.US,
                "https://api.mapbox.com/directions/v5/mapbox/driving-traffic/" +
                        "%.6f,%.6f;%.6f,%.6f?geometries=geojson&overview=full&access_token=%s",
                asal.longitude(), asal.latitude(), tujuan.longitude(), tujuan.latitude(), token
            )
        )
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val rute = JSONObject(body).optJSONArray("routes")?.optJSONObject(0) ?: return null
            val koordinat = rute.getJSONObject("geometry").getJSONArray("coordinates")
            val titik = List(koordinat.length()) {
                val pasangan = koordinat.getJSONArray(it)
                Point.fromLngLat(pasangan.getDouble(0), pasangan.getDouble(1))
            }
            return Rute(titik, rute.getDouble("distance"), rute.getDouble("duration"))
        } finally {
            conn.disconnect()
        }
    }
}
