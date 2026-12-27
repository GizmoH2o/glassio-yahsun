package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Channels renamed and renumbered by hand (TiviMate's, Sky's numbers): by the provider's channel id, in a small file,
 * put on the list each time it loads (a refresh keeps them). Taking an edit out brings the provider's name or
 * number back with the next load.
 */
internal object LiveChannelEdits {
    /** The edits on every channel of the list (each category's copy), in place. */
    @JvmStatic
    fun apply(c: Context, l: Xtream.Lineup) {
        val all = peek(c)
        if (all.length() == 0) return
        for (cg in l.categories) {
            for (ch in cg.channels) {
                val e = all.optJSONObject(ch.id.toString()) ?: continue
                val name = e.optString("name", "")
                if (!name.isEmpty()) {
                    ch.name = name
                    ch.key = Xtream.fold(name)
                }
                val num = e.optInt("num", 0)
                if (num > 0) ch.num = num
                val epg = e.optString("epg", "")
                if (!epg.isEmpty()) ch.epg = epg      // the guide chosen by hand: before (and over) matching by name
            }
        }
    }

    /** What the edits change with. */
    @JvmStatic
    fun stamp(c: Context): Long {
        val f = file(c)
        return f.lastModified() * 31 + f.length()
    }

    /** Whether its name or number was changed by hand. */
    @JvmStatic
    fun edited(c: Context, id: Int): Boolean {
        val e = peek(c).optJSONObject(id.toString())
        return e != null && (e.has("name") || e.has("num"))
    }

    /** The guide ID chosen by hand ("" none: the playlist's, or found by name). */
    @JvmStatic
    fun guide(c: Context, id: Int): String {
        val e = peek(c).optJSONObject(id.toString())
        return if (e == null) "" else e.optString("epg", "")
    }

    @JvmStatic
    fun setGuide(c: Context, id: Int, epg: String) {
        synchronized(this) {
            edit(c, id, "epg", epg.jtrim().lowercase())
        }
    }

    /** The channels whose guide was chosen by hand (matching by name leaves them be). */
    @JvmStatic
    fun guided(c: Context): MutableSet<Int> {
        val out = HashSet<Int>()
        val all = peek(c)
        val it = all.keys()
        while (it.hasNext()) {
            val k = it.next()
            val e = all.optJSONObject(k)
            if (e == null || e.optString("epg", "").isEmpty()) continue
            try {
                out.add(Integer.parseInt(k))
            } catch (ignored: NumberFormatException) {
            }
        }
        return out
    }

    /** The guide found again on its own (the playlist's, or by name). */
    @JvmStatic
    fun clearGuide(c: Context, id: Int) {
        synchronized(this) {
            remove(c, id, "epg")
        }
    }

    /** Every guide chosen by hand, gone (Settings › Guides chosen by hand). */
    @JvmStatic
    fun clearGuides(c: Context) {
        synchronized(this) {
            val all = read(c)       // read and written once, however many there are
            for (id in guided(c)) {
                val e = all.optJSONObject(id.toString()) ?: continue
                e.remove("epg")
                if (e.length() == 0) all.remove(id.toString())
            }
            save(c, all)
        }
    }

    @JvmStatic
    fun setName(c: Context, id: Int, name: String?) {
        synchronized(this) {
            edit(c, id, "name", name)
        }
    }

    @JvmStatic
    fun setNumber(c: Context, id: Int, num: Int) {
        synchronized(this) {
            edit(c, id, "num", num)
        }
    }

    /** The provider's name and number again (a guide chosen by hand stays). */
    @JvmStatic
    fun clear(c: Context, id: Int) {
        synchronized(this) {
            remove(c, id, "name")
            remove(c, id, "num")
        }
    }

    private fun remove(c: Context, id: Int, field: String) {
        val all = read(c)
        val e = all.optJSONObject(id.toString()) ?: return
        e.remove(field)
        if (e.length() == 0) all.remove(id.toString())
        save(c, all)
    }

    private fun edit(c: Context, id: Int, field: String, value: Any?) {
        val all = read(c)
        try {
            var e = all.optJSONObject(id.toString())
            if (e == null) e = JSONObject()
            e.put(field, value)
            all.put(id.toString(), e)
        } catch (ignored: JSONException) {
        }
        save(c, all)
    }

    private var cached: JSONObject? = null
    private var cachedStamp = -1L
    private var cachedLength = -1L

    /**
     * The edits to look at (not to change): kept in memory and read again only when the file changed (its time or
     * size: the home screen's process writes it too, syncing with other TVs). Settings' rows ask each time they draw.
     */
    private fun peek(c: Context): JSONObject {
        synchronized(this) {
            val f = file(c)
            val stamp = f.lastModified()
            val length = f.length()
            var now = cached
            if (now == null || stamp != cachedStamp || length != cachedLength) {
                now = read(c)
                cached = now
                cachedStamp = stamp
                cachedLength = length
            }
            return now
        }
    }

    /** A fresh copy from the file, to change and save. */
    private fun read(c: Context): JSONObject {
        val f = file(c)
        if (!f.exists()) return JSONObject()
        return try {
            FileInputStream(f).use { input -> JSONObject(Xtream.read(input)) }
        } catch (e: IOException) {
            JSONObject()
        } catch (e: JSONException) {
            JSONObject()
        }
    }

    private fun save(c: Context, all: JSONObject) {
        try {
            Xtream.write(file(c), all.toString())
            synchronized(this) {
                cached = null      // read again next time
            }
        } catch (e: IOException) {
            AppLog.w("live: couldn't save a channel's name or number")
        }
    }

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "live-channel-edits.json")
}
