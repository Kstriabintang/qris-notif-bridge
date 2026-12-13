package id.varostore.notifbridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import kotlin.concurrent.thread

/**
 * Layar utama.
 * - Belum tersambung: masukkan kode sambung (dari @varopay_bot /sambung atau dashboard).
 * - Tersambung: status, kesiapan HP, tes sambungan, aplikasi dipantau, putuskan.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private val ui = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            render()
            ui.postDelayed(this, 5_000)
        }
    }
    private var unpairArmedAt = 0L

    private lateinit var cardPair: View
    private lateinit var pairedBox: View
    private lateinit var inpCode: EditText
    private lateinit var btnPair: MaterialButton
    private lateinit var txtPairNote: TextView
    private lateinit var txtPairResult: TextView
    private lateinit var dotStatus: View
    private lateinit var txtStatus: TextView
    private lateinit var txtStatusSub: TextView
    private lateinit var txtBeat: TextView
    private lateinit var txtQueue: TextView
    private lateinit var btnStart: MaterialButton
    private lateinit var dotAccess: View
    private lateinit var txtAccess: TextView
    private lateinit var btnAccess: View
    private lateinit var dotBattery: View
    private lateinit var txtBattery: TextView
    private lateinit var btnBattery: View
    private lateinit var rowPost: View
    private lateinit var dotPost: View
    private lateinit var txtPost: TextView
    private lateinit var btnPost: View
    private lateinit var txtBrandTip: TextView
    private lateinit var btnTest: MaterialButton
    private lateinit var txtTest: TextView
    private lateinit var packagesBox: LinearLayout
    private lateinit var customPkg: EditText
    private lateinit var btnUnpair: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        cardPair = findViewById(R.id.cardPair)
        pairedBox = findViewById(R.id.paired)
        inpCode = findViewById(R.id.inpCode)
        btnPair = findViewById(R.id.btnPair)
        txtPairNote = findViewById(R.id.txtPairNote)
        txtPairResult = findViewById(R.id.txtPairResult)
        dotStatus = findViewById(R.id.dotStatus)
        txtStatus = findViewById(R.id.txtStatus)
        txtStatusSub = findViewById(R.id.txtStatusSub)
        txtBeat = findViewById(R.id.txtBeat)
        txtQueue = findViewById(R.id.txtQueue)
        btnStart = findViewById(R.id.btnStart)
        dotAccess = findViewById(R.id.dotAccess)
        txtAccess = findViewById(R.id.txtAccess)
        btnAccess = findViewById(R.id.btnAccess)
        dotBattery = findViewById(R.id.dotBattery)
        txtBattery = findViewById(R.id.txtBattery)
        btnBattery = findViewById(R.id.btnBattery)
        rowPost = findViewById(R.id.rowPost)
        dotPost = findViewById(R.id.dotPost)
        txtPost = findViewById(R.id.txtPost)
        btnPost = findViewById(R.id.btnPost)
        txtBrandTip = findViewById(R.id.txtBrandTip)
        btnTest = findViewById(R.id.btnTest)
        txtTest = findViewById(R.id.txtTest)
        packagesBox = findViewById(R.id.packagesBox)
        customPkg = findViewById(R.id.customPkg)
        btnUnpair = findViewById(R.id.btnUnpair)

        findViewById<TextView>(R.id.txtVersion).text = "QRIS Notif · v${BuildConfig.VERSION_NAME}"

        // ── sambungkan ──
        inpCode.addTextChangedListener(CodeFormatter())
        inpCode.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE || action == EditorInfo.IME_ACTION_GO) { doPair(); true } else false
        }
        btnPair.setOnClickListener { doPair() }

        // ── tersambung ──
        btnStart.setOnClickListener { toggle() }
        btnAccess.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        btnBattery.setOnClickListener { askBattery() }
        btnPost.setOnClickListener { askPostNotifications() }
        findViewById<View>(R.id.btnAppSettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        btnTest.setOnClickListener { testSend() }
        findViewById<View>(R.id.btnAddPkg).setOnClickListener { addCustomPackage() }
        findViewById<View>(R.id.btnLog).setOnClickListener { startActivity(Intent(this, LogActivity::class.java)) }
        btnUnpair.setOnClickListener { unpair() }

        buildPackageList()
    }

    override fun onResume() {
        super.onResume()
        ui.post(ticker)
        if (prefs.paired && Store.queue(this).isNotEmpty()) Sender.kick(this)
    }

    override fun onPause() {
        ui.removeCallbacks(ticker)
        super.onPause()
    }

    // ── tampilan ────────────────────────────────────────────────────────
    private fun color(@ColorRes id: Int) = ContextCompat.getColor(this, id)

    private fun setDot(v: View, @ColorRes c: Int) {
        v.backgroundTintList = ColorStateList.valueOf(color(c))
    }

    private fun hasListenerAccess() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun batteryOk() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun postAllowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun render() {
        val isPaired = prefs.paired
        cardPair.visibility = if (isPaired) View.GONE else View.VISIBLE
        pairedBox.visibility = if (isPaired) View.VISIBLE else View.GONE
        if (!isPaired) {
            txtPairNote.text = if (prefs.revoked) {
                "HP ini dicabut dari dashboard atau bot, jadi notifikasi tidak dikirim. " +
                    "Notifikasi yang masuk tetap disimpan dan terkirim setelah tersambung lagi. " +
                    "Minta kode baru dengan /sambung di @varopay_bot, lalu masukkan di sini."
            } else {
                "Minta kode di @varopay_bot dengan perintah /sambung, atau di Dashboard → HP Pendamping → " +
                    "Buat kode sambung. Kode berlaku 10 menit dan hanya bisa dipakai sekali."
            }
            return
        }

        val access = hasListenerAccess()
        val battery = batteryOk()
        val post = postAllowed()
        val active = prefs.enabled && access && KeepAliveService.running

        setDot(dotStatus, when {
            active -> R.color.ok
            prefs.enabled -> R.color.warn
            else -> R.color.text3
        })
        txtStatus.text = when {
            active -> "Aktif"
            prefs.enabled && !access -> "Butuh akses notifikasi"
            prefs.enabled -> "Belum berjalan"
            else -> "Tidak aktif"
        }
        txtStatusSub.text = buildString {
            append("Tersambung ke ").append(prefs.merchant.ifBlank { "server VaroPay" })
            if (prefs.deviceName.isNotBlank()) append(" sebagai ").append(prefs.deviceName)
            append(". ")
            append(when {
                active -> "Pembayaran yang masuk diteruskan otomatis."
                prefs.enabled -> "Tekan Berhenti lalu Mulai lagi bila status tidak berubah."
                else -> "Tekan Mulai untuk mulai meneruskan pembayaran."
            })
        }
        val beat = prefs.lastBeat
        txtBeat.text = if (beat > 0) {
            DateUtils.getRelativeTimeSpanString(beat, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
        } else "belum ada"
        val q = Store.queue(this).size
        txtQueue.text = if (q == 0) "kosong" else "$q menunggu"
        btnStart.text = if (prefs.enabled) "Berhenti" else "Mulai"
        btnStart.backgroundTintList = ColorStateList.valueOf(color(if (prefs.enabled) R.color.surface2 else R.color.accent))
        btnStart.setTextColor(color(if (prefs.enabled) R.color.text else R.color.accent_ink))

        setDot(dotAccess, if (access) R.color.ok else R.color.bad)
        txtAccess.text = if (access) "Diberikan" else "Belum: pembayaran tidak terbaca"
        btnAccess.visibility = if (access) View.GONE else View.VISIBLE

        setDot(dotBattery, if (battery) R.color.ok else R.color.warn)
        txtBattery.text = if (battery) "Dimatikan" else "Masih aktif: notifikasi bisa telat"
        btnBattery.visibility = if (battery) View.GONE else View.VISIBLE

        rowPost.visibility = if (Build.VERSION.SDK_INT >= 33) View.VISIBLE else View.GONE
        setDot(dotPost, if (post) R.color.ok else R.color.warn)
        txtPost.text = if (post) "Diizinkan" else "Belum: status layanan tidak tampil"
        btnPost.visibility = if (post) View.GONE else View.VISIBLE

        txtBrandTip.text = brandTip()
    }

    // ── sambungkan / putuskan ───────────────────────────────────────────
    private fun showPairResult(msg: String, @ColorRes c: Int) {
        txtPairResult.visibility = View.VISIBLE
        txtPairResult.text = msg
        txtPairResult.setTextColor(color(c))
    }

    private fun deviceLabel(): String {
        val named = runCatching { Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME) }
            .getOrNull()?.trim().orEmpty()
        if (named.isNotEmpty()) return named.take(60)
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        return (if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model").trim().take(60)
    }

    private fun doPair() {
        val code = inpCode.text.toString().uppercase().filter { it in CODE_CHARS }
        if (code.length != 8) {
            showPairResult("Kode terdiri dari 8 huruf/angka, contoh ABCD-EFGH.", R.color.bad)
            return
        }
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(inpCode.windowToken, 0)
        btnPair.isEnabled = false
        btnPair.text = "Menyambungkan…"
        txtPairResult.visibility = View.GONE
        val name = deviceLabel()
        val model = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}".trim()
        thread(name = "sambung") {
            val r = Api.pair(prefs.serverUrl, code, name, model)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnPair.isEnabled = true
                btnPair.text = "Sambungkan"
                if (!r.ok) {
                    showPairResult(r.error.replaceFirstChar { it.uppercase() } + ".", R.color.bad)
                    return@runOnUiThread
                }
                prefs.token = r.token
                prefs.revoked = false
                prefs.deviceName = r.device.ifBlank { name }
                prefs.merchant = r.merchant
                inpCode.setText("")
                Toast.makeText(this, "Tersambung ke ${r.merchant.ifBlank { "VaroPay" }}", Toast.LENGTH_LONG).show()
                if (prefs.enabled) runCatching { KeepAliveService.start(this) }
                if (Store.queue(this).isNotEmpty()) Sender.kick(this)
                render()
            }
        }
    }

    private fun unpair() {
        val now = SystemClock.elapsedRealtime()
        if (now - unpairArmedAt > 4_000) {
            unpairArmedAt = now
            btnUnpair.text = "Tekan sekali lagi untuk memutuskan"
            btnUnpair.postDelayed({ if (!isDestroyed) btnUnpair.text = "Putuskan HP ini" }, 4_000)
            return
        }
        unpairArmedAt = 0L
        val token = prefs.token
        KeepAliveService.stop(this)
        prefs.unpair()
        thread(name = "putuskan") { Api.unpair(prefs.serverUrl, token) }
        btnUnpair.text = "Putuskan HP ini"
        Toast.makeText(this, "HP diputuskan dari server", Toast.LENGTH_SHORT).show()
        render()
    }

    // ── tes ─────────────────────────────────────────────────────────────
    private fun testSend() {
        btnTest.isEnabled = false
        txtTest.visibility = View.VISIBLE
        txtTest.setTextColor(color(R.color.text2))
        txtTest.text = "Mengirim sinyal uji…"
        thread(name = "tes") {
            val t0 = SystemClock.elapsedRealtime()
            val code = Heartbeat.send(applicationContext, "test", force = true)
            val ms = SystemClock.elapsedRealtime() - t0
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnTest.isEnabled = true
                val (msg, c) = when (code) {
                    200 -> "Tersambung · $ms ms · server menerima sinyal" to R.color.ok
                    401 -> "HP ini sudah dicabut dari server. Sambungkan ulang dengan kode baru." to R.color.bad
                    -1 -> "Tidak bisa menghubungi server. Cek internet HP." to R.color.bad
                    else -> "Server menjawab HTTP $code. Coba lagi sebentar lagi." to R.color.warn
                }
                txtTest.text = msg
                txtTest.setTextColor(color(c))
                render()
            }
        }
    }

    // ── mulai / berhenti ────────────────────────────────────────────────
    private fun toggle() {
        if (prefs.enabled) {
            KeepAliveService.stop(this)
            render()
            return
        }
        if (!hasListenerAccess()) {
            Toast.makeText(this, "Beri akses notifikasi dulu", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            return
        }
        askPostNotifications()
        prefs.enabled = true
        KeepAliveService.start(this)
        NotificationListenerService.requestRebind(ComponentName(this, NotifListener::class.java))
        btnStart.postDelayed({ if (!isDestroyed) render() }, 600)
    }

    private fun askPostNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !postAllowed()) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        if (batteryOk()) return
        val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        runCatching { startActivity(i) }.onFailure {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /** Pengaturan tambahan yang sering mematikan aplikasi latar belakang, per merek HP. */
    private fun brandTip(): String {
        val m = Build.MANUFACTURER.lowercase()
        val head = "Saran untuk HP ${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }}: "
        return head + when {
            "xiaomi" in m || "redmi" in m || "poco" in m ->
                "buka pengaturan aplikasi, aktifkan Mulai otomatis (Autostart), lalu Penghemat baterai → Tanpa batasan. " +
                    "Kunci aplikasi ini di layar Recent (tahan → gembok)."
            "oppo" in m || "realme" in m || "oneplus" in m ->
                "buka pengaturan aplikasi → Penggunaan baterai → aktifkan Izinkan aktivitas latar belakang dan " +
                    "Izinkan mulai otomatis. Kunci aplikasi ini di layar Recent."
            "vivo" in m || "iqoo" in m ->
                "buka pengaturan aplikasi → Baterai → izinkan konsumsi daya tinggi di latar belakang, dan aktifkan Mulai otomatis."
            "samsung" in m ->
                "buka pengaturan aplikasi → Baterai → pilih Tidak dibatasi. Pastikan aplikasi ini tidak ada di daftar Aplikasi tidur."
            "huawei" in m || "honor" in m ->
                "Pengaturan → Baterai → Peluncuran aplikasi → matikan Kelola otomatis untuk aplikasi ini, lalu aktifkan ketiga pilihannya."
            "infinix" in m || "tecno" in m || "itel" in m ->
                "buka pengaturan aplikasi → Baterai → matikan pembatasan latar belakang, dan izinkan Mulai otomatis di Phone Master."
            else ->
                "buka pengaturan aplikasi → Baterai → pilih Tidak dibatasi, dan izinkan berjalan di latar belakang."
        }
    }

    // ── daftar paket ────────────────────────────────────────────────────
    private fun buildPackageList() {
        packagesBox.removeAllViews()
        val all = LinkedHashMap(Prefs.DEFAULT_PACKAGES)
        prefs.customPackages.sorted().forEach { all.putIfAbsent(it, it) }
        val checked = prefs.packages
        all.forEach { (pkg, label) ->
            packagesBox.addView(MaterialCheckBox(this).apply {
                text = if (label == pkg) pkg else label
                typeface = Typeface.MONOSPACE
                textSize = 14f
                setTextColor(color(R.color.text))
                isChecked = pkg in checked
                setOnCheckedChangeListener { _, on ->
                    prefs.packages = if (on) prefs.packages + pkg else prefs.packages - pkg
                }
            })
        }
    }

    private fun addCustomPackage() {
        val pkg = customPkg.text.toString().trim()
        if (!Regex("^[a-zA-Z][\\w]*(\\.[a-zA-Z_][\\w]*)+$").matches(pkg)) {
            Toast.makeText(this, "Nama paket tidak valid, contoh: com.contoh.app", Toast.LENGTH_SHORT).show()
            return
        }
        prefs.customPackages = prefs.customPackages + pkg
        prefs.packages = prefs.packages + pkg
        customPkg.setText("")
        buildPackageList()
    }

    /** Huruf besar, buang karakter asing, tanda "-" setelah 4 karakter: ABCD-EFGH. */
    private class CodeFormatter : TextWatcher {
        private var busy = false
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            if (busy || s == null) return
            val raw = s.toString().uppercase().filter { it in MainActivity.CODE_CHARS }.take(8)
            val formatted = if (raw.length > 4) raw.substring(0, 4) + "-" + raw.substring(4) else raw
            if (formatted != s.toString()) {
                busy = true
                s.replace(0, s.length, formatted)
                busy = false
            }
        }
    }

    companion object {
        /** Sama dengan server (qris_sdk/own/devices.py): tanpa I, O, 0, 1. */
        const val CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }
}
