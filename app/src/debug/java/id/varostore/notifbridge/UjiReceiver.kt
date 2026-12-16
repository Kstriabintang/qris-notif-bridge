package id.varostore.notifbridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Uji emulator (APK debug saja): pura-pura tersambung, dan laporkan keadaan aplikasi. */
class UjiReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.getStringExtra("mode") == "https") {     // alasan persis bila HTTPS gagal di versi ini
            val done = goAsync()
            thread {
                done.resultData = intent.getStringExtra("url")!!.split(",").joinToString(" | ") { u ->
                    runCatching {
                        OkHttpClient.Builder().callTimeout(7, TimeUnit.SECONDS).followRedirects(false).build()
                            .newCall(Request.Builder().url(u).build()).execute().use { "HTTP " + it.code + " " + it.handshake?.tlsVersion }
                    }.getOrElse { "GAGAL " + it.javaClass.simpleName + " " + it.message }
                }
                done.finish()
            }
            return
        }
        val prefs = Prefs(ctx)
        if (intent.getStringExtra("mode") == "siap") {
            prefs.token = "uji"
            prefs.packages = setOf("id.varostore.uji")
            prefs.lastPosted = System.currentTimeMillis()
            prefs.enabled = true
        }
        resultData = JSONObject()
            .put("token", prefs.token == "uji")
            .put("fgs", KeepAliveService.running)
            .put("bound", NotifListener.connected)
            .put("exact", Heartbeat.canExact(ctx))
            .put("queue", Store.queue(ctx).size)
            .put("isi", Store.queue(ctx).joinToString(" ## ") { it.title + ": " + it.text })
            .toString()
    }
}
