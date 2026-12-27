package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import kotlin.math.max
import kotlin.math.min

/**
 * Live TV's badges, and on demand's: short words in a thin rounded outline, in the color of the line they're on, so they
 * read in every look and on its focus too, and are as sharp at any size. A channel's resolution (4K, 2K, FHD, HD or SD;
 * LiveMerge.badge) after its name and country tag, or at a corner of its own; what the stream is (LiveStreamTags) in a
 * row; the age rating. Drawn on the main thread only (its paints are shared).
 */
internal object LiveBadge {
    private val TEXT = Paint(Paint.ANTI_ALIAS_FLAG)
    private val FILL = Paint(Paint.ANTI_ALIAS_FLAG)
    private val RIM = Paint(Paint.ANTI_ALIAS_FLAG).also { it.style = Paint.Style.STROKE }
    private val BOX = RectF()
    /** Behind a badge on a channel's logo, which can be any color. */
    private const val DARK = 0xD91C1C1E.toInt()
    private var read = false
    private var on = false
    private var readAt = 0L

    init {
        TEXT.typeface = Ui.semibold
    }

    /** `ch`'s badge, "" when it has none or Resolution badges is off (the setting read again every 2 s). */
    @JvmStatic
    fun of(c: Context, ch: Xtream.Channel?): String? {
        val now = SystemClock.uptimeMillis()
        if (!read || now - readAt > 2000) {
            on = LiveOptions.resolutionBadges(c)
            read = true
            readAt = now
        }
        return if (on && ch != null) LiveMerge.badge(c, ch) else ""
    }

    /** How wide the badge is on a line drawn in `text` (0: none), with the gap before it. */
    @JvmStatic
    fun width(t: String?, text: Paint, k: Float): Float {
        if (t == null || t.isEmpty()) return 0f
        size(text.textSize * 0.6f)
        return TEXT.measureText(t) + height(text, k) * 0.6f + 12 * k
    }

    /** The badge on the line of `text` (the country tag's height), starting at x on baseline y; returns where it ends. */
    @JvmStatic
    fun drawInline(c: Canvas, t: String?, x: Float, baseline: Float, text: Paint, k: Float): Float {
        if (t == null || t.isEmpty()) return x
        size(text.textSize * 0.6f)
        val ph = height(text, k)
        val tw = TEXT.measureText(t)
        val mid = baseline - Ui.halfCap(text)
        BOX.set(x, mid - ph / 2, x + tw + ph * 0.6f, mid + ph / 2)
        paint(c, t, tw, text.color, k)
        return BOX.right
    }

    /** The badge with its top right corner at (right, top), as tall as a tag on a line of `text`; returns its left. */
    @JvmStatic
    fun drawTopRight(c: Canvas, t: String?, right: Float, top: Float, text: Paint, k: Float): Float {
        if (t == null || t.isEmpty()) return right
        size(text.textSize * 0.6f)
        val ph = height(text, k)
        val tw = TEXT.measureText(t)
        BOX.set(right - tw - ph * 0.6f, top, right, top + ph)
        paint(c, t, tw, text.color, k)
        return BOX.left
    }

    /** The badge at the top right of a logo's `box` (big enough logos only), as the guide's logos had it. */
    @JvmStatic
    fun drawCorner(c: Canvas, t: String?, box: RectF, alpha: Float, k: Float) {
        if (t == null || t.isEmpty() || box.height() < 44 * k || box.width() < 70 * k) return
        size(max(13 * k, min(17 * k, box.height() * 0.2f)))
        val tw = TEXT.measureText(t)
        val ph = TEXT.textSize * 1.25f
        val pw = tw + ph * 0.6f
        val inset = 4 * k
        BOX.set(box.right - inset - pw, box.top + inset, box.right - inset, box.top + inset + ph)
        FILL.color = Ui.alpha(DARK, alpha)
        c.drawRoundRect(BOX, round(ph), round(ph), FILL)
        paint(c, t, tw, Ui.alpha(0xFFF5F5F7.toInt(), alpha), k)
    }

    private fun size(px: Float) {
        TEXT.textSize = px
    }

    private fun height(text: Paint, k: Float): Float = max(text.textSize * 0.9f, 20 * k)

    /** Badges along a line, `h` tall with their middle at `mid`, from x: those that fit before `right`, in order. */
    fun row(c: Canvas, words: List<String>, x: Float, mid: Float, right: Float, h: Float, ink: Int, k: Float) {
        var bx = x
        for (t in words) {
            if (bx + widthOf(t, h) > right) break
            bx = one(c, t, bx, mid, h, ink, k) + 12 * k
        }
    }

    /** One badge `h` tall with its middle at `mid`, from x; returns where it ends. */
    fun one(c: Canvas, t: String, x: Float, mid: Float, h: Float, ink: Int, k: Float): Float {
        val w = widthOf(t, h)
        BOX.set(x, mid - h / 2, x + w, mid + h / 2)
        paint(c, t, w - 0.6f * h, ink, k)
        return BOX.right
    }

    private fun widthOf(t: String, h: Float): Float {
        size(h * 0.55f)
        return TEXT.measureText(t) + 0.6f * h
    }

    private fun round(h: Float): Float = h * 0.2f

    /** The outline round `box`, in `ink` a little softer: the country tags' too. */
    fun outline(c: Canvas, box: RectF, ink: Int, k: Float) {
        RIM.color = Ui.alpha(ink, 0.6f)
        RIM.strokeWidth = max(1.25f * k, box.height() * 0.05f)
        c.drawRoundRect(box, round(box.height()), round(box.height()), RIM)
    }

    private fun paint(c: Canvas, t: String, tw: Float, ink: Int, k: Float) {
        outline(c, BOX, ink, k)
        TEXT.color = ink
        c.drawText(t, BOX.centerX() - tw / 2, BOX.centerY() + Ui.halfCap(TEXT), TEXT)
    }
}
