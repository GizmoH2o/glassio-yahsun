package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.min
import kotlin.math.roundToInt

/** A team's crest in the player's Moments and match details; its letters on a shield in its colour while there's none. */
internal object LiveCrest {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val shield = Path()

    /** Centred at cx, cy, `size` across, on `ground`; `redraw` runs when its picture comes. */
    fun draw(c: Canvas, context: Context, url: String, letters: String, color: Int, cx: Float, cy: Float, size: Float, ground: Int, redraw: Runnable) {
        // (The picture has a margin of its own, for the glow round it.)
        val whole = size / 0.84f
        val b = LiveMatchArt.crestOn(context, url, ground or 0xFF000000.toInt(), whole.roundToInt(), redraw)
        fill.color = 0xFFFFFFFF.toInt()
        if (b != null) {
            box.set(cx - whole / 2, cy - whole / 2, cx + whole / 2, cy + whole / 2)
            c.drawBitmap(b, null, box, fill)
            return
        }
        val w = size * 0.84f
        val left = cx - w / 2
        val top = cy - size / 2
        shield.rewind()
        shield.moveTo(left, top)
        shield.lineTo(left + w, top)
        shield.lineTo(left + w, top + size * 0.5f)
        shield.cubicTo(left + w, top + size * 0.78f, cx + w * 0.24f, top + size * 0.92f, cx, top + size)
        shield.cubicTo(cx - w * 0.24f, top + size * 0.92f, left, top + size * 0.78f, left, top + size * 0.5f)
        shield.close()
        fill.color = (if (color == 0) 0xFF3A4A54.toInt() else color) or 0xFF000000.toInt()
        c.drawPath(shield, fill)
        if (size < 30) return
        fill.color = ink(color)
        fill.typeface = Ui.semibold
        fill.textAlign = Paint.Align.CENTER
        fill.textSize = size * 0.34f
        val wide = fill.measureText(letters)
        if (wide > 0) fill.textSize *= min(1f, w * 0.78f / wide)
        c.drawText(letters, cx, top + size * 0.45f + Ui.halfCap(fill), fill)
        fill.textAlign = Paint.Align.LEFT
    }

    /** Black or white, whichever reads on `color`. Pure. */
    fun ink(color: Int): Int {
        val l = 0.299f * ((color shr 16) and 255) + 0.587f * ((color shr 8) and 255) + 0.114f * (color and 255)
        return if (color != 0 && l > 140) 0xFF111114.toInt() else 0xFFFFFFFF.toInt()
    }
}
