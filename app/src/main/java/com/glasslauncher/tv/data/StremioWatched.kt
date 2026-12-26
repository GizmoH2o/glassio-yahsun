package com.glasslauncher.tv.data

import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Which episodes of a series are watched, as Stremio keeps them in its library item: "tt2934286:1:5:5:eJyTZwAAAEAAIA==",
 * the last one watched, its place in the list, and a bit for each episode (deflated, in base64). The bits only mean
 * something beside the series' episodes in Stremio's own order. Pure.
 */
object StremioWatched {
    class Video(val id: String, val season: Int, val episode: Int, val released: Long)

    /** A series' episodes as Stremio orders them: by season and number, the specials last. */
    fun order(videos: JSONArray?): List<Video> = (0 until (videos?.length() ?: 0)).mapNotNull { videos!!.optJSONObject(it) }.mapNotNull { o ->
        val n = o.optInt("episode", o.optInt("number", -1))
        if (o.optString("id").isBlank() || !o.has("season") || n < 0) null
        else Video(o.optString("id"), o.optInt("season"), n, StremioAccount.ms(o.optString("released")))
    }.distinctBy { it.id }.sortedWith(compareBy({ if (it.season == 0) Int.MAX_VALUE else it.season }, { it.episode }))

    /**
     * Each episode's bit from what the item says; null when that can't be read against this list, so it's left alone (nothing
     * kept yet: none watched).
     */
    fun read(text: String?, ids: List<String>): BooleanArray? {
        if (text.isNullOrBlank() || text == "null") return BooleanArray(ids.size)
        val parts = text.split(":")
        if (parts.size < 3) return null
        val length = parts[parts.size - 2].toIntOrNull() ?: return null
        val at = ids.indexOf(parts.dropLast(2).joinToString(":"))
        val bytes = runCatching { inflate(Base64.getDecoder().decode(parts.last())) }.getOrNull() ?: return null
        if (at < 0) return if (bytes.all { it.toInt() == 0 }) BooleanArray(ids.size) else null
        // Episodes added before the last one watched moved it along: the bits move with it.
        val by = length - at - 1
        return BooleanArray(ids.size) { i ->
            val b = i + by
            b >= 0 && b / 8 < bytes.size && (bytes[b / 8].toInt() shr (b % 8)) and 1 == 1
        }
    }

    fun write(watched: BooleanArray, ids: List<String>): String {
        val bytes = ByteArray((watched.size + 7) / 8)
        for (i in watched.indices) if (watched[i]) bytes[i / 8] = (bytes[i / 8].toInt() or (1 shl (i % 8))).toByte()
        val last = watched.lastIndexOf(true).coerceAtLeast(0)
        return "${ids.getOrNull(last) ?: "undefined"}:${last + 1}:" + Base64.getEncoder().encodeToString(deflate(bytes))
    }

    private fun deflate(b: ByteArray): ByteArray {
        val d = Deflater(6)
        try {
            d.setInput(b); d.finish()
            val out = ByteArrayOutputStream(); val part = ByteArray(512)
            while (!d.finished()) out.write(part, 0, d.deflate(part))
            return out.toByteArray()
        } finally { d.end() }
    }

    private fun inflate(b: ByteArray): ByteArray {
        val i = Inflater()
        try {
            i.setInput(b)
            val out = ByteArrayOutputStream(); val part = ByteArray(512)
            while (!i.finished()) {
                val n = i.inflate(part)
                check(n > 0 || i.finished()) { "cut short" }
                out.write(part, 0, n)
            }
            return out.toByteArray()
        } finally { i.end() }
    }
}
