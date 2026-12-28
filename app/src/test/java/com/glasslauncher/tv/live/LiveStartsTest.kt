package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What just started on your channels: which shows are told of, when, and only once. */
class LiveStartsTest {
    private val at = 1_800_000_000_000L
    private val min = 60_000L

    private fun show(title: String, start: Long = at, live: Boolean = false) = Xtream.Program().also {
        it.title = title; it.start = start; it.end = start + 120 * min; it.live = live
    }

    private fun on(id: Int, p: Xtream.Program, match: Boolean) = LiveStarts.Start(Xtream.Channel().also { it.id = id }, p, match)

    @Test fun liveMatchesAndFirstEpisodesOnly() {
        assertEquals(true, LiveStarts.kind(show("Arsenal v Chelsea", live = true), false))
        assertNull("a replay", LiveStarts.kind(show("Arsenal v Chelsea"), true))
        assertNull("live, but no match", LiveStarts.kind(show("The World Tonight", live = true), false))
        assertEquals(false, LiveStarts.kind(show("Harbour Lights"), true))
        assertNull("a repeat of it", LiveStarts.kind(show("Harbour Lights").also { it.repeat = true }, true))
        assertNull("a guess", LiveStarts.kind(show("Harbour Lights").also { it.doubt = true }, true))
        assertNull(LiveStarts.kind(show("Harbour Lights"), false))
    }

    @Test fun justStartedAndNotToldBefore() {
        val all = listOf(on(1, show("Harbour Lights"), false), on(2, show("Arsenal v Chelsea", live = true), true),
            on(3, show("Arsenal v Chelsea", live = true), true), on(4, show("Later", at + 10 * min), false), on(5, show("Old", at - 6 * min), false))
        val now = at + min
        assertEquals("the match first, one channel of it", listOf(2, 1), LiveStarts.pick(all, now, emptySet(), true, true).map { it.ch.id })
        assertEquals(listOf(2), LiveStarts.pick(all, now, emptySet(), true, false).map { it.ch.id })
        assertEquals(listOf(1), LiveStarts.pick(all, now, setOf(all[1].key), true, true).map { it.ch.id })
        assertEquals("before it starts", 0, LiveStarts.pick(all, at - 1, emptySet(), true, true).count { it.ch.id == 2 })
    }

    @Test fun theToldAreForgottenAfterADay() {
        val day = 24 * 60 * min
        assertEquals(setOf("a|${at - min}"), LiveStarts.fresh(listOf("a|${at - min}", "b|${at - day - 1}", "", "junk"), at))
    }
}
