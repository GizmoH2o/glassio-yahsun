package com.glasslauncher.tv.live

import android.content.Context
import java.util.Collections
import java.util.LinkedHashMap
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.min

/**
 * A listing's tags checked against what really happened: a match against its kick-off (LiveMatchCards' boards), an
 * episode against the day it first aired (LiveAirDates). The guide's own marks are the provider's word, often wrong or
 * missing. What's known comes in little by little, so a listing is settled again when more is ([settle], cheap when
 * nothing changed). Where the two disagree and neither is sure, no tag shows.
 */
internal object LiveFacts {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    enum class Kick { NONE, LIVE, AGAIN }
    enum class Aired { NONE, NEW, REPEAT, DOUBT }

    @Volatile private var app: Context? = null
    @Volatile private var kicks = true
    @Volatile private var dates = true
    private val turn = AtomicInteger(1)

    /** Something's known that wasn't, or a setting changed: listings are settled again as they're next read or drawn. */
    @JvmStatic
    fun changed() {
        turn.incrementAndGet()
        synchronized(KICKS) { KICKS.clear() }
    }

    @JvmStatic
    fun use(c: Context) {
        val k = LiveOptions.kickTags(c)
        val d = LiveOptions.dateTags(c)
        if (app != null && k == kicks && d == dates) return
        kicks = k
        dates = d
        app = c.applicationContext
        changed()
    }

    private fun version(): Int = turn.get() + LiveTmdb.changes()

    // MARK: - Pure

    /**
     * A listing of a match from `start` to `end`, by the times its two teams kick off (`offs`): LIVE when one is within
     * it, AGAIN when it starts hours after one and none is near. In between (extra time, a late start) it's not said.
     */
    @JvmStatic
    fun kick(start: Long, end: Long, offs: LongArray): Kick {
        var again = false
        var near = false
        for (k in offs) {
            if (k >= start - 15 * MINUTE && k <= min(start + 3 * HOUR, end - 30 * MINUTE)) return Kick.LIVE
            if (abs(start - k) <= 4 * HOUR) near = true
            else if (start - k in 4 * HOUR..72 * HOUR) again = true
        }
        return if (again && !near) Kick.AGAIN else Kick.NONE
    }

    /**
     * An episode first aired on `day` (yyyymmdd), listed at `start`. `home`: the channel's country is the show's own;
     * abroad an old date says little, the show may be new there. `fresh`: the guide calls it NEW.
     */
    @JvmStatic
    fun aired(day: Int, start: Long, zone: TimeZone, home: Boolean, fresh: Boolean): Aired {
        if (day <= 0) return Aired.NONE
        if (LiveMarks.firstShownNow(day.toString(), start, zone)) return Aired.NEW
        val gap = (start - noon(day)) / (24 * HOUR)
        if (gap <= 2) return Aired.NONE       // the day after, another zone's day, or not out yet
        val old = gap > 365
        return if (home) { if (old || !fresh) Aired.REPEAT else Aired.DOUBT } else if (old && !fresh) Aired.REPEAT else Aired.NONE
    }

    private fun noon(day: Int): Long {
        val c = java.util.GregorianCalendar(TimeZone.getTimeZone("UTC"))
        c.clear()
        c.set(day / 10_000, day / 100 % 100 - 1, day % 100, 12, 0)
        return c.timeInMillis
    }

    /** A guide channel's country ("uk") as TMDB writes it ("GB"). */
    @JvmStatic
    fun land(epg: String?): String {
        val l = LiveTags.country(epg ?: "").uppercase(java.util.Locale.ROOT)
        return if (l == "UK") "GB" else l
    }

    /** Another side of the two clubs, or a game of long ago: the boards' match isn't it. */
    private val OTHERS = Regex("(?i)\\b(women'?s?|ladies|femen\\w*|f[ée]minin\\w*|frauen|u-?\\d\\d|under[- ]\\d\\d|youth|reserves?|legends|juniors?)\\b")
    private val YEAR = Regex("(?<!\\d)((?:19|20)\\d\\d)(?!\\d)")
    private val SEASON = Regex("(?<![\\d/])(\\d\\d)/(\\d\\d)(?![\\d/])")

    @JvmStatic
    fun sameSide(title: String, year: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)): Boolean {
        if (OTHERS.containsMatchIn(title)) return false
        // A season's name begins the year before it ends: last year's may still be this one.
        if (YEAR.findAll(title).any { it.groupValues[1].toInt() < year - 1 }) return false
        // "22/23" (from 13 on: "11/12" may be a date).
        return SEASON.findAll(title).none { m ->
            val a = m.groupValues[1].toInt()
            a >= 13 && m.groupValues[2].toInt() == a + 1 && 2000 + a < year - 1
        }
    }

    /** The marks as the guide had them, to be kept (1 new, 2 live, 4 repeat, 8 premiere, 16 finale). */
    @JvmStatic
    fun marks(p: Xtream.Program): Int = if (p.said >= 0) p.said else (if (p.fresh) 1 else 0) or (if (p.live) 2 else 0) or
        (if (p.repeat) 4 else 0) or (if (p.premiere) 8 else 0) or (if (p.finale) 16 else 0)

    // MARK: - On a listing

    /** Puts `p`'s tags right by what's known now; from what the guide said each time, so it can be done again. */
    @JvmStatic
    fun settle(p: Xtream.Program) {
        val c = app ?: return
        val v = version()
        if (p.settled == v) return
        synchronized(p) {
            if (p.settled == v) return
            p.said = marks(p)
            p.fresh = p.said and 1 != 0
            p.live = p.said and 2 != 0
            p.repeat = p.said and 4 != 0
            p.premiere = p.said and 8 != 0
            p.finale = p.said and 16 != 0
            p.doubt = false
            when (if (kicks) kickOf(p) else Kick.NONE) {
                Kick.LIVE -> { p.live = true; p.repeat = false }       // NEW stays under it, for a series recording
                Kick.AGAIN -> again(p)
                Kick.NONE -> if (dates && !p.live && !p.repeat) when (LiveAirDates.check(c, p)) {
                    Aired.NEW -> p.fresh = true
                    Aired.REPEAT -> again(p)
                    Aired.DOUBT -> p.doubt = true      // still NEW to a series recording: missing one is worse
                    Aired.NONE -> {}
                }
            }
            p.settled = v
        }
    }

    private fun again(p: Xtream.Program) {
        p.live = false
        p.repeat = true
        p.fresh = false
        p.premiere = false
        p.finale = false
    }

    /** Each match title's kick-offs, till the boards change. */
    private val KICKS: MutableMap<String, LongArray> = object : LinkedHashMap<String, LongArray>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LongArray>?): Boolean = size > 2000
    }
    private val NO_KICKS = LongArray(0)

    private fun kickOf(p: Xtream.Program): Kick {
        val now = System.currentTimeMillis()
        if (abs(p.start - now) > 4 * 24 * HOUR || LiveTags.over(p.title)) return Kick.NONE
        var offs = synchronized(KICKS) { KICKS[p.title] }
        if (offs == null) {
            offs = if (sameSide(p.title)) LiveMatchCards.kickOffs(p.title) else NO_KICKS
            synchronized(KICKS) { KICKS[p.title] = offs }
        }
        if (offs.isEmpty()) return Kick.NONE
        val k = kick(p.start, p.end, offs)
        // The same two may play again that day: only a repeat when that day's matches are known.
        return if (k == Kick.AGAIN && !LiveMatchCards.known(p.title, p.start)) Kick.NONE else k
    }

    /** A listing is on screen: what isn't known of it yet is asked, and `found` runs when it comes. */
    @JvmStatic
    fun want(c: Context, p: Xtream.Program, found: Runnable) {
        if (app == null) use(c)       // (drawn for every tile: the settings are read with the guide, not here)
        if (kicks) LiveMatchArt.keepFresh(c, found)
        if (!dates || p.live || p.repeat) return
        val v = version()
        if (p.wanted == v) return
        p.wanted = v
        LiveAirDates.ask(c, p, found)
        LiveAirDates.favorites(c, found)
    }
}
