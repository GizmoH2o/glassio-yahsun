package com.glasslauncher.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The presets' page (Settings › Look › Presets): open, over Settings. */
object PresetsPage {
    internal val open = mutableStateOf(false)
}

private val INK = Color(0xFFF5F5F7)
private val SOFT = Color(0xFFC9CDD1)
private const val SUN = "M12 7.5a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9zM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M18.7 5.3l-1.4 1.4M6.7 17.3l-1.4 1.4"
private const val DUSK = "M3 18h18M6.5 14a5.5 5.5 0 0 1 11 0M12 4v2.500M4.500 7.500l1.700 1.700M19.500 7.500l-1.700 1.700"
private const val MOON = "M20 14.500A8.500 8.500 0 1 1 9.500 4a7 7 0 0 0 10.500 10.500z"
private const val PLUS = "M12 5v14M5 12h14"

private enum class At { GALLERY, CHANGES, YOURS }

/**
 * Whole looks, each seen on your own Home before you choose: the one selected large, the others as cards at the foot. Under
 * them, your own, and one for each part of the day.
 */
@Composable
internal fun PresetsPage(app: GlassApp, s: Float, onHome: () -> Unit, onClose: () -> Unit) {
    val st = app.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    val seen = rememberHomeSeen(app)
    val all = Presets.ALL + Presets.own(st)
    val on = Presets.on(st)
    var place by remember { mutableStateOf(At.GALLERY) }
    var at by remember { mutableIntStateOf(all.indexOfFirst { it.id == on }.coerceAtLeast(0)) }
    // One of yours deleted from its own page: the selection stays among those there are.
    val index = at.coerceIn(0, all.lastIndex)
    val p = all[index]
    /** Where the focus goes as the gallery comes: its card, or its buttons (come from Your own, or from what changes). */
    var toButtons by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<DialogState?>(null) }
    fun show(d: DialogState) { scope.launch { delay(80); dialog = d } }
    fun use(parts: Collection<PresetPart>) { Presets.use(st, p, parts); Presets.tell(ctx, st) }
    fun save() {
        dialog = TextEntry("Save how it is now", Presets.nextName(Lang.tr("My look"), Presets.own(st).map { it.name }), "A name for it") { name ->
            if (name.isNotBlank()) { Presets.save(st, name); toast(ctx, "Saved") }
        }
    }
    DisposableEffect(Unit) { PresetsPage.open.value = true; onDispose { PresetsPage.open.value = false } }
    BackHandler { when (place) { At.GALLERY -> onClose(); At.CHANGES -> { toButtons = true; place = At.GALLERY }; At.YOURS -> { toButtons = false; place = At.GALLERY } } }

    CompositionLocalProvider(LocalTheme provides homeTheme()) {
        Box(Modifier.fillMaxSize().background(Color(0xFF0B0E12)).focusGroup()) {
            Ground(picOf(seen, index)?.background.orEmpty(), still)
            AnimatedContent(place, transitionSpec = {
                val ms = if (still) Motion.PLAIN_MS else 300
                if (still || targetState == At.CHANGES || initialState == At.CHANGES) fadeIn(tween(ms)) togetherWith fadeOut(tween(ms / 2))
                else { val way = if (targetState == At.YOURS) 1 else -1
                    (fadeIn(tween(ms)) + slideInVertically(tween(ms)) { it / 6 * way }) togetherWith (fadeOut(tween(ms / 2)) + slideOutVertically(tween(ms)) { -it / 6 * way }) }
            }, label = "presets") { where ->
                // (The one going out keeps no focus: its place would hold the selection.)
                Box(Modifier.fillMaxSize().focusProperties { canFocus = where == place }) {
                    when (where) {
                        At.GALLERY -> Gallery(app, all, index, on, seen, s, toButtons, onAt = { at = it }, onUse = { use(PresetPart.entries) }, onHome = onHome,
                            onChanges = { place = At.CHANGES }, onUndo = { Presets.undo(st); Presets.tell(ctx, st); toast(ctx, "As it was before") }, onYours = { place = At.YOURS }, onHold = { q -> if (q.own) ownMenu(st, q, ::show, { dialog = it }) })
                        At.CHANGES -> Changes(app, p, picOf(seen, index), seen, s, onUse = { parts -> use(parts); toButtons = true; place = At.GALLERY }) { toButtons = true; place = At.GALLERY }
                        At.YOURS -> Yours(app, seen, s, onSave = ::save, onOpen = { id -> at = all.indexOfFirst { it.id == id }.coerceAtLeast(0); toButtons = true; place = At.GALLERY }, onUp = { toButtons = false; place = At.GALLERY },
                            onHold = { q -> ownMenu(st, q, ::show) { dialog = it } }, onSlot = { i -> dialog = slotMenu(st, i, ::show) })
                    }
                }
            }
        }
    }
    DialogHost(dialog) { dialog = null }
}

/** Each preset on a title of its own, as long as there are enough. */
internal fun picOf(seen: HomeSeen, i: Int) = if (seen.pictures.isEmpty()) null else seen.pictures[i.mod(seen.pictures.size)]

/** The picture of the preset selected, blurred and dark, behind everything. */
@Composable
private fun Ground(url: String, still: Boolean) {
    val ctx = LocalContext.current
    var soft by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isBlank()) { soft = null; return@LaunchedEffect }
        delay(160)      // going along the cards: only the one stopped at
        val r = coil3.SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(sized(url, "w300")).size(320, 180).allowHardware(false).build())
        val b = (r as? SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        withContext(Dispatchers.Default) { runCatching { blurredBackdrop(b, 70) }.getOrNull() }?.let { soft = it }
    }
    Crossfade(soft, animationSpec = tween(if (still) Motion.PLAIN_MS else 520), label = "ground") { b ->
        Box(Modifier.fillMaxSize()) {
            if (b != null) Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (LocalHighContrast.current) 0.88f else 0.54f)))
        }
    }
}

/** Asks for the focus till it's there (what it goes to is still being made). */
private suspend fun FocusRequester.takeFocus() { for (n in 0..12) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { requestFocus() }.getOrDefault(false)) return } }

@Composable
private fun Gallery(
    app: GlassApp, all: List<Preset>, at: Int, on: String, seen: HomeSeen, s: Float, toButtons: Boolean, onAt: (Int) -> Unit, onUse: () -> Unit, onHome: () -> Unit,
    onChanges: () -> Unit, onUndo: () -> Unit, onYours: () -> Unit, onHold: (Preset) -> Unit,
) {
    val p = all[at]
    val now = Presets.now(app.settings)
    val plain = Presets.then(app.settings, null)      // (what the one on set is put back before another goes on)
    fun lookOf(q: Preset) = if (q.id == on) now else plain + q.values()
    val main = remember { FocusRequester() }
    val undo = remember { FocusRequester() }
    val change = remember { FocusRequester() }
    val rail = remember(all.size) { List(all.size + 1) { FocusRequester() } }
    val list = remember { LazyListState((at - 1).coerceAtLeast(0)) }
    LaunchedEffect(Unit) { (if (toButtons) main else rail[at]).takeFocus() }
    val isOn = p.id == on
    val onName = all.firstOrNull { it.id == on }?.name
    Column(Modifier.padding(start = (EDGE * s).dp, top = (30 * s).dp).width((248 * s).dp).height((345 * s).dp)) {
        Text("Presets", color = INK, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height((20 * s).dp))
        Text(if (isOn) "On your TV now" else if (p.own) "Your own" else "${at + 1} of ${Presets.ALL.size}", color = SOFT, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height((5 * s).dp))
        PresetName(p, 28.5f, s, INK, 2)
        Spacer(Modifier.height((9 * s).dp))
        Text(if (p.own) "Every look and Home setting, as it was when you saved it." else p.about, color = INK, fontSize = (15 * s).sp, lineHeight = (20.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 5, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        val down = Modifier.focusProperties { right = FocusRequester.Cancel; left = FocusRequester.Cancel }
        // (One of your own deleted while it was on: still to be undone, without a name.)
        if (on.isNotEmpty()) Row(Modifier.padding(bottom = (10 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            DsButton("Undo", s * 1.12f, down.focusRequester(undo).focusProperties { up = FocusRequester.Cancel; this.down = main }) { onUndo(); runCatching { main.requestFocus() } }
            Spacer(Modifier.width((10 * s).dp))
            if (onName != null) RawText(Lang.tr("%s is on").replace("%s", if (all.first { it.id == on }.own) onName else Lang.tr(onName)) + "\u00A0\u00A0✓", color = INK, fontSize = (12.5f * s).sp, lineHeight = (15 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        DsButton(if (isOn) "See it on Home" else "Use it", s * 1.12f, down.focusRequester(main).focusProperties { up = if (on.isNotEmpty()) undo else FocusRequester.Cancel; this.down = change }, primary = true) { if (isOn) onHome() else onUse() }
        Spacer(Modifier.height((8 * s).dp))
        DsButton("Choose what changes", s * 1.12f, down.focusRequester(change).focusProperties { up = main; this.down = rail[at] }, onClick = onChanges)
    }
    // The large one: a moment after the card, so going along them stays quick.
    val shown by produceState(at, at, all.size) { if (value != at) delay(110); value = at }
    val shape = RoundedCornerShape((18 * s).dp)
    Box(Modifier.padding(start = (306 * s).dp, top = (30 * s).dp).size((614 * s).dp, (345 * s).dp).clip(shape).border((0.8f * s).dp, Color.White.copy(alpha = 0.26f), shape)) {
        Crossfade(shown, animationSpec = tween(if (LocalReduceMotion.current) Motion.PLAIN_MS else 260), label = "look") { i -> all.getOrNull(i)?.let { HomeLook(app, lookOf(it), seen, picOf(seen, i), s) } }
    }
    LazyRow(Modifier.padding(top = (398 * s).dp).fillMaxWidth().height((118 * s).dp).focusGroup().focusProperties { down = FocusRequester.Default }, state = list,
        contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (10 * s).dp), horizontalArrangement = Arrangement.spacedBy((14 * s).dp)) {
        items(all.size + 1) { i ->
            val q = all.getOrNull(i)
            RailCard(s, i == at, Modifier.focusRequester(rail[i]).focusProperties { up = main; if (i == 0) left = FocusRequester.Cancel; if (i == all.size) right = FocusRequester.Cancel }, name = q, isOn = q?.id == on,
                onFocus = { if (q != null) onAt(i) }, onDown = onYours, onLong = q?.takeIf { it.own }?.let { { onHold(it) } }, onClick = { if (q == null) onYours() else runCatching { main.requestFocus() } }) {
                if (q != null) HomeLook(app, lookOf(q), seen, picOf(seen, i), s, small = true) else SaveCard(s, 13f)
            }
        }
    }
    Row(Modifier.padding(top = (516 * s).dp).fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        LineIcon("M6 9.500l6 6 6-6", Modifier.size((11 * s).dp), SOFT)
        Spacer(Modifier.width((6 * s).dp))
        Text("Your own, and change by itself", color = SOFT, fontSize = (11 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** A preset's name: Glassio's in the language on, yours as you wrote it. */
@Composable
private fun PresetName(p: Preset, size: Float, s: Float, color: Color, lines: Int = 1, modifier: Modifier = Modifier) =
    RawText(if (p.own) p.name else Lang.tr(p.name), color = color, fontSize = (size * s).sp, lineHeight = (size * 1.12f * s).sp, fontWeight = FontWeight.Bold, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun RailCard(s: Float, here: Boolean, modifier: Modifier, name: Preset?, isOn: Boolean, onFocus: () -> Unit, onDown: () -> Unit, onLong: (() -> Unit)?, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val k = liftOf(focused, 1.07f)
    val shape = RoundedCornerShape((13 * s).dp)
    Column(Modifier.width((132 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier.graphicsLayer { scaleX = k; scaleY = k }.onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .tvPress(onLong = onLong, onKey = downKey(onDown), onClick = onClick)
            .size((132 * s).dp, (74 * s).dp).clip(shape).background(Color.White.copy(alpha = 0.06f))
            .then(if (focused) Modifier.border((2.4f * s).dp, INK, shape) else if (here) Modifier.border((1.2f * s).dp, INK.copy(alpha = 0.6f), shape) else Modifier), content = content)
        Spacer(Modifier.height((8 * s).dp))
        val ink = if (focused) INK else SOFT
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isOn) Text("✓ ", color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold)
            if (name != null) PresetName(name, 13f, s, ink) else Text("Save my own", color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Down does [go]. */
private fun downKey(go: () -> Unit): (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { ev ->
    (ev.key == Key.DirectionDown).also { if (it && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) go() }
}
private fun upKey(go: () -> Unit): (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { ev ->
    (ev.key == Key.DirectionUp).also { if (it && ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) go() }
}

@Composable
private fun BoxScope.SaveCard(s: Float, radius: Float) {
    Box(Modifier.fillMaxSize().drawBehind {
        val w = 1.2f * s * density
        drawRoundRect(INK.copy(alpha = 0.7f), topLeft = androidx.compose.ui.geometry.Offset(w, w), size = androidx.compose.ui.geometry.Size(size.width - 2 * w, size.height - 2 * w), cornerRadius = CornerRadius(radius * s * density),
            style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * s * density, 4 * s * density))))
    })
    LineIcon(PLUS, Modifier.align(Alignment.Center).size((24 * s).dp), INK)
}

/** What a preset changes, part by part: each can be left as you have it, and the picture beside shows what comes of it. */
@Composable
private fun Changes(app: GlassApp, p: Preset, pic: com.glasslauncher.tv.data.HeroItem?, seen: HomeSeen, s: Float, onUse: (List<PresetPart>) -> Unit, onCancel: () -> Unit) {
    val th = LocalTheme.current
    val now = Presets.now(app.settings)
    val parts = remember { PresetPart.entries.filter { p.sets[it].orEmpty().isNotEmpty() } }
    val taken = remember { mutableStateListOf<PresetPart>().also { it.addAll(parts) } }
    val whole = Presets.then(app.settings, p)
    val go = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.takeFocus() }
    Text("Presets", color = INK, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = (EDGE * s).dp, top = (30 * s).dp))
    val shape = RoundedCornerShape((18 * s).dp)
    Box(Modifier.padding(start = (EDGE * s).dp, top = (88 * s).dp).size((500 * s).dp, (281 * s).dp).clip(shape).border((0.8f * s).dp, Color.White.copy(alpha = 0.26f), shape)) {
        HomeLook(app, Presets.then(app.settings, p, taken), seen, pic, s)
    }
    Column(Modifier.padding(start = (EDGE * s).dp, top = (390 * s).dp).width((500 * s).dp)) {
        PresetName(p, 28.5f, s, INK)
        Spacer(Modifier.height((6 * s).dp))
        Text(if (p.own) "Every look and Home setting, as it was when you saved it." else p.about, color = INK, fontSize = (15 * s).sp, lineHeight = (20.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    val panel = RoundedCornerShape((20 * s).dp)
    Column(Modifier.padding(start = (560 * s).dp, top = (20 * s).dp).size((380 * s).dp, (500 * s).dp).clip(panel)
        .background(if (th.glass && !LocalHighContrast.current) Color(0xFF3A4048).copy(alpha = 0.72f) else th.sheet).border((0.8f * s).dp, Color.White.copy(alpha = if (LocalHighContrast.current) 0.7f else 0.22f), panel)
        .padding(horizontal = (24 * s).dp, vertical = (26 * s).dp).focusGroup()) {
        Text("What changes", color = INK, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text("Take all of it, or leave out what you like as it is.", color = SOFT, fontSize = (13.5f * s).sp, lineHeight = (17.5f * s).sp, maxLines = 2, modifier = Modifier.padding(top = (5 * s).dp, bottom = (12 * s).dp))
        parts.forEachIndexed { i, part ->
            val take = part in taken
            var f by remember { mutableStateOf(false) }
            val ink = if (f) th.selInk else INK
            Row(Modifier.padding(bottom = (8 * s).dp).then(if (i == 0) Modifier.focusRequester(first) else Modifier).focusProperties { if (i == parts.lastIndex) down = go }.onFocusChanged { f = it.isFocused }
                .clip(RoundedCornerShape((12 * s).dp)).background(if (f) th.sel else Color.White.copy(alpha = 0.09f)).tvPress(onClick = { if (take) taken.remove(part) else taken.add(part) })
                .fillMaxWidth().height((63 * s).dp).padding(horizontal = (15 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                LineIcon(part.icon, Modifier.size((17 * s).dp), ink)
                Spacer(Modifier.width((13 * s).dp))
                Column(Modifier.weight(1f)) {
                    Text(part.title, color = ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (!take) "Stays as you have it" else if (!Presets.changes(part, now, whole)) "Already as you have it" else p.says[part] ?: "As you saved it", color = ink.copy(alpha = 0.76f), fontSize = (12.5f * s).sp, lineHeight = (15 * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width((10 * s).dp))
                DsSwitch(take, s, onPlate = f)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            // (Everything left out: nothing to use.)
            if (taken.isNotEmpty()) DsButton("Use it", s * 1.12f, Modifier.focusRequester(go), primary = true) { onUse(taken.toList()) }
            DsButton("Cancel", s * 1.12f, if (taken.isEmpty()) Modifier.focusRequester(go) else Modifier, onClick = onCancel)
        }
    }
}

/** Your own presets, and one for each part of the day. */
@Composable
private fun Yours(app: GlassApp, seen: HomeSeen, s: Float, onSave: () -> Unit, onOpen: (String) -> Unit, onUp: () -> Unit, onHold: (Preset) -> Unit, onSlot: (Int) -> Unit) {
    val st = app.settings
    val now = Presets.now(st)
    val own = Presets.own(st)
    val on = Presets.on(st)
    val plain = Presets.then(st, null)
    val first = remember { FocusRequester() }
    val slot0 = remember { FocusRequester() }
    val flip = remember { FocusRequester() }
    LaunchedEffect(own.size) { first.takeFocus() }
    Text("Your own", color = INK, fontSize = (24 * s).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = (EDGE * s).dp, top = (30 * s).dp))
    LazyRow(Modifier.padding(top = (68 * s).dp).fillMaxWidth().height((186 * s).dp).focusGroup(), contentPadding = PaddingValues(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (12 * s).dp), horizontalArrangement = Arrangement.spacedBy((13 * s).dp)) {
        items(own.size + 1) { i ->
            val p = own.getOrNull(i)
            var f by remember { mutableStateOf(false) }
            val k = liftOf(f, 1.03f)
            val shape = RoundedCornerShape((15 * s).dp)
            Column(Modifier.width((210 * s).dp)) {
                Box(Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier).focusProperties { down = slot0; if (i == 0) left = FocusRequester.Cancel; if (i == own.size) right = FocusRequester.Cancel }
                    .graphicsLayer { scaleX = k; scaleY = k }.onFocusChanged { f = it.isFocused }.tvPress(onLong = p?.let { { onHold(it) } }, onKey = upKey(onUp), onClick = { if (p == null) onSave() else onOpen(p.id) })
                    .size((210 * s).dp, (118 * s).dp).clip(shape).background(Color.White.copy(alpha = 0.06f)).then(if (f) Modifier.border((2.4f * s).dp, INK, shape) else Modifier)) {
                    if (p != null) HomeLook(app, if (p.id == on) now else plain + p.values(), seen, picOf(seen, Presets.ALL.size + i), s) else SaveCard(s, 15f)
                }
                Spacer(Modifier.height((10 * s).dp))
                if (p != null) PresetName(p, 15f, s, INK) else Text("Save how it is now", color = INK, fontSize = (15 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (p == null) "Every look and Home setting" else if (p.id == on || PresetPart.entries.none { Presets.changes(it, now, plain + p.values()) }) "On your TV now" else "OK shows it large", color = SOFT, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = (3 * s).dp))
            }
        }
    }
    Column(Modifier.padding(start = (EDGE * s).dp, end = (EDGE * s).dp, top = (262 * s).dp)) {
        Text("Change by itself", color = INK, fontSize = (19 * s).sp, fontWeight = FontWeight.Bold)
        Text("A preset for each part of the day. It changes when nothing is playing.", color = SOFT, fontSize = (13.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (3 * s).dp))
        Spacer(Modifier.height((16 * s).dp))
        val slots = Presets.slots(st)
        val auto = st.presetAuto
        Row(horizontalArrangement = Arrangement.spacedBy((20 * s).dp)) {
            slots.forEachIndexed { i, slot ->
                val p = Presets.byId(st, slot.preset)
                var f by remember { mutableStateOf(false) }
                val th = LocalTheme.current
                val ink = if (f) th.selInk else INK
                Column(Modifier.weight(1f).then(if (i == 0) Modifier.focusRequester(slot0) else Modifier).focusProperties { up = first; down = flip }.onFocusChanged { f = it.isFocused }
                    .clip(RoundedCornerShape((15 * s).dp)).background(if (f) th.sel else Color.White.copy(alpha = if (LocalHighContrast.current) 0.2f else 0.11f)).tvPress(onClick = { onSlot(i) })
                    .graphicsLayer { alpha = if (auto || f) 1f else 0.62f }.height((116 * s).dp).padding((13 * s).dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LineIcon(listOf(SUN, DUSK, MOON)[i], Modifier.size((18 * s).dp), ink)
                        Spacer(Modifier.width((9 * s).dp))
                        Text(slot.name, color = ink, fontSize = (15.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        RawText(Lang.tr("From %s").replace("%s", clock(slot.at)), color = ink.copy(alpha = 0.8f), fontSize = (12.5f * s).sp, maxLines = 1)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size((106 * s).dp, (60 * s).dp).clip(RoundedCornerShape((9 * s).dp)).background(Color.Black.copy(alpha = 0.3f))) {
                            if (p != null) HomeLook(app, plain + p.values(), seen, picOf(seen, (Presets.ALL + own).indexOfFirst { it.id == p.id }.coerceAtLeast(0)), s, small = true)
                        }
                        Spacer(Modifier.width((12 * s).dp))
                        if (p != null) PresetName(p, 14.5f, s, ink, 2) else Text("Choose one", color = ink, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height((12 * s).dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            var f by remember { mutableStateOf(false) }
            val th = LocalTheme.current
            Row(Modifier.offset(x = (-10 * s).dp).focusRequester(flip).focusProperties { up = slot0; left = FocusRequester.Cancel; right = FocusRequester.Cancel; down = FocusRequester.Cancel }.onFocusChanged { f = it.isFocused }.clip(Ds.Pill).background(if (f) th.sel else Color.Transparent)
                .tvPress(onClick = { st.presetAuto = !auto; st.presetSlot = ""; if (!auto) st.autoLook = "off" }).padding(horizontal = (10 * s).dp, vertical = (6 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                DsSwitch(auto, s, onPlate = f)
                Spacer(Modifier.width((11 * s).dp))
                Text("Change by itself", color = if (f) th.selInk else INK, fontSize = (14.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            if (own.isNotEmpty()) Text("Hold OK on one of yours to rename, update or delete it", color = SOFT, fontSize = (12.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 420 as "7:00 AM", or "07:00" (the clock's choice). */
private fun clock(minutes: Int): String = Dates.time(java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, minutes / 60); set(java.util.Calendar.MINUTE, minutes % 60) }.timeInMillis)

/** One of yours, held: its name, how it is now in its place, or gone. */
private fun ownMenu(st: com.glasslauncher.tv.data.Settings, p: Preset, next: (DialogState) -> Unit, show: (DialogState) -> Unit) {
    show(MenuDialog(p.name, listOf(
        "Rename" to { next(TextEntry("Rename", p.name, "A name for it") { if (it.isNotBlank()) Presets.rename(st, p.id, it) }) },
        "Update to how it is now" to { Presets.update(st, p.id) },
        "Delete" to { next(MenuDialog(p.name, listOf("Delete it" to { Presets.delete(st, p.id) }, "Keep it" to { }), sub = "It can't be brought back. What's on your TV stays as it is.")) },
    )))
}

/** A part of the day: which preset, and from when. */
private fun slotMenu(st: com.glasslauncher.tv.data.Settings, i: Int, next: (DialogState) -> Unit): MenuDialog {
    val slot = Presets.slots(st)[i]
    fun mark(on: Boolean, name: String) = if (on) "✓  $name" else name
    fun times() = MenuDialog(Lang.tr(slot.name), (0 until 24).map { h -> mark(slot.at == h * 60, clock(h * 60)) to { when (i) { 0 -> st.presetDayAt = h * 60; 1 -> st.presetEveningAt = h * 60; else -> st.presetNightAt = h * 60 } } }, names = true, atTick = true)
    return MenuDialog(Lang.tr(slot.name), listOf(Lang.tr("Starts at") + "  ·  " + clock(slot.at) to { next(times()) }) + (Presets.ALL + Presets.own(st)).map { p ->
        mark(p.id == slot.preset, if (p.own) p.name else Lang.tr(p.name)) to { when (i) { 0 -> st.presetDay = p.id; 1 -> st.presetEvening = p.id; else -> st.presetNight = p.id } }
    }, names = true)
}
