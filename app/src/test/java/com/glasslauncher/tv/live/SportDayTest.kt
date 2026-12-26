package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Matchday's rules: what leads, the rows, the filters, no spoilers, and the schedule's lines. */
class SportDayTest {
    private val h = 3600_000L
    private val now = 1000 * h
    private var next = 1

    private fun airing(title: String, from: Double, to: Double, sport: String = "Football", mine: Boolean = false) = LiveHome.Airing().apply {
        this.title = title; start = now + (from * h).toLong(); end = now + (to * h).toLong(); this.sport = sport
        channel = next++; term = if (mine) "x" else ""; live = true
    }
    private fun game(title: String, from: Double, to: Double, sport: String = "Football", mine: Boolean = false, m: LiveMatchCards.Match? = null, shown: Boolean = false) =
        SportDay.game(airing(title, from, to, sport, mine), m, now, shown)
    private fun match(state: String, kick: Double, quiet: Boolean = false) = LiveMatchCards.Match().apply {
        homeName = "Arsenal"; awayName = "Chelsea"; homeLogo = "a"; awayLogo = "b"; homeShort = "Arsenal"; awayShort = "Chelsea"
        homeColor = 0xFFE20520.toInt(); awayColor = 0xFF144992.toInt(); homeScore = 2; awayScore = 1
        this.state = state; start = now + (kick * h).toLong(); this.quiet = quiet; clock = "63'"; league = "Premier League"
    }
    private val day: (Long) -> String = { t -> if (t < now + 6 * h) "Today" else if (t < now + 30 * h) "Tomorrow" else "Sun 27" }

    @Test fun `a game running over its listing is live while it's played`() {
        val over = game("Arsenal v Chelsea", -3.0, -0.2, m = match("in", -2.5))
        assertTrue(over.live && !over.past && over.onAir(now))
        assertTrue(over.scored)
        // Finished; or a repeat of it (its kick-off isn't in the listing); or long gone.
        assertTrue(game("Arsenal v Chelsea", -3.0, -0.2, m = match("post", -2.5)).past)
        assertTrue(game("Arsenal v Chelsea", -1.0, -0.2, m = match("in", -2.5)).past)
        assertTrue(game("Arsenal v Chelsea", -6.0, -3.0, m = match("in", -5.0)).past)
        assertTrue(game("Arsenal v Chelsea", -3.0, -0.2).past)
        // On two channels, one still listing it: that one.
        val a = game("Arsenal v Chelsea", -3.0, -0.2)
        val b = game("Arsenal v Chelsea", -2.9, 0.5)
        assertEquals(b, SportDay.merged(listOf(a, b)).single())
    }

    @Test fun `yours leads what's live, and the live come before the rest of today`() {
        val a = game("Leeds v Hull", -1.0, 1.0)
        val b = game("Arsenal v Chelsea", -0.5, 1.0, mine = true)
        val c = game("Roma v Lazio", 2.0, 4.0)
        val d = game("Porto v Braga", 10.0, 12.0)
        val p = SportDay.page(listOf(a, b, c, d), SportDay.ALL, day)
        assertEquals(listOf(b, a, c), p.band)
        assertEquals(listOf("Later today", "Tomorrow"), p.rows.map { it.first })
        assertEquals(b, SportDay.lead(p.band))
        assertEquals("Live now", SportDay.bandName(b, day))
        assertEquals("Later today", SportDay.bandName(c, day))
    }

    @Test fun `nothing live, your next game leads and today isn't listed twice`() {
        val a = game("Leeds v Hull", 1.0, 3.0)
        val b = game("Arsenal v Chelsea", 2.0, 4.0, mine = true)
        val p = SportDay.page(listOf(a, b), SportDay.ALL, day)
        assertEquals(b, SportDay.lead(p.band))
        assertTrue(p.rows.isEmpty())
    }

    @Test fun `nothing left today, the next day fills the row`() {
        val a = game("Leeds v Hull", 12.0, 14.0)
        val b = game("Roma v Lazio", 40.0, 42.0)
        val p = SportDay.page(listOf(a, b), SportDay.ALL, day)
        assertEquals(listOf(a), p.band)
        assertEquals("Tomorrow", SportDay.bandName(a, day))
        assertEquals(listOf("Sun 27"), p.rows.map { it.first })
        assertNull(SportDay.lead(emptyList()))
    }

    @Test fun `filters are only those with a game still to see`() {
        val l = listOf(game("Leeds v Hull", -3.0, -1.0), game("NBA: Heat at Bulls", 1.0, 3.0, "Basketball"))
        assertEquals(listOf("All", "Basketball"), SportDay.filters(l))
        assertEquals(emptyList<String>(), SportDay.filters(l.take(1)))
    }

    @Test fun `a score is for the listing it belongs to`() {
        assertTrue(game("Arsenal v Chelsea", -1.0, 1.0, m = match("in", -1.0)).scored)
        // Shown again tonight, marked live: its result isn't given away, and it isn't live or over.
        val again = game("Arsenal v Chelsea", 3.0, 5.0, m = match("post", -5.0))
        assertFalse(again.scored); assertFalse(again.hidden); assertFalse(again.past); assertEquals("", again.clock)
        // Kept without spoilers till it's asked for.
        val quiet = game("Arsenal v Chelsea", -1.0, 1.0, m = match("in", -1.0, quiet = true))
        assertFalse(quiet.scored); assertTrue(quiet.hidden)
        assertTrue(game("Arsenal v Chelsea", -1.0, 1.0, m = match("in", -1.0, quiet = true), shown = true).scored)
    }

    @Test fun `finished while its listing is still on isn't live`() {
        val g = game("Arsenal v Chelsea", -2.0, 0.5, m = match("post", -2.0))
        assertFalse(g.live); assertTrue(g.past)
    }

    @Test fun `kick-off is the boards' inside a build-up`() {
        assertEquals(now + h, game("Arsenal v Chelsea", 0.5, 3.0, m = match("pre", 1.0)).start)
        assertEquals(now + h / 2, game("Arsenal v Chelsea", 0.5, 3.0, m = match("pre", 4.0)).start)
    }

    @Test fun `the event and its part`() {
        assertEquals("Abu Dhabi Grand Prix" to "Qualifying", SportDay.eventName("Formula 1: Abu Dhabi Grand Prix - Qualifying"))
        assertEquals("Nedbank Golf Challenge" to "Round 3", SportDay.eventName("Nedbank Golf Challenge: Round 3"))
        assertEquals("UFC 320" to "", SportDay.eventName("UFC 320"))
        assertEquals("Arsenal" to "Chelsea", LiveHome.sideNames("Premier League: Arsenal v Chelsea"))
        assertEquals("Newcastle" to "Manchester City", LiveHome.sideNames("Newcastle / Manchester City - Football. Premier League. 17e journée"))
        assertEquals("Newcastle" to "Manchester City", LiveHome.sideNames("Newcastle / Manchester City : Football. Premier League. 17e journée"))
        assertNull(LiveHome.sideNames("PGA Tour Golf"))
    }

    @Test fun `an event's part isn't a team`() {
        val g = game("Cricket: Test 3 - Day 1", 1.0, 3.0, "Cricket")
        assertFalse(g.versus); assertEquals("Test 3" to "Day 1", g.title to g.part)
        assertEquals("Australia v BLACKCAPS" to "3rd Test D1", SportDay.eventName("Intl Cricket: Australia v BLACKCAPS : Australia v BLACKCAPS: 3rd Test D1"))
        assertTrue(game("Primeira Liga: Porto - Braga", 1.0, 3.0).versus)
    }

    @Test fun `games at once get a line each, and one after another share it`() {
        val a = game("Leeds v Hull", 0.0, 2.0); val b = game("Roma v Lazio", 1.0, 3.0); val c = game("Porto v Braga", 2.0, 4.0)
        val m = game("Arsenal v Chelsea", 0.0, 2.0, mine = true)
        val lanes = SportDay.lanes(listOf(c, b, a, m))
        assertEquals(listOf("Following", "Football", "Football"), lanes.map { it.name })
        assertEquals(listOf(a, c), lanes[1].games)
        assertEquals(listOf(b), lanes[2].games)
    }

    @Test fun `rare sports share a line's name when there are many`() {
        val l = listOf("Football", "Basketball", "Hockey", "Golf", "Tennis", "Boxing").flatMapIndexed { i, sp ->
            List(if (i < 3) 3 else 1) { n -> game("$sp $n thing", n * 2.0, n * 2.0 + 2, sp) }
        }
        assertEquals(listOf("Football", "Basketball", "Hockey", "More sport"), SportDay.lanes(l).map { it.name }.distinct())
    }

    @Test fun `up and down keep to the time looked at`() {
        val a = game("Leeds v Hull", 0.0, 2.0); val b = game("Heat at Bulls", 0.0, 1.0, "Basketball"); val c = game("Jazz at Suns", 4.0, 6.0, "Basketball")
        val lanes = SportDay.lanes(listOf(a, b, c))
        assertEquals(SportDay.Spot(1, 1), SportDay.step(lanes, SportDay.Spot(0, 0), 1, now + 5 * h))
        assertEquals(SportDay.Spot(1, 0), SportDay.step(lanes, SportDay.Spot(0, 0), 1, now + h / 2))
        assertNull(SportDay.step(lanes, SportDay.Spot(0, 0), -1, now))
        assertNull(SportDay.step(lanes, SportDay.Spot(1, 0), 1, now))
        assertEquals(now..(now + 6 * h), SportDay.span(lanes))
    }

    @Test fun `the same two teams the next night are another game`() {
        val had = listOf(airing("NBA: Heat at Bulls", 0.0, 2.5))
        assertEquals(0, LiveHome.sameBroadcast(had, now + 5 * h, now + 7 * h, true))
        assertEquals(-1, LiveHome.sameBroadcast(had, now + 24 * h, now + 26 * h, true))
        assertEquals(-1, LiveHome.sameBroadcast(had, now + 5 * h, now + 7 * h, false))
    }

    @Test fun `one game under two titles is one, on all its channels`() {
        val m = match("in", -1.0)
        val a = game("NBA: Arsenal v Chelsea", -1.0, 1.0, m = m)
        val b = game("Futbol: Arsenal - Chelsea", -0.9, 1.0, mine = true, m = m)
        val again = game("Arsenal x Chelsea (R)", 5.0, 7.0, m = m)
        val s1 = game("Inside the NBA", 1.0, 2.0); val s2 = game("Inside the NBA: Friday", 1.0, 2.0); val s3 = game("Inside the NBA", 5.0, 6.0)
        val l = SportDay.merged(listOf(a, b, again, s1, s2, s3))
        assertEquals(listOf(b, s1, s3), l)
        assertEquals(listOf(b.a, a.a), l[0].channels)
        assertEquals(2, l[1].channels.size)
        assertEquals("bills de buffalo" to true, LiveHome.teamsKey("Football NFL : Bills de Buffalo c. Broncos de Denver")!!.substringBefore('|') to true)
    }

    @Test fun `white words read on every ground`() {
        for (c in intArrayOf(0xFFFFFFFF.toInt(), 0xFFFDE100.toInt(), 0xFF6CABDD.toInt(), 0xFFE20520.toInt(), 0xFF000000.toInt(), 0xFFFF7900.toInt()))
            assertTrue(Integer.toHexString(c), SportDay.contrast(SportDay.ground(c)) >= 4.5)
        for (s in LiveSport.SPORTS) assertTrue(s[0], SportDay.contrast(SportDay.sportColor(s[0])) >= 4.5)
    }
}
