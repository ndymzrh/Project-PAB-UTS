package id.ac.stmi.mobileproject

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Bilah bawah melayang di atas isi halaman, jadi isi yang bisa digulir diberi padding bawah
 * setinggi bilah itu. Item terakhir tetap bisa digulir sampai di atas bilah, dan isi yang
 * lewat di belakang kapsul tidak terpotong garis lurus.
 */
fun AppCompatActivity.aturRuangBawahNav(nav: View) {
    fun terapkan(akar: View?) {
        if (akar == null) return
        val tinggi = nav.height + (12 * resources.displayMetrics.density).toInt()
        fun cari(v: View) {
            if (v is NestedScrollView || v is ScrollView || v is RecyclerView) {
                val asli = (v.getTag(R.id.tag_padding_asli) as? Int)
                    ?: v.paddingBottom.also { v.setTag(R.id.tag_padding_asli, it) }
                (v as ViewGroup).clipToPadding = false
                // Padding tidak lagi memotong, jadi batasi gambar ke tepi view sendiri
                // supaya isi tidak menimpa top bar saat digulir
                v.clipBounds = android.graphics.Rect(0, 0, v.width, v.height)
                if (v.getTag(R.id.tag_clip_terpasang) == null) {
                    v.setTag(R.id.tag_clip_terpasang, true)
                    v.addOnLayoutChangeListener { view, l, t, r, b, _, _, _, _ ->
                        view.clipBounds = android.graphics.Rect(0, 0, r - l, b - t)
                    }
                }
                v.updatePadding(bottom = asli + tinggi)
                return
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) cari(v.getChildAt(i))
        }
        cari(akar)
    }

    supportFragmentManager.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
            terapkan(v)
        }
    }, false)

    nav.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
        if (bottom - top != oldBottom - oldTop) {
            supportFragmentManager.fragments.forEach { terapkan(it.view) }
        }
    }
}
