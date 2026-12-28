package com.glasslauncher.tv.live

import android.content.Context
import com.glasslauncher.tv.data.TitlePeople
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors

/** What the pause screen says of a film or an episode: its story, who made it, who's in it, and what else they were in. From TMDB, in the TV's language. */
internal class VodAbout(@JvmField val story: String, /** A film's directors; an episode's are left out. */ @JvmField val by: String,
    @JvmField val cast: List<TitlePeople.Person>, /** By person: how many of the season's episodes they're in. */ @JvmField val times: Map<Int, Int>) {
    /** Another title of someone's. */
    class Title(@JvmField val name: String, @JvmField val poster: String)

    companion object {
        /** How many of someone's other titles there's room for. */
        const val TITLES = 3
        private val io = Executors.newFixedThreadPool(2)
        /** By what's playing, and by person; kept for the sitting. */
        private val known = memo<String, VodAbout>(12)
        private val titles = memo<String, List<Title>>(80)
        private val asking = HashSet<String>()

        private fun <K, V> memo(most: Int): MutableMap<K, V> = object : LinkedHashMap<K, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > most
        }

        /** Null: not asked yet, not answered, or there's nothing. */
        fun known(p: VodPlay): VodAbout? = synchronized(asking) { known[p.key()] }
        fun titles(person: Int, not: Int): List<Title>? = synchronized(asking) { titles["$person:$not"] }

        /** Asks for it unless it's known or on its way; [got] runs on a background thread when it came. */
        fun ask(c: Context, p: VodPlay, got: () -> Unit) {
            val app = c.applicationContext
            val key = Prefs.tmdbKey(app)
            if (key.isEmpty() || p.tmdb <= 0 && p.imdb.isEmpty()) return
            once(p.key(), { known(p) != null }, got) {
                val id = if (p.tmdb > 0) p.tmdb else LiveTmdb.facts(app, p.tv, 0, p.imdb).tmdb
                if (id <= 0) return@once false
                val lang = "&language=" + Recs.lang()
                val a = if (!p.tv) film(LiveArt.get(key, "/movie/$id?append_to_response=credits$lang"))
                else {
                    val season = "/tv/$id/season/${p.season}"
                    val one = LiveArt.get(key, "$season/episode/${p.episode}?append_to_response=credits$lang")
                    // (How often each is in it is an extra: without it the rest is still said.)
                    val all = try { LiveArt.get(key, "$season/aggregate_credits") } catch (e: IOException) { null }
                    episode(one, all)
                }
                synchronized(asking) { known[p.key()] = a }
                true
            }
        }

        /** What else someone was in, the best known first, without title `not` (TMDB's id; `tv`: a series). */
        fun askTitles(c: Context, person: Int, tv: Boolean, not: Int, got: () -> Unit) {
            val key = Prefs.tmdbKey(c.applicationContext)
            if (key.isEmpty() || person <= 0) return
            once("$person:$not", { titles(person, not) != null }, got) {
                val l = others(LiveArt.get(key, "/person/$person/combined_credits?language=" + Recs.lang()), tv, not)
                synchronized(asking) { titles["$person:$not"] = l }
                true
            }
        }

        private fun once(what: String, have: () -> Boolean, got: () -> Unit, fetch: () -> Boolean) {
            if (have() || !synchronized(asking) { asking.add(what) }) return
            io.execute {
                val came = try {
                    fetch()
                } catch (e: IOException) {
                    false      // asked again at the next pause
                } catch (e: JSONException) {
                    false
                } catch (e: RuntimeException) {
                    false
                } finally {
                    synchronized(asking) { asking.remove(what) }
                }
                if (came) got()
            }
        }

        private fun text(o: JSONObject, k: String): String = if (o.isNull(k)) "" else o.optString(k).trim()

        /** Pure. */
        fun film(o: JSONObject): VodAbout {
            val p = TitlePeople.parse(o, true)
            return VodAbout(text(o, "overview"), p.makers.joinToString(", "), p.cast, emptyMap())
        }

        /** An episode with its credits (its guests after the regulars), and its season's: `season`. Pure. */
        fun episode(o: JSONObject, season: JSONObject?): VodAbout {
            val credits = o.optJSONObject("credits")
            val all = JSONArray()
            credits?.optJSONArray("cast")?.let { a -> for (i in 0 until a.length()) all.put(a.opt(i)) }
            val guests = credits?.optJSONArray("guest_stars") ?: o.optJSONArray("guest_stars")
            if (guests != null) for (i in 0 until guests.length()) {
                val g = guests.optJSONObject(i) ?: continue
                all.put(JSONObject(g.toString()).put("order", 10_000 + i))
            }
            val cast = TitlePeople.parse(JSONObject().put("credits", JSONObject().put("cast", all)), true).cast
            val times = HashMap<Int, Int>()
            season?.optJSONArray("cast")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { times[it.optInt("id")] = it.optInt("total_episode_count") }
            }
            return VodAbout(text(o, "overview"), "", cast, times)
        }

        /** Pure. */
        fun others(o: JSONObject, tv: Boolean, not: Int): List<Title> =
            TitlePeople.known(o).filter { !it.optBoolean("adult") && !(it.optInt("id") == not && (it.optString("media_type") == "tv") == tv) }
                .mapNotNull {
                    val name = text(it, "title").ifEmpty { text(it, "name") }
                    val poster = text(it, "poster_path")
                    if (name.isEmpty() || !poster.startsWith("/")) null else Title(name, "https://image.tmdb.org/t/p/w185$poster")
                }.take(TITLES)
    }
}
