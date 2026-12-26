package com.glasslauncher.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.ui.RawText as Text   // its sizes lifted as every screen's are (legibleSp), words as they are
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.NowPlaying
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawBehind

/** The music player's shared bits: what opens the menu on its music page (the dock's Music icon). */
object MusicUi {
    /**
     * Music mode takes the page only over the carousel: with your own picture, photos, video or the screensaver's
     * videos as the background, that background stays and the island shows the music instead.
     */
    fun stageAllowed(st: com.glasslauncher.tv.data.Settings): Boolean =
        when (st.bgMode) { "image" -> st.bgImage.isBlank(); "video" -> st.bgVideo.isBlank(); "aerial", "photos" -> false; else -> true }

    /** The music page's background for one song: the artwork blurred (the page) and its small copy for the glass. */
    class StagePics(val back: androidx.compose.ui.graphics.ImageBitmap, val glass: androidx.compose.ui.graphics.ImageBitmap?)
    /** The song's pictures now, the last song's while the new one fades in over it, and that fade (0..1). */
    val stageCur = mutableStateOf<StagePics?>(null)
    val stagePrev = mutableStateOf<StagePics?>(null)
    val stageMix = androidx.compose.animation.core.Animatable(1f)
    private var stageKey: String? = null
    /** Bumped each time Glassio comes back on screen (YouTube's playing counts again only after 3 s from then). */
    val resumedRev = androidx.compose.runtime.mutableIntStateOf(0)
    /** Paused: the music page (and the glass over it) dims; 0..0.6, the same scale as the open-dock veil. */
    val pauseDim = androidx.compose.animation.core.Animatable(0f)
    /** Now Playing, full screen (Control Center's Now playing): as Apple TV's Music shows the song. */
    val fullOpen = mutableStateOf(false)
    /** Whether the selection was in the music player (it goes back to the carousel or the dock when the player goes). */
    var stageFocused = false

    /**
     * The same artwork comes as a new picture with every update from the music app (each position change): a few
     * of its pixels tell whether it is really another one.
     */
    fun artKey(b: android.graphics.Bitmap?): String? = b?.let {
        runCatching {
            var h = it.width * 31 + it.height
            for (y in 1..5) for (x in 1..5) h = h * 31 + it.getPixel(it.width * x / 6, it.height * y / 6)
            "${it.width}x${it.height}:$h"
        }.getOrNull()
    }

    /**
     * A new song's background: worked out off the main thread (it stuttered when blurred while drawing), then faded
     * in over the last one (both stay fully drawn under it, so the page never dips to black), the glass with it.
     */
    /**
     * The song for the music page: the playing one, or the last one for a moment after it went (between two songs,
     * or while an app changes its session, there is often a moment with no song: the page and the dock's glass
     * flashed the carousel picture). Stop from Glassio takes it away at once.
     */
    @Composable
    fun heldTrack(): NowPlaying.Track? {
        val t by NowPlaying.track.collectAsState()
        var last by remember { androidx.compose.runtime.mutableStateOf<NowPlaying.Track?>(null) }
        // YouTube plays videos too: leaving it with a video on, its session stayed "playing" for a second or two
        // before it stopped, and the music page flashed up and went (taking the selection with it). It counts as
        // music only once it has played on for 3 seconds.
        val yt = t?.pkg?.let { NowPlaying.sometimesMusic(it) } == true
        var ytOk by remember { androidx.compose.runtime.mutableStateOf(false) }
        LaunchedEffect(t?.key, t?.playing, yt, resumedRev.intValue) {
            ytOk = false
            if (yt && t?.playing == true) { delay(3000); ytOk = true }
        }
        // Until then the music app under it (Spotify, paused by the video) stays the page.
        val alt by NowPlaying.alt.collectAsState()
        val usable = if (yt && !ytOk) alt else t
        LaunchedEffect(usable) {
            if (usable != null) last = usable
            else if (android.os.SystemClock.uptimeMillis() - NowPlaying.stoppedAt < 3000 || yt) last = null
            else { delay(1500); last = null }
        }
        return usable ?: last?.takeIf { android.os.SystemClock.uptimeMillis() - NowPlaying.stoppedAt > 3000 }
    }

    suspend fun stageTo(art: android.graphics.Bitmap?) {
        if (art == null) { stageKey = null; stageCur.value = null; stagePrev.value = null; stageMix.snapTo(1f); return }
        val key = artKey(art)
        if (key == stageKey && stageCur.value != null) return
        stageKey = key
        val pics = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { val b = blurredBackdrop(art, 70); StagePics(b, stagePicture(art, b)) }.getOrNull()
        } ?: return
        val old = stageCur.value
        if (old == null) { stageCur.value = pics; return }
        stageMix.snapTo(0f)
        stagePrev.value = old; stageCur.value = pics
        try { stageMix.animateTo(1f, androidx.compose.animation.core.tween(900)) }
        finally { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { stageMix.snapTo(1f); stagePrev.value = null } }
    }

    val openInMenu = mutableStateOf(false)
    const val DOCK_PKG = "music:player"
    /** The dock's Music icon: the music page shows (even with Music mode off) until Back or the music stops. */
    val forced = mutableStateOf(false)
    /** Bumped to put the selection on the music page's Play button. */
    val focusRev = androidx.compose.runtime.mutableIntStateOf(0)
    /** Whether the music page takes the home screen now. */
    fun stageOn(st: com.glasslauncher.tv.data.Settings, song: NowPlaying.Track?): Boolean =
        song != null && ((st.musicOn && st.musicMode && stageAllowed(st)) || forced.value)
    /** The dock's Music icon: the music page if something plays, else Control Center's music page (the apps). */
    fun openFromDock(app: com.glasslauncher.tv.GlassApp) {
        if (NowPlaying.track.value != null) { forced.value = true; focusRev.intValue++ }
        else { openInMenu.value = true; app.requestSettings.intValue = 100; app.requestSettingsRev.intValue++ }
    }

    /** The island opened up (▲ on the screensaver) with its buttons; [islandSel] is the button selected. */
    val islandOpen = mutableStateOf(false)
    val islandSel = androidx.compose.runtime.mutableIntStateOf(2)
    /** Shuffle as the playing app last reported it (the island's shuffle button). */
    val shuffled = NowPlaying.shuffled

    /**
     * A key while the island is open (the screensaver passes them here): ◀ ▶ choose a button, OK presses it,
     * ▼ or Back close it. True when used.
     */
    fun islandKey(ctx: android.content.Context, code: Int): Boolean {
        when (code) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> islandSel.intValue = (islandSel.intValue - 1).coerceAtLeast(0)
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> islandSel.intValue = (islandSel.intValue + 1).coerceAtMost(5)
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER -> when (islandSel.intValue) {
                0 -> NowPlaying.shuffle(ctx, !shuffled.value)
                1 -> NowPlaying.previous()
                2 -> NowPlaying.playPause()
                3 -> NowPlaying.next()
                4 -> { islandOpen.value = false; NowPlaying.stop() }
                // The list: the playing app itself (its queue and playlists).
                5 -> NowPlaying.track.value?.pkg?.let { islandOpen.value = false; openMusicApp(ctx, it) }
            }
            android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_BACK -> islandOpen.value = false
            android.view.KeyEvent.KEYCODE_DPAD_UP -> {}
            else -> return false
        }
        return true
    }

    /**
     * The music mode's background as a small picture (the artwork blurred and darkened, as the stage draws it), so
     * the glass of the dock and menus shows the music page instead of the carousel picture under it.
     */
    fun stagePicture(art: android.graphics.Bitmap, blurred: androidx.compose.ui.graphics.ImageBitmap? = null): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
        val w = 480; val h = 270
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(android.graphics.Color.BLACK)
        val blur = (blurred ?: blurredBackdrop(art, 70)).asAndroidBitmap()
        val sc = maxOf(w.toFloat() / blur.width, h.toFloat() / blur.height)
        val dw = blur.width * sc; val dh = blur.height * sc
        c.drawBitmap(blur, null, android.graphics.RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { alpha = (0.85f * 255).toInt() })
        c.drawColor(android.graphics.Color.argb((0.35f * 255).toInt(), 0, 0, 0))
        out.asImageBitmap()
    }.getOrNull()

    /** The artwork's main colour (for the island's bars), or white. */
    fun tint(b: android.graphics.Bitmap?): Color {
        if (b == null) return Color.White
        return runCatching {
            val s = android.graphics.Bitmap.createScaledBitmap(b, 16, 16, true)
            var best = 0; var bestSat = -1f
            val hsv = FloatArray(3)
            for (y in 0 until 16) for (x in 0 until 16) {
                val p = s.getPixel(x, y)
                android.graphics.Color.colorToHSV(p, hsv)
                val score = hsv[1] * hsv[2]
                if (score > bestSat) { bestSat = score; best = p }
            }
            android.graphics.Color.colorToHSV(best, hsv)
            hsv[2] = hsv[2].coerceAtLeast(0.75f); hsv[1] = hsv[1].coerceAtMost(0.85f)
            Color(android.graphics.Color.HSVToColor(hsv))
        }.getOrDefault(Color.White)
    }

    /** A Music icon for the dock (a note, see-through like the apps' glyph icons). */
    fun dockIcon(): android.graphics.Bitmap {
        val w = 640; val h = 360
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        c.drawOval(w * 0.33f, h * 0.56f, w * 0.45f, h * 0.76f, p)
        c.drawOval(w * 0.55f, h * 0.48f, w * 0.67f, h * 0.68f, p)
        p.strokeWidth = 14f; p.style = android.graphics.Paint.Style.STROKE; p.strokeCap = android.graphics.Paint.Cap.ROUND
        c.drawLine(w * 0.445f, h * 0.66f, w * 0.445f, h * 0.24f, p)
        c.drawLine(w * 0.665f, h * 0.58f, w * 0.665f, h * 0.16f, p)
        p.strokeWidth = 26f; c.drawLine(w * 0.445f, h * 0.27f, w * 0.665f, h * 0.19f, p)
        return b
    }
}

/** Song progress, moving on by itself. */
@Composable
private fun progressOf(t: NowPlaying.Track): Float {
    val v by produceState(0f, t) {
        while (true) { value = if (t.duration > 0) (t.positionNow().toFloat() / t.duration).coerceIn(0f, 1f) else 0f; delay(500) }
    }
    return v
}

/** A few bars rising and falling while the music plays (in the artwork's colour or white). */
@Composable
fun MusicBars(playing: Boolean, color: Color, modifier: Modifier) {
    // About 12 steps a second, and none while paused: at the screen's 60 a second these few bars made the whole
    // home screen draw again all the time (the TV's GPU was always busy, the Library scrolled slower).
    val t by produceState(0f, playing) {
        if (!playing) return@produceState
        while (true) { value = (android.os.SystemClock.uptimeMillis() % 1400L) / 1400f * 6.2832f; delay(80) }
    }
    val on by animateFloatAsState(if (playing) 1f else 0.15f, tween(300), label = "on")
    Canvas(modifier) {
        val n = 4
        val gap = size.width / (n * 2f - 1f)
        for (i in 0 until n) {
            val ph = t + i * 1.7f
            val hgt = size.height * (0.25f + on * 0.75f * (0.5f + 0.5f * kotlin.math.sin(ph * (1f + i * 0.35f)).toFloat()))
            drawRoundRect(color, Offset(i * gap * 2f, (size.height - hgt) / 2f), Size(gap, hgt), CornerRadius(gap / 2f))
        }
    }
}

/**
 * The island at the top of the screensaver while music plays (like the iPhone's): artwork, song, progress and the
 * bars. Black or glass, floating a little below the top or joined to it (like a MacBook's notch).
 */
@Composable
fun MusicIsland(app: GlassApp, s: Float) {
    val st = app.settings
    val t by NowPlaying.track.collectAsState()
    if (t == null) { androidx.compose.runtime.SideEffect { if (MusicUi.islandOpen.value) MusicUi.islandOpen.value = false }; return }
    val tr = t!!
    val k = s * st.islandScale
    // Its look, as the dock's panel is drawn: with the theme (Black AMOLED black, Black on white white, Frosted
    // frosted, Clear clear, Still Glass still glass), or chosen.
    val look = when (st.islandStyle) { "none" -> "none"; "black" -> "amoled"; "glass" -> "water_still"; else -> st.dockStyle }
    val ink = if (look == "bow") Color(0xFF111114) else Color.White
    val inkOn = if (look == "bow") Color.White else Color.Black
    // No background at all: the song and buttons float over the picture (with a soft shadow to stay readable).
    val bare = look == "none"
    val attached = st.islandAttached
    val open = MusicUi.islandOpen.value
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(open) { if (open) { MusicUi.islandSel.intValue = 2 } }
    // Paused for a while: the island goes away (back as soon as it plays, or when opened).
    var away by remember { mutableStateOf(false) }
    LaunchedEffect(tr.playing, open) { if (tr.playing || open) away = false else { kotlinx.coroutines.delay(20_000); away = true } }
    val shown by animateFloatAsState(if (away) 0f else 1f, tween(600), label = "islandShown")
    // (It fades out but stays composed: leaving the composition from here while its animations were still
    // being drawn crashed the home screen once — "a state created after the snapshot was taken".)
    val color = remember(tr.art) { if (st.islandBars == "white") ink else MusicUi.tint(tr.art) }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.spring(0.7f, 260f)) }
    val img = remember(tr.art) { tr.art?.asImageBitmap() }
    // Like the iPhone's Dynamic Island: one shape that grows from its middle (springy, settling softly), its
    // corners rounding out a little, the new content fading in once there is room for it.
    val morph = androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntSize>(0.82f, 320f)
    val grow by animateFloatAsState(if (open) 1f else 0f, androidx.compose.animation.core.spring(0.82f, 320f), label = "island")
    val r = (22 * k + 6 * k * grow).dp
    val shape = if (attached) RoundedCornerShape(bottomStart = r, bottomEnd = r) else RoundedCornerShape(r)
    Box(Modifier.fillMaxWidth().padding(top = if (attached) 0.dp else (14 * s + st.islandOffset * s).dp), contentAlignment = Alignment.TopCenter) {
      // The panel is its own layer under the content and takes its size every frame (as the background of the
      // morphing content itself it vanished while the island opened and closed).
      Box(Modifier.graphicsLayer { scaleX = 0.6f + 0.4f * enter.value; scaleY = scaleX; alpha = enter.value * shown; translationY = (attached).let { if (it) (st.islandOffset * s) * density else 0f } }) {
        if (!bare) GlassPanel(Modifier.matchParentSize(), radius = r, style = look, refract = look.startsWith("water") || look == "liquid", cache = false) {}
        androidx.compose.animation.AnimatedContent(
            targetState = open,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(tween(220, delayMillis = 110)) togetherWith androidx.compose.animation.fadeOut(tween(110)))
                    .using(androidx.compose.animation.SizeTransform(clip = true) { _, _ -> morph })
            },
            contentAlignment = Alignment.TopCenter,
            label = "islandMorph",
            modifier = Modifier.clip(shape),
        ) { isOpen ->
          androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.ui.text.TextStyle(
              shadow = if (bare) androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.7f), blurRadius = 10f) else null)) {
            if (!isOpen) Row(Modifier.padding(start = (8 * k).dp, end = (14 * k).dp, top = ((if (attached) 10 else 7) * k).dp, bottom = (7 * k).dp).widthIn(max = (360 * k).dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (st.islandArt) {
                    Box(Modifier.size((30 * k).dp).clip(RoundedCornerShape((7 * k).dp)).background(Color.White.copy(alpha = 0.1f))) {
                        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Spacer(Modifier.width((9 * k).dp))
                }
                Column(Modifier.weight(1f, fill = false)) {
                    if (st.islandTitle) {
                        Text(tr.title, color = ink, fontSize = (11 * k).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (tr.artist.isNotBlank()) Text(tr.artist, color = ink.copy(alpha = 0.6f), fontSize = (9.5f * k).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (st.islandProgress) {
                        val p = progressOf(tr)
                        Spacer(Modifier.height((5 * k).dp))
                        Box(Modifier.width((150 * k).dp).height((2.5f * k).dp).clip(RoundedCornerShape(50)).background(ink.copy(alpha = 0.22f))) {
                            Box(Modifier.fillMaxWidth(p).height((2.5f * k).dp).background(ink))
                        }
                    }
                }
                Spacer(Modifier.width((12 * k).dp))
                MusicBars(tr.playing, color, Modifier.size((20 * k).dp, (16 * k).dp))
            } else Column(Modifier.padding(start = (18 * k).dp, end = (18 * k).dp, top = ((if (attached) 18 else 15) * k).dp, bottom = (16 * k).dp)) {
                // Open: the artwork, the song, its progress and the buttons (shuffle, ◀◀, play / pause, ▶▶, stop, the app's list).
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size((52 * k).dp).clip(RoundedCornerShape((10 * k).dp)).background(Color.White.copy(alpha = 0.1f))) {
                        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Spacer(Modifier.width((12 * k).dp))
                    Column(Modifier.width((262 * k).dp)) {
                        Text(tr.title, color = ink, fontSize = (13 * k).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (tr.artist.isNotBlank()) Text(tr.artist, color = ink.copy(alpha = 0.65f), fontSize = (11 * k).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width((10 * k).dp))
                    MusicBars(tr.playing, color, Modifier.size((22 * k).dp, (18 * k).dp))
                }
                Spacer(Modifier.height((10 * k).dp))
                val p = progressOf(tr)
                Box(Modifier.width((358 * k).dp).height((3 * k).dp).clip(RoundedCornerShape(50)).background(ink.copy(alpha = 0.22f))) {
                    Box(Modifier.fillMaxWidth(p).height((3 * k).dp).background(ink))
                }
                Spacer(Modifier.height((10 * k).dp))
                val sel = MusicUi.islandSel.intValue
                Row(Modifier.width((358 * k).dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    for (b in 0..5) {
                        val on = sel == b
                        val size = (if (b == 2) 36 else 30) * k
                        val sc by animateFloatAsState(if (on) 1.12f else 1f, androidx.compose.animation.core.spring(0.7f, 700f), label = "ib$b")
                        Box(Modifier.graphicsLayer { scaleX = sc; scaleY = sc }.size(size.dp).clip(CircleShape)
                            .background(if (on) ink else ink.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                            val fg = if (on) inkOn else ink
                            val shuffleOn = MusicUi.shuffled.value
                            Canvas(Modifier.size((size * 0.42f).dp)) {
                                when (b) {
                                    0 -> shuffleGlyph(if (shuffleOn) fg else fg.copy(alpha = 0.4f))
                                    1 -> skipGlyph(fg, false)
                                    2 -> playGlyph(fg, tr.playing)
                                    3 -> skipGlyph(fg, true)
                                    4 -> stopGlyph(fg)
                                    else -> listGlyph(fg)
                                }
                            }
                            if (b == 0 && shuffleOn) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (size * 0.1f).dp).size((size * 0.09f).dp).clip(CircleShape).background(fg))
                        }
                    }
                }
            }
          }
        }
      }
    }
}

/**
 * Now Playing, as on Apple TV: the artwork large over a dark, soft copy of itself; the song, who and the album; how far
 * in, with the times; ◀◀, play / pause and ▶▶ (selected, a button lifts onto the white plate). Back closes it; with
 * nothing playing any more it closes by itself.
 */
@Composable
fun NowPlayingScreen(s: Float, onClose: () -> Unit) {
    val t by NowPlaying.track.collectAsState()
    val tr = t
    if (tr == null) { LaunchedEffect(Unit) { onClose() }; return }
    val img = remember(tr.art) { tr.art?.asImageBitmap() }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as GlassApp
    val words = songWords(app, tr)
    // The position moves on by itself while it plays.
    val now by androidx.compose.runtime.produceState(tr.positionNow(), tr) { while (true) { value = tr.positionNow(); kotlinx.coroutines.delay(500) } }
    fun time(ms: Long) = (ms / 1000).let { "%d:%02d".format(it / 60, it % 60) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (img != null) Image(img, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.35f }, contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.2f), 1f to Color.Black.copy(alpha = 0.75f))))
            Row(Modifier.align(Alignment.Center).padding(horizontal = (60 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                // (With the song's words beside it, the player takes the left two thirds.)
                Box(Modifier.size(((if (words != null) 170 else 220) * s).dp).drawBehind { drawCardShadow() }.clip(RoundedCornerShape((14 * s).dp)).background(Color.White.copy(alpha = 0.1f))) {
                    if (img != null) Image(img, tr.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Spacer(Modifier.width(((if (words != null) 28 else 40) * s).dp))
                Column(Modifier.width(((if (words != null) 290 else 380) * s).dp)) {
                    Text(tr.title, color = Color.White, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height((4 * s).dp))
                    Text(listOf(tr.artist, tr.album).filter { it.isNotBlank() }.joinToString("  ·  "), color = Color.White.copy(alpha = 0.7f),
                        fontSize = (12 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height((22 * s).dp))
                    val p = if (tr.duration > 0) (now.toFloat() / tr.duration).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height((4 * s).dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(p).height((4 * s).dp).background(Color.White))
                    }
                    if (tr.duration > 0) Row(Modifier.fillMaxWidth().padding(top = (5 * s).dp)) {
                        Text(time(now), color = Color.White.copy(alpha = 0.6f), fontSize = (9 * s).sp, modifier = Modifier.weight(1f))
                        Text("-" + time((tr.duration - now).coerceAtLeast(0)), color = Color.White.copy(alpha = 0.6f), fontSize = (9 * s).sp)
                    }
                    Spacer(Modifier.height((22 * s).dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        NowButton(s, 46f, Modifier) { NowPlaying.previous() }
                        Spacer(Modifier.width((22 * s).dp))
                        NowButton(s, 58f, Modifier.focusRequester(first), big = true, playing = tr.playing) { NowPlaying.playPause() }
                        Spacer(Modifier.width((22 * s).dp))
                        NowButton(s, 46f, Modifier, forward = true) { NowPlaying.next() }
                    }
                }
                if (words != null) {
                    Spacer(Modifier.width((36 * s).dp))
                    LyricsPane(tr, words, s, Modifier.width((300 * s).dp).height((420 * s).dp))
                }
            }
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
}

/** One of Now Playing's buttons: ◀◀ or ▶▶ (or, [big], play / pause); selected, it lifts onto the white plate. */
@Composable
private fun NowButton(s: Float, d: Float, modifier: Modifier, big: Boolean = false, playing: Boolean = false, forward: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val k by animateFloatAsState(if (focused && !LocalReduceMotion.current) 1.12f else 1f, tween(180), label = "nowButton")
    Box(modifier.size((d * s).dp).graphicsLayer { scaleX = k; scaleY = k }.then(if (focused) Modifier.drawBehind { drawCardShadow() } else Modifier)
        .onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick).clip(CircleShape)
        .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        val fg = if (focused) Color.Black else Color.White
        Canvas(Modifier.size((d * s * 0.4f).dp)) { if (big) playGlyph(fg, playing) else skipGlyph(fg, forward) }
    }
}

/** A round player button: in the theme's look, white or black, the other way round when selected (like Play). */
@Composable
private fun MusicButton(size: Dp, look: String, light: Boolean, modifier: Modifier = Modifier, active: Boolean = false, onOff: Boolean = false, onClick: () -> Unit, glyph: DrawScope.(Color) -> Unit) {
    val back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
    var f by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (f) 1.12f else 1f, androidx.compose.animation.core.spring(0.7f, 700f), label = "mb")
    val (bg, fg) = when (look) {
        "white" -> if (f) Color.Black to Color.White else Color.White.copy(alpha = 0.92f) to Color.Black
        "black" -> if (f) Color.White to Color.Black else Color.Black.copy(alpha = 0.7f) to Color.White
        else -> if (f) (if (light) Color(0xFF111114) else Color.White.copy(alpha = 0.95f)) to (if (light) Color.White else Color.Black)
                else (if (light) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.14f)) to (if (light) Color(0xFF111114) else Color.White)
    }
    Box(
        modifier.graphicsLayer { scaleX = sc; scaleY = sc }.size(size).clip(CircleShape).background(bg)
            .onFocusChanged { f = it.isFocused }
            // Back: always to the home screen's own Back (unhandled here, the first press only moved the selection
            // off the button and nothing happened).
            .tvPress(onKey = { ev -> if (ev.key == Key.Back) { if (ev.type == KeyEventType.KeyUp) back?.onBackPressedDispatcher?.onBackPressed(); true } else false }, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.42f)) { glyph(if (active || !onOff) fg else fg.copy(alpha = 0.4f)) }
        // On (shuffle): a dot under the mark, so it shows clearly in every button look.
        if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = size * 0.1f).size(size * 0.09f).clip(CircleShape).background(fg))
    }
}

private fun DrawScope.playGlyph(c: Color, playing: Boolean) {
    val w = size.width
    if (playing) { drawRoundRect(c, Offset(w * 0.18f, 0f), Size(w * 0.22f, w), CornerRadius(w * 0.06f)); drawRoundRect(c, Offset(w * 0.60f, 0f), Size(w * 0.22f, w), CornerRadius(w * 0.06f)) }
    else drawPath(Path().apply { moveTo(w * 0.2f, 0f); lineTo(w, w / 2f); lineTo(w * 0.2f, w); close() }, c)
}
private fun DrawScope.skipGlyph(c: Color, forward: Boolean) {
    val w = size.width
    val p = Path().apply {
        if (forward) { moveTo(0f, w * 0.1f); lineTo(w * 0.5f, w * 0.5f); lineTo(0f, w * 0.9f); close(); moveTo(w * 0.42f, w * 0.1f); lineTo(w * 0.92f, w * 0.5f); lineTo(w * 0.42f, w * 0.9f); close() }
        else { moveTo(w, w * 0.1f); lineTo(w * 0.5f, w * 0.5f); lineTo(w, w * 0.9f); close(); moveTo(w * 0.58f, w * 0.1f); lineTo(w * 0.08f, w * 0.5f); lineTo(w * 0.58f, w * 0.9f); close() }
    }
    drawPath(p, c)
}
private fun DrawScope.stopGlyph(c: Color) { val w = size.width; drawRoundRect(c, Offset(w * 0.1f, w * 0.1f), Size(w * 0.8f, w * 0.8f), CornerRadius(w * 0.12f)) }
private fun DrawScope.shuffleGlyph(c: Color) {
    val w = size.width
    val st = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.11f, cap = StrokeCap.Round)
    drawPath(Path().apply { moveTo(0f, w * 0.25f); cubicTo(w * 0.45f, w * 0.25f, w * 0.45f, w * 0.75f, w * 0.85f, w * 0.75f) }, c, style = st)
    drawPath(Path().apply { moveTo(0f, w * 0.75f); cubicTo(w * 0.45f, w * 0.75f, w * 0.45f, w * 0.25f, w * 0.85f, w * 0.25f) }, c, style = st)
    drawPath(Path().apply { moveTo(w * 0.72f, w * 0.12f); lineTo(w * 0.95f, w * 0.25f); lineTo(w * 0.72f, w * 0.38f) }, c, style = st)
    drawPath(Path().apply { moveTo(w * 0.72f, w * 0.62f); lineTo(w * 0.95f, w * 0.75f); lineTo(w * 0.72f, w * 0.88f) }, c, style = st)
}
private fun DrawScope.listGlyph(c: Color) {
    val w = size.width
    for (i in 0..2) drawLine(c, Offset(w * 0.08f, w * (0.2f + i * 0.3f)), Offset(w * 0.92f, w * (0.2f + i * 0.3f)), w * 0.11f, StrokeCap.Round)
}

/** The music apps on the TV (the ones Glassio knows), as package → name. */
fun installedMusicApps(ctx: android.content.Context): List<Pair<String, String>> =
    (NowPlaying.MUSIC_APPS.entries.map { it.key to it.value } + listOf("com.google.android.youtube.tv" to "YouTube", "com.google.android.youtube.googletv" to "YouTube"))
        .filter { (pkg, _) -> runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess }
        .distinctBy { it.second }

/** Opens a music app (the chosen platform), to pick something to play. */
fun openMusicApp(ctx: android.content.Context, pkg: String) {
    val pm = ctx.packageManager
    (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg))?.let { runCatching { ctx.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/**
 * Music as the background (like YouTube Music on TV): the artwork large on its own blurred colours, the song,
 * its progress and the buttons under it (◀◀  ▶ / ❚❚  ▶▶  ■, shuffle and the music apps). Stop ends the music and
 * your own background comes back.
 */
@Composable
fun MusicStage(app: GlassApp, s: Float, heroFocus: FocusRequester, firstTile: FocusRequester, onApps: () -> Unit) {
    val st = app.settings
    val tr = MusicUi.heldTrack() ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val k = s * st.musicStageScale
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // A new song fades in over the last one (its background, artwork and names), like Apple Music on TV. The
    // background is the one the glass shows (MusicUi.stageTo): the new picture fades in over the old one, still
    // fully drawn, so nothing dips to black in between.
    val cur = MusicUi.stageCur.value
    val prev = MusicUi.stagePrev.value
    // The artwork by its look, not by the picture object (the app sends a new one with every update).
    val artKey = remember(tr.art) { MusicUi.artKey(tr.art) }
    val artImg = remember(artKey) { tr.art?.asImageBitmap() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (prev != null) Image(prev.back, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (cur != null) Image(cur.back, null, Modifier.fillMaxSize().graphicsLayer { alpha = if (prev != null) MusicUi.stageMix.value else 1f },
            contentScale = ContentScale.Crop)
        // The page darkened as before (the blurred artwork at 85 % on black, then 35 % black over it), and more while
        // paused (the glass over it dims the same way: its veil).
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = MusicUi.pauseDim.value * VEIL_DIM }.background(Color.Black))
        Column(Modifier.align(Alignment.Center).offset(y = (-34 * s).dp).onFocusChanged { MusicUi.stageFocused = it.hasFocus },
            horizontalAlignment = Alignment.CenterHorizontally) {
            // A soft shadow under the artwork, as if it floats over the page.
            Box(Modifier.size((190 * k).dp).shadow((22 * k).dp, RoundedCornerShape((14 * k).dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape((14 * k).dp)).background(Color.White.copy(alpha = 0.08f))) {
                androidx.compose.animation.Crossfade(artImg, animationSpec = tween(700), label = "art") { img ->
                    if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
          androidx.compose.animation.Crossfade(tr.title to tr.artist, animationSpec = tween(600), label = "song") { (title, artist) ->
           // One fixed width for both names while they cross-fade (each was laid out from the left: the new name
           // jumped to the left of the old one, then back to the middle).
           Column(Modifier.width((560 * k).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height((16 * k).dp))
            Text(title, color = Color.White, fontSize = (19 * k).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = (520 * k).dp))
            if (artist.isNotBlank()) Text(artist, color = Color.White.copy(alpha = 0.7f), fontSize = (13 * k).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
           }
          }
            Spacer(Modifier.height((12 * k).dp))
            val p = progressOf(tr)
            Box(Modifier.width((300 * k).dp).height((3 * k).dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(p).height((3 * k).dp).background(Color.White))
            }
            Spacer(Modifier.height((16 * k).dp))
            val look = st.musicButtons
            val light = st.dockStyle == "bow" && look == "theme"
            val big = (40 * k).dp; val small = (32 * k).dp
            val shuffled = NowPlaying.shuffled.value
            Row(horizontalArrangement = Arrangement.spacedBy((14 * k).dp), verticalAlignment = Alignment.CenterVertically) {
                MusicButton(small, look, light, Modifier.focusProperties { down = firstTile }, active = shuffled, onOff = true, onClick = { NowPlaying.shuffle(ctx, !shuffled) }) { shuffleGlyph(it) }
                MusicButton(small, look, light, Modifier.focusProperties { down = firstTile }, onClick = { NowPlaying.previous() }) { skipGlyph(it, false) }
                MusicButton(big, look, light, Modifier.focusRequester(heroFocus).focusProperties { down = firstTile }, onClick = { NowPlaying.playPause() }) { playGlyph(it, tr.playing) }
                MusicButton(small, look, light, Modifier.focusProperties { down = firstTile }, onClick = { NowPlaying.next() }) { skipGlyph(it, true) }
                // Stop: the player goes away, so the selection moves to the dock (it was left nowhere).
                MusicButton(small, look, light, Modifier.focusProperties { down = firstTile }, onClick = {
                    runCatching { firstTile.requestFocus() }
                    NowPlaying.stop()
                    scope.launch { delay(120); runCatching { firstTile.requestFocus() } }
                }) { stopGlyph(it) }
                MusicButton(small, look, light, Modifier.focusProperties { down = firstTile }, onClick = onApps) { listGlyph(it) }
            }
            Spacer(Modifier.height((8 * k).dp))
            Text(NowPlaying.appLabel(tr.pkg), color = Color.White.copy(alpha = 0.45f), fontSize = (9 * k).sp)
        }
    }
}

/**
 * Control Center's music page: the song with its artwork large, how far it is, the buttons, then Now Playing over the
 * whole screen and the music apps. With nothing on, or asked for ([pick]): the music apps on this TV as cards.
 */
@Composable
internal fun MusicPage(s: Float, pick: Boolean, req: (String) -> Modifier, back: () -> Unit, onApps: () -> Unit, onClose: () -> Unit) {
    val t by NowPlaying.track.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val th = LocalTheme.current
    val tr = t
    val firstOne = if (pick) "first:apps" else "first:music"
    if (tr == null || pick) {
        val apps = remember { installedMusicApps(ctx) }
        if (tr == null) Text(Lang.tr(if (apps.isEmpty()) "No music app on this TV (Spotify, YouTube Music, Apple Music…)" else "Nothing is playing. Pick a music app to start something."),
            color = th.text2, fontSize = (12 * s).sp, modifier = Modifier.padding(horizontal = (4 * s).dp).then(if (apps.isEmpty()) req(firstOne).leftIs(back).focusable() else Modifier))
        Column(verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
            apps.take(10).chunked(2).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
                    row.forEachIndexed { c, (pkg, name) ->
                        CcPlate(Modifier.weight(1f).height((64 * s).dp).then(if (c == 0) Modifier.leftIs(back) else Modifier)
                            .then(if (r == 0 && c == 0) req(firstOne) else Modifier), (20 * s).dp, onClick = { onClose(); openMusicApp(ctx, pkg) }) { ink, _, _ ->
                            Row(Modifier.padding(horizontal = (12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                                ServiceIcon(pkg, 2.6f * s)
                                Spacer(Modifier.width((10 * s).dp))
                                Text(name, color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val img = remember(tr.art) { tr.art?.asImageBitmap() }
        Box(Modifier.size((112 * s).dp).clip(RoundedCornerShape((20 * s).dp)).background(ccRest()), contentAlignment = Alignment.Center) {
            if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text("♪", color = th.text2, fontSize = (34 * s).sp)
        }
        Spacer(Modifier.width((14 * s).dp))
        Column(Modifier.weight(1f)) {
            Text(tr.title, color = th.ink, fontSize = (16 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr.artist, color = th.text2, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(NowPlaying.appLabel(tr.pkg), color = th.text2, fontSize = (11 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (tr.duration > 0) {
        val p = progressOf(tr)
        Box(Modifier.fillMaxWidth().height((4 * s).dp).clip(CircleShape).background(th.ink.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxWidth(p).height((4 * s).dp).background(LocalAccent.current))
        }
    }
    val shuffled = NowPlaying.shuffled.value
    @Composable fun Key(name: String, big: Boolean, modifier: Modifier, dim: Boolean = false, onClick: () -> Unit, glyph: DrawScope.(Color) -> Unit) {
        val d = (if (big) 50 else 38) * s
        CcPlate(modifier.size(d.dp), (d / 2).dp, rest = ccRaised(), grow = 1.1f, name = name, onClick = onClick) { ink, _, _ ->
            Canvas(Modifier.align(Alignment.Center).size((d * 0.42f).dp)) { glyph(if (dim) ink.copy(alpha = 0.45f) else ink) }
            if (name == "Shuffle" && !dim) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (4 * s).dp).size((3.5f * s).dp).clip(CircleShape).background(ink))
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = (4 * s).dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Key("Shuffle", false, Modifier.leftIs(back), dim = !shuffled, onClick = { NowPlaying.shuffle(ctx, !shuffled) }) { shuffleGlyph(it) }
        Key("Previous", false, Modifier, onClick = { NowPlaying.previous() }) { skipGlyph(it, false) }
        Key(if (tr.playing) "Pause" else "Play", true, req("first:music"), onClick = { NowPlaying.playPause() }) { playGlyph(it, tr.playing) }
        Key("Next", false, Modifier, onClick = { NowPlaying.next() }) { skipGlyph(it, true) }
        Key("Stop", false, Modifier, onClick = { NowPlaying.stop() }) { stopGlyph(it) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
        WideButton("Full screen", s, Modifier.weight(1f).leftIs(back)) { onClose(); MusicUi.fullOpen.value = true }
        WideButton("Music apps", s, Modifier.weight(1f)) { onApps() }
    }
}
