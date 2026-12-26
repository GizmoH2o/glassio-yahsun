package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Locale
import java.util.TimeZone

/**
 * What ESPN's public pages know about a followed team: its crest, league table, results and fixtures, and its match's
 * stats and lineups. Read when its page opens. A team kept spoiler-free gets its crest and fixtures, nothing that gives
 * a result away.
 */
object LiveTeamInfo {
    private const val SITE = "https://site.api.espn.com/apis/site/v2/sports/"
    private const val V2 = "https://site.api.espn.com/apis/v2/sports/"
    /** Where a team is looked for. */
    private val LEAGUES = arrayOf("soccer/eng.1", "soccer/esp.1", "soccer/ger.1", "soccer/ita.1", "soccer/fra.1",
        "soccer/sco.1", "soccer/por.1", "soccer/ned.1", "soccer/eng.2", "soccer/usa.1", "football/nfl", "basketball/nba",
        "hockey/nhl", "baseball/mlb")
    private const val DAY = 24 * 3600_000L

    /** A team as found: what its pages are asked with. */
    class Found {
        @JvmField var league = ""
        @JvmField var id = ""
        @JvmField var crest = ""
        /** Its colour, dark enough for white words (ARGB); 0 not known. */
        @JvmField var color = 0

        fun none(): Boolean {
            return id.isEmpty()
        }
    }

    /** One row of a table; [rank] 0: a heading, a conference's name in [team]. */
    class TableRow {
        @JvmField var rank = 0
        @JvmField var team = ""
        @JvmField var numbers: Array<String> = arrayOf()
        @JvmField var mine = false
    }

    /** One match. */
    class Game {
        @JvmField var start = 0L
        /** Its time is set; else only its day is (the service gives midnight there). */
        @JvmField var timed = true
        @JvmField var title = ""
        @JvmField var score = ""
        /** The team it's played against, in short; "" when not known. */
        @JvmField var other = ""
        /** At their own ground. */
        @JvmField var home = false
        /** Their own goals (or points) then the others' ("3–0"), and how it went: 1 won, 0 drawn, -1 lost. */
        @JvmField var own = ""
        @JvmField var won = 0
    }

    /** One line of a match's stats, each team's. */
    class Stat {
        @JvmField var name = ""
        @JvmField var home = ""
        @JvmField var away = ""
    }

    /** A team's page. */
    class Info {
        @JvmField var crest = ""
        @JvmField var league = ""
        @JvmField var homeName = ""
        @JvmField var awayName = ""
        @JvmField var homeLineup = ""
        @JvmField var awayLineup = ""
        @JvmField var columns: Array<String> = arrayOf()
        @JvmField val table: MutableList<TableRow> = ArrayList()
        @JvmField val results: MutableList<Game> = ArrayList()
        @JvmField val fixtures: MutableList<Game> = ArrayList()
        @JvmField val stats: MutableList<Stat> = ArrayList()
    }

    // MARK: - Finding the team

    /** The team as saved on the TV (no network), or null when it was never looked for. */
    @JvmStatic
    fun saved(c: Context, term: String): Found? {
        val e = read(c).optJSONObject(term) ?: return null
        val f = Found()
        f.league = e.optString("league")
        f.id = e.optString("id")
        f.crest = e.optString("crest")
        f.color = e.optInt("color")
        return f
    }

    /** The team: as saved, or looked for through the leagues (a month kept; a week when it isn't a team). Background thread. */
    @JvmStatic
    fun find(c: Context, term: String): Found {
        synchronized(this) {
            val all = read(c)
            val e = all.optJSONObject(term)
            if (e != null) {
                val f = saved(c, term)
                val age = System.currentTimeMillis() - e.optLong("at")
                if (age < (if (f!!.none()) 7 else 30) * DAY && (f.none() || f.color != 0)) return f
            }
            val names = LiveNames.of(c, term)
            val out = Found()
            var answered = false
            for (league in LEAGUES) {
                val teams = listed(c, league)
                if (teams.isEmpty()) continue
                answered = true
                val at = teams.firstOrNull { matches(names, it) } ?: continue
                out.league = league
                out.id = at.id
                out.crest = at.crest
                out.color = at.color
                break
            }
            // No connection: looked for again next time, what's known kept till then.
            if (!answered) return if (e != null) saved(c, term)!! else out
            try {
                all.put(term, JSONObject().put("league", out.league).put("id", out.id).put("crest", out.crest).put("color", out.color).put("at", System.currentTimeMillis()))
                Xtream.write(file(c), all.toString())
            } catch (e3: IOException) {
                AppLog.w("team info: couldn't save")
            } catch (e3: JSONException) {
                AppLog.w("team info: couldn't save")
            }
            return out
        }
    }

    private fun matches(names: LiveNames.Names, team: Listed): Boolean {
        val full = Xtream.fold(team.name)
        for (n in arrayOf(full, Xtream.fold(team.short), Xtream.fold(team.nick))) if (n.length >= 3 && names.isTeam(n, full)) return true
        return false
    }

    // MARK: - A league's teams

    /** A team of a league, as listed: its names, its colour (ARGB, dark enough for white words) and its crest. */
    class Listed {
        @JvmField var id = ""
        @JvmField var name = ""
        @JvmField var short = ""
        @JvmField var nick = ""
        @JvmField var color = 0
        @JvmField var crest = ""
    }

    private val lists: MutableMap<String, List<Listed>> = HashMap()

    /** A league's teams as saved on the TV ("soccer/eng.1"), without asking for them; empty when they never were. */
    @JvmStatic
    fun listedSaved(c: Context, league: String): List<Listed> {
        synchronized(lists) {
            lists[league]?.let { return it }
            val e = read(teamsFile(c)).optJSONObject(league) ?: return emptyList()
            return try { teams(e) } catch (x: JSONException) { emptyList() }
        }
    }

    /** A league's teams: as saved (a month kept), else asked for. Empty with no connection. Background thread. */
    @JvmStatic
    fun listed(c: Context, league: String): List<Listed> {
        if (league.isEmpty()) return emptyList()
        synchronized(lists) {
            val had = listedSaved(c, league)
            val at = read(teamsFile(c)).optJSONObject(league)?.optLong("at") ?: 0
            if (had.isNotEmpty() && System.currentTimeMillis() - at < 30 * DAY) { lists[league] = had; return had }
            try {
                val page = JSONObject(text(SITE + league + "/teams"))
                val got = teams(page)
                if (got.isEmpty()) return had
                val all = read(teamsFile(c))
                all.put(league, slim(page).put("at", System.currentTimeMillis()))
                Xtream.write(teamsFile(c), all.toString())
                lists[league] = got
                return got
            } catch (e: IOException) {
                AppLog.w("team info: " + league + ": " + e.message)
            } catch (e: JSONException) {
                AppLog.w("team info: " + league + ": " + e.message)
            } catch (e: RuntimeException) {
                AppLog.w("team info: " + league + ": " + e.message)
            }
            return had
        }
    }

    /** The teams of a league's page (ESPN's own, or as [slim] keeps it). Pure. */
    @JvmStatic
    internal fun teams(page: JSONObject): List<Listed> {
        val list = page.optJSONArray("teams") ?: first(first(page.optJSONArray("sports"))?.optJSONArray("leagues"))?.optJSONArray("teams") ?: return emptyList()
        val out = ArrayList<Listed>()
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i)?.let { it.optJSONObject("team") ?: it } ?: continue
            val o = Listed()
            o.id = t.optString("id")
            o.name = t.optString("displayName")
            o.short = t.optString("shortDisplayName", o.name)
            o.nick = t.optString("name")
            o.color = color(t.optString("color"), t.optString("alternateColor"))
            o.crest = first(t.optJSONArray("logos"))?.optString("href") ?: ""
            if (o.id.isNotEmpty() && o.name.isNotEmpty()) out.add(o)
        }
        return out
    }

    /** What of a league's page is kept on the TV: its teams' names, colours and crests. */
    private fun slim(page: JSONObject): JSONObject {
        val out = JSONArray()
        val list = first(first(page.optJSONArray("sports"))?.optJSONArray("leagues"))?.optJSONArray("teams") ?: JSONArray()
        for (i in 0 until list.length()) {
            val t = list.optJSONObject(i)?.optJSONObject("team") ?: continue
            val o = JSONObject()
            for (k in arrayOf("id", "displayName", "shortDisplayName", "name", "color", "alternateColor")) o.put(k, t.optString(k))
            o.put("logos", JSONArray().put(JSONObject().put("href", first(t.optJSONArray("logos"))?.optString("href") ?: "")))
            out.put(o)
        }
        return JSONObject().put("teams", out)
    }

    /** A team's colour as a card's ground: its own, its second one when the first is near black, else slate. Pure. */
    @JvmStatic
    internal fun color(main: String, other: String): Int {
        for (hex in arrayOf(main, other)) {
            val v = LiveMatchCards.colour(hex)
            if (v == 0 || LiveMatchCards.dark(v)) continue
            val g = SportDay.ground(v)
            if (!LiveMatchCards.dark(g)) return g
        }
        return SLATE
    }

    private val SLATE = 0xFF343842.toInt()

    private fun teamsFile(c: Context): File = File(c.applicationContext.filesDir, "live-league-teams.json")

    // MARK: - Its page

    /** Everything for its page; empty for a show or when nothing answers. Background thread. */
    @JvmStatic
    fun info(c: Context, term: String): Info {
        val out = Info()
        val f = find(c, term)
        if (f.none()) return out
        out.crest = f.crest
        val spoilerFree = LiveOptions.spoilerFree(c).contains(LiveNames.key(term))
        var live: String? = null
        try {
            schedule(JSONObject(text(SITE + f.league + "/teams/" + f.id + "/schedule?fixture=true")), f.id, out.fixtures, null)
            if (!spoilerFree) live = schedule(JSONObject(text(SITE + f.league + "/teams/" + f.id + "/schedule")), f.id, null, out.results)
        } catch (e: IOException) {
            AppLog.w("team info: schedule: " + e.message)
        } catch (e: JSONException) {
            AppLog.w("team info: schedule: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("team info: schedule: " + e.message)
        }
        if (spoilerFree) return out
        try {
            standings(JSONObject(text(V2 + f.league + "/standings")), f.id, f.league, out)
        } catch (e: IOException) {
            AppLog.w("team info: standings: " + e.message)
        } catch (e: JSONException) {
            AppLog.w("team info: standings: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("team info: standings: " + e.message)
        }
        if (live != null) {
            try {
                summary(JSONObject(text(SITE + f.league + "/summary?event=" + live)), out)
            } catch (e: IOException) {
                AppLog.w("team info: summary: " + e.message)
            } catch (e: JSONException) {
                AppLog.w("team info: summary: " + e.message)
            } catch (e: RuntimeException) {
                AppLog.w("team info: summary: " + e.message)
            }
        }
        return out
    }

    private const val MAX_GAMES = 10

    /** A schedule's matches into fixtures (the next, soonest first) and results (the last, newest first); the id of one in play. Pure. */
    @JvmStatic
    internal fun schedule(page: JSONObject, id: String, fixtures: MutableList<Game>?, results: MutableList<Game>?): String? {
        val events = page.optJSONArray("events")
        var live: String? = null
        val past = ArrayList<Game>()
        val ahead = ArrayList<Game>()
        var i = 0
        while (events != null && i < events.length()) {
            val ev = events.optJSONObject(i++)
            val comp = (if (ev == null) null else first(ev.optJSONArray("competitions"))) ?: continue
            val type = if (comp.optJSONObject("status") == null) null else comp.optJSONObject("status").optJSONObject("type")
            val state = if (type == null) "pre" else type.optString("state", "pre")
            if ("in" == state) live = ev!!.optString("id")
            val g = Game()
            g.start = `when`(ev!!.optString("date"))
            g.timed = ev.optBoolean("timeValid", comp.optBoolean("timeValid", true))
            g.title = ev.optString("name")
            sides(comp.optJSONArray("competitors"), id, g)
            if ("pre" == state) {
                ahead.add(g)
            } else if ("post" == state) {
                g.score = score(comp.optJSONArray("competitors"))
                past.add(g)
            }
        }
        Collections.sort(ahead) { a, b -> java.lang.Long.compare(a.start, b.start) }
        Collections.sort(past) { a, b -> java.lang.Long.compare(b.start, a.start) }
        fixtures?.addAll(ahead.subList(0, Math.min(MAX_GAMES, ahead.size)))
        results?.addAll(past.subList(0, Math.min(MAX_GAMES, past.size)))
        return live
    }

    /** Who it's against, where, and how it went for the team [id]. */
    private fun sides(teams: JSONArray?, id: String, g: Game) {
        var mine: JSONObject? = null
        var them: JSONObject? = null
        for (i in 0 until (teams?.length() ?: 0)) {
            val t = teams!!.optJSONObject(i) ?: continue
            if (id == t.optJSONObject("team")?.optString("id")) mine = t else them = t
        }
        if (mine == null || them == null) return
        g.other = name(them)
        g.home = "home" == mine.optString("homeAway")
        val a = points(mine)
        val b = points(them)
        if (a.isEmpty() || b.isEmpty()) return
        g.own = "$a–$b"
        val x = a.toDoubleOrNull() ?: 0.0
        val y = b.toDoubleOrNull() ?: 0.0
        g.won = if (mine.optBoolean("winner")) 1 else if (them.optBoolean("winner")) -1 else x.compareTo(y)
    }

    private fun points(t: JSONObject): String {
        val sc = t.opt("score")
        return if (sc is JSONObject) sc.optString("displayValue") else sc?.toString() ?: ""
    }

    /** ARS 2–1 CHE, home first. */
    private fun score(teams: JSONArray?): String {
        var home = ""
        var away = ""
        var hs = ""
        var aws = ""
        var i = 0
        while (teams != null && i < teams.length()) {
            val t = teams.optJSONObject(i++) ?: continue
            val team = t.optJSONObject("team")
            val name = if (team == null) "" else team.optString("abbreviation")
            val sc = t.opt("score")
            val n = if (sc is JSONObject) sc.optString("displayValue") else if (sc == null) "" else sc.toString()
            if ("home" == t.optString("homeAway")) {
                home = name
                hs = n
            } else {
                away = name
                aws = n
            }
        }
        return "$home $hs–$aws $away"
    }

    /** What a table's columns are called, and ESPN's name for each. */
    private fun columns(league: String): Array<Pair<String, String>> = when {
        league.startsWith("soccer/") -> arrayOf("Played" to "gamesPlayed", "Won" to "wins", "Drawn" to "ties", "Lost" to "losses", "GD" to "pointDifferential", "Pts" to "points")
        league.startsWith("hockey/") -> arrayOf("Played" to "gamesPlayed", "Won" to "wins", "Lost" to "losses", "OT" to "otLosses", "Pts" to "points")
        else -> arrayOf("Won" to "wins", "Lost" to "losses", "Pct" to "winPercent")
    }

    /** The whole table the team [id] is in; every table of the league, each under its name, for no team ("" [id]). Pure. */
    @JvmStatic
    internal fun standings(page: JSONObject, id: String, league: String, out: Info) {
        val groups = page.optJSONArray("children") ?: return
        val cols = columns(league)
        val all = ArrayList<Pair<String, List<TableRow>>>()
        for (g in 0 until groups.length()) {
            val group = groups.optJSONObject(g) ?: continue
            val entries = group.optJSONObject("standings")?.optJSONArray("entries") ?: continue
            val rows = ArrayList<TableRow>()
            for (i in 0 until entries.length()) {
                val e = entries.optJSONObject(i) ?: continue
                val r = TableRow()
                r.team = name(e)
                r.mine = id.isNotEmpty() && id == e.optJSONObject("team")?.optString("id")
                val stats = e.optJSONArray("stats")
                r.rank = (stat(stats, "rank").ifEmpty { stat(stats, "playoffSeed") }).toIntOrNull()?.takeIf { it > 0 } ?: (i + 1)
                r.numbers = Array(cols.size) { k -> stat(stats, cols[k].second) }
                rows.add(r)
            }
            rows.sortBy { it.rank }
            if (rows.isNotEmpty()) all.add(group.optString("name") to rows)
        }
        val shown = if (id.isEmpty()) all else all.filter { g -> g.second.any { it.mine } }.take(1)
        if (shown.isEmpty()) return
        out.league = shown[0].first
        out.columns = Array(cols.size) { cols[it].first }
        for ((name, rows) in shown) {
            if (shown.size > 1) out.table.add(TableRow().also { it.team = name })
            out.table.addAll(rows)
        }
    }

    /** A league's table ("soccer/eng.1"); nothing for one without. Background thread. */
    @JvmStatic
    fun table(league: String): Info {
        val out = Info()
        if (league.isEmpty()) return out
        try {
            standings(JSONObject(text(V2 + league + "/standings")), "", league, out)
        } catch (e: IOException) {
            AppLog.w("team info: standings: " + e.message)
        } catch (e: JSONException) {
            AppLog.w("team info: standings: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("team info: standings: " + e.message)
        }
        return out
    }

    private val ahead: MutableMap<String, Pair<Long, List<Game>>> = HashMap()

    /** A team's next matches, beyond what the guide has yet; an hour kept. Empty for anything else. Background thread. */
    @JvmStatic
    fun fixtures(c: Context, term: String): List<Game> {
        val f = saved(c, term) ?: return emptyList()
        if (f.none()) return emptyList()
        val now = System.currentTimeMillis()
        synchronized(ahead) { ahead[term]?.let { if (now - it.first < 3600_000L) return it.second } }
        val out = ArrayList<Game>()
        try {
            schedule(JSONObject(text(SITE + f.league + "/teams/" + f.id + "/schedule?fixture=true")), f.id, out, null)
        } catch (e: IOException) {
            return emptyList()
        } catch (e: JSONException) {
            AppLog.w("team info: fixtures: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("team info: fixtures: " + e.message)
        }
        synchronized(ahead) { ahead[term] = now to out }
        return out
    }

    private fun stat(stats: JSONArray?, key: String): String {
        var i = 0
        while (stats != null && i < stats.length()) {
            val s = stats.optJSONObject(i++)
            if (s != null && key == s.optString("name")) return s.optString("displayValue")
        }
        return ""
    }

    private const val MAX_STATS = 6

    /** A match's stats and starting lineups. Pure. */
    @JvmStatic
    internal fun summary(page: JSONObject, out: Info) {
        val box = page.optJSONObject("boxscore")
        val teams = box?.optJSONArray("teams")
        if (teams != null && teams.length() == 2) {
            // American sports list the away side first: each says where it plays.
            val swap = away(teams.optJSONObject(0))
            val a = teams.optJSONObject(if (swap) 1 else 0)
            val b = teams.optJSONObject(if (swap) 0 else 1)
            out.homeName = name(a)
            out.awayName = name(b)
            val sa = a.optJSONArray("statistics")
            val sb = b.optJSONArray("statistics")
            var i = 0
            while (sa != null && sb != null && i < sa.length() && out.stats.size < MAX_STATS) {
                val s = sa.optJSONObject(i++)
                if (s == null || s.optString("label").isEmpty()) continue
                val st = Stat()
                st.name = s.optString("label")
                st.home = s.optString("displayValue")
                st.away = stat(sb, s.optString("name"))
                out.stats.add(st)
            }
        }
        val rosters = page.optJSONArray("rosters")
        var i = 0
        while (rosters != null && i < rosters.length() && i < 2) {
            val side = rosters.optJSONObject(i)
            val home = if (side?.optString("homeAway").isNullOrEmpty()) i == 0 else !away(side)
            val players = side?.optJSONArray("roster")
            val line = StringBuilder()
            var p = 0
            while (players != null && p < players.length()) {
                val pl = players.optJSONObject(p++)
                if (pl == null || !pl.optBoolean("starter")) continue
                val who = pl.optJSONObject("athlete")
                val n = if (who == null) "" else who.optString("shortName", who.optString("displayName"))
                if (n.isEmpty()) continue
                if (line.length > 0) line.append(", ")
                line.append(n)
            }
            if (home) out.homeLineup = line.toString()
            else out.awayLineup = line.toString()
            i++
        }
    }

    private fun away(side: JSONObject?): Boolean = side?.optString("homeAway") == "away"

    private fun name(t: JSONObject?): String {
        val team = t?.optJSONObject("team")
        return if (team == null) "" else team.optString("shortDisplayName", team.optString("displayName"))
    }

    private fun first(a: JSONArray?): JSONObject? {
        return if (a == null || a.length() == 0) null else a.optJSONObject(0)
    }

    /** ESPN's times (2026-10-25T14:00Z, seconds or not), in ms; 0 when unreadable. */
    private fun `when`(iso: String): Long {
        for (f in arrayOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")) {
            try {
                val d = SimpleDateFormat(f, Locale.ROOT)
                d.timeZone = TimeZone.getTimeZone("UTC")
                return d.parse(iso).time
            } catch (ignored: ParseException) {
            } catch (ignored: RuntimeException) {
            }
        }
        return 0
    }

    @Throws(IOException::class)
    private fun text(url: String): String {
        val h = URL(url).openConnection() as HttpURLConnection
        h.connectTimeout = 10_000
        h.readTimeout = 20_000
        h.setRequestProperty("User-Agent", "GlassioLive")
        try {
            h.inputStream.use { input ->
                if (h.responseCode != 200) throw IOException("HTTP " + h.responseCode)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                return out.toString("UTF-8")
            }
        } finally {
            h.disconnect()
        }
    }

    private fun read(c: Context): JSONObject = read(file(c))

    private fun read(f: File): JSONObject {
        if (!f.exists()) return JSONObject()
        try {
            FileInputStream(f).use { input -> return JSONObject(Xtream.read(input)) }
        } catch (e: IOException) {
            return JSONObject()
        } catch (e: JSONException) {
            return JSONObject()
        }
    }

    private fun file(c: Context): File {
        return File(c.applicationContext.filesDir, "live-teams.json")
    }
}
