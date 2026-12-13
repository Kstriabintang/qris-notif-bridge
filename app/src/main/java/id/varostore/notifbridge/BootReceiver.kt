package id.varostore.notifbridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File

/**
 * Setelah HP restart atau aplikasi diperbarui: nyalakan lagi layanan (jika sebelumnya
 * aktif) dan kirim antrean. Setelah pembaruan juga: beri kabar "diperbarui" dan buang
 * file APK unduhan.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Prefs(ctx)
        if (prefs.enabled && prefs.paired) {
            runCatching { KeepAliveService.start(ctx) }
            Heartbeat.schedule(ctx)
        }
        Sender.kick(ctx)
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            File(ctx.cacheDir, "update").listFiles()?.forEach { it.delete() }
            Alerts.updated(ctx)
        }
    }
}
