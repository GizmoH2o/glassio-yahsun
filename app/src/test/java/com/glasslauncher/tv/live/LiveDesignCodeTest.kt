package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Custom design's code: typed on another TV, the same parts and focus color; the four-digit codes from before. */
class LiveDesignCodeTest {
    private fun parts() = (0 until LiveTheme.PARTS).map { LiveTheme.customPart(it) }

    @Test fun aLookComesBackTheSame() {
        for (i in LiveTheme.SOURCES.indices) for (rows in listOf(LiveTheme.ZERO, LiveTheme.SLING, LiveTheme.EASY)) {
            val n = LiveTheme.SOURCES.size
            val parts = intArrayOf(LiveTheme.SOURCES[i], LiveTheme.SOURCES[(i * 5 + 3) % n], LiveTheme.SOURCES[(i * 7 + 1) % n], rows, 0, LiveTheme.SOURCES[(i * 3 + 2) % n], i % LiveTheme.COUNT)
            val code = LiveTheme.codeOf(parts)
            assertTrue(code, code.matches(Regex("\\d{8}")))
            assertEquals(code, parts.toList(), LiveTheme.partsOf(code)!!.toList())
            assertTrue(LiveTheme.readCode(code))
            assertEquals(LiveTheme.CUSTOM, LiveTheme.style())
            assertEquals(code, LiveTheme.code())
        }
    }

    @Test fun codesFromBeforeAreTheSameLook() {
        // Six parts of thirteen designs: the guide's is now the size of its rows.
        assertTrue(LiveTheme.readCode("33787662"))
        assertEquals(listOf(LiveTheme.PLUTO, LiveTheme.PLUTO, LiveTheme.PLUTO, LiveTheme.ZERO, LiveTheme.PLUTO, LiveTheme.PLUTO), parts())
        assertEquals(LiveTheme.COUNT - 1, LiveTheme.current())
        val now = LiveTheme.code()
        assertTrue(LiveTheme.readCode(now))
        assertEquals(LiveTheme.PLUTO, LiveTheme.customPart(LiveTheme.COLORS))
        assertTrue(LiveTheme.readCode("00000000"))
        assertEquals(List(LiveTheme.PARTS) { LiveTheme.ZERO }, parts())
        assertFalse(parts().contains(LiveTheme.CUSTOM))
    }

    /** A made look kept for the night has its own parts there, the day's stay. */
    @Test fun partsToMakeAnotherFrom() {
        assertEquals(List(LiveTheme.PARTS) { LiveTheme.ZERO }, LiveTheme.partsIn(LiveTheme.CINEMA.toString()).toList().take(LiveTheme.PARTS))
        val easy = LiveTheme.partsIn(LiveTheme.EASY.toString())
        assertEquals(LiveTheme.EASY, easy[LiveTheme.COLORS]); assertEquals(LiveTheme.EASY, easy[LiveTheme.GUIDE])
        assertEquals(LiveTheme.SLING, LiveTheme.partsIn(LiveTheme.TELETEXT.toString())[LiveTheme.GUIDE])
    }

    @Test fun notCodes() {
        for (code in listOf("", "123", "12345", "1234567", "123456789", "33787663", "99999999", "abcd1234", "12a4")) {
            assertFalse(code, LiveTheme.readCode(code))
        }
        assertFalse(LiveTheme.readCode(null))
    }

    @Test fun fourDigitsFromBeforeDesigns() {
        // Midnight blue, very round, Sky's layout, white: the closest designs, the focus color as it was.
        assertTrue(LiveTheme.readCode("1246"))
        assertEquals(listOf(LiveTheme.MAX, LiveTheme.ZERO, LiveTheme.APPLE, LiveTheme.SKY, LiveTheme.SKY, LiveTheme.SKY), parts())
        assertEquals(LiveTheme.WHITE, LiveTheme.current())
        assertFalse(LiveTheme.readCode("6000"))     // no seventh background
        assertFalse(LiveTheme.readCode("0300"))     // three roundnesses
        assertFalse(LiveTheme.readCode("0070"))     // Custom wasn't a layout
        assertFalse(LiveTheme.readCode("0007"))     // seven focus colors
    }
}
