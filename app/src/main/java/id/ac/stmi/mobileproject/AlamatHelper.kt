package id.ac.stmi.mobileproject

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Reverse geocoding: koordinat -> alamat, lewat Mapbox Geocoding API v6.
 * Memakai token publik yang sama dengan peta (res/values/mapbox_access_token.xml).
 *
 * Network berjalan di thread latar; callback selalu dipanggil di thread utama.
 */
object AlamatHelper {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun cari(
        ctx: Context,
        lat: Double,
        lng: Double,
        onHasil: (String) -> Unit,
        onGagal: () -> Unit
    ) {
        val token = ctx.getString(R.string.mapbox_access_token)
        executor.execute {
            val hasil = runCatching { ambil(lat, lng, token) }.getOrNull()
            main.post {
                if (hasil.isNullOrBlank()) onGagal() else onHasil(hasil)
            }
        }
    }

    private fun ambil(lat: Double, lng: Double, token: String): String? {
        val url = URL(
            String.format(
                Locale.US,
                "https://api.mapbox.com/search/geocode/v6/reverse" +
                        "?longitude=%.6f&latitude=%.6f&language=id&access_token=%s",
                lng, lat, token
            )
        )
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            // Fitur pertama adalah yang paling rinci
            val properti = JSONObject(body).optJSONArray("features")
                ?.optJSONObject(0)?.optJSONObject("properties") ?: return null
            return properti.optString("full_address")
                .ifBlank {
                    listOf(properti.optString("name"), properti.optString("place_formatted"))
                        .filter { it.isNotBlank() }.joinToString(", ")
                }
                .removeSuffix(", Indonesia")
                .takeIf { it.isNotBlank() }
        } finally {
            conn.disconnect()
        }
    }
}
