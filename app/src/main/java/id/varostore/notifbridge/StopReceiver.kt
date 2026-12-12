package id.varostore.notifbridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Tombol "Matikan" di notifikasi permanen. */
class StopReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        KeepAliveService.stop(ctx)
    }
}
