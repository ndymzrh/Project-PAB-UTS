package id.ac.stmi.mobileproject

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

/**
 * Kuota booking per bengkel, tanggal, dan jam. Satu dokumen `slots/{bengkel}_{tanggal}_{jam}`
 * menyimpan jumlah booking aktif (`terisi`). Angkanya dinaikkan saat booking dibuat atau dijadwal
 * ulang, dan diturunkan saat booking dibatalkan atau ditolak, semuanya dalam transaksi yang sama
 * dengan booking-nya. Batas [KAPASITAS] juga dijaga di firestore.rules.
 */
object SlotRepository {
    const val COLLECTION = "slots"

    /** Booking aktif maksimum dalam satu jam di satu bengkel. Samakan dengan firestore.rules. */
    const val KAPASITAS = 3

    val JAM_KEDATANGAN = listOf("08:00", "09:00", "10:00", "11:00", "13:00", "14:00", "15:00", "16:00")

    fun idSlot(workshopId: String, tanggal: String, jam: String): String =
        "${workshopId}_${tanggal}_${jam.replace(":", "")}"

    fun penuh(terisi: Int): Boolean = terisi >= KAPASITAS

    /** Jumlah terisi per jam untuk satu bengkel dan tanggal, diperbarui realtime. */
    fun listenHari(
        workshopId: String,
        tanggal: String,
        onResult: (Map<String, Int>) -> Unit
    ): ListenerRegistration =
        FirebaseFirestore.getInstance().collection(COLLECTION)
            .whereEqualTo("workshopId", workshopId)
            .whereEqualTo("tanggal", tanggal)
            .addSnapshotListener { snapshot, error ->
                // Gagal memuat kuota tidak menghalangi booking: kuota tetap diperiksa saat menyimpan
                if (error != null || FirebaseAuth.getInstance().currentUser == null) return@addSnapshotListener
                val peta = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    val jam = doc.getString("jam") ?: return@mapNotNull null
                    jam to (doc.getLong("terisi") ?: 0L).toInt()
                }.toMap()
                onResult(peta)
            }
}

/** Chip pilihan jam dengan warna yang sama di layar booking dan dialog ubah jadwal. */
fun Context.buatChipJam(jam: String, onDipilih: () -> Unit): Chip {
    val primary = ContextCompat.getColor(this, R.color.bk_primary)
    val abu = ContextCompat.getColor(this, R.color.bk_text_secondary)
    val states = arrayOf(
        intArrayOf(-android.R.attr.state_enabled),
        intArrayOf(android.R.attr.state_checked),
        intArrayOf()
    )
    val warnaLatar = ColorStateList(
        states,
        intArrayOf(
            ContextCompat.getColor(this, R.color.bk_track_bg),
            primary,
            ContextCompat.getColor(this, R.color.bk_surface)
        )
    )
    val warnaGaris = ColorStateList(
        states,
        intArrayOf(ContextCompat.getColor(this, R.color.bk_stroke_soft), primary, primary)
    )
    val warnaTeks = ColorStateList(
        states,
        intArrayOf(abu, Color.WHITE, ContextCompat.getColor(this, R.color.bk_primary_text))
    )
    return Chip(this).apply {
        id = View.generateViewId()
        text = jam
        isCheckable = true
        isCheckedIconVisible = false
        chipBackgroundColor = warnaLatar
        chipStrokeColor = warnaGaris
        chipStrokeWidth = resources.displayMetrics.density
        setTextColor(warnaTeks)
        setOnCheckedChangeListener { _, checked -> if (checked) onDipilih() }
    }
}
