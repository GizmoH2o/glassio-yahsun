package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** A trailer's files count only when they answer to their end (YouTube cuts some off after a minute). */
class YouTubeStreamsTest {
    @Test fun `a file is tried at its last byte`() {
        assertEquals(2476543L, YouTubeStreams.lastByte("https://rr1---sn-a.googlevideo.com/videoplayback?expire=1&clen=2476544&dur=153"))
        assertEquals(9L, YouTubeStreams.lastByte("https://rr1---sn-a.googlevideo.com/videoplayback?clen=10"))
    }

    @Test fun `without its length, at its start`() {
        assertEquals(0L, YouTubeStreams.lastByte("https://rr1---sn-a.googlevideo.com/videoplayback?expire=1&xclen=55"))
        assertEquals(0L, YouTubeStreams.lastByte("https://rr1---sn-a.googlevideo.com/videoplayback?clen=0"))
    }
}
