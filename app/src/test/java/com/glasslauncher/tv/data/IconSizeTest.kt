package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class IconSizeTest {
    @Test fun `an icon is kept as wide as the widest tile, no wider than the banners are drawn`() {
        assertEquals(384, iconWidthFor(1920))
        assertEquals(640, iconWidthFor(3840))
        assertEquals(256, iconWidthFor(1280))
    }
}
