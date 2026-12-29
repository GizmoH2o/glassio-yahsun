package com.glasslauncher.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.FollowDay
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.LiveMatchCentre
import com.glasslauncher.tv.live.LiveNames
import com.glasslauncher.tv.live.LivePopular
import com.glasslauncher.tv.live.LiveTeamInfo
import com.glasslauncher.tv.live.SportDay
import com.glasslauncher.tv.live.Xtream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Following's pages over the tabs: one team's (a league's, a show's) in its colour, choosing who to follow, and the
 * first time, a few well-known teams to start with.
 */

/** Draws the page on top (HomeScreen, over its tabs); Back goes to the one before, then to the tab. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FollowHost(app: GlassApp, still: Boolean) {
    PageLayer(FollowHere.pages.lastOrNull(), still) { ask ->
        key(ask) {
            val top = FollowHere.pages.lastOrNull() == ask
            var dialog by remember { mutableStateOf<DialogState?>(null) }
            BackHandler(enabled = top && dialog == null) { FollowHere.close() }
            // The focus stays here: the tab is still drawn under it. (Closing, it's let go.)
            Box(Modifier.fillMaxSize().themeGround().focusProperties {
                canFocus = FollowHere.pages.lastOrNull() == ask
                exit = { if (FollowHere.pages.lastOrNull() == ask) FocusRequester.Cancel else FocusRequester.Default }
            }.focusGroup()) {
                val first = remember { FocusRequester() }
                when (ask) {
                    is FollowAsk.Team -> TeamPage(app, ask.term, first) { dialog = it }
                    FollowAsk.More -> FollowMore(app, first) { dialog = it }
                    FollowAsk.First -> FollowFirst(app, first, null, 68f) { FollowHere.close() }
                    FollowAsk.All -> FollowingPage(app, first, null, embedded = false, over = true) { dialog = it }
                }
                if (ask != FollowAsk.All) LaunchedEffect(Unit) { focusFirst(first) }
            }
            DialogHost(dialog) { dialog = null }
        }
    }
}

// MARK: - A team's page

private const val T_MATCHES = "Matches"
private const val T_TABLE = "Table"
private const val T_RESULTS = "Results"
private const val T_STATS = "Match stats"
private const val T_LINEUPS = "Lineups"
private const val T_REPLAYS = "Replays"

private const val HERO = 224f

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TeamPage(app: GlassApp, term: String, first: FocusRequester, menu: (DialogState) -> Unit) {
    val s = LocalScale.current
    val g = textGrow()
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    val now = nowTicking()
    val rev = FollowStore.marks.intValue + FollowStore.changed.intValue
    val kit = FollowStore.kit.value
    val kind = kit?.kind(term) ?: LivePopular.Kind.TEAM
    val show = kind == LivePopular.Kind.SHOW
    /** Races: sessions, not matches. */
    val races = kind == LivePopular.Kind.LEAGUE && LivePopular.league(term)?.sport == "Motorsport"
    val color = kit?.color(term) ?: SportDay.sportColor("")
    val ones = followed(now)
    val one = ones?.firstOrNull { it.term == term }
    var panel by remember { mutableStateOf<SportDay.Game?>(null) }
    val actions = followActions(app, menu) { panel = it }

    // Its league's page: the table, results, the match's stats (these again while it plays).
    var info by remember { mutableStateOf<LiveTeamInfo.Info?>(null) }
    val playing = one?.live?.isNotEmpty() == true
    val quiet = remember(rev, term) { !show && LiveHome.spoilerFree(ctx, term) }
    // (Its scores shown again: read again, now with the table and the results.)
    if (!show) LaunchedEffect(term, playing, quiet) {
        while (true) {
            withContext(Dispatchers.IO) { runCatching { LiveHome.teamInfo(app, term) }.getOrNull() }?.let { info = it }
            if (!playing) break
            delay(120_000)
        }
    }
    val recording = remember(rev, term) { LiveHome.recordsMatches(ctx, term) }
    val known = info?.takeIf { !quiet }

    val tabs = ArrayList<String>()
    tabs += T_MATCHES
    if (known != null) {
        if (known.table.isNotEmpty()) tabs += T_TABLE
        if (known.results.isNotEmpty()) tabs += T_RESULTS
        if (known.stats.isNotEmpty()) tabs += T_STATS
        if (known.homeLineup.isNotEmpty() || known.awayLineup.isNotEmpty()) tabs += T_LINEUPS
    }
    if (one?.more?.isNotEmpty() == true) tabs += T_REPLAYS
    var tab by remember { mutableStateOf(T_MATCHES) }
    val on = if (tab in tabs) tab else T_MATCHES
    fun label(x: String) = when (x) {
        T_MATCHES -> if (show) "Episodes" else if (races) "Sessions" else T_MATCHES
        T_REPLAYS -> if (show) "Repeats" else T_REPLAYS
        else -> x
    }

    val tabReq = remember { FocusRequester() }
    val listReq = remember { FocusRequester() }
    val listState = rememberLazyListState()
    /** The row the remote is on; -1 above the rows. */
    var row by remember { mutableStateOf(-1) }
    val rowsIn = when (on) { T_MATCHES -> one?.ahead?.size ?: 0; T_REPLAYS -> one?.more?.size ?: 0; T_TABLE -> known?.table?.size ?: 0; T_RESULTS -> known?.results?.size ?: 0; T_STATS -> known?.stats?.size ?: 0; else -> 2 }
    val tall = if (on == T_TABLE) 32.5f * g else if (on == T_STATS) 42f * g else 54f * g + 6f
    // A long list: the team's colour slides up, for more of it.
    val away = row > 0 && rowsIn * tall > 240f
    val k = animateFloatAsState(if (away) 1f else 0f, tween(if (still) 0 else 320, easing = Motion.EaseOut), label = "team")
    val unit = with(LocalDensity.current) { s.dp.toPx() }
    val lift = HERO - 14f
    /** The row ▼ goes to: the first; in the table, the team's own (seen as it opens). */
    val entry = if (on == T_TABLE) known?.table?.indexOfFirst { it.mine }?.coerceAtLeast(0) ?: 0 else 0
    LaunchedEffect(on, entry) { listState.scrollToItem(if (entry > 4) entry - 2 else 0) }

    val stop = { FollowStore.pick(app, term); FollowHere.close(); FollowStore.stopped.intValue++; Unit }
    val more = {
        menu(MenuDialog(term, buildList {
            one?.now?.game?.let { x -> if (x.channels.size > 1) add("Channels" to { panel = x }) }
            add("Also called" to {
                menu(TextEntry("Also called", LiveHome.alsoCalled(ctx, term), "Other names it has in the guide, with commas between them") { names ->
                    scope.launch {
                        withContext(Dispatchers.IO) { LiveHome.setAlsoCalled(app, term, names) }
                        toast(ctx, "Names saved")
                        FollowStore.changed.intValue++
                    }
                })
            })
            add("Stop following" to stop)
        }, picture = kit?.crests?.get(term).orEmpty(), card = true, shape = MenuArt.BADGE))
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        // Its colour, its crest as large as it goes, its name, how it stands and what to do about it.
        Box(Modifier.fillMaxWidth().height((HERO * s).dp).graphicsLayer { translationY = -lift * k.value * unit }.background(Color(color)).clipToBounds()) {
            val crest = kit?.crests?.get(term).orEmpty()
            if (crest.isNotEmpty()) Box(Modifier.offset((625 * s).dp, (-20 * s).dp).requiredSize((310 * s).dp)) { SportCrest(crest, term, color, 310f, s) }
            val name = if (term.length <= 12) 62f else if (term.length <= 18) 50f else if (term.length <= 26) 38f else 30f
            Column(Modifier.padding(start = (48 * s).dp).width((580 * s).dp).height((150 * s).dp), verticalArrangement = Arrangement.Bottom) {
                RawText(term, color = Color.White, fontSize = fixed(name), lineHeight = fixed(name * 1.04f), letterSpacing = fixed(-name * 0.02f), fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // (A show's line ends with its channel.)
                ChannelWords(if (one == null) "" else statusLine(one, now), if (show) one?.now?.game?.a?.country.orEmpty() else "", Color.White, 16f, s, Modifier.padding(top = (3 * s).dp), weight = FontWeight.Bold)
            }
            Row(Modifier.offset((48 * s).dp, (162 * s).dp).onUpDown(up = { true }, down = { runCatching { (if (tabs.size > 1) tabReq else listReq).requestFocus() }; true }).stopAtRowEnd()) {
                val x = one?.now?.game
                val list = ArrayList<Triple<String, Boolean, () -> Unit>>()
                if (x != null) list += Triple(if (x.onAir(now)) "Watch" else if (x.reminded) "Reminder set" else "Remind me", x.onAir(now)) { actions.ok(x) }
                list += Triple(if (show) (if (recording) "Recording every episode" else "Record every episode") else if (races) (if (recording) "Recording every session" else "Record every session")
                    else if (recording) "Recording every match" else "Record every match", false) {
                    scope.launch {
                        withContext(Dispatchers.IO) { LiveHome.setRecordsMatches(app, term, !recording) }
                        toast(ctx, if (!recording) (if (show) "Recording every episode · $term" else if (races) "Recording every session · $term" else "Recording every match · $term") else "Reminders only · $term")
                        FollowStore.changed.intValue++
                    }
                }
                if (kind == LivePopular.Kind.TEAM) scoresChoice(ctx, term, menu) { FollowStore.changed.intValue++; MatchArtRev.value.intValue++ }.let { (l, go) -> list += Triple(l, false, go) }
                list += Triple("More", false, more)
                list.forEachIndexed { i, (l, play, go) -> HeroButton(l, s, g.coerceAtMost(1.25f), if (i == 0) Modifier.focusRequester(first) else Modifier, play = play, onLong = if (i == 0) one?.now?.game?.let { x -> { actions.more(x) } } else null, onClick = go) }
            }
        }

        // The page's parts, then the one on.
        Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).padding(top = (HERO * s).dp).graphicsLayer { translationY = -lift * k.value * unit }) {
            Row(Modifier.padding(start = (48 * s).dp, top = (13 * s).dp).height((30 * s * g).dp).onUpDown(up = { runCatching { first.requestFocus() }; true }, down = { runCatching { listReq.requestFocus() }; true })) {
                tabs.forEach { x -> key(x) { TabWord(label(x), x == on, s, if (x == on) Modifier.focusRequester(tabReq) else Modifier) { tab = x } } }
            }
            Spacer(Modifier.height((13 * s).dp))
            // As tall as it is with the colour slid away: what's below the screen's edge isn't lost, the rows come up.
            Box(Modifier.fillMaxWidth().height(((540f - 14f - 26f - 30f * g) * s).dp).onFocusChanged { if (!it.hasFocus) row = -1 }) {
                val rowMod: (Int) -> Modifier = { i ->
                    (if (i == entry) Modifier.focusRequester(listReq) else Modifier).then(if (i == 0) Modifier.onUpDown(up = { runCatching { (if (tabs.size > 1) tabReq else first).requestFocus() }; true }) else Modifier)
                        .onFocusChanged { if (it.isFocused) row = i }
                }
                val held = remember(unit, tall) { HeldAt(tall * unit) }
                CompositionLocalProvider(LocalBringIntoViewSpec provides held) {
                    if (one == null) TeamSkeleton(s, g, still)
                    else LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, bottom = (30 * s).dp),
                        verticalArrangement = Arrangement.spacedBy(((if (on == T_TABLE || on == T_STATS) 0 else 6) * s).dp)) {
                        when (on) {
                            T_MATCHES -> {
                                if (one.ahead.isEmpty()) item { QuietRow(if (show) "Nothing in the next 7 days. Episodes show here as soon as they're in the guide."
                                    else if (races) "No sessions in the next 7 days. They show here as soon as they're in the guide."
                                    else "No matches in the next 7 days. They show here as soon as they're in the guide.", s, g, rowMod(0)) }
                                itemsIndexed(one.ahead, key = { i, m -> m.game?.key ?: "f:${m.start}:$i" }) { i, m ->
                                    MatchRow(term, m, show, now, rev, s, g, rowMod(i), onLong = { m.game?.let { actions.more(it) } }) {
                                        val x = m.game
                                        if (x != null) actions.ok(x) else toast(ctx, "You'll get a reminder once its channel is listed")
                                    }
                                }
                            }
                            T_REPLAYS -> itemsIndexed(one.more, key = { i, a -> "m$i:" + a.key() }) { i, a ->
                                val live = a.onNow(now)
                                PlateRow(s, g, rowMod(i), onLong = { actions.more(ctx, scope, a) }, onClick = { if (a.onNow(System.currentTimeMillis())) actions.watch(a) else actions.toggle(a, true) }) { ink, soft ->
                                    Cell(if (live) Lang.tr("On now") else dayAndTime(a.start, now), 180f, s, soft)
                                    Cell(a.title, 0f, s, ink, bold = true)
                                    ChannelWords(a.channelName, a.country, soft, 15f, s, Modifier.width((190 * s).dp).padding(end = (12 * s).dp))
                                    Cell(Lang.tr(if (live) "Watch" else if (a.remind) "Reminder set" else "Remind me"), 120f, s, ink, bold = true, end = true)
                                }
                            }
                            T_TABLE -> {
                                item(key = "head") { TableLine(s, g, "", Lang.tr("Team"), known!!.columns.map { Lang.tr("table:$it").removePrefix("table:") }, mine = false, head = true, Modifier) }
                                itemsIndexed(known!!.table, key = { i, _ -> "t$i" }) { i, r ->
                                    if (r.rank == 0) TableLine(s, g, "", r.team, emptyList(), mine = false, head = true, rowMod(i)) else TableLine(s, g, r.rank.toString(), r.team, r.numbers.toList(), r.mine, head = false, rowMod(i))
                                }
                            }
                            T_RESULTS -> itemsIndexed(known!!.results, key = { i, _ -> "r$i" }) { i, x ->
                                PlateRow(s, g, rowMod(i), onLong = null, onClick = {}) { ink, soft ->
                                    Cell(Dates.shortDay(x.start), 180f, s, soft)
                                    Cell(if (x.other.isEmpty()) x.score.ifEmpty { x.title } else x.other + " " + Lang.tr(if (x.home) "at home" else "away"), 0f, s, ink, bold = true)
                                    if (x.own.isNotEmpty()) {
                                        Cell(Lang.tr(if (x.won > 0) "Won" else if (x.won < 0) "Lost" else "Drawn"), 90f, s, soft, end = true)
                                        Cell(x.own, 100f, s, ink, bold = true, end = true)
                                    }
                                }
                            }
                            T_STATS -> {
                                item(key = "names") {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = (18 * s).dp).height((28 * s * g).dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        RawText(known!!.homeName, color = t.ink, fontSize = (15 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        RawText(known.awayName, color = t.ink, fontSize = (15 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                val x = one.now?.game
                                itemsIndexed(known!!.stats, key = { i, _ -> "st$i" }) { i, st -> StatLine(st, x?.homeColor ?: color, x?.awayColor ?: SportDay.sportColor(""), s, g, rowMod(i)) }
                            }
                            else -> {
                                val sides = listOf(known!!.homeName to known.homeLineup, known.awayName to known.awayLineup).filter { it.second.isNotEmpty() }
                                itemsIndexed(sides, key = { i, _ -> "l$i" }) { i, (name, who) ->
                                    var f by remember { mutableStateOf(false) }
                                    Column(rowMod(i).fillMaxWidth().onFocusChanged { f = it.isFocused }.tvPress {}.clip(RoundedCornerShape((11 * s).dp)).background(if (f) t.sel else sportCard()).padding(horizontal = (18 * s).dp, vertical = (12 * s).dp)) {
                                        RawText(name, color = if (f) t.selInk else t.ink, fontSize = (15 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        RawText(who, color = if (f) t.selInk else t.ink, fontSize = (14 * s).sp, lineHeight = (20 * s).sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = (3 * s).dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    panel?.let { x -> ChannelsPanel(x, now, rev, actions) { panel = null } }
}

/** "Live now, 2–1 against Chelsea, 63'"; "Next: Brighton away, Tuesday 7:45 PM". */
private fun statusLine(o: FollowDay.One, now: Long): String {
    val m = o.now ?: return Lang.tr("Nothing listed yet")
    val g = m.game
    if (g != null && g.live) {
        val live = Lang.tr("Live now")
        if (o.kind == LivePopular.Kind.SHOW) return live + ", " + g.a.channelName
        val score = FollowDay.score(g, m.home)
        val what = if (m.other.isEmpty()) (if (score.isEmpty() || !g.versus) matchWords(m) else g.homeShort + " " + score + " " + g.awayShort)
            else if (score.isEmpty()) "v " + m.other else score + " " + Lang.tr("against") + " " + m.other
        return listOf(live, what, if (g.hidden) Lang.tr("Scores hidden") else g.clock).filter { it.isNotEmpty() }.joinToString(", ")
    }
    if (o.kind == LivePopular.Kind.SHOW) return Lang.tr("Next") + ": " + dayAndTime(m.start, now) + (g?.let { ", " + it.a.channelName } ?: "")
    return Lang.tr("Next") + ": " + matchWords(m) + ", " + dayAndTime(m, now)
}

@Composable
private fun TabWord(name: String, on: Boolean, s: Float, modifier: Modifier, onShow: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else if (on) t.ink else t.text2
    // Moving onto a word shows its part: no OK needed.
    Box(modifier.fillMaxHeight().onFocusChanged { focused = it.isFocused; if (it.isFocused) onShow() }.tvPress(onClick = onShow).clip(RoundedCornerShape(50)).background(if (focused) t.sel else Color.Transparent).padding(horizontal = (12 * s).dp)
        .drawBehind { if (on && !focused) { val h = 2.5f * s * density; drawRoundRect(ink, Offset(0f, size.height - h), Size(size.width, h), CornerRadius(h / 2)) } }, contentAlignment = Alignment.Center) {
        Text(name, color = ink, fontSize = (15 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A row of a team's page on its own plate. */
@Composable
private fun PlateRow(s: Float, g: Float, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit, content: @Composable RowScope.(ink: Color, soft: Color) -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().height((54 * s * g).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onClick = onClick).clip(RoundedCornerShape((11 * s).dp))
        .background(if (focused) t.sel else sportCard()).padding(horizontal = (18 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        content(if (focused) t.selInk else t.ink, if (focused) t.selInk.copy(alpha = 0.78f) else t.text2)
    }
}

/** Words of a row: [width] 0 takes the room that's left. */
@Composable
private fun RowScope.Cell(text: String, width: Float, s: Float, ink: Color, bold: Boolean = false, end: Boolean = false) =
    RawText(text, color = ink, fontSize = (15 * s).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = if (end) TextAlign.End else TextAlign.Start, modifier = (if (width == 0f) Modifier.weight(1f) else Modifier.width((width * s).dp)).padding(end = (if (end) 0 else 12 * s).toFloat().dp))

@Composable
private fun QuietRow(text: String, s: Float, g: Float, modifier: Modifier) = PlateRow(s, g, modifier, {}, {}) { ink, _ ->
    Text(text, color = ink, fontSize = (14 * s).sp, lineHeight = (17 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
}

@Composable
private fun MatchRow(term: String, m: FollowDay.Match, show: Boolean, now: Long, rev: Int, s: Float, g: Float, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    rev.hashCode()
    val x = m.game
    PlateRow(s, g, modifier, onLong, onClick) { ink, soft ->
        Cell(if (m.live) Lang.tr("Live now") else if (LiveHome.day(m.start, now) == "Today") Lang.tr("Today") + (if (m.timed) " " + dayAndTime(m, now) else "") else dayAndTime(m, now), 180f, s, soft)
        val score = if (x != null && x.live) FollowDay.score(x, m.home) else ""
        val name = if (show) x?.a?.episode?.ifEmpty { null } ?: x?.a?.title ?: term else matchWords(m)
        Cell(if (score.isEmpty()) name else if (m.other.isNotEmpty()) "$name, $score" else x!!.homeShort + " " + score + " " + x.awayShort, 0f, s, ink, bold = true)
        if (x == null) Cell(Lang.tr("Channel not listed yet"), 240f, s, soft, end = true)
        else {
            ChannelWords(x.a.channelName, x.a.country, soft, 15f, s, Modifier.width((190 * s).dp).padding(end = (12 * s).dp), after = if (x.channels.size > 1) "+${x.channels.size - 1}" else "")
            Cell(Lang.tr(if (x.onAir(now)) "Watch" else if (x.recorded) "Recording set" else if (x.reminded) "Reminder set" else "Remind me"), 120f, s, ink, bold = true, end = true)
        }
    }
}

@Composable
private fun TableLine(s: Float, g: Float, rank: String, team: String, numbers: List<String>, mine: Boolean, head: Boolean, modifier: Modifier) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else if (mine || !head) t.ink else t.text2
    val line = t.ink.copy(alpha = 0.1f)
    Row((if (modifier == Modifier) Modifier else modifier.onFocusChanged { focused = it.isFocused }.tvPress {}).fillMaxWidth().height((32.5f * s * g).dp)
        .clip(RoundedCornerShape((8 * s).dp)).background(if (focused) t.sel else if (mine) sportCardOn() else Color.Transparent)
        .drawBehind { if (!focused && !mine) drawLine(line, Offset(8 * s * density, size.height), Offset(size.width - 8 * s * density, size.height), 1f) }
        .padding(horizontal = (18 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        val weight = if (mine) FontWeight.ExtraBold else FontWeight.SemiBold
        RawText(rank, color = if (focused) ink else t.text2, fontSize = (14 * s).sp, fontWeight = weight, maxLines = 1, modifier = Modifier.width((38 * s).dp))
        RawText(team, color = ink, fontSize = (14 * s).sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        numbers.forEach { n -> RawText(n, color = ink, fontSize = ((if (head) 12.5f else 14f) * s).sp, fontWeight = weight, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width((74 * s).dp)) }
    }
}

/** One of the match's numbers: each side's, and a bar shared between them. */
@Composable
private fun StatLine(st: LiveTeamInfo.Stat, home: Int, away: Int, s: Float, g: Float, modifier: Modifier) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else t.ink
    val share = LiveMatchCentre.share(st.home, st.away).coerceIn(0.02f, 0.98f)
    val light = if (focused) !t.light else t.light
    val a = Color(FollowDay.bar(home, light))
    val b = Color(FollowDay.bar(away, light))
    Column(modifier.fillMaxWidth().height((42 * s * g).dp).onFocusChanged { focused = it.isFocused }.tvPress {}.clip(RoundedCornerShape((9 * s).dp)).background(if (focused) t.sel else Color.Transparent).padding(horizontal = (18 * s).dp), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth()) {
            RawText(st.home, color = ink, fontSize = (15 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.width((100 * s).dp))
            Text(st.name, color = ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            RawText(st.away, color = ink, fontSize = (15 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, textAlign = TextAlign.End, modifier = Modifier.width((100 * s).dp))
        }
        Canvas(Modifier.padding(top = (4 * s).dp).fillMaxWidth().height((6 * s).dp)) {
            val gap = 4 * s * density
            val w = (size.width - gap) * share
            drawRoundRect(a, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2))
            drawRoundRect(b, Offset(w + gap, 0f), Size(size.width - gap - w, size.height), CornerRadius(size.height / 2))
        }
    }
}

/** The rows' shapes while the guide is read. */
@Composable
private fun TeamSkeleton(s: Float, g: Float, still: Boolean) {
    val card = sportCard()
    val word = sportCardOn()
    val p = loadingPulse(still)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = Lang.tr("Loading…") }) {
        val u = s * density
        for (i in 0 until 5) {
            val y = i * (54f * g + 6f)
            fun pill(c: Color, x: Float, dy: Float, w: Float, h: Float, r: Float) = drawRoundRect(c, Offset(x * u, (y + dy) * u), Size(w * u, h * u), CornerRadius(r * u))
            val c = word.copy(alpha = word.alpha * (0.45f + 0.55f * p()))
            pill(card, EDGE, 0f, 960f - 2 * EDGE, 54f * g, 11f)
            pill(c, EDGE + 18, 27f * g - 6f, 104f, 12f, 5f)
            pill(c, EDGE + 210, 27f * g - 6f, 150f - i * 12f, 12f, 5f)
            pill(c, 822f, 27f * g - 6f, 80f, 12f, 5f)
        }
    }
}

// MARK: - Who to follow

/** A team as offered: what's followed is [term], with its [also] names in the guide. */
private class Offer(val term: String, val name: String, val also: String, val crest: String, val color: Int)

/** A league's teams: the best known first, then the others from A to Z. */
private fun offers(league: LivePopular.League, listed: List<LiveTeamInfo.Listed>): List<Offer> {
    val byCrest = listed.associateBy { it.crest.substringAfterLast("/500/") }
    val soccer = league.espn.startsWith("soccer/")
    val top = league.teams.map { p -> val l = byCrest[p.crest.substringAfterLast("/500/")]; l?.id to Offer(p.term, p.short, "", p.crest, l?.color ?: 0) }
    val had = top.mapNotNull { it.first }.toSet()
    val rest = listed.filter { it.id !in had }.map { l ->
        // Its full name when the guide's other names for it are known, else the short one the guide more likely has.
        val term = if (!soccer || LiveNames.known(Xtream.fold(l.name)) != null) l.name else l.short
        Offer(term, if (soccer && l.name.length <= 15) l.name else l.short, if (!soccer && ' ' in l.nick) l.nick else "", l.crest, l.color)
    }.sortedBy { it.name.lowercase() }
    return top.map { it.second } + rest
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FollowMore(app: GlassApp, first: FocusRequester, menu: (DialogState) -> Unit) {
    val s = LocalScale.current
    val g = textGrow()
    val t = LocalTheme.current
    val unit = with(LocalDensity.current) { s.dp.toPx() }
    val still = LocalReduceMotion.current
    // The order they're in as the page opens: following one doesn't move them under you.
    val leagues = remember { LivePopular.ordered(americas(), FollowStore.kit.value?.terms.orEmpty()) }
    var at by remember { mutableStateOf(leagues[0]) }
    var lists by remember { mutableStateOf<Map<String, List<Offer>>>(emptyMap()) }
    LaunchedEffect(at) {
        val l = at
        if (l.espn.isEmpty() || l.name in lists) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { LiveHome.leagueTeams(app, l, false) }
        if (saved.isNotEmpty()) lists = lists + (l.name to offers(l, saved))
        else {
            delay(250)      // passing over it on the way to another: not asked for
            val got = withContext(Dispatchers.IO) { LiveHome.leagueTeams(app, l, true) }
            lists = lists + (l.name to offers(l, got))
        }
    }
    val teams = lists[at.name] ?: if (at.espn.isEmpty()) offers(at, emptyList()) else null
    val barReq = remember { FocusRequester() }
    val gridReq = remember { FocusRequester() }
    val searchReq = remember { FocusRequester() }
    val gridState = rememberLazyGridState()
    LaunchedEffect(at) { gridState.scrollToItem(0) }
    FollowStore.kit.value.hashCode()

    val byName = {
        menu(TextEntry("Follow a team or a show", "", "Every match and episode in the guide shows here, with reminders when it starts.") { typed ->
            val name = typed.trim()
            if (name.isNotEmpty()) { if (FollowStore.follows(name)) toast(app, "Following $name") else FollowStore.pick(app, name) }
        })
    }
    Column(Modifier.fillMaxSize().padding(top = (28 * s).dp)) {
        Row(Modifier.fillMaxWidth().padding(start = (48 * s).dp, end = (EDGE * s).dp).height((36 * s * g).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Follow more", color = t.ink, fontSize = (26 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.weight(1f))
            var f by remember { mutableStateOf(false) }
            Row(Modifier.width((260 * s).dp).height((34 * s * g).dp).focusRequester(searchReq).onUpDown(up = { true }, down = { runCatching { barReq.requestFocus() }; true }).nav(left = first)
                .onFocusChanged { f = it.isFocused }.tvPress(onClick = byName).clip(RoundedCornerShape(50)).background(if (f) t.sel else sportCard()).padding(horizontal = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                val ink = if (f) t.selInk else t.text2
                Canvas(Modifier.size((13 * s).dp)) {
                    val w = size.width * 0.13f
                    drawCircle(ink, size.width * 0.33f, Offset(size.width * 0.4f, size.height * 0.4f), style = Stroke(w))
                    drawLine(ink, Offset(size.width * 0.66f, size.height * 0.66f), Offset(size.width * 0.94f, size.height * 0.94f), w, StrokeCap.Round)
                }
                Spacer(Modifier.width((8 * s).dp))
                Text("Any team, league or show", color = ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxSize().padding(top = (16 * s).dp)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides remember(unit) { HeldAt(129f * unit) }) {
                LazyColumn(Modifier.padding(start = (EDGE * s).dp).width((206 * s).dp).fillMaxHeight(), contentPadding = PaddingValues(bottom = (40 * s).dp), verticalArrangement = Arrangement.spacedBy((4 * s).dp)) {
                    items(leagues, key = { it.name }) { l ->
                        val n = (if (FollowStore.follows(l.term)) 1 else 0) + (lists[l.name]?.map { it.term } ?: l.teams.map { it.term }).count { FollowStore.follows(it) }
                        LeagueLine(l.name, if (n > 0) n.toString() else "", l == at, s, g,
                            (if (l == at) Modifier.focusRequester(first) else Modifier).then(if (l == leagues[0]) Modifier.onUpDown(up = { runCatching { searchReq.requestFocus() }; true }) else Modifier).nav(left = FocusRequester.Cancel, right = barReq)) { at = l }
                    }
                }
            }
            Column(Modifier.padding(start = (16 * s).dp, end = (EDGE * s).dp).fillMaxSize()) {
                val l = at
                val whole = FollowStore.follows(l.term)
                var f by remember { mutableStateOf(false) }
                val ground = if (f) t.sel else if (whole) Color(l.color) else sportCard()
                val ink = if (f) t.selInk else if (whole) Color.White else t.ink
                Row(Modifier.fillMaxWidth().height((56 * s * g).dp).focusRequester(barReq).nav(left = first, right = FocusRequester.Cancel).onUpDown(up = { runCatching { searchReq.requestFocus() }; true }, down = { runCatching { gridReq.requestFocus() }; true })
                    .onFocusChanged { f = it.isFocused }.tvPress { FollowStore.pick(app, l.term, l.name, l.also) }.clip(RoundedCornerShape((12 * s).dp)).background(ground).padding(horizontal = (18 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    RawText(l.name, color = ink, fontSize = (19 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (whole) { Tick(ink, 13f, s); Spacer(Modifier.width((7 * s).dp)) }
                    Text(if (whole) "Following it all" else "Follow it all", color = ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                Spacer(Modifier.height((12 * s).dp))
                when {
                    teams == null -> PickSkeleton(s, still)
                    teams.isEmpty() -> Text(if (l.espn.isEmpty()) "Follow it all: everything of it in the guide shows on Following, with a reminder before it starts." else "Its teams can't be read right now. Follow it all, or type a team's name.",
                        color = t.text2, fontSize = (14.5f * s).sp, lineHeight = (20 * s).sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = (18 * s).dp, top = (6 * s).dp).width((460 * s).dp))
                    else -> CompositionLocalProvider(LocalBringIntoViewSpec provides remember(unit) { HeldAt(58f * unit) }) {
                        LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), gridState, contentPadding = PaddingValues(bottom = (40 * s).dp),
                            horizontalArrangement = Arrangement.spacedBy((12 * s).dp), verticalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                            items(teams.size, key = { l.name + ":" + teams[it].term + it }) { i ->
                                val o = teams[i]
                                PickCell(o.name, o.crest, o.color, FollowStore.follows(o.term), 70f, 14f, s, Modifier.fillMaxWidth().height((148 * s * (1f + (g - 1f) * 0.4f)).dp)
                                    .then(if (i == 0) Modifier.focusRequester(gridReq) else Modifier).nav(left = if (i % 4 == 0) first else null, right = if (i % 4 == 3) FocusRequester.Cancel else null)
                                    .then(if (i < 4) Modifier.onUpDown(up = { runCatching { barReq.requestFocus() }; true }) else Modifier)) { FollowStore.pick(app, o.term, o.name, o.also) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LeagueLine(name: String, count: String, on: Boolean, s: Float, g: Float, modifier: Modifier, onShow: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else if (on) t.ink else t.text2
    Row(modifier.fillMaxWidth().height((39 * s * g).dp).onFocusChanged { focused = it.isFocused; if (it.isFocused) onShow() }.tvPress(onClick = onShow).clip(RoundedCornerShape((10 * s).dp))
        .background(if (focused) t.sel else if (on) sportCardOn() else Color.Transparent).padding(horizontal = (12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        RawText(name, color = ink, fontSize = (15 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count.isNotEmpty()) RawText(count, color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A team to follow: its crest and name; followed (or chosen), on its own colour with a tick. */
@Composable
private fun PickCell(name: String, crest: String, color: Int, on: Boolean, size: Float, words: Float, s: Float, modifier: Modifier, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val card = if (t.light) 0xFFFFFFFF.toInt() else 0xFF1B1D22.toInt()
    val ground = if (focused) (if (t.light) 0xFF111114.toInt() else 0xFFFFFFFF.toInt()) else if (on && color != 0) color else card
    val ink = if (focused) t.selInk else if (on) (if (color != 0) Color.White else t.ink) else t.ink
    val said = if (on) name + ", " + Lang.tr("Following") else name
    Box(modifier.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = said }.tvPress(onClick = onClick).clip(RoundedCornerShape((11 * s).dp))
        .background(if (focused) t.sel else if (on && color != 0) Color(color) else if (on) sportCardOn() else sportCard())) {
        Column(Modifier.fillMaxSize().padding(horizontal = (6 * s).dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size((size * s).dp), contentAlignment = Alignment.Center) {
                if (crest.isNotEmpty()) SportCrest(crest, name, ground, size, s)
                else RawText(monogram(name), color = ink, fontSize = fixed(size * 0.36f), fontWeight = FontWeight.Black, maxLines = 1)
            }
            RawText(name, color = ink, fontSize = (words * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (7 * s).dp))
        }
        if (on) Box(Modifier.align(Alignment.TopEnd).padding((8 * s).dp)) { Tick(ink, 13f, s) }
    }
}

@Composable
private fun Tick(ink: Color, size: Float, s: Float) = Canvas(Modifier.size((size * s).dp)) {
    val w = this.size.width
    drawPath(Path().apply { moveTo(w * 0.08f, w * 0.55f); lineTo(w * 0.38f, w * 0.84f); lineTo(w * 0.94f, w * 0.18f) }, ink, style = Stroke(w * 0.19f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
private fun PickSkeleton(s: Float, still: Boolean) {
    val card = sportCard()
    val word = sportCardOn()
    val p = loadingPulse(still)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = Lang.tr("Loading…") }) {
        val u = s * density
        val w = (size.width - 36f * u) / 4
        val c = word.copy(alpha = word.alpha * (0.45f + 0.55f * p()))
        for (y in 0 until 3) for (x in 0 until 4) {
            val at = Offset(x * (w + 12f * u), y * 160f * u)
            drawRoundRect(card, at, Size(w, 148f * u), CornerRadius(11f * u))
            drawCircle(c, 32f * u, at + Offset(w / 2, 62f * u))
            drawRoundRect(c, at + Offset(w * 0.26f, 110f * u), Size(w * 0.48f, 12f * u), CornerRadius(5f * u))
        }
    }
}

/** A TV in America: its leagues first (by its time zone: many TVs elsewhere are set to US English). */
internal fun americas(): String = if (java.util.TimeZone.getDefault().id.startsWith("America/")) "US" else ""

/** Nothing followed yet: who do you support? [top]: where its teams start. [onClose]: Not now (false), or done. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FollowFirst(app: GlassApp, first: FocusRequester, toTabs: FocusRequester?, top: Float, onClose: (Boolean) -> Unit) {
    val s = LocalScale.current
    val g = textGrow()
    val t = LocalTheme.current
    val teams = remember { LivePopular.first(americas()) }
    var chosen by remember { mutableStateOf(listOf<String>()) }
    val doReq = remember { FocusRequester() }
    // Their colours, once their leagues' lists are on the TV.
    var colors by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(Unit) {
        val leagues = LivePopular.LEAGUES.filter { l -> l.teams.any { it in teams } }
        for (ask in listOf(false, true)) for (l in leagues) {
            val listed = withContext(Dispatchers.IO) { LiveHome.leagueTeams(app, l, ask) }.associateBy { it.crest.substringAfterLast("/500/") }
            colors = colors + l.teams.mapNotNull { p -> listed[p.crest.substringAfterLast("/500/")]?.let { p.name to it.color } }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxHeight.value / s
        val rows = ((room - top) / 116f).toInt().coerceIn(2, 4)
        val small = rows < 4
        Column(Modifier.padding(start = (48 * s).dp, top = (top * s).dp).width((310 * s).dp)) {
            val size = if (small) 36f else 48f
            Text("Who do you support?", color = t.ink, fontSize = (size * s).sp, lineHeight = (size * 1.04f * s).sp, fontWeight = FontWeight.Black, maxLines = 4)
            Text("Their games come first on Sport, and you get a reminder before each one.", color = t.text2, fontSize = (16 * s).sp, lineHeight = (22 * s).sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = (14 * s).dp, end = (30 * s).dp))
            Row(Modifier.padding(top = (22 * s).dp).focusGroup().onUpDown(up = { runCatching { toTabs?.requestFocus() }; true })) {
                SportPill(if (chosen.isEmpty()) "Not now" else "Follow ${chosen.size}", s, g * 1.15f, Modifier.focusRequester(doReq), on = chosen.isNotEmpty()) {
                    val picked = teams.filter { it.name in chosen }
                    picked.forEach { FollowStore.pick(app, it.term, it.name, tell = false) }
                    if (picked.isNotEmpty()) toast(app, "Following ${picked.joinToString(", ") { it.short }}")
                    onClose(picked.isNotEmpty())
                }
                SportPill("See them all", s, g * 1.15f, Modifier.nav(right = first)) { FollowHere.instead(FollowAsk.More, doReq) }
            }
        }
        Column(Modifier.padding(start = (390 * s).dp, top = (top * s).dp), verticalArrangement = Arrangement.spacedBy((10 * s).dp)) {
            for (r in 0 until rows) Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                for (i in r * 5 until (r * 5 + 5).coerceAtMost(teams.size)) {
                    val x = teams[i]
                    PickCell(x.short, x.crest, colors[x.name] ?: 0, x.name in chosen, 54f, 12f, s, Modifier.width((98 * s).dp).height((106 * s).dp)
                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier).nav(left = if (i % 5 == 0) doReq else null, right = if (i % 5 == 4) FocusRequester.Cancel else null)
                        .then(if (r == 0) Modifier.onUpDown(up = { runCatching { toTabs?.requestFocus() }; true }) else Modifier)) {
                        chosen = if (x.name in chosen) chosen - x.name else chosen + x.name
                    }
                }
            }
        }
    }
}
