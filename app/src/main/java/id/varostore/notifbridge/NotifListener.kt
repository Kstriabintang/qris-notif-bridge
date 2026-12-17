package id.varostore.notifbridge

import android.app.Notification
import android.content.ComponentName
import android.content.res.Resources
import android.os.Build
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
        catchUp()
    }

    /**
     * Pembayaran yang masuk selagi aplikasi dimatikan sistem (umum di Xiaomi, OPPO, vivo, Infinix,
     * Huawei, dll): notifikasinya masih ada di HP, jadi dibaca saat tersambung lagi. Hanya yang
     * lebih baru dari notifikasi terakhir yang sudah dibaca; server menolak kiriman yang sama.
     */
    private fun catchUp() {
        val prefs = Prefs(this)
        if (!prefs.enabled) return
        val now = System.currentTimeMillis()
        val since = prefs.lastPosted
        if (since <= 0L || since > now) {      // baru diperbarui / jam HP pernah salah: mulai dari sekarang
            prefs.lastPosted = now
            return
        }
        val from = maxOf(since, now - CATCH_UP_MS)
        runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.packageName in prefs.packages && it.postTime > from }
            .sortedBy { it.postTime }
            .forEach { forward(prefs, it) }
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
        forward(prefs, sbn)
    }

    /** Baca isi notifikasi pembayaran lalu masukkan ke antrean kirim. */
    private fun forward(prefs: Prefs, sbn: StatusBarNotification) {
        val pkg = sbn.packageName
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

        if (isHidden(text)) Alerts.contentHidden(this, Prefs.appLabel(pkg))
        val verdict = MerchantRule.check(prefs.rules, pkg, title, text)
        if (verdict == MerchantRule.Verdict.SKIP) return          // promo, chat, transfer pribadi
        if (isDuplicate(sbn.key + "|" + text)) return

        val posted = sbn.postTime
        worker.execute {
            // Antrean disimpan DULU, baru ditandai sudah dibaca: bila proses dimatikan di antaranya,
            // notifikasi dibaca ulang (salinannya dibuang), bukan hilang.
            val p = Store.enqueue(this, title, text, pkg, posted)
            prefs.markRead(posted)
            if (p == null) return@execute
            if (verdict == MerchantRule.Verdict.MERCHANT) Store.upsertLog(this, LogEntry(p.id, p.ts, pkg, text.take(120), Store.QUEUED, "sending…"))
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

    /**
     * Android 15+ mengganti isi notifikasi yang mirip kode OTP (mis. "Rp500" tanpa titik) dengan
     * kalimat baku. Nominal asli DANA / ShopeePay ("Rp10.001") tidak terkena.
     */
    private fun isHidden(text: String): Boolean {
        if (Build.VERSION.SDK_INT < 35) return false
        val sys = Resources.getSystem()
        val id = sys.getIdentifier("redacted_notification_message", "string", "android")
        return id != 0 && runCatching { text.contains(sys.getString(id)) }.getOrDefault(false)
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
        private const val CATCH_UP_MS = 24 * 60 * 60_000L
        @Volatile var connected = false
    }
}
