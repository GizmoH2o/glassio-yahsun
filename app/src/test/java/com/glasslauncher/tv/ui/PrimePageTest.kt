package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prime Video's page changes, as measured from its screen recordings (PrimeMotion.kt has the numbers). */
class PrimePageTest {
    @Test fun `a title's page starts 48 below its place`() {
        assertEquals(48f, PrimePage.riseAt(0f), 0.01f)
    }

    @Test fun `it rises past its place, 10 above, at 167 ms`() {
        assertEquals(-10f, PrimePage.riseAt(167f), 0.01f)
        assertTrue(PrimePage.riseAt(100f) in -10f..48f)
    }

    @Test fun `it settles back into place by 350 ms`() {
        assertTrue(PrimePage.riseAt(250f) in -10f..0f)
        assertEquals(0f, PrimePage.riseAt(350f), 0.01f)
        assertEquals(0f, PrimePage.riseAt(900f), 0.01f)
    }

    @Test fun `it shows fully 160 ms in`() {
        assertEquals(0f, PrimePage.riseAlpha(0f), 0.001f)
        assertEquals(0.5f, PrimePage.riseAlpha(80f), 0.001f)
        assertEquals(1f, PrimePage.riseAlpha(160f), 0.001f)
        assertEquals(1f, PrimePage.riseAlpha(400f), 0.001f)
    }

    @Test fun `the title glides from Home's place to the page's and back`() {
        assertEquals(0f, PrimePage.glide(back = false, ms = 0f), 0.001f)
        assertEquals(1f, PrimePage.glide(back = false, ms = PrimePage.TITLE_MS.toFloat()), 0.001f)
        // Back: it stays at the page's place while the page fades, then glides home.
        assertEquals(1f, PrimePage.glide(back = true, ms = 100f), 0.001f)
        assertEquals(0f, PrimePage.glide(back = true, ms = (PrimePage.OUT_MS + PrimePage.BACK_TITLE_MS).toFloat()), 0.02f)
    }

    @Test fun `a card in a row dims by how much of it is past the place`() {
        assertEquals(1f, peekAlpha(0f), 0.001f)
        assertEquals(PRIME_PEEK, peekAlpha(1f), 0.001f)
        assertEquals(0.7f, peekAlpha(0.5f), 0.001f)
        assertEquals(1f, peekAlpha(-3f), 0.001f)
    }
}
