package id.ac.stmi.mobileproject

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** Nomor WhatsApp customer care. Format internasional, TANPA "+" dan TANPA 0 di depan. */
const val CS_WHATSAPP_NUMBER = "6285156210062"

/** Membuka chat WhatsApp customer care dengan pesan yang sudah terisi. */
fun Context.bukaWhatsAppCS(pesan: String) {
    val url = "https://wa.me/$CS_WHATSAPP_NUMBER?text=${Uri.encode(pesan)}"
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, "WhatsApp atau browser tidak ditemukan", Toast.LENGTH_SHORT).show()
    }
}
