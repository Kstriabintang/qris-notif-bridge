package id.varostore.notifbridge

import android.app.Notification
import android.content.ComponentName
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.Executors

/** Menangkap notifikasi aplikasi pembayaran lalu meneruskannya ke server. */
class NotifListener : NotificationListenerService() {

    private val worker = Executors.newSingleThreadExecutor()   // simpan ke antrean (cepat)
    private val sender = Executors.newSingleThreadExecutor()   // kirim (bisa menunggu jaringan)
    private val seen = HashMap<Int, Long>()   // hash(key+text) -> waktu terakhir
    private val noted = HashMap<String, Long>()   // paket -> terakhir dicatat sebagai "baru memberi notifikasi"

    override fun onListenerConnected() {
        connected = true
        // Sistem menyambung ulang pembaca notifikasi setelah proses dimatikan (mis. pengatur
        // daya vivo): hidupkan lagi layanan + jadwal detak tanpa harus membuka aplikasi.
        Heartbeat.nudge(this, "listener")
    }

    override fun onListenerDisconnected() {
        connected = false
        // Diputus sistem: minta disambung lagi agar pembayaran tidak terlewat
        if (Prefs(this).enabled) {
            runCatching { NotificationListenerService.requestRebind(ComponentName(this, NotifListener::class.java)) }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val prefs = Prefs(this)
        val pkg = sbn.packageName ?: return
        // Notifikasi aplikasi APA PUN = bukti HP hidup: kirim detak bila sudah > 5 menit
        if (pkg != packageName) Heartbeat.nudge(this, "notif")
        if (pkg != packageName && !sbn.isOngoing) noteRecent(prefs, pkg)
        if (!prefs.enabled) return
        if (pkg == packageName || pkg !in prefs.packages) return
        val n = sbn.notification ?: return
        if (sbn.isOngoing || n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val ex = n.extras ?: Bundle.EMPTY
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        // DANA sering menaruh pesan di BIG_TEXT dengan TEXT kosong -> gabungkan semua
        val text = listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT)
            .mapNotNull { ex.getCharSequence(it)?.toString()?.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
        if (text.isEmpty()) return

        if (isDuplicate(sbn.key + "|" + text)) return

        val posted = sbn.postTime
        worker.execute {
            val p = Store.enqueue(this, title, text, pkg, posted)
            Store.upsertLog(this, LogEntry(p.id, p.ts, pkg, text.take(120), Store.QUEUED, "mengirim…"))
            // Pengiriman di thread sendiri: saat jaringan lambat, notifikasi berikutnya
            // tetap langsung masuk antrean dan ikut terkirim oleh putaran yang sedang jalan.
            sender.execute { Sender.flush(this) }
        }
    }

    /** Catat aplikasi yang memberi notifikasi (paling sering sekali per menit per aplikasi),
     *  untuk daftar "baru memberi notifikasi" di Setelan. */
    private fun noteRecent(prefs: Prefs, pkg: String) {
        if (pkg == "android" || pkg.startsWith("com.android.")) return
        val now = System.currentTimeMillis()
        synchronized(noted) {
            if (now - (noted[pkg] ?: 0L) < 60_000L) return
            noted[pkg] = now
        }
        prefs.noteRecentApp(pkg)
    }

    /** Abaikan notifikasi yang sama (key + teks) dalam 60 detik. */
    @Synchronized
    private fun isDuplicate(id: String): Boolean {
        val now = System.currentTimeMillis()
        seen.entries.removeAll { now - it.value > DEDUP_MS }
        val h = id.hashCode()
        if (seen.containsKey(h)) return true
        seen[h] = now
        return false
    }

    override fun onDestroy() {
        worker.shutdown()
        sender.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val DEDUP_MS = 60_000L
        @Volatile var connected = false
    }
}
