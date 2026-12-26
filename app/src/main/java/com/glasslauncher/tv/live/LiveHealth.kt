package com.glasslauncher.tv.live

import android.content.Context
import android.text.TextUtils
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Each channel's trouble (frozen, connected again, another source, couldn't play), kept a week in a small file
 * (live-health.json): the info bar marks a channel that just had some, and Settings > Stream health lists the
 * channels with the most, to tell the provider about.
 */
internal object LiveHealth {
    const val FROZE = 0
    const val RECONNECT = 1
    const val SWITCHED = 2
    const val FAILED = 3
    const val WAITED = 4
    /** What happens this soon after is the same stop (it froze, it connected again). */
    private const val SAME = 20_000L
    private const val KEEP = 7 * 24 * 3600_000L
    private const val PER_CHANNEL = 60
    private var all: JSONObject? = null

    /** A channel's week, added up. */
    class Entry {
        @JvmField var id = 0
        @JvmField var froze = 0
        @JvmField var reconnects = 0
        @JvmField var switched = 0
        @JvmField var failed = 0
        @JvmField var waited = 0
        @JvmField var stops = 0
        @JvmField var name: String = ""
        @JvmField var last = 0L

        fun total(): Int = stops
    }

    /** `kind` happened on `ch` just now (the file is written in the background). */
    @JvmStatic
    fun note(c: Context, ch: Xtream.Channel?, kind: Int) {
        if (testing) return
        if (ch == null) return
        val app = c.applicationContext
        val now = System.currentTimeMillis()
        synchronized(this) {
            val o = read(app)
            try {
                val key = ch.id.toString()
                var e = o.optJSONObject(key)
                if (e == null) {
                    e = JSONObject()
                    o.put(key, e)
                }
                e.put("name", ch.name)
                var ev = e.optJSONArray("ev")
                if (ev == null) {
                    ev = JSONArray()
                    e.put("ev", ev)
                }
                ev.put(JSONArray().put(now).put(kind))
                while (ev.length() > PER_CHANNEL) ev.remove(0)
            } catch (ignored: JSONException) {
            }
        }
        LiveSave.run { save(app) }
    }

    /** `ch`'s stream dropped and was joined on again unseen: not a stop, counted on its own. */
    @JvmStatic
    fun bridged(c: Context, ch: Xtream.Channel?) {
        if (ch != null) add(c, BRIDGED)
    }

    /** The home's own connection was down while a channel played: no channel's fault. */
    @JvmStatic
    fun homeDown(c: Context) = add(c, HOME)

    /** How often that was this week. */
    @JvmStatic
    fun bridgedWeek(c: Context): Int = count(c, BRIDGED)

    @JvmStatic
    fun homeWeek(c: Context): Int = count(c, HOME)

    private const val BRIDGED = "bridged"
    private const val HOME = "home"
    private const val PER_KIND = 500

    /** TestHook: drops made on purpose from now on (until Live TV goes) aren't counted. */
    @JvmField @Volatile var testing = false

    /** TestHook: these two counts start again, and what the tests did to the channels' goes (from `since` on). */
    @JvmStatic
    fun forgetTests(c: Context, since: Long) {
        val app = c.applicationContext
        synchronized(this) {
            read(app).remove(BRIDGED)
            read(app).remove(HOME)
            for (key in read(app).keys()) {
                val ev = read(app).optJSONObject(key)?.optJSONArray("ev") ?: continue
                for (i in ev.length() - 1 downTo 0) if ((ev.optJSONArray(i)?.optLong(0) ?: 0) >= since) ev.remove(i)
            }
        }
        LiveSave.run { save(app) }
    }

    /** These aren't a channel's (their key isn't a number: week() passes them over). */
    private fun add(c: Context, key: String) {
        if (testing) return
        val app = c.applicationContext
        synchronized(this) {
            val o = read(app)
            try {
                val e = o.optJSONObject(key) ?: JSONObject().put("ev", JSONArray()).also { o.put(key, it) }
                val ev = e.getJSONArray("ev")
                ev.put(JSONArray().put(System.currentTimeMillis()).put(0))
                while (ev.length() > PER_KIND) ev.remove(0)
            } catch (ignored: JSONException) {
            }
        }
        LiveSave.run { save(app) }
    }

    private fun count(c: Context, key: String): Int {
        synchronized(this) {
            val ev = read(c).optJSONObject(key)?.optJSONArray("ev") ?: return 0
            val from = System.currentTimeMillis() - KEEP
            return (0 until ev.length()).count { (ev.optJSONArray(it)?.optLong(0) ?: 0) >= from }
        }
    }

    /** How much trouble channel `id` had in the last `ms` (for the info bar). */
    @JvmStatic
    fun recent(c: Context, id: Int, ms: Long): Int {
        synchronized(this) {
            val e = read(c).optJSONObject(id.toString())
            val ev = e?.optJSONArray("ev") ?: return 0
            return stops(ev, System.currentTimeMillis() - ms)
        }
    }

    private fun stops(ev: JSONArray, from: Long): Int {
        val at = LongArray(ev.length())
        for (i in at.indices) at[i] = if (ev.optJSONArray(i) == null) 0 else ev.optJSONArray(i).optLong(0)
        return stops(at, from)
    }

    /** How many stops those moments are, from `from` on: what follows closely is one. Pure. */
    @JvmStatic
    fun stops(at: LongArray, from: Long): Int {
        var n = 0
        var last = -SAME - 1
        for (t in at) {
            if (t < from) continue
            if (n == 0 || t - last > SAME) n++
            last = t
        }
        return n
    }

    /** The channels with trouble this week, the most first. */
    @JvmStatic
    fun week(c: Context): MutableList<Entry> {
        synchronized(this) {
            val out = ArrayList<Entry>()
            val from = System.currentTimeMillis() - KEEP
            val o = read(c)
            val it = o.keys()
            while (it.hasNext()) {
                val key = it.next()
                val e = o.optJSONObject(key)
                val ev = e?.optJSONArray("ev") ?: continue
                val en = Entry()
                try {
                    en.id = Integer.parseInt(key)
                } catch (x: NumberFormatException) {
                    continue
                }
                en.name = e.optString("name")
                for (i in 0 until ev.length()) {
                    val one = ev.optJSONArray(i)
                    if (one == null || one.optLong(0) < from) continue
                    en.last = max(en.last, one.optLong(0))
                    when (one.optInt(1)) {
                        FROZE -> en.froze++
                        RECONNECT -> en.reconnects++
                        SWITCHED -> en.switched++
                        WAITED -> en.waited++
                        else -> en.failed++
                    }
                }
                en.stops = stops(ev, from)
                if (en.total() > 0) out.add(en)
            }
            Collections.sort(out) { a, b -> if (a.total() != b.total()) b.total() - a.total() else java.lang.Long.compare(b.last, a.last) }
            return out
        }
    }

    /** "3 freezes · 2 reconnects · 1 switch": what happened, in words. */
    @JvmStatic
    fun describe(e: Entry): String {
        val parts = ArrayList<String>()
        if (Ui.ru) {
            if (e.froze > 0) parts.add(Russian.count(e.froze.toLong(), "зависание", "зависания", "зависаний"))
            if (e.reconnects > 0) parts.add(Russian.count(e.reconnects.toLong(), "переподключение", "переподключения", "переподключений"))
            if (e.switched > 0) parts.add(Russian.count(e.switched.toLong(), "смена источника", "смены источника", "смен источника"))
            if (e.failed > 0) parts.add(Russian.count(e.failed.toLong(), "сбой", "сбоя", "сбоев"))
            if (e.waited > 0) parts.add(Russian.count(e.waited.toLong(), "ожидание", "ожидания", "ожиданий"))
            return TextUtils.join("  ·  ", parts)
        }
        if (e.waited > 0) parts.add(e.waited.toString() + if (e.waited == 1) Ui.tr(" espera", " wait") else Ui.tr(" esperas", " waits"))
        if (e.froze > 0) parts.add(e.froze.toString() + if (e.froze == 1) Ui.tr(" travada", " freeze") else Ui.tr(" travadas", " freezes"))
        if (e.reconnects > 0) parts.add(e.reconnects.toString() + if (e.reconnects == 1) Ui.tr(" reconexão", " reconnect") else Ui.tr(" reconexões", " reconnects"))
        if (e.switched > 0) parts.add(e.switched.toString() + if (e.switched == 1) Ui.tr(" troca de fonte", " source switch") else Ui.tr(" trocas de fonte", " source switches"))
        if (e.failed > 0) parts.add(e.failed.toString() + if (e.failed == 1) Ui.tr(" falha", " failure") else Ui.tr(" falhas", " failures"))
        return TextUtils.join("  ·  ", parts)
    }

    @JvmStatic
    fun clear(c: Context) {
        synchronized(this) {
            all = JSONObject()
            val app = c.applicationContext
            LiveSave.run { save(app) }
        }
    }

    /** Another playlist: its own week is read again. */
    @JvmStatic
    fun forget() {
        synchronized(this) { all = null }
    }

    /** The file, once (then kept in memory), without what's older than a week. */
    private fun read(c: Context): JSONObject {
        all?.let { return it }
        val made = JSONObject()
        all = made
        val f = file(c)
        if (!f.exists()) return made
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(Xtream.read(input))
                val from = System.currentTimeMillis() - KEEP
                val it = o.keys()
                while (it.hasNext()) {
                    val key = it.next()
                    val e = o.optJSONObject(key)
                    val ev = e?.optJSONArray("ev") ?: continue
                    val kept = JSONArray()
                    for (i in 0 until ev.length()) {
                        val one = ev.optJSONArray(i)
                        if (one != null && one.optLong(0) >= from) kept.put(one)
                    }
                    if (kept.length() > 0) made.put(key, JSONObject().put("name", e.optString("name")).put("ev", kept))
                }
            }
        } catch (ignored: IOException) {
        } catch (ignored: JSONException) {
        }
        return made
    }

    private fun save(c: Context) {
        val text: String
        synchronized(this) {
            text = read(c).toString()
        }
        try {
            Xtream.write(file(c), text)
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep the channels' health")
        }
    }

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "live-health.json")
}
