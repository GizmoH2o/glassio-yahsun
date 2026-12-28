package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.KeyEvent
import kotlin.math.max
import kotlin.math.min

/**
 * Play all moments: each goal and red card in turn, from a little before to a little after (Settings › Each moment
 * lasts). A card says which one as it starts, then leaves the picture alone. ▶ the next, ◀ the one before, OK pauses,
 * Back plays on from there; anything else on the remote does what it always does, and ends it too.
 */
internal class LiveHighlights(private val view: LiveView) {
    private val slide = Spring.enter()
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var small: Paint
    private lateinit var who: Paint
    private lateinit var score: Paint
    private var k = 1f
    private var match: LiveMoments.Match? = null
    private var show: Xtream.Program? = null
    private var channel = 0
    private var at = 0
    private var on = false
    private var from = 0L
    private var to = 0L
    private var wentAt = 0L
    private var cardUntil = 0L
    private val redraw = Runnable { view.postInvalidate() }
    private val tick = Runnable { tick() }

    fun size(scale: Float) {
        k = scale
        small = Ui.numbers(Ui.medium, 25 * k, 0)
        who = Ui.text(Ui.displaySemibold, 38 * k, 0)
        score = Ui.numbers(Ui.displaySemibold, 64 * k, 0)
    }

    fun on(): Boolean = on

    /** Its card is on the picture. */
    fun carded(): Boolean = on && !view.overlay.visible() && slide.target > 0f

    fun start(match: LiveMoments.Match, show: Xtream.Program) {
        if (match.moments.isEmpty()) return
        this.match = match
        this.show = show
        channel = view.live.playing()?.id ?: return
        on = true
        slide.snap(0f)
        play(0)
    }

    /** Over: what's playing goes on from where it is. */
    fun stop() {
        if (!on) return
        AppLog.w("live: moments over at " + view.live.position() / 1000 + " s")
        on = false
        slide.target = 0f
        view.removeCallbacks(tick)
        view.invalidate()
    }

    private fun play(i: Int, jump: Boolean = true) {
        val m = match!!.moments[i]
        val clip = clip(m.at, LiveOptions.momentLength(view.context) * 1000L)
        AppLog.w("live: moment " + (i + 1) + " of " + match!!.moments.size + ", " + clip[0] / 1000 + " to " + clip[1] / 1000 + " s, from " + view.live.position() / 1000 + " s")
        at = i
        from = clip[0]
        to = clip[1]
        if (jump) {
            wentAt = SystemClock.uptimeMillis()
            view.goToMoment(show!!, from)
            view.overlay.hide()        // (a past show starting brings the bar)
        }
        cardUntil = SystemClock.uptimeMillis() + CARD_MS
        LiveSpeech.say(view, LivePlayerMoments.minuteOf(m) + Ui.min() + ", " + kindOf(m) + ", " + m.player)
        view.removeCallbacks(tick)
        view.postDelayed(tick, TICK)
        view.invalidate()
    }

    /** The next one; after the last, the show just goes on. */
    private fun next(jump: Boolean = true) {
        if (at + 1 < match!!.moments.size) play(at + 1, jump)
        else {
            stop()
            view.notices.flash(Ui.tr("Esse foi o último momento", "That was the last moment"))
        }
    }

    private fun tick() {
        if (!on) return
        val now = SystemClock.uptimeMillis()
        val live = view.live
        val past = live.catchup()
        if (view.mode != LiveView.WATCH || live.playing()?.id != channel || (past == null || past.start != show!!.start) && now - wentAt > START_MS) {
            stop()
            return
        }
        if (past != null && now - wentAt > SETTLE_MS) {
            val pos = live.position()
            val following = match!!.moments.getOrNull(at + 1)
            when (after(pos, from, to)) {
                GONE -> {        // taken somewhere else (the phone, the bar): it's theirs now
                    stop()
                    return
                }
                // The next one is already under way: no jump back into it.
                DONE -> {
                    val start = if (following == null) Long.MAX_VALUE else clip(following.at, LiveOptions.momentLength(view.context) * 1000L)[0]
                    next(start > pos)
                    return
                }
            }
        }
        view.postDelayed(tick, TICK)
        view.invalidate()
    }

    /** While it plays them and the bar isn't in use: true for what it takes. */
    fun key(code: Int): Boolean {
        if (!on || view.overlay.armed()) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_NEXT -> next()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> play(max(0, at - 1))
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                view.live.togglePause()
                cardUntil = SystemClock.uptimeMillis() + CARD_MS
            }
            else -> {
                stop()
                return false
            }
        }
        view.invalidate()
        return true
    }

    private fun kindOf(m: LiveMoments.Moment): String =
        if (m.kind == LiveMoments.GOAL) Ui.tr("Gol", "Goal") else Ui.tr("Cartão vermelho", "Red card")

    fun step(dt: Float): Boolean {
        slide.target = if (on && (SystemClock.uptimeMillis() < cardUntil || view.live.paused())) 1f else 0f
        return slide.step(dt)
    }

    fun draw(c: Canvas) {
        val a = Ui.clamp(slide.value)
        val m = match?.moments?.getOrNull(at)
        if (a <= 0.004f || m == null || view.overlay.visible()) return
        val all = match!!
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, view.width.toFloat(), view.height.toFloat(), Math.round(255 * a)) else c.save()
        c.translate(0f, (1 - a) * 40 * k)
        val left = LiveTheme.edge() * k
        r.set(left, TOP * k, left + WIDE * k, FOOT * k)
        val round = LiveTheme.sheetRound(k, 28f)
        fill.color = LiveTheme.cardOverVideo()
        c.drawRoundRect(r, round, round, fill)
        LiveTheme.rim(c, r, round, 1.5f * k)
        LiveCrest.draw(c, view.context, if (m.home) all.homeLogo else all.awayLogo, if (m.home) all.home else all.away, if (m.home) all.homeColor else all.awayColor,
            left + 70 * k, r.top + 66 * k, 76 * k, LiveTheme.card, redraw)
        val nums = m.homeScore.toString() + " – " + m.awayScore
        score.color = TEXT
        val wide = score.measureText(nums)
        val right = r.right - 32 * k
        c.drawText(nums, right - wide, r.top + 66 * k + Ui.halfCap(score), score)
        val x = left + 130 * k
        val room = right - wide - 24 * k - x
        small.color = SOFT
        who.color = TEXT
        Marquee.line(c, kindOf(m) + ", " + LivePlayerMoments.minuteOf(m) + Ui.min(), x, r.top + 54 * k, room, small, k)
        Marquee.line(c, m.player.ifEmpty { if (m.home) all.homeName else all.awayName }, x, r.top + 98 * k, room, who, k)
        // One piece for each, this one filling as it plays.
        val n = all.moments.size
        val gap = 10 * k
        val each = (right - left - 32 * k - gap * (n - 1)) / n
        val done = if (view.live.catchup() == null) 0f else Ui.clamp((view.live.position() - from) / max(1f, (to - from).toFloat()))
        for (i in 0 until n) {
            val px = left + 32 * k + i * (each + gap)
            fill.color = 0x4DF5F5F7
            c.drawRoundRect(px, r.top + 134 * k, px + each, r.top + 142 * k, 4 * k, 4 * k, fill)
            val part = if (i < at) 1f else if (i == at) done else 0f
            fill.color = TEXT
            if (part > 0f) c.drawRoundRect(px, r.top + 134 * k, px + each * part, r.top + 142 * k, 4 * k, 4 * k, fill)
        }
        Marquee.line(c, (if (at + 1 < n) Ui.tr("▶ o próximo", "▶ the next one") + "     " else "") + Ui.tr("Voltar segue daqui", "Back plays on from here"), left + 32 * k, r.top + 186 * k, right - left - 32 * k, small, k)
        c.restoreToCount(save)
    }

    companion object {
        private const val WIDE = 860f
        private const val TOP = 804f
        private const val FOOT = 1016f
        private const val TICK = 500L
        private const val CARD_MS = 7000L
        /** How long a jump may take before where it is says anything, and a past show to start at all. */
        private const val SETTLE_MS = 3000L
        private const val START_MS = 10_000L
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xCCF5F5F7.toInt()
        const val PLAYING = 0
        const val DONE = 1
        const val GONE = 2

        /** Where one that long starts and ends round `at`: a little more of it before than after. Pure. */
        @JvmStatic
        fun clip(at: Long, length: Long): LongArray {
            val before = length * 55 / 100
            return longArrayOf(max(0L, at - before), at + length - before)
        }

        /** What being at `pos` says: still in it, past its end, or somewhere else (a past show starts on its minute). Pure. */
        @JvmStatic
        fun after(pos: Long, from: Long, to: Long): Int =
            if (pos < from - 90_000 || pos > to + 15_000) GONE else if (pos >= to) DONE else PLAYING
    }
}
