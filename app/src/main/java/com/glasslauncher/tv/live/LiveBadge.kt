package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import kotlin.math.max
import kotlin.math.min

/**
 * A channel's resolution badge (4K, 2K, FHD, HD or SD; LiveMerge.badge) as Live TV draws it: on a line after the
 * name and country tag, or at a corner of its own. 4K and 2K gold, FHD white, the rest dark. Drawn on the main thread
 * only (its paints are shared).
 */
internal object LiveBadge {
    private val TEXT = Paint(Paint.ANTI_ALIAS_FLAG)
    private val FILL = Paint(Paint.ANTI_ALIAS_FLAG)
    private val BOX = RectF()
    private const val DARK = 0xD91C1C1E.toInt()
    private var read = false
    private var on = false
    private var readAt = 0L

    init {
        TEXT.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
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
        paint(c, t, tw, 1f, k)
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
        paint(c, t, tw, 1f, k)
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
        paint(c, t, tw, alpha, k)
    }

    private fun size(px: Float) {
        TEXT.textSize = px
    }

    private fun height(text: Paint, k: Float): Float = max(text.textSize * 0.9f, 20 * k)

    /** In the design's own colors (its focus and the ink on it), not the set's (Settings: Badges in the look's colour). */
    @JvmField @Volatile var inLook: Boolean = true

    private fun paint(c: Canvas, t: String, tw: Float, alpha: Float, k: Float) {
        var bg = if ("4K" == t || "2K" == t) 0xFFE8B84A.toInt() else if ("FHD" == t) 0xFFF5F5F7.toInt() else DARK
        var ink = if (bg == DARK) 0xFFF5F5F7.toInt() else 0xFF1C1C1E.toInt()
        if (inLook && bg != DARK) {     // HD and SD stay dark: the best ones stand out in the design's color
            bg = LiveTheme.tile or 0xFF000000.toInt()
            ink = LiveTheme.ink
        }
        FILL.color = Ui.alpha(bg, alpha)
        c.drawRoundRect(BOX, 5 * k, 5 * k, FILL)
        TEXT.color = Ui.alpha(ink, alpha)
        c.drawText(t, BOX.centerX() - tw / 2, BOX.centerY() + Ui.halfCap(TEXT), TEXT)
    }
}
