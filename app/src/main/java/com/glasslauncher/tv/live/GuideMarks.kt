package com.glasslauncher.tv.live

import java.util.Arrays

/**
 * The guide's listings as it's read, just enough of each to carry a title's NEW and LIVE to its other listings without
 * reading them all back from the disk. Titles go by a number made from them (LiveTags.seenKey's kind).
 */
internal class GuideMarks {
    /** A listing given a mark: its row, and LIVE or NEW. */
    class Gained(val row: Long, val live: Boolean)

    private var titles = LongArray(4096)
    private var starts = LongArray(4096)
    /** The row in the table, and below it the bits. */
    private var rows = LongArray(4096)
    private var n = 0
    /** By title, its listings marked NEW or LIVE: {start, live ? 1 : 0, episode}. */
    private val marked: MutableMap<Long, MutableList<LongArray>> = HashMap()

    /** A listing the guide marks. One without a title says nothing of the others. */
    fun mark(title: Long, start: Long, live: Boolean, episode: Int) {
        if (title != NONE) marked.getOrPut(title) { ArrayList(2) }.add(longArrayOf(start, if (live) 1 else 0, episode.toLong()))
    }

    /** A listing kept, in the order of their rows. */
    fun add(row: Long, title: Long, start: Long, repeat: Boolean, fresh: Boolean, live: Boolean) {
        if (n == rows.size) {
            titles = Arrays.copyOf(titles, n * 2)
            starts = Arrays.copyOf(starts, n * 2)
            rows = Arrays.copyOf(rows, n * 2)
        }
        titles[n] = title
        starts[n] = start
        rows[n++] = (row shl BITS) or (if (repeat) REPEAT else 0) or (if (fresh) FRESH else 0) or (if (live) LIVE else 0)
    }

    /**
     * The listings a mark carries to, by row, where LiveMarks says they're the same showing: never one the guide calls a
     * repeat. `episodes` is asked, once, which episode each of some rows is (LiveMarks.episodeId), in their order.
     */
    fun carry(episodes: (LongArray) -> IntArray): List<Gained> {
        val out = ArrayList<Gained>()
        val asked = IntArray(n)      // the listings near a NEW one: it takes the episode to tell
        var m = 0
        for (i in 0 until n) {
            if ((rows[i] and (REPEAT or LIVE)) != 0L) continue
            val marks = marked[titles[i]] ?: continue
            var asLive = false
            var near = false
            for (k in marks) {
                if (k[1] == 1L) asLive = asLive || LiveMarks.sameLiveShow(k[0], starts[i])
                else near = near || LiveMarks.maybeSameNewShow(k[0], starts[i])
            }
            if (asLive) out.add(Gained(rows[i] shr BITS, true))
            else if (near && (rows[i] and FRESH) == 0L) asked[m++] = i
        }
        val episode = episodes(LongArray(m) { rows[asked[it]] shr BITS })
        for (j in 0 until m) {
            val i = asked[j]
            if (marked[titles[i]]!!.any { it[1] == 0L && LiveMarks.sameNewShow(it[0], it[2].toInt(), starts[i], episode[j]) })
                out.add(Gained(rows[i] shr BITS, false))
        }
        out.sortBy { it.row }
        return out
    }

    /** The rows of a title that start from `from` to `to`, both in. */
    fun between(title: Long, from: Long, to: Long): List<Long> {
        val out = ArrayList<Long>()
        for (i in 0 until n) if (titles[i] == title && starts[i] >= from && starts[i] <= to) out.add(rows[i] shr BITS)
        return out
    }

    companion object {
        private const val BITS = 3
        private const val REPEAT = 1L
        private const val FRESH = 2L
        private const val LIVE = 4L
        /** No title. */
        const val NONE = 0L

        /** The number of a title as searches compare it (Xtream.fold). */
        @JvmStatic
        fun title(show: String): Long {
            return if (show.isEmpty()) NONE else LiveTags.hash(show)
        }
    }
}
