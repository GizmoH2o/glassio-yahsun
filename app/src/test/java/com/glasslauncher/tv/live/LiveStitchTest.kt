package com.glasslauncher.tv.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Random

/** A dropped stream joined on again: nothing missing, nothing twice. */
class LiveStitchTest {
    /** `n` packets from `from`, a clock on every tenth (40 ms apart); each packet its own bytes. */
    private fun ts(from: Int, n: Int, clock0: Long = 1_000_000L, seed: Long = 1, pid: Int = 256): ByteArray {
        val out = ByteArray(n * 188)
        for (k in 0 until n) {
            val i = from + k
            val o = k * 188
            val body = ByteArray(184)
            Random(seed * 1_000_003 + i).nextBytes(body)
            System.arraycopy(body, 0, out, o + 4, 184)
            out[o] = 0x47
            out[o + 1] = (pid shr 8).toByte()
            out[o + 2] = pid.toByte()
            out[o + 3] = (0x10 or (i and 15)).toByte()
            if (i % 10 == 0) {
                val v = (clock0 + i / 10 * 3600L) and ((1L shl 33) - 1)
                out[o + 3] = (0x30 or (i and 15)).toByte()
                out[o + 4] = 7
                out[o + 5] = 0x10
                out[o + 6] = (v shr 25).toByte(); out[o + 7] = (v shr 17).toByte(); out[o + 8] = (v shr 9).toByte()
                out[o + 9] = (v shr 1).toByte(); out[o + 10] = ((v and 1) shl 7).toByte()
            }
        }
        return out
    }

    private class Run(val s: LiveStitch = LiveStitch()) {
        val out = ByteArrayOutputStream()
        var now = 1000L
        var joined = 0
        fun feed(b: ByteArray, step: Int = 7000, ms: Long = 5) {
            var i = 0
            while (i < b.size) {
                val part = b.copyOfRange(i, minOf(b.size, i + step))
                if (s.feed(part, part.size, now) { x, o, n -> out.write(x, o, n) }) joined++
                i += step
                now += ms
            }
        }
    }

    @Test fun `overlapping connections join to the very byte`() {
        for (cut in intArrayOf(400 * 188, 400 * 188 + 77, 403 * 188 + 1)) for (step in intArrayOf(188, 1000, 65536)) {
            val r = Run()
            r.feed(ts(0, 500).copyOf(cut), step)
            r.s.dropped()
            r.feed(ts(200, 600), step)
            assertEquals(1, r.joined)
            assertEquals(LiveStitch.EXACT, r.s.how)
            assertArrayEquals("cut $cut step $step", ts(0, 800), r.out.toByteArray())
        }
    }

    @Test fun `across the clock's wrap too`() {
        val c0 = (1L shl 33) - 45 * 3600
        val r = Run()
        r.feed(ts(0, 500, c0))
        r.s.dropped()
        r.feed(ts(300, 600, c0))
        assertArrayEquals(ts(0, 900, c0), r.out.toByteArray())
    }

    @Test fun `the provider went on without us, what's missing is known`() {
        val r = Run()
        r.feed(ts(0, 500))
        r.s.dropped()
        r.feed(ts(600, 300))
        assertEquals(LiveStitch.AHEAD, r.s.how)
        assertEquals((600 - 490) / 10 * 40L, r.s.missedMs)
        assertArrayEquals(ts(0, 500) + ts(600, 300), r.out.toByteArray())
    }

    @Test fun `other bytes on the same clock go on at the next moment`() {
        val r = Run()
        r.feed(ts(0, 500))
        r.s.dropped()
        r.feed(ts(300, 600, seed = 9))
        assertEquals(LiveStitch.CLOSE, r.s.how)
        assertArrayEquals(ts(0, 500) + ts(500, 400, seed = 9), r.out.toByteArray())
    }

    @Test fun `another clock, or none, is taken as it comes`() {
        val r = Run()
        r.feed(ts(0, 500))
        r.s.dropped()
        r.feed(ts(0, 300, clock0 = 900_000_000L, seed = 4))
        assertEquals(LiveStitch.NONE, r.s.how)
        assertArrayEquals(ts(0, 500) + ts(0, 300, clock0 = 900_000_000L, seed = 4), r.out.toByteArray())
        val q = Run()
        q.feed(ts(0, 500))
        q.s.dropped()
        q.feed(ts(0, 9000, pid = 300), 65536)
        assertEquals(ts(0, 500).size + ts(0, 9000).size, q.out.size())
    }

    @Test fun `it doesn't look for long, what's in hand runs out`() {
        val r = Run()
        r.feed(ts(0, 2000))
        r.s.dropped()
        r.feed(ts(100, 1000), 1000, 40)
        assertEquals(LiveStitch.LATE, r.s.how)
        assertFalse(r.s.joining())
    }

    @Test fun `dropped again while joining, still from where it first broke off`() {
        val r = Run()
        r.feed(ts(0, 500))
        r.s.dropped()
        assertTrue(r.s.joining())
        r.feed(ts(200, 60))
        r.s.dropped()
        r.feed(ts(250, 500))
        assertArrayEquals(ts(0, 750), r.out.toByteArray())
    }

    @Test fun `how long a connection may be quiet`() {
        assertEquals(4_000L, LiveTimeshift.quietLimit(0))
        assertEquals(8_000L, LiveTimeshift.quietLimit(4_000))
        assertEquals(20_000L, LiveTimeshift.quietLimit(15_000))
    }

    @Test fun `whose fault`() {
        assertEquals(LiveNet.FINE, LiveNet.verdict(true, true, false))
        assertEquals(LiveNet.INTERNET, LiveNet.verdict(true, false, true))
        assertEquals(LiveNet.NETWORK, LiveNet.verdict(true, false, false))
    }

    @Test fun `bad around the same hour on several days`() {
        val h = 3600_000L; val d = 24 * h; val now = 1000 * d + 20 * h
        assertTrue(LiveReliability.usuallyBad(longArrayOf(now - d, now - d + h / 2, now - 2 * d - h / 2), now))
        assertFalse("one evening", LiveReliability.usuallyBad(longArrayOf(now - d, now - d + h / 2, now - d - h / 2), now))
        assertFalse("other hours", LiveReliability.usuallyBad(longArrayOf(now - d - 5 * h, now - 2 * d - 5 * h, now - 3 * d - 5 * h), now))
        assertFalse("long ago", LiveReliability.usuallyBad(longArrayOf(now - 9 * d, now - 10 * d, now - 11 * d), now))
    }

    @Test fun `with more in hand it looks for longer`() {
        val r = Run()
        r.feed(ts(0, 2000))
        r.s.dropped()
        r.s.until = r.now + 8_000
        r.feed(ts(1000, 2000), 1880, 60)      // some 6 s to get to where it broke off
        assertEquals(LiveStitch.EXACT, r.s.how)
        assertArrayEquals(ts(0, 3000), r.out.toByteArray())
    }

    @Test fun `each stop in a row waits for more, up to a point`() {
        val g = { n: Int -> LiveOptions.Unstuck.grown(8_000, n) }
        assertEquals(listOf(8_000L, 8_000L, 12_000L, 18_000L, 24_000L, 24_000L), listOf(0, 1, 2, 3, 4, 9).map(g))
        assertEquals(0L, LiveOptions.Unstuck.grown(0, 5))
        assertEquals("a longer one chosen stays", 30_000L, LiveOptions.Unstuck.grown(30_000, 3))
        assertFalse(LiveOptions.Unstuck.goOn(9_000, 18_000, 8_000, 18_000))
        assertTrue(LiveOptions.Unstuck.goOn(9_000, 18_000, 18_000, 18_000))
    }

    @Test fun `whose the stops are`() {
        assertEquals(LiveCheck.HOME_NOW, LiveCheck.whose(LiveNet.INTERNET, 0, 0, 0))
        assertEquals(LiveCheck.HOME_OFTEN, LiveCheck.whose(LiveNet.FINE, 6, 4, 0))
        assertEquals(LiveCheck.PROVIDER, LiveCheck.whose(LiveNet.FINE, 6, 1, 0))
        assertEquals(LiveCheck.PROVIDER, LiveCheck.whose(LiveNet.FINE, 1, 0, 1))
        assertEquals(LiveCheck.NOBODY, LiveCheck.whose(LiveNet.FINE, 1, 0, 0))
        assertEquals("not known yet", LiveCheck.NOBODY, LiveCheck.whose(-1, 9, 0, 0))
    }

    @Test fun `padding at the break isn't taken for the place it broke off`() {
        // The last packets kept are all padding, which the new connection has everywhere too: joined by the clock instead.
        val pad = ByteArray(188 * 12) { i -> when (i % 188) { 0 -> 0x47; 1 -> 0x1F; 2 -> -1; 3 -> 0x10; else -> -1 }.toByte() }
        val r = Run()
        r.feed(ts(0, 500).copyOf(495 * 188) + pad.copyOf(188 * 5))
        r.s.dropped()
        r.feed(ts(200, 290) + pad.copyOf(188 * 3) + ts(490, 400, seed = 7))
        assertEquals(LiveStitch.CLOSE, r.s.how)
        assertArrayEquals(ts(0, 495) + pad.copyOf(188 * 5) + ts(500, 390, seed = 7), r.out.toByteArray())
    }

    @Test fun `over a hole once, when it's reached`() {
        val h = listOf(60_000L, 90_000L)
        assertEquals(-1L, LiveTimeshift.holeAt(h, 0, 50_000, false))
        assertEquals(60_000L, LiveTimeshift.holeAt(h, 0, 59_900, false))
        assertEquals("run out a little before it", 60_000L, LiveTimeshift.holeAt(h, 0, 58_900, true))
        assertEquals("past it now", -1L, LiveTimeshift.holeAt(h, 60_000, 60_100, false))
        assertEquals(90_000L, LiveTimeshift.holeAt(h, 60_000, 90_000, false))
    }

    /** `b` with each packet's count from `first` on. */
    private fun counted(b: ByteArray, first: Int) = b.copyOf().also {
        for (k in 0 until it.size / 188) it[k * 188 + 3] = ((it[k * 188 + 3].toInt() and 0xF0) or ((first + k) and 15)).toByte()
    }

    @Test fun `packets counted afresh on each connection join exactly, and their counts go on`() {
        for (cut in intArrayOf(400 * 188, 400 * 188 + 2, 400 * 188 + 3, 400 * 188 + 4, 403 * 188 + 100)) for (step in intArrayOf(1, 188, 7001)) {
            val r = Run()
            r.feed(counted(ts(0, 500), 3).copyOf(cut), step, 0)
            r.s.dropped()
            r.feed(counted(ts(300, 200), 9), step, 0)
            assertEquals("cut $cut step $step", LiveStitch.EXACT, r.s.how)
            assertArrayEquals("cut $cut step $step", counted(ts(0, 500), 3), r.out.toByteArray())
        }
    }
}
