package id.varostore.notifbridge

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Detak ke server tiap ±10 menit: tanda HP pendamping hidup, plus kondisi yang
 * sering membuat notifikasi telat (optimasi baterai, akses notifikasi, antrean).
 * Dashboard menampilkan status ini dan @varopay_bot memberi tahu owner bila HP
 * tidak ada kabar lebih dari 30 menit.
 *
 * Tiga jalur supaya detak tidak hilang saat HP tidur (Doze + pengatur daya vivo/Funtouch,
 * yang menunda alarm biasa berjam-jam walau notifikasi tetap lewat):
 *  1. Alarm TEPAT waktu (setExactAndAllowWhileIdle) bila diizinkan; selain itu alarm biasa.
 *  2. [nudge]: setiap kejadian yang pasti membangunkan aplikasi (notifikasi APA PUN masuk,
 *     internet tersambung, pembaca notifikasi disambung ulang) mengirim detak bila sudah
 *     lama, memasang lagi alarm yang hilang, dan menghidupkan lagi layanan yang dimatikan.
 *  3. Membuka aplikasi menghidupkan layanan otomatis (tanpa perlu menekan tombol).
 */
object Heartbeat {
    private const val EVERY_MS = 10 * 60_000L
    private const val NUDGE_AFTER_MS = 5 * 60_000L    // detak tambahan bila detak terakhir > 5 mnt
    private const val RETRY_MS = 2 * 60_000L          // jeda minimal antar percobaan tambahan
    private const val REVIVE_MS = 60_000L             // jeda minimal menghidupkan layanan lagi

    private val busy = AtomicBoolean(false)
    @Volatile private var lastTry = 0L
    @Volatile private var lastRevive = 0L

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
            .put("bound", NotifListener.connected)        // pembaca notifikasi sedang tersambung
            .put("fgs", KeepAliveService.running)          // layanan latar hidup
            .put("exact", canExact(app))                   // alarm tepat waktu diizinkan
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

    fun canExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return ctx.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
    }

    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val at = SystemClock.elapsedRealtime() + EVERY_MS
        val pi = pending(app)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        } catch (e: SecurityException) {   // izin alarm tepat dicabut di tengah jalan
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        }
        Prefs(app).nextBeat = System.currentTimeMillis() + EVERY_MS
    }

    fun cancel(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java)?.cancel(pending(ctx))
        Prefs(ctx.applicationContext).nextBeat = 0L
    }

    /**
     * Dipanggil dari kejadian yang membangunkan aplikasi (lihat keterangan objek). Jalur cepat
     * hanya membaca angka di Prefs (token terenkripsi tidak dibuka); kerja sebenarnya di thread
     * sendiri, detak tambahan paling sering sekali per 2 menit.
     */
    fun nudge(ctx: Context, reason: String) {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        if (!prefs.enabled) return
        val now = System.currentTimeMillis()
        val revive = !KeepAliveService.running && now - lastRevive > REVIVE_MS   // layanan dimatikan sistem
        val resched = now > prefs.nextBeat + RETRY_MS                             // alarm terlewat / terhapus
        val beat = now - prefs.lastBeat >= NUDGE_AFTER_MS && now - lastTry >= RETRY_MS
        if (!revive && !resched && !beat) return
        if (!busy.compareAndSet(false, true)) return
        if (revive) lastRevive = now
        if (beat) lastTry = now
        thread(name = "detak-$reason") {
            try {
                if (prefs.paired) {
                    if (revive) runCatching { KeepAliveService.start(app) }
                    if (resched) schedule(app)
                    if (beat) send(app, reason)
                }
            } finally {
                busy.set(false)
            }
        }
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
