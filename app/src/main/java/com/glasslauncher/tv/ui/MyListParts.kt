package com.glasslauncher.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.MyList
import com.glasslauncher.tv.data.NextUp
import com.glasslauncher.tv.data.NextWhy
import com.glasslauncher.tv.data.VodCards
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** My List's sizes, ×scale (half the design's pixels). */
internal object ListSize {
    /** From the screen's edge to the words and the first card. */
    const val EDGE = 48f
    const val POSTER = 131f
    const val WIDE = 196f
    const val WIDE_H = 110f
    const val GAP = 18f
    /** Up next's room round its cards, for the selected one's lift and shadow. */
    const val LIFT = 17f
    const val R_POSTER = 12f
    const val R_WIDE = 13f
}

internal object ListIcon {
    const val SORT = "M4 8h9 M17 8h3 M13 8a2 2 0 1 0 4 0a2 2 0 1 0-4 0 M4 16h3 M11 16h9 M7 16a2 2 0 1 0 4 0a2 2 0 1 0-4 0"
    const val DICE = "M7.5 4h9a3.5 3.5 0 0 1 3.5 3.5v9a3.5 3.5 0 0 1-3.5 3.5h-9a3.5 3.5 0 0 1-3.5-3.5v-9a3.5 3.5 0 0 1 3.5-3.5z M8.6 8.6v.1 M15.4 8.6v.1 M12 12v.1 M8.6 15.4v.1 M15.4 15.4v.1"
    const val MORE = "M9 5l7 7-7 7"
    const val BACK = "M15 5l-7 7 7 7"
}

/**
 * A row (or grid) of My List: where it is, and the way into it: the card last on, or the one that came into its place.
 * [of] goes on each card by its index.
 */
@Stable
internal class ListEntry(val state: LazyListState = LazyListState()) {
    val req = FocusRequester()
    var at by mutableIntStateOf(0)
    fun of(i: Int, last: Int): Modifier = if (i == at.coerceIn(0, last.coerceAtLeast(0))) Modifier.focusRequester(req) else Modifier
}

// ───────────────────────────── words ─────────────────────────────

/** "1 hr 48 min"; "" when not known. */
internal fun listLength(runtime: String): String {
    val (h, m) = MyList.hours(runtime) ?: return ""
    return Lang.tr(if (h == 0) "$m min" else if (m == 0) "$h hr" else "$h hr $m min")
}

private fun genreOf(h: HeroItem): String = h.genres.firstOrNull()?.substringBefore(" & ")?.trim().orEmpty()

/** Under a poster: how long a film is (a series' year) and its genre. */
internal fun posterFacts(h: HeroItem): String =
    listOf(if (MyList.isFilm(h)) listLength(h.runtime).ifEmpty { h.year.take(4) } else h.year.take(4), genreOf(h)).filter { it.isNotBlank() }.joinToString(" · ")

/** "S2 E3 · Low Tide", "" without an episode. */
private fun nextEpisode(u: NextUp): String = if (u.season <= 0 && u.episode <= 0) "" else
    "S${u.season} E${u.episode}" + u.episodeTitle.let { t -> if (t.isBlank() || t.matches(Regex("(?i)episode \\d+"))) "" else " · $t" }

/** "Tonight 9:00 PM", "Tomorrow 8:00 AM". */
private fun showingWord(at: Long, now: Long): String = (if (MyList.days(at, now) == 0 && MyList.evening(at)) Lang.tr("Tonight") else dayWord(at, now)) + " " + LiveHome.time(at)

/** The line on an Up next card. */
internal fun nextLine(u: NextUp, now: Long): String = when (u.why) {
    NextWhy.NEW -> nextEpisode(u).ifEmpty { Lang.tr("New episode") }
    NextWhy.NOW -> Lang.tr("On now") + u.show?.channelName.orEmpty().let { if (it.isBlank()) "" else " · $it" }
    NextWhy.GOING -> if (u.left > 0) LiveHome.left(u.left * 60_000L) else nextEpisode(u).ifEmpty { u.item.name }
    NextWhy.RECORDED -> if (u.left > 0) LiveHome.left(u.left * 60_000L) else Lang.tr("Recorded")
    NextWhy.LATER -> showingWord(u.at, now)
    NextWhy.COMING -> "S${u.season} E${u.episode} · " + dayWord(u.at, now)
    NextWhy.ADDED -> u.item.name
}

/** The line under the selected title's name: why it's here, how long a film is, its genre, its rating. */
internal fun nextFacts(u: NextUp, now: Long): String {
    val h = u.item
    val why = when (u.why) {
        NextWhy.NEW -> Lang.tr(if (u.count > 1) "${u.count} new episodes" else "New episode")
        NextWhy.NOW -> u.show?.channelName.orEmpty().let { if (it.isBlank()) Lang.tr("On now") else Lang.tr("On now on $it") }
        NextWhy.GOING -> if (u.progress < 0f) Lang.tr("Next episode") else if (u.left > 0) LiveHome.left(u.left * 60_000L) else Lang.tr("Started")
        NextWhy.RECORDED -> Lang.tr("Recorded")
        NextWhy.LATER -> showingWord(u.at, now) + u.show?.channelName.orEmpty().let { if (it.isBlank()) "" else " · $it" }
        NextWhy.COMING -> Lang.tr("New episode") + " " + dayWord(u.at, now).let { d -> if (MyList.days(u.at, now) <= 1) d.replaceFirstChar { it.lowercase() } else d }
        NextWhy.ADDED -> h.year.take(4)
    }
    // (In progress, what's left of it says how long it is.)
    val long = if (MyList.isFilm(h) && u.left == 0) listLength(h.runtime) else ""
    return listOf(why, long, genreOf(h), h.rating.takeIf { it != "0" && it != "0.0" }.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
}

// ───────────────────────────── cards ─────────────────────────────

/** How far in: a short white bar. */
@Composable
internal fun PartBar(part: Float, s: Float, modifier: Modifier) {
    Box(modifier.height((3.5f * s).dp).clip(Ds.Pill).background(Color.White.copy(alpha = 0.34f))) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0.04f, 1f)).height((3.5f * s).dp).clip(Ds.Pill).background(Color.White))
    }
}

/** A soft shadow at rest too; the selected card's own is deeper. */
private fun Modifier.restShadow(focused: Boolean): Modifier = drawBehind { if (!focused) drawCardShadow(0.36f) }

/** A wide card: the title's picture, its line at the foot, its logo when that's its name ([dot]: on now; [part]: how far in, before the words). */
@Composable
internal fun WideTitle(h: HeroItem, line: String, dot: Boolean, part: Float, s: Float, modifier: Modifier, onFocused: () -> Unit, onHold: (() -> Unit)?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val picture = h.background.ifBlank { h.poster }
    Box(
        modifier.width((ListSize.WIDE * s).dp).height((ListSize.WIDE_H * s).dp).onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvPress(onLong = onHold, onKey = backKey(), onClick = onClick).restShadow(focused).cardFocus(s, focused, radius = ListSize.R_WIDE).background(Color(0xFF24282E)),
    ) {
        Art(picture, 480, 270)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = (11 * s).dp, vertical = (7.5f * s).dp), verticalAlignment = Alignment.CenterVertically) {
            if (dot) Box(Modifier.padding(end = (6 * s).dp).size((6.5f * s).dp).clip(CircleShape).background(Color(0xFFFF453A)))
            if (part >= 0f) PartBar(part, s, Modifier.padding(end = (6 * s).dp).width((38 * s).dp))
            val words = @Composable { RawText(line, color = Color.White, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Box(Modifier.weight(1f)) { if (line == h.name) CardLogo(h, if (part >= 0f) 96f else 118f, 34f, s, Alignment.BottomStart, text = words) else words() }
        }
    }
}

/** A poster; its logo (its name without one) and facts under it while it's selected ([titles]: always), their room kept so nothing moves. */
@Composable
internal fun ListPoster(h: HeroItem, s: Float, titles: Boolean, modifier: Modifier, outer: Modifier = Modifier, onFocused: () -> Unit, onHold: (() -> Unit)?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val app = LocalContext.current.applicationContext as GlassApp
    Column(outer.width((ListSize.POSTER * s).dp).onTv(h).scrollInside(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier.fillMaxWidth().aspectRatio(2f / 3f).onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
                .tvPress(onLong = onHold, onKey = backKey(), onClick = onClick).posterTilt(focused).restShadow(focused).cardFocus(s, focused, radius = ListSize.R_POSTER),
        ) {
            PosterFace(h, s, styled = app.settings.posterStyle)
            val part = partOf(app, h.key)
            if (part >= 0f) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((30 * s).dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f)))))
                PartBar(part, s, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = (10 * s).dp, end = (10 * s).dp, bottom = (8.5f * s).dp))
            }
        }
        // (A little wider than the poster, as the selected one is.)
        val a = if (focused) 1f else if (titles) 0.7f else 0f
        Column(Modifier.padding(top = (15 * s).dp).graphicsLayer { alpha = a }.wrapContentWidth(unbounded = true).width(((ListSize.POSTER + 14) * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val name = @Composable { RawText(h.name, color = th.ink, fontSize = (14 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            // (On a light page a logo would have to be all black, and this small it's no longer read.)
            if (th.light) name() else CardLogo(h, ListSize.POSTER, 26f, s, Alignment.Center, text = name)
            RawText(posterFacts(h).ifEmpty { " " }, color = th.ink.copy(alpha = 0.76f), fontSize = (12 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (4 * s).dp))
        }
    }
}

/** How far into [key] you are, -1 when it isn't started. */
@Composable
internal fun partOf(app: GlassApp, key: String): Float {
    val cw by app.cw.items.collectAsState()
    return remember(cw, key) { cw.firstOrNull { it.key == key && !it.upNext }?.progress?.takeIf { it > 0f } ?: -1f }
}

/** A poster's picture: as Settings › Home › Poster style has it, else its own; its name until there's one. */
@Composable
internal fun PosterFace(h: HeroItem, s: Float, styled: Boolean, w: Int = 360) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as GlassApp
    val service = app.settings.posterService
    var loaded by remember(h.key) { mutableStateOf(false) }
    val art by produceState(if (styled) PosterArt.cached(h, service) else null, h.key, styled, service) {
        if (styled && value == null) value = PosterArt.get(app, h, service)
        if (!styled) value = null
    }
    if (art != null) androidx.compose.runtime.SideEffect { loaded = true }
    Box(Modifier.fillMaxSize().background(Color(0xFF2A2A2F)).loadingSweep(!loaded), contentAlignment = Alignment.Center) {
        RawText(h.name, color = Color.White.copy(alpha = 0.7f), fontSize = (12 * s).sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding((9 * s).dp))
        val a = art
        if (a != null) Image(a, h.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else {
            // One that can't be had: the same smaller, then the title's wide picture.
            val from = remember(h.poster, h.background) { listOf(sharpPoster(h.poster), h.poster, h.background).filter { it.isNotBlank() }.distinct() }
            var at by remember(from) { mutableIntStateOf(0) }
            AsyncImage(remember(from, at, w) { ImageRequest.Builder(ctx).data(from.getOrNull(at)).size(w, w * 3 / 2).build() }, h.name,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onSuccess = { loaded = true }, onError = { if (at < from.lastIndex) at++ else loaded = true })
        }
    }
}

/** At the end of a long shelf: the way to all of it. [wide]: as the series' cards are. */
@Composable
internal fun SeeAllCard(count: Int, wide: Boolean, s: Float, modifier: Modifier, onFocused: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val w = if (wide) ListSize.WIDE else ListSize.POSTER
    Column(
        modifier.width((w * s).dp).height(((if (wide) ListSize.WIDE_H else w * 1.5f) * s).dp).onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .tvPress(onKey = backKey(), onClick = onClick).cardFocus(s, focused, radius = if (wide) ListSize.R_WIDE else ListSize.R_POSTER)
            .background(if (focused) th.sel else if (th.light) Color.White.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.12f)),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val ink = if (focused) th.selInk else th.ink
        Text("See all", color = ink, fontSize = (14 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        RawText("$count", color = ink.copy(alpha = 0.7f), fontSize = (12.5f * s).sp, fontWeight = FontWeight.Medium)
    }
}

/** The soft shadow under a selected card: the one blurred picture below, scaled to it. */
internal fun DrawScope.drawCardShadow(strength: Float = 0.8f) {
    val sh = PosterShadow.get()
    val pad = size.minDimension * PosterShadow.PAD
    drawImage(sh, dstOffset = IntOffset((-pad).toInt(), (-pad + size.height * 0.05f).toInt()),
        dstSize = IntSize((size.width + 2 * pad).toInt(), (size.height + 2 * pad).toInt()), alpha = strength, filterQuality = FilterQuality.Low)
}

/** One blurred rounded shape, drawn behind every card (scaled): smooth on every TV, where elevation shadows banded. */
private object PosterShadow {
    /** Blur margin on each side, as a fraction of the shape's width. */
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

// ───────────────────────────── the ground ─────────────────────────────

/** A picture turned to soft colours, small, and its main colour (null: it has none). */
private class SoftPicture(val url: String, val picture: ImageBitmap, val colour: Int?)

/** The page's ground: [picture] out of focus over the whole page, the same until another is settled on. [onColour]: its main colour. */
@Composable
internal fun SoftGround(picture: String, modifier: Modifier = Modifier, onColour: (Color?) -> Unit = {}) {
    val ctx = LocalContext.current
    val th = LocalTheme.current
    var shown by remember { mutableStateOf<SoftPicture?>(SoftKept.last) }
    LaunchedEffect(picture) {
        if (picture.isBlank()) return@LaunchedEffect
        shown?.takeIf { it.url == picture }?.let { onColour(it.colour?.let { c -> Color(c) }); return@LaunchedEffect }
        if (shown != null) delay(320)       // not for every card passed on the way
        val r = coil3.SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(picture).size(240, 240).allowHardware(false).build())
        val b = (r as? SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        val made = withContext(Dispatchers.Default) { runCatching { SoftPicture(picture, blurredBackdrop(b, 80), BackdropTint.of(b)) }.getOrNull() } ?: return@LaunchedEffect
        shown = made; SoftKept.last = made
        onColour(made.colour?.let { Color(it) })
    }
    val strong = LocalHighContrast.current
    val shade = when {
        th.light -> th.bg.copy(alpha = if (strong) 0.94f else 0.8f)
        strong -> Color.Black.copy(alpha = 0.8f)
        th.look == ThemeLook.BLACK -> Color.Black.copy(alpha = 0.7f)
        else -> Color(0xFF0B0D12).copy(alpha = 0.56f)
    }
    Box(modifier.fillMaxSize().background(th.bg)) {
        Crossfade(shown, animationSpec = tween(if (LocalReduceMotion.current) 0 else 700), label = "softGround") { g ->
            if (g != null) Image(g.picture, null, contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(shade))
    }
}

/** The last one made, so the page opens on it. */
private object SoftKept { var last: SoftPicture? = null }

// ───────────────────────────── the sort menu ─────────────────────────────

/** A row of the sort menu. [value]: what's chosen, for one that opens its own choices ([more]). */
internal class SortRow(val label: String, val on: Boolean = false, val value: String = "", val more: List<SortRow>? = null, val divider: Boolean = false, val act: () -> Unit = {})

/**
 * The menu under the sort button, whose middle is at [middle] (×scale from the left) and foot at [top]: the orders, one ticked, then what the
 * list is narrowed to, each with its own choices. The remote stays in it; Back goes back, then closes it.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SortMenu(rows: List<SortRow>, s: Float, middle: Float, top: Float, onClose: () -> Unit) {
    val th = LocalTheme.current
    /** The row whose choices are open, by its label. */
    var open by remember { mutableStateOf<String?>(null) }
    var from by remember { mutableStateOf<String?>(null) }
    val page = open?.let { o -> rows.firstOrNull { it.label == o } }
    val list = page?.more ?: rows
    val start = remember(open) { list.indexOfFirst { if (open == null && from != null) it.label == from else it.on }.coerceAtLeast(0) }
    var at by remember(open) { mutableIntStateOf(start) }
    val reqs = remember(open, list.size) { List(list.size) { FocusRequester() } }
    LaunchedEffect(open) { reqs.getOrNull(start)?.let { focusFirst(it) } }
    val back = { if (open != null) { from = open; open = null } else onClose() }
    val still = LocalReduceMotion.current
    val k = remember { Animatable(0f) }
    LaunchedEffect(Unit) { k.animateTo(1f, tween(if (still) Motion.PLAIN_MS else 220, easing = Motion.EaseOut)) }
    val g = textGrow()
    val wide = 260 * (1f + (g - 1f) * 0.6f)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.offset(x = ((middle - 97f).coerceIn(ListSize.EDGE, 960 - ListSize.EDGE - wide) * s).dp, y = ((top + 11f) * s).dp).width((wide * s).dp)
                .graphicsLayer {
                    alpha = k.value
                    if (!still) { val z = 0.9f + 0.1f * k.value; scaleX = z; scaleY = z }
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.37f, 0f)
                }
                .focusProperties { @Suppress("DEPRECATION") exit = { FocusRequester.Cancel } }.focusGroup()
                .onPreviewKeyEvent { e ->
                    val down = e.type == KeyEventType.KeyDown
                    when (e.key) {
                        Key.Back, Key.Escape -> { if (!down) back(); true }
                        Key.DirectionUp -> { if (down && at > 0) runCatching { reqs[at - 1].requestFocus() }; true }
                        Key.DirectionDown -> { if (down && at < list.lastIndex) runCatching { reqs[at + 1].requestFocus() }; true }
                        Key.DirectionLeft -> { if (down && open != null) back(); true }
                        Key.DirectionRight -> { if (down && open == null && list.getOrNull(at)?.more != null) open = list[at].label; true }
                        else -> false
                    }
                }
                .drawBehind { drawCardShadow(0.7f) }
                .clip(RoundedCornerShape((20 * s).dp)).background(if (th.glass) Color(0xF22A3036) else th.sheet)
                .border((0.7f * s).dp, if (th.light) th.rim else Color.White.copy(alpha = 0.2f), RoundedCornerShape((20 * s).dp)).padding((8 * s).dp),
        ) {
            page?.let { p ->
                Row(Modifier.fillMaxWidth().heightIn(min = (30 * s).dp).padding(start = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(ListIcon.BACK, th.ink.copy(alpha = 0.6f), 13f, s)
                    Text(p.label, color = th.ink.copy(alpha = 0.6f), fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = (10 * s).dp))
                }
            }
            list.forEachIndexed { i, r ->
                androidx.compose.runtime.key(open, r.label) {
                    if (r.divider) Box(Modifier.fillMaxWidth().padding(horizontal = (13 * s).dp, vertical = (7 * s).dp).height((0.7f * s).dp.coerceAtLeast(1.dp)).background(th.ink.copy(alpha = 0.22f)))
                    SortLine(r, s, Modifier.focusRequester(reqs[i]).onFocusChanged { if (it.isFocused) at = i }) {
                        if (r.more != null) open = r.label
                        else { r.act(); if (open != null) back() else onClose() }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortLine(r: SortRow, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    Row(
        modifier.fillMaxWidth().heightIn(min = (34 * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick)
            .clip(RoundedCornerShape((14 * s).dp)).background(if (focused) th.sel else Color.Transparent).padding(start = (14 * s).dp, end = (12 * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width((23 * s).dp)) { if (r.on) Glyph(SearchIcon.CHECK, ink, 14f, s) }
        Text(r.label, color = ink, fontSize = (14 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (r.more != null) {
            Text(r.value, color = ink.copy(alpha = 0.74f), fontSize = (14 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = (8 * s).dp).widthIn(max = (120 * s).dp))
            Spacer(Modifier.width((8 * s).dp))
            Glyph(ListIcon.MORE, ink.copy(alpha = 0.8f), 13f, s)
        }
    }
}

// ───────────────────────────── Surprise me ─────────────────────────────

/** Where Surprise me's posters stand, by how far from the middle: wide, and from the middle of the screen (×scale); how clear. */
private val SPOTS = listOf(Triple(226f, 0f, 1f), Triple(175f, 207.5f, 0.8f), Triple(135f, 370f, 0.5f), Triple(105f, 520f, 0f))

private fun spot(d: Float): Triple<Float, Float, Float> {
    val i = d.toInt().coerceAtMost(SPOTS.lastIndex - 1); val f = (d - i).coerceIn(0f, 1f)
    val a = SPOTS[i]; val b = SPOTS[i + 1]
    fun mix(x: Float, y: Float) = x + (y - x) * f
    return Triple(mix(a.first, b.first), mix(a.second, b.second), mix(a.third, b.third))
}

/** One of [list] picked for you, its poster in the middle of others going by. [active]: in front (no title's page over it). */
@Composable
internal fun SurpriseMe(app: GlassApp, list: List<HeroItem>, started: Set<String>, s: Float, active: Boolean, onPicture: (String) -> Unit, onTitle: (HeroItem) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val th = LocalTheme.current
    val still = LocalReduceMotion.current
    var queue by remember { mutableStateOf(MyList.picks(list, started)) }
    var strip by remember { mutableStateOf(MyList.strip(emptyList(), queue.first(), list)) }
    val target = strip.size - 3
    val pick = strip[target]
    val pos = remember { Animatable(if (still) target.toFloat() else target - 1.6f) }
    LaunchedEffect(target) {
        if (still) pos.snapTo(target.toFloat())
        else pos.animateTo(target.toFloat(), tween(if (target > 2) 900 else 620, easing = CubicBezierEasing(0.16f, 0.84f, 0.24f, 1f)))
    }
    fun again() {
        var left = queue.drop(1)
        // (All of them shown: round again, not with this one first.)
        if (left.isEmpty()) left = MyList.picks(list, started).let { l -> if (l.size > 1 && l.first().key == pick.key) l.drop(1) + l.first() else l }
        queue = left
        strip = MyList.strip(strip, left.first(), list)
    }
    val shown = app.shelf.filled(pick)
    LaunchedEffect(pick.key) { onPicture(shown.background.ifBlank { shown.poster }) }
    val plays = remember { com.glasslauncher.tv.data.NuvioLaunch.playable(ctx, app.settings) }
    val first = remember { FocusRequester() }; val info = remember { FocusRequester() }
    var last by remember { mutableStateOf(first) }
    LaunchedEffect(active) { if (active) focusFirst(last) }
    androidx.activity.compose.BackHandler(enabled = active) { onClose() }
    Box(Modifier.fillMaxSize()) {
        for (i in (target - 5).coerceAtLeast(0)..strip.lastIndex) androidx.compose.runtime.key(i) {
            val h = strip[i]
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = (45.5f * s).dp).zIndex(-kotlin.math.abs(i - target).toFloat()).width((226 * s).dp).aspectRatio(2f / 3f)
                    .graphicsLayer {
                        val d = i - pos.value
                        val (w, x, a) = spot(kotlin.math.abs(d))
                        scaleX = w / 226f; scaleY = w / 226f; translationX = (if (d < 0) -x else x) * s * density; alpha = a
                    }
                    .drawBehind { drawCardShadow(0.7f) }.clip(RoundedCornerShape((13 * s).dp)),
            ) { if (list.size > 1 || i == target) PosterFace(h, s, styled = false, w = 460) else Box(Modifier.fillMaxSize()) }
        }
        Column(Modifier.align(Alignment.TopCenter).padding(top = (400 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.graphicsLayer { alpha = 1f - (kotlin.math.abs(pos.value - target) * 2.2f).coerceIn(0f, 1f) }, horizontalAlignment = Alignment.CenterHorizontally) {
                RawText(shown.name, color = th.ink, fontSize = (20 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = (720 * s).dp))
                val facts = listOf(if (MyList.isFilm(shown)) listLength(shown.runtime).ifEmpty { shown.year.take(4) } else shown.year.take(4), genreOf(shown),
                    shown.rating.takeIf { it != "0" && it != "0.0" }.orEmpty(), Lang.tr(if (pick.key in started) "Started" else "Not started"))
                RawText(facts.filter { it.isNotBlank() }.joinToString(" · "), color = th.ink.copy(alpha = 0.86f), fontSize = (14 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    modifier = Modifier.padding(top = (5 * s).dp))
            }
            Row(Modifier.padding(top = (16 * s).dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                val more = list.size > 1
                fun mine(r: FocusRequester) = Modifier.focusRequester(r).onFocusChanged { if (it.isFocused) last = r }
                fun stay(l: Boolean, r: Boolean) = Modifier.nav(up = FocusRequester.Cancel, down = FocusRequester.Cancel, left = edge(l), right = edge(r))
                if (plays) DsButton("Play", s * 1.2f, mine(first).then(stay(true, false)), onKey = backKey(), leading = { Glyph(SearchIcon.PLAY, it, 11f, s * 1.2f) }) { VodCards.play(app, ctx, shown) }
                val again = remember { FocusRequester() }
                if (more) DsButton("Pick again", s * 1.2f, mine(if (plays) again else first).then(stay(!plays, false)), onKey = backKey(), leading = { Glyph(ListIcon.DICE, it, 13f, s * 1.2f) }) { again() }
                DsButton("More info", s * 1.2f, mine(if (plays || more) info else first).then(stay(!plays && !more, true)), onKey = backKey()) { onTitle(shown) }
            }
        }
    }
}

// ───────────────────────────── nothing in it ─────────────────────────────

/** My List with nothing in it: what it's for, over three popular posters, and where to find something. */
@Composable
internal fun ListEmpty(posters: List<HeroItem>, note: String, s: Float, first: FocusRequester, toTabs: FocusRequester?, onBrowse: () -> Unit, onSearch: () -> Unit, onFollowing: (() -> Unit)?) {
    val th = LocalTheme.current
    Column(Modifier.fillMaxSize().padding(top = (113 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height((203 * s).dp).fillMaxWidth()) {
            listOf(1 to -8f, 2 to 8f, 0 to 0f).forEach { (i, turn) ->
                posters.getOrNull(i)?.let { h ->
                    Box(
                        Modifier.align(Alignment.TopCenter).offset(x = ((if (turn < 0) -88f else if (turn > 0) 88f else 0f) * s).dp, y = ((if (turn == 0f) 0f else 13f) * s).dp)
                            .width(((if (turn == 0f) 135 else 122) * s).dp).aspectRatio(2f / 3f).graphicsLayer { rotationZ = turn }.drawBehind { drawCardShadow(0.7f) }.clip(RoundedCornerShape((12 * s).dp)),
                    ) { PosterFace(h, s, styled = false) }
                }
            }
        }
        Text("Save what you want to watch", color = th.ink, fontSize = (28 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = (34 * s).dp))
        Text("Films and series you add show up here, with new episodes and showings on your channels first.", color = th.ink.copy(alpha = 0.86f), fontSize = (14.5f * s).sp, lineHeight = (20.5f * s).sp,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = (8 * s).dp).width((430 * s).dp))
        if (note.isNotBlank()) Text(note, color = th.ink.copy(alpha = 0.6f), fontSize = (12 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (5 * s).dp).widthIn(max = (700 * s).dp))
        Row(Modifier.padding(top = (18 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            fun at(l: Boolean, r: Boolean) = Modifier.nav(up = toTabs, down = FocusRequester.Cancel, left = edge(l), right = edge(r))
            DsButton("Browse popular titles", s * 1.2f, Modifier.focusRequester(first).then(at(true, false)), onKey = backKey(), leading = { Glyph(SearchIcon.PLUS, it, 13f, s * 1.2f) }, onClick = onBrowse)
            DsButton("Search", s * 1.2f, at(false, onFollowing == null), onKey = backKey(), leading = { Glyph(SearchIcon.SEARCH, it, 13f, s * 1.2f) }, onClick = onSearch)
            if (onFollowing != null) DsButton("Following", s * 1.2f, at(false, true), onKey = backKey(), onClick = onFollowing)
        }
    }
}
