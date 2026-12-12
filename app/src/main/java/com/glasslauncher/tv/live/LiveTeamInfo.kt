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

        fun none(): Boolean {
            return id.isEmpty()
        }
    }

    /** One row of a table. */
    class TableRow {
        @JvmField var rank = 0
        @JvmField var team = ""
        @JvmField var numbers: Array<String> = arrayOf()
        @JvmField var mine = false
    }

    /** One match. */
    class Game {
        @JvmField var start = 0L
        @JvmField var title = ""
        @JvmField var score = ""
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
                if (age < (if (f!!.none()) 7 else 30) * DAY) return f
            }
            val names = LiveNames.of(c, term)
            val out = Found()
            var answered = false
            for (league in LEAGUES) {
                try {
                    val page = JSONObject(text(SITE + league + "/teams"))
                    answered = true
                    val teams = page.optJSONArray("sports").optJSONObject(0).optJSONArray("leagues").optJSONObject(0).optJSONArray("teams")
                    var i = 0
                    while (teams != null && i < teams.length() && out.none()) {
                        val t = if (teams.optJSONObject(i) == null) null else teams.optJSONObject(i).optJSONObject("team")
                        if (t != null && matches(names, t)) {
                            out.league = league
                            out.id = t.optString("id")
                            val logos = t.optJSONArray("logos")
                            out.crest = if (logos == null || logos.length() == 0 || logos.optJSONObject(0) == null) "" else logos.optJSONObject(0).optString("href")
                        }
                        i++
                    }
                } catch (e2: IOException) {
                    AppLog.w("team info: " + league + ": " + e2.message)
                } catch (e2: JSONException) {
                    AppLog.w("team info: " + league + ": " + e2.message)
                } catch (e2: RuntimeException) {
                    AppLog.w("team info: " + league + ": " + e2.message)
                }
                if (!out.none()) break
            }
            if (!answered) return out      // no connection: looked for again next time
            try {
                all.put(term, JSONObject().put("league", out.league).put("id", out.id).put("crest", out.crest).put("at", System.currentTimeMillis()))
                Xtream.write(file(c), all.toString())
            } catch (e3: IOException) {
                AppLog.w("team info: couldn't save")
            } catch (e3: JSONException) {
                AppLog.w("team info: couldn't save")
            }
            return out
        }
    }

    private fun matches(names: LiveNames.Names, team: JSONObject): Boolean {
        val full = Xtream.fold(team.optString("displayName"))
        for (key in arrayOf("displayName", "shortDisplayName", "name")) {
            val n = Xtream.fold(team.optString(key))
            if (n.length >= 3 && names.isTeam(n, full)) return true
        }
        return false
    }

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
            schedule(JSONObject(text(SITE + f.league + "/teams/" + f.id + "/schedule?fixture=true")), out.fixtures, null)
            if (!spoilerFree) live = schedule(JSONObject(text(SITE + f.league + "/teams/" + f.id + "/schedule")), null, out.results)
        } catch (e: IOException) {
            AppLog.w("team info: schedule: " + e.message)
        } catch (e: JSONException) {
            AppLog.w("team info: schedule: " + e.message)
        } catch (e: RuntimeException) {
            AppLog.w("team info: schedule: " + e.message)
        }
        if (spoilerFree) return out
        try {
            standings(JSONObject(text(V2 + f.league + "/standings")), f.id, f.league.startsWith("soccer/"), out)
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

    private const val MAX_GAMES = 5

    /** A schedule's matches into fixtures (the next, soonest first) and results (the last, newest first); the id of one in play. Pure. */
    @JvmStatic
    internal fun schedule(page: JSONObject, fixtures: MutableList<Game>?, results: MutableList<Game>?): String? {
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
            g.title = ev.optString("name")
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

    /** The table the team is in, the rows around it. Pure. */
    @JvmStatic
    internal fun standings(page: JSONObject, id: String, football: Boolean, out: Info) {
        val groups = page.optJSONArray("children")
        var own: JSONObject? = null
        var g = 0
        while (groups != null && g < groups.length() && own == null) {
            val group = groups.optJSONObject(g++)
            val st = group?.optJSONObject("standings")
            val entries = st?.optJSONArray("entries")
            var i = 0
            while (entries != null && i < entries.length()) {
                val team = entries.optJSONObject(i++).optJSONObject("team")
                if (team != null && id == team.optString("id")) own = group
            }
        }
        if (own == null) return
        out.league = own.optString("name")
        out.columns = if (football) arrayOf("P", "GD", "Pts") else arrayOf("W", "L", "Pct")
        val keys = if (football) arrayOf("gamesPlayed", "pointDifferential", "points") else arrayOf("wins", "losses", "winPercent")
        val entries = own.optJSONObject("standings").optJSONArray("entries")
        val rows = ArrayList<TableRow>()
        var mine = -1
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i)
            val r = TableRow()
            val team = e.optJSONObject("team")
            r.team = if (team == null) "" else team.optString("shortDisplayName", team.optString("displayName"))
            r.mine = team != null && id == team.optString("id")
            if (r.mine) mine = i
            r.rank = i + 1
            r.numbers = Array(keys.size) { k -> stat(e.optJSONArray("stats"), keys[k]) }
            val rank = stat(e.optJSONArray("stats"), "rank")
            try {
                if (!rank.isEmpty()) r.rank = Integer.parseInt(rank)
            } catch (ignored: NumberFormatException) {
            }
            rows.add(r)
        }
        val from = Math.max(0, Math.min(mine - 2, rows.size - 5))
        val to = Math.min(rows.size, from + 5)
        out.table.addAll(rows.subList(from, to))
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
            val a = teams.optJSONObject(0)
            val b = teams.optJSONObject(1)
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
            val players = rosters.optJSONObject(i).optJSONArray("roster")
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
            if (i == 0) out.homeLineup = line.toString()
            else out.awayLineup = line.toString()
            i++
        }
    }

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

    private fun read(c: Context): JSONObject {
        val f = file(c)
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
