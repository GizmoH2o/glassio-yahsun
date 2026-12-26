package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** One blurred picture has to do for every size a highlight passes through on its way. */
class SoftShadowTest {
    @Test
    fun wideShapesShareOnePicture() {
        assertEquals(1, (128..1920).map { SoftShadow.length(it.toFloat(), 60) }.toSet().size)
    }

    @Test
    fun aGlideBetweenSmallSizesMakesAFew() {
        val lengths = (0..1000).map { SoftShadow.length(56 + it * 0.1f, 60) }.toSet()
        assertTrue("$lengths", lengths.size <= 11)
    }

    @Test
    fun theMiddleIsNeverNothing() {
        for (corner in 0..80) for (reach in 4..90) {
            val end = corner + reach
            val x = SoftShadow.cuts(SoftShadow.length(1000f, end), reach + reach % 2, end)
            assertEquals(4, x.size)
            assertTrue("$corner $reach: ${x.toList()}", x[1] > 0 && x[2] - x[1] >= 2 && x[3] > x[2])
        }
    }

    @Test
    fun aSmallShapeIsNearlyItsPicturesSize() {
        for (side in 8..127) {
            val n = SoftShadow.length(side.toFloat(), 60)
            assertTrue("$side: $n", abs(n - side) <= 4 && n < 128)      // under 2 ends: never cut in three
        }
    }
}
