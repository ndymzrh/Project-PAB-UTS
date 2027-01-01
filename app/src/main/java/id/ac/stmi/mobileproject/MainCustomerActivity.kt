package id.ac.stmi.mobileproject

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Window
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import android.view.View
import android.view.animation.OvershootInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.google.firebase.auth.FirebaseAuth
import id.ac.stmi.mobileproject.databinding.ActivityMainCustomerBinding

/**
 * Wadah empat tab pelanggan (Beranda, Promo, Bengkel, Akun).
 *
 * Bilah bawah ada di Activity ini dan tidak pernah dibuat ulang; yang berganti hanya Fragment
 * di atasnya. Dulu tiap tab adalah Activity sendiri, sehingga bilah bawah ikut digambar ulang
 * setiap pindah tab dan terlihat bergetar.
 */
class MainCustomerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TAB = "tab"
        private const val KEY_TAB = "tab_aktif"

        private val TAG = mapOf(
            R.id.nav_home to "tab_home",
            R.id.nav_promo to "tab_promo",
            R.id.nav_bengkel to "tab_bengkel",
            R.id.nav_account to "tab_akun"
        )

        fun intent(ctx: Context, tab: Int = R.id.nav_home): Intent =
            Intent(ctx, MainCustomerActivity::class.java).putExtra(EXTRA_TAB, tab)
    }

    private lateinit var binding: ActivityMainCustomerBinding
    private var tabAktif = R.id.nav_home

    override fun onCreate(savedInstanceState: Bundle?) {
        // Diperlukan agar chip member di tab Akun bisa "membesar" menjadi halaman Member
        window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        window.sharedElementsUseOverlay = false
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMainCustomerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Semua tab berlatar terang di mode terang: ikon status bar mengikuti tema
        WindowCompat.getInsetsController(window, window.decorView)
            .isAppearanceLightStatusBars = !modeGelap()

        if (FirebaseAuth.getInstance().currentUser == null) {
            startActivity(
                Intent(this, LoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }

        PushHelper.mintaIzin(this)

        // Bilah melayang: jarak bawah = inset navigasi sistem + jarak kapsul dari tepi
        val jarakBawah = (10 * resources.displayMetrics.density).toInt()
        val insetTersimpan = getSharedPreferences("app_prefs", MODE_PRIVATE).getInt("inset_bawah", 0)
        binding.navContainer.updatePadding(bottom = jarakBawah + insetTersimpan)
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { _, insets ->
            val bawah = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            binding.navContainer.updatePadding(bottom = jarakBawah + bawah)
            insets
        }
        // Inset bawah sudah dipakai sebagai jarak kapsul; cegah Material menambah padding lagi di dalam kapsul
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNav) { v, insets ->
            v.updatePadding(bottom = 0)
            insets
        }
        binding.bottomNav.updatePadding(bottom = 0)
        // Penanda tab terpilih diganti gelembung sendiri
        binding.bottomNav.isItemActiveIndicatorEnabled = false
        aturRuangBawahNav(binding.navContainer)
        ViewCompat.requestApplyInsets(binding.main)

        binding.fabBooking.setOnClickListener {
            startActivity(Intent(this, LayananActivity::class.java))
        }

        val awal = savedInstanceState?.getInt(KEY_TAB)
            ?: intent.getIntExtra(EXTRA_TAB, R.id.nav_home)
        tabAktif = if (awal in TAG) awal else R.id.nav_home

        if (savedInstanceState == null) {
            tampilkanTab(tabAktif)
            binding.bottomNav.menu.findItem(tabAktif)?.isChecked = true
        } else {
            // Fragment dipulihkan sistem (mis. setelah ganti tema); cukup tandai tab-nya
            binding.bottomNav.menu.findItem(tabAktif)?.isChecked = true
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            // Item tengah hanya penahan tempat tombol Booking
            if (item.itemId !in TAG) return@setOnItemSelectedListener false
            tampilkanTab(item.itemId)
            geserGelembung(item.itemId, animasi = true)
            true
        }
        binding.bottomNav.setOnItemReselectedListener { }

        // Gelembung diletakkan setelah bilah selesai diukur, dan dirapikan lagi bila ukurannya berubah
        binding.bottomNav.post { geserGelembung(tabAktif, animasi = false) }
        binding.bottomNav.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) geserGelembung(tabAktif, animasi = false)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (tabAktif != R.id.nav_home) {
                    binding.bottomNav.selectedItemId = R.id.nav_home
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent.getIntExtra(EXTRA_TAB, -1)
        if (tab in TAG) binding.bottomNav.selectedItemId = tab
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, tabAktif)
    }

    /**
     * Gelembung biru berisi ikon tab terpilih. Meluncur ke tab baru dengan pantulan kecil dan
     * sedikit gepeng saat bergerak, lalu ikon asli di bilah disembunyikan agar tidak dobel.
     */
    private fun geserGelembung(id: Int, animasi: Boolean) {
        val gelembung = binding.bubbleNav
        val item = binding.bottomNav.findViewById<View>(id)
        if (item == null || item.width == 0 || gelembung.width == 0) return

        val lokasiItem = IntArray(2).also { item.getLocationInWindow(it) }
        val lokasiWadah = IntArray(2).also { binding.navContainer.getLocationInWindow(it) }
        // Anak FrameLayout diletakkan setelah padding kiri wadah, jadi padding itu dikurangkan
        val tujuanX = (lokasiItem[0] - lokasiWadah[0] - binding.navContainer.paddingLeft) +
            item.width / 2f - gelembung.width / 2f

        // Ikon di dalam gelembung = ikon menu tab ini
        val ikon = binding.bottomNav.menu.findItem(id)?.icon?.constantState?.newDrawable()?.mutate()
        binding.bubbleIcon.setImageDrawable(ikon)

        // Ikon asli: sembunyikan di tab terpilih, tampilkan di tab lain
        TAG.keys.forEach { tabId ->
            val v = binding.bottomNav.findViewById<View>(tabId)
                ?.findViewById<View>(com.google.android.material.R.id.navigation_bar_item_icon_view)
                ?: return@forEach
            val tujuanAlpha = if (tabId == id) 0f else 1f
            if (animasi) v.animate().alpha(tujuanAlpha).setDuration(180).start() else v.alpha = tujuanAlpha
        }

        gelembung.animate().cancel()
        if (!animasi || gelembung.alpha == 0f) {
            gelembung.translationX = tujuanX
            gelembung.alpha = 1f
            return
        }
        // Gepeng saat meluncur, kembali bulat saat tiba
        gelembung.animate()
            .translationX(tujuanX)
            .scaleX(1.18f).scaleY(0.86f)
            .setDuration(170)
            .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator())
            .withEndAction {
                gelembung.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(380)
                    .setInterpolator(OvershootInterpolator(3.2f))
                    .start()
            }
            .start()
    }

    /** Dipakai fragment, mis. tombol kembali pada peta. */
    fun pilihTab(id: Int) {
        binding.bottomNav.selectedItemId = id
    }

    /** Tampilkan Fragment tab [id], sembunyikan yang lain. Fragment dibuat saat pertama dibuka. */
    private fun tampilkanTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction().setReorderingAllowed(true)
        TAG.forEach { (tabId, tag) ->
            if (tabId != id) fm.findFragmentByTag(tag)?.let { tx.hide(it) }
        }
        val ada = fm.findFragmentByTag(TAG.getValue(id))
        if (ada == null) tx.add(R.id.fragmentContainer, buat(id), TAG.getValue(id)) else tx.show(ada)
        tx.commit()
        tabAktif = id
    }

    private fun buat(id: Int): Fragment = when (id) {
        R.id.nav_promo -> PromoFragment()
        R.id.nav_bengkel -> BengkelFragment()
        R.id.nav_account -> AccountFragment()
        else -> HomeFragment()
    }
}
