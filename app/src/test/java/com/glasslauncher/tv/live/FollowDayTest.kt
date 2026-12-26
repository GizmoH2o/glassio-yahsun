package com.glasslauncher.tv.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowDayTest {
    private val now = 1_800_000_000_000L
    private val h = 3600_000L

    private fun air(title: String, start: Long, end: Long = start + 2 * h) = LiveHome.Airing().also {
        it.title = title; it.teams = title; it.start = start; it.end = end; it.sport = "Football"; it.channelName = "One"
    }

    private fun match(home: String, away: String, hs: Int = 0, aws: Int = 0, state: String = "pre") = LiveMatchCards.Match().also {
        it.homeName = home; it.awayName = away; it.homeShort = home; it.awayShort = away; it.homeLogo = "h"; it.awayLogo = "a"
        it.homeKeys.add(LiveMatchCards.key(home)); it.awayKeys.add(LiveMatchCards.key(away))
        it.homeScore = hs; it.awayScore = aws; it.state = state; it.homeColor = 0xFFAA0000.toInt(); it.awayColor = 0xFF0000AA.toInt()
    }

    private fun game(a: LiveHome.Airing, m: LiveMatchCards.Match? = null) = SportDay.game(a, m?.also { it.start = a.start }, now)
    private fun fixture(other: String, start: Long, home: Boolean) = LiveTeamInfo.Game().also { it.other = other; it.start = start; it.home = home }
    private fun team(vararg g: SportDay.Game, fix: List<LiveTeamInfo.Game> = emptyList(), term: String = "Arsenal") =
        FollowDay.One(term, LivePopular.Kind.TEAM, g.toList(), emptyList(), fix)

    @Test fun `the game on is the card's, the next one after it`() {
        val on = game(air("Arsenal v Chelsea", now - h), match("Arsenal", "Chelsea", 2, 1, "in"))
        val next = game(air("Brighton v Arsenal", now + 72 * h), match("Brighton", "Arsenal"))
        val o = team(on, next)
        assertEquals("Chelsea", o.now!!.other)
        assertEquals(true, o.now!!.home)
        assertEquals("Brighton", o.then!!.other)
        assertEquals(false, o.then!!.home)
    }

    @Test fun `the score has the followed team's first`() {
        val away = game(air("Chelsea v Arsenal", now - h), match("Chelsea", "Arsenal", 1, 3, "in"))
        assertEquals("3–1", FollowDay.score(away, FollowDay.atHome("Arsenal", away)))
        assertEquals("1–3", FollowDay.score(away, null))
        assertEquals("", FollowDay.score(game(air("Chelsea v Arsenal", now + h), match("Chelsea", "Arsenal")), null))
    }

    @Test fun `a league's fixture the guide has shows once`() {
        val g = game(air("Arsenal v Everton", now + 24 * h), match("Arsenal", "Everton"))
        val o = team(g, fix = listOf(fixture("Everton", now + 24 * h + 30 * 60_000, true), fixture("Newcastle", now + 200 * h, false)))
        assertEquals(listOf("Everton", "Newcastle"), o.ahead.map { it.other })
        assertNull(o.ahead[1].game)
        assertEquals(false, o.ahead[1].home)
    }

    @Test fun `two listings of one fixture are one match, till the boards tell`() {
        val build = game(air("Football: Matchday Live", now + 70 * h, now + 74 * h))
        val own = game(air("Arsenal v Wrexham", now + 71 * h, now + 73 * h))
        val fix = listOf(fixture("Wrexham", now + 71 * h, true), fixture("Leeds", now + 140 * h, false))
        val o = team(build, own, fix = fix)
        assertEquals(listOf("Wrexham", "Leeds"), o.ahead.map { it.other })
        assertTrue(o.now!!.game === own)
        // Two games of a day stay two.
        val one = game(air("Arsenal v Wrexham", now + 70 * h, now + 72 * h), match("Arsenal", "Wrexham"))
        val two = game(air("Arsenal v Wrexham", now + 72 * h, now + 74 * h), match("Arsenal", "Wrexham"))
        assertEquals(2, team(one, two, fix = listOf(fixture("Wrexham", now + 70 * h, true), fixture("Wrexham", now + 72 * h, true))).ahead.size)
    }

    @Test fun `who it's against without the boards, home or away not claimed`() {
        val g = game(air("Arsenal v Wrexham", now + h))
        assertEquals("Wrexham", FollowDay.other("Arsenal", g))
        assertNull(FollowDay.atHome("Arsenal", g))
        assertEquals("", FollowDay.other("Premier League", g))
    }

    @Test fun `the league says where it is, and its kick-off, when the boards don't yet`() {
        val g = game(air("Arsenal v Wrexham", now + 70 * h, now + 73 * h))
        val o = team(g, fix = listOf(fixture("Wrexham", now + 70 * h + 30 * 60_000, false)))
        assertEquals(1, o.ahead.size)
        assertEquals(false, o.now!!.home)
        assertEquals(now + 70 * h + 30 * 60_000, o.now!!.start)
    }

    @Test fun `a league's shows aren't its games, nor a game's other listing a replay`() {
        val m = match("Arsenal", "Everton")
        val g = game(air("Arsenal v Everton", now + 5 * h), m)
        val show = game(air("Premier League Mornings", now + 3 * h))
        val f = LiveHome.Followed("Premier League", LivePopular.Kind.LEAGUE)
        val again = air("Premier League 26/27 : Arsenal v Everton", now + 5 * h)
        val later = air("Premier League 26/27 : Arsenal v Everton", now + 40 * h)
        f.more.add(again); f.more.add(later)
        val o = FollowDay.one(f, listOf(show, g)) { m }
        assertEquals(listOf(g), o.games)
        assertEquals(listOf(show.a, later), o.more)
        // Only shows (a race weekend, a tournament of rounds): they're what it has on.
        assertEquals(1, FollowDay.one(LiveHome.Followed("Snooker", LivePopular.Kind.LEAGUE), listOf(show)).games.size)
    }

    @Test fun `another league's match under the same words isn't its own`() {
        val pl = LivePopular.league("Premier League")!!
        val scots = match("Kilmarnock", "Rangers").also { it.leagueLogo = LivePopular.league("Scottish Premiership")!!.logo }
        val own = match("Fulham", "Brighton").also { it.leagueLogo = pl.logo }
        val a = game(air("Kilmarnock v Rangers", now + h), scots)
        val b = game(air("Fulham v Brighton", now + 2 * h), own)
        val c = game(air("Ipswich v Brentford", now + 3 * h))
        assertEquals(listOf(b, c), FollowDay.one(LiveHome.Followed("Premier League", LivePopular.Kind.LEAGUE), listOf(a, b, c)).games)
        assertEquals(true, FollowDay.inLeague(pl, own))
        assertNull(FollowDay.inLeague(pl, c.match))
    }

    @Test fun `on now first, then the soonest, then nothing to come`() {
        val later = team(game(air("Leeds v Fulham", now + 5 * h)), term = "Leeds")
        val none = team(term = "Wrexham")
        val on = team(game(air("Everton v Spurs", now - h)), term = "Everton")
        val soon = team(game(air("Celtic v Hibs", now + h)), term = "Celtic")
        assertEquals(listOf("Everton", "Celtic", "Leeds", "Wrexham"), FollowDay.order(listOf(later, none, on, soon)).map { it.term })
        assertNull(none.now)
        assertNull(none.then)
    }

    @Test fun `the cards slide only as far as the open one needs`() {
        assertEquals(0f, FollowDay.slide(0f, 0, 109f, 380f, 10f, 880f), 0.01f)
        assertEquals(0f, FollowDay.slide(0f, 4, 109f, 380f, 10f, 880f), 0.01f)
        assertEquals(95f, FollowDay.slide(0f, 5, 109f, 380f, 10f, 880f), 0.01f)
        // Going back, they stay till the open one is off the start.
        assertEquals(95f, FollowDay.slide(95f, 3, 109f, 380f, 10f, 880f), 0.01f)
        assertEquals(0f, FollowDay.slide(95f, 0, 109f, 380f, 10f, 880f), 0.01f)
    }

    @Test fun `colours read`() {
        for (l in LivePopular.LEAGUES) assertTrue(l.name, SportDay.contrast(l.color) >= 4.5)
        for (n in listOf("Match of the Day", "Ski Sunday", "Friends", "")) assertTrue(SportDay.contrast(FollowDay.showColor(n)) >= 4.5)
        // Black and white teams aren't black on the black page.
        for ((a, b) in listOf("000000" to "ffffff", "132257" to "ffffff", "f42727" to "", "" to "")) {
            val c = LiveTeamInfo.color(a, b)
            assertTrue("$a $b", SportDay.contrast(c) >= 4.5 && !LiveMatchCards.dark(c))
        }
        for (c in intArrayOf(0xFF000040.toInt(), 0xFFFFFF00.toInt(), 0xFF101010.toInt())) {
            assertTrue(SportDay.contrast(FollowDay.bar(c, false)) <= 6.0)
            assertTrue(SportDay.contrast(FollowDay.bar(c, true)) >= 3.0)
        }
    }

    @Test fun `the first teams offered`() {
        assertEquals(20, LivePopular.first("GB").size)
        assertEquals("Arsenal", LivePopular.first("GB")[0].name)
        assertEquals("Lakers", LivePopular.first("US")[0].short)
        assertEquals("Man City", LivePopular.team("Manchester City")!!.short)
    }

    @Test fun `a team's results and fixtures`() {
        fun ev(id: Int, at: String, state: String, mine: String, others: String, atHome: Boolean) = """{"id":"$id","date":"$at","name":"x","competitions":[{"status":{"type":{"state":"$state"}},
            "competitors":[{"homeAway":"${if (atHome) "home" else "away"}","team":{"id":"359","shortDisplayName":"Arsenal","abbreviation":"ARS"},"score":{"displayValue":"$mine"}},
            {"homeAway":"${if (atHome) "away" else "home"}","team":{"id":"1","shortDisplayName":"Leeds","abbreviation":"LEE"},"score":{"displayValue":"$others"}}]}]}"""
        val page = JSONObject("""{"events":[${ev(1, "2026-12-19T15:00Z", "post", "3", "0", false)},${ev(2, "2026-12-12T15:00Z", "post", "1", "1", true)},${ev(3, "2027-01-06T20:00Z", "pre", "", "", true)}]}""")
        val fix = ArrayList<LiveTeamInfo.Game>()
        val res = ArrayList<LiveTeamInfo.Game>()
        assertNull(LiveTeamInfo.schedule(page, "359", fix, res))
        assertEquals("Leeds", res[0].other)
        assertEquals(false, res[0].home)
        assertEquals("3–0", res[0].own)
        assertEquals(listOf(1, 0), res.map { it.won })
        assertEquals(true, fix.single().home)
    }

    @Test fun `the whole table, a team's own or every one of a league's`() {
        fun row(id: Int, rank: Int, pts: Int) = """{"team":{"id":"$id","shortDisplayName":"T$id"},"stats":[{"name":"rank","displayValue":"$rank"},{"name":"points","displayValue":"$pts"}]}"""
        val rows = (1..8).joinToString(",") { row(it, it, 50 - it) }
        val page = JSONObject("""{"children":[{"name":"East","standings":{"entries":[$rows]}},{"name":"West","standings":{"entries":[${row(20, 1, 9)}]}}]}""")
        val mine = LiveTeamInfo.Info().also { LiveTeamInfo.standings(page, "7", "soccer/eng.1", it) }
        assertEquals(8, mine.table.size)
        assertEquals("T7", mine.table.single { it.mine }.team)
        assertEquals(listOf("Played", "Won", "Drawn", "Lost", "GD", "Pts"), mine.columns.toList())
        assertEquals("43", mine.table[6].numbers.last())
        val all = LiveTeamInfo.Info().also { LiveTeamInfo.standings(page, "", "football/nfl", it) }
        assertEquals(listOf(0, 0), all.table.filter { it.rank == 0 }.map { it.rank })
        assertEquals(11, all.table.size)
    }

    @Test fun `a match's stats and lineups are under the right side, whichever the service lists first`() {
        fun side(where: String, name: String, v: String) = """{"homeAway":"$where","team":{"shortDisplayName":"$name"},"statistics":[{"name":"firstDowns","label":"1st Downs","displayValue":"$v"}]}"""
        fun roster(where: String, who: String) = """{"homeAway":"$where","roster":[{"starter":true,"athlete":{"shortName":"$who"}}]}"""
        val away = JSONObject("""{"boxscore":{"teams":[${side("away", "Bills", "20")},${side("home", "Broncos", "19")}]},"rosters":[${roster("away", "J. Allen")},${roster("home", "B. Nix")}]}""")
        val home = JSONObject("""{"boxscore":{"teams":[${side("home", "Broncos", "19")},${side("away", "Bills", "20")}]},"rosters":[${roster("home", "B. Nix")},${roster("away", "J. Allen")}]}""")
        for (page in listOf(away, home)) {
            val i = LiveTeamInfo.Info().also { LiveTeamInfo.summary(page, it) }
            assertEquals(listOf("Broncos", "Bills"), listOf(i.homeName, i.awayName))
            assertEquals(listOf("19", "20"), i.stats.single().let { listOf(it.home, it.away) })
            assertEquals(listOf("B. Nix", "J. Allen"), listOf(i.homeLineup, i.awayLineup))
        }
    }

    @Test fun `scores hidden are hidden on the matches already read, and shown again`() {
        fun m(h: String, a: String) = LiveMatchCards.Match().apply { homeName = h; awayName = a }
        val list = listOf(m("Denver Broncos", "Buffalo Bills"), m("Buffalo Bills", "Denver Broncos"), m("Arsenal", "Chelsea"))
        LiveMatchCards.hush(list, setOf(LiveNames.key("Denver Broncos")))
        assertEquals(listOf(true, true, false), list.map { it.quiet })
        LiveMatchCards.hush(list, emptySet())
        assertEquals(listOf(false, false, false), list.map { it.quiet })
    }

    @Test fun `a goal is one only where goals are scored, and baskets are no news`() {
        fun on(b: String) = LiveScores.Score().apply { board = b }
        assertEquals(listOf(true, true, false, false), listOf("soccer/eng.1", "hockey/nhl", "football/nfl", "baseball/mlb").map { on(it).goals() })
        assertEquals(listOf(true, false), listOf("football/nfl", "basketball/nba").map { on(it).news() })
    }

    /** Hull v Liverpool, listed a day early by one channel: the real one, on many, isn't its replay. */
    @Test
    fun aChannelADayOutDoesntHideTheMatch() {
        val h = 3600_000L
        val real = (1..12).map { 24 * h + (it % 3) * 10 * 60_000L to it }
        assertEquals(24 * h, LiveHome.firstStart(listOf(25 * 60_000L to 99) + real))
        // A match on a few channels, shown again on some: the first is the match.
        assertEquals(0L, LiveHome.firstStart(listOf(0L to 1, 0L to 2, 24 * h to 1, 24 * h to 2, 24 * h to 3, 24 * h to 4)))
        assertEquals(5L, LiveHome.firstStart(listOf(5L to 1)))
    }
}
