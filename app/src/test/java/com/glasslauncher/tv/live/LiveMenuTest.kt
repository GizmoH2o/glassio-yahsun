package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

/** The side menus: where the focus goes, and stays; what they scroll by; what they say. */
class LiveMenuTest {
    @Test fun `the arrows go over what takes no keys, and stop at either end`() {
        val takes = listOf(false, true, false, false, true)
        assertEquals(1, LiveMenu.step(takes, -1, 1))
        assertEquals(4, LiveMenu.step(takes, 1, 1))
        assertEquals(1, LiveMenu.step(takes, 4, -1))
        assertEquals(1, LiveMenu.step(takes, 1, -1))
        assertEquals(4, LiveMenu.step(takes, 4, 1))
        assertEquals(-1, LiveMenu.step(listOf(false), -1, 1))
    }

    @Test fun `a line gone leaves the focus on the nearest that takes keys`() {
        val takes = listOf(true, false, true, false)
        assertEquals(2, LiveMenu.nearest(takes, 3))
        assertEquals(0, LiveMenu.nearest(takes, 1))
        assertEquals(0, LiveMenu.nearest(takes, -1))
        assertEquals(2, LiveMenu.nearest(takes, 9))
        assertEquals(-1, LiveMenu.nearest(listOf(false, false), 1))
        assertEquals(-1, LiveMenu.nearest(emptyList(), 0))
    }

    @Test fun `the focus stays on its words when the choices around it change`() {
        val off = listOf("sleep|Off", "sleep|15 min", "sleep|30 min")
        val set = listOf("sleep|Off", "sleep|10:30", "sleep|15 min", "sleep|30 min")
        assertEquals(3, LiveMenu.stay(off, set, 2))
        assertEquals(2, LiveMenu.stay(set, off, 3))
        assertEquals(1, LiveMenu.stay(set, off, 1))      // its own time gone: the place it had
        assertEquals(-1, LiveMenu.stay(off, set, -1))
        assertEquals(2, LiveMenu.stay(listOf("a|A", "a|HD", "a|HD"), listOf("a|A", "a|HD", "a|HD"), 2))      // two of the same name
    }

    @Test fun `it never slips from one setting to another`() {
        assertEquals(-1, LiveMenu.stay(listOf("sound|English", "sound|Spanish", "night|Off", "night|On"), listOf("|", "night|Off", "night|On"), 1))
        assertEquals(1, LiveMenu.stay(listOf("|Show", "|Remove from favorites"), listOf("|Show", "|Add to favorites"), 1))
    }

    @Test fun `it scrolls no more than it needs to`() {
        assertEquals(0f, LiveMenu.into(0f, 100f, 200f, 900f, 500f), 0f)
        assertEquals(150f, LiveMenu.into(0f, 550f, 650f, 900f, 500f), 0f)
        assertEquals(400f, LiveMenu.into(0f, 900f, 1000f, 900f, 500f), 0f)      // never past the end
        assertEquals(50f, LiveMenu.into(300f, 50f, 150f, 900f, 500f), 0f)
        assertEquals(0f, LiveMenu.into(80f, 0f, 60f, 300f, 500f), 0f)       // all of it fits
    }

    @Test fun `a long name is split nearest its middle`() {
        assertEquals(5, LiveMenu.split("Start over"))
        assertEquals(6, LiveMenu.split("Watch, on demand now".substring(0, 12)))
        assertEquals(-1, LiveMenu.split("Enregistrer"))
    }

    @Test fun `a show's line has only what's known`() {
        assertEquals("S1 · E6  ·  Halden", LiveMenus.words("S1 · E6", "Halden"))
        assertEquals("Halden", LiveMenus.words("", "Halden"))
        assertEquals("", LiveMenus.words(null, ""))
    }

    @Test fun `new recordings are the ones done since they were looked at`() {
        fun rec(state: String, end: Long) = LiveRecordings.Rec().also { it.state = state; it.end = end }
        val list = listOf(rec(LiveRecordings.DONE, 50), rec(LiveRecordings.DONE, 150), rec(LiveRecordings.RECORDING, 200), rec(LiveRecordings.FAILED, 180))
        assertEquals(1, LiveRecordings.freshOf(list, 100))
        assertEquals(0, LiveRecordings.freshOf(list, 150))
    }
}
