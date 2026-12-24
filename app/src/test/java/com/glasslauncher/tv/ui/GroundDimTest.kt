package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** The grey text of a page reads over whatever picture is behind it. */
class GroundDimTest {
    private fun light(v: Double): Double = (v / 255).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

    @Test fun `grey text has 4,5 to 1 over any brightness`() {
        val grey = light(179.0)
        for (bright in 0..255 step 5) {
            val ground = light(bright * (1.0 - GroundDim.over(bright, 0.45f)))
            assertTrue("$bright", (grey + 0.05) / (ground + 0.05) >= 4.5)
        }
    }

    @Test fun `a dark picture keeps the theme's own amount`() = assertEquals(0.45f, GroundDim.over(90, 0.45f), 0.001f)

    @Test fun `a few bright spots don't darken a dark picture`() {
        val dark = IntArray(100) { if (it < 5) 0xFFFFFFFF.toInt() else 0xFF202020.toInt() }
        assertEquals(0x20, GroundDim.bright(dark))
        assertEquals(0xFF, GroundDim.bright(IntArray(100) { 0xFFFFFFFF.toInt() }))
    }
}
