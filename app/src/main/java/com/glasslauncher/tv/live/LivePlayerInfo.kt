package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import java.util.function.Supplier

/**
 * The player's Info tab, across the lower part of the picture: the tabs; at the left the show, its words and what can
 * be done with it; at the right what's later on the channel. The arrows move between the three, OK presses, Back
 * closes. The design's colors, corners and focus. The buttons are asked for again after a press, so a choice shows.
 */
internal class LivePlayerInfo(private val view: LiveView) {
    class Item(@JvmField val text: String?, @JvmField val press: Runnable?)

    class Later(@JvmField val time: String?, @JvmField val title: String?, @JvmField val press: Runnable?)

    private val slide = Spring.enter()
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lift = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fit = TextPaint()
    private lateinit var heading: Paint
    private lateinit var meta: Paint
    private lateinit var tag: Paint
    private lateinit var chip: Paint
    private lateinit var tab: Paint
    private lateinit var head: Paint
    private lateinit var time: Paint
    private lateinit var title: Paint
    private lateinit var remind: Paint
    private lateinit var words: TextPaint
    private var shade: Shader? = null
    private var k = 1f
    private var w = 0
    private var h = 0
    private var opened = false
    private var show: String? = ""
    private var metaText: String? = ""
    private var tagText: String? = ""
    private var body = ""
    private var laterHead: String? = ""
    private var tagColor = 0
    private var tabs: List<Item> = ArrayList()
    private var items: List<Item> = ArrayList()
    private var later: List<Later> = ArrayList()
    private var source: Supplier<List<Item>>? = null
    private var area = 0
    private var tabOn = 0
    private var tabFocus = 0
    private var itemFocus = 0
    private var laterFocus = 0
    private var widths = FloatArray(0)
    private var mids = FloatArray(0)
    private var lefts = FloatArray(0)
    private var line = IntArray(0)
    private var lineCount = 0
    private var about: StaticLayout? = null

    fun size(scale: Float, width: Int, height: Int) {
        k = scale
        w = width
        h = height
        heading = Ui.text(Ui.displaySemibold, 60 * k, TEXT)
        heading.setShadowLayer(10 * k, 0f, 3 * k, 0xB3000000.toInt())
        meta = Ui.text(Ui.medium, 25 * k, TEXT)
        meta.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        tag = Ui.text(Ui.semibold, 22 * k, 0xFFFFFFFF.toInt())
        tag.letterSpacing = 0.04f
        chip = Ui.text(Ui.semibold, 25 * k, TEXT)
        tab = Ui.text(Ui.semibold, 26 * k, TEXT)
        head = Ui.text(Ui.semibold, 26 * k, TEXT)
        head.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        time = Ui.numbers(Ui.semibold, 26 * k, TEXT)
        title = Ui.text(Ui.medium, 26 * k, TEXT)
        remind = Ui.text(Ui.semibold, 22 * k, TEXT)
        words = TextPaint(Ui.text(Ui.regular, 28 * k, TEXT))
        words.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        lift.setShadowLayer(24 * k, 0f, 8 * k, 0x80000000.toInt())
        val base = LiveTheme.bg and 0x00FFFFFF
        shade = LinearGradient(0f, 220 * k, 0f, h.toFloat(), intArrayOf(base, 0xDB000000.toInt() or base, 0xF2000000.toInt() or base),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        about = null
        if (source != null) layout()
    }

    fun open(): Boolean {
        return opened
    }

    /** The show (`tag`, its pill; `tabOn`, which of `tabs` this is), its `actions` and what's `later`. */
    fun show(show: String?, tag: String?, tagColor: Int, meta: String?, body: String?, tabs: List<Item>, tabOn: Int,
             actions: Supplier<List<Item>>, laterHead: String?, later: List<Later>) {
        this.show = show
        tagText = tag
        this.tagColor = tagColor
        metaText = meta
        this.body = body ?: ""
        this.tabs = tabs
        this.tabOn = tabOn
        source = actions
        this.laterHead = laterHead
        this.later = later
        about = null
        reload()
        area = ACTIONS
        tabFocus = tabOn
        itemFocus = 0
        laterFocus = 0
        opened = true
        slide.snap(0f)
        slide.target = 1f
        if (!items.isEmpty()) LiveSpeech.say(view, show + ", " + items[0].text)
        view.invalidate()
    }

    private fun reload() {
        items = source!!.get()
        itemFocus = Math.min(itemFocus, Math.max(0, items.size - 1))
        layout()
    }

    private fun layout() {
        val n = items.size
        widths = FloatArray(n)
        for (i in 0 until n) widths[i] = chip.measureText(items[i].text) / k + 52
        line = lines(widths, MID - X, CHIP_GAP)
        lefts = FloatArray(n)
        mids = FloatArray(n)
        lineCount = 0
        var x = X
        for (i in 0 until n) {
            if (i > 0 && line[i] != line[i - 1]) x = X
            lefts[i] = x
            mids[i] = x + widths[i] / 2
            x += widths[i] + CHIP_GAP
            lineCount = line[i] + 1
        }
    }

    fun close() {
        opened = false
        slide.target = 0f
    }

    fun step(dt: Float): Boolean {
        return slide.step(dt)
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
        if (area == TABS) {
            tabFocus = Math.max(0, Math.min(tabs.size - 1, tabFocus + dir))
            LiveSpeech.say(view, tabs[tabFocus].text)
        } else if (area == LATER) {
            if (dir < 0 && !items.isEmpty()) {
                area = ACTIONS
                LiveSpeech.say(view, items[itemFocus].text)
            }
        } else {
            val to = itemFocus + dir
            if (to >= 0 && to < items.size && line[to] == line[itemFocus]) {
                itemFocus = to
                LiveSpeech.say(view, items[itemFocus].text)
            } else if (dir > 0 && !later.isEmpty()) {
                area = LATER
                laterFocus = Math.min(laterFocus, later.size - 1)
                LiveSpeech.say(view, later[laterFocus].time + ", " + later[laterFocus].title)
            }
        }
    }

    private fun upDown(dir: Int) {
        if (area == TABS) {
            if (dir > 0 && !items.isEmpty()) area = ACTIONS
            else if (dir > 0 && !later.isEmpty()) area = LATER
            return
        }
        if (area == LATER) {
            val to = laterFocus + dir
            if (to < 0) {
                area = TABS
            } else if (to < later.size) {
                laterFocus = to
                LiveSpeech.say(view, later[to].time + ", " + later[to].title)
            }
            return
        }
        val to = nearest(mids, line, line[itemFocus] + dir, mids[itemFocus])
        if (to >= 0) {
            itemFocus = to
            LiveSpeech.say(view, items[to].text)
        } else if (dir < 0) {
            area = TABS
            tabFocus = tabOn
        }
    }

    private fun press() {
        if (area == TABS) {
            if (tabFocus == tabOn) area = ACTIONS
            else tabs[tabFocus].press!!.run()
            return
        }
        if (area == LATER) {
            later[laterFocus].press!!.run()
            return
        }
        if (items.isEmpty()) return
        items[itemFocus].press!!.run()
        if (opened) reload()
    }

    fun draw(c: Canvas) {
        fill.color = 0xFF000000.toInt()       // a shader takes its paint's alpha
        fill.shader = shade
        c.drawRect(0f, 220 * k, w.toFloat(), h.toFloat(), fill)
        fill.shader = null
        val a = Ui.clamp(slide.value)
        c.save()
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)
        drawTabs(c)
        drawShow(c)
        for (i in items.indices) drawChip(c, i)
        drawLater(c)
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
        c.drawRoundRect(r, round, round, lift)
    }

    /** Three lines of buttons push the tabs and the show up, to keep them off the words. */
    private fun raise(): Float {
        return if (lineCount > 2) 30f else 0f
    }

    private fun drawTabs(c: Canvas) {
        var x = X * k
        val round = LiveTheme.button(TAB_H * k, LiveTheme.panelRound(14 * k))
        val top = TAB_TOP - raise()
        for (i in tabs.indices) {
            val s = tabs[i].text
            val width = tab.measureText(s) + 56 * k
            val on = if (area == TABS) i == tabFocus else i == tabOn
            r.set(x, top * k, x + width, (top + TAB_H) * k)
            if (on) focusFill(c, round)
            else card(c, round)
            tab.color = if (on) LiveTheme.ink else TEXT
            c.drawText(s!!, x + 28 * k, r.centerY() + Ui.halfCap(tab), tab)
            x += width + TAB_GAP * k
        }
    }

    private fun drawShow(c: Canvas) {
        val left = X * k
        val room = (MID - X) * k
        c.drawText(ellipsize(show, heading, room), left, (642 - raise()) * k, heading)
        val pillW = tag.measureText(tagText) + 28 * k
        val top = (668 - raise()) * k
        r.set(left, top, left + pillW, top + 38 * k)
        fill.color = tagColor
        val round = LiveTheme.panelRound(8 * k)
        c.drawRoundRect(r, round, round, fill)
        c.drawText(tagText!!, left + 14 * k, r.centerY() + Ui.halfCap(tag), tag)
        c.drawText(ellipsize(metaText, meta, room - pillW - 14 * k), r.right + 14 * k, r.centerY() + Ui.halfCap(meta), meta)
        if (body.isEmpty()) return
        val maxLines = if (lineCount > 2) 2 else 3
        var about = about
        if (about == null || about.lineCount > maxLines) {
            about = StaticLayout.Builder.obtain(body, 0, body.length, words, Math.max(1, Math.round(room)))
                .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.14f).build()
            this.about = about
        }
        c.save()
        c.translate(left, (720 - raise()) * k)
        about!!.draw(c)
        c.restore()
    }

    private fun drawChip(c: Canvas, i: Int) {
        val top = BOTTOM - (lineCount - line[i]) * CHIP_H - (lineCount - line[i] - 1) * CHIP_GAP
        val round = LiveTheme.button(CHIP_H * k, LiveTheme.panelRound(14 * k))
        val on = area == ACTIONS && i == itemFocus
        r.set(lefts[i] * k, top * k, (lefts[i] + widths[i]) * k, (top + CHIP_H) * k)
        val saved = c.save()
        if (on) {
            c.scale(LiveTheme.LIFT, LiveTheme.LIFT, r.centerX(), r.centerY())
            focusFill(c, round)
        } else {
            card(c, round)
        }
        chip.color = if (on) LiveTheme.ink else TEXT
        c.drawText(items[i].text!!, r.left + 26 * k, r.centerY() + Ui.halfCap(chip), chip)
        c.restoreToCount(saved)
    }

    private fun drawLater(c: Canvas) {
        if (later.isEmpty()) return
        val left = RIGHT_X * k
        val right = R * k
        c.drawText(ellipsize(laterHead, head, right - left), left, 642 * k, head)
        val label = Ui.tr("Lembrar", "Remind me")
        val buttonW = remind.measureText(label) + 36 * k
        val round = LiveTheme.panelRound(18 * k)
        for (i in later.indices) {
            val one = later[i]
            val top = (LATER_TOP + i * (LATER_H + LATER_GAP)) * k
            r.set(left, top, right, top + LATER_H * k)
            card(c, round)
            val mid = r.centerY()
            c.drawText(one.time!!, left + 24 * k, mid + Ui.halfCap(time), time)
            val textX = left + 24 * k + time.measureText("00:00 PM") + 18 * k
            c.drawText(ellipsize(one.title, title, right - 24 * k - buttonW - 18 * k - textX), textX, mid + Ui.halfCap(title), title)
            val on = area == LATER && i == laterFocus
            r.set(right - 24 * k - buttonW, mid - 24 * k, right - 24 * k, mid + 24 * k)
            val small = LiveTheme.button(48 * k, LiveTheme.panelRound(12 * k))
            if (on) {
                focusFill(c, small)
            } else {
                fill.color = 0x24F5F5F7
                c.drawRoundRect(r, small, small, fill)
            }
            remind.color = if (on) LiveTheme.ink else TEXT
            c.drawText(label, r.left + 18 * k, mid + Ui.halfCap(remind), remind)
        }
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        private const val TABS = 0
        private const val ACTIONS = 1
        private const val LATER = 2
        private val X: Float get() = LiveTheme.edge()
        private val R: Float get() = LiveTheme.right()
        private const val MID = 1016f
        private const val RIGHT_X = 1088f
        private const val BOTTOM = 1020f
        private const val TAB_TOP = 500f
        private const val TAB_H = 58f
        private const val CHIP_H = 62f
        private const val CHIP_GAP = 14f
        private const val TAB_GAP = 14f
        private const val LATER_TOP = 664f
        private const val LATER_H = 84f
        private const val LATER_GAP = 14f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xF2F5F5F7.toInt()

        /** Which line each button is on, filling each line in turn. Pure. */
        @JvmStatic
        fun lines(widths: FloatArray, room: Float, gap: Float): IntArray {
            val out = IntArray(widths.size)
            var on = 0
            var used = 0f
            for (i in widths.indices) {
                var need = if (used == 0f) widths[i] else used + gap + widths[i]
                if (used > 0 && need > room) {
                    on++
                    need = widths[i]
                }
                used = need
                out[i] = on
            }
            return out
        }

        /** The button on `toLine` whose middle is nearest x; -1 when there's no such line. Pure. */
        @JvmStatic
        fun nearest(mids: FloatArray, line: IntArray, toLine: Int, x: Float): Int {
            var best = -1
            for (i in mids.indices) {
                if (line[i] != toLine) continue
                if (best < 0 || Math.abs(mids[i] - x) < Math.abs(mids[best] - x)) best = i
            }
            return best
        }
    }
}
