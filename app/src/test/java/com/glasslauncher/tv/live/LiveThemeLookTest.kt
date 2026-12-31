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

    @Test fun `every look is in the row once, the made one last`() {
        assertEquals((0 until LiveTheme.STYLES).toSet(), LiveTheme.ORDER.toSet())
        assertEquals(LiveTheme.STYLES, LiveTheme.ORDER.size)
        assertEquals(LiveTheme.CUSTOM, LiveTheme.ORDER.last())
        assertEquals(LiveTheme.STYLES, LiveLook.count)
        assertEquals((LiveTheme.ORDER.toSet() - LiveTheme.CUSTOM - LiveTheme.CINEMA), LiveTheme.SOURCES.toSet())
    }

    private fun ratio(a: Int, b: Int): Float { val x = LiveTheme.luminance(a); val y = LiveTheme.luminance(b); return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f) }

    @Test fun `every look's words read on its page, its shows and what's selected`() {
        for (d in LiveTheme.SOURCES) {
            val l = LiveLook.of(d)
            for (ground in listOf(l.top, l.bg, LiveLook.solid(l.now, l.top), LiveLook.solid(l.later, l.bg), LiveLook.solid(l.past, l.bg))) {
                assertEquals("words of $d", true, ratio(l.fg, ground) >= 4.5f)
                assertEquals("quiet words of $d on ${Integer.toHexString(ground)}: ${ratio(l.fg2, ground)}", true, ratio(l.fg2, ground) >= 4.5f)
            }
            if (d == LiveTheme.ZERO) continue        // the colour picked
            for (t in listOf(l.tile, l.tile2)) if (t != 0) assertEquals("selected in $d", true, ratio(l.ink, LiveLook.solid(t, l.bg)) >= 4.5f)
            if (l.live != 0) assertEquals("LIVE in $d: ${ratio(l.liveInk, l.live)}", true, ratio(l.liveInk, l.live) >= 4.5f)
        }
    }

    @Test fun `what's selected can be told from a show beside it`() {
        for (d in LiveTheme.SOURCES) {
            val l = LiveLook.of(d)
            val plate = ratio(LiveLook.solid(l.tile, l.bg), LiveLook.solid(l.now, l.bg)) >= 3f
            val mark = listOf(l.ring, l.bar, l.under).any { it != 0 && ratio(LiveLook.solid(it, l.bg), LiveLook.solid(l.now, l.bg)) >= 3f }
            assertEquals("selected in $d", true, plate || mark)
        }
    }

    @Test fun `a player's button shows on what's under it, its words on the button`() {
        for (d in LiveTheme.SOURCES) {
            val l = LiveLook.of(d)
            if (d == LiveTheme.CLEAR || d == LiveTheme.NEWSPAPER) continue
            val under = l.foot?.colors?.last() ?: l.bg
            val b = PlayerLook.button(LiveLook.solid(l.now, l.top), under)
            assertEquals("button of $d: ${ratio(b, under)}", true, ratio(b, under) >= 1.15f)
            assertEquals("words on the button of $d", true, ratio(l.fg, b) >= 4.5f)
        }
    }

    @Test fun `the look changes between shows, not in one`() {
        val six = 18 * 3_600_000L
        assertEquals(true, LiveTheme.mayChange(0, six))                  // nothing on
        assertEquals(false, LiveTheme.mayChange(six - 1_800_000, six))   // began before
        assertEquals(true, LiveTheme.mayChange(six, six))
        assertEquals(true, LiveTheme.mayChange(six + 1_800_000, six))
    }

    @Test fun `the parts of the day`() {
        val h = 3_600_000L
        assertEquals(listOf(LiveTheme.LATE, LiveTheme.LATE, LiveTheme.MORNING, LiveTheme.DAY, LiveTheme.DAY, LiveTheme.EVENING, LiveTheme.EVENING),
            listOf(0L, 6 * h - 1, 6 * h, 12 * h, 18 * h - 1, 18 * h, 24 * h - 1).map { LiveTheme.periodAt(it) })
    }

    @Test fun `the guide's rows - the look's own, or one size in all`() {
        assertEquals(LiveLook.LARGE, LiveGuideLayout.rowsOf(LiveOptions.ROWS_LOOK, LiveLook.LARGE))
        assertEquals(LiveLook.SMALL, LiveGuideLayout.rowsOf(LiveOptions.ROWS_SMALL, LiveLook.LARGE))
        assertEquals(LiveLook.LARGE, LiveGuideLayout.rowsOf(LiveOptions.ROWS_LARGE, LiveLook.SMALL))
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
            // The other designs have their own words whatever Home's look is.
            LiveTheme.look = LiveTheme.LOOK_LIGHT
            for (d in 0 until LiveTheme.STYLES) {
                if (d == LiveTheme.CINEMA) continue
                LiveTheme.test(d)
                if (d == LiveTheme.CUSTOM) continue
                assertEquals("words of $d", LiveLook.of(d).fg, LiveTheme.fg())
                assertEquals("quiet words of $d", LiveLook.of(d).fg2, LiveTheme.fg2())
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
