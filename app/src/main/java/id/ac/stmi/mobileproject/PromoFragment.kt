package id.ac.stmi.mobileproject

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.core.content.ContextCompat
import com.google.android.material.chip.Chip
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import id.ac.stmi.mobileproject.databinding.ActivityPromoCustomerBinding
import java.text.NumberFormat
import java.util.Locale

class PromoFragment : Fragment() {

    private val listEntrance by lazy { ListEntrance(binding.rvPromo) }
    private var chipTerpilih = 0

    private var _binding: ActivityPromoCustomerBinding? = null
    private val binding get() = _binding!!

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    private val idFormat =
        NumberFormat.getIntegerInstance(Locale("id", "ID"))

    /** null = Semua kategori. */
    private var filter: KategoriPromo? = null
    private lateinit var promoAdapter: PetugasPromoAdapter

    private var semuaPromo: List<PromoItem> = emptyList()
    private var promoSudahDiklaim: Set<String> = emptySet()

    private var promoListener: PromoListener? = null
    private var voucherClaimListener: PromoListener? = null
    private var voucherJumlahListener: PromoListener? = null
    private var poinReg: ListenerRegistration? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = ActivityPromoCustomerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        pasangInsetAtas(binding.root)

        setupTopBar(showNotificationDot = true)

        val uid = auth.currentUser?.uid ?: return

        promoAdapter = PetugasPromoAdapter { promo ->
            startActivity(
                Intent(requireContext(), PromoDetailActivity::class.java)
                    .putExtra(PromoDetailActivity.EXTRA_PROMO_ID, promo.id)
            )
        }

        siapkanDaftar()
        setupCategoryChips()
        setupKartuPoinVoucher()

        PromoStore.seedSekali(requireContext())
        listenPoints(uid)
    }

    override fun onStart() {
        super.onStart()

        promoListener = PromoStore.listen(
            requireContext(),
            onChange = { promos ->
                semuaPromo = promos
                render()
            },
            onError = { toast("Gagal memuat promo") }
        )

        voucherClaimListener = VoucherStore.dengarkanPromoDiklaim(
            requireContext(),
            onChange = { ids ->
                promoSudahDiklaim = ids
                render()
            },
            onError = { toast("Gagal memuat status klaim promo") }
        )

        voucherJumlahListener = VoucherStore.listen(
            requireContext(),
            onError = { toast("Gagal memuat jumlah voucher") }
        ) { daftarVoucher ->
            binding.tvVoucherSaya.text =
                VoucherStore.jumlahTersedia(daftarVoucher).toString()
        }
    }

    override fun onStop() {
        super.onStop()

        promoListener?.remove()
        promoListener = null

        voucherClaimListener?.remove()
        voucherClaimListener = null

        voucherJumlahListener?.remove()
        voucherJumlahListener = null
    }

    override fun onDestroyView() {
        super.onDestroyView()
        poinReg?.remove()
        poinReg = null
        _binding = null
    }

    private fun siapkanDaftar() {
        binding.rvPromo.adapter = promoAdapter
    }

    private fun render() {
        val now = System.currentTimeMillis()

        val aktif = semuaPromo.filter { promo ->
            promo.berakhir >= now && promo.id !in promoSudahDiklaim
        }

        val kategori = filter
        val list = if (kategori == null) {
            aktif
        } else {
            aktif.filter { promo -> promo.kategori == kategori }
        }

        promoAdapter.submitList(list) { listEntrance.onDataShown(list.isNotEmpty()) }

        binding.tvPromoHeader.visibility = View.VISIBLE
        binding.scrollKategori.visibility = View.VISIBLE

        binding.rvPromo.visibility =
            if (list.isNotEmpty()) View.VISIBLE else View.GONE

        binding.tvKosong.visibility =
            if (list.isEmpty()) View.VISIBLE else View.GONE

        if (list.isEmpty()) {
            binding.tvKosong.text = when {
                semuaPromo.isEmpty() -> "Belum ada promo tersedia."
                aktif.isEmpty() -> "Semua promo sudah diklaim atau kedaluwarsa."
                else -> "Belum ada promo untuk kategori ini."
            }
        }
    }

    private fun listenPoints(uid: String) {
        poinReg = db.collection("users")
            .document(uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    if (FirebaseAuth.getInstance().currentUser != null) toast("Gagal memuat poin")
                    return@addSnapshotListener
                }

                val points = snap?.getLong("points") ?: 0L
                binding.tvPoinSaya.text = idFormat.format(points)
            }
    }

    private fun setupCategoryChips() {
        val chips = listOf(
            binding.chipSemua,
            binding.chipServis,
            binding.chipSparepart,
            binding.chipPoin
        )

        chips.forEach { chip ->
            chip.isCheckedIconVisible = false
            styleChip(chip, chip.isChecked)
        }

        binding.chipGroupKategori
            .setOnCheckedStateChangeListener { grup, checkedIds ->

                val checkedId = checkedIds.firstOrNull()
                    ?: return@setOnCheckedStateChangeListener

                chips.forEach { chip ->
                    styleChip(chip, chip.id == checkedId)
                }

                filter = when (checkedId) {
                    R.id.chipServis -> KategoriPromo.SERVIS
                    R.id.chipSparepart -> KategoriPromo.SPAREPART
                    R.id.chipPoin -> KategoriPromo.POIN
                    else -> null // chipSemua
                }

                val posisi = grup.indexOfChild(grup.findViewById(checkedId))
                listEntrance.replayOnNextData(if (posisi >= chipTerpilih) 1 else -1)
                chipTerpilih = posisi
                render()
            }
    }

    private fun styleChip(chip: Chip, selected: Boolean) {
        val primary = ContextCompat.getColor(requireContext(), R.color.bk_primary)

        chip.chipBackgroundColor =
            ColorStateList.valueOf(Color.TRANSPARENT)
        if (selected) PenggeserChip.pilih(chip)

        chip.setTextColor(if (selected) Color.WHITE else ContextCompat.getColor(requireContext(), R.color.bk_primary_text))
    }

    private fun setupKartuPoinVoucher() {
        binding.cardPoin.setOnClickListener {
            startActivity(Intent(requireContext(), RiwayatPoinCustActivity::class.java))
        }

        binding.cardVoucherSaya.setOnClickListener {
            startActivity(Intent(requireContext(), VoucherSayaActivity::class.java))
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
    }
}