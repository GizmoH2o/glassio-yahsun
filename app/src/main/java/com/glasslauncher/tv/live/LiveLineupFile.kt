package com.glasslauncher.tv.live

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.IdentityHashMap

/**
 * The saved list as it was last read and merged, kept in a file of its own beside it: Live TV's process starts afresh
 * each time it opens, and reading the list's JSON then merging its channels again took over a second for 12,000
 * channels. Kept for one key (Xtream.lineupKey: the list file, the merging, the language); any other key reads the
 * JSON again. Favorites aren't in it (they change often and cost nothing to add).
 */
internal object LiveLineupFile {
    /** The file's layout; another number, the file isn't read (made again from the JSON). */
    private const val VERSION = 2      // 2: a prepared list's countries, hidden channels and every channel

    @JvmStatic
    fun file(list: File): File = File(list.parentFile, "live-lineup.bin")

    /** Live TV's list as it last showed it (edits, groups, logos, Kids), beside the list: shown at once as it opens. */
    @JvmStatic
    fun preparedFile(list: File): File = File(list.parentFile, "live-prepared.bin")

    /** The list kept for `key`, or null (none, another key, unreadable). Background thread. */
    @JvmStatic
    fun read(f: File, key: String): Xtream.Lineup? {
        if (!f.exists()) return null
        return try {
            BufferedInputStream(FileInputStream(f), 1 shl 16).use { read(it, key) }
        } catch (e: IOException) {
            AppLog.w("live: merged list unreadable: " + e.message)
            null
        } catch (e: RuntimeException) {
            AppLog.w("live: merged list unreadable: " + e)
            null
        }
    }

    /** `l` kept for `key` (written beside, then put in its place). Background thread. */
    @JvmStatic
    fun write(f: File, key: String, l: Xtream.Lineup) {
        val tmp = File(f.path + "." + android.os.Process.myPid() + "." + Thread.currentThread().id + ".tmp")
        try {
            FileOutputStream(tmp).use { fo ->
                val out = BufferedOutputStream(fo, 1 shl 16)
                write(out, key, l)
                out.flush()
                fo.fd.sync()
            }
            if (!tmp.renameTo(f)) tmp.delete()
        } catch (e: IOException) {
            AppLog.w("live: merged list not kept: " + e.message)
            tmp.delete()
        }
    }

    /** `l` and its key, to `out`. Pure. */
    @JvmStatic
    @Throws(IOException::class)
    fun write(out: OutputStream, key: String, l: Xtream.Lineup) {
        val d = DataOutputStream(out)
        d.writeInt(VERSION)
        str(d, key)
        d.writeLong(l.at)
        d.writeInt(l.version)
        str(d, l.format)
        // Every channel once (a merged one's sources too), then the categories and byId by their place in that table.
        val index = IdentityHashMap<Xtream.Channel, Int>()
        val table = ArrayList<Xtream.Channel>()
        fun add(ch: Xtream.Channel) {
            if (index.containsKey(ch)) return
            index[ch] = table.size
            table.add(ch)
            ch.sources?.forEach { add(it) }
        }
        for (cg in l.categories) for (ch in cg.channels) add(ch)
        for (ch in l.byId.values) add(ch)
        l.everyone?.forEach { add(it) }
        d.writeInt(table.size)
        for (ch in table) {
            d.writeInt(ch.id)
            d.writeInt(ch.num)
            d.writeInt(ch.archive)
            str(d, ch.catchupMode)
            str(d, ch.catchupSource)
            str(d, ch.name)
            str(d, ch.logo)
            str(d, ch.epg)
            str(d, ch.category)
            str(d, ch.providerLogo)
            str(d, ch.key)
            d.writeInt(ch.quality)
            d.writeBoolean(ch.hevc)
            d.writeInt(ch.badge)
            str(d, ch.group)
            str(d, ch.url)
            d.writeBoolean(ch.smart)
        }
        for (ch in table) {
            val src = ch.sources
            if (src == null) d.writeInt(-1) else {
                d.writeInt(src.size)
                for (s in src) d.writeInt(index[s]!!)
            }
        }
        d.writeInt(l.categories.size)
        for (cg in l.categories) {
            str(d, cg.id)
            str(d, cg.name)
            d.writeInt(cg.channels.size)
            for (ch in cg.channels) d.writeInt(index[ch]!!)
        }
        d.writeInt(l.byId.size)
        for ((id, ch) in l.byId) {
            d.writeInt(id)
            d.writeInt(index[ch]!!)
        }
        val every = l.everyone
        if (every == null) d.writeInt(-1) else {
            d.writeInt(every.size)
            for (ch in every) d.writeInt(index[ch]!!)
        }
        d.writeInt(l.away.size)
        for (id in l.away) d.writeInt(id)
        val countries = l.countries
        if (countries == null) d.writeInt(-1) else {
            d.writeInt(countries.size)
            for ((k, v) in countries) { str(d, k); str(d, v) }
        }
        d.flush()
    }

    /** The list in `input`, when it was kept for `key`; else null. Pure. */
    @JvmStatic
    @Throws(IOException::class)
    fun read(input: InputStream, key: String): Xtream.Lineup? {
        val d = DataInputStream(input)
        if (d.readInt() != VERSION || str(d) != key) return null
        val l = Xtream.Lineup()
        l.at = d.readLong()
        l.version = d.readInt()
        l.format = str(d) ?: "ts"
        val n = d.readInt()
        val table = ArrayList<Xtream.Channel>(n)
        repeat(n) {
            val ch = Xtream.Channel()
            ch.id = d.readInt()
            ch.num = d.readInt()
            ch.archive = d.readInt()
            ch.catchupMode = str(d) ?: ""
            ch.catchupSource = str(d) ?: ""
            ch.name = str(d)
            ch.logo = str(d)
            ch.epg = str(d)
            ch.category = str(d)
            ch.providerLogo = str(d)
            ch.key = str(d) ?: ""
            ch.quality = d.readInt()
            ch.hevc = d.readBoolean()
            ch.badge = d.readInt()
            ch.group = str(d)
            ch.url = str(d) ?: ""
            ch.smart = d.readBoolean()
            table.add(ch)
        }
        for (ch in table) {
            val k = d.readInt()
            if (k >= 0) ch.sources = List(k) { table[d.readInt()] }
        }
        repeat(d.readInt()) {
            val cg = Xtream.Category()
            cg.id = str(d)
            cg.name = str(d)
            repeat(d.readInt()) { cg.channels.add(table[d.readInt()]) }
            l.categories.add(cg)
        }
        repeat(d.readInt()) {
            val id = d.readInt()
            l.byId[id] = table[d.readInt()]
        }
        val every = d.readInt()
        if (every >= 0) l.everyone = MutableList(every) { table[d.readInt()] }
        val away = d.readInt()
        if (away > 0) l.away = HashSet<Int>().also { set -> repeat(away) { set.add(d.readInt()) } }
        val countries = d.readInt()
        if (countries >= 0) l.countries = HashMap<String, String>().also { m -> repeat(countries) { m[str(d) ?: ""] = str(d) ?: "" } }
        return l
    }

    /**
     * What a list shows, as one number: its categories in order, and each one's channels with everything shown of them.
     * Two lists with the same print look the same. Pure.
     */
    @JvmStatic
    fun print(l: Xtream.Lineup): Long {
        var h = 1125899906842597L
        fun mix(v: Int) { h = 31 * h + v }
        fun mix(s: String?) { mix(s?.hashCode() ?: 0) }
        for (cg in l.categories) {
            mix(cg.id); mix(cg.name); mix(cg.channels.size)
            for (ch in cg.channels) {
                mix(ch.id); mix(ch.num); mix(ch.name); mix(ch.logo); mix(ch.epg); mix(ch.category); mix(ch.group)
                mix(ch.archive); mix(ch.url); mix(ch.quality); mix(ch.sources?.size ?: -1)     // not badge: read as it's drawn
                ch.sources?.forEach { mix(it.id) }
            }
        }
        mix(l.byId.size)
        mix(l.every().size)
        mix(l.away.size)
        mix(l.countries?.hashCode() ?: 0)
        mix(l.format)
        return h
    }

    private fun str(d: DataOutputStream, s: String?) {
        if (s == null) {
            d.writeInt(-1)
            return
        }
        val b = s.toByteArray(StandardCharsets.UTF_8)
        d.writeInt(b.size)
        d.write(b)
    }

    private fun str(d: DataInputStream): String? {
        val n = d.readInt()
        if (n < 0) return null
        if (n > 1 shl 20) throw IOException("a name of $n bytes")
        val b = ByteArray(n)
        d.readFully(b)
        return String(b, StandardCharsets.UTF_8)
    }
}
