package com.glasslauncher.tv.ui

import com.glasslauncher.tv.live.LiveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home and Live TV draw with numbers of their own (a unit is 2 px on Home): the same ones, or they drift apart. */
class SameLookTest {
    @Test fun `corners and edges are the same in both`() {
        assertEquals(LiveTheme.SHEET_PX, Ds.R_SHEET * 2, 0f)
        assertEquals(LiveTheme.SHEET_PX, Ds.R_PANEL * 2, 0f)
        assertEquals(LiveTheme.ROW_PX, Ds.R_ROW * 2, 0f)
        assertEquals(LiveTheme.EDGE_PX, EDGE * 2, 0f)
    }

    @Test fun `the Apple TV look is offered once, and not to who has it`() {
        assertTrue(Presets.offerApple(false, "prime", "apple"))
        assertTrue(Presets.offerApple(false, "apple", "classic"))
        assertFalse(Presets.offerApple(false, "apple", "apple"))
        assertFalse(Presets.offerApple(true, "prime", "apple"))
    }
}
