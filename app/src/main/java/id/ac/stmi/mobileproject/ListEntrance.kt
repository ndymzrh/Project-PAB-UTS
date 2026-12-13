package id.ac.stmi.mobileproject

import androidx.recyclerview.widget.RecyclerView

/**
 * Menjalankan layoutAnimation sebuah daftar hanya saat pertama kali terisi.
 * Pembaruan otomatis (snapshot listener, pencarian) tidak mengulang animasi.
 */
class ListEntrance(private val list: RecyclerView) {
    private var pending = true
    private var played = false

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
        if (list.context.animatorsEnabled()) {
            list.scheduleLayoutAnimation()
            list.invalidate()
        }
    }

    /** Panggil saat pengguna mengganti filter, sebelum data baru dimasukkan. */
    fun replayOnNextData() {
        pending = true
    }
}
