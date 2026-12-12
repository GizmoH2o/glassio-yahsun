package com.glasslauncher.tv.live

import java.util.Collections
import java.util.regex.Pattern
import kotlin.math.max
import kotlin.math.min

/**
 * Which channels should have a guide, and a guide for one that has none. A wrong guide is worse than none, so a name
 * only counts when exactly one guide channel has it and it's long enough not to be a coincidence. Pure.
 */
internal object LiveGuideMatch {
    private const val SHORTEST = 4
    /** "DAZN US 70: NO EVENT", "(FLSP 171) | hockey: …", "F1 TV 01 | Offline": a numbered slot, its name the event. */
    private val EVENT_SLOT = Pattern.compile("^\\(?[\\p{L}0-9+ .]*?\\b\\d{1,4}\\)?\\s*[:|]")
    private val COUNTRY_END = Regex("\\.[a-z]{2}$")
    private val ID_MARKS = Regex("[._\\-]")

    /** The guide file's names ({id: name}) as {name's key: id}, for the ids that have shows; a shared name has none. */
    @JvmStatic
    fun unique(file: Map<String, String>, guided: Set<String>): MutableMap<String, String> {
        val out = HashMap<String, String>()
        for (e in file.entries) {
            if (!guided.contains(e.key)) continue
            val key = LiveMerge.nameKey(e.value)
            if (key.length < SHORTEST) continue
            val had = out[key]
            out[key] = if (had == null || had == e.key) e.key else ""
        }
        return out
    }

    /** The guide channel with this channel's name, or null. */
    @JvmStatic
    fun find(name: String?, names: Map<String, String>): String? {
        val id = names[LiveMerge.nameKey(name)]
        return if (id == null || id.isEmpty()) null else id
    }

    /**
     * The guide channels ({id, name, source}) most like a channel's name, best first, at most `max`: the same name,
     * then one starting with the other, then the most words in common (its name's or its ID's). For choosing by hand.
     */
    @JvmStatic
    fun suggest(name: String?, all: List<Array<String>>, max: Int): MutableList<Array<String>> {
        val split = LiveCountry.split(name ?: "")
        val want = LiveMerge.nameKey(if (split.name == null) "" else split.name)
        val country = if (split.code == null) "" else split.code.lowercase()
        val out = ArrayList<Array<String>>()
        if (want.isEmpty()) return out
        val score = HashMap<Array<String>, Int>()
        for (g in all) {
            val gs = LiveCountry.split(g[1])
            val gName = if (gs.name == null) g[1] else gs.name
            val bare = g[0].replace(COUNTRY_END, "")      // bbc1.uk: bbc1
            var s = max(likeness(want, LiveMerge.nameKey(gName)), likeness(want, LiveMerge.nameKey(bare.replace(ID_MARKS, " "))))
            if (s >= 25 && !country.isEmpty() && sameCountry(country, g[0], gs.code)) s += 15      // its own country's first
            if (s >= 25) {
                score[g] = s
                out.add(g)
            }
        }
        Collections.sort(out) { a, b -> score[b]!! - score[a]!! }
        return if (out.size > max) ArrayList(out.subList(0, max)) else out
    }

    /** Whether a guide channel (by its ID's ending, "cnn.us", or its name's tag) is of `country` (lowercase). */
    private fun sameCountry(country: String, id: String, nameCode: String?): Boolean {
        if (nameCode != null && nameCode.equals(country, ignoreCase = true)) return true
        val uk = if (country == "gb") "uk" else if (country == "uk") "gb" else country
        return id.endsWith(".$country") || id.endsWith(".$uk")
    }

    /** 0 to 100: how alike two names (as compared) are. */
    @JvmStatic
    fun likeness(a: String, b: String): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 100
        val wa = HashSet(listOf(*a.jsplit(" ")))
        val wb = HashSet(listOf(*b.jsplit(" ")))
        val both = HashSet(wa)
        both.retainAll(wb)
        val any = HashSet(wa)
        any.addAll(wb)
        val words = if (any.isEmpty()) 0 else 60 * both.size / any.size
        val starts = a.startsWith("$b ") || b.startsWith("$a ")
        return min(99, words + if (starts) 30 else 0)
    }

    /** Whether a channel should have a guide: not radio, adult channels or event slots, which never list one. */
    @JvmStatic
    fun expectsGuide(category: String?, name: String?): Boolean {
        if (category != null) {
            if (LiveOptions.looksAdult(category)) return false
            for (w in Xtream.fold(category).jsplit(" ")) if (w == "radio") return false
        }
        return name == null || !EVENT_SLOT.matcher(name).find()
    }
}
