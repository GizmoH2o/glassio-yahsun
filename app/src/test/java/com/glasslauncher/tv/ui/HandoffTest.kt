package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.HeroItem
import org.junit.Assert.assertEquals
import org.junit.Test

class HandoffTest {
    private fun item(type: String, sub: String = "", progress: Float = -1f, runtime: String = "", episode: String = "", year: String = "2024") =
        HeroItem("k", "tt1", type, "Name", "", "", "", "", "", year, listOf("Drama"), "", progress = progress, sub = sub, runtime = runtime, episodeTitle = episode)

    @Test fun `an episode is named, with what's left of it`() {
        assertEquals("S1 E3 · Halden" to "20 min left", Handoff.words(item("series", "S1 · E3", 0.5f, "40 min", "Halden")))
        assertEquals("S1 E3" to "", Handoff.words(item("series", "S1 · E3")))
    }

    @Test fun `a film says how long it is, or its year`() {
        assertEquals("" to "2 hr 6 min · Drama", Handoff.words(item("movie", runtime = "2h 6m")))
        assertEquals("" to "2024 · Drama", Handoff.words(item("movie")))
        assertEquals("" to "1 h 3 min left", Handoff.words(item("movie", progress = 0.5f, runtime = "2h 6m")))
    }

    @Test fun `the app is called by its first name`() {
        assertEquals("Nuvio", Handoff.shortName("legacy"))
        assertEquals("Stremio", Handoff.shortName("stremio"))
    }
}
