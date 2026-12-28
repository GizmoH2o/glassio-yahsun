package com.glasslauncher.tv.ui

import android.content.Context
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.delay

/**
 * The kick-off alert: a team you follow (Following) has just started playing while the home screen is in front. A
 * glass card under the weather says so, with Watch (Live TV, full screen), Small window (Watch on Home) and Not now.
 * Each match is told once; the card goes by itself after a while; Back closes it. While it's up it gets the remote's
 * buttons from MainActivity: the page under it keeps its selection, and has it when the card goes.
 */
object KickOff {
    val now = mutableStateOf<LiveHome.MatchDay?>(null)
    /** How long after kick-off the card can still come up. */
    private const val WINDOW_MS = 10 * 60_000L
    private const val PREFS = "glass_kickoff"

    /** Whether `m` kicked off within the last [WINDOW_MS] at `at` (live, with a key to remember it by). */
    fun justStarted(m: LiveHome.MatchDay?, at: Long): Boolean =
        m != null && m.live && m.key.isNotEmpty() && at >= m.start && at - m.start <= WINDOW_MS

    /** Blocking: whether `m` is a match to tell about now (just started, not told before); marks it told when so. */
    fun shouldTell(ctx: Context, m: LiveHome.MatchDay?, at: Long = System.currentTimeMillis()): Boolean {
        if (m == null || !justStarted(m, at)) return false
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val told = sp.getStringSet("told", emptySet()) ?: emptySet()
        if (m.key in told) return false
        // Kept small: only the last few matches.
        sp.edit().putStringSet("told", (told.toList().takeLast(20) + m.key).toSet()).apply()
        return true
    }

    fun close() { now.value = null; at.intValue = 0; pressed = false }

    /** The card's selected button: Watch as it comes up, so OK watches. */
    val at = mutableIntStateOf(0)
    /** What its three buttons do, while it's drawn. */
    internal var act: ((Int) -> Unit)? = null
    /** OK went down on the card (one held as it came up is the page's). */
    private var pressed = false

    /** The selected button after ◀ or ▶. */
    internal fun step(at: Int, code: Int): Int = when (code) {
        KeyEvent.KEYCODE_DPAD_LEFT -> (at - 1).coerceAtLeast(0)
        KeyEvent.KEYCODE_DPAD_RIGHT -> (at + 1).coerceAtMost(2)
        else -> at
    }

    /** A button of the remote with the card up; true: it was for the card. */
    fun key(e: KeyEvent): Boolean {
        if (now.value == null) return false
        val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_BACK -> if (!down && !e.isCanceled) close()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) at.intValue = step(at.intValue, e.keyCode)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {}
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (down) { if (e.repeatCount == 0) pressed = true else if (!pressed) return false }
                else if (!pressed) return false
                else { pressed = false; act?.invoke(at.intValue) }
            }
            else -> return false
        }
        return true
    }
}

@Composable
fun KickOffCard() {
    val m = KickOff.now.value ?: return
    val ctx = LocalContext.current
    val s = LocalConfiguration.current.screenWidthDp / 960f
    // It goes by itself after half a minute.
    LaunchedEffect(m) { delay(30_000); if (KickOff.now.value === m) KickOff.close() }
    val doing: (Int) -> Unit = { i ->
        KickOff.close()
        when (i) {
            0 -> Handoff.live(ctx, LiveHome.Airing().also { it.channel = m.channel; it.channelName = m.where.substringAfter("·").trim(); it.title = m.headline.ifBlank { m.label }; it.country = m.country; it.live = m.live })
            1 -> Thread({
                val mini = runCatching { LiveHome.miniFor(ctx.applicationContext, m.channel) }.getOrNull()
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (mini != null) MiniLive.now.value = mini else toast(ctx, "Couldn't open that channel in the small window")
                }
            }, "kickoff-mini").start()
        }
    }
    DisposableEffect(m) { KickOff.act = doing; onDispose { KickOff.act = null } }
    val shape = RoundedCornerShape((14 * s).dp)
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = (50 * s).dp, end = (40 * s).dp).widthIn((300 * s).dp, (430 * s).dp).width(IntrinsicSize.Max)     // as wide as its buttons need
                .clip(shape).background(FLOAT).border(0.8.dp, Color.White.copy(alpha = 0.22f), shape)
                .padding(horizontal = (12 * s).dp, vertical = (10 * s).dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (m.live) "LIVE" else "NEW", color = Color.White, fontSize = (7 * s).sp, fontWeight = FontWeight.Bold, letterSpacing = (0.6f * s).sp,
                    modifier = Modifier.background(LocalAccent.current, RoundedCornerShape((4 * s).dp)).padding(horizontal = (5 * s).dp, vertical = (1.5f * s).dp))
                Spacer(Modifier.width((7 * s).dp))
                Text(m.label.ifBlank { "FOLLOWING" } + "  ·  " + m.tag, color = AppleSecondary, fontSize = (8 * s).sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (0.6f * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height((6 * s).dp))
            Text(m.headline, color = Color.White, fontSize = (12 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (m.where.isNotBlank()) Row(Modifier.padding(top = (2 * s).dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m.where, color = AppleSecondary, fontSize = (9 * s).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (m.country.isNotEmpty()) { Spacer(Modifier.width((5 * s).dp)); CountryTag(m.country, s) }
            }
            Spacer(Modifier.height((9 * s).dp))
            Row(horizontalArrangement = Arrangement.spacedBy((6 * s).dp)) {
                listOf("Watch", "Small window", "Not now").forEachIndexed { i, l -> DsButton(l, s, lit = KickOff.at.intValue == i) { doing(i) } }     // Glassio's one button
            }
        }
    }
}
