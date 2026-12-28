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

    @Test fun `few designs up front, one in use always among them`() {
        val first = LiveTheme.listed(false, intArrayOf(LiveTheme.CINEMA, -1, -1, -1)).toList()
        assertEquals(listOf(LiveTheme.CINEMA, LiveTheme.ZERO, LiveTheme.APPLE, LiveTheme.YOUTUBE, LiveTheme.NETFLIX), first)
        val sky = LiveTheme.listed(false, intArrayOf(LiveTheme.CINEMA, -1, LiveTheme.SKY, LiveTheme.CUSTOM)).toList()
        assertEquals(true, LiveTheme.SKY in sky && LiveTheme.CUSTOM in sky)
        assertEquals(first.size + 2, sky.size)
        assertEquals(LiveTheme.STYLES, LiveTheme.listed(true, intArrayOf()).toSet().size)
    }

    @Test fun `left and right go round the designs listed`() {
        val list = LiveTheme.listed(false, intArrayOf())
        assertEquals(LiveTheme.CINEMA, LiveTheme.step(LiveTheme.NETFLIX, 1, false, list))
        assertEquals(LiveTheme.NETFLIX, LiveTheme.step(LiveTheme.CINEMA, -1, false, list))
        assertEquals(-1, LiveTheme.step(LiveTheme.CINEMA, -1, true, list))
        assertEquals(LiveTheme.CINEMA, LiveTheme.step(-1, 1, true, list))
        assertEquals(LiveTheme.NETFLIX, LiveTheme.step(-1, -1, true, list))
    }

    @Test fun `the accent's words read on dark and on light, one that does already stays`() {
        val dark = 0xFF0B0B0D.toInt()
        assertEquals(0xFFFFFFFF.toInt(), LiveTheme.readable(0xFFFFFFFF.toInt(), dark))
        val blue = LiveTheme.readable(0xFF1030A0.toInt(), dark)
        assertEquals(true, (blue and 255) > 0xA0 && (blue shr 16 and 255) > 0x10)
        val yellow = LiveTheme.readable(0xFFFFD60A.toInt(), 0xFFF2F2F5.toInt())
        assertEquals(true, (yellow shr 16 and 255) < 0xFF)
    }

    @Test fun `a focus like the accent`() {
        assertEquals(true, LiveTheme.near(0xFFE50914.toInt(), 0xFFE5322D.toInt()))
        assertEquals(false, LiveTheme.near(0xFFFFFFFF.toInt(), 0xFFE50914.toInt()))
    }

    @Test fun `the ground's part of the picture fills the screen`() {
        assertEquals(listOf(0, 0, 960, 540), com.glasslauncher.tv.ui.HomeGround.crop(960, 540).toList())
        val tall = com.glasslauncher.tv.ui.HomeGround.crop(400, 600)
        assertEquals(400, tall[2] - tall[0])
        assertEquals(225, tall[3] - tall[1])
    }

    @Test fun `text on the page reads on each look`() {
        try {
            LiveTheme.test(LiveTheme.CINEMA)
            LiveTheme.look = LiveTheme.LOOK_LIGHT
            assertEquals(0xFF111114.toInt(), LiveTheme.fg())
            assertEquals(0xFFFFFFFF.toInt(), LiveTheme.fgOver())
            LiveTheme.look = LiveTheme.LOOK_GLASS
            assertEquals(0xFFF5F5F7.toInt(), LiveTheme.fg())
            assertEquals(0xFFFFFFFF.toInt(), LiveTheme.fgOver())
            // The other designs have a dark page whatever Home's look is: light words on it, always.
            LiveTheme.look = LiveTheme.LOOK_LIGHT
            for (d in 0 until LiveTheme.STYLES) {
                if (d == LiveTheme.CINEMA) continue
                LiveTheme.test(d)
                if (LiveTheme.lightPage()) continue
                assertEquals("words of $d", 0xFFF5F5F7.toInt(), LiveTheme.fg())
                assertEquals("quiet words of $d", 0xFFB3B3B8.toInt(), LiveTheme.fg2())
            }
        } finally {
            LiveTheme.look = LiveTheme.LOOK_GLASS
            LiveTheme.test(-1)
        }
    }

    @Test fun `every design has the Apple TV look's layout, in its own colors`() {
        val motion = LiveTheme.motionApple; val page = LiveTheme.pageApple
        try {
            LiveTheme.motionApple = true; LiveTheme.pageApple = true
            val focus = HashSet<Int>()
            for (d in 0 until LiveTheme.STYLES) {
                LiveTheme.test(d)
                assertEquals("layout of $d", true, LiveTheme.appleGlass())
                assertEquals("edge of $d", 80f, LiveTheme.edge())
                focus += LiveTheme.tile
            }
            assertEquals(true, focus.size > 8)
            // The classic pages: as they were, each design its own.
            LiveTheme.pageApple = false
            LiveTheme.test(LiveTheme.NETFLIX)
            assertEquals(false, LiveTheme.appleGlass())
            assertEquals(96f, LiveTheme.edge())
        } finally { LiveTheme.test(-1); LiveTheme.motionApple = motion; LiveTheme.pageApple = page }
    }

    @org.junit.Test fun aLogoGetsAPlateOnAStrongColour() {
        for (c in listOf(0xFFE50914, 0xFF1CE783, 0xFF14C6B0, 0xFF0A2BEF)) org.junit.Assert.assertTrue(LiveTheme.strong(c.toInt()))
        for (c in listOf(0xFFFFFFFF, 0xFF1C1C1F, 0xFF3A4055)) org.junit.Assert.assertFalse(LiveTheme.strong(c.toInt()))
    }
}
