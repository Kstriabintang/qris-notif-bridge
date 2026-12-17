package id.varostore.notifbridge

import org.json.JSONArray
import java.util.regex.Pattern

/**
 * Hanya notifikasi uang masuk atas nama merchant TERDAFTAR yang diteruskan. Promo, hadiah, video,
 * chat, dan transfer pribadi dari aplikasi yang sama tidak dikirim, tidak disimpan, tidak ditampilkan.
 *
 * Aturannya dibuat server dari QRIS yang dipantau HP ini (nama merchant ada di dalam QRIS) dan dibawa
 * tiap detak, jadi merchant baru langsung berlaku tanpa memperbarui aplikasi.
 */
object MerchantRule {
    enum class Verdict {
        SKIP,      // bukan uang masuk merchant: lupakan
        SILENT,    // kalimat uang masuk, tetapi nama merchant lain: server yang memutuskan, tidak ditampilkan
        MERCHANT,  // uang masuk untuk merchant terdaftar
    }

    private class Rule(val packages: Set<String>, val strict: Pattern, val loose: Pattern)

    // Sebelum aturan pertama diterima (baru disambungkan): nominal + kata uang masuk; server tetap menyaring.
    private val MONEY = Pattern.compile("(?is)^(?=.*rp\\.?\\s*\\d)(?=.*(?:pembayaran\\s+masuk|diterima|menerima)).*")

    private var source = ""
    private var rules: List<Rule> = emptyList()

    @Synchronized
    private fun load(json: String): List<Rule> {
        if (json != source) {
            rules = runCatching {
                val a = JSONArray(json)
                (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
                    val p = o.getJSONArray("packages")
                    Rule((0 until p.length()).map { p.getString(it) }.toSet(),
                        Pattern.compile(o.getString("strict")), Pattern.compile(o.getString("loose")))
                }
            }.getOrDefault(emptyList())
            source = json
        }
        return rules
    }

    fun check(json: String, pkg: String, title: String, text: String): Verdict {
        val all = (title + "\n" + text).trim()
        val known = load(json)
        if (known.isEmpty()) return if (MONEY.matcher(all).find()) Verdict.MERCHANT else Verdict.SKIP
        val mine = known.filter { pkg in it.packages }
        return when {
            mine.any { it.strict.matcher(all).find() } -> Verdict.MERCHANT
            mine.any { it.loose.matcher(all).find() } -> Verdict.SILENT
            else -> Verdict.SKIP
        }
    }
}
