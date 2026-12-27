package id.ac.stmi.mobileproject

import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import id.ac.stmi.mobileproject.databinding.ActivityAlamatBinding

/** Alamat pelanggan (satu alamat). Bentuk datanya dijelaskan di [AlamatPelanggan]. */
class AlamatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAlamatBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAlamatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val headerTop = binding.header.paddingTop
        val panelBottom = binding.panelSimpan.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            binding.header.updatePadding(top = headerTop + bars.top)
            binding.panelSimpan.updatePadding(bottom = panelBottom + bars.bottom)
            insets
        }
        binding.btnBack.setOnClickListener { finish() }

        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            toast(getString(R.string.belum_login))
            finish()
            return
        }
        val akun = FirebaseFirestore.getInstance().collection("users").document(uid)
        val wilayah = PilihWilayah(this, binding.wilayah)

        // Tombol dikunci sampai data lama terbaca, supaya tidak tertimpa isian kosong
        binding.btnSimpan.isEnabled = false
        akun.get()
            .addOnSuccessListener { d ->
                val peta = AlamatPelanggan.peta(d)
                if (peta != null) {
                    wilayah.isi(peta)
                    binding.etDetail.setText(peta["detail"] as? String ?: "")
                } else {
                    // Alamat yang hanya diketik di Edit Profil
                    binding.etDetail.setText(AlamatPelanggan.teks(d))
                }
                binding.btnSimpan.isEnabled = true
            }
            .addOnFailureListener { toast(getString(R.string.gagal_memuat)) }

        binding.btnSimpan.setOnClickListener {
            val detail = binding.etDetail.text?.toString()?.trim().orEmpty()
            binding.tilDetail.error = if (detail.isEmpty()) "Wajib diisi" else null
            val data = wilayah.data
            val kurang = data.isEmpty() && !wilayah.gagalMuat
            wilayah.tampilkanError(if (kurang) "Wajib diisi" else null)
            if (kurang || detail.isEmpty()) return@setOnClickListener

            binding.btnSimpan.isEnabled = false
            val peta = data + ("detail" to detail)
            val isian = mutableMapOf<String, Any>(
                "alamat" to AlamatPelanggan.gabung(peta),
                "alamat_wilayah" to peta
            )
            data["kabupaten"]?.let { isian["kota"] = it.replace("Administrasi ", "") }
            akun.update(isian)
                .addOnSuccessListener {
                    toast("Alamat tersimpan")
                    finish()
                }
                .addOnFailureListener {
                    binding.btnSimpan.isEnabled = true
                    toast(getString(R.string.gagal_menyimpan))
                }
        }
    }

    private fun toast(pesan: String) = Toast.makeText(this, pesan, Toast.LENGTH_SHORT).show()
}
