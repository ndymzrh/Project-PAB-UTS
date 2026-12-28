package id.ac.stmi.mobileproject

import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.view.animation.GridLayoutAnimationController
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

/**
 * Animasi masuk daftar: item muncul satu per satu (selisih 40 ms), naik sambil memudar.
 * Hanya berjalan saat daftar pertama kali terisi atau saat filter diganti; pembaruan otomatis
 * (snapshot listener, pencarian) tidak mengulang animasi.
 *
 * layoutAnimation bawaan XML tidak dipakai lagi: pada daftar ListAdapter ia bentrok dengan
 * animasi tambah item milik RecyclerView sehingga semua item muncul bersamaan.
 * Grid (GridLayoutAnimationController) tetap memakai jalur lama.
 */
class ListEntrance(private val list: ViewGroup) {
    private var pending = true
    private var played = false
    private var arah = 0

    private val grid get() = list.layoutAnimation is GridLayoutAnimationController

    init {
        if (!grid) list.layoutAnimation = null
    }

    /** Panggil tepat setelah data dimasukkan ke adapter. */
    fun onDataShown(hasItems: Boolean) {
        if (!pending) return
        if (!hasItems) {
            // Filter yang hasilnya kosong tidak boleh "menabung" animasi untuk update berikutnya
            if (played) pending = false
            return
        }
        pending = false
        played = true
        if (!list.context.animatorsEnabled()) return
        if (grid) {
            list.scheduleLayoutAnimation()
            list.invalidate()
        } else {
            jalankanBertahap()
        }
    }

    /** Panggil saat pengguna mengganti filter, sebelum data baru dimasukkan. */
    fun replayOnNextData(arah: Int = 0) {
        pending = true
        this.arah = arah
    }

    private fun jalankanBertahap() {
        val rv = list as? RecyclerView
        val itemAnimatorAsli = rv?.itemAnimator
        // Animasi tambah bawaan RecyclerView memudarkan semua item sekaligus dan menutupi stagger
        rv?.itemAnimator = null
        var percobaan = 0
        list.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (list.childCount == 0 && percobaan++ < 5) return true
                list.viewTreeObserver.removeOnPreDrawListener(this)
                val bunga = DecelerateInterpolator(1.6f)
                val rapat = list.resources.displayMetrics.density
                val geser = arah
                for (i in 0 until list.childCount) {
                    val anak = list.getChildAt(i)
                    anak.animate().cancel()
                    anak.alpha = 0f
                    // Ganti filter: item bergeser dari sisi chip yang dituju; muat awal: naik dari bawah
                    if (geser != 0) anak.translationX = geser * 36f * rapat else anak.translationY = 24f * rapat
                    anak.animate()
                        .alpha(1f)
                        .translationX(0f)
                        .translationY(0f)
                        .setStartDelay(minOf(i, MAKS_ITEM_BERTAHAP) * LANGKAH_MS)
                        .setDuration(DURASI_MS)
                        .setInterpolator(bunga)
                        .start()
                }
                if (rv != null) {
                    val total = minOf(list.childCount, MAKS_ITEM_BERTAHAP) * LANGKAH_MS + DURASI_MS + 100
                    list.postDelayed({ rv.itemAnimator = itemAnimatorAsli }, total)
                }
                return true
            }
        })
    }

    private companion object {
        const val LANGKAH_MS = 40L
        const val DURASI_MS = 320L
        const val MAKS_ITEM_BERTAHAP = 10
    }
}
