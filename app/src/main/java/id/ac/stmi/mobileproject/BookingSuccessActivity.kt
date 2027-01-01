package id.ac.stmi.mobileproject

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import android.content.res.ColorStateList
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityBookingSuccessBinding

/**
 * Detail booking realtime. Judul, ikon, dan tombol mengikuti status booking:
 * baru dibuat -> "Booking berhasil dibuat", selesai -> "Servis selesai" + tombol invoice, dst.
 */
class BookingSuccessActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBookingSuccessBinding
    private var listener: ListenerRegistration? = null
    private var bookingSaatIni: BookingRecord? = null
    private var langkahDipilih = -1
    private var animDetail: ValueAnimator? = null
    private var langkahTerakhirLama = -1
    private var sedangMengubah = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBookingSuccessBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val bookingId = intent.getStringExtra(EXTRA_BOOKING_ID)
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (bookingId.isNullOrBlank() || uid.isNullOrBlank()) {
            toast("Data booking tidak ditemukan")
            finish()
            return
        }

        binding.trackBooking.onStepClick = { i ->
            langkahDipilih = if (langkahDipilih == i) -1 else i
            bookingSaatIni?.let { tampilkanDetailLangkah(it) }
        }

        val dariBuatBaru = intent.getBooleanExtra(EXTRA_DARI_BUAT_BARU, false)
        binding.btnBack.setOnClickListener {
            if (dariBuatBaru) {
                startActivity(
                    Intent(this, MainCustomerActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
            finish()
        }
        binding.btnBatalkan.setOnClickListener { bookingSaatIni?.let { mintaBatalkan(it) } }
        binding.btnUbahJadwal.setOnClickListener { bookingSaatIni?.let { mintaUbahJadwal(it) } }
        binding.btnViewPoints.setOnClickListener {
            startActivity(Intent(this, RiwayatPoinCustActivity::class.java))
        }
        binding.btnInvoice.setOnClickListener {
            startActivity(
                Intent(this, InvoiceBookingActivity::class.java)
                    .putExtra(InvoiceBookingActivity.EXTRA_BOOKING_ID, bookingId)
            )
        }

        listener = BookingRepository.listenOne(
            uid = uid,
            bookingId = bookingId,
            onResult = { booking ->
                binding.progress.isVisible = false
                if (booking == null) {
                    toast("Booking tidak ditemukan")
                    return@listenOne
                }
                render(booking)
            },
            onError = {
                binding.progress.isVisible = false
                toast("Gagal memuat detail booking")
            }
        )
    }

    override fun onDestroy() {
        listener?.remove()
        super.onDestroy()
    }

    private fun render(booking: BookingRecord) = with(binding) {
        renderHeading(booking.status)
        bookingSaatIni = booking
        val akhir = booking.langkahTerakhir
        if (akhir != langkahTerakhirLama) langkahDipilih = -1
        langkahTerakhirLama = akhir
        trackBooking.setState(akhir, booking.gagal, booking.labelGagalSingkat)
        tampilkanDetailLangkah(booking)

        tvBookingId.text = booking.id
        tvVehicle.text = "${booking.vehicleName} • ${booking.plateNumber}"
        tvServices.text = booking.serviceNames
        tvWorkshop.text = if (booking.technicianName.isBlank()) booking.workshopName
        else "${booking.workshopName}\nTeknisi: ${booking.technicianName}"
        tvSchedule.text = booking.scheduleText
        tvTotal.text = booking.totalPriceText

        tvStatus.text = booking.labelStatus
        tvStatus.setTextColor(
            getColor(if (booking.status.isFailed()) R.color.bk_red_dot else R.color.bk_accent)
        )

        // Points: hilang bila booking ditolak/dibatalkan, "diperoleh" bila selesai
        val adaPoints = !booking.status.isFailed()
        tvEstimatedPoints.isVisible = adaPoints
        tvPointsStatus.isVisible = adaPoints
        tvEstimatedPoints.text = if (booking.status == BookingStatus.SELESAI &&
            booking.pointsStatus == PointsStatus.AWARDED
        ) "${booking.awardedPoints} points" else "${booking.estimatedPoints} points"
        tvPointsStatus.text = when (booking.pointsStatus) {
            PointsStatus.PENDING -> "Pending — masuk setelah servis selesai"
            PointsStatus.AWARDED -> "Sudah diberikan"
            PointsStatus.REVERSED -> "Dikoreksi"
            PointsStatus.NOT_ELIGIBLE -> "Tidak memenuhi syarat"
        }
        tvPointsStatus.setTextColor(
            getColor(if (booking.pointsStatus == PointsStatus.AWARDED) R.color.bk_primary_text else R.color.bk_text_secondary)
        )

        // Invoice hanya setelah servis selesai
        val selesai = booking.status == BookingStatus.SELESAI
        btnInvoice.isVisible = selesai
        btnViewPoints.isVisible = !booking.status.isFailed()

        // Jadwal dan pembatalan hanya selama booking belum diservis
        val bisaDiubah = booking.status == BookingStatus.MENUNGGU_KONFIRMASI ||
                booking.status == BookingStatus.DIKONFIRMASI
        btnUbahJadwal.isVisible = bisaDiubah
        btnBatalkan.isVisible = bisaDiubah
    }

    private fun mintaBatalkan(booking: BookingRecord) {
        if (sedangMengubah) return
        val pengembalian = buildList {
            if (booking.voucherId != null) add("voucher")
            add("poin yang dipakai")
        }.joinToString(" dan ")
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Batalkan booking?")
            .setMessage("Booking ${booking.id} akan dibatalkan dan tidak bisa diaktifkan lagi. Jika ada, $pengembalian dikembalikan.")
            .setPositiveButton("Batalkan booking") { _, _ ->
                sedangMengubah = true
                BookingRepository.batalkanOlehPelanggan(
                    booking.id,
                    onSuccess = {
                        sedangMengubah = false
                        toast("Booking dibatalkan")
                    },
                    onError = {
                        sedangMengubah = false
                        toast(it.message ?: "Gagal membatalkan booking")
                    }
                )
            }
            .setNegativeButton("Tidak", null)
            .show()
    }

    private fun mintaUbahJadwal(booking: BookingRecord) {
        if (sedangMengubah) return
        tampilkanUbahJadwal(booking) { tanggal, jam ->
            sedangMengubah = true
            BookingRepository.ubahJadwal(
                booking.id, tanggal, jam,
                onSuccess = {
                    sedangMengubah = false
                    toast("Jadwal diubah. Menunggu konfirmasi bengkel lagi.")
                },
                onError = {
                    sedangMengubah = false
                    toast(it.message ?: "Gagal mengubah jadwal")
                }
            )
        }
    }

    private fun tampilkanDetailLangkah(booking: BookingRecord) = with(binding) {
        trackBooking.selectedStep = langkahDipilih
        val terbuka = langkahDipilih >= 0
        if (terbuka) {
            val (judul, waktu, ket) = booking.detailLangkah(langkahDipilih.coerceIn(0, 3))
            tvTrackJudul.text = judul
            tvTrackWaktu.text = waktu
            tvTrackWaktu.isVisible = waktu.isNotBlank()
            tvTrackKeterangan.text = ket
        }
        geserDetail(terbuka)
    }

    /**
     * Buka/tutup detail dengan menganimasikan tingginya (bukan transisi bawaan), supaya kartu di
     * bawahnya naik turun bersamaan dan tidak sempat bertumpuk dengan isi yang sedang menghilang.
     */
    private fun geserDetail(terbuka: Boolean) {
        val v = binding.blokDetail
        animDetail?.cancel()
        val lp = v.layoutParams
        if (!animatorsEnabled()) {
            v.isVisible = terbuka
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            v.alpha = 1f
            v.layoutParams = lp
            return
        }
        val dari: Int
        val ke: Int
        if (terbuka) {
            if (v.isVisible && lp.height == ViewGroup.LayoutParams.WRAP_CONTENT) return
            val induk = v.parent as View
            val lebar = induk.width - induk.paddingLeft - induk.paddingRight
            v.measure(
                View.MeasureSpec.makeMeasureSpec(lebar.coerceAtLeast(1), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            ke = v.measuredHeight
            dari = if (v.isVisible) v.height else 0
            if (!v.isVisible) { lp.height = 0; v.alpha = 0f; v.layoutParams = lp; v.isVisible = true }
        } else {
            if (!v.isVisible) return
            dari = v.height
            ke = 0
        }
        val alphaDari = v.alpha
        val alphaKe = if (terbuka) 1f else 0f
        animDetail = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (terbuka) 260L else 220L
            interpolator = FastOutSlowInInterpolator()
            addUpdateListener {
                val f = it.animatedValue as Float
                lp.height = (dari + (ke - dari) * f).toInt()
                v.alpha = alphaDari + (alphaKe - alphaDari) * f
                v.layoutParams = lp
            }
            addListener(object : AnimatorListenerAdapter() {
                private var batal = false
                override fun onAnimationCancel(a: Animator) { batal = true }
                override fun onAnimationEnd(a: Animator) {
                    if (batal) return
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    v.alpha = 1f
                    v.isVisible = terbuka
                    v.layoutParams = lp
                }
            })
            start()
        }
    }

    private fun renderHeading(status: BookingStatus) = with(binding) {
        val (judul, sub) = when (status) {
            BookingStatus.MENUNGGU_KONFIRMASI ->
                "Booking berhasil dibuat" to "Simpan ID booking ini untuk ditunjukkan ke petugas."
            BookingStatus.DIKONFIRMASI ->
                "Booking dikonfirmasi" to "Datang ke bengkel sesuai jadwal dan tunjukkan ID booking."
            BookingStatus.SEDANG_DISERVIS ->
                "Kendaraan sedang diservis" to "Status akan diperbarui otomatis saat servis selesai."
            BookingStatus.SELESAI ->
                "Servis selesai" to "Terima kasih! Invoice dan points Anda sudah tersedia."
            BookingStatus.DITOLAK ->
                "Booking ditolak" to "Maaf, booking ini tidak dapat diproses oleh bengkel."
            BookingStatus.DIBATALKAN ->
                "Booking dibatalkan" to "Booking ini telah dibatalkan."
        }
        tvHeading.text = judul
        tvSubheading.text = sub

        val gagal = status.isFailed()
        ivStatusIcon.isVisible = gagal || status == BookingStatus.SELESAI
        if (gagal) {
            // Ikon silang sudah berwarna sendiri (lingkaran merah + silang putih): tanpa tint/filter
            ivStatusIcon.setImageResource(R.drawable.ic_status_cross)
            ImageViewCompat.setImageTintList(ivStatusIcon, null)
            ivStatusIcon.clearColorFilter()
        } else {
            // Ikon centang diwarnai lewat tint
            ivStatusIcon.setImageResource(R.drawable.ic_svc_check_circle)
            ImageViewCompat.setImageTintList(
                ivStatusIcon,
                ColorStateList.valueOf(getColor(R.color.bk_primary_text))
            )
        }
    }

    private fun BookingStatus.isFailed() = this == BookingStatus.DITOLAK || this == BookingStatus.DIBATALKAN

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        const val EXTRA_BOOKING_ID = "booking_id"
        const val EXTRA_DARI_BUAT_BARU = "dari_buat_baru"
    }
}