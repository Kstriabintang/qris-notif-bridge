package id.varostore.notifbridge

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Dipanggil WorkManager untuk mengirim ulang antrean. */
class FlushWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        Sender.flush(applicationContext, fromWorker = true)
        return Result.success()
    }
}
