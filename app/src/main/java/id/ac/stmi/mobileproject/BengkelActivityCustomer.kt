package id.ac.stmi.mobileproject

import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentContainerView

/**
 * Mode pilih bengkel (dipakai halaman booking lewat StartActivityForResult).
 * Hasil: RESULT_ID & RESULT_NAMA. Tab "Bengkel" untuk menjelajah ada di [MainCustomerActivity],
 * keduanya memakai [BengkelFragment].
 */
class BengkelActivityCustomer : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE_PILIH = "mode_pilih"
        const val RESULT_ID = "bengkel_id"
        const val RESULT_NAMA = "bengkel_nama"
        const val KOLEKSI_BENGKEL = "bengkel"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = !modeGelap()

        val wadah = FragmentContainerView(this).apply { id = View.generateViewId() }
        setContentView(wadah, FrameLayout.LayoutParams(-1, -1))
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(wadah.id, BengkelFragment.baru(intent.getBooleanExtra(EXTRA_MODE_PILIH, false)))
                .commit()
        }
    }
}
