package com.glasslauncher.tv.live

/** How the Recordings page is put together, apart from drawing it: a show's episodes in one row, the rows by when. Pure. */
internal object LiveLibrary {
    const val ALL = 0
    const val UNSEEN = 1
    const val SCHEDULED = 2
    const val SERIES = 3
    const val PROBLEMS = 4

    const val TODAY = 0
    const val WEEK = 1
    const val EARLIER = 2

    /** The recordings of each show together, a show's newest first, the shows by their newest. Without a title: on its own. */
    fun shows(all: List<LiveRecordings.Rec>): List<List<LiveRecordings.Rec>> =
        all.sortedByDescending { it.start }.groupBy { Xtream.fold(it.title).ifEmpty { it.id ?: "" } }.values.toList()

    /** How long ago `at` was, of the page's headings. */
    fun age(at: Long, now: Long): Int {
        val days = LiveCatchup.daysAgo(at, now)
        return if (days <= 0) TODAY else if (days < 7) WEEK else EARLIER
    }

    /** What an hour of recording takes here (bytes): as those there are did, else a Full HD channel's. */
    fun perHour(all: List<LiveRecordings.Rec>): Long {
        var bytes = 0L
        var ms = 0L
        for (r in all) {
            val long = r.end - r.start - r.missing()
            if (r.state != LiveRecordings.DONE || r.size < 50_000_000L || long < 5 * 60_000L) continue
            bytes += r.size
            ms += long
        }
        return if (ms == 0L) 3_600_000_000L else Math.max(200_000_000L, (bytes / (ms / 3_600_000.0)).toLong())
    }

    /** The guide's line for the episode, first in what a show's about. */
    fun episodeLine(about: String): String {
        val nl = about.indexOf('\n')
        return if (nl in 1..90) about.substring(0, nl).trim() else ""
    }

    /** The tops of the rows, `step` apart, `head` more over one with a heading; then where they end. */
    fun tops(headed: List<Boolean>, step: Float, head: Float): FloatArray {
        val out = FloatArray(headed.size + 1)
        var y = 0f
        for (i in headed.indices) {
            if (headed[i]) y += head
            out[i] = y
            y += step
        }
        out[headed.size] = y
        return out
    }

    /** Whether a showing can still be recorded whole: it starts after `from` and none of `busy` (start, end) is on during it. */
    fun free(start: Long, end: Long, from: Long, busy: List<LongArray>): Boolean = start > from && busy.none { it[0] < end && it[1] > start }
}
