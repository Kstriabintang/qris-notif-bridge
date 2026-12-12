package id.varostore.notifbridge

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlin.concurrent.thread

/** Layar Setup: server, token, izin, paket yang dipantau, Mulai/Berhenti. */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var url: EditText
    private lateinit var token: EditText
    private lateinit var pingResult: TextView
    private lateinit var packagesBox: LinearLayout
    private lateinit var customPkg: EditText
    private lateinit var startBtn: Button
    private lateinit var queueInfo: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        status = findViewById(R.id.status)
        url = findViewById(R.id.serverUrl)
        token = findViewById(R.id.token)
        pingResult = findViewById(R.id.pingResult)
        packagesBox = findViewById(R.id.packagesBox)
        customPkg = findViewById(R.id.customPkg)
        startBtn = findViewById(R.id.btnStart)
        queueInfo = findViewById(R.id.queueInfo)

        url.setText(prefs.serverUrl)
        token.setText(prefs.token)

        findViewById<Button>(R.id.btnPing).setOnClickListener { testConnection() }
        findViewById<Button>(R.id.btnListener).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        findViewById<Button>(R.id.btnBattery).setOnClickListener { askBattery() }
        findViewById<Button>(R.id.btnAddPkg).setOnClickListener { addCustomPackage() }
        findViewById<Button>(R.id.btnLog).setOnClickListener {
            startActivity(Intent(this, LogActivity::class.java))
        }
        startBtn.setOnClickListener { toggle() }

        buildPackageList()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (Store.queue(this).isNotEmpty()) Sender.kick(this)
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    private fun save() {
        prefs.serverUrl = url.text.toString().ifBlank { Prefs.DEFAULT_URL }
        prefs.token = token.text.toString()
    }

    private fun hasListenerAccess() =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun refresh() {
        val access = hasListenerAccess()
        val active = prefs.enabled && access && KeepAliveService.running
        status.text = when {
            active -> "● Aktif"
            !access -> "○ Tidak aktif — akses notifikasi belum diberikan"
            prefs.enabled -> "○ Tidak aktif — tekan Mulai lagi"
            else -> "○ Tidak aktif"
        }
        status.setTextColor(ContextCompat.getColor(this, if (active) R.color.ok else R.color.bad))
        startBtn.text = if (prefs.enabled) "Berhenti" else "Mulai"
        val q = Store.queue(this).size
        queueInfo.text = if (q == 0) "Antrean kosong" else "Antrean: $q notifikasi menunggu dikirim"
    }

    private fun testConnection() {
        save()
        pingResult.text = "Menghubungi server…"
        val server = prefs.serverUrl
        thread {
            val (ok, msg) = Api.ping(server)
            runOnUiThread {
                pingResult.text = msg
                pingResult.setTextColor(ContextCompat.getColor(this, if (ok) R.color.ok else R.color.bad))
            }
        }
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "Optimasi baterai sudah dimatikan", Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        runCatching { startActivity(i) }.onFailure {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun toggle() {
        save()
        if (prefs.enabled) {
            KeepAliveService.stop(this)
            refresh()
            return
        }
        if (prefs.token.isBlank()) {
            Toast.makeText(this, "Isi token dulu", Toast.LENGTH_SHORT).show()
            token.requestFocus()
            return
        }
        if (!hasListenerAccess()) {
            Toast.makeText(this, "Beri akses notifikasi dulu", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        prefs.enabled = true
        KeepAliveService.start(this)
        NotificationListenerService.requestRebind(ComponentName(this, NotifListener::class.java))
        status.postDelayed({ refresh() }, 600)
    }

    // ── daftar paket ────────────────────────────────────────────────────
    private fun buildPackageList() {
        packagesBox.removeAllViews()
        val all = LinkedHashMap(Prefs.DEFAULT_PACKAGES)
        prefs.customPackages.sorted().forEach { all.putIfAbsent(it, it) }
        val checked = prefs.packages
        all.forEach { (pkg, label) ->
            packagesBox.addView(CheckBox(this).apply {
                text = if (label == pkg) pkg else "$label  ·  $pkg"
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
}
