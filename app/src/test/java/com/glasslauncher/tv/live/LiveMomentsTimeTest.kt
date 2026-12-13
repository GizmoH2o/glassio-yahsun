package com.glasslauncher.tv.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Scanner

/**
 * Moments where they really happened: Manchester United 4–4 Aston Villa (8 Nov 2026), ESPN's scoreboard event and
 * its summary's key events as they were read that evening.
 */
class LiveMomentsTimeTest {
    companion object {
        private val SHOW = LiveScores.`when`("2026-11-08T16:00:00Z")
        private val REAL = arrayOf("16:32:54", "16:35:35", "16:47:04", "17:15:35", "17:38:46", "17:43:26", "18:22:14", "18:26:55")

        private fun read(name: String): String {
            val `in` = LiveMomentsTimeTest::class.java.classLoader!!.getResourceAsStream("moments/$name")
            Scanner(`in`, StandardCharsets.UTF_8.name()).useDelimiter("\\A").use { s ->
                return s.next()
            }
        }

        private fun at(hms: String): Long {
            return LiveScores.`when`("2026-11-08T" + hms + "Z") - SHOW
        }
    }

    @Test
    fun everyGoalSitsWhereItHappened() {
        val m = LiveMoments.parse(JSONObject(read("mun-avl-event.json")), SHOW,
            JSONArray(read("mun-avl-keyevents.json")), 0)!!
        assertEquals(8, m.moments.size)
        for (i in 0 until REAL.size) assertEquals("goal " + (i + 1), at(REAL[i]), m.moments[i].at)
    }

    @Test
    fun timingMovesThemAllLater() {
        val m = LiveMoments.parse(JSONObject(read("mun-avl-event.json")), SHOW,
            JSONArray(read("mun-avl-keyevents.json")), 30_000)!!
        assertEquals(at(REAL[0]) + 30_000, m.moments[0].at)
    }

    @Test
    fun withoutTheSummaryTheMinuteIsCloser() {
        val m = LiveMoments.parse(JSONObject(read("mun-avl-event.json")), SHOW, null, 0)!!
        // The 44th minute, from the scheduled 16:30 kick-off: 17:14, a minute and a half off (as before).
        assertEquals(at("17:14:00"), m.moments[3].at)
        // 90'+6': 15 minutes after the first half's 45, then 51 more: 18:21, not 18:36 as stoppage counted twice.
        assertEquals(at("18:21:00"), m.moments[7].at)
    }

    @Test
    fun theTimelineHasTheKickOffsAndEveryGoal() {
        val t = LiveMoments.timeline(JSONArray(read("mun-avl-keyevents.json")))
        assertEquals(LiveScores.`when`("2026-11-08T16:31:55Z"), t.kickOff)
        assertEquals(LiveScores.`when`("2026-11-08T17:36:10Z"), t.secondHalf)
        assertEquals(8, t.goals.size)
        assertEquals(0, t.reds.size)
    }

    @Test
    fun stoppageTimeStaysInItsHalf() {
        val ko = LiveScores.`when`("2026-11-08T16:30:00Z")
        val second = LiveScores.`when`("2026-11-08T17:36:00Z")
        assertArrayEquals(intArrayOf(45, 3), LiveMoments.clock("45'+3'"))
        assertNull(LiveMoments.clock("HT"))
        assertEquals(LiveScores.`when`("2026-11-08T17:18:00Z"), LiveMoments.estimate(ko, second, "45'+3'"))
        assertEquals(LiveScores.`when`("2026-11-08T17:39:00Z"), LiveMoments.estimate(ko, second, "48'"))
        assertTrue(LiveMoments.estimate(ko, 0, "48'") < second)       // no second-half start known: 15 minutes' break
    }
}
