package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Following, by kind: what's followed sorted into teams, leagues and shows, and the popular ones found by what's followed. */
class LivePopularTest {
    private fun kind(term: String, found: Boolean = false) = LivePopular.kind(term, found)

    @Test fun teams() {
        assertEquals(LivePopular.Kind.TEAM, kind("Arsenal"))
        assertEquals(LivePopular.Kind.TEAM, kind("Man Utd"))
        assertEquals(LivePopular.Kind.TEAM, kind("Glasgow Rangers"))
        assertEquals(LivePopular.Kind.TEAM, kind("Atlético Madrid"))
        assertEquals(LivePopular.Kind.TEAM, kind("Kansas City Chiefs"))
        // One ESPN found by its name.
        assertEquals(LivePopular.Kind.TEAM, kind("Wrexham", found = true))
    }

    @Test fun leaguesAndSports() {
        assertEquals(LivePopular.Kind.LEAGUE, kind("Premier League"))
        assertEquals(LivePopular.Kind.LEAGUE, kind("LaLiga"))
        assertEquals(LivePopular.Kind.LEAGUE, kind("F1"))
        assertEquals(LivePopular.Kind.LEAGUE, kind("Formula 1"))
        assertEquals(LivePopular.Kind.LEAGUE, kind("Carabao Cup"))
        assertEquals(LivePopular.Kind.LEAGUE, kind("World Darts Championship"))
        assertEquals(LivePopular.Kind.LEAGUE, kind("Snooker"))
        assertEquals(LivePopular.Kind.LEAGUE, kind("NFL"))
        // A league, even when ESPN's look-up had it as found.
        assertEquals(LivePopular.Kind.LEAGUE, kind("Champions League", found = true))
    }

    @Test fun shows() {
        assertEquals(LivePopular.Kind.SHOW, kind("Match of the Day"))
        assertEquals(LivePopular.Kind.SHOW, kind("The Simpsons"))
        assertEquals(LivePopular.Kind.SHOW, kind("Gogglebox"))
    }

    @Test fun popularFoundByWhatsFollowed() {
        assertEquals("Tottenham", LivePopular.team("tottenham hotspur")?.name)
        assertEquals("Atlético Madrid", LivePopular.team("Atletico Madrid")?.name)
        assertEquals("LaLiga", LivePopular.league("La Liga")?.name)
        assertEquals("Formula 1", LivePopular.league("F1")?.name)
        assertNull(LivePopular.team("The Simpsons"))
        assertTrue(LivePopular.picture("Arsenal").endsWith("/359.png"))
        assertEquals("", LivePopular.picture("MotoGP"))
    }

    @Test fun usFirstOnAUsTv() {
        assertEquals("Premier League", LivePopular.ordered("GB").first().name)
        assertEquals("NFL", LivePopular.ordered("US").first().name)
        assertEquals(LivePopular.LEAGUES.size, LivePopular.ordered("US").size)
        // What's followed goes first: a football team on a US TV, football's leagues first (in their own order).
        assertEquals("Premier League", LivePopular.ordered("US", listOf("Manchester United")).first().name)
        assertEquals("NBA", LivePopular.ordered("GB", listOf("Boston Celtics")).first().name)
        assertEquals("Premier League", LivePopular.withTeams("US", listOf("Formula 1", "Arsenal"))[0].name)
        for (l in LivePopular.withTeams("GB")) assertTrue(l.teams.isNotEmpty())
        // Every popular team is followed by a name the guide's matches have.
        for (l in LivePopular.LEAGUES) for (t in l.teams) assertNotNull(t.term, LivePopular.team(t.term))
    }
}
