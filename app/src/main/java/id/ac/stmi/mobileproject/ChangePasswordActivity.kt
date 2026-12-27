package id.ac.stmi.mobileproject

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import id.ac.stmi.mobileproject.databinding.ActivityChangePasswordBinding

/**
 * Halaman Ubah Kata Sandi.
 * Layout : res/layout/activity_change_password.xml (ViewBinding -> ActivityChangePasswordBinding)
 *
 * Alur Firebase:
 *   1. reauthenticate()  -> verifikasi kata sandi LAMA (wajib oleh Firebase)
 *   2. updatePassword()  -> kata sandi di Firebase Auth diganti
 *   3. (opsional) catat waktu ganti ke Firestore: users/{uid}.pw_updated_at
 *
 * Kata sandi TIDAK disimpan di Firestore. Firebase Auth menyimpannya dalam bentuk hash.
 */
class ChangePasswordActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChangePasswordBinding

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { FirebaseFirestore.getInstance() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Ikon bilah status putih, karena header-nya gelap
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT))
        binding = ActivityChangePasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Header di bawah status bar, tombol di atas navigation bar atau keyboard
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

        if (auth.currentUser == null) {
            toast("Silakan login terlebih dahulu")
            finish()
            return
        }

        setupClicks()
        setupSyarat()
    }

    private fun setupClicks() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnHelp.setOnClickListener {
            startActivity(
                Intent(this, ForgotPasswordActivity::class.java)
                    .putExtra(ForgotPasswordActivity.EXTRA_EMAIL, auth.currentUser?.email)
            )
        }
        binding.btnSave.setOnClickListener { onSaveClicked() }
    }

    /** Error hilang begitu diketik ulang, dan daftar syarat diperbarui. */
    private fun setupSyarat() {
        listOf(
            binding.etOldPassword to binding.tilOldPassword,
            binding.etNewPassword to binding.tilNewPassword,
            binding.etConfirmPassword to binding.tilConfirmPassword
        ).forEach { (kolom, bingkai) ->
            kolom.doAfterTextChanged {
                bingkai.error = null
                bingkai.isErrorEnabled = false
                periksaSyarat()
            }
        }
        periksaSyarat()
    }

    private fun periksaSyarat() {
        val lama = binding.etOldPassword.text.toString()
        val baru = binding.etNewPassword.text.toString()
        val ulang = binding.etConfirmPassword.text.toString()
        tandai(binding.syaratPanjang, baru.length >= 6)
        tandai(binding.syaratBeda, lama.isNotEmpty() && baru.isNotEmpty() && baru != lama)
        tandai(binding.syaratCocok, ulang.isNotEmpty() && ulang == baru)
    }

    /** Bentuk ikon ikut berubah, jadi status tidak hanya dibedakan lewat warna. */
    private fun tandai(baris: TextView, terpenuhi: Boolean) {
        val ikon = ContextCompat.getDrawable(
            this, if (terpenuhi) R.drawable.ic_svc_check else R.drawable.ic_syarat_belum
        )?.mutate()
        if (terpenuhi) ikon?.setTint(ContextCompat.getColor(this, R.color.bk_primary_text))
        val ukuran = (18 * resources.displayMetrics.density).toInt()
        ikon?.setBounds(0, 0, ukuran, ukuran)
        baris.setCompoundDrawablesRelative(ikon, null, null, null)
        ViewCompat.setStateDescription(baris, if (terpenuhi) "Terpenuhi" else "Belum terpenuhi")
    }

    // ------------------------------------------------------------------
    // Simpan
    // ------------------------------------------------------------------
    private fun onSaveClicked() {
        val old = binding.etOldPassword.text.toString()
        val new = binding.etNewPassword.text.toString()
        val confirm = binding.etConfirmPassword.text.toString()

        // --- Validasi ---
        if (old.isEmpty()) {
            binding.tilOldPassword.error = "Kata sandi lama wajib diisi"
            binding.etOldPassword.requestFocus()
            return
        }
        if (new.length < 6) {
            binding.tilNewPassword.error = "Minimal 6 karakter"
            binding.etNewPassword.requestFocus()
            return
        }
        if (new == old) {
            binding.tilNewPassword.error = "Kata sandi baru tidak boleh sama dengan yang lama"
            binding.etNewPassword.requestFocus()
            return
        }
        if (confirm != new) {
            binding.tilConfirmPassword.error = "Konfirmasi tidak sama"
            binding.etConfirmPassword.requestFocus()
            return
        }

        val user = auth.currentUser
        val email = user?.email
        if (user == null || email == null) {
            toast("Sesi login tidak valid, silakan login ulang")
            return
        }

        setLoading(true)

        // 1) Login ulang dengan sandi lama
        user.reauthenticate(EmailAuthProvider.getCredential(email, old))
            .addOnSuccessListener {
                // 2) Ganti sandi
                user.updatePassword(new)
                    .addOnSuccessListener {
                        // 3) Catat waktu ganti (tidak menyimpan sandi apa pun)
                        db.collection("users").document(user.uid)
                            .update("pw_updated_at", FieldValue.serverTimestamp())

                        setLoading(false)
                        toast("Kata sandi berhasil diubah")
                        finish()
                    }
                    .addOnFailureListener {
                        setLoading(false)
                        toast("Gagal mengubah kata sandi: ${it.message}")
                    }
            }
            .addOnFailureListener { e ->
                setLoading(false)
                when (e) {
                    is FirebaseAuthInvalidCredentialsException -> {
                        binding.tilOldPassword.error = "Kata sandi lama salah"
                        binding.etOldPassword.requestFocus()
                    }
                    is FirebaseTooManyRequestsException ->
                        toast("Terlalu banyak percobaan. Coba lagi beberapa saat.")
                    is FirebaseNetworkException ->
                        toast("Tidak ada koneksi internet")
                    else -> toast("Verifikasi gagal: ${e.message}")
                }
            }
    }

    /** Matikan tombol saat proses berjalan supaya tidak terklik dua kali. */
    private fun setLoading(loading: Boolean) {
        binding.btnSave.isEnabled = !loading
        binding.btnSave.text = if (loading) "Menyimpan..." else "Simpan kata sandi"
    }

    private fun toast(msg: String) =
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}