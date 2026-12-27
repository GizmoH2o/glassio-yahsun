package com.glasslauncher.tv.live

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import java.util.Locale

/**
 * What a stream is, in a few short words each (4K, 24 FPS, HEVC, HDR10, Atmos, 5.1), for the player's badges
 * (LiveBadge.row), the line under the title and Info: Live TV's and on demand's. Pure.
 */
internal object LiveStreamTags {
    /** Its video and sound as the player has them; the frame rate as counted (`measured`) when the stream says none. */
    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    fun of(v: Format?, a: Format?, measured: Float): MutableList<String> {
        val out = ArrayList<String>()
        if (v != null && v.height > 0) {
            // (A film wider than 16:9 has its black bars cut off: 1920x800 is 1080p, 3840x1600 4K.)
            val short = minOf(v.height, if (v.width > 0) v.width else v.height)
            out += resolution(maxOf(short, maxOf(v.height, v.width) * 9 / 16))
            val fps = if (v.frameRate > 0) v.frameRate else measured
            if (fps > 0) out += (if (Math.abs(fps - Math.round(fps)) < 0.05f) Math.round(fps).toString() else String.format(Locale.ROOT, "%.2f", fps)) + " FPS"
            when (v.sampleMimeType) {
                MimeTypes.VIDEO_H265 -> out += "HEVC"
                MimeTypes.VIDEO_H264 -> out += "H.264"
                MimeTypes.VIDEO_AV1 -> out += "AV1"
            }
            when {
                v.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> out += "Dolby Vision"
                v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> out += "HDR10"
                v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> out += "HLG"
            }
        }
        if (a != null) {
            sound(a.sampleMimeType)?.let { out += it }
            when {
                a.channelCount >= 8 -> out += "7.1"
                a.channelCount >= 7 -> out += "6.1"
                a.channelCount >= 6 -> out += "5.1"
                a.channelCount == 2 -> out += "Stereo"
            }
        }
        return out
    }

    /** The resolution of a picture `lines` tall. */
    fun resolution(lines: Int): String =
        if (lines >= 2000) "4K" else if (lines >= 1400) "1440p" else if (lines >= 1000) "1080p" else if (lines >= 700) "720p" else "SD"

    /** The sound's kind; null for one that says nothing to anyone (MPEG audio, say). */
    fun sound(mime: String?): String? = when (mime) {
        MimeTypes.AUDIO_E_AC3_JOC -> "Atmos"
        MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AC3 -> "Dolby"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_DTS_HD -> "DTS-HD"
        MimeTypes.AUDIO_DTS -> "DTS"
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        else -> null
    }
}
