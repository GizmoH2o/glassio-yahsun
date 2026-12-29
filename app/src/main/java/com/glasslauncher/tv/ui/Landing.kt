package com.glasslauncher.tv.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.Xtream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the landing page looks at as Glassio starts, in the order it's shown. */
internal enum class Check(val title: String, val todo: String, val needs: String, val fix: String) {
    HOME("Home button", "Make Home open Glassio", "The Home button needs you", "Turn on the Home button"),
    ACCESS("TV access", "For silent updates and the screensaver", "TV access needs you", "Allow TV access"),
    ACCOUNTS("Nuvio and Stremio", "Your library and Continue watching", "Your library needs you", "Sign in"),
    TITLES("Films and series", "What fills Home", "Your catalogs need you", "Choose catalogs"),
    LIVE("Live TV", "Your IPTV playlist", "Live TV needs you", "Sign in to Live TV"),
    GLASSIO("Glassio", "", "", ""),
}

/** Where a [Check] stands: not known yet, fine, not set up (or gone), or waiting for the internet. */
internal enum class Stand { LOOKING, FINE, MISSING, WAITING }

internal class Looked(val at: Stand, val says: String)

/** What the landing page says and offers. */
internal enum class LandingMode { LOOKING, FINE, NEEDS, FIRST, OFFLINE }

/** The rules of the landing page, apart from the screen. Pure. */
internal object LandingRules {
    /** Home isn't held up longer than this by an answer that doesn't come. */
    const val LONGEST_MS = 6_000L
    /** Glassio closed by the TV and started again this soon: straight to Home. */
    const val AGAIN_MS = 10 * 60_000L
    /** With something to choose, Home opens by itself after this. */
    const val CHOOSE_S = 10

    /**
     * What needs the person: a check that was fine on an earlier start ([had]) and isn't now. Something never set up is
     * a choice, and is only shown.
     */
    fun needs(found: Map<Check, Stand>, had: Set<String>): List<Check> =
        Check.entries.filter { found[it] == Stand.MISSING && it.name in had }

    fun mode(first: Boolean, online: Boolean, settled: Boolean, needs: List<Check>): LandingMode = when {
        first -> LandingMode.FIRST
        !settled -> LandingMode.LOOKING
        !online -> LandingMode.OFFLINE
        needs.isNotEmpty() -> LandingMode.NEEDS
        else -> LandingMode.FINE
    }

    /** What was fine, for the next start: what is fine now joins; what the person has just been told leaves (once is enough). */
    fun remember(had: Set<String>, found: Map<Check, Stand>, told: List<Check>): Set<String> =
        had + found.filterValues { it == Stand.FINE }.keys.map { it.name } - told.map { it.name }.toSet()

    /** Started again right after the last time, with the TV on all along ([bootAt]) and the same version. */
    fun soonAgain(now: Long, last: Long, bootAt: Long): Boolean = last in (bootAt + 1)..now && now - last < AGAIN_MS

    /** The steps of a first run still to do, in order. */
    fun left(found: Map<Check, Stand>): List<Check> = STEPS.filter { found[it] != Stand.FINE }
    val STEPS = Check.entries.filter { it != Check.GLASSIO }
}

/** Glassio's landing page: up as it starts (once), on a first run, and when Settings asks for the setup again. */
object Landing {
    internal enum class Kind { START, FIRST }

    internal val now = mutableStateOf<Kind?>(null)
    /** How much of Home it covers (1: all of it). Home comes in as this goes. */
    val veil = mutableFloatStateOf(0f)
    private var begun = false
    val up: Boolean get() = now.value != null

    /** Glassio was started for a page of its own (a title, Search, Settings…): that opens at once. */
    fun skip() { if (!begun) begun = true }

    /** The setup, asked for in Settings. */
    fun ask() { begun = true; veil.floatValue = 1f; now.value = Kind.FIRST; asked.intValue++ }
    val asked = mutableIntStateOf(0)

    /** Terminal helper: the start's page again, with these [checks] (LIVE,HOME) as if they had stopped working; "" for none. */
    fun pretend(checks: String) { pretended = checks.split(',').toSet(); begun = true; veil.floatValue = 1f; now.value = Kind.START; asked.intValue++ }
    internal var pretended = emptySet<String>()

    /** As the home screen is first made. */
    internal fun begin(app: GlassApp) {
        if (begun) return
        begun = true
        val st = app.settings
        val used = app.library.nuvio.connected || app.library.stremio.connected || app.catalogs.addons.isNotEmpty() || app.profiles.all().size > 1
        val first = !st.welcomeDone && !used && st.seenVersion.isBlank()
        val t = System.currentTimeMillis()
        val updated = st.seenVersion != app.updater.current
        val kind = when {
            first -> Kind.FIRST
            // (Who's watching? asks for itself.)
            !st.landingPage || st.askProfile && app.profiles.all().size > 1 -> null
            !updated && LandingRules.soonAgain(t, st.landingAt, t - android.os.SystemClock.elapsedRealtime()) -> null
            else -> Kind.START
        }
        if (first) st.seenVersion = app.updater.current else st.welcomeDone = true
        if (kind == null) return
        veil.floatValue = 1f
        now.value = kind
    }
}

private val GROUND = Color(0xFF080C0F)
private val INK = Color(0xFFF5F5F7)
private val DARK = Color(0xFF14181B)
private val ORANGE = Color(0xFFB3400F)

/**
 * The landing page, over the picture Home opens on. Everything fine: Home opens by itself. Something that worked before
 * and doesn't now: said, with the button that puts it right. [onHome]: Home takes over.
 */
@Composable
internal fun LandingHost(app: GlassApp, s: Float, here: Boolean, onSettings: (Int) -> Unit, onSwitch: () -> Unit, onHome: () -> Unit) {
    val kind = Landing.now.value ?: return
    val ctx = LocalContext.current
    val st = app.settings
    val found = remember { mutableStateMapOf<Check, Looked>() }
    var settled by remember { mutableStateOf(false) }
    /** Gone to Settings or Live TV to put something right: it's here on the way back. */
    var away by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(LandingRules.CHOOSE_S) }
    var accessAsked by remember { mutableStateOf(kind == Landing.Kind.START) }
    val online = com.glasslauncher.tv.data.Online.up.value
    val reduce = LocalReduceMotion.current
    val had = remember { st.landingHad + Landing.pretended }
    val kids = st.kidsMode
    val stands = found.mapValues { it.value.at }
    // Kids mode: what's wrong is for the grown-ups, whose Settings are behind the PIN.
    val needs = if (kids) emptyList() else LandingRules.needs(stands, had)
    val mode = LandingRules.mode(kind == Landing.Kind.FIRST, online || kids, settled, needs)
    val many = remember { app.profiles.all().size > 1 && !kids }

    fun go() {
        if (leaving) return
        leaving = true
        st.landingHad = LandingRules.remember(had, stands, if (mode == LandingMode.NEEDS) needs else emptyList())
        if (kind == Landing.Kind.FIRST) st.welcomeDone = true
        if (mode != LandingMode.OFFLINE) st.landingAt = System.currentTimeMillis()
    }
    LaunchedEffect(leaving) {
        if (!leaving) return@LaunchedEffect
        androidx.compose.animation.core.animate(Landing.veil.floatValue, 0f, animationSpec = tween(if (reduce) Motion.PLAIN_MS else 520, easing = Motion.EaseOut)) { v, _ -> Landing.veil.floatValue = v }
        Landing.now.value = null
        onHome()
    }
    LaunchedEffect(here) { if (here) away = false }
    // Another page asked for meanwhile (the phone remote, Live TV): it has the screen, and Home is next.
    LaunchedEffect(here) { if (!here && !away && kind == Landing.Kind.START) { Landing.veil.floatValue = 0f; Landing.now.value = null } }

    // The checks, at once and side by side; again while something is being put right.
    LaunchedEffect(again, online) {
        if (!online && kind == Landing.Kind.START && !settled) withTimeoutOrNull(LandingRules.LONGEST_MS - 1_000) { while (!com.glasslauncher.tv.data.Online.up.value) delay(100) }
        while (isActive) {
            val jobs = Check.entries.map { c ->
                launch {
                    val f = withTimeoutOrNull(LandingRules.LONGEST_MS) { look(app, ctx, c, com.glasslauncher.tv.data.Online.up.value, accessAsked) }
                    if (f != null) found[c] = if (c.name in Landing.pretended) Looked(Stand.MISSING, "Not signed in") else f
                }
            }
            if (!settled) {
                withTimeoutOrNull(LandingRules.LONGEST_MS) { jobs.forEach { it.join() } }
                settled = true
            } else jobs.forEach { it.join() }
            delay(3_000)
        }
    }
    // Shown one after another, however fast they answer.
    var seen by remember { mutableIntStateOf(if (reduce || kind == Landing.Kind.FIRST) Check.entries.size else 0) }
    LaunchedEffect(Unit) {
        repeat(6) { androidx.compose.runtime.withFrameNanos { } }       // (Glassio starting skips its first frames)
        while (seen < Check.entries.size) { delay(130); seen++ }
    }
    val shown = settled && seen >= Check.entries.size
    LaunchedEffect(shown, mode, needs.size) {
        if (!shown) return@LaunchedEffect
        when (mode) {
            LandingMode.FINE -> { delay(if (many) 3_500 else 700); go() }
            LandingMode.NEEDS -> { left = LandingRules.CHOOSE_S; while (left > 0) { delay(1_000); if (here && OnTv.front) left-- }; go() }
            else -> {}
        }
    }

    if (!here) return
    val first = remember { FocusRequester() }
    val page = remember { FocusRequester() }
    fun open(c: Check) {
        when (c) {
            Check.LIVE -> { away = true; runCatching { ctx.startActivity(LiveHome.open(ctx, -1, false)) } }
            Check.GLASSIO -> {}
            else -> {
                away = true
                if (c == Check.ACCESS) accessAsked = true
                onSettings(when (c) { Check.ACCOUNTS -> NUVIO_CATEGORY; Check.TITLES -> CATALOGS_CATEGORY; else -> HOME_BUTTON_CATEGORY })
            }
        }
    }
    val steps = LandingRules.left(stands)
    val acts: List<Pair<String, () -> Unit>> = when {
        mode == LandingMode.FIRST && steps.isEmpty() -> listOf("Go to Home" to { go() })
        mode == LandingMode.FIRST -> listOf((if (steps.size == LandingRules.STEPS.size) "Start" else "Next step") to { open(steps.first()) },
            "Restore a backup" to { away = true; onSettings(BACKUP_CATEGORY) }, "Skip" to { go() })
        !shown -> emptyList()
        mode == LandingMode.NEEDS -> needs.take(2).map { c -> c.fix to { open(c) } } + ("Go to Home" to { go() })
        mode == LandingMode.OFFLINE -> listOf("Try again" to { settled = false; again++ }, "Go to Home" to { go() },
            "Wi-Fi" to { away = true; runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) } })
        many -> listOf("Go to Home" to { go() }, "Switch profile" to { go(); onSwitch() })
        else -> emptyList()
    }
    val key = acts.map { it.first }
    LaunchedEffect(key, here) { repeat(8) { delay(60); if (runCatching { (if (acts.isEmpty()) page else first).requestFocus() }.isSuccess) return@LaunchedEffect } }

    androidx.activity.compose.BackHandler { if (mode != LandingMode.FIRST) go() }
    // The Home button: Home.
    val rev = remember { app.homeRev.intValue }
    LaunchedEffect(app.homeRev.intValue) { if (app.homeRev.intValue != rev && mode != LandingMode.FIRST) go() }
    CompositionLocalProvider(LocalTheme provides homeTheme()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = Landing.veil.floatValue }
            .background(Brush.horizontalGradient(0f to GROUND.copy(alpha = 0.92f), 0.44f to GROUND.copy(alpha = 0.72f), 1f to GROUND.copy(alpha = 0.34f)))
            .onPreviewKeyEvent { ev ->
                left = LandingRules.CHOOSE_S
                val out = ev.key == Key.Back || acts.isEmpty() && ev.isSelect
                // On a first run Back stays: nothing under it is ready yet.
                if (out && ev.type == KeyEventType.KeyUp && mode != LandingMode.FIRST) go()
                out || leaving
            }
            .focusRequester(page).focusable()) {
            Column(Modifier.padding(start = (60 * s).dp, top = (112 * s).dp).width((410 * s).dp)) {
                Text("Glassio", color = INK, fontSize = (72 * s).sp, lineHeight = (74 * s).sp, fontWeight = FontWeight.Light, letterSpacing = (5.4f * s).sp, maxLines = 1)
                Text("YAHSUN", color = INK, fontSize = (15 * s).sp, fontWeight = FontWeight.SemiBold, letterSpacing = (7.5f * s).sp,
                    modifier = Modifier.padding(start = (4 * s).dp, top = (6 * s).dp))
                Spacer(Modifier.height((34 * s).dp))
                val done = LandingRules.STEPS.size - steps.size
                val head = when {
                    mode == LandingMode.FIRST -> if (steps.isEmpty()) "You're all set" else if (done == 0) "Set up in five steps" else "$done of ${LandingRules.STEPS.size} done"
                    !shown -> "Getting ready"
                    mode == LandingMode.NEEDS -> if (needs.size > 1) "${needs.size} things need you" else needs.first().needs
                    mode == LandingMode.OFFLINE -> "No internet"
                    else -> "Ready"
                }
                if (mode == LandingMode.FINE && shown && many) RawText(Lang.tr("Welcome back,") + " " + app.profiles.current().name, color = INK, fontSize = (22 * s).sp, lineHeight = (27 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
                else Text(head, color = INK, fontSize = (22 * s).sp, lineHeight = (27 * s).sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height((7 * s).dp))
                Text(when {
                    mode == LandingMode.FIRST -> if (steps.isEmpty()) "Everything here is in Settings too, whenever you want it."
                        else "Do them in any order, or later in Settings. Had Glassio before? A backup does all five."
                    !shown || mode == LandingMode.FINE -> "Home opens by itself."
                    mode == LandingMode.NEEDS -> if (left == 1) "Everything else is ready. Home opens in 1 second unless you choose." else "Everything else is ready. Home opens in $left seconds unless you choose."
                    else -> "Your apps and inputs still work. Glassio carries on by itself when the internet is back."
                }, color = INK.copy(alpha = 0.78f), fontSize = (13.5f * s).sp, lineHeight = (19 * s).sp, fontWeight = FontWeight.Medium, modifier = Modifier.width((360 * s).dp))
                // (Two things to put right, or a longer language: the last ones go under the first.)
                if (acts.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = (18 * s).dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy((8 * s).dp),
                    verticalArrangement = Arrangement.spacedBy((9 * s).dp)) {
                    acts.forEachIndexed { i, (t, on) -> DsButton(t, s * 1.12f, if (i == 0) Modifier.focusRequester(first) else Modifier, primary = i == 0, onClick = on) }
                }
            }
            Column(Modifier.align(Alignment.CenterEnd).padding(end = (60 * s).dp).width((360 * s).dp).focusGroup(), verticalArrangement = Arrangement.spacedBy((7 * s).dp)) {
                Check.entries.forEachIndexed { i, c ->
                    val f = found[c].takeIf { i < seen }
                    val step = mode == LandingMode.FIRST && c != Check.GLASSIO
                    val bad = shown && mode == LandingMode.NEEDS && c in needs
                    CheckRow(c.title, if (step && f?.at != Stand.FINE) c.todo else f?.says ?: "Checking", f?.at ?: Stand.LOOKING, bad, s,
                        if (step) ({ open(c) }) else null)
                }
            }
        }
    }
}

/** One check: its mark, its name and where it stands. [onClick]: a step of the setup, OK goes there. */
@Composable
internal fun CheckRow(title: String, says: String, at: Stand, bad: Boolean, s: Float, onClick: (() -> Unit)?) {
    var focused by remember { mutableStateOf(false) }
    val lit = focused || bad
    val k = liftOf(focused, 1.02f)
    val a = remember { Animatable(0.6f) }
    LaunchedEffect(at == Stand.LOOKING) { a.animateTo(if (at == Stand.LOOKING) 0.6f else 1f, tween(220)) }
    val ink = if (lit) DARK else INK
    Row(Modifier.fillMaxWidth().graphicsLayer { scaleX = k; scaleY = k; alpha = if (lit) 1f else a.value }
        .then(if (onClick != null) Modifier.onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick) else Modifier)
        .clip(RoundedCornerShape((12 * s).dp)).background(if (lit) INK else Color(0xE0141A1E))
        .height((46 * s).dp).padding(horizontal = (14 * s).dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size((22 * s).dp)) {
            val r = size.minDimension / 2
            val line = Stroke(width = r * 0.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when {
                bad -> {
                    drawCircle(ORANGE, r)
                    drawLine(Color.White, Offset(r, r * 0.5f), Offset(r, r * 1.12f), r * 0.22f, StrokeCap.Round)
                    drawCircle(Color.White, r * 0.13f, Offset(r, r * 1.5f))
                }
                at == Stand.FINE -> {
                    drawCircle(ink, r)
                    drawPath(Path().apply { moveTo(r * 0.6f, r * 1.02f); lineTo(r * 0.9f, r * 1.32f); lineTo(r * 1.42f, r * 0.7f) }, if (lit) INK else DARK, style = line)
                }
                else -> drawCircle(ink.copy(alpha = 0.6f), r * 0.92f, style = Stroke(width = r * 0.13f))
            }
        }
        Spacer(Modifier.width((12 * s).dp))
        Column {
            Text(title, color = ink, fontSize = (13.5f * s).sp, lineHeight = (17 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(says, color = ink.copy(alpha = 0.76f), fontSize = (11 * s).sp, lineHeight = (14 * s).sp, fontWeight = FontWeight.Medium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

/** Looks at one thing. Waits for it where it is still being read; [LandingRules.LONGEST_MS] is the caller's limit. */
private suspend fun look(app: GlassApp, ctx: Context, c: Check, online: Boolean, access: Boolean): Looked = withContext(Dispatchers.IO) {
    val wait = Looked(Stand.WAITING, "Waiting for the internet")
    when (c) {
        Check.HOME -> {
            // Switched off by an update or by Android: Glassio puts it back itself, which takes a moment.
            if (!isHomeKeyOn(ctx)) { app.ensureHomeService(); repeat(10) { if (!isHomeKeyOn(ctx)) delay(300) } }
            if (isHomeKeyOn(ctx)) Looked(Stand.FINE, "Opens Glassio")
            // (Turned off in Settings: a choice, never something to put right.)
            else Looked(if (app.settings.interceptHome) Stand.MISSING else Stand.WAITING, "Doesn't open Glassio")
        }
        Check.ACCESS -> {
            // Asked on a job of its own: it can't be cut short, only left behind. Not on a first run until the person
            // has been to its page, as the TV would put its own question over this one.
            val ok = if (!access) false else app.scope.async(Dispatchers.IO) { com.glasslauncher.tv.data.LocalShell.run(ctx, "echo ok").isSuccess }.await()
            if (ok) Looked(Stand.FINE, "Allowed") else Looked(Stand.MISSING, "Not allowed")
        }
        Check.ACCOUNTS -> when {
            !app.library.nuvio.connected && !app.library.stremio.connected -> Looked(Stand.MISSING, "Not signed in")
            !online -> wait
            else -> Looked(Stand.FINE, "Signed in")
        }
        Check.TITLES -> {
            fun reading() = app.catalogs.items.value.isEmpty() && app.catalogs.status.value.let { it.isBlank() || it.startsWith("Loading") }
            while (online && reading()) delay(100)
            val n = app.catalogs.selectedKeys.value.size
            when {
                // None added: signed in, Home is filled from your own library.
                app.catalogs.items.value.isEmpty() && app.catalogs.addons.isEmpty() && app.catalogs.accountOnly().isEmpty() ->
                    if (app.library.nuvio.connected || app.library.stremio.connected) Looked(Stand.FINE, "From your library") else Looked(Stand.MISSING, "No catalogs yet")
                app.catalogs.items.value.isEmpty() -> if (online) Looked(Stand.WAITING, "Not answering yet") else wait
                !online -> Looked(Stand.FINE, "Showing what this TV kept")
                else -> Looked(Stand.FINE, if (n == 1) "1 catalog ready" else "$n catalogs ready")
            }
        }
        Check.LIVE -> when {
            !runCatching { LiveHome.ready(ctx) }.getOrDefault(false) -> Looked(Stand.MISSING, "Not signed in")
            !online -> wait
            else -> {
                fun over(a: Xtream.Account?) = a != null && a.expires in 1..System.currentTimeMillis()
                // Ended as last told: asked again, as it may have been renewed since.
                val ended = over(Xtream.savedAccount(ctx)) && over(Xtream.account(ctx) ?: Xtream.savedAccount(ctx))
                if (ended) Looked(Stand.MISSING, "Your provider says the subscription ended") else Looked(Stand.FINE, "Channels ready")
            }
        }
        Check.GLASSIO -> {
            if (!online) return@withContext wait
            if (app.updater.lastCheck.value == 0L) withTimeoutOrNull(3_500) { app.scope.async(Dispatchers.IO) { app.updater.check() }.await() }
            val r = app.updater.available.value
            Looked(Stand.FINE, when { r != null -> "Version ${r.version} is ready to install"; app.updater.lastCheck.value > 0 -> "Up to date"; else -> "Version ${app.updater.current}" })
        }
    }
}

/** Where the big picture is when there's none: what fills Home, and the way there. Nothing while it's still being read. */
@Composable
internal fun EmptyHero(app: GlassApp, status: String, s: Float, heroFocus: FocusRequester, down: FocusRequester, modifier: Modifier, onFocus: (Boolean) -> Unit) {
    // (Your own titles may still be on their way: nothing is said in the first seconds.)
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(4_000); late = true }
    val reading = !late || status.isBlank() || status.startsWith("Loading")
    Column(modifier.padding(start = (EDGE * s).dp, bottom = (20 * s).dp).width((420 * s).dp)) {
        if (!reading) {
            val none = status == "No add-ons yet" || status == "No catalogs selected"
            Text(if (none) "Fill Home with films and series" else status, color = INK, fontSize = (22 * s).sp, lineHeight = (27 * s).sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height((6 * s).dp))
            Text(if (none) "Your catalogs bring the big picture and the rows under it." else "Your apps and inputs still work. This page fills by itself when they answer.",
                color = INK.copy(alpha = 0.78f), fontSize = (12 * s).sp, lineHeight = (17 * s).sp)
            Spacer(Modifier.height((12 * s).dp))
        }
        // (Always there to hold the selection: the page starts here, and Up from the first row comes here.)
        DsButton("Choose catalogs", s, Modifier.focusRequester(heroFocus).focusProperties { this.down = down }.onFocusChanged { onFocus(it.isFocused) }.graphicsLayer { if (reading) alpha = 0f }, primary = true) {
            if (!reading) { app.requestSettings.intValue = CATALOGS_CATEGORY; app.requestSettingsRev.intValue++ }
        }
    }
}
