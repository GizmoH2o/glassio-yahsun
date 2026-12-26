package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the TV keeps itself of My List: only what neither Nuvio nor Stremio shows. */
class LibraryKeptTest {
    private fun title(id: String, type: String = "movie") = HeroItem("$type:$id", id, type, id, "", "", "", "", "", "", emptyList(), "")

    @Test fun `a title an account has isn't kept twice, one it hasn't stays`() =
        assertEquals(listOf(title("tt2")), Library.notHeld(listOf(title("tt1"), title("tt2")), listOf(title("tt1", "series"), title("tt9"))))

    @Test fun `an account that shows nothing takes nothing off the TV`() {
        val kept = listOf(title("tt1"), title(""))
        assertEquals(kept, Library.notHeld(kept, emptyList()))
        assertEquals(kept, Library.notHeld(kept, listOf(title(""))))
    }

    @Test fun `in My List by its id, whatever the account calls its kind`() {
        val names = Library.names(listOf(title("tt1", "series"), title("")))
        assertEquals(true, Library.among(names, title("tt1")))
        assertEquals(false, Library.among(names, title("tt2")))
    }

    @Test fun `leaving the TV's list by itself takes a title out of no account`() {
        val tv = Sync.Side(setOf("tt1"), emptySet(), own = false)
        val nuvio = Sync.Side(emptySet(), setOf("tt1"), own = true)
        assertEquals(listOf(emptySet<String>(), emptySet()), Sync.plan(listOf(tv, nuvio), emptySet()).remove)
    }

    @Test fun `a title an account couldn't let go of is back in its place, once`() {
        val was = listOf(title("tt1"), title("tt2"), title("tt3"))
        assertEquals(was, Library.putBackIn(listOf(title("tt1"), title("tt3")), was, title("tt2", "series")))
        assertEquals(was, Library.putBackIn(was, was, title("tt2")))
        assertEquals(emptyList<HeroItem>(), Library.putBackIn(emptyList(), was, title("tt9")))
        assertEquals(listOf(title("tt3")), Library.putBackIn(emptyList(), was, title("tt3")))
    }
}
