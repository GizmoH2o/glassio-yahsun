package com.glasslauncher.tv.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.SportDay
import kotlinx.coroutines.launch

private const val HOUR = 3600_000L
/** An hour's width, a line's height and the gap under it, where the lines and the time begin (×scale). */
private const val PER_HOUR = 115f
private const val LINE = 45f
private const val LINE_GAP = 5f
private const val GRID_X = 160f
private const val GRID_TOP = 128f
private const val GRID_BOTTOM = 428f

/**
 * The schedule: the day's games against the clock, a line (or more) for each sport, what you follow first. The arrows
 * go from game to game (up and down keep to the time looked at); what's selected is told in full at the bottom.
 */
@Composable
internal fun SportSchedule(app: GlassApp, games: List<SportDay.Game>, now: Long, rev: Int, actions: SportActions, toTabs: FocusRequester?, downAsk: Int, onClose: () -> Unit) {
    rev.hashCode()
    val s = LocalScale.current
    val t = LocalTheme.current
    val g = textGrow()
    val unit = with(LocalDensity.current) { s.dp.toPx() }
    val still = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val dayOf: (Long) -> String = { LiveHome.day(it, now) }
    val today = dayOf(now)
    // Each day there is, in order (a listing begun last night is today's: it's still on).
    val byDay = remember(games, today) {
        games.sortedBy { it.a.start }.groupBy { if (it.a.start < now) today else dayOf(it.a.start) }
    }
    val days = byDay.keys.toList()
    var dayAt by rememberSaveable { mutableStateOf("") }
    val shownDay = if (dayAt in byDay) dayAt else days.firstOrNull().orEmpty()
    val lanes = remember(byDay, shownDay) { SportDay.lanes(byDay[shownDay].orEmpty()) }
    val span = remember(lanes) { SportDay.span(lanes) }

    var selKey by remember(shownDay) { mutableStateOf<String?>(null) }
    var spot by remember(shownDay) { mutableStateOf<SportDay.Spot?>(null) }
    // The selection stays on its game as the guide is read again; a game that has gone hands it to the one in its place.
    val sel: SportDay.Spot? = SportDay.find(lanes, selKey)
        ?: spot?.let { o -> lanes.getOrNull(o.lane.coerceAtMost(lanes.size - 1))?.let { l -> SportDay.Spot(o.lane.coerceAtMost(lanes.size - 1), o.at.coerceAtMost(l.games.size - 1)) } }
        ?: SportDay.opening(lanes, now)
    val cur = sel?.let { lanes[it.lane].games[it.at] }
    /** The time looked at: up and down go to the game nearest it. */
    var eye by remember(shownDay) { mutableLongStateOf(0L) }
    fun go(to: SportDay.Spot, keepEye: Boolean) {
        val x = lanes[to.lane].games[to.at]
        spot = to; selKey = x.key
        if (!keepEye) eye = maxOf(SportDay.from(x), if (x.live) now else 0L)
    }
    LaunchedEffect(shownDay, cur == null) { if (selKey == null && sel != null) go(sel, false) }

    val laneH = LINE * g
    val step = (laneH + LINE_GAP) * unit
    val wide = (960f - GRID_X) * unit
    val tall = (GRID_BOTTOM - GRID_TOP) * unit
    val perMs = PER_HOUR * unit / HOUR
    fun xOf(time: Long): Float = (time - span.first) * perMs
    val hx = remember(shownDay) { Animatable(0f) }
    val vy = remember(shownDay) { Animatable(0f) }
    var placed by remember(shownDay) { mutableStateOf(false) }
    // The selected game in view: its start a little in from the left (now, for one that's on), its line not at an edge.
    LaunchedEffect(shownDay, cur?.key, span.first, lanes.size) {
        val x = cur ?: return@LaunchedEffect
        val at = sel ?: return@LaunchedEffect
        val a = xOf(SportDay.from(x))
        val b = xOf(SportDay.until(x))
        val maxX = (xOf(span.last) - wide).coerceAtLeast(0f)
        var toX = hx.value
        if (!placed) toX = (if (shownDay == today) xOf(now) - 2.6f * PER_HOUR * unit else a - 20f * unit)
        if (a < toX + 4f * unit) toX = a - 40f * unit
        else if (minOf(b, a + 2f * PER_HOUR * unit) > toX + wide - 30f * unit) toX = a - wide * 0.4f
        toX = toX.coerceIn(0f, maxX)
        val y = at.lane * step
        val maxY = (lanes.size * step - tall).coerceAtLeast(0f)
        var toY = vy.value
        if (y - step < toY) toY = y - step else if (y + 2 * step > toY + tall) toY = y + 2 * step - tall
        toY = toY.coerceIn(0f, maxY)
        if (!placed || still) { hx.snapTo(toX); vy.snapTo(toY); placed = true }
        else {
            launch { hx.animateTo(toX, tween(260, easing = Motion.EaseOut)) }
            launch { vy.animateTo(toY, tween(220, easing = Motion.EaseOut)) }
        }
    }

    val grid = remember { FocusRequester() }
    val dayReq = remember { FocusRequester() }
    var gridFocus by remember { mutableStateOf(false) }
    LaunchedEffect(lanes.isEmpty()) { focusFirst(if (lanes.isEmpty()) dayReq else grid) }
    val askedBefore = remember { downAsk }
    LaunchedEffect(downAsk) { if (downAsk > askedBefore) focusFirst(if (lanes.isEmpty()) dayReq else grid) }
    BackHandler { onClose() }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (58 * s).dp).height((34 * s * g).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Schedule", color = t.ink, fontSize = (24 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Row(Modifier.onUpDown(up = { runCatching { toTabs?.requestFocus() }; toTabs != null }, down = { runCatching { grid.requestFocus() }; true })) {
                days.forEachIndexed { i, name ->
                    key(name) {
                        SportPill(name, s, g, (if (name == shownDay) Modifier.focusRequester(dayReq) else Modifier).nav(left = edge(i == 0), right = edge(i == days.size - 1)), on = name == shownDay) {
                            dayAt = name; scope.launch { focusFirst(dayReq) }
                        }
                    }
                }
            }
        }
        if (lanes.isEmpty()) {
            Text("No live sport for the next two days", color = t.ink, fontSize = (19 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = (EDGE * s).dp, top = (150 * s).dp))
            return@Box
        }

        // Only what's near the window is made: the lines and hours either side of it.
        val near by remember(shownDay) { derivedStateOf { (hx.value / (300f * unit)).toInt() to (vy.value / step).toInt() } }
        val leftT = span.first + ((near.first * 300f * unit - 40f * unit) / perMs).toLong()
        val rightT = span.first + (((near.first + 1) * 300f * unit + wide + 40f * unit) / perMs).toLong()
        val shownLanes = (near.second - 1).coerceAtLeast(0)..(near.second + (tall / step).toInt() + 2).coerceAtMost(lanes.size - 1)
        val nowX = xOf(now)
        val showNow = shownDay == today

        // The hours.
        Box(Modifier.offset((GRID_X * s).dp, (102 * s).dp).width(((960 - GRID_X) * s).dp).height((24 * s).dp).clipToBounds()) {
            var h = span.first
            while (h <= span.last) {
                val at = h
                if (at in leftT..rightT && !(showNow && xOf(at) - nowX in -(44f + 54f * textGrow()) * unit..38f * unit)) key(at) {
                    RawText(LiveHome.time(at), color = t.text2, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.offset { IntOffset((xOf(at) - hx.value).toInt(), (4 * unit).toInt()) })
                }
                h += HOUR
            }
            if (showNow) Box(Modifier.offset { IntOffset((nowX - hx.value - 34 * unit).toInt(), 0) }.width((68 * s).dp).height((21 * s).dp).clip(RoundedCornerShape(50)).background(Color(0xFFD3121F)), contentAlignment = Alignment.Center) {
                RawText(LiveHome.time(now), color = Color.White, fontSize = (11.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }

        // The lines' names: each stays in sight while any of its lines is.
        Box(Modifier.offset((EDGE * s).dp, (GRID_TOP * s).dp).width(((GRID_X - EDGE - 8) * s).dp).height(((GRID_BOTTOM - GRID_TOP) * s).dp).clipToBounds()) {
            var i = 0
            while (i < lanes.size) {
                val from = i
                while (i < lanes.size && lanes[i].name == lanes[from].name) i++
                val last = i - 1
                key(lanes[from].name) {
                    Box(Modifier.offset { IntOffset(0, (maxOf(from * step, minOf(vy.value, last * step)) - vy.value).toInt()) }.fillMaxWidth().height((laneH * s).dp), contentAlignment = Alignment.CenterStart) {
                        Text(lanes[from].name, color = t.ink, fontSize = (12.5f * s).sp, lineHeight = (15 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // The games: their plates, the line of now over those, their words over that.
        Box(
            Modifier.offset((GRID_X * s).dp, (GRID_TOP * s).dp).width(((960 - GRID_X) * s).dp).height(((GRID_BOTTOM - GRID_TOP) * s).dp).clipToBounds()
                .focusRequester(grid).onFocusChanged { gridFocus = it.isFocused }
                .semantics { if (cur != null) contentDescription = cur.name + ", " + LiveHome.time(cur.start) }
                .tvPress(onLong = { cur?.let { actions.more(it) } }, onKey = { ev ->
                    val dir = ev.nativeKeyEvent.keyCode
                    if (sel == null || dir !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) false
                    else {
                        if (ev.type == KeyEventType.KeyDown) when (dir) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> if (sel.at > 0) go(SportDay.Spot(sel.lane, sel.at - 1), false)
                            KeyEvent.KEYCODE_DPAD_RIGHT -> if (sel.at < lanes[sel.lane].games.size - 1) go(SportDay.Spot(sel.lane, sel.at + 1), false)
                            KeyEvent.KEYCODE_DPAD_DOWN -> SportDay.step(lanes, sel, 1, eye)?.let { go(it, true) }
                            else -> SportDay.step(lanes, sel, -1, eye)?.let { go(it, true) } ?: runCatching { dayReq.requestFocus() }
                        }
                        true
                    }
                }) { cur?.let { actions.ok(it) } },
        ) {
            for (words in listOf(false, true)) {
                if (words && showNow) Box(Modifier.offset { IntOffset((nowX - hx.value - unit).toInt(), 0) }.width((2 * s).dp).fillMaxHeight().background(Color(0xFFFF3B45)))
                for (i in shownLanes) for (x in lanes[i].games) {
                    if (SportDay.until(x) < leftT || SportDay.from(x) > rightT) continue
                    key(words, x.key) {
                        val a = xOf(SportDay.from(x))
                        val w = xOf(SportDay.until(x)) - a - 5 * unit
                        val focused = gridFocus && x.key == cur?.key
                        val at = Modifier.offset { IntOffset((a - hx.value).toInt(), (i * step - vy.value).toInt()) }
                            .width(with(LocalDensity.current) { w.toDp() }).height((laneH * s).dp)
                        if (!words) SchedulePlate(x, focused, s, at) else ScheduleWords(x, rev, focused, s, at, { hx.value - a }, w, if (showNow && x.a.onNow(now)) nowX - a else -1f, unit)
                    }
                }
            }
        }
        if (cur != null) ScheduleDetail(cur, rev, now, s, g, Modifier.align(Alignment.TopStart).padding(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (440 * s).dp))
    }
}

@Composable
private fun SchedulePlate(x: SportDay.Game, focused: Boolean, s: Float, modifier: Modifier) {
    val home = Color(x.homeColor)
    val away = Color(x.awayColor)
    Box(modifier.clip(RoundedCornerShape((9 * s).dp)).background(if (focused) LocalTheme.current.sel else if (x.live) sportCardOn() else sportCard())
        .drawBehind { val w = 6f * s * density; drawRect(home, size = Size(w, size.height / 2)); drawRect(away, Offset(0f, size.height / 2), Size(w, size.height / 2)) })
}

/**
 * A game's words on its plate: kept in sight while the plate runs off the left ([hiddenPx]: how much of it has), and
 * past the line of now ([nowPx] from its start, -1: not on it) where there's room for them there.
 */
@Composable
private fun ScheduleWords(x: SportDay.Game, rev: Int, focused: Boolean, s: Float, modifier: Modifier, hiddenPx: () -> Float, widthPx: Float, nowPx: Float, unit: Float) {
    val t = LocalTheme.current
    val ink = if (focused) t.selInk else if (x.live) t.ink else t.text2
    val pad = 15f * unit
    val need = 132f * unit * textGrow()
    Row(
        modifier.scrollWhen(focused).clipToBounds().offset {
            var at = maxOf(pad, hiddenPx() + 8 * unit)
            if (nowPx >= 0 && at < nowPx + 6 * unit && at + need > nowPx && nowPx + 8 * unit + need < widthPx) at = nowPx + 8 * unit
            IntOffset(at.coerceAtMost((widthPx - 60 * unit).coerceAtLeast(pad)).toInt(), 0)
        }.padding(end = with(LocalDensity.current) { (pad + 4 * unit).toDp() }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (x.versus) {
            Column(Modifier.weight(1f, fill = false)) { Line(x.homeShort, ink, s); Line(x.awayShort, ink, s) }
            // A short one keeps its room for the teams: its time is on the line above, and in the bar below.
            if (x.scored || widthPx > 160 * unit * textGrow()) Spacer(Modifier.width((12 * s).dp))
            if (x.scored || widthPx > 160 * unit * textGrow()) Column {
                Line(if (x.scored) x.match!!.homeScore.toString() else if (x.live || x.past) x.clock else LiveHome.time(x.start), ink, s)
                Line(if (x.scored) x.match!!.awayScore.toString() else "", ink, s)
            }
        } else Column(Modifier.weight(1f, fill = false)) {
            Line(x.title, ink, s)
            Line(listOf(Lang.tr(x.part), if (x.live || x.past) "" else LiveHome.time(x.start)).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { Lang.tr(x.league) }, ink, s)
        }
        Spacer(Modifier.width((5 * s).dp))
        SportMarks(x, rev, ink, s)
    }
}

@Composable
private fun Line(text: String, ink: Color, s: Float) =
    RawText(text, color = ink, fontSize = (12.5f * s).sp, lineHeight = (16.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** What's selected, in full: its crests, the score, the league, where it's on and what OK does. */
@Composable
private fun ScheduleDetail(x: SportDay.Game, rev: Int, now: Long, s: Float, g: Float, modifier: Modifier) {
    val t = LocalTheme.current
    rev.hashCode()
    val plate = if (t.light) 0xFFFFFFFF.toInt() else 0xFF1B1D22.toInt()
    Row(modifier.fillMaxWidth().height((73 * s * (1f + (g - 1f) * 0.5f)).dp).clip(RoundedCornerShape((14 * s).dp)).background(sportCard()).padding(horizontal = (16 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        val m = x.match
        if (m != null) {
            SportCrest(m.homeLogo, x.home, plate, 46f, s)
            Spacer(Modifier.width((8 * s).dp))
            SportCrest(m.awayLogo, x.away, plate, 46f, s)
            Spacer(Modifier.width((14 * s).dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((2 * s).dp)) {
            RawText(if (x.versus && x.scored && m != null) "${x.home} ${m.homeScore}–${m.awayScore} ${x.away}" else if (x.versus) "${x.home} v ${x.away}"
                else listOf(x.title, Lang.tr(x.part)).filter { it.isNotEmpty() }.joinToString(", "),
                color = t.ink, fontSize = (19 * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = if (x.live || x.past) x.clock.ifEmpty { LiveHome.time(x.start) } else LiveHome.time(x.start)
            ChannelsLine(x, t.text2, 12.5f, s, before = listOf(Lang.tr(x.league), time, if (x.hidden) Lang.tr("Scores hidden") else "").filter { it.isNotEmpty() }.joinToString("") { "$it · " }, weight = FontWeight.Medium)
        }
        Spacer(Modifier.width((14 * s).dp))
        Text(when {
            x.onAir(now) -> "OK to watch"
            x.a.start > now -> if (x.reminded) "Reminder set" else "OK to set a reminder"
            x.channels.any { LiveHome.keepsPast(it) } -> "OK to watch the replay"
            else -> "Finished"
        }, color = t.text2, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
