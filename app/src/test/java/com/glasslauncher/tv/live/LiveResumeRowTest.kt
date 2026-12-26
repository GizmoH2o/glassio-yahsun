package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which past shows left partway can still be carried on from Home. */
class LiveResumeRowTest {
    private val hour = 3600_000L
    private val day = 24 * hour
    private val now = 100 * day

    private fun left(ago: Long) = LiveResume.Entry().apply { program.start = now - ago }

    @Test fun `a show still in the channel's catch-up can`() {
        assertTrue(LiveResume.canCarryOn(left(2 * day), 3, now))
    }

    @Test fun `one past it can't`() {
        assertFalse(LiveResume.canCarryOn(left(4 * day), 3, now))
    }

    @Test fun `one about to fall out of it can't`() {
        assertFalse(LiveResume.canCarryOn(left(3 * day - hour / 2), 3, now))
    }

    @Test fun `a channel without catch-up can't`() {
        assertFalse(LiveResume.canCarryOn(left(hour), 0, now))
    }

    @Test fun `the TV's list keeps only what can be carried on, once, with a link that opens`() {
        val rows = listOf(LiveResume.Row(1, "old", "x"), LiveResume.Row(2, "a", "A"), LiveResume.Row(3, "a", "A"), LiveResume.Row(4, "b", "closed"))
        val d = LiveResume.change(rows, mapOf("a" to "A", "b" to "B", "c" to "C"))
        assertEquals(listOf(1L, 2L), d.delete)
        assertEquals(listOf(4L), d.relink.map { it.row })
        assertEquals(setOf("c"), d.add)
    }

    @Test fun `a card's link names one show and nothing else`() {
        assertEquals(1265 to 1798300000000L, LiveResume.which("zero-live://resume/1265/1798300000000"))
        for (bad in listOf(null, "", "zero-live://resume/1265", "zero-live://resume/-1/5", "zero-live://resume/1265/5?x=1", "https://resume/1/2", "zero-live://resume/99999999999/1"))
            assertNull(LiveResume.which(bad))
    }
}
