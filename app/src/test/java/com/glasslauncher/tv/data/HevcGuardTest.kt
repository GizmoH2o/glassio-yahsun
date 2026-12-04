package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** (From upstream Glassio 4.7.3.) A TV whose HEVC decoder fails: the screensaver's videos as H.264 from then on. */
class HevcGuardTest {
    private val decodingFailed = 4003

    @Test fun anHevcVideoThatWontDecode() = assertTrue(HevcGuard.failedOnHevc(decodingFailed, "video/hevc hvc1.2.4.L153 3840x2160"))
    @Test fun anH264VideoThatWontDecodeIsSomethingElse() = assertFalse(HevcGuard.failedOnHevc(decodingFailed, "video/avc avc1.640028 1920x1080"))
    @Test fun aNetworkErrorOnHevcIsSomethingElse() = assertFalse(HevcGuard.failedOnHevc(2001, "video/hevc 3840x2160"))
    @Test fun theDecodersOwnWordsCountToo() = assertTrue(HevcGuard.failedOnHevc(decodingFailed, "no video format yet · MediaCodecVideoDecoderException: OMX.MS.HEVC.Decoder"))

    @Test fun h264OnlyTakesTheH264File() {
        val urls = mapOf("4K-SDR" to "a", "1080-SDR" to "b", "1080-H264" to "c")
        assertEquals("c", HevcGuard.pick(urls, "4K-SDR", h264Only = true))
        assertEquals("a", HevcGuard.pick(urls, "4K-SDR", h264Only = false))
    }

    @Test fun h264OnlyWithNoH264FileIsNothing() = assertEquals(null, HevcGuard.pick(mapOf("4K-SDR" to "a"), "4K-SDR", h264Only = true))
}
