package com.glasslauncher.tv.ui

import com.glasslauncher.tv.live.LiveRowsService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Settings' pages: opened by name, a short list first, the rest under Advanced, nothing lost. */
class SettingsPagesTest {
    private val screen = File("src/main/java/com/glasslauncher/tv/ui/SettingsScreen.kt").readText()

    @Test fun `the pages other screens open are the ones named`() {
        assertEquals(SettingsPages.ORDER.size, SettingsPages.ORDER.toSet().size)
        for (p in listOf(SettingsPages.PHONE, SettingsPages.CATALOGS, SettingsPages.ACCOUNTS, SettingsPages.SYSTEM)) assertEquals(p, SettingsPages.ORDER[SettingsPages.at(p)])
        assertNotEquals(0, PHONE_CATEGORY)
        // Every page listed is one the screen makes, and there's a place for the focus of each.
        for (p in SettingsPages.ORDER - SettingsPages.LIVE.toSet() - SettingsPages.LIVE_REST) assertTrue(p, screen.contains("Category(\"$p\""))
        assertTrue(SettingsPages.ORDER.size <= 24)
    }

    @Test fun `rows under Advanced keep their order, and every row is on one list`() {
        val rows = listOf("Type", "Poster motion", "  · Speed", null, "Start after", "  · On battery", "Video link", "Add video link", "Install Aerial Views")
        val (first, rest) = SettingsPages.split("Screensaver", rows, { it })
        assertEquals(listOf("Type", "Start after", "  · On battery"), first)
        assertEquals(listOf("Poster motion", "  · Speed", null, "Video link", "Add video link", "Install Aerial Views"), rest)
        assertEquals(rows.size, first.size + rest.size)
    }

    @Test fun `something wrong shows, a page with little left over shows it all`() {
        val rows = listOf("Type", "A", "B", "C", "D", "Broken")
        assertEquals(listOf("Type", "Broken"), SettingsPages.split("Screensaver", rows, { it }) { it == "Broken" }.first)
        assertEquals(rows.take(4) to emptyList<String>(), SettingsPages.split("Screensaver", rows.take(4), { it }))
        assertEquals(rows to emptyList<String>(), SettingsPages.split("Cameras", rows, { it }))
    }

    @Test fun `the short lists name real rows`() {
        // A renamed row would slip under Advanced unnoticed.
        val src = File("src/main/java/com/glasslauncher/tv/ui/SettingsPages.kt").readText()
        val main = src.substringAfter("private val MAIN").substringBefore("/** Fewer than this")
        val names = Regex("\"([^\"]+)\"").findAll(main).map { it.groupValues[1] }.filter { it !in SettingsPages.ORDER }.toSet()
        assertTrue(names.size > 30)
        for (n in names) assertTrue(n, screen.contains("\"$n\""))
    }

    @Test fun `Live TV's hints leave out the keys Glassio's rows say themselves`() {
        assertEquals("The color of the focus.", LiveRowsService.plain("The color of the focus (← → to change it)."))
        assertEquals("The sample shows it.", LiveRowsService.plain("← → to change it; the sample shows it."))
        assertEquals("", LiveRowsService.plain(""))
    }
}
