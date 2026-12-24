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
import kotlin.math.max
import kotlin.math.min

/**
 * Settings' Look: what's playing, large, with the player of the design in focus drawn over it, that design's name and
 * words beside it with the times of day, and every design in a row underneath. ◀ ▶ go through the designs and the
 * preview follows; OK uses one. Measurements in a 1920×1080 space.
 */
internal class LiveSettingsGallery(private val view: LiveView, private val cards: LiveSettingsHome, private val host: Host) {
    /** What the gallery asks of the settings. */
    interface Host {
        fun use(style: Int)

        /** A time-of-day row pressed: 0 morning, 1 night, 2 late night. */
        fun timeRow(row: Int)

        fun moreOptions()
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val fit = TextPaint()
    private lateinit var title: Paint
    private lateinit var name: Paint
    private lateinit var label: Paint
    private lateinit var value: Paint
    private lateinit var hint: Paint
    private lateinit var showTitle: Paint
    private lateinit var showSub: Paint
    private lateinit var tab: Paint
    private lateinit var pill: Paint
    private lateinit var words: TextPaint
    private var about: StaticLayout? = null
    private var aboutShown: String? = null
    private var k = 1f
    private var place = 0
    /** The designs in the row (the first few and those in use, or every one); while not all, a More designs tile after them. */
    private var styles = IntArray(0)
    private var all = false
    private var first = 0
    private var row = TILES
    /** Each design's colors {card, focus, ink}, read as it opens (reading them every frame would switch designs 15 times). */
    private val colors = Array(LiveTheme.STYLES) { IntArray(3) }

    init {
        edge.style = Paint.Style.STROKE
    }

    fun size(scale: Float) {
        k = scale
        title = Ui.text(Ui.displaySemibold, 44 * k, 0xFFFFFFFF.toInt())
        name = Ui.text(Ui.displaySemibold, 40 * k, 0xFFFFFFFF.toInt())
        label = Ui.text(Ui.semibold, 27 * k, 0xFFFFFFFF.toInt())
        value = Ui.text(Ui.medium, 26 * k, 0xFFFFFFFF.toInt())
        value.textAlign = Paint.Align.RIGHT
        hint = Ui.text(Ui.medium, 25 * k, 0xE6FFFFFF.toInt())
        hint.textAlign = Paint.Align.RIGHT
        showTitle = Ui.text(Ui.displaySemibold, 48 * k, 0xFFFFFFFF.toInt())
        showSub = Ui.text(Ui.medium, 23 * k, 0xFFFFFFFF.toInt())
        tab = Ui.text(Ui.semibold, 21 * k, 0xFFFFFFFF.toInt())
        pill = Ui.badge(Ui.semibold, 18 * k, 0xFFFFFFFF.toInt())
        words = TextPaint(Ui.text(Ui.regular, 26 * k, 0xF2FFFFFF.toInt()))
        about = null
    }

    fun open() {
        all = false
        styles = LiveTheme.listed(false, LiveTheme.used())
        place = max(0, styles.indexOf(LiveTheme.style()))
        first = LiveRail.window(place, count(), VISIBLE, max(0, place - VISIBLE / 2))
        row = TILES
        for (i in 0 until LiveTheme.STYLES) {
            val one = colors[i]
            LiveTheme.asStyle(i) {
                one[0] = (LiveTheme.card and 0x00FFFFFF) or 0xFF000000.toInt()
                one[1] = LiveTheme.tile
                one[2] = LiveTheme.ink
            }
        }
    }

    private fun count(): Int = styles.size + if (all) 0 else 1

    private fun onMore(): Boolean = place >= styles.size

    /** Every design, the focus on the first that wasn't there. */
    private fun showAll() {
        val had = styles
        all = true
        styles = LiveTheme.listed(true, had)
        place = max(0, styles.indexOfFirst { it !in had })
        first = LiveRail.window(place, count(), VISIBLE, first)
        LiveSpeech.say(view, LiveTheme.styleName(styles[place]))
    }

    fun key(code: Int) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (row == TILES) {
                place = max(0, min(count() - 1, place + if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1))
                first = LiveRail.window(place, count(), VISIBLE, first)
                LiveSpeech.say(view, if (onMore()) moreDesigns() else LiveTheme.styleName(styles[place]))
            }
            KeyEvent.KEYCODE_DPAD_UP -> row = moveRow(row, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> row = moveRow(row, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (row == TILES && onMore()) showAll()
                else if (row == TILES) host.use(styles[place])
                else if (row == TILES - 1) host.moreOptions()
                else host.timeRow(row)
            }
            else -> {}
        }
        view.invalidate()
    }

    /** `box`: the live window; `show`, `sub`: what's playing; `times`: the rows' values. */
    fun draw(c: Canvas, box: RectF, show: String?, sub: String?, times: Array<String?>) {
        c.drawText(Ui.tr("Aparência", "Look"), X * k, 96 * k, title)
        if (!onMore()) c.drawText(Ui.tr("OK para usar  ·  Vale para todo o app", "OK uses it  ·  The whole app follows"), R * k, 92 * k, hint)
        val style = if (onMore()) LiveTheme.style() else styles[place]       // on More: the one in use
        LiveTheme.asStyle(style) { drawPreview(c, box, show, sub) }
        drawColumn(c, style, times)
        val last = min(count(), first + VISIBLE)
        for (i in first until last) drawTile(c, i, i - first)
    }

    /** The player as the design in focus has it, over the video. */
    private fun drawPreview(c: Canvas, box: RectF, show: String?, sub: String?) {
        c.save()
        c.clipRect(box)
        val base = LiveTheme.bg and 0x00FFFFFF
        val apple = LiveTheme.appleGlass()
        val fadeTop = box.bottom - (if (apple) 480 else 410) * k
        fill.shader = LinearGradient(0f, fadeTop, 0f, box.bottom, intArrayOf(base, 0xE6000000.toInt() or base, 0xFA000000.toInt() or base),
            floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        fill.color = 0xFF000000.toInt()
        c.drawRect(box.left, fadeTop, box.right, box.bottom, fill)
        fill.shader = null
        val left = box.left + 40 * k
        val right = box.right - 40 * k
        val plateTop = box.bottom - 310 * k
        if (apple) { drawApplePlayer(c, left, right, box.right, box.bottom - 370 * k, show, sub); c.restore(); return }
        when (LiveTheme.infoBar()) {
            LiveTheme.BAR_CARD -> {
                r.set(box.left + 18 * k, plateTop - 22 * k, box.right - 18 * k, box.bottom - 18 * k)
                val rr = LiveTheme.panelRound(28 * k)
                fill.color = (LiveTheme.bgTop and 0x00FFFFFF) or 0xB3000000.toInt()
                c.drawRoundRect(r, rr, rr, fill)
                edge.strokeWidth = 1.5f * k
                edge.color = 0x40FFFFFF
                c.drawRoundRect(r, rr, rr, edge)
            }
            LiveTheme.BAR_BAND_LINE, LiveTheme.BAR_BAND -> {
                fill.color = (LiveTheme.bgTop and 0x00FFFFFF) or 0xF5000000.toInt()
                c.drawRect(box.left, plateTop - 22 * k, box.right, box.bottom, fill)
                if (LiveTheme.infoBar() == LiveTheme.BAR_BAND_LINE) {
                    fill.color = LiveTheme.tile
                    c.drawRect(box.left, plateTop - 22 * k, box.right, plateTop - 18 * k, fill)
                }
            }
            else -> {}
        }
        var y = plateTop + 20 * k
        val live = Ui.tr("AO VIVO", "LIVE")
        val pw = pill.measureText(live) + 26 * k
        r.set(left, y - 16 * k, left + pw, y + 16 * k)
        fill.color = LiveTheme.accent
        c.drawRoundRect(r, 16 * k, 16 * k, fill)
        c.drawText(live, left + 13 * k, y + Ui.halfCap(pill), pill)
        y += 80 * k
        c.drawText(ellipsize(show, showTitle, right - left), left, y, showTitle)
        y += 42 * k
        c.drawText(ellipsize(sub, showSub, right - left), left, y, showSub)
        y += 34 * k
        fill.color = 0x40FFFFFF
        c.drawRoundRect(left, y, right, y + 6 * k, 3 * k, 3 * k, fill)
        fill.color = LiveTheme.text
        c.drawRoundRect(left, y, left + (right - left) * 0.7f, y + 6 * k, 3 * k, 3 * k, fill)
        y += 26 * k
        val tabs = arrayOf(Ui.tr("Info", "Info"), Ui.tr("Canais", "Channels"), Ui.tr("Áudio", "Audio"))
        var x = left
        val rr = LiveTheme.button(48 * k, LiveTheme.panelRound(12 * k))
        for (i in tabs.indices) {
            val tw = tab.measureText(tabs[i]) + 44 * k
            r.set(x, y, x + tw, y + 48 * k)
            fill.color = if (i == 0) LiveTheme.tile else (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
            c.drawRoundRect(r, rr, rr, fill)
            tab.color = if (i == 0) LiveTheme.ink else 0xFFFFFFFF.toInt()
            c.drawText(tabs[i], x + 22 * k, r.centerY() + Ui.halfCap(tab), tab)
            x = r.right + 10 * k
        }
        c.restore()
    }

    /** The player with the Apple TV look, the same in every design: round buttons, the line with its knob, the groups and the channels' cards. */
    private fun drawApplePlayer(c: Canvas, left: Float, right: Float, cut: Float, top: Float, show: String?, sub: String?) {
        val white = showTitle.color
        var y = top
        val live = Ui.tr("AO VIVO", "LIVE")
        r.set(left, y - 16 * k, left + pill.measureText(live) + 26 * k, y + 16 * k)
        fill.color = LiveTheme.accent
        val pr = Math.min(16 * k, LiveTheme.panelRound(16 * k))
        c.drawRoundRect(r, pr, pr, fill)
        c.drawText(live, left + 13 * k, y + Ui.halfCap(pill), pill)
        // The four round buttons, at the right of the show.
        for (i in 0 until 4) {
            fill.color = 0x4DFFFFFF
            c.drawCircle(right - (26 + i * 64) * k, y + 52 * k, 26 * k, fill)
            fill.color = 0xE6FFFFFF.toInt()
            c.drawCircle(right - (26 + i * 64) * k, y + 52 * k, 8 * k, fill)
        }
        y += 74 * k
        c.drawText(ellipsize(show, showTitle, right - left - 290 * k), left, y, showTitle)
        y += 38 * k
        c.drawText(ellipsize(sub, showSub, right - left - 290 * k), left, y, showSub)
        y += 34 * k
        fill.color = 0x40FFFFFF
        c.drawRoundRect(left, y - 3 * k, right, y + 3 * k, 3 * k, 3 * k, fill)
        fill.color = 0x99FFFFFF.toInt()
        val at = left + (right - left) * 0.7f
        c.drawRoundRect(left, y - 3 * k, at, y + 3 * k, 3 * k, 3 * k, fill)
        fill.color = white
        c.drawCircle(at, y, 9 * k, fill)
        // The groups: the one in use, in the selection's colour.
        y += 28 * k
        val gr = LiveTheme.button(40 * k, LiveTheme.panelRound(12 * k))
        var x = left
        val groups = arrayOf(Ui.tr("Recentes", "Recent"), Ui.tr("Canais", "Channels"), Ui.tr("Todos", "All"))
        for (i in groups.indices) {
            r.set(x, y, x + tab.measureText(groups[i]) + 36 * k, y + 40 * k)
            fill.color = if (i == 0) LiveTheme.tile else (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
            c.drawRoundRect(r, gr, gr, fill)
            tab.color = if (i == 0) LiveTheme.ink else white
            c.drawText(groups[i], x + 18 * k, r.centerY() + Ui.halfCap(tab), tab)
            x = r.right + 10 * k
        }
        // The channels' cards, the first one selected (bars stand for the text); the row goes on past the edge.
        y += 56 * k
        val cr = LiveTheme.cellRound(k)
        x = left
        var first = true
        while (x < cut) {
            r.set(x, y, x + 214 * k, y + 120 * k)
            fill.color = if (first) LiveTheme.tile else (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
            c.drawRoundRect(r, cr, cr, fill)
            fill.color = ((if (first) LiveTheme.ink else white) and 0x00FFFFFF) or 0xCC000000.toInt()
            c.drawRoundRect(x + 18 * k, y + 18 * k, x + 74 * k, y + 46 * k, 6 * k, 6 * k, fill)
            c.drawRoundRect(x + 18 * k, y + 64 * k, x + 160 * k, y + 76 * k, 6 * k, 6 * k, fill)
            fill.color = (fill.color and 0x00FFFFFF) or 0x66000000
            c.drawRoundRect(x + 18 * k, y + 90 * k, x + 196 * k, y + 95 * k, 2 * k, 2 * k, fill)
            first = false
            x = r.right + 14 * k
        }
    }

    private fun drawColumn(c: Canvas, style: Int, times: Array<String?>) {
        val x = COLUMN_X * k
        val width = (R - COLUMN_X) * k
        c.drawText(ellipsize(if (onMore()) Ui.tr("Mais designs", "More designs") else LiveTheme.styleName(style), name, width), x, 170 * k, name)
        val text = if (onMore()) moreDesigns() else LiveTheme.styleAbout(style)
        if (about == null || !text.equals(aboutShown)) {
            aboutShown = text
            about = StaticLayout.Builder.obtain(text, 0, text.length, words, max(1, Math.round(width)))
                .setLineSpacing(0f, 1.12f).setMaxLines(5).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        c.save()
        c.translate(x, 192 * k)
        about!!.draw(c)
        c.restore()
        hint.textAlign = Paint.Align.LEFT
        c.drawText(Ui.tr("Por hora do dia", "By time of day"), x, (ROW_Y - 16) * k, hint)
        hint.textAlign = Paint.Align.RIGHT
        val names = arrayOf(Ui.tr("De manhã", "Morning"), Ui.tr("À noite", "Night"), Ui.tr("De madrugada", "Late night"), Ui.tr("Mais opções", "More options"))
        for (i in names.indices) {
            val top = ROW_Y + i * ROW_STEP
            r.set(x, top * k, x + width, (top + ROW_H) * k)
            val on = row == i
            cards.card(c, r, on, 14f)
            label.color = if (on) LiveTheme.ink else 0xFFFFFFFF.toInt()
            c.drawText(names[i], r.left + 24 * k, r.centerY() + Ui.halfCap(label), label)
            if (i < times.size) {
                value.color = if (on) LiveTheme.ink else 0xFFFFFFFF.toInt()
                c.drawText(ellipsize(times[i], value, width * 0.5f), r.right - 24 * k, r.centerY() + Ui.halfCap(value), value)
            }
        }
        label.color = 0xFFFFFFFF.toInt()
        value.color = 0xFFFFFFFF.toInt()
    }

    private fun drawTile(c: Canvas, i: Int, slot: Int) {
        val left = (X + slot * (TILE_W + TILE_GAP)) * k
        val top = TILE_Y * k
        r.set(left, top, left + TILE_W * k, top + TILE_H * k)
        val rr = LiveTheme.rowRound(k, 16f)
        val s = if (i < styles.size) styles[i] else -1
        fill.color = if (s < 0) 0x14FFFFFF else colors[s][0]
        c.drawRoundRect(r, rr, rr, fill)
        fill.color = 0x14FFFFFF
        c.drawRoundRect(r, rr, rr, fill)
        if (s < 0) drawMore(c, RectF(r.left, r.top, r.right, r.bottom - 50 * k))
        else {
            fill.color = colors[s][1]
            c.drawRoundRect(r.left + 18 * k, r.bottom - 76 * k, r.left + 88 * k, r.bottom - 66 * k, 5 * k, 5 * k, fill)
        }
        label.textSize = Ui.step(24 * k)
        label.color = 0xFFFFFFFF.toInt()
        c.drawText(ellipsize(if (s < 0) Ui.tr("Mais designs", "More designs") else LiveTheme.styleName(s), label, r.width() - 36 * k), r.left + 18 * k, r.bottom - 26 * k, label)
        label.textSize = Ui.step(27 * k)
        if (s == LiveTheme.style()) {
            value.color = 0xFFFFFFFF.toInt()
            c.drawText("✓", r.right - 18 * k, r.top + 40 * k, value)
        }
        if (i == place) {
            edge.strokeWidth = (if (row == TILES) 5 else 2) * k
            edge.color = if (row == TILES) LiveTheme.tile else 0x80FFFFFF.toInt()
            r.inset(-3 * k, -3 * k)
            c.drawRoundRect(r, rr, rr, edge)
        }
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        /** The rows above the designs: morning, night, late night, more options; TILES: the designs themselves. */
        const val TILES = 4
        @JvmField val BOX = floatArrayOf(96f, 124f, 1160f, 652f)
        private const val VISIBLE = 7
        private val X: Float get() = LiveTheme.edge()
        private val R: Float get() = LiveTheme.right()
        private const val COLUMN_X = 1288f
        private const val TILE_Y = 806f
        private const val TILE_H = 196f
        private const val TILE_GAP = 16f
        private val TILE_W: Float get() = (R - X - (VISIBLE - 1) * TILE_GAP) / VISIBLE
        private const val ROW_Y = 412f
        private const val ROW_H = 68f
        private const val ROW_STEP = 76f

        /** More designs, as a picture: the colors of some of them, in dots. */
        fun drawMore(c: Canvas, r: RectF) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val n = MORE.size
            val d = min(r.height() * 0.3f, r.width() / (n * 1.5f))
            for (i in 0 until n) {
                p.color = MORE[i]
                c.drawCircle(r.centerX() + (i - (n - 1) / 2f) * d * 1.4f, r.centerY(), d / 2, p)
            }
        }
        private val MORE = intArrayOf(0xFF1E7BF2.toInt(), 0xFFFFC21A.toInt(), 0xFF1CE783.toInt(), 0xFF16C7B0.toInt(), 0xFFE5A00D.toInt())

        /** Where the focus goes from row `f` by `dy`. Pure. */
        @JvmStatic
        fun moveRow(f: Int, dy: Int): Int = max(0, min(TILES, f + dy))
    }
}

/** More designs' line. */
internal fun moreDesigns(): String = Ui.tr("NOW, Sky, Sling, Hulu, Prime Video, Disney+, Max, Plex, Pluto TV e o seu.", "NOW, Sky, Sling, Hulu, Prime Video, Disney+, Max, Plex, Pluto TV and your own.")

/** More designs' place in a list of designs. */
internal const val MORE_DESIGNS = -2
