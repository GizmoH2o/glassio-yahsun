package com.glasslauncher.tv.live

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.regex.Pattern

/** A film or series the provider has on demand (or, of an M3U playlist, an episode): `ref` its id, or its address there. */
class VodEntry(@JvmField val ref: String, @JvmField val tmdb: Int, @JvmField val year: Int, @JvmField val ext: String,
               @JvmField val season: Int, @JvmField val episode: Int, name: String) {
    @JvmField val name: String = name.replace(BREAKS, " ").trim()

    /** Its line in the index: what's looked for first. */
    fun line(): String = "$tmdb\t${VodIndex.key(name)}\t$year\t${ref.replace(BREAKS, "")}\t$ext\t$season\t$episode\t$name"

    companion object {
        private val BREAKS = Regex("[\\t\\r\\n]+")

        fun of(line: String): VodEntry? {
            val p = line.split('\t')
            if (p.size != 8) return null
            return VodEntry(p[3], p[0].toIntOrNull() ?: return null, p[2].toIntOrNull() ?: return null, p[4], p[5].toIntOrNull() ?: 0, p[6].toIntOrNull() ?: 0, p[7])
        }
    }
}

/** An episode the provider has: `ref` as VodEntry's. */
class VodEpisode(@JvmField val ref: String, @JvmField val season: Int, @JvmField val number: Int, @JvmField val ext: String, @JvmField val title: String,
    /** What the provider says of it: a picture's address, the story, how long, when it was first on ("2008-01-20"); "" and 0 when it doesn't. */
    @JvmField val picture: String = "", @JvmField val plot: String = "", @JvmField val minutes: Int = 0, @JvmField val date: String = "")

/** A title to look for: TMDB's id (0: not known), the year it came out (0: not known), what it's called. */
class VodAsk(@JvmField val tv: Boolean, @JvmField val tmdb: Int, @JvmField val year: Int, @JvmField val names: List<String>)

/**
 * The provider's library as Glassio keeps it: a line for each film and series, read through for each title looked up (held
 * in memory it would take several MB in each of Glassio's processes). Pure but for its files.
 */
object VodIndex {
    private val YEAR = Pattern.compile("[(\\[]((?:19|20)\\d\\d)[)\\]]")
    private val EPISODE = Regex("\\bS\\d{1,3}\\s?[-.]?\\s?E\\d{1,4}\\b", RegexOption.IGNORE_CASE)
    /** Two names that begin alike are one title's only from this many letters. */
    private const val LONG = 5
    private const val DAY = 24 * 3600_000L
    /** The job that asks isn't exact: a little early counts. */
    private const val EARLY = 2 * 3600_000L

    /** A name as it's compared: its letters and digits alone, without the year in brackets. */
    fun key(name: String): String = Xtream.fold(YEAR.matcher(name).replaceAll(" ").replace("&", " and ")).replace(" ", "")

    /** The year a name ends with, in brackets; 0 for none. */
    fun yearOf(name: String): Int {
        val m = YEAR.matcher(name)
        var y = 0
        while (m.find()) y = m.group(1)!!.toInt()
        return y
    }

    /** Some providers list episodes among their films. */
    fun isEpisode(name: String): Boolean = EPISODE.containsMatchIn(name)

    /** A name before its episode's number, and the episode's title after it. */
    fun split(name: String): Triple<String, Pair<Int, Int>, String>? {
        val m = EPISODE.find(name) ?: return null
        val n = Regex("\\d+").findAll(m.value).map { it.value.toInt() }.toList()
        if (n.size != 2) return null
        fun String.bare() = trim { it.isWhitespace() || it in "-–—:.|" }
        return Triple(name.substring(0, m.range.first).bare(), n[0] to n[1], name.substring(m.range.last + 1).bare())
    }

    /**
     * The title's entries, every copy of it; none when that isn't sure. With TMDB's id, the name or the year must agree too
     * (a provider's ids are sometimes another title's). Without, the name and the year, of one title only; a series with no
     * year, when no other has its name.
     */
    fun find(lines: Sequence<String>, ask: VodAsk): List<VodEntry> {
        val keys = ask.names.map { key(it) }.filter { it.isNotEmpty() }.toSet()
        val id = "${ask.tmdb}\t"
        val near = ArrayList<VodEntry>()
        for (l in lines) {
            if (!(ask.tmdb > 0 && l.startsWith(id)) && !named(l, keys)) continue
            val e = VodEntry.of(l) ?: continue
            if (ask.tv || !isEpisode(e.name)) near += e
        }
        return choose(near, ask, keys)
    }

    /** The same for many titles (all of them series, or all films), the index read through once. */
    fun findAll(lines: Sequence<String>, asks: List<VodAsk>): List<List<VodEntry>> {
        val keys = asks.map { a -> a.names.map { key(it) }.filter { it.isNotEmpty() }.toSet() }
        val near = asks.map { ArrayList<VodEntry>() }
        val byId = asks.indices.filter { asks[it].tmdb > 0 }.groupBy { asks[it].tmdb.toString() }
        val byName = HashMap<String, MutableList<Int>>()
        for (i in asks.indices) for (k in keys[i]) byName.getOrPut(k) { ArrayList() } += i
        for (l in lines) {
            val a = l.indexOf('\t')
            val b = l.indexOf('\t', a + 1)
            if (a < 0 || b < 0) continue
            val who = LinkedHashSet<Int>()
            byId[l.substring(0, a)]?.let { who += it }
            byName[l.substring(a + 1, b)]?.let { who += it }
            if (who.isEmpty()) continue
            val e = VodEntry.of(l) ?: continue
            for (i in who) if (asks[i].tv || !isEpisode(e.name)) near[i] += e
        }
        return asks.indices.map { choose(near[it], asks[it], keys[it]) }
    }

    private fun choose(near: List<VodEntry>, ask: VodAsk, keys: Set<String>): List<VodEntry> {
        if (ask.tmdb > 0) {
            val same = near.filter { it.tmdb == ask.tmdb && (alike(key(it.name), keys) || it.year > 0 && it.year == ask.year) }
            if (same.isNotEmpty()) return same
        }
        val byName = near.filter { (it.tmdb == 0 || ask.tmdb == 0) && key(it.name) in keys }
        val dated = byName.filter { it.year > 0 && it.year == ask.year }
        if (dated.isNotEmpty()) return one(dated)
        if (!ask.tv || byName.any { it.year > 0 && ask.year > 0 }) return emptyList()
        // A series, one of the two without its year: its name must be one series' alone, here at all.
        return if (near.count { key(it.name) in keys } == byName.size) one(byName) else emptyList()
    }

    private fun one(l: List<VodEntry>): List<VodEntry> = if (l.map { it.tmdb }.distinct().size == 1 && l.map { it.year }.distinct().size == 1) l else emptyList()

    /** Whether a line's name is one of `keys` (its second column, without reading the rest). */
    private fun named(line: String, keys: Set<String>): Boolean {
        val a = line.indexOf('\t') + 1
        return keys.any { line.startsWith(it, a) && line.length > a + it.length && line[a + it.length] == '\t' }
    }

    private fun alike(key: String, keys: Set<String>): Boolean = keys.any { it == key || minOf(it.length, key.length) >= LONG && (it.startsWith(key) || key.startsWith(it)) }

    /**
     * Writes an index: whole, in the old one's place, or (its list cut off) not at all. A list that came empty leaves the old
     * one too, as asked today. How many it had.
     */
    fun write(f: File, fill: ((VodEntry) -> Unit) -> Unit): Int {
        f.parentFile?.mkdirs()
        val part = File(f.path + ".part")
        var n = 0
        try {
            part.bufferedWriter().use { w -> fill { e -> w.write(e.line()); w.write("\n"); n++ } }
            if (n == 0 && f.length() > 0) f.setLastModified(System.currentTimeMillis())
            else if (!part.renameTo(f)) { f.delete(); part.renameTo(f) }
        } finally {
            part.delete()
        }
        return n
    }

    /** Whether an index of `at` is due again. */
    fun old(at: Long, now: Long): Boolean = at <= 0 || now - at > DAY - EARLY || at - now > EARLY

    /** An account's files' name: never its address or its login. */
    fun account(kind: String, server: String, user: String): String {
        val d = java.security.MessageDigest.getInstance("SHA-256").digest("$kind\n$server\n$user".toByteArray())
        return d.take(8).joinToString("") { "%02x".format(it) }
    }

    /** An episode's length from what's said to be seconds; some providers' are sixty times that (a day and more: 216,660 for an hour). */
    fun minutes(seconds: Int): Int = if (seconds < 0) 0 else if (seconds > 86_400) seconds / 3600 else seconds / 60

    /** A series' episodes from the provider's answer (`episodes`: seasons, each a list), in order. */
    fun episodes(o: JSONObject): List<VodEpisode> {
        val out = ArrayList<VodEpisode>()
        fun season(a: JSONArray?, number: Int) {
            for (i in 0 until (a?.length() ?: 0)) {
                val e = a!!.optJSONObject(i) ?: continue
                val ref = e.optString("id")
                val n = e.optInt("episode_num", -1)
                if (ref.isBlank() || ref == "null" || n < 0) continue
                val said = e.optString("title").takeIf { it != "null" }.orEmpty()
                val info = e.optJSONObject("info")      // ([] when there's none)
                fun say(vararg keys: String) = keys.firstNotNullOfOrNull { k -> info?.optString(k)?.trim()?.takeIf { it.isNotEmpty() && it != "null" } }.orEmpty()
                out += VodEpisode(ref, e.optInt("season", number), n, e.optString("container_extension").takeIf { it != "null" }.orEmpty(), if (isEpisode(said)) split(said)?.third.orEmpty() else said,
                    say("movie_image", "cover_big").takeIf { it.startsWith("http") }.orEmpty(), say("plot", "overview"), minutes(info?.optInt("duration_secs") ?: 0), say("releasedate", "release_date", "air_date"))
            }
        }
        val all = o.opt("episodes")
        if (all is JSONObject) for (k in all.keys()) season(all.optJSONArray(k), k.toIntOrNull() ?: 0)
        else if (all is JSONArray) for (i in 0 until all.length()) season(all.optJSONArray(i), i + 1)
        return out.sortedWith(compareBy({ it.season }, { it.number }))
    }
}
