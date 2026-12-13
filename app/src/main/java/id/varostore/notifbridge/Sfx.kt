package id.varostore.notifbridge

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.view.HapticFeedbackConstants
import android.view.View
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Suara ketuk halus di dalam aplikasi. Bunyinya dibuat oleh aplikasi sendiri (gelombang
 * sinus pendek yang cepat meredup), jadi tidak ada file suara dari luar.
 *
 * Diam bila HP dalam mode senyap / getar, atau bila "Suara ketuk" dimatikan di Setelan.
 */
object Sfx {
    private const val RATE = 44_100
    private const val TAP = 0
    private const val ON = 1
    private const val OFF = 2
    private const val DONE = 3

    private var pool: SoundPool? = null
    private val ids = IntArray(4)

    fun init(ctx: Context) {
        if (pool != null) return
        val app = ctx.applicationContext
        val p = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build())
            .build()
        pool = p
        thread(name = "sfx") {
            val dir = File(app.cacheDir, "sfx").apply { mkdirs() }
            val sounds: List<Pair<Int, () -> FloatArray>> = listOf(
                TAP to { tapWave() },
                ON to { blipWave(1318.5, 1760.0) },
                OFF to { blipWave(1760.0, 1318.5) },
                DONE to { chimeWave() },
            )
            for ((i, make) in sounds) {
                val f = File(dir, "v1_$i.wav")
                if (!f.exists()) writeWav(f, make())
                ids[i] = p.load(f.path, 1)
            }
        }
    }

    fun tap(v: View) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        play(v.context, TAP, 0.55f)
    }

    fun tap(ctx: Context) = play(ctx, TAP, 0.55f)
    fun on(ctx: Context) = play(ctx, ON, 0.6f)
    fun off(ctx: Context) = play(ctx, OFF, 0.5f)
    fun done(ctx: Context) = play(ctx, DONE, 0.6f)

    private fun play(ctx: Context, i: Int, vol: Float) {
        val p = pool ?: return
        if (ids[i] == 0 || !Prefs(ctx).sound) return
        val am = ctx.getSystemService(AudioManager::class.java)
        if (am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        p.play(ids[i], vol, vol, 1, 0, 1f)
    }

    // ── bunyi ───────────────────────────────────────────────────────────
    /** Ketuk: "tok" kecil, 30 ms. */
    private fun tapWave(): FloatArray = render(0.030) { t ->
        val env = (1 - exp(-t / 0.0007)) * exp(-t / 0.0055)
        (sin(2 * PI * 1900 * t) + 0.35 * sin(2 * PI * 2850 * t) + 0.4 * sin(2 * PI * 620 * t)) * env * 0.16
    }

    /** Dua ketukan naik / turun (nyala / mati). */
    private fun blipWave(f1: Double, f2: Double): FloatArray = render(0.16) { t ->
        fun blip(f: Double, at: Double): Double {
            val x = t - at
            if (x < 0) return 0.0
            return sin(2 * PI * f * x) * (1 - exp(-x / 0.001)) * exp(-x / 0.022)
        }
        (blip(f1, 0.0) + blip(f2, 0.06)) * 0.16
    }

    /** Berhasil: denting dua nada lembut. */
    private fun chimeWave(): FloatArray = render(0.55) { t ->
        fun bell(f: Double, at: Double): Double {
            val x = t - at
            if (x < 0) return 0.0
            val env = (1 - exp(-x / 0.002)) * exp(-x / 0.14)
            return (sin(2 * PI * f * x) + 0.18 * sin(2 * PI * f * 2 * x)) * env
        }
        (bell(1046.5, 0.0) + bell(1568.0, 0.09)) * 0.13
    }

    private fun render(seconds: Double, f: (Double) -> Double): FloatArray {
        val n = (seconds * RATE).toInt()
        return FloatArray(n) { i ->
            val t = i.toDouble() / RATE
            val fade = if (i > n - 220) (n - i) / 220.0 else 1.0   // ujung tanpa letupan
            (f(t) * fade).toFloat()
        }
    }

    private fun writeWav(file: File, s: FloatArray) {
        val b = ByteBuffer.allocate(44 + s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1.toShort()).putShort(1.toShort())
        b.putInt(RATE).putInt(RATE * 2).putShort(2.toShort()).putShort(16.toShort())
        b.put("data".toByteArray()).putInt(s.size * 2)
        for (x in s) b.putShort((x.coerceIn(-1f, 1f) * 32_767).toInt().toShort())
        file.writeBytes(b.array())
    }
}
