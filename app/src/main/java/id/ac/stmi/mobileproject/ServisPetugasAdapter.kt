package id.ac.stmi.mobileproject

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import id.ac.stmi.mobileproject.databinding.ItemServisPetugasBinding

class ServisPetugasAdapter(
    private val sedangDiproses: Set<String>,
    private val onAksi: (BookingRecord) -> Unit
) : ListAdapter<BookingRecord, ServisPetugasAdapter.VH>(Diff) {

    /** Hanya petugas yang boleh mengubah status; pemilik hanya melihat. */
    var bolehAksi = false

    class VH(val b: ItemServisPetugasBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemServisPetugasBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) = with(holder.b) {
        val booking = getItem(position)
        tvKendaraan.text = listOf(booking.vehicleName, booking.plateNumber)
            .filter { it.isNotBlank() }
            .joinToString(" - ")
        tvLayanan.text = booking.serviceNames
        tvJadwal.text = booking.scheduleText
        tvPelanggan.text = listOf(
            booking.customerName.ifBlank { "Customer" },
            booking.technicianName.takeIf { it.isNotBlank() }?.let { "Teknisi: $it" }.orEmpty()
        ).filter { it.isNotEmpty() }.joinToString(" • ")

        val aksi = when (booking.status) {
            BookingStatus.DIKONFIRMASI -> "Mulai Servis"
            BookingStatus.SEDANG_DISERVIS -> "Selesaikan"
            else -> null
        }
        btnAksi.isVisible = bolehAksi && aksi != null
        btnAksi.text = aksi
        btnAksi.isEnabled = booking.id !in sedangDiproses
        btnAksi.setOnClickListener { onAksi(booking) }
    }

    private object Diff : DiffUtil.ItemCallback<BookingRecord>() {
        override fun areItemsTheSame(oldItem: BookingRecord, newItem: BookingRecord) =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: BookingRecord, newItem: BookingRecord) =
            oldItem == newItem
    }
}
