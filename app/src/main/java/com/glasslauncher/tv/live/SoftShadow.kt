package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.min

/**
 * The soft shadow under a card or the highlight, as Paint.setShadowLayer draws it, but blurred once and stretched to
 * the shape. Android blurs that one again for each size and place, and keeps them all on the graphics chip: a highlight
 * gliding left one for every frame, 60 MB after a minute in the guide.
 */
internal object SoftShadow {
    /** Pictures are half size: a blur has no detail to lose. */
    private const val HALF = 0.5f
    /** A shape too small to stretch by its middle has a picture of its own, for every so many px. */
    private const val STEP = 8
    /** What there is between a picture's two ends, to stretch. */
    private const val MIDDLE = 8
    private const val KEPT = 24

    private class Pic(val alpha: Bitmap, val pad: Int, val w: Int, val h: Int)

    private val pics = object : LinkedHashMap<Long, Pic>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Pic>): Boolean = size > KEPT
    }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val from = Rect()
    private val to = RectF()

    /** Android's own reach for a blur of that radius. */
    private fun sigma(blur: Float): Float = 0.57735f * blur + 0.5f

    /**
     * How long a shape's picture is along one side: as long as the side, in steps, until its two ends are apart
     * (corner and blur each); from there one length does for all, its middle stretched. Pure.
     */
    @JvmStatic
    fun length(side: Float, end: Int): Int {
        val whole = 2 * end + MIDDLE
        return if (side >= whole) whole else min(whole - 1, maxOf(STEP, Math.round(side / STEP) * STEP))
    }

    /** Under `r` with corners of `round`, `dy` lower. `color`: the shadow's, its alpha too. The UI thread's. */
    @JvmStatic
    @Synchronized
    fun draw(c: Canvas, r: RectF, round: Float, blur: Float, dy: Float, color: Int) {
        if (r.isEmpty || blur <= 0f || color ushr 24 == 0) return
        val corner = Math.round(min(round, min(r.width(), r.height()) / 2))
        val reach = ceil(3 * sigma(blur)).toInt()
        val w = length(r.width(), corner + reach)
        val h = length(r.height(), corner + reach)
        val key = ((Math.round(blur).toLong() and 0xFFFF) shl 48) or ((corner.toLong() and 0xFFFF) shl 32) or ((w.toLong() and 0xFFFF) shl 16) or (h.toLong() and 0xFFFF)
        val p = pics.getOrPut(key) { blurred(w, h, corner.toFloat(), blur, reach) }
        paint.color = color
        // Three by three: the ends as they are, the middle stretched. A small shape's ends meet: all of it at once.
        val x = cuts(p.w, p.pad, corner + reach)
        val y = cuts(p.h, p.pad, corner + reach)
        for (i in 0 until x.size - 1) for (j in 0 until y.size - 1) {
            from.set(x[i], y[j], x[i + 1], y[j + 1])
            to.set(place(i, x, p.pad, r.left, r.right), place(j, y, p.pad, r.top, r.bottom) + dy,
                place(i + 1, x, p.pad, r.left, r.right), place(j + 1, y, p.pad, r.top, r.bottom) + dy)
            c.drawBitmap(p.alpha, from, to, paint)
        }
    }

    /** Where a side of the picture is cut, in its own px. Pure. */
    @JvmStatic
    fun cuts(side: Int, pad: Int, end: Int): IntArray {
        val all = Math.round((side + 2 * pad) * HALF)
        if (side < 2 * end + MIDDLE) return intArrayOf(0, all)
        val first = Math.round((pad + end) * HALF)
        return intArrayOf(0, first, all - first, all)
    }

    /** Where cut `i` goes on the screen. */
    private fun place(i: Int, cuts: IntArray, pad: Int, start: Float, end: Float): Float =
        if (i < cuts.size / 2) start - pad + cuts[i] / HALF
        else end + pad - (cuts[cuts.size - 1] - cuts[i]) / HALF

    private fun blurred(w: Int, h: Int, corner: Float, blur: Float, reach: Int): Pic {
        val pad = reach + reach % 2
        val b = Bitmap.createBitmap(Math.round((w + 2 * pad) * HALF), Math.round((h + 2 * pad) * HALF), Bitmap.Config.ALPHA_8)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.maskFilter = BlurMaskFilter(maxOf(0.5f, (sigma(blur) * HALF - 0.5f) / 0.57735f), BlurMaskFilter.Blur.NORMAL)
        val at = pad * HALF
        Canvas(b).drawRoundRect(at, at, at + w * HALF, at + h * HALF, corner * HALF, corner * HALF, p)
        return Pic(b, pad, w, h)
    }
}
