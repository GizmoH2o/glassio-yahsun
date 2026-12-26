package com.glasslauncher.tv.live

import android.content.Context
import android.os.SystemClock
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * A show's picture for Live TV's guide and list (YouTube TV's): the full guide's own when it has one, else the
 * show's backdrop on TMDB, found by its name (with the person's TMDB key; none: no pictures). Looked up once per
 * name and kept while Live TV is open; the images themselves go through LiveLogos (its disk cache).
 */
internal object LiveArt {
    private const val API = "https://api.themoviedb.org/3"
    private const val IMAGES = "https://image.tmdb.org/t/p/w780"
    private val FOUND = HashMap<String, String>()
    private val ASKED = HashSet<String>()
    /** The names TMDB couldn't be asked about, and when: again a little later, not at every frame. */
    private val MISSED = HashMap<String, Long>()
    private const val AGAIN = 60_000L
    private val IO: ExecutorService = Executors.newSingleThreadExecutor()
    /** The TMDB key the answers in FOUND came with: another key (or a first one) asks again. */
    private var keyUsed = ""
    private val BRACKETS = Regex("\\s*[\\[(][^\\])]*[\\])]")
    private val EPISODE_DASH = Regex("\\s+-\\s+(EP|Ep|Episode|S\\d).*$")
    private val EPISODE_CODE = Regex("\\s+S\\d+\\s*E\\d+.*$")

    /** The picture's address for `p`, "" when there's none (yet: `found` runs when the search ends). */
    @JvmStatic
    fun of(c: Context, p: Xtream.Program?, found: Runnable?): String {
        if (p == null) return ""
        if (p.icon != null && !p.icon.isEmpty()) return p.icon
        val name = name(p.title)
        if (name.length < 3) return ""
        val key = Prefs.tmdbKey(c)
        if (key.isEmpty()) {                // nothing asked, nothing kept: a key typed later finds them all
            AppLog.w("art: no TMDB key")
            return ""
        }
        synchronized(FOUND) {
            if (key != keyUsed) {
                keyUsed = key
                FOUND.clear()
                ASKED.clear()
                MISSED.clear()
            }
            val known = FOUND[name]
            if (known != null) return known
            val missed = MISSED[name]
            if (missed != null && SystemClock.elapsedRealtime() - missed < AGAIN) return ""
            if (!ASKED.add(name)) return ""
        }
        val app = c.applicationContext
        AppLog.w("art: asking TMDB for $name")
        IO.execute {
            val url = search(app, name)
            synchronized(FOUND) {
                if (key != keyUsed) {      // another key since: asked again with it
                    ASKED.remove(name)
                } else if (url != null) {
                    FOUND[name] = url
                } else {
                    ASKED.remove(name)     // an error: asked again later
                    MISSED[name] = SystemClock.elapsedRealtime()
                }
            }
            AppLog.w("art: " + name + (if (url == null) ": TMDB couldn't be asked" else if (url.isEmpty()) ": none on TMDB" else ": found"))
            if (url != null && !url.isEmpty() && found != null) found.run()
        }
        return ""
    }

    /** The same name, whatever the case and the punctuation ("Get Jiro" is TMDB's "Get Jiro!"). */
    private fun same(a: String?, b: String?): Boolean {
        val x = Xtream.fold(a).replace(" ", "")
        val y = Xtream.fold(b).replace(" ", "")
        return !x.isEmpty() && x == y
    }

    /** "PL Stories - EP21", "The Repair Shop (HD)": the show's own name. */
    @JvmStatic
    fun name(title: String?): String {
        return if (title == null) "" else title.replace(BRACKETS, "")
            .replace(EPISODE_DASH, "").replace(EPISODE_CODE, "").jtrim()
    }

    /** The backdrop of the show (else the film) with exactly that name; "" none, null when TMDB couldn't be asked. */
    private fun search(c: Context, name: String): String? {
        val key = Prefs.tmdbKey(c)
        if (key.isEmpty()) return ""
        for (kind in arrayOf("tv", "movie")) {
            try {
                val results = get(key, "/search/" + kind + "?query=" + URLEncoder.encode(name, "UTF-8")).optJSONArray("results")
                var i = 0
                while (results != null && i < results.length() && i < 5) {
                    val o = results.optJSONObject(i)
                    if (o != null) {
                        val a = o.optString(if (kind == "tv") "name" else "title")
                        val b = o.optString(if (kind == "tv") "original_name" else "original_title")
                        val path = o.optString("backdrop_path", "")
                        if (path.startsWith("/") && (same(a, name) || same(b, name))) return IMAGES + path
                    }
                    i++
                }
            } catch (e: IOException) {
                return null
            } catch (e: RuntimeException) {
                return null
            } catch (e: JSONException) {
                return null
            }
        }
        return ""
    }

    @JvmStatic
    @Throws(IOException::class, JSONException::class)
    fun get(key: String, path: String): JSONObject {
        val bearer = key.startsWith("eyJ")     // a read access token (v4), else an API key (v3)
        val url = API + path + if (bearer) "" else "&api_key=" + URLEncoder.encode(key, "UTF-8")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        if (bearer) conn.setRequestProperty("Authorization", "Bearer $key")
        try {
            conn.inputStream.use { input -> return JSONObject(Xtream.read(input)) }
        } finally {
            conn.disconnect()
        }
    }
}
