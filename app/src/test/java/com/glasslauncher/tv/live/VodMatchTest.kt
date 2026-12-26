package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which of the provider's films and series a title is: the right one, or none. */
class VodMatchTest {
    private fun film(ref: String, name: String, tmdb: Int = 0) = VodEntry(ref, tmdb, VodIndex.yearOf(name), "mkv", 0, 0, name)
    private fun find(ask: VodAsk, vararg e: VodEntry) = VodIndex.find(e.map { it.line() }.asSequence(), ask).map { it.ref }

    @Test fun aLineReadsBackAsItWas() {
        val e = VodEntry("12", 603, 1999, "mkv", 2, 7, "The Matrix\t(1999)\n")
        val r = VodEntry.of(e.line())!!
        assertEquals(listOf("12", 603, 1999, "mkv", 2, 7, "The Matrix (1999)"), listOf(r.ref, r.tmdb, r.year, r.ext, r.season, r.episode, r.name))
        assertEquals(null, VodEntry.of("603\tthematrix\t19"))       // a line cut short
    }

    @Test fun theYearInTheName() {
        assertEquals(2017, VodIndex.yearOf("Blade Runner 2049 (2017)"))
        assertEquals(0, VodIndex.yearOf("Blade Runner 2049"))       // part of the name
        assertEquals(2019, VodIndex.yearOf("1917 [2019]"))
    }

    @Test fun byIdWhenTheNameOrTheYearAgrees() {
        val matrix = film("1", "The Matrix (1999)", 603)
        assertEquals(listOf("1"), find(VodAsk(false, 603, 1999, listOf("Matrix, The")), matrix))
        assertEquals(listOf("1"), find(VodAsk(false, 603, 2000, listOf("The Matrix")), matrix))
        assertEquals(emptyList<String>(), find(VodAsk(false, 603, 2010, listOf("Inception")), matrix))      // the provider's id is wrong
    }

    @Test fun everyCopyOfAFilm() {
        assertEquals(listOf("1", "2"), find(VodAsk(false, 603, 1999, listOf("The Matrix")), film("1", "The Matrix (1999)", 603), film("2", "The Matrix (1999)", 603)))
    }

    @Test fun aRemakeIsAnotherFilm() {
        val old = film("1", "The Lion King (1994)", 8587)
        assertEquals(emptyList<String>(), find(VodAsk(false, 420818, 2019, listOf("The Lion King")), old))
        assertEquals(emptyList<String>(), find(VodAsk(false, 0, 2019, listOf("The Lion King")), film("1", "The Lion King (1994)")))
    }

    @Test fun withoutIdsTheNameAndTheYear() {
        assertEquals(listOf("1"), find(VodAsk(false, 603, 1999, listOf("The Matrix")), film("1", "The Matrix (1999)")))
        assertEquals(listOf("1"), find(VodAsk(false, 0, 1999, listOf("the matrix")), film("1", "The Matrix (1999)", 603)))
        assertEquals(listOf("1"), find(VodAsk(false, 0, 2001, listOf("Amelie")), film("1", "Amélie (2001)")))
        assertEquals(emptyList<String>(), find(VodAsk(false, 0, 0, listOf("The Matrix")), film("1", "The Matrix (1999)", 603)))     // which film isn't known
        // Two films of that name and year: neither.
        assertEquals(emptyList<String>(), find(VodAsk(false, 0, 2013, listOf("Haunt")), film("1", "Haunt (2013)", 5), film("2", "Haunt (2013)", 6)))
    }

    @Test fun aSeriesWithNoYearOnlyWhenItsNameIsItsOwn() {
        assertEquals(listOf("1"), find(VodAsk(true, 0, 0, listOf("Severance")), film("1", "Severance", 95396)))
        assertEquals(listOf("1"), find(VodAsk(true, 95396, 2022, listOf("Severance")), film("1", "Severance")))
        assertEquals(emptyList<String>(), find(VodAsk(true, 0, 0, listOf("Battlestar Galactica")), film("1", "Battlestar Galactica", 501), film("2", "Battlestar Galactica", 1972)))
        assertEquals(emptyList<String>(), find(VodAsk(true, 0, 1978, listOf("Battlestar Galactica")), film("2", "Battlestar Galactica (2004)")))
    }

    @Test fun anEpisodeInTheFilmListIsNeverTheFilm() {
        assertTrue(VodIndex.isEpisode("Thunderbirds - S01E15 - The Man from MI.5"))
        assertTrue(VodIndex.isEpisode("Show s1 e2"))
        assertFalse(VodIndex.isEpisode("Apollo 13 (1995)"))
        assertEquals(emptyList<String>(), find(VodAsk(false, 7, 1965, listOf("Thunderbirds")), VodEntry("1", 7, 1965, "mkv", 0, 0, "Thunderbirds - S01E15 - The Man from MI.5")))
    }

    @Test fun aNameOfSignsAloneMatchesNothing() {
        assertEquals(emptyList<String>(), find(VodAsk(true, 0, 0, listOf("!!!")), film("1", "???")))
    }
}
