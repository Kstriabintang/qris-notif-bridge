package id.varostore.notifbridge

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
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
 *  1. Alarm JAM (setAlarmClock) bila diizinkan; selain itu alarm biasa. Lihat [schedule]: alarm
 *     jam juga mencegah HP tidur dalam, yang menahan notifikasi DANA sampai layar dibuka.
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
            .put("doze", pm.isDeviceIdleMode)                // sedang tidur dalam: notifikasi DANA tertahan
            .put("phone_ts", System.currentTimeMillis())
            .put("reason", reason)
            .put("skip", prefs.lastSkip)                     // notifikasi uang masuk terakhir yang dibuang (tanpa isi)
        battery(app)?.let { (plugged, level) -> info.put("charging", plugged).put("battery", level) }
        val beat = Api.heartbeat(prefs.serverUrl, prefs.token, info)
        if (beat.code == 200) {
            prefs.lastBeat = System.currentTimeMillis()
            if (beat.rules.isNotEmpty() && beat.rules != prefs.rules) {
                // Pertama kali: buang promo yang telanjur tercatat oleh versi lama
                if (prefs.rules.isEmpty()) Store.clearLog(app)
                prefs.rules = beat.rules
            }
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

    /** Tercolok ke listrik atau tidak, dan isi baterai (persen). */
    private fun battery(app: Context): Pair<Boolean, Int>? {
        val i = runCatching { app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull() ?: return null
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) to (i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale)
    }

    /**
     * Detak berikutnya, dipasang sebagai ALARM JAM seperti alarm bangun tidur.
     *
     * HP yang tidak dicas, diam, dan layarnya mati masuk tidur dalam (Doze). Aplikasi ini tetap
     * jalan karena dikecualikan, tetapi DANA tidak: notifikasi uang masuknya baru muncul saat kunci
     * layar dibuka, bisa lebih dari satu jam setelah pembeli membayar. Android tidak memulai tidur
     * dalam selama ada alarm jam dalam waktu dekat (30 menit, 60 menit di Android lama), jadi alarm
     * tiap 10 menit membuat HP tetap siaga. Tandanya: ikon jam alarm di bilah status. Tidak berbunyi.
     */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(app)
        val at = System.currentTimeMillis() + EVERY_MS
        val plain = { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + EVERY_MS, pi) }
        try {
            if (canExact(app)) am.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(app)), pi) else plain()
        } catch (e: SecurityException) {   // izin alarm tepat dicabut di tengah jalan
            plain()
        }
        Prefs(app).nextBeat = at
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

    /** Yang terbuka bila ikon alarm di HP diketuk. */
    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 8, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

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
