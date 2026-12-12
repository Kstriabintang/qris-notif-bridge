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
 * Mengirim isi antrean ke server. Notifikasi tidak pernah dibuang tanpa dicoba:
 * kalau gagal (offline / server down / token salah) tetap di antrean dan
 * dicoba lagi oleh WorkManager dengan jeda 1m -> 5m -> 15m -> 1j.
 */
object Sender {
    private const val WORK = "flush"
    private val DELAYS_MIN = longArrayOf(1, 5, 15, 60)
    private val running = ReentrantLock()

    /** Kirim semua antrean. Mengembalikan sisa antrean, atau -1 bila sedang dikirim proses lain. */
    fun flush(ctx: Context, fromWorker: Boolean = false): Int {
        val app = ctx.applicationContext
        if (!running.tryLock()) {
            schedule(app, fromWorker = false)   // proses lain sedang jalan; pastikan ada cadangan
            return -1
        }
        try {
            val prefs = Prefs(app)
            while (true) {
                val p = Store.queue(app).firstOrNull() ?: break
                val r = Api.send(prefs.serverUrl, prefs.token, p.title, p.text, p.pkg)
                when {
                    r.ok -> {
                        Store.remove(app, p.id)
                        Store.setStatus(app, p.id, Store.SENT, r.message)
                    }
                    !r.retry -> {
                        Store.remove(app, p.id)
                        Store.setStatus(app, p.id, Store.FAILED, r.message)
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
