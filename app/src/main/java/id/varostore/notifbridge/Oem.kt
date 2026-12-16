package id.varostore.notifbridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Pengatur daya bawaan merek HP. Banyak merek mematikan aplikasi latar belakang dengan aturan
 * sendiri di luar Android, dan izinnya ("Autostart") hanya ada di halaman milik merek itu.
 */
object Oem {
    private val brand = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()

    /** Merek yang punya izin autostart sendiri. */
    val needsAutostart: Boolean = listOf("xiaomi", "redmi", "poco", "oppo", "realme", "oneplus", "vivo", "iqoo",
        "huawei", "honor", "infinix", "tecno", "itel", "meizu", "letv", "asus").any { it in brand }

    // Nama halaman berbeda antar versi sistem, jadi dicoba satu per satu.
    private val PAGES = listOf(
        "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.oplus.safecenter" to "com.oplus.safecenter.startupapp.view.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
        "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
        "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
        "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
        "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity",
        "com.meizu.safe" to "com.meizu.safe.security.SHOW_APPSEC",
        "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity",
        "com.asus.mobilemanager" to "com.asus.mobilemanager.autostart.AutoStartActivity",
    )

    /** False bila HP ini tidak punya halamannya (atau merek menutupnya untuk aplikasi lain). */
    fun openAutostart(ctx: Context): Boolean = needsAutostart && PAGES.any { (pkg, cls) ->
        runCatching { ctx.startActivity(Intent().setComponent(ComponentName(pkg, cls))) }.isSuccess
    }
}
