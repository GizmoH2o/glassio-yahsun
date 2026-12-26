package com.glasslauncher.tv.ui

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.glasslauncher.tv.data.Glog
import com.glasslauncher.tv.data.HomeSleep
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex

/** The quick panel (the top bar's switch button): inputs, sleep timer, volume, Bluetooth and picture settings. */
object QuickPanelState : DialogState

/** Control Center's asks of the home screen: Who's watching opened (counted, so each ask is seen once). */
object QuickAsk {
    val profiles = androidx.compose.runtime.mutableIntStateOf(0)
    /** The panel itself asked for (a terminal helper: --ez open_quick true). */
    val panel = androidx.compose.runtime.mutableIntStateOf(0)
}

/** One of the TV's own inputs (HDMI, the aerial), as the panel offers them. */
private class TvSource(val label: String, val intent: Intent)

/**
 * The TV's inputs: its HDMI ports and the like (passthrough) and its tuner, not apps' preview inputs. Apps' inputs
 * call themselves tuners too (Google Play Movies, VLC, IPTV apps), so a tuner only from the TV's own input service:
 * the package its HDMI inputs come from. Opened through the TV's own app as a channel (TCL's TV app takes them so;
 * content:// links with a channel type).
 */
private fun sources(ctx: Context): List<TvSource> = runCatching {
    val tim = ctx.getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager
    val all = tim.tvInputList.filter { !it.isHidden(ctx) }
    val tvPkgs = all.filter { it.isPassthroughInput }.map { it.serviceInfo.packageName }.toSet()
    all.filter { it.isPassthroughInput || (it.type == TvInputInfo.TYPE_TUNER && it.serviceInfo.packageName in tvPkgs) }
        .sortedWith(compareBy({ if (it.type == TvInputInfo.TYPE_TUNER) 1 else 0 }, { it.loadLabel(ctx).toString() }))
        .map { info ->
            val label = (info.loadCustomLabel(ctx) ?: info.loadLabel(ctx)).toString().ifBlank { if (info.type == TvInputInfo.TYPE_TUNER) "TV" else "Input" }
            val i = if (info.isPassthroughInput)
                Intent(Intent.ACTION_VIEW).setDataAndType(TvContract.buildChannelUriForPassthroughInput(info.id), "vnd.android.cursor.item/channel")
            else Intent(Intent.ACTION_VIEW).setDataAndType(TvContract.buildChannelsUriForInput(info.id), "vnd.android.cursor.dir/channel")
            TvSource(label, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
}.getOrElse { Glog.w("TV inputs", it); emptyList() }

@Composable
internal fun QuickPanelView(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val inputs = remember { sources(ctx) }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var muted by remember { mutableStateOf(audio.isStreamMute(AudioManager.STREAM_MUSIC)) }
    var sleepAt by remember { mutableLongStateOf(HomeSleep.at(ctx)) }
    val now by androidx.compose.runtime.produceState(System.currentTimeMillis()) { while (true) { delay(15_000); value = System.currentTimeMillis() } }
    val first = remember { FocusRequester() }
    fun open(i: Intent, what: String) {
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { toast(ctx, "This TV can't open $what from here") }
    }
    fun vol(dir: Int) {
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC); muted = audio.isStreamMute(AudioManager.STREAM_MUSIC)
    }
    // Settings › Page look: Apple TV's Control Center (a glass column at the right, tiles); Classic: the sheet of chips.
    if (appleLook()) {
        Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            ControlCenter(inputs, volume, maxVolume, muted, sleepAt, now, first, onDismiss,
                onSleep = { m -> HomeSleep.set(ctx, m); sleepAt = HomeSleep.at(ctx); toast(ctx, if (m == 0) "Sleep timer off" else "The TV goes to sleep in $m minutes") },
                onVolume = { vol(it) }, onOpen = { i, what -> onDismiss(); open(i, what) })
        }
        LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
        return
    }
    Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        QuickSurface {
            Text("Quick settings", color = LocalTheme.current.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (inputs.isNotEmpty()) {
                Label("Input")
                Chips {
                    inputs.forEachIndexed { i, src ->
                        Chip(src.label, false, if (i == 0) Modifier.focusRequester(first) else Modifier) { onDismiss(); open(src.intent, src.label) }
                    }
                }
            }
            // Minutes left counted from now (not from the last tick of [now]: just set to 15, it said 16).
            Label(if (sleepAt > now) "Sleep timer · the TV sleeps in ${kotlin.math.ceil((sleepAt - System.currentTimeMillis()).coerceAtLeast(0) / 60_000.0).toInt()} min" else "Sleep timer")
            Chips {
                listOf(0, 15, 30, 60, 90, 120).forEachIndexed { i, m ->
                    val on = if (m == 0) sleepAt <= now else false
                    Chip(if (m == 0) "Off" else "$m min", on, if (inputs.isEmpty() && i == 0) Modifier.focusRequester(first) else Modifier) {
                        HomeSleep.set(ctx, m)
                        sleepAt = HomeSleep.at(ctx)
                        toast(ctx, if (m == 0) "Sleep timer off" else "The TV goes to sleep in $m minutes")
                    }
                }
            }
            Label("Volume · " + if (muted) "muted" else "$volume of $maxVolume")
            Chips {
                Chip("−", false) { vol(AudioManager.ADJUST_LOWER) }
                Chip(if (muted) "Unmute" else "Mute", muted) { vol(AudioManager.ADJUST_TOGGLE_MUTE) }
                Chip("+", false) { vol(AudioManager.ADJUST_RAISE) }
            }
            Label("The TV's settings")
            Chips {
                // Bluetooth opens the TV's own page: switching it off here would cut a Bluetooth remote off too.
                Chip("Bluetooth & remotes", false) { onDismiss(); open(Intent("com.android.tv.settings.ACCESSORIES_CONNECTED_DEVICES"), "Bluetooth") }
                Chip("Picture", false) { onDismiss(); open(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS), "picture settings") }
                Chip("Sound", false) { onDismiss(); open(Intent(android.provider.Settings.ACTION_SOUND_SETTINGS), "sound settings") }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/**
 * Control Center, as on Apple TV: a glass column down the right of the screen. Who's watching at the top (OK: the
 * profiles), then tiles: the sleep timer (OK: the next time), mute, the volume, the TV's picture, sound and Bluetooth,
 * and its inputs. Selected, a tile lifts onto the white plate.
 */
@Composable
private fun ControlCenter(
    inputs: List<TvSource>, volume: Int, maxVolume: Int, muted: Boolean, sleepAt: Long, now: Long, first: FocusRequester, onDismiss: () -> Unit,
    onSleep: (Int) -> Unit, onVolume: (Int) -> Unit, onOpen: (Intent, String) -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as com.glasslauncher.tv.GlassApp
    val th = LocalTheme.current
    val profile = remember { app.profiles.current() }
    val sleepLeft = if (sleepAt > now) kotlin.math.ceil((sleepAt - System.currentTimeMillis()).coerceAtLeast(0) / 60_000.0).toInt() else 0
    val steps = listOf(0, 15, 30, 60, 90, 120)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.CenterEnd).padding(18.dp).width(340.dp).fillMaxHeight().clip(RoundedCornerShape(26.dp))
                .background(th.sheet).padding(16.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CcTile(profile.name, Lang.tr("Who's watching"), false, Modifier.fillMaxWidth().focusRequester(first), lead = profile.name.take(1).uppercase()) {
                onDismiss(); QuickAsk.profiles.intValue++
            }
            // Music playing on the TV: Now Playing, full screen (as Apple TV's Control Center has it).
            val song = com.glasslauncher.tv.data.NowPlaying.track.collectAsState().value
            if (song != null && song.title.isNotBlank()) CcTile(song.title, Lang.tr(if (song.playing) "Now playing" else "Paused") + (if (song.artist.isNotBlank()) " · " + song.artist else ""),
                song.playing, Modifier.fillMaxWidth()) { onDismiss(); MusicUi.fullOpen.value = true }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CcTile(Lang.tr("Sleep timer"), if (sleepLeft > 0) "$sleepLeft min" else Lang.tr("Off"), sleepLeft > 0, Modifier.weight(1f)) {
                    // The next step up from the time left (Off after the longest).
                    val next = steps.firstOrNull { it > sleepLeft } ?: 0
                    onSleep(next)
                }
                CcTile(if (muted) Lang.tr("Muted") else Lang.tr("Mute"), if (muted) Lang.tr("On") else Lang.tr("Off"), muted, Modifier.weight(1f)) { onVolume(AudioManager.ADJUST_TOGGLE_MUTE) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CcTile("−", "", false, Modifier.width(64.dp)) { onVolume(AudioManager.ADJUST_LOWER) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Lang.tr("Volume"), color = th.text2, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Text(if (muted) Lang.tr("Muted") else "$volume / $maxVolume", color = th.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                CcTile("+", "", false, Modifier.width(64.dp)) { onVolume(AudioManager.ADJUST_RAISE) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CcTile(Lang.tr("Picture"), "", false, Modifier.weight(1f)) { onOpen(Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS), "picture settings") }
                CcTile(Lang.tr("Sound"), "", false, Modifier.weight(1f)) { onOpen(Intent(android.provider.Settings.ACTION_SOUND_SETTINGS), "sound settings") }
            }
            // Bluetooth opens the TV's own page: switching it off here would cut a Bluetooth remote off too.
            CcTile(Lang.tr("Bluetooth & remotes"), "", false, Modifier.fillMaxWidth()) { onOpen(Intent("com.android.tv.settings.ACCESSORIES_CONNECTED_DEVICES"), "Bluetooth") }
            if (inputs.isNotEmpty()) {
                Text(Lang.tr("Input"), color = th.text2, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
                inputs.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { src -> CcTile(src.label, "", false, Modifier.weight(1f)) { onOpen(src.intent, src.label) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** A Control Center tile: its name, its state under it ([on]: in the accent), a letter in a circle before them ([lead]). */
@Composable
private fun CcTile(title: String, state: String, on: Boolean, modifier: Modifier, lead: String = "", onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val k by androidx.compose.animation.core.animateFloatAsState(if (focused && !LocalReduceMotion.current) 1.04f else 1f, androidx.compose.animation.core.tween(180), label = "ccTile")
    val glyph = title == "−" || title == "+"     // the volume's buttons: the sign alone, large
    Row(
        modifier.height(60.dp).zIndex(if (focused) 1f else 0f).graphicsLayer { scaleX = k; scaleY = k }
            .then(if (focused) Modifier.drawBehind { drawCardShadow() } else Modifier)
            .onFocusChanged { focused = it.isFocused }.tvPress(onClick = onClick)
            .clip(RoundedCornerShape(18.dp)).background(if (focused) th.sel else th.surface).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (glyph) Arrangement.Center else Arrangement.Start,
    ) {
        if (lead.isNotEmpty()) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(LocalAccent.current), contentAlignment = Alignment.Center) {
                Text(lead, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
        }
        Column {
            Text(title, color = if (focused) th.selInk else th.ink, fontSize = if (glyph) 20.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (state.isNotEmpty()) Text(state, color = if (focused) th.selInk.copy(alpha = 0.7f) else if (on) LocalAccent.current else th.text2, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Modern dialogs: the glass sheet; Classic: the flat card. */
@Composable
private fun QuickSurface(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    if (rememberDialogsModern()) ModernSheet(560, center = false, content = content)
    else Column(Modifier.width(560.dp).clip(RoundedCornerShape(26.dp)).background(LocalTheme.current.sheet).padding(18.dp), content = content)
}

@Composable
private fun Label(text: String) {
    Spacer(Modifier.height(14.dp))
    Text(text, color = LocalTheme.current.ink.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 6.dp))
}

/** A row of chips, onto a second line when they don't fit (never squeezed). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val modern = rememberDialogsModern()
    Text(
        text, color = if (focused) LocalTheme.current.selInk else LocalTheme.current.ink, fontSize = 13.sp, fontWeight = if (focused || on) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1, softWrap = false,
        modifier = modifier.clip(RoundedCornerShape(50))
            .background(when { focused -> LocalTheme.current.ink.copy(alpha = 0.95f); on -> LocalTheme.current.ink.copy(alpha = 0.26f); modern -> LocalTheme.current.ink.copy(alpha = 0.10f); else -> LocalTheme.current.surfaceHi })
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}
