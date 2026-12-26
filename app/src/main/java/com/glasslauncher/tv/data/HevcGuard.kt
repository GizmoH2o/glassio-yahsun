package com.glasslauncher.tv.data

/**
 * (From upstream Glassio 4.7.3.) Some TVs' HEVC decoders fail on the aerial videos (a green or black screensaver).
 * After the first HEVC video that won't decode on a TV, only H.264 videos play there (the screensaver and the
 * background), by themselves; Settings › Accounts and system › Screensaver › HEVC videos turns them back on.
 */
object HevcGuard {
    private val HEVC = Regex("""hevc|h\.?265|hvc1|hev1""", RegexOption.IGNORE_CASE)
    /** ExoPlayer's PlaybackException.ERROR_CODE_DECODING_FAILED. */
    private const val DECODING_FAILED = 4003

    /** A failure to decode [details] (the video's format and the decoder's words) that is HEVC's. Pure. */
    fun failedOnHevc(errorCode: Int, details: String): Boolean = errorCode == DECODING_FAILED && HEVC.containsMatchIn(details)

    /** An aerial's link at [quality] ([urls] by quality); [h264Only]: its H.264 file or none. Pure. */
    fun pick(urls: Map<String, String>, quality: String, h264Only: Boolean): String? {
        if (h264Only) return urls["1080-H264"]
        val order = listOf(quality) + if (quality.startsWith("4K")) listOf("4K-SDR", "1080-SDR", "1080-H264") else listOf("1080-H264", "1080-SDR", "4K-SDR")
        return order.firstNotNullOfOrNull { urls[it] } ?: urls.values.firstOrNull()
    }

    /** A screensaver or background video failed: if it was HEVC that wouldn't decode, H.264 only from now on. */
    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    fun check(st: Settings, player: androidx.media3.common.Player?, e: androidx.media3.common.PlaybackException) {
        val f = (player as? androidx.media3.exoplayer.ExoPlayer)?.videoFormat
        val details = listOfNotNull(f?.sampleMimeType, f?.codecs).joinToString(" ") + " · " +
            generateSequence(e.cause) { it.cause }.take(3).joinToString(" ← ") { it.javaClass.simpleName + ": " + it.message.orEmpty().take(160) }
        if (failedOnHevc(e.errorCode, details) && !st.hevcFailed) {
            st.hevcFailed = true
            Glog.w("HEVC fails on this TV: only H.264 videos from now on (Settings › Accounts and system › Screensaver › HEVC videos) · $details")
        }
    }
}
