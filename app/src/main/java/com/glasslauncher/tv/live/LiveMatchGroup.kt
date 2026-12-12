package com.glasslauncher.tv.live

import kotlin.math.abs

/** Whether two listings are one match, whatever each channel calls it and whenever its program starts. Pure. */
internal class LiveMatchGroup private constructor(
    /** The two sides ("manchester united|sporting cp"). */
    @JvmField val pair: String,
    /** A youth side's. */
    @JvmField val youth: Boolean,
    /** The women's: another match than the first team's. */
    @JvmField val women: Boolean,
    /** A show about it (a preview, Match Day Live). */
    @JvmField val show: Boolean,
    /** Sports that do play twice in a day. */
    @JvmField val twice: Boolean,
    private val title: String,
    @JvmField val start: Long,
) {
    /** Whether `o` is of the same match; `team` (null: not a team known) is the one followed, its main name. */
    fun same(o: LiveMatchGroup?, team: String?): Boolean {
        if (o == null) return false
        val apart = abs(start - o.start)
        if (pair == o.pair && !show && !o.show && apart <= SAME) return true
        if (apart > (if (show != o.show) ABOUT else NEAR) || youth != o.youth || women != o.women) return false
        return pair == o.pair || team != null && has(team) && o.has(team)      // a team plays one match at a time
    }

    /** Whether it's `o`'s match shown again later that day (under the same title: the same two sides' youth match isn't always marked). */
    fun rerunOf(o: LiveMatchGroup?): Boolean {
        return o != null && !o.show && !twice && title == o.title
            && start > o.start + NEAR && start < o.start + AGAIN
    }

    /**
     * Whether it's a match among `all` shown again under another title: the same two sides earlier that day, on many more
     * channels then (so the first team's match is never a rerun of a youth match nobody marked, on one or two).
     */
    fun shownAgain(all: List<LiveMatchGroup?>): Boolean {
        if (twice || show) return false
        for (o in all) {
            if (o == null || o.show || pair != o.pair || youth != o.youth || women != o.women || start <= o.start + NEAR || start >= o.start + AGAIN) continue
            val then = o.count(all)
            if (then >= 3 && then >= 2 * count(all)) return true
        }
        return false
    }

    private fun count(all: List<LiveMatchGroup?>): Int {
        var n = 0
        for (o in all) if (o != null && !o.show && pair == o.pair && same(o, null)) n++
        return n
    }

    private fun has(team: String): Boolean = pair.startsWith("$team|") || pair.endsWith("|$team")

    companion object {
        /** Programs of one match start within this of each other (a channel's build-up, another's kick-off). */
        const val NEAR = 3 * 3600_000L
        /** A show about a match (its preview, its review) is on within this of it. */
        private const val ABOUT = 9 * 3600_000L
        /** Starting this close together, the same two sides are the same match, marked youth or women or not. */
        private const val SAME = 15 * 60_000L
        /** The same two sides again this long after, the same day: shown again, whatever its LIVE mark says. */
        private const val AGAIN = 16 * 3600_000L

        private val YOUTH: Set<String> = HashSet(listOf("youth", "u16", "u17", "u18", "u19", "u20", "u21", "u23",
            "juvenil", "juniores", "primavera"))
        private val WOMEN: Set<String> = HashSet(listOf("women", "womens", "wsl", "femenino", "femenina", "feminino",
            "feminina", "femminile", "feminine", "frauen"))
        private val BASEBALL = Regex(".* (mlb|baseball|beisbol|softball) .*")

        /** The match `title` is of or about; null: no match. */
        @JvmStatic
        fun of(title: String?, start: Long): LiveMatchGroup? {
            if (title == null) return null
            var youth = false
            var women = title.contains("(W)") || title.contains("(F)")
            for (w in Xtream.fold(title).jsplit(" ")) {
                youth = youth or YOUTH.contains(w)
                women = women or WOMEN.contains(w)
            }
            // The sides without those marks ("Manchester United U19" is Manchester United's).
            val t = StringBuilder()
            for (w in title.jsplit(" ")) {
                val f = Xtream.fold(w).lowercase()
                if (!f.isEmpty() && f != "youth" && (YOUTH.contains(f) || WOMEN.contains(f))) continue
                if (t.length > 0) t.append(' ')
                t.append(w)
            }
            val pair = LiveHome.sides(t.toString()) ?: return null
            return LiveMatchGroup(pair, youth, women, LiveHome.aboutMatch(title),
                (" " + Xtream.fold(title) + " ").matches(BASEBALL), Xtream.fold(title), start)
        }
    }
}
