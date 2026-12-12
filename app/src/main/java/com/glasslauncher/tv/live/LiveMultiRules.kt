package com.glasslauncher.tv.live

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Multiview's rules: which boxes use the video chip, saved views, and the wall of live matches. Pure. */
internal object LiveMultiRules {
    /** How many views are kept. */
    const val SAVED = 6

    /** A saved Multiview: its channels (the first box first) and whether it's picture-in-picture. */
    class View {
        @JvmField var name: String? = ""
        @JvmField var pip = false
        @JvmField val channels: MutableList<Int> = ArrayList()
    }

    /**
     * Whether a box decodes on the video chip. This TV runs two at full speed (measured: 50 fps each, against 7 in
     * software), so all of them do, unless the setting's off or the chip already refused this box.
     */
    @JvmStatic
    fun hardware(allOn: Boolean, refused: Boolean, box: Int, focus: Int): Boolean {
        if (refused) return false
        return allOn || box == focus
    }

    const val FROZEN_MS = 12_000L
    const val STUCK_MS = 25_000L
    const val TRIES = 5

    /**
     * Whether a box's picture stands still: nothing new drawn for a while though it plays, or waiting for data longer
     * than a slow moment (`since`: when it last moved). Pure.
     */
    @JvmStatic
    fun frozen(ready: Boolean, began: Boolean, since: Long, now: Long): Boolean =
        began && since > 0 && now - since > (if (ready) FROZEN_MS else STUCK_MS)

    /** The seconds of a wait, at least one till it's over. Pure. */
    @JvmStatic
    fun seconds(at: Long, now: Long): Int = if (at <= now) 0 else ((at - now + 999) / 1000).toInt()

    /** Where button `at` of `n` goes with ◀ or ▶; -1: past the end, to the next box. Pure. */
    @JvmStatic
    fun button(at: Int, n: Int, right: Boolean): Int {
        val to = at + if (right) 1 else -1
        return if (to < 0 || to >= n) -1 else to
    }

    /** The channels for the wall: each once, no more than the account allows. */
    @JvmStatic
    fun wall(onNow: List<Int>, allowed: Int): MutableList<Int> {
        val out = ArrayList<Int>()
        for (ch in onNow) if (out.size < allowed && !out.contains(ch)) out.add(ch)
        return out
    }

    /** A view's name: its channels. */
    @JvmStatic
    fun name(channels: List<String?>): String = java.lang.String.join(" + ", channels)

    /** `views` with `v` first; the same channels again replace the old one. None without channels. */
    @JvmStatic
    fun add(views: List<View>, v: View): List<View> {
        if (v.channels.isEmpty()) return views
        val out = ArrayList<View>()
        out.add(v)
        for (o in views) if (o.channels != v.channels && out.size < SAVED) out.add(o)
        return out
    }

    @JvmStatic
    fun remove(views: List<View>, at: Int): MutableList<View> {
        val out = ArrayList(views)
        if (at >= 0 && at < out.size) out.removeAt(at)
        return out
    }

    @JvmStatic
    fun write(views: List<View>): String {
        val a = JSONArray()
        try {
            for (v in views) {
                val ch = JSONArray()
                for (id in v.channels) ch.put(id)
                a.put(JSONObject().put("name", v.name).put("pip", v.pip).put("ch", ch))
            }
        } catch (ignored: JSONException) {
        }
        return a.toString()
    }

    @JvmStatic
    fun parse(json: String?): MutableList<View> {
        val out = ArrayList<View>()
        try {
            val a = JSONArray(json)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val v = View()
                v.name = o.optString("name")
                v.pip = o.optBoolean("pip")
                val ch = o.getJSONArray("ch")
                for (j in 0 until ch.length()) v.channels.add(ch.getInt(j))
                out.add(v)
            }
        } catch (ignored: JSONException) {
        }
        return out
    }

    /** Picture-in-picture: box 0 the whole screen, box 1 small at the bottom right (1920 space). */
    @JvmStatic
    fun placePip(box: Int): FloatArray = if (box == 0) floatArrayOf(0f, 0f, 1920f, 1080f) else floatArrayOf(1296f, 680f, 1872f, 1004f)
}
