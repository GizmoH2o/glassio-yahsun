package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/** What's known of a season's episodes besides the provider's list: TMDB's stills, names, lengths and stories, in the TV's language. */
internal object VodSeason {
    class Fact(@JvmField val name: String, @JvmField val plot: String, @JvmField val minutes: Int, @JvmField val still: String, @JvmField val date: String)

    private val io = Executors.newSingleThreadExecutor()
    /** By series and season; kept for the sitting. */
    private val known = object : LinkedHashMap<String, Map<Int, Fact>>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Map<Int, Fact>>): Boolean = size > 30
    }

    /** By number; null: not asked yet, or not answered. */
    fun known(tmdb: Int, season: Int): Map<Int, Fact>? = synchronized(known) { known["$tmdb:$season"] }

    /** Asks for it unless it's known; [got] runs on a background thread when it came. */
    fun ask(c: Context, tmdb: Int, season: Int, got: () -> Unit) {
        val key = Prefs.tmdbKey(c)
        if (tmdb <= 0 || key.isEmpty() || known(tmdb, season) != null) return
        val path = "/tv/$tmdb/season/$season?language=" + Recs.lang()
        io.execute {
            if (known(tmdb, season) == null) try {
                val m = facts(LiveArt.get(key, path))
                synchronized(known) { known["$tmdb:$season"] = m }
            } catch (e: IOException) {
                return@execute      // the provider's own words and pictures stay
            } catch (e: JSONException) {
                return@execute
            }
            got()
        }
    }

    /** Pure. */
    fun facts(o: JSONObject): Map<Int, Fact> {
        val a = o.optJSONArray("episodes")
        val out = HashMap<Int, Fact>()
        fun text(e: JSONObject, k: String) = if (e.isNull(k)) "" else e.optString(k).trim()
        for (i in 0 until (a?.length() ?: 0)) {
            val e = a!!.optJSONObject(i) ?: continue
            val still = text(e, "still_path")
            out[e.optInt("episode_number", -1)] = Fact(text(e, "name"), text(e, "overview"), e.optInt("runtime"),
                if (still.isEmpty()) "" else "https://image.tmdb.org/t/p/w500$still", text(e, "air_date"))
        }
        return out
    }
}
