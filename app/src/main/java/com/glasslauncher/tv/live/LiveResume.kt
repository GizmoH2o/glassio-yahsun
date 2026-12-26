package com.glasslauncher.tv.live

import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.net.Uri
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min

/**
 * A past program (catch-up, Start over) left before its end goes into Continue Watching: Android's Watch Next list,
 * which Glassio's home screen (and Google's) shows, with how far it got; OK there opens it in Live TV right where it
 * was. Finished, or barely started, it leaves the list. Background thread (the TV's provider is a database).
 */
internal object LiveResume {
    /** Under this, it wasn't really watched; over this share of it, it's done. */
    private const val MIN_MS = 60_000L
    private const val DONE = 0.95f

    /** Its place while it plays: in Live TV's own list only (Watch Next gets it when it's left). Background thread. */
    @JvmStatic
    fun playing(c: Context, ch: Xtream.Channel, p: Xtream.Program, position: Long, length: Long) {
        val total = if (length > 0) length else p.end - p.start
        if (position >= MIN_MS && (total <= 0 || position < total * DONE)) keep(c, ch, p, position, total)
    }

    /** Where the program got to: kept in Continue Watching, or taken out (finished or barely started). */
    @JvmStatic
    fun left(c: Context, ch: Xtream.Channel?, p: Xtream.Program?, position: Long, length: Long) {
        if (ch == null || p == null) return
        val total = if (length > 0) length else p.end - p.start
        if (position < MIN_MS || (total > 0 && position >= total * DONE)) {
            AppLog.w("live: not in Continue Watching (" + position / 1000 + " s of " + total / 1000 + " s)")
            remove(c, ch, p)
            return
        }
        keep(c, ch, p, position, total)
        val v = ContentValues()
        v.put(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
        v.put(TvContract.WatchNextPrograms.COLUMN_TYPE, TvContract.WatchNextPrograms.TYPE_TV_EPISODE)
        v.put(TvContract.WatchNextPrograms.COLUMN_TITLE, if (p.title.isEmpty()) ch.name else p.title)
        v.put(TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, ch.name + (if (p.about.isEmpty()) "" else " · " + p.about))
        val art = if (!p.icon.isEmpty()) p.icon else ch.logo
        if (art != null && !art.isEmpty()) {
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, art)
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, TvContract.WatchNextPrograms.ASPECT_RATIO_16_9)
        }
        v.put(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, min(Int.MAX_VALUE.toLong(), position).toInt())
        v.put(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS, min(Int.MAX_VALUE.toLong(), total).toInt())
        v.put(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, System.currentTimeMillis())
        v.put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, id(ch, p))
        v.put(TvContract.WatchNextPrograms.COLUMN_CONTENT_ID, id(ch, p))
        v.put(TvContract.WatchNextPrograms.COLUMN_INTENT_URI, intent(c, ch, p, position).toUri(Intent.URI_INTENT_SCHEME))
        // The TV's provider takes no selection: each entry is updated by its own row, kept here by the program's id.
        synchronized(this) {
            try {
                val rows = rows(c)
                val row = rows.optLong(id(ch, p), -1)
                val n = if (row < 0) 0 else c.contentResolver.update(TvContract.buildWatchNextProgramUri(row), v, null, null)
                if (n == 0) {      // new, or taken out of Continue Watching meanwhile
                    val added = c.contentResolver.insert(TvContract.WatchNextPrograms.CONTENT_URI, v)
                    if (added != null) rows.put(id(ch, p), ContentUris.parseId(added))
                    saveRows(c, rows)
                }
                AppLog.w("live: in Continue Watching at " + position / 1000 + " s of " + total / 1000 + " s" + (if (n == 0) " (new)" else ""))
            } catch (e: RuntimeException) {
                AppLog.w("live: couldn't keep it in Continue Watching: " + e.message)
            } catch (e: JSONException) {
                AppLog.w("live: couldn't keep it in Continue Watching: " + e.message)
            }
        }
    }

    @JvmStatic
    fun remove(c: Context, ch: Xtream.Channel, p: Xtream.Program) {
        synchronized(this) {
            val rows = rows(c)
            val row = rows.optLong(id(ch, p), -1)
            if (row < 0) {      // kept as it played, never left partway
                forget(c, ch, p)
                return
            }
            try {
                c.contentResolver.delete(TvContract.buildWatchNextProgramUri(row), null, null)
            } catch (ignored: RuntimeException) {
            }
            rows.remove(id(ch, p))
            saveRows(c, rows)
        }
        forget(c, ch, p)
    }

    // MARK: - Live TV's own list (its Home's Continue watching row), the newest first

    /** A program left before its end: its channel's id, the program, where it got to, how long it is. */
    class Entry {
        @JvmField var channel = 0
        @JvmField val program = Xtream.Program()
        @JvmField var position = 0L
        @JvmField var length = 0L
        @JvmField var at = 0L
    }

    private const val KEEP = 20

    @JvmStatic
    fun entries(c: Context): MutableList<Entry> {
        synchronized(this) {
            val out = ArrayList<Entry>()
            val a = list(c)
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val e = Entry()
                e.channel = o.optInt("ch")
                e.program.start = o.optLong("start")
                e.program.end = o.optLong("end")
                e.program.title = o.optString("title")
                e.program.about = o.optString("about")
                e.program.icon = o.optString("icon")
                e.position = o.optLong("pos")
                e.length = o.optLong("len")
                e.at = o.optLong("at")
                out.add(e)
            }
            return out
        }
    }

    /** Whether the channel's catch-up (`archiveDays`, 0: none) still reaches the program, with a little to spare. */
    @JvmStatic
    fun canCarryOn(e: Entry, archiveDays: Int, now: Long): Boolean =
        archiveDays > 0 && e.program.start > now - archiveDays * 24 * 3600_000L + 3600_000L

    /** Opens the program in `ch` left partway that started at `start` where it was left; null when it isn't in the list. */
    @JvmStatic
    fun resumeIntent(c: Context, ch: Xtream.Channel?, start: Long): Intent? {
        if (ch == null) return null
        for (e in entries(c)) if (e.channel == ch.id && e.program.start == start) return intent(c, ch, e.program, e.position)
        return null
    }

    /** Where each program left partway got to, by "channel id:its start": {position, length} (the guide asks Resume?). */
    @JvmStatic
    fun positions(c: Context): MutableMap<String, LongArray> {
        synchronized(this) {
            val out = HashMap<String, LongArray>()
            for (e in entries(c)) out[e.channel.toString() + ":" + e.program.start] = longArrayOf(e.position, e.length)
            return out
        }
    }

    private fun keep(c: Context, ch: Xtream.Channel, p: Xtream.Program, position: Long, length: Long) {
        synchronized(this) {
            try {
                val a = list(c)
                val out = JSONArray()
                out.put(JSONObject().put("ch", ch.id).put("start", p.start).put("end", p.end).put("title", p.title)
                    .put("about", p.about).put("icon", p.icon).put("pos", position).put("len", length)
                    .put("at", System.currentTimeMillis()))
                var i = 0
                while (i < a.length() && out.length() < KEEP) {
                    val o = a.optJSONObject(i)
                    if (o != null && !(o.optInt("ch") == ch.id && o.optLong("start") == p.start)) out.put(o)
                    i++
                }
                saveList(c, out)
            } catch (ignored: JSONException) {
            }
        }
    }

    private fun forget(c: Context, ch: Xtream.Channel, p: Xtream.Program) {
        synchronized(this) {
            val a = list(c)
            val out = JSONArray()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i)
                if (o != null && !(o.optInt("ch") == ch.id && o.optLong("start") == p.start)) out.put(o)
            }
            if (out.length() != a.length()) saveList(c, out)
        }
    }

    private fun list(c: Context): JSONArray {
        val f = File(c.filesDir, "live-resume.json")
        if (!f.exists()) return JSONArray()
        return try {
            FileInputStream(f).use { input ->
                val b = ByteArray(min(f.length(), (1 shl 20).toLong()).toInt())
                val n = input.read(b)
                JSONArray(String(b, 0, max(0, n), StandardCharsets.UTF_8))
            }
        } catch (e: IOException) {
            JSONArray()
        } catch (e: JSONException) {
            JSONArray()
        }
    }

    private fun saveList(c: Context, a: JSONArray) {
        // Beside it, then in its place: cut off halfway it would be no list at all.
        val f = File(c.filesDir, "live-resume.json")
        val next = File(c.filesDir, "live-resume.json.tmp")
        try {
            FileOutputStream(next).use { out ->
                out.write(a.toString().toByteArray(StandardCharsets.UTF_8))
                out.fd.sync()
            }
        } catch (e: IOException) {
            return
        }
        if (!next.renameTo(f)) AppLog.w("live: couldn't keep where the past shows were left")
    }

    /** Which Watch Next row is which program's (a small file: these come and go). */
    private fun rows(c: Context): JSONObject {
        val f = File(c.filesDir, "live-watch-next.json")
        if (!f.exists()) return JSONObject()
        return try {
            FileInputStream(f).use { input ->
                val b = ByteArray(min(f.length(), (1 shl 20).toLong()).toInt())
                val n = input.read(b)
                JSONObject(String(b, 0, max(0, n), StandardCharsets.UTF_8))
            }
        } catch (e: IOException) {
            JSONObject()
        } catch (e: JSONException) {
            JSONObject()
        }
    }

    private fun saveRows(c: Context, rows: JSONObject) {
        try {
            Xtream.write(File(c.filesDir, "live-watch-next.json"), rows.toString())
        } catch (ignored: IOException) {
        }
    }

    /** One entry per program: the channel and when it started. */
    private fun id(ch: Xtream.Channel, p: Xtream.Program): String = "zero-live:" + ch.id + ":" + p.start

    /** Opens Live TV on the program, at `position`. */
    internal fun intent(c: Context, ch: Xtream.Channel, p: Xtream.Program, position: Long): Intent {
        return Intent().setComponent(ComponentName(c, Live::class.java))
            .setData(Uri.parse("zero-live://resume/" + ch.id + "/" + p.start))     // a distinct intent per program
            .putExtra(Live.EXTRA_RESUME_CHANNEL, ch.id)
            .putExtra(Live.EXTRA_RESUME_START, p.start)
            .putExtra(Live.EXTRA_RESUME_END, p.end)
            .putExtra(Live.EXTRA_RESUME_TITLE, p.title)
            .putExtra(Live.EXTRA_RESUME_AT, position)
            .putExtra(Live.EXTRA_PLAYLIST, LivePlaylists.active(c))      // another one in use by then: that number is another channel's
    }
}
