package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.TitleDetails
import org.junit.Assert.assertEquals
import org.junit.Test

/** The episodes showing at the foot of a title's page (Motion › Apple TV). */
class TitlePeekTest {
    private fun ep(s: Int, n: Int) = TitleDetails.Episode(s, n, "e$n", "", "", 0L)
    private val seasons = linkedMapOf(1 to (1..8).map { ep(1, it) }, 2 to (1..3).map { ep(2, it) })

    @Test fun fromTheFirst() = assertEquals(listOf(1, 2, 3, 4, 5, 6), peekEpisodes(seasons, "").map { it.number })
    @Test fun fromTheOneYoureOn() = assertEquals(listOf(2 to 2, 2 to 3), peekEpisodes(seasons, "S2 E2").map { it.season to it.number })
    @Test fun aSeasonThatIsntThere() = assertEquals(1, peekEpisodes(seasons, "S9 E40").first().number)
    @Test fun noEpisodes() = assertEquals(0, peekEpisodes(emptyMap(), "S1 E1").size)
}
