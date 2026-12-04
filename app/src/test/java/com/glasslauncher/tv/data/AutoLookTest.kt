package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Light and dark by themselves: the sun's times where the TV is, and which look is on now. */
class AutoLookTest {
    private fun near(want: Int, got: Int, by: Int = 6) = assertTrue("want $want got $got", kotlin.math.abs(want - got) <= by)

    @Test fun londonMidsummerInUtc() {
        val (rise, set) = AutoLook.sunTimesUtc(51.5074, -0.1278, 2026, 6, 21)!!
        near(3 * 60 + 43, rise)       // 04:43 BST
        near(20 * 60 + 21, set)       // 21:21 BST
    }

    @Test fun montegoBayInDecemberInUtc() {
        val (rise, set) = AutoLook.sunTimesUtc(18.4762, -77.8939, 2026, 12, 3)!!
        near(11 * 60 + 23, rise, 8)   // about 06:23 local (UTC-5)
        near(22 * 60 + 30, set, 8)    // about 17:30 local
    }

    @Test fun noSunriseInThePolarNight() = assertNull(AutoLook.sunTimesUtc(78.22, 15.65, 2026, 12, 21))

    @Test fun dayBetweenSunriseAndSunset() {
        assertTrue(AutoLook.isDay(now = 12 * 60, lightFrom = 7 * 60, darkFrom = 19 * 60))
        assertFalse(AutoLook.isDay(now = 20 * 60, lightFrom = 7 * 60, darkFrom = 19 * 60))
        assertFalse(AutoLook.isDay(now = 6 * 60, lightFrom = 7 * 60, darkFrom = 19 * 60))
    }

    @Test fun hoursThatCrossMidnight() {
        assertTrue(AutoLook.isDay(now = 23 * 60, lightFrom = 22 * 60, darkFrom = 2 * 60))
        assertFalse(AutoLook.isDay(now = 12 * 60, lightFrom = 22 * 60, darkFrom = 2 * 60))
    }

    @Test fun theLookForTheTime() {
        assertEquals("bow", AutoLook.wanted(day = true, dark = "water_still"))
        assertEquals("water_still", AutoLook.wanted(day = false, dark = "water_still"))
    }
}
