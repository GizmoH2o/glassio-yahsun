package com.glasslauncher.tv.live

import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveListRulesTest {
    private val names = { code: String -> LiveListRules.country(code, Locale.ENGLISH) }

    @Test fun `each country's categories go together, as the countries first come, those of none last`() {
        assertEquals(listOf(1, 3, 2, 5, 0, 4), LiveListRules.byCountry(listOf("", "US", "UK", "US", "", "UK")))
    }

    @Test fun `by name, the countries go by theirs`() {
        assertEquals(listOf(2, 1, 0, 3), LiveListRules.byCountry(listOf("US", "UK", "CA", ""), name = names))
    }

    @Test fun `the TV's own country is first, when it's there`() {
        assertEquals(listOf(2, 4, 1, 3, 0), LiveListRules.byCountry(listOf("", "UK", "US", "CA", "US"), "US"))
        assertEquals(listOf(1, 0), LiveListRules.byCountry(listOf("", "UK"), "US"))
    }

    @Test fun `nothing is lost, and with no countries nothing moves`() {
        assertEquals(listOf(0, 1, 2), LiveListRules.byCountry(listOf("", "", "")))
        assertEquals(emptyList<Int>(), LiveListRules.byCountry(emptyList()))
    }

    @Test fun `a heading where the country changes, none over your own`() {
        assertEquals(listOf(null, null, "US", null, "UK", ""), LiveListRules.headings(listOf(null, null, "US", "US", "UK", "")))
    }

    @Test fun `all of one country, or of none, no headings`() {
        assertEquals(listOf(null, null, null), LiveListRules.headings(listOf(null, "US", "US")))
        assertEquals(listOf(null, null), LiveListRules.headings(listOf("", "")))
        assertEquals(emptyList<String?>(), LiveListRules.headings(emptyList()))
    }

    @Test fun `the rows stand under Search, lower where there's a heading over them`() {
        assertArrayEquals(floatArrayOf(0f, 70f, 196f, 266f, 336f), LiveListRules.tops(listOf(null, "US", null), 70f, 56f), 0.01f)
        assertArrayEquals(floatArrayOf(0f, 70f), LiveListRules.tops(emptyList(), 70f, 56f), 0.01f)
    }

    @Test fun `a column goes down only as far as the focus needs, and never past its ends`() {
        assertEquals(0f, LiveListRules.scrollTo(70f, 140f, 0f, 1000f, 3000f, 100f), 0.01f)
        assertEquals(240f, LiveListRules.scrollTo(1070f, 1140f, 0f, 1000f, 3000f, 100f), 0.01f)
        assertEquals(400f, LiveListRules.scrollTo(500f, 570f, 900f, 1000f, 3000f, 100f), 0.01f)
        assertEquals(2000f, LiveListRules.scrollTo(2930f, 3000f, 0f, 1000f, 3000f, 100f), 0.01f)
        assertEquals(0f, LiveListRules.scrollTo(70f, 140f, 300f, 1000f, 500f, 100f), 0.01f)
    }

    @Test fun `a long category's own part is what's after the bar`() {
        assertEquals("Setanta", LiveListRules.tail("Sports | Setanta"))
        assertEquals("Entertainment", LiveListRules.tail("Entertainment"))
        assertEquals("Sports | ", LiveListRules.tail("Sports | "))
    }

    private fun show(from: Long, to: Long) = Xtream.Program().also { it.start = from; it.end = to; it.title = "x" }

    @Test fun `what's on later starts after what's on, and past the end when nothing does`() {
        val day = listOf(show(0, 10), show(10, 20), show(20, 30))
        assertEquals(2, LiveListRules.nextOf(day, 15))
        assertEquals(3, LiveListRules.nextOf(day, 25))
        assertEquals(0, LiveListRules.nextOf(emptyList(), 25))
    }

    @Test fun `without catch-up it goes back no further than what's on`() {
        val day = listOf(show(0, 10), show(10, 20), show(20, 30))
        assertEquals(1, LiveListRules.firstOf(day, Xtream.Channel(), 15))
        assertEquals(3, LiveListRules.firstOf(day, Xtream.Channel(), 40))
    }

    @Test fun `with catch-up it goes back through the shows it still has`() {
        val hour = 3_600_000L
        val now = 100 * hour
        val day = (0L until 110L).map { show(it * hour, (it + 1) * hour) }
        val kept = Xtream.Channel().also { it.archive = 2 }      // days
        assertEquals(52, LiveListRules.firstOf(day, kept, now))
        assertEquals(0, LiveListRules.firstOf(day, kept.also { it.archive = 7 }, now))
    }

    @Test fun `a country is said in the language on screen`() {
        assertEquals("United Kingdom", names("UK"))
        assertEquals("United States", names("US"))
        assertEquals("Royaume-Uni", LiveListRules.country("UK", Locale.FRENCH))
    }
}
