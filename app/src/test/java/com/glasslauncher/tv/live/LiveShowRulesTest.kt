package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveShowRulesTest {
    @Test fun episodes() {
        assertEquals("S1 E6 · Halden", LiveShowRules.episode(1, 6, "Halden"))
        assertEquals("E6", LiveShowRules.episode(-1, 6, ""))
        assertEquals("Halden", LiveShowRules.episode(-1, -1, "Halden"))
        assertEquals("S0 E2", LiveShowRules.episode(0, 2, ""))
    }

    @Test fun minutesToIt() {
        assertEquals(42, LiveShowRules.minutesTo(42 * 60_000L, 0))
        assertEquals(1, LiveShowRules.minutesTo(500, 0))
        assertEquals(-1, LiveShowRules.minutesTo(0, 0))
        assertEquals(-1, LiveShowRules.minutesTo(13 * 3600_000L, 0))
    }

    @Test fun rowsGoUpToARowsTop() {
        val tops = floatArrayOf(0f, 400f, 850f)
        val sizes = floatArrayOf(354f, 398f, 354f)
        assertEquals(0f, LiveShowRules.scroll(tops, sizes, 0, 830f))
        assertEquals(0f, LiveShowRules.scroll(tops, sizes, 1, 830f))
        assertEquals(400f, LiveShowRules.scroll(tops, sizes, 2, 830f))
        assertEquals(850f, LiveShowRules.scroll(tops, sizes, 2, 300f))      // taller than the room: its own top
        assertEquals(400f, LiveShowRules.scroll(floatArrayOf(0f, 0f, 400f), floatArrayOf(0f, 354f, 600f), 2, 700f))
    }

    @Test fun roundButtons() {
        assertTrue(LiveShowRules.round("info"))
        assertFalse(LiveShowRules.round("record"))
    }
}
