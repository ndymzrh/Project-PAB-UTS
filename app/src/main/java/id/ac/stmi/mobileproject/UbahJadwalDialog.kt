package id.ac.stmi.mobileproject

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Dialog memilih tanggal dan jam baru untuk booking. Jam yang sudah lewat, penuh, atau sama
 * dengan jadwal sekarang tidak bisa dipilih. [onSimpan] dipanggil dengan (tanggal, jam).
 */
fun AppCompatActivity.tampilkanUbahJadwal(booking: BookingRecord, onSimpan: (String, String) -> Unit) {
    val tampilan = layoutInflater.inflate(R.layout.dialog_ubah_jadwal, null)
    val kalender = tampilan.findViewById<InlineCalendarView>(R.id.calendarView)
    val grup = tampilan.findViewById<ChipGroup>(R.id.chipGroupJam)
    tampilan.findViewById<android.widget.TextView>(R.id.tvInfoJadwal).text =
        "Jadwal sekarang: ${booking.scheduleText}"

    val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    var tanggal: String? = null
    var jam: String? = null
    var terisi: Map<String, Int> = emptyMap()
    var pantau: ListenerRegistration? = null
    val chips = linkedMapOf<String, Chip>()

    fun segarkan() {
        val sekarang = Calendar.getInstance()
        val hariIni = format.format(sekarang.time) == tanggal
        val menitSekarang = sekarang.get(Calendar.HOUR_OF_DAY) * 60 + sekarang.get(Calendar.MINUTE)
        chips.forEach { (j, chip) ->
            val menit = j.substring(0, 2).toInt() * 60 + j.substring(3).toInt()
            val lewat = hariIni && menit <= menitSekarang
            val sama = tanggal == booking.bookingDate && j == booking.bookingTime
            val tidakTersedia = lewat || sama || SlotRepository.penuh(terisi[j] ?: 0)
            chip.isEnabled = !tidakTersedia
            if (tidakTersedia && chip.isChecked) {
                grup.clearCheck()
                jam = null
            }
        }
    }

    SlotRepository.JAM_KEDATANGAN.forEach { j ->
        val chip = buatChipJam(j) { jam = j }
        chips[j] = chip
        grup.addView(chip)
    }

    kalender.onDateSelected = { iso ->
        tanggal = iso
        pantau?.remove()
        terisi = emptyMap()
        pantau = SlotRepository.listenHari(booking.workshopId, iso) {
            terisi = it
            segarkan()
        }
        segarkan()
    }

    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle("Ubah jadwal")
        .setView(tampilan)
        .setPositiveButton("Simpan", null)
        .setNegativeButton("Batal", null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val t = tanggal
            val j = jam
            if (t == null || j == null) {
                Toast.makeText(this, "Pilih tanggal dan jam baru dulu", Toast.LENGTH_SHORT).show()
            } else {
                dialog.dismiss()
                onSimpan(t, j)
            }
        }
    }
    dialog.setOnDismissListener { pantau?.remove() }
    dialog.show()
}
