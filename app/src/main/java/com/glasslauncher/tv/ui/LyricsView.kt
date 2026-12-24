package com.glasslauncher.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.Lyrics
import com.glasslauncher.tv.data.NowPlaying
import kotlinx.coroutines.delay

/** The words light a moment ahead of the voice: reading is slower than hearing. */
private const val LEAD_MS = 250L

/** The words of the song playing, looked for as it changes; null while there are none (or Lyrics is off). */
@Composable
internal fun songWords(app: GlassApp, t: NowPlaying.Track?): Lyrics.Song? {
    if (!app.settings.lyricsOn || t == null) return null
    val key = Lyrics.keyOf(t)
    LaunchedEffect(key) { delay(400); Lyrics.want(app, t) }     // (A song only skipped past isn't looked for.)
    val shown by Lyrics.shown.collectAsState()
    return shown?.takeIf { it.first == key }?.second
}

@Composable
private fun lineNow(t: NowPlaying.Track, song: Lyrics.Song): Int {
    val i by produceState(Lyrics.at(song.lines, t.positionNow() + LEAD_MS), t, song) {
        while (true) { value = Lyrics.at(song.lines, t.positionNow() + LEAD_MS); if (!t.playing) break; delay(100) }
    }
    return i
}

/** The song's words beside the player: the line being sung bright, the others dimmer, the list moving up with it. */
@Composable
internal fun LyricsPane(t: NowPlaying.Track, song: Lyrics.Song, s: Float, modifier: Modifier) {
    val cur = if (song.synced) lineNow(t, song) else -1
    val list = rememberLazyListState()
    LaunchedEffect(cur, song) {
        if (song.synced) list.animateScrollToItem(cur.coerceAtLeast(0))
    }
    // Without times: moved along with the song's length.
    if (!song.synced) LaunchedEffect(t, song) {
        while (true) {
            if (t.duration > 0) list.animateScrollToItem((song.lines.size * t.positionNow() / t.duration).toInt().coerceIn(0, song.lines.size - 1))
            if (!t.playing) break
            delay(4_000)
        }
    }
    BoxWithConstraints(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.75f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }) {
        LazyColumn(Modifier.fillMaxSize(), state = list, userScrollEnabled = false, contentPadding = PaddingValues(top = maxHeight * 0.28f, bottom = maxHeight * 0.7f)) {
            items(song.lines.size, key = { it }) { i ->
                val a by animateFloatAsState(if (!song.synced) 0.8f else if (i == cur) 1f else if (i < cur) 0.3f else 0.45f, tween(350), label = "lyric")
                Text(song.lines[i].text.ifBlank { "♪" }, color = Color.White, fontSize = (17 * s).sp, lineHeight = (22 * s).sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().padding(vertical = (6 * s).dp).graphicsLayer { alpha = a })
            }
        }
    }
}

/** The line being sung, near the foot of the screensaver (Lyrics with "On the screensaver", timed words only). */
@Composable
internal fun SaverLyrics(app: GlassApp) {
    val st = app.settings
    if (!st.musicOn || !st.lyricsOn || !st.lyricsSaver) return
    val t by NowPlaying.track.collectAsState()
    val tr = t ?: return
    val song = songWords(app, tr)?.takeIf { it.synced } ?: return
    if (!tr.playing) return
    val line = song.lines.getOrNull(lineNow(tr, song))?.text.orEmpty()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val s = maxWidth.value / 960f
        Crossfade(line, Modifier.align(Alignment.BottomCenter).padding(bottom = (96 * s).dp), tween(300), label = "saverLyric") {
            Box(Modifier.fillMaxWidth().padding(horizontal = (120 * s).dp), contentAlignment = Alignment.Center) {
                Text(it, color = Color.White, fontSize = (22 * s).sp, lineHeight = (28 * s).sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 2f), 12f)))
            }
        }
    }
}
