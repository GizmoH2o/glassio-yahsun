package com.glasslauncher.tv.live

import android.graphics.Bitmap
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Pictures of a film or an episode at other times, for going along it (VodPeekFile reads them). They're asked of the provider
 * beside the film itself, so only where the account has a stream to spare (Settings › On demand › Preview pictures).
 */
internal class VodPeeks(url: String, private val got: () -> Unit) {
    private val io = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "vod-peeks").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY } }
    private val file = VodPeekFile(url) { synchronized(this) { !closed && (warming || wanted.any { Math.abs(it - reading) <= NEAR_MS }) } }
    private val made = object : LinkedHashMap<Long, Bitmap>(48, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Bitmap>): Boolean = size > KEEP
    }
    private val none = HashSet<Long>()
    private var wanted: List<Long> = emptyList()
    private var warming = false
    /** The one that's being read: given up once it isn't wanted. */
    private var reading = 0L
    private var warm = false
    private var working = false
    private var closed = false
    private var misses = 0
    private var last: ScheduledFuture<*>? = null

    /** It can't be read this way (or the provider said no): not asked again. */
    @Volatile var over = false
        private set
    /** The provider's being asked, or was a moment ago. */
    @Volatile var open = false
        private set

    /** The picture there, or one so near that it's as good. */
    fun at(ms: Long): Bitmap? = synchronized(this) { made[ms] ?: near(ms)?.let { made[it] } }

    private fun near(ms: Long): Long? = made.keys.minByOrNull { Math.abs(it - ms) }?.takeIf { Math.abs(it - ms) <= NEAR_MS }

    /** Its index is read, so the first picture comes sooner. */
    fun warm() {
        synchronized(this) {
            if (warm) return
            warm = true
            warming = true
            begin()
        }
    }

    /** These, the most wanted first; what was asked for before and hasn't begun is left out. None: the film has the line to itself. */
    fun want(times: List<Long>) {
        synchronized(this) {
            wanted = times
            if (next() != null) begin()
        }
    }

    private fun begin() {
        if (closed || over || working) return
        working = true
        open = true
        last?.cancel(false)
        io.execute(::work)
    }

    private fun next(): Long? = wanted.firstOrNull { it !in none && near(it) == null }

    private fun work() {
        while (true) {
            var index = false
            val t = synchronized(this) {
                index = warming
                val n = if (closed || over) null else if (index) 0L else next()
                if (n == null) {
                    working = false
                    if (!closed) last = io.schedule({
                        file.rest()
                        open = false
                    }, IDLE_S, TimeUnit.SECONDS)
                }
                n?.also { reading = it }
            } ?: return
            var b: Bitmap? = null
            var why = ""
            try {
                if (index) file.open() else b = file.picture(t)
            } catch (e: VodPeekFile.Dropped) {
                synchronized(this) { warming = false }
                continue
            } catch (e: Exception) {      // (never an address: none of them carry it but a connection's)
                why = if (e.javaClass == java.io.IOException::class.java) e.message.orEmpty() else e.javaClass.simpleName
            } catch (e: OutOfMemoryError) {
                why = "no memory"
            }
            synchronized(this) {
                warming = false
                if (b != null) {
                    made[t] = b
                    misses = 0
                } else if (why.isNotEmpty()) {
                    if (!index) none.add(t)
                    if (++misses >= MISSES) {
                        over = true
                        AppLog.w("on demand: no preview pictures from this file: $why")
                    }
                }
            }
            got()
        }
    }

    /** Another file, or the provider minds. */
    fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            wanted = emptyList()
            last?.cancel(false)
            made.clear()
            io.execute { file.rest() }
            io.shutdown()
        }
    }

    private companion object {
        const val KEEP = 32
        const val MISSES = 3
        const val IDLE_S = 12L
        const val NEAR_MS = 4000L
    }
}
