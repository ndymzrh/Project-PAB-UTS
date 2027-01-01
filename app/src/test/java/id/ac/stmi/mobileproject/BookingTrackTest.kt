package id.ac.stmi.mobileproject

import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class BookingTrackTest {

    private fun booking(
        status: BookingStatus,
        confirmedAt: Timestamp? = null,
        inServiceAt: Timestamp? = null
    ) = BookingRecord(
        id = "BK-TEST", customerId = "u1", customerName = "Uji", vehicleId = "v1",
        vehicleName = "Mobil", plateNumber = "B 1 TS", services = emptyList(),
        workshopId = "w1", workshopName = "Bengkel Uji", bookingDate = "2026-12-30",
        bookingTime = "10:00", notes = "", subtotal = 100_000L, voucherId = null,
        discount = 0L, totalPrice = 100_000L, pointsRate = 0.1, estimatedPoints = 10_000L,
        awardedPoints = 0L, pointsStatus = PointsStatus.PENDING, status = status,
        createdAt = null, updatedAt = null, completedAt = null, pointsAwardedAt = null,
        confirmedAt = confirmedAt, inServiceAt = inServiceAt
    )

    private val ada = Timestamp(Date(1_700_000_000_000L))

    @Test
    fun langkahTerakhirMengikutiStatusAktif() {
        assertEquals(0, booking(BookingStatus.MENUNGGU_KONFIRMASI).langkahTerakhir)
        assertEquals(1, booking(BookingStatus.DIKONFIRMASI).langkahTerakhir)
        assertEquals(2, booking(BookingStatus.SEDANG_DISERVIS).langkahTerakhir)
        assertEquals(3, booking(BookingStatus.SELESAI).langkahTerakhir)
    }

    @Test
    fun bookingGagalBerhentiDiLangkahTempatItuGagal() {
        assertEquals(1, booking(BookingStatus.DITOLAK).langkahTerakhir)
        assertEquals(2, booking(BookingStatus.DIBATALKAN, confirmedAt = ada).langkahTerakhir)
        assertEquals(3, booking(BookingStatus.DIBATALKAN, confirmedAt = ada, inServiceAt = ada).langkahTerakhir)
    }

    @Test
    fun ditolakSetelahDikonfirmasiTampilSebagaiDibatalkanBengkel() {
        assertEquals("Dibatalkan bengkel", booking(BookingStatus.DITOLAK, confirmedAt = ada).labelStatus)
        assertEquals("Ditolak", booking(BookingStatus.DITOLAK).labelStatus)
        assertEquals("Dikonfirmasi", booking(BookingStatus.DIKONFIRMASI, confirmedAt = ada).labelStatus)
        assertEquals("Dibatalkan", booking(BookingStatus.DIBATALKAN, confirmedAt = ada).labelStatus)
        assertEquals("Dibatalkan", booking(BookingStatus.DITOLAK, confirmedAt = ada).labelGagalSingkat)
        assertEquals("Ditolak", booking(BookingStatus.DITOLAK).labelGagalSingkat)
    }

    @Test
    fun labelGagalMembedakanDitolakDanDibatalkan() {
        assertEquals("Ditolak", booking(BookingStatus.DITOLAK).labelGagal)
        assertEquals("Dibatalkan", booking(BookingStatus.DIBATALKAN).labelGagal)
        assertTrue(booking(BookingStatus.DITOLAK).gagal)
        assertFalse(booking(BookingStatus.SELESAI).gagal)
    }

    @Test
    fun langkahBelumTercapaiTidakMemakaiKalimatBertentangan() {
        val (judul, waktu, _) = booking(BookingStatus.MENUNGGU_KONFIRMASI).detailLangkah(2)
        assertEquals("Belum diservis", judul)
        assertEquals("", waktu)
    }

    @Test
    fun langkahTercapaiTanpaCatatanWaktuDiberiTanda() {
        val (_, waktu, _) = booking(BookingStatus.DIKONFIRMASI).detailLangkah(1)
        assertEquals("Waktu tidak tercatat", waktu)
    }

    @Test
    fun langkahSesudahKegagalDitandaiTidakDilanjutkan() {
        val (judul, _, _) = booking(BookingStatus.DITOLAK).detailLangkah(3)
        assertEquals("Tidak dilanjutkan", judul)
    }

    @Test
    fun statusAkhirTidakBisaDiubahLagi() {
        assertTrue(BookingStatus.SELESAI.isFinal)
        assertTrue(BookingStatus.DITOLAK.isFinal)
        assertTrue(BookingStatus.DIBATALKAN.isFinal)
        assertFalse(BookingStatus.SEDANG_DISERVIS.isFinal)
    }
}
