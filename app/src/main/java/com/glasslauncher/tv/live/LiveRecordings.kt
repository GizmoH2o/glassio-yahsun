package com.glasslauncher.tv.live

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Collections

/**
 * The recordings (RecordService makes them, Live TV's Recordings category lists and plays them): each one's show,
 * channel and times, its file (in the app's own storage) and how it's going. A small index file, shared by the
 * recorder's process (:rec) and Live TV's (:live).
 */
internal object LiveRecordings {
    const val RECORDING = "recording"
    const val DONE = "done"
    const val FAILED = "failed"

    class Rec {
        @JvmField var id: String? = null
        @JvmField var title = ""
        @JvmField var about = ""
        @JvmField var file: String? = null
        @JvmField var state = RECORDING
        /** Recording it once more: when the earlier one ended (the recorder's own, not kept). */
        @JvmField var hadUntil = 0L
        /** Why it failed, was cut short or missed ("" when all went well): the Recordings page and the notice say so. */
        @JvmField var why = ""
        @JvmField var ch: Xtream.Channel? = null
        @JvmField var start = 0L
        @JvmField var end = 0L
        @JvmField var size = 0L
        /** When it stopped and went on, in pairs (ms since 1970): holes in it. */
        @JvmField var gaps: MutableList<LongArray> = ArrayList()
        /** The show's own end (`end` is the recording's); 0: as `end`. */
        @JvmField var showEnd = 0L
        /** Out of Needs attention. */
        @JvmField var dismissed = false
        /** From the channel's catch-up (RecordService.fetch): waiting for a stream, how much there is (ms), how often begun. */
        @JvmField var fetch = false
        @JvmField var waiting = false
        /** The playlist it's from (its login, should another be in use by then). */
        @JvmField var playlist = ""
        /** The channel's version it last came in well from (0: not known). */
        @JvmField var from = 0
        @JvmField var got = 0L
        @JvmField var tries = 0
        /** When it last came in before it was stopped (the recorder's own, not kept). */
        @JvmField var gapFrom = 0L

        fun showEnd(): Long {
            return if (showEnd > 0) showEnd else end
        }

        /** How much is missing inside it (ms). */
        fun missing(): Long {
            var n = 0L
            for (g in gaps) n += Math.max(0L, g[1] - g[0])
            return n
        }

        /** When the recorder last said it's at it (about twice a minute): long ago, it was stopped from outside. */
        @JvmField var beat = 0L

        /** The show's own start (in the id; `start` is when the recording began). */
        fun showStart(): Long {
            try {
                return java.lang.Long.parseLong(id!!.substring(id!!.lastIndexOf(':') + 1))
            } catch (e: RuntimeException) {
                return start
            }
        }

        @Throws(JSONException::class)
        fun json(): JSONObject {
            return JSONObject().put("id", id).put("title", title).put("about", about).put("file", file).put("state", state)
                .put("ch", Xtream.json(ch!!)).put("start", start).put("end", end).put("size", size)
                .put("why", why).put("beat", beat).put("gaps", gapsJson()).put("showEnd", showEnd).put("dismissed", dismissed)
                .put("playlist", playlist).put("from", from).put("fetch", fetch).put("waiting", waiting).put("got", got).put("tries", tries)
        }

        @Throws(JSONException::class)
        private fun gapsJson(): JSONArray {
            val a = JSONArray()
            for (g in gaps) a.put(JSONArray().put(g[0]).put(g[1]))
            return a
        }

        companion object {
            @JvmStatic
            fun of(o: JSONObject): Rec? {
                val ch = o.optJSONObject("ch") ?: return null
                val r = Rec()
                r.id = o.optString("id")
                r.title = o.optString("title")
                r.about = o.optString("about")
                r.file = o.optString("file")
                r.state = o.optString("state", DONE)
                r.ch = Xtream.channel(ch)
                r.start = o.optLong("start")
                r.end = o.optLong("end")
                r.size = o.optLong("size")
                r.why = o.optString("why")
                r.beat = o.optLong("beat")
                val g = o.optJSONArray("gaps")
                var i = 0
                while (g != null && i < g.length()) {
                    val one = g.optJSONArray(i++)
                    if (one != null) r.gaps.add(longArrayOf(one.optLong(0), one.optLong(1)))
                }
                r.showEnd = o.optLong("showEnd")
                r.dismissed = o.optBoolean("dismissed")
                r.playlist = o.optString("playlist")
                r.from = o.optInt("from")
                r.fetch = o.optBoolean("fetch")
                r.waiting = o.optBoolean("waiting")
                r.got = o.optLong("got")
                r.tries = o.optInt("tries")
                return r
            }
        }
    }

    /**
     * Which finished recordings the settings would delete: older than `days` (0: none), then beyond the newest
     * `perShow` of each show (0: all stay). Pure.
     */
    @JvmStatic
    fun toDelete(all: List<Rec>, days: Int, perShow: Int, now: Long): List<Rec> {
        val out = ArrayList<Rec>()
        val done = ArrayList<Rec>()
        for (r in all) if (DONE == r.state) done.add(r)
        Collections.sort(done) { a, b -> java.lang.Long.compare(b.start, a.start) }
        val seen = HashMap<String, Int>()
        for (r in done) {
            val show = Xtream.fold(r.title)
            val n = if (seen.containsKey(show)) seen[show]!! + 1 else 1
            seen[show] = n
            if (days > 0 && now - r.end > days * 24 * 3600_000L || perShow > 0 && n > perShow) out.add(r)
        }
        return out
    }

    /** Deletes what Delete old recordings and Keep per show say. Background thread. */
    @JvmStatic
    fun cleanup(c: Context) {
        val days = LiveOptions.keepDays(c)
        val perShow = LiveOptions.keepPerShow(c)
        if (days <= 0 && perShow <= 0) return
        for (r in toDelete(all(c), days, perShow, System.currentTimeMillis())) {
            AppLog.w("recordings: cleaned one up")
            delete(c, r.id)
        }
    }

    const val PROBLEM = "com.glasslauncher.tv.live.action.RECORDING_PROBLEM"
    const val EXTRA_HEAD = "head"
    const val EXTRA_LINE = "line"

    /**
     * A recording that failed, was cut short or was missed: a notice (the home screen shows it, Glassio's settings list
     * it) and, with Live TV open, a card there. Any process.
     */
    @JvmStatic
    fun tell(c: Context, r: Rec, head: String) {
        val what = (if (r.title.isEmpty()) r.ch!!.name else r.title) + " (" + r.ch!!.name + ")"
        HomeMode.notice(c, head + ": " + what + ", " + r.why + ".")
        c.sendBroadcast(Intent(PROBLEM).setPackage(c.packageName)
            .putExtra(EXTRA_HEAD, head).putExtra(EXTRA_LINE, what + ": " + r.why))
    }

    /** Every recording, the latest first. */
    @JvmStatic
    fun all(c: Context): MutableList<Rec> {
        synchronized(this) {
            val out = ArrayList<Rec>()
            val f = index(c)
            if (!f.exists()) return out
            try {
                FileInputStream(f).use { input ->
                    val a = JSONArray(Xtream.read(input))
                    for (i in 0 until a.length()) {
                        val o = a.optJSONObject(i)
                        val r = if (o == null) null else Rec.of(o)
                        if (r != null) out.add(r)
                    }
                }
            } catch (e: IOException) {
                AppLog.w("live: recordings unreadable")
            } catch (e: JSONException) {
                AppLog.w("live: recordings unreadable")
            }
            Collections.sort(out) { a, b -> java.lang.Long.compare(b.start, a.start) }
            return out
        }
    }

    @JvmStatic
    fun find(c: Context, id: String?): Rec? {
        synchronized(this) {
            for (r in all(c)) if (r.id!! == id) return r
            return null
        }
    }

    /** Adds or updates `r` (by its id). */
    @JvmStatic
    fun put(c: Context, r: Rec) {
        LiveLock.run(c) { putNow(c, r) }
    }

    private fun putNow(c: Context, r: Rec) {
        synchronized(this) {
            val list = all(c)
            for (i in list.size - 1 downTo 0) if (list[i].id!! == r.id) list.removeAt(i)
            list.add(r)
            save(c, list)
        }
    }

    /** Updates `r`; false (nothing written) when it was deleted meanwhile. */
    @JvmStatic
    fun update(c: Context, r: Rec): Boolean {
        val there = booleanArrayOf(false)
        LiveLock.run(c) {
            there[0] = find(c, r.id) != null
            if (there[0]) put(c, r)
        }
        return there[0]
    }

    /** A recording that says it's going on, and whose recorder hasn't been heard of for a while: it was stopped. Pure. */
    @JvmStatic
    fun interrupted(r: Rec, now: Long): Boolean {
        return RECORDING == r.state && (now - r.beat > 2 * 60_000L || r.beat > now + 60_000L)
    }

    const val GAP_MS = 10_000L
    const val GAPS_MATTER_MS = 30_000L

    /** Notes a hole from `from` to `to`, when it's one. Pure. */
    @JvmStatic
    fun gap(r: Rec, from: Long, to: Long) {
        if (from > 0 && to - from > GAP_MS) r.gaps.add(longArrayOf(from, to))
    }

    /** Something went wrong with it (Needs attention). Pure. */
    @JvmStatic
    fun trouble(r: Rec): Boolean {
        return !r.dismissed && RECORDING != r.state && (FAILED == r.state || !r.why.isEmpty() || r.missing() > GAPS_MATTER_MS)
    }

    /** Whether the show is over and `archive` days of catch-up still have all of it. Pure. */
    @JvmStatic
    fun inCatchup(start: Long, end: Long, archive: Int, now: Long): Boolean {
        return archive > 0 && end <= now && start >= now - archive * 24 * 3600_000L
    }

    @JvmStatic
    fun fetchId(channel: Int, start: Long): String {
        return "rcu:$channel:$start"
    }

    /** The show of `r`, as it's recorded (or fetched). */
    @JvmStatic
    fun itemOf(r: Rec): LiveSchedule.Item {
        val it = LiveSchedule.Item()
        it.kind = LiveSchedule.RECORD
        it.ch = r.ch
        it.start = r.showStart()
        it.end = r.showEnd()
        it.title = r.title
        it.about = r.about
        return it
    }

    /** Missed recordings > by itself: what went wrong and the catch-up has, fetched (each once). */
    @JvmStatic
    fun fetchMissed(c: Context) {
        if (LiveOptions.missedShows(c) != LiveOptions.MISSED_FETCHES) return
        val now = System.currentTimeMillis()
        for (r in all(c)) {
            if (!trouble(r) || r.fetch || r.tries > 0 || !inCatchup(r.showStart(), r.showEnd(), r.ch!!.archive, now)) continue
            if (find(c, fetchId(r.ch!!.id, r.showStart())) != null) continue
            AppLog.w("live: a missed show, from the catch-up by itself")
            RecordService.fetch(c, itemOf(r))
        }
    }

    /** Out of Needs attention; what has nothing to play goes. */
    @JvmStatic
    fun dismiss(c: Context, id: String?) {
        LiveLock.run(c, Runnable {
            val r = find(c, id) ?: return@Runnable
            if (r.file == null || r.file!!.isEmpty() || !File(r.file!!).exists()) {
                delete(c, id)
                return@Runnable
            }
            r.dismissed = true
            put(c, r)
        })
    }

    /** A recording that never began: on the Recordings page, and a notice. */
    @JvmStatic
    fun missed(c: Context, it: LiveSchedule.Item, why: String, playlist: String?) {
        val r = Rec()
        r.playlist = (playlist ?: LivePlaylists.active(c)).toString()
        r.id = idOf(it.ch!!.id, it.start)
        r.ch = it.ch
        r.title = it.title
        r.about = it.about
        r.start = it.start
        r.end = it.end
        r.showEnd = it.end
        r.file = ""
        r.state = FAILED
        r.why = why
        put(c, r)
        tell(c, r, Ui.tr("Gravação perdida", "Recording missed"))
    }

    /** Takes it out, and its file. */
    @JvmStatic
    fun delete(c: Context, id: String?) {
        LiveLock.run(c) { deleteNow(c, id) }
    }

    private fun deleteNow(c: Context, id: String?) {
        synchronized(this) {
            val list = all(c)
            for (i in list.size - 1 downTo 0) {
                if (list[i].id!! != id) continue
                File(list[i].file).delete()
                LiveBreaks.fileFor(list[i].file).delete()
                list.removeAt(i)
            }
            save(c, list)
        }
    }

    /** The id of the recording of the show on channel `channel` from `start` (the show's own start). */
    @JvmStatic
    fun idOf(channel: Int, start: Long): String {
        return "rec:$channel:$start"
    }

    /** Whether anything is recording now. */
    @JvmStatic
    fun anyRecording(c: Context): Boolean {
        for (r in all(c)) if (RECORDING == r.state) return true
        return false
    }

    /** Whether the show on channel `channel` from `start` is being recorded now. */
    /** How many have been made since the Recordings page was last looked at. */
    @JvmStatic
    fun fresh(c: Context): Int {
        val sp = c.applicationContext.getSharedPreferences("live-recordings", Context.MODE_PRIVATE)
        val since = sp.getLong("looked", 0)
        if (since == 0L) looked(c)      // counted from now on, not all there ever were
        return if (since == 0L) 0 else freshOf(all(c), since)
    }

    @JvmStatic
    fun looked(c: Context) = c.applicationContext.getSharedPreferences("live-recordings", Context.MODE_PRIVATE).edit().putLong("looked", System.currentTimeMillis()).apply()

    /** Pure. */
    @JvmStatic
    fun freshOf(list: List<Rec>, since: Long): Int = list.count { it.state == DONE && it.end > since }

    @JvmStatic
    fun recording(c: Context, channel: Int, start: Long): Boolean {
        val id = idOf(channel, start)
        for (r in all(c)) if (RECORDING == r.state && r.id!! == id) return true
        return false
    }

    /** When the recordings last changed (the list follows). */
    @JvmStatic
    fun stamp(c: Context): Long {
        val f = index(c)
        return if (f.exists()) f.lastModified() * 31 + f.length() else 0
    }

    /** Where recordings go: the app's own storage on the TV (removed with the app). */
    /** The room the recordings take (their folder's files, a level down too). */
    @JvmStatic
    fun bytes(c: Context): Long {
        var n = 0L
        val files = folder(c).listFiles()
        var i = 0
        while (files != null && i < files.size) {
            if (files[i].isFile) {
                n += files[i].length()
                i++
                continue
            }
            val inner = files[i].listFiles()
            var j = 0
            while (inner != null && j < inner.size) n += inner[j++].length()
            i++
        }
        return n
    }

    /** Where recordings go, of the TV's own storage (first) and any drive after it: a missing drive is null. Pure. */
    @JvmStatic
    fun pick(places: List<File?>, drive: Boolean): File? {
        val own = if (places.isEmpty()) null else places[0]
        if (!drive) return own
        for (i in 1 until places.size) if (places[i] != null) return places[i]
        return own
    }

    /** Whether a USB drive is plugged in that recordings could go to. */
    @JvmStatic
    fun hasDrive(c: Context): Boolean {
        val places = c.getExternalFilesDirs("Recordings")
        for (i in 1 until places.size) if (places[i] != null) return true
        return false
    }

    @JvmStatic
    fun folder(c: Context): File {
        var dir = pick(listOf(*c.getExternalFilesDirs("Recordings")), LiveOptions.recordToDrive(c))
        if (dir == null) dir = File(c.filesDir, "recordings")
        dir.mkdirs()
        return dir
    }

    private fun save(c: Context, list: List<Rec>) {
        val a = JSONArray()
        try {
            for (r in list) a.put(r.json())
            Xtream.write(index(c), a.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the recordings")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save the recordings")
        }
    }

    private fun index(c: Context): File {
        return File(c.applicationContext.filesDir, "live-recordings.json")
    }
}
