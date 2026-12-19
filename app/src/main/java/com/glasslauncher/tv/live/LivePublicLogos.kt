package com.glasslauncher.tv.live

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Channel logos from iptv-org's open database (github.com/iptv-org/database, public domain): about 35,000 logos,
 * most of them PNGs around 450 px wide, for channels known by name and country. Fetched once a week while Live TV ›
 * Settings › Channel logos is Public database (two files, about 14 MB), kept as a small index of name, country and
 * the best logo's address; a channel finds its logo by its name (country tag and picture tags off) and its country.
 */
internal object LivePublicLogos {
    private const val CHANNELS = "https://iptv-org.github.io/api/channels.json"
    private const val LOGOS = "https://iptv-org.github.io/api/logos.json"
    /** v2: with each channel's id too (guides that use iptv-org's ids, TLC.us, find it exactly). */
    private const val INDEX = "live-public-logos-2.tsv"
    private const val OLD_INDEX = "live-public-logos.tsv"
    private const val FRESH = 7L * 24 * 3600_000L
    /** After a fetch that failed, how long before the next (not on every opening: it's 14 MB). */
    private const val RETRY = 6 * 3600_000L
    /** When the database was last asked for; the matches the last look-up found. */
    private const val TRIED = "live-public-logos.tried"
    private const val MATCHES = "live-public-matches.json"
    /**
     * When the database was last found unchanged (the index is as current as at that time), and what its two files
     * were said to be (ETag and Last-Modified), to ask "only if changed" next time.
     */
    private const val CHECKED = "live-public-logos.checked"
    private const val VALIDATORS = "live-public-logos.etag"

    /** The index: a folded name to its entries, each {country, logo address}. */
    class Index {
        @JvmField val byName: MutableMap<String, MutableList<Array<String>>> = HashMap()
    }

    private var cached: Index? = null
    private var cachedAt = 0L

    /**
     * The index, fetched again when it's a week old (or missing); null when there's none and it can't be had.
     * Blocking: the first time downloads the database.
     */
    @JvmStatic
    fun index(c: Context): Index? {
        synchronized(this) {
            val f = File(c.filesDir, INDEX)
            File(c.filesDir, OLD_INDEX).delete()
            if (due(c)) {
                touch(File(c.filesDir, TRIED))
                try {
                    if (f.exists() && unchanged(c)) {       // nothing new since: no download, the index and its matches stay
                        touch(File(c.filesDir, CHECKED))
                        AppLog.w("live: public logos: the database hasn't changed")
                    } else {
                        val validators = HashMap<String, Array<String>>()
                        build(f, validators)
                        saveValidators(c, validators)
                        AppLog.w("live: public logos: index built")
                    }
                } catch (e: IOException) {
                    AppLog.w("live: public logos: " + e.message)     // an old index (if any) still serves
                } catch (e: RuntimeException) {
                    AppLog.w("live: public logos: " + e.message)
                }
            }
            if (!f.exists()) return null
            if (cached == null || cachedAt != f.lastModified()) {
                val idx = Index()
                try {
                    BufferedReader(InputStreamReader(FileInputStream(f), StandardCharsets.UTF_8)).use { input ->
                        while (true) {
                            val line = input.readLine() ?: break
                            val p = line.split("\t")
                            if (p.size != 3 || p[0].isEmpty() || p[2].isEmpty()) continue
                            var list = idx.byName[p[0]]
                            if (list == null) {
                                list = ArrayList(2)
                                idx.byName[p[0]] = list
                            }
                            list.add(arrayOf(p[1], p[2]))
                        }
                    }
                } catch (e: IOException) {
                    return null
                }
                cached = idx
                cachedAt = f.lastModified()
            }
            return cached
        }
    }

    /** When the index was made (its file's time), 0 without one. */
    @JvmStatic
    fun indexAt(c: Context): Long {
        val f = File(c.filesDir, INDEX)
        return if (f.exists()) f.lastModified() else 0
    }

    /** Whether the database is to be fetched: no index, or a week old; not again within hours of a try that failed. */
    @JvmStatic
    fun due(c: Context): Boolean {
        var at = indexAt(c)
        val now = System.currentTimeMillis()
        if (at != 0L) at = Math.max(at, File(c.filesDir, CHECKED).lastModified())
        if (at != 0L && now - at <= FRESH) return false
        val tried = File(c.filesDir, TRIED)
        return !tried.exists() || now - tried.lastModified() > RETRY
    }

    private fun touch(f: File) {
        try {
            if (!f.exists()) FileOutputStream(f).close()
            f.setLastModified(System.currentTimeMillis())
        } catch (ignored: IOException) {
        }
    }

    /**
     * What the last look-up matched, kept so the next opening has the logos at once without reading the database:
     * each channel (its id) with what it was matched by (`signature`) and its logo ("" for none), and the index's time.
     */
    /** The matches last read, for the file as it was then (its time and size); read-only to callers. */
    private var read: Matches? = null
    private var readStamp = -1L

    class Matches {
        @JvmField var indexAt = 0L
        /** The channels' fingerprint when they were matched (Live.logoPrint): the same, every match still holds. */
        @JvmField var print = 0L
        @JvmField val byId: MutableMap<Int, Array<String>> = HashMap()
    }

    /** A channel's name, country and guide id, as matched: a channel renamed or moved is looked up again. */
    @JvmStatic
    fun signature(name: String?, country: String?, epg: String?): String {
        return name + "\t" + (country ?: "") + "\t" + (epg ?: "")
    }

    @JvmStatic
    fun matches(c: Context): Matches {
        synchronized(this) {
            val m = Matches()
            val f = File(c.filesDir, MATCHES)
            if (!f.exists()) return m
            // Read already (Live TV opening reads it beside the channels, not after them): that one, for the same file.
            val stamp = f.lastModified() * 31 + f.length()
            val had = read
            if (had != null && readStamp == stamp) return had
            read = m
            readStamp = stamp
            try {
                FileInputStream(f).use { input ->
                    val o = JSONObject(Xtream.read(input))
                    m.indexAt = o.optLong("at")
                    m.print = o.optLong("fp")
                    val all = o.optJSONObject("m")
                    val it = all?.keys()
                    while (it != null && it.hasNext()) {
                        val id = it.next()
                        val a = all.optJSONArray(id)
                        if (a != null && a.length() == 2) m.byId[Integer.parseInt(id)] = arrayOf(a.optString(0), a.optString(1))
                    }
                }
            } catch (e: IOException) {
                m.byId.clear()
            } catch (e: JSONException) {
                m.byId.clear()
            } catch (e: NumberFormatException) {
                m.byId.clear()
            }
            return m
        }
    }

    @JvmStatic
    fun saveMatches(c: Context, indexAt: Long, byId: Map<Int, Array<String>>) {
        synchronized(this) {
            saveMatches(c, indexAt, byId, 0)
        }
    }

    @JvmStatic
    fun saveMatches(c: Context, indexAt: Long, byId: Map<Int, Array<String>>, print: Long) {
        synchronized(this) {
            try {
                val all = JSONObject()
                for ((key, value) in byId) {
                    all.put(key.toString(), JSONArray().put(value[0]).put(value[1]))
                }
                Xtream.write(File(c.filesDir, MATCHES), JSONObject().put("at", indexAt).put("fp", print).put("m", all).toString())
            } catch (e: IOException) {
                AppLog.w("live: couldn't keep the public logos' matches")
            } catch (e: JSONException) {
                AppLog.w("live: couldn't keep the public logos' matches")
            }
        }
    }

    /** The database read into the index file: each channel's names (and other names) with its best logo. */
    /**
     * Whether neither of the database's files changed since the index was made: each asked "only if changed" with what
     * the server said of it then (ETag, Last-Modified); a 304 is that answer, without the file.
     */
    @Throws(IOException::class)
    private fun unchanged(c: Context): Boolean {
        val known = validators(c)
        for (url in arrayOf(LOGOS, CHANNELS)) {
            val v = known[url]
            if (v == null || v[0].isEmpty() && v[1].isEmpty()) return false
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", Live.USER_AGENT)
            if (!v[0].isEmpty()) conn.setRequestProperty("If-None-Match", v[0])
            if (!v[1].isEmpty()) conn.setRequestProperty("If-Modified-Since", v[1])
            try {
                if (conn.responseCode != HttpURLConnection.HTTP_NOT_MODIFIED) return false
            } finally {
                conn.disconnect()
            }
        }
        return true
    }

    private fun validators(c: Context): Map<String, Array<String>> {
        val out = HashMap<String, Array<String>>()
        val f = File(c.filesDir, VALIDATORS)
        if (!f.exists()) return out
        try {
            FileInputStream(f).use { input ->
                val o = JSONObject(Xtream.read(input))
                val it = o.keys()
                while (it.hasNext()) {
                    val url = it.next()
                    val a = o.optJSONArray(url)
                    if (a != null && a.length() == 2) out[url] = arrayOf(a.optString(0), a.optString(1))
                }
            }
        } catch (ignored: IOException) {
        } catch (ignored: JSONException) {
        }
        return out
    }

    private fun saveValidators(c: Context, v: Map<String, Array<String>>) {
        try {
            val o = JSONObject()
            for ((key, value) in v) o.put(key, JSONArray().put(value[0]).put(value[1]))
            Xtream.write(File(c.filesDir, VALIDATORS), o.toString())
        } catch (ignored: IOException) {
        } catch (ignored: JSONException) {
        }
    }

    @Throws(IOException::class)
    private fun build(out: File, validators: MutableMap<String, Array<String>>) {
        val best = HashMap<String, String>()
        val bestScore = HashMap<String, Int>()
        open(LOGOS, validators).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var channel: String? = null
                var url: String? = null
                var format: String? = null
                var feed: String? = null
                var inUse = true
                var width = 0
                r.beginObject()
                while (r.hasNext()) {
                    val key = r.nextName()
                    if (r.peek() == JsonToken.NULL) {
                        r.nextNull()
                        continue
                    }
                    when (key) {
                        "channel" -> channel = r.nextString()
                        "url" -> url = r.nextString()
                        "format" -> format = r.nextString()
                        "feed" -> feed = r.nextString()
                        "in_use" -> inUse = r.nextBoolean()
                        "width" -> width = r.nextInt()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                if (channel == null || url == null || !inUse || !url.startsWith("https://")) continue
                val score = score(format, feed == null, width)
                if (score < 0) continue
                val had = bestScore[channel]
                if (had == null || score > had) {
                    best[channel] = url
                    bestScore[channel] = score
                }
            }
            r.endArray()
        }
        val part = File(out.path + ".part")
        var rows = 0
        open(CHANNELS, validators).use { r ->
            BufferedWriter(OutputStreamWriter(FileOutputStream(part), StandardCharsets.UTF_8)).use { w ->
                r.beginArray()
                while (r.hasNext()) {
                    var id: String? = null
                    var name: String? = null
                    var country: String? = ""
                    val names = ArrayList<String>()
                    r.beginObject()
                    while (r.hasNext()) {
                        val key = r.nextName()
                        if (r.peek() == JsonToken.NULL) {
                            r.nextNull()
                            continue
                        }
                        when (key) {
                            "id" -> id = r.nextString()
                            "name" -> name = r.nextString()
                            "country" -> country = r.nextString()
                            "alt_names" -> {
                                r.beginArray()
                                while (r.hasNext()) names.add(r.nextString())
                                r.endArray()
                            }
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    val url = (if (id == null) null else best[id]) ?: continue
                    if (name == null) continue
                    names.add(0, name)
                    val code = LiveCountry.code(country, false)
                    w.write(ID + id!!.lowercase(Locale.ROOT) + "\t" + (code ?: "") + "\t" + url + "\n")
                    for (n in names) {
                        val key = key(n)
                        if (key.isEmpty()) continue
                        w.write(key + "\t" + (code ?: "") + "\t" + url + "\n")
                        rows++
                    }
                }
                r.endArray()
            }
        }
        if (rows == 0 || !part.renameTo(out) && !(out.delete() && part.renameTo(out))) {
            part.delete()
            throw IOException("the logo database came empty")
        }
    }

    /** A logo's worth: one Android draws (no SVG), the channel's main one (not a feed's), the sharper the better. */
    @JvmStatic
    fun score(format: String?, mainFeed: Boolean, width: Int): Int {
        if (format == null) return -1
        val f = when (format.uppercase(Locale.ROOT)) {
            "PNG" -> 30      // see-through, as logos look best on the guide's tiles
            "WEBP" -> 20
            "JPEG" -> 0
            else -> return -1
        }
        return (if (mainFeed) 10_000 else 0) + Math.min(width, 1000) + f
    }

    /** One of the database's files, read as it comes (compressed on the way: Android asks for gzip); what the server says of it into `validators`. */
    @Throws(IOException::class)
    private fun open(url: String, validators: MutableMap<String, Array<String>>): JsonReader {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", Live.USER_AGENT)
        if (conn.responseCode != 200) {
            conn.disconnect()
            throw IOException("the logo database answered " + conn.responseCode)
        }
        val etag = conn.getHeaderField("ETag")
        val modified = conn.getHeaderField("Last-Modified")
        validators[url] = arrayOf(etag ?: "", modified ?: "")
        val input = conn.inputStream
        return JsonReader(InputStreamReader(BufferedInputStream(input, 64 * 1024), StandardCharsets.UTF_8))
    }

    // MARK: - Finding a channel's

    /** The words after a name that aren't it (a picture's, a feed's), dropped on both sides before comparing. */
    private val EXTRA: Set<String> = HashSet(listOf("hd", "fhd", "uhd",
        "sd", "4k", "8k", "hevc", "h265", "h264", "1080p", "720p", "1080", "720", "raw", "hq", "backup", "low", "latency",
        "tv"))
    /** A region of a channel that has others (TLC West): the same logo as the channel itself. */
    private val REGION: Set<String> = HashSet(listOf("east", "west",
        "pacific", "central", "north", "south", "1", "2"))

    /** An id's key in the index (a name's never starts with it: names are folded). */
    private const val ID = "@"

    /** A guide's channel id as iptv-org writes its ids: "TLC.us" (a feed's "@East" off), lower case. */
    @JvmStatic
    fun idKey(epg: String?): String {
        if (epg == null) return ""
        var e = epg.jtrim()
        val at = e.indexOf('@')
        if (at >= 0) e = e.substring(0, at)
        return if (e.isEmpty()) "" else ID + e.lowercase(Locale.ROOT)
    }

    /** As find(), the guide's id first: when it's iptv-org's, that channel's logo exactly. */
    @JvmStatic
    fun find(byName: Map<String, List<Array<String>>>, name: String?, country: String?, epg: String?): String? {
        val id = idKey(epg)
        if (!id.isEmpty()) {
            val exact = byName[id]
            if (exact != null && !exact.isEmpty()) return exact[0][1]
        }
        return find(byName, name, country)
    }

    /** A name as the index keeps it: folded, without the words that aren't the name. */
    @JvmStatic
    fun key(name: String?): String {
        val w = Xtream.fold(name).jsplit(" ")
        val b = StringBuilder()
        for (s in w) if (!s.isEmpty() && !EXTRA.contains(s)) b.append(if (b.length == 0) "" else " ").append(s)
        return b.toString()
    }

    /**
     * The logo for a channel called `name` (its country tag off) in `country` ("" unknown), or null. The country's
     * own first; without one (or when it isn't listed), the logo most of the name's countries share.
     */
    @JvmStatic
    fun find(byName: Map<String, List<Array<String>>>, name: String?, country: String?): String? {
        val k = key(name)
        var list = byName[k]
        if (list == null) {     // "TLC West": TLC's
            val w = k.jsplit(" ")
            if (w.size > 1 && REGION.contains(w[w.size - 1])) list = byName[k.substring(0, k.lastIndexOf(' '))]
        }
        if (list == null || list.isEmpty()) return null
        if (country != null && !country.isEmpty()) for (e in list) if (e[0] == country) return e[1]
        val count = HashMap<String, Int>()
        var top: String? = null
        var topCount = 0
        for (e in list) {
            val n = count.merge(e[1], 1) { a, b -> a + b }!!
            if (n > topCount) {
                top = e[1]
                topCount = n
            }
        }
        return top
    }
}
