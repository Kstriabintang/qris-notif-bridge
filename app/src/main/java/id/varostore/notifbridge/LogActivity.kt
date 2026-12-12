package id.varostore.notifbridge

import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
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
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = "Log notifikasi"
        empty = findViewById(R.id.empty)

        adapter = object : ArrayAdapter<LogEntry>(this, R.layout.item_log, R.id.line1) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent)
                val e = getItem(position)!!
                val icon = when (e.status) {
                    Store.SENT -> "✅ terkirim"
                    Store.QUEUED -> "⏳ antre"
                    else -> "❌ gagal"
                }
                val label = Prefs.DEFAULT_PACKAGES[e.pkg] ?: e.pkg
                v.findViewById<TextView>(R.id.line1).text = "${fmt.format(Date(e.ts))} · $label"
                v.findViewById<TextView>(R.id.line2).text = e.snippet
                v.findViewById<TextView>(R.id.line3).text =
                    if (e.reason.isBlank()) icon else "$icon — ${e.reason}"
                return v
            }
        }
        findViewById<ListView>(R.id.list).adapter = adapter
        findViewById<Button>(R.id.btnClear).setOnClickListener { Store.clearLog(this); load() }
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

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun load() {
        val items = Store.log(this)
        adapter.clear()
        adapter.addAll(items)
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }
}
