package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * What TMDB knows of a show in the guide, found by its exact name (with the person's TMDB key; none: nothing): its age
 * rating where the guide has none, its score, synopsis, year, genres, cast and pictures. For the show's page and the
 * Parental controls' age lock. Kept a month in a small file (live-tmdb.json), so a name is asked once.
 */
internal object LiveTmdb {
    class Info {
        @JvmField var id = 0
        @JvmField var age = -1
        @JvmField var votes = 0
        @JvmField var tv = false
        @JvmField var score = 0.0
        /** IMDb's rating ("7.2", from Cinemeta by the IMDb id TMDB gives), as Glassio's pages show it; "" when none. */
        @JvmField var imdb = ""
        /** Its title's logo (TMDB's, in English or without words); "" when it has none. */
        @JvmField var logo = ""
        @JvmField var year = ""
        @JvmField var genres = ""
        @JvmField var overview = ""
        @JvmField var cast = ""
        @JvmField var backdrop = ""
        @JvmField var poster = ""
    }

    private const val IMAGES = "https://image.tmdb.org/t/p/w1280"
    private const val POSTERS = "https://image.tmdb.org/t/p/w342"
    private const val LOGOS = "https://image.tmdb.org/t/p/w500"
    private const val KEEP = 30L * 24 * 3600_000L
    private const val RETRY = 24 * 3600_000L
    private const val MAX = 600
    private val FOUND: MutableMap<String, Info> = HashMap()
    private val NONE: MutableMap<String, Long> = HashMap()      // names TMDB doesn't have, and when asked
    private val AT: MutableMap<String, Long> = HashMap()
    private val ASKING: MutableSet<String> = HashSet()
    private val IO: ExecutorService = Executors.newSingleThreadExecutor()
    private var loaded = false
    /** In NONE: not found by name alone. */
    private const val BLIND = "\u0000blind"
    /** Bumped each time TMDB answers with a show: what wasn't known may be now. */
    @Volatile
    private var changes = 0
    /** The ratings' version: 2 asks IE, CA and AU too. */
    private const val RATINGS = 2
    /** The name rule's version (LiveTmdbMatch.same): 2 takes "Pacific Rim Uprising" for "Pacific Rim: Uprising". */
    private const val NAMES = 2

    @JvmStatic
    fun changes(): Int {
        return changes
    }

    /** The age `p` is rated: the guide's, else TMDB's (asked in the background; -1 until then, or none). */
    /**
     * As age, for the lock: LiveRating.ASKING while TMDB is being asked (`found` runs when it answers with the show),
     * LiveRating.NONE when nobody rated it (or there's no TMDB token).
     */
    @JvmStatic
    fun rating(c: Context, p: Xtream.Program?, found: Runnable?): Int {
        if (p == null) return LiveRating.NONE
        if (p.age >= 0) return p.age
        val i = of(c, p, found)
        if (i != null) return if (i.age < 0) LiveRating.NONE else i.age
        val name = LiveArt.name(p.title)
        synchronized(FOUND) {
            return if (ASKING.contains(name)) LiveRating.ASKING else LiveRating.NONE
        }
    }

    @JvmStatic
    fun age(c: Context, p: Xtream.Program?): Int {
        if (p == null) return -1
        if (p.age >= 0) return p.age
        val i = of(c, p, null)
        return i?.age ?: -1
    }

    /** TMDB's facts for the show called `title` when they're already here (never asks). */
    @JvmStatic
    fun known(c: Context, title: String?): Info? {
        val name = LiveArt.name(title)
        if (name.length < 3) return null
        synchronized(FOUND) {
            if (!loaded) load(c.applicationContext)
            return FOUND[name]
        }
    }

    /** Whether the show called `title` is being looked up right now. */
    @JvmStatic
    fun asking(title: String?): Boolean = synchronized(FOUND) { ASKING.contains(LiveArt.name(title)) }

    /** TMDB's facts for programme `p`, or null (not found, or asking: `found` runs when it comes). */
    @JvmStatic
    fun of(c: Context, p: Xtream.Program, found: Runnable?): Info? {
        val minutes = (p.end - p.start) / 60_000
        val sub = p.sub ?: ""
        val about = p.about ?: ""
        return of(c, p.title, "$sub $about", minutes, LiveTmdbMatch.seasonIn("$sub $about"), found)
    }

    /** By name alone: only a well-known entry can be taken for it, there being nothing to check it against. */
    @JvmStatic
    fun of(c: Context, title: String?, found: Runnable?): Info? {
        return of(c, title, "", 0, 0, found)
    }

    private fun of(c: Context, title: String?, about: String, minutes: Long, season: Int, found: Runnable?): Info? {
        val name = LiveArt.name(title)
        if (name.length < 3) return null
        val app = c.applicationContext
        synchronized(FOUND) {
            if (!loaded) load(app)
            val known = FOUND[name]
            if (known != null) return known
            // Not found by name alone says nothing about the search with the guide's words.
            val noneKey = if (about.jtrim().isEmpty()) name + BLIND else name
            val none = NONE[noneKey]
            if (none != null && System.currentTimeMillis() - none < RETRY) return null
            if (Prefs.tmdbKey(app).isEmpty() || !ASKING.add(name)) return null
        }
        IO.execute {
            var i: Info? = null
            var answered = true
            try {
                i = search(app, name, about, minutes, season)
            } catch (e: IOException) {
                answered = false       // no network: asked again next time
            } catch (e: JSONException) {
                answered = false
            } catch (e: RuntimeException) {
                answered = false
            }
            synchronized(FOUND) {
                ASKING.remove(name)
                val now = System.currentTimeMillis()
                if (i != null) {
                    FOUND[name] = i!!
                    AT[name] = now
                    changes++
                } else if (answered) {
                    NONE[if (about.jtrim().isEmpty()) name + BLIND else name] = now
                }
                if (answered) save(app)
            }
            if (i != null && found != null) found.run()
        }
        return null
    }

    /** The show (else the film) with exactly that name that can be this programme, with its details; null when TMDB has none. */
    @Throws(IOException::class, JSONException::class)
    private fun search(c: Context, name: String, about: String, minutes: Long, season: Int): Info? {
        val key = Prefs.tmdbKey(c)
        val lang = "&language=" + Recs.lang()
        for (kind in arrayOf("tv", "movie")) {
            val tv = kind == "tv"
            val results = LiveArt.get(key, "/search/" + kind + "?query=" + URLEncoder.encode(name, "UTF-8") + lang).optJSONArray("results")
            var r = 0
            while (results != null && r < results.length() && r < 5) {
                val o = results.optJSONObject(r++) ?: continue
                val a = o.optString(if (tv) "name" else "title")
                val b = o.optString(if (tv) "original_name" else "original_title")
                if (!LiveTmdbMatch.same(a, name) && !LiveTmdbMatch.same(b, name)) continue
                if (!LiveTmdbMatch.plausible(name, o.optInt("vote_count"), o.optString("overview"), about)) continue
                val d = LiveArt.get(key, "/" + kind + "/" + o.optInt("id") + "?append_to_response=" +
                        (if (tv) "content_ratings,aggregate_credits,external_ids,images" else "release_dates,credits,external_ids,images") + lang +
                        "&include_image_language=en,null")
                if (!LiveTmdbMatch.fitsSeason(tv, season, d.optInt("number_of_seasons"))) continue
                if (!tv && !LiveTmdbMatch.fitsSlot(d.optInt("runtime"), minutes)) continue
                val i = info(d, tv)
                val ids = d.optJSONObject("external_ids")
                i.imdb = imdbRating(tv, if (ids != null) ids.optString("imdb_id") else d.optString("imdb_id"))
                i.logo = logoOf(d.optJSONObject("images"))
                return i
            }
        }
        return null
    }

    /** The title's logo from TMDB's images: an English one first, else one without words. */
    private fun logoOf(images: JSONObject?): String {
        val logos = images?.optJSONArray("logos")
        var none = ""
        var n = 0
        while (logos != null && n < logos.length()) {
            val o = logos.optJSONObject(n++)
            val path = if (o == null) "" else o.optString("file_path")
            if (!path.startsWith("/") || path.endsWith(".svg")) continue
            if ("en" == o!!.optString("iso_639_1")) return LOGOS + path
            if (none.isEmpty()) none = LOGOS + path
        }
        return none
    }

    /** A title's ids, and the age it's rated (LiveRating.NONE: nobody rated it, or there's no TMDB key). */
    class Facts(@JvmField val tmdb: Int, @JvmField val imdb: String, @JvmField val age: Int)

    private val FACTS: MutableMap<String, Facts> = java.util.concurrent.ConcurrentHashMap()

    /** By either of its ids ("" or 0: not known). Background thread; IOException when TMDB doesn't answer. */
    @JvmStatic
    @Throws(IOException::class)
    fun facts(c: Context, tv: Boolean, tmdb: Int, imdb: String): Facts {
        val key = Prefs.tmdbKey(c)
        if (key.isEmpty() || tmdb <= 0 && imdb.isEmpty()) return Facts(tmdb, imdb, LiveRating.NONE)
        val memo = "$tv $tmdb $imdb"
        FACTS[memo]?.let { return it }
        try {
            var id = tmdb
            if (id <= 0) {
                val found = LiveArt.get(key, "/find/$imdb?external_source=imdb_id").optJSONArray(if (tv) "tv_results" else "movie_results")
                id = found?.optJSONObject(0)?.optInt("id") ?: 0
                if (id <= 0) return Facts(0, imdb, LiveRating.NONE)
            }
            val d = LiveArt.get(key, (if (tv) "/tv/" else "/movie/") + id + "?append_to_response=external_ids," + if (tv) "content_ratings" else "release_dates")
            val age = if (tv) tvAge(d.optJSONObject("content_ratings")) else movieAge(d.optJSONObject("release_dates"))
            val tt = imdb.ifEmpty { (d.optJSONObject("external_ids")?.optString("imdb_id") ?: "").takeIf { it.startsWith("tt") } ?: "" }
            return Facts(id, tt, if (age < 0) LiveRating.NONE else age).also { FACTS[memo] = it }
        } catch (e: JSONException) {
            throw IOException("unexpected answer")
        }
    }

    /** IMDb's rating for that IMDb id, from Cinemeta (as Glassio's own pages get it); "" when it has none. */
    private fun imdbRating(tv: Boolean, imdbId: String?): String {
        if (imdbId == null || !imdbId.startsWith("tt")) return ""
        var conn: HttpURLConnection? = null
        try {
            conn = URL("https://v3-cinemeta.strem.io/meta/" + (if (tv) "series" else "movie") + "/" + imdbId + ".json").openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 8000
            conn.inputStream.use { input ->
                val meta = JSONObject(Xtream.read(input)).optJSONObject("meta")
                val r = if (meta == null) 0.0 else java.lang.Double.parseDouble(if (meta.optString("imdbRating", "0").jtrim().isEmpty()) "0" else meta.optString("imdbRating", "0"))
                return if (r > 0) String.format(Locale.ROOT, "%.1f", r) else ""
            }
        } catch (e: IOException) {
            return ""
        } catch (e: JSONException) {
            return ""
        } catch (e: RuntimeException) {
            return ""
        } finally {
            conn?.disconnect()
        }
    }

    private fun info(d: JSONObject, tv: Boolean): Info {
        val i = Info()
        i.id = d.optInt("id")
        i.tv = tv
        i.score = d.optDouble("vote_average", 0.0)
        i.votes = d.optInt("vote_count", 0)
        val date = d.optString(if (tv) "first_air_date" else "release_date", "")
        i.year = if (date.length >= 4) date.substring(0, 4) else ""
        i.overview = d.optString("overview", "")
        val back = d.optString("backdrop_path", "")
        val poster = d.optString("poster_path", "")
        i.backdrop = if (back.startsWith("/")) IMAGES + back else ""
        i.poster = if (poster.startsWith("/")) POSTERS + poster else ""
        val g = StringBuilder()
        val genres = d.optJSONArray("genres")
        var n = 0
        while (genres != null && n < genres.length() && n < 3) {
            val o = genres.optJSONObject(n++)
            if (o != null) g.append(if (g.length > 0) ", " else "").append(o.optString("name"))
        }
        i.genres = g.toString()
        val credits = d.optJSONObject(if (tv) "aggregate_credits" else "credits")
        val people = credits?.optJSONArray("cast")
        val cast = StringBuilder()
        n = 0
        while (people != null && n < people.length() && n < 5) {
            val o = people.optJSONObject(n++)
            if (o != null) cast.append(if (cast.length > 0) ", " else "").append(o.optString("name"))
        }
        i.cast = cast.toString()
        i.age = if (tv) tvAge(d.optJSONObject("content_ratings")) else movieAge(d.optJSONObject("release_dates"))
        return i
    }

    /** The countries asked for a rating: the person's (tmdb_region, else the TV's), then the English-speaking ones. */
    private fun regions(): Array<String> {
        return LiveRating.regions(Config.TMDB_REGION, Locale.getDefault().country)
    }

    private fun tvAge(ratings: JSONObject?): Int {
        val list = ratings?.optJSONArray("results") ?: return -1
        for (region in regions()) {
            for (n in 0 until list.length()) {
                val o = list.optJSONObject(n)
                if (o != null && region == o.optString("iso_3166_1")) {
                    val age = XmltvStore.ageOf(o.optString("rating"))
                    if (age >= 0) return age
                }
            }
        }
        return -1
    }

    private fun movieAge(dates: JSONObject?): Int {
        val list = dates?.optJSONArray("results") ?: return -1
        for (region in regions()) {
            for (n in 0 until list.length()) {
                val o = list.optJSONObject(n)
                if (o == null || region != o.optString("iso_3166_1")) continue
                val releases = o.optJSONArray("release_dates")
                var m = 0
                while (releases != null && m < releases.length()) {
                    val rel = releases.optJSONObject(m++)
                    val age = if (rel == null) -1 else XmltvStore.ageOf(rel.optString("certification"))
                    if (age >= 0) return age
                }
            }
        }
        return -1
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
                    val name = it.next()
                    val o = all.optJSONObject(name) ?: continue
                    val at = o.optLong("at")
                    if (now - at > KEEP) continue
                    if (o.optBoolean("none")) {
                        // Not found under a stricter name rule: asked again.
                        if (o.optInt("r") < NAMES) continue
                        NONE[name] = at
                        continue
                    }
                    // Found with no rating before more countries were asked (RATINGS): asked again.
                    if (o.optInt("age", -1) < 0 && o.optInt("r") < RATINGS) continue
                    // From before IMDb's rating was asked for: asked again (once), for the IMDb badge.
                    if (!o.has("imdb") || !o.has("logo")) continue
                    val i = Info()
                    i.id = o.optInt("id")
                    i.tv = o.optBoolean("tv")
                    i.age = o.optInt("age", -1)
                    i.score = o.optDouble("score", 0.0)
                    i.votes = o.optInt("votes")
                    i.imdb = o.optString("imdb")
                    i.logo = o.optString("logo")
                    i.year = o.optString("year")
                    i.genres = o.optString("genres")
                    i.overview = o.optString("overview")
                    i.cast = o.optString("cast")
                    i.backdrop = o.optString("backdrop")
                    i.poster = o.optString("poster")
                    FOUND[name] = i
                    AT[name] = at
                }
            }
        } catch (ignored: IOException) {
        } catch (ignored: JSONException) {
        }
    }

    private fun save(c: Context) {
        try {
            val all = JSONObject()
            var n = 0
            for ((key, i) in FOUND.entries.sortedByDescending { AT[it.key] ?: 0L }) {      // the newest are kept
                if (n++ >= MAX) break
                val at = AT[key]
                all.put(key, JSONObject().put("id", i.id).put("tv", i.tv).put("age", i.age).put("score", i.score)
                    .put("votes", i.votes).put("imdb", i.imdb).put("logo", i.logo).put("year", i.year).put("genres", i.genres).put("overview", i.overview)
                    .put("cast", i.cast).put("backdrop", i.backdrop).put("poster", i.poster).put("at", at ?: 0L)
                    .put("r", RATINGS))
            }
            for ((key, value) in NONE.entries.sortedByDescending { it.value }) {
                if (n++ >= MAX) break
                all.put(key, JSONObject().put("none", true).put("at", value).put("r", NAMES))
            }
            Xtream.write(file(c), all.toString())
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep what TMDB said")
        } catch (e: JSONException) {
            AppLog.w("live: couldn't keep what TMDB said")
        }
    }

    private fun file(c: Context): File {
        // -2: from when a name alone was a match; those answers aren't kept.
        File(c.filesDir, "live-tmdb.json").delete()
        return File(c.filesDir, "live-tmdb-2.json")
    }
}
