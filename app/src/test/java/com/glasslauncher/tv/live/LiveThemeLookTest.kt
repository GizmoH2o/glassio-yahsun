package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

/** Live TV's Glassio theme design reads Glassio's theme from the file the main app writes ("glass,liquid"…). */
class LiveThemeLookTest {
    @Test fun `light look`() = assertEquals(LiveTheme.LOOK_LIGHT, LiveTheme.lookOf("light,bow"))
    @Test fun `black look`() = assertEquals(LiveTheme.LOOK_BLACK, LiveTheme.lookOf("black,amoled"))
    @Test fun `glass look`() = assertEquals(LiveTheme.LOOK_GLASS, LiveTheme.lookOf("glass,liquid"))

    @Test fun `no file or a broken one is the glass look`() {
        assertEquals(LiveTheme.LOOK_GLASS, LiveTheme.lookOf(null))
        assertEquals(LiveTheme.LOOK_GLASS, LiveTheme.lookOf(""))
        assertEquals(LiveTheme.LOOK_GLASS, LiveTheme.lookOf("%%%"))
    }

    @Test fun `the glass style`() {
        assertEquals("clear", LiveTheme.styleOf("glass,clear"))
        assertEquals("water_still", LiveTheme.styleOf("glass"))
        assertEquals("water_still", LiveTheme.styleOf(null))
    }

    @Test fun `the page look comes third and leaves the style as it is`() {
        assertEquals("liquid", LiveTheme.styleOf("glass,liquid,apple"))
        assertEquals(true, LiveTheme.pageAppleOf("glass,liquid,apple"))
        assertEquals(false, LiveTheme.pageAppleOf("glass,liquid,classic"))
    }

    @Test fun `an older file without the page look is the Apple TV look`() {
        assertEquals(true, LiveTheme.pageAppleOf("glass,liquid"))
        assertEquals(true, LiveTheme.pageAppleOf(null))
    }

    @Test fun `text on the page reads on each look`() {
        LiveTheme.look = LiveTheme.LOOK_LIGHT
        assertEquals(0xFF111114.toInt(), LiveTheme.fg())
        assertEquals(0xFFFFFFFF.toInt(), LiveTheme.fgOver())
        LiveTheme.look = LiveTheme.LOOK_GLASS
        assertEquals(0xFFF5F5F7.toInt(), LiveTheme.fg())
        assertEquals(0xFFFFFFFF.toInt(), LiveTheme.fgOver())
    }
}
