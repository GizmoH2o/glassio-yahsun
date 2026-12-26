@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.glasslauncher.tv.live

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * Pausing live TV (Sky's, YouTube TV's): from the moment of the pause, the channel's stream goes into pieces on the TV
 * (the cache, CHUNK bytes each) while the player waits; play reads them from where it stopped while they keep growing,
 * and ◀ ▶ move within them. The oldest pieces go after MAX_MS (or when room runs short). One connection to the
 * provider: the player's own stops while this one fills.
 */
internal class LiveTimeshift(c: Context, private val channel: Xtream.Channel?, maxMs: Long) {
    private val app: Context = c.applicationContext
    /** How far back it keeps. */
    private val maxMs: Long = maxMs
    /**
     * {the stream's own clock (ms from the first moment kept, its PCR), where that packet is, when it came in}, about
     * twice a second: where each moment is in the pieces. The stream's clock, not the arrival: a provider sends its
     * last seconds in a burst when a stream starts.
     */
    private val marks: MutableList<LongArray> = ArrayList()
    private val pcr = Pcr()
    @Volatile
    private var written = 0L
    @Volatile
    private var first = 0L
    @Volatile
    private var done = false
    @Volatile
    private var failure: String? = null
    private val dir: File
    private val thread: Thread

    // MARK: - Drops that aren't seen (Settings › Bridge short drops)
    private val bridging = LiveOptions.bridgeDrops(app)
    private val stitch = LiveStitch()
    @Volatile private var conn: HttpURLConnection? = null
    /** When something last came in on this connection (0: nothing yet), and the longest it was quiet in between. */
    @Volatile private var lastIn = 0L
    @Volatile private var longestQuiet = 0L
    /** The channel as it's listed (a merged channel's source is another one), for Stream health. */
    @JvmField @Volatile var shownAs: Xtream.Channel? = channel
    /** Told (on this buffer's thread) when the connection drops: whoever plays it says how much there's in hand. */
    @JvmField @Volatile var onDrop: Runnable? = null
    /** TestHook: nothing comes in from now on, on this connection. */
    @Volatile private var hush = false

    constructor(c: Context, channel: Xtream.Channel?) : this(c, channel, MAX_MS)

    init {
        // A folder of its own: the one before it is still being cleared (and may write one last time) as this one starts.
        val all = File(app.cacheDir, "timeshift")
        synchronized(ALIVE) {
            dir = File(all, System.nanoTime().toString())
            ALIVE.add(dir)
            val old = all.listFiles()
            if (old != null) for (f in old) if (!ALIVE.contains(f)) clear(f)
        }
        dir.mkdirs()
        thread = Thread({ fill() }, "timeshift")
        thread.start()
        if (bridging) Thread({ listen() }, "timeshift-listen").apply { isDaemon = true }.start()
    }

    /**
     * A connection gone quiet is closed, so it's opened again while there's still some in hand: left to itself it would
     * wait 20 seconds, long after the picture stopped. Quiet for far longer than this provider ever is between sends.
     */
    private fun listen() {
        while (!done && failure == null) {
            SystemClock.sleep(500)
            val at = lastIn
            if (at == 0L) continue
            val quiet = SystemClock.uptimeMillis() - at
            if (quiet < quietLimit(longestQuiet)) continue
            AppLog.w("live: nothing came in for $quiet ms (at most $longestQuiet before), connecting again")
            lastIn = 0
            longestQuiet = quiet      // if that's how it is on this channel, it waits longer next time
            hush = false
            LiveNet.look(app)
            conn?.disconnect()
        }
    }

    /** The player has `ms` in hand: the time there is to join on. */
    fun inHand(ms: Long) {
        stitch.until = SystemClock.uptimeMillis() + ms - 800
    }

    /** TestHook: the connection drops, or (`quiet`) stays open and sends nothing more. */
    fun testDrop(quiet: Boolean) {
        LiveHealth.testing = true
        if (quiet) hush = true else Thread({ conn?.disconnect() }, "test-drop").start()
    }

    /** How many bytes have come in from the stream so far. */
    fun received(): Long {
        return written
    }

    /** The stream into the pieces until stopped; a dropped connection is picked up again (a short gap). */
    private fun fill() {
        val buffer = ByteArray(1 shl 16)
        var tries = 0
        var lastMark = 0L
        var out: RandomAccessFile? = null
        var outIndex = -1L
        var droppedAt = 0L
        // Into the pieces, across a piece's end.
        val keep = { b: ByteArray, from: Int, len: Int ->
            var off = from
            val end = from + len
            while (off < end) {
                val index = written / CHUNK
                val within = written % CHUNK
                if (index != outIndex) {
                    out?.close()
                    out = RandomAccessFile(piece(index), "rw")
                    outIndex = index
                }
                val part = Math.min((end - off).toLong(), CHUNK - within).toInt()
                out!!.seek(within)
                out!!.write(b, off, part)
                pcr.feed(b, off, part, written)
                off += part
                written += part
            }
        }
        try {
            while (!done && tries < 20) {
                var began = 0L
                try {
                    if (SystemClock.uptimeMillis() < LiveNet.testUntil) throw IOException("test: no internet")
                    val conn = open(Xtream.resolve(app, Xtream.streamUrl(app, channel!!, "ts")))
                    val code = conn.responseCode
                    if (code != 200) throw IOException("HTTP $code")
                    this.conn = conn
                    began = SystemClock.uptimeMillis()
                    conn.inputStream.use { input ->
                        while (!done) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            while (hush && !done) SystemClock.sleep(50)
                            val now = SystemClock.uptimeMillis()
                            if (lastIn > 0) longestQuiet = Math.max(longestQuiet, now - lastIn)
                            lastIn = now
                            if (!bridging) keep(buffer, 0, n)
                            else if (stitch.feed(buffer, n, now) { b, off, len ->
                                    // What comes next joins on where this stopped; with some of it missing (or twice), a hole.
                                    if (droppedAt > 0 && stitch.how != LiveStitch.EXACT) {
                                        pcr.gap(stitch.how == LiveStitch.NONE || stitch.how == LiveStitch.LATE || stitch.missedMs > HOLE_MS)
                                    }
                                    droppedAt = 0
                                    keep(b, off, len)
                                }) {
                                AppLog.w("live: joined on " + LiveStitch.name(stitch.how) + ", " + stitch.skipped / 1000 + " KB passed over" +
                                    (if (stitch.missedMs > 0) ", " + stitch.missedMs + " ms missed" else ""))
                                if (now < stitch.until) LiveHealth.bridged(app, shownAs)      // before what was in hand ran out
                            }
                            tries = 0
                            if (now - lastMark >= 2000) {
                                lastMark = now
                                trim()
                            }
                        }
                    }
                    if (!done) throw IOException("the stream ended")      // opened again, after a moment
                } catch (e: IOException) {
                    if (done) break
                    tries++
                    if (bridging) {
                        val again = stitch.joining()
                        stitch.dropped()
                        if (!stitch.joining()) pcr.gap(true)
                        droppedAt = SystemClock.uptimeMillis()
                        if (!again) onDrop?.run()
                    } else pcr.gap()      // what comes next joins on where this stopped
                    lastIn = 0
                    AppLog.w("live: pause buffer interrupted (" + e.message + "), again")
                    this.conn?.disconnect()
                    this.conn = null
                    // One that held: again at once, there's only so much in hand. One that won't stay open: a moment first.
                    val held = began > 0 && SystemClock.uptimeMillis() - began > 5000
                    if (!held && bridging && LiveNet.look(app) != LiveNet.FINE) tries = 1     // the home's own connection: until it's back
                    SystemClock.sleep(if (held && bridging) 150 else 1500)
                } finally {
                    this.conn?.disconnect()
                }
            }
            if (!done) failure = Ui.tr("A TV não conseguiu guardar o canal.", "The TV couldn't keep the channel.")
        } catch (e: RuntimeException) {
            failure = e.message
        } finally {
            if (out != null) try {
                out!!.close()
            } catch (ignored: IOException) {
            }
        }
    }

    /** The oldest pieces go: older than maxMs, or the TV's storage running short. */
    private fun trim() {
        val now = System.currentTimeMillis()
        var keepFrom = first
        synchronized(marks) {
            for (m in marks) {
                if (m[2] < now - maxMs) keepFrom = m[1] else break
            }
        }
        if (dir.usableSpace < MIN_FREE) keepFrom = Math.max(keepFrom, written - 4 * CHUNK)
        val firstPiece = first / CHUNK
        val keepPiece = keepFrom / CHUNK
        if (keepPiece <= firstPiece) return
        first = keepPiece * CHUNK      // first: what reads them moves on before they go
        var i = firstPiece
        while (i < keepPiece) piece(i++).delete()
        synchronized(marks) {
            while (marks.size > 1 && marks[1][1] <= first) marks.removeAt(0)
        }
    }

    private fun piece(index: Long): File {
        return File(dir, "$index.ts")
    }

    /** Stops filling and deletes the pieces (on another thread: the reader may still be closing). */
    fun stop() {
        done = true
        thread.interrupt()
        Thread({
            try {
                thread.join(300)
                conn?.disconnect()      // still reading: its stream is let go of now, not when the provider next sends
                thread.join(3000)
            } catch (ignored: InterruptedException) {
            }
            clear(dir)
            synchronized(ALIVE) {
                ALIVE.remove(dir)
            }
        }, "timeshift-clear").start()
    }

    /** Why it stopped filling (null: it's fine). */
    fun failure(): String? {
        return failure
    }

    /** Whether anything has come in yet. */
    fun started(): Boolean {
        return written > 0
    }

    /** The oldest moment still kept, and the newest (the stream's clock, ms). */
    fun oldest(): Long {
        synchronized(marks) {
            return if (marks.isEmpty()) 0 else marks[0][0]
        }
    }

    fun newest(): Long {
        synchronized(marks) {
            return if (marks.isEmpty()) 0 else marks[marks.size - 1][0]
        }
    }

    private val holes: MutableList<Long> = ArrayList()

    /**
     * The hole in the stream the player has come to, playing from `from` and now at `at` (`waiting`: it has run out): where
     * it goes on after it. The stream's own times jump there, so played through it stands still for as long as what's
     * missing. -1: none here.
     */
    fun holeAt(from: Long, at: Long, waiting: Boolean): Long {
        synchronized(marks) {
            return holeAt(holes, from, at, waiting)
        }
    }

    fun hasHoles(): Boolean = synchronized(marks) { holes.isNotEmpty() }

    /** Where moment `time` is in the pieces (the packet with the clock just before it, never before the oldest kept). */
    fun offsetAt(time: Long): Long {
        var at = first
        synchronized(marks) {
            for (m in marks) {
                if (m[0] > time) break
                at = m[1]
            }
        }
        return Math.max(first, at)
    }

    /** The moment (the stream's clock) of the bytes at `offset`. */
    fun timeAt(offset: Long): Long {
        var time = 0L
        synchronized(marks) {
            for (m in marks) {
                if (m[1] > offset) break
                time = m[0]
            }
        }
        return time
    }

    /** Where a player opened at `offset` begins (LiveStamp); null: not to be read there (yet, or any more). Reads the disk. */
    fun entryAt(offset: Long): LiveStamp.Entry? {
        val b = ByteArray(Math.min(written - offset, ENTRY_BYTES).coerceAtLeast(0).toInt())
        var have = 0
        try {
            while (have < b.size) {
                val pos = offset + have
                RandomAccessFile(piece(pos / CHUNK), "r").use { f ->
                    f.seek(pos % CHUNK)
                    val n = f.read(b, have, Math.min((b.size - have).toLong(), CHUNK - pos % CHUNK).toInt())
                    if (n <= 0) return LiveStamp.entry(b, have)
                    have += n
                }
            }
        } catch (ignored: IOException) {
        }
        return LiveStamp.entry(b, have)
    }

    /**
     * The last place before moment `time` (about then on the stream's clock; `stamp` exactly, in the sound's own time) a
     * player can start from with a whole picture: {its offset, what it calls 0 there}. Null: none in the last seconds.
     */
    fun entryBefore(time: Long, stamp: Long): LongArray? {
        var last = -1L
        var plain: LongArray? = null
        for (back in 0..ENTRY_BACK) {
            val offset = offsetAt(time - back * 500L)
            if (offset == last) continue
            last = offset
            val e = entryAt(offset) ?: continue
            if (e.zero > stamp || stamp - e.zero > 15_000) continue
            if (e.key in 0..stamp) return longArrayOf(offset, e.zero)
            if (e.key < 0 && plain == null) plain = longArrayOf(offset, e.zero)      // whole pictures not marked: here, then
        }
        return plain
    }

    /**
     * Reads the stream's clock (PCR) out of the MPEG-TS packets as they're written: a mark about twice a second.
     * Jumps (a new connection, the provider's own) are joined on, so the clock only moves ahead.
     */
    private inner class Pcr {
        private val packet = ByteArray(188)
        private var have = 0
        private var packetAt = 0L
        private var pid = -1
        private var base = -1L
        private var last = -1L
        private var shift = 0L
        private var lastMarkAt = -1000L
        private var gapped = false
        private var hole = false

        fun gap(hole: Boolean = false) {
            gapped = true
            this.hole = hole
            have = 0
        }

        /**
         * Whole packets are read where they are, a packet at a time (a 4K channel is some 15,000 a second: byte by
         * byte this thread took a fifth of a core); only one split across two reads is gathered first.
         */
        fun feed(b: ByteArray, off: Int, len: Int, at: Long) {
            var i = 0
            while (i < len) {
                if (have == 0) {
                    if (b[off + i] != 0x47.toByte()) {       // till a packet's start
                        i++
                        continue
                    }
                    packetAt = at + i
                    if (len - i >= 188) {
                        read(b, off + i)
                        i += 188
                        continue
                    }
                }
                val take = Math.min(188 - have, len - i)
                System.arraycopy(b, off + i, packet, have, take)
                have += take
                i += take
                if (have == 188) {
                    have = 0
                    read(packet, 0)
                }
            }
        }

        private fun read(packet: ByteArray, o: Int) {
            val afc = (packet[o + 3].toInt() shr 4) and 3
            val len = packet[o + 4].toInt() and 0xFF
            if ((afc and 2) == 0 || len < 7 || (packet[o + 5].toInt() and 0x10) == 0) return
            val p = ((packet[o + 1].toInt() and 0x1F) shl 8) or (packet[o + 2].toInt() and 0xFF)
            if (pid < 0) pid = p
            if (p != pid) return
            val v = ((packet[o + 6].toLong() and 0xFFL) shl 25) or ((packet[o + 7].toLong() and 0xFFL) shl 17) or
                    ((packet[o + 8].toLong() and 0xFFL) shl 9) or ((packet[o + 9].toLong() and 0xFFL) shl 1) or
                    ((packet[o + 10].toLong() and 0xFFL) shr 7)
            val ms = v / 90
            if (base < 0) base = ms
            var t = ms - base + shift
            if (last >= 0 && !gapped && t - last in HOLE_MS..10_000) AppLog.w("live: the provider left out " + (t - last) + " ms")
            if (last >= 0 && (gapped || t < last || t > last + 10_000)) {      // a jump: on from where it was
                shift += last + 40 - t
                t = last + 40
            }
            if (gapped && hole) {
                lastMarkAt = -1000L      // played from here exactly
                synchronized(marks) { holes.add(t) }
            }
            gapped = false
            hole = false
            last = t
            if (t - lastMarkAt < 500) return
            lastMarkAt = t
            synchronized(marks) {
                marks.add(longArrayOf(t, packetAt, System.currentTimeMillis()))
            }
        }
    }

    /** The player's source: the pieces from an offset (timeshift:<offset>), waiting at the end for more. */
    fun sources(): DataSource.Factory {
        return DataSource.Factory { Reader() }
    }

    private inner class Reader : BaseDataSource(false) {
        private var uri: Uri? = null
        private var pos = 0L
        private var input: RandomAccessFile? = null
        private var inIndex = -1L
        private var opened = false

        @Throws(IOException::class)
        override fun open(spec: DataSpec): Long {
            uri = spec.uri
            transferInitializing(spec)
            var from: Long
            try {
                from = java.lang.Long.parseLong(spec.uri.schemeSpecificPart)
            } catch (e: NumberFormatException) {
                from = first
            }
            pos = from + spec.position
            opened = true
            transferStarted(spec)
            return C.LENGTH_UNSET.toLong()
        }

        @Throws(IOException::class)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (true) {
                if (pos < first) pos = first       // what it was reading went (too old): on from the oldest kept
                val have = written - pos
                if (have > 0) {
                    val index = pos / CHUNK
                    val within = pos % CHUNK
                    if (index != inIndex) {
                        input?.close()
                        try {
                            input = RandomAccessFile(piece(index), "r")
                        } catch (e: FileNotFoundException) {
                            input = null
                            inIndex = -1
                            if (pos < first) continue      // it went just now: on from the oldest kept
                            throw e
                        }
                        inIndex = index
                    }
                    var n = Math.min(length.toLong(), Math.min(have, CHUNK - within)).toInt()
                    input!!.seek(within)
                    n = input!!.read(buffer, offset, n)
                    if (n <= 0) {       // not on the disk yet: a moment
                        SystemClock.sleep(20)
                        continue
                    }
                    pos += n
                    bytesTransferred(n)
                    return n
                }
                if (done || failure != null) return C.RESULT_END_OF_INPUT
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                SystemClock.sleep(40)      // at the newest: the rest as it comes
            }
        }

        override fun getUri(): Uri? {
            return uri
        }

        @Throws(IOException::class)
        override fun close() {
            input?.close()
            input = null
            inIndex = -1
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    companion object {
        /** A piece's size: whole MPEG-TS packets (188 bytes), about 24 MB. */
        const val CHUNK = 188L * 128 * 1024
        const val MAX_MS = 90 * 60_000L

        /** The next of `holes` when it's reached. Pure. */
        @JvmStatic
        fun holeAt(holes: List<Long>, from: Long, at: Long, waiting: Boolean): Long =
            holes.firstOrNull { from < it && at >= it - (if (waiting) 1500 else 250) } ?: -1
        /** Less than this missing isn't worth opening the player again for. */
        private const val HOLE_MS = 1500L
        /** How much is read to find where a player can start, and how many half seconds back it's looked for. */
        private const val ENTRY_BYTES = 188L * 12_000
        private const val ENTRY_BACK = 14

        /** How long a connection may be quiet, when it was never quiet longer than `longest` before. Pure. */
        @JvmStatic
        fun quietLimit(longest: Long): Long = Math.min(20_000L, Math.max(QUIET_MS, longest * 2))
        private const val QUIET_MS = 4_000L
        /** Live TV played through the buffer (Rewind any channel): the last quarter hour is kept. */
        const val ROLLING_MS = 15 * 60_000L
        private const val MIN_FREE = 800L * 1024 * 1024

        /** The folders in use in this process: anything else there was left behind. */
        private val ALIVE: MutableSet<File> = HashSet()

        /**
         * The stream's connection, following where the provider sends it on: many send each stream to another server (a
         * 302, often from http to https), which Java's own connection doesn't follow across, so it never started.
         */
        @Throws(IOException::class)
        private fun open(start: String?): HttpURLConnection {
            var url = start
            var hop = 0
            while (true) {
                val c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 10_000
                c.readTimeout = 20_000
                c.setRequestProperty("User-Agent", Live.USER_AGENT)
                val code = c.responseCode
                val to = if (code >= 300 && code < 400) c.getHeaderField("Location") else null
                if (to == null || hop >= 5) return c
                c.disconnect()
                url = URL(URL(url), to).toString()
                hop++
            }
        }

        private fun clear(dir: File) {
            val files = dir.listFiles()
            if (files != null) for (f in files) f.delete()
            dir.delete()
        }
    }
}
