package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * The merged list kept between openings (LiveLineupFile) and the copies Xtream.saved hands out: the same list back,
 * channel for channel, a merged channel still one object wherever it's listed, and nothing for another key.
 */
class LiveLineupFileTest {
    private fun ch(id: Int, name: String, cat: String) = Xtream.Channel().apply {
        this.id = id; num = id; this.name = name; category = cat; key = Xtream.fold(name); epg = "e$id"; logo = "http://l/$id.png"
    }

    /** Favorites, All channels, UK: BBC One merged from its HD and SD copies (in both lists), ITV plain, Dave hidden-ish. */
    private fun lineup(): Xtream.Lineup {
        val l = Xtream.Lineup()
        l.at = 123L
        l.version = 2
        l.format = "m3u8"
        val fav = Xtream.Category().apply { id = Xtream.FAVORITES; name = "Favorites" }
        val all = Xtream.Category().apply { id = ""; name = "All channels" }
        val uk = Xtream.Category().apply { id = "7"; name = "UK" }
        val hd = ch(1, "UK: BBC One HD", "7").apply { quality = 3; hevc = true; badge = 2 }
        val sd = ch(2, "UK: BBC One SD", "7").apply { quality = 1; catchupMode = "shift"; catchupSource = "x"; archive = 7 }
        val lead = ch(1, "UK: BBC One", "7").apply { sources = listOf(hd, sd); group = "uk:bbc one"; providerLogo = "p" }
        val itv = ch(3, "ITV", "7").apply { url = "http://s/3"; smart = false; name = null }
        all.channels.addAll(listOf(lead, itv))
        uk.channels.addAll(listOf(lead, itv))
        l.categories.addAll(listOf(fav, all, uk))
        l.byId[1] = lead
        l.byId[2] = lead
        l.byId[3] = itv
        return l
    }

    private fun roundTrip(l: Xtream.Lineup, key: String, askKey: String = key): Xtream.Lineup? {
        val out = ByteArrayOutputStream()
        LiveLineupFile.write(out, key, l)
        return LiveLineupFile.read(ByteArrayInputStream(out.toByteArray()), askKey)
    }

    private fun same(a: Xtream.Channel, b: Xtream.Channel) {
        assertEquals(a.id, b.id); assertEquals(a.num, b.num); assertEquals(a.archive, b.archive)
        assertEquals(a.catchupMode, b.catchupMode); assertEquals(a.catchupSource, b.catchupSource)
        assertEquals(a.name, b.name); assertEquals(a.logo, b.logo); assertEquals(a.epg, b.epg); assertEquals(a.category, b.category)
        assertEquals(a.providerLogo, b.providerLogo); assertEquals(a.key, b.key); assertEquals(a.quality, b.quality)
        assertEquals(a.hevc, b.hevc); assertEquals(a.badge, b.badge); assertEquals(a.group, b.group); assertEquals(a.url, b.url)
        assertEquals(a.smart, b.smart); assertEquals(a.sources?.size, b.sources?.size)
        a.sources?.indices?.forEach { same(a.sources!![it], b.sources!![it]) }
    }

    private fun sameList(a: Xtream.Lineup, b: Xtream.Lineup) {
        assertEquals(a.at, b.at); assertEquals(a.version, b.version); assertEquals(a.format, b.format)
        assertEquals(a.categories.size, b.categories.size)
        for (i in a.categories.indices) {
            assertEquals(a.categories[i].id, b.categories[i].id)
            assertEquals(a.categories[i].name, b.categories[i].name)
            assertEquals(a.categories[i].channels.size, b.categories[i].channels.size)
            for (k in a.categories[i].channels.indices) same(a.categories[i].channels[k], b.categories[i].channels[k])
        }
        assertEquals(a.byId.keys, b.byId.keys)
        for (id in a.byId.keys) same(a.byId[id]!!, b.byId[id]!!)
    }

    @Test fun `the list comes back as it was kept`() {
        val l = lineup()
        sameList(l, roundTrip(l, "k")!!)
    }

    @Test fun `a merged channel is one channel wherever it is listed`() {
        val back = roundTrip(lineup(), "k")!!
        assertSame(back.categories[1].channels[0], back.categories[2].channels[0])
        assertSame(back.byId[1], back.byId[2])
        assertSame(back.byId[1], back.categories[1].channels[0])
    }

    @Test fun `another key reads nothing`() {
        assertNull(roundTrip(lineup(), "old key", "new key"))
    }

    @Test fun `a copy is the same list made of other channels`() {
        val l = lineup()
        val c = Xtream.copyOf(l)
        sameList(l, c)
        assertNotSame(l.byId[1], c.byId[1])
        assertNotSame(l.byId[1]!!.sources!![0], c.byId[1]!!.sources!![0])
        assertSame(c.byId[1], c.categories[1].channels[0])
        assertSame(c.byId[2], c.categories[2].channels[0])
        // Changing the copy (as Live TV's edits and logos do) leaves the kept list alone.
        c.byId[1]!!.logo = "changed"
        c.categories[2].channels.clear()
        assertEquals("http://l/1.png", l.byId[1]!!.logo)
        assertEquals(2, l.categories[2].channels.size)
    }

    @Test fun `favorites go into a copy in their order, a merged one once`() {
        val c = Xtream.copyOf(lineup())
        Xtream.addFavorites(c, listOf(ch(3, "ITV", "7"), ch(2, "UK: BBC One SD", "7"), ch(1, "UK: BBC One HD", "7"), ch(99, "Gone", "7")))
        val favs = c.categories[0].channels
        assertEquals(listOf(3, 1), favs.map { it.id })
        assertSame(c.byId[1], favs[1])
    }

    @Test fun `a prepared list keeps its countries, hidden channels and every channel`() {
        val l = lineup()
        val hidden = ch(4, "Dave", "7")
        l.everyone = mutableListOf(l.byId[1]!!, l.byId[3]!!, hidden)
        l.away = setOf(4)
        l.countries = mutableMapOf("7" to "UK")
        val back = roundTrip(l, "k")!!
        assertEquals(listOf(1, 3, 4), back.every().map { it.id })
        assertSame(back.byId[1], back.every()[0])
        assertEquals(setOf(4), back.away)
        assertEquals(mapOf("7" to "UK"), back.countries)
        assertEquals(LiveLineupFile.print(l), LiveLineupFile.print(back))
    }

    @Test fun `the print is the same for the same list and changes with what shows`() {
        val l = lineup()
        assertEquals(LiveLineupFile.print(l), LiveLineupFile.print(Xtream.copyOf(l)))
        val logo = Xtream.copyOf(l).also { it.byId[3]!!.logo = "http://other.png" }
        assertNotEquals(LiveLineupFile.print(l), LiveLineupFile.print(logo))
        val order = Xtream.copyOf(l).also { it.categories[2].channels.reverse() }
        assertNotEquals(LiveLineupFile.print(l), LiveLineupFile.print(order))
        val renamed = Xtream.copyOf(l).also { it.categories[2].name = "Britain" }
        assertNotEquals(LiveLineupFile.print(l), LiveLineupFile.print(renamed))
    }

    @Test fun `the key changes with what the merged list depends on`() {
        val base = Xtream.lineupKey(5L, "ts", setOf("uk:bbc one"), "en")
        assertEquals(base, Xtream.lineupKey(5L, "ts", setOf("uk:bbc one"), "en"))
        assertNotEquals(base, Xtream.lineupKey(6L, "ts", setOf("uk:bbc one"), "en"))
        assertNotEquals(base, Xtream.lineupKey(5L, "m3u8", setOf("uk:bbc one"), "en"))
        assertNotEquals(base, Xtream.lineupKey(5L, "ts", setOf("uk:bbc one", LiveMerge.TWINS), "en"))
        assertNotEquals(base, Xtream.lineupKey(5L, "ts", null, "en"))
        assertNotEquals(base, Xtream.lineupKey(5L, "ts", setOf("uk:bbc one"), "pt"))
        assertTrue(Xtream.lineupKey(5L, "ts", setOf("b", "a"), "en") == Xtream.lineupKey(5L, "ts", setOf("a", "b"), "en"))
    }
}
