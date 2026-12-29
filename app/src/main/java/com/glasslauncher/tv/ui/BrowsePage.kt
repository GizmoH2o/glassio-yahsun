package com.glasslauncher.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import com.glasslauncher.tv.data.Browse
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.HeroPicks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The title last selected on each genre or person page, so Back from a title's page comes back to it. */
private object BrowseMemory { val last = HashMap<String, String>() }

/**
 * A genre's page or a person's (mockups 30, 31), on the title pages' stack: what [page] is says which. Rows of posters
 * (OK opens a title over it); Back closes it.
 */
@Composable
fun BrowsePage(app: GlassApp, page: HeroItem, s: Float, onClose: () -> Unit, onOpen: (HeroItem) -> Unit) {
    BackHandler { onClose() }
    val kids = app.settings.kidsMode
    val saved by app.library.saved.collectAsState()
    val watch by app.library.watchlist.collectAsState()
    val nuvio by app.library.nuvioList.collectAsState()
    val stremio by app.library.stremioList.collectAsState()
    val cw by app.cw.items.collectAsState()
    val mine = remember(saved, watch, nuvio, stremio, cw) { (cw + saved + watch + nuvio + stremio).distinctBy { it.key }.let { l -> if (kids) l.filter { HeroPicks.isKids(it) } else l } }
    val focusFirst = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    val memo = BrowseMemory.last
    var holds by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().themeGround().onFocusChanged { holds = it.hasFocus }) {
        if (page.type == Browse.GENRE) GenreBody(app, page.name, s, kids, mine, focusFirst, back, memo, onOpen)
        else PersonBody(app, page, s, kids, mine, focusFirst, back, memo, onOpen)
    }
    // The rows come in from the internet: until one's there to take it, keep asking (the remembered title, else the first).
    LaunchedEffect(page.key) {
        delay(160)
        repeat(80) {
            if (holds) return@LaunchedEffect
            if (memo[page.key] == null || runCatching { back.requestFocus() }.isFailure) runCatching { focusFirst.requestFocus() }
            delay(250)
        }
    }
}

/** A row of posters with its heading; the remembered one takes [back], the first [first] when asked. */
@Composable
private fun PosterRow(title: String, list: List<HeroItem>, s: Float, pageKey: String, memo: HashMap<String, String>, back: FocusRequester, first: FocusRequester?, ranked: Boolean = false, onOpen: (HeroItem) -> Unit) {
    if (list.isEmpty()) return
    Spacer(Modifier.height((12 * s).dp))
    DsHeading(title, s, Modifier.padding(start = (EDGE * s).dp))
    PrimeRow(contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp), horizontalArrangement = Arrangement.spacedBy((9 * s).dp)) {
        itemsIndexed(list, key = { _, h -> h.key }) { i, h ->
            val m = when {
                memo[pageKey] == h.key -> Modifier.focusRequester(back)
                i == 0 && first != null -> Modifier.focusRequester(first)
                else -> Modifier
            }
            SmallPoster(h, s, m.nav(left = edge(i == 0), right = edge(i == list.lastIndex)), place = if (ranked) chartPlace(i) else 0, onFocused = { memo[pageKey] = h.key }) { onOpen(h) }
        }
    }
}

@Composable
private fun GenreBody(app: GlassApp, start: String, s: Float, kids: Boolean, mine: List<HeroItem>, first: FocusRequester, back: FocusRequester,
                      memo: HashMap<String, String>, onOpen: (HeroItem) -> Unit) {
    val all = Browse.genres(kids)
    var name by remember(start) { mutableStateOf(start) }
    val g = Browse.genreNamed(name) ?: all.first()
    val pageKey = "${Browse.GENRE}:$start"
    val yours = remember(g, mine) { mine.filter { Browse.inGenre(it, g) } }
    val popular by produceState<Pair<List<HeroItem>, List<HeroItem>>?>(null, g.name, kids) {
        value = null
        value = withContext(Dispatchers.IO) { app.recs.genre(g.movie, g.tv, kids) }.let { (f, t) -> if (kids) f to t.filter { HeroPicks.isKids(it) } else f to t }
    }
    val accent = LocalAccent.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = (20 * s).dp, bottom = (40 * s).dp)) {
        // The genres along the top: another one changes this page (Back still closes it).
        Row(Modifier.padding(start = (EDGE * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
            all.forEachIndexed { i, x ->
                DsButton(x.name, s, (if (x.name == g.name && yours.isEmpty()) Modifier.focusRequester(first) else Modifier)
                    .nav(up = FocusRequester.Cancel, left = edge(i == 0), right = edge(i == all.lastIndex)), primary = x.name == g.name) { name = x.name }
            }
        }
        Spacer(Modifier.height((16 * s).dp))
        Column(Modifier.padding(start = (EDGE * s).dp)) {
            Text(g.name.uppercase(), color = accent, fontSize = (8 * s).sp, fontWeight = FontWeight.Bold)
            Text(g.line, color = LocalTheme.current.ink, fontSize = (19 * s).sp, fontWeight = FontWeight.ExtraBold)
            Text("From your lists and what's popular now.", color = Text2, fontSize = (9 * s).sp)
        }
        PosterRow(Lang.tr(g.name) + " " + Lang.tr("in your lists"), yours, s, pageKey, memo, back, first, onOpen = onOpen)
        val p = popular
        if (p == null) Text("Loading…", color = Text2, fontSize = (9 * s).sp, modifier = Modifier.padding(start = (EDGE * s).dp, top = (14 * s).dp))
        else {
            PosterRow(Lang.tr("Popular films"), p.first, s, pageKey, memo, back, null, ranked = true, onOpen)
            PosterRow(Lang.tr("Popular series"), p.second, s, pageKey, memo, back, null, ranked = true, onOpen)
            if (p.first.isEmpty() && p.second.isEmpty() && yours.isEmpty())
                Text("Nothing here yet. Popular titles need the internet and a TMDB key (Settings › Accounts and system › Accounts).", color = Text2, fontSize = (9 * s).sp, modifier = Modifier.padding(start = (EDGE * s).dp, top = (14 * s).dp))
        }
    }
}

/**
 * A person's page: their face fills the right side, into a colour taken from it; the name large, what they do and how
 * many of their titles you've watched, Follow and their name on TV, then their films and series. Dark in every look,
 * as a title's picture is.
 */
@Composable
private fun PersonBody(app: GlassApp, page: HeroItem, s: Float, kids: Boolean, mine: List<HeroItem>, first: FocusRequester, back: FocusRequester,
                       memo: HashMap<String, String>, onOpen: (HeroItem) -> Unit) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val id = page.id.toIntOrNull() ?: 0
    val got by produceState<Pair<com.glasslauncher.tv.data.Recs.PersonInfo, List<HeroItem>>?>(null, id) {
        value = withContext(Dispatchers.IO) { app.recs.person(id) }
    }
    var loaded by remember(id) { mutableStateOf(false) }
    LaunchedEffect(got) { if (got != null) loaded = true else { delay(8000); loaded = true } }
    val info = got?.first
    val titles = got?.second.orEmpty().let { l -> if (kids) l.filter { HeroPicks.isKids(it) } else l }
    val mineKeys = remember(mine) { mine.map { it.key }.toSet() + mine.map { it.id }.toSet() }
    val yours = titles.filter { it.key in mineKeys || it.id in mineKeys }
    val going by app.cw.items.collectAsState()
    val watched = remember(titles, going) { (going.map { it.key }.toSet() + app.cw.finishedKeys()).let { seen -> titles.count { it.key in seen } } }
    // The page's colour, from the photo.
    val photo = page.poster.replace("/w185", "/h632")
    var tint by remember(photo) { mutableStateOf(Color(0xFF3A3F46)) }
    LaunchedEffect(photo) {
        if (photo.isBlank()) return@LaunchedEffect
        val r = coil3.SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(photo).size(64, 96).allowHardware(false).build())
        val bmp = (r as? coil3.request.SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        withContext(Dispatchers.Default) { BackdropTint.of(bmp) }?.let { c -> tint = personColour(c) }
    }
    val ground by androidx.compose.animation.animateColorAsState(tint, androidx.compose.animation.core.tween(500), label = "person")
    val follow = remember { FocusRequester() }
    var rev by remember { mutableStateOf(0) }
    val live = remember { com.glasslauncher.tv.live.LiveHome.ready(ctx) } && !kids
    androidx.compose.runtime.CompositionLocalProvider(LocalTheme provides homeTheme()) {
        Box(Modifier.fillMaxSize().background(ground)) {
            if (photo.isNotBlank()) AsyncImage(remember(photo) { ImageRequest.Builder(ctx).data(photo).size(1080, 1080).build() }, page.name, contentScale = ContentScale.Crop,
                alignment = androidx.compose.ui.BiasAlignment(0f, -0.7f), modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((540 * s).dp))
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ground, 0.44f to ground, 0.78f to ground.copy(alpha = 0f))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.42f), 0.4f to Color.Black.copy(alpha = 0.1f), 0.9f to Color.Black.copy(alpha = 0.82f))))
            // The name stays with the first row; only the row under it moves the page.
            var low by remember { mutableStateOf(false) }
            PageColumn(s, !low, 0f, inset = false) {
                Column(Modifier.padding(start = (EDGE * s).dp, top = (60 * s).dp).width((500 * s).dp).heightIn(min = (226 * s).dp), verticalArrangement = Arrangement.spacedBy((10 * s).dp, Alignment.Bottom)) {
                    val size = when { page.name.length <= 13 -> 60f; page.name.length <= 19 -> 48f; else -> 38f }
                    RawText(page.name, color = Color.White, fontSize = (size * s).sp, lineHeight = (size * 1.04f * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val job = jobName(info?.dept.orEmpty().ifBlank { page.genres.firstOrNull().orEmpty() })
                    val line = listOfNotNull(job.takeIf { it.isNotBlank() }?.let { Lang.tr(it) },
                        if (titles.isEmpty()) null else if (watched > 0) Lang.tr("You've watched $watched of ${titles.size}") else info?.count?.takeIf { it > 0 }?.let { "$it " + Lang.tr("titles") },
                        info?.born?.takeIf { it.isNotBlank() }?.let { Lang.tr("Born") + " $it" }).joinToString(" · ")
                    RawText(line, color = Color.White, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!info?.bio.isNullOrBlank()) RawText(info!!.bio, color = Color.White.copy(alpha = 0.85f), fontSize = (12.5f * s).sp, lineHeight = (17.5f * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (live) Row(Modifier.padding(top = (3 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                        val following = remember(rev) { runCatching { com.glasslauncher.tv.live.LiveHome.follows(ctx, page.name) }.getOrDefault(false) }
                        DsButton(if (following) "Following" else "Follow", s, Modifier.focusRequester(follow).nav(left = FocusRequester.Cancel), onKey = backKey(),
                            leading = { Glyph(if (following) SearchIcon.CHECK else SearchIcon.BELL, it, 13f, s) }) { scope.launch { toggleFollow(ctx, page.name); rev++ } }
                        DsButton("Search this name on TV", s, Modifier.nav(right = FocusRequester.Cancel), onKey = backKey(), leading = { Glyph(SearchIcon.SEARCH, it, 13f, s) }) {
                            app.requestSearchFilter = "live"; app.requestSearchBack = ""; app.requestSearch.value = page.name
                        }
                    }
                }
                val up = if (live) follow else null
                PersonTitles("Films and series", titles, s, page.key, memo, back, first, up, onOpen)
                Box(Modifier.onFocusChanged { low = it.hasFocus }) { PersonTitles("In your lists", yours, s, page.key + ":mine", memo, back, null, null, onOpen) }
                if (titles.isEmpty()) Text(if (!loaded) "Loading…" else "Nothing found for them. This needs the internet and a TMDB key (Settings › Accounts and system › Accounts).",
                    color = Color.White.copy(alpha = 0.85f), fontSize = (12.5f * s).sp, modifier = Modifier.padding(start = (EDGE * s).dp, top = (20 * s).dp, end = (EDGE * s).dp))
            }
        }
    }
}

/** The photo's colour ([BackdropTint]'s, made for a page's ground) lighter: the face should come out of it, and white text still read. Pure. */
internal fun personColour(tint: Int): Color {
    fun part(shift: Int) = (((tint shr shift) and 0xFF) * 2.3f + 12f).coerceAtMost(255f) / 255f
    return Color(part(16), part(8), part(0))
}

@Composable
private fun PersonTitles(title: String, list: List<HeroItem>, s: Float, pageKey: String, memo: HashMap<String, String>, back: FocusRequester, first: FocusRequester?, up: FocusRequester?, onOpen: (HeroItem) -> Unit) {
    if (list.isEmpty()) return
    // (The page's memory: which of its rows' titles was last on, one for the page.)
    val page = pageKey.substringBefore(":mine")
    Column {
    SearchHeading(title, s, Modifier.padding(start = (EDGE * s).dp, top = (16 * s).dp))
    PrimeRow(Modifier.padding(top = (4 * s).dp), contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (6 * s).dp, bottom = (6 * s).dp), horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) {
        itemsIndexed(list, key = { _, h -> h.key }) { i, h ->
            val here = if (first == null) "mine:${h.key}" else h.key
            val m = when {
                memo[page] == here -> Modifier.focusRequester(back)
                i == 0 && first != null -> Modifier.focusRequester(first)
                else -> Modifier
            }
            SmallPoster(h, s, m.nav(up = up, left = edge(i == 0), right = edge(i == list.lastIndex)), width = 115f, apple = appleLook(), onFocused = { memo[page] = here }) { onOpen(h) }
        }
    }
    }
}
