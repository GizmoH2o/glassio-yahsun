package com.glasslauncher.tv.ui

import androidx.compose.ui.draw.drawWithContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.Browse
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.HeroPicks
import com.glasslauncher.tv.data.Moods
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.Online
import com.glasslauncher.tv.data.TitlePeople
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.LiveVoiceCommand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A tile of "What are you in the mood for?": a mood, or only a length. */
private class MoodPick(val label: String, val mood: Moods.Mood?, val minutes: Int, val picture: String)

/**
 * Search everything from one line: titles (Cinemeta, no account needed) and your lists, what's on in the TV guide, your
 * recordings, Live TV's channels, episodes, people, apps and settings. OK on the line brings
 * Glassio's keys (SearchKeys; or the TV's keyboard), with the results as you type; the microphone is next to it. [query] is held by Home, so coming back from a title finds it as you left it; [active]: this page is the one on (not under a title's page).
 */
@Composable
fun SearchPage(app: GlassApp, s: Float, query: MutableState<String>, active: Boolean, downAsk: Int = 0, toTabs: FocusRequester? = null, onClose: () -> Unit, onTitle: (HeroItem) -> Unit) {
    val ctx = LocalContext.current
    val st = app.settings
    val scope = rememberCoroutineScope()
    val ask = LocalAsk.current
    val hold = liveHold()
    val kids = st.kidsMode
    val everything = st.searchEverything
    val q = query.value
    val words = q.trim()
    val typed = words.length >= 2
    val tab = SearchFilter.tab()

    // MARK: what's found
    val finder = remember { SearchFinder(app, ctx) }
    // The guide's shows: with Search everything on, or asked for (the Live TV tab).
    val guideOn = everything || tab == "live"
    LaunchedEffect(words, guideOn) { finder.find(words, guideOn) }
    val saved by app.library.saved.collectAsState()
    val watch by app.library.watchlist.collectAsState()
    val nuvio by app.library.nuvioList.collectAsState()
    val stremio by app.library.stremioList.collectAsState()
    val going by app.cw.items.collectAsState()
    val catalog by app.catalogs.items.collectAsState()
    val rows by app.recs.rows.collectAsState()
    val info by app.shelf.info.collectAsState()
    val shelfSeries by app.shelf.series.collectAsState()
    val allApps by app.apps.apps.collectAsState()
    LaunchedEffect(Unit) { if (rows.trending.isEmpty()) withContext(Dispatchers.IO) { runCatching { app.recs.refresh() } } }
    val yours = remember(saved, watch, nuvio, stremio) { (saved + watch + nuvio + stremio).distinctBy { it.key } }
    /** Every title Glassio knows of, yours first. */
    val known = remember(yours, going, catalog, rows) { (going.filter { it.type == "movie" || it.type == "series" } + yours + catalog + rows.trending + rows.films + rows.series).distinctBy { it.key } }
    // Films and series: yours with those words first, then what the internet has.
    val films = remember(words, typed, everything, yours, finder.titles) {
        if (!typed) emptyList()
        else ((if (everything) yours.filter { it.name.contains(words, ignoreCase = true) }.take(20) else emptyList()) + finder.titles).distinctBy { it.id.ifBlank { it.key } }
    }
    // Episodes by their name, across the series in your library (what Home knows of them).
    val episodes = remember(words, info, shelfSeries) {
        if (words.length < 3) emptyList() else shelfSeries.flatMap { sr -> info[sr.key]?.episodes.orEmpty().filter { it.title.contains(words, ignoreCase = true) }.map { sr to it } }.sortedBy { (_, e) -> if (e.season == 0) 1 else 0 }.take(12)      // specials last
    }
    val appsFound = remember(words, allApps) { if (!typed) emptyList() else app.apps.ordered(includeHidden = true).filter { it.label.contains(words, ignoreCase = true) }.take(8) }
    // "Something like Severance" (typed or said): titles like it, first.
    val likeOf = remember(words) { likeTarget(words) }
    val like by produceState<Pair<HeroItem, List<HeroItem>>?>(null, likeOf) {
        val t = likeOf
        if (t == null) { value = null; return@produceState }
        delay(350)
        value = withContext(Dispatchers.IO) {
            // The one meant: of those with exactly that name, one you have or that's in the catalogs, else the newest
            // (Severance the series, not the 2006 film).
            val ids = known.map { it.id }.toSet()
            app.recs.search(t).let { r ->
                val exact = r.filter { it.name.equals(t, true) }.ifEmpty { r.take(1) }
                exact.firstOrNull { it.id in ids } ?: exact.maxByOrNull { it.year.take(4).toIntOrNull() ?: 0 }
            }?.let { base -> base to app.recs.similar(base).filter { it.key != base.key }.take(16) }?.takeIf { it.second.isNotEmpty() }
        }
    }
    val rev = remember { mutableIntStateOf(0) }     // a reminder set, a team followed: read again
    val liveCount = finder.channels.size + finder.shows.size + finder.catchup.size + finder.recordings.size
    val settingsOn = words.length >= 3
    val none = typed && films.isEmpty() && episodes.isEmpty() && finder.people.isEmpty() && appsFound.isEmpty() && liveCount == 0 && like == null
    val searching = none && finder.doneFor != words
    val nothing = none && !searching

    // MARK: moods
    var pick by remember { mutableStateOf<MoodPick?>(null) }
    var minutes by remember { mutableIntStateOf(0) }
    val browsing = pick != null && q.isEmpty()
    LaunchedEffect(q) { if (q.isNotEmpty()) pick = null }
    val pool = if (browsing) known else emptyList()
    var looking by remember { mutableStateOf(false) }
    LaunchedEffect(browsing, pool.size) {
        if (!browsing) return@LaunchedEffect
        looking = true
        runCatching { app.shelf.lookUp(Moods.lacking(pool).take(Moods.LOOKUP)) }
        looking = false
    }
    val fitting = remember(pool, pick, minutes, info, kids) {
        if (!browsing) emptyList() else yours.map { it.key }.toSet().let { mine -> Moods.pick(pool.map { app.shelf.filled(it) }, pick?.mood, minutes, mine, kids) }
    }
    // Each tile over a picture of a title that fits it, no picture twice.
    val moods by produceState(emptyList<MoodPick>(), known, kids, st.moodFilters) {
        value = if (!st.moodFilters) emptyList() else withContext(Dispatchers.Default) {
            val used = HashSet<String>()
            val all = known.map { app.shelf.filled(it) }.filter { it.background.isNotBlank() && it.background != it.poster }
            Moods.tiles(kids).map { (label, mood, mins) ->
                val art = (Moods.pick(all, mood, mins, emptySet(), kids).firstOrNull { it.background !in used } ?: all.firstOrNull { mood == null && it.background !in used })?.background.orEmpty()
                used += art
                MoodPick(label, mood, mins, art)
            }
        }
    }

    // MARK: the words
    val recent = remember(rev.intValue, q.isEmpty()) { RecentSearches.all(ctx).take(6) }
    LaunchedEffect(q) { if (words.length >= 3) { delay(6_000); if (finder.titles.isNotEmpty() || finder.channels.isNotEmpty()) RecentSearches.add(ctx, q) } }
    val meant = remember(nothing, words, known) { if (!nothing || words.length < 4) null else closestWord(words, known.map { it.name }) }
    val meantTitles by produceState(emptyList<HeroItem>(), meant) { value = meant?.let { m -> withContext(Dispatchers.IO) { app.recs.search(m).distinctBy { it.key } } }.orEmpty() }

    // MARK: where the selection is
    val keyFocus = remember { FocusRequester() }
    val tabReq = remember { FocusRequester() }
    val first = remember { FocusRequester() }         // where Down goes from the keys (nothing typed), or from the tabs
    val lastFocus = remember { FocusRequester() }
    /** Glassio's keys are there, the results beside them ([padReq]: the key last on). */
    var keysUp by remember { mutableStateOf(false) }
    val padReq = remember { FocusRequester() }
    val lastItem = remember { mutableStateOf<String?>(null) }
    /** On the search line (or just come). */
    var onKeys by remember { mutableStateOf(true) }
    var inResults by remember { mutableStateOf(false) }
    var onTabs by remember { mutableStateOf(false) }
    // Down among the results the line goes small, and they get the room.
    val fold = animateFloatAsState(if (!onKeys && (typed && !nothing || browsing)) 1f else 0f, tween(if (LocalReduceMotion.current) 0 else 240, easing = Motion.EaseOut), label = "searchFold")
    LaunchedEffect(q) { lastItem.value = null }
    fun mark(key: String): Modifier = (if (lastItem.value == key) Modifier.focusRequester(lastFocus) else Modifier).onFocusChanged { if (it.isFocused) lastItem.value = key }
    // A mood opened or closed: the selection goes to its lengths, or back to its tile.
    var tileAt by remember { mutableStateOf("") }
    val tileReq = remember { FocusRequester() }
    fun closeMood() { pick = null; minutes = 0; onKeys = false; scope.launch { delay(60); if (runCatching { tileReq.requestFocus() }.isFailure) runCatching { keyFocus.requestFocus() } } }
    fun openMood(p: MoodPick) { tileAt = p.label; pick = p; minutes = p.minutes; onKeys = false; scope.launch { delay(60); runCatching { tabReq.requestFocus() } } }
    // Back: from the results to the line, then the words cleared, then out (opened from Live TV: back to it).
    BackHandler(enabled = active) {
        when {
            keysUp -> { keysUp = false; onKeys = true; runCatching { keyFocus.requestFocus() } }
            browsing -> closeMood()
            inResults -> runCatching { keyFocus.requestFocus() }
            q.isNotEmpty() -> query.value = ""
            SearchFilter.backTo.value == "live" -> {
                SearchFilter.backTo.value = ""
                // (This page stays until Live TV is over it: closed first, Home showed for a moment on the way.)
                if (com.glasslauncher.tv.live.HomeApps.toLive(ctx)) scope.launch { delay(Handover.COVER_MS); onClose() } else onClose()
            }
            else -> onClose()
        }
    }
    // Left for another page (a tab, Home): Back from Search goes Home next time, not to Live TV.
    DisposableEffect(Unit) { onDispose { SearchFilter.backTo.value = "" } }
    // A channel still playing in the small window: out of the results' way.
    DisposableEffect(Unit) { MiniLive.low.value = true; onDispose { MiniLive.low.value = false } }
    LaunchedEffect(downAsk) { if (downAsk > 0) runCatching { keyFocus.requestFocus() } }     // Down from the tabs
    // In front again: back on what you came from, else the line.
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        delay(120)
        // Opened from its tab: the selection stays on the tab (as on Apple TV); Down goes to the line.
        if (lastItem.value == null && (SearchFilter.toChart.value || TabHandoff.holding(Screen.Search))) return@LaunchedEffect
        if (lastItem.value == null || runCatching { lastFocus.requestFocus() }.isFailure) runCatching { keyFocus.requestFocus() }
    }

    // MARK: what OK does
    val keep = { if (words.length >= 3) RecentSearches.add(ctx, q) }
    val openTitle: (HeroItem) -> Unit = { h -> if (typed) keep(); onTitle(h) }
    var person by remember(words) { mutableStateOf<TitlePeople.Person?>(null) }
    val openPerson: (TitlePeople.Person) -> Unit = { p -> if (st.personPages) { keep(); onTitle(Browse.personPage(p)) } else person = p }
    val openSettings = { SettingsAsk.query = words; app.requestSettings.intValue = 0; app.requestSettingsRev.intValue++; Unit }
    val go: (android.content.Intent) -> Unit = { runCatching { ctx.startActivity(it) } }
    val remind: (LiveHome.Airing) -> Unit = { a -> scope.launch { toast(ctx, withContext(Dispatchers.IO) { LiveHome.toggle(ctx, a, true) }); rev.intValue++ } }
    val openEpisode: (HeroItem, com.glasslauncher.tv.data.Episode) -> Unit = { sr, e ->
        keep()
        if (NuvioLaunch.playable(ctx, st)) NuvioLaunch.openEpisode(ctx, st, app.http, sr, e.season, e.episode) else onTitle(sr)
    }
    /** What Live TV has, as a line of its tab. */
    @Composable fun Live(a: LiveHome.Airing, kind: LiveKind, modifier: Modifier) {
        val now = System.currentTimeMillis()
        val on = onNowLine(a.start, a.end, now)
        val where = (if (a.number > 0) "${a.number} · " else "") + a.channelName
        val seen = rev.intValue >= 0
        when (kind) {
            LiveKind.Channel -> LiveRow(a, a.channelName, listOfNotNull(a.number.takeIf { it > 0 }?.toString(), a.title.ifBlank { null }).joinToString(" · "), on?.let { "${it.second} min left" }.orEmpty(), on?.first ?: 0,
                "Watch", SearchIcon.PLAY, s, modifier, { hold(a) }) { keep(); Handoff.live(ctx, a) }
            LiveKind.Now -> LiveRow(a, a.title, where, on?.let { "${it.second} min left" }.orEmpty(), on?.first ?: 0, "Watch", SearchIcon.PLAY, s, modifier, { hold(a) }) { keep(); Handoff.live(ctx, a) }
            LiveKind.Later -> LiveRow(a, a.title, where, dayTime(a.start), 0, if (seen && a.remind) "Reminder set" else "Remind me", if (a.remind) SearchIcon.CHECK else SearchIcon.BELL, s, modifier, { hold(a) }) { remind(a) }
            LiveKind.Missed -> LiveRow(a, a.title, where, dayTime(a.start), 0, "Watch", SearchIcon.AGAIN, s, modifier, null) { keep(); go(LiveHome.openCatchup(ctx, a)) }
            LiveKind.Recorded -> LiveRow(a, a.title, a.channelName, dayTime(a.start), 0, "Watch", SearchIcon.PLAY, s, modifier, null) { keep(); go(LiveHome.openRecording(ctx, a.recording)) }
        }
    }

    /** The best of each kind for the words, as lines: a channel, what's on, an episode, a person… */
    fun bestLines(top: HeroItem?, max: Int): List<Found> {
        val now = System.currentTimeMillis()
        val onNow = finder.shows.filter { it.onNow(now) }
        val meansCh = finder.channels.filter { meansChannel(words, it.number, it.channelName) }
        fun live(a: LiveHome.Airing): Found = if (a.onNow(now)) Found("live:${a.key()}", a.title, Lang.tr("On now") + " · " + a.channelName, onNowLine(a.start, a.end, now)?.let { "${it.second} min left" }.orEmpty(), a.art, a.logo, tag = a.country, onLong = { hold(a) }) { keep(); Handoff.live(ctx, a) }
            else Found("live:${a.key()}", a.title, a.channelName, dayTime(a.start), a.art, a.logo, tag = a.country, onLong = { hold(a) }) { remind(a) }
        fun channel(a: LiveHome.Airing) = Found("ch:${a.channel}", (if (a.number > 0) "${a.number}  " else "") + a.channelName, a.title.ifBlank { "Channel" }, "", "", a.logo, tag = a.country, onLong = { hold(a) }) { keep(); Handoff.live(ctx, a) }
        // A channel named first when its number or name was typed; then one of each kind, then the second ones.
        return mixed(listOf(
            meansCh.map(::channel), onNow.map(::live), episodes.map { (sr, e) -> episodeLine(sr, e, info[sr.key]?.background.orEmpty()) { openEpisode(sr, e) } },
            finder.people.map { p -> Found("person:${p.id}", p.name, jobName(p.role), picture = p.photo, round = true) { openPerson(p) } },
            finder.recordings.map { a -> Found("rec:${a.recording}", a.title, Lang.tr("Your recording") + " · " + dayTime(a.start).substringBefore(", "), lasted(a.end - a.start), a.art, a.logo) { keep(); go(LiveHome.openRecording(ctx, a.recording)) } },
            (finder.channels - meansCh.toSet()).map(::channel), finder.shows.filter { !it.onNow(now) }.map(::live),
            finder.catchup.map { a -> Found("miss:${a.key()}", a.title, Lang.tr("Missed it?") + " · " + a.channelName, dayTime(a.start), a.art, a.logo, tag = a.country) { keep(); go(LiveHome.openCatchup(ctx, a)) } },
            appsFound.map { e -> Found("app:${e.pkg}", e.label, "App", app = e.pkg) { AppLock.open(app, ctx, e) } },
            films.filter { it.key != top?.key }.map { h -> Found("line:${h.key}", h.name, listOf(Lang.tr(if (h.type.equals("movie", true)) "Film" else "Series"), h.year.take(4)).filter { it.isNotBlank() }.joinToString(" · "), picture = h.background.ifBlank { h.poster }) { openTitle(h) } },
            if (settingsOn) listOf(settingsLine(words, openSettings)) else emptyList(),
        ), max)
    }

    // MARK: voice
    // The title it names: yours first (Continue watching, My List), else the first found; [exact]: only one really called that.
    suspend fun titleSaid(name: String, exact: Boolean): HeroItem? {
        val f = { n: String -> com.glasslauncher.tv.live.Xtream.fold(n) }
        val want = f(name)
        return (app.cw.items.value + app.library.saved.value + app.library.nuvioList.value + app.library.stremioList.value).firstOrNull { f(it.name) == want }
            ?: withContext(Dispatchers.IO) { app.recs.search(name) }.let { l -> l.firstOrNull { f(it.name) == want } ?: if (exact) null else l.firstOrNull() }
    }
    fun playTitle(t: HeroItem) { if (NuvioLaunch.playable(ctx, st)) com.glasslauncher.tv.data.VodCards.play(app, ctx, app.cw.items.value.firstOrNull { it.key == t.key } ?: t) else onTitle(t) }
    suspend fun channelSaid(name: String, exact: Boolean) = withContext(Dispatchers.IO) { runCatching { LiveHome.channelSaid(ctx, name, exact) }.getOrDefault(-1) }
    /** What was said, on the line while it's being found. */
    var finding by remember { mutableStateOf("") }
    // "Watch Sky Sports Main Event UK": the channel called that; else the title; else a channel with it in its name; else a search.
    fun watch(name: String, words: String, orElse: () -> Unit) {
        if (LiveHome.ready(ctx) && LiveVoiceCommand.parse(words) != null) { go(LiveHome.search(ctx, words)); return }
        scope.launch {
            finding = words.trim()
            try {
                val ch = channelSaid(name, true)
                if (ch >= 0) { go(LiveHome.open(ctx, ch, false)); delay(Handover.COVER_MS); return@launch }
                titleSaid(name, true)?.let { playTitle(it); return@launch }
                val near = channelSaid(name, false)
                if (near >= 0) go(LiveHome.open(ctx, near, false)) else orElse()
            } finally { finding = "" }
        }
    }
    val said: (String) -> Unit = { w ->
        keysUp = false
        when (val cmd = voiceCommand(w)) {
            null -> { pick = null; query.value = w.trim().take(60) }
            is VoiceCommand.Page -> { app.requestSettings.intValue = cmd.code; app.requestSettingsRev.intValue++ }
            // Something Live TV does itself ("put the Arsenal game on"); else what's on with those words.
            is VoiceCommand.Channel -> if (LiveHome.ready(ctx) && LiveVoiceCommand.parse(w) != null) go(LiveHome.search(ctx, w))
                else {
                    val look = { SearchFilter.now.value = "live"; query.value = w.trim().trimEnd('.', '!').replace(Regex("^put (on )?(the )?| on$", RegexOption.IGNORE_CASE), "").trim().take(60) }
                    (com.glasslauncher.tv.live.LiveVoice.watched(w) ?: w.takeIf { it.any(Char::isDigit) })?.let { name -> watch(name, w, look) } ?: look()
                }
            is VoiceCommand.Watch -> watch(cmd.name, w) { pick = null; query.value = cmd.name.take(60) }
            is VoiceCommand.Fits -> {
                query.value = ""
                val label = cmd.mood?.label ?: Moods.TIMES.first { it.first == cmd.minutes }.second
                openMood(MoodPick(label, cmd.mood, cmd.minutes, ""))
            }
            is VoiceCommand.Play -> scope.launch {
                titleSaid(cmd.title, true)?.let { playTitle(it); return@launch }
                val ch = channelSaid(cmd.title, true)      // "play TLC"
                if (ch >= 0) { go(LiveHome.open(ctx, ch, false)); return@launch }
                titleSaid(cmd.title, false)?.let { playTitle(it) } ?: run { query.value = cmd.title }
            }
        }
    }
    val tvsVoice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(said)
    }
    var listening by remember { mutableStateOf(false) }
    val tvsCan = remember { voiceIntent().resolveActivity(ctx.packageManager) != null }
    val ownCan = st.voiceScreen && remember { canListen(ctx) }
    val tvsListen = { if (tvsCan) runCatching { tvsVoice.launch(voiceIntent()) } else toast(ctx, "This TV can't listen for Glassio"); Unit }
    // The microphone is asked for the first time Glassio listens itself; refused, the TV's own screen listens instead.
    val mayListen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> if (yes) listening = true else tvsListen() }
    val speak: () -> Unit = {
        if (!ownCan) tvsListen()
        else if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) listening = true
        else runCatching { mayListen.launch(android.Manifest.permission.RECORD_AUDIO) }.onFailure { tvsListen() }
    }
    // The remote's microphone opened it: listening straight away (a moment after the page is up).
    // (Watched through snapshotFlow: clearing the request mustn't cancel the wait before listening.)
    LaunchedEffect(Unit) {
        snapshotFlow { SearchFilter.listen.value }.collect { on ->
            if (!on) return@collect
            SearchFilter.listen.value = false
            if (!tvsCan && !ownCan) return@collect
            delay(250)
            speak()
        }
    }
    val lately by produceState("", listening) { if (listening) value = withContext(Dispatchers.IO) { runCatching { LiveHome.recentChannels(ctx, 1).firstOrNull()?.channelName }.getOrNull() }.orEmpty() }
    // Words said elsewhere (another app's voice, over the intent): as if heard here.
    LaunchedEffect(Unit) { snapshotFlow { SearchFilter.heard.value }.collect { w -> if (w.isNotEmpty()) { SearchFilter.heard.value = ""; delay(250); query.value = ""; said(w) } } }
    // (The channel list read while you speak, so "watch …" opens at once.)
    LaunchedEffect(Unit) { delay(1_500); withContext(Dispatchers.IO) { runCatching { LiveHome.readyForVoice(ctx) } } }
    if (listening) VoiceListen(s, rows.trending.firstOrNull { it.background.isNotBlank() }?.background.orEmpty(),
        // (These are understood in English only, so they're only offered there.)
        if (Lang.code.value != "en") emptyList() else listOfNotNull("Watch $lately".takeIf { lately.isNotEmpty() && lately.length <= 24 }, rows.trending.firstOrNull { it.name.length <= 20 }?.let { "Something like ${it.name}" }, "Put the football on".takeIf { LiveHome.ready(ctx) }, "Films under 2 hours".takeIf { st.moodFilters }),
        onHeard = { listening = false; said(it) }, onTvs = { listening = false; tvsListen() }, onClose = { listening = false })

    // MARK: the page
    val top = remember(words, films, like, info, yours) { like?.first?.let { app.shelf.filled(it) } ?: run {
        // (Yours before one that only shares its name.)
        val could = rivals(words, films).map { app.shelf.filled(it) }
        could.firstOrNull { r -> everything && yours.any { it.id == r.id } } ?: topTitle(words, could)
    } }
    LaunchedEffect(words, films.size, like) { delay(200); (like?.first?.let { listOf(it) } ?: rivals(words, films)).takeIf { it.isNotEmpty() }?.let { r -> runCatching { app.shelf.lookUp(r) } } }
    // The first result's picture, faint, behind the whole page (up behind the tabs too).
    val behind = if (typed && !nothing) top?.background?.takeIf { it.isNotBlank() && it != top.poster } else null
    if (behind != null && !LocalTheme.current.light && !LocalHighContrast.current)
        Art(behind, 640, 360, Modifier.behindTabs(s).graphicsLayer { alpha = 0.1f })
    val down = when { keysUp -> padReq; nothing || q.length < 2 && !browsing -> first; else -> tabReq }
    val downNow by androidx.compose.runtime.rememberUpdatedState(down)
    val ownKeys: (() -> Unit)? = if (st.searchKeyboard == "tv") null else ({ if (browsing) { pick = null; minutes = 0 }; onKeys = true; keysUp = true; scope.launch { delay(60); runCatching { padReq.requestFocus() } }; Unit })
    Column(Modifier.fillMaxSize().padding(horizontal = (EDGE * s).dp)) {
        Spacer(Modifier.height((14 * s).dp))
        Box(Modifier.onFocusChanged { if (it.hasFocus) onKeys = true }) {
            SearchBox(q, if (browsing) Lang.tr(pick?.label.orEmpty()) else finding, Lang.tr(if (everything) "Search everything" else "Titles, channels and apps"), fold, s, keyFocus, toTabs, down, active,
                onText = { query.value = it }, onDone = { if (runCatching { down.requestFocus() }.isFailure) runCatching { keyFocus.requestFocus() } }, speak = speak.takeIf { tvsCan || ownCan },
                keysUp = keysUp, onKeys = ownKeys)
        }
        if (keysUp) {
            // (A line picked, or another page: they're still here on the way back.)
            val names = remember(words, films, known, finder.people, finder.channels, meant, rows.trending) {
                if (words.isEmpty()) rows.trending.map { it.name }.filter { it.length <= 32 }.distinct().take(5)
                else (listOfNotNull(meant) + namesFrom(words, films.map { it.name } + known.map { it.name } + finder.people.map { it.name } + finder.channels.map { it.channelName })).distinct().take(6)
            }
            val done = { keysUp = false; if (words.length >= 3) keep(); scope.launch { delay(60); if (runCatching { downNow.requestFocus() }.isFailure) runCatching { keyFocus.requestFocus() } }; Unit }
            fun word(w: String) { query.value = w.take(60); keysUp = false; onKeys = true; scope.launch { delay(60); runCatching { keyFocus.requestFocus() } } }
            fun line(h: HeroItem) = Found("line:${h.key}", h.name, listOf(Lang.tr(if (h.type.equals("movie", true)) "Film" else "Series"), h.year.take(4)).filter { it.isNotBlank() }.joinToString(" · "), picture = h.background.ifBlank { h.poster }) { openTitle(h) }
            val lines = when {
                // Names that begin with what's typed: two of the other kinds, films and series, the rest of them; those with it inside a word only to fill up.
                typed -> bestLines(top, 14).partition { startsWord(words, it.title) }.let { (fits, others) ->
                    val titles = (films + known).filter { startsWord(words, it.name) }.distinctBy { it.name.lowercase() }.sortedBy { if (it.name.startsWith(words, true)) 0 else 1 }.take(5).map { line(it) }
                    (listOfNotNull(top?.let { line(it) }) + fits.take(2) + titles + fits.drop(2) + others).distinctBy { it.key }.distinctBy { it.title + it.sub }.take(9)
                }
                recent.isNotEmpty() -> recent.map { w -> Found("recent:$w", w, "", icon = SearchIcon.CLOCK) { word(w) } }
                else -> rows.trending.take(8).map { line(it) }
            }
            PhoneTypes("Search", secret = false, text = { query.value }, set = { query.value = it.take(60) }, done = done)
            SearchKeys(q, names, if (typed) "" else if (recent.isNotEmpty()) "Recent searches" else "Trending now", lines, if (!typed) "" else if (searching) "Searching…" else if (nothing) "Nothing found for “$words”" else "", s,
                keyFocus, padReq, ::mark, onText = { query.value = it }, onName = { word(it) }, onDone = done)
        } else
        Column(Modifier.weight(1f).fillMaxWidth().onFocusChanged { inResults = it.hasFocus; if (it.hasFocus) onKeys = false }) {
            // Offline: what still works, said once at the top (My List's titles and recordings are found as usual).
            if (!Online.up.value) Text("You're offline. Your lists, recordings and apps are still searched; titles from the internet come back with the connection.",
                color = Text2, fontSize = (12.5f * s).sp, modifier = Modifier.padding(top = (10 * s).dp))
            when {
                browsing -> {
                    Spacer(Modifier.height((11 * s).dp))
                    LengthTabs(minutes, s, tabReq, keyFocus, if (fitting.isEmpty()) FocusRequester.Cancel else first) { minutes = it }
                    if (fitting.isEmpty()) Text(if (looking) "Looking through your titles…" else if (minutes > 0 && pick?.mood != null) "Nothing fits both yet. Try another length." else "Nothing fits this yet.",
                        color = Text2, fontSize = (14.5f * s).sp, modifier = Modifier.padding(top = (20 * s).dp))
                    else PosterGrid(fitting, s, first, tabReq, ::mark, onTitle)
                }
                !typed -> SearchStart(app, s, onKeys, recent, tab == "live", moods, tileAt, tileReq, rows.trending, first, keyFocus, ::mark,
                    onWords = { query.value = it.take(60); runCatching { keyFocus.requestFocus() } }, changed = {
                        // The one selected has gone: back on the line, not nowhere.
                        rev.intValue++; scope.launch { delay(120); runCatching { keyFocus.requestFocus() } }
                    }, onMood = ::openMood, onTitle = onTitle)
                searching -> Text("Searching…", color = Text2, fontSize = (14.5f * s).sp, modifier = Modifier.padding(top = (20 * s).dp))
                nothing -> NothingFound(s, onKeys, words, meant, meantTitles, rows.trending, first, keyFocus, ::mark, onSettings = openSettings.takeIf { settingsOn }, onWords = { query.value = it.take(60); runCatching { keyFocus.requestFocus() } }, onTitle = onTitle)
                else -> {
                    val counts = mapOf("titles" to films.size, "live" to liveCount, "episodes" to episodes.size, "people" to finder.people.size, "apps" to appsFound.size + if (settingsOn) 1 else 0)
                    val shown = SEARCH_TABS.filter { it.first == "all" || it.first == tab || (counts[it.first] ?: 0) > 0 }
                    val empty = tab != "all" && (counts[tab] ?: 0) == 0
                    Spacer(Modifier.height((11 * s).dp))
                    Row(Modifier.onFocusChanged { onTabs = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy((4 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                        // On Live TV's results: Follow what's typed (its airings get reminders; it's on the Following page).
                        val ready = remember { LiveHome.ready(ctx) }
                        val follow = tab == "live" && words.length >= 3 && ready && !words.all { it.isDigit() }     // not a channel's number
                        shown.forEachIndexed { i, (key, label) ->
                            SearchTab(label, counts[key] ?: 0, tab == key, s, (if (tab == key) Modifier.focusRequester(tabReq) else Modifier)
                                .nav(up = keyFocus, down = if (empty) FocusRequester.Cancel else first, left = edge(i == 0), right = edge(i == shown.lastIndex && !follow))) { SearchFilter.now.value = key }
                        }
                        if (follow) {
                            Spacer(Modifier.weight(1f))
                            FollowButton(words, s, rev.intValue, Modifier.nav(up = keyFocus, down = if (empty) FocusRequester.Cancel else first, right = FocusRequester.Cancel)) { rev.intValue++ }
                        }
                    }
                    when {
                        empty -> Text(if (finder.doneFor != words) "Searching…" else "Nothing here for “$words”. The other tabs have what was found.", color = Text2, fontSize = (14.5f * s).sp, modifier = Modifier.padding(top = (20 * s).dp))
                        tab == "titles" -> PosterGrid(films, s, first, tabReq, ::mark, openTitle)
                        tab == "live" -> LiveResults(finder, s, first, tabReq) { a, kind, m -> Live(a, kind, m) }
                        tab == "episodes" -> Lines(episodes.map { (sr, e) -> episodeLine(sr, e, info[sr.key]?.background.orEmpty()) { openEpisode(sr, e) } }, s, first, tabReq, ::mark)
                        tab == "apps" -> Lines(appsFound.map { e -> Found("app:${e.pkg}", e.label, "App", app = e.pkg) { AppLock.open(app, ctx, e) } } +
                            (if (settingsOn) listOf(settingsLine(words, openSettings)) else emptyList()), s, first, tabReq, ::mark)
                        tab == "people" -> PeopleResults(app, onKeys || onTabs, finder.people, person, kids, s, first, tabReq, ::mark, openPerson, openTitle)
                        else -> {
                            val best = bestLines(top, 4)
                            AllResults(app, s, onKeys || onTabs, top, best, films.filter { it.key != top?.key || films.size == 1 }, like, first, tabReq, ::mark, openTitle)
                        }
                    }
                }
            }
        }
    }
}

/** What a line of Live TV's results is. */
internal enum class LiveKind(val heading: String) { Channel("Channels"), Now("On now"), Later("Later"), Missed("Missed it?"), Recorded("Your recordings") }

/** "Today, 10:00 PM", "Sunday, 8:30 PM", "Sat 18 Jan, 9:00 PM". */
private fun dayTime(at: Long): String {
    val ago = com.glasslauncher.tv.live.LiveCatchup.daysAgo(at, System.currentTimeMillis())
    val day = when (ago) {
        0 -> Lang.tr("Today"); 1 -> Lang.tr("Yesterday"); -1 -> Lang.tr("Tomorrow")
        else -> java.text.SimpleDateFormat(if (kotlin.math.abs(ago) < 7) "EEEE" else "EEE d MMM", Lang.locale()).format(java.util.Date(at)).replaceFirstChar { it.uppercase() }
    }
    return day + ", " + LiveHome.time(at)
}

private fun episodeLine(sr: HeroItem, e: com.glasslauncher.tv.data.Episode, picture: String, act: () -> Unit) =
    Found("ep:${sr.key}:${e.season}:${e.episode}", "${e.episode}. ${e.title}", "${sr.name} · S${e.season} E${e.episode}", picture = picture.ifBlank { sr.background.ifBlank { sr.poster } }, act = act)

private fun settingsLine(words: String, act: () -> Unit) = Found("settings", Lang.tr("Settings for “$words”"), "Opens Settings, searched", icon = SearchIcon.GEAR, act = act)

/** Search's tabs: the key, its label. */
private val SEARCH_TABS = listOf("all" to "All", "titles" to "Films and series", "live" to "Live TV", "episodes" to "Episodes", "people" to "People", "apps" to "Apps and settings")

/** The tab Search is on ("all", "titles", "live", "episodes", "people", "apps"); Live TV's Search sets "live" (Live TV's own page is this one). */
object SearchFilter {
    val now = mutableStateOf("all")
    /** [now], when it's one of the tabs, else All. */
    internal fun tab(): String = now.value.let { k -> if (SEARCH_TABS.any { it.first == k }) k else "all" }
    /** Where Back from Search goes: "live" (Live TV opened it: back there), "" (out, as usual). */
    val backTo = mutableStateOf("")
    /** Search opened for what's popular: the selection starts on the chart, taken once it's there. */
    val toChart = mutableStateOf(false)
    /** Search asked to start listening (the remote's microphone), taken once the page is up. */
    val listen = mutableStateOf(false)
    /** What was said, for Search to act on once it's up ("" none). */
    val heard = mutableStateOf("")
}

/** Over the whole screen from inside the page, which starts under the tabs. */
private fun Modifier.behindTabs(s: Float): Modifier = layout { m, c ->
    val up = (48 * s).dp.roundToPx()
    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(c.maxWidth, c.maxHeight + up))
    layout(c.maxWidth, c.maxHeight) { p.place(0, -up) }
}

/** A row starts and ends at the screen's edges, its first card in line with the headings (nothing cut as it grows). */
private fun Modifier.toEdges(s: Float): Modifier = layout { m, c ->
    val room = (EDGE * s).dp.roundToPx()
    val p = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + 2 * room))
    layout(c.maxWidth, p.height) { p.place(-room, 0) }
}

private fun edges(s: Float, y: Float = 5f) = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (y * s).dp, bottom = (y * s).dp)

/**
 * What's under the tabs, scrolling only as far as it takes to show the selected card with its heading; [atTop] (the
 * selection is above it, or on its first part): from its start again. [inset]: inside the page's margins, whose rows go to the screen's edges.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PageColumn(s: Float, atTop: Boolean, top: Float, gap: Float = 0f, inset: Boolean = true, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val state = rememberScrollState()
    val still = LocalReduceMotion.current
    LaunchedEffect(atTop) { if (atTop && state.value > 0) { if (still) state.scrollTo(0) else state.animateScrollTo(0, tween(300, easing = Motion.EaseOut)) } }
    val rows = LocalBringIntoViewSpec.current
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { (34 * s).dp.toPx() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides remember(room) { AppleRowScroll(room) }) {
        val side = if (inset) (EDGE * s).dp else 0.dp
        Column((if (inset) Modifier.toEdges(s) else Modifier).fillMaxSize().softTop(state, s).verticalScroll(state).padding(start = side, end = side, top = (top * s).dp, bottom = (40 * s).dp), verticalArrangement = Arrangement.spacedBy((gap * s).dp)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides rows) { content() }
        }
    }
}

/** Scrolled, what's above fades out under the search box, not cut through a heading. */
private fun Modifier.softTop(state: androidx.compose.foundation.ScrollState, s: Float): Modifier = this
    .graphicsLayer { compositingStrategy = if (state.canScrollBackward) androidx.compose.ui.graphics.CompositingStrategy.Offscreen else androidx.compose.ui.graphics.CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        val h = 26 * s * density
        if (state.canScrollBackward) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color.Transparent, androidx.compose.ui.graphics.Color.Black), 0f, h),
            size = size.copy(height = h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** Nothing typed: what was searched lately, the moods, the chart, the genres. */
@Composable
private fun SearchStart(app: GlassApp, s: Float, atTop: Boolean, recent: List<String>, live: Boolean, moods: List<MoodPick>, tileAt: String, tileReq: FocusRequester, trending: List<HeroItem>, first: FocusRequester, keys: FocusRequester,
                        mark: (String) -> Modifier, onWords: (String) -> Unit, changed: () -> Unit, onMood: (MoodPick) -> Unit, onTitle: (HeroItem) -> Unit) {
    val ctx = LocalContext.current
    val ask = LocalAsk.current
    val hold = liveHold()
    // On Live TV's search: the channels watched lately, as Live TV's own search began.
    val channels by produceState(emptyList<LiveHome.Airing>(), live) { value = if (!live) emptyList() else withContext(Dispatchers.IO) { runCatching { LiveHome.recentChannels(ctx, 12) }.getOrDefault(emptyList()) } }
    val genres = if (app.settings.searchGenres) Browse.genres(app.settings.kidsMode) else emptyList()
    val pills = remember { RowEntry() }; val chRow = remember { RowEntry() }; val moodRow = remember { RowEntry() }; val chart = remember { RowEntry() }; val genreRow = remember { RowEntry() }
    val order = listOfNotNull(pills.takeIf { recent.isNotEmpty() }, chRow.takeIf { channels.isNotEmpty() }, moodRow.takeIf { moods.isNotEmpty() }, chart.takeIf { trending.isNotEmpty() }, genreRow.takeIf { genres.isNotEmpty() })
    fun up(r: RowEntry) = order.getOrNull(order.indexOf(r) - 1)?.req ?: keys
    fun down(r: RowEntry) = order.getOrNull(order.indexOf(r) + 1)?.req ?: FocusRequester.Cancel
    fun RowEntry.at(i: Int, last: Int) = of(i).then(if (order.firstOrNull() === this && i == state.firstVisibleItemIndex) Modifier.focusRequester(first) else Modifier).nav(up = up(this), down = down(this), left = edge(i == 0), right = edge(i == last))
    LaunchedEffect(trending.isNotEmpty()) {
        if (!SearchFilter.toChart.value) return@LaunchedEffect
        if (trending.isEmpty()) { delay(4_000); SearchFilter.toChart.value = false; focusFirst(keys); return@LaunchedEffect }
        focusFirst(chart.req); SearchFilter.toChart.value = false
    }
    PageColumn(s, atTop, 16f, 14f) {
        // Hold OK on a recent search: its menu, to forget just that one (or all of them).
        if (recent.isNotEmpty()) LazyRow(Modifier.toEdges(s), pills.state, contentPadding = edges(s, 0f), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
            itemsIndexed(recent, key = { _, w -> w }) { i, w ->
                SearchPill(w, s, pills.at(i, recent.lastIndex), SearchIcon.CLOCK, raw = true, onLong = { ask(MenuDialog(w, listOf(
                    "Search" to { onWords(w) },
                    "Remove from recent searches" to { RecentSearches.remove(ctx, w); changed(); toast(ctx, "Removed from recent searches") },
                    "Clear recent searches" to { RecentSearches.clear(ctx); changed() },
                ), sub = "Recent searches", card = true)) }) { onWords(w) }
            }
        }
        if (channels.isNotEmpty()) Column {
            SearchHeading("Recently watched channels", s)
            PrimeRow(Modifier.toEdges(s), chRow.state, edges(s), horizontalArrangement = Arrangement.spacedBy((16 * s).dp)) {
                itemsIndexed(channels, key = { _, a -> a.channel }) { i, a ->
                    ProgramCard(a, s, 0, true, mark("recent:${a.channel}").then(chRow.at(i, channels.lastIndex)), onLong = { hold(a) }) { Handoff.live(ctx, a) }
                }
            }
        }
        if (moods.isNotEmpty()) Column {
            SearchHeading("What are you in the mood for?", s)
            PrimeRow(Modifier.toEdges(s).padding(top = (4 * s).dp), moodRow.state, edges(s), horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                itemsIndexed(moods, key = { _, m -> m.label }) { i, m ->
                    MoodTile(m.label, m.picture, s, moodRow.at(i, moods.lastIndex).then(if (m.label == tileAt) Modifier.focusRequester(tileReq) else Modifier)) { onMood(m) }
                }
            }
        }
        if (trending.isNotEmpty()) Column { TrendingChart(app, trending, s, chart.state, mark, onTitle) { i, last -> chart.at(i, last) } }
        // Browse by genre: each opens its own page (popular films and series, and yours).
        if (genres.isNotEmpty()) Column {
            SearchHeading("Browse by genre", s)
            LazyRow(Modifier.toEdges(s).padding(top = (5 * s).dp), genreRow.state, contentPadding = edges(s), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                itemsIndexed(genres, key = { _, g -> g.name }) { i, g -> SearchPill(g.name, s, mark("genre:${g.name}").then(genreRow.at(i, genres.lastIndex))) { onTitle(Browse.genrePage(g.name)) } }
            }
        }
    }
}

/** What's trending as the Apple TV app's charts have it: wide pictures, a big number under each beside its name. */
@Composable
private fun TrendingChart(app: GlassApp, list: List<HeroItem>, s: Float, state: androidx.compose.foundation.lazy.LazyListState, mark: (String) -> Modifier, onTitle: (HeroItem) -> Unit, place: (Int, Int) -> Modifier) {
    val ten = remember(list) { list.take(10) }
    val menu = LocalTitleMenu.current
    SearchHeading("Trending now", s)
    PrimeRow(Modifier.toEdges(s).padding(top = (2 * s).dp), state, edges(s, 8f), horizontalArrangement = Arrangement.spacedBy((16 * s).dp)) {
        itemsIndexed(ten, key = { _, h -> h.key }) { i, h ->
            WideCard(h.background.ifBlank { h.poster }, i + 1, h.name, h.genres.firstOrNull()?.substringBefore(" & ") ?: if (h.type.equals("movie", true)) "Film" else "Series", s,
                mark("trend:${h.key}").then(place(i, ten.lastIndex)), key = h.key, onLong = menu?.let { { it(app.shelf.filled(h)) } }) { onTitle(h) }
        }
    }
}

/** A mood's lengths, where the results' tabs are. */
@Composable
private fun LengthTabs(minutes: Int, s: Float, req: FocusRequester, up: FocusRequester, down: FocusRequester, onPick: (Int) -> Unit) {
    val all = listOf(0 to "Any length") + Moods.TIMES
    Row(horizontalArrangement = Arrangement.spacedBy((4 * s).dp)) {
        all.forEachIndexed { i, (m, label) ->
            SearchTab(label, 0, minutes == m, s, (if (minutes == m) Modifier.focusRequester(req) else Modifier).nav(up = up, down = down, left = edge(i == 0), right = edge(i == all.lastIndex))) { onPick(m) }
        }
    }
}

/** Posters, as many as were found, in lines of seven. Down comes to the first line on show ([first]); up from the top one, [up]. */
@Composable
private fun PosterGrid(list: List<HeroItem>, s: Float, first: FocusRequester, up: FocusRequester, mark: (String) -> Modifier, onTitle: (HeroItem) -> Unit) {
    val state = rememberLazyGridState()
    LazyVerticalGrid(GridCells.Fixed(7), Modifier.toEdges(s).fillMaxSize(), state, PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (16 * s).dp, bottom = (40 * s).dp),
        horizontalArrangement = Arrangement.spacedBy((13 * s).dp), verticalArrangement = Arrangement.spacedBy((14 * s).dp)) {
        items(list.size, key = { list[it].key }) { i ->
            val h = list[i]
            SmallPoster(h, s, mark("poster:${h.key}").then(if (i == state.firstVisibleItemIndex) Modifier.focusRequester(first) else Modifier)
                .nav(up = if (i < 7) up else null, left = edge(i % 7 == 0), right = edge(i % 7 == 6 || i == list.lastIndex)), width = 114f, apple = appleLook()) { onTitle(h) }
        }
    }
}

/** Lines down the page (episodes, apps). */
@Composable
private fun Lines(list: List<Found>, s: Float, first: FocusRequester, up: FocusRequester, mark: (String) -> Modifier) {
    val state = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = (16 * s).dp, bottom = (40 * s).dp), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
        itemsIndexed(list, key = { _, f -> f.key }) { i, f ->
            SearchRow(f, s, mark(f.key).then(if (i == state.firstVisibleItemIndex) Modifier.focusRequester(first) else Modifier)
                .nav(up = if (i == 0) up else null, down = if (i == list.lastIndex) FocusRequester.Cancel else null))
        }
    }
}

/** What Live TV has with those words: its channels, on now, later, what's over but kept, your recordings. */
@Composable
private fun LiveResults(f: SearchFinder, s: Float, first: FocusRequester, up: FocusRequester, row: @Composable (LiveHome.Airing, LiveKind, Modifier) -> Unit) {
    val now = System.currentTimeMillis()
    val all = remember(f.channels, f.shows, f.catchup, f.recordings) {
        f.channels.map { LiveKind.Channel to it } + f.shows.filter { it.start <= now }.map { LiveKind.Now to it } + f.shows.filter { it.start > now }.map { LiveKind.Later to it } +
            f.catchup.map { LiveKind.Missed to it } + f.recordings.map { LiveKind.Recorded to it }
    }
    val state = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = (12 * s).dp, bottom = (40 * s).dp), verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
        itemsIndexed(all, key = { i, (k, a) -> "$i:$k:${a.key()}${a.recording}" }) { i, (kind, a) ->
            // Each group's name goes with its first line, so the list's places are the lines'.
            Column {
                if (i == 0 || all[i - 1].first != kind) SearchHeading(kind.heading, s, Modifier.padding(top = ((if (i == 0) 0 else 9) * s).dp, bottom = (7 * s).dp))
                row(a, kind, (if (i == state.firstVisibleItemIndex) Modifier.focusRequester(first) else Modifier).nav(up = if (i == 0) up else null, down = if (i == all.lastIndex) FocusRequester.Cancel else null))
            }
        }
    }
}

/** People, their faces in a row; with People's pages off, the titles of the one picked under them. */
@Composable
private fun PeopleResults(app: GlassApp, above: Boolean, people: List<TitlePeople.Person>, person: TitlePeople.Person?, kids: Boolean, s: Float, first: FocusRequester, up: FocusRequester, mark: (String) -> Modifier,
                          onPerson: (TitlePeople.Person) -> Unit, onTitle: (HeroItem) -> Unit) {
    val theirs by produceState(emptyList<HeroItem>(), person) {
        value = if (person == null) emptyList() else withContext(Dispatchers.IO) { app.recs.titlesOf(person.id) }.let { l -> if (kids) l.filter { HeroPicks.isKids(it) } else l }
    }
    val faces = remember { RowEntry() }; val titles = remember { RowEntry() }
    var onTop by remember { mutableStateOf(false) }
    PageColumn(s, above || onTop, 14f) {
        PrimeRow(Modifier.toEdges(s).onFocusChanged { onTop = it.hasFocus }, faces.state, edges(s, 8f), horizontalArrangement = Arrangement.spacedBy((22 * s).dp), radius = 66f) {
            itemsIndexed(people, key = { _, p -> p.id }) { i, p ->
                FaceCard(p, person?.id == p.id, s, mark("face:${p.id}").then(faces.of(i)).then(if (i == faces.state.firstVisibleItemIndex) Modifier.focusRequester(first) else Modifier)
                    .nav(up = up, down = if (theirs.isEmpty()) FocusRequester.Cancel else titles.req, left = edge(i == 0), right = edge(i == people.lastIndex)), {}) { onPerson(p) }
            }
        }
        if (person != null && theirs.isNotEmpty()) PosterLine(Lang.tr("With") + " " + person.name, theirs, s, titles, faces.req, FocusRequester.Cancel, mark, onTitle)
    }
}

/** A heading and a row of posters. */
@Composable
private fun PosterLine(heading: String, list: List<HeroItem>, s: Float, entry: RowEntry, up: FocusRequester?, down: FocusRequester, mark: (String) -> Modifier, onTitle: (HeroItem) -> Unit) {
    SearchHeading(heading, s, Modifier.padding(top = (18 * s).dp))
    PrimeRow(Modifier.toEdges(s).padding(top = (3 * s).dp), entry.state, edges(s, 9f), horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
        itemsIndexed(list, key = { _, h -> h.key }) { i, h ->
            SmallPoster(h, s, mark("poster:${h.key}").then(entry.of(i)).nav(up = up, down = down, left = edge(i == 0), right = edge(i == list.lastIndex)), width = 107f, apple = appleLook()) { onTitle(h) }
        }
    }
}

/** Everything: the first result big, four of the other kinds beside it, then the films and series. */
@Composable
private fun AllResults(app: GlassApp, s: Float, above: Boolean, top: HeroItem?, best: List<Found>, films: List<HeroItem>, like: Pair<HeroItem, List<HeroItem>>?, first: FocusRequester, tabs: FocusRequester,
                       mark: (String) -> Modifier, onTitle: (HeroItem) -> Unit) {
    val ctx = LocalContext.current
    val side = remember { FocusRequester() }
    val likeRow = remember { RowEntry() }; val filmRow = remember { RowEntry() }
    val others = like?.second.orEmpty()
    val order = listOfNotNull(likeRow.takeIf { others.isNotEmpty() }, filmRow.takeIf { films.isNotEmpty() })
    val under = order.firstOrNull()?.req ?: FocusRequester.Cancel
    val over = if (top != null) first else side
    var onTop by remember { mutableStateOf(false) }
    // Other titles found: their row from its start (it would stay on the ones it had).
    LaunchedEffect(films) { if (above) filmRow.state.scrollToItem(0) }
    PageColumn(s, above || onTop, 14f) {
        Row(Modifier.fillMaxWidth().onFocusChanged { onTop = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy((16 * s).dp)) {
            if (top != null) TopCard(app, top, s, first, tabs, under, if (best.isEmpty()) FocusRequester.Cancel else side, mark, onTitle)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                best.forEachIndexed { i, f ->
                    SearchRow(f, s, mark(f.key).then(if (i == 0) Modifier.focusRequester(side) else Modifier).then(if (i == 0 && top == null) Modifier.focusRequester(first) else Modifier)
                        .nav(up = if (i == 0) tabs else null, down = if (i == best.lastIndex) under else null, left = if (top != null) first else null, right = FocusRequester.Cancel))
                }
            }
        }
        if (like != null && others.isNotEmpty()) PosterLine(Lang.tr("More like") + " " + like.first.name, others, s, likeRow, over, if (films.isEmpty()) FocusRequester.Cancel else filmRow.req, { mark("like$it") }, onTitle)
        if (films.isNotEmpty()) PosterLine("Films and series", films, s, filmRow, if (others.isEmpty()) over else likeRow.req, FocusRequester.Cancel, mark, onTitle)
    }
}

/** The top result with its buttons: Play (or Resume, at your episode), + My List, More info. */
@Composable
private fun TopCard(app: GlassApp, h: HeroItem, s: Float, first: FocusRequester, up: FocusRequester, down: FocusRequester, right: FocusRequester, mark: (String) -> Modifier, onTitle: (HeroItem) -> Unit) {
    val ctx = LocalContext.current
    val ask = LocalAsk.current
    val going by app.cw.items.collectAsState()
    val info by app.shelf.info.collectAsState()
    val saved by app.library.saved.collectAsState(); val nuvio by app.library.nuvioList.collectAsState()
    val stremio by app.library.stremioList.collectAsState(); val watch by app.library.watchlist.collectAsState()
    val mine = remember(saved, nuvio, stremio, watch, h.key) { (saved + nuvio + stremio + watch).any { it.key == h.key || h.id.isNotBlank() && it.id == h.id } }
    val resume = remember(going, h.key) { going.firstOrNull { it.key == h.key || h.id.isNotBlank() && it.id == h.id } }
    val extras by produceState(com.glasslauncher.tv.data.Recs.Extras(), h.key) { delay(300); value = withContext(Dispatchers.IO) { runCatching { app.recs.extras(h) }.getOrDefault(com.glasslauncher.tv.data.Recs.Extras()) } }
    val movie = h.type.equals("movie", true)
    val seasons = remember(info, h.key) { info[h.key]?.episodes.orEmpty().filter { it.season > 0 && it.released <= System.currentTimeMillis() }.map { it.season }.distinct().size }
    val facts = listOf(Lang.tr(if (movie) "Film" else "Series"), if (movie) h.runtime else if (seasons > 0) Lang.tr(if (seasons == 1) "1 season" else "$seasons seasons") else "", h.year.take(4)).filter { it.isNotBlank() }.joinToString(" · ")
    val canPlay = remember { NuvioLaunch.playable(ctx, app.settings) }
    TopResult(h, facts, listOfNotNull(extras.cert.takeIf { it.isNotBlank() }, h.rating.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }?.let { "IMDb $it" }), s) {
        val vod = com.glasslauncher.tv.data.VodCards
        val plays = canPlay || resume != null && vod.isIt(resume)
        if (plays) {
            val label = if (resume != null) Lang.tr(if (resume.upNext) "Play" else "Resume") + (resume.sub.takeIf { it.isNotBlank() }?.let { " " + it.replace(" · ", " ") } ?: "") else "Play"
            CardButton(label, SearchIcon.PLAY, s, Modifier.focusRequester(first).then(mark("top:play")).nav(up = up, down = down, left = FocusRequester.Cancel), primary = true) { RecentSearches.add(ctx, h.name); vod.play(app, ctx, resume ?: h) }
        }
        CardButton("More info", SearchIcon.INFO, s, (if (plays) Modifier else Modifier.focusRequester(first)).then(mark("top:info")).nav(up = up, down = down, left = if (plays) null else FocusRequester.Cancel), primary = !plays) { onTitle(h) }
        CardButton(if (mine) "In My List" else "My List", if (mine) SearchIcon.CHECK else SearchIcon.PLUS, s, Modifier.nav(up = up, down = down, right = right)) {
            if (mine) ask(leaveMyList(app, ctx, h)) else { app.library.add(h); toast(ctx, "Added to My List · ${h.name}") }
        }
    }
}

/** A button over the top result's dark picture: white when it's the main one or selected, in every look. */
@Composable
private fun CardButton(label: String, icon: String, s: Float, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) =
    androidx.compose.runtime.CompositionLocalProvider(LocalTheme provides homeTheme()) { DsButton(label, s, modifier, primary, onKey = backKey(), leading = { Glyph(icon, it, 13f, s) }, onClick = onClick) }

/** Follow what's typed: its airings into reminders and the Following page. */
@Composable
private fun FollowButton(term: String, s: Float, rev: Int, modifier: Modifier, changed: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val following = remember(term, rev) { runCatching { LiveHome.follows(ctx, term) }.getOrDefault(false) }
    DsButton((if (following) Lang.tr("Following") else Lang.tr("Follow")) + " “$term”", s, modifier, onKey = backKey(), leading = { Glyph(if (following) SearchIcon.CHECK else SearchIcon.BELL, it, 13f, s) }) {
        scope.launch { toggleFollow(ctx, term); changed() }
    }
}

/** Follows it, or stops; says which. */
internal suspend fun toggleFollow(ctx: android.content.Context, term: String) {
    val now = withContext(Dispatchers.IO) { runCatching { if (LiveHome.follows(ctx, term)) { LiveHome.unfollow(ctx, term); false } else { LiveHome.follow(ctx, term); true } }.getOrNull() }
    if (now != null) toast(ctx, Lang.tr(if (now) "Following" else "Not following") + " " + term)
}

/** Nothing: the word that was probably meant and what it finds, or what to try; what's trending under it. */
@Composable
private fun NothingFound(s: Float, above: Boolean, words: String, meant: String?, found: List<HeroItem>, trending: List<HeroItem>, first: FocusRequester, keys: FocusRequester, mark: (String) -> Modifier,
                         onSettings: (() -> Unit)?, onWords: (String) -> Unit, onTitle: (HeroItem) -> Unit) {
    val app = LocalContext.current.applicationContext as GlassApp
    val chart = remember { RowEntry() }
    val ink = LocalTheme.current.ink
    val picture = found.firstOrNull { it.background.isNotBlank() }?.background.orEmpty()
    var onTop by remember { mutableStateOf(false) }
    PageColumn(s, above || onTop, 24f) {
        Row(Modifier.onFocusChanged { onTop = it.hasFocus }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((28 * s).dp)) {
            if (picture.isNotEmpty()) Box(Modifier.width((240 * s).dp).height((135 * s).dp).clip(RoundedCornerShape((12 * s).dp))) { Art(picture, 600, 338) }
            Column(verticalArrangement = Arrangement.spacedBy((11 * s).dp)) {
                Text(if (meant != null) "Did you mean $meant?" else "Nothing found for “$words”", color = ink, fontSize = (28.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = (33 * s).sp)
                val nothing = Lang.tr("Nothing matches “$words”.")
                Text(if (meant == null) "Try fewer words, or a person's name." else if (found.isEmpty()) nothing
                    else nothing + " " + Lang.tr(if (found.size == 1) "There is 1 result for “$meant”: ${found[0].name}." else "There are ${found.size} results for “$meant”, starting with ${found[0].name}."),
                    color = ink.copy(alpha = 0.9f), fontSize = (14.5f * s).sp, lineHeight = (21 * s).sp, modifier = Modifier.width(((if (picture.isEmpty()) 720 else 520) * s).dp))
                Row(Modifier.padding(top = (2 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                    val down = if (trending.isEmpty()) FocusRequester.Cancel else chart.req
                    if (meant != null) DsButton("Search “$meant”", s, Modifier.focusRequester(first).nav(up = keys, down = down, left = FocusRequester.Cancel), primary = true, onKey = backKey(), leading = { Glyph(SearchIcon.SEARCH, it, 13f, s) }) { onWords(meant) }
                    DsButton("Clear", s, (if (meant == null) Modifier.focusRequester(first) else Modifier).nav(up = keys, down = down, left = edge(meant == null), right = edge(onSettings == null)), primary = meant == null, onKey = backKey()) { onWords("") }
                    if (onSettings != null) DsButton("Settings for “$words”", s, Modifier.nav(up = keys, down = down, right = FocusRequester.Cancel), onKey = backKey(), leading = { Glyph(SearchIcon.GEAR, it, 13f, s) }, onClick = onSettings)
                }
            }
        }
        Spacer(Modifier.height((26 * s).dp))
        if (trending.isNotEmpty()) TrendingChart(app, trending, s, chart.state, mark, onTitle) { i, last -> chart.of(i).nav(up = first, down = FocusRequester.Cancel, left = edge(i == 0), right = edge(i == last)) }
    }
}
