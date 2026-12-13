package id.ac.stmi.mobileproject

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import androidx.core.view.doOnPreDraw
import androidx.core.view.updateLayoutParams
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.CircularProgressIndicator
import kotlin.math.roundToInt

/**
 * Tombol yang mengecil jadi lingkaran berisi indikator selama proses berjalan.
 * Aman dipanggil berulang: startLoading() kedua diabaikan.
 */
class MorphButtonHelper(
    private val button: MaterialButton,
    private val indicator: CircularProgressIndicator
) {
    private var loading = false
    private var animator: ValueAnimator? = null

    // Keadaan asli tombol, disimpan sebelum diubah
    private var originalText: CharSequence = ""
    private var originalLayoutWidth = 0
    private var originalWidth = 0
    private var originalRadius = 0

    fun startLoading() {
        if (loading) return
        loading = true
        button.isClickable = false // cegah klik ganda selama animasi

        // Login otomatis memanggil ini sebelum tombol selesai di-layout
        if (button.isLaidOut) shrink() else button.doOnPreDraw { if (loading) shrink() }
    }

    fun stopLoading() {
        if (!loading) return
        loading = false
        cancelAnimator()
        indicator.animate().cancel()
        indicator.visibility = View.GONE

        // Belum sempat mengecil (tombol belum di-layout)
        if (originalWidth == 0) {
            restore()
            return
        }
        morph(originalWidth, originalRadius) { restore() }
    }

    private fun shrink() {
        // Kalau sedang membesar kembali, ukuran asli sudah tersimpan
        if (originalWidth == 0) {
            originalText = button.text
            originalLayoutWidth = button.layoutParams.width
            originalWidth = button.width
            originalRadius = button.cornerRadius
        }
        cancelAnimator()
        button.text = ""

        // MaterialButton punya inset atas-bawah, jadi diameter = tinggi latar yang terlihat
        val diameter = button.height - button.insetTop - button.insetBottom
        morph(diameter, diameter / 2) {
            button.isEnabled = false
            showIndicator()
        }
    }

    private fun restore() {
        if (originalWidth != 0) {
            button.updateLayoutParams { width = originalLayoutWidth }
            button.cornerRadius = originalRadius
            button.text = originalText
            originalWidth = 0
        }
        button.isEnabled = true
        button.isClickable = true
    }

    private fun showIndicator() {
        indicator.visibility = View.VISIBLE
        if (button.context.animatorsEnabled()) {
            indicator.alpha = 0f
            indicator.animate().alpha(1f).setDuration(FADE_MS).start()
        } else {
            indicator.alpha = 1f
        }
    }

    private fun morph(toWidth: Int, toRadius: Int, onEnd: () -> Unit) {
        if (!button.context.animatorsEnabled()) {
            apply(toWidth, toRadius)
            onEnd()
            return
        }
        val fromWidth = button.width
        val fromRadius = button.cornerRadius
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = MORPH_MS
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                apply(
                    (fromWidth + (toWidth - fromWidth) * t).roundToInt(),
                    (fromRadius + (toRadius - fromRadius) * t).roundToInt()
                )
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = onEnd()
            })
            start()
        }
    }

    private fun apply(width: Int, radius: Int) {
        button.updateLayoutParams { this.width = width }
        button.cornerRadius = radius
    }

    private fun cancelAnimator() {
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
    }

    private companion object {
        const val MORPH_MS = 300L
        const val FADE_MS = 150L
    }
}
