@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Arrays
import java.util.Calendar
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.Predicate

/**
 * Live TV (IPTV): your provider's channels (Xtream Codes, Xtream) played with Media3's ExoPlayer, the UI drawn on top
 * (LiveView). Its own process (:live), so video never weighs on the home screen. The player follows Media3's advice:
 * created when the screen shows and released when it goes (onStart / onStop), audio focus, the network kept awake
 * while playing, a decoder fallback, and a live stream that fell behind its window tunes back in.
 */
internal class Live : Activity() {
    companion object {
        /** Some providers turn away requests without a client name. */
        /** How long a server starting a channel gets before the next try. */
        private const val RETRY_MS = 2500L
        const val USER_AGENT = "Glassio/1.0 (Android TV)"
        /**
         * From the home screen: the channel to play (its Live TV row), the guide to open (the Guide button), or the first
         * digit of a channel number (the remote's number keys).
         */
        const val EXTRA_CHANNEL = "com.glasslauncher.tv.live.extra.CHANNEL"
        /** In by now, had its animation not said so. */
        private const val SETTLED_MS = 2_500L
        /** Its fade in is over by now, had it not said so. */
        private const val FADED_MS = 900L
        /** The longest its first frame waits for the picture Glassio's cover has. */
        private const val HOLD_MS = 1_200L
        /** What Glassio showed on the way in, for the opening screen to go on with (HandoffLook.Shown). */
        const val EXTRA_SHOWN = "com.glasslauncher.tv.live.extra.SHOWN"
        const val EXTRA_GUIDE = "com.glasslauncher.tv.live.extra.GUIDE"
        const val EXTRA_DIGIT = "com.glasslauncher.tv.live.extra.DIGIT"
        const val EXTRA_SEARCH = "com.glasslauncher.tv.live.extra.SEARCH"
        /** From Continue Watching: a past program to go on with (the channel, its start, end and title, where it was). */
        const val EXTRA_RESUME_CHANNEL = "com.glasslauncher.tv.live.extra.RESUME_CHANNEL"
        const val EXTRA_RESUME_START = "com.glasslauncher.tv.live.extra.RESUME_START"
        const val EXTRA_RESUME_END = "com.glasslauncher.tv.live.extra.RESUME_END"
        const val EXTRA_RESUME_TITLE = "com.glasslauncher.tv.live.extra.RESUME_TITLE"
        const val EXTRA_RESUME_AT = "com.glasslauncher.tv.live.extra.RESUME_AT"
        /** From the home screen's Continue Watching: a finished recording to play (its id). */
        /** Another playlist to use (a reminder of something set on it). */
        const val EXTRA_PLAYLIST = "com.glasslauncher.tv.live.extra.PLAYLIST"
        const val EXTRA_RECORDING = "com.glasslauncher.tv.live.extra.RECORDING"
        /** Glassio's Settings › Live TV: its settings (that section; -1 the first screen), Back going back there. */
        /** What to open, handed over to the one made again (onStart). */
        private var askedAgain: Intent? = null
        const val EXTRA_SETTINGS = "com.glasslauncher.tv.live.extra.SETTINGS"
        /** With EXTRA_SETTINGS: straight to that setting (LiveRows). */
        const val EXTRA_SETTINGS_ROW = "com.glasslauncher.tv.live.extra.SETTINGS_ROW"
        private const val STALLS = 4
        private const val RAN_OUT_WITHIN_MS = 10 * 60_000L
        private const val STALLS_WITHIN_MS = 2 * 60_000L
        /** How the picture fills the screen: FIT (all of it, bars if need be), ZOOM (the screen, cropped), STRETCH. */
        const val FIT = 0
        const val ZOOM = 1
        const val STRETCH = 2
        /**
         * The backup when a stream stops without an error (frozen picture, endless buffering, the provider closing it):
         * every few seconds `streamWatch` looks; it moves to the next source of a merged channel, else connects again
         * (a few times, waiting longer each time). Played well for half a minute, the count starts over.
         */
        private const val STUCK_MS = 10_000L
        private const val STUCK_FIRST_MS = 15_000L
        private const val FROZEN_MS = 10_000L
        private const val WATCH_MS = 2000L
        private const val GOOD_MS = 30_000L
        /** Meant to play, but neither its place nor what's loaded has moved for this long: stuck, whatever the player says. */
        private const val STILL_MS = 20_000L
        /** How long full with nothing to play before the stream is opened again from where it is. */
        private const val STARVED_MS = 6_000L
        private const val MAX_RECONNECTS = 4

        /** The freeze watch runs once per process (CrashLog). */
        private var freezesWatched = false

        const val WATCHING_FILE = "live-watching.txt"

        /** Whether Live TV is on screen on the channel `id` (or one of its sources). */
        @JvmStatic
        fun watching(c: Context, id: Int): Boolean {
            val f = File(c.filesDir, WATCHING_FILE)
            if (!f.exists()) return false
            try {
                FileInputStream(f).use { input ->
                    for (part in Xtream.read(input).jtrim().jsplit(" ")) if (part == id.toString()) return true
                }
            } catch (ignored: IOException) {
            }
            return false
        }

        /** A fingerprint of what the public logos are matched by (the channels' ids, names, groups and guide ids). Pure. */
        @JvmStatic
        fun logoPrint(all: List<Xtream.Channel>, setting: Int, picks: Map<Int, Int>): Long {
            var h = 1125899906842597L
            for (ch in all) {
                if (sourceOf(ch, setting, picks) != LiveOptions.LOGOS_PUBLIC) continue
                h = 31 * h + ch.id
                h = 31 * h + (if (ch.name == null) 0 else ch.name.hashCode())
                h = 31 * h + (if (ch.category == null) 0 else ch.category.hashCode())
                h = 31 * h + (if (ch.epg == null) 0 else ch.epg.hashCode())
            }
            return if (h == 0L) 1 else h
        }

        /** Channel `ch`'s logo source: its own pick, else the setting. */
        private fun sourceOf(ch: Xtream.Channel, setting: Int, picks: Map<Int, Int>): Int {
            val p = picks[ch.id]
            return p ?: setting
        }

        private fun first(a: String?, b: String?): String? {
            return if (a != null && !a.isEmpty()) a else if (b != null && !b.isEmpty()) b else null
        }

        /**
         * How long the provider still counts a stream that was closed: opened again sooner, with a recording on the
         * account's other one, it made one too many, and the recording (the oldest) was cut off.
         */
        private var streamGapMs: Long = 2_500

        /** How long to wait before opening a stream. Pure. */
        @JvmStatic
        fun streamGap(recordings: Int, max: Int, sinceClosed: Long, gap: Long): Long {
            return if (recordings > 0 && max > 0 && recordings + 1 == max) Math.max(0, gap - sinceClosed) else 0
        }


        /** A cue that is a picture with a place of its own (DVB, PGS); null for the rest. */
        @JvmStatic
        fun picture(cue: Cue): LiveSubtitles.Picture? {
            val b = cue.bitmap ?: return null
            if (b.width <= 0 || b.height <= 0) return null
            val wide = if (cue.size == Cue.DIMEN_UNSET) 0.8f else cue.size
            val tall = if (cue.bitmapHeight == Cue.DIMEN_UNSET) wide * b.height / b.width * 16 / 9 else cue.bitmapHeight
            val x = if (cue.position == Cue.DIMEN_UNSET) LiveSubtitlePlace.span(0.5f, 1, wide) else LiveSubtitlePlace.span(cue.position, cue.positionAnchor, wide)
            val y = if (cue.line == Cue.DIMEN_UNSET || cue.lineType != Cue.LINE_TYPE_FRACTION) LiveSubtitlePlace.span(0.95f, 2, tall)
            else LiveSubtitlePlace.span(cue.line, cue.lineAnchor, tall)
            return LiveSubtitles.Picture(b, floatArrayOf(x[0], y[0], x[1], y[1]))
        }

        /** How long the channel on has been watched (LiveWatchTime): every half minute it plays. */
        private const val COUNT_S = 30

        /** The test hook's: the profile watching counts as a Kids one, until Live TV's process ends (nothing kept). */
        private var familyKidsTest = false

        /** Today's or tomorrow's 7 am. */
        private fun wakeAt(): Long {
            val c = Calendar.getInstance()
            if (c.get(Calendar.HOUR_OF_DAY) >= LiveFamily.WAKE) c.add(Calendar.DAY_OF_MONTH, 1)
            c.set(Calendar.HOUR_OF_DAY, LiveFamily.WAKE)
            c.set(Calendar.MINUTE, 0)
            return c.timeInMillis
        }

        private const val MAX_COPIES = 3

        /** Pure. */
        @JvmStatic
        fun tryingLine(at: Int, of: Int): String {
            val s = Ui.tr("Tentando a fonte ", "Trying source ") + at + Ui.tr(" de ", " of ") + of + ". "
            return s + (if (at == 2) Ui.tr("A primeira não respondeu", "The first didn't answer") else Ui.tr("As outras não responderam", "The others didn't answer"))
        }

        // MARK: - A channel that keeps stopping (LiveTroubleCard)

        /** Running out for this long counts. */
        private const val WAIT_MS = 1000L
        /** Live through the TV's buffer: in hand before a tuned channel first plays (LiveOptions.Unstuck.startMs). */
        private const val START_RESERVE_MS = 5_000L
        private val SOUND = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        private const val LONG_WAIT_MS = 4000L

        private const val MULTIVIEW = 7
        private const val VOICE = 41

        private const val FASTER = 1.25f

        /** Beside the player's card, in the 1920 space. */
        private val SMALL = floatArrayOf(56f, 252f, 1024f, 576f)
    }
    private var askPlaylist: String? = null

    private val main = Handler(Looper.getMainLooper())
    private val io: ExecutorService = LiveSave.worker()
    /** A past show's address: on its own, not behind a channel list being fetched. */
    private val tune: ExecutorService = LiveSave.worker()
    /** A recording's ad breaks. */
    private val listening: ExecutorService = LiveSave.worker()
    private lateinit var root: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var view: LiveView
    private var player: ExoPlayer? = null
    private var lineup: Xtream.Lineup? = null
    private var playing: Xtream.Channel? = null
    private var previous: Xtream.Channel? = null
    /** The past program playing from the catch-up (null: the channel live), and where it was when the screen went. */
    private var catchup: Xtream.Program? = null
    /** A recording playing (its file; catchup holds its show), or null. */
    private var recordingFile: String? = null
    private var recordingId: String? = null
    /** The recording playing is still being made: its id (LiveRecordSource), else null. */
    private var growing: String? = null

    fun growing(): String? {
        return if (recordingFile == null) null else growing
    }

    /** Live TV paused (LiveTimeshift): the channel going into the pieces; null when it plays live. */
    private var shift: LiveTimeshift? = null
    /** Where the player started in the pieces (the stream's clock), and whether it plays from them yet (else, paused). */
    private var shiftFrom: Long = 0
    private var shiftPlaying = false
    /**
     * The buffer is Rewind any channel's (always on, not a pause), and whether it plays at live (shown as live then);
     * and, for one try, the channel straight from the provider after its buffer didn't start.
     */
    private var rolling = false
    private var atLive = false
    private var rollingFailed = false
    /** When the channel playing (ranOutOn) ran out of picture, the last few minutes. */
    private val ranOut: MutableList<Long> = ArrayList()
    private var ranOutOn: Int? = null
    private var soughtAt = 0L
    /** When Rewind any channel's buffer last ran dry at live (uptime ms; 0: not lately). */
    private val rollingStalls: MutableList<Long> = ArrayList()
    /** When the channel playing was asked for (uptime), till its first picture. */
    private var tuneAt: Long = 0
    private var extractors: DefaultExtractorsFactory? = null
    /**
     * A past program's address starts here, ms into it (the provider takes a start to the minute): the player's
     * position is from there. And how far past that start to go once it plays, when the stream can seek.
     */
    private var catchupBase: Long = 0
    private var catchupInside: Long = 0
    /** Where a past show is going while its address opens (position() says this, not the old stream's place); -1: there. */
    private var catchupPending: Long = -1
    private var catchupAsked: Long = 0
    /** Where the last try after a failure started, and how many tries in a row got nowhere (LiveCatchup.stuck). */
    private var retriedAt: Long = -1
    private var stuckTries = 0
    /** ◀ ▶ pressed in a row: where they go (position()'s ms), done once the presses stop; -1: none. */
    private var skipTo: Long = -1
    private var skipLast: Long = 0
    private var skipRun = 0
    /** What the skips were pressed on (the past program or the pause): anything else since, they're dropped. */
    private var skipOn: Any? = null
    private var resumeAt: Long = 0
    private var format = "ts"   // this channel's stream format (HLS after MPEG-TS failed, for this channel only)
    private var triedOther = false
    private var waited = false
    private var preview = false
    private var askGuide = false
    /** The parental PIN was typed since Live TV came on screen: locked categories play. */
    private var unlocked = false
    private var askChannel = -1
    private var askDigit = -1
    private var askResume = -1
    /** Words searched on the home screen: Live TV's search opens with them. */
    private var askSearch: String? = null
    private var resumeProgram: Xtream.Program? = null
    private var resumeFrom: Long = 0
    private var aspect = 16 / 9f   // the video's shape (from the stream once it plays)
    @Volatile
    private var loading = false
    /** Which playlist's loading it is: a list that comes after another playlist is in use isn't shown. */
    @Volatile
    private var loadRun = 0
    private var online: ((Boolean) -> Unit)? = null
    /** What plays of `playing`: itself, or the source of a merged channel picked for the connection (or by the person). */
    private var source: Xtream.Channel? = null
    /** Glassio's player let go for another one (Open in another player). */
    private var handedOff = false
    /** The sources that failed on this channel (the next one plays); the one the person picked (-1: the best one). */
    private val failed: MutableSet<Int> = HashSet()
    private var chosenSource = -1
    /** It played, then waited for data: two such stalls within a minute step down to a lighter source. */
    private var wasReady = false
    private var stallAt: Long = 0
    private var stillPos: Long = -1
    private var stillBuf: Long = -1
    private var stillSince: Long = 0
    /** The player's buffer, which notices when it's full with nothing it can play (LiveOptions.Unstuck). */
    private var loadGuard: LiveOptions.Unstuck? = null
    private var reconnects = 0
    private var themeTick: Long = 0
    private var bufferingSince: Long = 0
    private var readySince: Long = 0
    private var lastPosition: Long = -1
    private var positionSince: Long = 0

    private val listener: Player.Listener = object : Player.Listener {
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) soughtAt = SystemClock.uptimeMillis()
        }

        override fun onPlaybackStateChanged(state: Int) {
            val up = SystemClock.uptimeMillis()
            if (state == Player.STATE_READY) {
                // It waited this long while playing: as good as a stop.
                if (wasReady && bufferingSince > 0 && up - bufferingSince in 100 until WAIT_MS && catchup == null && playing != null) {
                    AppLog.w("live: " + playing!!.name + ": ran out for a moment (" + (up - bufferingSince) + " ms)")
                }
                if (wasReady && bufferingSince > 0 && up - bufferingSince >= WAIT_MS && catchup == null && recordingFile == null && !shifted() && playing != null) {
                    AppLog.w("live: " + playing!!.name + ": ran out for " + (up - bufferingSince) + " ms, goes on with " +
                        (if (player == null) 0 else player!!.totalBufferedDuration) + " ms in hand" + (if (rolling) "" else " (direct)"))
                    if (!outage && !LiveNet.down()) health(LiveHealth.WAITED)
                }
                if (wasReady && bufferingSince > 0 && up - bufferingSince >= LONG_WAIT_MS && !outage) noteStop()
                if (!netWaiting) outage = false
                if (playing != null && catchup == null && recordingFile == null) playedOn = playing!!.id
            }
            if (state == Player.STATE_READY && loadGuard != null) loadGuard!!.startMs = 0     // started: the reserve's for running out now
            bufferingSince = if (state == Player.STATE_BUFFERING) up else 0
            val sought = up - soughtAt < 300      // gone to another moment: not run out
            val dropped = netWaiting || LiveNet.down()      // nor the channel's
            if (state == Player.STATE_BUFFERING && wasReady && !sought && !dropped && catchup == null && recordingFile == null && !shifted()) {
                if (ranOutOn != playing?.id) ranOut.clear()
                ranOutOn = playing?.id
                ranOut.removeAll { up - it > RAN_OUT_WITHIN_MS }
                ranOut.add(up)
            }
            if (loadGuard != null) {
                val reserve = if (catchup == null && recordingFile == null && !shifted()) LiveOptions.liveReserve(this@Live) * 1000L else 0
                // It ran out again and again: a provider that sends late sends late again. One longer wait, not many short
                // ones (through the TV's buffer: played directly there may be no more to be had).
                loadGuard!!.reserveMs = if (rolling && !sought && ranOutOn == playing?.id && LiveOptions.growReserve(this@Live)) LiveOptions.Unstuck.grown(reserve, ranOut.size) else reserve
                loadGuard!!.holdMs = if (loadGuard!!.reserveMs > reserve) loadGuard!!.reserveMs else LiveOptions.Unstuck.HOLD_MS
            }
            // Rewind any channel on a poor connection: its one long download falls behind (a lossy line slows a single
            // connection more than the player's own). Again and again at live: this channel straight.
            if (state == Player.STATE_BUFFERING && wasReady && !sought && !dropped && rolling && atLive && shift != null && playing != null) {
                while (!rollingStalls.isEmpty() && up - rollingStalls[0] > STALLS_WITHIN_MS) rollingStalls.removeAt(0)
                rollingStalls.add(up)
                if (rollingStalls.size >= STALLS) {
                    AppLog.w("live: " + playing!!.name + ": the TV's buffer can't keep up, playing it directly")
                    view.notices.flash(Ui.tr("Conexão lenta: sem voltar neste canal", "Slow connection: rewind off for this channel"))
                    endShift()
                    rollingFailed = true
                    rollingStalls.clear()
                    start(playing!!)
                    return
                }
            }
            readySince = if (state == Player.STATE_READY) up else 0
            positionSince = up
            lastPosition = -1
            if (state == Player.STATE_ENDED && catchup == null && (shift == null || rolling && atLive) && recordingFile == null && playing != null) {
                recover(Ui.tr("O canal parou", "The channel stopped"))      // live has no end: the provider closed it
                return
            }
            view.setBuffering(state == Player.STATE_BUFFERING)
            if (state == Player.STATE_BUFFERING && wasReady) stalled()
            wasReady = state == Player.STATE_READY || wasReady && state == Player.STATE_BUFFERING
            if (state == Player.STATE_READY) view.setStatus("")
            if (state == Player.STATE_READY && shifted()) main.postDelayed({ speedAlways() }, 1000)
            if (state == Player.STATE_READY && catchupPending >= 0) {
                AppLog.w("live: catch-up playing from " + catchupBase / 1000 + " s, after " + (up - catchupAsked) + " ms, stream's length " + player!!.duration / 1000 + " s")
                catchupPending = -1
            }
            if (state == Player.STATE_READY && recordingFile != null && catchupInside > 0 && player != null) {
                // A recording's file seeks; a provider's stream only moves by asking for its address (LiveCatchup).
                val inside = catchupInside
                catchupInside = 0
                if (inside > 1000) player!!.seekTo(inside)
            }
            if (state == Player.STATE_ENDED && catchup != null && !endSeen) {       // the program is over: what's next, or live
                // The connection closed partway looks like the end: from there again, and only then what's next.
                val at = position()
                val airing = recordingFile == null && catchup!!.end > System.currentTimeMillis()
                if (recordingFile == null && LiveCatchup.cutOff(at, length(), airing)) {
                    AppLog.w("live: catch-up cut off at " + at / 1000 + " s of " + length() / 1000 + " s")
                    if (reconnect()) return
                }
                endSeen = true
                upNext()
            }
            // (leftCatchup, on the way, takes it out of Continue Watching: it got to its end)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            watchCaptions()
            if (isPlaying && shiftPlaying && shiftStamp < 0) shift?.let { s ->      // for the home screen to go on from exactly here (LiveKeep)
                val offset = shiftOffset
                Thread({ s.entryAt(offset)?.let { e -> if (offset == shiftOffset) shiftStamp = e.zero } }, "shift-stamp").start()
            }
            if (isPlaying && joining) soundMine(true)      // the home screen's window stops as this takes the sound
            if (catchup != null) view.invalidate()    // the banner's pause mark
        }

        override fun onPlayerError(e: PlaybackException) {
            // The connection broke: the home's own, or the provider's? Asked first, unless it was just now.
            if (recordingFile == null && playing != null && e.errorCode in 2000..2003 && LivePlayers.httpStatus(e) <= 0 && !LiveNet.known()) {
                val mine = startId
                val asked = playing
                val past = catchup
                Thread({
                    LiveNet.look(applicationContext)
                    main.post { if (mine == startId && playing === asked && catchup === past && player != null) failed(e) }
                }, "whose-fault").start()
                return
            }
            failed(e)
        }

        private fun failed(e: PlaybackException) {
            if (recordingFile == null && playing != null && LivePlayers.httpStatus(e) <= 0 && LiveNet.down()) {
                AppLog.w("live: " + playing!!.name + ": the home's own connection is down")
                waitForNet()
                return
            }
            // Never the address: it carries the login. The server's answer, when it turned the stream down.
            val status = LivePlayers.httpStatus(e)
            AppLog.w("live: " + e.errorCodeName + (if (status > 0) " (HTTP $status)" else "") + " on " + format +
                (if (playing == null) "" else ", " + playing!!.name))
            if (e.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && wasReady) noteStop()
            // At its end some providers' catch-up fails rather than ends: it's over (tried again, it played on past it).
            if (catchup != null && recordingFile == null && shift == null && catchupPending < 0 && !endSeen &&
                catchup!!.end <= System.currentTimeMillis() && !LiveCatchup.cutOff(position(), length(), false)) {
                endSeen = true
                upNext()
                return
            }
            if (shift != null && rolling && playing != null) {     // Rewind any channel's buffer failed: straight, this time
                AppLog.w("live: " + playing!!.name + ": the TV's buffer couldn't play, playing it directly")
                endShift()
                rollingFailed = true
                start(playing!!)
                return
            }
            if (shift != null && playing != null) {     // the paused stream couldn't play: live again
                view.notices.flash(Ui.tr("Não deu para continuar daí: ao vivo", "Couldn't go on from there: live"))
                play(playing!!)
                return
            }
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && player != null) {
                player!!.seekToDefaultPosition()
                player!!.prepare()
                return
            }
            // A server still starting the channel (on-demand channels answer 502 to 504 for a few seconds): once more,
            // after a moment.
            if (playing != null && status >= 502 && status <= 504 && !waited) {
                waited = true
                val ch = playing
                val p = catchup
                view.setStatus(Ui.tr("Iniciando o canal…", "Starting the channel…"))
                main.postDelayed({ if (playing === ch && catchup === p) retry() }, RETRY_MS)
                return
            }
            // Some servers serve a channel only in the other format (HEVC ones often only as MPEG-TS, others only as
            // HLS): one more try that way (and its wait).
            if (playing != null && !triedOther) {
                triedOther = true
                waited = false
                format = if (format == "ts") "m3u8" else "ts"
                retry()
                return
            }
            if (playing != null && recordingFile == null && nextSource()) return     // a merged channel: its next source
            if (playing != null && recordingFile == null && (status < 400 || status >= 500) && reconnect()) return
            if (playing != null && recordingFile == null && catchup == null && anotherCopy()) return
            if (playing != null && recordingFile == null) health(LiveHealth.FAILED)
            view.setBuffering(false)
            view.setStatus(if (catchup != null)
                Ui.tr("Não deu para tocar este programa", "Couldn't play this program") + " (" + (if (status > 0) "HTTP $status" else e.errorCodeName) + ")"
            else Ui.tr("Não deu para tocar este canal", "Couldn't play this channel") + " (" + (if (status > 0) "HTTP $status" else e.errorCodeName) + ")")
        }

        override fun onRenderedFirstFrame() {
            if (tuneAt > 0 && playing != null) {     // how long a channel took to show, for the log
                AppLog.w("live: " + playing!!.name + ": picture after " + (SystemClock.uptimeMillis() - tuneAt) + " ms" +
                    (if (rolling) " (through the TV's buffer)" else if (catchup != null) " (catch-up)" else " (direct)"))
                tuneAt = 0
            }
            view.tuned()   // the picture is there: it fades in from black
            frameRate.reset()        // another stream: its rate counted again
            matchFrameRate()
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            fit(size)
            // What this source really is (a merged channel's order and the Source list follow).
            val f = if (player == null) null else player!!.videoFormat
            if (source != null && recordingFile == null && size.height > 0) {
                LiveMerge.played(this@Live, source!!.id, size.height,
                    f != null && MimeTypes.VIDEO_H265 == f.sampleMimeType)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            watchCaptions()
            view.tracksChanged()     // audio and subtitle choices, the stream's tags
        }

        override fun onCues(cues: CueGroup) {
            if (cues.cues.isNotEmpty()) captionWatch.came()
            val sb = StringBuilder()
            val pictures = ArrayList<LiveSubtitles.Picture>()
            for (cue in cues.cues) {
                picture(cue)?.let { pictures.add(it) }
                if (cue.text == null) continue
                if (sb.length > 0) sb.append('\n')
                sb.append(cue.text)
            }
            view.subtitles.setSubtitle(sb.toString())
            view.subtitles.setPictures(pictures)
        }
    }

    /**
     * Watches the streams coming in: their fastest second in the first seconds (a live stream's first burst, a past
     * program or an HLS piece downloading as fast as it can) tells the connection's speed (LiveMerge). Loading thread.
     */
    private val speedWatch: TransferListener = object : TransferListener {
        private var openedAt: Long = 0
        private var windowAt: Long = 0
        private var windowBytes: Long = 0

        override fun onTransferInitializing(s: DataSource, spec: DataSpec, network: Boolean) {}

        @Synchronized
        override fun onTransferStart(s: DataSource, spec: DataSpec, network: Boolean) {
            if (!network) return
            windowAt = SystemClock.elapsedRealtime()
            openedAt = windowAt
            windowBytes = 0
        }

        @Synchronized
        override fun onBytesTransferred(s: DataSource, spec: DataSpec, network: Boolean, bytes: Int) {
            if (!network) return
            windowBytes += bytes.toLong()
            val now = SystemClock.elapsedRealtime()
            val ms = now - windowAt
            if (ms < 1000) return
            lastKbps = (windowBytes * 8 / ms).toInt()
            if (now - openedAt < 15_000 && windowBytes >= 128 * 1024) LiveMerge.measured(this@Live, (windowBytes * 8 / ms).toInt())
            windowAt = now
            windowBytes = 0
        }

        override fun onTransferEnd(s: DataSource, spec: DataSpec, network: Boolean) {}
    }

    /** When this Live TV was made (uptime), for the log's "channels shown after"; 0 once said. */
    private var madeAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        LiveRowsService.changedAway = false      // made with the settings as they are
        madeAt = SystemClock.uptimeMillis()
        super.onCreate(savedInstanceState)
        Prefs.init(this)      // the language too: it may have changed since this process started
        AppLog.keepIn(File(filesDir, "live-log.txt"))
        LivePlaylists.finish(this)
        // The last stream again at once (opened plainly on the last channel): the provider takes a second or two to answer.
        if (savedInstanceState == null && plainIntent(intent)) earlyFromLast()
        // The saved list read now (in the language just set, the playlist switched to), while the screen is made: load() then finds it in memory.
        run {
            val app = applicationContext
            // The list as Live TV last showed it, to show at once (load() takes it); without one, the saved list read and
            // merged now, and the public logos' last matches, while the screen is made: load() then finds them in memory.
            val logos = LiveOptions.logoSource(this) == LiveOptions.LOGOS_PUBLIC || LiveLogoChoice.picks(this).isNotEmpty()
            val task = java.util.concurrent.FutureTask(java.util.concurrent.Callable {
                readPrepared(app) ?: run {
                    Xtream.warm(app)
                    if (logos) LivePublicLogos.matches(app)
                    null
                }
            })
            preparedTask = task
            Thread(task, "list-read").start()
        }
        if (!freezesWatched) {
            freezesWatched = true
            CrashLog.watchFreezes(this)
        }
        LiveTheme.load(this)
        Ui.init(this)
        LiveTheme.applyFonts(this)     // the style's lettering and layout (Live TV's process only)
        LiveGuideLayout.compact = LiveOptions.guideCompact(this)
        LiveGuideLayout.applyLayout()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this)
        root.setBackgroundColor(0xFF000000.toInt())
        surface = SurfaceView(this)   // a SurfaceView: the video goes straight to the display (the efficient way)
        root.addView(surface, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        view = LiveView(this)
        // The whole app's No connection banner, here as a notice (Settings › No connection banner).
        online = { on ->
            val banner = applicationContext.getSharedPreferences("glass", Context.MODE_MULTI_PROCESS).getBoolean("offlineBanner", true)
            if (banner && ::view.isInitialized) view.notices.flash(if (on) Ui.tr("De volta online", "Back online") else Ui.tr("Sem conexão · o que está salvo continua funcionando", "No connection · What's saved still works"))
        }
        com.glasslauncher.tv.data.Online.watch(this, online)
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        nightDim = android.view.View(this)
        nightDim!!.setBackgroundColor(Color.argb(NightMode.DIM_PERCENT * 255 / 100, 0, 0, 0))
        nightDim!!.visibility = android.view.View.GONE
        nightDim!!.isFocusable = false
        root.addView(nightDim, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        main.postDelayed({ settled() }, SETTLED_MS)
        channelPreview = LivePreview(this, root)
        TestHook.register(this, testHook)
        // Made again by the system (its process was stopped in standby): what was on last, not what it was first opened for.
        if (savedInstanceState == null) readIntent(intent)
        else if (askedAgain != null) readIntent(askedAgain)
        askedAgain = null
        if (Xtream.signedIn(this)) {
            openingFirst(savedInstanceState == null)
            load()
        } else view.showSignIn()
    }

    /** What Live TV opens with (LiveOpening): the channel asked for, or the last one. Not when a page of it was asked for. */
    private fun openingFirst(fresh: Boolean) {
        if (askGuide || askDigit >= 0 || askSearch != null || askSettings >= -1 || !fresh && lineup != null) return
        val listed = Xtream.listFile(this).exists()
        val other = askPlaylist != null && askPlaylist != LivePlaylists.active(this)
        val guarded = lockAge() > 0 || familyApplies() || LiveProfiles.kids(this)
        // What's asked for, when it may be shown before the rules on it are read; else only Live TV's name.
        val channel = if (guarded || other || askRecording != null || askResume >= 0 || LiveHome.nextChannelPending(this)) -1
            else if (askChannel >= 0) askChannel else prefs().getInt("channel", -1)
        view.opening.begin(channel, if (askResume >= 0 && !guarded) resumeProgram else null, listed)
        if (fresh && channel >= 0 && channel == askChannel) intent?.getStringExtra(EXTRA_SHOWN)?.let { view.opening.take(it); holdFirst() }
    }

    /** In: nothing under it is drawn any more (it opens see-through, for no empty window first: values-v31/themes). */
    private fun settled() {
        if (opaque || android.os.Build.VERSION.SDK_INT < 31 || isDestroyed) return
        opaque = true
        setTranslucent(false)
    }
    private var opaque = false

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        surface.visibility = android.view.View.VISIBLE
        settled()
    }

    /** Glassio's cover stays until the opening screen can look the same: its first frame waits for the picture, not for long. */
    private fun holdFirst() {
        surface.visibility = android.view.View.INVISIBLE      // the video's black would darken the fade from one picture to the same one
        view.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            private var until = 0L      // from the first one: a slow start isn't counted
            override fun onPreDraw(): Boolean {
                if (until == 0L) until = SystemClock.uptimeMillis() + HOLD_MS
                if (!view.opening.ready() && SystemClock.uptimeMillis() < until) return false
                view.viewTreeObserver.removeOnPreDrawListener(this)
                main.postDelayed({ surface.visibility = android.view.View.VISIBLE }, FADED_MS)
                return true
            }
        })
    }

    /** Whether what's on `ch` may be kept to open with: nothing about it asks for a PIN. */
    fun openingKept(ch: Xtream.Channel): Boolean {
        if (lockAge() > 0 || familyApplies() || LiveProfiles.kids(this) || LiveOptions.isLocked(this, ch.category)) return false
        return ch.sources?.none { LiveOptions.isLocked(this, it.category) } ?: true
    }

    /** How far the channel has come, for the opening's lettering. */
    fun openingFilled(waited: Long): Float = LiveOpening.filled(lineup != null, playing != null && player != null, player?.playbackState == Player.STATE_READY,
        waited, player?.totalBufferedDuration ?: 0, START_RESERVE_MS)

    fun loadingList(): Boolean = loading

    /** The channels asked for again (they didn't come). */
    fun loadAgain() = load()

    override fun onStart() {
        super.onStart()
        phone.open()
        away = false
        if (LiveRowsService.changedAway) {      // a setting changed from Glassio's Settings meanwhile: made again with it
            LiveRowsService.changedAway = false
            remaking = true
            askedAgain = justAsked
            recreate()
            return
        }
        handedOff = false
        if (lineup != null && favoritesLeft != -1L && favoritesLeft != Xtream.favoritesStamp(this)) relist()       // chosen on the home screen meanwhile
        favoritesLeft = -1
        LiveScores.get(this).watch(scores)
        registerReceiver(streamWanted, IntentFilter(LiveStreams.WANTED), null, null,
            if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0)
        registerReceiver(recordingProblem, IntentFilter(LiveRecordings.PROBLEM), null, null,
            if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0)
        // A design put on from the phone page while Live TV was away; or a look read again by its service meanwhile, the
        // texts still in the old one's colours (white on the light look's white).
        if (LiveTheme.changedElsewhere(this) || view.styledWith != 0 && view.styledWith != LiveTheme.loads) {
            LiveTheme.load(this)
            LiveTheme.applyFonts(this)
            view.themeChanged()
            view.restyle()
        }
        val changes = IntentFilter(LiveSyncStores.SYNCED)
        changes.addAction(LiveDesigns.THEME)
        registerReceiver(synced, changes, null, null,
            if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0)
        main.removeCallbacks(watchCount)
        main.postDelayed(watchCount, COUNT_S * 1000L)
        main.removeCallbacks(ratingWatch)
        main.postDelayed(ratingWatch, 15_000)
        main.removeCallbacks(familyWatch)
        familyLast = 0
        main.postDelayed(familyWatch, 15_000)
        main.removeCallbacks(streamWatch)
        main.postDelayed(streamWatch, WATCH_MS)
        openedAt = SystemClock.uptimeMillis()
        createPlayer()
        if (playing == null) return
        if (locked(playing!!) || catchup != null && ratedLocked(catchup)) view.askPin({ unlocked = true; resume() }, { view.guidePage.openGuide() })
        else {
            if (view.mode == LiveView.WATCH && lockAge() <= 0 && !familyApplies()) view.opening.again()
            resume()
        }
    }

    /** Another TV's changes came in (Sync with other TVs): the favorites, the profiles and the names read again. */
    private val synced: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (LiveDesigns.THEME == i.action) {     // a design put on from the phone page
                LiveTheme.load(this@Live)
                LiveTheme.applyFonts(this@Live)
                view.themeChanged()
                view.restyle()
                return
            }
            relist()
        }
    }

    /** A recording that failed or was cut short (the recorder's process tells): a card over what's on. */
    private val recordingProblem: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val head = i.getStringExtra(LiveRecordings.EXTRA_HEAD)
            val line = i.getStringExtra(LiveRecordings.EXTRA_LINE)
            if (head != null && line != null) view.notices.card(head, line)
        }
    }

    /** Live scores: the info bar redrawn as they change; a goal, a card (Goal alerts). */
    private val scores: LiveScores.Listener = object : LiveScores.Listener {
        override fun changed() {
            view.guideShows.scoresChanged()
        }

        override fun goal(s: LiveScores.Score, forHome: Boolean) {
            alert(s, (if (s.goals()) Ui.tr("GOL!  ", "GOAL!  ") else Ui.tr("PONTOS!  ", "SCORE!  ")) + (if (forHome) s.home else s.away))
        }

        override fun news(s: LiveScores.Score, line: String) {
            if (!LiveAlerts.watching(applicationContext, s, watchingTitle())) view.notices.flash(line)     // watching it: seen already
        }

        override fun close(s: LiveScores.Score) {
            alert(s, Ui.tr("Jogo apertado", "Close game"))
        }

        /** A card, offering the match when it's on another channel (found off this thread: it reads the guide). */
        private fun alert(s: LiveScores.Score, head: String) {
            val app = applicationContext
            if (LiveAlerts.watching(app, s, watchingTitle())) return      // the match is what's on: no card
            io.execute {
                val at = LiveAlerts.channelFor(app, s)
                view.post {
                    val ch = if (at == null) null else find(at.id)
                    view.notices.card(head, s.line(), if (ch != null && LiveAlerts.offer(ch.id, if (playing == null) -1 else playing!!.id)) ch else null)
                }
            }
        }
    }

    /** What's on the screen: a catch-up show playing, else what's on now on the channel playing. */
    private fun watchingTitle(): String? {
        val c = catchup
        return if (c != null && c.title != null) c.title else view.nowTitle(playing)
    }

    /** Back from the choice of players without picking one (Glassio stayed underneath): the channel again. */
    private var nightDim: android.view.View? = null
    private val nightTick: Runnable = object : Runnable {
        override fun run() {
            applyNight()
            tellStarts()
            main.postDelayed(this, 60_000)
        }
    }

    /** A live match or a new show just started on your channels: a card, OK goes there (only over the picture, nothing else up). */
    private fun tellStarts() {
        if (!::view.isInitialized || view.mode != LiveView.WATCH || view.overlay.visible() || view.notices.goalUp()) return
        if (!LiveOptions.liveMatchAlerts(this) && !LiveOptions.newShowAlerts(this)) return
        val on = playing?.id ?: -1
        val app = applicationContext
        io.execute {
            val s = LiveStarts.next(app, on) ?: return@execute
            view.post { view.notices.card(if (s.match) LiveMatchDay.teams(s.p.title) else s.p.title, LiveStarts.line(s), find(s.ch.id)) }
        }
    }

    /** Night mode: dim over everything, and quieter (a player passing Dolby straight to the TV can't be made quieter). */
    private fun applyNight() {
        val on = NightMode.now(this)
        if (nightDim != null) nightDim!!.visibility = if (on) android.view.View.VISIBLE else android.view.View.GONE
        val quiet = on || LiveOptions.nightSound(this)
        if (player != null) player!!.volume = if (quiet) NightMode.VOLUME_PERCENT / 100f else 1f
    }

    /** The player's Night mode switch: quieter from now on, whatever the hour. */
    fun setNightSound(on: Boolean) {
        LiveOptions.setNightSound(this, on)
        applyNight()
    }

    /** When the guide last read was fetched; left behind for another app, a new one may have come meanwhile. */
    private var guideSeen: Long = 0

    /** The address of the channel playing when it can go on without this screen (LiveKeep); null: it stops, as always. */
    private fun keeps(): String? {
        // Only a setting was opened here, from Glassio's Settings: its channel in a small window would cover them.
        if (backToSettings) return null
        val ch = playing ?: return null
        val src = source ?: return null
        val guarded = catchup != null || recordingFile != null || locked(ch) || LiveOptions.isLocked(this, ch.category) || lockAge() > 0 ||
            LiveProfiles.kids(this) || familyApplies() || handedOff
        val screenOn = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
        val s = shift
        val buffer = rolling && s != null && s.started() && s.failure() == null
        if (LiveKeep.keepable(LiveKeep.on(this), screenOn, buffer, atLive, guarded, LiveKeep.blocked)) return Xtream.streamUrl(this, src, "ts")
        AppLog.w("live: the channel isn't kept (setting " + LiveKeep.on(this) + ", screen " + screenOn + ", buffer " + buffer + ", at live " + atLive +
            ", guarded " + guarded + ", multiview " + LiveKeep.blocked + ")")
        return null
    }

    /** Whether the home screen's player and this one can both have the channel for a moment (LiveKeep). */
    private fun overlaps(): Boolean = LiveKeep.overlaps(player?.audioFormat?.sampleMimeType)

    /**
     * Taking the channel over from the home screen's window: the sound stays its until this one goes (the TV gives it to
     * one at a time, and asking for it stops the other).
     */
    private var joining = false

    private fun soundMine(mine: Boolean) {
        joining = !mine
        player?.setAudioAttributes(SOUND, mine)
    }

    override fun onPause() {
        super.onPause()
        val leaves = keeps()
        if (leaves != null) {      // the home screen, if that's what comes next, reads it as it shows
            LiveKeep.lend(shift!!, leaves, shiftAt(), stampNow(), overlaps())
            val app = applicationContext
            val ch = playing!!
            Thread({ LiveKeep.note(app, ch) }, "keep-note").start()
        }
        main.removeCallbacks(nightTick)
        guideSeen = XmltvStore.updatedAt(this)
    }

    override fun onResume() {
        super.onResume()
        justAsked = null
        backToSettings = false
        LiveKeep.unlend()       // only paused (a card over it): the channel never left
        // Back from Settings: its language or Reduce motion may have changed while this stayed open.
        val languageWas = Ui.language
        Prefs.init(this)
        if (!languageWas.equals(Ui.language) && ::view.isInitialized) view.restyle()
        // A new guide, whoever fetched it: the guide reads it, and the list again with its logos.
        XmltvStore.replaced = guideNew
        XmltvStore.dropped = guideDropped
        if (guideSeen != 0L && guideSeen != XmltvStore.updatedAt(this)) guideNew.run()
        main.removeCallbacks(nightTick)
        main.post(nightTick)
        if (!handedOff) return
        handedOff = false
        createPlayer()
        if (playing != null) resume()
    }

    /** Back on screen: the program where it was, or the channel live. */
    private fun resume() {
        if (catchup != null) startCatchup(resumeAt) else play(playing!!)
    }

    /** The channel on screen now, for a reminder from another process (ReminderActivity): none while away. */
    private fun sayWatching(ch: Xtream.Channel?) {
        val f = File(filesDir, WATCHING_FILE)
        if (ch == null) {
            f.delete()
            return
        }
        val s = StringBuilder().append(ch.id)
        if (ch.sources != null) for (src in ch.sources) s.append(' ').append(src.id)
        try {
            Xtream.write(f, s.toString())
        } catch (ignored: IOException) {
        }
    }

    /** Off screen (stopped): a stream opened early that only comes now is closed, not kept. */
    private var away = false

    override fun onStop() {
        phone.close()
        away = true
        view.opening.keep()
        view.opening.end()
        view.testStandIn(false)
        view.menus.close()
        startId++      // one waiting to open: not any more
        wantedId++
        favoritesLeft = Xtream.favoritesStamp(this)
        try {
            unregisterReceiver(streamWanted)
        } catch (ignored: IllegalArgumentException) {
        }
        if (player != null && (shift != null || player!!.playbackState != Player.STATE_IDLE)) streamClosedAt = SystemClock.uptimeMillis()
        if (channelPreview != null) channelPreview!!.close()
        LiveScores.get(this).unwatch(scores)
        try {
            unregisterReceiver(recordingProblem)
        } catch (ignored: IllegalArgumentException) {
        }
        try {
            unregisterReceiver(synced)
        } catch (ignored: IllegalArgumentException) {
        }
        sayWatching(null)
        main.removeCallbacks(watchCount)
        countedOn = -1
        main.removeCallbacks(ratingWatch)
        main.removeCallbacks(familyWatch)
        familyTick()       // the last seconds watched count too
        familyLast = 0
        main.removeCallbacks(streamWatch)
        val leaves = keeps()
        if (leaves != null) {      // on to the home screen: the stream stays open, its buffer filling (LiveKeep)
            LiveKeep.hold(shift!!, leaves, shiftAt(), stampNow(), overlaps())
            shift = null
            shiftPlaying = false
            player?.let {      // heard until the home screen's goes on from there
                dropEarly()
                it.removeListener(listener)
                player = null
                watchCaptions()
                LiveKeep.trail(it)
            }
        } else {
            LiveKeep.unlend()
        }
        if (shift != null && playing != null) {      // the pause ends with the screen: live again next time
            endShift()
        }
        if (player != null && catchup != null) resumeAt = position()
        leftCatchup()
        XmltvStore.closed(applicationContext)
        releasePlayer()
        setDisplayMode(0)  // the TV's own refresh rate again
        unlocked = false   // the parental PIN is asked again next time
        view.sleepTimer.cancelSleep()     // the sleep timer is Live TV's: it doesn't follow into other apps
        super.onStop()
    }

    /** A style shown for a check from the computer (TestHook): in memory only. */
    private val testHook: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val past = i.getIntExtra("catchup", -1)
            if (past >= 0) {       // that channel number's show at that moment, as the guide would play it
                testCatchup(past, i.getLongExtra("at", 0), i.getLongExtra("from", 0))
                return
            }
            val follow = i.getStringExtra("follow")
            val unfollow = i.getStringExtra("unfollow")
            if (i.hasExtra("recproblem")) {     // a missed recording of the channel on, as told (off: it goes)
                val id = "test-recording"
                if ("off" == i.getStringExtra("recproblem")) {
                    LiveRecordings.delete(this@Live, id)
                    return
                }
                if (playing == null) return
                val r = LiveRecordings.Rec()
                r.id = id
                r.ch = playing
                r.title = "Test"
                r.start = System.currentTimeMillis() - 3600_000L
                r.end = System.currentTimeMillis() - 600_000L
                val mins = i.getIntExtra("recmins", 0)
                if (mins > 0) {       // a short show, with a missed recording's own id
                    r.start = r.start / 60_000L * 60_000L
                    r.end = r.start + mins * 60_000L
                    r.id = LiveRecordings.idOf(playing!!.id, r.start)
                }
                r.file = ""
                r.state = LiveRecordings.FAILED
                r.why = Ui.tr("a TV estava desligada", "the TV was off")
                LiveRecordings.put(this@Live, r)
                LiveRecordings.tell(this@Live, r, Ui.tr("Gravação perdida", "Recording missed"))
                return
            }
            if (i.hasExtra("library")) {     // the Recordings page with made-up ones
                TestHook.library = if (i.getBooleanExtra("library", false)) TestHook.library(view.lineup!!.all().take(400).filter { !it.logo.isNullOrEmpty() }.take(5), System.currentTimeMillis()) else null
                if (TestHook.library != null) view.openRecordings()
                return
            }
            if (i.hasExtra("zapgap")) {     // the wait between streams while recording (ms)
                streamGapMs = i.getIntExtra("zapgap", 2500).toLong()
                return
            }
            if (i.hasExtra("flash")) {      // a flash message (its look)
                view.notices.flash(i.getStringExtra("flash"))
                return
            }
            if (i.getBooleanExtra("about", false)) {     // the page of what's on (its buttons, More info among them)
                view.showMenus.aboutPlaying()
                return
            }
            if (i.hasExtra("theme_keep")) {      // the design file copied aside (true), or put back from there (false)
                val here = File(filesDir, "live-theme.txt")
                val aside = File(getExternalFilesDir(null), "theme-kept.txt")
                try {
                    val from = if (i.getBooleanExtra("theme_keep", true)) here else aside
                    val to = if (from === here) aside else here
                    FileInputStream(from).use { input -> Xtream.write(to, Xtream.read(input)) }
                    if (to === here) {
                        LiveTheme.load(this@Live)
                        LiveTheme.applyFonts(this@Live)
                        view.themeChanged()
                        view.restyle()
                    }
                    AppLog.w("theme_keep: " + (if (to === here) "put back" else "kept aside"))
                } catch (e: IOException) {
                    AppLog.w("theme_keep failed: " + e.message)
                }
                return
            }
            if (i.hasExtra("designs_test")) {       // the community designs from this file (the app's external files)
                LiveDesigns.testFile = i.getStringExtra("designs_test")
                return
            }
            if (i.hasExtra("speech")) {     // each line TalkBack would hear, logged ("speech: …")
                LiveSpeech.log = i.getBooleanExtra("speech", false)
                return
            }
            if (i.hasExtra("contrast")) {       // high contrast on or off, as the setting does ("follow": as Home's again)
                if ("follow" == i.getStringExtra("contrast")) LiveOptions.followHomeContrast(this@Live)
                else LiveOptions.setHighContrast(this@Live, i.getBooleanExtra("contrast", false))
                LiveTheme.contrast(LiveOptions.highContrast(this@Live))
                view.themeChanged()
                view.restyle()
                return
            }
            if (i.hasExtra("textscale")) {      // Live TV's text size (100, 115, 130), Live TV opened again
                LiveOptions.setTextScale(this@Live, i.getIntExtra("textscale", 100))
                Ui.textScale = LiveOptions.textScale(this@Live)
                recreate()
                return
            }
            if (i.hasExtra("familykids")) familyKidsTest = i.getBooleanExtra("familykids", false)     // Family Mode as if Kids
            if (i.hasExtra("familylimit")) LiveFamily.setLimit(this@Live, i.getIntExtra("familylimit", 0))
            if (i.hasExtra("familybed")) LiveFamily.setBedtime(this@Live, i.getIntExtra("familybed", 0))
            if (i.hasExtra("familyused")) {     // Family Mode: the profile watching has watched that many minutes today
                testFamilyUsed(i.getIntExtra("familyused", 0))
                return
            }
            if (i.hasExtra("familykids") || i.hasExtra("familylimit") || i.hasExtra("familybed")) return
            if (i.hasExtra("countries")) {      // logs which channels have a country and which don't (tag LiveCountry)
                if (lineup != null) TestHook.countries(this@Live, lineup!!)
                return
            }
            if (i.hasExtra("stream")) {         // that address in place of the channel on's stream (its tracks), until it's tuned again
                player?.let {
                    it.setMediaItem(MediaItem.fromUri(i.getStringExtra("stream")!!))
                    it.prepare()
                }
                return
            }
            if (i.hasExtra("multi")) {          // Multiview, with that channel number in its second box
                multiSecond = i.getIntExtra("multi", -1)
                openMultiview()
                return
            }
            if (i.hasExtra("alertfor")) {       // a close-game card for that followed match, as it would come
                val s = LiveScores.get(this@Live).forTerm(Xtream.fold(i.getStringExtra("alertfor")))
                if (s != null) scores.close(s)
                return
            }
            if (i.hasExtra("goalcard")) {       // a goal card offering that channel number
                var to: Xtream.Channel? = null
                val num = i.getIntExtra("goalcard", -1)
                if (lineup != null) for (ch in lineup!!.all()) if (ch.num == num) to = ch
                view.notices.card("GOAL!  HAR", "HAR 1–0 NOR  ·  63'", to)
                return
            }
            if (i.hasExtra("alerthome")) {      // a goal alert for a made-up score of home v away (term: the team followed)
                val s = LiveScores.Score()
                s.homeName = i.getStringExtra("alerthome")!!
                s.awayName = i.getStringExtra("alertaway").toString()
                s.home = "HOM"
                s.away = "AWY"
                s.homeScore = 1
                s.state = "in"
                s.clock = "63'"
                s.term = Xtream.fold(i.getStringExtra("alertterm").toString())
                scores.goal(s, true)
                return
            }
            if (i.hasExtra("matchevent")) {     // Match Centre on one real match
                view.testMatchCentre(i.getStringExtra("matchevent"), i.getBooleanExtra("guarded", false))
                return
            }
            if (i.hasExtra("scores")) {     // the live scores from a stand-in (off: ESPN's)
                LiveScores.get(this@Live).test(i.getStringExtra("scores"))
                return
            }
            if (follow != null) {       // as Follow… does (and unfollow, as taking it out in Settings)
                LiveFollow.add(this@Live, follow)
                return
            }
            if (unfollow != null) {
                LiveFollow.remove(this@Live, unfollow)
                return
            }
            if (i.getBooleanExtra("fetchguide", false)) {     // the full guide again, now
                XmltvStore.fetch(applicationContext, Xtream.saved(applicationContext), null)
                return
            }
            if (i.getBooleanExtra("guidecheck", false)) {     // both guide readers over the same file
                GuideCheck.run(applicationContext)
                return
            }
            if (i.getBooleanExtra("factcheck", false)) {      // what the kick-offs and air dates change in the guide
                GuideCheck.facts(applicationContext, i.getIntExtra("ask", 0))
                return
            }
            if (i.getBooleanExtra("aboutshow", false)) {      // About the show, as the player's button opens it
                view.showMenus.aboutPlaying()
                return
            }
            if (i.hasExtra("opening")) {      // the opening screen in a state of its own: slow, fail, first, hold, arrive, off
                view.opening.test(i.getStringExtra("opening")!!)
                return
            }
            if (i.hasExtra("standin")) {      // a plain picture behind everything, for capturing screens
                view.testStandIn(i.getBooleanExtra("standin", false))
                return
            }
            if (i.hasExtra("badsource")) {     // the source playing as if it kept failing (false: all forgotten)
                if (!i.getBooleanExtra("badsource", false)) LiveReliability.clear(this@Live)
                else if (source != null) for (n in 0 until 3) LiveReliability.note(this@Live, source!!.id)
                return
            }
            if (i.hasExtra("drop")) {      // the stream: "cut" drops its connection, "quiet" leaves it open with nothing coming
                if (i.getStringExtra("drop") == "rec") RecordService.testDrop(this@Live)
                else shift?.testDrop(i.getStringExtra("drop") == "quiet")
                return
            }
            if (i.getStringExtra("delrec") != null) {      // a test's recording, by its title
                for (r in LiveRecordings.all(this@Live)) if (r.title == i.getStringExtra("delrec") && r.title.endsWith("check")) LiveRecordings.delete(this@Live, r.id)
                return
            }
            if (i.getBooleanExtra("forget_drops", false)) {
                LiveHealth.forgetTests(this@Live, i.getLongExtra("since", Long.MAX_VALUE))
                LiveReliability.forget(this@Live, i.getLongExtra("since", Long.MAX_VALUE))
                return
            }
            if (i.hasExtra("nonet")) {      // as if the home's internet were gone, for so many seconds (the stream dropped too)
                LiveNet.testUntil = SystemClock.uptimeMillis() + i.getIntExtra("nonet", 0) * 1000L
                shift?.testDrop(false)
                if (i.getBooleanExtra("count", false)) LiveHealth.testing = false
                return
            }
            if (i.getBooleanExtra("stops", false)) {     // the log and each channel's stops, to read from the computer (no addresses)
                io.execute {
                    try {
                        val b = StringBuilder()
                        for (name in arrayOf("live-log.txt", "live-health.json")) {
                            val f = File(filesDir, name)
                            if (f.exists()) b.append("== ").append(name).append(10.toChar()).append(String(java.nio.file.Files.readAllBytes(f.toPath()),
                                java.nio.charset.StandardCharsets.UTF_8)).append(10.toChar())
                        }
                        java.nio.file.Files.write(File(getExternalFilesDir(null), "stops.txt").toPath(),
                            b.toString().replace(Regex("(?i)(https?|rtmp|rtsp)://[^ ]+"), "<address>").toByteArray(java.nio.charset.StandardCharsets.UTF_8))
                    } catch (ignored: IOException) {
                    }
                }
                return
            }
            if (i.hasExtra("speed") && player != null) {     // how fast it can play here
                val t0 = SystemClock.uptimeMillis()
                val p0 = player!!.currentPosition
                if (i.hasExtra("tunnel")) trackSelector!!.setParameters(trackSelector!!.buildUponParameters().setTunnelingEnabled(i.getBooleanExtra("tunnel", false)))
                player!!.setPlaybackSpeed(i.getFloatExtra("speed", 1f))
                main.postDelayed({
                    AppLog.w("live: test: speed " + player!!.playbackParameters.speed + ", moved " +
                        (player!!.currentPosition - p0) + " in " + (SystemClock.uptimeMillis() - t0) + " ms, state " + player!!.playbackState +
                        ", buffered " + player!!.totalBufferedDuration)
                }, 8000)
                return
            }
            if (i.getBooleanExtra("trouble", false)) {     // as if it had stopped three times
                if (playing != null) offerHelp(3)
                return
            }
            if (i.hasExtra("upnextcard")) {     // Settings' Up next card on or off, as the setting does
                LiveOptions.setUpNextCard(this@Live, i.getBooleanExtra("upnextcard", true))
                return
            }
            if (i.getBooleanExtra("info", false)) {
                view.menus.player()
                return
            }
            if (i.getBooleanExtra("channels", false)) {     // the Channels row, open over what's on
                view.testChannels()
                return
            }
            if (i.getBooleanExtra("upnext", false)) {     // the Up next card, on whatever's on
                view.testUpNext()
                return
            }
            val sample = i.getIntExtra("moments", -1)
            if (sample >= 0) {      // Moments on a stand-in match; guarded: as they ask first; 0: the real ones again
                view.testMoments(sample, i.getBooleanExtra("guarded", false))
                return
            }
            if (i.getBooleanExtra("guidesources", false)) {     // Settings › Guide sources
                view.showMenus.testGuideSources()
                return
            }
            val find = i.getIntExtra("guidesearch", -1)
            if (find >= 0 && lineup != null) {     // Guide… › Search for channel number `find`
                for (ch in lineup!!.all()) {
                    if (ch.num != find) continue
                    view.showMenus.testGuideSearch(ch)
                    break
                }
                return
            }
            val pick = i.getIntExtra("guidepick", -1)
            if (pick >= 0 && lineup != null) {      // Guide… for channel number `pick`, as its menu opens it
                for (ch in lineup!!.all()) {
                    if (ch.num != pick) continue
                    view.showMenus.testGuidePick(ch)
                    break
                }
                return
            }
            if (i.getBooleanExtra("streaminfo", false)) {     // Stream info, as About's button opens it
                view.showMenus.streamInfo()
                return
            }
            val remind = i.getIntExtra("remind", -1)
            if (remind >= 0 && lineup != null) {        // a reminder card now, for channel number `remind`'s next show
                for (ch in lineup!!.all()) {
                    if (ch.num != remind) continue
                    val it = LiveSchedule.Item()
                    it.kind = LiveSchedule.REMIND
                    it.ch = ch
                    it.start = System.currentTimeMillis() + i.getIntExtra("in", 60) * 1000L
                    it.end = it.start + 3600_000L
                    it.title = if (i.getStringExtra("title") != null) i.getStringExtra("title")!! else Ui.tr("Teste", "Test")
                    if (i.hasExtra("start")) {
                        it.start = i.getLongExtra("start", 0)
                        it.end = it.start + i.getIntExtra("len", 60) * 60_000L
                    }
                    if (i.getStringExtra("of") != null) it.series = LiveFollow.SERIES + i.getStringExtra("of")
                    if (i.getBooleanExtra("unset", false)) {
                        LiveSchedule.remove(this@Live, it.key())
                        it.kind = LiveSchedule.RECORD
                        LiveSchedule.remove(this@Live, it.key())
                        break
                    }
                    if (i.getBooleanExtra("set", false)) {       // set (`rec`: a recording), as from the guide
                        if (i.getBooleanExtra("rec", false)) it.kind = LiveSchedule.RECORD
                        LiveSchedule.add(this@Live, it)
                        break
                    }
                    val match = i.getStringExtra("match")      // a match alert, as following `match` makes
                    if (match != null) {
                        it.series = LiveFollow.SERIES + Xtream.fold(match)
                        val on = view.playingShow()
                        if (on != null) it.title = on.title
                    }
                    startActivity(ReminderActivity.intent(this@Live, it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    break
                }
                return
            }
            val logoOf = i.getIntExtra("logoinfo", -1)
            if (logoOf >= 0 && lineup != null) {     // channel number `logoOf`'s logos, to the log
                for (ch in lineup!!.all()) {
                    if (ch.num == logoOf) AppLog.w("live: logos of " + ch.num + " " + ch.name + " (id " + ch.id + "): shown " +
                        ch.logo + ", provider's " + ch.providerLogo + ", epg " + ch.epg + ", for home " +
                        LiveLogoChoice.shown(this@Live, ch.id))
                }
                return
            }
            val said = i.getStringExtra("voice")
            if (said != null) {     // as said into the remote in Live TV: tunes, or "add … to favourites", else a search
                if (!view.voiceAsk.voiceWatch(said)) view.notices.flash("voice: no channel for \"$said\"")
                return
            }
            val s = i.getStringExtra("style") ?: return
            if (i.hasExtra("classic")) LiveTheme.pageApple = !i.getBooleanExtra("classic", false)
            if (i.hasExtra("look")) LiveTheme.look = LiveTheme.lookOf(i.getStringExtra("look"))
            LiveTheme.test(TestHook.style(s))
            LiveTheme.applyFonts(this@Live)
            view.restyle()
        }
    }

    private val guideNew = Runnable {
        main.post {
            if (isDestroyed) return@post
            view.guideShows.guideReplaced()
            relist()
        }
    }
    private val guideDropped = Runnable {
        main.post { if (!isDestroyed && !loading) updateGuide(false) }
    }

    override fun onDestroy() {
        if (XmltvStore.replaced === guideNew) XmltvStore.replaced = null      // another Live TV may have opened since
        if (XmltvStore.dropped === guideDropped) XmltvStore.dropped = null
        TestHook.unregister(this, testHook)
        io.shutdownNow()
        tune.shutdownNow()
        listening.shutdownNow()
        com.glasslauncher.tv.data.Online.unwatch(online)
        view.release()
        super.onDestroy()
    }

    private var backDownAt: Long = 0
    private var backHeldHome = false

    private val mouse by lazy { com.glasslauncher.tv.ui.Mouse.Window(this) { dispatchKeyEvent(it) } }
    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean = mouse.generic(ev) || super.dispatchGenericMotionEvent(ev)
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean = mouse.touch(ev, currentFocus, clickIsOk = true) || super.dispatchTouchEvent(ev)

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        NavSound.onKey(this, event)
        // Hold Back: Glassio's Home (Settings › Hold Back for Home), Live TV closing.
        if (event.keyCode == KeyEvent.KEYCODE_BACK && applicationContext.getSharedPreferences("glass", Context.MODE_MULTI_PROCESS).getBoolean("holdBackHome", true)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) { backDownAt = SystemClock.uptimeMillis(); backHeldHome = false }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) {
                if (!backHeldHome && (event.isLongPress || SystemClock.uptimeMillis() - backDownAt >= 500)) {
                    backHeldHome = true
                    try {
                        startActivity(Intent(this, com.glasslauncher.tv.MainActivity::class.java).setAction(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (ignored: RuntimeException) {
                    }
                    finish()
                }
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && backHeldHome) { backHeldHome = false; return true }
        }
        if (view.onKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun createPlayer() {
        if (player != null) return
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)   // providers often send http on to https (or back)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(20_000)
            .setTransferListener(speedWatch)
        val tracks = DefaultTrackSelector(this)
        trackSelector = tracks
        tracks.setParameters(LivePlayers.subtitles(tracks.buildUponParameters()
            .setTunnelingEnabled(LiveOptions.tunneling(this)),
            LiveOptions.subtitles(this)).setPreferredAudioLanguage(audioPref()))
        // A TS stream's closed captions (CEA-608, in the video, as US channels send them) show as a subtitle track
        // even when the stream doesn't announce them, as HLS does already.
        extractors = DefaultExtractorsFactory()
            .setTsSubtitleFormats(Collections.singletonList(Format.Builder()
                .setSampleMimeType(MimeTypes.APPLICATION_CEA608).setAccessibilityChannel(1)
                .setLabel(Ui.tr("Legendas (CC)", "Closed captions")).build()))
        loadGuard = LiveOptions.loadControl(LiveOptions.buffer(this))
        val p = ExoPlayer.Builder(this, LivePlayers.renderers(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(LiveGrowingSource.Factory(
                Xtream.resolving(this, DefaultDataSource.Factory(this, http)), BooleanSupplier { catchupGrowing() }), extractors!!))
            .setTrackSelector(tracks)
            .setLoadControl(loadGuard!!)
            .build()
        player = p
        joining = false
        p.setAudioAttributes(SOUND, true)
        p.setWakeMode(C.WAKE_MODE_NETWORK)
        p.setVideoSurfaceView(surface)
        p.addListener(listener)
        applyNight()
    }

    /** Whether what's loading is a past show's MPEG-TS the provider is still adding to (LiveGrowingFile). Loading thread. */
    private fun catchupGrowing(): Boolean {
        val p = catchup
        return p != null && recordingFile == null && "ts" == format && LiveCatchup.stillGrowing(p.end, System.currentTimeMillis())
    }

    private var trackSelector: DefaultTrackSelector? = null

    private fun releasePlayer() {
        dropEarly()
        if (player == null) return
        player!!.removeListener(listener)
        player!!.release()
        player = null
        view.subtitles.clear()
        watchCaptions()
    }

    // MARK: - Signing in and the channel list

    /** From the sign-in screen: checks the login with the provider, then loads the channels. */
    fun signIn(kind: String, server: String?, user: String?, pass: String?) {
        view.setStatus(Ui.tr("Entrando…", "Signing in…"))
        val app = applicationContext
        io.execute {
            try {
                if (kind == Xtream.M3U) Xtream.signInM3u(app, server, user)
                else if (kind == Xtream.MAG) Xtream.signInMag(app, server, user)
                else Xtream.signIn(app, server, user, pass)
                LivePlaylists.signedIn(app)
                main.post {
                    view.setStatus("")
                    load()
                }
            } catch (e: Exception) {
                val message = if (e.message == null) e.toString() else e.message!!
                main.post { view.setStatus(message) }
            }
        }
    }

    fun signOut() {
        releasePlayer()
        LiveSchedule.disarmAll(this)
        Xtream.signOut(this)
        Xtream.clearGuides(this)
        XmltvStore.clear(this)
        LiveOptions.clearAccount(this)
        prefs().edit().clear().commit()
        // Its files gone, and another playlist left: that one in use; none: the sign-in screen.
        val next = LivePlaylists.removeActive(this)
        playlistChanged(next != null)
    }

    /** `id` in use instead (its channels, favorites, guide). */
    fun switchPlaylist(id: String) = switchPlaylist(id, null)

    /** `before` runs just as it's switched to. */
    private fun switchPlaylist(id: String, before: Runnable?) {
        if (XmltvStore.running()) {
            view.notices.flash(Ui.tr("Espere o guia completo terminar de atualizar", "Wait for the full guide to finish updating"))
            return
        }
        if (id == LivePlaylists.active(this)) return
        leavePlaylist(id, Runnable { switchNow(id, before) })
    }

    /** `go` (to playlist `id`; null: adding one), asked first when this one is recording or about to (Warn before switching). */
    private fun leavePlaylist(id: String?, go: Runnable) {
        val recs = LiveStreams.recording(this)
        val soon: MutableList<LiveSchedule.Item> = ArrayList()
        val now = System.currentTimeMillis()
        for (it in LiveSchedule.all(this)) if (LiveSchedule.RECORD == it.kind && it.start < now + 3600_000L) soon.add(it)
        if (!LiveOptions.warnSwitch(this) || recs.isEmpty() && soon.isEmpty()) {
            go.run()
            return
        }
        // What it'd cut or miss: after it, at once, or not.
        val what = StringBuilder(LiveStreams.uses(recs, null))
        for (it in soon) {
            what.append(if (what.length > 0) "  ·  " else "").append(if (it.title.isEmpty()) it.ch!!.name else it.title).append(Ui.tr(" grava às ", " records at ")).append(Ui.time(it.start))
        }
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Runnable> = ArrayList()
        if (!recs.isEmpty() && id != null) {
            labels.add(Ui.tr("Mudar quando terminar", "Switch when it ends"))
            icons.add("schedule")
            acts.add(Runnable {
                LivePlaylists.setPending(this, id)
                view.notices.flash(Ui.tr("Muda quando a gravação terminar", "Switches when the recording ends"))
            })
            labels.add(Ui.tr("Parar e mudar", "Stop it and switch"))
            icons.add("stop")
            acts.add(Runnable {
                for (r in recs) RecordService.stop(this, r.id)
                main.postDelayed(go, 1500)
            })
        } else {
            labels.add(Ui.tr("Mudar assim mesmo", "Switch anyway"))
            icons.add("play")
            acts.add(go)
        }
        labels.add(Ui.tr("Cancelar", "Cancel"))
        icons.add("close")
        acts.add(Runnable { })
        LiveSheet.menu(this).setTitle(if (id == null) Ui.tr("Adicionar uma lista", "Add a playlist")
        else Ui.tr("Mudar para ", "Switch to ") + LivePlaylists.nameOf(this, id) + "?").setMessage(what)
            .setIcons(*icons.toTypedArray()).setItems(labels.toTypedArray(), DialogInterface.OnClickListener { d, w -> acts[w].run() }).show()
    }

    private fun switchNow(id: String, before: Runnable?) {
        if (XmltvStore.running()) {
            view.notices.flash(Ui.tr("Espere o guia completo terminar de atualizar", "Wait for the full guide to finish updating"))
            return
        }
        before?.run()
        releasePlayer()
        LivePlaylists.switchTo(this, id)
        playlistChanged(true)
        view.notices.flash(Ui.tr("Usando ", "Using ") + LivePlaylists.nameOf(this, id))
    }

    /** The playlists in a list (hold OK on Home in the menu). */
    fun quickSwitch() {
        val all = LivePlaylists.all(this)
        val names = arrayOfNulls<String>(all.size)
        var now = 0
        for (i in names.indices) {
            names[i] = all[i].name()
            if (all[i].id!!.equals(LivePlaylists.active(this))) now = i
        }
        LiveSheet.menu(this).setTitle(Ui.tr("Listas", "Playlists")).setSingleChoiceItems(names, now, DialogInterface.OnClickListener { d, w ->
            d.dismiss()
            switchPlaylist(all[w].id!!)
        }).show()
    }

    /** The sign-in screen for another account (Back there goes back to this one). */
    fun addPlaylist() {
        if (XmltvStore.running()) {
            view.notices.flash(Ui.tr("Espere o guia completo terminar de atualizar", "Wait for the full guide to finish updating"))
            return
        }
        leavePlaylist(null, Runnable {
            if (XmltvStore.running()) {      // begun while it was asked
                view.notices.flash(Ui.tr("Espere o guia completo terminar de atualizar", "Wait for the full guide to finish updating"))
                return@Runnable
            }
            releasePlayer()
            LivePlaylists.startAdding(this)
            playlistChanged(false)
        })
    }

    /** Back on the sign-in screen while adding one: the one before. False when there's none. */
    fun cancelAdding(): Boolean {
        if (!LivePlaylists.cancelAdding(this)) return false
        playlistChanged(true)
        return true
    }

    /** Another account's files are in place: everything about the last one forgotten, its channels loaded. */
    private fun playlistChanged(load: Boolean) {
        releasePlayer()
        unlocked = false
        lineup = null
        previous = null
        playing = previous
        catchup = null
        loading = false
        loadRun++
        createPlayer()
        view.guideShows.guideReplaced()
        view.closeMenu()
        if (load && Xtream.signedIn(this)) {
            if (view.mode == LiveView.WATCH) view.opening.beginList()
            load()
        } else view.showSignIn()
    }

    /** The saved channels right away (starting the last channel), then a fresh list when it's old. */
    private fun load() {
        if (loading) return
        loading = true
        val run = loadRun
        view.setStatus(view.loadingWords())
        val app = applicationContext
        // What the provider has on demand, once a day: well after the channel's on and the guide's in.
        main.postDelayed({ Thread({ VodCatalog.refresh(app) }, "on-demand").start() }, 40_000)
        // Opened plainly (on the last channel, nothing else asked for): its stream can be opened while the list is made
        // ready, as the provider takes a second or two to answer.
        val plain = !earlyAsked && playing == null && askChannel < 0 && askResume < 0 && askRecording == null && askSearch == null && !askGuide &&
            askDigit < 0 && askPlaylist == null && askSettings == -2
        val task = preparedTask
        preparedTask = null
        io.execute {
            // The list as last shown: on screen now, checked against the list prepared afresh a few seconds on (not
            // against the opening's own work, on a TV with few cores).
            val shownBefore = try { task?.get() } catch (e: Exception) { null }
            if (shownBefore != null) {
                main.post {
                    if (run != loadRun || isFinishing || isDestroyed) return@post
                    if (lineup == null) {
                        preparedShown = true
                        show(shownBefore)
                    }
                    main.postDelayed({ if (run == loadRun) io.execute { loadRest(app, run, false) } }, PREPARED_CHECK_MS)
                }
                return@execute
            }
            loadRest(app, run, plain)
        }
    }

    /** What the list as last shown waits before it's checked (load). */
    private val PREPARED_CHECK_MS = 4_000L

    /** The future reading the list as last shown (onCreate), for load(); null once taken. */
    private var preparedTask: java.util.concurrent.FutureTask<Xtream.Lineup?>? = null

    /**
     * The saved list, made ready and shown (or, the list as last shown being on screen, kept when it's the same), then
     * the provider's when the saved one is old. `plain`: the last channel's stream may be opened meanwhile. On io.
     */
    private fun loadRest(app: Context, run: Int, plain: Boolean) {
        val saved = Xtream.saved(app)
        if (plain && saved != null && run == loadRun) {
            val got = earlyStream(saved)
            if (got != null) main.post { keepEarly(got.first, got.second, run) }
        }
        if (saved != null) {
            val ready = prepare(saved)
            // The list shown already from last time (readPrepared) stays when it's this one; else this one, and kept.
            val print = LiveLineupFile.print(ready)
            val keep = if (print != preparedPrint) snapshot(ready) else null      // before the screen adds its own rows to it
            main.post {
                if (run != loadRun) return@post
                if (preparedShown && preparedPrint == print) AppLog.w("live: the list as last shown still holds")
                else show(ready)
                preparedShown = false
            }
            if (keep != null) keepPrepared(app, keep)
        }
        // An empty list is never recent enough: the provider is asked again each time Live TV opens.
        if (saved != null && !saved.every().isEmpty() && System.currentTimeMillis() - saved.at < Xtream.LIST_EVERY && saved.version >= Xtream.LIST_VERSION) {
            if (run == loadRun) loading = false
            return
        }
        try {
            val fresh = prepare(Xtream.fetch(app))
            main.post { if (run == loadRun) show(fresh) }
        } catch (e: Exception) {
            val message = if (e.message == null) e.toString() else e.message!!
            AppLog.w("live: list: $message")
            if (saved == null) main.post { if (run == loadRun) view.setStatus(message) }
        } finally {
            if (run == loadRun) loading = false
        }
    }

    /** The print (LiveLineupFile.print) of the list read from last time; 0: none. And whether it's the one shown now. */
    @Volatile private var preparedPrint = 0L
    private var preparedShown = false

    /**
     * Live TV's list as it last showed it, shown as it opens, before the list is read and prepared (a third of a second
     * and more): for the same list, favorites and profile. load() prepares it all the same and puts its own in place
     * when anything differs (an edit, a group, a logo). Background thread.
     */
    private fun readPrepared(app: Context): Xtream.Lineup? {
        try {
            if (!Xtream.signedIn(app)) return null
            val key = Xtream.preparedKey(app)
            if (key.isEmpty()) return null
            val l = LiveLineupFile.read(LiveLineupFile.preparedFile(Xtream.listFile(app)), key) ?: return null
            if (l.every().isEmpty()) return null
            preparedPrint = LiveLineupFile.print(l)
            return l
        } catch (e: RuntimeException) {
            AppLog.w("live: list as last shown: $e")
            return null
        }
    }

    /** A copy of `l` as prepared, to keep: the screen adds its own rows (History, Smart channels) to the one it shows. */
    private fun snapshot(l: Xtream.Lineup): Xtream.Lineup {
        val c = Xtream.copyOf(l)
        c.countries = l.countries
        return c
    }

    /** `l` (a snapshot of the list just prepared) kept as the list shown, for next time (readPrepared). Its own thread. */
    private fun keepPrepared(app: Context, l: Xtream.Lineup) {
        Thread({
            val key = Xtream.preparedKey(app)
            if (key.isNotEmpty()) LiveLineupFile.write(LiveLineupFile.preparedFile(Xtream.listFile(app)), key, l)
        }, "list-keep").start()
    }

    /** The last channel's stream opened as Live TV opens (through the TV's buffer), and its address; null: none. */
    private var early: LiveTimeshift? = null
    private var earlyUrl: String? = null

    /**
     * The last channel's stream, opened before its list is ready: Rewind any channel on, nothing that would stop it
     * playing at once (a PIN, a Kids profile's limits, a recording using the account's streams, the small window's
     * channel). Its source is the likeliest one; play() takes it only if it asks for the same address. Background thread.
     */
    private fun earlyStream(l: Xtream.Lineup): Pair<LiveTimeshift, String>? {
        try {
            if (!LiveOptions.rewindAny(this) || LiveProfiles.kids(this) || lockAge() > 0 || familyApplies()) return null
            if (LiveStreams.recording(this).isNotEmpty() || LiveHome.nextChannelPending(this)) return null
            val ch = l.find(prefs().getInt("channel", -1)) ?: return null
            if (ch.smart || LiveOptions.isLocked(this, ch.category)) return null
            val sources = ch.sources
            if (sources != null) for (s in sources) if (LiveOptions.isLocked(this, s.category)) return null
            val src = if (sources == null) ch else {
                val chosen = LiveMerge.preferred(this, ch)
                sources.firstOrNull { it.id == chosen } ?: LiveMerge.pick(this, ch, false, HashSet()) ?: ch
            }
            val url = Xtream.streamUrl(this, src, "ts")
            return LiveTimeshift(this, src, LiveTimeshift.ROLLING_MS) to url
        } catch (e: RuntimeException) {
            AppLog.w("live: early stream: $e")
            return null
        }
    }

    /** The stream opened early, kept for play() a few seconds; not taken by then (another channel, a PIN asked), closed. */
    private fun keepEarly(sh: LiveTimeshift, url: String, run: Int) {
        if (run != loadRun || playing != null || away || isFinishing || isDestroyed) {
            sh.stop()
            return
        }
        dropEarly()
        early = sh
        earlyUrl = url
        main.postDelayed({ if (early === sh) dropEarly() }, 10_000)
    }

    /** The early stream was asked for as Live TV opened (from the last one played): load() doesn't ask again. */
    private var earlyAsked = false

    /** Opened with nothing asked of it (no channel, guide, search, recording, catch-up, playlist or settings). */
    private fun plainIntent(i: Intent?): Boolean {
        if (i == null) return true
        for (k in arrayOf(EXTRA_CHANNEL, EXTRA_GUIDE, EXTRA_DIGIT, EXTRA_SEARCH, EXTRA_RESUME_CHANNEL, EXTRA_RECORDING, EXTRA_PLAYLIST, EXTRA_SETTINGS))
            if (i.hasExtra(k)) return false
        return true
    }

    /**
     * The stream last played (kept as it started: its source's id, address and group, and the channel it was for), opened
     * as Live TV opens, before the list is read, when the last channel is still that one and earlyStream's rules hold.
     */
    private fun earlyFromLast() {
        val p = prefs()
        val forId = p.getInt("earlyFor", -1)
        if (forId < 0 || forId != p.getInt("channel", -2)) return
        val src = Xtream.Channel()
        src.id = p.getInt("earlyId", -1)
        src.url = p.getString("earlyUrl", "") ?: ""
        src.category = p.getString("earlyCat", null)
        if (src.id < 0 || LiveKeep.has()) return      // kept playing: taken on as it is
        earlyAsked = true
        val app = applicationContext
        Thread({
            try {
                if (!Xtream.signedIn(app) || !LiveOptions.rewindAny(app) || LiveProfiles.kids(app) || lockAge() > 0 || familyApplies()) return@Thread
                if (LiveStreams.recording(app).isNotEmpty() || LiveHome.nextChannelPending(app) || LiveOptions.isLocked(app, src.category)) return@Thread
                val url = Xtream.streamUrl(app, src, "ts")
                val sh = LiveTimeshift(app, src, LiveTimeshift.ROLLING_MS)
                main.post { keepEarly(sh, url, 0) }
            } catch (e: RuntimeException) {
                AppLog.w("live: early stream: $e")
            }
        }, "early-stream").start()
    }

    private fun dropEarly() {
        early?.stop()
        early = null
        earlyUrl = null
    }

    /**
     * A list read from the provider or the TV made ready to show, on the background thread (tens of thousands of
     * channels: on the screen's thread it froze Live TV): the edits and groups made by hand, the guide matched by name,
     * the logos, a Kids profile's channels.
     */
    private fun prepare(l0: Xtream.Lineup): Xtream.Lineup {
        var l = l0
        LiveChannelEdits.apply(this, l)        // names and numbers changed by hand
        LiveGroups.apply(this, l)              // the groups made by hand
        XmltvStore.matchNames(this, l)         // channels with no guide, by exactly their name
        if (LiveOptions.hideNoGuide(this)) LiveGroups.onlyGuided(l, XmltvStore.guided(this))
        applyLogos(l)
        if (LiveProfiles.kids(this)) l = LiveProfiles.kidsOnly(this, l)     // a Kids profile: the children's channels only
        LiveJoin.warm(l.categories)
        if (l.countries == null) l.countries = LiveCountry.categories(l)      // the list's country tags (a fifth of a second on the screen's thread)
        return l
    }

    private fun show(l: Xtream.Lineup) {
        if (!followSynced) {        // what's followed, once as Live TV opens (then the alarm's every few hours)
            followSynced = true
            val app = applicationContext
            io.execute { LiveFollow.sync(app); LiveTell.sync(app) }
            io.execute {      // the subscription: asked again, and a word when it ends soon (once a day)
                val a = Xtream.account(app)
                if (a != null) main.post { view.notices.subscriptionEnding(a) }
            }
        }
        val again = lineup != null
        lineup = l
        run {
            val count = l.every().size
            Thread({ LivePlaylists.seen(applicationContext, count) }, "playlist-seen").start()
        }
        val p = prefs()
        var last = p.getInt("channel", -1)
        // The small window on the home screen changed channel since: that one (and from now on).
        val fromMini = LiveHome.takeNextChannel(this)
        if (fromMini >= 0 && l.find(fromMini) != null) {
            last = fromMini
            p.edit().putInt("channel", fromMini).apply()
        }
        val category = p.getString("category", "")
        view.setLineup(l, category, again)
        // Whether the guide is due: read off the screen's thread (it waits for the guide's database), fetched from it.
        run {
            val app = applicationContext
            Thread({ if (XmltvStore.due(app)) main.post { updateGuide(false) } }, "guide-due").start()
        }
        if (l.every().isEmpty()) {
            view.setStatus(Ui.tr("O provedor não tem canais ao vivo nesta conta.", "The provider has no live channels on this account."))
            return
        }
        view.setStatus("")
        var recorded = 0
        val some = StringBuilder()
        for (ch in l.all()) {
            if (ch.archive <= 0) continue
            if (recorded++ < 5) some.append(if (some.length == 0) "" else ", ").append(ch.num).append(' ').append(ch.name)
        }
        AppLog.w("live: " + l.all().size + " channels, " + recorded + " with catch-up" + (if (recorded > 0) " ($some)" else ""))
        if (madeAt != 0L) {
            AppLog.w("live: channels shown " + (SystemClock.uptimeMillis() - madeAt) + " ms after opening")
            madeAt = 0L
        }
        if (playing != null) {      // a refresh while watching: keep going (as the channel in the new list)
            val now = l.find(playing!!.id)
            if (now != null) {
                playing = now
                asked()
                return
            }
            // Not in this list any more (a Kids profile on): it stops, and the start goes as on opening.
            endShift()
            if (player != null) player!!.stop()
            playing = null
            catchup = null
        }
        // (A channel the provider no longer has, from an old card: the last one watched instead, and asked() says so.)
        if (askPlaylist == null && (askChannel >= 0 && find(askChannel) != null || askResume >= 0 && find(askResume) != null)) {
            asked()
            return
        }
        val start = find(last)
        if (start == null) {
            view.guidePage.openGuide()   // first time: pick a channel
        } else {
            val plain = !askGuide && askDigit < 0 && askSearch == null
            play(start)
            asked()
            if (plain && !profileAsked && LiveOptions.askProfile(this) && LiveProfiles.all(this).size > 1) view.openProfiles()
            profileAsked = true
        }
    }

    /**
     * Each channel's logo from the source Live TV › Settings › Channel logos names, the others filling in what it
     * doesn't have. The public database's come a moment later (it may be fetched first), then the screen redraws.
     */
    fun applyLogos(l: Xtream.Lineup?) {
        if (l == null) return
        val setting = LiveOptions.logoSource(this)
        val picks: Map<Int, Int> = HashMap(LiveLogoChoice.picks(this))
        val seen: MutableSet<Xtream.Channel> = Collections.newSetFromMap(IdentityHashMap())
        val all: MutableList<Xtream.Channel> = ArrayList()
        for (cg in l.categories) for (ch in cg.channels) if (seen.add(ch)) all.add(ch)
        val guide: Map<String, String> = if (LiveOptions.fullGuide(this)) XmltvStore.logos(this) else HashMap()
        var anyPublic = setting == LiveOptions.LOGOS_PUBLIC
        for (ch in all) {
            if (ch.providerLogo == null) ch.providerLogo = if (ch.logo == null) "" else ch.logo
            val source = sourceOf(ch, setting, picks)
            if (source == LiveOptions.LOGOS_PUBLIC) anyPublic = true
            val fromGuide = if (ch.epg == null || ch.epg!!.isEmpty()) null else guide[ch.epg!!.lowercase(Locale.ROOT)]
            val own = if (ch.providerLogo!!.isEmpty()) null else ch.providerLogo
            val chosen = if (source == LiveOptions.LOGOS_GUIDE) first(fromGuide, own) else first(own, fromGuide)
            ch.logo = chosen ?: ""
        }
        val app = applicationContext
        if (!anyPublic) {
            saveShown(app, all)
            return
        }
        // What the last look-up matched, at once: the public logos are there as Live TV opens, and the database (14 MB)
        // is read again only for a channel not matched yet (new, renamed) or when the database itself is new.
        val saved = LivePublicLogos.matches(app)
        val fresh = saved.indexAt != 0L && saved.indexAt == LivePublicLogos.indexAt(app) && !LivePublicLogos.due(app)
        // The same channels as last time (names, groups, guide ids): every match holds, applied by id at once. Working
        // out each channel's country for its signature took seconds for 16,000 channels, every time Live TV opened.
        val print = logoPrint(all, setting, picks)
        if (fresh && saved.print == print) {
            for (ch in all) {
                if (sourceOf(ch, setting, picks) != LiveOptions.LOGOS_PUBLIC) continue
                val m = saved.byId[ch.id]
                if (m != null && !m[1].isEmpty()) ch.logo = m[1]
            }
            AppLog.w("live: public logos from the last look-up (same channels)")
            saveShown(app, all)
            return
        }
        // Other channels than last time (the provider's list changed): the last look-up's logos by id at once, then each
        // checked on a thread of its own, and looked up again where it changed. Checking every channel's signature here
        // held the channels and the guide up by two seconds or more.
        val before: MutableMap<Xtream.Channel, String?> = IdentityHashMap()
        for (ch in all) {
            if (sourceOf(ch, setting, picks) != LiveOptions.LOGOS_PUBLIC) continue
            before[ch] = ch.logo
            val m = saved.byId[ch.id]
            if (m != null && !m[1].isEmpty()) ch.logo = m[1]
        }
        // Read here, not on the thread: by then the list may be on screen, which adds its own rows to the categories (Live
        // TV closed with a ConcurrentModificationException, each time it opened after the provider's list changed).
        val categoryCountry = l.countries ?: LiveCountry.categories(l).also { l.countries = it }
        Thread({
            var complete = fresh
            if (complete) for (ch in before.keys) {
                val m = saved.byId[ch.id]
                if (m == null || m[0] != LivePublicLogos.signature(ch.name, LiveCountry.of(ch, categoryCountry), ch.epg)) {
                    complete = false
                    break
                }
            }
            if (complete) {
                AppLog.w("live: public logos from the last look-up")
                // Next time, straight from the fingerprint.
                LivePublicLogos.saveMatches(app, saved.indexAt, saved.byId, print)
                main.post { saveShown(app, all) }
                return@Thread
            }
            // The first time fetches the database.
            val idx = LivePublicLogos.index(app) ?: return@Thread
            val found: MutableMap<Xtream.Channel, String> = IdentityHashMap()
            val matches: MutableMap<Int, Array<String>> = HashMap()
            for (ch in before.keys) {
                val name = LiveCountry.splitCached(ch.name, false).name
                val country = LiveCountry.of(ch, categoryCountry)
                val url = LivePublicLogos.find(idx.byName, if (name.isEmpty()) ch.name else name, country, ch.epg)
                if (url != null) found[ch] = url
                matches[ch.id] = arrayOf(LivePublicLogos.signature(ch.name, country, ch.epg), url ?: "")
            }
            LivePublicLogos.saveMatches(app, LivePublicLogos.indexAt(app), matches, print)
            AppLog.w("live: public logos for " + found.size + " of " + all.size + " channels")
            main.post {
                // The setting or a pick changed meanwhile: that applyLogos does it.
                if (LiveOptions.logoSource(this) != setting || picks != LiveLogoChoice.picks(this)) return@post
                // A channel with no public logo now goes back to the one it had (not the last look-up's).
                for ((ch, was) in before) {
                    ch.logo = found[ch] ?: was
                    // The list shown is another copy (as last shown, it still held): the same logos on it.
                    val shown = lineup
                    if (shown != null && shown !== l) shown.find(ch.id)?.let { if (it.id == ch.id) it.logo = ch.logo }
                }
                view.invalidate()
                saveShown(app, all)
            }
        }, "live-public-logos").start()
    }

    /** The logos that aren't the provider's, for the home screen's cards (in the background). */
    private fun saveShown(app: Context, all: List<Xtream.Channel>) {
        val shown: MutableMap<Int, String?> = HashMap()
        for (ch in all) {
            if (ch.logo != null && !ch.logo!!.isEmpty() && ch.logo != ch.providerLogo) shown[ch.id] = ch.logo
        }
        io.execute { LiveLogoChoice.saveShown(app, shown) }
    }

    /** Channel logos' source changed (Settings): the list's logos again from it. */
    fun logoSourceChanged() {
        applyLogos(lineup)
        view.invalidate()
    }

    private fun find(id: Int): Xtream.Channel? {
        return if (lineup == null) null else lineup!!.find(id)
    }

    /** Merging changed (on, off, a channel kept apart or merged again): the saved list again, merged anew. */
    fun relist() {
        val app = applicationContext
        val run = loadRun
        io.execute {
            val saved = Xtream.saved(app) ?: return@execute
            val l = prepare(saved)
            if (run != loadRun) return@execute       // another playlist since
            val keep = snapshot(l)
            main.post { if (run == loadRun && !isDestroyed) show(l) }
            keepPrepared(app, keep)
        }
    }

    /** The list again with the edits made by hand; `guide`: and the full guide fetched again (a guide ID it has no listings for). */
    fun relistAndGuide(guide: Boolean) {
        val app = applicationContext
        val run = loadRun
        io.execute {
            val saved = Xtream.saved(app)
            val l = if (saved == null) null else prepare(saved)
            if (run != loadRun) return@execute       // another playlist since
            if (l != null) keepPrepared(app, snapshot(l))
            if (l != null) main.post {
                if (run != loadRun || isDestroyed) return@post
                show(l)
                view.guideShows.guideReplaced()       // the shows kept per channel were its old guide's: read again
                if (guide && !XmltvStore.running()) updateGuide(true)
            }
        }
    }

    /** What the home screen asked for: a favorite channel (its row), the guide (the Guide button), a channel number. */
    private fun asked() {
        if (lineup == null) return
        val other = askPlaylist
        askPlaylist = null
        if (other != null && other != LivePlaylists.active(this)) {
            val resume = askResume      // once that playlist's channels are there; not at all when it isn't switched to
            askResume = -1
            if (LivePlaylists.all(this).none { it.id == other }) channelGone()      // removed since
            else main.post { switchPlaylist(other, Runnable { askResume = resume }) }
            return
        }
        if (askChannel >= 0) {
            val ch = find(askChannel)
            askChannel = -1
            if (ch != null) {
                // From the home screen's favorites row: in Favorites; from the TV's channel list, as it is.
                if (Xtream.isFavorite(lineup, ch.id)) view.useCategory(Xtream.FAVORITES)
                view.toVideo()
                if (playing == null || playing!!.id != ch.id) play(ch)
            } else {
                channelGone()
            }
        }
        if (askGuide) {
            askGuide = false
            view.guidePage.openGuide()
        }
        if (askDigit >= 0) {
            view.typeDigit(askDigit)
            askDigit = -1
        }
        if (askSearch != null) {
            if (!view.voiceAsk.voiceCommand(askSearch)) view.searchFor(askSearch)       // "what's on tonight?" from Google's voice
            askSearch = null
        }
        if (askSettings >= -1) {     // Glassio's Settings › Live TV
            val s = askSettings
            askSettings = -2
            view.openSettingsFromHome(s, askSettingsRow)
            askSettingsRow = -1
        }
        if (askRecording != null) {      // the home screen's Continue Watching: a recording
            val r = LiveRecordings.find(this, askRecording)
            askRecording = null
            if (r != null && !r.file!!.isEmpty() && File(r.file).exists()) {
                view.toVideo()
                playRecording(r)
            }
        }
        if (askResume >= 0) {      // Continue Watching: the program, where it was
            val ch = find(askResume)
            askResume = -1
            if (ch != null && resumeProgram != null && resumeProgram!!.end > resumeProgram!!.start) {
                view.toVideo()
                playCatchup(ch, resumeProgram!!, resumeFrom)
            } else if (ch == null) {
                channelGone()
            }
        }
    }

    private fun channelGone() {
        view.notices.flash(Ui.tr("Esse canal não está mais na lista", "That channel isn't in the list any more"))
    }

    private fun readIntent(intent: Intent?) {
        askChannel = if (intent == null) -1 else intent.getIntExtra(EXTRA_CHANNEL, -1)
        askGuide = intent != null && intent.getBooleanExtra(EXTRA_GUIDE, false)
        askDigit = if (intent == null) -1 else intent.getIntExtra(EXTRA_DIGIT, -1)
        askSearch = if (intent == null) null else intent.getStringExtra(EXTRA_SEARCH)
        askResume = if (intent == null) -1 else intent.getIntExtra(EXTRA_RESUME_CHANNEL, -1)
        askRecording = if (intent == null) null else intent.getStringExtra(EXTRA_RECORDING)
        askPlaylist = if (intent == null) null else intent.getStringExtra(EXTRA_PLAYLIST)
        askSettings = if (intent == null) -2 else intent.getIntExtra(EXTRA_SETTINGS, -2)
        askSettingsRow = if (intent == null) -1 else intent.getIntExtra(EXTRA_SETTINGS_ROW, -1)
        if (askResume >= 0) {
            val rp = Xtream.Program()
            resumeProgram = rp
            rp.start = intent!!.getLongExtra(EXTRA_RESUME_START, 0)
            rp.end = intent.getLongExtra(EXTRA_RESUME_END, 0)
            val t = intent.getStringExtra(EXTRA_RESUME_TITLE)
            rp.title = t ?: ""
            resumeFrom = intent.getLongExtra(EXTRA_RESUME_AT, 0)
        }
    }


    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        justAsked = intent
        if (remaking) {      // being made again with changed settings: the one made next does what's asked
            askedAgain = intent
            return
        }
        // Left with the Home button in a setting opened from Glassio's Settings, and now Live TV itself is asked for: its
        // channel (it came back on that setting, the channel playing behind it).
        if (view.settingsFromHome() && intent.getIntExtra(EXTRA_SETTINGS, -2) == -2) {
            view.leaveSettings()
            val ch = playing ?: find(prefs().getInt("channel", -1))
            if (ch != null) {
                view.toVideo()
                if (playing == null) play(ch)
            }
        }
        val channel = intent.getIntExtra(EXTRA_CHANNEL, -1)
        readIntent(intent)
        asked()
        if (channel >= 0 && playing?.id == channel && view.mode == LiveView.WATCH && lockAge() <= 0 && !familyApplies() && !locked(playing!!) && view.opening.loading())
            intent.getStringExtra(EXTRA_SHOWN)?.let { view.opening.take(it) }
    }

    // MARK: - Playing

    /** Tunes to `ch` live (remembered for next time). */
    fun play(ch: Xtream.Channel) {
        if (ch.smart) {      // a rule's row: the real channel that has what's on it now
            view.tuneSmart(ch)
            return
        }
        if (!copying) copiesTried.clear()
        if (familyBlocks(Runnable { play(ch) })) return
        if (waitsForRating(ch)) return
        if (locked(ch) || ratedLocked(onNowOf(ch))) {
            view.askPin({ unlocked = true; play(ch) }, { if (playing == null) view.guidePage.openGuide() })
            return
        }
        if (streamsFull(ch, Runnable { play(ch) })) return
        endShift()
        leftCatchup()
        if (playing != null && playing!!.id != ch.id) previous = playing
        if (playing == null || playing!!.id != ch.id) chosenSource = LiveMerge.preferred(this, ch)     // the version picked last time
        if (playing == null || playing!!.id != ch.id) rollingFailed = false     // another channel: through the buffer again
        playing = ch
        tuneAt = SystemClock.uptimeMillis()
        sayWatching(ch)
        catchup = null
        recordingFile = null
        source = null
        failed.clear()
        reconnects = 0
        waited = false
        triedOther = waited
        format = chosenFormat()
        view.followGroup(ch)       // its own group from now on (the guide, the list, channel up / down)
        prefs().edit().putInt("channel", ch.id).putString("category", view.categoryId()).apply()
        val app = applicationContext
        LiveSave.run { Xtream.watched(app, ch) }     // the home screen's On now row
        com.glasslauncher.tv.data.HaEvents.playing(this, "live", ch.name!!)     // Home Assistant: a channel on
        start(ch)
        view.showBanner(ch)
    }

    /** What this channel was last left on: its own audio and subtitle languages, else the ones for every channel. */
    private fun channelTracks(ch: Xtream.Channel) {
        val audio = LiveOptions.channelAudio(this, ch.id)
        val text = LiveOptions.channelText(this, ch.id)
        val p = player!!.trackSelectionParameters.buildUpon()
        val keep = LiveOptions.keepChannelTracks(this)
        p.setPreferredAudioLanguage(LiveOptions.channelLanguage(keep, audio, audioPref()))
        val own = LiveOptions.channelLanguage(keep, text, null)
        if (own != null) p.setPreferredTextLanguage(own)
        player!!.trackSelectionParameters = p.build()
    }

    /** What the stream is, for Stream info: picture, sound, speed and buffer, a line each. */
    fun streamInfo(): String {
        val pl = player ?: return ""
        val b = StringBuilder()
        val v = pl.videoFormat
        val a = pl.audioFormat
        if (v != null) {
            b.append(Ui.tr("Imagem", "Picture")).append(": ").append(v.width).append(" × ").append(v.height)
            val fps = if (v.frameRate > 0) v.frameRate else frameRate.measured
            if (fps > 0) b.append("  ·  ").append(Math.round(fps)).append(" fps")
            if (v.sampleMimeType != null) b.append("  ·  ").append(v.sampleMimeType!!.substring(v.sampleMimeType!!.indexOf('/') + 1).uppercase(Locale.ROOT))
        }
        if (a != null) {
            if (b.length > 0) b.append('\n')
            b.append(Ui.tr("Áudio", "Audio")).append(": ")
            if (a.sampleMimeType != null) b.append(a.sampleMimeType!!.substring(a.sampleMimeType!!.indexOf('/') + 1).uppercase(Locale.ROOT))
            if (a.channelCount > 0) b.append("  ·  ").append(a.channelCount).append(Ui.tr(" canais", " channels"))
            if (a.language != null && !a.language!!.isEmpty() && a.language != "und") b.append("  ·  ").append(a.language)
        }
        if (b.length > 0) b.append('\n')
        if (lastKbps > 0) b.append(Ui.tr("Velocidade", "Speed")).append(": ").append(String.format(Locale.ROOT, "%.1f", lastKbps / 1000f)).append(" Mb/s  ·  ")
        b.append(Ui.tr("Reserva", "Buffer")).append(": ").append(pl.totalBufferedDuration / 1000).append(" s")
        b.append('\n').append(Ui.tr("Formato", "Format")).append(": ").append(format)
        return b.toString()
    }

    @Volatile
    private var lastKbps = 0

    /** How fast the stream's arriving now, kbps (0: not known). */
    fun kbps(): Int {
        val s = shift ?: return lastKbps
        // Through the recorder (Rewind any channel) the player only reads a file: the recorder's bytes are the stream's.
        val now = SystemClock.elapsedRealtime()
        val bytes = s.received()
        val ms = now - shiftSpeedAt
        if (s !== shiftSpeedOf || bytes < shiftSpeedBytes) {
            shiftSpeedOf = s
            shiftSpeedAt = now
            shiftSpeedBytes = bytes
            shiftKbps = 0
        } else if (ms >= 1000) {
            shiftKbps = ((bytes - shiftSpeedBytes) * 8 / ms).toInt()
            shiftSpeedAt = now
            shiftSpeedBytes = bytes
        }
        return shiftKbps
    }

    private var shiftSpeedOf: LiveTimeshift? = null
    private var shiftSpeedAt: Long = 0
    private var shiftSpeedBytes: Long = 0
    private var shiftKbps = 0

    /** How much is held in reserve, ms. */
    fun bufferedMs(): Long {
        return if (player == null) 0 else player!!.totalBufferedDuration
    }

    private var streamClosedAt: Long = 0
    private var startId = 0

    // MARK: - The account's streams (LiveStreams)

    /** Gone ahead with, after asking. */
    private var streamPass = false

    /** Whether a stream from the provider plays (not a recording's file). */
    fun streaming(): Boolean {
        return player != null && playing != null && recordingFile == null &&
            (shift != null || player!!.playbackState != Player.STATE_IDLE || startWaits == startId)
    }

    /** The start (its startId) waiting for the stream before it to be let go; 0: none. */
    private var startWaits = 0

    /**
     * Every stream records: asked what to do (true), and `go` once there's one. A channel that's being recorded (`ch`)
     * plays from its recording instead.
     */
    private fun streamsFull(ch: Xtream.Channel?, go: Runnable): Boolean {
        if (streamPass) {
            streamPass = false
            return false
        }
        val how = LiveOptions.streamLimit(this)
        val max = if (how == LiveOptions.LIMIT_OFF) 0 else Xtream.knownMax(this)
        if (max <= 0) return false
        val recs = LiveStreams.recording(this)
        if (!LiveStreams.over(recs.size, 1, max)) return false
        if (how == LiveOptions.LIMIT_TELLS) {
            view.notices.flash(Ui.tr("Nenhum canal livre: uma gravação pode ser cortada", "No stream to spare: a recording may be cut off"))
            return false
        }
        if (ch != null) for (r in recs) {
            if (r.ch!!.id != ch.id || r.fetch) continue
            view.notices.flash(Ui.tr("Da gravação", "From its recording"))
            playRecording(r, Math.max(0, System.currentTimeMillis() - r.start - 12_000))
            return true
        }
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        labels.add(Ui.tr("Ver uma gravação", "Watch a recording"))
        icons.add("play")
        for (r in recs) {
            labels.add(Ui.tr("Parar ", "Stop ") + LiveStreams.name(r))
            icons.add("stop")
        }
        labels.add(Ui.tr("Cancelar", "Cancel"))
        icons.add("close")
        LiveSheet.menu(this)
            .setTitle(if (max == 1) Ui.tr("O seu canal está gravando", "Your one stream is recording") else Ui.tr("Todos os canais estão gravando", "All your streams are recording"))
            .setMessage(LiveStreams.allows(max) + ".  " + LiveStreams.uses(recs, null))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), DialogInterface.OnClickListener { d, which ->
                if (which == 0) {
                    view.openRecordings()
                } else if (which <= recs.size) {
                    RecordService.stop(this, recs[which - 1].id)
                    view.notices.flash(Ui.tr("Gravação parada", "Recording stopped"))
                    main.postDelayed({
                        streamPass = true
                        go.run()
                        streamPass = false
                    }, streamGapMs)
                } else if (playing == null) {
                    view.guidePage.openGuide()
                }
            })
            .setOnCancelListener(DialogInterface.OnCancelListener { d -> if (playing == null) view.guidePage.openGuide() })
            .show()
        return true
    }

    /** Records `it` from now; with no stream to spare, asked first what gives way. */
    fun recordNow(it: LiveSchedule.Item) {
        val how = LiveOptions.streamLimit(this)
        val max = if (how == LiveOptions.LIMIT_OFF) 0 else Xtream.knownMax(this)
        val recs = LiveStreams.recording(this)
        val watching = streaming()
        if (how != LiveOptions.LIMIT_ASKS || !LiveStreams.over(recs.size + 1, if (watching) 1 else 0, max)) {
            RecordService.start(this, it)
            view.notices.flash(if (how == LiveOptions.LIMIT_TELLS && LiveStreams.over(recs.size + 1, if (watching) 1 else 0, max))
                Ui.tr("Nenhum canal livre: uma gravação pode ser cortada", "No stream to spare: a recording may be cut off")
            else Ui.tr("Gravando até ", "Recording until ") + Ui.time(it.end))
            return
        }
        val fits = recs.size + 1 <= max
        val same = watching && playing!!.id == it.ch!!.id
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        if (fits) {
            labels.add(if (same) Ui.tr("Gravar e ver da gravação", "Record and watch from it") else Ui.tr("Gravar e ver esse", "Record and watch that"))
            icons.add("record")
        }
        for (r in recs) {
            labels.add(Ui.tr("Parar ", "Stop ") + LiveStreams.name(r))
            icons.add("stop")
        }
        labels.add(Ui.tr("Cancelar", "Cancel"))
        icons.add("close")
        val first = if (fits) 1 else 0
        LiveSheet.menu(this)
            .setTitle(LiveStreams.allows(max))
            .setMessage(LiveStreams.uses(recs, if (watching) playing!!.name else null) + ".  " +
                Ui.tr("Mais um seria cortado: ", "One more would be cut off: ") + (if (it.title.isEmpty()) it.ch!!.name else it.title))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), DialogInterface.OnClickListener { d, which ->
                if (fits && which == 0) {
                    recordAndWatch(it)
                } else if (which - first < recs.size) {
                    RecordService.stop(this, recs[which - first].id)
                    main.postDelayed({ RecordService.start(this, it) }, streamGapMs)
                    view.notices.flash(Ui.tr("Gravando até ", "Recording until ") + Ui.time(it.end))
                }
            })
            .show()
    }

    /** The list's own channel for one kept with a recording (its catch-up may have come since), else that one. */
    fun channelOf(ch: Xtream.Channel): Xtream.Channel {
        val now = find(ch.id)
        return now ?: ch
    }

    /** How many days of catch-up `ch` has now, in any of its versions. */
    fun archiveOf(ch: Xtream.Channel): Int {
        val now = channelOf(ch)
        var days = now.archive
        if (now.sources != null) for (s in now.sources) days = Math.max(days, s.archive)
        return days
    }

    /** The stream let go, the recording started on it, and played from the recording once there's some of it. */
    private fun recordAndWatch(it: LiveSchedule.Item) {
        letStreamGo()
        val mine = startId
        view.notices.flash(Ui.tr("Gravando até ", "Recording until ") + Ui.time(it.end))
        main.postDelayed({
            RecordService.start(this, it)
            watchFrom(LiveRecordings.idOf(it.ch!!.id, it.start), mine, 0)
        }, streamGapMs)
    }

    private fun letStreamGo() {
        startId++
        streamClosedAt = SystemClock.uptimeMillis()
        endShift()
        if (player != null) player!!.stop()
        view.setStatus("")
        view.setBuffering(true)
        view.tuning()
    }

    /** Recording `id` played as soon as it has a few seconds (unless something else was put on meanwhile). */
    private fun watchFrom(id: String, mine: Int, tries: Int) {
        main.postDelayed({
            if (mine != startId || player == null) return@postDelayed
            val r = LiveRecordings.find(this, id)
            if (r != null && r.file != null && File(r.file).length() > 2_000_000) {
                playRecording(r)
            } else if (tries < 40) {
                watchFrom(id, mine, tries + 1)
            } else {
                view.setBuffering(false)
                view.setStatus(Ui.tr("A gravação não começou. OK para tentar de novo.", "The recording didn't start. OK to try again."))
            }
        }, 700)
    }

    /** A recording about to start by itself needs the stream that's playing: asked, and let go if nobody says no. */
    private val streamWanted: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.getBooleanExtra(LiveStreams.EXTRA_ONLY, false)) {
                if (streaming()) resultCode = resultCode + 1
                return
            }
            val it: LiveSchedule.Item?
            try {
                it = LiveSchedule.Item.of(JSONObject(i.getStringExtra(LiveStreams.EXTRA_ITEM)!!))
            } catch (e: JSONException) {
                return
            } catch (e: NullPointerException) {
                return
            }
            if (it == null || !streaming()) return
            val title = if (it.title.isEmpty()) it.ch!!.name else it.title
            if (LiveOptions.streamLimit(c) != LiveOptions.LIMIT_ASKS) {
                view.notices.flash(Ui.tr("Nenhum canal livre: uma gravação pode ser cortada", "No stream to spare: a recording may be cut off"))
                return
            }
            resultCode = RESULT_FIRST_USER
            askForStream(it, title!!)
        }
    }

    private var wantedId = 0

    private fun askForStream(it: LiveSchedule.Item, title: String) {
        val mine = ++wantedId
        if (!view.full()) view.notices.flash(Ui.tr("Nenhum canal livre  ·  Gravação em ", "No stream to spare  ·  Recording in ") + LiveStreams.LET_GO_MS / 1000 + " s: " + title)
        val until = SystemClock.uptimeMillis() + LiveStreams.LET_GO_MS
        val id = LiveRecordings.idOf(it.ch!!.id, it.start)
        val same = playing != null && playing!!.id == it.ch!!.id
        val go = Runnable {
            if (mine != wantedId) return@Runnable
            wantedId++
            view.nextCard.hide()
            if (!streaming()) return@Runnable
            letStreamGo()
            if (same) {
                watchFrom(id, startId, 0)
            } else {
                view.setBuffering(false)
                view.setStatus(Ui.tr("Gravando ", "Recording ") + title + Ui.tr(": nenhum canal livre. OK para escolher.", ": no stream to spare. OK to choose."))
            }
        }
        view.nextCard.ask(Ui.tr("Nenhum canal livre  ·  Gravação em ", "No stream to spare  ·  Recording in "), title,
            if (same) Ui.tr("Ver da gravação", "Watch from it") else Ui.tr("Gravar", "Record"), Ui.tr("Pular", "Skip it"),
            (LiveStreams.LET_GO_MS / 1000).toInt(), go, Runnable {
                if (mine != wantedId) return@Runnable
                wantedId++
                RecordService.stop(this, id)
                view.notices.flash(Ui.tr("Gravação pulada", "Recording skipped"))
            })
        main.post(object : Runnable {
            override fun run() {
                if (mine != wantedId) return
                val left = until - SystemClock.uptimeMillis()
                if (left <= 0) {
                    go.run()
                    return
                }
                view.nextCard.left(Math.ceil(left / 1000.0).toInt())
                main.postDelayed(this, 500)
            }
        })
    }

    private fun start(ch: Xtream.Channel) {
        val pl = player ?: return
        val mine = ++startId
        val up = SystemClock.uptimeMillis()
        if (shift != null || pl.playbackState != Player.STATE_IDLE) streamClosedAt = up
        val gap = if (streamClosedAt == 0L) 0 else streamGap(LiveStreams.recording(this).size, Xtream.knownMax(this), up - streamClosedAt, streamGapMs)
        if (gap <= 0) {
            startNow(ch)
            return
        }
        AppLog.w("live: recording: $gap ms before the next stream")
        endShift()
        player!!.stop()
        view.setStatus("")
        view.setBuffering(true)
        view.tuning()
        startWaits = mine
        main.postDelayed({
            if (mine != startId || playing !== ch || catchup != null || recordingFile != null) return@postDelayed
            startWaits = 0
            if (!streamsFull(ch, Runnable { play(ch) })) startNow(ch)     // a recording may have taken it meanwhile
        }, gap)
    }

    private fun startNow(ch: Xtream.Channel) {
        if (player == null) return
        if (joining) soundMine(true)
        loadGuard?.holdUntil = 0
        stillSince = 0      // counted from here: from the last visit, it was "stuck" as soon as it opened
        channelTracks(ch)
        if (source == null) source = pickSource(false)
        if (source == null) source = ch
        wasReady = false
        stallAt = 0
        if (LiveOptions.rewindAny(this) && !rollingFailed) {
            startRolling(ch)
            return
        }
        dropEarly()
        LiveKeep.drop()
        val item = MediaItem.Builder()
            .setUri(Xtream.streamUrl(this, source!!, format))
            .setMimeType(Xtream.mime(this, Xtream.streamUrl(this, source!!, format), format))
            .build()
        view.setStatus("")
        view.setBuffering(true)
        view.tuning()      // black until its first frame: nothing half-decoded shows
        player!!.setMediaItem(item)
        player!!.prepare()
        player!!.play()
    }

    // MARK: - Auto frame rate

    /**
     * With auto frame rate on, the screen switches to the refresh rate that's a whole multiple of the video's frame
     * rate (the lowest: 24 Hz for a film, 50 for 25 fps, 60 for 30), at the same resolution; when the stream doesn't
     * tell its frame rate, or the screen has no such mode, nothing changes.
     */
    @Suppress("DEPRECATION")
    private fun matchFrameRate() {
        val pl = player ?: return
        if (!LiveOptions.frameRate(this)) {
            setDisplayMode(0)
            return
        }
        val fps = frameRate.of(pl)
        if (fps <= 0) return
        val best = LivePlayers.mode(windowManager.defaultDisplay, fps)
        if (best != null) setDisplayMode(best.modeId)
        AppLog.w("live: video " + fps + " fps, screen " + (if (best == null) "kept" else best.refreshRate.toString() + " Hz"))
    }

    private val frameRate = LivePlayers.Fps()

    /** The screen mode this window asks for (0: the TV's own). */
    private fun setDisplayMode(id: Int) {
        val lp = window.attributes
        if (lp.preferredDisplayModeId == id) return
        lp.preferredDisplayModeId = id
        window.attributes = lp
    }

    // MARK: - The picture, the tracks, what the stream is

    fun aspectMode(): Int {
        return LiveOptions.aspect(this)
    }

    /** The picture's fit (FIT, ZOOM or STRETCH), applied now. */
    fun setAspect(mode: Int) {
        LiveOptions.setAspect(this, mode)
        layoutVideo(true)
    }

    /** What the stream is: its resolution, frame rate, codec, HDR, and the sound's kind and channels (LiveStreamTags). */
    fun badges(): MutableList<String> {
        val pl = player ?: return ArrayList()
        return LiveStreamTags.of(pl.videoFormat, pl.audioFormat, frameRate.measured)
    }

    /** The tracks of `type` (C.TRACK_TYPE_AUDIO or TEXT) the TV can play, by name (language, or a number). */
    fun trackNames(type: Int): MutableList<String> = LivePlayers.names(player, type)

    private val captionWatch = LiveCaptionWatch()

    private fun watchCaptions() = captionWatch.on(playing?.id ?: 0, selectedTrack(C.TRACK_TYPE_TEXT), player?.isPlaying == true, SystemClock.uptimeMillis())

    /** Captions are on and the channel has sent none for a while (what's said of it, in the panel and once as a notice). */
    fun captionsSilent(): Boolean = captionWatch.silent(SystemClock.uptimeMillis())

    private val captionCheck: Runnable = object : Runnable {
        override fun run() {
            if (player == null || selectedTrack(C.TRACK_TYPE_TEXT) < 0) return
            if (captionWatch.tell(SystemClock.uptimeMillis())) {
                if (!view.menus.beside()) view.notices.flash(LiveOverlay.noCaptionsYet())     // the panel says it itself
            } else if (captionWatch.asking()) main.postDelayed(this, 5000)
        }
    }

    /** The channel's tracks have come (before that, having none says nothing about it). */
    fun tracksKnown(): Boolean = player?.currentTracks?.isEmpty == false

    /** Which of trackNames(type) plays, or -1 (none: subtitles off). */
    fun selectedTrack(type: Int): Int = LivePlayers.selected(player, type)

    /** The audio language every stream starts in when it has it (null: the stream's own choice). */
    private fun audioPref(): String? {
        val l = LiveOptions.audioLanguage(this)
        return if (l.isEmpty()) null else l
    }

    /** The settings' Audio language back to automatic: the stream playing follows at once. */
    fun clearAudioLanguage() {
        LiveOptions.setAudioLanguage(this, "")
        val pl = player ?: return
        pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).setPreferredAudioLanguage(null).build()
    }

    /** Subtitles on or off from Live TV's settings: remembered, and the stream playing follows at once. */
    fun setSubtitlesOn(on: Boolean) {
        LiveOptions.setSubtitles(this, on)
        val pl = player ?: return
        pl.trackSelectionParameters = LivePlayers.subtitles(pl.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT), on).build()
        if (!on) view.subtitles.clear()
    }

    /** Plays track `index` of trackNames(type); -1 turns the type off (subtitles off). Subtitles: remembered. */
    fun selectTrack(type: Int, index: Int) {
        val pl = player ?: return
        val p = pl.trackSelectionParameters.buildUpon()
        if (type == C.TRACK_TYPE_TEXT) {
            LiveOptions.setSubtitles(this, index >= 0)
            LivePlayers.subtitles(p, index >= 0)
            main.removeCallbacks(captionCheck)
            if (index >= 0) {
                captionWatch.asked()
                main.postDelayed(captionCheck, 5000)
            }
        }
        if (index < 0) {
            pl.trackSelectionParameters = p.setTrackTypeDisabled(type, true).build()
            view.subtitles.clear()
            return
        }
        val (group, i) = LivePlayers.at(pl, type, index) ?: return
        // An audio track with a language: that language from now on, on every channel that has it.
        val lang = group.getFormat(i).language
        val clean = LiveTrackNames.clean(lang)
        if (type == C.TRACK_TYPE_AUDIO && lang != null && !clean.isEmpty()) {
            LiveOptions.setAudioLanguage(this, clean)
            p.setPreferredAudioLanguage(clean)
            if (playing != null && LiveOptions.keepChannelTracks(this)) LiveOptions.setChannelAudio(this, playing!!.id, lang)
        }
        if (type == C.TRACK_TYPE_TEXT && playing != null && LiveOptions.keepChannelTracks(this) &&
            lang != null && !lang.isEmpty() && lang != "und") {
            LiveOptions.setChannelText(this, playing!!.id, lang)
        }
        pl.trackSelectionParameters = p.setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(group, i)).build()
    }

    /** The full guide, when it's on and old (or now: the settings' Update now); the guide reads the new one after. */
    fun updateGuide(now: Boolean) {
        XmltvStore.updateIfStale(this, lineup, now, null)
    }

    /**
     * The channel in another player on the TV (VLC and the like), for one Glassio's can't play: its stream address (a
     * merged channel's source playing, else its first; MAG's asked for now). Glassio's player lets go first, since most
     * providers allow one connection at a time.
     */
    fun openElsewhere(ch: Xtream.Channel) {
        val src = if (ch === playing && source != null) source
        else if (ch.sources != null && !ch.sources!!.isEmpty()) ch.sources!![0] else ch
        val format = chosenFormat()
        val app = applicationContext
        io.execute {
            val url: String
            try {
                url = Xtream.resolve(app, Xtream.streamUrl(app, src!!, format))!!
            } catch (e: IOException) {
                main.post { view.notices.flash(Ui.tr("O portal não deu o endereço do canal", "The portal didn't give the channel's address")) }
                return@execute
            }
            main.post {
                val mime = Xtream.mime(app, url, format)
                val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), mime ?: "video/*")
                    .putExtra("title", ch.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val players: MutableList<ResolveInfo> = packageManager.queryIntentActivities(intent, 0)
                players.removeIf { r -> r.activityInfo.packageName == packageName }
                if (players.isEmpty()) {
                    view.notices.flash(Ui.tr("Nenhum outro player nesta TV: instale o VLC, por exemplo", "No other player on this TV: install VLC, for one"))
                    return@post
                }
                if (shift != null && playing != null) endShift()
                releasePlayer()
                handedOff = true
                if (players.size == 1) {
                    val a = players[0].activityInfo
                    intent.setClassName(a.packageName, a.name)
                    startActivity(intent)
                } else {
                    startActivity(Intent.createChooser(intent, Ui.tr("Abrir em", "Open in")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }

    /** The stream format: Live TV's setting, or (Auto) what the provider prefers. */
    /** The guide's preview of another channel. */
    private var channelPreview: LivePreview? = null

    /** The row the guide rests on and its video window; null: none. */
    fun aimPreview(ch: Xtream.Channel?, window: RectF?) {
        if (channelPreview != null) channelPreview!!.aim(ch, window)
    }

    /** The stream format a preview asks for. */
    fun previewFormat(): String {
        val f = LiveOptions.format(this)
        return if (f != LiveOptions.AUTO) f else if (lineup == null) "ts" else lineup!!.format
    }

    private fun chosenFormat(): String {
        val f = LiveOptions.format(this)
        return if (f != LiveOptions.AUTO) f else if (lineup == null) "ts" else lineup!!.format
    }

    /** Whether `ch` is in a category locked behind the parental PIN, not typed yet. */
    fun locked(ch: Xtream.Channel?): Boolean {
        if (unlocked || ch == null) return false
        if (LiveOptions.isLocked(this, ch.category)) return true
        if (ch.sources != null) for (s in ch.sources) if (LiveOptions.isLocked(this, s.category)) return true
        return false
    }

    /** The show on now on `ch`, from the guide Live TV has (null while it loads). */
    private fun onNowOf(ch: Xtream.Channel?): Xtream.Program? {
        val list: List<Xtream.Program>? = if (ch == null) null else view.guideShows.programsOf(ch)
        val now = System.currentTimeMillis()
        if (list != null) for (p in list) if (p.start <= now && p.end > now) return p
        return null
    }

    /** The age the lock asks the PIN from (a Kids profile's own when set); 0 with no lock or no PIN. */
    fun lockAge(): Int = LiveFamily.lockAge(this)

    /** Whether what's on `ch` now asks for the PIN (the guide's preview doesn't show it). */
    fun ratedNow(ch: Xtream.Channel): Boolean = ratedLocked(onNowOf(ch))

    /** Whether the rating of what's on `ch` is still being asked, with the age lock on. */
    fun ratingAsked(ch: Xtream.Channel): Boolean {
        val age = lockAge()
        return !unlocked && age > 0 && LiveRating.waitFor(age, LiveTmdb.rating(this, onNowOf(ch), null))
    }

    /**
     * Whether `p` is rated at or over the age set (Parental controls) and the PIN wasn't typed since Live TV came on.
     * Its rating is the guide's, else TMDB's (LiveRating); one nobody rated asks only when the parents chose so.
     */
    fun ratedLocked(p: Xtream.Program?): Boolean {
        if (unlocked || p == null) return false
        val age = lockAge()
        if (age <= 0) return false
        return LiveRating.locked(age, LiveTmdb.rating(this, p, ratingFound), LiveOptions.unratedNeedsPin(this))
    }

    /** TMDB answered: what's on is checked again at once (a start waiting for it goes on), not at the next round. */
    private val ratingFound: Runnable = Runnable {
        main.post {
            val go = this.ratingGo
            go?.run()
            checkRating()
        }
    }
    /** The channel whose start waits for its show's rating, and what starts it. */
    private var ratingWait: Xtream.Channel? = null
    private var ratingGo: Runnable? = null

    /** Whether `ch`'s start waits (a few seconds) for TMDB's rating of what's on it: the lock on, the rating being asked. */
    private fun waitsForRating(ch: Xtream.Channel): Boolean {
        if (unlocked || ratingWait === ch) {
            ratingWait = null
            ratingGo = null
            return false
        }
        val age = lockAge()
        if (age <= 0) return false
        val show = onNowOf(ch)
        if (!LiveRating.waitFor(age, LiveTmdb.rating(this, show, ratingFound))) return false
        ratingWait = ch
        val go = Runnable {
            if (ratingWait === ch) play(ch)
        }
        ratingGo = go
        main.postDelayed(go, LiveRating.WAIT_MS)
        view.notices.flash(Ui.tr("Vendo a classificação…", "Checking the rating…"))
        return true
    }

    /** The favorites as Live TV left the screen (-1: it's on). */
    private var favoritesLeft: Long = -1

    private var countedOn = -1
    private var countedFor = 0
    private val watchCount: Runnable = object : Runnable {
        override fun run() {
            main.postDelayed(this, COUNT_S * 1000L)
            val next = LivePlaylists.pending(this@Live)
            if (!next.isEmpty() && LiveStreams.recording(this@Live).isEmpty() && !XmltvStore.running()) {       // Switch when it ends
                LivePlaylists.setPending(this@Live, "")
                switchNow(next, null)
                return
            }
            val ch = playing
            if (ch == null || ch.id <= 0 || player == null || !player!!.isPlaying || catchup != null || !LiveOptions.suggestFavorites(this@Live)) return
            if (ch.id != countedOn) {
                countedOn = ch.id
                countedFor = 0
                return     // from its first whole half minute on
            }
            countedFor += COUNT_S
            val add = LiveWatchTime.counts(countedFor, COUNT_S)
            val id = ch.id
            val app = applicationContext
            if (add > 0) io.execute { LiveWatchTime.add(app, id, add) }
        }
    }

    private val ratingWatch: Runnable = object : Runnable {
        override fun run() {
            checkRating()
            main.postDelayed(this, 15_000)
        }
    }

    /**
     * Every few seconds while Live TV shows (and when TMDB answers): the channel live moving on to a show rated over
     * the age set (or its guide just arriving with one) stops for the PIN.
     */
    private fun checkRating() {
        run {
            if (playing != null && catchup == null && !shifted() && !askingRating && ratedLocked(onNowOf(playing))) {
                val ch = playing!!
                askingRating = true
                if (player != null) player!!.stop()
                view.notices.flash(Ui.tr("Este programa pede o PIN", "This show needs the PIN"))
                view.askPin({
                    askingRating = false
                    unlocked = true
                    play(ch)
                }, {
                    askingRating = false
                    view.guidePage.openGuide()
                })
            }
        }
    }

    private var askingRating = false

    // MARK: - Family Mode (LiveFamily): a Kids profile's daily limit and bedtime

    /** When the last tick counted watching (0: it wasn't); whether the 5-minute card showed; whether Time's up shows. */
    private var familyLast: Long = 0
    private var familyWarned = false
    private var familyAsking = false
    /** What a Kids profile asked to watch when Time's up showed (null: what was on). */
    private var familyAgain: Runnable? = null

    private val familyWatch: Runnable = object : Runnable {
        override fun run() {
            familyTick()
            main.postDelayed(this, 15_000)
        }
    }

    private fun familyApplies(): Boolean {
        return LiveFamily.on(this) && (LiveProfiles.kids(this) || familyKidsTest)
    }

    /** Every 15 s: a Kids profile's watching counted, then the 5-minute card, or Time's up. */
    private fun familyTick() {
        if (!familyApplies()) {
            familyLast = 0
            return
        }
        val now = System.currentTimeMillis()
        val id = LiveProfiles.active(this).id
        val watching = player != null && player!!.isPlaying && !familyAsking
        if (watching) LiveFamily.add(this, id, now, LiveFamily.tick(familyLast, now))
        familyLast = if (watching) now else 0
        if (familyAsking || isFinishing) return
        val why = LiveFamily.stopNow(this, id, now)
        if (why != LiveFamily.NONE) {
            if (playing != null || watching) {
                familyAgain = null     // what's on stops: it carries on with more time
                timesUp(why)
            }
            return
        }
        val left = LiveFamily.leftNow(this, id, now)
        if (watching && LiveFamily.warnNow(left, familyWarned)) {
            familyWarned = true
            val mins = Math.max(1, Math.round(left / 60_000.0))
            val bed = LiveFamily.nextStop(this, id, now) == LiveFamily.BEDTIME
            view.notices.card(mins.toString() + Ui.tr(" min restantes", " min left"),
                if (bed) Ui.tr("Depois é hora de dormir.", "Then it's bedtime.") else Ui.tr("Depois a TV ao vivo para por hoje.", "Then Live TV stops for today."))
        }
        if (left > LiveFamily.WARN_MS) familyWarned = false
    }

    /** Whether a Kids profile can't watch now (Time's up shows). */
    private fun familyBlocks(again: Runnable): Boolean {
        if (!familyApplies()) return false
        familyAgain = again        // what was asked for, played if time is given
        if (familyAsking) return true
        val why = LiveFamily.stopNow(this, LiveProfiles.active(this).id, System.currentTimeMillis())
        if (why == LiveFamily.NONE) return false
        timesUp(why)
        return true
    }

    /** Watching stops: why, then 30 minutes more or another profile (each with the parents' PIN), or the home screen. */
    private fun timesUp(why: Int) {
        familyAsking = true
        val kid = LiveProfiles.active(this)
        com.glasslauncher.tv.data.HaEvents.kids(this, "kids:" + why + ":" + kid.id + ":" + LiveFamily.day(System.currentTimeMillis(), TimeZone.getDefault()),
            why == LiveFamily.BEDTIME, kid.name!!)
        if (player != null) player!!.stop()
        val bed = why == LiveFamily.BEDTIME
        val head = if (bed) Ui.tr("Hora de dormir", "It's bedtime") else Ui.tr("Acabou o tempo de hoje", "That's all for today")
        val back = if (bed) Ui.tr("A TV ao vivo volta às ", "Live TV is back at ") + Ui.time(wakeAt()) + "."
        else Ui.tr("A TV ao vivo volta amanhã.", "Live TV is back tomorrow.")
        val items = arrayOf<CharSequence?>(Ui.tr("Mais 30 minutos", "30 more minutes"), Ui.tr("Trocar de perfil", "Switch profile"),
            Ui.tr("Voltar ao Início", "Back to Home"))
        LiveSheet.menu(this)
            .setTitle(head)
            .setMessage(back + "  " + Ui.tr("Mais tempo e outro perfil pedem o PIN.", "More time and another profile need the PIN."))
            .setItems(items, DialogInterface.OnClickListener { d, which ->
                if (which == 0) {
                    val more = Runnable {
                        LiveFamily.more(this, LiveProfiles.active(this).id, System.currentTimeMillis())
                        familyAsking = false
                        familyWarned = false
                        val again = familyAgain
                        familyAgain = null
                        if (again != null) again.run()
                        else if (playing != null) resume()
                    }
                    if (LiveOptions.hasPin(this)) view.askPin(more, Runnable { timesUp(why) })
                    else more.run()
                } else if (which == 1) {
                    familyAsking = false       // a profile with time left plays; this one asks again
                    view.openProfiles()
                } else {
                    finish()
                }
            })
            .setOnCancelListener(DialogInterface.OnCancelListener { d -> finish() })
            .show()
    }

    /** The test hook: today's time watched by the profile watching becomes `minutes`, then the check. */
    fun testFamilyUsed(minutes: Int) {
        LiveFamily.setUsed(this, LiveProfiles.active(this).id, System.currentTimeMillis(), minutes * 60_000L)
        LiveFamily.endGrace(this, LiveProfiles.active(this).id)
        familyWarned = false
        familyTick()
    }

    /** The PIN was typed (in the settings): locked categories play until Live TV leaves the screen. */
    fun unlock() {
        unlocked = true
    }

    fun isUnlocked(): Boolean {
        return unlocked
    }

    /** The buffer or the format changed in the settings: a new player, the same channel (or program) on it. */
    fun playbackChanged() {
        if (player != null && catchup != null) resumeAt = position()
        releasePlayer()
        createPlayer()
        if (playing != null) resume()
    }

    /** The same channel (or past program, from where it is) again, in the format now chosen. */
    private fun retry() {
        if (catchup != null) startCatchup(position()) else if (playing != null) start(playing!!)
    }

    // MARK: - A merged channel's sources

    /** The source to play now: the one the person picked, else the best for the connection (LiveMerge.pick). */
    private fun pickSource(past: Boolean): Xtream.Channel? {
        val pl = playing ?: return null
        if (chosenSource >= 0 && pl.sources != null) {
            for (s in pl.sources) {
                if (s.id == chosenSource && !failed.contains(s.id) && (!past || s.archive > 0)) return s
            }
        }
        if (!LiveOptions.avoidBadSources(this) || past) return LiveMerge.pick(this, pl, past, failed)
        val bad = LiveReliability.bad(this, pl)
        val out = LiveReliability.choose(bad, java.util.function.Function { skip ->
            val all: MutableSet<Int> = HashSet(failed)
            all.addAll(skip)
            LiveMerge.pick(this, playing!!, false, all)
        })
        if (!bad.isEmpty()) AppLog.w("live: " + pl.name + ": passing over " + bad.size + " source(s) that kept failing")
        return out
    }

    /** The source playing failed (in both formats): the next one, if the channel has another. */
    /** The channels tried since the one you chose wouldn't play. */
    private val copiesTried: MutableSet<Int> = HashSet()
    private var copying = false

    /** A channel that won't play: another copy of it in the list (the same guide channel), a few at most. */
    private fun anotherCopy(): Boolean {
        if (lineup == null || copiesTried.size >= MAX_COPIES) return false
        copiesTried.add(playing!!.id)
        val copy = LiveMerge.copyOf(lineup!!.all(), playing!!, copiesTried, Predicate { locked(it) }) ?: return false
        AppLog.w("live: " + playing!!.name + " didn't play, trying " + copy.name)
        health(LiveHealth.SWITCHED)
        view.notices.flash(Ui.tr("Este canal falhou: outra cópia", "This channel failed: trying another copy"))
        copying = true
        play(copy)
        copying = false
        return true
    }

    // MARK: - A channel that keeps stopping (LiveTroubleCard)

    /** The channel that has played; the one whose stops those are; the one the card was put away on, until when. */
    private var playedOn = 0
    private var stopsOn = 0
    private var helpOff = 0
    private var helpOffUntil: Long = 0
    private var stops: List<Long> = ArrayList()

    /** It stopped after playing: the third time in five minutes, what can be done about it is offered. */
    private fun noteStop() {
        if (playing == null || catchup != null || recordingFile != null || shifted() || playedOn != playing!!.id) return
        val up = SystemClock.uptimeMillis()
        if (stopsOn != playing!!.id) {
            stopsOn = playing!!.id
            stops = ArrayList()
        }
        val had = stops
        stops = LiveTroubleCard.stop(stops, up)
        if (stops === had || stops.size < LiveTroubleCard.TIMES || !LiveOptions.troubleHelp(this)) return
        if (helpOff == playing!!.id && up < helpOffUntil || view.trouble().showing() || !view.watching()) return
        offerHelp(stops.size)
    }

    private fun offerHelp(times: Int) {
        val ch = playing!!
        val p = onNowOf(ch)
        val app = applicationContext
        io.execute {      // another channel with the match: the guide is read
            val same = LiveHome.matchElsewhere(app, p, ch)
            val hide = LiveHide.away(app)
            main.post {
                if (playing === ch && catchup == null && !shifted()) showHelp(ch, times, same, hide)
            }
        }
    }

    private fun showHelp(ch: Xtream.Channel, times: Int, same: LiveHome.Airing?, hide: Set<Int>) {
        val list: MutableList<LiveTroubleCard.Choice> = ArrayList()
        val other = otherSource(false)
        val light = otherSource(true)
        if (other != null) list.add(LiveTroubleCard.Choice(Ui.tr("Tentar outra fonte", "Try another source"), Runnable { useSource(other, false) }))
        if (light != null && light.id != other!!.id) {
            list.add(LiveTroubleCard.Choice(Ui.tr("Qualidade menor", "Lower quality"), Runnable { useSource(light, true) }))
        }
        val copy = if (other != null || lineup == null) null
        else LiveMerge.copyOf(lineup!!.all(), ch, hide, Predicate { locked(it) })
        if (copy != null) list.add(LiveTroubleCard.Choice(Ui.tr("Outra cópia: ", "Another copy: ") + copyName(copy), Runnable { play(copy) }))
        val match = if (same == null) null else find(same.channel)
        if (match != null && match.id != ch.id && (copy == null || match.id != copy.id) && !locked(match)) {
            list.add(LiveTroubleCard.Choice(Ui.tr("O mesmo jogo: ", "Same match: ") + copyName(match), Runnable { play(match) }))
        }
        if (list.isEmpty()) return
        view.trouble().show(ch.id, view.nameOf(ch) + Ui.tr(" parou ", " has stopped ") + times + Ui.tr(" vezes", " times"),
            Ui.tr("Nos últimos 5 minutos", "In the last 5 minutes"), list, Runnable {
                helpOff = ch.id
                helpOffUntil = SystemClock.uptimeMillis() + LiveTroubleCard.SNOOZE_MS
            })
    }

    private fun copyName(ch: Xtream.Channel): String {
        return (if (ch.num > 0) ch.num.toString() + " " else "") + view.nameOf(ch)
    }

    /** Another source of what's playing than the one it's on (one that failed, when they all did), or null. */
    private fun otherSource(lighter: Boolean): Xtream.Channel? {
        if (playing == null || playing!!.sources == null || source == null || sources() == null) return null
        val skip: MutableSet<Int> = HashSet(failed)
        skip.add(source!!.id)
        val out = if (lighter) LiveMerge.lighter(playing!!, source, false, skip) else LiveMerge.pick(this, playing!!, false, skip)
        if (out != null) return out
        skip.clear()
        skip.add(source!!.id)
        return if (lighter) LiveMerge.lighter(playing!!, source, false, skip) else LiveMerge.pick(this, playing!!, false, skip)
    }

    private fun useSource(s: Xtream.Channel, lighter: Boolean) {
        if (playing == null || source == null) return
        if (lighter) LiveMerge.slower(this, LiveMerge.need(source!!) * 9 / 10)
        failed.remove(s.id)
        failed.add(source!!.id)
        reconnects = 0
        chosenSource = -1
        stops = ArrayList()
        switchSource(s)
    }

    private fun nextSource(): Boolean {
        if (playing!!.sources == null || source == null) return false
        failed.add(source!!.id)
        val next = LiveMerge.pick(this, playing!!, catchup != null, failed) ?: return false
        AppLog.w("live: " + playing!!.name + ": " + LiveMerge.label(source!!) + " didn't play, now " + LiveMerge.label(next))
        health(LiveHealth.SWITCHED)
        source = next
        chosenSource = -1
        waited = false
        triedOther = waited
        format = chosenFormat()
        val all = sources()
        view.setStatus(if (all == null || failed.size >= all.size) Ui.tr("Tentando outra fonte…", "Trying another source…")
        else tryingLine(failed.size + 1, all.size))
        retry()
        return true
    }

    /** When Live TV came on screen: trouble in its first seconds (the old connection, cut by an update or a restart, still held by the provider) isn't the channel's. */
    private var openedAt: Long = 0

    /** Notes trouble on the channel playing for Stream health (not in the first 20 seconds after opening). */
    private fun health(kind: Int) {
        if (catchup != null) return        // a past show's trouble is the archive's, not the channel's
        if (SystemClock.uptimeMillis() - openedAt < 20_000) return
        LiveHealth.note(this, playing, kind)
    }

    /** Every few seconds while on screen: a stream stuck buffering, or its picture still while it "plays", is recovered. */
    private val streamWatch: Runnable = object : Runnable {
        override fun run() {
            main.postDelayed(this, WATCH_MS)
            val tickUp = SystemClock.uptimeMillis()
            if (tickUp - themeTick > 60_000) {      // sunset or sunrise: the night style on or off
                themeTick = tickUp
                if (LiveTheme.tick(this@Live)) {
                    LiveTheme.applyFonts(this@Live)
                    view.restyle()
                }
            }
            if (frameRate.look(player)) matchFrameRate()       // auto frame rate, now it's known
            if (player == null || playing == null || shifted() || recordingFile != null || askingRating || !player!!.playWhenReady) return
            val pl = player!!
            val up = SystemClock.uptimeMillis()
            val state = pl.playbackState
            // Not playing, and nothing moving at all: neither where it is nor how far it has loaded (a catch-up stream
            // once sat like that for twenty minutes, buffering, with no state change for the checks below to count from).
            // Full of picture with nothing it can play (its sound moved to a track it isn't on): open it again from here.
            if (loadGuard != null && state == Player.STATE_BUFFERING && loadGuard!!.starved(STARVED_MS)) {
                AppLog.w("live: " + playing!!.name + ": buffer full with nothing to play (state " + state + ", at " + pl.currentPosition +
                    " ms, loaded to " + pl.bufferedPosition + " ms" + (if (catchup != null) ", catch-up" else "") + ")")
                loadGuard!!.starvedSince = 0
                stillSince = 0
                recover(Ui.tr("O sinal travou", "The stream froze"))
                return
            }
            if (state != Player.STATE_ENDED && state != Player.STATE_IDLE && !pl.isPlaying) {
                val pos = pl.currentPosition
                val buf = pl.bufferedPosition
                if (pos != stillPos || buf != stillBuf || stillSince == 0L) {
                    stillPos = pos
                    stillBuf = buf
                    stillSince = up
                } else if (up - stillSince > STILL_MS) {
                    AppLog.w("live: " + playing!!.name + ": stuck (state " + state + ", at " + pos + " ms, loaded to " + buf +
                        " ms, loading " + pl.isLoading + (if (catchup != null) ", catch-up" else "") + ")")
                    stillSince = 0
                    recover(Ui.tr("O sinal travou", "The stream froze"))
                    return
                }
            } else stillSince = 0
            // It's been waiting a while: whose fault it is, known by the time something's done about it.
            if (state == Player.STATE_BUFFERING && bufferingSince > 0 && up - bufferingSince > 2500 && !netWaiting && !LiveNet.known()) {
                Thread({ LiveNet.look(applicationContext) }, "whose-fault").start()
            }
            if (state == Player.STATE_BUFFERING && bufferingSince > 0 && !(loadGuard != null && loadGuard!!.holding) &&
                up - bufferingSince > (if (wasReady) STUCK_MS else STUCK_FIRST_MS)) {
                recover(Ui.tr("O sinal travou", "The stream froze"))
            } else if (state == Player.STATE_READY && pl.isPlaying) {
                val at = pl.currentPosition
                if (at != lastPosition) {
                    lastPosition = at
                    positionSince = up
                } else if (up - positionSince > FROZEN_MS) {
                    recover(Ui.tr("A imagem congelou", "The picture froze"))
                    return
                }
                if (readySince > 0 && up - readySince > GOOD_MS) reconnects = 0     // it plays well again
            }
        }
    }

    private var netWaiting = false
    /** The wait going on is the home's connection's: not the channel's to answer for. */
    private var outage = false

    /**
     * The home's own connection is down: said so, and the channel (or the past show, from where it was) goes on by itself
     * once it's back. The TV's buffer, when it plays through it, connects again on its own.
     */
    private fun waitForNet() {
        if (netWaiting && player?.playbackState != Player.STATE_BUFFERING && player?.playbackState != Player.STATE_IDLE) return
        val up = SystemClock.uptimeMillis()
        bufferingSince = up
        positionSince = up
        stillSince = 0
        view.setBuffering(true)
        view.setStatus(Ui.tr("Sem internet. O canal volta sozinho.", "No internet. The channel comes back by itself."))
        if (netWaiting) return
        netWaiting = true
        outage = true
        LiveHealth.homeDown(this)
        val app = applicationContext
        val ch = playing
        val p = catchup
        Thread({
            while (!isDestroyed && playing === ch && catchup === p && LiveNet.look(app) != LiveNet.FINE) SystemClock.sleep(1500)
            main.post {
                netWaiting = false
                if (isDestroyed || player == null || playing == null || playing !== ch || catchup !== p) return@post
                val s = shift
                AppLog.w("live: " + ch!!.name + ": the home's own connection is back")
                bufferingSince = SystemClock.uptimeMillis()
                rollingStalls.clear()
                ranOut.clear()
                if (rolling && s != null && s.started() && s.failure() == null && player!!.playbackState != Player.STATE_IDLE) return@post
                reconnects = 0
                retry()
            }
        }, "net-back").start()
    }

    /** The stream stopped (`why`, for the message): the merged channel's next source, else the same one again. */
    private fun recover(why: String) {
        if (playing == null) return
        if (recordingFile == null && LiveNet.down()) {      // not the channel's: nothing held against it, no other source tried
            waitForNet()
            return
        }
        noteStop()
        AppLog.w("live: " + playing!!.name + ": " + why + (if (source == null) "" else " on " + LiveMerge.label(source!!)))
        if (source != null && catchup == null) LiveReliability.note(this, source!!.id)
        health(LiveHealth.FROZE)
        bufferingSince = 0
        positionSince = SystemClock.uptimeMillis()
        if (playing!!.sources != null && source != null && sources() != null) {
            // A lighter source first (the connection didn't carry this one): SD after HD, H.264 after HEVC; the
            // connection counts as slower from now on, so the next channels start lighter too. Not over a source
            // the person picked.
            val light = if (chosenSource >= 0 || recordingFile != null) null
            else LiveMerge.lighter(playing!!, source, catchup != null, failed)
            if (light != null && catchup == null) LiveMerge.slower(this, LiveMerge.need(source!!) * 9 / 10)
            failed.add(source!!.id)
            val next = light ?: LiveMerge.pick(this, playing!!, catchup != null, failed)
            if (next != null) {
                view.notices.flash(if (light != null) Ui.tr("Conexão lenta: ", "Slow connection: ") + LiveMerge.label(next)
                else why + Ui.tr(": outra fonte", ": another source") + " (" + LiveMerge.label(next) + ")")
                health(LiveHealth.SWITCHED)
                chosenSource = -1
                switchSource(next)
                return
            }
        }
        if (!reconnect()) {
            health(LiveHealth.FAILED)
            view.setBuffering(false)
            view.setStatus(why + Ui.tr(". OK para tentar de novo.", ". OK to try again."))
        } else {
            view.notices.flash(why + Ui.tr(": conectando de novo", ": connecting again"))
        }
    }

    /**
     * Connects again (the first time at once, then waiting longer), from where it was; with every source of a merged
     * channel failed, from the best one again. False after MAX_RECONNECTS.
     */
    private fun reconnect(): Boolean {
        if (playing == null || reconnects >= MAX_RECONNECTS) return false
        health(LiveHealth.RECONNECT)
        val wait = reconnects * RETRY_MS
        reconnects++
        if (playing!!.sources != null) {
            failed.clear()
            source = null
        }
        waited = false
        triedOther = waited
        format = chosenFormat()
        view.setStatus(Ui.tr("Conectando de novo…", "Connecting again…"))
        val ch = playing!!
        val p = catchup
        val at = if (player != null && catchup != null) retrySpot() else 0
        main.postDelayed({
            if (playing !== ch || catchup !== p) return@postDelayed
            if (p != null) startCatchup(at) else start(ch)
        }, wait)
        return true
    }

    /** TestHook: the show on channel number `num` at `at`, from `from` ms in; its guide is waited for. */
    private fun testCatchup(num: Int, at: Long, from: Long) {
        var found: Xtream.Channel? = null
        if (lineup != null) for (c in lineup!!.all()) if (c.num == num && c.archive > 0) found = c
        if (found == null) {
            AppLog.w("live: test: no channel $num with catch-up; these have it: " + (lineup?.all()?.filter { it.archive > 0 }?.take(8)?.joinToString { it.num.toString() } ?: "-"))
            return
        }
        val ch: Xtream.Channel = found
        io.execute {
            for (tries in 0 until 25) {
                val list: List<Xtream.Program>? = view.guideShows.programsOf(ch)
                if (list != null) for (p in list) if (p.start <= at && p.end > at) {
                    main.post { playCatchup(ch, p, from) }
                    return@execute
                }
                SystemClock.sleep(1000)
            }
            AppLog.w("live: test: no show then")
        }
    }

    /** Where a past show tries again: its place, or further on when the last try from there got nowhere. */
    private fun retrySpot(): Long {
        val at = position()
        stuckTries = if (LiveCatchup.stuck(at, retriedAt)) stuckTries + 1 else 0
        val to = LiveCatchup.retryFrom(at, stuckTries, length())
        retriedAt = to
        if (to > at) view.notices.flash(Ui.tr("Parte com problema: pulando", "Damaged part: skipping ahead"))
        return to
    }

    /** OK on "couldn't play": the channel again, from the start of the tries. */
    fun retryNow() {
        if (catchup == null && playing != null && streamsFull(playing, Runnable { retryNow() })) return
        reconnects = 0
        failed.clear()
        if (playing != null && playing!!.sources != null) source = null
        reconnect()
    }

    /** It waited for data while playing: the second time within a minute, a lighter source (when picked for the connection). */
    private fun stalled() {
        val now = SystemClock.uptimeMillis()
        val again = stallAt > 0 && now - stallAt < 60_000
        stallAt = now
        if (!again || playing == null || source == null || chosenSource >= 0 || recordingFile != null || shift != null) return
        val next = LiveMerge.lighter(playing!!, source, catchup != null, failed) ?: return
        if (catchup == null) LiveMerge.slower(this, LiveMerge.need(source!!) * 9 / 10)
        AppLog.w("live: " + playing!!.name + " stalls on " + LiveMerge.label(source!!) + ", now " + LiveMerge.label(next))
        LiveReliability.note(this, source!!.id)
        health(LiveHealth.SWITCHED)
        view.notices.flash(Ui.tr("Conexão lenta: ", "Slow connection: ") + LiveMerge.label(next))
        switchSource(next)
    }

    /** Plays `s` of the channel now: live from now, a past program from where it is. */
    private fun switchSource(s: Xtream.Channel) {
        source = s
        waited = false
        triedOther = waited
        format = chosenFormat()
        if (catchup != null) {
            val at = position()
            startCatchup(at)
        } else if (playing != null) {
            start(playing!!)
        }
    }

    /** A merged channel's sources that can play now (on a past program, those with catch-up), or null. */
    fun sources(): MutableList<Xtream.Channel>? {
        if (playing == null || playing!!.sources == null || recordingFile != null) return null
        val out: MutableList<Xtream.Channel> = ArrayList()
        for (s in LiveMerge.inOrder(playing!!)!!) if (catchup == null || s.archive > 0) out.add(s)
        return if (out.size > 1) out else null
    }

    /** What is said of a source: its name and its category (two of the same name differ there). */
    fun sourceLabel(s: Xtream.Channel): String {
        var cat: String? = ""
        if (lineup != null) for (c in view.providerCategories()) if (c.id.equals(s.category)) cat = c.name
        return s.name + (if (cat!!.isEmpty()) "" else "  ·  $cat")
    }

    /** The source playing (the channel itself when it has none). */
    fun source(): Xtream.Channel? {
        return source
    }

    /** Whether the source is picked for the connection (not by the person). */
    fun autoSource(): Boolean {
        return chosenSource < 0
    }

    /** The person picked source `id` (-1: back to the best for the connection). */
    fun chooseSource(id: Int) {
        chosenSource = id
        LiveMerge.prefer(this, playing, id)       // the same version next time on this channel
        failed.clear()
        reconnects = 0
        val s = pickSource(catchup != null)
        if (s != null && (source == null || s.id != source!!.id)) switchSource(s)
    }

    fun playing(): Xtream.Channel? {
        return playing
    }

    /** Multiview, the channel playing in its first box (the main player stops while it's open). */
    fun openMultiview() {
        // The hardware decoder goes first: Multiview's first box needs it (the TV runs one at a time).
        if (player != null && catchup != null) resumeAt = position()
        leftCatchup()
        endShift()
        releasePlayer()
        val i = Intent(this, Multiview::class.java).putExtra(Multiview.EXTRA_UNLOCKED, unlocked)
        if (playing != null) i.putExtra(Multiview.EXTRA_CHANNEL, playing!!.id)
        if (multiSecond >= 0) i.putExtra(Multiview.EXTRA_SECOND, multiSecond)
        multiSecond = -1
        startActivityForResult(i, MULTIVIEW)
    }

    /** The test broadcast's second box, by channel number. */
    private var multiSecond = -1

    /** What voice search heard goes here (the search page). */
    private var heard: Consumer<String>? = null

    /** Google's voice input (the TV's); what it heard to `done`, or a message when the TV has none. */
    fun voiceSearch(done: Consumer<String>?) {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, Ui.tr("Diga um canal ou um programa", "Say a channel or a show"))
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try {
            heard = done
            startActivityForResult(i, VOICE)
        } catch (e: ActivityNotFoundException) {
            heard = null
            view.notices.flash(Ui.tr("A busca por voz não está disponível nesta TV", "Voice search isn't available on this TV"))
        } catch (e: SecurityException) {
            heard = null
            view.notices.flash(Ui.tr("A busca por voz não está disponível nesta TV", "Voice search isn't available on this TV"))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == VOICE) {
            val done = heard
            heard = null
            val said: ArrayList<String>? = if (result == RESULT_OK && data != null)
                data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) else null
            if (done != null && said != null && !said.isEmpty()) done.accept(said[0])
            return
        }
        if (request != MULTIVIEW || result != RESULT_OK || data == null) return
        val ch = find(data.getIntExtra(Multiview.RESULT_CHANNEL, -1))    // the focused box, full screen
        if (ch != null && (playing == null || ch.id != playing!!.id || catchup != null)) play(ch)
    }

    /** The channel watched before this one (the remote's last-channel key), or null. */
    fun previous(): Xtream.Channel? {
        return previous
    }

    // MARK: - The phone remote

    private val phone by lazy { PhoneLink.Line(this) { what, with -> phone(what, with) } }

    /** What the phone asks of Live TV, and how it is now. The buttons go as the remote's own do, with all they check. */
    private fun phone(what: String, with: JSONObject): JSONObject {
        when (what) {
            "toggle" -> PhoneLink.press(this, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            "up" -> PhoneLink.press(this, KeyEvent.KEYCODE_CHANNEL_UP)
            "down" -> PhoneLink.press(this, KeyEvent.KEYCODE_CHANNEL_DOWN)
            "last" -> PhoneLink.press(this, KeyEvent.KEYCODE_LAST_CHANNEL)
            "record" -> PhoneLink.press(this, KeyEvent.KEYCODE_MEDIA_RECORD)
            "guide" -> PhoneLink.press(this, KeyEvent.KEYCODE_GUIDE)
            "live" -> backToLive()
            "seek" -> skip(with.optLong("to") - position())
            "by" -> if (!skip(with.optLong("ms")) && with.optLong("ms") < 0) PhoneLink.press(this, KeyEvent.KEYCODE_MEDIA_REWIND)
            "side" -> return JSONObject().put("arrow", true)
            "tracks" -> return JSONObject().put("audio", PhoneLink.tracks(trackNames(C.TRACK_TYPE_AUDIO), selectedTrack(C.TRACK_TYPE_AUDIO)))
                .put("subs", PhoneLink.tracks(trackNames(C.TRACK_TYPE_TEXT), selectedTrack(C.TRACK_TYPE_TEXT))).put("size", LiveOverlay.SIZES[LiveOptions.ccSize(this)])
            "track" -> selectTrack(if (with.optBoolean("audio")) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT, with.optInt("at", -1))
            "size" -> {
                LiveOptions.setCaptions(this, (LiveOptions.ccSize(this) + with.optInt("dir")).coerceIn(0, LiveOverlay.SIZES.size - 1), LiveOptions.ccColor(this), LiveOptions.ccStyle(this))
                view.subtitles.captionsChanged()
            }
        }
        return phoneNow()
    }

    private fun phoneNow(): JSONObject {
        val out = JSONObject().put("mode", "live").put("full", view.mode == LiveView.WATCH && hasWindowFocus())
        com.glasslauncher.tv.data.PhonePad.now()?.let { out.put("typing", com.glasslauncher.tv.data.PhonePad.json(it)) }
        val ch = playing ?: return out
        val cats = LiveCountry.savedCategories(this)
        fun name(c: Xtream.Channel) = if (LiveOptions.countryTags(this)) LiveCountry.shownName(c, cats) else c.name.orEmpty()
        out.put("id", ch.id).put("num", ch.num).put("channel", name(ch)).put("paused", paused())
        previous?.let { out.put("last", name(it)) }
        val p = view.playingShow()
        val past = catchup != null
        if (p != null && !locked(ch) && !ratedLocked(p)) {
            out.put("title", p.title).put("start", p.start).put("end", p.end)
            if (LiveOptions.infoPicture(this)) {
                val known = LiveTmdb.of(this, p, null)
                out.put("art", LiveNextChannels.pictureOf(this, p, known, null).takeIf { it.startsWith("http") } ?: known?.backdrop.orEmpty())
            }
            if (!past) view.guideShows.programs(ch)?.firstOrNull { it.start >= p.end }?.let { out.put("next", it.title).put("nextAt", it.start) }
        }
        out.put("past", past).put("behind", shifted()).put("canRecord", view.recordable() != null).put("recording", growing() != null || view.recordingNow())
        if (past || shifted()) out.put("pos", position()).put("dur", length())
        return out
    }

    // MARK: - Catch-up

    /** Plays past program `p` of `ch` from its start (the provider's catch-up). */
    fun playCatchup(ch: Xtream.Channel, p: Xtream.Program) {
        playCatchup(ch, p, 0)
    }

    /** Plays past program `p` of `ch` from `from` (ms into it). */
    fun playCatchup(ch: Xtream.Channel, p: Xtream.Program, from: Long) {
        if (familyBlocks(Runnable { playCatchup(ch, p, from) })) return
        if (locked(ch) || ratedLocked(p)) {
            view.askPin({ unlocked = true; playCatchup(ch, p, from) }, null)
            return
        }
        if (streamsFull(null, Runnable { playCatchup(ch, p, from) })) return
        endShift()
        leftCatchup()
        if (playing != null && playing!!.id != ch.id) previous = playing
        if (playing == null || playing!!.id != ch.id) chosenSource = -1
        playing = ch
        sayWatching(ch)
        catchup = p
        recordingFile = null
        source = null
        failed.clear()
        reconnects = 0
        retriedAt = -1
        stuckTries = 0
        waited = false
        triedOther = waited
        format = chosenFormat()
        view.followGroup(ch)       // its own group from now on (the guide, the list, channel up / down)
        prefs().edit().putInt("channel", ch.id).putString("category", view.categoryId()).apply()
        startCatchup(from)
        view.showBanner(ch)
    }

    /** The address is made on a background thread (it may ask the server for its time zone), then played. */
    private fun startCatchup(from0: Long) {
        if (player == null || playing == null || catchup == null) return
        val ch = playing!!
        val p = catchup!!
        val f = format
        val file = recordingFile
        // A merged channel's past from a source with catch-up (the one picked for the connection when there are several).
        if (file == null && (source == null || source!!.archive <= 0)) source = pickSource(true)
        val src = source ?: ch
        // The provider's address starts at the minute before `from`, and plays from there: a seek inside its stream
        // can hang (LiveCatchup). A recording's file seeks from the start.
        val from = Math.max(0, from0)
        val grows = growing()
        val base = if (grows != null) from else if (file != null) 0 else LiveCatchup.minute(p.start, from)
        catchupBase = base
        catchupInside = if (file != null && grows == null) from else 0
        catchupPending = from
        catchupAsked = SystemClock.uptimeMillis()
        AppLog.w("live: catch-up of " + p.title + " at " + from / 1000 + " s (address from " + base / 1000 + " s) on " + src.name + ", " + f)
        skipTo = -1
        resetNext()
        val app = applicationContext
        wasReady = false
        stallAt = 0
        view.setStatus("")
        view.setBuffering(true)
        view.tuning()
        player!!.stop()
        tune.execute {
            var url: String?
            try {
                url = if (file != null) Uri.fromFile(File(file)).toString() else Xtream.catchupUrl(app, src, p, p.start + base, f)
            } catch (e: Exception) {
                url = null
            }
            val address = url
            main.post {
                if (player == null || playing !== ch || catchup !== p) return@post    // something else since
                if (address == null) {
                    view.setBuffering(false)
                    view.setStatus(Ui.tr("Não deu para falar com o servidor.", "Couldn't reach the server."))
                    return@post
                }
                if (grows != null) {        // still being made: read from about there, on to what comes
                    val f2 = File(file!!)
                    val at = LiveStreams.offset(f2.length(), base, System.currentTimeMillis() - p.start)
                    player!!.setMediaSource(ProgressiveMediaSource.Factory(
                        LiveRecordSource.factory(this@Live, grows, f2, at), extractors!!)
                        .createMediaSource(MediaItem.Builder().setUri(address).setMimeType(MimeTypes.VIDEO_MP2T).build()))
                } else
                // From the start of the address: a stream that can't seek would say it's further on than it is.
                    player!!.setMediaItem(MediaItem.Builder().setUri(address)
                        .setMimeType(if (file != null) MimeTypes.VIDEO_MP2T else Xtream.mime(this, address, f)).build(), 0)
                player!!.prepare()
                player!!.play()
                endSeen = false
                main.removeCallbacks(endWatch)
                main.postDelayed(endWatch, 1000)
            }
        }
    }

    /** A past program stops playing (another channel, live, the screen goes): Continue Watching gets where it got to. */
    private fun leftCatchup() {
        if (player == null || catchup == null || playing == null) return
        if (recordingFile != null) {
            keepRecordingPlace(player!!.playbackState == Player.STATE_ENDED)
            return
        }
        val ch = playing!!
        val p = catchup!!
        val at = if (player!!.playbackState == Player.STATE_ENDED && endSeen) Long.MAX_VALUE / 2 else position()
        val length = length()
        val app = applicationContext
        io.execute { LiveResume.left(app, ch, p, at, length) }
    }

    /** Where the recording playing got to, for the next time (LiveRecordingPlaces). */
    private fun keepRecordingPlace(ended: Boolean) {
        val p = catchup ?: return
        // (One still being made: of all it will be, not of what there is.)
        val length = if (growing() != null) p.end - p.start else length()
        LiveRecordingPlaces.left(this, recordingId, if (ended && growing() == null) length else position(), length)
    }

    private var askRecording: String? = null
    /** What this screen was last opened again for, until it shows (some Android versions say so before onStart, some after). */
    private var justAsked: Intent? = null
    private var remaking = false
    /** Going back to Glassio's Settings, which opened one of these. */
    @JvmField var backToSettings = false
    private var askSettings = -2
    private var askSettingsRow = -1

    /**
     * Watch on Home: the channel goes on in a small window on Glassio's home screen while you browse. Its address is
     * asked for here (a MAG portal's now), handed over in a file of the app's own (never in the intent: it carries the
     * login), then this player lets go and Live TV closes (most providers allow one connection at a time).
     */
    fun watchOnHome() {
        val ch = playing ?: return
        if (catchup != null || recordingFile != null) {
            view.notices.flash(Ui.tr("Só canais ao vivo", "Live channels only"))
            return
        }
        val src = source ?: ch
        val format = chosenFormat()
        val app = applicationContext
        io.execute {
            val url: String
            try {
                url = Xtream.resolve(app, Xtream.streamUrl(app, src, format))!!
            } catch (e: IOException) {
                main.post { view.notices.flash(Ui.tr("O portal não deu o endereço do canal", "The portal didn't give the channel's address")) }
                return@execute
            }
            val mime = Xtream.mime(app, url, format)
            val put = LiveHome.putMini(app, url, mime, ch)
            main.post {
                if (!put) {
                    view.notices.flash(Ui.tr("Não deu para abrir no início", "Couldn't open it on Home"))
                    return@post
                }
                if (shift != null) endShift()
                releasePlayer()
                try {
                    startActivity(Intent(this, com.glasslauncher.tv.MainActivity::class.java).putExtra("mini_live", true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: RuntimeException) {
                    AppLog.w("live: couldn't open the home screen: " + e.message)
                }
                finish()
            }
        }
    }

    /** Plays a recording from its file, like a past program (pause, skip, LIVE back to its channel): on from where it was left. */
    fun playRecording(r: LiveRecordings.Rec) {
        playRecording(r, LiveRecordingPlaces.start(LiveRecordingPlaces.of(this, r.id)))
    }

    fun playRecording(r: LiveRecordings.Rec, from: Long) {
        var ch = find(r.ch!!.id)
        if (ch == null) ch = r.ch      // a channel the provider no longer has: its recording still plays
        val channel: Xtream.Channel = ch!!
        if (familyBlocks(Runnable { playRecording(r, from) })) return
        val p = Xtream.Program()
        p.start = r.start
        p.end = r.end
        p.title = r.title
        p.about = r.about
        if (locked(channel) || ratedLocked(p)) {
            view.askPin({ unlocked = true; playRecording(r, from) }, null)
            return
        }
        endShift()
        leftCatchup()
        if (playing != null && playing!!.id != channel.id) previous = playing
        if (playing == null || playing!!.id != channel.id) {
            chosenSource = -1
            rollingFailed = false
        }
        playing = channel
        source = null
        failed.clear()
        reconnects = 0
        catchup = p
        recordingFile = r.file
        recordingId = r.id
        growing = if (LiveRecordings.RECORDING == r.state && !r.fetch && !LiveRecordings.interrupted(r, System.currentTimeMillis())) r.id else null
        startId++
        waited = false
        triedOther = waited
        format = "ts"
        startCatchup(from)
        view.showBanner(channel)
        if (growing == null) findBreaks(r.file!!)        // once it's all there
    }

    // MARK: - A recording's ad breaks

    private var breaks: List<LongArray>? = null
    private var offeredBreak: LongArray? = null

    /** The recording's ad breaks: kept from before, else listened for now (an older recording). */
    private fun findBreaks(file: String) {
        breaks = null
        offeredBreak = null
        main.removeCallbacks(breakTick)
        if (!LiveOptions.adBreaks(this)) return
        // On its own thread: an old recording is listened to for a minute or more, and the channel list waited for it.
        listening.execute {
            var found: List<LongArray>? = LiveBreaks.saved(file)
            if (found == null) {
                try {
                    found = LiveBreaks.analyze(file)
                } catch (e: Exception) {
                    AppLog.w("breaks: " + e.message)
                }
            }
            val result = found
            main.post {
                if (file != recordingFile) return@post
                breaks = result
                main.removeCallbacks(breakTick)
                main.post(breakTick)
            }
        }
    }

    /** Once a second while a recording plays: arriving in a break, the card (or the skip, with Skip breaks on). */
    private val breakTick: Runnable = object : Runnable {
        override fun run() {
            if (recordingFile == null || breaks == null || breaks!!.isEmpty()) return
            if (player != null && player!!.isPlaying) {
                val b = LiveBreaks.at(breaks!!, player!!.currentPosition)
                if (b != null && b !== offeredBreak) {
                    offeredBreak = b
                    val end = b[1]
                    val left = Math.max(1, (end - player!!.currentPosition) / 1000)
                    val how = if (left >= 60) (left / 60).toString() + Ui.tr(" min ", " min ") + left % 60 + " s" else "$left s"
                    if (LiveOptions.adBreaksAuto(this@Live)) {
                        player!!.seekTo(end)
                        view.notices.flash(Ui.tr("Intervalo pulado", "Ad break skipped"))
                    } else {
                        view.notices.card(Ui.tr("Intervalo comercial", "Ad break"), how, Ui.tr("OK para pular", "OK to skip"), Runnable {
                            if (player != null && recordingFile != null) player!!.seekTo(end)
                        })
                    }
                }
            }
            main.postDelayed(this, 1000)
        }
    }

    /** Whether what plays is a recording. */
    fun recorded(): Boolean {
        return recordingFile != null
    }

    /** The past program playing, or null (the channel live). */
    fun catchup(): Xtream.Program? {
        return catchup
    }

    /**
     * A past program or a recording reached its end (NOW's, YouTube TV's Up next): the next one plays in a few
     * seconds unless the card is dismissed (then the channel live): a recording's next of the same show, a past
     * program's next on the channel from the catch-up, or the channel live when its next is on now.
     */
    /** Whether this past program's end was seen (Up next shows once); endWatch looks every second. */
    private var endSeen = false
    private val endWatch: Runnable = object : Runnable {
        override fun run() {
            // Some providers' catch-up runs on past the show (longer than it): its end is the guide's, then.
            if (player == null || catchup == null || endSeen) return
            val length = length()
            if (player!!.isPlaying && length > 60_000 && position() >= length) {
                endSeen = true
                upNext()
                return
            }
            offerNext(length)
            // Its place kept as it plays, not only when it's left: a crash or a power cut loses a minute, not the place.
            val up = SystemClock.uptimeMillis()
            if (recordingFile != null && player!!.isPlaying && catchupPending < 0 && up - placeKeptAt > 60_000) {
                placeKeptAt = up
                keepRecordingPlace(false)
            }
            if (recordingFile == null && playing != null && player!!.isPlaying && catchupPending < 0 && up - placeKeptAt > 60_000) {
                placeKeptAt = up
                val ch = playing!!
                val p = catchup!!
                val at = position()
                val app = applicationContext
                io.execute { LiveResume.playing(app, ch, p, at, length) }
            }
            main.postDelayed(this, 1000)
        }
    }
    private var placeKeptAt: Long = 0

    /** What plays after the past show or recording on: its title, its button's words, and playing it. */
    private class Following(@JvmField val title: String?, @JvmField val sub: String, @JvmField val label: String, @JvmField val play: Runnable)

    /** Offered in the corner card (nextOn), or turned down there (nextRefused). */
    private var nextOn: Following? = null
    private var nextRefused = false
    private var nextTick: Runnable? = null

    private fun resetNext() {
        nextOn = null
        nextRefused = false
        if (nextTick != null) main.removeCallbacks(nextTick!!)
        nextTick = null
        view.nextCard.hide()
    }

    /** The show after this one, null for none (or its guide isn't here yet). */
    private fun following(): Following? {
        if (playing == null || catchup == null) return null
        val ch = playing!!
        val p = catchup!!
        val now = System.currentTimeMillis()
        if (recordingFile != null) {
            var best: LiveRecordings.Rec? = null
            for (r in LiveRecordings.all(this)) {
                if (LiveRecordings.DONE != r.state || r.file!! == recordingFile || !r.title.equals(p.title, ignoreCase = true) ||
                    r.start <= p.start) continue
                if (best == null || r.start < best.start) best = r
            }
            if (best == null) return null
            val next: LiveRecordings.Rec = best
            return Following(next.title, Ui.tr("Gravado", "Recorded") + "  ·  " + view.nameWithCountry(ch), Ui.tr("Assistir", "Play now"),
                Runnable { playRecording(next) })
        }
        val n = LiveCatchup.after(view.guideShows.programsOf(ch), p.start, p.end) ?: return null
        if (n.start <= now && n.end > now) {        // on now: the channel live
            return Following(n.title, Ui.tr("Agora", "Now") + "  ·  " + view.nameWithCountry(ch), Ui.tr("Assistir ao vivo", "Watch live"),
                Runnable { backToLive() })
        }
        if (n.end <= now && LiveView.replayable(ch, n, now)) {
            return Following(n.title, Ui.time(n.start) + "  ·  " + view.nameWithCountry(ch), Ui.tr("Assistir", "Play now"),
                Runnable { playCatchup(ch, n) })
        }
        return null
    }

    private var hasFollowing = false
    private var followingAt: Long = 0
    private var followingOf: Xtream.Program? = null

    /** Whether there's a show after this one (looked up now and then: the recordings are files). */
    fun hasFollowing(): Boolean {
        val up = SystemClock.uptimeMillis()
        if (followingOf !== catchup || up - followingAt > (if (hasFollowing) 30_000 else 3_000)) {
            followingOf = catchup
            followingAt = up
            hasFollowing = following() != null
        }
        return hasFollowing
    }

    /** Next show, on the bar. */
    fun playFollowing() {
        val f = following() ?: return
        resetNext()
        f.play.run()
    }

    /** The corner card in the last seconds, counting down to the end; gone when skipped back from it. */
    private fun offerNext(length: Long) {
        if (LiveOptions.catchupNext(this) != LiveOptions.NEXT_CARD || catchupPending >= 0 || skipTo >= 0 || endSeen) return
        val left = length - position()
        if (length < 60_000 || recordingFile == null && catchup!!.end > System.currentTimeMillis()) return
        if (left > 12_000) {
            if (nextOn != null || nextRefused) resetNext()
            return
        }
        if (left <= 0 || left > 10_000 || nextRefused) return
        if (nextOn == null) {
            nextOn = following()
            if (nextOn == null) return
            showNextCard(Math.ceil(left / 1000.0).toInt())
        }
        view.nextCard.left(Math.ceil(left / 1000.0).toInt())
    }

    private fun showNextCard(seconds: Int) {
        val f = nextOn!!
        view.nextCard.show(f.title, f.label, seconds, Runnable {
            resetNext()
            f.play.run()
        }, Runnable {
            nextRefused = true
            nextOn = null
            if (endSeen) backToLive()      // over already
        })
    }

    /** The end, with the corner card: what it offered; not offered in time, offered now, for a few seconds. */
    private fun endWithCard(f: Following?) {
        if (nextRefused) {
            resetNext()
            backToLive()
            return
        }
        if (nextOn != null) {
            val play = nextOn!!.play
            resetNext()
            play.run()
            return
        }
        nextOn = f
        val seconds = intArrayOf(10)
        val p = catchup
        showNextCard(seconds[0])
        nextTick = Runnable {
            if (catchup !== p || nextOn !== f || nextRefused) return@Runnable
            if (--seconds[0] <= 0) {
                resetNext()
                f!!.play.run()
                return@Runnable
            }
            view.nextCard.left(seconds[0])
            main.postDelayed(nextTick!!, 1000)
        }
        main.postDelayed(nextTick!!, 1000)
    }

    private fun upNext() {
        upNext(6)
    }

    /** `tries`: seconds left to wait for the channel's guide (from Home, it may still be loading). */
    private fun upNext(tries: Int) {
        if (playing == null || catchup == null) return
        val ch = playing!!
        val p = catchup!!
        val how = LiveOptions.catchupNext(this)
        if (how == LiveOptions.NEXT_OFF) {
            backToLive()
            return
        }
        if (how == LiveOptions.NEXT_CARD && (nextRefused || nextOn != null)) {
            endWithCard(null)
            return
        }
        val f = following()
        if (f == null && recordingFile == null && tries > 0) {
            val list: List<Xtream.Program>? = view.guideShows.programsOf(ch)
            if (list == null || list.isEmpty()) {
                main.postDelayed({ if (playing === ch && catchup === p) upNext(tries - 1) }, 1000)
                return
            }
        }
        if (f == null) backToLive()
        else if (how == LiveOptions.NEXT_CARD) endWithCard(f)
        else view.notices.upNext(f.title, f.sub, f.label, f.play, Runnable { backToLive() })
    }

    /** From a past program back to its channel live. */
    fun backToLive() {
        setSpeeding(false)
        if (shift != null && rolling && playing != null) {      // Rewind any channel: the buffer's newest, kept
            atLive = true
            playShift(Math.max(shift!!.oldest(), shift!!.newest() - LiveOptions.liveReserve(this) * 1000L))      // not with nothing in hand
            view.showBanner(playing)
            return
        }
        if (growing() != null && streamsFullFor(playing)) {      // its newest: live would come from the recording again
            if (length() - position() > 20_000) startCatchup(Math.max(0, length() - 8_000))
            return
        }
        if (playing != null) play(playing!!)
    }

    /** Watching a recording as it's made because no stream is to spare, and at its newest: that's live here. */
    fun asLive(): Boolean {
        return growing() != null && streamsFullFor(playing) && length() - position() <= 30_000
    }

    /** Whether live on `ch` would come from its recording (streamsFull). */
    private fun streamsFullFor(ch: Xtream.Channel?): Boolean {
        if (ch == null || LiveOptions.streamLimit(this) != LiveOptions.LIMIT_ASKS) return false
        val recs = LiveStreams.recording(this)
        if (!LiveStreams.over(recs.size, 1, Xtream.knownMax(this))) return false
        for (r in recs) if (r.ch!!.id == ch.id && !r.fetch) return true
        return false
    }

    /** How far into the past program (ms) and how long it is (the stream's length, else the guide's). */
    fun position(): Long {
        if (skipTo >= 0) return skipTo     // skips on their way: where they go
        if (shift != null) return Math.max(0, shiftAt() - shift!!.oldest())
        val pl = player ?: return 0
        val at = Math.max(0, pl.currentPosition)
        // A past program: from where its address starts (till it plays, where it's going).
        return if (catchup == null) at else Math.max(0, LiveCatchup.shown(catchupPending, catchupBase, at))
    }

    fun length(): Long {
        if (shift != null) return Math.max(1000, shift!!.newest() - shift!!.oldest())
        if (growing() != null) return Math.max(1000, Math.min(System.currentTimeMillis(), catchup!!.end) - catchup!!.start)
        val d = if (player == null) C.TIME_UNSET else player!!.duration
        val guide = if (catchup == null) 0 else catchup!!.end - catchup!!.start
        val total = if (d == C.TIME_UNSET || d <= 0) guide else (if (catchup == null) 0 else catchupBase) + d
        // A provider's says it's far longer than the show (a day and more), or shorter: then the guide's length.
        if (guide > 0 && recordingFile == null) return LiveCatchup.length(total, guide)
        return total
    }

    fun paused(): Boolean {
        if (shift != null && !shiftPlaying) return true
        return player != null && !player!!.playWhenReady
    }

    /** Play/pause: a past program or a recording as it is; live TV pauses into the TV's own buffer (LiveTimeshift). */
    fun togglePause() {
        val pl = player ?: return
        if (skipTo >= 0) {      // skips on their way: there first
            main.removeCallbacks(applySkip)
            applySkip.run()
        }
        if (catchup == null && shift == null && playing != null) {
            startShift()
            return
        }
        if (shift != null && !shiftPlaying) {
            playShift(if (shift!!.oldest() > shiftFrom) shift!!.oldest() else shiftFrom)
            return
        }
        if (rolling && pl.playWhenReady) atLive = false     // paused in the buffer: behind live from now
        pl.playWhenReady = !pl.playWhenReady
        main.removeCallbacks(haPause)
        main.postDelayed(haPause, 600)
    }

    /** Home Assistant (Events: All): paused or playing again, once it has settled. */
    private var haPaused: Boolean? = null
    private val haPause: Runnable = object : Runnable {
        override fun run() {
            if (playing == null) return
            val now = paused()
            if (haPaused != null && haPaused == now) return
            haPaused = now
            val what = if (recordingFile != null) "recording" else if (catchup != null) "catchup" else "live"
            val p = if (catchup != null) catchup else onNowOf(playing)
            com.glasslauncher.tv.data.HaEvents.paused(this@Live, now, what, if (p == null) "" else p.title, view.numberAndName(playing, " "))
        }
    }

    /** A backup brought back: the reminders armed again, the look read again, and Live TV starts over with it all. */
    fun restored() {
        LiveSchedule.armAll(this)
        LiveSeries.arm(this)
        LiveTheme.load(this)
        recreate()
    }

    private var followSynced = false

    /** Who's watching was asked since Live TV opened (once). */
    private var profileAsked = false

    /** Another profile watches: its favorites, History and Continue watching (and, Kids, its channels only). */
    fun switchProfile(id: String?) {
        LiveProfiles.switchTo(this, id)
        LiveTheme.load(this)       // each profile its own style
        LiveTheme.applyFonts(this)
        view.restyle()
        relist()       // the list read again (off the screen's thread): its favorites, and Kids' channels
        view.historyChanged()
    }

    /** Whether live TV is paused or playing behind live (from the TV's own buffer). */
    fun shifted(): Boolean {
        return shift != null && !(rolling && atLive)       // Rewind any channel's buffer at live: that's live
    }

    /** How far behind live it plays (ms). */
    fun behind(): Long {
        return if (shift == null) 0 else Math.max(0, shift!!.newest() - shiftAt())
    }

    /** The moment playing now (the stream's clock), behind live. */
    private fun shiftAt(): Long {
        if (shift == null) return 0
        if (!shiftPlaying || player == null) return shiftFrom
        return shiftFrom + Math.max(0, player!!.currentPosition)
    }

    /** The sound's own time (LiveStamp) where the player's 0 is in the buffer; -1: not read. */
    @Volatile private var shiftStamp = -1L
    @Volatile private var shiftOffset = 0L

    private fun stampNow(): Long = if (shiftStamp < 0 || !shiftPlaying || player == null) -1 else shiftStamp + Math.max(0, player!!.currentPosition)

    /**
     * Rewind any channel (Live TV › Settings): the channel plays through the TV's own buffer from the start, its last
     * 15 minutes kept, so ◀ goes back on any channel. At live it shows as live; behind it, as paused live TV does.
     * The buffer not starting (no answer): the channel straight from the provider instead, this time.
     */
    private fun startRolling(ch: Xtream.Channel) {
        endShift()
        // Opened early for this very stream (Live TV opening): taken on, already connected; else closed first (the
        // account's streams are few).
        val pre = early
        early = null
        val kept = LiveKeep.take(Xtream.streamUrl(this, source!!, "ts"))
        if (kept != null) {
            AppLog.w("live: " + ch.name + ": goes on with the stream kept playing")
            pre?.stop()
            shift = kept.shift
            if (kept.start > 0) {      // still playing on the home screen: on from there the moment it gets to it
                loadGuard?.holdUntil = kept.start
                soundMine(false)
            }
        } else if (pre != null && earlyUrl == Xtream.streamUrl(this, source!!, "ts") && pre.failure() == null) {
            AppLog.w("live: " + ch.name + ": its stream was opened early")
            shift = pre
        } else {
            pre?.stop()
            shift = LiveTimeshift(this, source, LiveTimeshift.ROLLING_MS)
        }
        shift!!.shownAs = ch
        val mine = shift!!
        mine.onDrop = Runnable { main.post {
            if (shift !== mine || player == null) return@post
            mine.inHand(player!!.totalBufferedDuration)
            AppLog.w("live: " + ch.name + ": dropped with " + player!!.totalBufferedDuration + " ms in hand")
        } }
        earlyUrl = null
        // For next time: this stream, opened again as Live TV opens if it's still the channel (earlyFromLast).
        source?.let { s -> prefs().edit().putInt("earlyFor", ch.id).putInt("earlyId", s.id).putString("earlyUrl", s.url)
            .putString("earlyCat", s.category).apply() }
        rolling = true
        atLive = true
        view.setStatus("")
        view.tuning()
        // A few seconds in hand before the first go (live, through the TV's buffer): see LiveOptions.Unstuck.startMs.
        // (Kept playing: there already.)
        if (loadGuard != null) loadGuard!!.startMs = if (kept == null) START_RESERVE_MS else 0
        // At the newest as it comes in (the player waits for the first of it); kept playing: a few seconds back, at once.
        if (kept != null && kept.start > 0) playShift(kept) else playShift(if (kept == null) 0 else kept.time)
        val s = shift
        main.postDelayed({
            if (shift === s && !s!!.started() && playing === ch) {
                AppLog.w("live: " + ch.name + ": the TV's buffer didn't start, playing it directly")
                endShift()
                rollingFailed = true
                start(ch)
            }
        }, 15_000)
    }

    /** Whether ◀ can go back in the TV's own buffer (Rewind any channel). */
    fun rolling(): Boolean {
        return shift != null && rolling
    }

    /** Pause on live TV: the player lets go of the stream and the TV keeps it from now (the picture stays). */
    private fun startShift() {
        shift = LiveTimeshift(this, source ?: playing)     // the stream that was playing (a merged channel's)
        shiftFrom = 0
        shiftPlaying = false
        player!!.playWhenReady = false
        player!!.stop()      // its connection goes: the buffer's takes its place (one per account, often)
        view.setBuffering(false)
        view.tracksChanged()
        // The buffer couldn't start (no answer from the provider): live again.
        val s = shift
        main.postDelayed({
            if (shift === s && !s!!.started()) {
                view.notices.flash(if (s.failure() != null) s.failure() else Ui.tr("Não deu para pausar este canal", "Couldn't pause this channel"))
                play(playing!!)
            }
        }, 15_000)
    }

    /** Over what's missing from the stream, when it comes to it (LiveTimeshift.holeAt). */
    private val overHoles: Runnable = object : Runnable {
        override fun run() {
            val sh = shift ?: return
            val pl = player ?: return
            if (shiftPlaying && pl.playWhenReady && sh.hasHoles()) {
                val to = sh.holeAt(shiftFrom, shiftAt(), pl.playbackState == Player.STATE_BUFFERING)
                if (to >= 0) {
                    AppLog.w("live: " + playing?.name + ": over what's missing")
                    playShift(to)
                }
            }
            main.postDelayed(this, 250)
        }
    }

    /** Plays the buffer from moment `time` (the stream's clock; the player waits at the newest for what comes next). */
    private fun playShift(time: Long) = playShift(time, null)

    private fun playShift(join: LiveKeep.Join) = playShift(join.time, join)

    /** `join`: taken over from the home screen's window, from the exact moment it says. */
    private fun playShift(time: Long, join: LiveKeep.Join?) {
        val sh = shift ?: return
        val pl = player ?: return
        val offset = join?.offset ?: sh.offsetAt(time)
        shiftFrom = sh.timeAt(offset)
        shiftPlaying = true
        shiftStamp = -1
        shiftOffset = offset
        main.removeCallbacks(overHoles)
        main.postDelayed(overHoles, 250)
        val source = ProgressiveMediaSource.Factory(sh.sources(), if (join == null) extractors!! else LiveMidway(extractors!!))
            .createMediaSource(MediaItem.Builder().setUri("timeshift:$offset").setMimeType(MimeTypes.VIDEO_MP2T).build())
        wasReady = false
        view.setBuffering(true)
        if (join == null) pl.setMediaSource(source) else pl.setMediaSource(source, join.skip)
        pl.prepare()
        pl.play()
        view.tracksChanged()
    }

    // MARK: - Catching up (behind live, a little faster)

    private var speeding = false
    /** The channel whose sound (tunneled, or sent on as Dolby) can't be sped up. */
    private var speedRefused = -1

    fun speeding(): Boolean {
        return speeding
    }

    /** Whether the button does anything: behind live, and not refused. */
    fun canSpeed(): Boolean {
        return player != null && shift != null && shiftPlaying && !atLive && playing != null && speedRefused != playing!!.id &&
            !LiveOptions.tunneling(this) && behind() > 15_000
    }

    fun setSpeeding(on: Boolean) {
        if (player == null || speeding == on || on && !canSpeed()) return
        speeding = on
        player!!.setPlaybackSpeed(if (on) FASTER else 1f)
        main.removeCallbacks(speedWatchdog)
        if (on) main.postDelayed(speedWatchdog, 1500)
        view.tracksChanged()
    }

    /** Refused: said once. Near live: as fast as before, and live. */
    private val speedWatchdog: Runnable = object : Runnable {
        override fun run() {
            if (!speeding || player == null) return
            if (player!!.playbackParameters.speed < 1.1f) {
                speedRefused = if (playing == null) -1 else playing!!.id
                setSpeeding(false)
                if (LiveOptions.catchUpSpeed(this@Live) == LiveOptions.SPEED_BUTTON) {
                    view.notices.flash(Ui.tr("O som deste canal não acelera", "This channel's sound can't be sped up"))
                }
                return
            }
            if (shift == null || behind() < Math.max(6000, LiveOptions.liveReserve(this@Live) * 1000L)) {
                setSpeeding(false)
                if (rolling) atLive = true
                view.tracksChanged()
                return
            }
            main.postDelayed(this, 1000)
        }
    }

    /** Always: on its own, once it's playing behind. */
    private fun speedAlways() {
        if (LiveOptions.catchUpSpeed(this) == LiveOptions.SPEED_ALWAYS && !paused()) setSpeeding(true)
    }

    /** The pause over: the buffer stops and goes (the caller plays what's next). */
    private fun endShift() {
        setSpeeding(false)
        atLive = false
        rolling = atLive
        if (shift == null) return
        shift!!.stop()
        shift = null
        shiftPlaying = false
    }

    /**
     * Skips `ms` (back when negative) in the past program, or behind live. Presses in a row add up and go once they
     * stop (each would otherwise open the stream again); held, the steps grow. False when nothing can skip.
     */
    fun skip(ms: Long): Boolean {
        if (player == null || shift == null && catchup == null) return false
        val up = SystemClock.uptimeMillis()
        skipRun = if (up - skipLast < 700 && (ms > 0) == (skipStep > 0)) skipRun + 1 else 0
        skipLast = up
        skipStep = ms
        val step = ms * (if (skipRun >= 12) 6 else if (skipRun >= 5) 3 else 1)
        // At the buffer's start, pressed again: on into the provider's catch-up.
        if (ms < 0 && rolling && skipRun == 0 && skipTo < 0 && position() < 4000 && view.rewindInto(System.currentTimeMillis() - length(), -ms)) return true
        if (skipTo < 0) skipFrom = position()
        var to = Math.max(0, (if (skipTo >= 0) skipTo else position()) + step)
        val end = length()
        val now = System.currentTimeMillis()
        val airing = shift == null && recordingFile == null && catchup!!.end > now
        // Behind live (the pause, or a show still on): up to live. Over: up to its last second.
        if (shift != null) to = Math.min(to, end)
        else if (airing) to = Math.min(to, now - catchup!!.start)
        else if (end > 0) to = Math.min(to, end - 1000)
        skipTo = to
        skipOn = if (shift != null) shift else catchup
        if (rolling) atLive = false        // the buffer, behind live (past its newest, applySkip goes back to live)
        main.removeCallbacks(applySkip)
        main.postDelayed(applySkip, if (minuteSkips()) 1000 else 600)     // a new address for each stop: wait for the last press
        return true
    }

    private var skipStep: Long = 0
    private var skipFrom: Long = 0

    /** Where the skips under way started from. */
    fun skipStart(): Long {
        return skipFrom
    }

    /** A provider's past show: it moves by the minute, by opening the address again (LiveCatchup). */
    fun minuteSkips(): Boolean {
        return catchup != null && shift == null && recordingFile == null
    }

    /** Where the skips pressed so far will land, -1 for none under way. */
    fun skipTarget(): Long {
        return skipTo
    }

    /** To that place in the past show at once (Moments). */
    fun jump(to: Long) {
        if (catchup == null) return
        skipTo = Math.max(0, to)
        skipOn = catchup
        main.removeCallbacks(applySkip)
        main.post(applySkip)
    }

    /** The skips pressed, done: a seek, the stream again from the minute when it can't seek, or live at the end. */
    private val applySkip: Runnable = Runnable {
        val to = skipTo
        skipTo = -1
        if (to < 0 || player == null) return@Runnable
        if (shift != null) {
            if (skipOn !== shift) return@Runnable
            if (shift!!.oldest() + to >= shift!!.newest() - Math.max(4000, LiveOptions.liveReserve(this) * 1000L)) {     // past the newest: live again
                backToLive()
                return@Runnable
            }
            val wasPaused = paused()
            playShift(shift!!.oldest() + to)
            if (wasPaused) player!!.playWhenReady = false      // still paused, at the new moment
            return@Runnable
        }
        if (catchup == null || skipOn !== catchup) return@Runnable
        val now = System.currentTimeMillis()
        if (recordingFile == null && catchup!!.end > now && to >= now - catchup!!.start - 5000) {    // caught up: live
            backToLive()
            return@Runnable
        }
        if (growing() != null) {
            startCatchup(Math.max(0, Math.min(to, length() - 8_000)))
            return@Runnable
        }
        if (recordingFile != null) {
            player!!.seekTo(Math.max(0, to))
            return@Runnable
        }
        // The address again, from the minute `to` is in (LiveCatchup).
        startCatchup(LiveCatchup.skip(catchup!!.start, to, position()))
    }

    /** The video at its own shape, as large as the screen allows (letterboxed or pillarboxed). */
    private fun fit(size: VideoSize) {
        if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
        layoutVideo(false)
    }

    /**
     * The guide shows the playing channel in a window at the top right (LiveView.P_*), otherwise full screen: the
     * video glides between the two (YouTube TV's way).
     */
    fun setPreview(on: Boolean) {
        if (preview == on) return
        preview = on
        layoutVideo(true)
    }

    /** The guide's window moves right by `dx` (1920 space) while its groups are beside it. */
    /** The window of a section in Settings {x, y, width, height} in the 1920 space; null: wherever else it belongs. */
    private var settingsWindow: FloatArray? = null

    fun setWindow(box: FloatArray?) {
        if (box == null && settingsWindow == null) return
        if (box != null && Arrays.equals(box, settingsWindow)) return
        settingsWindow = box
        layoutVideo(true)
    }

    /** The channel list's window for the picture, the same way; null: it isn't open. */
    private var beside: FloatArray? = null

    fun setBeside(box: FloatArray?) {
        if (box == null && beside == null || box != null && Arrays.equals(box, beside)) return
        beside = box
        layoutVideo(true)
    }

    private var small = false

    /** The picture beside the player's card (Smaller picture beside cards), or full screen again. */
    fun setSmall(on: Boolean) {
        if (small == on) return
        small = on
        layoutVideo(true)
    }

    /** The guide's video window moved (another style's layout): the video goes there. */
    fun layoutChanged() {
        layoutVideo(false)
    }

    fun shiftPreview(dx: Float) {
        if (previewDx == dx) return
        previewDx = dx
        if (preview) layoutVideo(true)
    }

    private var previewDx = 0f

    /**
     * The video at its own shape, as large as the screen allows (letterboxed or pillarboxed). In the guide's window it
     * keeps that layout and is scaled and moved there: a transform, so the move animates without a relayout.
     */
    /** Where the whole video is on the screen (past its edges when zoomed): left, top, right, bottom. */
    fun videoPlace(): FloatArray {
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        if (lp.width <= 0 || lp.height <= 0) return floatArrayOf(0f, 0f, root.width.toFloat(), root.height.toFloat())
        return floatArrayOf(lp.leftMargin.toFloat(), lp.topMargin.toFloat(), (lp.leftMargin + lp.width).toFloat(), (lp.topMargin + lp.height).toFloat())
    }

    private fun layoutVideo(animate: Boolean) {
        val sw = root.width
        val sh = root.height
        if (sw <= 0) {
            root.post { layoutVideo(false) }
            return
        }
        // In the guide's window always all of it; full screen, as picked (Picture: fit, zoom or stretch).
        val mode = if (preview || settingsWindow != null || beside != null || small) FIT else aspectMode()
        var vw = sw
        var vh = Math.round(sw / aspect)
        if (mode == STRETCH) {
            vh = sh
        } else if (if (mode == FIT) vh > sh else vh < sh) {
            vh = sh
            vw = Math.round(sh * aspect)
        }
        val left = (sw - vw) / 2
        val top = (sh - vh) / 2
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        if (lp.width != vw || lp.height != vh || lp.leftMargin != left || lp.topMargin != top) {
            lp.width = vw
            lp.height = vh
            lp.gravity = Gravity.TOP or Gravity.START
            lp.leftMargin = left
            lp.topMargin = top
            surface.layoutParams = lp
        }
        var s = 1f
        var tx = 0f
        var ty = 0f
        val w = settingsWindow ?: beside
        if (w != null) {
            val k = sw / 1920f
            val bx = w[0] * k
            val by = w[1] * k
            val bw = w[2] * k
            val bh = w[3] * k
            s = Math.min(bw / vw, bh / vh)
            tx = bx + (bw - vw * s) / 2 - left
            ty = by + (bh - vh * s) / 2 - top
        } else if (small && !preview) {
            val k = sw / 1920f
            val bx = SMALL[0] * k
            val by = SMALL[1] * k
            val bw = SMALL[2] * k
            val bh = SMALL[3] * k
            s = Math.min(bw / vw, bh / vh)
            tx = bx + (bw - vw * s) / 2 - left
            ty = by + (bh - vh * s) / 2 - top
        } else if (preview) {
            val k = sw / 1920f
            val bx = (LiveGuideLayout.P_X + previewDx) * k
            val by = LiveGuideLayout.P_Y * k
            val bw = LiveGuideLayout.P_W * k
            val bh = LiveGuideLayout.P_H * k
            s = Math.min(bw / vw, bh / vh)
            tx = bx + (bw - vw * s) / 2 - left
            ty = by + (bh - vh * s) / 2 - top
        }
        surface.pivotX = 0f
        surface.pivotY = 0f
        surface.animate().cancel()
        if (animate) {
            surface.animate().scaleX(s).scaleY(s).translationX(tx).translationY(ty).setDuration(420)
                .setInterpolator(DecelerateInterpolator(2.2f)).start()
        } else {
            surface.scaleX = s
            surface.scaleY = s
            surface.translationX = tx
            surface.translationY = ty
        }
    }

    private fun prefs(): SharedPreferences {
        return getSharedPreferences("live-ui", MODE_PRIVATE)
    }
}
