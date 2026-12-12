package id.varostore.notifbridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Setelah HP restart: nyalakan lagi layanan (jika sebelumnya aktif) dan kirim antrean. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Prefs(ctx).enabled) {
            runCatching { KeepAliveService.start(ctx) }
        }
        Sender.kick(ctx)
    }
}
