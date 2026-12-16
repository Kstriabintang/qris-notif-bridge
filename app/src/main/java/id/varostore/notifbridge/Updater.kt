package id.varostore.notifbridge

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Pembaruan otomatis dari GitHub Releases.
 *
 * 1. Tanya server versi terbaru (GET /notif/app/latest).
 * 2. Unduh APK (HTTPS saja, hanya dari halaman rilis repo ini).
 * 3. Tolak bila SHA-256 berbeda dari catatan rilis, bila nama paket lain, bila versinya
 *    tidak lebih baru, atau bila sertifikat tanda tangannya bukan milik aplikasi ini.
 * 4. Pasang lewat PackageInstaller. Android 12+ memasang tanpa tombol konfirmasi
 *    (aplikasi memperbarui dirinya sendiri); versi lebih lama menampilkan satu konfirmasi.
 */
/** Gagal memperbarui dengan pesan yang bisa ditampilkan ke pengguna. */
class UpdateError(msg: String) : IOException(msg)

object Updater {
    private const val RELEASES = "https://github.com/Kstriabintang/qris-notif-bridge/releases/download/"
    const val ACTION_STATUS = "id.varostore.notifbridge.INSTALL_STATUS"

    /** Kabar status ke layar yang sedang terbuka: (pesan, selesai/gagal?). */
    @Volatile var listener: ((String, Boolean) -> Unit)? = null
    /** Konfirmasi pemasangan yang menunggu ditampilkan oleh layar yang sedang terbuka. */
    @Volatile var pendingConfirm: Intent? = null

    private val main = Handler(Looper.getMainLooper())

    private val dl = OkHttpClient.Builder()
        .followRedirects(true)        // github.com -> objects.githubusercontent.com (tetap HTTPS)
        .followSslRedirects(false)    // tidak boleh turun ke HTTP
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Cek versi di server. Info rilis bila LEBIH BARU dari yang terpasang, selain itu null. */
    fun check(ctx: Context): UpdateInfo? {
        val info = Api.latest(BuildConfig.SERVER_URL) ?: return null
        val prefs = Prefs(ctx)
        prefs.lastUpdateCheck = System.currentTimeMillis()
        if (!info.url.startsWith(RELEASES) || !info.sha256.matches(Regex("[0-9a-f]{64}"))) return null
        prefs.latestCode = info.code
        prefs.latestName = info.name
        return if (info.code > BuildConfig.VERSION_CODE) info else null
    }

    /** Unduh + periksa. Mengembalikan file APK yang aman dipasang; gagal = IOException berpesan. */
    fun download(ctx: Context, info: UpdateInfo, progress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "qris-notif-${info.code}.apk")
        val req = Request.Builder()
            .url(info.url)
            .header("User-Agent", "QRISNotif/${BuildConfig.VERSION_NAME}")
            .build()
        dl.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw UpdateError("Download failed (HTTP ${resp.code}). Try again.")
            if (!resp.request.url.isHttps) throw UpdateError("Download cancelled: not HTTPS.")
            val body = resp.body ?: throw UpdateError("Empty download. Try again.")
            val total = body.contentLength().takeIf { it > 0 } ?: info.size
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var last = -1
            body.byteStream().use { input ->
                FileOutputStream(out).use { fos ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        fos.write(buf, 0, n)
                        md.update(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != last) { last = pct; progress(pct) }
                        }
                    }
                }
            }
            val hex = md.digest().joinToString("") { "%02x".format(it) }
            if (hex != info.sha256) {
                out.delete()
                throw UpdateError("Download does not match the official release. Cancelled for safety.")
            }
        }
        verifyApk(ctx, out)
        return out
    }

    private fun verifyApk(ctx: Context, apk: File) {
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        @Suppress("DEPRECATION")
        val archive = pm.getPackageArchiveInfo(apk.path, flags)
        fun fail(msg: String): Nothing { apk.delete(); throw UpdateError(msg) }
        if (archive == null) fail("Download is corrupted. Try again.")
        if (archive.packageName != ctx.packageName) fail("This APK is not QRIS Notif. Cancelled.")
        if (PackageInfoCompat.getLongVersionCode(archive) <= BuildConfig.VERSION_CODE.toLong()) {
            fail("Downloaded version is not newer. Cancelled.")
        }
        @Suppress("DEPRECATION")
        val mine = certs(pm.getPackageInfo(ctx.packageName, flags))
        val theirs = certs(archive)
        // Sebagian versi Android tidak membaca sertifikat dari file APK; Android tetap
        // menolak pembaruan yang sertifikatnya berbeda saat dipasang.
        if (theirs.isNotEmpty() && mine.isNotEmpty() && theirs.intersect(mine).isEmpty()) {
            fail("APK signature is not VaroPay's. Cancelled for safety.")
        }
    }

    private fun certs(pi: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val si = pi.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION") pi.signatures
        }
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.orEmpty().map { s -> md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    /** Boleh memasang aplikasi? (izin "Instal aplikasi tidak dikenal" untuk QRIS Notif) */
    fun canInstall(ctx: Context): Boolean =     // Android 7: satu setelan untuk seluruh HP, dicek sistem
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Serahkan APK ke PackageInstaller. Hasilnya datang lewat [UpdateReceiver]. */
    fun install(ctx: Context, apk: File) {
        val app = ctx.applicationContext
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    input.copyTo(out, 64 * 1024)
                    session.fsync(out)
                }
            }
            val intent = Intent(app, UpdateReceiver::class.java).setAction(ACTION_STATUS)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(app, 41, intent, flags).intentSender)
        }
    }

    fun publish(msg: String, done: Boolean) {
        main.post { listener?.invoke(msg, done) }
    }
}

/** Hasil pemasangan dari PackageInstaller. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Updater.ACTION_STATUS) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                if (Updater.listener != null) {
                    // Layar aplikasi sedang terbuka: tampilkan konfirmasi dari sana
                    Updater.pendingConfirm = confirm
                    Updater.publish("Tap Update / Install on the next screen", false)
                } else {
                    Alerts.confirmInstall(ctx, confirm)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.publish("Installed. Restarting…", true)
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.publish("Install cancelled.", true)
            PackageInstaller.STATUS_FAILURE_STORAGE -> Updater.publish("Phone storage is full. Free up some space and try again.", true)
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Updater.publish(
                "Android rejected this update (different signature). Contact the admin.", true)
            else -> Updater.publish(
                "Install failed: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown"), true)
        }
    }
}
