package com.glasslauncher.tv.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.FollowDay
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.LiveMatchArt
import com.glasslauncher.tv.live.LiveMatchCards
import com.glasslauncher.tv.live.LiveNames
import com.glasslauncher.tv.live.LivePopular
import com.glasslauncher.tv.live.SportDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Matchday: the Sport page as the game that matters, filling the screen in its teams' colours, with the day in a row
 * under it (moving along it changes the game above), then further down the rest of the day, what you follow, tomorrow.
 * Its Schedule (SportSchedule.kt) is the day against the clock. What goes where is worked out in SportDay.
 */

/** Matchday's big picture is behind the tabs now (they get a soft shade, not the page's own colour). */
internal object MatchdayTop { val shown = mutableStateOf(false) }

/** The games as last worked out: back on the page they're there at once. */
private object MatchdayMemory { @Volatile var games: List<SportDay.Game>? = null }

private val INK = Color(0xFF0B0C0F)
internal val LIVE_ON_DARK = Color(0xFFFFA3A8)
internal val LIVE_ON_LIGHT = Color(0xFFB00717)

/** Matchday's plates in the theme on: a card, and the one that's shown or live but not selected. */
@Composable
internal fun sportCard(): Color = LocalTheme.current.let { if (it.light) Color.White else if (it.glass) Color.White.copy(alpha = 0.12f) else Color(0xFF1B1D22) }
@Composable
internal fun sportCardOn(): Color = LocalTheme.current.let { if (it.light) Color(0xFFD5D7DE) else if (it.glass) Color.White.copy(alpha = 0.28f) else Color(0xFF3A3E47) }

/** Lettering drawn to its place in the picture (a score, a kick-off time): the same size whatever the text size. */
@Composable
internal fun fixed(size: Float): TextUnit = (size * LocalScale.current / LocalDensity.current.fontScale).sp

/** A placeholder's soft pulse, 0 to 1, read as it's drawn; still with Reduce motion. */
@Composable
internal fun loadingPulse(still: Boolean): () -> Float {
    if (still) return { 0.5f }
    val p = rememberInfiniteTransition(label = "loading").animateFloat(0f, 1f, infiniteRepeatable(tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "loading")
    return { p.value }
}

/** Opens a game's replay, on the first of its channels that keeps any. */
internal fun pastGame(ctx: android.content.Context, x: SportDay.Game) {
    val go = x.channels.firstOrNull { LiveHome.keepsPast(it) }?.let { LiveHome.openPast(ctx, it) }
    if (go != null) runCatching { ctx.startActivity(go) } else toast(ctx, "This channel keeps no replays")
}

/** ▲ and ▼ from here, when the page decides where they go: true, it did. */
internal fun Modifier.onUpDown(up: () -> Boolean = { false }, down: () -> Boolean = { false }): Modifier = onPreviewKeyEvent { ev ->
    val code = ev.nativeKeyEvent.keyCode
    if (ev.type != KeyEventType.KeyDown) false
    else if (code == android.view.KeyEvent.KEYCODE_DPAD_UP) up()
    else if (code == android.view.KeyEvent.KEYCODE_DPAD_DOWN) down()
    else false
}

/** The selected one always at the same distance from the start ([at], px): the row or page slides under it. */
@OptIn(ExperimentalFoundationApi::class)
internal class HeldAt(private val at: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - at
}

/** What can be done with a game: its first and main action, by when it is. */
internal class SportActions(
    val watch: (LiveHome.Airing) -> Unit, val toggle: (LiveHome.Airing, Boolean) -> Unit,
    val past: (SportDay.Game) -> Unit, val channels: (SportDay.Game) -> Unit, val menu: (DialogState) -> Unit,
) {
    fun remind(g: SportDay.Game) = g.channels.filter { it.remind }.let { set -> if (set.isEmpty()) toggle(g.a, true) else set.forEach { toggle(it, true) } }
    fun record(g: SportDay.Game) = g.channels.filter { it.record }.let { set -> if (set.isEmpty()) toggle(g.a, false) else set.forEach { toggle(it, false) } }

    /** OK on it: watch it while its channel has it on, set or cancel its reminder before, its replay after. */
    fun ok(g: SportDay.Game) {
        val now = System.currentTimeMillis()
        if (g.onAir(now)) watch(g.a) else if (g.a.start > now) remind(g) else past(g)
    }

    /** Hold OK: everything it can do. */
    fun more(g: SportDay.Game) {
        val now = System.currentTimeMillis()
        val list = ArrayList<Pair<String, () -> Unit>>()
        if (g.a.end > now || g.live) {
            // What OK does on it comes first, as on every card.
            val go = "Watch ${g.a.channelName}${if (g.a.country.isEmpty()) "" else " · " + g.a.country}" to { watch(g.a) }
            if (g.a.start > now) list += (if (g.reminded) "Cancel the reminder" else "Remind me") to { remind(g) }
            if (g.onAir(now)) list.add(0, go) else list += go
            list += (if (g.recorded) "Cancel the recording" else "Record") to { record(g) }
        } else list += "Watch the replay" to { past(g) }
        if (g.channels.size > 1 && (g.a.end > now || g.live)) list += "Channels" to { channels(g) }
        menu(MenuDialog(g.name, list, picture = g.a.art.ifBlank { g.a.logo }, sub = channelLine(g.a), card = true, shape = if (g.a.art.isBlank()) MenuArt.LOGO else MenuArt.WIDE))
    }

    /** Hold OK on a show or a replay: the menu every channel's card has. */
    fun more(ctx: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, a: LiveHome.Airing) {
        liveMenu(ctx, scope, a, { watch(a) }, { toggle(a, it) }, show = menu)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MatchdayPage(
    app: GlassApp, board: List<LiveHome.Airing>?, rev: Int, ready: Boolean,
    first: FocusRequester, toTabs: FocusRequester?, downAsk: Int, menu: (DialogState) -> Unit,
) {
    rev.hashCode()      // a reminder or a recording set: read again from the listings
    val s = LocalScale.current
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    val g = textGrow()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }

    // The boards (crests, colours, scores), read again while the page is open.
    val boards = MatchArtRev.value.intValue
    LaunchedEffect(Unit) { while (true) { LiveMatchArt.keepFresh(ctx) { MatchArtRev.value.intValue++ }; delay(20_000) } }
    /** Games whose score was asked for (Show scores). */
    var revealed by rememberSaveable { mutableStateOf(listOf<String>()) }
    var games by remember { mutableStateOf(MatchdayMemory.games) }
    LaunchedEffect(board, boards, now, revealed) {
        if (board == null) return@LaunchedEffect
        val list = withContext(Dispatchers.Default) { SportDay.merged(board.map { a -> SportDay.game(a, LiveMatchCards.find(a.title, a.start) ?: a.match, now, a.key() in revealed) }) }
        games = list; MatchdayMemory.games = list
    }

    var filter by rememberSaveable { mutableStateOf(SportDay.ALL) }
    val day: (Long) -> String = { LiveHome.day(it, now) }
    val all = games.orEmpty()
    val filters = remember(games) { SportDay.filters(all) }
    val on = if (filter in filters) filter else SportDay.ALL
    val page = remember(games, on, LiveHome.day(now, now + 1), now / 60_000L) { SportDay.page(all, on, day) }
    /** The game shown large, once chosen (or once you're on the page): by its key. */
    var shownKey by rememberSaveable { mutableStateOf<String?>(null) }
    val hero = page.band.firstOrNull { it.key == shownKey } ?: SportDay.lead(page.band)
    var panel by remember { mutableStateOf<SportDay.Game?>(null) }
    var schedule by rememberSaveable { mutableStateOf(false) }
    /** Further down the page: the big picture gone, the filters at the top, the rows under them. */
    var down by remember { mutableStateOf(false) }

    val filterReq = remember { FocusRequester() }
    val bandReq = remember { FocusRequester() }
    val scheduleReq = remember { FocusRequester() }
    val filterState = rememberLazyListState()
    // The filter on may have slid out of its row: back in sight first.
    val toFilter: () -> Boolean = {
        scope.launch {
            val at = filters.indexOf(on)
            val info = filterState.layoutInfo
            val seen = info.visibleItemsInfo.firstOrNull { it.index == at }
            if (at >= 0 && (seen == null || seen.offset < 0 || seen.offset + seen.size > info.viewportEndOffset)) filterState.scrollToItem((at - 1).coerceAtLeast(0))
            focusFirst(filterReq)
        }
        filters.isNotEmpty()
    }
    // So may the game shown out of the day's row.
    val bandState = rememberLazyListState()
    val bandAt = page.band.indexOfFirst { it.key == hero?.key }.coerceAtLeast(0)
    val toBand: () -> Unit = { scope.launch { if (!focusFirst(bandReq, 1)) { bandState.scrollToItem(bandAt); focusFirst(bandReq) } } }
    val listReq = remember { FocusRequester() }
    val followReq = remember { FocusRequester() }
    val follow = { FollowHere.more(if (down) followReq else first) }
    val kit = FollowStore.kit.value ?: FollowKit(emptyList(), emptyMap(), emptyMap(), emptyMap())
    val ones = followed(now)
    val listState = rememberLazyListState()
    var topFocus by remember { mutableStateOf(false) }
    var listFocus by remember { mutableStateOf(false) }
    val goDown: () -> Boolean = {
        if (!down) { down = true; scope.launch { listState.scrollToItem(0); focusFirst(listReq) } }
        true
    }
    // The focus moves first: the rows can't hold it once they've gone.
    val goTop: (FocusRequester) -> Boolean = { to -> runCatching { to.requestFocus() }; down = false; true }

    // Once you're on it, it stays; but not before the scores are in (they may have another game on), or a few seconds.
    LaunchedEffect(topFocus, hero?.key, boards > 0) {
        if (!topFocus || shownKey != null) return@LaunchedEffect
        delay(if (boards > 0) 700 else 8000)
        if (shownKey == null) shownKey = hero?.key
    }
    val loaded = games != null
    var wasSchedule by remember { mutableStateOf(false) }
    val loading = !loaded && ready
    LaunchedEffect(loaded, schedule) {
        if (schedule) { wasSchedule = true; return@LaunchedEffect }
        if (wasSchedule) { wasSchedule = false; focusFirst(scheduleReq); return@LaunchedEffect }
        if (!topFocus && !listFocus && FollowHere.pages.isEmpty() && !TabHandoff.holding(Screen.Following)) focusFirst(first)
    }
    // The last game went (or the first came) while you were at the top: its buttons are others now.
    var hadHero by remember { mutableStateOf(hero != null) }
    LaunchedEffect(hero != null) {
        val changed = hadHero != (hero != null)
        hadHero = hero != null
        if (changed && !schedule && !listFocus && FollowHere.pages.isEmpty() && !TabHandoff.barFocused) focusFirst(first)
    }
    // Back from a page over this one, and what opened it is gone: the first thing there is.
    val lost = FollowHere.lost.intValue
    val lostBefore = remember { lost }
    LaunchedEffect(lost) { if (lost != lostBefore && !schedule) { if (!down || !focusFirst(listReq, 8)) { down = false; focusFirst(first) } } }
    val askedBefore = remember { downAsk }
    LaunchedEffect(downAsk) { if (downAsk > askedBefore && !schedule) { focusFirst(first); down = false } }
    SideEffect { MatchdayTop.shown.value = !schedule && !down && (hero != null || loading) }
    DisposableEffect(Unit) { onDispose { MatchdayTop.shown.value = false } }
    BackHandler(enabled = down && !schedule && listFocus) { goTop(if (hero != null) bandReq else first) }

    val actions = followActions(app, menu) { panel = it }

    if (schedule) {
        SportSchedule(app, all, now, rev, actions, toTabs, downAsk) {
            schedule = false
        }
        panel?.let { x -> ChannelsPanel(x, now, rev, actions) { panel = null } }
        return
    }

    val k by animateFloatAsState(if (down) 1f else 0f, tween(if (still) 0 else 340, easing = Motion.EaseOut), label = "matchday")
    val heroH = 376f - 116f * (g - 1f)
    val filterH = 28f * g
    val bandTop = heroH + 8f
    val pinned = if (app.settings.topBar == TopBarRules.HIDE) 25f else 54f
    val unit = with(LocalDensity.current) { s.dp.toPx() }

    Box(Modifier.fillMaxSize()) {
        // (Its colours are what the tabs' glass is over, till the page is moved on.)
        if (!down) hero?.let { TabGlass.Page(Screen.Following, it.homeColor, if (it.crests && it.versus) it.awayColor else it.homeColor) }
        // The game that matters.
        Box(Modifier.fillMaxWidth().height((heroH * s).dp).graphicsLayer { translationY = -heroH * unit * k }.onFocusChanged { topFocus = it.hasFocus }) {
            when {
                hero != null -> MatchdayHero(hero, now, s, heroH, first, toTabs, actions, onReveal = {
                    revealed = revealed + hero.key
                    runCatching { first.requestFocus() }
                }, onDown = toFilter)
                // The guide's still being read: MatchdaySkeleton draws the page's shapes, this holds the remote meanwhile.
                loading -> Box(Modifier.fillMaxSize().onUpDown(up = { runCatching { toTabs?.requestFocus() }; toTabs != null }, down = goDown)
                    .focusRequester(first).semantics { contentDescription = Lang.tr("Loading…") }.focusable())
                !ready -> MatchdayQuiet("Sign in to Live TV", "Live sport from your channels' guide shows here.", s, Modifier.focusRequester(first),
                    listOf("Open Live TV" to { runCatching { ctx.startActivity(LiveHome.open(ctx, -1, false)) }; Unit }), toTabs, goDown)
                else -> MatchdayQuiet("No live sport for the next two days", "Games show here as soon as they're in your channels' guide.", s, Modifier.focusRequester(first),
                    listOf("TV guide" to { runCatching { ctx.startActivity(LiveHome.open(ctx, -1, true)) }; Unit }, "Follow a team" to follow), toTabs, goDown)
            }
        }

        // The filters: under the picture, then at the top with the rows under them.
        if (filters.isNotEmpty()) Row(
            Modifier.fillMaxWidth().height((filterH * s).dp).graphicsLayer { translationY = (bandTop + (pinned - bandTop) * k) * unit }
                .onFocusChanged { if (it.hasFocus) topFocus = true }
                .onUpDown(up = { if (down) goTop(first) else runCatching { first.requestFocus() }.isSuccess },
                    down = { if (down) runCatching { listReq.requestFocus() } else toBand(); true })
                .padding(horizontal = (EDGE * s).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedVisibility(!down, enter = fadeIn(tween(if (still) 0 else 200)) + expandHorizontally(tween(if (still) 0 else 300)),
                exit = fadeOut(tween(if (still) 0 else 120)) + shrinkHorizontally(tween(if (still) 0 else 300))) {
                Text(SportDay.bandName(hero, day), color = t.ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.padding(end = (12 * s).dp))
            }
            // (Each word's own room at its left: the first one's letters stay on the page's edge further down.)
            LazyRow(Modifier.weight(1f).graphicsLayer { translationX = -9f * unit * k }, filterState, verticalAlignment = Alignment.CenterVertically) {
                items(filters, key = { "f:$it" }) { f ->
                    FilterWord(f, f == on, s, filterH, if (f == on) Modifier.focusRequester(filterReq) else Modifier, last = f == filters.last(), next = scheduleReq) {
                        filter = f; shownKey = null
                        scope.launch { if (down) listState.scrollToItem(0) }
                    }
                }
            }
            Spacer(Modifier.width((10 * s).dp))
            ScheduleButton(s, filterH, Modifier.focusRequester(scheduleReq).nav(right = FocusRequester.Cancel)) { schedule = true }
        }

        // The day, in a row: moving along it changes the game above.
        if (page.band.isNotEmpty()) Box(
            Modifier.fillMaxWidth().graphicsLayer { translationY = ((bandTop + filterH + 12f) - heroH * k) * unit; alpha = 1f - k }
                .onFocusChanged { if (it.hasFocus) topFocus = true }
                .onUpDown(up = toFilter, down = goDown),
        ) {
            var inRow by remember { mutableStateOf(false) }
            // The game shown is the one at the start of the row, also when it was chosen for you, or others came before it.
            LaunchedEffect(bandAt, hero?.key, on, inRow) { if (!inRow) bandState.scrollToItem(bandAt) }
            // A game that ended while you were on it leaves the row: on to the one in its place.
            LaunchedEffect(hero?.key) { if (inRow) { delay(80); runCatching { bandReq.requestFocus() } } }
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember(unit) { HeldAt(EDGE * unit) }) {
                LazyRow(Modifier.fillMaxWidth().stopAtRowEnd().onFocusChanged { inRow = it.hasFocus }, bandState,
                    contentPadding = PaddingValues(horizontal = (EDGE * s).dp), horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                    items(page.band, key = { it.key }) { x ->
                        MatchCard(x, rev, s, g, x.key == hero?.key, if (x.key == hero?.key) Modifier.focusRequester(bandReq) else Modifier,
                            onFocus = { shownKey = x.key }, onLong = { actions.more(x) }) { actions.ok(x) }
                    }
                }
            }
        }

        // Further down. Made a moment after the page opens (it isn't seen yet).
        var listsReady by remember { mutableStateOf(down) }
        LaunchedEffect(loaded) { if (loaded) { delay(900); listsReady = true } }
        if (listsReady || down) Box(
            Modifier.fillMaxSize().padding(top = ((if (filters.isEmpty()) pinned else pinned + filterH + 15f) * s).dp)
                .graphicsLayer { translationY = (1f - k) * 540f * unit; alpha = if (k < 0.02f) 0f else 1f }
                .onFocusChanged { listFocus = it.hasFocus }
                .focusProperties { canFocus = down || listFocus },
        ) {
            val rowScroll = LocalBringIntoViewSpec.current
            val held = remember(unit) { HeldAt(EDGE * unit) }
            val title = 32f * g
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember(unit, title) { HeldAt(title * unit) }, LocalRowScroll provides rowScroll) {
                LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, bottom = (120 * s).dp),
                    verticalArrangement = Arrangement.spacedBy((14 * s).dp)) {
                    val top = Modifier.onUpDown(up = { if (filters.isEmpty()) goTop(first) else toFilter() })
                    val rows = page.rows
                    val early = rows.takeWhile { it.first == "Later today" }
                    early.forEachIndexed { i, (name, l) -> gamesRow("$on:$name", name, l, rev, s, g, held, if (i == 0) top else Modifier, if (i == 0) listReq else null, actions) }
                    item(key = "mine") {
                        PageRow("Following", s, g, held, if (early.isEmpty()) top else Modifier, kit.terms.firstOrNull()) { firstMod ->
                            items(kit.terms, key = { "t:$it" }) { term ->
                                val i = kit.terms.indexOf(term)
                                val here = remember { FocusRequester() }
                                FollowTile(term, kit, ones?.firstOrNull { it.term == term }, now, s, g,
                                    (if (i == 0) firstMod else Modifier).focusRequester(here)
                                        .then(if (i == 0 && early.isEmpty()) Modifier.focusRequester(listReq) else Modifier),
                                    onLong = { menu(followMenu(ctx, app, term, menu, { scope.launch { delay(300); runCatching { followReq.requestFocus() } } }) { FollowHere.open(FollowAsk.Team(term), here) }) }) {
                                    if (kit.kind(term) == LivePopular.Kind.SHOW) FollowStore.show = term else { FollowStore.open.value = term; FollowStore.second.value = false }
                                    FollowStore.toShow = kit.kind(term) == LivePopular.Kind.SHOW
                                    FollowHere.open(FollowAsk.All, here)
                                }
                            }
                            item(key = "follow") {
                                val only = kit.terms.isEmpty()
                                PlainTile("Follow a team", s, g, (if (only) firstMod else Modifier).focusRequester(followReq).then(if (only && early.isEmpty()) Modifier.focusRequester(listReq) else Modifier), follow)
                            }
                        }
                    }
                    rows.drop(early.size).forEach { (name, l) -> gamesRow("$on:$name", name, l, rev, s, g, held, Modifier, null, actions) }
                    // What else is on of what you follow, and your shows, in the days this page has.
                    val shows = ones.orEmpty().flatMap { o -> o.more + if (o.kind == LivePopular.Kind.SHOW) o.games.map { it.a } else emptyList() }
                        .filter { it.end > now && it.start < now + 2 * 24 * 3600_000L }.sortedBy { it.start }.distinctBy { it.key() }.take(20)
                    if (shows.isNotEmpty() && (on == SportDay.ALL || on == SportDay.MINE)) item(key = "shows") {
                        PageRow("Replays and shows", s, g, held, Modifier, shows[0].key()) { firstMod ->
                            items(shows.size, key = { "s:" + shows[it].key() }) { i ->
                                val a = shows[i]
                                ProgramCard(a, s, rev, a.onNow(now), if (i == 0) firstMod else Modifier, onLong = { actions.more(ctx, scope, a) }) { if (a.onNow(System.currentTimeMillis())) actions.watch(a) else actions.toggle(a, true) }
                            }
                        }
                    }
                }
            }
        }

        // Fades away over the games as they come.
        AnimatedVisibility(loading, enter = EnterTransition.None, exit = fadeOut(tween(if (still) 0 else 260))) {
            MatchdaySkeleton(s, g, heroH, bandTop, filterH, still, Modifier.graphicsLayer { translationY = -heroH * unit * k; alpha = 1f - k }) { topFocus }
        }
    }
    panel?.let { x -> ChannelsPanel(x, now, rev, actions) { panel = null } }
}

/**
 * Matchday while the guide is read: the page's own shapes where they'll be (two sides and their seam, crests, scores,
 * buttons, filters, the day's cards), one light sweeping across them all. Still with Reduce motion. Only its drawing
 * runs each frame. [focused]: the remote is on it, shown on the first button's shape.
 */
@Composable
private fun MatchdaySkeleton(s: Float, g: Float, heroH: Float, bandTop: Float, filterH: Float, still: Boolean, modifier: Modifier, focused: () -> Boolean) {
    val light = LocalTheme.current.light
    val glass = LocalTheme.current.glass
    val white = { a: Float -> Color.White.copy(alpha = a) }      // (glass: the shapes in light on the page's own ground)
    val sweep = if (still) null else rememberInfiniteTransition(label = "loading")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "loading")
    Canvas(modifier.fillMaxSize()) {
        val u = s * density
        // The light: a slanted band from beyond the left edge to beyond the right.
        val from = ((sweep?.value ?: 0f) * 1.7f - 0.45f) * size.width
        val glow = { base: Color, lit: Color -> if (sweep == null) SolidColor(base) else Brush.linearGradient(listOf(base, lit, base), Offset(from, 0f), Offset(from + 0.34f * size.width, 0.1f * size.width)) }
        fun pill(brush: Brush, x: Float, y: Float, w: Float, h: Float, r: Float = h / 2) = drawRoundRect(brush, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))

        // The picture's two sides, as dark as the ones that come.
        val h = heroH * u
        drawRect(if (glass) white(0.04f) else Color(0xFF15171C), size = Size(size.width, h))
        drawPath(Path().apply { moveTo(530 * u, 0f); lineTo(size.width, 0f); lineTo(size.width, h); lineTo(430 * u, h); close() }, if (glass) white(0.05f) else Color(0xFF1C1F26))
        drawPath(Path().apply { moveTo(527 * u, 0f); lineTo(533 * u, 0f); lineTo(433 * u, h); lineTo(427 * u, h); close() }, if (glass) white(0.14f) else Color(0xFF343842))
        val on = if (glass) glow(white(0.11f), white(0.24f)) else glow(Color(0xFF2A2D35), Color(0xFF444954))
        pill(on, 40f, 65f, 96f, 17f, 4f)
        val buttons = heroH - 38f * g - 25f
        val crest = (buttons - 107f - 10f - 34f * g).coerceIn(64f, 118f) * 0.86f
        for (x in floatArrayOf(144f, 816f)) {
            pill(on, x - crest / 2, 107f, crest, crest)
            pill(on, x - 84f, 107f + crest + 26f, 168f, 20f, 6f)
        }
        pill(on, 370f, 136f, 72f, 90f, 12f)
        pill(on, 518f, 136f, 72f, 90f, 12f)
        pill(if (focused()) glow(Color(0xFF5A606D), Color(0xFF767D8B)) else on, 40f, buttons, 103f, 38f * g)
        pill(on, 152f, buttons, 104f, 38f * g)
        pill(on, 740f, buttons + 19f * g - 7f, 180f, 14f, 5f)

        // The filters and the day's cards, on the page's own ground.
        val word = if (light) glow(Color(0xFFD9DBE1), Color(0xFFEFF0F3)) else if (glass) glow(white(0.10f), white(0.20f)) else glow(Color(0xFF24272E), Color(0xFF3A3E47))
        val card = if (light) glow(Color(0xFFE4E6EB), Color(0xFFF6F7F9)) else if (glass) glow(white(0.10f), white(0.16f)) else glow(Color(0xFF1B1D22), Color(0xFF262930))
        val mid = bandTop + filterH / 2
        pill(word, 40f, mid - 8f, 70f, 16f, 5f)
        var x = 130f
        for (w in floatArrayOf(28f, 62f, 104f, 52f, 70f, 60f, 54f, 48f)) { pill(word, x, mid - 6f, w, 12f, 5f); x += w + 20f }
        pill(word, 821f, bandTop, 99f, filterH)
        val top = bandTop + filterH + 12f
        val wide = 163f * (1f + (g - 1f) * 0.6f)
        val tall = 88f * g
        x = 40f
        while (x < 960f) {
            pill(card, x, top, wide, tall, 11f)
            pill(word, x + 17f, top + 14f, wide * 0.5f, 11f, 4f)
            pill(word, x + 17f, top + 33f, wide * 0.4f, 11f, 4f)
            pill(word, x + 17f, top + tall - 21f, wide * 0.25f, 9f, 4f)
            pill(word, x + wide - 17f - wide * 0.22f, top + tall - 21f, wide * 0.22f, 9f, 4f)
            x += wide + 12f
        }
    }
}

// MARK: - The big picture

@Composable
private fun MatchdayHero(
    g: SportDay.Game, now: Long, s: Float, heroH: Float, first: FocusRequester, toTabs: FocusRequester?, actions: SportActions,
    onReveal: () -> Unit, onDown: () -> Boolean,
) {
    val grow = textGrow()
    val home by animateColorAsState(Color(g.homeColor), tween(220), label = "home")
    val away by animateColorAsState(Color(g.awayColor), tween(220), label = "away")
    val split = g.crests && g.versus
    Box(Modifier.fillMaxSize().drawBehind {
        drawRect(home)
        if (split) {
            // The seam: from 53:960 at the top to 43 at the bottom, a white line along it.
            val u = size.width / 960f
            val half = Path().apply { moveTo(530 * u, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(430 * u, size.height); close() }
            drawPath(half, away)
            val line = Path().apply { moveTo(527 * u, 0f); lineTo(533 * u, 0f); lineTo(433 * u, size.height); lineTo(427 * u, size.height); close() }
            drawPath(line, Color.White)
        }
    }) {
        val buttonsTop = heroH - 38f * grow - 25f
        if (split) {
            // The crests give way to a larger text size: the names and the buttons keep their room.
            val crest = (buttonsTop - 107f - 8f - 36f * grow - 14f).coerceIn(64f, 118f)
            val names = sideSize(g.home, g.away, s)
            Side(g.match!!.homeLogo, g.home, g.homeColor, crest, names, s, Modifier.align(Alignment.TopStart).padding(start = (EDGE * s).dp))
            Side(g.match.awayLogo, g.away, g.awayColor, crest, names, s, Modifier.align(Alignment.TopEnd).padding(end = (EDGE * s).dp))
            if (g.scored) Column(Modifier.align(Alignment.TopCenter).padding(top = (111 * s).dp).width((440 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val h = g.match.homeScore.toString()
                val a = g.match.awayScore.toString()
                val size = if (maxOf(h.length, a.length) > 2) 92f else 124f
                Row(Modifier.fillMaxWidth().height((125 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    Digits(h, size, TextAlign.End, Modifier.weight(1f))
                    Spacer(Modifier.width((70 * s).dp))
                    Digits(a, size, TextAlign.Start, Modifier.weight(1f))
                }
                if (g.clock.isNotEmpty()) RawText(g.clock, color = Color.White, fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    modifier = Modifier.padding(top = (2 * s).dp).clip(RoundedCornerShape(50)).background(INK).padding(horizontal = (13 * s).dp, vertical = (5 * s).dp))
            } else Column(Modifier.align(Alignment.TopCenter).padding(top = (130 * s).dp).width((214 * s).dp).height((88 * s).dp).clip(RoundedCornerShape(50)).background(INK),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val big = if (g.hidden) g.clock.ifEmpty { Lang.tr("Live") } else LiveHome.time(g.start)
                RawText(big, color = Color.White, fontSize = fixed(if (big.length > 8) 25f else 36f), fontWeight = FontWeight.Black, maxLines = 1)
                RawText(if (g.hidden) Lang.tr("Scores hidden") else startsIn(g, now), color = Color(0xFFC6CAD4), fontSize = fixed(13.5f), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        } else {
            // A race, a round of golf, a fight, or a game whose crests aren't known: its name, and its sport drawn.
            Canvas(Modifier.align(Alignment.TopEnd).padding(top = (50 * s).dp, end = (EDGE * s).dp).size((minOf(244f, buttonsTop - 62f) * 1.5f * s).dp, (minOf(244f, buttonsTop - 62f) * s).dp)) { sportArt(g.sport) }
            Column(Modifier.align(Alignment.TopStart).padding(start = (EDGE * s).dp, top = (104 * s).dp).width((480 * s).dp)) {
                val both = g.home + " v " + g.away
                // The second team on a line of its own when they don't fit on one.
                val name = if (!g.versus) g.title else if (both.length in 17..44) g.home + "\nv " + g.away else both
                val size = if (name.length <= 24) 52f else if (name.length <= 44) 38f else 28f
                RawText(name, color = Color.White, fontSize = fixed(size), lineHeight = fixed(size * 1.04f), fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val line = listOf(if (g.versus) "" else Lang.tr(g.part), if (g.live) Lang.tr("until ${LiveHome.time(g.a.end)}") else LiveHome.time(g.start) + ", " + startsIn(g, now))
                    .filter { it.isNotEmpty() }.joinToString(", ")
                RawText(line, color = Color.White, fontSize = (19 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (11 * s).dp))
            }
        }
        Row(Modifier.align(Alignment.TopStart).padding(start = (EDGE * s).dp, top = (64 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            if (g.live) {
                Text("LIVE", color = LIVE_ON_LIGHT, fontSize = (12.5f * s).sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clip(RoundedCornerShape((4 * s).dp)).background(Color.White).padding(horizontal = (7 * s).dp, vertical = (2 * s).dp))
                Spacer(Modifier.width((9 * s).dp))
            }
            RawText(Lang.tr(g.league), color = Color.White, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.align(Alignment.TopStart).padding(top = (buttonsTop * s).dp).fillMaxWidth().padding(horizontal = (EDGE * s).dp)
            .onUpDown(up = { runCatching { toTabs?.requestFocus() }; toTabs != null }, down = onDown).stopAtRowEnd(), verticalAlignment = Alignment.CenterVertically) {
            val onAir = g.onAir(now)
            HeroButton(if (onAir) "Watch" else if (g.reminded) "Reminder set" else "Remind me", s, grow, Modifier.focusRequester(first).nav(left = FocusRequester.Cancel), play = onAir, onLong = { actions.more(g) }) {
                if (onAir) actions.watch(g.a) else actions.remind(g)
            }
            if (!onAir) HeroButton(if (g.recorded) "Recording set" else "Record", s, grow) { actions.record(g) }
            if (g.also.isNotEmpty()) HeroButton("Channels", s, grow) { actions.channels(g) }
            if (g.hidden) HeroButton("Show scores", s, grow, onClick = onReveal)
            Spacer(Modifier.weight(1f))
            ChannelsLine(g, Color.White, 14.5f, s, Modifier.width((330 * s).dp), end = true)
        }
    }
}

/** "in 1 h 12 min", or "starting" once its time has come (a build-up running over). */
/** A time that stays on one line ("6:00 PM"). */
private fun whole(at: Long): String = LiveHome.time(at).replace(' ', '\u00A0')

private fun startsIn(g: SportDay.Game, now: Long): String = if (g.start > now) LiveHome.until(g.start - now) else Lang.tr("about to start")

/** "Sky Sports Main Event and 4 more". */
@Composable
internal fun ChannelsLine(g: SportDay.Game, color: Color, size: Float, s: Float, modifier: Modifier = Modifier, before: String = "", weight: FontWeight = FontWeight.SemiBold, end: Boolean = false) {
    // The words around the name in the language on: its tag goes right after it.
    val around = if (g.also.isEmpty()) listOf("", "") else Lang.tr("\u0001 and ${g.also.size} more").split('\u0001').let { if (it.size == 2) it else listOf("", " +${g.also.size}") }
    ChannelWords(before + around[0] + g.a.channelName, g.a.country, color, size, s, modifier, around[1].trim(), weight, end)
}

/** Words ending in a channel's name, its country's tag next to it as everywhere else, then what comes [after]. */
@Composable
internal fun ChannelWords(text: String, country: String, color: Color, size: Float, s: Float, modifier: Modifier = Modifier, after: String = "", weight: FontWeight = FontWeight.SemiBold, end: Boolean = false) {
    Row(modifier, horizontalArrangement = if (end) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
        RawText(text, color = color, fontSize = (size * s).sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (country.isNotEmpty()) CountryTag(country, s, Modifier.padding(start = (6 * s).dp), onLight = color.luminance() < 0.25f)
        if (after.isNotEmpty()) RawText(after, color = color, fontSize = (size * s).sp, fontWeight = weight, maxLines = 1, modifier = Modifier.padding(start = (6 * s).dp))
    }
}

/** The two teams' names, alike: the largest size at which each, as it is drawn, fits on one line; 0 when one needs two. */
@Composable
private fun sideSize(home: String, away: String, s: Float): Float {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val style = androidx.compose.material3.LocalTextStyle.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    return androidx.compose.runtime.remember(home, away, s, style, density) {
        val room = with(density) { (SIDE * s).dp.toPx() }
        listOf(24f, 19f).firstOrNull { size ->
            listOf(home, away).all { measurer.measure(it, style.copy(fontSize = legibleSize((size * s).sp, s), fontWeight = FontWeight.ExtraBold), maxLines = 1, softWrap = false).size.width <= room }
        } ?: 0f
    }
}

/** How wide a team's side is, in the page's units. */
private const val SIDE = 210f

@Composable
private fun Side(logo: String, name: String, ground: Int, crest: Float, oneLine: Float, s: Float, modifier: Modifier) {
    Column(modifier.padding(top = (107 * s).dp).width((SIDE * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SportCrest(logo, name, ground, crest, s)
        Spacer(Modifier.height((8 * s).dp))
        // One line where both teams' names fit on one; smaller, on two, where they don't.
        val long = oneLine == 0f
        RawText(name, color = Color.White, fontSize = ((if (long) 15.5f else oneLine) * s).sp, lineHeight = ((if (long) 18f else 28f) * s).sp,
            fontWeight = FontWeight.ExtraBold, maxLines = if (long) 2 else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

private val MAIN = android.os.Handler(android.os.Looper.getMainLooper())

/** A picture's arrival told on the main thread: told from its own in the middle of a first drawing, it was missed and the letters stayed. */
internal fun onMain(run: () -> Unit) { MAIN.post(run) }

/** A team's crest, lifted off the colour it's on; its letters while it loads or without one. */
@Composable
internal fun SportCrest(url: String, name: String, ground: Int, size: Float, s: Float) {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { (size * s).dp.roundToPx() }
    var loaded by remember(url) { mutableIntStateOf(0) }
    val b: Bitmap? = remember(url, ground, px, loaded) { LiveMatchArt.crestOn(ctx, url, ground, px) { onMain { loaded++ } } }
    Box(Modifier.size((size * s).dp), contentAlignment = Alignment.Center) {
        if (b != null) androidx.compose.foundation.Image(remember(b) { b.asImageBitmap() }, name, Modifier.fillMaxSize())
        else RawText(name.take(3).uppercase(), color = Color.White.copy(alpha = 0.7f), fontSize = fixed(size * 0.3f), fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
private fun Digits(n: String, size: Float, align: TextAlign, modifier: Modifier) =
    RawText(n, color = Color.White, fontSize = fixed(size), lineHeight = fixed(size), fontWeight = FontWeight.Black, letterSpacing = fixed(-size * 0.02f), textAlign = align, maxLines = 1, modifier = modifier)

@Composable
internal fun HeroButton(label: String, s: Float, g: Float, modifier: Modifier = Modifier, play: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fg = if (focused) INK else Color.White
    Row(
        modifier.padding(end = (9 * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onClick = onClick)
            .height((38 * s * g).dp).clip(RoundedCornerShape(50)).background(if (focused) Color.White else INK.copy(alpha = 0.55f)).padding(horizontal = (19 * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (play) {
            Canvas(Modifier.size((12 * s).dp)) { drawPath(Path().apply { moveTo(size.width * 0.2f, size.height * 0.08f); lineTo(size.width * 0.9f, size.height / 2); lineTo(size.width * 0.2f, size.height * 0.92f); close() }, fg) }
            Spacer(Modifier.width((7 * s).dp))
        }
        Text(label, color = fg, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Nothing to show large: why, and what to do about it. */
@Composable
private fun MatchdayQuiet(title: String, sub: String, s: Float, firstMod: Modifier, buttons: List<Pair<String, () -> Unit>>, toTabs: FocusRequester?, onDown: () -> Boolean) {
    val g = textGrow()
    Column(Modifier.fillMaxSize().padding(start = (EDGE * s).dp, top = (130 * s).dp, end = (EDGE * s).dp)) {
        Text(title, color = LocalTheme.current.ink, fontSize = (28.5f * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
        if (sub.isNotEmpty()) Text(sub, color = LocalTheme.current.text2, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = (8 * s).dp))
        Row(Modifier.padding(top = (24 * s).dp).onUpDown(up = { runCatching { toTabs?.requestFocus() }; toTabs != null }, down = onDown).stopAtRowEnd()) {
            buttons.forEachIndexed { i, (label, go) -> SportPill(label, s, g, if (i == 0) firstMod else Modifier, onClick = go) }
        }
    }
}

/** A pill on the page's own ground: the theme's selection when it's selected. */
@Composable
internal fun SportPill(label: String, s: Float, g: Float, modifier: Modifier = Modifier, on: Boolean = false, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    Box(modifier.padding(end = (8 * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick).height((30 * s * g).dp).clip(RoundedCornerShape(50))
        .background(if (focused) t.sel else if (on) sportCardOn() else sportCard()).padding(horizontal = (15 * s).dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (focused) t.selInk else t.ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// MARK: - The day

@Composable
internal fun FilterWord(name: String, on: Boolean, s: Float, height: Float, modifier: Modifier, last: Boolean, next: FocusRequester, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else if (on) t.ink else t.text2
    Box(modifier.then(if (last) Modifier.nav(right = next) else Modifier).onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick)
        .height((height * s).dp).clip(RoundedCornerShape(50)).background(if (focused) t.sel else Color.Transparent)
        .padding(horizontal = (9 * s).dp)
        .drawBehind { if (on) { val h = 2f * s * density; drawRoundRect(ink, Offset(0f, size.height - 3.4f * s * density), Size(size.width, h), androidx.compose.ui.geometry.CornerRadius(h / 2)) } },
        contentAlignment = Alignment.Center) {
        Text(name, color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ScheduleButton(s: Float, height: Float, modifier: Modifier, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else t.ink
    Row(modifier.onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick).height((height * s).dp).clip(RoundedCornerShape(50))
        .background(if (focused) t.sel else sportCardOn().let { it.copy(alpha = it.alpha * 0.7f) }).padding(horizontal = (12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size((12 * s).dp)) {
            val u = size.width / 24
            for ((y, a, b) in listOf(Triple(6f, 3f, 14f), Triple(12f, 8f, 21f), Triple(18f, 3f, 12f))) drawLine(ink, Offset(a * u, y * u), Offset(b * u, y * u), 2.6f * u, StrokeCap.Round)
        }
        Spacer(Modifier.width((6 * s).dp))
        Text("Schedule", color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** One game in a row: its teams (and the score), its league, its clock or its time, a strip of each team's colour. */
@Composable
internal fun MatchCard(x: SportDay.Game, /** A reminder or a recording set: drawn again. */ rev: Int, s: Float, g: Float, shown: Boolean, modifier: Modifier, onFocus: () -> Unit = {}, onLong: () -> Unit, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else t.ink
    val mute = if (focused) t.selInk.copy(alpha = 0.72f) else t.text2
    val home = Color(x.homeColor)
    val away = Color(x.awayColor)
    Box(modifier.width((163 * s * (1f + (g - 1f) * 0.6f)).dp).height((88 * s * g).dp)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }.tvPress(onLong = onLong, onClick = onClick)
        .clip(RoundedCornerShape((11 * s).dp)).background(if (focused) t.sel else if (shown) sportCardOn() else sportCard())
        .drawBehind { val w = 7f * s * density; drawRect(home, size = Size(w, size.height)); drawRect(away, Offset(size.width - w, 0f), Size(w, size.height)) }
        .padding(start = (17 * s).dp, end = (17 * s).dp, top = (9 * s).dp, bottom = (10 * s).dp)) {
        if (x.versus) Column {
            TeamLine(x.homeShort, if (x.scored) x.match!!.homeScore.toString() else "", ink, s)
            TeamLine(x.awayShort, if (x.scored) x.match!!.awayScore.toString() else "", ink, s)
        } else CardTitle(x.title, color = ink, fontSize = (14.5f * s).sp, lineHeight = (19 * s).sp, fontWeight = FontWeight.Bold)
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RawText(Lang.tr(x.league), color = mute, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            SportMarks(x, rev, ink, s)
            Spacer(Modifier.width((5 * s).dp))
            if (x.live) RawText(x.clock.ifEmpty { Lang.tr("Live") }, color = if (focused != t.light) LIVE_ON_LIGHT else LIVE_ON_DARK, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            else RawText(LiveHome.time(x.start), color = ink, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** The bell of a reminder set, the red dot of a recording. */
@Composable
internal fun SportMarks(x: SportDay.Game, rev: Int, ink: Color, s: Float) {
    rev.hashCode()
    if (x.reminded && !x.live) Canvas(Modifier.size((11 * s).dp)) { liveGlyph("bell", ink) }
    if (x.recorded) Canvas(Modifier.padding(start = (3 * s).dp).size((8 * s).dp)) { drawCircle(Color(0xFFE5322D)) }
}

@Composable
private fun TeamLine(name: String, score: String, ink: Color, s: Float) = Row(Modifier.fillMaxWidth()) {
    RawText(name, color = ink, fontSize = (14.5f * s).sp, lineHeight = (19 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    if (score.isNotEmpty()) RawText(score, color = ink, fontSize = (14.5f * s).sp, lineHeight = (19 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = (6 * s).dp))
}

// MARK: - Further down

/** A row of the page with its name over it, the selected card always at the page's edge. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageRow(title: String, s: Float, g: Float, held: BringIntoViewSpec, modifier: Modifier, start: Any?, content: LazyListScope.(first: Modifier) -> Unit) {
    val firstReq = remember { FocusRequester() }
    val state = rememberLazyListState()
    var inRow by remember { mutableStateOf(false) }
    // [start], its first card, is another now: seen from there (the row would stay with the card that was first).
    LaunchedEffect(start) { if (!inRow) state.scrollToItem(0) }
    Column(modifier.onFocusChanged { inRow = it.hasFocus }) {
        Text(title, color = LocalTheme.current.ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.height((24 * s * g).dp))
        Spacer(Modifier.height((6 * s).dp))
        CompositionLocalProvider(LocalBringIntoViewSpec provides held) {
            LazyRow(Modifier.requiredWidth((960 * s).dp).stopAtRowEnd().focusRestorer(firstReq), state, contentPadding = PaddingValues(horizontal = (EDGE * s).dp),
                horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) { content(Modifier.focusRequester(firstReq)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.gamesRow(key: String, title: String, l: List<SportDay.Game>, rev: Int, s: Float, g: Float, held: BringIntoViewSpec, modifier: Modifier, firstReq: FocusRequester?, actions: SportActions) =
    item(key = "row:$key") {
        PageRow(title, s, g, held, modifier, l.firstOrNull()?.key) { firstMod ->
            items(l.size, key = { l[it].key }) { i ->
                MatchCard(l[i], rev, s, g, false, if (i == 0) firstMod.then(if (firstReq != null) Modifier.focusRequester(firstReq) else Modifier) else Modifier,
                    onLong = { actions.more(l[i]) }) { actions.ok(l[i]) }
            }
        }
    }

@Composable
private fun PlainTile(label: String, s: Float, g: Float, modifier: Modifier, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    Box(modifier.width((163 * s * (1f + (g - 1f) * 0.6f)).dp).height((72 * s * g).dp).onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick)
        .clip(RoundedCornerShape((11 * s).dp)).background(if (focused) t.sel else sportCard()), contentAlignment = Alignment.Center) {
        Text(label, color = if (focused) t.selInk else t.ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** What's followed: its crest on its own colour, and how its game stands or when the next one is. */
@Composable
private fun FollowTile(term: String, kit: FollowKit, one: FollowDay.One?, now: Long, s: Float, g: Float, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val m = one?.now
    val x = m?.game
    val day = if (m == null) "" else if (LiveHome.day(m.start, now) == "Today") "" else dayWord(m.start, now)
    val sub = when {
        m == null -> if (one == null) "" else Lang.tr("Nothing listed yet")
        m.other.isNotEmpty() -> if (x != null && x.live) FollowDay.score(x, m.home).ifEmpty { Lang.tr("Live") + " v" } + " " + m.other
            else day.ifEmpty { whole(m.start) } + " " + m.other
        x != null && x.live -> if (one.live.size > 1 && one.kind == LivePopular.Kind.LEAGUE) Lang.tr("${one.live.size} live") else Lang.tr("On now")
        else -> (day + " " + if (m.timed) whole(m.start) else "").trim()
    }
    val color = kit.color(term)
    val ink = if (focused) t.selInk else Color.White
    Row(modifier.width((163 * s * (1f + (g - 1f) * 0.6f)).dp).height((72 * s * g).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onClick = onClick)
        .clip(RoundedCornerShape((11 * s).dp)).background(if (focused) t.sel else Color(color)).padding(horizontal = (9 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        val crest = kit.crests[term].orEmpty()
        if (crest.isNotEmpty()) {
            SportCrest(crest, term, if (focused) (if (t.light) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()) else color, 36f, s)
            Spacer(Modifier.width((7 * s).dp))
        }
        Column(Modifier.weight(1f)) {
            CardTitle(term, color = ink, fontSize = (12.5f * s).sp, lineHeight = (15 * s).sp, fontWeight = FontWeight.Bold)
            if (sub.isNotEmpty()) CardTitle(sub, color = ink, fontSize = (11.5f * s).sp, lineHeight = (14 * s).sp, fontWeight = FontWeight.SemiBold,
                maxLines = if (term.length <= 14) 2 else 1)
        }
    }
}

// MARK: - Channels

/** The channels showing a game, over the page: OK watches it there (or sets a reminder there, before it starts). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChannelsPanel(g: SportDay.Game, now: Long, rev: Int, actions: SportActions, onClose: () -> Unit) {
    rev.hashCode()
    val s = LocalScale.current
    val t = LocalTheme.current
    val grow = textGrow()
    val first = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.setDimAmount(0f)
        Box(Modifier.fillMaxSize().background(Color(0xFF050608).copy(alpha = 0.62f)).padding((28 * s).dp)) {
            Column(Modifier.align(Alignment.BottomEnd).width((330 * s * (1f + (grow - 1f) * 0.5f)).dp).clip(RoundedCornerShape((18 * s).dp))
                .sheetGlass().padding(horizontal = (16 * s).dp).padding(top = (18 * s).dp, bottom = (12 * s).dp)) {
                RawText(g.name, color = t.ink, fontSize = (19 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = (6 * s).dp))
                Text(if (g.onAir(now)) "On ${g.channels.size} channels" else "Remind me on:", color = t.text2, fontSize = (12.5f * s).sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = (6 * s).dp, top = (2 * s).dp, bottom = (10 * s).dp))
                CompositionLocalProvider(LocalBringIntoViewSpec provides NearestScroll) {
                LazyColumn(Modifier.height(((g.channels.size.coerceAtMost(6)) * (46 * grow + 5) * s).dp), verticalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                    items(g.channels.size) { i ->
                        val a = g.channels[i]
                        ChannelRow(a, s, grow, if (i == 0) Modifier.focusRequester(first) else Modifier) {
                            if (g.live || a.onNow(System.currentTimeMillis())) actions.watch(a) else actions.toggle(a, true)
                            onClose()
                        }
                    }
                }
                }
            }
        }
        LaunchedEffect(Unit) { focusFirst(first) }
    }
}

@Composable
private fun ChannelRow(a: LiveHome.Airing, s: Float, grow: Float, modifier: Modifier, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else t.ink
    Row(modifier.fillMaxWidth().height((46 * s * grow).dp).onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick).clip(RoundedCornerShape((11 * s).dp))
        .background(if (focused) t.sel else if (t.light) Color(0xFFF2F2F5) else t.surface).padding(horizontal = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelWords(a.channelName, a.country, ink, 14.5f, s, Modifier.weight(1f), weight = FontWeight.Bold)
        val more = listOf(if (a.remind) Lang.tr("Reminder set") else "", a.badge).filter { it.isNotEmpty() }.joinToString(" · ")
        if (more.isNotEmpty()) RawText(more, color = if (focused) t.selInk.copy(alpha = 0.72f) else t.text2, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = (8 * s).dp))
    }
}

// MARK: - Each sport, drawn

/** The sport's field, course or track in white lines, over the whole of the drawing's room (about 3 to 2). */
internal fun DrawScope.sportArt(sport: String) {
    val w = size.width
    val h = size.height
    val c = Color.White
    val line = h * 0.021f
    val pen = androidx.compose.ui.graphics.drawscope.Stroke(line, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
    fun box(l: Float, t: Float, r: Float, b: Float) = drawRect(c, Offset(w * l, h * t), Size(w * (r - l), h * (b - t)), style = pen)
    fun seg(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(c, Offset(w * x1, h * y1), Offset(w * x2, h * y2), line, StrokeCap.Round)
    fun ring(x: Float, y: Float, r: Float) = drawCircle(c, h * r, Offset(w * x, h * y), style = pen)
    fun arc(x: Float, y: Float, r: Float, from: Float, sweep: Float) = drawArc(c, from, sweep, false, Offset(w * x - h * r, h * y - h * r), Size(h * r * 2, h * r * 2), style = pen)
    when (sport) {
        "Football" -> { box(0.02f, 0.03f, 0.98f, 0.97f); seg(0.5f, 0.03f, 0.5f, 0.97f); ring(0.5f, 0.5f, 0.17f); box(0.02f, 0.24f, 0.17f, 0.76f); box(0.83f, 0.24f, 0.98f, 0.76f) }
        "American football" -> { box(0.02f, 0.1f, 0.98f, 0.9f); for (i in 1..9) seg(0.02f + 0.096f * i, 0.1f, 0.02f + 0.096f * i, 0.9f) }
        "Basketball" -> { box(0.02f, 0.03f, 0.98f, 0.97f); seg(0.5f, 0.03f, 0.5f, 0.97f); ring(0.5f, 0.5f, 0.13f); box(0.02f, 0.34f, 0.2f, 0.66f); box(0.8f, 0.34f, 0.98f, 0.66f)
            arc(0.05f, 0.5f, 0.42f, -78f, 156f); arc(0.95f, 0.5f, 0.42f, 102f, 156f) }
        "Baseball" -> { val p = Path().apply { moveTo(w * 0.5f, h * 0.95f); lineTo(w * 0.72f, h * 0.62f); lineTo(w * 0.5f, h * 0.29f); lineTo(w * 0.28f, h * 0.62f); close() }
            drawPath(p, c, style = pen); seg(0.5f, 0.95f, 0.98f, 0.24f); seg(0.5f, 0.95f, 0.02f, 0.24f); drawArc(c, -146f, 112f, false, Offset(w * 0.5f - h * 0.86f, h * 0.04f), Size(h * 1.72f, h * 1.72f), style = pen); ring(0.5f, 0.64f, 0.05f) }
        "Hockey" -> { drawRoundRect(c, Offset(w * 0.02f, h * 0.08f), Size(w * 0.96f, h * 0.84f), androidx.compose.ui.geometry.CornerRadius(h * 0.24f), pen)
            seg(0.5f, 0.08f, 0.5f, 0.92f); seg(0.35f, 0.08f, 0.35f, 0.92f); seg(0.65f, 0.08f, 0.65f, 0.92f); ring(0.5f, 0.5f, 0.13f); ring(0.19f, 0.3f, 0.09f); ring(0.19f, 0.7f, 0.09f); ring(0.81f, 0.3f, 0.09f); ring(0.81f, 0.7f, 0.09f) }
        "Formula 1", "MotoGP" -> { val p = Path().apply {
                moveTo(w * 0.12f, h * 0.82f); lineTo(w * 0.6f, h * 0.9f); cubicTo(w * 0.72f, h * 0.92f, w * 0.72f, h * 0.72f, w * 0.6f, h * 0.68f); cubicTo(w * 0.48f, h * 0.64f, w * 0.52f, h * 0.48f, w * 0.64f, h * 0.5f)
                lineTo(w * 0.86f, h * 0.55f); cubicTo(w * 0.98f, h * 0.56f, w * 0.96f, h * 0.36f, w * 0.88f, h * 0.3f); lineTo(w * 0.62f, h * 0.09f); cubicTo(w * 0.54f, h * 0.02f, w * 0.44f, h * 0.1f, w * 0.46f, h * 0.22f)
                cubicTo(w * 0.48f, h * 0.36f, w * 0.36f, h * 0.4f, w * 0.28f, h * 0.32f); cubicTo(w * 0.2f, h * 0.24f, w * 0.1f, h * 0.3f, w * 0.09f, h * 0.42f); lineTo(w * 0.04f, h * 0.7f); cubicTo(w * 0.03f, h * 0.78f, w * 0.06f, h * 0.81f, w * 0.12f, h * 0.82f); close() }
            drawPath(p, c, style = androidx.compose.ui.graphics.drawscope.Stroke(line * 2.2f, join = androidx.compose.ui.graphics.StrokeJoin.Round)); seg(0.3f, 0.79f, 0.29f, 0.92f) }
        "Tennis" -> { box(0.02f, 0.1f, 0.98f, 0.9f); seg(0.02f, 0.21f, 0.98f, 0.21f); seg(0.02f, 0.79f, 0.98f, 0.79f); seg(0.5f, 0.05f, 0.5f, 0.95f); seg(0.26f, 0.21f, 0.26f, 0.79f); seg(0.74f, 0.21f, 0.74f, 0.79f); seg(0.26f, 0.5f, 0.74f, 0.5f) }
        "Cricket" -> { drawOval(c, Offset(w * 0.02f, h * 0.04f), Size(w * 0.96f, h * 0.92f), style = pen); drawOval(c, Offset(w * 0.24f, h * 0.22f), Size(w * 0.52f, h * 0.56f), style = pen); box(0.465f, 0.36f, 0.535f, 0.64f) }
        "Rugby" -> { box(0.02f, 0.08f, 0.98f, 0.92f); seg(0.5f, 0.08f, 0.5f, 0.92f); seg(0.13f, 0.08f, 0.13f, 0.92f); seg(0.87f, 0.08f, 0.87f, 0.92f); seg(0.32f, 0.08f, 0.32f, 0.92f); seg(0.68f, 0.08f, 0.68f, 0.92f)
            for (x in listOf(0.13f, 0.87f)) { seg(x - 0.03f, 0.4f, x + 0.03f, 0.4f); seg(x - 0.03f, 0.6f, x + 0.03f, 0.6f) } }
        "Golf" -> { drawOval(c, Offset(w * 0.12f, h * 0.62f), Size(w * 0.84f, h * 0.34f), style = pen); drawOval(c, Offset(w * 0.55f, h * 0.75f), Size(w * 0.08f, h * 0.045f)); seg(0.59f, 0.77f, 0.59f, 0.06f)
            drawPath(Path().apply { moveTo(w * 0.59f, h * 0.06f); lineTo(w * 0.8f, h * 0.17f); lineTo(w * 0.59f, h * 0.28f); close() }, c) }
        "Boxing" -> { for (y in listOf(0.24f, 0.4f, 0.56f)) seg(0.1f, y, 0.9f, y); seg(0.1f, 0.12f, 0.1f, 0.78f); seg(0.9f, 0.12f, 0.9f, 0.78f)
            drawPath(Path().apply { moveTo(w * 0.1f, h * 0.7f); lineTo(w * 0.9f, h * 0.7f); lineTo(w * 0.98f, h * 0.94f); lineTo(w * 0.02f, h * 0.94f); close() }, c, style = pen) }
        "UFC" -> for (k in listOf(0.48f, 0.34f)) drawPath(Path().apply {
            for (i in 0..7) { val a = Math.PI / 8 + i * Math.PI / 4; val x = w * 0.5f + (h * k * Math.cos(a)).toFloat(); val y = h * 0.5f + (h * k * Math.sin(a)).toFloat(); if (i == 0) moveTo(x, y) else lineTo(x, y) }
            close() }, c, style = pen)
        else -> { ring(0.5f, 0.5f, 0.44f); ring(0.5f, 0.5f, 0.2f) }
    }
}
