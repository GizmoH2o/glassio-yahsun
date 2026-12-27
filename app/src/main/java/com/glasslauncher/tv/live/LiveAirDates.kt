package com.glasslauncher.tv.live

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The day an episode first aired, from TMDB (with the person's key; none: nothing), a season at a time: only of shows on
 * screen and on the favorites' next day. An episode is known by its name; the guide's numbers alone can be anything
 * (a daily show's run far ahead of TMDB's). Kept in live-airdates.db.
 */
internal object LiveAirDates {
    private const val HOUR = 3600_000L
    private const val DAY = 24 * HOUR
    private const val KEEP = 60 * DAY
    private const val MOST = 1500
    /** Shows asked for the favorites at a time. */
    private const val FAVORITES = 80

    /** A season: its episodes' names (LiveTmdbEpisodes.key), numbers and days, and the countries the show is from. */
    class Season(val at: Long, val lands: Set<String>, val names: List<String>, val numbers: IntArray, val days: IntArray) {
        private val byName: Map<String, Int> by lazy {
            val m = HashMap<String, Int>()
            for (i in names.indices) if (names[i].isNotEmpty()) m.putIfAbsent(names[i], numbers[i])
            m
        }

        /** The day the episode called `name` (number `number` in the guide) first aired, 0 when it can't be told. */
        fun day(name: String, number: Int): Int {
            val key = LiveTmdbEpisodes.key(name)
            if (key.isEmpty()) return 0
            val same = names.indices.filter { names[it] == key }
            // "Episode 6", or a name two share: the number has to say the same.
            if (same.size > 1 || PLAIN.matches(key)) return same.firstOrNull { numbers[it] == number }?.let { days[it] } ?: 0
            if (same.size == 1) return days[same[0]]
            val n = LiveTmdbEpisodes.match(byName, name) ?: return 0
            val i = numbers.indexOf(n)
            return if (i < 0) 0 else days[i]
        }

        /** Whether it may have more by now: read a while ago, and still going then. */
        fun stale(now: Long): Boolean {
            if (now - at > 30 * DAY) return true
            val last = days.maxOrNull() ?: 0      // (none: a season TMDB hasn't got yet)
            return now - at > 2 * DAY && (last == 0 || last > dayOf(at - 60 * DAY))
        }
    }

    private val PLAIN = Regex("(\\p{L}+ )?\\d+")
    private val SEASONS = HashMap<Long, Season>()
    private val ASKING = HashSet<Long>()
    private val FAILED = HashMap<Long, Long>()
    private val IO: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "air-dates").also { it.isDaemon = true } }
    private var loading = false
    @Volatile private var favoritesAt = 0L

    private fun id(show: Int, season: Int): Long = show * 100_000L + season

    private fun dayOf(t: Long): Int {
        val c = java.util.GregorianCalendar(TimeZone.getTimeZone("UTC"))
        c.timeInMillis = t
        return c.get(java.util.Calendar.YEAR) * 10_000 + (c.get(java.util.Calendar.MONTH) + 1) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH)
    }

    /** The season, number and name a listing's description starts with ("S28 E04 Storming\n…"), or null without all three. */
    @JvmStatic
    fun episodeOf(about: String?): Triple<Int, Int, String>? {
        val line = LiveTags.episode(about) ?: return null
        val n = LiveTags.numbersAt(about!!, 0)
        return Triple(n / 10_000, n % 10_000, LiveTags.withoutNumbers(line))
    }

    /** What the listing's episode's first day makes of it, by what's here already. */
    fun check(c: Context, p: Xtream.Program): LiveFacts.Aired {
        if (LiveTags.numbersAt(p.about, 0) == 0) return LiveFacts.Aired.NONE
        val (season, number, name) = episodeOf(p.about) ?: return LiveFacts.Aired.NONE
        load(c)
        if (synchronized(SEASONS) { SEASONS.isEmpty() }) return LiveFacts.Aired.NONE
        val info = LiveTmdb.known(c, p.title) ?: return LiveFacts.Aired.NONE
        if (!info.tv) return LiveFacts.Aired.NONE
        val s = synchronized(SEASONS) { SEASONS[id(info.id, season)] } ?: return LiveFacts.Aired.NONE
        return LiveFacts.aired(s.day(name, number), p.start, TimeZone.getDefault(), p.land.isNotEmpty() && p.land in s.lands, p.fresh)
    }

    /** Asks TMDB for the listing's season unless it's here; `found` runs when it comes. */
    fun ask(c: Context, p: Xtream.Program, found: Runnable) {
        val (season, _, _) = episodeOf(p.about) ?: return
        if (Prefs.tmdbKey(c).isEmpty()) return
        load(c)
        val again = Runnable { askSeason(c, p, season, found) }
        val info = LiveTmdb.of(c, p, again) ?: return
        if (info.tv) askSeason(c, p, season, found)
    }

    private fun askSeason(c: Context, p: Xtream.Program, season: Int, found: Runnable) {
        val info = LiveTmdb.known(c, p.title) ?: return
        if (!info.tv || info.id <= 0) return
        val key = id(info.id, season)
        val now = System.currentTimeMillis()
        synchronized(SEASONS) {
            val had = SEASONS[key]
            if (had != null && !had.stale(now) || now - (FAILED[key] ?: 0L) < 6 * HOUR || !ASKING.add(key)) return
        }
        val app = c.applicationContext
        IO.execute {
            var s: Season? = null
            try {
                s = read(LiveArt.get(Prefs.tmdbKey(app), "/tv/${info.id}?language=en-US&append_to_response=season/$season"), season, System.currentTimeMillis())
                keep(app, info.id, season, s)
            } catch (e: IOException) {       // no network, or nothing there: not again for some hours
            } catch (e: JSONException) {
            } catch (e: RuntimeException) {
                AppLog.w("air dates: " + e.message)
            }
            synchronized(SEASONS) {
                ASKING.remove(key)
                if (s != null) SEASONS[key] = s else FAILED[key] = System.currentTimeMillis()
            }
            if (s != null) {
                LiveFacts.changed()
                found.run()
            }
        }
    }

    /** TMDB's show with one season in it. Pure. */
    @JvmStatic
    fun read(o: JSONObject, season: Int, at: Long): Season {
        val lands = HashSet<String>()
        val from = o.optJSONArray("origin_country")
        for (i in 0 until (from?.length() ?: 0)) lands.add(from!!.optString(i).uppercase(Locale.ROOT))
        val list = o.optJSONObject("season/$season")?.optJSONArray("episodes") ?: JSONArray()
        val names = ArrayList<String>()
        val numbers = IntArray(list.length())
        val days = IntArray(list.length())
        for (i in 0 until list.length()) {
            val e = list.optJSONObject(i) ?: JSONObject()
            names.add(LiveTmdbEpisodes.key(e.optString("name")))
            numbers[i] = e.optInt("episode_number")
            days[i] = LiveMarks.dayOf(e.optString("air_date")).toIntOrNull() ?: 0
        }
        return Season(at, lands, names, numbers, days)
    }

    /** The favorites' next day asked too, now and then: their tags are right before they're looked at. */
    fun favorites(c: Context, found: Runnable) {
        val now = System.currentTimeMillis()
        if (now - favoritesAt < 6 * HOUR) return
        favoritesAt = now
        val app = c.applicationContext
        if (Prefs.tmdbKey(app).isEmpty()) return
        IO.execute {
            try {
                val shows = HashSet<String>()
                for (ch in LiveHide.favorites(app)) {
                    if (shows.size >= FAVORITES) break
                    for (p in XmltvStore.programs(app, ch.epg, now, now + DAY) ?: continue) {
                        if (p.live || p.repeat || shows.size >= FAVORITES || episodeOf(p.about) == null || !shows.add(p.title)) continue
                        ask(app, p, found)
                    }
                }
            } catch (e: RuntimeException) {
                AppLog.w("air dates: favorites: " + e.message)
            }
        }
    }

    // MARK: - The file

    private fun open(c: Context): SQLiteDatabase {
        val d = c.openOrCreateDatabase("live-airdates.db", Context.MODE_PRIVATE, null)
        d.execSQL("CREATE TABLE IF NOT EXISTS s (id INTEGER PRIMARY KEY, at INTEGER, lands TEXT, eps TEXT)")
        return d
    }

    /** What's kept, read once in the background. */
    private fun load(c: Context) {
        synchronized(SEASONS) {
            if (loading) return
            loading = true
        }
        val app = c.applicationContext
        IO.execute {
            try {
                open(app).use { d ->
                    d.delete("s", "at < ?", arrayOf((System.currentTimeMillis() - KEEP).toString()))
                    d.rawQuery("SELECT id, at, lands, eps FROM s ORDER BY at DESC LIMIT $MOST", null).use { q ->
                        while (q.moveToNext()) {
                            val a = JSONArray(q.getString(3))
                            val n = a.length() / 3
                            val s = Season(q.getLong(1), q.getString(2).split(",").filter { it.isNotEmpty() }.toSet(),
                                List(n) { a.optString(it * 3) }, IntArray(n) { a.optInt(it * 3 + 1) }, IntArray(n) { a.optInt(it * 3 + 2) })
                            synchronized(SEASONS) { SEASONS.putIfAbsent(q.getLong(0), s) }
                        }
                    }
                }
            } catch (e: Exception) {
                AppLog.w("air dates: not read: " + e.message)
            }
            LiveFacts.changed()
        }
    }

    private fun keep(c: Context, show: Int, season: Int, s: Season) {
        val a = JSONArray()
        for (i in s.names.indices) a.put(s.names[i]).put(s.numbers[i]).put(s.days[i])
        open(c).use { d ->
            val v = ContentValues()
            v.put("id", id(show, season))
            v.put("at", s.at)
            v.put("lands", s.lands.joinToString(","))
            v.put("eps", a.toString())
            d.insertWithOnConflict("s", null, v, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}
