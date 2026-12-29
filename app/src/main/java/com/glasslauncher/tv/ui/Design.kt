package com.glasslauncher.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.composed
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Glassio's design: tvOS's behaviour with Netflix's hierarchy. One near-black ground, one surface, three corner sizes.
 * What's selected lifts and turns white (buttons, rows) or gets a white outline (pictures). Red (the accent) only for
 * what's live, new or in progress.
 */
object Ds {
    val Bg = Color(0xFF0B0B0D)
    val Surface = Color(0xFF1C1C1F)
    val SurfaceHi = Color(0xFF2A2A2F)
    /** A control over a picture, when it isn't selected. */
    val Glass = Color.White.copy(alpha = 0.18f)
    /** Text on a selected (white) control. */
    val Ink = Color(0xFF0B0B0D)
    val InkSoft = Color(0xFF4A4A50)
    val On = Color(0xFF34C759)
    val OffTrack = Color(0xFF4A4A50)
    val Good = Color(0xFF46D369)
    val GoodOnWhite = Color(0xFF1B7F3B)
    val Bad = Color(0xFFFF6961)
    val BadOnWhite = Color(0xFFC62828)

    /**
     * The design language (the phone remote's too): buttons, chips and fields are pills ([Pill]), buttons with only an
     * icon round; a row of a list (Settings, a menu, an episode) and a key [R_ROW]; a sheet or a floating panel
     * [R_SHEET]; pictures [R_CARD]. In the screen's scale units.
     */
    const val R_CARD = 11f
    const val R_ROW = 13f
    const val R_PANEL = 14f
    const val R_SHEET = 14f
    val Pill = RoundedCornerShape(50)
}

/** Settings › Look & motion: no lift, slide or zoom; a stronger selection and solid backing behind text. */
val LocalReduceMotion = compositionLocalOf { false }
val LocalHighContrast = compositionLocalOf { false }

/** Secondary text: soft grey, nearly white with High contrast. */
val Text2: Color @Composable @ReadOnlyComposable get() = LocalTheme.current.text2

/**
 * A title's logo that is nearly all black on its see-through ground (some studios' are), which can't be read on a dark
 * page: it's drawn white instead. A solid rectangle isn't one: its black is its background. Pure. [pixels]: ARGB.
 */
/** Logos found to be empty pictures (see [logoIsEmpty]): shown as the name from then on. */
internal val emptyLogos: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

/** A logo with next to nothing in it (under 1% of it not see-through): there is no logo to show. Pure. [pixels]: ARGB. */
internal fun logoIsEmpty(pixels: IntArray): Boolean = pixels.count { (it ushr 24) >= 64 } < pixels.size / 100 + 1

internal fun logoIsDark(pixels: IntArray): Boolean {
    var seen = 0
    var bright = 0.0
    for (p in pixels) {
        if ((p ushr 24) < 128) continue
        seen++
        // Its strongest colour, not how light it looks: a deep red logo is a colour, and reads.
        bright += maxOf((p shr 16) and 255, (p shr 8) and 255, p and 255) / 255.0
    }
    if (seen == 0 || seen > pixels.size * 0.9) return false
    return bright / seen < 0.35
}

/** A logo in a middling grey or a faded colour, which is lost over a dark shade (a strong colour, however deep, isn't). Pure. [pixels]: ARGB. */
internal fun logoIsDim(pixels: IntArray): Boolean {
    var seen = 0; var bright = 0.0; var colour = 0.0
    for (p in pixels) {
        if ((p ushr 24) < 64) continue
        val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
        val top = maxOf(r, g, b)
        seen++; bright += top / 255.0; if (top > 0) colour += (top - minOf(r, g, b)) / top.toDouble()
    }
    if (seen == 0 || seen > pixels.size * 0.9) return false
    return bright / seen < 0.55 && colour / seen < 0.45
}

/**
 * The way into a LazyRow from outside it. Found by the arrows on their own, a LazyRow takes the focus as a whole, with
 * nothing showing it and the arrows then doing nothing. So whatever leads to a row says so ([nav], up = entry.req), as
 * Home's rows do: the first card on show takes it. [of] goes on each card by its index, [state] on the row.
 */
@Stable
class RowEntry {
    val state = LazyListState()
    val req = FocusRequester()
    fun of(i: Int): Modifier = if (i == state.firstVisibleItemIndex) Modifier.focusRequester(req) else Modifier
}

/**
 * Around everything in a window: Back goes to the BackHandlers from whatever has the focus. Left unanswered, Compose
 * takes Back for "leave this control": the focus is lost, nothing shows it and the press does nothing else.
 */
@Composable
fun Modifier.backGoesBack(): Modifier {
    val owner = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
    var down by remember { mutableStateOf(false) }
    return onKeyEvent { ev ->
        if (ev.key != Key.Back) return@onKeyEvent false
        if (ev.type == KeyEventType.KeyDown) down = true
        else if (ev.type == KeyEventType.KeyUp && down) { down = false; owner?.onBackPressedDispatcher?.onBackPressed() }
        true
    }
}

/** The end of a row: the arrow stays there, or it would jump to whatever it finds that way. */
fun edge(end: Boolean): FocusRequester? = if (end) FocusRequester.Cancel else null

/** Where Up, Down, Left and Right go from here; null: wherever the arrows find. */
fun Modifier.nav(up: FocusRequester? = null, down: FocusRequester? = null, left: FocusRequester? = null, right: FocusRequester? = null): Modifier =
    focusProperties {
        if (up != null) this.up = up
        if (down != null) this.down = down
        if (left != null) this.left = left
        if (right != null) this.right = right
    }.then(if (left == FocusRequester.Cancel || right == FocusRequester.Cancel) endBounce(left == FocusRequester.Cancel, right == FocusRequester.Cancel) else Modifier)

/**
 * At a row's end (Left on its first, Right on its last): the card gives a small nudge that way and springs back, as
 * tvOS does, so you know the row ends. Not with Reduce motion; Settings › Look & motion › Bounce at a row's end.
 */
private fun endBounce(atStart: Boolean, atEnd: Boolean): Modifier = Modifier.composed {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.glasslauncher.tv.GlassApp
    if (app?.settings?.rowBounce == false || LocalReduceMotion.current) return@composed Modifier
    val off = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { 7.dp.toPx() }
    Modifier.onPreviewKeyEvent { ev ->
        if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
            val dir = when {
                atEnd && ev.key == androidx.compose.ui.input.key.Key.DirectionRight -> 1f
                atStart && ev.key == androidx.compose.ui.input.key.Key.DirectionLeft -> -1f
                else -> 0f
            }
            if (dir != 0f && !off.isRunning) scope.launch {
                off.animateTo(dir * px, androidx.compose.animation.core.tween(90, easing = Motion.EaseOut))
                off.animateTo(0f, androidx.compose.animation.core.spring(0.45f, 700f))
            }
        }
        false
    }.graphicsLayer { translationX = off.value }
}

/** Night mode: everything dimmed from its hour until the morning. */
@Composable
fun NightDim() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var on by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            on = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.glasslauncher.tv.live.NightMode.now(ctx) }
            kotlinx.coroutines.delay(15_000)
        }
    }
    if (on) androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = com.glasslauncher.tv.live.NightMode.DIM_PERCENT / 100f)),
    )
}

/** A streaming app's own icon, as the TV has it installed (nothing when it isn't): beside its name on an "open in" button. */
@Composable
fun ServiceIcon(pkg: String, s: Float) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val icon = remember(pkg) { appIcon(ctx, pkg)?.asImageBitmap() } ?: return
    androidx.compose.foundation.Image(icon, null, Modifier.height((11 * s).dp).width((11 * s).dp).clip(RoundedCornerShape((2.5f * s).dp)))
}

/** The selected control's lift (nothing with Reduce motion). */
@Composable
fun liftOf(focused: Boolean, grow: Float = 1.06f): Float {
    val reduce = LocalReduceMotion.current
    val k by animateFloatAsState(if (focused && !reduce) grow else 1f, if (reduce) tween(0) else spring(0.8f, 700f), label = "lift")
    return k
}

/**
 * A button: white with dark text when selected, glass otherwise ([primary]: nearly white, like Play). [leading]: its
 * glyph, told the colour to draw in. OK and hold OK through [tvPress].
 */
@Composable
fun DsButton(
    label: String, s: Float, modifier: Modifier = Modifier, primary: Boolean = false, onKey: ((KeyEvent) -> Boolean)? = null,
    onLong: (() -> Unit)? = null, leading: (@Composable (Color) -> Unit)? = null,
    /** Selected or not as told, never taking the page's selection (the kick-off alert, which gets the buttons itself). */
    lit: Boolean? = null, onClick: () -> Unit,
) {
    var has by remember { mutableStateOf(false) }
    val focused = lit ?: has
    val k = liftOf(focused)
    val t = LocalTheme.current
    val fg = if (focused || primary) t.selInk else t.ink
    Row(
        modifier.graphicsLayer { scaleX = k; scaleY = k }
            .onFocusChanged { has = it.isFocused }
            .then(if (lit != null) Modifier.focusProperties { canFocus = false } else Modifier)
            .tvPress(onLong = onLong, onKey = onKey, onClick = onClick)
            .clip(Ds.Pill)
            .background(if (focused) t.sel else if (primary) t.sel.copy(alpha = 0.88f) else if (t.light) t.surfaceHi else Ds.Glass)
            .padding(horizontal = (16 * s).dp, vertical = (7.5f * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(fg); Spacer(Modifier.width((6 * s).dp)) }
        Text(label, color = fg, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The switch of a setting, like tvOS's: green when on; off, a grey that shows on the theme's plate. */
@Composable
fun DsSwitch(on: Boolean, s: Float, onPlate: Boolean = false) {
    val t = LocalTheme.current
    // [onPlate]: on the selected row's plate, the track in the selection's own ink: the glass themes' see-through white
    // track and white knob were all but invisible on the white plate, so an Off switch vanished when you selected it.
    val off = if (onPlate) t.selInk.copy(alpha = 0.3f) else if (t.light) Color(0xFFC7C7CC) else if (t.glass) Color.White.copy(alpha = 0.26f) else Ds.OffTrack
    Box(Modifier.width((34 * s).dp).height((20 * s).dp).clip(RoundedCornerShape(50)).background(if (on) Ds.On else off).padding((2.5f * s).dp)) {
        Box(Modifier.width((15 * s).dp).height((15 * s).dp).clip(RoundedCornerShape(50)).background(Color.White).align(if (on) Alignment.CenterEnd else Alignment.CenterStart))
    }
}

/** A row's title above a page's content, the same on every page. */
@Composable
fun DsHeading(text: String, s: Float, modifier: Modifier = Modifier) {
    Text(text, color = LocalTheme.current.ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.Bold, modifier = modifier.padding(bottom = (6 * s).dp))
}

/** Space between a row of controls. */
fun dsGap(s: Float) = Arrangement.spacedBy((8 * s).dp)

/**
 * Over any poster: how far you are in it (Continue watching's red bar at its foot), so every card of a title you've
 * started says so, not only the Continue watching row's. Nothing when it isn't started.
 */
@Composable
fun Modifier.watchedBar(key: String, s: Float): Modifier {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.glasslauncher.tv.GlassApp ?: return this
    val cw by app.cw.items.collectAsState()
    val p = remember(cw, key) { cw.firstOrNull { it.key == key }?.progress ?: -1f }
    if (p < 0f) return this
    val accent = LocalAccent.current
    return this.drawWithContent {
        drawContent()
        val h = 2.5f * s * density
        drawRect(Color.White.copy(alpha = 0.25f), topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h))
        drawRect(accent, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width * p.coerceIn(0.03f, 1f), h))
    }
}

/** The line under a card, the same everywhere (Search, More like this, My List): rating · year · its first genre. Pure. */
fun cardDetail(item: com.glasslauncher.tv.data.HeroItem): String = listOfNotNull(
    item.rating.takeIf { it.isNotBlank() && it != "0" && it != "0.0" },
    item.year.takeIf { it.isNotBlank() }?.take(4),
    item.genres.firstOrNull()?.substringBefore(" & ")?.trim()?.takeIf { it.isNotBlank() },
).joinToString(" · ")

/** Whether a new episode of [item] is out (Airing this week's, as My List's NEW badge has it). */
@Composable
fun isNewOut(item: com.glasslauncher.tv.data.HeroItem): Boolean {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.glasslauncher.tv.GlassApp ?: return false
    val airing by app.shelf.airing.collectAsState()
    return remember(airing, item.id) { airing.any { it.out && it.item.id == item.id } }
}

/**
 * "Because you watched …": the title last watched (Continue watching's first with an IMDb id, not [except]) and
 * titles like it (TMDB's recommendations), as Home's row has it; null while there's none.
 */
@Composable
fun becauseYouWatched(except: String = ""): Pair<com.glasslauncher.tv.data.HeroItem, List<com.glasslauncher.tv.data.HeroItem>>? {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.glasslauncher.tv.GlassApp ?: return null
    val cw by app.cw.items.collectAsState()
    val seen = cw.firstOrNull { it.id.startsWith("tt") && it.key != except }
    val list by androidx.compose.runtime.produceState(emptyList<com.glasslauncher.tv.data.HeroItem>(), seen?.key, except) {
        value = if (seen == null) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            app.recs.similar(seen).filter { it.key != except && it.key != seen.key }.let { l ->
                if (app.settings.kidsMode) l.filter { com.glasslauncher.tv.data.HeroPicks.isKids(it) } else l
            }.take(12)
        }
    }
    return if (seen == null || list.isEmpty()) null else seen to list
}

/** Which way the selection last moved (for Poster tilt): -1 left, 1 right, 0 up or down. */
object Tilt {
    @Volatile var dx = 0
    @Volatile var dy = 0
    /** Bumped on each arrow pressed (the big picture's parallax follows). */
    val moves = androidx.compose.runtime.mutableIntStateOf(0)
    fun cameFrom(code: Int) {
        if (code in android.view.KeyEvent.KEYCODE_DPAD_UP..android.view.KeyEvent.KEYCODE_DPAD_RIGHT) moves.intValue++
        when (code) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { dx = -1; dy = 0 }
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { dx = 1; dy = 0 }
            android.view.KeyEvent.KEYCODE_DPAD_UP -> { dx = 0; dy = -1 }
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { dx = 0; dy = 1 }
        }
    }
}

/**
 * Poster tilt (Settings › Look & motion): the poster selected leans a few degrees toward where you came from, as if
 * the move nudged it, and springs flat, as tvOS's posters do. Nothing with it off or with Reduce motion.
 */
@Composable
fun Modifier.posterTilt(focused: Boolean): Modifier {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as? com.glasslauncher.tv.GlassApp ?: return this
    // (Prime Video's motion: no tilt, as in Prime Video.)
    if (!app.settings.posterTilt || LocalReduceMotion.current || LocalPrimeMotion.current) return this
    val rx = remember { androidx.compose.animation.core.Animatable(0f) }
    val ry = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(focused) {
        if (!focused) { launch { rx.animateTo(0f, tween(160)) }; ry.animateTo(0f, tween(160)); return@LaunchedEffect }
        // Lean back toward where it came from (Right: its left edge nearer), then settle with a little give.
        rx.snapTo(Tilt.dy * 7f); ry.snapTo(-Tilt.dx * 9f)
        launch { rx.animateTo(0f, androidx.compose.animation.core.spring(0.42f, 260f)) }
        ry.animateTo(0f, androidx.compose.animation.core.spring(0.42f, 260f))
    }
    return this.graphicsLayer { rotationX = rx.value; rotationY = ry.value; cameraDistance = 14f * density }
}

/**
 * A card waiting for its picture: a soft light sweeping across it (as the streaming apps' loading cards), in place of
 * a flat grey box; nothing once it's [loading] no more, nor with Reduce motion.
 */
fun Modifier.loadingSweep(loading: Boolean): Modifier = if (!loading) this else composed {
    if (LocalReduceMotion.current) return@composed Modifier
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "sweep")
    val x by t.animateFloat(-1f, 2f, androidx.compose.animation.core.infiniteRepeatable(tween(1_400, easing = androidx.compose.animation.core.LinearEasing)), label = "sweepX")
    Modifier.drawWithContent {
        drawContent()
        val w = size.width
        drawRect(androidx.compose.ui.graphics.Brush.linearGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = 0.07f), Color.Transparent),
            start = androidx.compose.ui.geometry.Offset(w * (x - 0.5f), 0f), end = androidx.compose.ui.geometry.Offset(w * x, size.height)))
    }
}

/** Small top-to-bottom gradient pictures, by their stops: made once each. */
private val gradientPictures = java.util.concurrent.ConcurrentHashMap<List<Pair<Float, Color>>, androidx.compose.ui.graphics.ImageBitmap>()

/**
 * A top-to-bottom gradient behind the content, painted once into a 4 × 256 picture (dithered) and stretched over the
 * area: a TV's graphics chip pays a picture copy instead of the gradient over every pixel (a whole screen of it cost
 * one 14 ms a frame).
 */
internal fun Modifier.stretchedGradient(stops: List<Pair<Float, Color>>): Modifier {
    val pic = gradientPictures.getOrPut(stops) {
        val h = 256
        val b = android.graphics.Bitmap.createBitmap(4, h, android.graphics.Bitmap.Config.ARGB_8888)
        val p = android.graphics.Paint(android.graphics.Paint.DITHER_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), stops.map { it.second.toArgb() }.toIntArray(),
            stops.map { it.first }.toFloatArray(), android.graphics.Shader.TileMode.CLAMP)
        android.graphics.Canvas(b).drawRect(0f, 0f, 4f, h.toFloat(), p)
        b.prepareToDraw()
        b.asImageBitmap()
    }
    return this.drawBehind {
        drawImage(pic, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(pic.width, pic.height),
            dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
    }
}

/** Small gradient masks (white, the stops' opacity), by direction and stops: made once each. */
private val gradientMasks = java.util.concurrent.ConcurrentHashMap<Pair<Boolean, List<Pair<Float, Float>>>, androidx.compose.ui.graphics.ImageBitmap>()

/**
 * A shade over the whole area in [color] (read while drawing: it can change every frame at no cost), its opacity
 * going by [stops] (position 0..1, opacity) left to right ([horizontal]) or top to bottom: a 256-step mask picture
 * stretched and tinted, not a live gradient (two full-screen ones cost a TV's graphics chip 30 ms a frame).
 */
internal fun Modifier.stretchedShade(horizontal: Boolean, stops: List<Pair<Float, Float>>, color: () -> Color, alpha: () -> Float = { 1f }): Modifier {
    val mask = gradientMasks.getOrPut(horizontal to stops) {
        val n = 256
        val w = if (horizontal) n else 4; val h = if (horizontal) 4 else n
        val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val p = android.graphics.Paint(android.graphics.Paint.DITHER_FLAG)
        val colors = stops.map { android.graphics.Color.argb((it.second.coerceIn(0f, 1f) * 255).toInt(), 255, 255, 255) }.toIntArray()
        p.shader = android.graphics.LinearGradient(0f, 0f, if (horizontal) w.toFloat() else 0f, if (horizontal) 0f else h.toFloat(),
            colors, stops.map { it.first }.toFloatArray(), android.graphics.Shader.TileMode.CLAMP)
        android.graphics.Canvas(b).drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        b.prepareToDraw()
        b.asImageBitmap()
    }
    return this.drawBehind {
        val a = alpha()
        if (a <= 0.003f) return@drawBehind
        drawImage(mask, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(mask.width, mask.height),
            dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), alpha = a,
            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color(), androidx.compose.ui.graphics.BlendMode.Modulate),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
    }
}

/** An app's icon, small; null when it isn't on this TV. */
internal fun appIcon(ctx: android.content.Context, pkg: String): android.graphics.Bitmap? = runCatching {
    val d = ctx.packageManager.getApplicationIcon(pkg)
    val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
    d.setBounds(0, 0, 96, 96)
    d.draw(android.graphics.Canvas(b))
    b
}.getOrNull()
