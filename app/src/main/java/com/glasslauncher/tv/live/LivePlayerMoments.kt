package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import java.util.function.LongConsumer
import kotlin.math.max
import kotlin.math.min

/**
 * The player's Moments: across the bottom of the picture, the show's bar with a mark at each goal and red card, and a
 * row of tiles under it; ◀ ▶ move, OK goes to that moment, Back closes. While they'd spoil the match there are no marks,
 * only a card that asks first. The design's colors, corners and focus.
 */
internal class LivePlayerMoments(private val view: LiveView) {
    private val slide = Spring.enter()
    private val grow = Spring.select(1f)
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lift = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fit = TextPaint()
    private lateinit var heading: Paint
    private lateinit var hint: Paint
    private lateinit var minute: Paint
    private lateinit var kind: Paint
    private lateinit var who: Paint
    private lateinit var ask: Paint
    private lateinit var say: Paint
    private lateinit var button: Paint
    private var k = 1f
    private var open = false
    private var locked = false
    private var match: LiveMoments.Match? = null
    private var reveal: Runnable? = null
    private var go: LongConsumer? = null
    private var focus = 0
    private var first = 0

    fun size(scale: Float) {
        k = scale
        heading = Ui.text(Ui.displaySemibold, 52 * k, TEXT)
        heading.setShadowLayer(10 * k, 0f, 3 * k, 0xB3000000.toInt())
        hint = Ui.text(Ui.medium, 24 * k, TEXT)
        hint.textAlign = Paint.Align.RIGHT
        hint.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        minute = Ui.text(Ui.semibold, 24 * k, SOFT)
        kind = Ui.text(Ui.displaySemibold, 30 * k, TEXT)
        who = Ui.text(Ui.medium, 24 * k, SOFT)
        ask = Ui.text(Ui.displaySemibold, 34 * k, TEXT)
        say = Ui.text(Ui.medium, 26 * k, SOFT)
        button = Ui.text(Ui.semibold, 28 * k, TEXT)
        lift.setShadowLayer(24 * k, 0f, 8 * k, 0x80000000.toInt())
    }

    fun open(): Boolean = open

    /** `locked`: asks first, and OK runs `reveal`. `go`: to a moment's place in the show; null where it can't. */
    fun show(match: LiveMoments.Match, locked: Boolean, reveal: Runnable?, go: LongConsumer?) {
        this.match = match
        this.locked = locked
        this.reveal = reveal
        this.go = go
        focus = 0
        first = 0
        grow.snap(1f)
        slide.snap(0f)
        slide.target = 1f
        open = true
        LiveSpeech.say(view, if (locked) Ui.tr("Mostrar momentos", "Show moments") else label(0))
        view.invalidate()
    }

    /** The moments themselves, now they've been asked for. */
    fun unlock() {
        locked = false
        LiveSpeech.say(view, label(0))
        view.invalidate()
    }

    fun close() {
        open = false
        slide.target = 0f
    }

    fun step(dt: Float): Boolean = slide.step(dt) or grow.step(dt)

    private fun kindOf(m: LiveMoments.Moment): String =
        if (m.kind == LiveMoments.GOAL) Ui.tr("Gol", "Goal") else Ui.tr("Cartão vermelho", "Red card")

    private fun label(i: Int): String {
        val m = match!!.moments[i]
        return m.minute.toString() + " min, " + kindOf(m) + ", " + m.who
    }

    /** ◀ ▶ and OK; ▲ ▼ do nothing here; true for those, so they don't reach what's under it. */
    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (locked) return true
                val moments = match!!.moments
                val to = step(focus, if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, moments.size)
                if (to == focus) return true
                focus = to
                first = LiveRail.window(focus, moments.size, TILES, first)
                grow.snap(0f)
                grow.target = 1f
                LiveSpeech.say(view, label(focus))
                view.invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> return true
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (locked) reveal!!.run()
                else if (go != null) go!!.accept(match!!.moments[focus].at)
                return true
            }
            else -> return false
        }
    }

    /** `played`: how far the show is, 0 to 1; `length`: how long it is, for the marks (0: no marks). */
    fun draw(c: Canvas, played: Float, length: Long) {
        val a = Ui.clamp(slide.value)
        c.save()
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)
        c.drawText(Ui.tr("Momentos", "Moments"), X * k, HEAD_Y * k, heading)
        val all = match!!.moments.size
        var back = Ui.tr("Voltar", "Back")
        if (!locked && all > TILES) back = (focus + 1).toString() + " / " + all + "   ·   " + back
        c.drawText(back, R * k, HEAD_Y * k, hint)
        drawBar(c, played, length)
        if (locked) drawAsk(c)
        else for (i in first until min(all, first + TILES)) if (i != focus) drawTile(c, i)
        if (!locked) drawTile(c, focus)        // last: it's bigger than its place
        c.restore()
    }

    private fun drawBar(c: Canvas, played: Float, length: Long) {
        val half = 5 * k
        val left = X * k
        val right = R * k
        val y = BAR_Y * k
        fill.color = (TEXT and 0x00FFFFFF) or 0x42000000
        c.drawRoundRect(left, y - half, right, y + half, half, half, fill)
        fill.color = LiveTheme.text
        c.drawRoundRect(left, y - half, max(left + 2 * half, left + (right - left) * played), y + half, half, half, fill)
        if (locked || length <= 0) return
        fill.color = MARK
        for (m in match!!.moments) {
            if (m.at > length) continue
            val x = left + (right - left) * m.at / length
            c.drawRoundRect(x - 6 * k, y - 12 * k, x + 6 * k, y + 12 * k, 6 * k, 6 * k, fill)
        }
    }

    /** A card as solid as the player's tabs, to read over any picture. */
    private fun card(c: Canvas, round: Float) {
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
        c.drawRoundRect(r, round, round, fill)
        fill.color = 0x1FFFFFFF
        c.drawRoundRect(r, round, round, fill)
        LiveTheme.rim(c, r, round, 1.5f * k)
    }

    private fun drawTile(c: Canvas, i: Int) {
        val m = match!!.moments[i]
        val on = i == focus
        val width = (R - X - (TILES - 1) * GAP) / TILES
        val left = (X + (i - first) * (width + GAP)) * k
        val round = LiveTheme.panelRound(20 * k)
        val save = c.save()
        r.set(left, TOP * k, left + width * k, (TOP + TILE_H) * k)
        if (on) {
            // (Prime Video's motion: no growing; the outline, below.)
            val scale = if (Prefs.primeMotion()) 1f else 1 + (LiveTheme.LIFT - 1) * Ui.clamp(grow.value)
            c.scale(scale, scale, r.centerX(), r.centerY())
            lift.color = LiveTheme.tile
            c.drawRoundRect(r, round, round, lift)
        } else {
            card(c, round)
        }
        val ink = if (on) LiveTheme.ink else TEXT
        val soft = (ink and 0x00FFFFFF) or 0xE6000000.toInt()
        val x = left + PAD * k
        val room = (width - 2 * PAD) * k
        minute.color = soft
        kind.color = ink
        who.color = soft
        c.drawText(m.minute.toString() + " min", x, r.top + 48 * k, minute)
        c.drawText(ellipsize(kindOf(m), kind, room), x, r.top + 92 * k, kind)
        c.drawText(ellipsize(m.who, who, room), x, r.top + 130 * k, who)
        if (on && Prefs.primeMotion()) Prefs.primeOutline(c, r, round, k)
        c.restoreToCount(save)
    }

    /** Asked first, so opening Moments never spoils the match. */
    private fun drawAsk(c: Canvas) {
        r.set(X * k, 870 * k, R * k, 1020 * k)
        card(c, LiveTheme.rowRound(k, 24f))
        val top = r.top
        val right = r.right
        val mid = r.centerY()
        val words = Ui.tr("Mostrar momentos", "Show moments")
        val width = button.measureText(words) + 64 * k
        val room = right - 38 * k - width - 32 * k - (X + 38) * k
        c.drawText(ellipsize(Ui.tr("Os momentos podem estragar a partida", "Moments can spoil the match"), ask, room),
            (X + 38) * k, top + 66 * k, ask)
        c.drawText(ellipsize(Ui.tr("Gols e cartões ficam escondidos até você pedir. Você pode mudar isso nos Ajustes.",
            "Goals and cards stay hidden until you say so. You can change this in Settings."), say, room),
            (X + 38) * k, top + 112 * k, say)
        r.set(right - 38 * k - width, mid - 40 * k, right - 38 * k, mid + 40 * k)
        lift.color = LiveTheme.tile
        val round = LiveTheme.button(80 * k, LiveTheme.panelRound(16 * k))
        c.drawRoundRect(r, round, round, lift)
        button.color = LiveTheme.ink
        c.drawText(words, r.left + 32 * k, mid + Ui.halfCap(button), button)
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        /** Tiles on screen; more slide along with the focus. */
        const val TILES = 5

        private val X: Float get() = LiveTheme.edge()
        private val R: Float get() = LiveTheme.right()
        private const val HEAD_Y = 756f
        private const val BAR_Y = 820f
        private const val TOP = 864f
        private const val TILE_H = 156f
        private const val GAP = 20f
        private const val PAD = 22f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xE6F5F5F7.toInt()
        private const val MARK = 0xFFFFB340.toInt()

        /** The tile a press lands on. Pure. */
        @JvmStatic
        fun step(focus: Int, dir: Int, count: Int): Int = max(0, min(count - 1, focus + dir))
    }
}
