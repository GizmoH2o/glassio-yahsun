package com.glasslauncher.tv.live

import java.util.Collections

/** What Home's search lists from the guide and the recordings. Pure. */
internal object LiveSearchRules {
    /** `kept` (a favorite, one watched) as the list has it now, its number and name today's; itself when it's gone. Pure. */
    fun listed(kept: Xtream.Channel, now: Xtream.Lineup?): Xtream.Channel = now?.find(kept.id) ?: kept

    private val YEAR_AT_END = Regex("\\((19|20)\\d{2}\\)\\s*$")
    private val EPISODE_AT_END = Regex("\\s+s\\d+\\s*e\\d+$")

    /**
     * The shows not over yet: what's on first, on `mine` (the guide channels of your favorites and recent ones) first
     * within that, then the soonest; one show on many channels at the same time once.
     */
    @JvmStatic
    fun shows(found: List<XmltvStore.Found>, mine: Set<String>, now: Long, max: Int): MutableList<XmltvStore.Found> {
        val list = ArrayList<XmltvStore.Found>()
        for (f in found) if (f.end > now) list.add(f)
        Collections.sort(list) { a, b ->
            val onA = a.start <= now
            val onB = b.start <= now
            if (onA != onB) return@sort if (onA) -1 else 1
            val mineA = mine.contains(a.epg)
            val mineB = mine.contains(b.epg)
            if (mineA != mineB) return@sort if (mineA) -1 else 1
            if (onA) 0 else java.lang.Long.compare(a.start, b.start)
        }
        val seen = HashSet<String>()
        val out = ArrayList<XmltvStore.Found>()
        for (f in list) {
            if (out.size >= max) break
            if (seen.add(plain(f.title!!) + "|" + f.start)) out.add(f)
        }
        return out
    }

    /** A title as the guide's key has it: folded, its marks aside. */
    fun plain(title: String): String = Xtream.fold(title.replace("[New]", "").replace("[Live]", "")).jtrim()

    /** Whether a guide's or recording's `title` is the title called `name`, marks, year and episode numbers aside. */
    @JvmStatic
    fun sameShow(title: String?, name: String): Boolean {
        val want = bare(name)
        return !want.isEmpty() && want == bare(title!!)
    }

    /** The title itself, marks aside: not an episode of another show that shares its name ("The Assassin - S02E05", a T J Hooker). */
    fun sameTitle(title: String?, name: String): Boolean = plain(name).let { it.isNotEmpty() && it == plain(title!!) }

    /** A title without its marks, year and episode numbers, folded. */
    fun bare(title: String): String {
        // The year before folding, which takes its brackets: a name that ends in a number (Blade Runner 2049) keeps it.
        return plain(title.replace(YEAR_AT_END, "")).replace(EPISODE_AT_END, "").jtrim()
    }

    /** Whether `title` has all the words of `words`, in any order, whatever the case and accents. */
    @JvmStatic
    fun matches(title: String?, words: String?): Boolean {
        val parts = Xtream.fold(words).jtrim().jsplit("\\s+")
        if (parts.size == 0 || parts[0].isEmpty()) return false
        val folded = Xtream.fold(title)
        for (p in parts) if (!folded.contains(p)) return false
        return true
    }
}
