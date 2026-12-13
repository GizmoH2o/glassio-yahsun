package com.glasslauncher.tv.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Arrays

/** Match cards: a board's event read, a show's sides matched to its teams, and two colours told apart. */
class LiveMatchCardsTest {
    companion object {
        private const val EVENT = "{\"id\":\"1\",\"date\":\"2026-11-08T20:00Z\",\"status\":{\"type\":{\"state\":\"in\",\"shortDetail\":\"63'\"}}," +
            "\"competitions\":[{\"competitors\":[" +
            "{\"homeAway\":\"home\",\"score\":\"2\",\"team\":{\"displayName\":\"Atalanta\",\"shortDisplayName\":\"Atalanta\",\"abbreviation\":\"ATA\"," +
            "\"logo\":\"https://a/ata.png\",\"color\":\"1e71b8\",\"alternateColor\":\"000000\"}}," +
            "{\"homeAway\":\"away\",\"score\":\"1\",\"team\":{\"displayName\":\"Kairat Almaty\",\"shortDisplayName\":\"Kairat\",\"abbreviation\":\"KAI\"," +
            "\"logo\":\"https://a/kai.png\",\"color\":\"ffd700\",\"alternateColor\":\"000000\"}}]}]}"
    }

    @Test
    fun readsTheTeamsAndTheScore() {
        val m = LiveMatchCards.read(JSONObject(EVENT))
        assertNotNull(m)
        assertEquals("Atalanta", m!!.homeName)
        assertEquals("https://a/kai.png", m.awayLogo)
        assertEquals(0xFF1E71B8.toInt(), m.homeColor)
        assertEquals(0xFFFFD700.toInt(), m.awayColor)
        assertEquals(2, m.homeScore)
        assertEquals("in", m.state)
        assertTrue(m.drawable())
    }

    @Test
    fun aShowIsTheMatchEitherWayRound() {
        val m = LiveMatchCards.read(JSONObject(EVENT))!!
        assertTrue(LiveMatchCards.`is`(m, "atalanta", "kairat"))
        assertTrue(LiveMatchCards.`is`(m, "kairat almaty", "atalanta"))
        assertFalse(LiveMatchCards.`is`(m, "atalanta", "inter"))
    }

    @Test
    fun namesMatchWholeWordsOnly() {
        assertTrue(LiveMatchCards.named("manchester united", Arrays.asList("manchester united", "man utd")))
        assertTrue(LiveMatchCards.named("kairat", Arrays.asList("kairat almaty")))
        assertFalse(LiveMatchCards.named("man", Arrays.asList("manchester city")))
        assertFalse(LiveMatchCards.named("", Arrays.asList("arsenal")))
    }

    @Test
    fun coloursAreToldApart() {
        assertEquals(0xFF112233.toInt(), LiveMatchCards.colour("#112233"))
        assertEquals(0, LiveMatchCards.colour("nope"))
        // Two reds: the away team's second colour.
        val two = LiveMatchCards.distinct(0xFFC8102E.toInt(), 0xFFFFFFFF.toInt(), 0xFFD00020.toInt(), 0xFF0A2240.toInt())
        assertEquals(0xFFC8102E.toInt(), two[0])
        assertEquals(0xFF0A2240.toInt(), two[1])
        // Juventus: black, so its second colour (white), where its dark crest shows.
        assertEquals(0xFFFFFFFF.toInt(), LiveMatchCards.distinct(0xFF482E92.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt())[1])
        // None given: greys that differ.
        val none = LiveMatchCards.distinct(0, 0, 0, 0)
        assertTrue(none[0] != none[1])
    }

    /** The league a match is in: its id (in the event's uid) and its name (the note under it, without the round). */
    @Test
    fun readsTheLeague() {
        val ev = JSONObject(EVENT)
        ev.put("uid", "s:600~l:775~e:401")
        ev.getJSONArray("competitions").getJSONObject(0).put("altGameNote", "UEFA Champions League, League Phase")
        val m = LiveMatchCards.read(ev)!!
        assertEquals("775", m.leagueId)
        assertEquals("UEFA Champions League", m.league)
        assertEquals("", m.leagueLogo)
    }

    /** ESPN's list of soccer leagues: each league's id to its short name and logo. */
    @Test
    fun readsTheLeagueList() {
        val json = "{\"leagues\":[{\"id\":\"740\",\"slug\":\"esp.1\",\"name\":\"Spanish LALIGA\",\"abbreviation\":\"LALIGA\"," +
            "\"logos\":[{\"href\":\"https://a/15.png\"}]},{\"id\":\"9\",\"name\":\"No logo\"}]}"
        val l = LiveMatchCards.leagues(json)
        assertEquals("LALIGA", l["740"]!![0])
        assertEquals("https://a/15.png", l["740"]!![1])
        assertEquals("", l["9"]!![1])
    }

    /** The American boards are one league each, with ESPN's logo for it. */
    @Test
    fun aBoardsOwnLeague() {
        assertEquals("NFL", LiveMatchCards.boardLeague("football/nfl")!![0])
        assertEquals("https://a.espncdn.com/i/teamlogos/leagues/500/nba.png", LiveMatchCards.boardLeague("basketball/nba")!![1])
        assertEquals(null, LiveMatchCards.boardLeague("soccer/all"))
    }

    /** The same two teams twice in the days read: a listing is the match nearest its start, none twelve hours off. */
    @Test
    fun theMatchNearestTheListing() {
        val first = LiveMatchCards.read(JSONObject(EVENT))!!
        val again = LiveMatchCards.read(JSONObject(EVENT))!!
        first.start = 1_000_000_000_000L
        again.start = first.start + 4 * 86_400_000L
        val both: List<LiveMatchCards.Match> = Arrays.asList(first, again)
        assertEquals(first, LiveMatchCards.nearest(both, "atalanta", "kairat", first.start - 15 * 60_000L))
        // The build-up starts up to three hours before kick-off; a listing nine hours before is another programme.
        assertEquals(first, LiveMatchCards.nearest(both, "atalanta", "kairat", first.start - 150 * 60_000L))
        assertEquals(null, LiveMatchCards.nearest(both, "atalanta", "kairat", first.start - 9 * 3600_000L))
        assertEquals(again, LiveMatchCards.nearest(both, "kairat", "atalanta", again.start + 2 * 3600_000L))
        assertEquals(null, LiveMatchCards.nearest(both, "atalanta", "kairat", first.start + 2 * 86_400_000L))
        assertEquals(first, LiveMatchCards.nearest(both, "atalanta", "kairat", 0))
    }

    /** A day as ESPN's boards take it: US Eastern time. */
    @Test
    fun aBoardsDay() {
        assertEquals("20261204", LiveMatchCards.day(1796443200000L))     // 5 Dec 2026 04:00 UTC = 4 Dec 23:00 in New York
    }

    /** A board names its own league (Premiership Rugby, NCAAF…): its short name and logo, read from the board. */
    @Test
    fun aBoardNamesItsLeague() {
        val board = JSONObject("{\"leagues\":[{\"abbreviation\":\"Prem Rugby\",\"name\":\"Gallagher Premiership\"," +
            "\"logos\":[{\"href\":\"https://a/prem.png\"}]}],\"events\":[]}")
        assertEquals("Prem Rugby", LiveMatchCards.boardLeagueOf(board)!![0])
        assertEquals("https://a/prem.png", LiveMatchCards.boardLeagueOf(board)!![1])
        // Soccer's board of every league names none: each match has its own.
        assertEquals(null, LiveMatchCards.boardLeagueOf(JSONObject("{\"leagues\":[{}],\"events\":[]}")))
        assertEquals(null, LiveMatchCards.boardLeagueOf(JSONObject("{\"events\":[]}")))
    }
}
