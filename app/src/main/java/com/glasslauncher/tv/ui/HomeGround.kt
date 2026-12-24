package com.glasslauncher.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File

/**
 * The picture behind Glassio's pages, left for Live TV (its own process), so its pages stand on the same one: small,
 * already blurred and darkened as [themeGround] draws it. Written as the home screen is left; none in Black and Light.
 */
object HomeGround {
    const val FILE = "glassio_ground.png"
    private const val W = 320
    private const val H = 180

    /** The home screen's pictures (HomeScreen). */
    @Volatile var pics: State<GlassPics>? = null
    /** The one written last. */
    private var written: Bitmap? = null

    /** The part of a [w]x[h] picture that fills the screen (left, top, right, bottom). Pure. */
    fun crop(w: Int, h: Int): IntArray {
        val k = maxOf(W / w.toFloat(), H / h.toFloat())
        val sw = (W / k).toInt().coerceIn(1, w)
        val sh = (H / k).toInt().coerceIn(1, h)
        return intArrayOf((w - sw) / 2, (h - sh) / 2, (w + sw) / 2, (h + sh) / 2)
    }

    /** From the main thread, as the home screen is left. */
    fun save(ctx: Context, theme: GlassioTheme) {
        val file = File(ctx.filesDir, FILE)
        // Live TV's pages are often read over it for long: always the soft one, whichever glass the theme draws.
        val pic = if (!theme.glass) null else pics?.value?.let { it.heavy ?: it.bmp }
        if (pic == null) {
            if (!theme.glass) file.delete()
            return
        }
        val src = runCatching { pic.asAndroidBitmap() }.getOrNull() ?: return
        if (src === written && file.exists()) return
        written = src
        Thread({
            runCatching {
                val soft = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
                val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
                val c = crop(soft.width, soft.height)
                Canvas(out).run {
                    drawBitmap(soft, Rect(c[0], c[1], c[2], c[3]), Rect(0, 0, W, H), Paint(Paint.FILTER_BITMAP_FLAG))
                    drawColor(Color.argb((GroundDim.of(pic, 0.58f) * 255).toInt(), 0, 0, 0))
                }
                val part = File(ctx.filesDir, "$FILE.part")
                part.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
                part.renameTo(file)
            }
        }, "home-ground").start()
    }
}
