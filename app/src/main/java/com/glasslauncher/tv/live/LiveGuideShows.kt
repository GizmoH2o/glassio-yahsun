package com.glasslauncher.tv.live

import android.os.SystemClock
import com.glasslauncher.tv.live.LiveView.Companion.DAY
import com.glasslauncher.tv.live.LiveView.Companion.HOUR
import java.io.IOException
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Each channel's shows: read from the guide kept here or the provider, kept fresh, with their marks (reminders, recordings, scores). */
internal class LiveGuideShows(view: LiveView) : LivePart(view) {
    companion object {
        /** A channel's guide that didn't come is asked for again after this long. */
        private const val GUIDE_AGAIN = 3 * 60_000L
    }

    /** When this Live TV started: guides saved before it are fetched again ("update the guide on start"). */
    private val sessionAt = System.currentTimeMillis()
    val epg: MutableMap<Int, List<Xtream.Program>> = HashMap()
    private val epgAt: MutableMap<Int, Long> = HashMap()
    private val epgPending: MutableSet<Int> = HashSet()
    /** When each channel's programs were last asked for (drawn): the ones scrolled past aren't fetched. */
    private val epgWanted: MutableMap<Int, Long> = HashMap()
    // The newest request first (the rows on screen now, not the ones scrolled past on the way).
    /** The work a row's shows set off once it's drawn (what's followed, series, older catch-up), one at a time. */
    val afterRows: ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "guide-after").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    /** `r` on afterRows; nothing once Live TV has let go of it (a row then isn't marked as failed). */
    private fun afterRow(r: Runnable) {
        try {
            afterRows.execute(r)
        } catch (ignored: java.util.concurrent.RejectedExecutionException) {
        }
    }
    val epgIo: ExecutorService = java.util.concurrent.ThreadPoolExecutor(3, 3, 30, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() {
            override fun offer(r: Runnable): Boolean {
                return offerFirst(r)
            }
        }, java.util.concurrent.ThreadPoolExecutor.DiscardPolicy())

    /** Past programs left partway: "channel id:start" → {position, length} (LiveResume), read as the guide opens. */
    var resumes: Map<String, LongArray> = java.util.Collections.emptyMap()

    /** Where past program `p` of `ch` was left, or null (never watched, or watched to the end). */
    fun resumeOf(ch: Xtream.Channel?, p: Xtream.Program?): LongArray? {
        return if (ch == null || p == null) null else resumes[ch.id.toString() + ":" + p.start]
    }

    /** The channel's programs for the overlay (null while they load). */
    fun programsOf(channel: Xtream.Channel): List<Xtream.Program>? {
        return programs(channel)
    }

    fun programs(channel: Xtream.Channel): List<Xtream.Program>? {
        val now = System.currentTimeMillis()
        synchronized(epg) {
            val list = epg[channel.id]
            val at = epgAt[channel.id]
            val stale = at == null || !fresh(at, list, now)
            epgWanted[channel.id] = now
            val again = epgAgain[channel.id]
            if ((list == null || stale) && (again == null || now >= again) && epgPending.add(channel.id)) {
                val chan = channel
                val had = list
                epgIo.execute { loadGuide(chan, had) }
            }
            return list
        }
    }

    /**
     * A channel's guide, on a background thread: the one saved on the TV while it's fresh, else the provider's,
     * with the programs that are over kept from before (the past days picked in the settings), then saved.
     */
    private fun loadGuide(channel: Xtream.Channel, had: List<Xtream.Program>?) {
        synchronized(epg) {
            val wanted = epgWanted[channel.id]
            if (wanted == null || System.currentTimeMillis() - wanted > 3000) {     // scrolled past: asked again when seen
                epgPending.remove(channel.id)
                view.postInvalidate()
                return
            }
        }
        try {
            fetchGuide(channel, had)
        } catch (e: RuntimeException) {      // a reply it can't read: the row shows the channel, not "…" for good
            AppLog.w("guide " + channel.id + ": " + e)
            synchronized(epg) {
                epgPending.remove(channel.id)
                epgAt[channel.id] = System.currentTimeMillis()
                if (!epg.containsKey(channel.id)) epg[channel.id] = ArrayList()
            }
            view.postInvalidate()
        }
        view.nextChannels.arrived(channel)
    }

    private fun fetchGuide(channel: Xtream.Channel, had: List<Xtream.Program>?) {
        val c = context
        val now = System.currentTimeMillis()
        if (channel.smart) {
            val row = LiveSmart.schedule(c, channel)
            synchronized(epg) {
                epgPending.remove(channel.id)
                epgAt[channel.id] = now
                epg[channel.id] = row
            }
            view.postInvalidate()
            return
        }
        var got: List<Xtream.Program>? = null
        var before: List<Xtream.Program>? = had
        var at = now
        // The full guide first, when it has this channel.
        if (LiveOptions.fullGuide(c)) {
            val full = XmltvStore.programs(c, channel.epg, guideFloor(channel, now), now + LiveOptions.daysAhead(c) * DAY)
            if (full != null && !full.isEmpty()) {
                synchronized(epg) {
                    epgPending.remove(channel.id)
                    epgAt[channel.id] = now
                    epg[channel.id] = full
                }
                view.postInvalidate()
                // What's followed, the series' rules and the older catch-up (perhaps the provider's, over the network) on a
                // thread of their own: on this one the next rows waited for them, about a tenth of a second each.
                afterRow {
                    LiveSeries.match(c, channel, full)
                    LiveFollow.match(c, channel, full)
                    addOlder(channel, full, now)
                }
                return
            }
        }
        if (had == null) {
            val saved = Xtream.savedGuide(c, channel.id)
            if (saved != null && fresh(saved.at, saved.programs, now)) {
                got = saved.programs
                at = saved.at
            } else if (saved != null) {
                before = saved.programs
            }
        }
        if (got == null) {
            try {
                got = keepPast(channel, before, Xtream.guide(c, channel, 12), now)
                Xtream.saveGuide(c, channel.id, got, now)
            } catch (e: IOException) {
                got = before     // the provider can't be reached: what there was, asked for again in a few minutes
                at = 0
                synchronized(epg) {
                    epgAgain[channel.id] = now + GUIDE_AGAIN
                }
            }
        }
        synchronized(epg) {
            epgPending.remove(channel.id)
            epgAt[channel.id] = at
            epg[channel.id] = got ?: ArrayList()
        }
        view.postInvalidate()
        val rows = got
        afterRow {      // as above: not on the rows' threads
            LiveSeries.match(c, channel, rows)
            LiveFollow.match(c, channel, rows)
        }
    }

    /**
     * A catch-up channel whose full guide stops short of its catch-up: the shows before that, from the provider's table
     * (saved like any channel's), behind what's showing already.
     */
    private fun addOlder(channel: Xtream.Channel, full: List<Xtream.Program>, now: Long) {
        val c = context
        if (!LiveOptions.catchupTable(c) || Xtream.kind(c) != Xtream.XTREAM
            || !LiveCatchup.wantsOlder(channel.archive, full[0].start, now)) return
        val saved = Xtream.savedGuide(c, channel.id)
        var older: List<Xtream.Program>? = if (saved != null && now - saved.at <= LiveOptions.guideHours(c) * HOUR) saved.programs else null
        if (older == null) {
            try {
                // What the table has stopped listing stays, as the full guide's past does.
                older = keepPast(channel, if (saved == null) null else saved.programs, Xtream.guide(c, channel, 12), now)
                Xtream.saveGuide(c, channel.id, older, now)
            } catch (e: IOException) {
                older = if (saved == null) null else saved.programs      // the provider can't be reached: what there was
            }
        }
        val joined = LiveCatchup.joinPast(older, full)
        if (joined === full) return
        AppLog.w("guide " + channel.name + ": " + (joined.size - full.size) + " older shows from the provider's table, " +
            (full[0].start - joined[0].start) / HOUR + " h further back, " + channel.archive + " days of catch-up")
        synchronized(epg) {
            if (epg[channel.id] === full) epg[channel.id] = joined
        }
        view.postInvalidate()
    }

    fun guideReplaced() {
        synchronized(epg) {
            epg.clear()
            epgAt.clear()
            epgAgain.clear()
        }
        if (!view.listPage.query.jtrim().isEmpty()) view.listPage.runSearch()
        invalidate()
    }

    /**
     * Whether a guide fetched at `at` will do: not older than the hours picked, not from before this Live TV when it
     * updates on start, and with programs for at least the next hour (the short guide runs out).
     */
    private fun fresh(at: Long, list: List<Xtream.Program>?, now: Long): Boolean {
        val c = context
        if (now - at > LiveOptions.guideHours(c) * HOUR || at > now) return false
        // Nothing: perhaps only for now (the provider busy, its guide still on its way): "No guide" stayed for hours.
        if (list == null || list.isEmpty()) return now - at < GUIDE_AGAIN
        if (LiveOptions.guideOnStart(c) && at < sessionAt) return false
        return list[list.size - 1].end > now + HOUR
    }

    /** The channels whose guide couldn't be fetched, and when it may be asked for again (not at every redraw). */
    private val epgAgain: MutableMap<Int, Long> = java.util.HashMap()

    /** The new programs, after the ones from `before` that are over and still within the days kept. */
    private fun keepPast(channel: Xtream.Channel, before: List<Xtream.Program>?, fresh: List<Xtream.Program>, now: Long): MutableList<Xtream.Program> {
        val from = guideFloor(channel, now)
        val out: MutableList<Xtream.Program> = ArrayList()
        val firstNew = if (fresh.isEmpty()) Long.MAX_VALUE else fresh[0].start
        if (before != null) for (p in before) if (p.end > from && p.end <= firstNew && p.end <= now) out.add(p)
        for (p in fresh) if (p.end > from) out.add(p)
        return out
    }

    /** How far back the guide goes on `channel`: its catch-up days, or the past days kept, whichever is more. */
    fun guideFloor(channel: Xtream.Channel, now: Long): Long {
        return now - Math.max(channel.archive, LiveOptions.pastDays(context)) * DAY
    }

    /**
     * ◀ held in the guide: into the row's catch-up, on the program before the one on now (◀ ▶ then go through the
     * past; Back comes back to now).
     */
    /** Channels whose past was asked of the provider for the catch-up (once each). */
    val pastAsked: MutableSet<Int> = java.util.HashSet()

    /** Each program's score tag (a followed team's match, Live scores), "" for none; kept until the scores change. */
    private val scoreTags: MutableMap<Xtream.Program, String> = java.util.IdentityHashMap()

    fun scoreTag(p: Xtream.Program): String? {
        val scores = LiveScores.get(context)
        if (!scores.any()) return null
        var t = scoreTags[p]
        if (t == null) {
            t = ""
            val s = scores.forTitle(Xtream.fold(p.title))
            // That match's own airing (not a replay later on): it starts around the kick-off.
            if (s != null && s.state != "pre" && s.start > 0 && p.start <= s.start + 2 * HOUR && p.end > s.start) {
                t = if (s.state == "in") s.homeScore.toString() + "–" + s.awayScore + "  " + s.clock else "FT  " + s.homeScore + "–" + s.awayScore
            }
            scoreTags[p] = t
        }
        return if (t.isEmpty()) null else t
    }

    /** New live scores: the info bar and the guide show them. */
    fun scoresChanged() {
        scoreTags.clear()
        view.overlay.refresh()
        invalidate()
    }

    // The guide's marks: a bell on the shows with a reminder, a red dot on the ones being (or to be) recorded.
    val reminded: MutableSet<String> = HashSet()
    val recorded: MutableSet<String> = HashSet()
    var marksAt: Long = 0

    /** The marks, again at most once a second (the schedule and the recordings are small files). */
    fun refreshMarks() {
        val now = SystemClock.uptimeMillis()
        if (now - marksAt < 1000) return
        marksAt = now
        reminded.clear()
        recorded.clear()
        for (it in LiveSchedule.all(context)) {
            (if (LiveSchedule.reminder(it)) reminded else recorded).add(it.ch!!.id.toString() + ":" + it.start)
        }
        for (r in LiveRecordings.all(context)) {
            if (LiveRecordings.RECORDING == r.state) recorded.add(r.id!!.substring(4))     // "rec:" + channel:start
        }
    }
}
