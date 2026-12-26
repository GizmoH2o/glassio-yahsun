package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Where each thing played on demand was left, on this TV: written by the player as it goes, read by all of Glassio's
 * processes (Continue Watching's own are read too, for what was watched elsewhere). The last 400.
 */
object VodPlaces {
    /** `at` -1: only the share watched is known. `done`: to its end. */
    class Place(@JvmField val at: Long, @JvmField val length: Long, @JvmField val percent: Int, @JvmField val time: Long, @JvmField val done: Boolean)

    private const val MOST = 400

    private fun file(c: Context) = File(c.applicationContext.filesDir, "vod-places.json")

    private fun read(c: Context): JSONObject = try {
        JSONObject(file(c).readText())
    } catch (e: IOException) {
        JSONObject()
    } catch (e: JSONException) {
        JSONObject()
    }

    /** Live TV's process alone. */
    @JvmStatic
    @Synchronized
    fun save(c: Context, key: String, at: Long, length: Long, done: Boolean) {
        val o = read(c)
        o.put(key, JSONArray().put(at).put(length).put(System.currentTimeMillis()).put(if (done) 1 else 0))
        if (o.length() > MOST) {
            val oldest = o.keys().asSequence().sortedBy { o.optJSONArray(it)?.optLong(2) ?: 0 }.take(o.length() - MOST).toList()
            for (k in oldest) o.remove(k)
        }
        try {
            val t = File(file(c).path + ".new")
            t.writeText(o.toString())
            if (!t.renameTo(file(c))) t.delete()
        } catch (e: IOException) {
            AppLog.w("on demand: the place isn't kept: " + e.javaClass.simpleName)
        }
    }

    /** Every place kept here, by VodPlay.key (one read for a whole season). */
    @JvmStatic
    fun all(c: Context): Map<String, Place> {
        val o = read(c)
        val out = HashMap<String, Place>()
        for (k in o.keys()) {
            val a = o.optJSONArray(k) ?: continue
            out[k] = Place(a.optLong(0), a.optLong(1), VodPlay.percent(a.optLong(0), a.optLong(1)), a.optLong(2), a.optInt(3) == 1)
        }
        return out
    }

    /** The places kept here, and Continue Watching's of that series where it's newer (or the only one). */
    @JvmStatic
    fun every(c: Context, p: VodPlay): Map<String, Place> {
        val out = HashMap(all(c))
        if (p.imdb.isNotEmpty()) for (o in entries(c)) if (o.optString("imdb") == p.imdb) {
            val key = VodPlay.key(true, p.imdb, p.tmdb, p.name, o.optInt("s"), o.optInt("e"))
            newest(out[key], Place(-1, 0, o.optInt("p"), o.optLong("at"), false))?.let { out[key] = it }
        }
        return out
    }

    /** Where to go on with it: this TV's own place, or Continue Watching's when that's newer. */
    @JvmStatic
    fun of(c: Context, p: VodPlay): Place? = newest(all(c)[p.key()], elsewhere(c, p.imdb, p.season, p.episode))

    /** Pure. */
    @JvmStatic
    fun newest(here: Place?, there: Place?): Place? =
        if (here == null || there == null) here ?: there
        // The accounts keep a play from here too, a little later than it was: the exact place is this one.
        else if (there.time > here.time + 120_000 && Math.abs(there.percent - here.percent) > 1) there else here

    /** The episode of a series watched last {season, episode}, and whether that one's over; null: none was. */
    @JvmStatic
    fun last(c: Context, p: VodPlay): Pair<IntArray, Boolean>? {
        val id = VodPlay.key(true, p.imdb, p.tmdb, p.name, 0, 0).removeSuffix(":0:0") + ":"
        val here = all(c).entries.filter { it.key.startsWith(id) }.maxByOrNull { it.value.time }
        val there = entries(c).filter { it.optString("imdb") == p.imdb && p.imdb.isNotEmpty() }.maxByOrNull { it.optLong("at") }
        if (there != null && (here == null || there.optLong("at") > here.value.time + 120_000))
            return intArrayOf(there.optInt("s"), there.optInt("e")) to (there.optInt("p") >= VodPlay.FINISHED)
        if (here == null) return null
        val se = here.key.removePrefix(id).split(':').map { it.toIntOrNull() ?: 0 }
        return if (se.size != 2) null else intArrayOf(se[0], se[1]) to (here.value.done || here.value.percent >= VodPlay.FINISHED)
    }

    /** Continue Watching's titles, as Home keeps them. */
    @Suppress("DEPRECATION")
    private fun entries(c: Context): List<JSONObject> = try {
        val a = JSONArray(c.applicationContext.getSharedPreferences("glass_cw", Context.MODE_MULTI_PROCESS).getString("entries", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    } catch (e: JSONException) {
        emptyList()
    }

    private fun elsewhere(c: Context, imdb: String, season: Int, episode: Int): Place? {
        if (imdb.isEmpty()) return null
        val o = entries(c).firstOrNull { it.optString("imdb") == imdb && it.optInt("s") == season && it.optInt("e") == episode } ?: return null
        return Place(-1, 0, o.optInt("p"), o.optLong("at"), false)
    }
}
