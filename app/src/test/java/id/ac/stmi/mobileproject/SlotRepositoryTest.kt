package id.ac.stmi.mobileproject

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlotRepositoryTest {

    @Test
    fun idSlotMenggabungkanBengkelTanggalDanJamTanpaTitikDua() {
        assertEquals("bkl1_2026-12-30_1000", SlotRepository.idSlot("bkl1", "2026-12-30", "10:00"))
    }

    @Test
    fun slotPenuhBegituKapasitasTercapai() {
        assertFalse(SlotRepository.penuh(SlotRepository.KAPASITAS - 1))
        assertTrue(SlotRepository.penuh(SlotRepository.KAPASITAS))
        assertTrue(SlotRepository.penuh(SlotRepository.KAPASITAS + 1))
    }

    @Test
    fun jamKedatanganTerurutDanTanpaDuplikat() {
        val jam = SlotRepository.JAM_KEDATANGAN
        assertEquals(jam.sorted(), jam)
        assertEquals(jam.size, jam.toSet().size)
    }
}
