package id.varostore.notifbridge

import android.content.Context
import android.content.SharedPreferences

/**
 * Pengaturan lokal. Token perangkat hanya disimpan terenkripsi (lihat [Vault]);
 * alamat server dikunci di aplikasi (BuildConfig.SERVER_URL), tidak bisa diganti dari HP.
 */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val serverUrl: String get() = BuildConfig.SERVER_URL

    /** Token perangkat dari /notif/pair. Kosong = belum tersambung. */
    var token: String
        get() = sp.getString(KEY_TOKEN_ENC, null)?.let { Vault.decrypt(it) }.orEmpty()
        set(v) {
            val t = v.trim()
            sp.edit().apply {
                if (t.isEmpty()) remove(KEY_TOKEN_ENC) else putString(KEY_TOKEN_ENC, Vault.encrypt(t))
                remove(KEY_TOKEN_PLAIN)   // sisa versi lama (token tanpa enkripsi)
                remove(KEY_URL_OLD)
            }.apply()
        }

    val paired: Boolean get() = token.isNotEmpty() && !revoked

    /** True bila server menolak token (HP dicabut dari dashboard/bot). */
    var revoked: Boolean
        get() = sp.getBoolean(KEY_REVOKED, false)
        set(v) = sp.edit().putBoolean(KEY_REVOKED, v).apply()

    var deviceName: String
        get() = sp.getString(KEY_DEVICE, "").orEmpty()
        set(v) = sp.edit().putString(KEY_DEVICE, v).apply()

    var merchant: String
        get() = sp.getString(KEY_MERCHANT, "").orEmpty()
        set(v) = sp.edit().putString(KEY_MERCHANT, v).apply()

    /** Aplikasi yang baru memberi notifikasi (paket, waktu ms), terbaru dulu. Hanya nama paket, tanpa isi. */
    fun recentApps(): List<Pair<String, Long>> =
        sp.getString(KEY_RECENT, "").orEmpty().split(",").mapNotNull { e ->
            val parts = e.split("|")
            if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to (parts[1].toLongOrNull() ?: 0L) else null
        }

    fun noteRecentApp(pkg: String) {
        val list = (listOf(pkg to System.currentTimeMillis()) + recentApps().filter { it.first != pkg }).take(15)
        sp.edit().putString(KEY_RECENT, list.joinToString(",") { "${it.first}|${it.second}" }).apply()
    }

    /** True setelah tombol "Mulai" ditekan, false setelah "Berhenti". */
    var enabled: Boolean
        get() = sp.getBoolean(KEY_ENABLED, false)
        set(v) = sp.edit().putBoolean(KEY_ENABLED, v).apply()

    /** Paket yang dipantau (dicentang). */
    var packages: Set<String>
        get() = sp.getStringSet(KEY_PACKAGES, null)?.map { if (it == OVO_OLD) OVO else it }?.toSet()
            ?: DEFAULT_PACKAGES.keys
        set(v) = sp.edit().putStringSet(KEY_PACKAGES, v).apply()

    /** Paket tambahan yang diketik pengguna (muncul sebagai checkbox). */
    var customPackages: Set<String>
        get() = sp.getStringSet(KEY_CUSTOM, emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet(KEY_CUSTOM, v).apply()

    /** Tingkat backoff antrean: 0=1m, 1=5m, 2=15m, 3+=1j. */
    var retryLevel: Int
        get() = sp.getInt(KEY_RETRY, 0)
        set(v) = sp.edit().putInt(KEY_RETRY, v).apply()

    /** Waktu detak terakhir yang diterima server (ms epoch), 0 = belum pernah. */
    var lastBeat: Long
        get() = sp.getLong(KEY_BEAT, 0L)
        set(v) = sp.edit().putLong(KEY_BEAT, v).apply()

    /** Jadwal alarm detak berikutnya (ms epoch). Lewat jauh = alarm ditunda/dihapus sistem. */
    var nextBeat: Long
        get() = sp.getLong(KEY_NEXT_BEAT, 0L)
        set(v) = sp.edit().putLong(KEY_NEXT_BEAT, v).apply()

    /** Waktu muncul notifikasi pembayaran terakhir yang sudah dibaca (ms epoch, lihat NotifListener.catchUp). */
    var lastPosted: Long
        get() = sp.getLong(KEY_LAST_POSTED, 0L)
        set(v) = sp.edit().putLong(KEY_LAST_POSTED, v).apply()

    /** Langsung tertulis ke penyimpanan (commit): proses bisa dimatikan sistem kapan saja. */
    fun markRead(posted: Long) {
        if (posted > lastPosted) sp.edit().putLong(KEY_LAST_POSTED, posted).commit()
    }

    /** Aturan merchant terdaftar dari server (JSON, lihat [MerchantRule]). */
    var rules: String
        get() = sp.getString(KEY_RULES, "").orEmpty()
        set(v) = sp.edit().putString(KEY_RULES, v).apply()

    /** Alasan notifikasi uang masuk terakhir yang dibuang (JSON tanpa isi teks), dibawa detak. */
    var lastSkip: String
        get() = sp.getString(KEY_LAST_SKIP, "").orEmpty()
        set(v) = sp.edit().putString(KEY_LAST_SKIP, v).apply()

    /** Halaman "Autostart" bawaan merek HP sudah pernah dibuka dari aplikasi. */
    var autostartSeen: Boolean
        get() = sp.getBoolean(KEY_AUTOSTART, false)
        set(v) = sp.edit().putBoolean(KEY_AUTOSTART, v).apply()

    /** Kabari pemilik tiap ada uang masuk (notifikasi "Pembayaran masuk"). */
    var payAlert: Boolean
        get() = sp.getBoolean(KEY_PAY_ALERT, true)
        set(v) = sp.edit().putBoolean(KEY_PAY_ALERT, v).apply()

    /** Suara ketuk halus di dalam aplikasi. */
    var sound: Boolean
        get() = sp.getBoolean(KEY_SOUND, true)
        set(v) = sp.edit().putBoolean(KEY_SOUND, v).apply()

    /** Salinan terakhir data menu Transaksi (JSON dari /notif/feed), supaya layar langsung terisi. */
    var feedCache: String
        get() = sp.getString(KEY_FEED, "").orEmpty()
        set(v) = sp.edit().putString(KEY_FEED, v).apply()

    /** Merchant yang dipilih di bar atas (0 = semua merchant di QRIS HP ini). */
    var project: Int
        get() = sp.getInt(KEY_PROJECT, 0)
        set(v) = sp.edit().putInt(KEY_PROJECT, v).apply()

    /** Rentang menu Transaksi: 1, 7, atau 30 hari. */
    var feedDays: Int
        get() = sp.getInt(KEY_FEED_DAYS, 7)
        set(v) = sp.edit().putInt(KEY_FEED_DAYS, v).apply()

    /** Versi terbaru yang diketahui dari server (versionCode / nama). */
    var latestCode: Int
        get() = sp.getInt(KEY_LATEST_CODE, 0)
        set(v) = sp.edit().putInt(KEY_LATEST_CODE, v).apply()

    var latestName: String
        get() = sp.getString(KEY_LATEST_NAME, "").orEmpty()
        set(v) = sp.edit().putString(KEY_LATEST_NAME, v).apply()

    /** Versi terakhir yang sudah dikabarkan lewat notifikasi (supaya tidak berulang). */
    var updateNotified: Int
        get() = sp.getInt(KEY_UPD_NOTIFIED, 0)
        set(v) = sp.edit().putInt(KEY_UPD_NOTIFIED, v).apply()

    var lastUpdateCheck: Long
        get() = sp.getLong(KEY_UPD_CHECK, 0L)
        set(v) = sp.edit().putLong(KEY_UPD_CHECK, v).apply()

    /** Hapus sambungan (token, nama, status). Antrean notifikasi tetap disimpan. */
    fun unpair() {
        sp.edit()
            .remove(KEY_TOKEN_ENC).remove(KEY_TOKEN_PLAIN)
            .remove(KEY_DEVICE).remove(KEY_MERCHANT).remove(KEY_FEED).remove(KEY_RULES)
            .putBoolean(KEY_REVOKED, false).putBoolean(KEY_ENABLED, false)
            .putLong(KEY_BEAT, 0L)
            .apply()
    }

    companion object {
        private const val OVO = "ovo.id"
        private const val OVO_OLD = "com.ovo.id"   // salah tulis sampai v1.7: tidak ada aplikasi bernama ini
        val DEFAULT_PACKAGES = linkedMapOf(
            "id.dana" to "DANA",
            "com.gojek.gopay" to "GoPay",
            "com.shopee.id" to "ShopeePay (Shopee)",
            OVO to "OVO",
        )
        private const val KEY_TOKEN_ENC = "token_enc"
        private const val KEY_TOKEN_PLAIN = "token"
        private const val KEY_URL_OLD = "server_url"
        private const val KEY_REVOKED = "revoked"
        private const val KEY_DEVICE = "device_name"
        private const val KEY_MERCHANT = "merchant"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_PACKAGES = "packages"
        private const val KEY_CUSTOM = "custom_packages"
        private const val KEY_RETRY = "retry_level"
        private const val KEY_BEAT = "last_beat"
        private const val KEY_NEXT_BEAT = "next_beat"
        private const val KEY_LAST_POSTED = "last_posted"
        private const val KEY_RULES = "merchant_rules"
        private const val KEY_AUTOSTART = "autostart_seen"
        private const val KEY_PAY_ALERT = "pay_alert"
        private const val KEY_SOUND = "sound"
        private const val KEY_RECENT = "recent_apps"
        private const val KEY_PROJECT = "project"
        private const val KEY_FEED = "feed_cache"
        private const val KEY_FEED_DAYS = "feed_days"
        private const val KEY_LATEST_CODE = "latest_code"
        private const val KEY_LATEST_NAME = "latest_name"
        private const val KEY_UPD_NOTIFIED = "update_notified"
        private const val KEY_UPD_CHECK = "update_checked"
        private const val KEY_LAST_SKIP = "last_skip"

        /** Nama singkat aplikasi pembayaran untuk tampilan. */
        fun appLabel(pkg: String): String = DEFAULT_PACKAGES[pkg]?.substringBefore(" (") ?: pkg

        fun providerLabel(p: String): String = when (p.lowercase()) {
            "dana" -> "DANA"
            "gopay" -> "GoPay"
            "ovo" -> "OVO"
            "shopeepay", "shopee" -> "ShopeePay"
            "linkaja" -> "LinkAja"
            "" -> "QRIS"
            else -> p.replaceFirstChar { it.uppercase() }
        }
    }
}
