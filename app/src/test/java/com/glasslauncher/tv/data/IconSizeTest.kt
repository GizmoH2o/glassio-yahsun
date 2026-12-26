package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class IconSizeTest {
    @Test fun `an icon is kept as wide as its tile, no wider than the banners are drawn`() {
        assertEquals(384, iconWidthFor(1920, 5))
        assertEquals(640, iconWidthFor(1920, 3))
        assertEquals(480, iconWidthFor(1920, 4))
        assertEquals(384, iconWidthFor(1920, 8))       // the Apps folder and Recents still need this much
        assertEquals(640, iconWidthFor(3840, 5))
        assertEquals(256, iconWidthFor(1280, 5))
    }
}
