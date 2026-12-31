package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The setups: a look and how Live TV behaves, and what one press puts back. */
class LiveSetupTest {
    @Test fun `eight, each with a look and a name of its own`() {
        assertEquals(8, LiveSetup.ALL.size)
        assertEquals(8, LiveSetup.ALL.map { it.id }.toSet().size)
        assertEquals(8, LiveSetup.ALL.map { it.look }.toSet().size)
        assertEquals(8, LiveSetup.ALL.map { it.name() }.toSet().size)
        for (s in LiveSetup.ALL) for (l in LiveSetup.LOOK..LiveSetup.SOUND) assertTrue("${s.id} $l", s.words(l).isNotEmpty())
    }

    @Test fun `undone, everything it changed is as it was`() {
        val before = mapOf("playerStays" to 10, "subtitles" to null)
        val after = mapOf("playerStays" to 4, "subtitles" to true)
        assertEquals(before, LiveSetup.back(before, after, after))
    }

    @Test fun `what was changed since by hand stays`() {
        val before = mapOf("playerStays" to 10, "subtitles" to null)
        val after = mapOf("playerStays" to 4, "subtitles" to true)
        assertEquals(mapOf("subtitles" to null), LiveSetup.back(before, after, mapOf("playerStays" to 15, "subtitles" to true)))
    }
}
