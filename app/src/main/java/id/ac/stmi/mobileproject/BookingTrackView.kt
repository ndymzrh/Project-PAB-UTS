package id.ac.stmi.mobileproject

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.text.TextPaint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.DrawableCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Garis waktu horizontal status booking: 4 titik (Dibuat, Konfirmasi, Diservis, Selesai)
 * dengan ikon mobil yang berjalan ke langkah terakhir. Booking ditolak/dibatalkan berhenti
 * di titik gagal dan berwarna merah. Mode compact dipakai di kartu daftar (tanpa label).
 */
class BookingTrackView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** Dipanggil saat satu titik diketuk, dengan indeks langkah 0..3. */
    var onStepClick: ((Int) -> Unit)? = null

    var compact: Boolean = false
        set(value) { field = value; requestLayout(); invalidate() }

    var selectedStep: Int = -1
        set(value) { field = value; invalidate() }

    private var reached = 0
    private var failed = false
    private var failedLabel = "Ditolak"
    private var animPos = 0f
    private var animator: ValueAnimator? = null
    private var sudahTampil = false
    private var tekanIdx = -1
    private var tekanNilai = 0f
    private var tekanAnim: ValueAnimator? = null
    private val segitiga = Path()

    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.poppins_medium) ?: Typeface.DEFAULT
    }

    private val ikonLangkah = intArrayOf(
        R.drawable.ic_receipt, R.drawable.ic_svc_check, R.drawable.ic_build, R.drawable.ic_flag
    )
    private val labelLangkah = arrayOf("Dibuat", "Konfirmasi", "Diservis", "Selesai")

    private fun dp(v: Float) = v * density

    private fun warna(id: Int) = ContextCompat.getColor(context, id)

    /**
     * [reachedIndex]: langkah terakhir yang dicapai (atau langkah tempat booking gagal).
     * Animasi mobil hanya dijalankan saat pertama kali tampil atau saat langkah berubah.
     */
    fun setState(reachedIndex: Int, isFailed: Boolean, labelGagal: String = "Ditolak") {
        val target = reachedIndex.coerceIn(0, 3)
        val berubah = target != reached || isFailed != failed
        reached = target
        failed = isFailed
        failedLabel = labelGagal
        contentDescription = deskripsi()
        animator?.cancel()
        val reduce = !animasiAktif()
        if (reduce || compact || (sudahTampil && !berubah)) {
            animPos = target.toFloat()
            sudahTampil = true
            invalidate()
            return
        }
        val dari = if (sudahTampil) animPos else 0f
        sudahTampil = true
        animator = ValueAnimator.ofFloat(dari, target.toFloat()).apply {
            duration = (450L + 350L * target).coerceAtMost(1400L)
            startDelay = 150L
            interpolator = DecelerateInterpolator()
            addUpdateListener { animPos = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun animasiAktif() = android.provider.Settings.Global.getFloat(
        context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f
    ) != 0f

    private fun animasiTekan(ke: Float) {
        tekanAnim?.cancel()
        if (!animasiAktif()) { tekanNilai = ke; if (ke == 0f) tekanIdx = -1; invalidate(); return }
        tekanAnim = ValueAnimator.ofFloat(tekanNilai, ke).apply {
            duration = if (ke > 0f) 90L else 260L
            interpolator = if (ke > 0f) DecelerateInterpolator() else OvershootInterpolator(3.2f)
            addUpdateListener { tekanNilai = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    if (ke == 0f) tekanIdx = -1
                }
            })
            start()
        }
    }

    private fun deskripsi(): String {
        val nama = if (failed && reached >= 0) failedLabel else labelLangkah[reached]
        return "Status booking: $nama, langkah ${reached + 1} dari 4"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = if (compact) dp(44f) else dp(104f)
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            h.toInt()
        )
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun pusatX(i: Int): Float =
        if (compact) dp(9f) + (width - dp(18f)) * i / 3f else width * (0.125f + 0.25f * i)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = if (compact) dp(9f) else dp(18f)
        val carSize = if (compact) dp(16f) else dp(24f)
        val cy = if (compact) height - radius - dp(2f) else dp(26f) + dp(6f) + radius
        val tebal = if (compact) dp(3f) else dp(4f)

        val abu = warna(R.color.bk_track_grey)
        val selesaiWarna = warna(R.color.bk_naik)
        val aksen = warna(R.color.bk_accent)
        val bahaya = warna(R.color.bk_bahaya)
        val onTitik = warna(R.color.bk_on_titik)
        val netral = warna(R.color.bk_chip_neutral)
        val teksSekunder = warna(R.color.bk_text_secondary)
        val teksUtama = warna(R.color.bk_text_primary)

        val warnaIsi = if (failed) bahaya else selesaiWarna
        linePaint.strokeWidth = tebal
        linePaint.color = abu
        canvas.drawLine(pusatX(0), cy, pusatX(3), cy, linePaint)
        if (animPos > 0f) {
            linePaint.color = warnaIsi
            val x2 = pusatX(0) + (pusatX(3) - pusatX(0)) * (animPos / 3f)
            canvas.drawLine(pusatX(0), cy, x2, cy, linePaint)
        }

        for (i in 0..3) {
            val x = pusatX(i)
            canvas.save()
            if (i == tekanIdx) {
                val sk = 1f - 0.14f * tekanNilai
                canvas.scale(sk, sk, x, cy)
            }
            val sampai = animPos >= i - 0.02f
            val akhir = i == reached
            val warnaTitik: Int
            val warnaIkon: Int
            if (!sampai || i > reached) {
                warnaTitik = netral
                warnaIkon = teksSekunder
            } else if (akhir && failed) {
                warnaTitik = bahaya
                warnaIkon = onTitik
            } else if (akhir && reached < 3) {
                warnaTitik = aksen
                warnaIkon = onTitik
            } else {
                warnaTitik = selesaiWarna
                warnaIkon = onTitik
            }
            fillPaint.color = warnaTitik
            canvas.drawCircle(x, cy, radius, fillPaint)
            if (warnaTitik == netral) {
                strokePaint.color = abu
                strokePaint.strokeWidth = dp(1.5f)
                canvas.drawCircle(x, cy, radius - dp(0.75f), strokePaint)
            }
            if (!compact) {
                val res = if (akhir && failed && sampai) R.drawable.ic_status_cross_polos else ikonLangkah[i]
                gambarIkon(canvas, res, x, cy, dp(18f), warnaIkon)
            }
            if (i == selectedStep && !compact) {
                strokePaint.color = warnaTitik
                strokePaint.strokeWidth = dp(2f)
                canvas.drawCircle(x, cy, radius + dp(4f), strokePaint)
            }
            if (!compact) {
                labelPaint.textSize = dp(11.5f)
                val nama = if (akhir && failed && sampai) failedLabel else labelLangkah[i]
                labelPaint.color = if (sampai && i <= reached) teksUtama else teksSekunder
                labelPaint.isFakeBoldText = i == selectedStep
                canvas.drawText(nama, x, cy + radius + dp(18f), labelPaint)
                gambarSegitiga(canvas, x, cy + radius + dp(28f), i == selectedStep,
                    if (i == selectedStep) aksen else teksSekunder)
            }
            canvas.restore()
        }

        val carX = pusatX(0) + (pusatX(3) - pusatX(0)) * (animPos / 3f)
        val carWarna = when {
            failed && animPos >= reached - 0.02f -> bahaya
            reached == 3 && animPos >= 2.98f -> selesaiWarna
            else -> aksen
        }
        val carY = cy - radius - dp(if (compact) 3f else 6f) - carSize / 2f
        gambarIkon(canvas, R.drawable.ic_car_samping, carX, carY, carSize, carWarna)
    }

    /** Penanda kecil di bawah label: menunjuk ke bawah saat tertutup, ke atas saat detailnya terbuka. */
    private fun gambarSegitiga(canvas: Canvas, cx: Float, cy: Float, terbuka: Boolean, warna: Int) {
        val l = dp(4.5f)
        val t = dp(3f)
        segitiga.reset()
        if (terbuka) {
            segitiga.moveTo(cx - l, cy + t / 2f); segitiga.lineTo(cx + l, cy + t / 2f); segitiga.lineTo(cx, cy - t)
        } else {
            segitiga.moveTo(cx - l, cy - t / 2f); segitiga.lineTo(cx + l, cy - t / 2f); segitiga.lineTo(cx, cy + t)
        }
        segitiga.close()
        fillPaint.color = warna
        canvas.drawPath(segitiga, fillPaint)
    }

    private fun gambarIkon(canvas: Canvas, res: Int, cx: Float, cy: Float, ukuran: Float, warna: Int) {
        val d = ContextCompat.getDrawable(context, res)?.mutate() ?: return
        val w = DrawableCompat.wrap(d)
        DrawableCompat.setTint(w, warna)
        val s = (ukuran / 2f).toInt()
        w.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
        w.draw(canvas)
    }

    private var downX = 0f
    private var downY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (compact || onStepClick == null) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x; downY = event.y
                tekanIdx = (event.x / (width / 4f)).toInt().coerceIn(0, 3)
                animasiTekan(1f)
                return true
            }
            MotionEvent.ACTION_CANCEL -> { animasiTekan(0f); return true }
            MotionEvent.ACTION_UP -> {
                animasiTekan(0f)
                if (kotlin.math.abs(event.x - downX) < dp(12f) && kotlin.math.abs(event.y - downY) < dp(12f)) {
                    val i = (event.x / (width / 4f)).toInt().coerceIn(0, 3)
                    onStepClick?.invoke(i)
                    performClick()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    companion object {
        private val format by lazy { SimpleDateFormat("d MMM yyyy, HH.mm", Locale("id", "ID")) }
        fun jam(date: Date?): String = date?.let { format.format(it) }.orEmpty()
    }
}

val BookingRecord.gagal: Boolean
    get() = status == BookingStatus.DITOLAK || status == BookingStatus.DIBATALKAN

/** Langkah terakhir yang dicapai, atau langkah tempat booking berhenti bila ditolak/dibatalkan. */
val BookingRecord.langkahTerakhir: Int
    get() = when (status) {
        BookingStatus.MENUNGGU_KONFIRMASI -> 0
        BookingStatus.DIKONFIRMASI -> 1
        BookingStatus.SEDANG_DISERVIS -> 2
        BookingStatus.SELESAI -> 3
        BookingStatus.DITOLAK, BookingStatus.DIBATALKAN -> when {
            inServiceAt != null -> 3
            confirmedAt != null -> 2
            else -> 1
        }
    }

val BookingRecord.labelGagal: String
    get() = when {
        status == BookingStatus.DIBATALKAN -> "Dibatalkan"
        // Ditolak setelah sempat dikonfirmasi: dari sisi pelanggan bengkel yang membatalkan
        confirmedAt != null -> "Dibatalkan bengkel"
        else -> "Ditolak"
    }

/** Label pendek untuk titik di garis waktu, yang sempit dan menimpa label tetangga bila panjang. */
val BookingRecord.labelGagalSingkat: String
    get() = if (labelGagal == "Ditolak") "Ditolak" else "Dibatalkan"

/** Label status untuk pelanggan; beda dari [BookingStatus.label] hanya pada booking yang dibatalkan bengkel. */
val BookingRecord.labelStatus: String
    get() = if (status == BookingStatus.DITOLAK) labelGagal else status.label

/** Judul, waktu, dan keterangan untuk langkah [i] saat diketuk. */
fun BookingRecord.detailLangkah(i: Int): Triple<String, String, String> {
    val akhir = langkahTerakhir
    val judul = listOf("Booking dibuat", "Dikonfirmasi", "Sedang diservis", "Servis selesai")
    if (gagal && i == akhir) {
        val ket = if (status == BookingStatus.DIBATALKAN) "Booking ini telah dibatalkan."
        else "Maaf, booking ini tidak dapat diproses oleh bengkel."
        return Triple(labelGagal, jamAtauTidakAda(updatedAt), ket)
    }
    if (i > akhir) {
        if (gagal) {
            return Triple("Tidak dilanjutkan", "",
                "Booking ${labelGagal.lowercase()} sebelum sampai langkah ini.")
        }
        val (j, k) = when (i) {
            1 -> "Menunggu konfirmasi" to "Bengkel akan memeriksa dan menyetujui jadwal Anda."
            2 -> "Belum diservis" to "Kendaraan dikerjakan teknisi setelah Anda datang sesuai jadwal."
            else -> "Belum selesai" to "Invoice dan points tersedia setelah servis selesai."
        }
        return Triple(j, "", k)
    }
    return when (i) {
        0 -> Triple(judul[0], jamAtauTidakAda(createdAt),
            "Booking diterima di $workshopName, $scheduleText.")
        1 -> Triple(judul[1], jamAtauTidakAda(confirmedAt),
            "Jadwal Anda sudah disetujui bengkel.")
        2 -> Triple(judul[2], jamAtauTidakAda(inServiceAt),
            if (technicianName.isBlank()) "Kendaraan Anda sedang dikerjakan."
            else "Kendaraan Anda dikerjakan oleh teknisi $technicianName.")
        else -> Triple(judul[3], jamAtauTidakAda(completedAt),
            "Servis selesai. Invoice dan points Anda sudah tersedia.")
    }
}

private fun jamAtauTidakAda(t: com.google.firebase.Timestamp?): String =
    if (t == null) "Waktu tidak tercatat" else BookingTrackView.jam(t.toDate())
