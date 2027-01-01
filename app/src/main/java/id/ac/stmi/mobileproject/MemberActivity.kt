package id.ac.stmi.mobileproject

import android.animation.ValueAnimator
import android.graphics.Color
import android.os.Bundle
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.LayoutInflater
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityMemberBinding
import id.ac.stmi.mobileproject.databinding.ItemMemberTierBinding

/** Detail tingkat member: tingkat sekarang, progres ke tingkat berikutnya, dan syarat tiap tingkat. */
class MemberActivity : AppCompatActivity() {

    private lateinit var b: ActivityMemberBinding
    private var listener: ListenerRegistration? = null
    private var pecahanTampil = 0f          // posisi mobil dan isi bilah saat ini (0..1)
    private var animasiJalur: ValueAnimator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // Chip member di Akun membesar menjadi halaman ini (container transform)
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        window.sharedElementEnterTransition = transisiKontainer()
        window.sharedElementReturnTransition = transisiKontainer()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityMemberBinding.inflate(layoutInflater)
        setContentView(b.root)
        findViewById<android.view.View>(android.R.id.content).transitionName = TRANSISI_MEMBER
        // Tahan animasi sampai layar selesai disusun, supaya yang meluas adalah halaman utuh
        postponeEnterTransition()
        b.root.post { startPostponedEnterTransition() }
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        ViewCompat.setOnApplyWindowInsetsListener(b.main) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, 0, bars.right, bars.bottom)
            b.header.setPadding(
                b.header.paddingLeft, bars.top + (12 * resources.displayMetrics.density).toInt(),
                b.header.paddingRight, b.header.paddingBottom
            )
            insets
        }
        b.btnBack.setOnClickListener { finish() }
        tampilkan(0)
    }

    override fun onStart() {
        super.onStart()
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return finish()
        listener = BookingRepository.listenCustomerBookings(
            uid = uid,
            onResult = { tampilkan(TierMember.hitungSelesai(it)) },
            onError = { },
        )
    }

    override fun onStop() {
        listener?.remove()
        listener = null
        super.onStop()
    }

    private fun tampilkan(selesai: Int) {
        val tier = TierMember.untuk(selesai)
        val berikut = tier.berikutnya
        b.tvTier.text = tier.label
        b.tvJumlah.text = "$selesai servis selesai"

        if (berikut == null) {
            b.tvProgres.text = "Anda sudah di tingkat tertinggi."
        } else {
            b.tvProgres.text = "${berikut.minServis - selesai} servis lagi menuju ${berikut.label}"
        }
        posisikanJalur(selesai)

        b.daftarTier.removeAllViews()
        for (t in TierMember.entries) {
            val baris = ItemMemberTierBinding.inflate(LayoutInflater.from(this), b.daftarTier, false)
            baris.tvNama.text = t.label
            baris.tvSyarat.text =
                if (t.minServis == 0) "Semua pelanggan baru" else "Minimal ${t.minServis} servis selesai"
            baris.tvStatus.text = when {
                t == tier -> "Tingkat Anda"
                selesai >= t.minServis -> "Tercapai"
                else -> ""
            }
            b.daftarTier.addView(baris.root)
        }
    }

    private fun transisiKontainer() = MaterialContainerTransform().apply {
        addTarget(android.R.id.content)
        setAllContainerColors(ContextCompat.getColor(this@MemberActivity, R.color.bk_bg_screen))
        scrimColor = Color.TRANSPARENT
        duration = 350
    }

    /**
     * Satu bilah 0 sampai syarat tingkat tertinggi. Mobil dan isi bilah berjalan bersama dari posisi
     * sebelumnya ke posisi baru; label batas tingkat ditaruh menurut jumlah servis.
     */
    private fun posisikanJalur(selesai: Int) {
        val puncak = TierMember.entries.last().minServis
        val target = selesai.coerceIn(0, puncak).toFloat() / puncak
        val tingkat = TierMember.entries
        b.lbl0.text = "${tingkat[0].minServis}"
        b.lbl1.text = "${tingkat[1].minServis} ${tingkat[1].label.removePrefix("Member ")}"
        b.lbl2.text = "${tingkat[2].minServis} ${tingkat[2].label.removePrefix("Member ")}"

        b.jalur.post {
            val lebar = b.jalur.width.toFloat()
            fun taruh(pecahan: Float) {
                pecahanTampil = pecahan
                // Bilah dan mobil memakai satu patokan: tengah mobil tepat di ujung isi bilah
                b.progres.max = 1000
                b.progres.progress = (pecahan * 1000).toInt()
                val tepi = lebar - b.penandaMobil.width
                b.penandaMobil.translationX = (lebar * pecahan - b.penandaMobil.width / 2f).coerceIn(0f, tepi)
            }
            b.lbl1.post {
                val tengah = lebar * tingkat[1].minServis / puncak
                b.lbl1.translationX = (tengah - b.lbl1.width / 2f).coerceIn(0f, lebar - b.lbl1.width)
            }
            animasiJalur?.cancel()
            if (target == pecahanTampil) { taruh(target); return@post }
            animasiJalur = ValueAnimator.ofFloat(pecahanTampil, target).apply {
                duration = 900
                interpolator = DecelerateInterpolator()
                addUpdateListener { taruh(it.animatedValue as Float) }
                start()
            }
        }
    }

    override fun onDestroy() {
        animasiJalur?.cancel()
        super.onDestroy()
    }
}
