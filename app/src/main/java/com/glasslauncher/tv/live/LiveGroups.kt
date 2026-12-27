package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Collections
import kotlin.math.min

/**
 * Your own groups of channels ("Football", across every country): categories made by hand, after Favorites and All
 * channels. Hold OK on a channel to put it in one. A group with no channels left is gone.
 */
internal object LiveGroups {
    @JvmStatic
    fun names(c: Context): MutableList<String> {
        synchronized(this) {
            val out = ArrayList<String>()
            val it = read(c).keys()
            while (it.hasNext()) out.add(it.next())
            Collections.sort(out, java.lang.String.CASE_INSENSITIVE_ORDER)
            return out
        }
    }

    @JvmStatic
    fun has(c: Context, group: String?, channel: Int): Boolean {
        synchronized(this) {
            val ids = read(c).optJSONArray(group)
            var i = 0
            while (ids != null && i < ids.length()) {
                if (ids.optInt(i) == channel) return true
                i++
            }
            return false
        }
    }

    @JvmStatic
    fun ids(c: Context, group: String?): MutableSet<Int> {
        synchronized(this) {
            val out = HashSet<Int>()
            val ids = read(c).optJSONArray(group)
            var i = 0
            while (ids != null && i < ids.length()) {
                out.add(ids.optInt(i))
                i++
            }
            return out
        }
    }

    /** When they last changed. */
    @JvmStatic
    fun stamp(c: Context): Long = file(c).lastModified()

    /** Puts the channel in the group, or takes it out; true when it's in now. */
    @JvmStatic
    fun toggle(c: Context, group: String?, channel: Int): Boolean {
        synchronized(this) {
            val all = read(c)
            val ids = all.optJSONArray(group)
            val out = JSONArray()
            var was = false
            var i = 0
            while (ids != null && i < ids.length()) {
                if (ids.optInt(i) == channel) was = true
                else out.put(ids.optInt(i))
                i++
            }
            if (!was) out.put(channel)
            try {
                if (out.length() == 0) all.remove(group)
                else all.put(group, out)
                Xtream.write(file(c), all.toString())
            } catch (e: IOException) {
                AppLog.w("live: couldn't save the groups")
            } catch (e: JSONException) {
                AppLog.w("live: couldn't save the groups")
            }
            return !was
        }
    }

    /** One of your groups, not the provider's. */
    fun isOne(cg: Xtream.Category): Boolean = cg.id?.startsWith("group:") ?: false

    /** The groups into the list, right after All channels. */
    @JvmStatic
    fun apply(c: Context, l: Xtream.Lineup) {
        val all = read(c)
        val hidden = LiveOptions.hiddenChannels(c)
        var at = min(2, l.categories.size)
        for (name in names(c)) {
            val ids = all.optJSONArray(name)
            val cg = Xtream.Category()
            cg.id = "group:$name"
            cg.name = name
            var i = 0
            while (ids != null && i < ids.length()) {
                val ch = l.find(ids.optInt(i))
                if (ch != null && !hidden.contains(ch.id)) cg.channels.add(ch)
                i++
            }
            if (!cg.channels.isEmpty()) l.categories.add(at++, cg)
        }
    }

    /** Channels the guide knows nothing about out of the categories (Favorites stays as you made it). No guide yet: all stay. Pure. */
    @JvmStatic
    fun onlyGuided(l: Xtream.Lineup, guided: Set<String>) {
        if (guided.isEmpty()) return
        for (i in l.categories.size - 1 downTo 1) {
            val list = l.categories[i].channels
            for (j in list.size - 1 downTo 0) {
                val epg = list[j].epg
                if (epg == null || !guided.contains(epg.lowercase())) list.removeAt(j)
            }
            if (i > 1 && list.isEmpty()) l.categories.removeAt(i)
        }
    }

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

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "live-groups.json")
}
