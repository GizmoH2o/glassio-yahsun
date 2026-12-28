package com.glasslauncher.tv.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The player's buffer. Since media3 1.11 a local file (a recording) gets its own rules: loading starts again only under
 * 1 s buffered. This TV's video decoder wants a few seconds ahead, so a recording stopped at 49 s with 2.7 s buffered and
 * never loaded again. Recordings now buffer as streams do.
 */
class LiveBufferTest {
    @Test fun `every buffer setting starts loading again long before the decoder runs dry`() {
        for (b in LiveOptions.BUFFERS) {
            val ms = LiveOptions.bufferMs(b)
            assertTrue("setting $b loads again under ${ms[0]} ms", ms[0] >= 15_000)
            assertTrue(ms[1] >= ms[0])
        }
    }

    @Test fun `the usual buffer is media3's for streams, so live TV is unchanged`() {
        assertArrayEquals(intArrayOf(50_000, 50_000, 1_000, 2_000), LiveOptions.bufferMs(LiveOptions.NORMAL))
    }

    @Test fun `the small one starts soonest, and loads as much ahead`() {
        val small = LiveOptions.bufferMs(LiveOptions.SMALL)
        val normal = LiveOptions.bufferMs(LiveOptions.NORMAL)
        assertTrue(small[2] < normal[2] && small[3] < normal[3])
        assertTrue(small[0] == normal[0] && small[1] == normal[1])
        assertTrue(LiveOptions.startReserve(LiveOptions.SMALL) == 0L && LiveOptions.startReserve(LiveOptions.NORMAL) == 5_000L)
    }

    @Test fun `left and right go round all four`() {
        assertTrue(LiveOptions.nextBuffer(LiveOptions.SMALL, 1) == LiveOptions.NORMAL && LiveOptions.nextBuffer(LiveOptions.EXTRA, 1) == LiveOptions.SMALL)
        assertTrue(LiveOptions.nextBuffer(LiveOptions.SMALL, -1) == LiveOptions.EXTRA && LiveOptions.nextBuffer(LiveOptions.SMALL, 3) == LiveOptions.EXTRA)
    }

    @Test fun `the larger buffers are as they were`() {
        assertArrayEquals(intArrayOf(30_000, 60_000, 5_000, 10_000), LiveOptions.bufferMs(LiveOptions.LARGE))
        assertArrayEquals(intArrayOf(50_000, 120_000, 10_000, 20_000), LiveOptions.bufferMs(LiveOptions.EXTRA))
    }
}
