package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.view.KeyEvent

/**
 * What plays after a past show or a recording, in a small card in the corner: it counts the last seconds down, so the
 * next show starts as this one finishes. ◀ ▶ go between its two buttons, OK presses one, Back is Not now. While the
 * player's bar is in use the card only shows, out of its way.
 */
internal class LiveNextCard(private val view: android.view.View) {
    private val r = RectF()
    private var head: Paint? = null
    private var name: Paint? = null
    private var button: Paint? = null
    private var fill: Paint? = null
    private val fit = TextPaint()
    private var title: String? = ""
    private var label: String? = ""
    private var play: Runnable? = null
    private var refuse: Runnable? = null
    private var left = 0
    private var focus = 0
    private var showing = false
    private var pressed = false
    private var headline: String? = null
    private var no: String? = null
    /** An episode's still, at the left of a wider card (asked for as it draws, null while it comes); null: words alone. */
    @JvmField var picture: (() -> Bitmap?)? = null
    private val clip = Path()

    fun show(title: String?, label: String?, left: Int, play: Runnable?, refuse: Runnable?) {
        this.title = title
        this.label = label
        this.left = left
        this.play = play
        this.refuse = refuse
        headline = null
        no = null
        focus = 0
        pressed = false
        showing = true
        LiveSpeech.say(view, Ui.tr("A seguir: ", "Up next: ") + title)
        view.invalidate()
    }

    /** Another question than what's next: its own line (the seconds after it, -1 for none), any time, with its own second button. */
    fun ask(headline: String?, title: String?, label: String?, no: String?, left: Int, play: Runnable?, refuse: Runnable?) {
        show(title, label, left, play, refuse)
        this.headline = headline
        this.no = no
        LiveSpeech.say(view, headline + (if (left < 0) "" else left) + ". " + title)
        view.invalidate()
    }

    /** One of those is up: it stays, live too. */
    fun any(): Boolean = showing && headline != null

    private fun refusal(): String? = no ?: Ui.tr("Agora não", "Not now")

    fun left(seconds: Int) {
        if (!showing || seconds == left) return
        left = seconds
        view.invalidate()
    }

    fun hide() {
        if (!showing) return
        showing = false
        view.invalidate()
    }

    fun showing(): Boolean = showing

    /** Back on it: not now. */
    fun back() {
        act(false)
    }

    private fun act(yes: Boolean) {
        val run = if (yes) play else refuse
        hide()
        run?.run()
    }

    /** A key while it shows; false for the ones that aren't its own. A press that began on it ends on it. */
    fun key(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (ok && pressed) {
            if (!down) pressed = false
            return true
        }
        if (!showing) return false
        if (ok) {
            if (down && e.repeatCount == 0) {
                pressed = true
                act(focus == 0)
            }
            return true
        }
        if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false
        if (down) {
            focus = if (code == KeyEvent.KEYCODE_DPAD_LEFT) 0 else 1
            LiveSpeech.say(view, if (focus == 0) label else refusal())
            view.invalidate()
        }
        return true
    }

    /** `high`: the player's bar is up, so at the top instead. */
    fun draw(c: Canvas, k: Float, high: Boolean) {
        if (!showing) return
        if (head == null) {
            head = Ui.text(Ui.medium, 24 * k, 0xFFD2D2D7.toInt())
            name = Ui.text(Ui.semibold, 32 * k, 0xFFFFFFFF.toInt())
            button = Ui.text(Ui.semibold, 26 * k, 0xFFFFFFFF.toInt())
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
        }
        val head = head!!
        val name = name!!
        val button = button!!
        val fill = fill!!
        val still = picture
        val wide = if (still != null) W + STILL else W
        val x0 = (1920 - LiveTheme.edge() - wide) * k
        val x = if (still != null) x0 + STILL * k else x0      // where the words' part begins
        val y = (if (high) 124f /* under the clock */ else 1080 - 72 - H) * k
        val pad = 30 * k
        val rr = if (LiveTheme.appleGlass()) LiveTheme.sheetRound(k, 24f) else LiveTheme.rowRound(k, 24f)
        r.set(x0, y, x0 + wide * k, y + H * k)
        fill.color = LiveTheme.cardOverVideo()
        c.drawRoundRect(r, rr, rr, fill)
        LiveTheme.rim(c, r, rr, 1.5f * k)
        if (still != null) {
            val inset = 16 * k
            r.set(x0 + inset, y + inset, x, y + H * k - inset)
            val round = maxOf(4 * k, rr - inset)
            c.save()
            clip.rewind()
            clip.addRoundRect(r, round, round, Path.Direction.CW)
            c.clipPath(clip)
            c.drawColor(0xFF26262A.toInt())
            still()?.let { b ->
                val s = maxOf(r.width() / b.width, r.height() / b.height)
                val cx = r.centerX(); val cy = r.centerY()
                r.set(cx - b.width * s / 2, cy - b.height * s / 2, cx + b.width * s / 2, cy + b.height * s / 2)
                fill.color = -1
                fill.isFilterBitmap = true
                c.drawBitmap(b, null, r, fill)
            }
            c.restore()
        }
        c.drawText((headline ?: Ui.tr("A seguir em ", "Up next in ")) + if (left < 0) "" else if (headline == null) "$left" else "$left s", x + pad, y + 50 * k, head)
        fit.set(name)
        Marquee.line(c, title, x + pad, y + 98 * k, W * k - 2 * pad, name, k, true)
        var bx = x + pad
        for (i in 0 until 2) {
            val t = (if (i == 0) label else refusal())!!
            val bw = button.measureText(t) + 48 * k
            val round = LiveTheme.button(58 * k, LiveTheme.panelRound(14 * k))
            r.set(bx, y + 126 * k, bx + bw, y + 184 * k)
            val on = !high && i == focus
            fill.color = if (on) LiveTheme.tile else 0x2EFFFFFF
            c.drawRoundRect(r, round, round, fill)
            button.color = if (on) LiveTheme.ink else 0xFFFFFFFF.toInt()
            c.drawText(t, bx + 24 * k, r.centerY() + Ui.halfCap(button), button)
            bx += bw + 12 * k
        }
    }

    companion object {
        private const val W = 520f
        private const val H = 214f
        /** A 16:9 still's share of the card, its margin with it. */
        private const val STILL = 340f
    }
}
