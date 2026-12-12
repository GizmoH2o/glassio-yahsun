package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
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
        private const val HOLD = 1500L
        private const val SPEED = 70f     // px per second, at 1920 wide
        private const val GAP = 90f       // px between the two copies, at 1920 wide
        @JvmField var moving: Boolean = false
    }
}
