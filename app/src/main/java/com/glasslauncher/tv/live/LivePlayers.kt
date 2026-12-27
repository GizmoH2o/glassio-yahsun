@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.text.TextOutput
import java.util.Locale

/** What Live TV's player and the one for what's on demand share. */
internal object LivePlayers {
    /** Audio passthrough off: Dolby and DTS are decoded here (as if the TV took only PCM) rather than sent on. `later`: how much later the subtitles come, ms. */
    @JvmStatic
    fun renderers(c: Context, later: (() -> Long)? = null): DefaultRenderersFactory {
        val passthrough = LiveOptions.passthrough(c)
        return object : DefaultRenderersFactory(c) {
            override fun buildAudioSink(c: Context, floatOutput: Boolean, playbackParams: Boolean): AudioSink? {
                if (passthrough) return super.buildAudioSink(c, floatOutput, playbackParams)
                return DefaultAudioSink.Builder(c).setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .setEnableFloatOutput(floatOutput).setEnableAudioTrackPlaybackParams(playbackParams).build()
            }

            override fun buildTextRenderers(c: Context, output: TextOutput, looper: Looper, mode: Int, out: ArrayList<Renderer>) {
                val from = out.size
                super.buildTextRenderers(c, output, looper, mode, out)
                if (later != null) for (i in from until out.size) out[i] = Later(out[i], later)
            }
        }.setEnableDecoderFallback(true)
    }

    /** Subtitles `by` ms later than the file has them (earlier: below 0): they're shown as if it were that much sooner. */
    private class Later(own: Renderer, private val by: () -> Long) : ForwardingRenderer(own) {
        private fun at(us: Long): Long = us - by() * 1000
        override fun render(positionUs: Long, elapsedUs: Long) = super.render(at(positionUs), elapsedUs)
        override fun getDurationToProgressUs(positionUs: Long, elapsedUs: Long): Long = super.getDurationToProgressUs(at(positionUs), elapsedUs)
        /** The film ends when it ends, whatever words are still to come. */
        override fun isEnded(): Boolean = super.isEnded() || hasReadStreamToEnd()
    }

    /** The HTTP status the server answered with, when that's what failed (else 0). */
    @JvmStatic
    fun httpStatus(e: Throwable): Int {
        var t: Throwable? = e
        while (t != null) {
            if (t is HttpDataSource.InvalidResponseCodeException) return t.responseCode
            t = t.cause
        }
        return 0
    }

    /** Subtitles on (the TV's language, else English, else one with no language: closed captions) or off. */
    @JvmStatic
    fun <B : TrackSelectionParameters.Builder> subtitles(p: B, on: Boolean): B {
        val l = Locale.getDefault()
        p.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on)
        if (on) p.setPreferredTextLanguages(l.language, "en").setSelectUndeterminedTextLanguage(true)
        return p
    }

    // MARK: - Tracks

    /** The tracks of `type` (C.TRACK_TYPE_AUDIO or TEXT) the TV can play. */
    private fun tracks(player: Player?, type: Int): List<Triple<TrackGroup, Int, Boolean>> {
        val out = ArrayList<Triple<TrackGroup, Int, Boolean>>()
        for (g in player?.currentTracks?.groups ?: return out) {
            if (g.type != type) continue
            for (i in 0 until g.length) if (g.isTrackSupported(i)) out.add(Triple(g.mediaTrackGroup, i, g.isTrackSelected(i)))
        }
        return out
    }

    /** Their names (language, or a number). */
    @JvmStatic
    fun names(player: Player?, type: Int): MutableList<String> = LiveTrackNames.names(tracks(player, type).map { track(it.first.getFormat(it.second)) })

    /** Which of names(type) plays, or -1 (none: subtitles off). */
    @JvmStatic
    fun selected(player: Player?, type: Int): Int = tracks(player, type).indexOfFirst { it.third }

    /** Track `index` of names(type): its group, and its place there. */
    @JvmStatic
    fun at(player: Player?, type: Int, index: Int): Pair<TrackGroup, Int>? = tracks(player, type).getOrNull(index)?.let { it.first to it.second }

    private fun track(f: Format): LiveTrackNames.Track = LiveTrackNames.Track(f.label, f.language,
        MimeTypes.APPLICATION_CEA608 == f.sampleMimeType || MimeTypes.APPLICATION_CEA708 == f.sampleMimeType,
        f.channelCount, f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0)

    // MARK: - The screen's refresh rate

    /** The screen's mode at the same resolution whose rate is the lowest whole multiple of `fps`; null for none. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun mode(d: Display, fps: Float): Display.Mode? {
        val now = d.mode
        val i = rate(d.supportedModes.map { if (it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight) it.refreshRate else 0f }, fps)
        return if (i < 0) null else d.supportedModes[i]
    }

    /** Which of `rates` is the lowest whole multiple of `fps` (24 Hz for a film, 50 for 25 fps, 60 for 30); -1 for none. Pure. */
    @JvmStatic
    fun rate(rates: List<Float>, fps: Float): Int {
        var best = -1
        for (i in rates.indices) {
            val times = (rates[i] / fps).toDouble()
            val whole = Math.round(times).toDouble()
            if (whole < 1 || Math.abs(times - whole) > 0.01 * whole) continue
            if (best < 0 || rates[i] < rates[best]) best = i
        }
        return best
    }

    /**
     * The video's frame rate as counted from the frames shown (most streams don't say theirs), rounded to the usual
     * rates; 0 till it's known.
     */
    class Fps {
        @JvmField var measured = 0f
        private var frames: Long = -1
        private var since: Long = 0

        /** Another stream: counted again. */
        fun reset() {
            measured = 0f
            frames = -1
        }

        /** The stream's own when it says, else as counted. */
        fun of(p: ExoPlayer): Float = p.videoFormat?.frameRate?.takeIf { it > 0 } ?: measured

        /** Every few seconds while it plays (a stall is no rate); true when it's first known this way. */
        fun look(p: ExoPlayer?): Boolean {
            val dc = p?.videoDecoderCounters
            if (dc == null || p.playbackState != Player.STATE_READY || !p.isPlaying) {
                frames = -1
                return false
            }
            dc.ensureUpdated()
            val shown = dc.renderedOutputBufferCount.toLong()
            val up = SystemClock.uptimeMillis()
            var first = false
            if (frames >= 0 && up - since >= 1500 && shown > frames) {
                val seen = (shown - frames) * 1000f / (up - since)
                var rate = 0f
                for (r in RATES) if (Math.abs(seen - r) <= r * 0.04f) rate = r
                if (rate > 0 && rate != measured) {
                    first = measured <= 0 && (p.videoFormat?.frameRate ?: 0f) <= 0
                    measured = rate
                }
            }
            frames = shown
            since = up
            return first
        }
    }

    private val RATES = floatArrayOf(24f, 25f, 30f, 48f, 50f, 60f)
}
