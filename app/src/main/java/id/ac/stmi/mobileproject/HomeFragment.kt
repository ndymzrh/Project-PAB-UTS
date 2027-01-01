package id.ac.stmi.mobileproject

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.card.MaterialCardView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityHomeCustomerBinding
import java.text.NumberFormat
import java.util.Locale

class HomeFragment : Fragment() {

    private var _binding: ActivityHomeCustomerBinding? = null
    private val binding get() = _binding!!
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    private val promoMasuk by lazy { ListEntrance(binding.promoContainer) }
    private var currentVehicle: Vehicle? = null
    private var userReg: ListenerRegistration? = null
    private var vehiclesReg: ListenerRegistration? = null
    private var bookingsReg: ListenerRegistration? = null
    private var promoListener: PromoListener? = null
    private var activeBookingId: String? = null
    private var pantauBilahBawah: View.OnLayoutChangeListener? = null
    private val idFormat = NumberFormat.getIntegerInstance(Locale("id", "ID"))

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = ActivityHomeCustomerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Padding atas = tinggi status bar, area itu ikut berwarna sama dengan top bar
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topBarContainer.root.setPadding(0, bars.top, 0, 0)
            insets
        }
        ViewCompat.requestApplyInsets(binding.main)

        setupTopBar(
            showNotificationDot = true,
            onLogout = {
                userReg?.remove()
                vehiclesReg?.remove()
                bookingsReg?.remove()
                userReg = null
                vehiclesReg = null
                bookingsReg = null
                requireActivity().confirmLogout()
            }
        )
        showActiveBooking(null)
        pasangGelembungAsisten()

        // Isi promo contoh sekali saja bila belum ada
        PromoStore.seedSekali(requireContext())

        setupClicks()
    }

    /** Gelembung asisten di kanan bawah, tepat di atas bilah bawah; tertutup sampai aplikasi dibuka lagi. */
    private fun pasangGelembungAsisten() {
        val b = binding
        b.chatBubble.visibility = if (ChatGelembung.ditutup) View.GONE else View.VISIBLE
        b.chatBubbleBuka.setOnClickListener {
            startActivity(Intent(requireContext(), ChatActivity::class.java))
        }
        b.chatBubbleTutup.setOnClickListener {
            ChatGelembung.ditutup = true
            b.chatBubble.visibility = View.GONE
        }
        val bilah = requireActivity().findViewById<View>(R.id.navContainer) ?: return
        val jarak = (4 * resources.displayMetrics.density).toInt()
        fun sesuaikan() {
            val params = b.chatBubble.layoutParams as ViewGroup.MarginLayoutParams
            val baru = bilah.height + jarak
            if (params.bottomMargin != baru) {
                params.bottomMargin = baru
                b.chatBubble.layoutParams = params
            }
        }
        sesuaikan()
        pantauBilahBawah = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sesuaikan() }
            .also { bilah.addOnLayoutChangeListener(it) }
    }

    // Listener dipasang tiap layar tampil & dilepas saat tersembunyi,
    // supaya data ikut segar setelah kembali dari halaman lain.
    override fun onStart() {
        super.onStart()

        // Promo dipasang sebelum cek uid supaya tetap tampil
        promoListener = PromoStore.listen(
            requireContext(),
            onChange = { tampilPromo(it) },
            onError = { toast("Gagal memuat promo") }
        )

        val uid = auth.currentUser?.uid ?: return
        userReg = listenUser(uid)
        vehiclesReg = listenVehicles(uid)
        bookingsReg = listenBookings(uid)
    }

    override fun onStop() {
        super.onStop()
        promoListener?.remove()
        promoListener = null
        userReg?.remove()
        vehiclesReg?.remove()
        bookingsReg?.remove()
        userReg = null
        vehiclesReg = null
        bookingsReg = null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        pantauBilahBawah?.let { requireActivity().findViewById<View>(R.id.navContainer)?.removeOnLayoutChangeListener(it) }
        pantauBilahBawah = null
        _binding = null
    }

    /** Promo dari PromoStore (data yang sama dengan yang dibuat petugas) */
    private fun tampilPromo(semua: List<PromoItem>) {
        // Hanya promo yang sedang berlaku (sudah mulai & belum berakhir)
        val sekarang = System.currentTimeMillis()
        val aktif = semua.filter { it.mulai <= sekarang && it.berakhir >= sekarang }
        val wadah = binding.promoContainer
        wadah.removeAllViews()
        binding.tvPromoHeader.visibility = if (aktif.isEmpty()) View.GONE else View.VISIBLE

        fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
        fun teks(t: String, ukuran: Float) = TextView(requireContext()).apply {
            text = t
            textSize = ukuran
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }

        aktif.forEach { p ->
            val gambar = ImageView(requireContext()).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageResource(requireContext().drawableId(p.gambar))
            }
            val info = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#99000000"))
                setPadding(dp(14), dp(8), dp(14), dp(10))
                val label = when {
                    p.jenisDiskon.equals("Persen", ignoreCase = true) -> "${p.nilai}%"
                    p.nilai > 0L -> "Rp ${idFormat.format(p.nilai)}"
                    else -> "GRATIS"
                }
                addView(teks(label, 26f))
                addView(teks(p.judul, 15f))
                addView(teks("Kode: ${p.kode} • s/d ${p.berakhir.toTanggal()}", 12f))
            }
            val kartu = MaterialCardView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(dp(320), dp(170))
                    .apply { marginEnd = dp(12) }
                radius = dp(20).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
                strokeColor = requireContext().getColor(R.color.bk_stroke_soft)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    (activity as? MainCustomerActivity)?.pilihTab(R.id.nav_promo)
                }
                addView(gambar, FrameLayout.LayoutParams(-1, -1))
                addView(info, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            }
            wadah.addView(kartu)
        }
        promoMasuk.onDataShown(aktif.isNotEmpty())
    }

    /** Nama + poin dari dokumen users/{uid} (realtime) */
    private fun listenUser(uid: String): ListenerRegistration =
        db.collection("users").document(uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    if (FirebaseAuth.getInstance().currentUser != null) toast("Gagal memuat profil")
                    return@addSnapshotListener
                }
                // Field "nama" sesuai RegisterActivity (fallback ke "name")
                val name = snap?.getString("nama")
                    ?: snap?.getString("name")
                    ?: auth.currentUser?.displayName
                    ?: "Pelanggan"
                val points = snap?.getLong("points") ?: 0L

                binding.tvUserName.text = name
                binding.tvPoints.text = idFormat.format(points)
            }

    /** Kendaraan dari sub-koleksi users/{uid}/vehicles (realtime) */
    private fun listenVehicles(uid: String): ListenerRegistration =
        db.collection("users").document(uid).collection("vehicles")
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    if (FirebaseAuth.getInstance().currentUser != null) toast("Gagal memuat kendaraan")
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().mapNotNull { doc ->
                    doc.toObject(Vehicle::class.java)?.copy(id = doc.id)
                }
                // Prioritas: mobil utama, kalau tidak ada ambil yang pertama
                currentVehicle = list.firstOrNull { it.primary } ?: list.firstOrNull()
                showVehicle(currentVehicle)
            }

    private fun showVehicle(v: Vehicle?) {
        if (v == null) {
            binding.tvVehicleName.text = "Belum ada kendaraan"
            binding.tvPlateNumber.text = "Ketuk untuk menambahkan mobil"
            binding.progressService.max = 100
            binding.progressService.progress = 0
            binding.tvServiceProgress.text = "-"
            return
        }

        binding.tvVehicleName.text = v.displayName
        binding.tvPlateNumber.text = v.plateNumber

        val interval = v.serviceIntervalKm.coerceAtLeast(1L)
        val used = (v.odometer - v.lastServiceOdometer).coerceIn(0L, interval)

        binding.progressService.max = interval.toInt()
        binding.progressService.progress = used.toInt()
        binding.tvServiceProgress.text =
            "${idFormat.format(used)}/${idFormat.format(interval)} km"
    }

    private fun listenBookings(uid: String): ListenerRegistration =
        BookingRepository.listenCustomerBookings(
            uid = uid,
            onResult = { bookings ->
                val active = bookings.firstOrNull {
                    it.status in setOf(
                        BookingStatus.MENUNGGU_KONFIRMASI,
                        BookingStatus.DIKONFIRMASI,
                        BookingStatus.SEDANG_DISERVIS
                    )
                }
                showActiveBooking(active)
            },
            onError = { toast("Gagal memuat booking") }
        )

    private fun showActiveBooking(booking: BookingRecord?) {
        val ada = booking != null
        binding.tvBookingHeader.visibility = if (ada) View.VISIBLE else View.GONE
        binding.cardActiveBooking.visibility = if (ada) View.VISIBLE else View.GONE
        activeBookingId = booking?.id
        if (booking != null) {
            binding.tvBookingTitle.text = booking.serviceNames.ifBlank { "Booking servis" }
            binding.tvBookingSchedule.text = "${booking.workshopName} - ${booking.scheduleText}"
            binding.tvBookingStatus.text = booking.labelStatus
        }
    }

    private fun setupClicks() {
        binding.cardVehicle.setOnClickListener {
            startActivity(Intent(requireContext(), MyVehiclesActivityCustomer::class.java))
        }

        binding.menuBooking.setOnClickListener {
            startActivity(Intent(requireContext(), BookingListActivityCustomer::class.java))
        }
        binding.menuLayanan.setOnClickListener {
            startActivity(Intent(requireContext(), LayananActivity::class.java))
        }
        binding.menuBengkel.setOnClickListener {
            startActivity(Intent(requireContext(), BengkelListActivityCustomer::class.java))
        }
        binding.menuRiwayat.setOnClickListener {
            startActivity(Intent(requireContext(), RiwayatBookingActivityCustomer::class.java))
        }
        binding.cardActiveBooking.setOnClickListener {
            activeBookingId?.let { bookingId ->
                startActivity(
                    Intent(requireContext(), BookingSuccessActivity::class.java)
                        .putExtra(BookingSuccessActivity.EXTRA_BOOKING_ID, bookingId)
                )
            }
        }
    }

    private fun goToLogin() {
        // Ganti LoginActivity dengan activity login Anda
        startActivity(Intent(requireContext(), LoginActivity::class.java))
        requireActivity().finish()
    }

    private fun toast(msg: String) =
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
}