package com.glasslauncher.tv.live

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream

/**
 * The full guide (XMLTV): the provider's whole guide file (xmltv.php, or a link typed in the settings), read as it
 * downloads (it can be hundreds of MB, never held in memory), keeping only the programs of this lineup's channels in
 * the days the settings keep, in a small SQLite database. A new one is built beside the one in use and replaces it
 * when done, so the guide works meanwhile. A provider's file holds little of the past, so what's over comes along from
 * the one before (CARRY_PAST). Live TV's guide reads it first, and Search looks for shows in it.
 */
internal object XmltvStore {
    private const val DB = "live-guide.db"
    private const val BUILDING = "live-guide-new.db"
    private const val HOUR = 3600_000L
    private const val DAY = 24 * HOUR
    private const val ABOUT_MAX = 320
    /**
     * The shows that are over from the guide before: on a channel the new file still has, up to where the new file
     * starts for it (it knows better from there), within that channel's days (temp.keep). `?`: now.
     */
    private const val CARRY_PAST = "INSERT INTO p (epg, start, stop, title, key, about, icon, age, sub, rep) " +
        "SELECT o.epg, o.start, o.stop, o.title, o.key, o.about, o.icon, o.age, o.sub, o.rep " +
        "FROM old.p o JOIN (SELECT epg, MIN(start) AS first FROM main.p GROUP BY epg) n ON n.epg = o.epg " +
        "JOIN temp.keep k ON k.epg = o.epg WHERE o.stop > k.since AND o.stop <= ? AND o.stop <= n.first"
    /** Room to leave on the TV when keeping them: past that, a guide update lets the past go. */
    private const val SPARE_BYTES = 500_000_000L
    /** The database's layout: 2 added the shows' pictures (an older one is fetched again). */
    /** The guide's layout: 3 added each programme's rating, 4 the channels' logos (an older guide is fetched again). */
    private const val VERSION = 7      // 5: sub-title and repeat kept apart; 6: NEW and LIVE carried between channels; 7: allnames

    private var db: SQLiteDatabase? = null
    /** The guide in use has the sub and rep columns (one from before VERSION 5 doesn't, until it's fetched again). */
    private var dbSub = false
    private var dbStamp: Long = 0
    @Volatile private var running = false
    @Volatile private var progress = ""

    // MARK: - Reading

    /** The database in use, opened read-only (again when a new one replaced it), or null (none yet). */
    private fun read(c: Context): SQLiteDatabase? {
        synchronized(this) {
            val f = c.getDatabasePath(DB)
            if (!f.exists()) {
                close()
                return null
            }
            val stamp = f.lastModified() * 31 + f.length()
            if (db == null || stamp != dbStamp) {
                close()
                try {
                    val opened = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY)
                    db = opened
                    dbStamp = stamp
                    opened.rawQuery("SELECT * FROM p LIMIT 0", null).use { q ->
                        dbSub = q.getColumnIndex("sub") >= 0
                    }
                } catch (e: RuntimeException) {
                    AppLog.w("guide: unreadable: " + e.message)
                    db = null
                }
            }
            return db
        }
    }

    /** The database let go of (it's about to move: another playlist). */
    @JvmStatic
    fun release() {
        close()
        if (!running) progress = ""        // the last playlist's failure isn't the next one's
    }

    private fun close() {
        synchronized(this) {
            if (db != null) db!!.close()
            db = null
            synchronized(ROWS) {
                for (d in idleRows) d.close()
                idleRows.clear()
                rowsGen++      // those lent out now are closed as they come back
            }
        }
    }

    /**
     * The guide's rows read through a connection of their own: a search, or counting the guide's channels, goes over
     * the whole guide (seconds, minutes on a busy TV), and every row waited for it on "…".
     */
    private val ROWS = Any()
    /**
     * A few connections, one per thread reading rows (Live TV's guide reads three channels at a time): with one shared
     * connection each row waited for the others' queries, a whole screen of rows filling one after another.
     */
    private val idleRows = ArrayList<SQLiteDatabase>()
    private var rowsSub = false
    private var rowsStamp: Long = 0
    /** Counts each time the connections are let go (a new guide, closing): one lent out under an older count is closed. */
    private var rowsGen = 0

    /** A connection for reading rows, and its count; null when there's no guide. Under ROWS. */
    private fun borrowRows(c: Context): Pair<SQLiteDatabase, Int>? {
        val f = c.getDatabasePath(DB)
        val stamp = if (f.exists()) f.lastModified() * 31 + f.length() else 0
        if (stamp != rowsStamp) {
            for (d in idleRows) d.close()
            idleRows.clear()
            rowsGen++
            rowsStamp = stamp
        }
        if (stamp == 0L) return null
        if (idleRows.isNotEmpty()) return idleRows.removeAt(idleRows.size - 1) to rowsGen
        val opened = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY)
        opened.rawQuery("SELECT * FROM p LIMIT 0", null).use { q ->
            rowsSub = q.getColumnIndex("sub") >= 0
        }
        return opened to rowsGen
    }

    /** The connection back: kept for the next row (a few at most), or closed when the guide changed meanwhile. */
    private fun giveBackRows(d: SQLiteDatabase, gen: Int) {
        synchronized(ROWS) {
            if (gen == rowsGen && idleRows.size < 4) idleRows.add(d) else d.close()
        }
    }

    /**
     * The programs of guide channel `epg` (a channel's epg_channel_id) between `from` and `to`, in order; null when
     * there's no full guide, empty when it has nothing for that channel.
     */
    @JvmStatic
    fun programs(c: Context, epg: String?, from: Long, to: Long): MutableList<Xtream.Program>? {
        if (epg == null || epg.isEmpty()) return null
        val lent: Pair<SQLiteDatabase, Int>
        val sub: Boolean
        synchronized(ROWS) {
            try {
                lent = borrowRows(c) ?: return null
            } catch (e: RuntimeException) {
                AppLog.w("guide: rows unreadable: " + e.message)
                return null
            }
            sub = rowsSub
        }
        val d = lent.first
        try {
            val out: MutableList<Xtream.Program> = ArrayList()
            val shift = LiveOptions.guideShift(c)
            val repeats = LiveOptions.workOutRepeats(c)
            val correct = LiveOptions.correctTags(c)
            val premieres = LiveOptions.premieres(c)
            try {
                d.rawQuery("SELECT start, stop, title, about, icon, age" + (if (sub) ", sub, rep" else "") +
                    " FROM p WHERE epg = ? AND stop > ? AND start < ? ORDER BY start",
                    arrayOf(epg.lowercase(Locale.ROOT), (from - shift).toString(), (to - shift).toString())).use { q ->
                    while (q.moveToNext()) {
                        val p = Xtream.Program()
                        p.start = q.getLong(0) + shift
                        p.end = q.getLong(1) + shift
                        p.title = q.getString(2)
                        p.about = q.getString(3)
                        p.icon = if (q.isNull(4)) "" else q.getString(4)
                        p.age = if (q.isNull(5)) -1 else q.getInt(5)
                        var bits = 0
                        if (sub) {
                            p.sub = if (q.isNull(6)) "" else q.getString(6)
                            bits = q.getInt(7)
                        }
                        Xtream.mark(p)
                        LiveTags.apply(p, bits, repeats, correct, premieres)
                        if (!out.isEmpty() && p.start < out[out.size - 1].end) continue   // two sources at the same time
                        out.add(p)
                    }
                }
            } catch (e: RuntimeException) {
                AppLog.w("guide: " + epg + " couldn't be read: " + e.message)
                return null
            }
            return out
        } finally {
            giveBackRows(d, lent.second)
        }
    }

    /**
     * The age a rating means (US TV and films, UK, Germany's FSK, and a plain number: "16", "16+", "FSK 16"), -1 when
     * it says none.
     */
    @JvmStatic
    fun ageOf(rating: String?): Int {
        if (rating == null) return -1
        val r = rating.jtrim().uppercase(Locale.ROOT).replace("_", "-")
        when (r) {
            "TV-Y", "TV-G", "G", "U", "UC", "E", "ALL" -> return 0
            "TV-Y7", "TV-Y7-FV" -> return 7
            "TV-PG", "PG" -> return 10
            "PG-13" -> return 13
            "TV-14" -> return 14
            "TV-MA", "R" -> return 17
            "NC-17", "R18", "X", "XXX", "ADULT", "ADULTS" -> return 18
            "12A" -> return 12
            "M" -> return 15        // Australia's (15 and over)
            else -> {}
        }
        val m = Pattern.compile("(\\d{1,2})").matcher(r)
        if (m.find()) {
            val n = Integer.parseInt(m.group(1)!!)
            return if (n <= 21) n else -1
        }
        return -1
    }

    private var logos: MutableMap<String, String>? = null
    private var logosStamp: Long = -1

    /** The guide's logos by channel (epg, lowercase), read once per guide. */
    @JvmStatic
    fun logos(c: Context): MutableMap<String, String> {
        synchronized(this) {
            val d = read(c) ?: return HashMap()
            if (logos != null && logosStamp == dbStamp) return logos!!
            val out: MutableMap<String, String> = HashMap()
            try {
                d.rawQuery("SELECT epg, icon FROM ch", null).use { q ->
                    while (q.moveToNext()) out[q.getString(0)] = q.getString(1)
                }
            } catch (ignored: RuntimeException) {        // a guide from before logos
            }
            logos = out
            logosStamp = dbStamp
            return out
        }
    }

    /** A show found by search: its title and when it starts. */
    class Found {
        @JvmField var title: String? = null
        @JvmField var icon: String? = null
        @JvmField var epg: String? = null
        /** The episode line (the guide's sub-title), when findAll's guide has it. */
        @JvmField var sub = ""
        /** The description: many guides start it with the episode's number. */
        @JvmField var about = ""
        /** The title folded (what the search compares); only findAny fills it. */
        @JvmField var key = ""
        @JvmField var start: Long = 0
        @JvmField var end: Long = 0
        /** What LiveTags made of it. */
        @JvmField var tags = 0
    }

    /**
     * Every airing between `from` and `to` whose title has all the words of any one of `phrases` (already folded), in
     * one pass over the guide instead of one per phrase; each with its folded title (`key`) so the caller can tell which
     * phrase it matched. At most `limit`, by start. Background thread.
     */
    @JvmStatic
    fun findAny(c: Context, phrases: List<Array<String>>, from: Long, to: Long, limit: Int): MutableList<Found> {
        val out: MutableList<Found> = ArrayList()
        if (phrases.isEmpty()) return out
        val shift = LiveOptions.guideShift(c)
        val where = StringBuilder("stop > ? AND start < ? AND (")
        val args: MutableList<String> = ArrayList()
        args.add((from - shift).toString())
        args.add((to - shift).toString())
        for (i in phrases.indices) {
            where.append(if (i == 0) "(" else " OR (")
            val words = phrases[i]
            for (j in words.indices) {
                // instr, not LIKE: the words and the keys are folded already, and it's much quicker over a whole guide.
                where.append(if (j == 0) "instr(key, ?) > 0" else " AND instr(key, ?) > 0")
                args.add(words[j])
            }
            where.append(')')
        }
        where.append(')')
        synchronized(this) {
            val d = read(c) ?: return out
            try {
                d.rawQuery("SELECT epg, title, start, stop, icon, key" + (if (dbSub) ", rep, sub" else "") + " FROM p WHERE " + where + " ORDER BY start LIMIT " + limit,
                    args.toTypedArray()).use { q ->
                    while (q.moveToNext()) {
                        val f = Found()
                        f.epg = q.getString(0)
                        f.title = q.getString(1)
                        f.start = q.getLong(2) + shift
                        f.end = q.getLong(3) + shift
                        f.icon = if (q.isNull(4)) "" else q.getString(4)
                        f.key = if (q.isNull(5)) "" else q.getString(5)
                        if (dbSub) f.tags = q.getInt(6)
                        if (dbSub) f.sub = if (q.isNull(7)) "" else q.getString(7)
                        out.add(f)
                    }
                }
            } catch (ignored: RuntimeException) {
            }
        }
        return out
    }

    /**
     * Every airing of a show whose title has every word (already folded) between `from` and `to`, on any guide channel
     * (each with its `epg`, lowercase): at most `limit`, by start. Background thread.
     */
    @JvmStatic
    fun findAll(c: Context, words: Array<String>, from: Long, to: Long, limit: Int): MutableList<Found> {
        val out: MutableList<Found> = ArrayList()
        if (words.size == 0) return out
        val shift = LiveOptions.guideShift(c)
        val where = StringBuilder("stop > ? AND start < ?")
        val args: MutableList<String> = ArrayList()
        args.add((from - shift).toString())
        args.add((to - shift).toString())
        for (w in words) {
            where.append(" AND key LIKE ?")
            args.add("%" + w.replace("%", "").replace("_", "") + "%")
        }
        synchronized(this) {
            val d = read(c) ?: return out
            try {
                d.rawQuery("SELECT epg, title, start, stop, icon, about" + (if (dbSub) ", sub, rep" else "") + " FROM p WHERE " + where + " ORDER BY start LIMIT " + limit,
                    args.toTypedArray()).use { q ->
                    while (q.moveToNext()) {
                        val f = Found()
                        f.epg = q.getString(0)
                        f.title = q.getString(1)
                        f.start = q.getLong(2) + shift
                        f.end = q.getLong(3) + shift
                        f.icon = if (q.isNull(4)) "" else q.getString(4)
                        f.about = if (q.isNull(5)) "" else q.getString(5)
                        if (dbSub && !q.isNull(6)) f.sub = q.getString(6)
                        if (dbSub) f.tags = q.getInt(7)
                        out.add(f)
                    }
                }
            } catch (ignored: RuntimeException) {
            }
        }
        return out
    }

    /**
     * The guide channels airing a show whose title has every word (already folded) between `from` and `to`: for
     * each, the first such show; at most `limit`, soonest first. Background thread.
     */
    @JvmStatic
    fun find(c: Context, words: Array<String>, from: Long, to: Long, limit: Int): MutableMap<String, Found> {
        val out: MutableMap<String, Found> = LinkedHashMap()
        if (words.size == 0) return out
        val shift = LiveOptions.guideShift(c)
        val where = StringBuilder("stop > ? AND start < ?")
        val args: MutableList<String> = ArrayList()
        args.add((from - shift).toString())
        args.add((to - shift).toString())
        for (w in words) {
            where.append(" AND key LIKE ?")
            args.add("%" + w.replace("%", "").replace("_", "") + "%")
        }
        synchronized(this) {
            val d = read(c) ?: return out
            try {
                d.rawQuery("SELECT epg, title, start, stop, icon FROM p WHERE " + where + " ORDER BY start LIMIT " + (limit * 4),
                    args.toTypedArray()).use { q ->
                    while (q.moveToNext() && out.size < limit) {
                        val epg = q.getString(0)
                        if (out.containsKey(epg)) continue
                        val f = Found()
                        f.title = q.getString(1)
                        f.start = q.getLong(2) + shift
                        f.end = q.getLong(3) + shift
                        f.icon = if (q.isNull(4)) "" else q.getString(4)
                        out[epg] = f
                    }
                }
            } catch (ignored: RuntimeException) {
            }
        }
        return out
    }

    private var guided: MutableSet<String>? = null
    private var guidedStamp: Long = -1

    /** The guide channels (lowercase) the full guide has programmes for; empty without one. Read once per guide. */
    @JvmStatic
    fun guided(c: Context): MutableSet<String> {
        synchronized(this) {
            val d = read(c) ?: return HashSet()
            if (guided != null && guidedStamp == dbStamp) return guided!!
            // Kept in a file for this guide too: the query reads every programme (seconds), and Live TV's process
            // starts afresh each time it opens.
            var out = readGuided(c, dbStamp)
            if (out == null) {
                val read: MutableSet<String> = HashSet()
                try {
                    d.rawQuery("SELECT DISTINCT epg FROM p", null).use { q ->
                        while (q.moveToNext()) read.add(q.getString(0))
                    }
                } catch (ignored: RuntimeException) {
                }
                writeGuided(c, dbStamp, read)
                out = read
            }
            guided = out
            guidedStamp = dbStamp
            return out
        }
    }

    private fun readGuided(c: Context, stamp: Long): MutableSet<String>? {
        val f = File(c.filesDir, GUIDED_FILE)
        if (!f.exists()) return null
        try {
            BufferedReader(InputStreamReader(FileInputStream(f), StandardCharsets.UTF_8)).use { r ->
                if (stamp.toString() != r.readLine()) return null
                val out: MutableSet<String> = HashSet()
                while (true) {
                    val line = r.readLine() ?: break
                    if (!line.isEmpty()) out.add(line)
                }
                return out
            }
        } catch (e: IOException) {
            return null
        } catch (e: RuntimeException) {
            return null
        }
    }

    private fun writeGuided(c: Context, stamp: Long, s: Set<String?>) {
        val b = StringBuilder().append(stamp).append('\n')
        for (e in s) if (e != null && e.indexOf('\n') < 0) b.append(e).append('\n')
        try {
            Xtream.write(File(c.filesDir, GUIDED_FILE), b.toString())
        } catch (ignored: IOException) {
        }
    }

    /** When the guide in use was fetched (0: none, or one in an older layout) and how many programs it has. */
    @JvmStatic
    fun updatedAt(c: Context): Long {
        return if (meta(c, "v") >= VERSION) meta(c, "at") else 0
    }

    @JvmStatic
    fun count(c: Context): Long {
        return meta(c, "count")
    }

    private fun meta(c: Context, key: String): Long {
        synchronized(this) {
            val d = read(c) ?: return 0
            try {
                d.rawQuery("SELECT v FROM meta WHERE k = ?", arrayOf(key)).use { q ->
                    return if (q.moveToNext()) java.lang.Long.parseLong(q.getString(0)) else 0
                }
            } catch (e: RuntimeException) {
                return 0
            }
        }
    }

    /** Whether one is being fetched now, and how far ("34%"; the settings show it). */
    @JvmStatic
    fun running(): Boolean {
        return running
    }

    @JvmStatic
    fun progress(): String {
        return progress
    }

    /** The guide file's channel names ({id: name}); none before an update has read them. */
    private fun fileNames(c: Context): MutableMap<String, String> {
        val out: MutableMap<String, String> = HashMap()
        synchronized(this) {
            val d = read(c) ?: return out
            try {
                d.rawQuery("SELECT epg, name FROM names", null).use { q ->
                    while (q.moveToNext()) out[q.getString(0)] = q.getString(1)
                }
            } catch (ignored: RuntimeException) {     // a guide from before there were names
            }
        }
        return out
    }

    /**
     * Every channel of every guide source ({id, name, source}), for choosing a channel's guide by hand; empty without a
     * full guide (or with one from before this list was kept).
     */
    private var allChannels: MutableList<Array<String>>? = null
    private var allChannelsStamp: Long = -1

    @JvmStatic
    fun allChannels(c: Context): MutableList<Array<String>> {
        val out: MutableList<Array<String>> = ArrayList()
        synchronized(this) {
            val d = read(c) ?: return out
            if (allChannels != null && allChannelsStamp == dbStamp) return allChannels!!      // read once per guide
            allChannels = out
            allChannelsStamp = dbStamp
            try {
                d.rawQuery("SELECT epg, name, src FROM allnames ORDER BY name COLLATE NOCASE", null).use { q ->
                    while (q.moveToNext()) out.add(arrayOf(q.getString(0), q.getString(1), q.getString(2)))
                }
            } catch (ignored: RuntimeException) {     // a guide from before
            }
        }
        return out
    }

    /** The channels (provider ids) that found their guide by name, the last time the list loaded. */
    @Volatile private var byName: Set<Int> = HashSet()

    @JvmStatic
    fun matchedByName(channelId: Int): Boolean {
        return byName.contains(channelId)
    }

    /** Channels with no guide take the one with exactly their name (LiveGuideMatch). */
    @JvmStatic
    fun matchNames(c: Context, l: Xtream.Lineup) {
        if (!LiveOptions.fullGuide(c) || !LiveOptions.matchNames(c)) return
        // Live TV's process starts afresh each time it opens, and this took seconds (16,000 channels against the whole
        // guide): what it found is kept, for the same guide and the same channels, and used at once.
        val hand = LiveChannelEdits.guided(c)
        val key = matchKey(c, l, hand)
        if (key != null) {
            val kept = readMatches(c, key)
            if (kept != null) {
                val found: MutableSet<Int> = HashSet()
                for (ch in l.every()) {
                    val id = kept[ch.id] ?: continue
                    ch.epg = id
                    found.add(ch.id)
                }
                byName = found
                AppLog.w("guide: " + found.size + " channels found their guide by name (kept)")
                return
            }
        }
        val guided = guided(c)
        val names = LiveGuideMatch.unique(fileNames(c), guided)
        if (names.isEmpty()) return
        var matched = 0
        val byHand = LiveChannelEdits.guided(c)
        val found: MutableSet<Int> = HashSet()
        for (ch in l.every()) {
            if (byHand.contains(ch.id)) continue       // chosen by hand (Guide…): kept, listings or not
            if (ch.epg != null && guided.contains(ch.epg!!.lowercase(Locale.ROOT))) continue
            val id = LiveGuideMatch.find(ch.name, names) ?: continue
            ch.epg = id
            found.add(ch.id)
            matched++
        }
        byName = found
        AppLog.w("guide: $matched channels found their guide by name")
        if (key != null) {
            val keep: MutableMap<Int, String> = HashMap()
            for (ch in l.every()) if (found.contains(ch.id)) keep[ch.id] = ch.epg!!
            writeMatches(c, key, keep)
        }
    }

    private const val MATCHES_FILE = "guide-name-matches.txt"
    private const val GUIDED_FILE = "guide-guided.txt"

    /**
     * What a name match depends on: the guide in use (its file's stamp), the channels (ids, names and the guide ids
     * they came with) and those chosen by hand. A cheap fingerprint, no names compared. Null without a guide.
     */
    private fun matchKey(c: Context, l: Xtream.Lineup, hand: Set<Int>): String? {
        val stamp: Long
        synchronized(this) {
            if (read(c) == null) return null
            stamp = dbStamp
        }
        return stamp.toString() + ":" + lineupPrint(l) + ":" + hand.hashCode()
    }

    /** A fingerprint of the channels as read (ids, names, their own guide ids), before anything is matched. Pure. */
    @JvmStatic
    fun lineupPrint(l: Xtream.Lineup): Long {
        var h = 1125899906842597L
        for (ch in l.every()) {
            h = 31 * h + ch.id
            h = 31 * h + (if (ch.name == null) 0 else ch.name.hashCode())
            h = 31 * h + (if (ch.epg == null) 0 else ch.epg.hashCode())
        }
        return h
    }

    private fun readMatches(c: Context, key: String): MutableMap<Int, String>? {
        val f = File(c.filesDir, MATCHES_FILE)
        if (!f.exists()) return null
        try {
            BufferedReader(InputStreamReader(FileInputStream(f), StandardCharsets.UTF_8)).use { r ->
                if (key != r.readLine()) return null
                val out: MutableMap<Int, String> = HashMap()
                while (true) {
                    val line = r.readLine() ?: break
                    val tab = line.indexOf('\t')
                    if (tab > 0) out[Integer.parseInt(line.substring(0, tab))] = line.substring(tab + 1)
                }
                return out
            }
        } catch (e: IOException) {
            return null
        } catch (e: RuntimeException) {
            return null
        }
    }

    private fun writeMatches(c: Context, key: String, m: Map<Int, String>) {
        val b = StringBuilder(key).append('\n')
        for ((k, v) in m) b.append(k).append('\t').append(v).append('\n')
        try {
            Xtream.write(File(c.filesDir, MATCHES_FILE), b.toString())
        } catch (ignored: IOException) {     // next time it's worked out again
        }
    }

    /** Whether there's room to keep the past: a good margin past what the guide takes already. Pure. */
    @JvmStatic
    fun roomToKeep(free: Long, size: Long): Boolean {
        return free > size * 2 + SPARE_BYTES
    }

    /** Signed out: it was that provider's guide. */
    @JvmStatic
    fun clear(c: Context) {
        close()
        c.getDatabasePath(DB).delete()
        File(c.getDatabasePath(DB).path + "-journal").delete()
    }

    // MARK: - Fetching

    /**
     * Fetches the full guide when it's on and old: older than the hours picked, or (updating on start) than an hour.
     * `now`: fetch anyway (Update now). `done` runs on the background thread when a new one is in use.
     */
    /** Whether updateIfStale would fetch the guide now (not running, old enough). Any thread. */
    @JvmStatic
    fun due(context: Context): Boolean {
        val c = context.applicationContext
        if (!LiveOptions.fullGuide(c) || running) return false
        val age = System.currentTimeMillis() - updatedAt(c)
        if (age < 0 || age > LiveOptions.guideHours(c) * HOUR) return true
        afterClose = LiveOptions.guideOnStart(c) && age > HOUR
        return false
    }

    @JvmStatic
    fun updateIfStale(context: Context, lineup: Xtream.Lineup?, now: Boolean, done: Runnable?) {
        val c = context.applicationContext
        if (!LiveOptions.fullGuide(c) || running || lineup == null) return
        val age = System.currentTimeMillis() - updatedAt(c)
        val stale = now || age < 0 || age > LiveOptions.guideHours(c) * HOUR
        if (!stale) {
            // Update on start, with a guide that still will do: once Live TV closes, not while something's on.
            afterClose = LiveOptions.guideOnStart(c) && age > HOUR
            return
        }
        fetch(c, lineup, done)
    }

    /** A newer guide is wanted once Live TV closes (Update on start). */
    @Volatile private var afterClose = false

    /** Live TV closes: the newer guide it left for now. */
    @JvmStatic
    fun closed(c: Context) {
        if (!afterClose) return
        afterClose = false
        GuideJob.afterClose(c)
    }

    /**
     * The past days kept of a channel with `archive` days of catch-up (0: none), `kept` being the setting's: without
     * catch-up nothing of it can be watched, and the thousands of such channels were most of the guide: a day. Pure.
     */
    @JvmStatic
    fun pastDaysOf(archive: Int, kept: Int): Int {
        return if (archive > 0) Math.max(archive, kept) else Math.min(kept, 1)
    }

    /** Told each time a new guide is in use, whoever fetched it (Live TV, while it's open). */
    @JvmField @Volatile var replaced: Runnable? = null

    /**
     * Fetches the full guide now, unless it's being fetched already (false). `ended` runs on the background thread when
     * it's over, new guide or not. Never reads the settings' "old enough": the caller did.
     */
    @JvmStatic
    fun fetch(context: Context, lineup: Xtream.Lineup?, ended: Runnable?): Boolean {
        synchronized(this) {
            val c = context.applicationContext
            if (running || lineup == null) return false
            running = true
            progress = ""
            // A copy of what it needs: the lineup changes on the screen's thread.
            val wanted: MutableSet<String> = HashSet()
            var archive = 0
            // Each guide channel's days: its catch-up, or the past days kept, whichever is more.
            val days: MutableMap<String, Int> = HashMap()
            val kept = LiveOptions.pastDays(c)
            for (ch in lineup.every()) {
                if (ch.epg != null && !ch.epg!!.isEmpty()) {
                    val key = ch.epg!!.lowercase(Locale.ROOT)
                    wanted.add(key)
                    val had = days[key]
                    days[key] = Math.max(had ?: 0, pastDaysOf(ch.archive, kept))
                }
                archive = Math.max(archive, ch.archive)
            }
            val pastDays = Math.max(archive, kept)
            Thread({
                // Behind what's playing: minutes of work on a TV's chip.
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                try {
                    val t0 = System.currentTimeMillis()
                    val n = build(c, wanted, pastDays, days)
                    AppLog.w("guide: " + n + " programs for " + wanted.size + " guide channels in " +
                        (System.currentTimeMillis() - t0) / 1000 + " s, " + c.getDatabasePath(DB).length() / 1_000_000 + " MB")
                    val r = replaced
                    r?.run()
                } catch (e: Exception) {
                    AppLog.w("guide: couldn't fetch: " + e.message)   // never the address: it carries the login
                    progress = Ui.tr("Falhou: ", "Failed: ") + e.message
                } finally {
                    running = false
                    ended?.run()
                }
            }, "full-guide").start()
            return true
        }
    }

    @Throws(IOException::class, XmlPullParserException::class)
    private fun build(c: Context, wanted: Set<String>, pastDays: Int, days: Map<String, Int>): Long {
        val now = System.currentTimeMillis()
        val from = now - pastDays * DAY
        val to = now + LiveOptions.daysAhead(c) * DAY
        // Every source in turn (LiveGuideSources): the provider's, then your links. A channel in two takes the first's.
        val sources = LiveGuideSources.active(c)
        if (sources.isEmpty()) throw IOException(Ui.tr("Nenhuma fonte de guia: ligue o guia do provedor ou ponha um link em Fontes do guia.",
            "No guide source: turn on your provider's guide, or add a link in Guide sources."))
        val building = c.getDatabasePath(BUILDING)
        building.parentFile!!.mkdirs()
        SQLiteDatabase.deleteDatabase(building)
        val w = SQLiteDatabase.openOrCreateDatabase(building, null)
        // Thrown away unless it's finished: no journal on the disk and no waiting for the disk at each step (it's made
        // to be there for sure once, before it's put to use).
        for (pragma in arrayOf("journal_mode=MEMORY", "synchronous=OFF", "temp_store=MEMORY")) {
            w.rawQuery("PRAGMA $pragma", null).use { q ->
                q.moveToFirst()
            }
        }
        val began = System.currentTimeMillis()
        var count: Long = 0
        var pictures: Long = 0
        var firstError: String? = null
        var brokeMidway: String? = null
        try {
            w.execSQL("CREATE TABLE p (epg TEXT, start INTEGER, stop INTEGER, title TEXT, key TEXT, about TEXT, icon TEXT, age INTEGER, " +
                "sub TEXT, rep INTEGER)")
            w.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT)")
            w.execSQL("CREATE TABLE ch (epg TEXT PRIMARY KEY, icon TEXT)")
            w.execSQL("CREATE TABLE names (epg TEXT PRIMARY KEY, name TEXT)")
            // Every guide channel of every source (not only the ones the playlist names): what a channel's guide is
            // chosen from by hand (Guide…).
            w.execSQL("CREATE TABLE allnames (epg TEXT, name TEXT, src TEXT, PRIMARY KEY (epg, src))")
            val insert = w.compileStatement("INSERT INTO p VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
            val logo = w.compileStatement("INSERT OR IGNORE INTO ch VALUES (?, ?)")
            val nameRow = w.compileStatement("INSERT OR IGNORE INTO names VALUES (?, ?)")
            val allName = w.compileStatement("INSERT OR IGNORE INTO allnames VALUES (?, ?, ?)")
            val seen: MutableSet<String> = HashSet()
            val starts: MutableMap<String, Long> = HashMap()
            // Which source each guide channel's listings come from: the first that has any.
            val owner: MutableMap<String, Int> = HashMap()
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT)
            val zone = TimeZone.getDefault()
            // By title, its listings marked NEW or LIVE ({start, live ? 1 : 0, episode}), to carry to its other listings.
            val marked: MutableMap<String, MutableList<LongArray>> = HashMap()
            val tags = LiveTags.Reader()
            for (si in sources.indices) {
                val source = sources[si]
                val step = if (sources.size > 1) (si + 1).toString() + "/" + sources.size + " · " else ""
                val before = count
                var listed = 0      // its channels (all of them, used or not)
                val conn = URL(source.url).openConnection() as HttpURLConnection
                var opened: InputStream? = null      // closed after it: a GZIPInputStream left open leaks its Inflater
                try {
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 60_000
                    conn.setRequestProperty("User-Agent", Live.USER_AGENT)
                    conn.setRequestProperty("Accept-Encoding", "gzip")
                    val code = conn.responseCode
                    if (code != 200) throw IOException("HTTP $code")
                    val length = conn.contentLengthLong
                    val readCount = LongArray(1)
                    val raw: InputStream = object : FilterInputStream(conn.inputStream) {     // counts, for the progress
                        @Throws(IOException::class)
                        override fun read(): Int {
                            val b = super.read()
                            if (b >= 0) readCount[0]++
                            return b
                        }

                        @Throws(IOException::class)
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            val n = super.read(b, off, len)
                            if (n > 0) readCount[0] += n.toLong()
                            return n
                        }
                    }
                    val input = BufferedInputStream(raw, 1 shl 16)
                    input.mark(2)
                    val gzip = input.read() == 0x1f && input.read() == 0x8b     // .xml.gz, or gzip on the way
                    input.reset()
                    val xml: InputStream = if (gzip) GZIPInputStream(input, 1 shl 16) else input
                    opened = xml
                    val p = Xml.newPullParser()
                    p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                    p.setInput(xml, null)
                    w.beginTransaction()
                    var e = p.eventType
                    var firstPass = true
                    while (true) {
                        // (Java's for loop moved on at the end of each pass, `continue` included: here at the start of the next.)
                        if (!firstPass) e = p.next()
                        firstPass = false
                        if (e == XmlPullParser.END_DOCUMENT) break
                        if (e == XmlPullParser.START_TAG && "channel" == p.name) {     // its logo (<icon src=…>)
                            val id = p.getAttributeValue(null, "id")
                            val key = id?.lowercase(Locale.ROOT) ?: ""
                            var src = ""
                            var shownName = ""
                            var depth = 1
                            while (depth > 0) {
                                val t = p.next()
                                if (t == XmlPullParser.START_TAG) {
                                    if (depth == 1 && "display-name" == p.name) {
                                        val text = p.nextText().jtrim()     // ends on its end tag: the depth stays
                                        if (shownName.isEmpty()) shownName = text
                                        continue
                                    }
                                    if (depth == 1 && "icon" == p.name && src.isEmpty()) {
                                        val s = p.getAttributeValue(null, "src")
                                        if (s != null && s.startsWith("http")) src = s
                                    }
                                    depth++
                                } else if (t == XmlPullParser.END_TAG) {
                                    depth--
                                } else if (t == XmlPullParser.END_DOCUMENT) {
                                    break
                                }
                            }
                            if (!src.isEmpty() && wanted.contains(key)) {
                                logo.bindString(1, key)
                                logo.bindString(2, src)
                                logo.executeInsert()
                            }
                            if (!shownName.isEmpty() && wanted.contains(key)) {
                                nameRow.bindString(1, key)
                                nameRow.bindString(2, shownName)
                                nameRow.executeInsert()
                            }
                            if (!key.isEmpty()) {
                                allName.bindString(1, key)
                                allName.bindString(2, if (shownName.isEmpty()) id.jtrim() else shownName)
                                allName.bindString(3, source.name)
                                allName.executeInsert()
                                listed++
                            }
                            continue
                        }
                        if (e != XmlPullParser.START_TAG || "programme" != p.name) continue
                        val channel = p.getAttributeValue(null, "channel")
                        val key = channel?.lowercase(Locale.ROOT) ?: ""
                        val start = time(p.getAttributeValue(null, "start"), utc)
                        val stop = time(p.getAttributeValue(null, "stop"), utc)
                        val owned = owner[key]
                        if (!wanted.contains(key) || start <= 0 || stop <= start || stop <= from || stop <= now - DAY * daysOf(days, key) || start >= to || (owned != null && owned != si)) {
                            skip(p)
                            continue
                        }
                        if (owned == null) owner[key] = si
                        var title = ""
                        var sub = ""
                        var about = ""
                        var icon = ""
                        var fresh = false
                        var live = false
                        var inRating = false
                        var repeat = false
                        var shownDay = ""
                        var airDay = ""
                        var age = -1
                        var depth = 1
                        while (depth > 0) {
                            val t = p.next()
                            if (t == XmlPullParser.START_TAG) {
                                val n = p.name
                                if (inRating && depth == 2 && "value" == n) {     // <rating><value>TV-14</value></rating>
                                    age = Math.max(age, ageOf(p.nextText()))
                                    continue
                                }
                                if (depth == 1 && "rating" == n) inRating = true
                                if (depth == 1 && ("title" == n || "sub-title" == n || "desc" == n)) {
                                    val text = p.nextText().jtrim()     // ends on its end tag: the depth stays
                                    if ("title" == n && title.isEmpty()) title = text
                                    else if ("sub-title" == n && sub.isEmpty()) sub = text
                                    else if ("desc" == n && about.isEmpty()) about = text
                                    continue
                                }
                                if (depth == 1 && "date" == n) {       // a whole date is when it was first shown; a year says nothing
                                    if (airDay.isEmpty()) airDay = LiveMarks.dayOf(p.nextText().jtrim())
                                    else p.nextText()
                                    continue
                                }
                                if (depth == 1 && "episode-num" == n) {
                                    val aired = "original-air-date" == p.getAttributeValue(null, "system")
                                    val text = p.nextText().jtrim()
                                    if (aired) airDay = LiveMarks.dayOf(text)
                                    continue
                                }
                                if (depth == 1 && "previously-shown" == n) shownDay = LiveMarks.dayOf(p.getAttributeValue(null, "start"))
                                if (depth == 1 && ("new" == n || "premiere" == n)) fresh = true
                                if (depth == 1 && "live" == n) live = true
                                if (depth == 1 && "previously-shown" == n) repeat = true
                                if (depth == 1 && "icon" == n && icon.isEmpty()) {
                                    val src = p.getAttributeValue(null, "src")
                                    if (src != null && src.startsWith("http")) icon = src
                                }
                                depth++
                            } else if (t == XmlPullParser.END_TAG) {
                                depth--
                                if (depth == 1) inRating = false
                            } else if (t == XmlPullParser.END_DOCUMENT) {
                                break
                            }
                        }
                        // What it says besides its marks: when it was first shown.
                        if (LiveMarks.firstShownBefore(if (shownDay.isEmpty()) airDay else shownDay, start, zone)) repeat = true
                        if (!repeat && !fresh && !live && LiveMarks.firstShownNow(airDay, start, zone)) fresh = true
                        // The title without the marks written in it, and those marks.
                        val named = Xtream.Program()
                        named.title = title
                        named.about = ""
                        Xtream.mark(named)
                        val show = Xtream.fold(named.title)
                        if (fresh || live || named.fresh || named.live) {
                            var shows = marked[show]
                            if (shows == null) {
                                shows = ArrayList(2)
                                marked[show] = shows
                            }
                            shows.add(longArrayOf(start, if (live || named.live) 1 else 0, LiveMarks.episodeId(sub, about).toLong()))
                        }
                        // The same programme twice (two guide sources for one channel): the first one stays.
                        val had = starts[key + start]
                        if (had != null) continue
                        if (starts.size > 200_000) starts.clear()
                        starts[key + start] = stop
                        val episode = if (sub.length > 120) sub.substring(0, 119).jtrim() + "…" else sub
                        if (!sub.isEmpty()) about = if (about.isEmpty()) sub else sub + "\n" + about
                        if (about.length > ABOUT_MAX) about = about.substring(0, ABOUT_MAX - 1).jtrim() + "…"
                        insert.bindString(1, key)
                        insert.bindLong(2, start)
                        insert.bindLong(3, stop)
                        insert.bindString(4, title + (if (fresh) " [New]" else "") + (if (live) " [Live]" else ""))
                        insert.bindString(5, show)
                        insert.bindString(6, about)
                        insert.bindString(7, icon)
                        insert.bindLong(8, age.toLong())
                        insert.bindString(9, episode)
                        insert.bindLong(10, if (repeat && !fresh && !live) 1 else 0)
                        if (!icon.isEmpty()) pictures++
                        val rowId = insert.executeInsert()
                        tags.add(rowId, key, start, stop, named.title, show, about, fresh || named.fresh, live || named.live)
                        seen.add(key)
                        if (++count % 5000 == 0L) {     // a transaction every few thousand: fast, the journal stays small
                            w.setTransactionSuccessful()
                            w.endTransaction()
                            w.beginTransaction()
                            progress = step + (if (length > 0) Math.min(99L, readCount[0] * 100 / length).toString() + "%"
                                else String.format(Locale.ROOT, "%,d", count))
                        }
                    }
                    w.setTransactionSuccessful()
                    w.endTransaction()
                    LiveGuideSources.setStatus(c, source.url!!, String.format(Locale.ROOT, Ui.tr("%,d canais, %,d programas · %s", "%,d channels, %,d programs · %s"),
                        listed, count - before, Ui.time(System.currentTimeMillis())))
                } catch (e: Exception) {
                    if (e !is IOException && e !is XmlPullParserException && e !is RuntimeException) throw e
                    val why = if (e.message == null) e.javaClass.simpleName else e.message!!
                    if (firstError == null) firstError = why
                    if (count > before && brokeMidway == null) brokeMidway = why      // it had started: a half-read guide
                    AppLog.w("guide: " + source.name + " couldn't be read: " + why)      // never the address: it may carry a login
                    LiveGuideSources.setStatus(c, source.url!!, Ui.tr("Falhou: ", "Failed: ") + why)
                    if (w.inTransaction()) w.endTransaction()      // what this one had read since the last save goes
                } finally {
                    if (opened != null) {
                        try {
                            opened.close()
                        } catch (ignored: IOException) {
                        }
                    }
                    conn.disconnect()
                }
            }
            // A source that broke partway (a flaky connection): no half guide over a whole one, the guide in use stays
            // (one that couldn't be reached at all is just left out, so a dead link never holds the others up).
            if (brokeMidway != null) throw IOException(brokeMidway)
            val readIn = System.currentTimeMillis()
            progress = Ui.tr("Indexando…", "Indexing…")
            w.execSQL("CREATE INDEX by_channel ON p (epg, start)")
            carryMarks(w, marked, tags)
            LiveTags.write(c, w, tags, now)
            w.execSQL("DROP INDEX by_show")
            val markedAt = System.currentTimeMillis()
            if (count > 0) count += carryPast(c, w, c.getDatabasePath(DB), days, now)
            // Holds what searches compare, so they read this and not the long descriptions in the table. Last, with
            // everything in: kept up row by row it took longer than the rows.
            w.execSQL("CREATE INDEX by_search ON p (start, stop, key)")
            AppLog.w("guide: read in " + (readIn - began) / 1000 + " s, marks " + (markedAt - readIn) / 1000 + " s, past and index " +
                (System.currentTimeMillis() - markedAt) / 1000 + " s")
            w.execSQL("INSERT INTO meta VALUES ('at', '" + now + "'), ('count', '" + count + "'), ('channels', '" + seen.size +
                "'), ('v', '" + VERSION + "')")
        } finally {
            if (w.inTransaction()) w.endTransaction()
            w.close()
        }
        if (count == 0L) {
            SQLiteDatabase.deleteDatabase(building)
            throw IOException(firstError ?: Ui.tr("o guia não tem programas destes canais", "the guide has no programs for these channels"))
        }
        RandomAccessFile(building, "rw").use { f ->
            f.fd.sync()
        }
        // In place of the one in use.
        synchronized(this) {
            close()
            val inUse = c.getDatabasePath(DB)
            SQLiteDatabase.deleteDatabase(inUse)
            if (!building.renameTo(inUse)) throw IOException("couldn't keep the guide")
        }
        progress = ""
        AppLog.w("guide: $pictures with a picture")
        return count
    }

    private fun daysOf(days: Map<String, Int>, key: String): Int {
        val n = days[key]
        return n ?: 0
    }

    /** Copies what's over from the guide in use (CARRY_PAST); how many. A guide it can't read just keeps nothing. */
    private fun carryPast(c: Context, w: SQLiteDatabase, old: File, days: Map<String, Int>, now: Long): Long {
        val inFile = oldest(w)
        var kept: Long = 0
        val room = roomToKeep(if (old.parentFile == null) 0 else old.parentFile!!.usableSpace, old.length())
        if (!room) AppLog.w("guide: past shows not kept: the TV is short of room")
        if (old.exists() && LiveOptions.keepPast(c) && room) {
            try {
                w.execSQL("CREATE TEMP TABLE keep (epg TEXT PRIMARY KEY, since INTEGER)")
                w.beginTransaction()
                try {
                    w.compileStatement("INSERT INTO temp.keep VALUES (?, ?)").use { row ->
                        for ((k, v) in days) {
                            row.bindString(1, k)
                            row.bindLong(2, now - v * DAY)
                            row.executeInsert()
                        }
                        w.setTransactionSuccessful()
                    }
                } finally {
                    w.endTransaction()
                }
                w.execSQL("ATTACH DATABASE ? AS old", arrayOf<Any>(old.path))
                try {
                    w.compileStatement(CARRY_PAST).use { carry ->
                        carry.bindLong(1, now)
                        kept = carry.executeUpdateDelete().toLong()
                    }
                } finally {
                    w.execSQL("DETACH DATABASE old")
                }
            } catch (e: RuntimeException) {
                AppLog.w("guide: past shows not kept: " + e.message)
            }
        }
        val day = SimpleDateFormat("MMM d HH:mm", Locale.US)
        AppLog.w("guide: the file goes back to " + day.format(Date(inFile)) + ", " + kept +
            " past shows kept, back to " + day.format(Date(oldest(w))))
        return kept
    }

    private fun oldest(w: SQLiteDatabase): Long {
        w.rawQuery("SELECT MIN(start) FROM p", null).use { q ->
            return if (q.moveToNext()) q.getLong(0) else 0
        }
    }

    /**
     * A big guide marks a show on one channel and not on the next: each marked title's mark carries to its other
     * listings, where LiveMarks says they're the same showing. Never onto one the guide calls a repeat.
     */
    private fun carryMarks(w: SQLiteDatabase, marked: Map<String, List<LongArray>>, tags: LiveTags.Reader) {
        w.execSQL("CREATE INDEX by_show ON p (key)")
        var live = 0
        var fresh = 0
        w.beginTransaction()
        try {
            val mark = w.compileStatement("UPDATE p SET title = title || ? WHERE rowid = ?")
            for ((key, value) in marked) {
                if (key.isEmpty()) continue
                val gained: MutableList<Array<Any>> = ArrayList()
                w.rawQuery("SELECT rowid, start, title, sub, substr(about, 1, 91) FROM p WHERE key = ? AND rep = 0",
                    arrayOf(key)).use { q ->
                    while (q.moveToNext()) {
                        val start = q.getLong(1)
                        val row = Xtream.Program()
                        row.title = q.getString(2)
                        row.about = ""
                        Xtream.mark(row)
                        if (row.live) continue
                        val episode = LiveMarks.episodeId(q.getString(3), q.getString(4))
                        var asLive = false
                        var asNew = false
                        for (m in value) {
                            if (m[1] == 1L && LiveMarks.sameLiveShow(m[0], start)) asLive = true
                            else if (m[1] == 0L && LiveMarks.sameNewShow(m[0], m[2].toInt(), start, episode)) asNew = true
                        }
                        if (asLive) {
                            gained.add(arrayOf(q.getLong(0), " [Live]"))
                            live++
                        } else if (asNew && !row.fresh) {
                            gained.add(arrayOf(q.getLong(0), " [New]"))
                            fresh++
                        }
                    }
                }
                for (g in gained) {
                    mark.bindString(1, g[1] as String)
                    mark.bindLong(2, g[0] as Long)
                    tags.gained(g[0] as Long, g[1] == " [Live]")
                    mark.executeUpdateDelete()
                }
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        AppLog.w("guide: marks carried to $live more LIVE and $fresh more NEW")
    }

    /** Past the element the parser is on (its start tag), children and all. */
    @Throws(IOException::class, XmlPullParserException::class)
    private fun skip(p: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            val t = p.next()
            if (t == XmlPullParser.START_TAG) depth++
            else if (t == XmlPullParser.END_TAG) depth--
            else if (t == XmlPullParser.END_DOCUMENT) return
        }
    }

    /** An XMLTV time ("20261021140000 +0100", the zone optional: then UTC) in ms; 0 when it isn't one. */
    private fun time(s: String?, utc: Calendar): Long {
        if (s == null || s.length < 12) return 0
        try {
            val y = Integer.parseInt(s.substring(0, 4))
            val mo = Integer.parseInt(s.substring(4, 6))
            val d = Integer.parseInt(s.substring(6, 8))
            val h = Integer.parseInt(s.substring(8, 10))
            val mi = Integer.parseInt(s.substring(10, 12))
            val sec = if (s.length >= 14 && Character.isDigit(s[12])) Integer.parseInt(s.substring(12, 14)) else 0
            utc.clear()
            utc.set(y, mo - 1, d, h, mi, sec)
            var t = utc.timeInMillis
            val plus = s.indexOf('+', 12)
            val minus = s.indexOf('-', 12)
            val at = if (plus >= 0) plus else minus
            if (at >= 0 && s.length >= at + 5) {
                val off = Integer.parseInt(s.substring(at + 1, at + 3)) * 60 + Integer.parseInt(s.substring(at + 3, at + 5))
                t -= (if (plus >= 0) 1 else -1) * off * 60_000L
            }
            return t
        } catch (e: NumberFormatException) {
            return 0
        }
    }
}
