package com.glasslauncher.tv.data

import com.glasslauncher.tv.live.LiveHome
import java.text.Collator
import java.util.Calendar

/** Why a title of My List is in its Up next row, in the row's order. */
enum class NextWhy { NEW, NOW, GOING, RECORDED, LATER, COMING, ADDED }

/** A card of My List's Up next: a title of yours, and what there is of it now. */
data class NextUp(
    val item: HeroItem, val why: NextWhy,
    /** The episode it's about, and its title. */
    val season: Int = 0, val episode: Int = 0, val episodeTitle: String = "",
    /** [NextWhy.NEW]: how many are out. */
    val count: Int = 0,
    /** How far in (0..1), -1 when not started; and the minutes left, 0 when not known. */
    val progress: Float = -1f, val left: Int = 0,
    /** When it's on, or comes out. */
    val at: Long = 0,
    /** Its showing on a channel, or its recording. */
    val show: LiveHome.Airing? = null,
)

/** What My List is narrowed to. [started]: 0 any, 1 not started, 2 started. [length]: minutes at most, 0 any. [place]: one list, "" all. */
data class ListFilter(val started: Int = 0, val length: Int = 0, val place: String = "") {
    val on: Boolean get() = started != 0 || length != 0 || place.isNotEmpty()
}

/** My List's rules: its order, what's shown, what comes next and what Surprise me picks. Pure. */
object MyList {
    val SORTS = listOf("added" to "Recently added", "newest" to "Newest", "name" to "A to Z", "rating" to "Highest rated", "short" to "Shortest")
    /** At most this many cards in Up next. */
    const val NEXT = 12
    private const val HOUR = 3600_000L

    fun isFilm(h: HeroItem) = h.type.equals("movie", true)

    /** Every list as one, each title once, last saved first; those whose list doesn't say when, after them as they came. */
    fun joined(lists: List<List<HeroItem>>): List<HeroItem> {
        val all = lists.flatten()
        val at = HashMap<String, Long>()
        for (h in all) { val k = h.id.ifBlank { h.key }; at[k] = maxOf(at[k] ?: 0, h.addedAt) }
        return all.distinctBy { it.id.ifBlank { it.key } }.sortedByDescending { at[it.id.ifBlank { it.key }] ?: 0 }
    }

    private val ARTICLE = Regex("^(the|a|an)\\s+", RegexOption.IGNORE_CASE)

    /** [list] (last saved first) in the order [sort]; what's not known goes last. */
    fun sorted(list: List<HeroItem>, sort: String): List<HeroItem> = when (sort) {
        "newest" -> list.sortedByDescending { it.year.take(4).toIntOrNull() ?: 0 }
        "name" -> Collator.getInstance().let { c -> list.map { it.name.trim().replace(ARTICLE, "") to it }.sortedWith { a, b -> c.compare(a.first, b.first) }.map { it.second } }
        "rating" -> list.sortedByDescending { it.rating.replace(',', '.').toDoubleOrNull() ?: 0.0 }
        "short" -> list.sortedBy { Moods.minutes(it.runtime) ?: Int.MAX_VALUE }
        else -> list
    }

    /** Whether [h] is shown with [f]. [started]: the keys of those begun; [places]: the ids each list has. */
    fun shown(h: HeroItem, f: ListFilter, started: Set<String>, places: Map<String, Set<String>>): Boolean =
        (f.started == 0 || (h.key in started) == (f.started == 2)) &&
            (f.length == 0 || (Moods.minutes(h.runtime) ?: Int.MAX_VALUE) <= f.length) &&
            (f.place.isEmpty() || h.id.ifBlank { h.key } in places[f.place].orEmpty())

    /** "1h 48m" as (1, 48); null when not known. */
    fun hours(runtime: String): Pair<Int, Int>? = Moods.minutes(runtime)?.let { it / 60 to it % 60 }

    /**
     * What's next in [list], each title once, by why ([NextWhy]'s order): new episodes, on a channel now, in progress, recorded,
     * on later today, an episode this week; then what was saved last. [going]: Continue watching, by key; [newCount]: a series'
     * episodes out since the last one watched; [airing]: Airing this week's; [shows] and [recorded]: by the title's name.
     */
    fun upNext(
        list: List<HeroItem>, going: Map<String, HeroItem>, newCount: Map<String, Int>, airing: Map<String, Airing>,
        finishedAt: (String) -> Long, shows: Map<String, LiveHome.Airing>, recorded: Map<String, LiveHome.Airing>, now: Long,
    ): List<NextUp> {
        val all = list.map { h ->
            val g = going[h.key]
            val part = g?.takeIf { !it.upNext && it.progress > 0f }
            val a = airing[h.key]
            val show = shows[h.name]
            val at = g?.let { HomeShelf.episodeOf(it.sub) }
            // (Not one that came out before you last finished an episode of it: seen, or its turn comes by Continue watching.)
            val fresh = a?.takeIf { part == null && it.episode.released <= now && finishedAt(h.key) < it.episode.released }
            val n = newCount[h.key] ?: 0
            when {
                part == null && g != null && n > 0 && at != null -> NextUp(h, NextWhy.NEW, at.first, at.second, g.episodeTitle, n, at = a?.episode?.released ?: g.watchedAt)
                fresh != null -> NextUp(h, NextWhy.NEW, fresh.episode.season, fresh.episode.episode, fresh.episode.title, 1, at = fresh.episode.released)
                show != null && show.start <= now && show.end > now -> NextUp(h, NextWhy.NOW, at = show.start, show = show)
                g != null -> NextUp(h, NextWhy.GOING, at?.first ?: 0, at?.second ?: 0, g.episodeTitle, progress = if (part != null) part.progress else -1f,
                    left = if (part == null) 0 else Moods.minutes(h.runtime.ifBlank { g.runtime })?.let { Math.round(it * (1 - part.progress)).coerceAtLeast(1) } ?: 0, at = g.watchedAt)
                recorded[h.name] != null -> recorded[h.name]!!.let { r -> NextUp(h, NextWhy.RECORDED, progress = r.part, left = if (r.leftMs > 0) Math.max(1, (r.leftMs / 60_000).toInt()) else 0, at = r.start, show = r) }
                show != null && show.start > now -> NextUp(h, NextWhy.LATER, at = show.start, show = show)
                a != null && a.episode.released > now -> NextUp(h, NextWhy.COMING, a.episode.season, a.episode.episode, a.episode.title, at = a.episode.released)
                else -> NextUp(h, NextWhy.ADDED, at = h.addedAt)
            }
        }
        // (What's soonest first where it's yet to come; else the latest. Those only saved: as they were.)
        return all.withIndex().sortedWith(compareBy<IndexedValue<NextUp>> { it.value.why.ordinal }
            .thenBy { (_, u) -> when (u.why) { NextWhy.LATER, NextWhy.COMING -> u.at; NextWhy.ADDED -> 0L; else -> -u.at } }.thenBy { it.index }).map { it.value }.take(NEXT)
    }

    /** [next] as the row on screen has them: those there ([was], their keys) where they were, the others after them. */
    fun kept(was: List<String>, next: List<NextUp>): List<NextUp> {
        val by = next.associateBy { it.item.key }
        val stay = was.mapNotNull { by[it] }
        val there = stay.map { it.item.key }.toSet()
        return stay + next.filter { it.item.key !in there }
    }

    /** Which day [at] is, from [now]: 0 today, 1 tomorrow. */
    fun days(at: Long, now: Long): Int {
        fun midnight(t: Long) = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        return Math.round((midnight(at) - midnight(now)) / (24.0 * HOUR)).toInt()
    }

    /** From 6 in the evening. */
    fun evening(at: Long): Boolean = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.HOUR_OF_DAY) >= 18

    /** The order Surprise me picks in: those not started first, each group shuffled. */
    fun picks(list: List<HeroItem>, started: Set<String>, random: kotlin.random.Random = kotlin.random.Random): List<HeroItem> {
        val (begun, fresh) = list.partition { it.key in started }
        return fresh.shuffled(random) + begun.shuffled(random)
    }

    /**
     * Surprise me's posters side by side with another pick at the end: two more go by, then [pick] and the two after it. From
     * [list], no poster beside itself where there's a choice.
     */
    fun strip(was: List<HeroItem>, pick: HeroItem, list: List<HeroItem>, random: kotlin.random.Random = kotlin.random.Random): List<HeroItem> {
        val out = ArrayList(was)
        fun other(besides: List<HeroItem>) {
            val keys = besides.map { it.key }.toSet()
            // (None left apart from all of those: only not beside itself.)
            val near = setOfNotNull(out.lastOrNull()?.key, pick.key.takeIf { pick.key in keys && out.lastOrNull()?.key != it })
            (list.filter { it.key !in keys }.ifEmpty { list.filter { it.key !in near } }.ifEmpty { list }).randomOrNull(random)?.let { out += it }
        }
        if (was.isEmpty()) repeat(2) { other(out.takeLast(2) + pick) }
        // (The last two of before are at its left: one of them may be the pick itself.)
        else if (out.takeLast(1).any { it.key == pick.key }) { out.removeAt(out.lastIndex); other(out.takeLast(2) + pick) }
        out += pick
        repeat(2) { other(out.takeLast(3)) }
        return out
    }
}
