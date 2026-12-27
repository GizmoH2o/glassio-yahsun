package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A stretch that can be skipped: `to` -1 for "until the end". */
class VodSkip(@JvmField val kind: Kind, @JvmField val from: Long, @JvmField val to: Long) {
    enum class Kind { RECAP, INTRO, CREDITS, PREVIEW }

    fun end(length: Long): Long = if (to < 0) length else to
}

/**
 * Where a film's or an episode's opening, recap, credits and preview are, as people marked them: TheIntroDB and IntroDB,
 * and for anime AniSkip (which goes by MyAnimeList's ids: arm.haglund.dev has them). They're sent only the title's public
 * id, its season and number. A provider's file can be another cut than the one marked: what doesn't fit it isn't used.
 */
object VodSkips {
    /** Files of the same cut differ by a logo or two at most. */
    private const val SAME_CUT = 20_000L

    /** Asked once the file's length is known. Background thread; none when nobody has marked it, or nobody answers. */
    @JvmStatic
    fun find(play: VodPlay, length: Long, anime: Boolean): List<VodSkip> {
        val lists = ArrayList<List<VodSkip>>()
        val ep = if (play.tv) "&season=${play.season}&episode=${play.episode}" else ""
        val id = if (play.tmdb > 0) "tmdb_id=${play.tmdb}" else if (play.imdb.isNotEmpty()) "imdb_id=${play.imdb}" else ""
        if (id.isNotEmpty()) lists.add(ask("https://api.theintrodb.org/v4/media?$id$ep&duration_ms=$length&details=true", emptyList()) { theIntroDb(it, length) })
        if (!complete(lists) && play.imdb.isNotEmpty()) {
            lists.add(ask("https://api.introdb.app/segments?imdb_id=${play.imdb}" + if (play.tv) ep else "&is_movie=true", emptyList()) { introDb(it) })
        }
        if (!complete(lists) && anime && play.tv && play.imdb.isNotEmpty()) {
            val mal = ask("https://arm.haglund.dev/api/v2/imdb?id=${play.imdb}", 0) { malId(it, play.season) }
            if (mal > 0) lists.add(ask("https://api.aniskip.com/v2/skip-times/$mal/${play.episode}?types=op&types=ed&types=recap&types=mixed-op&types=mixed-ed&episodeLength=0", emptyList()) { aniSkip(it, length) })
        }
        return merge(lists, length)
    }

    private fun complete(lists: List<List<VodSkip>>): Boolean {
        val kinds = lists.flatten().map { it.kind }
        return VodSkip.Kind.INTRO in kinds && VodSkip.Kind.CREDITS in kinds
    }

    private fun <T> ask(url: String, none: T, read: (String) -> T): T {
        var h: HttpURLConnection? = null
        return try {
            h = URL(url).openConnection() as HttpURLConnection
            h.connectTimeout = 6000
            h.readTimeout = 8000
            h.setRequestProperty("User-Agent", "Glassio")
            h.setRequestProperty("Accept", "application/json")
            if (h.responseCode != 200) none else read(h.inputStream.use { Xtream.read(it) })
        } catch (e: IOException) {
            none
        } catch (e: JSONException) {
            none
        } finally {
            h?.disconnect()
        }
    }

    // MARK: - What each says. Pure.

    /** {"group_duration_ms":…, "intro":[{"start_ms":null,"end_ms":…}], "recap":…, "credits":…, "preview":…}: marked on files that long. */
    @JvmStatic
    fun theIntroDb(json: String, length: Long): List<VodSkip> {
        val o = JSONObject(json)
        val marked = o.optLong("group_duration_ms")
        if (marked > 0 && length > 0 && Math.abs(marked - length) > SAME_CUT) return emptyList()
        val out = ArrayList<VodSkip>()
        for ((name, kind) in listOf("recap" to VodSkip.Kind.RECAP, "intro" to VodSkip.Kind.INTRO, "credits" to VodSkip.Kind.CREDITS, "preview" to VodSkip.Kind.PREVIEW)) {
            val a = o.optJSONArray(name) ?: continue
            for (i in 0 until a.length()) {
                val s = a.optJSONObject(i) ?: continue
                out.add(VodSkip(kind, s.optLong("start_ms", 0), if (s.isNull("end_ms")) -1 else s.optLong("end_ms", -1)))
            }
        }
        return out
    }

    /** {"intro":{"start_ms":…,"end_ms":…}, "recap":…, "outro":…, "post_credits":…}; the credits end where a scene after them begins. */
    @JvmStatic
    fun introDb(json: String): List<VodSkip> {
        val o = JSONObject(json)
        fun part(name: String, kind: VodSkip.Kind): VodSkip? {
            val s = o.optJSONObject(name) ?: return null
            if (s.isNull("start_ms") || s.isNull("end_ms")) return null
            return VodSkip(kind, s.optLong("start_ms"), s.optLong("end_ms"))
        }
        var credits = part("outro", VodSkip.Kind.CREDITS)
        val scene = part("post_credits", VodSkip.Kind.CREDITS)
        if (credits != null && scene != null && scene.from < credits.to && scene.to > credits.from) credits = VodSkip(credits.kind, credits.from, scene.from)
        return listOfNotNull(part("recap", VodSkip.Kind.RECAP), part("intro", VodSkip.Kind.INTRO), credits)
    }

    /** MyAnimeList's id of that season; 0 when it isn't one entry alone (a season in parts counts its episodes anew). */
    @JvmStatic
    fun malId(json: String, season: Int): Int {
        val a = JSONArray(json)
        val ids = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .filter { it.optString("media") == "TV" && it.optInt("themoviedb-season", -1) == season && it.optInt("myanimelist") > 0 }
            .map { it.optInt("myanimelist") }.distinct()
        return if (ids.size == 1) ids[0] else 0
    }

    /** {"results":[{"interval":{"startTime":47.3,"endTime":137.3},"skipType":"op","episodeLength":1446.9}]}: those of files that long. */
    @JvmStatic
    fun aniSkip(json: String, length: Long): List<VodSkip> {
        val a = JSONObject(json).optJSONArray("results") ?: return emptyList()
        val best = HashMap<VodSkip.Kind, Pair<Long, VodSkip>>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val at = o.optJSONObject("interval") ?: continue
            val kind = when (o.optString("skipType")) {
                "op", "mixed-op" -> VodSkip.Kind.INTRO
                "ed", "mixed-ed" -> VodSkip.Kind.CREDITS
                "recap" -> VodSkip.Kind.RECAP
                else -> continue
            }
            val off = Math.abs((o.optDouble("episodeLength", 0.0) * 1000).toLong() - length)
            if (off > SAME_CUT) continue
            val had = best[kind]
            if (had == null || off < had.first) best[kind] = off to VodSkip(kind, (at.optDouble("startTime", 0.0) * 1000).toLong(), (at.optDouble("endTime", 0.0) * 1000).toLong())
        }
        return best.values.map { it.second }
    }

    /**
     * One list of them: each kind from the first that has it, in their order; without what can't be (an opening past the
     * middle, credits before it, longer than any is, or outside the file).
     */
    @JvmStatic
    fun merge(lists: List<List<VodSkip>>, length: Long): List<VodSkip> {
        val out = ArrayList<VodSkip>()
        for (kind in VodSkip.Kind.values()) {
            val from = lists.map { l -> l.filter { it.kind == kind && fits(it, length) } }.firstOrNull { it.isNotEmpty() } ?: continue
            out.addAll(from)
        }
        return out.sortedBy { it.from }
    }

    private fun fits(s: VodSkip, length: Long): Boolean {
        if (length <= 0 || s.from < 0 || s.from >= length) return false
        val end = minOf(s.end(length), length)
        if (end - s.from < 5000) return false
        return when (s.kind) {
            VodSkip.Kind.INTRO, VodSkip.Kind.RECAP -> s.to >= 0 && s.from < length / 2 && end - s.from <= 6 * 60_000L
            else -> s.from >= length / 2
        }
    }

    /** Where a line of the whole of it is cut: at each stretch's ends, from 0 to `length`; none closer than a 200th to the last. */
    fun parts(list: List<VodSkip>, length: Long): List<Long> {
        if (length <= 0) return emptyList()
        val least = length / 200
        val out = arrayListOf(0L)
        for (t in list.flatMap { listOf(it.from, it.end(length)) }.sorted()) if (t - out.last() >= least && length - t >= least) out.add(t)
        out.add(length)
        return out
    }

    /** What's to skip at `at`: not its last second, when there's nothing left to win. */
    @JvmStatic
    fun at(list: List<VodSkip>, at: Long, length: Long): VodSkip? = list.firstOrNull { at >= it.from && at < it.end(length) - 1500 }

    /** Whether only credits and a preview are left from there: the next episode can come. */
    @JvmStatic
    fun over(list: List<VodSkip>, s: VodSkip, length: Long): Boolean {
        var end = s.end(length)
        for (n in list) if (n.from in s.from..end + 3000 && n.kind != VodSkip.Kind.INTRO && n.kind != VodSkip.Kind.RECAP) end = maxOf(end, n.end(length))
        return end >= length - 15_000
    }

    // MARK: - Settings › Live TV › On demand (Home writes them)

    const val OFF = "off"
    const val BUTTON = "button"
    const val AUTO = "auto"

    /** What's done with it: a button, by itself, or nothing. */
    @JvmStatic
    fun mode(c: Context, kind: VodSkip.Kind, tv: Boolean): String = VodCatalog.prefs(c).getString(setting(kind, tv), BUTTON) ?: BUTTON

    @JvmStatic
    fun setting(kind: VodSkip.Kind, tv: Boolean): String = when (kind) {
        VodSkip.Kind.INTRO -> "vodSkipIntro"
        VodSkip.Kind.RECAP -> "vodSkipRecap"
        VodSkip.Kind.PREVIEW -> "vodSkipOutro"
        VodSkip.Kind.CREDITS -> if (tv) "vodSkipOutro" else "vodSkipCredits"
    }
}
