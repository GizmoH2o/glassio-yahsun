package com.glasslauncher.tv.live

/**
 * The picture's and sound's own times in MPEG-TS bytes. A player calls the first one it meets 0, so two players of the
 * same stream, started at different bytes, are put exactly in step by theirs (LiveKeep): the stream's clock (PCR) is up
 * to seconds away from what a player starts with, as it can only start where the stream lists its tracks.
 */
internal object LiveStamp {
    /** `zero`: what a player starting there calls 0; `key`: the first whole picture from there on (-1: none marked). PTS, ms. */
    class Entry(@JvmField val zero: Long, @JvmField val key: Long)

    /** Where a player started at `b` begins: the first picture or sound after the stream's own lists (PAT, then PMT). Null: nowhere. Pure. */
    @JvmStatic
    fun entry(b: ByteArray, len: Int): Entry? {
        var i = 0
        while (i < len && b[i] != SYNC) i++
        var programs = false
        var tracks = false
        var zero = -1L
        while (i + 188 <= len) {
            if (b[i] != SYNC) break
            val starts = (b[i + 1].toInt() and 0x40) != 0
            val control = (b[i + 3].toInt() shr 4) and 3
            var p = i + 4
            var whole = false
            if (control and 2 != 0) {
                whole = at(b, p) > 0 && at(b, p + 1) and 0x40 != 0
                p += 1 + at(b, p)
            }
            if (starts && control and 1 != 0 && p + 14 <= i + 188) {
                if (at(b, p) == 0 && at(b, p + 1) == 0 && at(b, p + 2) == 1) {
                    val id = at(b, p + 3)
                    if (tracks && id in 0xC0..0xEF && at(b, p + 7) and 0x80 != 0) {
                        val ms = (((at(b, p + 9) shr 1 and 7).toLong() shl 30) or (at(b, p + 10).toLong() shl 22) or
                            ((at(b, p + 11) shr 1).toLong() shl 15) or (at(b, p + 12).toLong() shl 7) or (at(b, p + 13) shr 1).toLong()) / 90
                        if (zero < 0) zero = ms
                        if (whole && id >= 0xE0) return Entry(zero, ms)
                    }
                } else {
                    val table = p + 1 + at(b, p)      // past the pointer
                    if (table < i + 188) {
                        if (at(b, table) == 0 && at(b, i + 1) and 0x1F == 0 && at(b, i + 2) == 0) programs = true
                        else if (at(b, table) == 2 && programs) tracks = true
                    }
                }
            }
            i += 188
        }
        return if (zero < 0) null else Entry(zero, -1)
    }

    private fun at(b: ByteArray, i: Int): Int = b[i].toInt() and 0xFF
    private const val SYNC: Byte = 0x47
}
