package id.ac.stmi.mobileproject

import android.content.Intent
import android.os.Bundle
import android.view.View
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
    }

    override fun onStop() {
        bookingListener?.remove()
        bookingListener = null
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
            binding.tvStaffName.text = doc.getString("nama") ?: "Petugas"
            binding.tvStaffRole.text = if (isPemilik) "Pemilik" else "Petugas"
            binding.cardLaporan.visibility = if (isPemilik) View.VISIBLE else View.GONE
        }
    }

    private fun setupClicks() {
        val host = activity as? MainPetugasActivity
        val ctx = requireContext()
        // Menu cepat
        binding.menuBooking.setOnClickListener { host?.pilihTab(R.id.nav_booking) }
        binding.menuServis.setOnClickListener { host?.pilihTab(R.id.nav_servis) }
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
        // "Lihat semua" di samping judul Booking Masuk
        binding.btnLihatSemua.setOnClickListener { host?.pilihTab(R.id.nav_booking) }
    }

    private fun toast(msg: String) =
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
}