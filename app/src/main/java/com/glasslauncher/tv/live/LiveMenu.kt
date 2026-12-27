package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.util.function.Supplier

/**
 * Live TV's menu: a panel down one side of the screen, the picture (or the guide) in view beside it. At its top the show
 * it's about, or its name; under a show the things done most, as tiles; then one list, each setting with what it's set
 * to. A setting opens in the same panel: its choices, a tick at the one it is; Back returns to the list, and from the
 * list closes. What it says is asked for again after a press and each second.
 */
internal class LiveMenu(c: Context, private val side: Int, private val page: Supplier<Page>) : LiveDialog(c) {
    /** The show it's about; `at`: how far it is (0..1), below 0 for none; without a picture, the channel's logo. */
    class Show(@JvmField val title: String, @JvmField val line: String, @JvmField val foot: String, @JvmField val at: Float,
               @JvmField val picture: String, @JvmField val channel: Xtream.Channel, @JvmField val press: Runnable?)

    /** `red`: its symbol is red (Record, a favorite). OK opens `opens` here, or runs `press`: `stays`, the menu still there. */
    class Tile(@JvmField val name: String, @JvmField val icon: String, @JvmField val red: Boolean = false, @JvmField val stays: Boolean = false,
               @JvmField val opens: Supplier<Page>? = null, @JvmField val press: Runnable? = null)

    /** A line of the list. `tag`: the setting it's of, so the focus never slips from one setting to another. */
    class Row(@JvmField val kind: Int, @JvmField val text: String, @JvmField val icon: String = "", @JvmField val value: String = "", @JvmField val tag: String = "",
              @JvmField val chosen: Boolean = false, @JvmField val stays: Boolean = false, @JvmField val opens: Supplier<Page>? = null, @JvmField val press: Runnable? = null) {
        fun takesKeys(): Boolean = opens != null || press != null
        fun key(): String = "$tag|$text"

        companion object {
            /** Goes somewhere: the menu closes. */
            fun go(text: String, icon: String, value: String = "", tag: String = "", press: Runnable) = Row(ITEM, text, icon, value, tag, press = press)

            /** Opens in the panel. */
            fun open(text: String, icon: String, value: String, tag: String, opens: Supplier<Page>) = Row(ITEM, text, icon, value, tag, opens = opens)

            /** Done there and then, the menu still open. */
            fun act(text: String, icon: String, value: String = "", tag: String = "", press: Runnable) = Row(ITEM, text, icon, value, tag, stays = true, press = press)

            /** One of a setting's choices. */
            fun choice(text: String, chosen: Boolean, about: String, tag: String, pick: Runnable) =
                Row(CHOICE, text, if (chosen) "check" else "", about, tag, chosen, true, press = pick)

            fun rule() = Row(RULE, "")
            fun head(text: String) = Row(HEAD, text)
            /** Something said, not chosen: a line of a stream's facts, or why there's nothing to choose. */
            fun note(text: String) = Row(NOTE, text)
            /** The channel the lines under it are about, its number at the right. */
            fun name(text: String, value: String) = Row(NAME, text, value = value)
        }
    }

    /** `title` "" with a show at the top; `aside`: at the title's right (the time). */
    class Page(@JvmField val title: String, @JvmField val aside: String, @JvmField val show: Show?, @JvmField val tiles: List<Tile>, @JvmField val rows: List<Row>)

    /** A page open, and where the focus is on it. */
    private class Level(val from: Supplier<Page>) {
        var line = -1
        var col = 0
        var scroll = 0f
    }

    private val levels = ArrayList<Level>()
    private var now: Page = Page("", "", null, emptyList(), emptyList())
    /** What takes a line, in order: the show, the tiles (a list), the rows. */
    private var lines: List<Any> = emptyList()
    private var readAt = 0L
    private val panel = Panel(c)

    /** Its place while it's open, for what's under it: true over a playing channel, which stays clear. */
    private fun overVideo(): Boolean = side != RIGHT_PAGE

    private fun level(): Level = levels[levels.size - 1]

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(panel)
        window?.let {
            it.setBackgroundDrawable(ColorDrawable(0))
            it.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        panel.isFocusable = true
        panel.requestFocus()
        open(page)
    }

    /** The focus starts on the row of `tag` (before it's shown). */
    fun startOn(tag: String): LiveMenu {
        first = tag
        return this
    }

    private var first = ""

    private fun open(from: Supplier<Page>) {
        levels.add(Level(from))
        read()
        val l = level()
        l.line = -1
        if (first.isNotEmpty()) l.line = lines.indexOfFirst { it is Row && it.tag == first && it.takesKeys() }
        first = ""
        if (l.line < 0) l.line = lines.indexOfFirst { it is Row && it.chosen }
        if (l.line < 0) l.line = step(lines.map { takes(it) }, -1, 1)
        panel.entered()
        speak(true)
    }

    private fun back() {
        if (levels.size < 2) {
            cancel()
            return
        }
        levels.removeAt(levels.size - 1)
        reload(true)
        panel.entered()
        speak(true)
    }

    private fun takes(one: Any): Boolean = when (one) {
        is Show -> one.press != null
        is Row -> one.takesKeys()
        else -> true
    }

    private fun read() {
        now = level().from.get()
        readAt = SystemClock.uptimeMillis()
        val out = ArrayList<Any>()
        now.show?.let { out.add(it) }
        if (now.tiles.isNotEmpty()) out.add(now.tiles)
        out.addAll(now.rows)
        lines = out
    }

    private fun keys(): List<String> = lines.map { if (it is Row) it.key() else if (it is Show) "show" else "tiles" }

    /** What it says, again; the focus on the same words as far as it can be. */
    private fun reload(other: Boolean = false) {
        val l = level()
        val before = if (other) emptyList() else keys()
        read()
        if (!other) l.line = stay(before, keys(), l.line)
        if (l.line !in lines.indices || !takes(lines[l.line])) l.line = nearest(lines.map { takes(it) }, l.line)
        l.col = Math.max(0, Math.min(l.col, now.tiles.size - 1))
        panel.invalidate()
    }

    /** Whether the focus is on a choice of setting `tag`. */
    fun on(tag: String): Boolean {
        if (!isShowing || leaving() || levels.isEmpty()) return false
        val one = lines.getOrNull(level().line)
        return one is Row && one.kind == CHOICE && one.tag == tag
    }

    private fun speak(title: Boolean = false) {
        val s = when (val one = lines.getOrNull(level().line)) {
            is Show -> LiveSpeech.join(one.title, one.line, one.foot)
            is Row -> LiveSpeech.join(one.text, one.value, if (one.chosen) Ui.tr("Ligado", "On") else "")
            is List<*> -> now.tiles[level().col].name
            else -> ""
        }
        LiveSpeech.say(panel, LiveSpeech.join(if (title) now.title else "", s))
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (leaving()) return true
        when (code) {
            KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> return super.dispatchKeyEvent(e)
            KeyEvent.KEYCODE_BACK -> {
                if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) back()
                return true
            }
        }
        if (e.action != KeyEvent.ACTION_DOWN || levels.isEmpty()) return true
        val l = level()
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val to = step(lines.map { takes(it) }, l.line, if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                if (to != l.line) {
                    l.line = to
                    panel.moved()
                    speak()
                } else {
                    panel.edge(code == KeyEvent.KEYCODE_DPAD_UP)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> across(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, e.repeatCount > 0)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (e.repeatCount == 0) press()
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> if (e.repeatCount == 0) cancel()       // what opened it closes it
        }
        return true
    }

    /** Along the tiles; on a line, ▶ opens what it has and ◀ goes back from there. */
    private fun across(dir: Int, held: Boolean) {
        val l = level()
        val one = lines.getOrNull(l.line)
        if (one is List<*>) {
            val to = Math.max(0, Math.min(now.tiles.size - 1, l.col + dir))
            if (to == l.col) return
            l.col = to
            panel.moved()
            speak()
        } else if (!held && dir > 0 && one is Row && one.opens != null) open(one.opens)
        else if (!held && dir < 0 && levels.size > 1) back()
    }

    private fun press() {
        when (val one = lines.getOrNull(level().line)) {
            is Show -> run(null, false, one.press)
            is Row -> run(one.opens, one.stays, one.press)
            is List<*> -> now.tiles[level().col].let { run(it.opens, it.stays, it.press) }
        }
    }

    private fun run(opens: Supplier<Page>?, stays: Boolean, press: Runnable?) {
        if (opens != null) {
            open(opens)
            return
        }
        if (press == null) return
        if (!stays) dismiss()
        press.run()
        if (stays && isShowing) reload()
    }

    /** Drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Panel(c: Context) : View(c) {
        private val slide = Spring.enter()
        private val grow = Spring.select(1f)
        private val scroll = Spring.scroll()
        private val tall = Spring.enter()
        private val swap = Spring.enter(1f)
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val art = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val card = RectF()
        private val r = RectF()
        private val src = Rect()
        private val clip = Path()
        private var k = 0f
        private var last = 0L
        private var heading: Paint? = null
        private lateinit var text: Paint
        private lateinit var value: Paint
        private lateinit var small: Paint
        private lateinit var tile: Paint
        private lateinit var bold: Paint

        init {
            slide.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            heading = Ui.text(Ui.displaySemibold, 40 * k, WHITE)
            text = Ui.text(Ui.semibold, 30 * k, WHITE)
            value = Ui.text(Ui.medium, 26 * k, WHITE)
            small = Ui.text(Ui.medium, 25 * k, WHITE)
            tile = Ui.text(Ui.semibold, 25 * k, WHITE)
            tile.textAlign = Paint.Align.CENTER
            bold = Ui.text(Ui.semibold, 25 * k, WHITE)
        }

        /** Another page: its words come in, the panel going to its height. */
        fun entered() {
            scroll.snap(target(level().scroll))
            grow.snap(1f)
            swap.snap(0f)
            swap.target = 1f
            invalidate()
        }

        fun moved() {
            scroll.target = target(scroll.target)
            level().scroll = scroll.target
            grow.snap(0f)
            grow.target = 1f
            invalidate()
        }

        /** Nothing more to go to: what's over the first line, or under the last, comes into view all the same. */
        fun edge(up: Boolean) {
            scroll.target = if (up) 0f else Math.max(0f, content() - room())
            level().scroll = scroll.target
            invalidate()
        }

        private fun lineH(one: Any): Float {
            val ts = Ui.grown()
            return when (one) {
                is Show -> PIC_H * ts + 32
                is List<*> -> 10 + TILE_H * (1 + (ts - 1) / 2) + 12
                is Row -> when (one.kind) {
                    RULE -> 22f
                    HEAD -> 56 * ts
                    NAME -> 58 * ts
                    NOTE -> wrap(one.text).size * 36 * ts + 16
                    else -> ROW * (1 + (ts - 1) / 2)
                }
                else -> 0f
            }
        }

        private val wrapped = HashMap<String, List<String>>()

        /** A note on as many lines as it takes. */
        private fun wrap(s: String): List<String> = wrapped.getOrPut(s) {
            val room = (W - 2 * PAD - 2 * INSET) * k
            val out = ArrayList<String>()
            var line = ""
            for (word in s.jsplit(" ")) {
                val more = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && small.measureText(more) > room) {
                    out.add(line)
                    line = word
                } else line = more
            }
            out.add(line)
            out
        }

        private fun top(index: Int): Float {
            var y = 0f
            for (i in 0 until index) y += lineH(lines[i]) + GAP
            return y
        }

        private fun content(): Float = if (lines.isEmpty()) 0f else top(lines.size) - GAP
        private fun head(): Float = if (now.title.isEmpty()) 0f else 66 * Ui.grown() + 8
        /** The room for the lines, under the title. */
        private fun room(): Float = 1080 - 2 * EDGE - 2 * PAD - head()

        private fun target(from: Float): Float {
            val i = level().line
            if (i !in lines.indices) return 0f
            val all = content()
            val t = top(i)
            // From the first line that takes keys: from the very top, with the heading over it.
            if (step(lines.map { takes(it) }, i, -1) == i) return 0f
            return into(from, t - ROW, t + lineH(lines[i]) + ROW, all, room())
        }

        override fun onDraw(c: Canvas) {
            if (heading == null || levels.isEmpty()) return
            if (SystemClock.uptimeMillis() - readAt > 900 && !leaving()) {
                reload()
                scroll.target = target(scroll.target)
            }
            if (overVideo()) LiveTheme.overVideo { drawPanel(c) } else drawPanel(c)
        }

        private fun ink(on: Boolean): Int = if (on) LiveTheme.ink else LiveTheme.pg(WHITE)
        /** Quieter words; on a colour, small ones stay solid. */
        private fun soft(on: Boolean): Int = if (!on) LiveTheme.pg(SOFT) else if (LiveTheme.lightFocus()) LiveTheme.inkSoft() else LiveTheme.ink
        private fun red(on: Boolean): Int = if (on && LiveTheme.strong(LiveTheme.tile)) LiveTheme.ink else RED

        private fun drawPanel(c: Canvas) {
            val at = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (at - last) / 1000f)
            last = at
            val full = head() + content() + 2 * PAD
            tall.target = Math.min(1080 - 2 * EDGE, full)
            if (tall.value == 0f) tall.snap(tall.target)
            val moving = slide.step(dt) or grow.step(dt) or scroll.step(dt) or tall.step(dt) or swap.step(dt)
            val a = Ui.clamp(slide.value)
            c.drawColor(Ui.alpha(if (overVideo()) 0x2E0A1013 else 0x730A1013, a))
            val x = if (side == LEFT) EDGE - (1 - a) * 90 else 1920 - EDGE - W + (1 - a) * 90
            card.set(x * k, EDGE * k, (x + W) * k, (EDGE + tall.value) * k)
            val round = LiveTheme.sheetRound(k, 40f)
            fill.color = LiveTheme.cardOverVideo()
            SoftShadow.draw(c, card, round, 48 * k, 18 * k, 0x8C000000.toInt())
            c.drawRoundRect(card, round, round, fill)
            LiveTheme.rim(c, card, round, 1.5f * k)
            val left = card.left + PAD * k
            val right = card.right - PAD * k
            var y = card.top + PAD * k
            val come = Ui.clamp(swap.value)
            val saved = if (come < 0.995f) c.saveLayerAlpha(card.left, card.top, card.right, card.bottom, Math.round(255 * come)) else c.save()
            if (now.title.isNotEmpty()) {
                val h = heading!!
                h.color = LiveTheme.pg(WHITE)
                value.color = LiveTheme.pg(SOFT)
                val base = y + 33 * Ui.grown() * k + Ui.halfCap(h)
                var from = left + INSET * k
                if (levels.size > 1) {
                    Symbols.draw(context, c, "chevron_left", from + 16 * k, base - Ui.halfCap(h), 36 * k, LiveTheme.pg(WHITE))
                    from += 50 * k
                }
                // What's at its right gives way to it, down to a third of the line.
                val wide = right - INSET * k - from
                val aside = Math.min(value.measureText(now.aside), Math.max(wide * 0.34f, wide - h.measureText(now.title) - 24 * k))
                Marquee.line(c, now.title, from, base, right - INSET * k - from - (if (aside > 0) aside + 20 * k else 0f), h, k, true, this)
                if (aside > 0) Marquee.line(c, now.aside, right - INSET * k - aside, base, aside, value, k, true, this)
                y += head() * k
            }
            c.clipRect(card.left, y - (if (now.title.isEmpty()) PAD else 6f) * k, card.right, card.bottom - (if (full > tall.target + 1) 10 * k else 0f))
            val start = y - scroll.value * k
            for (i in lines.indices) {
                val t = start + top(i) * k
                val b = t + lineH(lines[i]) * k
                if (b < y - PAD * k || t > card.bottom) continue
                val on = i == level().line
                when (val one = lines[i]) {
                    is Show -> drawShow(c, one, on, left, t, right, b)
                    is Row -> drawRow(c, one, on, left, t, right, b)
                    else -> drawTiles(c, on, left, t + 10 * k, right, b - 12 * k)
                }
            }
            c.restoreToCount(saved)
            if (moving) postInvalidateOnAnimation()
            else {
                last = 0
                postInvalidateDelayed(1000)
            }
        }

        /** The one in focus: its plate, a little bigger as it's come to. */
        private fun plate(c: Canvas, round: Float) {
            val g = 3 * k * Ui.clamp(grow.value)
            r.inset(-g, -g)
            fill.color = LiveTheme.tile
            SoftShadow.draw(c, r, round, 22 * k, 8 * k, 0x73000000)
            c.drawRoundRect(r, round, round, fill)
            r.inset(g, g)
        }

        private fun drawRow(c: Canvas, one: Row, on: Boolean, left: Float, top: Float, right: Float, bottom: Float) {
            val l = left + INSET * k
            val e = right - INSET * k
            val mid = (top + bottom) / 2
            when (one.kind) {
                RULE -> {
                    fill.color = LiveTheme.pg(0x1FF5F5F7)
                    c.drawRect(l, mid - k, e, mid + k, fill)
                    return
                }
                HEAD -> {
                    bold.color = LiveTheme.pg(SOFT)
                    Marquee.line(c, one.text, l, bottom - 14 * k, e - l, bold, k, false, this)
                    return
                }
                NOTE -> {
                    small.color = LiveTheme.pg(SOFT)
                    val step = 36 * Ui.grown() * k
                    wrap(one.text).forEachIndexed { i, s -> c.drawText(s, l, top + 8 * k + step * (i + 0.5f) + Ui.halfCap(small), small) }
                    return
                }
                NAME -> {
                    text.color = LiveTheme.pg(WHITE)
                    value.color = LiveTheme.pg(SOFT)
                    val vw = value.measureText(one.value)
                    c.drawText(one.value, e - vw, mid + Ui.halfCap(value), value)
                    Marquee.line(c, one.text, l, mid + Ui.halfCap(text), e - vw - 20 * k - l, text, k, true, this)
                    return
                }
            }
            r.set(left, top, right, bottom)
            if (on) plate(c, LiveTheme.rowRound(k, 24f))
            text.color = ink(on)
            value.color = soft(on)
            var end = e
            if (one.opens != null) {
                Symbols.draw(context, c, "chevron_right", end - 10 * k, mid, 24 * k, soft(on))
                end -= 32 * k
            }
            if (one.icon.isNotEmpty()) {
                if (one.icon == "…") {
                    fill.color = ink(on)
                    for (d in -1..1) c.drawCircle(l + 17 * k + d * 11 * k, mid, 3.5f * k, fill)
                } else Symbols.draw(context, c, one.icon, l + 17 * k, mid, 34 * k, if (one.icon == "record") red(on) else ink(on))
            }
            val from = l + 56 * k
            // The value gives way to the name, down to a third of the line; both scroll in focus.
            val vw = value.measureText(one.value)
            val room = Math.min(vw, Math.max((end - from) * 0.34f, end - from - text.measureText(one.text) - 24 * k))
            if (vw > 0) Marquee.line(c, one.value, if (vw > room) end - room else end - vw, mid + Ui.halfCap(value), room, value, k, on, this)
            Marquee.line(c, one.text, from, mid + Ui.halfCap(text), end - from - (if (vw > 0) room + 24 * k else 0f), text, k, on, this)
        }

        private fun drawTiles(c: Canvas, line: Boolean, left: Float, top: Float, right: Float, bottom: Float) {
            val n = now.tiles.size
            val gap = 10 * k
            val wide = (right - left - (n - 1) * gap) / n
            val col = level().col
            for (pass in 0..1) for (i in 0 until n) {
                val on = line && i == col
                if (on != (pass == 1)) continue      // the one in focus last: it's bigger than its place
                val one = now.tiles[i]
                val x = left + i * (wide + gap)
                r.set(x, top, x + wide, bottom)
                val round = LiveTheme.rowRound(k, 24f)
                if (on) plate(c, round)
                else {
                    fill.color = LiveTheme.pg(0x1AF5F5F7)
                    c.drawRoundRect(r, round, round, fill)
                }
                val cx = x + wide / 2
                val room = wide - 16 * k
                tile.color = ink(on)
                // Too long for its line: on two, at the space nearest the middle.
                val cut = if (tile.measureText(one.name) > room) split(one.name) else -1
                val up = if (cut > 0) 14 * k else 0f
                Symbols.draw(context, c, one.icon, cx, r.centerY() - 22 * k * (1 + (Ui.grown() - 1) / 2) - up, 36 * k, if (one.red) red(on) else ink(on))
                val base = r.bottom - 26 * k
                if (cut > 0) {
                    Marquee.line(c, one.name.substring(0, cut), cx, base - 18 * k * Ui.grown(), room, tile, k, on, this)
                    Marquee.line(c, one.name.substring(cut + 1), cx, base + 10 * k, room, tile, k, on, this)
                } else Marquee.line(c, one.name, cx, base, room, tile, k, on, this)
            }
        }

        private fun drawShow(c: Canvas, one: Show, on: Boolean, left: Float, top: Float, right: Float, bottom: Float) {
            r.set(left, top, right, bottom)
            if (on) plate(c, LiveTheme.rowRound(k, 28f))
            val mid = (top + bottom) / 2
            r.set(left + 16 * k, mid - PIC_H / 2 * k, left + (16 + PIC_W) * k, mid + PIC_H / 2 * k)
            val got: Bitmap? = if (one.picture.isEmpty()) null else LiveLogos.get(context, one.picture, came)
            val round = LiveTheme.panelRound(16 * k)
            if (got == null || got.width <= 0) {
                fill.color = if (on) 0xFF2C2C2E.toInt() else LiveTheme.pg(0x1AF5F5F7)
                c.drawRoundRect(r, round, round, fill)
                r.inset(34 * k, 20 * k)
                LiveBoxPicker.logo(context, c, one.channel, r, k, on, came)
            } else {
                val s = Math.max(r.width() / got.width, r.height() / got.height)
                val sw = r.width() / s
                val sh = r.height() / s
                val up = (got.height - sh) * (if (got.height > got.width) 0.2f else 0.5f)      // a poster: its upper part, where the faces are
                src.set(Math.round((got.width - sw) / 2), Math.round(up), Math.round((got.width + sw) / 2), Math.round(up + sh))
                c.save()
                clip.reset()
                clip.addRoundRect(r, round, round, Path.Direction.CW)
                c.clipPath(clip)
                c.drawBitmap(got, src, r, art)
                c.restore()
            }
            val x = left + (16 + PIC_W + 22) * k
            val room = right - 20 * k - x
            text.color = ink(on)
            small.color = soft(on)
            // The title, a line about it, how far it is, when: as many as there are, together in the middle.
            val ts = Ui.grown()
            val bar = one.at >= 0
            val steps = 38f * ts + (if (one.line.isEmpty()) 0f else 34f * ts) + (if (bar) 16f else 0f) + (if (one.foot.isEmpty()) 0f else 34f * ts)
            var y = mid - steps / 2 * k
            Marquee.line(c, one.title, x, y + 28 * ts * k, room, text, k, true, this)
            y += 38 * ts * k
            if (one.line.isNotEmpty()) {
                Marquee.line(c, one.line, x, y + 25 * ts * k, room, small, k, true, this)
                y += 34 * ts * k
            }
            if (bar) {
                val mids = y + 9 * k
                fill.color = if (on) Ui.alpha(LiveTheme.ink, 0.25f) else LiveTheme.pg(0x42F5F5F7)
                c.drawRoundRect(x, mids - 3 * k, x + room, mids + 3 * k, 3 * k, 3 * k, fill)
                fill.color = red(on)
                c.drawRoundRect(x, mids - 3 * k, x + Math.max(6 * k, room * Ui.clamp(one.at)), mids + 3 * k, 3 * k, 3 * k, fill)
                y += 16 * k
            }
            if (one.foot.isNotEmpty()) Marquee.line(c, one.foot, x, y + 25 * ts * k, room, small, k, true, this)
        }

        private val came = Runnable { postInvalidate() }
    }

    companion object {
        /** Where to go, at the left; the show and the player, at the right, over the picture; the same over a page. */
        const val LEFT = 0
        const val RIGHT = 1
        const val RIGHT_PAGE = 2

        const val ITEM = 0
        const val CHOICE = 1
        const val RULE = 2
        const val HEAD = 3
        const val NOTE = 4
        const val NAME = 5

        const val W = 720f
        const val EDGE = 48f
        private const val PAD = 28f
        private const val INSET = 24f
        private const val ROW = 74f
        private const val GAP = 6f
        private const val TILE_H = 124f
        private const val PIC_W = 224f
        private const val PIC_H = 126f
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xC7F5F5F7.toInt()
        private const val RED = 0xFFE5322D.toInt()

        /** The next line that takes keys from `at`, the same when there's none that way. Pure. */
        @JvmStatic
        fun step(takes: List<Boolean>, at: Int, dir: Int): Int {
            var i = at + dir
            while (i in takes.indices) {
                if (takes[i]) return i
                i += dir
            }
            return at
        }

        /** The line that takes keys nearest `at` (the one before it first), -1 for none. Pure. */
        @JvmStatic
        fun nearest(takes: List<Boolean>, at: Int): Int {
            for (d in 0..takes.size + Math.abs(at)) {
                if (takes.getOrElse(at - d) { false }) return at - d
                if (takes.getOrElse(at + d) { false }) return at + d
            }
            return -1
        }

        /**
         * Where the focus is once the lines have changed (a timer set adds its time, the tracks come): on the same words,
         * else in its place in the same setting (the words before "|"); a setting left with none gives it up (-1), never to
         * another setting. Pure.
         */
        @JvmStatic
        fun stay(before: List<String>, now: List<String>, at: Int): Int {
            val key = before.getOrNull(at) ?: return -1
            if (now.getOrNull(at) == key) return at
            val same = now.indexOf(key)
            if (same >= 0) return same
            val tag = key.substringBefore('|')
            if (tag.isEmpty()) return Math.min(at, now.size - 1)
            val left = now.indices.filter { now[it].substringBefore('|') == tag }
            return left.minByOrNull { Math.abs(it - at) } ?: -1
        }

        /** The scroll from `at` that has `top`..`bottom` in a room, moving no more than it needs to. Pure. */
        @JvmStatic
        fun into(at: Float, top: Float, bottom: Float, all: Float, room: Float): Float {
            var s = at
            if (bottom > s + room) s = bottom - room
            if (top < s) s = top
            return Math.max(0f, Math.min(s, Math.max(0f, all - room)))
        }

        /** The space nearest the middle of `s`, -1 for none. Pure. */
        @JvmStatic
        fun split(s: String): Int = s.indices.filter { s[it] == ' ' }.minByOrNull { Math.abs(it - s.length / 2) } ?: -1
    }
}
