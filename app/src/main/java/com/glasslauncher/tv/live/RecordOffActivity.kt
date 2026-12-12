package com.glasslauncher.tv.live

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager

/**
 * The TV was turned off while something records (RecordOff): a card (Black screen, Turn off anyway, Keep watching; the
 * first by itself after 8 seconds), then black, at the lowest light and silent, until the recordings are over: the TV
 * goes to sleep then. Any key shows what's recording for a moment, OK or Back the card. Home leaves it.
 */
open class RecordOffActivity : Activity() {
    private lateinit var view: Screen
    private var black = false
    private var sleeping = false
    private var focus = 0
    private var askUntil = 0L
    private var lineUntil = 0L
    private var lastCheck = 0L
    private var rec: LiveRecordings.Rec? = null
    private var next = 0L
    private var silence: AudioFocusRequest? = null

    private val tick: Runnable = object : Runnable {
        override fun run() {
            view.postDelayed(this, TICK_MS)
            step()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.init(this)
        LiveTheme.load(this)
        if (Build.VERSION.SDK_INT >= 27) {
            setTurnScreenOn(true)
            setShowWhenLocked(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = Screen(this)
        setContentView(view)
        RecordOff.shown = this
        show(intent)
        view.post(tick)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        show(intent)
    }

    private fun show(intent: Intent) {
        RecordOff.touch(this)
        if (intent.getBooleanExtra(RecordOff.BLACK, false)) black()
        else ask()
    }

    /** The question, counting down to black. */
    private fun ask() {
        black = false
        focus = 0
        askUntil = SystemClock.uptimeMillis() + ASK_MS
        light(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        hush(false)
        check()
        view.invalidate()
        LiveSpeech.say(view, line() + ". " + name(0))
    }

    private fun black() {
        black = true
        lineUntil = SystemClock.uptimeMillis() + LINE_MS
        light(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF)
        hush(true)
        check()
        view.invalidate()
        AppLog.w("live: black screen while recording")
    }

    private fun light(level: Float) {
        val p = window.attributes
        p.screenBrightness = level
        window.attributes = p
    }

    /** Whatever else plays, quiet while it's black. */
    private fun hush(on: Boolean) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val had = silence
        if (on && had == null) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).build()
            silence = request
            am.requestAudioFocus(request)
        } else if (!on && had != null) {
            am.abandonAudioFocusRequest(had)
            silence = null
        }
    }

    /** What's recording and what's next, read now. */
    private fun check() {
        lastCheck = SystemClock.uptimeMillis()
        rec = RecordOff.recording(this)
        next = if (rec == null) RecordOff.next(this) else 0
    }

    private fun step() {
        if (sleeping || isFinishing) return
        val now = SystemClock.uptimeMillis()
        RecordOff.touch(this)
        if (!getSystemService(PowerManager::class.java).isInteractive) {     // not on yet: its seconds start when it is
            askUntil = now + ASK_MS
            lineUntil = now + LINE_MS
            return
        }
        if (now - lastCheck >= 5_000) {
            check()
            if (rec == null && !RecordOff.waits(next, System.currentTimeMillis())) {
                if (black) off()
                else finish()      // over while asked: the TV is on and someone may be there
                return
            }
        }
        if (!black) {
            if (now >= askUntil) black()
            else view.invalidate()      // the seconds
        }
    }

    /** Off, for real: the TV's standby. */
    private fun off() {
        if (sleeping) return
        sleeping = true
        RecordOff.letGo = true
        view.invalidate()
        AppLog.w("live: the TV to sleep, " + (if (rec == null) "the recording is over" else "as asked"))
        RecordOff.sleep(this) {       // couldn't: the TV's own settings turn it off
            RecordOff.letGo = false
            finish()
        }
    }

    /** The screen went off: Power again, or ours. */
    fun gone() {
        finish()
    }

    private fun choose() {
        if (focus == 0) black()
        else if (focus == 1) off()
        else finish()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE) return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN || sleeping || e.repeatCount > 0) return true
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (black) {
            if (ok || code == KeyEvent.KEYCODE_BACK) ask()
            else lineUntil = SystemClock.uptimeMillis() + LINE_MS
            view.invalidate()
            return true
        }
        askUntil = SystemClock.uptimeMillis() + ASK_MS      // still choosing
        if (ok) choose()
        else if (code == KeyEvent.KEYCODE_BACK) finish()
        else if (code == KeyEvent.KEYCODE_DPAD_LEFT) focus = Math.max(0, focus - 1)
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) focus = Math.min(2, focus + 1)
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) LiveSpeech.say(view, name(focus))
        view.invalidate()
        return true
    }

    /** Home: whoever pressed it is watching again. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!sleeping) finish()
    }

    override fun finish() {
        done()
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        done()
        super.onDestroy()
    }

    private fun done() {
        view.removeCallbacks(tick)
        hush(false)
        if (RecordOff.shown === this) {
            RecordOff.shown = null
            RecordOff.untouch(this)
        }
    }

    private fun line(): String {
        val r = rec
        return if (r != null && r.fetch) Ui.tr("Da reprise: ", "From catch-up: ") + LiveStreams.name(r)
        else if (r != null) Ui.tr("Gravando até ", "Recording until ") + Ui.time(r.end)
        else if (next > 0) Ui.tr("Próxima gravação: ", "Next recording: ") + Ui.time(next)
        else Ui.tr("Gravando", "Recording")
    }

    /** Drawn by hand (1920 × 1080 space). */
    private inner class Screen(c: Context) : View(c) {
        private val r = RectF()
        private val fit = TextPaint()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private lateinit var titleP: Paint
        private lateinit var meta: Paint
        private lateinit var button: Paint
        private lateinit var buttonOn: Paint
        private lateinit var faint: Paint
        private var k = 0f

        init {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            titleP = Ui.text(Ui.displaySemibold, 46 * k, 0xFFF5F5F7.toInt())
            meta = Ui.text(Ui.medium, 27 * k, 0xB3FFFFFF.toInt())
            button = Ui.text(Ui.semibold, 27 * k, 0xFFF5F5F7.toInt())
            button.textAlign = Paint.Align.CENTER
            buttonOn = Ui.text(Ui.semibold, 27 * k, LiveTheme.ink)
            buttonOn.textAlign = Paint.Align.CENTER
            faint = Ui.text(Ui.medium, 25 * k, 0xFF5F5E5A.toInt())
            faint.textAlign = Paint.Align.RIGHT
        }

        override fun onDraw(c: Canvas) {
            if (sleeping) return
            if (black) {
                val left = lineUntil - SystemClock.uptimeMillis()
                if (left <= 0) return
                val a = Math.min(1f, left / 1500f)
                val x = width - 80 * k
                val y = height - 70 * k
                val s = line()
                faint.alpha = Math.round(255 * a)
                c.drawText(s, x, y, faint)
                fill.color = 0xFF791F1F.toInt()
                fill.alpha = Math.round(255 * a)
                c.drawCircle(x - faint.measureText(s) - 24 * k, y - 9 * k, 8 * k, fill)
                postInvalidateDelayed(if (left > 1500) left - 1500 else 50)
                return
            }
            val round = 28 * k * LiveTheme.round
            val cardLeft = 80 * k
            val cardRight = width - 80 * k
            val cardBottom = height - 70 * k
            r.set(cardLeft, cardBottom - 300 * k, cardRight, cardBottom)
            fill.color = 0xFF1E1E22.toInt()
            c.drawRoundRect(r, round, round, fill)
            var x = cardLeft + 48 * k
            val w = r.width() - 96 * k
            val y = r.top
            c.drawText(cut(line(), titleP, w), x, y + 76 * k, titleP)
            val recNow = rec
            val on = if (recNow == null) "" else LiveCountry.named(context, recNow.ch)
            val show = if (recNow == null || recNow.title.isEmpty()) on else recNow.title + "  ·  " + on
            c.drawText(cut(show, meta, w), x, y + 122 * k, meta)
            c.drawText(cut(Ui.tr("A TV fica ligada com a tela preta para terminar, depois desliga.",
                "The TV stays on with a black screen to finish it, then turns off."), meta, w), x, y + 162 * k, meta)
            val s = Math.max(1L, (askUntil - SystemClock.uptimeMillis() + 999) / 1000)
            for (i in 0 until 3) {
                val t = if (i == 0) name(0) + "  ·  " + s else name(i)
                val bw = button.measureText(if (i == 0) name(0) + "  ·  8" else t) + 64 * k
                r.set(x, cardBottom - 108 * k, x + bw, cardBottom - 40 * k)
                fill.color = if (i == focus) LiveTheme.tile else 0x2EFFFFFF
                c.drawRoundRect(r, 34 * k, 34 * k, fill)
                val p = if (i == focus) buttonOn else button
                c.drawText(t, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                x += bw + 20 * k
            }
        }

        private fun cut(s: String?, p: Paint, w: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, w), TextUtils.TruncateAt.END).toString()
        }
    }

    companion object {
        private const val ASK_MS = 8_000L
        private const val LINE_MS = 10_000L
        private const val TICK_MS = 1_000L

        private fun name(i: Int): String {
            return if (i == 0) Ui.tr("Tela preta", "Black screen") else if (i == 1) Ui.tr("Desligar mesmo assim", "Turn off anyway")
            else Ui.tr("Continuar assistindo", "Keep watching")
        }
    }
}
