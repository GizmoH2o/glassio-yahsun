package com.glasslauncher.tv.ui

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.Glog
import com.glasslauncher.tv.data.HomeProfiles
import com.glasslauncher.tv.data.HomeSleep
import com.glasslauncher.tv.data.Inputs
import com.glasslauncher.tv.data.NowPlaying
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Control Center asked for from outside Home (a terminal helper: --ez open_quick true), counted so each ask is seen once. */
object QuickAsk {
    val panel = mutableIntStateOf(0)
}

/** The app's looks, in the order they're offered: key → name. */
val LOOKS = listOf(
    "liquid" to "Frosted Glass", "clear" to "Clear Glass", "water_still" to "Still Glass",
    "water" to "Dynamic Glass", "amoled" to "Black AMOLED", "bow" to "Black on white",
)

/** The look's name; one put together by hand: Custom. */
fun lookName(key: String): String = LOOKS.firstOrNull { it.first == key }?.second ?: "Custom"

/** What Control Center shows, and how high its tiles are. Pure. */
object ControlCenterRules {
    /** The tiles that can be hidden (Settings › Home › Control Center), in their order: key → name. All settings always shows. */
    val CHOICES = listOf(
        "sleep" to "Sleep timer", "input" to "Input", "look" to "Look", "recents" to "Recent apps", "wifi" to "Wi-Fi",
        "bluetooth" to "Bluetooth", "tv" to "Picture, sound", "today" to "Today",
    )

    fun tiles(hidden: Set<String>, inputs: Boolean, today: Boolean, following: Boolean, camera: Boolean): List<String> = buildList {
        for ((k, _) in CHOICES) if (k !in hidden && (k != "input" || inputs) && (k != "today" || today)) add(k)
        if (following) add("following")
        if (camera) add("camera")
        add("settings")
    }

    /** Two to a row; an odd last one has its row to itself. */
    fun rows(tiles: List<String>): List<List<String>> = tiles.chunked(2)

    /** Everything fits the screen without scrolling: with more rows (or music on top) the tiles are a little lower. */
    fun tileHeight(rows: Int, music: Boolean): Float {
        val room = 496f - 32f - 38f - 10f - 48f - 10f - (if (music) 62f else 0f) - (rows - 1).coerceAtLeast(0) * 7f
        return (room / rows.coerceAtLeast(1)).coerceIn(38f, 59f)
    }

    /** The ring of the sleep timer: how much of the time asked for is left (1 to 0). */
    fun sleepShare(left: Int, asked: Int): Float = if (left <= 0) 0f else (left.toFloat() / maxOf(asked, left)).coerceIn(0f, 1f)

    /** Minutes left, counted up: just set to 15, it says 15. */
    fun sleepLeft(at: Long, now: Long): Int = if (at <= now) 0 else ((at - now + 59_999) / 60_000).toInt()

    val SLEEPS = listOf(15, 30, 45, 60, 90, 120)
}

/** One of the TV's inputs, as Control Center offers it. */
internal class CcInput(val id: String, val label: String, val under: String, val kind: String, val empty: Boolean, val open: () -> Unit)

/**
 * The TV's inputs: its HDMI ports and the like (passthrough) and its tuner, not apps' preview inputs. Apps' inputs
 * call themselves tuners too (Google Play Movies, VLC, IPTV apps), so a tuner only from the TV's own input service:
 * the package its HDMI inputs come from. Opened through the TV's own app as a channel (TCL's TV app takes them so;
 * content:// links with a channel type). A device that answers on a port (HDMI-CEC) shows by its own name, the port
 * under it. On a box plugged into a TV: the devices beside it on HDMI ([Inputs]).
 */
internal fun tvInputs(ctx: Context): List<CcInput> = runCatching {
    val tim = ctx.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return@runCatching emptyList()
    val all = tim.tvInputList.filter { !it.isHidden(ctx) }
    val tvPkgs = all.filter { it.isPassthroughInput }.map { it.serviceInfo.packageName }.toSet()
    val named = all.mapNotNull { it.parentId }.toSet()
    fun name(i: TvInputInfo) = (i.loadCustomLabel(ctx) ?: i.loadLabel(ctx))?.toString().orEmpty().ifBlank { if (i.type == TvInputInfo.TYPE_TUNER) "TV" else "Input" }
    all.filter { (it.isPassthroughInput && it.id !in named) || (it.type == TvInputInfo.TYPE_TUNER && it.serviceInfo.packageName in tvPkgs) }
        .map { info ->
            val kind = when (info.type) {
                TvInputInfo.TYPE_HDMI -> "hdmi"
                TvInputInfo.TYPE_TUNER -> "antenna"
                else -> "av"
            }
            val intent = if (info.isPassthroughInput)
                Intent(Intent.ACTION_VIEW).setDataAndType(TvContract.buildChannelUriForPassthroughInput(info.id), "vnd.android.cursor.item/channel")
            else Intent(Intent.ACTION_VIEW).setDataAndType(TvContract.buildChannelsUriForInput(info.id), "vnd.android.cursor.dir/channel")
            val label = name(info)
            val port = info.parentId?.let { p -> all.firstOrNull { it.id == p }?.let(::name) }.orEmpty()
            val empty = runCatching { tim.getInputState(info.id) == TvInputManager.INPUT_STATE_DISCONNECTED }.getOrDefault(false)
            CcInput(info.id, label, port, kind, empty) { go(ctx, intent, label) }
        }
        .sortedWith(compareBy({ listOf("hdmi", "av", "antenna").indexOf(it.kind) }, { it.under.ifEmpty { it.label } }))
}.getOrElse { Glog.w("TV inputs", it); emptyList() }

private fun go(ctx: Context, i: Intent, what: String) {
    runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { toast(ctx, "This TV can't open $what from here") }
}

/** The TV's own pages: [action], or its settings when it has no such page. */
internal fun tvPage(ctx: Context, action: String) {
    for (a in listOf(action, android.provider.Settings.ACTION_SETTINGS)) if (runCatching { ctx.startActivity(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    toast(ctx, "This screen is not available on this device")
}

/** What the TV is on the network by: Wi-Fi's tile says so. */
private fun network(ctx: Context): String = runCatching {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    when {
        caps == null -> "Not connected"
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "On a cable"
        else -> "Connected"
    }
}.getOrDefault("")

/** Icons, 24 by 24, as lines. */
private val ICONS = mapOf(
    "sleep" to "M20 14.5A8.5 8.5 0 1 1 9.5 4 7 7 0 0 0 20 14.5z",
    "input" to "M3 5h18v11H3zM8 20h8M12 8v5M9.5 10.8L12 13.3l2.5-2.5",
    "look" to "M12 3a9 9 0 1 0 0 18zM12 3a9 9 0 0 1 0 18",
    "recents" to "M4 8h12v12H4zM8 8V4h12v12h-4",
    "wifi" to "M2.5 9a14 14 0 0 1 19 0M5.5 12.5a9.5 9.5 0 0 1 13 0M8.5 16a5 5 0 0 1 7 0M12 19.5v.01",
    "bluetooth" to "M7 7.5l10 9-5 4.5V3l5 4.5-10 9",
    "tv" to "M3 5h18v12H3zM8 21h8",
    "settings" to "M4 7h9M17 7h3M15 4.5v5M4 17h3M11 17h9M9 14.5v5",
    "today" to "M4 5.5h16v14H4zM4 10h16M8.5 3v4M15.5 3v4",
    "following" to "M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1.1 5.9L12 16.9l-5.3 2.8 1.1-5.9-4.3-4.1 5.9-.8z",
    "camera" to "M3 7h12v10H3zM15 11l6-3.5v9L15 13",
    "picture" to "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2.500v2M12 19.500v2M2.500 12h2M19.500 12h2M5.300 5.300l1.400 1.400M17.300 17.300l1.400 1.400M18.700 5.300l-1.400 1.400M6.700 17.300l-1.400 1.400",
    "sound" to "M4 9.500h4l5-4v13l-5-4H4zM16.500 9a4 4 0 0 1 0 6M19 6.500a8 8 0 0 1 0 11",
    "gear" to "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM12 3v3M12 18v3M3 12h3M18 12h3M5.600 5.600l2.100 2.100M16.300 16.300l2.100 2.100M18.400 5.600l-2.100 2.100M7.700 16.300l-2.100 2.100",
    "hdmi" to "M3 8h18v4.500l-2.500 3.500h-13L3 12.500zM7.500 11.500h9",
    "av" to "M12 5a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4z",
    "antenna" to "M12 12v9M12 10a1.500 1.500 0 1 0 0 .01M8 14a5.500 5.500 0 0 1 0-7.500M16 14a5.500 5.500 0 0 0 0-7.500M5 17a10 10 0 0 1 0-13.500M19 17a10 10 0 0 0 0-13.500",
    "out" to "M8 16L16.500 7.500M9 7.500h7.500V15",
    "check" to "M5 12.500l4.500 4.500L19 7.500",
)

@Composable
private fun CcIcon(name: String, size: Float, color: Color, modifier: Modifier = Modifier) = LineIcon(ICONS.getValue(name), modifier.size(size.dp), color)

/** ◀ on something at the column's left edge: out of this page (or the column), as Back. Held down, it stops there. */
internal fun Modifier.leftIs(back: () -> Unit): Modifier = onPreviewKeyEvent { ev ->
    if (ev.key != Key.DirectionLeft) return@onPreviewKeyEvent false
    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) back()
    true
}

/** Something to select in the column: a plate that turns the selection's colour. [content] gets its text colours. */
@Composable
internal fun CcPlate(
    modifier: Modifier, radius: androidx.compose.ui.unit.Dp, rest: Color = ccRest(), grow: Float = 1.03f, name: String = "",
    onKey: ((KeyEvent) -> Boolean)? = null, onClick: () -> Unit, content: @Composable BoxScope.(ink: Color, soft: Color, focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val k = liftOf(focused, grow)
    Box(
        modifier.zIndex(if (focused) 1f else 0f).graphicsLayer { scaleX = k; scaleY = k }
            .onFocusChanged { focused = it.isFocused }.tvPress(onKey = onKey, onClick = onClick)
            .then(if (name.isEmpty()) Modifier else Modifier.semantics { contentDescription = Lang.tr(name) })
            .then(if (focused && !LocalReduceMotion.current) Modifier.drawBehind { drawCardShadow() } else Modifier)
            .clip(RoundedCornerShape(radius)).background(if (focused) th.sel else rest)
            .then(if (focused || rest == Color.Transparent) Modifier else Modifier.glassEdge(radius)),
        contentAlignment = Alignment.CenterStart,
    ) { content(if (focused) th.selInk else th.ink, if (focused) th.selInk.copy(alpha = 0.72f) else th.text2, focused) }
}

/** The light along a piece of glass's edge: bright at the top, faint down the sides, a little back at the bottom (the glass looks only). */
@Composable
private fun Modifier.glassEdge(radius: androidx.compose.ui.unit.Dp): Modifier = if (!LocalTheme.current.glass) this else
    border(0.8.dp, EDGE_LIGHT, RoundedCornerShape(radius))
private val EDGE_LIGHT = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.42f), 0.35f to Color.White.copy(alpha = 0.10f), 0.75f to Color.White.copy(alpha = 0.06f), 1f to Color.White.copy(alpha = 0.22f))

/** A tile's plate at rest: seen on the light look's white sheet too. */
@Composable
internal fun ccRest(): Color = LocalTheme.current.let { if (it.light) Color(0xFFEDEDF1) else if (it.glass) Color.White.copy(alpha = 0.13f) else it.surfaceHi }

@Composable
internal fun ccRaised(): Color = LocalTheme.current.let { if (it.light) Color(0xFFDCDCE2) else if (it.glass) Color.White.copy(alpha = 0.18f) else Color(0xFF3D3D44) }

/**
 * Control Center (the profile's button in the top bar): one column at the right that fits the screen. The weather and
 * who's watching, the song that's on, the volume, then tiles. A tile with choices opens its own page in the same
 * column (the sleep timer's ring, the inputs, the looks as pictures, the profiles, the cameras); Back returns to the
 * tile. The only way in to what used to be a menu, a panel and a chooser.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun ControlCenter(
    app: GlassApp, s: Float, isOpen: () -> Boolean, onClose: () -> Unit, onScreen: (Screen) -> Unit, onProfile: (HomeProfiles.Profile) -> Unit, onProfiles: () -> Unit,
) {
    val st = app.settings
    val ctx = LocalContext.current
    val th = LocalTheme.current
    val still = LocalReduceMotion.current
    var page by remember { mutableStateOf(if (MusicUi.openInMenu.value.also { MusicUi.openInMenu.value = false } && st.musicOn) "music" else "") }
    val reqs = remember { HashMap<String, FocusRequester>() }
    val req: (String) -> Modifier = { k -> Modifier.focusRequester(reqs.getOrPut(k) { FocusRequester() }) }
    /** What takes the selection as a page opens ("": its first), and each time it's asked for again. */
    var want by remember { mutableStateOf("") }
    var asks by remember { mutableIntStateOf(0) }
    var inside by remember { mutableStateOf(false) }
    val select: (String) -> Unit = { want = it; asks++ }
    val open: (String) -> Unit = { page = it; want = ""; asks++ }
    val back: () -> Unit = { if (page.isEmpty()) onClose() else if (page == "apps") open("music") else { want = page; page = ""; asks++ } }
    LaunchedEffect(asks) {
        repeat(20) {
            delay(25)
            if (!isOpen()) return@LaunchedEffect
            val r = reqs[want.ifEmpty { "first:$page" }] ?: reqs["first:$page"] ?: return@repeat
            if (runCatching { r.requestFocus() }.isSuccess && inside) return@LaunchedEffect
        }
    }
    // What was selected can go away by itself (the song ends, a tile has nothing to show any more): the column's first
    // takes over. Not while it's closing: the selection has gone back to Home then.
    LaunchedEffect(inside) { if (!inside) { delay(150); if (isOpen()) { want = ""; asks++ } } }
    BackHandler { back() }
    val enter = remember { Animatable(if (still) 1f else 0f) }
    val follow = LocalFollowTvSpeed.current
    LaunchedEffect(Unit) { atOwnSpeed(follow) { enter.animateTo(1f, tween(260, easing = Motion.EaseOut)) } }

    // The glass is made afresh while the column changes its size, and kept as a picture once it stands still.
    var moving by remember { mutableStateOf(true) }
    LaunchedEffect(page) { moving = true; delay(320); moving = false }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (th.glass) 0.38f else 0.55f))) {
        CcPanel(
            Modifier.align(Alignment.TopEnd).padding(top = (22 * s).dp, end = (24 * s).dp).width((352 * s).dp)
                .graphicsLayer { translationX = (1f - enter.value) * 40 * s * density }
                .onFocusChanged { inside = it.hasFocus }
                .focusProperties { @Suppress("DEPRECATION") exit = { FocusRequester.Cancel } }.focusGroup(), s, moving,
        ) { Column(
            Modifier.fillMaxWidth()
                .then(if (still) Modifier else Modifier.animateContentSize(tween(200, easing = Motion.EaseOut)))
                .padding(start = (15 * s).dp, end = (15 * s).dp, top = (17 * s).dp, bottom = (15 * s).dp),
            verticalArrangement = Arrangement.spacedBy((10 * s).dp),
        ) {
            when (page) {
                "sleep" -> SleepPage(s, req, select, back)
                "input" -> InputPage(app, s, req, back, onClose)
                "look" -> LookPage(app, s, req, back)
                "profile" -> ProfilePage(app, s, req, back, onProfile, onProfiles)
                "tv" -> TvPage(ctx, s, req, back)
                "camera" -> CameraPage(app, s, req, back, onClose)
                "music", "apps" -> {
                    CcHead(if (page == "apps") "Music apps" else "Music", s)
                    MusicPage(s, page == "apps", req, back, { open("apps") }, onClose)
                }
                else -> Tiles(app, s, req, open, onClose, onScreen)
            }
        } }
    }
}

/**
 * The column's own plate: Liquid Glass in the glass looks (Home's picture through it, bent at the rim), solid in the
 * black and white ones. It lies behind [content], never around it: picking another look makes a new plate, and what
 * was selected would go with the old one (the presses after it then reached Home behind).
 */
@Composable
private fun CcPanel(modifier: Modifier, s: Float, moving: Boolean, content: @Composable BoxScope.() -> Unit) {
    val th = LocalTheme.current
    val shape = RoundedCornerShape((32 * s).dp)
    // Still and Dynamic Glass don't blur what's behind: darker, or the words are lost on a bright picture.
    val dark = if (LocalHighContrast.current) 0.72f else if (th.style.startsWith("water")) 0.62f else 0.38f
    Box(modifier) {
        if (th.glass) GlassPanel(Modifier.matchParentSize(), radius = (32 * s).dp, style = th.style, darken = dark, cache = !moving) {
            Box(Modifier.matchParentSize().glassEdge((32 * s).dp))
        }
        else Box(Modifier.matchParentSize().clip(shape).background(th.sheet).border(0.8.dp, th.rim, shape))
        content()
    }
}

/** A page's name, with the way back before it. */
@Composable
private fun CcHead(title: String, s: Float, state: String = "") {
    val th = LocalTheme.current
    Row(Modifier.fillMaxWidth().height((30 * s).dp).padding(horizontal = (3 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        LineIcon("M14.5 5l-7 7 7 7", Modifier.size((15 * s).dp), th.text2)
        Spacer(Modifier.width((7 * s).dp))
        Text(title, color = th.ink, fontSize = (17 * s).sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (state.isNotEmpty()) Text(state, color = th.text2, fontSize = (11 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ───────────────────────────── the tiles ─────────────────────────────

@Composable
private fun Tiles(app: GlassApp, s: Float, req: (String) -> Modifier, open: (String) -> Unit, onClose: () -> Unit, onScreen: (Screen) -> Unit) {
    val st = app.settings
    val ctx = LocalContext.current
    val th = LocalTheme.current
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(5_000); value = System.currentTimeMillis() } }
    val inputs = remember { tvInputs(ctx) }
    val beside by Inputs.list.collectAsState()
    val net by produceState(network(ctx)) { while (true) { delay(3_000); value = withContext(Dispatchers.IO) { network(ctx) } } }
    val song = NowPlaying.track.collectAsState().value?.takeIf { st.musicMenu && it.title.isNotBlank() }
    val tiles = ControlCenterRules.tiles(st.ccHidden, inputs.isNotEmpty() || beside.isNotEmpty(), st.todayPage && !st.kidsMode,
        st.menuLive && !st.menuFollowing, st.menuCamera && st.cameras.any { Cam.parse(it) != null })
    val rows = ControlCenterRules.rows(tiles)
    val h = ControlCenterRules.tileHeight(rows.size, song != null)

    Row(Modifier.fillMaxWidth().height((38 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = (3 * s).dp, end = (8 * s).dp)) {
            Text("Control Center", color = th.ink, fontSize = (17 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val wx by app.weather.now.collectAsState()
            val w = wx?.takeIf { st.menuWeather }
            RawText(if (w == null) longDate() else listOf(w.temp(st.weatherF), Lang.weather(w.condition)).filter { it.isNotBlank() }.joinToString("  ·  "),
                color = th.text2, fontSize = (11.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val me = app.profiles.current()
        CcPlate(req("profile"), (18 * s).dp, name = "Who's watching", onClick = { open("profile") }) { ink, _, _ ->
            Row(Modifier.height((36 * s).dp).padding(start = (5 * s).dp, end = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                Letter(me.name, Color(accentArgb(app.profiles.accentOf(me))), 27 * s)
                Spacer(Modifier.width((7 * s).dp))
                RawText(me.name, color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = (84 * s).dp))
            }
        }
    }

    if (song != null) Row(Modifier.fillMaxWidth().height((52 * s).dp), horizontalArrangement = Arrangement.spacedBy((8 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        CcPlate(req("music").weight(1f).fillMaxHeight(), (24 * s).dp, onClick = { open("music") }) { ink, soft, _ ->
            Row(Modifier.padding(horizontal = (8 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                val art = remember(song.art) { song.art?.asImageBitmap() }
                Box(Modifier.size((36 * s).dp).clip(RoundedCornerShape((12 * s).dp)).background(ink.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Text("♪", color = ink, fontSize = (14 * s).sp)
                }
                Spacer(Modifier.width((10 * s).dp))
                Column(Modifier.weight(1f)) {
                    RawText(song.title, color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    RawText(Lang.tr(if (song.playing) "Now playing" else "Paused") + (if (song.artist.isBlank()) "" else "  ·  " + song.artist), color = soft, fontSize = (11 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        CcPlate(Modifier.size((44 * s).dp), (22 * s).dp, grow = 1.08f, name = if (song.playing) "Pause" else "Play", onClick = { NowPlaying.playPause() }) { ink, _, _ ->
            LineIcon(if (song.playing) "M8.5 6v12M15.5 6v12" else "M8 5l11 7-11 7z", Modifier.align(Alignment.Center).size((20 * s).dp), ink)
        }
    }

    VolumeRow(s)

    Column(verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
                row.forEachIndexed { c, k ->
                    val name: String
                    val state: String
                    val act: () -> Unit
                    when (k) {
                        "sleep" -> {
                            val left = ControlCenterRules.sleepLeft(HomeSleep.at(ctx), maxOf(now, System.currentTimeMillis()))
                            name = "Sleep timer"; state = if (left > 0) "$left min" else Lang.tr("Off"); act = { open(k) }
                        }
                        "input" -> {
                            name = "Input"
                            state = inputs.map { it.kind }.distinct().joinToString(", ") { when (it) { "hdmi" -> "HDMI"; "av" -> "AV"; else -> "TV" } }.ifEmpty { "HDMI" }
                            act = { open(k) }
                        }
                        "look" -> { name = "Look"; state = Lang.tr(lookName(st.theme)); act = { open(k) } }
                        "recents" -> { name = "Recent apps"; state = Lang.tr("Switch apps"); act = { onClose(); go(ctx, Intent(ctx, com.glasslauncher.tv.RecentsActivity::class.java), "Recent apps") } }
                        "wifi" -> { name = "Wi-Fi"; state = Lang.tr(net); act = { tvPage(ctx, android.provider.Settings.ACTION_WIFI_SETTINGS) } }
                        // Its own page on the TV: switching it off here would cut a Bluetooth remote off too.
                        "bluetooth" -> { name = "Bluetooth"; state = Lang.tr("Remotes, audio"); act = { tvPage(ctx, "com.android.tv.settings.ACCESSORIES_CONNECTED_DEVICES") } }
                        "tv" -> { name = "Picture, sound"; state = Lang.tr("The TV's settings"); act = { open(k) } }
                        "today" -> { name = "Today"; state = Lang.tr("What's on for you"); act = { onScreen(Screen.Today) } }
                        "following" -> { name = "Following"; state = Lang.tr("Teams and shows"); act = { onScreen(Screen.Following) } }
                        "camera" -> { name = "Camera"; state = st.cameras.firstNotNullOfOrNull { Cam.parse(it) }?.name.orEmpty(); act = { open(k) } }
                        else -> { name = "All settings"; state = "Glassio"; act = { onScreen(Screen.Settings) } }
                    }
                    val m = Modifier.weight(1f).height((h * s).dp).then(if (c == 0) Modifier.leftIs(onClose) else Modifier)
                    CcPlate(m.then(req(k)).then(if (k == tiles.first()) req("first:") else Modifier), (minOf(h / 2, 24f) * s).dp, onClick = act) { ink, soft, focused ->
                        Row(Modifier.padding(start = (9 * s).dp, end = (8 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                            val on = k == "sleep" && HomeSleep.at(ctx) > 0L
                            Box(Modifier.size((30 * s).dp).clip(CircleShape).background(if (on) ink else ink.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                                CcIcon(k, 17 * s, if (!on) ink else if (focused) th.sel else if (th.light) Color.White else th.selInk)
                            }
                            Spacer(Modifier.width((8 * s).dp))
                            Column(Modifier.weight(1f)) {
                                Text(name, color = ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (state.isNotEmpty() && h >= 38f * textGrow()) RawText(state, color = soft, fontSize = (11 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A name's first letter on its colour. */
@Composable
private fun Letter(name: String, color: Color, size: Float) = Box(Modifier.size(size.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
    RawText(name.take(1).uppercase(), color = Color.White, fontSize = (size * 0.48f).sp, fontWeight = FontWeight.Bold)
}

/** The volume: − and + (held, they go on), how loud it is, and its number, which mutes. */
@Composable
private fun VolumeRow(s: Float) {
    val ctx = LocalContext.current
    val th = LocalTheme.current
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var muted by remember { mutableStateOf(audio.isStreamMute(AudioManager.STREAM_MUSIC)) }
    fun read() { volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC); muted = audio.isStreamMute(AudioManager.STREAM_MUSIC) }
    // The remote's own volume keys, and a soundbar's: followed while it's open.
    LaunchedEffect(Unit) { while (true) { delay(600); read() } }
    // The TV's own volume bar only where the number here can't tell (a soundbar or receiver sets it).
    fun turn(dir: Int) { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, if (audio.isVolumeFixed) AudioManager.FLAG_SHOW_UI else 0); read() }
    fun held(dir: Int): (KeyEvent) -> Boolean = { ev -> if (!ev.isSelect) false else { if (ev.type == KeyEventType.KeyDown) turn(dir); true } }
    val share by animateFloatAsState(if (muted) 0f else volume.toFloat() / max, tween(120), label = "volume")
    Row(Modifier.fillMaxWidth().height((48 * s).dp).clip(CircleShape).background(ccRest()).glassEdge((24 * s).dp).padding(horizontal = (8 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((10 * s).dp)) {
        CcPlate(Modifier.size((32 * s).dp).nav(left = FocusRequester.Cancel), (16 * s).dp, rest = ccRaised(), grow = 1.08f, name = "Volume down", onKey = held(AudioManager.ADJUST_LOWER), onClick = { turn(AudioManager.ADJUST_LOWER) }) { ink, _, _ ->
            LineIcon("M6 12h12", Modifier.align(Alignment.Center).size((17 * s).dp), ink)
        }
        Box(Modifier.weight(1f).height((7 * s).dp).clip(CircleShape).background(ccRaised()).drawBehind {
            drawRoundRect(th.ink, size = Size(size.width * share, size.height), cornerRadius = CornerRadius(size.height / 2))
        })
        CcPlate(Modifier.width((58 * s).dp).height((32 * s).dp), (16 * s).dp, rest = ccRaised(), grow = 1.06f, name = if (muted) "Unmute" else "Mute", onClick = { turn(AudioManager.ADJUST_TOGGLE_MUTE) }) { ink, _, _ ->
            RawText(if (muted) Lang.tr("Muted") else "$volume", color = ink, fontSize = ((if (muted) 11.5f else 13f) * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(horizontal = (4 * s).dp))
        }
        CcPlate(Modifier.size((32 * s).dp), (16 * s).dp, rest = ccRaised(), grow = 1.08f, name = "Volume up", onKey = held(AudioManager.ADJUST_RAISE), onClick = { turn(AudioManager.ADJUST_RAISE) }) { ink, _, _ ->
            LineIcon("M6 12h12M12 6v12", Modifier.align(Alignment.Center).size((17 * s).dp), ink)
        }
    }
}

// ───────────────────────────── the pages behind them ─────────────────────────────

/** The sleep timer: a ring that empties, when the TV goes to sleep, and the times to pick from. */
@Composable
private fun SleepPage(s: Float, req: (String) -> Modifier, select: (String) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val th = LocalTheme.current
    var at by remember { mutableLongStateOf(HomeSleep.at(ctx)) }
    var asked by remember { mutableIntStateOf(HomeSleep.minutes(ctx)) }
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(1_000); value = System.currentTimeMillis() } }
    val left = ControlCenterRules.sleepLeft(at, maxOf(now, System.currentTimeMillis()))
    fun set(m: Int) { HomeSleep.set(ctx, m); at = HomeSleep.at(ctx); asked = m }
    val ring by animateFloatAsState(ControlCenterRules.sleepShare(left, asked), tween(if (LocalReduceMotion.current) 0 else 400), label = "sleepRing")
    CcHead("Sleep timer", s)
    Row(Modifier.fillMaxWidth().padding(horizontal = (6 * s).dp, vertical = (4 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        val track = ccRaised()
        Box(Modifier.size((112 * s).dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding((5 * s).dp)) {
                val st = Stroke(9 * s * density, cap = StrokeCap.Round)
                drawArc(track, 0f, 360f, false, style = st)
                if (ring > 0.002f) drawArc(th.ink, -90f, 360f * ring, false, style = st)
            }
            if (left > 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RawText("$left", color = th.ink, fontSize = (31 * s).sp, fontWeight = FontWeight.SemiBold)
                RawText("min", color = th.text2, fontSize = (11 * s).sp)
            } else CcIcon("sleep", 38 * s, th.text2)
        }
        Spacer(Modifier.width((18 * s).dp))
        Column(Modifier.weight(1f)) {
            if (left > 0) {
                Text("The TV sleeps at", color = th.text2, fontSize = (12 * s).sp)
                RawText(android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(at)), color = th.ink, fontSize = (23 * s).sp, fontWeight = FontWeight.SemiBold)
            } else {
                Text("Off", color = th.ink, fontSize = (23 * s).sp, fontWeight = FontWeight.SemiBold)
                Text("Pick when the TV goes to sleep", color = th.text2, fontSize = (12 * s).sp, maxLines = 2)
            }
        }
    }
    val first = asked.takeIf { left > 0 && it in ControlCenterRules.SLEEPS } ?: 30
    ControlCenterRules.SLEEPS.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
            row.forEachIndexed { c, m ->
                CcPlate(Modifier.weight(1f).height((56 * s).dp).then(if (c == 0) Modifier.leftIs(back) else Modifier).then(req("m$m")).then(if (m == first) req("first:sleep") else Modifier),
                    (20 * s).dp, rest = if (left > 0 && m == asked) ccRaised() else ccRest(), name = "$m min", onClick = { set(m) }) { ink, soft, _ ->
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        RawText("$m", color = ink, fontSize = (18 * s).sp, fontWeight = FontWeight.SemiBold)
                        RawText("min", color = soft, fontSize = (10.5f * s).sp)
                    }
                    if (left > 0 && m == asked) CcIcon("check", 13 * s, ink, Modifier.align(Alignment.TopEnd).padding(top = (6 * s).dp, end = (6 * s).dp))
                }
            }
        }
    }
    if (left > 0) Row(horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
        WideButton("Turn off", s, Modifier.weight(1f).leftIs(back)) { set(0); select("m30") }
        WideButton("15 min more", s, Modifier.weight(1f)) { set((left + 15).coerceAtMost(240)) }
    }
}

/** A wide button at a page's foot, its words in the middle. */
@Composable
internal fun WideButton(label: String, s: Float, modifier: Modifier, onClick: () -> Unit) =
    CcPlate(modifier.height((40 * s).dp), (20 * s).dp, onClick = onClick) { ink, _, _ ->
        Text(label, color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = (12 * s).dp))
    }

/** The TV's inputs as cards: the socket, what's on it, and one with nothing plugged in set back. */
@Composable
private fun InputPage(app: GlassApp, s: Float, req: (String) -> Modifier, back: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val th = LocalTheme.current
    val own = remember { tvInputs(ctx) }
    val beside by Inputs.list.collectAsState()
    // A box: the devices on HDMI are asked for again.
    LaunchedEffect(Unit) { if (own.isEmpty()) withContext(Dispatchers.IO) { Inputs.refresh(app) } }
    val list = own.ifEmpty { beside.map { i -> CcInput(i.id, i.label, if (i.port > 0) "HDMI ${i.port}" else "", "hdmi", false) { Inputs.open(ctx, i.id) } } }.take(10)
    CcHead("Input", s)
    if (list.isEmpty()) {
        Text("No inputs found", color = th.text2, fontSize = (12 * s).sp, modifier = Modifier.padding((6 * s).dp).then(req("first:input")).leftIs(back).focusable())
        return
    }
    val first = list.firstOrNull { !it.empty } ?: list.first()
    // Lower with nothing to say under their names, and with many of them.
    val low = list.size > 8 || list.all { it.under.isEmpty() && !it.empty }
    Column(verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
        list.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
                row.forEachIndexed { c, i ->
                    CcPlate(Modifier.weight(1f).height(((if (low) 72 else 86) * s).dp).then(if (c == 0) Modifier.leftIs(back) else Modifier).then(if (i === first) req("first:input") else Modifier),
                        (20 * s).dp, onClick = { onClose(); i.open() }) { ink, soft, focused ->
                        val on = if (i.empty && !focused) 0.55f else 1f
                        CcIcon(i.kind, 24 * s, ink.copy(alpha = on), Modifier.align(Alignment.TopStart).padding(start = (12 * s).dp, top = (10 * s).dp).size((24 * s).dp))
                        Column(Modifier.align(Alignment.BottomStart).padding(start = (12 * s).dp, end = (12 * s).dp, bottom = (9 * s).dp)) {
                            RawText(i.label, color = ink.copy(alpha = on), fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val under = if (i.empty) Lang.tr("Nothing plugged in") else i.under
                            if (under.isNotEmpty()) RawText(under, color = soft, fontSize = (10.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The looks as small pictures of Home in each; the column takes the picked one on at once. */
@Composable
private fun LookPage(app: GlassApp, s: Float, req: (String) -> Modifier, back: () -> Unit) {
    val st = app.settings
    val th = LocalTheme.current
    CcHead("Look", s)
    val first = LOOKS.firstOrNull { it.first == st.theme }?.first ?: LOOKS.first().first
    val start = remember { first }
    LOOKS.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy((8 * s).dp)) {
            row.forEachIndexed { c, (k, name) ->
                CcPlate(Modifier.weight(1f).then(if (c == 0) Modifier.leftIs(back) else Modifier).then(if (k == start) req("first:look") else Modifier), (20 * s).dp, onClick = { st.applyTheme(k) }) { ink, _, _ ->
                    Column(Modifier.padding((5 * s).dp)) {
                        Canvas(Modifier.fillMaxWidth().height((70 * s).dp).clip(RoundedCornerShape((15 * s).dp))) { lookPicture(k) }
                        Row(Modifier.fillMaxWidth().height((25 * s).dp).padding(horizontal = (8 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = ink, fontSize = (12 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (st.theme == k) CcIcon("check", 14 * s, ink)
                        }
                    }
                }
            }
        }
    }
    CcPlate(Modifier.fillMaxWidth().height((42 * s).dp).leftIs(back), (21 * s).dp, onClick = { st.focusColor = !st.focusColor }) { ink, _, focused ->
        Row(Modifier.padding(horizontal = (12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Colour on focus", color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            DsSwitch(st.focusColor, s, onPlate = focused)
        }
    }
}

/** Home in a look, small: a picture (or the look's plain ground), the title and Play, and the apps on the look's plate. */
private fun DrawScope.lookPicture(key: String) {
    val w = size.width; val h = size.height
    val light = key == "bow"; val black = key == "amoled"
    if (light) drawRect(Color(0xFFF2F2F5)) else if (black) drawRect(Color.Black)
    else {
        drawRect(Brush.linearGradient(listOf(Color(0xFF2B4A6F), Color(0xFF7A5B7E), Color(0xFFD98A5B)), Offset.Zero, Offset(w, h)))
        drawCircle(Color(0xFFFFD29A), h * 0.2f, Offset(w * 0.76f, h * 0.36f))
    }
    val ink = if (light) Color(0xFF111114) else Color.White
    drawRoundRect(ink, Offset(w * 0.08f, h * 0.16f), Size(w * 0.34f, h * 0.10f), CornerRadius(h * 0.05f))
    drawRoundRect(ink.copy(alpha = 0.55f), Offset(w * 0.08f, h * 0.33f), Size(w * 0.24f, h * 0.06f), CornerRadius(h * 0.03f))
    val (fill, edge) = when (key) {
        "liquid" -> Color.White.copy(alpha = 0.40f) to Color.White.copy(alpha = 0.55f)
        "clear" -> Color.White.copy(alpha = 0.18f) to Color.White.copy(alpha = 0.28f)
        "bow" -> Color.White to Color(0x26000000)
        "amoled" -> Color(0xFF1C1C1F) to Color(0x33FFFFFF)
        else -> Color.White.copy(alpha = 0.07f) to Color.White.copy(alpha = 0.95f)
    }
    val at = Offset(w * 0.06f, h * 0.54f); val plate = Size(w * 0.88f, h * 0.34f); val r = CornerRadius(h * 0.12f)
    drawRoundRect(fill, at, plate, r)
    drawRoundRect(edge, at, plate, r, style = Stroke(h * 0.018f))
    // Dynamic Glass moves: its edge again, slipped aside.
    if (key == "water") drawRoundRect(Color.White.copy(alpha = 0.45f), at + Offset(w * 0.02f, h * 0.035f), Size(plate.width - w * 0.04f, plate.height - h * 0.07f), r, style = Stroke(h * 0.014f))
    for (i in 0..3) drawRoundRect(if (light) Color(0xFF111114) else Color.White.copy(alpha = if (i == 0) 1f else 0.6f),
        Offset(at.x + plate.width * (0.06f + i * 0.225f), at.y + plate.height * 0.26f), Size(plate.width * 0.19f, plate.height * 0.48f), CornerRadius(h * 0.05f))
}

/** Who's watching: the profiles as round pictures, the one on ringed. */
@Composable
private fun ProfilePage(app: GlassApp, s: Float, req: (String) -> Modifier, back: () -> Unit, onProfile: (HomeProfiles.Profile) -> Unit, onProfiles: () -> Unit) {
    val all = app.profiles.all()
    val me = app.profiles.current()
    val th = LocalTheme.current
    CcHead("Who's watching?", s)
    // Up to nine fit (the last place is for adding one); with more, a button under them has the rest.
    val more = all.size > 8
    val cells: List<HomeProfiles.Profile?> = all.sortedByDescending { it.id == me.id }.take(9) + (if (!me.kids && !more) listOf(null) else emptyList())
    cells.chunked(3).forEachIndexed { r, row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((7 * s).dp)) {
            row.forEachIndexed { c, p ->
                val on = p != null && p.id == me.id
                CcPlate(Modifier.weight(1f).height((112 * s).dp).then(if (c == 0) Modifier.leftIs(back) else Modifier).then(if (r == 0 && c == 0) req("first:profile") else Modifier),
                    (22 * s).dp, rest = if (on) ccRest() else Color.Transparent, onClick = { if (p == null) onProfiles() else if (on) back() else onProfile(p) }) { ink, soft, _ ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = (6 * s).dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size((62 * s).dp).border((2 * s).dp, if (on) ink else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                            if (p != null) Letter(p.name, Color(accentArgb(app.profiles.accentOf(p))), 53 * s)
                            else Box(Modifier.size((53 * s).dp).clip(CircleShape).background(ink.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) { LineIcon("M6 12h12M12 6v12", Modifier.size((24 * s).dp), ink) }
                        }
                        Spacer(Modifier.height((6 * s).dp))
                        RawText(p?.name ?: Lang.tr("Add profile"), color = ink, fontSize = (12.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // An empty line under one with nothing to say, so the pictures stay level.
                        Text(if (on) "Watching now" else if (p?.kids == true) "Kids" else " ", color = soft, fontSize = (10.5f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    if (!me.kids) { if (more) WideButton("All profiles", s, Modifier.fillMaxWidth().leftIs(back), onProfiles) }
    else Text("Changing the profile leaves Kids mode", color = th.text2, fontSize = (11 * s).sp, modifier = Modifier.padding(horizontal = (4 * s).dp))
}

/** The TV's own pages, each saying what's there. */
@Composable
private fun TvPage(ctx: Context, s: Float, req: (String) -> Modifier, back: () -> Unit) {
    CcHead("The TV's settings", s)
    listOf(
        listOf("picture", "Picture", "Brightness, colour, HDR", android.provider.Settings.ACTION_DISPLAY_SETTINGS),
        listOf("sound", "Sound", "Speakers, soundbar, surround", android.provider.Settings.ACTION_SOUND_SETTINGS),
        listOf("gear", "Android settings", "Apps, accounts, storage", android.provider.Settings.ACTION_SETTINGS),
    ).forEachIndexed { i, (icon, name, what, action) ->
        CcPlate(Modifier.fillMaxWidth().height((64 * s).dp).leftIs(back).then(if (i == 0) req("first:tv") else Modifier), (24 * s).dp, onClick = { tvPage(ctx, action) }) { ink, soft, _ ->
            Row(Modifier.padding(horizontal = (12 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size((40 * s).dp).clip(CircleShape).background(ink.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) { CcIcon(icon, 20 * s, ink) }
                Spacer(Modifier.width((12 * s).dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(what, color = soft, fontSize = (11 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                CcIcon("out", 16 * s, soft)
            }
        }
    }
}

/** A camera, live: ◀ ▶ the next one, OK all of them at once, hold OK to move it. */
@Composable
private fun CameraPage(app: GlassApp, s: Float, req: (String) -> Modifier, back: () -> Unit, onClose: () -> Unit) {
    val st = app.settings
    val ctx = LocalContext.current
    val th = LocalTheme.current
    val cams = remember(st.cameras) { st.cameras.mapNotNull { Cam.parse(it) } }
    var at by remember { mutableIntStateOf(0) }
    val cam = cams.getOrNull(at.mod(cams.size.coerceAtLeast(1)))
    // Hold OK: the arrows move the camera ([Ptz]) until Back; OK there switches them to zoom and its presets.
    val pad = remember { CamPad(ctx.applicationContext) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { pad.close() } }
    CcHead(cam?.name ?: "Camera", s, if (cams.size > 1) "◀ ${at.mod(cams.size) + 1} / ${cams.size} ▶" else "")
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(req("first:camera")).onFocusChanged { focused = it.isFocused }
        .tvPress(onLong = if (st.cameraMove && cam != null) ({ pad.open(cam, scope) }) else null, onKey = { ev ->
            when {
                pad.on -> pad.key(ev)
                ev.type != KeyEventType.KeyDown -> false
                ev.key == Key.DirectionRight -> { at++; true }
                ev.key == Key.DirectionLeft -> { if (cams.size > 1) at-- else back(); true }
                ev.key == Key.DirectionUp || ev.key == Key.DirectionDown -> true
                else -> false
            }
        }, onClick = {
            val svc = com.glasslauncher.tv.HomeKeyService.instance
            if (svc == null) toast(ctx, "Multi-view needs the Home button service (Glassio settings → System)")
            else { onClose(); svc.toggleMulti(bottom = false) }
        })
        .clip(RoundedCornerShape((20 * s).dp)).border((1.5f * s).dp, if (focused) th.sel else Color.Transparent, RoundedCornerShape((20 * s).dp))) {
        if (cam != null) key(cam.url) { CameraView(cam, s, Modifier.fillMaxSize()) }
    }
    Text(if (pad.on) pad.line() else Lang.tr("OK: all cameras") + (if (st.cameraMove) "  ·  " + pad.line() else ""), color = if (pad.on) th.ink else th.text2, fontSize = (11 * s).sp,
        modifier = Modifier.padding(horizontal = (4 * s).dp))
}

private fun longDate(): String = java.text.SimpleDateFormat("EEEE, d MMMM", Lang.locale()).format(java.util.Date())
