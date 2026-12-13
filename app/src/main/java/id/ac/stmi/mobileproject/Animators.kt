package id.ac.stmi.mobileproject

import android.animation.ValueAnimator
import android.content.Context
import android.os.Build
import android.provider.Settings

/** false kalau animasi di HP dimatikan. areAnimatorsEnabled() baru ada di Android 8. */
fun Context.animatorsEnabled(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        ValueAnimator.areAnimatorsEnabled()
    } else {
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }
