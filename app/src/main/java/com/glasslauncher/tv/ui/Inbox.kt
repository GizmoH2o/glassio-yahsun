package com.glasslauncher.tv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The Alerts page, behind the top bar's bell: what's still on to go to, what's coming up (followed matches and shows,
 * Live TV's Following), what was told earlier today or came while alerts were quiet (AlertCentre), and a Glassio update.
 * A dot on the bell while there's something you haven't seen.
 */
object Inbox {
    enum class Part(val title: String) { ON("Still on"), NEXT("Coming up"), EARLIER("Earlier"), GLASSIO("Glassio") }

    /** One line: what, the line under it, when (0: not said), a picture, its id (for seen), what OK does. */
    class Entry(val part: Part, val title: String, val sub: String, val at: Long, val picture: String, val id: String,
                val title2: HeroItem? = null, val update: Boolean = false, val whatsNew: Boolean = false, val airing: com.glasslauncher.tv.live.LiveHome.Airing? = null,
                /** The picture is a channel's logo: shown whole. */ val logo: Boolean = false, val told: com.glasslauncher.tv.live.AlertBridge.Told? = null)

    /** OK on the What's new line: Home shows the sheet. */
    val openWhatsNew = mutableStateOf(false)

    val entries = mutableStateOf<List<Entry>>(emptyList())
    /** A line not seen yet (the bell's dot). */
    val unseen = mutableStateOf(false)
    /** The page is up: what comes now is seen. */
    @Volatile internal var open = false
    private fun sp(c: Context) = c.getSharedPreferences("glass_inbox", Context.MODE_PRIVATE)

    /**
     * Whether two lines are one showing: the same channel, or another copy of it (the same name), starting together.
     * What's told and what's followed may call the show itself different names. Pure.
     */
    fun oneShowing(channel: Int, name: String, start: Long, channel2: Int, name2: String, start2: Long): Boolean =
        start > 0 && kotlin.math.abs(start - start2) < 60_000L && (channel >= 0 && channel == channel2 || name.isNotBlank() && name.trim().equals(name2.trim(), true))

    /** Reads it all again (off the main thread). */
    fun load(app: GlassApp): List<Entry> {
        val out = ArrayList<Entry>()
        val now = System.currentTimeMillis()
        val told = runCatching { com.glasslauncher.tv.live.AlertBridge.told(app) }.onFailure { com.glasslauncher.tv.data.Glog.w("Alerts", it) }.getOrDefault(emptyList())
        val followed = ArrayList<com.glasslauncher.tv.live.LiveMatchGroup>()
        if (!app.settings.kidsMode) runCatching {
            val f = com.glasslauncher.tv.live.LiveHome.following(app)
            val all = listOfNotNull(f.spot) + f.also + f.next + f.shows
            // One line a match: the same one on six channels (each calling it something else) was six lines.
            val sorted = all.distinctBy { "${it.channel}:${it.start}" }.sortedBy { it.start }
            val groups = sorted.associateWith { com.glasslauncher.tv.live.LiveMatchGroup.of(it.title, it.start) }
            for (b in bundle(sorted) { x, y -> groups[x]?.same(groups[y], null) == true }.take(6)) {
                val a = b.first()
                val on = a.start <= now && now < a.end
                if (!on && (a.start < now || a.start - now > 12 * 3_600_000L)) continue
                groups[a]?.let { followed += it }
                val where = if (b.size > 1) "${a.channelName} +${b.size - 1}" else a.channelName
                out += Entry(if (on) Part.ON else Part.NEXT, a.title, listOf(if (on) a.score.trim() else if (a.remind) Lang.tr("Reminder") else "", where).filter { it.isNotBlank() }.joinToString("  ·  "),
                    a.start, a.art.ifBlank { a.logo }, "live:${a.channel}:${a.start}", airing = a, logo = a.art.isBlank())
            }
        }
        val episodes = HashSet<String>()
        for (t in told) {
            // A match or a show that's on has its line above, a match's with the score as it is now.
            if (t.on && out.any { e -> e.airing?.let { oneShowing(it.channel, it.channelName, it.start, t.channel, t.name, t.start) } == true }) continue
            if (t.on && com.glasslauncher.tv.live.LiveMatchGroup.of(t.title, t.at)?.let { g -> followed.any { it.same(g, null) } } == true) continue
            episodes += t.title
            out += Entry(if (t.on) Part.ON else Part.EARLIER, t.title, t.line, t.at, t.picture.ifBlank { t.logo }, t.id, logo = t.picture.isBlank(), told = t)
        }
        for (a in app.shelf.airing.value) {
            val at = a.episode.released
            if (at > now || now - at > 2 * 24 * 3_600_000L || a.item.name in episodes || app.settings.kidsMode) continue
            out += Entry(Part.EARLIER, a.item.name, Lang.tr("New episode") + "  ·  S${a.episode.season} E${a.episode.episode}" + a.episode.title.takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty(),
                at, a.item.background.ifBlank { a.item.poster }, "ep:${a.item.key}:${a.episode.season}:${a.episode.episode}", title2 = a.item)
        }
        // This version's news, for a week after the update.
        if (now - app.settings.whatsNewAt < 7 * 24 * 3_600_000L && !app.settings.whatsNewPopup) {
            val v = app.updater.current
            out += Entry(Part.GLASSIO, "Glassio $v", Lang.tr("OK to see what's new"), 0, "", "whatsnew:$v", whatsNew = true)
        }
        app.updater.available.value?.let { r ->
            out += Entry(Part.GLASSIO, "Glassio ${r.version}", Lang.tr("OK to install"), 0, "", "update:${r.version}", update = true)
        }
        val list = Part.entries.flatMap { p -> out.filter { it.part == p }.let { l -> if (p == Part.EARLIER) l.sortedByDescending { it.at } else l } }
        val seen = sp(app).getStringSet("seen", emptySet()) ?: emptySet()
        // (One shown on the screen as it came was seen there.)
        unseen.value = !open && list.any { it.id !in seen && it.told?.seen != true }
        return list
    }

    /** Something was told or kept: read again (background thread). */
    fun again(app: GlassApp) { entries.value = load(app); if (open) seen(app) }

    /** Opened: everything on it counts as seen. */
    fun seen(c: Context) {
        sp(c).edit().putStringSet("seen", entries.value.map { it.id }.toSet()).apply()
        unseen.value = false
    }
}

/** [items] in bundles of those [same] says go together, each with the first it met, in their order. Pure. */
internal fun <T> bundle(items: List<T>, same: (T, T) -> Boolean): List<List<T>> {
    val out = ArrayList<MutableList<T>>()
    for (x in items) out.firstOrNull { same(it.first(), x) }?.add(x) ?: out.add(mutableListOf(x))
    return out
}

/** Keeps the page current while Home is up (every few minutes), for the bell's dot. */
@Composable
fun InboxWatch(app: GlassApp) {
    LaunchedEffect(Unit) {
        while (true) {
            Inbox.entries.value = withContext(Dispatchers.IO) { Inbox.load(app) }
            delay(5 * 60_000L)
        }
    }
}

/** When a line's from: the time, with its day when that isn't today. */
private fun saidAt(at: Long): String {
    fun day(t: Long) = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(java.util.Date(t))
    return if (at <= 0) "" else if (day(at) == day(System.currentTimeMillis())) Dates.time(at) else java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(at)) + " " + Dates.time(at)
}

/** The Alerts page, over Home (Back closes it); OK on a line goes there. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun InboxPanel(app: GlassApp, s: Float, onTitle: (HeroItem) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val th = LocalTheme.current
    androidx.activity.compose.BackHandler { onClose() }
    androidx.compose.runtime.DisposableEffect(Unit) { Inbox.open = true; onDispose { Inbox.open = false } }
    LaunchedEffect(Unit) {
        Inbox.entries.value = withContext(Dispatchers.IO) { Inbox.load(app) }
        Inbox.seen(ctx)
    }
    val first = remember { FocusRequester() }
    val list = Inbox.entries.value
    LaunchedEffect(list.isNotEmpty()) { delay(60); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(th.bg.copy(alpha = 1f)), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.width((720 * s).dp).fillMaxHeight()
                // The arrows stay on the page: they walked out into Home under it, which went on moving, and Back then
                // went to Home instead of closing it.
                .focusProperties { @Suppress("DEPRECATION") exit = { FocusRequester.Cancel } }.focusGroup()
                .verticalScroll(rememberScrollState()).padding(top = (44 * s).dp, bottom = (40 * s).dp),
        ) {
            Text("Alerts", color = th.ink, fontSize = (30 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = (10 * s).dp))
            if (list.isEmpty()) {
                Text("Nothing yet today. Matches and shows starting, goals, new episodes and anything that needs you show here.", color = th.text2, fontSize = (13 * s).sp,
                    modifier = Modifier.padding((10 * s).dp).focusRequester(first).focusable())
            }
            list.forEachIndexed { i, e ->
                if (i == 0 || list[i - 1].part != e.part)
                    Text(e.part.title, color = th.text2, fontSize = (13 * s).sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = (10 * s).dp, top = ((if (i == 0) 16 else 22) * s).dp, bottom = (5 * s).dp))
                AlertLine(s, e, if (i == 0) Modifier.focusRequester(first) else Modifier) {
                    when {
                        e.update -> app.updater.install()
                        e.whatsNew -> { onClose(); Inbox.openWhatsNew.value = true }
                        e.title2 != null -> { onClose(); onTitle(e.title2) }
                        e.airing != null -> Handoff.live(ctx, e.airing)
                        e.told != null -> { onClose(); e.told.open() }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertLine(s: Float, e: Inbox.Entry, modifier: Modifier, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val th = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val round = Ds.R_ROW
    Row(
        modifier.fillMaxWidth().height((58 * s * textGrow()).dp).onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick)
            .clip(RoundedCornerShape((round * s).dp)).background(if (focused) th.sel else Color.Transparent).padding(horizontal = (10 * s).dp),
        horizontalArrangement = Arrangement.spacedBy((14 * s).dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        // Its plate is dark in every look: a logo, mostly light, is gone on a light one.
        Box(Modifier.width((71 * s).dp).height((40 * s).dp).clip(RoundedCornerShape((Ds.R_CARD * s).dp)).background(Color(0xFF27323A)), contentAlignment = Alignment.Center) {
            val t = e.told
            if (t != null && t.homeLogo.isNotBlank() && t.awayLogo.isNotBlank()) Row(Modifier.fillMaxSize()) {
                for ((logo, colour) in listOf(t.homeLogo to t.homeColor, t.awayLogo to t.awayColor)) {
                    val c = Color(colour)
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(c.red * 0.45f, c.green * 0.45f, c.blue * 0.45f)), contentAlignment = Alignment.Center) {
                        AsyncImage(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.size((25 * s).dp))
                    }
                }
            } else if (e.picture.isNotBlank()) AsyncImage(sized(e.picture, "w342"), null, contentScale = if (e.logo) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize().padding(if (e.logo) (6 * s).dp else 0.dp))
            // Glassio's own news and updates: its icon.
            else if (e.whatsNew || e.update) AsyncImage(remember { ctx.packageManager.getApplicationIcon(ctx.packageName) }, null,
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding((4 * s).dp))
            else RawText(e.title.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }, color = Color.White, fontSize = (15 * s).sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f)) {
            RawText(e.title, color = if (focused) th.selInk else th.ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.sub.isNotBlank()) RawText(e.sub, color = if (focused) th.selInk.copy(alpha = 0.7f) else th.text2, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RawText(saidAt(e.at), color = if (focused) th.selInk.copy(alpha = 0.7f) else th.text2, fontSize = (12.5f * s).sp, maxLines = 1)
    }
}
