package com.glasslauncher.tv.live

import kotlin.math.abs

/**
 * What Following and a team's page show, worked out from the guide's listings, the boards' matches and the leagues'
 * fixtures: each one's game now or next, what comes after it, and which card goes first. Pure.
 */
object FollowDay {
    private const val HOUR = 3600_000L

    /** One followed, with its games as the page shows them. */
    class One(
        @JvmField val term: String,
        @JvmField val kind: LivePopular.Kind,
        /** By start; the ones over left out. */
        @JvmField val games: List<SportDay.Game>,
        @JvmField val more: List<LiveHome.Airing>,
        @JvmField val fixtures: List<LiveTeamInfo.Game>,
    ) {
        /** Every match to come, the guide's and the league's own, by start. */
        @JvmField val ahead: List<Match> = ahead(term, games, fixtures)
        @JvmField val live: List<SportDay.Game> = games.filter { it.live }
        /** The one its card is about: on now (one with crests first), else the next. */
        @JvmField val now: Match? = (live.firstOrNull { it.crests && it.versus } ?: live.firstOrNull())?.let { g -> ahead.firstOrNull { it.game === g } } ?: ahead.firstOrNull()
        /** The next after it. */
        @JvmField val then: Match? = ahead.firstOrNull { !it.live && it !== now && it.start >= (now?.start ?: 0L) }
    }

    /** A match to come (or on): the guide's game, or one only the league has yet. */
    class Match(start: Long, @JvmField val game: SportDay.Game?, @JvmField val fixture: LiveTeamInfo.Game?, term: String) {
        /** Its kick-off: the boards', else the league's when it falls in the listing (a build-up starts before it). */
        @JvmField val start: Long = if (game != null && game.match == null && fixture != null && fixture.start in game.a.start until game.a.end) fixture.start else start
        val live: Boolean get() = game?.live == true
        /** Its time is known, not just its day. */
        val timed: Boolean get() = game != null || fixture?.timed != false
        /** At their own ground; null when it isn't known, or it's no team's page. */
        @JvmField val home: Boolean? = game?.let { atHome(term, it) } ?: fixture?.home?.takeIf { fixture.other.isNotEmpty() }
        /** Who it's against, in short; "" for an event, or a league's game. */
        @JvmField val other: String = (if (game != null) other(term, game) else "").ifEmpty { fixture?.other.orEmpty() }
    }

    /** Whether a match on the boards is another league's ("Premier League" is in the title of Scotland's too); not known: no. */
    @JvmStatic
    fun otherLeague(l: LivePopular.League?, m: LiveMatchCards.Match?): Boolean = inLeague(l, m) == false

    /** Whether it's this league's, by the leagues' logos; null when either has none to tell by. */
    @JvmStatic
    fun inLeague(l: LivePopular.League?, m: LiveMatchCards.Match?): Boolean? {
        val a = l?.logo?.substringAfter("/leaguelogos/", "")?.substringAfterLast('/').orEmpty()
        val b = m?.leagueLogo?.substringAfter("/leaguelogos/", "")?.substringBefore('?')?.substringAfterLast('/').orEmpty()
        return if (a.isEmpty() || b.isEmpty()) null else a == b
    }

    /** `f`'s page: `games` as the boards know them. [matchOf]: the match on the boards a listing is of, if any. */
    @JvmStatic
    @JvmOverloads
    fun one(f: LiveHome.Followed, all: List<SportDay.Game>, matchOf: (LiveHome.Airing) -> LiveMatchCards.Match? = { null }): One {
        val league = if (f.kind == LivePopular.Kind.LEAGUE) LivePopular.league(f.term) else null
        val games = if (league == null) all else all.filter { !otherLeague(league, it.match) }
        // A league with matches: what else is live under its name is a show about it (its build-up, its news).
        val shows = if (f.kind == LivePopular.Kind.LEAGUE && games.any { it.versus }) games.filter { !it.versus } else emptyList()
        // A game's listing without the guide's live mark is that game on another channel, not a replay.
        val more = f.more.filter { a -> games.none { it.match != null && a.start < it.a.end && a.end > it.a.start && matchOf(a) === it.match } && !otherLeague(league, if (league == null) null else matchOf(a)) }
        return One(f.term, f.kind, games.filter { !it.past && it !in shows }.sortedBy { it.start },
            (more + shows.map { it.a }).sortedBy { it.start }, if (f.kind == LivePopular.Kind.TEAM) f.fixtures else emptyList())
    }

    /** Whether the team followed as `term` plays this one at home; null when the boards don't have the match. */
    @JvmStatic
    fun atHome(term: String, g: SportDay.Game): Boolean? {
        val m = g.match ?: return null
        val key = LiveNames.key(term)
        val home = LiveMatchCards.named(key, m.homeKeys)
        val away = LiveMatchCards.named(key, m.awayKeys)
        return if (home == away) null else home
    }

    /** The team it plays, in short; "" for an event or a game it isn't one of the sides of (a league's). */
    @JvmStatic
    fun other(term: String, g: SportDay.Game): String {
        if (!g.versus) return ""
        atHome(term, g)?.let { return if (it) g.awayShort else g.homeShort }
        if (g.match != null) return ""
        val key = LiveNames.key(term)
        val a = LiveNames.key(g.home)
        val b = LiveNames.key(g.away)
        return if (a == key || " $a ".contains(" $key ")) g.awayShort else if (b == key || " $b ".contains(" $key ")) g.homeShort else ""
    }

    /** The guide's games and the league's fixtures as one list: a fixture the guide has is the guide's, once (the boards not in yet, its other listings are still apart). */
    @JvmStatic
    fun ahead(term: String, games: List<SportDay.Game>, fixtures: List<LiveTeamInfo.Game>): List<Match> {
        fun same(g: SportDay.Game, f: LiveTeamInfo.Game) = abs(g.start - f.start) < 3 * HOUR || f.start in g.a.start..g.a.end
        val of = games.associateWith { g -> fixtures.filter { same(g, it) }.minByOrNull { abs(g.start - it.start) } }
        fun rank(g: SportDay.Game) = (if (g.live) 4 else 0) + (if (g.crests) 2 else 0) + (if (g.versus) 1 else 0)
        val kept = games.filterIndexed { i, g ->
            val f = of[g]
            f == null || games.withIndex().none { (j, x) ->
                j != i && of[x] === f && (x.match == null || g.match == null || x.match === g.match) && (rank(x) > rank(g) || rank(x) == rank(g) && j < i)
            }
        }
        val out = kept.mapTo(ArrayList()) { g -> Match(g.start, g, of[g], term) }
        for (f in fixtures) if (games.none { same(it, f) }) out.add(Match(f.start, null, f, term))
        out.sortBy { it.start }
        return out
    }

    /** The cards' order: on now first, then by when they're next on, then those with nothing to come. */
    @JvmStatic
    fun order(all: List<One>): List<One> = all.sortedWith(compareBy({ it.live.isEmpty() }, { it.now?.start ?: Long.MAX_VALUE }))

    /** The score with the followed team's first ("2–1"), else home's first; "" when there's none to show. */
    @JvmStatic
    fun score(g: SportDay.Game, home: Boolean?): String {
        val m = g.match ?: return ""
        if (!g.scored) return ""
        return if (home == false) "${m.awayScore}–${m.homeScore}" else "${m.homeScore}–${m.awayScore}"
    }

    // MARK: - The row of cards

    /** How far the cards' row has slid so the open one ([at], [wide] when open, [shut] each when not) is all in [room]. */
    @JvmStatic
    fun slide(from: Float, at: Int, shut: Float, wide: Float, gap: Float, room: Float): Float {
        val left = at * (shut + gap)
        return from.coerceAtLeast(left + wide - room).coerceAtMost(left).coerceAtLeast(0f)
    }

    // MARK: - Shows

    private val SHOW_COLORS = intArrayOf(0xFF1F3C5E.toInt(), 0xFF2B4A3F.toInt(), 0xFF35506B.toInt(), 0xFF5C3420.toInt(), 0xFF472B45.toInt(), 0xFF5A2530.toInt(), 0xFF2F3E75.toInt())

    /** A show's colour, always the same one for it. */
    @JvmStatic
    fun showColor(term: String?): Int = SHOW_COLORS[Math.floorMod(Xtream.fold(term).hashCode(), SHOW_COLORS.size)]

    /** A colour as a bar on the page's ground ([light] or dark): made lighter or darker till it's seen there. */
    @JvmStatic
    fun bar(c: Int, light: Boolean): Int {
        var v = c or 0xFF000000.toInt()
        for (i in 0 until 20) {
            if (light && SportDay.contrast(v) >= 3.0 || !light && SportDay.contrast(v) <= 6.0) return v
            v = if (light) SportDay.shade(v, 0.9f) else {
                fun up(x: Int) = (x + (255 - x) * 0.12f).toInt()
                0xFF000000.toInt() or (up((v shr 16) and 255) shl 16) or (up((v shr 8) and 255) shl 8) or up(v and 255)
            }
        }
        return v
    }
}
