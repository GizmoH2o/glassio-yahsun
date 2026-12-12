package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.TimeZone

/**
 * How long each channel was watched, a day at a time, the last 30 days: what Suggest favorites goes by. Each profile's
 * own, on this TV only; nothing is counted with that off. A channel counts from 2 minutes on, so zapping doesn't.
 */
internal object LiveWatchTime {
    const val FILE = "live-watch.json"
    const val DAYS = 30
    const val MIN_SECONDS = 120

    /** What to add after `step` more seconds on a channel watched `session` seconds by now (with them). Pure. */
    @JvmStatic
    fun counts(session: Int, step: Int): Int {
        if (session < MIN_SECONDS) return 0
        return if (session - step < MIN_SECONDS) session else step
    }

    /** `all` ({channel: {day: seconds}}) with `seconds` more for `channel` on `day`, without days too old. Pure. */
    @JvmStatic
    @Throws(JSONException::class)
    fun add(all: JSONObject, channel: Int, day: Long, seconds: Int) {
        val key = channel.toString()
        var c = all.optJSONObject(key)
        if (c == null) {
            c = JSONObject()
            all.put(key, c)
        }
        c.put(day.toString(), c.optInt(day.toString()) + seconds)
        val it = all.keys()
        while (it.hasNext()) {
            val one = all.optJSONObject(it.next()) ?: continue
            val old = ArrayList<String>()
            val d = one.keys()
            while (d.hasNext()) {
                val k = d.next()
                if (java.lang.Long.parseLong(k) <= day - DAYS) old.add(k)
            }
            for (k in old) one.remove(k)
            if (one.length() == 0) it.remove()
        }
    }

    /** Seconds by channel, all its days. Pure. */
    @JvmStatic
    fun totals(all: JSONObject): MutableMap<Int, Int> {
        val out = HashMap<Int, Int>()
        val it = all.keys()
        while (it.hasNext()) {
            val key = it.next()
            val c = all.optJSONObject(key)
            var n = 0
            if (c != null) {
                val d = c.keys()
                while (d.hasNext()) n += c.optInt(d.next())
            }
            try {
                if (n > 0) out[Integer.parseInt(key)] = n
            } catch (ignored: NumberFormatException) {
            }
        }
        return out
    }

    private fun today(): Long {
        val now = System.currentTimeMillis()
        return (now + TimeZone.getDefault().getOffset(now)) / (24 * 3600_000L)
    }

    private fun file(c: Context): File = File(c.applicationContext.filesDir, FILE)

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

    @JvmStatic
    fun totals(c: Context): MutableMap<Int, Int> = totals(read(c))

    /** Background thread. */
    @JvmStatic
    fun add(c: Context, channel: Int, seconds: Int) {
        LiveLock.run(c) {
            try {
                val all = read(c)
                add(all, channel, today(), seconds)
                Xtream.write(file(c), all.toString())
            } catch (e: IOException) {
                AppLog.w("live: watch time: " + e.message)
            } catch (e: JSONException) {
                AppLog.w("live: watch time: " + e.message)
            } catch (e: RuntimeException) {
                AppLog.w("live: watch time: " + e.message)
            }
        }
    }

    @JvmStatic
    fun clear(c: Context) {
        file(c).delete()
    }
}
