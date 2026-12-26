package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.KeyEvent
import java.util.function.Supplier

/**
 * The player's settings along the bottom of the picture, which goes on playing above them: a row of tiles (captions,
 * sound, source…), each with what it's set to, and over the row what the one selected can be set to. ◀ ▶ move along
 * either, ▲ or OK goes up to the choices, ▼ back down, OK sets one, Back closes. What the tiles say is asked for again
 * after a press and each second, so a choice (and a channel's tracks, once they come) shows at once.
 */
internal class LivePlayerTray(private val view: LiveView) {
    /** What a setting can be: its words, whether it is that now, what OK does, a line about it. */
    class Choice(@JvmField val text: String, @JvmField val chosen: Boolean, @JvmField val about: String, @JvmField val pick: Runnable)

    /** A setting: its name over its choices, or `note` when it has none here; with choices, the note is the line over them. */
    class Group(@JvmField val name: String, @JvmField val choices: List<Choice>, @JvmField val note: String = "")

    /** A tile; `press`: what OK does on one without settings of its own. */
    class Tile(@JvmField val name: String, @JvmField val icon: String, @JvmField val value: String, @JvmField val groups: List<Group>,
               @JvmField val press: Runnable? = null)

    private val slide = Spring.enter()
    private val scroll = Spring.scroll()
    private val grow = Spring.select(1f)
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var name: Paint
    private lateinit var value: Paint
    private lateinit var head: Paint
    private lateinit var about: Paint
    private lateinit var pill: Paint
    private lateinit var shade: Shader
    private var k = 1f
    private var w = 0
    private var h = 0
    private var opened = false
    private var source: Supplier<List<Tile>>? = null
    private var tiles: List<Tile> = ArrayList()
    private var readAt = 0L
    private var tile = 0
    /** On the choices: which, counted through the tile's settings; -1: on the tiles. */
    private var at = -1

    init {
        edge.style = Paint.Style.STROKE
    }

    fun size(scale: Float, width: Int, height: Int) {
        k = scale
        w = width
        h = height
        name = Ui.text(Ui.semibold, 27 * k, TEXT)
        value = Ui.text(Ui.medium, 24 * k, TEXT)
        head = Ui.text(Ui.medium, 24 * k, TEXT)
        head.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        about = Ui.text(Ui.medium, 24 * k, TEXT)
        about.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        pill = Ui.text(Ui.semibold, 26 * k, TEXT)
        pill.textAlign = Paint.Align.CENTER
        val base = LiveTheme.bg and 0x00FFFFFF
        shade = LinearGradient(0f, SHADE * k, 0f, h.toFloat(), intArrayOf(base, 0xD9000000.toInt() or base, 0xF5000000.toInt() or base),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
    }

    fun open(): Boolean = opened

    /** Opens on tile `start`; `choosing`: straight on its choices. */
    fun show(start: Int, choosing: Boolean, tiles: Supplier<List<Tile>>) {
        source = tiles
        this.tiles = tiles.get()
        readAt = SystemClock.uptimeMillis()
        tile = Math.max(0, Math.min(this.tiles.size - 1, start))
        at = if (choosing) enter(choices().map { it.chosen }) else -1
        scroll.snap(target())
        grow.snap(1f)
        opened = true
        slide.snap(0f)
        slide.target = 1f
        speak()
        view.invalidate()
    }

    fun close() {
        opened = false
        slide.target = 0f
    }

    fun step(dt: Float): Boolean = slide.step(dt) or scroll.step(dt) or grow.step(dt)

    /** Whether the focus is on a choice of setting `group` of tile `of`. */
    fun on(of: Int, group: Int): Boolean {
        if (!opened || at < 0 || tile != of) return false
        var i = at
        for ((n, g) in tiles[tile].groups.withIndex()) {
            if (i < g.choices.size) return n == group
            i -= g.choices.size
        }
        return false
    }

    private fun choices(): List<Choice> = tiles[tile].groups.flatMap { it.choices }

    /** The tiles again, the focus where it was as far as it still can be. */
    private fun reload() {
        val before = tiles[tile].groups.map { g -> g.choices.map { it.text } }
        tiles = source!!.get()
        readAt = SystemClock.uptimeMillis()
        at = stay(before, tiles[tile].groups.map { g -> g.choices.map { it.text } }, at)
        scroll.target = target()
    }

    /** What there is to say of the tile's settings that have choices. */
    private fun noteOver(t: Tile): String = t.groups.firstOrNull { it.choices.isNotEmpty() && it.note.isNotEmpty() }?.note ?: ""

    private fun speak() {
        val t = tiles[tile]
        if (at < 0) {
            val note = noteOver(t)
            LiveSpeech.say(view, t.name + ", " + t.value + (if (note.isEmpty()) "" else ", $note"))
            return
        }
        var i = at
        for (g in t.groups) {
            if (i < g.choices.size) {
                LiveSpeech.say(view, g.name + ", " + g.choices[i].text)
                return
            }
            i -= g.choices.size
        }
    }

    /** ◀ ▶ ▲ ▼ and OK, all taken, so they don't reach what's under it; false for the rest. */
    fun key(code: Int): Boolean {
        val wasTile = tile
        val wasAt = at
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (at < 0) tile = Math.max(0, Math.min(tiles.size - 1, tile + dir))
                else at = Math.max(0, Math.min(choices().size - 1, at + dir))
            }
            KeyEvent.KEYCODE_DPAD_UP -> if (at < 0) at = enter(choices().map { it.chosen })
            KeyEvent.KEYCODE_DPAD_DOWN -> at = -1
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                val press = tiles[tile].press
                if (at >= 0) {
                    choices()[at].pick.run()
                    if (opened) reload()
                    view.invalidate()
                    return true
                }
                if (press != null) {
                    press.run()
                    return true
                }
                at = enter(choices().map { it.chosen })
            }
            else -> return false
        }
        if (tile == wasTile && at == wasAt) return true
        if (tile != wasTile) scroll.snap(target()) else scroll.target = target()
        grow.snap(0f)
        grow.target = 1f
        speak()
        view.invalidate()
        return true
    }

    private fun pillW(c: Choice): Float = pill.measureText(c.text) / k + 2 * PILL_PAD

    /** A setting's width: its choices, or its name or its note when that's longer. */
    private fun groupW(g: Group): Float {
        var row = -PILL_GAP
        for (c in g.choices) row += pillW(c) + PILL_GAP
        if (g.choices.isEmpty()) row = about.measureText(g.note) / k
        return Math.max(row, head.measureText(g.name) / k)
    }

    /** How far the choices have gone along for the one selected to show. */
    private fun target(): Float {
        if (at < 0) return 0f
        var x = 0f
        var i = 0
        var left = 0f
        var right = 0f
        for (g in tiles[tile].groups) {
            var px = x
            for (c in g.choices) {
                if (i == at) {
                    left = px
                    right = px + pillW(c)
                }
                px += pillW(c) + PILL_GAP
                i++
            }
            x += groupW(g) + GROUP_GAP
        }
        return along(left, right, x - GROUP_GAP, RIGHT - LEFT)
    }

    fun draw(c: Canvas) {
        if (SystemClock.uptimeMillis() - readAt > 900) reload()
        val a = Ui.clamp(slide.value)
        fill.color = 0xFF000000.toInt()       // a shader takes its paint's alpha
        fill.shader = shade
        c.drawRect(0f, SHADE * k, w.toFloat(), h.toFloat(), fill)
        fill.shader = null
        c.save()
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)
        drawChoices(c)
        val tw = (RIGHT - LEFT - (tiles.size - 1) * TILE_GAP) / tiles.size
        for (i in tiles.indices) if (i != tile) drawTile(c, i, tw)
        drawTile(c, tile, tw)      // last: it's bigger than its place
        c.restore()
    }

    private fun drawTile(c: Canvas, i: Int, tw: Float) {
        val t = tiles[i]
        val on = i == tile && at < 0
        val x = LEFT + i * (tw + TILE_GAP)
        r.set(x * k, TILE_Y * k, (x + tw) * k, (TILE_Y + TILE_H) * k)
        val round = LiveTheme.rowRound(k, 20f)
        if (on) {
            val g = 6 * k * Ui.clamp(grow.value)
            r.inset(-g, -g)
            SoftShadow.draw(c, r, round, 24 * k, 10 * k, 0x80000000.toInt())
            fill.color = LiveTheme.tile
            c.drawRoundRect(r, round, round, fill)
        } else {
            plate(c, round)
            if (i == tile) {      // its choices have the focus: still the one they belong to
                fill.color = 0x33FFFFFF
                c.drawRoundRect(r, round, round, fill)
            }
        }
        val ink = if (on) LiveTheme.ink else TEXT
        val left = (x + PAD) * k
        val room = (tw - 2 * PAD) * k
        Symbols.draw(view.context, c, t.icon, left + 20 * k, (TILE_Y + 46) * k, 38 * k, ink)
        name.color = ink
        value.color = if (!on) SOFT else if (LiveTheme.lightFocus()) LiveTheme.inkSoft() else ink      // small: quieter is hard to read on a colour
        Marquee.line(c, t.name, left, (TILE_Y + 106) * k, room, name, k, on)
        Marquee.line(c, t.value, left, (TILE_Y + 140) * k, room, value, k, on)
    }

    /** A dark plate, solid enough to read over any picture. */
    private fun plate(c: Canvas, round: Float) {
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
        c.drawRoundRect(r, round, round, fill)
        fill.color = 0x1FFFFFFF
        c.drawRoundRect(r, round, round, fill)
        LiveTheme.rim(c, r, round, 1.5f * k)
    }

    private fun drawChoices(c: Canvas) {
        val round = LiveTheme.button(PILL_H * k, LiveTheme.panelRound(14 * k))
        var x = LEFT - scroll.value
        var i = 0
        var line = ""
        for (g in tiles[tile].groups) {
            c.drawText(g.name, x * k, HEAD_Y * k, head)
            if (g.choices.isEmpty()) c.drawText(g.note, x * k, (PILL_Y + PILL_H / 2) * k + Ui.halfCap(about), about)
            var px = x
            for (one in g.choices) {
                val pw = pillW(one)
                val on = i == at
                r.set(px * k, PILL_Y * k, (px + pw) * k, (PILL_Y + PILL_H) * k)
                if (on) {
                    val grown = 4 * k * Ui.clamp(grow.value)
                    r.inset(-grown, -grown)
                    SoftShadow.draw(c, r, round, 14 * k, 6 * k, 0x80000000.toInt())
                    fill.color = LiveTheme.tile
                    c.drawRoundRect(r, round, round, fill)
                    line = one.about
                } else {
                    plate(c, round)
                }
                if (one.chosen) {      // what it's set to: a ring, on the focus' plate in its ink
                    val inset = (if (on) 6f else 1.5f) * k
                    r.inset(inset, inset)
                    edge.strokeWidth = 3 * k
                    edge.color = if (on) LiveTheme.ink else TEXT
                    c.drawRoundRect(r, Math.max(0f, round - inset), Math.max(0f, round - inset), edge)
                }
                pill.color = if (on) LiveTheme.ink else TEXT
                c.drawText(one.text, (px + pw / 2) * k, (PILL_Y + PILL_H / 2) * k + Ui.halfCap(pill), pill)
                px += pw + PILL_GAP
                i++
            }
            x += groupW(g) + GROUP_GAP
        }
        if (line.isEmpty()) line = noteOver(tiles[tile])
        if (line.isNotEmpty()) Marquee.line(c, line, LEFT * k, ABOUT_Y * k, (RIGHT - LEFT) * k, about, k, true)
    }

    companion object {
        /** Where the captions end while it's open, over its first line. */
        const val CAPTIONS_Y = 620f
        private const val SHADE = 560f
        private const val ABOUT_Y = 676f
        private const val HEAD_Y = 734f
        private const val PILL_Y = 756f
        private const val PILL_H = 60f
        private const val PILL_PAD = 26f
        private const val PILL_GAP = 10f
        private const val GROUP_GAP = 56f
        private const val TILE_Y = 852f
        private const val TILE_H = 168f
        private const val TILE_GAP = 18f
        private const val PAD = 26f
        private const val LEFT = 80f
        private const val RIGHT = 1840f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xE6F5F5F7.toInt()

        /** The choice the focus comes to: the first one that's set, else the first; -1 when there are none. Pure. */
        @JvmStatic
        fun enter(chosen: List<Boolean>): Int = if (chosen.isEmpty()) -1 else Math.max(0, chosen.indexOf(true))

        /**
         * Where the focus is once the choices have changed (a timer set adds its time, the tracks come): on the same words
         * in the same setting, else on that setting's place as near as there is; a setting left with none (its channel
         * loads again) gives it back to the tile (-1), never to another setting. Counted through the settings. Pure.
         */
        @JvmStatic
        fun stay(before: List<List<String>>, now: List<List<String>>, at: Int): Int {
            if (at < 0) return -1
            var group = 0
            var i = at
            while (group < before.size && i >= before[group].size) i -= before[group++].size
            if (group >= before.size || group >= now.size || now[group].isEmpty()) return -1
            val words = before[group][i]
            val same = if (now[group].getOrNull(i) == words) i else now[group].indexOf(words)
            return now.take(group).sumOf { it.size } + if (same >= 0) same else Math.min(i, now[group].size - 1)
        }

        /** How far a row `all` long goes along in `room` for `left`..`right` of it to be in the middle, never past its ends. Pure. */
        @JvmStatic
        fun along(left: Float, right: Float, all: Float, room: Float): Float =
            Math.max(0f, Math.min(all - room, (left + right) / 2 - room / 2))
    }
}
