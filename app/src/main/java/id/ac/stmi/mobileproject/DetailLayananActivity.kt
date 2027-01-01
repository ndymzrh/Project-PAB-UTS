package id.ac.stmi.mobileproject

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.Window
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.google.firebase.auth.FirebaseAuth
import id.ac.stmi.mobileproject.databinding.ActivityDetailLayananBinding
import id.ac.stmi.mobileproject.databinding.ItemSvcStepBinding

class DetailLayananActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetailLayananBinding

    private var transisiDimulai = false

    /** Membiarkan animasi masuk berjalan begitu isi layar siap (atau setelah batas waktu). */
    private fun mulaiTransisi() {
        if (transisiDimulai) return
        transisiDimulai = true
        startPostponedEnterTransition()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Kartu layanan di daftar membesar menjadi layar ini (container transform)
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        window.sharedElementEnterTransition = transisiKontainer()
        window.sharedElementReturnTransition = transisiKontainer()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityDetailLayananBinding.inflate(layoutInflater)
        setContentView(binding.root)
        findViewById<View>(android.R.id.content).transitionName = TRANSISI_LAYANAN
        postponeEnterTransition()
        binding.root.postDelayed({ mulaiTransisi() }, 500)
        setupInsets()

        // Ambil layanan dari Firestore berdasarkan id yang dikirim lewat Intent
        val id = intent.getStringExtra(EXTRA_LAYANAN_ID).orEmpty()
        if (id.isEmpty()) {
            toast("Layanan tidak ditemukan")
            finish()
            return
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnBook.isEnabled = false // aktif setelah data layanan tiba

        LayananCatalog.listenSatu(
            this, id,
            onError = { toast("Gagal memuat layanan: ${it.message}"); mulaiTransisi() }
        ) { layanan ->
            if (layanan == null) {
                toast("Layanan tidak ditemukan")
                finish()
            } else {
                tampilkan(layanan)
                setupKlik(layanan)
                binding.btnBook.isEnabled = true
                binding.root.post { mulaiTransisi() }
            }
        }

        // Mobil utama user
        FirebaseAuth.getInstance().currentUser?.uid?.let { uid ->
            listenKendaraanUtama(uid) { v ->
                if (v == null) {
                    binding.tvVehicleName.setText(R.string.svc_belum_ada_mobil)
                    binding.rowPlate.visibility = View.GONE
                } else {
                    binding.tvVehicleName.text = v.displayName
                    binding.tvPlate.text = v.plateNumber
                    binding.rowPlate.visibility = View.VISIBLE
                }
            }
        }
    }

    /**
     * Layar digambar sampai belakang status bar & navigation bar.
     * Header diberi padding atas setinggi status bar, bar bawah diberi padding
     * bawah setinggi navigation bar, supaya isinya tidak tertutup.
     */
    private fun setupInsets() {
        // Header navy: ikon status bar selalu terang supaya jam dan baterai terbaca
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false

        // Simpan padding awal supaya tidak menumpuk saat listener dipanggil berulang
        val headerTop = binding.headerBar.paddingTop
        val barBottom = binding.bottomBar.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.headerBar.setPadding(
                binding.headerBar.paddingLeft, headerTop + bars.top,
                binding.headerBar.paddingRight, binding.headerBar.paddingBottom
            )
            binding.bottomBar.setPadding(
                binding.bottomBar.paddingLeft, binding.bottomBar.paddingTop,
                binding.bottomBar.paddingRight, barBottom + bars.bottom
            )
            insets
        }
    }

    /** Mengisi seluruh tampilan dengan data layanan. */
    private fun tampilkan(l: LayananItem) {
        binding.ivHero.setImageResource(l.ikon)
        binding.tvTitle.text = l.judul
        binding.tvDesc.text = l.deskripsiDetail
        binding.tvDesc.visibility = if (l.deskripsiDetail.isBlank()) View.GONE else View.VISIBLE
        binding.tvChipGaransi.text = l.garansi
        binding.tvChipGaransi.visibility = if (l.garansi.isBlank()) View.GONE else View.VISIBLE
        binding.tvChipPart.text = l.sparepart
        binding.tvChipPart.visibility = if (l.sparepart.isBlank()) View.GONE else View.VISIBLE
        // Kartu jaminan mengikuti garansi layanan ini, bukan teks tetap
        binding.tvJaminanIsi.text = "${l.garansi}. Jika terjadi kendala pasca-servis, pengecekan ulang bebas biaya jasa."
        binding.cardJaminan.visibility = if (l.garansi.isBlank()) View.GONE else View.VISIBLE
        binding.tvChipEstimasi.text = "Estimasi ${l.durasi}"
        binding.tvChipEstimasi.visibility = if (l.durasi.isBlank()) View.GONE else View.VISIBLE

        binding.tvStepCount.text = "${l.langkah.size} tahapan pengerjaan"
        binding.tvPackage.text = l.paket

        // Satu baris per tahapan (item_svc_step.xml)
        binding.layoutSteps.removeAllViews()
        l.langkah.forEachIndexed { i, langkah ->
            val row = ItemSvcStepBinding.inflate(layoutInflater, binding.layoutSteps, false)
            row.divider.visibility = if (i == 0) View.GONE else View.VISIBLE // tahap 1 tanpa garis
            row.tvNumber.text = (i + 1).toString()
            row.tvStepTitle.text = langkah.judul
            row.tvStepDesc.text = langkah.deskripsi
            binding.layoutSteps.addView(row.root)
        }
        ListEntrance(binding.layoutSteps).onDataShown(l.langkah.isNotEmpty())
        // Tidak ada tahapan diisi petugas: sembunyikan seluruh bagian, jangan tampilkan "0 tahapan"
        val adaLangkah = l.langkah.isNotEmpty()
        binding.headerTahapan.visibility = if (adaLangkah) View.VISIBLE else View.GONE
        binding.cardTahapan.visibility = if (adaLangkah) View.VISIBLE else View.GONE

        binding.tvTotal.text = l.hargaTampil
    }

    private fun setupKlik(l: LayananItem) {
        binding.btnShare.setOnClickListener {
            val kirim = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "${l.judul} - ${l.hargaTampil} di Annova AutoCare")
            }
            startActivity(Intent.createChooser(kirim, getString(R.string.svc_bagikan)))
        }

        binding.btnChangeCar.setOnClickListener {
            startActivity(Intent(this, MyVehiclesActivityCustomer::class.java))
        }

        binding.btnBook.setOnClickListener {
            // Kirim id layanan kembali ke LayananActivity, lalu tutup halaman ini
            setResult(RESULT_OK, Intent().putExtra(EXTRA_LAYANAN_ID, l.id))
            finish()
        }
    }

    private fun transisiKontainer() = MaterialContainerTransform().apply {
        addTarget(android.R.id.content)
        setAllContainerColors(ContextCompat.getColor(this@DetailLayananActivity, R.color.bk_bg_screen))
        scrimColor = Color.TRANSPARENT
        duration = 350
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}