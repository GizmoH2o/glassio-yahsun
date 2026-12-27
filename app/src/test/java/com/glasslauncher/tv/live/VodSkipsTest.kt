package com.glasslauncher.tv.live

import com.glasslauncher.tv.live.VodSkip.Kind.*
import org.junit.Assert.*
import org.junit.Test

/** The answers here are the services' own, as of December 2026. */
class VodSkipsTest {
    private val bad = """{"tvdb_id":81189,"type":"tv","season":1,"episode":2,"group_duration_ms":2901000,"intro":[{"start_ms":314499,"end_ms":331126}],"credits":[{"start_ms":2848809,"end_ms":null}]}"""
    private fun say(l: List<VodSkip>) = l.joinToString { "${it.kind} ${it.from}-${it.to}" }

    @Test fun theIntroDb() {
        assertEquals("INTRO 314499-331126, CREDITS 2848809--1", say(VodSkips.theIntroDb(bad, 2_900_000)))
        assertEquals("another cut: its times are elsewhere", "", say(VodSkips.theIntroDb(bad, 2_700_000)))
        assertEquals("INTRO 0-119000", say(VodSkips.theIntroDb("""{"intro":[{"start_ms":null,"end_ms":119000}]}""", 8_000_000)))
    }

    @Test fun introDb() {
        assertEquals("INTRO 314500-331000, CREDITS 2843000-2901000", say(VodSkips.introDb(
            """{"intro":{"start_ms":314500,"end_ms":331000},"recap":null,"outro":{"start_ms":2843000,"end_ms":2901000},"post_credits":null}""")))
        assertEquals("a scene after the credits isn't skipped with them", "CREDITS 100-500", say(VodSkips.introDb(
            """{"outro":{"start_ms":100,"end_ms":900},"post_credits":{"start_ms":500,"end_ms":700}}""")))
    }

    @Test fun anime() {
        val ids = """[{"myanimelist":16498,"media":"TV","themoviedb-season":1},{"myanimelist":18397,"media":"OVA","themoviedb-season":0},
            {"myanimelist":25777,"media":"TV","themoviedb-season":2},{"myanimelist":1,"media":"TV","themoviedb-season":3},{"myanimelist":2,"media":"TV","themoviedb-season":3},{"myanimelist":null,"media":"TV"}]"""
        assertEquals(25777, VodSkips.malId(ids, 2))
        assertEquals("a season in two parts", 0, VodSkips.malId(ids, 3))
        assertEquals(0, VodSkips.malId("[]", 1))
        val a = """{"found":true,"results":[{"interval":{"startTime":47.365,"endTime":137.365},"skipType":"op","episodeLength":1540.061},
            {"interval":{"startTime":1342.795,"endTime":1430.616},"skipType":"ed","episodeLength":1446.9973},
            {"interval":{"startTime":75,"endTime":135},"skipType":"mixed-op","episodeLength":1420}]}"""
        assertEquals("CREDITS 1342795-1430616", say(VodSkips.aniSkip(a, 1_447_000)))
        assertEquals("", say(VodSkips.aniSkip("""{"found":false,"results":[]}""", 1)))
    }

    @Test fun theLineIsCutWhereTheyAre() {
        val l = listOf(VodSkip(CREDITS, 900_000, -1), VodSkip(INTRO, 60_000, 120_000))
        assertEquals(listOf(0L, 60_000L, 120_000L, 900_000L, 1_000_000L), VodSkips.parts(l, 1_000_000))
        assertEquals("nothing marked: one piece", listOf(0L, 1_000_000L), VodSkips.parts(emptyList(), 1_000_000))
        assertEquals("a sliver at the start, the middle or the end isn't cut off", listOf(0L, 60_000L, 996_000L - 6_000, 1_000_000L),
            VodSkips.parts(listOf(VodSkip(RECAP, 1_000, 60_000), VodSkip(INTRO, 62_000, 990_000), VodSkip(CREDITS, 998_000, -1)), 1_000_000))
        assertEquals("its length isn't known", emptyList<Long>(), VodSkips.parts(l, 0))
    }

    @Test fun mergedAndChecked() {
        val one = listOf(VodSkip(CREDITS, 900_000, -1), VodSkip(INTRO, 700_000, 760_000))
        val two = listOf(VodSkip(INTRO, 60_000, 90_000), VodSkip(CREDITS, 880_000, 1_000_000), VodSkip(RECAP, 0, 50_000))
        assertEquals("an opening past the middle isn't one", "RECAP 0-50000, INTRO 60000-90000, CREDITS 900000--1", say(VodSkips.merge(listOf(one, two), 1_000_000)))
        assertEquals("", say(VodSkips.merge(listOf(two), 0)))
        assertEquals("nothing says where it ends", "", say(VodSkips.merge(listOf(listOf(VodSkip(INTRO, 0, -1))), 1_000_000)))
    }

    @Test fun whatIsOn() {
        val l = listOf(VodSkip(INTRO, 60_000, 90_000), VodSkip(CREDITS, 900_000, 950_000), VodSkip(PREVIEW, 950_100, -1))
        assertNull(VodSkips.at(l, 59_999, 1_000_000))
        assertEquals(INTRO, VodSkips.at(l, 60_000, 1_000_000)!!.kind)
        assertNull(VodSkips.at(l, 89_000, 1_000_000))
        assertTrue("the preview follows: nothing left of the episode", VodSkips.over(l, l[1], 1_000_000))
        assertFalse("a scene after them", VodSkips.over(l.subList(0, 2), l[1], 1_000_000))
    }
}
