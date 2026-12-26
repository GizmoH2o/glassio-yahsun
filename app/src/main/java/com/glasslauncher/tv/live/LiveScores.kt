package com.glasslauncher.tv.live

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.glasslauncher.tv.data.HaEvents
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Live scores for the teams followed (Settings > Reminders and recordings: Live scores, Goal alerts), from ESPN's
 * public scoreboards (no account). Only while a followed team is on air (the full guide has it now, or a match
 * panel says so) and only while Live TV or a match panel is on screen: the big all-leagues board now and then to find
 * the match, then its league's small board once a minute.
 */
internal class LiveScores private constructor(private val c: Context) {
    /** One match's score, for one followed team. */
    class Score {
        @JvmField var term = ""       // the followed words it's for, folded
        @JvmField var event = ""      // ESPN's event id
        @JvmField var board = ""      // the board it's read from ("soccer/eng.1")
        @JvmField var home = ""       // the teams' short names (MUN, BOU)
        @JvmField var away = ""
        @JvmField var homeName = ""   // and their full ones (the alerts' check of a channel)
        @JvmField var awayName = ""
        @JvmField var homeScore = 0
        @JvmField var awayScore = 0
        @JvmField var state = "pre"   // pre, in or post
        @JvmField var clock = ""      // 63', HT, FT, or the kickoff time
        @JvmField var start = 0L
        @JvmField var endedAt = 0L
        /** When the board last told it. */
        @JvmField var readAt = 0L
        /** Just found (on the big board): its first reading from its own board isn't a goal. */
        @JvmField var fresh = true
        /** Red cards seen so far (-1: not read yet, so the first reading isn't news). */
        @JvmField var reds = -1
        @JvmField var toldHalf = false
        /** Told it's a close game (only once a match). */
        @JvmField var toldClose = false

        /** Football and hockey score goals; the others points or runs. */
        fun goals(): Boolean = board.startsWith("soccer/") || board.startsWith("hockey/")

        /** Whether each score is news: not in basketball, with one every half a minute. */
        fun news(): Boolean = !board.startsWith("basketball/")

        /** MUN 1–0 BOU · 63' */
        fun line(): String {
            return home + " " + homeScore + "–" + awayScore + " " + away + (if (clock.isEmpty()) "" else "  ·  $clock")
        }
    }

    interface Listener {
        fun changed()

        /** A goal (a score going up) for `s`, `forHome`: the home side scored. */
        fun goal(s: Score, forHome: Boolean)

        /** Half-time, full-time or a red card: a line to show. */
        fun news(s: Score, line: String) {}

        /** A match that's close and late (LiveAlerts). */
        fun close(s: Score) {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val io: ExecutorService = Executors.newSingleThreadExecutor()
    private val scores: MutableMap<String, Score> = ConcurrentHashMap()       // by followed words (folded)
    private val listeners: MutableList<Listener> = CopyOnWriteArrayList()
    private val wanted: MutableList<String> = CopyOnWriteArrayList()          // told to look now (a match panel)
    private var foundAt = 0L
    private var running = false

    /** On screen: scores kept up to date (once a minute) while `l` listens. */
    fun watch(l: Listener) {
        if (!listeners.contains(l)) listeners.add(l)
        if (running) return
        running = true
        main.post(tick)
    }

    fun unwatch(l: Listener?) {
        listeners.remove(l)
        if (!listeners.isEmpty()) return
        running = false
        main.removeCallbacks(tick)
    }

    /** Scores from a stand-in (`base` ends in /; "off": ESPN's again), all found ones forgotten. TestHook. */
    fun test(base: String?) {
        BASE = if ("off" == base) ESPN else base
        scores.clear()
        foundAt = 0
        changed()
    }

    /** A followed team's match is on (a match panel): look for its score now. */
    fun want(folded: String) {
        if (!wanted.contains(folded)) wanted.add(folded)
        foundAt = 0
        if (running) {
            main.removeCallbacks(tick)
            main.post(tick)
        }
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            io.execute { refresh() }
            main.postDelayed(this, POLL)
        }
    }

    /** The score for a show (its title, folded, has a followed team's words), or null. */
    fun forTitle(folded: String?): Score? {
        if (scores.isEmpty() || folded == null) return null
        for (s in scores.values) if (LiveNames.of(c, s.term).`in`(folded)) return if (hidden(s.term) || stale(s.state, s.readAt, System.currentTimeMillis())) null else s
        return null
    }

    /** Whether any match is being followed (else nothing to look up). */
    fun any(): Boolean {
        return !scores.isEmpty()
    }

    fun forTerm(folded: String?): Score? {
        val s = scores[folded]
        return if (s == null || hidden(folded) || stale(s.state, s.readAt, System.currentTimeMillis())) null else s
    }

    /** Nothing told about this match: its team is kept spoiler-free, or it's being recorded. */
    private fun quiet(folded: String): Boolean {
        return hidden(folded) || LiveAlerts.recording(c, folded)
    }

    /** A team kept spoiler-free: its score is still read, but shown nowhere and no goal is told. */
    private fun hidden(folded: String?): Boolean {
        return LiveOptions.spoilerFree(c).contains(LiveNames.key(folded))
    }

    // MARK: - Background

    private fun refresh() {
        if (!LiveOptions.scores(c)) {
            if (!scores.isEmpty()) {
                scores.clear()
                changed()
            }
            return
        }
        val now = System.currentTimeMillis()
        // Ended a while ago, or no longer followed: gone.
        val terms = ArrayList<String>()
        for (t in LiveFollow.all(c)) terms.add(Xtream.fold(t))
        for (e in scores.entries) {
            val s = e.value
            if (!terms.contains(e.key) || s.endedAt > 0 && now - s.endedAt > KEEP_ENDED) scores.remove(e.key)
        }
        // Teams on air without a score yet: looked for now and then.
        val look = ArrayList<String>()
        for (t in terms) {
            if (scores.containsKey(t)) continue
            if (wanted.contains(t) || onAir(t, now)) look.add(t)
        }
        wanted.clear()
        var changed = false
        if (!look.isEmpty() && now - foundAt > FIND_EVERY) {
            foundAt = now
            changed = find(look, now)
        }
        // The matches found: their boards, once each.
        val boards = HashMap<String, JSONArray?>()
        for (s in scores.values) {
            if (s.state == "post") continue
            if (s.state == "pre" && s.start - now > 30 * 60_000L) continue     // kick-off still far off
            var events = boards[s.board]
            if (events == null && !boards.containsKey(s.board)) {
                try {
                    events = JSONObject(text(BASE + s.board + "/scoreboard")).optJSONArray("events")
                } catch (e: Exception) {
                    AppLog.w("scores: " + s.board + ": " + e.message)
                }
                boards[s.board] = events
            }
            var i = 0
            while (events != null && i < events.length()) {
                val ev = events.optJSONObject(i++)
                if (ev != null && s.event == ev.optString("id")) {
                    changed = changed or update(s, ev, !s.fresh)
                    s.fresh = false
                    break
                }
            }
        }
        if (changed) changed()
    }

    /** Whether the full guide has a show with these words on now (or starting within a quarter of an hour). */
    private fun onAir(folded: String, now: Long): Boolean {
        return !LiveNames.find(c, LiveNames.of(c, folded), now, now + 15 * 60_000L, 40).isEmpty()
    }

    /** Looks for each team's match of the day on the boards; true when one was found. */
    private fun find(look: MutableList<String>, now: Long): Boolean {
        var any = false
        for (board in BOARDS) {
            if (look.isEmpty()) break
            val events: JSONArray?
            try {
                events = JSONObject(text(BASE + board + "/scoreboard")).optJSONArray("events")
            } catch (e: Exception) {
                AppLog.w("scores: " + board + ": " + e.message)
                continue
            }
            var i = 0
            while (events != null && i < events.length() && !look.isEmpty()) {
                val ev = events.optJSONObject(i++)
                val comp = if (ev == null) null else first(ev.optJSONArray("competitions"))
                val teams = comp?.optJSONArray("competitors") ?: continue
                for (t in 0 until look.size) {
                    val term = look[t]
                    if (!plays(LiveNames.of(c, term), teams)) continue
                    val s = Score()
                    s.term = term
                    s.event = ev!!.optString("id")
                    s.board = board
                    if (board == "soccer/all") s.board = "soccer/" + league(s.event)      // its league's small board
                    update(s, ev, false)
                    if (s.state == "post" && now - s.start > 4 * 3600_000L) continue     // yesterday's
                    scores[term] = s
                    AppLog.w("scores: following " + s.home + " v " + s.away + " (" + s.board + ")")
                    look.removeAt(t)
                    any = true
                    break
                }
            }
        }
        return any
    }

    /** The event's teams, score, state and clock into `s`; with `tell`, a goal is told. True when anything changed. */
    private fun update(s: Score, ev: JSONObject, tell: Boolean): Boolean {
        val comp = first(ev.optJSONArray("competitions"))
        val teams = comp?.optJSONArray("competitors") ?: return false
        s.readAt = System.currentTimeMillis()
        val before = s.line() + s.state
        val oldHome = s.homeScore
        val oldAway = s.awayScore
        val wasLive = s.state == "in"
        val oldState = s.state
        for (i in 0 until teams.length()) {
            val t = teams.optJSONObject(i) ?: continue
            val team = t.optJSONObject("team")
            val name = if (team == null) "" else team.optString("abbreviation", team.optString("shortDisplayName"))
            val score = parse(t.optString("score"))
            val full = if (team == null) "" else team.optString("displayName", name)
            if ("home" == t.optString("homeAway")) {
                s.home = name
                s.homeName = full
                s.homeScore = score
            } else {
                s.away = name
                s.awayName = full
                s.awayScore = score
            }
        }
        val status = ev.optJSONObject("status")
        val type = status?.optJSONObject("type")
        s.state = if (type == null) "pre" else type.optString("state", "pre")
        s.start = `when`(ev.optString("date"))
        if (s.state == "in") {
            val detail = type!!.optString("shortDetail")
            s.clock = if (detail.isEmpty()) status!!.optString("displayClock") else detail
        } else if (s.state == "post") {
            s.clock = type!!.optString("shortDetail", "FT")
            if (s.endedAt == 0L) s.endedAt = System.currentTimeMillis()
        } else {
            s.clock = if (s.start > 0) Ui.time(s.start) else ""
        }
        if (tell && wasLive && s.news() && LiveOptions.goalAlerts(c)) {
            if (s.homeScore > oldHome) goal(s, true)
            else if (s.awayScore > oldAway) goal(s, false)
        }
        if (tell && !quiet(s.term)) {       // Home Assistant (Events: All): once each, whichever process reads it
            val home = if (s.homeName.isEmpty()) s.home else s.homeName
            val away = if (s.awayName.isEmpty()) s.away else s.awayName
            if (wasLive && (s.homeScore > oldHome || s.awayScore > oldAway)) {
                HaEvents.goal(c, "goal:" + s.event + ":" + s.homeScore + "-" + s.awayScore, home, away,
                    s.homeScore, s.awayScore, s.homeScore > oldHome, s.clock)
            }
            if ("pre" == oldState && s.state == "in") {
                HaEvents.match(c, "kickoff:" + s.event, true, home, away, s.homeScore, s.awayScore)
            }
            if (wasLive && s.state == "post") {
                HaEvents.match(c, "full_time:" + s.event, false, home, away, s.homeScore, s.awayScore)
            }
        }
        val half = type != null && halfTime(type.optString("name"), type.optString("shortDetail"))
        if (tell && !quiet(s.term)) {
            if (half && !s.toldHalf && LiveOptions.matchNews(c)) news(s, Ui.tr("Intervalo", "Half-time") + "  ·  " + s.line())
            if (wasLive && s.state == "post" && LiveOptions.matchNews(c)) news(s, Ui.tr("Fim de jogo", "Full-time") + "  ·  " + s.line())
        }
        if (half) s.toldHalf = true
        if (!s.toldClose && LiveAlerts.closeGame(s.state, s.clock, s.homeScore, s.awayScore)) {
            s.toldClose = true
            if (tell && LiveOptions.closeGames(c) && !quiet(s.term)) main.post { for (l in listeners) l.close(s) }
        }
        val details = comp.optJSONArray("details")
        val reds = redCards(details)
        if (tell && s.reds >= 0 && reds > s.reds && !quiet(s.term) && LiveOptions.redCardAlerts(c)) {
            news(s, Ui.tr("Cartão vermelho", "Red card") + "  ·  " + s.line())
        }
        s.reds = reds
        return before != s.line() + s.state
    }

    private fun news(s: Score, line: String) {
        main.post { for (l in listeners) l.news(s, line) }
    }

    private fun changed() {
        main.post { for (l in listeners) l.changed() }
    }

    private fun goal(s: Score, forHome: Boolean) {
        if (quiet(s.term)) return
        main.post { for (l in listeners) l.goal(s, forHome) }
    }

    companion object {
        private const val ESPN = "https://site.api.espn.com/apis/site/v2/sports/"
        /** The boards' address: ESPN's, or a stand-in on the computer (TestHook), in memory only. */
        @Volatile
        private var BASE: String? = ESPN

        /** Where a followed team's match is looked for: football everywhere, then the big American leagues. */
        /** Where the boards are read from now. */
        @JvmStatic
        fun base(): String? {
            return BASE
        }

        private val BOARDS = arrayOf("soccer/all", "football/nfl", "basketball/nba", "hockey/nhl", "baseball/mlb")
        private const val FIND_EVERY = 20 * 60_000L
        private const val POLL = 60_000L
        private const val KEEP_ENDED = 30 * 60_000L

        private var instance: LiveScores? = null

        @JvmStatic
        fun get(c: Context): LiveScores {
            synchronized(this) {
                if (instance == null) instance = LiveScores(c.applicationContext)
                return instance!!
            }
        }

        /** A match on whose board hasn't answered for this long: an old score shown as live would mislead, so none. */
        private const val STALE = 5 * 60_000L

        /** Whether a score can't be trusted any more: a match in play the board hasn't told about lately. Pure. */
        @JvmStatic
        fun stale(state: String?, readAt: Long, now: Long): Boolean {
            return "in" == state && readAt > 0 && now - readAt > STALE
        }

        /** A football match's league (eng.1), from its summary; "all" when it can't tell (the big board then). */
        private fun league(event: String): String {
            try {
                val h = JSONObject(text(BASE + "soccer/all/summary?event=" + event)).optJSONObject("header")
                val slug = if (h == null) "" else if (h.optJSONObject("league") == null) "" else h.optJSONObject("league").optString("slug")
                return if (slug.isEmpty()) "all" else slug
            } catch (e: Exception) {
                return "all"
            }
        }

        /** Whether a team in `teams` is the followed one, under any of its names. */
        @JvmStatic
        fun plays(names: LiveNames.Names, teams: JSONArray): Boolean {
            for (i in 0 until teams.length()) {
                val team = (if (teams.optJSONObject(i) == null) null else teams.optJSONObject(i).optJSONObject("team")) ?: continue
                val full = Xtream.fold(team.optString("displayName"))
                for (key in arrayOf("displayName", "shortDisplayName", "name")) {
                    val n = Xtream.fold(team.optString(key))
                    if (n.length < 3) continue
                    if (names.isTeam(n, full)) return true
                }
            }
            return false
        }

        /** Whether a match's status says half-time. Pure. */
        @JvmStatic
        fun halfTime(name: String?, detail: String?): Boolean {
            return "STATUS_HALFTIME" == name || "HT".equals((detail ?: "").jtrim(), ignoreCase = true)
        }

        /** How many red cards a match's events hold. Pure. */
        @JvmStatic
        fun redCards(details: JSONArray?): Int {
            var n = 0
            var i = 0
            while (details != null && i < details.length()) {
                val d = details.optJSONObject(i++) ?: continue
                val type = d.optJSONObject("type")
                if (d.optBoolean("redCard") || type != null && type.optString("text").lowercase(Locale.ROOT).contains("red card")) n++
            }
            return n
        }

        /** ESPN's times (2026-10-25T14:00Z, seconds or not), in ms; 0 when unreadable. */
        @JvmStatic
        fun `when`(iso: String?): Long {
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

        private fun parse(n: String): Int {
            try {
                return Integer.parseInt(n.jtrim())
            } catch (e: NumberFormatException) {
                return 0
            }
        }

        private fun first(a: JSONArray?): JSONObject? {
            return if (a == null || a.length() == 0) null else a.optJSONObject(0)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun text(url: String?): String {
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
    }
}
