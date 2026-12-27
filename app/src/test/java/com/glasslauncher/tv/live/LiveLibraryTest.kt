package com.glasslauncher.tv.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** The Recordings page: episodes together, when, how much more fits, and where each was left. */
class LiveLibraryTest {
    private val hour = 3600_000L

    private fun rec(id: String, title: String, start: Long, size: Long = 0, long: Long = hour) = LiveRecordings.Rec().apply {
        this.id = id; this.title = title; this.start = start; end = start + long; this.size = size; state = LiveRecordings.DONE
    }

    private fun ids(all: List<List<LiveRecordings.Rec>>) = all.map { s -> s.map { it.id } }

    @Test fun `a show's episodes are one row, the newest first`() {
        val all = listOf(rec("a", "The Snow Line", 10), rec("b", "Dry Season", 20), rec("c", "the snow line", 30))
        assertEquals(listOf(listOf("c", "a"), listOf("b")), ids(LiveLibrary.shows(all)))
    }

    @Test fun `recordings without a title stay apart`() {
        assertEquals(listOf(listOf("b"), listOf("a")), ids(LiveLibrary.shows(listOf(rec("a", "", 1), rec("b", "", 2)))))
    }

    @Test fun `today, this week, earlier go by the calendar`() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 18, 1, 0, 0) }.timeInMillis
        assertEquals(LiveLibrary.TODAY, LiveLibrary.age(now - hour / 2, now))
        assertEquals(LiveLibrary.WEEK, LiveLibrary.age(now - 2 * hour, now))        // last night
        assertEquals(LiveLibrary.WEEK, LiveLibrary.age(now - 6 * 24 * hour, now))
        assertEquals(LiveLibrary.EARLIER, LiveLibrary.age(now - 7 * 24 * hour, now))
    }

    @Test fun `room is reckoned from the recordings there are`() {
        assertEquals(3_600_000_000L, LiveLibrary.perHour(emptyList()))
        assertEquals(2_000_000_000L, LiveLibrary.perHour(listOf(rec("a", "x", 0, 1_000_000_000L, hour / 2), rec("b", "y", 0, 3_000_000_000L, hour * 3 / 2))))
        assertEquals(3_600_000_000L, LiveLibrary.perHour(listOf(rec("a", "x", 0, 1_000L))))      // too little to say
    }

    @Test fun `the episode is the first short line`() {
        assertEquals("S01 E06 The Thaw", LiveLibrary.episodeLine("S01 E06 The Thaw\nA road crew finds a car."))
        assertEquals("", LiveLibrary.episodeLine("A road crew finds a car."))
        assertEquals("", LiveLibrary.episodeLine("x".repeat(91) + "\nmore"))
    }

    @Test fun `headings push the rows under them down`() {
        assertArrayEquals(floatArrayOf(5f, 15f, 30f, 40f), LiveLibrary.tops(listOf(true, false, true), 10f, 5f), 0f)
        assertArrayEquals(floatArrayOf(0f), LiveLibrary.tops(emptyList(), 10f, 5f), 0f)
    }

    @Test fun `a recording goes on from where it was left`() {
        val p = LiveRecordingPlaces.after(null, 20 * 60_000L, hour)!!
        assertFalse(p.watched())
        assertEquals(20 * 60_000L, LiveRecordingPlaces.start(p))
        assertEquals(40 * 60_000L, p.left())
    }

    @Test fun `near its end it's watched, and starts over`() {
        val p = LiveRecordingPlaces.after(null, 58 * 60_000L, hour)!!
        assertTrue(p.watched())
        assertEquals(0L, LiveRecordingPlaces.start(p))
        assertTrue(LiveRecordingPlaces.after(null, Long.MAX_VALUE / 2, hour)!!.watched())
    }

    @Test fun `a look under a minute changes nothing`() {
        assertNull(LiveRecordingPlaces.after(null, 30_000, hour))
        val before = LiveRecordingPlaces.Place(20 * 60_000L, hour)
        assertSame(before, LiveRecordingPlaces.after(before, 30_000, hour))
        assertSame(before, LiveRecordingPlaces.after(before, 30 * 60_000L, 0))
    }

    @Test fun `a place is kept as text, and nonsense is none`() {
        val p = LiveRecordingPlaces.parse(LiveRecordingPlaces.text(LiveRecordingPlaces.Place(90_000, hour)))!!
        assertEquals(90_000L, p.at)
        assertEquals(hour, p.length)
        for (s in listOf(null, "", "5", "a/b", "5/0", "-1/10")) assertNull(LiveRecordingPlaces.parse(s))
    }

    @Test
    fun aNextShowingIsOneThatHasNotStartedAndDoesNotClashAgain() {
        val busy = listOf(longArrayOf(100, 200))
        assertFalse(LiveLibrary.free(40, 90, 50, busy))      // on already
        assertFalse(LiveLibrary.free(150, 250, 50, busy))
        assertFalse(LiveLibrary.free(60, 300, 50, busy))
        assertTrue(LiveLibrary.free(60, 100, 50, busy))      // ends as the other starts
        assertTrue(LiveLibrary.free(200, 300, 50, busy))
        assertTrue(LiveLibrary.free(60, 300, 50, emptyList()))
    }
}
