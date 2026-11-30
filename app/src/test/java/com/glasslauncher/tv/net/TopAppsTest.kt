package com.glasslauncher.tv.net

import org.junit.Assert.assertEquals
import org.junit.Test

/** The phone remote's Watch › Apps: the 8 most used (time on screen, last two weeks), Home's order after. */
class TopAppsTest {
    private val home = listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "j")

    @Test fun `most used first`() =
        assertEquals(listOf("d", "a", "b", "c"), PhoneRemoteApi.rank(home, mapOf("d" to 900L, "a" to 100L), 4))

    @Test fun `unused ones in Home's order after them`() =
        assertEquals(listOf("j", "a", "b"), PhoneRemoteApi.rank(home, mapOf("j" to 5L), 3))

    @Test fun `without usage history, Home's first ones`() =
        assertEquals(home.take(8), PhoneRemoteApi.rank(home, emptyMap(), 8))

    @Test fun `only apps on Home, never more than asked`() {
        assertEquals(listOf("b", "a"), PhoneRemoteApi.rank(listOf("a", "b"), mapOf("zz" to 999L, "b" to 3L), 8))
        assertEquals(8, PhoneRemoteApi.rank(home, mapOf("c" to 1L), 8).size)
    }
}
