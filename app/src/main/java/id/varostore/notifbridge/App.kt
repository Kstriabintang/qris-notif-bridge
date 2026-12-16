package id.varostore.notifbridge

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {       // Android 7 belum mengenal kanal notifikasi
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_SERVICE, "Service status", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Ongoing notification while QRIS Notif is on"
                    setShowBadge(false)
                }
            )
        }
        Alerts.ensureUpdateChannel(this)
        // Kanal "Pembayaran masuk" dibuat setelah akses notifikasi diberikan (lihat Alerts)
        if (androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)) {
            Alerts.ensurePayChannel(this)
        }
    }

    companion object {
        const val CHANNEL_SERVICE = "service"
    }
}
