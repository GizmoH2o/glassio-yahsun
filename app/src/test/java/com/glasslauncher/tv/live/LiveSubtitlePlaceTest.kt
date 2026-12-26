package com.glasslauncher.tv.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSubtitlePlaceTest {
    private val full = floatArrayOf(0f, 0f, 1920f, 1080f)
    private val low = floatArrayOf(0.25f, 0.8f, 0.75f, 0.9f)

    private fun one(part: FloatArray, video: FloatArray = full, scale: Float = 1f, floor: Float = 1080f) =
        LiveSubtitlePlace.places(listOf(part), video, 1920f, 1080f, scale, floor)[0]

    private fun same(l: Float, t: Float, r: Float, b: Float, got: FloatArray) = assertArrayEquals(floatArrayOf(l, t, r, b), got, 0.6f)

    @Test fun anchors() {
        assertArrayEquals(floatArrayOf(0.2f, 0.6f), LiveSubtitlePlace.span(0.2f, 0, 0.4f), 0.001f)
        assertArrayEquals(floatArrayOf(0.3f, 0.7f), LiveSubtitlePlace.span(0.5f, 1, 0.4f), 0.001f)
        assertArrayEquals(floatArrayOf(0.5f, 0.9f), LiveSubtitlePlace.span(0.9f, 2, 0.4f), 0.001f)
    }

    @Test fun whereTheChannelPutsIt() {
        same(480f, 864f, 1440f, 972f, one(low))
        same(600f, 864f, 1320f, 972f, one(low, floatArrayOf(240f, 0f, 1680f, 1080f)))        // a 4:3 picture
    }

    @Test fun growsFromItsOwnEdge() {
        same(240f, 810f, 1680f, 972f, one(low, scale = 1.5f))
        same(240f, 108f, 1680f, 270f, one(floatArrayOf(0.25f, 0.1f, 0.75f, 0.2f), scale = 1.5f))
    }

    @Test fun staysOnTheScreenAndOverThePlayer() {
        val wide = one(floatArrayOf(0.05f, 0.8f, 0.95f, 0.9f), scale = 1.55f)
        assertTrue(wide[0] >= 0 && wide[2] <= 1920)
        val zoomed = one(floatArrayOf(0.25f, 0.88f, 0.75f, 0.98f), floatArrayOf(-240f, -180f, 2160f, 1260f))
        assertTrue(zoomed[3] <= 1080)
        same(480f, 512f, 1440f, 620f, one(low, floor = 620f))
    }

    @Test fun twoLinesKeepTheirDistance() {
        val a = floatArrayOf(0.3f, 0.7f, 0.7f, 0.78f)
        val b = floatArrayOf(0.25f, 0.8f, 0.75f, 0.88f)
        val got = LiveSubtitlePlace.places(listOf(a, b), full, 1920f, 1080f, 1.25f, 1080f)
        assertEquals(1.25f * 0.02f * 1080, got[1][1] - got[0][3], 0.6f)
    }

    @Test fun nothingIsNothing() = assertTrue(LiveSubtitlePlace.places(emptyList(), full, 1920f, 1080f, 1f, 1080f).isEmpty())
}
