package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Arrays
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * Live TV's channel logos, for Live TV (LiveView) and the home screen's Live TV row: downloaded once into the app's
 * files (shared by both processes, kept when the TV empties caches; 80 MB at most, the longest unused going first),
 * decoded small, kept in memory per process (the most recent ones), two at a time.
 */
internal object LiveLogos {
    private val MEMORY: MutableMap<String, Bitmap> = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 160
    }
    /** Those on their way, each with everyone to tell (a crest can be on a card, a tile and a row at once). */
    private val PENDING = HashMap<String, MutableSet<Runnable>>()
    private const val MAX_TOLD = 64
    /** The ones that couldn't be had, and when: asked again a good while later (the network was down). */
    private val FAILED = HashMap<String, Long>()
    private const val AGAIN = 10 * 60_000L
    private val IO: ExecutorService = Executors.newFixedThreadPool(2)
    /** Teams' crests on their own: they'd wait behind every channel's logo, some on servers that never answer. */
    private val CRESTS: ExecutorService = Executors.newFixedThreadPool(2)

    /** The logo, ready to draw, or null (loading: `loaded` runs on a background thread when it's there; or none). */
    @JvmStatic
    fun get(c: Context, url: String?, loaded: Runnable?): Bitmap? {
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return null
        synchronized(MEMORY) {
            val b = MEMORY[url]
            val failed = FAILED[url]
            if (b != null || failed != null && SystemClock.elapsedRealtime() - failed < AGAIN) return b
            val asked = PENDING[url]
            if (asked != null) {
                if (loaded != null && asked.size < MAX_TOLD) asked.add(loaded)
                return null
            }
            PENDING[url] = LinkedHashSet<Runnable>().also { if (loaded != null) it.add(loaded) }
        }
        val app = c.applicationContext
        (if (url.contains("espncdn.com/")) CRESTS else IO).execute {
            var b: Bitmap? = null
            try {
                b = load(app, url)
            } catch (ignored: IOException) {   // the channel's letters instead
            } catch (ignored: RuntimeException) {
            } catch (ignored: OutOfMemoryError) {
            }
            val got = b
            val dark = got != null && dark(got)
            val tell = synchronized(MEMORY) {
                if (got != null) {
                    MEMORY[url] = got
                    FAILED.remove(url)
                } else {
                    FAILED[url] = SystemClock.elapsedRealtime()
                }
                if (dark) DARK.add(got!!)
                PENDING.remove(url)
            }
            if (got != null) tell?.forEach { it.run() }
        }
        return null
    }

    /** Whether `url` couldn't be had (the channel's other logo, or its letters, instead). */
    @JvmStatic
    fun failed(url: String?): Boolean {
        synchronized(MEMORY) {
            return url != null && FAILED.containsKey(url)
        }
    }

    /** Logos dark on a see-through background: shown on a light plate (they would vanish on the dark tiles). */
    private val DARK: MutableSet<Bitmap> = Collections.newSetFromMap(WeakHashMap())

    @JvmStatic
    fun isDark(b: Bitmap?): Boolean {
        synchronized(MEMORY) {
            return DARK.contains(b)
        }
    }

    /** Mostly see-through, and what's drawn is dark (sampled on a grid). */
    private fun dark(b: Bitmap): Boolean {
        val w = b.width
        val h = b.height
        var seen = 0
        var clear = 0
        var lum = 0L
        for (gy in 0 until 24) {
            for (gx in 0 until 24) {
                val px = b.getPixel(min(w - 1, gx * w / 24 + w / 48), min(h - 1, gy * h / 24 + h / 48))
                if ((px ushr 24) < 128) {
                    clear++
                    continue
                }
                seen++
                lum += ((((px shr 16) and 255) * 3 + ((px shr 8) and 255) * 6 + (px and 255)) / 10).toLong()
            }
        }
        return seen > 8 && clear > 576 / 10 && lum / seen < 70
    }

    /** Kept in the app's own files, not its cache (which the TV empties when it's short of room): fetched once. */
    private const val KEEP_BYTES = 80L * 1024 * 1024
    private var pruned = false

    @Throws(IOException::class)
    private fun load(c: Context, url: String): Bitmap {
        val name = Integer.toHexString(url.hashCode()) + ".img"
        val dir = File(c.filesDir, "live-logos")
        val f = File(dir, name)
        if (!f.exists()) {      // one fetched before they moved: brought over, not fetched again
            val old = File(File(c.cacheDir, "live-logos"), name)
            dir.mkdirs()
            if (old.exists() && !old.renameTo(f)) {
                old.delete()
            }
        } else {
            f.setLastModified(System.currentTimeMillis())      // in use: the last to go when there are too many
        }
        prune(dir)
        if (!f.exists()) {
            dir.mkdirs()
            val part = File(f.path + "." + Process.myPid() + ".part")
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", Live.USER_AGENT)
            try {
                conn.inputStream.use { input ->
                    FileOutputStream(part).use { out ->
                        val buffer = ByteArray(16384)
                        var total = 0
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            total += n
                            if (total > 2_000_000) throw IOException("logo too big")
                            out.write(buffer, 0, n)
                        }
                    }
                }
            } catch (e: IOException) {
                part.delete()
                throw e
            } finally {
                conn.disconnect()
            }
            if (!part.renameTo(f) && !f.exists()) throw IOException("couldn't save the logo")
        }
        return decode(f)
    }

    /** Over KEEP_BYTES of logos: the ones unused longest go (once per process, on the loading thread). */
    private fun prune(dir: File) {
        synchronized(this) {
            if (pruned) return
            pruned = true
        }
        val files = dir.listFiles { _, n -> n.endsWith(".img") } ?: return
        var total = 0L
        for (x in files) total += x.length()
        if (total <= KEEP_BYTES) return
        Arrays.sort(files) { a, b -> java.lang.Long.compare(a.lastModified(), b.lastModified()) }
        for (x in files) {
            if (total <= KEEP_BYTES * 3 / 4) break
            total -= x.length()
            x.delete()
        }
    }

    @Throws(IOException::class)
    private fun decode(f: File): Bitmap {
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        BitmapFactory.decodeFile(f.path, bounds)
        val opts = BitmapFactory.Options()
        opts.inSampleSize = 1
        while (bounds.outWidth / (opts.inSampleSize * 2) >= 360 && bounds.outHeight / (opts.inSampleSize * 2) >= 200) opts.inSampleSize *= 2
        val b = BitmapFactory.decodeFile(f.path, opts)
        if (b == null) {
            f.delete()
            throw IOException("unreadable logo")
        }
        return b
    }
}
