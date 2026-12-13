package id.varostore.notifbridge

import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/**
 * Huruf konsisten di semua HP.
 *
 * Sebagian HP (mis. vivo) mengganti huruf monospace TEBAL dengan huruf lain yang tampak
 * seperti tulisan tangan. Jadi semua teks memakai monospace biasa, dan teks yang
 * seharusnya tebal ditebalkan dari huruf yang sama (fake bold).
 */
object Ui {
    fun mono(v: View) {
        if (v is TextView) {
            val bold = (v.getTag(R.id.tag_bold) as? Boolean)
                ?: (v.typeface?.isBold == true).also { v.setTag(R.id.tag_bold, it) }
            if (v.typeface != Typeface.MONOSPACE) v.typeface = Typeface.MONOSPACE
            v.paint.isFakeBoldText = bold
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) mono(v.getChildAt(i))
    }

    /** Untuk menu bawah: label aktif ditandai warna, tanpa huruf tebal. */
    fun flat(v: View) {
        if (v is TextView) {
            if (v.typeface != Typeface.MONOSPACE) v.typeface = Typeface.MONOSPACE
            v.paint.isFakeBoldText = false
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) flat(v.getChildAt(i))
    }
}
