package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Live TV opens with. */
class LiveOpeningTest {
    @Test
    fun theShowOnNow() {
        val times = longArrayOf(100, 200, 200, 300, 350, 400)
        assertEquals(0, LiveOpening.showAt(times, 100))
        assertEquals(1, LiveOpening.showAt(times, 200))      // the next one from its very start
        assertEquals(-1, LiveOpening.showAt(times, 320))     // a gap in the guide
        assertEquals(-1, LiveOpening.showAt(times, 400))     // all over: kept too long ago
        assertEquals(-1, LiveOpening.showAt(LongArray(0), 100))
    }

    @Test
    fun fillsOneWay() {
        val steps = listOf(LiveOpening.filled(false, false, false, 0, 0, 5000), LiveOpening.filled(true, false, false, 0, 0, 5000), LiveOpening.filled(true, true, false, 0, 0, 5000),
            LiveOpening.filled(true, true, false, 3000, 0, 5000), LiveOpening.filled(true, true, false, 3200, 2500, 5000), LiveOpening.filled(true, true, false, 3300, 9000, 5000), LiveOpening.filled(true, true, true, 3400, 0, 5000))
        for (i in 1 until steps.size) assertTrue("$i", steps[i] > steps[i - 1])
        assertTrue(steps.last() < 1f)      // whole only with the picture
    }

    @Test
    fun nothingNeededIsNotADivisionByZero() {
        assertEquals(0.4f, LiveOpening.filled(true, true, false, -5, -5, 0), 0.001f)
    }

    @Test
    fun aShowComesInOnceTheKeysStop() {
        assertEquals(50_000, LiveOpening.settles(true, 50_000, 0))           // picked from the list or by number: at once
        assertEquals(50_700, LiveOpening.settles(true, 50_010, 50_000))      // channel up: another may follow
        assertEquals(50_700, LiveOpening.settles(false, 50_000, 0))          // the same one asked for again: not for a blink
    }

    @Test
    fun `a logo is taken without its empty edges`() {
        val on = 0xFF shl 24
        val px = intArrayOf(0, 0, 0, 0,  0, 0, on, 0,  0, on, 0, 0)
        org.junit.Assert.assertArrayEquals(intArrayOf(1, 1, 2, 2), OpeningLook.edges(px, 4))
        org.junit.Assert.assertNull(OpeningLook.edges(IntArray(8), 4))
    }
}
