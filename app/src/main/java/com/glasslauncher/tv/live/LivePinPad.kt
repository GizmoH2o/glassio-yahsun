package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The parental PIN, as Apple TV's passcode: a card over the dimmed screen, its title, a dot for each number typed,
 * and a number pad (1 to 9, delete, 0, OK); the remote's numbers type too. Checking the PIN, the right one opens at
 * once; a wrong one shakes the dots and clears them, the card staying for another try. Back cancels.
 */
internal class LivePinPad private constructor(
    c: Context,
    private val title: String?,
    hint: String?,
    private val checkAsTyped: Boolean,
    private val done: Done,
    private val cancel: Runnable?,
) : LiveDialog(c) {
    /** What was typed: true when it's done (the card closes), false when it isn't right (it shakes, to try again). */
    fun interface Done {
        fun got(pin: String): Boolean
    }

    private val hint: String = hint ?: ""
    private val pad: Pad = Pad(c)
    private var typed = ""
    private var focus = 0
    private var shakeAt = 0L
    private var finished = false
    private var plain = false

    init {
        setOnCancelListener {
            if (!finished && this.cancel != null) this.cancel.run()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(pad)
        val w = window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        pad.isFocusable = true
        pad.requestFocus()
        LiveSpeech.say(pad, title + (if (hint.isEmpty()) "" else ". $hint"))
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) cancel()
            return true
        }
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
            type(('0'.code + code - KeyEvent.KEYCODE_0).toChar())
        } else if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) {
            type(('0'.code + code - KeyEvent.KEYCODE_NUMPAD_0).toChar())
        } else if (code == KeyEvent.KEYCODE_DEL) {
            delete()
        } else {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> if (focus >= 3) focus -= 3
                KeyEvent.KEYCODE_DPAD_DOWN -> if (focus < 9) focus += 3
                KeyEvent.KEYCODE_DPAD_LEFT -> if (focus % 3 > 0) focus--
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (focus % 3 < 2) focus++
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                    if (e.repeatCount == 0) press(KEYS[focus])
                KeyEvent.KEYCODE_HOME -> return super.dispatchKeyEvent(e)
                else -> {}
            }
        }
        pad.invalidate()
        return true
    }

    private fun press(key: String) {
        if (key == "del") delete()
        else if (key == "ok") submit()
        else type(key[0])
    }

    private fun type(digit: Char) {
        if (typed.length >= MAX) return
        typed += digit
        LiveSpeech.say(pad, typed.length.toString() + "")
        if (checkAsTyped && typed.length >= 4 && done.got(typed)) finish(true)
        pad.invalidate()
    }

    private fun delete() {
        if (!typed.isEmpty()) typed = typed.substring(0, typed.length - 1)
    }

    private fun submit() {
        if (typed.isEmpty()) return
        if (done.got(typed)) {
            finish(true)
            return
        }
        // Not right: the dots shake and clear, to try again.
        shakeAt = SystemClock.uptimeMillis()
        typed = ""
        LiveSpeech.say(pad, Ui.tr("PIN errado", "Wrong PIN"))
        pad.invalidate()
    }

    private fun finish(ok: Boolean) {
        finished = ok
        dismiss()
    }

    /** The card, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Pad(c: Context) : View(c) {
        private val r = RectF()
        private val appear = Spring.enter()
        private var fill: Paint? = null
        private lateinit var ring: Paint
        private lateinit var titleP: Paint
        private lateinit var hintP: Paint
        private lateinit var keyP: Paint
        private lateinit var keyOn: Paint
        private lateinit var warn: Paint
        private var k = 0f
        private var last = 0L
        private val pathDel = Path()

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            ring = Paint(Paint.ANTI_ALIAS_FLAG)
            ring.style = Paint.Style.STROKE
            ring.strokeWidth = 3 * k
            titleP = Ui.text(Ui.displaySemibold, 40 * k, 0xFFF5F5F7.toInt())
            titleP.textAlign = Paint.Align.CENTER
            hintP = Ui.text(Ui.regular, 25 * k, 0x99FFFFFF.toInt())
            hintP.textAlign = Paint.Align.CENTER
            keyP = Ui.numbers(Ui.medium, 40 * k, 0xE6FFFFFF.toInt())
            keyP.textAlign = Paint.Align.CENTER
            keyOn = Ui.numbers(Ui.semibold, 42 * k, 0xFFFFFFFF.toInt())
            keyOn.textAlign = Paint.Align.CENTER
            warn = Ui.text(Ui.medium, 25 * k, 0xFFFF6B5E.toInt())
            warn.textAlign = Paint.Align.CENTER
        }

        /** Dark in the light look too: its card is, and its words are white. */
        override fun draw(canvas: Canvas) = LiveTheme.overVideo { super.draw(canvas) }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else min(0.05f, (now - last) / 1000f)
            last = now
            var moving = appear.step(dt)
            val a = Ui.clamp(appear.value)
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2
            c.drawColor(Ui.alpha(0xB3000000.toInt(), a))
            val cardH = 860 * k
            val top = (h - cardH) / 2 + (1 - a) * 40 * k
            r.set(cx - CARD_W / 2 * k, top, cx + CARD_W / 2 * k, top + cardH)
            // Solid: what's behind doesn't show through.
            val glass = LiveTheme.appleGlass()
            val rr = if (glass) LiveTheme.sheetRound(k, 36f) else LiveTheme.panelRound(36 * k)
            fill.color = Ui.alpha(if (glass) LiveTheme.sheet() or 0xFF000000.toInt() else LiveTheme.panel, a)
            LiveGlass.card(c, r, rr, fill)
            if (glass) {
                val was = ring.strokeWidth
                ring.strokeWidth = 1.5f * k
                ring.color = Ui.alpha(LiveTheme.sheetRim(), a)
                c.drawRoundRect(r, rr, rr, ring)
                ring.strokeWidth = was
            }
            Symbols.draw(context, c, if (plain) "list" else "lock", cx, top + 70 * k, 40 * k, 0xCCFFFFFF.toInt())
            c.drawText(title!!, cx, top + 150 * k, titleP)
            if (!hint.isEmpty()) c.drawText(hint, cx, top + 192 * k, hintP)
            // The dots: one for each number typed (at least four places), shaking a moment after a wrong one.
            val since = now - shakeAt
            val shake = if (since < 450) sin(since / 25.0).toFloat() * 18 * k * (1 - since / 450f) else 0f
            if (since < 450) moving = true
            val places = if (plain) 0 else max(4, typed.length + if (typed.length < MAX && typed.length >= 4) 1 else 0)
            val dotGap = 44 * k
            val dy = top + 262 * k
            val dx0 = cx - (places - 1) * dotGap / 2 + shake
            if (plain) c.drawText(if (typed.isEmpty()) "—" else typed, cx, dy + Ui.halfCap(titleP), titleP)     // the number itself
            for (i in 0 until places) {
                if (i < typed.length) {
                    fill.color = 0xFFF5F5F7.toInt()
                    c.drawCircle(dx0 + i * dotGap, dy, 11 * k, fill)
                } else {
                    ring.color = 0x66FFFFFF
                    c.drawCircle(dx0 + i * dotGap, dy, 10 * k, ring)
                }
            }
            if (since < 1800 && shakeAt > 0) c.drawText(Ui.tr("PIN errado", "Wrong PIN"), cx, dy + 56 * k, warn)
            // The pad: three across, four down.
            val gx = cx - (3 * KEY_W + 2 * GAP) / 2 * k
            val gy = top + 360 * k
            for (i in KEYS.indices) {
                val x = gx + (i % 3) * (KEY_W + GAP) * k
                val y = gy + (i / 3) * (KEY_H + GAP) * k
                r.set(x, y, x + KEY_W * k, y + KEY_H * k)
                val on = i == focus
                if (on) r.inset(-4 * k, -4 * k)
                val kr = LiveTheme.rowRound(k, 20f)
                if (on) LiveFocus.plate(c, r, kr, k)
                else {
                    fill.color = LiveTheme.surface
                    c.drawRoundRect(r, kr, kr, fill)
                }
                val key = KEYS[i]
                val color = if (on) LiveTheme.ink else 0xD9FFFFFF.toInt()
                if (key == "del") {
                    drawDelete(c, r.centerX(), r.centerY(), color)
                } else if (key == "ok") {
                    Symbols.draw(context, c, "check", r.centerX(), r.centerY(), 36 * k, color)
                } else {
                    val p = if (on) keyOn else keyP
                    keyOn.color = LiveTheme.ink
                    c.drawText(key, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                }
            }
            if (moving) postInvalidateOnAnimation() else last = 0
        }

        /** ⌫: a key shape with an ×. */
        private fun drawDelete(c: Canvas, x: Float, y: Float, color: Int) {
            ring.color = color
            val s = 20 * k
            val p = pathDel
            p.reset()
            p.moveTo(x - s * 1.4f, y)
            p.lineTo(x - s * 0.6f, y - s)
            p.lineTo(x + s * 1.3f, y - s)
            p.lineTo(x + s * 1.3f, y + s)
            p.lineTo(x - s * 0.6f, y + s)
            p.close()
            c.drawPath(p, ring)
            c.drawLine(x - s * 0.1f, y - s * 0.4f, x + s * 0.7f, y + s * 0.4f, ring)
            c.drawLine(x + s * 0.7f, y - s * 0.4f, x - s * 0.1f, y + s * 0.4f, ring)
        }
    }

    companion object {
        private val KEYS = arrayOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "del", "0", "ok")
        private const val MAX = 8
        private const val CARD_W = 640f
        private const val KEY_W = 168f
        private const val KEY_H = 100f
        private const val GAP = 16f

        /**
         * `checkAsTyped`: `done` is tried as soon as there are 4 numbers, and after each one more (checking a PIN);
         * otherwise only on OK (a new PIN).
         */
        @JvmStatic
        fun ask(c: Context, title: String?, hint: String?, checkAsTyped: Boolean, done: Done, cancel: Runnable?) {
            LivePinPad(c, title, hint, checkAsTyped, done, cancel).show()
        }

        /** Numbers that aren't secret (a channel's number): shown as typed, not as dots. */
        @JvmStatic
        fun askNumber(c: Context, title: String?, hint: String?, done: Done) {
            val pad = LivePinPad(c, title, hint, false, done, null)
            pad.plain = true
            pad.show()
        }
    }
}
