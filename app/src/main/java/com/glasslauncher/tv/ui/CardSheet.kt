package com.glasslauncher.tv.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HomeRows
import com.glasslauncher.tv.data.HomeSleep
import kotlinx.coroutines.delay

/*
 * A card's menu (hold OK or Menu): what it's about across the top, in its own wide picture where it has one; then its
 * lines, each with a drawn icon and no plate until it's selected, in groups: what plays or opens it, what else it can do,
 * what takes it away. A line with more behind it opens that in the sheet's place, and Back comes back to it.
 */

private const val SHEET_W = 392

/** The lines' icons, drawn from paths of 24 by 24. */
internal object MenuIcons {
    private val PATHS = mapOf(
        "play" to "M7 4.500l12.500 7.500L7 19.500z",
        "demand" to "M3 4.500h18v12H3zM8.500 20.500h7M10.500 8l4.500 2.500-4.500 2.500z",
        "again" to "M4.500 12a7.500 7.500 0 1 0 2.400-5.500M4.500 4v4h4",
        "page" to "M5 4h14v16H5zM8.500 8.500h7M8.500 12h7M8.500 15.500h4",
        "out" to "M13.500 4.500h6v6M19.500 4.500l-8.500 8.500M10 5.500H4.500v14h14V14",
        "check" to "M5 12.500l4.500 4.500L19 7.500",
        "plus" to "M12 5v14M5 12h14",
        "stack" to "M4 9h16v11H4zM6.500 5.500h11",
        "heart" to "M12 20S3.500 15 3.500 9a4.500 4.500 0 0 1 8.500-2 4.500 4.500 0 0 1 8.500 2c0 6-8.500 11-8.500 11z",
        "bin" to "M4.500 7h15M9.500 7V4.500h5V7M6.500 7l1 13h9l1-13M10.500 11v5.500M13.500 11v5.500",
        "bell" to "M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1h-15zM10.500 20.500h3",
        "record" to "M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4z",
        "stop" to "M6.500 6.500h11v11h-11z",
        "tv" to "M3 5h18v12H3zM8 21h8",
        "move" to "M12 3.500v17M3.500 12h17M9.500 6L12 3.500 14.500 6M9.500 18l2.500 2.500 2.500-2.500M6 9.500L3.500 12 6 14.500M18 9.500l2.500 2.500-2.500 2.500",
        "up" to "M12 19.500v-15M6 10.500l6-6 6 6",
        "down" to "M12 4.500v15M6 13.500l6 6 6-6",
        "hide" to "M4 4l16 16M9.500 6A9.500 9.500 0 0 1 21 12a11 11 0 0 1-2.500 3.500M6 8a11 11 0 0 0-3 4 9.500 9.500 0 0 0 12 5.500",
        "show" to "M3 12a9.800 9.800 0 0 1 18 0 9.800 9.800 0 0 1-18 0zM12 9.500a2.500 2.500 0 1 0 0 5 2.500 2.500 0 0 0 0-5z",
        "picture" to "M3.500 5h17v14h-17zM3.500 16l5-5 4 4 2.500-2.500 5.500 5M15.500 8.800v.01",
        "lock" to "M5.500 11h13v9h-13zM8.500 11V8a3.500 3.500 0 0 1 7 0v3",
        "info" to "M12 3.500a8.500 8.500 0 1 0 0 17 8.500 8.500 0 0 0 0-17zM12 11v5M12 7.800v.01",
        "no" to "M12 3.500a8.500 8.500 0 1 0 0 17 8.500 8.500 0 0 0 0-17zM6 6l12 12",
        "grid" to "M4 4h6.500v6.500H4zM13.500 4H20v6.500h-6.500zM4 13.500h6.500V20H4zM13.500 13.500H20V20h-6.500z",
        "sleep" to "M20 14.500A8.500 8.500 0 1 1 9.500 4 7 7 0 0 0 20 14.500z",
        "tune" to "M4 7h9M17 7h3M15 4.500v5M4 17h3M11 17h9M9 14.500v5",
        "pencil" to "M4.500 19.500l1-4.500L16 4.500l3.500 3.500L9 18.500zM13.500 7l3.500 3.500",
        "more" to "M4 6.500h16M4 12h16M4 17.500h10",
        "next" to "M9.500 6l6 6-6 6",
        "back" to "M14.500 6l-6 6 6 6",
    )

    fun path(name: String): String? = PATHS[name]

    /** The first words of a line and its icon; the more particular ones come first. */
    private val WORDS = listOf(
        "watch on demand" to "demand", "resume" to "play", "play" to "play", "watch" to "play", "start over" to "again",
        "open in" to "out", "open" to "page", "mark" to "check", "add to a collection" to "stack", "new collection" to "plus",
        "add to favorites" to "heart", "add" to "plus", "remind" to "bell", "cancel the reminder" to "bell",
        "cancel the recording" to "stop", "stop recording" to "stop", "record" to "record", "channels" to "tv",
        "move this row up" to "up", "move this row down" to "down", "move" to "move", "hide" to "hide", "show" to "show",
        "change icon" to "picture", "another picture" to "picture", "icon from" to "picture", "lock" to "lock", "unlock" to "lock",
        "app info" to "info", "not interested" to "no", "see all" to "grid", "sleep timer" to "sleep", "settings" to "tune",
        "also called" to "pencil", "row and page" to "more", "page options" to "more",
    )

    /** The icon for a line, by what it says in English; "" when it has none. What removes has the bin. Pure. */
    fun of(label: String): String {
        val l = label.trim().lowercase()
        if (destructiveChoice(l)) return "bin"
        return WORDS.firstOrNull { l.startsWith(it.first) }?.second.orEmpty()
    }
}

/** How a line of a menu reads: a leading ✓ (or the space kept for one) becomes a check at its end. Pure. */
internal fun menuWords(label: String): Pair<String, Boolean> =
    if (label.startsWith("✓")) label.drop(1).trimStart() to true else label.trimStart() to false

/** One line of a menu: icon, words, and at its end a value, a check or an arrow. White when selected, no plate at rest. */
@Composable
internal fun MenuLine(text: String, modifier: Modifier = Modifier, icon: String = "", value: String = "", checked: Boolean = false, opens: Boolean = false,
    red: Boolean = false, wraps: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = when { red -> if (onLightPlate(th, focused)) RedOnWhite else Red; focused -> th.selInk; else -> th.ink }
    val quiet = if (focused) th.selInk.copy(alpha = 0.66f) else th.text2
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(11.dp))
            .background(if (focused) th.sel else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .scrollWhen(focused)
            .clickable(onClick = onClick)
            .heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MenuIcons.path(icon)?.let { LineIcon(it, Modifier.size(17.dp), if (red || focused) ink else th.text2) }
        Text(text, color = ink, fontSize = 14.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = if (wraps) 4 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Text(value, color = quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        if (checked) LineIcon(MenuIcons.path("check")!!, Modifier.size(16.dp), ink)
        if (opens) LineIcon(MenuIcons.path("next")!!, Modifier.size(14.dp), quiet)
    }
}

@Composable
internal fun MenuRule() =
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).height(1.dp).background(LocalTheme.current.ink.copy(alpha = 0.1f)))

/** What's shown in the sheet: the card's own lines, a list opened from one of them, or the row's and the page's. */
private sealed interface Page {
    data object Main : Page
    data object RowAndPage : Page
    class Of(val menu: MenuDialog) : Page
}

/** The card's menu [d]. [guard]: the OK still held from opening it does nothing. */
@Composable
internal fun CardSheet(d: MenuDialog, guard: Modifier, onDismiss: () -> Unit) {
    var page by remember { mutableStateOf<Page>(Page.Main) }
    // The line a page was opened from: Back selects it again.
    var from by remember { mutableStateOf("") }
    val still = LocalReduceMotion.current
    val th = LocalTheme.current
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = { if (page != Page.Main) page = Page.Main else onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SheetEnter { enter ->
            Column(
                guard.width((SHEET_W * textGrow()).dp).then(enter).clip(shape).background(sheetFill()).border(0.6.dp, th.rim, shape)
                    .then(if (still) Modifier else Modifier.animateContentSize(tween(200, easing = Motion.EaseOut))),
            ) {
                key(page) {
                    val p = page
                    val shown = remember { Animatable(if (still || p == Page.Main && from.isEmpty()) 1f else 0f) }
                    LaunchedEffect(Unit) { shown.animateTo(1f, tween(180, easing = Motion.EaseOut)) }
                    val side = if (p == Page.Main) -1f else 1f
                    Column(Modifier.graphicsLayer { alpha = shown.value; translationX = side * (1f - shown.value) * 24.dp.toPx() }) {
                        val first = remember { FocusRequester() }
                        LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
                        when (p) {
                            Page.Main -> {
                                if (d.wide.isNotBlank()) WideHead(d) else SmallHead(d)
                                Lines {
                                    CardLines(d, first, from, onPage = { label, to -> from = label; page = Page.Of(to) }, onDismiss)
                                    if (d.common) {
                                        val words = commonWords(d)
                                        if (d.options.isNotEmpty()) MenuRule()
                                        MenuLine(words, if (from == words || d.options.isEmpty()) Modifier.focusRequester(first) else Modifier, icon = "more", opens = true) { from = words; page = Page.RowAndPage }
                                    }
                                }
                            }
                            Page.RowAndPage -> { PageHead(commonWords(d), if (inRow(d.row)) RowHere.title else ""); Lines { CommonLines(onDismiss, d.row, first) } }
                            is Page.Of -> { PageHead(p.menu.sub, p.menu.title); Lines { CardLines(p.menu, first, "", onPage = { _, to -> page = Page.Of(to) }, onDismiss) } }
                        }
                    }
                }
            }
        }
    }
}

private fun inRow(row: String) = row.isNotEmpty() && row != "Apps"
internal fun commonWords(d: MenuDialog) = if (inRow(d.row)) "Row and page options" else "Page options"

@Composable
private fun Lines(content: @Composable () -> Unit) =
    Column(Modifier.heightIn(max = 372.dp).verticalScroll(rememberScrollState()).padding(8.dp)) { content() }

@Composable
private fun CardLines(d: MenuDialog, first: FocusRequester, from: String, onPage: (String, MenuDialog) -> Unit, onDismiss: () -> Unit) {
    val start = d.options.indexOfFirst { it.first == from }.let { if (it >= 0) it else if (from.isEmpty()) 0 else -1 }
    val rules = if (d.names) emptySet() else CardMenu.rules(d.options.map { it.first })
    d.options.forEachIndexed { i, (label, action) ->
        if (i in rules) MenuRule()
        val (words, checked) = menuWords(label)
        val to = d.pages[label]
        MenuLine(words, if (i == start) Modifier.focusRequester(first) else Modifier, checked = checked, opens = to != null,
            icon = if (!d.names) MenuIcons.of(words) else if (label == "New collection") "plus" else "stack",
            red = !d.names && destructiveChoice(label)) {
            if (to != null) onPage(label, to()) else { onDismiss(); action() }
        }
    }
}

/** The top of a card with a wide picture: the picture from edge to edge, its logo or name on it, how far you are along its foot. */
@Composable
private fun WideHead(d: MenuDialog) {
    var logoOk by remember { mutableStateOf(d.logo.isNotBlank()) }
    Box(Modifier.fillMaxWidth().height(122.dp).background(Color(0xFF17171A))) {
        AsyncImage(sized(d.wide, "w780"), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.05f), 0.5f to Color.Black.copy(alpha = if (logoOk) 0.42f else 0.5f), 1f to Color.Black.copy(alpha = 0.88f))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 20.dp, bottom = 13.dp)) {
            if (logoOk) AsyncImage(sized(d.logo, "w500"), d.title, contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                onError = { logoOk = false }, modifier = Modifier.widthIn(max = 200.dp).height(44.dp))
            else Text(d.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (d.sub.isNotBlank()) Text(d.sub, color = Color.White.copy(alpha = 0.82f), fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (d.left && d.progress in 0f..1f) Text("${(100 - Math.round(d.progress * 100)).coerceIn(1, 100)}% left", color = Color.White.copy(alpha = 0.82f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        if (d.progress in 0f..1f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.28f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(d.progress).background(LocalAccent.current))
        }
    }
}

/** The top of a card with no wide picture (an app, a team, a channel's logo): its picture whole or cut to its shape, its name, a line on it. */
@Composable
internal fun SmallHead(d: MenuDialog, modifier: Modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)) {
    val th = LocalTheme.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (d.head != null) d.head.invoke()
        else if (d.picture.isNotBlank()) AsyncImage(sized(d.picture, "w342"), null, contentScale = if (d.shape.whole) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.width(d.shape.w.dp).height(d.shape.h.dp).let { if (d.shape.whole) it else it.clip(RoundedCornerShape(7.dp)).background(th.ink.copy(alpha = 0.08f)) })
        Column(Modifier.weight(1f)) {
            Text(d.title, color = th.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (d.sub.isNotBlank()) Text(d.sub, color = th.text2, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

/** The top of a list opened from a line: an arrow back, what it is, and what it's for. */
@Composable
private fun PageHead(title: String, sub: String) {
    val th = LocalTheme.current
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 20.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LineIcon(MenuIcons.path("back")!!, Modifier.size(17.dp), th.text2)
        Column(Modifier.weight(1f)) {
            Text(title, color = th.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, color = th.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** The sleep timer's steps (minutes; 0: off), as the quick panel has them. */
private val SLEEP_STEPS = listOf(0, 30, 60, 90, 120)

/**
 * What every card's menu keeps behind its last line: the row it's in (all of it, move it, hide it), Sleep timer (OK steps
 * it on, Off, 30 min … 2 h, the sheet staying) and the settings of the page it's on.
 */
@Composable
internal fun CommonLines(onDismiss: () -> Unit, row: String, first: FocusRequester) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as? GlassApp ?: return
    // The row the card is in: moved or hidden from right here, without going to Settings › Home › Rows on Home.
    val ofRow = inRow(row)
    val at0 = Modifier.focusRequester(first)
    if (ofRow) {
        val st = app.settings
        // The whole row as a page (filters, sort), for a row of titles.
        val all = remember { RowHere.items }
        if (all.size > 1) MenuLine("See all in this row", at0, icon = "grid", value = "${all.size}") { onDismiss(); RowHere.open.value = RowPageAsk(RowHere.title, all, RowHere.ranked, RowHere.collection) }
        // (The row right under the big picture stays there: Settings › Home › First under the picture.)
        val fixed = row == HomeRows.pinned(st.homeFirst)
        if (!fixed) {
            MenuLine("Move this row up", if (all.size > 1) Modifier else at0, icon = "up") { st.homeOrder = HomeRows.move(st.homeOrder, row, -1, st.homeFirst); onDismiss() }
            MenuLine("Move this row down", icon = "down") { st.homeOrder = HomeRows.move(st.homeOrder, row, 1, st.homeFirst); onDismiss() }
        }
        MenuLine("Hide this row", if (fixed && all.size <= 1) at0 else Modifier, icon = "hide") {
            st.homeHidden = (st.homeHidden.split(',').filter { it.isNotEmpty() } + row).distinct().joinToString(",")
            onDismiss()
            toast(ctx, Lang.tr("Row hidden. Settings › Home › Rows on Home brings it back"))
        }
        MenuRule()
    }
    var at by remember { mutableStateOf(HomeSleep.at(ctx)) }
    MenuLine("Sleep timer", if (ofRow) Modifier else at0, icon = "sleep", value = if (at == 0L) "Off" else "${((at - System.currentTimeMillis()) / 60_000L + 1)} min") {
        val minsLeft = if (at == 0L) 0 else ((at - System.currentTimeMillis()) / 60_000L).toInt()
        HomeSleep.set(ctx, SLEEP_STEPS.firstOrNull { it > minsLeft + 1 } ?: 0)
        at = HomeSleep.at(ctx)
    }
    MenuLine("Settings for this page", icon = "tune") {
        onDismiss()
        app.requestSettings.intValue = 0; app.requestSettingsRev.intValue++
    }
}
