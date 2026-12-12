package com.glasslauncher.tv.live

/** Whether a live stream being recorded comes in much slower than it plays, by its own clock. Pure. */
internal class Trickle {
    private var from = -1L
    private var streamFrom = 0L
    private var bytes = 0L

    /** `n` bytes came at `now`, the stream then `streamMs` on; SLOW or FINE as each half minute ends, else UNKNOWN. */
    fun add(now: Long, streamMs: Long, n: Int): Int {
        if (from < 0) {
            from = now
            streamFrom = streamMs
        }
        bytes += n
        val took = now - from
        if (took < WINDOW_MS) return UNKNOWN
        val rate = bytes * 1000 / took
        val came = streamMs - streamFrom
        val slow = if (streamMs == 0L) rate < LEAST else came * 2 < took && rate < PLENTY
        from = now
        streamFrom = streamMs
        bytes = 0
        return if (slow) SLOW else FINE
    }

    companion object {
        const val UNKNOWN = 0
        const val FINE = 1
        const val SLOW = 2
        const val WINDOW_MS = 30_000L
        /** This much a second is no trickle, whatever its clock says (it may have changed programs). */
        private const val PLENTY = 300_000L
        /** No clock in it (radio): slow under this a second. */
        private const val LEAST = 2_000L
    }
}
