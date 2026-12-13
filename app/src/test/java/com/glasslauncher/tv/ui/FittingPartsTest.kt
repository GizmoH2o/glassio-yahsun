package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The top bar's weather: whole parts only, as many as fit, the last going first. */
class FittingPartsTest {
    private val parts = listOf("32°", "Drizzle", "Montego Bay")

    @Test fun `all of it when it fits`() {
        assertEquals("32°  ·  Drizzle  ·  Montego Bay", fittingParts(parts) { true })
    }

    @Test fun `the city goes first, then the condition`() {
        assertEquals("32°  ·  Drizzle", fittingParts(parts) { it.length <= 20 })
        assertEquals("32°", fittingParts(parts) { it.length <= 6 })
    }

    @Test fun `the temperature stays even with no room`() {
        assertEquals("32°", fittingParts(parts) { false })
        assertEquals("", fittingParts(emptyList()) { false })
    }
}
