package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Apps folder's grid is not clipped to the panel's rounded corners: it scrolls in a rectangle that stays inside them. */
class FolderCornerInsetTest {
    @Test fun `square corners, or corners smaller than the side margin, need no inset`() {
        assertEquals(0f, folderCornerInset(0f, 20f), 0f)
        assertEquals(0f, folderCornerInset(20f, 20f), 0f)
        assertEquals(0f, folderCornerInset(12f, 20f), 0f)
    }

    @Test fun `the default corners need only a sliver`() {
        // Corner radius 18 (the default) × 1.6, the grid 20 in from the sides.
        assertEquals(1.377f, folderCornerInset(28.8f, 20f), 1e-3f)
    }

    @Test fun `the rectangle's corner lies on the curve`() {
        for (corner in listOf(28.8f, 40f, 64f)) {
            val y = folderCornerInset(corner, 20f)
            val dx = corner - 20f; val dy = corner - y
            assertEquals(corner * corner, dx * dx + dy * dy, 1e-2f)
        }
    }

    @Test fun `rounder corners need more inset`() {
        assertTrue(folderCornerInset(64f, 20f) > folderCornerInset(40f, 20f))
        assertTrue(folderCornerInset(40f, 20f) > folderCornerInset(28.8f, 20f))
    }
}
