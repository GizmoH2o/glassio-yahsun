package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.function.Function

/**
 * Which sources of a merged channel keep failing. Live moves on when a source fails, but only until the channel changes;
 * this remembers, so a channel doesn't start on the same bad source again and again. A few hours only: a source that
 * was bad this evening may be fine tomorrow. A source picked by hand is never passed over (Live.pickSource).
 */
internal object LiveReliability {
    private const val WINDOW_MS = 6 * 3600_000L
    private const val TIMES = 3
    private const val KEPT = 8

    private var troubles: HashMap<Int, LongArray>? = null

    /** Whether those failure times say to pass the source over for now. Pure. */
    @JvmStatic
    fun avoid(times: LongArray, now: Long): Boolean = recent(times, now).size >= TIMES

    /** The times still in the window, at most a handful. Pure. */
    @JvmStatic
    fun recent(times: LongArray, now: Long): LongArray {
        val kept = LongArray(times.size)
        var n = 0
        for (t in times) if (now - t < WINDOW_MS && n < KEPT) kept[n++] = t
        return kept.copyOf(n)
    }

    /** `pick` passing over `bad`; when that leaves nothing, `pick` as it is: a bad source beats no picture. Pure. */
    @JvmStatic
    fun choose(bad: Set<Int>, pick: Function<Set<Int>, Xtream.Channel?>): Xtream.Channel? {
        if (bad.isEmpty()) return pick.apply(bad)
        val out = pick.apply(bad)
        return out ?: pick.apply(HashSet())
    }

    /** The sources of `ch` to pass over now. */
    @JvmStatic
    fun bad(c: Context, ch: Xtream.Channel): MutableSet<Int> {
        synchronized(this) {
            val out = HashSet<Int>()
            if (ch.sources == null) return out
            val all = load(c)
            val now = System.currentTimeMillis()
            for (s in ch.sources) {
                val t = all[s.id]
                if (t != null && avoid(t, now)) out.add(s.id)
            }
            return out
        }
    }

    /** Whether source `id` is one to pass over now, as another process may have noted since. */
    @JvmStatic
    fun badNow(c: Context, id: Int): Boolean {
        synchronized(this) {
            troubles = null
            val t = load(c)[id]
            return t != null && avoid(t, System.currentTimeMillis())
        }
    }

    /** Source `id` failed just now. */
    @JvmStatic
    fun note(c: Context, id: Int) {
        synchronized(this) {
            val all = load(c)
            val now = System.currentTimeMillis()
            val had = all[id]
            val times = LongArray((had?.size ?: 0) + 1)
            times[0] = now
            if (had != null) System.arraycopy(had, 0, times, 1, had.size)
            all[id] = recent(times, now)
            save(c, all)
        }
    }

    /** All forgotten (the test broadcast's). */
    @JvmStatic
    fun clear(c: Context) {
        synchronized(this) {
            troubles = HashMap()
            file(c).delete()
        }
    }

    /** The failures, read once. */
    private fun load(c: Context): HashMap<Int, LongArray> {
        troubles?.let { return it }
        val all = HashMap<Int, LongArray>()
        troubles = all
        val f = file(c)
        if (!f.exists()) return all
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(Xtream.read(input))
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val a = o.getJSONArray(k)
                    val t = LongArray(a.length())
                    for (i in t.indices) t[i] = a.getLong(i)
                    all[Integer.parseInt(k)] = t
                }
            }
        } catch (ignored: IOException) {
        } catch (ignored: JSONException) {
        } catch (ignored: NumberFormatException) {
        }
        return all
    }

    private fun save(c: Context, all: Map<Int, LongArray>) {
        val o = JSONObject()
        try {
            for ((key, value) in all) {
                val a = JSONArray()
                for (t in value) a.put(t)
                o.put(key.toString(), a)
            }
        } catch (ignored: JSONException) {
        }
        val text = o.toString()
        val f = file(c)
        Thread({
            try {
                Xtream.write(f, text)
            } catch (ignored: IOException) {
            }
        }, "source-trouble").start()
    }

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "live-source-trouble.json")
}
