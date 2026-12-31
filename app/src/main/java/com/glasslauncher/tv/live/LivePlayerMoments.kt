package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import java.util.function.LongConsumer
import java.util.function.LongSupplier
import kotlin.math.max
import kotlin.math.min

/**
 * The player's Moments: across the bottom of the picture the match on one line, kick-off to full-time, a crest at each
 * goal and red card, and a card over the one in focus. ◀ ▶ move, OK plays from it, ▼ the buttons (Play all, Match
 * details), Back closes. While they'd spoil the match, only those already watched show, till Show all moments. The
 * design's colors, corners and focus.
 */
internal class LivePlayerMoments(private val view: LiveView) {
    private val slide = Spring.enter()
    private val cardX = Spring.select()
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var heading: Paint
    private lateinit var small: Paint
    private lateinit var kind: Paint
    private lateinit var who: Paint
    private lateinit var score: Paint
    private lateinit var button: Paint
    private var k = 1f
    private var open = false
    private var locked = false
    private var match: LiveMoments.Match? = null
    private var title = ""
    private var reveal: Runnable? = null
    private var go: LongConsumer? = null
    private var all: Runnable? = null
    private var details: Runnable? = null
    private var at: LongSupplier = LongSupplier { 0L }
    private var focus = 0
    /** On the buttons under the line, and which. */
    private var below = false
    private var pressed = 0
    private val redraw = Runnable { view.postInvalidate() }

    fun size(scale: Float) {
        k = scale
        heading = Ui.text(Ui.displaySemibold, 46 * k, TEXT)
        heading.setShadowLayer(10 * k, 0f, 3 * k, 0xB3000000.toInt())
        small = Ui.text(Ui.medium, 25 * k, TEXT)
        small.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        kind = Ui.numbers(Ui.medium, 25 * k, TEXT)
        who = Ui.text(Ui.displaySemibold, 40 * k, TEXT)
        score = Ui.numbers(Ui.displaySemibold, 72 * k, TEXT)
        button = Ui.text(Ui.semibold, 26 * k, TEXT)
    }

    fun open(): Boolean = open

    /**
     * `locked`: only what's been watched, and Show all moments runs `reveal`. `go`: to a moment's place in the show, and
     * `all`: every one in turn; null where it can't go back. `details`: the match's page, null without one. `at`: where
     * in the show the picture is.
     */
    fun show(match: LiveMoments.Match, title: String, locked: Boolean, at: LongSupplier, reveal: Runnable?, go: LongConsumer?, all: Runnable?, details: Runnable?) {
        this.match = match
        this.title = title
        this.locked = locked
        this.at = at
        this.reveal = reveal
        this.go = go
        this.all = all
        this.details = details
        land()
        slide.snap(0f)
        slide.target = 1f
        open = true
        LiveSpeech.say(view, said())
        view.invalidate()
    }

    /** All of them, now they've been asked for. */
    fun unlock() {
        locked = false
        land()
        LiveSpeech.say(view, said())
        view.invalidate()
    }

    fun close() {
        open = false
        slide.target = 0f
    }

    fun step(dt: Float): Boolean = slide.step(dt) or cardX.step(dt)

    /** The ones that show. */
    private fun shown(): List<LiveMoments.Moment> {
        val m = match ?: return emptyList()
        return if (locked) LiveMoments.seen(m, at.asLong) else m.moments
    }

    /** Opened: on the last one that's gone by, else the first; with none, on the buttons. */
    private fun land() {
        val list = shown()
        focus = opensOn(list, at.asLong)
        below = list.isEmpty()
        pressed = 0
        cardX.snap(cardLeft(list))
    }

    private fun kindOf(m: LiveMoments.Moment): String =
        if (m.kind == LiveMoments.GOAL) Ui.tr("Gol", "Goal") else Ui.tr("Cartão vermelho", "Red card")

    private fun teamOf(m: LiveMoments.Moment): String = if (m.home) match!!.homeName else match!!.awayName

    private fun said(): String {
        if (below) return buttons().getOrNull(pressed)?.let { nameOf(it) } ?: ""
        val m = shown().getOrNull(focus) ?: return ""
        return minuteOf(m) + Ui.min() + ", " + kindOf(m) + ", " + m.player.ifEmpty { teamOf(m) } + ", " + m.homeScore + " – " + m.awayScore
    }

    private fun buttons(): IntArray {
        val out = IntArray(2)
        var n = 0
        if (locked) out[n++] = SHOW
        else if (all != null && !shown().isEmpty()) out[n++] = ALL
        if (details != null) out[n++] = DETAILS
        return out.copyOf(n)
    }

    private fun nameOf(b: Int): String = when (b) {
        SHOW -> Ui.tr("Mostrar todos os momentos", "Show all moments")
        ALL -> Ui.tr("Ver todos os momentos", "Play all moments")
        else -> Ui.tr("Detalhes da partida", "Match details")
    }

    /** The arrows and OK; true for those, so they don't reach what's under it. */
    fun key(code: Int): Boolean {
        val row = buttons()
        val list = shown()
        if (list.isEmpty()) below = true
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                val was = if (below) pressed else focus
                if (below) pressed = step(pressed, dir, row.size) else focus = step(focus, dir, list.size)
                if ((if (below) pressed else focus) == was) return true
                cardX.target = cardLeft(list)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (below || row.isEmpty()) return true
                below = true
                pressed = 0
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!below || list.isEmpty()) return true
                below = false
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (!below) list.getOrNull(focus)?.let { go?.accept(it.at) }
                else when (row.getOrNull(pressed)) {
                    SHOW -> reveal?.run()
                    ALL -> all?.run()
                    DETAILS -> details?.run()
                }
                return true
            }
            else -> return false
        }
        LiveSpeech.say(view, said())
        view.invalidate()
        return true
    }

    // MARK: - Drawing (in the 1920 space until it's drawn)

    private fun lineX(along: Float): Float {
        val left = LiveTheme.edge()
        val right = LiveTheme.right()
        val half = (right - left - HALF_GAP) / 2
        return if (along <= 1f) left + along * half else right - half + (along - 1) * half
    }

    private fun marks(list: List<LiveMoments.Moment>): FloatArray {
        val end = LiveMoments.fullTime(match!!)
        val own = FloatArray(list.size) { lineX(LiveMoments.along(list[it].base, list[it].extra, end)) }
        return LiveMoments.spread(own, MARK + 6, LiveTheme.edge() + MARK / 2, LiveTheme.right() - MARK / 2)
    }

    /** The card over the mark in focus, kept on the screen. */
    private fun cardLeft(list: List<LiveMoments.Moment>): Float {
        if (focus !in list.indices) return LiveTheme.edge()
        return max(LiveTheme.edge(), min(LiveTheme.right() - CARD_W, marks(list)[focus] - CARD_W / 2))
    }

    fun draw(c: Canvas) {
        val m = match ?: return
        val list = shown()
        if (focus >= list.size) focus = max(0, list.size - 1)
        val a = Ui.clamp(slide.value)
        c.save()
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)
        val left = LiveTheme.edge()
        val right = LiveTheme.right()
        val rest = Ui.tr("O resto aparece depois que você assistir", "The rest shows once you’ve watched it")
        val restW = if (locked) small.measureText(rest) + 40 * k else 0f
        Marquee.line(c, title, left * k, HEAD_Y * k, (right - left) * k - restW, heading, k)
        // The line: two halves, white as far as the picture is.
        val on = LiveMoments.reached(m, at.asLong)
        for (half in 0..1) {
            val from = if (half == 0) left else lineX(1.0001f)
            val to = if (half == 0) lineX(1f) else right
            fill.color = 0x57F5F5F7
            c.drawRoundRect(from * k, LINE_Y * k, to * k, (LINE_Y + 8) * k, 4 * k, 4 * k, fill)
            val part = Ui.clamp(on - half)
            if (part <= 0f) continue
            fill.color = LiveTheme.text
            c.drawRoundRect(from * k, LINE_Y * k, (from + (to - from) * part) * k, (LINE_Y + 8) * k, 4 * k, 4 * k, fill)
        }
        small.textAlign = Paint.Align.LEFT
        c.drawText(Ui.tr("Início", "Kick-off"), left * k, LABEL_Y * k, small)
        small.textAlign = Paint.Align.CENTER
        c.drawText(Ui.tr("Intervalo", "Half-time"), (left + right) / 2 * k, LABEL_Y * k, small)
        small.textAlign = Paint.Align.RIGHT
        c.drawText(Ui.tr("Fim de jogo", "Full-time"), right * k, LABEL_Y * k, small)
        if (locked) c.drawText(rest, right * k, HEAD_Y * k, small)
        small.textAlign = Paint.Align.LEFT
        val at = marks(list)
        for (i in list.indices) if (i != focus) drawMark(c, m, list[i], at[i], false)
        if (focus in list.indices) {
            drawMark(c, m, list[focus], at[focus], true)
            drawCard(c, list[focus])
        }
        drawButtons(c, list)
        c.restore()
    }

    private fun drawMark(c: Canvas, m: LiveMoments.Match, at: LiveMoments.Moment, x: Float, on: Boolean) {
        val cx = x * k
        val cy = MARK_Y * k
        if (on) {
            fill.color = 0x57F5F5F7
            if (below) c.drawCircle(cx, cy, MARK / 2 * k, fill) else LiveFocus.circle(c, cx, cy, MARK / 2 * k, k)
        }
        LiveCrest.draw(c, view.context, if (at.home) m.homeLogo else m.awayLogo, if (at.home) m.home else m.away, if (at.home) m.homeColor else m.awayColor,
            cx, cy, 50 * k, if (on && !below) LiveTheme.tileSolid() else 0xFF10171B.toInt(), redraw)
        if (at.kind == LiveMoments.RED) LivePlayerMatch.card(c, fill, true, cx + 24 * k, cy + 18 * k, 28 * k)
    }

    private fun drawCard(c: Canvas, m: LiveMoments.Moment) {
        val on = !below
        val left = cardX.value * k
        r.set(left, CARD_Y * k, left + CARD_W * k, (CARD_Y + CARD_H) * k)
        val round = LiveTheme.sheetRound(k, 28f)
        fill.color = LiveTheme.cardOverVideo()
        if (!on || LiveTheme.clear()) LiveGlass.card(c, r, round, fill)
        if (on) LiveFocus.plate(c, r, round, k, shadow = true)
        if (on && Prefs.primeMotion()) Prefs.primeOutline(c, r, round, k)
        else if (!on) LiveTheme.rim(c, r, round, 1.5f * k)
        val ink = if (on) LiveTheme.ink else TEXT
        score.color = ink
        val nums = m.homeScore.toString() + " – " + m.awayScore
        val wide = score.measureText(nums)
        c.drawText(nums, r.right - 32 * k - wide, r.centerY() + Ui.halfCap(score), score)
        val x = left + 32 * k
        val room = r.right - 32 * k - wide - 24 * k - x
        kind.color = if (on) LiveTheme.inkSoft() else 0xE6F5F5F7.toInt()
        who.color = ink
        Marquee.line(c, kindOf(m) + ", " + minuteOf(m) + Ui.min(), x, r.top + 60 * k, room, kind, k, on)
        Marquee.line(c, m.player.ifEmpty { teamOf(m) }, x, r.top + 110 * k, room, who, k, on)
    }

    private fun drawButtons(c: Canvas, list: List<LiveMoments.Moment>) {
        var x = LiveTheme.edge() * k
        val high = 68 * k
        val row = buttons()
        for (i in row.indices) {
            val words = nameOf(row[i])
            val wide = button.measureText(words) + 60 * k
            val on = below && i == min(pressed, row.size - 1)
            r.set(x, BUTTON_Y * k, x + wide, BUTTON_Y * k + high)
            val round = LiveTheme.button(high, LiveTheme.panelRound(16 * k))
            fill.color = LiveTheme.cardOverVideo()
            if (!on || LiveTheme.clear()) LiveGlass.card(c, r, round, fill)
            if (on) LiveFocus.plate(c, r, round, k)
            if (on && Prefs.primeMotion()) Prefs.primeOutline(c, r, round, k)
            button.color = if (on) LiveTheme.ink else TEXT
            c.drawText(words, x + 30 * k, r.centerY() + Ui.halfCap(button), button)
            x += wide + 14 * k
        }
        if (below || list.isEmpty()) return
        val words = if (go != null) Ui.tr("OK assiste a partir de pouco antes", "OK plays from just before it") else Ui.tr("Este canal não deixa voltar", "This channel can't rewind")
        val right = LiveTheme.right() * k
        val room = right - x - 20 * k
        val wide = min(room, small.measureText(words) + 1)
        Marquee.line(c, words, right - wide, BUTTON_Y * k + high / 2 + Ui.halfCap(small), wide, small, k)
    }

    companion object {
        private const val ALL = 1
        private const val SHOW = 2
        private const val DETAILS = 3
        private const val HEAD_Y = 548f
        private const val CARD_Y = 588f
        private const val CARD_W = 560f
        private const val CARD_H = 156f
        private const val MARK = 76f
        private const val MARK_Y = 794f
        private const val LINE_Y = 846f
        private const val LABEL_Y = 896f
        private const val BUTTON_Y = 946f
        private const val HALF_GAP = 48f
        private const val TEXT = 0xFFF5F5F7.toInt()

        /** "63", or "45+2" in stoppage time. */
        fun minuteOf(m: LiveMoments.Moment): String = m.base.toString() + (if (m.extra > 0) "+" + m.extra else "")

        /** The place a press lands on. Pure. */
        @JvmStatic
        fun step(focus: Int, dir: Int, count: Int): Int = max(0, min(count - 1, focus + dir))

        /** The one it opens on: the last that has gone by, else the first. Pure. */
        @JvmStatic
        fun opensOn(list: List<LiveMoments.Moment>, at: Long): Int = max(0, list.indexOfLast { it.at <= at })
    }
}
