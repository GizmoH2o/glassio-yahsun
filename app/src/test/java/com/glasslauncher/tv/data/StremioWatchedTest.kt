package com.glasslauncher.tv.data

import org.json.JSONArray
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stremio's watched episodes, read and written as its own apps do (the first text is one of stremio-core's own tests). */
class StremioWatchedTest {
    private val ids = (1..9).map { "tt2934286:1:$it" }
    private val text = "tt2934286:1:5:5:eJyTZwAAAEAAIA=="

    @Test fun `reads and writes Stremio's own`() {
        val w = StremioWatched.read(text, ids)!!
        assertTrue(w[4]); assertEquals(false, w[5])
        assertArrayEquals(w, StremioWatched.read(StremioWatched.write(w, ids), ids))
        assertTrue(StremioWatched.write(w, ids).startsWith("tt2934286:1:5:5:"))
    }

    @Test fun `episodes added before the last one watched move the bits`() {
        val w = BooleanArray(9) { it == 2 || it == 4 }
        val more = listOf("tt2934286:1:0") + ids
        assertArrayEquals(BooleanArray(10) { it == 3 || it == 5 }, StremioWatched.read(StremioWatched.write(w, ids), more))
    }

    @Test fun `none kept is none watched, what can't be read is left alone`() {
        assertArrayEquals(BooleanArray(9), StremioWatched.read(null, ids))
        assertArrayEquals(BooleanArray(9), StremioWatched.read("null", ids))
        assertNull(StremioWatched.read("tt2934286:1:5:5:not base64!", ids))
        assertNull(StremioWatched.read(text, listOf("tt2934286:2:1")))      // the last one watched isn't in the list
        assertArrayEquals(BooleanArray(9), StremioWatched.read(StremioWatched.write(BooleanArray(9), ids), ids))
    }

    @Test fun `a long series`() {
        val many = (1..700).map { "tt1:1:$it" }
        val w = BooleanArray(700) { it % 3 == 0 }
        assertArrayEquals(w, StremioWatched.read(StremioWatched.write(w, many), many))
    }

    @Test fun `Stremio's order puts the specials last`() {
        val v = JSONArray("""[{"id":"t:0:1","season":0,"episode":1},{"id":"t:2:1","season":2,"number":1},{"id":"t:1:2","season":1,"episode":2},
            {"id":"t:1:1","season":1,"episode":1},{"id":"t:1:1","season":1,"episode":1},{"id":"x"}]""")
        assertEquals(listOf("t:1:1", "t:1:2", "t:2:1", "t:0:1"), StremioWatched.order(v).map { it.id })
        assertEquals(0, StremioWatched.order(null).size)
    }
}
