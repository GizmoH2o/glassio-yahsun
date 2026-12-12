package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.max

/**
 * Settings' first screen: Settings and search at the top, three cards saying how the connection, the guide and the
 * subscription are, then the sections, three to a row, each with how it's set. The design's cards, corners and focus.
 * Also the cards the connection check and the Guide page are made of. Measurements in a 1920×1080 space.
 */
internal class LiveSettingsHome {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val fit = TextPaint()
    private lateinit var title: Paint
    private lateinit var big: Paint
    private lateinit var name: Paint
    private lateinit var note: Paint
    private lateinit var head: Paint
    private var k = 1f

    init {
        edge.style = Paint.Style.STROKE
    }

    fun size(scale: Float) {
        k = scale
        title = Ui.text(Ui.displaySemibold, 62 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        big = Ui.text(Ui.semibold, 34 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        name = Ui.text(Ui.semibold, 32 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        note = Ui.text(Ui.medium, 25 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        head = Ui.text(Ui.semibold, 25 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
    }

    /** `status`: {head, big, small} three times; `dots` their colors; `names`, `notes` the sections'. */
    fun draw(c: Canvas, focus: Int, status: Array<Array<String?>>, dots: IntArray, names: Array<String?>, notes: Array<String?>) {
        c.drawText(Ui.tr("Ajustes", "Settings"), X * k, 112 * k, title)
        r.set((R - 400) * k, 52 * k, R * k, 124 * k)
        card(c, r, focus == SEARCH, 18f)
        note.color = if (focus == SEARCH) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
        c.drawText(Ui.tr("Buscar nos ajustes", "Search settings"), r.left + 30 * k, r.centerY() + Ui.halfCap(note), note)
        for (i in 0 until 3) {
            val x = X + i * (COLUMN + GAP)
            r.set(x * k, STATUS_Y * k, (x + COLUMN) * k, (STATUS_Y + STATUS_H) * k)
            val on = i == focus
            card(c, r, on, 22f)
            val tx = r.left + 30 * k
            val room = r.width() - 60 * k
            head.color = if (on) onFocus() else LiveTheme.pg(0xE6FFFFFF.toInt())
            c.drawText(ellipsize(status[i][0], head, room), tx, r.top + 52 * k, head)
            big.color = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
            var bx = tx
            if (dots[i] != NONE) {
                fill.color = if (on) LiveTheme.ink else dots[i]
                c.drawCircle(tx + 10 * k, r.top + 100 * k, 10 * k, fill)
                bx += 34 * k
            }
            c.drawText(ellipsize(status[i][1], big, room - (bx - tx)), bx, r.top + 112 * k, big)
            note.color = if (on) onFocus() else LiveTheme.pg(0xE6FFFFFF.toInt())
            c.drawText(ellipsize(status[i][2], note, room), tx, r.top + 154 * k, note)
        }
        for (i in names.indices) {
            val x = X + i % 3 * (COLUMN + GAP)
            val y = GRID_Y + i / 3 * (CELL_H + GAP)
            r.set(x * k, y * k, (x + COLUMN) * k, (y + CELL_H) * k)
            val on = i + FIRST_SECTION == focus
            card(c, r, on, 22f)
            name.color = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
            note.color = if (on) onFocus() else LiveTheme.pg(0xE6FFFFFF.toInt())
            val room = r.width() - 60 * k
            c.drawText(ellipsize(names[i], name, room), r.left + 30 * k, r.centerY() - 6 * k, name)
            c.drawText(ellipsize(notes[i], note, room), r.left + 30 * k, r.centerY() + 38 * k, note)
        }
    }

    /** A card at `box`: the focus' color when `on`, a little bigger; else the design's card and edge. */
    fun card(c: Canvas, box: RectF, on: Boolean, radius: Float) {
        val rr = LiveTheme.panelRound(radius * k)
        if (on) {
            box.inset(-5 * k, -5 * k)
            fill.color = LiveTheme.tile
            fill.setShadowLayer(24 * k, 0f, 10 * k, 0x80000000.toInt())
            c.drawRoundRect(box, rr, rr, fill)
            fill.clearShadowLayer()
            box.inset(5 * k, 5 * k)
            return
        }
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
        c.drawRoundRect(box, rr, rr, fill)
        fill.color = LiveTheme.pg(0x14FFFFFF)
        c.drawRoundRect(box, rr, rr, fill)
        if (LiveTheme.sheetRim() != 0) {
            edge.strokeWidth = 1.5f * k
            edge.color = LiveTheme.sheetRim()
            c.drawRoundRect(box, rr, rr, edge)
        }
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        const val SEARCH = -1
        const val FIRST_SECTION = 3
        const val TOTAL = 12
        const val GOOD = 0xFF46D369.toInt()
        const val WARN = 0xFFFFB340.toInt()
        const val BAD = 0xFFFF6961.toInt()
        const val NONE = 0
        private const val X = 96f
        private const val R = 1824f
        private const val GAP = 20f
        private const val COLUMN = (R - X - 2 * GAP) / 3
        private const val STATUS_Y = 160f
        private const val STATUS_H = 186f
        private const val GRID_Y = 366f
        private const val CELL_H = 204f

        /** Where the focus goes from `f` by a step of `dx` or `dy`. Pure. */
        @JvmStatic
        fun move(f: Int, dx: Int, dy: Int): Int {
            if (f == SEARCH) return if (dy > 0) FIRST_SECTION - 1 else SEARCH
            if (dx != 0) {
                val to = f + dx
                return if (to < 0 || to >= TOTAL || to / 3 != f / 3) f else to
            }
            if (dy < 0) return if (f < 3) SEARCH else f - 3
            if (dy > 0) return if (f + 3 >= TOTAL) f else f + 3
            return f
        }

        /** Whether search words `query` fit any of `names` (a row, its section, its group). Pure. */
        @JvmStatic
        fun found(query: String?, vararg names: String?): Boolean {
            val q = Xtream.fold(query)
            for (name in names) if (Xtream.fold(name).contains(q)) return true
            return false
        }

        /** Quieter words on the focus: the ink itself a little see-through, so they read on a colored focus too. */
        private fun onFocus(): Int = Ui.alpha(LiveTheme.ink, 0.86f)
    }
}
