package id.varostore.notifbridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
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
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.ColorRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.min

/**
 * Layar utama.
 * - Belum tersambung: masukkan kode sambung (dari @varopay_bot /sambung atau dashboard).
 * - Tersambung: empat menu di bawah.
 *     Beranda    status layanan, uang masuk hari ini, pembayaran terbaru
 *     Transaksi  uang masuk dan tagihan (hari ini / 7 hari / 30 hari) dari server
 *     Notifikasi notifikasi yang ditangkap HP ini dan status kirimnya
 *     Setelan    kesiapan HP, kabar pembayaran, aplikasi dipantau, tes, pembaruan, perangkat
 * - Versi baru: lembar "Pembaruan tersedia" muncul saat aplikasi dibuka.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private val ui = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            render()
            if (prefs.paired && (tab == TAB_HOME || tab == TAB_TX) &&
                SystemClock.elapsedRealtime() - feedAt > FEED_EVERY_MS) loadFeed()
            ui.postDelayed(this, 5_000)
        }
    }
    private val storeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        ui.post {
            if (isFinishing || isDestroyed) return@post
            if (tab == TAB_NOTIF) renderLog() else renderQueue()
        }
    }

    private var tab = TAB_HOME
    private var payMode = true
    private var feed: JSONObject? = null
    private var feedAt = 0L          // elapsedRealtime percobaan muat terakhir
    private var feedOkAt = 0L        // jam dinding muat terakhir yang berhasil
    private var feedError = ""
    private var feedLoading = false
    private var update: UpdateInfo? = null
    private var updating = false
    private var checkingUpdate = false
    private var lastUpdateTry = 0L
    private var checkOnResume = true
    private var sheetShownFor = 0
    private var installAfterPermission = false
    private var unpairArmedAt = 0L
    private var clearArmedAt = 0L

    private val idLocale = Locale("id", "ID")
    private val fmtTime = SimpleDateFormat("HH:mm", idLocale)
    private val fmtDay = SimpleDateFormat("d MMM HH:mm", idLocale)
    private val fmtLog = SimpleDateFormat("dd/MM HH:mm:ss", idLocale)

    // ── tampilan ────────────────────────────────────────────────────────
    private val screenPair by lazy { findViewById<View>(R.id.screenPair) }
    private val screenMain by lazy { findViewById<View>(R.id.screenMain) }
    private val inpCode by lazy { findViewById<EditText>(R.id.inpCode) }
    private val btnPair by lazy { findViewById<MaterialButton>(R.id.btnPair) }
    private val txtPairNote by lazy { findViewById<TextView>(R.id.txtPairNote) }
    private val txtPairResult by lazy { findViewById<TextView>(R.id.txtPairResult) }

    private val txtTopSub by lazy { findViewById<TextView>(R.id.txtTopSub) }
    private val dotPill by lazy { findViewById<View>(R.id.dotPill) }
    private val txtPill by lazy { findViewById<TextView>(R.id.txtPill) }
    private val nav by lazy { findViewById<BottomNavigationView>(R.id.nav) }
    private val pageHome by lazy { findViewById<View>(R.id.pageHome) }
    private val pageTx by lazy { findViewById<View>(R.id.pageTx) }
    private val pageNotif by lazy { findViewById<View>(R.id.pageNotif) }
    private val pageSettings by lazy { findViewById<View>(R.id.pageSettings) }

    private val bannerUpdate by lazy { findViewById<View>(R.id.bannerUpdate) }
    private val txtBannerTitle by lazy { findViewById<TextView>(R.id.txtBannerTitle) }
    private val txtBannerSub by lazy { findViewById<TextView>(R.id.txtBannerSub) }
    private val dotStatus by lazy { findViewById<View>(R.id.dotStatus) }
    private val txtStatus by lazy { findViewById<TextView>(R.id.txtStatus) }
    private val txtStatusSub by lazy { findViewById<TextView>(R.id.txtStatusSub) }
    private val btnStart by lazy { findViewById<MaterialButton>(R.id.btnStart) }
    private val rowIssues by lazy { findViewById<View>(R.id.rowIssues) }
    private val dotIssues by lazy { findViewById<View>(R.id.dotIssues) }
    private val txtIssues by lazy { findViewById<TextView>(R.id.txtIssues) }
    private val txtToday by lazy { findViewById<TextView>(R.id.txtToday) }
    private val txtTodaySub by lazy { findViewById<TextView>(R.id.txtTodaySub) }
    private val txtPending by lazy { findViewById<TextView>(R.id.txtPending) }
    private val txtBeat by lazy { findViewById<TextView>(R.id.txtBeat) }
    private val txtQueue by lazy { findViewById<TextView>(R.id.txtQueue) }
    private val listRecent by lazy { findViewById<LinearLayout>(R.id.listRecent) }
    private val txtRecentEmpty by lazy { findViewById<TextView>(R.id.txtRecentEmpty) }
    private val txtFeedState by lazy { findViewById<TextView>(R.id.txtFeedState) }

    private val grpMode by lazy { findViewById<MaterialButtonToggleGroup>(R.id.grpMode) }
    private val grpDays by lazy { findViewById<MaterialButtonToggleGroup>(R.id.grpDays) }
    private val btnRefresh by lazy { findViewById<MaterialButton>(R.id.btnRefresh) }
    private val txtTxSummary by lazy { findViewById<TextView>(R.id.txtTxSummary) }
    private val listTx by lazy { findViewById<LinearLayout>(R.id.listTx) }
    private val txtTxEmpty by lazy { findViewById<TextView>(R.id.txtTxEmpty) }

    private val btnClearLog by lazy { findViewById<MaterialButton>(R.id.btnClearLog) }
    private val txtLogInfo by lazy { findViewById<TextView>(R.id.txtLogInfo) }
    private val listLog by lazy { findViewById<LinearLayout>(R.id.listLog) }
    private val txtLogEmpty by lazy { findViewById<TextView>(R.id.txtLogEmpty) }

    private val dotAccess by lazy { findViewById<View>(R.id.dotAccess) }
    private val txtAccess by lazy { findViewById<TextView>(R.id.txtAccess) }
    private val btnAccess by lazy { findViewById<View>(R.id.btnAccess) }
    private val dotBattery by lazy { findViewById<View>(R.id.dotBattery) }
    private val txtBattery by lazy { findViewById<TextView>(R.id.txtBattery) }
    private val btnBattery by lazy { findViewById<View>(R.id.btnBattery) }
    private val rowPost by lazy { findViewById<View>(R.id.rowPost) }
    private val dotPost by lazy { findViewById<View>(R.id.dotPost) }
    private val txtPost by lazy { findViewById<TextView>(R.id.txtPost) }
    private val btnPost by lazy { findViewById<View>(R.id.btnPost) }
    private val dotDnd by lazy { findViewById<View>(R.id.dotDnd) }
    private val txtDnd by lazy { findViewById<TextView>(R.id.txtDnd) }
    private val txtBrandTip by lazy { findViewById<TextView>(R.id.txtBrandTip) }
    private val swPayAlert by lazy { findViewById<MaterialSwitch>(R.id.swPayAlert) }
    private val rowBypass by lazy { findViewById<View>(R.id.rowBypass) }
    private val dotBypass by lazy { findViewById<View>(R.id.dotBypass) }
    private val txtBypass by lazy { findViewById<TextView>(R.id.txtBypass) }
    private val packagesBox by lazy { findViewById<LinearLayout>(R.id.packagesBox) }
    private val customPkg by lazy { findViewById<EditText>(R.id.customPkg) }
    private val btnTest by lazy { findViewById<MaterialButton>(R.id.btnTest) }
    private val txtTest by lazy { findViewById<TextView>(R.id.txtTest) }
    private val txtVerLatest by lazy { findViewById<TextView>(R.id.txtVerLatest) }
    private val btnCheckUpdate by lazy { findViewById<MaterialButton>(R.id.btnCheckUpdate) }
    private val txtDevice by lazy { findViewById<TextView>(R.id.txtDevice) }
    private val btnUnpair by lazy { findViewById<MaterialButton>(R.id.btnUnpair) }

    private val sheetUpdate by lazy { findViewById<View>(R.id.sheetUpdate) }
    private val txtSheetTitle by lazy { findViewById<TextView>(R.id.txtSheetTitle) }
    private val txtSheetSub by lazy { findViewById<TextView>(R.id.txtSheetSub) }
    private val progUpdate by lazy { findViewById<LinearProgressIndicator>(R.id.progUpdate) }
    private val txtSheetState by lazy { findViewById<TextView>(R.id.txtSheetState) }
    private val btnSheetUpdate by lazy { findViewById<MaterialButton>(R.id.btnSheetUpdate) }
    private val btnSheetLater by lazy { findViewById<MaterialButton>(R.id.btnSheetLater) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        tab = savedInstanceState?.getString(STATE_TAB) ?: TAB_HOME
        payMode = savedInstanceState?.getBoolean(STATE_PAY, true) ?: true

        findViewById<TextView>(R.id.txtPairVersion).text = "QRIS Notif · v${BuildConfig.VERSION_NAME}"
        findViewById<TextView>(R.id.txtVerNow).text = "Terpasang v${BuildConfig.VERSION_NAME}"

        // ── sambungkan ──
        inpCode.addTextChangedListener(CodeFormatter())
        inpCode.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE || action == EditorInfo.IME_ACTION_GO) { doPair(); true } else false
        }
        btnPair.setOnClickListener { doPair() }

        // ── menu ──
        nav.setOnItemSelectedListener { item -> showTab(tabOf(item.itemId)); true }
        nav.setOnItemReselectedListener { item ->
            if (tabOf(item.itemId) == TAB_HOME || tabOf(item.itemId) == TAB_TX) loadFeed(force = true)
        }
        findViewById<View>(R.id.pillStatus).setOnClickListener { selectTab(TAB_HOME) }

        // ── beranda ──
        btnStart.setOnClickListener { toggle() }
        findViewById<View>(R.id.btnFix).setOnClickListener { selectTab(TAB_SETTINGS) }
        findViewById<View>(R.id.btnSeeAll).setOnClickListener { selectTab(TAB_TX) }
        findViewById<View>(R.id.btnBannerUpdate).setOnClickListener { showSheet() }

        // ── transaksi ──
        grpMode.check(if (payMode) R.id.btnModePay else R.id.btnModeInv)
        grpMode.addOnButtonCheckedListener { _, id, checked ->
            if (checked) { payMode = id == R.id.btnModePay; renderTx() }
        }
        grpDays.check(when (prefs.feedDays) { 1 -> R.id.btnDays1; 30 -> R.id.btnDays30; else -> R.id.btnDays7 })
        grpDays.addOnButtonCheckedListener { _, id, checked ->
            if (checked) {
                prefs.feedDays = when (id) { R.id.btnDays1 -> 1; R.id.btnDays30 -> 30; else -> 7 }
                loadFeed(force = true)
            }
        }
        btnRefresh.setOnClickListener { loadFeed(force = true) }

        // ── notifikasi ──
        btnClearLog.setOnClickListener { clearLog() }

        // ── setelan ──
        btnAccess.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        btnBattery.setOnClickListener { askBattery() }
        btnPost.setOnClickListener { askPostNotifications() }
        findViewById<View>(R.id.btnAppSettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        swPayAlert.isChecked = prefs.payAlert
        swPayAlert.setOnCheckedChangeListener { _, on ->
            prefs.payAlert = on
            if (on) {
                askPostNotifications()
                if (hasListenerAccess()) Alerts.ensurePayChannel(this)
            }
            render()
        }
        findViewById<View>(R.id.btnBypass).setOnClickListener { openPayChannel() }
        btnTest.setOnClickListener { testSend() }
        findViewById<View>(R.id.btnAddPkg).setOnClickListener { addCustomPackage() }
        btnCheckUpdate.setOnClickListener { if (update != null) showSheet() else checkUpdate(manual = true) }
        btnUnpair.setOnClickListener { unpair() }

        // ── lembar pembaruan ──
        sheetUpdate.setOnClickListener { if (!updating) hideSheet() }
        btnSheetUpdate.setOnClickListener { startUpdate() }
        btnSheetLater.setOnClickListener { hideSheet() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    sheetUpdate.visibility == View.VISIBLE -> if (!updating) hideSheet()
                    prefs.paired && tab != TAB_HOME -> selectTab(TAB_HOME)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })

        buildPackageList()
        feed = prefs.feedCache.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        render()
        selectTab(tab)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab)
        outState.putBoolean(STATE_PAY, payMode)
    }

    override fun onResume() {
        super.onResume()
        Updater.listener = { msg, done -> onUpdateState(msg, done) }
        Updater.pendingConfirm?.let { Updater.pendingConfirm = null; runCatching { startActivity(it) } }
        getSharedPreferences("store", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(storeListener)
        if (prefs.payAlert && hasListenerAccess()) Alerts.ensurePayChannel(this)
        ui.post(ticker)
        if (prefs.paired && Store.queue(this).isNotEmpty()) Sender.kick(this)
        if (tab == TAB_NOTIF) renderLog()

        // Pembaruan: cek tiap aplikasi dibuka (dan paling jarang tiap 10 menit saat dipakai)
        if (installAfterPermission && Updater.canInstall(this)) {
            installAfterPermission = false
            startUpdate()
        } else if (!updating && (checkOnResume ||
                System.currentTimeMillis() - prefs.lastUpdateCheck > UPDATE_EVERY_MS)) {
            checkOnResume = false
            checkUpdate(manual = false)
        }
    }

    override fun onPause() {
        ui.removeCallbacks(ticker)
        Updater.listener = null
        getSharedPreferences("store", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(storeListener)
        super.onPause()
    }

    private fun handleIntent(i: Intent?) {
        when (i?.getStringExtra(EXTRA_TAB)) {
            TAB_HOME -> selectTab(TAB_HOME)
            TAB_TX -> selectTab(TAB_TX)
            TAB_NOTIF -> selectTab(TAB_NOTIF)
            TAB_SETTINGS -> selectTab(TAB_SETTINGS)
            TAB_UPDATE -> {
                selectTab(TAB_SETTINGS)
                if (update != null) showSheet() else { sheetShownFor = 0; checkUpdate(manual = false) }
            }
        }
        i?.removeExtra(EXTRA_TAB)
    }

    // ── menu ────────────────────────────────────────────────────────────
    private fun tabOf(itemId: Int) = when (itemId) {
        R.id.nav_tx -> TAB_TX
        R.id.nav_notif -> TAB_NOTIF
        R.id.nav_settings -> TAB_SETTINGS
        else -> TAB_HOME
    }

    private fun itemOf(t: String) = when (t) {
        TAB_TX -> R.id.nav_tx
        TAB_NOTIF -> R.id.nav_notif
        TAB_SETTINGS -> R.id.nav_settings
        else -> R.id.nav_home
    }

    /** Pindah menu dari kode (tombol "Lihat semua", "Perbaiki", tombol kembali). */
    private fun selectTab(t: String) {
        val id = itemOf(t)
        if (nav.selectedItemId != id) nav.selectedItemId = id else showTab(t)
    }

    /** Dipanggil oleh menu bawah. */
    private fun showTab(t: String) {
        tab = t
        pageHome.visibility = vis(t == TAB_HOME)
        pageTx.visibility = vis(t == TAB_TX)
        pageNotif.visibility = vis(t == TAB_NOTIF)
        pageSettings.visibility = vis(t == TAB_SETTINGS)
        when (t) {
            TAB_HOME, TAB_TX -> { renderFeed(); loadFeed() }
            TAB_NOTIF -> renderLog()
            TAB_SETTINGS -> render()
        }
    }

    // ── bantu ───────────────────────────────────────────────────────────
    private fun vis(show: Boolean) = if (show) View.VISIBLE else View.GONE

    private fun color(@ColorRes id: Int) = ContextCompat.getColor(this, id)

    private fun setDot(v: View, @ColorRes c: Int) {
        v.backgroundTintList = ColorStateList.valueOf(color(c))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun hasListenerAccess() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun batteryOk() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun postAllowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun mb(bytes: Long) = String.format(idLocale, "%.1f MB", bytes / 1_048_576.0)

    private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k)

    private fun JSONObject.flag(k: String): Boolean = when (val x = opt(k)) {
        is Boolean -> x
        is Number -> x.toInt() != 0
        else -> false
    }

    /** "21:44" (hari ini), "kemarin 21:44", "13 Des 21:44". */
    private fun whenText(ms: Long): String {
        if (ms <= 0) return "-"
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val now = Calendar.getInstance()
        val days = now.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR) +
            365 * (now.get(Calendar.YEAR) - c.get(Calendar.YEAR))
        return when (days) {
            0 -> fmtTime.format(Date(ms))
            1 -> "kemarin " + fmtTime.format(Date(ms))
            else -> fmtDay.format(Date(ms))
        }
    }

    private fun secToMs(o: JSONObject, k: String): Long = (o.optDouble(k, 0.0) * 1000).toLong()

    /** Waktu singkat untuk kotak kecil: "baru", "12 mnt", "3 jam", "2 hr". */
    private fun ago(ms: Long): String {
        val s = (System.currentTimeMillis() - ms) / 1000
        return when {
            s < 60 -> "baru"
            s < 3600 -> "${s / 60} mnt"
            s < 86_400 -> "${s / 3600} jam"
            else -> "${s / 86_400} hr"
        }
    }

    private fun daysLabel(d: Int) = if (d <= 1) "hari ini" else "$d hari terakhir"

    // ── render ──────────────────────────────────────────────────────────
    private fun render() {
        val isPaired = prefs.paired
        screenPair.visibility = vis(!isPaired)
        screenMain.visibility = vis(isPaired)
        if (!isPaired) {
            txtPairNote.text = if (prefs.revoked) {
                "HP ini dicabut dari dashboard atau bot, jadi notifikasi tidak dikirim. " +
                    "Notifikasi yang masuk tetap disimpan dan terkirim setelah tersambung lagi. " +
                    "Minta kode baru dengan /sambung di @varopay_bot, lalu masukkan di sini."
            } else {
                "Kode berlaku 10 menit dan hanya bisa dipakai sekali."
            }
            return
        }
        renderStatus()
        renderQueue()
        renderSettings()
        renderUpdate()
    }

    private fun renderStatus() {
        val access = hasListenerAccess()
        val battery = batteryOk()
        val post = postAllowed()
        val active = prefs.enabled && access && KeepAliveService.running
        val c = when {
            active -> R.color.ok
            prefs.enabled -> R.color.warn
            else -> R.color.text3
        }
        setDot(dotStatus, c)
        setDot(dotPill, c)
        txtPill.text = when {
            active -> "Aktif"
            prefs.enabled -> "Periksa"
            else -> "Mati"
        }
        txtTopSub.text = buildString {
            append(prefs.merchant.ifBlank { "VaroPay" })
            if (prefs.deviceName.isNotBlank()) append(" · ").append(prefs.deviceName)
        }
        txtStatus.text = when {
            active -> "Aktif"
            prefs.enabled && !access -> "Butuh akses"
            prefs.enabled -> "Belum berjalan"
            else -> "Tidak aktif"
        }
        txtStatusSub.text = when {
            active -> "Pembayaran yang masuk diteruskan otomatis, juga saat mode Jangan Ganggu."
            prefs.enabled && !access -> "Beri akses notifikasi supaya pembayaran terbaca."
            prefs.enabled -> "Tekan Berhenti lalu Mulai lagi bila status tidak berubah."
            else -> "Tekan Mulai untuk mulai meneruskan pembayaran."
        }
        btnStart.text = if (prefs.enabled) "Berhenti" else "Mulai"
        btnStart.backgroundTintList = ColorStateList.valueOf(color(if (prefs.enabled) R.color.surface2 else R.color.accent))
        btnStart.setTextColor(color(if (prefs.enabled) R.color.text else R.color.accent_ink))

        val issues = listOf(!access, !battery, Build.VERSION.SDK_INT >= 33 && !post).count { it }
        rowIssues.visibility = vis(issues > 0)
        setDot(dotIssues, if (!access) R.color.bad else R.color.warn)
        txtIssues.text = when {
            !access -> "Akses notifikasi belum diberikan"
            issues == 1 -> "1 pengaturan perlu dibereskan"
            else -> "$issues pengaturan perlu dibereskan"
        }
    }

    private fun renderQueue() {
        val q = Store.queue(this).size
        txtQueue.text = if (q == 0) "kosong" else "$q"
        txtQueue.setTextColor(color(if (q == 0) R.color.text else R.color.warn))
        val beat = prefs.lastBeat
        txtBeat.text = if (beat > 0) ago(beat) else "belum"
        txtLogInfo.text = "Notifikasi pembayaran yang ditangkap HP ini (50 terakhir). " +
            if (q == 0) "Semua sudah terkirim." else "$q menunggu dikirim."
    }

    private fun renderSettings() {
        val access = hasListenerAccess()
        val battery = batteryOk()
        val post = postAllowed()

        setDot(dotAccess, if (access) R.color.ok else R.color.bad)
        txtAccess.text = if (access) "Diberikan" else "Belum: pembayaran tidak terbaca"
        btnAccess.visibility = vis(!access)

        setDot(dotBattery, if (battery) R.color.ok else R.color.warn)
        txtBattery.text = if (battery) "Dimatikan" else "Masih aktif: notifikasi bisa telat"
        btnBattery.visibility = vis(!battery)

        rowPost.visibility = vis(Build.VERSION.SDK_INT >= 33)
        setDot(dotPost, if (post) R.color.ok else R.color.warn)
        txtPost.text = if (post) "Diizinkan" else "Belum: kabar uang masuk tidak tampil"
        btnPost.visibility = vis(!post)

        // Jangan Ganggu tidak menghalangi pembacaan: NotificationListener tetap menerima semuanya
        setDot(dotDnd, R.color.ok)
        txtDnd.text = if (Alerts.dndOn(this)) "Aktif · pembayaran tetap terbaca dan terkirim"
        else "Mati · aman dinyalakan kapan saja"

        txtBrandTip.text = brandTip()

        if (swPayAlert.isChecked != prefs.payAlert) swPayAlert.isChecked = prefs.payAlert
        rowBypass.visibility = vis(prefs.payAlert)
        val bypass = Alerts.payBypassesDnd(this)
        setDot(dotBypass, if (bypass) R.color.ok else R.color.warn)
        txtBypass.text = if (bypass) "Kabar uang masuk tetap berbunyi" else "Kabar uang masuk ikut senyap"

        txtDevice.text = buildString {
            append("Nama   ").append(prefs.deviceName.ifBlank { "-" }).append('\n')
            append("Toko   ").append(prefs.merchant.ifBlank { "-" }).append('\n')
            append("Server ").append(BuildConfig.SERVER_URL.removePrefix("https://"))
        }
    }

    private fun renderUpdate() {
        val u = update
        bannerUpdate.visibility = vis(u != null)
        if (u != null) {
            txtBannerTitle.text = "Versi ${u.name} tersedia"
            txtBannerSub.text = "Terpasang v${BuildConfig.VERSION_NAME} · ${mb(u.size)}"
        }
        txtVerLatest.text = when {
            u != null -> "Versi baru ${u.name} siap dipasang (${mb(u.size)})."
            prefs.lastUpdateCheck > 0 -> "Sudah versi terbaru · dicek ${whenText(prefs.lastUpdateCheck)}"
            else -> "Belum dicek."
        }
        if (!checkingUpdate) btnCheckUpdate.text = if (u != null) "Perbarui ke ${u.name}" else "Cek pembaruan"
    }

    // ── data transaksi ──────────────────────────────────────────────────
    private fun loadFeed(force: Boolean = false) {
        if (!prefs.paired || feedLoading) return
        if (!force && SystemClock.elapsedRealtime() - feedAt < 15_000) return
        feedLoading = true
        feedAt = SystemClock.elapsedRealtime()
        val days = prefs.feedDays
        if (force) {
            btnRefresh.isEnabled = false
            btnRefresh.text = "Memuat…"
        }
        thread(name = "feed") {
            val r = Api.feed(prefs.serverUrl, prefs.token, days)
            runOnUiThread {
                feedLoading = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnRefresh.isEnabled = true
                btnRefresh.text = "Muat ulang"
                val js = r.json
                when {
                    js != null -> {
                        feed = js
                        feedError = ""
                        feedOkAt = System.currentTimeMillis()
                        prefs.feedCache = js.toString()
                    }
                    r.code == 401 -> {
                        prefs.revoked = true
                        render()
                        return@runOnUiThread
                    }
                    r.code == -1 -> feedError = "Tidak bisa memuat, cek internet"
                    else -> feedError = "Server sibuk (HTTP ${r.code}), coba lagi"
                }
                renderFeed()
            }
        }
    }

    private fun renderFeed() {
        val f = feed
        val today = f?.optJSONObject("today")
        val count = today?.optInt("count") ?: 0
        txtToday.text = Alerts.money(today?.optLong("total") ?: 0L)
        txtTodaySub.text = when {
            f == null -> "Memuat data…"
            count == 0 -> "Belum ada pembayaran hari ini"
            else -> "$count pembayaran hari ini"
        }
        txtPending.text = (f?.optJSONObject("pending")?.optInt("count") ?: 0).toString()

        listRecent.removeAllViews()
        val pays = f?.optJSONArray("payments")
        val n = min(pays?.length() ?: 0, 5)
        for (i in 0 until n) listRecent.addView(payRow(listRecent, pays!!.getJSONObject(i)))
        txtRecentEmpty.visibility = vis(f != null && n == 0)
        if (f != null) txtRecentEmpty.text = "Belum ada pembayaran ${daysLabel(f.optInt("days", 7))}."

        txtFeedState.text = when {
            feedError.isNotEmpty() && feedOkAt > 0 -> "$feedError · data terakhir ${fmtTime.format(Date(feedOkAt))}"
            feedError.isNotEmpty() -> feedError
            feedOkAt > 0 -> "Diperbarui ${fmtTime.format(Date(feedOkAt))}"
            else -> ""
        }
        txtFeedState.setTextColor(color(if (feedError.isNotEmpty()) R.color.warn else R.color.text3))
        renderTx()
    }

    private fun renderTx() {
        val f = feed
        listTx.removeAllViews()
        if (f == null) {
            txtTxSummary.text = feedError.ifEmpty { "Memuat…" }
            txtTxEmpty.visibility = View.GONE
            return
        }
        val days = f.optInt("days", prefs.feedDays)
        val label = if (days <= 1) "Hari ini" else "$days hari"
        if (payMode) {
            val arr = f.optJSONArray("payments") ?: JSONArray()
            val period = f.optJSONObject("period")
            val cnt = period?.optInt("count") ?: arr.length()
            txtTxSummary.text = "$label · $cnt pembayaran · ${Alerts.money(period?.optLong("total") ?: 0L)}"
            for (i in 0 until arr.length()) listTx.addView(payRow(listTx, arr.getJSONObject(i)))
            txtTxEmpty.text = "Belum ada uang masuk ${daysLabel(days)}."
            txtTxEmpty.visibility = vis(arr.length() == 0)
        } else {
            val arr = f.optJSONArray("invoices") ?: JSONArray()
            var paid = 0
            for (i in 0 until arr.length()) if (arr.getJSONObject(i).str("status") == "paid") paid++
            txtTxSummary.text = "$label · ${arr.length()} tagihan · $paid lunas"
            for (i in 0 until arr.length()) listTx.addView(invRow(listTx, arr.getJSONObject(i)))
            txtTxEmpty.text = "Belum ada tagihan ${daysLabel(days)}."
            txtTxEmpty.visibility = vis(arr.length() == 0)
        }
        if (days != prefs.feedDays && feedLoading) txtTxSummary.text = "Memuat…"
    }

    private fun fillRow(v: View, amount: Long, state: String, @ColorRes c: Int, meta: String, ref: String, desc: String) {
        v.findViewById<TextView>(R.id.txAmount).text = Alerts.money(amount)
        setDot(v.findViewById(R.id.txDot), c)
        v.findViewById<TextView>(R.id.txState).apply { text = state; setTextColor(color(c)) }
        v.findViewById<TextView>(R.id.txMeta).text = meta
        v.findViewById<TextView>(R.id.txRef).text = ref
        v.findViewById<TextView>(R.id.txDesc).apply {
            text = desc
            visibility = vis(desc.isNotBlank())
        }
    }

    private fun payRow(parent: LinearLayout, o: JSONObject): View {
        val v = layoutInflater.inflate(R.layout.item_tx, parent, false)
        val matched = o.flag("matched")
        fillRow(v, o.optLong("amount"),
            if (matched) "Lunas" else "Tanpa tagihan", if (matched) R.color.ok else R.color.warn,
            "${Prefs.providerLabel(o.str("provider"))} · ${whenText(secToMs(o, "received_at"))}",
            o.str("ref"), o.str("description"))
        return v
    }

    private fun invRow(parent: LinearLayout, o: JSONObject): View {
        val v = layoutInflater.inflate(R.layout.item_tx, parent, false)
        val status = o.str("status")
        val (label, c) = when (status) {
            "paid" -> "Lunas" to R.color.ok
            "pending" -> "Menunggu" to R.color.warn
            "expired" -> "Kedaluwarsa" to R.color.text3
            "cancelled", "canceled" -> "Batal" to R.color.text3
            else -> status.ifBlank { "-" } to R.color.text3
        }
        val paidAt = secToMs(o, "paid_at")
        val meta = "Dibuat ${whenText(secToMs(o, "created_at"))}" +
            if (status == "paid" && paidAt > 0) " · dibayar ${fmtTime.format(Date(paidAt))}" else ""
        fillRow(v, o.optLong("amount"), label, c, meta, o.str("ref"), o.str("description"))
        return v
    }

    // ── notifikasi (log lokal) ──────────────────────────────────────────
    private fun renderLog() {
        val items = Store.log(this)
        listLog.removeAllViews()
        items.forEach { e -> listLog.addView(logRow(listLog, e)) }
        txtLogEmpty.visibility = vis(items.isEmpty())
        renderQueue()
    }

    private fun logRow(parent: LinearLayout, e: LogEntry): View {
        val v = layoutInflater.inflate(R.layout.item_log, parent, false)
        val (label, c) = when (e.status) {
            Store.SENT -> "terkirim" to R.color.ok
            Store.QUEUED -> "antre" to R.color.warn
            else -> "gagal" to R.color.bad
        }
        v.findViewById<TextView>(R.id.line1).text = "${fmtLog.format(Date(e.ts))} · ${Prefs.appLabel(e.pkg)}"
        setDot(v.findViewById(R.id.dot), c)
        v.findViewById<TextView>(R.id.state).apply { text = label; setTextColor(color(c)) }
        v.findViewById<TextView>(R.id.line2).text = e.snippet
        v.findViewById<TextView>(R.id.line3).apply {
            text = e.reason
            visibility = vis(e.reason.isNotBlank())
        }
        return v
    }

    private fun clearLog() {
        val now = SystemClock.elapsedRealtime()
        if (now - clearArmedAt > 4_000) {
            clearArmedAt = now
            btnClearLog.text = "Yakin? tekan lagi"
            btnClearLog.postDelayed({ if (!isDestroyed) btnClearLog.text = "Kosongkan" }, 4_000)
            return
        }
        clearArmedAt = 0L
        Store.clearLog(this)
        btnClearLog.text = "Kosongkan"
        renderLog()
    }

    // ── pembaruan ───────────────────────────────────────────────────────
    private fun checkUpdate(manual: Boolean) {
        if (checkingUpdate) return
        val now = SystemClock.elapsedRealtime()
        if (!manual && now - lastUpdateTry < 60_000) return
        lastUpdateTry = now
        checkingUpdate = true
        if (manual) {
            btnCheckUpdate.isEnabled = false
            btnCheckUpdate.text = "Memeriksa…"
        }
        val before = prefs.lastUpdateCheck
        thread(name = "cek-versi") {
            val info = Updater.check(applicationContext)
            val reached = prefs.lastUpdateCheck != before
            runOnUiThread {
                checkingUpdate = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnCheckUpdate.isEnabled = true
                if (reached) update = info
                renderUpdate()
                when {
                    info != null && sheetShownFor != info.code -> showSheet()
                    manual && !reached -> toast("Tidak bisa memeriksa pembaruan. Cek internet.")
                    manual -> toast("Sudah versi terbaru (v${BuildConfig.VERSION_NAME})")
                }
            }
        }
    }

    private fun showSheet() {
        val info = update ?: return
        sheetShownFor = info.code
        txtSheetTitle.text = "Versi ${info.name}"
        txtSheetSub.text = "Terpasang v${BuildConfig.VERSION_NAME} · ukuran ${mb(info.size)}.\n" +
            "Dipasang di atas versi sekarang: sambungan, antrean, dan setelan tetap ada. " +
            "Tidak perlu sambung ulang."
        if (!updating) {
            progUpdate.visibility = View.GONE
            txtSheetState.visibility = View.GONE
            btnSheetUpdate.isEnabled = true
            btnSheetLater.isEnabled = true
            btnSheetUpdate.text = "Perbarui sekarang"
        }
        sheetUpdate.visibility = View.VISIBLE
    }

    private fun hideSheet() {
        sheetUpdate.visibility = View.GONE
    }

    private fun setSheetState(msg: String, @ColorRes c: Int) {
        txtSheetState.visibility = View.VISIBLE
        txtSheetState.text = msg
        txtSheetState.setTextColor(color(c))
    }

    private fun startUpdate() {
        val info = update ?: return
        if (updating) return
        showSheet()
        if (!Updater.canInstall(this)) {
            installAfterPermission = true
            setSheetState("Sekali saja: aktifkan \"Izinkan dari sumber ini\" untuk QRIS Notif, " +
                "lalu kembali ke sini. Pembaruan lanjut otomatis.", R.color.warn)
            btnSheetUpdate.text = "Buka izin"
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }
            return
        }
        updating = true
        btnSheetUpdate.isEnabled = false
        btnSheetLater.isEnabled = false
        btnSheetUpdate.text = "Memperbarui…"
        progUpdate.setProgressCompat(0, false)
        progUpdate.visibility = View.VISIBLE
        setSheetState("Mengunduh…", R.color.text2)
        thread(name = "unduh-pembaruan") {
            try {
                val apk = Updater.download(applicationContext, info) { pct ->
                    runOnUiThread {
                        progUpdate.setProgressCompat(pct, true)
                        txtSheetState.text = "Mengunduh $pct% dari ${mb(info.size)}"
                    }
                }
                runOnUiThread { setSheetState("Asli dan utuh. Memasang…", R.color.text2) }
                Updater.install(applicationContext, apk)
            } catch (e: Exception) {
                val msg = if (e is UpdateError) e.message.orEmpty()
                else "Tidak bisa mengunduh. Cek internet lalu coba lagi."
                runOnUiThread { updateFailed(msg) }
            }
        }
    }

    private fun updateFailed(msg: String) {
        updating = false
        progUpdate.visibility = View.GONE
        btnSheetUpdate.isEnabled = true
        btnSheetLater.isEnabled = true
        btnSheetUpdate.text = "Coba lagi"
        setSheetState(msg, R.color.bad)
    }

    /** Kabar dari PackageInstaller (lewat UpdateReceiver). */
    private fun onUpdateState(msg: String, done: Boolean) {
        if (isFinishing || isDestroyed) return
        Updater.pendingConfirm?.let { Updater.pendingConfirm = null; runCatching { startActivity(it) } }
        if (sheetUpdate.visibility != View.VISIBLE && update != null) showSheet()
        val ok = msg.startsWith("Terpasang")
        if (done && !ok) updateFailed(msg) else setSheetState(msg, if (ok) R.color.ok else R.color.text2)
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
                toast("Tersambung ke ${r.merchant.ifBlank { "VaroPay" }}")
                if (prefs.enabled) runCatching { KeepAliveService.start(this) }
                if (Store.queue(this).isNotEmpty()) Sender.kick(this)
                render()
                selectTab(TAB_HOME)
                loadFeed(force = true)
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
        feed = null
        thread(name = "putuskan") { Api.unpair(prefs.serverUrl, token) }
        btnUnpair.text = "Putuskan HP ini"
        toast("HP diputuskan dari server")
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
            toast("Beri akses notifikasi dulu")
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            return
        }
        askPostNotifications()
        Alerts.ensurePayChannel(this)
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

    /** Buka setelan kanal "Pembayaran masuk" (aktifkan "Abaikan Jangan Ganggu"). */
    private fun openPayChannel() {
        Alerts.ensurePayChannel(this)
        val channel = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, Alerts.CH_PAY)
        runCatching { startActivity(channel) }.onFailure {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        toast("Aktifkan \"Abaikan Jangan Ganggu\", lalu kembali")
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
            val raw = s.toString().uppercase().filter { it in CODE_CHARS }.take(8)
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

        const val EXTRA_TAB = "tab"
        const val TAB_HOME = "home"
        const val TAB_TX = "tx"
        const val TAB_NOTIF = "notif"
        const val TAB_SETTINGS = "settings"
        const val TAB_UPDATE = "update"

        private const val STATE_TAB = "tab"
        private const val STATE_PAY = "pay"
        private const val FEED_EVERY_MS = 60_000L
        private const val UPDATE_EVERY_MS = 10 * 60_000L
    }
}
