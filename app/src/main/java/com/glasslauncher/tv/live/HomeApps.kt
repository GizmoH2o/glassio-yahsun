package com.glasslauncher.tv.live

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/** Opening Live TV (on a channel, or on its guide). */
internal object HomeApps {
    /** When Live TV was last about to be opened (uptime), and on what channel (-1: the last one). */
    @JvmField @Volatile var openedAt = 0L
    @JvmField @Volatile var openedOn = -1

    /** LiveKeep's, for the home screen's window. */
    const val TRAIL_MS = LiveKeep.TRAIL_MS
    /** The kept stream as the window's player plays it. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun kept(stream: KeptStream): androidx.media3.exoplayer.source.MediaSource =
        androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory({ stream.source() }, LiveMidway(androidx.media3.extractor.DefaultExtractorsFactory()))
            .createMediaSource(androidx.media3.common.MediaItem.Builder().setUri("kept:live").setMimeType(androidx.media3.common.MimeTypes.VIDEO_MP2T).build())

    fun overlaps(sound: String?): Boolean = LiveKeep.overlaps(sound)

    @JvmStatic
    fun liveIntent(c: Context, channel: Int, guide: Boolean): Intent {
        openedAt = android.os.SystemClock.uptimeMillis()
        openedOn = channel
        val i = Intent().setComponent(ComponentName(c, Live::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (channel >= 0) i.putExtra(Live.EXTRA_CHANNEL, channel)
        if (guide) i.putExtra(Live.EXTRA_GUIDE, true)
        return i
    }

    /** Back to Live TV as it was left; false when it couldn't open. */
    fun toLive(c: Context): Boolean = runCatching { c.startActivity(liveIntent(c, -1, false)) }.isSuccess
}
