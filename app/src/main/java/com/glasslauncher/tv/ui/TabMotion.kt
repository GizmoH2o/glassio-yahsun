package com.glasslauncher.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch

/**
 * How one tab's page gives way to another's, Home included (Settings › Home › Tabs and Control Center › Page changes). The bar
 * stays; under it:
 * - carry: the page there slides out the way you came from, the new one in from the side you moved to, its picture a little after it.
 * - dissolve: the pictures melt into each other and the words rise into place.
 * - open: the new page grows out of its own tab.
 * With Reduce motion a short fade.
 */
internal object TabMotion {
    const val CARRY = "carry"
    const val DISSOLVE = "dissolve"
    const val OPEN = "open"
    const val STILL = "still"

    const val OUT_MS = 160
    /** Sideways and up, ×scale (dp). */
    const val SLIDE = 80f
    const val PICTURE_SLIDE = 20f
    const val RISE = 14f
    private const val SLIDE_OUT_MS = 320f
    private const val SLIDE_IN_MS = 480f

    /** How long a page takes to come in. Pure. */
    fun inMs(way: String): Int = when (way) { CARRY -> 480; DISSOLVE -> 580; OPEN -> 520; else -> Motion.PLAIN_MS }

    /** The page before is only gone once the new one is there: it melts into it, or is grown over. Else it leaves first. Pure. */
    fun over(way: String): Boolean = way != CARRY

    /** How shown the page coming in is, [ms] into it. Pure. */
    fun alphaIn(way: String, ms: Float): Float = when (way) {
        CARRY -> (ms - 60f) / 220f
        DISSOLVE -> ms / 420f
        OPEN -> if (ms > 0f) 1f else 0f
        else -> ms / Motion.PLAIN_MS
    }.coerceIn(0f, 1f)

    /** How far from its place it still is, 1..0. Pure. */
    fun awayIn(way: String, ms: Float): Float = when (way) {
        CARRY -> 1f - Motion.EaseOut.transform((ms / SLIDE_IN_MS).coerceIn(0f, 1f))
        DISSOLVE -> 1f - Motion.EaseOut.transform(((ms - 120f) / 460f).coerceIn(0f, 1f))
        else -> 0f
    }

    /** What's left of a page while the next is made: gone at once, the screen was black for a third of a second. */
    const val WAIT = 0.3f
    /** Home's picture has only itself to show then. */
    const val WAIT_PICTURE = 0.45f

    /** How shown the page going out is: down to [WAIT] by [OUT_MS], and no more by twice that. Pure. */
    fun alphaOut(ms: Float): Float = if (ms <= OUT_MS) 1f - (1f - WAIT) * (ms / OUT_MS).coerceAtLeast(0f) else (WAIT * (2f - ms / OUT_MS)).coerceAtLeast(0f)

    /** How far the page going out is, 0..1. Pure. */
    fun awayOut(ms: Float): Float = Motion.EaseOut.transform((ms / SLIDE_OUT_MS).coerceIn(0f, 1f))

    /** How open the page growing out of its tab is, 0..1. Pure. */
    fun openAt(ms: Float): Float = Motion.EaseOut.transform((ms / 520f).coerceIn(0f, 1f))

    private val ORDER = listOf(Screen.Home, Screen.LiveTv, Screen.Library, Screen.Following, Screen.Search)

    /** The side [to]'s tab is on from [from]'s: 1 right, -1 left. Pure. */
    fun side(from: Screen, to: Screen): Int = if (ORDER.indexOf(to) >= ORDER.indexOf(from)) 1 else -1

    /** The tab's page is all there, nothing of Home seen any more: until then Home stays under it ([over]). */
    val covered = mutableStateOf(false)
    /** The tab's page has been made and comes in now: what waited for it can go. */
    val ready = mutableStateOf(false)

    /** The page growing out of [from] (px; null: the middle of the top), [k] of the way to the whole screen. */
    class Grow(private val from: Rect?, private val k: Float) : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
            val f = from ?: Rect(size.width * 0.45f, 0f, size.width * 0.55f, size.height * 0.05f)
            fun mid(a: Float, b: Float) = a + (b - a) * k
            return Outline.Rounded(RoundRect(mid(f.left, 0f), mid(f.top, 0f), mid(f.right, size.width), mid(f.bottom, size.height), CornerRadius(f.height / 2f * (1f - k))))
        }
    }
}

/** How far the page this is in is from its place just now (px, across and down): the picture behind it moves less ([lagging]). */
internal val LocalTabShift = staticCompositionLocalOf<() -> Offset> { { Offset.Zero } }

/** A page's own picture: a quarter of the way its words go, and only as wide as leaves no edge showing. */
@Composable
internal fun Modifier.lagging(): Modifier {
    val shift = LocalTabShift.current
    return graphicsLayer {
        val o = shift()
        if (o != Offset.Zero) {
            translationX = -o.x * (1f - TabMotion.PICTURE_SLIDE / TabMotion.SLIDE)
            translationY = -o.y
            val k = 1f + 2f * kotlin.math.abs(o.x + translationX) / size.width.coerceAtLeast(1f)
            scaleX = k; scaleY = k
        }
    }
}

/**
 * The tabs' pages (Home's own is under them): [target] in as [way] says, after or over the page before, which is by then a still
 * picture of its last frame, as in [Presence]: nothing in it runs any more. A new page is only made once the one before has gone
 * (carry), and comes in once it draws smoothly. [under]: the screen that's on while [target] is null; [from]: the one before.
 * [ground]: what's behind a page.
 */
@Composable
internal fun TabPages(target: Screen?, under: Screen, from: Screen, way: String, ground: Modifier, content: @Composable (Screen) -> Unit) {
    var shown by remember { mutableStateOf<Screen?>(null) }
    /** The page before, still there as a picture, and which of the two pictures it is. */
    var old by remember { mutableStateOf<Screen?>(null) }
    var at by remember { mutableIntStateOf(0) }
    var side by remember { mutableIntStateOf(1) }
    var move by remember { mutableStateOf(way) }
    /** One tab's page after another: the ground stays between them. */
    var kept by remember { mutableStateOf(false) }
    /** Gone to Home: this is under it now, as Home comes in over it. */
    var below by remember { mutableStateOf(false) }
    val inMs = remember { Animatable(0f) }
    val outMs = remember { Animatable(0f) }
    val follow = LocalFollowTvSpeed.current
    LaunchedEffect(target) {
        val was = shown
        if (target == was) return@LaunchedEffect
        TabMotion.covered.value = false
        TabMotion.ready.value = false
        move = way
        val home = target == null && under == Screen.Home
        side = TabMotion.side(was ?: from, target ?: under)
        // Only between tabs; from anywhere else (Settings, a title from another app) a fade.
        if (was == null && from != Screen.Home || target == null && !home) if (move != TabMotion.STILL) move = TabMotion.DISSOLVE
        if (was != null) { old = was; at = 1 - at; shown = null }
        inMs.snapTo(0f); outMs.snapTo(0f)
        kept = was != null && target != null
        below = home
        val leaves = move == TabMotion.CARRY
        if (target == null) {
            // (Home comes in over it by itself; over another page it fades.)
            val ms = if (!home) TabMotion.OUT_MS else if (leaves) 2 * TabMotion.OUT_MS else TabMotion.inMs(move)
            atOwnSpeed(follow) { outMs.animateTo(ms.toFloat(), tween(ms, easing = LinearEasing)) }
            old = null
            below = false
            return@LaunchedEffect
        }
        if (leaves) {
            if (was != null) atOwnSpeed(follow) { outMs.animateTo(TabMotion.OUT_MS.toFloat(), tween(TabMotion.OUT_MS, easing = LinearEasing)) }
            else kotlinx.coroutines.delay(TabMotion.OUT_MS.toLong())      // (Home goes out)
        }
        shown = target
        awaitSmoothFrames()
        TabMotion.ready.value = true
        if (leaves && was != null) launch { atOwnSpeed(follow) { outMs.animateTo(2f * TabMotion.OUT_MS, tween(TabMotion.OUT_MS, easing = LinearEasing)) } }
        atOwnSpeed(follow) { inMs.animateTo(TabMotion.inMs(move).toFloat(), tween(TabMotion.inMs(move), easing = LinearEasing)) }
        old = null
        TabMotion.covered.value = true
    }
    val s = LocalScale.current
    val unit = with(LocalDensity.current) { (1f * s).dp.toPx() }
    val pictures = listOf(rememberGraphicsLayer(), rememberGraphicsLayer())
    if (shown == null && old == null) { if (kept && target != null) Box(Modifier.fillMaxSize().then(ground)); return }
    Box(Modifier.zIndex(if (below || target == null && under == Screen.Home) -1f else 0f).fillMaxSize()) {
        if (kept) Box(Modifier.fillMaxSize().then(ground))
        if (old != null) {
            val p = pictures[1 - at]
            Box(Modifier.fillMaxSize().graphicsLayer {
                val ms = outMs.value
                if (move == TabMotion.CARRY) {
                    alpha = TabMotion.alphaOut(ms)
                    compositingStrategy = CompositingStrategy.Offscreen
                    translationX = -side * TabMotion.awayOut(ms) * TabMotion.SLIDE * unit
                } else if (target == null && !below) alpha = 1f - ms / TabMotion.OUT_MS
            }.drawBehind { drawLayer(p); if (move == TabMotion.CARRY) softEdge(side < 0, TabMotion.awayOut(outMs.value), 2f * TabMotion.SLIDE * unit) })
        }
        val v = shown ?: return@Box
        val mine = pictures[at]
        val shift = {
            // (A page that's leaving stays as it is in its picture: the next one's way in isn't its own.)
            val a = if (shown == v) TabMotion.awayIn(move, inMs.value) * unit else 0f
            if (move == TabMotion.CARRY) Offset(side * a * TabMotion.SLIDE, 0f) else Offset(0f, a * TabMotion.RISE)
        }
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = TabMotion.alphaIn(move, inMs.value)
            if (move == TabMotion.OPEN) growing(TabHandoff.places[v], inMs.value)
        }.then(ground)) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val o = shift(); translationX = o.x; translationY = o.y
                if (move == TabMotion.OPEN) alpha = ((inMs.value - 100f) / 200f).coerceIn(0f, 1f)
                if (move == TabMotion.CARRY && o.x != 0f) compositingStrategy = CompositingStrategy.Offscreen
            }.drawWithContent {
                mine.record { this@drawWithContent.drawContent() }
                drawLayer(mine)
                if (move == TabMotion.CARRY) softEdge(side > 0, (4f * TabMotion.awayIn(move, inMs.value)).coerceAtMost(1f), TabMotion.SLIDE * unit)
            }) {
                CompositionLocalProvider(LocalTabShift provides shift) { key(v) { content(v) } }
            }
        }
    }
}

/** The side a page leaves uncovered as it moves fades out over [wide] (px), [k] of the way: no line there. In a layer of its own. */
private fun DrawScope.softEdge(left: Boolean, k: Float, wide: Float) {
    if (k <= 0f) return
    val a = if (left) 0f else size.width
    val b = if (left) wide else size.width - wide
    drawRect(Brush.linearGradient(listOf(Color.Black.copy(alpha = k), Color.Transparent), Offset(a, 0f), Offset(b, 0f)),
        topLeft = Offset(minOf(a, b), 0f), size = Size(wide, size.height), blendMode = BlendMode.DstOut)
}

/** Growing out of [from], [ms] into it; nothing cut any more at the end. */
internal fun GraphicsLayerScope.growing(from: Rect?, ms: Float) {
    val k = TabMotion.openAt(ms)
    if (k < 1f) { clip = true; shape = TabMotion.Grow(from, k) }
}
