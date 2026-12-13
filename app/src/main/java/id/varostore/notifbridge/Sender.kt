package id.varostore.notifbridge

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * Mengirim isi antrean ke server. Notifikasi tidak pernah dibuang tanpa dicoba.
 *
 * Gangguan sesaat (pindah Wi-Fi <-> data, sinyal lemah) diulang CEPAT di tempat:
 * 2 dtk -> 5 dtk -> 10 dtk -> 20 dtk. Baru setelah itu diserahkan ke WorkManager
 * (1m -> 5m -> 15m -> 1j, menunggu internet) dan ke detak/sambungan-kembali dari
 * KeepAliveService, yang langsung mengirim begitu internet tersedia lagi.
 */
object Sender {
    private const val WORK = "flush"
    private val DELAYS_MIN = longArrayOf(1, 5, 15, 60)
    private val QUICK_MS = longArrayOf(2_000, 5_000, 10_000, 20_000)
    private val running = ReentrantLock()

    /** Kirim semua antrean. Mengembalikan sisa antrean, atau -1 bila sedang dikirim proses lain. */
    fun flush(ctx: Context, fromWorker: Boolean = false, quick: Boolean = true): Int {
        val app = ctx.applicationContext
        if (!running.tryLock()) {
            // Putaran yang sedang jalan membaca ulang antrean tiap langkah, jadi item baru
            // ikut terkirim. Cadangan WorkManager tetap dipasang untuk berjaga-jaga.
            schedule(app, fromWorker = false)
            return -1
        }
        try {
            val prefs = Prefs(app)
            // Belum tersambung / dicabut: antrean disimpan, terkirim setelah disambung ulang.
            if (!prefs.paired) return Store.queue(app).size
            val token = prefs.token
            var q = 0
            while (true) {
                val p = Store.queue(app).firstOrNull() ?: break
                val r = Api.send(prefs.serverUrl, token, p)
                when {
                    r.unauthorized -> {
                        prefs.revoked = true
                        Store.setStatus(app, p.id, Store.QUEUED, r.message)
                        return Store.queue(app).size
                    }
                    r.ok -> {
                        Store.remove(app, p.id)
                        Store.setStatus(app, p.id, Store.SENT, r.message)
                        if (r.processed && r.amount > 0) {
                            Alerts.payment(app, r.amount, Prefs.appLabel(p.pkg), r.matched, r.ref)
                        }
                        q = 0
                    }
                    !r.retry -> {
                        Store.remove(app, p.id)
                        Store.setStatus(app, p.id, Store.FAILED, r.message)
                    }
                    quick && q < QUICK_MS.size -> {
                        Store.bumpAttempt(app, p.id)
                        val wait = QUICK_MS[q++]
                        Store.setStatus(app, p.id, Store.QUEUED, "${r.message} · coba lagi ${wait / 1000} dtk")
                        Thread.sleep(wait)
                    }
                    else -> {
                        Store.bumpAttempt(app, p.id)
                        Store.setStatus(app, p.id, Store.QUEUED, r.message)
                        break   // server/jaringan bermasalah: sisanya ikut menunggu
                    }
                }
            }
            val left = Store.queue(app).size
            if (left == 0) {
                prefs.retryLevel = 0
                if (!fromWorker) WorkManager.getInstance(app).cancelUniqueWork(WORK)
            } else {
                schedule(app, fromWorker)
            }
            return left
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            schedule(app, fromWorker)
            return -1
        } finally {
            running.unlock()
        }
    }

    /** Jadwalkan percobaan ulang dengan backoff 1m -> 5m -> 15m -> 1j (butuh internet). */
    fun schedule(ctx: Context, fromWorker: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!fromWorker) {
            val pending = runCatching { wm.getWorkInfosForUniqueWork(WORK).get() }.getOrNull().orEmpty()
            if (pending.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }) return
        }
        val prefs = Prefs(ctx)
        val level = prefs.retryLevel
        val delay = DELAYS_MIN[level.coerceIn(0, DELAYS_MIN.size - 1)]
        prefs.retryLevel = level + 1
        val req = OneTimeWorkRequestBuilder<FlushWorker>()
            .setInitialDelay(delay, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // Dari worker: sambung setelah worker yang sedang jalan selesai
        val policy = if (fromWorker) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
        wm.enqueueUniqueWork(WORK, policy, req)
    }

    /** Coba kirim sekarang juga (dipakai saat app dibuka / HP baru menyala). */
    fun kick(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<FlushWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("flush-now", ExistingWorkPolicy.KEEP, req)
    }
}
