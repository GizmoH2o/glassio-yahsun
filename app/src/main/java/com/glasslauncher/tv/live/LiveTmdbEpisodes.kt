package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * An episode's season and number from TMDB, for guides that send only its title ("The Ghouls"): the show found as the
 * show's page finds it (LiveTmdb), then its seasons' episode names, matched to the title. With the person's TMDB key;
 * none: nothing. Each show's episodes are kept a month in a small file (live-tmdb-episodes.json).
 */
internal object LiveTmdbEpisodes {
    private const val KEEP = 30L * 24 * 3600_000L
    /** The shows kept in the file, the most recent first; the seasons asked of one show; the episodes kept of one. */
    private const val MAX_SHOWS = 60
    private const val MAX_SEASONS = 40
    private const val MAX_EPISODES = 3000
    /** Each show (TMDB's id): its episodes' names (as `key` makes them), each its season × 1000 + number. */
    private val SHOWS = HashMap<Int, Map<String, Int>>()
    private val AT = HashMap<Int, Long>()
    private val ASKING = HashSet<Int>()
    private val IO: ExecutorService = Executors.newSingleThreadExecutor()
    private var loaded = false
    /** Bumped each time a show's episodes come: what wasn't known may be now. */
    @Volatile private var changes = 0

    private val NOT_WORDS = Regex("[^\\p{L}\\p{N}]+")
    private val NOT_DIGITS = Regex("[^0-9]")

    @JvmStatic
    fun changes(): Int = changes

    /**
     * The season and number ({season, episode}) of the episode called `episode` of the show called `show`, or null:
     * not a series TMDB knows, no episode by that name, or not asked yet (with `ask`, asked in the background, and
     * `found` runs when the answer comes).
     */
    @JvmStatic
    fun find(c: Context, show: String?, episode: String?, ask: Boolean, found: Runnable?): IntArray? {
        val wanted = key(episode)
        if (wanted.isEmpty()) return null
        val info = (if (ask) LiveTmdb.of(c, show, found) else LiveTmdb.known(c, show)) ?: return null
        if (!info.tv || info.id <= 0) return null
        val app = c.applicationContext
        val eps: Map<String, Int>
        synchronized(SHOWS) {
            if (!loaded) load(app)
            val had = SHOWS[info.id]
            if (had == null) {
                if (ask && !Prefs.tmdbKey(app).isEmpty() && ASKING.add(info.id)) fetch(app, info.id, found)
                return null
            }
            eps = had
        }
        val memo = info.id.toString() + "\n" + wanted
        val known = MATCHED[memo]
        if (known != null) return if (known.size == 0) null else known
        val n = match(eps, episode)
        val se = if (n == null) IntArray(0) else intArrayOf(n / 1000, n % 1000)
        if (MATCHED.size > 4000) MATCHED.clear()
        MATCHED[memo] = se
        return if (n == null) null else se
    }

    /** Each episode line asked of each show, and what it matched ({} for nothing): matching runs once per line. */
    private val MATCHED: MutableMap<String, IntArray> = ConcurrentHashMap()

    /**
     * The episode in `eps` (names as `key` makes them, each its season × 1000 + number) that the guide's `episode`
     * names, or null. Tried in turn, the whole line, then each part of a double bill ("Turtle Boy; Onesies; Tradies"):
     * the same name; the same once spacing, "the"/"a"/"and" and "pt"/"part" don't count ("Turtle Boy" is TMDB's
     * "Turtleboy"); else the one name spelt nearly the same (a letter or two in ten), with the same numbers in it and
     * no other as close.
     */
    @JvmStatic
    fun match(eps: Map<String, Int>?, episode: String?): Int? {
        if (eps == null || eps.isEmpty() || episode == null) return null
        val tries = ArrayList<String>()
        tries.add(episode)
        val parts = episode.jsplit("[;/|]")
        if (parts.size > 1) for (part in parts) if (!part.jtrim().isEmpty()) tries.add(part)
        // Each in turn, the first part before the next (a double bill is numbered by its first episode).
        var loose: HashMap<String, Int>? = null
        for (t in tries) {
            var n = eps[key(t)]
            if (n != null) return n
            if (loose == null) {        // the names as compared loosely; one that two episodes share says nothing
                loose = HashMap()
                for ((k, v) in eps) {
                    val l = loose(k)
                    if (l.isEmpty()) continue
                    val had = loose.put(l, v)
                    if (had != null && had != v) loose[l] = -1
                }
            }
            n = loose[loose(t)]
            if (n != null && n >= 0) return n
            n = nearest(loose, loose(t))
            if (n != null) return n
        }
        return null
    }

    /** A name as compared loosely: its key without "the", "a", "an", "and", "pt"/"part" spelt alike, nor spaces. */
    @JvmStatic
    fun loose(name: String?): String {
        val out = StringBuilder()
        for (w in key(name).jsplit(" ")) {
            if (w.isEmpty() || w == "the" || w == "a" || w == "an" || w == "and") continue
            out.append(if (w == "pt") "part" else w)
        }
        return out.toString()
    }

    /** The loose name spelt nearly as `want` (at most one letter in ten off, the same numbers), when only one is. */
    private fun nearest(loose: Map<String, Int>, want: String): Int? {
        if (want.length < 6) return null
        val digits = want.replace(NOT_DIGITS, "")
        val allowed = max(1, want.length / 10)
        var best = Int.MAX_VALUE
        var found: Int? = null
        var tie = false
        for ((name, value) in loose) {
            if (value < 0 || abs(name.length - want.length) > allowed) continue
            if (name.replace(NOT_DIGITS, "") != digits) continue
            val d = distance(want, name, allowed)
            if (d > allowed) continue
            if (d < best) {
                best = d
                found = value
                tie = false
            } else if (d == best && value != found) {
                tie = true
            }
        }
        return if (tie) null else found
    }

    /** How many letters to change, add or drop to make `a` into `b` (stops counting past `limit`). */
    private fun distance(a: String, b: String, limit: Int): Int {
        var prev = IntArray(b.length + 1)
        var cur = IntArray(b.length + 1)
        for (j in 0..b.length) prev[j] = j
        for (i in 1..a.length) {
            cur[0] = i
            var low = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                low = min(low, cur[j])
            }
            if (low > limit) return limit + 1
            val t = prev
            prev = cur
            cur = t
        }
        return prev[b.length]
    }

    /** An episode's name as compared: folded, its punctuation gone. */
    @JvmStatic
    fun key(name: String?): String {
        if (name == null) return ""
        return Xtream.fold(name).replace(NOT_WORDS, " ").jtrim()
    }

    /** Show `id`'s episodes: in the TV's language, and in English too (most guides' names) when that's another one. */
    private fun fetch(app: Context, id: Int, found: Runnable?) {
        IO.execute {
            val eps = HashMap<String, Int>()
            var answered = true
            try {
                val lang = Recs.lang()
                episodes(app, id, lang, eps)
                if (!lang.lowercase().startsWith("en")) episodes(app, id, "en-US", eps)
            } catch (e: IOException) {
                answered = false       // no network: asked again next time
            } catch (e: JSONException) {
                answered = false
            } catch (e: RuntimeException) {
                answered = false
            }
            synchronized(SHOWS) {
                ASKING.remove(id)
                if (answered) {
                    SHOWS[id] = eps
                    AT[id] = System.currentTimeMillis()
                    changes++
                    save(app)
                }
            }
            if (answered && !eps.isEmpty() && found != null) found.run()
        }
    }

    @Throws(IOException::class, JSONException::class)
    private fun episodes(app: Context, id: Int, lang: String, out: MutableMap<String, Int>) {
        val key = Prefs.tmdbKey(app)
        val q = "?language=$lang"
        val seasons = LiveArt.get(key, "/tv/$id$q").optJSONArray("seasons")
        var asked = 0
        var s = 0
        while (seasons != null && s < seasons.length() && asked < MAX_SEASONS) {
            val o = seasons.optJSONObject(s)
            val season = if (o == null) -1 else o.optInt("season_number", -1)
            s++
            if (season < 1) continue       // the specials (season 0) aren't what a guide numbers
            asked++
            val list = LiveArt.get(key, "/tv/$id/season/$season$q").optJSONArray("episodes")
            var e = 0
            while (list != null && e < list.length() && out.size < MAX_EPISODES) {
                val ep = list.optJSONObject(e)
                e++
                if (ep == null) continue
                val number = ep.optInt("episode_number", -1)
                val name = key(ep.optString("name"))
                if (number < 0 || number >= 1000 || name.isEmpty() || out.containsKey(name)) continue
                out[name] = season * 1000 + number
            }
        }
    }

    // MARK: - The file

    private fun load(c: Context) {
        loaded = true
        val f = file(c)
        if (!f.exists()) return
        try {
            FileInputStream(f).use { input ->
                val all = JSONObject(Xtream.read(input))
                val now = System.currentTimeMillis()
                val it = all.keys()
                while (it.hasNext()) {
                    val id = it.next()
                    val o = all.optJSONObject(id)
                    if (o == null || now - o.optLong("at") > KEEP) continue
                    val e = o.optJSONObject("e")
                    val eps = HashMap<String, Int>()
                    val names = e?.keys()
                    while (names != null && names.hasNext()) {
                        val name = names.next()
                        eps[name] = e!!.optInt(name)
                    }
                    SHOWS[Integer.parseInt(id)] = eps
                    AT[Integer.parseInt(id)] = o.optLong("at")
                }
            }
        } catch (ignored: IOException) {
        } catch (ignored: JSONException) {
        } catch (ignored: NumberFormatException) {
        }
    }

    private fun save(c: Context) {
        try {
            val ids = ArrayList(SHOWS.keys)
            ids.sortWith { a, b -> java.lang.Long.compare(AT.getOrDefault(b, 0L), AT.getOrDefault(a, 0L)) }
            val all = JSONObject()
            var n = 0
            while (n < ids.size && n < MAX_SHOWS) {
                val id = ids[n]
                all.put(id.toString(), JSONObject().put("at", AT.getOrDefault(id, 0L)).put("e", JSONObject(SHOWS[id])))
                n++
            }
            Xtream.write(file(c), all.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep TMDB's episodes")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't keep TMDB's episodes")
        }
    }

    private fun file(c: Context): File = File(c.filesDir, "live-tmdb-episodes.json")
}
