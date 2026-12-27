package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

/**
 * Another channel's card while watching (▲ ▼), across the lower part of the picture: its line, the show's picture, its
 * words and how far it is; then its shows from the one on now, side by side, ◀ ▶ along them.
 */
internal class LivePeekCard(private val view: LiveView) {
    /** `mark`: the symbol of what's set for it (a reminder, a recording), "" none. */
    class Later(@JvmField val time: String, @JvmField val title: String, @JvmField val mark: String)

    class Content(@JvmField val channel: Xtream.Channel) {
        @JvmField var show = ""
        @JvmField var tag = ""
        @JvmField var tagColor = 0
        @JvmField var meta = ""
        /** IMDb's rating before the line, "" none. */
        @JvmField var imdb = ""
        @JvmField var body = ""
        /** The show on now, for how far it is and its times; 0: no guide. `at`: the moment being watched. */
        @JvmField var start = 0L
        @JvmField var end = 0L
        @JvmField var at = 0L
        /** The picture's address, "" for none (yet): the channel's logo in its place. `pictured`: with a picture at all. */
        @JvmField var picture = ""
        @JvmField var pictured = true
        @JvmField var later: List<Later> = ArrayList()
    }

    private val r = RectF()
    private val src = Rect()
    private val clip = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lift = Paint(Paint.ANTI_ALIAS_FLAG)
    private val art = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private lateinit var heading: Paint
    private lateinit var meta: Paint
    private lateinit var tag: Paint
    private lateinit var time: Paint
    private lateinit var title: Paint
    private lateinit var words: TextPaint
    private var shade: Shader? = null
    private var k = 1f
    private var w = 0
    private var h = 0
    private var about: StaticLayout? = null
    private var aboutText = ""

    fun size(scale: Float, width: Int, height: Int) {
        k = scale
        w = width
        h = height
        heading = Ui.text(Ui.displaySemibold, 56 * k, TEXT)
        heading.setShadowLayer(10 * k, 0f, 3 * k, 0xB3000000.toInt())
        meta = Ui.text(Ui.medium, 26 * k, TEXT)
        meta.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        tag = Ui.text(Ui.semibold, 22 * k, 0xFFFFFFFF.toInt())
        tag.letterSpacing = 0.04f
        time = Ui.numbers(Ui.semibold, 24 * k, SOFT)
        title = Ui.text(Ui.semibold, 28 * k, TEXT)
        words = TextPaint(Ui.text(Ui.regular, 28 * k, TEXT))
        words.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        val base = LiveTheme.bg and 0x00FFFFFF
        shade = LinearGradient(0f, SHADE_TOP * k, 0f, h.toFloat(), intArrayOf(base, 0xE0000000.toInt() or base, 0xF5000000.toInt() or base),
            floatArrayOf(0f, 0.32f, 1f), Shader.TileMode.CLAMP)
        about = null
    }

    // MARK: - Drawing (the 1920 space)

    /**
     * Another channel's card while watching (▲ ▼): the channel's line (`head`, given its baseline), the show;
     * its shows from the one on now side by side, the one at `slot` in focus, `hint` under
     * them. `a`: how far it has come in.
     */
    fun drawPeek(c: Canvas, n: Content, slot: Int, hint: String, a: Float, head: (Float) -> Unit) {
        fill.color = 0xFF000000.toInt()
        fill.shader = shade
        c.drawRect(0f, SHADE_TOP * k, w.toFloat(), h.toFloat(), fill)
        fill.shader = null
        c.save()
        c.translate(0f, ((1 - a) * (1 - a) * 60 + PEEK_DOWN + (if (n.later.isEmpty()) LATER_H + 28 else 0f)) * k)
        head((TAB_Y + 12) * k)
        var left = X
        if (n.pictured) {
            drawPicture(c, n)
            left += PIC_W + 44
        }
        drawShow(c, n, left)
        val wide = (R - X - (PEEK_SHOWS - 1) * LATER_GAP) / PEEK_SHOWS
        c.save()
        c.translate(0f, (PEEK_ROW_Y - LATER_Y) * k)
        for (i in n.later.indices) if (i != slot) drawLater(c, n.later[i], X + i * (wide + LATER_GAP), wide, false)
        if (slot in n.later.indices) drawLater(c, n.later[slot], X + slot * (wide + LATER_GAP), wide, true)
        c.restore()
        time.color = SOFT
        c.drawText(hint, X * k, (if (n.later.isEmpty()) PEEK_ROW_Y + 24 else PEEK_ROW_Y + LATER_H + 48) * k, time)
        c.restore()
    }

    private fun card(c: Canvas, round: Float) {
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()       // solid enough to read over any picture
        c.drawRoundRect(r, round, round, fill)
        fill.color = 0x1FFFFFFF
        c.drawRoundRect(r, round, round, fill)
        LiveTheme.rim(c, r, round, 1.5f * k)
    }

    private fun focusFill(c: Canvas, round: Float) {
        lift.color = LiveTheme.tile
        SoftShadow.draw(c, r, round, 24 * k, 8 * k, 0x80000000.toInt())
        c.drawRoundRect(r, round, round, lift)
    }

    /** The show's picture, filling its place; the channel's logo while there's none. */
    private fun drawPicture(c: Canvas, n: Content) {
        r.set(X * k, TOP * k, (X + PIC_W) * k, (TOP + PIC_H) * k)
        val round = LiveTheme.panelRound(20 * k)
        val got: Bitmap? = if (n.picture.isEmpty()) null else LiveLogos.get(view.context, n.picture, Runnable { view.postInvalidate() })
        if (got == null || got.width <= 0) {
            card(c, round)
            r.inset(100 * k, 66 * k)
            view.drawLogoBare(c, n.channel, r, 1f, false, false)
            return
        }
        val scale = Math.max(r.width() / got.width, r.height() / got.height)
        val sw = r.width() / scale
        val sh = r.height() / scale
        val top = (got.height - sh) * (if (got.height > got.width) 0.2f else 0.5f)      // a poster: its upper part, where the faces are
        src.set(Math.round((got.width - sw) / 2), Math.round(top), Math.round((got.width + sw) / 2), Math.round(top + sh))
        c.save()
        clip.reset()
        clip.addRoundRect(r, round, round, Path.Direction.CW)
        c.clipPath(clip)
        c.drawBitmap(got, src, r, art)
        c.restore()
    }

    private fun drawShow(c: Canvas, n: Content, from: Float) {
        val left = from * k
        val room = R * k - left
        Marquee.line(c, n.show, left, (TOP + 48) * k, room, heading, k, true)
        val pillW = tag.measureText(n.tag) + 28 * k
        val top = (TOP + 72) * k
        r.set(left, top, left + pillW, top + 38 * k)
        fill.color = n.tagColor
        val round = LiveTheme.panelRound(8 * k)
        c.drawRoundRect(r, round, round, fill)
        c.drawText(n.tag, left + 14 * k, r.centerY() + Ui.halfCap(tag), tag)
        val line = r.centerY() + Ui.halfCap(meta)
        var x = r.right + 16 * k
        if (!n.imdb.isEmpty()) x = LiveShowPage.drawImdb(c, n.imdb, x, line, meta.textSize * 0.9f, k) + 16 * k
        Marquee.line(c, n.meta, x, line, left + room - x, meta, k, true)
        if (!n.body.isEmpty()) {
            val wide = Math.max(1, Math.round(Math.min(room, WORDS_W * k)))      // lines short enough to read across a room
            var ab = about
            if (ab == null || aboutText != n.body || ab.width != wide) {
                ab = StaticLayout.Builder.obtain(n.body, 0, n.body.length, words, wide)
                    .setMaxLines(linesThatFit((PIC_H - 126 - 30) * k, words.fontSpacing * 1.1f)).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.1f).build()
                about = ab
                aboutText = n.body
            }
            c.save()
            c.translate(left, (TOP + 126) * k)
            ab!!.draw(c)
            c.restore()
        }
        if (n.end <= n.start) return
        // How far it is, its times at the line's two ends, level with the picture's foot.
        val y = (TOP + PIC_H - 10) * k
        val began = Ui.time(n.start)
        val ends = Ui.time(n.end)
        time.color = SOFT
        c.drawText(began, left, y + Ui.halfCap(time), time)
        val endsX = R * k - time.measureText(ends)
        c.drawText(ends, endsX, y + Ui.halfCap(time), time)
        val barL = left + time.measureText(began) + 22 * k
        val barR = endsX - 22 * k
        val half = 4 * k
        fill.color = 0x42F5F5F7
        c.drawRoundRect(barL, y - half, barR, y + half, half, half, fill)
        if (n.at <= n.start) return       // not begun
        fill.color = TEXT
        c.drawRoundRect(barL, y - half, barL + Math.max(2 * half, (barR - barL) * part(n.start, n.end, n.at)), y + half, half, half, fill)
    }

    /** A recording's red; on a strong focus colour (Netflix's own red) the words' colour, which shows there. */
    private fun red(on: Boolean): Int = if (on && LiveTheme.strong(LiveTheme.tile)) LiveTheme.ink else RED

    private fun drawLater(c: Canvas, one: Later, from: Float, wide: Float, on: Boolean) {
        r.set(from * k, LATER_Y * k, (from + wide) * k, (LATER_Y + LATER_H) * k)
        val round = LiveTheme.panelRound(20 * k)
        val saved = c.save()
        if (on) {
            c.scale(LiveTheme.LIFT, LiveTheme.LIFT, r.centerX(), r.centerY())
            focusFill(c, round)
        } else {
            card(c, round)
        }
        val left = r.left + 24 * k
        time.color = if (on) LiveTheme.ink else SOFT
        c.drawText(one.time, left, r.top + 42 * k, time)
        if (!one.mark.isEmpty()) Symbols.draw(view.context, c, one.mark, r.right - 38 * k, r.top + 34 * k, 26 * k,
            if (one.mark == "record") red(on) else if (on) LiveTheme.ink else TEXT)
        title.color = if (on) LiveTheme.ink else TEXT
        Marquee.line(c, one.title, left, r.top + 82 * k, r.width() - 48 * k, title, k, on)
        c.restoreToCount(saved)
    }

    companion object {
        /** Another channel's card: how many of its shows, the one on now first. */
        const val PEEK_SHOWS = 4
        private const val PEEK_DOWN = 40f
        private const val PEEK_ROW_Y = 840f
        private val X: Float get() = LiveTheme.edge()
        private val R: Float get() = LiveTheme.right()
        private const val SHADE_TOP = 260f
        private const val TAB_Y = 458f
        private const val TOP = 516f
        private const val PIC_W = 512f
        private const val PIC_H = 288f
        private const val WORDS_W = 1240f
        private const val LATER_Y = 930f
        private const val LATER_H = 104f
        private const val LATER_GAP = 24f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xD9F5F5F7.toInt()
        private const val RED = 0xFFFF453A.toInt()

        /** The first show standing in another channel's row while the one `ahead` of now is in focus. Pure. */
        @JvmStatic
        fun firstShown(ahead: Int): Int = Math.max(0, ahead - PEEK_SHOWS + 1)

        /** How many of a description's lines go in `room`, 1 to 3 (fewer with larger text). Pure. */
        @JvmStatic
        fun linesThatFit(room: Float, line: Float): Int = Math.max(1, Math.min(3, (room / line).toInt()))

        /** How far `at` is into a show, 0 to 1. Pure. */
        @JvmStatic
        fun part(start: Long, end: Long, at: Long): Float {
            return if (end <= start) 0f else Math.max(0f, Math.min(1f, (at - start) / (end - start).toFloat()))
        }
    }
}
