package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Top Shelf: what an app selected in Home's dock fills the screen with (from what Glassio already knows). */
class TopShelfTest {
    private fun item(key: String, source: String = "", platform: String = "", progress: Float = -1f) =
        HeroItem(key, key, "series", key, "", "", "", "", "", "", emptyList(), platform, progress = progress, source = source)

    private val netflix = "com.netflix.ninja"
    private val nuvio = "com.nuvio.tv"

    @Test fun whatYouWatchInAnAppComesFirst() {
        val picks = TopShelf.picks(nuvio, watching = listOf(item("a", source = "Nuvio", progress = 0.4f)), more = listOf(item("b", platform = "Netflix")))
        assertEquals(listOf("a"), picks.map { it.key })
    }

    @Test fun aStreamingAppShowsWhatsOnIt() {
        val picks = TopShelf.picks(netflix, watching = listOf(item("w", platform = "Netflix", progress = 0.2f)),
            more = listOf(item("x", platform = "Prime Video"), item("y", platform = "Netflix")))
        assertEquals(listOf("w", "y"), picks.map { it.key })
    }

    @Test fun aTitleShowsOnce() {
        val same = item("s", platform = "Netflix")
        assertEquals(1, TopShelf.picks(netflix, listOf(same), listOf(same)).size)
    }

    @Test fun anAppGlassioKnowsNothingOfShowsNothing() =
        assertTrue(TopShelf.picks("org.videolan.vlc", listOf(item("a", source = "Nuvio")), listOf(item("b", platform = "Netflix"))).isEmpty())

    @Test fun atMostFive() =
        assertEquals(5, TopShelf.picks(netflix, emptyList(), (1..9).map { item("n$it", platform = "Netflix") }).size)

    @Test fun anAppThatTellsTheTvShowsItsOwnCards() =
        assertEquals(listOf("a"), TopShelf.picks("com.plexapp.android", listOf(item("a", source = "Plex"), item("b", source = "Nuvio")), emptyList(), "Plex").map { it.key })

    @Test fun theNuvioAppsEachShowTheirOwnFirst() {
        val both = listOf(item("legacy", source = "Nuvio Legacy"), item("official", source = "Nuvio"))
        assertEquals("official", TopShelf.picks("com.nuvio.tv", both, emptyList(), "Nuvio").first().key)
        assertEquals("legacy", TopShelf.picks("space.nuvio.nativelegacy", both, emptyList(), "Nuvio Legacy").first().key)
    }

    private val en = { t: String -> t }

    @Test fun whereYouAreInWhatYouWereWatching() {
        val h = item("a", progress = 0.5f).copy(sub = "S2 · E5", runtime = "1h 2m")
        assertEquals("S2 · E5, 31 minutes left  ·  Nuvio", TopShelf.line(h, "Nuvio", en))
        assertEquals("S2 · E5, 50% watched  ·  Nuvio", TopShelf.line(h.copy(runtime = ""), "Nuvio", en))
        assertEquals("S2 · E6, up next  ·  Nuvio", TopShelf.line(h.copy(sub = "S2 · E6", upNext = true), "Nuvio", en))
        assertEquals("31 minutes left  ·  Nuvio", TopShelf.line(h.copy(sub = ""), "Nuvio", en))
    }

    @Test fun whatATitleYouHaveNotStartedIs() =
        assertEquals("Drama · 2026  ·  Netflix", TopShelf.line(item("a").copy(genres = listOf("Drama", "Crime"), year = "2026"), "Netflix", en))

    @Test fun whatsOnTheChannel() {
        assertEquals("On now on 9665, until 10:30", TopShelf.liveLine("9665", "10:30", en))
        assertEquals("On now on 9665", TopShelf.liveLine("9665", "", en))
        assertEquals("On now", TopShelf.liveLine("", "", en))
    }

    @Test fun minutesInARuntime() = assertEquals(listOf(126, 52, 60, 0), listOf("2h 6m", "52 min", "1 h", "").map(TopShelf::minutes))

    @Test fun stremioIsItsOwn() =
        assertEquals(listOf("st"), TopShelf.picks("com.stremio.one", listOf(item("st", source = "Stremio"), item("nv", source = "Nuvio")), emptyList()).map { it.key })
}
