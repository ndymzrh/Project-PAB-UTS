package id.ac.stmi.mobileproject

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.security.SecureRandom

/**
 * Jangkauan data akun staf yang sedang login: pemilik melihat semua bengkel,
 * petugas hanya bengkel yang ditetapkan pemilik.
 */
data class StaffScope(
    val uid: String,
    val role: String,
    val workshopId: String,
    val aktif: Boolean
) {
    val pemilik get() = role == "pemilik"

    /** null = semua bengkel. Petugas tanpa bengkel mendapat "" sehingga tidak melihat apa pun. */
    val filterBengkel: String? get() = if (pemilik) null else workshopId
}

data class StaffMember(
    val uid: String,
    val nama: String,
    val email: String,
    val noHp: String,
    val role: String,
    val aktif: Boolean,
    val workshopId: String,
    val nip: String,
    val cabangTersimpan: String
) {
    val pemilik get() = role == "pemilik"
}

/** Isian form tambah / ubah staf. */
data class FormStaf(
    val nama: String,
    val email: String,
    val noHp: String,
    val role: String,
    val workshopId: String,
    val workshopNama: String,
    val nip: String,
    val aktif: Boolean = true
)

object StaffRepository {

    const val ROLE_PETUGAS = "petugas"
    const val ROLE_PEMILIK = "pemilik"
    private const val APP_KEDUA = "staf"

    private val db get() = FirebaseFirestore.getInstance()

    /** Peran, bengkel, dan status aktif akun yang sedang login. null bila profilnya tidak terbaca. */
    fun muatScope(onResult: (StaffScope?) -> Unit) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            onResult(null)
            return
        }
        db.collection("users").document(uid).get()
            .addOnSuccessListener { d ->
                if (!d.exists()) {
                    onResult(null)
                    return@addOnSuccessListener
                }
                onResult(
                    StaffScope(
                        uid = uid,
                        role = d.getString("role")?.trim()?.lowercase().orEmpty(),
                        workshopId = d.getString("workshopId").orEmpty(),
                        aktif = d.getBoolean("aktif") != false
                    )
                )
            }
            .addOnFailureListener { onResult(null) }
    }

    /** Daftar semua staf (pemilik dan petugas), digabung dari users dan petugas. */
    fun listen(
        onResult: (List<StaffMember>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        var users: List<DocumentSnapshot>? = null
        var profil: Map<String, DocumentSnapshot>? = null

        fun gabung() {
            val u = users ?: return
            val p = profil ?: return
            onResult(
                u.map { d ->
                    val extra = p[d.id]
                    StaffMember(
                        uid = d.id,
                        nama = (d.getString("nama") ?: extra?.getString("nama")).orEmpty(),
                        email = d.getString("email").orEmpty(),
                        noHp = (extra?.getString("telepon") ?: d.getString("no_hp")).orEmpty(),
                        role = d.getString("role")?.trim()?.lowercase().orEmpty(),
                        aktif = d.getBoolean("aktif") != false,
                        workshopId = d.getString("workshopId").orEmpty(),
                        nip = extra?.getString("nip").orEmpty(),
                        cabangTersimpan = extra?.getString("cabang").orEmpty()
                    )
                }.sortedWith(compareByDescending<StaffMember> { it.pemilik }.thenBy { it.nama.lowercase() })
            )
        }

        val regUsers = db.collection("users")
            .whereIn("role", listOf(ROLE_PETUGAS, ROLE_PEMILIK))
            .addSnapshotListener { snap, e ->
                if (e != null) { if (FirebaseAuth.getInstance().currentUser != null) onError(e); return@addSnapshotListener }
                users = snap?.documents.orEmpty()
                gabung()
            }
        val regProfil = db.collection("petugas")
            .addSnapshotListener { snap, e ->
                if (e != null) { if (FirebaseAuth.getInstance().currentUser != null) onError(e); return@addSnapshotListener }
                profil = snap?.documents.orEmpty().associateBy { it.id }
                gabung()
            }
        return ListenerRegistration {
            regUsers.remove()
            regProfil.remove()
        }
    }

    /**
     * Membuat akun login baru untuk staf tanpa mengeluarkan pemilik: akun dibuat lewat koneksi
     * Firebase kedua yang langsung ditutup. Kata sandi acak tidak pernah ditampilkan; staf
     * menetapkan kata sandinya sendiri lewat email atur ulang.
     */
    fun tambah(
        context: Context,
        f: FormStaf,
        onSuccess: (emailTerkirim: Boolean) -> Unit,
        onSudahAda: () -> Unit,
        onError: (String) -> Unit
    ) {
        val authKedua = FirebaseAuth.getInstance(appKedua(context))
        authKedua.createUserWithEmailAndPassword(f.email, passwordAcak())
            .addOnSuccessListener { hasil ->
                val uid = hasil.user?.uid
                authKedua.signOut()
                if (uid == null) {
                    onError("Akun gagal dibuat, coba lagi")
                    return@addOnSuccessListener
                }
                val batch = db.batch()
                batch.set(
                    db.collection("users").document(uid),
                    hashMapOf(
                        "nama" to f.nama,
                        "email" to f.email,
                        "no_hp" to f.noHp,
                        "role" to f.role,
                        "points" to 0,
                        "aktif" to true,
                        "workshopId" to f.workshopId
                    )
                )
                batch.set(db.collection("petugas").document(uid), profilPetugas(f))
                batch.commit()
                    .addOnSuccessListener {
                        FirebaseAuth.getInstance().sendPasswordResetEmail(f.email)
                            .addOnCompleteListener { onSuccess(it.isSuccessful) }
                    }
                    .addOnFailureListener { onError("Akun dibuat, tetapi profil gagal disimpan: ${it.message}") }
            }
            .addOnFailureListener { e ->
                if (e is FirebaseAuthUserCollisionException) onSudahAda()
                else onError(e.message ?: "Gagal membuat akun")
            }
    }

    /** Cari akun berdasarkan email, untuk mengangkat akun pelanggan yang sudah ada menjadi staf. */
    fun cariAkun(email: String, onResult: (DocumentSnapshot?) -> Unit) {
        db.collection("users").whereEqualTo("email", email).limit(1).get()
            .addOnSuccessListener { onResult(it.documents.firstOrNull()) }
            .addOnFailureListener { onResult(null) }
    }

    /** Mengangkat atau mengubah staf: peran, bengkel, NIP, dan status aktif. */
    fun simpan(
        uid: String,
        f: FormStaf,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val batch = db.batch()
        batch.update(
            db.collection("users").document(uid),
            mapOf("role" to f.role, "aktif" to f.aktif, "workshopId" to f.workshopId)
        )
        batch.set(db.collection("petugas").document(uid), profilPetugas(f), com.google.firebase.firestore.SetOptions.merge())
        batch.commit()
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onError(it.message ?: "Gagal menyimpan") }
    }

    /** Mengembalikan staf menjadi pelanggan biasa. */
    fun jadikanPelanggan(uid: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        db.collection("users").document(uid)
            .update(mapOf("role" to "pengguna", "aktif" to true, "workshopId" to FieldValue.delete()))
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onError(it.message ?: "Gagal menyimpan") }
    }

    private fun profilPetugas(f: FormStaf) = hashMapOf(
        "nama" to f.nama,
        "email" to f.email,
        "telepon" to f.noHp,
        "nip" to f.nip,
        "cabang" to f.workshopNama,
        "aktif" to f.aktif
    )

    private fun appKedua(context: Context): FirebaseApp =
        runCatching { FirebaseApp.getInstance(APP_KEDUA) }.getOrElse {
            FirebaseApp.initializeApp(context.applicationContext, FirebaseApp.getInstance().options, APP_KEDUA)
        }

    private fun passwordAcak(): String {
        val huruf = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        val acak = SecureRandom()
        return (1..24).map { huruf[acak.nextInt(huruf.length)] }.joinToString("") + "#9a"
    }
}
