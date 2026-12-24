package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import java.util.function.IntConsumer
import java.util.function.Supplier

/**
 * The card at the right of the player for Audio & Subtitles, drawn over the video, which keeps playing: a title, then
 * groups of rows, the one chosen filled, then sizes to pick from and switches at the bottom. The design's card, edge and
 * corners. ▲ ▼ move, ◀ ▶ change a row of sizes, OK presses, Back closes. Rows are asked for again after a press, so a
 * choice shows at once.
 */
internal class LivePlayerPanel(private val view: LiveView) {
    class Row(@JvmField val text: String?, @JvmField var press: Runnable?) {
        @JvmField var header = false
        @JvmField var checked = false
        @JvmField var toggle = false
        @JvmField var on = false
        @JvmField var pinned = false
        @JvmField var sizes: Array<String>? = null
        @JvmField var size = 0
        @JvmField var pick: IntConsumer? = null

        fun checked(on: Boolean): Row {
            checked = on
            return this
        }

        /** A switch. */
        fun toggle(on: Boolean): Row {
            toggle = true
            this.on = on
            return this
        }

        /** This row and those after it go to the bottom of the card. */
        fun pinned(): Row {
            pinned = true
            return this
        }

        fun takesFocus(): Boolean {
            return press != null || sizes != null
        }

        companion object {
            @JvmStatic
            fun header(text: String?): Row {
                val r = Row(text, null)
                r.header = true
                return r
            }

            /** Sizes to pick from with ◀ ▶, `size` chosen. */
            @JvmStatic
            fun sizes(text: String?, labels: Array<String>?, size: Int, pick: IntConsumer?): Row {
                val r = Row(text, null)
                r.sizes = labels
                r.size = size
                r.pick = pick
                return r
            }
        }
    }

    private val slide = Spring.enter()
    private val scroll = Spring.scroll()
    private val box = RectF()
    private val row = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fit = TextPaint()
    private lateinit var heading: Paint
    private lateinit var line: Paint
    private lateinit var back: Paint
    private lateinit var header: Paint
    private lateinit var chip: Paint
    private var side: Shader? = null
    private var k = 1f
    private var w = 0
    private var h = 0
    private var opened = false
    private var title: String? = ""
    private var source: Supplier<List<Row>>? = null
    private var rows: List<Row> = ArrayList()
    private var focus = 0
    /** The Apple TV look: the cards as tabs across the top of one (◀ ▶ between them); null: a card of its own. */
    private var tabs: Array<String>? = null
    private var tabSources: List<Supplier<List<Row>>>? = null
    private var tab = 0
    private lateinit var tabText: Paint

    init {
        edge.style = Paint.Style.STROKE
    }

    fun size(scale: Float, width: Int, height: Int) {
        k = scale
        w = width
        h = height
        heading = Ui.text(Ui.displaySemibold, 38 * k, TEXT)
        line = Ui.text(Ui.semibold, 27 * k, TEXT)
        back = Ui.text(Ui.medium, 24 * k, 0xE6F5F5F7.toInt())
        back.textAlign = Paint.Align.RIGHT
        header = Ui.text(Ui.semibold, 24 * k, 0xE6F5F5F7.toInt())
        chip = Ui.text(Ui.semibold, 24 * k, TEXT)
        chip.textAlign = Paint.Align.CENTER
        tabText = Ui.text(Ui.semibold, 26 * k, TEXT)
        side = LinearGradient(w.toFloat(), 0f, w / 2f, 0f, 0xB8000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
    }

    fun open(): Boolean {
        return opened
    }

    fun show(heading: String?, rows: Supplier<List<Row>>?) {
        tabs = null
        openWith(heading, rows)
    }

    /** The cards [names] as tabs of one, as tvOS's player shows Info, Audio and Subtitles: [start] first. */
    fun showTabs(names: Array<String>, sources: List<Supplier<List<Row>>>, start: Int) {
        tabs = names
        tabSources = sources
        tab = Math.max(0, Math.min(names.size - 1, start))
        openWith(names[tab], sources[tab])
    }

    /** Another tab ([dir] -1 or 1), its rows from the top. */
    private fun toTab(dir: Int) {
        val tabs = tabs!!
        val to = Math.max(0, Math.min(tabs.size - 1, tab + dir))
        if (to == tab) return
        tab = to
        title = tabs[tab]
        source = tabSources!![tab]
        rows = source!!.get()
        focus = -1
        move(1)
        scroll.snap(target())
        LiveSpeech.say(view, title)
        view.invalidate()
    }

    private fun openWith(heading: String?, rows: Supplier<List<Row>>?) {
        title = heading
        source = rows
        reload()
        focus = -1
        move(1)
        scroll.snap(target())
        opened = true
        slide.snap(0f)
        slide.target = 1f
        if (focus >= 0) LiveSpeech.say(view, title + ", " + this.rows[focus].text)
        view.invalidate()
    }

    /** The rows again (a choice made), the focus where it was. */
    fun reload() {
        val source = source
        if (source != null) rows = source.get()
        if (focus >= rows.size || focus >= 0 && !rows[focus].takesFocus()) {
            focus = -1
            move(1)
        }
    }

    fun close() {
        opened = false
        slide.target = 0f
    }

    fun step(dt: Float): Boolean {
        return slide.step(dt) or scroll.step(dt)
    }

    private fun move(dir: Int) {
        var i = focus + dir
        while (i >= 0 && i < rows.size) {
            if (!rows[i].takesFocus()) {
                i += dir
                continue
            }
            focus = i
            scroll.target = target()
            return
        }
    }

    /** The room for the rows, under the title. */
    private fun room(): Float {
        return 1080 - 2 * EDGE - 2 * PAD - TITLE
    }

    private fun height(i: Int): Float {
        val one = rows[i]
        return if (one.header) HEAD + (if (i > 0) GROUP else 0f) else (if (one.sizes != null) ROW + GROUP else ROW) + GAP
    }

    private fun rowTop(index: Int): Float {
        var y = 0f
        var all = 0f
        for (i in rows.indices) all += height(i)
        for (i in 0 until index) y += height(i)
        // What's pinned goes to the bottom when everything fits.
        var i = 0
        while (i < rows.size && i <= index) {
            if (rows[i].pinned) {
                y += Math.max(0f, room() - all)
                break
            }
            i++
        }
        return y
    }

    /** How far the rows are scrolled for the focused one to be in the middle of the room. */
    private fun target(): Float {
        if (focus < 0 || rows.isEmpty()) return 0f
        val all = rowTop(rows.size - 1) + height(rows.size - 1)
        return Math.max(0f, Math.min(all - room(), rowTop(focus) + ROW / 2 - room() / 2))
    }

    /** ▲ ▼, ◀ ▶ on sizes, and OK; the rest of ◀ ▶ do nothing here; true for those, so they don't reach what's under it. */
    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val was = focus
                move(if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                if (focus != was) LiveSpeech.say(view, rows[focus].text)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val one = if (focus >= 0) rows[focus] else null
                if ((one == null || one.sizes == null) && tabs != null) {
                    toTab(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                    return true
                }
                if (one == null || one.sizes == null) return true
                val to = sizeStep(one.size, if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, one.sizes!!.size)
                if (to != one.size) {
                    one.pick!!.accept(to)
                    reload()
                    LiveSpeech.say(view, one.text + ", " + one.sizes!![to])
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (focus >= 0 && rows[focus].press != null) {
                    rows[focus].press!!.run()
                    if (opened) reload()
                }
                return true
            }
            else -> return false
        }
    }

    fun draw(c: Canvas) {
        fill.color = 0xFF000000.toInt()       // a shader takes its paint's alpha
        fill.shader = side
        c.drawRect(w / 2f, 0f, w.toFloat(), h.toFloat(), fill)
        fill.shader = null
        val a = Ui.clamp(slide.value)
        val x = w - (EDGE + W) * k + (1 - a) * 90 * k
        box.set(x, EDGE * k, x + W * k, h - EDGE * k)
        val rr = LiveTheme.sheetRound(k, 32f)
        fill.color = LiveTheme.sheet()
        fill.setShadowLayer(40 * k, 0f, 16 * k, 0x8C000000.toInt())
        c.drawRoundRect(box, rr, rr, fill)
        fill.clearShadowLayer()
        if (LiveTheme.sheetRim() != 0) {
            edge.strokeWidth = 1.5f * k
            edge.color = LiveTheme.sheetRim()
            c.drawRoundRect(box, rr, rr, edge)
        }
        val left = x + PAD * k
        val right = box.right - PAD * k
        var y = box.top + (PAD + 34) * k
        val backWord = Ui.tr("Voltar", "Back")
        val tabs = tabs
        if (tabs == null) c.drawText(ellipsize(title, heading, right - left - back.measureText(backWord) - 20 * k), left, y, heading)
        else {      // the tabs: the one shown lit on the focus' plate, the others in the page's quieter white
            var tx = left
            val ph = 52 * k
            val top = y - 37 * k
            for (i in tabs.indices) {
                val tw = tabText.measureText(tabs[i]) + 40 * k
                if (i == tab) {
                    fill.color = if (LiveTheme.appleGlass()) 0x52FFFFFF else LiveTheme.tile
                    c.drawRoundRect(tx, top, tx + tw, top + ph, ph / 2, ph / 2, fill)
                }
                tabText.color = if (i == tab && !LiveTheme.appleGlass()) LiveTheme.ink else if (i == tab) TEXT else 0xB3F5F5F7.toInt()
                c.drawText(tabs[i], tx + 20 * k, top + ph / 2 + 9 * k, tabText)
                tx += tw + 10 * k
            }
        }
        c.drawText(backWord, right, y, back)
        y = box.top + (PAD + TITLE) * k
        c.save()
        c.clipRect(x, y - 10 * k, box.right, box.bottom - 24 * k)
        val base = y - scroll.value * k
        for (i in rows.indices) {
            val one = rows[i]
            val top = base + rowTop(i) * k
            if (top + ROW * k < y - 10 * k || top > box.bottom) continue
            if (one.header) {
                c.drawText(ellipsize(one.text, header, right - left), left, top + ((if (i > 0) GROUP else 0f) + 30) * k, header)
            } else if (one.sizes != null) {
                drawSizes(c, one, i == focus, left, right, top)
            } else {
                drawRow(c, one, i == focus, left, right, top)
            }
        }
        c.restore()
    }

    private fun outline(c: Canvas, round: Float) {
        val out = 6 * k
        row.inset(-out, -out)
        edge.strokeWidth = 4 * k
        edge.color = LiveTheme.tile
        c.drawRoundRect(row, round + out, round + out, edge)
        row.inset(out, out)
    }

    private fun drawRow(c: Canvas, one: Row, on: Boolean, left: Float, right: Float, top: Float) {
        row.set(left, top, right, top + ROW * k)
        val round = LiveTheme.rowRound(k, 14f)
        // The Apple TV look: the row selected lifts (a little bigger, its shadow under it, a lighter plate), no ring.
        val lift = on && LiveTheme.apple()
        if (lift) {
            row.inset(-6 * k, -3 * k)
            fill.setShadowLayer(18 * k, 0f, 8 * k, 0x80000000.toInt())
        }
        // The whole Apple TV look: only what's selected is white; what's chosen has its tick.
        val white = if (LiveTheme.appleGlass()) on else one.checked
        fill.color = if (white) LiveTheme.tile else if (lift) 0x40F5F5F7 else 0x1AF5F5F7
        c.drawRoundRect(row, round, round, fill)
        fill.clearShadowLayer()
        if (on && !lift) outline(c, round)
        val mid = row.centerY()
        var end = right - 22 * k
        val ink = if (white) LiveTheme.ink else if (one.takesFocus()) TEXT else 0xE6F5F5F7.toInt()
        if (one.checked) {
            line.color = ink
            val mark = line.measureText("✓")
            c.drawText("✓", end - mark, mid + Ui.halfCap(line), line)
            end -= mark + 20 * k
        }
        if (one.toggle) {
            val tw = 68 * k
            val th = 38 * k
            val knob = 30 * k
            val gap = 4 * k
            val tl = end - tw
            fill.color = if (one.on) ON else OFF
            c.drawRoundRect(tl, mid - th / 2, end, mid + th / 2, th / 2, th / 2, fill)
            fill.color = TEXT
            c.drawCircle(if (one.on) end - gap - knob / 2 else tl + gap + knob / 2, mid, knob / 2, fill)
            end -= tw + 20 * k
        }
        line.color = ink
        c.drawText(ellipsize(one.text, line, end - left - 22 * k), left + 22 * k, mid + Ui.halfCap(line), line)
    }

    private fun drawSizes(c: Canvas, one: Row, on: Boolean, left: Float, right: Float, top: Float) {
        val sizes = one.sizes!!
        val mid = top + (GROUP + ROW / 2) * k
        line.color = TEXT
        var x = right - (sizes.size * CHIP_W + (sizes.size - 1) * CHIP_GAP) * k
        c.drawText(ellipsize(one.text, line, x - left - 12 * k), left, mid + Ui.halfCap(line), line)
        val round = LiveTheme.button(CHIP_H * k, LiveTheme.panelRound(12 * k))
        for (i in sizes.indices) {
            val chosen = i == one.size
            row.set(x, mid - CHIP_H / 2 * k, x + CHIP_W * k, mid + CHIP_H / 2 * k)
            val lift = on && chosen && LiveTheme.apple()       // the Apple TV look: lifted, its shadow, no ring
            if (lift) {
                row.inset(-4 * k, -4 * k)
                fill.setShadowLayer(14 * k, 0f, 6 * k, 0x80000000.toInt())
            }
            val white = chosen && (on || !LiveTheme.appleGlass())
            fill.color = if (white) LiveTheme.tile else if (chosen) 0x52FFFFFF else 0x1AF5F5F7
            c.drawRoundRect(row, round, round, fill)
            fill.clearShadowLayer()
            if (on && chosen && !lift) outline(c, round)
            chip.color = if (white) LiveTheme.ink else TEXT
            c.drawText(sizes[i], row.centerX(), mid + Ui.halfCap(chip), chip)
            x += (CHIP_W + CHIP_GAP) * k
        }
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        private const val W = 720f
        private const val EDGE = 72f
        private const val PAD = 40f
        private const val ROW = 64f
        private const val HEAD = 46f
        private const val GAP = 8f
        private const val GROUP = 18f
        private const val TITLE = 72f
        private const val CHIP_W = 72f
        private const val CHIP_H = 56f
        private const val CHIP_GAP = 8f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val ON = 0xFF34C759.toInt()
        private const val OFF = 0xFF4A4A50.toInt()

        /** The size a press of ◀ ▶ lands on. Pure. */
        @JvmStatic
        fun sizeStep(size: Int, dir: Int, count: Int): Int {
            return Math.max(0, Math.min(count - 1, size + dir))
        }
    }
}
