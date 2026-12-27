package com.glasslauncher.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val LATIN = "abcdefghijklmnopqrstuvwxyz1234567890"
private const val CYRILLIC = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя-.'"
private const val COLUMNS = 6

/** What the keys do to the words: a letter at their end (60 at most, no space first or twice), or the last one gone. Pure. */
internal fun typedOn(words: String, key: String): String =
    if (key == " " && (words.isEmpty() || words.endsWith(" ")) || words.length >= 60) words else words + key

/** Where Right from the key [i] goes: the next one, or out of the keys (null) at a line's end. Pure. */
internal fun keyRight(i: Int, count: Int): Int? = if (i % COLUMNS == COLUMNS - 1 || i == count - 1) null else i + 1

/**
 * Glassio's keys for Search, brought by OK on the search line: the letters in order and the numbers at the left, what's
 * found beside them as it's typed, and over them the names it could be. Left and Right go between the keys and the
 * results; the key left is the one come back to. A keyboard's or the remote's own keys type too. [onDone]: to all the
 * results, the keys put away.
 */
@Composable
internal fun SearchKeys(text: String, names: List<String>, heading: String, lines: List<Found>, note: String, s: Float, line: FocusRequester, enter: FocusRequester,
                        mark: (String) -> Modifier, onText: (String) -> Unit, onName: (String) -> Unit, onDone: () -> Unit) {
    val th = LocalTheme.current
    val russian = Lang.code.value == "ru"
    var latin by rememberSaveable { mutableStateOf(!russian) }
    val letters = if (latin) LATIN else CYRILLIC
    var last by remember { mutableStateOf("0") }
    // What's selected stays while more is being found.
    var onNames by remember { mutableStateOf(false) }
    var onLines by remember { mutableStateOf(false) }
    var pills by remember { mutableStateOf(names) }
    var rows by remember { mutableStateOf(lines) }
    LaunchedEffect(names, onNames) { if (!onNames) pills = names }
    LaunchedEffect(lines, onLines) { if (!onLines) rows = lines }
    val pillRow = remember { RowEntry() }
    val found = remember { FocusRequester() }
    val foundAt = rememberLazyListState()
    LaunchedEffect(rows) { if (!onLines) foundAt.scrollToItem(0) }
    val over = if (pills.isEmpty()) line else pillRow.req
    val beside = if (rows.isEmpty()) FocusRequester.Cancel else found
    /** The key that's come back to has [enter]. */
    fun at(id: String): Modifier = (if (last == id) Modifier.focusRequester(enter) else Modifier).onFocusChanged { if (it.isFocused) last = id }
    fun delete() { if (text.isNotEmpty()) onText(text.dropLast(1)) }

    Column(Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
        val k = ev.nativeKeyEvent
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when {
            k.keyCode == android.view.KeyEvent.KEYCODE_DEL -> { delete(); true }
            k.unicodeChar > 0 && !Character.isISOControl(k.unicodeChar) && k.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER && k.keyCode != android.view.KeyEvent.KEYCODE_ENTER ->
                { onText(typedOn(text, k.unicodeChar.toChar().lowercase())); true }
            else -> false
        }
    }) {
        // The names it could be: one press instead of the rest of the letters.
        Box(Modifier.padding(top = (8 * s).dp).fillMaxWidth().height((32 * s).dp).onFocusChanged { onNames = it.hasFocus }) {
            LazyRow(state = pillRow.state, horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                itemsIndexed(pills, key = { _, n -> n }) { i, n ->
                    SearchPill(n, s, pillRow.of(i).nav(up = line, down = enter, left = edge(i == 0), right = edge(i == pills.lastIndex)), raw = true) { onName(n) }
                }
            }
        }
        Row(Modifier.padding(top = (12 * s).dp).fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy((26 * s).dp)) {
            Column(Modifier.width((312 * s).dp), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                letters.toList().chunked(COLUMNS).forEachIndexed { r, line6 ->
                    Row(horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                        line6.forEachIndexed { c, ch ->
                            val i = r * COLUMNS + c
                            LetterKey(ch.toString(), s, at("$i").nav(up = if (r == 0) over else null, left = edge(c == 0), right = if (keyRight(i, letters.length) == null) beside else null)) { onText(typedOn(text, ch.toString())) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                    WideKey("Space", s, 1.5f, at("space").nav(left = FocusRequester.Cancel), icon = SearchIcon.SPACE) { onText(typedOn(text, " ")) }
                    if (russian) WideKey(if (latin) "АБВ" else "ABC", s, 1f, at("abc"), raw = true) { latin = !latin }
                    WideKey("Delete", s, 1f, at("delete"), icon = SearchIcon.DELETE, repeats = true) { delete() }
                    WideKey("Clear", s, 1.1f, at("clear").nav(right = beside)) { onText("") }
                }
                Row { WideKey("Show all results", s, 1f, at("done").nav(down = FocusRequester.Cancel, left = FocusRequester.Cancel, right = beside), lit = text.trim().length >= 2, onClick = onDone) }
            }
            Column(Modifier.weight(1f).onFocusChanged { onLines = it.hasFocus }) {
                if (heading.isNotEmpty()) { SearchHeading(heading, s); Spacer(Modifier.height((8 * s).dp)) }
                if (rows.isEmpty()) { if (note.isNotEmpty()) Text(note, color = Text2, fontSize = (14.5f * s).sp, lineHeight = (21 * s).sp) }
                else LazyColumn(Modifier.fillMaxSize(), foundAt, verticalArrangement = Arrangement.spacedBy((6 * s).dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = (24 * s).dp)) {
                    itemsIndexed(rows, key = { _, f -> f.key }) { i, f ->
                        SearchRow(f, s, mark(f.key).then(if (i == foundAt.firstVisibleItemIndex) Modifier.focusRequester(found) else Modifier)
                            .nav(up = if (i == 0) over else null, down = if (i == rows.lastIndex) FocusRequester.Cancel else null, left = enter, right = FocusRequester.Cancel))
                    }
                }
            }
        }
    }
}

@Composable
private fun LetterKey(label: String, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    Box(modifier.onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick).width((47 * s).dp).height((38 * s).dp).keyPlate(focused, false, s), contentAlignment = Alignment.Center) {
        RawText(label, color = if (focused) th.selInk else th.ink, fontSize = ((if (focused) 21f else 17f) * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A key as wide as its share of the line: a word, or an icon that reads in every language. [repeats]: held, again and again. */
@Composable
private fun RowScope.WideKey(label: String, s: Float, share: Float, modifier: Modifier, icon: String = "", raw: Boolean = false, lit: Boolean = false, repeats: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    val said = if (raw) label else Lang.tr(label)
    var held by remember { mutableStateOf(false) }
    val back = backKey()
    Box(
        modifier.weight(share).onFocusChanged { focused = it.isFocused; if (!it.isFocused) held = false }.tvPress(onKey = { ev ->
            if (repeats && ev.isSelect && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount > 0) { held = true; if (ev.nativeKeyEvent.repeatCount % 2 == 1) onClick(); true }
            else back(ev)
        }) { if (held) held = false else onClick() }.height((38 * s).dp).keyPlate(focused, lit, s).semantics { contentDescription = said },
        contentAlignment = Alignment.Center,
    ) {
        if (icon.isNotEmpty()) Glyph(icon, ink, 19f, s)
        else RawText(said, Modifier.padding(horizontal = (10 * s).dp), ink, (13.5f * s).sp, FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Modifier.keyPlate(focused: Boolean, lit: Boolean, s: Float): Modifier {
    val th = LocalTheme.current
    val soft = if (LocalHighContrast.current) 0.24f else if (lit) 0.22f else 0.11f
    return clip(RoundedCornerShape((12 * s).dp)).background(if (focused) th.sel else if (th.light) th.surfaceHi else Color.White.copy(alpha = soft))
}
