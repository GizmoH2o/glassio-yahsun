package com.glasslauncher.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.AppEntry
import com.glasslauncher.tv.live.LiveOptions
import com.glasslauncher.tv.live.LiveRow
import com.glasslauncher.tv.live.LiveRows

/** A line of Settings: what it's called, what it does and how it's changed. */
internal sealed class SRow {
    /** What [SettingsNest] knows it by, when its name is in another's words (Live TV's: "live:" and its number). */
    var key = ""
    /** How many settings it stands under; [brings]: what comes with it when it's on, while it's off; [needs]: the one it does nothing without, off now. */
    var depth = 0
    var brings: List<String> = emptyList()
    var needs: String? = null
}
internal class Toggle(val title: String, val desc: String, val get: () -> Boolean, val set: (Boolean) -> Unit) : SRow()
/**
 * [options]: all its choices, in the order [step] goes through them (picked from the list beside it); null: a number,
 * stepped with ◀ ▶. [about]: what each choice does. [pick]: one chosen by its place, when stepping there isn't enough.
 */
internal class Adjust(val title: String, val desc: String, val value: () -> String, val step: (Int) -> Unit, val options: (() -> List<String>)? = null,
    val about: List<String> = emptyList(), val pick: ((Int) -> Unit)? = null) : SRow()
/** [ok]: true shows the value in green with a check mark (set and working), false in red. */
internal class Act(val title: String, val desc: String, val value: String = "", val ok: Boolean? = null, /** Pictures of its own under its name: a taller line. */ val pictures: (@Composable (Boolean) -> Unit)? = null, val onClick: () -> Unit) : SRow()
internal class Note(val text: String) : SRow()
/** A heading over the rows after it. */
internal class Head(val text: String) : SRow()
internal class AppItem(val entry: AppEntry) : SRow()
/** A group of settings: opens in the page's place. */
internal class Open(val group: SettingsPages.Group) : SRow()

internal fun nameOf(r: SRow): String? = when (r) {
    is Toggle -> r.title; is Adjust -> r.title; is Act -> r.title; is AppItem -> r.entry.label; is Open -> r.group.name; is Note, is Head -> null
}
internal fun aboutOf(r: SRow): String = when (r) { is Toggle -> r.desc; is Adjust -> r.desc; is Act -> r.desc; else -> "" }

/** Which of [options] a setting is on, by its [value] in words (a value may say more after it: "Auto · 60"); -1: none of them. Pure. */
internal fun choiceAt(options: List<String>, value: String): Int {
    val exact = options.indexOf(value)
    if (exact >= 0) return exact
    return options.indices.filter { options[it].isNotEmpty() && value.startsWith(options[it]) }.maxByOrNull { options[it].length } ?: -1
}

/** Choice [target] of [row]. */
internal fun choose(row: Adjust, target: Int) {
    row.pick?.let { it(target); return }
    val options = row.options?.invoke() ?: return
    val at = choiceAt(options, row.value()).coerceAtLeast(0)
    if (target != at || row.value() != options[target]) row.step(target - at)
}

/** One of the pages' pictures, in lines. */
@Composable
internal fun PageIcon(path: String, color: Color, s: Float) = LineIcon(path, Modifier.size((16 * s).dp), color)

/** An icon drawn in lines from its path, 24 by 24. */
@Composable
internal fun LineIcon(path: String, modifier: Modifier, color: Color) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier) {
        val k = size.width / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(p, color, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

/** Where the settings on show want the focus: the row ([at]; -1 the first there is), asked again with each [turn]. */
internal class RowAsk {
    val at = androidx.compose.runtime.mutableIntStateOf(-1)
    val turn = androidx.compose.runtime.mutableIntStateOf(0)
    fun go(i: Int = -1) { at.intValue = i; turn.intValue++ }
}

/**
 * The middle of Settings: the lines of a page ([lines]: how many share the height) or a group's settings, scrolling. [picked]
 * says which one is selected (the panel beside it shows it), [ask] which one to select.
 */
@Composable
internal fun SettingsRows(
    rows: List<SRow>, name: String, back: Boolean, s: Float, app: GlassApp, fill: Boolean, list: LazyListState, picked: androidx.compose.runtime.MutableIntState, ask: RowAsk,
    onApp: (AppEntry) -> Unit, onOpen: (SettingsPages.Group) -> Unit, onChoices: () -> Unit, modifier: Modifier = Modifier, held: Boolean = false,
) {
    val th = LocalTheme.current
    val here = remember { FocusRequester() }
    val first = rows.indexOfFirst { nameOf(it) != null }
    var focusAt by remember { mutableStateOf(-1) }
    LaunchedEffect(ask.turn.intValue, first >= 0) {
        // (Live TV's settings still being read, or nothing to select: the focus waits where it is.)
        if (ask.turn.intValue == 0 || first < 0) return@LaunchedEffect
        val i = ask.at.intValue.takeIf { it in rows.indices && nameOf(rows[it]) != null } ?: first.coerceAtLeast(0)
        focusAt = i
        if (list.layoutInfo.visibleItemsInfo.none { it.index == i }) list.scrollToItem((i - 2).coerceAtLeast(0))
        for (n in 0..5) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { here.requestFocus() }.isSuccess) break }
    }
    Column(modifier.fillMaxSize().clip(RoundedCornerShape((16 * s).dp)).background(if (th.glass && !LocalHighContrast.current) th.ink.copy(alpha = 0.08f) else th.surface).padding((7 * s).dp)) {
        if (name.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = (15 * s).dp, end = (15 * s).dp, top = (9 * s).dp, bottom = (9 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            if (back) Text("‹", color = Text2, fontSize = (17 * s).sp, modifier = Modifier.padding(end = (9 * s).dp))
            Text(name, color = th.ink, fontSize = (17 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val tall = (rows.count { it is Act && it.pictures != null } * TALL * s).dp
            val h = if (fill && rows.isNotEmpty()) minOf((49 * s).dp, (maxHeight - tall) / rows.size) else (40 * s * textGrow()).dp
            LazyColumn(Modifier.fillMaxSize().then(if (fill) Modifier else Modifier.softEnds(list, s)).focusGroup(), state = list) {
                items(rows.size) { i ->
                    Box(Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) picked.intValue = i }
                        // Its choices are being gone through beside it: it stays marked.
                        .background(if (held && i == picked.intValue) th.ink.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape((10 * s).dp)).then(if (i == focusAt) Modifier.focusRequester(here) else Modifier)
                        .underLine(rows[i].depth, th.ink.copy(alpha = 0.18f), s).padding(start = (UNDER * rows[i].depth * s).dp)) {
                        SettingRow(rows[i], h, s, app, onApp, onOpen, onChoices)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(row: SRow, h: androidx.compose.ui.unit.Dp, s: Float, app: GlassApp, onApp: (AppEntry) -> Unit, onOpen: (SettingsPages.Group) -> Unit, onChoices: () -> Unit) {
    val th = LocalTheme.current
    when (row) {
        is Head -> Text(row.text, color = Text2, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = (15 * s).dp, top = (12 * s).dp, bottom = (5 * s).dp))
        is Note -> Text(row.text, color = Text2, fontSize = (11 * s).sp, lineHeight = (15 * s).sp, modifier = Modifier.padding(horizontal = (15 * s).dp, vertical = (8 * s).dp))
        is Toggle -> RowPlate(h, s, onClick = { row.set(!row.get()) }) { f ->
            RowName(row.title, f, s, Modifier.weight(1f))
            DsSwitch(row.get(), s, onPlate = f)
        }
        is Adjust -> {
            if (row.options != null) RowPlate(h, s, onClick = onChoices) { f ->
                RowName(row.title, f, s, Modifier.weight(1f))
                RowValue(row.value(), f, s)
            } else {
                var editing by remember { mutableStateOf(false) }
                RowPlate(h, s, editing = editing, onKey = { ev ->
                    when {
                        !editing -> false
                        ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight -> {
                            if (ev.type == KeyEventType.KeyDown) row.step(if (ev.key == Key.DirectionLeft) -1 else 1); true
                        }
                        ev.key == Key.Back -> { if (ev.type == KeyEventType.KeyUp) editing = false; true }
                        // Up/Down while editing: stay on the row
                        ev.key == Key.DirectionUp || ev.key == Key.DirectionDown -> true
                        else -> false
                    }
                }, onFocus = { if (!it) editing = false }, onClick = { editing = !editing }) { f ->
                    RowName(row.title, f, s, Modifier.weight(1f))
                    // (A mouse clicks the arrows, or the value itself for the next one.)
                    if (editing) for ((mark, by) in listOf("‹  " to -1, row.value() to 0, "  ›" to 1)) Text(mark, color = th.selInk, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold,
                        modifier = if (!Mouse.here.value) Modifier else Modifier.pointerInput(by) { detectTapGestures { row.step(if (by < 0) -1 else 1) } })
                    else RowValue(row.value(), f, s)
                }
            }
        }
        is Act -> if (row.pictures != null) RowPlate(h + (TALL * s).dp, s, onClick = row.onClick) { f ->
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.height(h - (4 * s).dp), verticalAlignment = Alignment.CenterVertically) { RowName(row.title, f, s, Modifier.weight(1f)); RowValue(row.value, f, s) }
                row.pictures.invoke(f)
            }
        } else RowPlate(h, s, onClick = row.onClick) { f ->
            RowName(row.title, f, s, Modifier.weight(1f))
            val lightPlate = onLightPlate(th, f)
            if (row.value.isNotEmpty()) RowValue(if (row.ok == true) "✓  " + Lang.tr(row.value) else row.value, f, s,
                when (row.ok) { true -> if (lightPlate) Ds.GoodOnWhite else Ds.Good; false -> if (lightPlate) Ds.BadOnWhite else Ds.Bad; else -> null })
        }
        is Open -> RowPlate(h, s, onClick = { onOpen(row.group) }) { f ->
            RowName(row.group.name, f, s, Modifier.weight(1f))
            RowValue("›", f, s)
        }
        is AppItem -> {
            val e = row.entry
            val hidden = e.pkg in app.settings.hiddenApps
            val art by produceState<ImageBitmap?>(null, e.pkg) { value = app.apps.artwork(e)?.bmp }
            var moving by remember { mutableStateOf(false) }
            RowPlate(h, s, editing = moving, onKey = { ev ->
                when {
                    ev.key == Key.Menu -> { if (ev.type == KeyEventType.KeyDown) onApp(e); true }
                    !moving -> false
                    ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight -> {
                        if (ev.type == KeyEventType.KeyDown) app.apps.move(e.pkg, if (ev.key == Key.DirectionLeft) -1 else 1); true
                    }
                    ev.key == Key.Back -> { if (ev.type == KeyEventType.KeyUp) moving = false; true }
                    ev.key == Key.DirectionUp || ev.key == Key.DirectionDown -> true
                    else -> false
                }
            }, onFocus = { if (!it) moving = false }, onClick = { moving = !moving }, onLong = { onApp(e) }) { f ->
                Box(Modifier.size((28 * s).dp).clip(RoundedCornerShape((7 * s).dp)).background(th.surfaceHi), contentAlignment = Alignment.Center) {
                    art?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding((2 * s).dp)) }
                }
                Spacer(Modifier.width((10 * s).dp))
                RawText(e.label, color = if (f) th.selInk else th.ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val flags = listOfNotNull(if (hidden) Lang.tr("Hidden") else null, if (app.icons.has(e.pkg)) Lang.tr("Custom icon") else null).joinToString(" · ")
                if (flags.isNotEmpty()) RowValue(flags, f, s)
                if (moving) Text("  ◀ ▶ · OK", color = th.selInk, fontSize = (12 * s).sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RowName(name: String, focused: Boolean, s: Float, modifier: Modifier) {
    val th = LocalTheme.current
    Text(SettingsNest.plain(name), color = if (focused) th.selInk else th.ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

@Composable
private fun RowValue(value: String, focused: Boolean, s: Float, color: Color? = null) {
    val th = LocalTheme.current
    Text(value, color = color ?: if (focused) th.selInk.copy(alpha = 0.75f) else Text2, fontSize = (12.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = (12 * s).dp).widthIn(max = (170 * s).dp))
}

/** The plate of a setting: the theme's own when selected, nothing at rest (they share one panel). */
@Composable
private fun RowPlate(
    h: androidx.compose.ui.unit.Dp, s: Float, onClick: () -> Unit, onKey: ((KeyEvent) -> Boolean)? = null, onLong: (() -> Unit)? = null, onFocus: (Boolean) -> Unit = {},
    editing: Boolean = false, content: @Composable RowScope.(Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    Row(
        Modifier.fillMaxWidth().height(h)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .clip(RoundedCornerShape((10 * s).dp))
            .background(if (focused || editing) th.sel else Color.Transparent)
            .tvPress(onLong = onLong, onKey = onKey, onClick = onClick)
            .padding(horizontal = (15 * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content(focused) }
}

/**
 * Beside the settings: the selected one ([row]) seen ([preview]), named and explained, with its choices to pick from; for a
 * group, what's inside. [foot]: something of the group's own under it (the phone's code).
 */
@Composable
internal fun SettingDetail(
    row: SRow?, path: String, preview: SettingsPages.Preview, s: Float, app: GlassApp, live: List<LiveRow>?, choices: FocusRequester, onLeave: () -> Unit,
    foot: (@Composable () -> Unit)? = null,
) {
    val th = LocalTheme.current
    Column(Modifier.fillMaxSize()) {
        if (row == null) return@Column
        val shown = if (row is Open) row.group.preview else preview
        if (shown != SettingsPages.Preview.NONE) {
            Box(Modifier.fillMaxWidth().then(if (row is Act && row.pictures != null) Modifier.aspectRatio(16f / 9f) else Modifier.height((155 * s).dp)).clip(RoundedCornerShape((16 * s).dp)).background(Color(0xFF0B0E13)).border((0.6f * s).dp, th.rim, RoundedCornerShape((16 * s).dp))) {
                if (row is Act && row.pictures != null) {
                    val seen = rememberHomeSeen(app)
                    val on = Presets.on(app.settings)
                    HomeLook(app, Presets.now(app.settings), seen, picOf(seen, (Presets.ALL + Presets.own(app.settings)).indexOfFirst { it.id == on }.coerceAtLeast(0)), s)
                } else when (shown) {
                    SettingsPages.Preview.HOME -> HomePreview(app, s)
                    SettingsPages.Preview.GUIDE -> GuidePreview(live, s)
                    else -> PlayerPreview(live, s)
                }
            }
            Spacer(Modifier.height((16 * s).dp))
        }
        if (path.isNotEmpty()) Text(path, color = Text2, fontSize = (11.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = (3 * s).dp))
        // (Without the mark of a row under another's.)
        nameOf(row)?.let(SettingsNest::plain)?.let { Text(it, color = th.ink, fontSize = (17 * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        val about = aboutOf(row)
        if (about.isNotBlank()) Text(about, color = Text2, fontSize = (12 * s).sp, lineHeight = (16.5f * s).sp, maxLines = if (row is Adjust && row.options != null) 5 else 12, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = (4 * s).dp))
        if (row is Act && row.pictures != null) Text("OK opens them", color = th.ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = (10 * s).dp))
        row.needs?.let { of -> RawText(Lang.tr("Does nothing until “%s” is on").replace("%s", Lang.tr(of)), color = th.ink.copy(alpha = 0.78f), fontSize = (12 * s).sp, lineHeight = (16.5f * s).sp,
            fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (8 * s).dp)) }
        // Off, with settings of its own: what they are.
        if (row.brings.isNotEmpty() && (row !is Adjust || row.options == null)) {
            Text("With it on", color = Text2, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = (14 * s).dp))
            for (name in row.brings.take(10)) Text(name, color = th.ink.copy(alpha = 0.78f), fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (6 * s).dp))
        }
        if (row is Open) for (name in row.group.inside) Text(name, color = th.ink.copy(alpha = 0.78f), fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (8 * s).dp))
        if (row is Adjust && row.options == null) Text("OK, then ◀ ▶ to change", color = Text2, fontSize = (11.5f * s).sp, modifier = Modifier.padding(top = (10 * s).dp))
        if (row is Adjust && row.options != null) { Spacer(Modifier.height((14 * s).dp)); Choices(row, s, choices, onLeave, Modifier.weight(1f)) }
        else if (foot != null) { Spacer(Modifier.height((14 * s).dp)); Box(Modifier.weight(1f)) { foot() } }
    }
}

/** How much taller a line with pictures is. */
private const val TALL = 64f

/** Three presets small, on your own Home: the one [on] first. */
@Composable
internal fun PresetPictures(app: GlassApp, on: String, focused: Boolean, s: Float) {
    val seen = rememberHomeSeen(app)
    val now = Presets.now(app.settings)
    val plain = Presets.then(app.settings, null)
    val all = Presets.ALL + Presets.own(app.settings)
    val from = all.indexOfFirst { it.id == on }.coerceAtLeast(0)
    val th = LocalTheme.current
    Row(horizontalArrangement = Arrangement.spacedBy((9 * s).dp)) {
        for (n in 0..2) {
            val i = (from + n) % all.size
            val shape = RoundedCornerShape((8 * s).dp)
            Box(Modifier.weight(1f).aspectRatio(16f / 9f).clip(shape).then(if (all[i].id == on) Modifier.border((1.6f * s).dp, if (focused) th.selInk else th.ink, shape) else Modifier)) {
                HomeLook(app, if (all[i].id == on) now else plain + all[i].values(), seen, picOf(seen, i), s, small = true)
            }
        }
    }
}

/** How far in a setting stands under the one it goes with. */
private const val UNDER = 18

/** The settings under another: a line down their left, one for each they stand under, unbroken from one to the next. */
private fun Modifier.underLine(depth: Int, color: Color, s: Float): Modifier = if (depth <= 0) this else drawWithContent {
    for (d in 0 until depth) drawRect(color, androidx.compose.ui.geometry.Offset((17 + UNDER * d) * s * density, 0f), androidx.compose.ui.geometry.Size(1.5f * s * density, size.height))
    drawContent()
}

/** A list with more above or below fades out there, not cut through a line. */
private fun Modifier.softEnds(list: LazyListState, s: Float): Modifier = this
    .graphicsLayer { compositingStrategy = if (list.canScrollBackward || list.canScrollForward) androidx.compose.ui.graphics.CompositingStrategy.Offscreen else androidx.compose.ui.graphics.CompositingStrategy.Auto }
    .drawWithContent {
        drawContent()
        val h = 22 * s * density
        val clear = Color.Transparent; val full = Color.Black
        if (list.canScrollBackward) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(clear, full), 0f, h), size = size.copy(height = h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
        if (list.canScrollForward) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(full, clear), size.height - h, size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = size.copy(height = h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

@Composable
private fun Choices(row: Adjust, s: Float, enter: FocusRequester, onLeave: () -> Unit, modifier: Modifier) {
    val th = LocalTheme.current
    val options = row.options!!.invoke()
    val at = choiceAt(options, row.value())
    val list = remember(row.title) { LazyListState((at - 1).coerceAtLeast(0)) }
    // Gone through with ▲ ▼: it stays where you are, as the choice under the focus changes.
    var on by remember(row.title) { mutableStateOf(-1) }
    val door = if (on >= 0) on else at.coerceAtLeast(0)
    LazyColumn(modifier.fillMaxWidth().softEnds(list, s).focusGroup().onFocusChanged { if (!it.hasFocus) on = -1 }, state = list) {
        items(options.size) { i ->
            var f by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(vertical = (1 * s).dp).then(if (i == door) Modifier.focusRequester(enter) else Modifier)
                .onFocusChanged { f = it.isFocused; if (it.isFocused) on = i }
                .clip(RoundedCornerShape((10 * s).dp)).background(if (f) th.sel else Color.Transparent)
                .tvPress(onKey = { ev ->
                    val out = ev.key == Key.DirectionLeft || ev.key == Key.Back
                    if (out && ev.type == (if (ev.key == Key.Back) KeyEventType.KeyUp else KeyEventType.KeyDown)) onLeave()
                    out || ev.key == Key.DirectionRight
                }, onClick = { choose(row, i) })
                .heightIn(min = (32 * s).dp).padding(horizontal = (10 * s).dp, vertical = (5 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                val ink = if (f) th.selInk else th.ink
                Box(Modifier.size((14 * s).dp).border(((if (i == at) 4 else 1.6f).toFloat() * s).dp, if (i == at) ink else ink.copy(alpha = 0.45f), CircleShape))
                Spacer(Modifier.width((11 * s).dp))
                Column {
                    Text(options[i], color = if (f || i == at) ink else ink.copy(alpha = 0.8f), fontSize = (13 * s).sp, fontWeight = if (i == at) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    row.about.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { Text(it, color = ink.copy(alpha = 0.62f), fontSize = (10.5f * s).sp, maxLines = if (f) 3 else 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

/** The selection in a preview: its ground is dark in the light theme too, where the theme's own is black. */
private val previewSel: Color @Composable get() = LocalTheme.current.let { if (it.light) Color.White else it.sel }
private val previewSelInk: Color @Composable get() = LocalTheme.current.let { if (it.light) Color(0xFF0B0E13) else it.selInk }

/** The home screen, small: its own picture with the title, the clock and the posters as they're set. */
@Composable
private fun HomePreview(app: GlassApp, s: Float) {
    val st = app.settings
    val env = LocalGlassEnv.current
    val accent = LocalAccent.current
    val th = LocalTheme.current
    val weather by app.weather.now.collectAsState()
    Canvas(Modifier.fillMaxSize()) {
        val pic = env.sharp ?: env.bmp
        if (pic != null) {
            val k = maxOf(size.width / pic.width, size.height / pic.height)
            val sw = size.width / k; val sh = size.height / k
            drawImage(pic, srcOffset = androidx.compose.ui.unit.IntOffset(((pic.width - sw) / 2f).toInt(), 0), srcSize = androidx.compose.ui.unit.IntSize(sw.toInt(), sh.toInt()),
                dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
        } else drawRect(Brush.linearGradient(listOf(Color(0xFF123A3A), Color(0xFF24345A))))
        drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.12f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f))))
    }
    val now = remember { System.currentTimeMillis() }
    if (st.topBar == TopBarRules.STAY) Row(Modifier.fillMaxWidth().padding((12 * s).dp), horizontalArrangement = if (st.clockPos == "right") Arrangement.End else Arrangement.Start) {
        Column(horizontalAlignment = if (st.clockPos == "right") Alignment.End else Alignment.Start) {
            val sky = weather?.takeIf { st.weatherMode != "off" }?.let { w -> if (st.weatherF) "${Math.round(w.tempC * 9 / 5 + 32)}°" else "${Math.round(w.tempC)}°" }
            st.clock24h
            RawText(listOfNotNull(sky, if (st.showClock) Dates.time(now) else null).joinToString("   "), color = Color.White, fontSize = (11 * s).sp, fontWeight = FontWeight.SemiBold)
            if (st.showDate) RawText(Dates.shortDay(now), color = Color.White.copy(alpha = 0.75f), fontSize = (9 * s).sp)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = (14 * s).dp, vertical = (12 * s).dp), verticalArrangement = Arrangement.Bottom) {
        if (st.titleMode != "hidden") Text("Your title", color = Color.White, fontSize = ((13 + 9 * st.titleScale.coerceAtMost(1.4f)) * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        for (n in 0 until st.synopsisLines.coerceAtMost(3)) Box(Modifier.padding(top = (4 * s).dp).width(((if (n % 2 == 0) 130 else 112) * s).dp).height((2.6f * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.42f)))
        Row(Modifier.padding(top = (7 * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
            Text("Play", color = previewSelInk, fontSize = (10.5f * s).sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(Ds.Pill).background(previewSel).padding(horizontal = (11 * s).dp, vertical = (3.5f * s).dp))
            for (n in 0..1) Box(Modifier.size((20 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.24f)))
        }
        // What's first under it (First under the picture): the apps' dock, or Continue watching's cards.
        if (st.homeFirst == "picture") Spacer(Modifier.height((14 * s).dp))
        else if (st.homeFirst != "apps") Row(Modifier.padding(top = (9 * s).dp), horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
            for (n in 0..3) Box(Modifier.width((60 * s).dp).height((32 * s).dp).clip(RoundedCornerShape((5 * s).dp)).background(if (n == 0) previewSel else Color.White.copy(alpha = 0.2f))) {
                if (n < 2) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (n == 0) 0.7f else 0.35f).height((2.5f * s).dp).background(accent))
            }
        } else Row(Modifier.padding(top = (9 * s).dp).fillMaxWidth().clip(RoundedCornerShape((8 * s).dp)).background(Color.White.copy(alpha = 0.2f)).padding((5 * s).dp), horizontalArrangement = Arrangement.spacedBy((5 * s).dp)) {
            for (n in 0 until st.dockApps) Box(Modifier.weight(1f).aspectRatio(1.67f).clip(RoundedCornerShape((4 * s).dp)).background(if (n == 0) previewSel else Color.White.copy(alpha = 0.26f)))
        }
    }
}

/** The guide, small: its size, logos and alignment as they're set in Live TV. */
@Composable
private fun GuidePreview(live: List<LiveRow>?, s: Float) {
    fun at(id: Int) = live?.firstOrNull { it.id == id }?.at ?: 0
    val compact = at(LiveRows.GUIDE_SIZE_ROW) == 1
    val large = at(LiveRows.GUIDE_SIZE_ROW) == 3
    val small = at(LiveRows.GUIDE_LOGOS_ROW) == 1
    val filled = at(LiveRows.GUIDE_FOCUS_ROW) == 1
    val grey = live?.firstOrNull { it.id == LiveRows.GUIDE_GREY_ROW }?.on == true
    Column(Modifier.fillMaxSize().padding((12 * s).dp), verticalArrangement = Arrangement.spacedBy(((if (compact) 3 else 5) * s).dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy((30 * s).dp), modifier = Modifier.padding(start = (56 * s).dp)) {
            val t = remember { System.currentTimeMillis().let { it - it % 1_800_000L } }
            for (n in 0..2) RawText(Dates.time(t + n * 1_800_000L), color = Color.White.copy(alpha = 0.6f), fontSize = (8.5f * s).sp, maxLines = 1)
        }
        val h = if (compact) 18 else if (large) 38 else 25
        for (n in 0 until (if (compact) 6 else if (large) 3 else 4)) Row(Modifier.fillMaxWidth().height((h * s).dp), horizontalArrangement = Arrangement.spacedBy((4 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width((52 * s).dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                val tint = if (grey) Color(0xFF8A93A0) else listOf(Color(0xFF4B82C4), Color(0xFFC0713C), Color(0xFF7A59B0), Color(0xFF3F9A6B))[n % 4]
                Box(Modifier.width(((if (small) 24 else 38) * s).dp).height(((h - (if (small) 9 else 5)) * s).dp).clip(RoundedCornerShape((4 * s).dp)).background(tint))
            }
            for ((m, w) in (if (n % 2 == 0) listOf(1.5f, 1f) else listOf(0.8f, 1.6f)).withIndex()) {
                val sel = n == 1 && m == 0
                Box(Modifier.weight(w).fillMaxHeight().clip(RoundedCornerShape((5 * s).dp)).background(if (sel) (if (filled) previewSel else Color.White.copy(alpha = 0.32f)) else Color.White.copy(alpha = 0.1f)),
                    contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.padding(start = (7 * s).dp).width(((if (m == 0) 46 else 30) * s).dp).height((3 * s).dp).clip(CircleShape).background(if (sel && filled) previewSelInk else Color.White.copy(alpha = if (sel) 0.95f else 0.45f)))
                }
            }
        }
    }
}

/** The player, small: a caption as it's set, over the bar with the channel's logo. */
@Composable
private fun PlayerPreview(live: List<LiveRow>?, s: Float) {
    fun row(id: Int) = live?.firstOrNull { it.id == id }
    val size = LiveOptions.CC_SIZES[(row(LiveRows.CC_SIZE_ROW)?.at ?: 1).coerceIn(LiveOptions.CC_SIZES.indices)]
    val color = Color(LiveOptions.CC_COLORS[(row(LiveRows.CC_COLOR_ROW)?.at ?: 0).coerceIn(LiveOptions.CC_COLORS.indices)])
    val style = row(LiveRows.CC_STYLE_ROW)?.at ?: LiveOptions.CC_BAND
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF1D5A3A), Color(0xFF0D2A1C))))) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(when (style) {
                LiveOptions.CC_BAND -> Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(vertical = (3 * s).dp)
                LiveOptions.CC_BOX -> Modifier.clip(RoundedCornerShape((3 * s).dp)).background(Color.Black.copy(alpha = 0.8f)).padding(horizontal = (8 * s).dp, vertical = (3 * s).dp)
                else -> Modifier
            }, contentAlignment = Alignment.Center) {
                val px = (size * 0.42f * s).sp
                if (style == LiveOptions.CC_OUTLINE) for ((x, y) in listOf(-1 to -1, 1 to -1, -1 to 1, 1 to 1))
                    Text("Captions look like this", color = Color.Black, fontSize = px, fontWeight = FontWeight.SemiBold, modifier = Modifier.graphicsLayer { translationX = x * 1.6f; translationY = y * 1.6f })
                Text("Captions look like this", color = color, fontSize = px, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.fillMaxWidth().padding((12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width((38 * s).dp).height((22 * s).dp).clip(RoundedCornerShape((5 * s).dp)).background(Color.White.copy(alpha = 0.85f)))
                Spacer(Modifier.width((9 * s).dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.width((92 * s).dp).height((4 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)))
                    Box(Modifier.padding(top = (7 * s).dp).fillMaxWidth().height((3 * s).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxWidth(0.55f).fillMaxHeight().background(LocalAccent.current))
                    }
                }
            }
        }
    }
}
