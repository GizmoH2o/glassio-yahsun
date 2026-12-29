package com.glasslauncher.tv.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.live.VodCatalog
import com.glasslauncher.tv.live.VodPlaces
import com.glasslauncher.tv.live.VodRun
import com.glasslauncher.tv.live.VodSet
import com.glasslauncher.tv.live.VodSets
import com.glasslauncher.tv.live.VodTitle
import com.glasslauncher.tv.live.VodPicker

/** The collection a title was opened from: one of Home's rows of them, or one of the person's own. */
object FromCollection {
    class From(val name: String, val items: List<HeroItem>, val mine: Boolean)

    @Volatile private var from: From? = null
    /** Just opened from it: the page about to open is one of its titles. */
    @Volatile private var fresh = ""

    /** [item] opened from the row of it; null: from a row that isn't one. */
    fun open(item: HeroItem, of: From?) {
        from = of?.takeIf { f -> f.items.size > 1 && f.items.any { it.key == item.key } }
        fresh = if (from == null) "" else item.key
    }

    /** A title's page opens; [inside]: from another title's. Its collection stays only while the titles are of it. */
    fun page(item: HeroItem, inside: Boolean) {
        if (fresh != item.key && !(inside && of(item) != null)) from = null
        fresh = ""
    }

    fun of(item: HeroItem): From? = from?.takeIf { f -> f.items.any { it.key == item.key } }

    fun set(f: From?): VodSet? = f?.let { VodSet(it.name, it.items.map(::title), it.mine) }?.takeIf { it.titles.size > 1 }

    private fun title(h: HeroItem) = VodTitle(!h.type.equals("movie", true), h.id.takeIf { it.matches(Regex("tt\\d+")) }.orEmpty(),
        Regex("^tmdb:(\\d+)").find(h.id)?.groupValues?.get(1)?.toIntOrNull() ?: 0, h.name, h.year.take(4).toIntOrNull() ?: 0,
        h.poster, h.background, h.logo, h.overview)
}

/** What More info shows of a collection: what the provider has of it, what's been watched, and where it goes on. Pure. */
class CollectionNow(val on: List<Boolean>, val labels: List<String>, val seen: List<Boolean>, val next: Int, val fresh: Boolean) {
    companion object {
        /** Blocking. Null with collections off, or fewer than two of its titles to play. */
        /** [first]: as this TV knows it; what the accounts say comes after. */
        internal fun of(app: GlassApp, ctx: Context, set: VodSet, first: (Pair<CollectionNow, VodRun>) -> Unit): Pair<CollectionNow, VodRun>? {
            if (!VodSets.on(ctx) || !VodCatalog.has(ctx)) return null
            val run = VodSets.run(ctx, set)
            if ((0 until run.size).count { run.has(it) } < 2) return null
            first(now(run, VodPlaces.all(ctx)) to run)
            val said = java.util.concurrent.CountDownLatch(1)
            app.vodSync.films(run.titles.filter { !it.tv && it.imdb.isNotEmpty() }.map { it.imdb }) { run.watched = it; said.countDown() }
            said.await(4, java.util.concurrent.TimeUnit.SECONDS)
            return now(run, VodPlaces.all(ctx)) to run
        }

        internal fun now(run: VodRun, places: Map<String, VodPlaces.Place>): CollectionNow {
            val all = 0 until run.size
            val seen = all.map { run.over(it, places) }
            val labels = all.map { i ->
                val t = run.titles[i]
                val p = run.place(i, places)
                "${i + 1}" + when {
                    !run.has(i) -> Lang.tr("Not on demand")
                    seen[i] -> Lang.tr("Watched")
                    t.tv -> Lang.tr("Series")
                    p != null && !VodPicker.over(p) && p.percent > 1 -> "${p.percent}% " + Lang.tr("seen")
                    t.year > 0 -> "${t.year}"
                    else -> ""
                }.let { if (it.isEmpty()) "" else " · $it" }
            }
            val next = VodSet.goOn(run.size, run::has) { seen[it] }
            return CollectionNow(all.map { run.has(it) }, labels, seen, next, all.none { seen[it] || (run.place(it, places)?.percent ?: 0) > 1 })
        }
    }
}

/** "5 films, 4 on demand". */
internal fun collectionCount(run: VodRun): String {
    val films = run.titles.count { !it.tv }
    val series = run.size - films
    val all = listOfNotNull(if (films > 0) "$films " + Lang.tr("films") else null, if (series > 0) "$series " + Lang.tr("series") else null).joinToString(", ")
    return all + ", " + (0 until run.size).count { run.has(it) } + " " + Lang.tr("on demand")
}

/** The row's first card: plays it, from where it's at. */
@Composable
internal fun PlayCollectionCard(run: VodRun, now: CollectionNow, s: Float, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val th = LocalTheme.current
    val ink = if (focused) th.selInk else th.ink
    val t = run.titles[now.next]
    val which = (if (run.films) Lang.tr("film") + " " else "") + "${now.next + 1}, ${t.name}"
    val line = Lang.tr(if (now.seen[now.next]) "Again, from" else if (now.fresh) "Starts with" else "Goes on with") + " " + which
    Column(
        modifier.width((200 * s).dp).height((126 * s).dp).onFocusChanged { focused = it.isFocused }.tvPress(onKey = backKey(), onClick = onClick)
            .cardFocus(s, focused, grow = 1.04f).background(if (focused) th.sel else if (th.light) th.surfaceHi else Ds.Glass).padding((17 * s).dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Glyph(SearchIcon.PLAY, ink, 24f, s)
        Column {
            Text("Play collection", color = ink, fontSize = (14 * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = if (focused) Modifier.basicMarquee() else Modifier, overflow = TextOverflow.Ellipsis)
            RawText(line, color = ink.copy(alpha = 0.85f), fontSize = (10 * s).sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (2 * s).dp))
        }
    }
}

/** One of its titles: its poster, ticked once watched and dimmed when the provider hasn't it, and what it is under it. */
@Composable
internal fun CollectionPoster(h: HeroItem, i: Int, now: CollectionNow, s: Float, modifier: Modifier, onClick: () -> Unit) {
    val on = now.on[i]
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width((84 * s).dp).scrollInside()) {
        Box {
            SmallPoster(h, s, modifier.onFocusChanged { focused = it.isFocused }.alpha(if (on || focused) 1f else 0.4f), onClick = onClick)
            if (now.seen[i] && on) Box(Modifier.align(Alignment.TopEnd).padding((6 * s).dp).size((21 * s).dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size((9 * s).dp)) {
                    val w = size.width
                    drawPath(Path().apply { moveTo(0.08f * w, 0.54f * w); lineTo(0.38f * w, 0.82f * w); lineTo(0.92f * w, 0.22f * w) }, Color.White,
                        style = Stroke(w * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        RawText(now.labels[i], color = LocalTheme.current.ink.copy(alpha = if (on || focused) 1f else 0.6f), fontSize = (9 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = if (on) 1 else 2,
            lineHeight = (11 * s).sp, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = (9 * s).dp))
    }
}
