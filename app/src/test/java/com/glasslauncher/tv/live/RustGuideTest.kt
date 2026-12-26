package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The Kotlin side of the guide's Rust reader; the reader itself has its tests in rust/guide, and GuideCheck both on a TV. */
class RustGuideTest {
    private val told = ArrayList<String>()
    private val taker = object : GuideTaker {
        override fun channel(id: String, name: String, icon: String) {
            told.add("$id/$name/$icon")
        }

        override fun show(s: GuideShow) {
            told.add(listOf(s.key, s.start, s.stop, s.title, s.sub, s.about, s.icon, s.age, s.fresh, s.live, s.repeat, s.shownDay, s.airDay).joinToString("/"))
        }
    }

    private fun ByteBuffer.words(vararg all: String) {
        for (s in all) {
            val b = s.toByteArray()
            putInt(b.size).put(b)
        }
    }

    private fun ByteBuffer.record(kind: Int, fill: ByteBuffer.() -> Unit) {
        val from = position()
        putInt(0).put(kind.toByte())
        fill()
        putInt(from, position() - from)
    }

    private fun show(flags: Int, vararg said: String): String {
        val b = ByteBuffer.allocate(20_000).order(ByteOrder.LITTLE_ENDIAN)
        b.record(2) {
            put(flags.toByte()).putInt(1).putLong(1000).putLong(2000)
            words(*said)
        }
        told.clear()
        RustGuide.Records(arrayOf("a", "b"), taker).read(b, b.position())
        return told.single()
    }

    @Test
    fun recordsOneAfterAnother() {
        val b = ByteBuffer.allocate(1000).order(ByteOrder.LITTLE_ENDIAN)
        b.record(1) { words("BBC.uk", "BBC é", "") }
        b.record(2) {
            put(5).putInt(0).putLong(1).putLong(2)
            words("T", "S", "D", "http://i", "TV-14\u0001TV-G\u0001", "d2026\u0001", "20200101")
        }
        b.record(1) { words("x", "", "http://l") }
        RustGuide.Records(arrayOf("a", "b"), taker).read(b, b.position())
        assertEquals(listOf("BBC.uk/BBC é/", "a/1/2/T/S/D/http://i/14/true/false/true/20200101/", "x//http://l"), told)
    }

    @Test
    fun nothingStaysFromTheShowBefore() {
        val b = ByteBuffer.allocate(1000).order(ByteOrder.LITTLE_ENDIAN)
        for (said in listOf("x", "")) b.record(2) {
            put((if (said.isEmpty()) 0 else 7).toByte()).putInt(1).putLong(1).putLong(2)
            words(said, said, said, said, if (said.isEmpty()) "" else "18\u0001", if (said.isEmpty()) "" else "d20260101\u0001", if (said.isEmpty()) "" else "20260101")
        }
        RustGuide.Records(arrayOf("a", "b"), taker).read(b, b.position())
        assertEquals("b/1/2/////-1/false/false/false//", told[1])
    }

    @Test
    fun theDayItAiredWinsOverADate() {
        assertEquals("20260301", show(0, "", "", "", "", "", "d20260101\u0001a2026-03-01\u0001d20260401\u0001", "").substringAfterLast('/'))
        assertEquals("20260101", show(0, "", "", "", "", "", "d2026\u0001d20260101\u0001d20260202\u0001", "").substringAfterLast('/'))
    }

    @Test
    fun longWordsFit() {
        val long = "é".repeat(4000)
        assertTrue(show(0, long, "", "", "", "", "", "").contains(long))
    }

    @Test
    fun onlyUtf8() {
        fun says(s: String) = RustGuide.utf8(s.toByteArray(Charsets.ISO_8859_1))
        assertTrue(says("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>"))
        assertTrue(says("\u00EF\u00BB\u00BF<?xml version='1.0' encoding='utf-8'?>"))
        assertTrue(says("<tv>"))
        assertTrue(says(""))
        assertFalse(says("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>"))
        assertFalse(says("<\u0000t\u0000v\u0000"))
        assertFalse(says("\u00FF\u00FE<"))
    }

    @Test
    fun lookingAtTheStartTakesNothing() {
        val s = ByteArrayInputStream("<tv/>".toByteArray())
        assertTrue(RustGuide.reads(s))
        assertEquals("<tv/>", String(s.readBytes()))
    }
}
