package com.glasslauncher.tv.live

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Reminders and recordings set for later (the guide: hold OK on a show), each with an alarm: a minute before a
 * reminded show starts, ReminderActivity pops up over whatever is on; as a recorded one starts, RecordService records
 * it. Kept in a small file (Live TV sets them, the main process fires them), the alarms set again after a restart.
 */
internal object LiveSchedule {
    /** SWITCH: a reminder's second alarm, as the show starts, when the TV switches by itself (LiveOptions.remindAuto). */
    const val REMIND = "remind"
    const val RECORD = "record"
    const val SWITCH = "switch"
    private const val ACTION = "com.glasslauncher.tv.live.action.SCHEDULE"

    class Item {
        @JvmField var kind: String? = null
        @JvmField var ch: Xtream.Channel? = null
        @JvmField var start = 0L
        @JvmField var end = 0L
        @JvmField var title = ""
        @JvmField var about = ""
        /** The series rule that put it in (LiveSeries.Rule.key), or null. */
        @JvmField var series: String? = null
        /** Its own minutes before (-1: as in the settings), switching by itself, put off till (0: not), when it was before the guide moved it. */
        @JvmField var lead = -1
        @JvmField var auto = false
        @JvmField var at = 0L
        @JvmField var was = 0L
        /** Its channel was chosen by hand. */
        @JvmField var mine = false

        fun key(): String {
            return kind + ":" + ch!!.id + ":" + start
        }

        fun `as`(kind: String?): Item {
            val it = Item()
            it.kind = kind
            it.ch = ch
            it.start = start
            it.end = end
            it.title = title
            it.about = about
            it.series = series
            it.lead = lead
            it.auto = auto
            it.was = was
            it.mine = mine
            return it
        }

        @Throws(JSONException::class)
        fun json(): JSONObject {
            return JSONObject().put("kind", kind).put("ch", Xtream.json(ch!!)).put("start", start).put("end", end)
                .put("title", title).put("about", about).put("series", series ?: "")
                .put("lead", lead).put("auto", auto).put("at", at).put("was", was).put("mine", mine)
        }

        companion object {
            @JvmStatic
            fun of(o: JSONObject): Item? {
                val it = Item()
                it.kind = o.optString("kind")
                val ch = o.optJSONObject("ch") ?: return null
                it.ch = Xtream.channel(ch)
                it.start = o.optLong("start")
                it.end = o.optLong("end")
                it.title = o.optString("title")
                it.about = o.optString("about")
                val s = o.optString("series")
                it.series = if (s.isEmpty()) null else s
                it.lead = o.optInt("lead", -1)
                it.auto = o.optBoolean("auto")
                it.mine = o.optBoolean("mine")
                it.at = o.optLong("at")
                it.was = o.optLong("was")
                return it
            }
        }
    }

    /** What's set, soonest first, without what's over (a reminder once its show started, a recording once due). */
    /**
     * Which of these recordings ({start, end}) won't fit, by their place in the list: more than `limit` at one moment
     * (the streams the account allows); the ones that started first get their stream. Pure.
     */
    @JvmStatic
    fun clashes(times: List<LongArray>, limit: Int): List<Int> {
        val order = ArrayList<Int>()
        for (i in times.indices) order.add(i)
        Collections.sort(order) { a, b -> java.lang.Long.compare(times[a][0], times[b][0]) }
        val out = ArrayList<Int>()
        val running = ArrayList<Int>()
        for (i in order) {
            val start = times[i][0]
            for (r in running.size - 1 downTo 0) if (times[running[r]][1] <= start) running.removeAt(r)
            if (running.size >= limit) out.add(i) else running.add(i)
        }
        Collections.sort(out)
        return out
    }

    @JvmStatic
    fun all(c: Context): MutableList<Item> {
        synchronized(this) {
            return `in`(file(c))
        }
    }

    /** What's set in the file `f` (a playlist's put aside too). */
    @JvmStatic
    fun `in`(f: File): MutableList<Item> {
        val out = ArrayList<Item>()
        if (!f.exists()) return out
        val now = System.currentTimeMillis()
        try {
            FileInputStream(f).use { input ->
                val a = JSONArray(Xtream.read(input))
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i)
                    val it = if (o == null) null else Item.of(o)
                    if (it != null && (it.start > now - 5 * 60_000L || it.at > now - 60_000L && it.end > now)) out.add(it)
                }
            }
        } catch (e: IOException) {
            AppLog.w("live: schedule unreadable")
        } catch (e: JSONException) {
            AppLog.w("live: schedule unreadable")
        }
        Collections.sort(out) { x, y -> java.lang.Long.compare(x.start, y.start) }
        return out
    }

    @JvmStatic
    fun has(c: Context, kind: String?, channel: Int, start: Long): Boolean {
        synchronized(this) {
            for (it in all(c)) {
                val same = it.kind!! == kind || kind!! == REMIND && it.kind!! == SWITCH
                if (same && it.ch!!.id == channel && it.start == start) return true
            }
            return false
        }
    }

    /** A reminder (its card), or its switch as the show starts. */
    @JvmStatic
    fun reminder(it: Item): Boolean {
        return REMIND == it.kind || SWITCH == it.kind
    }

    @JvmStatic
    fun find(c: Context, key: String?): Item? {
        synchronized(this) {
            for (it in all(c)) if (it.key() == key) return it
            return null
        }
    }

    /** Sets `it` (and its alarm). */
    @JvmStatic
    fun add(c: Context, it: Item) {
        LiveLock.run(c) { addNow(c, it) }
    }

    private fun addNow(c: Context, it: Item) {
        synchronized(this) {
            val list = all(c)
            for (i in list.size - 1 downTo 0) if (list[i].key() == it.key()) list.removeAt(i)
            if (it.series != null) asBefore(it, MOVED.remove(it.series + "|" + Xtream.fold(it.title)))      // the guide moved it: as it was set
            list.add(it)
            save(c, list)
            arm(c, it)
        }
    }

    /** Takes it out (and its alarm); a reminder, with its switch. */
    @JvmStatic
    fun remove(c: Context, key: String?) {
        LiveLock.run(c) { removeNow(c, key) }
    }

    private fun removeNow(c: Context, key: String?) {
        synchronized(this) {
            val list = all(c)
            val alsoSwitch = if (key!!.startsWith("$REMIND:")) SWITCH + key.substring(REMIND.length) else null
            for (i in list.size - 1 downTo 0) {
                val k = list[i].key()
                if (k != key && k != alsoSwitch) continue
                val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager?
                am?.cancel(pending(c, list[i]))
                list.removeAt(i)
            }
            save(c, list)
        }
    }

    /** Whether a show set for `start` isn't there any more in a guide that has another show over that moment: it moved. Pure. */
    @JvmStatic
    fun moved(guide: List<Xtream.Program>, start: Long): Boolean {
        var over = false
        for (p in guide) {
            if (p.start == start) return false
            if (p.start < start && p.end > start) over = true
        }
        return over
    }

    /** What the guide moved, till its new time is set (the same show of the same rule). */
    private val MOVED: MutableMap<String, Item> = ConcurrentHashMap()
    /** The show moved, not another of its airings: that near. */
    private const val MOVES_MS = 6 * 3600_000L

    /** `it` as it was set before the guide moved it from `before`, when that's what it is. Pure. */
    @JvmStatic
    fun asBefore(it: Item, before: Item?) {
        if (before == null || before.start == it.start || Math.abs(before.start - it.start) > MOVES_MS || before.ch!!.id != it.ch!!.id) return
        it.was = if (before.was > 0) before.was else before.start
        if (it.lead < 0) it.lead = before.lead
        it.auto = it.auto or before.auto
        it.mine = it.mine or before.mine
    }

    /** What the rule `series` had set on channel `ch` that the guide has moved since: out (its new time is set again). */
    @JvmStatic
    fun dropMoved(c: Context, ch: Int, series: String, guide: List<Xtream.Program>) {
        val soon = System.currentTimeMillis() + 2 * 60_000L
        val i = MOVED.keys.iterator()
        while (i.hasNext()) if (i.next().startsWith("$series|")) i.remove()     // an earlier one's
        for (it in all(c)) {
            if (it.ch!!.id != ch || series != it.series || it.start < soon || !moved(guide, it.start)) continue
            AppLog.w("live: the guide moved what was set for " + it.start)
            MOVED[it.series + "|" + Xtream.fold(it.title)] = it
            remove(c, it.key())
        }
    }

    /** Cancelled by hand: out, and a series' rule leaves that airing out from now on. */
    @JvmStatic
    fun cancel(c: Context, key: String?) {
        LiveLock.run(c) { cancelNow(c, key) }
    }

    private fun cancelNow(c: Context, key: String?) {
        synchronized(this) {
            val alsoSwitch = if (key!!.startsWith("$REMIND:")) SWITCH + key.substring(REMIND.length) else null
            for (it in all(c)) {
                if (it.key() == key || it.key() == alsoSwitch) {
                    LiveSeries.skip(c, it)
                    LiveFollow.skip(c, it)
                }
            }
            remove(c, key)
        }
    }

    /** When the schedule last changed (the guide's marks follow). */
    @JvmStatic
    fun stamp(c: Context): Long {
        val f = file(c)
        return if (f.exists()) f.lastModified() * 31 + f.length() else 0
    }

    /** The alarms off (a playlist put aside: its reminders and recordings wait with it). */
    @JvmStatic
    fun disarmAll(c: Context) {
        synchronized(this) {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager? ?: return
            for (it in all(c)) am.cancel(pending(c, it))
        }
    }

    /** After a restart the alarms are gone: set again (and what was missed while the TV was off, told). */
    @JvmStatic
    fun armAll(c: Context) {
        armAll(c, Ui.tr("a TV estava desligada", "the TV was off"))
    }

    /** `why`: what was missed meanwhile was missed for this. */
    @JvmStatic
    fun armAll(c: Context, why: String) {
        armAll(c, why, null)
    }

    /** `playlist`: the one coming into use (null: the one that is). */
    @JvmStatic
    fun armAll(c: Context, why: String, playlist: String?) {
        LiveLock.run(c) { armAllNow(c, why, playlist) }
    }

    private fun armAllNow(c: Context, why: String, playlist: String?) {
        synchronized(this) {
            sweepMissed(c, why, playlist)
            for (it in all(c)) arm(c, it)
        }
    }

    /**
     * Recordings that never started (their alarm never came: the TV was unplugged): each a missed recording on the
     * Recordings page and a notice; then everything over leaves the file.
     */
    private fun sweepMissed(c: Context, why: String, playlist: String?) {
        val f = file(c)
        if (!f.exists()) return
        val now = System.currentTimeMillis()
        val keep = ArrayList<Item>()
        var dropped = false
        try {
            FileInputStream(f).use { input ->
                val a = JSONArray(Xtream.read(input))
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i)
                    val it = (if (o == null) null else Item.of(o)) ?: continue
                    val over = it.end > 0 && it.end <= now
                    if (!over && (it.start > now - 5 * 60_000L || it.at > now)) {       // (put off: till then)
                        keep.add(it)
                        continue
                    }
                    dropped = true
                    if (it.kind!! != RECORD || it.end < now - 24 * 3600_000L) continue     // a day old: not worth a word
                    if (LiveRecordings.find(c, LiveRecordings.idOf(it.ch!!.id, it.start)) != null) continue
                    if (it.end > now + 60_000L && RecordService.start(c, it)) continue      // still on: the rest of it
                    LiveRecordings.missed(c, it, why, playlist)
                }
            }
        } catch (e: IOException) {
            return
        } catch (e: JSONException) {
            return
        }
        if (dropped) save(c, keep)
    }

    private fun arm(c: Context, it: Item) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager? ?: return
        val now = System.currentTimeMillis()
        // A reminder the minutes picked before (at least half a minute: Watch then catches the start); a recording
        // half a minute early (the stream takes a moment to start), plus the minutes picked (Start recordings).
        val early = if (it.kind!! == REMIND) Math.max(30_000L, (if (it.lead >= 0) it.lead else LiveOptions.remindLead(c)) * 60_000L)
            else if (it.kind!! == SWITCH) ReminderActivity.COUNTDOWN_MS else 30_000 + LiveOptions.recordEarly(c) * 60_000L
        val at = if (it.at > now) it.at else Math.max(now + 1000, it.start - early)
        val pi = pending(c, it)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setWindow(AlarmManager.RTC_WAKEUP, at, 30_000, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setWindow(AlarmManager.RTC_WAKEUP, at, 30_000, pi)
        }
    }

    private fun pending(c: Context, it: Item): PendingIntent {
        val i = Intent(c, ScheduleReceiver::class.java).setAction(ACTION).setData(Uri.parse("zero-schedule:" + it.key()))
        return PendingIntent.getBroadcast(c, it.key().hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The item an alarm is for. */
    @JvmStatic
    fun keyOf(alarm: Intent?): String? {
        val u = alarm?.data
        return u?.schemeSpecificPart
    }

    private fun save(c: Context, list: List<Item>) {
        val a = JSONArray()
        try {
            for (it in list) a.put(it.json())
            Xtream.write(file(c), a.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the schedule")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save the schedule")
        }
    }

    private fun file(c: Context): File {
        return File(c.applicationContext.filesDir, "live-schedule.json")
    }

    /**
     * A followed show whose reminder has gone off (it's out of the schedule then), kept till it ends: the match on now,
     * for the home screen's ticker, the screensaver and the kick-off alert, which read the schedule.
     */
    @JvmStatic
    fun started(c: Context, it: Item?) {
        LiveLock.run(c) { startedNow(c, it) }
    }

    private fun startedNow(c: Context, it: Item?) {
        synchronized(this) {
            if (it == null || it.ch == null || it.series == null || !it.series!!.startsWith(LiveFollow.SERIES)) return
            val list = onNow(c)
            for (i in list.size - 1 downTo 0) {
                val o = list[i]
                if (o.ch!!.id == it.ch!!.id && o.start == it.start) list.removeAt(i)
            }
            list.add(it)
            val a = JSONArray()
            try {
                for (o in list) a.put(o.json())
                Xtream.write(onNowFile(c), a.toString())
            } catch (e: IOException) {
                AppLog.w("live: couldn't save the show on now")
            } catch (e: JSONException) {
                AppLog.w("live: couldn't save the show on now")
            }
        }
    }

    /** The followed shows started (their reminders gone off) and not over yet. */
    @JvmStatic
    fun onNow(c: Context): MutableList<Item> {
        synchronized(this) {
            val out = ArrayList<Item>()
            val f = onNowFile(c)
            if (!f.exists()) return out
            val now = System.currentTimeMillis()
            try {
                FileInputStream(f).use { input ->
                    val a = JSONArray(Xtream.read(input))
                    for (i in 0 until a.length()) {
                        val o = a.optJSONObject(i)
                        val it = if (o == null) null else Item.of(o)
                        if (it != null && it.end > now) out.add(it)
                    }
                }
            } catch (e: IOException) {
                AppLog.w("live: the show on now unreadable")
            } catch (e: JSONException) {
                AppLog.w("live: the show on now unreadable")
            }
            return out
        }
    }

    private fun onNowFile(c: Context): File {
        return File(c.applicationContext.filesDir, "live-on-now.json")
    }
}
