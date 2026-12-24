package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a player can start in a stream's bytes, and what it calls 0 there (LiveStamp). */
class LiveStampTest {
    private fun packet(pid: Int, whole: Boolean, vararg payload: Int) = ByteArray(188) { 0xFF.toByte() }.also { b ->
        b[0] = 0x47; b[1] = (0x40 or (pid shr 8)).toByte(); b[2] = pid.toByte(); b[3] = if (whole) 0x30 else 0x10
        if (whole) { b[4] = 1; b[5] = 0x40 }
        payload.forEachIndexed { i, v -> b[(if (whole) 6 else 4) + i] = v.toByte() }
    }

    private fun part(ms: Long, id: Int = 0xC0, whole: Boolean = false): ByteArray {
        val v = ms * 90
        return packet(256, whole, 0, 0, 1, id, 0, 0, 0x80, 0x80, 5, (0x21 or ((v shr 29).toInt() and 0x0E)), (v shr 22).toInt() and 0xFF,
            ((v shr 14).toInt() and 0xFE) or 1, (v shr 7).toInt() and 0xFF, ((v shl 1).toInt() and 0xFE) or 1)
    }

    private val programs = packet(0, false, 0, 0, 0xB0, 0x0D)
    private val tracks = packet(4096, false, 0, 2, 0xB0, 0x17)

    private fun entry(vararg p: ByteArray) = p.fold(ByteArray(0)) { a, b -> a + b }.let { LiveStamp.entry(it, it.size) }

    @Test fun `it starts after the stream's lists`() {
        val e = entry(part(49_000, 0xE0, true), programs, tracks, part(50_000), part(50_040, 0xE0, true))!!
        assertEquals("what comes first is 0", 50_000, e.zero)
        assertEquals("the first whole picture", 50_040, e.key)
    }

    @Test fun `a list of tracks before the programs' isn't read`() =
        assertEquals(52_000, entry(tracks, part(50_000), programs, tracks, part(52_000))!!.zero)

    @Test fun `a stream that doesn't mark its whole pictures`() = assertEquals(-1, entry(programs, tracks, part(50_000, 0xE0))!!.key)

    @Test fun `a long running stream's times are read whole`() = assertEquals(95_000_000, entry(programs, tracks, part(95_000_000))!!.zero)

    @Test fun `nowhere to start`() {
        assertNull(entry(part(49_000)))
        assertNull(entry(programs, tracks))
        assertNull(LiveStamp.entry(ByteArray(0), 0))
    }
}
