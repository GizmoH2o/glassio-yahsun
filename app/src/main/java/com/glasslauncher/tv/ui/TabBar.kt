package com.glasslauncher.tv.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the tabs end on screen (px; 0: none shown): the home screen's weather stops short of them. */
val tabsRight = mutableFloatStateOf(0f)

/** The bar's numbers (×scale, dp) and its motion. */
internal object TabLook {
    const val PAD = 4f
    /** From the top of the screen. */
    const val TOP = 10f
    const val HIGH = 30f
    const val BAR = HIGH + 2 * PAD
    /** Folded: only the page's own name, a little lower. */
    const val FOLDED = 32f
    /** With what a tab shows under it. */
    const val REST = 72f
    const val OPEN = BAR + REST + PAD
    /** The selection's front edge gets there first; the back edge catches up. */
    const val LEAD_MS = 170
    const val TRAIL_MS = 340
    const val FOLD_MS = 380
    /** Resting on a tab this long shows what's there; with one shown already, the next tab's comes at once. */
    const val REST_MS = 550L

    fun between(from: Float, to: Float, k: Float): Float = from + (to - from) * k

    /** How long the selection's left and right edge take to go from one tab to the other. Pure. */
    fun edges(from: Float, to: Float): Pair<Int, Int> = if (to >= from) TRAIL_MS to LEAD_MS else LEAD_MS to TRAIL_MS
}

/**
 * The tabs: Home, Live TV, My List, Sport and Search (its magnifier), one capsule in the middle of the top. White where the
 * selection is, stretching from tab to tab; OK goes there. Resting on another page's tab opens the capsule on one thing from it
 * ([TabRest]): Down then OK plays that. [folded]: closed to the page's own name, while the selection is down in the page.
 * A red dot on Sport while a team you follow plays. None in Kids mode, whose only page is Home. [current]'s tab holds [entry],
 * so Up from a page lands on the tab of that page. [onFocus]: whether the selection is in here;
 * [held]: come from another page by this tab, so it still looks selected.
 */
@Composable
fun TabBar(app: GlassApp, current: Screen, s: Float, entry: FocusRequester, modifier: Modifier = Modifier, folded: Boolean = false, held: Boolean = false,
           onFocus: (Boolean) -> Unit = {}, onDown: (() -> Unit)? = null, onTab: (Screen) -> Unit) {
    val st = app.settings
    val ctx = LocalContext.current
    if (st.kidsMode) { tabsRight.floatValue = 0f; return }
    // Sport (Settings): its own tab while you follow a team or a show; Following, only while you're on its page.
    val follows by produceState(TabFollows.last, current) {
        value = withContext(Dispatchers.IO) { runCatching { LiveHome.followed(app).isNotEmpty() }.getOrDefault(false) }
        TabFollows.last = value
    }
    val tabs = buildList {
        add("Home" to Screen.Home)
        if (st.menuLive) add("Live TV" to Screen.LiveTv)
        // My List (Netflix's): the saved titles, their lists, and what you follow, one page with filters.
        if (st.menuLibrary) add("My List" to Screen.Library)
        if (st.menuLive && st.sportPage && st.sportTab && follows) add("Sport" to Screen.Following)
        else if (st.menuLive && st.menuFollowing && current == Screen.Following) add((if (st.sportPage) "Sport" else "Following") to Screen.Following)
        add("Search" to Screen.Search)
    }
    val live by matchOn(app, st.homeTicker && st.menuLive)
    val dotOn = if (tabs.any { it.second == Screen.Following }) Screen.Following else Screen.LiveTv

    // (Where the last bar had them, so a new one, of the page just come to, has its highlight from the first frame.)
    val spots = remember { mutableStateMapOf<Screen, Pair<Float, Float>>().also { it.putAll(TabHandoff.spots) } }
    /** Come here from the tabs: the highlight is on this page's, as it was, until the focus is. */
    var arriving by remember { mutableStateOf(TabHandoff.pending == current) }
    val reqs = remember { HashMap<Screen, FocusRequester>() }
    var focusedTab by remember { mutableStateOf<Screen?>(null) }
    // What a tab shows as the selection rests on it: whose it is, the thing itself, whether it's up, and selected.
    // (Come here by the tab whose thing was up: this bar takes it over, and puts it away.)
    val handed = remember { TabHandoff.rest.also { TabHandoff.rest = null } }
    var restTab by remember { mutableStateOf<Screen?>(null) }
    var rest by remember { mutableStateOf(handed) }
    var restUp by remember { mutableStateOf(false) }
    var restFocused by remember { mutableStateOf(false) }
    val restReq = remember { FocusRequester() }

    // Arriving by a tab (OK on it): the bar you pressed goes with its page, so this one, the new page's own, takes the
    // focus on its tab at once; else it falls on the first thing there (Home) and the pill shows Home for a moment.
    val mine = remember { FocusRequester() }
    fun tell() { val here = focusedTab != null || restFocused; TabHandoff.barFocused = here; onFocus(here) }
    // Gone while it had the focus (its page closed): the tabs no longer do.
    DisposableEffect(Unit) { onDispose { if (focusedTab != null || restFocused) TabHandoff.barFocused = false } }
    // Any other way in (the menu, Live TV's own button), or a page whose selection wasn't there yet: the system drops
    // the focus on the first thing it finds, the Home tab. Moved on to the page's own tab when no key took it there.
    val barScope = rememberCoroutineScope()
    LaunchedEffect(current) {
        if (TabHandoff.pending != current) { arriving = false; return@LaunchedEffect }
        repeat(20) {
            if (runCatching { mine.requestFocus() }.isSuccess && focusedTab == current) { TabHandoff.pending = null; arriving = false; return@LaunchedEffect }
            delay(25)
        }
        TabHandoff.pending = null
        arriving = false
    }
    LaunchedEffect(focusedTab, restFocused, current) {
        if (restFocused) return@LaunchedEffect
        val tab = focusedTab
        if (tab == null || tab == current || tab == Screen.Search || !st.tabRest) { restUp = false; return@LaunchedEffect }
        if (restUp && restTab == tab) return@LaunchedEffect
        if (!restUp) delay(TabLook.REST_MS)
        val r = withContext(Dispatchers.IO) { runCatching { TabRest.read(app, ctx, tab) }.onFailure { com.glasslauncher.tv.data.Glog.w("Tabs", it) }.getOrNull() }
        if (r == null) { restUp = false; return@LaunchedEffect }
        restTab = tab; rest = r; restUp = true
    }

    val reduce = LocalReduceMotion.current
    val target = focusedTab ?: restTab.takeIf { restFocused } ?: current
    val spot = spots[target]
    val pillL = remember { Animatable(spot?.first ?: 0f) }
    val pillR = remember { Animatable(spot?.let { it.first + it.second } ?: 0f) }
    var placed by remember { mutableStateOf(spot != null) }
    LaunchedEffect(spot) {
        val (x, w) = spot ?: return@LaunchedEffect
        if (!placed || reduce) { pillL.snapTo(x); pillR.snapTo(x + w); placed = true; return@LaunchedEffect }
        val (l, r) = TabLook.edges(pillL.value, x)
        atOwnSpeed(false) {
            coroutineScope {
                launch { pillL.animateTo(x, tween(l, easing = Motion.EaseOut)) }
                launch { pillR.animateTo(x + w, tween(r, easing = Motion.EaseOut)) }
            }
        }
    }
    val th = LocalTheme.current
    val fold = animateAtOwnSpeed(if (folded) 1f else 0f, tween(if (reduce) 0 else TabLook.FOLD_MS, easing = Motion.EaseOut), false)
    val open = remember { Animatable(if (handed != null) 1f else 0f) }
    LaunchedEffect(restUp && !folded) { atOwnSpeed(false) { open.animateTo(if (restUp && !folded) 1f else 0f, tween(if (reduce) 0 else 340, easing = Motion.EaseOut)) } }
    fun go(to: Screen) {
        if (restUp && to != current) TabHandoff.rest = rest
        restUp = false
        if (to != Screen.Home && to != current) TabHandoff.pending = to
        onTab(to)
    }
    val pillColor by animateColorAsState(
        if (focusedTab != null || arriving || held) th.sel else th.sel.copy(alpha = if (th.light) 0.12f else 0.2f), tween(180), label = "pill")
    val pad = with(androidx.compose.ui.platform.LocalDensity.current) { (TabLook.PAD * s).dp.toPx() }
    val unit = with(androidx.compose.ui.platform.LocalDensity.current) { s.dp.toPx() }
    val shape = RoundedCornerShape((TabLook.BAR / 2 * s).dp)
    val plate = when {
        st.highContrast -> if (th.light) Color.White else Color.Black
        th.light -> Color.White.copy(alpha = 0.94f)
        th.look == ThemeLook.BLACK -> Color(0xFF1C1C1F).copy(alpha = 0.92f)
        else -> Color.Transparent
    }
    BackHandler(enabled = restFocused) { runCatching { reqs[restTab ?: current]?.requestFocus() } }
    Box(modifier) {
    // The glass looks: glass, the page's picture through it. (Behind the tabs, never around them: a new look would take the focus.)
    if (th.glass && !st.highContrast) GlassPanel(Modifier.matchParentSize(), (TabLook.BAR / 2 * s).dp, style = th.style,
        darken = if (th.style.startsWith("water")) 0.44f else 0.24f, refract = false) {}
    Layout(
        modifier = Modifier.clip(shape).background(plate).then(if (st.highContrast) Modifier.border((1.5f * s).dp, th.ink, shape) else Modifier),
        content = {
            Row(
                Modifier.onGloballyPositioned { if (!folded) tabsRight.floatValue = it.boundsInWindow().right }
                    .padding((TabLook.PAD * s).dp)
                    .drawBehind {
                        if (placed && spots[target] != null) drawRoundRect(pillColor.copy(alpha = pillColor.alpha * (1f - fold.value)), topLeft = Offset(pillL.value, 0f),
                            size = Size((pillR.value - pillL.value).coerceAtLeast(0f), size.height), cornerRadius = CornerRadius(size.height / 2f))
                    },
                horizontalArrangement = Arrangement.spacedBy((2 * s).dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { (label, to) ->
                    var focused by remember { mutableStateOf(false) }
                    val on = to == current
                    val ink by animateColorAsState(if (focused || (arriving || held && focusedTab == null) && on) th.selInk else th.ink, tween(160), label = "tabInk")
                    // Folded, only the page's own name is left.
                    val shown by animateFloatAsState(if (folded && !on) 0f else 1f, tween(if (reduce) 0 else 160), label = "tabShown")
                    val said = Lang.tr(label)
                    Row(
                        (if (on) Modifier.focusRequester(entry).focusRequester(mine) else Modifier)
                            .focusRequester(reqs.getOrPut(to) { FocusRequester() })
                            // Its ends hold: past them the arrow went to whatever the page has that way. (On Home, the bell and the profile are to the right.)
                            .focusProperties {
                                if (to == tabs.first().second) left = FocusRequester.Cancel
                                if (to == tabs.last().second && current != Screen.Home) right = FocusRequester.Cancel
                            }
                            .onPlaced { val p = it.positionInParent().x to it.size.width.toFloat(); spots[to] = p; TabHandoff.spots[to] = p }
                            .onGloballyPositioned { if (!folded) TabHandoff.places[to] = it.boundsInWindow() }
                            .onFocusChanged {
                                focused = it.isFocused
                                if (it.isFocused) focusedTab = to else if (focusedTab == to) focusedTab = null
                                if (it.isFocused && to == Screen.Home && current != Screen.Home && !restUp && SystemClock.uptimeMillis() - app.lastKeyAt > 350)
                                    barScope.launch { runCatching { mine.requestFocus() } }
                                tell()
                            }
                            // Down: into what the tab shows, else to the page: asked of the page itself, as the arrow alone can land on a list
                            // as a whole, with nothing selected. Up: nothing, as on Apple TV (the tabs are the top row). Left to itself, the
                            // arrow jumped to the nearest thing a little higher, the buttons at the far right; Right from the last tab still goes there.
                            .tvPress(onKey = { ev ->
                                if (ev.key == Key.DirectionDown && restUp && restTab == to) { if (ev.type == KeyEventType.KeyDown) runCatching { restReq.requestFocus() }; true }
                                else if (onDown != null && ev.key == Key.DirectionDown) { if (ev.type == KeyEventType.KeyDown) onDown(); true }
                                else ev.key == Key.DirectionUp
                            }, onClick = { go(to) })
                            .graphicsLayer { alpha = shown }
                            // The page you're on: a small dot under its name (tvOS), seen while the selection is elsewhere.
                            .drawBehind {
                                // Someone you follow plays: red, in the room after the name (the tabs keep their places).
                                if (live && to == dotOn) drawCircle(Color(0xFFFF4B55), radius = 2.5f * unit, center = Offset(size.width - 7f * unit, 9.5f * unit))
                                if (on && target != to) drawCircle(th.ink, radius = 1.5f * unit, center = Offset(size.width / 2f, size.height - 3f * unit))
                            }
                            .semantics { contentDescription = said }
                            .height((TabLook.HIGH * s).dp).padding(horizontal = (12.5f * s).dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (to == Screen.Search) Glyph(SearchIcon.FIND, ink, 16f, s)
                        else RawText(said, color = ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            Box(Modifier.graphicsLayer { alpha = open.value }) {
                val r = rest
                if (r != null && (restUp || open.value > 0.01f)) Box(
                    Modifier.fillMaxSize().focusRequester(restReq).onFocusChanged { restFocused = it.isFocused; tell() }
                        .tvPress(onKey = { ev ->
                            when (ev.key) {
                                Key.DirectionUp -> { if (ev.type == KeyEventType.KeyDown) runCatching { reqs[restTab ?: current]?.requestFocus() }; true }
                                Key.DirectionDown -> { if (ev.type == KeyEventType.KeyDown) onDown?.invoke(); true }
                                Key.DirectionLeft, Key.DirectionRight -> true
                                else -> false
                            }
                        }, onClick = {
                            val to = restTab
                            if (r.play != null) r.play.invoke()
                            else if (to != null) go(to)
                        }),
                ) { Crossfade(r, animationSpec = tween(if (reduce) 0 else 200), label = "tabRest") { TabRestCard(it, restFocused, s, Modifier.fillMaxSize()) } }
            }
        },
    ) { m, _ ->
        val row = m[0].measure(Constraints())
        val card = m[1].measure(Constraints.fixed((row.width - 2 * pad).toInt().coerceAtLeast(0), (TabLook.REST * unit).toInt()))
        val f = fold.value
        val own = spots[current]
        val w = if (own == null) row.width.toFloat() else TabLook.between(row.width.toFloat(), own.second + 2 * pad, f)
        val h = TabLook.between(TabLook.between(TabLook.BAR, TabLook.OPEN, open.value), TabLook.FOLDED, f) * unit
        layout(w.toInt(), h.toInt()) {
            row.place(-((own?.first ?: 0f) * f).toInt(), -((TabLook.BAR - TabLook.FOLDED) / 2 * unit * f).toInt())
            card.place(pad.toInt(), (TabLook.BAR * unit).toInt())
        }
    }
    }
}

/** The tab just chosen (OK on it), for the next page's bar to take the focus on; null once it has. */
internal object TabHandoff {
    @Volatile var pending: Screen? = null
    /** A tab has the focus (a page leaves it there as it opens). */
    @Volatile var barFocused = false
    /** What the bar pressed was showing, for the next page's bar to close ([TabRest]). */
    var rest: TabRest? = null
    /** Where each is in the bar, and how wide. */
    val spots = HashMap<Screen, Pair<Float, Float>>()
    /** Where each tab is on the screen (px), for a page that opens out of it ([TabPresence]). */
    val places = HashMap<Screen, Rect>()

    /**
     * [page] was opened from its tab, or a tab has the focus: the page leaves the selection on the tab (as on Apple
     * TV). Also while the tab is still taking it ([pending]): a page that's ready at once (Live TV's is kept) took it first.
     */
    fun holding(page: Screen): Boolean = pending == page || barFocused
}

/** Whether any team or show is followed, and whether one plays now, as last read (off the main thread): a new bar starts from them, so the Sport tab and its dot don't blink. */
internal object TabFollows { @Volatile var last = false; @Volatile var live = false }
