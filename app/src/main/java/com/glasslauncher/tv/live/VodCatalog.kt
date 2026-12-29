package com.glasslauncher.tv.live

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * What the provider has on demand: its two lists read once a day in Live TV's process into an index of the playlist's own
 * (VodIndex), which any of Glassio's processes looks a title up in. An M3U playlist's come with its channels.
 */
object VodCatalog {
    private const val DIR = "vod"
    private const val FILMS = "films"
    private const val SERIES = "series"
    private const val EPISODES = "episodes"

    private fun file(c: Context, list: String): File = File(File(c.filesDir, DIR), Xtream.accountId(c) + "-" + list + ".idx")

    /** Home's settings, as they are now (it writes them in a process of its own). */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun prefs(c: Context): android.content.SharedPreferences = c.applicationContext.getSharedPreferences("glass", Context.MODE_MULTI_PROCESS)

    /** Settings › My List and catalogs › On demand. */
    @JvmStatic
    fun on(c: Context): Boolean = prefs(c).getBoolean("onDemand", true)

    /** Whether the playlist in use has films or series on demand (so far as it's known). */
    @JvmStatic
    fun has(c: Context): Boolean = file(c, FILMS).length() > 0 || file(c, SERIES).length() > 0

    private val refreshing = Any()

    /** Reads the lists again when they're a day old (`now`: whatever their age). Live TV's process, a background thread. */
    @JvmStatic
    fun refresh(c: Context, now: Boolean = false) {
        if (!on(c) || !Xtream.signedIn(c) || Xtream.kind(c) != Xtream.XTREAM) return
        synchronized(refreshing) {
            for ((list, action, id) in listOf(Triple(FILMS, "get_vod_streams", "stream_id"), Triple(SERIES, "get_series", "series_id"))) {
                val f = file(c, list)
                if (!now && !VodIndex.old(f.lastModified(), System.currentTimeMillis())) continue
                try {
                    val t = System.currentTimeMillis()
                    val n = VodIndex.write(f) { out -> open(Xtream.apiUrl(c, action)) { entries(it, id, out) } }
                    AppLog.w("on demand: $n $list, in ${System.currentTimeMillis() - t} ms")
                } catch (e: Exception) {
                    AppLog.w("on demand: $list not read: " + e.javaClass.simpleName)      // (its message may hold the address)
                }
            }
            // Other playlists' that are gone.
            File(c.filesDir, DIR).listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 60L * 24 * 3600_000 }?.forEach { it.delete() }
        }
    }

    /** An M3U playlist just read: its films and series. */
    @JvmStatic
    fun fromM3u(c: Context, body: String) {
        try {
            val v = VodM3u.read(body.lineSequence())
            VodIndex.write(file(c, FILMS)) { out -> v.films.forEach(out) }
            VodIndex.write(file(c, SERIES)) { out -> v.series.forEach(out) }
            VodIndex.write(file(c, EPISODES)) { out -> v.episodes.forEach(out) }
        } catch (e: IOException) {
            AppLog.w("on demand: the playlist's not kept: " + e.javaClass.simpleName)
        }
    }

    /** The title's copies, the first the one to play; none when the provider hasn't it, or it isn't sure. Background thread. */
    @JvmStatic
    fun find(c: Context, ask: VodAsk): List<VodEntry> {
        if (!on(c)) return emptyList()
        val f = file(c, if (ask.tv) SERIES else FILMS)
        if (f.length() == 0L) return emptyList()
        return try {
            f.bufferedReader().useLines { VodIndex.find(it, ask) }
        } catch (e: IOException) {
            emptyList()      // written again this moment
        }
    }

    /** Many at once, films and series: each as [find] has it. Background thread. */
    @JvmStatic
    fun findAll(c: Context, asks: List<VodAsk>): List<List<VodEntry>> {
        val out = MutableList<List<VodEntry>>(asks.size) { emptyList() }
        if (!on(c)) return out
        for (tv in listOf(false, true)) {
            val which = asks.indices.filter { asks[it].tv == tv }
            val f = file(c, if (tv) SERIES else FILMS)
            if (which.isEmpty() || f.length() == 0L) continue
            try {
                f.bufferedReader().useLines { l -> VodIndex.findAll(l, which.map { asks[it] }) }.forEachIndexed { n, l -> out[which[n]] = l }
            } catch (e: IOException) {      // written again this moment
            }
        }
        return out
    }

    private var lastSeries = ""
    private var lastEpisodes: List<VodEpisode> = emptyList()
    private var lastAt = 0L

    /** A series' episodes (asked of the provider, kept ten minutes); IOException when it doesn't answer. Background thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun episodes(c: Context, series: VodEntry): List<VodEpisode> {
        val key = Xtream.accountId(c) + series.ref
        synchronized(this) { if (key == lastSeries && System.currentTimeMillis() - lastAt < 600_000L) return lastEpisodes }
        val l = if (Xtream.kind(c) == Xtream.M3U) file(c, EPISODES).bufferedReader().useLines { VodM3u.episodes(it, series) }
        else VodIndex.episodes(try { open(Xtream.apiUrl(c, "get_series_info&series_id=" + series.ref)) { JSONObject(Xtream.read(it)) } }
            catch (e: org.json.JSONException) { throw IOException("unexpected answer") })
        synchronized(this) { lastSeries = key; lastEpisodes = l; lastAt = System.currentTimeMillis() }
        return l
    }

    @Throws(IOException::class)
    private fun <T> open(url: String, use: (InputStream) -> T): T {
        val h = URL(url).openConnection() as HttpURLConnection
        h.connectTimeout = 10_000
        h.readTimeout = 60_000
        h.setRequestProperty("User-Agent", Live.USER_AGENT)
        try {
            if (h.responseCode != 200) throw IOException("HTTP " + h.responseCode)
            return h.inputStream.use(use)
        } finally {
            h.disconnect()
        }
    }

    /** The list read as it comes: whole, it would be 13 MB of text. */
    private fun entries(input: InputStream, id: String, out: (VodEntry) -> Unit) {
        val r = JsonReader(input.reader())
        r.isLenient = true
        if (r.peek() != JsonToken.BEGIN_ARRAY) { r.skipValue(); return }      // a provider with none: {} or an error
        r.beginArray()
        while (r.hasNext()) {
            if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
            var ref = ""; var name = ""; var tmdb = 0; var ext = ""; var date = ""
            r.beginObject()
            while (r.hasNext()) {
                val k = r.nextName()
                if (r.peek() != JsonToken.STRING && r.peek() != JsonToken.NUMBER) { r.skipValue(); continue }
                when (k) {
                    id -> ref = r.nextString()
                    "name", "title" -> r.nextString().let { if (it.isNotBlank() && (name.isEmpty() || k == "name")) name = it }
                    "tmdb", "tmdb_id" -> r.nextString().trim().toIntOrNull()?.let { if (it > 0) tmdb = it }
                    "container_extension" -> ext = r.nextString()
                    "year", "releaseDate", "release_date" -> r.nextString().let { if (it.isNotBlank() && it != "0") date = it }
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (ref.isBlank() || name.isBlank()) continue
            val year = VodIndex.yearOf(name).takeIf { it > 0 } ?: Regex("(?:19|20)\\d\\d").find(date)?.value?.toInt() ?: 0
            out(VodEntry(ref, tmdb, year, ext, 0, 0, name))
        }
        r.endArray()
    }
}
