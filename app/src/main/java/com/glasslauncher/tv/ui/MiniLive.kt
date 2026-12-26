@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.ui

import android.view.SurfaceView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.glasslauncher.tv.live.HomeApps
import com.glasslauncher.tv.live.LiveHome

/**
 * Watch on Home (Live TV's menu): the channel goes on in a small glass window at the top right of the home screen,
 * under the weather, while you browse. It's selected as it opens: OK goes full screen in Live TV, Up / Down (or the
 * remote's channel buttons) change the channel, Left goes back to the home screen. Back selects it again, and Back on
 * it closes it (MainActivity takes Back first). Leaving the home screen (an app, Live TV, the screensaver) closes it
 * too, which lets the provider's one connection go.
 */
object MiniLive {
    val now = mutableStateOf<LiveHome.Mini?>(null)
    /** Whether the window has the focus (the keys above are its). */
    val selected = mutableStateOf(false)
    /** Bumped to give the window the focus (Back while it isn't selected). */
    val selectRequest = mutableIntStateOf(0)
    /** A channel change on its way: the caption says so, and another one waits for it. */
    val changing = mutableStateOf(false)

    /** On a page whose top right is in use (Search's results): the window sits at the bottom right, a little smaller. */
    val low = mutableStateOf(false)
    /** When the channel in it was asked for (uptime), for the log. */
    internal var askedAt = 0L
    /** Closed by hand (Back): a channel kept playing is let go at once, not left for Live TV. */
    internal var byHand = false

    fun close(hand: Boolean = false) { byHand = hand; now.value = null; selected.value = false; changing.value = false; early?.release(false); early = null }

    /** The player of a channel that goes on from Live TV, started before its window is drawn (which takes it on). */
    internal var early: MiniPlayer? = null
    /** The window's player, playing on under Live TV as it opens until that has the channel. */
    private var handing: MiniPlayer? = null
    internal var playing: MiniPlayer? = null
    /** A window that let its player go is made anew. */
    internal val turn = mutableIntStateOf(0)

    /** Just left Live TV, its channel `m` still going, in `kept` (joined already): on in the window. Main thread. */
    fun goOn(ctx: android.content.Context, m: LiveHome.Mini, kept: com.glasslauncher.tv.live.KeptStream) {
        if (now.value != null) { kept.release(false); return }
        early = MiniPlayer(ctx.applicationContext, m, kept).also { it.play(m) }
        now.value = m
    }

    /** The home screen goes: so does the window, except that Live TV opening on its channel is given it without a break. */
    fun paused() {
        val m = now.value ?: return
        val p = playing
        val toLive = android.os.SystemClock.uptimeMillis() - HomeApps.openedAt < 1500 && (HomeApps.openedOn < 0 || HomeApps.openedOn == m.channel)
        if (p == null || !toLive || !p.handOver()) { close(); return }
        handing = p
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (handing === p) handedOver() }, HomeApps.TRAIL_MS)
    }

    /** Live TV has it (or never came), or the home screen is back: let go here. */
    internal fun handedOver() {
        val p = handing ?: return
        handing = null
        p.release(false)       // now: a stopped screen isn't drawn again until it's back
        turn.intValue++
        close()
    }

    fun resumed() = handedOver()

    /** The channel before (-1) or after (1), in the same category as Live TV goes through them. */
    fun step(ctx: android.content.Context, dir: Int) {
        val m = now.value ?: return
        if (changing.value) return
        changing.value = true
        Thread({
            val next = runCatching { LiveHome.miniStep(ctx.applicationContext, m.channel, dir) }.getOrNull()
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                changing.value = false
                if (next != null && now.value != null) {
                    now.value = next
                    // The one watched last from now on: the home screen's Live TV card, History, Live TV's next start.
                    Thread({
                        runCatching { LiveHome.miniWatched(ctx.applicationContext, next.channel) }
                        runCatching { com.glasslauncher.tv.data.LiveCards.refresh(ctx.applicationContext) }
                    }, "mini-live-watched").start()
                }
                else if (next == null && now.value != null) toast(ctx, "No other channel to go to")
            }
        }, "mini-live-step").start()
    }
}

@Composable
fun MiniLiveWindow() {
    val m = MiniLive.now.value ?: return
    androidx.compose.runtime.key(MiniLive.turn.intValue) { MiniWindow(m) }
}

/** The small window's player, for as long as the window shows: a channel change swaps what it plays (never two connections at once). */
internal class MiniPlayer(private val ctx: android.content.Context, first: LiveHome.Mini, joined: com.glasslauncher.tv.live.KeptStream? = null) {
    // A channel kept playing (LiveKeep): Live TV's own stream, still open, from its buffer.
    private val kept = joined ?: if (first.kept) com.glasslauncher.tv.live.KeptStream(ctx) else null
    private val guard = com.glasslauncher.tv.live.LiveOptions.Unstuck(androidx.media3.exoplayer.DefaultLoadControl())
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var on: LiveHome.Mini? = null
    /** Live TV has the sound until this one goes: it isn't asked for before (which would stop it there). */
    private var waiting = first.kept
    private var gone = false
    val player: ExoPlayer = run {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(LiveHome.userAgent())
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(20_000)
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, http)))
            .setLoadControl(guard)
            .build()
    }

    init {
        player.setAudioAttributes(SOUND, !waiting)
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                android.util.Log.i("Glassio", "small window: picture after ${android.os.SystemClock.uptimeMillis() - MiniLive.askedAt} ms" + if (on?.kept == true) " (kept playing)" else "")
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying || on?.kept != true) return
                soundMine()
                kept?.playing(player.currentPosition)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) main.post { MiniLive.handedOver() }
            }

            override fun onPlayerError(error: PlaybackException) {
                toast(ctx, "Couldn't play ${MiniLive.now.value?.name.orEmpty()}")
                MiniLive.close()
            }
        })
        player.playWhenReady = true
    }

    private fun soundMine() {
        if (!waiting || gone) return
        waiting = false
        player.setAudioAttributes(SOUND, true)
    }

    fun play(m: LiveHome.Mini) {
        if (m === on || gone) return
        on = m
        MiniLive.askedAt = android.os.SystemClock.uptimeMillis()
        val kept = kept
        if (m.kept && kept != null) {
            kept.joined?.let { startKept(kept, it); return }
            // Where to join it is Live TV's to say, once it's there: asked off the screen's thread.
            Thread({
                val at = runCatching { kept.join() }.getOrNull()
                main.post {
                    if (gone || on !== m) return@post
                    if (at == null) MiniLive.close() else startKept(kept, at)      // null: Live TV went, its stream with it
                }
            }, "kept-join").start()
            return
        }
        guard.holdUntil = 0
        soundMine()
        player.setMediaItem(MediaItem.Builder().setUri(m.url).apply { if (m.mime.isNotBlank()) setMimeType(m.mime) }.build())
        player.prepare()
    }

    private fun startKept(stream: com.glasslauncher.tv.live.KeptStream, at: LongArray) {
        guard.holdUntil = at[1]
        if (at[1] == 0L) soundMine()
        player.setMediaSource(HomeApps.kept(stream), at[0])
        player.prepare()
    }

    /** Another channel: the kept one closed first (most providers allow one at a time). */
    suspend fun change(m: LiveHome.Mini) {
        if (m === on) return
        if (kept != null) {
            player.stop()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { kept.release(true) }
        }
        play(m)
    }

    /** Live TV opens on the channel: whether it's played on here until it's there (a kept one, already going). */
    fun handOver(): Boolean {
        if (on?.kept != true || kept == null || !player.isPlaying || !HomeApps.overlaps(player.audioFormat?.sampleMimeType)) return false
        kept.handing()
        return true
    }

    fun release(hand: Boolean) {
        if (gone) return
        gone = true
        player.release()
        kept?.release(hand)
    }

    private companion object {
        val SOUND: AudioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    }
}

@Composable
private fun MiniWindow(m: LiveHome.Mini) {
    val ctx = LocalContext.current
    val s = LocalConfiguration.current.screenWidthDp / 960f
    val focus = LocalFocusManager.current
    val mine = remember { MiniLive.early?.also { MiniLive.early = null } ?: MiniPlayer(ctx.applicationContext, m) }
    DisposableEffect(mine) {
        MiniLive.playing = mine
        onDispose {
            if (MiniLive.playing === mine) MiniLive.playing = null
            mine.release(MiniLive.byHand)
            MiniLive.byHand = false
        }
    }
    LaunchedEffect(m) { mine.change(m) }
    val req = remember { FocusRequester() }
    val selected by MiniLive.selected
    val changing by MiniLive.changing
    // Selected as it opens, and again when Back asks for it.
    // (A channel that only went on playing leaves the focus where you're going.)
    val asked = remember { MiniLive.selectRequest.intValue }
    LaunchedEffect(MiniLive.selectRequest.intValue) {
        if (m.kept && MiniLive.selectRequest.intValue == asked) return@LaunchedEffect
        kotlinx.coroutines.delay(250); runCatching { req.requestFocus() }
    }
    val lift by animateFloatAsState(if (selected) 1f else 0f, tween(160), label = "miniLift")
    val shape = RoundedCornerShape((14 * s).dp)
    val inner = 9 * s
    Box(Modifier.fillMaxSize()) {
        Column(
            (if (MiniLive.low.value) Modifier.align(Alignment.BottomEnd).padding(bottom = (12 * s).dp, end = (40 * s).dp).width((166 * s).dp)
                else Modifier.align(Alignment.TopEnd).padding(top = (50 * s).dp, end = (40 * s).dp).width((272 * s).dp))
                .graphicsLayer { val k = 1f + 0.04f * lift; scaleX = k; scaleY = k; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, if (MiniLive.low.value) 1f else 0f) }
                .focusRequester(req)
                .onFocusChanged { MiniLive.selected.value = it.isFocused }
                .onPreviewKeyEvent { ev ->
                    val down = ev.type == KeyEventType.KeyDown
                    when (ev.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            // On release: full screen in Live TV on this channel (this window closes as the home screen goes).
                            if (ev.type == KeyEventType.KeyUp) runCatching { ctx.startActivity(LiveHome.open(ctx, m.channel, false)) }
                            true
                        }
                        Key.DirectionUp, Key.ChannelUp -> { if (down) MiniLive.step(ctx, -1); true }
                        Key.DirectionDown, Key.ChannelDown -> { if (down) MiniLive.step(ctx, 1); true }
                        Key.DirectionLeft -> { if (down) focus.moveFocus(FocusDirection.Left); true }
                        Key.DirectionRight -> true
                        else -> false
                    }
                }
                .focusable()
                .clip(shape).background(FLOAT)
                .border(if (selected) 1.5.dp else 0.8.dp, Color.White.copy(alpha = 0.22f + 0.6f * lift), shape)
                .padding((5 * s).dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                // A SurfaceView (the video straight to the screen: nothing for the GPU to redraw), so square: the
                // frame's colour drawn over its corners rounds it.
                AndroidView(
                    factory = { c -> SurfaceView(c).also { v -> v.keepScreenOn = true; mine.player.setVideoSurfaceView(v) } },
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                )
                Canvas(Modifier.fillMaxSize()) {
                    val r = inner * density
                    val corners = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
                        addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
                    }
                    drawPath(corners, FLOAT)
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = (4 * s).dp, end = (4 * s).dp, top = (6 * s).dp, bottom = (2 * s).dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("LIVE", color = Color.White, fontSize = (7 * s).sp, fontWeight = FontWeight.Bold, letterSpacing = (0.6f * s).sp,
                    modifier = Modifier.background(LocalAccent.current, RoundedCornerShape((4 * s).dp)).padding(horizontal = (5 * s).dp, vertical = (1.5f * s).dp))
                Spacer(Modifier.width((7 * s).dp))
                Text(if (changing) "Changing channel…" else m.name, color = Color.White.copy(alpha = 0.92f), fontSize = (10 * s).sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width((8 * s).dp))     // a long name stops short of the keys
                Text(if (selected) (if (MiniLive.low.value) "OK" else "OK full screen  ·  ▲▼") else if (MiniLive.low.value) "Back" else "Back to select", color = AppleSecondary,
                    fontSize = (8 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
