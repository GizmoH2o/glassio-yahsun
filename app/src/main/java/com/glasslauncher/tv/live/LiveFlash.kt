package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View

/** A message for two seconds, as Glassio's notice: a pill at the top that slides down, then goes. */
internal class LiveFlash(private val view: View) {
    private var notice = ""
    private var at: Long = 0
    private var top = 168f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    fun show(message: String?, top: Float) {
        notice = message ?: ""
        at = SystemClock.uptimeMillis()
        this.top = top
        if (notice.isNotEmpty()) LiveSpeech.say(view, notice)
        view.invalidate()
    }

    fun showing(): Boolean = notice.isNotEmpty() && SystemClock.uptimeMillis() - at <= IN + HOLD + OUT

    /** True while it's moving or up. */
    fun draw(c: Canvas, k: Float, w: Int): Boolean {
        if (notice.isEmpty()) return false
        val t = SystemClock.uptimeMillis() - at
        if (t > IN + HOLD + OUT) { notice = ""; return false }
        val a = if (t < IN) easeOut(t / IN.toFloat())
        else if (t < IN + HOLD) 1f else 1f - easeIn((t - IN - HOLD) / OUT.toFloat())
        text.typeface = Ui.medium
        text.textSize = Ui.step(26 * k)
        text.color = 0xFFFFFFFF.toInt()
        val s = TextUtils.ellipsize(notice, text, 1200 * k, TextUtils.TruncateAt.END).toString()
        val tw = text.measureText(s)
        val padX = 44 * k
        val hh = 26 * k * 0.72f + 44 * k
        val y = top * k - (1f - a) * 44 * k
        box.set(w / 2f - tw / 2 - padX, y, w / 2f + tw / 2 + padX, y + hh)
        val alpha = Math.round(255 * a)
        fill.color = 0xFF232327.toInt()
        fill.alpha = alpha
        c.drawRoundRect(box, hh / 2, hh / 2, fill)
        rim.style = Paint.Style.STROKE
        rim.strokeWidth = 1.2f * k
        rim.color = 0x1AFFFFFF
        rim.alpha = Math.round(0x1A * a)
        c.drawRoundRect(box, hh / 2, hh / 2, rim)
        text.alpha = alpha
        c.drawText(s, w / 2f - tw / 2, box.centerY() + Ui.halfCap(text), text)
        return true
    }

    private companion object {
        const val IN = 260L
        const val HOLD = 2600L
        const val OUT = 220L
        fun easeOut(x: Float): Float { val v = Math.max(0f, Math.min(1f, x)); return 1 - (1 - v) * (1 - v) * (1 - v) }
        fun easeIn(x: Float): Float { val v = Math.max(0f, Math.min(1f, x)); return v * v * v }
    }
}
