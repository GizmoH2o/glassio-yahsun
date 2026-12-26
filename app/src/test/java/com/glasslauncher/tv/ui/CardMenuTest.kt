package com.glasslauncher.tv.ui

import com.glasslauncher.tv.ui.CardMenu.From
import org.junit.Assert.assertEquals
import org.junit.Test

/** The hold-OK menu every card has: its order, and the lines that take a title out of a list. */
class CardMenuTest {
    private fun order(vararg l: String) = CardMenu.order(l.map { it to Unit }).map { it.first }

    @Test fun `what removes goes last, the rest stays as it came`() =
        assertEquals(listOf("Open", "Open in Nuvio", "Add to a collection", "Remove from My List", "Remove from Friday films"),
            order("Open", "Remove from My List", "Open in Nuvio", "Remove from Friday films", "Add to a collection"))

    @Test fun `the line selected as the menu opens never removes`() =
        assertEquals("Watch", order("Remove from Continue Watching", "Watch").first())

    @Test fun `one line stays`() = assertEquals(listOf("Remove from Home"), order("Remove from Home"))

    @Test fun `a line for each list it is in`() =
        assertEquals(listOf(From.MINE, From.NUVIO, From.SIMKL), CardMenu.leave(setOf(From.SIMKL, From.MINE, From.NUVIO), false))

    @Test fun `lists in sync are left together`() {
        assertEquals(listOf(From.MINE), CardMenu.leave(setOf(From.MINE, From.NUVIO, From.TRAKT, From.SIMKL), true))
        assertEquals(listOf(From.MINE), CardMenu.leave(setOf(From.TRAKT), true))
    }

    @Test fun `Stremio and Jellyfin aren't in the sync`() {
        assertEquals(listOf(From.MINE, From.STREMIO), CardMenu.leave(setOf(From.NUVIO, From.STREMIO), true))
        assertEquals(listOf(From.JELLYFIN), CardMenu.leave(setOf(From.JELLYFIN), true))
    }

    @Test fun `saved here alone, or only where the plus saves too, it leaves My List`() {
        assertEquals(true, CardMenu.everywhere(setOf(From.MINE), emptySet(), false))
        assertEquals(true, CardMenu.everywhere(setOf(From.MINE, From.NUVIO, From.SIMKL), setOf(From.NUVIO, From.SIMKL), false))
        assertEquals(true, CardMenu.everywhere(setOf(From.MINE, From.TRAKT), emptySet(), true))
    }

    @Test fun `in another list too, it only leaves Saved`() {
        assertEquals(false, CardMenu.everywhere(setOf(From.MINE, From.NUVIO), emptySet(), false))
        assertEquals(false, CardMenu.everywhere(setOf(From.MINE, From.NUVIO, From.JELLYFIN), setOf(From.NUVIO), false))
        assertEquals(true, destructiveChoice("Remove from this TV"))
    }

    @Test fun `several lists the plus saves to can be left with one line, one list by its own`() {
        assertEquals(listOf(From.MINE, From.NUVIO, From.SIMKL), CardMenu.leave(setOf(From.NUVIO, From.SIMKL), false, together = true))
        assertEquals(listOf(From.NUVIO, From.SIMKL), CardMenu.leave(setOf(From.NUVIO, From.SIMKL), false))
        assertEquals(listOf(From.NUVIO), CardMenu.leave(setOf(From.NUVIO), false, together = true))
    }

    @Test fun `in none of them, nothing to leave`() = assertEquals(emptyList<From>(), CardMenu.leave(emptySet(), true))

    @Test fun `every one of those lines reads red`() = From.entries.forEach { assertEquals(it.words, true, destructiveChoice(it.words)) }
}
