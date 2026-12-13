package com.glasslauncher.tv.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A glass's part of the shared sheet (the whole screen in small): it always covers the glass, from inside the sheet. */
class SheetRegionTest {
    private fun covers(r: IntArray, w: Float, h: Float) {
        assertTrue("left ${r[4]}", r[4] <= 0)
        assertTrue("top ${r[5]}", r[5] <= 0)
        assertTrue("right ${r[4] + r[6]} < $w", r[4] + r[6] >= w - 0.5f)
        assertTrue("bottom ${r[5] + r[7]} < $h", r[5] + r[7] >= h - 0.5f)
    }

    private fun inSheet(r: IntArray, sw: Int, sh: Int) {
        assertTrue(r[0] >= 0 && r[1] >= 0 && r[2] >= 1 && r[3] >= 1)
        assertTrue(r[0] + r[2] <= sw && r[1] + r[3] <= sh)
    }

    @Test fun `a tile on whole quarter pixels maps straight`() {
        // Sheet a quarter of the screen: a tile at (400, 200), 300×188, is (100, 50), 75×47 of it.
        assertArrayEquals(intArrayOf(100, 50, 75, 47, 0, 0, 300, 188), sheetRegion(480, 270, 1920, 400f, 200f, 300f, 188f))
    }

    @Test fun `a tile between sheet pixels is still covered`() {
        for ((x, y) in listOf(101.3f to 202.7f, 403.9f to 7.1f, 0.4f to 0.6f, 1619.5f to 891.2f)) {
            val r = sheetRegion(480, 270, 1920, x, y, 300f, 188f)!!
            covers(r, 300f, 188f); inSheet(r, 480, 270)
        }
    }

    @Test fun `a tile partly off screen reads only the sheet`() {
        inSheet(sheetRegion(480, 270, 1920, -120f, 1000f, 300f, 188f)!!, 480, 270)
        inSheet(sheetRegion(480, 270, 1920, 1800f, -50f, 300f, 188f)!!, 480, 270)
    }

    @Test fun `no screen yet, nothing`() {
        assertNull(sheetRegion(480, 270, 0, 0f, 0f, 300f, 188f))
    }
}
