package com.glasslauncher.tv.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** The index of the provider's library on the TV: written whole or not at all, and a series' episodes. */
class VodIndexTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun e(n: Int) = VodEntry("$n", n, 2000, "mkv", 0, 0, "Film $n (2000)")

    @Test fun aListCutOffHalfwayLeavesTheOldOne() {
        val f = File(tmp.root, "a.idx")
        VodIndex.write(f) { out -> repeat(3) { out(e(it + 1)) } }
        assertEquals(3, f.readLines().size)
        runCatching { VodIndex.write(f) { out -> out(e(9)); throw IOException("cut off") } }
        assertEquals(3, f.readLines().size)
        assertEquals(listOf("a.idx"), tmp.root.list()!!.toList())
    }

    @Test fun anEmptyAnswerDoesntEmptyIt() {
        val f = File(tmp.root, "a.idx")
        VodIndex.write(f) { out -> out(e(1)) }
        f.setLastModified(1000_000L)
        assertEquals(0, VodIndex.write(f) { })
        assertEquals(1, f.readLines().size)
        assertTrue(f.lastModified() > 1000_000L)     // asked today all the same
        val none = File(tmp.root, "b.idx")
        VodIndex.write(none) { }
        assertTrue(none.exists())
    }

    @Test fun onceADay() {
        val now = 100 * 3600_000L
        assertTrue(VodIndex.old(0L, now))
        assertFalse(VodIndex.old(now - 3 * 3600_000L, now))
        assertTrue(VodIndex.old(now - 24 * 3600_000L, now))
        assertTrue(VodIndex.old(now + 3 * 3600_000L, now))      // the TV's clock was wrong
    }

    @Test fun anotherAccountHasItsOwnIndex() {
        assertFalse(VodIndex.account("xtream", "http://a", "u") == VodIndex.account("xtream", "http://a", "v"))
        assertEquals(VodIndex.account("xtream", "http://a", "u"), VodIndex.account("xtream", "http://a", "u"))
        assertFalse(VodIndex.account("xtream", "http://a", "u").contains("http"))
    }

    @Test fun episodesOfASeries() {
        val o = JSONObject("""{"episodes":{"2":[{"id":"9","title":"Show - S02E01 - Back","episode_num":"1","season":2,"container_extension":"mkv"}],
            "1":[{"id":"8","title":"Show - S01E02","episode_num":2,"container_extension":"mp4","info":[]},{"id":"7","title":"The start","episode_num":1,"season":1,"container_extension":"mp4","info":{"movie_image":"http://i/1.jpg"}},{"id":"","episode_num":3}]}}""")
        val l = VodIndex.episodes(o)
        assertEquals(listOf("7", "8", "9"), l.map { it.ref })
        assertEquals(listOf("The start", "", "Back"), l.map { it.title })
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), l.map { it.season to it.number })
        assertEquals("mkv", l[2].ext)
        // Some panels send a list of seasons.
        assertEquals(1, VodIndex.episodes(JSONObject("""{"episodes":[[{"id":5,"episode_num":4,"season":3}]]}""")).size)
        assertEquals(0, VodIndex.episodes(JSONObject("""{"episodes":[]}""")).size)
    }
}
