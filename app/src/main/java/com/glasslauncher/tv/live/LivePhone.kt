package com.glasslauncher.tv.live

import android.content.Context
import android.content.Intent
import com.glasslauncher.tv.data.IcsWriter
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Collections
import java.util.Locale

/**
 * The phone page's Live TV tab (PhoneServer, Settings › System › Live TV on the phone page): what's on your channels,
 * the guide searched, what's set and the recordings, and what can be done with them (watch on the TV, remind, record,
 * cancel, play or delete a recording). What it sends never has a stream's address, a logo's (it may carry the login) or
 * the guide's channel ids: names, numbers, countries and shows. A Kids profile's: its own channels, no recordings.
 */
object LivePhone {
    private const val HOUR = 3600_000L
    private const val MAX = 40

    // MARK: - Pure

    /** {on now, next} in `list` (either null). */
    @JvmStatic
    internal fun nowNext(list: List<Xtream.Program>?, now: Long): Array<Xtream.Program?> {
        var on: Xtream.Program? = null
        var next: Xtream.Program? = null
        if (list != null) {
            for (p in list) {
                if (p.start <= now && p.end > now) on = p
                else if (p.start > now && (next == null || p.start < next.start)) next = p
            }
        }
        return arrayOf(on, next)
    }

    /** Whether channel `name` (number `num`) is what was typed: its number, or all its words. */
    @JvmStatic
    internal fun matches(name: String?, num: Int, q: String?): Boolean {
        val t = q?.jtrim() ?: ""
        if (t.isEmpty()) return true
        if (t.matches(Regex("\\d{1,5}"))) return num.toString() == t
        val n = " " + Xtream.fold(name) + " "
        for (w in Xtream.fold(t).jsplit(" ")) if (!w.isEmpty() && !n.contains(w)) return false
        return true
    }

    @Throws(JSONException::class)
    private fun show(p: Xtream.Program?): JSONObject? {
        if (p == null) return null
        return JSONObject().put("title", p.title ?: "").put("start", p.start).put("end", p.end)
    }

    /** A channel as sent: id, number, name as shown, country, what's on now and next. */
    @JvmStatic
    @Throws(JSONException::class)
    internal fun channel(ch: Xtream.Channel, name: String?, country: String?, on: Xtream.Program?, next: Xtream.Program?): JSONObject {
        val o = JSONObject().put("id", ch.id).put("num", ch.num).put("name", name).put("country", country)
        if (on != null) o.put("now", show(on))
        if (next != null) o.put("next", show(next))
        return o
    }

    /** An airing as sent: its channel's, the show's, and whether a reminder or a recording is set for it. */
    @JvmStatic
    @Throws(JSONException::class)
    internal fun airing(ch: Xtream.Channel, name: String?, country: String?, p: Xtream.Program, remind: Boolean, record: Boolean): JSONObject {
        return JSONObject().put("id", ch.id).put("num", ch.num).put("name", name).put("country", country)
            .put("title", p.title ?: "").put("start", p.start).put("end", p.end)
            .put("remind", remind).put("record", record)
    }

    // MARK: - Read

    private fun lineup(c: Context): Xtream.Lineup? {
        var l = if (Xtream.ready(c)) Xtream.saved(c) else null
        if (l != null && LiveProfiles.kids(c)) l = LiveProfiles.kidsOnly(c, l)
        return l
    }

    private fun nameOf(c: Context, ch: Xtream.Channel, cats: Map<String, String>?): String {
        if (ch.name == null) return ""
        return if (LiveOptions.countryTags(c)) LiveCountry.shownName(ch, cats) else ch.name!!
    }

    private fun countryOf(c: Context, ch: Xtream.Channel, cats: Map<String, String>?): String {
        return if (LiveOptions.countryTags(c)) LiveCountry.of(ch, cats) else ""
    }

    private fun guide(c: Context, ch: Xtream.Channel, now: Long): List<Xtream.Program>? {
        if (LiveOptions.fullGuide(c) && ch.epg != null && !ch.epg!!.isEmpty()) {
            val l = XmltvStore.programs(c, ch.epg, now - 6 * HOUR, now + 12 * HOUR)
            if (l != null && !l.isEmpty()) return l
        }
        val g = Xtream.savedGuide(c, ch.id)
        return g?.programs
    }

    /** Your channels (favorites, then the ones watched lately) with what's on; with `q`, any channel it names. Blocking. */
    @JvmStatic
    @Throws(JSONException::class)
    fun channels(c: Context, q: String?): JSONObject {
        val out = JSONObject()
        val list = JSONArray()
        val l = lineup(c)
        out.put("ready", l != null)
        if (l == null) return out.put("channels", list)
        val cats = LiveCountry.savedCategories(c)
        val now = System.currentTimeMillis()
        val pick = ArrayList<Xtream.Channel>()
        val seen = HashSet<Int>()
        if (q == null || q.jtrim().isEmpty()) {
            if (!l.categories.isEmpty()) for (ch in l.categories[0].channels) if (seen.add(ch.id)) pick.add(ch)
            for (r in Xtream.recent(c)) {
                val ch = l.find(r.id)
                if (ch != null && !l.away.contains(ch.id) && seen.add(ch.id)) pick.add(ch)
            }
        } else {
            for (ch in l.all()) {
                if (pick.size >= MAX) break
                // The provider's name as it is: the shown one costs too much for every channel (thousands).
                if (ch.name != null && matches(ch.name, ch.num, q) && seen.add(ch.id)) pick.add(ch)
            }
        }
        var i = 0
        while (i < pick.size && i < MAX) {
            val ch = pick[i]
            val nn = nowNext(guide(c, ch, now), now)
            list.put(channel(ch, nameOf(c, ch, cats), countryOf(c, ch, cats), nn[0], nn[1]))
            i++
        }
        return out.put("channels", list)
    }

    /** The guide's airings of what was typed (a team under its other names too), the next 7 days. Blocking. */
    @JvmStatic
    @Throws(JSONException::class)
    fun find(c: Context, words: String?): JSONArray {
        val out = JSONArray()
        val l = lineup(c)
        val q = Xtream.fold(words ?: "")
        if (l == null || q.length < 2) return out
        val cats = LiveCountry.savedCategories(c)
        val now = System.currentTimeMillis()
        val to = now + 7 * 24 * HOUR
        val names = LiveNames.of(c, q)
        val all: MutableList<Array<Any>> = ArrayList(LiveSearch.savedShows(c, l, q.jsplit(" "), now))
        if (LiveOptions.fullGuide(c)) {
            val byEpg = HashMap<String, MutableList<Xtream.Channel>>()
            for (ch in l.all()) {
                if (ch.epg == null || ch.epg!!.isEmpty()) continue
                val id = ch.epg!!.lowercase(Locale.ROOT)
                var chs = byEpg[id]
                if (chs == null) {
                    chs = ArrayList()
                    byEpg[id] = chs
                }
                chs.add(ch)
            }
            val found = if (names.isKnown()) LiveNames.find(c, names, now, to, 200) else XmltvStore.findAll(c, q.jsplit(" "), now, to, 200)
            for (f in found) {
                val chs = (if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]) ?: continue
                val p = Xtream.Program()
                p.title = f.title!!
                p.start = f.start
                p.end = f.end
                for (ch in chs) all.add(arrayOf(ch, p))
            }
        }
        Collections.sort(all) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
        val seen = HashSet<String>()
        for (o in all) {
            if (out.length() >= 60) break
            val ch = o[0] as Xtream.Channel
            val p = o[1] as Xtream.Program
            if (p.end <= now || p.title == null || !names.`in`(Xtream.fold(p.title))) continue
            if (LiveVoiceCommand.notice(LiveVoiceCommand.Candidate(p.title, p.start, p.end, 0))) continue     // "Next Game: …", not a broadcast
            // Copies of one channel (HD, backup) show once: the same name at the same time.
            if (!seen.add(ch.id.toString() + ":" + p.start) || !seen.add(nameOf(c, ch, cats).lowercase(Locale.ROOT) + "|" + p.title + "|" + p.start)) continue
            out.put(airing(ch, nameOf(c, ch, cats), countryOf(c, ch, cats), p,
                LiveSchedule.has(c, LiveSchedule.REMIND, ch.id, p.start), LiveSchedule.has(c, LiveSchedule.RECORD, ch.id, p.start)))
        }
        return out
    }

    /** The reminders and recordings set, soonest first. */
    @JvmStatic
    @Throws(JSONException::class)
    fun schedule(c: Context): JSONArray {
        val out = JSONArray()
        val cats = LiveCountry.savedCategories(c)
        val now = System.currentTimeMillis()
        val items: MutableList<LiveSchedule.Item> = ArrayList(LiveSchedule.all(c))
        Collections.sort(items) { a, b -> java.lang.Long.compare(a.start, b.start) }
        for (it in items) {
            if (it.ch == null || it.end <= now) continue
            out.put(JSONObject().put("key", it.key()).put("kind", if (LiveSchedule.reminder(it)) "remind" else "record")
                .put("title", it.title).put("name", nameOf(c, it.ch!!, cats)).put("num", it.ch!!.num).put("country", countryOf(c, it.ch!!, cats))
                .put("start", it.start).put("end", it.end))
        }
        return out
    }

    /** The finished recordings, newest first (none for a Kids profile). */
    @JvmStatic
    @Throws(JSONException::class)
    fun recordings(c: Context): JSONArray {
        val out = JSONArray()
        if (LiveProfiles.kids(c)) return out
        val cats = LiveCountry.savedCategories(c)
        val recs = ArrayList<LiveRecordings.Rec>()
        for (r in LiveRecordings.all(c)) if (LiveRecordings.DONE == r.state && r.ch != null) recs.add(r)
        Collections.sort(recs) { a, b -> java.lang.Long.compare(b.start, a.start) }
        for (r in recs) {
            out.put(JSONObject().put("id", r.id).put("title", if (r.title.isEmpty()) nameOf(c, r.ch!!, cats) else r.title)
                .put("name", nameOf(c, r.ch!!, cats)).put("num", r.ch!!.num).put("country", countryOf(c, r.ch!!, cats))
                .put("start", r.start).put("end", r.end).put("size", r.size))
        }
        return out
    }

    /** The channel Home Assistant asks for: its number, or its name as voice finds it (`usual` country first). Pure. */
    @JvmStatic
    internal fun tuneTarget(all: List<Xtream.Channel>, said: String?, usual: String?): Xtream.Channel? {
        val t = said?.jtrim() ?: ""
        if (t.isEmpty()) return null
        if (t.matches(Regex("\\d{1,5}"))) {
            val n = Integer.parseInt(t)
            for (ch in all) if (ch.num == n) return ch
            return null
        }
        val u = usual ?: ""
        return LiveVoice.best(all, LiveVoice.parse(t), { ch -> LiveCountry.of(ch, null) },
            { ch -> if (!u.isEmpty() && u == LiveCountry.of(ch, null)) 40 else 0 })
    }

    /** Home Assistant's tune: Live TV on the channel it names (Settings › Nuvio, Stremio & Home Assistant). */
    @JvmStatic
    fun tune(c: Context, said: String?): String {
        val l = lineup(c) ?: throw IllegalStateException("Live TV isn't signed in")
        val recent = Xtream.recent(c)
        val usual = if (recent.isEmpty()) "" else LiveCountry.of(recent[0], LiveCountry.savedCategories(c))
        val ch = tuneTarget(l.all(), said, usual) ?: throw IllegalArgumentException("No channel like " + (said?.jtrim() ?: ""))
        return watch(c, ch.id)
    }

    // MARK: - The calendar (Settings › System › Calendar on the phone page)

    /** "637  TNT Sports 1 UK": where a show is, for the calendar. */
    private fun where(c: Context, ch: Xtream.Channel, cats: Map<String, String>?): String {
        val cc = countryOf(c, ch, cats)
        return (if (ch.num > 0) ch.num.toString() + "  " else "") + nameOf(c, ch, cats) + (if (cc.isEmpty()) "" else " $cc")
    }

    /** The feed's shows: what's set, then the matches of what you follow, the next 7 days. Blocking (the guide). */
    @JvmStatic
    fun calendar(c: Context): List<IcsWriter.Item> {
        val out = ArrayList<IcsWriter.Item>()
        val cats = LiveCountry.savedCategories(c)
        val now = System.currentTimeMillis()
        val to = now + 7 * 24 * HOUR
        val seen = HashSet<String>()
        for (it in LiveSchedule.all(c)) {
            if (it.ch == null || it.end <= now || it.start > to) continue
            val remind = LiveSchedule.reminder(it)
            seen.add(it.ch!!.id.toString() + ":" + it.start)
            out.add(IcsWriter.Item(IcsWriter.uid(if (remind) "remind" else "record", it.ch!!.id, it.start),
                it.title, where(c, it.ch!!, cats), if (remind) "Reminder in Glassio" else "Recording in Glassio", it.start, it.end))
        }
        if (Xtream.ready(c)) {
            for (term in LiveFollow.all(c)) {
                for (a in LiveHome.team(c, term).matches) {
                    if (a.ch == null || a.end <= now || a.start > to || !seen.add(a.ch!!.id.toString() + ":" + a.start)) continue
                    out.add(IcsWriter.Item(IcsWriter.uid("match", a.ch!!.id, a.start),
                        a.title, where(c, a.ch!!, cats), "You follow $term", a.start, a.end))
                }
            }
        }
        Collections.sort(out) { x, y -> java.lang.Long.compare(x.start, y.start) }
        return out
    }

    /** One show for Add to calendar: `title` on channel `id`, its times. */
    @JvmStatic
    fun calendarItem(c: Context, id: Int, start: Long, end: Long, title: String?): IcsWriter.Item {
        val ch = channelOf(c, id)
        return IcsWriter.Item(IcsWriter.uid("show", ch.id, start),
            title?.jtrim() ?: "", where(c, ch, LiveCountry.savedCategories(c)), "From Glassio", start, end)
    }

    // MARK: - Do

    private fun channelOf(c: Context, id: Int): Xtream.Channel {
        val l = lineup(c)
        return l?.find(id) ?: throw IllegalArgumentException("No such channel")
    }

    /** Live TV on the TV, on channel `id`. */
    @JvmStatic
    fun watch(c: Context, id: Int): String {
        val ch = channelOf(c, id)
        c.startActivity(LiveHome.open(c, ch.id, false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Watching " + (if (ch.num > 0) ch.num.toString() + " " else "") + nameOf(c, ch, LiveCountry.savedCategories(c)) + " on the TV"
    }

    /** A reminder (`record` false) or a recording for the show from `start` to `end` on `id`; a show on now records at once. */
    @JvmStatic
    fun set(c: Context, record: Boolean, id: Int, start: Long, end: Long, title: String?): String {
        val ch = channelOf(c, id)
        val now = System.currentTimeMillis()
        if (end <= now) throw IllegalArgumentException("It's over")
        val kind = if (record) LiveSchedule.RECORD else LiveSchedule.REMIND
        val it = LiveSchedule.Item()
        it.kind = kind
        it.ch = ch
        it.start = start
        it.end = end
        it.title = title?.jtrim() ?: ""
        it.about = LiveNames.about(c, it.title, "")!!
        if (record && start <= now) {
            if (LiveRecordings.recording(c, ch.id, start)) return "Already recording"
            val full = LiveStreams.refusal(c)
            if (full != null) return full
            RecordService.start(c, it, true)
            return "Recording until " + Ui.time(end)
        }
        if (LiveSchedule.has(c, kind, ch.id, start)) return if (record) "Already recording it" else "Already reminding you"
        LiveSchedule.add(c, it)
        return (if (record) "Records at " else "Reminder at ") + Ui.time(start)
    }

    /** A reminder or a recording set (its key, from schedule) taken out. */
    @JvmStatic
    fun cancel(c: Context, key: String?): String {
        if (LiveSchedule.find(c, key) == null) throw IllegalArgumentException("Not set")
        LiveSchedule.cancel(c, key)
        return "Cancelled"
    }

    /** A recording played on the TV. */
    @JvmStatic
    fun play(c: Context, id: String?): String {
        if (LiveProfiles.kids(c) || LiveRecordings.find(c, id) == null) throw IllegalArgumentException("No such recording")
        c.startActivity(LiveHome.openRecording(c, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Playing on the TV"
    }

    /** A recording deleted (the phone asked first). */
    @JvmStatic
    fun delete(c: Context, id: String?): String {
        if (LiveProfiles.kids(c) || LiveRecordings.find(c, id) == null) throw IllegalArgumentException("No such recording")
        LiveRecordings.delete(c, id)
        return "Deleted"
    }
}
