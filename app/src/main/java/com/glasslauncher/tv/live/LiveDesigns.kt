package com.glasslauncher.tv.live

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Designs to keep and share (Live TV › Settings › Design): Custom designs kept by name ("My designs", up to [MAX]), each
 * shared by its 8-digit code and a QR code, applied from the phone page, and the community's: a list curated in the app's
 * repository (designs.json: name, code, author), read once a day while Community designs is on. Nothing is sent anywhere.
 */
internal object LiveDesigns {
    const val MAX = 20
    const val COMMUNITY_URL = "https://raw.githubusercontent.com/GizmoH2o/glassio-yahsun/main/designs.json"
    /** Sent (to Glassio only) when the phone page put a design on: Live TV reads it again. */
    const val THEME = "com.glasslauncher.tv.live.action.THEME"

    private val SPACES = Regex("\\s+")
    private val NOT_DIGITS = Regex("\\D")

    class Design(@JvmField val name: String, @JvmField val code: String, @JvmField val author: String)

    // MARK: - Pure

    private fun tidyName(name: String?): String {
        var n = if (name == null) "" else name.jtrim().replace(SPACES, " ")
        if (n.isEmpty()) n = "My look"
        return if (n.length > 40) n.substring(0, 40) else n
    }

    @JvmStatic
    fun parse(json: String?): MutableList<Design> {
        val out = ArrayList<Design>()
        try {
            val a = JSONArray(json)
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i)
                if (o != null && LiveTheme.validCode(o.optString("code"))) out.add(Design(tidyName(o.optString("name")), o.optString("code"), ""))
            }
        } catch (ignored: JSONException) {
        }
        return out
    }

    private fun write(list: List<Design>): String {
        val a = JSONArray()
        try {
            for (d in list) a.put(JSONObject().put("name", d.name).put("code", d.code))
        } catch (ignored: JSONException) {
        }
        return a.toString()
    }

    /** The list with `code` added as `name`; null when it's full or the code isn't a design. */
    @JvmStatic
    fun add(json: String?, name: String?, code: String): String? {
        if (!LiveTheme.validCode(code)) return null
        val list = parse(json)
        val named = tidyName(name)
        val at = list.indexOfFirst { it.name.equals(named, true) }      // the same name: made again
        if (at >= 0) list[at] = Design(list[at].name, code, "")
        else if (list.size >= MAX) return null
        else list.add(Design(named, code, ""))
        return write(list)
    }

    @JvmStatic
    fun rename(json: String?, i: Int, name: String?): String {
        val list = parse(json)
        if (i >= 0 && i < list.size) list[i] = Design(tidyName(name), list[i].code, "")
        return write(list)
    }

    @JvmStatic
    fun remove(json: String?, i: Int): String {
        val list = parse(json)
        if (i >= 0 && i < list.size) list.removeAt(i)
        return write(list)
    }

    /** The community's designs from designs.json: those with a name and a good code, each name once. */
    @JvmStatic
    fun community(json: String?): MutableList<Design> {
        val out = ArrayList<Design>()
        val names = HashSet<String>()
        try {
            val a = JSONObject(json).optJSONArray("designs")
            var i = 0
            while (a != null && i < a.length()) {
                val o = a.optJSONObject(i)
                if (o != null) {
                    val name = o.optString("name").jtrim()
                    val code = o.optString("code").jtrim()
                    if (!(name.isEmpty() || !LiveTheme.validCode(code) || !names.add(name.lowercase()))) {
                        out.add(Design(if (name.length > 40) name.substring(0, 40) else name, code, o.optString("author").jtrim()))
                    }
                }
                i++
            }
        } catch (ignored: JSONException) {
        }
        return out
    }

    // MARK: - Kept on the TV

    private fun file(c: Context): File = File(c.applicationContext.filesDir, "live-designs.json")

    private fun read(f: File): String {
        if (!f.exists()) return "[]"
        return try {
            FileInputStream(f).use { input -> Xtream.read(input) }
        } catch (e: IOException) {
            "[]"
        }
    }

    @JvmStatic
    fun mine(c: Context): MutableList<Design> {
        synchronized(this) {
            return parse(read(file(c)))
        }
    }

    /** Each one's name by its code, in today's digits. */
    fun names(c: Context): Map<String, String> = mine(c).mapNotNull { d -> LiveTheme.partsOf(d.code)?.let { LiveTheme.codeOf(it) to d.name } }.toMap()

    private fun save(c: Context, json: String) {
        try {
            Xtream.write(file(c), json)
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep the designs")
        }
    }

    /** False when there are [MAX] already. */
    @JvmStatic
    fun keep(c: Context, name: String?, code: String): Boolean {
        synchronized(this) {
            val j = add(read(file(c)), name, code) ?: return false
            save(c, j)
            return true
        }
    }

    @JvmStatic
    fun rename(c: Context, i: Int, name: String?) {
        synchronized(this) {
            save(c, rename(read(file(c)), i, name))
        }
    }

    @JvmStatic
    fun remove(c: Context, i: Int) {
        synchronized(this) {
            save(c, remove(read(file(c)), i))
        }
    }

    // MARK: - The community's

    /** The test hook's: the community list from this file instead (the app's external files). */
    @JvmField @Volatile var testFile: String? = null

    /** The community's designs (read again once a day; the last ones kept). Blocking. */
    @JvmStatic
    fun community(c: Context): MutableList<Design> {
        val test = testFile
        if (test != null) return community(read(File(test)))
        val cache = File(c.applicationContext.cacheDir, "live-community-designs.json")
        if (!cache.exists() || System.currentTimeMillis() - cache.lastModified() > 24 * 3600_000L) {
            try {
                val h = URL(COMMUNITY_URL).openConnection() as HttpURLConnection
                h.connectTimeout = 8000
                h.readTimeout = 10000
                h.setRequestProperty("User-Agent", "GlassioYahsun")
                try {
                    if (h.responseCode == 200) Xtream.write(cache, Xtream.read(h.inputStream))
                } finally {
                    h.disconnect()
                }
            } catch (e: IOException) {
                AppLog.w("live: the community designs couldn't be read: " + e.message)
            }
        }
        return community(read(cache))
    }

    // MARK: - From the phone page (Home's process)

    /** A design code put on: the theme read first (its other choices kept), Custom from the code, Live TV told. */
    @JvmStatic
    fun apply(c: Context, code: String?): String {
        val k = if (code == null) "" else code.replace(NOT_DIGITS, "")
        if (!LiveTheme.validCode(k)) throw IllegalArgumentException("That isn't a look code (8 digits)")
        synchronized(LiveTheme::class.java) {
            LiveTheme.load(c)
            LiveTheme.useCode(c, k)
        }
        c.sendBroadcast(Intent(THEME).setPackage(c.packageName))
        return "Look $k is on: Live TV shows it"
    }

    /** The small page a shared QR code opens: the design's name, its colors and its code. */
    @JvmStatic
    fun page(code: String?, name: String?): String {
        val k = if (code == null) "" else code.replace(NOT_DIGITS, "")
        if (!LiveTheme.validCode(k)) return "<!doctype html><meta charset=utf-8><p>Not a look code."
        val s = LiveTheme.swatch(k)
        val sw = StringBuilder()
        val what = arrayOf("Background", "Panels", "Guide", "Focus", "On the focus", "Highlights")
        var i = 0
        while (i < s.size && i < what.size) {
            sw.append("<div class=s><i style=\"background:#").append(String.format(Locale.ROOT, "%06X", s[i] and 0xFFFFFF))
                .append("\"></i>").append(what[i]).append("</div>")
            i++
        }
        var n = if (name == null || name.jtrim().isEmpty()) "A Glassio look" else name.jtrim()
        n = n.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        if (n.length > 60) n = n.substring(0, 60)
        return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content=\"width=device-width,initial-scale=1\"><title>" + n +
            "</title><style>body{margin:0;background:#0b0b0d;color:#fff;font:16px/1.5 -apple-system,Roboto,sans-serif}main{max-width:520px;margin:0 auto;padding:24px 16px}" +
            "h1{font-size:24px;margin:0 0 4px}.c{font:700 34px monospace;letter-spacing:.12em;margin:18px 0}.s{display:flex;align-items:center;gap:10px;margin:6px 0;color:#b3b3b8}" +
            ".s i{width:44px;height:28px;border-radius:8px;border:1px solid #333;display:inline-block}p{color:#b3b3b8}</style></head><body><main><h1>" + n +
            "</h1><p>A Live TV look for Glassio Yahsun.</p>" + sw + "<div class=c>" + k.substring(0, 4) + " " + k.substring(4) +
            "</div><p>On your TV: Settings › Live TV › Live TV look › Look code, and type these 8 digits. Or paste them in Apply a look on your TV's phone page.</p></main></body></html>"
    }
}
