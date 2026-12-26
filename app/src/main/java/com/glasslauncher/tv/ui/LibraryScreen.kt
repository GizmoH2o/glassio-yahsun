package com.glasslauncher.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.NuvioLaunch
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The Library, like the Apple TV app's: a calm grey page, posters five to a row with a soft shadow.
 * Its lists in tabs (what you saved with +, the Nuvio and Stremio libraries, the Trakt watchlist), shown when in use.
 * OK opens the title, hold OK (or Menu) removes it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(app: GlassApp, active: Boolean = true, downAsk: Int = 0, toTabs: FocusRequester? = null, onBrowse: () -> Unit = {}, onTitle: (HeroItem) -> Unit, onClose: () -> Unit) {
    val s = LocalScale.current
    val ctx = LocalContext.current
    val st = app.settings
    // The Apple TV app's look (Settings › Page look): the filters in one glass bar, six posters a row, no hint line,
    // the selected poster lifted with its name under it. Classic: five a row, as before.
    val apple = st.pageLook != "classic"
    val cols = if (apple) 6 else 5
    val saved by app.library.saved.collectAsState()
    val watch by app.library.watchlist.collectAsState()
    val status by app.library.status.collectAsState()
    val first = remember { FocusRequester() }
    val nuvioAll by app.library.nuvioList.collectAsState()
    val nuvioStatus by app.library.nuvioStatus.collectAsState()
    val stremioAll by app.library.stremioList.collectAsState()
    val stremioStatus by app.library.stremioStatus.collectAsState()
    val simklAll by app.library.simklList.collectAsState()
    val jellyfinAll by app.library.jellyfinList.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { app.library.refreshWatchlist(); app.library.refreshNuvio(); app.library.refreshStremio(); app.library.refreshSimkl(); app.library.refreshJellyfin() } }
    // One tab per list in use: what you saved here, the Nuvio account's library, the Stremio account's, the Trakt
    // watchlist. Each shows its whole list.
    val airingNow by app.shelf.airing.collectAsState()
    val because = becauseYouWatched()
    val newIds = remember(airingNow) { airingNow.filter { it.out }.map { it.item.id }.toSet() }
    val tabs = buildList<LibraryTab> {
        if (saved.isNotEmpty()) add(LibraryTab("saved", "Saved", saved, "") { it: HeroItem ->
            app.library.remove(it.key); toast(ctx, "Removed · ${it.name}")
        })
        if (st.libraryNuvio && app.library.nuvio.connected) add(LibraryTab("nuvio", "Nuvio", nuvioAll, nuvioStatus) { it: HeroItem ->
            app.library.removeFromNuvio(it) { ok -> toast(ctx.applicationContext, if (ok) "Removed from your Nuvio library · ${it.name}" else "Nuvio: couldn't remove ${it.name}") }
        })
        if (st.libraryStremio && app.library.stremio.connected) add(LibraryTab("stremio", "Stremio", stremioAll, stremioStatus) { it: HeroItem ->
            app.library.removeFromStremio(it) { ok -> toast(ctx.applicationContext, if (ok) "Removed from your Stremio library · ${it.name}" else "Stremio: couldn't remove ${it.name}") }
        })
        if (st.libraryTrakt && app.cw.trakt.connected) add(LibraryTab("trakt", "Trakt", watch, status) { it: HeroItem ->
            app.library.removeFromWatchlist(it); toast(ctx, "Removed from the Trakt watchlist · ${it.name}")
        })
        if (st.librarySimkl && app.cw.simkl.connected) add(LibraryTab("simkl", "Simkl", simklAll, "") { it: HeroItem ->
            val gone = app.library.removeFromSimkl(it); toast(ctx, if (gone) "Removed from Simkl's Plan to watch · ${it.name}" else "Kept on Simkl: removing it would delete your rating · ${it.name}")
        })
        if (st.libraryJellyfin && app.cw.jellyfin.connected) add(LibraryTab("jellyfin", "Jellyfin", jellyfinAll, "") { it: HeroItem ->
            app.library.removeFromJellyfin(it) { ok -> toast(ctx.applicationContext, if (ok) "Removed from your Jellyfin favourites · ${it.name}" else "Jellyfin: couldn't remove ${it.name}") }
        })
        // Everything in one list, when there's more than one: a title in two of them shows once.
        if (size > 1) {
            val lists = toList()
            add(0, LibraryTab("all", "All", lists.flatMap { it.items }.distinctBy { it.id.ifBlank { it.key } }, "") { it: HeroItem ->
                toast(ctx, "Remove it from its own tab · ${it.name}")
            })
        }
        // My List's filters, as Netflix's: films and series of the whole list, then the lists, then what you follow.
        val everything = firstOrNull()?.items.orEmpty()
        val films = everything.filter { it.type.equals("movie", true) }
        val series = everything.filter { !it.type.equals("movie", true) }
        if (films.isNotEmpty() && series.isNotEmpty()) {
            add(1.coerceAtMost(size), LibraryTab("series", "Series", series, "") { it: HeroItem -> toast(ctx, "Remove it from its own tab · ${it.name}") })
            add(1.coerceAtMost(size), LibraryTab("films", "Films", films, "") { it: HeroItem -> toast(ctx, "Remove it from its own tab · ${it.name}") })
        }
        if (st.menuLive && st.menuFollowing) add(LibraryTab(FOLLOWING, "Following", emptyList(), "") { })
    }
    var tabKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    /** A filter has the focus (set as one takes it), so a change of page under them keeps it there. */
    var pillsFocused by remember { mutableStateOf(false) }
    var followDown by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val tab = tabs.firstOrNull { it.key == tabKey } ?: tabs.firstOrNull()
    val shown = tab?.items.orEmpty()
    val hasAny = tabs.any { it.items.isNotEmpty() }
    // Its first poster once there's one, unless you're moving along the tabs (the selection stays there, as on the other tabs).
    // (Asked again until it's there: the posters may come a moment after the page.)
    LaunchedEffect(hasAny) {
        if (!hasAny) return@LaunchedEffect
        delay(60)
        repeat(15) { if (TabHandoff.holding(Screen.Library) || runCatching { first.requestFocus() }.getOrDefault(false) == true) return@LaunchedEffect; delay(80) }
    }
    // Back from a title's page: on the poster it came from.
    var lastKey by remember { mutableStateOf<String?>(null) }
    val lastFocus = remember { FocusRequester() }
    var wasActive by remember { mutableStateOf(active) }
    // Down from the tabs: the poster it was on, else the first (the list may have changed).
    LaunchedEffect(downAsk) {
        if (downAsk > 0 && runCatching { lastFocus.requestFocus() }.getOrDefault(false) != true) runCatching { first.requestFocus() }
    }
    LaunchedEffect(active) { if (active && !wasActive) { delay(60); runCatching { lastFocus.requestFocus() } }; wasActive = active }

    // Moving onto Following (or off it) changes the page under the filters: the focus stays on the filter.
    val selPill = remember { FocusRequester() }
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val backScope = androidx.compose.runtime.rememberCoroutineScope()
    var atPills by remember { mutableStateOf(true) }
    // Back climbs before it leaves: from down the list to its top (the list's pill), then out.
    BackHandler {
        if (atPills && grid.firstVisibleItemIndex == 0) onClose()
        else {
            atPills = true
            backScope.launch { grid.animateScrollToItem(0) }
            backScope.launch { kotlinx.coroutines.delay(60); if (runCatching { selPill.requestFocus() }.isFailure) runCatching { first.requestFocus() } }
        }
    }

    // The page takes the selected poster's colour (as a title's page does its picture's); on Following, the last one's,
    // so moving onto it doesn't change the page's colour.
    val selectedPic = tab?.items?.firstOrNull { it.key == lastKey }?.let { it.poster.ifBlank { it.background } }
    var keptPic by remember { mutableStateOf<String?>(null) }
    if (selectedPic != null) keptPic = selectedPic
    val following = tab?.key == FOLLOWING
    // As a value read while drawing: its 0.9 s change repaints the page's ground, not the whole page each frame.
    val ground = rememberPageTintState((if (following) keptPic else selectedPic).takeIf { !LocalReduceMotion.current })
    // Up behind the tabs too (the bar's page draws it there).
    androidx.compose.runtime.SideEffect { TabPageTint.color.value = ground }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { TabPageTint.color.value = null } }
    // The tint itself is drawn by the tab page behind it, over the whole screen (TabPageTint): drawn here too, it was
    // twice as strong below the tabs as up behind them, and their strip showed as a band.
    Column(Modifier.fillMaxSize()) {
        // The heading and the filters: one and the same for every list, Following too, so moving from one filter to
        // the next never takes the selection off it (two copies of the row lost it for a moment: to Home in the bar).
        Column(Modifier.padding(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (34 * s).dp)) {
            Text("My List", color = LocalTheme.current.ink, fontSize = (26 * s).sp, fontWeight = FontWeight.Bold)
            if (!apple || !hasAny && !following) {
                Spacer(Modifier.height((4 * s).dp))
                Text(
                    if (following) "OK watches · hold OK on a team for more"
                    else if (hasAny) "OK opens · hold OK to remove" else "Nothing here yet. On the home screen, press + next to Play to save a title.",
                    color = LocalTheme.current.ink.copy(alpha = 0.55f), fontSize = (10 * s).sp,
                )
            }
            // The tabs: moving onto one shows its list (as the Apple TV app's tabs do); Down goes into it.
            if (following || shown.isNotEmpty() || tabs.size > 1) {
                Spacer(Modifier.height(((if (apple) 16 else 14) * s).dp))
                androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(((if (apple) 14 else 8) * s).dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    // Down from a filter: into the list under it, asked of it (the arrows alone land on a list as a whole, with
                    // nothing selected): on Following what's followed; else the poster last on, or the first.
                    val down = Modifier.onPreviewKeyEvent { e ->
                        if (e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) {
                            if (following) followDown++
                            else if (runCatching { lastFocus.requestFocus() }.getOrDefault(false) != true) runCatching { first.requestFocus() }
                        }
                        true
                    }
                    val surprise = !following && shown.isNotEmpty()
                    // Apple TV: the filters together in one glass bar (a segmented control), the selected one lit in it.
                    if (tabs.size > 1) FilterBar(apple, s) { tabs.forEachIndexed { i, t -> TabPill(t.label, t.key == tab?.key, i == 0, i == tabs.lastIndex && !surprise, s, toTabs,
                        down.then(if (t.key == tab?.key) Modifier.focusRequester(selPill) else Modifier)) { tabKey = t.key; pillsFocused = true; atPills = true } } }
                    if (surprise) DsButton("Surprise me", s, down.nav(up = toTabs)) { onTitle(shown.random()) }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (following) Box(Modifier.fillMaxSize().paneEnter(FOLLOWING)) { FollowingScreen(app, downAsk = downAsk + followDown, toTabs = selPill, embedded = true) { onClose() } }
            else Box(Modifier.fillMaxSize()) {
        // TV scrolling: the selected row always sits at the same height. Moving left / right inside a row never
        // scrolls (the default "just bring it into view" nudged the page up and down with every poster).
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides PivotScroll) {
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(cols),
            contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = ((if (apple) 24 else 20) * s).dp, bottom = (40 * s).dp),
            horizontalArrangement = Arrangement.spacedBy(((if (apple) 24 else 22) * s).dp),
            verticalArrangement = Arrangement.spacedBy(((if (apple) 14 else 20) * s).dp),
            modifier = Modifier.fillMaxSize().topFade(grid, s),
        ) {
            if (tab != null) {
                if (tab.status.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { Section(tab.status, s) }
                if (tab.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    // Empty: what to do next, not only that there's nothing (a way to something to add).
                    androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                        Text("Nothing in this list yet. Add titles with + on their page or hold OK on a card.", color = LocalTheme.current.ink.copy(alpha = 0.55f), fontSize = (11 * s).sp)
                        androidx.compose.foundation.layout.Row { DsButton("Browse what's trending", s, Modifier.focusRequester(first), primary = true) { onBrowse() } }
                    }
                }
                itemsIndexed(shown, key = { _, it -> tab.key + ":" + it.key }) { i, it ->
                    // Another tab: its posters fade in where the others were; one removed, the rest close up.
                    Poster(it, it.id in newIds, s, st.libraryTitles, apple, Modifier.animateItem(fadeInSpec = androidx.compose.animation.core.tween(260, delayMillis = (i % 10) * 18),
                        placementSpec = androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow), fadeOutSpec = androidx.compose.animation.core.tween(140))
                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier).then(if (i < cols && tabs.size <= 1) Modifier.nav(up = toTabs) else Modifier).then(if (it.key == lastKey) Modifier.focusRequester(lastFocus) else Modifier),
                        onFocused = { lastKey = it.key; pillsFocused = false; atPills = i < cols },
                        onOpen = { if (st.cardOk == "play" && NuvioLaunch.playable(ctx, st)) NuvioLaunch.open(ctx, st, app.http, it) else onTitle(it) },
                        onRemove = { tab.remove(it) })
                }
                // At the end of everything: Because you watched (the title last watched), as Home's row has it.
                if (tab.key == tabs.firstOrNull()?.key) because?.let { (seen, list) ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "because") {
                        Column(Modifier.padding(top = (16 * s).dp)) {
                            Section(Lang.tr("Because you watched") + " " + seen.name, s)
                            PrimeRow(horizontalArrangement = Arrangement.spacedBy((9 * s).dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = (5 * s).dp)) {
                                items(list.size, key = { list[it].key }) { i -> SmallPoster(list[i], s, Modifier) { onTitle(list[i]) } }
                            }
                        }
                    }
                }
            }
        }
        }
            }
        }
    }
}

/** One of the Library's lists: its tab, its titles, why it couldn't be read ("" when it could), how a title leaves it. */
private class LibraryTab(val key: String, val label: String, val items: List<HeroItem>, val status: String, val remove: (HeroItem) -> Unit)

/**
 * A tab: a pill, lit when it's the list shown, white when the focus is on it; the focus coming onto it shows its list.
 * Left on the first and Right on the last stay put (the TV would otherwise drop into the posters below).
 */
@Composable
private fun TabPill(label: String, selected: Boolean, first: Boolean, last: Boolean, s: Float, toTabs: FocusRequester?, modifier: Modifier = Modifier, onFocused: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .nav(up = toTabs)
            .onPreviewKeyEvent { e ->
                e.type == KeyEventType.KeyDown && (first && e.key == Key.DirectionLeft || last && e.key == Key.DirectionRight)
            }
            .clip(RoundedCornerShape(50))
            .background(when { focused -> LocalTheme.current.sel; selected -> LocalTheme.current.surfaceHi; else -> Color.Transparent })
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .focusable()
            .padding(horizontal = (16 * s).dp, vertical = (6 * s).dp),
    ) {
        Text(label, color = if (focused) LocalTheme.current.selInk else if (selected) LocalTheme.current.ink else Text2,
            fontSize = (12 * s).sp, fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium)
    }
}

/** The filters' row: in the Apple TV look one glass bar holding them (as tvOS's segmented control), else bare. */
@Composable
private fun FilterBar(apple: Boolean, s: Float, content: @Composable () -> Unit) {
    val th = LocalTheme.current
    if (!apple) { content(); return }
    androidx.compose.foundation.layout.Row(
        Modifier.clip(Ds.Pill).background(th.surface).border((1 * s).dp, th.rim, Ds.Pill).padding((4 * s).dp),
        horizontalArrangement = Arrangement.spacedBy((2 * s).dp), verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object PivotScroll : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // Top of the selected row at 30% of the page (the first rows simply stay where they are).
        val target = containerSize * 0.30f
        val d = if (size > containerSize) offset else offset - target
        // Same row (left / right): never a pixel of scroll.
        return if (kotlin.math.abs(d) < 24f) 0f else d
    }
}

@Composable
private fun Section(title: String, s: Float) {
    Text(title, color = LocalTheme.current.ink.copy(alpha = 0.8f), fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = (14 * s).dp))
}

@Composable
private fun Poster(item: HeroItem, isNew: Boolean, s: Float, titles: Boolean, apple: Boolean, modifier: Modifier, onFocused: () -> Unit = {}, onOpen: () -> Unit, onRemove: () -> Unit) {
    var loaded by remember(item.key) { mutableStateOf(false) }
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    // No overshoot: a bouncy grow made the posters wobble while you moved along a row.
    // Apple TV: a bigger lift, no outline (the lift, its shadow and a light sheen say it's selected).
    // Prime Video's motion: no grow, the outline round it (or the row's, in a row).
    val prime = LocalPrimeMotion.current
    val k by animateFloatAsState(if (focused && !LocalReduceMotion.current && !prime) (if (apple) 1.1f else 1.07f) else 1f, androidx.compose.animation.core.tween(if (apple) 200 else 160, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "poster")
    val shape = RoundedCornerShape((Ds.R_CARD * s).dp)
    val caption by animateFloatAsState(if (focused) 1f else 0f, androidx.compose.animation.core.tween(180), label = "caption")
    val th = LocalTheme.current
    val req = remember(item.poster) {
        ImageRequest.Builder(ctx).data(sharpPoster(item.poster).ifBlank { item.background }).size((180 * s * 2f).toInt(), (270 * s * 2f).toInt()).build()
    }
    Column(modifier.scrollInside().markCardOrigin(focused).posterTilt(focused).graphicsLayer { scaleX = k; scaleY = k }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .drawBehind {
                    // Soft shadow from one pre-blurred picture (smooth on every TV; elevation shadows banded).
                    val sh = PosterShadow.get()
                    val pad = size.width * PosterShadow.PAD
                    drawImage(sh, dstOffset = androidx.compose.ui.unit.IntOffset((-pad).toInt(), (-pad + size.height * (if (focused) 0.05f else 0.03f)).toInt()),
                        dstSize = androidx.compose.ui.unit.IntSize((size.width + 2 * pad).toInt(), (size.height + 2 * pad).toInt()),
                        alpha = if (focused) (if (apple) 0.95f else 0.75f) else (if (apple) 0.35f else 0.45f), filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
                }
                .then(if (prime && !LocalInPrimeRow.current) Modifier.primeOutline(focused, s, Ds.R_CARD) else Modifier)
                .clip(shape)
                .background(th.surfaceHi)
                .loadingSweep(!loaded)
                .watchedBar(item.key, s)
                .border(if (focused && !apple && !prime) (1.8f * s).dp else 0.dp, if (focused && !apple && !prime) th.ink else Color.Transparent, shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
                .tvPress(onLong = onRemove, onKey = { ev ->
                    if (ev.key == Key.Menu) { if (ev.type == KeyEventType.KeyDown) onRemove(); true } else false
                }, onClick = onOpen),
            contentAlignment = Alignment.Center,
        ) {
            RawText(item.name, color = th.ink.copy(alpha = 0.6f), fontSize = (10 * s).sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding((8 * s).dp))
            // The poster style (Settings › Home): the poster painted as the streaming apps' (PosterArt), once made.
            val app = ctx.applicationContext as com.glasslauncher.tv.GlassApp
            val styled = app.settings.posterStyle; val service = app.settings.posterService
            val art by androidx.compose.runtime.produceState(if (styled) PosterArt.cached(item, service) else null, item.key, styled, service) {
                if (styled && value == null) value = PosterArt.get(app, item, service)
                if (!styled) value = null
            }
            val a = art
            if (a != null) androidx.compose.foundation.Image(a, item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else AsyncImage(req, item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onSuccess = { loaded = true }, onError = { loaded = true })
            if (a != null) androidx.compose.runtime.SideEffect { loaded = true }
            // Apple TV's sheen on the selected poster: light from its top edge, fading down.
            if (apple && focused) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f), 0.45f to Color.Transparent)))
            if (isNew) Text("NEW", color = Color.White, fontSize = (7 * s).sp, fontWeight = FontWeight.Black,
                modifier = Modifier.align(Alignment.TopStart).padding((6 * s).dp).clip(RoundedCornerShape((2 * s).dp)).background(RED).padding(horizontal = (4 * s).dp))
        }
        // Apple TV: the name (and its line) under the selected poster only, faded in; its room kept, so nothing moves.
        val under = titles || apple
        val a = if (titles) 1f else caption
        if (under) RawText(item.name, color = th.ink.copy(alpha = (if (focused) 0.95f else 0.6f) * a), fontSize = (9.5f * s).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (apple) FontWeight.SemiBold else null,
            modifier = Modifier.padding(top = ((if (apple) 12 else 7) * s).dp))
        // The same line under it as every card has (rating · year · genre), with its name.
        if (under) cardDetail(item).ifEmpty { " " }.let { RawText(it, color = th.ink.copy(alpha = (if (focused) 0.7f else 0.42f) * a),
            fontSize = (7.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (2 * s).dp)) }
    }
}


/** The soft shadow under a selected card: the one blurred picture below, scaled to it. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCardShadow() {
    val sh = PosterShadow.get()
    val pad = size.minDimension * PosterShadow.PAD
    drawImage(sh, dstOffset = androidx.compose.ui.unit.IntOffset((-pad).toInt(), (-pad + size.height * 0.05f).toInt()),
        dstSize = androidx.compose.ui.unit.IntSize((size.width + 2 * pad).toInt(), (size.height + 2 * pad).toInt()),
        alpha = 0.8f, filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
}

/** One blurred rounded shape, drawn behind every poster (scaled), for a light, soft shadow. */
private object PosterShadow {
    /** Blur margin on each side, as a fraction of the poster width. */
    const val PAD = 0.16f
    private var img: ImageBitmap? = null
    fun get(): ImageBitmap = img ?: run {
        val w = 160; val h = 240; val pad = (w * PAD).toInt()
        val b = android.graphics.Bitmap.createBitmap(w + 2 * pad, h + 2 * pad, android.graphics.Bitmap.Config.ARGB_8888)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.DITHER_FLAG).apply {
            color = android.graphics.Color.argb(170, 0, 0, 0)
            maskFilter = android.graphics.BlurMaskFilter(pad * 0.8f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        android.graphics.Canvas(b).drawRoundRect(pad + 4f, pad + 8f, pad + w - 4f, pad + h.toFloat(), 14f, 14f, p)
        b.copy(android.graphics.Bitmap.Config.ARGB_8888, false).also { b.recycle(); it.prepareToDraw() }.asImageBitmap().also { img = it }
    }
}

/** A bigger copy of the poster when the site has one (catalog posters are often thumbnails: w185 / w342, "small"). */
private fun sharpPoster(u: String): String = when {
    u.isBlank() -> u
    "image.tmdb.org/t/p/" in u -> u.replace(Regex("/t/p/(w\\d+|original)/"), "/t/p/w780/")
    "images.metahub.space/poster/" in u -> u.replace(Regex("/poster/(small|medium)/"), "/poster/large/")
    else -> u
}

/** My List's Following filter: the teams and shows followed (Live TV's Following), on My List's page. */
private const val FOLLOWING = "following"

/** My List's page colour, for the strip behind the tabs above it (null: the plain page colour). */
internal object TabPageTint { val color = androidx.compose.runtime.mutableStateOf<androidx.compose.runtime.State<Color>?>(null) }

/**
 * Posters going up under the filters fade out instead of being cut off (as Apple TV's rows do). Only while the grid is
 * scrolled: an off-screen layer costs the TV a pass, so not when there's nothing above.
 */
private fun Modifier.topFade(grid: androidx.compose.foundation.lazy.grid.LazyGridState, s: Float): Modifier = this
    .graphicsLayer { compositingStrategy = if (grid.canScrollBackward) androidx.compose.ui.graphics.CompositingStrategy.Offscreen else androidx.compose.ui.graphics.CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        if (grid.canScrollBackward) {
            val fade = 44 * s * density
            drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = fade),
                size = androidx.compose.ui.geometry.Size(size.width, fade), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        }
    }
