package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Titles to tell of once they're on (a title page's Tell me): the first time the guide has one, a reminder is set for
 * it and it's off this list. Not a follow (LiveFollow): that is about live events, and stays for good.
 */
internal object LiveTell {
    const val FILE = "live-tell.json"

    @JvmStatic
    fun all(c: Context): MutableList<String> {
        val out = ArrayList<String>()
        val f = file(c)
        if (!f.exists()) return out
        try {
            FileInputStream(f).use { input ->
                val a = JSONArray(Xtream.read(input))
                for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
        } catch (e: IOException) {
            AppLog.w("live: titles to tell of unreadable")
        } catch (e: JSONException) {
            AppLog.w("live: titles to tell of unreadable")
        }
        return out
    }

    fun has(c: Context, name: String): Boolean = all(c).any { LiveSearchRules.sameShow(it, name) }

    /** Background thread: it writes the file, and looks through the guide when it's a new one. */
    fun set(c: Context, name: String, on: Boolean) {
        LiveLock.run(c) {
            val list = all(c)
            list.removeAll { LiveSearchRules.sameShow(it, name) }
            if (on) list.add(name.jtrim())
            save(c, list)
        }
        LiveSeries.arm(c)
        if (on) sync(c)
    }

    /** Those the guide has now: a reminder for the first showing still to come. Background thread. */
    @JvmStatic
    fun sync(c: Context) {
        if (!LiveOptions.fullGuide(c)) return
        for (name in all(c)) {
            val soon = LiveHome.airingsOf(c, name, LiveHome.SHOWINGS)
            val now = System.currentTimeMillis()
            val a = next(soon, now) ?: continue
            if (!a.remind) LiveHome.toggle(c, a, true)
            LiveLock.run(c) { save(c, all(c).filterNot { LiveSearchRules.sameShow(it, name) }) }
            AppLog.w("tell: reminder at " + a.start)
        }
    }

    /** The one to remind of: the soonest that hasn't started. Pure. */
    fun next(list: List<LiveHome.Airing>, now: Long): LiveHome.Airing? = list.filter { it.start > now }.minByOrNull { it.start }

    private fun save(c: Context, list: List<String>) {
        try {
            Xtream.write(file(c), JSONArray(list).toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't save the titles to tell of")
        }
    }

    private fun file(c: Context): File = File(c.applicationContext.filesDir, FILE)
}
