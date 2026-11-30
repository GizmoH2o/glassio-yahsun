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

    @Test fun `switched off and on when on but not connected after a moment`() {
        assertTrue(HomeServiceSetting.needsRebind(listed = true, connected = false, msSinceStart = 5_000, tried = false))
    }

    @Test fun `not while it may still be connecting, nor when connected, nor twice`() {
        assertFalse(HomeServiceSetting.needsRebind(listed = true, connected = false, msSinceStart = 1_000, tried = false))
        assertFalse(HomeServiceSetting.needsRebind(listed = true, connected = true, msSinceStart = 5_000, tried = false))
        assertFalse(HomeServiceSetting.needsRebind(listed = true, connected = false, msSinceStart = 5_000, tried = true))
        assertFalse(HomeServiceSetting.needsRebind(listed = false, connected = false, msSinceStart = 5_000, tried = false))
    }
}
