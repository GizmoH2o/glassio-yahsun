package com.glasslauncher.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.AppEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Home's dock, as on Apple TV: your apps in one glass bar, under the big picture or at the page's end (Settings › Home ›
// First under the picture). Sizes at 960 wide.

/** Live TV's tile, and the Apps folder's ("All apps"), among the apps' packages. */
internal const val DOCK_LIVE = "__live__"
internal const val FOLDER_KEY = "__apps_folder__"

/** How many tiles the dock shows at once (Settings › Home › Apps in the dock). */
internal const val DOCK_MIN = 5
internal const val DOCK_MAX = 9

/** The dock's place: from the screen's sides and foot; the space around its tiles; its corners. */
internal const val DOCK_SIDE = 26f
internal const val DOCK_FOOT = 14f
internal const val DOCK_PAD = 14f
internal const val DOCK_RADIUS = 23f
internal const val DOCK_INNER = 960f - 2 * DOCK_SIDE - 2 * DOCK_PAD

/** A tile's width with [n] of them in the bar, and its height. Pure. */
internal fun dockTile(n: Int): Pair<Float, Float> {
    val k = n.coerceIn(DOCK_MIN, DOCK_MAX)
    val w = (DOCK_INNER - 16f * (k - 1)) / k
    return w to w.coerceAtMost(140f) * 0.598f      // (five are wider, not taller: the big picture keeps its room)
}

/** The bar's height with [n] tiles. Pure. */
internal fun dockHeight(n: Int): Float = dockTile(n).second + 2 * DOCK_PAD

/**
 * What the dock holds: Live TV first ([live]), then your [apps] in their order, All apps ([folder]) at [folderPos] or last.
 * With All apps there, only what fits in [n]: the rest are in it. Without it (or while one is being moved, [all]), every
 * app, and the bar scrolls. Pure.
 */
internal fun dockTiles(apps: List<String>, live: Boolean, folder: Boolean, folderPos: Int, n: Int, all: Boolean): List<String> {
    val room = (n - 1 - (if (live) 1 else 0)).coerceAtLeast(1)
    val shown = if (folder && !all) apps.take(room) else apps
    val out = ArrayList<String>(shown)
    if (folder) out.add(dockFolderAt(folderPos, minOf(room, apps.size)), FOLDER_KEY)
    if (live) out.add(0, DOCK_LIVE)
    return out
}

/** All apps' place among the apps, of [room] there's room for beside it: where it was put, else after them. Pure. */
internal fun dockFolderAt(folderPos: Int, room: Int): Int = if (folderPos in 0..room) folderPos else room

/** Which apps a dock has: all, all but the TV's inputs (they have a row of their own), or the inputs alone (that row, without the bar). */
internal enum class InputsShown { With, Without, Only }

internal const val TV_PATH = "M5.5 5h13a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 14.5v-7A2.5 2.5 0 0 1 5.5 5zM8 20.5h8"
internal const val GRID_PATH = "M5.5 4h3.5a1.5 1.5 0 0 1 1.5 1.5V9A1.5 1.5 0 0 1 9 10.5H5.5A1.5 1.5 0 0 1 4 9V5.5A1.5 1.5 0 0 1 5.5 4z" +
    "M15 4h3.5A1.5 1.5 0 0 1 20 5.5V9a1.5 1.5 0 0 1-1.5 1.5H15A1.5 1.5 0 0 1 13.5 9V5.5A1.5 1.5 0 0 1 15 4z" +
    "M5.5 13.5h3.5a1.5 1.5 0 0 1 1.5 1.5v3.5A1.5 1.5 0 0 1 9 20H5.5A1.5 1.5 0 0 1 4 18.5V15a1.5 1.5 0 0 1 1.5-1.5z" +
    "M15 13.5h3.5a1.5 1.5 0 0 1 1.5 1.5v3.5a1.5 1.5 0 0 1-1.5 1.5H15a1.5 1.5 0 0 1-1.5-1.5V15a1.5 1.5 0 0 1 1.5-1.5z"

/**
 * The dock. OK opens a tile, hold OK for its options. [over]: it's over the clear picture (else over the softened one,
 * further down the page: plain translucent glass looks the same there). [onAt]: the tile selected.
 */
@Composable
internal fun HomeDock(
    app: GlassApp, s: Float, focus: FocusRequester, up: FocusRequester, down: FocusRequester, folderFocus: FocusRequester, tileFocus: HashMap<String, FocusRequester>,
    movingPkg: String?, onMoveKey: (KeyEvent) -> Boolean, onMenu: (AppEntry) -> Unit, onFolder: () -> Unit, onFolderMenu: () -> Unit,
    inputs: InputsShown, over: Boolean, live: Boolean = false, onLive: () -> Unit = {}, onLiveMenu: () -> Unit = {}, onAt: (String) -> Unit = {},
) {
    val ctx = LocalContext.current
    val settings = app.settings
    val allApps by app.apps.apps.collectAsState()
    // Kids mode: only the apps chosen for it (hidden ones too, when chosen), and no Apps folder.
    val kids = settings.kidsMode
    val alone = inputs == InputsShown.Only
    val apps = remember(allApps, settings.dockOrder, settings.hiddenApps, settings.showMobileApps, kids, settings.kidsApps, inputs) {
        val all = if (kids) settings.kidsApps.toSet().let { ok -> app.apps.ordered(includeHidden = true).filter { it.pkg in ok } } else app.apps.ordered()
        when (inputs) {
            InputsShown.With -> all
            InputsShown.Without -> all.filterNot { com.glasslauncher.tv.data.Inputs.isInput(it.pkg) }
            InputsShown.Only -> all.filter { com.glasslauncher.tv.data.Inputs.isInput(it.pkg) }
        }
    }
    val byPkg = remember(apps) { apps.associateBy { it.pkg } }
    val n = settings.dockApps
    val keys = remember(apps, live, settings.showFolder, kids, settings.folderPos, n, movingPkg != null, alone) {
        dockTiles(apps.map { it.pkg }, live && !alone, settings.showFolder && !kids && !alone, settings.folderPos, n, all = movingPkg != null)
    }
    val scroll = rememberScrollState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Moving an app: it keeps the focus at every step (laid out again in its new place), and the row goes with it: it has
    // the focus already, so nothing else would bring it back into sight past the dock's end.
    LaunchedEffect(keys, movingPkg) {
        val p = movingPkg ?: return@LaunchedEffect
        delay(30)
        val at = keys.indexOf(p)
        if (at >= 0) {
            val (w, _) = dockTile(n)
            val step = if (alone) INPUT_W + INPUT_GAP else w + (DOCK_INNER - n * w) / (n - 1)
            val mid = with(density) { (((at + 0.5f) * step) * s).dp.toPx() } - scroll.viewportSize / 2f
            launch { scroll.animateScrollTo(mid.toInt().coerceIn(0, scroll.maxValue)) }
        }
        runCatching { (if (p == FOLDER_KEY) folderFocus else tileFocus[p])?.requestFocus() }
    }
    var last by remember { mutableStateOf<String?>(null) }
    var inside by remember { mutableStateOf(false) }
    // Put down past the dock's end, it's in All apps now: the selection goes to the dock's last tile, not lost.
    LaunchedEffect(keys) {
        if (last != null && last !in keys && inside) { last = keys.lastOrNull(); delay(50); runCatching { focus.requestFocus() } }
    }
    val entryKey = keys.firstOrNull { it == last } ?: keys.firstOrNull()
    val (tw, th) = dockTile(n)
    val gap = (DOCK_INNER - n * tw) / (n - 1)
    val tiles: @Composable () -> Unit = {
        keys.forEachIndexed { i, k ->
            key(k) {
                val mod = Modifier.then(if (k == entryKey) Modifier.focusRequester(focus) else Modifier)
                    .focusProperties { this.up = up; this.down = down; if (i == 0) left = FocusRequester.Cancel; if (i == keys.lastIndex) right = FocusRequester.Cancel }
                    .onFocusChanged { if (it.isFocused) { last = k; onAt(k) } }
                val e = byPkg[k]
                when {
                    k == DOCK_LIVE -> DockTile(app, null, "Live TV", TV_PATH, s, tw, th, false, mod, { false }, onLive, onLiveMenu)
                    k == FOLDER_KEY -> DockTile(app, null, "All apps", GRID_PATH, s, tw, th, movingPkg == FOLDER_KEY, mod.focusRequester(folderFocus), onMoveKey, onFolder, onFolderMenu)
                    e != null && alone -> InputCard(app, e, s, movingPkg == e.pkg, mod.focusRequester(tileFocus.getOrPut(e.pkg) { FocusRequester() }), onMoveKey,
                        { AppLock.open(app, ctx, e) }, { onMenu(e) })
                    e != null -> DockTile(app, e, e.label, "", s, tw, th, movingPkg == e.pkg, mod.focusRequester(tileFocus.getOrPut(e.pkg) { FocusRequester() }), onMoveKey,
                        { AppLock.open(app, ctx, e) }, { onMenu(e) })
                }
            }
        }
    }
    val holder = Modifier.onFocusChanged { inside = it.hasFocus }.focusGroup()
    if (alone) {
        Row(holder.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = (EDGE * s).dp, vertical = (12 * s).dp), horizontalArrangement = Arrangement.spacedBy((INPUT_GAP * s).dp)) { tiles() }
        return
    }
    // As many tiles as it has room for, it's as wide as the screen allows; with fewer, as wide as they are, in the middle.
    val wide = if (keys.size >= n) DOCK_INNER else keys.size * tw + (keys.size - 1).coerceAtLeast(0) * gap
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(Modifier.width(((wide + 2 * DOCK_PAD) * s).dp).height((dockHeight(n) * s).dp)) {
            DockPlate(settings.tileStyle, over && settings.appTiles == "glass", s)
            Row(holder.fillMaxSize().then(if (keys.size > n) Modifier.padding(horizontal = (4 * s).dp).horizontalScroll(scroll).padding(horizontal = ((DOCK_PAD - 4) * s).dp) else Modifier.padding(horizontal = (DOCK_PAD * s).dp)),
                horizontalArrangement = Arrangement.spacedBy((gap * s).dp), verticalAlignment = Alignment.CenterVertically) { tiles() }
        }
    }
}

/** An input's card, and the space between two: Continue watching's own measures. */
private const val INPUT_W = 168f
private const val INPUT_H = 95f
private const val INPUT_GAP = 18f

private fun inputPath(kind: String) = when (kind) {
    "game" -> "M7 7.5h10a5 5 0 0 1 5 5V14a3.5 3.5 0 0 1-6.3 2.1L14.5 14.5h-5L8.3 16.1A3.5 3.5 0 0 1 2 14v-1.5a5 5 0 0 1 5-5zM7.5 10v3M6 11.5h3M15.5 10.5h.01M17.5 12.5h.01"
    "disc" -> "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z"
    "sound" -> "M3 9h18v6H3zM6.5 12h.01M17.5 12h.01M10 12h4"
    "computer" -> "M5 5h14v10H5zM2 19h20"
    "box" -> "M4 9h16v7H4zM7.5 12.5h.01M10.5 12.5h5M7 16v2M17 16v2"
    else -> "M4.5 7.5h15v4.5l-2.5 4.5h-10L4.5 12zM8.5 11h7"
}

/** One of the TV's inputs: what's there (its own icon, when you gave it one), its name, which socket, and whether it's on. */
@Composable
private fun InputCard(app: GlassApp, entry: AppEntry, s: Float, moving: Boolean, modifier: Modifier, onMoveKey: (KeyEvent) -> Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val back = backKey()
    // The TV says when something is plugged in, wakes up or goes to sleep.
    val state by produceState(com.glasslauncher.tv.data.Inputs.stateOf(ctx, entry.pkg), entry.pkg) {
        val tm = ctx.getSystemService(android.content.Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager
        val told = object : android.media.tv.TvInputManager.TvInputCallback() {
            override fun onInputStateChanged(inputId: String, state: Int) {
                value = com.glasslauncher.tv.data.Inputs.stateOf(ctx, entry.pkg)
                com.glasslauncher.tv.data.Inputs.changed.trySend(Unit)
            }
        }
        val on = runCatching { tm?.registerCallback(told, android.os.Handler(android.os.Looper.getMainLooper())) }.isSuccess
        value = com.glasslauncher.tv.data.Inputs.stateOf(ctx, entry.pkg)
        awaitDispose { if (on) runCatching { tm?.unregisterCallback(told) } }
    }
    val list by com.glasslauncher.tv.data.Inputs.list.collectAsState()
    val input = list.firstOrNull { com.glasslauncher.tv.data.Inputs.PREFIX + it.id == entry.pkg }
    val port = input?.port ?: 0
    val words = com.glasslauncher.tv.data.Inputs.stateWords(state)
    val none = state == android.media.tv.TvInputManager.INPUT_STATE_DISCONNECTED
    val own by produceState<ImageBitmap?>(null, entry.pkg, app.icons.rev.intValue) { value = if (app.icons.fileFor(entry.pkg).exists()) app.apps.artwork(entry)?.bmp else null }
    GlanceCard(s, INPUT_W, INPUT_H, focused, modifier.onFocusChanged { focused = it.isFocused }.tvPress(onLong = onLong, onKey = { ev -> onMoveKey(ev) || back(ev) }, onClick = onClick)) { ink ->
        Box(Modifier.fillMaxSize().padding((13 * s).dp)) {
            val o = own
            if (o != null) androidx.compose.foundation.Image(o, null, contentScale = ContentScale.Fit, alignment = Alignment.TopStart, modifier = Modifier.width((74 * s).dp).height((30 * s).dp))
            else LineIcon(inputPath(com.glasslauncher.tv.data.Inputs.kind(entry.label, input?.what.orEmpty())), Modifier.size((26 * s).dp), ink.copy(alpha = if (none) 0.5f else 1f))
            if (moving) RawText("◀ ▶  ·  OK", color = ink, fontSize = (10 * s).sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.TopEnd))
            androidx.compose.foundation.layout.Column(Modifier.align(Alignment.BottomStart)) {
                RawText(entry.label, color = ink.copy(alpha = if (none) 0.6f else 1f), fontSize = (15 * s).sp, lineHeight = (18 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.scrollWhen(focused))
                // "HDMI 2" only when the name says something else.
                val socket = if (port > 0 && !entry.label.equals("HDMI $port", true) && !entry.label.equals("HDMI$port", true)) "HDMI $port" else ""
                val line = listOf(socket, Lang.tr(words)).filter { it.isNotEmpty() }.joinToString(" · ")
                if (line.isNotEmpty()) Row(Modifier.padding(top = (2 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                    if (words == "Ready") Box(Modifier.padding(end = (5 * s).dp).size((6 * s).dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF34C759)))
                    RawText(line, color = ink.copy(alpha = 0.72f), fontSize = (12 * s).sp, lineHeight = (15 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.scrollWhen(focused))
                }
            }
        }
    }
}

/**
 * A card that isn't a picture (an input, At a glance's), in the look chosen: glass over the softened page, black (Black
 * AMOLED), white (Black on white), solid (High contrast). [sky]: a ground of its own. What's in it is told its ink.
 */
@Composable
internal fun GlanceCard(s: Float, w: Float, h: Float, focused: Boolean, modifier: Modifier, sky: Pair<Color, Color>? = null, content: @Composable (Color) -> Unit) {
    val style = (LocalContext.current.applicationContext as GlassApp).settings.tileStyle
    val strong = LocalHighContrast.current
    val white = style == "bow" && !strong && sky == null
    val shape = RoundedCornerShape((GLANCE_R * s).dp)
    val ground = when {
        strong -> Brush.verticalGradient(listOf(Color(0xFF0A0A0A), Color(0xFF0A0A0A)))
        sky != null -> Brush.verticalGradient(listOf(sky.first, sky.second))
        style == "amoled" -> Brush.verticalGradient(if (focused) listOf(Color(0xFF26262A), Color(0xFF1A1A1D)) else listOf(Color(0xE60B0B0C), Color(0xE60B0B0C)))
        white -> Brush.verticalGradient(if (focused) listOf(Color.White, Color.White) else listOf(Color(0xE6FFFFFF), Color(0xCCFFFFFF)))
        else -> Brush.verticalGradient(if (focused) listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.22f)) else listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.10f)))
    }
    val ring = if (focused && white) Modifier.border((2.2f * s).dp, Ds.Ink, shape) else Modifier.border((0.75f * s).dp, Color.White.copy(alpha = if (strong) 0.6f else if (focused) 0.3f else 0.14f), shape)
    Box(modifier.width((w * s).dp).height((h * s).dp).cardFocus(s, focused, GLANCE_R, 1.045f).background(ground).then(ring)) { content(if (white) Ds.Ink else Color.White) }
}
private const val GLANCE_R = 15f

/** The bar itself, in the look chosen: glass over the picture, black (Black AMOLED), white (Black on white), solid (High contrast). */
@Composable
private fun DockPlate(style: String, glass: Boolean, s: Float) {
    val r = (DOCK_RADIUS * s).dp
    val shape = RoundedCornerShape(r)
    val edge = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.34f), 0.12f to Color.White.copy(alpha = 0.1f), 1f to Color.White.copy(alpha = 0.08f))
    when {
        LocalHighContrast.current -> Box(Modifier.fillMaxSize().clip(shape).background(Color.Black.copy(alpha = 0.86f)).border((1.2f * s).dp, Color.White.copy(alpha = 0.6f), shape))
        style == "amoled" -> Box(Modifier.fillMaxSize().clip(shape).background(Color.Black.copy(alpha = 0.72f)).border((0.75f * s).dp, Color.White.copy(alpha = 0.14f), shape))
        style == "bow" -> Box(Modifier.fillMaxSize().clip(shape).background(Color.White.copy(alpha = 0.42f)).border((0.75f * s).dp, Color.White.copy(alpha = 0.6f), shape))
        glass -> LiquidSurface(Modifier.fillMaxSize(), radius = r, refraction = 0.dp, bezel = (14 * s).dp, tint = Color.White.copy(alpha = 0.14f), slideInside = false, shared = true) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent))).border((0.75f * s).dp, edge, shape))
        }
        else -> Box(Modifier.fillMaxSize().clip(shape).background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.12f)))).border((0.75f * s).dp, edge, shape))
    }
}

/** One tile: an app's own banner or icon on the look's plate, or ([entry] null) a drawn icon with its name. */
@Composable
private fun DockTile(
    app: GlassApp, entry: AppEntry?, label: String, icon: String, s: Float, w: Float, h: Float, moving: Boolean, modifier: Modifier,
    onMoveKey: (KeyEvent) -> Boolean, onClick: () -> Unit, onLong: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val back = backKey()
    val settings = app.settings
    val white = settings.tileStyle == "bow"
    val radius = 13f
    // Only while it's on screen: Home is one long page, and every glass tile off it redrew its piece of the picture
    // with each frame the page moved (half of Home's frames late on the TV with Still Glass).
    var onScreen by remember { mutableStateOf(false) }
    Box(
        modifier.width((w * s).dp).height((h * s).dp)
            .onGloballyPositioned { c -> val b = c.boundsInWindow(); val seen = b.width > 0f && b.height > 0f; if (seen != onScreen) onScreen = seen }
            .onFocusChanged { focused = it.isFocused }
            .tvPress(onLong = onLong, onKey = { ev -> onMoveKey(ev) || back(ev) }, onClick = onClick)
            .cardFocus(s, focused, radius, if (moving) 1.12f else 1.09f)
            // White tiles (Black on white): the selected one gets a dark ring. Lifted a little and a shade greyer, it
            // was hard to pick out among the others.
            .then(if (focused && white) Modifier.border((2.2f * s).dp, Ds.Ink, RoundedCornerShape((radius * s).dp)) else Modifier),
        contentAlignment = Alignment.Center,
    // Settings › Home › Apps and icons › App tiles: Glass (live, the picture through) or Frosted (lighter for a slow TV).
    ) {
        if (onScreen) TilePlate(settings.tileStyle, focused, s, (radius * s).dp, flat = settings.appTiles != "glass") {
            if (entry == null) Row(verticalAlignment = Alignment.CenterVertically) {
                val ink = if (white) Ds.Ink else Color.White
                LineIcon(icon, Modifier.size((17 * s).dp), ink)
                Spacer(Modifier.width((6 * s).dp))
                Text(label, color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.scrollWhen(focused))
            } else {
                val art by produceState(app.apps.cachedArtwork(entry), entry.pkg, app.apps.artLook) { value = app.apps.artwork(entry) }
                // Colour on focus (Settings › Home › Apps and icons): the icons white at rest, the selected one in its own
                // colours on the focus plate chosen.
                if (settings.focusColor) {
                    val lit = animateFloatAsState(if (focused) 1f else 0f, tween(220), label = "appLit")
                    // On white tiles (Black on white) the icons rest dark: white glyphs (HDMI…) were white on white.
                    FocusColorArt(art, entry.label, s, lit, settings.focusPlate, restOnLight = white)
                } else IconArt(art, entry.label, settings.tileStyle, s)
            }
            if (moving) RawText("◀ ▶  ·  OK", color = Color.White, fontSize = (7 * s).sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (3 * s).dp).clip(RoundedCornerShape((4 * s).dp))
                    .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = (5 * s).dp, vertical = (1 * s).dp))
        }
    }
}

/**
 * Behind the page while the selected tile has no picture of a title to show: a soft wash of [art]'s colours (the app's
 * banner, a song's cover), or the plain dark ground. [shown]: whether it's wanted now.
 */
@Composable
internal fun DockStage(art: ImageBitmap?, shown: Boolean) {
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(if (LocalReduceMotion.current) 0 else 350), label = "dockStage")
    if (a <= 0.01f) return
    val wash by produceState<ImageBitmap?>(null, art) {
        value = art?.let { withContext(Dispatchers.Default) { runCatching { blurredBackdrop(it.asAndroidBitmap().let { b ->
            if (b.config == android.graphics.Bitmap.Config.HARDWARE) b.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else b }, 80) }.getOrNull() } }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = a }.background(Ds.Bg)) {
        wash?.let { androidx.compose.foundation.Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.6f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))))
    }
}
