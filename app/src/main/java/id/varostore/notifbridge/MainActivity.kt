package id.varostore.notifbridge

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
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
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
 * Layar utama. Satu hal penting per layar, teks sesedikit mungkin.
 *
 * - Belum tersambung: ketik kode sambung (tombol membuka @varopay_bot yang langsung memberi kode).
 * - Beranda: satu tombol besar AKTIF / MATI, uang masuk hari ini, transaksi terbaru.
 * - Transaksi: uang masuk / tagihan, hari ini / 7 hari / 30 hari. Ketuk baris untuk detail.
 * - Notifikasi: notifikasi yang ditangkap HP ini dan status kirimnya.
 * - Setelan: daftar singkat, nilai di kanan, ketuk untuk mengatur.
 * - Versi baru: lembar "Perbarui" muncul saat aplikasi dibuka.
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
    private var feedAt = 0L
    private var feedOkAt = 0L
    private var feedError = ""
    /** Daftar merchant di QRIS HP ini (dari feed terakhir), untuk pemilih di bar atas. */
    private var merchants: JSONArray? = null
    private var feedLoading = false
    private var update: UpdateInfo? = null
    private var updating = false
    private var checkingUpdate = false
    private var lastUpdateTry = 0L
    private var checkOnResume = true
    private var sheetShownFor = 0
    private var installAfterPermission = false
    private var startAfterAccess = false
    private var askedAccess = false
    private var unpairArmedAt = 0L
    private var clearArmedAt = 0L
    private var stopArmedAt = 0L
    private var testing = false
    private var glowAnim: ObjectAnimator? = null
    private lateinit var heroRing: GradientDrawable

    private val idLocale = Locale.US
    private val fmtTime = SimpleDateFormat("HH:mm", idLocale)
    private val fmtDay = SimpleDateFormat("MMM d, HH:mm", idLocale)

    // ── tampilan ────────────────────────────────────────────────────────
    private val screenPair by lazy { findViewById<View>(R.id.screenPair) }
    private val screenMain by lazy { findViewById<View>(R.id.screenMain) }
    private val inpCode by lazy { findViewById<EditText>(R.id.inpCode) }
    private val btnPair by lazy { findViewById<MaterialButton>(R.id.btnPair) }
    private val txtPairNote by lazy { findViewById<TextView>(R.id.txtPairNote) }
    private val txtPairResult by lazy { findViewById<TextView>(R.id.txtPairResult) }

    private val txtTopSub by lazy { findViewById<TextView>(R.id.txtTopSub) }
    private val txtTopTitle by lazy { findViewById<TextView>(R.id.txtTopTitle) }
    private val txtTopInitial by lazy { findViewById<TextView>(R.id.txtTopInitial) }
    private val icTopLogo by lazy { findViewById<ImageView>(R.id.icTopLogo) }
    private val icTopChevron by lazy { findViewById<ImageView>(R.id.icTopChevron) }
    private val txtTodayCap by lazy { findViewById<TextView>(R.id.txtTodayCap) }
    private val topAvatar by lazy { findViewById<View>(R.id.topAvatar) }
    private val sheetMerchant by lazy { findViewById<View>(R.id.sheetMerchant) }
    private val sheetMerchantCard by lazy { findViewById<View>(R.id.sheetMerchantCard) }
    private val listMerchants by lazy { findViewById<LinearLayout>(R.id.listMerchants) }
    private val dotPill by lazy { findViewById<View>(R.id.dotPill) }
    private val txtPill by lazy { findViewById<TextView>(R.id.txtPill) }
    private val nav by lazy { findViewById<BottomNavigationView>(R.id.nav) }
    private val pageHome by lazy { findViewById<View>(R.id.pageHome) }
    private val pageTx by lazy { findViewById<View>(R.id.pageTx) }
    private val pageNotif by lazy { findViewById<View>(R.id.pageNotif) }
    private val pageSettings by lazy { findViewById<View>(R.id.pageSettings) }

    private val bannerUpdate by lazy { findViewById<View>(R.id.bannerUpdate) }
    private val txtBannerTitle by lazy { findViewById<TextView>(R.id.txtBannerTitle) }
    private val heroGlow by lazy { findViewById<View>(R.id.heroGlow) }
    private val heroBtn by lazy { findViewById<View>(R.id.heroBtn) }
    private val txtHero by lazy { findViewById<TextView>(R.id.txtHero) }
    private val txtHeroSub by lazy { findViewById<TextView>(R.id.txtHeroSub) }
    private val txtCaption by lazy { findViewById<TextView>(R.id.txtCaption) }
    private val btnFix by lazy { findViewById<MaterialButton>(R.id.btnFix) }
    private val txtQueueWarn by lazy { findViewById<TextView>(R.id.txtQueueWarn) }
    private val txtToday by lazy { findViewById<TextView>(R.id.txtToday) }
    private val txtTodayCount by lazy { findViewById<TextView>(R.id.txtTodayCount) }
    private val txtPendingLine by lazy { findViewById<TextView>(R.id.txtPendingLine) }
    private val listRecent by lazy { findViewById<LinearLayout>(R.id.listRecent) }
    private val txtRecentEmpty by lazy { findViewById<TextView>(R.id.txtRecentEmpty) }
    private val txtFeedState by lazy { findViewById<TextView>(R.id.txtFeedState) }

    private val grpMode by lazy { findViewById<MaterialButtonToggleGroup>(R.id.grpMode) }
    private val grpDays by lazy { findViewById<MaterialButtonToggleGroup>(R.id.grpDays) }
    private val txtTxTotal by lazy { findViewById<TextView>(R.id.txtTxTotal) }
    private val txtTxCount by lazy { findViewById<TextView>(R.id.txtTxCount) }
    private val listTx by lazy { findViewById<LinearLayout>(R.id.listTx) }
    private val txtTxEmpty by lazy { findViewById<TextView>(R.id.txtTxEmpty) }

    private val dotLog by lazy { findViewById<View>(R.id.dotLog) }
    private val txtLogInfo by lazy { findViewById<TextView>(R.id.txtLogInfo) }
    private val btnClearLog by lazy { findViewById<MaterialButton>(R.id.btnClearLog) }
    private val listLog by lazy { findViewById<LinearLayout>(R.id.listLog) }
    private val txtLogEmpty by lazy { findViewById<TextView>(R.id.txtLogEmpty) }

    private val txtAccessVal by lazy { findViewById<TextView>(R.id.txtAccessVal) }
    private val txtBatteryVal by lazy { findViewById<TextView>(R.id.txtBatteryVal) }
    private val rowPost by lazy { findViewById<View>(R.id.rowPost) }
    private val linePost by lazy { findViewById<View>(R.id.linePost) }
    private val txtPostVal by lazy { findViewById<TextView>(R.id.txtPostVal) }
    private val txtTipsVal by lazy { findViewById<TextView>(R.id.txtTipsVal) }
    private val txtBrandTip by lazy { findViewById<TextView>(R.id.txtBrandTip) }
    private val swPayAlert by lazy { findViewById<MaterialSwitch>(R.id.swPayAlert) }
    private val rowBypass by lazy { findViewById<View>(R.id.rowBypass) }
    private val lineBypass by lazy { findViewById<View>(R.id.lineBypass) }
    private val txtBypassVal by lazy { findViewById<TextView>(R.id.txtBypassVal) }
    private val swSound by lazy { findViewById<MaterialSwitch>(R.id.swSound) }
    private val packagesBox by lazy { findViewById<LinearLayout>(R.id.packagesBox) }
    private val boxAddPkg by lazy { findViewById<View>(R.id.boxAddPkg) }
    private val customPkg by lazy { findViewById<EditText>(R.id.customPkg) }
    private val recentApps by lazy { findViewById<LinearLayout>(R.id.recentApps) }
    private val txtRecentCap by lazy { findViewById<TextView>(R.id.txtRecentCap) }
    private val txtTestVal by lazy { findViewById<TextView>(R.id.txtTestVal) }
    private val txtVerVal by lazy { findViewById<TextView>(R.id.txtVerVal) }
    private val txtDeviceVal by lazy { findViewById<TextView>(R.id.txtDeviceVal) }
    private val txtUnpair by lazy { findViewById<TextView>(R.id.txtUnpair) }

    private val sheetUpdate by lazy { findViewById<View>(R.id.sheetUpdate) }
    private val txtSheetTitle by lazy { findViewById<TextView>(R.id.txtSheetTitle) }
    private val txtSheetSub by lazy { findViewById<TextView>(R.id.txtSheetSub) }
    private val progUpdate by lazy { findViewById<LinearProgressIndicator>(R.id.progUpdate) }
    private val txtSheetState by lazy { findViewById<TextView>(R.id.txtSheetState) }
    private val btnSheetUpdate by lazy { findViewById<MaterialButton>(R.id.btnSheetUpdate) }
    private val btnSheetLater by lazy { findViewById<MaterialButton>(R.id.btnSheetLater) }

    /** Ketuk = bunyi "tok" halus + getar ringan, lalu aksinya. */
    private fun View.tap(block: () -> Unit) = setOnClickListener { Sfx.tap(it); block() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        Sfx.init(this)
        tab = savedInstanceState?.getString(STATE_TAB) ?: TAB_HOME
        payMode = savedInstanceState?.getBoolean(STATE_PAY, true) ?: true
        heroRing = heroBtn.background.mutate() as GradientDrawable

        findViewById<TextView>(R.id.txtPairVersion).text = "QRIS Notif v${BuildConfig.VERSION_NAME}"
        findViewById<TextView>(R.id.txtVerTitle).text = "Version ${BuildConfig.VERSION_NAME}"
        findViewById<TextView>(R.id.txtTipsTitle).text =
            "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} tips"

        // ── sambungkan ──
        inpCode.addTextChangedListener(CodeFormatter())
        inpCode.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE || action == EditorInfo.IME_ACTION_GO) { doPair(); true } else false
        }
        btnPair.tap { doPair() }
        findViewById<View>(R.id.btnOpenBot).tap { openBot() }

        // ── menu ──
        nav.setOnItemSelectedListener { item ->
            Sfx.tap(nav)
            showTab(tabOf(item.itemId))
            nav.post { Ui.flat(nav) }
            true
        }
        nav.setOnItemReselectedListener { item ->
            if (tabOf(item.itemId) == TAB_HOME || tabOf(item.itemId) == TAB_TX) loadFeed(force = true)
        }
        findViewById<View>(R.id.pillStatus).tap { selectTab(TAB_HOME) }

        // ── beranda ──
        heroBtn.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            heroTap()
        }
        btnFix.tap { fixTopIssue() }
        findViewById<View>(R.id.btnSeeAll).tap { selectTab(TAB_TX) }
        findViewById<View>(R.id.btnBannerUpdate).tap { showSheet() }

        // ── transaksi ──
        grpMode.check(if (payMode) R.id.btnModePay else R.id.btnModeInv)
        grpMode.addOnButtonCheckedListener { g, id, checked ->
            if (checked) { Sfx.tap(g); payMode = id == R.id.btnModePay; renderTx() }
        }
        grpDays.check(when (prefs.feedDays) { 1 -> R.id.btnDays1; 30 -> R.id.btnDays30; else -> R.id.btnDays7 })
        grpDays.addOnButtonCheckedListener { g, id, checked ->
            if (checked) {
                Sfx.tap(g)
                prefs.feedDays = when (id) { R.id.btnDays1 -> 1; R.id.btnDays30 -> 30; else -> 7 }
                loadFeed(force = true)
            }
        }

        // ── notifikasi ──
        btnClearLog.tap { clearLog() }

        // ── setelan ──
        findViewById<View>(R.id.rowAccess).tap { openListenerSettings() }
        findViewById<View>(R.id.rowBattery).tap { askBattery() }
        rowPost.tap { openAppNotificationSettings() }
        findViewById<View>(R.id.rowTips).tap {
            val show = txtBrandTip.visibility != View.VISIBLE
            txtBrandTip.text = brandTip()
            txtBrandTip.visibility = vis(show)
            findViewById<View>(R.id.btnBrandOpen).visibility = vis(show)
            txtTipsVal.text = if (show) "Close" else "View"
        }
        findViewById<View>(R.id.btnBrandOpen).tap { openAutostart() }
        swPayAlert.isChecked = prefs.payAlert
        swPayAlert.setOnCheckedChangeListener { v, on ->
            prefs.payAlert = on
            Sfx.tap(v)
            if (on) {
                askPostNotifications()
                if (hasListenerAccess()) Alerts.ensurePayChannel(this)
            }
            render()
        }
        rowBypass.tap { openPayChannel() }
        swSound.isChecked = prefs.sound
        swSound.setOnCheckedChangeListener { v, on ->
            prefs.sound = on
            if (on) Sfx.tap(v)
        }
        findViewById<View>(R.id.rowAddPkg).tap {
            val show = boxAddPkg.visibility != View.VISIBLE
            if (show) renderRecentApps()
            boxAddPkg.visibility = vis(show)
        }
        findViewById<View>(R.id.btnAddPkg).tap { addCustomPackage() }
        findViewById<View>(R.id.rowTest).tap { testSend() }
        findViewById<View>(R.id.rowVersion).tap {
            if (update != null) showSheet() else checkUpdate(manual = true)
        }
        findViewById<View>(R.id.rowUnpair).tap { unpair() }

        // ── pemilih merchant ──
        findViewById<View>(R.id.btnMerchant).setOnClickListener {
            if ((merchants?.length() ?: 0) > 1) { Sfx.tap(it); showMerchantSheet() }
        }
        sheetMerchant.setOnClickListener { hideMerchantSheet() }
        icTopChevron.imageTintList = ColorStateList.valueOf(color(R.color.text2))

        // ── lembar pembaruan ──
        sheetUpdate.setOnClickListener { if (!updating) hideSheet() }
        btnSheetUpdate.tap { startUpdate() }
        btnSheetLater.tap { hideSheet() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    sheetMerchant.visibility == View.VISIBLE -> hideMerchantSheet()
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
        merchants = feed?.optJSONArray("merchants")
        Ui.font(findViewById(android.R.id.content))
        nav.post { Ui.flat(nav) }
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
        if (prefs.paired && Store.queue(this).isNotEmpty()) Sender.kick(this)

        // Status Aktif tapi layanan dimatikan sistem (mis. pengatur daya vivo): hidupkan lagi
        // otomatis, tidak perlu menekan tombol.
        if (prefs.enabled && prefs.paired && hasListenerAccess() && !KeepAliveService.running) {
            runCatching { KeepAliveService.start(this) }
            heroBtn.postDelayed({ if (!isDestroyed) render() }, 600)
        }

        // Baru kembali dari layar akses notifikasi: langsung nyalakan, atau bantu bila tidak bisa
        val asked = askedAccess
        askedAccess = false
        if (startAfterAccess && hasListenerAccess()) {
            startAfterAccess = false
            if (!prefs.enabled) start()
        } else if (asked && !hasListenerAccess()) {
            accessHelp()
        }
        ui.post(ticker)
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
        glow(false)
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
            TAB_UPDATE -> if (update != null) showSheet() else { sheetShownFor = 0; checkUpdate(manual = false) }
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

    private fun selectTab(t: String) {
        val id = itemOf(t)
        if (nav.selectedItemId != id) nav.selectedItemId = id else showTab(t)
    }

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

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun color(@ColorRes id: Int) = ContextCompat.getColor(this, id)

    private fun setDot(v: View, @ColorRes c: Int) {
        v.backgroundTintList = ColorStateList.valueOf(color(c))
    }

    private fun setVal(t: TextView, text: String, @ColorRes c: Int) {
        t.text = text
        t.setTextColor(color(c))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun hasListenerAccess() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun batteryOk() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun postAllowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Masalah paling penting yang harus dibereskan dulu (satu saja ditampilkan). */
    private fun topIssue(): Int = when {
        !hasListenerAccess() -> ISSUE_ACCESS
        !batteryOk() -> ISSUE_BATTERY
        !postAllowed() -> ISSUE_POST
        Oem.needsAutostart && !prefs.autostartSeen -> ISSUE_AUTOSTART
        else -> 0
    }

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
            1 -> "Yesterday " + fmtTime.format(Date(ms))
            else -> fmtDay.format(Date(ms))
        }
    }

    private fun secToMs(o: JSONObject, k: String): Long = (o.optDouble(k, 0.0) * 1000).toLong()

    /** Warna merchant (#RRGGBB dari server). */
    private fun mColor(m: JSONObject?): Int = Ui.parse(m?.str("color"), color(R.color.violet))

    private fun colorOfName(name: String): Int {
        val list = merchants ?: return color(R.color.violet)
        for (i in 0 until list.length()) {
            val m = list.getJSONObject(i)
            if (m.str("name") == name) return mColor(m)
        }
        return color(R.color.violet)
    }

    /** "NotNot777 · ShopeePay · 21:44": nama merchant berwarna (server mengisi "project"
     *  saat yang tampil lebih dari satu merchant). */
    private fun metaOf(o: JSONObject, rest: String): CharSequence {
        val name = o.str("project")
        if (name.isBlank()) return rest
        return SpannableStringBuilder()
            .append(name, ForegroundColorSpan(Ui.light(colorOfName(name), 0.45f)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            .append(" · ").append(rest)
    }

    // ── render ──────────────────────────────────────────────────────────
    private fun render() {
        val isPaired = prefs.paired
        screenPair.visibility = vis(!isPaired)
        screenMain.visibility = vis(isPaired)
        if (!isPaired) {
            glow(false)
            txtPairNote.text = if (prefs.revoked) "This phone was removed. Get a new code from @varopay_bot"
            else "Enter the code from @varopay_bot"
            return
        }
        renderTop()
        renderHero()
        renderQueue()
        renderSettings()
        renderUpdate()
    }

    private fun renderHero() {
        val access = hasListenerAccess()
        val active = prefs.enabled && access && KeepAliveService.running
        val armed = SystemClock.elapsedRealtime() - stopArmedAt < STOP_ARM_MS
        val c = when {
            active -> R.color.ok
            prefs.enabled -> R.color.warn
            else -> R.color.text3
        }
        heroRing.setStroke(dp(3), color(c))
        setDot(dotPill, c)
        txtPill.text = when {
            active -> "On"
            prefs.enabled -> "Check"
            else -> "Off"
        }
        txtHero.text = when {
            active -> "ON"
            prefs.enabled -> "CHECK"
            else -> "OFF"
        }
        txtHero.setTextColor(color(if (active) R.color.ok else if (prefs.enabled) R.color.warn else R.color.text))
        txtHeroSub.text = when {
            armed -> "tap again"
            active -> "running"
            !access -> "tap to allow"
            prefs.enabled -> "tap to resume"
            else -> "tap to start"
        }
        txtCaption.text = when {
            armed -> "Tap once more to stop"
            active -> "Payments are forwarded automatically"
            !access -> "Allow notification access first"
            prefs.enabled -> "Service stopped. Tap the button to resume"
            else -> "Payments are not being forwarded"
        }
        txtCaption.setTextColor(color(if (armed) R.color.warn else R.color.text2))
        glow(active)

        val issue = topIssue()
        btnFix.visibility = vis(issue != 0)
        btnFix.text = when (issue) {
            ISSUE_ACCESS -> "Allow notification access"
            ISSUE_BATTERY -> "Turn off battery optimization"
            ISSUE_POST -> "Allow notifications"
            ISSUE_AUTOSTART -> "Allow autostart"
            else -> ""
        }
    }

    /** Lingkaran lembut yang "bernapas" di belakang tombol saat aktif. */
    private fun glow(on: Boolean) {
        if (!on) {
            glowAnim?.cancel()
            glowAnim = null
            heroGlow.alpha = 0f
            return
        }
        if (glowAnim != null) return
        glowAnim = ObjectAnimator.ofPropertyValuesHolder(
            heroGlow,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.84f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.84f, 1f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.9f, 0.2f),
        ).apply {
            duration = 1_800
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun renderQueue() {
        val q = Store.queue(this).size
        txtQueueWarn.visibility = vis(q > 0)
        txtQueueWarn.text = "$q payments waiting to send"
        setDot(dotLog, if (q == 0) R.color.ok else R.color.warn)
        txtLogInfo.text = if (q == 0) "All sent" else "$q waiting"
    }

    private fun renderSettings() {
        val access = hasListenerAccess()
        if (access) setVal(txtAccessVal, "On", R.color.ok) else setVal(txtAccessVal, "Allow", R.color.accent)
        if (batteryOk()) setVal(txtBatteryVal, "Off", R.color.ok) else setVal(txtBatteryVal, "Turn off", R.color.accent)
        val showPost = Build.VERSION.SDK_INT >= 33
        rowPost.visibility = vis(showPost)
        linePost.visibility = vis(showPost)
        if (postAllowed()) setVal(txtPostVal, "On", R.color.ok) else setVal(txtPostVal, "Allow", R.color.accent)

        if (swPayAlert.isChecked != prefs.payAlert) swPayAlert.isChecked = prefs.payAlert
        if (swSound.isChecked != prefs.sound) swSound.isChecked = prefs.sound
        val canBypass = prefs.payAlert && Build.VERSION.SDK_INT >= 26   // diatur per kanal notifikasi
        rowBypass.visibility = vis(canBypass)
        lineBypass.visibility = vis(canBypass)
        if (Alerts.payBypassesDnd(this)) setVal(txtBypassVal, "On", R.color.ok)
        else setVal(txtBypassVal, "Set up", R.color.accent)

        txtDeviceVal.text = prefs.deviceName.ifBlank { "-" }
        val armed = SystemClock.elapsedRealtime() - unpairArmedAt < 4_000
        txtUnpair.text = if (armed) "Tap again to disconnect" else "Disconnect this phone"
    }

    private fun renderUpdate() {
        val u = update
        bannerUpdate.visibility = vis(u != null)
        if (u != null) txtBannerTitle.text = "Version ${u.name} available"
        when {
            checkingUpdate -> setVal(txtVerVal, "Checking", R.color.text2)
            u != null -> setVal(txtVerVal, "Update", R.color.accent)
            prefs.lastUpdateCheck > 0 -> setVal(txtVerVal, "Latest", R.color.ok)
            else -> setVal(txtVerVal, "Check", R.color.accent)
        }
    }

    // ── data transaksi ──────────────────────────────────────────────────
    private fun loadFeed(force: Boolean = false) {
        if (!prefs.paired || feedLoading) return
        if (!force && SystemClock.elapsedRealtime() - feedAt < 15_000) return
        feedLoading = true
        feedAt = SystemClock.elapsedRealtime()
        val days = prefs.feedDays
        val project = prefs.project
        thread(name = "feed") {
            val r = Api.feed(prefs.serverUrl, prefs.token, days, project)
            runOnUiThread {
                feedLoading = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (project != prefs.project) {   // merchant diganti saat memuat: ambil ulang
                    loadFeed(force = true)
                    return@runOnUiThread
                }
                val js = r.json
                when {
                    js != null -> {
                        feed = js
                        feedError = ""
                        merchants = js.optJSONArray("merchants")
                        // merchant yang dipilih sudah tidak ada / bukan milik HP ini: kembali ke semua
                        if (js.has("project") && js.optInt("project") != prefs.project) prefs.project = js.optInt("project")
                        renderTop()
                        // Nama QRIS yang dipantau HP ini (bisa bertambah, mis. "Toko A + Toko B")
                        js.optString("merchant").takeIf { it.isNotBlank() && it != prefs.merchant }?.let {
                            prefs.merchant = it
                            render()
                        }
                        feedOkAt = System.currentTimeMillis()
                        prefs.feedCache = js.toString()
                    }
                    r.code == 401 -> {
                        prefs.revoked = true
                        render()
                        return@runOnUiThread
                    }
                    else -> feedError = if (r.code == -1) "Offline" else "Server busy"
                }
                renderFeed()
            }
        }
    }

    // ── merchant: bar atas + lembar pilih merchant ──────────────────────
    private fun qrisLine(m: JSONObject): String =
        listOf(m.str("qris"), Prefs.providerLabel(m.str("provider"))).filter { it.isNotBlank() }.joinToString(" · ")

    private fun selectedMerchant(): JSONObject? {
        val list = merchants ?: return null
        if (list.length() == 1) return list.getJSONObject(0)
        for (i in 0 until list.length()) {
            val m = list.getJSONObject(i)
            if (m.optInt("id") == prefs.project) return m
        }
        return null
    }

    private fun renderTop() {
        val n = merchants?.length() ?: 0
        val sel = selectedMerchant()
        val device = prefs.deviceName.ifBlank { "This phone" }
        when {
            sel != null -> {
                txtTopTitle.text = sel.str("name")
                txtTopSub.text = qrisLine(sel).ifBlank { device }
            }
            n > 1 -> {
                txtTopTitle.text = "All merchants"
                txtTopSub.text = "$n merchants · $device"
            }
            else -> {
                txtTopTitle.text = "VaroPay"
                txtTopSub.text = listOf(prefs.merchant, prefs.deviceName).filter { it.isNotBlank() }.joinToString(" · ")
            }
        }
        val initial = sel?.str("name")?.trim()?.firstOrNull()?.uppercaseChar()
        txtTopInitial.text = initial?.toString().orEmpty()
        txtTopInitial.visibility = vis(initial != null)
        icTopLogo.visibility = vis(initial == null)
        icTopChevron.visibility = vis(n > 1)
        txtTodayCap.text = if (sel != null && n > 1) "Today · ${sel.str("name")}" else "Today"
        if (sel != null) topAvatar.background = Ui.avatar(mColor(sel))
        else topAvatar.setBackgroundResource(R.drawable.bg_logo)
        Ui.font(txtTopTitle)
        Ui.font(txtTodayCap)
        Ui.font(txtTopInitial)
    }

    private fun showMerchantSheet() {
        val list = merchants ?: return
        listMerchants.removeAllViews()
        var all = 0L
        for (i in 0 until list.length()) all += list.getJSONObject(i).optJSONObject("today")?.optLong("total") ?: 0L
        listMerchants.addView(merchantRow(0, "All merchants", "${list.length()} merchants combined", all, null))
        for (i in 0 until list.length()) {
            val m = list.getJSONObject(i)
            listMerchants.addView(merchantRow(m.optInt("id"), m.str("name"), qrisLine(m),
                m.optJSONObject("today")?.optLong("total") ?: 0L, mColor(m)))
        }
        sheetMerchant.animate().cancel()
        sheetMerchantCard.animate().cancel()
        sheetMerchant.alpha = 0f
        sheetMerchant.visibility = View.VISIBLE
        sheetMerchantCard.translationY = dp(360).toFloat()
        sheetMerchant.animate().alpha(1f).setDuration(170).start()
        sheetMerchantCard.animate().translationY(0f).setDuration(280)
            .setInterpolator(DecelerateInterpolator(2.2f)).start()
    }

    private fun hideMerchantSheet() {
        if (sheetMerchant.visibility != View.VISIBLE) return
        sheetMerchantCard.animate().translationY(sheetMerchantCard.height.toFloat()).setDuration(200).start()
        sheetMerchant.animate().alpha(0f).setDuration(200).withEndAction {
            sheetMerchant.visibility = View.GONE
            sheetMerchant.alpha = 1f
        }.start()
    }

    /** mc = warna merchant (null = baris "All merchants"). */
    private fun merchantRow(id: Int, name: String, meta: String, today: Long, mc: Int?): View {
        val v = layoutInflater.inflate(R.layout.item_merchant, listMerchants, false)
        val chosen = id == prefs.project
        v.setBackgroundResource(if (chosen) R.drawable.bg_card_sel else R.drawable.bg_card)
        v.findViewById<TextView>(R.id.mName).text = name
        v.findViewById<TextView>(R.id.mMeta).text = meta
        v.findViewById<TextView>(R.id.mToday).text = Alerts.money(today)
        val ini = v.findViewById<TextView>(R.id.mInitial)
        if (mc != null) {
            ini.text = name.trim().take(1).uppercase()
            (ini.parent as View).background = Ui.avatar(mc)
        } else {
            ini.visibility = View.GONE
            v.findViewById<View>(R.id.mIcon).visibility = View.VISIBLE
        }
        v.findViewById<ImageView>(R.id.mCheck).apply {
            imageTintList = ColorStateList.valueOf(color(R.color.accent))
            visibility = if (chosen) View.VISIBLE else View.INVISIBLE
        }
        v.tap { pickMerchant(id) }
        Ui.font(v)
        return v
    }

    private fun pickMerchant(id: Int) {
        hideMerchantSheet()
        if (id == prefs.project) return
        prefs.project = id
        prefs.feedCache = ""
        feed = null                 // jangan tampilkan angka merchant lain sambil memuat
        feedError = ""
        renderTop()
        renderFeed()
        loadFeed(force = true)
    }

    private fun renderFeed() {
        val f = feed
        val today = f?.optJSONObject("today")
        txtToday.text = Alerts.money(today?.optLong("total") ?: 0L)
        txtTodayCount.text = (today?.optInt("count") ?: 0).toString()
        val pending = f?.optJSONObject("pending")?.optInt("count") ?: 0
        txtPendingLine.visibility = vis(pending > 0)
        txtPendingLine.text = "$pending invoices awaiting payment"

        listRecent.removeAllViews()
        val pays = f?.optJSONArray("payments")
        val n = min(pays?.length() ?: 0, 5)
        for (i in 0 until n) listRecent.addView(payRow(listRecent, pays!!.getJSONObject(i)))
        txtRecentEmpty.visibility = vis(f != null && n == 0)

        txtFeedState.visibility = vis(feedError.isNotEmpty())
        txtFeedState.text = if (feedOkAt > 0) "$feedError · as of ${fmtTime.format(Date(feedOkAt))}" else feedError
        renderTx()
    }

    private fun renderTx() {
        val f = feed
        listTx.removeAllViews()
        if (f == null) {
            txtTxTotal.text = if (feedError.isNotEmpty()) feedError else "Loading"
            txtTxCount.text = ""
            txtTxEmpty.visibility = View.GONE
            return
        }
        if (payMode) {
            val arr = f.optJSONArray("payments") ?: JSONArray()
            val period = f.optJSONObject("period")
            txtTxTotal.text = Alerts.money(period?.optLong("total") ?: 0L)
            txtTxCount.text = "${period?.optInt("count") ?: arr.length()} payments"
            for (i in 0 until arr.length()) listTx.addView(payRow(listTx, arr.getJSONObject(i)))
            txtTxEmpty.text = "No money in yet"
            txtTxEmpty.visibility = vis(arr.length() == 0)
        } else {
            val arr = f.optJSONArray("invoices") ?: JSONArray()
            var paid = 0
            var paidSum = 0L
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.str("status") == "paid") { paid++; paidSum += o.optLong("amount") }
            }
            txtTxTotal.text = Alerts.money(paidSum)
            txtTxCount.text = "$paid of ${arr.length()} paid"
            for (i in 0 until arr.length()) listTx.addView(invRow(listTx, arr.getJSONObject(i)))
            txtTxEmpty.text = "No invoices yet"
            txtTxEmpty.visibility = vis(arr.length() == 0)
        }
    }

    /** Isi satu baris; ketuk baris untuk membuka / menutup detail. */
    private fun fillRow(v: View, amount: Long, state: String, @ColorRes c: Int, meta: CharSequence, detail: String) {
        v.findViewById<TextView>(R.id.txAmount).text = Alerts.money(amount)
        setDot(v.findViewById(R.id.txDot), c)
        v.findViewById<TextView>(R.id.txState).apply { text = state; setTextColor(color(c)) }
        v.findViewById<TextView>(R.id.txMeta).text = meta
        val d = v.findViewById<TextView>(R.id.txDetail)
        d.text = detail
        v.tap { if (detail.isNotBlank()) d.visibility = vis(d.visibility != View.VISIBLE) }
        Ui.font(v)
    }

    private fun payRow(parent: LinearLayout, o: JSONObject): View {
        val v = layoutInflater.inflate(R.layout.item_tx, parent, false)
        val matched = o.flag("matched")
        val detail = listOf(
            o.str("ref").takeIf { it.isNotBlank() }?.let { "Ref    $it" },
            o.str("description").takeIf { it.isNotBlank() },
            if (!matched) "Did not match any invoice" else null,
        ).filterNotNull().joinToString("\n")
        fillRow(v, o.optLong("amount"),
            if (matched) "Paid" else "Unmatched", if (matched) R.color.ok else R.color.warn,
            metaOf(o, "${Prefs.providerLabel(o.str("provider"))} · ${whenText(secToMs(o, "received_at"))}"), detail)
        return v
    }

    private fun invRow(parent: LinearLayout, o: JSONObject): View {
        val v = layoutInflater.inflate(R.layout.item_tx, parent, false)
        val status = o.str("status")
        val (label, c) = when (status) {
            "paid" -> "Paid" to R.color.ok
            "pending" -> "Pending" to R.color.warn
            "expired" -> "Expired" to R.color.text3
            "cancelled", "canceled" -> "Cancelled" to R.color.text3
            else -> status.ifBlank { "-" } to R.color.text3
        }
        val paidAt = secToMs(o, "paid_at")
        val detail = listOf(
            o.str("ref").takeIf { it.isNotBlank() }?.let { "Ref    $it" },
            if (status == "paid" && paidAt > 0) "Paid ${whenText(paidAt)}" else null,
            o.str("description").takeIf { it.isNotBlank() },
        ).filterNotNull().joinToString("\n")
        fillRow(v, o.optLong("amount"), label, c, metaOf(o, whenText(secToMs(o, "created_at"))), detail)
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
            Store.SENT -> "sent" to R.color.ok
            Store.QUEUED -> "queued" to R.color.warn
            else -> "failed" to R.color.bad
        }
        v.findViewById<TextView>(R.id.line1).text = "${Prefs.appLabel(e.pkg)} · ${whenText(e.ts)}"
        setDot(v.findViewById(R.id.dot), c)
        v.findViewById<TextView>(R.id.state).apply { text = label; setTextColor(color(c)) }
        v.findViewById<TextView>(R.id.line2).text = e.snippet
        val d = v.findViewById<TextView>(R.id.line3)
        d.text = listOf(e.snippet, e.reason).filter { it.isNotBlank() }.joinToString("\n\n")
        v.tap { d.visibility = vis(d.visibility != View.VISIBLE) }
        Ui.font(v)
        return v
    }

    private fun clearLog() {
        val now = SystemClock.elapsedRealtime()
        if (now - clearArmedAt > 4_000) {
            clearArmedAt = now
            btnClearLog.text = "Sure?"
            btnClearLog.postDelayed({ if (!isDestroyed) btnClearLog.text = "Clear" }, 4_000)
            return
        }
        clearArmedAt = 0L
        Store.clearLog(this)
        btnClearLog.text = "Clear"
        renderLog()
    }

    // ── tombol utama ────────────────────────────────────────────────────
    private fun heroTap() {
        val now = SystemClock.elapsedRealtime()
        when {
            !hasListenerAccess() -> {
                Sfx.tap(this)
                startAfterAccess = true
                openListenerSettings()
            }
            !prefs.enabled -> start()
            !KeepAliveService.running -> {
                runCatching { KeepAliveService.start(this) }
                Sfx.on(this)
                heroBtn.postDelayed({ if (!isDestroyed) render() }, 600)
            }
            now - stopArmedAt > STOP_ARM_MS -> {
                Sfx.tap(this)
                stopArmedAt = now
                render()
                ui.postDelayed({ if (!isDestroyed) render() }, STOP_ARM_MS + 100)
            }
            else -> {
                stopArmedAt = 0L
                KeepAliveService.stop(this)
                Sfx.off(this)
                render()
            }
        }
    }

    private fun start() {
        askPostNotifications()
        Alerts.ensurePayChannel(this)
        prefs.lastPosted = System.currentTimeMillis()   // pembayaran sebelum dinyalakan tidak ikut dikirim
        prefs.enabled = true
        KeepAliveService.start(this)
        NotificationListenerService.requestRebind(ComponentName(this, NotifListener::class.java))
        Sfx.on(this)
        heroBtn.postDelayed({ if (!isDestroyed) render() }, 600)
    }

    private fun fixTopIssue() {
        when (topIssue()) {
            ISSUE_ACCESS -> {
                startAfterAccess = true
                openListenerSettings()
            }
            ISSUE_BATTERY -> askBattery()
            ISSUE_POST -> openAppNotificationSettings()
            ISSUE_AUTOSTART -> openAutostart()
        }
    }

    // ── pembaruan ───────────────────────────────────────────────────────
    private fun checkUpdate(manual: Boolean) {
        if (checkingUpdate) return
        val now = SystemClock.elapsedRealtime()
        if (!manual && now - lastUpdateTry < 60_000) return
        lastUpdateTry = now
        checkingUpdate = true
        renderUpdate()
        val before = prefs.lastUpdateCheck
        thread(name = "cek-versi") {
            val info = Updater.check(applicationContext)
            val reached = prefs.lastUpdateCheck != before
            runOnUiThread {
                checkingUpdate = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (reached) update = info
                renderUpdate()
                when {
                    info != null && sheetShownFor != info.code -> showSheet()
                    manual && !reached -> toast("Couldn't check. Check your connection")
                    manual -> toast("You're on the latest version")
                }
            }
        }
    }

    private fun showSheet() {
        val info = update ?: return
        sheetShownFor = info.code
        txtSheetTitle.text = "Version ${info.name}"
        txtSheetSub.text = "${mb(info.size)} · your connection stays intact"
        if (!updating) {
            progUpdate.visibility = View.GONE
            txtSheetState.visibility = View.GONE
            btnSheetUpdate.isEnabled = true
            btnSheetLater.isEnabled = true
            btnSheetUpdate.text = "Update"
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
            setSheetState("One time only: allow installs for QRIS Notif, then come back", R.color.warn)
            btnSheetUpdate.text = "Open settings"
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }
            return
        }
        updating = true
        btnSheetUpdate.isEnabled = false
        btnSheetLater.isEnabled = false
        btnSheetUpdate.text = "Updating"
        progUpdate.setProgressCompat(0, false)
        progUpdate.visibility = View.VISIBLE
        setSheetState("Downloading", R.color.text2)
        thread(name = "unduh-pembaruan") {
            try {
                val apk = Updater.download(applicationContext, info) { pct ->
                    runOnUiThread {
                        progUpdate.setProgressCompat(pct, true)
                        txtSheetState.text = "Downloading $pct%"
                    }
                }
                runOnUiThread { setSheetState("Installing", R.color.text2) }
                Updater.install(applicationContext, apk)
            } catch (e: Exception) {
                val msg = if (e is UpdateError) e.message.orEmpty() else "Download failed. Check your connection"
                runOnUiThread { updateFailed(msg) }
            }
        }
    }

    private fun updateFailed(msg: String) {
        updating = false
        progUpdate.visibility = View.GONE
        btnSheetUpdate.isEnabled = true
        btnSheetLater.isEnabled = true
        btnSheetUpdate.text = "Try again"
        setSheetState(msg, R.color.bad)
    }

    /** Kabar dari PackageInstaller (lewat UpdateReceiver). */
    private fun onUpdateState(msg: String, done: Boolean) {
        if (isFinishing || isDestroyed) return
        Updater.pendingConfirm?.let { Updater.pendingConfirm = null; runCatching { startActivity(it) } }
        if (sheetUpdate.visibility != View.VISIBLE && update != null) showSheet()
        val ok = msg.startsWith("Installed")
        if (ok) Sfx.done(this)
        if (done && !ok) updateFailed(msg) else setSheetState(msg, if (ok) R.color.ok else R.color.text2)
    }

    // ── sambungkan / putuskan ───────────────────────────────────────────
    private fun openBot() {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/varopay_bot?start=sambung")))
        }.onFailure { toast("Telegram is not installed") }
    }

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
            showPairResult("8-letter code, e.g. ABCD-EFGH", R.color.bad)
            return
        }
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(inpCode.windowToken, 0)
        btnPair.isEnabled = false
        btnPair.text = "Connecting"
        txtPairResult.visibility = View.GONE
        val name = deviceLabel()
        val model = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}".trim()
        thread(name = "sambung") {
            val r = Api.pair(prefs.serverUrl, code, name, model)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                btnPair.isEnabled = true
                btnPair.text = "Connect"
                if (!r.ok) {
                    showPairResult(r.error.replaceFirstChar { it.uppercase() }, R.color.bad)
                    return@runOnUiThread
                }
                prefs.token = r.token
                prefs.revoked = false
                prefs.deviceName = r.device.ifBlank { name }
                prefs.merchant = r.merchant
                inpCode.setText("")
                Sfx.done(this)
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
            renderSettings()
            ui.postDelayed({ if (!isDestroyed) renderSettings() }, 4_100)
            return
        }
        unpairArmedAt = 0L
        val token = prefs.token
        KeepAliveService.stop(this)
        prefs.unpair()
        feed = null
        thread(name = "putuskan") { Api.unpair(prefs.serverUrl, token) }
        Sfx.off(this)
        render()
    }

    // ── tes ─────────────────────────────────────────────────────────────
    private fun testSend() {
        if (testing) return
        testing = true
        setVal(txtTestVal, "...", R.color.text2)
        thread(name = "tes") {
            val t0 = SystemClock.elapsedRealtime()
            val code = Heartbeat.send(applicationContext, "test", force = true)
            val ms = SystemClock.elapsedRealtime() - t0
            runOnUiThread {
                testing = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (code) {
                    200 -> { setVal(txtTestVal, "$ms ms", R.color.ok); Sfx.done(this) }
                    401 -> { setVal(txtTestVal, "Removed", R.color.bad); toast("This phone was removed. Connect again") }
                    -1 -> { setVal(txtTestVal, "Offline", R.color.bad); toast("Can't reach the server") }
                    else -> setVal(txtTestVal, "HTTP $code", R.color.warn)
                }
                render()
            }
        }
    }

    // ── izin ────────────────────────────────────────────────────────────
    private fun askPostNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !postAllowed()) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    /** Langsung ke tombol akses notifikasi milik aplikasi ini (Android 11+), atau ke daftarnya. */
    private fun openListenerSettings() {
        askedAccess = true
        if (Build.VERSION.SDK_INT >= 30) {
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(this, NotifListener::class.java).flattenToString())
            if (runCatching { startActivity(detail) }.isSuccess) return
        }
        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            .onSuccess { toast("Choose QRIS Notif, then turn it on") }
            .onFailure { accessHelp() }      // sebagian HP RAM kecil tidak punya layar ini
    }

    /**
     * Akses notifikasi belum menyala setelah layar izinnya dibuka.
     * - Android 13+: aplikasi dari luar Play Store diblokir "Restricted setting" sampai pemilik
     *   memilih "Allow restricted settings" di info aplikasi.
     * - Android 10 ke bawah dengan RAM sangat kecil: sistem tidak mendukung pembaca notifikasi.
     */
    private fun accessHelp() {
        val lowRam = Build.VERSION.SDK_INT <= 29 &&
            getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        val d = MaterialAlertDialogBuilder(this)
        when {
            lowRam -> d.setTitle("Not supported on this phone")
                .setMessage("This phone runs a light version of Android that does not let apps read notifications. Please use another phone.")
                .setPositiveButton("OK", null)
            Build.VERSION.SDK_INT >= 33 -> d.setTitle("Switch blocked by Android?")
                .setMessage("If you saw \"Restricted setting\" or the switch is grey:\n\n" +
                    "1. Tap App info below\n" +
                    "2. Tap the three dots at the top right\n" +
                    "3. Choose \"Allow restricted settings\"\n" +
                    "4. Come back and allow notification access again")
                .setPositiveButton("App info") { _, _ -> openAppInfo() }
                .setNegativeButton("Try again") { _, _ -> startAfterAccess = !prefs.enabled; openListenerSettings() }
            else -> return
        }
        d.show()
    }

    private fun openAppInfo() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    /** Halaman "Autostart" / daya latar belakang bawaan merek HP; bila tidak ada, info aplikasi. */
    private fun openAutostart() {
        prefs.autostartSeen = true
        if (!Oem.openAutostart(this)) openAppInfo()
        Toast.makeText(this, brandTip(), Toast.LENGTH_LONG).show()
    }

    private fun openAppNotificationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }.onFailure { openAppInfo() }
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        if (batteryOk()) {
            openAppInfo()
            return
        }
        val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        runCatching { startActivity(i) }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                .onFailure { openAppInfo() }
        }
    }

    /** Setelan kanal "Pembayaran masuk": aktifkan "Abaikan Jangan Ganggu". */
    private fun openPayChannel() {
        Alerts.ensurePayChannel(this)
        val channel = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, Alerts.CH_PAY)
        runCatching { startActivity(channel) }.onFailure { openAppNotificationSettings() }
        toast("Turn on \"Override Do Not Disturb\"")
    }

    /** Pengaturan tambahan yang sering mematikan aplikasi latar belakang, per merek HP. */
    private fun brandTip(): String {
        val m = Build.MANUFACTURER.lowercase()
        return when {
            "xiaomi" in m || "redmi" in m || "poco" in m ->
                "App info → Autostart: on\nBattery saver → No restrictions\nLock the app in Recents"
            "oppo" in m || "realme" in m || "oneplus" in m ->
                "App info → Battery usage:\nallow background activity and auto launch\nLock the app in Recents"
            "vivo" in m || "iqoo" in m ->
                "App info → Battery:\nallow high background power use\nTurn on Autostart"
            "samsung" in m ->
                "App info → Battery → Unrestricted\nMake sure it is not in Sleeping apps"
            "huawei" in m || "honor" in m ->
                "Battery → App launch → QRIS Notif:\nturn off Manage automatically, enable all three"
            "infinix" in m || "tecno" in m || "itel" in m ->
                "App info → Battery: remove restrictions\nPhone Master: allow Autostart"
            else ->
                "App info → Battery → Unrestricted\nAllow running in the background"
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
                text = if (label == pkg) appName(pkg) else label
                typeface = Ui.regular(context)
                textSize = 14f
                setTextColor(color(R.color.text))
                isChecked = pkg in checked
                setOnCheckedChangeListener { v, on ->
                    Sfx.tap(v)
                    prefs.packages = if (on) prefs.packages + pkg else prefs.packages - pkg
                }
            })
        }
    }

    /** Nama aplikasi di HP (mis. "Shopee"), atau nama paketnya bila tidak terbaca. */
    private fun appName(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: Prefs.appLabel(pkg)

    /** Aplikasi yang baru memberi notifikasi tapi belum dipantau: ketuk untuk memantau. */
    private fun renderRecentApps() {
        recentApps.removeAllViews()
        val watched = prefs.packages
        val items = prefs.recentApps().filter { it.first !in watched && it.first != packageName }
        txtRecentCap.text = if (items.isEmpty())
            "Nothing yet. Let the payment app send a notification, then come back here."
        else "Recently notified, tick to watch"
        items.forEach { (pkg, ts) ->
            recentApps.addView(MaterialCheckBox(this).apply {
                text = "${appName(pkg)}  ·  ${whenText(ts)}"
                typeface = Ui.regular(context)
                textSize = 14f
                setTextColor(color(R.color.text))
                setOnCheckedChangeListener { v, on ->
                    if (!on) return@setOnCheckedChangeListener
                    Sfx.tap(v)
                    if (pkg !in Prefs.DEFAULT_PACKAGES) prefs.customPackages = prefs.customPackages + pkg
                    prefs.packages = prefs.packages + pkg
                    buildPackageList()
                    renderRecentApps()
                    toast("Watching ${appName(pkg)}")
                }
            })
        }
    }

    private fun addCustomPackage() {
        val pkg = customPkg.text.toString().trim()
        if (!Regex("^[a-zA-Z][\\w]*(\\.[a-zA-Z_][\\w]*)+$").matches(pkg)) {
            toast("Example: com.example.app")
            return
        }
        prefs.customPackages = prefs.customPackages + pkg
        prefs.packages = prefs.packages + pkg
        customPkg.setText("")
        boxAddPkg.visibility = View.GONE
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
        private const val STOP_ARM_MS = 3_000L
        private const val ISSUE_ACCESS = 1
        private const val ISSUE_BATTERY = 2
        private const val ISSUE_POST = 3
        private const val ISSUE_AUTOSTART = 4
    }
}
