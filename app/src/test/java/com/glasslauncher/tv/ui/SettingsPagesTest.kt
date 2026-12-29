package com.glasslauncher.tv.ui

import com.glasslauncher.tv.live.LiveRowsService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Settings' eight pages: every setting has its place, once, and nothing is lost. */
class SettingsPagesTest {
    private val screen = File("src/main/java/com/glasslauncher/tv/ui/SettingsScreen.kt").readText()
    private val pages = SettingsPages.PAGES
    private val groups = pages.flatMap { it.lines }.filterIsInstance<SettingsPages.Group>()

    @Test fun `eight pages, each on one screen, every place named once`() {
        assertEquals(8, pages.size)
        for (p in pages) assertTrue(p.name, p.lines.size in 4..10)
        val names = SettingsPages.STOPS.drop(1)
        assertEquals(names.size, names.toSet().size)
        assertTrue(SettingsPages.STOPS.size < 100)      // 100 and up are other screens' (HomeScreen's requestSettings)
    }

    @Test fun `the places other screens open are there`() {
        for (p in listOf(SettingsPages.PHONE, SettingsPages.CATALOGS, SettingsPages.ACCOUNTS, SettingsPages.BACKUP, SettingsPages.HOME_BUTTON)) {
            assertNotEquals(p, 0, SettingsPages.at(p))
            assertEquals(p, SettingsPages.group(p)?.name)
        }
        assertNotEquals(0, PHONE_CATEGORY)
        assertEquals("Live TV", SettingsPages.STOPS[SettingsPages.at("Live TV")])
        assertEquals("Remote and devices", SettingsPages.pageOf(SettingsPages.PHONE).name)
        assertEquals("Look", SettingsPages.pageOf("").name)
    }

    @Test fun `every list of settings is made, and every group has settings from one`() {
        for (s in SettingsPages.SOURCES) assertTrue(s, screen.contains("Category(\"$s\")"))
        for (g in groups) assertTrue(g.name, SettingsPages.sources(g.name).isNotEmpty())
        for (g in groups) for (s in g.order) assertTrue(g.name + ": " + s, s in SettingsPages.sources(g.name))
    }

    @Test fun `the places are real ones, and name settings that exist`() {
        val places = SettingsPages.STOPS.toSet()
        for (s in SettingsPages.SOURCES) {
            // A renamed setting would slip into its list's own group unnoticed.
            for (n in SettingsPages.named(s)) assertTrue("$s: $n", screen.contains("(\"$n") || screen.contains("\"$n\""))
            for (at in SettingsPages.places(s, SettingsPages.named(s).toList())) assertTrue("$s: $at", at in places)
        }
        for (p in pages) for (l in p.lines) if (l is SettingsPages.One && l.live < 0) {
            assertEquals(l.title, p.name, SettingsPages.places(l.source, listOf(l.title)).single())
        }
    }

    @Test fun `what follows a setting goes with it, a heading with what's under it`() {
        assertEquals(listOf("Trailers", "Trailers", "Big picture", "Posters and cards", "Posters and cards"),
            SettingsPages.places(SettingsPages.HOME, listOf("Trailers", "  · Trailer mode", "Title time", null, "Episodes")))
        // Under one that's on the page itself: there too; what only follows it, with the rest of its list.
        assertEquals(listOf("Look", "Look", "Look", "More look settings"), SettingsPages.places(SettingsPages.LOOK, listOf("Light and dark", "  · Light from", "  · Dark from", "Something new")))
        // A note, by how it starts; one it doesn't know at the top: the list's own group.
        assertEquals(listOf("Profiles", "Profiles"), SettingsPages.places(SettingsPages.HOME, listOf("Profiles: each has its own list.", "Sam")))
        assertEquals(listOf("Big picture"), SettingsPages.places(SettingsPages.HOME, listOf("Something new")))
    }

    @Test fun `every setting of Live TV has a place`() {
        val places = SettingsPages.STOPS.toSet()
        com.glasslauncher.tv.live.LiveRows.SECTION_ROWS.forEachIndexed { s, rows ->
            for (id in rows) if (!com.glasslauncher.tv.live.LiveRows.head(id)) {
                val at = SettingsPages.livePlace(id, s)
                assertTrue("$id: $at", at in places)
                // On a page itself: one of its lines. In a group: one that reads Live TV's.
                val page = pages.firstOrNull { it.name == at }
                if (page != null) assertTrue("$id", page.lines.any { it is SettingsPages.One && it.live == id })
                else assertTrue(at, SettingsPages.LIVE in SettingsPages.sources(at))
            }
        }
    }

    @Test fun `the choice a setting is on is found by its words`() {
        assertEquals(1, choiceAt(listOf("Off", "On"), "On"))
        assertEquals(0, choiceAt(listOf("Auto", "24"), "Auto · 60"))
        assertEquals(1, choiceAt(listOf("Temperature", "Temperature + sky"), "Temperature + sky"))
        assertEquals(-1, choiceAt(listOf("A", "B"), "C"))
    }

    @Test fun `picking a choice steps straight to it`() {
        val all = listOf("a", "b", "c", "d")
        var at = 1; var steps = 0
        val row = Adjust("x", "", { all[at] }, { at = (at + it).mod(all.size); steps++ }, { all })
        choose(row, 3); assertEquals(3, at)
        choose(row, 0); assertEquals(0, at)
        choose(row, 0); assertEquals(2, steps)      // already on it: nothing
    }

    @Test fun `Live TV's hints leave out the keys Glassio's rows say themselves`() {
        assertEquals("The color of the focus.", LiveRowsService.plain("The color of the focus (← → to change it)."))
        assertEquals("The sample shows it.", LiveRowsService.plain("← → to change it; the sample shows it."))
        assertEquals("", LiveRowsService.plain(""))
    }

    @Test fun `the Reset of the age lock is beside it, not under the kids limits it leaves alone`() {
        assertEquals("Locked channels and shows", SettingsPages.livePlace(com.glasslauncher.tv.live.LiveRows.RESET_ROW, 6))
        assertEquals("Guide", SettingsPages.livePlace(com.glasslauncher.tv.live.LiveRows.RESET_ROW, 2))
    }

    @Test fun `how long before a card opens, as it is said`() = org.junit.Assert.assertEquals(listOf("At once", "0.15 s", "0.3 s", "1 s", "1.5 s", "5 s"), listOf(0, 150, 300, 1_000, 1_500, 5_000).map(::cardWait))
}
