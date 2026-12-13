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

    /** True setelah tombol "Mulai" ditekan, false setelah "Berhenti". */
    var enabled: Boolean
        get() = sp.getBoolean(KEY_ENABLED, false)
        set(v) = sp.edit().putBoolean(KEY_ENABLED, v).apply()

    /** Paket yang dipantau (dicentang). */
    var packages: Set<String>
        get() = sp.getStringSet(KEY_PACKAGES, null)?.toSet() ?: DEFAULT_PACKAGES.keys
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

    /** Hapus sambungan (token, nama, status). Antrean notifikasi tetap disimpan. */
    fun unpair() {
        sp.edit()
            .remove(KEY_TOKEN_ENC).remove(KEY_TOKEN_PLAIN)
            .remove(KEY_DEVICE).remove(KEY_MERCHANT)
            .putBoolean(KEY_REVOKED, false).putBoolean(KEY_ENABLED, false)
            .putLong(KEY_BEAT, 0L)
            .apply()
    }

    companion object {
        val DEFAULT_PACKAGES = linkedMapOf(
            "id.dana" to "DANA",
            "com.gojek.gopay" to "GoPay",
            "com.shopee.id" to "ShopeePay (Shopee)",
            "com.ovo.id" to "OVO",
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
    }
}
