package com.glasslauncher.tv.live

import com.glasslauncher.tv.live.LiveAlertRules.Go
import com.glasslauncher.tv.live.LiveAlertRules.Now
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an alert does: shown, kept for the list or left out; what goes together; what's turned off. */
class LiveAlertRulesTest {
    private val at = 1_800_000_000_000L
    private val hour = 3600_000L
    private fun alert(kind: String, title: String = "Harbour City v Northgate", start: Long = at) = LiveAlert(kind, title).also { it.start = start; it.at = at; it.channel = 1; it.until = start + 2 * hour }

    @Test fun kidsOnlyGetTheirOwnReminders() {
        for (k in listOf(LiveAlert.MATCH, LiveAlert.GOAL, LiveAlert.EPISODE, LiveAlert.SUBSCRIPTION, LiveAlert.RECORDING)) assertEquals(k, Go.DROP, LiveAlertRules.go(k, Now(kids = true, theirs = true)))
        assertEquals(Go.SHOW, LiveAlertRules.go(LiveAlert.REMINDER, Now(kids = true, theirs = true)))
        assertEquals("a channel that isn't theirs", Go.DROP, LiveAlertRules.go(LiveAlert.REMINDER, Now(kids = true)))
        assertEquals(Go.SHOW, LiveAlertRules.go(LiveAlert.WORDS, Now(kids = true)))
    }

    @Test fun quietKeepsThemForTheListButNotYourOwn() {
        assertEquals(Go.KEEP, LiveAlertRules.go(LiveAlert.MATCH, Now(quiet = true)))
        assertEquals(Go.SHOW, LiveAlertRules.go(LiveAlert.REMINDER, Now(quiet = true)))
        assertEquals("the TV is off", Go.KEEP, LiveAlertRules.go(LiveAlert.REMINDER, Now(dark = true)))
        assertEquals(Go.KEEP, LiveAlertRules.go(LiveAlert.MATCH, Now(onlyMine = true, playing = true)))
        assertEquals("nothing's playing", Go.SHOW, LiveAlertRules.go(LiveAlert.MATCH, Now(onlyMine = true)))
    }

    @Test fun scoresHiddenMutedOrOfATeamThatOnlyTellsItsStart() {
        assertEquals(Go.DROP, LiveAlertRules.go(LiveAlert.GOAL, Now(scoresHidden = true)))
        assertEquals(Go.SHOW, LiveAlertRules.go(LiveAlert.MATCH, Now(scoresHidden = true)))
        assertEquals(Go.DROP, LiveAlertRules.go(LiveAlert.CLOSE, Now(team = LiveAlertRules.STARTS)))
        assertEquals(Go.SHOW, LiveAlertRules.go(LiveAlert.MATCH, Now(team = LiveAlertRules.STARTS)))
        assertEquals(Go.DROP, LiveAlertRules.go(LiveAlert.MATCH, Now(team = LiveAlertRules.NONE)))
        assertEquals(Go.DROP, LiveAlertRules.go(LiveAlert.MATCH, Now(muted = true)))
        assertEquals(Go.DROP, LiveAlertRules.go(LiveAlert.MATCH, Now(watching = true)))
    }

    @Test fun quietHoursGoPastMidnight() {
        val from = 22 * 60; val until = 8 * 60
        for (m in listOf(from, 23 * 60 + 59, 0, until - 1)) assertTrue("$m", LiveAlertRules.quiet(m, from, until))
        for (m in listOf(until, 12 * 60, from - 1)) assertFalse("$m", LiveAlertRules.quiet(m, from, until))
        assertTrue(LiveAlertRules.quiet(13 * 60, 12 * 60, 14 * 60))
        assertFalse("the same twice: none", LiveAlertRules.quiet(5, 5, 5))
    }

    @Test fun oneMatchIsToldOnce() {
        val a = alert(LiveAlert.MATCH); val b = alert(LiveAlert.REMINDER, "Live: Harbour City vs Northgate")
        assertTrue(LiveAlertRules.same(a, b))
        assertFalse("tomorrow's", LiveAlertRules.same(a, alert(LiveAlert.MATCH, start = at + 24 * hour)))
        assertFalse("a goal in it is news", LiveAlertRules.same(a, alert(LiveAlert.GOAL)))
        assertEquals(1, LiveAlertRules.with(listOf(a), b, at).size)
    }

    @Test fun whatStartsAtOnceSharesACard() {
        val a = alert(LiveAlert.MATCH); val b = alert(LiveAlert.GOAL); val c = alert(LiveAlert.MATCH, "Eastport v Millbrook"); val d = alert(LiveAlert.GOAL, "x")
        assertEquals(listOf(a, c), LiveAlertRules.together(listOf(a, b, c, d)))
        assertEquals(listOf(b), LiveAlertRules.together(listOf(b, d)))
        assertEquals(emptyList<LiveAlert>(), LiveAlertRules.together(emptyList()))
    }

    @Test fun theListIsADayLong() {
        val old = alert(LiveAlert.SHOW, "Old").also { it.at = at - 25 * hour }
        assertEquals(1, LiveAlertRules.with(listOf(old), alert(LiveAlert.SHOW, "New"), at).size)
        assertTrue(LiveAlertRules.stillOn(alert(LiveAlert.MATCH), at + hour))
        assertFalse(LiveAlertRules.stillOn(alert(LiveAlert.MATCH), at + 3 * hour))
    }

    @Test fun turnedOffAMatchForItsDayAShowForGood() {
        val goal = alert(LiveAlert.GOAL).also { it.term = "harbour city" }
        val start = alert(LiveAlert.MATCH).also { it.term = "harbour city" }
        assertTrue("its goals go with its start", AlertMutes.keys(start).any { it in AlertMutes.keys(goal) })
        val show = AlertMutes.keys(alert(LiveAlert.SHOW, "Harbour Lights"))
        assertEquals("every episode of it", show, AlertMutes.keys(alert(LiveAlert.SHOW, "HARBOUR LIGHTS", at + 72 * hour)))
        val all = AlertMutes.keys(start) + show
        assertEquals(all.toSet(), AlertMutes.fresh(all, at + hour))
        assertEquals(show.toSet(), AlertMutes.fresh(all, at + 72 * hour))
    }

    @Test fun anEpisodeIsNewsForADay() {
        assertTrue(AlertWatch.news(at - hour, at))
        assertFalse(AlertWatch.news(at + hour, at))
        assertFalse(AlertWatch.news(at - 25 * hour, at))
    }
}
