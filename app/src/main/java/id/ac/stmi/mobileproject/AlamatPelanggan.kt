package id.ac.stmi.mobileproject

import com.google.firebase.firestore.DocumentSnapshot

/**
 * Alamat pelanggan di users/{uid}:
 *  - "alamat"         : teks lengkap, dibaca Edit Profil
 *  - "alamat_wilayah" : pilihan wilayah beserta "detail", dibaca halaman Alamat
 * Data yang sempat tersimpan sebagai peta di "alamat" tetap terbaca.
 */
object AlamatPelanggan {

    fun peta(d: DocumentSnapshot): Map<*, *>? =
        d.get("alamat_wilayah") as? Map<*, *> ?: d.get("alamat") as? Map<*, *>

    fun teks(d: DocumentSnapshot): String =
        d.get("alamat") as? String ?: peta(d)?.let { gabung(it) }.orEmpty()

    /** "Detail, Kelurahan, Kecamatan, Kabupaten, Provinsi" */
    fun gabung(peta: Map<*, *>): String =
        listOf("detail", "kelurahan", "kecamatan", "kabupaten", "provinsi")
            .mapNotNull { (peta[it] as? String)?.takeIf { teks -> teks.isNotBlank() } }
            .joinToString(", ")
}
