package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * What a title opens behind: its picture over the whole screen and its logo, which fills as it loads. Fetched as the
 * player opens; the last few are kept in the cache, so going on with something shows them at once.
 */
internal class VodArt(@JvmField val back: Bitmap?, @JvmField val logo: Bitmap?, /** Too dark to see on a dimmed picture: drawn white. */ @JvmField val dark: Boolean) {
    companion object {
        private const val KEEP = 24
        private const val MAX_BYTES = 6_000_000
        private val io = Executors.newFixedThreadPool(2)

        /** The picture's address: the one it came with, else by its IMDb id (where Stremio has its own from); "" for none. Pure. */
        fun backOf(p: VodPlay): String = p.back.ifEmpty { if (p.imdb.isEmpty()) "" else "https://images.metahub.space/background/medium/" + p.imdb + "/img" }
        fun logoOf(p: VodPlay): String = p.logo.ifEmpty { if (p.imdb.isEmpty()) "" else "https://images.metahub.space/logo/medium/" + p.imdb + "/img" }

        /** Each as it comes ([got] on a background thread): the logo doesn't wait for the bigger picture. */
        fun load(c: Context, p: VodPlay, got: (back: Bitmap?, logo: Bitmap?, dark: Boolean) -> Unit) {
            val app = c.applicationContext
            val back = backOf(p)
            val logo = logoOf(p)
            if (logo.isNotEmpty()) io.execute { picture(app, logo, 720, 240)?.let { got(null, it, LiveLogos.dark(it)) } }
            if (back.isNotEmpty()) io.execute { picture(app, back, 1280, 720)?.let { got(it, null, false) } }
        }

        /** An episode's still for the whole screen (TMDB's at a bigger size); [got] on a background thread, only when there's one. */
        fun still(c: Context, url: String, got: (Bitmap) -> Unit) {
            val app = c.applicationContext
            if (url.isNotEmpty()) io.execute { picture(app, big(url), 1280, 720)?.let(got) }
        }

        /** Pure. */
        fun big(url: String): String = if (url.startsWith("https://image.tmdb.org/")) url.replace("/t/p/w500/", "/t/p/w1280/") else url

        /** Fetched for later, when it isn't here yet. */
        fun ahead(c: Context, url: String) {
            val app = c.applicationContext
            io.execute {
                try {
                    val big = big(url)
                    val dir = File(app.cacheDir, "vod-art")
                    val f = File(dir, Integer.toHexString(big.hashCode()) + ".img")
                    if (!f.exists()) keep(dir, f, fetch(big))
                } catch (ignored: IOException) {
                } catch (ignored: RuntimeException) {
                }
            }
        }

        private fun picture(c: Context, url: String, w: Int, h: Int): Bitmap? = try {
            val dir = File(c.cacheDir, "vod-art")
            val f = File(dir, Integer.toHexString(url.hashCode()) + ".img")
            val bytes = if (f.exists()) f.readBytes().also { f.setLastModified(System.currentTimeMillis()) } else fetch(url).also { keep(dir, f, it) }
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            o.inJustDecodeBounds = false
            o.inSampleSize = 1
            while (o.outWidth / (o.inSampleSize * 2) >= w && o.outHeight / (o.inSampleSize * 2) >= h) o.inSampleSize *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) ?: null.also { f.delete() }
        } catch (e: IOException) {
            null      // its name instead, on black
        } catch (e: RuntimeException) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }

        private fun fetch(url: String): ByteArray {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 6000
            conn.readTimeout = 8000
            try {
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        if (out.size() > MAX_BYTES) throw IOException("picture too big")
                    }
                    return out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }

        private fun keep(dir: File, f: File, bytes: ByteArray) {
            try {
                dir.mkdirs()
                val part = File(f.path + ".part")
                part.writeBytes(bytes)
                if (!part.renameTo(f)) part.delete()
                val all = dir.listFiles() ?: return
                if (all.size > KEEP) all.sortedBy { it.lastModified() }.take(all.size - KEEP).forEach { it.delete() }
            } catch (ignored: IOException) {      // no room: fetched again next time
            }
        }
    }
}
