package com.glasslauncher.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Home-button service left "crashed" by Android after Glassio's process was stopped (an update, a restart): every
 * remote press then waited 500 ms for it and came through as several (a tap jumped 4 cards). Switched off and on again.
 */
class HomeServiceSettingTest {
    private val pkg = "com.glassioyahsun.tv"
    private val cls = "com.glasslauncher.tv.HomeKeyService"
    private val me = "$pkg/$cls"

    @Test fun `listed by its full name`() {
        assertTrue(HomeServiceSetting.isListed(me, pkg, cls))
        assertTrue(HomeServiceSetting.isListed("other.app/.Svc:$me", pkg, cls))
        assertFalse(HomeServiceSetting.isListed("other.app/.Svc", pkg, cls))
        assertFalse(HomeServiceSetting.isListed("", pkg, cls))
    }

    @Test fun `taken out, the other services kept`() {
        assertEquals("other.app/.Svc", HomeServiceSetting.without("other.app/.Svc:$me", pkg, cls))
        assertEquals("", HomeServiceSetting.without(me, pkg, cls))
    }

    @Test fun `put back after the others`() {
        assertEquals("other.app/.Svc:$me", HomeServiceSetting.with("other.app/.Svc", pkg, cls))
        assertEquals(me, HomeServiceSetting.with("", pkg, cls))
        assertEquals(me, HomeServiceSetting.with(me, pkg, cls))
    }

    private fun repair(listed: Boolean = true, connected: Boolean = false, suspect: Boolean = false, ms: Long = 5_000, rebinds: Int = 0) =
        HomeServiceSetting.repair(listed, connected, suspect, ms, rebinds)

    @Test fun `switched off and on when on but not connected after a moment`() {
        assertEquals(HomeServiceSetting.Repair.REBIND, repair())
        assertEquals(HomeServiceSetting.Repair.REBIND, repair(rebinds = 2))
    }

    @Test fun `not while it may still be connecting, nor when connected, nor for ever`() {
        assertEquals(HomeServiceSetting.Repair.NONE, repair(ms = 1_000))
        assertEquals(HomeServiceSetting.Repair.NONE, repair(connected = true))
        assertEquals(HomeServiceSetting.Repair.NONE, repair(rebinds = HomeServiceSetting.MAX_REBINDS))
    }

    /** Glassio stopped just after an update: Android kept two connections, and Home went to Google TV though it looked connected. */
    @Test fun `switched off and on once after a stop or an update`() {
        assertEquals(HomeServiceSetting.Repair.REBIND, repair(connected = true, suspect = true, ms = 8_000))
        assertEquals(HomeServiceSetting.Repair.NONE, repair(connected = true, suspect = true, ms = 4_000))
        assertEquals(HomeServiceSetting.Repair.NONE, repair(connected = true, suspect = true, ms = 8_000, rebinds = 1))
        assertEquals(HomeServiceSetting.Repair.NONE, repair(connected = true, ms = 60_000))
    }

    /** After an update Android took it off the list 3 s after Glassio had put it back, and Home went to Google TV. */
    @Test fun `put back whenever the TV takes it off the list`() {
        assertEquals(HomeServiceSetting.Repair.PUT_BACK, repair(listed = false, ms = 0))
        assertEquals(HomeServiceSetting.Repair.PUT_BACK, repair(listed = false, connected = true, rebinds = 3))
    }

    @Test fun `the looks leave it time to connect in between`() {
        val gaps = HomeServiceSetting.LOOKS.toList().zipWithNext { a, b -> b - a }
        assertTrue(gaps.all { it >= HomeServiceSetting.GRACE_MS })
    }
}
