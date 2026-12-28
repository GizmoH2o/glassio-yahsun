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

        fun intent(c: Context, play: VodPlay): Intent = Intent(c, VodPlayer::class.java).putExtra(EXTRA, play.json().toString())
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
    private enum class Card { NONE, NEXT, ASKING }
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
        }
        ranOut = false
        small(false)
        // Loaded ahead: straight on to it, no opening. The same series, over the same one connection: nothing to look up again.
        ahead?.let { had ->
            if (at < 0 && had.p.key() == p.key() && had.p.copy == p.copy && inHand() >= VodPlay.START_MS) {
                AppLog.w("on demand: goes on with " + inHand() / 1000 + " s of it loaded ahead")
                view.onward()
                start(had.p, had.url, episodes, at, null)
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
                val found = resolve(known)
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
    }

    // MARK: - The next one, loaded ahead

    private class Ahead(val p: VodPlay, val url: String)

    /** Waiting behind this one in the player, which only loads it once this one's file is all in: one connection at a time. */
    private var ahead: Ahead? = null
    /** The episode it was looked up from: once for each. */
    private var aheadOf = ""
    /** It has come to its end (with another behind it the player only pauses there). */
    private var ranOut = false

    private fun loadAhead() {
        val nx = next() ?: return
        if (ahead != null || aheadOf == play.key() || !VodCatalog.prefs(this).getBoolean("vodPreload", true)) return
        aheadOf = play.key()
        val mine = token
        val p = play.with(nx)
        io.execute {
            try {
                if ((VodPlaces.of(this, p)?.let { !it.done && (it.at > 0 || it.percent > 1) }) == true) return@execute      // it goes on from its middle
                val found = resolve(p)
                main.post {
                    val pl = player
                    if (mine != token || pl == null || !ready || pl.mediaItemCount != 1) return@post
                    ahead = Ahead(found.first, found.second)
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
            fail(VodPlay.Failure.of(status, e.errorCode), if (ready && pendingPercent == 0) position() else wantedAt)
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
        if (nx != null && length - at < AHEAD) loadAhead()
        val ending = s != null && (s.kind == VodSkip.Kind.CREDITS || s.kind == VodSkip.Kind.PREVIEW) && VodSkips.over(skips, s, length)
        if (ending) over = true
        if (nx != null && (ending || length - at <= NEAR_END) && !(view.up() && card == Card.NONE)) {      // (not over the bar in use)
            view.skip(null)
            // ("Are you still watching?" stops it: only once the story's over, at the credits or the very end.)
            if (card == Card.NONE && !refused && p.isPlaying && (ending || !autoplay || !still.ask())) offer(nx, ending, length - at, ending && VodSkips.mode(this, VodSkip.Kind.CREDITS, true) == VodSkips.AUTO)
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
            view.page.show(VodUpNext.About(headline, name, meta, fact?.plot?.ifEmpty { null } ?: nx.plot, yes, no), s, go) {
                small(false)
                not()
            }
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
        val nx = next() ?: return
        keep(true)
        if (alone) still.began() else still.pressed()
        view.away()
        card = Card.NONE
        nobodyAt = 0
        view.skip(null)
        view.hideBar()
        open(play.with(nx), -1)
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
            next()?.let { offer(it, true, 0, false) }
            nobodyAt = SystemClock.uptimeMillis() + NOBODY
            return
        }
        if (card != Card.NONE) {      // it's still asking: it waits, the stream let go
            if (nobodyAt == 0L) nobodyAt = SystemClock.uptimeMillis() + NOBODY
            if (card == Card.NEXT && cardUntil > 0) goNext(true)
            return
        }
        val nx = next()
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

    /** `tell`: the accounts now too (VodSync), not only this TV; they're told once a minute besides. */
    private fun keep(tell: Boolean) {
        val length = length()
        if (!ready || length <= 0 || pendingPercent > 0) return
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
            .put("many", episodes.size > 1).put("next", card == Card.NEXT)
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
