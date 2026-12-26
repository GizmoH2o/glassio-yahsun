package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import java.util.function.Supplier

/**
 * The player's Info, across the lower part of the picture: the tabs; the show's picture, its words and how far it is;
 * one row of round buttons, the one in focus opened out to its name; then what's later on the channel, side by side.
 * Only what's in focus is filled white: the tab this is has a line under it. The arrows move between the three rows, OK
 * presses, Back closes. What it shows is asked for again every second and after a press.
 */
internal class LivePlayerInfo(private val view: LiveView) {
    /** `icon`: one of Symbols, "…" for More's dots. */
    class Item(@JvmField val text: String, @JvmField val icon: String, @JvmField val press: Runnable)

    /** `mark`: the symbol of what's set for it (a reminder, a recording), "" none. */
    class Later(@JvmField val time: String, @JvmField val title: String, @JvmField val mark: String, @JvmField val press: Runnable)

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
        @JvmField var tabs: List<Item> = ArrayList()
        @JvmField var tabOn = 0
        @JvmField var items: List<Item> = ArrayList()
        @JvmField var later: List<Later> = ArrayList()
    }

    private val slide = Spring.enter()
    private val grow = Spring.select()
    private val r = RectF()
    private val src = Rect()
    private val clip = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lift = Paint(Paint.ANTI_ALIAS_FLAG)
    private val art = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private lateinit var heading: Paint
    private lateinit var meta: Paint
    private lateinit var tag: Paint
    private lateinit var chip: Paint
    private lateinit var tab: Paint
    private lateinit var time: Paint
    private lateinit var title: Paint
    private lateinit var words: TextPaint
    private var shade: Shader? = null
    private var k = 1f
    private var w = 0
    private var h = 0
    private var opened = false
    private var source: Supplier<Content>? = null
    private var now: Content? = null
    private var readAt = 0L
    private var area = ACTIONS
    private var tabFocus = 0
    private var itemFocus = 0
    private var itemBefore = -1
    private var laterFocus = 0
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
        chip = Ui.text(Ui.semibold, 27 * k, TEXT)
        tab = Ui.text(Ui.semibold, 28 * k, TEXT)
        time = Ui.numbers(Ui.semibold, 24 * k, SOFT)
        title = Ui.text(Ui.semibold, 28 * k, TEXT)
        words = TextPaint(Ui.text(Ui.regular, 28 * k, TEXT))
        words.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        val base = LiveTheme.bg and 0x00FFFFFF
        shade = LinearGradient(0f, SHADE_TOP * k, 0f, h.toFloat(), intArrayOf(base, 0xE0000000.toInt() or base, 0xF5000000.toInt() or base),
            floatArrayOf(0f, 0.32f, 1f), Shader.TileMode.CLAMP)
        about = null
    }

    fun open(): Boolean {
        return opened
    }

    fun show(content: Supplier<Content>) {
        source = content
        itemFocus = 0
        itemBefore = -1
        laterFocus = 0
        reload()
        val n = now!!
        area = if (n.items.isEmpty()) TABS else ACTIONS
        tabFocus = n.tabOn
        opened = true
        grow.snap(1f)
        slide.snap(0f)
        slide.target = 1f
        LiveSpeech.say(view, n.show + (if (n.items.isEmpty()) "" else ", " + n.items[0].text))
        view.invalidate()
    }

    /** What it shows, again; the focus where it was, or on the last one left. */
    fun reload() {
        val n = source?.get() ?: return
        now = n
        readAt = SystemClock.uptimeMillis()
        itemFocus = Math.min(itemFocus, Math.max(0, n.items.size - 1))
        laterFocus = Math.min(laterFocus, Math.max(0, n.later.size - 1))
        if (area == LATER && n.later.isEmpty()) area = ACTIONS
    }

    fun close() {
        opened = false
        slide.target = 0f
    }

    fun step(dt: Float): Boolean {
        return slide.step(dt) or grow.step(dt)
    }

    /** The arrows and OK; true for all of them, so they don't reach what's under it. */
    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> across(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> upDown(if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> press()
            else -> return false
        }
        view.invalidate()
        return true
    }

    private fun across(dir: Int) {
        val n = now!!
        when (area) {
            TABS -> tabFocus = Math.max(0, Math.min(n.tabs.size - 1, tabFocus + dir))
            LATER -> laterFocus = Math.max(0, Math.min(n.later.size - 1, laterFocus + dir))
            else -> focusItem(Math.max(0, Math.min(n.items.size - 1, itemFocus + dir)))
        }
        say()
    }

    /** Button `to` opens out to its name, the one before closing up. */
    private fun focusItem(to: Int) {
        if (to == itemFocus) return
        itemBefore = itemFocus
        itemFocus = to
        grow.snap(0f)
        grow.target = 1f
    }

    private fun upDown(dir: Int) {
        val n = now!!
        val to = rowStep(area, dir, !n.items.isEmpty(), !n.later.isEmpty())
        if (to == area) return
        if (to == LATER) {
            laterFocus = nearest(FloatArray(n.later.size) { laterX(it) + laterW() / 2 }, itemX(itemFocus) + itemW(itemFocus) / 2)
        } else if (to == ACTIONS) {
            if (area == LATER) {       // the round buttons, as they stand: none is open while the keys are below
                val mids = FloatArray(n.items.size) { X + it * (ROUND + GAP) + ROUND / 2 }
                itemFocus = nearest(mids, laterX(laterFocus) + ROUND / 2)
            }
            itemBefore = -1
            grow.snap(0f)
            grow.target = 1f
        } else {
            tabFocus = n.tabOn
        }
        area = to
        say()
    }

    private fun say() {
        val n = now!!
        LiveSpeech.say(view, when (area) {
            TABS -> n.tabs[tabFocus].text
            LATER -> n.later[laterFocus].time + ", " + n.later[laterFocus].title
            else -> n.items[itemFocus].text
        })
    }

    private fun press() {
        val n = now!!
        when (area) {
            TABS -> if (tabFocus == n.tabOn) upDown(1) else n.tabs[tabFocus].press.run()
            LATER -> n.later[laterFocus].press.run()
            else -> if (!n.items.isEmpty()) n.items[itemFocus].press.run()
        }
        if (opened) reload()
    }

    // MARK: - Drawing (the 1920 space)

    /** With nothing later on the channel, the rest stands lower, in its place. */
    private fun down(): Float = if (now!!.later.isEmpty()) LATER_H + 28 else 0f

    private fun itemOpen(i: Int): Float =
        if (area != ACTIONS) 0f else if (i == itemFocus) Ui.clamp(grow.value) else if (i == itemBefore) 1 - Ui.clamp(grow.value) else 0f

    private fun itemW(i: Int): Float = ROUND + itemOpen(i) * (chip.measureText(now!!.items[i].text) / k + 26)

    private fun itemX(i: Int): Float {
        var x = X
        for (j in 0 until i) x += itemW(j) + GAP
        return x
    }

    private fun laterW(): Float = (R - X - (LATERS - 1) * LATER_GAP) / LATERS

    private fun laterX(i: Int): Float = X + i * (laterW() + LATER_GAP)

    fun draw(c: Canvas) {
        if (opened && SystemClock.uptimeMillis() - readAt >= 1000) reload()
        val n = now ?: return
        fill.color = 0xFF000000.toInt()       // a shader takes its paint's alpha
        fill.shader = shade
        c.drawRect(0f, SHADE_TOP * k, w.toFloat(), h.toFloat(), fill)
        fill.shader = null
        val a = Ui.clamp(slide.value)
        c.save()
        c.translate(0f, ((1 - a) * (1 - a) * 60 + down()) * k)
        drawTabs(c, n)
        var left = X
        if (n.pictured) {
            drawPicture(c, n)
            left += PIC_W + 44
        }
        drawShow(c, n, left)
        for (i in n.items.indices) drawItem(c, n, i)
        for (i in n.later.indices) if (i != laterFocus) drawLater(c, n.later[i], laterX(i), laterW(), false)
        if (laterFocus < n.later.size) drawLater(c, n.later[laterFocus], laterX(laterFocus), laterW(), area == LATER)
        c.restore()
    }

    /**
     * Another channel's card while watching (▲ ▼): as Info, with the channel's line (`head`, given its baseline) in the
     * tabs' place and no buttons; its shows from the one on now side by side, the one at `slot` in focus, `hint` under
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

    private fun drawTabs(c: Canvas, n: Content) {
        var x = X * k
        val mid = TAB_Y * k
        for (i in n.tabs.indices) {
            val s = n.tabs[i].text
            val width = tab.measureText(s)
            val on = area == TABS && i == tabFocus
            if (on) {
                r.set(x - 22 * k, mid - 28 * k, x + width + 22 * k, mid + 28 * k)
                focusFill(c, LiveTheme.button(56 * k, LiveTheme.panelRound(14 * k)))
            } else if (i == n.tabOn) {
                fill.color = TEXT
                c.drawRoundRect(x, mid + 25 * k, x + width, mid + 29 * k, 2 * k, 2 * k, fill)
            }
            tab.color = if (on) LiveTheme.ink else if (i == n.tabOn) TEXT else SOFT
            c.drawText(s, x, mid + Ui.halfCap(tab), tab)
            x += width + 56 * k
        }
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

    private fun drawItem(c: Canvas, n: Content, i: Int) {
        val one = n.items[i]
        val on = area == ACTIONS && i == itemFocus
        val x = itemX(i)
        val mid = ITEM_Y * k
        r.set(x * k, mid - ROUND / 2 * k, (x + itemW(i)) * k, mid + ROUND / 2 * k)
        val round = LiveTheme.button(ROUND * k, LiveTheme.panelRound(18 * k))
        if (on) {
            r.inset(-3 * k, -3 * k)
            focusFill(c, round + 3 * k)
            r.inset(3 * k, 3 * k)
        } else {
            card(c, round)
        }
        val ink = if (on) LiveTheme.ink else TEXT
        val cx = r.left + ROUND / 2 * k
        if (one.icon == "…") {
            fill.color = ink
            for (d in -1..1) c.drawCircle(cx + d * 12 * k, mid, 4.5f * k, fill)
        } else {
            Symbols.draw(view.context, c, one.icon, cx, mid, 34 * k, if (one.icon == "record") red(on) else ink)
        }
        val open = itemOpen(i)
        if (open < 0.05f) return
        c.save()
        c.clipRect(r)
        chip.color = ink
        chip.alpha = Math.round(255 * open)
        c.drawText(one.text, r.left + (ROUND - 6) * k, mid + Ui.halfCap(chip), chip)
        chip.alpha = 255
        c.restore()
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
        const val TABS = 0
        const val ACTIONS = 1
        const val LATER = 2
        /** How many later shows stand side by side. */
        const val LATERS = 3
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
        private const val ITEM_Y = 868f
        private const val ROUND = 72f
        private const val GAP = 16f
        private const val LATER_Y = 930f
        private const val LATER_H = 104f
        private const val LATER_GAP = 24f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xD9F5F5F7.toInt()
        private const val RED = 0xFFFF453A.toInt()

        /** The row ▲ ▼ go to from `area`, over one with nothing in it; the same: nowhere. Pure. */
        @JvmStatic
        fun rowStep(area: Int, dir: Int, items: Boolean, later: Boolean): Int {
            var to = area + dir
            if (to == ACTIONS && !items) to += dir
            return if (to < TABS || to > LATER || to == LATER && !later) area else to
        }

        /** The one of `mids` nearest x, 0 for none. Pure. */
        @JvmStatic
        fun nearest(mids: FloatArray, x: Float): Int {
            var best = 0
            for (i in mids.indices) if (Math.abs(mids[i] - x) < Math.abs(mids[best] - x)) best = i
            return best
        }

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
