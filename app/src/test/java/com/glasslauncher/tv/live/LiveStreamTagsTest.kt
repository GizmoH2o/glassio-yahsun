package com.glasslauncher.tv.live

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a stream is, in the player's badges. */
class LiveStreamTagsTest {
    private fun video(mime: String, w: Int, h: Int, fps: Float = -1f) =
        Format.Builder().setSampleMimeType(mime).setWidth(w).setHeight(h).setFrameRate(fps)

    private fun sound(mime: String, channels: Int) = Format.Builder().setSampleMimeType(mime).setChannelCount(channels).build()

    @Test fun `a film wider than 16 by 9 is what its width says`() {
        assertEquals(listOf("4K", "24 FPS", "HEVC", "Dolby", "5.1"),
            LiveStreamTags.of(video("video/hevc", 3840, 1600, 23.976f).build(), sound("audio/eac3", 6), 0f))
    }

    @Test fun `no frame rate in it, as counted, and none counted isn't said`() {
        val plain = video("video/avc", 1920, 1080).build()
        assertEquals(listOf("1080p", "25 FPS", "H.264"), LiveStreamTags.of(plain, null, 25f))
        assertEquals(listOf("1080p", "H.264"), LiveStreamTags.of(plain, null, 0f))
        assertEquals(0, LiveStreamTags.of(null, null, 25f).size)
    }

    @Test fun `HDR and Dolby Vision`() {
        val hdr = ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build()
        assertEquals(listOf("4K", "HEVC", "HDR10"), LiveStreamTags.of(video("video/hevc", 3840, 2160).setColorInfo(hdr).build(), null, 0f))
        assertEquals(listOf("4K", "Dolby Vision"), LiveStreamTags.of(video("video/dolby-vision", 3840, 2160).build(), null, 0f))
    }

    @Test fun `the picture's lines pick the resolution`() {
        assertEquals(listOf("4K", "1440p", "1080p", "720p", "SD"), listOf(2160, 1440, 1080, 720, 576).map { LiveStreamTags.resolution(it) })
    }

    @Test fun `every sound with a name, and its channels`() {
        assertEquals(listOf("Atmos", "7.1"), LiveStreamTags.of(null, sound("audio/eac3-joc", 8), 0f))
        assertEquals(listOf("AAC", "Stereo"), LiveStreamTags.of(null, sound("audio/mp4a-latm", 2), 0f))
        assertEquals(listOf("DTS-HD", "6.1"), LiveStreamTags.of(null, sound("audio/vnd.dts.hd", 7), 0f))
        assertEquals("TrueHD", LiveStreamTags.sound("audio/true-hd"))
        assertNull(LiveStreamTags.sound("audio/mpeg"))
    }
}
