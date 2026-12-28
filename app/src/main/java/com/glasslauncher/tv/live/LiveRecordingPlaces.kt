package com.glasslauncher.tv.live

import android.content.Context
import android.content.SharedPreferences

/**
 * Where each recording was left, by its id: it goes on from there, and the Recordings page says what's been watched.
 * Apart from the recordings' own file, which the recorder writes while it's at it. Written by Live TV's process only.
 */
internal object LiveRecordingPlaces {
    /** Under this, it wasn't really watched; over this share of it, all of it was. */
    private const val MIN_MS = 60_000L
    private const val DONE = 0.95f

    /** How far into it (ms), and how long it is. */
    class Place(@JvmField val at: Long, @JvmField val length: Long) {
        fun watched(): Boolean = at >= length * DONE
        fun left(): Long = Math.max(0, length - at)
    }

    /** Its place once left at `position`; as before when it was hardly watched this time. Pure. */
    fun after(before: Place?, position: Long, length: Long): Place? =
        if (length <= 0 || position < MIN_MS) before else Place(Math.min(position, length), length)

    /** Where it starts: where it was left, the start when it was never watched or all of it was. Pure. */
    fun start(place: Place?): Long = if (place == null || place.watched()) 0 else place.at

    fun parse(s: String?): Place? {
        val parts = (s ?: return null).split('/')
        val at = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val length = parts.getOrNull(1)?.toLongOrNull() ?: return null
        return if (at < 0 || length <= 0) null else Place(at, length)
    }

    fun text(p: Place): String = p.at.toString() + "/" + p.length

    private fun sp(c: Context): SharedPreferences = c.applicationContext.getSharedPreferences("live-recording-places", Context.MODE_PRIVATE)

    fun of(c: Context, id: String?): Place? = if (id == null || !LiveOptions.recordPlaces(c)) null else parse(sp(c).getString(id, null))

    /** The same from the home screen's process: read again when Live TV wrote it since. */
    @Suppress("DEPRECATION")
    fun elsewhere(c: Context, id: String?): Place? = if (id == null || !LiveOptions.recordPlaces(c)) null
        else parse(c.applicationContext.getSharedPreferences("live-recording-places", Context.MODE_MULTI_PROCESS).getString(id, null))

    fun left(c: Context, id: String?, position: Long, length: Long) {
        if (id == null || !LiveOptions.recordPlaces(c)) return
        val p = after(parse(sp(c).getString(id, null)), position, length) ?: return
        sp(c).edit().putString(id, text(p)).apply()
    }

    /** Watched to its end, or not at all: said by hand. */
    fun mark(c: Context, id: String?, watched: Boolean, length: Long) {
        if (id == null) return
        if (watched) sp(c).edit().putString(id, text(Place(Math.max(1, length), Math.max(1, length)))).apply()
        else sp(c).edit().remove(id).apply()
    }

    /** Drops those of recordings that are gone. */
    fun tidy(c: Context, ids: Set<String>) {
        val gone = sp(c).all.keys - ids
        if (gone.isEmpty()) return
        val e = sp(c).edit()
        for (id in gone) e.remove(id)
        e.apply()
    }
}
