package com.glasslauncher.tv.live

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

/**
 * Live TV's cards, sheets and menus in the glass looks: Home's blurred picture through them, the one the pages stand on
 * (the video itself can't be blurred: it goes straight to the screen). In every other look and design, the plain colour.
 */
internal object LiveGlass {
    private var paint: Paint? = null
    private var of: Bitmap? = null
    private var style = ""
    private val put = Matrix()

    /** A card of [r], round by [rr], in [plain]'s colour; glass over it when the look is one, as see-through as [plain] is faded in. */
    @JvmStatic
    fun card(c: Canvas, r: RectF, rr: Float, plain: Paint) {
        c.drawRoundRect(r, rr, rr, plain)
        if (plain.color and 0x00FFFFFF == LiveTheme.tile and 0x00FFFFFF && !LiveTheme.clear()) return      // the one selected: its own colour
        val pic = LiveTheme.groundPicture() ?: return
        over(c, r, rr, pic, LiveTheme.glassStyle, plain.alpha)
    }

    /** [pic], the screen's size, seen through [r]. */
    fun over(c: Canvas, r: RectF, rr: Float, pic: Bitmap, look: String, alpha: Int) {
        val p = paint ?: Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).also { paint = it }
        if (of !== pic || style != look) {
            of = pic
            style = look
            val m = Resources.getSystem().displayMetrics
            put.setScale(m.widthPixels / pic.width.toFloat(), m.heightPixels / pic.height.toFloat())
            p.shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { it.setLocalMatrix(put) }
            // Lifted off the page it's on; kept dark enough for grey words.
            val lift = if (look == "clear") 26f else if (look == "liquid") 18f else 12f
            val k = if (look.startsWith("water")) 0.9f else 0.8f
            p.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, lift, 0f, k, 0f, 0f, lift, 0f, 0f, k, 0f, lift, 0f, 0f, 0f, 1f, 0f)))
        }
        // A card is near solid in its own colour (0xE6 and up): that's all of it, not a fade.
        p.alpha = if (alpha >= 0xE0) 255 else alpha
        c.drawRoundRect(r, rr, rr, p)
    }
}
