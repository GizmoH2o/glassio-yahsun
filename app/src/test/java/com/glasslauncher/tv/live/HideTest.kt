package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

class HideTest {
    private fun ch(n: Int) = Xtream.Channel().apply { id = n }
    private fun group(name: String, vararg ids: Int) = Xtream.Category().apply { id = name; ids.forEach { channels.add(ch(it)) } }

    private val list = listOf(group("fav", 9), group("all", 1, 2, 3, 4, 9), group("sports", 1, 2), group("foreign", 2, 3, 4, 9))

    @Test fun onlyInAHiddenGroupThoughAllChannelsHasEverything() {
        assertEquals(setOf(3, 4, 9), LiveHide.away(list, { it == "foreign" }, setOf()))
    }

    @Test fun favoritesAndYourOwnGroupsAreShown() {
        assertEquals(setOf(3), LiveHide.away(list, { it == "foreign" }, setOf(9, 4)))
    }

    @Test fun outOfAllChannelsButStillFound() {
        val l = Xtream.Lineup().apply { categories.addAll(list); categories[1].channels.forEach { byId[it.id] = it } }
        LiveHide.apply(l, setOf(3, 4))
        assertEquals(listOf(1, 2, 9), l.all().map { it.id })
        assertEquals(listOf(1, 2, 3, 4, 9), l.every().map { it.id })
        assertEquals(3, l.find(3)!!.id)
        assertEquals(listOf(2, 3, 4, 9), l.categories[3].channels.map { it.id })       // its category, for when it's shown again
    }

    @Test fun nothingHidden() {
        assertEquals(setOf<Int>(), LiveHide.away(list, { false }, setOf()))
    }

    private fun lineup(): Xtream.Lineup = Xtream.Lineup().apply {
        val by = HashMap<Int, Xtream.Channel>()
        fun of(name: String, vararg ids: Int) = categories.add(Xtream.Category().apply { id = name; ids.forEach { n -> channels.add(by.getOrPut(n) { ch(n) }) } })
        of("fav", 9); of("all", 1, 2, 3, 4, 9); of("sports", 1, 2); of("news", 9); of("empty")
        byId.putAll(by)
    }

    @Test fun oneChannelOutOfEverythingButStillFound() {
        val l = lineup()
        LiveHide.out(l, setOf(9))
        assertEquals(listOf("fav", "all", "sports", "empty"), l.categories.map { it.id })     // the category it was alone in goes; Favorites and an empty one of the provider's stay
        assertEquals(listOf<Int>(), l.categories[0].channels.map { it.id })
        assertEquals(listOf(1, 2, 3, 4), l.all().map { it.id })
        assertEquals(listOf(1, 2, 3, 4, 9), l.every().map { it.id })
        assertEquals(setOf(9), l.away)
        assertEquals(9, l.find(9)!!.id)
    }

    @Test fun besideAHiddenCategory() {
        val l = lineup()
        LiveHide.apply(l, setOf(3))
        LiveHide.out(l, setOf(1))
        assertEquals(listOf(2, 4, 9), l.all().map { it.id })
        assertEquals(listOf(1, 2, 3, 4, 9), l.every().map { it.id })
        assertEquals(setOf(1, 3), l.away)
    }

    @Test fun aMergedChannelGoesByItsOwnId() {
        val l = lineup()
        l.byId[11] = l.find(1)!!      // 11: a source of 1
        assertEquals(setOf(1, 11), LiveHide.own(l, setOf(1, 11)))
        assertEquals(setOf<Int>(), LiveHide.own(l, setOf(11)))        // only the source was hidden, when it stood by itself
        assertEquals(setOf(77), LiveHide.own(l, setOf(77)))       // not in the list now
    }

    @Test fun keptWithItsSourcesAndName() {
        val one = LiveOptions.hiddenOne("12,13\tUSA Network\tUS")!!
        assertEquals(listOf(12, 13), one.ids)
        assertEquals("USA Network\tUS", one.name)
        assertEquals(null, LiveOptions.hiddenOne("x\tNo id"))
    }
}
