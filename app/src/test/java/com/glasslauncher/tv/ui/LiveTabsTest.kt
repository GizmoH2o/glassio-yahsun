package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Live TV page's lists: which there are, and which one it opens on. */
class LiveTabsTest {
    private fun sizes(recent: Int, fav: Int, sports: Int, soon: Int): (String) -> Int =
        { mapOf(LiveTabs.RECENT to recent, LiveTabs.FAVORITES to fav, LiveTabs.SPORTS to sports, LiveTabs.SOON to soon)[it]!! }
    private fun on(chosen: String?, key: String, size: (String) -> Int) = LiveTabs.on(LiveTabs.shown(size), chosen, key, size)

    @Test fun `an empty list has no word, but Favorites (to choose them)`() {
        assertEquals(listOf(LiveTabs.RECENT, LiveTabs.FAVORITES, LiveTabs.SOON), LiveTabs.shown(sizes(3, 0, 0, 2)))
        assertEquals(listOf(LiveTabs.FAVORITES), LiveTabs.shown(sizes(0, 0, 0, 0)))
    }

    @Test fun `a match's competition is said once`() {
        val about = com.glasslauncher.tv.live.LiveHome::aboutLine
        assertEquals("Premier League 26/27", about("Premier League 26/27", "Premier League 26/27"))
        assertEquals("La Liga. From Madrid.", about("La Liga", "From Madrid."))
        assertEquals("La Liga", about("La Liga", "")); assertEquals("From Madrid.", about("", "From Madrid."))
    }

    @Test fun `it opens on the setting's list, else the first with something in it`() {
        assertEquals(LiveTabs.SPORTS, on(null, "sports", sizes(3, 1, 4, 2)))
        assertEquals(LiveTabs.RECENT, on(null, "sports", sizes(3, 1, 0, 2)))
        assertEquals(LiveTabs.SOON, on(null, "favorites", sizes(0, 0, 0, 2)))
        assertEquals(LiveTabs.FAVORITES, on(null, "recent", sizes(0, 0, 0, 0)))
        assertEquals(LiveTabs.RECENT, on(null, "nonsense", sizes(3, 1, 4, 2)))
    }

    @Test fun `where you went stays, until its list is gone`() {
        assertEquals(LiveTabs.SOON, on(LiveTabs.SOON, "recent", sizes(3, 1, 4, 2)))
        assertEquals(LiveTabs.FAVORITES, on(LiveTabs.FAVORITES, "recent", sizes(3, 0, 4, 2)))
        assertEquals(LiveTabs.RECENT, on(LiveTabs.SPORTS, "recent", sizes(3, 1, 0, 2)))
    }
}
