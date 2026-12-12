package id.varostore.notifbridge

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Hasil satu kali kirim. retry=true artinya simpan di antrean dan coba lagi. */
data class SendResult(val ok: Boolean, val retry: Boolean, val message: String)

/** Klien HTTP sesuai kontrak server (format body/header TIDAK boleh diubah). */
object Api {
    private val JSON = "application/json".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /** POST {server}/notif dengan header X-Notif-Token. */
    fun send(server: String, token: String, title: String, text: String, pkg: String): SendResult {
        val body = JSONObject().put("title", title).put("text", text).put("package", pkg).toString()
        val req = Request.Builder()
            .url("$server/notif")
            .header("Content-Type", "application/json")
            .header("X-Notif-Token", token)
            .post(body.toRequestBody(JSON))
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val js = runCatching { JSONObject(raw) }.getOrNull()
                when {
                    resp.code == 200 && js?.optBoolean("ok") == true -> SendResult(true, false, describe(js))
                    // Token salah: tetap di antrean, terkirim lagi setelah token diperbaiki
                    resp.code == 401 -> SendResult(false, true, "token tidak valid")
                    // Body ditolak permanen (mis. teks kosong) — tidak ada gunanya diulang
                    resp.code in 400..499 -> SendResult(false, false,
                        js?.optString("error")?.ifBlank { null } ?: "HTTP ${resp.code}")
                    else -> SendResult(false, true,
                        js?.optString("error")?.ifBlank { null } ?: "HTTP ${resp.code}")
                }
            }
        } catch (e: Exception) {
            SendResult(false, true, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun describe(js: JSONObject): String {
        if (!js.optBoolean("processed")) return js.optString("reason", "diterima server")
        val amount = js.optLong("amount")
        return if (js.optBoolean("matched")) "Rp$amount · ${js.optString("invoice")} ${js.optString("status")}".trim()
        else "Rp$amount · belum ada tagihan cocok"
    }

    /** GET {server}/notif/ping — tanpa token. */
    fun ping(server: String): Pair<Boolean, String> = try {
        val req = Request.Builder().url("$server/notif/ping").get().build()
        http.newCall(req).execute().use { resp ->
            val js = runCatching { JSONObject(resp.body?.string().orEmpty()) }.getOrNull()
            if (resp.code == 200 && js?.optBoolean("ok") == true) true to "OK · ${js.optString("service")}"
            else false to "Gagal: HTTP ${resp.code}"
        }
    } catch (e: Exception) {
        false to "Gagal: ${e.message ?: e.javaClass.simpleName}"
    }
}
