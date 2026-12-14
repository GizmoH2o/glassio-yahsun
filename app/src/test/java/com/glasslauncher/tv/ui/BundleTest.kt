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
}
