package com.glasslauncher.tv.live

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Catch-up's rules, apart from the player. A provider's catch-up stream can't be trusted to seek: it may say it can and
 * give a length many times the show's (one 80-minute match said 17 hours, then 1), and a seek inside it can hang. So a
 * provider's past show moves only by asking for its address again, and addresses start on the minute.
 */
internal object LiveCatchup {
    /** The days of catch-up for a playlist that has it and doesn't say how many. */
    const val DEFAULT_DAYS = 5
    /** Further on than this since the last try, a stream wasn't stuck. */
    private const val PROGRESS_MS = 30_000L
    private const val MINUTE = 60_000L
    private const val GROWS_AFTER_MS = 10 * MINUTE

    /** Where in the show (ms from `start`, can be just under 0) the address for `from` begins: its clock minute. */
    @JvmStatic
    fun minute(start: Long, from: Long): Long = Math.floorDiv(start + from, MINUTE) * MINUTE - start

    /**
     * Whether a channel with `days` of catch-up has more past than the guide, which starts at `first`: the full guide
     * can hold a day where the catch-up holds five (the provider's table has the rest). Pure.
     */
    @JvmStatic
    fun wantsOlder(days: Int, first: Long, now: Long): Boolean = days > 0 && first > now - days * 24 * 3600_000L + 3600_000L

    /** `guide` with the shows of `older` that end before it starts in front, in order, none overlapping. Pure. */
    @JvmStatic
    fun joinPast(older: List<Xtream.Program>?, guide: List<Xtream.Program>): List<Xtream.Program> {
        if (older == null || older.isEmpty() || guide.isEmpty()) return guide
        val first = guide[0].start
        val before = ArrayList<Xtream.Program>()
        for (p in older) if (p.end <= first) before.add(p)
        if (before.isEmpty()) return guide
        Collections.sort(before) { a, b -> java.lang.Long.compare(a.start, b.start) }
        val out = ArrayList<Xtream.Program>(before.size + guide.size)
        for (p in before) if (out.isEmpty() || p.start >= out[out.size - 1].end) out.add(p)
        out.addAll(guide)
        return out
    }

    /** Whether a show ending at `end` may still be growing at the provider: while it airs, and a while after. Pure. */
    @JvmStatic
    fun stillGrowing(end: Long, now: Long): Boolean = now < end + GROWS_AFTER_MS

    /** How many calendar days before `now` that moment was (0: today). Pure. */
    @JvmStatic
    fun daysAgo(`when`: Long, now: Long): Int = Math.round((midnight(now) - midnight(`when`)) / (24 * 3600_000.0)).toInt()

    private fun midnight(at: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = at
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** Today, Yesterday, else the weekday. */
    @JvmStatic
    fun dayName(`when`: Long, now: Long): String {
        val days = daysAgo(`when`, now)
        return if (days <= 0) Ui.tr("Hoje", "Today") else if (days == 1) Ui.tr("Ontem", "Yesterday")
        else SimpleDateFormat("EEE", Ui.locale()).format(Date(`when`))
    }

    /** When something was last done: "2:24 AM" today, "Yesterday 2:24 AM", "Thu 2:24 AM", and "18 Dec" from a week on. */
    @JvmStatic
    fun lastTime(at: Long, now: Long): String {
        val days = daysAgo(at, now)
        return if (days <= 0) Ui.time(at) else if (days < 7) dayName(at, now) + " " + Ui.time(at)
        else SimpleDateFormat("d MMM", Ui.locale()).format(Date(at))
    }

    /** The day of something still to come: "Today", "Tomorrow", else "Sun 27 Dec" ([dayName] is for what's over). */
    @JvmStatic
    fun comingDay(at: Long, now: Long): String {
        val days = -daysAgo(at, now)
        return if (days == 0) Ui.tr("Hoje", "Today") else if (days == 1) Ui.tr("Amanhã", "Tomorrow")
        else SimpleDateFormat("EEE d MMM", Ui.locale()).format(Date(at))
    }

    /** One press of ◀ or ▶ on the bar: a minute on a provider's catch-up, else 10 s back and 30 s ahead. */
    @JvmStatic
    fun skipStep(minutes: Boolean, back: Boolean): Long =
        if (minutes) (if (back) -MINUTE else MINUTE) else (if (back) -10_000L else 30_000L)

    /** The skips stacked so far, from `at` to `to`: "+3 min", "−2 min", under a minute "+30 s". */
    @JvmStatic
    fun skipLabel(to: Long, at: Long): String {
        val by = to - at
        val size = abs(by)
        val sign = if (by < 0) "−" else "+"
        return if (size >= MINUTE) sign + Math.round(size / MINUTE.toDouble()) + Ui.min() else sign + size / 1000 + " s"
    }

    /**
     * How long a provider's past show is: the guide's, which is what its address asks for; without one what its stream
     * says (`streamed`, <= 0 for not known). A stream's own length is a guess from what's arrived: 15 minutes of an 80
     * minute show, a minute less than others (they ended early), 17 hours of a match. Pure.
     */
    @JvmStatic
    fun length(streamed: Long, guide: Long): Long = if (guide > 0) guide else max(0L, streamed)

    /** Whether a stream that ended at `at` of `length` was cut off, rather than over (`airing`: the show is still on). Pure. */
    @JvmStatic
    fun cutOff(at: Long, length: Long, airing: Boolean): Boolean =
        !airing && length > 0 && at < length - min(max(2 * MINUTE, length / 50), length / 4)

    /** What follows the show from `start` to `end` in `list`: the one after it, else (the guide changed) the one that starts as it ends. Pure. */
    @JvmStatic
    fun after(list: List<Xtream.Program>?, start: Long, end: Long): Xtream.Program? {
        if (list == null) return null
        var i = 0
        while (i + 1 < list.size) {
            if (list[i].start == start) return list[i + 1]
            i++
        }
        for (p in list) if (p.start > start && p.start >= end - 5 * MINUTE) return if (p.start <= end + 30 * MINUTE) p else null
        return null
    }

    /** Where a skip to `to` from `at` asks to go: ahead, always further on than the minute it would otherwise start at. */
    @JvmStatic
    fun skip(start: Long, to: Long, at: Long): Long {
        val minute = minute(start, to)
        return if (to > at && minute <= at) minute + MINUTE else to
    }

    /** The show's position: where it's going while a new address opens (`pending` >= 0), else where it's got to. */
    @JvmStatic
    fun shown(pending: Long, base: Long, playerAt: Long): Long = if (pending >= 0) pending else base + playerAt

    /** Whether a stream failing at `at`, having last been tried from `last` (< 0: never), got nowhere since. */
    @JvmStatic
    fun stuck(at: Long, last: Long): Boolean = last >= 0 && at - last < PROGRESS_MS

    /** Where to try again: the spot itself, then a minute further for each try that got nowhere, short of the end. */
    @JvmStatic
    fun retryFrom(at: Long, stuckTries: Int, length: Long): Long = max(at, min(at + stuckTries * MINUTE, length - MINUTE))

    /** A playlist channel's days of catch-up from its attributes: 0 for none. */
    @JvmStatic
    fun days(mode: String, catchupDays: String?, tvgRec: String?): Int {
        for (days in arrayOf(catchupDays, tvgRec)) {
            try {
                val n = Integer.parseInt(days!!.jtrim())
                if (n > 0) return n
            } catch (ignored: NumberFormatException) {
            }
        }
        return if (mode.isEmpty()) 0 else DEFAULT_DAYS
    }

    private val XC = Pattern.compile("^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\\d+)\\.(\\w+)(\\?.*)?$")
    private val FLUSSONIC_HLS = Pattern.compile("^(.*)/(index|mono|video)\\.m3u8(\\?.*)?$")
    private val FLUSSONIC_TS = Pattern.compile("^(.*)/mpegts(\\?.*)?$")
    private val SCALED = Pattern.compile("\\{(duration|offset):(\\d+)\\}")

    /**
     * A playlist channel's past show from `start` to `end` (ms), by its `catchup` attribute: default (the source is
     * the address), append (the source goes after the channel's), shift, flussonic / fs, or xc. Null for a kind not
     * known here or one missing what it needs.
     */
    @JvmStatic
    fun m3u(url: String?, mode: String, source: String?, start: Long, end: Long, now: Long, zone: TimeZone): String? {
        val seconds = (end - start) / 1000
        when (mode.lowercase()) {
            "default" -> return if (source!!.isEmpty()) null else fill(source, start, end, now, zone)
            "append" -> return if (source!!.isEmpty()) null else url + fill(source, start, end, now, zone)
            "shift" -> return url + (if (url!!.contains("?")) "&" else "?") + "utc=" + start / 1000 + "&lutc=" + now / 1000
            "flussonic", "fs" -> {
                val hls = FLUSSONIC_HLS.matcher(url)
                if (hls.matches()) return hls.group(1) + "/" + hls.group(2) + "-" + start / 1000 + "-" + seconds + ".m3u8" + rest(hls.group(3))
                val ts = FLUSSONIC_TS.matcher(url)
                return if (ts.matches()) ts.group(1) + "/timeshift_abs-" + start / 1000 + ".ts" + rest(ts.group(2)) else null
            }
            "xc" -> {
                val m = XC.matcher(url)
                if (!m.matches()) return null
                val minutes = max(1L, (seconds + 59) / 60)
                return m.group(1) + "/timeshift/" + m.group(2) + "/" + m.group(3) + "/" + minutes + "/" +
                    format("yyyy-MM-dd:HH-mm", start, zone) + "/" + m.group(4) + "." + m.group(5) + rest(m.group(6))
            }
            else -> return null
        }
    }

    private fun rest(query: String?): String = query ?: ""

    private fun format(pattern: String, at: Long, zone: TimeZone): String {
        val f = SimpleDateFormat(pattern, Locale.ROOT)
        f.timeZone = zone
        return f.format(Date(at))
    }

    /** A catch-up source's placeholders, in the two spellings playlists use. */
    private fun fill(source: String, start: Long, end: Long, now: Long, zone: TimeZone): String {
        val seconds = (end - start) / 1000
        val offset = (now - start) / 1000
        val m = SCALED.matcher(source)
        val scaled = StringBuffer()
        while (m.find()) {
            val value = if (m.group(1) == "duration") seconds else offset
            val by = max(1L, java.lang.Long.parseLong(m.group(2)!!))
            m.appendReplacement(scaled, (value / by).toString())
        }
        m.appendTail(scaled)
        return scaled.toString()
            .replace("{utcend}", (end / 1000).toString()).replace("\${end}", (end / 1000).toString())
            .replace("{utc}", (start / 1000).toString()).replace("\${start}", (start / 1000).toString())
            .replace("{lutc}", (now / 1000).toString()).replace("\${now}", (now / 1000).toString())
            .replace("\${timestamp}", (now / 1000).toString())
            .replace("{duration}", seconds.toString()).replace("\${duration}", seconds.toString())
            .replace("\${offset}", offset.toString())
            .replace("{Y}", format("yyyy", start, zone)).replace("{m}", format("MM", start, zone))
            .replace("{d}", format("dd", start, zone)).replace("{H}", format("HH", start, zone))
            .replace("{M}", format("mm", start, zone)).replace("{S}", format("ss", start, zone))
    }
}
