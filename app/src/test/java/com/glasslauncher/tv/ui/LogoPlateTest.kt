package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ground under a channel's logo: its own colour, dark, or a pale one under a dark logo. */
class LogoPlateTest {
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun green(c: Int) = (c shr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF
    /** 20 × 20, see-through but for every other pixel (letters, not a filled box), [rgb] in turn. */
    private fun letters(vararg rgb: Int) = IntArray(400) { if (it % 2 == 0) 0xFF000000.toInt() or rgb[(it / 2) % rgb.size] else 0 }
    private fun box(vararg rgb: Int) = IntArray(400) { 0xFF000000.toInt() or rgb[it % rgb.size] }

    @Test fun `a red logo gets a dark red`() {
        val p = LogoPlate.of(letters(0xE84A48), 20)
        assertFalse(p.light); assertEquals(p.color, p.deep)
        assertTrue(red(p.color) > 2 * green(p.color)); assertTrue(red(p.color) < 100)
    }

    @Test fun `a deep red all over would be lost on its dark red`() {
        for (rgb in listOf(0xB00E22, 0xC8102E, 0xD8202A)) assertTrue("%06X".format(rgb), LogoPlate.of(letters(rgb), 20).light)
        assertFalse(LogoPlate.of(letters(0xB00E22, 0xFFFFFF), 20).light)      // white letters in it carry it
    }

    @Test fun `red's two sides are one colour`() {
        val p = LogoPlate.of(letters(0xE02030, 0xE03020, 0x3050E0), 20)
        assertTrue(red(p.color) > blue(p.color))
    }

    @Test fun `a dark logo gets a pale ground, and a dark one for the screen`() {
        for (rgb in listOf(0x0A1F5C, 0x000000)) {
            val p = LogoPlate.of(letters(rgb), 20)
            assertTrue(p.light)
            assertTrue(minOf(red(p.color), green(p.color), blue(p.color)) > 190)
            assertTrue(maxOf(red(p.deep), green(p.deep), blue(p.deep)) < 100)
        }
    }

    @Test fun `a logo with a ground of its own needs no pale one`() = assertFalse(LogoPlate.of(box(0x0A1F5C, 0xFFFFFF), 20).light)

    @Test fun `white, grey or nothing is the plain card`() {
        val plain = LogoPlate.of(IntArray(400), 20)
        assertFalse(plain.light)
        assertEquals(plain, LogoPlate.of(letters(0xFFFFFF), 20)); assertEquals(plain, LogoPlate.of(letters(0xB0B2B4), 20))
    }

    @Test fun `white words read on every dark ground`() {
        for (rgb in listOf(0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0x00FFFF, 0xFF00FF, 0xF08030)) {
            val c = LogoPlate.of(letters(rgb), 20).deep
            assertTrue("%06X".format(rgb), maxOf(red(c), green(c), blue(c)) <= 93)
        }
    }
}
