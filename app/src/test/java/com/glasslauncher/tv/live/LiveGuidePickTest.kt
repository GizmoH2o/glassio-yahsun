package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Arrays

/** Choosing a channel's guide by hand: the suggestions and the search. */
class LiveGuidePickTest {
    private val all: List<Array<String>> = Arrays.asList(
        arrayOf("bbc1.uk", "BBC One", "Provider's guide"),
        arrayOf("bbc1scot.uk", "BBC One Scotland", "epg.example.com"),
        arrayOf("bbc2.uk", "BBC Two", "Provider's guide"),
        arrayOf("itv1.uk", "ITV 1", "Provider's guide"),
        arrayOf("sky.sports.main", "Sky Sports Main Event", "epg.example.com"))

    @Test
    fun theSameNameComesFirst() {
        val s = LiveGuideMatch.suggest("UK: BBC One HD", all, 5)
        assertEquals("bbc1.uk", s[0][0])
        assertEquals("bbc1scot.uk", s[1][0])
    }

    @Test
    fun unrelatedNamesAreLeftOut() {
        for (g in LiveGuideMatch.suggest("BBC One", all, 5)) assertTrue(g[0].startsWith("bbc"))
        assertEquals(0, LiveGuideMatch.suggest("Discovery", all, 5).size)
        assertEquals(0, LiveGuideMatch.suggest("", all, 5).size)
    }

    @Test
    fun itsOwnCountryFirst() {
        val cinemax: List<Array<String>> = Arrays.asList(
            arrayOf("cinemax.ar", "ARG: Cinemax", "Provider's guide"),
            arrayOf("cinemax.br", "BR: CINEMAX", "Provider's guide"),
            arrayOf("cinemax.us", "Cinemax", "Provider's guide"))
        assertEquals("cinemax.us", LiveGuideMatch.suggest("Cinemax Hits US", cinemax, 5)[0][0])
        assertEquals("cinemax.br", LiveGuideMatch.suggest("BR: Cinemax", cinemax, 5)[0][0])
    }

    @Test
    fun atMostMax() {
        assertEquals(1, LiveGuideMatch.suggest("BBC", all, 1).size)
    }

    @Test
    fun likenessIsHundredOnlyWhenTheSame() {
        assertEquals(100, LiveGuideMatch.likeness("bbc one", "bbc one"))
        assertTrue(LiveGuideMatch.likeness("bbc one", "bbc one scotland") < 100)
        assertEquals(0, LiveGuideMatch.likeness("", "bbc"))
    }

    @Test
    fun searchFindsNameOrId() {
        assertEquals(2, LiveView.guideSearch("bbc one", all, 10).size)
        assertEquals("sky.sports.main", LiveView.guideSearch("sky sports", all, 10)[0][0])
        assertEquals("itv1.uk", LiveView.guideSearch("itv1", all, 10)[0][0])
        assertEquals(0, LiveView.guideSearch("  ", all, 10).size)
    }
}
