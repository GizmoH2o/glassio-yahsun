package com.glasslauncher.tv.ui

import androidx.compose.foundation.focusGroup

import androidx.compose.ui.focus.focusProperties

import androidx.compose.foundation.layout.aspectRatio

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/*
 * Live TV and Following, the home screen's pages for Live TV (the IPTV player, in its own process): what Zero's home
 * screen tabs showed, drawn the Glassio way. A graphite page like the Library's grey one, Inter, clear glass cards
 * with a light edge, the white focus plate of the menu, and the soft grow of the Library's posters.
 */

/** What the pages read last, kept while Glassio runs: a page shows it at once and reads again behind it. */
private object LiveMemory {
    @Volatile var ready: Boolean? = null
    @Volatile var page: LiveHome.Page? = null
    @Volatile var sports: List<LiveHome.Airing> = emptyList()
    /** The News page's channels, as last read. */
    @Volatile var news: List<LiveHome.Airing> = emptyList()
    /** The Sport page's board (two days of sport in the guide), as last read: back on the page it shows at once. */
    @Volatile var sportBoard: List<LiveHome.Airing>? = null
    @Volatile var readAt = 0L
}

/** The Sport page's board as last read (empty before). */
internal fun sportBoard(): List<LiveHome.Airing> = LiveMemory.sportBoard.orEmpty()

/** How far back the Sport page's board goes: its schedule has the day's earlier games too. */
private const val SPORT_BACK = 8 * 3600_000L

/** Reads both pages ahead (the menu just opened): opening one then shows it at once. At most once a minute. */
fun prefetchLive(app: GlassApp) {
    val now = System.currentTimeMillis()
    if (now - LiveMemory.readAt < 60_000) return
    LiveMemory.readAt = now
    Thread({
        runCatching {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            Thread.sleep(700)       // the menu opens first: this reads files and the guide
            val r = timed("ready") { LiveHome.ready(app) }
            LiveMemory.ready = r
            if (r) {
                LiveMemory.page = timed("Live TV page") { LiveHome.page(app) }
                LiveMemory.sports = timed("sports") { LiveHome.sportsNow(app) }
            }
            if (app.settings.sportPage)
                LiveMemory.sportBoard = keepArt(LiveMemory.sportBoard, timed("Sport board") { LiveHome.sportBoard(app, SPORT_BACK) })
            kotlinx.coroutines.runBlocking { FollowStore.readKit(app); FollowStore.read(app) }
        }
    }, "live-prefetch").apply { isDaemon = true }.start()
}

/** A board read again: its shows keep the pictures already found for them (else each blanks until found again). */
private fun keepArt(old: List<LiveHome.Airing>?, new: List<LiveHome.Airing>): List<LiveHome.Airing> {
    if (old.isNullOrEmpty()) return new
    val art = old.filter { it.art.isNotEmpty() }.associate { "${it.channel}|${it.title}|${it.start}" to it.art }
    for (a in new) if (a.art.isEmpty()) art["${a.channel}|${a.title}|${a.start}"]?.let { a.art = it }
    return new
}

private inline fun <T> timed(what: String, read: () -> T): T {
    val t = android.os.SystemClock.elapsedRealtime()
    return read().also { com.glasslauncher.tv.data.Glog.i("Live: $what read in ${android.os.SystemClock.elapsedRealtime() - t} ms") }
}

private val LIVE_RED = Color(0xFFE5322D)
/** The home page's Continue Watching cards: their red (LIVE, play, progress) and their plate. */
private val CW_RED: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalAccent.current
internal val CW_CARD = Color(0xFF1C1C1F)
private val INK = Color(0xFF111114)

/** Live TV: the channel last watched, the guide, On now (favorites and recent channels), sports, starting soon. */
@Composable
fun LiveTvScreen(app: GlassApp, downAsk: Int = 0, toTabs: FocusRequester? = null, onClose: () -> Unit, onFollowing: () -> Unit, onSearch: (() -> Unit)? = null) {
    val s = LocalScale.current
    val ctx = LocalContext.current
    var topHasFocus by remember { mutableStateOf(true) }
    // Live TV's own process gets ready meanwhile (its channels read), so Watch opens it at once.
    LaunchedEffect(Unit) { com.glasslauncher.tv.live.LiveWarm.ask(ctx) }
    var ready by remember { mutableStateOf(LiveMemory.ready) }
    var page by remember { mutableStateOf(LiveMemory.page) }
    var sports by remember { mutableStateOf(LiveMemory.sports) }
    var rev by remember { mutableIntStateOf(0) }
    // The page now from what the TV has (the sports row, a search of the whole guide, just after); what's on from
    // the provider and the shows' pictures fill in after that.
    LaunchedEffect(Unit) {
        while (true) {
            val r = withContext(Dispatchers.IO) { timed("ready") { LiveHome.ready(app) } }
            val p = if (r) withContext(Dispatchers.IO) { timed("Live TV page") { LiveHome.page(app) } } else null
            ready = r; page = p; rev++
            LiveMemory.ready = r; LiveMemory.page = p
            if (p != null) {
                sports = withContext(Dispatchers.IO) { timed("sports") { LiveHome.sportsNow(app) } }
                LiveMemory.sports = sports
                if (withContext(Dispatchers.IO) { LiveHome.fillFromProvider(app, p) }) rev++
                repeat(6) {
                    delay(2_500)
                    val sp = sports
                    if (withContext(Dispatchers.IO) { LiveHome.fillArt(app, p) or LiveHome.fillArt(app, sp) }) rev++
                    // Matches in their teams' colours (Settings › Home › Match cards): the boards, now and then.
                    if (app.settings.matchCards && withContext(Dispatchers.IO) { runCatching { LiveHome.fillMatches(app, p, sp) }.getOrDefault(false) }) rev++
                }
            }
            delay(45_000)
        }
    }
    val first = remember { FocusRequester() }
    // Back climbs before it leaves: from down the page (its rows) to its top card (Watch), then out.
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val backScope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler {
        // From its top card, or up in the tab bar: out (onClose: up to the tabs first, then Home).
        if (topHasFocus || TabHandoff.barFocused) onClose()
        else backScope.launch { list.animateScrollToItem(0); kotlinx.coroutines.delay(40); runCatching { first.requestFocus() } }
    }
    // Opened from its tab: the selection stays on the tab (as on Apple TV); Down goes into the page.
    LaunchedEffect(ready, page != null) { if (ready != null && !TabHandoff.holding(Screen.LiveTv)) focusFirst(first) }
    LaunchedEffect(downAsk) { if (downAsk > 0) runCatching { first.requestFocus() } }     // Down from the tabs
    val r = ready
    val p = page
    val sp = sports
    val shown = rev
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        Favorites(app) { picking = false; rev++ }
        return
    }
    LivePage(s, top = if (r == false || p == null) 82f else 0f, state = list, bg = Color.Transparent) {
        if (r == false || p == null) header("Live TV", if (r == false) "Watch your TV channels with a full guide" else "OK watches · in the guide, hold OK for a channel's menu", s)
        if (r == false) {
            item(key = "setup") {
                EmptyCardView("Set up Live TV", "Sign in with your provider's details: Xtream Codes, an M3U link or a MAG portal. They stay on the TV.",
                    s, Modifier.width((520 * s).dp).height((130 * s).dp).focusRequester(first)) { open(ctx, LiveHome.open(ctx, -1, false)) }
            }
            return@LivePage
        }
        if (p == null) return@LivePage
        item(key = "top") {
            Box(Modifier.onFocusChanged { topHasFocus = it.hasFocus }) {
            LiveHero(p.last, s, shown, first, toTabs,
                onWatch = {
                    val l = p.last
                    if (l == null) open(ctx, LiveHome.open(ctx, -1, false))
                    else Handoff.goLive(l.title.ifBlank { l.channelName }, listOf((if (l.number > 0) "${l.number} " else "") + l.channelName).joinToString(), l.art) { open(ctx, LiveHome.open(ctx, l.channel, false)) }
                },
                onGuide = { open(ctx, LiveHome.open(ctx, -1, true)) },
                // One search: Glassio's own, on its Live TV filter.
                onSearch = {
                    if (onSearch != null) { SearchFilter.now.value = "live"; onSearch() }
                    else { app.requestSearchFilter = "live"; app.requestSearch.value = "" }
                },
                onFollowing = if (app.settings.menuFollowing) null else onFollowing)     // a tab of its own, unless turned off
            }
        }
        if (p.onNow.isEmpty()) item(key = "pick") {
            EmptyCardView("Choose your favorite channels", "They show here with what's on now, and first in Live TV.",
                s, Modifier.width((520 * s).dp).height((120 * s).dp)) { picking = true }
        }
        // The channels watched lately (newest first; the last one is the big card above), with what's on them now.
        cardRow("Recently watched", p.recent, s, now = true, shown) { open(ctx, LiveHome.open(ctx, it.channel, false)) }
        cardRow("Favorites on now", p.onNow, s, now = true, shown) { open(ctx, LiveHome.open(ctx, it.channel, false)) }
        cardRow("Sports live now", sp, s, now = true, shown) { open(ctx, LiveHome.open(ctx, it.channel, false)) }
        cardRow("Starting soon", p.soon, s, now = false, shown) { open(ctx, LiveHome.open(ctx, it.channel, false)) }
        if (p.onNow.isNotEmpty()) item(key = "pickMore") {
            ChipView("Change favorite channels", s, Modifier, null) { picking = true }
        }
    }
}

/** Spoiler-free: a followed team's scores hidden or shown again; [done]: the page reads them anew. */
internal fun scoresChoice(ctx: Context, term: String, ask: (DialogState) -> Unit, done: () -> Unit): Pair<String, () -> Unit> {
    val hide: (Int) -> Unit = { hours ->
        LiveHome.setSpoilerFree(ctx, term, true, hours)
        toast(ctx, "Scores hidden · $term")
        done()
    }
    return if (LiveHome.spoilerFree(ctx, term)) "Show scores" to {
        LiveHome.setSpoilerFree(ctx, term, false, 0)
        toast(ctx, "Scores shown · $term")
        done()
    } else "Hide scores" to {
        ask(MenuDialog("Hide scores", listOf(
            "For 24 hours" to { hide(24) },
            "For 3 days" to { hide(72) },
            "Until I show them" to { hide(0) },
        )))
    }
}

/**
 * What you follow. The Sport tab: Matchday (the big game, the day), or Following itself with the Sport page off; on My
 * List (its Following filter, [embedded]) Following under the filters. The pages opened from it are FollowPages.kt's.
 */
@Composable
fun FollowingScreen(app: GlassApp, downAsk: Int = 0, toTabs: FocusRequester? = null, embedded: Boolean = false, onClose: () -> Unit) {
    var dialog by remember { mutableStateOf<DialogState?>(null) }
    val sport = app.settings.sportPage && !embedded
    var ready by remember { mutableStateOf(LiveMemory.ready ?: true) }
    LaunchedEffect(Unit) { ready = withContext(Dispatchers.IO) { LiveHome.ready(app) } }
    val picking = FollowHere.picking
    // Matchday: two days of the guide.
    var board by remember { mutableStateOf(LiveMemory.sportBoard) }
    var rev by remember { mutableIntStateOf(0) }
    // (Matchday's games first: both go through the whole guide.)
    KeepFollowed(app, guide = !sport || board != null)
    val changed = FollowStore.changed.intValue
    if (sport) LaunchedEffect(changed, picking) {
        if (picking) return@LaunchedEffect
        while (true) {
            val b = withContext(Dispatchers.IO) { keepArt(board, runCatching { timed("Sport board") { LiveHome.sportBoard(app, SPORT_BACK) } }.getOrDefault(emptyList())) }
            board = b; LiveMemory.sportBoard = b; rev++
            // The shows' pictures, found a few at a time.
            repeat(4) {
                delay(2_500)
                if (withContext(Dispatchers.IO) { runCatching { LiveHome.fillArt(app, b) }.getOrDefault(false) }) rev++
            }
            delay(110_000)
        }
    }
    BackHandler(enabled = dialog == null) { onClose() }
    val first = remember { FocusRequester() }
    if (sport) MatchdayPage(app, board, rev + FollowStore.marks.intValue, ready, first, toTabs, downAsk) { dialog = it }
    else {
        // Down from the tabs: a press made while this page is up (not one counted before it came, as on My List's Following).
        val askedBefore = remember { downAsk }
        LaunchedEffect(downAsk) { if (downAsk > askedBefore) focusFirst(first) }
        val empty = FollowStore.kit.value?.terms?.isEmpty()
        LaunchedEffect(empty) {
            // On My List the focus stays on its filters as it opens (Down goes in).
            if (!embedded && FollowHere.pages.isEmpty() && !TabHandoff.barFocused && !TabHandoff.holding(Screen.Following)) focusFirst(first)
        }
        val lost = FollowHere.lost.intValue
        val lostBefore = remember { lost }
        LaunchedEffect(lost) { if (lost != lostBefore && !focusFirst(first, 8)) runCatching { toTabs?.requestFocus() } }
        FollowingPage(app, first, toTabs, embedded) { dialog = it }
    }
    DialogHost(dialog) { dialog = null }
}

// MARK: - The page

/** The graphite page: one scrolling column, the selected row kept at the same height (as the Library does). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LivePage(s: Float, top: Float = 34f, state: androidx.compose.foundation.lazy.LazyListState? = null, bg: Color? = null, content: LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxSize().then(if (bg == null) Modifier.themeGround() else Modifier.background(bg))) {
        val rowScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides RowPivot, LocalRowScroll provides rowScroll) {
            LazyColumn(
                state = state ?: androidx.compose.foundation.lazy.rememberLazyListState(),
                contentPadding = PaddingValues(start = (MARGIN * s).dp, end = (MARGIN * s).dp, top = (top * s).dp, bottom = (60 * s).dp),
                verticalArrangement = Arrangement.spacedBy((12 * s).dp),
                modifier = Modifier.fillMaxSize(),
                content = content,
            )
        }
    }
}

/** Choosing favorites: the suggested ones first (when there are any), then by category. */
@Composable
private fun Favorites(app: GlassApp, onClose: () -> Unit) {
    var all by remember { mutableStateOf<List<com.glasslauncher.tv.live.LiveSuggest.One>?>(null) }
    var byCategory by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { all = withContext(Dispatchers.IO) { runCatching { com.glasslauncher.tv.live.LiveSuggest.get(app) }.getOrDefault(emptyList()) } }
    val list = all
    when {
        byCategory || list != null && list.isEmpty() -> FavoritesPicker(app, onClose)
        list == null -> { BackHandler { onClose() }; Box(Modifier.fillMaxSize().themeGround()) }
        else -> Suggested(app, list, { byCategory = true }, onClose)
    }
}

/** The channels suggested, each with why; OK takes one out or puts it back, then they're added together. */
@Composable
private fun Suggested(app: GlassApp, list: List<com.glasslauncher.tv.live.LiveSuggest.One>, byCategory: () -> Unit, onClose: () -> Unit) {
    val s = LocalScale.current
    val scope = rememberCoroutineScope()
    BackHandler { onClose() }
    // The teams' channels aren't in till chosen: they may never have been watched.
    var chosen by remember { mutableStateOf(list.filter { it.why != "Shows your team" }.map { it.id }.toSet()) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusFirst(first) }
    Column(Modifier.fillMaxSize().themeGround().padding(start = (MARGIN * s).dp, end = (MARGIN * s).dp, top = (82 * s).dp)) {
        Text("Suggested for you", color = LocalTheme.current.ink, fontSize = (22 * s).sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height((3 * s).dp))
        Text("From what you watch and the teams you follow. OK takes one out or puts it back.", color = LocalTheme.current.text2, fontSize = (10.5f * s).sp)
        Spacer(Modifier.height((16 * s).dp))
        list.chunked(4).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                row.forEachIndexed { i, ch ->
                    val on = ch.id in chosen
                    Focusable(
                        Modifier.width((204 * s).dp).height((92 * s).dp).then(if (r == 0 && i == 0) Modifier.focusRequester(first) else Modifier),
                        (10 * s).dp,
                        onClick = { chosen = if (on) chosen - ch.id else chosen + ch.id },
                        look = Look.ROW,
                    ) { f ->
                        // In or out at a glance: a check on the logo of those in, the ones out dimmed (not the selected
                        // one, which stays readable). It was only the small "✓ In" / "Not in" line.
                        Row(Modifier.fillMaxSize().graphicsLayer { alpha = if (on) 1f else 0.45f + 0.55f * f }.padding((10 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size((72 * s).dp, (50 * s).dp)) {
                                Box(Modifier.fillMaxSize().background(LocalTheme.current.surfaceHi, androidx.compose.foundation.shape.RoundedCornerShape((7 * s).dp)), contentAlignment = Alignment.Center) {
                                    if (ch.logo.isNotEmpty()) Logo(ch.logo, Modifier.fillMaxSize().padding((7 * s).dp))
                                    else RawText(ch.name.take(3).uppercase(), color = LocalTheme.current.text2, fontSize = (10 * s).sp, maxLines = 1)
                                }
                                if (on) Box(Modifier.align(Alignment.TopEnd).offset((5 * s).dp, (-5 * s).dp).size((17 * s).dp)
                                    .background(Ds.On, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                                    androidx.compose.foundation.Canvas(Modifier.size((9 * s).dp)) {
                                        val w = size.width
                                        drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(0.1f * w, 0.52f * w); lineTo(0.4f * w, 0.8f * w); lineTo(0.92f * w, 0.22f * w) },
                                            Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(0.16f * w, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                                    }
                                }
                            }
                            Spacer(Modifier.width((10 * s).dp))
                            Column(Modifier.weight(1f)) {
                                CardTitle((if (ch.num > 0) "${ch.num}  " else "") + ch.name, color = LocalTheme.current.ink, fontSize = (10.5f * s).sp, fontWeight = FontWeight.Medium)
                                Text(ch.why, color = LocalTheme.current.text2, fontSize = (9 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (on) "✓  In" else "Not in", color = if (on) LocalTheme.current.ink else LocalTheme.current.text2, fontSize = (9 * s).sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height((10 * s).dp))
        }
        Spacer(Modifier.height((8 * s).dp))
        Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
            if (chosen.isNotEmpty()) ChipView(if (chosen.size == 1) "Add this one" else "Add these ${chosen.size}", s, Modifier, null) {
                val add = list.filter { it.id in chosen }
                scope.launch {
                    withContext(Dispatchers.IO) {
                        val p = LiveHome.picker(app)
                        add.forEach { if (!p.favorite(it.id)) p.toggle(app, it.id) }
                    }
                    toast(app, if (add.size == 1) "Added to favorites" else "${add.size} added to favorites")
                    onClose()
                }
            }
            ChipView("Choose by category", s, Modifier, null) { byCategory() }
            ChipView("Not now", s, Modifier, null) { onClose() }
        }
    }
}

/** Favorite channels by category: a list at the left, its channels at the right; OK puts one in or takes it out. */
@Composable
private fun FavoritesPicker(app: GlassApp, onClose: () -> Unit) {
    val s = LocalScale.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { onClose() }
    var picker by remember { mutableStateOf<LiveHome.Picker?>(null) }
    var names by remember { mutableStateOf(emptyList<String>()) }
    var at by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf(emptyList<LiveHome.Picker.Pick>()) }
    var rev by remember { mutableIntStateOf(0) }
    val firstCategory = remember { FocusRequester() }
    val shownCategory = remember { FocusRequester() }
    val firstChannel = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        val p = withContext(Dispatchers.IO) { LiveHome.picker(app) }
        val n = p.categories()
        rows = if (n.isEmpty()) emptyList() else withContext(Dispatchers.IO) { p.channels(0) }
        picker = p
        names = n
    }
    LaunchedEffect(names.isNotEmpty()) { if (names.isNotEmpty()) focusFirst(firstCategory) }
    val p = picker
    val count = rev.let { p?.count() ?: 0 }
    Column(Modifier.fillMaxSize().themeGround().padding(start = (MARGIN * s).dp, end = (MARGIN * s).dp, top = (82 * s).dp)) {
        Text("Favorite channels", color = LocalTheme.current.ink, fontSize = (22 * s).sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height((3 * s).dp))
        Text("OK adds or removes a channel · Back when you're done · %d chosen".format(count), color = LocalTheme.current.text2, fontSize = (10.5f * s).sp)
        Spacer(Modifier.height((14 * s).dp))
        if (p == null) return@Column
        if (names.isEmpty()) {
            Text("Nothing to choose from yet: open Live TV once so it can load your channels.", color = LocalTheme.current.text2, fontSize = (11 * s).sp)
            return@Column
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy((18 * s).dp)) {
            LazyColumn(
                Modifier.width((250 * s).dp).fillMaxHeight(),
                contentPadding = PaddingValues(top = (4 * s).dp, bottom = (40 * s).dp),
                verticalArrangement = Arrangement.spacedBy((5 * s).dp),
            ) {
                items(names.size, key = { "c:$it" }) { i ->
                    Focusable(
                        Modifier.fillMaxWidth().height((30 * s).dp)
                            .then(if (i == 0) Modifier.focusRequester(firstCategory) else Modifier)
                            .then(if (i == at) Modifier.focusRequester(shownCategory) else Modifier)
                            .nav(right = firstChannel),
                        (Ds.R_ROW * s).dp,
                        onClick = {
                            scope.launch {
                                rows = withContext(Dispatchers.IO) { p.channels(i) }
                                at = i
                                delay(60)
                                runCatching { firstChannel.requestFocus() }
                            }
                        },
                        look = Look.ROW,
                    ) { f ->
                        RawText(names[i], color = lerp(if (i == at) LocalTheme.current.ink else LocalTheme.current.text2, LocalTheme.current.ink, f), fontSize = (10.5f * s).sp,
                            maxLines = 1, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = (12 * s).dp))
                    }
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(top = (4 * s).dp, bottom = (40 * s).dp),
                verticalArrangement = Arrangement.spacedBy((5 * s).dp),
            ) {
                items(rows.size, key = { "r:" + at + ":" + rows[it].id }) { i ->
                    val ch = rows[i]
                    val on = rev.let { p.favorite(ch.id) }
                    Focusable(
                        Modifier.fillMaxWidth().height((30 * s).dp)
                            .then(if (i == 0) Modifier.focusRequester(firstChannel) else Modifier)
                            .nav(left = shownCategory),
                        (Ds.R_ROW * s).dp,
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { p.toggle(app, ch.id) }
                                rev++
                            }
                        },
                        look = Look.ROW,
                    ) { f ->
                        Row(Modifier.align(Alignment.CenterStart).padding(horizontal = (12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                            if (ch.num > 0) {
                                RawText(ch.num.toString(), color = LocalTheme.current.text2, fontSize = (10 * s).sp, maxLines = 1, modifier = Modifier.width((44 * s).dp))
                            }
                            RawText(ch.name!!, color = LocalTheme.current.ink, fontSize = (11 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (on) Text("Favorite", color = LocalTheme.current.ink, fontSize = (9.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** The page's margin at each side. */
private const val MARGIN = EDGE

/** The default sideways scrolling, kept for the rows (the page itself keeps the selected row at one height). */
internal val LocalRowScroll = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.gestures.BringIntoViewSpec?> { null }

/**
 * Right from a row's last card stays on it: the focus search found something up the page instead (My List's Films
 * filter, which then showed Films).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.stopAtRowEnd(): Modifier = focusProperties {
    @Suppress("DEPRECATION")
    exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
}.focusGroup()

/** A row of cards from one edge of the screen to the other, starting at the page's margin. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EdgeRow(s: Float, gap: Dp, vertical: Dp, content: androidx.compose.foundation.lazy.LazyListScope.(first: Modifier) -> Unit) {
    val rowScroll = LocalRowScroll.current
    val first = remember { FocusRequester() }
    val body = @Composable {
        // Prime Video's motion (Settings › Home › Motion): the row slides under the selected card (PrimeRow).
        PrimeRow(
            Modifier.requiredWidth((960 * s).dp).stopAtRowEnd().focusRestorer(first),
            horizontalArrangement = Arrangement.spacedBy(gap),
            contentPadding = PaddingValues(horizontal = (MARGIN * s).dp, vertical = vertical),
        ) { content(Modifier.focusRequester(first)) }
    }
    if (rowScroll != null) CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowScroll) { body() } else body()
}

private fun LazyListScope.header(title: String, sub: String, s: Float) = item(key = "header") {
    Column(Modifier.padding(bottom = (6 * s).dp)) {
        Text(title, color = LocalTheme.current.ink, fontSize = (26 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // The Apple TV look: the heading alone (no line of hints under it).
        if (!appleLook()) {
            Spacer(Modifier.height((4 * s).dp))
            Text(sub, color = LocalTheme.current.ink.copy(alpha = 0.55f), fontSize = (10 * s).sp)
        }
    }
}


private fun LazyListScope.section(title: String, s: Float, key: String = "s:$title") = item(key = key) {
    Text(title, color = LocalTheme.current.ink.copy(alpha = 0.8f), fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = (10 * s).dp))
}

private fun LazyListScope.hint(text: String, s: Float) = item(key = "hint") {
    Text(text, color = LocalTheme.current.text2, fontSize = (11 * s).sp, modifier = Modifier.padding(top = (10 * s).dp))
}

private fun LazyListScope.cardRow(title: String, list: List<LiveHome.Airing>, s: Float, now: Boolean, rev: Int, onOpen: (LiveHome.Airing) -> Unit) {
    if (list.isEmpty()) return
    section(title, s)
    item(key = "row:$title") {
        // By place, not by program: a card whose program changes (what's on, found later) keeps the focus.
        EdgeRow(s, (16 * s).dp, (8 * s).dp) { first ->
            items(list.size) { i -> ProgramCard(list[i], s, rev, now, if (i == 0) first else Modifier) { onOpen(list[i]) } }
        }
    }
}

// MARK: - Pieces

/** How a selectable thing shows it's selected, as everywhere in Glassio. */
private enum class Look {
    /** A picture card, as the home page's Continue Watching: it grows a little and gets a white outline. */
    LIFT,
    /** A row of text (Settings): its glass brightens. */
    ROW,
    /** A button (the menu's rows): the white plate, dark text on it. */
    PLATE,
}

/** Something you can select, in one of Glassio's [Look]s. [content] gets 0..1 for the focus. */
@Composable
private fun Focusable(
    modifier: Modifier, radius: Dp, onLong: (() -> Unit)? = null, onClick: () -> Unit,
    grow: Float = 1.05f, look: Look = Look.LIFT,
    /** Motion › Apple TV: no plate until it's selected (a list at the left, as Settings'). */
    bare: Boolean = false, content: @Composable BoxScope.(Float) -> Unit,
) {
    val noPlate = bare && appleMotion()
    var focused by remember { mutableStateOf(false) }
    // The Apple TV look: a picture card lifts higher, with a soft shadow under it and a sheen on it, and no outline;
    // a row (Today, Coming up) lifts a little off the page too, its shadow under it.
    // Prime Video's motion: a picture card doesn't grow or lift; its outline is the row's (or its own, outside a row).
    val prime = LocalPrimeMotion.current && look == Look.LIFT
    val appleAll = appleLook() && !prime
    val apple = appleAll && look == Look.LIFT
    val rowLift = appleAll && look == Look.ROW
    // Motion › Apple TV: a selected row is white with dark text, as the buttons are (else its glass brightens).
    val rowWhite = look == Look.ROW && appleMotion()
    val f by animateFloatAsState(if (focused) 1f else 0f, tween(if (apple) 200 else 160, easing = FastOutSlowInEasing), label = "liveFocus")
    val shape = RoundedCornerShape(radius)
    val lift = if (prime) 1f else if (apple && grow < 1.03f) grow else if (apple) grow + 0.03f else grow
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { val k = 1f + ((if (look == Look.ROW) (if (rowLift) 1.02f else 1f) else lift) - 1f) * f; scaleX = k; scaleY = k }
            .then(if (apple || rowLift) Modifier.drawBehind { if (f > 0.01f) drawCardShadow() } else Modifier)
            .then(if (look == Look.LIFT && focused && !apple && !prime) Modifier.border((1.6f * LocalScale.current).dp, LocalTheme.current.ink, shape) else Modifier)
            .then(if (prime && !LocalInPrimeRow.current) Modifier.primeOutline(focused, LocalScale.current, radius.value / LocalScale.current) else Modifier)
            .clip(shape)
            .background(when (look) {
                Look.PLATE -> lerp(LocalTheme.current.ink.copy(alpha = if (noPlate) 0f else 0.08f), LocalTheme.current.sel.copy(alpha = 0.95f), f)
                Look.ROW -> lerp(LocalTheme.current.ink.copy(alpha = 0.06f), if (rowWhite) LocalTheme.current.sel else LocalTheme.current.ink.copy(alpha = 0.26f), f)
                Look.LIFT -> CW_CARD      // picture cards (logos, crests, art): dark in every look, as posters are
            })
            .onFocusChanged { focused = it.isFocused }
            .tvPress(onLong = onLong, onClick = onClick),
    ) {
        // (Everything in the row reads its colours from the theme: on the white, the theme's own turned over.)
        if (rowWhite && focused) androidx.compose.runtime.CompositionLocalProvider(LocalTheme provides LocalTheme.current.onSelected()) { content(f) }
        else content(f)
        if (apple && f > 0.01f) Box(Modifier.matchParentSize().graphicsLayer { alpha = f }
            .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.45f to Color.Transparent)))
    }
}

@Composable
private fun ChipView(text: String, s: Float, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit) =
    CrestChip(text, "", s, modifier, onLong, onClick)

@Composable
private fun CrestChip(text: String, icon: String, s: Float, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit) {
    Focusable(modifier.height((30 * s).dp), (15 * s).dp, onLong, onClick, grow = 1.04f, look = Look.PLATE) { f ->
        Row(Modifier.align(Alignment.Center).padding(horizontal = (16 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon.isNotEmpty()) {       // a team's crest, a league's logo: on a white disc (a dark one stays seen)
                Box(Modifier.size((20 * s).dp).clip(RoundedCornerShape(50)).background(Color.White), contentAlignment = Alignment.Center) {
                    AsyncImage(icon, null, contentScale = ContentScale.Fit, modifier = Modifier.size((14 * s).dp))
                }
                Spacer(Modifier.width((7 * s).dp))
            }
            Text(text, color = lerp(LocalTheme.current.ink, LocalTheme.current.selInk, f), fontSize = (11 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

// MARK: - Following, by kind

/** "MotoGP" → "MG", "Six Nations" → "SN": a tile with no logo. */
internal fun monogram(name: String): String {
    val words = name.split(' ').filter { it.isNotEmpty() }
    if (words.size > 1) return (words[0].take(1) + words[1].take(1)).uppercase()
    val caps = name.filter { it.isUpperCase() }
    return (if (caps.length >= 2) caps.take(2) else name.take(2)).uppercase()
}

@Composable
private fun EmptyCardView(title: String, sub: String, s: Float, modifier: Modifier, onClick: () -> Unit) {
    Focusable(modifier, (18 * s).dp, onClick = onClick, look = Look.ROW) { _ ->
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = (26 * s).dp)) {
            Text(title, color = LocalTheme.current.ink, fontSize = (17 * s).sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height((6 * s).dp))
            Text(sub, color = LocalTheme.current.text2, fontSize = (10.5f * s).sp, maxLines = 3)
            if (!appleLook()) {
                Spacer(Modifier.height((10 * s).dp))
                Text("OK", color = LocalTheme.current.ink.copy(alpha = 0.5f), fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold, letterSpacing = (0.8f * s).sp)
            }
        }
    }
}

/**
 * The top of the page: the channel last watched, its program's picture across the screen behind the tabs, fading into
 * the page; what's on, how far in, and the page's buttons (Watch first). No picture: the same on the plain page.
 */
@Composable
private fun LiveHero(a: LiveHome.Airing?, s: Float, rev: Int, first: FocusRequester, toTabs: FocusRequester?, onWatch: () -> Unit, onGuide: () -> Unit, onSearch: () -> Unit, onFollowing: (() -> Unit)?) {
    rev.hashCode()     // read: a refresh (the program found, its picture) redraws it
    Box(Modifier.requiredWidth((960 * s).dp).height((290 * s).dp)) {
        if (a != null && a.art.isNotEmpty()) {
            Picture(a.art, Modifier.fillMaxSize(), 1280, 720)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.1f to LocalTheme.current.bg, 0.6f to LocalTheme.current.bg.copy(alpha = 0.55f), 1f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to LocalTheme.current.bg)))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = (MARGIN * s).dp, end = (MARGIN * s).dp, bottom = (8 * s).dp)) {
            if (a != null) Row(verticalAlignment = Alignment.CenterVertically) {
                LivePill(s, Modifier)
                Spacer(Modifier.width((8 * s).dp))
                if (a.logo.isNotEmpty()) { Logo(a.logo, Modifier.size((30 * s).dp, (16 * s).dp)); Spacer(Modifier.width((8 * s).dp)) }
                RawText(channelLine(a), color = LocalTheme.current.ink.copy(alpha = 0.9f), fontSize = (10.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.country.isNotEmpty()) { Spacer(Modifier.width((6 * s).dp)); CountryTag(a.country, s) }
            }
            Spacer(Modifier.height((6 * s).dp))
            RawText(when { a == null -> Lang.tr("Live TV"); a.title.isNotEmpty() -> a.title; else -> a.channelName }, color = LocalTheme.current.ink, fontSize = (26 * s).sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width((640 * s).dp))
            if (a != null && a.end > a.start) {
                Spacer(Modifier.height((5 * s).dp))
                RawText(LiveHome.time(a.start) + " – " + LiveHome.time(a.end), color = LocalTheme.current.text2, fontSize = (10.5f * s).sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height((6 * s).dp))
                Progress(a, s, Modifier.width((180 * s).dp), LocalAccent.current)
            }
            Spacer(Modifier.height((12 * s).dp))
            Row(horizontalArrangement = dsGap(s)) {
                DsButton("Watch", s, Modifier.nav(up = toTabs).focusRequester(first), primary = true, onClick = onWatch)
                DsButton("TV guide", s, Modifier.nav(up = toTabs), onClick = onGuide)
                DsButton("Search", s, Modifier.nav(up = toTabs), onClick = onSearch)
                if (onFollowing != null) DsButton("Following", s, Modifier.nav(up = toTabs), onClick = onFollowing)
            }
        }
    }
}

/** The channel's resolution (Live TV › Settings › Channels › Resolution badges): 4K and 2K gold, FHD white, the rest dark. */
@Composable
internal fun ResBadge(t: String, s: Float, modifier: Modifier) {
    val (bg, fg) = when (t) {
        "4K", "2K" -> Color(0xFFE8B84A) to Color(0xFF1C1C1E)
        "FHD" -> Color(0xFFF5F5F7) to Color(0xFF1C1C1E)
        else -> Color(0xD91C1C1E) to Color(0xFFF5F5F7)
    }
    Text(t, color = fg, fontSize = (6.5f * s).sp, fontWeight = FontWeight.Bold,
        modifier = modifier.clip(RoundedCornerShape((3 * s).dp)).background(bg).padding(horizontal = (4 * s).dp, vertical = (1 * s).dp))
}

/**
 * A program card, as the home page's Continue Watching: the picture (else the channel's logo), darker at the bottom
 * with the channel's logo there, LIVE top left and the red progress along the bottom; under it, the title and the
 * channel or the time.
 */
@Composable
internal fun ProgramCard(a: LiveHome.Airing, s: Float, rev: Int, now: Boolean, modifier: Modifier,
    /** Hold OK (the Sport page: watch, remind, record). */
    onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    rev.hashCode()
    var focused by remember { mutableStateOf(false) }
    var logoFailed by remember(a.logo) { mutableStateOf(false) }
    Column(Modifier.width((168 * s).dp).scrollInside().onFocusChanged { focused = it.hasFocus }) {
        Focusable(modifier.fillMaxWidth().height((94.5f * s).dp), (Ds.R_CARD * s).dp, onLong = onLong, onClick = onClick) { _ ->
            val m = matchOf(a)
            val picture = m == null && a.art.isNotEmpty()
            if (m != null) MatchArt(m, s, Modifier.fillMaxSize(), a.onNow(System.currentTimeMillis()))
            else if (picture) Picture(a.art, Modifier.fillMaxSize())
            // No picture: the channel's logo, or its name when there's none (or it won't load: a blank card before).
            else if (a.logo.isNotEmpty() && !logoFailed) Logo(a.logo, Modifier.fillMaxSize().padding(horizontal = (34 * s).dp, vertical = (20 * s).dp)) { logoFailed = true }
            else RawText(a.channelName, color = Color.White.copy(alpha = 0.75f), fontSize = (12 * s).sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, modifier = Modifier.align(Alignment.Center).padding((10 * s).dp))
            // A match's picture has its own LIVE and score in its pill, its league at the top left.
            if (m == null) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
            // LIVE only while it's on: a live broadcast still to come read as on now ("Starting soon" was all LIVE).
            if (a.live && m == null && a.onNow(System.currentTimeMillis())) Text("LIVE", color = Color.White, fontSize = (6.5f * s).sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding((6 * s).dp).clip(RoundedCornerShape((3 * s).dp)).background(CW_RED)
                    .padding(horizontal = (4 * s).dp, vertical = (1 * s).dp))
            if (picture && a.logo.isNotEmpty()) Logo(a.logo, Modifier.align(Alignment.BottomStart)
                .padding(start = (8 * s).dp, bottom = (9 * s).dp).size(width = (52 * s).dp, height = (20 * s).dp), Alignment.BottomStart)
            if (a.badge.isNotEmpty()) ResBadge(a.badge, s, Modifier.align(Alignment.TopEnd).padding((6 * s).dp))
            // A reminder or a recording already set for it (OK on a Starting soon card sets or cancels one).
            if (!a.live && (a.remind || a.record)) Text(Lang.tr(if (a.record) "Recording" else "Reminder set"), color = Color.White, fontSize = (6.5f * s).sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(if (m != null) Alignment.BottomStart else Alignment.TopStart).padding((6 * s).dp).clip(RoundedCornerShape((3 * s).dp)).background(LocalAccent.current)
                    .padding(horizontal = (4 * s).dp, vertical = (1 * s).dp))
            if (now && a.end > a.start) {
                val k = ((System.currentTimeMillis() - a.start).toFloat() / (a.end - a.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                val accent = CW_RED
                Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((2.5f * s).dp)) {
                    drawRect(Color.White.copy(alpha = 0.25f))
                    drawRect(accent, size = Size(size.width * k, size.height))
                }
            }
        }
        Spacer(Modifier.height((8 * s).dp))
        Text(a.title.ifEmpty { a.channelName }, color = LocalTheme.current.ink.copy(alpha = if (focused) 0.95f else 0.75f), fontSize = (10 * s).sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (now) channelLine(a) else "${LiveHome.time(a.start)} · ${LiveHome.until(a.start - System.currentTimeMillis())} · ${a.channelName}",
                // The theme's secondary grey: the fixed light one was all but white on a light page.
                color = Text2, fontSize = (8.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (a.country.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(a.country, s) }
        }
    }
}

/** The match pictures' boards read again: every card asks for its match afresh. */
internal object MatchArtRev {
    val value = androidx.compose.runtime.mutableIntStateOf(0)
}

/** A listing's match (Match cards on), found now for its title and time (the boards read in the background), or null. */
@Composable
internal fun matchOf(a: LiveHome.Airing): com.glasslauncher.tv.live.LiveMatchCards.Match? {
    val ctx = LocalContext.current
    val on = (ctx.applicationContext as GlassApp).settings.matchCards
    val ver = MatchArtRev.value.intValue
    LaunchedEffect(on) { if (on) com.glasslauncher.tv.live.LiveMatchArt.keepFresh(ctx) { MatchArtRev.value.intValue++ } }
    if (!on) return null
    return remember(a.title, a.start, a.match, ver) {
        (com.glasslauncher.tv.live.LiveMatchCards.find(a.title, a.start) ?: a.match)?.takeIf { it.drawable() }
    }
}

/** A match's card: split on a slant in its teams' colours (home at the left), each crest on its half. */
@Composable
private fun MatchArt(m: com.glasslauncher.tv.live.LiveMatchCards.Match, s: Float, modifier: Modifier,
    /** The listing is on now: only then its pill may give the score (never on a replay to come or a catch-up). */
    onNow: Boolean = false) {
    // The match's picture (LiveMatchArt: the league at the top left, the score's pill), the same as Live TV's guide draws;
    // the teams' colours and crests drawn here while its crests load.
    val ctx = LocalContext.current
    var loaded by remember { mutableIntStateOf(0) }
    val ver = MatchArtRev.value.intValue
    val pic = remember(m, com.glasslauncher.tv.live.LiveMatchArt.pill(m, onNow), m.leagueLogo, loaded, ver) {
        com.glasslauncher.tv.live.LiveMatchArt.of(ctx, m, onNow) { onMain { loaded++ } }
    }
    if (pic != null) {
        androidx.compose.foundation.Image(remember(pic) { pic.asImageBitmap() }, m.homeName + " v " + m.awayName, contentScale = ContentScale.Crop, modifier = modifier)
        return
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Color(m.homeColor))
            val away = Path().apply { moveTo(w * 0.57f, 0f); lineTo(w, 0f); lineTo(w, h); lineTo(w * 0.43f, h); close() }
            drawPath(away, Color(m.awayColor))
            drawRect(Color.Black.copy(alpha = 0.15f))      // a touch darker, so the badges and the pill stay clear
        }
        Crest(m.homeLogo, Modifier.align(BiasAlignment(-0.5f, -0.12f)).size((42 * s).dp))
        Crest(m.awayLogo, Modifier.align(BiasAlignment(0.5f, -0.12f)).size((42 * s).dp))
    }
}

@Composable
private fun Crest(url: String, modifier: Modifier) {
    val ctx = LocalContext.current
    val req = remember(url) { ImageRequest.Builder(ctx).data(url).size(200, 200).build() }
    AsyncImage(req, null, contentScale = ContentScale.Fit, modifier = modifier)
}

/** A row of what's coming up: the day and the time, the match and its competition, the channel; LIVE or the bell. */
@Composable
private fun EventRowView(a: LiveHome.Airing, s: Float, rev: Int, actions: Boolean, toggle: (LiveHome.Airing, Boolean) -> Unit, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    rev.hashCode()     // a reminder or a recording set: the bell and the dot redraw
    val now = System.currentTimeMillis()
    val on = a.start <= now
    val ahead = actions && a.start > now
    Row(Modifier.fillMaxWidth().height((50 * s).dp), horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
        Focusable(Modifier.weight(1f).fillMaxHeight().then(modifier), (14 * s).dp, onClick = onOpen, look = Look.ROW) { _ ->
            Row(Modifier.fillMaxSize().padding(horizontal = (18 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width((96 * s).dp)) {
                    Text(LiveHome.day(a.start, now).uppercase(), color = LocalTheme.current.ink.copy(alpha = 0.6f), fontSize = (8 * s).sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = (0.8f * s).sp, maxLines = 1)
                    Text(LiveHome.time(a.start), color = LocalTheme.current.ink, fontSize = (12 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Box(Modifier.padding(vertical = (12 * s).dp).width(0.6.dp).fillMaxHeight().background(LocalTheme.current.ink.copy(alpha = 0.16f)))
                Spacer(Modifier.width((16 * s).dp))
                Column(Modifier.weight(1f)) {
                    Text(a.teams.ifEmpty { a.title }, color = LocalTheme.current.ink, fontSize = (12 * s).sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (a.sub.isNotEmpty()) RawText(a.sub, color = LocalTheme.current.text2, fontSize = (9 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (a.logo.isNotEmpty()) { Logo(a.logo, Modifier.size((34 * s).dp, (16 * s).dp)); Spacer(Modifier.width((8 * s).dp)) }
                Row(Modifier.width((130 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    RawText(a.channelName, color = LocalTheme.current.ink.copy(alpha = 0.8f), fontSize = (10 * s).sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (a.country.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(a.country, s) }
                }
                if (on) {
                    LivePill(s)
                    if (a.score.isNotEmpty()) { Spacer(Modifier.width((8 * s).dp)); Text(a.score, color = LocalTheme.current.ink, fontSize = (11 * s).sp, fontWeight = FontWeight.SemiBold) }
                } else if (!ahead && (a.remind || a.record)) {
                    val glyphInk = LocalTheme.current.ink
                    Canvas(Modifier.size((14 * s).dp)) { liveGlyph(if (a.record) "recordOn" else "bell", if (a.record) LIVE_RED else glyphInk) }
                }
            }
        }
        if (ahead) {
            RoundAction(if (a.remind) "bell" else "bellOff", a.remind, s) { toggle(a, true) }
            RoundAction("record", a.record, s) { toggle(a, false) }
        }
    }
}

/** Remind or Record beside a row: filled when set, the white plate when selected. */
@Composable
private fun RoundAction(glyph: String, on: Boolean, s: Float, onClick: () -> Unit) {
    Focusable(Modifier.size((50 * s).dp), (25 * s).dp, onClick = onClick, grow = 1.08f, look = Look.PLATE) { f ->
        val rec = glyph == "record" && on
        val c = if (rec) LIVE_RED else lerp(if (on) LocalTheme.current.ink else LocalTheme.current.ink.copy(alpha = 0.7f), LocalTheme.current.selInk, f)
        Canvas(Modifier.align(Alignment.Center).size((18 * s).dp)) { liveGlyph(if (rec) "recordOn" else glyph, c) }
    }
}

@Composable
private fun LivePill(s: Float, modifier: Modifier = Modifier) {
    Text("LIVE", color = Color.White, fontSize = (8 * s).sp, fontWeight = FontWeight.Bold, letterSpacing = (0.8f * s).sp,
        modifier = modifier.clip(RoundedCornerShape((4 * s).dp)).background(LocalAccent.current).padding(horizontal = (6 * s).dp, vertical = (2.5f * s).dp))
}

@Composable
private fun Progress(a: LiveHome.Airing, s: Float, modifier: Modifier, color: Color = Color.White) {
    val k = ((System.currentTimeMillis() - a.start).toFloat() / (a.end - a.start).coerceAtLeast(1)).coerceIn(0f, 1f)
    Canvas(modifier.height((3 * s).dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(Color.White.copy(alpha = 0.25f), cornerRadius = r)
        drawRoundRect(color, size = Size(size.width * k, size.height), cornerRadius = r)
    }
}

@Composable
private fun Picture(url: String, modifier: Modifier, w: Int = 640, h: Int = 360) {
    val ctx = LocalContext.current
    val req = remember(url) { ImageRequest.Builder(ctx).data(url).size(w, h).build() }
    AsyncImage(req, null, contentScale = ContentScale.Crop, modifier = modifier)
}

@Composable
private fun Logo(url: String, modifier: Modifier, alignment: Alignment = Alignment.Center, onError: () -> Unit = {}) {
    val ctx = LocalContext.current
    val req = remember(url) { ImageRequest.Builder(ctx).data(url).size(256, 128).build() }
    AsyncImage(req, null, contentScale = ContentScale.Fit, alignment = alignment, modifier = modifier, onError = { onError() })
}

/** The focus put on it as soon as it's there; whether it was within [tries] (40 ms each). */
internal suspend fun focusFirst(req: FocusRequester, tries: Int = 25): Boolean {
    repeat(tries) {
        delay(40)
        if (runCatching { req.requestFocus() }.getOrDefault(false)) return true
    }
    return false
}

private fun channelLine(a: LiveHome.Airing) = (if (a.number > 0) "${a.number}  ·  " else "") + a.channelName

private fun open(ctx: Context, i: Intent) {
    try { ctx.startActivity(i) } catch (e: Exception) { toast(ctx, "Live TV couldn't open") }
}

/** Thin line glyphs, as the menu's. */
internal fun DrawScope.liveGlyph(kind: String, c: Color) {
    val w = size.width
    val st = Stroke(w * 0.09f, cap = StrokeCap.Round)
    when (kind) {
        "guide" -> {
            drawRoundRect(c, Offset(w * 0.06f, w * 0.14f), Size(w * 0.88f, w * 0.72f), CornerRadius(w * 0.12f), style = st)
            for (y in listOf(0.38f, 0.62f)) drawLine(c, Offset(w * 0.06f, w * y), Offset(w * 0.94f, w * y), w * 0.07f)
            drawLine(c, Offset(w * 0.36f, w * 0.14f), Offset(w * 0.36f, w * 0.86f), w * 0.07f)
        }
        "search" -> {
            drawCircle(c, w * 0.28f, Offset(w * 0.42f, w * 0.42f), style = st)
            drawLine(c, Offset(w * 0.63f, w * 0.63f), Offset(w * 0.88f, w * 0.88f), w * 0.1f, StrokeCap.Round)
        }
        "star" -> {
            val p = Path()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) w * 0.44f else w * 0.19f
                val a = Math.toRadians(-90.0 + i * 36.0)
                val x = (w / 2 + r * Math.cos(a)).toFloat(); val y = (w * 0.53f + r * Math.sin(a)).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            drawPath(p, c, style = Stroke(w * 0.08f, join = StrokeJoin.Round))
        }
        "bell", "bellOff" -> {
            val p = Path().apply {
                moveTo(w * 0.2f, w * 0.72f); lineTo(w * 0.8f, w * 0.72f)
                lineTo(w * 0.72f, w * 0.6f); lineTo(w * 0.72f, w * 0.42f)
                cubicTo(w * 0.72f, w * 0.2f, w * 0.28f, w * 0.2f, w * 0.28f, w * 0.42f)
                lineTo(w * 0.28f, w * 0.6f); close()
            }
            if (kind == "bell") drawPath(p, c) else drawPath(p, c, style = st)
            drawLine(c, Offset(w * 0.42f, w * 0.86f), Offset(w * 0.58f, w * 0.86f), w * 0.09f, StrokeCap.Round)
        }
        "record" -> drawCircle(c, w * 0.34f, Offset(w / 2, w / 2), style = st)
        "recordOn" -> drawCircle(c, w * 0.36f, Offset(w / 2, w / 2))
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
/** Scrolled only as far as it takes to show the selected item (the Sport page's column of sports). */
internal object NearestScroll : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= 0f && end <= containerSize -> 0f
            offset < 0f || size > containerSize -> offset
            else -> end - containerSize
        }
    }
}

private object RowPivot : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // The selected row at a third of the page (the first rows simply stay where they are).
        val target = containerSize * 0.32f
        val d = if (size > containerSize) offset else offset - target
        return if (kotlin.math.abs(d) < 24f) 0f else d
    }
}


// MARK: - Today (Home › Today: the day on one page)

/**
 * Today: the weather, your matches today, new episodes (Up Next's and the shows you follow), recordings finished since
 * yesterday and what's set for today. Read again every minute while it shows; a section with nothing goes.
 */
@Composable
fun TodayScreen(app: GlassApp, active: Boolean, onTitle: (com.glasslauncher.tv.data.HeroItem) -> Unit, onClose: () -> Unit) {
    val s = LocalScale.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<LiveHome.Today?>(null) }
    var rev by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    val weather by app.weather.now.collectAsState()
    val days by app.weather.days.collectAsState()
    val cw by app.cw.items.collectAsState()
    val episodes = cw.filter { it.upNext }.take(6)
    BackHandler(enabled = active) { onClose() }
    LaunchedEffect(reload) {
        while (true) {
            data = withContext(Dispatchers.IO) { timed("Today page") { runCatching { LiveHome.today(app) }.getOrDefault(LiveHome.Today()) } }
            rev++
            delay(60_000)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val watching = LiveHome.watchScores(app) { reload++ }
        onDispose { LiveHome.stopScores(app, watching) }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(data != null, active) { if (active) focusFirst(first) }
    val toggle: (LiveHome.Airing, Boolean) -> Unit = { a, remind ->
        scope.launch { toast(ctx, withContext(Dispatchers.IO) { LiveHome.toggle(app, a, remind) }); reload++ }
    }
    val watch: (LiveHome.Airing) -> Unit = { open(ctx, LiveHome.open(ctx, it.channel, false)) }
    val shown = rev
    val now = System.currentTimeMillis()
    val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val greeting = when { hour < 5 -> "Good night"; hour < 12 -> "Good morning"; hour < 18 -> "Good afternoon"; else -> "Good evening" }
    val date = java.text.SimpleDateFormat("EEEE d MMMM", Lang.locale()).format(java.util.Date(now))
    val f = app.settings.weatherF
    fun deg(c: Double) = if (c.isNaN()) "–" else ((if (f) c * 9 / 5 + 32 else c).roundToInt().toString() + "°")
    val w = weather
    val today = days.firstOrNull()
    val weatherLine = if (w == null) "" else buildString {
        append(w.temp(f))
        if (today != null) {
            append("  ·  ").append(Lang.weather(today.condition)).append("  ·  ").append(deg(today.hiC)).append(" / ").append(deg(today.loC))
            if (today.rain >= 0) append("  ·  ").append(Lang.tr("Rain ${today.rain}%"))
        }
        if (w.city.isNotBlank()) append("  ·  ").append(w.city)
    }
    var firstGiven = false
    fun firstMod(): Modifier = if (firstGiven) Modifier else { firstGiven = true; Modifier.focusRequester(first) }
    LivePage(s) {
        item(key = "header") {
            Column(Modifier.padding(bottom = (6 * s).dp)) {
                Text(greeting, color = LocalTheme.current.ink, fontSize = (26 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.height((4 * s).dp))
                RawText(date + if (weatherLine.isEmpty()) "" else "  ·  $weatherLine", color = LocalTheme.current.ink.copy(alpha = 0.6f), fontSize = (11 * s).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val d = data
        if (d == null) { hint("Getting your day…", s); return@LivePage }
        if (d.matches.isNotEmpty()) {
            section("Your matches today", s)
            d.matches.forEach { a -> item(key = "m:" + a.key()) { EventRowView(a, s, shown, true, toggle, firstMod()) { watch(a) } } }
        }
        if (episodes.isNotEmpty() || d.shows.isNotEmpty()) {
            section("New episodes", s)
            episodes.forEach { e ->
                item(key = "e:" + e.key) {
                    TodayRow(s, "UP NEXT", e.sub, e.name, e.platform, firstMod()) { onTitle(e) }
                }
            }
            d.shows.forEach { a -> item(key = "sh:" + a.key()) { EventRowView(a, s, shown, true, toggle, firstMod()) { watch(a) } } }
        }
        if (d.recordings.isNotEmpty()) {
            section("Finished recordings", s)
            d.recordings.forEach { a ->
                item(key = "r:" + a.recording) {
                    TodayRow(s, LiveHome.day(a.end, now).uppercase(), LiveHome.time(a.start), a.title, channelLine(a), firstMod(), a.country) {
                        open(ctx, LiveHome.openRecording(ctx, a.recording))
                    }
                }
            }
        }
        if (d.set.isNotEmpty()) {
            section("Set for today", s)
            d.set.forEach { a -> item(key = "set:" + a.key() + a.record) { EventRowView(a, s, shown, true, toggle, firstMod()) { watch(a) } } }
        }
        if (d.matches.isEmpty() && d.shows.isEmpty() && episodes.isEmpty() && d.recordings.isEmpty() && d.set.isEmpty()) {
            item(key = "empty") {
                EmptyCardView("Nothing planned for today",
                    "Follow your teams and shows, set reminders or recordings in Live TV, and they show here.", s,
                    Modifier.fillMaxWidth().height((120 * s).dp).then(firstMod())) { onClose() }
            }
        }
    }
}

/** A plain row of Today's: a small label over a line at the left, the title, and where at the right. */
@Composable
private fun TodayRow(s: Float, label: String, line: String, title: String, where: String, modifier: Modifier, country: String = "", onClick: () -> Unit) {
    Focusable(Modifier.fillMaxWidth().height((50 * s).dp).then(modifier), (14 * s).dp, onClick = onClick, look = Look.ROW) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = (18 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width((96 * s).dp)) {
                Text(label, color = LocalTheme.current.ink.copy(alpha = 0.6f), fontSize = (8 * s).sp, fontWeight = FontWeight.SemiBold,
                    letterSpacing = (0.8f * s).sp, maxLines = 1)
                RawText(line, color = LocalTheme.current.ink, fontSize = (12 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Box(Modifier.padding(vertical = (12 * s).dp).width(0.6.dp).fillMaxHeight().background(LocalTheme.current.ink.copy(alpha = 0.16f)))
            Spacer(Modifier.width((16 * s).dp))
            RawText(title, color = LocalTheme.current.ink, fontSize = (12 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(Modifier.width((170 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                RawText(where, color = LocalTheme.current.ink.copy(alpha = 0.8f), fontSize = (10 * s).sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (country.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(country, s) }
            }
        }
    }
}


// ── News (its tab: Settings › Look & motion › News tab) ──

/**
 * The News page: the top story large (its picture, headline and story, Read, and Watch on your news channel), what's
 * on now on your Live TV news channels, then a row of headlines for each section (Top stories, World, UK…), from the
 * source chosen in Settings (BBC News, The Guardian).
 * OK on a headline reads it; on a channel, watches it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NewsScreen(app: GlassApp, downAsk: Int = 0, toTabs: FocusRequester? = null, onClose: () -> Unit) {
    val s = LocalScale.current
    val t = LocalTheme.current
    val ctx = LocalContext.current
    var channels by remember { mutableStateOf(LiveMemory.news) }
    // Where the headlines come from (Settings › Look & motion › News source).
    val src = com.glasslauncher.tv.data.NewsFeed.source(app.settings.newsSource)
    var rows by remember(src.key) { mutableStateOf(NewsMemory.rows.takeIf { NewsMemory.source == src.key }) }
    var rev by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf<com.glasslauncher.tv.data.NewsFeed.Story?>(null) }
    val first = remember { FocusRequester() }
    val readFocus = remember { FocusRequester() }
    // Back from a story: the focus returns to the card it was opened from ("hero": the big card's Read).
    val backTo = remember { FocusRequester() }
    var backKey by remember { mutableStateOf<String?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val newsScope = rememberCoroutineScope()
    BackHandler(enabled = reading == null) { onClose() }
    BackHandler(enabled = reading != null) { reading = null }
    LaunchedEffect(Unit) {
        while (true) {
            val l = withContext(Dispatchers.IO) { runCatching { timed("News channels") { LiveHome.newsNow(app, 30) } }.getOrDefault(emptyList()) }
            channels = l; LiveMemory.news = l; rev++
            repeat(3) {
                delay(2_500)
                if (withContext(Dispatchers.IO) { runCatching { LiveHome.fillArt(app, l) }.getOrDefault(false) }) rev++
            }
            delay(52_500)
        }
    }
    LaunchedEffect(src.key) {
        while (true) {
            val r = withContext(Dispatchers.IO) {
                src.rows.map { (name, url) -> name to com.glasslauncher.tv.data.NewsFeed.row(app.http, url, src.name) }
            }.filter { it.second.isNotEmpty() }
            rows = r; NewsMemory.rows = r; NewsMemory.source = src.key
            delay(10 * 60_000L)
        }
    }
    // The channel the big card watches: BBC News when you have it (its headlines are BBC's), else your first news channel.
    val bbc = channels.firstOrNull { com.glasslauncher.tv.live.LiveNews.key(it.channelName) == "bbc news" } ?: channels.firstOrNull()
    val watch: (LiveHome.Airing) -> Unit = { open(ctx, LiveHome.open(ctx, it.channel, false)) }
    val askedBefore = remember { downAsk }
    LaunchedEffect(downAsk) { if (downAsk > askedBefore) runCatching { first.requestFocus() } }
    LaunchedEffect(rows != null || channels.isNotEmpty()) { if (!TabHandoff.holding(Screen.News)) focusFirst(first) }
    LaunchedEffect(reading) {
        if (reading != null) focusFirst(readFocus)
        else if (backKey == "hero") focusFirst(first)
        else if (backKey != null) focusFirst(backTo)
    }

    val hero = rows?.firstOrNull()?.second?.firstOrNull()
    Box(Modifier.fillMaxSize()) {
        val rowScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides RowPivot, LocalRowScroll provides rowScroll) {
            // Under a story the page isn't there at all (nothing in it can take the focus); its place in the list is kept.
            if (reading == null) LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = (MARGIN * s).dp, end = (MARGIN * s).dp, top = (34 * s).dp, bottom = (60 * s).dp),
                verticalArrangement = Arrangement.spacedBy((14 * s).dp),
            ) {
                item(key = "title") {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("News", color = t.ink, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width((12 * s).dp))
                        Text(Lang.tr("Headlines from") + " " + src.name + ", " + Lang.tr("and your news channels"), color = t.text2, fontSize = (9.5f * s).sp, modifier = Modifier.padding(bottom = (4 * s).dp))
                    }
                }
                if (hero != null) item(key = "hero") { Box(Modifier.onFocusChanged { if (it.hasFocus) newsScope.launch { delay(300); listState.animateScrollToItem(0) } }) { NewsHero(hero, bbc, s, Modifier.focusRequester(first).nav(up = toTabs), toTabs, { backKey = "hero"; reading = hero }, watch) } }
                else if (rows == null) item(key = "wait") { NewsHint("Getting the headlines…", s) }
                else item(key = "none") { NewsHint(src.name + Lang.tr(" couldn't be reached. Check the TV's internet connection."), s) }
                if (channels.isNotEmpty()) item(key = "channels") {
                    Column {
                        NewsRowTitle("On now", channels.size, s)
                        NewsRow(s) {
                            items(channels.size, key = { "ch:" + channels[it].channel }) { i ->
                                val a = channels[i]
                                ProgramCard(a, s, rev, true, if (i == 0 && hero == null) Modifier.focusRequester(first).nav(up = toTabs) else Modifier) { watch(a) }
                            }
                        }
                    }
                }
                rows.orEmpty().forEachIndexed { r, (name, list) ->
                    // The top story is the big card: its row starts after it.
                    val l = if (r == 0) list.drop(1) else list
                    if (l.isNotEmpty()) item(key = "row:$name") {
                        Column {
                            NewsRowTitle(name, l.size, s)
                            NewsRow(s) {
                                items(l.size, key = { l[it].link.ifEmpty { l[it].title } }) { i ->
                                    val st = l[i]
                                    val k = name + "|" + st.link.ifEmpty { st.title }
                                    ProgramCard(remember(st) { storyCard(st) }, s, rev, true, if (k == backKey) Modifier.focusRequester(backTo) else Modifier) { backKey = k; reading = st }
                                }
                            }
                        }
                    }
                }
            }
        }
        reading?.let { NewsReader(it, bbc, s, readFocus, { reading = null }, watch) }
    }
}

/** What the News page read last, shown at once the next time it opens. */
/** A row of cards or chips across the News page, the selected one kept in view as everywhere in Live TV. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NewsRow(s: Float, content: LazyListScope.() -> Unit) {
    val rowScroll = LocalRowScroll.current
    val body = @Composable {
        PrimeRow(Modifier.fillMaxWidth().stopAtRowEnd(), horizontalArrangement = Arrangement.spacedBy((12 * s).dp),
            contentPadding = PaddingValues(vertical = (6 * s).dp, horizontal = (4 * s).dp), content = content)
    }
    if (rowScroll != null) CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowScroll) { body() } else body()
}

@Composable
private fun NewsHint(text: String, s: Float) {
    Text(text, color = LocalTheme.current.text2, fontSize = (11 * s).sp, modifier = Modifier.padding(top = (10 * s).dp))
}

internal object NewsMemory {
    var rows: List<Pair<String, List<com.glasslauncher.tv.data.NewsFeed.Story>>>? = null
    var source = ""
}

@Composable
private fun NewsRowTitle(name: String, count: Int, s: Float) {
    val t = LocalTheme.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        RawText(Lang.tr(name), color = t.ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width((8 * s).dp))
        RawText(count.toString(), color = t.ink.copy(alpha = 0.5f), fontSize = (12 * s).sp, fontWeight = FontWeight.Medium)
    }
    Spacer(Modifier.height((6 * s).dp))
}

/** A headline as a Live TV card: its picture, the headline, then "BBC News · 25 min ago" where a channel's name goes. */
private fun storyCard(st: com.glasslauncher.tv.data.NewsFeed.Story) = LiveHome.Airing().apply {
    title = st.title
    art = st.picture
    channelName = listOf(st.source, com.glasslauncher.tv.data.NewsFeed.ago(st.time, System.currentTimeMillis())).filter { it.isNotEmpty() }.joinToString("  ·  ")
}

/** The top story, large: the picture at the left; TOP STORY, the headline, its story, the time, and Read and Watch. */
@Composable
private fun NewsHero(st: com.glasslauncher.tv.data.NewsFeed.Story, channel: LiveHome.Airing?, s: Float, readMod: Modifier, toTabs: FocusRequester?, onRead: () -> Unit, watch: (LiveHome.Airing) -> Unit) {
    val t = LocalTheme.current
    // Room for three lines of headline over its buttons, more with a larger text size (textGrow): they were cut off.
    Row(Modifier.fillMaxWidth().height((236 * s * textGrow()).dp).clip(RoundedCornerShape((18 * s).dp)).background(t.ink.copy(alpha = 0.07f))) {
        Box(Modifier.weight(1.1f).fillMaxHeight().background(CW_CARD)) {
            if (st.picture.isNotEmpty()) Picture(st.picture, Modifier.fillMaxSize(), 960, 540)
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = (22 * s).dp, vertical = (18 * s).dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("TOP STORY", color = LocalAccent.current, fontSize = (8.5f * s).sp, fontWeight = FontWeight.Bold, letterSpacing = (1.2f * s).sp)
                Spacer(Modifier.width((10 * s).dp))
                RawText(st.source + "  ·  " + com.glasslauncher.tv.data.NewsFeed.ago(st.time, System.currentTimeMillis()), color = t.text2, fontSize = (9 * s).sp)
            }
            Spacer(Modifier.height((8 * s).dp))
            RawText(st.title, color = t.ink, fontSize = (19 * s).sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = (22 * s).sp)
            if (st.summary.isNotEmpty()) {
                Spacer(Modifier.height((6 * s).dp))
                RawText(st.summary, color = t.text2, fontSize = (9.5f * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = (13 * s).sp)
            }
            Spacer(Modifier.height((14 * s).dp))
            Row(horizontalArrangement = dsGap(s)) {
                DsButton("Read", s, readMod, primary = true, onClick = onRead)
                if (channel != null) DsButton("Watch " + channel.channelName, s, Modifier.nav(up = toTabs)) { watch(channel) }
            }
        }
    }
}

/** A headline opened: its picture large, the headline, its story and when; Back, or watch the news channel. */
@Composable
private fun NewsReader(st: com.glasslauncher.tv.data.NewsFeed.Story, channel: LiveHome.Airing?, s: Float, focus: FocusRequester, onBack: () -> Unit, watch: (LiveHome.Airing) -> Unit) {
    val t = LocalTheme.current
    Row(Modifier.fillMaxSize().padding(start = (MARGIN * s).dp, end = (MARGIN * s).dp, top = (34 * s).dp, bottom = (40 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1.2f).aspectRatio(16f / 9f).clip(RoundedCornerShape((18 * s).dp)).background(CW_CARD)) {
            if (st.picture.isNotEmpty()) Picture(st.picture, Modifier.fillMaxSize(), 1280, 720)
        }
        Spacer(Modifier.width((28 * s).dp))
        Column(Modifier.weight(1f)) {
            RawText(st.source + "  ·  " + com.glasslauncher.tv.data.NewsFeed.ago(st.time, System.currentTimeMillis()), color = t.text2, fontSize = (10 * s).sp)
            Spacer(Modifier.height((10 * s).dp))
            RawText(st.title, color = t.ink, fontSize = (22 * s).sp, fontWeight = FontWeight.Bold, lineHeight = (26 * s).sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
            if (st.summary.isNotEmpty()) {
                Spacer(Modifier.height((12 * s).dp))
                RawText(st.summary, color = t.ink.copy(alpha = 0.85f), fontSize = (12 * s).sp, lineHeight = (17 * s).sp)
            }
            Spacer(Modifier.height((20 * s).dp))
            Row(horizontalArrangement = dsGap(s)) {
                DsButton("Back", s, Modifier.focusRequester(focus), primary = true, onClick = onBack)
                if (channel != null) DsButton("Watch " + channel.channelName, s) { watch(channel) }
            }
        }
    }
}
