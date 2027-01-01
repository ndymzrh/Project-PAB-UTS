package id.ac.stmi.mobileproject

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ColorDrawable
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import id.ac.stmi.mobileproject.databinding.ActivityChatBinding
import id.ac.stmi.mobileproject.databinding.ItemChatBotBinding
import id.ac.stmi.mobileproject.databinding.ItemChatUserBinding
import id.ac.stmi.mobileproject.databinding.SheetBantuanBinding

private const val PESAN_CS = "Halo Annova AutoCare, saya butuh bantuan."

/** Lembar pilihan dari ikon headset: tanya asisten, atau bicara dengan CS lewat WhatsApp. */
fun Context.tampilkanPilihanBantuan() {
    val sheet = BottomSheetDialog(this)
    val isi = SheetBantuanBinding.inflate(LayoutInflater.from(this))
    isi.pilihAsisten.setOnClickListener {
        sheet.dismiss()
        startActivity(Intent(this, ChatActivity::class.java))
    }
    isi.pilihWhatsapp.setOnClickListener {
        sheet.dismiss()
        bukaWhatsAppCS(PESAN_CS)
    }
    sheet.setContentView(isi.root)
    sheet.show()
}

/**
 * Isi obrolan disimpan di memori aplikasi (bukan per layar), jadi bertahan saat layar diputar
 * atau pengguna kembali ke Beranda lalu membuka chat lagi, termasuk bila jawaban sedang ditunggu.
 * Tidak disimpan di perangkat atau Firestore: hilang ketika aplikasi ditutup, atau bila akun berganti.
 */
class ChatViewModel {

    private var idBerikut = 1L
    private val sapaan = PesanChat(id = 0, dariPengguna = false, teks = "")

    var daftar: List<PesanChat> = listOf(sapaan)
        private set
    var pengamat: ((List<PesanChat>) -> Unit)? = null

    val menunggu: Boolean get() = daftar.any { it.memuat }
    val sudahBertanya: Boolean get() = daftar.any { it.dariPengguna }

    private fun ubah(baru: List<PesanChat>) {
        daftar = baru
        pengamat?.invoke(baru)
    }

    fun kirim(mentah: String) {
        val teks = mentah.trim().take(CHAT_MAKS_HURUF)
        if (teks.isEmpty() || menunggu) return

        val pertanyaan = PesanChat(idBerikut++, true, teks, ikutKonteks = true)
        val memuat = PesanChat(idBerikut++, false, "", memuat = true)
        val riwayat = riwayatUntukServer(daftar + pertanyaan)
        ubah(daftar + pertanyaan + memuat)

        AsistenClient.tanya(riwayat) { hasil ->
            val tanpaMemuat = daftar.filterNot { it.id == memuat.id }
            when (hasil) {
                is HasilAsisten.Jawaban -> ubah(
                    tanpaMemuat + PesanChat(idBerikut++, false, hasil.teks, ikutKonteks = true)
                )
                is HasilAsisten.Gagal -> ubah(
                    // Pertanyaan yang gagal tidak ikut dikirim lagi, supaya giliran user/model tetap selang-seling
                    tanpaMemuat.map { if (it.id == pertanyaan.id) it.copy(ikutKonteks = false) else it } +
                        PesanChat(idBerikut++, false, hasil.pesan, tawarkanCs = true)
                )
            }
        }
    }
}

/** Satu obrolan per akun selama aplikasi hidup. */
object ChatRiwayat {
    private var uid: String? = null
    private var model = ChatViewModel()

    fun untukAkunIni(): ChatViewModel {
        val sekarang = FirebaseAuth.getInstance().currentUser?.uid
        if (sekarang != uid) {
            uid = sekarang
            model = ChatViewModel()
        }
        return model
    }
}

class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private val model: ChatViewModel by lazy { ChatRiwayat.untukAkunIni() }
    private lateinit var adapter: ChatAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = false
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val kb = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            binding.header.setPadding(
                binding.header.paddingLeft, bars.top + (8 * resources.displayMetrics.density).toInt(),
                binding.header.paddingRight, binding.header.paddingBottom
            )
            v.setPadding(bars.left, 0, bars.right, maxOf(bars.bottom, kb))
            insets
        }

        adapter = ChatAdapter(
            sapaan = getString(R.string.chat_sapaan),
            mengetik = getString(R.string.chat_mengetik),
            onCs = { bukaWhatsAppCS(PESAN_CS) },
        )
        binding.rvChat.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        binding.rvChat.adapter = adapter
        binding.rvChat.itemAnimator = null
        binding.rvChat.background = latarBengkel()

        binding.btnBack.setOnClickListener { finish() }
        binding.btnCs.setOnClickListener { bukaWhatsAppCS(PESAN_CS) }
        binding.btnKirim.setOnClickListener { kirimDariKolom() }
        binding.etPesan.setOnEditorActionListener { _, aksi, _ ->
            if (aksi == EditorInfo.IME_ACTION_SEND) { kirimDariKolom(); true } else false
        }
        pasangSaran()
    }

    override fun onStart() {
        super.onStart()
        model.pengamat = { tampilkan(it) }
        tampilkan(model.daftar)
    }

    override fun onStop() {
        super.onStop()
        model.pengamat = null
    }

    /** Warna layar dengan pola peralatan bengkel berulang yang samar, seperti wallpaper obrolan. */
    private fun latarBengkel(): LayerDrawable {
        val pola = ContextCompat.getDrawable(this, R.drawable.pola_bengkel)!!
        val ubin = Bitmap.createBitmap(
            pola.intrinsicWidth.coerceAtLeast(1), pola.intrinsicHeight.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        pola.setBounds(0, 0, ubin.width, ubin.height)
        pola.draw(Canvas(ubin))
        val berulang = BitmapDrawable(resources, ubin).apply {
            setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
        return LayerDrawable(arrayOf(ColorDrawable(getColor(R.color.bk_bg_screen)), berulang))
    }

    private fun kirimDariKolom() {
        val teks = binding.etPesan.text.toString()
        if (teks.isBlank() || model.menunggu) return
        binding.etPesan.text?.clear()
        model.kirim(teks)
    }

    private fun tampilkan(daftar: List<PesanChat>) {
        adapter.submitList(daftar) { binding.rvChat.scrollToPosition(daftar.lastIndex) }
        val sibuk = model.menunggu
        binding.btnKirim.isEnabled = !sibuk
        binding.saran.visibility = if (model.sudahBertanya) View.GONE else View.VISIBLE
    }

    /** Pertanyaan yang sering diajukan, supaya pengguna tahu apa yang bisa ditanyakan. */
    private fun pasangSaran() {
        val saran = listOf(
            "Berapa harga ganti oli?",
            "Status booking saya?",
            "Jam buka bengkel?",
            "Berapa poin saya?",
        )
        val dp = resources.displayMetrics.density
        saran.forEach { teks ->
            val chip = TextView(this).apply {
                text = teks
                textSize = 13f
                setTextColor(getColor(R.color.bk_text_primary))
                setBackgroundResource(R.drawable.bg_chat_saran)
                minHeight = (40 * dp).toInt()
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
                isClickable = true
                isFocusable = true
                setOnClickListener { model.kirim(teks) }
            }
            binding.saranIsi.addView(
                chip,
                ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (8 * dp).toInt() }
            )
        }
    }
}

private class ChatAdapter(
    private val sapaan: String,
    private val mengetik: String,
    private val onCs: () -> Unit,
) : ListAdapter<PesanChat, RecyclerView.ViewHolder>(
    object : DiffUtil.ItemCallback<PesanChat>() {
        override fun areItemsTheSame(a: PesanChat, b: PesanChat) = a.id == b.id
        override fun areContentsTheSame(a: PesanChat, b: PesanChat) = a == b
    }
) {
    override fun getItemViewType(position: Int) = if (getItem(position).dariPengguna) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == 0) PenggunaHolder(ItemChatUserBinding.inflate(inflater, parent, false))
        else AsistenHolder(ItemChatBotBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val pesan = getItem(position)
        when (holder) {
            is PenggunaHolder -> holder.b.tvTeks.text = pesan.teks
            is AsistenHolder -> {
                holder.b.tvTeks.text = when {
                    pesan.memuat -> mengetik
                    pesan.id == 0L -> sapaan
                    else -> pesan.teks
                }
                holder.b.tvTeks.alpha = if (pesan.memuat) 0.7f else 1f
                holder.b.btnCs.visibility = if (pesan.tawarkanCs) View.VISIBLE else View.GONE
                holder.b.btnCs.setOnClickListener { onCs() }
            }
        }
    }

    private class PenggunaHolder(val b: ItemChatUserBinding) : RecyclerView.ViewHolder(b.root)
    private class AsistenHolder(val b: ItemChatBotBinding) : RecyclerView.ViewHolder(b.root)
}

/** Gelembung asisten di Beranda: setelah ditutup tidak muncul lagi sampai aplikasi dibuka ulang. */
object ChatGelembung {
    var ditutup = false
}
