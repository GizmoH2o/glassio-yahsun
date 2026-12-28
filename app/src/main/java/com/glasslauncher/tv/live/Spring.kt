package com.glasslauncher.tv.live

import kotlin.math.abs
import kotlin.math.max

/** Damped spring, like macOS animations: response (s) and damping (1 = no bounce). */
internal class Spring(private val response: Float, private val damping: Float, initial: Float) {
    @JvmField var value: Float = initial
    @JvmField var velocity: Float = 0f
    /** Where it's going. Set while drawing, the frame has already been stepped: `aimed` says another is needed. */
    var target: Float = initial
        set(v) {
            if (v != field) aimed = true
            field = v
        }

    fun snap(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    /** Advances `dt` seconds; returns true while still moving. */
    fun step(dt: Float): Boolean {
        if (still || settled()) {
            value = target
            velocity = 0f
            return false
        }
        val omega = (2 * Math.PI / response).toFloat()
        val stiffness = omega * omega
        val friction = 2 * damping * omega
        val steps = max(1, Math.ceil((dt / 0.004f).toDouble()).toInt())
        val h = dt / steps
        for (i in 0 until steps) {
            val accel = -stiffness * (value - target) - friction * velocity
            velocity += accel * h
            value += velocity * h
        }
        return true
    }

    fun settled(): Boolean = abs(value - target) < 0.0008f && abs(velocity) < 0.004f

    companion object {
        /**
         * One was sent somewhere else since this was last cleared. A view clears it before it draws and draws again if
         * it's set after: otherwise what was aimed in the drawing (a list's focus, words coming in) stops on its first
         * frame, the focus a press behind. Main thread only.
         */
        @JvmField var aimed: Boolean = false

        /** Settings › Look & motion › Reduce motion: everything arrives at once. */
        @JvmField @Volatile var still: Boolean = false

        /** What's selected, gliding to the next: Glassio's own (ui/Design's liftOf, a spring of 0.8 and 700). */
        fun select(initial: Float = 0f): Spring = Spring(0.24f, 0.8f, initial)

        /** A list or a row going along under it. */
        fun scroll(initial: Float = 0f): Spring = Spring(0.3f, 1f, initial)

        /** A page, a panel or a card coming in. */
        fun enter(initial: Float = 0f): Spring = Spring(0.32f, 1f, initial)
    }
}
