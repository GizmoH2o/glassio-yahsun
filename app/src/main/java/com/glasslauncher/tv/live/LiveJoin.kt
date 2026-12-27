package com.glasslauncher.tv.live

/**
 * A provider's list in pieces ("MLB", "MLB (2)", "MLB Teams"; "Movies", "Movies (HEVC)") as one category, its pieces still
 * to be picked from over its channels. Only names that are the same but for a number, a quality or a known word at the end.
 * Pure.
 */
internal object LiveJoin {
    /** Some of a joined category's channels: `name` "" for the plain ones. */
    class Part(@JvmField val name: String, @JvmField val channels: List<Xtream.Channel>)

    class Joined(@JvmField val key: String, @JvmField val members: List<Xtream.Category>, @JvmField val parts: List<Part>) : Xtream.Category()

    /** A name's own part, what's a piece of ("Teams"), and which copy ("HEVC"; a number says nothing). */
    class Read(@JvmField val base: String, @JvmField val sub: String, @JvmField val quality: String)

    private val NUMBER = Regex("^(.*[\\p{L}\\p{N}+)])\\s*(?:\\(\\d{1,2}\\)|\\|\\s*\\d{1,2})$")
    private val QUALITY = Regex("^(.*[\\p{L}\\p{N}+)])\\s+(?:\\((HEVC|H\\.?265|SD|HD|FHD|UHD|4K|RAW|Low BW)\\)|(HEVC|H\\.?265|SD|HD|FHD|UHD|4K|RAW))$", RegexOption.IGNORE_CASE)
    private val SUB = Regex("^(.*[\\p{L}\\p{N}+)])\\s+(Teams|Replays|Matches|Games|Events|League Pass|Game Pass|Multi-Screen)$", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")
    /** Read once each: the list is put together again with every change. */
    private val reads = java.util.concurrent.ConcurrentHashMap<String, Read>()

    /** A name to compare ("Sky Sports" and "Sky Sports+" stay two). */
    private fun same(s: String): String = s.trim().replace(SPACES, " ").lowercase(java.util.Locale.ROOT)

    /** The names read, off the screen's thread. */
    fun warm(all: List<Xtream.Category>) {
        for (cg in all) cg.name?.let { read(it) }
    }

    fun read(name: String): Read = reads[name] ?: work(name).also {
        if (reads.size > 5000) reads.clear()
        reads[name] = it
    }

    private fun work(name: String): Read {
        var s = name.trim()
        var quality = ""
        while (true) {
            val n = NUMBER.matchEntire(s)
            if (n != null) {
                s = n.groupValues[1]
                continue
            }
            val q = QUALITY.matchEntire(s)
            if (q == null) break
            quality = q.groupValues[2] + q.groupValues[3]
            s = q.groupValues[1]
        }
        val m = SUB.matchEntire(s)
        return if (m == null) Read(s, "", quality) else Read(m.groupValues[1], m.groupValues[2], quality)
    }

    /** The keys a name could be joined under. */
    fun keysOf(name: String): List<String> = read(name).let { listOf(same(it.base), same((it.base + " " + it.sub).trim())) }

    private class Found(val cg: Xtream.Category, val read: Read) {
        val whole = if (read.sub.isEmpty()) read.base else read.base + " " + read.sub
    }

    /** Which of `names` go together: each one's key and the name they share; null for one that stands alone. */
    fun keys(names: List<String>): List<String?> {
        val reads = names.map { read(it) }
        val out = arrayOfNulls<String>(names.size)
        // By what they're all pieces of, when there's more than one piece; else by the name but for the number and quality.
        for ((base, at) in reads.indices.groupBy { same(reads[it].base) }) {
            if (at.map { same(reads[it].sub) }.distinct().size > 1) for (i in at) out[i] = base
            else if (at.size > 1) for (i in at) out[i] = same((reads[i].base + " " + reads[i].sub).trim())
        }
        return out.toList()
    }

    /** By key, the first of `all` (the provider's list, whole) that it could be: the id a joined one goes by, whatever is hidden. */
    fun ids(all: List<Xtream.Category>): Map<String, String> {
        val out = HashMap<String, String>()
        for (cg in all) {
            val id = cg.id ?: continue
            val r = read(cg.name ?: continue)
            out.putIfAbsent(same(r.base), id)
            out.putIfAbsent(same((r.base + " " + r.sub).trim()), id)
        }
        return out
    }

    /**
     * `all` with the ones that go together as one, where the first of them stood; `apart`: the keys of those to leave.
     * `ids`: ids().
     */
    fun join(all: List<Xtream.Category>, apart: Set<String>, can: (Xtream.Category) -> Boolean, ids: Map<String, String>): List<Xtream.Category> {
        val open = all.filter { can(it) && !it.name.isNullOrBlank() }
        val keys = keys(open.map { it.name!! })
        val groups = LinkedHashMap<String, MutableList<Xtream.Category>>()
        val keyOf = java.util.IdentityHashMap<Xtream.Category, String>()
        for (i in open.indices) {
            val key = keys[i] ?: continue
            if (apart.contains(key)) continue
            groups.getOrPut(key) { ArrayList() }.add(open[i])
            keyOf[open[i]] = key
        }
        val done = HashSet<String>()
        val out = ArrayList<Xtream.Category>(all.size)
        for (cg in all) {
            val key = keyOf[cg]
            if (key == null || groups[key]!!.size < 2) out.add(cg)
            else if (done.add(key)) out.add(one(key, groups[key]!!, ids[key] ?: groups[key]!![0].id!!))
        }
        return out
    }

    private fun one(key: String, members: List<Xtream.Category>, id: String): Joined {
        val found = members.map { Found(it, read(it.name!!)) }
        val many = found.map { same(it.read.sub) }.distinct().size > 1
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Xtream.Channel, Boolean>())
        val parts = LinkedHashMap<String, MutableList<Xtream.Channel>>()
        // (The plain ones first, then each piece as it comes.)
        for (f in found.sortedBy { if (it.read.sub.isEmpty() && it.read.quality.isEmpty()) 0 else 1 }) {
            val name = listOf(if (many) f.read.sub else "", f.read.quality).filter { it.isNotEmpty() }.joinToString(" ")
            val into = parts.getOrPut(name) { ArrayList() }
            for (ch in f.cg.channels) if (seen.add(ch)) into.add(ch)
        }
        val shown = parts.filter { it.value.isNotEmpty() }.map { Part(it.key, it.value) }
        val out = Joined(key, members, if (shown.size > 1) shown else emptyList())
        out.id = id
        out.name = if (many) found[0].read.base else found[0].whole
        for (p in shown) out.channels.addAll(p.channels)
        return out
    }
}
