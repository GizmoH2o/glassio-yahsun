package com.glasslauncher.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.Moods
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val KEYS = "abcdefghijklmnopqrstuvwxyz1234567890".map { it.toString() }

/**
 * Search everything from one box: your library, titles (Cinemeta, no account needed), what's on in the TV guide, your
 * recordings, Live TV's channels and your apps; each can be left out with Search everything off. A keyboard of
 * its own (the system's covers half the screen), results as you type. [query] is held by Home, so coming back from a
 * title finds it as you left it; [active]: this page is the one on (not under a title's page).
 */
@Composable
fun SearchPage(app: GlassApp, s: Float, query: MutableState<String>, active: Boolean, downAsk: Int = 0, toTabs: FocusRequester? = null, onClose: () -> Unit, onTitle: (HeroItem) -> Unit) {
    val ctx = LocalContext.current
    val lastKey = remember { mutableStateOf("a") }
    val keyFocus = remember { FocusRequester() }
    var inResults by remember { mutableStateOf(false) }
    val leaving = androidx.compose.runtime.rememberCoroutineScope()
    // Back: from the results to the keyboard, then the words cleared, then out (opened from Live TV: back to it).
    BackHandler(enabled = active) {
        when {
            inResults -> runCatching { keyFocus.requestFocus() }
            query.value.isNotEmpty() -> query.value = ""
            SearchFilter.backTo.value == "live" -> {
                SearchFilter.backTo.value = ""
                // (This page stays until Live TV is over it: closed first, Home showed for a moment on the way.)
                if (com.glasslauncher.tv.live.HomeApps.toLive(ctx)) leaving.launch { delay(Handover.COVER_MS); onClose() } else onClose()
            }
            else -> onClose()
        }
    }
    // Left for another page (a tab, Home): Back from Search goes Home next time, not to Live TV.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { SearchFilter.backTo.value = "" } }
    // A channel still playing in the small window: out of the results' way.
    androidx.compose.runtime.DisposableEffect(Unit) { MiniLive.low.value = true; onDispose { MiniLive.low.value = false } }
    val q = query.value
    // What the titles' search last finished for: until it has, "Searching…", not "Nothing found".
    var searchedFor by remember { mutableStateOf("") }
    val titlesAll by produceState(emptyList<HeroItem>(), q) {
        if (q.length < 2) { value = emptyList(); searchedFor = q; return@produceState }
        delay(350)      // not at every key
        value = withContext(Dispatchers.IO) {
            val found = async { app.recs.search(likeTarget(q) ?: q) }
            // Your Jellyfin server's titles first; a server that doesn't answer never holds up the rest.
            val jf = app.cw.jellyfin
            // (In a scope of its own: a request can't be cut short, only left behind.)
            val own = if (!app.settings.searchJellyfin || !jf.connected || likeTarget(q) != null) emptyList() else {
                val asked = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).async { runCatching { jf.search(q, 10).map { com.glasslauncher.tv.data.heroOf(jf, it) } }.getOrDefault(emptyList()) }
                kotlinx.coroutines.withTimeoutOrNull(2_500) { asked.await() }.orEmpty()
            }
            (own + found.await()).distinctBy { it.key }
        }.take(20)
        searchedFor = q
    }
    val channelsAll by produceState(emptyList<LiveHome.Airing>(), q) {
        if (q.length < 2) { value = emptyList(); return@produceState }
        delay(350)
        value = withContext(Dispatchers.IO) { runCatching { LiveHome.findChannels(ctx, q, 12) }.getOrDefault(emptyList()) }
    }
    val everything = app.settings.searchEverything
    // The guide's shows: with Search everything on, or asked for (the Live TV and On now filters).
    val filterNow = SearchFilter.now.value
    val guideOn = everything || filterNow == "live" || filterNow == "onnow"
    val liveOnly = filterNow == "live"
    val showsAll by produceState(emptyList<LiveHome.Airing>(), q, guideOn, liveOnly) {
        if (q.length < 2 || !guideOn) { value = emptyList(); return@produceState }
        delay(350)
        value = withContext(Dispatchers.IO) { runCatching { LiveHome.findShows(ctx, q, if (liveOnly) 30 else 12) }.getOrDefault(emptyList()) }
    }
    // Shows that are over but on catch-up (as Live TV's own search had them): OK plays one from its start.
    val catchupAll by produceState(emptyList<LiveHome.Airing>(), q, guideOn, liveOnly) {
        if (q.length < 2 || !guideOn) { value = emptyList(); return@produceState }
        delay(400)
        value = withContext(Dispatchers.IO) { runCatching { LiveHome.findCatchup(ctx, q, if (liveOnly) 30 else 12) }.getOrDefault(emptyList()) }
    }
    // On Live TV's results with nothing typed: the channels watched lately, as Live TV's own search began.
    val recentChannels by produceState(emptyList<LiveHome.Airing>(), q.isEmpty(), liveOnly) {
        value = if (q.isNotEmpty() || !liveOnly) emptyList()
            else withContext(Dispatchers.IO) { runCatching { LiveHome.recentChannels(ctx, 12) }.getOrDefault(emptyList()) }
    }
    // Follow (Live TV's own search had it in its bar): what's typed, its airings into reminders and the Following page.
    val liveReady = remember { LiveHome.ready(ctx) }
    var followRev by remember { mutableStateOf(0) }
    val following = remember(q, followRev) { q.trim().length >= 3 && liveReady && runCatching { LiveHome.follows(ctx, q.trim()) }.getOrDefault(false) }
    val recordingsAll by produceState(emptyList<LiveHome.Airing>(), q, guideOn) {
        if (q.length < 2 || !guideOn) { value = emptyList(); return@produceState }
        delay(350)
        value = withContext(Dispatchers.IO) { runCatching { LiveHome.findRecordings(ctx, q, 12) }.getOrDefault(emptyList()) }
    }
    val saved by app.library.saved.collectAsState()
    val watch by app.library.watchlist.collectAsState()
    val nuvio by app.library.nuvioList.collectAsState()
    val stremio by app.library.stremioList.collectAsState()
    val mineAll = remember(q, everything, saved, watch, nuvio, stremio) {
        if (q.length < 2 || !everything) emptyList()
        else (saved + watch + nuvio + stremio).distinctBy { it.key }.filter { it.name.contains(q.trim(), ignoreCase = true) }.take(20)
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ask = LocalAsk.current
    val hold = liveHold()
    val allApps by app.apps.apps.collectAsState()
    val appsAll = remember(q, allApps) { if (q.length < 2) emptyList() else app.apps.ordered(includeHidden = true).filter { it.label.contains(q, ignoreCase = true) }.take(8) }
    // The filters along the top (one search for everything, as the streaming apps' search): each list only under its own.
    val filter = SearchFilter.now.value
    fun on(vararg f: String) = filter == "all" || filter in f
    val resultsTop = remember { FocusRequester() }
    val mine = if (on("titles")) mineAll else emptyList()
    val titles = if (on("titles")) titlesAll else emptyList()
    val shows = if (on("live", "onnow")) showsAll.filter { filter != "onnow" || it.start <= System.currentTimeMillis() } else emptyList()
    val recordings = if (on("live")) recordingsAll else emptyList()
    val catchup = if (on("live")) catchupAll else emptyList()
    val channels = if (on("live", "onnow")) channelsAll.distinctBy { it.channel } else emptyList()
    val apps = if (on("apps")) appsAll else emptyList()
    val rows by app.recs.rows.collectAsState()
    LaunchedEffect(Unit) { if (rows.trending.isEmpty()) withContext(Dispatchers.IO) { runCatching { app.recs.refresh() } } }
    // Nothing typed: the mood and time filters, across your library, the catalogs and the charts.
    val moods = app.settings.moodFilters
    val kids = app.settings.kidsMode
    var mood by remember { mutableStateOf<Moods.Mood?>(null) }
    var maxMinutes by remember { mutableStateOf(0) }
    val filtering = moods && q.length < 2 && (mood != null || maxMinutes > 0)
    val catalog by app.catalogs.items.collectAsState()
    val going by app.cw.items.collectAsState()
    val info by app.shelf.info.collectAsState()
    val pool = remember(filtering, saved, watch, nuvio, stremio, catalog, rows) {
        if (!filtering) emptyList<HeroItem>() else (saved + watch + nuvio + stremio) + going.filter { it.type == "movie" || it.type == "series" } + catalog + rows.trending + rows.films + rows.series
    }
    var looking by remember { mutableStateOf(false) }
    LaunchedEffect(pool) {
        if (pool.isEmpty()) return@LaunchedEffect
        looking = true
        runCatching { app.shelf.lookUp(Moods.lacking(pool.distinctBy { it.key }).take(Moods.LOOKUP)) }
        looking = false
    }
    val fitting = remember(pool, mood, maxMinutes, info, kids) {
        val mineKeys = (saved + watch + nuvio + stremio).map { it.key }.toSet()
        Moods.pick(pool.map { app.shelf.filled(it) }, mood, maxMinutes, mineKeys, kids)
    }
    // As you type: names that fit, at once (no waiting on the search), from your lists, Continue watching and the catalogs.
    val suggestions = remember(q, catalog, rows, saved, nuvio, stremio, going) {
        val t = q.trim()
        if (t.isEmpty()) emptyList() else (going + saved + watch + nuvio + stremio + catalog + rows.trending + rows.films + rows.series)
            .map { it.name }.filter { it.isNotBlank() }.distinct()
            .filter { n -> !n.equals(t, true) && (n.startsWith(t, true) || n.split(' ').any { w -> w.startsWith(t, true) }) }
            .sortedBy { if (it.startsWith(t, true)) 0 else 1 }.take(4)
    }
    // Nothing typed: what was searched lately (kept once a title was opened from it, or its results stayed up a while).
    var recentRev by remember { mutableStateOf(0) }
    val recent = remember(recentRev, q.isEmpty()) { RecentSearches.all(ctx).take(4) }
    LaunchedEffect(q) { if (q.trim().length >= 3) { delay(6_000); if (titlesAll.isNotEmpty() || channelsAll.isNotEmpty()) RecentSearches.add(ctx, q) } }
    // People: TMDB's, by name; OK on one shows their titles in a row under them.
    val peopleAll by produceState(emptyList<com.glasslauncher.tv.data.TitlePeople.Person>(), q) {
        if (q.trim().length < 3) { value = emptyList(); return@produceState }
        delay(450)
        value = withContext(Dispatchers.IO) { app.recs.searchPeople(q) }
    }
    val people = if (on("titles")) peopleAll.distinctBy { it.id } else emptyList()
    var person by remember { mutableStateOf<com.glasslauncher.tv.data.TitlePeople.Person?>(null) }
    LaunchedEffect(q) { person = null }
    val titlesOn = on("titles")
    val theirs by produceState(emptyList<HeroItem>(), person, titlesOn) {
        val p = person
        value = if (p == null || !titlesOn) emptyList() else withContext(Dispatchers.IO) { app.recs.titlesOf(p.id) }.let { l -> if (kids) l.filter { com.glasslauncher.tv.data.HeroPicks.isKids(it) } else l }
    }
    // "Something like Severance" (typed or said): titles like it, first.
    val likeOf = remember(q) { likeTarget(q) }
    val like by produceState<Pair<HeroItem, List<HeroItem>>?>(null, likeOf) {
        val t = likeOf
        if (t == null) { value = null; return@produceState }
        delay(350)
        value = withContext(Dispatchers.IO) {
            // The one meant: of those with exactly that name, one you have or that's in the catalogs, else the newest
            // (Severance the series, not the 2006 film).
            val known = (going + saved + watch + nuvio + stremio + catalog + rows.trending + rows.films + rows.series).map { it.id }.toSet()
            app.recs.search(t).let { r ->
                val exact = r.filter { it.name.equals(t, true) }.ifEmpty { r.take(1) }
                exact.firstOrNull { it.id in known } ?: exact.maxByOrNull { it.year.take(4).toIntOrNull() ?: 0 }
            }?.let { base -> base to app.recs.similar(base).filter { it.key != base.key }.take(16) }?.takeIf { it.second.isNotEmpty() }
        }
    }
    // Episodes by their name, across the series in your library (what Home knows of them).
    val shelfInfo by app.shelf.info.collectAsState()
    val shelfSeries by app.shelf.series.collectAsState()
    val episodesFound = remember(q, filter, shelfInfo, shelfSeries) {
        val t = q.trim()
        if (t.length < 3 || !on("titles")) emptyList() else shelfSeries.flatMap { sr ->
            shelfInfo[sr.key]?.episodes.orEmpty().filter { it.title.contains(t, ignoreCase = true) }.map { sr to it }
        }.take(12)
    }
    // Misspelled? The nearest name you have or the catalogs have.
    val didYouMean = remember(q, catalog, rows, saved, nuvio, stremio, going) {
        val t = q.trim()
        if (t.length < 4) null else closestName(t, (going + saved + watch + nuvio + stremio + catalog + rows.trending + rows.films + rows.series).map { it.name })
    }
    val lastTitle = remember { mutableStateOf<String?>(null) }
    val lastFocus = remember { FocusRequester() }
    LaunchedEffect(downAsk) { if (downAsk > 0) runCatching { keyFocus.requestFocus() } }     // Down from the tabs
    // In front again: back on the title you came from, else the keyboard.
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        delay(120)
        // Opened from its tab: the selection stays on the tab (as on Apple TV); Down goes to the keyboard.
        if (lastTitle.value == null && TabHandoff.holding(Screen.Search)) return@LaunchedEffect
        if (lastTitle.value == null || runCatching { lastFocus.requestFocus() }.isFailure) runCatching { keyFocus.requestFocus() }
    }

    // Each row of results, top to bottom; the last column of keys goes to the first, any card's Left to the keyboard.
    val mineRow = remember { RowEntry() }
    val titleRow = remember { RowEntry() }
    val showRow = remember { RowEntry() }
    val recordRow = remember { RowEntry() }
    val channelRow = remember { RowEntry() }
    val catchRow = remember { RowEntry() }
    val recentRow = remember { RowEntry() }
    val appRow = remember { RowEntry() }
    val moodRow = remember { RowEntry() }
    val likeRow = remember { RowEntry() }
    val epRow = remember { RowEntry() }
    val peopleRow = remember { RowEntry() }
    val theirsRow = remember { RowEntry() }
    // A title opened from the results: the words kept as a recent search.
    val openTitle: (HeroItem) -> Unit = { h -> if (q.trim().length >= 2) RecentSearches.add(ctx, q); onTitle(h) }
    val timeRow = remember { RowEntry() }
    val genreRow = remember { RowEntry() }
    val genresOn = app.settings.searchGenres
    val chips = moods && q.length < 2
    val hasTitles = if (filtering) fitting.isNotEmpty() else if (q.length < 2) rows.trending.isNotEmpty() else titles.isNotEmpty()
    val hasChannels = q.length >= 2 && channels.isNotEmpty()
    // Settings too (as the streaming apps' search finds their settings): a card that opens them searched for the words.
    val settingsCard = q.trim().length >= 3 && on("settings")
    val hasApps = q.length >= 2 && apps.isNotEmpty() || settingsCard
    val hasRecent = q.isEmpty() && recentChannels.isNotEmpty()
    val order = listOfNotNull(recentRow.takeIf { hasRecent }, moodRow.takeIf { chips }, timeRow.takeIf { chips }, genreRow.takeIf { chips && genresOn && q.length < 2 && !filtering }, likeRow.takeIf { q.length >= 2 && like != null && on("titles") }, mineRow.takeIf { q.length >= 2 && mine.isNotEmpty() }, titleRow.takeIf { hasTitles },
        epRow.takeIf { episodesFound.isNotEmpty() }, peopleRow.takeIf { q.length >= 2 && people.isNotEmpty() }, theirsRow.takeIf { q.length >= 2 && person != null && theirs.isNotEmpty() },
        // On Live TV's results the channels come first (as on Live TV's own page); elsewhere after the shows.
        channelRow.takeIf { hasChannels && liveOnly },
        showRow.takeIf { q.length >= 2 && shows.isNotEmpty() }, catchRow.takeIf { q.length >= 2 && catchup.isNotEmpty() }, recordRow.takeIf { q.length >= 2 && recordings.isNotEmpty() },
        channelRow.takeIf { hasChannels && !liveOnly }, appRow.takeIf { hasApps })
    fun above(r: RowEntry) = order.getOrNull(order.indexOf(r) - 1)?.req
    fun below(r: RowEntry) = order.getOrNull(order.indexOf(r) + 1)?.req ?: FocusRequester.Cancel
    val toResults = order.firstOrNull()?.req ?: FocusRequester.Cancel

    // Voice, where the TV has a recogniser: what's said goes in the box, and it searches as if typed.
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { said ->
            when (val cmd = voiceCommand(said)) {
                null -> query.value = said.trim().take(60)
                is VoiceCommand.Page -> { app.requestSettings.intValue = cmd.code; app.requestSettingsRev.intValue++ }
                is VoiceCommand.Channel -> runCatching { ctx.startActivity(LiveHome.search(ctx, said)) }
                is VoiceCommand.Play -> scope.launch {
                    // The title it names: yours first (Continue watching, My List), else the first found.
                    val mineNow = (app.cw.items.value + app.library.saved.value + app.library.nuvioList.value + app.library.stremioList.value)
                    val t = mineNow.firstOrNull { it.name.equals(cmd.title, true) } ?: withContext(Dispatchers.IO) { app.recs.search(cmd.title).firstOrNull() }
                    if (t == null) { query.value = cmd.title; return@launch }
                    val cwOne = app.cw.items.value.firstOrNull { it.key == t.key }
                    if (NuvioLaunch.playable(ctx, app.settings)) com.glasslauncher.tv.data.VodCards.play(app, ctx, cwOne ?: t) else onTitle(t)
                }
            }
        }
    }
    val voiceAsk = remember(Lang.code.value) {
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, Lang.locale().toLanguageTag())
    }
    val canVoice = remember { voiceAsk.resolveActivity(ctx.packageManager) != null }
    // The remote's microphone opened it: listening straight away (a moment after the page is up).
    // (Watched through snapshotFlow: clearing the request mustn't cancel the wait before listening.)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { SearchFilter.listen.value }.collect { on ->
            if (!on) return@collect
            SearchFilter.listen.value = false
            if (!canVoice) return@collect
            kotlinx.coroutines.delay(250)
            runCatching { voice.launch(voiceAsk) }
        }
    }

    // Settings › Search › Keyboard: One row (as on Apple TV) puts the letters across the top and the results under them;
    // Up from the results' first row goes to the letters, and Left stays in the results.
    val rowKeys = app.settings.searchKeys == "row"
    val resultsUp = if (rowKeys) keyFocus else toTabs
    val resultsLeft = if (rowKeys) FocusRequester.Cancel else keyFocus
    val channelsRow: @Composable () -> Unit = {
        Spacer(Modifier.height((10 * s).dp))
        DsHeading("Live TV", s)
        PrimeRow(modifier = Modifier.leftRoom(s), state = channelRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            itemsIndexed(channels, key = { _, a -> a.channel }) { i, a -> ChannelCard(a, s, channelRow.of(i).nav(up = above(channelRow) ?: resultsTop, down = below(channelRow), left = if (i == 0) resultsLeft else null, right = edge(i == channels.lastIndex))) { runCatching { ctx.startActivity(LiveHome.open(ctx, a.channel, false)) } } }
        }
    }
    val results: @Composable (Modifier) -> Unit = { mod ->
        androidx.compose.runtime.CompositionLocalProvider(LocalAppleCards provides appleLook()) {
        Column(mod.fillMaxHeight().verticalScroll(androidx.compose.foundation.rememberScrollState()).onFocusChanged { inResults = it.hasFocus }) {
            // Nothing typed: what's trending, so the page is never empty.
            // Offline: what still works, said once at the top (My List's titles and recordings are found as usual).
            if (!com.glasslauncher.tv.data.Online.up.value) {
                Text("You're offline. Your lists, recordings and apps are still searched; titles from the internet come back with the connection.",
                    color = Text2, fontSize = (9 * s).sp, modifier = Modifier.padding(bottom = (6 * s).dp))
            }
            if (q.length < 2) {
                if (hasRecent) {
                    DsHeading("Recently watched channels", s)
                    PrimeRow(modifier = Modifier.leftRoom(s), state = recentRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                        itemsIndexed(recentChannels, key = { _, a -> a.channel }) { i, a ->
                            ChannelCard(a, s, recentRow.of(i).nav(up = resultsUp, down = below(recentRow), left = if (i == 0) resultsLeft else null, right = edge(i == recentChannels.lastIndex))) {
                                runCatching { ctx.startActivity(LiveHome.open(ctx, a.channel, false)) }
                            }
                        }
                    }
                    Spacer(Modifier.height((10 * s).dp))
                }
                if (chips) {
                    DsHeading("In the mood for", s)
                    LazyRow(modifier = Modifier.leftRoom(s), state = moodRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (2 * s).dp, bottom = (3 * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                        val list = if (kids) Moods.ALL.filter { it.label != Moods.KIDS } else Moods.ALL
                        itemsIndexed(list, key = { _, it -> it.label }) { i, it ->
                            Chip(it.label, mood == it, s, moodRow.of(i).nav(up = above(moodRow) ?: resultsUp, down = timeRow.req, left = if (i == 0) resultsLeft else null, right = edge(i == list.lastIndex))) { mood = if (mood == it) null else it }
                        }
                    }
                    LazyRow(modifier = Modifier.leftRoom(s), state = timeRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (2 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                        itemsIndexed(Moods.TIMES, key = { _, it -> it.first }) { i, it ->
                            Chip(it.second, maxMinutes == it.first, s, timeRow.of(i).nav(up = moodRow.req, down = below(timeRow), left = if (i == 0) resultsLeft else null, right = edge(i == Moods.TIMES.lastIndex))) { maxMinutes = if (maxMinutes == it.first) 0 else it.first }
                        }
                    }
                    // Browse by genre: each opens its own page (popular films and series, and yours).
                    if (genresOn && !filtering) {
                        val gl = com.glasslauncher.tv.data.Browse.genres(kids)
                        Spacer(Modifier.height((4 * s).dp))
                        Text("Browse by genre", color = Text2, fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold)
                        LazyRow(modifier = Modifier.leftRoom(s), state = genreRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (3 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                            itemsIndexed(gl, key = { _, it -> it.name }) { i, g ->
                                Chip(g.name, false, s, genreRow.of(i).nav(up = timeRow.req, down = below(genreRow), left = if (i == 0) resultsLeft else null, right = edge(i == gl.lastIndex))) { onTitle(com.glasslauncher.tv.data.Browse.genrePage(g.name)) }
                            }
                        }
                    }
                    Spacer(Modifier.height((8 * s).dp))
                }
                if (filtering) {
                    val heading = listOfNotNull(mood?.label?.let { Lang.tr(it) }, Moods.TIMES.firstOrNull { it.first == maxMinutes }?.second?.let { Lang.tr(it) }).joinToString("  ·  ")
                    if (fitting.isNotEmpty()) TitlesRow(heading, fitting, s, titleRow, FocusRequester.Cancel, resultsLeft, timeRow.req, lastTitle, lastFocus, onTitle)
                    else Text(if (looking) "Looking through your titles…" else if (mood != null && maxMinutes > 0) "Nothing fits both yet. Try one filter." else "Nothing fits this yet.", color = Text2, fontSize = (11 * s).sp, modifier = Modifier.padding(top = (2 * s).dp))
                } else if (rows.trending.isNotEmpty()) TitlesRow("Trending now", rows.trending, s, titleRow, FocusRequester.Cancel, resultsLeft, if (chips) above(titleRow) ?: timeRow.req else above(titleRow) ?: resultsUp, lastTitle, lastFocus, onTitle)
            } else {
                // The filters: one search for everything, each kind on its own when wanted (Live TV's search opens on Live TV).
                // The Apple TV look: the filters together in one glass bar (as My List's), the one on lit in it.
                val bar = appleLook()
                Row(Modifier.padding(bottom = (8 * s).dp).then(if (bar) Modifier.clip(Ds.Pill).background(LocalTheme.current.surface)
                    .border((1 * s).dp, LocalTheme.current.rim, Ds.Pill).padding((3 * s).dp) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(((if (bar) 2 else 5) * s).dp)) {
                    // On Live TV's results: Follow what's typed (its airings get reminders; it's on the Following page).
                    val followChip = filter == "live" && q.trim().length >= 3 && liveReady && !q.trim().all { it.isDigit() }     // not a channel's number
                    SEARCH_FILTERS.forEachIndexed { i, (key, label) ->
                        Chip(label, filter == key, s, inBar = bar, modifier = (if (i == 0) Modifier.focusRequester(resultsTop) else Modifier).nav(up = resultsUp, left = if (i == 0) resultsLeft else null,
                            right = edge(i == SEARCH_FILTERS.lastIndex && !followChip))) { SearchFilter.now.value = key }
                    }
                    if (followChip) {
                        Spacer(Modifier.width((6 * s).dp))
                        Chip(if (following) Lang.tr("Following") + " “" + q.trim() + "”" else Lang.tr("Follow") + " “" + q.trim() + "”", following, s,
                            modifier = Modifier.nav(up = resultsUp, right = FocusRequester.Cancel)) {
                            val t = q.trim()
                            scope.launch {
                                val now = withContext(Dispatchers.IO) {
                                    runCatching { if (LiveHome.follows(ctx, t)) { LiveHome.unfollow(ctx, t); false } else { LiveHome.follow(ctx, t); true } }.getOrNull()
                                }
                                if (now != null) toast(ctx, Lang.tr(if (now) "Following" else "Not following") + " " + t)
                                followRev++
                            }
                        }
                    }
                }
                // Nothing yet (on the Settings filter its card is the result asked for, not a way on from nothing).
                val none = mine.isEmpty() && titles.isEmpty() && shows.isEmpty() && catchup.isEmpty() && recordings.isEmpty() && channels.isEmpty() && apps.isEmpty() && !(settingsCard && filter == "settings")
                if (none && searchedFor != q) {
                    Text("Searching…", color = Text2, fontSize = (11 * s).sp, modifier = Modifier.padding(top = (2 * s).dp))
                } else if (none) {
                    // Nothing: say so, and offer the way on (fewer words, or what's trending).
                    Text("Nothing found for “${q.trim()}” yet. Try fewer words, or a person's name.", color = Text2, fontSize = (11 * s).sp, modifier = Modifier.padding(top = (2 * s).dp))
                    Spacer(Modifier.height((8 * s).dp))
                    Row(horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        didYouMean?.let { m -> DsButton(Lang.tr("Did you mean") + " " + m + "?", s, Modifier.nav(left = resultsLeft), primary = true) { query.value = m.take(60) } }
                        DsButton("Clear the search", s, Modifier.nav(left = if (didYouMean == null) resultsLeft else null)) { query.value = "" }
                    }
                }
                if (channels.isNotEmpty() && liveOnly) channelsRow()
                like?.takeIf { on("titles") }?.let { (base, list) ->
                    TitlesRow(Lang.tr("More like") + " " + base.name, list, s, likeRow, below(likeRow), resultsLeft, resultsTop, lastTitle, lastFocus, openTitle)
                    Spacer(Modifier.height((10 * s).dp))
                }
                if (mine.isNotEmpty()) TitlesRow("In your library", mine, s, mineRow, below(mineRow), resultsLeft, above(mineRow) ?: resultsTop, lastTitle, lastFocus, openTitle)
                if (titles.isNotEmpty()) {
                    if (mine.isNotEmpty()) Spacer(Modifier.height((10 * s).dp))
                    TitlesRow("Titles", titles, s, titleRow, below(titleRow), resultsLeft, above(titleRow) ?: resultsTop, lastTitle, lastFocus, openTitle)
                }
                if (episodesFound.isNotEmpty()) {
                    Spacer(Modifier.height((10 * s).dp))
                    DsHeading("Episodes", s)
                    PrimeRow(modifier = Modifier.leftRoom(s), state = epRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        itemsIndexed(episodesFound, key = { _, (sr, e) -> "${sr.key}:${e.season}:${e.episode}" }) { i, (sr, e) ->
                            TextCard(e.title, "${sr.name} · S${e.season} · E${e.episode}", s, epRow.of(i).nav(up = above(epRow), down = below(epRow), left = if (i == 0) resultsLeft else null, right = edge(i == episodesFound.lastIndex))) {
                                RecentSearches.add(ctx, q)
                                if (NuvioLaunch.playable(ctx, app.settings)) NuvioLaunch.openEpisode(ctx, app.settings, app.http, sr, e.season, e.episode) else onTitle(sr)
                            }
                        }
                    }
                }
                if (people.isNotEmpty()) {
                    Spacer(Modifier.height((10 * s).dp))
                    DsHeading("People", s)
                    PrimeRow(radius = 28f, modifier = Modifier.leftRoom(s), state = peopleRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                        itemsIndexed(people, key = { _, p -> p.id }) { i, p ->
                            PersonCard(p, person?.id == p.id, s, peopleRow.of(i).nav(up = above(peopleRow), down = below(peopleRow), left = if (i == 0) resultsLeft else null, right = edge(i == people.lastIndex))) { if (app.settings.personPages) { RecentSearches.add(ctx, q); onTitle(com.glasslauncher.tv.data.Browse.personPage(p)) } else person = p }
                        }
                    }
                }
                val who = person
                if (who != null && theirs.isNotEmpty()) {
                    Spacer(Modifier.height((10 * s).dp))
                    TitlesRow(Lang.tr("With") + " " + who.name, theirs, s, theirsRow, below(theirsRow), resultsLeft, peopleRow.req, lastTitle, lastFocus, openTitle)
                }
                if (shows.isNotEmpty()) {
                    Spacer(Modifier.height((10 * s).dp))
                    DsHeading("On TV", s)
                    PrimeRow(modifier = Modifier.leftRoom(s), state = showRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        itemsIndexed(shows, key = { _, a -> a.key() }) { i, a ->
                            TextCard(a.title, LiveHome.whenLine(a) + "  ·  " + a.channelName, s, showRow.of(i).nav(up = above(showRow), down = below(showRow), left = if (i == 0) resultsLeft else null, right = edge(i == shows.lastIndex)), subTag = a.country, onLong = { hold(a) }) {
                                if (a.onNow(System.currentTimeMillis())) ctx.startActivity(LiveHome.open(ctx, a.channel, false))
                                else scope.launch { toast(ctx, withContext(Dispatchers.IO) { LiveHome.toggle(ctx, a, true) }) }
                            }
                        }
                    }
                }
                if (catchup.isNotEmpty()) {
                    Spacer(Modifier.height((10 * s).dp))
                    DsHeading("Catch-up", s)
                    PrimeRow(modifier = Modifier.leftRoom(s), state = catchRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        itemsIndexed(catchup, key = { _, a -> a.key() }) { i, a ->
                            TextCard(a.title, LiveHome.day(a.start, System.currentTimeMillis()) + ", " + LiveHome.time(a.start) + "  ·  " + a.channelName, s,
                                catchRow.of(i).nav(up = above(catchRow), down = below(catchRow), left = if (i == 0) resultsLeft else null, right = edge(i == catchup.lastIndex)), subTag = a.country) {
                                RecentSearches.add(ctx, q)
                                runCatching { ctx.startActivity(LiveHome.openCatchup(ctx, a)) }
                            }
                        }
                    }
                }
                if (recordings.isNotEmpty()) {
                    Spacer(Modifier.height((10 * s).dp))
                    DsHeading("Your recordings", s)
                    PrimeRow(modifier = Modifier.leftRoom(s), state = recordRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        itemsIndexed(recordings, key = { _, a -> a.recording }) { i, a ->
                            TextCard(a.title, a.channelName, s, recordRow.of(i).nav(up = above(recordRow), down = below(recordRow), left = if (i == 0) resultsLeft else null, right = edge(i == recordings.lastIndex)), subTag = a.country) {
                                ctx.startActivity(LiveHome.openRecording(ctx, a.recording))
                            }
                        }
                    }
                }
                if (channels.isNotEmpty() && !liveOnly) channelsRow()
                if (hasApps) {
                    Spacer(Modifier.height((10 * s).dp))
                    DsHeading(if (apps.isNotEmpty()) "Apps and settings" else "Settings", s)
                    PrimeRow(modifier = Modifier.leftRoom(s), state = appRow.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                        itemsIndexed(apps, key = { _, e -> e.pkg }) { i, e -> TextCard(e.label, "", s, appRow.of(i).nav(up = above(appRow), down = FocusRequester.Cancel, left = if (i == 0) resultsLeft else null, right = edge(i == apps.lastIndex && !settingsCard))) { com.glasslauncher.tv.ui.AppLock.open(app, ctx, e) } }
                        if (settingsCard) item(key = "settings") {
                            TextCard("Settings for “${q.trim()}”", "Opens Settings, searched", s, appRow.of(apps.size).nav(up = above(appRow), down = FocusRequester.Cancel,
                                left = if (apps.isEmpty()) resultsLeft else null, right = FocusRequester.Cancel)) {
                                SettingsAsk.query = q.trim()
                                app.requestSettings.intValue = 0; app.requestSettingsRev.intValue++
                            }
                        }
                    }
                }
            }
        }
        }
    }
    if (rowKeys) Column(Modifier.fillMaxSize().padding(start = (EDGE * s).dp, top = (6 * s).dp)) {
        Box(Modifier.width((520 * s).dp).clip(Ds.Pill).background(LocalTheme.current.surface).padding(horizontal = (11 * s).dp, vertical = (7 * s).dp)) {
            Text(q.ifEmpty { Lang.tr(if (everything) "Search everything" else "Titles, channels and apps") }, color = if (q.isEmpty()) Text2 else LocalTheme.current.ink,
                fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height((8 * s).dp))
        // The letters in one line, then Space, Delete, Clear all and the microphone at its end.
        LazyRow(contentPadding = PaddingValues(end = (EDGE * s).dp, top = (2 * s).dp, bottom = (2 * s).dp), horizontalArrangement = Arrangement.spacedBy((3.5f * s).dp)) {
            items(KEYS.size) { i -> val k = KEYS[i]
                Key(k, s, lastKey, keyFocus, Modifier.width((26 * s).dp).nav(up = toTabs, down = toResults, left = if (i == 0) FocusRequester.Cancel else null)) { query.value = (q + k).take(60) } }
            item { Key("Space", s, lastKey, keyFocus, Modifier.width((60 * s).dp).nav(up = toTabs, down = toResults)) { if (q.isNotEmpty() && !q.endsWith(" ")) query.value = "$q " } }
            item { Key("Delete", s, lastKey, keyFocus, Modifier.width((54 * s).dp).nav(up = toTabs, down = toResults)) { query.value = q.dropLast(1) } }
            item { Key("Clear all", s, lastKey, keyFocus, Modifier.width((58 * s).dp).nav(up = toTabs, down = toResults, right = if (!canVoice) FocusRequester.Cancel else null)) { query.value = "" } }
            if (canVoice) item { Key("Voice search", s, lastKey, keyFocus, Modifier.width((84 * s).dp).nav(up = toTabs, down = toResults, right = FocusRequester.Cancel)) { runCatching { voice.launch(voiceAsk) } } }
        }
        // Recent searches (nothing typed) or suggestions, as chips under the letters.
        val sideRow = if (q.isEmpty()) recent else suggestions
        if (sideRow.isNotEmpty()) LazyRow(contentPadding = PaddingValues(end = (EDGE * s).dp, top = (6 * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
            items(sideRow.size) { i -> val w = sideRow[i]
                Chip(w, false, s, Modifier.nav(up = keyFocus, down = toResults, left = if (i == 0) FocusRequester.Cancel else null, right = if (i == sideRow.lastIndex) FocusRequester.Cancel else null)) { query.value = w.take(60) } }
        }
        Spacer(Modifier.height((10 * s).dp))
        results(Modifier.weight(1f).fillMaxWidth())
    } else     Row(Modifier.fillMaxSize().padding(start = (EDGE * s).dp, top = (6 * s).dp), horizontalArrangement = Arrangement.spacedBy((22 * s).dp)) {
        // No scrolling or focus group on either side (it all fits): those columns take the focus themselves, with nothing to show for it.
        Column(Modifier.width(((if (appleMotion()) 246 else 206) * s * textGrow()).dp).fillMaxHeight()) {
            // The page's name as My List, Sport and News have theirs, what it searches under it.
            Text("Search", color = LocalTheme.current.ink, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold)
            Text(if (everything) "Search everything" else "Titles, channels and apps", color = Text2, fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = (2 * s).dp))
            Spacer(Modifier.height((4 * s).dp))
            Box(Modifier.fillMaxWidth().clip(Ds.Pill).background(LocalTheme.current.surface).padding(horizontal = (11 * s).dp, vertical = (7.5f * s).dp)) {
                Text(q.ifEmpty { "Type with the keys below" }, color = if (q.isEmpty()) Text2 else LocalTheme.current.ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height((8 * s).dp))
            KEYS.chunked(6).forEachIndexed { rowAt, line ->
                Row(Modifier.padding(bottom = (3.5f * s).dp), horizontalArrangement = Arrangement.spacedBy((3.5f * s).dp)) {
                    line.forEach { k ->
                        Key(k, s, lastKey, keyFocus, Modifier.weight(1f).then(if (k == line.last()) Modifier.nav(right = toResults) else Modifier).then(if (rowAt == 0) Modifier.nav(up = toTabs) else Modifier)) { query.value = (q + k).take(60) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy((3.5f * s).dp)) {
                Key("Space", s, lastKey, keyFocus, Modifier.weight(1.5f)) { if (q.isNotEmpty() && !q.endsWith(" ")) query.value = "$q " }
                Key("Delete", s, lastKey, keyFocus, Modifier.weight(1.4f)) { query.value = q.dropLast(1) }
                Key("Clear all", s, lastKey, keyFocus, Modifier.weight(1.6f).nav(right = toResults)) { query.value = "" }
            }
            if (canVoice) {
                Spacer(Modifier.height((3.5f * s).dp))
                Key("Voice search", s, lastKey, keyFocus, Modifier.fillMaxWidth().nav(right = toResults)) { runCatching { voice.launch(voiceAsk) } }
            }
            val side = if (q.isEmpty()) recent else suggestions
            if (side.isNotEmpty()) {
                Spacer(Modifier.height((10 * s).dp))
                Text(if (q.isEmpty()) "Recent searches" else "Suggestions", color = Text2, fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height((3 * s).dp))
                // Hold OK on a recent search: its menu, to forget just that one.
                side.forEach { w -> SideLine(w, s, Modifier.nav(right = toResults), onLong = if (q.isEmpty()) ({ ask(MenuDialog(w, listOf(
                    "Search" to { query.value = w.take(60) },
                    "Remove from recent searches" to { RecentSearches.remove(ctx, w); recentRev++; toast(ctx, Lang.tr("Removed from recent searches")) },
                ), sub = "Recent searches", card = true)) }) else null) { query.value = w.take(60) } }
                if (q.isEmpty()) SideLine(Lang.tr("Clear recent searches"), s, Modifier.nav(right = toResults), dim = true) { RecentSearches.clear(ctx); recentRev++ }
            }
        }
        results(Modifier.weight(1f))
    }
}

/** A filter: OK turns it on or off. */
@Composable
private fun Chip(label: String, on: Boolean, s: Float, modifier: Modifier, inBar: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val accent = LocalAccent.current
    val th = LocalTheme.current
    // In the Apple TV look's filter bar: the one on lit in the bar's lighter grey (no tick), as My List's filters.
    Text(
        (if (on && !inBar) "✓  " else "") + Lang.tr(label), color = if (focused) th.selInk else if (on) (if (inBar) th.ink else Color.White) else Text2, fontSize = (9.5f * s).sp,
        fontWeight = if (focused || on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick)
            .clip(RoundedCornerShape(50)).background(if (focused) th.sel else if (on) (if (inBar) th.surfaceHi else accent) else if (inBar) Color.Transparent else th.surface)
            .padding(horizontal = (9 * s).dp, vertical = (3.5f * s).dp),
    )
}

@Composable
private fun TitlesRow(title: String, list: List<HeroItem>, s: Float, entry: RowEntry, down: FocusRequester, keys: FocusRequester, toTabs: FocusRequester?, lastTitle: MutableState<String?>, lastFocus: FocusRequester, onTitle: (HeroItem) -> Unit) {
    DsHeading(title, s)
    PrimeRow(modifier = Modifier.leftRoom(s), state = entry.state, contentPadding = PaddingValues(start = (LEFT_ROOM * s).dp, end = (EDGE * s).dp, top = (4 * s).dp, bottom = (4 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
        itemsIndexed(list, key = { _, h -> h.key }) { i, h ->
            SmallPoster(h, s, apple = appleLook(), modifier = entry.of(i).nav(up = toTabs, down = down, left = if (i == 0) keys else null, right = edge(i == list.lastIndex)).then(if (h.key == lastTitle.value) Modifier.focusRequester(lastFocus) else Modifier), onFocused = { lastTitle.value = h.key }) { onTitle(h) }
        }
    }
}

@Composable
private fun Key(label: String, s: Float, lastKey: MutableState<String>, keyFocus: FocusRequester, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    Box(
        modifier.height(((if (appleMotion()) 30 else 26) * s).dp)
            .then(if (lastKey.value == label) Modifier.focusRequester(keyFocus) else Modifier)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) lastKey.value = label }
            .tvPress(onClick = onClick)
            .clip(RoundedCornerShape((Ds.R_ROW * s).dp))
            .background(if (focused) th.sel else th.surface),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (focused) th.selInk else th.ink, fontSize = (if (label.length > 1) 8.5f else if (appleMotion()) 14.5f else 11f).times(s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
private fun ChannelCard(a: LiveHome.Airing, s: Float, modifier: Modifier, onClick: () -> Unit) {
    val hold = liveHold()
    TextCard((if (a.number > 0) "${a.number}  " else "") + a.channelName, a.title, s, modifier, titleTag = a.country,
        onLong = { hold(a) }, onClick = onClick)
}

/** A plain card of text (a channel, an app). */
@Composable
internal fun TextCard(title: String, sub: String, s: Float, modifier: Modifier,
    /** A Live TV channel's country, as its tag after the title's line or the sub line ("" none), as everywhere else. */
    titleTag: String = "", subTag: String = "", onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    Column(
        modifier.width((150 * s).dp)
            .onFocusChanged { focused = it.isFocused }
            .tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, apple = LocalAppleCards.current)
            .background(if (focused) th.sel else th.surface)
            .padding(horizontal = (9 * s).dp, vertical = (7 * s).dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = if (focused) th.selInk else th.ink, fontSize = (9.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (titleTag.isNotEmpty()) { Spacer(Modifier.width((4 * s).dp)); CountryTag(titleTag, s * 0.85f, onLight = onLightPlate(th, focused)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sub.ifBlank { " " }, color = if (focused) th.selInk.copy(alpha = 0.7f) else Text2, fontSize = (8 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (subTag.isNotEmpty()) { Spacer(Modifier.width((4 * s).dp)); CountryTag(subTag, s * 0.85f, onLight = onLightPlate(th, focused)) }
        }
    }
}

/** Search's filters: the key, its label. */
private val SEARCH_FILTERS = listOf("all" to "All", "titles" to "Titles", "live" to "Live TV", "onnow" to "On now", "apps" to "Apps", "settings" to "Settings")

/** The filter Search is on ("all", "titles", "live", "onnow", "apps", "settings"); Live TV's Search sets "live" (Live TV's own page is this one). */
object SearchFilter {
    val now = androidx.compose.runtime.mutableStateOf("all")
    /** Where Back from Search goes: "live" (Live TV opened it: back there), "" (out, as usual). */
    val backTo = androidx.compose.runtime.mutableStateOf("")
    /** Search asked to start listening (the remote's microphone), taken once the page is up. */
    val listen = androidx.compose.runtime.mutableStateOf(false)
}

/** A line under the keyboard (a suggestion, a recent search): OK puts it in the box. */
@Composable
private fun SideLine(text: String, s: Float, modifier: Modifier, dim: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    RawText(text, color = if (focused) th.selInk else if (dim) Text2 else th.ink, fontSize = (9.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .clip(Ds.Pill).background(if (focused) th.sel else Color.Transparent)
            .padding(horizontal = (8 * s).dp, vertical = (4 * s).dp))
}

/** Someone found by name: their photo, round, the name and what they do under it; picked (their titles below) in the accent. */
@Composable
private fun PersonCard(p: com.glasslauncher.tv.data.TitlePeople.Person, picked: Boolean, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier.width((64 * s).dp).scrollInside(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size((56 * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, 28f, 1.08f, apple = appleLook()).clip(androidx.compose.foundation.shape.CircleShape).background(LocalTheme.current.surfaceHi)
            .border((2 * s).dp, if (picked) LocalAccent.current else Color.Transparent, androidx.compose.foundation.shape.CircleShape)) {
            coil3.compose.AsyncImage(p.photo, p.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height((4 * s).dp))
        RawText(p.name, color = if (focused) LocalTheme.current.ink else LocalTheme.current.ink.copy(alpha = 0.85f), fontSize = (7.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.role.isNotBlank()) Text(p.role, color = Text2, fontSize = (6.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "something like Severance", "similar to Heat", "like Dark": the title asked about; null for any other search. Pure. */
internal fun likeTarget(q: String): String? =
    Regex("^(?:something |anything |a film |a movie |a show |a series |shows |movies |films |series )?(?:like|similar to) (.+)$", RegexOption.IGNORE_CASE)
        .find(q.trim())?.groupValues?.get(1)?.trim()?.trimEnd('?', '.', '!')?.takeIf { it.length >= 2 }

/** What was searched lately (Search's empty page), newest first, eight at most. */
object RecentSearches {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("glass_search", android.content.Context.MODE_PRIVATE)
    fun all(c: android.content.Context): List<String> = sp(c).getString("recent", "").orEmpty().split('\n').filter { it.isNotBlank() }
    fun add(c: android.content.Context, q: String) {
        val t = q.trim()
        if (t.length < 2) return
        sp(c).edit().putString("recent", (listOf(t) + all(c).filterNot { it.equals(t, true) }).take(8).joinToString("\n")).apply()
    }
    fun clear(c: android.content.Context) = sp(c).edit().remove("recent").apply()
    fun remove(c: android.content.Context, q: String) = sp(c).edit().putString("recent", all(c).filterNot { it.equals(q, true) }.joinToString("\n")).apply()
}

/** A voice command: a page to open (requestSettings' code), a channel, or a title to play. */
sealed class VoiceCommand {
    class Page(val code: Int) : VoiceCommand()
    object Channel : VoiceCommand()
    class Play(val title: String) : VoiceCommand()
}

/** What was said, as a command; null for words to search for. Pure. */
internal fun voiceCommand(said: String): VoiceCommand? {
    val t = said.trim().lowercase().removePrefix("please ").removePrefix("go to ").removePrefix("open ").removePrefix("show ").trim()
    return when {
        t == "my list" || t == "my library" -> VoiceCommand.Page(101)
        t == "live tv" || t == "the guide" || t == "tv guide" -> VoiceCommand.Page(102)
        t == "settings" -> VoiceCommand.Page(0)
        Regex("""^(channel|watch channel)\s+\d{1,5}$""").matches(t) -> VoiceCommand.Channel
        t.startsWith("play ") && t.length > 6 -> VoiceCommand.Play(said.trim().substringAfter(' ').trim())
        else -> null
    }
}

/** The name closest to [q] (a few letters off, as a slip of the keys), or null when none is near enough. Pure. */
internal fun closestName(q: String, names: List<String>): String? {
    val t = q.lowercase()
    var best: String? = null
    var bestD = Int.MAX_VALUE
    for (n in names.distinct()) {
        val m = n.lowercase()
        if (m == t || m.length < 3) continue
        val d = editDistance(t, if (m.length > t.length + 3) m.take(t.length) else m)
        if (d < bestD) { bestD = d; best = n }
    }
    return best.takeIf { bestD in 1..maxOf(1, t.length / 4) }
}

private fun editDistance(a: String, b: String): Int {
    val dp = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        var prev = dp[0]; dp[0] = i
        for (j in 1..b.length) {
            val cur = dp[j]
            dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
    }
    return dp[b.length]
}

/** Room at a results row's left, so its first card isn't cut there when it grows as it's highlighted. */
private const val LEFT_ROOM = 8f

/** The row starts [LEFT_ROOM] further left; its padding there puts the cards back in line with the headings. */
private fun Modifier.leftRoom(s: Float): Modifier = layout { m, c ->
    val room = (LEFT_ROOM * s).dp.roundToPx()
    val p = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + room))
    layout((p.width - room).coerceAtLeast(0), p.height) { p.place(-room, 0) }
}
