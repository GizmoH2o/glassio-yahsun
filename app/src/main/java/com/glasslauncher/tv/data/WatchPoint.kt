package com.glasslauncher.tv.data

import org.json.JSONObject

/** Where something played in Glassio's own player is, for the accounts it's followed in. Season and episode 0: a film. */
class WatchPoint(
    val imdb: String, val season: Int, val episode: Int, val name: String,
    /** In ms: where it is, how long it is, how much was watched since the last one told. */
    val at: Long, val length: Long, val spent: Long,
    /** When, and whether it's watched to its end. */
    val time: Long, val done: Boolean,
) {
    val movie: Boolean get() = season == 0 && episode == 0
    val type: String get() = if (movie) "movie" else "series"
    /** One of these waits at a time for each film or episode. */
    val key: String get() = if (movie) imdb else "$imdb:$season:$episode"
    /** The account's own name for that row (Nuvio). */
    val nuvioKey: String get() = if (movie) imdb else "${imdb}_s${season}e$episode"
    val percent: Int get() = if (done) 100 else if (length <= 0) 0 else (at * 100 / length).toInt().coerceIn(0, 100)

    fun json(): JSONObject = JSONObject().put("imdb", imdb).put("s", season).put("e", episode).put("name", name)
        .put("at", at).put("length", length).put("spent", spent).put("time", time).put("done", done)

    /** That one after this: what was watched in both counts, and watched to its end stays so. */
    fun then(p: WatchPoint) = WatchPoint(p.imdb, p.season, p.episode, p.name, p.at, p.length, spent + p.spent, p.time, done || p.done)

    companion object {
        fun of(o: JSONObject?): WatchPoint? {
            val id = o?.optString("imdb").orEmpty()
            if (o == null || !id.matches(Regex("tt\\d{6,10}")) || o.optLong("length") <= 0) return null
            return WatchPoint(id, o.optInt("s"), o.optInt("e"), o.optString("name"), o.optLong("at"), o.optLong("length"), o.optLong("spent"), o.optLong("time"), o.optBoolean("done"))
        }
    }
}
