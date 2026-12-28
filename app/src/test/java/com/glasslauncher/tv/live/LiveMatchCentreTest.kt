package com.glasslauncher.tv.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Match Centre from ESPN's match summary (the shapes copied from a real one). */
class LiveMatchCentreTest {
    private val summary = """{
      "header":{"league":{"name":"English Premier League","slug":"eng.1"},"competitions":[{
        "status":{"type":{"state":"post","shortDetail":"FT"}},
        "competitors":[
          {"homeAway":"away","score":"1","team":{"abbreviation":"COV","displayName":"Coventry City"}},
          {"homeAway":"home","score":"3","team":{"abbreviation":"EVE","displayName":"Everton"}}]}]},
      "boxscore":{"teams":[
        {"homeAway":"home","statistics":[
          {"name":"possessionPct","label":"Possession","displayValue":"49.8"},
          {"name":"totalShots","label":"SHOTS","displayValue":"16"},
          {"name":"shotsOnTarget","label":"ON GOAL","displayValue":"7"},
          {"name":"wonCorners","label":"Corner Kicks","displayValue":"2"},
          {"name":"accuratePasses","label":"Accurate Passes","displayValue":"344"}]},
        {"homeAway":"away","statistics":[
          {"name":"possessionPct","label":"Possession","displayValue":"50.2"},
          {"name":"totalShots","label":"SHOTS","displayValue":"9"},
          {"name":"shotsOnTarget","label":"ON GOAL","displayValue":"3"},
          {"name":"wonCorners","label":"Corner Kicks","displayValue":"5"}]}]},
      "rosters":[
        {"homeAway":"away","formation":"4-4-2","roster":[
          {"starter":true,"jersey":"1","athlete":{"displayName":"Keeper A","shortName":"K. A"},"position":{"abbreviation":"G"}}]},
        {"homeAway":"home","formation":"4-2-3-1","roster":[
          {"starter":true,"jersey":"1","athlete":{"displayName":"Jordan Pickford","shortName":"J. Pickford"},"position":{"abbreviation":"G"}},
          {"starter":false,"jersey":"12","athlete":{"displayName":"Sub B","shortName":"S. B"},"position":{"abbreviation":"SUB"}}]}],
      "keyEvents":[
        {"type":{"text":"Kickoff"},"clock":{"displayValue":""}},
        {"type":{"text":"Goal"},"clock":{"displayValue":"52'"},"team":{"displayName":"Coventry City"},"scoringPlay":true,
         "participants":[{"athlete":{"displayName":"Yann Gboho"}}]},
        {"type":{"text":"Goal - Header"},"clock":{"displayValue":"60'"},"team":{"displayName":"Everton"},"scoringPlay":true,
         "participants":[{"athlete":{"displayName":"Beto"}}]},
        {"type":{"text":"Yellow Card"},"clock":{"displayValue":"63'"},"team":{"displayName":"Everton"},
         "participants":[{"athlete":{"displayName":"James Garner"}}]},
        {"type":{"text":"Red Card"},"clock":{"displayValue":"70'"},"team":{"displayName":"Coventry City"},
         "participants":[{"athlete":{"displayName":"Liam Kelly"}}]},
        {"type":{"text":"Substitution"},"clock":{"displayValue":"73'"},"team":{"displayName":"Everton"},
         "participants":[{"athlete":{"displayName":"Jake O'Brien"}},{"athlete":{"displayName":"Merlin Rohl"}}]},
        {"type":{"text":"Start Delay"},"clock":{"displayValue":"47'"}}],
      "standings":{"groups":[{"standings":{"entries":[
        {"team":"Arsenal","id":"359","stats":[
          {"name":"rank","displayValue":"1"},{"name":"gamesPlayed","displayValue":"9"},{"name":"wins","displayValue":"8"},
          {"name":"ties","displayValue":"0"},{"name":"losses","displayValue":"1"},{"name":"pointDifferential","displayValue":"+9"},
          {"name":"points","displayValue":"24"}]},
        {"team":"Everton","id":"368","stats":[
          {"name":"rank","displayValue":"7"},{"name":"gamesPlayed","displayValue":"9"},{"name":"wins","displayValue":"4"},
          {"name":"ties","displayValue":"2"},{"name":"losses","displayValue":"3"},{"name":"pointDifferential","displayValue":"+2"},
          {"name":"points","displayValue":"14"}]}]}}]}
    }"""

    private val d get() = LiveMatchCentre.parse(JSONObject(summary))

    @Test fun `the two sides, whichever order they come in`() {
        assertEquals("EVE", d.home)
        assertEquals("COV", d.away)
        assertEquals(3, d.homeScore)
        assertEquals(1, d.awayScore)
        assertEquals("FT", d.clock)
        assertEquals("post", d.state)
        assertEquals("English Premier League", d.league)
    }

    @Test fun `the stats worth showing, in order, for both sides`() {
        val s = d.stats
        assertEquals("Possession", s[0].label)
        assertEquals("50%", s[0].home)
        assertEquals("50%", s[0].away)
        assertEquals("Shots", s[1].label)
        assertEquals("16", s[1].home)
        assertEquals("9", s[1].away)
    }

    @Test fun `a stat only one side has isn't shown`() {
        assertFalse(d.stats.any { it.label == "Accurate Passes" })
    }

    @Test fun `a stat's share of the bar`() {
        assertEquals(0.75f, LiveMatchCentre.share("3", "1"), 0.001f)
        assertEquals(0.5f, LiveMatchCentre.share("0", "0"), 0.001f)
        assertEquals(0.6f, LiveMatchCentre.share("60%", "40%"), 0.001f)
        assertEquals(8f / 13, LiveMatchCentre.share("8-13", "5-13"), 0.001f)
        assertEquals(0.75f, LiveMatchCentre.share("45:00", "15:00"), 0.001f)
    }

    @Test fun `a stat neither side has is told apart from a level one`() {
        val none = LiveMatchCentre.Stat().apply { home = "0"; away = "0" }
        val level = LiveMatchCentre.Stat().apply { home = "2"; away = "2" }
        assertTrue(LiveMatchCentre.none(none))
        assertFalse(LiveMatchCentre.none(level))
    }

    @Test fun `each side's lineup goes to the right side`() {
        assertEquals("4-2-3-1", d.homeLine.formation)
        assertEquals("4-4-2", d.awayLine.formation)
        assertEquals("Jordan Pickford", d.homeLine.starters[0].name)
        assertEquals("1", d.homeLine.starters[0].number)
        assertEquals("G", d.homeLine.starters[0].position)
    }

    @Test fun `only the starters are in the lineup`() {
        assertEquals(1, d.homeLine.starters.size)
    }

    @Test fun `the timeline has goals, cards and changes, not kick-off or delays`() {
        assertEquals(listOf(LiveMatchCentre.GOAL, LiveMatchCentre.GOAL, LiveMatchCentre.YELLOW, LiveMatchCentre.RED, LiveMatchCentre.CHANGE), d.events.map { it.kind })
    }

    @Test fun `a timeline row says who and which side`() {
        assertEquals("52'", d.events[0].minute)
        assertEquals("Yann Gboho", d.events[0].who)
        assertFalse(d.events[0].home)
        assertTrue(d.events[1].home)
    }

    @Test fun `a change names who came on and who went off`() {
        assertEquals("O'Brien for Rohl", d.events[4].who)
    }

    @Test fun `the table's rows, with the two sides marked`() {
        val t = d.table
        assertEquals("Arsenal", t[0].team)
        assertEquals(listOf("1", "9", "8", "0", "1", "+9", "24"), listOf(t[0].rank, t[0].played, t[0].won, t[0].drawn, t[0].lost, t[0].difference, t[0].points))
        assertFalse(t[0].mine)
        assertTrue(t[1].mine)
    }

    @Test fun `only what there is becomes a section`() {
        val all = LiveMatchCentre.sections(d).toList()
        assertEquals(listOf(LiveMatchCentre.TIMELINE, LiveMatchCentre.STATS, LiveMatchCentre.LINEUPS, LiveMatchCentre.TABLE), all)
    }

    @Test fun `a cup match has no table section`() {
        val j = JSONObject(summary)
        j.remove("standings")
        assertFalse(LiveMatchCentre.sections(LiveMatchCentre.parse(j)).contains(LiveMatchCentre.TABLE))
    }

    @Test fun `before kick-off there may be no sections, and nothing breaks`() {
        val j = JSONObject("""{"header":{"competitions":[{"status":{"type":{"state":"pre","shortDetail":"3:00 PM"}},"competitors":[]}]}}""")
        val p = LiveMatchCentre.parse(j)
        assertEquals("pre", p.state)
        assertEquals(0, LiveMatchCentre.sections(p).size)
    }

    @Test fun `a row list slides to keep the focus in view`() {
        assertEquals(0, LiveMatchCentre.top(0, 5, 20))
        assertEquals(0, LiveMatchCentre.top(1, 5, 3))
        assertEquals(15, LiveMatchCentre.top(99, 5, 20))
    }

    @Test fun `the table opens on the first of your two sides`() {
        assertEquals(1, LiveMatchCentre.firstMine(d.table))
    }

    private fun line(formation: String, vararg places: String) = LiveMatchCentre.Lineup().apply {
        this.formation = formation
        places.forEachIndexed { i, p -> starters.add(LiveMatchCentre.Player().apply { number = "$i"; position = p; if (p == "G") place = 1 }) }
    }

    private fun shape(l: LiveMatchCentre.Lineup) = LiveMatchCentre.rows(l).map { row -> row.map { it.position } }

    @Test fun `a side stands in its formation's rows, left to right`() {
        assertEquals(listOf(listOf("G"), listOf("LB", "CD-L", "CD-R", "RB"), listOf("LM", "RM"), listOf("AM-L", "AM", "AM-R"), listOf("F")),
            shape(line("4-2-3-1", "G", "CD-L", "CD-R", "LB", "RB", "AM", "LM", "RM", "F", "AM-L", "AM-R")))
        assertEquals(listOf(listOf("G"), listOf("CD-L", "CD", "CD-R"), listOf("LM", "CM-L", "CM-R", "RM"), listOf("CF-L", "CF-R"), listOf("F")),
            shape(line("3-4-2-1", "G", "CD", "CD-L", "CD-R", "CM-L", "CM-R", "LM", "RM", "F", "CF-L", "CF-R")))
    }

    @Test fun `a formation that doesn't add up falls back on positions`() {
        assertEquals(listOf(listOf("G"), listOf("LB", "RB"), listOf("CM"), listOf("F")), shape(line("4-4-2", "G", "RB", "LB", "CM", "F")))
        assertEquals(emptyList<List<String>>(), shape(line("4-4-2")))
        assertEquals(11, LiveMatchCentre.rows(line("", "", "", "", "", "", "", "", "", "", "", "")).flatten().size)
    }

    private fun event(minute: String, kind: Int, home: Boolean, who: String) = LiveMatchCentre.Event().apply {
        this.minute = minute; this.kind = kind; this.home = home; this.who = who; last = LiveMatchCentre.surname(who)
        LiveMoments.clock(minute)?.let { base = it[0]; extra = it[1] }
    }

    @Test fun `the story has the latest first and half-time with its score`() {
        val d = LiveMatchCentre.Data()
        d.events.addAll(listOf(event("12'", LiveMatchCentre.GOAL, true, "Jo Brandt").apply { score = "1 – 0" }, event("45'+2'", LiveMatchCentre.YELLOW, false, "A Varga"),
            event("63'", LiveMatchCentre.GOAL, false, "Falk").apply { score = "1 – 1" }))
        val story = LiveMatchCentre.story(d)
        assertEquals(listOf("63'", null, "45'+2'", "12'"), story.map { it.event?.minute })
        assertEquals("1 – 0", story[1].score)
        assertEquals("Brandt 12", LiveMatchCentre.scorers(d, true))
        // ▲ ▼ pass over half-time, and stop at the ends.
        assertEquals(2, LivePlayerMatch.stepLine(story, 0, 1))
        assertEquals(0, LivePlayerMatch.stepLine(story, 2, -1))
        assertEquals(3, LivePlayerMatch.stepLine(story, 3, 1))
    }

    @Test fun `a scorer of two has both minutes after one name`() {
        val d = LiveMatchCentre.Data()
        d.events.addAll(listOf(event("12'", LiveMatchCentre.GOAL, true, "Brandt"), event("63'", LiveMatchCentre.GOAL, true, "Osei"), event("90'+4'", LiveMatchCentre.GOAL, true, "Brandt")))
        assertEquals("Brandt 12, 90+4, Osei 63", LiveMatchCentre.scorers(d, true))
        assertEquals("", LiveMatchCentre.scorers(d, false))
    }

    @Test fun `before kick-off there are only the teams and the table`() {
        d.let {
            val before = it
            before.state = "pre"
            assertEquals(listOf(LiveMatchCentre.LINEUPS, LiveMatchCentre.TABLE), LiveMatchCentre.sections(before).toList())
        }
    }

    @Test fun `the table opens with both sides in view when they fit`() {
        fun table(vararg mine: Int) = List(20) { LiveMatchCentre.Row().apply { this.mine = it in mine } }
        assertEquals(6, LiveMatchCentre.opensAt(table(7, 15), 10))      // 8th and 16th
        assertEquals(3, LiveMatchCentre.opensAt(table(5, 7), 10))
        assertEquals(0, LiveMatchCentre.opensAt(table(0, 19), 10))
        assertEquals(10, LiveMatchCentre.opensAt(table(18, 19), 10))
        assertEquals(0, LiveMatchCentre.opensAt(table(), 10))
    }

    @Test fun `the story scrolls with what's in focus in the middle`() {
        val lines = IntArray(20) { 100 }
        assertEquals(0f, LivePlayerMatch.scroll(lines, 0, 800f), 0.01f)
        assertEquals(650f, LivePlayerMatch.scroll(lines, 10, 800f), 0.01f)
        assertEquals(1200f, LivePlayerMatch.scroll(lines, 19, 800f), 0.01f)
        assertEquals(0f, LivePlayerMatch.scroll(IntArray(3) { 100 }, 2, 800f), 0.01f)
    }
}
