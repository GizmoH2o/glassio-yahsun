package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Small text is lifted toward a readable size; larger text is drawn as written. */
class LegibleTest {
    @Test fun `text from the threshold up is as written`() {
        assertEquals(13f, legibleSp(13f, 1f), 0f)
        assertEquals(26f, legibleSp(26f, 1f), 0f)
    }

    @Test fun `small text is lifted halfway toward it`() {
        assertEquals(10.25f, legibleSp(7.5f, 1f), 1e-4f)      // 15 px -> 20.5 px at 1080p
        assertEquals(9.25f, legibleSp(5.5f, 1f), 1e-4f)
        assertEquals(11.75f, legibleSp(10.5f, 1f), 1e-4f)
    }

    @Test fun `the order of sizes is kept`() {
        var last = 0f
        for (x in listOf(4f, 5.5f, 6.5f, 7.5f, 9f, 10.5f, 12f, 13f, 14f)) {
            val y = legibleSp(x, 1f)
            assertTrue("$x -> $y", y > last); last = y
        }
    }

    @Test fun `it follows the screen's unit`() {
        // A screen twice as wide in dp: sizes are written twice as large, and lifted the same.
        assertEquals(legibleSp(7.5f, 1f) * 2f, legibleSp(15f, 2f), 1e-4f)
    }
}
