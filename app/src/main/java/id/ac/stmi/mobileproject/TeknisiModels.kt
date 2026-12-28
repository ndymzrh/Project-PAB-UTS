package id.ac.stmi.mobileproject

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration

/**
 * Dokumen Firestore: koleksi "teknisi"
 *   nama, keahlian, noHp, workshopId, workshopName (String), aktif (Boolean)
 *
 * "Tersedia" / "Bertugas" tidak disimpan: dihitung dari booking yang sedang diservis.
 */
data class Teknisi(
    val id: String,
    val nama: String,
    val keahlian: String,
    val noHp: String,
    val workshopId: String,
    val workshopName: String,
    val aktif: Boolean
)

object TeknisiRepository {
    private const val COLLECTION = "teknisi"
    private val db get() = FirebaseFirestore.getInstance()

    /**
     * Pemilik membaca semua teknisi; petugas hanya teknisi bengkelnya (query wajib memuat filter
     * bengkel agar lolos aturan Firestore). Cakupan dimuat dulu, jadi listener dipasang menyusul.
     */
    fun listen(
        onResult: (List<Teknisi>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        var inner: ListenerRegistration? = null
        var dihentikan = false
        StaffRepository.muatScope { scope ->
            if (dihentikan) return@muatScope
            if (scope == null) { onResult(emptyList()); return@muatScope }
            val filter = scope.filterBengkel
            if (filter != null && filter.isBlank()) { onResult(emptyList()); return@muatScope }
            val ref = db.collection(COLLECTION)
            val query = if (filter == null) ref else ref.whereEqualTo("workshopId", filter)
            inner = query.addSnapshotListener { snapshot, error ->
                if (error != null) {
                    if (FirebaseAuth.getInstance().currentUser != null) onError(error)
                    return@addSnapshotListener
                }
                onResult(
                    snapshot?.documents.orEmpty()
                        .map { it.toTeknisi() }
                        .sortedBy { it.nama.lowercase() }
                )
            }
        }
        return ListenerRegistration {
            dihentikan = true
            inner?.remove()
        }
    }

    /** id null = teknisi baru. */
    fun simpan(teknisi: Teknisi?, data: Teknisi, onSuccess: () -> Unit, onError: (Exception) -> Unit) {
        val ref = if (teknisi == null) db.collection(COLLECTION).document()
        else db.collection(COLLECTION).document(teknisi.id)
        val isi = hashMapOf<String, Any>(
            "nama" to data.nama,
            "keahlian" to data.keahlian,
            "noHp" to data.noHp,
            "workshopId" to data.workshopId,
            "workshopName" to data.workshopName,
            "aktif" to data.aktif,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        ref.set(isi)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener(onError)
    }

    /** Teknisi -> booking yang sedang dia kerjakan. */
    fun tugasBerjalan(bookings: List<BookingRecord>): Map<String, BookingRecord> =
        bookings
            .filter { it.status == BookingStatus.SEDANG_DISERVIS && it.technicianId.isNotBlank() }
            .associateBy { it.technicianId }

    /**
     * Teknisi yang bisa ditugaskan ke booking ini: aktif, di bengkel yang sama,
     * dan tidak sedang mengerjakan mobil lain.
     */
    fun tersediaUntuk(
        booking: BookingRecord,
        teknisi: List<Teknisi>,
        bookings: List<BookingRecord>
    ): List<Teknisi> {
        val tugas = tugasBerjalan(bookings)
        return teknisi.filter {
            it.aktif && it.workshopId == booking.workshopId &&
                (tugas[it.id] == null || tugas[it.id]?.id == booking.id)
        }
    }

    private fun DocumentSnapshot.toTeknisi() = Teknisi(
        id = id,
        nama = getString("nama").orEmpty(),
        keahlian = getString("keahlian").orEmpty(),
        noHp = getString("noHp").orEmpty(),
        workshopId = getString("workshopId").orEmpty(),
        workshopName = getString("workshopName").orEmpty(),
        aktif = getBoolean("aktif") ?: true
    )
}
