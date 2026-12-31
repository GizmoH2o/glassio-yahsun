package com.glasslauncher.tv.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The live player's line: how far a press goes, and where its dot and LIVE stand. */
class PlayerLineTest {
    @Test fun `held, the steps grow`() {
        assertEquals(90_000L, PlayerLine.next(100_000, -10_000, 0, 0, 200_000))
        assertEquals(90_000L, PlayerLine.next(100_000, -10_000, 4, 0, 200_000))
        assertEquals(70_000L, PlayerLine.next(100_000, -10_000, 5, 0, 200_000))
        assertEquals(40_000L, PlayerLine.next(100_000, -10_000, 12, 0, 200_000))
    }

    @Test fun `played late, it's the show that was on then`() {
        val one = Xtream.Program().also { it.title = "One"; it.start = 1000; it.end = 2000 }
        val two = Xtream.Program().also { it.title = "Two"; it.start = 2000; it.end = 3000 }
        assertEquals(one, PlayerLine.showAt(listOf(one, two), 1999))
        assertEquals(two, PlayerLine.showAt(listOf(one, two), 2000))
        assertEquals(null, PlayerLine.showAt(listOf(one, two), 3000))
        assertEquals(null, PlayerLine.showAt(null, 1500))
    }

    @Test fun `it stops at its ends`() {
        assertEquals(50_000L, PlayerLine.next(60_000, -30_000, 0, 50_000, 200_000))
        assertEquals(200_000L, PlayerLine.next(190_000, 30_000, 0, 50_000, 200_000))
    }

    @Test fun `live, only LIVE, all of it on the line`() {
        assertArrayEquals(floatArrayOf(500f, 500f), PlayerLine.places(500f, 500f, 100f, 1000f, 43f, 0f, 6f), 0f)
        assertEquals(143f, PlayerLine.places(100f, 100f, 100f, 1000f, 43f, 0f, 6f)[1], 0f)
        assertEquals(957f, PlayerLine.places(1000f, 1000f, 100f, 1000f, 43f, 0f, 6f)[1], 0f)
    }

    @Test fun `the dot never touches LIVE`() {
        for (at in 100..1000 step 25) for (live in at..1000 step 25) {
            val p = PlayerLine.places(at.toFloat(), live.toFloat(), 100f, 1000f, 43f, 22f, 6f)
            assertTrue("$at $live", p[1] - p[0] >= 43 + 22 + 6 - 0.01f)
            assertTrue("$at $live", p[0] >= 100f)
        }
    }
}
