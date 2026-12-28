package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * A football match's goals and red cards, on the player's bar and its Moments tab, from ESPN's public scoreboard (the
 * one Live scores reads, by date). Only for a show whose title names a team, and only while Live scores is on. Each
 * moment sits where it really happened: the match's summary has the time of day of every goal and card. Without it,
 * from the minute: after the real kick-off (or second-half start) when known, stoppage time kept in its half. Then
 * Settings › Moments timing moves them all later, for a stream that runs behind.
 */
internal object LiveMoments {
    const val GOAL = 0
    const val RED = 1
    private const val MINUTE = 60_000L
    /** Half-time, counted for the second half. */
    private const val BREAK = 15 * MINUTE
    /** A match on now is read again this often; one that wasn't found, this often. */
    private const val LIVE_EVERY = 2 * MINUTE
    private const val MISSED_EVERY = 30 * MINUTE

    class Moment {
        @JvmField var minute = 0
        @JvmField var kind = 0
        @JvmField var at = 0L
        @JvmField var who = ""
        /** The player, "" not known; whether it's the home side's; the score after it. */
        @JvmField var player = ""
        @JvmField var home = false
        @JvmField var homeScore = 0
        @JvmField var awayScore = 0
        /** The minute and the stoppage time in it: "45'+2'" is 45 and 2 (`minute` has them together). */
        @JvmField var base = 0
        @JvmField var extra = 0
    }

    class Match {
        @JvmField var home = ""
        @JvmField var away = ""
        /** ESPN's event id (its details); "" for a stand-in. */
        @JvmField var event = ""
        @JvmField var homeScore = 0
        @JvmField var awayScore = 0
        @JvmField val moments: MutableList<Moment> = ArrayList()
        /** The names in short, the crests, and the colours told apart. */
        @JvmField var homeName = ""
        @JvmField var awayName = ""
        @JvmField var homeLogo = ""
        @JvmField var awayLogo = ""
        @JvmField var homeColor = 0
        @JvmField var awayColor = 0
        /** How far into the show the kick-off and the second half are (as the moments' own `at`). */
        @JvmField var kickOff = 0L
        @JvmField var secondHalf = 0L

        /** AEK 2–3 RMA */
        fun result(): String {
            return "$home $homeScore–$awayScore $away"
        }
    }

    /** A made-up match of `count` moments spread along a show that long, for the test broadcast. Pure. */
    @JvmStatic
    fun sample(count: Int, length: Long): Match {
        val m = Match()
        m.home = "HAR"
        m.away = "NOR"
        m.homeName = "Harbour City"
        m.awayName = "Northgate"
        m.homeColor = 0xFFE9A856.toInt()
        m.awayColor = 0xFF3B79AD.toInt()
        m.secondHalf = length * 60 / 105
        for (i in 0 until count) {
            val at = Moment()
            at.minute = 90 * (i + 1) / (count + 1)
            at.base = at.minute
            at.kind = if (i % 3 == 2) RED else GOAL
            at.at = length * (at.minute + (if (at.minute > 45) 15 else 0)) / 105
            at.home = at.kind == GOAL
            if (at.home) m.homeScore++
            at.homeScore = m.homeScore
            at.player = arrayOf("Brandt", "Osei", "Quist")[i % 3]
            at.who = if (at.kind == RED) "NOR" else "HAR " + m.homeScore + "–0"
            m.moments.add(at)
        }
        return m
    }

    /** "12'" is 12, "45'+2'" 47; -1 when it isn't a minute. Pure. */
    @JvmStatic
    fun minuteOf(clock: String?): Int {
        var total = 0
        var any = false
        for (part in (clock ?: "").jsplit("\\+")) {
            try {
                total += Integer.parseInt(part.replace("'", "").jtrim())
                any = true
            } catch (e: NumberFormatException) {
                return -1
            }
        }
        return if (any) total else -1
    }

    /** How far into a show starting at `start` that minute of the match kicking off at `kickOff` is. Pure. */
    @JvmStatic
    fun position(kickOff: Long, start: Long, minute: Int): Long {
        return kickOff - start + minute * MINUTE + (if (minute > 45) BREAK else 0L)
    }

    /** "45'+2'" as {45, 2}, "63'" as {63, 0}; null when it isn't a minute. Pure. */
    @JvmStatic
    fun clock(clock: String?): IntArray? {
        val parts = (clock ?: "").jsplit("\\+")
        try {
            val base = Integer.parseInt(parts[0].replace("'", "").jtrim())
            val extra = if (parts.size > 1) Integer.parseInt(parts[1].replace("'", "").jtrim()) else 0
            return intArrayOf(base, extra)
        } catch (e: NumberFormatException) {
            return null
        }
    }

    /**
     * The time of day a minute of the match was, from its kick-off and its second half's start (0: not known, then
     * 15 minutes after the first half's 45). Stoppage time stays in its half: "45'+3'" is before half-time. Pure.
     */
    @JvmStatic
    fun estimate(kickOff: Long, secondHalf: Long, clock: String?): Long {
        val c = this.clock(clock) ?: return -1
        if (c[0] <= 45) return kickOff + (c[0] + c[1]) * MINUTE
        val second = if (secondHalf > 0) secondHalf else kickOff + 45 * MINUTE + BREAK
        return second + (c[0] - 45 + c[1]) * MINUTE
    }

    /** A summary's key events with their times of day ({kind, clock, time}): goals and red cards; and kick-offs. */
    class Timeline {
        @JvmField var kickOff = 0L
        @JvmField var secondHalf = 0L
        @JvmField val goals: MutableList<Array<Any>> = ArrayList()
        @JvmField val reds: MutableList<Array<Any>> = ArrayList()
    }

    /** The match summary's key events read as a timeline. Pure. */
    @JvmStatic
    fun timeline(keyEvents: JSONArray?): Timeline {
        val t = Timeline()
        var i = 0
        while (keyEvents != null && i < keyEvents.length()) {
            val k = keyEvents.optJSONObject(i++) ?: continue
            val at = LiveScores.`when`(k.optString("wallclock"))
            if (at <= 0) continue
            val type = k.optJSONObject("type")
            val clock = k.optJSONObject("clock")
            val period = k.optJSONObject("period")
            val kind = if (type == null) "" else type.optString("text").lowercase(Locale.ROOT)
            val shown = if (clock == null) "" else clock.optString("displayValue")
            val half = period?.optInt("number") ?: 0
            if (kind == "kickoff" && t.kickOff == 0L) t.kickOff = at
            else if (kind.contains("2nd half") && t.secondHalf == 0L || half == 2 && t.secondHalf == 0L && kind.startsWith("start")) t.secondHalf = at
            if (k.optBoolean("shootout")) continue
            // ESPN's own flag when it has one (a "Goal Disallowed" isn't one); else by the kind's name.
            val goal = if (k.has("scoringPlay")) k.optBoolean("scoringPlay")
                else kind.contains("goal") && !kind.contains("disallow") && !kind.contains("kick") || kind.contains("penalty - scored")
            val red = kind.contains("red card")
            if (goal) t.goals.add(arrayOf(shown, at))
            else if (red) t.reds.add(arrayOf(shown, at))
        }
        return t
    }

    /**
     * Each moment at its time of day: the summary's, matched by kind and in order (the same minute when it can), else
     * from its minute; then as far into the show as that is, moved later by `shift`. Pure.
     */
    @JvmStatic
    fun place(m: Match, clocks: List<String>, t: Timeline?, scheduled: Long, showStart: Long, shift: Long) {
        val kickOff = if (t != null && t.kickOff > 0) t.kickOff else scheduled
        val secondHalf = t?.secondHalf ?: 0L
        m.kickOff = kickOff - showStart + shift
        m.secondHalf = (if (secondHalf > 0) secondHalf else kickOff + 45 * MINUTE + BREAK) - showStart + shift
        var goalAt = 0
        var redAt = 0
        for (i in m.moments.indices) {
            val at = m.moments[i]
            val shown = clocks[i]
            var time = -1L
            val same = if (t == null) null else if (at.kind == GOAL) t.goals else t.reds
            val next = if (at.kind == GOAL) goalAt else redAt
            if (same != null && next < same.size) {
                // The next one of its kind; a step further when that's a minute off and the following one isn't.
                var pick = next
                if (same[next][0] != shown && next + 1 < same.size && same[next + 1][0] == shown) pick = next + 1
                time = same[pick][1] as Long
                if (at.kind == GOAL) goalAt = pick + 1 else redAt = pick + 1
            }
            if (time <= 0) time = estimate(kickOff, secondHalf, shown)
            at.at = Math.max(0L, time - showStart + shift)
        }
    }

    /** The last minute on the match's line: 90, or 120 once it went to extra time. Pure. */
    @JvmStatic
    fun fullTime(m: Match): Int = if (m.moments.any { it.base > 90 }) 120 else 90

    /**
     * Where a minute is on the match's line: 0 to 1 is the first half, 1 to 2 the rest. Stoppage time stays at the end of
     * its half. Pure.
     */
    @JvmStatic
    fun along(base: Int, extra: Int, end: Int): Float =
        if (base <= 45) Math.min(45, base + extra) / 45f
        else 1 + Math.min(end - 45, base - 45 + extra) / (end - 45f)

    /** How far along that line `at`, a place in the show, is. Pure. */
    @JvmStatic
    fun reached(m: Match, at: Long): Float {
        if (at >= m.secondHalf) return 1 + Math.min(1f, (at - m.secondHalf) / ((fullTime(m) - 45f) * MINUTE))
        return Math.max(0f, Math.min(1f, (at - m.kickOff) / (45f * MINUTE)))
    }

    /** Those already seen by `at` in the show, a minute after they happened (the picture runs behind the news). Pure. */
    @JvmStatic
    fun seen(m: Match, at: Long): List<Moment> = m.moments.filter { it.at + MINUTE <= at }

    /**
     * The marks' places on a line from `left` to `right`, in order, kept `gap` apart where there's room, as near their own
     * as can be: halfway between all pushed right and all pushed left. Pure.
     */
    @JvmStatic
    fun spread(at: FloatArray, gap: Float, left: Float, right: Float): FloatArray {
        val n = at.size
        if (n == 0) return at
        val apart = if (n > 1) Math.min(gap, (right - left) / (n - 1)) else gap
        val up = at.copyOf()
        val down = at.copyOf()
        for (i in 1 until n) up[i] = Math.max(up[i], up[i - 1] + apart)
        for (i in n - 2 downTo 0) down[i] = Math.min(down[i], down[i + 1] - apart)
        // Never past either end: as far in as those beside it need.
        return FloatArray(n) { Math.max(left + it * apart, Math.min(right - (n - 1 - it) * apart, (up[it] + down[it]) / 2)) }
    }

    /** Whether the match stays hidden: on a past show with the guard on, or a team kept spoiler-free, until asked. Pure. */
    @JvmStatic
    fun hidden(guard: Boolean, teamHidden: Boolean, revealed: Boolean, past: Boolean): Boolean {
        return (past && guard || teamHidden) && !revealed
    }

    /** A scoreboard's event as a match with its moments in order; null when it names no teams. Pure. */
    @JvmStatic
    fun parse(event: JSONObject, showStart: Long): Match? {
        return parse(event, showStart, null, 0)
    }

    /** As parse, with the match summary's key events (null without) and the moments moved `shift` later. Pure. */
    @JvmStatic
    fun parse(event: JSONObject, showStart: Long, keyEvents: JSONArray?, shift: Long): Match? {
        val comps = event.optJSONArray("competitions")
        val comp = comps?.optJSONObject(0)
        val teams = comp?.optJSONArray("competitors")
        val details = comp?.optJSONArray("details")
        if (teams == null) return null
        val m = Match()
        m.event = event.optString("id")
        var homeId = ""
        val names = HashMap<String, String>()
        var homeAlt = 0
        var awayAlt = 0
        for (i in 0 until teams.length()) {
            val t = teams.optJSONObject(i)
            val team = t?.optJSONObject("team") ?: continue
            val name = team.optString("abbreviation", team.optString("shortDisplayName"))
            names[team.optString("id")] = name
            val score = parseScore(t.optString("score"))
            val short = team.optString("shortDisplayName").ifEmpty { team.optString("displayName", name) }
            val logo = team.optString("logo")
            val color = LiveMatchCards.colour(team.optString("color"))
            val alt = LiveMatchCards.colour(team.optString("alternateColor"))
            if ("home" == t.optString("homeAway")) {
                m.home = name
                m.homeScore = score
                homeId = team.optString("id")
                m.homeName = short
                m.homeLogo = logo
                m.homeColor = color
                homeAlt = alt
            } else {
                m.away = name
                m.awayScore = score
                m.awayName = short
                m.awayLogo = logo
                m.awayColor = color
                awayAlt = alt
            }
        }
        val two = LiveMatchCards.distinct(m.homeColor, homeAlt, m.awayColor, awayAlt)
        m.homeColor = two[0]
        m.awayColor = two[1]
        val kickOff = LiveScores.`when`(event.optString("date"))
        val clocks = ArrayList<String>()
        var home = 0
        var away = 0
        var i = 0
        while (details != null && i < details.length()) {
            val d = details.optJSONObject(i++)
            if (d == null || d.optBoolean("shootout")) continue
            val type = d.optJSONObject("type")
            val clock = d.optJSONObject("clock")
            val team = d.optJSONObject("team")
            val kind = if (type == null) "" else type.optString("text").lowercase(Locale.ROOT)
            val goal = d.optBoolean("scoringPlay")
            val red = d.optBoolean("redCard") || kind.contains("red card")
            val minute = minuteOf(if (clock == null) "" else clock.optString("displayValue"))
            if (!goal && !red || minute < 0) continue
            val id = if (team == null) "" else team.optString("id")
            val side: String = names[id] ?: ""
            val at = Moment()
            at.minute = minute
            at.kind = if (goal) GOAL else RED
            at.home = id == homeId
            clock(clock?.optString("displayValue"))?.let { at.base = it[0]; at.extra = it[1] }
            clocks.add(if (clock == null) "" else clock.optString("displayValue"))
            if (goal) {
                if (id == homeId) home++ else away++
                at.who = "$side $home–$away"
            } else {
                at.who = side
            }
            val people = d.optJSONArray("athletesInvolved")
            val person = people?.optJSONObject(0)
            val who = if (person == null) "" else person.optString("shortName")
            if (!who.isEmpty()) at.who += " · $who"
            at.player = who
            at.homeScore = home
            at.awayScore = away
            m.moments.add(at)
        }
        place(m, clocks, if (keyEvents == null) null else timeline(keyEvents), kickOff, showStart, shift)
        return if (m.home.isEmpty() && m.away.isEmpty()) null else m     // a 0–0 is still a match, with no moments
    }

    private fun parseScore(n: String): Int {
        try {
            return Integer.parseInt(n.jtrim())
        } catch (e: NumberFormatException) {
            return 0
        }
    }

    /** The event one of `teams` plays in, or null. Pure. */
    @JvmStatic
    fun find(events: JSONArray?, teams: List<LiveNames.Names>): JSONObject? {
        var i = 0
        while (events != null && i < events.length()) {
            val ev = events.optJSONObject(i++)
            val comps = ev?.optJSONArray("competitions")
            val comp = comps?.optJSONObject(0)
            val sides = comp?.optJSONArray("competitors") ?: continue
            for (names in teams) if (LiveScores.plays(names, sides)) return ev
        }
        return null
    }

    private class Entry {
        var match: Match? = null
        var at = 0L
        var asking = false
    }

    private val CACHE: MutableMap<String, Entry> = HashMap()
    private val IO: ExecutorService = Executors.newSingleThreadExecutor()

    /** What's known of the match this show is (null: nothing, or not yet: `done` runs on another thread when found). */
    @JvmStatic
    fun get(context: Context, p: Xtream.Program?, done: Runnable?): Match? {
        if (p == null || p.title == null || !LiveOptions.scores(context)) return null
        val c = context.applicationContext
        val now = System.currentTimeMillis()
        if (p.start > now) return null
        val key = p.start.toString() + "|" + p.title + "|" + LiveOptions.momentsShift(c)
        val e: Entry
        synchronized(CACHE) {
            var have = CACHE[key]
            if (have == null) {
                have = Entry()
                CACHE[key] = have
            }
            e = have
            val over = p.end <= now
            val keep = if (e.match == null) MISSED_EVERY else if (over) Long.MAX_VALUE else LIVE_EVERY
            if (e.asking || e.at > 0 && now - e.at < keep) return e.match
            e.asking = true
        }
        IO.execute {
            val found = load(c, p)
            synchronized(CACHE) {
                e.asking = false
                e.at = System.currentTimeMillis()
                if (found != null) e.match = found
            }
            if (found != null) done!!.run()
        }
        return e.match
    }

    /** The teams a title names: the ones followed that it has, and both sides of "A v B". */
    private fun teams(c: Context, title: String?): List<LiveNames.Names> {
        val out = ArrayList<LiveNames.Names>()
        val folded = Xtream.fold(title)
        for (term in LiveFollow.all(c)) {
            val names = LiveNames.of(c, Xtream.fold(term))
            if (names.`in`(folded)) out.add(names)
        }
        val choices = LiveFollow.choices(title)
        // Two sides, or two and the competition; one is the whole title: no match in it.
        var i = 0
        while (choices.size >= 2 && i < 2) out.add(LiveNames.of(c, Xtream.fold(choices[i++])))
        return out
    }

    private fun load(c: Context, p: Xtream.Program): Match? {
        val teams = teams(c, p.title)
        if (teams.isEmpty()) return null
        try {
            val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT)
            day.timeZone = TimeZone.getTimeZone("America/New_York")     // the board's days
            val events = JSONObject(LiveScores.text(LiveScores.base() + "soccer/all/scoreboard?dates=" +
                    day.format(Date(p.start)))).optJSONArray("events")
            val ev = find(events, teams) ?: return null
            val kickOff = LiveScores.`when`(ev.optString("date"))
            if (kickOff < p.start - 60 * MINUTE || kickOff > p.end) return null     // the team's other match
            var keyEvents: JSONArray? = null
            try {       // the times of day of its goals and cards
                keyEvents = JSONObject(LiveScores.text(LiveScores.base() + "soccer/all/summary?event=" + ev.optString("id")))
                    .optJSONArray("keyEvents")
            } catch (ignored: Exception) {       // none: from the minutes
            }
            return parse(ev, p.start, keyEvents, LiveOptions.momentsShift(c) * 1000L)
        } catch (e: Exception) {
            return null
        }
    }
}
