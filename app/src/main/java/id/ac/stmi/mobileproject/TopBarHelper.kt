package id.ac.stmi.mobileproject

import android.app.Activity
import android.graphics.Color
import android.content.Intent
import android.view.View
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.badge.BadgeDrawable
import com.google.android.material.badge.BadgeUtils
import com.google.android.material.badge.ExperimentalBadgeUtils
fun Activity.setupTopBar(
    showNotificationDot: Boolean = false,
    onSupport: () -> Unit = { tampilkanPilihanBantuan() },
    // DIUBAH: dulu toast("Notifikasi"), sekarang membuka halaman Notifikasi
    onNotification: () -> Unit = {
        startActivity(Intent(this@setupTopBar, NotificationActivity::class.java))
    },
    onLogout: () -> Unit = { confirmLogout() }
): BadgeDrawable? = pasangTopBar(
    activity = this,
    root = findViewById(android.R.id.content),
    owner = this as? LifecycleOwner,
    onSupport = onSupport,
    onNotification = onNotification,
    onLogout = onLogout
)

/** Versi untuk Fragment: top bar dicari di view fragment, listener mengikuti siklus view-nya. */
fun androidx.fragment.app.Fragment.setupTopBar(
    showNotificationDot: Boolean = false,
    tampilkanBantuan: Boolean = true,
    onSupport: () -> Unit = { requireContext().tampilkanPilihanBantuan() },
    onNotification: () -> Unit = {
        startActivity(Intent(requireContext(), NotificationActivity::class.java))
    },
    onLogout: () -> Unit = { requireActivity().confirmLogout() }
): BadgeDrawable? = pasangTopBar(
    activity = requireActivity(),
    root = requireView(),
    owner = viewLifecycleOwner,
    tampilkanBantuan = tampilkanBantuan,
    onSupport = onSupport,
    onNotification = onNotification,
    onLogout = onLogout
)

@androidx.annotation.OptIn(ExperimentalBadgeUtils::class)
private fun pasangTopBar(
    activity: Activity,
    root: View,
    owner: LifecycleOwner?,
    tampilkanBantuan: Boolean = true,
    onSupport: () -> Unit,
    onNotification: () -> Unit,
    onLogout: () -> Unit
): BadgeDrawable? {

    val toolbar = root.findViewById<MaterialToolbar>(R.id.topBar) ?: return null

    // Staf tidak butuh tombol bantuan ke CS; menunya milik pelanggan
    toolbar.menu.findItem(R.id.action_support)?.isVisible = tampilkanBantuan

    toolbar.setOnMenuItemClickListener { item ->
        when (item.itemId) {
            R.id.action_support -> { onSupport(); true }
            R.id.action_notification -> { onNotification(); true }
            R.id.action_logout -> { onLogout(); true }
            else -> false
        }
    }

    // Lencana merah pada ikon notifikasi; angkanya jumlah notifikasi yang belum dibaca
    val badge = BadgeDrawable.create(activity).apply {
        backgroundColor = Color.parseColor("#D32F2F")
        badgeTextColor = Color.WHITE
        maxCharacterCount = 3
        isVisible = false
    }
    // Posisi titik dihitung dari ukuran ikon saat dipasang. Tab yang dibuat dalam keadaan
    // tersembunyi (mis. setelah layar dibuat ulang karena ganti tema) belum punya ukuran saat itu,
    // jadi titiknya nyasar dan tidak tampil ketika tab dibuka. Karena itu dipasang ulang setiap
    // ukuran toolbar berubah.
    fun pasangTitik() {
        BadgeUtils.detachBadgeDrawable(badge, toolbar, R.id.action_notification)
        BadgeUtils.attachBadgeDrawable(badge, toolbar, R.id.action_notification)
    }
    toolbar.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
        if (r - l != or - ol || b - t != ob - ot) toolbar.post { pasangTitik() }
    }
    toolbar.post { pasangTitik() }

    // Pemantau dipasang lagi SETIAP halaman kembali tampil (setelah kembali dari Notifikasi
    // titik merah ikut diperbarui) dan dilepas saat tidak tampil.
    FirebaseAuth.getInstance().currentUser?.uid?.let { uid ->
        owner?.observeWhileStarted {
            FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .collection("notifications")
                .whereEqualTo("dibaca", false)
                .addSnapshotListener { snap, error ->
                    if (error != null) return@addSnapshotListener
                    val jumlah = snap?.size() ?: 0
                    // Angka menampilkan jumlah yang belum dibaca; ukuran titiknya berubah, jadi dipasang ulang
                    if (jumlah > 0) badge.number = jumlah else badge.clearNumber()
                    badge.isVisible = jumlah > 0
                    toolbar.post { pasangTitik() }
                }
        }
    }

    // Ubah status booking oleh petugas -> jadi notifikasi di sisi pelanggan
    BookingNotificationSync.start(activity)

    return badge
}

/**
 * Memasang listener Firestore saat halaman tampil (onStart) dan melepasnya saat halaman
 * tidak tampil (onStop). Berbeda dengan addSnapshotListener(activity, ...) yang hanya
 * dipasang sekali dan TIDAK menyala lagi ketika kembali dari halaman lain.
 */
fun LifecycleOwner.observeWhileStarted(register: () -> ListenerRegistration) {
    val owner = this
    var registration: ListenerRegistration? = null
    owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            registration?.remove()
            registration = register()
        }

        override fun onStop(owner: LifecycleOwner) {
            registration?.remove()
            registration = null
        }
    })
}

fun Activity.confirmLogout() {
    MaterialAlertDialogBuilder(this)
        .setTitle("Keluar")
        .setMessage("Yakin ingin keluar dari akun?")
        .setNegativeButton("Batal", null)
        .setPositiveButton("Keluar") { _, _ -> performLogout() }
        .show()
}

private fun Activity.performLogout() {
    PushHelper.lepaskan()
    FirebaseAuth.getInstance().signOut()
    val intent = Intent(this, LoginActivity::class.java).apply {
        // Bersihkan back stack supaya tombol Back tidak kembali ke Home
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
    startActivity(intent)
    finish()
}

fun Activity.applySystemBarInsets(root: View) {
    val topBarView = findViewById<View>(R.id.topBar)
    val appBar = topBarView?.parent as? View ?: root

    WindowCompat.getInsetsController(window, window.decorView)
        .isAppearanceLightStatusBars = !modeGelap()

    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        appBar.setPadding(0, bars.top, 0, 0)
        insets
    }
}

/**
 * Padding atas fragment = tinggi status bar, supaya top bar tidak tertutup.
 * Ikon status bar diatur oleh Activity pemilik tab.
 */
fun androidx.fragment.app.Fragment.pasangInsetAtas(root: View) {
    val topBarView = root.findViewById<View>(R.id.topBar)
    val appBar = topBarView?.parent as? View ?: root
    ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        appBar.setPadding(0, bars.top, 0, 0)
        insets
    }
    ViewCompat.requestApplyInsets(root)
}
