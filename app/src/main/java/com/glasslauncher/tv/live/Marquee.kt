package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.max

/**
 * A line too long for its room scrolls across it, as a ticker (Apple TV's focused titles): still for a moment, then
 * gliding left and coming round again, instead of ending in "…". One per place on screen (it remembers when its text
 * came in). `moving` says a frame is wanted (the view resets it before drawing and asks for the next frame after).
 */
internal class Marquee {
    private var text = ""
    private var since = 0L

    /** Draws `s` at x on `baseline` within `room` (left aligned); returns how wide it drew (at most `room`). */
    fun draw(c: Canvas, s0: String?, x: Float, baseline: Float, room: Float, p: Paint, k: Float): Float {
        val s = s0 ?: ""
        val tw = p.measureText(s)
        if (tw <= room) {
            text = s
            c.drawText(s, x, baseline, p)
            return tw
        }
        if (still()) {
            c.drawText(cut(s, p, room), x, baseline, p)
            return room
        }
        val up = SystemClock.uptimeMillis()
        if (s != text) {
            text = s
            since = up
        }
        val cycle = tw + GAP * k
        var run = max(0L, up - since - HOLD) / 1000f * SPEED * k
        if (run >= cycle) {     // round once: still again for a moment, from the start
            since = up
            run = 0f
        }
        val off = run
        c.save()
        c.clipRect(x, baseline - p.textSize * 1.3f, x + room, baseline + p.textSize * 0.5f)
        c.drawText(s, x - off, baseline, p)
        if (off > 0) c.drawText(s, x - off + cycle, baseline, p)
        c.restore()
        moving = true
        return room
    }

    companion object {
        /** There with Settings › Look & motion › Scroll long text off (LiveHome.setScrollText writes it; read as Live TV starts). */
        const val OFF_FILE = "ui_text_still"
        @JvmField var off: Boolean = false

        /** The lines on screen now, each scrolling from when it came: by its words and its letters. */
        private class Line(@JvmField val marquee: Marquee) { @JvmField var drawn = 0L }
        private val LINES: MutableMap<String, Line> = object : LinkedHashMap<String, Line>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Line>?): Boolean = size > 48
        }
        private val fit = TextPaint()

        private fun still(): Boolean = off || Spring.still

        private fun cut(s: String, p: Paint, room: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, max(1f, room), TextUtils.TruncateAt.END).toString()
        }

        /**
         * `s0` on one line, by `p`'s alignment from x: too long for `room` it scrolls when `on` (its row is the one
         * selected, or it's in none), else ends in "…". Returns how wide it drew. `host`: a page of its own, which is
         * asked for the next frame (LiveView asks by `moving`).
         */
        fun line(c: Canvas, s0: String?, x: Float, baseline: Float, room: Float, p: Paint, k: Float, on: Boolean = true, host: View? = null): Float {
            val s = s0 ?: ""
            val tw = p.measureText(s)
            if (tw <= room || !on || still() || room < 1) {
                val shown = if (tw <= room) s else cut(s, p, room)
                c.drawText(shown, x, baseline, p)
                return if (tw <= room) tw else p.measureText(shown)
            }
            val align = p.textAlign
            val left = if (align == Paint.Align.CENTER) x - room / 2 else if (align == Paint.Align.RIGHT) x - room else x
            val now = SystemClock.uptimeMillis()
            // (A row's size changes a little as it's selected: not a new line.)
            val one = LINES.getOrPut(s + "|" + Math.round(p.textSize)) { Line(Marquee()) }
            if (now - one.drawn > 400) one.marquee.text = ""      // it was away: from its start again
            one.drawn = now
            p.textAlign = Paint.Align.LEFT
            one.marquee.draw(c, s, left, baseline, room, p, k)
            p.textAlign = align
            host?.postInvalidateOnAnimation()
            return room
        }

        private const val HOLD = 1500L
        private const val SPEED = 70f     // px per second, at 1920 wide
        private const val GAP = 90f       // px between the two copies, at 1920 wide
        @JvmField var moving: Boolean = false
    }
}
