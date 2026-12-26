package com.glasslauncher.tv.live

/** The films and series in an M3U playlist, which LiveM3u leaves out: an episode's name says its series and its number. Pure. */
internal object VodM3u {
    class Found {
        val films = ArrayList<VodEntry>()
        val series = ArrayList<VodEntry>()
        /** Each under its series' name, `VodEpisode.title` in `ext`'s place after the kind of file ("mkv|Its title"). */
        val episodes = ArrayList<VodEntry>()
    }

    fun read(lines: Sequence<String>): Found {
        val out = Found()
        val seen = HashSet<String>()
        var name = ""
        for (raw in lines) {
            val l = raw.trim()
            if (l.startsWith("#EXTINF")) {
                val comma = LiveM3u.commaAfterAttributes(l)
                name = if (comma < 0) "" else l.substring(comma + 1).trim()
            } else if (l.isNotEmpty() && !l.startsWith("#")) {
                if (name.isNotEmpty() && !LiveM3u.live(l)) {
                    val ext = l.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase().take(5)
                    val ep = VodIndex.split(name)
                    if (ep != null && ep.first.isNotEmpty()) {
                        val s = ep.first
                        val year = VodIndex.yearOf(s)
                        if (seen.add(VodIndex.key(s) + year)) out.series += VodEntry(VodIndex.key(s) + year, 0, year, "", 0, 0, s)
                        out.episodes += VodEntry(l, 0, year, ext + "|" + ep.third.replace('\t', ' '), ep.second.first, ep.second.second, s)
                    } else if (!l.lowercase().contains("/series/")) {
                        out.films += VodEntry(l, 0, VodIndex.yearOf(name), ext, 0, 0, name)
                    }
                }
                name = ""
            }
        }
        return out
    }

    /** A series' episodes, from the index's lines of them. */
    fun episodes(lines: Sequence<String>, series: VodEntry): List<VodEpisode> {
        val start = "0\t" + VodIndex.key(series.name) + "\t" + series.year + "\t"
        return lines.filter { it.startsWith(start) }.mapNotNull { VodEntry.of(it) }
            .map { VodEpisode(it.ref, it.season, it.episode, it.ext.substringBefore('|'), it.ext.substringAfter('|', "")) }
            .distinctBy { it.season to it.number }.sortedWith(compareBy({ it.season }, { it.number })).toList()
    }
}
