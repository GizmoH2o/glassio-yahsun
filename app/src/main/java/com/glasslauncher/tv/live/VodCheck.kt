package com.glasslauncher.tv.live

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.TreeMap

/**
 * What the provider offers on demand, for checking from a computer (TestHook's `vodcheck`): how many films and series,
 * which fields it fills in, how big its lists are and whether a film can be started from its middle. Written to
 * vod-check.txt and vod-titles.tsv (the app's external files): counts, field names and titles only, never the login,
 * the server or a stream's address.
 */
internal object VodCheck {
    private class Counted(input: InputStream) : FilterInputStream(input) {
        var n = 0L
        override fun read(): Int = super.read().also { if (it >= 0) n++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) n += it }
    }

    fun run(c: Context) {
        val out = StringBuilder()
        val dir = c.getExternalFilesDir(null) ?: return
        fun say(s: String) { out.append(s).append('\n'); AppLog.w("vod check: $s") }
        try {
            say("kind ${Xtream.kind(c)}, max connections ${Xtream.knownMax(c)}")
            if (Xtream.kind(c) != Xtream.XTREAM) return
            val base = Xtream.xmltvUrl(c)
            val api = base.replace("/xmltv.php?", "/player_api.php?") + "&action="
            File(dir, "vod-titles.tsv").bufferedWriter().use { w ->
                categories(api, "get_vod_categories", w, "CM", ::say)
                categories(api, "get_series_categories", w, "CS", ::say)
                val films = list(api, "get_vod_streams", "stream_id", w, "M", ::say)
                val series = list(api, "get_series", "series_id", w, "S", ::say)
                spread(films, 12).forEach { info(api, base, "get_vod_info&vod_id=", it, true, ::say) }
                spread(series, 8).forEach { info(api, base, "get_series_info&series_id=", it, false, ::say) }
            }
        } catch (e: Exception) {
            say("stopped: " + e.javaClass.simpleName)      // (its message may hold the address)
        } finally {
            runCatching { File(dir, "vod-check.txt").writeText(out.toString()) }
            AppLog.w("vod check: done")
        }
    }

    private fun spread(l: List<String>, n: Int): List<String> = if (l.size <= n) l else (0 until n).map { l[(it.toLong() * l.size / n).toInt()] }

    private fun <T> open(url: String, use: (Counted) -> T): T {
        val h = URL(url).openConnection() as HttpURLConnection
        h.connectTimeout = 10_000
        h.readTimeout = 60_000
        h.setRequestProperty("User-Agent", Live.USER_AGENT)
        try {
            if (h.responseCode != 200) throw java.io.IOException("HTTP " + h.responseCode)
            return Counted(h.inputStream).use(use)
        } finally {
            h.disconnect()
        }
    }

    private fun categories(api: String, action: String, w: BufferedWriter, tag: String, say: (String) -> Unit) {
        try {
            val a = open(api + action) { org.json.JSONArray(Xtream.read(it)) }
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { w.write("$tag\t${it.optString("category_id")}\t${it.optString("category_name")}\n") }
            say("$action: ${a.length()}")
        } catch (e: Exception) {
            say("$action failed: ${e.javaClass.simpleName}")
        }
    }

    /** One list, read as a stream: its size, how long it took and how often each field has something in it. */
    private fun list(api: String, action: String, id: String, w: BufferedWriter, tag: String, say: (String) -> Unit): List<String> {
        val ids = ArrayList<String>()
        val filled = TreeMap<String, Int>()
        val ext = TreeMap<String, Int>()
        val t = System.currentTimeMillis()
        try {
            open(api + action) { input ->
                val first = System.currentTimeMillis()
                val r = JsonReader(input.reader())
                r.isLenient = true
                r.beginArray()
                while (r.hasNext()) {
                    val o = HashMap<String, String>()
                    r.beginObject()
                    while (r.hasNext()) {
                        val k = r.nextName()
                        val v = when (r.peek()) {
                            JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
                            JsonToken.BEGIN_ARRAY -> { r.beginArray(); val any = r.hasNext(); while (r.hasNext()) r.skipValue(); r.endArray(); if (any) "[…]" else "" }
                            else -> { r.skipValue(); "" }
                        }
                        if (v.isNotBlank() && v != "0") { filled[k] = (filled[k] ?: 0) + 1; o[k] = v }
                    }
                    r.endObject()
                    o[id]?.let { ids += it }
                    o["container_extension"]?.let { ext[it] = (ext[it] ?: 0) + 1 }
                    fun f(vararg k: String) = k.firstNotNullOfOrNull { o[it] }.orEmpty().replace('\t', ' ').replace('\n', ' ')
                    w.write(listOf(tag, f(id), f("name", "title"), f("year", "releaseDate", "release_date"), f("tmdb", "tmdb_id"), f("imdb", "imdb_id"),
                        f("category_id"), f("container_extension"), f("rating"), f("is_adult"), f("added", "last_modified")).joinToString("\t") + "\n")
                }
                r.endArray()
                say("$action: ${ids.size}, ${input.n / 1024} KB, first byte ${first - t} ms, read ${System.currentTimeMillis() - first} ms")
            }
            say("  filled: " + filled.entries.joinToString { "${it.key} ${it.value}" })
            if (ext.isNotEmpty()) say("  containers: $ext")
        } catch (e: Exception) {
            say("$action failed after ${ids.size}: ${e.javaClass.simpleName}")
        }
        return ids
    }

    /** One title's details: which it has, its episodes' shape, and the start of its file asked for from the middle. */
    private fun info(api: String, base: String, action: String, id: String, film: Boolean, say: (String) -> Unit) {
        try {
            val t = System.currentTimeMillis()
            val o = JSONObject(open(api + action + id) { Xtream.read(it) })
            val i = o.optJSONObject("info") ?: JSONObject()
            fun has(j: JSONObject) = j.keys().asSequence().filter { k -> j.opt(k)?.toString().orEmpty().let { it.isNotBlank() && it != "null" && it != "0" && it != "[]" && it != "{}" } }.sorted().joinToString(",")
            say("${if (film) "film" else "series"} $id (${System.currentTimeMillis() - t} ms): ${has(i)}")
            var ep: JSONObject? = null
            if (!film) {
                val e = o.opt("episodes")
                val seasons = (e as? JSONObject)?.keys()?.asSequence()?.toList().orEmpty()
                say("  episodes as ${e?.javaClass?.simpleName}, seasons ${seasons.joinToString(",")}, " +
                    seasons.sumOf { s -> (e as JSONObject).optJSONArray(s)?.length() ?: 0 } + " episodes")
                ep = seasons.firstOrNull()?.let { (e as JSONObject).optJSONArray(it)?.optJSONObject(0) }
                ep?.let { say("  episode: ${has(it)}; info: ${has(it.optJSONObject("info") ?: JSONObject())}; title \"${it.optString("title")}\"") }
            } else say("  movie_data: ${has(o.optJSONObject("movie_data") ?: JSONObject())}")
            val v = (if (film) i else ep?.optJSONObject("info"))
            say("  tmdb '${i.optString("tmdb_id", i.optString("tmdb"))}' length '${v?.optString("duration_secs")}' video '${v?.optJSONObject("video")?.optString("codec_name")}' ${v?.optJSONObject("video")?.optInt("width")} audio '${v?.optJSONObject("audio")?.optString("codec_name")}'")
            val play = if (film) o.optJSONObject("movie_data") else ep
            val file = play?.optString(if (film) "stream_id" else "id").orEmpty()
            if (file.isNotEmpty()) seek(base, if (film) "movie" else "series", file, play!!.optString("container_extension", "mp4"), say)
        } catch (e: Exception) {
            say("details of $id failed: ${e.javaClass.simpleName}")
        }
    }

    private fun seek(base: String, kind: String, id: String, ext: String, say: (String) -> Unit) {
        val u = android.net.Uri.parse(base)
        val at = base.substringBefore("/xmltv.php") + "/$kind/" + android.net.Uri.encode(u.getQueryParameter("username")) + "/" +
            android.net.Uri.encode(u.getQueryParameter("password")) + "/$id.$ext"
        val t = System.currentTimeMillis()
        val h = URL(at).openConnection() as HttpURLConnection
        try {
            h.connectTimeout = 10_000
            h.readTimeout = 15_000
            h.setRequestProperty("User-Agent", Live.USER_AGENT)
            h.setRequestProperty("Range", "bytes=50000000-50000999")
            val code = h.responseCode
            val total = h.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: 0
            say("  from its middle: HTTP $code in ${System.currentTimeMillis() - t} ms, $ext, ${total / 1048576} MB, type ${h.contentType}")
        } catch (e: Exception) {
            say("  from its middle: ${e.javaClass.simpleName}")
        } finally {
            h.disconnect()
        }
    }
}
