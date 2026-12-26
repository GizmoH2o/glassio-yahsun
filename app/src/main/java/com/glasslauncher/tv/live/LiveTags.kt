package com.glasslauncher.tv.live

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.util.Arrays
import java.util.Collections
import java.util.Locale
import java.util.regex.Pattern

/**
 * The tags the guide doesn't give, or gives wrongly, worked out as it's read: an episode seen before is a REPEAT (and not
 * NEW), a match shown again that day isn't LIVE, a season's first is a PREMIERE. Each is a bit beside the listing, so the
 * settings say what shows without reading the guide again. Only on firm evidence: no tag beats a wrong one.
 */
internal object LiveTags {
    /** REPEAT by the guide itself; premiere and finale by its description; seen before; its LIVE is a rerun's; the first episode. */
    const val REPEAT = 1
    const val PREMIERE = 2
    const val FINALE = 4
    const val SEEN = 8
    const val RERUN = 32
    const val FIRST = 64

    const val LATER = 12 * 3600_000L
    /** Marked NEW, on another channel: only this long after the first (stations show a day's new episode at their own hours). */
    private const val NEW_LATER = 36 * 3600_000L
    private const val DAY = 24 * 3600_000L
    private const val HALF_HOUR = 30 * 60_000L
    /** Episodes seen are kept this long; only those about to be shown are (the guide moves the rest). */
    private const val KEEP = 60 * DAY
    private const val AHEAD = DAY

    // MARK: - Reading a listing. Pure

    /** Season * 10000 + episode at `i` of `s` ("S28 E04", "S1E2"), 0 when there's none there. */
    @JvmStatic
    fun numbersAt(s: String, i: Int): Int {
        val n = s.length
        if (i >= n || (s[i].code or 32) != 's'.code) return 0
        var season = 0
        var episode = 0
        var j = i + 1
        var d = 0
        while (j < n && d < 2 && digit(s, j)) {
            season = season * 10 + (s[j] - '0')
            j++
            d++
        }
        if (d == 0) return 0
        if (j < n && s[j] == ' ') j++
        if (j >= n || (s[j].code or 32) != 'e'.code) return 0
        j++
        d = 0
        while (j < n && d < 4 && digit(s, j)) {
            episode = episode * 10 + (s[j] - '0')
            j++
            d++
        }
        return if (d == 0 || j < n && digit(s, j) || episode == 0) 0 else season * 10_000 + episode
    }

    private fun digit(s: String, i: Int): Boolean {
        return s[i] >= '0' && s[i] <= '9'
    }

    /** Whether the title itself ends with its numbers ("Angel Face - S07E17"): how a looping channel's guide is made. */
    @JvmStatic
    fun numbered(title: String): Boolean {
        val at = title.lastIndexOf(" - ")
        return at > 0 && numbersAt(title, at + 3) != 0
    }

    private val NUMBERS = Pattern.compile("^s\\d+ ?e\\d+ ?")

    /** The episode a description starts with, its numbers and its own title; null without both. */
    @JvmStatic
    fun episode(about: String?): String? {
        if (about == null || about.length < 6 || numbersAt(about, 0) == 0) return null
        val nl = about.indexOf('\n')
        if (nl < 5 || nl > 120) return null
        val line = Xtream.fold(about.substring(0, nl))
        val e = line.indexOf('e')
        // After the numbers there's a title, and not just "Episode 6" over again.
        val rest = NUMBERS.matcher(line).replaceFirst("")
        return if (rest.isEmpty() || e < 0) null else line
    }

    /** An episode line (episode()) without its numbers. */
    @JvmStatic
    fun withoutNumbers(line: String): String = NUMBERS.matcher(line).replaceFirst("")

    /**
     * What tells an episode from the others: its numbers and name, else its numbers with the whole description ("S20 E18
     * This week…": the same words with the same numbers are the same episode; the numbers alone may not be). Null: nothing.
     */
    @JvmStatic
    fun identity(about: String?): String? {
        episode(about)?.let { return it }
        if (about == null) return null
        val n = numbersAt(about, 0)
        if (n == 0) return null
        val words = withoutNumbers(Xtream.fold(about))
        return if (words.length < 12) null else "n$n#${hash(words)}"
    }

    /** The country a guide channel is of, by its id ("Dave.uk"), "" when it doesn't say. */
    @JvmStatic
    fun country(epg: String): String {
        val dot = epg.lastIndexOf('.')
        return if (dot > 0 && dot == epg.length - 3 && Character.isLetter(epg[dot + 1])) epg.substring(dot + 1) else ""
    }

    @JvmStatic
    fun seenKey(show: String?, country: String?, episode: String?): Long {
        return hash("$show|$country|$episode")
    }

    /** A text as one number (FNV-1a). */
    @JvmStatic
    fun hash(s: String): Long {
        var h = 0xcbf29ce484222325uL.toLong()
        for (i in 0 until s.length) {
            h = h xor s[i].code.toLong()
            h *= 0x100000001b3L
        }
        return h
    }

    private val STARTS = Pattern.compile("(?i)(^|[\\n.!] *|^s\\d+ ?e\\d+ )(season|series) premiere\\b")
    private val ENDS = Pattern.compile("(?i)(^|[\\n.!] *|^s\\d+ ?e\\d+ )(season|series) finale\\b")
    private val OVER = Pattern.compile("(?i)\\b(highlights?|replays?|rerun|rewind|best of|flashback|encore|match review|classic (match|matches|games?))\\b")
    private val GOES_ON = Pattern.compile("(?i)\\b(tennis|davis|atp|wta|snooker|darts|golf|mlb|baseball|softball)\\b")

    /** What the description says it is. */
    @JvmStatic
    fun said(about: String?): Int {
        if (about == null || about.length < 14) return 0
        // A word's search is cheaper than the pattern's: most have neither.
        val p = about.contains("remiere")
        val f = about.contains("inale")
        return (if (p && STARTS.matcher(about).find()) PREMIERE else 0) or (if (f && ENDS.matcher(about).find()) FINALE else 0)
    }

    /** Whether a title is of something over (its LIVE mark is the match's, not its own). */
    @JvmStatic
    fun over(title: String?): Boolean {
        return title != null && OVER.matcher(title).find()
    }

    // MARK: - The guide as it's read

    /** What's kept of the listings that can be told apart by episode, and the live matches. Memory for ~150,000. */
    class Reader {
        private var row = LongArray(4096)
        private var start = LongArray(4096)
        private var key = LongArray(4096)
        private var channel = IntArray(4096)
        private var mark = ByteArray(4096)
        private var n = 0
        private val channels: MutableMap<String, Int> = HashMap()
        /** By channel: listings, titles with numbers in, the same show as the one before, an episode again within two days, songs. */
        private val counts: MutableList<IntArray> = ArrayList()
        private val last: MutableList<String> = ArrayList()
        private val names: MutableList<String> = ArrayList()
        /** Live listings of a match by country and title: {start, stop}. */
        private val live: MutableMap<String, MutableList<LongArray>> = HashMap()
        private val said: MutableMap<Long, IntArray> = HashMap()
        /** Live listings of a title with a dash in it (a song's, on a music channel): row to channel. */
        private val songs: MutableMap<Long, Int> = HashMap()
        /** Given NEW or LIVE from another channel's listing. */
        private val gainedNew: MutableSet<Long> = HashSet()
        private val gainedLive: MutableSet<Long> = HashSet()

        fun gained(rowId: Long, isLive: Boolean) {
            (if (isLive) gainedLive else gainedNew).add(rowId)
        }

        /** A listing of `show` (folded, its marks out). */
        fun add(rowId: Long, epg: String, from: Long, to: Long, title: String, show: String, about: String?, fresh: Boolean, isLive: Boolean) {
            var ch = channels[epg]
            if (ch == null) {
                ch = counts.size
                channels[epg] = ch
                counts.add(IntArray(5))
                last.add("")
                names.add(epg)
            }
            val c = counts[ch]
            c[0]++
            if (numbered(title)) c[1]++
            val song = title.indexOf('–') > 0
            if (song) c[4]++
            if (song && isLive) songs[rowId] = ch
            if (show == last[ch]) c[2]++
            last[ch] = show
            val s = said(about)
            if (s != 0) said[rowId] = intArrayOf(s, ch)
            if (isLive && !song && !country(epg).isEmpty() && !GOES_ON.matcher(show).find() && isMatch(title, from)) {
                val at = country(epg) + "|" + show
                var l = live[at]
                if (l == null) {
                    l = ArrayList(2)
                    live[at] = l
                }
                l.add(longArrayOf(from, to))
            }
            val named = episode(about) != null
            val ep = identity(about) ?: return
            if (n == row.size) grow()
            row[n] = rowId
            start[n] = from
            key[n] = seenKey(show, country(epg), ep)
            channel[n] = ch
            val numbers = numbersAt(about!!, 0)
            mark[n++] = ((if (fresh) 1 else 0) or (if (isLive) 2 else 0) or (if (numbers % 10_000 == 1) 4 else 0) or
                (if (named) 0 else 8)).toByte()
        }

        private fun grow() {
            val to = row.size * 2
            row = Arrays.copyOf(row, to)
            start = Arrays.copyOf(start, to)
            key = Arrays.copyOf(key, to)
            channel = Arrays.copyOf(channel, to)
            mark = Arrays.copyOf(mark, to)
        }

        /** Whether that channel loops (a 24/7 one): a tag on nearly all it shows says nothing. */
        private fun loops(ch: Int): Boolean {
            val c = counts[ch]
            return c[0] < 4 || c[1] * 2 > c[0] || c[2] * 100 > c[0] * 85 || c[3] * 100 > c[0] * 40
        }

        /** The bits of each listing that has any (row id to bits); `seen` is when each episode was first on before this guide. */
        fun bits(seen: Seen?, now: Long): MutableMap<Long, Int> {
            val out = HashMap<Long, Int>()
            val order = Array(n) { it }
            Arrays.sort(order) { a, b -> if (key[a] != key[b]) java.lang.Long.compare(key[a], key[b]) else java.lang.Long.compare(start[a], start[b]) }
            // First, which channels loop: the same episode again within two days, over and over.
            var a = 0
            while (a < n) {
                val z = group(order, a)
                for (i in a until z) {
                    var j = i - 1
                    while (j >= a) {
                        if (start[order[i]] - start[order[j]] > 2 * DAY) break
                        if (channel[order[i]] != channel[order[j]]) {
                            j--
                            continue
                        }
                        counts[channel[order[i]]][3]++
                        break
                    }
                }
                a = z
            }
            a = 0
            while (a < n) {
                val z = group(order, a)
                if (!unsure(order, a, z)) {
                    var first = Long.MAX_VALUE
                    for (i in a until z) if (!loops(channel[order[i]])) first = Math.min(first, start[order[i]])
                    val before = seen?.first(key[order[a]]) ?: 0L
                    if (before > 0 && before > now - KEEP) first = Math.min(first, before)
                    val own = HashMap<Int, Long>()       // by channel, its first showing of it
                    for (i in a until z) own.putIfAbsent(channel[order[i]], start[order[i]])
                    for (i in a until z) {
                        val at = order[i]
                        if (loops(channel[at])) continue
                        var b = 0
                        val isNew = (mark[at].toInt() and 1) != 0 || gainedNew.contains(row[at])
                        val isLive = (mark[at].toInt() and 2) != 0 || gainedLive.contains(row[at])
                        val later = if (isNew) start[at] - own[channel[at]]!! > LATER || start[at] - first > NEW_LATER else start[at] - first > LATER
                        if (later && !isLive) b = SEEN
                        else if ((mark[at].toInt() and 4) != 0) b = FIRST
                        if (b != 0) out[row[at]] = b
                        if (seen != null && start[at] == first && first <= now + AHEAD && first != before) seen.add(key[at], first, name(channel[at]))
                    }
                }
                a = z
            }
            for ((key1, value) in said) if (!loops(value[1])) out.merge(key1, value[0]) { x, y -> x or y }
            for ((key1, value) in songs) {       // "(Live)" in a song's name, on a music channel
                val c = counts[value]
                if (c[4] * 10 > c[0] * 7) out.merge(key1, RERUN) { x, y -> x or y }
            }
            return out
        }

        private fun group(order: Array<Int>, a: Int): Int {
            var z = a + 1
            while (z < n && key[order[z]] == key[order[a]]) z++
            return z
        }

        /** The numbers don't tell its days apart: the same on one channel at the same hour day after day, or NEW again and again. */
        private fun unsure(order: Array<Int>, a: Int, z: Int): Boolean {
            // Told by its numbers and description only: a daily show's can stand still, so less is enough to doubt it.
            val named = (mark[order[a]].toInt() and 8) == 0
            if (z - a < (if (named) 3 else 2)) return false
            val fresh = HashSet<Long>()
            val hours = HashMap<Long, Int>()
            for (i in a until z) {
                val at = order[i]
                if ((mark[at].toInt() and 1) != 0) fresh.add((start[at] - start[order[a]] + LATER) / DAY)
                val slot = channel[at] * 100L + (start[at] % DAY) / HALF_HOUR
                if (hours.merge(slot, 1) { x, y -> x + y }!! >= (if (named) 4 else 3)) return true
            }
            return fresh.size >= (if (named) 3 else 2)
        }

        private fun name(ch: Int): String {
            return names[ch]
        }

        /** The live matches shown again later the same day in a country: {title, from, to, country} of each showing that isn't live. */
        fun reruns(): List<Array<Any>> {
            val out = ArrayList<Array<Any>>()
            for ((key1, l) in live) {
                if (l.size < 2) continue
                Collections.sort(l) { x, y -> java.lang.Long.compare(x[0], y[0]) }
                // The live showing, with those that go on from it: what starts an hour after they're all over is a rerun.
                var first = l[0][0]
                var until = l[0][1]
                for (x in l) {
                    if (x[0] - first > 16 * 3600_000L) {        // another day's
                        first = x[0]
                        until = x[1]
                    } else if (x[0] <= until + 3600_000L) {
                        until = Math.max(until, x[1])
                    } else if (x[0] - first > 3 * 3600_000L) {
                        out.add(arrayOf(key1.substring(3), x[0], x[0] + 15 * 60_000L, key1.substring(0, 2)))
                    }
                }
            }
            return out
        }
    }

    /** A match for sure: its two sides with a "v" between, or one of them a team known. */
    private fun isMatch(title: String, from: Long): Boolean {
        val g = LiveMatchGroup.of(title, from) ?: return false
        val t = " " + title.lowercase(Locale.ROOT) + " "
        for (v in arrayOf(" v ", " vs ", " vs. ", " x ", " @ ", " at ")) if (t.contains(v)) return true
        val bar = g.pair.indexOf('|')
        return LiveNames.known(g.pair.substring(0, bar)) != null || LiveNames.known(g.pair.substring(bar + 1)) != null
    }

    /** Into the guide being made; `listings` are its rows. */
    @JvmStatic
    fun write(c: Context, w: SQLiteDatabase, r: Reader, listings: GuideMarks, now: Long) {
        val began = System.currentTimeMillis()
        var seen: Seen? = null
        var repeats = 0
        var firsts = 0
        var reruns = 0
        try {
            seen = Seen.open(c, now)
            val bits = r.bits(seen, now)
            w.beginTransaction()
            try {
                w.compileStatement("UPDATE p SET rep = rep | ? WHERE rowid = ?").use { up ->
                    w.compileStatement("UPDATE p SET rep = rep | " + (RERUN or SEEN) + " WHERE rowid = ? AND epg LIKE ?").use { off ->
                        // In the table's order: anyhow, each would bring another page of it from the disk.
                        for (key1 in bits.keys.sorted()) {
                            val value = bits[key1]!!
                            up.bindLong(1, value.toLong())
                            up.bindLong(2, key1)
                            up.executeUpdateDelete()
                            if ((value and SEEN) != 0) repeats++
                            if ((value and (FIRST or PREMIERE or FINALE)) != 0) firsts++
                        }
                        for (x in r.reruns()) {
                            for (row in listings.between(GuideMarks.title(x[0] as String), x[1] as Long, x[2] as Long)) {
                                off.bindLong(1, row)
                                off.bindString(2, "%." + x[3])
                                reruns += off.executeUpdateDelete()
                            }
                        }
                        w.setTransactionSuccessful()
                    }
                }
            } finally {
                w.endTransaction()
            }
            seen.save()
        } catch (e: RuntimeException) {
            AppLog.w("guide: tags not worked out: " + e.message)
        } finally {
            seen?.close()
        }
        AppLog.w("guide: tags: " + repeats + " seen before, " + firsts + " firsts and lasts, " + reruns + " reruns, in " +
                (System.currentTimeMillis() - began) / 1000 + " s")
    }

    // MARK: - The episodes seen

    /** When each episode was first on, the last two months. */
    class Seen {
        private var db: SQLiteDatabase? = null
        private var keys = LongArray(0)
        private var at = LongArray(0)
        private val added: MutableList<Array<Any?>> = ArrayList()

        fun first(key: Long): Long {
            val i = Arrays.binarySearch(keys, key)
            return if (i < 0) 0 else at[i]
        }

        fun add(key: Long, `when`: Long, epg: String?) {
            added.add(arrayOf(key, `when`, epg))
        }

        fun save() {
            val db = db ?: return
            db.beginTransaction()
            try {
                val v = ContentValues()
                for (a in added) {
                    v.put("h", a[0] as Long?)
                    v.put("at", a[1] as Long?)
                    v.put("epg", a[2] as String?)
                    db.insertWithOnConflict("s", null, v, SQLiteDatabase.CONFLICT_REPLACE)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

        fun close() {
            db?.close()
        }

        companion object {
            @JvmStatic
            fun open(c: Context, now: Long): Seen {
                val s = Seen()
                val db = c.openOrCreateDatabase("live-seen.db", Context.MODE_PRIVATE, null)
                s.db = db
                db.execSQL("CREATE TABLE IF NOT EXISTS s (h INTEGER PRIMARY KEY, at INTEGER, epg TEXT)")
                db.delete("s", "at < ?", arrayOf((now - KEEP).toString()))
                db.rawQuery("SELECT h, at FROM s ORDER BY h", null).use { q ->
                    s.keys = LongArray(q.count)
                    s.at = LongArray(s.keys.size)
                    var i = 0
                    while (q.moveToNext() && i < s.keys.size) {
                        s.keys[i] = q.getLong(0)
                        s.at[i] = q.getLong(1)
                        i++
                    }
                }
                return s
            }

            /** One made of `keys` (sorted) for the tests. */
            @JvmStatic
            fun of(keys: LongArray, at: LongArray): Seen {
                val s = Seen()
                s.keys = keys
                s.at = at
                return s
            }
        }
    }

    /** When `p` of guide channel `epg` was first on, as the guide's had it ({when, guide channel}); null: not known. Background thread. */
    @JvmStatic
    fun firstOn(c: Context, epg: String?, p: Xtream.Program?): Array<Any?>? {
        if (epg == null || epg.isEmpty() || p == null) return null
        val ep = identity(p.about)
        if (ep == null || !c.getDatabasePath("live-seen.db").exists()) return null
        val key = seenKey(Xtream.fold(p.title), country(epg.lowercase(Locale.ROOT)), ep)
        try {
            SQLiteDatabase.openDatabase(c.getDatabasePath("live-seen.db").path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
                d.rawQuery("SELECT at, epg FROM s WHERE h = ?", arrayOf(key.toString())).use { q ->
                    return if (q.moveToFirst()) arrayOf(q.getLong(0) + LiveOptions.guideShift(c), q.getString(1)) else null
                }
            }
        } catch (e: RuntimeException) {
            return null
        }
    }

    // MARK: - On a listing

    /** The bits onto a program already marked (Xtream.mark), as the settings say. */
    @JvmStatic
    fun apply(c: Context, p: Xtream.Program, bits: Int, epg: String?) {
        apply(p, bits, LiveOptions.workOutRepeats(c), LiveOptions.correctTags(c), LiveOptions.premieres(c))
        LiveFacts.use(c)
        p.land = LiveFacts.land(epg)
        LiveFacts.settle(p)
    }

    /** Pure. */
    @JvmStatic
    fun apply(p: Xtream.Program, bits: Int, repeats: Boolean, correct: Boolean, premieres: Boolean) {
        if (correct) {
            if (p.live && ((bits and RERUN) != 0 || over(p.title))) p.live = false
            if (p.fresh && (bits and SEEN) != 0 && !p.live) p.fresh = false
        }
        p.repeat = p.repeat or (!p.live && !p.fresh && ((bits and REPEAT) != 0 || repeats && (bits and SEEN) != 0))
        if (!premieres || p.repeat || (bits and SEEN) != 0) return
        p.premiere = (bits and PREMIERE) != 0 || (bits and FIRST) != 0 && p.fresh
        p.finale = !p.premiere && (bits and FINALE) != 0
    }

    const val LIVE_TAG = 1
    const val NEW_TAG = 2
    const val REPEAT_TAG = 3
    const val PREMIERE_TAG = 6
    const val FINALE_TAG = 7

    /** Which tag shows (0: none), with Guide tags at `which` (0: all, 1: live and new only, 2: none). Pure. */
    @JvmStatic
    fun tag(p: Xtream.Program, which: Int): Int {
        if (which == 2) return 0
        LiveFacts.settle(p)
        if (p.live) return LIVE_TAG
        if (p.doubt) return 0
        if (which == 0 && p.premiere) return PREMIERE_TAG
        if (which == 0 && p.finale) return FINALE_TAG
        if (p.fresh) return NEW_TAG
        return if (which == 0 && p.repeat) REPEAT_TAG else 0
    }

    @JvmStatic
    fun text(tag: Int): String? {
        return when (tag) {
            LIVE_TAG -> Ui.tr("AO VIVO", "LIVE")
            NEW_TAG -> Ui.tr("NOVO", "NEW")
            REPEAT_TAG -> Ui.tr("REPRISE", "REPEAT")
            PREMIERE_TAG -> Ui.tr("ESTREIA", "PREMIERE")
            FINALE_TAG -> Ui.tr("FINAL", "FINALE")
            else -> null
        }
    }
}
