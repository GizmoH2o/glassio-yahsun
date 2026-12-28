package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The inbox's lines: the same match on many channels is one bundle, in the order they came. */
class BundleTest {
    @Test fun `alike ones go together, each bundle led by the first`() {
        val got = bundle(listOf("palace:tnt", "liverpool:lfc", "palace:now", "palace:astro", "liverpool:sky")) { a, b -> a.substringBefore(':') == b.substringBefore(':') }
        assertEquals(listOf(listOf("palace:tnt", "palace:now", "palace:astro"), listOf("liverpool:lfc", "liverpool:sky")), got)
    }

    @Test fun `none alike, one each`() {
        assertEquals(listOf(listOf(1), listOf(2), listOf(3)), bundle(listOf(1, 2, 3)) { _, _ -> false })
    }

    @Test fun `nothing, nothing`() {
        assertEquals(emptyList<List<Int>>(), bundle(emptyList<Int>()) { _, _ -> true })
    }

    @Test fun `one showing is told by its channel, or a copy of it, and its start`() {
        val at = 1_800_000_000_000L
        assertEquals(true, Inbox.oneShowing(7, "Northern Sport", at, 7, "", at + 20_000))
        assertEquals("another copy of the channel", true, Inbox.oneShowing(7, "Northern Sport", at, 9, "northern sport ", at))
        assertEquals("the one after it", false, Inbox.oneShowing(7, "Northern Sport", at, 7, "Northern Sport", at + 3_600_000))
        assertEquals("another channel", false, Inbox.oneShowing(7, "Northern Sport", at, 9, "Southern Sport", at))
        assertEquals("no channel known", false, Inbox.oneShowing(-1, "", at, -1, "", at))
    }
}
