package com.glasslauncher.tv.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogoTest {
    private val clear = 0x00000000
    private val black = 0xFF101010.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val red = 0xFFE50914.toInt()
    private fun logo(ink: Int, inkShare: Int) = IntArray(100) { if (it < inkShare) ink else clear }

    @Test fun `a black logo on nothing is dark`() = assertTrue(logoIsDark(logo(black, 30)))
    @Test fun `white and coloured logos aren't`() { assertFalse(logoIsDark(logo(white, 30))); assertFalse(logoIsDark(logo(red, 30))) }
    @Test fun `a solid black rectangle isn't, its black is its background`() = assertFalse(logoIsDark(logo(black, 100)))
    @Test fun `an empty picture isn't`() = assertFalse(logoIsDark(logo(black, 0)))

    @Test fun `a grey or faded logo is dim, white and strong colours aren't`() {
        assertTrue(logoIsDim(logo(0xFF6A6A5A.toInt(), 30)))
        assertFalse(logoIsDim(logo(white, 30))); assertFalse(logoIsDim(logo(red, 30))); assertFalse(logoIsDim(logo(0xFF700810.toInt(), 30)))
        assertFalse(logoIsDim(logo(0xFF6A6A5A.toInt(), 100))); assertFalse(logoIsDim(logo(black, 0)))
    }

    @Test fun `an empty picture is no logo`() {
        org.junit.Assert.assertTrue(logoIsEmpty(IntArray(1152)))
        org.junit.Assert.assertFalse(logoIsEmpty(IntArray(1152) { if (it % 10 == 0) 0xFFFFFFFF.toInt() else 0 }))
    }

    @Test fun `a chart is numbered to its end, twenty`() = org.junit.Assert.assertEquals(listOf(1, 10, 11, 20, 0), listOf(0, 9, 10, 19, 20).map(::chartPlace))
}
