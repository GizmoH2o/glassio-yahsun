package com.glasslauncher.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.Changelog
import com.glasslauncher.tv.data.HeroItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a new feature is found: what its button opens. */
enum class NewsTo { NOWHERE, TABS, PHONE, ALERTS, SPORT, BUFFER, MY_LIST, POSTERS, LANDING, HOME, PRESETS, COLLECTIONS, LIVE_LOOKS, SETUPS, LIVE_PLAYER }

/** A new feature, told on a page of its own. [short]: its card's name. Without [button], only Close. */
internal class News(val title: String, val short: String, val text: String, val button: String = "", val to: NewsTo = NewsTo.NOWHERE)

/** What's new: open, and for which version. */
object WhatsNew {
    internal val now = mutableStateOf<String?>(null)
    /** Opened from Settings: Close goes back there. */
    internal var fromSettings = false
    val up: Boolean get() = now.value != null

    fun open(version: String = "", settings: Boolean = false) { fromSettings = settings; now.value = version }

    /** The features told one by one, by version. A version without any here is told from its changelog's headings. */
    internal val TOLD: Map<String, List<News>> = mapOf(
        "6.8.0" to listOf(
            News("Live TV, in 24 looks", "Live TV looks", "See each one on your own channels, guide and player, before you choose. Or make your own.", "Choose a look", NewsTo.LIVE_LOOKS),
            News("Ready for the match", "Setups", "One press sets Live TV for match day, film night or channel hopping. One more puts it all back.", "See the setups", NewsTo.SETUPS),
            News("A calmer player", "Live TV player", "One timeline with what's on and what's next. Go back to any moment while the TV plays on.", "See the settings", NewsTo.LIVE_PLAYER),
        ),
        "6.7.0" to listOf(
            News("Home, with your apps at hand", "Home", "Your apps sit in a dock under the picture. Rest on one to see what you were watching in it.", "Choose what comes first", NewsTo.HOME),
            News("A whole new look at once", "Presets", "Twelve looks, each shown on your own Home first. Save your own, or let them change with the time of day.", "See the presets", NewsTo.PRESETS),
            News("The next film, by itself", "Play collections", "A film series or your own collection plays on in order. Collection in the player picks another.", "See the setting", NewsTo.COLLECTIONS),
        ),
        "6.6.0" to listOf(
            News("Posters that say more", "Posters", "The film's own lettering, where it streams, its age rating and score. Charts carry their numbers.", "Choose your posters", NewsTo.POSTERS),
            News("Ready before you are", "Landing page", "Glassio checks that everything works as it starts, and tells you only when something needs you.", "See the setting", NewsTo.LANDING),
        ),
        "6.5.0" to listOf(
            News("One bar for every page", "Tabs", "Rest on a tab to see what you would carry on with there. Down, then OK, plays it.", "Try the tabs", NewsTo.TABS),
            News("Your phone knows what's on", "Phone remote", "The film's timeline, the channel's buttons, a keyboard when the TV asks for words.", "Show the code", NewsTo.PHONE),
            News("Alerts that stay out of the way", "Alerts", "One small card over anything. What you missed waits behind the bell.", "Choose your alerts", NewsTo.ALERTS),
            News("The match on one line", "Moments", "Every goal and red card from kick-off. Play all moments goes through them in turn.", "Open Sport", NewsTo.SPORT),
            News("Faster channel changes", "Fast channels", "Buffer has a Small size now, for going through the channels quickly.", "Choose a size", NewsTo.BUFFER),
            News("My List wears its own logos", "My List", "Series cards carry the show's own lettering in place of plain text.", "Open My List", NewsTo.MY_LIST),
        ),
    )

    /** The pages for [v]: the ones written for it, else its headings with their first points. Pure. */
    internal fun pages(v: Changelog.Version): List<News> = TOLD[v.name] ?: v.groups.filter { it.title.isNotBlank() && !fixes(it) && it.title != "Removed" }
        .take(6).map { News(it.title, it.title, it.points.first()) }

    internal fun fixes(g: Changelog.Group) = g.title.startsWith("Fixed", true)

    /** "6.5.0" as people say it: "6.5". Pure. */
    internal fun said(version: String) = if (version.count { it == '.' } == 2) version.removeSuffix(".0") else version

    /** [groups] in two columns of about the same length, in their order. Pure. */
    internal fun columns(groups: List<Changelog.Group>): Pair<List<Changelog.Group>, List<Changelog.Group>> {
        fun size(g: Changelog.Group) = 3 + g.points.sumOf { 1 + it.length / 44 }
        if (groups.size < 2) return groups to emptyList()
        val cut = (1 until groups.size).minBy { c -> maxOf(groups.take(c).sumOf(::size), groups.drop(c).sumOf(::size)) }
        return groups.take(cut) to groups.drop(cut)
    }
}

/** Titles with a wide picture: the catalogs', else what's trending, else your own (HeroPicks.own). */
@Composable
internal fun yourPictures(app: GlassApp): List<HeroItem> {
    val items by app.catalogs.items.collectAsState()
    val recs by app.recs.rows.collectAsState()
    val going by app.cw.items.collectAsState()
    val films by app.shelf.movies.collectAsState()
    val series by app.shelf.series.collectAsState()
    val now = remember(items.isEmpty(), recs.trending.isEmpty(), going.isEmpty(), films.isEmpty(), series.isEmpty()) {
        items.ifEmpty { recs.trending }.ifEmpty { com.glasslauncher.tv.data.HeroPicks.own(going, films.map(app.shelf::filled), series.map(app.shelf::filled)) }
            .filter { it.background.isNotBlank() }.take(24)
    }
    return now
}

private val GROUND = Color(0xFF080C0F)
private val INK = Color(0xFFF5F5F7)
private val DARK = Color(0xFF14181B)
private val PLATE = Color(0xEB181E21)

/** The page after an update: one feature at a time over a picture from your catalogs, the others as cards at the foot. */
@Composable
internal fun WhatsNewPage(app: GlassApp, asked: String, s: Float, onGo: (NewsTo) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val versions by produceState<List<Changelog.Version>?>(null) { value = withContext(Dispatchers.IO) { Changelog.versions(ctx, asked.ifBlank { app.updater.current }) } }
    val all = versions ?: return
    val v = all.firstOrNull() ?: return LaunchedEffect(Unit) { onClose() }
    // (Its own pages are told even before its changelog is written.)
    val name = if (asked in WhatsNew.TOLD) asked else v.name
    val pages = remember(name) { WhatsNew.TOLD[name] ?: WhatsNew.pages(v) }
    val arts = yourPictures(app)
    var at by remember { mutableIntStateOf(0) }
    // A release of fixes alone has nothing to show one by one: its list at once.
    var list by remember { mutableStateOf(pages.isEmpty()) }
    val primary = remember { FocusRequester() }
    val cards = remember(pages.size) { List(pages.size + 1) { FocusRequester() } }
    var fromCard by remember { mutableStateOf(false) }
    LaunchedEffect(list) { if (!list) { delay(80); runCatching { (if (fromCard) cards.last() else primary).requestFocus() } } }
    androidx.activity.compose.BackHandler { if (list && pages.isNotEmpty()) list = false else onClose() }
    CompositionLocalProvider(LocalTheme provides homeTheme()) {
        Box(Modifier.fillMaxSize().background(GROUND).focusGroup()) {
            if (list) { AllChanges(all, s); return@Box }
            val ms = if (LocalReduceMotion.current) Motion.PLAIN_MS else 380
            fun art(i: Int): HeroItem? = if (arts.isEmpty()) null else arts[i.mod(arts.size)]
            Crossfade(at, animationSpec = tween(ms), label = "news") { i ->
                val n = pages[i]
                Box(Modifier.fillMaxSize()) {
                    art(i)?.let { AsyncImage(sized(it.background, "w1280"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to GROUND.copy(alpha = 0.94f), 0.48f to GROUND.copy(alpha = 0.78f), 1f to GROUND.copy(alpha = 0.46f))))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.52f to Color.Transparent, 0.96f to GROUND)))
                    Column(Modifier.padding(start = (48 * s).dp, top = (84 * s).dp).width((410 * s).dp)) {
                        Text("New in ${WhatsNew.said(name)}", color = INK, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height((8 * s).dp))
                        Text(n.title, color = INK, fontSize = (42 * s).sp, lineHeight = (45 * s).sp, letterSpacing = (-1.2f * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height((12 * s).dp))
                        Text(n.text, color = INK.copy(alpha = 0.88f), fontSize = (14.5f * s).sp, lineHeight = (21 * s).sp, fontWeight = FontWeight.Medium, maxLines = 4, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width((370 * s).dp))
                    }
                    Box(Modifier.align(Alignment.TopEnd).padding(end = (60 * s).dp, top = (40 * s).dp).width((390 * s).dp).height((360 * s).dp), contentAlignment = Alignment.Center) { NewsPicture(app, n.to, arts, s) }
                }
            }
            val n = pages[at]
            Row(Modifier.padding(start = (48 * s).dp, top = (346 * s).dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                val down = Modifier.focusProperties { down = cards[at] }
                if (n.button.isNotEmpty()) DsButton(n.button, s * 1.12f, down.focusRequester(primary), primary = true) { onGo(n.to) }
                DsButton("Close", s * 1.12f, if (n.button.isEmpty()) down.focusRequester(primary) else down, onClick = onClose)
            }
            Row(Modifier.padding(start = (48 * s).dp, top = (428 * s).dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                pages.forEachIndexed { i, p ->
                    NewsCard(s, i == at, Modifier.focusRequester(cards[i]).focusProperties { up = primary }, onFocus = { at = i }, onClick = { runCatching { primary.requestFocus() } }) {
                        art(i)?.let { AsyncImage(sized(it.background, "w300"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.2f to Color.Transparent, 0.95f to GROUND.copy(alpha = 0.94f))))
                        Text(p.short, color = INK, fontSize = (12 * s).sp, lineHeight = (14 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = (9 * s).dp, vertical = (8 * s).dp))
                    }
                }
                val fixes = v.groups.takeIf { name == v.name }.orEmpty().filter(WhatsNew::fixes).sumOf { it.points.size }
                NewsCard(s, false, Modifier.focusRequester(cards.last()).focusProperties { up = primary }, onFocus = {}, onClick = { fromCard = true; list = true }) {
                    Column(Modifier.fillMaxSize().background(INK.copy(alpha = 0.16f)).padding(horizontal = (9 * s).dp, vertical = (8 * s).dp), verticalArrangement = Arrangement.Bottom) {
                        Text("All changes", color = INK, fontSize = (12 * s).sp, lineHeight = (15 * s).sp, fontWeight = FontWeight.Bold)
                        if (fixes > 0) Text(if (fixes == 1) "and 1 fix" else "and $fixes fixes", color = INK, fontSize = (11 * s).sp, lineHeight = (14 * s).sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun NewsCard(s: Float, on: Boolean, modifier: Modifier, onFocus: () -> Unit, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val k = liftOf(focused, 1.07f)
    val shape = RoundedCornerShape((13 * s).dp)
    Box(modifier.graphicsLayer { scaleX = k; scaleY = k }.onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }.tvPress(onClick = onClick)
        .width((115 * s).dp).height((75 * s).dp).clip(shape).background(Color(0xFF1C2327))
        .then(if (focused) Modifier.border((2.4f * s).dp, INK, shape) else if (on) Modifier.border((1.2f * s).dp, INK.copy(alpha = 0.55f), shape) else Modifier), content = content)
}

/** Every change: the versions at the left, the one selected in two columns. Right goes into it, to read on. */
@Composable
private fun AllChanges(all: List<Changelog.Version>, s: Float) {
    var at by remember { mutableIntStateOf(0) }
    val v = all[at]
    val scroll = remember(at) { androidx.compose.foundation.ScrollState(0) }
    val scope = rememberCoroutineScope()
    val reqs = remember { List(all.size) { FocusRequester() } }
    val pane = remember { FocusRequester() }
    var reading by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(80); runCatching { reqs[at].requestFocus() } }
    Text("Everything in ${v.name}", color = INK, fontSize = (30 * s).sp, letterSpacing = (-0.8f * s).sp, fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(start = (48 * s).dp, top = (38 * s).dp))
    LazyColumn(Modifier.padding(start = (34 * s).dp, top = (92 * s).dp).width((165 * s).dp).fillMaxHeight().focusGroup(), contentPadding = PaddingValues(top = (6 * s).dp, bottom = (30 * s).dp),
        verticalArrangement = Arrangement.spacedBy((5 * s).dp)) {
        itemsIndexed(all, key = { _, x -> x.name }) { i, x ->
            var focused by remember { mutableStateOf(false) }
            val fill = if (focused) INK else if (i == at) INK.copy(alpha = 0.18f) else Color.Transparent
            val ink = if (focused) DARK else INK
            Column(Modifier.fillMaxWidth().focusRequester(reqs[i]).focusProperties { right = pane }.onFocusChanged { focused = it.isFocused; if (it.isFocused) at = i }
                .tvPress(onClick = { runCatching { pane.requestFocus() } }).clip(RoundedCornerShape((13 * s).dp)).background(fill).padding(horizontal = (14 * s).dp, vertical = (7 * s).dp)) {
                RawText(x.name, color = ink, fontSize = (15 * s).sp, lineHeight = (18 * s).sp, fontWeight = FontWeight.Bold)
                RawText(if (i == 0) Lang.tr("On this TV") else dayOf(x.day), color = ink.copy(alpha = 0.78f), fontSize = (11 * s).sp, lineHeight = (14 * s).sp, fontWeight = FontWeight.Medium)
            }
        }
    }
    val (one, two) = remember(at) { WhatsNew.columns(v.groups) }
    Box(Modifier.padding(start = (232 * s).dp, top = (92 * s).dp, end = (36 * s).dp, bottom = (24 * s).dp).fillMaxSize()
        .focusRequester(pane).focusProperties { left = reqs[at]; right = FocusRequester.Cancel }
        .onFocusChanged { reading = it.isFocused }
        .onPreviewKeyEvent { ev ->
            val by = when (ev.key) { Key.DirectionDown -> 150f; Key.DirectionUp -> -150f; else -> 0f }
            if (by != 0f && ev.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(by * s * 2) }
            by != 0f
        }.focusable().clip(RoundedCornerShape((18 * s).dp)).background(if (reading) INK.copy(alpha = 0.07f) else Color.Transparent)) {
        Row(Modifier.fillMaxSize().verticalScroll(scroll, enabled = false).padding(horizontal = (18 * s).dp, vertical = (12 * s).dp), horizontalArrangement = Arrangement.spacedBy((30 * s).dp)) {
            Column(Modifier.weight(1f)) { Groups(one, s) }
            Column(Modifier.weight(1f)) { Groups(two, s) }
        }
        // More under it: the foot fades out.
        if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((44 * s).dp).background(Brush.verticalGradient(listOf(Color.Transparent, GROUND))))
    }
}

@Composable
private fun ColumnScope.Groups(groups: List<Changelog.Group>, s: Float) {
    for (g in groups) {
        if (g.title.isNotBlank()) Text(g.title, color = INK, fontSize = (17 * s).sp, lineHeight = (21 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = (7 * s).dp))
        for (p in g.points) Text(p, color = INK.copy(alpha = 0.84f), fontSize = (12.5f * s).sp, lineHeight = (17 * s).sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = (7 * s).dp))
        Spacer(Modifier.height((16 * s).dp))
    }
}

/** "2026-12-28" as a day: "28 December". */
private fun dayOf(day: String): String = runCatching {
    val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).parse(day)!!
    java.text.SimpleDateFormat("d MMMM", Lang.locale()).format(d)
}.getOrDefault(day)

// ───────────────────────────── the pictures ─────────────────────────────

/** A feature shown rather than told, with pictures from your own catalogs. */
@Composable
private fun NewsPicture(app: GlassApp, of: NewsTo, arts: List<HeroItem>, s: Float) {
    @Composable fun pic(i: Int, modifier: Modifier) = Box(modifier.background(Color(0xFF2A343A))) {
        arts.getOrNull(i.mod(maxOf(arts.size, 1)))?.let { AsyncImage(sized(it.background, "w780"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
    @Composable fun word(t: String, size: Float, weight: FontWeight = FontWeight.SemiBold, color: Color = INK) = Text(t, color = color, fontSize = (size * s).sp, lineHeight = (size * 1.25f * s).sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)
    when (of) {
        NewsTo.TABS -> Column(Modifier.width((330 * s).dp).clip(RoundedCornerShape((19 * s).dp)).background(PLATE).padding((6 * s).dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("Home", "Live TV", "My List", "Sport").forEach { t ->
                    val on = t == "Live TV"
                    Box(Modifier.weight(1f).height((28 * s).dp).clip(RoundedCornerShape(50)).background(if (on) INK else Color.Transparent), contentAlignment = Alignment.Center) { word(t, 11.5f, color = if (on) DARK else INK) }
                }
            }
            Row(Modifier.padding(top = (7 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                pic(1, Modifier.width((118 * s).dp).aspectRatio(16 / 9f).clip(RoundedCornerShape((12 * s).dp)))
                Column(verticalArrangement = Arrangement.spacedBy((3 * s).dp)) { word("Last channel", 11f, FontWeight.Medium, INK.copy(alpha = 0.8f)); word("Evening news", 13.5f); word("22 min left", 11f, FontWeight.Medium, INK.copy(alpha = 0.8f)) }
            }
        }
        NewsTo.PHONE -> Box(Modifier.width((160 * s).dp).height((310 * s).dp).clip(RoundedCornerShape((27 * s).dp)).background(Color(0xFF2A3237)).padding((5 * s).dp).clip(RoundedCornerShape((23 * s).dp)).background(Color(0xFF0D1215))) {
            pic(1, Modifier.fillMaxWidth().height((125 * s).dp))
            Box(Modifier.fillMaxWidth().height((126 * s).dp).background(Brush.verticalGradient(0.2f to Color.Transparent, 1f to Color(0xFF0D1215))))
            Column(Modifier.fillMaxSize().padding(horizontal = (13 * s).dp).padding(top = (112 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                RawText(arts.getOrNull(1)?.name ?: "Glassio", color = INK, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.padding(top = (12 * s).dp).fillMaxWidth().height((3 * s).dp).clip(CircleShape).background(INK.copy(alpha = 0.25f))) { Box(Modifier.fillMaxWidth(0.42f).fillMaxHeight().background(INK)) }
                Row(Modifier.padding(top = (14 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                    listOf("−10", "", "+10").forEach { t ->
                        val big = t.isEmpty()
                        Box(Modifier.size(((if (big) 44 else 32) * s).dp).clip(CircleShape).background(if (big) INK else Color(0xFF242D32)), contentAlignment = Alignment.Center) {
                            if (big) Canvas(Modifier.size((14 * s).dp)) { drawRect(DARK, Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width * 0.34f, size.height)); drawRect(DARK, Offset(size.width * 0.66f, 0f), androidx.compose.ui.geometry.Size(size.width * 0.34f, size.height)) }
                            else RawText(t, color = INK, fontSize = (10 * s).sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Box(Modifier.padding(top = (15 * s).dp).size((74 * s).dp).clip(CircleShape).background(Color(0xFF1B2327)), contentAlignment = Alignment.Center) { Box(Modifier.size((30 * s).dp).clip(CircleShape).background(Color(0xFF313C42))) }
            }
        }
        NewsTo.ALERTS -> Row(Modifier.width((330 * s).dp).clip(RoundedCornerShape((18 * s).dp)).background(PLATE).padding((11 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
            pic(2, Modifier.width((110 * s).dp).height((70 * s).dp).clip(RoundedCornerShape((11 * s).dp)))
            Column(verticalArrangement = Arrangement.spacedBy((3 * s).dp)) { word("New episode", 11.5f, FontWeight.Medium, INK.copy(alpha = 0.8f)); RawText(arts.getOrNull(2)?.name ?: "Glassio", color = INK, fontSize = (15 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); word("Home opens it", 11.5f, FontWeight.Medium, INK.copy(alpha = 0.8f)) }
        }
        NewsTo.SPORT -> Column(Modifier.width((380 * s).dp).clip(RoundedCornerShape((18 * s).dp)).background(PLATE).padding(horizontal = (22 * s).dp).padding(top = (17 * s).dp, bottom = (30 * s).dp)) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) { RawText("Harbour City 2 – 1 Northgate", color = INK, fontSize = (16 * s).sp, fontWeight = FontWeight.Bold); RawText("64’", color = INK, fontSize = (16 * s).sp, fontWeight = FontWeight.Bold) }
            Box(Modifier.padding(top = (30 * s).dp).fillMaxWidth().height((36 * s).dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height((4 * s).dp).clip(CircleShape).background(INK.copy(alpha = 0.25f))) { Box(Modifier.fillMaxWidth(0.7f).fillMaxHeight().background(INK)) }
                listOf(Triple(0.13f, "HC", 0xFF1F5FA8), Triple(0.38f, "NG", 0xFFB3400F), Triple(0.62f, "HC", 0xFF1F5FA8)).forEach { (x, t, c) ->
                    Box(Modifier.offset(x = (336 * x * s).dp - (18 * s).dp).size((36 * s).dp).clip(CircleShape).background(Color(c)).border((2.4f * s).dp, GROUND, CircleShape), contentAlignment = Alignment.Center) { RawText(t, color = Color.White, fontSize = (12 * s).sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
        NewsTo.BUFFER -> Column(Modifier.width((310 * s).dp), verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
            listOf("Small" to "Channels open fastest", "Normal" to "Right for most", "Large" to "For slow internet").forEachIndexed { i, (t, about) ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape((13 * s).dp)).background(if (i == 0) INK else PLATE).padding(horizontal = (16 * s).dp, vertical = (9 * s).dp)) {
                    word(t, 15f, FontWeight.Bold, if (i == 0) DARK else INK); word(about, 11.5f, FontWeight.Medium, (if (i == 0) DARK else INK).copy(alpha = 0.8f))
                }
            }
        }
        NewsTo.MY_LIST -> Column(verticalArrangement = Arrangement.spacedBy((13 * s).dp)) {
            NewsPoster(arts.getOrNull(0), 281f, true, 0, s)
            Row(horizontalArrangement = Arrangement.spacedBy((13 * s).dp)) { NewsPoster(arts.getOrNull(1), 134f, true, 0, s); NewsPoster(arts.getOrNull(2), 134f, true, 0, s) }
        }
        NewsTo.POSTERS -> Row(horizontalArrangement = Arrangement.spacedBy((13 * s).dp)) { repeat(3) { NewsPoster(arts.getOrNull(it), 121f, false, it + 1, s) } }
        NewsTo.LANDING -> Column(Modifier.width((320 * s).dp), verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
            CheckRow(Check.HOME.title, "Opens Glassio", Stand.FINE, false, s, null)
            CheckRow(Check.LIVE.title, "Your provider says the subscription ended", Stand.MISSING, true, s, null)
            CheckRow(Check.GLASSIO.title, "Up to date", Stand.FINE, false, s, null)
        }
        NewsTo.HOME, NewsTo.PRESETS -> {
            val seen = rememberHomeSeen(app)
            val plain = remember { Presets.then(app.settings, null) }
            // The looks furthest apart: the dock, rows of cards, white plates, posters.
            @Composable fun look(id: String, w: Float, small: Boolean) = Presets.ALL.indexOfFirst { it.name == id }.takeIf { it >= 0 }?.let { i ->
                Box(Modifier.width((w * s).dp).aspectRatio(16 / 9f).clip(RoundedCornerShape((w / 26f * s).dp))) { HomeLook(app, plain + Presets.ALL[i].values(), seen, picOf(seen, i), s, small) }
            }
            if (of == NewsTo.HOME) look("Apple TV look", 390f, false)
            else Column(verticalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                for (two in listOf("Midnight" to "Daylight", "Poster wall" to "Neon")) Row(horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) { look(two.first, 189f, true); look(two.second, 189f, true) }
            }
        }
        NewsTo.COLLECTIONS -> Row(horizontalArrangement = Arrangement.spacedBy((13 * s).dp)) { repeat(3) { NewsPoster(arts.getOrNull(it + 3) ?: arts.getOrNull(it), 121f, false, it + 1, s) } }
        // Four looks: the page, the rows, what's selected and how round it is.
        NewsTo.LIVE_LOOKS -> Column(verticalArrangement = Arrangement.spacedBy((12 * s).dp)) {
            for (two in listOf(listOf(0xFF1E2D55, 0xFF3A4668, 0xFFFFFFFF, 8), listOf(0xFFF3EEE3, 0xFFDDD5C4, 0xFF1C1A17, 0), listOf(0xFF0B3B24, 0xFF1F5A3B, 0xFFD6FF3A, 3), listOf(0xFF2A1A6E, 0xFF45388C, 0xFFFFD54A, 11)).chunked(2))
                Row(horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                    for (l in two) Column(Modifier.width((189 * s).dp).aspectRatio(16 / 9f).clip(RoundedCornerShape((10 * s).dp)).background(Color(l[0].toLong())).padding((12 * s).dp), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        for ((n, w) in listOf(0.6f, 0.35f, 0.5f, 0.7f).withIndex()) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                            val round = RoundedCornerShape((l[3].toInt() * s).dp)
                            Box(Modifier.weight(w).fillMaxHeight().clip(round).background(Color(l[1].toLong())))
                            Box(Modifier.weight(1f - w).fillMaxHeight().clip(round).background(Color(l[if (n == 1) 2 else 1].toLong())))
                        }
                    }
                }
        }
        NewsTo.SETUPS -> Column(Modifier.width((310 * s).dp), verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
            listOf("Match day" to "Scores up front, and a way back to every goal.", "Film night" to "The picture, and almost nothing over it.", "Easy to read" to "The largest words, the strongest contrast.").forEachIndexed { i, (t, about) ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape((13 * s).dp)).background(if (i == 0) INK else PLATE).padding(horizontal = (16 * s).dp, vertical = (9 * s).dp)) {
                    word(t, 15f, FontWeight.Bold, if (i == 0) DARK else INK); word(about, 11.5f, FontWeight.Medium, (if (i == 0) DARK else INK).copy(alpha = 0.8f))
                }
            }
        }
        NewsTo.LIVE_PLAYER -> Box(Modifier.width((390 * s).dp).aspectRatio(16 / 9f).clip(RoundedCornerShape((15 * s).dp))) {
            pic(0, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.92f))))
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding((18 * s).dp), verticalArrangement = Arrangement.spacedBy((9 * s).dp)) {
                arts.getOrNull(0)?.let { RawText(it.name, color = INK, fontSize = (17 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Row(horizontalArrangement = Arrangement.spacedBy((3 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(0.5f).height((3 * s).dp).background(INK))
                    Box(Modifier.clip(CircleShape).background(Color(0xFFE5222F)).padding(horizontal = (7 * s).dp, vertical = (2 * s).dp)) { word("LIVE", 8f, FontWeight.Bold, Color.White) }
                    Box(Modifier.weight(0.2f).height((3 * s).dp).background(INK.copy(alpha = 0.3f)))
                    Box(Modifier.weight(0.25f).height((3 * s).dp).background(INK.copy(alpha = 0.3f)))
                }
                Row(horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    listOf("Pause", "Record", "Captions and sound").forEachIndexed { i, t -> Box(Modifier.clip(CircleShape).background(if (i == 0) INK else PLATE).padding(horizontal = (11 * s).dp, vertical = (5 * s).dp)) { word(t, 10f, FontWeight.SemiBold, if (i == 0) DARK else INK) } }
                }
            }
        }
        NewsTo.NOWHERE -> Row(horizontalArrangement = Arrangement.spacedBy((13 * s).dp)) { repeat(2) { NewsPoster(arts.getOrNull(it), 150f, false, 0, s) } }
    }
}

/** A title's poster, as on Home (it doesn't take the selection). */
@Composable
private fun NewsPoster(h: HeroItem?, w: Float, wide: Boolean, place: Int, s: Float) {
    if (h == null) return
    val art = rememberPoster(h, if (wide) PosterShape.WIDE else PosterShape.TALL, PosterArt.cornerOf(w))
    Box(Modifier.width((w * s).dp).aspectRatio(if (wide) 16 / 9f else 2 / 3f).clip(RoundedCornerShape((10 * s).dp)).background(Color(0xFF24282E))) {
        if (art != null) androidx.compose.foundation.Image(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        PosterRank(place, w, wide, s)
    }
}
