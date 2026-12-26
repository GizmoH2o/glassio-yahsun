package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.KeyEvent
import java.util.function.Supplier

/**
 * The card at the right of the player for More, drawn over the video, which keeps playing: a title, then rows, some of
 * them switches. The design's card, edge and corners. ▲ ▼ move, OK presses, Back closes. Rows are asked for again after
 * a press, so a change shows at once.
 */
internal class LivePlayerPanel(private val view: LiveView) {
    class Row(@JvmField val text: String?, @JvmField var press: Runnable?) {
        @JvmField var toggle = false
        @JvmField var on = false

        /** A switch. */
        fun toggle(on: Boolean): Row {
            toggle = true
            this.on = on
            return this
        }
    }

    private val slide = Spring.enter()
    private val scroll = Spring.scroll()
    private val box = RectF()
    private val row = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var heading: Paint
    private lateinit var line: Paint
    private lateinit var back: Paint
    private var side: Shader? = null
    private var k = 1f
    private var w = 0
    private var h = 0
    private var opened = false
    private var title: String? = ""
    private var source: Supplier<List<Row>>? = null
    private var rows: List<Row> = ArrayList()
    private var focus = 0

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
        side = LinearGradient(w.toFloat(), 0f, w / 2f, 0f, 0xB8000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
    }

    fun open(): Boolean {
        return opened
    }

    fun show(heading: String?, rows: Supplier<List<Row>>?) {
        openWith(heading, rows)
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
        if (focus >= rows.size || focus >= 0 && rows[focus].press == null) {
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
            if (rows[i].press == null) {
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

    private fun rowTop(index: Int): Float = index * (ROW + GAP)

    /** How far the rows are scrolled for the focused one to be in the middle of the room. */
    private fun target(): Float {
        if (focus < 0 || rows.isEmpty()) return 0f
        val all = rowTop(rows.size)
        return Math.max(0f, Math.min(all - room(), rowTop(focus) + ROW / 2 - room() / 2))
    }

    /** ▲ ▼ and OK; ◀ ▶ do nothing here; true for those, so they don't reach what's under it. */
    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val was = focus
                move(if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                if (focus != was) LiveSpeech.say(view, rows[focus].text)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true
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
        SoftShadow.draw(c, box, rr, 40 * k, 16 * k, 0x8C000000.toInt())
        c.drawRoundRect(box, rr, rr, fill)
        if (LiveTheme.sheetRim() != 0) {
            edge.strokeWidth = 1.5f * k
            edge.color = LiveTheme.sheetRim()
            c.drawRoundRect(box, rr, rr, edge)
        }
        val left = x + PAD * k
        val right = box.right - PAD * k
        var y = box.top + (PAD + 34) * k
        val backWord = Ui.tr("Voltar", "Back")
        Marquee.line(c, title, left, y, right - left - back.measureText(backWord) - 20 * k, heading, k, true)
        c.drawText(backWord, right, y, back)
        y = box.top + (PAD + TITLE) * k
        c.save()
        c.clipRect(x, y - 10 * k, box.right, box.bottom - 24 * k)
        val base = y - scroll.value * k
        for (i in rows.indices) {
            val one = rows[i]
            val top = base + rowTop(i) * k
            if (top + ROW * k < y - 10 * k || top > box.bottom) continue
            drawRow(c, one, i == focus, left, right, top)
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
            SoftShadow.draw(c, row, round, 18 * k, 8 * k, 0x80000000.toInt())
        }
        // The whole Apple TV look: what's selected is white.
        val white = on && LiveTheme.appleGlass()
        fill.color = if (white) LiveTheme.tile else if (lift) 0x40F5F5F7 else 0x1AF5F5F7
        c.drawRoundRect(row, round, round, fill)
        if (on && !lift) outline(c, round)
        val mid = row.centerY()
        var end = right - 22 * k
        val ink = if (white) LiveTheme.ink else if (one.press != null) TEXT else 0xE6F5F5F7.toInt()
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
        Marquee.line(c, one.text, left + 22 * k, mid + Ui.halfCap(line), end - left - 22 * k, line, k, on)
    }

    companion object {
        private const val W = 720f
        private const val EDGE = 72f
        private const val PAD = 40f
        private const val ROW = 64f
        private const val GAP = 8f
        private const val TITLE = 72f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val ON = 0xFF34C759.toInt()
        private const val OFF = 0xFF4A4A50.toInt()
    }
}
