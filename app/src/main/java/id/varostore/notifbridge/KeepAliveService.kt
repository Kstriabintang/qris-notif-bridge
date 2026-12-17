package id.varostore.notifbridge

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Notifikasi permanen "QRIS Notif is on" supaya Android tidak mematikan listener.
 * Juga: detak ke server (lihat [Heartbeat]) dan kirim antrean SEGERA begitu
 * internet tersambung lagi, tanpa menunggu jadwal WorkManager.
 */
class KeepAliveService : Service() {

    private val exec = Executors.newSingleThreadExecutor()
    private var netCb: ConnectivityManager.NetworkCallback? = null

    /** Charger dicolok / dicabut: kabari server saat itu juga, jangan tunggu detak berikutnya. */
    private val power = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            exec.execute { Heartbeat.send(applicationContext, "power") }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this, power, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (Store.queue(this@KeepAliveService).isNotEmpty()) {
                    exec.execute { Sender.flush(applicationContext) }
                }
                Heartbeat.nudge(applicationContext, "net")   // internet kembali: kabari server
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }.onSuccess { netCb = cb }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = Prefs(this)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        // startForeground selalu lebih dulu: Android 8+ menutup paksa aplikasi yang layanannya
        // berhenti sebelum memanggilnya. Android 12+ bisa menolaknya bila sistem menghidupkan
        // ulang layanan dari latar belakang; jangan sampai aplikasi ikut mati.
        val up = runCatching { ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type) }.isSuccess
        if (!prefs.enabled || prefs.token.isEmpty()) {   // dimatikan / belum tersambung
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!up) {   // pembaca notifikasi tetap jalan; alarm detak berikutnya menghidupkan layanan lagi
            Heartbeat.schedule(this)
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        Heartbeat.schedule(this)
        exec.execute {
            Heartbeat.send(applicationContext, "start")
            if (Store.queue(this).isNotEmpty()) Sender.flush(applicationContext)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        netCb?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        runCatching { unregisterReceiver(power) }
        exec.shutdown()
        super.onDestroy()
    }

    private fun buildNotification() = NotificationCompat.Builder(this, App.CHANNEL_SERVICE)
        .setSmallIcon(R.drawable.ic_stat)
        .setContentTitle("QRIS Notif is on")
        .setContentText("Forwarding payments to ${Prefs(this).merchant.ifBlank { "VaroPay" }}")
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(openApp())
        .addAction(0, "Open", openApp())
        .addAction(0, "Turn off", PendingIntent.getBroadcast(
            this, 1, Intent(this, StopReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .build()

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        private const val NOTIF_ID = 1
        @Volatile var running = false

        fun start(ctx: Context) =
            ContextCompat.startForegroundService(ctx, Intent(ctx, KeepAliveService::class.java))

        fun stop(ctx: Context) {
            Prefs(ctx).enabled = false
            Heartbeat.cancel(ctx)
            ctx.stopService(Intent(ctx, KeepAliveService::class.java))
            running = false
        }
    }
}
