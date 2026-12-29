package com.glasslauncher.tv.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.data.HomeWidgets
import com.glasslauncher.tv.data.Ics
import com.glasslauncher.tv.data.WeatherDay
import com.glasslauncher.tv.data.WeatherNow
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

// Home's At a glance, as Apple's widgets: each card says one thing large and the rest small. Two sizes, so the row keeps
// its line with the others; sizes at 960 wide, read from the sofa.
private const val SMALL = 168f
private const val WIDE = 354f
private const val TALL = 124f

/** A card of the row; OK [onClick], hold OK [onHold]. [content] is told the ink its look reads in. */
@Composable
private fun WidgetCard(s: Float, width: Float, modifier: Modifier, onClick: () -> Unit, onHold: (() -> Unit)?, sky: Pair<Color, Color>? = null, content: @Composable (Color) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    GlanceCard(s, width, TALL, focused, modifier.onFocusChanged { focused = it.isFocused }.tvPress(onLong = onHold, onKey = backKey(), onClick = onClick), sky) { ink ->
        Box(Modifier.fillMaxSize().padding(horizontal = (16 * s).dp, vertical = (13 * s).dp).scrollWhen(focused)) { content(ink) }
    }
}

@Composable
private fun Line(text: String, ink: Color, size: Float, s: Float, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.SemiBold, a: Float = 1f, long: Boolean = false) =
    RawText(text, color = ink.copy(alpha = ink.alpha * a), fontSize = (size * s).sp, lineHeight = (size * 1.2f * s).sp, fontWeight = weight, maxLines = 1,
        overflow = TextOverflow.Ellipsis, modifier = if (long) modifier.scrollLong() else modifier)

/** The accent, where it can be read: not on a white card. */
@Composable
private fun accentOn(ink: Color): Color = if (ink == Color.White) LocalAccent.current else ink

private fun deg(c: Double, f: Boolean) = if (c.isNaN()) "–" else ((if (f) c * 9 / 5 + 32 else c).roundToInt().toString() + "°")

/** The sky behind the weather, top to bottom, deep enough for white words. Pure. */
internal fun skyOf(icon: String, day: Boolean): Pair<Color, Color> = when (icon) {
    "sun" -> Color(0xFF1C5CA6) to Color(0xFF3B82C4)
    "moon" -> Color(0xFF0B1433) to Color(0xFF2B3B6E)
    "partly" -> if (day) Color(0xFF2A639C) to Color(0xFF54809F) else Color(0xFF111A3A) to Color(0xFF34446C)
    "storm" -> Color(0xFF1C1F31) to Color(0xFF45496A)
    "snow" -> if (day) Color(0xFF4A6A86) to Color(0xFF6C8AA2) else Color(0xFF1F2D3F) to Color(0xFF46596E)
    "drizzle", "rain" -> if (day) Color(0xFF34495D) to Color(0xFF566D81) else Color(0xFF141F2B) to Color(0xFF33475A)
    else -> if (day) Color(0xFF4A5C6E) to Color(0xFF6B7D8E) else Color(0xFF1A2430) to Color(0xFF3C4A59)
}

/** The weather, on its own sky: the place, how warm it is and what it's like; the next four days beside it, with the chance of rain when there is one. */
@Composable
internal fun WeatherWidget(now: WeatherNow, days: List<WeatherDay>, fahrenheit: Boolean, s: Float, modifier: Modifier, onClick: () -> Unit) {
    WidgetCard(s, WIDE, modifier, onClick, null, sky = skyOf(now.icon, now.day)) { ink ->
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Line(now.city, ink, 13f, s, weight = FontWeight.Bold, long = true)
                Line(now.temp(fahrenheit), ink, 40f, s, weight = FontWeight.Light)
                Spacer(Modifier.weight(1f))
                Line(Lang.weather(now.condition), ink, 12f, s, long = true)
                Line("↑ ${deg(now.hiC, fahrenheit)}   ↓ ${deg(now.loC, fahrenheit)}", ink, 12f, s, a = 0.85f)
            }
            days.drop(1).take(4).forEach { d ->
                Column(Modifier.width((45 * s).dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val name = runCatching { LocalDate.parse(d.date).dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) }.getOrDefault("")
                    Line(Lang.tr(name), ink, 12f, s, a = 0.85f)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            WeatherIcon(d.icon, Modifier.size((22 * s).dp))
                            if (d.rain >= 20) Line("${d.rain}%", Color(0xFFB9E1FF), 10.5f, s, weight = FontWeight.Bold)
                        }
                    }
                    Line(deg(d.hiC, fahrenheit), ink, 14f, s)
                    Line(deg(d.loC, fahrenheit), ink, 12f, s, a = 0.75f)
                }
            }
        }
    }
}

/** A day's leaf, as on a calendar: the weekday in the accent colour over its number. */
@Composable
private fun DayLeaf(day: LocalDate, ink: Color, s: Float) = Column(Modifier.width((84 * s).dp).fillMaxHeight()) {
    Line(day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Lang.locale()).replaceFirstChar { it.uppercase() }, accentOn(ink), 12f, s, weight = FontWeight.Bold)
    Line("${day.dayOfMonth}", ink, 42f, s, weight = FontWeight.Light)
    Spacer(Modifier.weight(1f))
    Line(day.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, Lang.locale()).replaceFirstChar { it.uppercase() }, ink, 12f, s, a = 0.75f)
}

/** Your day: the date, and what Today has, a line each ("2 matches", "1 recording"); OK opens it. */
@Composable
internal fun TodayWidget(counts: List<String>?, temp: String, s: Float, modifier: Modifier, onClick: () -> Unit) {
    WidgetCard(s, WIDE, modifier, onClick, null) { ink ->
        Row(Modifier.fillMaxSize()) {
            DayLeaf(LocalDate.now(), ink, s)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row {
                    Line(Lang.tr("Your day"), ink, 13f, s, Modifier.weight(1f), weight = FontWeight.Bold)
                    if (temp.isNotEmpty()) Line(temp, ink, 13f, s, a = 0.85f)
                }
                Spacer(Modifier.height((5 * s).dp))
                when {
                    counts == null -> Line(Lang.tr("Getting your day…"), ink, 13f, s, a = 0.75f, weight = FontWeight.Medium)
                    counts.isEmpty() -> Line(Lang.tr("Nothing planned yet"), ink, 13f, s, a = 0.75f, weight = FontWeight.Medium)
                    else -> counts.take(4).forEach { Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.padding(end = (7 * s).dp).size((5 * s).dp).clip(CircleShape).background(accentOn(ink)))
                        Line(Lang.tr(it), ink, 14f, s, long = true)
                    } }
                }
            }
        }
    }
}

/** The calendars' next three events, beside the date: what, and when under it. */
@Composable
internal fun CalendarWidget(agenda: HomeWidgets.Agenda?, now: Instant, s: Float, modifier: Modifier, onClick: () -> Unit) {
    WidgetCard(s, WIDE, modifier, onClick, null) { ink ->
        Row(Modifier.fillMaxSize()) {
            DayLeaf(now.atZone(java.time.ZoneId.systemDefault()).toLocalDate(), ink, s)
            val next = agenda?.next.orEmpty().take(3)
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
                when {
                    agenda == null -> Line(Lang.tr("Reading…"), ink, 13f, s, a = 0.75f, weight = FontWeight.Medium)
                    next.isEmpty() -> Text(if (agenda.failed > 0) "Couldn't read the calendar: check its link in Settings › Home" else "Nothing in the next 30 days", color = ink.copy(alpha = 0.8f),
                        fontSize = (13 * s).sp, lineHeight = (17 * s).sp, fontWeight = FontWeight.Medium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    else -> next.forEach { o ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width((3 * s).dp).height((25 * s).dp).clip(CircleShape).background(accentOn(ink)))
                            Column(Modifier.padding(start = (8 * s).dp)) {
                                Line(o.title, ink, 13f, s, long = true)
                                Line(Lang.tr(Ics.whenText(o, now)), ink, 11f, s, a = 0.75f)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A Home Assistant reading: its name, its value large with the unit. */
@Composable
internal fun HaWidget(r: HomeWidgets.Reading, s: Float, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    WidgetCard(s, SMALL, modifier, onClick, onHold) { ink ->
        Column(Modifier.fillMaxSize()) {
            RawText(r.name, color = ink.copy(alpha = 0.85f), fontSize = (13 * s).sp, lineHeight = (16 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                val long = r.value.length > 7
                Line(r.value, ink, if (long) 20f else 36f, s, Modifier.weight(1f, fill = false), weight = if (long) FontWeight.SemiBold else FontWeight.Light, long = true)
                if (r.unit.isNotBlank()) Line((if (r.unit.startsWith("°") && r.unit.length == 1) "" else " ") + r.unit, ink, 15f, s, Modifier.padding(bottom = ((if (long) 1 else 6) * s).dp), a = 0.8f)
            }
        }
    }
}

/** Today's prayer times: the next one large and how long to it, the day's under it. */
@Composable
internal fun PrayerWidget(city: String, times: List<Double?>, tomorrowFajr: Double?, now: Instant, h24: Boolean, s: Float, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    val prayer = com.glasslauncher.tv.data.Prayer
    val t = now.atZone(java.time.ZoneId.systemDefault())
    val next = prayer.next(times, tomorrowFajr, t.hour * 60 + t.minute + t.second / 60.0)
    WidgetCard(s, WIDE, modifier, onClick, onHold, sky = Color(0xFF0E4B4A) to Color(0xFF1F7168)) { ink ->
        Column(Modifier.fillMaxSize()) {
            Row {
                Line(Lang.tr("Prayer times"), ink, 13f, s, Modifier.weight(1f), weight = FontWeight.Bold)
                Line(city, ink, 12f, s, a = 0.85f)
            }
            if (next != null) Row(verticalAlignment = Alignment.Bottom) {
                Line(Lang.tr(prayer.NAMES[next.first.mod(6)]) + "  " + prayer.clock(if (next.first == 6) tomorrowFajr else times[next.first.mod(6)], h24), ink, 26f, s)
                Line(Lang.tr("in {n}").replace("{n}", prayer.left(next.second)), ink, 13f, s, Modifier.padding(start = (9 * s).dp, bottom = (4 * s).dp), a = 0.85f)
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth()) {
                for (i in prayer.PRAYERS.sorted()) Column(Modifier.weight(1f)) {
                    val on = next?.first == i
                    Line(Lang.tr(prayer.NAMES[i]), ink, 11f, s, a = if (on) 1f else 0.78f, weight = if (on) FontWeight.Bold else FontWeight.Medium)
                    Line(prayer.clock(times[i], h24), ink, 12.5f, s, a = if (on) 1f else 0.88f, weight = if (on) FontWeight.Bold else FontWeight.SemiBold)
                }
            }
        }
    }
}

/** The guest Wi-Fi: OK shows its code. */
@Composable
internal fun WifiWidget(name: String, s: Float, modifier: Modifier, onClick: () -> Unit, onHold: () -> Unit) {
    WidgetCard(s, SMALL, modifier, onClick, onHold) { ink ->
        Column(Modifier.fillMaxSize()) {
            LineIcon("M2.5 9a14 14 0 0 1 19 0M5.5 12.5a9.5 9.5 0 0 1 13 0M8.5 16a5 5 0 0 1 7 0M12 19.5h.01", Modifier.size((28 * s).dp), ink)
            Spacer(Modifier.weight(1f))
            Line(Lang.tr("Guest Wi-Fi"), ink, 12f, s, a = 0.8f)
            Line(name, ink, 16f, s, weight = FontWeight.Bold, long = true)
            Line(Lang.tr("OK for the code"), ink, 11f, s, a = 0.75f, weight = FontWeight.Medium)
        }
    }
}
