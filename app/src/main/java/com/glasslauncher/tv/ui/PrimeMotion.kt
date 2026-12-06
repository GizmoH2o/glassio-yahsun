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
    radius: Float = 6f,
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
                    // What slid out to the left of the place is dimmed (only the cards: drawn through a dimmed layer
                    // the size of that strip, the page behind them untouched).
                    .drawWithContent {
                        if (cut <= 0f) { drawContent(); return@drawWithContent }
                        drawIntoCanvas { c ->
                            c.saveLayer(Rect(0f, 0f, cut, size.height), Paint().apply { alpha = PRIME_PEEK })
                            clipRect(right = cut) { this@drawWithContent.drawContent() }
                            c.restore()
                        }
                        clipRect(left = cut) { this@drawWithContent.drawContent() }
                    },
                state, padding, horizontalArrangement = horizontalArrangement, verticalAlignment = verticalAlignment, content = content,
            )
        }
        // The outline, at the place (it never moves: the cards slide under it).
        val f = focused?.takeIf { inside && it.isAttached }
        if (f != null) {
            val w = with(density) { f.size.width.toDp() }
            val h = with(density) { f.size.height.toDp() }
            val top = runCatching { row?.localPositionOf(f, Offset.Zero)?.y ?: 0f }.getOrDefault(0f)
            Box(Modifier.offset(x = start - (gap + stroke).dp, y = with(density) { top.toDp() } - (gap + stroke).dp)
                .size(w + ((gap + stroke) * 2).dp, h + ((gap + stroke) * 2).dp).zIndex(2f)
                .border(stroke.dp, Color.White, RoundedCornerShape((radius * s + gap + stroke).dp)))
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

