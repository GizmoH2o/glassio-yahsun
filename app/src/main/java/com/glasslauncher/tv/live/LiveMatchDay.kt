package com.glasslauncher.tv.live

import android.content.Context

/**
 * A followed team's match today, for the home screen and the screensaver: the follow reminders already know its
 * title, channel and time (nothing asked online); while it's on, LiveScores has the score. Any process.
 */
internal object LiveMatchDay {
    class Match {
        @JvmField var term = ""       // the followed words (folded)
        @JvmField var title: String? = ""      // the show's title
        @JvmField var ch: Xtream.Channel? = null
        @JvmField var start = 0L
        @JvmField var end = 0L
    }

    private const val HOUR = 3600_000L
    private const val AHEAD = 18 * HOUR
    private const val SOON = 30 * 60_000L
    private var cached: Match? = null
    private var cachedAt = 0L

    /** The soonest followed match not over yet, starting within 18 hours; null when none. Read again every minute. */
    @JvmStatic
    fun next(c: Context): Match? {
        synchronized(this) {
            val now = System.currentTimeMillis()
            if (now - cachedAt < 60_000) {
                val m = cached
                return if (m != null && m.end > now) m else null
            }
            cachedAt = now
            cached = null
            // The schedule, and the followed shows already started (their reminders have gone off: out of the schedule).
            val items = ArrayList<LiveSchedule.Item>(LiveSchedule.onNow(c))
            items.addAll(LiveSchedule.all(c))
            for (it in items) {
                if (it.series == null || !it.series!!.startsWith(LiveFollow.SERIES) || it.ch == null) continue
                if (it.end <= now || it.start > now + AHEAD) continue
                val had = cached
                if (had != null && it.start >= had.start) continue
                val m = Match()
                m.term = it.series!!.substring(LiveFollow.SERIES.length)
                m.title = it.title
                m.ch = it.ch
                m.start = it.start
                m.end = it.end
                cached = m
            }
            return cached
        }
    }

    /** On now, or starting within half an hour: the time to show its score and offer it. */
    @JvmStatic
    fun soon(m: Match?, now: Long): Boolean = m != null && now >= m.start - SOON && now < m.end

    /** Its score while it's on (Live scores), else null. */
    @JvmStatic
    fun score(c: Context, m: Match?): LiveScores.Score? {
        if (m == null || !LiveOptions.scores(c)) return null
        val s = LiveScores.get(c).forTerm(m.term)
        return if (s == null || s.state.equals("pre")) null else s
    }

    /** The first line: the score once it's on (MUN 1–0 BOU · 63'), else the match's title. */
    @JvmStatic
    fun headline(m: Match, s: LiveScores.Score?): String? = if (s != null) s.line() else teams(m.title!!)

    private val SLASHED = Regex("^([^/:]+) / ([^/:]+?)(?: - | ?: )[^-:]+?\\. .+$")

    /** The match without its competition ("Premier League : Man United v Bournemouth" → the teams). */
    @JvmStatic
    fun teams(title: String): String {
        // As French guides have it: "Newcastle / Manchester City - Football. Premier League. 17e journée".
        SLASHED.find(title)?.let { return it.groupValues[1].jtrim() + " v " + it.groupValues[2].jtrim() }
        val at = title.lastIndexOf(':')
        val t = if (at > 0) title.substring(at + 1).jtrim() else title
        return if (t.isEmpty()) title else t
    }
}
