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
                    resp.code == 200 && js?.optBoolean("ok") == true -> SendResult(true, false, describe(js))
                    // Token ditolak (HP dicabut): tetap di antrean, terkirim lagi setelah disambung ulang
                    resp.code == 401 -> SendResult(false, true, "HP ini tidak lagi terdaftar di server", unauthorized = true)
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

    /** POST {server}/notif/heartbeat. Kode HTTP, atau -1 bila tidak ada jaringan. */
    fun heartbeat(server: String, token: String, info: JSONObject): Int = try {
        quick.newCall(post("$server/notif/heartbeat", token, info)).execute().use { resp ->
            val ok = runCatching { JSONObject(resp.body?.string().orEmpty()).optBoolean("ok") }.getOrDefault(false)
            if (resp.code == 200 && !ok) 500 else resp.code
        }
    } catch (e: Exception) {
        -1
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
            PairResult(false, error = "Tidak bisa menghubungi server. Cek internet lalu coba lagi.")
        }
    }

    /** POST {server}/notif/unpair: cabut token HP ini di server. */
    fun unpair(server: String, token: String): Boolean = try {
        quick.newCall(post("$server/notif/unpair", token, JSONObject())).execute().use { it.code == 200 || it.code == 401 }
    } catch (e: Exception) {
        false
    }

    private fun describe(js: JSONObject): String {
        if (!js.optBoolean("processed")) return js.optString("reason", "diterima server")
        val amount = js.optLong("amount")
        return if (js.optBoolean("matched")) "Rp$amount · ${js.optString("invoice")} ${js.optString("status")}".trim()
        else "Rp$amount · belum ada tagihan cocok"
    }
}
