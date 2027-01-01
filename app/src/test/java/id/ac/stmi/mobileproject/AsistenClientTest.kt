package id.ac.stmi.mobileproject

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AsistenClientTest {

    private fun pesan(id: Long, pengguna: Boolean, teks: String, konteks: Boolean = true, memuat: Boolean = false) =
        PesanChat(id, pengguna, teks, memuat = memuat, ikutKonteks = konteks)

    @Test
    fun sapaanIndikatorDanGalatTidakDikirim() {
        val semua = listOf(
            pesan(0, false, "", konteks = false),
            pesan(1, true, "Harga ganti oli?"),
            pesan(2, false, "", konteks = false, memuat = true),
        )
        assertEquals(listOf(true to "Harga ganti oli?"), riwayatUntukServer(semua))
    }

    @Test
    fun hanyaPesanTerbaruYangDikirimDanTeksDipotong() {
        val panjang = "x".repeat(CHAT_MAKS_HURUF + 50)
        val semua = (1L..14L).map { pesan(it, it % 2 == 1L, if (it == 14L) panjang else "p$it") }
        val hasil = riwayatUntukServer(semua)
        assertEquals(CHAT_MAKS_PESAN, hasil.size)
        assertEquals("p5", hasil.first().second)
        assertEquals(CHAT_MAKS_HURUF, hasil.last().second.length)
    }

    @Test
    fun pertanyaanGagalTidakIkutKonteks() {
        val semua = listOf(pesan(1, true, "gagal", konteks = false), pesan(2, true, "ulang"))
        val hasil = riwayatUntukServer(semua)
        assertTrue(hasil.size == 1 && hasil[0].second == "ulang")
    }
}
