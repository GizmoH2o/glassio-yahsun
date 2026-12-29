@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.glasslauncher.tv.data.VodSync
import com.glasslauncher.tv.data.WatchPoint
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * A film or an episode from the provider's library, in Live TV's player as it suits those: it goes on from where it was
 * left, moves anywhere in the file, skips what people marked (VodSkips), and goes on to the next episode. Opened with a
 * VodPlay; its bar and cards are VodOverlay's. One stream of the account's, let go when it's left.
 */
internal class VodPlayer : Activity() {
    companion object {
        const val EXTRA = "play"
        private const val EXTRA_SET = "set"
        private const val UP_NEXT_S = 10
        /** Without the credits marked, the next episode is offered this long before the end. */
        private const val NEAR_END = 30_000L
        /** This long before the end the next one waits behind it, ms. */
        private const val AHEAD = 180_000L
        /** Nobody answers "Are you still watching?" or the card at an episode's end: closed. */
        private const val NOBODY = 5 * 60_000L
        private const val TRIES = 4
        private const val TELL = 60_000L
        private val SOUND = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

        /** `set`: the collection it was opened from. */
        fun intent(c: Context, play: VodPlay, set: VodSet? = null): Intent = Intent(c, VodPlayer::class.java).putExtra(EXTRA, play.json().toString())
            .also { if (set != null) it.putExtra(EXTRA_SET, set.json().toString()) }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var root: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var view: VodOverlay
    private lateinit var nightDim: View
    private var player: ExoPlayer? = null
    private val frameRate = LivePlayers.Fps()
    private var aspect = 16f / 9

    lateinit var play: VodPlay
        private set
    /** The provider's episodes of the series, once they've come. */
    var episodes: List<VodEpisode> = emptyList()
        private set
    /** Each opening of a stream: what an earlier one still answers counts for nothing. */
    private var token = 0
    private var ready = false
    /** Where to go on once the length is known, when only the share watched is (0: nowhere). */
    private var pendingPercent = 0
    private var resumedAt = 0L
    /** Left for a moment: where to go on. */
    private var leftAt = -1L
    private var wantedAt = -1L
    private var wasPaused = false
    private var shown = false
    private var tries = 0
    private var failed = false
    private var tried = HashSet<Int>()

    private var skips: List<VodSkip> = emptyList()
    /** Skipped by themselves already, or come into by hand: a button from then on. */
    private val handled = HashSet<VodSkip>()
    /** Where the line is cut: VodSkips.parts. */
    private var marks: List<Long> = emptyList()
    fun parts(): List<Long> = marks

    // The pictures while going along it: from the provider too, so only with a stream to spare.
    private var address = ""
    private var spare = false
    private var peeksOff = false
    private var peeks: VodPeeks? = null
    fun peeks(): VodPeeks? {
        if (peeksOff || !spare || address.isEmpty() || !ready || !VodCatalog.prefs(this).getBoolean("vodPeeks", true)) return null
        return peeks ?: VodPeeks(address) { view.postInvalidate() }.also { peeks = it }
    }
    private val autoplay get() = VodCatalog.prefs(this).getBoolean("vodAutoplay", true)
    private lateinit var still: VodStill
    private val phone by lazy { PhoneLink.Line(this) { what, with -> phone(what, with) } }
    private enum class Card { NONE, NEXT, ASKING, /** All of a collection: the closing page. */ DONE }
    private var card = Card.NONE
    /** "Watch the credits", or "Not now": not offered again, and with the second nothing follows. */
    private var refused = false
    private var endHere = false
    private var cardUntil = 0L
    private var cardFor = 0L
    private var nobodyAt = 0L
    private var over = false
    private var savedAt = 0L

    override fun onCreate(state: Bundle?) {
        LiveKeep.blocked = true      // it needs the account's stream
        LiveKeep.drop()
        super.onCreate(state)
        Prefs.init(this)
        AppLog.keepIn(File(filesDir, "live-log.txt"))
        LiveTheme.load(this)
        Ui.init(this)
        LiveTheme.applyFonts(this)
        val p = VodPlay.of(state?.getString(EXTRA) ?: intent.getStringExtra(EXTRA))
        if (p == null) {
            finish()
            return
        }
        play = p
        given = VodSet.of(state?.getString(EXTRA_SET) ?: intent.getStringExtra(EXTRA_SET))
        still = VodStill(VodCatalog.prefs(this).getInt("vodStill", 3))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        val all = FrameLayout.LayoutParams.MATCH_PARENT
        surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(all, all, Gravity.CENTER))
        view = VodOverlay(this)
        root.addView(view, FrameLayout.LayoutParams(all, all))
        nightDim = View(this)
        nightDim.setBackgroundColor(Color.argb(NightMode.DIM_PERCENT * 255 / 100, 0, 0, 0))
        nightDim.visibility = View.GONE
        root.addView(nightDim, FrameLayout.LayoutParams(all, all))
        setContentView(root)
        view.requestFocus()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (::play.isInitialized) out.putString(EXTRA, play.json().toString())
        given?.let { out.putString(EXTRA_SET, it.json().toString()) }
    }

    override fun onStart() {
        super.onStart()
        if (!::play.isInitialized) return
        shown = true
        registerReceiver(streamWanted, IntentFilter(LiveStreams.WANTED), null, null,
            if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_NOT_EXPORTED else 0)
        familyLast = 0
        phone.open()
        main.post(tick)
        if (!asking) open(play, leftAt)      // (a sheet still asking opens it)
    }

    override fun onStop() {
        super.onStop()
        if (!::play.isInitialized) return
        shown = false
        phone.close()
        try {
            unregisterReceiver(streamWanted)
        } catch (ignored: IllegalArgumentException) {
        }
        main.removeCallbacksAndMessages(null)
        if (length() > 0) leftAt = position()
        wasPaused = paused()
        unlocked = false      // the PIN is asked again next time, as in Live TV
        letGo()
        setDisplayMode(0)
    }

    override fun finish() {
        if (::play.isInitialized) letGo()      // the stream goes first, so what's behind finds one free
        super.finish()
    }

    override fun onDestroy() {
        LiveKeep.blocked = false
        io.shutdownNow()
        super.onDestroy()
    }

    /** The place kept and the stream closed. */
    private fun letGo() {
        keep(true)
        token++
        view.away()
        card = Card.NONE
        val p = player ?: return
        player = null
        peeks?.close()
        peeks = null
        address = ""
        p.removeListener(listener)
        p.release()
        ready = false
    }

    // MARK: - Opening

    /** `at`: where to begin, -1 for where it was left. `again`: the same one, that didn't open. */
    private fun open(p: VodPlay, at: Long, again: Boolean = false) {
        if (!play.tv || !p.tv || play.copies != p.copies) episodes = emptyList()      // another title: its own come with it
        play = p
        asking = false
        asked = false
        framed = false
        wantedAt = at
        leftAt = -1
        val mine = ++token
        ready = false
        failed = false
        pendingPercent = 0
        resumedAt = 0
        view.art(p)
        if (at < 0 && !again) {      // another title or episode
            skips = emptyList()
            handled.clear()
            marks = emptyList()
            refused = false
            endHere = false
            over = false
            tried.clear()
            tries = 0
            breaks.clear()
        }
        ranOut = false
        small(false)
        // Loaded ahead: straight on to it, no opening. The same series, over the same one connection: nothing to look up again.
        ahead?.let { had ->
            if (at < 0 && had.p.key() == p.key() && had.p.copy == p.copy && inHand() >= VodPlay.START_MS) {
                AppLog.w("on demand: goes on with " + inHand() / 1000 + " s of it loaded ahead")
                view.onward()
                start(had.p, had.url, had.episodes, at, null)
                return
            }
        }
        dropAhead()
        aheadOf = ""
        view.opening(again)
        player?.stop()
        val app = applicationContext
        io.execute {
            try {
                // What was on lets its stream go as it leaves the screen: a second one could be one too many.
                var n = 0
                while (n++ < 20 && LiveStreams.playing(app) > 0) Thread.sleep(200)
                val max = if (LiveOptions.streamLimit(app) == LiveOptions.LIMIT_ASKS) Xtream.knownMax(app) else 0
                val recs = LiveStreams.recording(app)
                if (!streamPass && LiveStreams.over(recs.size, 1, max)) {
                    main.post { if (mine == token) full(recs, max, at) }
                    return@execute
                }
                val age = LiveFamily.lockAge(app)
                val facts = try {
                    if (p.imdb.isEmpty() || age > 0) LiveTmdb.facts(app, p.tv, p.tmdb, p.imdb) else null
                } catch (e: IOException) {
                    if (age > 0) throw e      // the lock needs its rating
                    null
                }
                val known = if (facts == null) p else p.known(facts.imdb, facts.tmdb)
                main.post { if (mine == token) view.art(known) }
                if (age > 0 && !unlocked && LiveRating.locked(age, facts!!.age, LiveOptions.unratedNeedsPin(app))) {
                    main.post { if (mine == token) askPin(known, at) }
                    return@execute
                }
                if (known.pick) {
                    val all = VodCatalog.episodes(app, known.copies[known.copy])
                    val last = VodPlaces.last(app, known)
                    main.post { if (mine == token) pickFirst(known, all, last) }
                    return@execute
                }
                val found = resolve(if (known.tv && known.episode == 0) goOn(known) else known)
                val place = if (at >= 0) null else VodPlaces.of(app, found.first)
                spare = LiveStreams.spare(app)
                main.post { if (mine == token) start(found.first, found.second, found.third, at, place) }
            } catch (e: Missing) {
                main.post { if (mine == token) missing(e.episodes, at) }
            } catch (e: IOException) {
                main.post { if (mine == token) fail(VodPlay.Failure.NETWORK, at) }
            } catch (ignored: InterruptedException) {
            }
        }
    }

    /** A series with no episode chosen (come to in a collection): the one it goes on at. */
    @Throws(IOException::class)
    private fun goOn(p: VodPlay): VodPlay {
        val all = VodCatalog.episodes(this, p.copies[p.copy])
        val last = VodPlaces.last(this, p)
        return p.with(VodPlay.goOn(all, last?.first, last?.second == true) ?: VodPlay.goOn(all, null, false) ?: throw Missing(all))
    }

    private class Missing(val episodes: List<VodEpisode>) : IOException()

    /** The PIN was given: for what's played until this is left. */
    private var unlocked = false

    /** A sheet that has to be answered before anything plays: the PIN, which episode, a recording in the way. */
    private var asking = false

    private fun askPin(p: VodPlay, at: Long) {
        asking = true
        view.waiting()
        LivePinPad.ask(this, Ui.tr("PIN dos pais", "Parental PIN"), Ui.tr("Digite o PIN", "Enter the PIN"), true, LivePinPad.Done { pin ->
            if (!LiveOptions.checkPin(this, pin)) return@Done false
            unlocked = true
            open(p, at, true)
            true
        }, Runnable { finish() })
    }

    /** Which episode: the list, on the one it's at (the next, when that's over). */
    private fun pickFirst(p: VodPlay, all: List<VodEpisode>, last: Pair<IntArray, Boolean>?) {
        if (all.isEmpty()) {
            fail(VodPlay.Failure.MISSING, -1)
            return
        }
        val on = last?.first
        val now = if (on == null) all.filter { it.season > 0 }.minWithOrNull(compareBy({ it.season }, { it.number }))
            else (if (last.second) VodPlay.next(all, on[0], on[1]) else null) ?: all.firstOrNull { it.season == on[0] && it.number == on[1] }
        episodes = all
        asking = true
        view.quiet()
        VodPicker.show(this, if (now == null) p else p.with(now), all, now?.season ?: 1, false, { finish() }) { open(p.with(it), -1) }
    }

    /** The provider hasn't that episode: another copy's, else the ones it has to choose from. */
    private fun missing(all: List<VodEpisode>, at: Long) {
        tried.add(play.copy)
        if (all.isEmpty() || play.copies.indices.any { it !in tried }) {
            fail(VodPlay.Failure.MISSING, at)
            return
        }
        asking = true
        view.quiet()
        view.flash(Ui.tr("O provedor não tem ", "The provider doesn't have ") + VodPlay.label(play.season, play.episode, ""))
        VodPicker.show(this, play, all, play.season, false, { finish() }) { open(play.with(it), -1) }
    }

    /** Its address, from the copy asked for (a series': the episode in it). */
    @Throws(IOException::class)
    private fun resolve(p: VodPlay): Triple<VodPlay, String, List<VodEpisode>> {
        val copy = p.copies[p.copy]
        if (!p.tv) return Triple(p, Xtream.vodUrl(this, false, copy.ref, copy.ext), emptyList())
        val all = VodCatalog.episodes(this, copy)
        val e = all.firstOrNull { it.season == p.season && it.number == p.episode } ?: throw Missing(all)
        return Triple(if (p.episodeTitle.isEmpty()) VodPlay(p.tv, p.imdb, p.tmdb, p.name, p.year, p.copies, e.season, e.number, e.title, p.copy, false, p.back, p.logo) else p,
            Xtream.vodUrl(this, true, e.ref, e.ext), all)
    }

    private fun start(p: VodPlay, url: String, all: List<VodEpisode>, at: Long, place: VodPlaces.Place?) {
        if (p.key() != toldKey) {
            toldKey = p.key()
            toldAt = 0
            toldDone = false
            watched = 0
            later = 0
        }
        play = p
        episodes = all
        var from = maxOf(0L, at)
        if (place != null && !place.done) {
            if (place.at >= 0) {
                from = VodPlay.resume(place.at, place.length)
                resumedAt = from
            } else if (place.percent in 2 until VodPlay.FINISHED) pendingPercent = place.percent
        }
        val pl = player ?: create()
        if (url != address) {
            peeks?.close()
            peeks = null
            address = url
        }
        frameRate.reset()
        stops = 0
        loader?.reserveMs = 0
        asked = true
        askedAt = SystemClock.uptimeMillis()
        val had = ahead
        ahead = null
        pl.pauseAtEndOfMediaItems = false
        if (had != null && had.url == url && from == 0L && pendingPercent == 0 && pl.mediaItemCount == 2) {
            pl.seekTo(1, 0)
            pl.removeMediaItem(0)
        } else pl.setMediaItem(MediaItem.fromUri(url), from)
        pl.prepare()
        pl.playWhenReady = !(at >= 0 && wasPaused)
        wasPaused = false
        view.changed()
        gather()
    }

    // MARK: - The next one, loaded ahead

    private class Ahead(val p: VodPlay, val url: String, val episodes: List<VodEpisode>)

    /** Waiting behind this one in the player, which only loads it once this one's file is all in: one connection at a time. */
    private var ahead: Ahead? = null
    /** The episode it was looked up from: once for each. */
    private var aheadOf = ""
    /** It has come to its end (with another behind it the player only pauses there). */
    private var ranOut = false

    private fun loadAhead() {
        val nx = next()
        val then = coming()
        if (nx == null && then == null) return
        if (ahead != null || aheadOf == play.key() || !VodCatalog.prefs(this).getBoolean("vodPreload", true)) return
        aheadOf = play.key()
        val mine = token
        val p = if (nx != null) play.with(nx) else then!!.play
        io.execute {
            try {
                if (nx == null && (p.tv && p.episode == 0 || LiveFamily.lockAge(this) > 0)) return@execute      // another title: the PIN may have to be asked
                if ((VodPlaces.of(this, p)?.let { !it.done && (it.at > 0 || it.percent > 1) }) == true) return@execute      // it goes on from its middle
                val found = resolve(p)
                main.post {
                    val pl = player
                    if (mine != token || pl == null || !ready || pl.mediaItemCount != 1) return@post
                    ahead = Ahead(found.first, found.second, found.third)
                    pl.pauseAtEndOfMediaItems = true      // when the next begins is the card's to say
                    pl.addMediaItem(MediaItem.fromUri(found.second))
                }
            } catch (ignored: IOException) {      // it opens as any other, then
            }
        }
    }

    /** How much of the next one is loaded, ms. */
    private fun inHand(): Long {
        val p = player ?: return 0
        if (ahead == null || p.mediaItemCount != 2 || p.duration == C.TIME_UNSET) return 0
        return VodPlay.ahead(p.totalBufferedDuration, p.currentPosition, p.duration)
    }

    private fun dropAhead() {
        ahead = null
        val p = player ?: return
        p.pauseAtEndOfMediaItems = false
        if (p.mediaItemCount > 1) p.removeMediaItem(1)
    }

    private fun create(): ExoPlayer {
        val http = DefaultHttpDataSource.Factory().setUserAgent(Live.USER_AGENT).setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000).setReadTimeoutMs(20_000)
        val tracks = DefaultTrackSelector(this)
        val lang = LiveOptions.audioLanguage(this)
        tracks.setParameters(LivePlayers.subtitles(tracks.buildUponParameters().setTunnelingEnabled(LiveOptions.tunneling(this)), LiveOptions.subtitles(this))
            .setPreferredAudioLanguage(lang.ifEmpty { null }))
        // Minutes of most files (the next episode's first two, once this one's all in); of the biggest, some 15 Mbit/s,
        // what the TV has to spare: a quarter of what the app may use.
        val spare = (Runtime.getRuntime().maxMemory() / 4).coerceIn(64L shl 20, 112L shl 20).toInt()
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(150_000, 180_000, VodPlay.START_MS, 3000)
            .setTargetBufferBytes(spare).setPrioritizeTimeOverSizeThresholds(false).build()
        val p = ExoPlayer.Builder(this, LivePlayers.renderers(this) { later })
            .setMediaSourceFactory(DefaultMediaSourceFactory(http)).setTrackSelector(tracks).setLoadControl(LiveOptions.Unstuck(load).also { it.holdMs = 60_000; loader = it }).build()
        player = p
        p.setAudioAttributes(SOUND, true)
        p.setWakeMode(C.WAKE_MODE_NETWORK)
        p.setHandleAudioBecomingNoisy(true)
        p.setVideoSurfaceView(surface)
        p.addListener(listener)
        night()
        return p
    }

    private fun night() {
        val on = NightMode.now(this)
        nightDim.visibility = if (on) View.VISIBLE else View.GONE
        player?.volume = if (on || LiveOptions.nightSound(this)) NightMode.VOLUME_PERCENT / 100f else 1f
    }

    /** Files the provider sends slower than they play: how often this one ran out, and more in hand each time. */
    private var loader: LiveOptions.Unstuck? = null
    private var stops = 0
    private var sought = false

    /** What's said while it gathers more, again and again: that it's the provider, and how far along it is; "" the first time. */
    fun slowly(): String = if (stops < 2 || sought) "" else Ui.tr("O provedor envia este título devagar: carregando mais antes de continuar", "The provider is sending this slowly: loading more before going on") +
        "  ·  " + minOf(99, (player?.totalBufferedDuration ?: 0) * 100 / VodPlay.reserve(stops)) + "%"

    /** How full the logo is, 0..1. */
    fun filled(): Float = if (ready) 1f else VodPlay.filled(asked, SystemClock.uptimeMillis() - askedAt, player?.totalBufferedDuration ?: 0)
    private var asked = false
    private var askedAt = 0L

    private val listener = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) sought = true
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_BUFFERING && ready && !sought) {
                loader?.reserveMs = VodPlay.reserve(++stops)
                AppLog.w("on demand: ran out, " + stops + " so far")
            }
            if (state == Player.STATE_READY) sought = false
            if (state == Player.STATE_READY && !ready) first()
            uncover()
            if (state == Player.STATE_ENDED && ready) ended()
            view.changed()
        }

        override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) {
            if (!on && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && ahead != null && ready) {
                ended()
                return
            }
            // Paused: the TV's own screen saver may come. The place is told at once.
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                keep(true)
            }
            view.changed()
        }

        override fun onRenderedFirstFrame() {
            if (pendingPercent > 0) return
            framed = true
            uncover()
            matchFrameRate()
        }

        override fun onPlayerError(e: PlaybackException) {
            if (ahead != null && ready) {      // the one behind it wouldn't load, say: this one goes on without
                AppLog.w("on demand: the next one isn't loaded ahead: " + e.errorCodeName)
                dropAhead()
                player?.prepare()
                return
            }
            if (peeks?.open == true) {      // the second connection may be what it minds
                AppLog.w("on demand: no more preview pictures")
                peeks!!.close()
                peeksOff = true
            }
            val status = LivePlayers.httpStatus(e)
            AppLog.w("on demand: " + e.errorCodeName + if (status > 0) " (HTTP $status)" else "")      // never the address: it carries the login
            val at = if (ready && pendingPercent == 0) position() else wantedAt
            var why = VodPlay.Failure.of(status, e.errorCode)
            if (ready && pendingPercent == 0) when (breaks.broke(at, length())) {
                VodBreaks.Then.OVER -> {
                    AppLog.w("on demand: broke at its very end: it's over")
                    if (!ranOut) ended()
                    return
                }
                VodBreaks.Then.BAD -> {      // the same place each time: it's the file, not the connection
                    breaks.clear()
                    why = VodPlay.Failure.UNPLAYABLE
                }
                VodBreaks.Then.RETRY -> {}
            }
            fail(why, at)
        }

        override fun onVideoSizeChanged(s: VideoSize) {
            if (s.width <= 0 || s.height <= 0) return
            aspect = s.width * s.pixelWidthHeightRatio / s.height
            layoutVideo()
        }

        override fun onTracksChanged(t: Tracks) {
            view.changed()
            panel?.refresh()
        }

        override fun onCues(cues: CueGroup) {
            view.captions(cues.cues.mapNotNull { it.text }.joinToString("\n"), cues.cues.mapNotNull { Live.picture(it) })
        }
    }

    private val breaks = VodBreaks()

    /** Its first picture is drawn: often while it still loads, a still one. */
    private var framed = false

    /** The opening goes once it plays: until then its logo goes on filling, not a ring over a still picture. */
    private fun uncover() {
        if (framed && ready && player?.playbackState == Player.STATE_READY) view.picture()
    }

    /** It can play: the length is known. */
    private fun first() {
        ready = true
        tries = 0
        val length = length()
        if (rehearsal > 0 && length > 0) player!!.seekTo(maxOf(0L, length - rehearsal * 1000L))
        if (pendingPercent > 0 && length > 0) {
            val to = length * pendingPercent / 100
            pendingPercent = 0
            resumedAt = to
            player!!.seekTo(to)
        }
        pendingPercent = 0
        if (resumedAt > 0) view.flash(Ui.tr("Continuando em ", "Resumed at ") + LiveView.clock(resumedAt))
        resumedAt = 0
        savedAt = SystemClock.uptimeMillis()
        next()?.let { VodSeason.ask(this, play.tmdb, it.season) {} }      // its picture and story, for the page at the end
        if (skips.isNotEmpty() || length <= 0) return
        val mine = token
        val p = play
        val anime = VodCatalog.prefs(this).getBoolean("vodSkipAnime", true)
        val kinds = VodSkip.Kind.values().filter { VodSkips.mode(this, it, p.tv) != VodSkips.OFF }
        if (kinds.isEmpty()) return
        io.execute {
            val l = VodSkips.find(p, length, anime)
            AppLog.w("on demand: marked: " + if (l.isEmpty()) "nothing" else l.joinToString { it.kind.name.lowercase() + " " + LiveView.clock(it.from) + "–" + LiveView.clock(it.end(length)) })
            main.post {
                if (mine != token) return@post
                skips = l.filter { it.kind in kinds }
                marks = VodSkips.parts(l, length)
            }
        }
    }

    // MARK: - When it doesn't play

    /** Tried again in a moment, then the next copy, then said. */
    private fun fail(why: VodPlay.Failure, at: Long) {
        val mine = ++token
        wasPaused = paused()
        player?.stop()
        val passing = why == VodPlay.Failure.LIMIT || why == VodPlay.Failure.NETWORK
        if (passing && tries < TRIES) {
            view.waiting()
            main.postDelayed({ if (mine == token && shown) open(play, at, true) }, 1500L shl tries++)
            return
        }
        tried.add(play.copy)
        val other = play.copies.indices.firstOrNull { it !in tried }
        if (other != null && why != VodPlay.Failure.LIMIT) {
            AppLog.w("on demand: another copy")
            tries = 0
            open(play.withCopy(other), at, true)
            return
        }
        failed = true
        leftAt = at
        view.status(when (why) {
            VodPlay.Failure.LIMIT -> Ui.tr("O provedor não abriu outra transmissão agora. Algo mais pode estar usando a conta.", "The provider didn't open another stream just now. Something else may be using the account.")
            VodPlay.Failure.MISSING -> Ui.tr("O provedor não tem mais este título.", "The provider no longer has this title.")
            VodPlay.Failure.UNPLAYABLE -> Ui.tr("Esta TV não consegue reproduzir este arquivo.", "This TV can't play this file.")
            VodPlay.Failure.NETWORK -> if (LiveNet.down()) Ui.tr("Sem conexão com a internet.", "No internet connection.") else Ui.tr("O provedor não respondeu.", "The provider didn't answer.")
        }, true)
    }

    /** OK on that message. */
    fun again(): Boolean {
        if (!failed) return false
        tries = 0
        tried.clear()
        open(play, leftAt, true)
        return true
    }

    /** A recording holds the last stream: which, and what to do. */
    private var streamPass = false
    private fun full(recs: List<LiveRecordings.Rec>, max: Int, at: Long) {
        asking = true
        view.status("", false)
        val labels = recs.map { Ui.tr("Parar ", "Stop ") + LiveStreams.name(it) } + Ui.tr("Tentar assim mesmo", "Try anyway") + Ui.tr("Cancelar", "Cancel")
        LiveSheet.menu(this)
            .setTitle(if (max == 1) Ui.tr("O seu canal está gravando", "Your one stream is recording") else Ui.tr("Todos os canais estão gravando", "All your streams are recording"))
            .setMessage(LiveStreams.allows(max) + ".  " + LiveStreams.uses(recs, null))
            .setIcons(*(recs.map { "stop" } + "play" + "close").toTypedArray())
            .setItems(labels.toTypedArray(), DialogInterface.OnClickListener { d, which ->
                d.dismiss()
                if (which == labels.size - 1) finish()
                else {
                    if (which < recs.size) RecordService.stop(this, recs[which].id) else streamPass = true
                    view.waiting()
                    asking = false
                    val mine = token
                    main.postDelayed({ if (mine == token) open(play, at, true) }, if (which < recs.size) 1500 else 0)
                }
            })
            .setOnCancelListener(DialogInterface.OnCancelListener { finish() })
            .show()
    }

    /** How many streams are in use is asked, or a recording is about to need one (LiveStreams.WANTED). */
    private val streamWanted: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val streaming = player != null && player!!.playbackState != Player.STATE_IDLE
            if (i.getBooleanExtra(LiveStreams.EXTRA_ONLY, false)) {
                if (streaming) resultCode = resultCode + 1 + if (peeks?.open == true) 1 else 0
                return
            }
            if (!streaming) return
            peeks?.close()      // the pictures' connection goes first
            peeksOff = true
            val it = try {
                LiveSchedule.Item.of(JSONObject(i.getStringExtra(LiveStreams.EXTRA_ITEM) ?: "{}"))
            } catch (e: JSONException) {
                null
            } ?: return
            val title = if (it.title.isEmpty()) it.ch!!.name else it.title
            if (LiveOptions.streamLimit(c) != LiveOptions.LIMIT_ASKS) {
                view.flash(Ui.tr("Nenhum canal livre: uma gravação pode ser cortada", "No stream to spare: a recording may be cut off"))
                return
            }
            resultCode = RESULT_FIRST_USER
            view.flash(Ui.tr("Nenhum canal livre  ·  Gravação em ", "No stream to spare  ·  Recording in ") + LiveStreams.LET_GO_MS / 1000 + " s: " + title)
            main.postDelayed({
                leftAt = position()
                keep(true)
                token++
                player?.stop()
                failed = true
                view.status(Ui.tr("Gravando ", "Recording ") + title + Ui.tr(": nenhum canal livre.", ": no stream to spare."), true)
            }, LiveStreams.LET_GO_MS)
        }
    }

    // MARK: - As it plays

    fun position(): Long = maxOf(0L, player?.currentPosition ?: 0)
    fun length(): Long = player?.duration?.takeIf { ready && it != C.TIME_UNSET && it > 0 } ?: 0
    fun paused(): Boolean = player?.playWhenReady == false
    fun loading(): Boolean = !failed && (player == null || !ready || player!!.playbackState == Player.STATE_BUFFERING)
    fun failed(): Boolean = failed
    fun started(): Boolean = ready

    fun next(): VodEpisode? = if (play.tv) VodPlay.next(episodes, play.season, play.episode) else null

    // MARK: - Its collection

    /** The one it was opened from; else, for a film, the film series it's part of. */
    private var given: VodSet? = null
    private var run: VodRun? = null
    /** What comes after which title, once it's been looked up (`comingOf`: play's id). */
    private var coming: VodComing? = null
    private var comingOf = ""
    /** It had been watched before: this time the order is followed, those watched too. */
    private var again = false
    private var againOf = ""
    /** Whether the next one plays by itself: as it was changed here, before Home's process has kept it. */
    private var goesOn: Boolean? = null
    private fun goesOn(): Boolean = goesOn ?: VodSets.goesOn(this)

    private fun titleKey(p: VodPlay): String = VodPlay.key(p.tv, p.imdb, p.tmdb, p.name, 0, 0)

    /** The collection, when more than what's playing can play of it. */
    fun set(): VodRun? = run?.takeIf { r -> r.at(play) >= 0 && (0 until r.size).count { r.has(it) } > 1 }

    /** What comes after this title in it; null: nothing does, or this one's own episodes come first. */
    fun coming(): VodComing? = if (next() != null || set() == null || comingOf != titleKey(play)) null else coming

    /** An episode, or a title of the collection. */
    fun follows(): Boolean = next() != null || coming() != null

    fun nextName(): String {
        val c = coming() ?: return Ui.tr("Próximo episódio", "Next episode")
        return if (c.title.tv) Ui.tr("Próxima série", "Next series") else Ui.tr("Próximo filme", "Next film")
    }

    /** "Film 2 of 5 in The Halden Line"; "" outside a collection. */
    fun within(): String = set()?.let { VodSetWords.place(it, it.at(play)) + Ui.tr(" em ", " in ") + it.name } ?: ""

    /** Its collection found, and what the provider has of it; then what comes next. */
    private fun gather() {
        if (!VodSets.on(this)) {
            run = null
            return
        }
        val p = play
        val app = applicationContext
        val key = titleKey(p)
        val had = run?.takeIf { it.at(p) >= 0 }
        run = had
        if (had != null) {
            look()
            return
        }
        VodSets.io.execute {
            val set = given?.takeIf { it.at(p) >= 0 } ?: VodSets.kept(app, p) ?: VodSets.of(app, p) ?: return@execute
            val r = VodSets.run(app, set)
            main.post {
                if (isDestroyed || titleKey(play) != key || run != null) return@post
                given = set
                run = r
                look()
                VodSets.watched(this, r) {
                    r.watched = it
                    againOf = ""      // (as far as the accounts go it may have been, too)
                    look()
                }
            }
        }
    }

    /** What comes after this one in it. */
    private fun look() {
        val r = run ?: return
        val at = r.at(play)
        if (at < 0) return
        val p = play
        val key = titleKey(p)
        val app = applicationContext
        val skips = VodSets.skips(this)
        val set = given
        VodSets.io.execute {
            if (set != null) VodSets.keep(app, set, p)
            if (againOf != key) {
                // (Over now, but not before this time: what it's told of itself as it ends doesn't count.)
                if (!over) again = VodPlaces.of(app, p)?.let { VodPicker.over(it) } == true || p.imdb in r.watched
                againOf = key
            }
            val c = VodSets.following(app, r, at, skips && !again)
            main.post {
                if (isDestroyed || titleKey(play) != key) return@post
                coming = c
                comingOf = key
                view.changed()
            }
        }
    }

    fun pickTitle(over: Boolean = false) {
        val r = set() ?: return
        view.hideBar()
        keep(false)
        choosing = true
        VodSetPicker.show(this, r, r.at(play), play, coming(), goesOn(), over, {
            goesOn = it
            VodSync.setNext(this, it)
        }, { chosen(over) }) { i ->
            choosing = false
            if (!r.has(i)) {
                about(r.titles[i])
                if (over) chosen(true)
            } else if (i == r.at(play)) chosen(over) else goTitle(i)
        }
    }

    /** Something's being chosen over the page of the next one: that waits. */
    private var choosing = false
    private fun chosen(over: Boolean) {
        choosing = false
        if (over && ranOut) {      // it ended meanwhile: nothing begins just as they come back
            waits = true
            nobodyAt = SystemClock.uptimeMillis() + NOBODY
        }
    }

    private fun goTitle(i: Int) {
        val r = run ?: return
        keep(true)
        still.pressed()
        view.away()
        card = Card.NONE
        nobodyAt = 0
        view.skip(null)
        view.hideBar()
        open(r.play(i), -1)
    }

    /** One the provider hasn't: its page on Home, with where else to watch it; Back there comes back here. */
    private fun about(t: VodTitle) {
        if (t.tmdb <= 0) return
        val back = !over && !ranOut && !view.end.showing()      // (over: from its end there's nothing to come back to)
        if (back) HomeApps.leaveFilm(this, play, given)
        try {
            startActivity(Intent(this, com.glasslauncher.tv.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("open_tmdb", t.tmdb).putExtra("open_tmdb_tv", t.tv).putExtra("open_tmdb_name", t.name)
                .putExtra("open_tmdb_year", if (t.year > 0) t.year.toString() else "").putExtra("open_tmdb_back", if (back) "film" else ""))
        } catch (e: RuntimeException) {
            AppLog.w("on demand: couldn't open the title page: " + e.javaClass.simpleName)
        }
    }

    /** What comes next in the collection, over the credits: it plays by itself only when they've ended. */
    private var waits = false
    private fun offerTitle(n: VodComing, credits: Boolean, now: Boolean) {
        val r = run ?: return
        val auto = goesOn()
        waits = !auto
        val t = n.title
        fun page(headline: String, buttons: List<String>, acts: List<() -> Unit>) {
            view.hideBar()
            small(true)
            val meta = VodSetWords.join(VodSetWords.place(r, n.at), if (t.tv) Ui.tr("Série", "Series") + if (n.play.episode > 0) ", S" + n.play.season + " E" + n.play.episode else "" else "",
                if (t.year > 0) t.year.toString() else "", if (t.tv) "" else VodSetWords.length(t.minutes))
            view.page.show(VodUpNext.About(headline, t.name, meta, t.plot, buttons, true), -1, acts)
            val mine = token
            VodArt.load(this, n.play) { b, l, dark -> main.post {
                if (mine != token || !view.page.showing()) return@post
                if (b != null) view.page.picture = b
                if (l != null) view.page.logo(l, dark)
            } }
        }
        if (auto && still.ask()) {
            card = Card.ASKING
            player?.playWhenReady = false
            nobodyAt = SystemClock.uptimeMillis() + NOBODY
            page(Ui.tr("Ainda está assistindo?", "Are you still watching?"), listOf(Ui.tr("Continuar assistindo", "Keep watching"), Ui.tr("Parar", "Stop")), listOf({ goNext(false) }, { finish() }))
            return
        }
        if (auto && now) {
            goNext(true)
            return
        }
        card = Card.NEXT
        cardUntil = 0
        cardFor = 0
        val no = {
            small(false)
            card = Card.NONE
            refused = true
            endHere = !credits
            nobodyAt = 0
            if (ranOut) finish()
        }
        if (!credits) view.next({ goNext(false) }, no)
        else {
            page(Ui.tr("A seguir em ", "Next in ") + r.name, listOf(Ui.tr("Assistir", "Play now"), Ui.tr("Escolher outro", "Choose another"),
                if (ranOut) Ui.tr("Agora não", "Not now") else Ui.tr("Ver os créditos", "Watch credits")), listOf({ goNext(false) }, { pickTitle(true) }, no))
            foot()
        }
        view.changed()
    }

    /** When it plays by itself, under the buttons. */
    private fun foot() {
        if (card != Card.NEXT || next() != null || !view.page.showing()) return
        view.page.foot(if (waits || !goesOn()) Ui.tr("Espera por você: reproduzir o próximo sozinho está desligado", "Waits for you: playing the next one by itself is off").takeIf { !goesOn() }
                ?: Ui.tr("Espera por você", "Waits for you")
            else Ui.tr("Começa sozinho quando os créditos acabarem, em ", "Plays by itself when the credits end, in ") + LiveView.clock(maxOf(0L, length() - position())))
    }

    /** After the last of them: that's all, and what now. */
    private fun closing(r: VodRun) {
        val here = r.at(play)
        if (play.tv) r.finished += here
        val places = VodPlaces.all(this)
        fun seen(i: Int) = i == here || r.over(i, places)
        val n = (0 until r.size).count { seen(it) }
        val gone = (0 until r.size).filter { !r.has(it) }
        val said = if (r.films) if (n == 1) Ui.tr(" filme visto.", " film watched.") else Ui.tr(" filmes vistos.", " films watched.")
            else if (n == 1) Ui.tr(" título visto.", " title watched.") else Ui.tr(" títulos vistos.", " titles watched.")
        val missing = if (gone.isEmpty()) "" else if (gone.size == 1) " " + r.titles[gone[0]].name + Ui.tr(" não está na biblioteca do seu provedor.", " isn't in your provider's library.")
            else " " + gone.size + Ui.tr(" não estão na biblioteca do seu provedor.", " aren't in your provider's library.")
        card = Card.DONE
        nobodyAt = SystemClock.uptimeMillis() + NOBODY
        view.hideBar()
        view.skip(null)
        val choices = arrayListOf(VodSetEnd.Choice(Ui.tr("Concluído", "Done")) { finish() })
        gone.firstOrNull { r.titles[it].tmdb > 0 }?.let { i -> choices += VodSetEnd.Choice(Ui.tr("Procurar ", "Find ") + r.titles[i].name) { about(r.titles[i]); finish() } }
        choices += VodSetEnd.Choice(Ui.tr("Começar de novo", "Start again")) { goTitle((0 until r.size).first { r.has(it) }) }
        view.end.show(Ui.tr("Isso é tudo de ", "That's all of ") + r.name, n.toString() + said + missing,
            (0 until r.size).map { VodSetEnd.Poster(r.titles[it].name, r.titles[it].poster, r.has(it) && seen(it), !r.has(it)) }, choices)
    }

    fun togglePause() {
        val p = player ?: return
        if (!ready || ranOut) return      // (played on past its end, it would be in the next one)
        p.playWhenReady = !p.playWhenReady
    }

    fun pause(on: Boolean) {
        if (ready && !ranOut) player?.playWhenReady = !on
    }

    fun seek(to: Long) {
        val p = player ?: return
        if (!ready) return
        for (s in skips) if (to >= s.from && to < s.end(length())) handled.add(s)      // gone there by hand: not skipped at once
        if (card != Card.NONE) {
            view.away()
            card = Card.NONE
        }
        over = false
        ranOut = false
        nobodyAt = 0
        if (p.playbackState == Player.STATE_IDLE) open(play, to) else p.seekTo(to)
        view.changed()
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!shown) return
            main.postDelayed(this, 500)
            step()
        }
    }

    private var slow = 0
    private fun step() {
        if (++slow % 4 == 0) {
            if (frameRate.look(player)) matchFrameRate()
            night()
        }
        if (slow % 30 == 0) family()
        val up = SystemClock.uptimeMillis()
        if (nobodyAt > 0 && up > nobodyAt) {
            finish()
            return
        }
        if (!ready || failed) return
        val p = player ?: return
        if (p.isPlaying) watched += 500
        if (p.isPlaying && up - savedAt > 15_000) keep(false)
        val at = position()
        val length = length()
        if (length <= 0) return
        if (!ranOut && p.isPlaying && at > length + 1000 && p.totalBufferedDuration < 500) {      // past its end, and it doesn't say so: some files on some TVs
            AppLog.w("on demand: went past its end")
            ended()
            return
        }
        if (card == Card.NEXT && cardUntil > 0) {
            if (!p.isPlaying) cardUntil += 500 else if (up >= cardUntil) {
                goNext(true)
                return
            }
            view.page.left(Math.ceil((cardUntil - up) / 1000.0).toInt().coerceAtLeast(0))
        }
        val s = VodSkips.at(skips, at, length)
        val nx = next()
        val then = coming()
        if ((nx != null || then != null) && length - at < AHEAD) loadAhead()
        val ending = s != null && (s.kind == VodSkip.Kind.CREDITS || s.kind == VodSkip.Kind.PREVIEW) && VodSkips.over(skips, s, length)
        if (ending) over = true
        if (then != null && view.page.showing()) foot()
        if ((nx != null || then != null) && (ending || length - at <= NEAR_END) && !(view.up() && card == Card.NONE)) {      // (not over the bar in use)
            view.skip(null)
            // ("Are you still watching?" stops it: only once the story's over, at the credits or the very end.)
            if (card == Card.NONE && !refused && p.isPlaying && !choosing) {
                val now = ending && VodSkips.mode(this, VodSkip.Kind.CREDITS, play.tv) == VodSkips.AUTO
                if (nx != null) { if (ending || !autoplay || !still.ask()) offer(nx, ending, length - at, now) }
                else if (ending || !goesOn() || !still.ask()) offerTitle(then!!, ending, now)
            }
            return
        }
        if (s == null || !p.isPlaying && !view.up()) {
            if (s == null) view.skip(null)
            return
        }
        if (VodSkips.mode(this, s.kind, play.tv) == VodSkips.AUTO && handled.add(s)) {
            skip(s)
            view.undo(s)
        } else view.skip(s)
    }

    /** Past that stretch; to the end of the file is the end. */
    fun skip(s: VodSkip) {
        val length = length()
        handled.add(s)
        view.skip(null)
        val to = s.end(length)
        if (to >= length - 2000) ended() else player?.seekTo(to)
        view.changed()
    }

    // MARK: - The next episode

    private fun offer(nx: VodEpisode, credits: Boolean, left: Long, now: Boolean) {
        val fact = VodSeason.known(play.tmdb, nx.season)?.get(nx.number)
        val name = VodPlay.title(nx.title).ifEmpty { fact?.name.orEmpty() }.ifEmpty { Ui.tr("Episódio ", "Episode ") + nx.number }
        val mins = fact?.minutes?.takeIf { it > 0 } ?: nx.minutes
        val meta = listOfNotNull("S" + nx.season + " E" + nx.number, if (mins > 0) mins.toString() + Ui.min() else null,
            if (mins > 0) Ui.tr("Termina às ", "Ends at ") + Ui.time(System.currentTimeMillis() + mins * 60_000L) else null).joinToString("  ·  ")
        fun page(headline: String, yes: String, no: String, s: Int, go: () -> Unit, not: () -> Unit) {
            view.hideBar()
            small(true)
            view.page.show(VodUpNext.About(headline, name, meta, fact?.plot?.ifEmpty { null } ?: nx.plot, listOf(yes, no)), s, listOf(go, {
                small(false)
                not()
            }))
            val mine = token
            VodArt.still(this, fact?.still?.ifEmpty { null } ?: nx.picture) { b -> main.post { if (mine == token && view.page.showing()) view.page.picture = b } }
        }
        if (autoplay && still.ask()) {
            card = Card.ASKING
            player?.playWhenReady = false
            nobodyAt = SystemClock.uptimeMillis() + NOBODY
            page(Ui.tr("Ainda está assistindo?", "Are you still watching?"), Ui.tr("Continuar assistindo", "Keep watching"), Ui.tr("Parar", "Stop"), -1, { goNext(false) }) { finish() }
            return
        }
        if (autoplay && now) {
            goNext(true)
            return
        }
        card = Card.NEXT
        val s = if (credits) minOf(UP_NEXT_S, Math.max(1, (left / 1000).toInt())) else Math.max(1, (left / 1000).toInt())
        cardFor = s * 1000L
        cardUntil = if (autoplay) SystemClock.uptimeMillis() + cardFor else 0
        val no = {
            card = Card.NONE
            refused = true
            endHere = !credits
            nobodyAt = 0
            if (ranOut) finish()
        }
        // Where the credits aren't marked the story may still go on: a button in the corner, not the whole screen.
        if (!credits) view.next({ goNext(false) }, no)
        else page(if (autoplay) Ui.tr("Próximo episódio em ", "Next episode in ") else Ui.tr("A seguir", "Up next"),
            Ui.tr("Assistir", "Play now"), if (ranOut) Ui.tr("Agora não", "Not now") else Ui.tr("Ver os créditos", "Watch credits"), if (autoplay) s else -1, { goNext(false) }, no)
        view.changed()
    }

    /** How near the next one is to beginning by itself, 0..1; -1: it doesn't. */
    fun nextShare(): Float = if (card != Card.NEXT || cardUntil <= 0 || cardFor <= 0) -1f else 1 - Ui.clamp((cardUntil - SystemClock.uptimeMillis()) / cardFor.toFloat())

    /** `alone`: nobody pressed anything for it. */
    fun goNext(alone: Boolean) {
        val nx = next()
        val then = coming()
        if (nx == null && then == null) return
        keep(true)
        if (alone) still.began(if (play.tv) 1 else 2) else still.pressed()
        view.away()
        card = Card.NONE
        nobodyAt = 0
        view.skip(null)
        view.hideBar()
        open(if (nx != null) play.with(nx) else then!!.play, -1)
    }

    fun go(e: VodEpisode) {
        keep(true)
        view.hideBar()
        open(play.with(e), -1)
    }

    private fun ended() {
        over = true
        ranOut = true
        keep(true)
        if (card == Card.NEXT && cardUntil == 0L && !view.page.showing()) {      // only the button: now there's room for the page
            view.away()
            card = Card.NONE
            val then = coming()
            if (then != null && goesOn() && !still.ask()) {
                goNext(true)
                return
            }
            if (then != null) offerTitle(then, true, false) else next()?.let { offer(it, true, 0, false) }
            nobodyAt = SystemClock.uptimeMillis() + NOBODY
            return
        }
        if (choosing) return      // (the choice is theirs)
        if (card == Card.NEXT && coming() != null && goesOn() && !waits) {      // the credits have ended
            goNext(true)
            return
        }
        if (card != Card.NONE) {      // it's still asking: it waits, the stream let go
            if (nobodyAt == 0L) nobodyAt = SystemClock.uptimeMillis() + NOBODY
            if (card == Card.NEXT && cardUntil > 0) goNext(true)
            return
        }
        val nx = next()
        val r = set()
        if (nx == null && r != null && !endHere && comingOf == titleKey(play)) {
            val then = coming()
            if (then == null) closing(r)
            else if (goesOn() && !still.ask()) goNext(true)
            else if (refused && !goesOn()) finish()
            else {
                offerTitle(then, true, false)
                nobodyAt = SystemClock.uptimeMillis() + NOBODY
            }
            return
        }
        if (nx == null || !autoplay || endHere) finish()
        else if (still.ask()) offer(nx, true, 0, false)
        else goNext(true)
    }

    // MARK: - Where it is, kept

    /** The accounts: when they were last told, how much was watched since, and whether that it's over. */
    private var toldAt = 0L
    private var watched = 0L
    private var toldDone = false
    private var toldKey = ""

    /** Terminal helper (set_pref vodRehearse=<seconds>): everything begins that long before its end and nothing's kept, to try what comes after. */
    private val rehearsal: Int get() = VodCatalog.prefs(this).getInt("vodRehearse", 0)

    /** `tell`: the accounts now too (VodSync), not only this TV; they're told once a minute besides. */
    private fun keep(tell: Boolean) {
        val length = length()
        if (!ready || length <= 0 || pendingPercent > 0 || rehearsal > 0) return
        val at = position()
        savedAt = SystemClock.uptimeMillis()
        if (at < 30_000 && !over) return      // opened and left: not begun
        val done = over || VodPlay.percent(at, length) >= VodPlay.FINISHED
        VodPlaces.save(this, play.key(), at, length, done)
        if (play.imdb.isEmpty() || toldDone || !tell && !done && savedAt - toldAt < TELL) return
        toldAt = savedAt
        toldDone = done
        VodSync.tell(this, WatchPoint(play.imdb, play.season, play.episode, play.name, at, length, watched, System.currentTimeMillis(), done))
        watched = 0
    }

    /** A Kids profile's watching counts here too; its time over (or bedtime), it stops. */
    private var familyLast: Long = 0
    private fun family() {
        if (!LiveFamily.on(this) || !LiveProfiles.kids(this)) return
        val now = System.currentTimeMillis()
        val id = LiveProfiles.active(this).id
        val watching = player?.isPlaying == true
        if (watching) LiveFamily.add(this, id, now, LiveFamily.tick(familyLast, now))
        familyLast = if (watching) now else 0
        if (LiveFamily.stopNow(this, id, now) != LiveFamily.NONE) finish()
    }

    // MARK: - The picture and the tracks

    private fun matchFrameRate() {
        val p = player ?: return
        if (!LiveOptions.frameRate(this)) {
            setDisplayMode(0)
            return
        }
        val fps = frameRate.of(p)
        if (fps <= 0) return
        LivePlayers.mode(windowManager.defaultDisplay, fps)?.let { setDisplayMode(it.modeId) }
    }

    private fun setDisplayMode(id: Int) {
        val lp = window.attributes
        if (lp.preferredDisplayModeId == id) return
        lp.preferredDisplayModeId = id
        window.attributes = lp
    }

    private fun layoutVideo() {
        val sw = root.width
        val sh = root.height
        if (sw <= 0) {
            root.post { layoutVideo() }
            return
        }
        if (tiny) {      // the credits, in the corner of the next one's page
            val k = sw / 1920f
            val p = VodUpNext.place()
            val w = (p[2] - p[0]) * k
            val h = (p[3] - p[1]) * k
            val z = minOf(w / aspect, h)
            place(Math.round(z * aspect), Math.round(z), Math.round(p[0] * k + (w - z * aspect) / 2), Math.round(p[1] * k + (h - z) / 2))
            return
        }
        val mode = LiveOptions.aspect(this)
        var vw = sw
        var vh = Math.round(sw / aspect)
        if (mode == Live.STRETCH) vh = sh
        else if (if (mode == Live.ZOOM) vh < sh else vh > sh) {
            vh = sh
            vw = Math.round(sh * aspect)
        }
        place(vw, vh, (sw - vw) / 2, (sh - vh) / 2)
    }

    private fun place(w: Int, h: Int, left: Int, top: Int) {
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        if (lp.width == w && lp.height == h && lp.leftMargin == left && lp.topMargin == top) return
        lp.width = w
        lp.height = h
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = left
        lp.topMargin = top
        surface.layoutParams = lp
    }

    private var tiny = false
    private fun small(on: Boolean) {
        if (tiny == on) return
        tiny = on
        layoutVideo()
    }

    /** Where the picture is (a subtitle that's a picture has its place in it). */
    fun videoPlace(): FloatArray {
        val lp = surface.layoutParams as FrameLayout.LayoutParams
        if (lp.width <= 0 || lp.height <= 0) return floatArrayOf(0f, 0f, root.width.toFloat(), root.height.toFloat())
        return floatArrayOf(lp.leftMargin.toFloat(), lp.topMargin.toFloat(), (lp.leftMargin + lp.width).toFloat(), (lp.topMargin + lp.height).toFloat())
    }

    /** The panel at the right, while one's up. */
    private var panel: VodPanel? = null

    private fun open(section: Int, make: () -> List<VodPanel.Section>) {
        view.hideBar()
        view.beside = true
        panel = VodPanel(this, make).also {
            it.begin(section)
            it.setOnDismissListener {
                panel = null
                view.beside = false
            }
            it.show()
        }
    }

    /** The sound and the subtitles, beside the film; `words`: on the subtitles. */
    fun pickTracks(words: Boolean) = open(if (words) 1 else 0) {
        fun tracks(type: Int): List<VodPanel.Row> {
            val on = LivePlayers.selected(player, type)
            return LivePlayers.names(player, type).mapIndexed { i, n ->      // "English · 5.1": the sound at the right
                VodPanel.Row(n.substringBefore(" · "), n.substringAfter(" · ", ""), i == on) { select(type, i) }
            }
        }
        val texts = tracks(C.TRACK_TYPE_TEXT)
        val sizes = LiveOptions.CC_SIZES.size
        val size = LiveOptions.ccSize(this)
        val out = arrayListOf(
            VodPanel.Section(Ui.tr("Áudio", "Audio"), tracks(C.TRACK_TYPE_AUDIO), Ui.tr("Sem outra faixa de áudio", "No audio tracks")),
            VodPanel.Section(Ui.tr("Legendas", "Subtitles"), if (texts.isEmpty()) texts else
                listOf(VodPanel.Row(Ui.tr("Desligadas", "Off"), "", texts.none { it.on }) { select(C.TRACK_TYPE_TEXT, -1) }) + texts,
                Ui.tr("Este título não tem legendas", "This title has no subtitles")))
        if (texts.isNotEmpty()) out.add(VodPanel.Section(Ui.tr("Aparência", "How they look"), listOf(
            VodPanel.Row(Ui.tr("Tamanho", "Size"), LiveOverlay.SIZES[size], turn = {
                LiveOptions.setCaptions(this, (size + it + sizes) % sizes, LiveOptions.ccColor(this), LiveOptions.ccStyle(this))
                view.captionsChanged()
            }),
            VodPanel.Row(Ui.tr("Sincronia", "Timing"), timing(later), turn = { shift(it) }))))
        out
    }

    /** How much later the subtitles come than the file has them, ms: for what plays now. */
    @Volatile private var later = 0L
    private fun timing(ms: Long): String = if (ms == 0L) Ui.tr("Em sincronia", "In sync")
        else String.format(Ui.locale(), "%.2f s ", Math.abs(ms) / 1000f) + if (ms > 0) Ui.tr("depois", "later") else Ui.tr("antes", "earlier")

    private fun shift(dir: Int) {
        later = (later + dir * 250L).coerceIn(-30_000L, 30_000L)
    }

    /** What the file is, as Live TV's badges (Settings › On demand › Stream badges); none with them off. */
    fun badges(): List<String> {
        val p = player ?: return emptyList()
        if (!VodCatalog.prefs(this).getBoolean("vodBadges", true)) return emptyList()
        return LiveStreamTags.of(p.videoFormat, p.audioFormat, frameRate.measured)
    }

    fun pickPicture() = open(0) {
        val now = LiveOptions.aspect(this)
        listOf(VodPanel.Section(Ui.tr("Imagem", "Picture"), listOf(Live.FIT, Live.ZOOM, Live.STRETCH).map { m ->
            VodPanel.Row(LiveOverlay.pictureName(m), "", m == now) {
                LiveOptions.setAspect(this, m)
                layoutVideo()
            }
        }))
    }

    /** Which of the provider's files of it. */
    fun pickCopy() = open(0) {
        listOf(VodPanel.Section(Ui.tr("Versão", "Version"), play.copies.mapIndexed { i, e ->
            VodPanel.Row((i + 1).toString() + ". " + e.name, e.ext.uppercase(), i == play.copy, closes = true) {
                if (i != play.copy) {
                    keep(true)
                    open(play.withCopy(i), position())
                    skips = emptyList()
                }
            }
        }))
    }

    fun pickEpisode() {
        view.hideBar()      // (it would show through)
        keep(false)
        VodPicker.show(this, play, episodes, play.season, true) { if (it.season != play.season || it.number != play.episode) go(it) }
    }

    /** Remembered as Live TV's are: the language, subtitles on or off. */
    private fun select(type: Int, index: Int) {
        val pl = player ?: return
        val p = pl.trackSelectionParameters.buildUpon()
        if (type == C.TRACK_TYPE_TEXT) {
            LiveOptions.setSubtitles(this, index >= 0)
            LivePlayers.subtitles(p, index >= 0)
        }
        val t = if (index < 0) null else LivePlayers.at(pl, type, index)
        if (t == null) {
            pl.trackSelectionParameters = p.clearOverridesOfType(type).setTrackTypeDisabled(type, true).build()
            view.captions("", emptyList())
            return
        }
        val clean = LiveTrackNames.clean(t.first.getFormat(t.second).language)
        if (type == C.TRACK_TYPE_AUDIO && clean.isNotEmpty()) {
            LiveOptions.setAudioLanguage(this, clean)
            p.setPreferredAudioLanguage(clean)
        }
        pl.trackSelectionParameters = p.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(t.first, t.second)).build()
    }

    // MARK: - The phone remote

    private fun stretch(): VodSkip? = if (!ready || length() <= 0) null else VodSkips.at(skips, position(), length())

    /** What the phone asks of it, and how it is now. */
    private fun phone(what: String, with: JSONObject): JSONObject {
        if (what != "now" && what != "tracks" && what != "episodes") still.pressed()
        when (what) {
            "toggle" -> togglePause()
            "seek" -> { seek(with.optLong("to").coerceIn(0, maxOf(0L, length() - 1000))); view.moved() }
            // The pad's sides: only while they'd move the film, else they're arrows (its buttons, a panel).
            "by", "side" -> {
                if (what == "side" && (panel != null || !view.free() || !hasWindowFocus())) return JSONObject().put("arrow", true)
                if (ready) { seek((position() + with.optLong("ms")).coerceIn(0, maxOf(0L, length() - 1000))); view.moved() }
            }
            "skip" -> stretch()?.let { skip(it) }
            "next" -> goNext(false)
            "tracks" -> return JSONObject().put("audio", PhoneLink.tracks(LivePlayers.names(player, C.TRACK_TYPE_AUDIO), LivePlayers.selected(player, C.TRACK_TYPE_AUDIO)))
                .put("subs", PhoneLink.tracks(LivePlayers.names(player, C.TRACK_TYPE_TEXT), LivePlayers.selected(player, C.TRACK_TYPE_TEXT)))
                .put("size", LiveOverlay.SIZES[LiveOptions.ccSize(this)]).put("timing", timing(later))
            "track" -> select(if (with.optBoolean("audio")) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT, with.optInt("at", -1))
            "size" -> {
                val n = LiveOverlay.SIZES.size
                LiveOptions.setCaptions(this, (LiveOptions.ccSize(this) + with.optInt("dir")).coerceIn(0, n - 1), LiveOptions.ccColor(this), LiveOptions.ccStyle(this))
                view.captionsChanged()
            }
            "timing" -> shift(with.optInt("dir"))
            "episodes" -> {
                val out = org.json.JSONArray()
                for (e in episodes) {
                    val fact = VodSeason.known(play.tmdb, e.season)?.get(e.number)
                    out.put(JSONObject().put("season", e.season).put("number", e.number)
                        .put("name", VodPlay.title(e.title).ifEmpty { fact?.name.orEmpty() }).put("minutes", fact?.minutes?.takeIf { it > 0 } ?: e.minutes)
                        .put("on", e.season == play.season && e.number == play.episode))
                }
                return JSONObject().put("list", out)
            }
            "episode" -> episodes.firstOrNull { it.season == with.optInt("season") && it.number == with.optInt("number") }
                ?.let { if (it.season != play.season || it.number != play.episode) go(it) }
        }
        return phoneNow()
    }

    private fun phoneNow(): JSONObject {
        val out = JSONObject().put("mode", "watch").put("title", play.name).put("art", play.back).put("logo", play.logo).put("tv", play.tv)
            .put("pos", position()).put("dur", length()).put("paused", paused()).put("loading", loading()).put("failed", failed)
            .put("many", episodes.size > 1).put("next", card == Card.NEXT).put("nextName", if (coming() == null) "" else if (coming()!!.title.tv) "Next series" else "Next film")
        if (play.tv && play.episode > 0) out.put("sub", "S" + play.season + " E" + play.episode + (if (play.episodeTitle.isEmpty()) "" else " · " + VodPlay.title(play.episodeTitle)))
        val length = length()
        if (length > 0) {
            val marks = org.json.JSONArray()
            for (s in skips) marks.put(JSONObject().put("kind", s.kind.name.lowercase()).put("from", s.from).put("to", s.end(length)))
            out.put("marks", marks)
            stretch()?.let { out.put("skip", it.kind.name.lowercase()) }
        }
        com.glasslauncher.tv.data.PhonePad.now()?.let { out.put("typing", com.glasslauncher.tv.data.PhonePad.json(it)) }
        return out
    }

    // MARK: - Keys

    private var backDownAt = 0L
    private var backHeldHome = false
    private val mouse by lazy { com.glasslauncher.tv.ui.Mouse.Window(this) { dispatchKeyEvent(it) } }
    override fun dispatchGenericMotionEvent(ev: android.view.MotionEvent): Boolean = mouse.generic(ev) || super.dispatchGenericMotionEvent(ev)
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean = mouse.touch(ev, currentFocus, clickIsOk = true) || super.dispatchTouchEvent(ev)

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!::play.isInitialized) return super.dispatchKeyEvent(e)
        NavSound.onKey(this, e)
        if (e.action == KeyEvent.ACTION_DOWN && !e.isSystem || e.keyCode == KeyEvent.KEYCODE_BACK) still.pressed()
        // Hold Back: Glassio's Home (Settings › Hold Back for Home).
        if (e.keyCode == KeyEvent.KEYCODE_BACK && VodCatalog.prefs(this).getBoolean("holdBackHome", true)) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { backDownAt = SystemClock.uptimeMillis(); backHeldHome = false }
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount > 0) {
                if (!backHeldHome && (e.isLongPress || SystemClock.uptimeMillis() - backDownAt >= 500)) {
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
            if (e.action == KeyEvent.ACTION_UP && backHeldHome) { backHeldHome = false; return true }
        }
        if (view.key(e)) return true
        return super.dispatchKeyEvent(e)
    }

    /** Back with nothing of its own open. */
    fun leave() = finish()
}
