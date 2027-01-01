package id.ac.stmi.mobileproject

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID

enum class BookingStatus(val label: String) {
    MENUNGGU_KONFIRMASI("Menunggu konfirmasi"),
    DIKONFIRMASI("Dikonfirmasi"),
    SEDANG_DISERVIS("Sedang diservis"),
    SELESAI("Selesai"),
    DITOLAK("Ditolak"),
    DIBATALKAN("Dibatalkan");

    /** Status akhir: setelah ini booking tidak bisa diubah lagi oleh petugas. */
    val isFinal: Boolean
        get() = this == SELESAI || this == DITOLAK || this == DIBATALKAN
}

enum class PointsStatus {
    PENDING,
    AWARDED,
    REVERSED,
    NOT_ELIGIBLE
}

data class BookingServiceLine(
    val id: String,
    val name: String,
    val price: Long,
    val duration: String
)

data class BookingDraft(
    val vehicleId: String,
    val vehicleName: String,
    val plateNumber: String,
    val serviceIds: List<String>,
    val workshopId: String,
    val workshopName: String,
    val bookingDate: String,
    val bookingTime: String,
    val notes: String,
    val voucherId: String?,
    val requestedDiscount: Long,   // diskon voucher saja
    val pointsUsed: Long = 0L      // BARU: jumlah poin yang dipakai
)

data class BookingRecord(
    val id: String,
    val customerId: String,
    val customerName: String,
    val vehicleId: String,
    val vehicleName: String,
    val plateNumber: String,
    val services: List<BookingServiceLine>,
    val workshopId: String,
    val workshopName: String,
    val bookingDate: String,
    val bookingTime: String,
    val notes: String,
    val subtotal: Long,
    val voucherId: String?,
    val discount: Long,
    val totalPrice: Long,
    val pointsRate: Double,
    val estimatedPoints: Long,
    val awardedPoints: Long,
    val pointsStatus: PointsStatus,
    val status: BookingStatus,
    val createdAt: Timestamp?,
    val updatedAt: Timestamp?,
    val completedAt: Timestamp?,
    val pointsAwardedAt: Timestamp?,
    val technicianId: String = "",
    val technicianName: String = "",
    val confirmedAt: Timestamp? = null,
    val inServiceAt: Timestamp? = null
) {
    val serviceNames: String
        get() = services.joinToString(", ") { it.name }

    val scheduleText: String
        get() = "$bookingDate, $bookingTime"

    val totalPriceText: String
        get() = totalPrice.keRupiah()

    val estimatedPointsText: String
        get() = NumberFormat.getIntegerInstance(Locale("id", "ID")).format(estimatedPoints)
}

data class PointsTransaction(
    val id: String,
    val customerId: String,
    val bookingId: String,
    val type: String,
    val points: Long,
    val description: String,
    val createdAt: Timestamp?
)

object BookingRepository {
    const val COLLECTION = "bookings"
    const val POINTS_RATE = 0.10

    /** 1 poin = Rp1. Samakan dengan POINT_VALUE di BookingActivityCustomer. */
    const val POINT_VALUE = 1L

    private val db get() = FirebaseFirestore.getInstance()

    /** Hitung diskon voucher. Dipakai di layar booking (tampilan) dan di create() (validasi server). */
    fun hitungDiskonVoucher(jenis: String, nilai: Long, label: String, subtotal: Long): Long {
        val labelBersih = label.trim()
        val persen = jenis == "Persen" || (jenis.isBlank() && labelBersih.contains("%"))
        val angka = if (nilai > 0L) nilai else labelBersih.filter { it.isDigit() }.toLongOrNull() ?: 0L
        val diskon = if (persen) {
            if (angka >= 100L) subtotal else subtotal * angka / 100L
        } else angka
        return diskon.coerceIn(0L, subtotal)
    }

    fun newBookingId(): String = "BK-${UUID.randomUUID().toString().replace("-", "").take(10).uppercase()}"

    fun estimatedPoints(totalPrice: Long): Long =
        kotlin.math.round(totalPrice.coerceAtLeast(0L) * POINTS_RATE).toLong()

    fun listenCustomerBookings(
        uid: String,
        onResult: (List<BookingRecord>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration =
        db.collection(COLLECTION)
            .whereEqualTo("customerId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Setelah keluar akun, aturan menolak baca: itu bukan galat bagi pengguna
                    if (FirebaseAuth.getInstance().currentUser != null) onError(error)
                    return@addSnapshotListener
                }
                val bookings = snapshot?.documents.orEmpty()
                    .mapNotNull { document ->
                        runCatching { document.toBookingRecord() }.getOrNull()
                    }
                    .sortedWith(
                        compareByDescending<BookingRecord> { it.isActive() }
                            .thenByDescending { it.createdAt?.toDate()?.time ?: 0L }
                    )
                onResult(bookings)
            }

    /**
     * Booking untuk layar staf. Pemilik menerima semua bengkel; petugas hanya bengkel yang
     * ditetapkan padanya (filter ini juga yang diminta Firestore Rules).
     */
    fun listenAllBookings(
        onResult: (List<BookingRecord>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        var dalam: ListenerRegistration? = null
        var dilepas = false
        StaffRepository.muatScope { scope ->
            if (dilepas) return@muatScope
            if (scope == null) {
                onError(Exception("Profil staf tidak terbaca"))
                return@muatScope
            }
            if (!scope.aktif) {
                onError(Exception("Akun ini dinonaktifkan. Hubungi pemilik bengkel."))
                return@muatScope
            }
            if (!scope.pemilik && scope.workshopId.isBlank()) {
                onError(Exception("Akun Anda belum ditetapkan ke bengkel. Hubungi pemilik."))
                return@muatScope
            }
            dalam = listenBookingBengkel(scope.filterBengkel, onResult, onError)
        }
        return ListenerRegistration {
            dilepas = true
            dalam?.remove()
        }
    }

    /**
     * Booking seorang pelanggan untuk layar staf. Petugas hanya boleh membaca booking bengkelnya,
     * jadi kueri wajib ikut menyaring bengkel (Firestore menolak seluruh kueri bila tidak); pemilik
     * melihat semua bengkel.
     */
    fun listenBookingPelangganUntukStaf(
        customerId: String,
        onResult: (List<BookingRecord>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        var dalam: ListenerRegistration? = null
        var dilepas = false
        StaffRepository.muatScope { scope ->
            if (dilepas) return@muatScope
            if (scope == null) {
                onError(Exception("Profil staf tidak terbaca"))
                return@muatScope
            }
            if (!scope.pemilik && scope.workshopId.isBlank()) {
                onResult(emptyList())
                return@muatScope
            }
            var query = db.collection(COLLECTION).whereEqualTo("customerId", customerId)
            scope.filterBengkel?.let { query = query.whereEqualTo("workshopId", it) }
            dalam = query.addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Setelah keluar akun, aturan menolak baca: itu bukan galat bagi pengguna
                    if (FirebaseAuth.getInstance().currentUser != null) onError(error)
                    return@addSnapshotListener
                }
                val bookings = snapshot?.documents.orEmpty()
                    .mapNotNull { runCatching { it.toBookingRecord() }.getOrNull() }
                    .sortedWith(
                        compareByDescending<BookingRecord> { it.isActive() }
                            .thenByDescending { it.createdAt?.toDate()?.time ?: 0L }
                    )
                onResult(bookings)
            }
        }
        return ListenerRegistration {
            dilepas = true
            dalam?.remove()
        }
    }

    /** [workshopId] null = semua bengkel. */
    fun listenBookingBengkel(
        workshopId: String?,
        onResult: (List<BookingRecord>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        val query = if (workshopId == null) db.collection(COLLECTION)
        else db.collection(COLLECTION).whereEqualTo("workshopId", workshopId)
        return query.addSnapshotListener { snapshot, error ->
            if (error != null) {
                // Setelah keluar akun, aturan menolak baca: itu bukan galat bagi pengguna
                if (FirebaseAuth.getInstance().currentUser != null) onError(error)
                return@addSnapshotListener
            }
            val bookings = snapshot?.documents.orEmpty()
                .mapNotNull { document ->
                    runCatching { document.toBookingRecord() }.getOrNull()
                }
                .sortedWith(
                    compareByDescending<BookingRecord> { it.isActive() }
                        .thenByDescending { it.createdAt?.toDate()?.time ?: 0L }
                )
            onResult(bookings)
        }
    }

    fun updateStatus(
        bookingId: String,
        status: BookingStatus,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit,
        teknisi: Teknisi? = null
    ) {
        val bookingRef = db.collection(COLLECTION).document(bookingId)

        db.runTransaction { tx ->
            // ===== READ DULU =====
            val booking = tx.get(bookingRef)
            val customerId = booking.getString("customerId").orEmpty()
            val sudahDiberi = booking.getString("pointsStatus") == PointsStatus.AWARDED.name
            val estimasi = (booking.get("estimatedPoints") as? Number)?.toLong() ?: 0L

            val voucherId = booking.getString("voucherId")
            val statusLama = booking.getString("status")
            // Booking yang sudah selesai / ditolak / dibatalkan tidak boleh diubah lagi
            // (juga mencegah poin dan voucher diproses dua kali)
            val statusLamaEnum = runCatching { BookingStatus.valueOf(statusLama.orEmpty()) }.getOrNull()
            if (statusLamaEnum?.isFinal == true) {
                throw IllegalStateException(
                    "Booking sudah ${statusLamaEnum.label.lowercase()}, status tidak bisa diubah lagi."
                )
            }
            // Servis tidak boleh dimulai tanpa teknisi
            if (status == BookingStatus.SEDANG_DISERVIS && teknisi == null &&
                booking.getString("technicianId").isNullOrBlank()
            ) {
                throw IllegalStateException("Pilih teknisi dulu sebelum servis dimulai.")
            }

            val kembalikanVoucher =
                (status == BookingStatus.DIBATALKAN || status == BookingStatus.DITOLAK) &&
                        !voucherId.isNullOrBlank() &&
                        statusLama != BookingStatus.DIBATALKAN.name &&
                        statusLama != BookingStatus.DITOLAK.name

            val beriPoin = status == BookingStatus.SELESAI &&
                    !sudahDiberi && estimasi > 0L && customerId.isNotBlank()

            // Ditolak/dibatalkan: poin yang dipakai saat booking dikembalikan.
            // Tidak bisa dobel karena status akhir tidak bisa diubah lagi (dicek di atas).
            val poinDipakai = (booking.get("pointsUsed") as? Number)?.toLong() ?: 0L
            val kembalikanPoin =
                (status == BookingStatus.DIBATALKAN || status == BookingStatus.DITOLAK) &&
                        poinDipakai > 0L && customerId.isNotBlank()

            val userRef = if (beriPoin || kembalikanPoin) {
                db.collection("users").document(customerId)
            } else null
            val saldo = if (userRef != null) {
                (tx.get(userRef).get("points") as? Number)?.toLong() ?: 0L
            } else 0L

            // Booking ditolak/dibatalkan: jam yang dipesannya kembali tersedia
            val slotRef = if (status == BookingStatus.DIBATALKAN || status == BookingStatus.DITOLAK) {
                slotRefDari(booking)
            } else null
            val slotSnap = slotRef?.let { tx.get(it) }

            // ===== WRITE =====
            val updates = hashMapOf<String, Any>(
                "status" to status.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (teknisi != null) {
                updates["technicianId"] = teknisi.id
                updates["technicianName"] = teknisi.nama
            }

            // Catat petugas/admin yang menangani booking (dipakai untuk "Total Servis Ditangani").
            // - Saat SELESAI: petugas yang menyelesaikan dicatat sebagai penangani.
            // - Status lain: dicatat hanya jika belum ada penangani.
            val petugasUid = FirebaseAuth.getInstance().currentUser?.uid
            if (!petugasUid.isNullOrBlank()) {
                val petugasLama = booking.getString("petugasId")
                if (status == BookingStatus.SELESAI || petugasLama.isNullOrBlank()) {
                    updates["petugasId"] = petugasUid
                }
            }

            // Catat kapan & siapa yang mengonfirmasi booking (statistik petugas)
            if (status == BookingStatus.DIKONFIRMASI && !petugasUid.isNullOrBlank()) {
                updates["confirmedAt"] = FieldValue.serverTimestamp()
                updates["confirmedBy"] = petugasUid
            }

            if (status == BookingStatus.SEDANG_DISERVIS) {
                updates["inServiceAt"] = FieldValue.serverTimestamp()
            }

            if (status == BookingStatus.SELESAI) {
                updates["completedAt"] = FieldValue.serverTimestamp()
            }

            if (beriPoin && userRef != null) {
                tx.update(userRef, mapOf("points" to saldo + estimasi, "lastAwardBookingId" to bookingId))
                tx.set(
                    db.collection("points_transactions").document("earn_$bookingId"),
                    hashMapOf(
                        "customerId" to customerId,
                        "bookingId" to bookingId,
                        "type" to "EARN",
                        "points" to estimasi,
                        "description" to "Poin dari servis selesai",
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                updates["awardedPoints"] = estimasi
                updates["pointsStatus"] = PointsStatus.AWARDED.name
                updates["pointsAwardedAt"] = FieldValue.serverTimestamp()
            }

            if (kembalikanPoin && userRef != null) {
                tx.update(userRef, mapOf("points" to saldo + poinDipakai, "lastRefundBookingId" to bookingId))
                tx.set(
                    db.collection("points_transactions").document("refund_$bookingId"),
                    hashMapOf(
                        "customerId" to customerId,
                        "bookingId" to bookingId,
                        "type" to "REFUND",
                        "points" to poinDipakai,
                        "description" to "Poin dikembalikan, booking ${status.label.lowercase()}",
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            // Booking dibatalkan/ditolak: voucher kembali ke tab "Tersedia"
            if (kembalikanVoucher && voucherId != null) {
                tx.update(
                    db.collection("vouchers").document(voucherId),
                    "dipakai", false
                )
            }

            if (slotRef != null && slotSnap != null && slotSnap.exists()) {
                tx.update(slotRef, "terisi", maxOf(0L, (slotSnap.getLong("terisi") ?: 0L) - 1L))
            }

            tx.update(bookingRef, updates)
            null
        }.addOnSuccessListener {
                PushHelper.kirimStatus(bookingId)
                onSuccess()
            }
            .addOnFailureListener(onError)
    }

    fun create(
        uid: String,
        bookingId: String,
        draft: BookingDraft,
        onSuccess: (String) -> Unit,
        onError: (Exception) -> Unit
    ) {
        val bookingRef = db.collection(COLLECTION).document(bookingId)
        val userRef = db.collection("users").document(uid)
        val vehicleRef = db.collection("users").document(uid).collection("vehicles").document(draft.vehicleId)
        val workshopRef = db.collection("bengkel").document(draft.workshopId)
        val serviceRefs = draft.serviceIds.map { db.collection("layanan").document(it) }
        val redeemRef = db.collection("points_transactions").document("redeem_$bookingId")
        val voucherRef = draft.voucherId?.takeIf { it.isNotBlank() }
            ?.let { db.collection("vouchers").document(it) }
        val slotRef = db.collection(SlotRepository.COLLECTION)
            .document(SlotRepository.idSlot(draft.workshopId, draft.bookingDate, draft.bookingTime))

        db.runTransaction { transaction ->
            // ===== SEMUA READ DULU =====
            val existingBooking = transaction.get(bookingRef)
            if (existingBooking.exists()) return@runTransaction null

            val userSnapshot = transaction.get(userRef)
            val customerName = userSnapshot.getString("nama")
                ?: userSnapshot.getString("name")
                ?: "Customer"
            val saldoPoin = (userSnapshot.get("points") as? Number)?.toLong() ?: 0L

            val vehicle = transaction.get(vehicleRef)
            require(vehicle.exists()) { "Kendaraan tidak ditemukan." }

            val workshop = transaction.get(workshopRef)
            require(workshop.exists() && workshop.getBoolean("aktif") != false) {
                "Bengkel tidak tersedia."
            }

            val serviceSnapshots = serviceRefs.map { transaction.get(it) }
            require(serviceSnapshots.all { it.exists() && it.getBoolean("aktif") != false }) {
                "Ada layanan yang sudah tidak tersedia. Silakan pilih ulang."
            }

            val voucherSnap = voucherRef?.let { transaction.get(it) }

            val slotSnap = transaction.get(slotRef)
            val terisi = slotSnap.getLong("terisi") ?: 0L
            require(!SlotRepository.penuh(terisi.toInt())) {
                "Jam ${draft.bookingTime} sudah penuh. Pilih jam lain."
            }

            val lines = serviceSnapshots.map { service ->
                mapOf(
                    "id" to service.id,
                    "nama" to (service.getString("nama") ?: service.getString("judul") ?: "Layanan"),
                    "harga" to ((service.get("harga") as? Number)?.toLong() ?: 0L),
                    "durasi" to service.get("durasi").toDisplayDuration()
                )
            }
            val subtotal = lines.sumOf { (it["harga"] as Number).toLong() }

            // ===== HITUNG DISKON: voucher dulu, lalu poin =====
            var voucherDiscount = 0L
            if (voucherSnap != null) {
                require(voucherSnap.exists() && voucherSnap.getString("pemilik") == uid) {
                    "Voucher tidak valid."
                }
                require(voucherSnap.getBoolean("dipakai") != true) { "Voucher sudah dipakai." }
                require((voucherSnap.getLong("berakhir") ?: 0L) >= System.currentTimeMillis()) {
                    "Voucher sudah kedaluwarsa."
                }

                // Voucher khusus layanan tertentu: hanya berlaku untuk layanan yang cocok
                val idBerlaku = (voucherSnap.get("layananIds") as? List<*>).orEmpty()
                    .filterIsInstance<String>()
                val dasarDiskon = if (idBerlaku.isEmpty()) {
                    subtotal
                } else {
                    require(lines.any { (it["id"] as String) in idBerlaku }) {
                        "Voucher ini tidak berlaku untuk layanan yang dipilih."
                    }
                    lines.filter { (it["id"] as String) in idBerlaku }
                        .sumOf { (it["harga"] as Number).toLong() }
                }

                voucherDiscount = hitungDiskonVoucher(
                    voucherSnap.getString("jenisDiskon").orEmpty(),
                    voucherSnap.getLong("nilaiDiskon") ?: 0L,
                    voucherSnap.getString("label").orEmpty(),
                    dasarDiskon
                )
            }
            val sisaSetelahVoucher = subtotal - voucherDiscount

            val poinDiminta = draft.pointsUsed.coerceAtLeast(0L)
            require(poinDiminta <= saldoPoin) { "Saldo poin tidak cukup." }
            val poinMaksimal = sisaSetelahVoucher / POINT_VALUE
            val poinDipakai = minOf(poinDiminta, poinMaksimal)
            val pointDiscount = poinDipakai * POINT_VALUE

            val discount = voucherDiscount + pointDiscount
            val total = (subtotal - discount).coerceAtLeast(0L)
            val estimated = estimatedPoints(total)
            val now = FieldValue.serverTimestamp()

            val data = hashMapOf<String, Any?>(
                "bookingId" to bookingId,
                "customerId" to uid,
                "customerName" to customerName,
                "vehicleId" to draft.vehicleId,
                "vehicleName" to (vehicle.getString("brand").orEmpty() + " " + vehicle.getString("model").orEmpty()).trim(),
                "plateNumber" to (vehicle.getString("plateNumber") ?: draft.plateNumber),
                "serviceIds" to serviceSnapshots.map { it.id },
                "serviceNames" to lines.map { it["nama"] as String },
                "serviceDetails" to lines,
                "workshopId" to draft.workshopId,
                "workshopName" to (workshop.getString("nama") ?: draft.workshopName),
                "bookingDate" to draft.bookingDate,
                "bookingTime" to draft.bookingTime,
                "notes" to draft.notes,
                "subtotal" to subtotal,
                "voucherId" to draft.voucherId,
                "discount" to discount,
                "pointsUsed" to poinDipakai,
                "totalPrice" to total,
                "pointsRate" to POINTS_RATE,
                "estimatedPoints" to estimated,
                "awardedPoints" to 0L,
                "pointsStatus" to PointsStatus.PENDING.name,
                "status" to BookingStatus.MENUNGGU_KONFIRMASI.name,
                "createdAt" to now,
                "updatedAt" to now,
                "completedAt" to null,
                "pointsAwardedAt" to null
            )

            // ===== SEMUA WRITE (atomic) =====
            transaction.set(bookingRef, data)
            naikkanSlot(transaction, slotRef, slotSnap, draft.workshopId, draft.bookingDate, draft.bookingTime)

            // Voucher langsung berpindah ke tab "Terpakai" (atomic bersama booking)
            if (voucherRef != null) {
                transaction.update(
                    voucherRef,
                    mapOf(
                        "dipakai" to true,
                        "bookingId" to bookingId,
                        "tglDipakai" to System.currentTimeMillis()
                    )
                )
            }

            if (poinDipakai > 0L) {
                transaction.update(userRef, "points", saldoPoin - poinDipakai)
                transaction.set(
                    redeemRef,
                    hashMapOf(
                        "customerId" to uid,
                        "bookingId" to bookingId,
                        "type" to "REDEEM",
                        "points" to -poinDipakai,   // negatif -> tampil "-500" di riwayat
                        "description" to "Dipakai untuk booking servis",
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            null
        }.addOnSuccessListener {
                PushHelper.kirimBookingBaru(bookingId)
                onSuccess(bookingId)
            }
            .addOnFailureListener(onError)
    }

    private fun slotRefDari(booking: DocumentSnapshot) = db.collection(SlotRepository.COLLECTION).document(
        SlotRepository.idSlot(
            booking.getString("workshopId").orEmpty(),
            booking.getString("bookingDate").orEmpty(),
            booking.getString("bookingTime").orEmpty()
        )
    )

    private fun naikkanSlot(
        tx: com.google.firebase.firestore.Transaction,
        slotRef: com.google.firebase.firestore.DocumentReference,
        slotSnap: DocumentSnapshot,
        workshopId: String,
        tanggal: String,
        jam: String
    ) {
        if (slotSnap.exists()) {
            tx.update(slotRef, "terisi", (slotSnap.getLong("terisi") ?: 0L) + 1L)
        } else {
            tx.set(slotRef, hashMapOf("workshopId" to workshopId, "tanggal" to tanggal, "jam" to jam, "terisi" to 1L))
        }
    }

    private val statusBisaDiubahPelanggan =
        setOf(BookingStatus.MENUNGGU_KONFIRMASI.name, BookingStatus.DIKONFIRMASI.name)

    /**
     * Pelanggan membatalkan booking miliknya selama belum diservis. Dalam satu transaksi: status
     * jadi DIBATALKAN, voucher dan poin yang terpakai dikembalikan, dan jamnya dilepas.
     */
    fun batalkanOlehPelanggan(
        bookingId: String,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit
    ) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            onError(IllegalStateException("Belum login."))
            return
        }
        val bookingRef = db.collection(COLLECTION).document(bookingId)
        val userRef = db.collection("users").document(uid)

        db.runTransaction { tx ->
            val booking = tx.get(bookingRef)
            check(booking.exists() && booking.getString("customerId") == uid) { "Booking tidak ditemukan." }
            check(booking.getString("status") in statusBisaDiubahPelanggan) {
                "Booking ini sudah tidak bisa dibatalkan."
            }
            val voucherId = booking.getString("voucherId")?.takeIf { it.isNotBlank() }
            val poinDipakai = (booking.get("pointsUsed") as? Number)?.toLong() ?: 0L
            val saldo = if (poinDipakai > 0L) (tx.get(userRef).get("points") as? Number)?.toLong() ?: 0L else 0L
            val slotRef = slotRefDari(booking)
            val slotSnap = tx.get(slotRef)

            tx.update(
                bookingRef,
                mapOf(
                    "status" to BookingStatus.DIBATALKAN.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (voucherId != null) tx.update(db.collection("vouchers").document(voucherId), "dipakai", false)
            if (poinDipakai > 0L) {
                tx.update(userRef, mapOf("points" to saldo + poinDipakai, "lastRefundBookingId" to bookingId))
                tx.set(
                    db.collection("points_transactions").document("refund_$bookingId"),
                    hashMapOf(
                        "customerId" to uid,
                        "bookingId" to bookingId,
                        "type" to "REFUND",
                        "points" to poinDipakai,
                        "description" to "Poin dikembalikan, booking dibatalkan",
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            if (slotSnap.exists()) {
                tx.update(slotRef, "terisi", maxOf(0L, (slotSnap.getLong("terisi") ?: 0L) - 1L))
            }
            null
        }.addOnSuccessListener { onSuccess() }
            .addOnFailureListener(onError)
    }

    /**
     * Pelanggan memindahkan jadwal booking yang belum diservis. Jadwal baru perlu dikonfirmasi
     * bengkel lagi, jadi status kembali ke MENUNGGU_KONFIRMASI.
     */
    fun ubahJadwal(
        bookingId: String,
        tanggalBaru: String,
        jamBaru: String,
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit
    ) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            onError(IllegalStateException("Belum login."))
            return
        }
        val bookingRef = db.collection(COLLECTION).document(bookingId)

        db.runTransaction { tx ->
            val booking = tx.get(bookingRef)
            check(booking.exists() && booking.getString("customerId") == uid) { "Booking tidak ditemukan." }
            check(booking.getString("status") in statusBisaDiubahPelanggan) {
                "Jadwal booking ini sudah tidak bisa diubah."
            }
            require(jamBaru in SlotRepository.JAM_KEDATANGAN) { "Jam tidak valid." }
            val hariIni = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
            require(Regex("""\d{4}-\d{2}-\d{2}""").matches(tanggalBaru) && tanggalBaru >= hariIni) {
                "Tanggal tidak valid."
            }
            val workshopId = booking.getString("workshopId").orEmpty()
            val lamaRef = slotRefDari(booking)
            val baruRef = db.collection(SlotRepository.COLLECTION)
                .document(SlotRepository.idSlot(workshopId, tanggalBaru, jamBaru))
            check(lamaRef.id != baruRef.id) { "Jadwal baru sama dengan jadwal sekarang." }

            val lamaSnap = tx.get(lamaRef)
            val baruSnap = tx.get(baruRef)
            check(!SlotRepository.penuh((baruSnap.getLong("terisi") ?: 0L).toInt())) {
                "Jam $jamBaru sudah penuh. Pilih jam lain."
            }

            tx.update(
                bookingRef,
                mapOf(
                    "bookingDate" to tanggalBaru,
                    "bookingTime" to jamBaru,
                    "status" to BookingStatus.MENUNGGU_KONFIRMASI.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (lamaSnap.exists()) {
                tx.update(lamaRef, "terisi", maxOf(0L, (lamaSnap.getLong("terisi") ?: 0L) - 1L))
            }
            naikkanSlot(tx, baruRef, baruSnap, workshopId, tanggalBaru, jamBaru)
            null
        }.addOnSuccessListener { onSuccess() }
            .addOnFailureListener(onError)
    }

    fun listenOne(
        uid: String,
        bookingId: String,
        onResult: (BookingRecord?) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration =
        db.collection(COLLECTION).document(bookingId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Setelah keluar akun, aturan menolak baca: itu bukan galat bagi pengguna
                    if (FirebaseAuth.getInstance().currentUser != null) onError(error)
                    return@addSnapshotListener
                }
                if (snapshot == null || !snapshot.exists()) {
                    onResult(null)
                    return@addSnapshotListener
                }
                if (snapshot.getString("customerId") != uid) {
                    onError(IllegalAccessException("Booking bukan milik customer ini."))
                    return@addSnapshotListener
                }
                onResult(snapshot.toBookingRecord())
            }

    private fun Any?.toDisplayDuration(): String = when (this) {
        is Number -> if (toLong() > 0) "${toLong()} Menit" else ""
        is String -> this
        else -> ""
    }

    fun DocumentSnapshot.toBookingRecord(): BookingRecord {
        val details = (get("serviceDetails") as? List<*>).orEmpty().mapNotNull { raw ->
            val map = raw as? Map<*, *> ?: return@mapNotNull null
            BookingServiceLine(
                id = map["id"] as? String ?: "",
                name = map["nama"] as? String ?: "Layanan",
                price = (map["harga"] as? Number)?.toLong() ?: 0L,
                duration = map["durasi"] as? String ?: ""
            )
        }
        return BookingRecord(
            id = id,
            customerId = getString("customerId").orEmpty(),
            customerName = getString("customerName") ?: getString("customerId").orEmpty(),
            vehicleId = getString("vehicleId").orEmpty(),
            vehicleName = getString("vehicleName").orEmpty(),
            plateNumber = getString("plateNumber").orEmpty(),
            services = details,
            workshopId = getString("workshopId").orEmpty(),
            workshopName = getString("workshopName").orEmpty(),
            bookingDate = getString("bookingDate").orEmpty(),
            bookingTime = getString("bookingTime").orEmpty(),
            notes = getString("notes").orEmpty(),
            subtotal = (get("subtotal") as? Number)?.toLong() ?: 0L,
            voucherId = getString("voucherId"),
            discount = (get("discount") as? Number)?.toLong() ?: 0L,
            totalPrice = (get("totalPrice") as? Number)?.toLong() ?: 0L,
            pointsRate = (get("pointsRate") as? Number)?.toDouble() ?: POINTS_RATE,
            estimatedPoints = (get("estimatedPoints") as? Number)?.toLong() ?: 0L,
            awardedPoints = (get("awardedPoints") as? Number)?.toLong() ?: 0L,
            pointsStatus = runCatching { PointsStatus.valueOf(getString("pointsStatus").orEmpty()) }
                .getOrDefault(PointsStatus.PENDING),
            status = runCatching { BookingStatus.valueOf(getString("status").orEmpty()) }
                .getOrDefault(BookingStatus.MENUNGGU_KONFIRMASI),
            createdAt = getTimestamp("createdAt"),
            updatedAt = getTimestamp("updatedAt"),
            completedAt = getTimestamp("completedAt"),
            pointsAwardedAt = getTimestamp("pointsAwardedAt"),
            technicianId = getString("technicianId").orEmpty(),
            technicianName = getString("technicianName").orEmpty(),
            confirmedAt = getTimestamp("confirmedAt"),
            inServiceAt = getTimestamp("inServiceAt")
        )
    }

    private fun BookingRecord.isActive(): Boolean =
        status in setOf(
            BookingStatus.MENUNGGU_KONFIRMASI,
            BookingStatus.DIKONFIRMASI,
            BookingStatus.SEDANG_DISERVIS
        )
}

object PointsRepository {
    private val db get() = FirebaseFirestore.getInstance()

    fun listen(
        uid: String,
        onBalance: (Long) -> Unit,
        onTransactions: (List<PointsTransaction>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        val userListener = db.collection("users").document(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { if (FirebaseAuth.getInstance().currentUser != null) onError(error) }
                else onBalance((snapshot?.get("points") as? Number)?.toLong() ?: 0L)
            }
        var utama: List<PointsTransaction> = emptyList()
        var lama: List<PointsTransaction> = emptyList()
        fun kirim() = onTransactions(
            (utama + lama).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
        )
        // Penukaran voucher versi lama dicatat di users/{uid}/pointsTransactions
        // dengan createdAt berupa angka milidetik; tetap ditampilkan.
        val legacyListener = db.collection("users").document(uid)
            .collection("pointsTransactions")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Setelah keluar akun, aturan menolak baca: itu bukan galat bagi pengguna
                    if (FirebaseAuth.getInstance().currentUser != null) onError(error)
                    return@addSnapshotListener
                }
                lama = snapshot?.documents.orEmpty().map { doc ->
                    PointsTransaction(
                        id = doc.id,
                        customerId = uid,
                        bookingId = doc.getString("bookingId").orEmpty(),
                        type = doc.getString("type").orEmpty(),
                        points = (doc.get("points") as? Number)?.toLong() ?: 0L,
                        description = doc.getString("description").orEmpty(),
                        createdAt = (doc.get("createdAt") as? Number)
                            ?.let { Timestamp(java.util.Date(it.toLong())) }
                    )
                }
                kirim()
            }
        val transactionListener = db.collection("points_transactions")
            .whereEqualTo("customerId", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    // Setelah keluar akun, aturan menolak baca: itu bukan galat bagi pengguna
                    if (FirebaseAuth.getInstance().currentUser != null) onError(error)
                    return@addSnapshotListener
                }
                utama = snapshot?.documents.orEmpty().map { doc ->
                    PointsTransaction(
                        id = doc.id,
                        customerId = doc.getString("customerId").orEmpty(),
                        bookingId = doc.getString("bookingId").orEmpty(),
                        type = doc.getString("type").orEmpty(),
                        points = (doc.get("points") as? Number)?.toLong() ?: 0L,
                        description = doc.getString("description").orEmpty(),
                        createdAt = doc.getTimestamp("createdAt")
                    )
                }
                kirim()
            }
        return ListenerRegistration {
            userListener.remove()
            transactionListener.remove()
            legacyListener.remove()
        }
    }

    fun displayDate(timestamp: Timestamp?): String = timestamp?.toDate()?.let {
        java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(it)
    } ?: "Menunggu waktu server"
}