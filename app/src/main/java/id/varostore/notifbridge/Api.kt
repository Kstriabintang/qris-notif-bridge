package id.varostore.notifbridge

import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Hasil satu kali kirim. retry=true artinya simpan di antrean dan coba lagi. */
data class SendResult(
    val ok: Boolean,
    val retry: Boolean,
    val message: String,
    val unauthorized: Boolean = false,
    val processed: Boolean = false,   // server mengenali ini sebagai pembayaran
    val amount: Long = 0,
    val matched: Boolean = false,     // cocok dengan tagihan
    val ref: String = "",
)

/** Jawaban detak: kode HTTP (-1 = tidak ada jaringan) + versi aplikasi terbaru di server. */
data class Beat(val code: Int, val updateCode: Int = 0, val updateName: String = "", val rules: String = "")

/** Data menu Transaksi. code: HTTP, -1 = tidak ada jaringan. */
data class FeedResult(val code: Int, val json: JSONObject? = null)

/** Rilis APK terbaru (dari server, bersumber GitHub Releases). */
data class UpdateInfo(
    val code: Int,
    val name: String,
    val url: String,
    val sha256: String,
    val size: Long,
)

/** Hasil tukar kode sambung. */
data class PairResult(
    val ok: Boolean,
    val token: String = "",
    val device: String = "",
    val merchant: String = "",
    val error: String = "",
)

/**
 * Klien HTTP sesuai kontrak server. Field lama (title, text, package, header
 * X-Notif-Token) TIDAK boleh diubah; field tambahan boleh (server lama mengabaikannya).
 */
object Api {
    private val JSON = "application/json".toMediaType()

    // Koneksi hanya disimpan 30 dtk: di HP, sambungan yang lama menganggur sering sudah
    // diputus operator/router tanpa kabar, dan memakainya lagi bisa menggantung sampai
    // timeout. Lebih cepat membuka sambungan baru untuk tiap notifikasi.
    // Redirect TIDAK diikuti: header token tidak boleh terbawa ke alamat lain.
    private val http = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
        .retryOnConnectionFailure(true)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    // Detak: singkat, supaya selesai di dalam jatah waktu alarm.
    private val quick = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()

    private fun post(url: String, token: String?, body: JSONObject): Request =
        Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .apply { if (!token.isNullOrEmpty()) header("X-Notif-Token", token) }
            .post(body.toString().toRequestBody(JSON))
            .build()

    /** POST {server}/notif dengan header X-Notif-Token. */
    fun send(server: String, token: String, p: Pending): SendResult {
        val body = JSONObject()
            .put("title", p.title).put("text", p.text).put("package", p.pkg)
            .put("posted_at", p.posted)                    // kapan notifikasi muncul di HP
            .put("sent_at", System.currentTimeMillis())    // kapan dikirim
            .put("attempt", p.attempts + 1)
            .put("app_version", BuildConfig.VERSION_NAME)
        return try {
            http.newCall(post("$server/notif", token, body)).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val js = runCatching { JSONObject(raw) }.getOrNull()
                when {
                    resp.code == 200 && js?.optBoolean("ok") == true -> SendResult(
                        true, false, describe(js),
                        processed = js.optBoolean("processed"),
                        amount = js.optLong("amount"),
                        matched = js.optBoolean("matched"),
                        ref = js.optString("invoice"),
                    )
                    // Token ditolak (HP dicabut): tetap di antrean, terkirim lagi setelah disambung ulang
                    resp.code == 401 -> SendResult(false, true, "This phone is no longer registered", unauthorized = true)
                    // Body ditolak permanen (mis. teks kosong): tidak ada gunanya diulang
                    resp.code in 400..499 && resp.code != 429 -> SendResult(false, false,
                        js?.optString("error")?.ifBlank { null } ?: "HTTP ${resp.code}")
                    else -> SendResult(false, true,
                        js?.optString("error")?.ifBlank { null } ?: "HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            SendResult(false, true, e.message ?: e.javaClass.simpleName)
        }
    }

    /** POST {server}/notif/heartbeat. Kode HTTP (-1 bila tidak ada jaringan) + info versi terbaru. */
    fun heartbeat(server: String, token: String, info: JSONObject): Beat {
        return try {
            quick.newCall(post("$server/notif/heartbeat", token, info)).execute().use { resp ->
                val js = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                val ok = js?.optBoolean("ok") == true
                val upd = js?.optJSONObject("update")
                Beat(
                    if (resp.code == 200 && !ok) 500 else resp.code,
                    upd?.optInt("version_code") ?: 0,
                    upd?.optString("version_name").orEmpty(),
                    js?.optJSONArray("rules")?.takeIf { it.length() > 0 }?.toString().orEmpty(),
                )
            }
        } catch (e: Exception) {
            Beat(-1)
        }
    }

    /** GET {server}/notif/feed?days=N&project=M: ringkasan + uang masuk + tagihan
     *  (project 0 = semua merchant di QRIS HP ini). */
    fun feed(server: String, token: String, days: Int, project: Int = 0): FeedResult {
        val req = Request.Builder()
            .url("$server/notif/feed?days=$days&project=$project")
            .header("X-Notif-Token", token)
            .get()
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                val js = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                FeedResult(resp.code, if (resp.code == 200 && js?.optBoolean("ok") == true) js else null)
            }
        } catch (e: Exception) {
            FeedResult(-1)
        }
    }

    /** GET {server}/notif/app/latest: rilis APK terbaru. null bila tidak bisa dicek. */
    fun latest(server: String): UpdateInfo? {
        val req = Request.Builder().url("$server/notif/app/latest").get().build()
        return try {
            http.newCall(req).execute().use { resp ->
                val js = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                if (resp.code != 200 || js == null || !js.optBoolean("ok")) {
                    null
                } else {
                    UpdateInfo(
                        js.optInt("version_code"),
                        js.optString("version_name"),
                        js.optString("url"),
                        js.optString("sha256").lowercase(),
                        js.optLong("size"),
                    )
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** POST {server}/notif/pair: tukar kode sambung dengan token perangkat. */
    fun pair(server: String, code: String, name: String, model: String): PairResult {
        val body = JSONObject()
            .put("code", code).put("name", name).put("model", model)
            .put("app_version", BuildConfig.VERSION_NAME)
        return try {
            http.newCall(post("$server/notif/pair", null, body)).execute().use { resp ->
                val js = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
                if (resp.code == 200 && js?.optBoolean("ok") == true && js.optString("token").isNotEmpty()) {
                    PairResult(true, js.optString("token"), js.optString("device"), js.optString("merchant"))
                } else {
                    PairResult(false, error = js?.optString("error")?.ifBlank { null } ?: "HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            PairResult(false, error = "Can't reach the server. Check your connection and try again.")
        }
    }

    /** POST {server}/notif/unpair: cabut token HP ini di server. */
    fun unpair(server: String, token: String): Boolean = try {
        quick.newCall(post("$server/notif/unpair", token, JSONObject())).execute().use { it.code == 200 || it.code == 401 }
    } catch (e: Exception) {
        false
    }

    private fun describe(js: JSONObject): String {
        if (!js.optBoolean("processed")) return js.optString("reason", "received by server")
        val amount = js.optLong("amount")
        return if (js.optBoolean("matched")) "Rp$amount · ${js.optString("invoice")} ${js.optString("status")}".trim()
        else "Rp$amount · no matching invoice"
    }
}
