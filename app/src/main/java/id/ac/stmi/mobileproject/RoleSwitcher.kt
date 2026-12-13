package id.ac.stmi.mobileproject

import android.animation.ValueAnimator
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.doOnLayout
import androidx.interpolator.view.animation.FastOutSlowInInterpolator

/** Menggeser penanda dan mengganti warna teks pilihan role di halaman login. */
class RoleSwitcher(
    private val group: RadioGroup,
    private val indicator: View
) {
    private val colors = AppCompatResources.getColorStateList(group.context, R.color.role_text_color)
    private val activeColor = colors.getColorForState(intArrayOf(android.R.attr.state_checked), colors.defaultColor)
    private val inactiveColor = colors.defaultColor
    private val colorAnimators = mutableMapOf<RadioButton, ValueAnimator>()

    init {
        // Posisi awal: setelah layout selesai, tanpa animasi
        indicator.doOnLayout { update(animate = false) }
    }

    /** Dipanggil saat pilihan berubah. */
    fun onSelectionChanged() {
        if (indicator.isLaidOut) update(animate = group.context.animatorsEnabled())
    }

    private fun update(animate: Boolean) {
        val selectedIndex = group.indexOfChild(group.findViewById(group.checkedRadioButtonId))
        val targetX = (selectedIndex * indicator.width).toFloat()

        indicator.animate().cancel()
        if (animate) {
            indicator.animate()
                .translationX(targetX)
                .setDuration(DURATION_MS)
                .setInterpolator(FastOutSlowInInterpolator())
                .start()
        } else {
            indicator.translationX = targetX
        }

        for (i in 0 until group.childCount) {
            val button = group.getChildAt(i) as RadioButton
            setTextColor(button, if (button.isChecked) activeColor else inactiveColor, animate)
        }
    }

    private fun setTextColor(button: RadioButton, color: Int, animate: Boolean) {
        colorAnimators.remove(button)?.cancel()
        if (!animate) {
            button.setTextColor(color)
            return
        }
        colorAnimators[button] = ValueAnimator.ofArgb(button.currentTextColor, color).apply {
            duration = DURATION_MS
            addUpdateListener { button.setTextColor(it.animatedValue as Int) }
            start()
        }
    }

    private companion object {
        const val DURATION_MS = 250L
    }
}
