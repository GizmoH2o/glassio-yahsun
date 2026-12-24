package com.glasslauncher.tv.live

import kotlin.math.abs
import kotlin.math.max

/** Damped spring, like macOS animations: response (s) and damping (1 = no bounce). */
internal class Spring(private val response: Float, private val damping: Float, initial: Float) {
    @JvmField var value: Float = initial
    @JvmField var velocity: Float = 0f
    @JvmField var target: Float = initial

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
