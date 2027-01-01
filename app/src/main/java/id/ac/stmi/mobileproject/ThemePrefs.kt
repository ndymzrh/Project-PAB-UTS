package id.ac.stmi.mobileproject

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Pilihan tema aplikasi (ikuti sistem / terang / gelap), disimpan di SharedPreferences
 * supaya tetap berlaku setelah aplikasi ditutup.
 */
object ThemePrefs {
    private const val PREFS = "app_prefs"
    private const val KEY_TEMA = "tema"

    const val SISTEM = "sistem"
    const val TERANG = "terang"
    const val GELAP = "gelap"

    private val pilihan = listOf(SISTEM, TERANG, GELAP)
    private val label = listOf("Ikuti sistem", "Terang", "Gelap")

    fun ambil(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TEMA, SISTEM)
            ?.takeIf { it in pilihan } ?: SISTEM

    fun labelSaatIni(context: Context): String = label[pilihan.indexOf(ambil(context))]

    fun terapkan(context: Context) {
        AppCompatDelegate.setDefaultNightMode(
            when (ambil(context)) {
                TERANG -> AppCompatDelegate.MODE_NIGHT_NO
                GELAP -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    /** Tangkapan layar sebelum tema berganti, dipudarkan di atas layar baru supaya perpindahannya halus. */
    private var tangkapan: Bitmap? = null

    private fun ambilTangkapan(activity: Activity) {
        val dekor = activity.window.decorView
        if (dekor.width == 0 || dekor.height == 0) return
        tangkapan = runCatching {
            Bitmap.createBitmap(dekor.width, dekor.height, Bitmap.Config.ARGB_8888).also {
                dekor.draw(Canvas(it))
            }
        }.getOrNull()
    }

    /** Dipanggil dari AnnovaApp setiap activity tampil; hanya bekerja sekali setelah tema diganti. */
    fun pudarkanTangkapan(activity: Activity) {
        val bmp = tangkapan ?: return
        tangkapan = null
        val dekor = activity.window.decorView as? ViewGroup ?: return
        val lapisan = ImageView(activity).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_XY
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
        }
        dekor.addView(lapisan, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        lapisan.animate().alpha(0f).setDuration(380L).withEndAction {
            dekor.removeView(lapisan)
            bmp.recycle()
        }.start()
    }

    private fun simpan(context: Context, tema: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TEMA, tema).apply()
    }

    /** Dialog pilihan tema. [setelahDipilih] dipanggil sebelum tema diterapkan (untuk memperbarui teks menu). */
    fun tampilkanPilihan(activity: Activity, setelahDipilih: () -> Unit = {}) {
        val awal = pilihan.indexOf(ambil(activity))
        MaterialAlertDialogBuilder(activity)
            .setTitle("Tampilan aplikasi")
            .setSingleChoiceItems(label.toTypedArray(), awal) { dialog, indeks ->
                dialog.dismiss()
                if (indeks == awal) return@setSingleChoiceItems
                simpan(activity, pilihan[indeks])
                setelahDipilih()
                ambilTangkapan(activity)
                terapkan(activity)
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}

class AnnovaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemePrefs.terapkan(this)
        NetworkMonitor.mulai(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                ikonStatusBarTerang(activity)
                ThemePrefs.pudarkanTangkapan(activity)
                simpanInsetBawah(activity)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) { pasangUmpanBalikSentuh(activity) }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}

/** True bila tampilan yang sedang dipakai adalah mode gelap (termasuk saat dipaksa dari aplikasi). */
fun Context.modeGelap(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

/**
 * Halaman dengan header biru tua (bg_header) butuh ikon status bar putih. Tanpa ini ikon
 * jam dan baterai ikut gelap di mode terang dan tenggelam di atas header.
 * Halaman utama bertab mengatur sendiri karena headernya berganti per tab.
 */
private fun ikonStatusBarTerang(activity: Activity) {
    if (activity is MainCustomerActivity || activity is MainPetugasActivity ||
        activity is WelcomeActivity || activity is SplashActivity
    ) return
    if (activity.findViewById<android.view.View>(R.id.header) == null) return
    androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        .isAppearanceLightStatusBars = false
}

private fun simpanInsetBawah(activity: Activity) {
    val bawah = androidx.core.view.ViewCompat.getRootWindowInsets(activity.window.decorView)
        ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())?.bottom ?: return
    val prefs = activity.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
    if (prefs.getInt("inset_bawah", -1) != bawah) prefs.edit().putInt("inset_bawah", bawah).apply()
}
