package id.varostore.notifbridge

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * Detak ke server tiap ±10 menit: tanda HP pendamping hidup, plus kondisi yang
 * sering membuat notifikasi telat (optimasi baterai, akses notifikasi, antrean).
 * Dashboard menampilkan status ini dan @varopay_bot memberi tahu owner bila HP
 * tidak ada kabar lebih dari 30 menit.
 *
 * Memakai AlarmManager.setAndAllowWhileIdle: tetap berjalan saat HP tidur (Doze),
 * tanpa izin alarm tepat waktu.
 */
object Heartbeat {
    private const val EVERY_MS = 10 * 60_000L

    /** Kirim detak. Kode HTTP (200 = diterima, 401 = HP dicabut), -1 bila gagal/tidak dikirim. */
    fun send(ctx: Context, reason: String, force: Boolean = false): Int {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        if (!prefs.paired || (!prefs.enabled && !force)) return -1
        val pm = app.getSystemService(PowerManager::class.java)
        val info = JSONObject()
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("queue", Store.queue(app).size)
            .put("battery_ok", pm.isIgnoringBatteryOptimizations(app.packageName))
            .put("listener", NotificationManagerCompat.getEnabledListenerPackages(app).contains(app.packageName))
            .put("phone_ts", System.currentTimeMillis())
            .put("reason", reason)
        val beat = Api.heartbeat(prefs.serverUrl, prefs.token, info)
        if (beat.code == 200) {
            prefs.lastBeat = System.currentTimeMillis()
            // Server memberi tahu versi terbaru: kabari sekali per versi
            if (beat.updateCode > BuildConfig.VERSION_CODE) {
                prefs.latestCode = beat.updateCode
                prefs.latestName = beat.updateName
                Alerts.updateAvailable(app, beat.updateName, beat.updateCode)
            }
        }
        if (beat.code == 401) prefs.revoked = true
        return beat.code
    }

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + EVERY_MS, pending(ctx))
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java)?.cancel(pending(ctx))
    }

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx.applicationContext, 7, Intent(ctx.applicationContext, HeartbeatReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Alarm detak: kirim detak, kirim antrean yang tertinggal, jadwalkan detak berikutnya. */
class HeartbeatReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        if (!Prefs(app).enabled) return
        Heartbeat.schedule(app)                       // jadwal berikutnya dulu, apa pun hasilnya
        if (!KeepAliveService.running) runCatching { KeepAliveService.start(app) }
        val done = goAsync()
        thread(name = "detak") {
            try {
                Heartbeat.send(app, "alarm")
                if (Store.queue(app).isNotEmpty()) Sender.flush(app, quick = false)
            } finally {
                done.finish()
            }
        }
    }
}
