package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint

/** Captions in the size, colour and background picked in the settings, over Live TV and what's played on demand. */
internal class LiveCaptions(private val context: Context) {
    private var style = 0
    private var paint: TextPaint? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    /** Their look changed: made again for the next ones. */
    fun changed() { paint = null }

    fun layout(text: String, k: Float, width: Float = WIDTH): StaticLayout {
        val p = paint ?: TextPaint(Ui.text(Ui.medium, LiveOptions.CC_SIZES[LiveOptions.ccSize(context)] * k,
            LiveOptions.CC_COLORS[LiveOptions.ccColor(context)])).also {
            style = LiveOptions.ccStyle(context)
            it.strokeJoin = Paint.Join.ROUND
            paint = it
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, p, Math.round(width * k))
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setMaxLines(4).build()
    }

    /** Lines of captions, their last at `bottom`: on a dark band, a black box, or outlined in black with nothing behind. */
    fun draw(c: Canvas, layout: StaticLayout, cx: Float, bottom: Float, k: Float) {
        var widest = 0f
        for (i in 0 until layout.lineCount) widest = Math.max(widest, layout.getLineWidth(i))
        val top = bottom - layout.height
        if (style != LiveOptions.CC_OUTLINE) {
            fill.color = if (style == LiveOptions.CC_BOX) 0xFF000000.toInt() else 0xB3000000.toInt()
            r.set(cx - widest / 2 - 20 * k, top - 10 * k, cx + widest / 2 + 20 * k, bottom + 10 * k)
            val round = (if (style == LiveOptions.CC_BOX) 4 else 12) * k
            c.drawRoundRect(r, round, round, fill)
        }
        c.save()
        c.translate(cx - layout.width / 2f, top)
        if (style == LiveOptions.CC_OUTLINE) {       // the outline first, the letters over it
            val p = layout.paint
            val color = p.color
            p.style = Paint.Style.STROKE
            p.strokeWidth = Math.max(3f, p.textSize / 7)
            p.color = 0xFF000000.toInt()
            layout.draw(c)
            p.style = Paint.Style.FILL
            p.color = color
        }
        layout.draw(c)
        c.restore()
    }

    private companion object {
        const val WIDTH = 1400f
    }
}
