package com.glasslauncher.tv.live

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.regex.Pattern

/**
 * An M3U playlist: each #EXTINF line's channel (its name, logo, group, guide id and number) and the address under it,
 * in Xtream's saved form ("url" each channel's address). Movies and series in the same list (Xtream's /movie/ and
 * /series/, files like .mp4) are left out: Live TV is live channels. The list's own guide link (x-tvg-url) comes along.
 */
internal object LiveM3u {
    private val ATTR = Pattern.compile("([A-Za-z0-9_-]+)=\"([^\"]*)\"")

    class Parsed {
        @JvmField var list: JSONObject? = null
        @JvmField var guide = ""
        @JvmField var channels = 0
    }

    @JvmStatic
    @Throws(IOException::class)
    fun parse(body: String?): Parsed {
        if (body == null || !body.contains("#EXTINF")) {
            throw IOException(Ui.tr("Este link não é uma lista M3U.", "That link isn't an M3U playlist."))
        }
        val out = Parsed()
        val groups = LinkedHashMap<String, String>()
        val ids = HashSet<Int>()
        val chans = JSONArray()
        val lines = body.jsplit("\r?\n")
        var attrs: Map<String, String>? = null
        var name: String? = null
        var group: String? = null
        try {
            for (raw in lines) {
                val line = raw.jtrim()
                if (line.isEmpty()) continue
                if (line.startsWith("#EXTM3U")) {
                    val head = attrs(line)
                    val g = if (head.containsKey("x-tvg-url")) head["x-tvg-url"] else head["url-tvg"]
                    if (g != null) out.guide = g.jsplit(",")[0].jtrim()
                } else if (line.startsWith("#EXTINF")) {
                    val comma = commaAfterAttributes(line)
                    val a = attrs(if (comma < 0) line else line.substring(0, comma))
                    attrs = a
                    name = if (comma < 0) "" else line.substring(comma + 1).jtrim()
                    group = a["group-title"]
                } else if (line.startsWith("#EXTGRP:")) {
                    if (group == null || group.isEmpty()) group = line.substring(8).jtrim()
                } else if (!line.startsWith("#") && attrs != null) {
                    val a: Map<String, String> = attrs
                    if (live(line)) {
                        if (name == null || name.isEmpty()) name = if (a.containsKey("tvg-name")) a["tvg-name"] else line
                        val g = if (group == null || group.isEmpty()) Ui.tr("Outros", "Other") else group
                        var gid = groups[g]
                        if (gid == null) {
                            gid = "g" + (groups.size + 1)
                            groups[g] = gid
                        }
                        var id = (line.hashCode() and 0x7fffffff) % 1_000_000_000 + 1     // the same each refresh: favorites keep
                        while (!ids.add(id)) id = id % 1_000_000_000 + 1
                        var num = 0
                        try {
                            num = Integer.parseInt(if (a.containsKey("tvg-chno")) a["tvg-chno"]!!.jtrim() else "0")
                        } catch (ignored: NumberFormatException) {
                        }
                        // Catch-up, as the playlist describes it (a source alone means the default kind).
                        val source = if (a.containsKey("catchup-source")) a["catchup-source"]!! else ""
                        val kind = if (a.containsKey("catchup")) a["catchup"]!!.jtrim() else if (source.isEmpty()) "" else "default"
                        val days = LiveCatchup.days(kind, if (a.containsKey("catchup-days")) a["catchup-days"] else "",
                            if (a.containsKey("tvg-rec")) a["tvg-rec"] else "")
                        chans.put(JSONObject().put("id", id).put("num", if (num > 0) num else chans.length() + 1).put("name", name)
                            .put("logo", if (a.containsKey("tvg-logo")) a["tvg-logo"] else "")
                            .put("epg", if (a.containsKey("tvg-id")) a["tvg-id"] else "")
                            .put("cat", gid).put("arch", if (kind.isEmpty()) 0 else days).put("url", line)
                            .put("cu", kind).put("cus", source))
                    }
                    attrs = null
                    name = null
                    group = null
                }
            }
            val cats = JSONArray()
            for ((key, value) in groups) cats.put(JSONObject().put("id", value).put("name", key))
            out.list = JSONObject().put("categories", cats).put("channels", chans)
        } catch (e: JSONException) {
            throw IOException(e.message)
        }
        out.channels = chans.length()
        if (out.channels == 0) throw IOException(Ui.tr("A lista não tem canais ao vivo.", "The playlist has no live channels."))
        return out
    }

    /** A live channel's address (not a movie or an episode). */
    private fun live(url: String): Boolean {
        val u = url.lowercase()
        if (u.contains("/movie/") || u.contains("/series/")) return false
        val q = u.indexOf('?')
        val path = if (q < 0) u else u.substring(0, q)
        return !(path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".avi") || path.endsWith(".mov"))
    }

    /** The name's comma: the first one outside the attributes' quotes. */
    private fun commaAfterAttributes(line: String): Int {
        var quoted = false
        for (i in 0 until line.length) {
            val ch = line[i]
            if (ch == '"') quoted = !quoted
            else if (ch == ',' && !quoted) return i
        }
        return -1
    }

    private fun attrs(line: String): Map<String, String> {
        val m = HashMap<String, String>()
        val x = ATTR.matcher(line)
        while (x.find()) m[x.group(1)!!.lowercase()] = x.group(2)!!.jtrim()
        return m
    }
}
