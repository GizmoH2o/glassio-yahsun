package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Top Shelf: what an app selected on Home shows above the apps (its titles from what Glassio already knows). */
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

    @Test fun theAppsFolderShowsWhatsInItsApps() {
        val picks = TopShelf.picksForAll(setOf(netflix, nuvio), watching = listOf(item("a", source = "Nuvio"), item("v", source = "Stremio")),
            more = listOf(item("n", platform = "Netflix"), item("p", platform = "Prime Video")))
        assertEquals(listOf("a", "n"), picks.map { it.key })
    }

    @Test fun stremioIsItsOwn() =
        assertEquals(listOf("st"), TopShelf.picks("com.stremio.one", listOf(item("st", source = "Stremio"), item("nv", source = "Nuvio")), emptyList()).map { it.key })
}
