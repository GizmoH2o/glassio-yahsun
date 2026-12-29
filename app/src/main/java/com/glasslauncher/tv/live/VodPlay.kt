package com.glasslauncher.tv.live

import org.json.JSONArray
import org.json.JSONObject

/**
 * A film or an episode played on demand: which title it is (for the accounts it's followed in) and the provider's copies
 * of it (a series': the copies of the series). Goes to the player as text. Pure.
 */
class VodPlay(
    @JvmField val tv: Boolean,
    /** "tt…", or "" when it isn't known: nothing to tell the accounts then. */
    @JvmField val imdb: String,
    @JvmField val tmdb: Int,
    @JvmField val name: String,
    @JvmField val year: Int,
    @JvmField val copies: List<VodEntry>,
    @JvmField val season: Int = 0,
    @JvmField val episode: Int = 0,
    @JvmField val episodeTitle: String = "",
    @JvmField val copy: Int = 0,
    /** Ask which episode first. */
    @JvmField val pick: Boolean = false,
    /** Its picture's and its logo's addresses, for as it opens; "" when they aren't known. */
    @JvmField val back: String = "",
    @JvmField val logo: String = "",
) {
    /** What its place is kept by. */
    fun key(): String = key(tv, imdb, tmdb, name, season, episode)

    /** One of its episodes. */
    fun at(season: Int, episode: Int, title: String): VodPlay = VodPlay(tv, imdb, tmdb, name, year, copies, season, episode, title, copy, false, back, logo)

    /** With its picture and logo. */
    fun art(back: String, logo: String): VodPlay = VodPlay(tv, imdb, tmdb, name, year, copies, season, episode, episodeTitle, copy, pick, back, logo)

    /** With what TMDB said of it. */
    fun known(imdb: String, tmdb: Int): VodPlay = VodPlay(tv, imdb, tmdb, name, year, copies, season, episode, episodeTitle, copy, pick, back, logo)

    fun with(e: VodEpisode): VodPlay = at(e.season, e.number, e.title)

    fun withCopy(i: Int): VodPlay = VodPlay(tv, imdb, tmdb, name, year, copies, season, episode, episodeTitle, i, false, back, logo)

    fun json(): JSONObject = JSONObject().put("tv", tv).put("imdb", imdb).put("tmdb", tmdb).put("name", name).put("year", year)
        .put("s", season).put("e", episode).put("title", episodeTitle).put("copy", copy).put("pick", pick).put("back", back).put("logo", logo)
        .put("copies", JSONArray().also { a -> copies.forEach { a.put(it.line()) } })

    companion object {
        /** Where a watched title counts as finished. */
        const val FINISHED = 92

        fun key(tv: Boolean, imdb: String, tmdb: Int, name: String, season: Int, episode: Int): String {
            val id = if (imdb.isNotEmpty()) imdb else if (tmdb > 0) (if (tv) "tv" else "movie") + tmdb else VodIndex.key(name)
            return if (tv) "$id:$season:$episode" else id
        }

        fun of(json: String?): VodPlay? = try {
            val o = JSONObject(json ?: "")
            val a = o.getJSONArray("copies")
            val copies = (0 until a.length()).mapNotNull { VodEntry.of(a.getString(it)) }
            if (copies.isEmpty()) null
            else VodPlay(o.optBoolean("tv"), o.optString("imdb"), o.optInt("tmdb"), o.optString("name"), o.optInt("year"), copies,
                o.optInt("s"), o.optInt("e"), o.optString("title"), o.optInt("copy").coerceIn(copies.indices), o.optBoolean("pick"),
                o.optString("back"), o.optString("logo"))
        } catch (e: org.json.JSONException) {
            null
        }

        /** Where a skip of `by` from `at` lands: inside the film, and not past its last second (length 0: not known yet). */
        fun target(at: Long, by: Long, length: Long): Long {
            val to = maxOf(0L, at + by)
            return if (length > 0) minOf(to, maxOf(0L, length - 1000)) else to
        }

        /**
         * How full the logo is as it opens: a little at first, more when the stream is asked for (`asked`) and through the
         * seconds its answer takes (`waited` ms so far), the rest as what it needs to begin comes in.
         */
        fun filled(asked: Boolean, waited: Long, buffered: Long): Float {
            if (!asked) return 0.12f
            val answer = 0.3f + 0.4f * (1f - Math.exp(-maxOf(0L, waited) / 3000.0).toFloat())
            return answer + (1f - answer) * (maxOf(0L, buffered) / START_MS.toFloat()).coerceAtMost(1f)
        }

        /** What it needs in hand to begin, ms: with half of it, slow files stopped again just after their first picture. */
        const val START_MS = 3000

        /** After it ran out `times` in one sitting, how much to gather before going on, ms: one longer wait, not a stop every few seconds. */
        fun reserve(times: Int): Long = if (times <= 0) 0 else minOf(24_000L, 6_000L shl minOf(times - 1, 2))

        /** Of what the player holds from here on, how much is the next episode's, ms. */
        fun ahead(held: Long, position: Long, length: Long): Long = maxOf(0L, held - maxOf(0L, length - position))

        /** Skips held down go further: 10 s, then 30 s, then a minute at a time. */
        fun step(run: Int): Long = if (run >= 12) 60_000L else if (run >= 5) 30_000L else 10_000L

        fun percent(at: Long, length: Long): Int = if (length <= 0) 0 else (at * 100 / length).toInt().coerceIn(0, 100)

        /** Where to go on from, 0 for the start: hardly begun, or all but over, it starts again. */
        fun resume(at: Long, length: Long): Long =
            if (at < 60_000 && (length <= 0 || percent(at, length) < 2) || length > 0 && percent(at, length) >= FINISHED) 0 else at

        /** The episode after that one, in whichever season; the specials (season 0) only follow each other. */
        fun next(episodes: List<VodEpisode>, season: Int, number: Int): VodEpisode? = episodes
            .filter { if (season == 0) it.season == 0 && it.number > number else it.season > season || it.season == season && it.number > number }
            .minWithOrNull(compareBy({ it.season }, { it.number }))

        /** The episode a series goes on at: the one watched last, the next when that's over (`over`); null: they're all over. */
        fun goOn(episodes: List<VodEpisode>, last: IntArray?, over: Boolean): VodEpisode? {
            val first = episodes.filter { it.season > 0 }.minWithOrNull(compareBy({ it.season }, { it.number })) ?: episodes.firstOrNull()
            if (last == null) return first
            return if (over) next(episodes, last[0], last[1]) else episodes.firstOrNull { it.season == last[0] && it.number == last[1] } ?: first
        }

        /** "S2 E5 · Its title" (a title that only says the number again is left out). */
        fun label(season: Int, number: Int, title: String): String = "S$season E$number" + title(title).let { if (it.isEmpty()) "" else "  ·  $it" }

        /** An episode's own title, "" when the provider's only says its number. */
        fun title(said: String): String {
            val t = (VodIndex.split(said)?.third ?: said).trim()
            return if (Regex("(?i)(episode|episódio|capítulo|folge|épisode|эпизод|серия)?\\s*\\d+").matches(t)) "" else t
        }
    }

    /** Why it doesn't play. */
    enum class Failure {
        /** The provider allows no more connections just now: it may in a moment. */
        LIMIT,
        /** The provider hasn't the file (any more). */
        MISSING,
        /** This TV can't play it. */
        UNPLAYABLE,
        /** The connection, or the provider's server. */
        NETWORK;

        companion object {
            /** From the server's HTTP status (0: none) and Media3's error code. 4xx codes that aren't HTTP's own are providers' limits. */
            fun of(status: Int, code: Int): Failure = when {
                status == 404 || status == 410 -> MISSING
                status in 400..499 -> LIMIT
                status >= 500 -> NETWORK
                code in 2000..2999 -> NETWORK
                code == 1002 || code == 1003 -> NETWORK      // behind the window, or timed out
                else -> UNPLAYABLE
            }
        }
    }
}

/** Where what is on broke off: tried again, taken for its end, or the file itself is bad there. Pure. */
class VodBreaks {
    private var at = -1L
    private var times = 0

    /** It broke at [ms] of [length]. */
    fun broke(ms: Long, length: Long): Then {
        if (length > LAST * 4 && ms >= length - LAST) return Then.OVER
        times = if (at >= 0 && kotlin.math.abs(ms - at) < NEAR) times + 1 else 1
        at = ms
        return if (times >= 3) Then.BAD else Then.RETRY
    }

    /** Another file: what the last one did says nothing of it. */
    fun clear() { at = -1L; times = 0 }

    enum class Then { RETRY, OVER, BAD }

    companion object {
        /** So close to its end, a break is its end: files are often cut short there. */
        const val LAST = 15_000L
        private const val NEAR = 10_000L
    }
}

/**
 * "Are you still watching?": asked instead of another episode by itself when `most` of them have begun with no key pressed
 * (0: never asked). Pure.
 */
class VodStill(private val most: Int) {
    private var alone = 0

    /** A key: someone's there. */
    fun pressed() { alone = 0 }

    /** Another begins by itself: `n` for how much it counts (a film is as long as two episodes). */
    fun began(n: Int = 1) { alone += n }

    fun ask(): Boolean = most > 0 && alone >= most
}
