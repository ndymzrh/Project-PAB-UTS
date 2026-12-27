package id.ac.stmi.mobileproject

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/**
 * Saat aplikasi di latar belakang, notifikasi ditampilkan otomatis oleh sistem.
 * Saat aplikasi sedang dibuka, FCM menyerahkannya ke sini untuk ditampilkan sendiri.
 */
class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) = PushHelper.simpanToken(token)

    override fun onMessageReceived(message: RemoteMessage) {
        val isi = message.notification ?: return
        val izin = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
        if (android.os.Build.VERSION.SDK_INT >= 33 && izin != PackageManager.PERMISSION_GRANTED) return

        PushHelper.siapkanChannel(this)
        val halaman = when (message.data["tujuan"]) {
            "booking_staf" -> MainPetugasActivity::class.java
            "promo" -> MainCustomerActivity::class.java
            else -> NotificationActivity::class.java
        }
        val buka = PendingIntent.getActivity(
            this, halaman.name.hashCode(),
            Intent(this, halaman).apply {
                if (halaman == MainCustomerActivity::class.java) putExtra(MainCustomerActivity.EXTRA_TAB, R.id.nav_promo)
                if (halaman == MainPetugasActivity::class.java) putExtra(MainPetugasActivity.EXTRA_TAB, R.id.nav_booking)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notifikasi = NotificationCompat.Builder(this, PushHelper.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_push)
            .setContentTitle(isi.title)
            .setContentText(isi.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(isi.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(buka)
            .setAutoCancel(true)
            .build()
        // Tag sama dengan server: status terbaru menggantikan status lama booking yang sama
        NotificationManagerCompat.from(this)
            .notify(message.data["bookingId"] ?: isi.title, 0, notifikasi)
    }
}
