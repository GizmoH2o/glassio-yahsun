package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Consumer
import kotlin.math.max
import kotlin.math.min

/**
 * A football match's Match Centre: score, timeline, stats, lineups and table, from ESPN's public match summary (the
 * scoreboard's event id is all it needs). Pure parsing, so it's tested on the computer; [load] reads it.
 */
internal object LiveMatchCentre {
    const val TIMELINE = 0
    const val STATS = 1
    const val LINEUPS = 2
    const val TABLE = 3
    const val GOAL = 0
    const val YELLOW = 1
    const val RED = 2
    const val CHANGE = 3

    class Stat {
        @JvmField var label: String = ""
        @JvmField var home: String = ""
        @JvmField var away: String = ""
    }

    class Player {
        @JvmField var number: String = ""
        @JvmField var name: String = ""
        @JvmField var position: String = ""
    }

    class Lineup {
        @JvmField var formation: String = ""
        @JvmField val starters: MutableList<Player> = ArrayList()
    }

    class Event {
        @JvmField var minute: String = ""
        @JvmField var who: String = ""
        @JvmField var kind = 0
        @JvmField var home = false
    }

    class Row {
        @JvmField var team: String = ""
        @JvmField var rank: String = ""
        @JvmField var played: String = ""
        @JvmField var won: String = ""
        @JvmField var drawn: String = ""
        @JvmField var lost: String = ""
        @JvmField var difference: String = ""
        @JvmField var points: String = ""
        @JvmField var mine = false
    }

    class Data {
        @JvmField var home: String = ""
        @JvmField var away: String = ""
        @JvmField var homeName: String = ""
        @JvmField var awayName: String = ""
        @JvmField var clock: String = ""
        @JvmField var state: String = "pre"
        @JvmField var league: String = ""
        @JvmField var homeScore = 0
        @JvmField var awayScore = 0
        @JvmField val stats: MutableList<Stat> = ArrayList()
        @JvmField val homeLine = Lineup()
        @JvmField val awayLine = Lineup()
        @JvmField val events: MutableList<Event> = ArrayList()
        @JvmField val table: MutableList<Row> = ArrayList()
    }

    /** ESPN's stat name to what's shown, in the order shown. */
    private val STATS_SHOWN = arrayOf(
        arrayOf("possessionPct", "Possession"), arrayOf("totalShots", "Shots"), arrayOf("shotsOnTarget", "On target"), arrayOf("wonCorners", "Corners"),
        arrayOf("saves", "Saves"), arrayOf("foulsCommitted", "Fouls"), arrayOf("yellowCards", "Yellow cards"), arrayOf("redCards", "Red cards"), arrayOf("offsides", "Offsides"),
    )

    private fun first(a: JSONArray?): JSONObject? = a?.optJSONObject(0)

    @JvmStatic
    fun parse(page: JSONObject): Data {
        val d = Data()
        val header = page.optJSONObject("header")
        val comp = if (header == null) null else first(header.optJSONArray("competitions"))
        if (header != null && header.optJSONObject("league") != null) d.league = header.optJSONObject("league")!!.optString("name")
        if (comp != null) {
            val status = comp.optJSONObject("status")
            val type = status?.optJSONObject("type")
            if (type != null) {
                d.state = type.optString("state", "pre")
                d.clock = type.optString("shortDetail")
            }
            val sides = comp.optJSONArray("competitors")
            var i = 0
            while (sides != null && i < sides.length()) {
                val t = sides.optJSONObject(i)
                val team = t?.optJSONObject("team")
                i++
                if (team == null) continue
                val score = number(t!!.optString("score"))
                if ("home" == t.optString("homeAway")) {
                    d.home = team.optString("abbreviation")
                    d.homeName = team.optString("displayName")
                    d.homeScore = score
                } else {
                    d.away = team.optString("abbreviation")
                    d.awayName = team.optString("displayName")
                    d.awayScore = score
                }
            }
        }
        stats(page.optJSONObject("boxscore"), d)
        lineups(page.optJSONArray("rosters"), d)
        events(page.optJSONArray("keyEvents"), d)
        table(page.optJSONObject("standings"), d)
        return d
    }

    private fun number(n: String): Int {
        return try {
            Integer.parseInt(n.jtrim())
        } catch (e: NumberFormatException) {
            0
        }
    }

    private fun stats(box: JSONObject?, d: Data) {
        val teams = box?.optJSONArray("teams")
        val home = HashMap<String, String>()
        val away = HashMap<String, String>()
        var i = 0
        while (teams != null && i < teams.length()) {
            val t = teams.optJSONObject(i)
            val list = t?.optJSONArray("statistics")
            val to = if (t != null && "home" == t.optString("homeAway")) home else away
            var j = 0
            while (list != null && j < list.length()) {
                val s = list.optJSONObject(j)
                if (s != null) to[s.optString("name")] = s.optString("displayValue")
                j++
            }
            i++
        }
        for (shown in STATS_SHOWN) {
            val a = home[shown[0]]
            val b = away[shown[0]]
            if (a == null || b == null) continue
            val s = Stat()
            s.label = shown[1]
            val share = shown[0] == "possessionPct"
            s.home = if (share) percent(a) else a
            s.away = if (share) percent(b) else b
            d.stats.add(s)
        }
    }

    private fun percent(v: String): String {
        return try {
            Math.round(java.lang.Double.parseDouble(v)).toString() + "%"
        } catch (e: NumberFormatException) {
            v
        }
    }

    /** How much of a stat's bar is the home side's, 0 to 1; half when neither has any. Pure. */
    @JvmStatic
    fun share(home: String, away: String): Float {
        val a = value(home)
        val b = value(away)
        return if (a + b <= 0) 0.5f else a / (a + b)
    }

    /** Whether neither side has any of a stat. Pure. */
    @JvmStatic
    fun none(s: Stat): Boolean = value(s.home) + value(s.away) <= 0

    private val PAIR = Regex("(\\d+)([-/:])(\\d+)")

    private fun value(v: String): Float {
        return try {
            val clean = v.replace("%", "").jtrim()
            val two = PAIR.matchEntire(clean) ?: return java.lang.Float.parseFloat(clean)
            // "28:34" is a time; of "8-13" (made and tried, or penalties and their yards) the first is what counts.
            val first = two.groupValues[1].toFloat()
            if (two.groupValues[2] == ":") first + two.groupValues[3].toFloat() / 60 else first
        } catch (e: NumberFormatException) {
            0f
        }
    }

    private fun lineups(rosters: JSONArray?, d: Data) {
        var i = 0
        while (rosters != null && i < rosters.length()) {
            val r = rosters.optJSONObject(i)
            i++
            if (r == null) continue
            val line = if ("home" == r.optString("homeAway")) d.homeLine else d.awayLine
            line.formation = r.optString("formation")
            val list = r.optJSONArray("roster")
            var j = 0
            while (list != null && j < list.length()) {
                val p = list.optJSONObject(j)
                j++
                if (p == null || !p.optBoolean("starter")) continue
                val who = p.optJSONObject("athlete")
                val where = p.optJSONObject("position")
                val out = Player()
                out.number = p.optString("jersey")
                out.name = if (who == null) "" else who.optString("displayName")
                out.position = if (where == null) "" else where.optString("abbreviation")
                line.starters.add(out)
            }
        }
    }

    private fun events(list: JSONArray?, d: Data) {
        var i = 0
        while (list != null && i < list.length()) {
            val e = list.optJSONObject(i)
            i++
            if (e == null) continue
            val type = e.optJSONObject("type")
            val clock = e.optJSONObject("clock")
            val team = e.optJSONObject("team")
            val text = if (type == null) "" else type.optString("text").lowercase()
            val kind: Int
            if (e.optBoolean("scoringPlay") || text.startsWith("goal") || text.startsWith("penalty - scored") || text.startsWith("own goal")) kind = GOAL
            else if (text.contains("yellow")) kind = YELLOW
            else if (text.contains("red card")) kind = RED
            else if (text.startsWith("substitution")) kind = CHANGE
            else continue
            val out = Event()
            out.kind = kind
            out.minute = if (clock == null) "" else clock.optString("displayValue")
            out.home = team != null && team.optString("displayName") == d.homeName
            val people = e.optJSONArray("participants")
            val one = person(people, 0)
            val two = person(people, 1)
            out.who = if (kind == CHANGE && !two.isEmpty()) "$one ↔ $two" else one
            d.events.add(out)
        }
    }

    private fun person(people: JSONArray?, i: Int): String {
        val p = people?.optJSONObject(i)
        val who = p?.optJSONObject("athlete")
        return if (who == null) "" else who.optString("displayName")
    }

    private fun table(standings: JSONObject?, d: Data) {
        val group = if (standings == null) null else first(standings.optJSONArray("groups"))
        val inner = group?.optJSONObject("standings")
        val entries = inner?.optJSONArray("entries")
        var i = 0
        while (entries != null && i < entries.length()) {
            val e = entries.optJSONObject(i)
            i++
            if (e == null) continue
            val stats = HashMap<String, String>()
            val list = e.optJSONArray("stats")
            var j = 0
            while (list != null && j < list.length()) {
                val s = list.optJSONObject(j)
                if (s != null) stats[s.optString("name")] = s.optString("displayValue")
                j++
            }
            val r = Row()
            r.team = e.optString("team")
            r.rank = get(stats, "rank")
            r.played = get(stats, "gamesPlayed")
            r.won = get(stats, "wins")
            r.drawn = get(stats, "ties")
            r.lost = get(stats, "losses")
            r.difference = get(stats, "pointDifferential")
            r.points = get(stats, "points")
            r.mine = r.team == d.homeName || r.team == d.awayName
            d.table.add(r)
        }
    }

    private fun get(stats: Map<String, String>, name: String): String = stats[name] ?: ""

    /** The sections there's something to show in. Pure. */
    @JvmStatic
    fun sections(d: Data): IntArray {
        val all = IntArray(4)
        var n = 0
        if (!d.events.isEmpty()) all[n++] = TIMELINE
        if (!d.stats.isEmpty()) all[n++] = STATS
        if (!d.homeLine.starters.isEmpty() || !d.awayLine.starters.isEmpty()) all[n++] = LINEUPS
        if (!d.table.isEmpty()) all[n++] = TABLE
        return all.copyOf(n)
    }

    /** The first row of a list `count` long showing `room` rows, as far down as asked. Pure. */
    @JvmStatic
    fun top(wanted: Int, room: Int, count: Int): Int = max(0, min(wanted, count - room))

    /** The row of the first of the match's two sides in the table; 0 without one. Pure. */
    @JvmStatic
    fun firstMine(table: List<Row>): Int {
        for (i in table.indices) if (table[i].mine) return i
        return 0
    }

    private val IO: ExecutorService = Executors.newSingleThreadExecutor()

    /** Reads match `event`; `done` runs on another thread, with null when it couldn't. */
    @JvmStatic
    fun load(c: Context, event: String?, done: Consumer<Data?>) {
        IO.execute {
            var d: Data? = null
            try {
                d = parse(JSONObject(LiveScores.text(LiveScores.base() + "soccer/all/summary?event=" + event)))
            } catch (e: Exception) {
                AppLog.w("match centre: " + e.message)
            }
            done.accept(d)
        }
    }
}
