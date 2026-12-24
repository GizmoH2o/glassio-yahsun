package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import kotlin.math.max
import kotlin.math.min

/**
 * A channel that keeps stopping: what can be done about it, over the video. Only what there is for that channel; nothing
 * happens by itself. ◀ ▶ go between the choices, OK takes one, Back (or waiting) stays.
 */
internal class LiveTroubleCard(private val view: LiveView) {
    class Choice(@JvmField val text: String?, @JvmField val act: Runnable?)

    private val r = RectF()
    private val fit = TextPaint()
    private var head: Paint? = null
    private var line: Paint? = null
    private var button: Paint? = null
    private var fill: Paint? = null
    private var title: String? = ""
    private var note: String? = ""
    private val choices = ArrayList<Choice>()
    private var focus = 0
    private var channel = 0
    private var shownAt = 0L
    private var showing = false
    private var pressed = false
    private var away: Runnable? = null
    private val late = Runnable { back() }

    /** `away`: put away without a choice. */
    fun show(channel: Int, title: String?, note: String?, list: List<Choice>, away: Runnable?) {
        this.channel = channel
        this.title = title
        this.note = note
        this.away = away
        choices.clear()
        choices.addAll(list)
        choices.add(Choice(Ui.tr("Ficar aqui", "Stay here"), null))
        focus = 0
        pressed = false
        showing = true
        shownAt = SystemClock.uptimeMillis()
        stay()
        LiveSpeech.say(view, title + ", " + choices[0].text)
        view.invalidate()
    }

    fun showing(): Boolean = showing

    /** What's playing: another channel (or a past show) and it goes. */
    fun on(ch: Xtream.Channel?, live: Boolean) {
        if (showing && (ch == null || ch.id != channel || !live)) hide()
    }

    private fun stay() {
        view.removeCallbacks(late)
        view.postDelayed(late, SHOWN_MS)
    }

    private fun hide() {
        showing = false
        view.removeCallbacks(late)
        view.invalidate()
    }

    fun back() {
        if (!showing) return
        hide()
        away?.run()
    }

    /** A key; `clear`: it's on screen, nothing over it. False for the ones that aren't its own. */
    fun key(e: KeyEvent, clear: Boolean): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && pressed) {
            if (!down) pressed = false
            return true
        }
        if (!showing || !clear) return false
        if (ok) {
            if (!down) return false        // pressed before it came: what it was for ends there
            if (e.repeatCount > 0) return true
            pressed = true
            if (SystemClock.uptimeMillis() - shownAt < GUARD_MS) return true     // meant for what was there before
            val c = choices[focus]
            if (c.act == null) {
                back()
            } else {
                hide()
                c.act.run()
            }
            return true
        }
        if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false
        if (down) {
            val to = max(0, min(choices.size - 1, focus + if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1))
            if (to != focus) LiveSpeech.say(view, choices[to].text)
            focus = to
            stay()
            view.invalidate()
        }
        return true
    }

    fun draw(c: Canvas, k: Float) {
        if (!showing) return
        if (head == null) {
            head = Ui.text(Ui.semibold, 34 * k, 0xFFFFFFFF.toInt())
            line = Ui.text(Ui.medium, 25 * k, 0xFFD2D2D7.toInt())
            button = Ui.text(Ui.semibold, 26 * k, 0xFFFFFFFF.toInt())
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
        }
        val head = head!!
        val line = line!!
        val button = button!!
        val fill = fill!!
        val pad = 36 * k
        val gap = 12 * k
        val most = 1560 * k
        var buttons = -gap
        // Long names (a copy's, the match's channel) give way so all the buttons are there.
        val each = (most - (choices.size - 1) * gap) / choices.size - 56 * k
        val texts = Array(choices.size) { "" }
        for (i in texts.indices) {
            texts[i] = ellipsize(choices[i].text, button, each)
            buttons += button.measureText(texts[i]) + 56 * k + gap
        }
        val room = min(most, max(buttons, head.measureText(title)))
        val wd = room + 2 * pad
        val ht = 226 * k
        val x = (1920 * k - wd) / 2
        val y = (1080 - 72) * k - ht
        r.set(x, y, x + wd, y + ht)
        val rr = if (LiveTheme.appleGlass()) LiveTheme.sheetRound(k, 24f) else LiveTheme.rowRound(k, 24f)
        fill.color = LiveTheme.cardOverVideo()
        c.drawRoundRect(r, rr, rr, fill)
        LiveTheme.rim(c, r, rr, 1.5f * k)
        c.drawText(ellipsize(title, head, room), x + pad, y + 58 * k, head)
        c.drawText(ellipsize(note, line, room), x + pad, y + 98 * k, line)
        var bx = x + pad
        val round = LiveTheme.button(62 * k, LiveTheme.panelRound(14 * k))
        for (i in texts.indices) {
            val bw = button.measureText(texts[i]) + 56 * k
            r.set(bx, y + 128 * k, bx + bw, y + 190 * k)
            val on = i == focus
            fill.color = if (on) LiveTheme.tile else 0x2EFFFFFF
            c.drawRoundRect(r, round, round, fill)
            button.color = if (on) LiveTheme.ink else 0xFFFFFFFF.toInt()
            c.drawText(texts[i], bx + 28 * k, r.centerY() + Ui.halfCap(button), button)
            bx += bw + gap
        }
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s, fit, max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        /** This many stops within this long brings it. */
        const val TIMES = 3
        const val WITHIN_MS = 5 * 60_000L
        /** Stopping again this soon after is the same stop (its tries). */
        const val SAME_MS = 8000L
        /** Put away, it isn't offered again on that channel for this long. */
        const val SNOOZE_MS = 10 * 60_000L
        private const val SHOWN_MS = 20_000L
        private const val GUARD_MS = 700L

        /** `times` with one more stop at `now`: those still counting; the same list when it's the last one over again. Pure. */
        @JvmStatic
        fun stop(times: List<Long>, now: Long): List<Long> {
            if (!times.isEmpty() && now - times[times.size - 1] < SAME_MS) return times
            val out = ArrayList<Long>()
            for (t in times) if (now - t < WITHIN_MS) out.add(t)
            out.add(now)
            return out
        }
    }
}
