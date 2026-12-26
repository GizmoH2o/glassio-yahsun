package com.glasslauncher.tv.live

import com.glasslauncher.tv.live.LiveFacts.Aired
import com.glasslauncher.tv.live.LiveFacts.Kick
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

class LiveFactsTest {
    private val hour = 3_600_000L
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(y: Int, m: Int, d: Int, h: Int): Long = GregorianCalendar(utc).apply { clear(); set(y, m - 1, d, h, 0) }.timeInMillis
    private val off = at(2026, 12, 26, 17)

    @Test fun aMatchByItsKickOff() {
        fun k(from: Long, hours: Double, vararg offs: Long) = LiveFacts.kick(from, from + (hours * hour).toLong(), offs)
        assertEquals(Kick.LIVE, k(off, 2.0, off))
        assertEquals(Kick.LIVE, k(off - hour, 3.5, off))                 // the build-up in it
        assertEquals(Kick.LIVE, k(off + hour / 6, 2.0, off))             // listed a few minutes late
        assertEquals(Kick.NONE, k(off - 2 * hour, 2.0, off))             // over before it starts: a preview
        assertEquals(Kick.NONE, k(off + 2 * hour, 2.0, off))             // may still be on
        assertEquals(Kick.AGAIN, k(off + 6 * hour, 2.0, off))
        assertEquals(Kick.NONE, k(off + 80 * hour, 2.0, off))            // too long ago to say
        assertEquals(Kick.NONE, k(off - 20 * hour, 2.0, off))            // before: another game of theirs
        assertEquals(Kick.LIVE, k(off + 24 * hour, 3.0, off, off + 24 * hour))      // a series: the next day's game
        assertEquals(Kick.LIVE, k(off + 4 * hour, 3.0, off, off + 4 * hour))        // two in a day
        assertEquals(Kick.NONE, k(off + 26 * hour, 3.0, off, off + 24 * hour))
        assertEquals(Kick.NONE, k(off, 2.0))
    }

    @Test fun anotherSideOrYearIsAnotherGame() {
        for (t in listOf("Premier League 26/27 : Hull City v Liverpool", "Rangers vs Celtic - 2026/27", "Rangers v Celtic 26/12", "Rangers v Celtic 11/12"))
            assertTrue(t, LiveFacts.sameSide(t, 2026))
        assertTrue(LiveFacts.sameSide("Rangers vs Celtic - 2026/27", 2027))
        for (t in listOf("Arsenal Women v Chelsea", "England U21 v Spain", "Under-19: Ajax v PSV", "Brazil v Italy 1982", "Liverpool Legends v Milan",
            "Rangers vs Celtic - 2022/23", "Rangers v Celtic 22/23"))
            assertFalse(t, LiveFacts.sameSide(t, 2026))
    }

    @Test fun anEpisodeByTheDayItAired() {
        val start = at(2026, 12, 26, 20)
        fun a(day: Int, home: Boolean, fresh: Boolean) = LiveFacts.aired(day, start, utc, home, fresh)
        assertEquals(Aired.NEW, a(20261226, true, false))
        assertEquals(Aired.NEW, a(20261226, false, false))
        assertEquals(Aired.NONE, a(20261225, true, false))
        assertEquals(Aired.NONE, a(20270103, true, true))
        assertEquals(Aired.REPEAT, a(20261126, true, false))
        assertEquals(Aired.DOUBT, a(20261126, true, true))          // the guide says NEW: neither
        assertEquals(Aired.REPEAT, a(20240105, true, true))
        assertEquals(Aired.NONE, a(20261126, false, false))         // abroad it may be new
        assertEquals(Aired.NONE, a(20240105, false, true))
        assertEquals(Aired.REPEAT, a(20240105, false, false))
        assertEquals(Aired.NONE, a(0, true, false))
        assertEquals("GB", LiveFacts.land("dave.uk")); assertEquals("US", LiveFacts.land("hbo.us")); assertEquals("", LiveFacts.land("x"))
    }

    @Test fun anEpisodeByItsName() {
        val s = LiveAirDates.read(JSONObject("""{"origin_country":["US"],"season/11":{"episodes":[
            {"episode_number":1,"name":"House Full of Memories","air_date":"2026-12-27"},
            {"episode_number":2,"name":"Pilot","air_date":"2027-01-03"},{"episode_number":3,"name":"Pilot","air_date":"2027-01-10"},
            {"episode_number":4,"name":"Episode 4","air_date":"2027-01-17"},{"episode_number":5,"name":"The Turtle Boy","air_date":null}]}}"""), 11, 0)
        assertEquals(setOf("US"), s.lands)
        assertEquals(20261227, s.day("House Full of Memories", 1))
        assertEquals(20261227, s.day("house full of memories", 90))      // the guide's own numbering
        assertEquals(0, s.day("Another Name", 1))                        // the number alone isn't enough
        assertEquals(20270110, s.day("Pilot", 3)); assertEquals(0, s.day("Pilot", 9))
        assertEquals(20270117, s.day("Episode 4", 4)); assertEquals(0, s.day("Episode 4", 5))
        assertEquals(0, s.day("Turtle Boy", 5))
        assertEquals(Triple(28, 4, "storming"), LiveAirDates.episodeOf("S28 E04 Storming\nX"))
        assertNull(LiveAirDates.episodeOf("S20 E18 This week we are on the coast"))
        assertEquals(0, LiveAirDates.read(JSONObject("{}"), 1, 0).day("X", 1))
    }

    @Test fun aSeasonReadAgain() {
        val day = 24 * hour
        fun s(aired: Int, at: Long) = LiveAirDates.Season(at, emptySet(), listOf("a"), intArrayOf(1), intArrayOf(aired))
        val read = at(2026, 12, 20, 0)
        assertFalse(s(20261218, read).stale(read + day))
        assertTrue(s(20261218, read).stale(read + 3 * day))
        assertFalse(s(20200101, read).stale(read + 3 * day))
        assertTrue(s(20200101, read).stale(read + 31 * day))
        assertTrue(s(0, read).stale(read + 3 * day))        // not there yet
    }

    @Test fun whatTheGuideSaidIsKept() {
        val p = Xtream.Program().apply { fresh = true; premiere = true }
        assertEquals(9, LiveFacts.marks(p))
        p.said = 9; p.fresh = false; p.premiere = false; p.repeat = true       // settled: a repeat
        assertEquals(9, LiveFacts.marks(p))
    }

    @Test fun numbersAloneTellRepeats() {
        val now = 1_000_000 * hour
        var id = 0L
        val r = LiveTags.Reader()
        fun show(epg: String, at: Int, title: String, about: String, fresh: Boolean = false): Long {
            r.add(++id, epg, now + at * hour, now + (at + 1) * hour, title, Xtream.fold(title), about, fresh, false); return id
        }
        for (i in 0 until 12) show("a.us", 200 + i, "Show ${i % 5}", "Something")
        val text = "S20 E18 This week we are on the north east coast"
        val first = show("a.us", 0, "Fishing", text)
        val again = show("a.us", 30, "Fishing", text)
        val other = show("a.us", 50, "Fishing", "S20 E18 Paul goes inland to look for trout")
        val d1 = show("a.us", 1, "Tonight", "S46 E90 News and features about performers", true)
        val d2 = show("a.us", 25, "Tonight", "S46 E90 News and features about performers", true)
        val b = r.bits(null, now)
        assertNull(b[first]); assertEquals(LiveTags.SEEN, b[again]); assertNull(b[other])
        assertNull(b[d1]); assertNull(b[d2])        // a daily show whose number stands still
        assertNull(LiveTags.identity("S20 E18")); assertNull(LiveTags.identity("No numbers at all here"))
        assertNotEquals(LiveTags.identity(text), LiveTags.identity("$text again"))
    }

    @Test fun doubtShowsNothing() {
        val p = Xtream.Program().apply { fresh = true; doubt = true }
        assertEquals(0, LiveTags.tag(p, 0))
    }

    @Test fun aGameCalledOffHasNoKickOff() {
        fun ev(name: String) = LiveMatchCards.read(JSONObject("""{"date":"2026-12-26T17:00Z","status":{"type":{"name":"$name","state":"post"}},
            "competitions":[{"competitors":[{"homeAway":"home","team":{"displayName":"Hull City"}},{"homeAway":"away","team":{"displayName":"Liverpool"}}]}]}"""))!!
        assertTrue(ev("STATUS_POSTPONED").off); assertFalse(ev("STATUS_FULL_TIME").off)
        assertEquals(26, GregorianCalendar(utc).apply { timeInMillis = ev("X").start }.get(Calendar.DAY_OF_MONTH))
    }
}
