package com.glasslauncher.tv.live

import java.util.Locale

/** How the channel list is put together, apart from drawing it: the categories by country, where each stands, a channel's day. Pure. */
internal object LiveListRules {
    /** A category's own part of a name like "Sports | Setanta", for where the whole doesn't fit. */
    fun tail(name: String): String = name.substringAfterLast(" | ").trim().ifEmpty { name }

    /**
     * The places of the categories whose countries are `codes` ("" for none), each country's together, those of none
     * last. The countries come as they first do, or by `name` when it's given, `own` (the TV's) before the others. Within
     * one, as they were.
     */
    fun byCountry(codes: List<String>, own: String = "", name: ((String) -> String)? = null): List<Int> {
        val groups = LinkedHashMap<String, MutableList<Int>>()
        for (i in codes.indices) groups.getOrPut(codes[i]) { ArrayList() }.add(i)
        val rest = groups.remove("") ?: emptyList<Int>()
        val order = if (name == null) groups.keys.toList() else groups.keys.sortedBy { Xtream.fold(name(it)) }
        return (order.filter { it == own } + order.filter { it != own }).flatMap { groups[it]!! } + rest
    }

    /**
     * What's headed over each category: its country where that changes, "" over the first with none, null for nothing.
     * `codes`: null for one of Glassio's own or yours, which need none. All of one country (or of none): no headings.
     */
    fun headings(codes: List<String?>): List<String?> {
        if (codes.filterNotNull().distinct().size < 2) return codes.map { null }
        return codes.mapIndexed { i, c -> if (c == null || i > 0 && codes[i - 1] == c) null else c }
    }

    /** The top of each row (the first is Search, over the categories), `step` apart, `head` more over one that's headed; then where they end. */
    fun tops(headings: List<String?>, step: Float, head: Float): FloatArray {
        val out = FloatArray(headings.size + 2)
        out[1] = step
        for (i in headings.indices) {
            if (headings[i] != null) out[i + 1] += head
            out[i + 2] = out[i + 1] + step
        }
        return out
    }

    /** How far down a column is, so what's from `top` to `bottom` shows with `more` to spare on both sides while there is. */
    fun scrollTo(top: Float, bottom: Float, now: Float, room: Float, all: Float, more: Float): Float {
        var s = now
        if (bottom + more > s + room) s = bottom + more - room
        if (top - more < s) s = top - more
        return Math.max(0f, Math.min(s, all - room))
    }

    /** The first of `list` still to come; past its end when there's none. */
    fun nextOf(list: List<Xtream.Program>, now: Long): Int {
        val i = list.indexOfFirst { it.start > now }
        return if (i < 0) list.size else i
    }

    /** The first of `list` there's something to do with: from the catch-up, else what's on. */
    fun firstOf(list: List<Xtream.Program>, channel: Xtream.Channel, now: Long): Int {
        val i = list.indexOfFirst { it.end > now || LiveView.replayable(channel, it, now) }
        return if (i < 0) list.size else i
    }

    /** A country as its people's language says it: "UK" → "United Kingdom". */
    fun country(code: String, locale: Locale): String {
        val n = Locale("", if (code == "UK") "GB" else code).getDisplayCountry(locale)
        return n.ifEmpty { code }
    }
}
