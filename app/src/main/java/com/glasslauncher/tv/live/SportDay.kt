package com.glasslauncher.tv.live

import kotlin.math.max
import kotlin.math.min

/**
 * What Matchday (the Sport page) and its schedule show, worked out from the guide's listings and the boards' matches:
 * each game's names, colours and times, which one leads, the rows, the filters, and where each goes on the schedule.
 * Pure.
 */
object SportDay {
    const val ALL = "All"
    const val MINE = "Following"
    const val MORE = "More sport"
    private const val HOUR = 3600_000L

    /** One game (or event: a race, a round of golf) as the page shows it. */
    class Game(
        @JvmField val a: LiveHome.Airing,
        @JvmField val match: LiveMatchCards.Match?,
        /** Kick-off where the boards say, else when the listing starts. */
        @JvmField val start: Long,
        @JvmField val live: Boolean,
        /** Over: finished, or its listing has ended. */
        @JvmField val past: Boolean,
        /** The two sides in full and in short; "" for an event. */
        @JvmField val home: String,
        @JvmField val away: String,
        @JvmField val homeShort: String,
        @JvmField val awayShort: String,
        /** What an event is called, and what of it this is ("Qualifying"). */
        @JvmField val title: String,
        @JvmField val part: String,
        @JvmField val league: String,
        /** Each side's colour, dark enough for white words on it. */
        @JvmField val homeColor: Int,
        @JvmField val awayColor: Int,
        /** The score may be shown (it has one, it's this showing's, and it isn't kept from you). */
        @JvmField val scored: Boolean,
        /** It has a score, kept from you (a team without spoilers). */
        @JvmField val hidden: Boolean,
        /** 63', HT, FT; "" when there's none. */
        @JvmField val clock: String,
    ) {
        @JvmField val key: String = a.key()
        /** Two sides (else an event). */
        val versus: Boolean get() = home.isNotEmpty()
        /** Its crests are known: the split picture. */
        val crests: Boolean get() = match != null
        val mine: Boolean get() = a.term.isNotEmpty()
        val sport: String get() = a.sport
        val name: String get() = if (versus) "$homeShort v $awayShort" else title
        /** The other channels it's on; [merged] adds those that list it under another title. */
        @JvmField val also: MutableList<LiveHome.Airing> = ArrayList(a.others)
        val channels: List<LiveHome.Airing> get() = listOf(a) + also
        /** Its channel has it on (also past its listing's end, while it's played). */
        fun onAir(now: Long): Boolean = live || a.onNow(now)
        val reminded: Boolean get() = channels.any { it.remind }
        val recorded: Boolean get() = channels.any { it.record }
    }

    /** [a] as the page shows it, with its match on the boards (or null). [shown]: its score was asked for. */
    @JvmStatic
    fun game(a: LiveHome.Airing, m: LiveMatchCards.Match?, now: Long, shown: Boolean = false): Game {
        val match = m?.takeIf { it.drawable() }
        // Extra time, overtime, a late start: past its listing's end it's still on while the boards have it being played.
        val running = m != null && m.state == "in" && a.end <= now && now < a.end + 2 * HOUR && m.start in a.start until max(a.end, a.start + 1)
        val on = a.onNow(now) || running
        val over = !running && a.end <= now || on && m?.state == "post"
        // The boards' kick-off when it falls in this listing (a build-up starts before it); a repeat keeps its own time.
        val start = if (m != null && m.start in a.start until max(a.end, a.start + 1)) m.start else a.start
        // "Test 3 - Day 1", "Grand Prix - Qualifying": an event and its part, not two teams.
        val sides = LiveHome.sideNames(a.title)?.takeIf { match != null || !PART.containsMatchIn(it.first) && !PART.containsMatchIn(it.second) }
        val own = sportColor(a.sport)
        var home = match?.let { ground(it.homeColor) } ?: own
        var away = match?.let { ground(it.awayColor) } ?: own
        if (match != null && LiveMatchCards.distance(home, away) < 40) away = shade(away, 0.6f)
        val result = m != null && m.state != "pre" && (on || a.end <= now)
        val (title, part) = eventName(a.title)
        return Game(
            a, match, start, on && !over, over,
            match?.homeName ?: sides?.first.orEmpty(), match?.awayName ?: sides?.second.orEmpty(),
            match?.homeShort?.ifEmpty { match.homeName } ?: sides?.first.orEmpty(),
            match?.awayShort?.ifEmpty { match.awayName } ?: sides?.second.orEmpty(),
            title, part,
            m?.league?.ifEmpty { null } ?: a.sport,
            home, away,
            scored = result && (!m.quiet || shown), hidden = result && m.quiet && !shown,
            clock = if (result) m.clock else "",
        )
    }

    /**
     * One game listed under several titles ("NBA: Lakers v Celtics", "Baloncesto NBA: Lakers - Celtics") as one, on all
     * their channels: the same match on the boards, or the same name, while they overlap. A match shown again later goes.
     */
    @JvmStatic
    fun merged(games: List<Game>): List<Game> {
        val out = ArrayList<Game>()
        val seen = HashMap<Any, MutableList<Int>>()
        for (g in games.sortedBy { it.a.start }) {
            val at = seen.getOrPut(g.match ?: Xtream.fold(g.name)) { ArrayList() }
            val i = at.firstOrNull { val o = out[it]; g.a.start < o.a.end && g.a.end > o.a.start }
            if (i == null) {
                if (g.match != null && at.isNotEmpty()) continue
                at.add(out.size); out.add(g)
                continue
            }
            val old = out[i]
            val keep = if (g.mine && !old.mine || old.past && !g.past) g else old
            for (c in (if (keep === g) old else g).channels) if (keep.also.size < CHANNELS - 1 && keep.channels.none { it.channel == c.channel }) keep.also.add(c)
            out[i] = keep
        }
        return out
    }

    /** A game's channels, at most. */
    private const val CHANNELS = 12

    /** "Formula 1: Abu Dhabi Grand Prix - Qualifying" → the event and which part of it; the competition alone stays. Pure. */
    @JvmStatic
    fun eventName(title: String): Pair<String, String> {
        val colon = title.indexOf(": ")
        var t = title
        if (colon > 0 && colon + 2 < title.length) {
            val before = title.substring(0, colon).trim()
            val after = title.substring(colon + 2).trim()
            // "Live: …", "F1: …": what's after it says it all; "Nedbank Golf Challenge: Round 3" is the event, then its part.
            if (before.length <= 12 || LiveSport.SPORTS.any { it[0].equals(before, true) }) t = after else return before to after
        }
        // "Australia v BLACKCAPS : Australia v BLACKCAPS: 3rd Test D1": said once.
        TWICE.find(t)?.let { return it.groupValues[1].trim() to it.groupValues[2].trim() }
        val dash = t.lastIndexOf(" - ")
        if (dash > 0 && dash + 3 < t.length) return t.substring(0, dash).trim() to t.substring(dash + 3).trim()
        return t.trim() to ""
    }

    private val TWICE = Regex("^(.+?) ?: \\1 ?: (.+)$")

    private val PART = Regex("(?i)\\b(goal rush|day|round|race|stage|session|practice|qualifying|warm.?up|night|leg|test|part|highlights|preview|show|live|final|finals|semi.?finals?|quarter.?finals?|heats?|sprint|main card|prelims|week|matchday|friday|saturday|sunday|monday|tuesday|wednesday|thursday)\\b")

    /** Live ones first (yours before the others, games before shows), then what's to come, by start. */
    @JvmStatic
    fun order(games: List<Game>): List<Game> =
        games.filter { it.live }.sortedWith(compareBy({ !it.mine }, { !it.versus }, { !it.crests }, { it.start })) +
            games.filter { !it.live && !it.past }.sortedBy { it.start }

    /** The games a filter keeps. */
    @JvmStatic
    fun pick(games: List<Game>, filter: String): List<Game> = when (filter) {
        ALL -> games
        MINE -> games.filter { it.mine }
        else -> games.filter { it.sport == filter }
    }

    /** The filters that have something: All, Following, then each sport. */
    @JvmStatic
    fun filters(games: List<Game>): List<String> {
        val here = games.filter { !it.past }
        if (here.isEmpty()) return emptyList()
        return listOf(ALL) + (if (here.any { it.mine }) listOf(MINE) else emptyList()) + LiveSport.order(here.map { it.sport }.toSet())
    }

    /** What the page has under its big picture, for the filter on. */
    class Page(
        /** The row under it: what's live then the rest of today, else the next day that has any. */
        @JvmField val band: List<Game>,
        /** Further down: each row's name and its games. */
        @JvmField val rows: List<Pair<String, List<Game>>>,
    )

    /** [day]: a time's day ("Today", "Tomorrow", "Sat 27"). */
    @JvmStatic
    fun page(games: List<Game>, filter: String, day: (Long) -> String): Page {
        val all = order(pick(games, filter))
        val live = all.filter { it.live }
        val byDay = LinkedHashMap<String, MutableList<Game>>()
        for (g in all) if (!g.live) byDay.getOrPut(day(g.start)) { ArrayList() }.add(g)
        val today = byDay.remove("Today").orEmpty()
        val band = when {
            live.isNotEmpty() || today.isNotEmpty() -> live + today
            else -> byDay.keys.firstOrNull()?.let { byDay.remove(it) }.orEmpty()
        }
        // What's later today again as a row of its own only when live games come before it in the row above.
        val rows = ArrayList<Pair<String, List<Game>>>()
        if (live.isNotEmpty() && today.isNotEmpty()) rows.add("Later today" to today)
        for ((d, l) in byDay) rows.add(d to l)
        return Page(band, rows)
    }

    /** What the band is called while [g] is the one shown. */
    @JvmStatic
    fun bandName(g: Game?, day: (Long) -> String): String = when {
        g == null -> ""
        g.live -> "Live now"
        else -> day(g.start).let { if (it == "Today") "Later today" else it }
    }

    /**
     * The one that leads as the page opens: a live one (yours first); none live, your next game today, else the next one.
     */
    @JvmStatic
    fun lead(band: List<Game>): Game? {
        val first = band.firstOrNull() ?: return null
        if (first.live) return first
        return band.firstOrNull { it.mine } ?: band.firstOrNull { it.start == first.start && it.crests } ?: first
    }

    // MARK: - Schedule

    /** One line of the schedule: its sport's name (on every line of it), and its games, none over another. */
    class Lane(@JvmField val name: String, @JvmField val games: List<Game>)

    /**
     * The day's games in lines: Following, then each sport, as many lines as games at once; sports with one game or two
     * share More sport when there are more than five sports. Each game once.
     */
    @JvmStatic
    fun lanes(games: List<Game>): List<Lane> {
        val groups = LinkedHashMap<String, MutableList<Game>>()
        for (g in games) if (g.mine) groups.getOrPut(MINE) { ArrayList() }.add(g)
        val rest = games.filter { !it.mine }
        val sports = LiveSport.order(rest.map { it.sport }.toSet())
        for (sp in sports) {
            val l = rest.filter { it.sport == sp }
            groups.getOrPut(if (sports.size > 5 && l.size <= 2) MORE else sp) { ArrayList() }.addAll(l)
        }
        groups.remove(MORE)?.let { groups[MORE] = it }      // last
        val out = ArrayList<Lane>()
        for ((name, list) in groups) {
            val lanes = ArrayList<MutableList<Game>>()
            for (g in list.sortedWith(compareBy({ from(it) }, { it.key }))) {
                val lane = lanes.firstOrNull { until(it.last()) <= from(g) } ?: ArrayList<Game>().also { lanes.add(it) }
                lane.add(g)
            }
            lanes.forEach { out.add(Lane(name, it)) }
        }
        return out
    }

    /** Where a game starts and ends on the schedule (its listing's own times; half an hour at least, so it can be read). */
    @JvmStatic
    fun from(g: Game): Long = g.a.start
    @JvmStatic
    fun until(g: Game): Long = max(g.a.end, g.a.start + HOUR)

    /** The schedule's span: whole hours round the day's games, from no earlier than [now]'s day's games. */
    @JvmStatic
    fun span(lanes: List<Lane>): LongRange {
        val all = lanes.flatMap { it.games }
        if (all.isEmpty()) return 0L..0L
        val a = all.minOf { from(it) }
        val b = all.maxOf { until(it) }
        return (a - Math.floorMod(a, HOUR))..(b + Math.floorMod(-b, HOUR))
    }

    /** Where the schedule's selection is: a line and a place on it. */
    data class Spot(val lane: Int, val at: Int)

    /** The spot of a game by its key, or null. */
    @JvmStatic
    fun find(lanes: List<Lane>, key: String?): Spot? {
        lanes.forEachIndexed { i, l -> l.games.forEachIndexed { j, g -> if (g.key == key) return Spot(i, j) } }
        return null
    }

    /** The first selected: one live at [now] (yours are at the top), else the next to come, else the last. */
    @JvmStatic
    fun opening(lanes: List<Lane>, now: Long): Spot? {
        val all = lanes.flatMap { it.games }
        val g = all.firstOrNull { it.live } ?: all.filter { !it.past }.minByOrNull { from(it) } ?: all.maxByOrNull { from(it) }
        return find(lanes, g?.key)
    }

    /** One line up or down from [s], to the game nearest [time] on it (what was looked at), or null at the edge. */
    @JvmStatic
    fun step(lanes: List<Lane>, s: Spot, by: Int, time: Long): Spot? {
        val lane = lanes.getOrNull(s.lane + by) ?: return null
        val at = lane.games.indices.minByOrNull { i ->
            val g = lane.games[i]
            if (time < from(g)) from(g) - time else if (time >= until(g)) time - until(g) + 1 else 0L
        } ?: return null
        return Spot(s.lane + by, at)
    }

    // MARK: - Colours

    /** A sport's own colour, for an event or a game whose teams' aren't known. White words on it can be read. */
    @JvmStatic
    fun sportColor(sport: String): Int = when (sport) {
        "Football" -> 0xFF0E5A35
        "American football" -> 0xFF1F4D3A
        "Basketball" -> 0xFF8A4312
        "Baseball" -> 0xFF1E3F73
        "Hockey" -> 0xFF23507A
        "Formula 1" -> 0xFF8E0F17
        "MotoGP" -> 0xFF7A1238
        "Tennis" -> 0xFF1F5B63
        "Cricket" -> 0xFF2F5D2C
        "Rugby" -> 0xFF17414E
        "Golf" -> 0xFF0F5C39
        "Boxing" -> 0xFF5B1F1F
        "UFC" -> 0xFF4A1C1C
        else -> 0xFF2C3440
    }.toInt()

    /** A team's colour as a ground for white words: white and pale greys go slate, bright ones are darkened till they read. */
    @JvmStatic
    fun ground(c: Int): Int {
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        if (hi - lo < 24 && hi > 110) return 0xFF3A3E47.toInt()
        var k = 1f
        while (k > 0.1f && contrast(shade(c, k)) < 4.5) k -= 0.05f
        return shade(c, k)
    }

    @JvmStatic
    fun shade(c: Int, k: Float): Int =
        0xFF000000.toInt() or ((((c shr 16) and 255) * k).toInt() shl 16) or ((((c shr 8) and 255) * k).toInt() shl 8) or ((c and 255) * k).toInt()

    /** White's contrast on it (WCAG: 4.5 reads at any size). */
    @JvmStatic
    fun contrast(c: Int): Double {
        fun lin(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return 1.05 / (0.2126 * lin((c shr 16) and 255) + 0.7152 * lin((c shr 8) and 255) + 0.0722 * lin(c and 255) + 0.05)
    }
}
