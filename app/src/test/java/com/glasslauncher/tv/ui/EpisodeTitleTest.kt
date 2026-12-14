package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Airing this week: an episode's own title beside "S2 · E11", not the guides' placeholders. */
class EpisodeTitleTest {
    @Test fun `placeholders are left out`() {
        for (t in listOf("Episode 11", "episode 3", "Ep. 4", "Ep 4", "Chapter 12", "TBA", "tbd", "", "  ")) assertNull(t, episodeTitleShown(t))
    }

    @Test fun `real titles stay`() {
        assertEquals("Make Allies", episodeTitleShown("Make Allies"))
        assertEquals("Episode 11: The Return", episodeTitleShown("Episode 11: The Return"))
        assertEquals("The Last Episode", episodeTitleShown("The Last Episode"))
    }
}
