package id.ac.stmi.mobileproject

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.GeoPoint
import id.ac.stmi.mobileproject.databinding.ActivityBengkelFormPetugasBinding
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.Style
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.easeTo
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.scalebar.scalebar
import java.util.Locale

/**
 * Tambah / edit bengkel (petugas).
 * Lokasi dipilih dengan menggeser peta sampai pin di tengah tepat di lokasi bengkel,
 * atau dengan tombol "Gunakan lokasi saya". Tersimpan sebagai GeoPoint di field "lokasi".
 * Setelah pin berhenti digeser, alamat lengkap dibaca otomatis (AlamatHelper) dan mengisi
 * kolom alamat, kecuali petugas sudah mengetik alamat sendiri.
 *
 * Mode tambah: tanpa extra. Mode edit: putExtra(EXTRA_ID, idDokumen).
 */
class BengkelFormActivityPetugas : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "bengkel_id"

        /** Jeda setelah pin berhenti digeser sebelum alamat dicari (menghemat permintaan ke Mapbox). */
        private const val JEDA_CARI_MS = 900L

        /** Pin yang bergeser kurang dari ini dianggap tidak berpindah (tidak cari ulang). */
        private const val JARAK_MIN_CARI_M = 15f
    }

    private lateinit var binding: ActivityBengkelFormPetugasBinding
    private val db by lazy { FirebaseFirestore.getInstance() }
    private var idBengkel: String? = null
    private lateinit var wilayah: PilihWilayah

    /** True jika petugas sudah menentukan lokasi (geser peta / lokasi saya / data lama). */
    private var lokasiDiatur = false

    // ---- Alamat otomatis ----
    private val handler = Handler(Looper.getMainLooper())
    private var jadwalCari: Runnable? = null
    private var idPermintaan = 0
    private var sedangIsiOtomatis = false
    private var alamatManual = false // true jika petugas mengetik alamat sendiri
    private var titikCariTerakhir: Pair<Double, Double>? = null

    private val izinLokasi = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasil ->
        if (hasil.values.any { it }) gunakanLokasiSaya()
        else toast("Izin lokasi ditolak. Geser peta secara manual.")
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBengkelFormPetugasBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val headerTop = binding.header.paddingTop
        val panelBottom = binding.panelSimpan.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val kb = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            binding.header.updatePadding(top = headerTop + bars.top)
            binding.panelSimpan.updatePadding(bottom = panelBottom + maxOf(bars.bottom, kb))
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        wilayah = PilihWilayah(this, binding.wilayah) { nama -> arahkanPeta(nama) }

        // ---- Peta ----
        binding.map.mapboxMap.setCamera(
            CameraOptions.Builder().center(Point.fromLngLat(106.8456, -6.2088)).zoom(10.0).build() // awal: Jakarta
        )
        binding.map.mapboxMap.loadStyle(if (modeGelap()) Style.DARK else Style.MAPBOX_STREETS)
        binding.map.scalebar.enabled = false
        binding.map.compass.enabled = false

        // Peta berada di dalam ScrollView: cegah ScrollView mencuri gestur geser peta
        binding.map.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.parent.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_MOVE -> lokasiDiatur = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.parent.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
        binding.map.mapboxMap.subscribeCameraChanged {
            tampilkanKoordinat()
            jadwalkanCariAlamat()
        }
        tampilkanKoordinat()

        // Petugas mengetik sendiri -> alamat tidak ditimpa otomatis lagi
        binding.etAlamat.doAfterTextChanged {
            if (!sedangIsiOtomatis) alamatManual = true
        }
        binding.btnAmbilAlamat.setOnClickListener { cariAlamat(paksa = true) }

        binding.btnLokasiSaya.setOnClickListener { gunakanLokasiSaya() }
        binding.btnSimpan.setOnClickListener { simpan() }

        // ---- Mode tambah / edit ----
        idBengkel = intent.getStringExtra(EXTRA_ID)
        val id = idBengkel
        if (id == null) {
            binding.tvJudul.text = "Tambah Bengkel"
            binding.swAktif.isChecked = true
            // Titik awal peta: lokasi petugas jika izin sudah ada (belum dianggap final)
            if (LokasiHelper.punyaIzin(this)) {
                LokasiHelper.ambil(this,
                    onHasil = { pindahKe(it.latitude, it.longitude) },
                    onGagal = {})
            }
        } else {
            binding.tvJudul.text = "Edit Bengkel"
            muatBengkel(id)
        }
    }

    private fun muatBengkel(id: String) {
        db.collection(BengkelActivityCustomer.KOLEKSI_BENGKEL).document(id).get()
            .addOnSuccessListener { d ->
                if (!d.exists()) {
                    toast("Data bengkel tidak ditemukan")
                    finish()
                    return@addOnSuccessListener
                }
                // "jalan" belum ada pada data lama: pakai alamat lengkapnya
                val alamatLama = d.getString("jalan") ?: d.getString("alamat") ?: ""
                binding.etNama.setText(d.getString("nama") ?: "")
                isiAlamatOtomatis(alamatLama)
                // Alamat yang sudah tersimpan dilindungi; menimpa hanya lewat tombol
                alamatManual = alamatLama.isNotBlank()

                binding.etTelepon.setText(d.getString("telepon") ?: "")
                binding.etJam.setText(d.getString("jamOperasional") ?: "")
                binding.swAktif.isChecked = d.getBoolean("aktif") ?: true
                (d.get("wilayah") as? Map<*, *>)?.let { wilayah.isi(it) }
                d.getGeoPoint("lokasi")?.let {
                    titikCariTerakhir = it.latitude to it.longitude
                    lokasiDiatur = true
                    pindahKe(it.latitude, it.longitude)
                }
            }
            .addOnFailureListener { toast("Gagal memuat: ${it.message}", panjang = true) }
    }

    private fun pindahKe(lat: Double, lng: Double, zoom: Double = 16.0) {
        binding.map.mapboxMap.easeTo(
            CameraOptions.Builder().center(Point.fromLngLat(lng, lat)).zoom(zoom).build(),
            MapAnimationOptions.mapAnimationOptions { duration(600) }
        )
    }

    /**
     * Membawa peta ke wilayah yang baru dipilih, hanya bila pin belum ditentukan. Titiknya
     * perkiraan, jadi petugas tetap harus menggeser pin ke lokasi bengkel.
     */
    private fun arahkanPeta(nama: List<String>) {
        if (lokasiDiatur) return
        val cari = nama.joinToString(", ").replace("Administrasi ", "")
        AlamatHelper.cariTitik(this, cari,
            onHasil = { lat, lng ->
                if (isFinishing || isDestroyed || lokasiDiatur) return@cariTitik
                pindahKe(lat, lng, 15.0)
                binding.tvAlamatPin.text = "Geser pin ke lokasi bengkel yang tepat."
            },
            onGagal = {
                if (!isFinishing && !isDestroyed) toast("Wilayah tidak ditemukan di peta. Geser manual.")
            })
    }

    private fun gunakanLokasiSaya() {
        if (!LokasiHelper.punyaIzin(this)) {
            izinLokasi.launch(LokasiHelper.IZIN)
            return
        }
        LokasiHelper.ambil(this,
            onHasil = {
                lokasiDiatur = true // set sebelum peta bergerak agar alamat ikut dicari
                pindahKe(it.latitude, it.longitude)
            },
            onGagal = { toast("Lokasi belum tersedia. Pastikan GPS aktif lalu coba lagi.") })
    }

    private fun tampilkanKoordinat() {
        val c = binding.map.mapboxMap.cameraState.center
        binding.tvKoordinat.text =
            String.format(Locale.US, "Lat %.6f, Lng %.6f", c.latitude(), c.longitude())
    }

    // ------------------------------------------------------------------
    //  Alamat otomatis dari pin
    // ------------------------------------------------------------------

    /** Dipanggil setiap peta bergerak; pencarian baru jalan setelah pin diam sebentar. */
    private fun jadwalkanCariAlamat() {
        if (!lokasiDiatur) return // abaikan gerakan awal peta yang bukan dari petugas
        jadwalCari?.let { handler.removeCallbacks(it) }
        val r = Runnable { cariAlamat(paksa = false) }
        jadwalCari = r
        handler.postDelayed(r, JEDA_CARI_MS)
    }

    /**
     * @param paksa true = dari tombol "Isi alamat dari pin": abaikan jarak minimal dan
     *              timpa kolom alamat walau sebelumnya diketik manual.
     */
    private fun cariAlamat(paksa: Boolean) {
        val c = binding.map.mapboxMap.cameraState.center
        val lat = c.latitude()
        val lng = c.longitude()

        if (!paksa) {
            val terakhir = titikCariTerakhir
            if (terakhir != null &&
                Jarak.meter(terakhir.first, terakhir.second, lat, lng) < JARAK_MIN_CARI_M
            ) return
        }

        val id = ++idPermintaan
        binding.tvAlamatPin.text = "Mencari alamat…"

        AlamatHelper.cari(this, lat, lng,
            onHasil = { jalan, alamat ->
                // Abaikan hasil lama jika pin sudah digeser lagi atau layar ditutup
                if (isFinishing || isDestroyed || id != idPermintaan) return@cari
                titikCariTerakhir = lat to lng

                val isiKolom = paksa || !alamatManual
                if (isiKolom) {
                    // Kalau wilayah sudah dipilih, kolom cukup berisi nama jalannya.
                    // Hasil yang hanya nama wilayah tidak diisikan supaya tidak tertulis dua kali.
                    val hanyaWilayah = wilayah.data.values.any { it.equals(jalan, true) }
                    isiAlamatOtomatis(
                        if (wilayah.data.isEmpty()) alamat else if (hanyaWilayah) "" else jalan
                    )
                    alamatManual = false
                    binding.tvAlamatPin.text = "Alamat dari pin: $alamat"
                } else {
                    binding.tvAlamatPin.text = "Alamat dari pin: $alamat\n" +
                            "(Kolom jalan diisi manual. Tekan \"Isi jalan dari pin\" untuk menggantinya.)"
                }
            },
            onGagal = {
                if (isFinishing || isDestroyed || id != idPermintaan) return@cari
                binding.tvAlamatPin.text =
                    "Alamat tidak bisa dibaca (cek internet). Isi alamat secara manual."
            })
    }

    private fun isiAlamatOtomatis(teks: String) {
        sedangIsiOtomatis = true
        binding.etAlamat.setText(teks)
        sedangIsiOtomatis = false
    }

    // ------------------------------------------------------------------
    //  Simpan
    // ------------------------------------------------------------------

    private fun simpan() {
        binding.tilNama.error = null
        binding.tilAlamat.error = null

        val nama = binding.etNama.text?.toString()?.trim().orEmpty()
        val alamat = binding.etAlamat.text?.toString()?.trim().orEmpty()
        if (nama.isEmpty()) {
            binding.tilNama.error = "Nama bengkel wajib diisi"
            return
        }
        if (alamat.isEmpty()) {
            binding.tilAlamat.error = "Nama jalan wajib diisi"
            return
        }
        // Bengkel baru wajib punya wilayah; bengkel lama boleh tetap tanpa wilayah
        if (idBengkel == null && wilayah.data.isEmpty() && !wilayah.gagalMuat) {
            wilayah.tampilkanError("Wajib diisi")
            binding.scroll.smoothScrollTo(0, 0)
            return
        }
        wilayah.tampilkanError(null)
        if (!lokasiDiatur) {
            toast("Tentukan lokasi dulu: geser peta sampai pin tepat di bengkel, atau tekan Gunakan lokasi saya", panjang = true)
            return
        }

        val c = binding.map.mapboxMap.cameraState.center
        val data = hashMapOf<String, Any>(
            "nama" to nama,
            "alamat" to alamatLengkap(alamat),
            "jalan" to alamat,
            "telepon" to binding.etTelepon.text?.toString()?.trim().orEmpty(),
            "jamOperasional" to binding.etJam.text?.toString()?.trim().orEmpty(),
            "lokasi" to GeoPoint(c.latitude(), c.longitude()),
            "aktif" to binding.swAktif.isChecked,
            "wilayah" to wilayah.data
        )

        binding.btnSimpan.isEnabled = false
        val koleksi = db.collection(BengkelActivityCustomer.KOLEKSI_BENGKEL)
        val id = idBengkel
        val tugas = if (id == null) {
            data["createdAt"] = FieldValue.serverTimestamp()
            koleksi.add(data)
        } else {
            data["updatedAt"] = FieldValue.serverTimestamp()
            koleksi.document(id).update(data)
        }
        tugas
            .addOnSuccessListener {
                toast(if (id == null) "Bengkel ditambahkan" else "Bengkel diperbarui")
                finish()
            }
            .addOnFailureListener {
                binding.btnSimpan.isEnabled = true
                toast("Gagal menyimpan: ${it.message}", panjang = true)
            }
    }

    /** Alamat yang ditampilkan ke pelanggan: jalan diikuti wilayahnya. */
    private fun alamatLengkap(jalan: String): String {
        val kecamatan = wilayah.data["kecamatan"] ?: return jalan
        // Alamat lama dari peta sudah memuat wilayah: jangan ditulis dua kali
        return if (jalan.contains(", $kecamatan", true)) jalan else "$jalan, ${wilayah.teks()}"
    }

    override fun onDestroy() {
        jadwalCari?.let { handler.removeCallbacks(it) }
        idPermintaan++ // batalkan hasil pencarian alamat yang masih berjalan
        super.onDestroy()
    }

    private fun toast(msg: String, panjang: Boolean = false) =
        Toast.makeText(this, msg, if (panjang) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}