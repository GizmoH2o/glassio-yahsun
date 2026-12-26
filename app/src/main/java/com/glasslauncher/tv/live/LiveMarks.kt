package com.glasslauncher.tv.live

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * NEW and LIVE for the programmes whose listing doesn't mark them, from what the rest of the guide says. Only on firm
 * evidence: a badge that's sometimes wrong is worse than one that's missing. Big guides mark a show on one channel and
 * not on the next, so a mark carries to the same show on elsewhere; the words in a title don't count ("Morning Live",
 * and an unmarked match is most often a replay). Pure.
 */
internal object LiveMarks {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    /** Two listings this close are the same showing. */
    private const val SAME_TIME = 15 * MINUTE
    /** A new episode on again within this is the other coast's first showing, not a repeat. */
    private const val SAME_NIGHT = 12 * HOUR
    /** A programme in the small hours still belongs to the evening before: tonight's show, on after midnight. */
    private const val NIGHT = 5 * HOUR

    /** Live happens once: the same title at the same time, on another channel. */
    @JvmStatic
    fun sameLiveShow(startA: Long, startB: Long): Boolean = abs(startA - startB) <= SAME_TIME

    /**
     * New on another channel: the same episode the same night, or, with one of them not saying which episode, the same
     * time. `episodeA` and `episodeB` are from [episodeId].
     */
    @JvmStatic
    fun sameNewShow(startA: Long, episodeA: Int, startB: Long, episodeB: Int): Boolean {
        val apart = abs(startA - startB)
        if (episodeA != 0 && episodeB != 0) return episodeA == episodeB && apart <= SAME_NIGHT
        return apart <= SAME_TIME
    }

    /** Whether [sameNewShow] could say yes, before knowing the episodes. */
    @JvmStatic
    fun maybeSameNewShow(startA: Long, startB: Long): Boolean = abs(startA - startB) <= SAME_NIGHT

    /** Which episode a listing is, to compare (0: it doesn't say): its sub-title, or the description's short first line. */
    @JvmStatic
    fun episodeId(sub: String?, about: String?): Int {
        var line = if (sub == null) "" else sub.jtrim()
        if (line.isEmpty() && about != null) {
            val nl = about.indexOf('\n')
            if (nl > 0 && nl <= 90) line = about.substring(0, nl).jtrim()
        }
        return if (line.isEmpty()) 0 else Xtream.fold(line).hashCode()
    }

    /** "20261104", "2026-11-04 20:00:00" or "20261104200000 +0000" as yyyyMMdd; "" when it isn't a whole date ("2026"). */
    @JvmStatic
    fun dayOf(raw: String?): String {
        if (raw == null) return ""
        val d = StringBuilder(8)
        var i = 0
        while (i < raw.length && d.length < 8) {
            val ch = raw[i]
            if (ch >= '0' && ch <= '9') d.append(ch)
            else if (ch != '-' && ch != '/' && ch != '.') break
            i++
        }
        if (d.length < 8) return ""
        val month = Integer.parseInt(d.substring(4, 6))
        val day = Integer.parseInt(d.substring(6, 8))
        return if (month >= 1 && month <= 12 && day >= 1 && day <= 31) d.toString() else ""
    }

    /** First shown the day it's on (or the evening before, for one after midnight). */
    @JvmStatic
    fun firstShownNow(firstDay: String?, start: Long, zone: TimeZone): Boolean {
        if (firstDay == null || firstDay.isEmpty()) return false
        return firstDay == day(start, zone) || firstDay == day(start - NIGHT, zone)
    }

    /** First shown on a day before this showing's: a repeat, whatever else it says. */
    @JvmStatic
    fun firstShownBefore(firstDay: String?, start: Long, zone: TimeZone): Boolean {
        return firstDay != null && !firstDay.isEmpty() && !firstShownNow(firstDay, start, zone)
            && firstDay.compareTo(day(start, zone)) < 0
    }

    private fun day(ms: Long, zone: TimeZone): String {
        val c = Calendar.getInstance(zone, Locale.ROOT)
        c.timeInMillis = ms
        return String.format(Locale.ROOT, "%04d%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }
}
