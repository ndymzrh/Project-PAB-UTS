package id.ac.stmi.mobileproject

import android.util.Patterns
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import id.ac.stmi.mobileproject.databinding.DialogFormStaffBinding

/**
 * Form tambah (lama null) atau ubah staf. Dipakai daftar staf dan halaman detail,
 * jadi form ubah terbuka langsung di halaman yang sedang tampil.
 */
fun AppCompatActivity.tampilkanFormStaf(
    lama: StaffMember?,
    bengkel: List<Bengkel>,
    pemilikAktifLain: Int,
    onTambah: (FormStaf, AlertDialog) -> Unit = { _, _ -> },
    onPelangganDiubah: () -> Unit = {}
) {
    val auth = FirebaseAuth.getInstance()
    var sibuk = false
    run {
        if (bengkel.isEmpty()) {
            Toast.makeText(this, "Data bengkel belum tersedia", Toast.LENGTH_SHORT).show()
            return
        }
        val form = DialogFormStaffBinding.inflate(layoutInflater)
        val sayaSendiri = lama?.uid == auth.currentUser?.uid
        val namaPeran = listOf("Petugas", "Pemilik")
        var dipilih = bengkel.firstOrNull { it.id == lama?.workshopId }
            ?: bengkel.firstOrNull { it.nama == lama?.cabangTersimpan } // data lama: cabang masih berupa nama

        form.etNama.setText(lama?.nama.orEmpty())
        form.etEmail.setText(lama?.email.orEmpty())
        form.etHp.setText(lama?.noHp.orEmpty())
        form.etNip.setText(lama?.nip.orEmpty())
        form.swAktif.isChecked = lama?.aktif ?: true
        form.actPeran.setAdapter(ArrayAdapter(this, R.layout.item_dropdown, namaPeran))
        form.actPeran.setText(if (lama?.pemilik == true) "Pemilik" else "Petugas", false)
        form.actBengkel.setAdapter(ArrayAdapter(this, R.layout.item_dropdown, bengkel.map { it.nama }))
        form.actBengkel.setText(dipilih?.nama.orEmpty(), false)
        form.actBengkel.setOnItemClickListener { _, _, posisi, _ ->
            dipilih = bengkel.getOrNull(posisi)
            form.layoutBengkel.error = null
        }
        if (lama != null) {
            // Identitas tidak diubah dari sini; hanya peran, bengkel, NIP, dan status
            form.etNama.isEnabled = false
            form.etEmail.isEnabled = false
            form.etHp.isEnabled = false
        }
        if (sayaSendiri) {
            form.actPeran.isEnabled = false
            form.swAktif.isEnabled = false
            form.tvCatatan.text = "Peran dan status akun Anda sendiri tidak bisa diubah."
        } else if (lama == null) {
            form.tvCatatan.text = "Staf menerima email untuk membuat kata sandinya sendiri."
        }

        val baru = MaterialAlertDialogBuilder(this)
            .setTitle(if (lama == null) "Tambah staf" else "Ubah staf")
            .setView(form.root)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan", null)
            .show()

        baru.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (sibuk) return@setOnClickListener
            val nama = form.etNama.text?.toString()?.trim().orEmpty()
            val email = form.etEmail.text?.toString()?.trim()?.lowercase().orEmpty()
            val role = if (form.actPeran.text.toString() == "Pemilik") StaffRepository.ROLE_PEMILIK
            else StaffRepository.ROLE_PETUGAS
            val wajibBengkel = role == StaffRepository.ROLE_PETUGAS

            form.layoutNama.error = if (nama.isEmpty()) "Nama wajib diisi" else null
            form.layoutEmail.error = when {
                email.isEmpty() -> "Email wajib diisi"
                !Patterns.EMAIL_ADDRESS.matcher(email).matches() -> "Format email tidak valid"
                else -> null
            }
            form.layoutBengkel.error = if (wajibBengkel && dipilih == null) "Pilih bengkel untuk petugas" else null
            if (form.layoutNama.error != null || form.layoutEmail.error != null || form.layoutBengkel.error != null) {
                return@setOnClickListener
            }

            val isian = FormStaf(
                nama = nama,
                email = email,
                noHp = form.etHp.text?.toString()?.trim().orEmpty(),
                role = role,
                workshopId = if (wajibBengkel || dipilih != null) dipilih?.id.orEmpty() else "",
                workshopNama = dipilih?.nama.orEmpty(),
                nip = form.etNip.text?.toString()?.trim().orEmpty(),
                aktif = form.swAktif.isChecked
            )

            if (lama == null) {
                onTambah(isian, baru)
            } else {
                // Jangan sampai bengkel kehilangan pemilik terakhirnya
                val turun = lama.pemilik && (isian.role != StaffRepository.ROLE_PEMILIK || !isian.aktif)
                if (turun && pemilikAktifLain == 0) {
                    Toast.makeText(this, "Harus ada minimal satu pemilik aktif", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                sibuk = true
                StaffRepository.simpan(
                    lama.uid, isian,
                    onSuccess = { sibuk = false; Toast.makeText(this, "Data staf disimpan", Toast.LENGTH_SHORT).show() },
                    onError = { sibuk = false; Toast.makeText(this, "Gagal menyimpan: $it", Toast.LENGTH_SHORT).show() }
                )
                baru.dismiss()
            }
        }

        form.btnJadikanPelanggan.isVisible = lama != null && !sayaSendiri
        form.btnJadikanPelanggan.setOnClickListener {
            if (lama == null) return@setOnClickListener
            if (lama.pemilik && pemilikAktifLain == 0) {
                Toast.makeText(this, "Harus ada minimal satu pemilik aktif", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            baru.dismiss()
            MaterialAlertDialogBuilder(this)
                .setTitle("Jadikan pelanggan?")
                .setMessage("${lama.nama} tidak lagi bisa masuk sebagai staf dan akan menjadi pelanggan biasa.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Ya") { _, _ ->
                    StaffRepository.jadikanPelanggan(
                        lama.uid,
                        onSuccess = {
                            Toast.makeText(this, "${lama.nama} kini pelanggan biasa", Toast.LENGTH_SHORT).show()
                            onPelangganDiubah()
                        },
                        onError = { Toast.makeText(this, "Gagal menyimpan: $it", Toast.LENGTH_SHORT).show() }
                    )
                }
                .show()
        }
    }
}
