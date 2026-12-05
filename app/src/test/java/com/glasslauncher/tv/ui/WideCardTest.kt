package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.HeroItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** The wide card (Settings › Home › Open card): its size, and the line under its row. */
class WideCardTest {
    private fun item(type: String, year: String, runtime: String, genres: List<String>) =
        HeroItem("k", "id", type, "Name", "", "", "", "", "8.4", year, genres, "", runtime = runtime)

    @Test fun factsLine() {
        assertEquals(listOf("Movie", "Adventure", "2026", "2h 53m"), wideFacts(item("movie", "2026", "2h 53m", listOf("Adventure", "Drama"))))
        assertEquals(listOf("Series", "Drama", "2024"), wideFacts(item("series", "2024–", "", listOf("Drama"))))
        assertEquals(listOf("Series", "Sci-Fi"), wideFacts(item("tv", "", "", listOf("Sci-Fi & Fantasy"))))
    }

    /** Open, it is as tall as a poster and as wide as a 16:9 picture of that height. */
    @Test fun wideIsSixteenByNine() {
        assertEquals(16f / 9f * 1.5f, WIDE_OPEN_W, 0.0001f)
    }
}
