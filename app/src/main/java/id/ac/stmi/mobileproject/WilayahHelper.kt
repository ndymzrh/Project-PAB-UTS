package id.ac.stmi.mobileproject

import android.os.Handler
import android.os.Looper
import android.app.Dialog
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import id.ac.stmi.mobileproject.databinding.DialogWilayahBinding
import id.ac.stmi.mobileproject.databinding.IncludeWilayahAtasBinding
import id.ac.stmi.mobileproject.databinding.IncludeWilayahBinding
import id.ac.stmi.mobileproject.databinding.ItemLangkahBinding
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class Wilayah(val kode: String, val nama: String)

/** REST API wilayah Indonesia (https://wilayah.id), gratis tanpa kunci. */
object WilayahApi {

    private val executor = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val cache = HashMap<String, List<Wilayah>>()

    /** [jalur] contoh: "provinces" atau "regencies/31". Callback di thread utama. */
    fun muat(jalur: String, onHasil: (List<Wilayah>) -> Unit, onGagal: () -> Unit) {
        cache[jalur]?.let { return onHasil(it) }
        executor.execute {
            val hasil = runCatching { ambil(jalur) }.getOrNull()
            main.post {
                if (hasil.isNullOrEmpty()) onGagal()
                else {
                    cache[jalur] = hasil
                    onHasil(hasil)
                }
            }
        }
    }

    private fun ambil(jalur: String): List<Wilayah>? {
        val conn = URL("https://wilayah.id/api/$jalur.json").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val data = JSONObject(body).optJSONArray("data") ?: return null
            return (0 until data.length()).map {
                val w = data.getJSONObject(it)
                Wilayah(w.getString("code"), w.getString("name").trim())
            }
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Satu baris "Provinsi, Kota, Kecamatan, Kelurahan" (include_wilayah.xml). Saat diketuk,
 * muncul layar penuh dengan penanda tiap tingkat untuk memilih keempatnya berurutan. Pilihan baru dipakai setelah
 * kelurahan dipilih. [onSelesai] menerima nama dari kelurahan sampai provinsi.
 */
class PilihWilayah(
    private val layar: AppCompatActivity,
    private val binding: IncludeWilayahBinding,
    private val onSelesai: (List<String>) -> Unit = {}
) {
    /** Data tersimpan: nama tiap tingkat beserta kodenya. Kosong bila belum dipilih. */
    var data: Map<String, String> = emptyMap()
        private set

    /** True bila API gagal dimuat, supaya wilayah tidak diwajibkan. */
    var gagalMuat = false
        private set

    init {
        binding.etWilayah.setOnClickListener { buka() }
    }

    /** Mengisi dari data tersimpan. */
    fun isi(tersimpan: Map<*, *>) {
        data = tersimpan.entries
            .filter { it.key is String && (it.key as String).removeSuffix("Kode") in KUNCI && it.value is String }
            .associate { it.key as String to it.value as String }
        binding.etWilayah.setText(teks())
    }

    private fun nama(): List<String> = KUNCI.reversed().mapNotNull { data[it] }

    /** "Kelurahan, Kecamatan, Kota, Provinsi" */
    fun teks(): String = nama().joinToString(", ")

    fun tampilkanError(pesan: String?) {
        binding.tilWilayah.error = pesan
    }

    /** Pilihan tersimpan sebagai awal, supaya bisa diubah tanpa mulai dari provinsi. */
    private fun pilihanAwal(): MutableList<Wilayah> {
        val hasil = mutableListOf<Wilayah>()
        for (kunci in KUNCI) {
            val nama = data[kunci] ?: break
            val kode = data[kunci + "Kode"] ?: break
            hasil += Wilayah(kode, nama)
        }
        return hasil
    }

    private fun buka() {
        val dialog = Dialog(layar, R.style.Theme_MobileProject_HeaderGelap)
        val isi = DialogWilayahBinding.inflate(LayoutInflater.from(layar))
        val atas = IncludeWilayahAtasBinding.inflate(LayoutInflater.from(layar), isi.lvWilayah, false)
        dialog.setContentView(isi.root)
        dialog.window?.apply {
            statusBarColor = layar.getColor(R.color.bk_primary_dark)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        val terpilih = pilihanAwal()
        var tingkat = terpilih.size.coerceAtMost(KUNCI.lastIndex)
        var daftar = emptyList<Wilayah>()
        val tampil = mutableListOf<Wilayah>()
        var nomor = 0

        val adapter = object : ArrayAdapter<Wilayah>(layar, R.layout.item_wilayah, tampil) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val baris = (convertView ?: LayoutInflater.from(layar)
                    .inflate(R.layout.item_wilayah, parent, false)) as TextView
                val wilayah = tampil[position]
                val dipilih = terpilih.getOrNull(tingkat)?.kode == wilayah.kode
                baris.text = wilayah.nama
                baris.setTextColor(layar.getColor(if (dipilih) R.color.bk_accent else R.color.bk_text_primary))
                val centang = if (dipilih) layar.getDrawable(R.drawable.ic_svc_check)?.mutate() else null
                centang?.setTint(layar.getColor(R.color.bk_accent))
                baris.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, centang, null)
                return baris
            }
        }
        isi.lvWilayah.addHeaderView(atas.root, null, false)
        isi.lvWilayah.adapter = adapter

        fun saring() {
            val cari = isi.etCari.text.toString().trim()
            tampil.clear()
            tampil.addAll(daftar.filter { it.nama.contains(cari, true) })
            adapter.notifyDataSetChanged()
        }

        /** Penanda tiap tingkat: titik tersambung garis, tingkat yang dipilih dibingkai. */
        fun gambarLangkah(pindah: (Int) -> Unit) {
            atas.wadahLangkah.removeAllViews()
            val jumlah = maxOf(terpilih.size, tingkat + 1)
            for (i in 0 until jumlah) {
                val langkah = ItemLangkahBinding.inflate(LayoutInflater.from(layar), atas.wadahLangkah, false)
                val aktif = i == tingkat
                langkah.tvNama.text = terpilih.getOrNull(i)?.nama ?: "Pilih ${JUDUL[i]}"
                langkah.tvNama.setTextColor(layar.getColor(if (aktif) R.color.bk_accent else R.color.bk_text_primary))
                langkah.titik.setImageResource(if (aktif) R.drawable.bg_titik_aktif else R.drawable.bg_titik)
                langkah.garisAtas.isInvisible = i == 0
                langkah.garisBawah.isInvisible = i == jumlah - 1
                if (aktif) langkah.root.setBackgroundResource(R.drawable.bg_langkah_aktif)
                langkah.root.setOnClickListener { pindah(i) }
                atas.wadahLangkah.addView(langkah.root)
            }
            atas.btnUlang.isInvisible = terpilih.isEmpty()
        }

        fun muat() {
            val ini = ++nomor
            gambarLangkah { tingkat = it; muat() }
            atas.tvBagian.text = JUDUL[tingkat]
            isi.etCari.hint = "Cari " + JUDUL[tingkat].lowercase()
            isi.etCari.setText("")
            daftar = emptyList()
            saring()
            atas.tvStatus.text = "Memuat…"
            atas.tvStatus.isVisible = true
            val jalur = if (tingkat == 0) JALUR[0] else "${JALUR[tingkat]}/${terpilih[tingkat - 1].kode}"
            WilayahApi.muat(jalur,
                onHasil = {
                    if (ini != nomor) return@muat
                    daftar = it.sortedBy { w -> w.nama.lowercase() }
                    atas.tvStatus.isVisible = false
                    saring()
                },
                onGagal = {
                    if (ini != nomor) return@muat
                    gagalMuat = true
                    atas.tvStatus.text = "Gagal memuat. Ketuk untuk mencoba lagi."
                })
        }

        atas.tvStatus.setOnClickListener { if (atas.tvStatus.text.startsWith("Gagal")) muat() }
        atas.btnUlang.setOnClickListener {
            terpilih.clear()
            tingkat = 0
            muat()
        }
        isi.btnTutup.setOnClickListener { dialog.dismiss() }
        isi.etCari.doAfterTextChanged { saring() }
        isi.lvWilayah.setOnItemClickListener { _, _, posisi, _ ->
            val pilihan = tampil.getOrNull(posisi - isi.lvWilayah.headerViewsCount)
                ?: return@setOnItemClickListener
            // Ganti pilihan di satu tingkat: tingkat di bawahnya harus dipilih ulang
            if (terpilih.getOrNull(tingkat)?.kode != pilihan.kode) {
                while (terpilih.size > tingkat) terpilih.removeAt(terpilih.lastIndex)
                terpilih += pilihan
            }
            if (tingkat < KUNCI.lastIndex) {
                tingkat++
                muat()
            } else {
                data = buildMap {
                    terpilih.forEachIndexed { i, w ->
                        put(KUNCI[i], w.nama)
                        put(KUNCI[i] + "Kode", w.kode)
                    }
                }
                gagalMuat = false
                binding.etWilayah.setText(teks())
                binding.tilWilayah.error = null
                dialog.dismiss()
                onSelesai(nama())
            }
        }
        muat()
        dialog.show()
    }

    companion object {
        private val JALUR = listOf("provinces", "regencies", "districts", "villages")
        private val JUDUL = listOf("Provinsi", "Kabupaten/Kota", "Kecamatan", "Kelurahan/Desa")
        val KUNCI = listOf("provinsi", "kabupaten", "kecamatan", "kelurahan")
    }
}
