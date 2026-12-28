package id.ac.stmi.mobileproject

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * Halaman Booking atau Servis yang dibuka dari "Lihat semua". Memakai fragment yang sama dengan
 * tab, tetapi tanpa bilah bawah, sehingga tombol kembali langsung menuju daftar menu.
 */
class HalamanMenuPetugasActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_TAB = "tab"

        fun intent(ctx: Context, tab: Int): Intent =
            Intent(ctx, HalamanMenuPetugasActivity::class.java).putExtra(EXTRA_TAB, tab)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_halaman_menu_petugas)

        val tab = intent.getIntExtra(EXTRA_TAB, R.id.nav_booking)

        // Header kedua halaman berwarna biru tua, jadi ikon status bar dibuat terang
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false

        // Tanpa bilah bawah, isi berhenti di atas bilah navigasi sistem
        val wadah = findViewById<android.view.View>(R.id.fragmentContainer)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.akar)) { _, insets ->
            wadah.updatePadding(bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            insets
        }

        if (savedInstanceState == null) {
            val fragment = if (tab == R.id.nav_servis) KelolaServisFragment() else BookingPetugasFragment()
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, fragment)
                .commit()
        }
    }
}
