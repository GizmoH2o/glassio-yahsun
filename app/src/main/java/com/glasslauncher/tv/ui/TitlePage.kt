package com.glasslauncher.tv.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.HeroPicks
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.StreamLinks
import com.glasslauncher.tv.data.TitleDetails
import com.glasslauncher.tv.data.TitlePeople
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A title's own page (More info). Its first screen, as on the streaming apps: the picture across the whole screen, the
 * title at the top left, round buttons and a large Play at the bottom left, the story in the middle and the people at the
 * right. Its trailer plays there by itself with sound after a few seconds (Settings › Home › Trailer on More info), and a
 * few seconds later the page steps aside for it, Play alone at the bottom left. Down: a series' seasons and episodes,
 * where to watch (Live TV, your recordings, its other apps), the cast with their other titles, More like this.
 * [onOpen] goes to another title's page.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TitlePage(app: GlassApp, item: HeroItem, s: Float, onClose: () -> Unit, onOpen: (HeroItem) -> Unit, covered: Boolean = false, onDialog: (DialogState) -> Unit = {}) {
    val ctx = LocalContext.current
    val st = app.settings
    val details by produceState(TitleDetails.NONE, item.key) { value = withContext(Dispatchers.IO) { TitleDetails.load(app.http, item) } }
    LaunchedEffect(item.key) { if (st.tmdbKey.isNotBlank()) withContext(Dispatchers.IO) { runCatching { app.catalogs.enrich(item) } } }
    val enriched by app.catalogs.enrichedItems.collectAsState()
    val rich = enriched[item.key] ?: item
    val shown = rich.copy(
        overview = rich.overview.ifBlank { details.overview }, background = rich.background.ifBlank { details.background }, logo = rich.logo.ifBlank { details.logo },
        rating = rich.rating.ifBlank { details.rating }, year = rich.year.ifBlank { details.year }, genres = rich.genres.ifEmpty { details.genres }, runtime = rich.runtime.ifBlank { details.runtime },
    )
    val cw by app.cw.items.collectAsState()
    val resume = cw.firstOrNull { it.key == item.key }
    val canPlay = remember(item.key) { NuvioLaunch.playable(ctx, st) }
    val trailerIds by produceState<String?>(null, item.key) { value = withContext(Dispatchers.IO) { trailerOf(app, item) } }
    val extras by produceState(com.glasslauncher.tv.data.Recs.Extras(), item.key) { value = withContext(Dispatchers.IO) { app.recs.extras(item) } }
    // The collection it was opened from (Home's, or one's own); else the film series it's part of, in order (Toy Story 1-4).
    val from = remember(item.key) { FromCollection.of(item) }
    val series by produceState(from?.items.orEmpty(), extras.collection, from) {
        value = from?.items ?: if (extras.collection <= 0) emptyList() else withContext(Dispatchers.IO) { app.recs.collection(extras.collection) }
    }
    val seriesName = from?.name ?: extras.collectionName
    // As it plays: what's out of it.
    val set = remember(series, seriesName) {
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        FromCollection.set(from ?: FromCollection.From(seriesName, series.filter { (it.year.take(4).toIntOrNull() ?: 9999) <= year }, false))
    }
    val videosEntry = remember { RowEntry() }
    val seriesEntry = remember { RowEntry() }
    val links by produceState(emptyList<StreamLinks.Link>(), item.key) {
        value = withContext(Dispatchers.IO) { runCatching { StreamLinks.forTitle(ctx, app.http, item.id, item.name, shown.platform) }.getOrDefault(emptyList()) }
    }
    // In the IPTV provider's own library: another way to watch it (Settings › My List and catalogs › On demand).
    val onDemand by produceState<com.glasslauncher.tv.live.VodPlay?>(null, item.key, details) {
        value = withContext(Dispatchers.IO) { runCatching { com.glasslauncher.tv.data.VodCards.find(app, item, details) }.getOrNull() }
    }
    fun playOnDemand(p: com.glasslauncher.tv.live.VodPlay) { runCatching { com.glasslauncher.tv.live.VodOpen.play(ctx, p.art(shown.background, shown.logo), set) } }
    fun episodeMenu(e: TitleDetails.Episode): (() -> Unit)? {
        val v = onDemand ?: return null
        return {
            onDialog(MenuDialog("S${e.season} E${e.number}" + if (e.name.isBlank()) "" else " · ${e.name}", buildList {
                if (canPlay) add("Play" to { NuvioLaunch.openEpisode(ctx, st, app.http, item, e.season, e.number) })
                add("Watch on demand" to { playOnDemand(v.at(e.season, e.number, e.name)) })
            }, picture = e.thumb.ifBlank { item.background }, sub = item.name, card = true, shape = MenuArt.WIDE))
        }
    }
    val mine by app.library.mine.collectAsState()
    val inLibrary = com.glasslauncher.tv.data.Library.among(mine, item)
    val kids = st.kidsMode
    val first = remember { FocusRequester() }
    val iconsReq = remember { FocusRequester() }
    val scroll = rememberScrollState()

    // The trailer on the page: by itself after a few seconds at the top of it, with sound, or the one chosen (the Trailer
    // button, a card in Trailers & more). Gone once the page is scrolled, another app opens it, or it ends.
    // Down from the first screen: the sections (episodes as a list, where to watch, cast, more like this).
    var inDetails by remember(item.key) { mutableStateOf(false) }
    val atTop = !inDetails
    val trailerAt = remember(item.key) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var inline by remember(item.key) { mutableStateOf(false) }
    var inlinePlaying by remember(item.key) { mutableStateOf(false) }
    // The one chosen, and whether from the details below: it comes in as the page's own does, and goes back to its card.
    var picked by remember(item.key) { mutableStateOf<String?>(null) }
    var pickedBelow by remember(item.key) { mutableStateOf(false) }
    var pickedName by remember(item.key) { mutableStateOf("") }
    // The page stepped aside for it already (after that it waits, untouched, as for the page's own).
    var pickedShown by remember(item.key) { mutableStateOf(false) }
    // One was chosen: the page's own doesn't play by itself any more.
    var chosen by remember(item.key) { mutableStateOf(false) }
    val playing = picked ?: trailerIds.takeIf { inline }
    fun pick(ids: String, name: String) {
        // (The page's own, playing already: it goes on, the page steps aside for it.)
        if (playing != ids) { inlinePlaying = false; trailerAt.floatValue = 0f }
        picked = ids; pickedName = name; pickedBelow = inDetails; pickedShown = false; chosen = true
    }
    fun trailerOver() { picked = null; inline = false; inlinePlaying = false }
    // Back climbs before it leaves: a trailer still loading, then from the details below (episodes, cast, more) to the
    // top (Play), then out.
    val backScope = rememberCoroutineScope()
    BackHandler {
        if (picked != null && !inlinePlaying) trailerOver()
        else if (inDetails) {
            runCatching { first.requestFocus() }
            backScope.launch { scroll.animateScrollTo(0) }
        } else onClose()
    }
    // Its own setting, not Home's Trailers (which is about the big picture): still never on a TV where trailers keep failing.
    val autoOk = st.titleTrailer && TrailerGuard.allowed(ctx, if (st.trailerMode == "on") "on" else "auto")
    // (Not while a menu is open over the page, [covered]: the wait starts again once it is closed.)
    LaunchedEffect(trailerIds, autoOk, atTop, picked, covered) {
        if (picked != null) { if (pickedBelow == atTop) trailerOver(); return@LaunchedEffect }
        if (!atTop || covered && !inlinePlaying) trailerOver()
        if (autoOk && trailerIds != null && atTop && !chosen && !inline && !covered) { delay(TITLE_TRAILER_AFTER_MS); inline = true }
    }
    val inlineShown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(playing != null && inlinePlaying) { inlineShown.animateTo(if (playing != null && inlinePlaying) 1f else 0f, androidx.compose.animation.core.tween(700)) }
    // Cinematic: a few seconds into it, untouched, everything but Play fades away; the next button only brings it back.
    // One chosen: at once.
    var cinematic by remember(item.key) { mutableStateOf(false) }
    var swallowUp by remember { mutableStateOf(false) }
    LaunchedEffect(inlinePlaying, app.interaction.longValue, atTop, picked, covered) {
        if (picked != null && pickedBelow) { cinematic = inlinePlaying; return@LaunchedEffect }
        cinematic = false
        if (inlinePlaying && atTop && !covered) {
            if (picked == null || pickedShown) delay(TITLE_CINEMATIC_AFTER_MS)
            cinematic = true; runCatching { first.requestFocus() }
            // (Its own press may still count as a touch.)
            delay(600); pickedShown = true
        }
    }
    // Coming in: the picture first, then each block of words rising into place a moment apart (none with Reduce motion).
    val reduce = LocalReduceMotion.current
    // (Prime Video's motion: the page rises in all at once, PrimePresence.)
    val primeNow = LocalPrimeMotion.current
    val enter = remember(item.key) { androidx.compose.animation.core.Animatable(if (reduce || primeNow) 1f else 0f) }
    LaunchedEffect(item.key) { enter.animateTo(1f, androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.LinearEasing)) }
    val rise = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.toPx() }
    fun Modifier.wordsIn(delay: Float): Modifier = graphicsLayer {
        val t = ((enter.value - delay) / (1f - delay)).coerceIn(0f, 1f)
        val e = 1f - (1f - t) * (1f - t) * (1f - t)
        alpha *= e; translationY = (1f - e) * rise
    }
    val easeOut = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val detailsA by androidx.compose.animation.core.animateFloatAsState(if (inDetails) 1f else 0f,
        androidx.compose.animation.core.tween(if (reduce) 150 else 380, easing = easeOut), label = "details")
    // The picture dims as the details come in; going back up, it brightens last.
    val dimA by androidx.compose.animation.core.animateFloatAsState(if (inDetails) 0.86f else 0f,
        androidx.compose.animation.core.tween(if (inDetails) 320 else 450, delayMillis = if (inDetails || reduce) 0 else 180), label = "dim")
    val uiA by androidx.compose.animation.core.animateFloatAsState(if (cinematic) 0f else 1f,
        androidx.compose.animation.core.tween(if (cinematic) 900 else 250), label = "cinematic")
    val hasSeasons = details.seasons.isNotEmpty() && !item.type.equals("movie", true)
    val epEntry = remember { RowEntry() }
    val moreEntry = remember { RowEntry() }
    val becauseEntry = remember { RowEntry() }
    val watchEntry = remember { RowEntry() }
    val castEntry = remember { RowEntry() }
    val withEntry = remember { RowEntry() }
    val scope = rememberCoroutineScope()
    val full = st.titleRich
    // Where to watch, read again back from Live TV or another app (a reminder set there, a recording watched).
    val whereTest = WhereTest.value.takeIf { it != "off" }.orEmpty()
    var whereFresh by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        var away = false
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) away = true
            else if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && away) { away = false; whereFresh++ }
        }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }
    // The collection on demand: what the provider has of it, what's watched, where it goes on.
    val playable by produceState<Pair<CollectionNow, com.glasslauncher.tv.live.VodRun>?>(null, set, whereFresh, st.vodSets) {
        value = set?.let { withContext(Dispatchers.IO) { runCatching { CollectionNow.of(app, ctx, it) { p -> value = p } }.getOrNull() } }
    }
    // Offered when it's nowhere, once the guide has been looked through (null: it can't be).
    var tell by remember(item.key) { mutableStateOf<Boolean?>(null) }
    val airings by produceState(emptyList<LiveHome.Airing>(), item.key, full, whereFresh, whereTest) {
        value = if (!full) emptyList() else if (whereTest.isNotEmpty()) whereTestAirings(whereTest, item.name) else withContext(Dispatchers.IO) {
            runCatching { LiveHome.airingsOf(ctx, item.name, LiveHome.SHOWINGS) }.getOrDefault(emptyList())
        }
        tell = if (!full || kids) null else if (whereTest.isNotEmpty()) false else withContext(Dispatchers.IO) { runCatching { if (LiveHome.canTell(ctx)) LiveHome.tells(ctx, item.name) else null }.getOrNull() }
    }
    val recorded by produceState(emptyList<LiveHome.Airing>(), item.key, full, whereFresh, whereTest) {
        value = if (whereTest.isNotEmpty()) whereTestRecorded(whereTest) else if (!full) emptyList() else withContext(Dispatchers.IO) { runCatching { LiveHome.recordingsOf(ctx, item.name, 8) }.getOrDefault(emptyList()) }
    }
    val people by produceState(TitlePeople.NONE, item.key, full) {
        value = if (!full) TitlePeople.NONE else withContext(Dispatchers.IO) { app.recs.people(item) }
    }
    // OK on someone in the cast: their other titles, in a row under it.
    var person by remember(item.key) { mutableStateOf<TitlePeople.Person?>(null) }
    val theirs by produceState(emptyList<HeroItem>(), person) {
        val p = person
        value = emptyList()
        if (p != null) {
            val got = withContext(Dispatchers.IO) { app.recs.titlesOf(p.id) }.filter { it.key != item.key }.let { l -> if (kids) l.filter { HeroPicks.isKids(it) } else l }
            value = got
            if (got.isEmpty()) toast(ctx, "No other titles found for ${p.name}")
        }
    }
    LaunchedEffect(theirs) { if (theirs.isNotEmpty()) { delay(120); runCatching { withEntry.req.requestFocus() } } }
    LaunchedEffect(item.key, canPlay || links.isNotEmpty() || onDemand != null) {
        delay(120)
        runCatching { (if (canPlay || links.isNotEmpty() || onDemand != null) first else iconsReq).requestFocus() }
        // The system may have put the focus on a row lower down first, scrolling there: the page starts at its top.
        scroll.scrollTo(0)
    }
    val because = becauseYouWatched(item.key)
    val more by produceState(emptyList<HeroItem>(), item.key) {
        value = withContext(Dispatchers.IO) {
            val like = app.recs.similar(item).ifEmpty {
                // No TMDB: what the catalogs have in the same genres.
                val g = shown.genres.map { it.lowercase() }.toSet()
                (app.catalogs.items.value + app.recs.rows.value.films + app.recs.rows.value.series)
                    .filter { it.key != item.key && it.genres.any { x -> x.lowercase() in g } }.distinctBy { it.key }.take(12)
            }
            if (kids) like.filter { HeroPicks.isKids(it) } else like
        }
    }

    val nowTime = remember(airings) { System.currentTimeMillis() }
    val onNow = airings.filter { it.onNow(nowTime) }
    val later = airings.filterNot { it.onNow(nowTime) }
    // The first is the big button when nothing else plays it.
    val otherApps = if (canPlay || onDemand != null) links else links.drop(1)
    // Its cards. They change with the time (over, on now) only while the selection is elsewhere.
    var marks by remember { mutableIntStateOf(0) }
    var whereIn by remember { mutableStateOf(false) }
    var whereAt by remember { androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(whereIn, airings) { while (!whereIn) { whereAt = System.currentTimeMillis(); delay(30_000) } }
    val where = remember(airings, recorded, otherApps, full, whereAt, marks, tell, st.titleTell, whereTest) {
        whereCards(airings, recorded, if (whereTest == "one" || whereTest == "none" || !full) emptyList() else otherApps, whereAt, tell.takeIf { st.titleTell })
    }
    val anywhere = where.size
    fun whereWatch(a: LiveHome.Airing) { if (whereTest.isEmpty()) Handoff.live(ctx, a) }
    fun whereSet(a: LiveHome.Airing, remind: Boolean, changed: () -> Unit) {
        if (whereTest.isNotEmpty()) { if (remind) a.remind = !a.remind else a.record = !a.record; changed() }
        else scope.launch { val said = withContext(Dispatchers.IO) { LiveHome.toggle(ctx, a, remind) }; changed(); toast(ctx, said) }
    }
    fun whereRemind(a: LiveHome.Airing, changed: () -> Unit) = whereSet(a, true, changed)
    fun whereHold(a: LiveHome.Airing, changed: () -> Unit, show: (DialogState) -> Unit) {
        if (whereTest.isEmpty()) liveMenu(ctx, scope, a, set = { remind -> whereSet(a, remind, changed) }, show = show)
        else show(MenuDialog(a.title, listOf((if (a.remind) "Cancel the reminder" else "Remind me") to { whereSet(a, true, changed) }, (if (a.record) "Cancel the recording" else "Record") to { whereSet(a, false, changed) }), sub = channelLine(a), card = true, shape = MenuArt.LOGO))
    }
    // The sections under the first screen, as its bar names them; Down goes to the first.
    val primary = canPlay || links.isNotEmpty() || onDemand != null
    val sections = buildList {
        if (hasSeasons) add("Episodes")
        if (anywhere > 0) add("Where to watch")
        if (extras.videos.isNotEmpty()) add("Trailers & more")
        if (series.size > 1) add("Collection")
        if (people.cast.isNotEmpty()) add("Cast")
        if (theirs.isNotEmpty() || more.isNotEmpty()) add("More like this")
    }
    var section by remember(item.key) { mutableStateOf("") }
    // Its card comes in before the posters: at the row's start it's shown, and takes the selection from the first of them.
    LaunchedEffect(playable != null) {
        val row = seriesEntry.state
        if (playable == null || row.firstVisibleItemIndex > 1) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        row.scrollToItem(0)
        androidx.compose.runtime.withFrameNanos { }
        if (inDetails && section == "Collection") runCatching { seriesEntry.req.requestFocus() }
    }
    // The rows top to bottom, for Up and Down: each goes to the one beside it that's there.
    val stops = buildList {
        add(if (primary) first else iconsReq)
        if (hasSeasons) add(epEntry.req)
        if (anywhere > 0) add(watchEntry.req)
        if (extras.videos.isNotEmpty()) add(videosEntry.req)
        if (series.size > 1) add(seriesEntry.req)
        if (people.cast.isNotEmpty()) add(castEntry.req)
        if (theirs.isNotEmpty()) add(withEntry.req)
        if (more.isNotEmpty()) add(moreEntry.req)
    }
    fun above(r: FocusRequester) = stops.getOrNull(stops.indexOf(r) - 1) ?: FocusRequester.Cancel
    fun below(r: FocusRequester) = stops.getOrNull(stops.indexOf(r) + 1) ?: FocusRequester.Cancel
    val top = stops.first()
    // The details below the first screen (episodes, trailers, cast, more like this): made once the page has come in
    // and draws smoothly, or at the first Down. Made with the page, unseen, their rows' pictures (some 35) were decoded
    // and every row laid out as it opened: most of the second this TV took to show a title's page.
    var detailsMade by remember(item.key) { mutableStateOf(false) }
    // And a row a frame (all of them in one frame held this TV up for half a second).
    var rowsMade by remember(item.key) { mutableIntStateOf(0) }
    var downAsked by remember(item.key) { mutableStateOf(false) }
    LaunchedEffect(item.key) {
        delay(TITLE_DETAILS_AFTER_MS); awaitSmoothFrames(); detailsMade = true
        while (rowsMade < TITLE_ROWS) { androidx.compose.runtime.withFrameNanos { }; rowsMade++ }
    }
    // Down before they were all there: the rest at once, and into them.
    LaunchedEffect(downAsked) {
        if (!downAsked) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }
        runCatching { below(top).requestFocus() }
        downAsked = false
    }
    val nextAiring = onNow.firstOrNull() ?: later.firstOrNull()

    // The page's colour, under the picture and where it fades: the theme's ground (Black's black, Light's off-white,
    // the glass looks' near-black), with a little of the picture's colour except on the light look.
    val th = LocalTheme.current
    var pageTint by remember(item.key) { mutableStateOf<Color?>(null) }
    // The glass looks: the title's picture frosted, the page's ground down in the details (where the picture dims away).
    var frosted by remember(item.key) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val pageBg by androidx.compose.animation.animateColorAsState(pageTint?.takeIf { !th.light } ?: th.bg, androidx.compose.animation.core.tween(600), label = "pageTint")
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(pageBg)
        // A title with no picture of its own, on a glass look: the home screen's picture behind, not a bare page.
        .then(if (th.glass && item.background.isBlank() && item.poster.isBlank()) Modifier.themeGround() else Modifier).focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()
        .onPreviewKeyEvent { ev ->
            val down = ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown
            val code = ev.nativeKeyEvent.keyCode
            when {
                // The volume is the trailer's: it isn't a way back from it.
                cinematic && (code == android.view.KeyEvent.KEYCODE_VOLUME_UP || code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN || code == android.view.KeyEvent.KEYCODE_VOLUME_MUTE) -> false
                // One chosen in the details: any button ends it, back at its card.
                cinematic && picked != null && pickedBelow && down -> { trailerOver(); cinematic = false; swallowUp = true; true }
                // Moved on while the one chosen still loads: not wanted any more.
                picked != null && !inlinePlaying && down && code in android.view.KeyEvent.KEYCODE_DPAD_UP..android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { trailerOver(); false }
                // Cinematic: OK on Play plays; any other button brings the page back, and does nothing else.
                cinematic && ev.isSelect -> false
                cinematic && down -> { cinematic = false; swallowUp = true; true }
                // Down before the details are made: they're made now, and the selection goes into them then.
                (!detailsMade || rowsMade < TITLE_ROWS) && down && androidx.compose.ui.input.key.Key(ev.nativeKeyEvent.keyCode) == androidx.compose.ui.input.key.Key.DirectionDown && stops.size > 1 ->
                    { detailsMade = true; rowsMade = TITLE_ROWS; downAsked = true; true }
                swallowUp && !down -> { swallowUp = false; true }
                else -> false
            }
        }) {
        val screenH = maxHeight
        // Only down in the details (where the sharp picture fades away for it): over the first screen the picture covers
        // it, and one more full-screen picture there cost the TV ~15 ms a frame. Its darkening is painted in (below).
        val frostedOn = frosted != null && th.glass
        // The trailer, under the picture that fades away once it plays (the TV's video plane shows through).
        playing?.let { ids ->
            var began by remember(ids) { mutableStateOf(false) }
            HeroTrailer(ids, { inlineShown.value }, onPlaying = { began = true; inlinePlaying = true }, onWaiting = { inlinePlaying = false },
                // How far through: only while the cinematic view shows it (each change redraws the whole page, 4 a second).
                muted = false, shade = { uiA }, onProgress = { if (uiA < 0.99f) trailerAt.floatValue = it }) {
                // None of them would play (their owners keep them on YouTube, say): say so, to who asked for it.
                if (picked == ids && !began) toast(ctx, "This trailer won't play on the TV")
                if ((picked ?: trailerIds) == ids) trailerOver()
            }
        }
        // Down in the details, the ground the page has there: over the trailer, fading into it as the picture does above.
        val groundA = { (dimA / 0.86f).coerceIn(0f, 1f) * (1f - inlineShown.value) }
        if (frostedOn && (inDetails || dimA > 0.001f)) androidx.compose.foundation.Image(frosted!!, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = groundA() })
        else if (picked != null && pickedBelow) Box(Modifier.fillMaxSize().graphicsLayer { alpha = groundA() }.background(pageBg))
        val pic = shown.background.ifBlank { shown.poster }
        // The picture with its shades painted in, once, off the main thread (as Home's is): the page then draws one solid
        // picture. Shades drawn live over it were see-through full-screen layers, and blending those took a TV's
        // graphics chip 30-50 ms a frame (the page at 15 fps). Live shades only while a trailer shows behind.
        var baked by remember(pic, th.light, st.theme) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
        val bakeW = constraints.maxWidth; val bakeH = constraints.maxHeight
        // Down in the details the picture dims into the page's colour: with the baked picture, by its own opacity over
        // the page's solid colour (the very same result as a colour layer over it, without one more full-screen layer).
        // On the glass looks the frosted copy takes over down in the details: the sharp picture goes all the way, so only one is drawn.
        val picAlpha = { (1f - inlineShown.value) * (enter.value * 2.5f).coerceAtMost(1f) * (if (baked != null) 1f - (if (frostedOn) dimA / 0.86f else dimA).coerceAtMost(1f) else 1f) }
        val b = baked
        if (b != null) androidx.compose.foundation.Image(b, null, contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = picAlpha() })
        else if (pic.isNotBlank()) AsyncImage(
            remember(pic) { ImageRequest.Builder(ctx).data(pic).size(1920, 1080).allowHardware(false).build() }, null, contentScale = ContentScale.Crop,
            // The page takes a little of the picture's colour, as Home does (Settings › Look & motion › Colour from the picture).
            onSuccess = { r -> scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                val src = r.result.image.toBitmap()
                val t = if (st.backdropTint && !st.highContrast && !th.light) BackdropTint.of(src) else null
                t?.let { pageTint = Color(it) }
                if (th.glass) runCatching { darkened(blurredBackdrop(src, 40), 0.45f) }.getOrNull()?.let { frosted = it }
                if (bakeW > 0 && bakeH > 0) runCatching { bakeTitlePicture(src, bakeW, bakeH, t?.let { Color(it) } ?: th.bg) }.getOrNull()?.let { baked = it }
            } },
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = picAlpha() },
        )
        // The shades the words need: a band along the bottom, a little at the left. Live (stretched masks in the page's
        // colour) until the picture with them painted in is ready, and over a trailer (coming in as the picture goes).
        val liveShades by remember { androidx.compose.runtime.derivedStateOf { baked == null || inlineShown.value > 0.001f } }
        if (liveShades) {
            val shadeA = { uiA * (if (baked != null) inlineShown.value else 1f) }
            Box(Modifier.fillMaxSize().stretchedShade(true, TITLE_SHADE_LEFT, { pageBg }, shadeA))
            Box(Modifier.fillMaxSize().stretchedShade(false, TITLE_SHADE_BOTTOM, { pageBg }, shadeA))
        }
        // Cinematic: only a soft corner behind Play.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - uiA }.background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(0f, Float.POSITIVE_INFINITY), radius = 900f)))
        // Cinematic: how far through the trailer is, and that it plays with sound.
        CinematicChrome({ trailerAt.floatValue }, { 1f - uiA }, s)
        if (baked == null) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dimA * (1f - inlineShown.value) }.background(pageBg))
        val rise = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
        val screenPx = with(androidx.compose.ui.platform.LocalDensity.current) { screenH.toPx() }

        // ── The first screen: the title in the lower middle, everything else in one band along the bottom.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - detailsA; if (!reduce) translationY = -detailsA * screenPx * 0.3f }
            .onFocusChanged { if (it.hasFocus) inDetails = false }) {
            // Motion › Apple TV: the buttons, the story under them, and at the foot the first section's pictures showing.
            val apple = appleMotion()
            val peek = if (!apple) emptyList() else remember(sections.firstOrNull(), details, extras, resume?.sub) {
                when (sections.firstOrNull()) {
                    "Episodes" -> peekEpisodes(details.seasons, resume?.sub.orEmpty()).map { it.thumb.ifBlank { shown.background } }
                    "Trailers & more" -> extras.videos.take(6).map { (_, key) -> "https://img.youtube.com/vi/$key/hqdefault.jpg" }
                    else -> emptyList()
                }
            }
            val bandH = screenH * 0.29f
            val foot = remember { androidx.compose.runtime.mutableIntStateOf(0) }
            FirstScreen(apple, foot) {
            Column(Modifier.padding(start = (EDGE * s).dp, bottom = if (apple) (6 * s).dp else bandH + (6 * s).dp).width(((if (apple) 520 else 420) * s).dp)
                .graphicsLayer { alpha = uiA }.wordsIn(0.2f), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    if (nextAiring != null) Text((if (nextAiring.onNow(nowTime)) Lang.tr("ON NOW") else Lang.tr("ON LIVE TV")) + "  ·  " + nextAiring.channelName.uppercase(),
                        color = Color.White, fontSize = (7f * s).sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (0.5f * s).sp, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape((3 * s).dp)).background(LocalAccent.current).padding(horizontal = (5 * s).dp, vertical = (2 * s).dp))
                    val kind = if (shown.type.equals("movie", true)) Lang.tr("FILM") else Lang.tr("SERIES")
                    Text(kind + (if (inLibrary) "  ·  " + Lang.tr("IN YOUR LIBRARY") else ""), color = th.ink.copy(alpha = 0.82f), fontSize = (7.5f * s).sp,
                        fontWeight = FontWeight.Bold, letterSpacing = (1.2f * s).sp, maxLines = 1)
                }
                val look = TitleFlight.Look(st.titleMode.takeIf { it != "hidden" } ?: "text", st.titleScale * 1.05f, th.light)
                androidx.compose.runtime.SideEffect { if (TitleFlight.look.value?.let { it.mode == look.mode && it.scale == look.scale && it.onLight == look.onLight } != true) TitleFlight.look.value = look }
                Box(Modifier.flightEnd(home = false, key = shown.key, scale = look.scale)) { Title(shown, look.mode, look.scale, s, onLight = th.light) }
                val facts = listOf(shown.year, shown.runtime).filter { it.isNotBlank() } + shown.genres.take(if (apple) 2 else 3).joinToString(", ").let { listOfNotNull(it.takeIf { g -> g.isNotBlank() }) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    if (shown.rating.isNotBlank()) ImdbBadge(shown.rating, s)
                    // TMDB's users' score and the age rating, as the streaming apps' rating line.
                    if (extras.score >= 0) Text("TMDB ${extras.score}%", color = Color.White, fontSize = (7.5f * s).sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape((2.5f * s).dp)).background(Color(0xFF0D253F)).padding(horizontal = (4 * s).dp, vertical = (1 * s).dp))
                    if (extras.cert.isNotBlank()) Text(extras.cert, color = th.ink.copy(alpha = 0.88f), fontSize = (7.5f * s).sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.border((0.8f * s).dp, th.ink.copy(alpha = 0.5f), RoundedCornerShape((2.5f * s).dp)).padding(horizontal = (4 * s).dp, vertical = (0.5f * s).dp))
                    Text(facts.joinToString("   |   "), color = th.ink.copy(alpha = 0.88f), fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // The band: Play and the round buttons, what's left of it, where else it is; the story and the people.
            // Cinematic: the band (Play alone left on it) settles near the bottom edge.
            // (Apple TV: room for a whole story and two lines of people from the start, so the page doesn't move as they
            // come; a taller one pushes the title up.)
            Band(apple, s, Modifier.fillMaxWidth().then(if (apple) Modifier.heightIn(min = (154 * textGrow() * s).dp) else Modifier.height(bandH))
                .graphicsLayer { translationY = (1f - uiA) * (size.height + foot.intValue - (78 * s).dp.toPx()) }
                .padding(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (8 * s).dp, bottom = (if (apple) 10 * s else 0f).dp), buttons = {
                // (On demand's button beside them: as much wider, so "Resume S1 E2" keeps its room.)
                Column(Modifier.width((((if (apple) 250 else 228) + if (canPlay && onDemand != null) 36 else 0) * s).dp).wordsIn(0.3f), verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
                    var label by remember { mutableStateOf("") }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        val playMod = Modifier.weight(1f).focusRequester(first).nav(up = FocusRequester.Cancel, down = below(top), left = FocusRequester.Cancel)
                        if (canPlay) BigPlay(
                            if (resume != null) (if (resume.upNext) "Play" else "Resume") + (resume.sub.takeIf { it.isNotBlank() }?.let { " $it" } ?: "") else "Play",
                            s, playMod,
                        ) { com.glasslauncher.tv.data.VodCards.play(app, ctx, resume ?: item, set) }
                        else if (onDemand != null) BigPlay("On demand", s, playMod) { onDemand?.let { playOnDemand(it) } }
                        else links.firstOrNull()?.let { l ->
                            BigPlay(l.service, s, playMod) { openService(ctx, item, l) }
                        }
                        val moreActs = buildList<Pair<String, () -> Unit>> {
                            otherApps.forEach { l -> add("Open in ${l.service}" to { openService(ctx, item, l); Unit }) }
                            if (!kids && st.homeMine) add("Add to a collection" to { onDialog(collectionMenu(app, ctx, scope, item, onDialog)) })
                            if (!kids) add("Not interested" to {
                                st.heroHidden = (st.heroHidden + item.key).distinct()
                                toast(ctx, "${item.name} won't show on the big picture again (Settings › Home to bring it back)")
                                onClose()
                            })
                        }
                        val icons = buildList<Triple<String, String, () -> Unit>> {
                            if (canPlay) onDemand?.let { v -> add(Triple("demand", "On demand") { playOnDemand(v) }) }
                            add(Triple(if (inLibrary) "check" else "plus", if (inLibrary) "In My List" else "My List") {
                                if (inLibrary) onDialog(leaveMyList(app, ctx, item))
                                else { app.library.add(item); toast(ctx, "Added to My List · ${item.name}") }
                            })
                            if (trailerIds != null) add(Triple("trailer", "Trailer") { trailerIds?.let { pick(it, "") } })
                            if (moreActs.isNotEmpty()) add(Triple("more", "More") { onDialog(MenuDialog(item.name, moreActs, picture = item.poster.ifBlank { item.background },
                                sub = sheetSub(item), card = true, shape = if (item.poster.isBlank()) MenuArt.WIDE else MenuArt.POSTER,
                                wide = shown.background, logo = shown.logo, pages = mapOf("Add to a collection" to { collectionMenu(app, ctx, scope, item, onDialog) }))) })
                        }
                        Row(Modifier.graphicsLayer { alpha = uiA }, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                            icons.forEachIndexed { i, (icon, name, act) ->
                                RoundIcon(icon, name, s, (if (i == 0) Modifier.focusRequester(iconsReq) else Modifier)
                                    .nav(up = FocusRequester.Cancel, down = below(top), left = if (i == 0 && !primary) FocusRequester.Cancel else null, right = edge(i == icons.lastIndex)),
                                    onFocus = { f -> if (f) label = name else if (label == name) label = "" }, onClick = act)
                            }
                        }
                    }
                    Box {
                    // Cinematic: in place of what's under Play, what the other buttons do.
                    Text(Lang.tr("Any other button: back to the page"), color = Color.White.copy(alpha = 0.6f), fontSize = (7.5f * s).sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = (2 * s).dp).graphicsLayer { alpha = 1f - uiA })
                    Column(Modifier.graphicsLayer { alpha = uiA }, verticalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                        if (label.isNotBlank() && !apple) Text(label, color = th.ink, fontSize = (8 * s).sp, fontWeight = FontWeight.SemiBold)
                        else if (resume != null && resume.progress in 0.01f..0.99f) Row(Modifier.padding(top = (3 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f).height((2 * s).dp).clip(RoundedCornerShape(50)).background(th.ink.copy(alpha = 0.25f))) {
                                Box(Modifier.fillMaxWidth(resume.progress).height((2 * s).dp).background(LocalAccent.current))
                            }
                        }
                        val where = buildList {
                            if (canPlay || onDemand != null) links.firstOrNull()?.let { add(Lang.tr("Also in") + " " + it.service) }
                            nextAiring?.let { add(Lang.tr("On") + " " + it.channelName + "  " + LiveHome.whenLine(it)) }
                        }
                        // Apple TV: one line, always there (the button's name, or where else it is): the title above it never moves.
                        if (apple) Text(label.ifBlank { where.joinToString("  ·  ") }.ifBlank { " " }, color = if (label.isBlank()) Text2 else th.ink, fontSize = (8 * s).sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else if (where.isNotEmpty()) Text(where.joinToString("  ·  "), color = Text2, fontSize = (7.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    }
                }
                }) { side ->
                Column(side.graphicsLayer { alpha = uiA }.wordsIn(0.4f), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    if (shown.overview.isNotBlank()) Text(shown.overview, color = th.ink.copy(alpha = 0.93f), fontSize = (10 * s).sp, lineHeight = (15 * s).sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val cast = people.cast.take(3).map { it.name }.ifEmpty { details.cast.take(3) }
                    val who = buildList {
                        if (cast.isNotEmpty()) add(Lang.tr("Starring") + " " + cast.joinToString(", "))
                        if (people.makers.isNotEmpty()) add((if (shown.type.equals("movie", true)) Lang.tr("Directed by") else Lang.tr("Created by")) + " " + people.makers.joinToString(", "))
                    }
                    if (who.isNotEmpty()) Text(who.joinToString("  ·  "), color = Text2, fontSize = (7.5f * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            // The section bar: Down goes to the one in white.
            if (sections.isNotEmpty() && !apple) SectionBar(sections, sections.first(), s, Modifier.padding(bottom = (6 * s).dp).graphicsLayer { alpha = uiA * 0.9f })
            else if (sections.isNotEmpty()) Column(Modifier.graphicsLayer { alpha = uiA }) {
                SectionBar(sections, sections.first(), s, Modifier.padding(start = (EDGE * s).dp, bottom = (8 * s).dp))
                // Their tops only, off the foot of the screen: there's more below (Down brings them up, to choose from).
                if (peek.isEmpty()) Spacer(Modifier.height((14 * s).dp))
                else Row(Modifier.fillMaxWidth().height((58 * s).dp).clipToBounds().wrapContentHeight(Alignment.Top, unbounded = true)
                    .horizontalScroll(rememberScrollState(), enabled = false).padding(start = (EDGE * s).dp), horizontalArrangement = Arrangement.spacedBy((APPLE_GAP * s).dp)) {
                    peek.forEach { url ->
                        AsyncImage(remember(url) { ImageRequest.Builder(ctx).data(url).size(480, 270).build() }, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.width((160 * s).dp).height((90 * s).dp).clip(RoundedCornerShape((Ds.R_CARD * s).dp)).background(th.surfaceHi))
                    }
                }
            }
            }
            // Cinematic: the title's logo at the top left, on a soft dark corner so it reads over any picture.
            if (uiA < 0.999f) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - uiA }.background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset.Zero, radius = 900f)))
                Box(Modifier.padding(start = (EDGE * s).dp, top = (26 * s).dp).width((220 * s).dp).graphicsLayer { alpha = 1f - uiA }) {
                    Title(shown, st.titleMode.takeIf { it != "hidden" } ?: "text", st.titleScale * 0.7f, s)
                }
            }
        }

        // ── The sections: a header with the title and the bar, then the episodes as a list and the rows, the one in use
        // always near the top, its selection at the left.
        val headerH = (40 * s).dp
        val headroom = with(androidx.compose.ui.platform.LocalDensity.current) { (28 * s).dp.toPx() }
        val footroom = with(androidx.compose.ui.platform.LocalDensity.current) { (36 * s).dp.toPx() }      // (the line under a card too)
        val edgePx = with(androidx.compose.ui.platform.LocalDensity.current) { (EDGE * s).dp.toPx() }
        // Down the page it scrolls only when the selection would be cut off (the seasons stay beside the list), with room
        // left above for a row's heading.
        val pinTop = remember(headroom, footroom) { KeepInView(headroom, footroom) }
        val pinLeft = remember(edgePx) { PinAt(edgePx) }
        if (detailsMade) Box(Modifier.fillMaxSize().graphicsLayer { alpha = detailsA * uiA; if (!reduce) translationY = (1f - detailsA) * rise }) {
            Row(Modifier.fillMaxWidth().height(headerH).padding(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (14 * s).dp), verticalAlignment = Alignment.Top) {
                RawText(shown.name, color = th.ink, fontSize = (14 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width((10 * s).dp))
                // (Motion › Apple TV: the bar beside it says the section.)
                if (!appleMotion()) Text(section.ifBlank { sections.firstOrNull().orEmpty() }, color = Text2, fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = (4 * s).dp))
                Spacer(Modifier.weight(1f))
                if (sections.isNotEmpty()) SectionBar(sections, section.ifBlank { sections.first() }, s, Modifier.padding(top = (3 * s).dp))
            }
            Box(Modifier.fillMaxSize().padding(top = headerH)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides pinTop) {
            Column(Modifier.fillMaxSize().onFocusChanged { if (it.hasFocus) inDetails = true }.verticalScroll(scroll).padding(bottom = screenH * 0.6f)) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides pinLeft) {

            if (rowsMade > 0 && hasSeasons) {
                val now = remember { System.currentTimeMillis() }
                val fromResume = remember(resume?.sub) { Regex("S(\\d+)").find(resume?.sub.orEmpty())?.groupValues?.get(1)?.toIntOrNull() }
                val epNow = remember(resume?.sub) { Regex("E(\\d+)").find(resume?.sub.orEmpty())?.groupValues?.get(1)?.toIntOrNull() }
                var season by remember(item.key) { mutableIntStateOf(fromResume ?: -1) }
                val seasonOn = season.takeIf { it in details.seasons } ?: details.seasons.keys.first()
                val seasonKeys = details.seasons.keys.toList()
                val seasonReqs = remember(seasonKeys) { seasonKeys.map { FocusRequester() } }
                val eps = details.seasons[seasonOn].orEmpty()
                // Its heading as the other sections have, and no wider than the page's rows read: a white card the
                // width of the screen was louder than anything else on it.
                Spacer(Modifier.height((6 * s).dp))
                DsHeading(Lang.tr("Episodes"), s, Modifier.padding(start = (EDGE * s).dp))
                // Settings › Home › Episodes: Stills, as on Apple TV (the seasons in a row, each episode a picture).
                if (st.episodesLook == "stills") Column(Modifier.onFocusChanged { if (it.hasFocus) section = "Episodes" }) {
                    val onAtStill = if (seasonOn == fromResume) eps.indexOfFirst { it.number == epNow }.coerceAtLeast(0) else 0
                    val epRow = androidx.compose.foundation.lazy.rememberLazyListState(onAtStill)
                    // The one last selected, and whether the selection is in the row now.
                    var epLast by remember(seasonOn) { mutableIntStateOf(-1) }
                    var epsIn by remember { mutableStateOf(false) }
                    // (Again when the one you're on moves: back from watching a few.)
                    androidx.compose.runtime.LaunchedEffect(seasonOn, onAtStill) { if (!epsIn) { epLast = -1; epRow.scrollToItem(onAtStill) } }
                    // Where Up and Down land: the one last selected, else the one you're on; out of sight it isn't
                    // made, and the arrow went nowhere: then the first in sight.
                    val epWant = epLast.takeIf { it in eps.indices } ?: onAtStill
                    val epInto by remember(epWant) { androidx.compose.runtime.derivedStateOf {
                        val seen = epRow.layoutInfo.visibleItemsInfo
                        if (seen.isEmpty() || seen.any { it.index == epWant }) epWant else epRow.firstVisibleItemIndex
                    } }
                    val toSeason = seasonReqs.getOrNull(seasonKeys.indexOf(seasonOn)) ?: FocusRequester.Cancel
                    // The season you're on in sight (a long show's 18th is far along the row).
                    val seasonRow = androidx.compose.foundation.lazy.rememberLazyListState((seasonKeys.indexOf(seasonOn) - 2).coerceAtLeast(0))
                    androidx.compose.foundation.lazy.LazyRow(state = seasonRow, contentPadding = PaddingValues(horizontal = (EDGE * s).dp, vertical = (3 * s).dp),
                        horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
                        items(seasonKeys.size) { i ->
                            val n = seasonKeys[i]
                            var f by remember { mutableStateOf(false) }
                            Text(
                                if (n == 0) Lang.tr("Specials") else Lang.tr("Season") + " $n", color = if (f) th.selInk else if (n == seasonOn) th.ink else Text2, fontSize = (10 * s).sp,
                                fontWeight = if (f || n == seasonOn) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1,
                                modifier = Modifier.focusRequester(seasonReqs[i])
                                    .nav(up = above(epEntry.req), down = epEntry.req, left = if (i == 0) FocusRequester.Cancel else null, right = if (i == seasonKeys.lastIndex) FocusRequester.Cancel else null)
                                    .onFocusChanged { f = it.isFocused; if (it.isFocused) season = n }.tvPress(onClick = { season = n; runCatching { epEntry.req.requestFocus() } })
                                    .clip(Ds.Pill).background(if (f) th.sel else if (n == seasonOn) th.surfaceHi else Color.Transparent)
                                    .padding(horizontal = (11 * s).dp, vertical = (5 * s).dp),
                            )
                        }
                    }
                    Spacer(Modifier.height((6 * s).dp))
                    PrimeRow(state = epRow, modifier = Modifier.onFocusChanged { epsIn = it.hasFocus }, contentPadding = PaddingValues(horizontal = (EDGE * s).dp, vertical = (8 * s).dp),
                        horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                        items(eps.size, key = { "$seasonOn:${eps[it].number}" }) { i ->
                            val e = eps[i]
                            val current = resume != null && seasonOn == fromResume && e.number == epNow
                            val seen = resume != null && fromResume != null && epNow != null && seasonOn > 0 &&
                                (seasonOn < fromResume || seasonOn == fromResume && (e.number < epNow || e.number == epNow && resume.upNext))
                            EpisodeStill(e, item, s, now, if (current) resume?.progress ?: -1f else -1f,
                                (if (i == epInto) Modifier.focusRequester(epEntry.req) else Modifier).onFocusChanged { if (it.isFocused) epLast = i }
                                    .nav(up = toSeason, down = below(epEntry.req), left = if (i == 0) FocusRequester.Cancel else null, right = if (i == eps.lastIndex) FocusRequester.Cancel else null),
                                watched = seen && !current,
                                onTv = airingOf(e, airings)?.let { a -> Lang.tr("On TV") + " · " + LiveHome.whenLine(a) }.orEmpty(), onLong = episodeMenu(e)) {
                                if (canPlay) NuvioLaunch.openEpisode(ctx, st, app.http, item, e.season, e.number)
                                else if (onDemand != null) playOnDemand(onDemand!!.at(e.season, e.number, e.name))
                                else toast(ctx, "No app for titles on this TV: Nuvio or Stremio plays them")
                            }
                        }
                    }
                } else Row(Modifier.padding(start = (EDGE * s).dp, end = (EDGE * s).dp).onFocusChanged { if (it.hasFocus) section = "Episodes" },
                    horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) {
                    // Seasons down the left; the one shown, light.
                    // Each in a window of its own height, scrolling inside it: a long show (Naruto Shippuden's
                    // hundreds of episodes, its many seasons) pushed the rest of the page far down.
                    val seasonsScroll = rememberScrollState()
                    val epsScroll = rememberScrollState()
                    // The episode you're on: where the list opens and where Down from above lands (else the first).
                    val onAt = if (seasonOn == fromResume) eps.indexOfFirst { it.number == epNow }.coerceAtLeast(0) else 0
                    var epsFocused by remember { mutableStateOf(false) }
                    var onY by remember(seasonOn) { mutableIntStateOf(0) }
                    androidx.compose.runtime.LaunchedEffect(seasonOn, onY) {
                        if (!epsFocused) epsScroll.scrollTo((onY - epsScroll.viewportSize / 3).coerceAtLeast(0))
                    }
                    val inside = remember(s) { KeepInView(0f, 0f) }
                    // The season shown (the one you're on) in sight in its list, unless you're moving through it.
                    var seasonsFocused by remember { mutableStateOf(false) }
                    var shownAt by remember { mutableIntStateOf(-1) }
                    androidx.compose.runtime.LaunchedEffect(shownAt) {
                        if (shownAt >= 0 && !seasonsFocused) seasonsScroll.scrollTo((shownAt - seasonsScroll.viewportSize / 3).coerceAtLeast(0))
                    }
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides inside) {
                    Column(Modifier.width((96 * s).dp).heightIn(max = (EPISODES_H * s).dp).onFocusChanged { seasonsFocused = it.hasFocus }.fadingEdges(seasonsScroll, s).verticalScroll(seasonsScroll), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                        seasonKeys.forEachIndexed { i, n ->
                            var f by remember { mutableStateOf(false) }
                            Text(
                                if (n == 0) Lang.tr("Specials") else Lang.tr("Season") + " $n", color = if (f) th.selInk else if (n == seasonOn) th.ink else Text2, fontSize = (10 * s).sp,
                                fontWeight = if (f || n == seasonOn) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1,
                                modifier = Modifier.fillMaxWidth().focusRequester(seasonReqs[i])
                                    .then(if (n == seasonOn) Modifier.onPlaced { shownAt = it.positionInParent().y.toInt() } else Modifier)
                                    .nav(up = if (i == 0) above(epEntry.req) else null, down = if (i == seasonKeys.lastIndex) below(epEntry.req) else null, left = FocusRequester.Cancel, right = epEntry.req)
                                    .onFocusChanged { f = it.isFocused; if (it.isFocused) season = n }.tvPress(onClick = { season = n; runCatching { epEntry.req.requestFocus() } })
                                    .clip(Ds.Pill).background(if (f) th.sel else if (n == seasonOn) th.surfaceHi else Color.Transparent)
                                    .padding(horizontal = (9 * s).dp, vertical = (6 * s).dp),
                            )
                        }
                        Text(eps.size.toString() + " " + Lang.tr("episodes"), color = Text2, fontSize = (7.5f * s).sp, modifier = Modifier.padding(start = (9 * s).dp, top = (5 * s).dp))
                    }
                    // The episodes, one line each; the selected one opens out with its picture and story.
                    Column(Modifier.weight(1f, fill = false).widthIn(max = (EPISODES_W * s).dp).heightIn(max = (EPISODES_H * s).dp).onFocusChanged { epsFocused = it.hasFocus }.fadingEdges(epsScroll, s).verticalScroll(epsScroll),
                        verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                        val toSeason = seasonReqs.getOrNull(seasonKeys.indexOf(seasonOn)) ?: FocusRequester.Cancel
                        eps.forEachIndexed { i, e ->
                            androidx.compose.runtime.key("$seasonOn:${e.number}") {
                                val current = resume != null && seasonOn == fromResume && e.number == epNow
                                // Before the one you're on (an earlier season, or earlier in this one): watched.
                                val seen = resume != null && fromResume != null && epNow != null && seasonOn > 0 &&
                                    (seasonOn < fromResume || seasonOn == fromResume && (e.number < epNow || e.number == epNow && resume.upNext))
                                EpisodeLine(e, item, s, now, if (current) resume?.progress ?: -1f else -1f,
                                    (if (i == onAt) Modifier.focusRequester(epEntry.req).onPlaced { onY = it.positionInParent().y.toInt() } else Modifier)
                                        .nav(up = if (i == 0) above(epEntry.req) else null, down = if (i == eps.lastIndex) below(epEntry.req) else null, left = toSeason, right = FocusRequester.Cancel),
                                    watched = seen && !current,
                                    // On your channels soon (Live TV's guide): when, and where.
                                    onTv = airingOf(e, airings)?.let { a -> Lang.tr("On TV") + " · " + LiveHome.whenLine(a) + " · " + a.channelName }.orEmpty(), onLong = episodeMenu(e)) {
                                    if (canPlay) NuvioLaunch.openEpisode(ctx, st, app.http, item, e.season, e.number)
                                    else if (onDemand != null) playOnDemand(onDemand!!.at(e.season, e.number, e.name))
                                    else toast(ctx, "No app for titles on this TV: Nuvio or Stremio plays them")
                                }
                            }
                        }
                    }
                    }
                }
            }

            if (rowsMade > 1 && anywhere > 0) {
                Column(Modifier.onFocusChanged { whereIn = it.hasFocus; if (it.hasFocus) section = "Where to watch" }) {
                Spacer(Modifier.height((12 * s).dp))
                DsHeading("Where to watch", s, Modifier.padding(start = (EDGE * s).dp))
                WhereRow(where, shown.background, s, watchEntry, above(watchEntry.req), below(watchEntry.req), onHold = { whereHold(it, { marks++ }, onDialog) }) { c -> when (c) {
                    is WhereCard.Now -> whereWatch(c.a)
                    is WhereCard.Later -> if (c.a.onNow(System.currentTimeMillis())) whereWatch(c.a) else whereRemind(c.a) { marks++ }
                    is WhereCard.Recorded -> if (whereTest.isEmpty()) ctx.startActivity(LiveHome.openRecording(ctx, c.a.recording))
                    is WhereCard.App -> openService(ctx, item, c.link)
                    is WhereCard.All -> onDialog(ShowingsDialog(shown.name, airings, s, { whereWatch(it) }, { a, changed, show -> whereHold(a, { marks++; changed() }, show) },
                        { a, changed -> whereRemind(a) { marks++; changed() } }))
                    is WhereCard.Tell -> { tell = !c.on; if (whereTest.isEmpty()) scope.launch { withContext(Dispatchers.IO) { LiveHome.setTell(ctx, item.name, !c.on) }; whereFresh++ } }
                } }
                }
            }

            if (rowsMade > 2 && extras.videos.isNotEmpty()) {
                Column(Modifier.onFocusChanged { if (it.hasFocus) section = "Trailers & more" }) {
                Spacer(Modifier.height((12 * s).dp))
                DsHeading("Trailers & more", s, Modifier.padding(start = (EDGE * s).dp))
                PrimeRow(state = videosEntry.state, contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp),
                    horizontalArrangement = Arrangement.spacedBy(((if (appleMotion()) APPLE_GAP else 8f) * s).dp)) {
                    itemsIndexed(extras.videos, key = { _, v -> v.second }) { i, (name, key) ->
                        VideoCard(name, key, s, picked == key && !inlinePlaying, videosEntry.of(i).nav(up = above(videosEntry.req), down = below(videosEntry.req), left = edge(i == 0), right = edge(i == extras.videos.lastIndex))) { pick(key, name) }
                    }
                }
                }
            }

            if (rowsMade > 3 && series.size > 1) {
                Column(Modifier.onFocusChanged { if (it.hasFocus) section = "Collection" }) {
                Spacer(Modifier.height((12 * s).dp))
                val p = playable
                Row(Modifier.padding(start = (EDGE * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    DsHeading(seriesName.ifBlank { Lang.tr("The whole series") }, s)
                    if (p != null) RawText(collectionCount(p.second), color = LocalTheme.current.ink.copy(alpha = 0.7f), fontSize = (12.5f * s).sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = (8 * s).dp, bottom = (6 * s).dp))
                }
                PrimeRow(state = seriesEntry.state, contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp),
                    horizontalArrangement = Arrangement.spacedBy((9 * s).dp)) {
                    val off = if (p == null) 0 else 1
                    if (p != null) item(key = "play") {
                        PlayCollectionCard(p.second, p.first, s, seriesEntry.of(0).nav(up = above(seriesEntry.req), down = below(seriesEntry.req), left = edge(true))) {
                            val i = p.first.next
                            runCatching { com.glasslauncher.tv.live.VodOpen.play(ctx, p.second.play(i), set) }
                        }
                    }
                    itemsIndexed(series, key = { _, h -> h.key }) { i, h ->
                        val mod = seriesEntry.of(i + off).nav(up = above(seriesEntry.req), down = below(seriesEntry.req), left = edge(i + off == 0), right = edge(i == series.lastIndex))
                        val open = { if (h.key != item.key) onOpen(h) }
                        if (p != null && i < p.first.on.size) CollectionPoster(h, i, p.first, s, mod, open) else SmallPoster(h, s, mod, onClick = open)
                    }
                }
                }
            }

            if (rowsMade > 4 && people.cast.isNotEmpty()) {
                Column(Modifier.onFocusChanged { if (it.hasFocus) section = "Cast" }) {
                Spacer(Modifier.height((12 * s).dp))
                DsHeading("Cast", s, Modifier.padding(start = (EDGE * s).dp))
                // (Round photos: a round outline.)
                PrimeRow(
                    radius = 28f, round = 58f,
                    state = castEntry.state,
                    contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp),
                    horizontalArrangement = Arrangement.spacedBy((6 * s).dp),
                ) {
                    itemsIndexed(people.cast, key = { _, p -> p.id }) { i, p ->
                        PersonCard(p, s, castEntry.of(i).nav(up = above(castEntry.req), down = below(castEntry.req), left = edge(i == 0), right = edge(i == people.cast.lastIndex))) { if (st.personPages) onOpen(com.glasslauncher.tv.data.Browse.personPage(p)) else person = p }
                    }
                }
                }
            }

            if (rowsMade > 5 && theirs.isNotEmpty()) {
                Column(Modifier.onFocusChanged { if (it.hasFocus) section = "More like this" }) {
                Spacer(Modifier.height((12 * s).dp))
                DsHeading(Lang.tr("More with") + " " + person?.name.orEmpty(), s, Modifier.padding(start = (EDGE * s).dp))
                PrimeRow(
                    state = withEntry.state,
                    contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp),
                    horizontalArrangement = Arrangement.spacedBy((9 * s).dp),
                ) {
                    itemsIndexed(theirs, key = { _, h -> h.key }) { i, h ->
                        SmallPoster(h, s, withEntry.of(i).nav(up = above(withEntry.req), down = below(withEntry.req), left = edge(i == 0), right = edge(i == theirs.lastIndex))) { onOpen(h) }
                    }
                }
                }
            }

            if (rowsMade > 6 && more.isNotEmpty()) {
                Column(Modifier.onFocusChanged { if (it.hasFocus) section = "More like this" }) {
                Spacer(Modifier.height((12 * s).dp))
                DsHeading("More like this", s, Modifier.padding(start = (EDGE * s).dp))
                PrimeRow(
                    state = moreEntry.state,
                    contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp),
                    horizontalArrangement = Arrangement.spacedBy((9 * s).dp),
                ) {
                    itemsIndexed(more, key = { _, h -> h.key }) { i, h -> SmallPoster(h, s, moreEntry.of(i).nav(up = above(moreEntry.req), down = if (because != null && rowsMade > 7) becauseEntry.req else FocusRequester.Cancel, left = edge(i == 0), right = edge(i == more.lastIndex))) { onOpen(h) } }
                }
                }
                // Because you watched (the title last watched, when it isn't this one): as Home's row has it.
                if (rowsMade > 7) because?.let { (seen, list) ->
                    Column(Modifier.onFocusChanged { if (it.hasFocus) section = "Because you watched" }) {
                        Spacer(Modifier.height((12 * s).dp))
                        DsHeading(Lang.tr("Because you watched") + " " + seen.name, s, Modifier.padding(start = (EDGE * s).dp))
                        PrimeRow(
                            state = becauseEntry.state,
                            contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp),
                            horizontalArrangement = Arrangement.spacedBy((9 * s).dp),
                        ) {
                            itemsIndexed(list, key = { _, h -> h.key }) { i, h -> SmallPoster(h, s, becauseEntry.of(i).nav(up = moreEntry.req, down = FocusRequester.Cancel, left = edge(i == 0), right = edge(i == list.lastIndex))) { onOpen(h) } }
                        }
                    }
                }
            }
            }
            }
            }
            }
        }
        // One chosen in the details: the title's logo at the top left as above, its own name where Play would be.
        if (pickedBelow && detailsA > 0.001f && uiA < 0.999f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - uiA) * detailsA }
            .background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent), center = androidx.compose.ui.geometry.Offset.Zero, radius = 900f))) {
            Box(Modifier.padding(start = (EDGE * s).dp, top = (26 * s).dp).width((220 * s).dp)) {
                Title(shown, st.titleMode.takeIf { it != "hidden" } ?: "text", st.titleScale * 0.7f, s)
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = (EDGE * s).dp, bottom = (18 * s).dp).width((420 * s).dp), verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
                RawText(pickedName, color = Color.White, fontSize = (12 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Lang.tr("Any button: back to the page"), color = Color.White.copy(alpha = 0.6f), fontSize = (7.5f * s).sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Someone in the cast: their photo, name and role. */
@Composable
private fun PersonCard(p: TitlePeople.Person, s: Float, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    Column(
        modifier.width((92 * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size((58 * s).dp).cardFocus(s, focused, 29f, 1.06f).clip(CircleShape).background(th.surfaceHi), contentAlignment = Alignment.Center) {
            if (p.photo.isNotBlank()) AsyncImage(remember(p.photo) { ImageRequest.Builder(ctx).data(p.photo).size(200, 200).build() }, p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else RawText(p.name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }, color = Text2, fontSize = (14 * s).sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height((5 * s).dp))
        // Two lines: at a readable size a whole name ("Tomokazu Sugita") rarely fits one under the photo.
        CardTitle(p.name, color = th.ink, fontSize = (8.5f * s).sp, fontWeight = FontWeight.SemiBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        CardTitle(p.role.ifBlank { " " }, color = Text2, fontSize = (7.5f * s).sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** The episode and season lists' tallest (dp at scale 1): they scroll inside that. */
private const val EPISODES_H = 250f

/** A list that scrolls inside a window: its top and foot fade where there's more. */
private fun Modifier.fadingEdges(state: androidx.compose.foundation.ScrollState, s: Float): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = 14 * s * density
        if (state.value > 0) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, fade), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        if (state.value < state.maxValue) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - fade, size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

/** The episode list's widest (dp at scale 1): about the width of the page's rows' first cards. */
private const val EPISODES_W = 560f

/**
 * An episode in the list (take B): one line, its number, name and when; selected, it opens out on a white card with its
 * picture (and what's left of it), its date and its story.
 */
@Composable
private fun EpisodeLine(e: TitleDetails.Episode, series: HeroItem, s: Float, now: Long, progress: Float, modifier: Modifier, watched: Boolean = false, onTv: String = "", onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val name = e.name.ifBlank { "Episode ${e.number}" }
    val date = if (e.released > 0) java.text.SimpleDateFormat("d MMM yyyy", Lang.locale()).format(java.util.Date(e.released)) else ""
    val upcoming = e.released > now
    val th = LocalTheme.current
    Box(
        modifier.fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .animateContentSize(androidx.compose.animation.core.tween(220))
            .clip(RoundedCornerShape((Ds.R_ROW * s).dp)).background(if (focused) th.sel else Color.Transparent)
            .padding(horizontal = (10 * s).dp, vertical = (if (focused) 8 else 5).let { (it * s).dp }),
    ) {
        if (!focused) Row(verticalAlignment = Alignment.CenterVertically) {
            RawText("${e.number}", color = Text2, fontSize = (10 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.width((20 * s).dp))
            if (watched) Text("✓", color = Text2, fontSize = (9 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = (5 * s).dp))
            RawText(name, color = if (watched || progress >= 0.99f) Text2 else th.ink, fontSize = (10 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (upcoming) Text(Lang.tr("Out") + " " + java.text.SimpleDateFormat("d MMM", Lang.locale()).format(java.util.Date(e.released)), color = Text2, fontSize = (8 * s).sp)
            else if (onTv.isNotEmpty()) RawText(onTv, color = LocalAccent.current, fontSize = (7.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else if (date.isNotEmpty()) Text(date, color = Text2, fontSize = (8 * s).sp)
        } else Row(horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
            RawText("${e.number}", color = th.selInk, fontSize = (12 * s).sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width((14 * s).dp))
            Box(Modifier.width((150 * s).dp).aspectRatio(16f / 9f).clip(RoundedCornerShape((6 * s).dp)).background(th.surfaceHi), contentAlignment = Alignment.Center) {
                var thumbFailed by remember(e.thumb) { mutableStateOf(false) }
                val pic = e.thumb.takeIf { !thumbFailed }.orEmpty().ifBlank { series.background }
                if (pic.isNotBlank()) AsyncImage(remember(pic) { ImageRequest.Builder(ctx).data(pic).size(480, 270).build() }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    onError = { if (pic == e.thumb) thumbFailed = true })
                Box(Modifier.size((22 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) { PlayGlyph(Modifier.size((8 * s).dp), Ds.Ink) }
                if (progress >= 0f) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height((2.5f * s).dp).background(Color.White.copy(alpha = 0.3f)))
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.coerceIn(0f, 1f)).height((2.5f * s).dp).background(LocalAccent.current))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                RawText(name, color = th.selInk, fontSize = (11.5f * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOf("S${e.season} · E${e.number}", if (upcoming) Lang.tr("Out") + " " + date else date).filter { it.isNotBlank() }
                Text(meta.joinToString("  ·  "), color = th.selInk.copy(alpha = 0.7f), fontSize = (8 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (e.overview.isNotBlank()) RawText(e.overview, color = th.selInk.copy(alpha = 0.88f), fontSize = (8.5f * s).sp, lineHeight = (12 * s).sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * An episode as a still (Settings › Home › Episodes: Stills, as on Apple TV): its picture, how far in, OUT and its date
 * when it's to come; under it its number and name, then its date or when it's on your channels. Selected, it lifts.
 */
@Composable
private fun EpisodeStill(e: TitleDetails.Episode, series: HeroItem, s: Float, now: Long, progress: Float, modifier: Modifier, watched: Boolean = false, onTv: String = "", onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val name = e.name.ifBlank { "Episode ${e.number}" }
    val date = if (e.released > 0) java.text.SimpleDateFormat("d MMM yyyy", Lang.locale()).format(java.util.Date(e.released)) else ""
    val upcoming = e.released > now
    val th = LocalTheme.current
    Column(Modifier.width((176 * s).dp).scrollInside()) {
        Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, Ds.R_ROW, 1.06f).background(th.surfaceHi), contentAlignment = Alignment.Center) {
            // An episode picture that won't load (some add-ons' links don't): the show's own picture instead, not grey.
            var thumbFailed by remember(e.thumb) { mutableStateOf(false) }
            val pic = e.thumb.takeIf { !thumbFailed }.orEmpty().ifBlank { series.background }
            if (pic.isNotBlank()) AsyncImage(remember(pic) { ImageRequest.Builder(ctx).data(pic).size(480, 270).build() }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onError = { if (pic == e.thumb) thumbFailed = true })
            if (focused) Box(Modifier.size((24 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) { PlayGlyph(Modifier.size((8 * s).dp), Ds.Ink) }
            if (watched) Text("✓", color = Color.White, fontSize = (8 * s).sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding((6 * s).dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = (4 * s).dp))
            if (upcoming) Text(Lang.tr("Out") + " " + java.text.SimpleDateFormat("d MMM", Lang.locale()).format(java.util.Date(e.released)), color = Color.White, fontSize = (7 * s).sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding((6 * s).dp).clip(RoundedCornerShape((3 * s).dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = (4 * s).dp, vertical = (1 * s).dp))
            if (progress >= 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height((2.5f * s).dp).background(Color.White.copy(alpha = 0.3f)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.coerceIn(0f, 1f)).height((2.5f * s).dp).background(LocalAccent.current))
            }
        }
        Spacer(Modifier.height((7 * s).dp))
        RawText("${e.number}  ·  $name", color = if (focused) th.ink else if (watched) Text2 else th.ink.copy(alpha = 0.85f), fontSize = (9.5f * s).sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val line = if (onTv.isNotEmpty()) onTv else date
        if (line.isNotEmpty()) RawText(line, color = if (onTv.isNotEmpty()) LocalAccent.current else Text2, fontSize = (7.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // The selected one's story, as on Apple TV, under its name (its two lines' room kept, so the page never moves).
        Box(Modifier.padding(top = (2 * s).dp).height((24 * s).dp)) {
            if (focused) RawText(e.overview, color = Text2, fontSize = (7.5f * s).sp, lineHeight = (11 * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The first screen's parts, from the foot of the screen: the title, the band with the buttons and the story, then the
 * section names. [stacked] (Motion › Apple TV): each stands on the one below, whatever their heights (a long story, large
 * text), so they never cover each other. Otherwise all at the foot, the title held above the band by its own padding.
 * [foot]: the last one's height, which the band falls through when the trailer takes over.
 */
@Composable
private fun FirstScreen(stacked: Boolean, foot: androidx.compose.runtime.MutableIntState, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, Modifier.fillMaxSize()) { parts, c ->
        val placed = parts.map { it.measure(c.copy(minWidth = 0, minHeight = 0)) }
        foot.intValue = if (stacked) placed.drop(2).sumOf { it.height } else 0
        layout(c.maxWidth, c.maxHeight) {
            var bottom = c.maxHeight
            for (i in placed.indices.reversed()) {
                val p = placed[i]
                p.place(if (i >= 2 && !stacked) (c.maxWidth - p.width) / 2 else 0, bottom - p.height)
                if (stacked) bottom -= p.height
            }
        }
    }
}

/** The first screen's lower part: the buttons with the story beside them, or [stacked] (Motion › Apple TV) under them. */
@Composable
private fun Band(stacked: Boolean, s: Float, modifier: Modifier, buttons: @Composable () -> Unit, story: @Composable (Modifier) -> Unit) {
    if (stacked) Column(modifier, verticalArrangement = Arrangement.spacedBy((6 * s).dp)) { buttons(); story(Modifier.width((470 * s).dp)) }
    else Row(modifier, horizontalArrangement = Arrangement.spacedBy((26 * s).dp)) { buttons(); story(Modifier.weight(1f)) }
}

/** The episodes showing at the page's foot: from the one you're on ("S2 E5" in [at]), else the first season's first. Pure. */
internal fun peekEpisodes(seasons: Map<Int, List<TitleDetails.Episode>>, at: String): List<TitleDetails.Episode> {
    val season = Regex("S(\\d+)").find(at)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in seasons } ?: seasons.keys.firstOrNull() ?: return emptyList()
    val number = Regex("E(\\d+)").find(at)?.groupValues?.get(1)?.toIntOrNull()
    val eps = seasons[season].orEmpty()
    return eps.drop(eps.indexOfFirst { it.number == number }.coerceAtLeast(0)).take(6)
}

/** The page's sections in a row (take B), the one in use (or where Down goes) in white. */
@Composable
private fun SectionBar(sections: List<String>, current: String, s: Float, modifier: Modifier) {
    val ink = LocalTheme.current.ink
    Row(modifier, horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
        sections.forEach { n -> Text(n, color = if (n == current) ink else ink.copy(alpha = 0.6f), fontSize = ((if (appleMotion()) 12.5f else 8f) * s).sp, fontWeight = FontWeight.Bold) }
    }
}

/** A small poster (More like this, Search): OK goes to its title page. [place]: its place in a chart. */
@Composable
internal fun SmallPoster(h: HeroItem, s: Float, modifier: Modifier, width: Float = 84f, apple: Boolean = false, place: Int = 0, onFocused: () -> Unit = {}, onClick: () -> Unit) {
    val hold = LocalTitleMenu.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.width((width * s).dp).onTv(h).aspectRatio(2f / 3f)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvPress(onLong = hold?.let { { it(h) } }, onKey = backKey(), onClick = onClick)
            .posterTilt(focused)
            .cardFocus(s, focused, apple = apple)
            .watchedBar(h.key, s),
    ) {
        PosterFace(h, s, corner = PosterArt.cornerOf(width), w = 240)
        PosterRank(place, width, false, s)
        if (isNewOut(h)) Text("NEW", color = Color.White, fontSize = (5.5f * s).sp, fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.TopStart).padding((6 * s).dp).clip(RoundedCornerShape((1.5f * s).dp)).background(LocalAccent.current).padding(horizontal = (3 * s).dp))
    }
}

/** More info: before its trailer plays (ms on the page), and before the page steps aside for it (ms of the trailer untouched). */
internal const val TITLE_TRAILER_AFTER_MS = 4_000L
internal const val TITLE_CINEMATIC_AFTER_MS = 5_000L
/** A title's page makes its details this long after it opens (and once it draws smoothly), or at the first Down. */
internal const val TITLE_DETAILS_AFTER_MS = 900L
/**
 * The details' rows, made one a frame (episodes, where to watch, trailers, collection, cast, theirs, more like this,
 * because you watched: the last two together took this TV 117 ms in one frame).
 */
internal const val TITLE_ROWS = 8

/** A round button with a drawn icon (More info): white when selected; [onFocus] tells which, for its name under the row. */
@Composable
private fun RoundIcon(icon: String, name: String, s: Float, modifier: Modifier, onFocus: (Boolean) -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val fg = if (focused) th.selInk else th.ink
    Box(
        modifier.size((30 * s).dp)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .tvPress(onClick = onClick)
            .graphicsLayer { val k = if (focused) 1.08f else 1f; scaleX = k; scaleY = k }
            .clip(CircleShape).background(if (focused) th.sel else if (th.light) th.surfaceHi else Ds.Glass)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size((12 * s).dp)) {
            val w = size.width; val sw = w * 0.11f
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            fun p(vararg pts: Float) = androidx.compose.ui.graphics.Path().apply { moveTo(pts[0] * w, pts[1] * w); var i = 2; while (i < pts.size) { lineTo(pts[i] * w, pts[i + 1] * w); i += 2 } }
            when (icon) {
                "check" -> drawPath(p(0.12f, 0.52f, 0.4f, 0.8f, 0.9f, 0.22f), fg, style = stroke)
                "plus" -> { drawPath(p(0.5f, 0.1f, 0.5f, 0.9f), fg, style = stroke); drawPath(p(0.1f, 0.5f, 0.9f, 0.5f), fg, style = stroke) }
                "trailer" -> {
                    drawRoundRect(fg, androidx.compose.ui.geometry.Offset(0.04f * w, 0.18f * w), androidx.compose.ui.geometry.Size(0.92f * w, 0.64f * w),
                        androidx.compose.ui.geometry.CornerRadius(0.14f * w), style = stroke)
                    drawPath(p(0.4f, 0.34f, 0.66f, 0.5f, 0.4f, 0.66f).apply { close() }, fg)
                }
                // On demand: a screen on its stand, a play in it.
                "demand" -> {
                    drawRoundRect(fg, androidx.compose.ui.geometry.Offset(0.04f * w, 0.1f * w), androidx.compose.ui.geometry.Size(0.92f * w, 0.62f * w),
                        androidx.compose.ui.geometry.CornerRadius(0.12f * w), style = stroke)
                    drawPath(p(0.42f, 0.26f, 0.66f, 0.41f, 0.42f, 0.56f).apply { close() }, fg)
                    drawPath(p(0.3f, 0.92f, 0.7f, 0.92f), fg, style = stroke)
                }
                "stack" -> { drawRoundRect(fg, androidx.compose.ui.geometry.Offset(0.08f * w, 0.08f * w), androidx.compose.ui.geometry.Size(0.84f * w, 0.84f * w),
                    androidx.compose.ui.geometry.CornerRadius(0.16f * w), style = stroke); drawPath(p(0.5f, 0.3f, 0.5f, 0.7f), fg, style = stroke); drawPath(p(0.3f, 0.5f, 0.7f, 0.5f), fg, style = stroke) }
                "more" -> { drawCircle(fg, w * 0.09f, androidx.compose.ui.geometry.Offset(0.15f * w, 0.5f * w)); drawCircle(fg, w * 0.09f, androidx.compose.ui.geometry.Offset(0.5f * w, 0.5f * w)); drawCircle(fg, w * 0.09f, androidx.compose.ui.geometry.Offset(0.85f * w, 0.5f * w)) }
                else -> { drawCircle(fg, 0.43f * w, style = stroke); drawPath(p(0.2f, 0.2f, 0.8f, 0.8f), fg, style = stroke) }
            }
        }
    }
}

/** More info's Play (or the app it plays in): a white pill beside the round buttons, a little larger when selected. */
@Composable
private fun BigPlay(label: String, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    Row(
        modifier.height((30 * s).dp)
            .onFocusChanged { focused = it.isFocused }
            .tvPress(onClick = onClick)
            .graphicsLayer { val k = if (focused) 1.04f else 1f; scaleX = k; scaleY = k }
            .clip(RoundedCornerShape(50)).background(if (focused) th.sel else th.sel.copy(alpha = 0.85f)),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayGlyph(Modifier.size((9 * s).dp), th.selInk)
        Spacer(Modifier.width((7 * s).dp))
        Text(label, color = th.selInk, fontSize = (11.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}


/** Scrolls only when the selection would be cut off, keeping [before] px clear before it and [after] px after it. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class KeepInView(private val before: Float, private val after: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        offset - before < 0f -> offset - before
        offset + size + after > containerSize -> minOf(offset + size + after - containerSize, offset - before)
        else -> 0f
    }
}

/** Scrolls so the selection sits [at] px in from the start (the top of the rows, the left of a row), as far as the list goes. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class PinAt(private val at: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - at
}

/** A video in Trailers & more: its YouTube picture, its name under it; OK plays it full screen. */
@Composable
private fun VideoCard(name: String, key: String, s: Float, loading: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width((150 * s).dp).scrollInside(), verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
        Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused).background(LocalTheme.current.surfaceHi), contentAlignment = Alignment.Center) {
            AsyncImage("https://img.youtube.com/vi/$key/hqdefault.jpg", name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.size((20 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) { PlayGlyph(Modifier.size((7 * s).dp), Ds.Ink) }
            // Pressed, until it plays: a light going round its play.
            if (loading) {
                val turn = androidx.compose.animation.core.rememberInfiniteTransition(label = "trailer").animateFloat(0f, 360f,
                    androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "turn")
                androidx.compose.foundation.Canvas(Modifier.size((27 * s).dp).graphicsLayer { rotationZ = turn.value }) {
                    drawArc(Color.White, -90f, 100f, false, style = androidx.compose.ui.graphics.drawscope.Stroke((1.8f * s).dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
            }
        }
        RawText(name, color = if (focused) LocalTheme.current.ink else Text2, fontSize = (7.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The airing on your channels that is this episode (by its number in the guide's words, else its title); null if none. Pure. */
internal fun airingOf(e: TitleDetails.Episode, airings: List<LiveHome.Airing>): LiveHome.Airing? {
    val name = e.name.trim().lowercase()
    return airings.firstOrNull { a ->
        val sub = a.sub.ifBlank { a.episode }.lowercase()
        val words = sub + " " + a.title.lowercase()
        val m = Regex("""s(\d{1,2})\s*[·.]?\s*e(\d{1,4})""").find(words)
        if (m != null) m.groupValues[1].toInt() == e.season && m.groupValues[2].toInt() == e.number
        else name.length >= 4 && sub.contains(name)
    }
}

/** The title page's shades (position 0..1, opacity): along the left, and the band along the bottom. */
private val TITLE_SHADE_LEFT = listOf(0f to 0.7f, 0.35f to 0.2f, 0.6f to 0f, 1f to 0f)
private val TITLE_SHADE_BOTTOM = listOf(0f to 0f, 0.3f to 0f, 0.6f to 0.72f, 1f to 1f)

/**
 * The title page's picture at the screen's size, cropped to fill it as on the page, with its shades painted in [bg]
 * (the page's colour): one solid picture to draw. Background thread.
 */
private fun bakeTitlePicture(src: android.graphics.Bitmap, w: Int, h: Int, bg: Color): androidx.compose.ui.graphics.ImageBitmap {
    val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(out)
    val sc = maxOf(w / src.width.toFloat(), h / src.height.toFloat())
    val m = android.graphics.Matrix().apply { setScale(sc, sc); postTranslate((w - src.width * sc) / 2f, (h - src.height * sc) / 2f) }
    c.drawBitmap(src, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    val argb = bg.toArgb()
    fun shade(stops: List<Pair<Float, Float>>, horizontal: Boolean) {
        val p = android.graphics.Paint(android.graphics.Paint.DITHER_FLAG)
        val colors = stops.map { (argb and 0x00FFFFFF) or ((it.second.coerceIn(0f, 1f) * 255).toInt() shl 24) }.toIntArray()
        p.shader = android.graphics.LinearGradient(0f, 0f, if (horizontal) w.toFloat() else 0f, if (horizontal) 0f else h.toFloat(),
            colors, stops.map { it.first }.toFloatArray(), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }
    shade(TITLE_SHADE_LEFT, true)
    shade(TITLE_SHADE_BOTTOM, false)
    out.prepareToDraw()
    return out.asImageBitmap()
}
