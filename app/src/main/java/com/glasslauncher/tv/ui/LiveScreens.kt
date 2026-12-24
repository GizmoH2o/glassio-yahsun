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
import androidx.compose.foundation.layout.heightIn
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
    @Volatile var following: LiveHome.Following? = null
    /** The News page's channels, as last read. */
    @Volatile var news: List<LiveHome.Airing> = emptyList()
    /** The Sport page's board (two days of sport in the guide), as last read: back on the page it shows at once. */
    @Volatile var sportBoard: List<LiveHome.Airing>? = null
    /** The classic Sport page's matches today, as last read. */
    @Volatile var sportToday: List<LiveHome.Airing> = emptyList()
    @Volatile var readAt = 0L
}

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
            LiveMemory.following = timed("Following page") { LiveHome.following(app) }
            if (app.settings.sportPage && app.settings.sportLook != "classic")
                LiveMemory.sportBoard = keepArt(LiveMemory.sportBoard, timed("Sport board") { LiveHome.sportBoard(app) })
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
private fun scoresChoice(ctx: Context, term: String, ask: (DialogState) -> Unit, done: () -> Unit): Pair<String, () -> Unit> {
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

/** Following: the next match of what you follow in a spotlight, then what you follow, then what's coming up. */
@Composable
fun FollowingScreen(app: GlassApp, downAsk: Int = 0, toTabs: FocusRequester? = null,
    /** On My List's page, under its filters: no heading of its own. */
    embedded: Boolean = false,
    /** The space above its first row (less on My List, under the filters). */
    top: Float = 34f, onClose: () -> Unit) {
    val s = LocalScale.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var team by remember { mutableStateOf<String?>(null) }
    var data by remember { mutableStateOf(LiveMemory.following) }
    var teamData by remember { mutableStateOf<LiveHome.Team?>(null) }
    var ready by remember { mutableStateOf(true) }
    var dialog by remember { mutableStateOf<DialogState?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var rev by remember { mutableIntStateOf(0) }
    var stopArmedAt by remember { mutableLongStateOf(0L) }
    /** The team whose page was just left: back on Following, the focus goes to its chip. */
    var cameFrom by remember { mutableStateOf<String?>(null) }
    // On My List, before the page under the filters changes (a team's page opens or closes, Today in sport): the focus
    // parked on the Following filter first. Else the chip it was on goes, Android gives the focus to the first filter (All),
    // and a filter taking the focus shows its list: My List went to All and the team's page never showed.
    val park: () -> Unit = { if (embedded) runCatching { toTabs?.requestFocus() } }
    val leaveTeam = { park(); cameFrom = team; team = null; teamData = null }
    // The Sport page (Settings): what's live and today's matches on this page itself, not behind Today in sport.
    val sport = app.settings.sportPage && !embedded
    // Its new design (Settings › Sport page design): a column of sports, Jump to, two days of the guide.
    val sportNew = sport && app.settings.sportLook != "classic"
    /** The Sport page's column: kept here, so a team's page and back keeps it. */
    var sportShow by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(SHOW_ALL) }
    var board by remember { mutableStateOf(LiveMemory.sportBoard) }
    LaunchedEffect(sportNew, team) {
        if (!sportNew || team != null) return@LaunchedEffect
        while (true) {
            val b = withContext(Dispatchers.IO) { keepArt(board, runCatching { timed("Sport board") { LiveHome.sportBoard(app) } }.getOrDefault(emptyList())) }
            board = b; LiveMemory.sportBoard = b; rev++
            // The shows' pictures, found a few at a time.
            repeat(4) {
                delay(2_500)
                if (withContext(Dispatchers.IO) { runCatching { LiveHome.fillArt(app, b) }.getOrDefault(false) }) rev++
            }
            delay(110_000)
        }
    }
    var sportToday by remember { mutableStateOf(LiveMemory.sportToday) }
    LaunchedEffect(sport, team) {
        if (!sport || sportNew || team != null) return@LaunchedEffect
        while (true) {
            sportToday = withContext(Dispatchers.IO) { runCatching { LiveHome.todayInSport(app) }.getOrDefault(emptyList()) }
            LiveMemory.sportToday = sportToday; rev++
            delay(120_000)
        }
    }
    var todayShown by remember { mutableStateOf(false) }
    /** Back from Today in sport: the focus on its chip again (not left on My List's filter). */
    val todayChip = remember { FocusRequester() }
    var wasToday by remember { mutableStateOf(false) }
    var crests by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val todayFocus = remember { FocusRequester() }
    var today by remember { mutableStateOf<List<LiveHome.Airing>?>(null) }
    var info by remember { mutableStateOf<com.glasslauncher.tv.live.LiveTeamInfo.Info?>(null) }
    BackHandler(enabled = dialog == null) { if (todayShown) { park(); todayShown = false } else if (team != null) leaveTeam() else onClose() }
    var kinds by remember { mutableStateOf<Map<String, com.glasslauncher.tv.live.LivePopular.Kind>>(emptyMap()) }
    LaunchedEffect(team) {
        info = null
        val t = team
        if (t != null) info = withContext(Dispatchers.IO) { runCatching { LiveHome.teamInfo(app, t) }.getOrNull() }
    }
    // Each followed one's crest (or logo) and kind: what's saved at once, then again once the new ones are looked up.
    LaunchedEffect(team, data?.terms) {
        if (team != null) return@LaunchedEffect
        val read: () -> Unit = {
            val terms = LiveHome.followed(app)
            crests = terms.associateWith { LiveHome.picture(app, it) }
            kinds = terms.associateWith { LiveHome.kind(app, it) }
        }
        withContext(Dispatchers.IO) { read() }
        withContext(Dispatchers.IO) { runCatching { LiveHome.findTeams(app) }; read() }
    }
    // A popular one followed or stopped: shown at once (by its key), till the page reads what's followed again.
    var picks by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    LaunchedEffect(data) {
        // Kept only while the page hasn't caught up with them yet.
        val now = data?.terms.orEmpty().map { com.glasslauncher.tv.live.LiveNames.key(it) }.toSet()
        picks = picks.filter { (k, on) -> (k in now) != on }
    }
    var popLeague by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var orderBy by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(data) { if (orderBy == null) data?.let { orderBy = it.terms.toList() } }
    LaunchedEffect(todayShown) {
        if (!todayShown && wasToday) { wasToday = false; focusFirst(todayChip) }
        if (todayShown) {
            wasToday = true
            // Today's matches as last read, at once (read again just after).
            today = LiveMemory.sportToday.ifEmpty { null }
            today = withContext(Dispatchers.IO) { timed("Today in sport") { LiveHome.todayInSport(app) } }.also { LiveMemory.sportToday = it }
            delay(120)
            runCatching { todayFocus.requestFocus() }
        }
    }
    LaunchedEffect(team, reload) {
        while (true) {
            val t = team
            val r = withContext(Dispatchers.IO) { LiveHome.ready(app) }
            if (t == null) data = withContext(Dispatchers.IO) { timed("Following page") { LiveHome.following(app) } }.also { LiveMemory.following = it }
            else teamData = withContext(Dispatchers.IO) { timed("team page") { LiveHome.team(app, t) } }
            ready = r
            rev++
            delay(60_000)
        }
    }
    // The live score (ESPN's boards, only for a followed team on air) read while the page is open.
    androidx.compose.runtime.DisposableEffect(Unit) {
        val watching = LiveHome.watchScores(app) { reload++ }
        onDispose { LiveHome.stopScores(app, watching) }
    }
    val first = remember { FocusRequester() }
    val chip = remember { FocusRequester() }
    // Down from the tabs: a press made while this page is up (not one counted before it came, as on My List's Following).
    val askedBefore = remember { downAsk }
    LaunchedEffect(downAsk) { if (downAsk > askedBefore) runCatching { first.requestFocus() } }
    LaunchedEffect(team, data != null, teamData != null) {
        val back = cameFrom
        if (team == null && back != null && data?.terms?.contains(back) == true) focusFirst(chip)
        // On My List the focus stays on its filters as it opens (Down goes in); a team's page still takes it.
        else if ((!embedded || team != null) && !(team == null && TabHandoff.holding(Screen.Following))) focusFirst(first)
    }
    val follow: () -> Unit = {
        dialog = TextEntry("Follow a team or a show", "", "Every match and episode in the guide shows here, with reminders when it starts.") { name ->
            if (name.isNotBlank()) scope.launch {
                withContext(Dispatchers.IO) { LiveHome.follow(app, name) }
                toast(ctx, "Following ${name.trim()}")
                delay(1_500); reload++      // its airings come in the background
            }
        }
    }
    val toggle: (LiveHome.Airing, Boolean) -> Unit = { a, remind ->
        scope.launch { toast(ctx, withContext(Dispatchers.IO) { LiveHome.toggle(app, a, remind) }); rev++ }
    }
    val watch: (LiveHome.Airing) -> Unit = { open(ctx, LiveHome.open(ctx, it.channel, false)) }
    val t = team
    val d = data
    val td = teamData
    val r = ready
    val shown = rev
    val armed = stopArmedAt != 0L && System.currentTimeMillis() - stopArmedAt < 5_000
    val followedKeys = remember(d?.terms) { d?.terms.orEmpty().map { com.glasslauncher.tv.live.LiveNames.key(it) }.toSet() }
    val kit = FollowKit(d?.terms.orEmpty(), crests, kinds, app.settings.followKinds, app.settings.followPopular, orderBy.orEmpty(),
        following = { term -> val k = com.glasslauncher.tv.live.LiveNames.key(term); picks[k] ?: (k in followedKeys) },
        pick = { term, name, also ->
            val k = com.glasslauncher.tv.live.LiveNames.key(term)
            val on = !(picks[k] ?: (k in followedKeys))
            picks = picks + (k to on)
            scope.launch {
                withContext(Dispatchers.IO) { if (on) LiveHome.followPopular(app, term, also) else LiveHome.unfollow(app, term) }
                toast(ctx, if (on) "Following $name" else "Stopped following $name")
                delay(if (on) 1_500 else 0); reload++      // a new one's airings come in the background
            }
        })
    // A TV in America: its leagues first (by its time zone: many TVs elsewhere are set to US English).
    val country = remember { if (java.util.TimeZone.getDefault().id.startsWith("America/")) "US" else "" }

    if (sportNew && t == null && !todayShown) {
        SportBoard(app, board, d, kit, shown, top, first, toTabs, downAsk, toggle, watch,
            openTeam = { stopArmedAt = 0; team = it }, follow = follow, menu = { dialog = it },
            show = sportShow, onShow = { sportShow = it }, cameFrom = cameFrom,
            country = country, popLeague = popLeague, onPopLeague = { popLeague = it })
        DialogHost(dialog) { dialog = null }
        return
    }
    // On My List, under its heading: its colour shows through.
    // A team's page starts at its top (its "‹ Following" there to take the focus), not where Following was scrolled to.
    val pageList = remember(t) { androidx.compose.foundation.lazy.LazyListState() }
    LivePage(s, top = top, state = pageList, bg = Color.Transparent) {
        if (todayShown) {
            header("Today in sport", "Live matches in the guide for the rest of today", s)
            val list = today
            if (list == null) { hint("Looking in the guide…", s); return@LivePage }
            if (list.isEmpty()) hint("Nothing live in the guide for the rest of today.", s)
            list.forEachIndexed { i, a ->
                item(key = "today:" + a.key()) {
                    EventRowView(a, s, shown, true, toggle, if (i == 0) Modifier.focusRequester(todayFocus) else Modifier) { watch(a) }
                }
            }
            return@LivePage
        }
        if (t == null) {
            if (!embedded) header(if (sport) "Sport" else "Following", if (!r) "Sign in to Live TV to see when your teams and shows are on"
                else if (sport) "Your teams, today's matches, what's live" else "The teams and shows you follow, from the TV guide", s)
            if (d == null) { if (embedded) hint("Looking in the guide…", s); return@LivePage }
            val spot = d.spot
            item(key = "spot") {
                if (spot != null) Spotlight(spot, s, shown, Modifier.fillMaxWidth().height((170 * s).dp).nav(up = toTabs).focusRequester(first)) { watch(spot) }
                else EmptyCardView(
                    if (d.terms.isEmpty()) "Follow your teams and shows" else "Nothing in the next hours",
                    if (d.terms.isEmpty()) "Choose a team or a show: every match shows here, with the live score, and a reminder before it starts."
                    else "Upcoming matches and episodes show here as soon as they're in the guide.",
                    s, Modifier.fillMaxWidth().height((120 * s).dp).nav(up = toTabs).focusRequester(first), onClick = follow,
                )
            }
            // Nothing followed yet: the popular ones first, to start with.
            val popularFirst = kit.popular && d.terms.isEmpty()
            if (popularFirst) popularRows(kit, s, true, country, popLeague, { popLeague = it }, Modifier)
            followedRows(kit, s, true,
                chipMod = { _, term -> if (term == cameFrom) Modifier.focusRequester(chip) else Modifier },
                open = { term -> park(); stopArmedAt = 0; team = term },
                onLong = { term ->
                    dialog = MenuDialog(term, listOf(
                        "Open" to { park(); stopArmedAt = 0; team = term },
                        scoresChoice(ctx, term, { dialog = it }) { reload++ },
                        "Stop following" to {
                            scope.launch { withContext(Dispatchers.IO) { LiveHome.unfollow(app, term) }; toast(ctx, "Stopped following $term"); reload++ }
                        },
                    ))
                },
                label = { term -> if (LiveHome.spoilerFree(ctx, term)) "$term · scores hidden" else term },
            ) { _ ->
                item(key = "more") { ChipView("+  Follow by name", s, Modifier, null, follow) }
                if (r && !sport) item(key = "today") { ChipView("Today in sport", s, Modifier.focusRequester(todayChip), null) { park(); todayShown = true } }
                if (r) item(key = "search") { ChipView("Search in Live TV", s, Modifier, null) { open(ctx, LiveHome.search(ctx)) } }
            }
            if (sport) {
                // Live now: every match on air (yours first), as cards; then what's yours later, the rest of today's, the replays.
                val now = System.currentTimeMillis()
                val taken = HashSet<String>().apply { spot?.let { add(it.key()) } }
                val live = (d.also + d.next + sportToday).filter { it.onNow(now) && taken.add(it.key()) }
                cardRow("Live now", live, s, true, shown, watch)
                eventRows("Also on", d.also.filter { taken.add(it.key()) }, s, false, shown, toggle, watch)
                val later = d.next.filter { taken.add(it.key()) }
                eventRows("Coming up", later, s, false, shown, toggle, watch)
                eventRows("Today in sport", sportToday.filter { taken.add(it.key()) }, s, true, shown, toggle, watch)
                eventRows("Replays and shows", d.shows, s, false, shown, toggle, watch)
            } else {
            eventRows("Also on", d.also, s, false, shown, toggle, watch)
            eventRows("Coming up", d.next, s, false, shown, toggle, watch)
            eventRows("Replays and shows", d.shows, s, false, shown, toggle, watch)
            }
            if (kit.popular && !popularFirst) popularRows(kit, s, true, country, popLeague, { popLeague = it }, Modifier)
        } else {
            // A show followed: its episodes, no scores to hide.
            val isShow = kinds[t] == com.glasslauncher.tv.live.LivePopular.Kind.SHOW
            header(t, "The next 7 days in the guide · Remind and Record at the right", s)
            item(key = "teamChips") {
                Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                    ChipView("‹  Following", s, Modifier.focusRequester(first), null) { leaveTeam() }
                    if (!isShow) scoresChoice(ctx, t, { dialog = it }) { reload++ }.let { (label, act) -> ChipView(label, s, Modifier, null, act) }
                    val recording = LiveHome.recordsMatches(ctx, t)
                    ChipView(if (isShow) (if (recording) "Recording every episode" else "Record every episode")
                        else if (recording) "Recording every match" else "Record every match", s, Modifier, null) {
                        val on = !LiveHome.recordsMatches(ctx, t)
                        scope.launch {
                            withContext(Dispatchers.IO) { LiveHome.setRecordsMatches(app, t, on) }
                            toast(ctx, if (on) (if (isShow) "Recording every episode · $t" else "Recording every match · $t") else "Reminders only · $t")
                            reload++
                        }
                    }
                    ChipView("Also called", s, Modifier, null) {
                        dialog = TextEntry("Also called", LiveHome.alsoCalled(ctx, t), "Other names it has in the guide, with commas between them") { names ->
                            scope.launch {
                                withContext(Dispatchers.IO) { LiveHome.setAlsoCalled(app, t, names) }
                                toast(ctx, "Names saved")
                                reload++
                            }
                        }
                    }
                    ChipView(if (armed) "OK again to stop following" else "Stop following", s, Modifier, null) {
                        val now = System.currentTimeMillis()
                        if (stopArmedAt == 0L || now - stopArmedAt > 5_000) stopArmedAt = now
                        else {
                            stopArmedAt = 0
                            scope.launch {
                                withContext(Dispatchers.IO) { LiveHome.unfollow(app, t) }
                                toast(ctx, "Stopped following $t")
                                park(); team = null; teamData = null; reload++
                            }
                        }
                    }
                }
            }
            if (td == null) { hint("Looking in the guide…", s); return@LivePage }
            if (td.matches.isEmpty() && td.shows.isEmpty()) hint(if (isShow) "Nothing in the next 7 days. Episodes show here as soon as they're in the guide."
                else "No matches in the next 7 days. They show here as soon as they're in the guide.", s)
            td.matches.forEach { a ->
                if (a.day.isNotEmpty()) section(a.day, s, "day:" + a.key())
                item(key = "m:" + a.key()) { EventRowView(a, s, shown, true, toggle) { watch(a) } }
            }
            eventRows(if (isShow) "Repeats" else "Replays and shows", td.shows, s, true, shown, toggle, watch)
            info?.let { teamInfoRows(it, s) }
        }
    }
    DialogHost(dialog) { dialog = null }
}

/** A team's page, under its matches: the match's stats and lineups, the table, results and fixtures. Each row can be selected, so the remote can scroll to it. */
private fun LazyListScope.teamInfoRows(info: com.glasslauncher.tv.live.LiveTeamInfo.Info, s: Float) {
    if (info.stats.isNotEmpty()) {
        section("Match stats", s, "stats")
        item(key = "statsHead") { InfoRow(s, info.homeName, "", info.awayName) }
        info.stats.forEach { st -> item(key = "stat:" + st.name) { InfoRow(s, st.home, st.name, st.away) } }
    }
    if (info.homeLineup.isNotEmpty() || info.awayLineup.isNotEmpty()) {
        section("Lineups", s, "lineups")
        if (info.homeLineup.isNotEmpty()) item(key = "lineupA") { InfoTextRow(s, info.homeName, info.homeLineup) }
        if (info.awayLineup.isNotEmpty()) item(key = "lineupB") { InfoTextRow(s, info.awayName, info.awayLineup) }
    }
    if (info.table.isNotEmpty()) {
        section(info.league.ifEmpty { "League table" }, s, "table")
        item(key = "tableHead") { TableRowView(s, "", "", info.columns, false, false) }
        info.table.forEach { r -> item(key = "tr:" + r.rank + r.team) { TableRowView(s, r.rank.toString(), r.team, r.numbers, r.mine, true) } }
    }
    if (info.results.isNotEmpty()) {
        section("Results", s, "results")
        info.results.forEach { g -> item(key = "res:" + g.start) { InfoTextRow(s, day(g.start), g.score) } }
    }
    if (info.fixtures.isNotEmpty()) {
        section("Fixtures", s, "fixtures")
        info.fixtures.forEach { g -> item(key = "fix:" + g.start) { InfoTextRow(s, day(g.start), g.title) } }
    }
}

private fun day(at: Long): String = Dates.shortDay(at)

@Composable
private fun InfoRow(s: Float, left: String, middle: String, right: String) {
    Focusable(Modifier.fillMaxWidth().height((30 * s).dp), (Ds.R_ROW * s).dp, onClick = {}, look = Look.ROW) { _ ->
        RawText(left, color = LocalTheme.current.ink, fontSize = (11 * s).sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = (14 * s).dp))
        RawText(middle, color = LocalTheme.current.text2, fontSize = (10 * s).sp, maxLines = 1, modifier = Modifier.align(Alignment.Center))
        RawText(right, color = LocalTheme.current.ink, fontSize = (11 * s).sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterEnd).padding(horizontal = (14 * s).dp))
    }
}

@Composable
private fun InfoTextRow(s: Float, label: String, text: String) {
    Focusable(Modifier.fillMaxWidth().height((30 * s).dp), (Ds.R_ROW * s).dp, onClick = {}, look = Look.ROW) { _ ->
        Row(Modifier.align(Alignment.CenterStart).padding(horizontal = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            RawText(label, color = LocalTheme.current.text2, fontSize = (10 * s).sp, maxLines = 1, modifier = Modifier.width((90 * s).dp))
            RawText(text, color = LocalTheme.current.ink, fontSize = (11 * s).sp, maxLines = 1)
        }
    }
}

@Composable
private fun TableRowView(s: Float, rank: String, team: String, numbers: Array<String>, mine: Boolean, selectable: Boolean) {
    val row: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            RawText(rank, color = LocalTheme.current.text2, fontSize = (10 * s).sp, maxLines = 1, modifier = Modifier.width((30 * s).dp))
            RawText(team, color = if (mine || !selectable) LocalTheme.current.ink else LocalTheme.current.text2, fontSize = (11 * s).sp,
                fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, modifier = Modifier.weight(1f))
            numbers.forEach { n ->
                RawText(n, color = if (selectable) LocalTheme.current.ink else LocalTheme.current.text2, fontSize = (10.5f * s).sp, maxLines = 1, modifier = Modifier.width((46 * s).dp))
            }
        }
    }
    if (!selectable) { Box(Modifier.fillMaxWidth().height((22 * s).dp), contentAlignment = Alignment.CenterStart) { row() }; return }
    Focusable(Modifier.fillMaxWidth().height((30 * s).dp), (Ds.R_ROW * s).dp, onClick = {}, look = Look.ROW) { _ ->
        Box(Modifier.align(Alignment.CenterStart)) { row() }
    }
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
                                RawText((if (ch.num > 0) "${ch.num}  " else "") + ch.name, color = LocalTheme.current.ink, fontSize = (10.5f * s).sp, maxLines = 2, fontWeight = FontWeight.Medium)
                                Text(ch.why, color = LocalTheme.current.text2, fontSize = (9 * s).sp, maxLines = 1)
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
                            RawText(ch.name!!, color = LocalTheme.current.ink, fontSize = (11 * s).sp, maxLines = 1, modifier = Modifier.weight(1f))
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
private val LocalRowScroll = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.gestures.BringIntoViewSpec?> { null }

/**
 * Right from a row's last card stays on it: the focus search found something up the page instead (My List's Films
 * filter, which then showed Films).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun Modifier.stopAtRowEnd(): Modifier = focusProperties {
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

private fun LazyListScope.eventRows(title: String, list: List<LiveHome.Airing>, s: Float, actions: Boolean, rev: Int,
                                    toggle: (LiveHome.Airing, Boolean) -> Unit, onOpen: (LiveHome.Airing) -> Unit) {
    if (list.isEmpty()) return
    section(title, s)
    list.forEach { a -> item(key = title + ":" + a.key()) { EventRowView(a, s, rev, actions, toggle) { onOpen(a) } } }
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

/**
 * What Following needs for its own rows: what's followed, each one's crest or logo and kind (Settings › Following by
 * kind), whether the popular ones are offered, and following or stopping one of them with one press.
 */
private class FollowKit(
    val terms: List<String>, val crests: Map<String, String>, val kinds: Map<String, com.glasslauncher.tv.live.LivePopular.Kind>,
    val byKind: Boolean, val popular: Boolean,
    /** What the popular ones are ordered by: what was followed as the page opened (one followed now doesn't move them under the focus). */
    val orderBy: List<String>,
    /** Whether something is followed now (a press shows at once, before the page reads it again). */
    val following: (String) -> Boolean,
    /** Follows it, or stops following it when it is (with its other names in the guide, for a league). */
    val pick: (term: String, name: String, also: String) -> Unit,
)

/** Following's kinds, in the page's order. */
private val FOLLOW_KINDS = listOf(
    com.glasslauncher.tv.live.LivePopular.Kind.TEAM to "Teams",
    com.glasslauncher.tv.live.LivePopular.Kind.LEAGUE to "Leagues & sports",
    com.glasslauncher.tv.live.LivePopular.Kind.SHOW to "Shows",
)

/** A row with its heading just above it (its count beside it, as the Sport page's rows have): one item, kept together. */
private fun LazyListScope.titledRow(key: String, title: String, count: Int, s: Float, content: @Composable () -> Unit) = item(key = key) {
    val t = LocalTheme.current
    Column {
        Row(Modifier.padding(top = (6 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            RawText(Lang.tr(title), color = t.ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold)
            if (count > 0) {
                Spacer(Modifier.width((8 * s).dp))
                RawText(count.toString(), color = t.ink.copy(alpha = 0.5f), fontSize = (12 * s).sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height((4 * s).dp))
        content()
    }
}

/** A row across the page: from edge to edge on Following ([wide]), in the right side on the Sport page. */
@Composable
private fun FollowRow(s: Float, wide: Boolean, content: LazyListScope.(first: Modifier) -> Unit) {
    if (wide) EdgeRow(s, (10 * s).dp, (6 * s).dp, content)
    else SportRow(s) { content(Modifier) }
}

/**
 * What's followed, a row for each kind (Teams with their crests, Leagues & sports with their logos, Shows), or one row
 * of everything (Following by kind off). [trailing] ends the last row (Follow by name, Today in sport…).
 */
private fun LazyListScope.followedRows(
    kit: FollowKit, s: Float, wide: Boolean,
    /** The modifier of a chip: the page's first ([i] 0 of the first row), the one to come back to. */
    chipMod: (first: Boolean, term: String) -> Modifier,
    open: (String) -> Unit, onLong: ((String) -> Unit)?, label: (String) -> String,
    trailing: LazyListScope.(firstChip: Boolean) -> Unit,
) {
    val groups = if (!kit.byKind) listOf("Following" to kit.terms)
        else FOLLOW_KINDS.map { (k, name) -> name to kit.terms.filter { (kit.kinds[it] ?: com.glasslauncher.tv.live.LivePopular.Kind.SHOW) == k } }
            .filter { it.second.isNotEmpty() }
            .ifEmpty { listOf("Following" to emptyList()) }
    groups.forEachIndexed { g, (name, list) ->
        titledRow("fr:$name", name, list.size, s) {
            FollowRow(s, wide) { restore ->
                items(list.size, key = { "t:" + list[it] }) { i ->
                    val term = list[i]
                    CrestChip(label(term), kit.crests[term].orEmpty(), s,
                        (if (i == 0) restore else Modifier).then(chipMod(g == 0 && i == 0, term)),
                        onLong?.let { l -> { l(term) } }) { open(term) }
                }
                if (g == groups.size - 1) trailing(list.isEmpty() && groups.size == 1)
            }
        }
    }
}

/**
 * The popular leagues and teams, to follow with one press: a row of leagues, then the teams of the league picked
 * above them (moving along the leagues' names changes the teams under them). A followed one has a tick.
 */
private fun LazyListScope.popularRows(
    kit: FollowKit, s: Float, wide: Boolean, country: String, picked: String, onPick: (String) -> Unit,
    /** The first league's tile: the page's first when nothing is followed. */
    firstMod: Modifier,
) {
    val leagues = com.glasslauncher.tv.live.LivePopular.ordered(country, kit.orderBy)
    titledRow("pop:l", "Popular leagues", 0, s) {
        FollowRow(s, wide) { restore ->
            items(leagues.size, key = { "pl:" + leagues[it].name }) { i ->
                val l = leagues[i]
                PickTile(l.name, l.sport, l.logo, kit.following(l.term), s, (if (i == 0) restore.then(firstMod) else Modifier)) {
                    kit.pick(l.term, l.name, l.also)
                }
            }
        }
    }
    val withTeams = com.glasslauncher.tv.live.LivePopular.withTeams(country, kit.orderBy)
    if (withTeams.isEmpty()) return
    val shown = withTeams.firstOrNull { it.name == picked } ?: withTeams[0]
    titledRow("pop:tl", "Popular teams", 0, s) {
        FollowRow(s, wide) { restore ->
            items(withTeams.size, key = { "ptl:" + withTeams[it].name }) { i ->
                val l = withTeams[i]
                LeagueTab(l.name, l.logo, l.name == shown.name, s, if (i == 0) restore else Modifier) { onPick(l.name) }
            }
        }
    }
    item(key = "pop:t") {
        FollowRow(s, wide) { restore ->
            // Keyed by the league too: another league's teams start at their first.
            items(shown.teams.size, key = { "pt:" + shown.name + ":" + shown.teams[it].name }) { i ->
                val team = shown.teams[i]
                PickTile(team.name, shown.name, team.crest, kit.following(team.term), s, if (i == 0) restore else Modifier) {
                    kit.pick(team.term, team.name, "")
                }
            }
        }
    }
}

/**
 * A league's name above the popular teams: moving onto it shows its teams (no OK needed); the one shown has its own
 * plate, the others are text, as tabs.
 */
@Composable
private fun LeagueTab(name: String, logo: String, on: Boolean, s: Float, modifier: Modifier, onShow: () -> Unit) {
    val t = LocalTheme.current
    Focusable(modifier.height((30 * s).dp).onFocusChanged { if (it.isFocused) onShow() }, (15 * s).dp, onClick = onShow, grow = 1.04f, look = Look.PLATE) { f ->
        if (on && f < 0.5f) Box(Modifier.matchParentSize().background(t.ink.copy(alpha = 0.12f)))
        Row(Modifier.align(Alignment.Center).padding(horizontal = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            if (logo.isNotEmpty()) {
                Box(Modifier.size((18 * s).dp).clip(RoundedCornerShape(50)).background(Color.White), contentAlignment = Alignment.Center) {
                    AsyncImage(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size((13 * s).dp))
                }
                Spacer(Modifier.width((7 * s).dp))
            }
            val ink = lerp(if (on) t.ink else t.ink.copy(alpha = 0.7f), t.selInk, f)
            RawText(name, color = ink, fontSize = (11 * s).sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        }
    }
}

/**
 * A popular league or team: its logo or crest on a white disc (dark crests stay seen on the dark page), its name, and
 * under it what it is, or Following (a tick at the corner too). OK follows it, or stops.
 */
@Composable
private fun PickTile(name: String, sub: String, picture: String, followed: Boolean, s: Float, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Focusable(modifier.width((118 * s * textGrow()).dp).height((148 * s * textGrow()).dp), (16 * s).dp, onClick = onClick, look = Look.ROW) { _ ->
        val t = LocalTheme.current
        Column(Modifier.fillMaxSize().padding(horizontal = (8 * s).dp, vertical = (12 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size((58 * s).dp).clip(RoundedCornerShape(50)).background(Color.White), contentAlignment = Alignment.Center) {
                if (picture.isNotEmpty()) AsyncImage(picture, null, contentScale = ContentScale.Fit, modifier = Modifier.size((40 * s).dp))
                else RawText(monogram(name), color = Color(0xFF1C1C1E), fontSize = (15 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Spacer(Modifier.height((9 * s).dp))
            RawText(name, color = t.ink, fontSize = (10.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis, lineHeight = (12.5f * s).sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height((2 * s).dp))
            // Followed: said in the text's own colour (the accent's red read as an error on the selected tile); the tick is the accent.
            RawText(if (followed) Lang.tr("Following") else Lang.tr(sub), color = if (followed) t.ink.copy(alpha = 0.85f) else t.ink.copy(alpha = 0.5f),
                fontSize = (8.5f * s).sp, fontWeight = if (followed) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (followed) Box(Modifier.align(Alignment.TopEnd).padding((8 * s).dp).size((18 * s).dp).clip(RoundedCornerShape(50)).background(accent),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.size((10 * s).dp)) {
                val p = Path().apply { moveTo(size.width * 0.12f, size.height * 0.55f); lineTo(size.width * 0.42f, size.height * 0.82f); lineTo(size.width * 0.9f, size.height * 0.2f) }
                drawPath(p, Color.White, style = Stroke(width = size.width * 0.18f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/** "MotoGP" → "MG", "Six Nations" → "SN": a tile with no logo. */
private fun monogram(name: String): String {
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
    Column(Modifier.width((168 * s).dp).onFocusChanged { focused = it.hasFocus }) {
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
        com.glasslauncher.tv.live.LiveMatchArt.of(ctx, m, onNow) { loaded++ }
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

/** The next match: the competition, the teams large, LIVE and the score (or when it starts), the channel. */
@Composable
private fun Spotlight(a: LiveHome.Airing, s: Float, rev: Int, modifier: Modifier, onClick: () -> Unit) {
    rev.hashCode()
    val now = System.currentTimeMillis()
    val on = a.start <= now
    Focusable(modifier, (20 * s).dp, onClick = onClick, grow = 1.02f) { _ ->
        if (a.art.isNotEmpty()) {
            Picture(a.art, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((420 * s).dp))
            Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((420 * s).dp)
                .background(Brush.horizontalGradient(listOf(Color(0xFF1E1E22), Color(0xFF1E1E22).copy(alpha = 0.55f), Color.Transparent))))
        }
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = (28 * s).dp)) {
            // The line under a match is "competition  ·  Also on …": the competition on top, the other channels below.
            val comp = a.sub.substringBefore("  ·  ").takeIf { !it.startsWith("Also on ") }.orEmpty()
            val also = a.sub.substringAfter("Also on ", "")
            Text(comp.ifEmpty { "FOLLOWING" }.uppercase(), color = Color.White.copy(alpha = 0.7f), fontSize = (9 * s).sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = (1.2f * s).sp, maxLines = 1)
            Spacer(Modifier.height((6 * s).dp))
            Text(a.teams.ifEmpty { a.title }, color = Color.White, fontSize = (28 * s).sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width((560 * s).dp))
            Spacer(Modifier.height((10 * s).dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (on) {
                    LivePill(s)
                    Spacer(Modifier.width((10 * s).dp))
                    Text(a.score.ifEmpty { "Started at ${LiveHome.time(a.start)}" }, color = Color.White,
                        fontSize = ((if (a.score.isEmpty()) 13 else 18) * s).sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Text("${LiveHome.day(a.start, now)}  ·  ${LiveHome.time(a.start)}   ·   ${LiveHome.until(a.start - now)}",
                        color = Color.White, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height((14 * s).dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (a.logo.isNotEmpty()) { Logo(a.logo, Modifier.size((36 * s).dp, (18 * s).dp)); Spacer(Modifier.width((8 * s).dp)) }
                Text(channelLine(a) + (if (also.isEmpty()) "" else "  ·  Also on $also"),
                    color = AppleSecondary, fontSize = (10 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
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

private suspend fun focusFirst(req: FocusRequester) {
    repeat(25) {
        delay(40)
        if (runCatching { req.requestFocus() }.getOrDefault(false)) return
    }
}

private fun channelLine(a: LiveHome.Airing) = (if (a.number > 0) "${a.number}  ·  " else "") + a.channelName

private fun open(ctx: Context, i: Intent) {
    try { ctx.startActivity(i) } catch (e: Exception) { toast(ctx, "Live TV couldn't open") }
}

/** Thin line glyphs, as the menu's. */
private fun DrawScope.liveGlyph(kind: String, c: Color) {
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
private object NearestScroll : androidx.compose.foundation.gestures.BringIntoViewSpec {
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


// MARK: - The Sport page, new design (Settings › Sport page design: New)

/** What the Sport page's column shows on the right: everything, what's live, your teams, or one sport. */
private const val SHOW_ALL = "all"
private const val SHOW_LIVE = "live"
private const val SHOW_TEAMS = "teams"

/** Live on the Sport page: on now, and not a match the boards say is over (FT: the slot runs on, or it's a replay). */
private fun liveNow(a: LiveHome.Airing, now: Long) = a.onNow(now) && a.match?.state != "post"

/** "49 games · 1 live". */
private fun gamesLine(list: List<LiveHome.Airing>, now: Long): String {
    val live = list.count { liveNow(it, now) }
    return "${list.size} " + (if (list.size == 1) "game" else "games") + if (live > 0) " · $live live" else ""
}

/**
 * The Sport page: a column of sports at the left (Live now, Your teams, All sports, then each sport with its games),
 * and at the right Jump to, the next big match, and rows: Live now, Starting soon, then a row per sport. Two days of
 * the guide's live broadcasts. OK on a live card watches it; on one still to come, sets or cancels its reminder.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SportBoard(
    app: GlassApp, board: List<LiveHome.Airing>?, d: LiveHome.Following?, kit: FollowKit, rev: Int, top: Float,
    first: FocusRequester, toTabs: FocusRequester?, downAsk: Int, toggle: (LiveHome.Airing, Boolean) -> Unit, watch: (LiveHome.Airing) -> Unit,
    openTeam: (String) -> Unit, follow: () -> Unit, menu: (DialogState) -> Unit,
    /** What the column shows (kept by the page, so a team's page and back keeps it), and the team just left (its chip takes the focus). */
    show: String, onShow: (String) -> Unit, cameFrom: String?,
    /** The popular teams' league picked (kept by the page), and the TV's country (a US TV: its leagues first). */
    country: String, popLeague: String, onPopLeague: (String) -> Unit,
) {
    rev.hashCode()
    val s = LocalScale.current
    val t = LocalTheme.current
    val scope = rememberCoroutineScope()
    val now = System.currentTimeMillis()
    val all = board.orEmpty()
    val sports = remember(all) { com.glasslauncher.tv.live.LiveSport.order(all.map { it.sport }.toSet()) }
    val bySport = remember(all) { all.groupBy { it.sport } }
    val list = when (show) {
        SHOW_ALL -> all
        SHOW_LIVE -> all.filter { liveNow(it, now) }
        SHOW_TEAMS -> emptyList()
        else -> bySport[show].orEmpty()
    }
    // The rows at the right, each a title and its cards.
    val soon = { l: List<LiveHome.Airing> -> l.filter { it.start > now && it.start - now < 3 * 3600_000L } }
    val rows: List<Pair<String, List<LiveHome.Airing>>> = when (show) {
        SHOW_TEAMS -> {
            // The next match and the ones after it ("also" is the next match again, on other channels).
            val mine = d?.let { listOfNotNull(it.spot) + it.next }.orEmpty().distinctBy { it.key() }
            listOf("Coming up" to mine, "Replays and shows" to d?.shows.orEmpty())
        }
        SHOW_ALL -> listOf("Live now" to list.filter { liveNow(it, now) }, "Starting soon" to soon(list)) + sports.map { it to bySport[it].orEmpty() }
        SHOW_LIVE -> sports.map { sp -> sp to list.filter { it.sport == sp } }
        else -> listOf("Live now" to list.filter { liveNow(it, now) }, "Starting soon" to soon(list)) +
            list.filter { it.start > now }.groupBy { LiveHome.day(it.start, now) }.map { (day, l) -> day to l }
    }.filter { it.second.isNotEmpty() }
    // The big card: a game on now (one with a picture first), else the next game (one with a picture, among those in the
    // next three hours), else anything. A
    // studio show hours away with a picture lost to the games on now before.
    val hero = if (show == SHOW_TEAMS) null else remember(list, rev) {
        val games = list.filter { LiveHome.isGame(it.title) }
        val live = games.filter { liveNow(it, now) }
        val next = games.filter { it.start > now }
        live.firstOrNull { it.art.isNotEmpty() || it.match != null } ?: live.firstOrNull()
            ?: next.filter { it.start - now < 3 * 3600_000L }.firstOrNull { it.art.isNotEmpty() || it.match != null } ?: next.firstOrNull()
            ?: list.firstOrNull { liveNow(it, now) } ?: list.firstOrNull()
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val rowFocus = remember { HashMap<String, FocusRequester>() }
    LaunchedEffect(show) { listState.scrollToItem(0) }
    // The guide takes a few seconds: once the big card is there, it takes the focus, unless you've moved somewhere already
    // (the tabs, the column of sports).
    var anyFocus by remember { mutableStateOf(false) }
    LaunchedEffect(board != null) {
        if (board != null && !anyFocus && cameFrom == null && !TabHandoff.holding(Screen.Following)) focusFirst(first)
    }
    // Back from a team's page: on its chip again.
    val backChip = remember { FocusRequester() }
    LaunchedEffect(cameFrom) { if (cameFrom != null && show == SHOW_TEAMS) focusFirst(backChip) }
    // Down from the tabs: back to the top of the page (the big card may have scrolled away) and onto it.
    val askedBefore = remember { downAsk }
    LaunchedEffect(downAsk) {
        if (downAsk <= askedBefore) return@LaunchedEffect
        listState.scrollToItem(0)
        focusFirst(first)
    }

    // Between the column and the right side, the moves are set: Left from anywhere on the right goes to the sport shown
    // (in view), Right from the column to the top of the right side. Left to itself, the search could pick a card or a
    // chip scrolled out of sight (the focus vanished).
    val sideState = androidx.compose.foundation.lazy.rememberLazyListState()
    val sideFocus = remember { FocusRequester() }
    val sideIndex = when (show) { SHOW_LIVE -> 1; SHOW_TEAMS -> 2; SHOW_ALL -> 4; else -> 5 + sports.indexOf(show).coerceAtLeast(0) }
    val toSide: () -> Unit = {
        scope.launch {
            // Scrolled only when the entry isn't all in view (it cut the column's "Sport" off for nothing).
            val info = sideState.layoutInfo
            val seen = info.visibleItemsInfo.firstOrNull { it.index == sideIndex }
            if (seen == null || seen.offset < info.viewportStartOffset || seen.offset + seen.size > info.viewportEndOffset)
                sideState.scrollToItem((sideIndex - 2).coerceAtLeast(0))
            focusFirst(sideFocus)
        }
    }
    val toRight: () -> Unit = { scope.launch { listState.scrollToItem(0); focusFirst(first) } }

    Row(Modifier.fillMaxSize().padding(top = (top * s).dp).onFocusChanged { anyFocus = it.hasFocus }) {
        // The column of sports: it moves only as far as needed (the page's pivot cut its "Sport" heading off).
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NearestScroll) {
        LazyColumn(
            Modifier.width((206 * s * textGrow()).dp).fillMaxHeight()
                .focusProperties { @Suppress("DEPRECATION") exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Right) { toRight(); FocusRequester.Cancel } else FocusRequester.Default } }
                .focusGroup(),
            state = sideState,
            contentPadding = PaddingValues(start = (MARGIN * s).dp, end = (12 * s).dp, bottom = (40 * s).dp),
            verticalArrangement = Arrangement.spacedBy((4 * s).dp),
        ) {
            item(key = "title") {
                Text("Sport", color = t.ink, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = (8 * s).dp))
            }
            item(key = "live") {
                SideRow("Live now", "", all.count { liveNow(it, now) }.takeIf { it > 0 }?.toString().orEmpty(), show == SHOW_LIVE, s, Modifier.nav(up = toTabs).mark(show == SHOW_LIVE, sideFocus)) { onShow(SHOW_LIVE) }
            }
            item(key = "teams") { SideRow(if (kit.byKind) "Following" else "Your teams", followedLine(kit), "", show == SHOW_TEAMS, s, Modifier.mark(show == SHOW_TEAMS, sideFocus)) { onShow(SHOW_TEAMS) } }
            item(key = "head") {
                Text("SPORTS", color = t.ink.copy(alpha = 0.5f), fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold,
                    letterSpacing = (1.2f * s).sp, modifier = Modifier.padding(start = (12 * s).dp, top = (12 * s).dp, bottom = (2 * s).dp))
            }
            // The guide still being read: no count yet, rather than "0 games" beside "Looking in the guide…".
            item(key = "all") { SideRow("All sports", if (board == null) "" else gamesLine(all, now), "", show == SHOW_ALL, s, Modifier.mark(show == SHOW_ALL, sideFocus)) { onShow(SHOW_ALL) } }
            items(sports.size, key = { "sp:" + sports[it] }) { i ->
                val sp = sports[i]
                SideRow(sp, gamesLine(bySport[sp].orEmpty(), now), "", show == sp, s, Modifier.mark(show == sp, sideFocus)) { onShow(sp) }
            }
        }
        }
        // What the column picked.
        val rowScroll = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
        CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides RowPivot, LocalRowScroll provides rowScroll) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .focusProperties { @Suppress("DEPRECATION") exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Left) { toSide(); FocusRequester.Cancel } else FocusRequester.Default } }
                    .focusGroup(),
                contentPadding = PaddingValues(end = (MARGIN * s).dp, bottom = (60 * s).dp),
                verticalArrangement = Arrangement.spacedBy((14 * s).dp),
            ) {
                if (board == null && show != SHOW_TEAMS) { item(key = "wait") { SportHint("Looking in the guide…", s) }; return@LazyColumn }
                // Following: what's followed by kind (nothing followed yet: the popular ones first, to start with).
                val popularFirst = show == SHOW_TEAMS && kit.popular && kit.terms.isEmpty()
                if (popularFirst) popularRows(kit, s, false, country, popLeague, onPopLeague, Modifier.focusRequester(first).nav(up = toTabs))
                if (show == SHOW_TEAMS) followedRows(kit, s, false,
                    chipMod = { isFirst, term ->
                        (if (isFirst) Modifier.focusRequester(first).nav(up = toTabs) else Modifier)
                            .then(if (term == cameFrom) Modifier.focusRequester(backChip) else Modifier)
                    },
                    open = openTeam, onLong = null, label = { it },
                ) { only -> item(key = "follow") { ChipView("+  Follow by name", s, (if (only && !popularFirst) Modifier.focusRequester(first) else Modifier).nav(up = toTabs), null, follow) } }
                // Jump to: each row's name and count; OK goes down to it. Off by default (Settings › Menu & themes › Sport's Jump to):
                // the column at the left lists the same sports with the same counts.
                if (app.settings.sportJump && show != SHOW_TEAMS && rows.size > 1) item(key = "jump") {
                    Column {
                        Text("JUMP TO", color = t.ink.copy(alpha = 0.5f), fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = (1.2f * s).sp, modifier = Modifier.padding(bottom = (6 * s).dp))
                        SportRow(s) {
                            items(rows.size, key = { "j:" + rows[it].first }) { i ->
                                val (name, l) = rows[i]
                                ChipView("$name  ${l.size}", s, Modifier.nav(up = toTabs), null) {
                                    scope.launch {
                                        listState.animateScrollToItem(i + 2)       // after Jump to and the big card
                                        delay(80)
                                        runCatching { rowFocus[name]?.requestFocus() }
                                    }
                                }
                            }
                        }
                    }
                }
                if (show != SHOW_TEAMS) item(key = "hero") {
                    // On the big card, the page at its top: Jump to above it stays in sight (after the focus's own scroll,
                    // which would undo it).
                    if (hero != null) Box(Modifier.onFocusChanged { if (it.hasFocus) scope.launch { delay(300); listState.animateScrollToItem(0) } }) { SportHero(hero, s, first, toggle, watch) }
                    else SportHint(if (show == SHOW_LIVE) "Nothing live in the guide right now." else "No live sport in the guide for the next two days.", s)
                }
                if (show == SHOW_TEAMS && rows.isEmpty() && kit.terms.isNotEmpty()) item(key = "none") {
                    SportHint(if (d?.terms.isNullOrEmpty()) "Follow a team: its matches show here, with a reminder before each one." else "Nothing for your teams in the guide yet.", s)
                }
                rows.forEach { (name, l) ->
                    // Keyed by what the column shows too: another sport's Live now row starts at its first card,
                    // not where the last one's was scrolled to.
                    item(key = "row:$show:$name") {
                        val req = rowFocus.getOrPut(name) { FocusRequester() }
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RawText(Lang.tr(name), color = t.ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width((8 * s).dp))
                                RawText(l.size.toString(), color = t.ink.copy(alpha = 0.5f), fontSize = (12 * s).sp, fontWeight = FontWeight.Medium)
                            }
                            Spacer(Modifier.height((6 * s).dp))
                            SportRow(s) {
                                items(l.size, key = { l[it].key() }) { i ->
                                    val a = l[i]
                                    ProgramCard(a, s, rev, a.onNow(System.currentTimeMillis()), if (i == 0) Modifier.focusRequester(req) else Modifier, onLong = {
                                        menu(MenuDialog(a.teams.ifEmpty { a.title }, listOfNotNull(
                                            "Watch ${a.channelName}" to { watch(a) },
                                            if (a.start > System.currentTimeMillis()) (if (a.remind) "Cancel the reminder" else "Remind me") to { toggle(a, true) } else null,
                                            (if (a.record) "Cancel the recording" else "Record") to { toggle(a, false) },
                                        )))
                                    }) { if (a.onNow(System.currentTimeMillis())) watch(a) else toggle(a, true) }
                                }
                            }
                        }
                    }
                }
                if (show == SHOW_TEAMS && kit.popular && !popularFirst) popularRows(kit, s, false, country, popLeague, onPopLeague, Modifier)
            }
        }
    }
}

/** "3 teams · 1 league · 2 shows" ("2 followed", one row of everything). */
private fun followedLine(kit: FollowKit): String {
    if (kit.terms.isEmpty()) return ""
    if (!kit.byKind) return "${kit.terms.size} followed"
    val n = { k: com.glasslauncher.tv.live.LivePopular.Kind -> kit.terms.count { (kit.kinds[it] ?: com.glasslauncher.tv.live.LivePopular.Kind.SHOW) == k } }
    val parts = listOf(
        // A no-break space: a line that wraps keeps "1 show" together.
        n(com.glasslauncher.tv.live.LivePopular.Kind.TEAM).let { if (it == 0) "" else "$it\u00A0" + (if (it == 1) "team" else "teams") },
        n(com.glasslauncher.tv.live.LivePopular.Kind.LEAGUE).let { if (it == 0) "" else "$it\u00A0" + (if (it == 1) "league" else "leagues") },
        n(com.glasslauncher.tv.live.LivePopular.Kind.SHOW).let { if (it == 0) "" else "$it\u00A0" + (if (it == 1) "show" else "shows") },
    ).filter { it.isNotEmpty() }
    return parts.joinToString(" · ")
}

/** The sports column's entry on show takes [req] (where Left from the right side goes). */
private fun Modifier.mark(on: Boolean, req: FocusRequester) = if (on) focusRequester(req) else this

/** A row of cards or chips across the right side, the selected one kept in view as everywhere in Live TV. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SportRow(s: Float, content: LazyListScope.() -> Unit) {
    val rowScroll = LocalRowScroll.current
    val body = @Composable {
        PrimeRow(Modifier.fillMaxWidth().stopAtRowEnd(), horizontalArrangement = Arrangement.spacedBy((12 * s).dp),
            contentPadding = PaddingValues(vertical = (6 * s).dp, horizontal = (4 * s).dp), content = content)
    }
    if (rowScroll != null) CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rowScroll) { body() } else body()
}

@Composable
private fun SportHint(text: String, s: Float) {
    Text(text, color = LocalTheme.current.text2, fontSize = (11 * s).sp, modifier = Modifier.padding(top = (10 * s).dp))
}

/** A line of the sports column: its name, a line under it ("49 games · 1 live"), a count at the right; the one shown marked. */
@Composable
private fun SideRow(name: String, sub: String, count: String, on: Boolean, s: Float, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = LocalTheme.current
    // A line under the name that doesn't fit ("1 team · 1 league · 1 show") takes a second line, not cut off.
    val minH = ((if (sub.isEmpty()) 32 else 40) * s).dp
    Focusable(modifier.fillMaxWidth().heightIn(min = minH), (if (appleMotion()) 16 * s else 10 * s).dp, onClick = onClick, grow = 1.02f, look = Look.PLATE, bare = true) { f ->
        val ink = lerp(if (on) t.ink else t.ink.copy(alpha = 0.78f), t.selInk, f)
        if (on && f < 0.5f) Box(Modifier.matchParentSize().background(t.ink.copy(alpha = if (appleMotion()) 0.18f else 0.10f)))
        Row(Modifier.fillMaxWidth().heightIn(min = minH).padding(horizontal = (12 * s).dp, vertical = (4 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(name, color = ink, fontSize = (11 * s).sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub.isNotEmpty()) Text(sub, color = ink.copy(alpha = 0.6f), fontSize = (8.5f * s).sp, maxLines = 2)
            }
            if (count.isNotEmpty()) Text(count, color = Color.White, fontSize = (8 * s).sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(LocalAccent.current).padding(horizontal = (6 * s).dp, vertical = (1.5f * s).dp))
        }
    }
}

/**
 * The big card: the picture at the left; at the right the sport, when it starts (or LIVE and the score), the match,
 * "Starts Today 17:30 · ends about 18:00", the channel it's on, and Remind me and Watch.
 */
@Composable
private fun SportHero(a: LiveHome.Airing, s: Float, first: FocusRequester, toggle: (LiveHome.Airing, Boolean) -> Unit, watch: (LiveHome.Airing) -> Unit) {
    val t = LocalTheme.current
    val now = System.currentTimeMillis()
    val on = a.onNow(now)
    // Taller with a larger text size (textGrow): at Larger its buttons were cut off at the bottom.
    Row(Modifier.fillMaxWidth().height((196 * s * textGrow()).dp).clip(RoundedCornerShape((18 * s).dp)).background(t.ink.copy(alpha = 0.07f))) {
        Box(Modifier.weight(1.1f).fillMaxHeight().background(CW_CARD)) {
            val m = matchOf(a)
            if (m != null) MatchArt(m, s, Modifier.fillMaxSize(), on)
            else if (a.art.isNotEmpty()) Picture(a.art, Modifier.fillMaxSize(), 960, 540)
            else if (a.logo.isNotEmpty()) Logo(a.logo, Modifier.fillMaxSize().padding((40 * s).dp))
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = (22 * s).dp, vertical = (18 * s).dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.sport.uppercase(), color = LocalAccent.current, fontSize = (8.5f * s).sp, fontWeight = FontWeight.Bold, letterSpacing = (1.2f * s).sp)
                Spacer(Modifier.width((10 * s).dp))
                if (on) {
                    LivePill(s)
                    if (a.score.isNotEmpty()) { Spacer(Modifier.width((8 * s).dp)); RawText(a.score, color = t.ink, fontSize = (11 * s).sp, fontWeight = FontWeight.SemiBold) }
                } else RawText(LiveHome.until(a.start - now).replaceFirstChar { it.uppercase() }, color = t.ink.copy(alpha = 0.85f), fontSize = (10 * s).sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height((8 * s).dp))
            RawText(a.teams.ifEmpty { a.title }, color = t.ink, fontSize = (20 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2,
                overflow = TextOverflow.Ellipsis, lineHeight = (23 * s).sp)
            Spacer(Modifier.height((6 * s).dp))
            val ends = if (a.end > a.start) " · " + Lang.tr("ends about") + " " + LiveHome.time(a.end) else ""
            RawText((if (on) Lang.tr("Started") + " " + LiveHome.time(a.start) else Lang.tr("Starts") + " " + LiveHome.day(a.start, now) + " " + LiveHome.time(a.start)) + ends,
                color = t.text2, fontSize = (9.5f * s).sp, maxLines = 1)
            Spacer(Modifier.height((8 * s).dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("On", color = t.text2, fontSize = (9 * s).sp)
                Spacer(Modifier.width((8 * s).dp))
                // The channel's logo as it is (no plate behind it), its name, and its country.
                if (a.logo.isNotEmpty()) {
                    Logo(a.logo, Modifier.size((34 * s).dp, (14 * s).dp))
                    Spacer(Modifier.width((6 * s).dp))
                }
                RawText(a.channelName, color = t.ink.copy(alpha = 0.8f), fontSize = (9 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (a.country.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(a.country, s) }
            }
            Spacer(Modifier.height((14 * s).dp))
            Row(horizontalArrangement = dsGap(s)) {
                if (on) DsButton("Watch", s, Modifier.focusRequester(first), primary = true) { watch(a) }
                else {
                    DsButton(if (a.remind) "Reminder set" else "Remind me", s, Modifier.focusRequester(first), primary = true) { toggle(a, true) }
                    DsButton("Watch channel", s) { watch(a) }
                }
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
                else if (rows == null) item(key = "wait") { SportHint("Getting the headlines…", s) }
                else item(key = "none") { SportHint(src.name + Lang.tr(" couldn't be reached. Check the TV's internet connection."), s) }
                if (channels.isNotEmpty()) item(key = "channels") {
                    Column {
                        NewsRowTitle("On now", channels.size, s)
                        SportRow(s) {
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
                            SportRow(s) {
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
