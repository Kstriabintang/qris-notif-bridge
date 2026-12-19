package id.varostore.notifbridge

import android.app.Notification
import android.content.ComponentName
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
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
        val title = (ex.getCharSequence(Notification.EXTRA_TITLE) ?: ex.getCharSequence(Notification.EXTRA_TITLE_BIG))
            ?.toString()?.let { clean(it) }?.trim().orEmpty()
        val text = readText(n, ex)
        if (text.isEmpty()) {
            noteSkip(prefs, pkg, n, ex, "", "kosong")
            return
        }

        if (isHidden(text)) Alerts.contentHidden(this, Prefs.appLabel(pkg))
        val verdict = MerchantRule.check(prefs.rules, pkg, title, text)
        if (verdict == MerchantRule.Verdict.SKIP) {                // promo, chat, transfer pribadi
            if (RP.containsMatchIn("$title $text")) noteSkip(prefs, pkg, n, ex, text, "tidak cocok")
            return
        }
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

    /**
     * Semua teks yang bisa dibaca dari notifikasi. DANA 2.156 (Des 2026) tidak lagi diteruskan
     * walau tampil normal ("Rp1.146 diterima di Varo Store, Konter."): teksnya tidak berada di
     * TEXT/BIG_TEXT/SUB_TEXT. Maka dibaca juga baris InboxStyle, pesan MessagingStyle, info/ringkasan,
     * ticker, dan terakhir teks yang benar-benar tampil di tampilan custom (RemoteViews).
     * Baris dipisah "\n" supaya pola "nama merchant lalu akhir kalimat" tetap cocok.
     */
    private fun readText(n: Notification, ex: Bundle): String {
        val parts = LinkedHashSet<String>()
        fun add(cs: CharSequence?) {
            val s = cs?.toString()?.let { clean(it) }?.trim()
            if (!s.isNullOrEmpty()) parts += s
        }
        for (k in TEXT_KEYS) add(ex.getCharSequence(k))
        ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it) }
        @Suppress("DEPRECATION")
        val messages = runCatching { ex.getParcelableArray(Notification.EXTRA_MESSAGES) }.getOrNull()
        messages?.forEach { m -> (m as? Bundle)?.let { b -> add(b.getCharSequence("text")) } }
        add(n.tickerText)
        if (parts.none { RP.containsMatchIn(it) }) remoteTexts(n).forEach { add(it) }
        return parts.joinToString("\n")
    }

    /** Teks yang tampil di tampilan custom notifikasi (dibuat di thread utama, tempat callback ini jalan). */
    @Suppress("DEPRECATION")
    private fun remoteTexts(n: Notification): List<String> {
        val out = ArrayList<String>()
        for (rv in listOfNotNull(n.bigContentView, n.contentView, n.headsUpContentView)) {
            runCatching { collect(rv.apply(applicationContext, FrameLayout(applicationContext)), out) }
        }
        return out
    }

    private fun collect(v: View, out: MutableList<String>) {
        if (v is TextView) v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
        if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i), out)
    }

    /** Spasi khusus (no-break, narrow, zero-width) jadi spasi biasa: pola Java \s hanya kenal ASCII. */
    private fun clean(s: String): String = s.replace(SPACES, " ").replace(ZERO_WIDTH, "")

    /**
     * Notifikasi aplikasi yang dipantau dibuang padahal tampak seperti uang masuk: catat ALASANNYA saja
     * (nama kolom terisi, panjang teks, ada tampilan custom atau tidak) untuk dibawa detak ke server.
     * Isi teks TIDAK disimpan atau dikirim.
     */
    @Suppress("DEPRECATION")
    private fun noteSkip(prefs: Prefs, pkg: String, n: Notification, ex: Bundle, text: String, why: String) {
        runCatching {
            val keys = ex.keySet().filter { k ->
                when (val v = runCatching { ex.get(k) }.getOrNull()) {
                    is CharSequence -> v.isNotBlank()
                    is Array<*> -> v.isNotEmpty()
                    else -> false
                }
            }.sorted()
            prefs.lastSkip = JSONObject()
                .put("at", System.currentTimeMillis()).put("pkg", pkg).put("why", why)
                .put("keys", JSONArray(keys)).put("len", text.length)
                .put("custom", n.contentView != null || n.bigContentView != null)
                .put("rp", RP.containsMatchIn(text)).put("terima", text.contains("diterima", ignoreCase = true))
                .toString()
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
        private val TEXT_KEYS = listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_SUB_TEXT, Notification.EXTRA_INFO_TEXT, Notification.EXTRA_SUMMARY_TEXT)
        private val SPACES = Regex("[\\u00a0\\u2000-\\u200a\\u202f\\u205f\\u3000]")
        private val ZERO_WIDTH = Regex("[\\u200b-\\u200d\\u2060\\ufeff]")
        private val RP = Regex("(?i)rp\\W{0,3}\\d")
        @Volatile var connected = false
    }
}
