package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager

/**
 * A name typed with the remote (a profile's), as Search types: the field at the top, the keyboard under it (letters
 * and numbers, a page of symbols, space, delete, Done in the theme's color). A remote's or a keyboard's letters type
 * too. Done (or OK on it) gives the name; Back cancels.
 */
internal class LiveNamePad private constructor(c: Context, private val title: String?, start: String?, private val done: Done) : LiveDialog(c) {
    fun interface Done {
        fun got(name: String)
    }

    private var text: String = start ?: ""
    private var key = 0
    private var symbols = false
    private var caps = text.isEmpty()

    /** A line under the title; dots instead of the text; the longest it may be; capitals at the start of words. */
    private var message = ""
    private var secret = false
    private var words = true
    private var max = MAX

    private val pad: Pad = Pad(c)

    /** The phone remote's keyboard types here too. */
    private val phone by lazy { com.glasslauncher.tv.data.PhonePad.Pad(title.orEmpty(), secret, { text }, { text = it.take(max); caps = false; pad.invalidate() }, { finish() }) }

    override fun onStart() {
        super.onStart()
        com.glasslauncher.tv.data.PhonePad.show(phone)
    }

    override fun onStop() {
        com.glasslauncher.tv.data.PhonePad.hide(phone)
        super.onStop()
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
        LiveSpeech.say(pad, title)
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) dismiss()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (code == KeyEvent.KEYCODE_DEL) {
            delete()
        } else if (e.unicodeChar > 0 && !Character.isISOControl(e.unicodeChar) && code != KeyEvent.KEYCODE_DPAD_CENTER
            && code != KeyEvent.KEYCODE_ENTER) {
            type(e.unicodeChar.toChar())
        } else {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> if (row() > 0) keyAt(row() - 1, col())
                KeyEvent.KEYCODE_DPAD_DOWN -> if (row() < ROWS - 1) keyAt(row() + 1, col())
                KeyEvent.KEYCODE_DPAD_LEFT ->
                    if (key >= CHARS) { if (key > CHARS) key-- } else if (col() > 0) keyAt(row(), col() - 1)
                KeyEvent.KEYCODE_DPAD_RIGHT ->
                    if (key >= CHARS) { if (key < DONE_KEY) key++ } else if (col() < COLS - 1) keyAt(row(), col() + 1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                    if (e.repeatCount == 0) press()
                else -> {}
            }
        }
        pad.invalidate()
        return true
    }

    private fun row(): Int = if (key < CHARS) key / COLS else ROWS - 1

    private fun col(): Int = if (key < CHARS) key % COLS else BOTTOM_COL[key - CHARS]

    private fun keyAt(row: Int, col: Int) {
        if (row < ROWS - 1) {
            key = row * COLS + col
            return
        }
        var i = BOTTOM_COL.size - 1
        while (i > 0 && BOTTOM_COL[i] > col) i--
        key = CHARS + i
    }

    private fun press() {
        if (key < CHARS) type((if (symbols) SYMBOLS else LETTERS)[key])
        else if (key == PAGE_KEY) symbols = !symbols
        else if (key == SPACE_KEY) { if (!text.isEmpty() && !text.endsWith(" ")) type(' ') }
        else if (key == DELETE_KEY) delete()
        else finish()
    }

    /** A letter: a capital at the start of each word (a name's). */
    private fun type(ch0: Char) {
        var ch = ch0
        if (text.length >= max) return
        if (caps && Character.isLetter(ch)) ch = Character.toUpperCase(ch)
        text += ch
        caps = words && ch == ' '
    }

    private fun delete() {
        if (!text.isEmpty()) text = text.substring(0, text.length - 1)
        caps = words && (text.isEmpty() || text.endsWith(" "))
    }

    private fun finish() {
        val name = if (words) text.jtrim() else text
        dismiss()
        done.got(name)
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Pad(c: Context) : View(c) {
        private val r = RectF()
        private val path = Path()
        private val fit = TextPaint()
        private val appear = Spring.enter()
        private var fill: Paint? = null
        private lateinit var stroke: Paint
        private lateinit var titleP: Paint
        private lateinit var field: Paint
        private lateinit var hintP: Paint
        private lateinit var keyText: Paint
        private lateinit var keyTextOn: Paint
        private var k = 0f
        private var last = 0L

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            stroke = Paint(Paint.ANTI_ALIAS_FLAG)
            stroke.style = Paint.Style.STROKE
            stroke.strokeWidth = 3 * k
            stroke.strokeJoin = Paint.Join.ROUND
            titleP = Ui.text(Ui.displaySemibold, 54 * k, 0xFFF5F5F7.toInt())
            titleP.textAlign = Paint.Align.CENTER
            field = Ui.text(Ui.medium, 42 * k, 0xFFF5F5F7.toInt())
            hintP = Ui.text(Ui.regular, 24 * k, 0x80FFFFFF.toInt())
            hintP.textAlign = Paint.Align.CENTER
            keyText = Ui.text(Ui.medium, 32 * k, 0xD9FFFFFF.toInt())
            keyText.textAlign = Paint.Align.CENTER
            keyTextOn = Ui.text(Ui.semibold, 34 * k, 0xFFFFFFFF.toInt())
            keyTextOn.textAlign = Paint.Align.CENTER
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val up = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (up - last) / 1000f)
            last = up
            val moving = appear.step(dt)
            val a = Ui.clamp(appear.value)
            val cx = width / 2f
            LiveTheme.background(c, width, height, a)
            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            c.drawText(title!!, cx, (if (message.isEmpty()) 170 else 150) * k, titleP)
            if (!message.isEmpty()) c.drawText(ellipsizeStart(message, hintP, width - 200 * k), cx, 205 * k, hintP)
            // The field: the name so far, and its blinking caret.
            r.set(cx - FIELD_W / 2 * k, FIELD_Y * k, cx + FIELD_W / 2 * k, (FIELD_Y + FIELD_H) * k)
            fill.color = 0x1FFFFFFF
            c.drawRoundRect(r, FIELD_H / 2 * k, FIELD_H / 2 * k, fill)
            val shown = ellipsizeStart(if (secret) text.replace(ANY, "•") else text, field, r.width() - 120 * k)
            val tx = r.left + 52 * k
            c.drawText(shown, tx, r.centerY() + Ui.halfCap(field), field)
            if ((up / 530) % 2 == 0L) {
                val x = tx + field.measureText(shown) + 6 * k
                fill.color = LiveTheme.text
                c.drawRect(x, r.centerY() - 24 * k, x + 3 * k, r.centerY() + 24 * k, fill)
            }
            postInvalidateDelayed(530)
            drawKeys(c, cx, fill)
            c.drawText(Ui.tr("Os números e letras do controle também digitam", "Your remote's numbers and letters type too"),
                cx, 1052 * k, hintP)
            c.restore()
            if (moving) postInvalidateOnAnimation() else last = 0
        }

        private fun drawKeys(c: Canvas, cx: Float, fill: Paint) {
            val keys = if (symbols) SYMBOLS else LETTERS
            val left = cx - (COLS * KEY_W + (COLS - 1) * GAP) / 2 * k
            for (row in 0 until ROWS) {
                val cols = if (row < ROWS - 1) COLS else BOTTOM_COL.size
                for (i in 0 until cols) {
                    val startCol = if (row < ROWS - 1) i else BOTTOM_COL[i]
                    val span = if (row < ROWS - 1) 1 else BOTTOM_SPAN[i]
                    val x = left + startCol * (KEY_W + GAP) * k
                    val y = (KEYS_Y + row * (KEY_H + GAP)) * k
                    r.set(x, y, x + (span * KEY_W + (span - 1) * GAP) * k, y + KEY_H * k)
                    val index = if (row < ROWS - 1) row * COLS + i else CHARS + i
                    val on = key == index
                    if (on) r.inset(-4 * k, -4 * k)
                    if (on) LiveFocus.plate(c, r, 16 * k * LiveTheme.round, k)
                    else {
                        fill.color = if (index == DONE_KEY) 0x33FFFFFF else LiveTheme.surface
                        c.drawRoundRect(r, 16 * k * LiveTheme.round, 16 * k * LiveTheme.round, fill)
                    }
                    val color = if (on) LiveTheme.ink else 0xD9FFFFFF.toInt()
                    val p = if (on) keyTextOn else keyText
                    keyTextOn.color = LiveTheme.ink
                    if (index < CHARS) {
                        var s = keys.substring(index, index + 1)
                        if (caps && !symbols) s = s.uppercase(Ui.locale())
                        c.drawText(s, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                    } else if (index == SPACE_KEY) {
                        fill.color = color
                        c.drawRoundRect(r.centerX() - 36 * k, r.centerY() + 6 * k, r.centerX() + 36 * k, r.centerY() + 11 * k, 3 * k, 3 * k, fill)
                    } else if (index == DELETE_KEY) {
                        drawDelete(c, r.centerX(), r.centerY(), color)
                    } else {
                        val ts = p.textSize
                        p.textSize = Ui.step(24 * k)
                        val label = if (index == PAGE_KEY) (if (symbols) "abc" else "&?#") else Ui.tr("Pronto", "Done")
                        c.drawText(label, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                        p.textSize = ts
                    }
                }
            }
        }

        /** ⌫: a key shape with an ×. */
        private fun drawDelete(c: Canvas, x: Float, y: Float, color: Int) {
            stroke.color = color
            val s = 15 * k
            path.reset()
            path.moveTo(x - s * 1.4f, y)
            path.lineTo(x - s * 0.6f, y - s)
            path.lineTo(x + s * 1.3f, y - s)
            path.lineTo(x + s * 1.3f, y + s)
            path.lineTo(x - s * 0.6f, y + s)
            path.close()
            c.drawPath(path, stroke)
            c.drawLine(x - s * 0.1f, y - s * 0.4f, x + s * 0.7f, y + s * 0.4f, stroke)
            c.drawLine(x + s * 0.7f, y - s * 0.4f, x - s * 0.1f, y + s * 0.4f, stroke)
        }

        private fun ellipsizeStart(s: String, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, width), TextUtils.TruncateAt.START).toString()
        }
    }

    companion object {
        private const val LETTERS = "abcdefghijklmnopqrstuvwxyz1234567890"
        private const val SYMBOLS = "&'-.,:!?#+()/@*\"_;=%\$€£~[]<>|^{}\\`°§"
        private const val COLS = 6
        private const val ROWS = 7
        private const val CHARS = 36
        private const val MAX = 20
        private const val PAGE_KEY = CHARS
        private const val SPACE_KEY = CHARS + 1
        private const val DELETE_KEY = CHARS + 2
        private const val DONE_KEY = CHARS + 3
        private val BOTTOM_COL = intArrayOf(0, 1, 3, 4)
        private val BOTTOM_SPAN = intArrayOf(1, 2, 1, 2)
        private const val FIELD_W = 900f
        private const val FIELD_H = 96f
        private const val FIELD_Y = 240f
        private const val KEY_W = 96f
        private const val KEY_H = 76f
        private const val GAP = 10f
        private const val KEYS_Y = 400f
        private val ANY = Regex(".")

        @JvmStatic
        fun ask(c: Context, title: String?, start: String?, done: Done) {
            LiveNamePad(c, title, start, done).show()
        }

        /**
         * Any text (a link, a sign-in field, a search), on the same keyboard: `message` under the title (null for none),
         * dots for a `secret`, up to 500 characters, no capital letters added. Done gives it as typed (spaces kept).
         */
        @JvmStatic
        fun type(c: Context, title: String?, message: String?, start: String?, secret: Boolean, done: Done) {
            val p = LiveNamePad(c, title, start, done)
            p.message = message ?: ""
            p.secret = secret
            p.max = 500
            p.words = false
            p.caps = false
            p.show()
        }
    }
}
