package com.glasslauncher.tv.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.glasslauncher.tv.data.StreamLinks
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

/*
 * More info › Where to watch: a card for each place that has the title (what's on now first and wide, then your channels
 * that have it later, your recordings, its other apps), every showing by day in a panel, and Tell me when it's nowhere.
 */

/** One card of the section. */
internal sealed interface WhereCard {
    val key: String
    /** On now on a channel. */
    class Now(val a: LiveHome.Airing) : WhereCard { override val key get() = "ch:${a.channel}" }
    /** Later on a channel: its next showing, and how many [more] it has. */
    class Later(val a: LiveHome.Airing, val more: Int) : WhereCard { override val key get() = "ch:${a.channel}" }
    class Recorded(val a: LiveHome.Airing) : WhereCard { override val key get() = "rec:${a.recording}" }
    class App(val link: StreamLinks.Link) : WhereCard { override val key get() = "app:${link.service}" }
    /** Every showing, in the panel. */
    class All(val showings: Int) : WhereCard { override val key get() = "all" }
    /** Nowhere: told of once it is ([on]: asked for). */
    class Tell(val on: Boolean) : WhereCard { override val key get() = "tell" }
}

/** At most this many channels that only have it later get a card: the rest is in All showings. */
internal const val WHERE_LATER = 3

/** The section's cards at [now]; [tell]: null when it can't be offered. Pure. */
internal fun whereCards(airings: List<LiveHome.Airing>, recorded: List<LiveHome.Airing>, apps: List<StreamLinks.Link>, now: Long, tell: Boolean?): List<WhereCard> {
    val alive = airings.filter { it.end > now }
    val on = alive.filter { it.onNow(now) }.distinctBy { it.channel }
    val later = alive.filter { a -> on.none { it.channel == a.channel } }.groupBy { it.channel }.values.take(WHERE_LATER)
        .map { l -> WhereCard.Later(l.minBy { it.start }, l.size - 1) }
    return buildList {
        on.forEach { add(WhereCard.Now(it)) }
        addAll(later)
        recorded.forEach { add(WhereCard.Recorded(it)) }
        apps.forEach { add(WhereCard.App(it)) }
        if (alive.size > on.size + later.size) add(WhereCard.All(alive.size))
        if (isEmpty() && tell != null) add(WhereCard.Tell(tell))
    }
}

/** "Today", "Tonight", "Tomorrow", else the weekday. In English, but the weekday in the language on. */
internal fun whereDay(start: Long, now: Long): String {
    val a = Calendar.getInstance().apply { timeInMillis = now }
    val b = Calendar.getInstance().apply { timeInMillis = start }
    fun same() = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    if (same()) return if (b.get(Calendar.HOUR_OF_DAY) >= 18) "Tonight" else "Today"
    a.add(Calendar.DAY_OF_YEAR, 1)
    if (same()) return "Tomorrow"
    return SimpleDateFormat("EEEE", Lang.locale()).format(Date(start)).replaceFirstChar { it.uppercase() }
}

/** The panel's rows by day: what's on now under its own heading, then each day's, by start. Pure but for the clock's zone. */
internal fun whereDays(airings: List<LiveHome.Airing>, now: Long): List<Pair<String, LiveHome.Airing>> =
    airings.filter { it.end > now }.sortedWith(compareBy({ !it.onNow(now) }, { it.start }))
        .map { (if (it.onNow(now)) "On now" else whereDay(it.start, now)) to it }

/** What a card's OK (and holding it) does, for the line under the row. In English. */
internal fun whereHint(c: WhereCard, now: Long): String = when (c) {
    is WhereCard.Now -> if (LiveHome.canStartOver(c.a, now)) "OK to watch · Hold OK to start over, record and more" else "OK to watch · Hold OK to record and more"
    is WhereCard.Later -> if (c.a.remind) "OK takes the reminder off · Hold OK to record and more" else "OK for a reminder · Hold OK to record and more"
    is WhereCard.Recorded -> if (c.a.part >= 0f) "OK to go on watching" else "OK to watch"
    is WhereCard.App -> "OK opens it in its app"
    is WhereCard.All -> "Every time and channel, by day"
    is WhereCard.Tell -> ""
}

/** Test only (am start --es where_test now|one|none|off): made-up places, on whichever title's page; nothing real is set. */
internal val WhereTest = mutableStateOf("")

internal fun whereTestAirings(kind: String, name: String): List<LiveHome.Airing> {
    val now = System.currentTimeMillis()
    val h = 3600_000L
    fun a(ch: Int, channel: String, start: Long, ep: String, country: String = "US") = LiveHome.Airing().apply {
        channel_(ch, channel, country); title = name; sub = ep; this.start = start; end = start + h
    }
    return when (kind) {
        "now" -> listOf(a(-1, "Harbour Drama", now - 34 * 60_000L, "S2 E3 Low Tide"), a(-1, "Harbour Drama", now + 2 * h, "S2 E4 Fog Signal"),
            a(-2, "Harbour Drama West Coast Network", now + 3 * h, "S2 E3 Low Tide and the Long Way Home to Port"), a(-2, "Harbour Drama West Coast Network", now + 27 * h, "S2 E4 Fog Signal"),
            a(-3, "Northern Films", now + 24 * h, "S1 E1 First Light", "CA"), a(-3, "Northern Films", now + 48 * h, "", "CA"))
        "one" -> listOf(a(-2, "Harbour West", now + 3 * h, "S2 E3 Low Tide"))
        else -> emptyList()
    }
}

private fun LiveHome.Airing.channel_(id: Int, name: String, tag: String) { channel = id; channelName = name; country = tag }

internal fun whereTestRecorded(kind: String): List<LiveHome.Airing> = if (kind != "now") emptyList() else listOf(LiveHome.Airing().apply {
    recording = "test"; channelName = "City 24"; sub = "S2 E2 The Lamp Room"; part = 0.35f; leftMs = 34 * 60_000L; start = System.currentTimeMillis() - 24 * 3600_000L
})

/** The section's cards, under its heading: a row, or one slim line when there's a single place and it isn't on now. */
@Composable
internal fun WhereRow(cards: List<WhereCard>, picture: String, s: Float, entry: RowEntry, up: FocusRequester, down: FocusRequester,
    onHold: (LiveHome.Airing) -> Unit, onOk: (WhereCard) -> Unit) {
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }
    val grow = textGrow()
    val one = cards.singleOrNull()?.takeIf { it !is WhereCard.Now }
    if (one != null) {
        Box(Modifier.padding(start = (EDGE * s).dp, top = (5 * s).dp, bottom = (5 * s).dp)) {
            SlimPlace(one, now, s, Modifier.focusRequester(entry.req).nav(up, down, FocusRequester.Cancel, FocusRequester.Cancel),
                onLong = (one as? WhereCard.Later)?.let { { onHold(it.a) } }) { onOk(one) }
        }
        return
    }
    var picked by remember { mutableStateOf("") }
    PrimeRow(state = entry.state, contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (5 * s).dp, bottom = (6 * s).dp),
        horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
        itemsIndexed(cards, key = { _, c -> c.key }) { i, c ->
            val at = entry.of(i).nav(up, down, edge(i == 0), edge(i == cards.lastIndex))
                .onFocusChanged { if (it.isFocused) picked = c.key else if (picked == c.key) picked = "" }
            val long: (() -> Unit)? = when (c) { is WhereCard.Now -> { { onHold(c.a) } }; is WhereCard.Later -> { { onHold(c.a) } }; else -> null }
            PlaceCard(c, picture, now, s, grow, at, long) { onOk(c) }
        }
    }
    // What OK does on the one selected (its line is always there: the rows under it stay where they are).
    val on = cards.firstOrNull { it.key == picked }
    Text(on?.let { whereHint(it, now) } ?: " ", color = Text2, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = (EDGE * s).dp, end = (EDGE * s).dp))
}

@Composable
private fun PlaceCard(c: WhereCard, picture: String, now: Long, s: Float, grow: Float, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    val soft = if (focused) th.selInk.copy(alpha = 0.7f) else Text2
    val wide = c is WhereCard.Now
    val words = 212 * s * grow
    Row(
        modifier.width((if (wide) words + 188 * s else if (c is WhereCard.All) 150 * s * grow else words).dp).height((124 * s * grow).dp)
            .onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, radius = 12f, grow = if (wide) 1.03f else 1.05f, apple = false)
            .background(if (focused) th.sel else th.surface),
    ) {
        if (c is WhereCard.Now) Box(Modifier.width((188 * s).dp).fillMaxHeight().background(th.surfaceHi)) {
            Art(c.a.art.ifBlank { picture }, 420, 280)
            Text("ON NOW", color = Color.White, fontSize = (11.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.padding((8 * s).dp).clip(RoundedCornerShape((4 * s).dp)).background(OnNowRed).padding(horizontal = (7 * s).dp, vertical = (2 * s).dp))
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = (14 * s).dp, vertical = (12 * s).dp), verticalArrangement = Arrangement.SpaceBetween) {
            when (c) {
                is WhereCard.Now -> {
                    ChannelHead(c.a, focused, ink, s)
                    Big(remember(c.a) { episodeOf(c.a) }.ifEmpty { c.a.title }, ink, s)
                    Column(verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        Line((now - c.a.start) / (c.a.end - c.a.start).coerceAtLeast(1).toFloat(), if (focused) OnNowRed else ink, ink, s)
                        Small(LiveHome.left(c.a.end - now), soft, s)
                    }
                }
                is WhereCard.Later -> {
                    ChannelHead(c.a, focused, ink, s)
                    Column {
                        Big(Lang.tr(whereDay(c.a.start, now)) + "  " + LiveHome.time(c.a.start), ink, s)
                        remember(c.a) { episodeOf(c.a) }.takeIf { it.isNotEmpty() }?.let { Small(it, soft, s) }
                    }
                    Mark(c.a.record, c.a.remind, if (c.more <= 0) "" else if (c.more == 1) Lang.tr("1 more showing") else Lang.tr("${c.more} more showings"), soft, s)
                }
                is WhereCard.Recorded -> {
                    val ep = remember(c.a) { episodeOf(c.a) }
                    ChannelHead(c.a, focused, ink, s, Lang.tr("Recording"))
                    Big(ep.ifEmpty { c.a.channelName }, ink, s)
                    val at = Lang.tr("Recorded") + " " + SimpleDateFormat("d MMM", Lang.locale()).format(Date(c.a.start))
                    Column(verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        if (c.a.part >= 0f) Line(c.a.part, ink, ink, s)
                        Small(if (c.a.part >= 0f) LiveHome.left(c.a.leftMs) else at, soft, s)
                    }
                }
                is WhereCard.App -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                        ServiceIcon(c.link.pkg, s * 2.5f)
                        Name(c.link.service, ink, s)
                    }
                    Column { Big(Lang.tr("Streaming"), ink, s); Small(Lang.tr("Opens in its own app"), soft, s) }
                    Small(Lang.tr("Open"), soft, s)
                }
                is WhereCard.All -> {
                    LineIcon(MONTH, Modifier.size((20 * s).dp), ink)
                    Column { Big(Lang.tr("All showings"), ink, s); Small(Lang.tr("${c.showings} in your guide"), soft, s) }
                }
                is WhereCard.Tell -> {}
            }
        }
    }
}

/** The only place, in one line: its logo, what it has, and what OK does. */
@Composable
private fun SlimPlace(c: WhereCard, now: Long, s: Float, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    val soft = if (focused) th.selInk.copy(alpha = 0.7f) else Text2
    val grow = textGrow()
    Row(
        modifier.width((500 * s * grow).dp).height((68 * s * grow).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, radius = 12f, grow = 1.03f, apple = false).background(if (focused) th.sel else th.surface).padding(horizontal = (16 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((14 * s).dp),
    ) {
        val a = (c as? WhereCard.Later)?.a ?: (c as? WhereCard.Recorded)?.a
        when {
            a != null -> ChannelPlate(a, focused, s * 1.25f)
            c is WhereCard.App -> ServiceIcon(c.link.pkg, s * 3f)
            else -> Glyph(SearchIcon.BELL, ink, 22f, s)
        }
        val ep = a?.let { remember(it) { episodeOf(it) } }.orEmpty()
        val (big, small) = when (c) {
            is WhereCard.Later -> c.a.channelName to listOf(Lang.tr(whereDay(c.a.start, now)) + "  " + LiveHome.time(c.a.start), ep).filter { it.isNotEmpty() }.joinToString("  ·  ")
            is WhereCard.Recorded -> ep.ifEmpty { Lang.tr("Your recording") } to listOf(c.a.channelName, if (c.a.part >= 0f) LiveHome.left(c.a.leftMs) else "").filter { it.isNotEmpty() }.joinToString("  ·  ")
            is WhereCard.App -> c.link.service to Lang.tr("Opens in its own app")
            is WhereCard.Tell -> if (c.on) Lang.tr("You'll be told when it's on") to Lang.tr("A reminder is set the first time your guide has it")
                else Lang.tr("Not on your channels yet") to Lang.tr("Get a reminder the first time your guide has it")
            else -> "" to ""
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((2 * s).dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) { Big(big, ink, s) }
                if (c is WhereCard.Later && c.a.country.isNotEmpty()) { Spacer(Modifier.width((6 * s).dp)); CountryTag(c.a.country, s, onLight = onLightPlate(th, focused)) }
            }
            if (small.isNotEmpty()) Small(small, soft, s)
        }
        Text(when (c) {
            is WhereCard.Later -> if (c.a.remind) "Reminder set" else "Remind me"
            is WhereCard.Recorded -> if (c.a.part >= 0f) "Resume" else "Watch"
            is WhereCard.Tell -> if (c.on) "Don't tell me" else "Tell me"
            else -> "Open"
        }, color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Something on now, as every channels' guide marks it: the same red whatever the accent (white words read on it). */
private val OnNowRed = Color(0xFFC8232C)
private const val MONTH = "M5 6h14v14H5z M5 10.5h14 M9 3.5v4 M15 3.5v4"

private fun episodeOf(a: LiveHome.Airing): String = LiveHome.episodeWords(a.episode.ifEmpty { a.sub })

@Composable
private fun Big(t: String, ink: Color, s: Float) = RawText(t, color = ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Small(t: String, soft: Color, s: Float) = RawText(t, color = soft, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Name(t: String, ink: Color, s: Float, modifier: Modifier = Modifier) =
    RawText(t, color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun Line(part: Float, fill: Color, ink: Color, s: Float) =
    Box(Modifier.fillMaxWidth().height((4 * s).dp).clip(Ds.Pill).background(ink.copy(alpha = 0.22f))) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().clip(Ds.Pill).background(fill))
    }

/** What's set for a showing (a reminder, a recording), else [plain]. (Not the showing itself: it's the same one after a change, so this wouldn't be drawn again.) */
@Composable
private fun Mark(record: Boolean, remind: Boolean, plain: String, soft: Color, s: Float) {
    if (!record && !remind) { Small(plain.ifEmpty { " " }, soft, s); return }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
        if (record) Box(Modifier.size((8 * s).dp).clip(CircleShape).background(Red)) else Glyph(SearchIcon.BELL, soft, 13f, s)
        Small(Lang.tr(if (record) "Will record" else "Reminder set"), soft, s)
    }
}

/** The channel's logo and name with its country; [say]: something else in the name's place. */
@Composable
private fun ChannelHead(a: LiveHome.Airing, focused: Boolean, ink: Color, s: Float, say: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChannelPlate(a, focused, s)
        Spacer(Modifier.width((8 * s).dp))
        Name(say.ifEmpty { a.channelName }, ink, s, Modifier.weight(1f, fill = false))
        if (say.isEmpty() && a.country.isNotEmpty()) { Spacer(Modifier.width((6 * s).dp)); CountryTag(a.country, s, onLight = onLightPlate(LocalTheme.current, focused)) }
    }
}

/** A channel's logo on a ground it reads on; without one, its first letters. */
@Composable
private fun ChannelPlate(a: LiveHome.Airing, focused: Boolean, s: Float) {
    val th = LocalTheme.current
    val ctx = LocalContext.current
    val plate = if (a.logo.isEmpty()) null else LogoPlate.remembered(a.logo)
    var failed by remember(a.logo) { mutableStateOf(a.logo.isEmpty()) }
    Box(Modifier.width((42 * s).dp).height((28 * s).dp).clip(RoundedCornerShape((6 * s).dp))
        .background(if (plate != null && !failed) Color(plate.color) else (if (focused) th.selInk else th.ink).copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        if (failed) RawText(initials(a.channelName), color = if (focused) th.selInk else th.ink, fontSize = (11.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        else AsyncImage(remember(a.logo) { ImageRequest.Builder(ctx).data(a.logo).size(160, 100).build() }, null, contentScale = ContentScale.Fit, onError = { failed = true },
            modifier = Modifier.fillMaxSize().padding(horizontal = (4 * s).dp, vertical = (3 * s).dp))
    }
}

/** "HD" for Harbour Drama, "CI" for City. Pure. */
internal fun initials(name: String): String {
    val w = name.split(' ').filter { it.firstOrNull()?.isLetterOrDigit() == true }
    return (if (w.size > 1) "${w[0][0]}${w[1][0]}" else w.firstOrNull()?.take(2).orEmpty()).uppercase()
}

/**
 * Every showing of a title on your channels, by day, at the right of its page: OK watches what's on, and sets or takes
 * off a reminder on the rest; holding it has the recording and the rest. [set]: a reminder (true) or a recording changed.
 */
internal class ShowingsDialog(val name: String, val airings: List<LiveHome.Airing>, val scale: Float,
    val watch: (LiveHome.Airing) -> Unit, val hold: (LiveHome.Airing, changed: () -> Unit, show: (DialogState) -> Unit) -> Unit,
    val remind: (LiveHome.Airing, changed: () -> Unit) -> Unit) : DialogState

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ShowingsView(d: ShowingsDialog, onDismiss: () -> Unit) {
    val s = d.scale
    val th = LocalTheme.current
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }
    // (The rows as they were when it opened: none goes from under the selection.)
    val rows = remember(d) { whereDays(d.airings, System.currentTimeMillis()) }
    val marks = remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<DialogState?>(null) }
    val first = remember { FocusRequester() }
    val shape = RoundedCornerShape((18 * s).dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { focusFirst(first) }
        SheetEnter { enter ->
            Box(Modifier.fillMaxSize().padding((10 * s).dp), contentAlignment = Alignment.CenterEnd) {
                Column(enter.width((480 * s * textGrow()).dp).fillMaxHeight().clip(shape).background(sheetFill()).border(0.6.dp, th.rim, shape).padding(top = (18 * s).dp)) {
                    Text("All showings", color = th.ink, fontSize = (19 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = (28 * s).dp))
                    RawText(d.name, color = Text2, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = (28 * s).dp, end = (28 * s).dp, bottom = (8 * s).dp))
                    // Room over the selection for its day's heading.
                    val over = with(LocalDensity.current) { (34 * s).dp.toPx() }
                    val under = with(LocalDensity.current) { (16 * s).dp.toPx() }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides remember(over, under) { KeepInView(over, under) }) {
                        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(start = (14 * s).dp, end = (14 * s).dp, bottom = (16 * s).dp)) {
                            itemsIndexed(rows, key = { _, r -> r.second.key() }) { i, (day, a) ->
                                Column {
                                    if (i == 0 || rows[i - 1].first != day) Text(day, color = Text2, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = (14 * s).dp, top = (10 * s).dp, bottom = (4 * s).dp))
                                    ShowingLine(a, now, marks.intValue, s, (if (i == 0) Modifier.focusRequester(first) else Modifier)
                                        .nav(if (i == 0) FocusRequester.Cancel else null, if (i == rows.lastIndex) FocusRequester.Cancel else null, FocusRequester.Cancel, FocusRequester.Cancel),
                                        onLong = { d.hold(a, { marks.intValue++ }) { menu = it } }) {
                                        if (a.onNow(System.currentTimeMillis())) { onDismiss(); d.watch(a) } else d.remind(a) { marks.intValue++ }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        DialogHost(menu) { menu = null }
    }
}

@Composable
private fun ShowingLine(a: LiveHome.Airing, now: Long, @Suppress("UNUSED_PARAMETER") marks: Int, s: Float, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    val soft = if (focused) th.selInk.copy(alpha = 0.7f) else Text2
    val grow = textGrow()
    val on = a.onNow(now)
    Row(modifier.fillMaxWidth().height((46 * s * grow).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onClick = onClick)
        .clip(RoundedCornerShape((10 * s).dp)).background(if (focused) th.sel else Color.Transparent).padding(horizontal = (14 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
        Name(if (on) LiveHome.left(a.end - now) else LiveHome.time(a.start), ink, s, Modifier.width((82 * s * grow).dp))
        ChannelPlate(a, focused, s)
        val ep = remember(a) { episodeOf(a) }
        Column(Modifier.weight(1f)) {
            if (ep.isNotEmpty()) Name(ep, ink, s)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) { if (ep.isEmpty()) Name(a.channelName, ink, s) else RawText(a.channelName, color = soft, fontSize = (11.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (a.country.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(a.country, s, onLight = onLightPlate(th, focused)) }
            }
        }
        if (a.record || a.remind) Mark(a.record, a.remind, "", ink, s)
        else if (on) Small(Lang.tr("Watch"), ink, s)
        else if (focused) Small(Lang.tr("Remind me"), ink, s)
    }
}
