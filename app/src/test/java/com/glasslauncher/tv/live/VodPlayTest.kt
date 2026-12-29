package com.glasslauncher.tv.live

import org.junit.Assert.*
import org.junit.Test

class VodPlayTest {
    private val film = VodEntry("11", 550, 1999, "mkv", 0, 0, "Fight Club (1999)")
    private fun ep(s: Int, n: Int, t: String = "") = VodEpisode("$s-$n", s, n, "mkv", t)

    @Test fun goesToThePlayerAndBack() {
        val p = VodPlay(true, "tt1", 7, "A \"show\"", 2001, listOf(film, film), 2, 5, "It's on", 1)
        val b = VodPlay.of(p.json().toString())!!
        assertEquals(p.json().toString(), b.json().toString())
        assertEquals("tt1:2:5", b.key())
        assertEquals(1, b.copy)
        assertNull(VodPlay.of(null)); assertNull(VodPlay.of("{}")); assertNull(VodPlay.of("{\"copies\":[]}"))
    }

    @Test fun keyWithoutImdb() {
        assertEquals("movie550", VodPlay(false, "", 550, "Fight Club", 1999, listOf(film)).key())
        assertEquals("tv550:1:2", VodPlay(true, "", 550, "X", 1999, listOf(film), 1, 2).key())
        assertEquals("fightclub", VodPlay(false, "", 0, "Fight Club", 1999, listOf(film)).key())
    }

    @Test fun skipsStayInside() {
        assertEquals(0, VodPlay.target(4000, -10_000, 100_000))
        assertEquals(99_000, VodPlay.target(95_000, 10_000, 100_000))
        assertEquals("its length isn't known yet", 105_000, VodPlay.target(95_000, 10_000, 0))
        assertEquals(10_000, VodPlay.step(0)); assertEquals(60_000, VodPlay.step(20))
    }

    @Test fun resumes() {
        val hour = 3600_000L
        assertEquals(0, VodPlay.resume(20_000, 2 * hour))
        assertEquals(30 * 60_000L, VodPlay.resume(30 * 60_000L, 2 * hour))
        assertEquals("at the credits it's over", 0, VodPlay.resume(115 * 60_000L, 2 * hour))
        assertEquals("a five minute episode's half minute is a tenth of it", 30_000, VodPlay.resume(30_000, 300_000))
    }

    @Test fun nextEpisode() {
        val l = listOf(ep(2, 1), ep(1, 2), ep(1, 1), ep(0, 1), ep(0, 2))
        assertEquals("1-2", VodPlay.next(l, 1, 1)!!.ref)
        assertEquals("2-1", VodPlay.next(l, 1, 2)!!.ref)
        assertNull(VodPlay.next(l, 2, 1))
        assertEquals("0-2", VodPlay.next(l, 0, 1)!!.ref)
        assertNull("a special doesn't go on to the first season", VodPlay.next(l, 0, 2))
    }

    @Test fun labels() {
        assertEquals("S1 E2", VodPlay.label(1, 2, "Episode 2"))
        assertEquals("S1 E2", VodPlay.label(1, 2, ""))
        assertEquals("S1 E2  ·  Cat's in the Bag", VodPlay.label(1, 2, "Breaking Bad - S01E02 - Cat's in the Bag"))
    }

    @Test fun failures() {
        assertEquals(VodPlay.Failure.LIMIT, VodPlay.Failure.of(469, 2004))
        assertEquals(VodPlay.Failure.MISSING, VodPlay.Failure.of(404, 2004))
        assertEquals(VodPlay.Failure.NETWORK, VodPlay.Failure.of(502, 2004))
        assertEquals(VodPlay.Failure.NETWORK, VodPlay.Failure.of(0, 2001))
        assertEquals(VodPlay.Failure.UNPLAYABLE, VodPlay.Failure.of(0, 4003))
        assertEquals(VodPlay.Failure.UNPLAYABLE, VodPlay.Failure.of(0, 3003))
    }

    @Test fun stillWatching() {
        val s = VodStill(3)
        repeat(3) { assertFalse(s.ask()); s.began() }
        assertTrue(s.ask())
        s.pressed()
        assertFalse(s.ask())
        val never = VodStill(0)
        repeat(50) { never.began() }
        assertFalse(never.ask())
    }

    @Test fun `the place here unless it was watched elsewhere later`() {
        fun at(percent: Int, time: Long) = VodPlaces.Place(1, 2, percent, time, false)
        val here = at(40, 1_000_000)
        assertEquals(here, VodPlaces.newest(here, null))
        assertEquals(here, VodPlaces.newest(here, at(41, 9_000_000)))       // the account's copy of this one
        assertEquals(here, VodPlaces.newest(here, at(70, 1_060_000)))
        assertEquals(70, VodPlaces.newest(here, at(70, 9_000_000))!!.percent)
        assertEquals(70, VodPlaces.newest(null, at(70, 1))!!.percent)
    }

    @Test fun `choosing an episode first survives the way to the player`() {
        val p = VodPlay(true, "tt1", 2, "Show", 2020, listOf(film), pick = true)
        assertEquals(true, VodPlay.of(p.json().toString())!!.pick)
        assertEquals(false, p.at(1, 2, "").pick)
    }

    @Test fun `the display rate a film's frames fit`() {
        val tv = listOf(60f, 50f, 59.94f, 23.976f, 24f)
        assertEquals(3, LivePlayers.rate(tv, 23.976f))
        assertEquals(1, LivePlayers.rate(tv, 25f))
        assertEquals(-1, LivePlayers.rate(listOf(60f), 25f))
    }

    @Test fun `its picture and logo stay with every episode and copy, and come back from text`() {
        val p = VodPlay(true, "tt1", 2, "Show", 2020, listOf(film, film), pick = true).art("https://a/b.jpg", "https://a/l.png")
        for (q in listOf(p.at(1, 2, "x"), p.withCopy(1), p.known("tt9", 3), VodPlay.of(p.json().toString())!!)) {
            assertEquals("https://a/b.jpg", VodArt.backOf(q))
            assertEquals("https://a/l.png", VodArt.logoOf(q))
        }
        val bare = VodPlay(false, "tt5", 0, "Film", 0, listOf(film))
        assertTrue(VodArt.logoOf(bare).contains("/tt5/"))
        assertEquals("", VodArt.backOf(VodPlay(false, "", 5, "Film", 0, listOf(film))))
    }

    @Test fun `the logo fills as it loads`() {
        val steps = listOf(VodPlay.filled(false, 0, 0), VodPlay.filled(true, 0, 0), VodPlay.filled(true, 4000, 0), VodPlay.filled(true, 5000, 1400), VodPlay.filled(true, 6000, 3000))
        assertEquals(steps.sorted(), steps)
        assertEquals(1f, VodPlay.filled(true, 100, 9000), 0.001f)
    }

    @Test fun `each time it runs out it gathers more, up to a limit`() {
        assertEquals(listOf(0L, 6000L, 12_000L, 24_000L, 24_000L), (0..4).map { VodPlay.reserve(it) })
        assertEquals(24_000L, VodPlay.reserve(500))
    }

    @Test fun nextOneLoadedAhead() {
        assertEquals(0L, VodPlay.ahead(50_000, 0, 600_000))           // all of it this one's
        assertEquals(0L, VodPlay.ahead(20_000, 580_000, 600_000))     // this one's end, no more
        assertEquals(77_000L, VodPlay.ahead(87_000, 590_000, 600_000))
        assertEquals(120_000L, VodPlay.ahead(120_000, 600_200, 600_000))      // stopped a little past the length said
    }

    @Test fun `a break at the very end is its end, one place breaking again and again is the file`() {
        val b = VodBreaks()
        val h = 3_600_000L
        assertEquals(VodBreaks.Then.OVER, b.broke(h - 3000, h))
        assertEquals(VodBreaks.Then.RETRY, b.broke(600_000, h))
        assertEquals(VodBreaks.Then.RETRY, b.broke(603_000, h))
        assertEquals(VodBreaks.Then.BAD, b.broke(604_000, h))
        assertEquals(VodBreaks.Then.RETRY, b.broke(1_800_000, h))      // elsewhere: from the start again
        b.clear()
        assertEquals(VodBreaks.Then.RETRY, b.broke(1_800_000, h))
        assertEquals(VodBreaks.Then.RETRY, b.broke(5000, 0))           // its length isn't known
    }
}
