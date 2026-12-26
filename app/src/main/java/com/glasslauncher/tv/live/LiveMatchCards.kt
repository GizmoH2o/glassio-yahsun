package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Match cards (Settings › Home › Match cards): a card whose show is a match ("Atalanta v Kairat") drawn in its teams'
 * colours with their crests, and its score. The day's matches come from ESPN's public boards (the ones Live scores
 * reads), read now and then while a page with cards is open: every ten minutes, every minute while one is being played.
 * A show is that match when both of its sides are its two teams, by any of their names.
 */
object LiveMatchCards {
    /** A match on the boards: its teams (names, crests, colours) and how it stands. */
    class Match {
        @JvmField var homeName = ""
        @JvmField var awayName = ""
        @JvmField var home = ""
        @JvmField var away = ""
        /** The names in short ("Lakers", "Man United"), for a small card. */
        @JvmField var homeShort = ""
        @JvmField var awayShort = ""
        @JvmField var homeLogo = ""
        @JvmField var awayLogo = ""
        /** The colours to draw each half in (ARGB), told apart from each other (distinct()). */
        @JvmField var homeColor = 0
        @JvmField var awayColor = 0
        @JvmField var homeScore = 0
        @JvmField var awayScore = 0
        /** pre, in or post; the clock (63', HT, FT) or the kick-off time. */
        @JvmField var state = "pre"
        @JvmField var clock = ""
        @JvmField var start = 0L
        /** Put off or called off: its time says nothing. */
        @JvmField var off = false
        /** The board it's on (BOARDS). */
        @JvmField var board = ""
        /** A team kept spoiler-free plays: no score shown. */
        @JvmField var quiet = false
        /** Its league: ESPN's id, its name ("LALIGA", "NFL") and logo; "" when not known. */
        @JvmField var leagueId = ""
        @JvmField var league = ""
        @JvmField var leagueLogo = ""
        /** Every name of each team, as compared (folded, without club words). */
        @JvmField val homeKeys: MutableList<String> = ArrayList()
        @JvmField val awayKeys: MutableList<String> = ArrayList()

        /** Both crests: the card can be drawn (else it stays as it was). */
        fun drawable(): Boolean {
            return !homeLogo.isEmpty() && !awayLogo.isEmpty()
        }

        /** The pill: 2–1 · 63', FT 4–4, or Starts 7:30 PM; "" when it would give a spoiler-free match away. */
        fun pill(): String {
            if (state == "pre") return if (start > 0) Ui.tr("Começa ", "Starts ") + Ui.time(start) else ""
            if (quiet) return ""
            if (state == "post") return if (clock.isEmpty()) "$homeScore–$awayScore" else "$clock $homeScore–$awayScore"
            return "$homeScore–$awayScore" + (if (clock.isEmpty()) "" else " · $clock")
        }
    }

    private val BOARDS = arrayOf("soccer/all", "football/nfl", "basketball/nba", "hockey/nhl", "baseball/mlb",
        // College and women's games, and rugby's leagues (by ESPN's id): Premiership, URC, Top 14, Super Rugby,
        // Champions Cup, Six Nations.
        "football/college-football", "basketball/mens-college-basketball", "basketball/wnba",
        "rugby/267979", "rugby/270557", "rugby/270559", "rugby/242041", "rugby/271937", "rugby/180659")
    private const val EVERY = 10 * 60_000L
    private const val LIVE_EVERY = 60_000L
    @Volatile
    private var matches: List<Match> = ArrayList()
    private var readAt = 0L
    /** ESPN's soccer leagues: each league's id to its short name and logo. */
    private const val LEAGUES = "https://site.web.api.espn.com/apis/site/v2/leagues/dropdown?sport=soccer&limit=300"
    @Volatile
    private var soccerLeagues: Map<String, Array<String>> = HashMap()
    private var leaguesAt = 0L

    /** Days of boards read around today: the catch-up's past days, today, and the guide's days ahead. */
    const val DAYS_BACK = 3
    const val DAYS_AHEAD = 2
    /** Each board's day as read: "board|yyyyMMdd" to {when it was read (Long), its matches}. */
    private val days: MutableMap<String, Array<Any>> = HashMap()

    /**
     * The boards read again when it's time (background thread); true when any was. Today's every ten minutes (every
     * minute while a match is on), the days ahead every hour, the past days once (each kept half a day).
     */
    @JvmStatic
    fun refresh(c: Context): Boolean {
        synchronized(this) {
            val now = System.currentTimeMillis()
            var playing = false
            for (m in matches) if (m.state == "in") playing = true
            if (now - readAt < (if (playing) LIVE_EVERY else 60_000L)) return false
            readAt = now
            // Soccer's leagues (their names and logos), read once a day: the boards give only each match's league id.
            if (soccerLeagues.isEmpty() || now - leaguesAt > 24 * 3600_000L) {
                try {
                    val l = leagues(LiveScores.text(LEAGUES))
                    if (!l.isEmpty()) {
                        soccerLeagues = l
                        leaguesAt = now
                    }
                } catch (e: Exception) {
                    AppLog.w("match cards: leagues: " + e.message)
                }
            }
            var read = false
            var failed = 0     // in a row: three, and the internet is down (each try can take half a minute): next time
            val wanted = HashSet<String>()
            boards@ for (board in BOARDS) {
                val own = boardLeague(board)
                for (d in -DAYS_BACK..DAYS_AHEAD) {
                    val day = day(now + d * 86_400_000L)
                    val key = "$board|$day"
                    wanted.add(key)
                    val got = days[key]
                    val every = if (d == 0) (if (playing) LIVE_EVERY else EVERY) else if (d < 0) 12 * 3600_000L else 3600_000L
                    if (got != null && now - (got[0] as Long) < every) continue
                    val list = ArrayList<Match>()
                    try {
                        val json = JSONObject(LiveScores.text(LiveScores.base() + board + "/scoreboard?dates=" + day))
                        val events = json.optJSONArray("events")
                        val named = boardLeagueOf(json)
                        val ownHere = named ?: own
                        var i = 0
                        while (events != null && i < events.length()) {
                            val m = read(events.optJSONObject(i++)) ?: continue
                            val l = ownHere ?: soccerLeagues[m.leagueId]
                            if (l != null) {
                                if (!l[0].isEmpty()) m.league = l[0]
                                m.leagueLogo = l[1]
                            }
                            m.board = board
                            list.add(m)
                        }
                        days[key] = arrayOf<Any>(now, list)
                        read = true
                        failed = 0
                    } catch (e: Exception) {
                        // A day that couldn't be read keeps what it had; tried again next time.
                        AppLog.w("match cards: " + key + ": " + e.message)
                        if (got != null) got[0] = now - every + 5 * 60_000L
                        if (++failed >= 3) {
                            for (b in BOARDS) for (dd in -DAYS_BACK..DAYS_AHEAD) wanted.add(b + "|" + day(now + dd * 86_400_000L))
                            break@boards
                        }
                    }
                }
            }
            days.keys.retainAll(wanted)
            if (!read) return false
            val out = ArrayList<Match>()
            for (got in days.values) {
                @Suppress("UNCHECKED_CAST") val list = got[1] as List<Match>
                out.addAll(list)
            }
            hush(out, LiveOptions.spoilerFree(c))
            matches = out
            daysRead = HashSet(days.keys)
            LiveFacts.changed()
            synchronized(FOUND) {
                FOUND.clear()
            }
            return true
        }
    }

    /** A team's scores were hidden or shown again: on the matches already read too, at once. */
    @JvmStatic
    fun hush(c: Context) = hush(matches, LiveOptions.spoilerFree(c))

    /** Marks the matches of the teams kept spoiler-free ([quiet], their folded names). Pure. */
    @JvmStatic
    internal fun hush(list: List<Match>, quiet: Collection<String>) {
        for (m in list) m.quiet = quiet.contains(LiveNames.key(m.homeName)) || quiet.contains(LiveNames.key(m.awayName))
    }

    /** A day as ESPN's boards take it (yyyyMMdd, their own time zone, US Eastern). */
    @JvmStatic
    fun day(t: Long): String {
        val f = SimpleDateFormat("yyyyMMdd", Locale.US)
        f.timeZone = TimeZone.getTimeZone("America/New_York")
        return f.format(Date(t))
    }

    @Volatile
    private var daysRead: Set<String> = HashSet()

    private fun of(title: String): List<Match> {
        val list = matches
        if (list.isEmpty()) return list
        val key = LiveHome.teamsKey(title) ?: return ArrayList()
        val bar = key.indexOf('|')
        val a = key.substring(0, bar)
        val b = key.substring(bar + 1)
        return list.filter { it.start > 0 && !it.off && `is`(it, a, b) }
    }

    /** When the two teams of `title` play, by the days read. */
    @JvmStatic
    fun kickOffs(title: String): LongArray = of(title).map { it.start }.toLongArray()

    /** Whether their boards were read for the time around `at`: no match of theirs then means there's none. */
    @JvmStatic
    fun known(title: String, at: Long): Boolean {
        val read = daysRead
        return of(title).all { "${it.board}|${day(at - 3 * 3600_000L)}" in read && "${it.board}|${day(at + 3 * 3600_000L)}" in read }
    }

    /** The match a show is (its title), the one nearest its start when the same two teams play more than once; or null. */
    @JvmStatic
    fun find(title: String?, start: Long): Match? {
        if (title == null) return null
        // Asked for every picture drawn (the guide's, each frame): each listing's answer kept until the boards change.
        val memo = "$title@$start"
        synchronized(FOUND) {
            if (FOUND.containsKey(memo)) return FOUND[memo]
        }
        val key = LiveHome.teamsKey(title)
        var m: Match? = null
        if (key != null) {
            val bar = key.indexOf('|')
            m = nearest(matches, key.substring(0, bar), key.substring(bar + 1), start)
        }
        synchronized(FOUND) {
            FOUND[memo] = m
        }
        return m
    }

    private val FOUND: MutableMap<String, Match?> = object : LinkedHashMap<String, Match?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Match?>?): Boolean {
            return size > 1000
        }
    }

    /** Of `list`, the match of teams a and b nearest `start` (3 hours before kick-off to 12 after; any, with no start known). */
    @JvmStatic
    fun nearest(list: List<Match>, a: String, b: String, start: Long): Match? {
        var best: Match? = null
        var gap = Long.MAX_VALUE
        for (m in list) {
            if (!`is`(m, a, b)) continue
            val g = if (start <= 0 || m.start <= 0) 0L else Math.abs(m.start - start)
            // From three hours before kick-off (the build-up) to twelve after (a catch-up): further off it's another
            // programme (a classic of the same two teams the night before had the coming game's picture).
            if (start > 0 && m.start > 0 && (start < m.start - 3 * 3600_000L || start > m.start + 12 * 3600_000L)) continue
            if (g < gap) {
                gap = g
                best = m
            }
        }
        return best
    }

    /** The match a show is (its title), or null. */
    @JvmStatic
    fun find(title: String?): Match? {
        return find(title, 0)
    }

    // MARK: - Pure

    /** An event of a board as a match, or null (not two teams). */
    @JvmStatic
    fun read(ev: JSONObject?): Match? {
        if (ev == null) return null
        val comps = ev.optJSONArray("competitions")
        val comp = comps?.optJSONObject(0)
        val teams = comp?.optJSONArray("competitors")
        if (teams == null || teams.length() != 2) return null
        val m = Match()
        var homeAlt = 0
        var awayAlt = 0
        for (i in 0 until 2) {
            val t = teams.optJSONObject(i)
            val team = t?.optJSONObject("team") ?: return null
            val home = "home" == t.optString("homeAway") || i == 0 && "away" != t.optString("homeAway")
            val name = team.optString("displayName")
            val abbr = team.optString("abbreviation", team.optString("shortDisplayName"))
            var logo = team.optString("logo")
            if (logo.isEmpty() && team.optJSONArray("logos") != null && team.optJSONArray("logos").optJSONObject(0) != null) {
                logo = team.optJSONArray("logos").optJSONObject(0).optString("href")
            }
            val color = colour(team.optString("color"))
            val alt = colour(team.optString("alternateColor"))
            val keys = if (home) m.homeKeys else m.awayKeys
            for (k in arrayOf("displayName", "shortDisplayName", "name", "location")) {
                val s = key(team.optString(k))
                if (s.length >= 3 && !keys.contains(s)) keys.add(s)
            }
            if (home) {
                m.homeName = name
                m.home = abbr
                m.homeShort = team.optString("shortDisplayName", name)
                m.homeLogo = logo
                m.homeColor = color
                homeAlt = alt
                m.homeScore = parse(t.optString("score"))
            } else {
                m.awayName = name
                m.away = abbr
                m.awayShort = team.optString("shortDisplayName", name)
                m.awayLogo = logo
                m.awayColor = color
                awayAlt = alt
                m.awayScore = parse(t.optString("score"))
            }
        }
        val two = distinct(m.homeColor, homeAlt, m.awayColor, awayAlt)
        m.homeColor = two[0]
        m.awayColor = two[1]
        // Its league: the id in the uid (s:600~l:775~e:401), the name in the note under it, without the round.
        val uid = ev.optString("uid")
        val at = uid.indexOf("~l:")
        if (at >= 0) {
            val end = uid.indexOf('~', at + 3)
            m.leagueId = if (end < 0) uid.substring(at + 3) else uid.substring(at + 3, end)
        }
        val note = comp.optString("altGameNote")
        val comma = note.indexOf(", ")
        m.league = (if (comma > 0) note.substring(0, comma) else note).jtrim()
        val status = ev.optJSONObject("status")
        val type = status?.optJSONObject("type")
        m.state = if (type == null) "pre" else type.optString("state", "pre")
        m.start = LiveScores.`when`(ev.optString("date"))
        val how = type?.optString("name") ?: ""
        m.off = how.contains("POSTPONED") || how.contains("CANCEL") || how.contains("ABANDON")
        if (m.state == "in") {
            val detail = type!!.optString("shortDetail")
            m.clock = if (detail.isEmpty()) status!!.optString("displayClock") else detail
        } else if (m.state == "post") {
            m.clock = type!!.optString("shortDetail", "FT")
        }
        return m
    }

    /** ESPN's league list: each league's id to {short name, logo} ("" for one it lacks). */
    @JvmStatic
    fun leagues(json: String?): Map<String, Array<String>> {
        val out = HashMap<String, Array<String>>()
        try {
            val a = JSONObject(json).optJSONArray("leagues")
            var i = 0
            while (a != null && i < a.length()) {
                val l = a.optJSONObject(i++)
                if (l == null || l.optString("id").isEmpty()) continue
                val logos = l.optJSONArray("logos")
                val logo = if (logos != null && logos.optJSONObject(0) != null) logos.optJSONObject(0).optString("href") else ""
                out[l.optString("id")] = arrayOf(l.optString("abbreviation", l.optString("name")), logo)
            }
        } catch (ignored: JSONException) {      // not the list: no leagues
        }
        return out
    }

    /** The league a board names (its first league's short name and logo), or null (soccer's board of every league). */
    @JvmStatic
    fun boardLeagueOf(board: JSONObject?): Array<String>? {
        val leagues = board?.optJSONArray("leagues")
        val l = leagues?.optJSONObject(0) ?: return null
        val name = l.optString("abbreviation", l.optString("name"))
        if (name.isEmpty()) return null
        val logos = l.optJSONArray("logos")
        val logo = if (logos != null && logos.optJSONObject(0) != null) logos.optJSONObject(0).optString("href") else ""
        return arrayOf(name, logo)
    }

    /** A board that is one league (NFL, NBA, NHL, MLB): {name, logo}; null for soccer's, whose matches each have theirs. */
    @JvmStatic
    fun boardLeague(board: String): Array<String>? {
        val slash = board.indexOf('/')
        val league = if (slash < 0) "" else board.substring(slash + 1)
        if (board.startsWith("soccer") || league.isEmpty()) return null
        return arrayOf(league.uppercase(Locale.ROOT), "https://a.espncdn.com/i/teamlogos/leagues/500/$league.png")
    }

    /** A team's name as compared: folded, without club words, by its main name (as the guide's sides are). */
    @JvmStatic
    fun key(name: String?): String {
        val key = LiveHome.teamsKey("x v " + (name ?: "")) ?: return ""      // the same reading as the titles get
        val bar = key.indexOf('|')
        val a = key.substring(0, bar)
        val b = key.substring(bar + 1)
        return if (a == "x") b else a
    }

    /** Whether a show's two sides (as compared) are this match's teams, either way round. */
    @JvmStatic
    fun `is`(m: Match, a: String, b: String): Boolean {
        return named(a, m.homeKeys) && named(b, m.awayKeys) || named(a, m.awayKeys) && named(b, m.homeKeys)
    }

    /** Whether a side is one of a team's names: the same, or one is the other with words before or after it. */
    @JvmStatic
    fun named(side: String, names: List<String>): Boolean {
        if (side.isEmpty()) return false
        for (n in names) {
            if (n == side) return true
            val shorter = if (n.length < side.length) n else side
            val longer = if (shorter === n) side else n
            if (shorter.length >= 4 && " $longer ".contains(" $shorter ")) return true
        }
        return false
    }

    /** ESPN's colour ("1e4fa0") as ARGB; 0 none. */
    @JvmStatic
    fun colour(hex: String?): Int {
        if (hex == null) return 0
        val h = hex.jtrim().replace("#", "")
        if (!h.matches(Regex("(?i)[0-9a-f]{6}"))) return 0
        return 0xFF000000.toInt() or Integer.parseInt(h, 16)
    }

    /**
     * The two halves' colours, told apart: the away team's second colour when its first is too close to the home
     * team's (or missing), else the home team's second; a neutral grey for one that has none.
     */
    @JvmStatic
    fun distinct(home: Int, homeAlt: Int, away: Int, awayAlt: Int): IntArray {
        var h = home
        var a = away
        // A near-black colour (Juventus's 000000) hides a dark crest on it, and the card's dark: its second colour.
        if (h != 0 && dark(h) && homeAlt != 0 && !dark(homeAlt)) h = homeAlt
        if (a != 0 && dark(a) && awayAlt != 0 && !dark(awayAlt)) a = awayAlt
        if (h == 0) h = if (homeAlt != 0) homeAlt else 0xFF2C2C30.toInt()
        if (a == 0) a = if (awayAlt != 0) awayAlt else 0xFF3A3A40.toInt()
        if (distance(h, a) < 90) {
            if (awayAlt != 0 && distance(h, awayAlt) >= 90) a = awayAlt
            else if (homeAlt != 0 && distance(homeAlt, a) >= 90) h = homeAlt
        }
        return intArrayOf(h, a)
    }

    /** Whether a colour is near black (its brightest channel under 40). */
    @JvmStatic
    fun dark(c: Int): Boolean {
        return Math.max((c shr 16) and 0xFF, Math.max((c shr 8) and 0xFF, c and 0xFF)) < 40
    }

    @JvmStatic
    fun distance(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return Math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toInt()
    }

    private fun parse(s: String): Int {
        try {
            return Integer.parseInt(s.jtrim())
        } catch (e: RuntimeException) {
            return 0
        }
    }
}
