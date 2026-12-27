package com.glasslauncher.tv.live

/** What a show's page works out without drawing. Pure. */
internal object LiveShowRules {
    /** "S1 E6 · Halden", "E6", "Halden"; -1 for a number that isn't known. */
    fun episode(season: Int, episode: Int, title: String): String {
        val n = if (episode < 0) "" else (if (season >= 0) "S$season " else "") + "E$episode"
        return if (n.isEmpty()) title else if (title.isEmpty()) n else "$n · $title"
    }

    /** Whole minutes until `start`, rounded up; -1 when that's more than 12 hours away (its day says more). */
    fun minutesTo(start: Long, now: Long): Int {
        val ms = start - now
        return if (ms <= 0 || ms > 12 * 3600_000L) -1 else ((ms + 59_999) / 60_000).toInt()
    }

    /** The buttons that are only their icon until they have the focus. */
    fun round(icon: String): Boolean = icon == "add" || icon == "info" || icon == "search"

    /**
     * How far the rows (each from `tops`, `sizes` tall, 0: not there) go up for row `at` to be whole within `room`: to
     * the top of a row, so none is cut under the heading.
     */
    fun scroll(tops: FloatArray, sizes: FloatArray, at: Int, room: Float): Float {
        val end = tops[at] + sizes[at]
        for (r in 0..at) if (sizes[r] > 0 && end - tops[r] <= room) return tops[r]
        return tops[at]
    }
}
