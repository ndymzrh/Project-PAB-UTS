package id.ac.stmi.mobileproject

import id.ac.stmi.mobileproject.KatalogMobil.cocokkan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KatalogMobilTest {

    private val katalog = mapOf("Toyota" to listOf("Avanza"), "Honda" to listOf("Civic", "CR-V"))

    @Test
    fun ejaanDisamakanDenganKatalog() {
        val hasil = cocokkan(katalog, "honda", "crv", false, false)
        assertTrue(hasil.sah)
        assertEquals("Honda" to "CR-V", hasil.merek to hasil.model)
    }

    @Test
    fun ketikanDiLuarDaftarDitolakTanpaLainnya() {
        assertFalse(cocokkan(katalog, "Toyata", "Avanza", false, false).sah)
        assertFalse(cocokkan(katalog, "Toyota", "Agya", false, false).sah)
    }

    @Test
    fun modelMerekLainTetapDitolakLewatLainnya() {
        val hasil = cocokkan(katalog, "Toyota", "Civic", false, true)
        assertEquals("Civic adalah model Honda", hasil.salahModel)
    }

    @Test
    fun isianBaruDiterimaLewatLainnya() {
        assertTrue(cocokkan(katalog, "Toyota", "Agya", false, true).sah)
        assertTrue(cocokkan(katalog, "Proton", "Saga", true, false).sah)
    }

    @Test
    fun katalogKosongTidakMenghalangi() {
        assertTrue(cocokkan(emptyMap(), "Apa", "Saja", false, false).sah)
    }
}
