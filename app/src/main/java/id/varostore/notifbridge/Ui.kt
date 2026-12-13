package id.varostore.notifbridge

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils

/**
 * Huruf + warna yang konsisten di semua HP.
 *
 * Huruf Inter dibundel di aplikasi (res/font), jadi HP yang memakai tema huruf sendiri
 * (mis. vivo) tetap menampilkan huruf yang sama. Teks tebal memakai Inter Bold asli.
 */
object Ui {
    private var regular: Typeface? = null
    private var semibold: Typeface? = null
    private var bold: Typeface? = null

    private fun load(ctx: Context) {
        if (regular != null) return
        regular = runCatching { ResourcesCompat.getFont(ctx, R.font.inter_regular) }.getOrNull()
        semibold = runCatching { ResourcesCompat.getFont(ctx, R.font.inter_semibold) }.getOrNull()
        bold = runCatching { ResourcesCompat.getFont(ctx, R.font.inter_bold) }.getOrNull()
    }

    fun regular(ctx: Context): Typeface { load(ctx); return regular ?: Typeface.SANS_SERIF }

    /** Inter di semua teks; teks yang ditandai tebal (textStyle bold) memakai Inter Bold. */
    fun font(v: View) {
        if (v is TextView) {
            val isBold = (v.getTag(R.id.tag_bold) as? Boolean)
                ?: (v.typeface?.isBold == true).also { v.setTag(R.id.tag_bold, it) }
            load(v.context)
            val tf = if (isBold) bold else regular
            if (tf != null && v.typeface != tf) v.typeface = tf
            v.paint.isFakeBoldText = false
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) font(v.getChildAt(i))
    }

    /** Untuk menu bawah: label aktif ditandai warna, huruf setengah tebal. */
    fun flat(v: View) {
        if (v is TextView) {
            load(v.context)
            semibold?.let { if (v.typeface != it) v.typeface = it }
            v.paint.isFakeBoldText = false
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) flat(v.getChildAt(i))
    }

    // ── warna merchant ──────────────────────────────────────────────────
    fun parse(hex: String?, fallback: Int): Int =
        runCatching { Color.parseColor(hex?.trim()) }.getOrDefault(fallback)

    /** Campur dengan putih (f 0..1): warna merchant yang terbaca di atas latar hitam. */
    fun light(c: Int, f: Float): Int = ColorUtils.blendARGB(c, Color.WHITE, f)

    fun dark(c: Int, f: Float): Int = ColorUtils.blendARGB(c, Color.BLACK, f)

    /** Avatar merchant: lingkaran polos berwarna merchant (ala Cash App). */
    fun avatar(c: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(c)
    }
}
