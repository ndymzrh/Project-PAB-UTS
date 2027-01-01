package id.ac.stmi.mobileproject

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityKelolaServisBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Kelola servis: mobil yang sedang ditangani bengkel (antre, dikerjakan, selesai hari ini).
 * Petugas bisa memajukan statusnya; pemilik hanya melihat.
 */
class KelolaServisFragment : Fragment() {

    private var _binding: ActivityKelolaServisBinding? = null
    private val binding get() = _binding!!
    private val auth by lazy { FirebaseAuth.getInstance() }
    private var listener: ListenerRegistration? = null
    private var teknisiListener: ListenerRegistration? = null
    private var teknisi: List<Teknisi> = emptyList()
    private val updatingIds = mutableSetOf<String>()
    private val adapter = ServisPetugasAdapter(updatingIds) { aksi(it) }
    private val listEntrance by lazy { ListEntrance(binding.rvServis) }
    private var dialog: AlertDialog? = null

    private var semua: List<BookingRecord> = emptyList()
    private var dataDimuat = false
    private var gagalMemuat = false

    /** null sampai data pertama datang, lalu dipilih otomatis. */
    private var filter: Filter? = null

    private enum class Filter(val label: String, val teksKosong: String) {
        ANTRE("Antre", "Belum ada mobil yang antre"),
        DIKERJAKAN("Dikerjakan", "Belum ada mobil yang dikerjakan"),
        SELESAI("Selesai hari ini", "Belum ada mobil yang selesai hari ini")
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = ActivityKelolaServisBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val headerTop = binding.header.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.header.updatePadding(top = headerTop + bars.top)
            insets
        }
        ViewCompat.requestApplyInsets(binding.main)

        binding.btnBack.setOnClickListener {
            // Di tab utama kembali ke Beranda; di halaman dari "Lihat semua" menutup halaman
            activity?.onBackPressedDispatcher?.onBackPressed()
        }
        binding.rvServis.layoutManager = LinearLayoutManager(requireContext())
        binding.rvServis.adapter = adapter

        binding.chipAntre.setOnClickListener { pilihFilter(Filter.ANTRE) }
        binding.chipDikerjakan.setOnClickListener { pilihFilter(Filter.DIKERJAKAN) }
        binding.chipSelesai.setOnClickListener { pilihFilter(Filter.SELESAI) }
    }

    override fun onStart() {
        super.onStart()
        val uid = auth.currentUser?.uid
        if (uid == null) {
            startActivity(Intent(requireContext(), LoginActivity::class.java))
            requireActivity().finish()
            return
        }

        FirebaseFirestore.getInstance().collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                if (_binding == null) return@addOnSuccessListener
                adapter.bolehAksi = doc.getString("role") == "petugas"
                adapter.notifyDataSetChanged()
            }
        listenBookings()
        teknisiListener = TeknisiRepository.listen(
            onResult = { teknisi = it },
            onError = { toast("Gagal memuat teknisi: ${it.message}") }
        )
    }

    override fun onStop() {
        listener?.remove()
        listener = null
        teknisiListener?.remove()
        teknisiListener = null
        super.onStop()
    }

    override fun onDestroyView() {
        dialog?.dismiss()
        _binding = null
        super.onDestroyView()
    }

    private fun listenBookings() {
        binding.progress.isVisible = true
        listener?.remove()
        listener = BookingRepository.listenAllBookings(
            onResult = { bookings ->
                if (_binding == null) return@listenAllBookings
                semua = bookings
                dataDimuat = true
                gagalMemuat = false
                binding.progress.isVisible = updatingIds.isNotEmpty()
                tampilkan()
            },
            onError = {
                if (_binding == null) return@listenAllBookings
                gagalMemuat = true
                binding.progress.isVisible = false
                tampilkan()
                toast("Gagal memuat data servis: ${it.message}", panjang = true)
            }
        )
    }

    private fun pilihFilter(baru: Filter) {
        if (filter == baru) return
        val arah = if (baru.ordinal >= (filter?.ordinal ?: 0)) 1 else -1
        filter = baru
        listEntrance.replayOnNextData(arah)
        tampilkan { binding.rvServis.scrollToPosition(0) }
    }

    private fun daftar(jenis: Filter): List<BookingRecord> = when (jenis) {
        // Jadwal disimpan "yyyy-MM-dd" dan "HH:mm", jadi urutan teks = urutan waktu
        Filter.ANTRE -> semua.filter { it.status == BookingStatus.DIKONFIRMASI }
            .sortedBy { it.scheduleText }
        Filter.DIKERJAKAN -> semua.filter { it.status == BookingStatus.SEDANG_DISERVIS }
            .sortedBy { it.scheduleText }
        Filter.SELESAI -> semua.filter { it.status == BookingStatus.SELESAI && selesaiHariIni(it) }
            .sortedByDescending { it.completedAt?.toDate()?.time ?: 0L }
    }

    private fun selesaiHariIni(booking: BookingRecord): Boolean {
        val selesai = booking.completedAt?.toDate() ?: return false
        val hari = SimpleDateFormat("yyyyMMdd", Locale.US)
        return hari.format(selesai) == hari.format(Date())
    }

    private fun tampilkan(setelahTampil: () -> Unit = {}) {
        if (dataDimuat && filter == null) {
            filter = if (daftar(Filter.DIKERJAKAN).isNotEmpty()) Filter.DIKERJAKAN else Filter.ANTRE
        }
        val aktif = filter ?: Filter.DIKERJAKAN

        listOf(
            binding.chipAntre to Filter.ANTRE,
            binding.chipDikerjakan to Filter.DIKERJAKAN,
            binding.chipSelesai to Filter.SELESAI
        ).forEach { (chip, jenis) ->
            chip.text = if (dataDimuat) "${jenis.label} (${daftar(jenis).size})" else jenis.label
            aturChip(chip, jenis == aktif)
        }

        val hasil = if (dataDimuat) daftar(aktif) else emptyList()
        adapter.submitList(hasil) {
            listEntrance.onDataShown(hasil.isNotEmpty())
            setelahTampil()
        }

        binding.tvTotal.text = "${hasil.size} mobil ditampilkan"
        binding.tvEmpty.text = if (gagalMemuat) "Gagal memuat data servis" else aktif.teksKosong
        binding.tvEmpty.isVisible = hasil.isEmpty() && (dataDimuat || gagalMemuat)
        binding.rvServis.isVisible = hasil.isNotEmpty()
    }

    private fun aturChip(chip: TextView, aktif: Boolean) {
        if (aktif) {
            chip.background = null // pil yang bergeser (PenggeserChip) menjadi latarnya
            PenggeserChip.pilih(chip)
        } else {
            chip.setBackgroundResource(R.drawable.bg_chip_garis)
        }
        chip.setTextColor(
            ContextCompat.getColor(requireContext(), if (aktif) android.R.color.white else R.color.bk_text_secondary)
        )
    }

    private fun aksi(booking: BookingRecord) {
        when (booking.status) {
            BookingStatus.DIKONFIRMASI -> mintaTeknisi(booking)
            BookingStatus.SEDANG_DISERVIS -> mintaSelesaikan(booking)
            else -> Unit
        }
    }

    /** Servis baru bisa dimulai setelah memilih teknisi yang sedang kosong di bengkel itu. */
    private fun mintaTeknisi(booking: BookingRecord) {
        if (dialog?.isShowing == true) return
        val pilihan = TeknisiRepository.tersediaUntuk(booking, teknisi, semua)
        if (pilihan.isEmpty()) {
            dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Tidak ada teknisi tersedia")
                .setMessage("Semua teknisi di ${booking.workshopName} sedang bertugas atau belum didaftarkan.")
                .setPositiveButton("Kelola Teknisi") { _, _ ->
                    startActivity(Intent(requireContext(), KelolaTeknisiActivity::class.java))
                }
                .setNegativeButton("Tutup", null)
                .show()
            return
        }
        var posisi = pilihan.indexOfFirst { it.id == booking.technicianId }.coerceAtLeast(0)
        dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Pilih teknisi")
            .setSingleChoiceItems(pilihan.map { it.nama }.toTypedArray(), posisi) { _, i -> posisi = i }
            .setPositiveButton("Mulai Servis") { _, _ ->
                ubahStatus(booking, BookingStatus.SEDANG_DISERVIS, pilihan[posisi])
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Selesai menambah points dan tidak bisa dibatalkan, jadi dikonfirmasi dulu. */
    private fun mintaSelesaikan(booking: BookingRecord) {
        if (dialog?.isShowing == true) return
        val nama = booking.customerName.ifBlank { "customer" }
        dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Selesaikan servis?")
            .setMessage(
                "Points ${booking.estimatedPointsText} akan langsung ditambahkan ke $nama " +
                        "dan status tidak bisa diubah lagi."
            )
            .setPositiveButton("Ya") { _, _ -> ubahStatus(booking, BookingStatus.SELESAI) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun ubahStatus(booking: BookingRecord, status: BookingStatus, teknisi: Teknisi? = null) {
        if (!updatingIds.add(booking.id)) return

        binding.progress.isVisible = true
        adapter.notifyDataSetChanged() // tombol kartu ini dinonaktifkan
        BookingRepository.updateStatus(
            bookingId = booking.id,
            status = status,
            teknisi = teknisi,
            onSuccess = {
                selesaiDiproses(booking.id)
                toast(
                    if (status == BookingStatus.SELESAI) "Servis selesai, points customer ditambahkan"
                    else "Servis dimulai"
                )
            },
            onError = { error ->
                selesaiDiproses(booking.id)
                toast(error.message ?: "Gagal memperbarui status", panjang = true)
            }
        )
    }

    private fun selesaiDiproses(bookingId: String) {
        updatingIds.remove(bookingId)
        if (_binding == null) return
        binding.progress.isVisible = updatingIds.isNotEmpty()
        adapter.notifyDataSetChanged()
    }

    private fun toast(message: String, panjang: Boolean = false) =
        Toast.makeText(requireContext(), message, if (panjang) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}
