package com.glasslauncher.tv.ui

import com.glasslauncher.tv.live.Ui
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text comes in Apple TV's sizes, none too small to read from the sofa, the same in Glassio and Live TV. */
class LegibleTest {
    @Test fun `every size is one of the steps`() {
        var x = BADGE_UNDER
        while (x <= 38f) { assertTrue("$x", TEXT_STEPS.any { it == legibleSp(x, 1f) }); x += 0.5f }
    }

    @Test fun `small text is lifted, none under 23 px at 1080p`() {
        assertEquals(11.5f, legibleSp(6.5f, 1f), 0f)
        assertEquals(11.5f, legibleSp(10f, 1f), 0f)
        assertEquals(12.5f, legibleSp(12f, 1f), 0f)
        assertEquals(24f, legibleSp(23f, 1f), 0f)
    }

    @Test fun `a larger size is never drawn smaller`() {
        var last = 0f
        for (i in 12..100) { val y = legibleSp(i / 2f, 1f); assertTrue("$i", y >= last); last = y }
    }

    @Test fun `a badge and a big clock are their own sizes`() {
        assertEquals(9.25f, legibleSp(5.5f, 1f), 1e-4f)
        assertEquals(60f, legibleSp(60f, 1f), 0f)
    }

    @Test fun `it follows the screen's unit`() = assertEquals(legibleSp(7.5f, 1f) * 2f, legibleSp(15f, 2f), 1e-4f)

    @Test fun `Live TV has the same sizes`() {
        assertEquals(TEXT_STEPS.map { it * 2f }, Ui.STEPS.toList())
        assertEquals(23f, Ui.stepOf(18f, 1f), 0f)
        assertEquals(50f, Ui.stepOf(26f * 2f, 2f), 0f)
        assertEquals(92f, Ui.stepOf(92f, 1f), 0f)
    }
}
