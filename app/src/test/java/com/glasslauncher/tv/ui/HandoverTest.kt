package com.glasslauncher.tv.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home covered while a page asked for from Live TV is read (Handover). */
class HandoverTest {
    @After fun after() = Handover.clear()

    @Test fun `covers Home at once, and goes under the page as it opens`() {
        val id = Handover.ask("Heat")
        assertTrue(Handover.waiting())
        assertTrue(Handover.takes(id))
        Handover.opened()
        assertFalse(Handover.waiting())
        assertEquals(Handover.Step.OPEN, Handover.now.value?.step)
    }

    @Test fun `what's read after Back or Home isn't opened`() {
        val a = Handover.ask("Heat")
        Handover.leave()
        assertFalse(Handover.takes(a))
        val b = Handover.ask("Heat")
        Handover.clear()
        assertFalse(Handover.takes(b))
    }

    @Test fun `only the last one asked for is taken`() {
        val a = Handover.ask("Heat")
        val b = Handover.ask("Ronin")
        assertFalse(Handover.takes(a))
        assertTrue(Handover.takes(b))
    }

    @Test fun `a page opened with nothing covered leaves it so`() {
        Handover.clear()
        Handover.opened()
        assertNull(Handover.now.value)
    }
}
