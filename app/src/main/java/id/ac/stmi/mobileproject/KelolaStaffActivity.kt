package id.ac.stmi.mobileproject

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityKelolaStaffBinding
import id.ac.stmi.mobileproject.databinding.DialogFormStaffBinding
import id.ac.stmi.mobileproject.databinding.ItemStaffBinding

/**
 * Kelola staf (khusus pemilik): daftar petugas dan pemilik, tambah staf baru, ubah peran,
 * bengkel, NIP, dan status aktif. Petugas hanya melihat booking bengkel yang ditetapkan di sini.
 */
class KelolaStaffActivity : AppCompatActivity() {

    private lateinit var binding: ActivityKelolaStaffBinding
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val adapter = StaffAdapter { staf, kartu -> bukaDetail(staf, kartu) }
    private val listeners = mutableListOf<ListenerRegistration>()
    private var dialog: AlertDialog? = null

    private var staf: List<StaffMember>? = null
    private var bengkel: List<Bengkel> = emptyList()
    private var filter = Filter.SEMUA
    private val listEntrance by lazy { ListEntrance(binding.rvStaff) }
    private var kata = ""
    private var sibuk = false

    private enum class Filter(val teksKosong: String) {
        SEMUA("Belum ada staf. Tekan Tambah Staf."),
        PETUGAS("Belum ada petugas"),
        PEMILIK("Belum ada pemilik"),
        NONAKTIF("Tidak ada staf nonaktif")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Animasi shared element: kartu staf melebar menjadi halaman detail
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        window.sharedElementsUseOverlay = false
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityKelolaStaffBinding.inflate(layoutInflater)
        setContentView(binding.root)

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
        binding.rvStaff.layoutManager = LinearLayoutManager(this)
        binding.rvStaff.adapter = adapter
        binding.chipSemua.setOnClickListener { pilihFilter(Filter.SEMUA) }
        binding.chipPetugas.setOnClickListener { pilihFilter(Filter.PETUGAS) }
        binding.chipPemilik.setOnClickListener { pilihFilter(Filter.PEMILIK) }
        binding.chipNonaktif.setOnClickListener { pilihFilter(Filter.NONAKTIF) }
        binding.etCari.doAfterTextChanged { kata = it?.toString()?.trim()?.lowercase().orEmpty(); tampilkan() }
        binding.btnTambah.setOnClickListener { bukaForm(null) }
    }

    override fun onStart() {
        super.onStart()
        if (auth.currentUser == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }
        // Halaman ini hanya untuk pemilik
        StaffRepository.muatScope { scope ->
            if (scope?.pemilik != true) {
                toast("Halaman ini hanya untuk pemilik")
                finish()
                return@muatScope
            }
            if (listeners.isNotEmpty()) return@muatScope
            listeners += StaffRepository.listen(
                onResult = { staf = it; tampilkan() },
                onError = { gagal(it) }
            )
            listeners += FirebaseFirestore.getInstance().collection("bengkel")
                .addSnapshotListener { snap, _ ->
                    bengkel = snap?.documents.orEmpty().mapNotNull { it.toBengkel() }
                        .filter { it.aktif }.sortedBy { it.nama }
                    tampilkan()
                }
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
        binding.rvStaff.scrollToPosition(0)
    }

    private fun namaBengkel(m: StaffMember): String =
        bengkel.firstOrNull { it.id == m.workshopId }?.nama
            ?: if (m.pemilik) "Semua bengkel" else "Belum ditetapkan"

    private fun tampilkan() {
        val semua = staf ?: return
        fun daftar(jenis: Filter) = when (jenis) {
            Filter.SEMUA -> semua
            Filter.PETUGAS -> semua.filter { it.role == StaffRepository.ROLE_PETUGAS }
            Filter.PEMILIK -> semua.filter { it.pemilik }
            Filter.NONAKTIF -> semua.filter { !it.aktif }
        }
        listOf(
            Triple(binding.chipSemua, Filter.SEMUA, "Semua"),
            Triple(binding.chipPetugas, Filter.PETUGAS, "Petugas"),
            Triple(binding.chipPemilik, Filter.PEMILIK, "Pemilik"),
            Triple(binding.chipNonaktif, Filter.NONAKTIF, "Nonaktif")
        ).forEach { (chip, jenis, label) ->
            chip.text = "$label (${daftar(jenis).size})"
            aturChip(chip, jenis == filter)
        }

        val hasil = daftar(filter).filter {
            kata.isEmpty() || listOf(it.nama, it.email, it.nip).any { t -> t.lowercase().contains(kata) }
        }
        adapter.tampilkan(hasil) { namaBengkel(it) }
        listEntrance.onDataShown(hasil.isNotEmpty())
        binding.progress.isVisible = false
        binding.tvTotal.text = "${hasil.size} staf ditampilkan"
        binding.tvEmpty.text = if (kata.isNotEmpty()) "Tidak ada staf yang cocok" else filter.teksKosong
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

    private fun pemilikAktifLain(uid: String) =
        staf.orEmpty().count { it.pemilik && it.aktif && it.uid != uid }

    private fun bukaDetail(m: StaffMember, kartu: View) {
        val nama = "staf_${m.uid}"
        kartu.transitionName = nama
        val intent = Intent(this, StaffDetailActivity::class.java)
            .putExtra(StaffDetailActivity.EXTRA_UID, m.uid)
            .putExtra(StaffDetailActivity.EXTRA_NAMA, m.nama)
            .putExtra(StaffDetailActivity.EXTRA_EMAIL, m.email)
            .putExtra(StaffDetailActivity.EXTRA_HP, m.noHp)
            .putExtra(StaffDetailActivity.EXTRA_ROLE, m.role)
            .putExtra(StaffDetailActivity.EXTRA_AKTIF, m.aktif)
            .putExtra(StaffDetailActivity.EXTRA_NIP, m.nip)
            .putExtra(StaffDetailActivity.EXTRA_BENGKEL, namaBengkel(m))
            .putExtra(StaffDetailActivity.EXTRA_TRANSISI, nama)
        startActivity(intent, ActivityOptionsCompat.makeSceneTransitionAnimation(this, kartu, nama).toBundle())
    }

    /** lama null = tambah staf baru. */
    private fun bukaForm(lama: StaffMember?) {
        if (dialog?.isShowing == true || staf == null) return
        if (bengkel.isEmpty()) {
            toast("Data bengkel belum tersedia")
            return
        }
        tampilkanFormStaf(
            lama, bengkel, pemilikAktifLain(lama?.uid.orEmpty()),
            onTambah = { isian, formDialog -> tambahStaf(isian, formDialog) }
        )
    }

    private fun tambahStaf(f: FormStaf, formDialog: AlertDialog) {
        sibuk = true
        binding.progress.isVisible = true
        formDialog.dismiss()
        StaffRepository.tambah(
            this, f,
            onSuccess = { emailTerkirim ->
                selesaiProses()
                MaterialAlertDialogBuilder(this)
                    .setTitle("Staf ditambahkan")
                    .setMessage(
                        if (emailTerkirim)
                            "Akun ${f.nama} dibuat. Email untuk membuat kata sandi sudah dikirim ke ${f.email}. " +
                                "Minta yang bersangkutan memeriksa kotak masuk atau folder spam."
                        else
                            "Akun ${f.nama} dibuat, tetapi email kata sandi gagal dikirim. " +
                                "Minta yang bersangkutan memakai Lupa Kata Sandi di layar masuk."
                    )
                    .setPositiveButton("Mengerti", null)
                    .show()
            },
            onSudahAda = { emailSudahAda(f) },
            onError = { selesaiProses(); toast(it) }
        )
    }

    /** Email sudah terdaftar: tawarkan mengangkat akun pelanggan itu menjadi staf. */
    private fun emailSudahAda(f: FormStaf) {
        StaffRepository.cariAkun(f.email) { akun: DocumentSnapshot? ->
            selesaiProses()
            val role = akun?.getString("role")?.trim()?.lowercase()
            when {
                akun == null -> toast("Email ini sudah terdaftar, tetapi profilnya tidak ditemukan")
                role == StaffRepository.ROLE_PETUGAS || role == StaffRepository.ROLE_PEMILIK ->
                    toast("Email ini sudah menjadi staf")
                else -> MaterialAlertDialogBuilder(this)
                    .setTitle("Angkat akun pelanggan?")
                    .setMessage(
                        "${f.email} sudah terdaftar sebagai pelanggan " +
                            "(${akun.getString("nama").orEmpty().ifBlank { "tanpa nama" }}). " +
                            "Angkat menjadi ${if (f.role == StaffRepository.ROLE_PEMILIK) "pemilik" else "petugas"}?"
                    )
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Angkat") { _, _ ->
                        StaffRepository.simpan(
                            akun.id,
                            f.copy(nama = akun.getString("nama").orEmpty().ifBlank { f.nama }),
                            onSuccess = { toast("Akun diangkat menjadi staf") },
                            onError = { toast("Gagal menyimpan: $it") }
                        )
                    }
                    .show()
            }
        }
    }

    private fun selesaiProses() {
        sibuk = false
        binding.progress.isVisible = false
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

private class StaffAdapter(
    private val onClick: (StaffMember, View) -> Unit
) : RecyclerView.Adapter<StaffAdapter.ViewHolder>() {

    private var daftar: List<StaffMember> = emptyList()
    private var namaBengkel: (StaffMember) -> String = { "" }

    class ViewHolder(val binding: ItemStaffBinding) : RecyclerView.ViewHolder(binding.root)

    fun tampilkan(staf: List<StaffMember>, bengkel: (StaffMember) -> String) {
        daftar = staf
        namaBengkel = bengkel
        notifyDataSetChanged()
    }

    override fun getItemCount() = daftar.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
        ItemStaffBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val m = daftar[position]
        with(holder.binding) {
            tvNama.text = m.nama.ifBlank { "Tanpa nama" }
            tvInfo.text = listOf(m.email, m.noHp).filter { it.isNotBlank() }.joinToString(" • ")
            tvInfo.isVisible = tvInfo.text.isNotEmpty()
            tvBengkel.text = listOf(namaBengkel(m), m.nip.takeIf { it.isNotBlank() }?.let { "NIP $it" })
                .filterNotNull().joinToString(" • ")
            tvTugas.text = if (m.pemilik) "Pemilik" else "Petugas"
            tvTugas.isVisible = true
            val (label, warna) = if (m.aktif) "Aktif" to R.color.bk_primary
            else "Nonaktif" to R.color.bk_text_secondary
            tvStatus.text = label
            tvStatus.setTextColor(ContextCompat.getColor(root.context, warna))
            root.transitionName = "staf_${m.uid}"
            root.setOnClickListener { onClick(m, root) }
        }
    }
}
