package com.glasslauncher.tv.ui

import androidx.compose.foundation.relocation.bringIntoViewRequester

import androidx.compose.animation.animateContentSize

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.AppEntry
import com.glasslauncher.tv.data.Airing
import com.glasslauncher.tv.data.AppsWatching
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.HeroPicks
import com.glasslauncher.tv.data.StreamLinks
import com.glasslauncher.tv.data.LiveCards
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.Collections
import com.glasslauncher.tv.data.ForYou
import com.glasslauncher.tv.data.Moods
import com.glasslauncher.tv.data.UpNext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/** The page's left edge, as the big picture's text (dp at 960 wide). */
internal const val EDGE = 40f
private const val ROW_GAP = 14f
// 136 (was 104): wide enough for its lines at the lifted small-text size (legibleSp), "Yesterday 9:00 AM  Out now" whole.
internal const val AIRING_W = 160f
private const val WATCH_W = 196f
private const val POSTER_W = 100f
/** A wide poster (Settings › Home › Posters on Home: Horizontal). */
private const val HOME_WIDE = 215f
private const val HOME_WIDE_H = HOME_WIDE * 9f / 16f
/** The rows that are charts: their titles have their place on them. */
private val CHARTS = setOf(Part.Trending, Part.RecFilms, Part.RecSeries)
/** A poster rested on opens up to this much wider (its picture on top, its details under it). */
private const val OPEN_W = 1.6f

/** The wide card (Settings › Home › Open card: Wide): as tall as a poster, as wide as a 16:9 picture of that height. */
internal const val WIDE_OPEN_W = 16f / 9f * 1.5f

/** The wide look's posters, this much larger than the classic ones. */
internal const val WIDE_POSTER = 1.25f

/** The line under a row of wide cards: Movie · Adventure · 2026 · 2h 53m (its IMDb rating after it, as a badge). */
internal fun wideFacts(item: HeroItem): List<String> = listOfNotNull(
    if (item.type.equals("movie", true)) "Movie" else "Series",
    item.genres.firstOrNull()?.substringBefore(" & ")?.trim()?.takeIf { it.isNotBlank() },
    item.year.take(4).takeIf { it.length == 4 },
    item.runtime.takeIf { it.isNotBlank() },
)
/** The accent: Settings › Home › Accent colour (Netflix's red unless another is picked). */
internal val RED: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalAccent.current
private val GREEN = Color(0xFF46D369)
private val IMDB = Color(0xFFF5C518)
internal val CARD = Color(0xFF1C1C1F)
/** The open poster card's lighter grey (Settings › Home › Card style), as on the streaming apps. */
private val CARD_LIGHT = Color(0xFF2A2A2D)

/** Which part of the page holds the focus: the big picture, or a row (in page order). */
private enum class Part { Hero, Airing, Watch, LiveNow, LiveSoon, ForYou, Movies, Series, Trending, RecFilms, RecSeries, Col1, Col2, Col3, Mine1, Mine2, Mine3, Mine4, Mine5, Mine6, Because, Added, Season, Quick, Apps, Inputs, Widgets }

/** Which of the big picture's titles Home is on, while another page is there in its place. */
private object HomeAt { var slide = 0 }

/**
 * The home screen: the big picture (a title's backdrop, logo, details, Play and + Library) over the whole page, then
 * rows — Airing this week, Continue watching, your library's Movies and Series — and your apps last. The page moves
 * up just enough to show the row you're in; the big picture follows the title selected in a row (Settings → Home).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomePage(
    app: GlassApp, s: Float, screenH: Float, visible: Boolean, paused: Boolean,
    heroFocus: FocusRequester, appsFocus: FocusRequester, folderFocus: FocusRequester,
    tileFocus: HashMap<String, FocusRequester>, movingPkg: String?, onMoveKey: (KeyEvent) -> Boolean,
    shownUrl: androidx.compose.runtime.State<String?>, tint: androidx.compose.runtime.State<Int?>, onBackdrop: (String?) -> Unit,
    onHeroFocus: (Boolean) -> Unit, onDialog: (DialogState) -> Unit,
    onAppMenu: (AppEntry) -> Unit, onFolder: () -> Unit, onFolderMenu: () -> Unit, onLibrary: () -> Unit,
    /** The trailer to play behind the big picture (null: none), and whether the last one has ended. */
    onTrailer: (String?, HeroItem?) -> Unit, trailerOver: Boolean,
    /** How far down the page is, 0 (the top) to 1: the top bar fades as it goes. */
    down: androidx.compose.runtime.MutableFloatState,
    /** How far up the page has moved, px (the page's picture goes up with it when it scrolls away). */
    pageOffset: androidx.compose.runtime.MutableFloatState,
    /** The tab bar's Home tab, where Up from the big picture goes (none in Kids mode). */
    tabFocus: FocusRequester,
    /** A title's page. */
    onTitle: (HeroItem) -> Unit,
    /** Goes up by one when Home's in front again after a title's page: the focus back where it was. */
    restoreFocus: Int,
    /** The Today page (Your day's card). */
    onToday: () -> Unit = {},
) {
    val settings = app.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val catalogTitles by app.catalogs.items.collectAsState()
    // Recommendations (Settings › Home): for whoever has no Nuvio or Stremio account signed in, or always.
    val recRows by app.recs.rows.collectAsState()
    val recsOn = app.recs.on(app.library.nuvio.connected || app.library.stremio.connected)
    // Settings › Home › Big picture shows: Recommendations only reads them even when their rows are off.
    val recsOnly = settings.heroSource == "recs"
    LaunchedEffect(recsOn, recsOnly) { if ((recsOn || recsOnly) && recRows.trending.isEmpty()) withContext(Dispatchers.IO) { runCatching { app.recs.refresh() } } }
    val enriched by app.catalogs.enrichedItems.collectAsState()
    val status by app.catalogs.status.collectAsState()
    val cwItems by app.cw.items.collectAsState()
    val liveCards by LiveCards.items.collectAsState()
    val appCards by AppsWatching.items.collectAsState()
    val airing by app.shelf.airing.collectAsState()
    val movies by app.shelf.movies.collectAsState()
    val series by app.shelf.series.collectAsState()
    val newEps by app.shelf.newEpisodes.collectAsState()
    // The big picture: the catalogs' titles; none, what's trending; both when Always is chosen; or the recommendations
    // only. None of those (no catalogs, and signed in): your own titles, what you're watching first.
    val catalogItems = remember(catalogTitles, recRows, recsOn, settings.recsMode, recsOnly, cwItems, movies, series, app.shelf.info.collectAsState().value.size) {
        HeroPicks.sources(catalogTitles, recRows.trending, recRows.films, recRows.series, recsOn, settings.recsMode == "always", recsOnly)
            .ifEmpty { if (recsOnly) emptyList() else HeroPicks.own(cwItems, movies.map(app.shelf::filled), series.map(app.shelf::filled)) }
    }
    @Suppress("UNUSED_VARIABLE") val infoRev = app.shelf.info.collectAsState().value.size
    val savedList by app.library.saved.collectAsState()
    val mineNow by app.library.mine.collectAsState()
    val ask = LocalAsk.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val lifeState by lifecycle.currentStateFlow.collectAsState()
    val resumed = lifeState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)

    // ── what the rows hold (Kids mode: no Continue watching or Airing, the library's family titles, the chosen apps)
    val kids = settings.kidsMode
    val watchItems = remember(liveCards, appCards, cwItems, enriched, newEps, settings.continueMode, settings.artChoice, settings.cwNewFirst, kids) {
        if (kids) emptyList()
        else if (settings.continueMode == "off") liveCards
        else {
            val cw = cwItems.map { c -> (enriched[c.key] ?: c).let { withArtwork(it, settings.artChoice, settings.artPick(it.key)) }.copy(progress = c.progress, sub = c.sub, source = c.source, episodeTitle = c.episodeTitle, watchedAt = c.watchedAt, upNext = c.upNext) }
            // One row: what's on now, then new episodes, then everything as you watched it.
            UpNext.order(liveCards, com.glasslauncher.tv.data.AppLists.joined(cw, appCards, app.cw.allFinished()), newEps.filterValues { it > 0 }.keys, settings.cwNewFirst)
        }
    }
    val kidsMovies = remember(movies, kids, infoRev) { if (kids) movies.filter { HeroPicks.isKids(app.shelf.filled(it)) } else movies }
    val kidsSeries = remember(series, kids, infoRev) { if (kids) series.filter { HeroPicks.isKids(app.shelf.filled(it)) } else series }
    val allAppsNow by app.apps.apps.collectAsState()
    val anyApps = remember(allAppsNow, kids, settings.kidsApps) {
        !kids || settings.kidsApps.toSet().let { ok -> app.apps.ordered(includeHidden = true).any { it.pkg in ok } }
    }
    // The TV's inputs in a row of their own (Apps & icons › Inputs in their own row); never in Kids mode.
    val inputsApart = settings.inputsRow && !kids
    val anyInputs = remember(allAppsNow, inputsApart, settings.hiddenApps) {
        inputsApart && app.apps.ordered().any { com.glasslauncher.tv.data.Inputs.isInput(it.pkg) }
    }
    val showAiring = !kids && settings.homeAiring && airing.isNotEmpty()
    val showMovies = settings.homeMovies && kidsMovies.isNotEmpty()
    val showSeries = settings.homeSeries && kidsSeries.isNotEmpty()
    // ── the widgets row (Settings › Home › Widgets): the weather's next days, the calendars' next events and Home
    // Assistant readings, read again while Home is on screen (the calendars every 10 minutes, the readings every half
    // minute); OK on a card reads them now. Kids mode: the weather only.
    var widgetBump by remember { mutableIntStateOf(0) }
    val weatherNow by app.weather.now.collectAsState()
    val weatherDays by app.weather.days.collectAsState()
    val calLinks = if (kids) emptyList() else settings.calLinks
    val agenda by produceState<com.glasslauncher.tv.data.HomeWidgets.Agenda?>(null, calLinks, visible, widgetBump) {
        if (calLinks.isEmpty()) { value = null; return@produceState }
        while (visible) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.glasslauncher.tv.data.HomeWidgets.agenda(app.http, calLinks) }
            delay(10 * 60_000L)
        }
    }
    val haIds = if (kids) emptyList() else settings.haEntities
    val readings by produceState(emptyList<com.glasslauncher.tv.data.HomeWidgets.Reading>(), haIds, settings.haBase, settings.haToken, visible, widgetBump) {
        if (haIds.isEmpty()) { value = emptyList(); return@produceState }
        while (visible) {
            val got = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.glasslauncher.tv.data.HomeWidgets.readings(settings.haBase, settings.haToken, haIds) }
            // None read (Home Assistant restarting, the Wi-Fi gone a moment): the last ones stay, the cards don't vanish.
            if (got.isNotEmpty() || value.none { it.id in haIds }) value = got
            delay(30_000L)
        }
    }
    val widgetNow by produceState(java.time.Instant.now()) { while (true) { delay(30_000L); value = java.time.Instant.now() } }
    // Your day (Settings › Home › Today page): at the glance row's front in the morning, what Today has.
    val todayCard = settings.todayPage && !settings.kidsMode && visible &&
        com.glasslauncher.tv.live.LiveToday.morning(widgetNow.toEpochMilli(), java.util.TimeZone.getDefault())
    val todayCounts by produceState<List<String>?>(null, todayCard, widgetBump) {
        while (todayCard) {
            val t = withContext(Dispatchers.IO) { runCatching { com.glasslauncher.tv.live.LiveHome.today(app) }.getOrNull() }
            val eps = app.cw.items.value.count { it.upNext }
            value = com.glasslauncher.tv.live.LiveToday.counts(t?.matches?.size ?: 0, (t?.shows?.size ?: 0) + eps, t?.recordings?.size ?: 0, t?.set?.size ?: 0)
            delay(5 * 60_000L)
        }
    }
    // Prayer times for the weather's city, worked out here (again each day, and when the city is found).
    val weatherFound by app.weather.found.collectAsState()
    val prayers = remember(settings.widgetPrayer, settings.prayerMethod, settings.prayerHanafi, weatherNow, app.weather.coords, widgetNow.atZone(java.time.ZoneId.systemDefault()).toLocalDate(), kids) {
        val at = app.weather.coords
        if (!settings.widgetPrayer || kids || at == null || settings.weatherCity.isBlank()) null else runCatching {
            val p = com.glasslauncher.tv.data.Prayer
            val day = java.time.LocalDate.now()
            p.today(at.first, at.second, settings.prayerMethod, settings.prayerHanafi, day) to p.today(at.first, at.second, settings.prayerMethod, settings.prayerHanafi, day.plusDays(1))[0]
        }.getOrNull()
    }
    val wifiCode = if (settings.widgetWifi && !kids) com.glasslauncher.tv.data.GuestWifi.code(app) else null
    val widgetKeys = buildList {
        if (todayCard) add("today")
        if (settings.widgetWeather && weatherNow != null && weatherDays.isNotEmpty()) add("weather")
        if (calLinks.isNotEmpty()) add("calendar")
        if (prayers != null) add("prayer")
        if (wifiCode != null) add("wifi")
        readings.forEach { add("ha:" + it.id) }
    }
    val showWidgets = settings.widgetsRow && widgetKeys.isNotEmpty()
    // The rows of recommendations (family titles only in Kids mode).
    fun forKids(l: List<HeroItem>) = if (kids) l.filter { HeroPicks.isKids(it) } else l
    val recTrending = if (recsOn) forKids(recRows.trending) else emptyList()
    val recFilms = if (recsOn) forKids(recRows.films) else emptyList()
    val recSeries = if (recsOn) forKids(recRows.series) else emptyList()
    var collections by remember { mutableStateOf<List<Pair<String, List<HeroItem>>>>(emptyList()) }
    LaunchedEffect(settings.homeCollections) {
        collections = if (settings.homeCollections) withContext(Dispatchers.IO) { runCatching { app.recs.collections() }.getOrDefault(emptyList()) } else emptyList()
    }
    val colParts = listOf(Part.Col1, Part.Col2, Part.Col3)
    // Your own rows, and the automatic ones: like the title you watched last, and what's short in your library.
    val mineList = if (settings.homeMine) Collections.parse(settings.myCollections) else emptyList()
    val auto = settings.homeAuto && !kids
    val lastSeen = cwItems.firstOrNull { it.id.startsWith("tt") }
    val becauseList by androidx.compose.runtime.produceState(emptyList<HeroItem>(), auto, lastSeen?.key) {
        val seen = lastSeen
        value = if (!auto || seen == null) emptyList() else withContext(Dispatchers.IO) { runCatching { app.recs.similar(seen) }.getOrDefault(emptyList()) }
    }
    // Because you added: titles like the one you added to My List last (not one you've watched lately).
    // (The lists have the newest first; one just added is kept here till its account shows it.)
    val nuvioNow by app.library.nuvioList.collectAsState()
    val stremioNow by app.library.stremioList.collectAsState()
    val lastAdded = (savedList.asSequence() + nuvioNow + stremioNow).firstOrNull { it.id.startsWith("tt") && it.key != lastSeen?.key }
    val addedList by androidx.compose.runtime.produceState(emptyList<HeroItem>(), auto, lastAdded?.key) {
        val a = lastAdded
        value = if (!auto || a == null) emptyList() else withContext(Dispatchers.IO) { runCatching { app.recs.similar(a) }.getOrDefault(emptyList()) }
            .filter { it.key != a?.key }.take(16).takeIf { it.size >= 4 }.orEmpty()
    }
    // For the season: Christmas films in December, Halloween in October, Valentine's, summer blockbusters.
    val seasonRow by androidx.compose.runtime.produceState<Pair<String, List<HeroItem>>?>(null, auto, settings.seasonMonth) {
        val m = settings.seasonMonth.takeIf { it in 1..12 } ?: (java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1)
        value = if (!auto) null else withContext(Dispatchers.IO) { runCatching { app.recs.seasonal(m) }.getOrNull() }
    }
    // Live TV on Home: what's on your favourites now and what starts soon, as Live TV's tab has them (every minute).
    var liveRev by remember { mutableIntStateOf(0) }
    val livePage by androidx.compose.runtime.produceState<com.glasslauncher.tv.live.LiveHome.Page?>(null, settings.homeLive, settings.menuLive, kids) {
        if (!settings.homeLive || !settings.menuLive || kids) { value = null; return@produceState }
        while (true) {
            val p = withContext(Dispatchers.IO) {
                runCatching { if (com.glasslauncher.tv.live.LiveHome.ready(app)) com.glasslauncher.tv.live.LiveHome.page(app) else null }.getOrNull()
            }
            value = p
            if (p != null) {
                if (withContext(Dispatchers.IO) { runCatching { com.glasslauncher.tv.live.LiveHome.fillFromProvider(app, p) }.getOrDefault(false) }) liveRev++
                if (withContext(Dispatchers.IO) { runCatching { com.glasslauncher.tv.live.LiveHome.fillArt(app, p) }.getOrDefault(false) }) liveRev++
            }
            delay(60_000)
        }
    }
    // For You: from the titles already here, worked out on the TV.
    val forYouOn = settings.homeForYou && !kids
    val forYouList = remember(forYouOn, cwItems, catalogItems, recRows, movies, series, settings.heroHidden, infoRev) {
        if (!forYouOn) emptyList() else {
            val mine = (movies + series).map { app.shelf.filled(it) }
            val pool = catalogItems + recRows.trending + recRows.films + recRows.series
            val hidden = settings.heroHidden.toSet()
            val taste = ForYou.taste(cwItems, mine, pool.filter { it.key in hidden }.distinctBy { it.key }, System.currentTimeMillis())
            val skip = hidden + cwItems.map { it.key } + mine.map { it.key } + app.cw.finishedKeys()
            ForYou.pick(pool, taste, skip).takeIf { it.size >= 4 }.orEmpty()
        }
    }
    val quickList = remember(movies, series, auto, infoRev) {
        if (!auto) emptyList() else Moods.pick((movies + series).map { app.shelf.filled(it) }, null, 30, emptySet(), false).takeIf { it.size >= 4 }.orEmpty()
    }
    val parts = buildList {
        if (showAiring) add(Part.Airing)
        if (watchItems.isNotEmpty()) add(Part.Watch)
        if (livePage?.onNow?.isNotEmpty() == true) add(Part.LiveNow)
        if (livePage?.soon?.isNotEmpty() == true) add(Part.LiveSoon)
        if (forYouList.isNotEmpty()) add(Part.ForYou)
        if (showMovies) add(Part.Movies)
        if (showSeries) add(Part.Series)
        if (recTrending.isNotEmpty()) add(Part.Trending)
        if (recFilms.isNotEmpty()) add(Part.RecFilms)
        if (recSeries.isNotEmpty()) add(Part.RecSeries)
        collections.indices.forEach { if (it < colParts.size) add(colParts[it]) }
        for (c in mineList) if (forKids(c.titles).isNotEmpty()) add(Part.valueOf(Collections.row(c.slot)))
        if (becauseList.isNotEmpty()) add(Part.Because)
        if (addedList.isNotEmpty()) add(Part.Added)
        if (seasonRow != null) add(Part.Season)
        if (quickList.isNotEmpty()) add(Part.Quick)
        if (anyApps) add(Part.Apps)
        if (anyInputs) add(Part.Inputs)
        if (showWidgets) add(Part.Widgets)
    }.let { present ->
        // As Settings › Home › Home rows arranges them: the big picture first, the rows in your order, without those off.
        // Offline: only what works without the internet (your rows, apps, inputs), not the rows it would fill.
        val off = settings.homeHidden.split(',').toSet() + if (com.glasslauncher.tv.data.Online.up.value) emptySet()
            else setOf("Trending", "RecFilms", "RecSeries", "ForYou", "Because", "Added", "Season", "Col1", "Col2", "Col3")
        listOf(Part.Hero) + com.glasslauncher.tv.data.HomeRows.order(settings.homeOrder)
            .mapNotNull { n -> present.firstOrNull { it.name == n } }.filter { it.name !in off }
    }
    val entry = remember { mutableStateMapOf<Part, FocusRequester>() }
    fun req(p: Part) = if (p == Part.Hero) heroFocus else if (p == Part.Apps) appsFocus else entry.getOrPut(p) { FocusRequester() }
    fun above(p: Part) = req(parts.getOrNull(parts.indexOf(p) - 1) ?: Part.Hero)
    // Home's rows as it first shows: the first few at once, the rest one a frame after (all at once, Glassio's first frame
    // took this TV 613 ms, most of it laying out rows far below the screen). Down never goes to one not made yet.
    var rowsMade by remember { androidx.compose.runtime.mutableIntStateOf(HOME_FIRST_ROWS) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }
        while (rowsMade < 64) { androidx.compose.runtime.withFrameNanos { }; rowsMade++ }
    }
    fun below(p: Part) = parts.getOrNull(parts.indexOf(p) + 1)?.takeIf { parts.indexOf(it) < rowsMade }?.let { req(it) } ?: FocusRequester.Cancel
    var inPart by remember { mutableStateOf(Part.Hero) }
    // Which row the selection is in, for its cards' sheets (move or hide the row from there).
    // Each row of titles, by its part: what See all opens.
    val rowLists = remember { HashMap<Part, Pair<String, List<HeroItem>>>() }
    androidx.compose.runtime.SideEffect {
        RowHere.name = if (inPart == Part.Hero) "" else inPart.name; RowHere.back = req(inPart)
        val l = rowLists[inPart]; RowHere.title = l?.first.orEmpty(); RowHere.items = l?.second.orEmpty(); RowHere.ranked = inPart in CHARTS && !kids
    }
    // Back from a title's page: where it was opened from.
    var titleFromPart by remember { mutableStateOf(Part.Hero) }
    val heroMore = remember { FocusRequester() }
    var fromMore by remember { mutableStateOf(false) }
    val toTitle: (HeroItem) -> Unit = { item -> titleFromPart = inPart; onTitle(item) }
    /** OK on a card: its page, or straight to playing (Settings › Home › OK on a card); with no player app, always its page. */
    val openCard: (HeroItem) -> Unit = { item ->
        if (settings.cardOk == "play" && NuvioLaunch.playable(ctx, settings)) com.glasslauncher.tv.data.VodCards.play(app, ctx, item) else toTitle(item)
    }
    LaunchedEffect(restoreFocus) { if (restoreFocus > 0) { delay(60); inPart = titleFromPart; runCatching { (if (fromMore) heroMore else req(titleFromPart)).requestFocus() }; fromMore = false } }
    // The row with the focus went (its last card taken out, a row turned off): the focus to the row below, else the
    // big picture, not lost.
    val partsNow = parts
    LaunchedEffect(partsNow) {
        if (inPart !in partsNow) {
            delay(50)
            val next = Part.entries.drop(inPart.ordinal + 1).firstOrNull { it in partsNow } ?: Part.Hero
            inPart = next
            runCatching { req(next).requestFocus() }
        }
    }

    // ── the big picture: the catalogs' titles in turn (HeroPicks: not the hidden ones, the season's first, Because you
    // watched among them, family ones only in Kids mode), or the title selected in a row. Picked from the catalogs' own
    // genres, not the fuller ones found later: those would reorder the slides while you look at them.
    // (Back from another tab: the title you left, still behind it all, not the first one's words over that picture.)
    var index by remember { mutableIntStateOf(HomeAt.slide) }
    androidx.compose.runtime.SideEffect { HomeAt.slide = index }
    val month = settings.seasonMonth.takeIf { it in 1..12 } ?: (java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1)
    val picks = remember(catalogItems, settings.heroHidden, kids, cwItems, settings.heroBecause, settings.heroSeasonal, month) {
        HeroPicks.pick(catalogItems, emptyMap(), settings.heroHidden.toSet(), kids, cwItems, settings.heroBecause, settings.heroSeasonal, month)
    }
    val slides = picks.slides
    // The big picture keeps its title when the slides are picked again (Continue watching changed while you watched,
    // say), and comes back on the title you opened (More info), never on another that took its place.
    var shownKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(slides) {
        val k = shownKey ?: return@LaunchedEffect
        val at = slides.indexOfFirst { it.key == k }
        if (at >= 0 && at != index.mod(slides.size.coerceAtLeast(1))) index = at
    }
    val slide = slides.getOrNull(index.mod(slides.size.coerceAtLeast(1)))
        ?.let { r -> (enriched[r.key] ?: r) }?.let { withArtwork(it, settings.artChoice, settings.artPick(it.key)) }
    // Which title is shown: kept as the index moves (not when the slides change under it: that's what's restored above).
    val slidesNow by androidx.compose.runtime.rememberUpdatedState(slides)
    LaunchedEffect(index, slides.isEmpty()) { slidesNow.getOrNull(index.mod(slidesNow.size.coerceAtLeast(1)))?.key?.let { shownKey = it } }
    var selected by remember { mutableStateOf<HeroItem?>(null) }
    // The selected title takes over the picture once you stop on it (not on every step along a row).
    var picked by remember { mutableStateOf<HeroItem?>(null) }
    val primeMotion = settings.primeMotion && !LocalReduceMotion.current
    LaunchedEffect(selected?.key) {
        val sel = selected
        if (sel == null) { picked = null; return@LaunchedEffect }
        // Prime Video's motion (Settings › Home › Motion): its picture fetched right away, and the new title's words and
        // picture come in at Prime Video's time, 300 ms after the press (Glassio's: the wait as before).
        if (primeMotion) {
            // Its details looked up during the wait, so the new words land at Prime Video's 300 ms.
            val enriching = launch { app.catalogs.enrich(sel) }
            // Stopped on it a moment (not just passing along the row): its picture prepared now (HomeScreen).
            delay(120)
            if (settings.homeFollow) FollowMotion.warm.value = withArtwork(app.shelf.filled(sel), settings.artChoice, settings.artPick(sel.key)).background
            // The selection lands about 50 ms after the press: 250 ms more is Prime Video's 300 ms.
            delay(130)
            picked = sel
            enriching.join()
        } else {
            delay(400)
            app.catalogs.enrich(sel)
            picked = sel
        }
    }
    val pickedFull = picked?.let { p ->
        val e = enriched[p.key]
        val base = app.shelf.filled(p)
        if (e == null) base else base.copy(background = e.background.ifBlank { base.background }, logo = e.logo.ifBlank { base.logo },
            overview = e.overview.ifBlank { base.overview }, rating = base.rating.ifBlank { e.rating }, genres = base.genres.ifEmpty { e.genres })
    }?.let { withArtwork(it, settings.artChoice, settings.artPick(it.key)) }
    val following = settings.homeFollow && inPart != Part.Hero && inPart != Part.Apps && pickedFull != null
    val hero = if (following) pickedFull else slide
    // The phone remote's: the title selected in a row, else the big picture's.
    androidx.compose.runtime.SideEffect { OnTv.home = selected.takeIf { inPart != Part.Hero && inPart != Part.Apps } ?: slide }
    // Prime Video's motion: this picture changes its way (HomeScreen reads it before its change starts).
    FollowMotion.url = if (following && primeMotion) hero?.background else null
    LaunchedEffect(hero?.background) { onBackdrop(hero?.background?.takeIf { it.isNotBlank() }) }
    // Hue lights (Settings › Hue lights): the room follows the picture on screen.
    HueDriver(app, hero, on = visible && !paused)
    // Its text changes with its picture (or after a moment, if the picture is slow). In steps (Settings › Home ›
    // Changing title): the words fade out while the next picture comes, then the new ones fade in over it.
    var textItem by remember { mutableStateOf<HeroItem?>(null) }
    val textA = remember { Animatable(1f) }
    val steps = settings.heroChange != "fade" && !LocalReduceMotion.current
    val quick = steps && settings.heroChange == "quick"
    // Prime Video's: the words of the title you're leaving fade out as you press (80 ms), before the next one's come in.
    LaunchedEffect(selected?.key) {
        val sel = selected ?: return@LaunchedEffect
        if (primeMotion && settings.homeFollow && inPart != Part.Apps && textItem != null && textItem?.key != sel.key)
            atOwnSpeed(settings.homeTvSpeed) { textA.animateTo(0f, tween(80, easing = androidx.compose.animation.core.LinearEasing)) }
    }
    LaunchedEffect(hero?.key, hero?.logo, hero?.overview) {
        val h = hero
        if (h == null || textItem == null || h.background.isBlank() || textItem?.key == h.key) { textItem = h; textA.snapTo(1f); return@LaunchedEffect }
        if (FollowMotion.url == h.background) {
            // Prime Video's, following a card (from recordings): the old words went out as the card was pressed (below);
            // the new ones come in now, 300 ms after it, over 120 ms, without waiting for the picture.
            textItem = h
            atOwnSpeed(settings.homeTvSpeed) { textA.animateTo(1f, tween(120, easing = CubicBezierEasing(0f, 0f, 0.58f, 1f))) }
            return@LaunchedEffect
        }
        if (quick) {
            // As on the streaming apps (measured from a recording): as the picture starts its crossfade (850 ms,
            // HomeScreen), the words fade out (200 ms, FastOutSlowIn); 420 ms into it the new words fade in (370 ms,
            // ease-out). Neither moves. The old words stay while the new picture is still on its way (never an empty
            // picture).
            kotlinx.coroutines.withTimeoutOrNull(1500) { androidx.compose.runtime.snapshotFlow { shownUrl.value }.first { it == h.background } }
            // At their own speed (HomeMotion), whatever the TV's animation speed, unless Follow the TV's is on.
            val shownAt = android.os.SystemClock.uptimeMillis()
            atOwnSpeed(settings.homeTvSpeed) { textA.animateTo(0f, tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            textItem = h
            delay((420 - (android.os.SystemClock.uptimeMillis() - shownAt)).coerceAtLeast(0))
            atOwnSpeed(settings.homeTvSpeed) { textA.animateTo(1f, tween(370, easing = CubicBezierEasing(0f, 0f, 0.58f, 1f))) }
            return@LaunchedEffect
        }
        if (!steps) {
            textA.snapTo(1f)
            kotlinx.coroutines.withTimeoutOrNull(1200) { androidx.compose.runtime.snapshotFlow { shownUrl.value }.first { it == h.background } }
            textItem = h
            return@LaunchedEffect
        }
        kotlinx.coroutines.coroutineScope {
            launch { textA.animateTo(0f, tween(300, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f))) }
            kotlinx.coroutines.withTimeoutOrNull(1200) { androidx.compose.runtime.snapshotFlow { shownUrl.value }.first { it == h.background } }
        }
        textItem = h
        delay((settings.transitionMs * 0.45f).toLong().coerceIn(120, 450))
        textA.animateTo(1f, tween(420, easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)))
    }
    // The slides around this one: details and pictures ready before you get there.
    LaunchedEffect(index, slides.size, settings.tmdbToken) {
        if (slides.isEmpty()) return@LaunchedEffect
        for (k in listOf(0, 1, -1, 2)) app.catalogs.enrich(slides[(index + k).mod(slides.size)])
        delay(300)
        val loader = coil3.SingletonImageLoader.get(ctx)
        for (k in listOf(1, -1)) {
            val n = slides[(index + k).mod(slides.size)].let { enriched[it.key] ?: it }
            if (n.background.isNotBlank()) loader.enqueue(ImageRequest.Builder(ctx).data(n.background).size(1920, 1080).build())
        }
    }
    // Its trailer (Settings › Home › Trailers): after a few seconds on the big picture with a title, behind it; any
    // move (another title, a row, another screen) stops it.
    // (The words' title is followed off the page's composition: read here, every change of title recomposed the page.)
    val trailerReady = TrailerGuard.allowed(ctx, settings.trailerMode) && inPart == Part.Hero && visible && !paused && resumed
    var trailerOn by remember { mutableStateOf(false) }
    // An opened poster card's trailer (Settings › Home › Trailer in the open card), while Home is in front: its own
    // choice, not the big picture's Trailers; still never on a TV where trailers keep failing (unless Trailers is On).
    val cardLook = CardLook(settings.cardOpenMs, settings.cardOpen != "staggered", settings.slowZoom in setOf("cards", "both"), settings.cardStyle != "dark", settings.homeTvSpeed,
        wide = settings.cardShape == "wide", sound = settings.cardTrailerSound)
    val cardTrailer = if (settings.cardTrailerSec > 0 && TrailerGuard.allowed(ctx, if (settings.trailerMode == "on") "on" else "auto") && visible && !paused && resumed) settings.cardTrailerSec else 0
    LaunchedEffect(trailerReady) {
        androidx.compose.runtime.snapshotFlow { textItem?.takeIf { trailerReady } }.distinctUntilChangedBy { it?.key }.collectLatest { restingOn ->
            onTrailer(null, null); trailerOn = false
            val t = restingOn ?: return@collectLatest
            delay(4_000)
            val id = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { trailerOf(app, t) }
            if (id == null) return@collectLatest
            trailerOn = true
            onTrailer(id, t)
        }
    }
    // On its own: the next title every few seconds while the big picture is selected (or nothing is); not while its
    // trailer plays (after it, on).
    LaunchedEffect(index, slides.size, settings.heroAutoplay, settings.heroIntervalSec, visible, paused, resumed, inPart, trailerOn, trailerOver) {
        if (settings.heroAutoplay && visible && !paused && resumed && slides.size > 1 && inPart == Part.Hero && (!trailerOn || trailerOver)) {
            delay(settings.heroIntervalSec * 1000L)
            // Not under a press (OK on More info as the next title comes would open that one instead).
            while (android.os.SystemClock.uptimeMillis() - app.lastKeyAt < 1_500) delay(250)
            SlideDir.dir = 1
            index++
        }
    }
    // Home pressed on the home screen: the first title, the big picture selected.
    val homeRev = app.homeRev.intValue
    var seenHome by remember { mutableIntStateOf(homeRev) }
    LaunchedEffect(homeRev) {
        if (homeRev != seenHome) {
            seenHome = homeRev
            index = 0
            delay(120); runCatching { heroFocus.requestFocus() }
        }
    }

    // ── where the page sits: up just enough for the row with the focus, the big picture's text fading as it goes
    val tops = remember { mutableStateMapOf<Part, Pair<Float, Float>>() }
    /** The apps grid's rows, top and bottom on the page; and the one with the focus. */
    val appRows = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var appRow by remember { mutableIntStateOf(0) }
    // Top Shelf (Settings › Home): in your apps, the one selected shows its titles in a band at the top, the apps under it.
    var shelfApp by remember { mutableStateOf<AppEntry?>(null) }
    /** The Apps folder is the one selected: its shelf is what's from any of its apps. */
    var shelfFolder by remember { mutableStateOf(false) }
    var shelfPicks by remember { mutableStateOf<List<HeroItem>>(emptyList()) }
    val shelfOn = settings.topShelf && !kids && inPart == Part.Apps
    LaunchedEffect(shelfApp?.pkg, shelfFolder, shelfOn) {
        val pkg = shelfApp?.pkg
        if (!shelfOn || (pkg == null && !shelfFolder)) { shelfPicks = emptyList(); return@LaunchedEffect }
        delay(250)      // not for each app passed on the way
        shelfPicks = withContext(Dispatchers.Default) {
            val more = (savedList + movies + series + catalogItems).map { enriched[it.key] ?: it }
            if (pkg != null) com.glasslauncher.tv.data.TopShelf.picks(pkg, watchItems, more)
            else com.glasslauncher.tv.data.TopShelf.picksForAll(app.apps.ordered(includeHidden = true).map { it.pkg }.toSet(), watchItems, more)
        }
    }
    val offset = remember { Animatable(0f) }
    val reduceMotion = LocalReduceMotion.current
    val scrollAway = settings.heroScroll == "away"
    val screenPx = screenH * density
    val spot = if (inPart == Part.Apps && appRow > 0) appRows[appRow] else tops[inPart]?.let { t ->
        // The apps' first row: from the "Apps" title to that row's bottom.
        if (inPart == Part.Apps) appRows[0]?.let { r -> t.first to r.second } ?: t else t
    }
    val shelfPx = screenH * SHELF_H * density
    LaunchedEffect(inPart, spot, screenPx, scrollAway, shelfOn) {
        val (top, bottom) = spot ?: return@LaunchedEffect
        // The row as low on the screen as it fits, so what's above it shows (the big picture, back at the first row);
        // a row taller than the screen from its top.
        val margin = 26 * s * density
        // Scrolls away (Settings › Home › Going down the page): past the first row, the row comes to the top and the
        // big picture goes up and off with the page, as on the streaming apps.
        val toTop = scrollAway && inPart != Part.Hero && inPart != parts.getOrNull(1)
        // Top Shelf: the apps' row just under its band.
        val target = if (inPart == Part.Hero) 0f else if (shelfOn) (top - shelfPx).coerceAtLeast(0f) else if (toTop) (top - 70 * s * density).coerceAtLeast(0f)
            else minOf(bottom - screenPx + margin, top - 70 * s * density).coerceAtLeast(0f)
        // Prime Video's motion: 400 ms on its own curve (measured from recordings); Glassio's: 420 ms, settling slowly.
        if (reduceMotion) offset.snapTo(target)
        else if (settings.primeMotion) atOwnSpeed(settings.homeTvSpeed) { offset.animateTo(target, tween(PRIME_PAGE_MS, easing = PrimePageEasing)) }
        else offset.animateTo(target, tween(420, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)))
    }
    val heroH = screenH * 0.66f
    LaunchedEffect(Unit) { androidx.compose.runtime.snapshotFlow { offset.value }.collect { down.floatValue = (it / (40 * s * density)).coerceIn(0f, 1f); pageOffset.floatValue = it } }

    // Back: from a row to the first row, from there to the big picture (then, as before, the screensaver if set).
    val firstRow = parts.getOrNull(1)
    BackHandler(enabled = visible && movingPkg == null && inPart != Part.Hero && inPart != firstRow) { runCatching { firstRow?.let { req(it).requestFocus() } } }
    BackHandler(enabled = visible && movingPkg == null && inPart != Part.Hero && inPart == firstRow) { runCatching { heroFocus.requestFocus() } }

    val defaultSpec = LocalBringIntoViewSpec.current
    Box(Modifier.fillMaxSize().clipToBounds()) {
        // Further down the page the picture darkens, so the rows read over it.
        // In the title's colour, when it has one. Followed off the page's composition and read only while drawing: the
        // colour changes as each new picture comes in, and read here it recomposed the whole page at that moment
        // (a TV stalled up to a quarter of a second, mid-crossfade).
        val pageColor = remember { androidx.compose.animation.Animatable(tint.value?.let { Color(it) } ?: Color(0xFF0B0B0D)) }
        LaunchedEffect(reduceMotion) {
            androidx.compose.runtime.snapshotFlow { tint.value }.collectLatest { t ->
                val c = t?.let { Color(it) } ?: Color(0xFF0B0B0D)
                if (reduceMotion) pageColor.snapTo(c) else pageColor.animateTo(c, tween(600))
            }
        }
        if (scrollAway) {
            // The picture goes up with the page (HomeScreen moves it): under it, the page's own dark colour.
            // Going down, the picture's lower part (never quite dark) gives way to the page's colour, so the rows
            // read on a plain dark page, as on the streaming apps.
            Box(Modifier.fillMaxSize().drawBehind {
                val f = (offset.value / (0.3f * size.height)).coerceIn(0f, 1f)
                if (f <= 0f) return@drawBehind
                val edge = size.height * (1f - 0.25f * f) - offset.value
                val fadeH = size.height * 0.3f * f
                val c = pageColor.value
                if (edge > 0f) drawRect(Brush.verticalGradient(0f to c.copy(alpha = 0f), 1f to c, startY = edge - fadeH, endY = edge),
                    topLeft = Offset(0f, (edge - fadeH).coerceAtLeast(0f)), size = Size(size.width, edge - (edge - fadeH).coerceAtLeast(0f)))
                val y = edge.coerceAtLeast(0f)
                if (y < size.height) drawRect(c, topLeft = Offset(0f, y), size = Size(size.width, size.height - y))
            })
        } else Box(Modifier.fillMaxSize().graphicsLayer { alpha = (offset.value / (heroH * density * 0.6f)).coerceIn(0f, 0.72f) }.drawBehind { drawRect(pageColor.value) })
        // Nothing scrolls by itself: the page moves (above) and each row scrolls along (its own default).
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoPageScroll) {
            Column(
                Modifier.fillMaxWidth().layout { m, c ->
                    val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    layout(p.width, c.maxHeight) { p.placeWithLayer(0, 0) { translationY = -offset.value } }
                },
            ) {
                // ── the big picture
                Box(Modifier.fillMaxWidth().height(heroH.dp).onGloballyPositioned { tops[Part.Hero] = it.positionInParent().y to it.positionInParent().y + it.size.height }) { Isolated {
                    // Its own scope: a new title's words recompose this, not the whole page under it.
                    val shown = textItem
                    LaunchedEffect(shown?.key) {
                        val t = shown ?: return@LaunchedEffect
                        delay(700)
                        withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.glasslauncher.tv.data.TitleDetails.load(app.http, t) } }
                    }
                    // Scrolling away, the words go up with the picture as they are; staying, they fade over it.
                    val fade = { if (scrollAway) 1f else (1f - offset.value / (heroH * density * 0.55f)).coerceIn(0f, 1f) }
                    if (shown != null) {
                        HeroText(app, shown, s, com.glasslauncher.tv.data.Library.among(mineNow, shown), heroFocus,
                            down = parts.getOrNull(1)?.let { req(it) } ?: FocusRequester.Cancel,
                            up = if (kids) FocusRequester.Default else tabFocus,
                            onFocus = { f -> if (f) { inPart = Part.Hero; selected = null }; onHeroFocus(f) },
                            onPrev = { app.navAt = System.currentTimeMillis(); SlideDir.dir = -1; index-- },
                            onNext = { app.navAt = System.currentTimeMillis(); SlideDir.dir = 1; index++ },
                            moreFocus = heroMore,
                            onMore = { fromMore = true; shownKey = shown.key; toTitle(shown) },
                            // No app that plays titles on this TV: its page (its trailer, any streaming app it's on).
                            onPlay = { if (NuvioLaunch.playable(ctx, settings)) NuvioLaunch.open(ctx, settings, app.http, shown) else toTitle(shown) },
                            onSave = {
                                if (com.glasslauncher.tv.data.Library.among(app.library.mine.value, shown)) ask(leaveMyList(app, ctx, shown))
                                else { app.library.add(shown); toast(ctx, "Added to My List · ${shown.name}") }
                            },
                            // Hold OK: Not interested (it leaves the big picture), or another picture for it.
                            onArt = hold@{
                                if (kids) return@hold
                                val nextPicture = {
                                    val base = enriched[shown.key] ?: shown
                                    val options = artOptions(base)
                                    if (options.size < 2) toast(ctx, "No other pictures for ${shown.name} (add a TMDB token for more)")
                                    else {
                                        val cur = options.indexOf(shown.background).coerceAtLeast(0)
                                        settings.setArtPick(shown.key, options[(cur + 1) % options.size])
                                        toast(ctx, "Picture ${(cur + 1) % options.size + 1} of ${options.size} · ${shown.name}")
                                    }
                                }
                                onDialog(MenuDialog(shown.name, listOf(
                                    "Open" to { fromMore = true; shownKey = shown.key; toTitle(shown) },
                                    "Another picture" to nextPicture,
                                    "Not interested" to {
                                        settings.heroHidden = (settings.heroHidden + shown.key).distinct()
                                        toast(ctx, "${shown.name} won't show here again (Settings › Home to bring it back)")
                                    },
                                ), picture = shown.poster.ifBlank { shown.background }, sub = sheetSub(shown), common = true, card = true, wide = shown.background, logo = shown.logo,
                                    shape = if (shown.poster.isBlank()) MenuArt.WIDE else MenuArt.POSTER))
                            },
                            reason = if (shown.key == slide?.key) picks.reasons[shown.key]?.replace("Because you watched", Lang.tr("Because you watched")) else null,
                            steps = steps,
                            modifier = Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = fade() * textA.value })
                        if (slides.size > 1 && hero == slide) Dashes(slides.size, index.mod(slides.size), s,
                            Modifier.align(Alignment.BottomEnd).padding(end = (EDGE * s).dp, bottom = (12 * s).dp).graphicsLayer { alpha = fade() })
                    } else if (kids) {
                        // Kids mode with no family title in the catalogs: a line, never the setup steps (they lead to Settings).
                        Text("Nothing to watch here yet", color = Color.White.copy(alpha = 0.85f), fontSize = (16 * s).sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = (EDGE * s).dp, bottom = (20 * s).dp)
                                .focusRequester(heroFocus).focusProperties { this.down = parts.getOrNull(1)?.let { req(it) } ?: FocusRequester.Cancel }
                                .onFocusChanged { if (it.isFocused) inPart = Part.Hero; onHeroFocus(it.isFocused) }.tvPress(onKey = backKey(), onClick = {}))
                    } else {
                        EmptyHero(app, status, s, heroFocus, parts.getOrNull(1)?.let { req(it) } ?: FocusRequester.Cancel,
                            Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = fade() }) { f -> if (f) inPart = Part.Hero; onHeroFocus(f) }
                    }
                } }
                @Composable fun section(part: Part, title: String, note: String = "", content: @Composable () -> Unit) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = (ROW_GAP * s).dp)
                            .onGloballyPositioned { tops[part] = it.positionInParent().y to it.positionInParent().y + it.size.height }
                            .onFocusChanged { if (it.hasFocus) inPart = part },
                    ) {
                        Row(Modifier.padding(start = (EDGE * s).dp, bottom = (6 * s).dp), verticalAlignment = Alignment.Bottom) {
                            val own = com.glasslauncher.tv.data.HomeRows.name(settings.homeNames, part.name)
                            if (own.isNotEmpty()) RawText(own, color = Color.White, fontSize = (12.5f * s).sp, fontWeight = FontWeight.Bold)
                            else Text(title, color = Color.White, fontSize = (12.5f * s).sp, fontWeight = FontWeight.Bold)
                            // (Motion › Apple TV: the heading alone, as on Apple TV.)
                            if (note.isNotBlank() && !appleMotion()) {
                                Spacer(Modifier.width((8 * s).dp))
                                Text(note, color = Color.White.copy(alpha = 0.5f), fontSize = (7.5f * s).sp, modifier = Modifier.padding(bottom = (1.5f * s).dp))
                            }
                        }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides defaultSpec, LocalInPrimeRow provides primeMotion) { content() }
                    }
                }
                val airingRow: @Composable () -> Unit = {
                if (showAiring) section(Part.Airing, "Airing this week", "New episodes of shows in your library") {
                    CardRow(s, req(Part.Airing), above(Part.Airing), below(Part.Airing), airing.map { it.item.key + ":" + it.episode.season + ":" + it.episode.episode }) { i, mod ->
                        val a = airing[i]
                        AiringCard(a, s, mod.onTv(a.item), onFocused = { selected = a.item }, onOpen = { openCard(a.item) },
                            onHold = { onDialog(titleMenu(app, ctx, a.item, scope, onDialog, toTitle, home = true)) })
                    }
                }
                }
                val watchRow: @Composable () -> Unit = {
                if (watchItems.isNotEmpty()) section(Part.Watch, "Continue watching") {
                    CardRow(s, req(Part.Watch), above(Part.Watch), below(Part.Watch), watchItems.map { it.key }) { i, mod ->
                        val item = watchItems[i]
                        WatchCard(item, newEps[item.key] ?: 0, s, mod.onTv(item), onFocused = { selected = if (LiveCards.isLive(item) || AppsWatching.isIt(item)) null else item },
                            // Settings › Home › OK on Continue watching: resume in its app, else as the other cards.
                            onOpen = {
                                if (LiveCards.isLive(item)) LiveCards.open(ctx, item)
                                else if (AppsWatching.isIt(item)) AppsWatching.open(ctx, item)
                                else if (settings.cwOk == "resume" && com.glasslauncher.tv.data.VodCards.isIt(item)) com.glasslauncher.tv.data.VodCards.resume(app, item) { openCard(item) }
                                else if (settings.cwOk == "resume" && NuvioLaunch.playable(ctx, settings)) NuvioLaunch.resume(ctx, settings, app.http, item)
                                else openCard(item)
                            },
                            onHold = { watchMenu(app, ctx, scope, item, onDialog, toTitle) })
                    }
                }
                }
                // ── your library
                @Composable fun posters(part: Part, title: String, list: List<HeroItem>) = section(part, title) {
                    val row = remember { RowOpen() }.takeIf { settings.cardKeepOpen }
                    var rowItem by remember { mutableStateOf<HeroItem?>(null) }
                    CardRow(s, req(part), above(part), below(part), list.map { it.key } + "__all__") { i, mod ->
                        if (i == list.size) SeeAllCard(s, mod, when { settings.homePosters == "wide" -> HOME_WIDE_H; cardLook.wide && settings.homeExpand -> POSTER_W * WIDE_POSTER * 1.5f; else -> POSTER_W * 1.5f }, onLibrary)
                        else {
                            val item = list[i]
                            PosterCard(app.shelf.filled(item), s, settings.homeExpand, mod, trailerSec = cardTrailer, app = app, look = cardLook, row = row, flat = settings.homePosters == "wide",
                                beside = { listOfNotNull(list.getOrNull(i - 1), list.getOrNull(i + 1)).map { app.shelf.filled(it) } }, onFocused = { selected = item; rowItem = item },
                                onOpen = { openCard(item) },
                                onHold = { if (!kids) onDialog(titleMenu(app, ctx, item, scope, onDialog, toTitle, home = true)) })
                        }
                    }
                    if ((cardLook.wide || settings.homePosters == "wide") && settings.homeExpand) WideDetails(rowItem?.let { app.shelf.filled(it) }, inPart == part, s)
                }
                // ── your own rows
                @Composable fun mine(part: Part, c: com.glasslauncher.tv.data.MyCollection) = section(part, c.name) {
                    val list = forKids(c.titles)
                    val row = remember { RowOpen() }.takeIf { settings.cardKeepOpen }
                    var rowItem by remember { mutableStateOf<HeroItem?>(null) }
                    CardRow(s, req(part), above(part), below(part), list.map { it.key }) { i, mod ->
                        val item = list[i]
                        PosterCard(app.shelf.filled(item), s, settings.homeExpand, mod, trailerSec = cardTrailer, app = app, look = cardLook, row = row, flat = settings.homePosters == "wide",
                                beside = { listOfNotNull(list.getOrNull(i - 1), list.getOrNull(i + 1)).map { app.shelf.filled(it) } }, onFocused = { selected = item; rowItem = item }, onOpen = { openCard(item) },
                            onHold = { if (!kids) onDialog(titleMenu(app, ctx, item, scope, onDialog, toTitle, from = c, home = true)) })
                    }
                    if ((cardLook.wide || settings.homePosters == "wide") && settings.homeExpand) WideDetails(rowItem?.let { app.shelf.filled(it) }, inPart == part, s)
                }
                // ── recommendations
                @Composable fun recs(part: Part, title: String, list: List<HeroItem>, note: String = "") = section(part, title, note) {
                    // (Kids mode leaves titles out: a place would be missing.)
                    val ranked = part in CHARTS && !kids
                    rowLists[part] = title to list
                    val row = remember { RowOpen() }.takeIf { settings.cardKeepOpen }
                    var rowItem by remember { mutableStateOf<HeroItem?>(null) }
                    CardRow(s, req(part), above(part), below(part), list.map { it.key }) { i, mod ->
                        val item = list[i]
                        PosterCard(app.shelf.filled(item), s, settings.homeExpand, mod, trailerSec = cardTrailer, app = app, look = cardLook, row = row, place = if (ranked) chartPlace(i) else 0, flat = settings.homePosters == "wide",
                                beside = { listOfNotNull(list.getOrNull(i - 1), list.getOrNull(i + 1)).map { app.shelf.filled(it) } }, onFocused = { selected = item; rowItem = item }, onOpen = { openCard(item) },
                            onHold = { if (!kids) onDialog(titleMenu(app, ctx, item, scope, onDialog, toTitle, home = true)) })
                    }
                    if ((cardLook.wide || settings.homePosters == "wide") && settings.homeExpand) WideDetails(rowItem?.let { app.shelf.filled(it) }, inPart == part, s)
                }
                val appsRow: @Composable () -> Unit = {
                if (anyApps) section(Part.Apps, "Apps") {
                    AppsGrid(app, s, settings.appsPerRow, appsFocus, above(Part.Apps), below(Part.Apps), folderFocus, tileFocus, movingPkg, onMoveKey, onAppMenu, onFolder, onFolderMenu,
                        onRow = { r, top, bottom -> keepRow(appRows, r, top + offset.value, bottom + offset.value) }, onFocusRow = { appRow = it },
                        inputs = if (inputsApart) InputsShown.Without else InputsShown.With, onAppFocus = { shelfApp = it; shelfFolder = it == null })
                }
                }
                val inputsRow: @Composable () -> Unit = {
                if (anyInputs) section(Part.Inputs, "Inputs") {
                    AppsGrid(app, s, settings.appsPerRow, req(Part.Inputs), above(Part.Inputs), below(Part.Inputs), remember { FocusRequester() }, tileFocus, movingPkg,
                        onMoveKey, onAppMenu, onFolder, onFolderMenu, onRow = { _, _, _ -> }, onFocusRow = {}, inputs = InputsShown.Only)
                }
                }
                val widgetsRow: @Composable () -> Unit = {
                if (showWidgets) section(Part.Widgets, "At a glance") {
                    CardRow(s, req(Part.Widgets), above(Part.Widgets), below(Part.Widgets), widgetKeys) { i, mod ->
                        val k = widgetKeys[i]
                        val w = weatherNow
                        // A quarter larger than the other rows' cards: read from the sofa, beside the apps' big tiles.
                        val s = s * 1.25f
                        when {
                            k == "today" -> TodayWidget(todayCounts, w?.temp(settings.weatherF).orEmpty(), s, mod) { onToday() }
                            k == "weather" && w != null -> WeatherWidget(w.city, w.temp(settings.weatherF), weatherDays, settings.weatherF, s, mod) { app.weather.reload() }
                            k == "prayer" && prayers != null -> PrayerWidget(weatherFound.substringBefore(",").ifBlank { settings.weatherCity }, prayers.first, prayers.second,
                                widgetNow, settings.clock24h, s, mod, onClick = {}, onHold = {
                                    onDialog(MenuDialog(Lang.tr("Prayer times"), listOf("Remove from Home" to { settings.widgetPrayer = false }), common = true, row = RowHere.name, card = true))
                                })
                            k == "wifi" && wifiCode != null -> com.glasslauncher.tv.data.GuestWifi.name(app).let { n ->
                                WifiWidget(n, s, mod, onClick = { onDialog(WifiCodeDialog(n, wifiCode)) }, onHold = {
                                    onDialog(MenuDialog(Lang.tr("Guest Wi-Fi"), listOf("Remove from Home" to { settings.widgetWifi = false }), common = true, row = RowHere.name, card = true))
                                })
                            }
                            k == "calendar" -> CalendarWidget(agenda, widgetNow, s, mod) { widgetBump++ }
                            else -> readings.firstOrNull { "ha:" + it.id == k }?.let { r ->
                                HaWidget(r, s, mod, onClick = { widgetBump++ }, onHold = {
                                    onDialog(MenuDialog(r.name, listOf("Remove from Home" to { settings.haEntities = settings.haEntities - r.id }), common = true, row = RowHere.name, card = true))
                                })
                            }
                        }
                    }
                }
                }
                parts.forEachIndexed { i, p ->
                    if (i < rowsMade) androidx.compose.runtime.key(p) {
                        when (p) {
                            Part.Hero -> {}
                            Part.Airing -> airingRow()
                            Part.Watch -> watchRow()
                            Part.Movies -> posters(Part.Movies, "Movies in your library", kidsMovies)
                            Part.Series -> posters(Part.Series, "Series in your library", kidsSeries)
                            Part.Trending -> recs(Part.Trending, "Trending now", recTrending)
                            Part.RecFilms -> recs(Part.RecFilms, "Popular films", recFilms)
                            Part.RecSeries -> recs(Part.RecSeries, "Popular series", recSeries)
                            Part.Col1, Part.Col2, Part.Col3 -> collections.getOrNull(colParts.indexOf(p))?.let { (name, list) -> recs(p, name, forKids(list)) }
                            Part.Mine1, Part.Mine2, Part.Mine3, Part.Mine4, Part.Mine5, Part.Mine6 -> mineList.firstOrNull { Collections.row(it.slot) == p.name }?.let { mine(p, it) }
                            Part.Because -> recs(p, Lang.tr("Because you watched") + " " + lastSeen?.name.orEmpty(), becauseList)
                            Part.LiveNow, Part.LiveSoon -> livePage?.let { lp ->
                                val now = p == Part.LiveNow
                                val list = if (now) lp.onNow.toList() else lp.soon.toList()
                                section(p, if (now) Lang.tr("On now on your channels") else Lang.tr("Starting soon"), if (now) "Live TV" else Lang.tr("OK sets a reminder")) {
                                    CardRow(s, req(p), above(p), below(p), list.map { "${it.channel}:${it.start}" }) { i, mod ->
                                        val a = list[i]
                                        ProgramCard(a, s, liveRev, now, mod, onLong = {
                                            liveMenu(ctx, scope, a, set = { remind -> scope.launch { toast(ctx, withContext(Dispatchers.IO) { com.glasslauncher.tv.live.LiveHome.toggle(ctx, a, remind) }); liveRev++ } },
                                                home = true, show = onDialog)
                                        }) {
                                            if (a.onNow(System.currentTimeMillis())) Handoff.live(ctx, a)
                                            else scope.launch { toast(ctx, withContext(Dispatchers.IO) { com.glasslauncher.tv.live.LiveHome.toggle(ctx, a, true) }); liveRev++ }
                                        }
                                    }
                                }
                            }
                            Part.Added -> recs(p, Lang.tr("Because you added") + " " + lastAdded?.name.orEmpty(), addedList)
                            Part.Season -> seasonRow?.let { (t, l) -> recs(p, Lang.tr(t), l) }
                            Part.Quick -> recs(p, "Quick watches", quickList)
                            Part.ForYou -> recs(p, "For You", forYouList, "Picked on this TV from what you watch")
                            Part.Apps -> appsRow()
                            Part.Inputs -> inputsRow()
                            Part.Widgets -> widgetsRow()
                        }
                    }
                }
                Spacer(Modifier.height((40 * s).dp))
            }
        }
        // A music app playing (or paused) on the TV: what's playing, as Apple TV's Music shows it.
        val track by com.glasslauncher.tv.data.NowPlaying.track.collectAsState()
        TopShelfBand(s, screenH, shelfApp, shelfPicks, shelfOn, track?.takeIf { t -> t.pkg == shelfApp?.pkg && t.title.isNotBlank() }) { pageColor.value }
    }
}

/** Top Shelf's band: how much of the screen it takes. */
private const val SHELF_H = 0.44f

/**
 * The band is drawn once into its own texture and reused while it doesn't change (a new pick every 7 s): it's a picture
 * and two gradients the width of the screen, and drawn again on every frame the page moved under it, it cost the TV
 * about as much as all the apps below.
 */
private fun shelfLayer() =
    if (DebugHide.intValue and 67108864 != 0) androidx.compose.ui.graphics.CompositingStrategy.Auto else androidx.compose.ui.graphics.CompositingStrategy.Offscreen

/**
 * Keeps an apps row's place on the page ([top], [bottom], px) unless it really moved. It's measured on screen with the
 * page's offset added back, again on every frame while the page moves, and that sum carries float noise (3385.9998,
 * then 3386.0002): stored as is, each new value was a new place to go to, which restarted the page's move from a
 * standstill every frame, so with Top Shelf the page crept and the selected row sat under the band. Pure but for [rows].
 */
internal fun keepRow(rows: MutableMap<Int, Pair<Float, Float>>, r: Int, top: Float, bottom: Float) {
    val old = rows[r]
    if (old == null || kotlin.math.abs(old.first - top) > 0.5f || kotlin.math.abs(old.second - bottom) > 0.5f) rows[r] = top to bottom
}

/**
 * Top Shelf, as on Apple TV: the selected app's titles in a band across the top while you're in your apps (one after
 * another, every few seconds): the picture, the logo or the name, what it is in that app; OK still opens the app.
 * Nothing known for the app: its name, and that OK opens it. [ground]: the page's colour, read while drawing.
 */
@Composable
private fun TopShelfBand(s: Float, screenH: Float, entry: AppEntry?, picks: List<HeroItem>, shown: Boolean, music: com.glasslauncher.tv.data.NowPlaying.Track?, ground: () -> Color) {
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(260), label = "topShelf")
    if (a <= 0.01f) return
    val label = entry?.label ?: Lang.tr("All apps")     // the Apps folder: its name, nothing more
    var at by remember(picks) { mutableIntStateOf(0) }
    LaunchedEffect(picks) { while (picks.size > 1) { delay(7_000); at = (at + 1) % picks.size } }
    val pick = picks.getOrNull(at)
    val ctx = LocalContext.current
    if (music != null) { MusicShelf(s, screenH, label, music, a, ground); return }
    Box(Modifier.fillMaxWidth().height((screenH * SHELF_H).dp).graphicsLayer { alpha = a; compositingStrategy = shelfLayer() }.drawBehind { drawRect(ground()) }) {
        androidx.compose.animation.Crossfade(pick, animationSpec = tween(500), label = "shelfPick") { p ->
            Box(Modifier.fillMaxSize()) {
                val pic = p?.background?.ifBlank { p.poster }.orEmpty()
                if (pic.isNotBlank()) AsyncImage(remember(pic) { req(ctx, pic, 1280, 720) }, null, contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.7f), 0.55f to Color.Black.copy(alpha = 0.15f), 1f to Color.Transparent)))
                Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(0.6f to Color.Transparent, 1f to ground())) })
                Column(Modifier.align(Alignment.BottomStart).padding(start = (EDGE * s).dp, bottom = (22 * s).dp).width((420 * s).dp)) {
                    if (p != null && p.logo.isNotBlank()) AsyncImage(remember(p.logo) { req(ctx, p.logo, 400, 140) }, p.name, contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart, modifier = Modifier.size(width = (190 * s).dp, height = (60 * s).dp))
                    else RawText(p?.name ?: label, color = Color.White, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height((7 * s).dp))
                    val line = when {
                        p == null -> Lang.tr("OK opens it")
                        p.progress >= 0f && p.sub.isNotBlank() -> Lang.tr("Continue") + " · " + p.sub
                        p.progress >= 0f -> Lang.tr("Continue watching")
                        p.platform.isNotBlank() -> Lang.tr("On") + " " + p.platform
                        else -> ""
                    }
                    RawText(listOf(line, label.takeIf { p != null }.orEmpty()).filter { it.isNotBlank() }.joinToString("  ·  "),
                        color = Color.White.copy(alpha = 0.85f), fontSize = (10.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Top Shelf for a music app: its album art large over the band, the art itself, the song, who and what's on. */
@Composable
private fun MusicShelf(s: Float, screenH: Float, label: String, t: com.glasslauncher.tv.data.NowPlaying.Track, a: Float, ground: () -> Color) {
    val art = remember(t.art) { t.art?.asImageBitmap() }
    Box(Modifier.fillMaxWidth().height((screenH * SHELF_H).dp).graphicsLayer { alpha = a; compositingStrategy = shelfLayer() }.drawBehind { drawRect(ground()) }) {
        if (art != null) androidx.compose.foundation.Image(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.35f })
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(0.45f to Color.Transparent, 1f to ground())) })
        Row(Modifier.align(Alignment.BottomStart).padding(start = (EDGE * s).dp, bottom = (22 * s).dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.size((110 * s).dp).drawBehind { drawCardShadow() }.clip(RoundedCornerShape((Ds.R_ROW * s).dp)).background(Color(0xFF2A2A2E))) {
                if (art != null) androidx.compose.foundation.Image(art, t.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width((16 * s).dp))
            Column(Modifier.width((420 * s).dp)) {
                RawText(if (t.playing) Lang.tr("Now playing") else Lang.tr("Paused"), color = Color.White.copy(alpha = 0.7f), fontSize = (9.5f * s).sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height((4 * s).dp))
                RawText(t.title, color = Color.White, fontSize = (20 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                RawText(listOf(t.artist, label).filter { it.isNotBlank() }.joinToString("  ·  "), color = Color.White.copy(alpha = 0.85f), fontSize = (10.5f * s).sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ───────────────────────────── Prime Video's motion ─────────────────────────────
// Settings › Home › Motion › Prime Video. Measured from screen recordings of Prime Video on a TV (frame by frame): a
// row slides one card in 361–384 ms on cubic-bezier(0.35, 0, 0–0.15, 0.95–1.05); the page moves a row in 396–401 ms
// on (0.6–0.75, 0–0.1, 0–0.05, 0.85–0.95). The selected card never grows: it stays at the left of its row, with an
// outline, and the row slides under it.

internal const val PRIME_ROW_MS = 370
internal val PrimeRowEasing = CubicBezierEasing(0.35f, 0f, 0.1f, 1f)
internal const val PRIME_PAGE_MS = 400
internal val PrimePageEasing = CubicBezierEasing(0.65f, 0f, 0.05f, 0.92f)

/** Nothing scrolls the page to the focus by itself: [HomePage] moves it. */
@OptIn(ExperimentalFoundationApi::class)
private object NoPageScroll : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * A row of cards. [entry] is on the card you left it on (the first one before that), so coming back in lands there;
 * Up and Down go straight to the rows around it ([up], [down]), to the card you left each of those on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardRow(s: Float, entry: FocusRequester, up: FocusRequester, down: FocusRequester, titles: List<String>, card: @Composable (Int, Modifier) -> Unit) {
    // Each card its own key (a title from Nuvio and Stremio both would otherwise be there twice, and the row stops).
    val keys = remember(titles) { val seen = HashSet<String>(); titles.mapIndexed { i, k -> if (seen.add(k)) k else "$k#$i" } }
    var last by remember { mutableStateOf<String?>(null) }
    var inside by remember { mutableStateOf(false) }
    var leftAt by remember { mutableLongStateOf(0L) }
    // The card with the focus went (taken out of the row): the focus to the one now in its place, not lost. (The row
    // loses the focus as the card goes, so "just now" counts too.)
    LaunchedEffect(keys) {
        val justNow = android.os.SystemClock.uptimeMillis() - leftAt < 400
        if ((inside || justNow) && last != null && last !in keys) { delay(50); runCatching { entry.requestFocus() } }
    }
    // A card new in front of the ones showing (Live TV's channel just watched, a new episode moved up): the row stays on
    // the card that was first by itself, half of another cut off at the edge. Not in the row, it shows from the start
    // (coming back in lands on the card you left, if it's one of those).
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    // Where coming in lands: the card you left, while it's drawn. (Slid back to its start, below, the row doesn't have one
    // further along, and Up and Down found nothing to land on.) Else the first, or the first showing.
    val entryKey by remember(keys) { androidx.compose.runtime.derivedStateOf {
        val left = last?.takeIf { it in keys }
        if (left != null && inside) return@derivedStateOf left
        val shown = state.layoutInfo.visibleItemsInfo.mapTo(HashSet<Any?>()) { it.key }
        left?.takeIf { it in shown } ?: keys.firstOrNull().takeIf { shown.isEmpty() || it in shown } ?: keys.firstOrNull { it in shown } ?: keys.firstOrNull()
    } }
    LaunchedEffect(keys) {
        // After the row has been laid out with the new order (it moves to keep the old first card then).
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        if (!inside && (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0)) runCatching { state.scrollToItem(0) }
    }
    // Prime Video's motion (Settings › Home › Motion): the selected card stays in its place at the left and the row
    // slides under it; the outline is drawn at that place (it never moves); the card that slid out to the left dims.
    val prime = LocalPrimeMotion.current
    val apple = appleMotion()
    val followTv = (LocalContext.current.applicationContext as GlassApp).settings.homeTvSpeed
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Each card's size (the outline takes the selected one's: a card that never changes size reports it only once).
    val sizes = remember { androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.unit.IntSize>() }
    val focusedSize = last?.let { sizes[it] } ?: androidx.compose.ui.unit.IntSize.Zero
    val lastIndex = keys.indexOf(last)
    Box(Modifier.fillMaxWidth()) {
    // The row is slid here, on Prime Video's measured curve (the platform's own scroll-into-view would use its own).
    LaunchedEffect(last, inside, prime) {
        if (!prime || !inside) return@LaunchedEffect
        val i = keys.indexOf(last).takeIf { it >= 0 } ?: return@LaunchedEffect
        fun at(): Float? = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }?.offset?.toFloat()
        if (at() == null) { runCatching { state.scrollToItem(i) }; return@LaunchedEffect }
        // Each frame what's left of the way is cut down along the curve, read from where the card is now: a card opening
        // wide (or the one left closing) changes the way as it goes, and the card still lands exactly in its place.
        // Timed from the frame clock: its own duration, whatever the TV's animation speed.
        state.scroll {
            val t0 = androidx.compose.runtime.withFrameNanos { it }
            var prev = 0f
            while (prev < 1f) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                val p = PrimeRowEasing.transform(((now - t0) / 1_000_000f / PRIME_ROW_MS).coerceIn(0f, 1f))
                val rem = at() ?: break
                scrollBy(rem * (1f - (1f - p) / (1f - prev)))
                prev = p
            }
            // Then kept there while a card beside it finishes opening or closing.
            var still = 0
            repeat(40) {
                androidx.compose.runtime.withFrameNanos { }
                val rem = at() ?: return@scroll
                if (kotlin.math.abs(rem) < 0.5f) { if (++still >= 4) return@scroll } else { still = 0; scrollBy(rem) }
            }
        }
    }
    // Apple TV's: the row moves only when the card selected would leave the screen, and then shows the start of the next.
    val margin = with(density) { (EDGE * s).dp.toPx() }
    val appleRowScroll = remember(margin) { AppleRowScroll(margin) }
    CompositionLocalProvider(*(if (prime) arrayOf(LocalBringIntoViewSpec provides NoPageScroll)
        else if (apple) arrayOf(LocalBringIntoViewSpec provides appleRowScroll) else emptyArray())) {
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().onFocusChanged {
            if (inside && !it.hasFocus) leftAt = android.os.SystemClock.uptimeMillis()
            inside = it.hasFocus
        }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(((if (apple) APPLE_GAP else 9f) * s).dp),
        // Prime Video's: room after the last card, so it too can come to the place at the left.
        contentPadding = PaddingValues(start = (EDGE * s).dp, end = (if (prime) (960 - EDGE - 110) * s else EDGE * s).dp,
            // (Apple TV's: room for the lift, its shadow.)
            top = ((if (apple) 12 else 6) * s).dp, bottom = ((if (apple) 12 else 6) * s).dp),
    ) {
        itemsIndexed(keys, key = { _, k -> k }) { i, k ->
            // A card new to the row fades in, one taken out fades away (no sliding: a card opening up wide moves the
            // others itself).
            val dim by animateAtOwnSpeed(if (prime && lastIndex >= 0 && i < lastIndex) PRIME_PEEK else 1f,
                tween(PRIME_ROW_MS, easing = PrimeRowEasing), followTv)
            card(i, Modifier.animateItem(fadeInSpec = tween(260), placementSpec = null, fadeOutSpec = tween(160))
                .then(if (prime) Modifier.graphicsLayer {
                    // (Its opacity straight into its draws: each dimmed card was an offscreen pass every frame of a slide.)
                    alpha = dim; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                }.onSizeChanged { sizes[k] = it } else Modifier)
                .then(if (k == entryKey) Modifier.focusRequester(entry) else Modifier)
                .focusProperties { this.up = up; this.down = down }
                // The last card: Right stays (the row's end), with the small bounce that says so.
                .then(if (i == keys.lastIndex) Modifier.nav(right = FocusRequester.Cancel) else Modifier)
                .onFocusChanged { if (it.isFocused) last = k })
        }
    }
    }
    // Prime Video's outline: white, a little outside the card, at the place at the left (the cards slide under it).
    if (prime && inside && focusedSize != androidx.compose.ui.unit.IntSize.Zero) {
        val gap = 1f * s; val stroke = 1.5f * s
        val w = with(density) { focusedSize.width.toDp() }; val h = with(density) { focusedSize.height.toDp() }
        Box(Modifier.offset(x = (EDGE * s - gap - stroke).dp, y = (6 * s - gap - stroke).dp)
            .size(w + ((gap + stroke) * 2).dp, h + ((gap + stroke) * 2).dp).zIndex(2f)
            .border(stroke.dp, Color.White, RoundedCornerShape((Ds.R_CARD * s + gap + stroke).dp)))
    }
    }
}



// ───────────────────────────── the big picture ─────────────────────────────

@Composable
private fun HeroText(
    app: GlassApp, item: HeroItem, s: Float, saved: Boolean, heroFocus: FocusRequester, down: FocusRequester, up: FocusRequester,
    onFocus: (Boolean) -> Unit, onPrev: () -> Unit, onNext: () -> Unit, moreFocus: FocusRequester, onMore: () -> Unit, onPlay: () -> Unit, onSave: () -> Unit, onArt: () -> Unit,
    /** Why it's here ("Because you watched …"), after the kind line; null for none. */
    reason: String?,
    /** The words change in steps (the page fades them): no fade of their own here. */
    steps: Boolean = false,
    modifier: Modifier,
) {
    val settings = app.settings
    val saveFocus = remember { FocusRequester() }
    val back = backKey()
    var onPlayBtn by remember { mutableStateOf(false) }
    var onSaveBtn by remember { mutableStateOf(false) }
    var onSvc by remember { mutableStateOf(false) }
    var onMoreHeld by remember { mutableStateOf(false) }
    LaunchedEffect(onPlayBtn || onSaveBtn || onSvc || onMoreHeld) { onFocus(onPlayBtn || onSaveBtn || onSvc || onMoreHeld) }
    // High contrast: a solid panel behind the words, whatever the picture is.
    val backing = if (LocalHighContrast.current) Modifier.clip(RoundedCornerShape((Ds.R_PANEL * s).dp)).background(Color.Black.copy(alpha = 0.78f)).padding((8 * s).dp) else Modifier
    // High contrast: the solid backing clips what's in it, so it's as wide as the buttons' row (380 cut the last button,
    // "+ My Lis…"), and wider with a larger text size.
    Column(modifier.padding(start = (EDGE * s).dp, bottom = (6 * s).dp).width((if (LocalHighContrast.current) 420 * textGrow() else 410f).let { (it * s).dp }).then(backing)) {
        // In steps or Quick the page fades the words itself: only the current title's are drawn (an AnimatedContent with
        // no transition kept the old ones a frame longer, and a busy start-up left both on screen). All at once: they fade.
        val words: @Composable (HeroItem) -> Unit = { it ->
            Column {
                // A small kind line over the logo ("SERIES", "FILM"), why it's here beside it, then the logo.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (it.type.equals("movie", true)) "FILM" else "SERIES", color = RED, fontSize = (7.5f * s).sp,
                        fontWeight = FontWeight.Bold, letterSpacing = (1.5f * s).sp)
                    if (reason != null) Text("  ·  $reason", color = Color.White.copy(alpha = 0.8f), fontSize = (7.5f * s).sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height((4 * s).dp))
                Box(Modifier.flightEnd(home = true, key = it.key, scale = settings.titleScale * 0.9f)) { Title(it, settings.titleMode, settings.titleScale * 0.9f, s) }
                Spacer(Modifier.height((10 * s).dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (it.rating.isNotBlank()) { ImdbBadge(it.rating, s); Spacer(Modifier.width((7 * s).dp)) }
                    val facts = listOfNotNull(it.year.takeIf { y -> y.isNotBlank() }, it.runtime.takeIf { r -> r.isNotBlank() })
                    if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), color = Color.White.copy(alpha = 0.85f), fontSize = (9 * s).sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width((7 * s).dp))
                    Text(if (it.type.equals("movie", true)) "Movie" else "Series", color = Color.White.copy(alpha = 0.85f), fontSize = (7.5f * s).sp,
                        modifier = Modifier.border(0.8.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape((2.5f * s).dp)).padding(horizontal = (4 * s).dp, vertical = (0.5f * s).dp))
                    if (it.genres.isNotEmpty()) {
                        Spacer(Modifier.width((7 * s).dp))
                        Text(it.genres.take(2).joinToString(" · "), color = Color.White.copy(alpha = 0.85f), fontSize = (9 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (it.progress >= 0f && it.sub.isNotBlank()) {
                    Spacer(Modifier.height((6 * s).dp))
                    Text("Continue  ·  ${it.sub}", color = Color.White, fontSize = (9 * s).sp, fontWeight = FontWeight.Medium)
                }
                if (it.overview.isNotBlank()) {
                    Spacer(Modifier.height((8 * s).dp))
                    Text(it.overview, color = Color.White.copy(alpha = 0.82f), fontSize = (10 * s).sp, lineHeight = (14.5f * s).sp,
                        maxLines = settings.synopsisLines.coerceIn(1, 5), overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (steps) androidx.compose.runtime.key(item.key) { words(item) }
        else AnimatedContent(
            targetState = item, contentKey = { it.key },
            transitionSpec = { fadeIn(tween(settings.transitionMs)) togetherWith fadeOut(tween((settings.transitionMs * 0.4f).toInt())) },
            label = "heroText",
        ) { words(it) }
        Spacer(Modifier.height((12 * s).dp))
        // Where else it's on: its page in Netflix, Prime Video, Disney+ or Apple TV, when this TV has the app.
        val ctx = LocalContext.current
        val link by produceState<StreamLinks.Link?>(null, item.id, item.platform) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { StreamLinks.forTitle(ctx, app.http, item.id, item.name, item.platform).firstOrNull() }.getOrNull() }
        }
        val svcFocus = remember { FocusRequester() }
        var onMoreBtn by remember { mutableStateOf(false) }
        LaunchedEffect(onMoreBtn) { onMoreHeld = onMoreBtn }
        var onSvcBtn by remember { mutableStateOf(false) }
        LaunchedEffect(onSvcBtn) { onSvc = onSvcBtn }
        // Play, then the title in its streaming app, and + to save it to your Library (✓ once it's there). ◀ on Play
        // and ▶ on + change the title.
        Row(Modifier.wrapContentWidth(unbounded = true, align = Alignment.Start), verticalAlignment = Alignment.CenterVertically) {
            val svc = link
            HeroButton("Play", true, s, onPlayBtn,
                Modifier.focusRequester(heroFocus).focusProperties { this.down = down; this.up = up; right = moreFocus }
                    .onFocusChanged { onPlayBtn = it.isFocused }
                    .tvPress(onLong = onArt, onKey = { ev -> if (ev.key == Key.DirectionLeft && ev.type == KeyEventType.KeyDown) { onPrev(); true } else back(ev) }, onClick = onPlay))
            Spacer(Modifier.width((8 * s).dp))
            HeroButton("More info", false, s, onMoreBtn,
                Modifier.focusRequester(moreFocus).focusProperties { this.down = down; this.up = up; left = heroFocus; right = if (svc != null) svcFocus else saveFocus }
                    .onFocusChanged { onMoreBtn = it.isFocused }
                    .tvPress(onKey = back, onClick = onMore), info = true)
            if (svc != null) {
                Spacer(Modifier.width((8 * s).dp))
                HeroButton(svc.service, false, s, onSvcBtn,
                    Modifier.focusRequester(svcFocus).focusProperties { this.down = down; this.up = up; left = moreFocus; right = saveFocus }
                        .onFocusChanged { onSvcBtn = it.isFocused }
                        .tvPress(onKey = back, onClick = {
                            openService(ctx, item, svc)
                        }), info = true, iconPkg = svc.pkg)
            }
            Spacer(Modifier.width((8 * s).dp))
            HeroButton(if (saved) "In My List" else "My List", false, s, onSaveBtn,
                Modifier.focusRequester(saveFocus).focusProperties { this.down = down; this.up = up; left = if (svc != null) svcFocus else moreFocus }
                    .onFocusChanged { onSaveBtn = it.isFocused }
                    .tvPress(onKey = { ev -> if (ev.key == Key.DirectionRight && ev.type == KeyEventType.KeyDown) { onNext(); true } else back(ev) }, onClick = onSave),
                saved = saved)
        }
    }
}

/** Play (white, with its triangle) or + My Library (grey, ✓ when saved); the selected one grows and lights up. */
@Composable
private fun HeroButton(label: String, play: Boolean, s: Float, focused: Boolean, modifier: Modifier, saved: Boolean = false, info: Boolean = false, iconPkg: String? = null) {
    val sc = liftOf(focused, 1.06f)
    val bg = when {
        focused -> Color.White
        play -> Color.White.copy(alpha = 0.88f)
        else -> Ds.Glass
    }
    val fg = if (focused || play) Ds.Ink else Color.White
    Row(
        modifier.graphicsLayer { scaleX = sc; scaleY = sc }.clip(Ds.Pill).background(bg)
            .padding(horizontal = (16 * s).dp, vertical = (7f * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (play) PlayGlyph(Modifier.size((8.5f * s).dp), fg)
        else if (info) Spacer(Modifier.width(0.dp))
        else Canvas(Modifier.size((9 * s).dp)) {
            val w = size.width; val h = size.height
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.14f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val p = androidx.compose.ui.graphics.Path()
            if (saved) { p.moveTo(w * 0.14f, h * 0.52f); p.lineTo(w * 0.40f, h * 0.78f); p.lineTo(w * 0.88f, h * 0.24f) }
            else { p.moveTo(w * 0.5f, h * 0.1f); p.lineTo(w * 0.5f, h * 0.9f); p.moveTo(w * 0.1f, h * 0.5f); p.lineTo(w * 0.9f, h * 0.5f) }
            drawPath(p, fg, style = st)
        }
        if (iconPkg != null) { ServiceIcon(iconPkg, s); Spacer(Modifier.width((6 * s).dp)) }
        if (!info) Spacer(Modifier.width((6 * s).dp))
        Text(label, color = fg, fontSize = (11 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Which title of the big picture is on: a dash each, the current one long and bright. */
@Composable
private fun Dashes(total: Int, current: Int, s: Float, modifier: Modifier) {
    val max = 10
    val start = (current / max) * max
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((3 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in start until minOf(total, start + max)) {
            val on = i == current
            val w by animateDpAsState(if (on) (16 * s).dp else (8 * s).dp, spring(0.8f, 500f), label = "dash")
            Box(Modifier.width(w).height((2 * s).dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = if (on) 0.95f else 0.3f)))
        }
    }
}

/** IMDb's yellow tag, then the rating. */
@Composable
internal fun ImdbBadge(rating: String, s: Float, small: Boolean = false) {
    val f = if (small) 0.8f else 1f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("IMDb", color = Color.Black, fontSize = (6.5f * s * f).sp, fontWeight = FontWeight.Black,
            modifier = Modifier.clip(RoundedCornerShape((2 * s).dp)).background(IMDB).padding(horizontal = (2.5f * s * f).dp))
        Spacer(Modifier.width((3 * s * f).dp))
        Text(rating, color = LocalTheme.current.ink, fontSize = (8.5f * s * f).sp, fontWeight = FontWeight.Bold)
    }
}

// ───────────────────────────── cards ─────────────────────────────

/**
 * Back on a card or button: straight to the page's Back (rows → first row → big picture). Left to Compose, the first
 * Back only took the focus off the card, and nothing seemed to happen.
 */
@Composable
internal fun backKey(): (KeyEvent) -> Boolean {
    val owner = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
    return { ev ->
        if (ev.key == Key.Back) {
            if (ev.type == KeyEventType.KeyUp) owner?.onBackPressedDispatcher?.onBackPressed()
            true
        } else false
    }
}

/** Settings › Home › Motion › Apple TV: a selected picture grows a tenth; the space between cards, ×scale. */
internal const val APPLE_LIFT = 1.1f
internal const val APPLE_GAP = 18f
/** Opened into its wide card it stays lifted, less (it's far wider: a tenth would cover the posters beside it). */
private const val APPLE_OPEN_LIFT = 1.03f

/** Settings › Home › Motion is Apple TV. */
@Composable
internal fun appleMotion(): Boolean =
    (LocalContext.current.applicationContext as? GlassApp)?.settings?.appleMotion == true

/** Apple TV's way along a row: it moves only as far as shows the whole selected card, [margin] px from the screen's edge. */
@OptIn(ExperimentalFoundationApi::class)
internal class AppleRowScroll(private val margin: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = appleRowMove(offset, size, containerSize, margin)
}

/** How far a row [width] wide moves to show a card at [at], [size] wide, [margin] from either edge (0: it stays). Pure. */
internal fun appleRowMove(at: Float, size: Float, width: Float, margin: Float): Float = when {
    // (Wider than fits: its start.)
    at < margin || size > width - 2 * margin -> at - margin
    at + size > width - margin -> at + size - (width - margin)
    else -> 0f
}

/**
 * A card's selected look: it grows a little and gets a white outline. [apple] (Settings › Page look, Apple TV by
 * default): no outline; it lifts a little higher, with a sheen over it, its corners the rows' (unless [radius] is rounder).
 */
@Composable
internal fun Modifier.cardFocus(s: Float, focused: Boolean, radius: Float = Ds.R_CARD, grow: Float = 1.07f, apple: Boolean = appleLook()): Modifier {
    // Prime Video's motion: the card doesn't grow or lift; in a row the row draws the outline at its place, elsewhere
    // (a grid) the card has it.
    val lifted = appleMotion() && apple
    if (LocalPrimeMotion.current) return this.markCardOrigin(focused).zIndex(if (focused) 1f else 0f)
        .then(if (LocalInPrimeRow.current) Modifier else Modifier.primeOutline(focused, s, maxOf(radius, Ds.R_CARD))).clip(RoundedCornerShape((maxOf(radius, Ds.R_CARD) * s).dp))
    // (An opened wide card, barely lifted, stays so: bigger, it would crowd the posters beside it.)
    val sc = liftOf(focused, if (lifted && grow >= 1.05f) APPLE_LIFT else if (apple && grow >= 1.05f) grow + 0.03f else grow)
    val shape = RoundedCornerShape((maxOf(radius, Ds.R_CARD) * s).dp)
    val strong = LocalHighContrast.current
    val ring = LocalTheme.current.ink
    val outline = focused && (!apple || strong)
    return this.markCardOrigin(focused).zIndex(if (focused) 1f else 0f).graphicsLayer { scaleX = sc; scaleY = sc }
        // The soft shadow under what's selected (one picture, drawn only for it): lifted off the page, like tvOS.
        .then(if (focused) Modifier.drawBehind { drawCardShadow() } else Modifier)
        .border(if (outline) ((if (strong) 3f else 1.8f) * s).dp else 0.dp, if (outline) ring else Color.Transparent, shape).clip(shape)
        .then(if (apple && focused) Modifier.drawWithContent { drawContent(); drawRect(AppleSheen) } else Modifier)
}

private fun req(ctx: android.content.Context, url: String, w: Int, h: Int) = ImageRequest.Builder(ctx).data(url).size(w, h).build()

/** Airing this week: the show's picture, NEW, its name, the episode, and when (Out now, or in how long). */
@Composable
private fun AiringCard(a: Airing, s: Float, modifier: Modifier, onFocused: () -> Unit, onOpen: () -> Unit, onHold: () -> Unit) {
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(30_000); value = System.currentTimeMillis() } }
    val e = a.episode
    Box(
        // Wider with a larger text size (textGrow), as its lines are.
        modifier.width((AIRING_W * s * textGrow()).dp).height((AIRING_W * 0.58f * s * textGrow()).dp)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvPress(onLong = onHold, onKey = backKey(), onClick = onOpen)
            .cardFocus(s, focused, 5f)
            .background(CARD),
    ) {
        val pic = a.item.background.ifBlank { a.item.poster }
        if (pic.isNotBlank()) AsyncImage(remember(pic) { req(ctx, pic, 420, 240) }, a.item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.12f to Color.Transparent, 0.58f to Color.Black.copy(alpha = 0.62f), 1f to Color.Black.copy(alpha = 0.92f))))
        if (a.out && now - e.released < 3 * 24 * 3600_000L) Text("NEW", color = Color.White, fontSize = (5.5f * s).sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.TopStart).padding((4 * s).dp).clip(RoundedCornerShape((1.5f * s).dp)).background(RED).padding(horizontal = (3 * s).dp))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = (5 * s).dp, vertical = (4 * s).dp)) {
            CardLogo(a.item, 84f, 20f, s, Alignment.BottomStart, Modifier.padding(bottom = (2 * s).dp)) {
                RawText(a.item.name, color = Color.White, fontSize = (7.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val line = listOfNotNull("S${e.season} · E${e.episode}", episodeTitleShown(e.title), if (a.more > 0) "+${a.more} more" else null).joinToString(" · ")
            Text(line, color = Color.White.copy(alpha = 0.75f), fontSize = (6 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // One line however large the text (Settings › Home › Text size): the day gives way first.
                Text(airDay(e.released, now), color = Color.White.copy(alpha = 0.75f), fontSize = (6 * s).sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width((3 * s).dp))
                // Later than a day from now: the day and the time say it.
                if (e.released - now < 24 * 3600_000L) Text(if (e.released <= now) "Out now" else "in " + airIn(e.released, now), color = if (e.released <= now) GREEN else RED,
                    fontSize = (6.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** How many days from [now]'s day to [at]'s (0 today, 1 tomorrow, -1 yesterday), by the TV's calendar. */
private fun daysBetween(now: Long, at: Long): Int = -com.glasslauncher.tv.live.LiveCatchup.daysAgo(at, now)

/** "Today 01:40", "Tomorrow 23:30", "Friday 11:15", "Mon 3 Nov 20:00". */
private fun airDay(at: Long, now: Long): String {
    // Out already: the day is what tells (Yesterday · Out now); the hour only while it's still to come.
    // (Nor when it's within a day: "in 20h 46m" beside it says so, and both didn't fit the card.)
    val time = if (at <= now || at - now < 24 * 3600_000L) "" else Dates.time(at)
    val d = daysBetween(now, at)
    val day = when {
        d == 0 -> "Today"
        d == 1 -> "Tomorrow"
        d == -1 -> "Yesterday"
        d in 2..6 -> Dates.weekday(at)
        else -> Dates.shortDay(at)
    }
    return if (time.isEmpty()) day else "$day $time"
}

/**
 * An episode's title worth showing beside "S2 · E11": none for a placeholder the guides give before the real one
 * ("Episode 11", "TBA"), which said E11 twice and pushed the rest of the line out. Pure.
 */
internal fun episodeTitleShown(title: String): String? {
    val t = title.trim()
    if (t.isEmpty()) return null
    if (Regex("(?i)^(episode|ep\\.?|chapter)\\s*\\d+$").matches(t) || t.equals("TBA", true) || t.equals("TBD", true)) return null
    return t
}

/** How long until it's out: "35m", "21h 47m" within a day, else by the calendar ("1 day" tomorrow, "3 days"). */
private fun airIn(at: Long, now: Long): String {
    val min = ((at - now) / 60_000L).coerceAtLeast(1)
    val days = daysBetween(now, at)
    return when {
        min < 60 -> "${min}m"
        min < 24 * 60 -> "${min / 60}h ${min % 60}m"
        days == 1 -> "1 day"
        else -> "$days days"
    }
}

/** A Continue watching card's app tag: its name and colour (Nuvio's blue, Stremio's purple), or null for none. */
private fun sourceTag(source: String): Pair<String, Color>? = when (source) {
    "Nuvio", "Nuvio Legacy" -> "Nuvio" to Color(0xFF4FA3FF)
    "Stremio" -> "Stremio" to Color(0xFF8A5AF0)
    com.glasslauncher.tv.data.VodSync.APP -> "On demand" to Color(0xFF35C08E)
    else -> null
}

/**
 * Continue watching: a wide poster over its picture, with the episode (or how long is left of a film) and the progress
 * (NEW EPISODE and +N when newer episodes are out); under it the episode's title, or the film's year and length. A
 * channel: its name, and its country.
 */
@Composable
private fun WatchCard(item: HeroItem, newer: Int, s: Float, modifier: Modifier, onFocused: () -> Unit, onOpen: () -> Unit, onHold: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width((WATCH_W * s).dp).scrollInside()) {
        WatchPicture(item, newer, s, focused, modifier.onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvPress(onLong = onHold, onKey = backKey(), onClick = onOpen))
        // The Apple TV look: what it is under the selected card only, faded in (its room kept, so the row never moves;
        // the card's own logo still names the others).
        val apple = appleLook()
        val infoA by animateFloatAsState(if (!apple || focused) 1f else 0f, tween(180), label = "watchInfo")
        Spacer(Modifier.height(((if (apple) 10 else 6) * s).dp))
        Column(Modifier.graphicsLayer { alpha = infoA }) { WatchInfo(item, s, focused) }
    }
}

/** How much is left of something [progress] in, in whole per cent: never 0. Pure. */
internal fun percentLeft(progress: Float): Int = (100 - Math.round(progress.coerceIn(0f, 1f) * 100)).coerceIn(1, 100)

/** On a Continue watching card: the episode, else how long is left of the film. Pure but for the words. */
internal fun watchNote(item: HeroItem): String {
    if (item.sub.isNotBlank() || item.progress < 0f) return item.sub
    val (h, m) = com.glasslauncher.tv.data.MyList.hours(item.runtime) ?: return Lang.tr("${percentLeft(item.progress)}% left")
    return com.glasslauncher.tv.live.LiveHome.left(((h * 60 + m) * 60_000L * (1f - item.progress.coerceIn(0f, 1f))).toLong().coerceAtLeast(60_000L))
}

/** What a Continue watching card is, under its picture. */
@Composable
private fun WatchInfo(item: HeroItem, s: Float, focused: Boolean) {
    val live = LiveCards.isLive(item)
    val dim = Color.White.copy(alpha = 0.6f)
    if (!live && !AppsWatching.isIt(item)) {
        // (Its name, its episode and what's left are on the card.)
        val line = item.episodeTitle.takeIf { item.sub.isNotBlank() }?.let { episodeTitleShown(it) } ?: listOf(item.year, item.runtime).filter { it.isNotBlank() }.joinToString("  ·  ")
        Row {
            RawText(line.ifBlank { " " }, color = Color.White.copy(alpha = if (focused) 1f else 0.85f), fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (item.sub.isNotBlank() && item.progress >= 0f) Text("${percentLeft(item.progress)}% left", color = dim, fontSize = (8 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = (6 * s).dp))
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        RawText(item.name, color = Color.White.copy(alpha = if (focused) 1f else 0.85f), fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (!live && item.progress >= 0f) {
            val left = percentLeft(item.progress)
            Spacer(Modifier.width((6 * s).dp))
            Text("$left% left", color = dim, fontSize = (7 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
    Spacer(Modifier.height((2.5f * s).dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        val other = AppsWatching.isIt(item)
        val series = other && com.glasslauncher.tv.data.HomeShelf.episodeOf(item.sub) != null
        if (series) {
            // The episode as a chip (S2 · E5), then its title.
            RawText(item.sub, color = Color.White, fontSize = (6.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape((2.5f * s).dp)).background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = (3.5f * s).dp, vertical = (0.5f * s).dp))
            if (item.episodeTitle.isNotBlank()) {
                Spacer(Modifier.width((5 * s).dp))
                Text(item.episodeTitle, color = dim, fontSize = (7.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
            }
        } else {
            // Live TV: the channel (its number and name), then its country; another app's video: what it says of it.
            val line = if (live) item.sub else item.sub.ifBlank { item.source }
            Text(line, color = dim, fontSize = (7.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (item.country.isNotEmpty()) { Spacer(Modifier.width((4 * s).dp)); CountryTag(item.country, s * 0.85f) }
        }
    }
}

/** A Continue watching card's picture. */
@Composable
private fun WatchPicture(item: HeroItem, newer: Int, s: Float, focused: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val live = LiveCards.isLive(item)
    val title = !live && !AppsWatching.isIt(item)
    val art = rememberPoster(item, PosterShape.OVER_BARE, PosterArt.cornerOf(WATCH_W), on = title)
    Box(
        modifier.width((WATCH_W * s).dp).height((WATCH_W * 9 / 16 * s).dp)
            .cardFocus(s, focused, 6f, 1.05f)
            .background(CARD),
    ) {
        val logoOnly = live && item.background.isBlank() && item.logo.isNotBlank()
        if (logoOnly) AsyncImage(remember(item.logo) { req(ctx, item.logo, 300, 170) }, null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(horizontal = (34 * s).dp, vertical = (20 * s).dp))
        else {
            // A series' episode: its own picture (Settings › Continue Watching › Episode pictures), else the show's.
            val app = ctx.applicationContext as GlassApp
            val ep = if (!live && !AppsWatching.isIt(item) && app.settings.cwStills && !item.type.equals("movie", true)) com.glasslauncher.tv.data.HomeShelf.episodeOf(item.sub) else null
            val still by produceState("", item.key, ep) {
                value = if (ep == null) "" else withContext(Dispatchers.IO) { app.recs.episodeStill(item, ep.first, ep.second) }
            }
            val pic = still.ifBlank { item.background.ifBlank { item.poster } }
            if (pic.isNotBlank()) AsyncImage(remember(pic) { req(ctx, pic, 640, 360) }, item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (title) PosterOver(art, item, WATCH_W, s)
        else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
        // Top left, one badge: LIVE with the channel's resolution in it (Live TV › Settings › Channels › Resolution badges),
        // or the app it came from. (LIVE at one corner and FHD at the other was two badges for one card.)
        val liveTag = live && item.type != LiveCards.TYPE_RECORDING && item.type != LiveCards.TYPE_RESUME
        if (liveTag) RawText(Lang.tr("LIVE") + if (item.badge.isNotEmpty()) "  ·  ${item.badge}" else "", color = Color.White, fontSize = (6.5f * s).sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding((6 * s).dp).clip(RoundedCornerShape((3 * s).dp)).background(RED).padding(horizontal = (4 * s).dp, vertical = (1 * s).dp))
        (if (AppsWatching.isIt(item)) item.source to Color(0xFFFF5A4F) else sourceTag(item.source))?.let { (name, dot) ->
            Row(Modifier.align(Alignment.TopStart).padding((6 * s).dp).clip(RoundedCornerShape((3 * s).dp)).background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = (4 * s).dp, vertical = (1 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size((3.5f * s).dp).background(dot, CircleShape))
                Spacer(Modifier.width((3 * s).dp))
                Text(name, color = Color.White.copy(alpha = 0.92f), fontSize = (6.5f * s).sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // A recording or a resumed show from Live TV (no LIVE badge): its resolution at the right, as on Live TV's own cards.
        if (live && !liveTag && item.badge.isNotEmpty()) ResBadge(item.badge, s, Modifier.align(Alignment.TopEnd).padding((6 * s).dp))
        // Another app's video: its picture has its own words, and its long name runs under the card; here only while nothing is there.
        if (live && !logoOnly || !live && !title && appleLook() && !focused) CardLogo(item, 82f, 26f, s, Alignment.BottomStart, Modifier.align(Alignment.BottomStart).padding(start = (8 * s).dp, bottom = (12 * s).dp, end = (8 * s).dp)) {
            RawText(item.name, color = Color.White, fontSize = (8.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // What's next to watch in it; how many newer episodes are out, in the one label over it.
        if (title) PosterNote(WATCH_W, s) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy((2 * s).dp)) {
                @Composable fun label(text: String, ink: Color, ground: Color) = Text(text, color = ink, fontSize = (6.5f * s).sp, fontWeight = FontWeight.Black, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape((2 * s).dp)).background(ground).padding(horizontal = (4 * s).dp))
                if (newer > 0) label(if (newer == 1) "NEW EPISODE" else "$newer NEW EPISODES", Color.White, RED) else if (item.upNext) label("UP NEXT", Color.Black, Color.White)
                val note = watchNote(item)
                if (note.isNotBlank()) RawText(note, color = Color.White, fontSize = (10 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (item.progress >= 0f) {
            val red = RED
            if (title) PartBar(item.progress, s * 0.8f, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = (9 * s).dp).padding(bottom = (3.5f * s).dp))
            else Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((2.5f * s).dp)) {
                drawRect(Color.White.copy(alpha = 0.25f))
                drawRect(red, size = Size(size.width * item.progress.coerceIn(0f, 1f), size.height))
            }
        }
    }
}

/** A recomposition scope of its own: state read inside [content] recomposes only it, not the composable around it. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.Isolated(content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) = content()

/** How the poster cards open (Settings › Home): after how long, all at once or staggered, slow zoom, lighter card. */
private data class CardLook(val openMs: Int = 650, val together: Boolean = false, val zoom: Boolean = false, val light: Boolean = false,
    /** Follow the TV's animation speed (HomeMotion), not the card's own timings. */
    val followTv: Boolean = false,
    /** Wide (Settings › Home › Open card): the whole card is its picture, its details under the row. */
    val wide: Boolean = false,
    /** Its trailer with sound (Settings › Home › Trailer sound in the card). */
    val sound: Boolean = false)

/**
 * A row's open card (Settings › Home › Keep the row open): which one is open, and when the last one closed, so the
 * next card along opens straight away instead of waiting.
 */
private class RowOpen {
    var openKey: String? = null
    var closedAt = 0L
    /** A card in this row is open, or closed just now (the focus moving on from it). */
    fun warm() = openKey != null || android.os.SystemClock.uptimeMillis() - closedAt < 400
}

/**
 * A poster with its IMDb rating. Rested on, it opens up into a wide card: the picture with the logo on top, then
 * Play / + / more, the rating, year and runtime, and the genres (the posters beside it make room).
 */
@Composable
private fun PosterCard(item: HeroItem, s: Float, expand: Boolean, modifier: Modifier, onFocused: () -> Unit, onOpen: () -> Unit, onHold: () -> Unit,
    /** Seconds open before its trailer plays in its picture (Settings › Home › Trailer in the open card); 0: none. */
    trailerSec: Int = 0, app: GlassApp? = null, look: CardLook = CardLook(), row: RowOpen? = null,
    /** The cards either side of it: their wide pictures load while it's open, so moving along the row opens the next at once. */
    beside: () -> List<HeroItem> = { emptyList() },
    /** Its place in the chart its row is (0: it isn't one). */
    place: Int = 0,
    /** A wide poster: it stays as big when it opens. */
    flat: Boolean = false) {
    val ctx = LocalContext.current
    val apple = appleMotion()
    // The wide look's posters are a quarter larger (Settings › Home › Open card: Wide).
    val pw = if (flat) HOME_WIDE else if (look.wide) POSTER_W * WIDE_POSTER else POSTER_W
    val full = look.wide || flat
    val art = rememberPoster(item, if (flat) PosterShape.WIDE else PosterShape.TALL, PosterArt.cornerOf(pw))
    var focused by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(focused, expand) {
        if (!focused || !expand) {
            if (open && row != null) { if (row.openKey == item.key) row.openKey = null; row.closedAt = android.os.SystemClock.uptimeMillis() }
            open = false; return@LaunchedEffect
        }
        // Along a row with a card open, this one opens straight away (the last one closing as it does).
        val focusAt = android.os.SystemClock.uptimeMillis()
        val warm = row != null && row.warm()
        if (!warm) delay(look.openMs.toLong())
        if (com.glasslauncher.tv.data.Glog.timing) com.glasslauncher.tv.data.Glog.i("Card ${item.name}: open after ${android.os.SystemClock.uptimeMillis() - focusAt} ms (row ${if (warm) "open" else if (row == null) "off" else "closed"})")
        open = true
        row?.openKey = item.key
        // The wide pictures either side, as this card asks for its own (the same request, so from the same cache):
        // moving along the row, the next card opens with the last closing instead of after its picture loads.
        val loader = coil3.SingletonImageLoader.get(ctx)
        for (n in beside()) n.background.ifBlank { n.poster }.takeIf { it.isNotBlank() }?.let { loader.enqueue(req(ctx, it, 480, 270)) }
    }
    // Opening, as on the big streaming apps. Together (measured from a recording): in 200 ms it widens (the posters
    // beside it make room), the poster crossfades into the wide picture and the details rise in, all at once.
    // Staggered: the picture first, then the buttons and details under it. Closing, the same backwards.
    val still = LocalReduceMotion.current
    val together = look.together
    val ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    // Together, it widens only once its wide picture is here (never a wide empty card), in the same frames as the rest.
    var picReady by remember(item.key) { mutableStateOf(false) }
    val wide = if (together) open && picReady else open
    // At the card's own timings (HomeMotion), whatever the TV's animation speed, unless Follow the TV's is on.
    val follow = look.followTv
    val wDp by animateAtOwnSpeed((if (wide && !flat) pw * (if (look.wide) WIDE_OPEN_W else OPEN_W) else pw) * s, tween(if (still) 0 else if (together) 200 else 380, easing = ease), follow)
    val w = wDp.dp
    val h = ((if (flat) HOME_WIDE_H else pw * 1.5f) * s).dp
    // Opened at the end of a row, it widens past the screen's edge: once it's done widening, the row moves along just
    // enough to show all of it (it moved for the poster it was when it took the focus).
    val inView = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(wide) {
        if (!wide) return@LaunchedEffect
        delay(if (still) 30L else if (together) 230L else 410L)
        runCatching { inView.bringIntoView() }
    }
    // Its trailer, after a while open: found, then played in the picture; any move away stops it.
    var trailerIds by remember { mutableStateOf<String?>(null) }
    var trailerPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(open, trailerSec, item.key) {
        trailerIds = null; trailerPlaying = false
        if (!open || trailerSec <= 0 || app == null) return@LaunchedEffect
        delay(trailerSec * 1000L)
        trailerIds = withContext(Dispatchers.IO) { trailerOf(app, item) }
    }
    // Card style (Settings › Home): the lighter grey of the streaming apps, or as dark as the page.
    val cardBg = if (look.light) CARD_LIGHT else CARD
    Box(
        modifier.width(w).height(h)
            .bringIntoViewRequester(inView)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvPress(onLong = onHold, onKey = backKey(), onClick = onOpen)
            .posterTilt(focused && !open)
            .cardFocus(s, focused, 5f, if (open) (if (full && !apple) 1.0f else APPLE_OPEN_LIFT) else 1.06f)
            .background(cardBg)
            // Wide and open: a white outline, as on the streaming apps (the trailer plays inside it); Apple TV's motion: none.
            .then(if (full && open && focused && !apple) Modifier.border((1.8f * s).dp, Color.White, RoundedCornerShape((5 * s).dp)) else Modifier)
            .watchedBar(item.key, s),
    ) {
        // Its wide picture loads (unseen) as soon as it's selected: the poster fades into it once it's there, never into an empty card.
        val shownOpen = open && picReady
        val picA by animateAtOwnSpeed(if (shownOpen) 1f else 0f,
            if (together) tween(if (still) 0 else 180, easing = ease) else tween(if (still) 0 else 320, delayMillis = if (shownOpen && !still) 60 else 0), follow)
        // What stands on the open card's picture, made once it opens and kept until it has closed.
        val overOn by remember { androidx.compose.runtime.derivedStateOf { open || picA > 0.01f } }
        val over = rememberPoster(item, PosterShape.OVER, PosterArt.cornerOf(if (flat) pw else pw * WIDE_OPEN_W), on = full && overOn)
        val infoA by animateAtOwnSpeed(if (shownOpen) 1f else 0f,
            if (together) tween(if (still) 0 else if (shownOpen) 200 else 120, easing = ease)
            else tween(if (still) 0 else if (shownOpen) 260 else 140, delayMillis = if (shownOpen && !still) 220 else 0), follow)
        val posterA by animateAtOwnSpeed(if (shownOpen) 0f else 1f,
            if (together) tween(if (still) 0 else 180, easing = ease)
            else tween(if (still) 0 else if (shownOpen) 340 else 220, delayMillis = if (shownOpen && !still) 80 else 0), follow)
        // Slow zoom (Settings › Home), as on the streaming apps (measured from a recording): from the moment it opens,
        // its picture grows at a steady 1.8% a second towards a point right of its middle. Closing, it stays as it is
        // while it fades (no jump back), and starts again from its own size the next time it opens.
        // Worked out from the clock, not an animation: a TV's animation speed (0.5x on some) leaves it as measured.
        val zoomFrom = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
        val zoomNow = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
        val zoomOn = look.zoom && !still
        // Its picture's size (px), for a frame each time its farthest edge has moved half a pixel (zoomStepMs), not every
        // frame: resting on a poster, the card and the page drew ~37 frames a second for a zoom no eye sees step.
        val cardPx = remember { IntArray(2) }
        LaunchedEffect(shownOpen, zoomOn) {
            if (!zoomOn) { zoomFrom.longValue = 0L; return@LaunchedEffect }
            if (!shownOpen) return@LaunchedEffect
            zoomFrom.longValue = android.os.SystemClock.uptimeMillis()
            while (slowZoomOf(zoomFrom.longValue, zoomNow.longValue, CARD_ZOOM_PER_S) < SLOW_ZOOM_MAX) {
                val step = zoomStepMs(cardPx[0], cardPx[1], CARD_ZOOM_X, CARD_ZOOM_Y, CARD_ZOOM_PER_S)
                if (step > 0L) delay(step)
                androidx.compose.runtime.withFrameMillis { zoomNow.longValue = android.os.SystemClock.uptimeMillis() }
            }
        }
        val zoom = { if (zoomFrom.longValue == 0L) 1f else slowZoomOf(zoomFrom.longValue, zoomNow.longValue, CARD_ZOOM_PER_S) }
        val picH = if (full) h else (pw * OPEN_W * 9 / 16 * s).dp
        if (focused || picA > 0.01f) Box(Modifier.fillMaxWidth().height(picH).clipToBounds().graphicsLayer { alpha = picA }
            .onSizeChanged { cardPx[0] = it.width; cardPx[1] = it.height }) {
            val pic = item.background.ifBlank { item.poster }
            trailerIds?.let { ids ->
                CardTrailer(ids, Modifier.fillMaxSize(), followTv = look.followTv, insetPx = kotlin.math.ceil(1.8f * s * LocalDensity.current.density).toInt(),
                    fadeColor = if (full) 0 else cardBg.toArgb(), muted = !(full && look.sound), full = full,
                    onPlaying = { trailerPlaying = true }, onEnded = { trailerIds = null; trailerPlaying = false })
            }
            val trailerShown by animateFloatAsState(if (trailerPlaying) 1f else 0f, tween(500), label = "cardTrailer")
            AsyncImage(remember(pic) { req(ctx, pic, 480, 270) }, null, contentScale = ContentScale.Crop, onSuccess = { if (com.glasslauncher.tv.data.Glog.timing && !picReady) com.glasslauncher.tv.data.Glog.i("Card ${item.name}: picture ready"); picReady = true }, onError = { picReady = true },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 1f - trailerShown; val z = zoom(); scaleX = z; scaleY = z
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(CARD_ZOOM_X, CARD_ZOOM_Y) })
            // Wide: what a wide poster has on it (the picture is the whole card); else the picture fades into the details below.
            if (full) PosterOver(over, item, if (flat) pw else pw * WIDE_OPEN_W, s, Modifier.graphicsLayer { alpha = 1f - trailerShown * 0.6f })
            else {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to cardBg)))
                CardLogo(item, 80f, 22f, s, Alignment.BottomStart, Modifier.align(Alignment.BottomStart).padding(start = (6 * s).dp, bottom = (3 * s).dp)) {
                    RawText(item.name, color = Color.White, fontSize = (9 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (posterA > 0.01f) {
            val own = if (flat) item.background.ifBlank { item.poster } else item.poster
            if (art != null) androidx.compose.foundation.Image(art, item.name, contentScale = ContentScale.Crop,
                modifier = Modifier.width((pw * s).dp).fillMaxHeight().graphicsLayer { alpha = posterA })
            else if (own.isNotBlank()) AsyncImage(remember(own) { if (flat) req(ctx, own, 480, 270) else req(ctx, own, 300, 450) }, item.name, contentScale = ContentScale.Crop,
                modifier = Modifier.width((pw * s).dp).fillMaxHeight().graphicsLayer { alpha = posterA })
            else RawText(item.name, color = Color.White.copy(alpha = 0.7f * posterA), fontSize = (8 * s).sp, modifier = Modifier.align(Alignment.CenterStart).width((pw * s).dp).padding((8 * s).dp))
        }
        // (Open and wide, as big beside the badge as on any wide poster.)
        PosterRank(place, pw, flat, s) { if (full && !flat) 1f + (WIDE_OPEN_W * 0.13f / 0.21f - 1f) * picA else 1f }
        if (infoA > 0.01f && !full) Column(Modifier.fillMaxSize().graphicsLayer { alpha = infoA; translationY = (1f - infoA) * (if (together) 12 else 6) * s * density }) {
            Spacer(Modifier.height((pw * OPEN_W * 9 / 16 * s).dp))
            Column(Modifier.padding(horizontal = (6 * s).dp, vertical = (4 * s).dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size((14 * s).dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        PlayGlyph(Modifier.size((5.5f * s).dp).padding(start = (0.5f * s).dp), Color.Black)
                    }
                    Spacer(Modifier.width((4 * s).dp))
                    RingGlyph(s, "+")
                    Spacer(Modifier.weight(1f))
                    RingGlyph(s, "v")
                }
                Spacer(Modifier.height((5 * s).dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.rating.isNotBlank()) {
                        Text("${item.rating} IMDb", color = GREEN, fontSize = (6.5f * s).sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width((4 * s).dp))
                    }
                    val facts = listOfNotNull(item.year.takeIf { it.isNotBlank() }, item.runtime.takeIf { it.isNotBlank() })
                    Text(facts.joinToString("  "), color = Color.White.copy(alpha = 0.8f), fontSize = (6.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (item.genres.isNotEmpty()) {
                    Spacer(Modifier.height((3 * s).dp))
                    Text(item.genres.joinToString("  •  "), color = Color.White.copy(alpha = 0.9f), fontSize = (6.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A small round outlined button glyph on the wide card: + (save) or v (more). */
@Composable
private fun RingGlyph(s: Float, kind: String) {
    Canvas(Modifier.size((14 * s).dp)) {
        val w = size.width
        drawCircle(Color.White.copy(alpha = 0.7f), w / 2 - w * 0.04f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.07f))
        val st = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.08f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        val p = androidx.compose.ui.graphics.Path()
        if (kind == "+") { p.moveTo(w * 0.5f, w * 0.3f); p.lineTo(w * 0.5f, w * 0.7f); p.moveTo(w * 0.3f, w * 0.5f); p.lineTo(w * 0.7f, w * 0.5f) }
        else { p.moveTo(w * 0.32f, w * 0.42f); p.lineTo(w * 0.5f, w * 0.6f); p.lineTo(w * 0.68f, w * 0.42f) }
        drawPath(p, Color.White, style = st)
    }
}

/**
 * Under a row of wide cards, while the row has the focus: the selected title's facts (Movie · Adventure · 2026 ·
 * 2h 53m · IMDb 8.4) and its story in two lines. Away from the row it folds away.
 */
@Composable
private fun WideDetails(item: HeroItem?, shown: Boolean, s: Float) {
    Box(Modifier.fillMaxWidth().animateContentSize(tween(220))) {
        if (shown && item != null) Column(Modifier.padding(start = (EDGE * s + 3 * s).dp, top = (8 * s).dp).fillMaxWidth(0.62f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RawText(wideFacts(item).joinToString("  •  "), color = Color.White.copy(alpha = 0.92f), fontSize = (8.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.rating.isNotBlank() && item.rating != "0" && item.rating != "0.0") {
                    RawText("  •  ", color = Color.White.copy(alpha = 0.92f), fontSize = (8.5f * s).sp)
                    ImdbBadge(item.rating, s)
                }
            }
            if (item.overview.isNotBlank()) {
                Spacer(Modifier.height((4 * s).dp))
                RawText(item.overview, color = Color.White.copy(alpha = 0.85f), fontSize = (8.5f * s).sp, lineHeight = (12 * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The end of a library row: the whole list, in the Library. */
@Composable
private fun SeeAllCard(s: Float, modifier: Modifier, high: Float, onOpen: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.width((POSTER_W * 0.8f * s).dp).height((high * s).dp)
            .onFocusChanged { focused = it.isFocused }
            .tvPress(onKey = backKey(), onClick = onOpen)
            .cardFocus(s, focused, 5f)
            .background(Color.White.copy(alpha = if (focused) 0.16f else 0.07f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("See all", color = Color.White, fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold)
            Text("in My List", color = Color.White.copy(alpha = 0.6f), fontSize = (6.5f * s).sp)
        }
    }
}

// ───────────────────────────── apps ─────────────────────────────

/**
 * Your apps in a grid, [perRow] to a row (Settings → Apps & icons), the Apps folder ("All apps", if shown) where you
 * put it: OK opens, hold OK for its options. [onRow] gives each row's top and bottom on the screen; [onFocusRow] the
 * row with the focus.
 */
@Composable
private fun AppsGrid(
    app: GlassApp, s: Float, perRow: Int, appsFocus: FocusRequester, up: FocusRequester, below: FocusRequester, folderFocus: FocusRequester, tileFocus: HashMap<String, FocusRequester>,
    movingPkg: String?, onMoveKey: (KeyEvent) -> Boolean, onMenu: (AppEntry) -> Unit, onFolder: () -> Unit, onFolderMenu: () -> Unit,
    onRow: (Int, Float, Float) -> Unit, onFocusRow: (Int) -> Unit, inputs: InputsShown = InputsShown.With,
    /** An app selected (null: the Apps folder), for Top Shelf. */
    onAppFocus: (AppEntry?) -> Unit = {},
) {
    val ctx = LocalContext.current
    val settings = app.settings
    val allApps by app.apps.apps.collectAsState()
    // Kids mode: only the apps chosen for it (hidden ones too, when chosen), and no Apps folder.
    val kids = settings.kidsMode
    val apps = remember(allApps, settings.dockOrder, settings.hiddenApps, settings.showMobileApps, kids, settings.kidsApps, inputs) {
        val all = if (kids) settings.kidsApps.toSet().let { ok -> app.apps.ordered(includeHidden = true).filter { it.pkg in ok } } else app.apps.ordered()
        when (inputs) {
            InputsShown.With -> all
            InputsShown.Without -> all.filterNot { com.glasslauncher.tv.data.Inputs.isInput(it.pkg) }
            InputsShown.Only -> all.filter { com.glasslauncher.tv.data.Inputs.isInput(it.pkg) }
        }
    }
    val tiles: List<AppEntry?> = remember(apps, settings.folderPos, settings.showFolder, kids, inputs) {
        val p = settings.folderPos.let { if (it < 0 || it > apps.size) apps.size else it }
        apps.toMutableList<AppEntry?>().apply { if (settings.showFolder && !kids && inputs != InputsShown.Only) add(p, null) }
    }
    // Moving an app: it keeps the focus at every step (laid out again in its new place).
    LaunchedEffect(tiles, movingPkg) {
        val p = movingPkg ?: return@LaunchedEffect
        delay(30)
        runCatching { (if (p == FOLDER_KEY) folderFocus else tileFocus[p])?.requestFocus() }
    }
    var last by remember { mutableStateOf<String?>(null) }
    val keys = tiles.map { it?.pkg ?: FOLDER_KEY }
    val entryKey = keys.firstOrNull { it == last } ?: keys.firstOrNull()
    val n = perRow.coerceIn(APPS_MIN, APPS_MAX)
    val rows = tiles.chunked(n)
    val gap = (10 * s).dp
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = (EDGE * s).dp, vertical = (6 * s).dp)) {
        val tileW = (maxWidth - gap * (n - 1)) / n
        Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
            rows.forEachIndexed { r, row ->
                Row(
                    Modifier.onGloballyPositioned { c -> val y = c.positionInRoot().y; onRow(r, y, y + c.size.height) },
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    row.forEach { e ->
                        val k = e?.pkg ?: FOLDER_KEY
                        key(k) {
                            val base = Modifier.then(if (k == entryKey) Modifier.focusRequester(appsFocus) else Modifier)
                                .focusProperties { if (r == 0) this.up = up; if (r == rows.lastIndex) down = below }
                                .onFocusChanged { if (it.isFocused) { last = k; onFocusRow(r); onAppFocus(e) } }
                            if (e == null) AppTile(app, null, s, tileW, movingPkg == FOLDER_KEY, base.focusRequester(folderFocus), onMoveKey, onFolder, onFolderMenu)
                            else AppTile(app, e, s, tileW, movingPkg == e.pkg, base.focusRequester(tileFocus.getOrPut(e.pkg) { FocusRequester() }), onMoveKey,
                                { com.glasslauncher.tv.ui.AppLock.open(app, ctx, e) }, { onMenu(e) })
                        }
                    }
                }
            }
        }
    }
}

/** The TV's inputs in the apps' grid: among the apps, left out (they have their own row), or alone (that row). */
private enum class InputsShown { With, Without, Only }

/** How many apps a row of the grid can hold (Settings → Apps & icons → Apps per row). */
internal const val APPS_MIN = 3
internal const val APPS_MAX = 8

/** The Apps folder's place in the row (move mode). */
internal const val FOLDER_KEY = "__apps_folder__"

/** One app (or, for null, the Apps folder): its icon on a dark rounded plate, its name under it when selected. */
@Composable
private fun AppTile(
    app: GlassApp, entry: AppEntry?, s: Float, width: androidx.compose.ui.unit.Dp, moving: Boolean, modifier: Modifier,
    onMoveKey: (KeyEvent) -> Boolean, onClick: () -> Unit, onLong: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val back = backKey()
    // The theme's own tile (Settings › Look: Still Glass glass, Frosted frosted, Black AMOLED black…), as the original
    // Glassio's dock draws its icons; the corners as the selection's (cardFocus clips to the same).
    val radius = Ds.R_CARD * s
    // Only while it's on screen: Home is one long page, and every glass tile below the rows redrew its piece of the
    // picture with each frame the page moved (half of Home's frames late on the TV with Still Glass).
    var onScreen by remember { mutableStateOf(false) }
    Column(Modifier.scrollInside(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier.width(width).height(width / 1.6f)
                .onGloballyPositioned { c -> val b = c.boundsInWindow(); val seen = b.width > 0f && b.height > 0f; if (seen != onScreen) onScreen = seen }
                .onFocusChanged { focused = it.isFocused }
                .tvPress(onLong = onLong, onKey = { ev -> onMoveKey(ev) || back(ev) }, onClick = onClick)
                .cardFocus(s, focused, 7f, if (moving) 1.08f else 1.05f)
                // White tiles (Black on white): the selected one gets a dark ring. Lifted a little and a shade greyer, it
                // was hard to pick out among the others.
                .then(if (focused && app.settings.tileStyle == "bow") Modifier.border((2.2f * s).dp, Ds.Ink,
                    RoundedCornerShape((Ds.R_CARD * s).dp)) else Modifier),
            contentAlignment = Alignment.Center,
        // Settings › Apps & icons › App tiles: Glass (live, the picture through) or Frosted (the theme's frosted plate,
        // as the Apps folder draws many tiles: lighter for a slow TV).
        ) { if (onScreen) TilePlate(app.settings.tileStyle, focused, s, radius.dp, flat = app.settings.appTiles != "glass") {
            if (entry == null) {
                val all by app.apps.apps.collectAsState()
                val preview = remember(all, app.settings.dockOrder) { app.apps.ordered(includeHidden = true).take(6) }
                Column(Modifier.fillMaxSize().padding((6 * s).dp), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                    preview.chunked(3).forEach { row ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                            row.forEach { e ->
                                val art by produceState(app.apps.cachedArtwork(e), e.pkg, app.apps.artLook) { value = app.apps.artwork(e) }
                                Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape((3 * s).dp)).background(Color.White.copy(alpha = 0.06f))) {
                                    IconArt(art, "", app.settings.tileStyle, s * 0.35f)
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            } else {
                val art by produceState(app.apps.cachedArtwork(entry), entry.pkg, app.apps.artLook) { value = app.apps.artwork(entry) }
                // Colour on focus (Settings › Apps & icons), as in the original Glassio's dock: the icons white at rest,
                // the selected one in its own colours on the focus plate chosen.
                if (app.settings.focusColor) {
                    val lit = animateFloatAsState(if (focused) 1f else 0f, tween(220), label = "appLit")
                    // On white tiles (Black on white) the icons rest dark: white glyphs (HDMI…) were white on white.
                    FocusColorArt(art, entry.label, s, lit, app.settings.focusPlate, restOnLight = app.settings.tileStyle == "bow")
                } else IconArt(art, entry.label, app.settings.tileStyle, s)
            }
            if (moving) Text("◀ ▶ ▲ ▼  ·  OK", color = Color.White, fontSize = (7 * s).sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (3 * s).dp).clip(RoundedCornerShape((4 * s).dp))
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = (5 * s).dp, vertical = (1 * s).dp))
        } }
        Spacer(Modifier.height((5 * s).dp))
        Text(if (entry == null) "All apps" else entry.label, color = Color.White.copy(alpha = if (focused) 0.95f else 0f), fontSize = (7.5f * s).sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(width), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

// ───────────────────────────── menus ─────────────────────────────

/**
 * Hold OK on Continue watching: carry on, its page, your other apps, mark it watched, your lists; a channel's: watch and
 * record. Taking it out of the row is a line of its own on every one.
 */
private fun watchMenu(app: GlassApp, ctx: android.content.Context, scope: kotlinx.coroutines.CoroutineScope, item: HeroItem, onDialog: (DialogState) -> Unit, onTitle: (HeroItem) -> Unit) {
    val settings = app.settings
    val cards = LiveCards
    val live = cards.isLive(item); val app1 = AppsWatching.isIt(item)
    val lines = ArrayList<Pair<String, () -> Unit>>()
    val remove = "Remove from Continue Watching" to {
        if (live) cards.hide(ctx, item) else if (app1) AppsWatching.hide(ctx, item) else app.cw.remove(item.key)
        toast(ctx, "Removed from Continue Watching · ${item.name}")
    }
    fun show(sub: String, wide: Boolean) {
        val pic = if (wide) item.background.ifBlank { item.poster } else item.poster.ifBlank { item.background }
        // (A channel with nothing of its show: its logo.)
        onDialog(MenuDialog(item.name, lines + remove, picture = pic.ifBlank { item.logo }, sub = sub, common = true, row = RowHere.name, card = true,
            // (A channel's logo stays off its show's picture: the name says what's on.)
            wide = if (live || app1) "" else item.background, logo = if (live || app1) "" else item.logo,
            progress = if (item.upNext || item.progress <= 0f) -1f else item.progress, left = !live, shape = if (pic.isBlank()) MenuArt.LOGO else if (wide || item.poster.isBlank()) MenuArt.WIDE else MenuArt.POSTER))
    }
    if (app1) {
        lines += "Open in ${item.source}" to { AppsWatching.open(ctx, item) }
        show(item.sub.ifBlank { item.source }, true)
    } else if (!live) {
        val vod = com.glasslauncher.tv.data.VodCards
        if (vod.isIt(item)) lines += (if (item.upNext) "Play" else "Resume") to { vod.resume(app, item) { onTitle(item) } }
        if (NuvioLaunch.playable(ctx, settings) && !vod.isIt(item)) lines += (if (item.upNext) "Play" else "Resume") to { NuvioLaunch.resume(ctx, settings, app.http, item) }
        lines += "Open" to { onTitle(item) }
        for (t in listOfNotNull(NuvioLaunch.resolve(ctx, settings, item).takeIf { vod.isIt(item) && NuvioLaunch.playable(ctx, settings) }) + NuvioLaunch.others(ctx, settings, item))
            lines += "Open in ${NuvioLaunch.shortName(t)}" to { NuvioLaunch.open(ctx, settings, app.http, item, t) }
        if (app.cw.canMarkWatched(item.key)) lines += (if (item.sub.isNotBlank()) "Mark ${item.sub} as watched" else "Mark as watched") to {
            app.cw.markWatched(item.key, item.name) { ok ->
                toast(ctx, if (ok) "Marked as watched · ${item.name}" else "Couldn't mark ${item.name} as watched. Try again")
            }
        }
        lines += listLines(app, ctx, item)
        show(sheetSub(item), false)
    } else {
        lines += "Watch" to { LiveCards.open(ctx, item) }
        val channel = item.id.removePrefix("ch:").toIntOrNull()
        val sub = item.sub.ifBlank { "Live TV" }
        if (item.type == cards.TYPE_RECORDING || channel == null) show(sub, true)
        else scope.launch {
            // A channel on now (the last one, a followed match): what's on can be recorded too.
            val recording = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.glasslauncher.tv.live.LiveHome.recordingNow(ctx, channel) }.getOrDefault(false)
            }
            lines += (if (recording) "Stop recording" else "Record this show") to {
                scope.launch {
                    val said = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { com.glasslauncher.tv.live.LiveHome.recordNow(ctx, channel) }.getOrElse { "Couldn't record: ${it.message}" }
                    }
                    toast(ctx, said)
                }
                Unit
            }
            show(sub, true)
        }
    }
}

/** A title's line under its name in its options sheet: Series · 2025 · Resume S1 · E3. Pure. */
internal fun sheetSub(item: HeroItem): String = listOfNotNull(
    if (item.type.equals("movie", true)) "Film" else if (item.type.isNotBlank()) "Series" else null,
    item.year.takeIf { it.isNotBlank() },
    item.sub.takeIf { it.isNotBlank() }?.let { (if (item.upNext) "Next " else "Resume ") + it },
).joinToString(" · ")

/** The Home row the selection is in ("" on the big picture): a card's sheet can move or hide it. */
object RowHere {
    @Volatile var name = ""
    /** The selected row's name and titles (rows of titles only), for See all. */
    @Volatile var title = ""
    @Volatile var items: List<HeroItem> = emptyList()
    /** It's a chart: its titles have their places. */
    @Volatile var ranked = false
    /** The row page asked for (See all), drawn over Home. */
    val open = androidx.compose.runtime.mutableStateOf<RowPageAsk?>(null)
    /** Where the selection goes back to on Home (the row it was in, on the card it was on), e.g. after the Up next card. */
    @Volatile var back: androidx.compose.ui.focus.FocusRequester? = null
}

/** Home's rows made with its first frame (the big picture counts as one); the rest come one a frame after. */
private const val HOME_FIRST_ROWS = 4
