package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.Moods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search's words: what comes first, the name meant. */
class SearchWordsTest {
    private fun title(name: String) = HeroItem("movie:$name", name, "movie", name, "", "", "", "", "", "", emptyList(), "")

    @Test fun `the big one is the name typed, then one that starts so, then the first found`() {
        val all = listOf(title("The Heat"), title("Heat Wave"), title("Heat"))
        assertEquals("Heat", topTitle("heat", all)?.name)
        assertEquals("Heat Wave", topTitle("heat w", all)?.name)
        assertEquals("The Heat", topTitle("pacino", all)?.name)
        assertNull(topTitle("heat", emptyList()))
        assertEquals("Snowfall", topTitle("snowfalll", listOf(title("White Blast"), title("Snowfall")))?.name)
        // The film and the series of one name: the better rated, once both are known.
        val film = title("Severance").copy(rating = "6.4"); val series = title("Severance").copy(key = "series:s", type = "series", rating = "8.7")
        assertEquals("series", topTitle("severan", listOf(film, series))?.type)
        assertEquals("movie", topTitle("severan", listOf(film, series.copy(rating = "")))?.type)
    }

    @Test fun `one of each kind, then the second ones`() {
        assertEquals(listOf("a1", "b1", "c1", "a2"), mixed(listOf(listOf("a1", "a2", "a3"), listOf("b1"), emptyList(), listOf("c1", "c2")), 4))
        assertEquals(listOf("a1"), mixed(listOf(listOf("a1")), 4))
        assertEquals(emptyList<String>(), mixed(emptyList<List<String>>(), 4))
    }

    @Test fun `a channel is meant by its number or how its name starts`() {
        assertTrue(meansChannel("214", 214, "Northern Films"))
        assertTrue(!meansChannel("21", 214, "Northern Films"))
        assertTrue(meansChannel("nor", 214, "Northern Films"))
        assertTrue(!meansChannel("films", 214, "Northern Films"))
    }

    @Test fun `how far a show is and what's left`() {
        val m = 60_000L
        assertEquals(50 to 30, onNowLine(100 * m, 160 * m, 130 * m))
        assertNull(onNowLine(100 * m, 160 * m, 160 * m))
        assertNull(onNowLine(100 * m, 160 * m, 90 * m))
        assertNull(onNowLine(0, 0, 90 * m))
        assertEquals("1 hr 34 min", lasted(94 * m)); assertEquals("45 min", lasted(45 * m)); assertEquals("2 hr", lasted(120 * m)); assertEquals("", lasted(-m))
    }

    @Test fun `a slip in one word of a name finds the word`() {
        val names = listOf("Last Train to Halden", "Dexter")
        assertEquals("halden", closestWord("haldne", names))
        assertEquals("Dexter", closestWord("dextre", names))
        assertNull(closestWord("severance", names))
    }

    @Test fun `said - a length, a mood, something for Live TV`() {
        fun fits(s: String) = voiceCommand(s) as VoiceCommand.Fits
        assertEquals(120, fits("Films under 2 hours").minutes); assertNull(fits("films under two hours").mood)
        assertEquals("Scary", fits("something scary").mood?.label)
        assertEquals("Scary" to 120, fits("Scary films under 90 minutes").let { it.mood?.label to it.minutes })
        assertEquals("Feel-good", fits("a feel good movie").mood?.label ?: "")
        assertEquals(60, fits("something under an hour").minutes); assertEquals(30, fits("shows under half an hour").minutes)
        assertNull(voiceCommand("films with brad pitt")); assertNull(voiceCommand("something like heat")); assertNull(voiceCommand("series"))
        assertTrue(voiceCommand("Put the football on") is VoiceCommand.Channel)
        assertTrue(voiceCommand("put on the arsenal game") is VoiceCommand.Channel)
        assertNull(voiceCommand("put"))
    }

    @Test fun `the moods offered`() {
        val all = Moods.tiles(false)
        assertEquals(listOf("Adventure", "Crime", "Slow and cosy", "Scary", "Under 2 hours"), all.take(5).map { it.first })
        assertEquals(120, all[4].third); assertNull(all[4].second); assertNotNull(all[0].second)
        val kids = Moods.tiles(true).map { it.first }
        assertTrue("Scary" !in kids && "Crime" !in kids && Moods.KIDS !in kids && "Under 2 hours" in kids)
    }

    @Test fun `watch opens what it names`() {
        fun watched(said: String) = (voiceCommand(said) as? VoiceCommand.Watch)?.name
        assertEquals("sky sports main event uk", watched("Watch Sky Sports Main Event UK"))
        assertEquals("bbc one", watched("I want to watch BBC One please."))
        assertEquals("tlc", watched("switch to TLC"))
        assertNull(watched("watchmen"))
        assertNull(watched("sky sports main event"))
        assertTrue(voiceCommand("watch something scary") is VoiceCommand.Fits)
        assertTrue(voiceCommand("watch channel 302") is VoiceCommand.Channel)
        assertTrue(voiceCommand("play Severance") is VoiceCommand.Play)
    }

    @Test fun `the keys and the names they could be`() {
        assertEquals("da", typedOn("d", "a"))
        assertEquals("", typedOn("", " ")); assertEquals("a ", typedOn("a ", " "))
        assertEquals(60, typedOn("a".repeat(60), "b").length)
        assertEquals(1, keyRight(0, 36)); assertNull(keyRight(5, 36)); assertNull(keyRight(35, 36)); assertNull(keyRight(33, 34))
        assertEquals(listOf("Dexter", "Dexter: Resurrection", "Poor Dexter"), namesFrom("dex", listOf("Poor Dexter", "Dexter", "Heat", "dexter", "Dexter: Resurrection")))
        assertEquals(emptyList<String>(), namesFrom("", listOf("Dexter")))
        assertTrue(startsWord("de", "Rio de Janeiro")); assertTrue(!startsWord("de", "Ryders"))
    }
}
