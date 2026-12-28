package id.ac.stmi.mobileproject

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityKelolaTeknisiBinding
import id.ac.stmi.mobileproject.databinding.DialogFormTeknisiBinding

/** Kelola teknisi: daftar, tambah, ubah, nonaktifkan. Status tugas dihitung dari booking. */
class KelolaTeknisiActivity : AppCompatActivity() {

    private lateinit var binding: ActivityKelolaTeknisiBinding
    private val adapter = TeknisiAdapter { bukaForm(it) }
    private val listeners = mutableListOf<ListenerRegistration>()
    private var dialog: AlertDialog? = null

    private var teknisi: List<Teknisi>? = null
    private var scope: StaffScope? = null
    private var bookings: List<BookingRecord> = emptyList()
    private var bengkel: List<Bengkel> = emptyList()
    private var filter = Filter.SEMUA
    private val listEntrance by lazy { ListEntrance(binding.rvTeknisi) }

    private enum class Filter(val label: String, val teksKosong: String) {
        SEMUA("Semua", "Belum ada teknisi. Tekan Tambah Teknisi."),
        TERSEDIA("Tersedia", "Tidak ada teknisi yang tersedia"),
        BERTUGAS("Bertugas", "Tidak ada teknisi yang sedang bertugas")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityKelolaTeknisiBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Header biru tua -> ikon status bar terang
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false

        val headerTop = binding.header.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.header.updatePadding(top = headerTop + bars.top)
            view.updatePadding(bottom = bars.bottom)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.rvTeknisi.layoutManager = LinearLayoutManager(this)
        binding.rvTeknisi.adapter = adapter
        binding.chipSemua.setOnClickListener { pilihFilter(Filter.SEMUA) }
        binding.chipTersedia.setOnClickListener { pilihFilter(Filter.TERSEDIA) }
        binding.chipBertugas.setOnClickListener { pilihFilter(Filter.BERTUGAS) }
        binding.btnTambah.setOnClickListener { bukaForm(null) }
    }

    override fun onStart() {
        super.onStart()
        if (FirebaseAuth.getInstance().currentUser == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        StaffRepository.muatScope { sc -> scope = sc; tampilkan() }
        listeners += TeknisiRepository.listen(
            onResult = { teknisi = it; tampilkan() },
            onError = { gagal(it) }
        )
        listeners += BookingRepository.listenAllBookings(
            onResult = { bookings = it; tampilkan() },
            onError = { gagal(it) }
        )
        listeners += FirebaseFirestore.getInstance().collection("bengkel")
            .addSnapshotListener { snap, _ ->
                bengkel = snap?.documents.orEmpty().mapNotNull { it.toBengkel() }
                    .filter { it.aktif }.sortedBy { it.nama }
                    .let { list -> scope?.filterBengkel?.let { id -> list.filter { b -> b.id == id } } ?: list }
            }
    }

    override fun onStop() {
        listeners.forEach { it.remove() }
        listeners.clear()
        super.onStop()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    private fun gagal(e: Exception) {
        binding.progress.isVisible = false
        toast("Gagal memuat data: ${e.message}")
    }

    private fun pilihFilter(baru: Filter) {
        if (filter != baru) listEntrance.replayOnNextData(if (baru.ordinal >= filter.ordinal) 1 else -1)
        filter = baru
        tampilkan()
        binding.rvTeknisi.scrollToPosition(0)
    }

    private fun tampilkan() {
        val sc = scope ?: return
        // Petugas hanya mengelola teknisi bengkelnya; pemilik melihat semua bengkel
        val semua = (teknisi ?: return).let { list ->
            sc.filterBengkel?.let { id -> list.filter { it.workshopId == id } } ?: list
        }
        val tugas = TeknisiRepository.tugasBerjalan(bookings)
        fun daftar(jenis: Filter) = when (jenis) {
            Filter.SEMUA -> semua
            Filter.TERSEDIA -> semua.filter { it.aktif && it.id !in tugas }
            Filter.BERTUGAS -> semua.filter { it.id in tugas }
        }

        listOf(
            binding.chipSemua to Filter.SEMUA,
            binding.chipTersedia to Filter.TERSEDIA,
            binding.chipBertugas to Filter.BERTUGAS
        ).forEach { (chip, jenis) ->
            chip.text = "${jenis.label} (${daftar(jenis).size})"
            aturChip(chip, jenis == filter)
        }

        val hasil = daftar(filter)
        adapter.tampilkan(hasil, tugas)
        listEntrance.onDataShown(hasil.isNotEmpty())
        binding.progress.isVisible = false
        binding.tvTotal.text = "${hasil.size} teknisi ditampilkan"
        binding.tvEmpty.text = filter.teksKosong
        binding.tvEmpty.isVisible = hasil.isEmpty()
    }

    private fun aturChip(chip: TextView, aktif: Boolean) {
        if (aktif) {
            chip.background = null // pil yang bergeser (PenggeserChip) menjadi latarnya
            PenggeserChip.pilih(chip)
        } else {
            chip.setBackgroundResource(R.drawable.bg_chip_garis)
        }
        chip.setTextColor(
            ContextCompat.getColor(this, if (aktif) android.R.color.white else R.color.bk_text_secondary)
        )
    }

    /** lama null = tambah teknisi baru. */
    private fun bukaForm(lama: Teknisi?) {
        if (dialog?.isShowing == true) return
        val form = DialogFormTeknisiBinding.inflate(layoutInflater)
        // Petugas: pilihan bengkel hanya bengkelnya sendiri
        val pilihan = scope?.filterBengkel?.let { id -> bengkel.filter { it.id == id } } ?: bengkel
        var dipilih = pilihan.firstOrNull { it.id == lama?.workshopId }
            ?: if (lama == null && pilihan.size == 1) pilihan.first() else null

        form.etNama.setText(lama?.nama.orEmpty())
        form.etKeahlian.setText(lama?.keahlian.orEmpty())
        form.etHp.setText(lama?.noHp.orEmpty())
        form.swAktif.isChecked = lama?.aktif ?: true
        form.actBengkel.setAdapter(ArrayAdapter(this, R.layout.item_dropdown, pilihan.map { it.nama }))
        form.actBengkel.setText(dipilih?.nama ?: lama?.workshopName.orEmpty(), false)
        form.actBengkel.setOnItemClickListener { _, _, posisi, _ ->
            dipilih = pilihan.getOrNull(posisi)
            form.layoutBengkel.error = null
        }

        val baru = MaterialAlertDialogBuilder(this)
            .setTitle(if (lama == null) "Tambah teknisi" else "Ubah teknisi")
            .setView(form.root)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan", null)
            .show()
        dialog = baru

        // Dipasang setelah show() supaya dialog tidak tertutup saat isian belum lengkap
        baru.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val nama = form.etNama.text?.toString()?.trim().orEmpty()
            val idBengkel = dipilih?.id ?: lama?.workshopId.orEmpty()
            form.layoutNama.error = if (nama.isEmpty()) "Nama wajib diisi" else null
            form.layoutBengkel.error = if (idBengkel.isEmpty()) "Pilih bengkel" else null
            if (nama.isEmpty() || idBengkel.isEmpty()) return@setOnClickListener

            TeknisiRepository.simpan(
                lama,
                Teknisi(
                    id = lama?.id.orEmpty(),
                    nama = nama,
                    keahlian = form.etKeahlian.text?.toString()?.trim().orEmpty(),
                    noHp = form.etHp.text?.toString()?.trim().orEmpty(),
                    workshopId = idBengkel,
                    workshopName = dipilih?.nama ?: lama?.workshopName.orEmpty(),
                    aktif = form.swAktif.isChecked
                ),
                onSuccess = { toast("Data teknisi disimpan") },
                onError = { toast("Gagal menyimpan: ${it.message}") }
            )
            baru.dismiss()
        }
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
