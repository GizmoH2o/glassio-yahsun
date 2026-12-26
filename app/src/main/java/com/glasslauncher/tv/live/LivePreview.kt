package com.glasslauncher.tv.live

import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.util.Collections

/**
 * The guide's channel preview: resting on another channel's row, a second, silent player fills the guide's video window
 * with it while the channel you're watching carries on. It's a second stream, so it stays out of the way: the lightest
 * version of the channel, never while something's recording, and a pause when the provider says no.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
internal class LivePreview(private val live: Live, private val root: FrameLayout) {
    private val main = Handler(Looper.getMainLooper())
    private var surface: SurfaceView? = null
    private var player: ExoPlayer? = null
    private var aimed: Xtream.Channel? = null
    private var shown: Xtream.Channel? = null
    private val box = RectF()
    private var refusedAt = 0L
    private var openedAt = 0L

    private val open = Runnable { open() }

    /**
     * The row the guide rests on, and its window in pixels; null: none (the guide's shut, its groups are out). Called
     * while the guide draws, so the views change just after the frame: changing them during it crashes the draw.
     */
    fun aim(ch: Xtream.Channel?, window: RectF?) {
        if (window != null && window != box) {
            box.set(window)
            main.post { place() }
        }
        if (ch === aimed) return
        aimed = ch
        main.post {
            main.removeCallbacks(open)
            stop()
            if (aimed != null) main.postDelayed(open, REST)
        }
    }

    private fun open() {
        val ch = aimed ?: return
        val playing = live.playing()
        if (live.ratingAsked(ch)) {       // its show's rating is being asked: a moment more
            main.postDelayed(open, REST)
            return
        }
        if (!wanted(LiveOptions.channelPreview(live), ch.smart, playing != null && playing.id == ch.id, live.locked(ch) || live.ratedNow(ch),
                LiveRecordings.anyRecording(live), resting(refusedAt, System.currentTimeMillis()))) return
        val sv = SurfaceView(live)
        surface = sv
        sv.setZOrderMediaOverlay(true)
        root.addView(sv, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.START))
        place()
        val http = DefaultHttpDataSource.Factory().setUserAgent(Live.USER_AGENT)
            .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(8_000).setReadTimeoutMs(12_000)
        val p = ExoPlayer.Builder(live)
            .setStuckPlayingDetectionTimeoutMs(Int.MAX_VALUE)
            .setMediaSourceFactory(DefaultMediaSourceFactory(Xtream.resolving(live, DefaultDataSource.Factory(live, http))))
            .build()
        player = p
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        p.volume = 0f
        p.setVideoSurfaceView(sv)
        val began = System.currentTimeMillis()
        openedAt = began
        p.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                AppLog.w("preview: " + ch.name + " showing after " + (System.currentTimeMillis() - began) + " ms")
            }

            override fun onPlayerError(e: PlaybackException) {
                var code = 0
                var t: Throwable? = e
                while (t != null) {
                    if (t is HttpDataSource.InvalidResponseCodeException) code = t.responseCode
                    t = t.cause
                }
                AppLog.w("preview: " + e.errorCodeName + (if (code > 0) " (HTTP $code)" else "") + ", " + ch.name)
                if (limit(code)) refusedAt = System.currentTimeMillis()
                stop()
            }
        })
        // The lightest version: a preview needs no more, and it costs the connection least.
        var src = LiveMerge.pick(live, ch, false, Collections.emptySet())
        if (ch.sources != null) for (s in ch.sources) if (src == null || LiveMerge.need(s) < LiveMerge.need(src)) src = s
        if (src == null) src = ch
        val format = live.previewFormat()
        val url = Xtream.streamUrl(live, src, format)
        p.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(Xtream.mime(live, url, format)).build())
        p.prepare()
        p.play()
        shown = ch
    }

    private fun place() {
        val sv = surface
        if (sv == null || box.isEmpty) return
        val lp = sv.layoutParams as FrameLayout.LayoutParams
        lp.width = Math.round(box.width())
        lp.height = Math.round(box.height())
        lp.leftMargin = Math.round(box.left)
        lp.topMargin = Math.round(box.top)
        sv.layoutParams = lp
    }

    /** Whatever's showing goes (the row it was for stays aimed at). */
    fun stop() {
        val p = player
        if (p != null) {
            val n = p.videoDecoderCounters
            val was = shown
            if (n != null && was != null) {
                n.ensureUpdated()
                AppLog.w("preview: " + was.name + " ended: " + n.renderedOutputBufferCount + " frames shown, " + n.droppedBufferCount + " dropped, "
                    + (System.currentTimeMillis() - openedAt) / 1000 + " s")
            }
            p.release()
            player = null
        }
        val sv = surface
        if (sv != null) {
            root.removeView(sv)
            surface = null
        }
        shown = null
    }

    /** Live TV's going away, or the guide shut. */
    fun close() {
        aimed = null
        main.removeCallbacks(open)
        stop()
    }

    companion object {
        /** How long a row has to be rested on (moving through the guide opens nothing), and the pause after a refusal. */
        const val REST = 1500L
        const val PAUSE = 5 * 60_000L

        /** Whether to preview a row: a real channel, not the one playing, not locked, with a stream to spare. Pure. */
        @JvmStatic
        fun wanted(on: Boolean, smart: Boolean, same: Boolean, locked: Boolean, recording: Boolean, resting: Boolean): Boolean =
            on && !smart && !same && !locked && !recording && !resting

        /** Whether an HTTP answer means the account's streams are all in use. Pure. */
        @JvmStatic
        fun limit(http: Int): Boolean = http == 509 || http == 458 || http == 403 || http == 429

        /** Whether it's still pausing after a refusal at `refusedAt` (0: never). Pure. */
        @JvmStatic
        fun resting(refusedAt: Long, now: Long): Boolean = refusedAt > 0 && now - refusedAt < PAUSE
    }
}
