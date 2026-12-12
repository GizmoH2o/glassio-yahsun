package com.glasslauncher.tv.live

import kotlin.math.min

/** How much of a show has come in, by an MPEG-TS stream's own clock (its PCR): a jump in it counts as nothing. Pure. */
internal class TsClock {
    private val packet = ByteArray(188)
    private var have = 0
    private var pid = -1
    private var last = -1L
    private var total = 0L

    /** Ms of the stream so far. */
    fun ms(): Long = total

    /** Another stream takes over, at `ms` of the show. */
    fun at(ms: Long) {
        total = ms
        last = -1
        pid = -1
        have = 0
    }

    fun feed(b: ByteArray, off: Int, len: Int) {
        var i = 0
        while (i < len) {
            if (have == 0) {
                if (b[off + i].toInt() != 0x47) {       // till a packet's start
                    i++
                    continue
                }
                if (len - i >= 188) {
                    read(b, off + i)
                    i += 188
                    continue
                }
            }
            val take = min(188 - have, len - i)
            System.arraycopy(b, off + i, packet, have, take)
            have += take
            i += take
            if (have == 188) {
                have = 0
                read(packet, 0)
            }
        }
    }

    private fun read(p: ByteArray, o: Int) {
        val afc = (p[o + 3].toInt() shr 4) and 3
        val len = p[o + 4].toInt() and 0xFF
        if ((afc and 2) == 0 || len < 7 || (p[o + 5].toInt() and 0x10) == 0) return
        val id = ((p[o + 1].toInt() and 0x1F) shl 8) or (p[o + 2].toInt() and 0xFF)
        if (pid < 0) pid = id
        if (id != pid) return
        val v = ((p[o + 6].toLong() and 0xFFL) shl 25) or ((p[o + 7].toLong() and 0xFFL) shl 17) or
            ((p[o + 8].toLong() and 0xFFL) shl 9) or ((p[o + 9].toLong() and 0xFFL) shl 1) or
            ((p[o + 10].toLong() and 0xFFL) shr 7)
        val ms = v / 90
        if (last >= 0 && ms > last && ms - last < 10_000) total += ms - last
        last = ms
    }
}
