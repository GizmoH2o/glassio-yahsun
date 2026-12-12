package com.glasslauncher.tv.live

import java.util.Calendar
import java.util.TimeZone

/**
 * The Today page's day (Home › Today: your matches, new episodes, finished recordings and what's set, with the weather):
 * what's left of today, what counts in it, the recordings since yesterday, the morning it may open by itself in. Pure.
 */
object LiveToday {
    /** Since yesterday: a recording finished this long ago or less. */
    const val RECENT_MS = 24 * 3600_000L
    /** The morning: from 5 to noon. */
    const val MORNING_FROM = 5
    const val MORNING_TO = 12

    /** {now, the coming midnight}. */
    @JvmStatic
    fun day(now: Long, tz: TimeZone): LongArray {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        c.add(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return longArrayOf(now, c.timeInMillis)
    }

    /** Whether something from `start` to `end` is today's: on now, or starting before midnight. */
    @JvmStatic
    fun within(start: Long, end: Long, day: LongArray): Boolean = end > day[0] && start < day[1]

    /** Whether a recording that ended at `end` finished since yesterday. */
    @JvmStatic
    fun recent(end: Long, now: Long): Boolean = end <= now && now - end <= RECENT_MS

    @JvmStatic
    fun morning(now: Long, tz: TimeZone): Boolean {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        val h = c.get(Calendar.HOUR_OF_DAY)
        return h >= MORNING_FROM && h < MORNING_TO
    }

    /** The day as yyyymmdd. */
    @JvmStatic
    fun dayKey(now: Long, tz: TimeZone): Int {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        return c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }

    /** Whether Today opens by itself now: in the morning, not yet today (`lastDay`, the day it last did). */
    @JvmStatic
    fun opensItself(now: Long, tz: TimeZone, lastDay: Int): Boolean = morning(now, tz) && dayKey(now, tz) != lastDay

    /** The card's line, as its parts: "2 matches", "1 new episode", "1 recording", "3 set for today"; none for nothing. */
    @JvmStatic
    fun counts(matches: Int, episodes: Int, recordings: Int, set: Int): MutableList<String> {
        val out = ArrayList<String>()
        if (matches > 0) out.add(matches.toString() + if (matches == 1) " match" else " matches")
        if (episodes > 0) out.add(episodes.toString() + if (episodes == 1) " new episode" else " new episodes")
        if (recordings > 0) out.add(recordings.toString() + if (recordings == 1) " recording" else " recordings")
        if (set > 0) out.add("$set set for today")
        return out
    }
}
