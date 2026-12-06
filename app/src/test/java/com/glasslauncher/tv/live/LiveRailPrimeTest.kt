package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Live TV's Channels row with Prime Video's motion: the row slides on Prime Video's curve, the card past the place dims. */
class LiveRailPrimeTest {
    @Test fun `the slide starts and ends where it should`() {
        assertEquals(0f, LiveRail.primeEase(0f), 0.001f)
        assertEquals(1f, LiveRail.primeEase(1f), 0.001f)
    }

    @Test fun `it eases out, most of the way early`() {
        assertTrue(LiveRail.primeEase(0.5f) > 0.75f)
        assertTrue(LiveRail.primeEase(0.25f) > LiveRail.primeEase(0.1f))
    }

    @Test fun `a card past the place dims to 40 percent`() {
        assertEquals(1f, LiveRail.peek(0f), 0.001f)
        assertEquals(0.4f, LiveRail.peek(1f), 0.001f)
        assertEquals(0.7f, LiveRail.peek(0.5f), 0.001f)
    }
}
