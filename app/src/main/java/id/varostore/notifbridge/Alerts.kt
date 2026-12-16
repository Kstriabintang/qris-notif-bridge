package id.varostore.notifbridge

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Notifikasi milik aplikasi ini sendiri:
 * - "Payments received": tiap uang masuk yang dikenali server (bisa dimatikan di Setelan).
 *   Kanalnya diminta tetap berbunyi saat mode Jangan Ganggu.
 * - "Pembaruan": versi baru tersedia / aplikasi selesai diperbarui.
 *
 * Catatan: penangkapan notifikasi DANA/GoPay/dll TIDAK terpengaruh mode Jangan Ganggu.
 * Android tetap menyerahkan semua notifikasi ke NotificationListener; Jangan Ganggu
 * hanya membisukan bunyi/tampilannya di layar.
 */
object Alerts {
    const val CH_PAY = "pay_v1"
    const val CH_UPDATE = "update"
    private const val ID_UPDATE = 20
    private const val ID_UPDATED = 21
    private const val ID_HIDDEN = 22

    fun money(amount: Long): String = "Rp" + String.format(Locale.US, "%,d", amount)

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    /**
     * Kanal "Payments received" dibuat saat pertama dibutuhkan (setelah akses notifikasi
     * diberikan), supaya permintaan "tetap berbunyi saat Jangan Ganggu" diterima Android.
     */
    fun ensurePayChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = nm(ctx) ?: return
        if (nm.getNotificationChannel(CH_PAY) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CH_PAY, "Payments received", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "An alert for every incoming QRIS payment"
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                enableVibration(true)
                setShowBadge(true)
            }
        )
    }

    fun ensureUpdateChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = nm(ctx) ?: return
        if (nm.getNotificationChannel(CH_UPDATE) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CH_UPDATE, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New versions of QRIS Notif"
                setShowBadge(false)
            }
        )
    }

    /** True bila kanal pembayaran boleh berbunyi saat Jangan Ganggu. */
    fun payBypassesDnd(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 26 && nm(ctx)?.getNotificationChannel(CH_PAY)?.canBypassDnd() == true

    /** True bila mode Jangan Ganggu sedang aktif (sebagian atau penuh). */
    fun dndOn(ctx: Context): Boolean =
        (nm(ctx)?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL) >
            NotificationManager.INTERRUPTION_FILTER_ALL

    private fun canPost(ctx: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun open(ctx: Context, tab: String, code: Int): PendingIntent = PendingIntent.getActivity(
        ctx, code,
        Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_TAB, tab)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** "Rp 25.000 masuk · DANA · lunas QFE4A860EC" */
    fun payment(ctx: Context, amount: Long, app: String, matched: Boolean, ref: String) {
        val app0 = ctx.applicationContext
        if (!Prefs(app0).payAlert || !canPost(app0)) return
        ensurePayChannel(app0)
        val text = if (matched) "$app · paid · $ref".trimEnd(' ', '·') else "$app · no matching invoice"
        val n = NotificationCompat.Builder(app0, CH_PAY)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(ContextCompat.getColor(app0, R.color.accent))
            .setContentTitle("${money(amount)} received")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)   // bunyi + getar di Android 7 (tanpa kanal)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setContentIntent(open(app0, MainActivity.TAB_TX, 31))
            .build()
        runCatching {
            NotificationManagerCompat.from(app0).notify((System.currentTimeMillis() % 100_000).toInt() + 1_000, n)
        }
    }

    /** Sekali per versi: "Pembaruan v1.2.9 tersedia". */
    fun updateAvailable(ctx: Context, name: String, code: Int) {
        val app0 = ctx.applicationContext
        val prefs = Prefs(app0)
        if (prefs.updateNotified >= code || !canPost(app0)) return
        prefs.updateNotified = code
        ensureUpdateChannel(app0)
        val n = NotificationCompat.Builder(app0, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(ContextCompat.getColor(app0, R.color.accent))
            .setContentTitle("Update v$name available")
            .setContentText("Tap to update QRIS Notif")
            .setAutoCancel(true)
            .setContentIntent(open(app0, MainActivity.TAB_UPDATE, 32))
            .build()
        runCatching { NotificationManagerCompat.from(app0).notify(ID_UPDATE, n) }
    }

    /** Setelah aplikasi diperbarui (MY_PACKAGE_REPLACED). */
    fun updated(ctx: Context) {
        val app0 = ctx.applicationContext
        runCatching { NotificationManagerCompat.from(app0).cancel(ID_UPDATE) }
        if (!canPost(app0)) return
        ensureUpdateChannel(app0)
        val n = NotificationCompat.Builder(app0, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(ContextCompat.getColor(app0, R.color.accent))
            .setContentTitle("QRIS Notif updated to v${BuildConfig.VERSION_NAME}")
            .setContentText("Still running. Tap to open.")
            .setAutoCancel(true)
            .setTimeoutAfter(6 * 60 * 60_000L)
            .setContentIntent(open(app0, MainActivity.TAB_HOME, 33))
            .build()
        runCatching { NotificationManagerCompat.from(app0).notify(ID_UPDATED, n) }
    }

    /** Android 15+ menyembunyikan isi notifikasi pembayaran: nominalnya tidak bisa dibaca. */
    fun contentHidden(ctx: Context, app: String) {
        val app0 = ctx.applicationContext
        if (!canPost(app0)) return
        ensurePayChannel(app0)
        val page = Intent("android.settings.NOTIFICATION_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val n = NotificationCompat.Builder(app0, CH_PAY)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Android hid a $app notification")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "Check $app yourself for this payment. To stop this, tap here and turn off Enhanced notifications."))
            .setContentText("Tap and turn off Enhanced notifications")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(app0, 35, page,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        runCatching { NotificationManagerCompat.from(app0).notify(ID_HIDDEN, n) }
    }

    /** Pemasangan butuh konfirmasi tapi aplikasi sedang tidak dibuka: ketuk untuk memasang. */
    fun confirmInstall(ctx: Context, confirm: Intent) {
        val app0 = ctx.applicationContext
        if (!canPost(app0)) return
        ensureUpdateChannel(app0)
        val pi = PendingIntent.getActivity(app0, 34, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(app0, CH_UPDATE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Update ready to install")
            .setContentText("Tap to finish installing")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(app0).notify(ID_UPDATE, n) }
    }
}
