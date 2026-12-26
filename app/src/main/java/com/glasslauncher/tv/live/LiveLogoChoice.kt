package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Which logo each channel shows, beyond the setting (Live TV › Settings › Channel logos): a channel's own pick (hold
 * OK on it › Logo: its provider's, the guide's, the public database's), and the logos Live TV ended up with, kept
 * for the home screen's process (its Live TV cards show the same ones).
 */
internal object LiveLogoChoice {
    private const val PICKS = "live-logo-picks.json"
    private const val SHOWN = "live-logo-shown.json"

    // MARK: - A channel's own pick

    /** Channel `id`'s pick (LiveOptions.LOGOS_*), -1: the setting's. */
    @JvmStatic
    fun pick(c: Context, id: Int): Int {
        synchronized(this) {
            val v = picks(c)[id]
            return v ?: -1
        }
    }

    /** Every channel's pick, by id (read once, kept as it changes). */
    @JvmStatic
    fun picks(c: Context): MutableMap<Int, Int> {
        synchronized(this) {
            if (picks == null) {
                val made = HashMap<Int, Int>()
                picks = made
                val o = read(File(c.filesDir, PICKS))
                if (o != null) {
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = o.optInt(k, -1)
                        try {
                            if (v >= LiveOptions.LOGOS_PROVIDER && v <= LiveOptions.LOGOS_PUBLIC) made[Integer.parseInt(k)] = v
                        } catch (ignored: NumberFormatException) {
                        }
                    }
                }
            }
            return picks!!
        }
    }

    private var picks: MutableMap<Int, Int>? = null

    /** Another playlist: its own picks are read again. */
    @JvmStatic
    fun forget() {
        synchronized(this) { picks = null }
    }

    /** Channel `id` shows `source`'s logo from now on (-1: as the setting says). */
    @JvmStatic
    fun setPick(c: Context, id: Int, source: Int) {
        synchronized(this) {
            val p = picks(c)
            if (source < 0) p.remove(id) else p[id] = source
            val o = JSONObject()
            try {
                for ((key, value) in p) o.put(key.toString(), value)
                Xtream.write(File(c.filesDir, PICKS), o.toString())
            } catch (e: JSONException) {
                AppLog.w("live: couldn't keep the channel's logo")
            } catch (e: IOException) {
                AppLog.w("live: couldn't keep the channel's logo")
            }
        }
    }

    // MARK: - What Live TV shows, for the home screen

    /** Live TV's side: each channel's logo where it isn't the provider's (background thread). */
    @JvmStatic
    fun saveShown(c: Context, shown: Map<Int, String?>) {
        val o = JSONObject()
        try {
            for ((key, value) in shown) o.put(key.toString(), value)
            Xtream.write(File(c.filesDir, SHOWN), o.toString())
        } catch (e: JSONException) {
            AppLog.w("live: couldn't keep the logos shown")
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep the logos shown")
        }
    }

    private var shown: MutableMap<Int, String>? = null
    private var shownAt = -1L

    /** The home screen's side: channel `id`'s logo as Live TV shows it, or null (the provider's). */
    @JvmStatic
    fun shown(c: Context, id: Int): String? {
        synchronized(this) {
            val f = File(c.filesDir, SHOWN)
            val at = if (f.exists()) f.lastModified() else 0
            if (shown == null || at != shownAt) {
                val made = HashMap<Int, String>()
                shown = made
                val o = if (at == 0L) null else read(f)
                if (o != null) {
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        try {
                            made[Integer.parseInt(k)] = o.optString(k)
                        } catch (ignored: NumberFormatException) {
                        }
                    }
                }
                shownAt = at
            }
            val v = shown!![id]
            return if (v == null || v.isEmpty()) null else v
        }
    }

    private fun read(f: File): JSONObject? {
        if (!f.exists()) return null
        return try {
            FileInputStream(f).use { input -> JSONObject(Xtream.read(input)) }
        } catch (e: IOException) {
            null
        } catch (e: JSONException) {
            null
        }
    }
}
