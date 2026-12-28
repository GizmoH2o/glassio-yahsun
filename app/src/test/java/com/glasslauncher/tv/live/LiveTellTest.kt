package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tell me when it's on: which showing, and which titles count. */
class LiveTellTest {
    private fun at(t: Long) = LiveHome.Airing().apply { start = t; end = t + 10 }

    @Test fun `the soonest that hasn't started`() {
        assertEquals(20L, LiveTell.next(listOf(at(30), at(5), at(20)), 10)?.start)
        assertNull(LiveTell.next(listOf(at(5)), 10))
    }

    @Test fun `the title itself, not another show's episode of that name`() {
        assertTrue(LiveSearchRules.sameTitle("The Assassin [New]", "The Assassin"))
        assertFalse(LiveSearchRules.sameTitle("The Assassin - S02E05", "The Assassin"))
        assertFalse(LiveSearchRules.sameTitle("The Assassins", "The Assassin"))
        assertFalse(LiveSearchRules.sameTitle("Anything", " "))
    }

    @Test fun `the episode in the guide's words`() {
        assertEquals("S2 E3 · Low Tide", LiveHome.episodeWords("S02 E03 Low Tide"))
        assertEquals("Low Tide", LiveHome.episodeWords("Low Tide"))
        assertEquals("", LiveHome.episodeWords(""))
    }
}
