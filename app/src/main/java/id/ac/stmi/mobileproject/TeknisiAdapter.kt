package id.ac.stmi.mobileproject

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import id.ac.stmi.mobileproject.databinding.ItemTeknisiBinding

class TeknisiAdapter(
    private val onClick: (Teknisi) -> Unit
) : RecyclerView.Adapter<TeknisiAdapter.ViewHolder>() {

    private var daftar: List<Teknisi> = emptyList()
    private var tugas: Map<String, BookingRecord> = emptyMap()

    class ViewHolder(val binding: ItemTeknisiBinding) : RecyclerView.ViewHolder(binding.root)

    fun tampilkan(teknisi: List<Teknisi>, tugasBerjalan: Map<String, BookingRecord>) {
        daftar = teknisi
        tugas = tugasBerjalan
        notifyDataSetChanged()
    }

    override fun getItemCount() = daftar.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
        ItemTeknisiBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val t = daftar[position]
        val booking = tugas[t.id]
        with(holder.binding) {
            tvNama.text = t.nama
            tvInfo.text = listOf(t.keahlian, t.noHp).filter { it.isNotBlank() }.joinToString(" • ")
            tvInfo.isVisible = tvInfo.text.isNotEmpty()
            tvBengkel.text = t.workshopName
            tvTugas.isVisible = booking != null
            tvTugas.text = booking?.let { "Mengerjakan ${it.vehicleName} - ${it.plateNumber}" }
            val (label, warna) = when {
                booking != null -> "Bertugas" to R.color.bk_accent
                !t.aktif -> "Nonaktif" to R.color.bk_text_secondary
                else -> "Tersedia" to R.color.bk_primary
            }
            tvStatus.text = label
            tvStatus.setTextColor(ContextCompat.getColor(root.context, warna))
            root.setOnClickListener { onClick(t) }
        }
    }
}
