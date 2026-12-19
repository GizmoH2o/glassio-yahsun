package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

/** Search's Catch-up row (LiveHome.catchupPicks): only what's over and still kept, the latest first, each show once. */
class LiveCatchupSearchTest {
    private val hour = 3600_000L
    private val now = 1_000 * hour

    private fun ch(id: Int, name: String, days: Int) = Xtream.Channel().apply { this.id = id; this.name = name; archive = days }
    private fun show(title: String, start: Long, end: Long) = Xtream.Program().apply { this.title = title; this.start = start; this.end = end }
    private fun hit(c: Xtream.Channel, p: Xtream.Program): Array<Any> = arrayOf(c, p)

    @Test fun `only shows that are over and still in the channel's catch-up`() {
        val keeps = ch(1, "BBC One", 7)
        val none = ch(2, "Dave", 0)
        val picks = LiveHome.catchupPicks(listOf(
            hit(keeps, show("Over", now - 3 * hour, now - 2 * hour)),
            hit(keeps, show("On now", now - hour, now + hour)),
            hit(keeps, show("Later", now + hour, now + 2 * hour)),
            hit(keeps, show("Too old", now - 8 * 24 * hour, now - 8 * 24 * hour + hour)),
            hit(none, show("No catch-up", now - 3 * hour, now - 2 * hour))), now, 10)
        assertEquals(listOf("Over"), picks.map { (it[1] as Xtream.Program).title })
    }

    @Test fun `the latest first, each show once across copies, max at most`() {
        val a = ch(1, "BBC One", 7)
        val copy = ch(9, "BBC One", 7)
        val b = ch(2, "ITV", 7)
        val picks = LiveHome.catchupPicks(listOf(
            hit(a, show("Old", now - 30 * hour, now - 29 * hour)),
            hit(a, show("News", now - 3 * hour, now - 2 * hour)),
            hit(copy, show("News", now - 3 * hour, now - 2 * hour)),
            hit(b, show("Recent", now - 2 * hour, now - hour)),
            hit(a, show("News", now - 3 * hour, now - 2 * hour))), now, 2)
        assertEquals(listOf("Recent", "News"), picks.map { (it[1] as Xtream.Program).title })
    }
}
