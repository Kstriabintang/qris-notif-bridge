package id.varostore.notifbridge

import android.content.Context
import android.content.SharedPreferences

/** Pengaturan lokal. Token hanya disimpan di HP, tidak pernah ada di kode. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString(KEY_URL, DEFAULT_URL) ?: DEFAULT_URL
        set(v) = sp.edit().putString(KEY_URL, v.trim().trimEnd('/')).apply()

    var token: String
        get() = sp.getString(KEY_TOKEN, "") ?: ""
        set(v) = sp.edit().putString(KEY_TOKEN, v.trim()).apply()

    /** True setelah tombol "Mulai" ditekan, false setelah "Matikan". */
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

    companion object {
        const val DEFAULT_URL = "http://217.216.146.72:8090"
        val DEFAULT_PACKAGES = linkedMapOf(
            "id.dana" to "DANA",
            "com.gojek.gopay" to "GoPay",
            "com.shopee.id" to "ShopeePay (Shopee)",
            "com.ovo.id" to "OVO",
        )
        private const val KEY_URL = "server_url"
        private const val KEY_TOKEN = "token"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_PACKAGES = "packages"
        private const val KEY_CUSTOM = "custom_packages"
        private const val KEY_RETRY = "retry_level"
    }
}
