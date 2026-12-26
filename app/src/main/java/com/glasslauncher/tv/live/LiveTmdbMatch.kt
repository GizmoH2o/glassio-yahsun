package com.glasslauncher.tv.live

import java.util.regex.Pattern

/**
 * Whether TMDB's entry of the same name is the programme on the guide: BBC's "Breakfast" isn't the horror series called
 * that. The same name isn't enough for a little-known entry, and nothing is better than the wrong facts. Pure.
 */
internal object LiveTmdbMatch {
    /** Enough people rated it: a programme on TV with its name is most likely this one. */
    private const val WELL_KNOWN = 50
    private val SEASON = Pattern.compile("(?i)(?<![a-z0-9])S(\\d{1,2})\\s*[·.\\-]?\\s*E\\d")
    private val COMMON: Set<String> = HashSet(listOf("about", "after", "their", "there", "these", "those",
        "which", "while", "where", "would", "could", "other", "with", "from", "that", "when", "into"))

    /** The same name but for how it's written: guides leave out the colon of "Pacific Rim: Uprising", and write "and" for "&". */
    @JvmStatic
    fun same(a: String?, b: String?): Boolean {
        val x = bare(a)
        return x.isNotEmpty() && x == bare(b)
    }

    private fun bare(s: String?): String = (s ?: "").lowercase().replace("&", " and ").filter { it.isLetterOrDigit() }

    /** Well known, or it says what the guide says: two words in common besides the title's. */
    @JvmStatic
    fun plausible(title: String?, votes: Int, overview: String?, about: String?): Boolean {
        if (votes >= WELL_KNOWN) return true
        val theirs = words(overview)
        theirs.removeAll(words(title))
        val ours = words(about)
        ours.retainAll(theirs)
        return ours.size >= 2
    }

    /** A film longer than the time it's on for isn't this programme (its length unknown: it may be). */
    @JvmStatic
    fun fitsSlot(runtimeMinutes: Int, slotMinutes: Long): Boolean =
        runtimeMinutes <= 0 || slotMinutes <= 0 || runtimeMinutes <= slotMinutes * 1.1

    /** A programme in a numbered season isn't a film, nor a series with fewer seasons (one more may have just begun). */
    @JvmStatic
    fun fitsSeason(tv: Boolean, guideSeason: Int, seasons: Int): Boolean {
        if (guideSeason <= 0) return true
        return tv && (seasons <= 0 || guideSeason <= seasons + 1)
    }

    /** The season the guide gives ("S07 E75 …"), 0: none. */
    @JvmStatic
    fun seasonIn(text: String?): Int {
        if (text == null) return 0
        val m = SEASON.matcher(text)
        return if (m.find()) Integer.parseInt(m.group(1)!!) else 0
    }

    private fun words(text: String?): MutableSet<String> {
        val out = HashSet<String>()
        if (text == null) return out
        for (w in text.lowercase().jsplit("[^\\p{L}\\p{N}]+")) {
            if (w.length >= 5 && !COMMON.contains(w)) out.add(w)
        }
        return out
    }
}
