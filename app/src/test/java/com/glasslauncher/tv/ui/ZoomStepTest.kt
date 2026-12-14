package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The big picture's slow zoom asks for a frame each time its farthest edge has moved half a pixel, not every frame. */
class ZoomStepTest {
    @Test fun `at 1080p, about 16 frames a second`() {
        // Zooming around 87% across: the left edge is 1670 px away and moves 7.85 px a second.
        val ms = zoomStepMs(1920, 1080, HERO_ZOOM_X, HERO_ZOOM_Y, HERO_ZOOM_PER_S)
        assertTrue("$ms", ms in 55L..75L)
    }

    @Test fun `a larger picture moves its edges faster, so it asks sooner`() {
        assertTrue(zoomStepMs(3840, 2160, 0.5f, 0.5f, 0.0047f) < zoomStepMs(1920, 1080, 0.5f, 0.5f, 0.0047f))
    }

    @Test fun `no zoom, no wait`() {
        assertEquals(0L, zoomStepMs(1920, 1080, 0.5f, 0.5f, 0f))
        assertEquals(0L, zoomStepMs(0, 0, 0.5f, 0.5f, 0.0047f))
    }
}
