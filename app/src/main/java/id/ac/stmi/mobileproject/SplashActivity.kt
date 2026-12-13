package id.ac.stmi.mobileproject

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.marginBottom
import androidx.core.view.updateLayoutParams
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import id.ac.stmi.mobileproject.databinding.ActivitySplashBinding

class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding
    private var logoAnimator: AnimatorSet? = null

    // Pindah activity hanya jika dua-duanya sudah siap
    private var animationDone = false
    private var routeTarget: Class<*>? = null
    private val openTarget = Runnable { routeTarget?.let { go(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Latar splash selalu terang, jadi ikon system bar harus gelap (juga di dark mode)
        val lightBars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = lightBars, navigationBarStyle = lightBars)
        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupFooter()

        binding.logoContainer.doOnLayout {
            // savedInstanceState != null: activity dibuat ulang, animasi tidak diulang
            if (savedInstanceState == null && animatorsEnabled()) {
                playLogoAnimation()
            } else {
                showFullLogo()
            }
        }

        checkRoute()
    }

    private fun setupFooter() {
        val versionName = packageManager.getPackageInfo(packageName, 0).versionName
        binding.splashFooter.text = getString(R.string.splash_footer, versionName)

        // Edge-to-edge: jarak 32dp dihitung dari atas navigation bar
        val baseMargin = binding.splashFooter.marginBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.splashFooter) { view, insets ->
            val navBar = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = baseMargin + navBar }
            insets
        }
    }

    override fun onDestroy() {
        logoAnimator?.removeAllListeners()
        logoAnimator?.cancel()
        binding.root.removeCallbacks(openTarget)
        super.onDestroy()
    }

    private fun animatorsEnabled(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ValueAnimator.areAnimatorsEnabled()
        } else {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        }

    private fun playLogoAnimation() = with(binding) {
        splashGearTop.setPivot(0.5f, 0.376f)
        splashGearBottom.setPivot(0.5f, 0.554f)

        val shield = listOf(
            splashShield.animate(View.ALPHA, 0f, 1f, 0, 400),
            splashShield.animate(View.SCALE_X, 0.85f, 1f, 0, 400),
            splashShield.animate(View.SCALE_Y, 0.85f, 1f, 0, 400)
        ).onEach { it.interpolator = DecelerateInterpolator() }

        val gears = listOf(
            splashGearTop.animate(View.ALPHA, 0f, 1f, 250, 600),
            splashGearTop.animate(View.ROTATION, -60f, 0f, 250, 600),
            splashGearBottom.animate(View.ALPHA, 0f, 1f, 250, 600),
            splashGearBottom.animate(View.ROTATION, 60f, 0f, 250, 600)
        )

        val carSlide = splashCar.animate(View.TRANSLATION_X, -splashRoot.width.toFloat(), 0f, 500, 600)
        carSlide.interpolator = OvershootInterpolator(1.2f)
        val carFade = splashCar.animate(View.ALPHA, 0f, 1f, 500, 150)

        val textOffset = 12 * resources.displayMetrics.density
        val text = listOf(
            splashText.animate(View.ALPHA, 0f, 1f, 1000, 400),
            splashText.animate(View.TRANSLATION_Y, textOffset, 0f, 1000, 400)
        )

        val footerFade = splashFooter.animate(View.ALPHA, 0f, 1f, 1100, 300)

        logoAnimator = AnimatorSet().apply {
            playTogether(shield + gears + carSlide + carFade + text + footerFade)
            doOnEnd { onAnimationFinished() }
            start()
        }
    }

    private fun View.setPivot(xFraction: Float, yFraction: Float) {
        pivotX = width * xFraction
        pivotY = height * yFraction
    }

    private fun View.animate(
        property: android.util.Property<View, Float>,
        from: Float,
        to: Float,
        delay: Long,
        length: Long
    ): Animator = ObjectAnimator.ofFloat(this, property, from, to).apply {
        startDelay = delay
        duration = length
    }

    private fun showFullLogo() {
        with(binding) {
            listOf(splashShield, splashGearTop, splashGearBottom, splashCar, splashText, splashFooter)
                .forEach { it.alpha = 1f }
        }
        onAnimationFinished()
    }

    private fun onAnimationFinished() {
        animationDone = true
        openWhenReady()
    }

    private fun onRouteResolved(target: Class<*>) {
        routeTarget = target
        openWhenReady()
    }

    private fun openWhenReady() {
        if (!animationDone || routeTarget == null || isFinishing || isDestroyed) return
        binding.root.removeCallbacks(openTarget)
        binding.root.postDelayed(openTarget, HOLD_MS)
    }

    private fun checkRoute() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user != null) {
            routeByRole(user.uid)
        } else {
            val seen = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                .getBoolean("welcome_seen", false)
            onRouteResolved(if (seen) LoginActivity::class.java else WelcomeActivity::class.java)
        }
    }

    private fun routeByRole(uid: String) {
        FirebaseFirestore.getInstance().collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                val target = when (doc.getString("role")?.trim()?.lowercase()) {
                    "pengguna" -> HomeActivityCustomer::class.java
                    "petugas", "pemilik" -> HomeActivityPetugas::class.java
                    else -> {
                        // Data akun tidak ada / role tidak dikenal
                        FirebaseAuth.getInstance().signOut()
                        LoginActivity::class.java
                    }
                }
                onRouteResolved(target)
            }
            .addOnFailureListener {
                // Mungkin hanya koneksi: LoginActivity akan mencoba lagi
                // karena user masih login (ia tidak signOut saat gagal koneksi)
                onRouteResolved(LoginActivity::class.java)
            }
    }

    private fun go(target: Class<*>) {
        val fadeIn = android.R.anim.fade_in
        val fadeOut = android.R.anim.fade_out
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, fadeIn, fadeOut)
            startActivity(Intent(this, target))
        } else {
            startActivity(Intent(this, target))
            @Suppress("DEPRECATION")
            overridePendingTransition(fadeIn, fadeOut)
        }
        finish()
    }

    private companion object {
        const val HOLD_MS = 300L
    }
}
