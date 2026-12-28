package com.glasslauncher.tv.live

import android.app.AlarmManager
import android.app.PendingIntent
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
 * Series: every airing of a show on a channel reminded or recorded (or only its new episodes). The rules are in a
 * small file; their airings in the next day and a half go into LiveSchedule as they show up in the guide: when a
 * rule is set, when Live TV loads that channel's guide, and every few hours by an alarm (ScheduleReceiver).
 * An airing cancelled by hand is skipped for good (the rule doesn't put it back).
 */
internal object LiveSeries {
    const val ACTION = "com.glasslauncher.tv.live.action.SERIES"
    private const val AHEAD = 36 * 3600_000L
    private const val EVERY = 3 * 3600_000L

    class Rule {
        @JvmField var kind: String? = null        // LiveSchedule.REMIND or RECORD
        @JvmField var ch: Xtream.Channel? = null
        @JvmField var title: String? = ""
        @JvmField var newOnly = false
        @JvmField val skip: MutableSet<Long> = HashSet()

        fun key(): String = kind + ":" + ch!!.id + ":" + Xtream.fold(title)

        fun matches(p: Xtream.Program): Boolean =
            (!newOnly || p.fresh) && !skip.contains(p.start) && Xtream.fold(p.title).equals(Xtream.fold(title))

        @Throws(JSONException::class)
        fun json(): JSONObject {
            val s = JSONArray()
            for (t in skip) s.put(t)
            return JSONObject().put("kind", kind).put("ch", Xtream.json(ch!!)).put("title", title).put("new", newOnly).put("skip", s)
        }

        companion object {
            @JvmStatic
            fun of(o: JSONObject): Rule? {
                val ch = o.optJSONObject("ch") ?: return null
                val r = Rule()
                r.kind = o.optString("kind")
                r.ch = Xtream.channel(ch)
                r.title = o.optString("title")
                r.newOnly = o.optBoolean("new")
                val s = o.optJSONArray("skip")
                val old = System.currentTimeMillis() - 24 * 3600_000L
                var i = 0
                while (s != null && i < s.length()) {
                    if (s.optLong(i) > old) r.skip.add(s.optLong(i))
                    i++
                }
                return r
            }
        }
    }

    private var cache: List<Rule>? = null
    private var cacheStamp = -1L

    /** The rules (read again only when the file changed: Live TV asks on every channel's guide). */
    @JvmStatic
    fun all(c: Context): MutableList<Rule> {
        synchronized(this) {
            val f = file(c)
            val stamp = if (f.exists()) f.lastModified() * 31 + f.length() else 0
            val had = cache
            if (had != null && stamp == cacheStamp) return ArrayList(had)
            val out = ArrayList<Rule>()
            if (f.exists()) {
                try {
                    FileInputStream(f).use { input ->
                        val a = JSONArray(Xtream.read(input))
                        for (i in 0 until a.length()) {
                            val o = a.optJSONObject(i)
                            val r = if (o == null) null else Rule.of(o)
                            if (r != null) out.add(r)
                        }
                    }
                } catch (e: IOException) {
                    AppLog.w("live: series unreadable")
                } catch (e: JSONException) {
                    AppLog.w("live: series unreadable")
                }
            }
            cache = out
            cacheStamp = stamp
            return ArrayList(out)
        }
    }

    @JvmStatic
    fun find(c: Context, kind: String?, channel: Int, title: String?): Rule? {
        synchronized(this) {
            val key = kind + ":" + channel + ":" + Xtream.fold(title)
            for (r in all(c)) if (r.key() == key) return r
            return null
        }
    }

    /** Sets the rule, and its airings already in the guide (a background thread). */
    @JvmStatic
    fun add(c: Context, rule: Rule) {
        val app = c.applicationContext
        LiveLock.run(app) {
            synchronized(LiveSeries) {
                val list = all(app)
                for (i in list.size - 1 downTo 0) if (list[i].key() == rule.key()) list.removeAt(i)
                list.add(rule)
                save(app, list)
            }
        }
        arm(app)
        Thread({ sync(app) }, "series").start()
    }

    /** Takes the rule out, with its airings still to come. */
    @JvmStatic
    fun remove(c: Context, rule: Rule) {
        LiveLock.run(c) {
            synchronized(LiveSeries) {
                val list = all(c)
                for (i in list.size - 1 downTo 0) if (list[i].key() == rule.key()) list.removeAt(i)
                save(c, list)
            }
        }
        for (it in LiveSchedule.all(c)) {
            if (rule.key() == it.series) LiveSchedule.remove(c, it.key())
        }
    }

    /** An airing the rule put in, cancelled by hand: the rule leaves it out from now on. */
    @JvmStatic
    fun skip(c: Context, it: LiveSchedule.Item) {
        if (it.series != null) LiveLock.run(c) { skipNow(c, it) }
    }

    /** A cancelled one is back. */
    @JvmStatic
    fun unskip(c: Context, it: LiveSchedule.Item) {
        if (it.series == null) return
        LiveLock.run(c) {
            synchronized(LiveSeries) {
                val list = all(c)
                for (r in list) if (r.key() == it.series) r.skip.remove(it.start)
                save(c, list)
            }
        }
    }

    private fun skipNow(c: Context, it: LiveSchedule.Item) {
        synchronized(this) {
            val list = all(c)
            for (r in list) if (r.key() == it.series) r.skip.add(it.start)
            save(c, list)
        }
    }

    /** A channel's programs just loaded (Live TV's guide): its rules' airings into the schedule. */
    @JvmStatic
    fun match(c: Context, ch: Xtream.Channel, programs: List<Xtream.Program>?) {
        if (programs == null || programs.isEmpty()) return
        val now = System.currentTimeMillis()
        for (r in all(c)) {
            if (r.ch!!.id != ch.id) continue
            LiveSchedule.dropMoved(c, ch.id, r.key(), programs)
            for (p in programs) {
                if (p.start <= now || p.start > now + AHEAD || !r.matches(p)) continue
                if (LiveSchedule.has(c, r.kind, ch.id, p.start)) continue
                val it = LiveSchedule.Item()
                it.kind = r.kind
                it.ch = r.ch
                it.start = p.start
                it.end = p.end
                it.title = p.title
                it.about = p.about
                it.series = r.key()
                LiveSchedule.add(c, it)
                AppLog.w("series: " + r.kind + " " + ch.id + " at " + p.start)
            }
        }
    }

    /** Every rule's channel's guide (the full one, else the provider's), matched. Background thread. */
    @JvmStatic
    fun sync(c: Context) {
        val rules = all(c)
        if (rules.isEmpty()) return
        val now = System.currentTimeMillis()
        val done = HashSet<Int>()
        for (r in rules) {
            val ch = r.ch!!
            if (!done.add(ch.id)) continue
            var list: List<Xtream.Program>? = null
            if (LiveOptions.fullGuide(c) && ch.epg != null && !ch.epg!!.isEmpty()) {
                list = XmltvStore.programs(c, ch.epg, now, now + AHEAD)
            }
            if (list == null || list.isEmpty()) {
                list = try {
                    Xtream.programs(c, ch.id, 40)
                } catch (e: IOException) {
                    AppLog.w("series: no guide for " + ch.id + ": " + e.message)
                    Collections.emptyList()
                } catch (e: RuntimeException) {
                    AppLog.w("series: no guide for " + ch.id + ": " + e.message)
                    Collections.emptyList()
                }
            }
            match(c, ch, list)
        }
    }

    /** The alarm every few hours while there are rules (set again after a restart or an update). */
    @JvmStatic
    fun arm(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager? ?: return
        val i = Intent(c, ScheduleReceiver::class.java).setAction(ACTION)
        val pi = PendingIntent.getBroadcast(c, 0x5e41e5, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (all(c).isEmpty() && LiveFollow.all(c).isEmpty() && LiveTell.all(c).isEmpty()) am.cancel(pi)       // nothing to look for
        else am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + EVERY, EVERY, pi)
    }

    private fun save(c: Context, list: List<Rule>) {
        val a = JSONArray()
        try {
            for (r in list) a.put(r.json())
            val f = file(c)
            Xtream.write(f, a.toString())
            cache = ArrayList(list)      // the file's time is to the second: two saves in one would look alike
            cacheStamp = f.lastModified() * 31 + f.length()
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the series")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't save the series")
        }
    }

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "live-series.json")
}
