package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** NEW and LIVE carried between a title's listings, matched as the guide is read. */
class GuideMarksTest {
    private val hour = 3_600_000L
    private class Row(val show: String, val start: Long, val episode: Int, val repeat: Boolean, val fresh: Boolean, val live: Boolean)

    private fun carried(rows: List<Row>): List<String> {
        val g = GuideMarks()
        rows.forEachIndexed { i, r ->
            if (r.fresh || r.live) g.mark(GuideMarks.title(r.show), r.start, r.live, r.episode)
            g.add(i + 1L, GuideMarks.title(r.show), r.start, r.repeat, r.fresh, r.live)
        }
        return g.carry { ids -> IntArray(ids.size) { rows[ids[it].toInt() - 1].episode } }.map { "${it.row} ${it.live}" }
    }

    /** Title by title over all the rows, as the database was asked. */
    private fun before(rows: List<Row>): List<String> {
        val out = ArrayList<Pair<Int, Boolean>>()
        for ((show, marks) in rows.filter { it.fresh || it.live }.groupBy { it.show }) {
            if (show.isEmpty()) continue
            rows.forEachIndexed { i, r ->
                if (r.show != show || r.repeat || r.live) return@forEachIndexed
                var asLive = false
                var asNew = false
                for (m in marks) {
                    if (m.live && LiveMarks.sameLiveShow(m.start, r.start)) asLive = true
                    else if (!m.live && LiveMarks.sameNewShow(m.start, m.episode, r.start, r.episode)) asNew = true
                }
                if (asLive) out.add(Pair(i + 1, true)) else if (asNew && !r.fresh) out.add(Pair(i + 1, false))
            }
        }
        return out.sortedBy { it.first }.map { "${it.first} ${it.second}" }
    }

    @Test
    fun theSameAsAskingTitleByTitle() {
        val r = Random(11)
        var some = 0
        repeat(300) {
            val rows = List(r.nextInt(200)) {
                val kind = r.nextInt(10)
                Row(arrayOf("", "news", "the office", "chelsea v arsenal")[r.nextInt(4)], r.nextInt(300) * 5 * 60_000L, r.nextInt(4),
                    kind == 0, kind == 1, kind == 2)
            }
            val want = before(rows)
            some += want.size
            assertEquals(want, carried(rows))
        }
        assertTrue(some > 1000)
    }

    @Test
    fun aLongGuideKeepsEveryRow() {
        val g = GuideMarks()
        for (i in 1..20_000L) g.add(i, GuideMarks.title("show ${i % 100}"), i * hour, false, false, false)
        assertEquals(listOf(107L, 207L), g.between(GuideMarks.title("show 7"), 107 * hour, 207 * hour))
        assertEquals(listOf(20_000L), g.between(GuideMarks.title("show 0"), 20_000 * hour, 20_000 * hour))
    }
}
