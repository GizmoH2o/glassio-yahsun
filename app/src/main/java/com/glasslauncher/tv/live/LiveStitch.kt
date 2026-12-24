package com.glasslauncher.tv.live

/**
 * Joins a stream that dropped onto the connection opened after it, with nothing missing or shown twice: a provider starts
 * each connection some seconds back, so what was already kept is passed over until exactly where the last one broke off
 * (the same bytes, which the stream's own clock says where to look for). Bytes in with feed(), what's to be kept out.
 * When it can't be joined (another clock, or the provider went on without us) the new connection is taken as it comes.
 */
internal class LiveStitch {
    private val tail = ByteArray(TAIL)
    private var tailLen = 0
    private val scan = Clock()
    private val counts = Counts()
    /** The clock where it broke off (90 kHz), and on which stream inside. */
    private var brokeAt = -1L
    private var pid = -1

    private var joining = false
    private var since = 0L
    private var overlap = false
    private var pend = ByteArray(0)
    private var pendLen = 0

    /** How the last join went (EXACT…), for the log; `missedMs`: what was sent while nobody was connected. */
    var how = NONE
        private set
    var missedMs = 0L
        private set
    var skipped = 0L
        private set

    /** Whether a new connection is still being joined on. */
    fun joining(): Boolean = joining

    /** The connection dropped: the next bytes are another's. */
    fun dropped() {
        if (!joining) {
            brokeAt = scan.last
            pid = scan.pid
        }
        pendLen = 0
        since = 0
        overlap = false
        missedMs = 0
        skipped = 0
        seenBreak = false
        joining = tailLen == TAIL && brokeAt >= 0
        if (!joining) how = NONE
        scan.reset()
    }

    /** `n` bytes came in at `now`; `keep` gets what goes on from what's there. True: joined just now (see how). */
    fun feed(b: ByteArray, n: Int, now: Long, keep: (ByteArray, Int, Int) -> Unit): Boolean {
        if (!joining) {
            pass(b, 0, n, keep)
            return false
        }
        if (since == 0L) since = now
        if (pendLen + n > pend.size) pend = pend.copyOf(maxOf(pendLen + n, pend.size * 2, 1 shl 17))
        System.arraycopy(b, 0, pend, pendLen, n)
        pendLen += n
        if (!overlap) {
            val first = firstClock(pend, pendLen, pid)
            if (first < 0) return if (pendLen > UNDECIDED) release(0, NONE, keep) else false
            val back = behind(first, brokeAt)
            if (back < 0) {
                missedMs = -back / 90
                return release(0, if (missedMs > JUMP_MS) NONE else AHEAD, keep)
            }
            if (back > JUMP_MS * 90) return release(0, NONE, keep)
            overlap = true
        }
        // Past what was kept already: up to the very bytes it broke off at, else to the first moment after them.
        val start = sync(pend, pendLen)
        var clock = -1L
        var i = start
        while (i >= 0 && i + 188 <= pendLen) {
            val v = clockAt(pend, i, pid)
            if (v >= 0) {
                if (behind(v, brokeAt) < 0) {
                    val at = find(i + 188)       // it may have broken off inside this very packet
                    if (at >= 0) return release(at, EXACT, keep)
                    missedMs = -behind(v, brokeAt) / 90       // a provider may leave some out just there
                    return release(i, CLOSE, keep)
                }
                clock = v
                if (v == brokeAt) seenBreak = true
            }
            i += 188
        }
        if (seenBreak) {
            val at = find(pendLen)
            if (at >= 0) return release(at, EXACT, keep)
        }
        if (now > maxOf(since + PATIENCE_MS, minOf(until, since + LONGEST_MS))) return release(maxOf(start, 0), LATE, keep)
        if (clock >= 0 || pendLen > 4 * TAIL) trim(start)
        return false
    }

    private var seenBreak = false
    /** What's in hand lasts until then: it may look for that long (when that's longer than PATIENCE_MS). */
    @Volatile var until = 0L

    /**
     * Where the bytes after the ones it broke off at are, before `end`; -1: they aren't there. The packets' own counts may
     * differ (a provider starts them again on each connection): not compared, and carried on (Counts).
     */
    private fun find(end: Int): Int {
        val counts = ((3 - counts.phase + TAIL) % 188 + 188) % 188      // where they are among the bytes looked for
        var i = minOf(end, pendLen) - TAIL
        while (i >= 0) {       // the last ones first: empty packets all look alike
            var k = 0
            while (k < TAIL && (pend[i + k] == tail[k] || k % 188 == counts && (pend[i + k].toInt() xor tail[k].toInt()) and 0xF0 == 0)) k++
            if (k == TAIL) return i + TAIL
            i--
        }
        return -1
    }

    /** Lets go of what's surely before the break, whole packets, keeping enough for the bytes looked for. */
    private fun trim(start: Int) {
        if (start < 0) return
        val packets = (pendLen - start - 2 * TAIL) / 188
        if (packets <= 0) return
        val cut = start + packets * 188
        System.arraycopy(pend, cut, pend, 0, pendLen - cut)
        pendLen -= cut
        skipped += cut
    }

    private fun release(from: Int, how: Int, keep: (ByteArray, Int, Int) -> Unit): Boolean {
        this.how = how
        joining = false
        seenBreak = false
        skipped += from
        val out = pend
        val n = pendLen - from
        pend = ByteArray(0)
        pendLen = 0
        counts.joined(how == EXACT)
        if (n > 0) pass(out, from, n, keep)
        return true
    }

    private fun pass(b: ByteArray, off: Int, n: Int, keep: (ByteArray, Int, Int) -> Unit) {
        counts.run(b, off, n)
        scan.feed(b, off, n)
        if (n >= TAIL) {
            System.arraycopy(b, off + n - TAIL, tail, 0, TAIL)
            tailLen = TAIL
        } else {
            val old = minOf(tailLen, TAIL - n)
            System.arraycopy(tail, tailLen - old, tail, 0, old)
            System.arraycopy(b, off, tail, old, n)
            tailLen = old + n
        }
        keep(b, off, n)
    }

    /**
     * The packets' counts (0 to 15, for each stream inside): a player seeing one skip throws away the frame it's in. After an
     * exact join they go on from where they were.
     */
    private class Counts {
        /** Where in its packet the next byte is. */
        var phase = 0
            private set
        private var pid = 0
        private val last = IntArray(8192) { -1 }
        private val add = IntArray(8192)
        private val since = IntArray(8192)
        private var join = 0

        fun joined(exactly: Boolean) {
            if (exactly) join++
            else {
                phase = 0
                add.fill(0)
                since.fill(join)
            }
        }

        fun run(b: ByteArray, off: Int, n: Int) {
            var i = off
            val end = off + n
            while (i < end) {
                when (phase) {
                    0 -> { if (b[i] == SYNC) phase = 1; i++ }
                    1 -> { pid = (b[i].toInt() and 0x1F) shl 8; phase = 2; i++ }
                    2 -> { pid = pid or (b[i].toInt() and 0xFF); phase = 3; i++ }
                    3 -> { b[i] = count(b[i].toInt()); phase = 4; i++ }
                    else -> {
                        val rest = minOf(188 - phase, end - i)
                        i += rest
                        phase = (phase + rest) % 188
                    }
                }
            }
        }

        private fun count(x: Int): Byte {
            if (pid == EMPTY) return x.toByte()
            val c = x and 15
            if (since[pid] != join) {       // its first since the join
                since[pid] = join
                add[pid] = if (last[pid] < 0) 0 else last[pid] + (if (x and 0x10 != 0) 1 else 0) - c       // only what carries something counts
            }
            last[pid] = (c + add[pid]) and 15
            return ((x and 0xF0) or last[pid]).toByte()
        }

        companion object {
            private const val EMPTY = 8191
        }
    }

    /** The stream's clock as it goes by, on the first stream inside that carries one. */
    private class Clock {
        var last = -1L
        var pid = -1
        private val packet = ByteArray(188)
        private var have = 0

        fun reset() {
            have = 0
            last = -1
            pid = -1
        }

        fun feed(b: ByteArray, off: Int, len: Int) {
            var i = 0
            while (i < len) {
                if (have == 0) {
                    if (b[off + i] != SYNC) { i++; continue }
                    if (len - i >= 188) { read(b, off + i); i += 188; continue }
                }
                val take = minOf(188 - have, len - i)
                System.arraycopy(b, off + i, packet, have, take)
                have += take
                i += take
                if (have == 188) { have = 0; read(packet, 0) }
            }
        }

        private fun read(b: ByteArray, o: Int) {
            val v = clockAt(b, o, pid)
            if (v < 0) return
            last = v
            pid = pidAt(b, o)
        }
    }

    companion object {
        /** Not joined; joined on the very bytes; on the first moment after them; the provider was further on; gave up looking. */
        const val NONE = 0
        const val EXACT = 1
        const val CLOSE = 2
        const val AHEAD = 3
        const val LATE = 4
        private const val SYNC = 0x47.toByte()
        private const val TAIL = 188 * 8
        private const val UNDECIDED = 1_500_000
        /** Further apart than this, the two connections' clocks aren't the same one. */
        const val JUMP_MS = 60_000L
        /** Passing over what's known longer than this would use up what's in hand: rather shown twice. */
        const val PATIENCE_MS = 3_000L
        const val LONGEST_MS = 20_000L
        private const val WRAP = 1L shl 33

        fun name(how: Int): String = when (how) {
            EXACT -> "exactly"
            CLOSE -> "at the next moment"
            AHEAD -> "further on"
            LATE -> "with some of it twice"
            else -> "as it came"
        }

        /** How far clock `a` is behind `b`, across its wrap (every 26 hours); negative: ahead. */
        fun behind(a: Long, b: Long): Long {
            val d = ((b - a) % WRAP + WRAP) % WRAP
            return if (d > WRAP / 2) d - WRAP else d
        }

        private fun pidAt(b: ByteArray, o: Int): Int = ((b[o + 1].toInt() and 0x1F) shl 8) or (b[o + 2].toInt() and 0xFF)

        /** The clock in the packet at `o` when it carries one (on stream `pid`; -1: any), else -1. */
        private fun clockAt(b: ByteArray, o: Int, pid: Int): Long {
            if (b[o] != SYNC || (b[o + 3].toInt() and 0x20) == 0 || (b[o + 4].toInt() and 0xFF) < 7 || (b[o + 5].toInt() and 0x10) == 0) return -1
            if (pid >= 0 && pidAt(b, o) != pid) return -1
            return ((b[o + 6].toLong() and 0xFF) shl 25) or ((b[o + 7].toLong() and 0xFF) shl 17) or ((b[o + 8].toLong() and 0xFF) shl 9) or
                ((b[o + 9].toLong() and 0xFF) shl 1) or ((b[o + 10].toLong() and 0xFF) shr 7)
        }

        /** Where the packets start, -1 when it can't be told yet. */
        private fun sync(b: ByteArray, n: Int): Int {
            var i = 0
            while (i + 376 < n && i < 188) {
                if (b[i] == SYNC && b[i + 188] == SYNC && b[i + 376] == SYNC) return i
                i++
            }
            return -1
        }

        private fun firstClock(b: ByteArray, n: Int, pid: Int): Long {
            var i = sync(b, n)
            if (i < 0) return -1
            while (i + 188 <= n) {
                val v = clockAt(b, i, pid)
                if (v >= 0) return v
                i += 188
            }
            return -1
        }
    }
}
