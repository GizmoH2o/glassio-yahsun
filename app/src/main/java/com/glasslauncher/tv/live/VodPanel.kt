package com.glasslauncher.tv.live

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager

/**
 * A panel at the right of what's played on demand: the sound and subtitles, the picture's shape, which of the provider's
 * files. The film goes on beside it, so each choice shows at once; OK chooses and it stays, Back closes it.
 */
internal class VodPanel(private val a: Activity, private val make: () -> List<Section>) : LiveDialog(a) {
    /** `turn`: ◀ ▶ (and OK, onwards) go through its values; else OK runs `press`. */
    class Row(@JvmField val name: String, @JvmField val value: String = "", @JvmField val on: Boolean = false,
        @JvmField val turn: ((Int) -> Unit)? = null, @JvmField val closes: Boolean = false, @JvmField val press: () -> Unit = {})

    /** `none`: said where it has no rows. */
    class Section(@JvmField val title: String, @JvmField val rows: List<Row>, @JvmField val none: String = "")

    private var sections = make()
    private var rows = sections.flatMap { it.rows }
    private var focus = 0
    private val page = Page()

    /** On that section's chosen row, else its first. */
    fun begin(section: Int): VodPanel {
        val s = sections.getOrNull(section)?.takeIf { it.rows.isNotEmpty() } ?: sections.firstOrNull { it.rows.isNotEmpty() } ?: return this
        focus = rows.indexOf(s.rows.firstOrNull { it.on } ?: s.rows[0])
        page.settle()
        return this
    }

    /** What it shows is another now. */
    fun refresh() {
        sections = make()
        rows = sections.flatMap { it.rows }
        focus = focus.coerceIn(0, maxOf(0, rows.size - 1))
        page.moved()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(page)
        window?.run {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        page.isFocusable = true
        page.requestFocus()
        LiveSpeech.say(page, sections.first().title + ". " + spoken())
    }

    private fun spoken(): String = rows.getOrNull(focus)?.let { LiveSpeech.join(it.name, it.value.ifEmpty { null }, if (it.on) Ui.tr("Selecionado", "Selected") else null) }.orEmpty()

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) cancel()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN || !isShowing || leaving()) return true
        val row = rows.getOrNull(focus) ?: return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val to = (focus + if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1).coerceIn(rows.indices)
                if (to != focus) {
                    focus = to
                    page.moved()
                    LiveSpeech.say(page, spoken())
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> row.turn?.let { turn(it, if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1) }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (e.repeatCount == 0) {
                if (row.turn != null) turn(row.turn, 1)
                else {
                    row.press()
                    if (row.closes) dismiss() else refresh()
                }
            }
        }
        return true
    }

    private fun turn(by: (Int) -> Unit, dir: Int) {
        by(dir)
        refresh()
        LiveSpeech.say(page, spoken())
    }

    // MARK: - The panel (1920 × 1080, k = width / 1920)

    private inner class Page : View(a) {
        private var k = 0f
        private var last = 0L
        private val appear = Spring.enter().also { it.target = 1f }
        private val plate = Spring.select()
        private val scroll = Spring.scroll()
        private val r = RectF()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private lateinit var head: Paint
        private lateinit var name: Paint
        private lateinit var value: Paint

        /** Where each row is from the top of what's in it, and how tall that all is. */
        private fun tops(): Pair<List<Float>, Float> {
            val out = ArrayList<Float>()
            var y = 0f
            for ((i, s) in sections.withIndex()) {
                if (i > 0) y += GAP
                y += HEAD
                if (s.rows.isEmpty()) y += ROW
                for (n in s.rows) {
                    out.add(y)
                    y += ROW
                }
            }
            return out to y
        }

        fun settle() {
            aim()
            plate.snap(plate.target)
            scroll.snap(scroll.target)
        }

        fun moved() {
            aim()
            invalidate()
        }

        private fun aim() {
            val (tops, all) = tops()
            val at = tops.getOrNull(focus) ?: return
            plate.target = at
            val room = minOf(all, MOST)
            // The row kept clear of the ends, so what's before and after it shows; the first with its heading.
            var s = scroll.target
            if (at - s < HEAD + ROW / 2) s = at - HEAD - ROW / 2
            if (at + ROW * 1.5f - s > room) s = at + ROW * 1.5f - room
            scroll.target = s.coerceIn(0f, maxOf(0f, all - room))
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            head = Ui.text(Ui.displaySemibold, 32 * k, -1)
            name = Ui.text(Ui.semibold, 28 * k, -1)
            value = Ui.text(Ui.medium, 24 * k, -1)
        }

        override fun onDraw(c: Canvas) {
            if (k == 0f) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L || now - last > 100) 1 / 60f else (now - last) / 1000f
            last = now
            var moving = false
            for (s in arrayOf(appear, plate, scroll)) moving = s.step(dt) || moving
            Marquee.moving = false
            Spring.aimed = false
            LiveTheme.overVideo { drawPanel(c) }
            if (moving || Marquee.moving || Spring.aimed) postInvalidateOnAnimation()
        }

        private fun drawPanel(c: Canvas) {
            val a = Ui.clamp(appear.value)
            val (tops, all) = tops()
            val room = minOf(all, MOST)
            val right = 1920 - EDGE
            val left = right - WIDE
            val bottom = 1080 - EDGE
            val top = bottom - room - 2 * PAD
            val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), Math.round(255 * a)) else c.save()
            c.translate((1 - a) * 60 * k, 0f)
            r.set(left * k, top * k, right * k, bottom * k)
            val round = LiveTheme.sheetRound(k, 32f)
            fill.color = LiveTheme.cardOverVideo()
            SoftShadow.draw(c, r, round, 48 * k, 16 * k, 0x80000000.toInt())
            c.drawRoundRect(r, round, round, fill)
            LiveTheme.rim(c, r, round, 1.5f * k)
            c.clipRect(left * k, (top + PAD - 8) * k, right * k, (bottom - PAD + 8) * k)
            c.translate(0f, (top + PAD - scroll.value) * k)
            val x = (left + 28) * k
            val e = (right - 28) * k
            if (rows.isNotEmpty()) {
                r.set(x, plate.value * k, e, (plate.value + ROW) * k)
                val rr = LiveTheme.button(r.height(), LiveTheme.rowRound(k, 18f)).coerceAtMost(LiveTheme.rowRound(k, 18f))
                fill.color = LiveTheme.tile
                c.drawRoundRect(r, rr, rr, fill)
            }
            var y = 0f
            var i = 0
            for ((n, s) in sections.withIndex()) {
                if (n > 0) y += GAP
                head.color = WHITE
                c.drawText(s.title, x + 24 * k, (y + 34) * k, head)
                y += HEAD
                if (s.rows.isEmpty()) {
                    value.color = QUIET
                    value.textAlign = Paint.Align.LEFT
                    Marquee.line(c, s.none, x + 24 * k, (y + ROW / 2) * k + Ui.halfCap(value), e - x - 48 * k, value, k)
                    y += ROW
                }
                for (row in s.rows) {
                    drawRow(c, row, x, e, tops[i], i == focus, Ui.clamp(1 - Math.abs(plate.value - tops[i]) / ROW))
                    i++
                    y += ROW
                }
            }
            c.restoreToCount(save)
        }

        private fun drawRow(c: Canvas, row: Row, x: Float, e: Float, top: Float, on: Boolean, near: Float) {
            val f = if (near > 0.5f) near else 0f
            val mid = (top + ROW / 2) * k
            val ink = LiveTheme.onTile(WHITE, f)
            if (row.on) Symbols.draw(context, c, "check", x + 40 * k, mid, 28 * k, ink)
            val said = if (row.turn != null && on) "◀  " + row.value + "  ▶" else row.value
            value.color = if (f > 0) LiveTheme.inkSoft() else QUIET
            value.textAlign = Paint.Align.RIGHT
            val room = (e - x) * 0.45f
            var vw = 0f
            if (said.isNotEmpty()) {
                vw = minOf(value.measureText(said), room)
                value.textAlign = Paint.Align.LEFT
                Marquee.line(c, said, e - 24 * k - vw, mid + Ui.halfCap(value), room, value, k, on)
                vw += 20 * k
            }
            name.color = ink
            Marquee.line(c, row.name, x + 74 * k, mid + Ui.halfCap(name), e - 24 * k - vw - x - 74 * k, name, k, on)
        }
    }

    companion object {
        const val EDGE = 48f
        const val WIDE = 660f
        private const val PAD = 36f
        private const val HEAD = 52f
        private const val ROW = 70f
        private const val GAP = 26f
        private const val MOST = 1080 - 2 * EDGE - 2 * PAD
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val QUIET = 0xFFC7C7CC.toInt()
    }
}
