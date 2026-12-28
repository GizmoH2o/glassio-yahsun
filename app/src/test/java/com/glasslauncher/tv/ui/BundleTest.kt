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

    @Test fun `one showing under two names is one line, told by its channel and start`() {
        assertEquals(Inbox.showing(7, 1_800_000_000_000L), Inbox.showing(7, 1_800_000_020_000L))
        org.junit.Assert.assertNotEquals(Inbox.showing(7, 1_800_000_000_000L), Inbox.showing(8, 1_800_000_000_000L))
        assertEquals("", Inbox.showing(-1, 1_800_000_000_000L))
        assertEquals("", Inbox.showing(7, 0L))
    }
}
