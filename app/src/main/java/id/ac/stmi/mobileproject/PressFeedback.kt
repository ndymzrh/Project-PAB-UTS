package id.ac.stmi.mobileproject

import android.app.Activity
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.SeekBar

/**
 * Umpan balik sentuhan untuk semua tombol di semua halaman: saat ditekan, view mengecil sedikit,
 * lalu mantul balik saat dilepas. Dipasang sekali per Activity lewat pembungkus Window.Callback,
 * jadi tombol yang dibuat belakangan (item daftar, kartu) otomatis ikut tanpa kode tambahan.
 */
internal class PressFeedbackCallback(
    private val activity: Activity,
    private val asli: Window.Callback
) : Window.Callback by asli {

    private var sasaran: View? = null
    private var awalX = 0f
    private var awalY = 0f
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private val rect = Rect()

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lepas()
                if (activity.animatorsEnabled()) {
                    cariTombol(activity.window.decorView, event.x.toInt(), event.y.toInt())?.let {
                        sasaran = it
                        awalX = event.x
                        awalY = event.y
                        tekan(it)
                    }
                }
            }
            MotionEvent.ACTION_MOVE ->
                // Jari bergeser jauh (menggulir atau menyeret keluar): lepas tanpa menunggu ACTION_UP
                if (sasaran != null &&
                    (Math.abs(event.x - awalX) > slop * 2 || Math.abs(event.y - awalY) > slop * 2)
                ) lepas()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> lepas()
        }
        return asli.dispatchTouchEvent(event)
    }

    private fun tekan(v: View) {
        v.animate().cancel()
        v.animate()
            .scaleX(skalaTekan(v))
            .scaleY(skalaTekan(v))
            .setStartDelay(0)
            .setDuration(90L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun lepas() {
        val v = sasaran ?: return
        sasaran = null
        v.animate().cancel()
        v.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(0)
            .setDuration(260L)
            .setInterpolator(OvershootInterpolator(3.2f))
            .start()
    }

    /** Makin besar viewnya makin kecil penyusutannya, supaya kartu lebar tidak terlihat melompat. */
    private fun skalaTekan(v: View): Float {
        val d = v.resources.displayMetrics.density
        val sisi = maxOf(v.width, v.height) / d
        return when {
            sisi < 120 -> 0.92f
            sisi < 300 -> 0.96f
            else -> 0.98f
        }
    }

    /** View terdalam yang bisa diklik dan berada di titik sentuh (anak paling atas didahulukan). */
    private fun cariTombol(induk: View, x: Int, y: Int): View? {
        if (induk is ViewGroup) {
            for (i in induk.childCount - 1 downTo 0) {
                val anak = induk.getChildAt(i)
                if (anak.visibility != View.VISIBLE || !anak.getGlobalVisibleRect(rect)) continue
                if (!rect.contains(x, y)) continue
                cariTombol(anak, x, y)?.let { return it }
                if (bisaDitekan(anak)) return anak
            }
        }
        return null
    }

    private fun bisaDitekan(v: View): Boolean {
        if (!v.isEnabled || !(v.isClickable || v.isLongClickable)) return false
        if (v is EditText || v is SeekBar) return false
        if (v.javaClass.name.startsWith("com.mapbox")) return false
        val dm = v.resources.displayMetrics
        // Lapisan besar (peta, latar layar penuh) tidak ikut mengecil
        return v.width * v.height < dm.widthPixels * dm.heightPixels * 0.6
    }
}

fun pasangUmpanBalikSentuh(activity: Activity) {
    val window = activity.window
    if (window.callback is PressFeedbackCallback) return
    window.callback = PressFeedbackCallback(activity, window.callback)
}
