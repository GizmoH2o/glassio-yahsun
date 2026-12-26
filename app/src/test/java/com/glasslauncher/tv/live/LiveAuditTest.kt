package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** What the check of all of Live TV's code found (December 2026). */
class LiveAuditTest {
    private fun at(year: Int, month: Int, day: Int, hour: Int): Long = Calendar.getInstance().apply {
        clear()
        set(year, month, day, hour, 30)
    }.timeInMillis

    @Test fun `New Year's Day is tomorrow on New Year's Eve`() {
        for (year in 2025..2028) {
            val eve = at(year, Calendar.DECEMBER, 31, 22)
            assertEquals("Tomorrow", LiveHome.day(at(year + 1, Calendar.JANUARY, 1, 1), eve))
            assertEquals("Tomorrow", LiveHome.day(at(year + 1, Calendar.JANUARY, 1, 23), eve))
            assertEquals("Today", LiveHome.day(at(year, Calendar.DECEMBER, 31, 0), eve))
            assertFalse(LiveHome.day(at(year + 1, Calendar.JANUARY, 2, 1), eve) in setOf("Today", "Tomorrow"))
        }
    }

    @Test fun `saves land in the order they were asked`() {
        val done = Collections.synchronizedList(ArrayList<Int>())
        for (i in 0 until 200) LiveSave.run {
            if (i % 50 == 0) Thread.sleep(5)
            done.add(i)
        }
        LiveSave.flush()
        assertEquals((0 until 200).toList(), done.toList())
    }

    @Test fun `a save that fails doesn't stop the next`() {
        val ran = AtomicBoolean()
        LiveSave.run { throw IllegalStateException("test") }
        LiveSave.run { ran.set(true) }
        LiveSave.flush()
        assertTrue(ran.get())
    }

    @Test fun `work asked of a screen that has closed is let go`() {
        val io = LiveSave.worker()
        val ran = AtomicBoolean()
        io.shutdownNow()
        io.execute { ran.set(true) }       // threw, and took the app with it
        assertTrue(io.awaitTermination(1, TimeUnit.SECONDS))
        assertFalse(ran.get())
    }
}
