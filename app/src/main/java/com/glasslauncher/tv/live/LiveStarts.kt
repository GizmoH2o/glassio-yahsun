package com.glasslauncher.tv.live

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * What just started on your own channels (favorites and lately watched): a live match, or a show's first episode (Live
 * TV settings › Alerts › Live matches on your channels, New shows on your channels; both off until asked for). What you
 * follow has its reminder, and is left out. Told once each, by the home screen or Live TV, whichever is in front.
 */
internal object LiveStarts {
    /** How long after its start a show is still worth telling of. */
    private const val LATE = 5 * 60_000L
    /** Your channels' shows are read from the guide this often, this far ahead. */
    private const val READ_EVERY = 10 * 60_000L
    private const val DAY = 24 * 3600_000L

    class Start(@JvmField val ch: Xtream.Channel, @JvmField val p: Xtream.Program, @JvmField val match: Boolean) {
        /** How many others started with it. */
        @JvmField var more = 0

        val key: String get() = Xtream.fold(p.title) + "|" + p.start
    }

    private var read: List<Start> = ArrayList()
    private var readAt = 0L
    private var readFor = ""

    /** What `p` is to these alerts: true a live match, false a show's first episode, null neither. Pure. */
    fun kind(p: Xtream.Program, premiere: Boolean): Boolean? {
        val g = LiveMatchGroup.of(p.title, p.start)
        if (p.live && g != null && !g.show) return true
        return if (premiere && !p.repeat && !p.doubt && g == null) false else null
    }

    /** The ones of `all` to tell of at `now`: just started, not told before, each once (one channel); matches first. Pure. */
    fun pick(all: List<Start>, now: Long, told: Set<String>, matches: Boolean, shows: Boolean): List<Start> =
        all.filter { (if (it.match) matches else shows) && now >= it.p.start && now - it.p.start < LATE && it.p.end > now && it.key !in told }
            .distinctBy { it.key }.sortedBy { if (it.match) 0 else 1 }

    /** Blocking: what to tell of now, marked told; null for nothing. `playing`: the channel on now (-1: none). */
    @JvmStatic
    fun next(c: Context, playing: Int): Start? {
        val matches = LiveOptions.liveMatchAlerts(c)
        val shows = LiveOptions.newShowAlerts(c)
        if (!matches && !shows || LiveProfiles.kids(c)) return null
        var out: Start? = null
        val now = System.currentTimeMillis()
        val mine = mine(c, now)
        if (mine.isEmpty()) return null
        LiveLock.run(c) {
            val told = told(c, now)
            val due = pick(mine, now, told, matches, shows)
            if (due.isEmpty()) return@run
            save(c, told + due.map { it.key })
            // Already watching one of them, or it has its own reminder, or is being recorded (it would be spoiled).
            val known = LiveSchedule.onNow(c) + LiveSchedule.all(c)
            val left = due.filter { s ->
                s.ch.id != playing && known.none { it.start == s.p.start && Xtream.fold(it.title) == Xtream.fold(s.p.title) } &&
                    !(s.match && recording(c, s.p.title))
            }
            out = left.firstOrNull()?.also { it.more = left.size - 1 }
        }
        return out
    }

    private fun recording(c: Context, title: String): Boolean = LiveOptions.alertsQuietRecording(c) &&
        LiveRecordings.all(c).any { LiveRecordings.RECORDING == it.state && Xtream.fold(it.title) == Xtream.fold(title) }

    /** The card's line over the channel: "Just started", with how many others. */
    @JvmStatic
    fun line(s: Start): String = (if (s.match) Ui.tr("Começou agora", "Just started") else Ui.tr("Estreia agora", "First episode, just started")) +
        (if (s.more > 0) "  ·  " + Ui.tr("e mais ", "and ") + s.more + Ui.tr("", " more") else "")

    /** Your channels' matches and first episodes, from the guide (read now and then). */
    private fun mine(c: Context, now: Long): List<Start> = synchronized(this) {
        val own = LiveSmart.own(c)
        val which = own.joinToString(",") { it.id.toString() }
        if (now - readAt < READ_EVERY && now >= readAt && which == readFor) return read
        val out = ArrayList<Start>()
        for (ch in own) for (p in XmltvStore.programs(c, ch.epg, now - LATE, now + READ_EVERY) ?: continue) {
            out.add(Start(ch, p, kind(p, p.premiere || LiveFacts.marks(p) and 8 != 0) ?: continue))
        }
        read = out
        readAt = now
        readFor = which
        out
    }

    private fun told(c: Context, now: Long): Set<String> {
        val f = file(c)
        if (!f.exists()) return emptySet()
        return try {
            fresh(FileInputStream(f).use { Xtream.read(it) }.split('\n'), now)
        } catch (e: IOException) {
            emptySet()
        }
    }

    /** The ones told within a day (the rest aren't on any more). Pure. */
    fun fresh(told: List<String>, now: Long): Set<String> =
        told.filter { l -> (l.substringAfterLast('|', "").toLongOrNull() ?: 0L) > now - DAY }.toSet()

    private fun save(c: Context, told: Set<String>) {
        try {
            Xtream.write(file(c), told.joinToString("\n"))
        } catch (e: IOException) {
            AppLog.w("live: couldn't save what was told")
        }
    }

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "live-starts.txt")
}
