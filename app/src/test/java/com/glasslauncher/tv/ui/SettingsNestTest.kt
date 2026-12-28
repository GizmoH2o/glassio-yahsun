package com.glasslauncher.tv.ui

import com.glasslauncher.tv.live.LiveRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Settings under the one they need: one step in, there while it's on, none lost. */
class SettingsNestTest {
    private fun toggle(name: String, on: Boolean = true, key: String = "") = Toggle(name, "", { on }, { }).also { it.key = key }
    private fun shown(place: String, vararg rows: SRow) = SettingsNest.arrange(place, rows.toList()).map { it.depth to SettingsNest.plain(nameOf(it) ?: "-") }

    @Test fun `what needs another stands under it, in steps`() {
        assertEquals(listOf(0 to "Posters open up when selected", 1 to "Card style", 1 to "Trailer in the open card", 2 to "Trailer sound in the card", 0 to "Episodes"),
            shown("Posters and cards", toggle("Trailer sound in the card"), toggle("Trailer in the open card"), toggle("Posters open up when selected"), toggle("Card style"), toggle("Episodes")))
    }

    @Test fun `off, they're gone, and it says what it would bring`() {
        val rows = SettingsNest.arrange("Big picture", listOf(toggle("Auto-play", false), toggle("Title time"), toggle("Title style")))
        assertEquals(listOf("Auto-play", "Title style"), rows.map { nameOf(it) })
        assertEquals(listOf("Title time"), rows[0].brings)
        val card = Adjust("Trailer in the open card", "", { "Off" }, { }, { listOf("Off", "After 3 s") })
        assertEquals(listOf(0 to "Trailer in the open card"), shown("Posters and cards", card, toggle("Trailer sound in the card")))
    }

    @Test fun `some count without it, and stay`() {
        assertEquals(listOf(0 to "Phone remote", 1 to "Live TV on the phone page"), shown(SettingsPages.PHONE, toggle("Phone remote", false), toggle("Live TV on the phone page")))
    }

    @Test fun `one marked as under another follows it, wherever that goes`() {
        assertEquals(listOf(0 to "At a glance row", 1 to "Weather forecast", 1 to "Prayer times", 2 to "Method", 0 to "Other"),
            shown("At a glance", toggle("Prayer times"), toggle("  · Method"), toggle("At a glance row"), toggle("Weather forecast"), toggle("Other")))
        assertEquals(listOf(0 to "On the screensaver", 1 to "Size", 0 to "Doorbell pop-up"), shown("Cameras", toggle("On the screensaver", false), toggle("  · Size"), toggle("Doorbell pop-up")))
    }

    @Test fun `Live TV's go by their number, in any language`() {
        val country = "live:${LiveRows.BY_COUNTRY_ROW}"; val fold = "live:${LiveRows.FOLD_ROW}"; val sort = "live:${LiveRows.GROUP_SORT_ROW}"
        assertEquals(listOf(0 to "a", 1 to "b", 2 to "c"), shown("Channels", toggle("a", key = country), toggle("b", key = fold), toggle("c", key = sort)))
        assertEquals(listOf(0 to "a"), shown("Channels", toggle("a", false, country), toggle("b", key = fold), toggle("c", key = sort)))
        val off = Adjust("Reserva", "", { "Desligada" }, { }, { listOf("Desligada", "5 s") }).also { it.key = "live:${LiveRows.RESERVE_ROW}" }
        assertEquals(listOf(0 to "Reserva"), shown("Connection", off, toggle("x", key = "live:${LiveRows.GROW_ROW}")))
    }

    @Test fun `found by the search, one says what it needs`() {
        val rows = listOf(toggle("a", false, "live:${LiveRows.BY_COUNTRY_ROW}"), toggle("b", key = "live:${LiveRows.FOLD_ROW}"), toggle("c", key = "live:${LiveRows.GROUP_SORT_ROW}"))
        assertEquals("a", SettingsNest.needs("Channels", rows[2], rows))
        assertNull(SettingsNest.needs("Channels", rows[0], rows))
    }

    @Test fun `every one named is a setting of that group`() {
        val screen = File("src/main/java/com/glasslauncher/tv/ui/SettingsScreen.kt").readText()
        for (place in SettingsNest.places()) {
            assertTrue(place, SettingsPages.at(place) > 0)
            for ((of, kid) in SettingsNest.named(place)) for (n in listOf(of, kid)) {
                if (n.startsWith("live:")) {
                    val id = n.substring(5).toInt()
                    val section = LiveRows.SECTION_ROWS.indexOfFirst { id in it }
                    assertEquals(n, place, SettingsPages.livePlace(id, section))
                } else {
                    // (One that's marked goes with the setting over it.)
                    val marked = screen.contains("\"  · $n\"")
                    assertTrue(n, marked || screen.contains("\"$n\""))
                    assertTrue("$place: $n", marked || SettingsPages.sources(place).filter { it != SettingsPages.LIVE }.any { SettingsPages.places(it, listOf(n)).single() == place })
                }
            }
        }
    }
}
