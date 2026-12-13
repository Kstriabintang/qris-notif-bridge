package id.varostore.notifbridge

import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Layar Log: 50 notifikasi terakhir yang diproses aplikasi. */
class LogActivity : AppCompatActivity() {

    private lateinit var adapter: ArrayAdapter<LogEntry>
    private lateinit var empty: TextView
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale("id", "ID"))
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> runOnUiThread { load() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log)
        title = "Log notifikasi"
        empty = findViewById(R.id.empty)

        adapter = object : ArrayAdapter<LogEntry>(this, R.layout.item_log, R.id.line1) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                val e = getItem(position)!!
                val (label, color) = when (e.status) {
                    Store.SENT -> "terkirim" to R.color.ok
                    Store.QUEUED -> "antre" to R.color.warn
                    else -> "gagal" to R.color.bad
                }
                val c = ContextCompat.getColor(context, color)
                val app = Prefs.DEFAULT_PACKAGES[e.pkg]?.substringBefore(" (") ?: e.pkg
                v.findViewById<TextView>(R.id.line1).text = "${fmt.format(Date(e.ts))} · $app"
                v.findViewById<View>(R.id.dot).backgroundTintList = ColorStateList.valueOf(c)
                v.findViewById<TextView>(R.id.state).apply { text = label; setTextColor(c) }
                v.findViewById<TextView>(R.id.line2).text = e.snippet
                v.findViewById<TextView>(R.id.line3).apply {
                    text = e.reason
                    visibility = if (e.reason.isBlank()) View.GONE else View.VISIBLE
                }
                return v
            }
        }
        findViewById<ListView>(R.id.list).adapter = adapter
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnClear).setOnClickListener { Store.clearLog(this); load() }
    }

    override fun onStart() {
        super.onStart()
        getSharedPreferences("store", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(listener)
        load()
    }

    override fun onStop() {
        getSharedPreferences("store", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(listener)
        super.onStop()
    }

    private fun load() {
        val items = Store.log(this)
        adapter.clear()
        adapter.addAll(items)
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }
}
