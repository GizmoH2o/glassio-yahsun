package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/** The cards the connection check, the Guide page and the designs are made of, in the design's corners and focus. */
internal class LiveSettingsCards {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var k = 1f

    init {
        edge.style = Paint.Style.STROKE
    }

    fun size(scale: Float) {
        k = scale
    }

    /** A card at `box`: the focus' color when `on`, a little bigger; else the design's card and edge. */
    fun card(c: Canvas, box: RectF, on: Boolean, radius: Float) {
        val rr = LiveTheme.rowRound(k, radius)
        if (on) {
            box.inset(-5 * k, -5 * k)
            fill.color = LiveTheme.tile
            SoftShadow.draw(c, box, rr, 24 * k, 10 * k, 0x80000000.toInt())
            c.drawRoundRect(box, rr, rr, fill)
            box.inset(5 * k, 5 * k)
            return
        }
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
        c.drawRoundRect(box, rr, rr, fill)
        fill.color = LiveTheme.pg(0x14FFFFFF)
        c.drawRoundRect(box, rr, rr, fill)
        if (LiveTheme.sheetRim() != 0) {
            edge.strokeWidth = 1.5f * k
            edge.color = LiveTheme.sheetRim()
            c.drawRoundRect(box, rr, rr, edge)
        }
    }

    companion object {
        const val GOOD = 0xFF46D369.toInt()
        const val WARN = 0xFFFFB340.toInt()

        /** A group's panel behind its rows, as Glassio's Settings have (High contrast: solid). */
        @JvmStatic
        fun glass(c: Canvas, box: RectF, k: Float, fill: Paint) {
            fill.shader = null
            fill.color = if (LiveTheme.highContrast) LiveTheme.panel else LiveTheme.pg(0x17FFFFFF)
            c.drawRoundRect(box, 28 * k, 28 * k, fill)
        }
    }
}
