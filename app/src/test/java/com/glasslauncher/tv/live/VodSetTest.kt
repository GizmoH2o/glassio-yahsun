package com.glasslauncher.tv.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VodSetTest {
    private fun film(n: Int, name: String = "Film $n") = VodTitle(false, "tt000000$n", 100 + n, name, 2000 + n)
    private val copy = VodEntry("1", 0, 2000, "mkv", 0, 0, "A film")
    private fun run(vararg has: Boolean) = VodRun("Line", has.indices.map { film(it + 1) }, has.map { if (it) listOf(copy) else emptyList() })
    private fun place(percent: Int, done: Boolean = false) = VodPlaces.Place(percent * 1000L, 100_000, percent, 1, done)
    private fun ep(s: Int, n: Int) = VodEpisode("$s-$n", s, n, "mkv", "")

    @Test fun goesToThePlayerAndBack() {
        val s = VodSet("Mine \"x\"", listOf(film(1), VodTitle(true, "", 7, "A show", 1999, "p", "b", "l", "plot", 42)), true)
        assertEquals(s.json().toString(), VodSet.of(s.json().toString())!!.json().toString())
        assertNull(VodSet.of(null)); assertNull(VodSet.of("{}"))
        assertNull("one title is no collection", VodSet.of(VodSet("x", listOf(film(1))).json().toString()))
    }

    @Test fun nextPassesOverWhatIsMissingOrWatched() {
        val has = listOf(true, true, false, true, true)
        val over = listOf(true, false, false, true, false)
        assertEquals(4, VodSet.next(1, 5, true, has::get, over::get))
        assertEquals("watching one again: in order", 3, VodSet.next(1, 5, false, has::get, over::get))
        assertEquals(-1, VodSet.next(4, 5, false, has::get, over::get))
        assertEquals("only watched ones are left", -1, VodSet.next(2, 4, true, has::get, over::get))
    }

    @Test fun goesOnAtTheFirstNotWatched() {
        val yes = { _: Int -> true }
        assertEquals(1, VodSet.goOn(3, yes) { it == 0 })
        assertEquals("all watched: from its start", 0, VodSet.goOn(3, yes) { true })
        assertEquals(1, VodSet.goOn(3, { it > 0 }) { true })
        assertEquals(-1, VodSet.goOn(3, { false }) { false })
    }

    @Test fun findsWhatIsPlaying() {
        val s = VodSet("x", listOf(film(1), film(2)))
        fun p(tv: Boolean, imdb: String, tmdb: Int, name: String, year: Int) = VodPlay(tv, imdb, tmdb, name, year, listOf(copy))
        assertEquals(1, s.at(p(false, "tt0000002", 0, "?", 0)))
        assertEquals(1, s.at(p(false, "", 102, "?", 0)))
        assertEquals(0, s.at(p(false, "", 0, "FILM 1", 2001)))
        assertEquals("another year is another film", -1, s.at(p(false, "", 0, "Film 1", 1950)))
        assertEquals("a series isn't the film", -1, s.at(p(true, "tt0000002", 102, "Film 2", 2002)))
    }

    @Test fun watched() {
        val r = run(true, true, true, true)
        val all = mapOf("tt0000001" to place(100, true), "tt0000002" to place(40), "movie103" to place(95))
        assertTrue(r.over(0, all)); assertFalse(r.over(1, all)); assertTrue("kept by its TMDB number", r.over(2, all)); assertFalse(r.over(3, all))
        r.watched = setOf("tt0000002", "tt0000004")
        assertFalse("begun again since", r.over(1, all)); assertTrue(r.over(3, all))
    }

    @Test fun aSeriesGoesOn() {
        val l = listOf(ep(0, 1), ep(1, 2), ep(1, 1), ep(2, 1))
        assertEquals("1-1", VodPlay.goOn(l, null, false)!!.ref)
        assertEquals("1-2", VodPlay.goOn(l, intArrayOf(1, 2), false)!!.ref)
        assertEquals("2-1", VodPlay.goOn(l, intArrayOf(1, 2), true)!!.ref)
        assertNull(VodPlay.goOn(l, intArrayOf(2, 1), true))
    }

    @Test fun filmSeriesInTheOrderTheyCame() {
        val o = JSONObject("""{"parts":[{"id":2,"title":"B","release_date":"2020-01-01","poster_path":"/b.jpg"},{"id":3,"title":"C","release_date":"2030-01-01"},{"id":1,"title":"A","release_date":"2010-01-01","overview":null},{"id":4,"title":"D","release_date":""}]}""")
        val l = VodSets.parts(o, "2026-12-29")
        assertEquals(listOf("A", "B"), l.map { it.name })
        assertEquals("https://image.tmdb.org/t/p/w342/b.jpg", l[1].poster); assertEquals("", l[0].plot); assertEquals(2010, l[0].year)
    }

    @Test fun manyTitlesInOneReading() {
        val lines = listOf(VodEntry("1", 101, 2001, "mkv", 0, 0, "Film 1 (2001)"), VodEntry("2", 0, 2002, "mkv", 0, 0, "Film 2 (2002)"), VodEntry("3", 0, 1950, "mkv", 0, 0, "Film 2 (1950)")).map { it.line() }
        val asks = listOf(film(1), film(2), film(3)).map { it.ask() }
        val each = asks.map { a -> VodIndex.find(lines.asSequence(), a).map { it.ref } }
        assertEquals(each, VodIndex.findAll(lines.asSequence(), asks).map { l -> l.map { it.ref } })
        assertEquals(listOf(listOf("1"), listOf("2"), emptyList<String>()), each)
    }

    @Test fun aFilmCountsAsTwo() {
        val s = VodStill(3)
        s.began(2); assertFalse(s.ask()); s.began(2); assertTrue(s.ask())
    }
}
