@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Base64
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.util.Collections

/**
 * Live TV's own settings (Live TV > Settings): the stream format, the buffer, the categories hidden and the ones locked
 * behind the parental PIN. Only Live TV's process (:live) reads them, so SharedPreferences are fine; they belong to
 * the provider signed in and go with it (clear). The PIN is kept only as a salted hash.
 */
internal object LiveOptions {
    const val AUTO = "auto"
    const val TS = "ts"
    const val HLS = "m3u8"
    const val SMALL = -1
    const val NORMAL = 0
    const val LARGE = 1
    const val EXTRA = 2

    /** Settings back to their first values (Reset this section). */
    @JvmStatic
    fun forget(c: Context, vararg keys: String) {
        val e = sp(c).edit()
        for (k in keys) e.remove(k)
        e.apply()
    }

    private fun sp(c: Context): SharedPreferences {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_PRIVATE)
    }

    /** The settings as they are now, for another process than Live TV's (which changes them): the next ones read are fresh. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun reread(c: Context) {
        c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS)
    }

    /** "auto" (what the provider prefers), "ts" (MPEG-TS) or "m3u8" (HLS). */
    @JvmStatic
    fun format(c: Context): String {
        return sp(c).getString("format", AUTO)!!
    }

    @JvmStatic
    fun setFormat(c: Context, f: String?) {
        sp(c).edit().putString("format", f).apply()
    }

    /** The buffers, from the quickest to start to the steadiest. */
    @JvmField val BUFFERS = intArrayOf(SMALL, NORMAL, LARGE, EXTRA)

    /** SMALL, NORMAL, LARGE or EXTRA: how much video is loaded before it plays and after it stalls. */
    @JvmStatic
    fun buffer(c: Context): Int {
        return sp(c).getInt("buffer", NORMAL)
    }

    @JvmStatic
    fun setBuffer(c: Context, b: Int) {
        sp(c).edit().putInt("buffer", b).apply()
    }

    /** The one `by` steps on from `buffer`, going round. Pure. */
    @JvmStatic
    fun nextBuffer(buffer: Int, by: Int): Int = BUFFERS[Math.floorMod(BUFFERS.indexOf(buffer) + by, BUFFERS.size)]

    /**
     * In hand (ms) before a channel just tuned first plays through the TV's own buffer. SMALL: nothing more than the
     * player's own half a second, for going through the channels fast; a late lot from the provider may stop it once. Pure.
     */
    @JvmStatic
    fun startReserve(buffer: Int): Long = if (buffer == SMALL) 0 else 5_000L

    /**
     * The buffer {min, max, to start, after a stall} (ms): SMALL shows the picture sooner, LARGE and EXTRA have more before
     * starting and after a stall, for connections that stall. As much is loaded ahead with every one. Recordings (local files) get the same: media3 1.11's own for
     * local files loads again only under 1 s buffered, and this TV's video decoder stops with a few seconds still queued,
     * so a recording stopped for good at 49 s (2.7 s buffered, never loading again). Pure.
     */
    @JvmStatic
    fun bufferMs(buffer: Int): IntArray {
        if (buffer == SMALL) return intArrayOf(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS, 500, 1_000)
        if (buffer == LARGE) return intArrayOf(30_000, 60_000, 5_000, 10_000)
        if (buffer == EXTRA) return intArrayOf(50_000, 120_000, 10_000, 20_000)
        return intArrayOf(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
    }

    @JvmStatic
    fun loadControl(buffer: Int): Unstuck {
        val ms = bufferMs(buffer)
        return Unstuck(DefaultLoadControl.Builder()
            .setBufferDurationsMs(ms[0], ms[1], ms[2], ms[3])
            .setBufferDurationsMsForLocalPlayback(ms[0], ms[1], ms[2], ms[3])
            .build())
    }

    /**
     * Media3's buffer, except where it deadlocks: full in bytes with under half a second to play (a catch-up stream
     * whose audio comes far behind its picture, or a track that sends nothing for a while), it stopped loading and
     * never started playing ("Target buffer size reached with less than 500ms of buffered media data", for good).
     * Then it goes on loading, up to a hard cap; past that, the stream watch recovers it.
     */
    class Unstuck(private val d: LoadControl) : LoadControl {
        /**
         * When it last found itself full with nothing to play (uptime ms; 0: not now). A UK channel's catch-up that
         * moves its sound to a new track mid-stream (stereo to surround, a programme in) leaves the old one silent
         * for good: the picture fills the buffer and nothing ever plays. The stream watch reopens it from there.
         */
        @JvmField @Volatile var starvedSince: Long = 0

        override fun onPrepared(p: PlayerId) { d.onPrepared(p) }

        override fun onTracksSelected(p: LoadControl.Parameters, g: TrackGroupArray,
                                      s: Array<ExoTrackSelection?>) { d.onTracksSelected(p, g, s) }

        override fun onStopped(p: PlayerId) { d.onStopped(p) }

        override fun onReleased(p: PlayerId) { d.onReleased(p) }

        override fun getAllocator(p: PlayerId): Allocator {
            return d.getAllocator(p)
        }

        override fun getBackBufferDurationUs(p: PlayerId): Long { return d.getBackBufferDurationUs(p) }

        override fun retainBackBufferFromKeyframe(p: PlayerId): Boolean {
            return d.retainBackBufferFromKeyframe(p)
        }

        /**
         * Live: how much to have in hand before going on after running out (0: as Media3 does). Providers send a few
         * seconds at a time, sometimes late: going on with just one lot, the next late one stops it again.
         */
        @JvmField @Volatile var reserveMs: Long = 0
        /** The longest it waits for it: longer when it has grown. */
        @JvmField @Volatile var holdMs: Long = HOLD_MS
        private var readySince: Long = 0
        /** It holds all it may: no more of the reserve would come. */
        @Volatile private var full = false
        /** It could go on, and waits for the rest of the reserve. */
        @JvmField @Volatile var holding = false

        /** Not before this moment (uptime): it goes on where the other window's player is then (LiveKeep). */
        @JvmField @Volatile var holdUntil: Long = 0

        /**
         * Live, starting (a channel just tuned): how much to have in hand before the first go (0: as Media3 does). Going
         * on with Media3's two and a half seconds, the provider's next lot came late nearly every time: two or three
         * seconds stopped just after the picture came, then the reserve anyway.
         */
        @JvmField @Volatile var startMs: Long = 0

        override fun shouldStartPlayback(p: LoadControl.Parameters): Boolean {
            if (!p.rebuffering && SystemClock.uptimeMillis() < holdUntil) {
                holding = true
                return false
            }
            val yes = d.shouldStartPlayback(p)
            if (yes && !p.rebuffering && startMs > 0) {
                val up = SystemClock.uptimeMillis()
                if (readySince == 0L) readySince = up
                holding = !goOnStarting(p.bufferedDurationUs / 1000, startMs, up - readySince)
                if (!holding) readySince = 0
                return !holding
            }
            if (!yes || !p.rebuffering) {
                readySince = 0
                holding = false
                return yes
            }
            val up = SystemClock.uptimeMillis()
            if (readySince == 0L) readySince = up
            holding = !full && !goOn(p.bufferedDurationUs / 1000, reserveMs, up - readySince, holdMs)
            if (!holding) readySince = 0
            return !holding
        }

        override fun shouldContinueLoading(p: LoadControl.Parameters): Boolean {
            full = false
            if (d.shouldContinueLoading(p)) { starvedSince = 0; return true }
            full = p.bufferedDurationUs >= 500_000
            if (p.bufferedDurationUs >= 500_000) { starvedSince = 0; return false }
            if (starvedSince == 0L) starvedSince = SystemClock.uptimeMillis()
            return d.getAllocator(p.playerId).totalBytesAllocated < CAP
        }

        /** Full with nothing to play for longer than `ms`. */
        fun starved(ms: Long): Boolean {
            val at = starvedSince
            return at > 0 && SystemClock.uptimeMillis() - at > ms
        }

        companion object {
            /** All the player may hold while stuck like that (Media3's own target for video is about 130 MB). */
            const val CAP = 192 * 1024 * 1024

            /** The longest it waits for the rest. */
            const val HOLD_MS = 7_000L

            /** The longest the first go waits for its reserve. */
            const val START_HOLD_MS = 4_000L

            /** Whether to start with `buffered`, having waited `waited` since Media3 would have. Pure. */
            @JvmStatic
            fun goOnStarting(buffered: Long, reserve: Long, waited: Long): Boolean {
                return buffered >= reserve || waited >= START_HOLD_MS
            }

            /** Whether to go on with `buffered`, having waited `waited` since it could have. Pure. */
            @JvmStatic
            fun goOn(buffered: Long, reserve: Long, waited: Long, hold: Long = HOLD_MS): Boolean {
                return buffered >= reserve || waited >= hold
            }

            /** The reserve after running out `times` in the last minutes: half as much again each time after the first. Pure. */
            @JvmStatic
            fun grown(reserve: Long, times: Int): Long {
                var r = reserve
                for (i in 1 until times) r = r * 3 / 2
                return maxOf(reserve, minOf(r, LONGEST_RESERVE_MS))
            }

            private const val LONGEST_RESERVE_MS = 24_000L
        }
    }

    // MARK: - Playback

    /** Auto frame rate: the screen switches to a refresh rate matching the video (when the stream tells its own). */
    /** Live TV through the TV's own buffer (its last 15 minutes): ◀ goes back on any channel, catch-up or not. */
    /** At a past show's end: the next one offered in a corner card, in the full panel, or not at all (live). */
    const val NEXT_CARD = 0
    const val NEXT_PANEL = 1
    const val NEXT_OFF = 2

    @JvmStatic
    fun catchupNext(c: Context): Int {
        return sp(c).getInt("catchupNext", NEXT_CARD)
    }

    @JvmStatic
    fun setCatchupNext(c: Context, how: Int) {
        sp(c).edit().putInt("catchupNext", how).apply()
    }

    @JvmField val RESERVES = intArrayOf(0, 4, 8, 12)

    /** Whether Live TV's pages stand on the picture behind Glassio's own (LiveTheme.ground). */
    @JvmStatic
    fun homeGround(c: Context): Boolean {
        return sp(c).getBoolean("homeGround", true)
    }

    /** Whether a channel that keeps running out waits for more in hand each time (Unstuck.grown). */
    @JvmStatic
    fun growReserve(c: Context): Boolean {
        return sp(c).getBoolean("growReserve", true)
    }

    /** Seconds kept in hand on live TV. */
    @JvmStatic
    fun liveReserve(c: Context): Int {
        return sp(c).getInt("liveReserve", 8)
    }

    @JvmStatic
    fun setLiveReserve(c: Context, seconds: Int) {
        sp(c).edit().putInt("liveReserve", seconds).apply()
    }

    /** Guide tags: all (0), live and new only (1), none (2); repeats worked out, wrong tags put right, premieres and finales. */
    @JvmStatic
    fun guideTags(c: Context): Int {
        return sp(c).getInt("guideTags", 0)
    }

    @JvmStatic
    fun setGuideTags(c: Context, which: Int) {
        sp(c).edit().putInt("guideTags", which).apply()
    }

    @JvmStatic
    fun workOutRepeats(c: Context): Boolean {
        return fresh(c, "workOutRepeats")
    }

    @JvmStatic
    fun correctTags(c: Context): Boolean {
        return fresh(c, "correctTags")
    }

    @JvmStatic
    fun premieres(c: Context): Boolean {
        return fresh(c, "premieres")
    }

    /** NEW and REPEAT checked against the day an episode first aired (TMDB); LIVE against the real kick-offs. */
    @JvmStatic
    fun dateTags(c: Context): Boolean {
        return fresh(c, "dateTags")
    }

    @JvmStatic
    fun kickTags(c: Context): Boolean {
        return fresh(c, "kickTags")
    }

    /** A reminder put off by this many minutes (0: not offered); the best channel for a match; the playlists' warnings. */
    @JvmField val SNOOZE = intArrayOf(5, 10, 0)

    @JvmStatic
    fun snooze(c: Context): Int {
        return sp(c).getInt("snooze", 5)
    }

    @JvmStatic
    fun setSnooze(c: Context, minutes: Int) {
        sp(c).edit().putInt("snooze", minutes).apply()
    }

    @Suppress("DEPRECATION")
    private fun fresh(c: Context, key: String): Boolean {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getBoolean(key, true)
    }

    @JvmStatic
    fun bestChannel(c: Context): Boolean {
        return fresh(c, "bestChannel")
    }

    @JvmStatic
    fun warnSwitch(c: Context): Boolean {
        return fresh(c, "warnSwitch")
    }

    @JvmStatic
    fun tellOthers(c: Context): Boolean {
        return fresh(c, "tellOthers")
    }

    /** The player: which buttons its live bar has (a bit each, LiveOverlay.BAR), where OK starts, what's on it, how long it stays. */
    @JvmStatic
    fun playerButtons(c: Context): Int {
        return LiveOverlay.chosen(sp(c).getInt("playerButtons", LiveOverlay.BAR_DEFAULT))
    }

    @JvmStatic
    fun setPlayerButtons(c: Context, bits: Int) {
        sp(c).edit().putInt("playerButtons", bits).apply()
    }

    @JvmStatic
    fun okOnBar(c: Context): Boolean {
        return sp(c).getBoolean("okOnBar", true)
    }

    /** What the stream is, beside the channel's name on the player: not at all (in the menu's Stream info only), its resolution, all of it. */
    const val BADGES_OFF = 0
    const val BADGES_ONE = 1
    const val BADGES_ALL = 2

    @JvmStatic
    fun streamBadges(c: Context): Int {
        val p = sp(c)
        if (p.contains("streamBadges")) return p.getInt("streamBadges", BADGES_ONE)
        // What it was: chosen in words or as badges, all of them.
        return if (p.getInt("streamDetails", if (p.getBoolean("streamLine", false)) 1 else 0) != 0) BADGES_ALL else BADGES_ONE
    }

    @JvmStatic
    fun setStreamBadges(c: Context, how: Int) {
        sp(c).edit().putInt("streamBadges", how).apply()
    }

    /** The next show after what's on, on the player's line. */
    fun timelineNext(c: Context): Boolean = sp(c).getBoolean("timelineNext", true)

    /** ◀ ▶ on the player's line only choose where: OK goes there. Off: it goes by itself once they stop. */
    fun seekOk(c: Context): Boolean = sp(c).getBoolean("seekOk", true)

    /** The show's picture in its menu, and on another channel's card. */
    @JvmStatic
    fun infoPicture(c: Context): Boolean {
        return sp(c).getBoolean("infoPicture", true)
    }

    /** The remote's Settings button while watching: the player's settings, or Glassio's Settings. */
    @JvmStatic
    fun settingsTray(c: Context): Boolean {
        return sp(c).getBoolean("settingsTray", true)
    }

    @JvmStatic
    fun troubleHelp(c: Context): Boolean {
        return sp(c).getBoolean("troubleHelp", true)
    }

    @JvmField val STAYS = intArrayOf(4, 6, 10, 15)

    /** Seconds. */
    @JvmStatic
    fun playerStays(c: Context): Int {
        return sp(c).getInt("playerStays", 6)
    }

    /** The buttons' order: LiveOverlay.BAR's, or as arranged in the settings. */
    @JvmStatic
    fun playerOrder(c: Context): IntArray {
        return LiveOverlay.order(sp(c).getString("playerOrder", "")!!)
    }

    @JvmStatic
    fun setPlayerOrder(c: Context, order: IntArray) {
        val b = StringBuilder()
        for (o in order) b.append(if (b.length > 0) "," else "").append(o)
        sp(c).edit().putString("playerOrder", b.toString()).apply()
    }

    @JvmStatic
    fun rewindInto(c: Context): Boolean {
        return sp(c).getBoolean("rewindInto", true)
    }

    const val SPEED_OFF = 0
    const val SPEED_BUTTON = 1
    const val SPEED_ALWAYS = 2

    @JvmStatic
    fun catchUpSpeed(c: Context): Int {
        return sp(c).getInt("catchUpSpeed", SPEED_BUTTON)
    }

    @JvmStatic
    fun setCatchUpSpeed(c: Context, how: Int) {
        sp(c).edit().putInt("catchUpSpeed", how).apply()
    }

    @JvmStatic
    fun smallPicture(c: Context): Boolean {
        return sp(c).getBoolean("smallPicture", false)
    }

    /** Live TV opens on what's on (LiveOpening), not on black. */
    @JvmStatic
    fun openingScreen(c: Context): Boolean {
        return sp(c).getBoolean("openingScreen", true)
    }

    /** Changing channels: what's on the new one, its name filling up until the picture comes (off: black, with its name). */
    fun changeScreen(c: Context): Boolean {
        return sp(c).getBoolean("changeScreen", true)
    }

    @JvmStatic
    fun tuneCard(c: Context): Boolean {
        return sp(c).getBoolean("tuneCard", true)
    }

    @JvmStatic
    fun setPlayerStays(c: Context, seconds: Int) {
        sp(c).edit().putInt("playerStays", seconds).apply()
    }

    @JvmStatic
    fun setFlagOption(c: Context, key: String?, on: Boolean) {
        sp(c).edit().putBoolean(key, on).apply()
    }

    /** Favorites suggested by what's watched (and that counted, LiveWatchTime); the settings' short lists. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun suggestFavorites(c: Context): Boolean {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getBoolean("suggestFavorites", true)
    }

    @JvmStatic
    fun setSuggestFavorites(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("suggestFavorites", on).apply()
    }



    /** OK on a Multiview box: full screen (Back: where you came from), or its channel picked (as before). */
    @JvmStatic
    fun multiOkFull(c: Context): Boolean {
        return sp(c).getBoolean("multiOkFull", true)
    }

    @JvmStatic
    fun setMultiOkFull(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("multiOkFull", on).apply()
    }

    /** A Multiview picture that stands still: opened again. */
    @JvmStatic
    fun multiFreeze(c: Context): Boolean {
        return sp(c).getBoolean("multiFreeze", true)
    }

    @JvmStatic
    fun setMultiFreeze(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("multiFreeze", on).apply()
    }

    /** Whether a recording goes on from where it was left, and the Recordings page says what's been watched. */
    @JvmStatic
    fun recordPlaces(c: Context): Boolean = sp(c).getBoolean("recordPlaces", true)

    @JvmStatic
    fun setRecordPlaces(c: Context, on: Boolean) = sp(c).edit().putBoolean("recordPlaces", on).apply()

    /** The Recordings page's Problems, what went wrong: on unless off. */
    @JvmStatic
    fun attention(c: Context): Boolean {
        return sp(c).getBoolean("attention", true)
    }

    @JvmStatic
    fun setAttention(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("attention", on).apply()
    }

    /** A show missed that the channel's catch-up has: offered, recorded from there by itself, or neither. */
    const val MISSED_ASKS = 0
    const val MISSED_FETCHES = 1
    const val MISSED_OFF = 2

    @Suppress("DEPRECATION")
    @JvmStatic
    fun missedShows(c: Context): Int {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getInt("missedShows", MISSED_ASKS)
    }

    @JvmStatic
    fun setMissedShows(c: Context, how: Int) {
        sp(c).edit().putInt("missedShows", how).apply()
    }

    /** The guide's look (Settings > Guide), all on unless off: the soft focus, large logos, grey placeholders, the status line. */
    @JvmStatic
    fun guideSoft(c: Context): Boolean {
        return sp(c).getBoolean("guideSoft", true)
    }

    @JvmStatic
    fun guideBigLogos(c: Context): Boolean {
        return sp(c).getBoolean("guideBigLogos", true)
    }

    @JvmStatic
    fun guideGrey(c: Context): Boolean {
        return sp(c).getBoolean("guideGrey", true)
    }

    @JvmStatic
    fun guideStatus(c: Context): Boolean {
        return sp(c).getBoolean("guideStatus", true)
    }

    @JvmStatic
    fun setGuideLook(c: Context, which: String?, on: Boolean) {
        sp(c).edit().putBoolean(which, on).apply()
    }

    /** A stream more than the account plays at once: asked, only told, or as it comes. */
    const val LIMIT_ASKS = 0
    const val LIMIT_TELLS = 1
    const val LIMIT_OFF = 2

    @Suppress("DEPRECATION")
    @JvmStatic
    fun streamLimit(c: Context): Int {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getInt("streamLimit", LIMIT_ASKS)
    }

    @JvmStatic
    fun setStreamLimit(c: Context, how: Int) {
        sp(c).edit().putInt("streamLimit", how).apply()
    }

    /** The TV turned off while something records: asked, black at once, or off as it is. */
    const val OFF_ASKS = 0
    const val OFF_BLACK = 1
    const val OFF_TURNS_OFF = 2

    /** Read anew: Live TV sets it, the recorder's process goes by it. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun recordOff(c: Context): Int {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getInt("recordOff", OFF_ASKS)
    }

    @JvmStatic
    fun setRecordOff(c: Context, how: Int) {
        sp(c).edit().putInt("recordOff", how).apply()
    }

    @JvmStatic
    fun rewindAny(c: Context): Boolean {
        return sp(c).getBoolean("rewindAny", false)
    }

    @JvmStatic
    fun setRewindAny(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("rewindAny", on).apply()
    }

    @JvmStatic
    fun frameRate(c: Context): Boolean {
        return sp(c).getBoolean("frameRate", false)
    }

    @JvmStatic
    fun setFrameRate(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("frameRate", on).apply()
    }

    /** Dolby and DTS sound sent as it is to the soundbar or receiver (when it takes it); off: decoded on the TV. */
    // The captions' look (Live TV's settings, Captions): size (1920 units), text color, background.
    @JvmField val CC_SIZES = floatArrayOf(32f, 40f, 50f, 62f)
    @JvmField val CC_COLORS = intArrayOf(0xFFF5F5F7.toInt(), 0xFFFFE14D.toInt(), 0xFF7FE7FF.toInt())
    const val CC_BAND = 0
    const val CC_OUTLINE = 1
    const val CC_BOX = 2
    const val CC_STYLES = 3

    @JvmStatic
    fun ccSize(c: Context): Int {
        return Math.max(0, Math.min(CC_SIZES.size - 1, sp(c).getInt("ccSize", 1)))
    }

    @JvmStatic
    fun ccColor(c: Context): Int {
        return Math.max(0, Math.min(CC_COLORS.size - 1, sp(c).getInt("ccColor", 0)))
    }

    @JvmStatic
    fun ccStyle(c: Context): Int {
        return Math.max(0, Math.min(CC_STYLES - 1, sp(c).getInt("ccStyle", CC_BAND)))
    }

    @JvmStatic
    fun setCaptions(c: Context, size: Int, color: Int, style: Int) {
        sp(c).edit().putInt("ccSize", size).putInt("ccColor", color).putInt("ccStyle", style).apply()
    }

    /** The audio language picked last in the player's Audio (a language code; "": automatic, the stream's own). */
    @JvmStatic
    fun audioLanguage(c: Context): String {
        return sp(c).getString("audioLanguage", "")!!
    }

    @JvmStatic
    fun setAudioLanguage(c: Context, language: String?) {
        sp(c).edit().putString("audioLanguage", language ?: "").apply()
    }

    /** Whether subtitles are on (the last choice in the player's Subtitles: it carries on to every channel). */
    @JvmStatic
    fun subtitles(c: Context): Boolean {
        return sp(c).getBoolean("subtitles", false)
    }

    @JvmStatic
    fun setSubtitles(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("subtitles", on).apply()
    }

    @JvmStatic
    fun passthrough(c: Context): Boolean {
        return sp(c).getBoolean("passthrough", true)
    }

    @JvmStatic
    fun setPassthrough(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("passthrough", on).apply()
    }

    /** Tunneled playback: the video goes from the decoder to the screen in step with the sound (where the TV can). */
    @JvmStatic
    fun tunneling(c: Context): Boolean {
        return sp(c).getBoolean("tunneling", false)
    }

    @JvmStatic
    fun setTunneling(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("tunneling", on).apply()
    }

    /** The picture's fit: Live.FIT, ZOOM or STRETCH. */
    @JvmStatic
    fun aspect(c: Context): Int {
        return sp(c).getInt("aspect", 0)
    }

    @JvmStatic
    fun setAspect(c: Context, mode: Int) {
        sp(c).edit().putInt("aspect", mode).apply()
    }

    // MARK: - The guide

    @JvmField val GUIDE_HOURS = intArrayOf(1, 2, 4, 6, 12, 24)
    @JvmField val PAST_DAYS = intArrayOf(0, 1, 2, 3, 5, 7)

    /** How old a channel's saved guide may get before it's fetched again, in hours. */
    @JvmStatic
    fun guideHours(c: Context): Int {
        return sp(c).getInt("guideHours", 6)
    }

    @JvmStatic
    fun setGuideHours(c: Context, h: Int) {
        sp(c).edit().putInt("guideHours", h).apply()
    }

    /** Whether a guide update keeps the shows that are over, up to the past days kept. */
    @JvmStatic
    fun keepPast(c: Context): Boolean {
        return sp(c).getBoolean("keepPast", true)
    }

    @JvmStatic
    fun setKeepPast(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("keepPast", on).apply()
    }

    /** Whether a catch-up channel's guide reaches further back with the provider's table. */
    @JvmStatic
    fun catchupTable(c: Context): Boolean {
        return sp(c).getBoolean("catchupTable", true)
    }

    @JvmStatic
    fun setCatchupTable(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("catchupTable", on).apply()
    }

    /** Whether the full guide is read by RustGuide (KotlinGuide otherwise). */
    @JvmStatic
    fun fastGuide(c: Context): Boolean {
        return sp(c).getBoolean("fastGuide", true)
    }

    /** Whether a channel with no guide takes the one with exactly its name. */
    @JvmStatic
    fun matchNames(c: Context): Boolean {
        return sp(c).getBoolean("matchNames", true)
    }

    @JvmStatic
    fun setMatchNames(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("matchNames", on).apply()
    }

    /** Whether the Recordings page marks recordings that won't all fit the account's streams. */
    /** A line when a followed team's match is close and late (LiveAlerts). */
    @JvmStatic
    fun closeGames(c: Context): Boolean {
        return sp(c).getBoolean("closeGames", true)
    }

    @JvmStatic
    fun setCloseGames(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("closeGames", on).apply()
    }

    /** A card when a live match starts on one of your channels, followed or not (LiveStarts). */
    @JvmStatic
    fun liveMatchAlerts(c: Context): Boolean = sp(c).getBoolean("liveMatchAlerts", false)

    @JvmStatic
    fun setLiveMatchAlerts(c: Context, on: Boolean) = sp(c).edit().putBoolean("liveMatchAlerts", on).apply()

    /** A card when a show's first episode starts on one of your channels (LiveStarts). */
    @JvmStatic
    fun newShowAlerts(c: Context): Boolean = sp(c).getBoolean("newShowAlerts", false)

    @JvmStatic
    fun setNewShowAlerts(c: Context, on: Boolean) = sp(c).edit().putBoolean("newShowAlerts", on).apply()

    /** No alerts for a match being recorded: they'd spoil it. */
    @JvmStatic
    fun alertsQuietRecording(c: Context): Boolean {
        return sp(c).getBoolean("alertsQuietRecording", true)
    }

    @JvmStatic
    fun setAlertsQuietRecording(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("alertsQuietRecording", on).apply()
    }

    /** Recordings' ad breaks found from their sound, with a Skip break card (LiveBreaks). */
    @JvmStatic
    fun adBreaks(c: Context): Boolean {
        return sp(c).getBoolean("adBreaks", true)
    }

    @JvmStatic
    fun setAdBreaks(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("adBreaks", on).apply()
    }

    /** Ad breaks skipped without asking. */
    @JvmStatic
    fun adBreaksAuto(c: Context): Boolean {
        return sp(c).getBoolean("adBreaksAuto", false)
    }

    @JvmStatic
    fun setAdBreaksAuto(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("adBreaksAuto", on).apply()
    }

    /** The guide's preview of the channel rested on (LivePreview). */
    @JvmStatic
    fun channelPreview(c: Context): Boolean {
        return sp(c).getBoolean("channelPreview", true)
    }

    @JvmStatic
    fun setChannelPreview(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("channelPreview", on).apply()
    }

    /** Every Multiview box on the video chip; off, only the focused one (the rest in software). */
    @JvmStatic
    fun multiviewHardware(c: Context): Boolean {
        return sp(c).getBoolean("multiviewHardware", true)
    }

    @JvmStatic
    fun setMultiviewHardware(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("multiviewHardware", on).apply()
    }

    /** Multiview's saved views (LiveMultiRules). */
    @JvmStatic
    fun multiViews(c: Context): String {
        return sp(c).getString("multiViews", "[]")!!
    }

    @JvmStatic
    fun setMultiViews(c: Context, json: String?) {
        sp(c).edit().putString("multiViews", json).apply()
    }

    /** Play all moments: how many seconds of each (LiveHighlights). */
    @JvmField val MOMENT_LENGTHS = intArrayOf(60, 90, 120, 180)

    @JvmStatic
    fun momentLength(c: Context): Int = sp(c).getInt("momentLength", 90)

    @JvmStatic
    fun setMomentLength(c: Context, seconds: Int) = sp(c).edit().putInt("momentLength", seconds).apply()

    /** The player's Match tab (LivePlayerMatch). */
    @JvmStatic
    fun matchCentre(c: Context): Boolean {
        return sp(c).getBoolean("matchCentre", true)
    }

    @JvmStatic
    fun setMatchCentre(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("matchCentre", on).apply()
    }

    /** Smart channels: the group in the guide, its two ready-made rows, and your own rules (LiveSmart). */
    @JvmStatic
    fun smartChannels(c: Context): Boolean {
        return sp(c).getBoolean("smartChannels", true)
    }

    @JvmStatic
    fun setSmartChannels(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("smartChannels", on).apply()
    }

    @JvmStatic
    fun smartFollowing(c: Context): Boolean {
        return sp(c).getBoolean("smartFollowing", true)
    }

    @JvmStatic
    fun setSmartFollowing(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("smartFollowing", on).apply()
    }

    @JvmStatic
    fun smartNew(c: Context): Boolean {
        return sp(c).getBoolean("smartNew", true)
    }

    @JvmStatic
    fun setSmartNew(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("smartNew", on).apply()
    }

    @JvmStatic
    fun smartRules(c: Context): String {
        return sp(c).getString("smartRules", "[]")!!
    }

    @JvmStatic
    fun setSmartRules(c: Context, json: String?) {
        sp(c).edit().putString("smartRules", json).apply()
    }

    @JvmStatic
    fun recordClashes(c: Context): Boolean {
        return sp(c).getBoolean("recordClashes", true)
    }

    @JvmStatic
    fun setRecordClashes(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("recordClashes", on).apply()
    }

    /** Whether recordings go to a USB drive when one is plugged in. RecordService's process reads it too. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun recordToDrive(c: Context): Boolean {
        return c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getBoolean("recordToDrive", false)
    }

    @JvmStatic
    fun setRecordToDrive(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("recordToDrive", on).commit()     // now: the recorder reads it from another process
    }

    /** Whether a dropped stream is joined on again where it broke off, before the picture runs out (LiveTimeshift). */
    @JvmStatic
    fun bridgeDrops(c: Context): Boolean {
        return sp(c).getBoolean("bridgeDrops", true)
    }

    /** Whether a merged channel passes over a source that kept failing in the last hours. */
    @JvmStatic
    fun avoidBadSources(c: Context): Boolean {
        return sp(c).getBoolean("avoidBadSources", true)
    }

    @JvmStatic
    fun setAvoidBadSources(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("avoidBadSources", on).apply()
    }

    /** Whether an SD channel takes the HD copy of itself from another category as a source. */
    @JvmStatic
    fun hdTwins(c: Context): Boolean {
        return sp(c).getBoolean("hdTwins", true)
    }

    @JvmStatic
    fun setHdTwins(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("hdTwins", on).apply()
    }

    /** How many days of programs that are over the guide keeps (on catch-up channels, at least their catch-up). */
    @JvmStatic
    fun pastDays(c: Context): Int {
        return sp(c).getInt("pastDays", 1)
    }

    @JvmStatic
    fun setPastDays(c: Context, d: Int) {
        sp(c).edit().putInt("pastDays", d).apply()
    }

    @JvmField val DAYS_AHEAD = intArrayOf(1, 2, 3, 5, 7)

    /** Compact guide rows (smaller, more of them on screen) instead of the comfortable ones. */
    /** The guide's channel column: the logo and the name at the left (true) or in the middle. */
    @JvmStatic
    fun guideLogosLeft(c: Context): Boolean {
        return sp(c).getBoolean("guideLogosLeft", true)
    }

    @JvmStatic
    fun setGuideLogosLeft(c: Context, left: Boolean) {
        sp(c).edit().putBoolean("guideLogosLeft", left).apply()
    }

    /** Where channel logos come from first (the others fill in what it doesn't have): the provider, the guide, iptv-org. */
    const val LOGOS_PROVIDER = 0
    const val LOGOS_GUIDE = 1
    const val LOGOS_PUBLIC = 2

    @JvmStatic
    fun logoSource(c: Context): Int {
        val v = sp(c).getInt("logoSource", LOGOS_PROVIDER)
        return if (v < LOGOS_PROVIDER || v > LOGOS_PUBLIC) LOGOS_PROVIDER else v
    }

    @JvmStatic
    fun setLogoSource(c: Context, source: Int) {
        sp(c).edit().putInt("logoSource", source).apply()
    }

    /** What stands beside a channel's name in Glassio 3's guide and list. */
    const val MARK_LOGO = 0
    const val MARK_NUMBER = 1
    const val MARK_BOTH = 2

    @JvmStatic
    fun channelMark(c: Context): Int {
        val v = sp(c).getInt("channelMark", MARK_LOGO)
        return if (v < MARK_LOGO || v > MARK_BOTH) MARK_LOGO else v
    }

    @JvmStatic
    fun setChannelMark(c: Context, mark: Int) {
        sp(c).edit().putInt("channelMark", mark).apply()
    }

    /** The guide's rows: as the look has them, or small, medium or large in every look. */
    const val ROWS_LOOK = 0
    const val ROWS_SMALL = 1
    const val ROWS_MEDIUM = 2
    const val ROWS_LARGE = 3

    @JvmStatic
    fun guideRows(c: Context): Int = sp(c).getInt("guideSize", if (sp(c).getBoolean("guideCompact", false)) ROWS_SMALL else ROWS_LOOK).coerceIn(ROWS_LOOK, ROWS_LARGE)

    @JvmStatic
    fun setGuideRows(c: Context, size: Int) = sp(c).edit().remove("guideCompact").putInt("guideSize", size).apply()

    /** What's under `keys` (null: as it first is), to put back; and those put in: true/false, a number or words. */
    fun raw(c: Context, keys: Collection<String>): Map<String, Any?> = sp(c).all.let { all -> keys.associateWith { all[it] } }

    fun putRaw(c: Context, values: Map<String, Any?>) {
        val e = sp(c).edit()
        for ((k, v) in values) when (v) {
            null -> e.remove(k)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            else -> e.putString(k, v.toString())
        }
        e.commit()     // now: the caller reads them again right after
    }

    /** The guide offsets on offer, in minutes: three hours either way, by half hours. */
    @JvmField val GUIDE_SHIFTS = intArrayOf(-180, -150, -120, -90, -60, -30, 0, 30, 60, 90, 120, 150, 180)
    @Volatile private var shiftMs: Long = 0
    @Volatile private var shiftReadAt: Long = 0

    /**
     * How far the guide's times are moved, in ms, for a provider whose guide runs early or late: every program is
     * shown, reminded of and recorded that much later (less: earlier). Each playlist has its own (a file LivePlaylists
     * moves), read from every process; kept a couple of seconds, it's read for every guide lookup.
     */
    @JvmStatic
    fun guideShift(c: Context): Long {
        val now = SystemClock.uptimeMillis()
        if (now - shiftReadAt > 2000 || shiftReadAt == 0L) {
            var ms: Long = 0
            val f = shiftFile(c)
            if (f.exists()) {
                try {
                    val b = Files.readAllBytes(f.toPath())
                    ms = java.lang.Long.parseLong(String(b, StandardCharsets.UTF_8).jtrim()) * 60_000L
                } catch (ignored: IOException) {
                } catch (ignored: NumberFormatException) {
                }
            }
            shiftMs = ms
            shiftReadAt = now
        }
        return shiftMs
    }

    @JvmStatic
    fun guideShiftMinutes(c: Context): Int {
        return (guideShift(c) / 60_000L).toInt()
    }

    @JvmStatic
    fun setGuideShift(c: Context, minutes: Int) {
        val f = shiftFile(c)
        try {
            if (minutes == 0) {
                f.delete()
            } else {
                Files.write(f.toPath(), minutes.toString().toByteArray(StandardCharsets.UTF_8))
            }
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the guide offset")
        }
        shiftReadAt = 0
    }

    private fun shiftFile(c: Context): File {
        return File(c.applicationContext.filesDir, "live-guide-shift.txt")
    }

    /** An offset in words: "+1 h 30 min", "−30 min", or none. */
    @JvmStatic
    fun shiftName(minutes: Int): String {
        if (minutes == 0) return Ui.tr("Nenhum", "None")
        val m = Math.abs(minutes)
        val s = (if (m >= 60) (m / 60).toString() + Ui.hr() else "") + (if (m >= 60 && m % 60 != 0) " " else "") + (if (m % 60 != 0) (m % 60).toString() + Ui.min() else "")
        return (if (minutes > 0) "+" else "−") + s
    }

    /** The full guide (XMLTV): the provider's whole guide fetched at once, instead of channel by channel. */
    @JvmStatic
    fun fullGuide(c: Context): Boolean {
        return sp(c).getBoolean("fullGuide", true)
    }

    @JvmStatic
    fun setFullGuide(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("fullGuide", on).apply()
    }

    /** How many days ahead the full guide keeps. */
    @JvmStatic
    fun daysAhead(c: Context): Int {
        return sp(c).getInt("daysAhead", 2)
    }

    @JvmStatic
    fun setDaysAhead(c: Context, d: Int) {
        sp(c).edit().putInt("daysAhead", d).apply()
    }

    /** A guide link typed in the settings (an XMLTV .xml or .xml.gz); "": the provider's. */
    @JvmStatic
    fun guideUrl(c: Context): String {
        return sp(c).getString("guideUrl", "")!!
    }

    /** Whether each channel's guide is fetched again the first time Live TV shows it (else the saved one, while fresh). */
    @JvmStatic
    fun guideOnStart(c: Context): Boolean {
        return sp(c).getBoolean("guideOnStart", true)
    }

    @JvmStatic
    fun setGuideOnStart(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("guideOnStart", on).apply()
    }

    /** The next value after `now` in `values` (round), or before it (dir < 0). */
    @JvmField val REMIND_LEAD = intArrayOf(0, 1, 2, 5, 10)
    /** Recordings: minutes started before the show, and kept going after it (a match's stoppage time). */
    @JvmField val RECORD_EARLY = intArrayOf(0, 1, 2, 5, 10)
    @JvmField val RECORD_LATE = intArrayOf(0, 2, 5, 10, 15, 30)
    @JvmField val KEEP_DAYS = intArrayOf(0, 7, 14, 30, 60, 90)
    @JvmField val KEEP_SHOW = intArrayOf(0, 1, 3, 5, 10)

    /** Recordings older than this many days go by themselves (0: none). */
    @JvmStatic
    fun keepDays(c: Context): Int {
        return sp(c).getInt("keepDays", 0)
    }

    @JvmStatic
    fun setKeepDays(c: Context, days: Int) {
        sp(c).edit().putInt("keepDays", days).apply()
    }

    /** Only this many of each show's recordings stay, the newest (0: all). */
    @JvmStatic
    fun keepPerShow(c: Context): Int {
        return sp(c).getInt("keepPerShow", 0)
    }

    @JvmStatic
    fun setKeepPerShow(c: Context, n: Int) {
        sp(c).edit().putInt("keepPerShow", n).apply()
    }

    /** A line at half-time and full-time of a followed team's match, while Live TV is on. */
    @JvmStatic
    fun matchNews(c: Context): Boolean {
        return sp(c).getBoolean("matchNews", true)
    }

    @JvmStatic
    fun setMatchNews(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("matchNews", on).apply()
    }

    /** A line at a red card in a followed team's match, while Live TV is on. */
    @JvmStatic
    fun redCardAlerts(c: Context): Boolean {
        return sp(c).getBoolean("redCardAlerts", true)
    }

    @JvmStatic
    fun setRedCardAlerts(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("redCardAlerts", on).apply()
    }

    /** Channels the full guide knows nothing about stay out of the categories. */
    @JvmStatic
    fun hideNoGuide(c: Context): Boolean {
        return sp(c).getBoolean("hideNoGuide", false)
    }

    @JvmStatic
    fun setHideNoGuide(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("hideNoGuide", on).apply()
    }

    private val ADULT: Set<String> = HashSet(listOf(
        "adult", "adults", "xxx", "18", "porn", "erotic", "erotica", "erotik", "adulto", "adultos"))

    /** The ids of the categories whose names say they're for adults. Pure. */
    @JvmStatic
    fun adultIds(categories: List<Xtream.Category>): MutableSet<String> {
        val out: MutableSet<String> = HashSet()
        for (c in categories) if (c.name != null && looksAdult(c.name)) out.add(c.id!!)
        return out
    }

    /** Whether a category's name says it's for adults ("XXX", "For Adults", "18+"; U18 isn't). Pure. */
    @JvmStatic
    fun looksAdult(name: String?): Boolean {
        for (w in Xtream.fold(name).jsplit(" ")) if (ADULT.contains(w)) return true
        return false
    }

    /** The player's Night mode switch: quieter now, whatever the hour. */
    @JvmStatic
    fun nightSound(c: Context): Boolean {
        return sp(c).getBoolean("nightSound", false)
    }

    @JvmStatic
    fun setNightSound(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("nightSound", on).apply()
    }

    /** Whether a channel keeps the audio and subtitles last picked on it. */
    @JvmStatic
    fun keepChannelTracks(c: Context): Boolean {
        return sp(c).getBoolean("keepChannelTracks", true)
    }

    @JvmStatic
    fun setKeepChannelTracks(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("keepChannelTracks", on).apply()
    }

    /** The language a channel starts in: its own when it keeps one, else `general` (may be null). Pure. */
    @JvmStatic
    fun channelLanguage(keep: Boolean, own: String, general: String?): String? {
        return if (keep && !own.isEmpty()) own else general
    }

    /** The audio language picked on this channel, whatever the others do ("": none picked). */
    @JvmStatic
    fun channelAudio(c: Context, channel: Int): String {
        return sp(c).getString("audio:$channel", "")!!
    }

    @JvmStatic
    fun setChannelAudio(c: Context, channel: Int, language: String?) {
        sp(c).edit().putString("audio:$channel", language).apply()
    }

    /** The subtitle language picked on this channel ("": none picked). */
    @JvmStatic
    fun channelText(c: Context, channel: Int): String {
        return sp(c).getString("text:$channel", "")!!
    }

    @JvmStatic
    fun setChannelText(c: Context, channel: Int, language: String?) {
        sp(c).edit().putString("text:$channel", language).apply()
    }

    /**
     * How many minutes early a recording starts (0: on time, still half a minute ahead for the stream to start), and
     * how long it keeps going after the end. A file, as the reminders' are: the alarm and the recorder read it from the
     * main process.
     */
    @JvmStatic
    fun recordEarly(c: Context): Int {
        return recordPad(c, 0, 0)
    }

    @JvmStatic
    fun recordLate(c: Context): Int {
        return recordPad(c, 1, 2)
    }

    @JvmStatic
    fun setRecordPadding(c: Context, early: Int, late: Int) {
        try {
            Xtream.write(File(c.applicationContext.filesDir, "live-record-pad.txt"), "$early $late")
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the recording times")
        }
    }

    private fun recordPad(c: Context, i: Int, fallback: Int): Int {
        val f = File(c.applicationContext.filesDir, "live-record-pad.txt")
        if (!f.exists()) return fallback
        try {
            FileInputStream(f).use { input ->
                val s = Xtream.read(input).jtrim().jsplit(" ")
                return Integer.parseInt(s[i])
            }
        } catch (e: IOException) {
            return fallback
        } catch (e: RuntimeException) {
            return fallback
        }
    }
    @JvmField val HISTORY_MAX = intArrayOf(5, 10, 20, 30, 50, 100)
    @JvmField val PANEL_OPACITY = intArrayOf(25, 50, 75, 90, 100)

    /** How solid the settings' background is, in percent (100: the video doesn't show through). */
    @JvmStatic
    fun panelOpacity(c: Context): Int {
        return sp(c).getInt("panelOpacity", 50)
    }

    @JvmStatic
    fun setPanelOpacity(c: Context, pct: Int) {
        sp(c).edit().putInt("panelOpacity", pct).apply()
    }

    /** How many channels History keeps (the latest watched). */
    @JvmStatic
    fun historyMax(c: Context): Int {
        return sp(c).getInt("historyMax", 20)
    }

    @JvmStatic
    fun setHistoryMax(c: Context, n: Int) {
        sp(c).edit().putInt("historyMax", n).apply()
    }

    /**
     * The reminders' settings: how many minutes before a show, and whether the TV switches by itself. In a file, not
     * the preferences: Live TV sets them, the main process (the alarm, the card) reads them.
     */
    @JvmStatic
    fun remindLead(c: Context): Int {
        val s = remindFile(c)
        try {
            return Integer.parseInt(s[0])
        } catch (e: RuntimeException) {
            return 1
        }
    }

    @JvmStatic
    fun remindAuto(c: Context): Boolean {
        val s = remindFile(c)
        return s.size > 1 && s[1] == "auto"
    }

    @JvmStatic
    fun setRemind(c: Context, lead: Int, auto: Boolean) {
        try {
            Xtream.write(File(c.applicationContext.filesDir, "live-remind.txt"), lead.toString() + " " + (if (auto) "auto" else "ask"))
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the reminder settings")
        }
    }

    private fun remindFile(c: Context): Array<String> {
        val f = File(c.applicationContext.filesDir, "live-remind.txt")
        if (!f.exists()) return arrayOf()
        try {
            FileInputStream(f).use { input -> return Xtream.read(input).jtrim().jsplit(" ") }
        } catch (e: IOException) {
            return arrayOf()
        }
    }

    /** Moments timing: how many seconds later than when they happened its markers sit (a stream that runs behind). */
    @JvmField val MOMENTS_SHIFT = intArrayOf(0, 15, 30, 60, 120)

    @JvmStatic
    fun momentsShift(c: Context): Int {
        return sp(c).getInt("momentsShift", 0)
    }

    @JvmStatic
    fun setMomentsShift(c: Context, seconds: Int) {
        sp(c).edit().putInt("momentsShift", seconds).apply()
    }

    @JvmStatic
    fun step(values: IntArray, now: Int, dir: Int): Int {
        var at = 0
        for (i in values.indices) if (values[i] == now) at = i
        return values[(at + dir + values.size) % values.size]
    }

    // MARK: - Starting by itself

    // Read by the home screen's process (it starts Live TV), so these are files rather than the preferences above.

    /** Live previews on the home screen's On now row (off: the file live-no-previews). */
    /** Country tags beside channel names (LiveCountry): on unless turned off. Any process. */
    @JvmStatic
    fun countryTags(c: Context): Boolean {
        return !flag(c, "live-no-country-tags").exists()
    }

    @JvmStatic
    fun setCountryTags(c: Context, on: Boolean) {
        setFlag(c, "live-no-country-tags", !on)
        LiveCountry.changed(on)
    }

    /** "Play TLC on Glassio Yahsun" and Google TV's search open Live TV on a channel (LiveVoice): on unless off. */
    /** Voice commands (LiveVoiceCommand): a game by its team, what's on tonight, recording. A flag: the voice entry reads it. */
    @JvmStatic
    fun voiceCommands(c: Context): Boolean {
        return !flag(c, "live-no-voice-commands").exists()
    }

    @JvmStatic
    fun setVoiceCommands(c: Context, on: Boolean) {
        setFlag(c, "live-no-voice-commands", !on)
    }

    /** Guide… on a channel as the panel at the right, or the plain list. */
    @JvmStatic
    fun guidePanel(c: Context): Boolean {
        return !flag(c, "live-guide-list").exists()
    }

    @JvmStatic
    fun setGuidePanel(c: Context, on: Boolean) {
        setFlag(c, "live-guide-list", !on)
    }

    /** Guide… › Search full screen (keyboard and results), or the simple text box. */
    @JvmStatic
    fun guideSearchFull(c: Context): Boolean {
        return !flag(c, "live-guide-search-box").exists()
    }

    @JvmStatic
    fun setGuideSearchFull(c: Context, on: Boolean) {
        setFlag(c, "live-guide-search-box", !on)
    }

    /** The resolution badge (4K, 2K, FHD, HD, SD) at the top right of each channel's logo: on unless off. */
    @JvmStatic
    fun resolutionBadges(c: Context): Boolean {
        return !flag(c, "live-no-resolution-badges").exists()
    }

    @JvmStatic
    fun setResolutionBadges(c: Context, on: Boolean) {
        setFlag(c, "live-no-resolution-badges", !on)
    }

    @JvmStatic
    fun voiceChannels(c: Context): Boolean {
        return !flag(c, "live-no-voice").exists()
    }

    @JvmStatic
    fun setVoiceChannels(c: Context, on: Boolean) {
        setFlag(c, "live-no-voice", !on)
        LiveVoice.apply(c)
    }

    @JvmStatic
    fun homePreviews(c: Context): Boolean {
        return !flag(c, "live-no-previews").exists()
    }

    @JvmStatic
    fun setHomePreviews(c: Context, on: Boolean) {
        setFlag(c, "live-no-previews", !on)
    }

    /**
     * What's followed (LiveFollow) alerts for: live airings only (the guide marks them live), or every airing; all: the
     * file live-follow-all (read by the alarms' process too).
     */
    @JvmStatic
    fun followAll(c: Context): Boolean {
        return flag(c, "live-follow-all").exists()
    }

    @JvmStatic
    fun setFollowAll(c: Context, all: Boolean) {
        setFlag(c, "live-follow-all", all)
    }

    /** A reminder for the channel already on in Live TV still shows (by default it doesn't). */
    @JvmStatic
    fun remindWatching(c: Context): Boolean {
        return flag(c, "live-remind-watching").exists()
    }

    @JvmStatic
    fun setRemindWatching(c: Context, on: Boolean) {
        setFlag(c, "live-remind-watching", on)
    }

    /** isLocked, read fresh from another process (the home screen's previews: Live TV may have just changed it). */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun isLockedAnyProcess(c: Context, category: String?): Boolean {
        val p = c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS)
        return !p.getString("pin", "")!!.isEmpty() && category != null &&
            p.getStringSet("locked", HashSet())!!.contains(category)
    }

    /** Live TV opens when the TV starts. */
    @JvmStatic
    fun startOnBoot(c: Context): Boolean {
        return flag(c, "live-start-boot").exists()
    }

    @JvmStatic
    fun setStartOnBoot(c: Context, on: Boolean) {
        setFlag(c, "live-start-boot", on)
    }

    /** Live TV opens when the TV wakes up from standby. */
    /** Whether Live TV asks who's watching when it opens (with more than one profile). */
    @JvmStatic
    fun askProfile(c: Context): Boolean {
        return sp(c).getBoolean("askProfile", false)
    }

    @JvmStatic
    fun setAskProfile(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("askProfile", on).apply()
    }

    /** Whether Live TV opens on its Home (rows of what's on) rather than straight on the last channel. */
    @JvmStatic
    fun homeOnStart(c: Context): Boolean {
        return sp(c).getBoolean("homeOnStart", false)
    }

    @JvmStatic
    fun setHomeOnStart(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("homeOnStart", on).apply()
    }

    @JvmStatic
    fun startOnWake(c: Context): Boolean {
        return flag(c, "live-start-wake").exists()
    }

    @JvmStatic
    fun setStartOnWake(c: Context, on: Boolean) {
        setFlag(c, "live-start-wake", on)
    }

    /** Live scores for the teams followed (on unless turned off). Read by the match panel's process too. */
    @JvmStatic
    fun scores(c: Context): Boolean {
        return !flag(c, "live-scores-off").exists()
    }

    @JvmStatic
    fun setScores(c: Context, on: Boolean) {
        setFlag(c, "live-scores-off", !on)
    }

    /** On a past show, the score and its moments stay hidden until asked for (on unless turned off). */
    @JvmStatic
    fun spoilerGuard(c: Context): Boolean {
        return !flag(c, "live-spoiler-guard-off").exists()
    }

    @JvmStatic
    fun setSpoilerGuard(c: Context, on: Boolean) {
        setFlag(c, "live-spoiler-guard-off", !on)
    }

    /** A card in a show's last two minutes with what's next (on unless turned off). */
    @JvmStatic
    fun upNextCard(c: Context): Boolean {
        return !flag(c, "live-up-next-off").exists()
    }

    @JvmStatic
    fun setUpNextCard(c: Context, on: Boolean) {
        setFlag(c, "live-up-next-off", !on)
    }

    /** A card when a followed team's match has a goal, while Live TV is on (on unless turned off). */
    @JvmStatic
    fun goalAlerts(c: Context): Boolean {
        return !flag(c, "live-goals-off").exists()
    }

    @JvmStatic
    fun setGoalAlerts(c: Context, on: Boolean) {
        setFlag(c, "live-goals-off", !on)
    }

    private fun flag(c: Context, name: String): File {
        return File(c.applicationContext.filesDir, name)
    }

    /** What a file turns off by being there ("live-scores-off"). */
    fun offFile(c: Context, name: String): Boolean = flag(c, name).exists()
    fun setOffFile(c: Context, name: String, off: Boolean) = setFlag(c, name, off)

    private fun setFlag(c: Context, name: String, on: Boolean) {
        val f = flag(c, name)
        try {
            if (on) {
                f.createNewFile()
            } else {
                f.delete()
            }
        } catch (ignored: IOException) {
        }
    }

    // MARK: - Sorting

    const val PROVIDER = 0
    const val BY_NUMBER = 1
    const val BY_NAME = 2

    /** How the channels in each category are sorted: PROVIDER, BY_NUMBER or BY_NAME. */
    @JvmStatic
    fun channelSort(c: Context): Int {
        return sp(c).getInt("channelSort", PROVIDER)
    }

    @JvmStatic
    fun setChannelSort(c: Context, s: Int) {
        sp(c).edit().putInt("channelSort", s).apply()
    }

    private var spoilerFree: MutableSet<String>? = null
    private var spoilerReadAt: Long = 0

    /**
     * The followed teams (folded) whose scores stay hidden, for watching later. In a file, not the preferences: the home
     * screen's process sets it, Live TV's reads it too, so it's looked at again every few seconds.
     */
    @JvmStatic
    fun spoilerFree(c: Context): MutableSet<String> {
        synchronized(this) {
            val up = SystemClock.uptimeMillis()
            if (spoilerFree == null || up - spoilerReadAt > 3000) {
                spoilerReadAt = up
                val read: MutableSet<String> = HashSet()
                val f = File(c.filesDir, "live-spoiler-free")
                if (f.exists()) {
                    try {
                        FileInputStream(f).use { input -> read.addAll(activeSpoilerFree(Xtream.read(input), System.currentTimeMillis())) }
                    } catch (ignored: IOException) {
                    } catch (ignored: RuntimeException) {
                    }
                }
                spoilerFree = read
            }
            return spoilerFree!!
        }
    }

    /** The teams of the file's lines ("team" or "team|when it ends") that haven't ended. Pure. */
    @JvmStatic
    fun activeSpoilerFree(file: String, now: Long): MutableSet<String> {
        val out: MutableSet<String> = HashSet()
        for (line in file.jsplit("\n")) {
            var l = line.jtrim()
            val bar = l.lastIndexOf('|')
            var until: Long = 0
            if (bar > 0) {
                try {
                    until = java.lang.Long.parseLong(l.substring(bar + 1))
                } catch (ignored: NumberFormatException) {
                }
                l = l.substring(0, bar)
            }
            if (!l.isEmpty() && (until == 0L || until > now)) out.add(l)
        }
        return out
    }

    @JvmStatic
    fun setSpoilerFree(c: Context, folded: String, on: Boolean, until: Long) {
        synchronized(this) {
            val now: MutableSet<String> = HashSet(spoilerFree(c))
            if (on) now.add(folded)
            else now.remove(folded)
            val f = File(c.filesDir, "live-spoiler-free")
            try {
                val b = StringBuilder()
                var old = ""
                if (f.exists()) {
                    FileInputStream(f).use { input ->
                        old = Xtream.read(input)
                    }
                }
                // The others keep when they end.
                for (line in old.jsplit("\n")) {
                    val bar = line.lastIndexOf('|')
                    val team = (if (bar > 0) line.substring(0, bar) else line).jtrim()
                    if (!team.isEmpty() && team != folded && now.contains(team)) b.append(line.jtrim()).append('\n')
                }
                if (on) b.append(folded).append(if (until > 0) "|$until" else "").append('\n')
                Xtream.write(f, b.toString())
            } catch (e: IOException) {
                AppLog.w("live: couldn't save the spoiler-free teams")
            }
            spoilerFree = now
            spoilerReadAt = SystemClock.uptimeMillis()
        }
    }

    /** How the provider's categories are sorted: PROVIDER or BY_NAME. */
    @JvmStatic
    fun categorySort(c: Context): Int {
        return sp(c).getInt("categorySort", PROVIDER)
    }

    @JvmStatic
    fun setCategorySort(c: Context, s: Int) {
        sp(c).edit().putInt("categorySort", s).apply()
    }

    /** The categories stand by country, each country's under its name in the channel list; off: as sorted, the country on a tag. */
    @JvmStatic
    fun byCountry(c: Context): Boolean = sp(c).getBoolean("byCountry", true)

    @JvmStatic
    fun setByCountry(c: Context, on: Boolean) = sp(c).edit().putBoolean("byCountry", on).apply()

    /** By country, each one's (and each kind's) categories stand behind one line, opened with OK. */
    fun foldCategories(c: Context): Boolean = sp(c).getBoolean("foldCategories", true)

    fun setFoldCategories(c: Context, on: Boolean) = sp(c).edit().putBoolean("foldCategories", on).apply()

    /** How those lines are sorted: LiveFold's SMART, BY_NAME, BY_SIZE or YOURS (in groupOrder). */
    fun groupSort(c: Context): Int = sp(c).getInt("groupSort", LiveFold.SMART).coerceIn(LiveFold.SMART, LiveFold.YOURS)

    fun setGroupSort(c: Context, s: Int) = sp(c).edit().putInt("groupSort", s).apply()

    fun groupOrder(c: Context): List<String> = sp(c).getString("groupOrder", "")!!.split('\n').filter { it.isNotEmpty() }

    fun setGroupOrder(c: Context, ids: List<String>) = sp(c).edit().putString("groupOrder", ids.joinToString("\n")).apply()

    /** A list the provider has in pieces ("MLB", "MLB (2)", "MLB Teams") is one category (LiveJoin). */
    fun joinCategories(c: Context): Boolean = sp(c).getBoolean("joinCategories", true)

    fun setJoinCategories(c: Context, on: Boolean) = sp(c).edit().putBoolean("joinCategories", on).apply()

    /** The joined ones shown as their pieces again: their keys. */
    fun apartCategories(c: Context): Set<String> = HashSet(sp(c).getStringSet("apartCategories", HashSet())!!)

    fun setApart(c: Context, key: String, on: Boolean) {
        val s = HashSet(apartCategories(c))
        if (on) s.add(key) else s.remove(key)
        sp(c).edit().putStringSet("apartCategories", s).apply()
    }

    /** The categories pinned to the top, by id, in their order (a group: LiveFold.pinOf). */
    fun pins(c: Context): List<String> = sp(c).getString("pinnedCategories", "")!!.split('\n').filter { it.isNotEmpty() }

    fun setPins(c: Context, ids: List<String>) = sp(c).edit().putString("pinnedCategories", ids.joinToString("\n")).apply()

    // MARK: - Merging similar channels

    /** Channels of the same name in other qualities (HD, FHD, 4K, HEVC…) as one, playing the best the connection carries. */
    @JvmStatic
    fun merge(c: Context): Boolean {
        return sp(c).getBoolean("merge", true)
    }

    @JvmStatic
    fun setMerge(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("merge", on).apply()
    }

    /** The merged channels shown as their sources again: their groups (LiveMerge). */
    @JvmStatic
    fun separateGroups(c: Context): MutableSet<String> {
        val out: MutableSet<String> = HashSet()
        for (e in sp(c).getStringSet("separate", HashSet())!!) out.add(e.substring(0, Math.max(0, e.indexOf('\t'))))
        return out
    }

    /** The same, each as {group, its name} (the settings' list), by name. */
    @JvmStatic
    fun separate(c: Context): MutableList<Array<String>> {
        val out: MutableList<Array<String>> = ArrayList()
        for (e in sp(c).getStringSet("separate", HashSet())!!) {
            val tab = e.indexOf('\t')
            if (tab > 0) out.add(arrayOf(e.substring(0, tab), e.substring(tab + 1)))
        }
        Collections.sort(out) { a, b -> a[1].compareTo(b[1], ignoreCase = true) }
        return out
    }

    @JvmStatic
    fun setSeparate(c: Context, group: String?, name: String?, on: Boolean) {
        val s: MutableSet<String> = HashSet()
        for (e in sp(c).getStringSet("separate", HashSet())!!) if (!e.startsWith(group + "\t")) s.add(e)
        if (on) s.add(group + "\t" + name)
        sp(c).edit().putStringSet("separate", s).commit()     // now: the list is read again right after
    }

    // MARK: - Categories

    @Suppress("DEPRECATION")
    @JvmStatic
    fun hidden(c: Context): MutableSet<String> {
        // Read again: hidden in Live TV, and the home screen reads it too.
        return HashSet(c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getStringSet("hidden", HashSet())!!)
    }

    /** The hidden categories' channels out of search, All channels and History too. */
    @JvmStatic
    fun hideEverywhere(c: Context): Boolean {
        return fresh(c, "hideEverywhere")
    }

    @JvmStatic
    fun setHidden(c: Context, category: String?, on: Boolean) {
        @Suppress("UNCHECKED_CAST")
        val s = hidden(c) as MutableSet<String?>
        if (on) s.add(category) else s.remove(category)
        sp(c).edit().putStringSet("hidden", s).apply()
    }

    /** A channel hidden by itself: its name as it was hidden, and its ids (a merged one's sources too, so it stays hidden however it's merged). */
    class HiddenChannel(@JvmField val name: String, @JvmField val ids: List<Int>)

    /** The channels hidden one by one, by name (the settings' list). */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun hiddenOnes(c: Context): List<HiddenChannel> =       // read again: the home screen reads it too
        c.applicationContext.getSharedPreferences("live-options", Context.MODE_MULTI_PROCESS).getStringSet("hiddenChannels", HashSet())!!
            .mapNotNull { hiddenOne(it) }.sortedBy { it.name.lowercase() }

    /** "12,13\tName", as it's kept; null: unreadable. Pure. */
    @JvmStatic
    fun hiddenOne(kept: String): HiddenChannel? {
        val ids = kept.substringBefore('\t').split(',').mapNotNull { it.toIntOrNull() }
        return if (ids.isEmpty()) null else HiddenChannel(kept.substringAfter('\t', ""), ids)
    }

    /** Their ids. */
    @JvmStatic
    fun hiddenChannels(c: Context): Set<Int> = hiddenOnes(c).flatMapTo(HashSet()) { it.ids }

    /** Hides `ch` by itself. */
    @JvmStatic
    fun hideChannel(c: Context, ch: Xtream.Channel, name: String) {
        val ids = LinkedHashSet<Int>().apply { add(ch.id); ch.sources?.forEach { add(it.id) } }
        showChannel(c, ids)
        val s = HashSet(sp(c).getStringSet("hiddenChannels", HashSet())!!)
        s.add(ids.joinToString(",") + "\t" + name)
        sp(c).edit().putStringSet("hiddenChannels", s).commit()     // now: the list is read again right after
    }

    /** Whatever was hidden with one of `ids` is shown again. */
    @JvmStatic
    fun showChannel(c: Context, ids: Collection<Int>) {
        val was = sp(c).getStringSet("hiddenChannels", HashSet())!!
        val s = was.filterTo(HashSet()) { e -> hiddenOne(e)?.ids?.none { ids.contains(it) } ?: false }
        if (s.size != was.size) sp(c).edit().putStringSet("hiddenChannels", s).commit()
    }

    @JvmStatic
    fun locked(c: Context): MutableSet<String> {
        return HashSet(sp(c).getStringSet("locked", HashSet())!!)
    }

    /** Whether a channel of category `id` asks for the PIN (only while there is one). */
    @JvmStatic
    fun isLocked(c: Context, category: String?): Boolean {
        return hasPin(c) && category != null && locked(c).contains(category)
    }

    @JvmStatic
    fun setLocked(c: Context, category: String?, on: Boolean) {
        @Suppress("UNCHECKED_CAST")
        val s = locked(c) as MutableSet<String?>
        if (on) s.add(category) else s.remove(category)
        sp(c).edit().putStringSet("locked", s).apply()
    }

    // MARK: - The parental PIN

    /** Shows rated at this age or older ask for the PIN (0: off). */
    @JvmField val AGE_LOCKS = intArrayOf(0, 12, 14, 16, 18)

    @JvmStatic
    fun ageLock(c: Context): Int {
        return sp(c).getInt("ageLock", 0)
    }

    @JvmStatic
    fun setAgeLock(c: Context, age: Int) {
        sp(c).edit().putInt("ageLock", age).apply()
    }

    /** Whether a show nobody rated (not the guide, not TMDB) asks for the PIN under the age lock. */
    @JvmStatic
    fun unratedNeedsPin(c: Context): Boolean {
        return sp(c).getBoolean("unratedPin", false)
    }

    @JvmStatic
    fun setUnratedNeedsPin(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("unratedPin", on).apply()
    }

    /** The community's designs (LiveDesigns): shown, and read from the repository once a day. */
    @JvmStatic
    fun communityDesigns(c: Context): Boolean {
        return sp(c).getBoolean("communityDesigns", true)
    }

    @JvmStatic
    fun setCommunityDesigns(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("communityDesigns", on).apply()
    }

    /** Live TV's text size, percent: Normal, Large, Larger. */
    @JvmField val TEXT_SCALES = intArrayOf(0, 100, 115, 130)      // 0: like Glassio's

    /** Live TV's text size: its own once chosen here, else Glassio's (Settings › Home › Text size), as High contrast does. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun textScale(c: Context): Int {
        val own = textChoice(c)
        if (own > 0) return own
        return fromHomeSize(c.applicationContext.getSharedPreferences("glass", Context.MODE_MULTI_PROCESS).getString("textSize", "normal"))      // read again: Glassio may have changed it
    }

    /**
     * What Live TV's own Text size is set to: 0 like Glassio's (the default), else 100, 115 or 130. 100 was the old
     * default, so a kept 100 from before becomes "like Glassio" once.
     */
    @JvmStatic
    fun textChoice(c: Context): Int {
        val p = sp(c)
        if (!p.getBoolean("textScaleFollows", false)) {
            val e = p.edit().putBoolean("textScaleFollows", true)
            if (p.getInt("textScale", 0) == 100) e.remove("textScale")
            e.apply()
        }
        return p.getInt("textScale", 0)
    }

    /** Glassio's text size as Live TV's (which only grows): Large 115%, Larger 130%, else 100%. Pure. */
    @JvmStatic
    fun fromHomeSize(size: String?): Int {
        if ("larger" == size) return 130
        if ("large" == size) return 115
        return 100
    }

    @JvmStatic
    fun setTextScale(c: Context, pct: Int) {
        sp(c).edit().putInt("textScale", pct).apply()
    }

    /** High contrast in Live TV: as Home's (Settings › Look & motion) until it's chosen here. */
    @JvmStatic
    fun highContrast(c: Context): Boolean {
        if (sp(c).contains("highContrast")) return sp(c).getBoolean("highContrast", false)
        return c.applicationContext.getSharedPreferences("glass", Context.MODE_PRIVATE).getBoolean("highContrast", false)
    }

    @JvmStatic
    fun setHighContrast(c: Context, on: Boolean) {
        sp(c).edit().putBoolean("highContrast", on).apply()
    }

    /** Back to following Home's High contrast (the test hook's reset). */
    @JvmStatic
    fun followHomeContrast(c: Context) {
        sp(c).edit().remove("highContrast").apply()
    }

    @JvmStatic
    fun hasPin(c: Context): Boolean {
        return !sp(c).getString("pin", "")!!.isEmpty()
    }

    /** A new PIN, or null to turn the lock off. */
    @JvmStatic
    fun setPin(c: Context, pin: String?) {
        if (pin == null) {
            sp(c).edit().remove("pin").remove("salt").apply()
            return
        }
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val s = Base64.encodeToString(salt, Base64.NO_WRAP)
        sp(c).edit().putString("salt", s).putString("pin", hash(s, pin)).apply()
    }

    @JvmStatic
    fun checkPin(c: Context, pin: String): Boolean {
        val want = sp(c).getString("pin", "")!!
        return !want.isEmpty() && MessageDigest.isEqual(want.toByteArray(StandardCharsets.UTF_8),
            hash(sp(c).getString("salt", "")!!, pin).toByteArray(StandardCharsets.UTF_8))
    }

    private fun hash(salt: String, pin: String): String {
        try {
            val d = MessageDigest.getInstance("SHA-256")
            d.update(salt.toByteArray(StandardCharsets.UTF_8))
            return Base64.encodeToString(d.digest(pin.toByteArray(StandardCharsets.UTF_8)), Base64.NO_WRAP)
        } catch (e: NoSuchAlgorithmException) {
            throw IllegalStateException(e)
        }
    }

    /** Signed out: these were for that provider. */
    @JvmStatic
    fun clear(c: Context) {
        sp(c).edit().clear().apply()
    }

    /** The account's own settings (its categories, its guide's link), signing out of it; the rest stays. */
    @JvmStatic
    fun clearAccount(c: Context) {
        val e = sp(c).edit().remove("hidden").remove("locked").remove("separate").remove("hiddenChannels").remove("guideUrl").remove("fullGuide")
            .remove("guideLinks").remove("guideProvider").remove("guideMigrated")
        for (k in sp(c).all.keys) if (k.startsWith("guideStatus:") || k.startsWith("audio:") || k.startsWith("text:")) e.remove(k)
        e.apply()
    }
}
