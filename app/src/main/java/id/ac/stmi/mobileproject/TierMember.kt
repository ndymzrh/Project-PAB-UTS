package id.ac.stmi.mobileproject

/**
 * Tingkat member pelanggan, dihitung dari jumlah booking yang berstatus SELESAI.
 * Tidak disimpan di database: selalu dihitung ulang dari riwayat booking.
 */
enum class TierMember(val label: String, val minServis: Int) {
    BARU("Member Baru", 0),
    LOYAL("Member Loyal", 5),
    PRIORITAS("Member Prioritas", 15);

    /** Tingkat setelah ini, null bila sudah yang tertinggi. */
    val berikutnya: TierMember? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun untuk(servisSelesai: Int): TierMember =
            entries.last { servisSelesai >= it.minServis }

        fun hitungSelesai(booking: List<BookingRecord>): Int =
            booking.count { it.status == BookingStatus.SELESAI }
    }
}
