package com.glasslauncher.tv.ui

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/*
 * Glassio's modern dialogs (Settings › Look & motion › Dialog style): tvOS's centred glass sheets over the dimmed,
 * blurred page, with Netflix's big clear actions. What's selected is a white plate with dark text; a destructive
 * choice reads red. Text is typed on Glassio's own keyboard; codes on a round number pad.
 */

/** Modern dialogs are on (the default). */
fun dialogsModern(ctx: Context): Boolean =
    (ctx.applicationContext as? com.glasslauncher.tv.GlassApp)?.let { a -> runCatching { a.settings.dialogStyle != "classic" }.getOrDefault(true) } ?: true

@Composable
fun rememberDialogsModern(): Boolean = dialogsModern(LocalContext.current)

private val SheetFill: Color @Composable get() = LocalTheme.current.sheet
private val SheetRim: Color @Composable get() = LocalTheme.current.rim
private val Soft: Color @Composable get() = LocalTheme.current.text2
internal val Red = Color(0xFFFF6961)
internal val RedOnWhite = Color(0xFFD70015)

/**
 * A sheet's own colour. The glass look's lets a little of the page through, which reads as glass only where the TV blurs
 * what's behind a window; where it can't, the page's words showed through the sheet's, so there it's solid.
 */
@Composable
internal fun sheetFill(): Color {
    val ctx = LocalContext.current
    val blurs = remember { Build.VERSION.SDK_INT >= 31 && runCatching { ctx.getSystemService(android.view.WindowManager::class.java).isCrossWindowBlurEnabled }.getOrDefault(false) }
    return if (blurs) SheetFill else SheetFill.copy(alpha = 1f)
}

/** The page behind a dialog: dimmed, and blurred where the TV can blur behind a window. */
@Composable
fun DialogBackdrop(dim: Float = 0.62f) {
    val view = LocalView.current
    LaunchedEffect(view) {
        val w = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: return@LaunchedEffect
        w.setDimAmount(dim)
        if (Build.VERSION.SDK_INT >= 31) runCatching {
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            w.attributes = w.attributes.apply { blurBehindRadius = 48 }
        }
    }
}

/** A centred glass sheet that settles in (a little scale and fade). */
@Composable
fun ModernSheet(width: Int, modifier: Modifier = Modifier, center: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    SheetEnter { enter -> Column(
        modifier.width((width * textGrow()).coerceAtMost(900f).dp).then(enter)
            .clip(shape).background(sheetFill()).border(0.6.dp, SheetRim, shape)
            .padding(horizontal = 18.dp, vertical = 20.dp),
        horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
    ) { content() } }
}

/** How every sheet comes in: the page behind it dims, and it settles in with a little scale and a fade ([content] gets that as a modifier). */
@Composable
internal fun SheetEnter(content: @Composable (Modifier) -> Unit) {
    DialogBackdrop()
    val enter = remember { Animatable(0f) }
    val still = LocalReduceMotion.current
    val follow = LocalFollowTvSpeed.current
    LaunchedEffect(Unit) { if (still) enter.snapTo(1f) else atOwnSpeed(follow) { enter.animateTo(1f, tween(240, easing = Motion.EaseOut)) } }
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * LocalTextScale.current)) {
        content(Modifier.graphicsLayer { alpha = enter.value; val k = 0.95f + 0.05f * enter.value; scaleX = k; scaleY = k })
    }
}

/** The sheet's title, centred, and an optional quieter line under it. */
@Composable
fun SheetTitle(title: String, sub: String = "") {
    if (title.isNotBlank()) Text(title, color = LocalTheme.current.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
    if (sub.isNotBlank()) {
        Spacer(Modifier.height(4.dp))
        Text(sub, color = Soft, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
    Spacer(Modifier.height(14.dp))
}

/** A big action: a white plate with dark text when selected, a faint glass one otherwise; [destructive] reads red. */
@Composable
fun SheetButton(text: String, modifier: Modifier = Modifier, destructive: Boolean = false, trailing: String = "", center: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val still = LocalReduceMotion.current
    val k by animateFloatAsState(if (focused && !still) 1.035f else 1f, tween(140), label = "sheetButton")
    val th = LocalTheme.current
    val ink = when { destructive -> if (onLightPlate(th, focused)) RedOnWhite else Red; focused -> th.selInk; else -> th.ink }
    Row(
        modifier.fillMaxWidth().graphicsLayer { scaleX = k; scaleY = k }
            .clip(RoundedCornerShape(50))
            .background(if (focused) LocalTheme.current.ink else LocalTheme.current.ink.copy(alpha = 0.08f))
            .onFocusChanged { focused = it.isFocused }
            .scrollWhen(focused)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start,
    ) {
        Text(text, color = ink, fontSize = 14.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = if (center) TextAlign.Center else TextAlign.Start,
            modifier = if (center) Modifier else Modifier.weight(1f))
        if (trailing.isNotEmpty()) Text(trailing, color = if (focused) LocalTheme.current.selInk else Soft, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/**
 * Whether a menu choice undoes or removes something (it reads red). Not Hide: every Hide (an app, a row, the scores)
 * is undone by its Show, and red made it look like Delete.
 */
fun destructiveChoice(label: String): Boolean {
    val l = label.trim().lowercase()
    return listOf("remove", "delete", "sign out", "forget", "clear", "uninstall", "reset", "unlink", "disconnect", "erase", "stop following")
        .any { l.startsWith(it) }
}

/** Whether a menu is a question with a way out ("Sign out?" · Sign out · Cancel): shown as a confirmation. */
fun isConfirmation(options: List<String>): Boolean =
    options.size == 2 && options[1].trim().lowercase() in setOf("cancel", "not now", "keep", "no", "keep it")

// MARK: - Keyboard

private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"
private const val DIGITS = "1234567890"
private const val SYMBOLS1 = "!@#\$%&*()-"
private const val SYMBOLS2 = "_=+[]{};:'"
private const val SYMBOLS3 = "\",.<>/?\\|~"

/**
 * Glassio's keyboard: the field at the top (dots for a secret), its blinking caret, then the keys (letters and
 * numbers, a page of symbols, shift, space, delete, ".com"). A remote's or a keyboard's own keys type too.
 */
@Composable
fun GlassKeyboardEntry(
    title: String, hint: String, initial: String, secret: Boolean, action: String,
    onDone: (String) -> Unit, onCancel: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    var symbols by remember { mutableStateOf(false) }
    var caps by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val now = remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(530); now.intValue++ } }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    fun type(s: String) { if (text.length < 500) text += if (caps && s.length == 1 && s[0].isLetter()) s.uppercase() else s; if (caps && s.length == 1) caps = false }
    fun delete() { if (text.isNotEmpty()) text = text.dropLast(1) }
    PhoneTypes(title, secret, text = { text }, set = { text = it.take(500) }, done = { onDone(text) })
    ModernSheet(620, Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val k = ev.nativeKeyEvent
        when {
            k.keyCode == android.view.KeyEvent.KEYCODE_DEL -> { delete(); true }
            // Letters, numbers and symbols from a keyboard or the remote's number keys (not OK or the arrows).
            k.unicodeChar > 0 && !Character.isISOControl(k.unicodeChar) && k.keyCode != android.view.KeyEvent.KEYCODE_DPAD_CENTER &&
                k.keyCode != android.view.KeyEvent.KEYCODE_ENTER -> { type(k.unicodeChar.toChar().toString()); true }
            else -> false
        }
    }) {
        SheetTitle(title, hint)
        // The field.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(LocalTheme.current.ink.copy(alpha = 0.10f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val shown = if (secret) "•".repeat(text.length) else text
            Text(shown.takeLast(48), color = LocalTheme.current.ink, fontSize = 17.sp, maxLines = 1)
            Box(Modifier.width(2.dp).height(20.dp).background(if (now.intValue % 2 == 0) LocalTheme.current.ink else Color.Transparent))
        }
        Spacer(Modifier.height(14.dp))
        val rows = if (symbols) listOf(SYMBOLS1, SYMBOLS2, SYMBOLS3, DIGITS)
            else listOf(LETTERS.substring(0, 10), LETTERS.substring(10, 20), LETTERS.substring(20) + ".-@_", DIGITS)
        rows.forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                row.forEachIndexed { i, ch ->
                    val label = if (caps && ch.isLetter()) ch.uppercaseChar().toString() else ch.toString()
                    Key(label, Modifier.width(48.dp).let { if (r == 0 && i == 0) it.focusRequester(first) else it }) { type(ch.toString()) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Key(if (caps) "⇧ ON" else "⇧", Modifier.width(70.dp), lit = caps) { caps = !caps }
            Key(if (symbols) "abc" else "&?#", Modifier.width(70.dp)) { symbols = !symbols }
            Key("space", Modifier.width(184.dp)) { type(" ") }
            Key(".com", Modifier.width(70.dp)) { type(".com") }
            Key("⌫", Modifier.width(70.dp)) { delete() }
            Key("✕", Modifier.width(46.dp)) { text = "" }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SheetButton("Cancel", Modifier.weight(1f), center = true, onClick = onCancel)
            SheetButton(action, Modifier.weight(1f), center = true) { onDone(text) }
        }
    }
}

@Composable
private fun Key(label: String, modifier: Modifier, lit: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.height(42.dp).clip(RoundedCornerShape(12.dp))
            .background(when { focused -> LocalTheme.current.ink; lit -> LocalTheme.current.ink.copy(alpha = 0.28f); else -> LocalTheme.current.ink.copy(alpha = 0.10f) })
            .onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (focused) LocalTheme.current.selInk else LocalTheme.current.ink, fontSize = if (label.length > 1) 12.sp else 16.sp, fontWeight = FontWeight.Medium) }
}

// MARK: - Code pad

/**
 * Four digits on a round number pad (1–9, clear, 0, delete) under four dots that fill as you type; [onCode] gets
 * each complete code (it answers true when it was right: else a shake and the dots empty). The remote's own number
 * keys type too.
 */
@Composable
fun CodePad(title: String, sub: String, onCode: (String) -> Boolean, onCancel: () -> Unit) {
    var code by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    var wrong by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    LaunchedEffect(wrong) {
        if (wrong == 0) return@LaunchedEffect
        repeat(3) { shake.animateTo(1f, tween(40)); shake.animateTo(-1f, tween(40)) }
        shake.animateTo(0f, tween(40)); code = ""
    }
    fun digit(d: Int) {
        if (code.length >= 4) return
        code += d
        if (code.length == 4 && !onCode(code)) wrong++
    }
    ModernSheet(340, Modifier.graphicsLayer { translationX = shake.value * 14 * density }.onPreviewKeyEvent { ev ->
        val k = ev.nativeKeyEvent.keyCode
        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (k) {
            in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> { digit(k - android.view.KeyEvent.KEYCODE_0); true }
            android.view.KeyEvent.KEYCODE_DEL -> { code = code.dropLast(1); true }
            else -> false
        }
    }) {
        SheetTitle(title, sub)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (i in 0 until 4) Box(Modifier.size(14.dp).clip(CircleShape)
                .background(if (i < code.length) LocalTheme.current.ink else Color.Transparent).border(1.5.dp, if (i < code.length) LocalTheme.current.ink else Soft, CircleShape))
        }
        Spacer(Modifier.height(18.dp))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "✕", "0", "⌫")
        keys.chunked(3).forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                row.forEachIndexed { c, label ->
                    RoundKey(label, if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier) {
                        when (label) { "✕" -> if (code.isEmpty()) onCancel() else code = ""; "⌫" -> code = code.dropLast(1); else -> digit(label.toInt()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundKey(label: String, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val still = LocalReduceMotion.current
    val k by animateFloatAsState(if (focused && !still) 1.08f else 1f, tween(120), label = "roundKey")
    Box(
        modifier.size(62.dp).graphicsLayer { scaleX = k; scaleY = k }.clip(CircleShape)
            .background(if (focused) LocalTheme.current.ink else LocalTheme.current.ink.copy(alpha = 0.10f))
            .onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (focused) LocalTheme.current.selInk else LocalTheme.current.ink, fontSize = 20.sp, fontWeight = FontWeight.Medium) }
}

// MARK: - Notices

/** Glassio's notices (instead of Android's toasts) while Glassio is in front: a glass pill at the bottom. */
object Notice {
    val now = mutableStateOf<Pair<String, Long>?>(null)
    /** Glassio's home activity is in front (MainActivity sets it). */
    @Volatile var front = false

    fun show(msg: String) {
        Handler(Looper.getMainLooper()).post { now.value = msg to SystemClock.uptimeMillis() }
        // Something that couldn't be done sounds so (Navigation sounds).
        if (looksLikeTrouble(msg)) Handoff.ctx?.let { com.glasslauncher.tv.live.NavSound.error(it) }
    }

    /** Whether a notice tells of something that couldn't be done. Pure. */
    internal fun looksLikeTrouble(msg: String): Boolean {
        val m = msg.lowercase()
        return listOf("couldn't", "can't", "cannot", "failed", "isn't set up", "not available", "no connection", "not found").any { it in m }
    }
}

/** The notice pill, over the home screen; it fades in, stays about four seconds, and fades away. */
@Composable
fun NoticeHost() {
    val n = Notice.now.value
    var shown by remember { mutableStateOf<String?>(null) }
    val a = remember { Animatable(0f) }
    LaunchedEffect(n) {
        if (n == null) return@LaunchedEffect
        shown = n.first
        a.animateTo(1f, tween(260, easing = Motion.EaseOut))
        delay(3_600)
        a.animateTo(0f, tween(220, easing = Motion.EaseIn))
        if (Notice.now.value === n) Notice.now.value = null
    }
    val msg = shown ?: return
    Box(Modifier.fillMaxSize().padding(top = 84.dp), contentAlignment = Alignment.TopCenter) {
        Text(msg, color = LocalTheme.current.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 3,
            modifier = Modifier.graphicsLayer { alpha = a.value; translationY = -(1f - a.value) * 22 * density }
                .clip(RoundedCornerShape(50)).background(SheetFill).border(0.6.dp, SheetRim, RoundedCornerShape(50))
                .padding(horizontal = 22.dp, vertical = 11.dp))
    }
}

/**
 * The one "No connection" banner for the whole app, under the top bar: after a few seconds offline (not for a blip),
 * until the TV is back online (then a "Back online" notice). Settings › Look & motion › No connection banner.
 */
@Composable
fun OfflineBanner(app: com.glasslauncher.tv.GlassApp) {
    val up = com.glasslauncher.tv.data.Online.up.value
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(up) {
        if (up) { shown = false; return@LaunchedEffect }
        delay(3_000)
        shown = true
    }
    val a by androidx.compose.animation.core.animateFloatAsState(if (shown && app.settings.offlineBanner && !Landing.up) 1f else 0f, tween(280, easing = Motion.EaseOut), label = "offline")
    if (a <= 0.001f) return
    Box(Modifier.fillMaxSize().padding(top = 84.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.graphicsLayer { alpha = a; translationY = -(1f - a) * 22 * density }
                .clip(RoundedCornerShape(50)).background(SheetFill).border(0.6.dp, SheetRim, RoundedCornerShape(50))
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFFF6B5E)))
            Text("No connection", color = LocalTheme.current.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text("What's saved still works", color = LocalTheme.current.text2, fontSize = 12.sp)
        }
    }
}
