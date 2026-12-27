package com.glasslauncher.tv.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.TitlePeople
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.flow.first

// The parts Search is made of: the line, the keys, the tabs, its cards and its rows.

/** Search's icons, as strokes in a 24 by 24 square ([PLAY] and [AGAIN] are filled). */
internal object SearchIcon {
    const val MIC = "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3z M5 11a7 7 0 0 0 14 0 M12 18v3"
    const val DELETE = "M9 6h11v12H9l-6-6z M12.5 10l4 4 M16.5 10l-4 4"
    const val CLOCK = "M4 12a8 8 0 1 0 16 0a8 8 0 1 0-16 0 M12 8v4l3 2"
    const val BELL = "M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15z M10 21h4"
    const val PLUS = "M12 5v14 M5 12h14"
    const val CHECK = "M5 12.5l4.5 4.5L19 7.5"
    const val SEARCH = "M5 11a6 6 0 1 0 12 0a6 6 0 1 0-12 0 M16 16l4 4"
    const val PLAY = "M7 4.5v15l12-7.5z"
    const val AGAIN = "M5 5h2.5v14H5z M20 5v14L9 12z"
    const val INFO = "M4 12a8 8 0 1 0 16 0a8 8 0 1 0-16 0 M12 11.5v4.5 M12 8v.2"
    const val GEAR = "M8 6h12 M4 6h1 M4 12h9 M17 12h3 M10 18h10 M4 18h3 M5 6a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0 M13.4 12a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0 M7 18a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0"
    const val SPACE = "M4 10v5h16v-5"
}

@Composable
internal fun Glyph(path: String, color: Color, size: Float, s: Float, modifier: Modifier = Modifier) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    val solid = path == SearchIcon.PLAY || path == SearchIcon.AGAIN
    Canvas(modifier.size((size * s).dp)) {
        val k = this.size.width / 24f
        scale(k, k, androidx.compose.ui.geometry.Offset.Zero) { drawPath(p, color, style = if (solid) Fill else Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
}

/** As high as [from] (×scale) going to [to] with [k], its content in the middle. */
private fun Modifier.between(k: State<Float>, from: Float, to: Float, s: Float): Modifier = layout { m, c ->
    val h = ((from + (to - from) * k.value) * s).dp.roundToPx()
    val p = m.measure(c.copy(minHeight = 0, maxHeight = maxOf((from * s).dp.roundToPx(), (to * s).dp.roundToPx())))
    layout(p.width, h) { p.place(0, (h - p.height) / 2) }
}

/**
 * The search line, its words as large as a title. OK on it: [onKeys] (Glassio's keys, [keysUp] while they're there), or with none
 * the TV's own keyboard, and what's typed goes to [onText] letter by letter. That
 * keyboard put away (its Search key: [onDone]; Back), the box is selected again. [empty]: what it says with nothing
 * in it; [name]: a mood picked, in its place. Before the words the microphone ([speak]); at the right end Clear (with something in it).
 * [k] at 1: small, once the selection has gone down to the results.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SearchBox(text: String, name: String, empty: String, k: State<Float>, s: Float, req: FocusRequester, up: FocusRequester?, down: FocusRequester, active: Boolean,
                       onText: (String) -> Unit, onDone: () -> Unit, speak: (() -> Unit)?, keysUp: Boolean = false, onKeys: (() -> Unit)? = null) {
    val th = LocalTheme.current
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember { FocusRequester() }
    var typing by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(0) }      // each OK asks again: one the TV didn't answer never blocks the next
    var focused by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (value.text != text) value = TextFieldValue(text, TextRange(text.length))      // a recent search, words said
    fun stop(then: () -> Unit) { if (typing) { typing = false; keyboard?.hide(); then() } }
    val again = { runCatching { req.requestFocus() }; Unit }
    // The keyboard put away with Back: it takes that press itself, so it's seen by its going.
    val up0 = rememberUpdatedState(WindowInsets.isImeVisible)
    LaunchedEffect(typing, asked) {
        if (!typing) return@LaunchedEffect
        value = value.copy(selection = TextRange(value.text.length))
        runCatching { field.requestFocus() }
        keyboard?.show()
        snapshotFlow { up0.value }.first { it }
        snapshotFlow { up0.value }.first { !it }
        stop(again)
    }
    LaunchedEffect(active) { if (!active) stop {} }
    // The keyboard goes over the page, whose results start above it: nothing is pushed up.
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val was = window?.attributes?.softInputMode
        window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        onDispose { keyboard?.hide(); if (was != null) window.setSoftInputMode(was) }
    }
    // Longer words, smaller letters: all of it on the line.
    val size = when { text.length <= 24 -> 40f; text.length <= 36 -> 29f; else -> 21f }
    val look = TextStyle(fontFamily = Inter, color = th.ink, fontSize = (size * s).sp, fontWeight = FontWeight.Bold)
    // As wide as its words, with room for the next letter while typing: with none, the field slides its first one out of view.
    val measurer = rememberTextMeasurer()
    val words = remember(value.text, look) { measurer.measure(value.text, look, maxLines = 1, softWrap = false).size.width }
    val wide = with(LocalDensity.current) { words.toDp() } + (34 * s).dp
    val dim = th.ink.copy(alpha = if (LocalHighContrast.current) 0.75f else if (focused || typing || keysUp) 0.6f else 0.42f)
    Box(Modifier.fillMaxWidth().between(k, 52f, 36f, s)) {
        Row(Modifier.fillMaxWidth().height((52 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            val sides = Modifier.nav(up = up, down = down)
            // (At the left, where it stays put as the words grow.)
            if (speak != null) RoundKey(SearchIcon.MIC, "Voice search", s, Modifier.graphicsLayer { val c = 1f - 0.2f * k.value; scaleX = c; scaleY = c }.then(sides).nav(left = FocusRequester.Cancel, right = req), speak)
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.graphicsLayer {
                    val c = 1f - 0.4f * k.value
                    scaleX = c; scaleY = c; transformOrigin = TransformOrigin(0f, 0.5f)
                }.padding(end = (8 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    @Composable fun Caret() = Box(Modifier.padding(horizontal = (2 * s).dp).graphicsLayer { alpha = if ((focused || keysUp) && !typing) 1f - k.value else 0f }.width((2.5f * s).dp).height((size * 0.95f * s).dp).clip(Ds.Pill).background(LocalAccent.current))
                    if (text.isEmpty()) Caret()
                    Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) RawText(name.ifEmpty { empty }, color = if (name.isEmpty()) dim else th.ink, fontSize = (40f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // (A field only while it's typed in with the TV's keyboard: one that's there all the time can get the selection as
                        // a recent search puts words in it, and Compose crashes measuring them on the line as it was.)
                        if (!typing) { if (text.isNotEmpty()) BasicText(text, style = look, maxLines = 1, softWrap = false) }
                        else BasicTextField(value, { v ->
                            val cut = if (v.text.length > 60) v.copy(text = v.text.take(60), selection = TextRange(60)) else v
                            value = cut
                            if (cut.text != text) onText(cut.text)
                        }, Modifier.width(wide).focusRequester(field).onPreviewKeyEvent { e ->
                            // With no keyboard on the screen (a real one is plugged in): the arrows and Back leave the line.
                            if (up0.value) false else when (e.nativeKeyEvent.keyCode) {
                                android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_DPAD_UP -> { if (e.type == KeyEventType.KeyUp) stop(again); true }
                                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { if (e.type == KeyEventType.KeyUp) stop(onDone); true }
                                android.view.KeyEvent.KEYCODE_DPAD_CENTER -> { if (e.type == KeyEventType.KeyUp) keyboard?.show(); true }
                                else -> false
                            }
                        }, singleLine = true, textStyle = look, cursorBrush = SolidColor(LocalAccent.current),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { stop(onDone) }))
                    }
                    if (text.isNotEmpty()) Caret()
                }
                // (Over the words: OK anywhere on them.)
                Box(sides.nav(left = edge(speak == null), right = edge(text.isEmpty())).focusRequester(req).onFocusChanged { focused = it.isFocused }
                    .tvPress(onKey = backKey()) { if (onKeys != null) onKeys() else { typing = true; asked++ } }.matchParentSize().semantics { contentDescription = text.ifEmpty { empty } })
            }
            if (focused && !typing && !keysUp) Text("Press OK to type", color = Text2, fontSize = (12.5f * s).sp, maxLines = 1, modifier = Modifier.padding(end = (6 * s).dp).graphicsLayer { alpha = 1f - k.value })
            if (text.isNotEmpty()) RoundKey(SearchIcon.DELETE, "Clear", s, Modifier.graphicsLayer { alpha = 1f - k.value }.then(sides).nav(left = req, right = FocusRequester.Cancel)) { again(); onText("") }
        }
    }
}

@Composable
private fun RoundKey(icon: String, label: String, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val said = Lang.tr(label)
    Box(modifier.onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick).size((38 * s).dp).clip(CircleShape)
        .background(if (focused) th.sel else if (th.light) th.surfaceHi else Color.White.copy(alpha = 0.12f)).semantics { contentDescription = said }, contentAlignment = Alignment.Center) {
        Glyph(icon, if (focused) th.selInk else th.ink, 18f, s)
    }
}

/** One of the tabs over the results (or a mood's lengths): it's the one on as soon as it's selected. */
@Composable
internal fun SearchTab(label: String, count: Int, on: Boolean, s: Float, modifier: Modifier, onPick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else if (on) th.ink else Text2
    Row(
        modifier.onFocusChanged { focused = it.isFocused; if (it.isFocused && !on) onPick() }.tvPress(onKey = backKey(), onClick = onPick)
            .height((30 * s).dp).clip(Ds.Pill)
            .background(if (focused) th.sel else if (on) (if (th.light) th.surfaceHi else Color.White.copy(alpha = 0.24f)) else Color.Transparent)
            .padding(horizontal = (13 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((6 * s).dp),
    ) {
        Text(label, color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (count > 0) RawText("$count", color = ink.copy(alpha = 0.75f), fontSize = (12.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** A pill with words in it (a recent search with its clock, a genre). */
@Composable
internal fun SearchPill(label: String, s: Float, modifier: Modifier, icon: String? = null, raw: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    Row(
        modifier.onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .height((32 * s).dp).clip(Ds.Pill).background(if (focused) th.sel else if (th.light) th.surfaceHi else Color.White.copy(alpha = 0.1f)).padding(horizontal = (14 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((7 * s).dp),
    ) {
        if (icon != null) Glyph(icon, ink, 13f, s)
        val m = Modifier.widthIn(max = (220 * s).dp)
        if (raw) RawText(label, m, ink, (12.5f * s).sp, FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(label, m, ink, (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row's heading on Search: a size larger than [DsHeading]'s. */
@Composable
internal fun SearchHeading(text: String, s: Float, modifier: Modifier = Modifier) =
    Text(text, color = LocalTheme.current.ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)

/** A picture that fills its box, asked for at the size it's shown. */
@Composable
internal fun Art(url: String, w: Int, h: Int, modifier: Modifier = Modifier.fillMaxSize(), fit: Boolean = false) {
    if (url.isBlank()) return
    val ctx = LocalContext.current
    AsyncImage(remember(url, w, h) { ImageRequest.Builder(ctx).data(url).size(w, h).build() }, null, contentScale = if (fit) ContentScale.Fit else ContentScale.Crop, modifier = modifier)
}

/** A mood (or a length), over a picture of a title that fits it. */
@Composable
internal fun MoodTile(label: String, picture: String, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.width((168 * s).dp).height((75 * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, apple = appleLook()).background(Color(0xFF2A2F36)),
    ) {
        Art(picture, 420, 188)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.7f), 0.85f to Color.Black.copy(alpha = 0.12f))))
        Text(label, color = Color.White, fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 2,
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = (12 * s).dp, vertical = (9 * s).dp))
    }
}

/**
 * A wide card with its words under it. [place]: its place in the chart, a big number before them, as in the Apple TV
 * app's Top charts (0: none). [logo]: shown whole on a plain ground when there's no picture (a channel's).
 */
@Composable
internal fun WideCard(picture: String, logo: String, place: Int, title: String, sub: String, s: Float, modifier: Modifier, tag: String = "", key: String = "",
                      onFocused: () -> Unit = {}, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    Column(Modifier.width((200 * s).dp).scrollInside()) {
        Box(
            modifier.fillMaxWidth().height((112.5f * s).dp).onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
                .tvPress(onLong = onLong, onKey = backKey(), onClick = onClick).cardFocus(s, focused, apple = appleLook()).background(if (th.light) th.surfaceHi else Color(0xFF24282E))
                .watchedBar(key, s),
            contentAlignment = Alignment.Center,
        ) {
            if (picture.isNotBlank()) Art(picture, 500, 281)
            else if (logo.isNotBlank()) Art(logo, 300, 160, Modifier.width((96 * s).dp).height((54 * s).dp), fit = true)
            else RawText(title, color = th.ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.padding((10 * s).dp))
        }
        Row(Modifier.padding(top = (9 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((9 * s).dp)) {
            if (place > 0) RawText("$place", color = th.ink, fontSize = (36 * s).sp, lineHeight = (36 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Column(Modifier.weight(1f)) {
                RawText(title, color = th.ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sub.ifBlank { " " }, color = Text2, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (tag.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(tag, s) }
                }
            }
        }
    }
}

/** Something found, as one line: what [SearchRow] shows and does. */
@Stable
internal class Found(
    val key: String, val title: String, val sub: String, val right: String = "", val picture: String = "", val logo: String = "", val round: Boolean = false,
    val app: String = "", val icon: String = "", val tag: String = "", val onLong: (() -> Unit)? = null, val act: () -> Unit,
)

/** One of the best results beside the top one, and a line of the Episodes and Apps tabs. */
@Composable
internal fun SearchRow(f: Found, s: Float, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    val soft = if (focused) th.selInk.copy(alpha = 0.72f) else Text2
    Row(
        modifier.fillMaxWidth().height((56 * s * textGrow()).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = f.onLong, onKey = backKey(), onClick = f.act)
            .clip(RoundedCornerShape((11 * s).dp)).background(if (focused) th.sel else if (th.light) th.surface else Color.White.copy(alpha = 0.1f)).padding(start = (6 * s).dp, end = (14 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((12 * s).dp),
    ) {
        val plate = if (focused) th.selInk.copy(alpha = 0.1f) else th.ink.copy(alpha = 0.08f)
        Box(Modifier.width((78 * s).dp).height((44 * s).dp).then(if (f.round || f.app.isNotEmpty() || f.icon.isNotEmpty()) Modifier else Modifier.clip(RoundedCornerShape((7 * s).dp)).background(plate)), contentAlignment = Alignment.Center) {
            when {
                f.round -> Box(Modifier.size((44 * s).dp).clip(CircleShape).background(plate)) { Art(f.picture, 120, 120) }
                f.app.isNotEmpty() -> ServiceIcon(f.app, s * 3.4f)
                f.icon.isNotEmpty() -> Box(Modifier.size((38 * s).dp).clip(CircleShape).background(plate), contentAlignment = Alignment.Center) { Glyph(f.icon, ink, 19f, s) }
                f.picture.isNotEmpty() -> Art(f.picture, 240, 135)
                f.logo.isNotEmpty() -> Art(f.logo, 180, 100, Modifier.width((60 * s).dp).height((32 * s).dp), fit = true)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((2 * s).dp)) {
            RawText(f.title, color = ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (f.sub.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.sub, color = soft, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (f.tag.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(f.tag, s, onLight = onLightPlate(th, focused)) }
            }
        }
        if (f.right.isNotBlank()) Text(f.right, color = soft, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** What Live TV has, across the page: its picture, what and where, when (with how far it is), and what OK does. */
@Composable
internal fun LiveRow(a: LiveHome.Airing, title: String, sub: String, whenIs: String, part: Int, act: String, icon: String, s: Float, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    val soft = if (focused) th.selInk.copy(alpha = 0.72f) else Text2
    Row(
        modifier.fillMaxWidth().height((62 * s * textGrow()).dp).onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onKey = backKey(), onClick = onClick)
            .clip(RoundedCornerShape((12 * s).dp)).background(if (focused) th.sel else if (th.light) th.surface else Color.White.copy(alpha = 0.09f)).padding(start = (6 * s).dp, end = (16 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((14 * s).dp),
    ) {
        Box(Modifier.width((89 * s).dp).height((50 * s).dp).clip(RoundedCornerShape((8 * s).dp)).background(if (focused) th.selInk.copy(alpha = 0.1f) else th.ink.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            if (a.art.isNotEmpty()) Art(a.art, 270, 150)
            else if (a.logo.isNotEmpty()) Art(a.logo, 200, 110, Modifier.width((68 * s).dp).height((36 * s).dp), fit = true)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy((3 * s).dp)) {
            RawText(title, color = ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                RawText(sub, color = soft, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (a.country.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(a.country, s, onLight = onLightPlate(th, focused)) }
            }
        }
        Column(Modifier.width((150 * s).dp), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
            Text(whenIs, color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (part > 0) Box(Modifier.width((110 * s).dp).height((4 * s).dp).clip(Ds.Pill).background(ink.copy(alpha = 0.22f))) {
                Box(Modifier.fillMaxWidth(part / 100f).fillMaxHeight().clip(Ds.Pill).background(ink))
            }
        }
        Row(Modifier.width((125 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((7 * s).dp, Alignment.End)) {
            Glyph(icon, ink, 15f, s)
            Text(act, color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
    }
}

/** Someone found: their photo, large and round, the name and what they do under it. [picked]: their titles are below. */
@Composable
internal fun FaceCard(p: TitlePeople.Person, picked: Boolean, s: Float, modifier: Modifier, onFocused: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width((132 * s).dp).scrollInside(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier.size((132 * s).dp).onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }.tvPress(onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, 66f, 1.08f, apple = appleLook()).clip(CircleShape).background(LocalTheme.current.surfaceHi)
            .border((2 * s).dp, if (picked) LocalAccent.current else Color.Transparent, CircleShape)) { Art(p.photo.replace("/w185", "/w342"), 320, 320) }
        Spacer(Modifier.height((11 * s).dp))
        RawText(p.name, color = LocalTheme.current.ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.role.isNotBlank()) Text(jobName(p.role), color = Text2, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What someone does, from TMDB's department ("Acting" → "Actor"). Pure. */
internal fun jobName(dept: String): String = when (dept) { "Acting" -> "Actor"; "Directing" -> "Director"; "Writing" -> "Writer"; "Production" -> "Producer"; "Creator" -> "Creator"; else -> dept }

/** A small outlined badge beside a title's facts (its age rating). */
@Composable
internal fun OutlineBadge(text: String, s: Float) = RawText(text, color = Color.White, fontSize = (11.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    modifier = Modifier.border((1 * s).dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape((4 * s).dp)).padding(horizontal = (6 * s).dp, vertical = (1.5f * s).dp))

/** The first result, big: its picture, its logo, what it is, and what can be done with it ([buttons]). */
@Composable
internal fun TopResult(h: HeroItem, facts: String, badges: List<String>, s: Float, buttons: @Composable RowScope.() -> Unit) {
    val dark = Color(0xFF081418)
    Box(Modifier.width((480 * s).dp).height((242 * s).dp).clip(RoundedCornerShape((14 * s).dp)).background(dark)) {
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width((420 * s).dp)) { Art(h.background.ifBlank { h.poster }, 900, 520) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to dark, 0.13f to dark, 0.36f to dark.copy(alpha = 0.9f), 0.76f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to dark.copy(alpha = 0.75f))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = (20 * s).dp, bottom = (18 * s).dp, end = (20 * s).dp), verticalArrangement = Arrangement.spacedBy((9 * s).dp)) {
            TopName(h, s)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
                Text(facts, color = Color.White, fontSize = (12.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 1)
                badges.forEach { OutlineBadge(it, s) }
            }
            Row(Modifier.padding(top = (3 * s).dp), horizontalArrangement = Arrangement.spacedBy((7 * s).dp), content = buttons)
        }
    }
}

/** Its logo (as everywhere: a black one drawn white, its name when it won't load), or its name when it has none. */
@Composable
private fun TopName(h: HeroItem, s: Float) {
    if (h.logo.isNotBlank() && h.logo !in emptyLogos) { Title(h, "logo", 0.62f, s); return }
    val long = h.name.length > 26
    RawText(h.name, color = Color.White, fontSize = ((if (long) 19f else 28.5f) * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
        lineHeight = ((if (long) 23f else 32f) * s).sp, modifier = Modifier.widthIn(max = (300 * s).dp))
}
