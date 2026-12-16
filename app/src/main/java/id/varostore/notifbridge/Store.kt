package id.varostore.notifbridge

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Satu notifikasi yang harus dikirim ke server. */
data class Pending(
    val id: String,
    val title: String,
    val text: String,
    val pkg: String,
    val ts: Long,
    val attempts: Int = 0,
    val posted: Long = ts,   // waktu notifikasi muncul di HP (StatusBarNotification.postTime)
)

/** Satu baris di layar Log. */
data class LogEntry(
    val id: String,
    val ts: Long,
    val pkg: String,
    val snippet: String,
    val status: String,   // SENT | QUEUED | FAILED
    val reason: String = "",
)

/**
 * Antrean offline + log lokal, disimpan sebagai JSON di SharedPreferences.
 * Semua akses lewat lock tunggal supaya listener dan worker tidak bertabrakan.
 */
object Store {
    const val SENT = "SENT"
    const val QUEUED = "QUEUED"
    const val FAILED = "FAILED"
    private const val LOG_MAX = 50

    private val lock = Any()
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)

    // ── antrean ──────────────────────────────────────────────────────────
    /** null bila notifikasi yang sama (aplikasi, isi, dan waktu muncul) sudah ada di antrean. */
    fun enqueue(ctx: Context, title: String, text: String, pkg: String, posted: Long): Pending? = synchronized(lock) {
        val now = System.currentTimeMillis()
        val p = Pending(UUID.randomUUID().toString(), title, text, pkg, now,
            posted = if (posted in 1..now) posted else now)
        val q = readQueue(ctx)
        if (q.any { it.pkg == pkg && it.posted == p.posted && it.text == text }) return@synchronized null
        writeQueue(ctx, q + p)
        p
    }

    fun queue(ctx: Context): List<Pending> = synchronized(lock) { readQueue(ctx) }

    fun remove(ctx: Context, id: String) = synchronized(lock) {
        writeQueue(ctx, readQueue(ctx).filterNot { it.id == id })
    }

    fun bumpAttempt(ctx: Context, id: String) = synchronized(lock) {
        writeQueue(ctx, readQueue(ctx).map { if (it.id == id) it.copy(attempts = it.attempts + 1) else it })
    }

    private fun readQueue(ctx: Context): List<Pending> {
        val arr = JSONArray(sp(ctx).getString("queue", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val ts = o.optLong("ts")
            Pending(o.getString("id"), o.optString("title"), o.optString("text"), o.optString("pkg"),
                ts, o.optInt("attempts"), o.optLong("posted", ts))
        }
    }

    private fun writeQueue(ctx: Context, list: List<Pending>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("title", it.title).put("text", it.text)
                .put("pkg", it.pkg).put("ts", it.ts).put("attempts", it.attempts)
                .put("posted", it.posted))
        }
        sp(ctx).edit().putString("queue", arr.toString()).commit()
    }

    // ── log ──────────────────────────────────────────────────────────────
    fun log(ctx: Context): List<LogEntry> = synchronized(lock) { readLog(ctx) }

    fun upsertLog(ctx: Context, e: LogEntry) = synchronized(lock) {
        val list = readLog(ctx).filterNot { it.id == e.id }
        writeLog(ctx, (listOf(e) + list).take(LOG_MAX))
    }

    fun setStatus(ctx: Context, id: String, status: String, reason: String = "") = synchronized(lock) {
        val list = readLog(ctx).map { if (it.id == id) it.copy(status = status, reason = reason) else it }
        writeLog(ctx, list)
    }

    fun clearLog(ctx: Context) = synchronized(lock) { writeLog(ctx, emptyList()) }

    private fun readLog(ctx: Context): List<LogEntry> {
        val arr = JSONArray(sp(ctx).getString("log", "[]"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            LogEntry(o.getString("id"), o.optLong("ts"), o.optString("pkg"), o.optString("snippet"),
                o.optString("status"), o.optString("reason"))
        }
    }

    private fun writeLog(ctx: Context, list: List<LogEntry>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("ts", it.ts).put("pkg", it.pkg)
                .put("snippet", it.snippet).put("status", it.status).put("reason", it.reason))
        }
        sp(ctx).edit().putString("log", arr.toString()).commit()
    }
}
