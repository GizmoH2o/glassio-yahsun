package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's dock, and where the page stands under it. */
class HomeDockTest {
    private val apps = listOf("a", "b", "c", "d", "e", "f", "g", "h")

    @Test fun `Live TV first, All apps last, and what fits between`() =
        assertEquals(listOf(DOCK_LIVE, "a", "b", "c", "d", "e", FOLDER_KEY), dockTiles(apps, live = true, folder = true, folderPos = -1, n = 7, all = false))

    @Test fun `without All apps, every app`() =
        assertEquals(listOf(DOCK_LIVE) + apps, dockTiles(apps, live = true, folder = false, folderPos = -1, n = 7, all = false))

    @Test fun `while one is moved, every app, All apps where it was`() {
        val t = dockTiles(apps, live = true, folder = true, folderPos = -1, n = 7, all = true)
        assertEquals(apps.size + 2, t.size)
        assertEquals(6, t.indexOf(FOLDER_KEY))
    }

    @Test fun `All apps where you put it`() =
        assertEquals(listOf("a", FOLDER_KEY, "b"), dockTiles(listOf("a", "b"), live = false, folder = true, folderPos = 1, n = 7, all = false))

    @Test fun `no apps is no trouble`() {
        assertEquals(listOf(DOCK_LIVE, FOLDER_KEY), dockTiles(emptyList(), live = true, folder = true, folderPos = 4, n = 7, all = false))
        assertEquals(emptyList<String>(), dockTiles(emptyList(), live = false, folder = false, folderPos = -1, n = 7, all = false))
    }

    @Test fun `the tiles fit the bar`() {
        for (n in DOCK_MIN..DOCK_MAX) assertTrue(dockTile(n).first * n + 12f * (n - 1) <= 960f - 2 * DOCK_SIDE)
    }

    @Test fun `a row stops at the same height, the last ones at the page's end`() {
        assertEquals(425f, rowStop(top = 500f, page = 3000f, screen = 540f, unit = 1f), 0.01f)
        assertEquals(472f, rowStop(top = 900f, page = 1000f, screen = 540f, unit = 1f), 0.01f)
        assertEquals(0f, rowStop(top = 40f, page = 300f, screen = 540f, unit = 1f), 0.01f)
    }

    @Test fun `a row above goes before it reaches the top`() {
        assertEquals(1f, rowSeen(75f, 1f), 0.01f)
        assertEquals(0f, rowSeen(20f, 1f), 0.01f)
        assertEquals(0f, rowSeen(-200f, 1f), 0.01f)
    }
}
