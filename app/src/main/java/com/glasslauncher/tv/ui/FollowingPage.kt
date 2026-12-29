package com.glasslauncher.tv.ui

import android.view.KeyEvent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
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
import com.glasslauncher.tv.live.LivePopular
import com.glasslauncher.tv.live.SportDay

/*
 * Following: a card for each team and league in its own colour, the one you're on opened with its game, the score or
 * when it's next, and what to do about it; the shows you follow under them. On My List (its Following filter), in the
 * Sport tab with the Sport page off, and from Matchday. Its other pages are in FollowPages.kt.
 */

internal val FOLLOW_INK = Color(0xFF0B0C0F)

/** "Today", "Tomorrow", "Tuesday", then "Wed 6 Jan": in the language on. */
internal fun dayWord(at: Long, now: Long): String {
    val d = LiveHome.day(at, now)
    return if (d == "Today" || d == "Tomorrow") Lang.tr(d) else if (at - now < 6 * 24 * 3600_000L) Dates.weekday(at) else Dates.shortDay(at)
}

/** "Tuesday 7:45 PM"; today's by its time alone. The time stays on one line. */
internal fun dayAndTime(at: Long, now: Long): String {
    val time = LiveHome.time(at).replace(' ', '\u00A0')
    return if (LiveHome.day(at, now) == "Today") time else dayWord(at, now) + " " + time
}

/** The same for a match; its day alone while its time isn't set. */
internal fun dayAndTime(m: FollowDay.Match, now: Long): String = if (m.timed) dayAndTime(m.start, now) else dayWord(m.start, now)

/** "Brighton away", "Everton at home", "v Leeds" (where isn't known), "Newcastle v Leeds", "Abu Dhabi Grand Prix, Qualifying". */
internal fun matchWords(m: FollowDay.Match): String = when {
    m.other.isNotEmpty() -> when (m.home) { true -> m.other + " " + Lang.tr("at home"); false -> m.other + " " + Lang.tr("away"); null -> "v " + m.other }
    m.game != null -> if (m.game.versus) m.game.name else listOf(m.game.title, Lang.tr(m.game.part)).filter { it.isNotEmpty() }.joinToString(", ")
    else -> m.fixture?.title.orEmpty()
}

/** What a card says of its game. */
private class CardWords(
    /** 2–1, 7:45, Live; with AM or PM apart, smaller. */
    val big: String, val half: String,
    val against: String, val pill: String,
    /** Under it on a closed card. */
    val foot: String,
    val then: String,
    /** Nothing after it: its channels there instead. */
    val on: SportDay.Game? = null,
)

private fun cardWords(o: FollowDay.One, now: Long): CardWords {
    val m = o.now ?: return CardWords("", "", Lang.tr("Nothing listed yet"), "", "", Lang.tr("Games show here as soon as they're in the guide."))
    val g = m.game
    val against = if (m.other.isNotEmpty()) "v " + m.other
        else if (g == null) m.fixture?.title.orEmpty()
        else if (g.versus) { val sc = FollowDay.score(g, null); if (sc.isEmpty()) g.name else g.homeShort + " " + sc + " " + g.awayShort }
        else Lang.tr(g.part).ifEmpty { g.title }
    val then = o.then?.let { Lang.tr("Then") + " " + matchWords(it) + ", " + dayAndTime(it, now) }.orEmpty()
    if (g != null && g.live) {
        val until = Lang.tr("until ${LiveHome.time(g.a.end)}")
        val clock = if (g.hidden) Lang.tr("Scores hidden") else g.clock.ifEmpty { until }
        val more = o.ahead.count { !it.live && LiveHome.day(it.start, now) == "Today" }
        if (o.kind == LivePopular.Kind.LEAGUE && o.live.size > 1)
            return CardWords(Lang.tr("${o.live.size} live"), "", against, clock, if (more > 0) Lang.tr("$more more today") else "", then)
        val score = FollowDay.score(g, m.home)
        return if (score.isEmpty() || m.other.isEmpty() && g.versus && o.kind == LivePopular.Kind.TEAM) CardWords(Lang.tr("Live"), "", against, clock, clock, then)
            else CardWords(score, "", if (m.other.isEmpty()) g.name else against, clock, clock, then)
    }
    val t = if (m.timed) LiveHome.time(m.start).split(' ') else listOf("–:–")
    val soon = if (m.timed && m.start - now < 12 * 3600_000L) (if (m.start > now) LiveHome.until(m.start - now) else Lang.tr("about to start")) else dayWord(m.start, now)
    return CardWords(t[0], t.getOrNull(1).orEmpty(), against, soon, soon,
        then.ifEmpty { if (g == null) Lang.tr("Channel not listed yet") else "" }, g.takeIf { then.isEmpty() })
}

/** What the page of one followed is called. */
private fun pageName(o: String, kind: LivePopular.Kind): String = when {
    kind == LivePopular.Kind.TEAM -> "Team page"
    LivePopular.league(o)?.sport == "Motorsport" -> "All sessions"
    else -> "All matches"
}

private const val SHUT = 109f
private const val WIDE = 380f
private const val GAP = 10f

/** [first]: takes the focus as the page opens, or Down comes from above it. [embedded]: on My List, under its filters. */
@Composable
internal fun FollowingPage(app: GlassApp, first: FocusRequester, toTabs: FocusRequester?, embedded: Boolean,
    /** A page of its own over the tabs: it takes the focus itself. */
    over: Boolean = false, menu: (DialogState) -> Unit) {
    val s = LocalScale.current
    val g = textGrow()
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val now = nowTicking()
    val kit = FollowStore.kit.value
    val ones = followed(now)
    var panel by remember { mutableStateOf<SportDay.Game?>(null) }
    val actions = followActions(app, menu) { panel = it }
    val moreReq = remember { FocusRequester() }
    val showsReq = remember { FocusRequester() }

    // Stopped from its menu, a tile goes with the focus on it: the next of them takes it (the remote did nothing).
    val stopped = FollowStore.stopped.intValue
    val before = remember { stopped }
    LaunchedEffect(stopped) {
        if (stopped == before) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        val left = FollowStore.kit.value
        focusFirst(if (FollowStore.toShow && left != null && left.terms.any { left.kind(it) == LivePopular.Kind.SHOW }) showsReq else first)
    }

    // The loading shapes hold the focus; it's the first card's as they go (unless you had moved off them).
    val loading = kit == null || ones == null
    val waiting by rememberUpdatedState(loading)
    var onShapes by remember { mutableStateOf(false) }
    LaunchedEffect(loading) { if (!loading && onShapes) { onShapes = false; if (!over) focusFirst(first) } }

    if (kit != null && kit.terms.isEmpty()) {
        FollowFirst(app, first, toTabs, if (embedded) 20f else 14f) { followed ->
            if (followed) { FollowStore.toShow = false; FollowStore.stopped.intValue++ } else runCatching { toTabs?.requestFocus() }
        }
        return
    }
    val byTerm = remember(ones) { ones.orEmpty().associateBy { it.term } }
    val terms = kit?.terms.orEmpty()
    val teams = terms.filter { kit!!.kind(it) != LivePopular.Kind.SHOW }
    val shows = terms.filter { kit!!.kind(it) == LivePopular.Kind.SHOW }
    if (over) LaunchedEffect(loading) { focusFirst(if (!loading && FollowStore.toShow && shows.isNotEmpty()) showsReq else first) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val room = maxHeight.value / s
        val top = if (embedded) 20f else if (room > 520f) 40f else 11f
        val head = if (embedded) 0f else 30f * g + 14f
        val tile = (if (embedded) 72f else 88f) * (1f + (g - 1f) * 0.5f)
        val under = 24f * g + 8f + tile
        // The cards take what the shows leave them.
        val tall = (room - top - head - 20f - under - (if (embedded) 24f else 30f)).coerceIn(170f, 268f)
        if (!embedded) Row(Modifier.fillMaxWidth().padding(start = (EDGE * s).dp, end = ((EDGE - 8) * s).dp, top = (top * s).dp).height((30 * s * g).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Following", color = t.ink, fontSize = (24 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Spacer(Modifier.weight(1f))
            if (kit != null) SportPill("Follow more", s, g, Modifier.focusRequester(moreReq).nav(right = FocusRequester.Cancel).then(if (teams.isEmpty() && !loading) Modifier.focusRequester(first) else Modifier)
                .onUpDown(up = { runCatching { toTabs?.requestFocus() }; true }, down = { runCatching { (if (teams.isEmpty()) showsReq else first).requestFocus() }; true })) { FollowHere.more(moreReq) }
        }
        Box(Modifier.padding(top = ((top + head) * s).dp)) {
            if (loading) FollowSkeleton(s, tall, tile, 20f + 24f * g + 8f, Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) onShapes = true else if (waiting) onShapes = false }.onUpDown(up = { runCatching { toTabs?.requestFocus() }; true }))
            else if (teams.isNotEmpty() || embedded) FollowCards(app, teams, byTerm, kit!!, now, tall, s, first, embedded, actions, menu, { FollowStore.toShow = false; FollowStore.stopped.intValue++ },
                up = { runCatching { (if (embedded) toTabs else moreReq)?.requestFocus() } }, down = { if (shows.isNotEmpty()) runCatching { showsReq.requestFocus() } })
        }
        if (!loading && shows.isNotEmpty()) Column(Modifier.padding(top = ((if (teams.isEmpty() && !embedded) top + head else top + head + tall + 20f) * s).dp)) {
            Text("Shows", color = t.ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(start = (EDGE * s).dp).height((24 * s * g).dp))
            Spacer(Modifier.height((8 * s).dp))
            val firstShow = remember { FocusRequester() }
            // Back from a show's page: on that show.
            val last = FollowStore.show.takeIf { it in shows } ?: shows[0]
            val rowState = androidx.compose.foundation.lazy.rememberLazyListState(shows.indexOf(last))
            LazyRow(state = rowState, modifier = Modifier.fillMaxWidth().stopAtRowEnd().focusRequester(showsReq).focusRestorer(firstShow)
                .onUpDown(up = { runCatching { (if (teams.isEmpty() && !embedded) moreReq else first).requestFocus() }; true }, down = { true }),
                contentPadding = PaddingValues(horizontal = (EDGE * s).dp), horizontalArrangement = Arrangement.spacedBy((12 * s).dp)) {
                items(shows, key = { it }) { term ->
                    val here = remember { FocusRequester() }
                    ShowTile(term, byTerm[term], kit!!.color(term), now, s, tile, (if (term == last) Modifier.focusRequester(firstShow) else Modifier).focusRequester(here),
                        onLong = { menu(followMenu(ctx, app, term, menu, { FollowStore.toShow = true; FollowStore.stopped.intValue++ }) { FollowHere.open(FollowAsk.Team(term), here) }) }) { FollowStore.show = term; FollowStore.toShow = true; FollowHere.open(FollowAsk.Team(term), here) }
                }
            }
        }
    }
    panel?.let { x -> ChannelsPanel(x, now, FollowStore.marks.intValue, actions) { panel = null } }
}

/** What a game's buttons do, on Following's pages. */
@Composable
internal fun followActions(app: GlassApp, menu: (DialogState) -> Unit, channels: (SportDay.Game) -> Unit): SportActions {
    val ctx = LocalContext.current
    return SportActions(watch = { a -> Handoff.live(ctx, a) }, toggle = { a, remind -> FollowStore.toggle(app, a, remind) },
        past = { x -> pastGame(ctx, x) }, channels = channels, menu = menu)
}

/** Hold OK on one followed: its page, its scores, and stopping. */
internal fun followMenu(ctx: android.content.Context, app: GlassApp, term: String, menu: (DialogState) -> Unit, stopped: () -> Unit, openPage: () -> Unit): MenuDialog {
    val list = arrayListOf<Pair<String, () -> Unit>>("Open" to openPage)
    if (FollowStore.kit.value?.kind(term) == LivePopular.Kind.TEAM) list += scoresChoice(ctx, term, menu) { FollowStore.changed.intValue++; MatchArtRev.value.intValue++ }
    list += "Stop following" to { FollowStore.pick(app, term); stopped() }
    return MenuDialog(term, list, picture = FollowStore.kit.value?.crests?.get(term).orEmpty(), card = true, shape = MenuArt.BADGE)
}

/**
 * The cards: one thing to the remote, which it moves inside. ◀ ▶ go from card to card (and to an open card's second
 * button); held, from card to card. The one you're on opens where it is, the others make room.
 */
@Composable
private fun FollowCards(
    app: GlassApp, terms: List<String>, ones: Map<String, FollowDay.One>, kit: FollowKit, now: Long, tall: Float, s: Float, focus: FocusRequester,
    /** A last card to follow more (My List: no button of its own for it). */
    more: Boolean, actions: SportActions, menu: (DialogState) -> Unit, stopped: () -> Unit, up: () -> Unit, down: () -> Unit,
) {
    FollowStore.marks.intValue.hashCode()
    val ctx = LocalContext.current
    val still = LocalReduceMotion.current
    val unit = with(LocalDensity.current) { s.dp.toPx() }
    var inRow by remember { mutableStateOf(false) }
    // What's on first (or as they were followed); they don't change places while you're among them.
    val soonest = app.settings.followSoonest
    val best = if (soonest) FollowDay.order(terms.mapNotNull { ones[it] }).map { it.term } + terms.filter { it !in ones } else terms
    var held by remember { mutableStateOf(best) }
    val order = if (inRow && held.toSet() == terms.toSet()) held else best
    LaunchedEffect(order) { held = order }
    val count = order.size + if (more) 1 else 0
    val openTerm = FollowStore.open.value
    val at = (if (openTerm == "") order.size else order.indexOf(openTerm)).let { if (it in 0 until count) it else 0 }
    var second by FollowStore.second
    fun go(i: Int) { second = false; FollowStore.open.value = order.getOrNull(i) ?: "" }
    val cur = order.getOrNull(at)
    val game = cur?.let { ones[it]?.now?.game }
    val openPage = { FollowStore.toShow = false; cur?.let { FollowHere.open(FollowAsk.Team(it), focus) }; Unit }

    val slide = remember { Animatable(0f) }
    LaunchedEffect(at, count) {
        val to = FollowDay.slide(slide.targetValue, at, SHUT, if (at < order.size) WIDE else SHUT, GAP, 960f - 2 * EDGE)
        if (still) slide.snapTo(to) else slide.animateTo(to, tween(300, easing = Motion.EaseOut))
    }
    fun ok(page: Boolean) {
        if (cur == null) FollowHere.open(FollowAsk.More, focus)
        else if (page || game == null) openPage()
        else actions.ok(game)
    }
    val words = cur?.let { c -> ones[c]?.let { cardWords(it, now) } }
    Box(
        Modifier.fillMaxWidth().height((tall * s).dp).focusRequester(focus).onFocusChanged { inRow = it.isFocused }
            .semantics { contentDescription = if (cur == null) Lang.tr("Follow more") else listOf(cur, words?.big, words?.against, words?.pill).filter { !it.isNullOrEmpty() }.joinToString(", ") }
            .tvPress(onLong = { cur?.let { c -> menu(followMenu(ctx, app, c, menu, stopped, openPage)) } }, onKey = { ev ->
                val dir = ev.nativeKeyEvent.keyCode
                if (dir !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) false
                else {
                    if (ev.type == KeyEventType.KeyDown) when (dir) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> if (second) second = false else if (at > 0) go(at - 1)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> if (!second && game != null && ev.nativeKeyEvent.repeatCount == 0) second = true else if (at < count - 1) go(at + 1)
                        KeyEvent.KEYCODE_DPAD_UP -> up()
                        else -> down()
                    }
                    true
                }
            }) { ok(second) },
    ) {
        Row(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true).offset((EDGE * s).dp).graphicsLayer { translationX = -slide.value * unit },
            horizontalArrangement = Arrangement.spacedBy((GAP * s).dp)) {
            order.forEachIndexed { i, term ->
                key(term) {
                    FollowCard(term, ones[term], kit, now, i == at, inRow, second, tall, s, still, onPick = { go(i); runCatching { focus.requestFocus() } },
                        onButton = { page -> runCatching { focus.requestFocus() }; second = page; ok(page) })
                }
            }
            if (more) {
                val on = at == order.size && inRow
                val t = LocalTheme.current
                Box(Modifier.width((SHUT * s).dp).fillMaxHeight().clip(RoundedCornerShape((16 * s).dp)).background(if (on) t.sel else sportCard())
                    .then(if (Mouse.here.value) Modifier.pointerInput(Unit) { detectTapGestures { FollowHere.open(FollowAsk.More, focus) } } else Modifier), contentAlignment = Alignment.Center) {
                    Text("Follow more", color = if (on) t.selInk else t.ink, fontSize = (15 * s).sp, lineHeight = (18 * s).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = (8 * s).dp))
                }
            }
        }
    }
}

@Composable
private fun FollowCard(
    term: String, o: FollowDay.One?, kit: FollowKit, now: Long, open: Boolean, focused: Boolean, second: Boolean, tall: Float, s: Float, still: Boolean,
    onPick: () -> Unit, onButton: (page: Boolean) -> Unit,
) {
    val f = animateFloatAsState(if (open) 1f else 0f, tween(if (still) 0 else 300, easing = Motion.EaseOut), label = "card")
    val color = kit.color(term)
    val crest = kit.crests[term].orEmpty()
    val w = o?.let { cardWords(it, now) } ?: CardWords("", "", "", "", "", "")
    val k = tall / 268f
    val mouse = Mouse.here.value
    val showOpen by remember { androidx.compose.runtime.derivedStateOf { f.value > 0.02f } }
    val showShut by remember { androidx.compose.runtime.derivedStateOf { f.value < 0.98f } }
    Box(
        Modifier.layout { m, c ->
            val width = ((SHUT + (WIDE - SHUT) * f.value) * s).dp.roundToPx()
            val p = m.measure(c.copy(minWidth = width, maxWidth = width))
            layout(width, p.height) { p.place(0, 0) }
        }.fillMaxHeight().scrollWhen(open && focused).clip(RoundedCornerShape((16 * s).dp)).background(Color(color))
            .then(if (mouse && !open) Modifier.pointerInput(Unit) { detectTapGestures { onPick() } } else Modifier),
    ) {
        if (showShut) Column(
            Modifier.align(Alignment.TopCenter).requiredWidth((SHUT * s).dp).fillMaxHeight().graphicsLayer { alpha = (1f - f.value * 2.5f).coerceAtLeast(0f) }
                .padding(horizontal = (6 * s).dp, vertical = (20 * k * s).dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Emblem(crest, term, color, 60f * k, s)
            RawText(term, color = Color.White, fontSize = ((if (term.length > 15) 13f else 15f) * s).sp, lineHeight = ((if (term.length > 15) 15.5f else 18f) * s).sp, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (12 * k * s).dp))
            Spacer(Modifier.weight(1f))
            val big = if (w.half.isEmpty()) w.big else w.big + " " + w.half
            RawText(big, color = Color.White, fontSize = fixed(if (big.length <= 5) 24f else if (big.length <= 7) 19f else 16f), fontWeight = FontWeight.Black, maxLines = 1)
            if (w.foot.isNotEmpty()) CardTitle(w.foot, color = Color.White, fontSize = (12 * s).sp, lineHeight = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        if (showOpen) Column(
            Modifier.align(Alignment.TopStart).wrapContentWidth(Alignment.Start, unbounded = true).width((WIDE * s).dp).fillMaxHeight().graphicsLayer { alpha = ((f.value - 0.35f) / 0.65f).coerceIn(0f, 1f) }
                .padding(horizontal = (22 * s).dp, vertical = (20 * k * s).dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Emblem(crest, term, color, 60f * k, s)
                Column(Modifier.padding(start = (13 * s).dp)) {
                    RawText(term, color = Color.White, fontSize = ((if (term.length <= 13) 28f else if (term.length <= 18) 23f else 18f) * k * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val g = o?.now?.game
                    val sub = if (o?.kind == LivePopular.Kind.LEAGUE) (if (g != null && !g.versus && g.part.isNotEmpty()) g.title else LivePopular.league(term)?.sport?.let { Lang.tr(it) }.orEmpty()) else g?.league?.let { Lang.tr(it) }.orEmpty()
                    if (sub.isNotEmpty()) RawText(sub, color = Color.White, fontSize = (13 * k.coerceAtLeast(0.9f) * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (w.big.isNotEmpty()) {
                    val size = (if (w.big.length <= 5) 64f else if (w.big.length <= 7) 50f else 40f) * k
                    RawText(w.big, color = Color.White, fontSize = fixed(size), lineHeight = fixed(size * 1.03f), letterSpacing = fixed(-size * 0.02f), fontWeight = FontWeight.Black, maxLines = 1, modifier = Modifier.alignByBaseline())
                    if (w.half.isNotEmpty()) RawText(w.half, color = Color.White, fontSize = fixed(size * 0.36f), fontWeight = FontWeight.Black, maxLines = 1, modifier = Modifier.alignByBaseline().padding(start = (5 * s).dp))
                    Spacer(Modifier.width((15 * s).dp))
                }
                Column(Modifier.align(Alignment.CenterVertically), verticalArrangement = Arrangement.spacedBy((5 * k * s).dp)) {
                    CardTitle(w.against, color = Color.White, fontSize = ((if (w.against.length <= 18) 16f else 14f) * s).sp, lineHeight = ((if (w.against.length <= 18) 19f else 16f) * s).sp, fontWeight = FontWeight.Bold, maxLines = if (textGrow() > 1.2f) 1 else 2)
                    if (w.pill.isNotEmpty()) RawText(w.pill, color = Color.White, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(FOLLOW_INK).padding(horizontal = (8 * s).dp, vertical = (3 * s).dp))
                }
            }
            if (w.on != null) ChannelsLine(w.on, Color.White, 13f, s) else RawText(w.then, color = Color.White, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
                val g = o?.now?.game
                val on = open && focused
                if (g != null) CardButton(if (g.onAir(now)) "Watch" else if (g.reminded) "Reminder set" else "Remind me", on && !second, k, s, mouse && open) { onButton(false) }
                CardButton(pageName(term, kit.kind(term)), on && (second || g == null), k, s, mouse && open) { onButton(true) }
            }
        }
    }
}

@Composable
private fun CardButton(label: String, on: Boolean, k: Float, s: Float, mouse: Boolean, onClick: () -> Unit) {
    val ground by animateColorAsState(if (on) Color.White else FOLLOW_INK.copy(alpha = 0.55f), tween(120), label = "button")
    Box(Modifier.height((38 * k.coerceAtLeast(0.85f) * (1f + (textGrow() - 1f) * 0.6f) * s).dp).clip(RoundedCornerShape(50)).background(ground)
        .then(if (mouse) Modifier.pointerInput(label) { detectTapGestures { onClick() } } else Modifier).padding(horizontal = (18 * s).dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (on) FOLLOW_INK else Color.White, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A crest or a logo on its card; its letters in an outline without one. */
@Composable
internal fun Emblem(url: String, name: String, ground: Int, size: Float, s: Float) {
    if (url.isNotEmpty()) { SportCrest(url, name, ground, size, s); return }
    Box(Modifier.size((size * s).dp).padding((size * 0.06f * s).dp).border((size * 0.04f * s).dp, Color.White, RoundedCornerShape((size * 0.22f * s).dp)), contentAlignment = Alignment.Center) {
        RawText(monogram(name), color = Color.White, fontSize = fixed(size * 0.28f), fontWeight = FontWeight.Black, maxLines = 1)
    }
}

/** A show followed: its name on its colour, and when it's next on. */
@Composable
private fun ShowTile(term: String, o: FollowDay.One?, color: Int, now: Long, s: Float, tall: Float, modifier: Modifier, onLong: () -> Unit, onClick: () -> Unit) {
    val t = LocalTheme.current
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) t.selInk else Color.White
    Column(modifier.width((163 * s * (1f + (textGrow() - 1f) * 0.6f)).dp).height((tall * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onClick = onClick)
        .clip(RoundedCornerShape((11 * s).dp)).background(if (focused) t.sel else Color(color)).padding(horizontal = (14 * s).dp, vertical = (tall * 0.13f * s).dp), verticalArrangement = Arrangement.SpaceBetween) {
        val long = term.length > 15
        CardTitle(term, color = ink, fontSize = ((if (long) 13f else 15f) * s).sp, lineHeight = ((if (long) 15.5f else 18f) * s).sp, fontWeight = FontWeight.ExtraBold)
        val g = o?.now?.game
        val sub = if (g == null) (if (o == null) "" else Lang.tr("Nothing listed yet")) else if (g.live) Lang.tr("Live now") + ", " + g.a.channelName else dayAndTime(g.start, now) + ", " + g.a.channelName
        ChannelWords(sub, g?.a?.country.orEmpty(), ink, 11.5f, s)
    }
}

/** Following while the guide is read: its cards' shapes, one light sweeping across them. Still with Reduce motion. */
@Composable
private fun FollowSkeleton(s: Float, tall: Float, tile: Float, under: Float, modifier: Modifier) {
    val light = LocalTheme.current.light
    val glass = LocalTheme.current.glass
    var focused by remember { mutableIntStateOf(0) }
    val sweep = if (LocalReduceMotion.current) null else rememberInfiniteTransition(label = "loading").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "loading")
    Canvas(modifier.fillMaxWidth().height(((tall + under + tile) * s).dp).onFocusChanged { focused = if (it.isFocused) 1 else 0 }.semantics { contentDescription = Lang.tr("Loading…") }.focusable()) {
        val u = s * density
        val from = ((sweep?.value ?: 0f) * 1.7f - 0.45f) * size.width
        fun glow(base: Color, lit: Color): Brush = if (sweep == null) androidx.compose.ui.graphics.SolidColor(base) else Brush.linearGradient(listOf(base, lit, base), Offset(from, 0f), Offset(from + 0.34f * size.width, 0.1f * size.width))
        val card = if (light) glow(Color(0xFFE4E6EB), Color(0xFFF6F7F9)) else if (glass) glow(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.16f)) else glow(Color(0xFF1B1D22), Color(0xFF262930))
        val word = if (light) glow(Color(0xFFD0D3DB), Color(0xFFE6E8ED)) else if (glass) glow(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.24f)) else glow(Color(0xFF2A2D35), Color(0xFF444954))
        fun pill(b: Brush, x: Float, y: Float, w: Float, h: Float, r: Float = h / 2) = drawRoundRect(b, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
        val k = tall / 268f
        pill(card, EDGE, 0f, WIDE, tall, 16f)
        pill(word, EDGE + 22, 20 * k, 60 * k, 60 * k)
        pill(word, EDGE + 95, 30 * k, 150f, 22 * k, 6f)
        pill(word, EDGE + 95, 60 * k, 90f, 12 * k, 5f)
        pill(word, EDGE + 22, 106 * k, 120f, 52 * k, 10f)
        pill(word, EDGE + 158, 114 * k, 100f, 15 * k, 5f)
        pill(word, EDGE + 22, 178 * k, 210f, 12 * k, 5f)
        pill(if (focused == 1 && !light) glow(Color(0xFF5A606D), Color(0xFF767D8B)) else word, EDGE + 22, 210 * k, 84f, 38 * k)
        pill(word, EDGE + 114, 210 * k, 112f, 38 * k)
        var x = EDGE + WIDE + GAP
        while (x < 960f) {
            pill(card, x, 0f, SHUT, tall, 16f)
            pill(word, x + (SHUT - 60 * k) / 2, 20 * k, 60 * k, 60 * k)
            pill(word, x + 20, 96 * k, SHUT - 40, 14 * k, 5f)
            pill(word, x + 26, tall - 58 * k, SHUT - 52, 22 * k, 6f)
            x += SHUT + GAP
        }
        pill(word, EDGE, tall + 23f, 52f, 14f, 5f)
        x = EDGE
        while (x < 960f) { pill(card, x, tall + under, 163f, tile, 11f); x += 175f }
    }
}
