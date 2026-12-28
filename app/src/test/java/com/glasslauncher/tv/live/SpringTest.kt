package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringTest {
    /** The channel list's programs: aimed in the drawing, after the frame's step. Without this they stopped there. */
    @Test fun aimedWhileDrawingAsksForAnotherFrame() {
        val plate = Spring.select()
        Spring.aimed = false
        assertFalse(plate.step(1 / 60f))
        plate.target = 1f
        assertTrue(Spring.aimed)
        var frames = 0
        while (plate.step(1 / 60f) && frames < 600) frames++
        assertTrue(frames in 1 until 600)
        assertEquals(1f, plate.value, 0f)
    }

    /** Aimed where it's already going, in every frame: the screen comes to rest. */
    @Test fun aimedAtTheSamePlaceAsksForNothing() {
        val plate = Spring.select(2f)
        Spring.aimed = false
        plate.target = 2f
        assertFalse(Spring.aimed)
    }
}
