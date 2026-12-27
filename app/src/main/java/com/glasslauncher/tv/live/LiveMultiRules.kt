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

    // MARK: - Picking a box's channel

    /** How the boxes stand small while a channel is picked: `out` (1920 space) made smaller, all within `bounds`, from (x, y), `w` × `h` at most. */
    @JvmStatic
    fun scale(boundsW: Float, boundsH: Float, w: Float, h: Float): Float = if (boundsW <= 0 || boundsH <= 0) 1f else Math.min(w / boundsW, h / boundsH)

    /** How much of a box `box` wide for its height a picture of `shape` fills, across and down; all of it when they're nearly the same, or not known. */
    @JvmStatic
    fun fit(shape: Float, box: Float): FloatArray {
        if (shape <= 0 || box <= 0 || Math.abs(shape / box - 1) < 0.03f) return floatArrayOf(1f, 1f)
        return if (shape < box) floatArrayOf(shape / box, 1f) else floatArrayOf(1f, box / shape)
    }

    /** The letters and numbers of the keys, six to a line; the wide ones after them are the last line. */
    const val LETTERS = 36
    private const val ACROSS = 6

    /** The key under (`dir` 1) or over (-1) key `i` of `n`; `i` itself past the last line. */
    @JvmStatic
    fun keyBelow(i: Int, n: Int, dir: Int): Int {
        val wide = n - LETTERS
        if (i >= LETTERS) return if (dir > 0) i else LETTERS - ACROSS + (i - LETTERS) * ACROSS / wide
        val to = i + dir * ACROSS
        return if (to < 0) i else if (to < LETTERS) to else LETTERS + (i % ACROSS) * wide / ACROSS
    }

    /** Key `i` is the first of its line; the last of it. */
    @JvmStatic
    fun keyStarts(i: Int): Boolean = if (i >= LETTERS) i == LETTERS else i % ACROSS == 0
    @JvmStatic
    fun keyEnds(i: Int, n: Int): Boolean = if (i >= LETTERS) i == n - 1 else i % ACROSS == ACROSS - 1

    /** How far a column of `n` rows of `step` has gone to keep row `at` in the middle of `room`, never past its ends. */
    @JvmStatic
    fun scrollTo(at: Int, n: Int, step: Float, room: Float): Float =
        Math.max(0f, Math.min((at + 0.5f) * step - room / 2, n * step - room))

    /**
     * The channels with every word of `typed`, the best first: that number, a name that starts so, a word that does,
     * the rest; each in the list's order.
     */
    @JvmStatic
    fun find(all: List<Xtream.Channel>, typed: String): List<Xtream.Channel> {
        val q = Xtream.fold(typed).trim()
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ').filter { it.isNotEmpty() }
        val best = Array(4) { ArrayList<Xtream.Channel>() }
        for (ch in all) {
            val num = ch.num.toString()
            val key = ch.key
            val rank = if (ch.num > 0 && num == q) 0
                else if (words.all { key.contains(it) }) { if (key.startsWith(q)) 1 else if ((" $key").contains(" $q")) 2 else 3 }
                else if (words.size == 1 && q.length >= 5 && key.indexOf(' ') >= 0 && key.replace(" ", "").contains(q)) 3      // "skynews"
                else continue
            best[rank].add(ch)
        }
        return best.asList().flatten().take(FOUND)
    }

    private const val FOUND = 300
}
