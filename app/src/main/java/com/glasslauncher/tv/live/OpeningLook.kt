package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

/**
 * How Live TV and on demand look as they open: the picture over the whole screen, running into its own colour where the
 * words stand; the title's lettering at the lower left, filling up from the left, shrinking where it stands once the
 * video is there. LiveOpening and VodOverlay say what and when.
 */
internal class OpeningLook {
    private val image = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint()
    private val hide = Paint().also { it.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val white = PorterDuffColorFilter(-1, PorterDuff.Mode.SRC_IN)
    private val to = RectF()
    private var titlePaint = TextPaint()
    private var titleOf = ""
    private var title: StaticLayout? = null

    /** How full the lettering is. */
    @JvmField var full = 0f

    /** The screen's size or the lettering changed. */
    fun restyle() {
        titleOf = ""
        title = null
    }

    /** It never goes back, and goes on a little by itself: a slow answer doesn't look like a stop. */
    fun fill(reach: Float, here: Boolean, dt: Float) {
        full = if (Spring.still) maxOf(full, reach)
            else if (reach > full) minOf(reach, full + (reach - full) * minOf(1f, dt * (if (here) 16f else 4f)) + dt * 0.02f)
            else minOf(maxOf(full, 0.92f), full + dt * 0.01f)
    }

    /** The picture filling the screen, what's over cut off evenly, and the shades into `g`; `light`: more of it left clear. */
    fun picture(c: Canvas, b: Bitmap, g: Int, w: Float, h: Float, alpha: Float, light: Boolean = false) {
        val z = maxOf(w / b.width, h / b.height)
        to.set((w - b.width * z) / 2, (h - b.height * z) / 2, (w + b.width * z) / 2, (h + b.height * z) / 2)
        image.colorFilter = null
        image.alpha = Math.round(255 * alpha)
        c.drawBitmap(b, null, to, image)
        val rgb = g and 0x00FFFFFF
        fun a(v: Float) = (Math.round(255 * v) shl 24) or rgb
        if (light) {
            shade.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(a(0.2f), a(0.24f), a(0.66f), a(0.94f)), floatArrayOf(0f, 0.38f, 0.74f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, shade)
            shade.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(a(0.88f), a(0.66f), a(0f)), floatArrayOf(0f, 0.3f, 0.62f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, shade)
            return
        }
        shade.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(a(0.18f), a(0.2f), a(0.9f), a(1f)), floatArrayOf(0f, 0.34f, 0.82f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, shade)
        shade.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(a(0.82f), a(0.5f), a(0f)), floatArrayOf(0f, 0.38f, 0.72f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, shade)
    }

    /** Behind the words once they're over the video. */
    fun under(c: Canvas, a: Float, w: Float, h: Float) {
        if (a <= 0.004f) return
        shade.shader = LinearGradient(0f, 0.45f * h, 0f, h, 0, Math.round(222 * a) shl 24, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0.45f * h, w, h, shade)
    }

    /** The lettering with its lower left corner at (x, bottom): the logo, else (nothing yet while it's `coming`) `name` in at most two lines. Returns its top. */
    fun lettering(c: Canvas, logo: Bitmap?, dark: Boolean, logoIn: Float, name: String, coming: Boolean, x: Float, bottom: Float, scale: Float, k: Float): Float {
        if (logo != null && logo.width > 0 && logo.height > 0) {
            val own = inked(logo)
            val z = minOf(LOGO_W * k / own.width(), LOGO_H * k / own.height()) * scale
            to.set(x, bottom - own.height() * z, x + own.width() * z, bottom)
            image.colorFilter = if (dark) white else null
            image.alpha = Math.round(255 * FAINT * logoIn)
            if (full < 0.999f) c.drawBitmap(logo, own, to, image)
            image.alpha = Math.round(255 * logoIn)
            filling(c, to.left, to.top, to.right, to.bottom, k) { c.drawBitmap(logo, own, to, image) }
            image.colorFilter = null
            return to.top
        }
        if (coming) return bottom - LOGO_H * 0.6f * k * scale
        val t = lines(name, k)
        var wide = 1f
        for (i in 0 until t.lineCount) wide = maxOf(wide, t.getLineWidth(i))
        val high = t.height.toFloat()
        c.save()
        c.translate(x, bottom - high * scale)
        c.scale(scale, scale)
        if (full < 0.999f) {
            titlePaint.alpha = Math.round(255 * FAINT)
            t.draw(c)
            titlePaint.alpha = 255
        }
        filling(c, 0f, 0f, wide, high + 12 * k, k) { t.draw(c) }
        c.restore()
        return bottom - high * scale
    }

    private var inkedOf: java.lang.ref.WeakReference<Bitmap>? = null
    private val ink = android.graphics.Rect()

    /** The logo without the empty edges some come with, which set it in from the words over and under it. */
    private fun inked(b: Bitmap): android.graphics.Rect {
        if (inkedOf?.get() === b) return ink
        inkedOf = java.lang.ref.WeakReference(b)
        ink.set(0, 0, b.width, b.height)
        try {
            val w = 96
            val h = maxOf(1, w * b.height / b.width)
            val small = Bitmap.createScaledBitmap(b, w, h, true)
            val px = IntArray(w * h)
            small.getPixels(px, 0, w, 0, 0, w, h)
            val e = edges(px, w) ?: return ink
            ink.set(e[0] * b.width / w, e[1] * b.height / h, (e[2] + 1) * b.width / w, (e[3] + 1) * b.height / h)
        } catch (ignored: RuntimeException) {      // a picture whose pixels can't be read: as it is
        }
        return ink
    }

    private fun lines(name: String, k: Float): StaticLayout {
        val was = title
        if (was != null && name == titleOf) return was
        titleOf = name
        titlePaint = TextPaint(Ui.text(Ui.displaySemibold, TITLE * k, 0xFFF5F5F7.toInt()))
        titlePaint.letterSpacing = -0.02f
        val room = 1400 * k
        var size = TITLE * k * Ui.grown()
        titlePaint.textSize = size
        while (size > 72 * k && titlePaint.measureText(name) > room * (if (size > 104 * k) 1f else 1.8f)) {      // one line, else two smaller ones
            size *= 0.92f
            titlePaint.textSize = size
        }
        return StaticLayout.Builder.obtain(name, 0, name.length, titlePaint, Math.round(room)).setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(0f, 0.95f).build().also { title = it }
    }

    /** What `draw` draws in that box, as far as it's full, its edge soft. */
    private inline fun filling(c: Canvas, l: Float, t: Float, e: Float, b: Float, k: Float, draw: () -> Unit) {
        if (full >= 0.999f) return draw()
        val edge = EDGE * k
        val x = l - edge + (e - l + edge) * full
        val save = c.saveLayer(l, t, e, b, null)
        draw()
        hide.shader = LinearGradient(x, 0f, x + edge, 0f, -1, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(l, t, e, b, hide)
        c.restoreToCount(save)
    }

    companion object {
        /** First and last column and row with something to see (left, top, right, bottom); null: nothing. Pure. */
        fun edges(px: IntArray, w: Int): IntArray? {
            val e = intArrayOf(w, px.size, -1, -1)
            for (i in px.indices) if (px[i] ushr 24 > 40) {
                e[0] = minOf(e[0], i % w); e[1] = minOf(e[1], i / w); e[2] = maxOf(e[2], i % w); e[3] = maxOf(e[3], i / w)
            }
            return if (e[2] < 0) null else e
        }

        /** Where the words stand, from the left and from the bottom. */
        const val X = 96f
        const val FOOT = 88f
        /** How small the lettering is over the video. */
        const val SMALL = 0.55f
        const val FADE_MS = 600f
        /** A picture or lettering known to be coming is waited for this long before its stand-in is shown: no flash of the other. */
        const val COMING_MS = 1500L
        private const val TITLE = 150f
        private const val LOGO_W = 820f
        private const val LOGO_H = 300f
        private const val FAINT = 0.3f
        private const val EDGE = 26f

        /** The page's colour: the picture's own (`tint`, 0: none), black where the look is black. */
        fun ground(tint: Int): Int {
            val bg = LiveTheme.bg
            return if (bg and 0x00FFFFFF == 0) 0xFF000000.toInt() else if (tint != 0) tint else bg or 0xFF000000.toInt()
        }
    }
}
