package com.glasslauncher.tv.data

import org.json.JSONObject

/** Home's rows as you arrange them (Settings › Home › Home rows): their order and own names, by each row's name. Pure. */
object HomeRows {
    /** Every row, in the usual order, with its usual title. */
    private val ALL = listOf(
        "Watch" to "Continue watching", "Airing" to "Airing this week", "LiveNow" to "On now on your channels", "LiveSoon" to "Starting soon", "ForYou" to "For You", "Movies" to "Movies in your library",
        "Series" to "Series in your library", "Trending" to "Trending now", "RecFilms" to "Popular films",
        "RecSeries" to "Popular series", "Col1" to "Pixar", "Col2" to "Studio Ghibli", "Col3" to "Marvel Studios",
        "Mine1" to "Your collection", "Mine2" to "Your collection", "Mine3" to "Your collection", "Mine4" to "Your collection",
        "Mine5" to "Your collection", "Mine6" to "Your collection", "Because" to "Because you watched", "Added" to "Because you added", "Season" to "For the season", "Quick" to "Quick watches",
        "Apps" to "Apps", "Inputs" to "Inputs", "Widgets" to "At a glance",
    )

    fun title(row: String): String = ALL.firstOrNull { it.first == row }?.second ?: row

    /** A saved order that starts as it used to (Airing this week, then Continue watching), with the two the other way; any other as it is. */
    fun watchFirst(saved: String): String = if (saved == "Airing,Watch" || saved.startsWith("Airing,Watch,")) "Watch,Airing" + saved.removePrefix("Airing,Watch") else saved

    /** The row right under the big picture, for Settings.homeFirst ([first]): it stays there, whatever the order. */
    fun pinned(first: String): String = when (first) { "watch" -> "Watch"; "live" -> "LiveNow"; "trending" -> "Trending"; else -> "Apps" }

    /** The rows in order ([order]), the one that comes [first] in front. */
    fun order(saved: String, first: String): List<String> = pinned(first).let { p -> listOf(p) + (order(saved) - p) }

    /** The rows in order: those saved, with any new one after the row it usually follows. A name no longer known is dropped. */
    fun order(saved: String): List<String> {
        val known = ALL.map { it.first }
        val out = saved.split(',').filter { it in known }.distinct().toMutableList()
        for ((i, row) in known.withIndex()) {
            if (row in out) continue
            out.add(if (i == 0) out.size else out.indexOf(known[i - 1]) + 1, row)
        }
        return out
    }

    /** The order with [row] moved one place ([by]: -1 up, 1 down); at the end it stays, and so does the one that comes [first]. */
    fun move(saved: String, row: String, by: Int, first: String): String {
        val list = order(saved, first).toMutableList()
        val at = list.indexOf(row)
        val to = at + by
        if (at < 1 || to !in 1..list.lastIndex) return list.joinToString(",")
        list.removeAt(at)
        list.add(to, row)
        return list.joinToString(",")
    }

    fun name(names: String, row: String): String = runCatching { JSONObject(names).optString(row) }.getOrDefault("")

    /** The names with [row]'s set; blank takes it off. */
    fun rename(names: String, row: String, name: String): String {
        val o = runCatching { JSONObject(names) }.getOrDefault(JSONObject())
        if (name.isBlank()) o.remove(row) else o.put(row, name.trim())
        return o.toString()
    }
}
