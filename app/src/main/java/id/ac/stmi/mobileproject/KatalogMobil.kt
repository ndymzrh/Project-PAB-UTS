package id.ac.stmi.mobileproject

import android.os.Handler
import android.os.Looper
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.textfield.TextInputLayout
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Katalog merek dan tipe mobil (koleksi "katalog_mobil", satu dokumen per merek).
 *
 * Dibaca lewat Firestore REST API (HTTP GET + JSON), dengan ID token pengguna yang sedang
 * login sebagai Authorization. Menambah tipe cukup lewat Firebase Console, tanpa update aplikasi.
 */
object KatalogMobil {

    const val KOLEKSI = "katalog_mobil"

    private val executor = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Dipakai bila katalog belum bisa dimuat. */
    private val MEREK_CADANGAN: List<String> get() = DATA_AWAL.keys.toList()

    private val DATA_AWAL: Map<String, List<String>> = linkedMapOf(
        "Toyota" to listOf(
            "Agya", "Alphard", "Avanza", "bZ4X", "C-HR", "Calya", "Camry", "Corolla Altis", "Corolla Cross", "Dyna", "Etios Valco", "Fortuner", "GR Yaris", "GR86", "Hiace", "Hilux", "Kijang", "Kijang Innova", "Kijang Innova Zenix", "Land Cruiser", "Limo", "NAV1", "Raize", "Rush", "Sienta", "Soluna", "Starlet", "Supra", "Urban Cruiser", "Veloz", "Vellfire", "Vios", "Voxy", "Yaris", "Yaris Cross"
        ),
        "Honda" to listOf(
            "Accord", "BR-V", "Brio", "City", "City Hatchback", "Civic", "CR-V", "CR-Z", "e:N1", "Freed", "HR-V", "Jazz", "Mobilio", "Odyssey", "Step WGN", "Stream", "WR-V"
        ),
        "Daihatsu" to listOf(
            "Ayla", "Ceria", "Espass", "Feroza", "Gran Max", "Luxio", "Rocky", "Sigra", "Sirion", "Taft", "Taruna", "Terios", "Xenia", "Zebra"
        ),
        "Suzuki" to listOf(
            "Aerio", "APV", "Baleno", "Carry", "Celerio", "Ciaz", "Ertiga", "Escudo", "Esteem", "Every", "Fronx", "Grand Vitara", "Ignis", "Jimny", "Karimun", "Karimun Wagon R", "Katana", "Mega Carry", "S-Cross", "S-Presso", "Splash", "Swift", "SX4", "XL7"
        ),
        "Mitsubishi" to listOf(
            "Colt Diesel", "Colt T120SS", "Delica", "Destinator", "Eterna", "Grandis", "Kuda", "L200 Strada", "L300", "Lancer", "Maven", "Mirage", "Outlander", "Outlander PHEV", "Outlander Sport", "Pajero", "Pajero Sport", "Triton", "Xforce", "Xpander", "Xpander Cross"
        ),
        "Nissan" to listOf(
            "Evalia", "Grand Livina", "Juke", "Kicks", "Leaf", "Livina", "Magnite", "March", "Navara", "Serena", "Teana", "Terra", "Terrano", "X-Trail"
        ),
        "Datsun" to listOf(
            "Cross", "GO", "GO+ Panca"
        ),
        "Mazda" to listOf(
            "Biante", "BT-50", "CX-3", "CX-30", "CX-5", "CX-60", "CX-7", "CX-8", "CX-80", "CX-9", "Mazda2", "Mazda3", "Mazda6", "Mazda8", "MX-5", "Vantrend"
        ),
        "Hyundai" to listOf(
            "Accent", "Atoz", "Avega", "Creta", "Getz", "Grand i10", "H-1", "i20", "Ioniq 5", "Ioniq 6", "Kona Electric", "Palisade", "Santa Fe", "Stargazer", "Staria", "Trajet", "Tucson"
        ),
        "Kia" to listOf(
            "Carens", "Carnival", "EV6", "EV9", "Grand Sedona", "Picanto", "Pregio", "Rio", "Seltos", "Sonet", "Sorento", "Sportage", "Visto"
        ),
        "Wuling" to listOf(
            "Air ev", "Almaz", "BinguoEV", "Cloud EV", "Confero", "Cortez", "Formo"
        ),
        "Chery" to listOf(
            "Omoda 5", "Omoda E5", "Tiggo 5X", "Tiggo 7 Pro", "Tiggo 8", "Tiggo 8 Pro", "Tiggo Cross", "J6"
        ),
        "BYD" to listOf(
            "Atto 1", "Atto 3", "Dolphin", "M6", "Seal", "Sealion 7"
        ),
        "MG" to listOf(
            "MG 4 EV", "MG 5 GT", "MG HS", "MG VS HEV", "MG ZS", "MG ZS EV", "MGS5 EV", "MGS6 EV"
        ),
        "GWM" to listOf(
            "Haval H6", "Haval Jolion", "Ora 03", "Tank 300", "Tank 500"
        ),
        "Jaecoo" to listOf(
            "J5", "J7", "J8"
        ),
        "DFSK" to listOf(
            "Gelora", "Glory 560", "Glory 580", "Seres E1", "Super Cab"
        ),
        "Isuzu" to listOf(
            "D-Max", "Elf", "MU-X", "Panther", "Traga"
        ),
        "Lexus" to listOf(
            "ES", "GS", "IS", "LM", "LS", "LX", "NX", "RX", "RZ", "UX"
        ),
        "Subaru" to listOf(
            "BRZ", "Crosstrek", "Forester", "Impreza", "Outback", "WRX", "XV"
        ),
        "Volkswagen" to listOf(
            "Golf", "ID. Buzz", "Polo", "Scirocco", "T-Cross", "Tiguan", "Touran"
        ),
        "BMW" to listOf(
            "Seri 1", "Seri 2", "Seri 3", "Seri 5", "Seri 7", "X1", "X3", "X4", "X5", "X6", "X7", "i4", "i5", "iX", "iX1"
        ),
        "Mercedes-Benz" to listOf(
            "A-Class", "B-Class", "C-Class", "E-Class", "S-Class", "CLA", "GLA", "GLB", "GLC", "GLE", "GLS", "G-Class", "V-Class", "EQA", "EQB", "EQE", "EQS"
        )
    )

    private const val LAINNYA = "Lainnya"

    /** Hasil [cocokkan]: ejaan yang disimpan, atau pesan untuk kolom yang salah. */
    data class HasilCek(
        val merek: String,
        val model: String,
        val salahMerek: String? = null,
        val salahModel: String? = null
    ) {
        val sah get() = salahMerek == null && salahModel == null
    }

    /** "CR-V", "crv", dan "Cr V" dianggap nama yang sama. */
    private fun kunci(nama: String) = nama.lowercase().filter { it.isLetterOrDigit() || it == '+' }

    /**
     * Isian di luar katalog hanya diterima bila pengguna memilih "Lainnya",
     * dan tetap ditolak bila modelnya ternyata milik merek lain.
     */
    fun cocokkan(
        katalog: Map<String, List<String>>,
        merek: String,
        model: String,
        merekBebas: Boolean,
        modelBebas: Boolean
    ): HasilCek {
        val asli = HasilCek(merek, model)
        if (katalog.isEmpty()) return asli   // katalog gagal dimuat: jangan menghalangi pengguna

        val merekKatalog = katalog.keys.firstOrNull { kunci(it) == kunci(merek) }
            ?: return if (merekBebas) asli else asli.copy(salahMerek = PESAN_PILIH)

        val dikenal = katalog.getValue(merekKatalog).firstOrNull { kunci(it) == kunci(model) }
        if (dikenal != null) return HasilCek(merekKatalog, dikenal)

        val pemilik = katalog.entries.firstOrNull { (_, tipe) -> tipe.any { kunci(it) == kunci(model) } }?.key
        val salah = when {
            pemilik != null -> "$model adalah model $pemilik"
            !merekBebas && !modelBebas -> PESAN_PILIH
            else -> null
        }
        return HasilCek(merekKatalog, model, salahModel = salah)
    }

    private const val PESAN_PILIH = "Pilih dari daftar, atau pilih Lainnya"

    fun muat(onHasil: (Map<String, List<String>>) -> Unit, onGagal: () -> Unit) {
        val pengguna = FirebaseAuth.getInstance().currentUser ?: return onGagal()
        val idProyek = FirebaseApp.getInstance().options.projectId ?: return onGagal()
        pengguna.getIdToken(false)
            .addOnSuccessListener { hasilToken ->
                val token = hasilToken.token ?: return@addOnSuccessListener onGagal()
                executor.execute {
                    val katalog = runCatching { ambil(idProyek, token) }.getOrNull()
                    main.post { if (katalog.isNullOrEmpty()) onGagal() else onHasil(katalog) }
                }
            }
            .addOnFailureListener { onGagal() }
    }

    private fun ambil(idProyek: String, token: String): Map<String, List<String>>? {
        val url = URL(
            "https://firestore.googleapis.com/v1/projects/$idProyek" +
                    "/databases/(default)/documents/$KOLEKSI?pageSize=100"
        )
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val dokumen = JSONObject(body).optJSONArray("documents") ?: return null
            val hasil = sortedMapOf<String, List<String>>(String.CASE_INSENSITIVE_ORDER)
            for (i in 0 until dokumen.length()) {
                val field = dokumen.getJSONObject(i).optJSONObject("fields") ?: continue
                val merek = field.optJSONObject("nama")?.optString("stringValue").orEmpty()
                if (merek.isBlank()) continue
                val isi = field.optJSONObject("tipe")?.optJSONObject("arrayValue")
                    ?.optJSONArray("values")
                hasil[merek] = (0 until (isi?.length() ?: 0))
                    .map { isi!!.getJSONObject(it).optString("stringValue") }
                    .filter { it.isNotBlank() }
                    .sorted()
            }
            return hasil
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Menambahkan isi [DATA_AWAL] yang belum ada di database, baik merek maupun tipe.
     * Data yang sudah ada (termasuk tambahan manual dari Console) tidak dihapus.
     */
    fun isiDataAwal(onSelesai: (merekBaru: Int, tipeBaru: Int) -> Unit, onGagal: (String) -> Unit) {
        val db = FirebaseFirestore.getInstance()
        db.collection(KOLEKSI).get()
            .addOnSuccessListener { ada ->
                val lama = ada.documents.associate { d ->
                    d.id to (d.get("tipe") as? List<*>).orEmpty().toSet()
                }
                var merekBaru = 0
                var tipeBaru = 0
                val batch = db.batch()
                DATA_AWAL.forEach { (merek, tipe) ->
                    val kurang = tipe.filter { it !in lama[merek].orEmpty() }
                    if (kurang.isEmpty()) return@forEach
                    if (merek !in lama) merekBaru++
                    tipeBaru += kurang.size
                    batch.set(
                        db.collection(KOLEKSI).document(merek),
                        mapOf("nama" to merek, "tipe" to FieldValue.arrayUnion(*kurang.toTypedArray())),
                        SetOptions.merge()
                    )
                }
                batch.commit()
                    .addOnSuccessListener { onSelesai(merekBaru, tipeBaru) }
                    .addOnFailureListener { onGagal(it.message.orEmpty()) }
            }
            .addOnFailureListener { onGagal(it.message.orEmpty()) }
    }

    /**
     * Sambungkan kolom Merek dan Model: daftar model mengikuti merek yang dipilih.
     * Mengembalikan pemeriksa untuk dipanggil saat menyimpan; hasilnya null bila
     * isian ditolak (pesannya sudah ditampilkan di kolom).
     */
    fun pasang(
        layar: AppCompatActivity,
        kolomMerek: AutoCompleteTextView,
        kolomModel: AutoCompleteTextView,
        wadahMerek: TextInputLayout,
        wadahModel: TextInputLayout
    ): (String, String) -> Pair<String, String>? {
        var katalog: Map<String, List<String>> = emptyMap()
        var merekBebas = false
        var modelBebas = false

        fun daftar(isi: List<String>) =
            ArrayAdapter(layar, android.R.layout.simple_dropdown_item_1line, isi)

        fun perbaruiModel() {
            val merek = kolomMerek.text.toString().trim()
            val tipe = katalog.entries.firstOrNull { it.key.equals(merek, true) }?.value.orEmpty()
            kolomModel.setAdapter(daftar(if (tipe.isEmpty()) tipe else tipe + LAINNYA))
        }

        fun tampilkanMerek(merek: List<String>) =
            kolomMerek.setAdapter(daftar(merek + LAINNYA))

        tampilkanMerek(MEREK_CADANGAN)
        kolomMerek.doAfterTextChanged { perbaruiModel() }
        // "Lainnya" bukan nama merek/model: kosongkan kolom lalu buka keyboard
        fun ketikSendiri(kolom: AutoCompleteTextView, wadah: TextInputLayout, petunjuk: String) {
            kolom.setText("", false)
            wadah.helperText = petunjuk
            kolom.post {
                kolom.dismissDropDown()
                kolom.requestFocus()
                WindowCompat.getInsetsController(layar.window, kolom)
                    .show(WindowInsetsCompat.Type.ime())
            }
        }

        kolomModel.setOnItemClickListener { _, _, _, _ ->
            modelBebas = kolomModel.text.toString() == LAINNYA
            if (modelBebas) {
                ketikSendiri(kolomModel, wadahModel, "Ketik model mobil Anda")
            } else {
                wadahModel.helperText = null
            }
        }
        kolomMerek.setOnItemClickListener { _, _, _, _ ->
            wadahModel.helperText = null
            modelBebas = false
            merekBebas = kolomMerek.text.toString() == LAINNYA
            if (merekBebas) {
                kolomModel.setText("", false)
                ketikSendiri(kolomMerek, wadahMerek, "Ketik merek mobil Anda")
                return@setOnItemClickListener
            }
            wadahMerek.helperText = null
            // Model milik merek lain tidak berlaku lagi
            val tipe = katalog.entries
                .firstOrNull { it.key.equals(kolomMerek.text.toString(), true) }?.value ?: return@setOnItemClickListener
            if (kolomModel.text.toString() !in tipe) kolomModel.setText("", false)
        }

        muat(
            onHasil = {
                if (layar.isDestroyed) return@muat
                katalog = it
                tampilkanMerek(it.keys.toList())
                perbaruiModel()
            },
            onGagal = {
                if (!layar.isDestroyed) {
                    wadahModel.helperText = "Katalog belum bisa dimuat, ketik model secara manual"
                }
            })

        return { merek, model ->
            val hasil = cocokkan(katalog, merek, model, merekBebas, modelBebas)
            wadahMerek.error = hasil.salahMerek
            wadahModel.error = hasil.salahModel
            if (hasil.sah) hasil.merek to hasil.model else null
        }
    }
}
