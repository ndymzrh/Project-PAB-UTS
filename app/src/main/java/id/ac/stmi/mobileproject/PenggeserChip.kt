package id.ac.stmi.mobileproject

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat

/**
 * Pil penanda filter yang bergeser (dan melebar atau menyempit) dari chip lama ke chip baru,
 * seperti penanda di bilah bawah. Pil digambar sebagai latar wadah chip, jadi berada di bawah
 * teks; chip yang terpilih cukup dibuat transparan lalu memanggil [pilih].
 */
object PenggeserChip {
    /** [isiLain] = warna isi chip yang tidak terpilih; digambar di sini supaya pil bisa lewat di atasnya. */
    fun pilih(chip: View, isiLain: Int = R.color.bk_surface) {
        val wadah = chip.parent as? ViewGroup ?: return
        val pil = (wadah.getTag(R.id.tag_pil_chip) as? PilChip) ?: PilChip(
            ContextCompat.getColor(chip.context, R.color.bk_primary),
            20f * chip.resources.displayMetrics.density,
            wadah
        ).also {
            wadah.setTag(R.id.tag_pil_chip, it)
            wadah.background = it
            wadah.setWillNotDraw(false)
            wadah.clipChildren = false
            // Lebar chip berubah (teks "Aktif (3)" ikut angka) tanpa ganti pilihan: pil ikut menempel
            wadah.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> it.rapatkan() }
        }
        pil.isi.color = ContextCompat.getColor(chip.context, isiLain)
        pil.keChip(chip)
    }
}

internal class PilChip(warna: Int, private val radius: Float, private val wadah: ViewGroup) : Drawable() {
    private val cat = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = warna }
    val isi = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sekarang = RectF()
    private var dari = RectF()
    private var tujuan = RectF()
    private var chip: View? = null
    private var ada = false
    private var animator: ValueAnimator? = null

    fun keChip(baru: View) {
        chip = baru
        if (baru.width == 0) {
            baru.post { if (chip === baru) keChip(baru) }
            return
        }
        val target = RectF(baru.left.toFloat(), baru.top.toFloat(), baru.right.toFloat(), baru.bottom.toFloat())
        if (!ada || !baru.context.animatorsEnabled()) {
            ada = true
            animator?.cancel()
            sekarang.set(target)
            tujuan.set(target)
            invalidateSelf()
            return
        }
        if (target == tujuan) return
        animator?.cancel()
        dari = RectF(sekarang)
        tujuan = target
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300L
            interpolator = PathInterpolator(0.2f, 0.9f, 0.25f, 1.08f)
            addUpdateListener {
                val t = it.animatedFraction
                sekarang.set(
                    dari.left + (tujuan.left - dari.left) * t,
                    dari.top + (tujuan.top - dari.top) * t,
                    dari.right + (tujuan.right - dari.right) * t,
                    dari.bottom + (tujuan.bottom - dari.bottom) * t
                )
                invalidateSelf()
            }
            start()
        }
    }

    /** Dipanggil saat tata letak wadah berubah; hanya menempel bila tidak sedang bergeser. */
    fun rapatkan() {
        val c = chip ?: return
        if (animator?.isRunning == true || c.width == 0) return
        val target = RectF(c.left.toFloat(), c.top.toFloat(), c.right.toFloat(), c.bottom.toFloat())
        if (target != tujuan) {
            tujuan.set(target)
            sekarang.set(target)
            invalidateSelf()
        }
    }

    override fun draw(canvas: Canvas) {
        // Isi semua chip lebih dulu, lalu pil yang bergeser di atasnya (teks chip tetap di atas keduanya)
        for (i in 0 until wadah.childCount) {
            val c = wadah.getChildAt(i)
            if (c.visibility == View.VISIBLE) {
                canvas.drawRoundRect(c.left.toFloat(), c.top.toFloat(), c.right.toFloat(), c.bottom.toFloat(), radius, radius, isi)
            }
        }
        if (ada && !sekarang.isEmpty) canvas.drawRoundRect(sekarang, radius, radius, cat)
    }

    override fun setAlpha(alpha: Int) { cat.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { cat.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
