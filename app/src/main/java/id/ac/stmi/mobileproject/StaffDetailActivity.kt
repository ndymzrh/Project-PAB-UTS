package id.ac.stmi.mobileproject

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.BookingRepository.toBookingRecord
import id.ac.stmi.mobileproject.databinding.ActivityStaffDetailBinding
import id.ac.stmi.mobileproject.databinding.ItemStaffRiwayatBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Detail satu staf: profil, kinerja (dihitung dari booking), dan riwayat servis terbaru.
 * Dibuka dari kartu di KelolaStaffActivity dengan animasi shared element: kartu melebar
 * menjadi halaman ini dan menyusut kembali saat ditutup.
 */
class StaffDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_UID = "uid"
        const val EXTRA_NAMA = "nama"
        const val EXTRA_EMAIL = "email"
        const val EXTRA_HP = "hp"
        const val EXTRA_ROLE = "role"
        const val EXTRA_AKTIF = "aktif"
        const val EXTRA_NIP = "nip"
        const val EXTRA_BENGKEL = "bengkel"
        const val EXTRA_TRANSISI = "transisi"

        private val BANYAK_RIWAYAT = 8
    }

    private lateinit var binding: ActivityStaffDetailBinding
    private val db by lazy { FirebaseFirestore.getInstance() }
    private val listeners = mutableListOf<ListenerRegistration>()
    private val tanggal = SimpleDateFormat("d MMM yyyy, HH:mm", Locale("id", "ID"))

    private val uid by lazy { intent.getStringExtra(EXTRA_UID).orEmpty() }
    private val riwayatMasuk by lazy { ListEntrance(binding.listRiwayat) }
    private var pemilik = false
    private var semuaStaf: List<StaffMember>? = null
    private var bengkel: List<Bengkel> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        val latar = ContextCompat.getColor(this, R.color.bk_bg_screen)
        findViewById<View>(android.R.id.content).transitionName =
            intent.getStringExtra(EXTRA_TRANSISI) ?: "staf_detail"
        setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        window.sharedElementEnterTransition = transisi(latar)
        window.sharedElementReturnTransition = transisi(latar)
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        binding = ActivityStaffDetailBinding.inflate(layoutInflater)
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

        val tutup = { finishAfterTransition() }
        binding.btnBack.setOnClickListener { tutup() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = tutup()
        })
        // Form ubah terbuka langsung di halaman ini
        binding.btnUbah.setOnClickListener {
            val lama = semuaStaf?.firstOrNull { it.uid == uid }
            if (lama == null || bengkel.isEmpty()) {
                android.widget.Toast.makeText(this, "Data staf belum siap, coba lagi sebentar", android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            tampilkanFormStaf(
                lama, bengkel,
                pemilikAktifLain = semuaStaf.orEmpty().count { it.pemilik && it.aktif && it.uid != uid },
                onPelangganDiubah = { finishAfterTransition() }
            )
        }

        // Tampilan awal dari data kartu, supaya animasi langsung punya isi
        isiProfil(
            nama = intent.getStringExtra(EXTRA_NAMA).orEmpty(),
            email = intent.getStringExtra(EXTRA_EMAIL).orEmpty(),
            hp = intent.getStringExtra(EXTRA_HP).orEmpty(),
            role = intent.getStringExtra(EXTRA_ROLE).orEmpty(),
            aktif = intent.getBooleanExtra(EXTRA_AKTIF, true),
            nip = intent.getStringExtra(EXTRA_NIP).orEmpty(),
            bengkel = intent.getStringExtra(EXTRA_BENGKEL).orEmpty()
        )
    }

    private fun transisi(warna: Int) = MaterialContainerTransform().apply {
        addTarget(android.R.id.content)
        setAllContainerColors(warna)
        scrimColor = Color.TRANSPARENT
        duration = 340L
    }

    override fun finish() {
        super.finish()
        // Gerak sudah ditangani shared element; matikan animasi jendela agar tidak dobel
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onStart() {
        super.onStart()
        if (uid.isEmpty()) {
            finish()
            return
        }
        // Profil, kinerja, dan riwayat diperbarui otomatis
        listeners += db.collection("users").document(uid).addSnapshotListener { snap, _ ->
            if (snap == null || !snap.exists()) return@addSnapshotListener
            ambilPetugas(snap)
        }
        listeners += StaffRepository.listen(
            onResult = { semuaStaf = it },
            onError = { }
        )
        listeners += db.collection("bengkel").addSnapshotListener { snap, _ ->
            bengkel = snap?.documents.orEmpty().mapNotNull { it.toBengkel() }
                .filter { it.aktif }.sortedBy { it.nama }
        }
        listeners += db.collection("bookings").whereEqualTo("petugasId", uid)
            .addSnapshotListener { snap, _ -> snap?.let { hitungServis(it.documents) } }
        listeners += db.collection("bookings").whereEqualTo("confirmedBy", uid)
            .addSnapshotListener { snap, _ -> snap?.let { hitungKonfirmasi(it.documents) } }
    }

    override fun onStop() {
        listeners.forEach { it.remove() }
        listeners.clear()
        super.onStop()
    }

    private var profilPetugas: DocumentSnapshot? = null
    private var dokUsers: DocumentSnapshot? = null

    /** Gabungkan users/{uid} dengan petugas/{uid}; nama bengkel dicari dari koleksi bengkel. */
    private fun ambilPetugas(users: DocumentSnapshot) {
        dokUsers = users
        db.collection("petugas").document(uid).get().addOnSuccessListener { petugas ->
            profilPetugas = petugas
            val workshopId = users.getString("workshopId").orEmpty()
            if (workshopId.isEmpty()) {
                terapkan(null)
            } else {
                db.collection("bengkel").document(workshopId).get()
                    .addOnSuccessListener { terapkan(it.getString("nama")) }
                    .addOnFailureListener { terapkan(null) }
            }
        }.addOnFailureListener { terapkan(null) }
    }

    private fun terapkan(namaBengkel: String?) {
        val u = dokUsers ?: return
        val p = profilPetugas
        val role = u.getString("role")?.trim()?.lowercase().orEmpty()
        isiProfil(
            nama = (u.getString("nama") ?: p?.getString("nama")).orEmpty(),
            email = u.getString("email").orEmpty(),
            hp = (p?.getString("telepon") ?: u.getString("no_hp")).orEmpty(),
            role = role,
            aktif = u.getBoolean("aktif") != false,
            nip = p?.getString("nip").orEmpty(),
            bengkel = namaBengkel ?: if (role == StaffRepository.ROLE_PEMILIK) "Semua bengkel" else "Belum ditetapkan"
        )
    }

    private fun isiProfil(
        nama: String, email: String, hp: String, role: String,
        aktif: Boolean, nip: String, bengkel: String
    ) {
        pemilik = role == StaffRepository.ROLE_PEMILIK
        binding.tvNama.text = nama.ifBlank { "Tanpa nama" }
        binding.tvAvatar.text = nama.trim().take(1).uppercase().ifEmpty { "?" }
        binding.tvPeran.text = if (pemilik) "Pemilik" else "Petugas"
        binding.tvStatus.text = if (aktif) "Aktif" else "Nonaktif"
        binding.tvEmail.text = email.ifBlank { "-" }
        binding.tvHp.text = hp.ifBlank { "-" }
        binding.tvNip.text = nip.ifBlank { "-" }
        binding.tvBengkel.text = bengkel.ifBlank { "-" }
        binding.blokKinerja.isVisible = !pemilik
        binding.tvPemilikCatatan.isVisible = pemilik
    }

    private fun waktu(d: Date?): String = d?.let { tanggal.format(it) } ?: "-"

    private var terakhirKonfirmasi: Date? = null
    private var terakhirSelesai: Date? = null

    private fun ringkasTerakhir() {
        binding.tvTerakhir.text =
            "Terakhir konfirmasi: ${waktu(terakhirKonfirmasi)}\nTerakhir selesai: ${waktu(terakhirSelesai)}"
    }

    private fun hitungKonfirmasi(docs: List<DocumentSnapshot>) {
        binding.tvDikonfirmasi.text = docs.size.toString()
        terakhirKonfirmasi = docs.mapNotNull { it.getTimestamp("confirmedAt")?.toDate() }.maxOrNull()
        ringkasTerakhir()
    }

    private fun hitungServis(docs: List<DocumentSnapshot>) {
        val selesai = docs.filter {
            it.getString("status")?.trim()?.uppercase() in listOf("SELESAI", "DISERAHKAN")
        }
        binding.tvSelesai.text = selesai.size.toString()

        val sekarang = Calendar.getInstance()
        binding.tvBulanIni.text = selesai.count { d ->
            val t = d.getTimestamp("completedAt")?.toDate() ?: return@count false
            val c = Calendar.getInstance().apply { time = t }
            c.get(Calendar.YEAR) == sekarang.get(Calendar.YEAR) &&
                c.get(Calendar.MONTH) == sekarang.get(Calendar.MONTH)
        }.toString()
        terakhirSelesai = selesai.mapNotNull { it.getTimestamp("completedAt")?.toDate() }.maxOrNull()
        ringkasTerakhir()

        // Riwayat: yang terbaru dulu, berdasarkan waktu selesai atau terakhir diubah
        val terbaru = docs
            .mapNotNull { d ->
                val rekaman = runCatching { d.toBookingRecord() }.getOrNull() ?: return@mapNotNull null
                val waktu = rekaman.completedAt?.toDate() ?: rekaman.updatedAt?.toDate()
                    ?: rekaman.createdAt?.toDate()
                rekaman to waktu
            }
            .sortedByDescending { it.second?.time ?: 0L }
            .take(BANYAK_RIWAYAT)

        binding.listRiwayat.removeAllViews()
        val inflater = LayoutInflater.from(this)
        terbaru.forEach { (b, w) ->
            val item = ItemStaffRiwayatBinding.inflate(inflater, binding.listRiwayat, false)
            item.tvKendaraan.text = listOf(b.vehicleName, b.plateNumber).filter { it.isNotBlank() }.joinToString(" • ")
            item.tvLayanan.text = b.serviceNames.ifBlank { "-" }
            item.tvStatus.text = b.status.label
            item.tvTanggal.text = waktu(w)
            binding.listRiwayat.addView(item.root)
        }
        riwayatMasuk.onDataShown(terbaru.isNotEmpty())
        binding.tvRiwayatKosong.isVisible = terbaru.isEmpty()
    }
}
