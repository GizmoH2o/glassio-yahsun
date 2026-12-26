package com.glasslauncher.tv.live

import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * The guide file read by the library in rust/guide: a programme that isn't wanted (most of a provider's file) is passed
 * over by its start tag, and nothing of it reaches Java. The same shows as KotlinGuide's, which stands in for it.
 */
internal object RustGuide {
    /** A mistake in the library, not in the file: it isn't used again until the app starts afresh. */
    class Broke : RuntimeException("the fast guide reader broke")

    private const val PIECE = 1 shl 16
    private const val ROOM = 1 shl 18
    private const val CHANNEL = 1

    @Volatile private var broken = false
    private val loaded: Boolean by lazy {
        try {
            System.loadLibrary("glassio_guide")
            true
        } catch (e: UnsatisfiedLinkError) {
            AppLog.w("guide: no fast reader in this build")
            false
        }
    }

    @JvmStatic
    fun ready(): Boolean = !broken && loaded

    /** Whether the file is in UTF-8 (nearly all are): the library reads no other. Nothing is taken from `xml` (it can mark). */
    @JvmStatic
    fun reads(xml: InputStream): Boolean {
        val head = ByteArray(256)
        xml.mark(head.size)
        var n = 0
        while (n < head.size) {
            val got = xml.read(head, n, head.size - n)
            if (got < 0) break
            n += got
        }
        xml.reset()
        return utf8(head.copyOf(n))
    }

    /** By how it starts. Pure. */
    @JvmStatic
    fun utf8(head: ByteArray): Boolean {
        for (b in head) if (b.toInt() == 0) return false      // two bytes a letter
        if (head.size >= 2 && (head[0].toInt() and 0xFE) == 0xFE) return false
        val said = String(head, StandardCharsets.ISO_8859_1)
        val named = Regex("^[^<]*<\\?xml[^>]*encoding\\s*=\\s*[\"']([^\"']+)").find(said) ?: return true
        val name = named.groupValues[1].lowercase(Locale.ROOT)
        return name == "utf-8" || name == "utf8" || name == "us-ascii"
    }

    @JvmStatic
    @Throws(IOException::class)
    fun read(xml: InputStream, wanted: GuideWanted, to: GuideTaker) {
        val keys = wanted.since.keys.toTypedArray()
        val asked = asked(keys, wanted)
        val reader = open(asked, asked.capacity())
        if (reader == 0L) broke()
        try {
            val piece = ByteArray(PIECE)
            val given = ByteBuffer.allocateDirect(PIECE)
            var room = ByteBuffer.allocateDirect(ROOM).order(ByteOrder.LITTLE_ENDIAN)
            val records = Records(keys, to)
            while (true) {
                val n = xml.read(piece)
                if (n == 0) continue
                if (n > 0) {
                    given.clear()
                    given.put(piece, 0, n)
                }
                check(feed(reader, given, Math.max(n, 0)))
                while (true) {
                    val got = take(reader, room, room.capacity())
                    if (got == 0) break
                    if (got < 0) room = ByteBuffer.allocateDirect(-got).order(ByteOrder.LITTLE_ENDIAN)
                    else records.read(room, got)
                }
                if (n < 0) return
            }
        } finally {
            close(reader)
        }
    }

    private fun check(code: Int) {
        when (code) {
            0 -> return
            -1 -> throw IOException("the guide ended early")
            -2 -> throw IOException("not a guide")
            -3 -> throw IOException("an entry in the guide has no end")
            else -> broke()
        }
    }

    private fun broke(): Nothing {
        broken = true
        throw Broke()
    }

    private fun asked(keys: Array<String>, wanted: GuideWanted): ByteBuffer {
        val bytes = keys.map { it.toByteArray(StandardCharsets.UTF_8) }
        val b = ByteBuffer.allocateDirect(8 + bytes.sumOf { it.size + 12 }).order(ByteOrder.LITTLE_ENDIAN)
        b.putLong(wanted.until)
        for (i in keys.indices) {
            b.putInt(bytes[i].size)
            b.put(bytes[i])
            b.putLong(wanted.since[keys[i]]!!)
        }
        return b
    }

    /** The library's records (lib.rs has their layout) handed over as shows. */
    internal class Records(private val keys: Array<String>, private val to: GuideTaker) {
        private val s = GuideShow()
        private var text = ByteArray(4096)

        fun read(b: ByteBuffer, size: Int) {
            b.position(0)
            while (b.position() < size) {
                val end = b.position() + b.getInt()
                if (b.get().toInt() == CHANNEL) {
                    to.channel(string(b), string(b), string(b))
                } else {
                    val flags = b.get().toInt()
                    s.clear()
                    s.fresh = flags and 1 != 0
                    s.live = flags and 2 != 0
                    s.repeat = flags and 4 != 0
                    s.key = keys[b.getInt()]
                    s.start = b.getLong()
                    s.stop = b.getLong()
                    s.title = string(b)
                    s.sub = string(b)
                    s.about = string(b)
                    s.icon = string(b)
                    each(string(b)) { s.age = Math.max(s.age, XmltvStore.ageOf(it)) }
                    each(string(b)) {
                        // "a": the day it first aired, over any other; "d": a date, when there's none yet.
                        if (it[0] == 'a' || s.airDay.isEmpty()) s.airDay = LiveMarks.dayOf(it.substring(1))
                    }
                    s.shownDay = LiveMarks.dayOf(string(b))
                    to.show(s)
                }
                b.position(end)
            }
        }

        private inline fun each(list: String, use: (String) -> Unit) {
            var at = 0
            while (at < list.length) {
                val end = list.indexOf('\u0001', at)
                if (end < 0) return
                use(list.substring(at, end))
                at = end + 1
            }
        }

        private fun string(b: ByteBuffer): String {
            val n = b.getInt()
            if (n == 0) return ""
            if (n > text.size) text = ByteArray(n * 2)
            b.get(text, 0, n)
            return String(text, 0, n, StandardCharsets.UTF_8)
        }
    }

    private external fun open(asked: ByteBuffer, size: Int): Long
    private external fun feed(reader: Long, piece: ByteBuffer, size: Int): Int
    private external fun take(reader: Long, into: ByteBuffer, room: Int): Int
    private external fun close(reader: Long)
}
