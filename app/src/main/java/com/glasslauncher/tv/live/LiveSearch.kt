package com.glasslauncher.tv.live

import android.content.Context
import android.content.Intent
import java.io.File
import java.util.Collections

/**
 * Live TV's search is Glassio's Search: one page for everything, opened on its Live TV results (the channels by name or
 * number, the shows on now, coming up and on catch-up, recordings, Follow). Back from it goes back to Live TV.
 */
internal object LiveSearch {
    /** Glassio's Search, with `words` typed (none: empty), on Live TV's results, Back coming back here. */
    @JvmStatic
    fun open(c: Context, words: String?) {
        try {
            c.startActivity(Intent(c, com.glasslauncher.tv.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("open_search", (words ?: "").jtrim())
                .putExtra("open_search_filter", "live")
                .putExtra("open_search_back", "live"))
        } catch (e: RuntimeException) {
            AppLog.w("live: search: " + e)
        }
    }

    /**
     * The guides saved on the TV (every channel browsed, kept between visits): shows ending after `from` with every
     * word, a few per channel, by start. Background thread.
     */
    @JvmStatic
    fun savedShows(c: Context, lineup: Xtream.Lineup, words: Array<String>, from: Long): MutableList<Array<Any>> {
        val out: MutableList<Array<Any>> = ArrayList()
        val files = File(c.cacheDir, "live-epg").listFiles()
        var i = 0
        while (files != null && i < files.size && out.size < 120) {
            val n = files[i++].name
            if (!n.endsWith(".json")) continue
            val id: Int
            try {
                id = Integer.parseInt(n.substring(0, n.length - 5))
            } catch (e: NumberFormatException) {
                continue
            }
            val ch = lineup.find(id)
            if (ch != null && lineup.away.contains(ch.id)) continue
            val g = (if (ch == null) null else Xtream.savedGuide(c, id)) ?: continue
            var found = 0
            for (p in g.programs) {
                if (p.end <= from) continue
                val t = Xtream.fold(p.title)
                var match = true
                for (w in words) if (!t.contains(w)) match = false
                if (match) {
                    out.add(arrayOf(ch!!, p))
                    if (++found >= 8) break
                }
            }
        }
        Collections.sort(out) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
        return out
    }
}
