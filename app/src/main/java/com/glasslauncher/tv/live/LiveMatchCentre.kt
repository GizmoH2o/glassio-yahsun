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
 * A football match's details: score, story, stats, teams and table, from ESPN's public match summary (the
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
        /** What goes under the shirt: the surname, or all of a one-name player's. */
        @JvmField var short: String = ""
        /** Its place in the formation, 1 (the goalkeeper) to 11; 0 not known. */
        @JvmField var place = 0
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
        /** A goal's scorer in short, for under the score. */
        @JvmField var last: String = ""
        @JvmField var ownGoal = false
        /** The minute and the stoppage time in it ("45'+2'" is 45 and 2); -1 when it isn't known. */
        @JvmField var base = -1
        @JvmField var extra = 0
        /** When it was, by the clock on the wall; 0 not known. */
        @JvmField var at = 0L
        /** The score after a goal ("2 – 1"), "" when the goals don't add up to the match's. */
        @JvmField var score: String = ""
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
        @JvmField var logo: String = ""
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
        /** The names in short ("Man United"), the crests, the colours told apart, the kick-off. */
        @JvmField var homeShort: String = ""
        @JvmField var awayShort: String = ""
        @JvmField var homeLogo: String = ""
        @JvmField var awayLogo: String = ""
        @JvmField var homeColor = 0
        @JvmField var awayColor = 0
        @JvmField var start = 0L
        @JvmField val stats: MutableList<Stat> = ArrayList()
        @JvmField val homeLine = Lineup()
        /** Everyone in the two squads: the surname by the name (a one-name player's is all of it). */
        @JvmField val shorts = HashMap<String, String>()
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
            d.start = LiveScores.`when`(comp.optString("date"))
            var homeAlt = 0
            var awayAlt = 0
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
                val logo = team.optString("logo").ifEmpty { first(team.optJSONArray("logos"))?.optString("href") ?: "" }
                val color = LiveMatchCards.colour(team.optString("color"))
                val alt = LiveMatchCards.colour(team.optString("alternateColor"))
                if ("home" == t.optString("homeAway")) {
                    d.home = team.optString("abbreviation")
                    d.homeName = team.optString("displayName")
                    d.homeScore = score
                    d.homeShort = team.optString("shortDisplayName", d.homeName)
                    d.homeLogo = logo
                    d.homeColor = color
                    homeAlt = alt
                } else {
                    d.away = team.optString("abbreviation")
                    d.awayName = team.optString("displayName")
                    d.awayScore = score
                    d.awayShort = team.optString("shortDisplayName", d.awayName)
                    d.awayLogo = logo
                    d.awayColor = color
                    awayAlt = alt
                }
            }
            val two = LiveMatchCards.distinct(d.homeColor, homeAlt, d.awayColor, awayAlt)
            d.homeColor = two[0]
            d.awayColor = two[1]
        }
        stats(page.optJSONObject("boxscore"), d)
        lineups(page.optJSONArray("rosters"), d)
        events(page.optJSONArray("keyEvents"), d)
        scores(d)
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
                val who = p?.optJSONObject("athlete")
                if (who != null) d.shorts[who.optString("displayName")] = who.optString("lastName").ifEmpty { who.optString("displayName") }
                if (p == null || !p.optBoolean("starter")) continue
                val where = p.optJSONObject("position")
                val out = Player()
                out.number = p.optString("jersey")
                out.name = if (who == null) "" else who.optString("displayName")
                out.position = if (where == null) "" else where.optString("abbreviation")
                out.short = if (who == null) "" else who.optString("lastName").ifEmpty { out.name }
                out.place = number(p.optString("formationPlace"))
                line.starters.add(out)
            }
        }
    }

    private fun events(list: JSONArray?, d: Data) {
        var i = 0
        while (list != null && i < list.length()) {
            val e = list.optJSONObject(i)
            i++
            if (e == null || e.optBoolean("shootout")) continue
            val type = e.optJSONObject("type")
            val clock = e.optJSONObject("clock")
            val team = e.optJSONObject("team")
            val text = if (type == null) "" else type.optString("text").lowercase()
            val kind: Int
            // (ESPN's own flag when it has one: a "Goal Disallowed" isn't one.)
            val goal = if (e.has("scoringPlay")) e.optBoolean("scoringPlay")
                else (text.startsWith("goal") || text.startsWith("penalty - scored") || text.startsWith("own goal")) && !text.contains("disallow")
            if (goal) kind = GOAL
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
            out.who = if (kind == CHANGE && !two.isEmpty()) short(d, one) + Ui.tr(" no lugar de ", " for ") + short(d, two) else one
            out.ownGoal = kind == GOAL && (e.optBoolean("ownGoal") || text.startsWith("own goal"))
            out.last = short(d, one)
            LiveMoments.clock(out.minute)?.let { out.base = it[0]; out.extra = it[1] }
            out.at = LiveScores.`when`(e.optString("wallclock"))
            d.events.add(out)
        }
    }

    private fun short(d: Data, name: String): String = d.shorts[name] ?: surname(name)

    /** The last word of a name, or all of a one-word one. Pure. */
    @JvmStatic
    fun surname(name: String): String {
        val words = name.jtrim().jsplit(" ")
        return words[words.size - 1]
    }

    /** Each goal's score as it stood, only when they add up to the match's (a goal missing would make them all wrong). */
    private fun scores(d: Data) {
        val goals = d.events.filter { it.kind == GOAL }
        if (goals.count { it.home } != d.homeScore || goals.size - goals.count { it.home } != d.awayScore) return
        var home = 0
        var away = 0
        for (g in goals) {
            if (g.home) home++ else away++
            g.score = "$home – $away"
        }
    }

    /** A line of the story: an event, or half-time (`event` null) with the score then ("" not known). */
    class Line(@JvmField val event: Event?, @JvmField val score: String)

    /** The story, the latest first, half-time between its halves once the second has something in it or it's over. Pure. */
    @JvmStatic
    fun story(d: Data): List<Line> {
        val out = ArrayList<Line>()
        var home = 0
        var away = 0
        var halved = false
        val sums = d.events.none { it.kind == GOAL && it.score.isEmpty() }
        for (e in d.events) {
            if (!halved && e.base > 45) {
                out.add(Line(null, if (sums) "$home – $away" else ""))
                halved = true
            }
            if (e.kind == GOAL) if (e.home) home++ else away++
            out.add(Line(e, e.score))
        }
        out.reverse()
        return out
    }

    /** A side's scorers for under its name: "Brandt 12, 84, Osei 63". Pure. */
    @JvmStatic
    fun scorers(d: Data, home: Boolean): String {
        val by = LinkedHashMap<String, MutableList<String>>()
        for (e in d.events) {
            if (e.kind != GOAL || e.home != home || e.last.isEmpty()) continue
            by.getOrPut(e.last + (if (e.ownGoal) " (OG)" else "")) { ArrayList() }.add(e.minute.replace("'", ""))
        }
        return by.entries.joinToString(", ") { it.key + " " + it.value.joinToString(", ") }
    }

    private val DIGITS = Regex("\\d+")

    /** How far up the pitch a position is, from ESPN's letters ("CD-L", "AM", "F"). */
    private fun depth(p: Player): Float {
        val s = p.position.substringBefore('-')
        return when {
            p.place == 1 || s == "G" || s == "GK" -> 0f
            s == "SW" || s == "CD" || s == "CB" -> 1f
            s == "LB" || s == "RB" || s == "D" -> 1.2f
            s == "LWB" || s == "RWB" || s == "WB" -> 1.4f
            s == "DM" -> 2f
            s == "AM" -> 4f
            s.endsWith("M") -> 3f
            s == "CF" || s == "LF" || s == "RF" || s == "LW" || s == "RW" || s == "SS" -> 5f
            s == "F" || s == "ST" || s == "S" -> 5.5f
            else -> 3f
        }
    }

    /** How far to the left of the pitch it is, as its own side attacks: 0 the left touchline, 4 the right. */
    private fun side(p: Player): Int {
        val s = p.position.substringBefore('-')
        return when {
            s.length > 1 && s.startsWith("L") -> 0
            p.position.endsWith("-L") -> 1
            p.position.endsWith("-R") -> 3
            s.length > 1 && s.startsWith("R") -> 4
            else -> 2
        }
    }

    /**
     * A side's eleven in its rows, the goalkeeper first, each from its left to its right as it attacks: by its formation
     * ("4-3-3"), or by position when that doesn't add up to the players there are. Pure.
     */
    @JvmStatic
    fun rows(line: Lineup): List<List<Player>> {
        if (line.starters.isEmpty()) return emptyList()
        val all = line.starters.sortedBy { depth(it) }
        val counts = DIGITS.findAll(line.formation).map { it.value.toInt() }.toList()
        val out = ArrayList<List<Player>>()
        if (counts.size in 2..5 && counts.all { it in 1..6 } && counts.sum() == all.size - 1) {
            out.add(all.subList(0, 1))
            var at = 1
            for (n in counts) {
                out.add(all.subList(at, at + n).sortedBy { side(it) })
                at += n
            }
            return out
        }
        for (row in all.groupBy { if (depth(it) == 0f) 0 else if (depth(it) < 2f) 1 else if (depth(it) < 5f) 2 else 3 }.values)
            for (part in row.sortedBy { side(it) }.chunked(5)) out.add(part)
        return out
    }

    private fun person(people: JSONArray?, i: Int): String {
        val p = people?.optJSONObject(i)
        val who = p?.optJSONObject("athlete")
        return if (who == null) "" else who.optString("displayName")
    }

    private fun table(standings: JSONObject?, d: Data) {
        // The group either side is in (a cup has several), else the first.
        val groups = standings?.optJSONArray("groups")
        var entries: JSONArray? = null
        for (g in 0 until (groups?.length() ?: 0)) {
            val list = groups!!.optJSONObject(g)?.optJSONObject("standings")?.optJSONArray("entries") ?: continue
            if (entries == null) entries = list
            if ((0 until list.length()).any { val t = list.optJSONObject(it)?.optString("team"); t == d.homeName || t == d.awayName }) {
                entries = list
                break
            }
        }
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
            val logos = e.opt("logo")
            val id = e.optString("id")
            r.logo = (logos as? String) ?: first(logos as? JSONArray ?: e.optJSONArray("logos"))?.optString("href")
                ?: if (id.matches(DIGITS)) "https://a.espncdn.com/i/teamlogos/soccer/500/$id.png" else ""
            d.table.add(r)
        }
    }

    private fun get(stats: Map<String, String>, name: String): String = stats[name] ?: ""

    /** Where a side is in the table ("" when it isn't in it). Pure. */
    @JvmStatic
    fun rank(d: Data, home: Boolean): String = d.table.firstOrNull { it.team == (if (home) d.homeName else d.awayName) }?.rank ?: ""

    /** The sections there's something to show in: before kick-off, only the teams and the table. Pure. */
    @JvmStatic
    fun sections(d: Data): IntArray {
        val all = IntArray(4)
        var n = 0
        if (d.state != "pre" && !d.events.isEmpty()) all[n++] = TIMELINE
        if (d.state != "pre" && !d.stats.isEmpty()) all[n++] = STATS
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

    /** The table's first row as it opens: a little over the first of the two sides, with the second in it too when both fit. Pure. */
    @JvmStatic
    fun opensAt(table: List<Row>, room: Int): Int {
        val one = firstMine(table)
        val last = table.indexOfLast { it.mine }
        return top(max(0, min(one, max(one - 2, last - room + 1))), room, table.size)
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
