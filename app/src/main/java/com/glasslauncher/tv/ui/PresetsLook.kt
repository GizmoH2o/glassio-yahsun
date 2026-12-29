package com.glasslauncher.tv.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.Art
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What your own Home has, for the small ones the presets are shown on. */
internal class HomeSeen(val pictures: List<HeroItem>, val going: List<HeroItem>, val trending: List<HeroItem>, val live: List<LiveHome.Airing>, val apps: List<Art>)

@Composable
internal fun rememberHomeSeen(app: GlassApp): HomeSeen {
    val full by app.catalogs.enrichedItems.collectAsState()
    val given = yourPictures(app)
    val pictures = remember(given, full.size) { given.map { full[it.key] ?: it } }     // (with their logos)
    val going by app.cw.items.collectAsState()
    val recs by app.recs.rows.collectAsState()
    val live by produceState(emptyList<LiveHome.Airing>()) {
        value = withContext(Dispatchers.IO) { runCatching { if (!app.settings.kidsMode && LiveHome.ready(app)) LiveHome.nowRow(LiveHome.page(app)).take(6) else emptyList() }.getOrDefault(emptyList()) }
    }
    val apps by produceState(emptyList<Art>()) {
        value = withContext(Dispatchers.IO) { dockApps(app).take(DOCK_MAX).mapNotNull { e -> runCatching { (app.apps.cachedArtwork(e) ?: app.apps.artwork(e)) }.getOrNull() } }
    }
    val kids = app.settings.kidsMode
    return remember(pictures, going, recs, live, apps, kids) { HomeSeen(pictures, if (kids) emptyList() else going.filter { it.background.isNotBlank() || it.poster.isNotBlank() }, recs.trending.ifEmpty { pictures }, live, apps) }
}

/** The apps Home's dock has: Kids mode's, or yours without the inputs that have a row of their own. */
private fun dockApps(app: GlassApp): List<com.glasslauncher.tv.data.AppEntry> {
    val st = app.settings
    if (st.kidsMode) return st.kidsApps.toSet().let { ok -> app.apps.ordered(includeHidden = true).filter { it.pkg in ok } }
    return app.apps.ordered().filterNot { st.inputsRow && com.glasslauncher.tv.data.Inputs.isInput(it.pkg) }
}

/** Draws [content] as large as Home itself, then as small as the place it's given: everything in it keeps its proportions. */
@Composable
private fun Shrunk(s: Float, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.clipToBounds().layout { m, c ->
        val w = (960 * s * density).toInt(); val h = (540 * s * density).toInt()
        val p = m.measure(Constraints.fixed(w, h))
        val k = c.maxWidth / w.toFloat()
        layout(c.maxWidth, c.maxHeight) { p.placeWithLayer(0, 0) { scaleX = k; scaleY = k; transformOrigin = TransformOrigin(0f, 0f) } }
    }, content = content)
}

/**
 * Your own Home as it would be with [values] (a preset's over how it is now), in the place it's given (16 by 9). [pic]: the
 * title on the big picture; [small]: a card's, its words as lines.
 */
@Composable
internal fun HomeLook(app: GlassApp, values: Map<String, Any>, seen: HomeSeen, pic: HeroItem?, s: Float, small: Boolean = false) {
    fun flag(k: String) = values[k] as? Boolean ?: false
    fun word(k: String) = values[k] as? String ?: ""
    fun number(k: String, d: Int) = (values[k] as? Number)?.toInt() ?: d
    val hc = flag("highContrast")
    val asked = themeFor(word("theme"), word("dockStyle"), hc)
    val white = asked.light
    val t = if (white) themeFor("amoled", "amoled", hc) else asked      // Home's own page is dark in every look
    val accent = Color(accentArgb(word("accent")))
    val grow = (TEXT_SIZES.firstOrNull { it.first == word("textSize") } ?: TEXT_SIZES[1]).second.second
    val d = LocalDensity.current
    val own = d.fontScale / LocalTextScale.current
    CompositionLocalProvider(LocalTheme provides t, LocalAccent provides accent, LocalHighContrast provides hc, LocalTextScale provides grow, LocalDensity provides Density(d.density, own * grow)) {
        Shrunk(s) {
            Box(Modifier.fillMaxSize().background(t.bg)) {
                if (pic != null) AsyncImage(sized(pic.background, if (small) "w300" else "w1280"), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF123A3A), Color(0xFF24345A)))))
                val ground = if (t.glass) Color(0xFF0B0E12) else Color.Black
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ground.copy(alpha = if (hc) 0.88f else 0.72f), 0.36f to ground.copy(alpha = 0.48f), 0.74f to ground.copy(alpha = 0.06f))))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to ground.copy(alpha = 0.45f), 0.22f to Color.Transparent, 0.5f to Color.Transparent, 1f to ground.copy(alpha = 0.92f))))
            }
            val plate = plateOf(asked.style.takeIf { asked.glass }.orEmpty(), white, hc)
            // (Nothing on your channels, or nothing watched: what Home has next.)
            val first = word("homeFirst").let { if (it == "live" && seen.live.isEmpty()) "watch" else it }.let { if (it == "watch" && seen.going.isEmpty()) "apps" else it }
            val dock = number("dockApps", 7)
            val foot = when (first) { "picture" -> 34f; "watch", "live", "trending" -> 168f; else -> DOCK_FOOT + dockHeight(dock) + 18f }
            if (word("topBar") != "hide") LookTabs(app, flag("sportTab") && flag("sportPage"), plate, white, s, small, Modifier.align(Alignment.TopCenter))
            if (!small) RawText(Dates.time(remember { System.currentTimeMillis() }), color = Color.White, fontSize = (16 * s).sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopEnd).padding(end = (EDGE * s).dp, top = (22 * s).dp))
            Column(Modifier.align(Alignment.BottomStart).padding(start = (EDGE * s).dp, bottom = (foot * s).dp).width((450 * s).dp)) {
                if (small) {
                    LookLine(0.62f, 26f, Color.White, s)
                    Spacer(Modifier.height((16 * s).dp))
                    LookLine(0.24f, 30f, Color.White, s)
                } else if (pic != null) {
                    Title(pic, app.settings.titleMode, app.settings.titleScale * HERO_LOGO, s)
                    Spacer(Modifier.height((13 * s).dp))
                    RawText(listOfNotNull(pic.genres.firstOrNull()?.let { Lang.tr(it) }, pic.year, pic.runtime).filter { it.isNotBlank() }.joinToString(" · "), color = Color.White, fontSize = (14 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    // (What's over it needs its room: with a row under it, two lines.)
                    if (pic.overview.isNotBlank()) RawText(pic.overview, color = Color.White.copy(alpha = 0.95f), fontSize = (14 * s).sp, lineHeight = (20 * s).sp, fontWeight = FontWeight.Medium,
                        maxLines = number("synopsisLines", 2).coerceIn(1, if (first == "picture") 4 else 2), overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (6 * s).dp).width((390 * s).dp))
                    Spacer(Modifier.height((20 * s).dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
                        HeroPlay(s, true, Modifier)
                        for (path in listOf(INFO_PATH, PLUS_PATH)) Box(Modifier.size((38 * s).dp).then(if (t.glass) Modifier.plate(plate, CircleShape, s) else Modifier.clip(CircleShape).background(t.surfaceHi)), contentAlignment = Alignment.Center) {
                            LineIcon(path, Modifier.size((17 * s).dp), Color.White)
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                when (first) {
                    "picture" -> {}
                    "watch" -> LookRow("Continue watching", small, s) { LookWide(seen.going.map { sized(it.background.ifBlank { it.poster }, if (small) "w300" else "w780") to it.progress }, accent, s) }
                    "live" -> LookRow("On now on your channels", small, s) { LookLive(seen.live, small, s) }
                    "trending" -> LookRow("Trending now", small, s) { LookPosters(seen.trending, word("homePosters") == "wide", flag("posterRank"), small, s) }
                    else -> LookDock(app, seen.apps, dock, flag("dockLive"), plate, white, hc, flag("focusColor"), small, s)
                }
            }
        }
    }
}

private class Plate(val fill: Brush, val edge: Color, val tile: Color, val dock: Brush = fill)

/** The bar's and the dock's plate in each look, over a clear picture. */
private fun plateOf(glass: String, white: Boolean, hc: Boolean): Plate {
    fun flat(c: Color) = Brush.verticalGradient(listOf(c, c))
    return when {
        hc -> Plate(flat(Color.Black.copy(alpha = 0.92f)), Color.White.copy(alpha = 0.85f), Color(0xFF1F1F1F))
        white -> Plate(flat(Color.White.copy(alpha = 0.94f)), Color.White.copy(alpha = 0.6f), Color(0xFFF4F4F6), flat(Color.White.copy(alpha = 0.42f)))
        glass.isEmpty() -> Plate(flat(Color.Black.copy(alpha = 0.86f)), Color.White.copy(alpha = 0.16f), Color(0xFF1C1C1F))
        glass == "clear" -> Plate(flat(Color.White.copy(alpha = 0.09f)), Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.12f))
        glass == "liquid" -> Plate(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.3f), Color.White.copy(alpha = 0.18f))), Color.White.copy(alpha = 0.28f), Color(0xFF14181C).copy(alpha = 0.34f))
        glass == "water" -> Plate(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.3f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.24f))), Color.White.copy(alpha = 0.5f), Color.White.copy(alpha = 0.12f))
        else -> Plate(flat(Color(0xFF1C2228).copy(alpha = 0.74f)), Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.12f))
    }
}

private fun Modifier.plate(p: Plate, shape: Shape, s: Float): Modifier = clip(shape).background(p.fill).border((1f * s).dp, p.edge, shape)

@Composable
private fun LookLine(part: Float, h: Float, color: Color, s: Float) = Box(Modifier.fillMaxWidth(part).height((h * s).dp).clip(CircleShape).background(color))

@Composable
private fun LookTabs(app: GlassApp, sport: Boolean, p: Plate, white: Boolean, s: Float, small: Boolean, modifier: Modifier) {
    val st = app.settings
    val ink = if (white) Color(0xFF111114) else Color.White
    val sel = if (white) Color(0xFF111114) else Color.White
    if (small) { Box(modifier.padding(top = (34 * s).dp).width((330 * s).dp).height((44 * s).dp).plate(p, CircleShape, s)); return }
    val tabs = listOfNotNull("Home", "Live TV".takeIf { st.menuLive && !st.kidsMode }, "My List".takeIf { st.menuLibrary && !st.kidsMode }, "Sport".takeIf { sport && st.menuLive && !st.kidsMode })
    Row(modifier.padding(top = (16 * s).dp).plate(p, CircleShape, s).padding((4 * s).dp)) {
        tabs.forEachIndexed { i, name ->
            Text(name, color = if (i > 0) ink else if (white) Color.White else Ds.Ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.clip(CircleShape).then(if (i == 0) Modifier.background(sel) else Modifier).padding(horizontal = (15 * s).dp, vertical = (7 * s).dp))
        }
    }
}

/** A row that starts over Home's foot: its name, and its cards as far as they show. */
@Composable
private fun LookRow(name: String, small: Boolean, s: Float, cards: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().height((145 * s).dp).clipToBounds().padding(start = (EDGE * s).dp)) {
        if (!small) Text(name, color = Color.White, fontSize = (16 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.height(((if (small) 4 else 9) * s).dp))
        // (Its cards go on past the picture's foot, as the page does.)
        Row(Modifier.layout { m, c ->
            val r = m.measure(Constraints())
            layout(c.maxWidth, minOf(r.height, c.maxHeight)) { r.place(0, 0) }
        }, horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) { cards() }
    }
}

@Composable
private fun LookCard(url: String, w: Float, h: Float, s: Float, over: @Composable BoxScope.() -> Unit = {}) {
    Box(Modifier.size((w * s).dp, (h * s).dp).clip(RoundedCornerShape((13 * s).dp)).background(LocalTheme.current.surfaceHi)) {
        if (url.isNotBlank()) AsyncImage(url, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        over()
    }
}

@Composable
private fun LookWide(cards: List<Pair<String, Float>>, accent: Color, s: Float) {
    for (i in 0..3) {
        val (url, along) = cards.getOrNull(i) ?: ("" to -1f)
        LookCard(url, 215f, 121f, s) {
            if (along > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding((10 * s).dp).height((4 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.34f))) {
                Box(Modifier.fillMaxWidth(along.coerceIn(0f, 1f)).fillMaxHeight().background(accent))
            }
        }
    }
}

@Composable
private fun LookLive(live: List<LiveHome.Airing>, small: Boolean, s: Float) {
    for (a in live.take(4)) {
        LookCard(a.art, 215f, 121f, s) {
            if (a.art.isBlank() && a.logo.isNotBlank()) AsyncImage(a.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.align(Alignment.Center).size((90 * s).dp, (54 * s).dp))
            Box(Modifier.align(Alignment.TopStart).padding((9 * s).dp).clip(RoundedCornerShape((4 * s).dp)).background(LocalAccent.current).padding(horizontal = (7 * s).dp, vertical = (3 * s).dp)) {
                if (small) Spacer(Modifier.size((26 * s).dp, (10 * s).dp)) else Text("LIVE", color = Color.White, fontSize = (10 * s).sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LookPosters(list: List<HeroItem>, wide: Boolean, rank: Boolean, small: Boolean, s: Float) {
    for (i in 0..(if (wide) 3 else 8)) {
        val it = list.getOrNull(i)
        LookCard(if (wide) sized(it?.background.orEmpty(), "w780") else sized(it?.poster.orEmpty(), if (small) "w185" else "w342"), if (wide) 215f else 100f, if (wide) 121f else 150f, s) {
            if (rank) Box(Modifier.fillMaxWidth().height((60 * s).dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))) {
                if (!small) RawText("${i + 1}", color = Color.White, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = (9 * s).dp, top = (5 * s).dp))
            }
        }
    }
}

@Composable
private fun BoxScope.LookDock(app: GlassApp, apps: List<Art>, n: Int, live: Boolean, p: Plate, white: Boolean, hc: Boolean, colorOnFocus: Boolean, small: Boolean, s: Float) {
    val st = app.settings
    val (w, h) = dockTile(n)
    val shape = RoundedCornerShape((13 * s).dp)
    val round = RoundedCornerShape((DOCK_RADIUS * s).dp)
    val ink = if (white) Ds.Ink else Color.White
    val tiles = dockTiles(apps.indices.map { "$it" }, live && st.menuLive && !st.kidsMode, st.showFolder && !st.kidsMode, st.folderPos, n, false).take(n)
    val gap = (DOCK_INNER - n * w) / (n - 1)
    val wide = if (tiles.size >= n) DOCK_INNER else tiles.size * w + (tiles.size - 1).coerceAtLeast(0) * gap
    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (DOCK_FOOT * s).dp).width(((wide + 2 * DOCK_PAD) * s).dp).height((dockHeight(n) * s).dp)
        .clip(round).background(p.dock).border((1 * s).dp, p.edge, round), contentAlignment = Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy((gap * s).dp)) {
            for (k in tiles) Box(Modifier.size((w * s).dp, (h * s).dp).clip(shape).background(p.tile).then(if (hc) Modifier.border((1.5f * s).dp, Color.White, shape) else Modifier), contentAlignment = Alignment.Center) {
                val art = k.toIntOrNull()?.let { apps.getOrNull(it) }
                if (art != null) {
                    val crop = art.bmp.width > art.bmp.height * 1.3f && !art.transparent
                    // At rest, as the dock itself: in one colour with "Colour on focus", and on white tiles.
                    val filter = if (!colorOnFocus && !white) null else if (!art.transparent) grayscale else if (white) blackGlyph else whiteGlyph
                    Image(art.bmp, null, colorFilter = filter, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(if (crop) 0.dp else (8 * s).dp))
                } else if (!small) Row(verticalAlignment = Alignment.CenterVertically) {
                    LineIcon(if (k == DOCK_LIVE) TV_PATH else GRID_PATH, Modifier.size((17 * s).dp), ink)
                    Spacer(Modifier.width((6 * s).dp))
                    Text(if (k == DOCK_LIVE) "Live TV" else "All apps", color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}
