package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Xtream.Lineup.still: what another thread walks stays as it was while the screen changes its own list. */
class LineupStillTest {

    private fun channel(i: Int) = Xtream.Channel().apply { id = i; name = "Channel $i" }

    private fun category(key: String, vararg chs: Xtream.Channel) = Xtream.Category().apply { id = key; name = key; channels.addAll(chs) }

    private fun lineup() = Xtream.Lineup().apply {
        val a = channel(1)
        val b = channel(2)
        categories.add(category("fav", a))
        categories.add(category("all", a, b))
        categories.add(category("news", b))
        for (ch in listOf(a, b)) byId[ch.id] = ch
        away = setOf(9)
        everyone = arrayListOf(a, b)
    }

    @Test fun `the screen's changes don't reach a walk under way`() {
        val shown = lineup()
        val still = shown.still()
        val seen = ArrayList<String>()
        for (cg in still.categories) {
            for (ch in cg.channels) {
                seen.add(cg.id + ch.id)
                // What Live TV does as it shows a list: its own rows, a favorite, the categories filtered.
                shown.categories.add(category("history"))
                shown.categories[0].channels.clear()
                shown.categories[1].channels.add(channel(3))
                shown.everyone!!.clear()
                shown.byId[3] = channel(3)
            }
        }
        assertEquals(listOf("fav1", "all1", "all2", "news2"), seen)
        assertEquals(2, still.all().size)
        assertEquals(2, still.every().size)
        assertEquals(null, still.find(3))
    }

    @Test fun `it holds the same channels and what's known about the list`() {
        val shown = lineup()
        shown.countries = hashMapOf("news" to "US")
        val still = shown.still()
        assertSame(shown.find(2), still.find(2))
        assertSame(shown.all()[0], still.all()[0])
        assertEquals(setOf(9), still.away)
        assertEquals("US", still.countries!!["news"])
        assertEquals(shown.format, still.format)
    }
}
