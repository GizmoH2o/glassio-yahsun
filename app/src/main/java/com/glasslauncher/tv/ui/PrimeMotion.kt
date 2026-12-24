package com.glasslauncher.tv.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.foundation.layout.fillMaxSize

/*
 * Prime Video's motion, everywhere in Glassio (Settings › Home › Motion › Prime Video). Measured from screen recordings
 * of Prime Video on a TV, frame by frame (HomePage.kt has the numbers): in a row the selected card stays at the row's
 * start with a white outline drawn there, and the row slides under it; the card doesn't grow; the one that slid out to
 * the left is dimmed. Outside a row (a grid), the selected card gets the outline itself, still without growing.
 */

/** Prime Video's motion is on (provided at the top of the screen, from Settings). */
internal val LocalPrimeMotion = staticCompositionLocalOf { false }

/** Inside a Prime Video row: the row draws the selected card's outline at its place, so the card draws none. */
internal val LocalInPrimeRow = staticCompositionLocalOf { false }

/** Prime Video's outline: white, 1.5 (×scale) thick, 1 (×scale) outside the card. */
internal const val PRIME_OUTLINE = 1.5f
internal const val PRIME_GAP = 1f

/** Nothing in the row scrolls to the focus by itself: [PrimeRow] slides it on Prime Video's curve. */
@OptIn(ExperimentalFoundationApi::class)
private object NoRowScroll : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * A row of cards that moves as Prime Video's do, in place of a LazyRow (the same parameters). With Prime Video's
 * motion off it is a plain LazyRow. The selected card is found by itself (whatever the cards are), slid to the row's
 * start padding on Prime Video's curve, outlined there; what's left of it is dimmed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PrimeRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    /** The cards' corner radius, ×scale: the outline goes round it. */
    radius: Float = Ds.R_CARD,
    /** Cards that are a round picture with words under it (a cast member): the outline goes round the picture, this
     * wide (×scale), at the top of the card in its middle. 0: round the whole card. */
    round: Float = 0f,
    content: LazyListScope.() -> Unit,
) {
    if (!LocalPrimeMotion.current) {
        LazyRow(modifier, state, contentPadding, horizontalArrangement = horizontalArrangement, verticalAlignment = verticalAlignment, content = content)
        return
    }
    val s = LocalScale.current
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val start = contentPadding.calculateStartPadding(dir)
    val startPx = with(density) { start.toPx() }
    var row by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var focused by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var inside by remember { mutableStateOf(false) }
    val moved = remember { mutableIntStateOf(0) }
    // Room after the last card, so it too can come to the place at the start.
    val end = maxOf(contentPadding.calculateEndPadding(dir), ((960 - 110) * s).dp - start)
    val padding = PaddingValues(start = start, end = end, top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
    fun x(): Float? {
        val r = row ?: return null
        val f = focused?.takeIf { it.isAttached } ?: return null
        return runCatching { r.localPositionOf(f, Offset.Zero).x }.getOrNull()
    }
    // The slide: each frame what's left of the way is cut down along Prime Video's curve, read from where the card is
    // now (a card opening wide changes the way as it goes); then held there while it settles. Timed by the frame
    // clock: its own duration whatever the TV's animation speed.
    LaunchedEffect(moved.intValue) {
        if (!inside || x() == null) return@LaunchedEffect
        state.scroll {
            val t0 = withFrameNanos { it }
            var prev = 0f
            while (prev < 1f) {
                val now = withFrameNanos { it }
                val p = PrimeRowEasing.transform(((now - t0) / 1_000_000f / PRIME_ROW_MS).coerceIn(0f, 1f))
                val rem = (x() ?: break) - startPx
                scrollBy(rem * (1f - (1f - p) / (1f - prev)))
                prev = p
            }
            var still = 0
            repeat(40) {
                withFrameNanos { }
                val rem = (x() ?: return@scroll) - startPx
                if (kotlin.math.abs(rem) < 0.5f) { if (++still >= 4) return@scroll } else { still = 0; scrollBy(rem) }
            }
        }
    }
    val gap = PRIME_GAP * s
    val stroke = PRIME_OUTLINE * s
    val cut = startPx - with(density) { gap.dp.toPx() }
    Box(modifier) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoRowScroll, LocalInPrimeRow provides true) {
            LazyRow(
                Modifier.fillMaxWidth()
                    .onGloballyPositioned { row = it }
                    .onFocusChanged { inside = it.hasFocus; if (it.hasFocus) moved.intValue++ }
                    .onFocusedBoundsChanged { c -> if (c != null && c !== focused) { focused = c; moved.intValue++ } }
                    ,
                state, padding, horizontalArrangement = horizontalArrangement, verticalAlignment = verticalAlignment,
                // What slid out to the left of the place is dimmed: each card by how much of it is past the place, its
                // opacity going straight into its drawing (dimmed through one layer the size of that strip, an offscreen
                // pass each frame, it cost this TV's graphics chip 2.5 to 4.5 ms a frame moving down Home).
                content = { DimmedScope(this, { row }, cut).content() },
            )
        }
        // The outline, at the place (it never moves: the cards slide under it).
        val f = focused?.takeIf { inside && it.isAttached }
        if (f != null) {
            val cardW = with(density) { f.size.width.toDp() }
            val w = if (round > 0f) (round * s).dp else cardW
            val h = if (round > 0f) w else with(density) { f.size.height.toDp() }
            val inset = (cardW - w) / 2
            val top = runCatching { row?.localPositionOf(f, Offset.Zero)?.y ?: 0f }.getOrDefault(0f)
            Box(Modifier.offset(x = start + inset - (gap + stroke).dp, y = with(density) { top.toDp() } - (gap + stroke).dp)
                .size(w + ((gap + stroke) * 2).dp, h + ((gap + stroke) * 2).dp).zIndex(2f)
                .border(stroke.dp, Color.White, if (round > 0f) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape((radius * s + gap + stroke).dp)))
        }
    }
}

/** Prime Video's dimmed card, the one that slid out to the left of the selected card. */
internal const val PRIME_PEEK = 0.4f

/** Prime Video's selected-card look for a card outside a row (a grid): the outline on the card, no grow. */
internal fun Modifier.primeOutline(focused: Boolean, s: Float, radius: Float): Modifier =
    if (!focused) this else this.drawWithContent {
        drawContent()
        val g = (PRIME_GAP + PRIME_OUTLINE / 2) * s * density
        drawRoundRect(Color.White, topLeft = Offset(-g, -g), size = androidx.compose.ui.geometry.Size(size.width + 2 * g, size.height + 2 * g),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius((radius * s) * density + g),
            style = androidx.compose.ui.graphics.drawscope.Stroke(PRIME_OUTLINE * s * density))
    }


/*
 * Prime Video's page changes, measured from screen recordings of it on the TV (60 fps, frame by frame):
 * - Opening a title: everything fades out in 200 ms but the title's name, which glides to its place on the title's page
 *   (212 ms); then the page comes in: shown in 160 ms, rising from 48 below, 10 past its place at 167 ms, settled at 350.
 * - Back: the page fades out in 200 ms, the title staying; then it glides back (330 ms) as Home fades in (400 ms).
 * - A tab, or a page that isn't a title's: out in 200 ms, then in, a plain fade (350 ms). The tabs stay.
 * (Prime Video's own wait between the two, while it loads, isn't copied: Glassio's page is there.)
 */
internal object PrimePage {
    const val OUT_MS = 200
    const val IN_MS = 350
    const val HOME_IN_MS = 400
    const val FADE_IN_MS = 160
    const val RISE_MS = 167
    const val SETTLE_MS = 183
    const val TITLE_MS = 212
    const val BACK_TITLE_MS = 330
    /** How far below its place a title's page starts, and how far past it it goes (×scale). */
    const val RISE = 48f
    const val OVERSHOOT = 10f
    val OutEasing = androidx.compose.animation.core.CubicBezierEasing(0.15f, 0f, 0.25f, 0.9f)
    val BackOutEasing = androidx.compose.animation.core.CubicBezierEasing(0.1f, 0f, 0.1f, 0f)
    private val RiseEasing = androidx.compose.animation.core.CubicBezierEasing(0.45f, 0.3f, 0.25f, 0.5f)
    private val SettleEasing = androidx.compose.animation.core.CubicBezierEasing(0.45f, 0.8f, 0.9f, 0.9f)
    private val TitleEasing = androidx.compose.animation.core.CubicBezierEasing(0.05f, 0f, 0.65f, 0.8f)
    private val BackTitleEasing = androidx.compose.animation.core.CubicBezierEasing(0f, 0.2f, 0.75f, 1.2f)

    /** How far below its place (×scale; under 0: above) a title's page is [ms] into its way in. Pure. */
    fun riseAt(ms: Float): Float = when {
        ms <= 0f -> RISE
        ms < RISE_MS -> RISE - (RISE + OVERSHOOT) * RiseEasing.transform(ms / RISE_MS)
        ms < RISE_MS + SETTLE_MS -> -OVERSHOOT * (1f - SettleEasing.transform((ms - RISE_MS) / SETTLE_MS))
        else -> 0f
    }

    /** How shown a title's page is [ms] into its way in. Pure. */
    fun riseAlpha(ms: Float): Float = (ms / FADE_IN_MS).coerceIn(0f, 1f)

    /** Where the moving title is, [ms] into its glide: 0 at Home's place, 1 at the title page's. Pure. */
    fun glide(back: Boolean, ms: Float): Float =
        if (!back) TitleEasing.transform((ms / TITLE_MS).coerceIn(0f, 1f))
        else 1f - BackTitleEasing.transform(((ms - OUT_MS) / BACK_TITLE_MS).coerceIn(0f, 1f))
}

/** How far the page this is in is moved down just now (px): what stays put on it (its title) moves back up by that. */
internal val LocalPageRise = androidx.compose.runtime.staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * A page that comes and goes as Prime Video's do ([PrimePage]): a new [target] comes in after the page before has gone
 * out (200 ms); a [title]'s page rises into place, anything else fades in. Going (null), or another [target] coming,
 * it fades out as a still picture of its last frame, as [Presence] does.
 *
 * As Prime Video's: the page is only made once the one before has gone, and comes in once it draws smoothly. Made at
 * once, a title's page held this TV up for most of a second, and the fade-out under it ran with no frames shown.
 */
@Composable
internal fun <T : Any> PrimePresence(target: T?, title: Boolean, modifier: Modifier = Modifier,
    /** The first one is there at once (a page inside one that is coming in itself: the tabs' page under its bar). */
    firstAtOnce: Boolean = false, content: @Composable (T) -> Unit) {
    var shown by remember { mutableStateOf<T?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf(false) }
    val inMs = remember { androidx.compose.animation.core.Animatable(0f) }
    val out = remember { androidx.compose.animation.core.Animatable(1f) }
    val follow = LocalFollowTvSpeed.current
    val total = if (title) PrimePage.RISE_MS + PrimePage.SETTLE_MS else PrimePage.IN_MS
    LaunchedEffect(target) {
        val was = shown
        if (was != null && was != target) {
            // The page there goes first (its last frame, fading).
            leaving = true
            atOwnSpeed(follow) { out.animateTo(0f, androidx.compose.animation.core.tween(PrimePage.OUT_MS, easing = if (title) PrimePage.BackOutEasing else PrimePage.OutEasing)) }
            if (target == null) { shown = null; leaving = false; made = false; return@LaunchedEffect }
        } else if (was == null && target != null) {
            if (firstAtOnce) { inMs.snapTo(total.toFloat()); out.snapTo(1f); shown = target; made = true; leaving = false; return@LaunchedEffect }
            // Nothing of its own there: the page under it (Home) goes out first.
            inMs.snapTo(0f); out.snapTo(1f); made = false
            kotlinx.coroutines.delay(PrimePage.OUT_MS.toLong())
        }
        if (target == null) return@LaunchedEffect
        if (title) TitleFlight.pageShown.value = false
        inMs.snapTo(0f); out.snapTo(1f)
        shown = target; leaving = false; made = true
        awaitSmoothFrames()
        atOwnSpeed(follow) { inMs.animateTo(PrimePage.FADE_IN_MS.toFloat(), androidx.compose.animation.core.tween(PrimePage.FADE_IN_MS, easing = androidx.compose.animation.core.LinearEasing)) }
        if (title) TitleFlight.pageShown.value = true
        atOwnSpeed(follow) { inMs.animateTo(total.toFloat(), androidx.compose.animation.core.tween(total - PrimePage.FADE_IN_MS, easing = androidx.compose.animation.core.LinearEasing)) }
    }
    val v = shown ?: return
    val s = LocalScale.current
    val d = LocalDensity.current
    val unit = with(d) { (1f * s).dp.toPx() }
    val rise = { if (title && !leaving) PrimePage.riseAt(inMs.value) * unit else 0f }
    val picture = androidx.compose.ui.graphics.rememberGraphicsLayer()
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    Box(modifier.fillMaxSize().graphicsLayer {
        val ms = inMs.value
        alpha = out.value * (if (title) PrimePage.riseAlpha(ms) else (ms / PrimePage.IN_MS).coerceIn(0f, 1f))
        translationY = rise()
    }) {
        if (leaving) Box(with(d) { Modifier.size(size.width.toDp(), size.height.toDp()) }.drawBehind { drawLayer(picture) })
        else if (made) Box(Modifier.fillMaxSize().onSizeChanged { size = it }
            .drawWithContent { picture.record { this@drawWithContent.drawContent() }; drawLayer(picture) }) {
            CompositionLocalProvider(LocalPageRise provides rise) { content(v) }
        }
    }
}

/**
 * Until two frames in a row come within 50 ms of each other (a page just made: its first, heavy frames drawn); 0.9 s at
 * most (a title's page fills in its rows for about a second on this TV: about Prime Video's own wait, it comes anyway).
 */
internal suspend fun awaitSmoothFrames() {
    var last = withFrameNanos { it }
    val first = last
    var good = 0
    while (good < 2 && last - first < 900_000_000L) {
        val now = withFrameNanos { it }
        if (now - last < 50_000_000L) good++ else good = 0
        last = now
    }
}

/**
 * The title's name going from Home's big picture to its page and back, as Prime Video's does: one name, gliding, while
 * the rest fades. Each end marks its name ([flightEnd]); [TitleFlightHost] draws the one that moves.
 */
internal object TitleFlight {
    class End(val coords: LayoutCoordinates, val key: String, val scale: Float)
    class Look(val mode: String, val scale: Float, val onLight: Boolean)
    class Flight(val item: com.glasslauncher.tv.data.HeroItem, val back: Boolean, val from: Offset, val homeScale: Float) {
        /** The moving one is drawn: the names at its ends hide from now (before, a frame showed neither). */
        val drawn = mutableStateOf(false)
    }
    var home: End? = null
    var page: End? = null
    /** How the title's page draws its name (the one that moves is drawn so). */
    val look = mutableStateOf<Look?>(null)
    /** Where the page's name was last (its left, its bottom): the glide heads there before the page is made. */
    var lastPage: Offset? = null
    /** The names' drawings, kept by each end (made by [TitleFlightHost], which outlives the pages), and whose. */
    var homeLayer: androidx.compose.ui.graphics.layer.GraphicsLayer? = null
    var pageLayer: androidx.compose.ui.graphics.layer.GraphicsLayer? = null
    var homeKey = ""
    var pageKey = ""
    /** The title's page has come in (shown fully): the name that glided there can go. */
    val pageShown = mutableStateOf(false)
    val now = mutableStateOf<Flight?>(null)

    private fun place(e: End?, key: String): Rect? {
        val c = e?.takeIf { it.key == key && it.coords.isAttached }?.coords ?: return null
        val b = c.boundsInRoot()
        val root = c.findRootCoordinates().size
        return b.takeIf { it.width > 1f && it.bottom > 0f && it.top < root.height }
    }

    /** Opening [item]'s page from Home, its name on the big picture: it glides. False when it isn't there. */
    /** The screen's height (px), for where a page's name goes the first time. */
    var rootHeight = 1080f

    fun open(item: com.glasslauncher.tv.data.HeroItem): Boolean {
        val h = home ?: return false
        if (h.coords.isAttached) rootHeight = h.coords.findRootCoordinates().size.height.toFloat()
        val r = place(h, item.key) ?: run { now.value = null; return false }
        now.value = Flight(item, false, r.topLeft, h.scale)
        return true
    }

    /** Back from [item]'s page to Home: its name glides back (if Home's big picture shows it). */
    fun back(item: com.glasslauncher.tv.data.HeroItem) {
        val h = home?.takeIf { it.key == item.key } ?: run { now.value = null; return }
        val r = place(page, item.key) ?: run { now.value = null; return }
        now.value = Flight(item, true, r.topLeft, h.scale)
    }

    fun target(f: Flight): Offset? = (if (f.back) place(home, f.item.key) else place(page, f.item.key))?.topLeft
}

/**
 * Marks a title's name as one end of [TitleFlight] (Home's big picture, or the title's page): its drawing is kept (the
 * one that moves is that very drawing), and it isn't drawn while it flies.
 */
@Composable
internal fun Modifier.flightEnd(home: Boolean, key: String, scale: Float): Modifier {
    if (!LocalPrimeMotion.current) return this
    val rise = LocalPageRise.current
    // (On its page, its place is read after it moves back up by the page's rise: where it shows.)
    return then(if (home) Modifier else Modifier.graphicsLayer { translationY = -rise() }).onGloballyPositioned { c ->
        if (home) TitleFlight.home = TitleFlight.End(c, key, scale)
        else {
            TitleFlight.page = TitleFlight.End(c, key, scale)
            val b = c.boundsInRoot()
            if (b.width > 1f) TitleFlight.lastPage = Offset(b.left, b.bottom)
        }
    }
        .drawWithContent {
            val layer = if (home) TitleFlight.homeLayer else TitleFlight.pageLayer
            val f = TitleFlight.now.value
            val flying = f != null && f.item.key == key
            // Kept while it isn't flying (the one that sets off is the last kept); the flying one draws it.
            if (layer != null && !flying) {
                if (home) TitleFlight.homeKey = key else TitleFlight.pageKey = key
                layer.record { this@drawWithContent.drawContent() }
            }
            if (!(flying && f!!.drawn.value)) drawContent()
        }
}

/** The title's name on its way ([TitleFlight]), over everything: the very drawing of the name where it set off. */
@Composable
internal fun TitleFlightHost(s: Float, firstLook: TitleFlight.Look) {
    val homeLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val pageLayer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    androidx.compose.runtime.SideEffect { TitleFlight.homeLayer = homeLayer; TitleFlight.pageLayer = pageLayer }
    val f = TitleFlight.now.value ?: return
    val layer = if (f.back) pageLayer else homeLayer
    if ((if (f.back) TitleFlight.pageKey else TitleFlight.homeKey) != f.item.key) {
        // Nothing kept of that name: no flight (its ends draw it as ever).
        androidx.compose.runtime.SideEffect { if (TitleFlight.now.value === f) TitleFlight.now.value = null }
        return
    }
    val follow = LocalFollowTvSpeed.current
    val t = remember(f) { androidx.compose.animation.core.Animatable(0f) }
    val edge = with(LocalDensity.current) { (EDGE * s).dp.toPx() }
    val unit = with(LocalDensity.current) { (1f * s).dp.toPx() }
    // Each frame while it waits for the page: the page moves as its details come in, and the name follows it.
    val tick = remember(f) { androidx.compose.runtime.mutableLongStateOf(0L) }
    // The names at its ends stop drawing a frame on, once this one shows.
    LaunchedEffect(f) { withFrameNanos { }; f.drawn.value = true }
    LaunchedEffect(f) {
        if (f.back) {
            // Held while the page fades, the glide, and held until Home shows fully.
            val total = PrimePage.OUT_MS + PrimePage.HOME_IN_MS
            atOwnSpeed(follow) { t.animateTo(total.toFloat(), androidx.compose.animation.core.tween(total, easing = androidx.compose.animation.core.LinearEasing)) }
        } else {
            // The glide, then held there until the page, made under it, has come in.
            atOwnSpeed(follow) { t.animateTo(PrimePage.TITLE_MS.toFloat(), androidx.compose.animation.core.tween(PrimePage.TITLE_MS, easing = androidx.compose.animation.core.LinearEasing)) }
            kotlinx.coroutines.withTimeoutOrNull(3_000) { while (!TitleFlight.pageShown.value) withFrameNanos { tick.longValue = it } }
        }
        if (TitleFlight.now.value === f) TitleFlight.now.value = null
    }
    val pageScale = TitleFlight.page?.takeIf { it.key == f.item.key }?.scale ?: firstLook.scale
    // Home's name is smaller than the page's by r.
    val r = f.homeScale / pageScale
    Box(Modifier.fillMaxSize().drawWithContent {
        tick.longValue
        val e = PrimePage.glide(f.back, t.value)
        val h = layer.size.height.toFloat()
        val live = TitleFlight.target(f)
        // Not made yet (opening): where the page's name was last, by its bottom (the page's words sit on a band at the
        // bottom); the name there is 1/r of Home's. The first time: about where it goes.
        val to = live ?: if (f.back) null else {
            val last = TitleFlight.lastPage
            // (The page's words sit on a band 29% of the screen high, and under the name: its facts' line, 24.5 with the gaps.)
            Offset(last?.x ?: edge, (last?.y ?: (0.71f * TitleFlight.rootHeight - 24.5f * unit)) - h / r)
        } ?: return@drawWithContent
        val homeAt = if (f.back) to else f.from
        val pageAt = if (f.back) f.from else to
        // The drawing is of Home's name (open) or the page's (back): its size there is 1.
        val sc = if (f.back) 1f + (r - 1f) * (1f - e) else 1f + (1f / r - 1f) * e
        withTransform({
            translate(homeAt.x + (pageAt.x - homeAt.x) * e, homeAt.y + (pageAt.y - homeAt.y) * e)
            scale(sc, sc, Offset.Zero)
        }) { drawLayer(layer) }
    })
}

/**
 * A Prime Video row's items, each in a Box that dims it ([PRIME_PEEK]) by how much of it has slid past the place where
 * the selected card sits ([cut], px in the row): the strip the old offscreen layer dimmed, without the layer.
 */
private class DimmedScope(private val inner: LazyListScope, private val row: () -> LayoutCoordinates?, private val cut: Float) : LazyListScope {
    override fun item(key: Any?, contentType: Any?, content: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit) {
        val r = row; val c = cut
        inner.item(key, contentType) { Box(Modifier.peekDim(r, c)) { content() } }
    }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?,
        itemContent: @Composable androidx.compose.foundation.lazy.LazyItemScope.(index: Int) -> Unit) {
        val r = row; val c = cut
        inner.items(count, key, contentType) { i -> Box(Modifier.peekDim(r, c)) { itemContent(i) } }
    }
}

/** How opaque a card is with [past] (0..1) of its width past the place. Pure. */
internal fun peekAlpha(past: Float): Float = 1f - (1f - PRIME_PEEK) * past.coerceIn(0f, 1f)

@Composable
private fun Modifier.peekDim(row: () -> LayoutCoordinates?, cut: Float): Modifier {
    // Where it is in the row (left edge, width), as it's placed (each frame of a slide).
    val at = remember { androidx.compose.runtime.mutableFloatStateOf(Float.MAX_VALUE) }
    val w = remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    return onPlaced { c ->
        val r = row() ?: return@onPlaced
        runCatching { at.floatValue = r.localPositionOf(c, Offset.Zero).x; w.floatValue = c.size.width.toFloat().coerceAtLeast(1f) }
    }.graphicsLayer {
        val a = if (DebugHide.intValue and 8388608 != 0 || cut <= 0f) 1f else peekAlpha((cut - at.floatValue) / w.floatValue)
        alpha = a
        // Its opacity into each of its draws, not an offscreen pass (what overlaps in it shows through a little: dimmed, unseen).
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
    }
}
