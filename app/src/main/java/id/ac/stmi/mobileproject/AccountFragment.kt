package id.ac.stmi.mobileproject

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.app.ActivityOptionsCompat
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityAccountBinding
import id.ac.stmi.mobileproject.databinding.ItemMenuRowBinding
import java.text.NumberFormat
import java.util.Locale

/**
 * Halaman Akun.
 * Layout : res/layout/activity_account.xml (ViewBinding -> ActivityAccountBinding)
 * Data   : Firestore users/{uid} dan users/{uid}/vehicles
 */
class AccountFragment : Fragment() {

    private var _binding: ActivityAccountBinding? = null
    private val binding get() = _binding!!

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    // Format angka gaya Indonesia: 39420 -> "39.420"
    private val idFormat = NumberFormat.getIntegerInstance(Locale("id", "ID"))

    private var currentVehicle: Vehicle? = null
    private var bookingListener: ListenerRegistration? = null
    private var userReg: ListenerRegistration? = null
    private var vehiclesReg: ListenerRegistration? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = ActivityAccountBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        pasangInsetAtas(binding.main)

        val uid = auth.currentUser?.uid ?: return

        setupTopBar(showNotificationDot = true)
        setupMenus()
        setupClicks()
        binding.tvTier.transitionName = TRANSISI_MEMBER
        binding.tvTier.setOnClickListener {
            startActivity(
                Intent(requireContext(), MemberActivity::class.java),
                ActivityOptionsCompat.makeSceneTransitionAnimation(requireActivity(), binding.tvTier, TRANSISI_MEMBER).toBundle()
            )
        }

        listenUser(uid)
        listenVehicles(uid)
        showActiveService(emptyList())
    }

    override fun onStart() {
        super.onStart()
        auth.currentUser?.uid?.let { listenActiveBookings(it) }
    }

    override fun onStop() {
        bookingListener?.remove()
        bookingListener = null
        super.onStop()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        userReg?.remove()
        vehiclesReg?.remove()
        userReg = null
        vehiclesReg = null
        _binding = null
    }

    // ------------------------------------------------------------------
    // 1. DATA PROFIL
    // ------------------------------------------------------------------
    private fun listenUser(uid: String) {
        userReg = db.collection("users").document(uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    if (FirebaseAuth.getInstance().currentUser != null) toast("Gagal memuat profil")
                    return@addSnapshotListener
                }
                val name = snap?.getString("nama")
                    ?: auth.currentUser?.displayName
                    ?: "Pelanggan"
                val phone = snap?.getString("no_hp") ?: "-"
                val email = snap?.getString("email") ?: auth.currentUser?.email ?: "-"
                val points = snap?.getLong("points") ?: 0L

                binding.tvName.text = name
                binding.tvAvatar.text = initialsOf(name)
                binding.tvPhone.text = phone
                binding.tvEmail.text = email
                binding.tvStatPoints.text = idFormat.format(points)
            }
    }

    private fun initialsOf(name: String): String =
        name.trim().split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "?" }

    // ------------------------------------------------------------------
    // 2. DATA KENDARAAN
    // ------------------------------------------------------------------
    private fun listenVehicles(uid: String) {
        vehiclesReg = db.collection("users").document(uid).collection("vehicles")
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    if (FirebaseAuth.getInstance().currentUser != null) toast("Gagal memuat kendaraan")
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().mapNotNull { doc ->
                    doc.toObject(Vehicle::class.java)?.copy(id = doc.id)
                }
                binding.tvStatCars.text = list.size.toString()

                currentVehicle = list.firstOrNull { it.primary } ?: list.firstOrNull()
                showVehicle(currentVehicle)
            }
    }

    private fun showVehicle(v: Vehicle?) {
        val ada = v != null
        binding.layoutVehicle.visibility = if (ada) View.VISIBLE else View.GONE
        binding.tvNoVehicle.visibility = if (ada) View.GONE else View.VISIBLE
        if (v == null) return

        binding.tvVehicleName.text = v.displayName
        binding.tvPlate.text = v.plateNumber
        binding.chipPrimary.visibility = if (v.primary) View.VISIBLE else View.GONE
        binding.tvOdometer.text = "${idFormat.format(v.odometer)} km"

        val nextKm = v.lastServiceOdometer + v.serviceIntervalKm
        binding.tvNextService.text = "${idFormat.format(nextKm)} km"
    }

    // ------------------------------------------------------------------
    // 3. SERVIS SEDANG BERJALAN (realtime dari koleksi "bookings")
    // ------------------------------------------------------------------
    /** Booking aktif = belum berstatus akhir (menunggu konfirmasi, dikonfirmasi, sedang diservis). */
    private fun listenActiveBookings(uid: String) {
        bookingListener?.remove()
        bookingListener = BookingRepository.listenCustomerBookings(
            uid = uid,
            onResult = { bookings ->
                showActiveService(bookings.filter { !it.status.isFinal })
                _binding?.tvTier?.text = TierMember.untuk(TierMember.hitungSelesai(bookings)).label + " \u203A"
            },
            onError = { showActiveService(emptyList()) }
        )
    }

    private fun showActiveService(aktif: List<BookingRecord>) {
        val ada = aktif.isNotEmpty()
        binding.cardActiveService.visibility = if (ada) View.VISIBLE else View.GONE
        binding.tvStatActive.text = aktif.size.toString()
        if (!ada) return

        // aktif sudah terurut: yang terbaru di atas
        val terbaru = aktif.first()
        val ringkas = "${terbaru.serviceNames.ifBlank { "Booking servis" }} • ${terbaru.status.label}"
        binding.tvActiveServiceDetail.text =
            if (aktif.size == 1) ringkas else "${aktif.size} booking aktif • $ringkas"
    }

    // ------------------------------------------------------------------
    // 4. BARIS MENU
    // ------------------------------------------------------------------
    private fun setupMenus() {
        bindMenu(binding.menuHistory, R.drawable.ic_receipt,
            R.string.menu_riwayat_title, R.string.menu_riwayat_sub) {
            startActivity(Intent(requireContext(), RiwayatBookingActivityCustomer::class.java))
        }
        bindMenu(binding.menuAddress, R.drawable.ic_location,
            R.string.menu_alamat_title, R.string.menu_alamat_sub) {
            startActivity(Intent(requireContext(), AlamatActivity::class.java))
        }
        bindMenu(binding.menuSettings, R.drawable.ic_notification,
            R.string.menu_setting_title, R.string.menu_setting_sub) {
            startActivity(Intent(requireContext(), PengaturanActivity::class.java))
        }

        bindMenu(binding.menuTema, R.drawable.ic_theme,
            R.string.menu_tema_title, 0) {
            ThemePrefs.tampilkanPilihan(requireActivity()) { _binding?.menuTema?.tvSubtitle?.text = ThemePrefs.labelSaatIni(requireContext()) }
        }
        binding.menuTema.tvSubtitle.text = ThemePrefs.labelSaatIni(requireContext())

        bindMenu(binding.menuCare, R.drawable.ic_headset,
            R.string.menu_cs_title, R.string.menu_cs_sub) {
            requireContext().bukaWhatsAppCS("Halo Annova AutoCare, saya ingin konsultasi teknis mengenai kendaraan saya.")
        }
        bindMenu(binding.menuFaq, R.drawable.ic_help_box,
            R.string.menu_faq_title, R.string.menu_faq_sub) {
            requireContext().bukaWhatsAppCS("Halo Annova AutoCare, saya butuh bantuan terkait estimasi waktu pengerjaan & suku cadang.")
        }
        bindMenu(binding.menuPolicy, R.drawable.ic_verified,
            R.string.menu_garansi_title, R.string.menu_garansi_sub) {
            toast("Kebijakan garansi & privasi")
        }
    }

    private fun bindMenu(
        row: ItemMenuRowBinding,
        iconRes: Int,
        titleRes: Int,
        subtitleRes: Int,
        onClick: () -> Unit
    ) {
        row.ivIcon.setImageResource(iconRes)
        row.tvTitle.setText(titleRes)
        if (subtitleRes != 0) row.tvSubtitle.setText(subtitleRes)
        row.root.setOnClickListener { onClick() }
    }

    // ------------------------------------------------------------------
    // 5. KLIK TOMBOL
    // ------------------------------------------------------------------
    private fun setupClicks() {
        binding.btnEditProfile.setOnClickListener {
            startActivity(Intent(requireContext(), EditProfileActivity::class.java))
        }
        binding.btnTrackService.setOnClickListener {
            startActivity(Intent(requireContext(), BookingListActivityCustomer::class.java))
        }
        binding.btnAddCar.setOnClickListener {
            startActivity(Intent(requireContext(), AddVehicleActivityCustomer::class.java))
        }
        binding.btnManageCar.setOnClickListener {
            startActivity(Intent(requireContext(), MyVehiclesActivityCustomer::class.java))
        }
        binding.btnBookService.setOnClickListener {
            startActivity(Intent(requireContext(), LayananActivity::class.java))
        }
        binding.btnLogout.setOnClickListener { confirmLogout() }
    }

    // ------------------------------------------------------------------
    // 7. LOGOUT
    // ------------------------------------------------------------------
    private fun confirmLogout() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.konfirmasi_keluar_title)
            .setMessage(R.string.konfirmasi_keluar_msg)
            .setNegativeButton(R.string.batal, null)
            .setPositiveButton(R.string.ya_keluar) { _, _ ->
                PushHelper.lepaskan()
                auth.signOut()
                goToLogin()
            }
            .show()
    }

    private fun goToLogin() {
        startActivity(
            Intent(requireContext(), LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        requireActivity().finish()
    }

    private fun toast(msg: String) =
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
}