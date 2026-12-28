package com.glasslauncher.tv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.LiveCards
import com.glasslauncher.tv.data.MyList
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.VodCards
import com.glasslauncher.tv.live.LiveHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Test only (am start --es ticker_test "LABEL|score line|where"): a match shown as live on the Sport tab; "" off. */
val TickerTest = mutableStateOf("")

/**
 * What a tab shows while the selection rests on it (Settings › Home › Tabs and Control Center › Preview under the tabs):
 * one thing from its page, to play without opening it. [part]: how far through (under 0: not said). [play]: null, OK opens the page.
 */
internal class TabRest(val line: String, val title: String, val sub: String, val picture: String, val logo: Boolean = false, val part: Float = -1f, val play: (() -> Unit)? = null) {
    companion object {
        /** The tab's one thing; null when there's nothing to show. Blocking. */
        fun read(app: GlassApp, ctx: Context, tab: Screen): TabRest? = when (tab) {
            Screen.Home -> app.cw.items.value.firstOrNull { !LiveCards.isLive(it) }?.let { title(app, ctx, it, if (it.upNext) "Up next" else "Continue watching") }
            Screen.LiveTv -> LiveHome.recentChannels(ctx, 1).firstOrNull()?.let { a -> live(ctx, a, "Last channel") }
            Screen.Following -> sport(ctx)
            Screen.Library -> last(app)?.let { title(app, ctx, it, "Added last") }
            else -> null
        }

        private fun title(app: GlassApp, ctx: Context, h: HeroItem, line: String): TabRest {
            val sub = listOf(h.sub.ifBlank { listOf(h.year.take(4), h.runtime).filter { it.isNotBlank() }.joinToString("  ·  ") }, h.episodeTitle).filter { it.isNotBlank() }.joinToString("  ·  ")
            return TabRest(Lang.tr(line), h.name, sub, h.background.ifBlank { h.poster }, part = h.progress,
                play = if (NuvioLaunch.playable(ctx, app.settings) || VodCards.isIt(h)) ({ VodCards.play(app, ctx, h) }) else null)
        }

        /** The title saved last, on the lists My List shows. */
        private fun last(app: GlassApp): HeroItem? {
            val st = app.settings; val l = app.library
            return MyList.joined(buildList {
                if (st.libraryNuvio && l.nuvio.connected) add(l.nuvioList.value)
                if (st.libraryStremio && l.stremio.connected) add(l.stremioList.value)
                if (st.libraryTrakt && app.cw.trakt.connected) add(l.watchlist.value)
                if (st.librarySimkl && app.cw.simkl.connected) add(l.simklList.value)
                if (st.libraryJellyfin && app.cw.jellyfin.connected) add(l.jellyfinList.value)
                add(l.saved.value)
            }).firstOrNull()?.let { app.shelf.filled(it) }
        }

        /** The followed match on now, else the next one today. */
        private fun sport(ctx: Context): TabRest? {
            val t = TickerTest.value.split('|')
            if (t.size == 3) return TabRest(Lang.tr("Live now"), t[1], t[2], "", part = 0.6f)
            val f = LiveHome.following(ctx)
            val now = System.currentTimeMillis()
            val a = f.spot ?: f.next.firstOrNull() ?: return null
            if (a.start - now > 24 * 3_600_000L) return null
            // The teams and the score, as the guide's own line for it is long and says less.
            val m = LiveHome.matchDay(ctx)?.takeIf { it.channel == a.channel && it.start == a.start }
            return live(ctx, a, if (a.onNow(now)) "Live now" else "Coming up", m?.headline.orEmpty().ifBlank { a.teams })
        }

        private fun live(ctx: Context, a: LiveHome.Airing, line: String, called: String = ""): TabRest {
            val now = System.currentTimeMillis()
            val on = a.onNow(now)
            val said = listOf(Lang.tr(line), if (!on && a.start > now) (LiveHome.day(a.start, now) + " " + LiveHome.time(a.start)).trim() else if (called.isBlank()) a.score.trim() else "").filter { it.isNotBlank() }.joinToString("  ·  ")
            return TabRest(said, called.ifBlank { a.title }.ifBlank { a.channelName }, listOf(if (a.number > 0) "${a.number}" else "", if (a.title.isBlank()) "" else a.channelName).filter { it.isNotBlank() }.joinToString("  "),
                a.art.ifBlank { a.logo }, a.art.isBlank(), if (on) part(a.start, a.end, now) else -1f,
                if (on || a.start == 0L) ({ runCatching { ctx.startActivity(LiveHome.open(ctx, a.channel, false)) } }) else null)
        }

        /** How far [now] is from [start] to [end], 0..1; -1 when that isn't known. Pure. */
        fun part(start: Long, end: Long, now: Long): Float = if (start <= 0 || end <= start) -1f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
    }
}

/**
 * Whether a team you follow plays now (the red dot on the tabs; Settings › Home › Live match on the tabs), read again whenever
 * the live score moves, and every half minute. A new bar starts from what the last one knew, so the dot doesn't blink.
 */
@Composable
internal fun matchOn(app: GlassApp, wanted: Boolean): State<Boolean> {
    var bump by remember { mutableIntStateOf(0) }
    if (wanted) DisposableEffect(Unit) {
        val watching = LiveHome.watchScores(app) { bump++ }
        onDispose { LiveHome.stopScores(app, watching) }
    }
    val test = TickerTest.value
    return produceState(wanted && TabFollows.live, bump, wanted, test) {
        if (!wanted) { value = false; return@produceState }
        while (true) {
            value = test.isNotEmpty() || withContext(Dispatchers.IO) { runCatching { LiveHome.matchDay(app)?.live == true }.getOrDefault(false) }
            TabFollows.live = value
            delay(30_000)
        }
    }
}

/** [r] as a card: its picture, then what it is. [on]: selected (white, dark words). */
@Composable
internal fun TabRestCard(r: TabRest, on: Boolean, s: Float, modifier: Modifier) {
    val th = LocalTheme.current
    val ink = if (on) th.selInk else th.ink
    Row(modifier.clip(RoundedCornerShape((15 * s).dp)).background(if (on) th.sel else Color.Transparent).padding((6 * s).dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((11 * s).dp)) {
        Box(Modifier.size((106 * s).dp, (60 * s).dp).clip(RoundedCornerShape((10 * s).dp)).background(if (r.logo || r.picture.isBlank()) Color(0xFF27313A) else th.surfaceHi), contentAlignment = Alignment.Center) {
            if (r.picture.isNotBlank()) AsyncImage(sized(r.picture, "w342"), null, contentScale = if (r.logo) ContentScale.Fit else ContentScale.Crop,
                modifier = if (r.logo) Modifier.fillMaxSize().padding((12 * s).dp) else Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f).padding(end = (7 * s).dp), verticalArrangement = Arrangement.spacedBy((2 * s).dp)) {
            RawText(r.line, color = ink.copy(alpha = 0.8f), fontSize = (10.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            RawText(r.title, color = ink, fontSize = (13.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.sub.isNotBlank()) RawText(r.sub, color = ink.copy(alpha = 0.8f), fontSize = (10.5f * s).sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (r.part >= 0f) Box(Modifier.padding(top = (2 * s).dp).fillMaxWidth().height((3 * s).dp).clip(RoundedCornerShape(50)).background(ink.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth(r.part.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(ink))
            }
        }
    }
}
