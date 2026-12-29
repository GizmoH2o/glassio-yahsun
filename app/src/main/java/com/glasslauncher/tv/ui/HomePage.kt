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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
/** The space over a row's name, from the cards above (from the dock a little more); from its name's top to its cards. */
private const val ROW_GAP = 28f
private const val DOCK_GAP = 32f
private const val NAME_H = 33f
/** Where the selected row's name stops on the screen; how high a row above is still seen, and gone; under the last row. */
private const val ROW_STOP = 75f
private const val ROW_SEEN = 48f
private const val ROW_GONE = 20f
private const val PAGE_END = 12f
/** The big picture's title, against its usual size. */
internal const val HERO_LOGO = 1.3f
// 136 (was 104): wide enough for its lines at the lifted small-text size (legibleSp), "Yesterday 9:00 AM  Out now" whole.
internal const val AIRING_W = 160f
private const val WATCH_W = 168f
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
 * your apps in a dock and your rows (which comes first: Settings › Home › Rows on Home › First under the picture), as on
 * Apple TV. Going down, the row you're in stops at the same height, and the picture softens behind it and follows the
 * title selected. In the dock, the picture is of what you were watching in the app selected.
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
    /** How far into its rows the page is, 0 (the top, the dock with it) to 1: the picture softens behind them. */
    soft: androidx.compose.runtime.MutableFloatState,
    /** The tab bar's Home tab, where Up from the big picture goes (none in Kids mode). */
    tabFocus: FocusRequester,
    /** A title's page. */
    onTitle: (HeroItem) -> Unit,
    /** Goes up by one when Home's in front again after a title's page: the focus back where it was. */
    restoreFocus: Int,
    /** The Today page (Your day's card). */
    onToday: () -> Unit = {},
    /** Live TV's page (the dock's Live TV, with nothing on to open). */
    onLivePage: () -> Unit = {},
    /** True while Control Center or the notifications are over the page. */
    covered: () -> Boolean = { false },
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
    val liveTile = settings.dockLive && settings.menuLive && !kids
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
    val forYouWhy = remember(forYouList, cwItems, movies, series) {
        ForYou.reasons(forYouList, cwItems.filter { it.id.startsWith("tt") }, (movies + series).map { app.shelf.filled(it) })
    }
    val quickList = remember(movies, series, auto, infoRev) {
        if (!auto) emptyList() else Moods.pick((movies + series).map { app.shelf.filled(it) }, null, 30, emptySet(), false).takeIf { it.size >= 4 }.orEmpty()
    }
    // (First under the picture, and no favourites: the channels you watched last.)
    val liveNow = livePage?.let { if (settings.homeFirst == "live") com.glasslauncher.tv.live.LiveHome.nowRow(it) else it.onNow.toList() }.orEmpty()
    val parts = buildList {
        if (showAiring) add(Part.Airing)
        if (watchItems.isNotEmpty()) add(Part.Watch)
        if (liveNow.isNotEmpty()) add(Part.LiveNow)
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
        if (anyApps || liveTile) add(Part.Apps)
        if (anyInputs) add(Part.Inputs)
        if (showWidgets) add(Part.Widgets)
    }.let { present ->
        // As Settings › Home › Home rows arranges them: the big picture first, the rows in your order, without those off.
        // Offline: only what works without the internet (your rows, apps, inputs), not the rows it would fill.
        val off = settings.homeHidden.split(',').toSet() + if (com.glasslauncher.tv.data.Online.up.value) emptySet()
            else setOf("Trending", "RecFilms", "RecSeries", "ForYou", "Because", "Added", "Season", "Col1", "Col2", "Col3")
        listOf(Part.Hero) + com.glasslauncher.tv.data.HomeRows.order(settings.homeOrder, settings.homeFirst)
            .mapNotNull { n -> present.firstOrNull { it.name == n } }.filter { it.name !in off }
    }
    /** The dock is right under the big picture: one screen, nothing moves going down to it. */
    val pictureOnly = settings.homeFirst == "picture"
    val dockFirst = parts.getOrNull(1) == Part.Apps && !pictureOnly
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
        val l = rowLists[inPart]; RowHere.title = l?.first.orEmpty(); RowHere.items = l?.second.orEmpty(); RowHere.ranked = inPart in CHARTS && !kids; RowHere.collection = inPart in colParts
    }
    // Back from a title's page: where it was opened from.
    var titleFromPart by remember { mutableStateOf(Part.Hero) }
    val heroMore = remember { FocusRequester() }
    var fromMore by remember { mutableStateOf(false) }
    /** The collection a card's row is, when it's one: played in its order (Settings › On demand › Play collections). */
    fun collectionHere(): FromCollection.From? = when (inPart) {
        in colParts -> rowLists[inPart]?.let { (name, list) -> FromCollection.From(name, list, false) }
        else -> mineList.firstOrNull { Collections.row(it.slot) == inPart.name }?.let { FromCollection.From(it.name, forKids(it.titles), true) }
    }
    val toTitle: (HeroItem) -> Unit = { item -> titleFromPart = inPart; FromCollection.open(item, collectionHere()); onTitle(item) }
    /** OK on a card: its page, or straight to playing (Settings › Home › OK on a card); with no player app, always its page. */
    val openCard: (HeroItem) -> Unit = { item ->
        if (settings.cardOk == "play" && NuvioLaunch.playable(ctx, settings)) com.glasslauncher.tv.data.VodCards.play(app, ctx, item, FromCollection.set(collectionHere())) else toTitle(item)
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
    // In the dock (Settings › Home › Apps and icons › Top Shelf): what you were watching in the app selected.
    var dockAt by remember { mutableStateOf("") }
    val onDock = settings.topShelf && !kids && inPart == Part.Apps
    val track by com.glasslauncher.tv.data.NowPlaying.track.collectAsState()
    val song = track?.takeIf { it.pkg == dockAt && it.title.isNotBlank() }
    var dockShown by remember { mutableStateOf<HeroItem?>(null) }
    val dockClock = if (onDock && dockAt == DOCK_LIVE) widgetNow else null      // (until when: looked at again every half minute)
    LaunchedEffect(onDock, dockAt, song?.title, song?.playing, watchItems, liveCards, dockClock) {
        if (!onDock) { dockShown = null; return@LaunchedEffect }
        if (dockShown != null) delay(160)       // not for each tile passed on the way
        dockShown = withContext(Dispatchers.Default) {
            val shelf = com.glasslauncher.tv.data.TopShelf
            val label = when (dockAt) { DOCK_LIVE -> Lang.tr("Live TV"); FOLDER_KEY -> Lang.tr("All apps"); else -> app.apps.ordered(includeHidden = true).firstOrNull { it.pkg == dockAt }?.label.orEmpty() }
            when {
                dockAt == DOCK_LIVE -> liveCards.firstOrNull { it.type == LiveCards.TYPE_MATCH || it.type == LiveCards.TYPE_CHANNEL }
                    ?.let { shelf.onDock(it, shelf.liveLine(it.sub, LiveCards.until(it)?.let { t -> Dates.time(t) }.orEmpty(), Lang::tr)) }
                    ?: shelf.plain(dockAt, label, Lang.tr("Your channels and guide"))
                dockAt == FOLDER_KEY -> shelf.plain(dockAt, label, Lang.tr("Every app, and what's plugged in"))
                song != null -> shelf.plain("$dockAt:${song.title}", song.title, listOf(if (song.playing) song.artist else Lang.tr("Paused"), label).filter { it.isNotBlank() }.joinToString("  ·  "))
                else -> shelf.picks(dockAt, watchItems, (savedList + movies + series + catalogItems).map { enriched[it.key] ?: app.shelf.filled(it) }, label)
                    .firstOrNull { it.background.isNotBlank() }?.let { shelf.onDock(it, shelf.line(it, label, Lang::tr)) }
                    ?: shelf.plain(dockAt, label, Lang.tr("OK opens it"))
            }
        }
    }
    val hero = if (onDock && dockShown != null) dockShown else if (following) pickedFull else slide
    // The phone remote's: the title selected in a row, else the big picture's.
    androidx.compose.runtime.SideEffect { OnTv.home = selected.takeIf { inPart != Part.Hero && inPart != Part.Apps } ?: slide }
    // Prime Video's motion: this picture changes its way (HomeScreen reads it before its change starts).
    FollowMotion.url = if (following && primeMotion) hero?.background else null
    // (An app with no picture of its own: the big picture's, softened.)
    val behind = if (hero != null && com.glasslauncher.tv.data.TopShelf.isDock(hero) && hero.background.isBlank()) slide?.background else hero?.background
    LaunchedEffect(behind) { onBackdrop(behind?.takeIf { it.isNotBlank() }) }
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
    LaunchedEffect(hero?.key, hero?.logo, hero?.overview, hero?.sub) {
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
        androidx.compose.runtime.snapshotFlow { textItem?.takeIf { trailerReady && !com.glasslauncher.tv.data.TopShelf.isDock(it) } }.distinctUntilChangedBy { it?.key }.collectLatest { restingOn ->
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
    /** Each row's top on the page, px, and how long the page is. */
    val tops = remember { mutableStateMapOf<Part, Float>() }
    var pageH by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val offset = remember { Animatable(0f) }
    val reduceMotion = LocalReduceMotion.current
    val screenPx = screenH * density
    val unit = s * density
    val atTop = inPart == Part.Hero || dockFirst && inPart == Part.Apps
    LaunchedEffect(inPart, atTop, tops[inPart], pageH, screenPx) {
        val target = if (atTop) 0f else rowStop(tops[inPart] ?: return@LaunchedEffect, pageH, screenPx, unit)
        // Prime Video's motion: 400 ms on its own curve (measured from recordings); the others': 560 ms, settling slowly.
        if (reduceMotion) offset.snapTo(target)
        else if (settings.primeMotion) atOwnSpeed(settings.homeTvSpeed) { offset.animateTo(target, tween(PRIME_PAGE_MS, easing = PrimePageEasing)) }
        else atOwnSpeed(settings.homeTvSpeed) { offset.animateTo(target, tween(560, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f))) }
    }
    // The picture softens behind the rows (HomeScreen draws it so), and is clear again at the top; the words go with it.
    // In the dock it softens behind an app with no picture of its own, too: there the words stay.
    val stage = onDock && dockShown?.background?.isBlank() == true
    val away = remember { androidx.compose.runtime.mutableFloatStateOf(soft.floatValue) }
    suspend fun glide(of: androidx.compose.runtime.MutableFloatState, to: Float) {
        if (reduceMotion) of.floatValue = to
        else atOwnSpeed(settings.homeTvSpeed) { androidx.compose.animation.core.animate(of.floatValue, to, animationSpec = tween(520, easing = CubicBezierEasing(0.2f, 0.6f, 0.2f, 1f))) { v, _ -> of.floatValue = v } }
    }
    LaunchedEffect(atTop) { glide(away, if (atTop) 0f else 1f) }
    LaunchedEffect(atTop && !stage) { glide(soft, if (atTop && !stage) 0f else 1f) }
    // The big picture's words and buttons stand over what's first: the dock, or a row that starts above the screen's foot.
    val heroH = screenH - (if (pictureOnly) 0f else if (dockFirst) DOCK_FOOT + dockHeight(settings.dockApps) else 145f) * s

    // Back: from a row to the first row, from there to the big picture (then, as before, the screensaver if set).
    val firstRow = parts.getOrNull(1)
    BackHandler(enabled = visible && movingPkg == null && inPart != Part.Hero && inPart != firstRow) { runCatching { firstRow?.let { req(it).requestFocus() } } }
    BackHandler(enabled = visible && movingPkg == null && inPart != Part.Hero && inPart == firstRow) { runCatching { heroFocus.requestFocus() } }

    val defaultSpec = LocalBringIntoViewSpec.current
    Box(Modifier.fillMaxSize().clipToBounds()) {
        // An app with no title of its own to show: its banner's colours over the picture (a song's cover, its colours).
        var stageWash by remember { mutableStateOf(false) }
        val stageArt by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, dockAt, song?.art) {
            val e = app.apps.ordered(includeHidden = true).firstOrNull { it.pkg == dockAt }
            val made = e?.let { app.apps.cachedArtwork(it) ?: app.apps.artwork(it) }
            // (A see-through icon has no ground to take a colour from: the softened picture shows instead.)
            stageWash = song?.art != null || made?.transparent == false
            value = song?.art?.asImageBitmap() ?: made?.bmp
        }
        DockStage(stageArt, stage && stageWash && stageArt != null)
        // Nothing scrolls by itself: the page moves (above) and each row scrolls along (its own default).
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoPageScroll) {
            Column(
                Modifier.fillMaxWidth().layout { m, c ->
                    val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    layout(p.width, c.maxHeight) { p.placeWithLayer(0, 0) { translationY = -offset.value } }
                }.onSizeChanged { pageH = it.height.toFloat() },
            ) {
                // ── the big picture
                Box(Modifier.fillMaxWidth().height(heroH.dp)) { Isolated {
                    // Its own scope: a new title's words recompose this, not the whole page under it.
                    val said = textItem
                    // Up from the dock, its app's words are still there for a moment: the buttons are already the big picture's.
                    val shown = if (said != null && com.glasslauncher.tv.data.TopShelf.isDock(said)) slide else said
                    LaunchedEffect(shown?.key) {
                        val t = shown ?: return@LaunchedEffect
                        delay(700)
                        withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.glasslauncher.tv.data.TitleDetails.load(app.http, t) } }
                    }
                    val fade = { 1f - away.floatValue }
                    val foot = if (dockFirst) 18f else if (pictureOnly) 34f else 23f
                    // In the dock only the words are wanted: the buttons and the dots go (Up brings them back).
                    val buttonsA = animateFloatAsState(if (onDock) 0f else 1f, tween(if (reduceMotion) 0 else 250), label = "heroButtons")
                    if (said != null && (shown != null || onDock)) {
                        @Suppress("NAME_SHADOWING") val shown = shown ?: said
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
                            steps = steps, of = said, buttons = { buttonsA.value }, words = { textA.value }, art = stageArt.takeIf { stage && dockAt != FOLDER_KEY && dockAt != DOCK_LIVE }, square = song != null,
                            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = (foot * s).dp).graphicsLayer { alpha = fade() })
                        if (slides.size > 1) Dots(slides.size, index.mod(slides.size), s,
                            Modifier.align(Alignment.BottomEnd).padding(end = (EDGE * s).dp, bottom = (foot * s).dp).graphicsLayer { alpha = fade() * buttonsA.value })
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
                val pad = if (appleMotion()) 12f else 6f        // over and under a row's cards (CardRow)
                /** A row's place on the page: the space over it, where it is, and gone once it's above the one you're in. */
                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                @Composable fun Modifier.place(part: Part): Modifier {
                    val i = parts.indexOf(part)
                    val gap = if (i <= 1) 0f else if (parts[i - 1] == Part.Apps) DOCK_GAP else ROW_GAP - pad
                    return fillMaxWidth().padding(top = (gap * s).dp)
                        .onGloballyPositioned { tops[part] = it.positionInParent().y }
                        .graphicsLayer {
                            alpha = if (inPart == part) 1f else rowSeen((tops[part] ?: 0f) - offset.value, unit)
                            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                        }
                        .onFocusChanged { if (it.hasFocus) inPart = part }
                        // Control Center or the notifications over the page: no row takes the selection. (The page's own canFocus
                        // stops at a row's focus group, so the dock got it as the profile button let go, and the picture changed.)
                        .focusProperties { @Suppress("DEPRECATION") enter = { if (covered()) FocusRequester.Cancel else FocusRequester.Default } }
                }
                @Composable fun section(part: Part, title: String, note: String = "", content: @Composable () -> Unit) {
                    Column(Modifier.place(part)) {
                        Row(Modifier.padding(start = (EDGE * s).dp).heightIn(min = ((NAME_H - pad) * s).dp), verticalAlignment = Alignment.Top) {
                            val own = com.glasslauncher.tv.data.HomeRows.name(settings.homeNames, part.name)
                            if (own.isNotEmpty()) RawText(own, color = Color.White, fontSize = (17 * s).sp, lineHeight = (21 * s).sp, fontWeight = FontWeight.Bold)
                            else Text(title, color = Color.White, fontSize = (17 * s).sp, lineHeight = (21 * s).sp, fontWeight = FontWeight.Bold)
                            // (Motion › Apple TV: the heading alone, as on Apple TV.)
                            if (note.isNotBlank() && !appleMotion()) {
                                Spacer(Modifier.width((8 * s).dp))
                                Text(note, color = Color.White.copy(alpha = 0.6f), fontSize = (9 * s).sp, modifier = Modifier.padding(top = (7 * s).dp))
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
                // ── For You: large cards that say why
                @Composable fun largeRow(part: Part, title: String, list: List<HeroItem>) = section(part, title) {
                    rowLists[part] = title to list
                    CardRow(s, req(part), above(part), below(part), list.map { it.key }) { i, mod ->
                        val item = list[i]
                        LargeCard(app.shelf.filled(item), forYouWhy[item.key]?.let { (seen, name) -> Lang.tr(if (seen) "Because you watched" else "More like") + " " + name }.orEmpty(), s, mod,
                            onFocused = { selected = item }, onOpen = { openCard(item) },
                            onHold = { if (!kids) onDialog(titleMenu(app, ctx, item, scope, onDialog, toTitle, home = true)) })
                    }
                }
                val appsRow: @Composable () -> Unit = {
                if (Part.Apps in parts) Box(Modifier.place(Part.Apps)) {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides defaultSpec) {
                        val liveNow = liveCards.firstOrNull { it.type == LiveCards.TYPE_MATCH || it.type == LiveCards.TYPE_CHANNEL }
                        HomeDock(app, s, appsFocus, above(Part.Apps), below(Part.Apps), folderFocus, tileFocus, movingPkg, onMoveKey, onAppMenu, onFolder, onFolderMenu,
                            inputs = if (inputsApart) InputsShown.Without else InputsShown.With, over = dockFirst, live = liveTile,
                            onLive = { if (liveNow != null) LiveCards.open(ctx, liveNow) else onLivePage() },
                            onLiveMenu = { if (liveNow != null) watchMenu(app, ctx, scope, liveNow, onDialog, toTitle) else onLivePage() }, onAt = { dockAt = it })
                    }
                }
                }
                val inputsRow: @Composable () -> Unit = {
                if (anyInputs) section(Part.Inputs, "Inputs") {
                    HomeDock(app, s, req(Part.Inputs), above(Part.Inputs), below(Part.Inputs), remember { FocusRequester() }, tileFocus, movingPkg,
                        onMoveKey, onAppMenu, onFolder, onFolderMenu, inputs = InputsShown.Only, over = false)
                }
                }
                val widgetsRow: @Composable () -> Unit = {
                if (showWidgets) section(Part.Widgets, "At a glance") {
                    CardRow(s, req(Part.Widgets), above(Part.Widgets), below(Part.Widgets), widgetKeys) { i, mod ->
                        val k = widgetKeys[i]
                        val w = weatherNow
                        when {
                            k == "today" -> TodayWidget(todayCounts, w?.temp(settings.weatherF).orEmpty(), s, mod) { onToday() }
                            k == "weather" && w != null -> WeatherWidget(w, weatherDays, settings.weatherF, s, mod) { app.weather.reload() }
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
                                val list = if (now) liveNow else lp.soon.toList()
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
                            Part.ForYou -> if (settings.forYouCards == "posters") recs(p, "For You", forYouList, "Picked on this TV from what you watch") else largeRow(p, "For You", forYouList)
                            Part.Apps -> appsRow()
                            Part.Inputs -> inputsRow()
                            Part.Widgets -> widgetsRow()
                        }
                    }
                }
            }
        }
    }
}

/** Where the page stands (px it has moved up) for a row whose top is at [top]: its name always at the same height, but never past the page's end. Pure. */
internal fun rowStop(top: Float, page: Float, screen: Float, unit: Float): Float = minOf(top - ROW_STOP * unit, page + PAGE_END * unit - screen).coerceAtLeast(0f)

/** How much of a row shows with its name at [y] (px from the screen's top): gone once it's under the bar at the top. Pure. */
internal fun rowSeen(y: Float, unit: Float): Float = ((y / unit - ROW_GONE) / (ROW_SEEN - ROW_GONE)).coerceIn(0f, 1f)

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
    /** What the words are of, when that's not the buttons' [item]: an app selected in the dock. */
    of: HeroItem = item,
    /** How much the buttons show, and the words. */
    buttons: () -> Float = { 1f }, words: () -> Float = { 1f },
    /** In the dock, an app with no title to show: its banner, or ([square]) the cover of the song it plays. */
    art: androidx.compose.ui.graphics.ImageBitmap? = null, square: Boolean = false,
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
    Column(modifier.padding(start = (EDGE * s).dp).width((if (LocalHighContrast.current) 420 * textGrow() else 450f).let { (it * s).dp }).then(backing)) {
        // In steps or Quick the page fades the words itself: only the current title's are drawn (an AnimatedContent with
        // no transition kept the old ones a frame longer, and a busy start-up left both on screen). All at once: they fade.
        val said: @Composable (HeroItem) -> Unit = { it ->
            if (com.glasslauncher.tv.data.TopShelf.isDock(it)) DockWords(it, art, square, settings, s)
            else Column {
                // Why it's here, over the logo, when there's a reason.
                if (reason != null) {
                    Text(reason, color = Color.White.copy(alpha = 0.85f), fontSize = (11 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height((6 * s).dp))
                }
                Box(Modifier.flightEnd(home = true, key = it.key, scale = settings.titleScale * HERO_LOGO)) { Title(it, settings.titleMode, settings.titleScale * HERO_LOGO, s) }
                Spacer(Modifier.height((13 * s).dp))
                // One line: Drama · 2026 · 1h 52m, and its rating.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val facts = listOfNotNull(it.sub.takeIf { t -> it.progress >= 0f && t.isNotBlank() }?.let { t -> Lang.tr("Continue") + " " + t },
                        it.genres.firstOrNull()?.takeIf { t -> t.isNotBlank() }?.let { t -> Lang.tr(t) } ?: Lang.tr(if (it.type.equals("movie", true)) "Movie" else "Series"),
                        it.year.takeIf { t -> t.isNotBlank() }, it.runtime.takeIf { t -> t.isNotBlank() })
                    RawText(facts.joinToString(" · "), color = Color.White, fontSize = (14 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (it.rating.isNotBlank() && it.rating != "0" && it.rating != "0.0") { Spacer(Modifier.width((10 * s).dp)); StarScore(it.rating, 14f, s) }
                }
                if (it.overview.isNotBlank()) {
                    Spacer(Modifier.height((6 * s).dp))
                    RawText(it.overview, color = Color.White.copy(alpha = 0.95f), fontSize = (14 * s).sp, lineHeight = (20 * s).sp, fontWeight = FontWeight.Medium,
                        maxLines = settings.synopsisLines.coerceIn(1, 5), overflow = TextOverflow.Ellipsis, modifier = Modifier.width((390 * s).dp))
                }
            }
        }
        Box(Modifier.graphicsLayer { alpha = words() }) {
        if (steps) androidx.compose.runtime.key(of.key) { said(of) }
        else AnimatedContent(
            targetState = of, contentKey = { it.key },
            transitionSpec = { fadeIn(tween(settings.transitionMs)) togetherWith fadeOut(tween((settings.transitionMs * 0.4f).toInt())) },
            label = "heroText",
        ) { said(it) }
        }
        Spacer(Modifier.height((20 * s).dp))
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
        Row(Modifier.wrapContentWidth(unbounded = true, align = Alignment.Start).graphicsLayer { alpha = buttons() }, verticalAlignment = Alignment.CenterVertically) {
            val svc = link
            HeroPlay(s, onPlayBtn,
                Modifier.focusRequester(heroFocus).focusProperties { this.down = down; this.up = up; right = moreFocus }
                    .onFocusChanged { onPlayBtn = it.isFocused }
                    .tvPress(onLong = onArt, onKey = { ev -> if (ev.key == Key.DirectionLeft && ev.type == KeyEventType.KeyDown) { onPrev(); true } else back(ev) }, onClick = onPlay))
            Spacer(Modifier.width((10 * s).dp))
            HeroRound("More info", INFO_PATH, s, onMoreBtn,
                Modifier.focusRequester(moreFocus).focusProperties { this.down = down; this.up = up; left = heroFocus; right = if (svc != null) svcFocus else saveFocus }
                    .onFocusChanged { onMoreBtn = it.isFocused }
                    .tvPress(onKey = back, onClick = onMore))
            if (svc != null) {
                Spacer(Modifier.width((10 * s).dp))
                HeroRound(svc.service, "", s, onSvcBtn,
                    Modifier.focusRequester(svcFocus).focusProperties { this.down = down; this.up = up; left = moreFocus; right = saveFocus }
                        .onFocusChanged { onSvcBtn = it.isFocused }
                        .tvPress(onKey = back, onClick = {
                            openService(ctx, item, svc)
                        }), pkg = svc.pkg)
            }
            Spacer(Modifier.width((10 * s).dp))
            HeroRound(if (saved) "In My List" else "My List", if (saved) CHECK_PATH else PLUS_PATH, s, onSaveBtn,
                Modifier.focusRequester(saveFocus).focusProperties { this.down = down; this.up = up; left = if (svc != null) svcFocus else moreFocus }
                    .onFocusChanged { onSaveBtn = it.isFocused }
                    .tvPress(onKey = { ev -> if (ev.key == Key.DirectionRight && ev.type == KeyEventType.KeyDown) { onNext(); true } else back(ev) }, onClick = onSave))
        }
    }
}

internal const val INFO_PATH = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 11v5.5M12 7.5v.3"
internal const val PLUS_PATH = "M12 5v14M5 12h14"
private const val CHECK_PATH = "M5 12.5l4.5 4.5L19 7.5"

/** Play: a white pill with its triangle; selected, it grows. */
@Composable
internal fun HeroPlay(s: Float, focused: Boolean, modifier: Modifier) {
    val sc = liftOf(focused, 1.07f)
    Row(
        modifier.graphicsLayer { scaleX = sc; scaleY = sc; if (focused) { shadowElevation = 14f * s; shape = Ds.Pill } }.clip(Ds.Pill)
            // (Not selected, a little less than white: which one is can be told without its size, as with Reduce motion.)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.78f)).height((40 * s).dp).padding(start = (19 * s).dp, end = (22 * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayGlyph(Modifier.size((11 * s).dp), Ds.Ink)
        Spacer(Modifier.width((8 * s).dp))
        Text("Play", color = Ds.Ink, fontSize = (15 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** A round button beside Play: its icon ([path], or the app's own for [pkg]); selected, white and larger. [label]: read out. */
@Composable
internal fun HeroRound(label: String, path: String, s: Float, focused: Boolean, modifier: Modifier, pkg: String? = null) {
    val sc = liftOf(focused, 1.07f)
    val said = Lang.tr(label)
    val th = homeTheme()
    Box(
        modifier.graphicsLayer { scaleX = sc; scaleY = sc; if (focused) { shadowElevation = 14f * s; shape = CircleShape } }.size((40 * s).dp).clip(CircleShape)
            .background(if (focused) Color.White else if (th.glass) Color.Transparent else th.surfaceHi).semantics { contentDescription = said },
        contentAlignment = Alignment.Center,
    ) {
        if (!focused && th.glass) GlassPanel(Modifier.matchParentSize(), (20 * s).dp, style = th.style, darken = 0.2f, refract = false) { Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.10f))) }
        if (pkg != null) ServiceIcon(pkg, s * 1.5f) else LineIcon(path, Modifier.size((18 * s).dp), if (focused) Ds.Ink else Color.White) }
}

/** In the dock, over the picture: the title you were watching in that app and one line on it; or the app's own banner (a song's cover and name). */
@Composable
private fun DockWords(item: HeroItem, art: androidx.compose.ui.graphics.ImageBitmap?, square: Boolean, settings: com.glasslauncher.tv.data.Settings, s: Float) = Column {
    val plain = item.background.isBlank()
    if (plain && art != null) {
        Box(Modifier.size(((if (square) 120 else 200) * s).dp, ((if (square) 120 else 113) * s).dp).clip(RoundedCornerShape((15 * s).dp)).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(art, null, contentScale = if (square || art.width > art.height * 1.3f) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height((14 * s).dp))
    }
    if (!plain && item.logo.isNotBlank() && settings.titleMode != "text") Title(item, "logo", settings.titleScale * HERO_LOGO, s)
    else if (!(plain && art != null && !square)) RawText(item.name, color = Color.White, fontSize = ((if (square) 26 else if (plain) 46 else 34) * s).sp, lineHeight = ((if (square) 30 else if (plain) 50 else 38) * s).sp,
        fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height((13 * s).dp))
    RawText(if (plain && art != null && !square) item.name + "  ·  " + item.sub else item.sub, color = Color.White, fontSize = (15 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Which title of the big picture is on: a dot each, the current one long and white; in line with the buttons. */
@Composable
private fun Dots(total: Int, current: Int, s: Float, modifier: Modifier) {
    val max = 10
    val start = (current / max) * max
    Row(modifier.height((40 * s).dp), horizontalArrangement = Arrangement.spacedBy((6 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in start until minOf(total, start + max)) {
            val on = i == current
            val w by animateDpAsState(if (on) (22 * s).dp else (5 * s).dp, spring(0.8f, 500f), label = "dot")
            Box(Modifier.width(w).height((5 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 0.96f else 0.5f)))
        }
    }
}

/** ★ 8.6. */
@Composable
internal fun StarScore(rating: String, size: Float, s: Float) = Row(verticalAlignment = Alignment.CenterVertically) {
    RawText("★", color = Color(0xFFF6B526), fontSize = (size * s).sp)
    Spacer(Modifier.width((4 * s).dp))
    RawText(rating, color = Color.White, fontSize = (size * s).sp, fontWeight = FontWeight.SemiBold)
}

/** For You's card: the title's wide picture with its lettering ([PosterShape.LARGE]), and [why] it's here. */
@Composable
private fun LargeCard(item: HeroItem, why: String, s: Float, modifier: Modifier, onFocused: () -> Unit, onOpen: () -> Unit, onHold: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val art = rememberPoster(item, PosterShape.LARGE, PosterArt.cornerOf(LARGE_W, LARGE_R))
    Box(
        modifier.width((LARGE_W * s).dp).height((LARGE_W * 9 / 16 * s).dp).onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvPress(onLong = onHold, onKey = backKey(), onClick = onOpen).cardFocus(s, focused, LARGE_R, 1.035f).background(CARD).loadingSweep(art == null).watchedBar(item.key, s),
    ) {
        if (art != null) androidx.compose.foundation.Image(art, item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else RawText(item.name, color = Color.White, fontSize = (20 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.align(Alignment.BottomStart).padding(start = (18 * s).dp, end = (18 * s).dp, bottom = (38 * s).dp))
        if (why.isNotEmpty()) RawText(why, color = Color.White, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = (18 * s).dp, bottom = (15 * s).dp).width((225 * s).dp))
    }
}
private const val LARGE_W = 320f
private const val LARGE_R = 15f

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
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.2f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
        if (a.out && now - e.released < 3 * 24 * 3600_000L) Text("NEW", color = Color.White, fontSize = (5.5f * s).sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.TopStart).padding((4 * s).dp).clip(RoundedCornerShape((1.5f * s).dp)).background(RED).padding(horizontal = (3 * s).dp))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = (5 * s).dp, vertical = (4 * s).dp)) {
            RawText(a.item.name, color = Color.White, fontSize = (7.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
 * Continue watching: the picture with its logo and progress (NEW EPISODE and +N when newer episodes are out), and
 * under it what it is: the title and how much is left, then the episode (S2 · E5 and its title), the channel with its
 * country, or the film's year and length.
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

/** What a Continue watching card is, under its picture. */
@Composable
private fun WatchInfo(item: HeroItem, s: Float, focused: Boolean) {
    val live = LiveCards.isLive(item)
    val dim = Color.White.copy(alpha = 0.6f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        RawText(item.name, color = Color.White.copy(alpha = if (focused) 1f else 0.85f), fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (!live && item.progress >= 0f) {
            val left = (100 - Math.round(item.progress.coerceIn(0f, 1f) * 100)).coerceIn(1, 100)
            Spacer(Modifier.width((6 * s).dp))
            Text("$left% left", color = dim, fontSize = (7 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
    Spacer(Modifier.height((2.5f * s).dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        val other = AppsWatching.isIt(item)
        val series = !live && item.sub.isNotBlank() && (!other || com.glasslauncher.tv.data.HomeShelf.episodeOf(item.sub) != null)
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
            // Live TV: the channel (its number and name), then its country; a film: its year and length.
            val line = if (live) item.sub else if (other) item.sub.ifBlank { item.source } else listOf(if (item.type.equals("movie", true)) "Movie" else "Series", item.year, item.runtime)
                .filter { it.isNotBlank() }.joinToString("  ·  ")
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
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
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
        // The title: its logo, else its name.
        // (Above the label at the bottom, when there's one: a long name ran under it.)
        val under = if (newer > 0 || item.upNext) 17 else 12
        if (!logoOnly) {
            if (item.logo.isNotBlank()) AsyncImage(remember(item.logo) { req(ctx, item.logo, 300, 100) }, item.name, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = (8 * s).dp, bottom = (under * s).dp).size(width = (82 * s).dp, height = (26 * s).dp))
            // (Another app's video: its picture has its own words, and its long name runs under the card; here only while nothing is there.)
            else if (!AppsWatching.isIt(item) || appleLook() && !focused) RawText(item.name, color = Color.White, fontSize = (8.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = (8 * s).dp, bottom = (under * s).dp, end = (8 * s).dp))
        }
        // How many newer episodes are out, in the one label (it was "+2" at the top as well).
        if (newer > 0) Text(if (newer == 1) "NEW EPISODE" else "$newer NEW EPISODES", color = Color.White, fontSize = (5.5f * s).sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (5 * s).dp).clip(RoundedCornerShape((1.5f * s).dp)).background(RED).padding(horizontal = (4 * s).dp))
        else if (item.upNext) Text("UP NEXT", color = Color.Black, fontSize = (5.5f * s).sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (5 * s).dp).clip(RoundedCornerShape((1.5f * s).dp)).background(Color.White).padding(horizontal = (4 * s).dp))
        if (item.progress >= 0f) {
            val p = item.progress.coerceIn(0f, 1f)
            val accent = RED
            Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((2.5f * s).dp)) {
                drawRect(Color.White.copy(alpha = 0.25f))
                drawRect(accent, size = Size(size.width * p, size.height))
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
    /** It's a collection of Home's: its titles play in its order. */
    @Volatile var collection = false
    /** The row page asked for (See all), drawn over Home. */
    val open = androidx.compose.runtime.mutableStateOf<RowPageAsk?>(null)
    /** Where the selection goes back to on Home (the row it was in, on the card it was on), e.g. after the Up next card. */
    @Volatile var back: androidx.compose.ui.focus.FocusRequester? = null
}

/** Home's rows made with its first frame (the big picture counts as one); the rest come one a frame after. */
private const val HOME_FIRST_ROWS = 4
