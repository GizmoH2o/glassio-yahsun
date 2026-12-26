package com.glasslauncher.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableIntState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The first run: what Glassio is, signing in (or not: Home fills with what's trending anyway), making it the TV's home,
 * done. Everything can be skipped and done later in Settings; a step's row opens the Settings page for it, and Back
 * comes back here. [onDone] when it's over.
 */
@Composable
fun Welcome(app: GlassApp, s: Float, stepState: MutableIntState, onSettings: (category: Int) -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var step by stepState
    // Back goes a step back, and never out of the welcome: nothing under it is ready yet.
    BackHandler { if (step > 0) step-- }
    val status by produceState(WelcomeStatus(), step) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                WelcomeStatus(
                    app.library.nuvio.connected, app.library.stremio.connected, isHomeKeyOn(ctx),
                    if (step == 2) com.glasslauncher.tv.data.LocalShell.run(ctx, "echo ok").isSuccess else value.adb,
                )
            }
            delay(3000)
        }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(step) { delay(150); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(LocalTheme.current.bg)) {
    WelcomeBackdrop(app, step)
    Row(Modifier.fillMaxSize().focusGroup().padding(horizontal = (54 * s).dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((30 * s).dp)) {
        // Each step's words and choices come in as a pane does elsewhere (a fade, settling from the side).
        Column(Modifier.weight(0.42f).paneEnter(step)) {
            when (step) {
                0 -> Intro("Welcome to Glassio", "Your films, series, live TV and apps, together on one home screen.", s)
                1 -> Intro("Bring in what you watch", "Sign in to fill Home with your library and Continue Watching. No account? Home shows what's trending, and you can still save titles.", s)
                2 -> Intro("Make it your TV's home", "So the Home button comes here, and Glassio can start with the TV. You can do this later.", s)
                else -> Intro("You're all set", "Everything you've seen here is in Settings, whenever you want it.", s)
            }
            Spacer(Modifier.height((12 * s).dp))
            Row(horizontalArrangement = Arrangement.spacedBy((4 * s).dp)) {
                repeat(4) { i -> Box(Modifier.width((24 * s).dp).height((2.5f * s).dp).clip(RoundedCornerShape(50)).background(if (i <= step) LocalTheme.current.ink else LocalTheme.current.ink.copy(alpha = 0.25f))) }
            }
        }
        Column(Modifier.weight(0.58f).paneEnter(step), verticalArrangement = Arrangement.spacedBy((6 * s).dp)) {
            when (step) {
                0 -> Row { DsButton("Get started", s, Modifier.focusRequester(first), primary = true) { step = 1 } }
                1 -> {
                    StepRow("Nuvio account", "Scan a code with your phone", status.nuvio, s, Modifier.focusRequester(first)) { onSettings(NUVIO_CATEGORY) }
                    StepRow("Stremio account", "Scan a code with your phone", status.stremio, s) { onSettings(NUVIO_CATEGORY) }
                    StepRow("Restore a backup", "Had Glassio before? Everything back in one go", null, s) { onSettings(BACKUP_CATEGORY) }
                    Spacer(Modifier.height((4 * s).dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { DsButton(if (status.nuvio || status.stremio) "Continue" else "Skip", s) { step = 2 } }
                }
                2 -> {
                    StepRow("Home button opens Glassio", "Settings › Accounts and system", status.home, s, Modifier.focusRequester(first)) { onSettings(HOME_BUTTON_CATEGORY) }
                    StepRow("Allow TV access", "For the screensaver, silent updates and more", status.adb, s) { onSettings(HOME_BUTTON_CATEGORY) }
                    Spacer(Modifier.height((4 * s).dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { DsButton("Continue", s) { step = 3 } }
                }
                else -> Row { DsButton("Go to Home", s, Modifier.focusRequester(first), primary = true) { onDone() } }
            }
        }
    }
    }
}

/** Settings › System › Show the welcome tour: Home shows it again (nothing it set is undone). */
object WelcomeAsk { val show = androidx.compose.runtime.mutableStateOf(false) }

/**
 * Behind the tour: real pictures from your catalogs, one after another (every few seconds and with each step), each
 * drifting slowly as the screensaver's do, under a shade that keeps the words readable. Plain with none loaded yet.
 */
@Composable
private fun WelcomeBackdrop(app: GlassApp, step: Int) {
    val items by app.catalogs.items.collectAsState()
    val pics = remember(items.size > 0) { items.filter { it.background.isNotBlank() }.shuffled().take(12).map { it.background } }
    if (pics.isEmpty()) return
    var at by remember { mutableStateOf(0) }
    LaunchedEffect(pics) { while (true) { delay(7_000); at++ } }
    LaunchedEffect(step) { if (step > 0) at++ }
    val reduce = LocalReduceMotion.current
    androidx.compose.animation.Crossfade(pics[at.mod(pics.size)], animationSpec = tween(900), label = "welcomePic") { url ->
        val drift = remember(url) { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(url) { if (!reduce) drift.animateTo(1f, tween(9_000, easing = androidx.compose.animation.core.LinearEasing)) }
        coil3.compose.AsyncImage(sized(url, "w1280"), null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val k = 1.08f; scaleX = k; scaleY = k
                translationX = (0.5f - drift.value) * size.width * 0.05f
            })
    }
    // The shade: dark at the left where the words are, the picture showing at the right; darker at the foot.
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(
        0f to LocalTheme.current.bg.copy(alpha = 0.96f), 0.45f to LocalTheme.current.bg.copy(alpha = 0.82f), 1f to LocalTheme.current.bg.copy(alpha = 0.35f))))
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.6f to Color.Transparent, 1f to LocalTheme.current.bg.copy(alpha = 0.8f))))
}

private data class WelcomeStatus(val nuvio: Boolean = false, val stremio: Boolean = false, val home: Boolean = false, val adb: Boolean = false)

@Composable
private fun Intro(title: String, text: String, s: Float) {
    Text(title, color = LocalTheme.current.ink, fontSize = (27 * s).sp, lineHeight = (31 * s).sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height((8 * s).dp))
    Text(text, color = LocalTheme.current.text2, fontSize = (11 * s).sp, lineHeight = (16 * s).sp)
}

@Composable
private fun StepRow(title: String, about: String, done: Boolean?, s: Float, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val k = liftOf(focused, 1.015f)
    Row(
        modifier.fillMaxWidth().graphicsLayer { scaleX = k; scaleY = k }
            .onFocusChanged { focused = it.isFocused }
            .tvPress(onClick = onClick)
            .clip(RoundedCornerShape((Ds.R_ROW * s).dp))
            .background(if (focused) LocalTheme.current.sel else LocalTheme.current.surface)
            .padding(horizontal = (14 * s).dp, vertical = (10 * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (focused) LocalTheme.current.selInk else LocalTheme.current.ink, fontSize = (13 * s).sp, fontWeight = FontWeight.SemiBold)
            Text(about, color = if (focused) LocalTheme.current.selInk.copy(alpha = 0.7f) else Text2, fontSize = (9.5f * s).sp)
        }
        if (done == true) Text("Done", color = if (onLightPlate(LocalTheme.current, focused)) Ds.GoodOnWhite else Ds.Good, fontSize = (10 * s).sp, fontWeight = FontWeight.Bold)
    }
}
