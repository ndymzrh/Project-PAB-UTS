package id.ac.stmi.mobileproject

import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.play.integrity.internal.t
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityBengkelCustomerBinding
import androidx.core.graphics.drawable.toBitmap
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.layers.properties.generated.IconAnchor
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.easeTo
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.OnPointAnnotationClickListener
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createPointAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createPolylineAnnotationManager
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar
import kotlin.collections.filter
import kotlin.collections.forEachIndexed
import kotlin.collections.getOrNull
import kotlin.collections.isNotEmpty
import kotlin.collections.map
import kotlin.collections.sortedBy
import kotlin.math.cos

/**
 * Peta bengkel untuk pelanggan.
 *
 * Mode biasa  : menjelajah bengkel + navigasi.
 * Mode pilih  : buka dengan putExtra(EXTRA_MODE_PILIH, true) lewat startActivityForResult
 *               (ActivityResultContracts.StartActivityForResult). Hasil: RESULT_ID & RESULT_NAMA.
 *               Dipakai nanti oleh halaman booking untuk memilih bengkel.
 */
class BengkelActivityCustomer : AppCompatActivity() {

    private val listEntrance by lazy { ListEntrance(binding.rvBengkel) }

    companion object {
        const val EXTRA_MODE_PILIH = "mode_pilih"
        const val RESULT_ID = "bengkel_id"
        const val RESULT_NAMA = "bengkel_nama"
        const val KOLEKSI_BENGKEL = "bengkel"

        /** Zoom awal: bengkel dalam radius ini dari pengguna ikut masuk ke tampilan peta. */
        private const val RADIUS_M = 5_000.0
        /** Tampilan peta minimal selebar radius ini (supaya tidak terlalu dekat). */
        private const val RADIUS_MIN_M = 1_500.0
        /** Bila bengkel terdekat lebih jauh dari ini, peta cukup memusatkan ke pengguna. */
        private const val RADIUS_MAKS_M = 20_000.0
        /** Rute baru diminta lagi bila pengguna berpindah sejauh ini (menghemat kuota). */
        private const val JARAK_RUTE_ULANG_M = 150f
    }

    private lateinit var binding: ActivityBengkelCustomerBinding
    private lateinit var adapter: BengkelCardAdapter
    private val db by lazy { FirebaseFirestore.getInstance() }
    private val snapHelper = PagerSnapHelper()
    private var listener: ListenerRegistration? = null

    private var semua: List<Bengkel> = emptyList()
    private var tampil: List<Bengkel> = emptyList()
    private var lokasiSaya: Location? = null
    private var sudahFitAwal = false
    private var sudahZoomRadius = false
    private var locationListener: LocationListener? = null
    private lateinit var pinManager: PointAnnotationManager
    /** id anotasi pin -> urutan bengkel di daftar. */
    private val urutanPin = mutableMapOf<String, Int>()

    // ---- Rute (Mapbox Directions) ----
    private lateinit var garisManager: PolylineAnnotationManager
    /** Bengkel yang rutenya diminta pengguna; null = tidak ada rute di peta. */
    private var idTujuan: String? = null
    /** Kunci rute yang sedang diminta atau tampil: id bengkel + titik asal. */
    private var idRute: String? = null
    private var asalRute: Location? = null
    private var titikRute: List<Point> = emptyList()
    private var nomorRute = 0
    private var paskanRute = false

    private val izinLokasi = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasil ->
        if (hasil.values.any { it }) {
            cariLokasiSaya(pusatkan = true)
            mulaiPantauLokasi()
        } else {
            toast("Izin lokasi ditolak, jarak ke bengkel tidak bisa ditampilkan")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBengkelCustomerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Peta terang -> ikon status bar gelap
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = true

        val atasAwal = binding.barAtas.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.barAtas.updatePadding(top = atasAwal + bars.top)
            // Inset bawah ditangani BottomNavigationView sendiri, bukan panel kartu
            insets
        }

        // Panel kartu selalu berada DI ATAS bottom nav (tinggi nav sudah termasuk inset & tombol Booking)
        binding.navContainer.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val tinggiNav = bottom - top
            val lp = binding.panelBawah.layoutParams as android.view.ViewGroup.MarginLayoutParams
            if (lp.bottomMargin != tinggiNav) {
                binding.panelBawah.updateLayoutParams<android.view.ViewGroup.MarginLayoutParams> {
                    bottomMargin = tinggiNav
                }
            }
        }

        siapkanPeta()
        siapkanKartu()
        setupBottomNav()

        binding.btnBack.setOnClickListener { finish() }
        binding.btnTutupRute.setOnClickListener { tutupRute() }
        // "Mulai" = navigasi belok demi belok di aplikasi peta milik HP
        binding.btnMulai.setOnClickListener {
            tampil.firstOrNull { it.id == idTujuan }?.let { bukaPeta(this, it) }
        }
        binding.etCari.doAfterTextChanged { terapkanFilter(fit = true) }
        binding.fabLokasi.setOnClickListener {
            if (LokasiHelper.punyaIzin(this)) cariLokasiSaya(pusatkan = true)
            else izinLokasi.launch(LokasiHelper.IZIN)
        }

        if (LokasiHelper.punyaIzin(this)) cariLokasiSaya(pusatkan = false)
        else izinLokasi.launch(LokasiHelper.IZIN)

        muatBengkel()
    }

    private fun siapkanPeta() {
        binding.map.mapboxMap.setCamera(kamera(Point.fromLngLat(106.8456, -6.2088), 10.0)) // awal: Jakarta
        binding.map.mapboxMap.loadStyle(Style.MAPBOX_STREETS)
        binding.map.scalebar.enabled = false
        binding.map.compass.enabled = false

        // Garis rute dibuat lebih dulu supaya berada di bawah pin
        garisManager = binding.map.annotations.createPolylineAnnotationManager()
        pinManager = binding.map.annotations.createPointAnnotationManager()
        pinManager.iconAllowOverlap = true
        pinManager.addClickListener(OnPointAnnotationClickListener { pin ->
            urutanPin[pin.id]?.let {
                binding.rvBengkel.smoothScrollToPosition(it)
                fokus(it)
            }
            true
        })

        // Logo dan atribusi Mapbox wajib terlihat: angkat ke atas panel kartu
        binding.panelBawah.addOnLayoutChangeListener { panel, _, _, _, _, _, _, _, _ ->
            val dariBawah = (binding.map.height - panel.top + dp(4)).coerceAtLeast(0).toFloat()
            binding.map.logo.updateSettings { marginBottom = dariBawah }
            binding.map.attribution.updateSettings { marginBottom = dariBawah }
        }
    }

    private fun dp(nilai: Int) = (nilai * resources.displayMetrics.density).toInt()

    private fun kamera(titik: Point, zoom: Double) =
        CameraOptions.Builder().center(titik).zoom(zoom).build()

    private fun geserKe(kamera: CameraOptions) =
        binding.map.mapboxMap.easeTo(kamera, MapAnimationOptions.mapAnimationOptions { duration(600) })

    /** Atur kamera supaya semua titik terlihat di area peta yang tidak tertutup bar dan kartu. */
    private fun tampilkanSemua(titik: List<Point>) {
        binding.map.post {
            val atas = binding.barAtas.bottom + dp(48)
            val bawah = (binding.map.height - binding.panelBawah.top).coerceAtLeast(0) + dp(24)
            val sisi = dp(48)
            geserKe(
                binding.map.mapboxMap.cameraForCoordinates(
                    titik,
                    CameraOptions.Builder().build(),
                    EdgeInsets(atas.toDouble(), sisi.toDouble(), bawah.toDouble(), sisi.toDouble()),
                    15.0,
                    null
                )
            )
        }
    }

    private fun siapkanKartu() {
        val modePilih = intent.getBooleanExtra(EXTRA_MODE_PILIH, false)
        adapter = BengkelCardAdapter(
            modePilih = modePilih,
            onNavigasi = { mintaRute(it) },
            onPilih = { b ->
                setResult(
                    RESULT_OK,
                    Intent().putExtra(RESULT_ID, b.id).putExtra(RESULT_NAMA, b.nama)
                )
                finish()
            }
        )

        // Padding kiri-kanan supaya kartu pertama dan terakhir tepat di tengah layar
        val layarW = resources.displayMetrics.widthPixels
        val pad = ((layarW - BengkelCardAdapter.lebarKartu(this)) / 2 -
                BengkelCardAdapter.marginKartu(this)).coerceAtLeast(0)
        binding.rvBengkel.setPadding(pad, 0, pad, 0)
        binding.rvBengkel.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvBengkel.adapter = adapter
        snapHelper.attachToRecyclerView(binding.rvBengkel)

        // Setelah kartu berhenti digeser, peta berpindah ke bengkel pada kartu itu
        binding.rvBengkel.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val lm = rv.layoutManager ?: return
                val tengah = snapHelper.findSnapView(lm) ?: return
                fokus(rv.getChildAdapterPosition(tengah))
            }
        })
    }

    /** Semua bengkel secara realtime; yang ditampilkan hanya yang aktif. */
    private fun muatBengkel() {
        binding.progress.visibility = View.VISIBLE
        listener = db.collection(KOLEKSI_BENGKEL).addSnapshotListener { snap, error ->
            binding.progress.visibility = View.GONE
            if (error != null) {
                toast("Gagal memuat: ${error.message}", panjang = true)
                return@addSnapshotListener
            }
            semua = snap?.documents?.mapNotNull { it.toBengkel() }?.filter { it.aktif }
                ?: emptyList()
            terapkanFilter(fit = !sudahFitAwal)
        }
    }

    private fun terapkanFilter(fit: Boolean) {
        val kata = binding.etCari.text?.toString()?.trim()?.lowercase().orEmpty()
        var hasil = if (kata.isEmpty()) semua else semua.filter {
            it.nama.lowercase().contains(kata) || it.alamat.lowercase().contains(kata)
        }
        // Jika lokasi pengguna diketahui, bengkel terdekat di urutan pertama
        lokasiSaya?.let { l ->
            hasil = hasil.sortedBy { Jarak.meter(l.latitude, l.longitude, it.lat, it.lng) }
        }
        val urutanBerubah = tampil.map { it.id } != hasil.map { it.id }
        tampil = hasil

        adapter.submit(hasil, lokasiSaya)
        if (hasil.none { it.id == idTujuan }) idTujuan = null
        // Setelah daftar diurutkan ulang: tampilkan tujuan rute, atau bengkel terdekat
        if (urutanBerubah) {
            val posisi = hasil.indexOfFirst { it.id == idTujuan }.coerceAtLeast(0)
            if (hasil.isNotEmpty()) binding.rvBengkel.post {
                (binding.rvBengkel.layoutManager as LinearLayoutManager)
                    .scrollToPositionWithOffset(posisi, 0)
            }
        }
        perbaruiRute()
        listEntrance.onDataShown(hasil.isNotEmpty())
        binding.tvKosong.visibility = if (hasil.isEmpty()) View.VISIBLE else View.GONE
        binding.rvBengkel.visibility = if (hasil.isEmpty()) View.GONE else View.VISIBLE
        gambarMarker()

        if (hasil.isNotEmpty() && lokasiSaya != null && !sudahZoomRadius) {
            // Pertama kali lokasi pengguna dan data bengkel sama-sama tersedia:
            // zoom ke sekitar pengguna, bukan seluruh bengkel yang bisa sangat jauh
            sudahZoomRadius = true
            sudahFitAwal = true
            zoomKeSekitarSaya()
        } else if (fit && hasil.isNotEmpty()) {
            fitPeta(hasil)
            sudahFitAwal = true
        }
    }

    /**
     * Zoom ke area sekitar pengguna:
     * - selalu mencakup radius minimal [RADIUS_MIN_M] di sekitar pengguna,
     * - ditambah semua bengkel dalam radius [RADIUS_M],
     * - jika tidak ada yang dekat: bengkel terdekat (selama < [RADIUS_MAKS_M]),
     * - jika terlalu jauh: cukup memusatkan ke pengguna.
     * Bagian bawah peta ditutup kartu, jadi area diperluas ke bawah agar penanda tidak tertutup.
     */
    private fun zoomKeSekitarSaya() {
        val l = lokasiSaya ?: return
        val saya = Point.fromLngLat(l.longitude, l.latitude)

        val dLat = RADIUS_MIN_M / 111_320.0
        val dLng = RADIUS_MIN_M / (111_320.0 * cos(Math.toRadians(l.latitude)))
        val titik = mutableListOf(
            saya,
            Point.fromLngLat(l.longitude + dLng, l.latitude + dLat),
            Point.fromLngLat(l.longitude - dLng, l.latitude - dLat)
        )

        val berjarak = tampil.map { it to Jarak.meter(l.latitude, l.longitude, it.lat, it.lng).toDouble() }
        val dekat = berjarak.filter { it.second <= RADIUS_M }
        val terdekat = berjarak.minByOrNull { it.second }
        val dipakai = when {
            dekat.isNotEmpty() -> dekat
            terdekat != null && terdekat.second <= RADIUS_MAKS_M -> listOf(terdekat)
            else -> emptyList()
        }
        dipakai.forEach { titik += Point.fromLngLat(it.first.lng, it.first.lat) }

        if (dipakai.isEmpty()) {
            geserKe(kamera(saya, 13.0))
            return
        }
        tampilkanSemua(titik)
    }

    private fun gambarMarker() {
        pinManager.deleteAll()
        urutanPin.clear()

        val pin = ContextCompat.getDrawable(this, R.drawable.ic_pin_custom)!!.toBitmap()
        tampil.forEachIndexed { i, b ->
            val anotasi = pinManager.create(
                PointAnnotationOptions()
                    .withPoint(Point.fromLngLat(b.lng, b.lat))
                    .withIconImage(pin)
                    .withIconAnchor(IconAnchor.BOTTOM)
            )
            urutanPin[anotasi.id] = i
        }

        lokasiSaya?.let { l ->
            pinManager.create(
                PointAnnotationOptions()
                    .withPoint(Point.fromLngLat(l.longitude, l.latitude))
                    .withIconImage(ContextCompat.getDrawable(this, R.drawable.ic_map_dot)!!.toBitmap())
            )
        }
    }

    private fun fokus(index: Int) {
        val b = tampil.getOrNull(index) ?: return
        if (b.id == idTujuan) {
            perbaruiRute(dipilih = true)
            return
        }
        // Pindah ke bengkel lain menutup rute yang sedang tampil
        tutupRute()
        geserKe(CameraOptions.Builder().center(Point.fromLngLat(b.lng, b.lat)).build())
    }

    /** Tombol arah pada kartu ditekan. */
    private fun mintaRute(b: Bengkel) {
        if (!LokasiHelper.punyaIzin(this)) {
            izinLokasi.launch(LokasiHelper.IZIN)
            return
        }
        if (lokasiSaya == null) {
            toast("Lokasi belum tersedia. Pastikan GPS aktif lalu coba lagi.")
            cariLokasiSaya(pusatkan = false)
            return
        }
        idTujuan = b.id
        binding.rvBengkel.smoothScrollToPosition(tampil.indexOfFirst { it.id == b.id }.coerceAtLeast(0))
        perbaruiRute(dipilih = true)
    }

    private fun tutupRute() {
        idTujuan = null
        hapusRute()
    }

    /**
     * Gambar rute dari posisi pengguna ke [idTujuan].
     * @param dipilih true = pengguna memilih bengkel: kamera disesuaikan agar seluruh rute terlihat.
     */
    private fun perbaruiRute(dipilih: Boolean = false) {
        val b = tampil.firstOrNull { it.id == idTujuan }
        val l = lokasiSaya
        if (b == null || l == null) {
            hapusRute()
            return
        }

        val asal = asalRute
        if (idRute == b.id && asal != null && asal.distanceTo(l) < JARAK_RUTE_ULANG_M) {
            if (dipilih) {
                if (titikRute.isEmpty()) paskanRute = true else tampilkanSemua(titikRute)
            }
            return
        }

        hapusRute()
        idRute = b.id
        asalRute = l
        paskanRute = dipilih
        val nomor = nomorRute
        binding.tvRute.text = "Mencari rute\u2026"
        binding.kartuRute.visibility = View.VISIBLE

        RuteHelper.cari(
            this,
            Point.fromLngLat(l.longitude, l.latitude),
            Point.fromLngLat(b.lng, b.lat),
            onHasil = { rute ->
                // Abaikan hasil lama jika tujuan sudah berganti atau layar ditutup
                if (isDestroyed || nomor != nomorRute) return@cari
                titikRute = rute.titik
                garisManager.create(
                    PolylineAnnotationOptions()
                        .withPoints(rute.titik)
                        .withLineColor(ContextCompat.getColor(this, R.color.bk_primary))
                        .withLineWidth(5.0)
                )
                binding.tvRute.text = "Rute mobil: ${rute.ringkas()}"
                if (paskanRute) tampilkanSemua(rute.titik)
            },
            onGagal = {
                if (isDestroyed || nomor != nomorRute) return@cari
                idRute = null // boleh dicoba lagi
                binding.tvRute.text = "Rute tidak bisa dimuat"
            })
    }

    private fun hapusRute() {
        nomorRute++
        idRute = null
        asalRute = null
        titikRute = emptyList()
        garisManager.deleteAll()
        binding.kartuRute.visibility = View.GONE
    }

    private fun fitPeta(list: List<Bengkel>) {
        val titik = list.map { Point.fromLngLat(it.lng, it.lat) }
        if (titik.size == 1) {
            binding.map.mapboxMap.setCamera(kamera(titik[0], 14.0))
            return
        }
        tampilkanSemua(titik)
    }

    private fun cariLokasiSaya(pusatkan: Boolean) {
        LokasiHelper.ambil(
            this,
            onHasil = { loc ->
                lokasiSaya = loc
                terapkanFilter(fit = false)
                if (pusatkan) zoomKeSekitarSaya()
            },
            onGagal = {
                if (pusatkan) toast("Lokasi belum tersedia. Pastikan GPS aktif lalu coba lagi.")
            }
        )
    }

    private fun mulaiPantauLokasi() {
        if (locationListener != null) return
        locationListener = LokasiHelper.pantau(this) { loc ->
            lokasiSaya = loc
            terapkanFilter(fit = false)
        }
    }

    private fun hentikanPantauLokasi() {
        LokasiHelper.stopPantau(this, locationListener)
        locationListener = null
    }

    override fun onResume() {
        super.onResume()
        if (LokasiHelper.punyaIzin(this)) {
            mulaiPantauLokasi()
        }
    }

    override fun onPause() {
        hentikanPantauLokasi()
        super.onPause()
    }

    override fun onDestroy() {
        hentikanPantauLokasi()
        listener?.remove()
        super.onDestroy()
    }

    private fun setupBottomNav() {
        binding.bottomNav.selectedItemId = R.id.nav_bengkel

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_account -> {
                    openTab(AccountActivity::class.java)
                    false
                }
                R.id.nav_home -> {
                    openTab(HomeActivityCustomer::class.java)
                    false
                }
                R.id.nav_promo -> {
                    openTab(PromoActivityCustomer::class.java)
                    false
                }
                R.id.nav_bengkel -> {
                    true
                }
                else -> false
            }
        }
        // Mencegah reload ketika tab yang sedang aktif ditekan kembali
        binding.bottomNav.setOnItemReselectedListener { }
    }

    private fun openTab(target: Class<*>) {
        startActivity(
            Intent(this, target).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        )
        finish()
    }

    private fun toast(msg: String, panjang: Boolean = false) =
        Toast.makeText(this, msg, if (panjang) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}