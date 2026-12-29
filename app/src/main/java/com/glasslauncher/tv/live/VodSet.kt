package com.glasslauncher.tv.live

import android.content.Context
import com.glasslauncher.tv.data.VodSync
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** A title of a collection, as far as it's known. */
class VodTitle(
    @JvmField val tv: Boolean, @JvmField val imdb: String, @JvmField val tmdb: Int, @JvmField val name: String, @JvmField val year: Int,
    @JvmField val poster: String = "", @JvmField val back: String = "", @JvmField val logo: String = "", @JvmField val plot: String = "", @JvmField val minutes: Int = 0,
) {
    fun json(): JSONObject = JSONObject().put("tv", tv).put("imdb", imdb).put("tmdb", tmdb).put("name", name).put("year", year)
        .put("poster", poster).put("back", back).put("logo", logo).put("plot", plot).put("min", minutes)

    fun ask(): VodAsk = VodAsk(tv, tmdb, year, listOf(name))

    /** Ready to play, from the provider's copies of it (a series: at the episode it's on). */
    fun play(copies: List<VodEntry>): VodPlay = VodPlay(tv, imdb, tmdb, name, year, copies, back = back, logo = logo)

    /** By an id they both have, else by name and year. */
    fun same(p: VodPlay): Boolean = tv == p.tv && when {
        imdb.isNotEmpty() && p.imdb.isNotEmpty() -> imdb == p.imdb
        tmdb > 0 && p.tmdb > 0 -> tmdb == p.tmdb
        else -> VodIndex.key(name) == VodIndex.key(p.name) && (year == p.year || year == 0 || p.year == 0)
    }

    /** With what TMDB adds; its own words and pictures stay where it has them. */
    fun with(d: VodTitle): VodTitle = VodTitle(tv, imdb.ifEmpty { d.imdb }, if (tmdb > 0) tmdb else d.tmdb, name.ifEmpty { d.name }, if (year > 0) year else d.year,
        poster.ifEmpty { d.poster }, back.ifEmpty { d.back }, logo.ifEmpty { d.logo }, plot.ifEmpty { d.plot }, if (minutes > 0) minutes else d.minutes)

    companion object {
        fun of(o: JSONObject): VodTitle = VodTitle(o.optBoolean("tv"), o.optString("imdb"), o.optInt("tmdb"), o.optString("name"), o.optInt("year"),
            o.optString("poster"), o.optString("back"), o.optString("logo"), o.optString("plot"), o.optInt("min"))
    }
}

/** A collection played on demand, in its order: a film series, one of Home's, or one of the person's own. Pure. */
class VodSet(@JvmField val name: String, @JvmField val titles: List<VodTitle>, /** Put together by the person. */ @JvmField val mine: Boolean = false) {
    fun json(): JSONObject = JSONObject().put("name", name).put("mine", mine).put("titles", JSONArray().also { a -> titles.forEach { a.put(it.json()) } })

    /** Which of its titles that is; -1 for none. */
    fun at(p: VodPlay): Int = titles.indexOfFirst { it.same(p) }

    val films: Boolean get() = titles.none { it.tv }

    companion object {
        fun of(json: String?): VodSet? = try {
            val o = JSONObject(json ?: "")
            val a = o.getJSONArray("titles")
            VodSet(o.optString("name"), (0 until a.length()).map { VodTitle.of(a.getJSONObject(it)) }, o.optBoolean("mine")).takeIf { it.titles.size > 1 }
        } catch (e: JSONException) {
            null
        }

        /**
         * The title after `at` that can be played (`has`), past those that are `over` when `skip`; -1: none is left.
         */
        fun next(at: Int, size: Int, skip: Boolean, has: (Int) -> Boolean, over: (Int) -> Boolean): Int =
            (at + 1 until size).firstOrNull { has(it) && !(skip && over(it)) } ?: -1

        /** Where to go on with it: the first that isn't over, else its first; -1: the provider has none of them. */
        fun goOn(size: Int, has: (Int) -> Boolean, over: (Int) -> Boolean): Int = (0 until size).filter(has).let { l -> l.firstOrNull { !over(it) } ?: l.firstOrNull() ?: -1 }
    }
}

/** A collection as the player goes through it: what the provider has of it, and what's been watched. */
internal class VodRun(@JvmField val name: String, titles: List<VodTitle>, copies: List<List<VodEntry>>, @JvmField val mine: Boolean = false) {
    @JvmField val titles: Array<VodTitle> = titles.toTypedArray()
    @JvmField val copies: List<List<VodEntry>> = copies
    /** The films the accounts have as watched, by IMDb id. */
    @Volatile @JvmField var watched: Set<String> = emptySet()
    /** The series known to be watched to their last episode, by their place in it. */
    @JvmField val finished: MutableSet<Int> = java.util.Collections.synchronizedSet(HashSet())

    val size: Int get() = titles.size
    val films: Boolean get() = titles.none { it.tv }
    fun has(i: Int): Boolean = copies[i].isNotEmpty()
    fun at(p: VodPlay): Int = titles.indexOfFirst { it.same(p) }
    fun play(i: Int): VodPlay = titles[i].play(copies[i])

    /** Where a film was left, by the same keys the player keeps it by. */
    fun place(i: Int, all: Map<String, VodPlaces.Place>): VodPlaces.Place? {
        val t = titles[i]
        if (t.tv) return null
        return all[VodPlay.key(false, t.imdb, t.tmdb, t.name, 0, 0)] ?: (if (t.tmdb > 0) all["movie" + t.tmdb] else null) ?: all[VodIndex.key(t.name)]
    }

    /** A film watched to its end, here or in the accounts; a series, once its episodes have been looked through (VodSets.following). */
    fun over(i: Int, all: Map<String, VodPlaces.Place>): Boolean {
        if (titles[i].tv) return i in finished
        val p = place(i, all) ?: return titles[i].imdb in watched
        return VodPicker.over(p) || p.percent <= 1 && titles[i].imdb in watched
    }
}

/** The title that comes after this one: which, and ready to play (a series: at its episode). */
internal class VodComing(@JvmField val at: Int, @JvmField val title: VodTitle, @JvmField val play: VodPlay)

/** Collections for the player: the film series a film is part of (TMDB's), and what the provider has of a collection. */
internal object VodSets {
    /** One thing after another; what TMDB says of each title, a few at a time. */
    val io = Executors.newSingleThreadExecutor()
    private val asks = Executors.newFixedThreadPool(4)

    /** Settings › On demand: collections at all, on to the next by itself, past those watched. */
    fun on(c: Context): Boolean = VodCatalog.prefs(c).getBoolean("vodSets", true)
    fun goesOn(c: Context): Boolean = VodCatalog.prefs(c).getBoolean("vodSetNext", true)
    fun skips(c: Context): Boolean = VodCatalog.prefs(c).getBoolean("vodSetSkip", true)

    private class Detail(val title: VodTitle, val set: Int)
    /** Kept for the sitting. */
    private val details = ConcurrentHashMap<String, Detail>()
    private val series = ConcurrentHashMap<Int, VodSet>()
    private val ids = ConcurrentHashMap<String, Int>()

    /** TMDB's number for an IMDb id; 0 when it has none. */
    @Throws(IOException::class)
    private fun id(c: Context, tv: Boolean, imdb: String): Int {
        val key = Prefs.tmdbKey(c)
        if (key.isEmpty() || !imdb.startsWith("tt")) return 0
        return ids[imdb] ?: (LiveArt.get(key, "/find/$imdb?external_source=imdb_id").optJSONArray(if (tv) "tv_results" else "movie_results")?.optJSONObject(0)?.optInt("id") ?: 0).also { ids[imdb] = it }
    }

    @Throws(IOException::class)
    private fun detail(c: Context, tv: Boolean, id: Int): Detail? {
        val key = Prefs.tmdbKey(c)
        if (key.isEmpty() || id <= 0) return null
        details["$tv$id"]?.let { return it }
        val o = LiveArt.get(key, (if (tv) "/tv/" else "/movie/") + id + "?append_to_response=external_ids,images&include_image_language=en,null&language=" + Recs.lang())
        return Detail(read(o, tv, LiveTmdb.logoOf(o.optJSONObject("images"))), o.optJSONObject("belongs_to_collection")?.optInt("id") ?: 0).also { details["$tv$id"] = it }
    }

    /** A title in TMDB's answer. Pure. */
    fun read(o: JSONObject, tv: Boolean, logo: String = ""): VodTitle {
        fun text(k: String) = if (o.isNull(k)) "" else o.optString(k).trim()
        fun image(k: String, size: String) = text(k).let { if (it.startsWith("/")) "https://image.tmdb.org/t/p/$size$it" else "" }
        val imdb = (o.optJSONObject("external_ids")?.optString("imdb_id") ?: "").ifEmpty { text("imdb_id") }
        return VodTitle(tv, imdb.takeIf { it.startsWith("tt") }.orEmpty(), o.optInt("id"), text(if (tv) "name" else "title"),
            text(if (tv) "first_air_date" else "release_date").take(4).toIntOrNull() ?: 0, image("poster_path", "w342"), image("backdrop_path", "w1280"), logo, text("overview"), o.optInt("runtime"))
    }

    /** A film series' films that are out by `today` ("2026-12-29"), in the order they came. Pure. */
    fun parts(o: JSONObject, today: String): List<VodTitle> {
        val a = o.optJSONArray("parts") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it to it.optString("release_date") }
            .filter { (_, d) -> d.length >= 10 && d <= today }.sortedBy { it.second }.map { read(it.first, false) }
    }

    /** With all that TMDB knows of it; as it was when it can't be asked. Background thread. */
    fun filled(c: Context, t: VodTitle): VodTitle = try {
        detail(c, t.tv, if (t.tmdb > 0) t.tmdb else id(c, t.tv, t.imdb))?.let { t.with(it.title) } ?: t
    } catch (e: IOException) {
        t
    } catch (e: JSONException) {
        t
    }

    /** Each filled, several at a time. */
    private fun filled(c: Context, l: List<VodTitle>): List<VodTitle> = l.map { t -> asks.submit<VodTitle> { filled(c, t) } }.map { it.get() }

    /** The film series that film is part of; null: none, or TMDB can't be asked. Background thread. */
    fun of(c: Context, p: VodPlay): VodSet? {
        if (p.tv) return null
        return try {
            val set = detail(c, false, if (p.tmdb > 0) p.tmdb else id(c, false, p.imdb))?.set ?: 0
            if (set <= 0) return null
            series[set] ?: run {
                val o = LiveArt.get(Prefs.tmdbKey(c), "/collection/$set?language=" + Recs.lang())
                val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                val films = parts(o, today)
                if (films.size < 2) null else VodSet(o.optString("name"), filled(c, films)).also { series[set] = it }
            }
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        }
    }

    // The collection played last, and the title it was at: gone on with from Continue watching, it's still in it.
    private fun file(c: Context) = java.io.File(c.applicationContext.filesDir, "vod-set.json")
    private var keptOf = ""

    /** Live TV's process alone, on [io]. */
    fun keep(c: Context, set: VodSet, p: VodPlay) {
        val key = VodPlay.key(p.tv, p.imdb, p.tmdb, p.name, 0, 0)
        if (keptOf == key + set.name) return
        try {
            val f = file(c)
            val t = java.io.File(f.path + ".new")
            t.writeText(JSONObject().put("at", key).put("set", set.json()).toString())
            if (t.renameTo(f)) keptOf = key + set.name else t.delete()
        } catch (e: IOException) {      // no room: it's only not remembered
        }
    }

    fun kept(c: Context, p: VodPlay): VodSet? = try {
        val o = JSONObject(file(c).readText())
        if (o.optString("at") == VodPlay.key(p.tv, p.imdb, p.tmdb, p.name, 0, 0)) VodSet.of(o.optJSONObject("set")?.toString()) else null
    } catch (e: IOException) {
        null
    } catch (e: JSONException) {
        null
    }

    /** What the provider has of it. The ones it seems not to have are asked for again by TMDB's number. Background thread. */
    fun run(c: Context, set: VodSet): VodRun {
        val titles = ArrayList(set.titles)
        val copies = ArrayList(VodCatalog.findAll(c, titles.map { it.ask() }))
        val bare = titles.indices.filter { copies[it].isEmpty() && titles[it].tmdb <= 0 && titles[it].imdb.isNotEmpty() }
        if (bare.isNotEmpty()) {
            filled(c, bare.map { titles[it] }).forEachIndexed { n, t -> titles[bare[n]] = t }
            VodCatalog.findAll(c, bare.map { titles[it].ask() }).forEachIndexed { n, l -> copies[bare[n]] = l }
        }
        return VodRun(set.name, titles, copies, set.mine)
    }

    /** What comes after `at`; `skip`: past what's been watched. A series all watched counts as that. Background thread. */
    fun following(c: Context, run: VodRun, at: Int, skip: Boolean): VodComing? {
        val all = VodPlaces.all(c)
        var i = at
        while (true) {
            i = VodSet.next(i, run.size, skip, run::has) { !run.titles[it].tv && run.over(it, all) }
            if (i < 0) return null
            val t = filled(c, run.titles[i])
            val p = t.play(run.copies[i])
            if (!t.tv) return VodComing(i, t, p)
            val eps = try {
                VodCatalog.episodes(c, p.copies[0])
            } catch (e: IOException) {
                return VodComing(i, t, p)      // which of them is asked again as it opens
            }
            if (eps.isEmpty()) continue
            val last = VodPlaces.last(c, p)
            val e = VodPlay.goOn(eps, last?.first, last?.second == true)
            if (e == null) run.finished += i else run.finished -= i
            if (e == null && skip) continue
            return VodComing(i, t, p.with(e ?: VodPlay.goOn(eps, null, false)!!))
        }
    }

    /** The films of it the accounts have as watched: asked of Home's process; [got] on the main thread. */
    fun watched(c: Context, run: VodRun, got: (Set<String>) -> Unit) {
        val l = run.titles.filter { !it.tv && it.imdb.isNotEmpty() }.map { it.imdb }
        if (l.isNotEmpty()) VodSync.films(c, l, got)
    }
}
