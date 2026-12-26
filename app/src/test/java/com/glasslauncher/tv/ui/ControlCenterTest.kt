package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Control Center: which tiles show, that they fit the screen, and the sleep timer's ring. */
class ControlCenterTest {
    private val r = ControlCenterRules

    @Test fun `all settings always shows, last`() {
        val none = r.tiles(r.CHOICES.map { it.first }.toSet(), inputs = true, today = true, following = false, camera = false)
        assertEquals(listOf("settings"), none)
        assertEquals("settings", r.tiles(emptySet(), true, true, true, true).last())
    }

    @Test fun `a tile only with something behind it`() {
        val t = r.tiles(emptySet(), inputs = false, today = false, following = false, camera = false)
        assertEquals(listOf("sleep", "look", "recents", "wifi", "bluetooth", "tv", "settings"), t)
        assertEquals(1, r.rows(t).last().size)
    }

    @Test fun `it fits the screen without scrolling, with music and every tile`() {
        for (music in listOf(false, true)) for (n in 1..11) {
            val rows = (n + 1) / 2
            val high = 32f + 38f + 10f + 48f + 10f + (if (music) 62f else 0f) + rows * r.tileHeight(rows, music) + (rows - 1) * 7f
            assertTrue("$n tiles, music $music: $high", high <= 496.5f)
        }
        assertEquals(59f, r.tileHeight(4, true), 0.01f)      // the design's own height with its eight tiles
    }

    @Test fun `minutes left are counted up, and none once it is over`() {
        val now = 1_000_000L
        assertEquals(15, r.sleepLeft(now + 15 * 60_000, now))
        assertEquals(15, r.sleepLeft(now + 15 * 60_000 - 1, now))
        assertEquals(1, r.sleepLeft(now + 1, now))
        assertEquals(0, r.sleepLeft(now, now))
        assertEquals(0, r.sleepLeft(0, now))
    }

    @Test fun `the ring empties with the time asked for`() {
        assertEquals(1f, r.sleepShare(30, 30), 0f)
        assertEquals(0.5f, r.sleepShare(15, 30), 0f)
        assertEquals(1f, r.sleepShare(40, 0), 0f)      // set before it kept what was asked
        assertEquals(0f, r.sleepShare(0, 30), 0f)
    }

    @Test fun `every look has a name`() {
        assertEquals(6, LOOKS.map { it.first }.toSet().size)
        assertEquals("Custom", lookName(""))
    }
}
