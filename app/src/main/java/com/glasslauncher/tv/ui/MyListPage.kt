package com.glasslauncher.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.ListFilter
import com.glasslauncher.tv.data.Moods
import com.glasslauncher.tv.data.MyList
import com.glasslauncher.tv.data.NextUp
import com.glasslauncher.tv.data.NextWhy
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.VodCards
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the tabs' bar over My List goes by: [deep], on its shelves (the bar is away); [dark], over a title's picture. */
internal object MyListHere {
    val deep = mutableStateOf(false)
    val dark = mutableStateOf(false)
    /** What's on the channels and recorded, as last looked up: the page opens with it. */
    var shows = Shows()
}

/** By a title's name: its next showing, its recording. */
internal class Shows(val on: Map<String, LiveHome.Airing> = emptyMap(), val recorded: Map<String, LiveHome.Airing> = emptyMap())

/** Test only (am start --es list_test next|empty|off): a made-up Up next over your own titles, or nothing in the list. Nothing is changed. */
internal object ListTest { val now = mutableStateOf("off") }

/** One of the lists My List is made of. */
private class Place(val key: String, val label: String, val items: List<HeroItem>, val status: String = "")

private const val AHEAD = 24 * 3600_000L
/** A shelf shows this many, then See all. */
private const val SHELF = 20
private const val COLS = 6
/** The bar's foot, ×scale, and where what's under it starts. */
private const val BAR_TOP = 20f
private const val BAR_H = 35f
private const val UNDER = 73f

/**
 * My List, as the Apple TV app has its own: it opens on what's next in it ([Stage]: new episodes, what's on, what's in progress…), the selected
 * title's picture over the whole screen; under that its shelves, films and series, with the bar that filters, sorts and picks one for you.
 * OK opens the title, holding it shows its menu (CardMenu). Back climbs: the bar, what's next, the tabs.
 */
@Composable
internal fun MyListPage(app: GlassApp, active: Boolean, downAsk: Int, toTabs: FocusRequester?, onBrowse: () -> Unit, onSearch: () -> Unit, onTitle: (HeroItem) -> Unit, onClose: () -> Unit) {
    val s = LocalScale.current
    val ctx = LocalContext.current
    val st = app.settings
    val scope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    val test = ListTest.now.value

    // MARK: the lists
    val saved by app.library.saved.collectAsState()
    val nuvio by app.library.nuvioList.collectAsState(); val nuvioStatus by app.library.nuvioStatus.collectAsState()
    val stremio by app.library.stremioList.collectAsState(); val stremioStatus by app.library.stremioStatus.collectAsState()
    val trakt by app.library.watchlist.collectAsState(); val traktStatus by app.library.status.collectAsState()
    val simkl by app.library.simklList.collectAsState()
    val jellyfin by app.library.jellyfinList.collectAsState()
    /** Read once since the page opened: only then is an empty list empty. */
    var read by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { app.library.refreshNuvio(); app.library.refreshStremio(); app.library.refreshWatchlist(); app.library.refreshSimkl(); app.library.refreshJellyfin() }
        read = true
    }
    val places = buildList {
        if (st.libraryNuvio && app.library.nuvio.connected) add(Place("nuvio", "Nuvio", nuvio, nuvioStatus))
        if (st.libraryStremio && app.library.stremio.connected) add(Place("stremio", "Stremio", stremio, stremioStatus))
        if (st.libraryTrakt && app.cw.trakt.connected) add(Place("trakt", "Trakt", trakt, traktStatus))
        if (st.librarySimkl && app.cw.simkl.connected) add(Place("simkl", "Simkl", simkl))
        if (st.libraryJellyfin && app.cw.jellyfin.connected) add(Place("jellyfin", "Jellyfin", jellyfin))
        if (saved.isNotEmpty()) add(Place("tv", "This TV", saved))
    }
    val info by app.shelf.info.collectAsState()
    val joined = remember(places.map { it.key }, saved, nuvio, stremio, trakt, simkl, jellyfin, test) { if (test == "empty") emptyList() else MyList.joined(places.map { it.items }) }
    val all = remember(joined, info) { joined.map { app.shelf.filled(it) } }
    LaunchedEffect(joined) { if (joined.isNotEmpty()) { delay(1_200); runCatching { app.shelf.lookUp(joined.take(400)) } } }
    val status = places.firstOrNull { it.status.isNotBlank() }?.status.orEmpty()

    // MARK: what's next
    val going by app.cw.items.collectAsState()
    val counts by app.shelf.newEpisodes.collectAsState()
    val airing by app.shelf.airing.collectAsState()
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    val names = remember(all) { all.map { it.name }.filter { it.isNotBlank() }.toSet() }
    val shows by produceState(MyListHere.shows, names, active) {
        if (!active || names.isEmpty()) return@produceState
        while (true) {
            value = withContext(Dispatchers.IO) { Shows(runCatching { LiveHome.nextShowings(ctx, names, AHEAD) }.getOrDefault(emptyMap()), runCatching { LiveHome.recordedOf(ctx, names) }.getOrDefault(emptyMap())) }
            MyListHere.shows = value
            delay(5 * 60_000L)
        }
    }
    val goingBy = remember(going) { going.associateBy { it.key } }
    val started = remember(going) { going.filter { it.upNext || it.progress > 0f }.map { it.key }.toSet() + app.cw.finishedKeys() }
    val fresh = remember(all, goingBy, counts, airing, shows, now, test) {
        MyList.upNext(all, goingBy, counts, airing.associateBy { it.item.key }, app.cw::finishedAt, shows.on, shows.recorded, now).let { if (test == "next") pretend(it, now) else it }
    }
    val stage = st.listUpNext && all.isNotEmpty()
    val nextRow = remember { ListEntry() }
    // The cards up to the selected one stay where they are while the row changes under it; the others go where they belong.
    val order = remember { arrayOf(emptyList<String>()) }
    val next = remember(fresh) { MyList.kept(order[0].take(nextRow.at + 1), fresh) }
    SideEffect { order[0] = next.map { it.item.key } }

    // MARK: where we are
    /** On the shelves, not on what's next. */
    var deep by rememberSaveable { mutableStateOf(false) }
    val low = deep || !stage
    var tab by rememberSaveable { mutableStateOf("all") }
    /** The filter last on, but for Following. */
    var listTab by rememberSaveable { mutableStateOf("all") }
    var filter by remember { mutableStateOf(ListFilter()) }
    /** The menu or Surprise me closing: until the selection is back on its button. */
    var closing by remember { mutableStateOf(false) }
    fun settle(to: FocusRequester) {
        closing = true
        scope.launch {
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }      // gone first: it doesn't let the selection out
            focusFirst(to)
            androidx.compose.runtime.withFrameNanos { }
            closing = false
        }
    }
    var inBar by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var surprise by remember { mutableStateOf(false) }
    val barReq = remember { FocusRequester() }; val sortReq = remember { FocusRequester() }; val diceReq = remember { FocusRequester() }
    /** The row last on: where the selection comes back to. */
    var lastRow by remember { mutableStateOf<ListEntry?>(null) }
    var lastKey by remember { mutableStateOf<String?>(null) }
    /** The title whose menu was opened, till an arrow is pressed: if it goes, the TV gives the focus to something by itself. */
    var held by remember { mutableStateOf<String?>(null) }
    val hold = LocalTitleMenu.current
    val onHold: ((HeroItem) -> Unit)? = hold?.let { h -> { t -> held = t.key; h(t) } }
    val open: (HeroItem) -> Unit = { if (st.cardOk == "play" && NuvioLaunch.playable(ctx, st)) VodCards.play(app, ctx, it) else onTitle(it) }
    fun spot(e: ListEntry, i: Int, h: HeroItem?) { e.at = i; lastRow = e; lastKey = h?.key; inBar = false }

    // The shelves' rows, made a moment after the page is up, or when they're asked for.
    var made by remember { mutableStateOf(deep) }
    LaunchedEffect(all.isNotEmpty()) { if (all.isNotEmpty()) { delay(700); made = true } }
    val filmRow = remember { ListEntry() }; val seriesRow = remember { ListEntry() }; val becauseRow = remember { ListEntry() }; val gridAt = remember(tab) { ListEntry() }
    val emptyReq = remember { FocusRequester() }
    var followDown by remember { mutableIntStateOf(0) }

    val sort = st.listSort
    val ids = remember(places.map { it.key }, joined) { places.associate { p -> p.key to p.items.map { it.id.ifBlank { it.key } }.toSet() } }
    val shown = remember(all, filter, started, ids, sort) { MyList.sorted(all.filter { MyList.shown(it, filter, started, ids) }, sort) }
    val films = remember(shown) { shown.filter { MyList.isFilm(it) } }
    val series = remember(shown) { shown.filterNot { MyList.isFilm(it) } }
    val both = remember(all) { all.any { MyList.isFilm(it) } && all.any { !MyList.isFilm(it) } }
    val following = st.menuLive && st.menuFollowing
    val tabs = buildList { add("all" to "All"); if (both) { add("films" to "Films"); add("series" to Lang.many("Series")) }; if (following) add("following" to "Following") }
    val on = tabs.firstOrNull { it.first == tab }?.first ?: "all"
    /** With only films or only series, All is all of them at once. */
    val shelves = on == "all" && both
    val grid = when (on) { "films" -> films; "series" -> series; else -> shown }
    val because = becauseYouWatched()
    // In another order, or others of them: from the start.
    val asked = "$sort $filter"
    var was by remember { mutableStateOf(asked) }
    LaunchedEffect(asked) {
        if (was == asked) return@LaunchedEffect
        was = asked
        for (r in listOf(filmRow, seriesRow)) { r.at = 0; r.state.scrollToItem(0) }
        gridAt.at = 0
    }

    fun content(): FocusRequester = when {
        shown.isEmpty() || !shelves && grid.isEmpty() -> emptyReq
        !shelves -> gridAt.req
        lastRow === seriesRow && series.isNotEmpty() || films.isEmpty() -> seriesRow.req
        lastRow === becauseRow -> becauseRow.req
        else -> filmRow.req
    }
    fun goLow() {
        made = true; deep = true
        scope.launch { if (on == "following") { followDown++; return@launch }; if (!focusFirst(content())) focusFirst(barReq) }
    }
    fun goStage() { if (!stage) { runCatching { toTabs?.requestFocus() }; return }; scope.launch { if (focusFirst(nextRow.req)) deep = false } }
    val back: () -> Unit = {
        when {
            all.isEmpty() && on != "following" -> onClose()
            low && !inBar -> { inBar = true; scope.launch { focusFirst(barReq) } }
            deep && stage -> goStage()
            else -> onClose()
        }
    }
    BackHandler(enabled = active) { back() }

    // Nothing in it (once the lists have been read), unless Following is what's on.
    val empty = all.isEmpty() && read && on != "following"
    val firstEmpty = remember { FocusRequester() }
    fun home(): FocusRequester? = if (empty) firstEmpty else if (all.isEmpty()) null else if (!low) nextRow.req else if (inBar || lastRow == null) barReq else content()

    // Its first card once there is one, unless a tab has the focus (it stays there, as on Apple TV).
    val there = all.isNotEmpty() || empty
    // The popular posters over an empty list: Search reads them, or this.
    LaunchedEffect(empty) { if (empty && app.recs.rows.value.trending.isEmpty()) withContext(Dispatchers.IO) { runCatching { app.recs.refresh() } } }
    LaunchedEffect(there, empty) { if (there && on != "following") repeat(15) { if (TabHandoff.holding(Screen.Library) || home()?.let { focusFirst(it, 2) } == true) return@LaunchedEffect } }
    LaunchedEffect(downAsk) { if (downAsk > 0) { if (on == "following" && all.isEmpty()) followDown++ else home()?.let { focusFirst(it, 5) } } }
    var wasActive by remember { mutableStateOf(active) }
    LaunchedEffect(active) {
        if (active && !wasActive && !surprise && on != "following") { delay(60); home()?.let { focusFirst(it, 8) } }
        wasActive = active
    }
    // The selected title was taken out: the one that comes into its place.
    val hereKeys = if (!low) next.map { it.item.key } else shown.map { it.key }
    LaunchedEffect(hereKeys) {
        val gone = lastKey ?: return@LaunchedEffect
        if (gone in hereKeys || lastRow === becauseRow || inBar && held != gone || !active || surprise) return@LaunchedEffect
        held = null; lastKey = null
        delay(80)
        home()?.let { focusFirst(it, 8) }
    }

    // The selection gone from the page with no button pressed (its card remade as the lists came in, say): the remote did
    // nothing till the page was left. Taken back, unless it's on a tab or the small window.
    var stageHas by remember { mutableStateOf(false) }
    var pageHas by remember { mutableStateOf(false) }
    val away = active && there && on != "following" && !surprise && !menu && !closing && !MiniLive.selected.value && !(if (low) pageHas else stageHas)
    LaunchedEffect(away) { if (away) { delay(700); if (!TabHandoff.holding(Screen.Library)) home()?.let { focusFirst(it, 8) } } }

    // MARK: the bar of tabs over it
    SideEffect { MyListHere.deep.value = stage && deep || surprise; MyListHere.dark.value = stage && !deep }
    DisposableEffect(Unit) { onDispose { MyListHere.deep.value = false; MyListHere.dark.value = false } }
    /** With the tabs always there (Up next off), the filters are under them. */
    val under = if (stage) 0f else 44f

    // MARK: drawing
    var pick by remember { mutableStateOf("") }
    val selected = next.getOrNull(nextRow.at.coerceIn(0, next.lastIndex.coerceAtLeast(0)))
    val picture = when {
        surprise && pick.isNotEmpty() -> pick
        empty -> app.recs.rows.collectAsState().value.trending.firstOrNull { it.background.isNotBlank() }?.background.orEmpty()
        !low -> selected?.item?.let { it.background.ifBlank { it.poster } }.orEmpty()
        else -> (all.firstOrNull { it.key == lastKey } ?: because?.second?.firstOrNull { it.key == lastKey } ?: shown.firstOrNull())?.let { it.background.ifBlank { it.poster } }.orEmpty()
    }
    var colour by remember { mutableStateOf<Color?>(null) }
    HueFocus(app, st.huePosters, focused = active && all.isNotEmpty(), color = colour, poster = true)
    val level by animateFloatAsState(if (low) 1f else 0f, tween(if (still) Motion.PLAIN_MS else 460, easing = Motion.EaseOut), label = "listLevel")
    val over by animateFloatAsState(if (surprise) 1f else 0f, tween(if (still) Motion.PLAIN_MS else 300, easing = Motion.EaseOut), label = "surprise")
    val dim by animateFloatAsState(if (menu) 1f else 0f, tween(180), label = "listDim")
    Box(Modifier.fillMaxSize().onFocusChanged { pageHas = it.hasFocus }.onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionUp || e.key == Key.DirectionDown || e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) held = null
        false
    }) {
        SoftGround(picture) { colour = it }
        if (stage) Box(Modifier.fillMaxSize().onFocusChanged { stageHas = it.hasFocus }.graphicsLayer { alpha = (1f - level * 1.6f).coerceIn(0f, 1f); if (!still) translationY = -level * 0.22f * size.height }) {
            // Dark in every look, as Home's big picture is.
            CompositionLocalProvider(LocalTheme provides homeTheme()) {
                Stage(next, selected, nextRow, now, s, toTabs, onDown = { goLow() }, onFocused = { i, u -> spot(nextRow, i, u.item); deep = false }, onHold = onHold) { u ->
                    val a = u.show
                    when {
                        u.why == NextWhy.NOW && a != null && a.channel > 0 -> Handoff.live(ctx, a)
                        u.why == NextWhy.RECORDED && a != null && a.recording.isNotEmpty() -> runCatching { ctx.startActivity(LiveHome.openRecording(ctx, a.recording)) }
                        else -> open(u.item)
                    }
                }
            }
        }
        if (made && all.isNotEmpty() || on == "following") Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = level * (1f - over)
            if (!still) translationY = (1f - level) * 0.22f * size.height
        }) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - 0.5f * dim }) {
                when {
                    on == "following" -> Box(Modifier.fillMaxSize().padding(top = ((under + 58f) * s).dp).paneEnter(on)) {
                        FollowingScreen(app, downAsk = followDown, toTabs = barReq, embedded = true) { back() }
                    }
                    shown.isEmpty() || !shelves && grid.isEmpty() -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Nothing in your list fits this", color = LocalTheme.current.ink, fontSize = (20 * s).sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height((16 * s).dp))
                        DsButton("Show everything", s * 1.2f, Modifier.focusRequester(emptyReq).onFocusChanged { if (it.isFocused) { inBar = false; lastKey = null } }
                            .nav(up = barReq, down = FocusRequester.Cancel, left = FocusRequester.Cancel, right = FocusRequester.Cancel), onKey = backKey()) { filter = ListFilter(); tab = "all"; listTab = "all"; inBar = true; scope.launch { focusFirst(barReq) } }
                    }
                    shelves -> {
                        val order = listOfNotNull(filmRow.takeIf { films.isNotEmpty() }, seriesRow.takeIf { series.isNotEmpty() }, becauseRow.takeIf { because != null })
                        fun up(r: ListEntry) = order.getOrNull(order.indexOf(r) - 1)?.req ?: barReq
                        fun down(r: ListEntry) = order.getOrNull(order.indexOf(r) + 1)?.req ?: FocusRequester.Cancel
                        ShelfColumn(s, under, inBar || lastRow === order.firstOrNull()) { tail ->
                            if (status.isNotBlank()) StatusLine(status, s)
                            if (films.isNotEmpty()) {
                                ShelfHeading("Films", s, true)
                                val some = films.take(SHELF); val last = if (films.size > SHELF) some.size else some.lastIndex
                                PosterShelf(some, filmRow, last, s, st.libraryTitles, up(filmRow), down(filmRow), { i, h -> tail(true); spot(filmRow, i, h) }, onHold, open) { m ->
                                    if (films.size > SHELF) SeeAllCard(films.size, false, s, m, { tail(true); spot(filmRow, last, null) }) { tab = "films"; listTab = "films"; lastRow = null; lastKey = null; scope.launch { delay(60); focusFirst(barReq) } }
                                }
                            }
                            if (series.isNotEmpty()) {
                                ShelfHeading(Lang.many("Series"), s, true)
                                val some = series.take(SHELF); val last = if (series.size > SHELF) some.size else some.lastIndex
                                PrimeRow(state = seriesRow.state, contentPadding = PaddingValues(horizontal = (ListSize.EDGE * s).dp, vertical = (ListSize.LIFT * s).dp),
                                    horizontalArrangement = Arrangement.spacedBy((ListSize.GAP * s).dp), radius = ListSize.R_WIDE) {
                                    itemsIndexed(some, key = { _, h -> h.key }) { i, h ->
                                        WideTitle(h, h.name, false, partOf(app, h.key), s, seriesRow.of(i, last).nav(up = up(seriesRow), down = down(seriesRow), left = edge(i == 0), right = edge(i == last)),
                                            { tail(false); spot(seriesRow, i, h) }, onHold?.let { { it(h) } }) { open(h) }
                                    }
                                    if (series.size > SHELF) item(key = "all") {
                                        SeeAllCard(series.size, true, s, seriesRow.of(last, last).nav(up = up(seriesRow), down = down(seriesRow), right = FocusRequester.Cancel), { tail(false); spot(seriesRow, last, null) }) {
                                            tab = "series"; listTab = "series"; lastRow = null; lastKey = null; scope.launch { delay(60); focusFirst(barReq) }
                                        }
                                    }
                                }
                            }
                            because?.let { (seen, list) ->
                                ShelfHeading(Lang.tr("Because you watched") + " " + seen.name, s, false)
                                PosterShelf(list, becauseRow, list.lastIndex, s, st.libraryTitles, up(becauseRow), down(becauseRow), { i, h -> tail(true); spot(becauseRow, i, h) }, hold, onTitle) {}
                            }
                        }
                    }
                    else -> androidx.compose.runtime.key(on, asked) {
                        PosterGrid(grid, gridAt, status, s, under, st.libraryTitles, barReq, { i, h -> spot(gridAt, i, h) }, onHold, open)
                    }
                }
            }
            // The filters, the order, one picked for you.
            Row(Modifier.align(Alignment.TopCenter).padding(top = ((under + BAR_TOP) * s).dp).onFocusChanged { if (it.hasFocus) inBar = true }, horizontalArrangement = Arrangement.spacedBy((9 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                val up = Modifier.onPreviewKeyEvent { e ->
                    val d = e.type == KeyEventType.KeyDown
                    when (e.key) {
                        Key.DirectionUp -> { if (d) goStage(); true }
                        Key.DirectionDown -> { if (d) { if (on == "following") followDown++ else scope.launch { focusFirst(content(), 5) } }; true }
                        else -> false
                    }
                }
                val sorting = on != "following" && shown.isNotEmpty() || filter.on
                if (tabs.size > 1) Segments(tabs, on, s, barReq, up.focusProperties { canFocus = !menu && !surprise && !closing }, lastEdge = all.isEmpty()) { if (held == null && !menu && !surprise && !closing) { if (tab != it) { tab = it; if (it != "following") listTab = it; lastRow = null; lastKey = null } } }
                if (all.isNotEmpty()) {
                    // (From Following: these are about the titles.)
                    val leave = Modifier.onFocusChanged { if (it.isFocused && on == "following") { tab = listTab; lastRow = null; lastKey = null } }
                    RoundButton(ListIcon.SORT, menu, filter.on || sort != "added", s, up.then(leave).focusRequester(sortReq).then(if (tabs.size > 1) Modifier else Modifier.focusRequester(barReq)).nav(left = edge(tabs.size <= 1))) { menu = true }
                    RoundButton(ListIcon.DICE, false, false, s, up.then(leave).focusRequester(diceReq).nav(right = FocusRequester.Cancel)) { if (sorting && surpriseList(on, films, series, shown).isNotEmpty()) { pick = ""; surprise = true } }
                }
            }
        }
        if (empty) {
            val rows by app.recs.rows.collectAsState()
            ListEmpty(rows.trending.filter { it.poster.isNotBlank() }.take(3), status, s, firstEmpty, toTabs, onBrowse, onSearch, if (following) ({ tab = "following"; inBar = true; scope.launch { focusFirst(barReq) } }) else null)
        }
        if (menu) {
            val close = { menu = false; settle(sortReq) }
            fun set(f: ListFilter) { filter = f; lastRow = null; lastKey = null }
            fun <T> choices(now: T, list: List<Pair<T, String>>, to: (T) -> ListFilter) = list.map { (k, l) -> SortRow(l, on = k == now) { set(to(k)) } }
            val watched = listOf(0 to "Any", 1 to "Not started", 2 to "Started")
            val lengths = listOf(0 to "Any") + Moods.TIMES
            val lists = listOf("" to "Everywhere") + places.map { it.key to it.label }
            fun <T> row(label: String, now: T, list: List<Pair<T, String>>, first: Boolean = false, to: (T) -> ListFilter) =
                SortRow(label, value = list.firstOrNull { it.first == now }?.second.orEmpty(), more = choices(now, list, to), divider = first)
            SortMenu(
                MyList.SORTS.map { (k, l) -> SortRow(l, on = sort == k) { st.listSort = k; lastRow = null; lastKey = null } } + listOfNotNull(
                    row("Watched", filter.started, watched, first = true) { filter.copy(started = it) },
                    row("Length", filter.length, lengths) { filter.copy(length = it) },
                    if (places.size > 1) row("Saved in", filter.place, lists) { filter.copy(place = it) } else null),
                s, sortAt.floatValue, under + BAR_TOP + BAR_H, close)
        }
        if (surprise) Box(Modifier.fillMaxSize().graphicsLayer { alpha = over }) {
            SurpriseMe(app, remember { surpriseList(on, films, series, shown) }, started, s, active, { pick = it }, onTitle) { surprise = false; settle(diceReq) }
        }
    }
}

/** The sort button's middle, ×scale from the screen's left, as last drawn (the menu opens under it). */
private val sortAt = mutableFloatStateOf(602f)

/** What Surprise me picks from: what's on show. */
private fun surpriseList(tab: String, films: List<HeroItem>, series: List<HeroItem>, all: List<HeroItem>) = when (tab) { "films" -> films; "series" -> series; else -> all }

/** Made-up reasons over your own titles, to see each kind of card ([ListTest]). */
private fun pretend(l: List<NextUp>, now: Long): List<NextUp> = l.mapIndexed { i, u ->
    fun show(start: Long) = LiveHome.Airing().also { it.start = start; it.end = start + 3600_000L; it.channelName = "Northern Films" }
    when (i) {
        0 -> NextUp(u.item, NextWhy.NEW, 2, 3, "Low Tide", 2, at = now)
        1 -> NextUp(u.item, NextWhy.NOW, at = now - 60_000, show = show(now - 60_000))
        2 -> NextUp(u.item, NextWhy.GOING, progress = 0.6f, left = 38, at = now)
        3 -> NextUp(u.item, NextWhy.RECORDED, at = now, show = show(now))
        4 -> NextUp(u.item, NextWhy.LATER, at = now + 5 * 3600_000L, show = show(now + 5 * 3600_000L))
        5 -> NextUp(u.item, NextWhy.COMING, 1, 6, "", at = now + 3 * 24 * 3600_000L)
        6 -> NextUp(u.item, NextWhy.GOING, 1, 4, "A name for an episode that is far too long for its card", at = now)
        else -> u
    }
}

// ───────────────────────────── what's next ─────────────────────────────

/** The selected title's picture over the whole screen, its name and what it's about, and the row it's in. */
@Composable
private fun Stage(next: List<NextUp>, selected: NextUp?, row: ListEntry, now: Long, s: Float, toTabs: FocusRequester?, onDown: () -> Unit, onFocused: (Int, NextUp) -> Unit,
                  onHold: ((HeroItem) -> Unit)?, onOpen: (NextUp) -> Unit) {
    val still = LocalReduceMotion.current
    val th = LocalTheme.current
    // The same until the next one is settled on, not for every card passed.
    var shown by remember { mutableStateOf(selected) }
    LaunchedEffect(selected?.item?.key) { if (shown != null && selected?.item?.key != shown?.item?.key) delay(260); shown = selected }
    val at = if (shown?.item?.key == selected?.item?.key) selected else shown
    val art = at?.item?.let { h -> h.background.takeIf { it.isNotBlank() && it != h.poster } }.orEmpty()
    Box(Modifier.fillMaxSize()) {
        Crossfade(art, Modifier.lagging(), animationSpec = tween(if (still) 0 else 420), label = "listStage") { a -> if (a.isNotEmpty()) Art(a, 1920, 1080) }
        // Dark at the left, where the words are, at the top, for the tabs, and at the foot, where the row is.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.76f), 0.4f to Color.Black.copy(alpha = 0.52f), 0.74f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.44f to Color.Transparent, 0.8f to Color.Black.copy(alpha = 0.66f), 1f to Color.Black.copy(alpha = 0.86f))))
        Column(Modifier.align(Alignment.BottomStart).padding(bottom = (17 * s).dp)) {
            Box(Modifier.padding(start = (ListSize.EDGE * s).dp).height((250 * s).dp), contentAlignment = Alignment.BottomStart) {
                Crossfade(at?.item?.key, animationSpec = tween(if (still) 0 else 300), label = "listWords") { k ->
                    val u = next.firstOrNull { it.item.key == k } ?: at
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) { if (u != null) StageWords(u, now, s) }
                }
            }
            Text("Up next in your list", color = th.ink, fontSize = (16 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = (ListSize.EDGE * s).dp, top = (28 * s).dp))
            PrimeRow(state = row.state, contentPadding = PaddingValues(horizontal = (ListSize.EDGE * s).dp, vertical = (ListSize.LIFT * s).dp),
                horizontalArrangement = Arrangement.spacedBy((ListSize.GAP * s).dp), radius = ListSize.R_WIDE) {
                itemsIndexed(next, key = { _, u -> u.item.key }) { i, u ->
                    WideTitle(u.item, nextLine(u, now), u.why == NextWhy.NOW, if (u.why == NextWhy.GOING || u.why == NextWhy.RECORDED) u.progress else -1f, s,
                        row.of(i, next.lastIndex).nav(up = toTabs, left = edge(i == 0), right = edge(i == next.lastIndex)).onUpDown(down = { onDown(); true }),
                        { onFocused(i, u) }, onHold?.let { { it(u.item) } }) { onOpen(u) }
                }
            }
        }
    }
}

@Composable
private fun StageWords(u: NextUp, now: Long, s: Float) {
    val th = LocalTheme.current
    val h = u.item
    Column {
        if (h.logo.isNotBlank() && h.logo !in emptyLogos) Title(h, "logo", 1.2f, s, flush = true)
        else RawText(h.name, color = Color.White, fontSize = ((if (h.name.length > 22) 40 else 52) * s).sp, lineHeight = ((if (h.name.length > 22) 43 else 55) * s).sp, fontWeight = FontWeight.Bold, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = (520 * s).dp))
        val facts = nextFacts(u, now)
        if (facts.isNotEmpty()) RawText(facts, color = th.ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = (11 * s).dp).widthIn(max = (600 * s).dp))
        if (h.overview.isNotBlank()) RawText(h.overview, color = th.ink.copy(alpha = 0.92f), fontSize = (14 * s).sp, lineHeight = (19.5f * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = (7 * s).dp).width((400 * s).dp))
    }
}

// ───────────────────────────── the shelves ─────────────────────────────

@Composable
private fun ShelfHeading(text: String, s: Float, more: Boolean) {
    val ink = LocalTheme.current.ink
    Row(Modifier.padding(start = (ListSize.EDGE * s).dp, end = (ListSize.EDGE * s).dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = ink, fontSize = (16 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (more) Glyph(ListIcon.MORE, ink.copy(alpha = 0.75f), 14f, s, Modifier.padding(start = (4 * s).dp, top = (1 * s).dp))
    }
}

/** Why a list couldn't be read. */
@Composable
private fun StatusLine(text: String, s: Float, modifier: Modifier = Modifier.padding(horizontal = (ListSize.EDGE * s).dp).padding(bottom = (8 * s).dp)) =
    Text(text, color = LocalTheme.current.ink.copy(alpha = 0.7f), fontSize = (12 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun PosterShelf(list: List<HeroItem>, row: ListEntry, last: Int, s: Float, titles: Boolean, up: FocusRequester, down: FocusRequester, onFocused: (Int, HeroItem) -> Unit, onHold: ((HeroItem) -> Unit)?,
                        onOpen: (HeroItem) -> Unit, end: @Composable (Modifier) -> Unit) {
    PrimeRow(state = row.state, contentPadding = PaddingValues(start = (ListSize.EDGE * s).dp, end = (ListSize.EDGE * s).dp, top = (ListSize.LIFT * s).dp, bottom = (19 * s).dp),
        horizontalArrangement = Arrangement.spacedBy((ListSize.GAP * s).dp), radius = ListSize.R_POSTER) {
        itemsIndexed(list, key = { _, h -> h.key }) { i, h ->
            ListPoster(h, s, titles, row.of(i, last).nav(up = up, down = down, left = edge(i == 0), right = edge(i == last)), onFocused = { onFocused(i, h) }, onHold = onHold?.let { { it(h) } }) { onOpen(h) }
        }
        if (last > list.lastIndex) item(key = "all") { end(row.of(last, last).nav(up = up, down = down, right = FocusRequester.Cancel)) }
    }
}

/** A page's way up and down: it moves only as far as shows the selected card, clear of the bar over it and with what's under it. */
@OptIn(ExperimentalFoundationApi::class)
private class Clear(private val top: Float, private val unit: Float) : BringIntoViewSpec {
    /** Room under the selected card, ×scale. */
    var tail = 14f
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset < top -> offset - top
        offset + size > containerSize - tail * unit -> minOf(offset + size - (containerSize - tail * unit), offset - top)
        else -> 0f
    }
}

/** What goes up under the bar fades out. Only while there's something above: an off-screen layer costs the TV a pass. */
private fun Modifier.barFade(under: Float, s: Float, up: () -> Boolean): Modifier = this
    .graphicsLayer { compositingStrategy = if (up()) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        if (up()) {
            val from = (under + BAR_TOP + BAR_H * 0.6f) * s * density; val to = (under + UNDER + 4) * s * density
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = from, endY = to), size = Size(size.width, to), blendMode = BlendMode.DstIn)
        }
    }

/** The shelves one under another; [atTop]: from the start again. [content] is told before a card's selected whether it has words under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfColumn(s: Float, under: Float, atTop: Boolean, content: @Composable ((Boolean) -> Unit) -> Unit) {
    val state = rememberScrollState()
    val still = LocalReduceMotion.current
    LaunchedEffect(atTop) { if (atTop && state.value > 0) { if (still) state.scrollTo(0) else state.animateScrollTo(0, tween(300, easing = Motion.EaseOut)) } }
    val unit = s * LocalDensity.current.density
    val rows = LocalBringIntoViewSpec.current
    val clear = remember(unit, under) { Clear((under + UNDER + 34f) * unit, unit) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides clear) {
        Column(Modifier.fillMaxSize().barFade(under, s) { state.value > 0 }.verticalScroll(state).padding(top = ((under + UNDER) * s).dp, bottom = (30 * s).dp)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides rows) { content { words -> clear.tail = if (words) 62f else 14f } }
        }
    }
}

/** All of them, six a row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterGrid(list: List<HeroItem>, at: ListEntry, status: String, s: Float, under: Float, titles: Boolean, bar: FocusRequester, onFocused: (Int, HeroItem) -> Unit, onHold: ((HeroItem) -> Unit)?, onOpen: (HeroItem) -> Unit) {
    val state = rememberLazyGridState()
    val unit = s * LocalDensity.current.density
    val clear = remember(unit, under) { Clear((under + UNDER + 5f) * unit, unit).apply { tail = 62f } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides clear) {
        LazyVerticalGrid(GridCells.Fixed(COLS), Modifier.fillMaxSize().barFade(under, s) { state.canScrollBackward }, state,
            contentPadding = PaddingValues(start = (ListSize.EDGE * s).dp, end = (ListSize.EDGE * s).dp, top = ((under + UNDER + 5f) * s).dp, bottom = (30 * s).dp),
            horizontalArrangement = Arrangement.spacedBy((15.6f * s).dp), verticalArrangement = Arrangement.spacedBy((17 * s).dp)) {
            if (status.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }, key = "status") { StatusLine(status, s, Modifier) }
            itemsIndexed(list, key = { _, h -> h.key }) { i, h ->
                ListPoster(h, s, titles, at.of(i, list.lastIndex).nav(up = if (i < COLS) bar else null, left = edge(i % COLS == 0), right = edge(i % COLS == COLS - 1 || i == list.lastIndex), down = if (i / COLS == list.lastIndex / COLS) FocusRequester.Cancel else null),
                    outer = Modifier.animateItem(), onFocused = { onFocused(i, h) }, onHold = onHold?.let { { it(h) } }) { onOpen(h) }
            }
        }
    }
}

// ───────────────────────────── the bar ─────────────────────────────

@Composable
private fun plate(): Color = LocalTheme.current.let { if (it.light) Color.White.copy(alpha = 0.72f) else Color(0xFF14181C).copy(alpha = 0.5f) }

@Composable
private fun plateEdge(): Color = LocalTheme.current.let { if (it.light) it.rim else Color.White.copy(alpha = 0.16f) }

/** What the list shows, in one glass bar: moving onto one shows it (so the selection mustn't fall on one as a menu closes). [first] is the way in, to the one on. */
@Composable
private fun Segments(tabs: List<Pair<String, String>>, on: String, s: Float, first: FocusRequester, modifier: Modifier, lastEdge: Boolean, onPick: (String) -> Unit) {
    val th = LocalTheme.current
    Row(Modifier.clip(Ds.Pill).background(plate()).border((0.7f * s).dp, plateEdge(), Ds.Pill).padding((3.5f * s).dp), verticalAlignment = Alignment.CenterVertically) {
        tabs.forEachIndexed { i, (key, label) ->
            var focused by remember { mutableStateOf(false) }
            val lit = key == on
            Box(
                modifier.then(if (lit) Modifier.focusRequester(first) else Modifier).nav(left = edge(i == 0), right = edge(lastEdge && i == tabs.lastIndex))
                    .onFocusChanged { focused = it.isFocused; if (it.isFocused) onPick(key) }.tvPress(onKey = backKey()) { }
                    .clip(Ds.Pill).background(if (focused) th.sel else if (lit) th.ink.copy(alpha = if (th.light) 0.12f else 0.26f) else Color.Transparent)
                    .heightIn(min = ((BAR_H - 7) * s).dp).padding(horizontal = (15 * s).dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (focused) th.selInk else th.ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
    }
}

/** A round glass button beside it. [open]: its menu is; [lit]: something other than usual is chosen in it. */
@Composable
private fun RoundButton(icon: String, open: Boolean, lit: Boolean, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val k = liftOf(focused || open)
    val white = focused || open
    val unit = s * LocalDensity.current.density
    Box(
        modifier.then(if (icon == ListIcon.SORT) Modifier.onGloballyPositioned { sortAt.floatValue = it.boundsInRoot().center.x / unit } else Modifier)
            .graphicsLayer { scaleX = k; scaleY = k }.onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick)
            .size((BAR_H * s).dp).clip(CircleShape).background(if (white) th.sel else if (lit) th.ink.copy(alpha = if (th.light) 0.12f else 0.26f) else plate()).border((0.7f * s).dp, if (white) Color.Transparent else plateEdge(), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, if (white) th.selInk else th.ink, 17f, s) }
}
