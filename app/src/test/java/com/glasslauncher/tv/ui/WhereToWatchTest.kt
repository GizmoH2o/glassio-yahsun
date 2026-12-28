package com.glasslauncher.tv.ui

import com.glasslauncher.tv.data.StreamLinks
import com.glasslauncher.tv.live.LiveHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** More info › Where to watch: which cards there are, and the showings by day. */
class WhereToWatchTest {
    private val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 27, 15, 0, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    private val h = 3600_000L
    private fun a(ch: Int, from: Long, long: Long = h) = LiveHome.Airing().apply { channel = ch; start = now + from; end = start + long; title = "T" }
    private fun keys(l: List<WhereCard>) = l.map { it.key }

    @Test fun `one card a channel, on now first, and the rest in all showings`() {
        val l = whereCards(listOf(a(1, -h / 2), a(1, 2 * h), a(2, 5 * h), a(2, 3 * h), a(2, 30 * h)), emptyList(), emptyList(), now, true)
        assertEquals(listOf("ch:1", "ch:2", "all"), keys(l))
        assertTrue(l[0] is WhereCard.Now)
        val later = l[1] as WhereCard.Later
        assertEquals(now + 3 * h, later.a.start)
        assertEquals(2, later.more)
        assertEquals(5, (l[2] as WhereCard.All).showings)
    }

    @Test fun `no all showings when every one has its card`() =
        assertEquals(listOf("ch:1", "ch:2"), keys(whereCards(listOf(a(1, -h / 2), a(2, h)), emptyList(), emptyList(), now, true)))

    @Test fun `a few later channels at most, then recordings and apps`() {
        val rec = LiveHome.Airing().apply { recording = "r" }
        val app = StreamLinks.Link("Fable", "x.y", "https://example.com")
        assertEquals(listOf("ch:1", "ch:2", "ch:3", "rec:r", "app:Fable", "all"),
            keys(whereCards((1..5).map { a(it, it * h) }, listOf(rec), listOf(app), now, true)))
    }

    @Test fun `what is over is gone, and nowhere offers to tell`() {
        assertEquals(listOf("tell"), keys(whereCards(listOf(a(1, -2 * h)), emptyList(), emptyList(), now, false)))
        assertEquals(emptyList<String>(), keys(whereCards(emptyList(), emptyList(), emptyList(), now, null)))
    }

    @Test fun `showings by day`() {
        val l = whereDays(listOf(a(1, 9 * h + 1), a(1, 4 * h), a(2, -h / 2), a(1, h), a(3, -3 * h)), now)
        assertEquals(listOf("On now", "Today", "Tonight", "Tomorrow"), l.map { it.first })
    }

    @Test fun `letters for a channel without a logo`() {
        assertEquals("HD", initials("Harbour Drama"))
        assertEquals("CI", initials("City"))
        assertEquals("C2", initials("C 24"))
        assertEquals("", initials(""))
    }

    @Test fun `the hint says what OK does`() {
        val x = a(1, h)
        assertTrue(whereHint(WhereCard.Later(x, 0), now).startsWith("OK for a reminder"))
        x.remind = true
        assertTrue(whereHint(WhereCard.Later(x, 0), now).startsWith("OK takes"))
        assertFalse(whereHint(WhereCard.Now(a(1, -h / 2)), now).contains("start over"))
    }
}
