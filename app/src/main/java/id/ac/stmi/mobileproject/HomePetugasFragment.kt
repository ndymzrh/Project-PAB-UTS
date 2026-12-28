package id.ac.stmi.mobileproject

import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import android.widget.Toast
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityHomePetugasBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class HomePetugasFragment : Fragment() {

    private val listEntrance by lazy { ListEntrance(binding.rvBooking) }

    private var _binding: ActivityHomePetugasBinding? = null
    private val binding get() = _binding!!
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }
    private var bookingListener: ListenerRegistration? = null
    private val bookingAdapter by lazy {
        BookingPetugasAdapter(allowStatusUpdate = false) { _, _, _ -> }
    }
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    // Beranda pemilik: ringkasan lintas bengkel dihitung dari booking, staf, teknisi, dan bengkel
    private var pemilik = false
    private var semuaBooking: List<BookingRecord> = emptyList()
    private var staf: List<StaffMember>? = null
    private var teknisi: List<Teknisi>? = null
    private var bengkel: List<Bengkel>? = null
    private val listenerPemilik = mutableListOf<ListenerRegistration>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = ActivityHomePetugasBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        pasangInsetAtas(binding.main)
        binding.rvBooking.layoutManager = LinearLayoutManager(requireContext())
        binding.rvBooking.adapter = bookingAdapter

        val uid = auth.currentUser?.uid ?: return
        // Peran dari kunjungan sebelumnya, supaya pemilik tidak sempat melihat tampilan petugas
        val prefs = requireContext().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
        terapkanPeran(prefs.getString("role_staf", "") == "pemilik")

        setupTopBar(showNotificationDot = false, tampilkanBantuan = false)
        setupClicks()
        loadStaff(uid)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        listenBookings()
        if (pemilik) mulaiListenerPemilik()
    }

    override fun onStop() {
        bookingListener?.remove()
        bookingListener = null
        hentikanListenerPemilik()
        super.onStop()
    }

    private fun listenBookings() {
        bookingListener?.remove()
        bookingListener = BookingRepository.listenAllBookings(
            onResult = { bookings -> if (_binding != null) renderBookings(bookings) },
            onError = { toast(it.message ?: "Gagal memuat booking") }
        )
    }

    private fun renderBookings(bookings: List<BookingRecord>) {
        semuaBooking = bookings
        if (pemilik) renderPemilik()
        val today = dateFormat.format(System.currentTimeMillis())
        val now = Calendar.getInstance()
        val activeStatuses = setOf(
            BookingStatus.MENUNGGU_KONFIRMASI,
            BookingStatus.DIKONFIRMASI,
            BookingStatus.SEDANG_DISERVIS
        )
        val todayBookings = bookings.count { it.bookingDate == today }
        val waiting = bookings.count { it.status == BookingStatus.MENUNGGU_KONFIRMASI }
        val running = bookings.count { it.status == BookingStatus.SEDANG_DISERVIS }
        val completedToday = bookings.count {
            it.status == BookingStatus.SELESAI &&
                    (it.completedAt?.let { timestamp -> dateFormat.format(timestamp.toDate()) == today }
                        ?: (it.bookingDate == today))
        }
        val monthlyRevenue = bookings
            .filter { it.status == BookingStatus.SELESAI }
            .filter { booking ->
                val completedAt = booking.completedAt
                if (completedAt != null) {
                    val completed = Calendar.getInstance().apply { time = completedAt.toDate() }
                    completed.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
                            completed.get(Calendar.MONTH) == now.get(Calendar.MONTH)
                } else {
                    booking.bookingDate.startsWith(today.substring(0, 7))
                }
            }
            .sumOf { it.totalPrice }

        binding.tvStatBookingHariIni.text = todayBookings.toString()
        binding.tvStatMenunggu.text = waiting.toString()
        binding.tvStatBerjalan.text = running.toString()
        binding.tvStatSelesai.text = completedToday.toString()
        binding.tvPendapatan.text = "${monthlyRevenue.keRupiah()} bulan ini"

        val preview = bookings.filter { it.status in activeStatuses }.take(3)
        bookingAdapter.submitList(preview) { listEntrance.onDataShown(preview.isNotEmpty()) }
        binding.tvNoBooking.isVisible = preview.isEmpty()
        binding.rvBooking.isVisible = preview.isNotEmpty()
    }

    private fun loadStaff(uid: String) {
        db.collection("users").document(uid).get().addOnSuccessListener { doc ->
            if (_binding == null) return@addOnSuccessListener
            val isPemilik = doc.getString("role") == "pemilik"
            requireContext().getSharedPreferences("app_prefs", android.content.Context.MODE_PRIVATE)
                .edit().putString("role_staf", if (isPemilik) "pemilik" else "petugas").apply()
            terapkanPeran(isPemilik)
            binding.tvStaffName.text = doc.getString("nama") ?: "Petugas"
            binding.tvStaffRole.text = if (isPemilik) "Pemilik" else "Petugas"
            binding.cardLaporan.visibility = if (isPemilik) View.VISIBLE else View.GONE
        }
    }

    private fun setupClicks() {
        val ctx = requireContext()
        // Booking dan Servis dibuka sebagai halaman tanpa bilah bawah, jadi kembali langsung ke Beranda ini
        // Menu cepat
        binding.menuBooking.setOnClickListener {
            startActivity(HalamanMenuPetugasActivity.intent(ctx, R.id.nav_booking))
        }
        binding.menuServis.setOnClickListener {
            startActivity(HalamanMenuPetugasActivity.intent(ctx, R.id.nav_servis))
        }
        binding.menuTeknisi.setOnClickListener {
            startActivity(Intent(ctx, KelolaTeknisiActivity::class.java))
        }
        binding.menuPelanggan.setOnClickListener {
            startActivity(Intent(ctx, PetugasPelangganActivity::class.java))
        }

        // Kartu Laporan Pendapatan diarahkan ke LaporanPendapatanActivity
        binding.cardLaporan.setOnClickListener {
            startActivity(Intent(ctx, LaporanPendapatanActivity::class.java))
        }

        // "Lihat semua" di samping judul Menu Cepat -> halaman semua menu
        binding.btnSemuaMenu.setOnClickListener {
            startActivity(Intent(ctx, SemuaMenuActivityPetugas::class.java))
        }
        // Beranda pemilik
        binding.cardPendapatan.setOnClickListener { startActivity(Intent(ctx, LaporanPendapatanActivity::class.java)) }
        binding.pmLaporan.setOnClickListener { startActivity(Intent(ctx, LaporanPendapatanActivity::class.java)) }
        binding.pmStaff.setOnClickListener { startActivity(Intent(ctx, KelolaStaffActivity::class.java)) }
        binding.pmBengkel.setOnClickListener { startActivity(Intent(ctx, BengkelActivityPetugas::class.java)) }
        binding.pmLayanan.setOnClickListener { startActivity(Intent(ctx, LayananActivityPetugas::class.java)) }
        binding.kolStaf.setOnClickListener { startActivity(Intent(ctx, KelolaStaffActivity::class.java)) }
        binding.kolTeknisi.setOnClickListener { startActivity(Intent(ctx, KelolaTeknisiActivity::class.java)) }
        binding.kolBengkel.setOnClickListener { startActivity(Intent(ctx, BengkelActivityPetugas::class.java)) }
        binding.btnSemuaMenuPemilik.setOnClickListener { startActivity(Intent(ctx, SemuaMenuActivityPetugas::class.java)) }
        // "Lihat semua" di samping judul Booking Masuk
        binding.btnLihatSemua.setOnClickListener {
            startActivity(HalamanMenuPetugasActivity.intent(ctx, R.id.nav_booking))
        }
    }

    private fun terapkanPeran(adalahPemilik: Boolean) {
        val berubah = pemilik != adalahPemilik
        pemilik = adalahPemilik
        binding.blokPetugas.isVisible = !adalahPemilik
        binding.blokPemilik.isVisible = adalahPemilik
        if (adalahPemilik) {
            if (berubah && isStarted()) mulaiListenerPemilik()
            renderPemilik()
        } else {
            hentikanListenerPemilik()
        }
    }

    private fun isStarted() = viewLifecycleOwnerLiveData.value?.lifecycle?.currentState
        ?.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) == true

    private fun mulaiListenerPemilik() {
        if (listenerPemilik.isNotEmpty()) return
        listenerPemilik += StaffRepository.listen(
            onResult = { staf = it; if (_binding != null) renderPemilik() },
            onError = { }
        )
        listenerPemilik += TeknisiRepository.listen(
            onResult = { teknisi = it; if (_binding != null) renderPemilik() },
            onError = { }
        )
        listenerPemilik += db.collection("bengkel").addSnapshotListener { snap, _ ->
            bengkel = snap?.documents.orEmpty().mapNotNull { it.toBengkel() }
                .filter { it.aktif }.sortedBy { it.nama }
            if (_binding != null) renderPemilik()
        }
    }

    private fun hentikanListenerPemilik() {
        listenerPemilik.forEach { it.remove() }
        listenerPemilik.clear()
    }

    private fun waktuSelesai(b: BookingRecord): Long =
        b.completedAt?.toDate()?.time
            ?: runCatching { dateFormat.parse(b.bookingDate)?.time }.getOrNull()
            ?: 0L

    private fun pendapatan(bookings: List<BookingRecord>, dari: Long, sampai: Long): Long =
        bookings.filter { it.status == BookingStatus.SELESAI && waktuSelesai(it) in dari..sampai }
            .sumOf { it.totalPrice }

    private fun tampilkanDelta(tv: TextView, sekarang: Long, sebelum: Long, pembanding: String) {
        val ctx = requireContext()
        if (sebelum <= 0L) {
            tv.text = if (sekarang > 0L) "Belum ada pembanding $pembanding" else "Belum ada transaksi selesai"
            tv.setTextColor(ContextCompat.getColor(ctx, R.color.bk_text_secondary))
            return
        }
        val persen = Math.round((sekarang - sebelum) * 100.0 / sebelum).toInt()
        when {
            persen > 0 -> {
                tv.text = "+$persen% dari $pembanding"
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.bk_naik))
            }
            persen < 0 -> {
                tv.text = "$persen% dari $pembanding"
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.bk_bahaya))
            }
            else -> {
                tv.text = "Sama dengan $pembanding"
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.bk_text_secondary))
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun teks(isi: String, ukuran: Float, warna: Int, tebal: Boolean = false) =
        TextView(requireContext()).apply {
            text = isi
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ukuran)
            setTextColor(ContextCompat.getColor(requireContext(), warna))
            if (tebal) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun garis() = View(requireContext()).apply {
        layoutParams = LinearLayout.LayoutParams(-1, 1)
        setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bk_stroke_soft))
    }

    private fun renderPemilik() {
        if (_binding == null || !pemilik) return
        val now = System.currentTimeMillis()
        val (awalHari, akhirHari) = RentangTanggal.hariIni()
        val awalKemarin = RentangTanggal.awalHari(awalHari - 1)
        val (awalBulan, akhirBulan) = RentangTanggal.bulanIni()
        val awalBulanLalu = RentangTanggal.bulanLalu().first
        val today = dateFormat.format(now)
        val bookings = semuaBooking

        // Pendapatan: hari ini dibanding kemarin penuh, bulan ini dibanding periode sama bulan lalu
        val hariIni = pendapatan(bookings, awalHari, akhirHari)
        val kemarin = pendapatan(bookings, awalKemarin, awalHari - 1)
        val bulanIni = pendapatan(bookings, awalBulan, akhirBulan)
        val bulanLaluSama = pendapatan(bookings, awalBulanLalu, awalBulanLalu + (now - awalBulan))
        binding.tvPemPendapatanHari.text = hariIni.keRupiah()
        tampilkanDelta(binding.tvPemDeltaHari, hariIni, kemarin, "kemarin")
        binding.tvPemPendapatanBulan.text = bulanIni.keRupiah()
        tampilkanDelta(binding.tvPemDeltaBulan, bulanIni, bulanLaluSama, "bulan lalu")

        val bookingHariIni = bookings.count { it.bookingDate == today }
        val menunggu = bookings.count { it.status == BookingStatus.MENUNGGU_KONFIRMASI }
        val berjalan = bookings.count { it.status == BookingStatus.SEDANG_DISERVIS }
        val selesaiHariIni = bookings.count {
            it.status == BookingStatus.SELESAI && waktuSelesai(it) in awalHari..akhirHari
        }
        binding.tvPemBooking.text = bookingHariIni.toString()
        binding.tvPemMenunggu.text = "$menunggu menunggu konfirmasi"
        binding.tvPemBerjalan.text = berjalan.toString()
        binding.tvPemSelesai.text = "$selesaiHariIni selesai hari ini"

        val daftarStaf = staf
        val daftarBengkel = bengkel
        val daftarTeknisi = teknisi

        // Per bengkel
        binding.llBengkel.removeAllViews()
        if (daftarBengkel.isNullOrEmpty()) {
            binding.llBengkel.addView(
                teks(if (daftarBengkel == null) "Memuat bengkel..." else "Belum ada bengkel aktif",
                    13f, R.color.bk_text_secondary).apply { setPadding(0, dp(12), 0, dp(12)) }
            )
        } else {
            daftarBengkel.forEachIndexed { i, b ->
                val miliknya = bookings.filter { it.workshopId == b.id }
                val bookingB = miliknya.count { it.bookingDate == today }
                val jalanB = miliknya.count { it.status == BookingStatus.SEDANG_DISERVIS }
                val uangB = pendapatan(miliknya, awalHari, akhirHari)
                val petugasB = daftarStaf?.count { it.role == "petugas" && it.aktif && it.workshopId == b.id }
                val baris = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(12), 0, dp(12))
                }
                val kiri = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
                kiri.addView(teks(b.nama, 15f, R.color.bk_text_primary, true))
                val rincian = buildString {
                    append("$bookingB booking • $jalanB berjalan")
                    if (petugasB != null) append(" • $petugasB petugas")
                }
                kiri.addView(teks(rincian, 12f, R.color.bk_text_secondary).apply { setPadding(0, dp(2), 0, 0) })
                baris.addView(kiri, LinearLayout.LayoutParams(0, -2, 1f))
                baris.addView(teks(uangB.keRupiah(), 14f, R.color.bk_primary_text, true))
                if (i > 0) binding.llBengkel.addView(garis())
                binding.llBengkel.addView(baris)
            }
        }

        // Perlu perhatian
        val perhatian = mutableListOf<Pair<String, () -> Unit>>()
        val lamaMenunggu = bookings.count {
            it.status == BookingStatus.MENUNGGU_KONFIRMASI &&
                    (it.createdAt?.toDate()?.time ?: now) < now - 60 * 60 * 1000L
        }
        if (lamaMenunggu > 0) {
            perhatian += "$lamaMenunggu booking menunggu konfirmasi lebih dari 1 jam" to {
                startActivity(HalamanMenuPetugasActivity.intent(requireContext(), R.id.nav_booking))
            }
        }
        if (daftarStaf != null && daftarBengkel != null) {
            val tanpaPetugas = daftarBengkel.filter { b ->
                daftarStaf.none { it.role == "petugas" && it.aktif && it.workshopId == b.id }
            }
            if (tanpaPetugas.isNotEmpty()) {
                perhatian += "Belum ada petugas aktif di ${tanpaPetugas.joinToString { it.nama }}" to {
                    startActivity(Intent(requireContext(), KelolaStaffActivity::class.java))
                }
            }
        }
        val nonaktif = daftarStaf?.count { !it.aktif } ?: 0
        if (nonaktif > 0) {
            perhatian += "$nonaktif akun staf dinonaktifkan" to {
                startActivity(Intent(requireContext(), KelolaStaffActivity::class.java))
            }
        }
        binding.llPerhatian.removeAllViews()
        if (perhatian.isEmpty()) {
            binding.llPerhatian.addView(
                teks("Semua aman. Tidak ada yang perlu ditindak.", 13f, R.color.bk_text_secondary)
                    .apply { setPadding(0, dp(12), 0, dp(12)) }
            )
        } else {
            perhatian.forEachIndexed { i, (isi, aksi) ->
                if (i > 0) binding.llPerhatian.addView(garis())
                binding.llPerhatian.addView(
                    teks(isi, 14f, R.color.bk_text_primary, true).apply {
                        setPadding(0, dp(12), 0, dp(12))
                        compoundDrawablePadding = dp(8)
                        setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_chevron_right, 0)
                        compoundDrawableTintList = android.content.res.ColorStateList.valueOf(
                            ContextCompat.getColor(requireContext(), R.color.bk_text_secondary)
                        )
                        setOnClickListener { aksi() }
                    }
                )
            }
        }

        // Tim dan bengkel
        binding.tvTimStaf.text = (daftarStaf?.count { it.aktif } ?: 0).toString()
        binding.tvTimTeknisi.text = (daftarTeknisi?.count { it.aktif } ?: 0).toString()
        binding.tvTimBengkel.text = (daftarBengkel?.size ?: 0).toString()
    }

    private fun toast(msg: String) =
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
}