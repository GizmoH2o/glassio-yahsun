package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

/**
 * Recordings, a page of their own, in the channel list's three columns: at the left its places (all, not watched,
 * scheduled, series, problems) and the room left; the recordings, a show's episodes in one row; at the right the one in
 * focus: its picture, what it's about, and what can be done with it or its episodes. OK plays, ▶ goes into the right
 * column, ◀ back through them, Back closes.
 */
internal class LiveRecordingsPage(c: Context, private val view: LiveView, private val live: Live) : LiveDialog(c) {
    /** A row of the list: a show's recordings (its newest first), one set for later, or a series with nothing yet. */
    private class Row(@JvmField val key: String, @JvmField val heading: String, @JvmField val recs: List<LiveRecordings.Rec>,
                      @JvmField val item: LiveSchedule.Item? = null, @JvmField val rule: LiveSeries.Rule? = null) {
        val rec: LiveRecordings.Rec? get() = recs.firstOrNull()
        val series: Boolean get() = recs.size > 1 || rule != null
        val title: String get() = rec?.title ?: item?.title ?: rule?.title ?: ""
        val ch: Xtream.Channel? get() = rec?.ch ?: item?.ch ?: rule?.ch
    }

    /** A line of the right column: something to do, or an episode. */
    private class Act(@JvmField val id: String, @JvmField val icon: String, @JvmField val label: String, @JvmField val value: String = "",
                      @JvmField val rec: LiveRecordings.Rec? = null, @JvmField val run: () -> Unit)

    private var recs: List<LiveRecordings.Rec> = emptyList()
    private var later: List<LiveSchedule.Item> = emptyList()
    private var rules: List<LiveSeries.Rule> = emptyList()
    /** The files there are, and where each was left: read once as the page reads the rest. */
    private val there: MutableSet<String> = HashSet()
    private val places: MutableMap<String, LiveRecordingPlaces.Place> = HashMap()
    private var remembers = true
    private var free = 0L
    private var used = 0L
    private var perHour = 1L

    private var sections: List<Int> = emptyList()
    private val counts = IntArray(5)
    private var section = LiveLibrary.ALL
    private var rows: List<Row> = emptyList()
    private var tops = FloatArray(1)
    private var at = 0
    /** What has the focus: 0 the places, 1 the recordings, 2 the right column. */
    private var column = 1
    private var acts: List<Act> = emptyList()
    private var act = 0
    /** An episode's own choices are in the right column (▶ on it), by its id. */
    private var episode: String? = null
    /** Delete was pressed once: again does it. */
    private var sure = false
    private var okDown = false
    private var okHeld = false

    /** Later recordings that won't fit the account's streams, by key; the streams once the account has said. */
    private val clashing: MutableSet<String> = HashSet()
    @Volatile private var streams = 1
    /** The next showing of a row's show, by its key; null inside: looked for, none. */
    private val nexts: MutableMap<String, Array<Any?>?> = HashMap()
    private val looking: MutableSet<String> = HashSet()

    private val page: Page

    init {
        page = Page(c)
        reload()
        if (rows.isEmpty()) sections.firstOrNull { counts[it] > 0 }?.let {
            section = it
            arrange()
        }
        page.settle()
        Thread({        // the account's streams: it may ask the server
            val max = Xtream.maxConnections(context)
            page.post {
                streams = Math.max(1, max)
                findClashes()
                arrange()
            }
        }, "recordings-streams").start()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        LiveRecordings.looked(context)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(page)
        val w = window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        page.isFocusable = true
        page.requestFocus()
        LiveSpeech.say(page, LiveSpeech.join(Ui.tr("Gravações", "Recordings"), if (nothing()) Ui.tr("Nenhuma gravação ainda.", "No recordings yet.") else "", said()))
    }

    /** No recordings, none set, no series: the page says how to get some. */
    private fun nothing(): Boolean = recs.isEmpty() && later.isEmpty() && rules.isEmpty()

    // MARK: - What there is

    /** The recordings and what's set, read again (one stopped, deleted, cancelled, further on). */
    private fun reload() {
        val c = context
        val demo = TestHook.library
        recs = (demo?.recs ?: LiveRecordings.all(c)).filter { it.id != null && it.ch != null }.sortedByDescending { it.start }
        later = (demo?.later ?: LiveSchedule.all(c)).filter { LiveSchedule.RECORD == it.kind && it.ch != null }.sortedBy { it.start }
        rules = (demo?.rules ?: LiveSeries.all(c)).filter { LiveSchedule.RECORD == it.kind && it.ch != null }
        there.clear()
        places.clear()
        remembers = LiveOptions.recordPlaces(c)
        for (r in recs) {
            if (!r.file.isNullOrEmpty() && File(r.file!!).exists()) there.add(r.id!!)
            LiveRecordingPlaces.of(c, r.id)?.let { places[r.id!!] = it }
        }
        if (demo == null) LiveRecordingPlaces.tidy(c, recs.mapTo(HashSet()) { it.id!! })
        else {
            for (r in recs) if (!r.file.isNullOrEmpty()) there.add(r.id!!)
            if (remembers) places.putAll(demo.places)
        }
        free = LiveRecordings.folder(c).usableSpace
        used = recs.sumOf { it.size }
        perHour = LiveLibrary.perHour(recs)
        findClashes()
        arrange()
    }

    /** Marks what won't fit: the ones recording now take their streams first. */
    private fun findClashes() {
        clashing.clear()
        if (!LiveOptions.recordClashes(context)) return
        val now = System.currentTimeMillis()
        val times: MutableList<LongArray> = ArrayList()
        for (r in recs) if (on(r)) times.add(longArrayOf(now, now + 3600_000L))
        val first = times.size
        for (it in later) times.add(longArrayOf(it.start, it.end))
        for (i in LiveSchedule.clashes(times, streams)) if (i >= first) clashing.add(later[i - first].key())
    }

    private fun on(r: LiveRecordings.Rec): Boolean = LiveRecordings.RECORDING == r.state

    /** Nothing to play: missed (no file), or the file is gone. */
    private fun empty(r: LiveRecordings.Rec): Boolean = !there.contains(r.id)

    private fun place(r: LiveRecordings.Rec): LiveRecordingPlaces.Place? = places[r.id]

    /** Not begun: it has a dot, and counts as new. */
    private fun unseen(r: LiveRecordings.Rec): Boolean = remembers && !on(r) && !empty(r) && place(r) == null

    private fun troubled(r: LiveRecordings.Rec): Boolean = LiveRecordings.trouble(r)

    /** The rows of the place chosen, the focus staying on what it was on. */
    private fun arrange() {
        val problems = LiveOptions.attention(context)
        // (What was missed is only a problem; one with holes in it can still be watched.)
        val kept = recs.filter { !problems || !troubled(it) || !empty(it) }
        val wrong = if (problems) recs.filter { troubled(it) } else emptyList()
        val clashes = if (problems) later.filter { clashing.contains(it.key()) } else emptyList()
        val shows = LiveLibrary.shows(kept.filter { !on(it) })
        val left = rules.filter { rule -> shows.none { Xtream.fold(it[0].title) == Xtream.fold(rule.title) } }
        val series = shows.filter { s -> s.size > 1 || ruleOf(s[0].title) != null }
        counts[LiveLibrary.ALL] = kept.size
        counts[LiveLibrary.UNSEEN] = kept.count { unseen(it) }
        counts[LiveLibrary.SCHEDULED] = later.size
        counts[LiveLibrary.SERIES] = series.size + left.size
        counts[LiveLibrary.PROBLEMS] = wrong.size + clashes.size
        val s = arrayListOf(LiveLibrary.ALL)
        if (remembers) s.add(LiveLibrary.UNSEEN)
        s.add(LiveLibrary.SCHEDULED)
        s.add(LiveLibrary.SERIES)
        if (counts[LiveLibrary.PROBLEMS] > 0) s.add(LiveLibrary.PROBLEMS)
        sections = s
        if (!sections.contains(section)) section = LiveLibrary.ALL
        val now = System.currentTimeMillis()
        val out: MutableList<Row> = ArrayList()
        fun add(of: List<List<LiveRecordings.Rec>>) {
            for (g in of) out.add(Row("s:" + Xtream.fold(g[0].title).ifEmpty { g[0].id!! }, age(g[0].start, now), g, null, ruleOf(g[0].title)?.takeIf { g.size > 1 || section == LiveLibrary.SERIES }))
        }
        when (section) {
            LiveLibrary.ALL -> {
                for (r in kept) if (on(r)) out.add(Row("r:" + r.id, Ui.tr("Gravando agora", "Recording now"), listOf(r)))
                add(shows)
            }
            LiveLibrary.UNSEEN -> add(LiveLibrary.shows(kept.filter { unseen(it) }))
            LiveLibrary.SCHEDULED -> for (it in later) out.add(Row(it.key(), Ui.capital(LiveCatchup.comingDay(it.start, now)), emptyList(), it))
            LiveLibrary.SERIES -> {
                add(series)
                for (rule in left) out.add(Row("u:" + rule.key(), Ui.tr("Ainda sem episódios", "No episodes yet"), emptyList(), null, rule))
            }
            else -> {
                for (it in clashes) out.add(Row(it.key(), Ui.tr("Conflitos", "Clashes"), emptyList(), it))
                for (r in wrong) if (empty(r)) out.add(Row("r:" + r.id, Ui.tr("Perdidas", "Missed"), listOf(r)))
                for (r in wrong) if (!empty(r)) out.add(Row("r:" + r.id, Ui.tr("Incompletas", "Incomplete"), listOf(r)))
            }
        }
        val was = rows.getOrNull(at)?.key
        rows = out
        val same = rows.indexOfFirst { it.key == was }
        at = if (same >= 0) same else Math.max(0, Math.min(at, rows.size - 1))
        tops = LiveLibrary.tops(rows.indices.map { headed(it) }, STEP, HEAD)
        if (rows.isEmpty() && column > 0) column = 0
        if (same < 0 && column == 2) column = 1
        if (same < 0) episode = null
        act()
        page.aim(false)
    }

    private fun headed(i: Int): Boolean = i == 0 || rows[i].heading != rows[i - 1].heading

    private fun age(t: Long, now: Long): String = when (LiveLibrary.age(t, now)) {
        LiveLibrary.TODAY -> Ui.tr("Hoje", "Today")
        LiveLibrary.WEEK -> Ui.tr("Nesta semana", "This week")
        else -> Ui.tr("Mais antigas", "Earlier")
    }

    private fun ruleOf(title: String?): LiveSeries.Rule? {
        val t = Xtream.fold(title)
        return if (t.isEmpty()) null else rules.firstOrNull { Xtream.fold(it.title) == t }
    }

    // MARK: - What can be done

    /** The right column's lines for the row in focus. */
    private fun act() {
        val was = acts.getOrNull(act)?.id
        val row = rows.getOrNull(at)
        val one = if (episode == null) null else row?.recs?.firstOrNull { it.id == episode }
        if (one == null) episode = null
        acts = if (row == null) emptyList()
            else if (one != null) forRec(one)
            else if (row.item != null) forItem(row.item)
            else if (row.series) forSeries(row)
            else forRec(row.rec!!)
        val same = acts.indexOfFirst { it.id == was }
        act = if (column == 2 && same >= 0) same else if (column == 2) Math.max(0, Math.min(act, acts.size - 1)) else 0
        if (acts.isEmpty() && column == 2) column = 1
        if (acts.getOrNull(act)?.id != "delete") sure = false
        look(row)
        page.invalidate()
    }

    private fun play(r: LiveRecordings.Rec, fromStart: Boolean = false) {
        dismiss()
        view.playFromRecordings(r, fromStart)
    }

    private fun forSeries(row: Row): List<Act> {
        val out: MutableList<Act> = ArrayList()
        val now = System.currentTimeMillis()
        for (r in row.recs) out.add(Act("e:" + r.id, if (unseen(r)) DOT else "", episodeName(r, now), lasts(r.end - r.start), r) {
            if (empty(r)) inside(r) else play(r)
        })
        val rule = row.rule ?: ruleOf(row.title) ?: return out
        out.add(Act("rule", "close", Ui.tr("Parar de gravar os novos", "Stop recording new ones")) {
            LiveSeries.remove(context, rule)
            view.notices.flash(Ui.tr("Os novos episódios não serão gravados", "New episodes won't be recorded"))
            reload()
        })
        return out
    }

    /** "S1 E6 The Thaw"; without a number or a title in the guide, when it was on. */
    private fun episodeName(r: LiveRecordings.Rec, now: Long): String {
        val e = LiveEpisode.cached(LiveLibrary.episodeLine(r.about))
        val said = if (e == null) "" else LiveMenus.words(e.label().replace(" · ", " "), e.title)
        return said.ifEmpty { day(r.start, now) }
    }

    private fun inside(r: LiveRecordings.Rec) {
        episode = r.id
        act()
        act = 0
        sure = false
    }

    private fun forRec(r: LiveRecordings.Rec): List<Act> {
        val out: MutableList<Act> = ArrayList()
        if (troubled(r)) mend(r, out)
        else if (!empty(r) || on(r) && !r.fetch) {
            val p = place(r)
            if (p != null && !p.watched()) {
                out.add(Act("play", "play", Ui.tr("Continuar", "Resume"), if (on(r)) "" else left(p)) { play(r) })
                out.add(Act("start", "start_over", Ui.tr("Ver do começo", "Play from the start")) { play(r, true) })
            } else out.add(Act("play", "play", if (on(r)) Ui.tr("Ver do começo", "Play from the start") else Ui.tr("Assistir", "Play"), if (on(r)) "" else lasts(r.end - r.start)) { play(r) })
        }
        if (on(r)) out.add(Act("stop", "stop", Ui.tr("Parar de gravar", "Stop recording"), if (r.fetch) "" else Ui.tr("Até ", "Until ") + Ui.time(r.end)) {
            RecordService.stop(context, r.id)
            view.notices.flash(Ui.tr("Gravação parada", "Recording stopped"))
            page.postDelayed({ reload() }, 800)
        })
        if (remembers && !on(r) && !empty(r)) {
            val seen = place(r)?.watched() == true
            out.add(Act("seen", "check", if (seen) Ui.tr("Marcar como não vista", "Mark as not watched") else Ui.tr("Marcar como vista", "Mark as watched")) {
                LiveRecordingPlaces.mark(context, r.id, !seen, r.end - r.start)
                reload()
            })
        }
        if (troubled(r) && empty(r)) return out       // (nothing of it to delete: Remove from this list is the same)
        out.add(Act("delete", "delete", if (sure) Ui.tr("OK de novo para apagar", "OK again to delete") else Ui.tr("Apagar", "Delete"), if (r.size > 0) sizeOf(r.size) else "") { delete(r) })
        return out
    }

    /** Deleted on the second OK: a recording can't be had back. */
    private fun delete(r: LiveRecordings.Rec) {
        if (!sure) {
            sure = true
            act()
            return
        }
        sure = false
        if (on(r)) RecordService.stop(context, r.id)
        val app = context.applicationContext
        Thread({
            LiveRecordings.delete(app, r.id)
            page.post { reload() }
        }, "delete").start()
        view.notices.flash(Ui.tr("Gravação apagada", "Recording deleted"))
    }

    /** What can be done about one that went wrong. */
    private fun mend(r: LiveRecordings.Rec, out: MutableList<Act>) {
        val c = context
        val now = System.currentTimeMillis()
        if (r.showEnd() > now + 60_000 && !r.fetch) out.add(Act("rest", "record", Ui.tr("Gravar o resto", "Record the rest")) {
            dismiss()
            live.recordNow(LiveRecordings.itemOf(r))
        })
        if (LiveRecordings.inCatchup(r.showStart(), r.showEnd(), live.archiveOf(r.ch!!), now)) {
            val have = LiveRecordings.find(c, LiveRecordings.fetchId(r.ch!!.id, r.showStart()))
            if (LiveOptions.missedShows(c) != LiveOptions.MISSED_OFF && (have == null || troubled(have))) out.add(Act("fetch", "history", Ui.tr("Pegar da reprise", "Get it from catch-up")) {
                val it = LiveRecordings.itemOf(r)
                it.ch = live.channelOf(r.ch!!)
                if (r.fetch) LiveRecordings.delete(c, r.id)
                RecordService.fetch(c, it)
                view.notices.flash(Ui.tr("Da reprise, assim que houver um canal livre", "From catch-up, as soon as there's a stream"))
                page.postDelayed({ reload() }, 1200)
            })
            out.add(Act("catchup", "play", Ui.tr("Ver a reprise", "Watch catch-up")) {
                val p = Xtream.Program()
                p.title = r.title
                p.about = r.about
                p.start = r.showStart()
                p.end = r.showEnd()
                dismiss()
                view.guidePage.playPast(live.channelOf(r.ch!!), p)
            })
        }
        addNext("r:" + r.id, out)
        if (!empty(r)) out.add(Act("play", "play", Ui.tr("Assistir o que há", "Watch what there is"), place(r)?.let { if (it.watched()) "" else left(it) } ?: "") { play(r) })
        out.add(Act("dismiss", "check", if (empty(r)) Ui.tr("Tirar desta lista", "Remove from this list") else Ui.tr("Está bem assim", "It's fine as it is")) {
            LiveRecordings.dismiss(c, r.id)
            reload()
        })
    }

    private fun forItem(it: LiveSchedule.Item): List<Act> {
        val c = context
        val out: MutableList<Act> = ArrayList()
        val clash = clashing.contains(it.key())
        if (clash) {
            addNext(it.key(), out, it)
            for (o in against(it).take(3)) {
                if (o is LiveRecordings.Rec) out.add(Act("stop:" + o.id, "stop", Ui.tr("Parar ", "Stop ") + nameOf(o), Ui.tr("Gravando", "Recording")) {
                    RecordService.stop(c, o.id)
                    page.postDelayed({ reload() }, 800)
                })
                else if (o is LiveSchedule.Item) out.add(Act("skip:" + o.key(), "close", Ui.tr("Cancelar ", "Cancel ") + nameOf(o), Ui.time(o.start)) {
                    LiveSchedule.cancel(c, o.key())
                    reload()
                })
            }
        }
        out.add(Act("cancel", "close", if (clash) Ui.tr("Cancelar esta", "Cancel this one") else Ui.tr("Cancelar a gravação", "Cancel the recording")) {
            LiveSchedule.cancel(c, it.key())
            view.notices.flash(Ui.tr("Gravação cancelada", "Recording cancelled"))
            reload()
        })
        val rule = if (it.series == null) null else rules.firstOrNull { r -> r.key() == it.series }
        if (rule != null) out.add(Act("rule", "series", Ui.tr("Parar de gravar a série", "Stop recording the series")) {
            LiveSeries.remove(c, rule)
            view.notices.flash(Ui.tr("Os novos episódios não serão gravados", "New episodes won't be recorded"))
            reload()
        })
        return out
    }

    private fun addNext(key: String, out: MutableList<Act>, instead: LiveSchedule.Item? = null) {
        val next = nexts[key] ?: return
        val ch = next[0] as Xtream.Channel
        val p = next[1] as Xtream.Program
        val c = context
        if (LiveSchedule.has(c, LiveSchedule.RECORD, ch.id, p.start)) return
        out.add(Act("next", "record", Ui.tr("Gravar o próximo", "Record the next showing"), day(p.start, System.currentTimeMillis())) {
            LiveSchedule.add(c, LiveView.item(LiveSchedule.RECORD, ch, p))
            if (instead != null) LiveSchedule.cancel(c, instead.key())      // (in its place: the clash is over)
            view.notices.flash(Ui.tr("Grava às ", "Records at ") + day(p.start, System.currentTimeMillis()))
            reload()
        })
    }

    /** Looks for the next showing of a row with something wrong, once it's been rested on. */
    private fun look(row: Row?) {
        if (row == null) return
        val r = row.rec
        if (!(r != null && !row.series && troubled(r) || row.item != null && clashing.contains(row.item.key()))) return
        if (nexts.containsKey(row.key) || looking.contains(row.key)) return
        val busy = if (row.item == null) emptyList() else against(row.item).mapNotNull { o ->
            if (o is LiveSchedule.Item) longArrayOf(o.start, o.end) else if (o is LiveRecordings.Rec) longArrayOf(o.start, o.end) else null
        }
        page.postDelayed({
            if (rows.getOrNull(at)?.key == row.key && isShowing && looking.add(row.key)) Thread({
                val found = try {
                    nextShowing(row.ch, row.title, busy)
                } catch (e: RuntimeException) {
                    AppLog.w("recordings: " + e.message)
                    null
                }
                page.post {
                    nexts[row.key] = found
                    act()
                }
            }, "next-showing").start()
        }, 400)
    }

    /** What recording `it` clashes with: those on at the same time, now and later. */
    private fun against(it: LiveSchedule.Item): List<Any> {
        val o: MutableList<Any> = ArrayList()
        for (r in recs) if (on(r) && !r.fetch && r.end > it.start) o.add(r)
        for (x in later) if (x.key() != it.key() && x.start < it.end && x.end > it.start) o.add(x)
        return o
    }

    /** The next showing of `title` in the guides that `busy` leaves free (its own channel's first when they start together), or null. Background thread. */
    private fun nextShowing(ch: Xtream.Channel?, title: String, busy: List<LongArray>): Array<Any?>? {
        val c = context
        val from = System.currentTimeMillis() + 60_000
        val key = Xtream.fold(title)
        if (key.isEmpty()) return null
        var best: Array<Any?>? = null
        val own = view.guideShows.programsOf(ch!!)
        if (own != null) for (p in own) {
            if (LiveLibrary.free(p.start, p.end, from, busy) && Xtream.fold(p.title) == key && (best == null || p.start < (best[1] as Xtream.Program).start)) best = arrayOf(ch, p)
        }
        if (LiveOptions.fullGuide(c)) {
            val l = Xtream.saved(c)
            for (f in LiveNames.find(c, LiveNames.of(c, key), from, from + 7 * 24 * 3600_000L, 60)) {
                if (f.epg == null || !LiveLibrary.free(f.start, f.end, from, busy) || Xtream.fold(f.title) != key || best != null && f.start >= (best[1] as Xtream.Program).start || l == null) continue
                for (x in l.all()) {
                    if (x.epg == null || !x.epg.equals(f.epg, ignoreCase = true)) continue
                    val p = Xtream.Program()
                    p.title = f.title!!
                    p.start = f.start
                    p.end = f.end
                    best = arrayOf(x, p)
                    break
                }
            }
        }
        return best
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (leaving()) return true
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down && !e.isCanceled) back()
            return true
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            // OK acts when let go; held, what else can be done.
            if (down) {
                if (e.repeatCount == 0) {
                    okDown = true
                    okHeld = false
                } else if (okDown && !okHeld) {
                    okHeld = true
                    into()
                }
            } else {
                val acted = okDown && !okHeld && !e.isCanceled
                okHeld = false
                okDown = false
                if (acted) pick()
            }
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (!down) return true
        when (code) {
            KeyEvent.KEYCODE_MENU -> into()
            KeyEvent.KEYCODE_DPAD_UP -> move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> move(1)
            KeyEvent.KEYCODE_CHANNEL_UP -> move(-PAGE)
            KeyEvent.KEYCODE_CHANNEL_DOWN -> move(PAGE)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (column == 2) out() else if (column == 1) column = 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> into()
            else -> return true
        }
        moved()
        return true
    }

    private fun moved() {
        page.aim(false)
        LiveSpeech.say(page, said())
    }

    private fun move(by: Int) {
        if (nothing()) return
        when (column) {
            0 -> {
                val to = Math.max(0, Math.min(sections.size - 1, sections.indexOf(section) + by))
                if (sections[to] == section) return
                section = sections[to]
                at = 0
                rows = emptyList()
                arrange()
                page.settleList()
            }
            1 -> {
                val to = Math.max(0, Math.min(rows.size - 1, at + by))
                if (to == at) return
                at = to
                episode = null
                act()
            }
            else -> {
                act = Math.max(0, Math.min(acts.size - 1, act + by))
                if (sure) {
                    sure = false
                    act()
                }
            }
        }
    }

    /** ▶, held OK or Menu: a column on; on an episode, what can be done with it. */
    private fun into() {
        if (nothing()) return
        if (column == 0) {
            if (rows.isNotEmpty()) column = 1
        } else if (column == 1) {
            if (acts.isNotEmpty()) {
                column = 2
                act = 0
            }
        } else if (episode == null) {
            val r = acts.getOrNull(act)?.rec ?: return
            inside(r)
        }
        moved()
    }

    /** A step back in the right column: from an episode's choices to the episodes, then to the list. */
    private fun out() {
        sure = false
        val was = episode
        if (was != null) {
            episode = null
            act()
            act = Math.max(0, acts.indexOfFirst { it.id == "e:$was" })
        } else {
            column = 1
            act()
        }
    }

    private fun back() {
        if (column == 2) {
            out()
            moved()
        } else dismiss()
    }

    private fun pick() {
        if (nothing()) {       // to the guide, to pick something
            dismiss()
            view.guidePage.openGuide(view.playCat)
            return
        }
        if (column == 0) {
            into()
            return
        }
        if (column == 2) {
            acts.getOrNull(act)?.run?.invoke()
            if (!leaving()) moved()
            return
        }
        val row = rows.getOrNull(at) ?: return
        val r = row.rec
        // One that can be played plays; a series, one set for later or with something wrong: what there is to pick.
        if (r != null && !row.series && !empty(r) && section != LiveLibrary.PROBLEMS) play(r) else into()
    }

    /** What's in focus, as TalkBack says it. */
    private fun said(): String {
        if (nothing()) return openGuide()
        if (column == 0) return LiveSpeech.join(nameOfSection(section), counts[section].toString())
        if (column == 2) return acts.getOrNull(act)?.let { LiveSpeech.join(it.label, it.value, if (it.icon == DOT) Ui.tr("não vista", "not watched") else "") } ?: ""
        val row = rows.getOrNull(at) ?: return ""
        return LiveSpeech.join(titleOf(row), subOf(row, System.currentTimeMillis()), if (row.rec?.let { on(it) } == true) Ui.tr("gravando", "recording") else markOf(row).words)
    }

    // MARK: - Words

    /** The empty page's button. */
    private fun openGuide(): String = Ui.tr("Abrir o guia de TV", "Open the TV guide")

    private fun nameOfSection(s: Int): String = when (s) {
        LiveLibrary.ALL -> Ui.tr("Todas", "All")
        LiveLibrary.UNSEEN -> Ui.tr("Não vistas", "Not watched")
        LiveLibrary.SCHEDULED -> Ui.tr("Marcadas", "Scheduled")
        LiveLibrary.SERIES -> Ui.tr("Séries", "Series")
        else -> Ui.tr("Problemas", "Problems")
    }

    private fun titleOf(row: Row): String = row.title.ifEmpty { view.nameWithCountry(row.ch) ?: "" }

    /** "Today, 2:15 PM", "Thu, 8:00 PM", "18 Dec, 8:00 PM", as near as it needs. */
    private fun day(t: Long, now: Long): String {
        val days = LiveCatchup.daysAgo(t, now)
        val d = if (days in 0..6) LiveCatchup.dayName(t, now) else if (days == -1) LiveCatchup.comingDay(t, now)
            else SimpleDateFormat(if (days < 0 && days > -7) "EEE" else "d MMM", Ui.locale()).format(Date(t))
        return Ui.capital(d) + ", " + Ui.time(t)
    }

    private fun lasts(ms: Long): String {
        val min = Math.max(1L, Math.round(ms / 60_000.0))
        return if (min >= 60) (min / 60).toString() + Ui.hr() + (if (min % 60 > 0) " " + min % 60 + Ui.min() else "") else min.toString() + Ui.min()
    }

    private fun left(p: LiveRecordingPlaces.Place): String = LiveView.minutesLeft(Math.max(1L, Math.round(p.left() / 60_000.0)).toInt())

    private fun episodes(n: Int): String = n.toString() + (if (n == 1) Ui.tr(" episódio", " episode") else Ui.tr(" episódios", " episodes"))

    /** A row's second line. */
    private fun subOf(row: Row, now: Long): String {
        val name = view.nameWithCountry(row.ch) ?: ""
        if (row.item != null) return Ui.time(row.item.start) + "  ·  " + name
        val r = row.rec ?: return name
        if (row.recs.size > 1) return episodes(row.recs.size) + "  ·  " + name
        if (on(r) && r.fetch) return Ui.tr("Da reprise", "From catch-up") + "  ·  " + name
        if (on(r)) return Ui.tr("Até ", "Until ") + Ui.time(r.end)
        if (section == LiveLibrary.PROBLEMS) return day(r.showStart(), now) + "  ·  " + name
        return lasts(r.end - r.start) + "  ·  " + name
    }

    /** What's at a row's right: words, plain or on a color, over a bar (−1: none). */
    private class Mark(@JvmField val words: String, @JvmField val color: Int = 0, @JvmField val bar: Float = -1f)

    private fun markOf(row: Row): Mark {
        val it = row.item
        if (it != null) {
            if (clashing.contains(it.key())) return Mark(Ui.tr("Conflito", "Clash"), AMBER)
            return Mark(if (it.series != null) Ui.tr("Série", "Series") else lasts(it.end - it.start))
        }
        val r = row.rec ?: return Mark("")
        if (row.recs.size > 1) {
            val n = row.recs.count { x -> unseen(x) }
            if (n > 0) return Mark(n.toString() + (if (n == 1) Ui.tr(" nova", " new") else Ui.tr(" novas", " new")), PLAIN)
            return Mark(if (remembers && row.recs.all { x -> place(x)?.watched() == true }) Ui.tr("Vistas", "Watched") else "")
        }
        val whole = Math.max(1L, r.end - r.start).toFloat()
        if (on(r) && r.fetch) return if (r.waiting) Mark(Ui.tr("Esperando", "Waiting")) else Mark(Math.min(99L, 100 * r.got / whole.toLong()).toString() + "%", 0, r.got / whole)
        if (on(r)) return Mark("REC", LiveTheme.REC, (System.currentTimeMillis() - r.start) / whole)
        if (LiveRecordings.trouble(r)) {
            if (empty(r)) return Mark(Ui.tr("Perdida", "Missed"), LiveTheme.REC)
            if (r.missing() > LiveRecordings.GAPS_MATTER_MS) return Mark("−" + much(r), AMBER)
            return Mark(Ui.tr("Incompleta", "Incomplete"), AMBER)
        }
        val p = place(r) ?: return Mark("")
        return if (p.watched()) Mark(Ui.tr("Vista", "Watched")) else Mark(left(p), 0, p.at / p.length.toFloat())
    }

    private fun nameOf(o: Any): String {
        if (o is LiveRecordings.Rec) return LiveStreams.name(o) ?: ""
        val it = o as LiveSchedule.Item
        return it.title.ifEmpty { it.ch!!.name ?: "" }
    }

    private fun much(r: LiveRecordings.Rec): String {
        val sec = r.missing() / 1000
        return if (sec < 60) "$sec s" else Math.round(sec / 60.0).toString() + Ui.min()
    }

    /** "The TV was off", "Stopped 2 times, missing 4 min". */
    private fun whatHappened(r: LiveRecordings.Rec): String {
        val s = StringBuilder()
        if (r.why.isNotEmpty()) s.append(Ui.capital(r.why)).append('.')
        if (r.missing() > LiveRecordings.GAPS_MATTER_MS) s.append(if (s.isEmpty()) "" else " ")
            .append(if (r.gaps.size == 1) Ui.tr("Parou uma vez, faltam ", "Stopped once, missing ")
                else Ui.tr("Parou ", "Stopped ") + r.gaps.size + Ui.tr(" vezes, faltam ", " times, missing ")).append(much(r)).append('.')
        return s.toString()
    }

    private fun sizeOf(bytes: Long): String {
        if (bytes >= 1_000_000_000L) return String.format(Ui.locale(), "%.1f GB", bytes / 1e9)
        return Math.max(1L, bytes / 1_000_000).toString() + " MB"
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private var k = 0f
        private val r = RectF()
        private val box = RectF()
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val show = Xtream.Program()
        private val appear = Spring.enter()
        private val navPlate = Spring.select()
        private val plate = Spring.select()
        private val listScroll = Spring.scroll()
        private val actPlate = Spring.select()
        private val actScroll = Spring.scroll()
        private val onNav = Spring.select()
        private val onList = Spring.select(1f)
        private val onActs = Spring.select()
        private val about = Spring.enter(1f)
        private val springs = arrayOf(navPlate, plate, listScroll, actPlate, actScroll, onNav, onList, onActs, about)
        private var aboutKey = ""
        private var last = 0L
        private var stampAt = 0L
        private var stampSeen = 0L
        private var artMissing = false

        private var ready = false
        private lateinit var head: Paint
        private lateinit var headCount: Paint
        private lateinit var nav: Paint
        private lateinit var navCount: Paint
        private lateinit var group: Paint
        private lateinit var title: Paint
        private lateinit var sub: Paint
        private lateinit var side: Paint
        private lateinit var pill: Paint
        private lateinit var big: Paint
        private lateinit var meta: Paint
        private lateinit var metaBold: Paint
        private lateinit var label: Paint
        private lateinit var value: Paint
        private lateinit var room: Paint
        private lateinit var roomSub: Paint
        private lateinit var button: Paint
        private lateinit var story: TextPaint
        private var storyFor = ""
        private var storyIs: StaticLayout? = null

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            head = Ui.text(Ui.displaySemibold, 40 * k, LiveTheme.fg())
            headCount = Ui.numbers(Ui.medium, 26 * k, LiveTheme.fg2())
            headCount.textAlign = Paint.Align.RIGHT
            nav = Ui.text(Ui.semibold, 28 * k, -1)
            navCount = Ui.numbers(Ui.medium, 24 * k, -1)
            navCount.textAlign = Paint.Align.RIGHT
            group = Ui.text(Ui.semibold, 25 * k, LiveTheme.fg2())
            title = Ui.text(Ui.semibold, 29 * k, -1)
            sub = Ui.numbers(Ui.medium, 25 * k, -1)
            side = Ui.numbers(Ui.medium, 24 * k, -1)
            side.textAlign = Paint.Align.RIGHT
            pill = Ui.numbers(Ui.semibold, 23 * k, -1)
            big = Ui.text(Ui.displaySemibold, 44 * k, LiveTheme.fg())
            meta = Ui.numbers(Ui.medium, 26 * k, LiveTheme.fg2())
            metaBold = Ui.numbers(Ui.semibold, 26 * k, LiveTheme.fg())
            label = Ui.text(Ui.semibold, 28 * k, -1)
            value = Ui.numbers(Ui.medium, 25 * k, -1)
            value.textAlign = Paint.Align.RIGHT
            room = Ui.numbers(Ui.semibold, 26 * k, LiveTheme.fg())
            roomSub = Ui.numbers(Ui.medium, 24 * k, LiveTheme.fg2())
            button = Ui.text(Ui.semibold, 28 * k, LiveTheme.ink)
            story = TextPaint(Ui.text(Ui.regular, 26 * k, LiveTheme.fg2()))
            storyIs = null
            ready = true
            settle()
        }

        private fun x0(): Float = LiveTheme.edge()
        private fun listLeft(): Float = x0() + NAV + NAV_GAP
        private fun sideLeft(): Float = LiveTheme.right() - SIDE
        private fun listRight(): Float = sideLeft() - SIDE_GAP
        /** The right column's lines: under the words, which take more in larger text; a heading over episodes and ways out. */
        private fun actsTop(): Float = TOP + PICTURE + 24 + 232 * Ui.grown()
        private fun actRows(): Int = Math.max(1, ((1080 - 40 - actsTop()) / ACT).toInt())

        /** The springs to the focus. */
        fun aim(snap: Boolean) {
            navPlate.target = Math.max(0, sections.indexOf(section)) * NAV_STEP
            plate.target = tops.getOrElse(at) { 0f }
            val over = if (rows.isNotEmpty() && headed(at)) HEAD else 0f
            listScroll.target = LiveListRules.scrollTo(plate.target - over, plate.target + ROW, listScroll.target, 1080 - ROWS, tops[tops.size - 1] + 30, ROW)
            actPlate.target = act.toFloat()
            var top = actScroll.target.toInt()
            if (act < top) top = act
            if (act >= top + actRows()) top = act - actRows() + 1
            actScroll.target = Math.max(0, Math.min(top, acts.size - 1)).toFloat()
            onNav.target = if (column == 0) 1f else 0f
            onList.target = if (column == 1) 1f else 0f
            onActs.target = if (column == 2) 1f else 0f
            if (snap) for (s in springs) s.snap(s.target)
            invalidate()
        }

        fun settle() = aim(true)

        /** Another place's recordings: they're there at once, from their top. */
        fun settleList() {
            plate.snap(tops.getOrElse(at) { 0f })
            listScroll.target = 0f
            listScroll.snap(0f)
        }

        override fun onDraw(c: Canvas) {
            if (!ready) return
            val up = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (up - last) / 1000f)
            last = up
            Spring.aimed = false
            var moving = appear.step(dt)
            for (s in springs) moving = s.step(dt) || moving
            artMissing = false
            val a = Ui.clamp(appear.value)
            LiveTheme.background(c, width, height, a)
            val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), Math.round(255 * a)) else c.save()
            c.translate(0f, (1 - a) * 30 * k)
            if (nothing()) drawNothing(c)
            else {
                drawNav(c)
                drawRows(c)
                rows.getOrNull(at)?.let { drawSide(c, it) }
            }
            c.restoreToCount(save)
            // Another process records: what it says, about every two seconds.
            if (up - stampAt >= 2000) {
                stampAt = up
                val stamp = LiveRecordings.stamp(context) * 31 + LiveSchedule.stamp(context)
                if (stampSeen != 0L && stamp != stampSeen) post { reload() }
                stampSeen = stamp
            }
            if (moving || Spring.aimed) postInvalidateOnAnimation()
            else {
                last = 0
                postInvalidateDelayed(if (artMissing) 300 else 1000)
            }
        }

        private fun drawNothing(c: Canvas) {
            c.drawText(Ui.tr("Gravações", "Recordings"), (x0() + 22) * k, HEAD_Y * k + Ui.halfCap(head), head)
            val mid = width / 2f
            val top = height * 0.36f
            val g = Ui.grown()
            Symbols.draw(context, c, "recordings", mid, top, 72 * k, LiveTheme.fg2())
            val none = Ui.tr("Nenhuma gravação ainda.", "No recordings yet.")
            c.drawText(none, mid - big.measureText(none) / 2, top + 104 * k * g, big)
            val how = Ui.tr("No guia, aperte OK num programa e escolha Gravar; ou o botão vermelho do player.",
                "In the guide, press OK on a show and choose Record; or the player's red button.")
            val hw = Math.min(meta.measureText(how), width - 2 * x0() * k)
            meta.color = LiveTheme.fg2()
            Marquee.line(c, how, mid - hw / 2, top + 158 * k * g, hw + 1, meta, k, true, this)
            val go = openGuide()
            val gw = button.measureText(go)
            val bh = 76 * k * g
            val by = top + 208 * k * g
            val round = LiveTheme.button(bh, 18 * k * LiveTheme.rounding())
            fill.color = LiveTheme.tile
            c.drawRoundRect(mid - gw / 2 - 40 * k, by, mid + gw / 2 + 40 * k, by + bh, round, round, fill)
            c.drawText(go, mid - gw / 2, by + bh / 2 + Ui.halfCap(button), button)
        }

        /** What the focus is on: the theme's tile as far as the column has it, else a soft one that stays. */
        private fun drawPlate(c: Canvas, at: RectF, round: Float, on: Float) {
            fill.color = LiveTheme.pg(0x24FFFFFF)
            if (on < 1f) c.drawRoundRect(at, round, round, fill)
            fill.color = Ui.alpha(LiveTheme.tile, on)
            if (on > 0f) c.drawRoundRect(at, round, round, fill)
        }

        private fun bar(c: Canvas, x: Float, y: Float, w: Float, part: Float, ink: Int, done: Int) {
            fill.color = Ui.alpha(ink, 0.22f)
            c.drawRoundRect(x, y, x + w, y + 6 * k, 3 * k, 3 * k, fill)
            fill.color = done
            c.drawRoundRect(x, y, x + Math.max(6 * k, w * Ui.clamp(part)), y + 6 * k, 3 * k, 3 * k, fill)
        }

        private fun drawNav(c: Canvas) {
            val x = x0() * k
            val x1 = (x0() + NAV) * k
            Marquee.line(c, Ui.tr("Gravações", "Recordings"), x + 22 * k, HEAD_Y * k + Ui.halfCap(head), x1 - x - 30 * k, head, k, false, this)
            val on = Ui.clamp(onNav.value)
            r.set(x, (NAV_TOP + navPlate.value) * k, x1, (NAV_TOP + navPlate.value + NAV_ROW) * k)
            drawPlate(c, r, LiveTheme.button(r.height(), LiveTheme.rowRound(k, 20f)).coerceAtMost(LiveTheme.rowRound(k, 20f)), on)
            // The names in one size, a little smaller where larger text or a longer language wouldn't fit.
            val size = nav.textSize
            val room0 = x1 - 36 * k - x - 70 * k
            nav.textSize = size * sections.minOf { s -> fit(nav, nameOfSection(s), room0 - navCount.measureText(if (counts[s] == 0) "" else counts[s].toString())) }
            for ((i, s) in sections.withIndex()) {
                val y = NAV_TOP + i * NAV_STEP
                val near = Ui.clamp(1 - Math.abs(navPlate.value - i * NAV_STEP) / NAV_STEP) * on
                val ink = LiveTheme.onTile(LiveTheme.fg(), near)
                val cy = (y + NAV_ROW / 2) * k
                nav.color = ink
                navCount.color = if (near > 0.5f) LiveTheme.inkSoft() else LiveTheme.fg2()
                if (s == LiveLibrary.UNSEEN) {
                    fill.color = ink
                    c.drawCircle(x + 37 * k, cy, 7 * k, fill)
                } else Symbols.draw(context, c, when (s) {
                    LiveLibrary.ALL -> "recordings"
                    LiveLibrary.SCHEDULED -> "schedule"
                    LiveLibrary.SERIES -> "series"
                    else -> "info"
                }, x + 37 * k, cy, 27 * k, ink)
                val n = if (counts[s] == 0) "" else counts[s].toString()
                c.drawText(n, x1 - 22 * k, cy + Ui.halfCap(navCount), navCount)
                Marquee.line(c, nameOfSection(s), x + 70 * k, cy + Ui.halfCap(nav), x1 - 36 * k - navCount.measureText(n) - x - 70 * k, nav, k, s == section && column == 0, this)
            }
            nav.textSize = size
            // How much more fits, at the foot.
            val g = Ui.grown()
            val low = free < 2_000_000_000L
            val hours = free / perHour.toDouble()
            val words = if (hours < 1) Ui.tr("Menos de 1 hora livre", "Under 1 hour left")
                else Ui.tr("Cerca de ", "About ") + Math.round(hours) + (if (Math.round(hours) == 1L) Ui.tr(" hora livre", " hour left") else Ui.tr(" horas livres", " hours left"))
            val foot = 1080 - 64f
            val wide = x1 - x - 44 * k
            Marquee.line(c, sizeOf(free) + Ui.tr(" livres", " free"), x + 22 * k, foot * k, wide, roomSub, k, true, this)
            bar(c, x + 22 * k, (foot - 44 * g) * k, wide, used / Math.max(1L, used + free).toFloat(), LiveTheme.fg(), if (low) AMBER else LiveTheme.fg())
            val roomSize = room.textSize
            room.textSize = roomSize * fit(room, words, wide)
            Marquee.line(c, words, x + 22 * k, (foot - 62 * g) * k, wide, room, k, true, this)
            room.textSize = roomSize
        }

        /** How much smaller `text` has to be for `wide` (1: it fits; never under 0.7, from where on it scrolls). */
        private fun fit(p: Paint, text: String, wide: Float): Float = Ui.clamp(wide / Math.max(1f, p.measureText(text) + 1)).coerceAtLeast(0.7f)

        private fun drawRows(c: Canvas) {
            val x = listLeft()
            val x1 = listRight()
            val n = counts[section]
            val count = n.toString() + when (section) {
                LiveLibrary.SCHEDULED -> if (n == 1) Ui.tr(" marcada", " scheduled") else Ui.tr(" marcadas", " scheduled")
                LiveLibrary.SERIES -> Ui.tr(" séries", " series")
                LiveLibrary.PROBLEMS -> if (n == 1) Ui.tr(" problema", " problem") else Ui.tr(" problemas", " problems")
                else -> " " + (if (n == 1) Ui.tr("gravação", "recording") else Ui.tr("gravações", "recordings"))
            }
            c.drawText(count, (x1 - 12) * k, HEAD_Y * k + Ui.halfCap(headCount), headCount)
            Marquee.line(c, nameOfSection(section), (x + 12) * k, HEAD_Y * k + Ui.halfCap(head), (x1 - x - 48) * k - headCount.measureText(count), head, k, false, this)
            if (rows.isEmpty()) {
                val words = when (section) {
                    LiveLibrary.UNSEEN -> Ui.tr("Você já viu todas.", "You've watched them all.")
                    LiveLibrary.SCHEDULED -> Ui.tr("Nada marcado. No guia, aperte OK num programa e escolha Gravar.", "Nothing set. In the guide, press OK on a show and choose Record.")
                    LiveLibrary.SERIES -> Ui.tr("Os programas com vários episódios gravados aparecem aqui.", "Shows with several episodes recorded show up here.")
                    else -> Ui.tr("Nenhuma gravação ainda.", "No recordings yet.")
                }
                meta.color = LiveTheme.fg2()
                Marquee.line(c, words, (x + 12) * k, (ROWS + 50) * k, (x1 - x - 24) * k, meta, k, true, this)
                return
            }
            c.save()
            c.clipRect(0f, (ROWS - 4) * k, (x1 + 10) * k, height.toFloat())
            val y0 = ROWS - listScroll.value
            val on = Ui.clamp(onList.value)
            if (column > 0 || on > 0.01f) {
                r.set(x * k, (y0 + plate.value) * k, x1 * k, (y0 + plate.value + ROW) * k)
                drawPlate(c, r, LiveTheme.rowRound(k, 26f), on)
            }
            val now = System.currentTimeMillis()
            for (i in rows.indices) {
                val y = y0 + tops[i]
                if (y > 1080 + HEAD || y + ROW < ROWS - HEAD) continue
                if (headed(i)) Marquee.line(c, rows[i].heading, (x + 20) * k, (y - 16) * k, (x1 - x - 40) * k, group, k, false, this)
                drawRow(c, rows[i], x, y, x1, Ui.clamp(1 - Math.abs(plate.value - tops[i]) / STEP) * on, i == at && column == 1, now)
            }
            c.restore()
        }

        private fun drawRow(c: Canvas, row: Row, x: Float, y: Float, x1: Float, near: Float, reads: Boolean, now: Long) {
            val ink = LiveTheme.onTile(LiveTheme.fg(), near)
            val quiet = if (near > 0.5f) LiveTheme.inkSoft() else LiveTheme.fg2()
            val mid = (y + ROW / 2) * k
            box.set((x + 14) * k, mid - ART_H / 2 * k, (x + 14 + ART_W) * k, mid + ART_H / 2 * k)
            picture(c, row, box, 14 * k * LiveTheme.rounding())
            var end = (x1 - 24) * k
            val m = markOf(row)
            if (m.words.isNotEmpty()) {
                val barred = m.bar >= 0
                val my = if (barred) mid - 14 * k else mid
                var wide: Float
                if (m.color != 0) {
                    wide = pill.measureText(m.words) + 24 * k
                    val high = 38 * k * Ui.grown()
                    val color = if (m.color == PLAIN) ink else m.color
                    val round = LiveTheme.button(high, 9 * k * LiveTheme.rounding()).coerceAtMost(9 * k)
                    fill.color = color
                    c.drawRoundRect(end - wide, my - high / 2, end, my + high / 2, round, round, fill)
                    pill.color = if (light(color)) 0xFF141D21.toInt() else 0xFFFFFFFF.toInt()
                    c.drawText(m.words, end - wide + 12 * k, my + Ui.halfCap(pill), pill)
                } else {
                    wide = side.measureText(m.words)
                    side.color = quiet
                    c.drawText(m.words, end, my + Ui.halfCap(side), side)
                }
                if (barred) {
                    val bw = 120 * k
                    bar(c, end - bw, mid + 19 * k * Ui.grown(), bw, m.bar, ink, if (near > 0.5f && !LiveTheme.redFocus()) LiveTheme.accent else ink)
                    wide = Math.max(wide, bw)
                }
                end -= wide + 22 * k
            }
            val tx = (x + 14 + ART_W + 22) * k
            title.color = ink
            sub.color = quiet
            Marquee.line(c, titleOf(row), tx, mid - 8 * k, end - tx, title, k, reads, this)
            Marquee.line(c, subOf(row, now), tx, mid + 10 * k + 20 * k * Ui.grown(), end - tx, sub, k, reads, this)
        }

        private fun light(color: Int): Boolean =
            0.299 * (color shr 16 and 0xFF) + 0.587 * (color shr 8 and 0xFF) + 0.114 * (color and 0xFF) > 140

        /** The show's picture filling `at`, else its channel's logo on a card. */
        private fun picture(c: Canvas, row: Row, at: RectF, round: Float) {
            show.title = row.title
            show.icon = ""
            val art: Bitmap? = if (row.title.isEmpty()) null else view.artOf(show)
            if (art != null) {
                view.drawCropped(c, art, at, round)
                return
            }
            artMissing = true
            fill.color = LiveTheme.card
            c.drawRoundRect(at, round, round, fill)
            val ch = row.ch ?: return
            r.set(at)
            r.inset(at.width() * 0.22f, at.height() * 0.24f)
            view.drawLogoBare(c, ch, r, 1f, false, false)
        }

        // The one in focus

        private fun drawSide(c: Canvas, row: Row) {
            val x = sideLeft() * k
            box.set(x, TOP * k, x + SIDE * k, (TOP + PICTURE) * k)
            picture(c, row, box, 22 * k * LiveTheme.rounding())
            val focused = if (episode != null) row.recs.firstOrNull { it.id == episode } else if (column == 2) acts.getOrNull(act)?.rec else null
            val key = row.key + (focused?.id ?: "")
            if (key != aboutKey) {
                aboutKey = key
                about.snap(0f)
                about.target = 1f
            }
            val a = Ui.clamp(about.value)
            val save = if (a < 0.995f) c.saveLayerAlpha(x, box.bottom, width.toFloat(), height.toFloat(), Math.round(255 * a)) else c.save()
            drawAbout(c, row, focused)
            c.restoreToCount(save)
            if (acts.isEmpty()) return
            val y1 = actsTop()
            val r0 = row.rec
            val over = if (acts[0].rec != null) Ui.tr("Episódios", "Episodes")
                else if (episode == null && (row.item != null && clashing.contains(row.item.key()) || r0 != null && !row.series && troubled(r0))) Ui.tr("O que dá para fazer", "What you can do")
                else ""
            if (over.isNotEmpty()) c.drawText(over, x + 8 * k, (y1 - 16) * k, group)
            c.save()
            c.clipRect(x - 20 * k, (y1 - 4) * k, width.toFloat(), height.toFloat())
            val on = Ui.clamp(onActs.value)
            val y0 = y1 - actScroll.value * ACT
            if (on > 0f) {
                r.set(x - 12 * k, (y0 + actPlate.value * ACT) * k, x + SIDE * k, (y0 + actPlate.value * ACT + ACT) * k)
                fill.color = Ui.alpha(LiveTheme.tile, on)
                c.drawRoundRect(r, LiveTheme.rowRound(k, 22f), LiveTheme.rowRound(k, 22f), fill)
            }
            for (i in acts.indices) {
                val y = y0 + i * ACT
                if (y > 1080 || y + ACT < y1 - ACT) continue
                if (y + ACT > 1080 + 30 && column != 2) break       // (no half line at the foot of a column that isn't in use)
                drawAct(c, acts[i], x, y, Ui.clamp(1 - Math.abs(actPlate.value - i)) * on, i == act && column == 2)
            }
            c.restore()
        }

        private fun drawAct(c: Canvas, a: Act, x: Float, y: Float, near: Float, reads: Boolean) {
            val ink = LiveTheme.onTile(LiveTheme.fg(), near)
            val cy = (y + ACT / 2) * k
            var tx = x + 8 * k
            if (a.icon == DOT) {
                fill.color = ink
                c.drawCircle(tx + 15 * k, cy, 6 * k, fill)
            } else if (a.icon.isNotEmpty()) Symbols.draw(context, c, a.icon, tx + 15 * k, cy, 27 * k, ink)
            tx += 50 * k
            var end = x + (SIDE - 24) * k
            if (a.rec != null && reads) {       // ▶: what else can be done with it
                Symbols.draw(context, c, "chevron_right", end - 8 * k, cy, 24 * k, ink)
                end -= 34 * k
            }
            if (a.value.isNotEmpty()) {
                value.color = if (near > 0.5f) LiveTheme.inkSoft() else LiveTheme.fg2()
                c.drawText(a.value, end, cy + Ui.halfCap(value), value)
                end -= value.measureText(a.value) + 20 * k
            }
            label.color = ink
            Marquee.line(c, a.label, tx, cy + Ui.halfCap(label), end - tx, label, k, reads, this)
        }

        /** The title, a line of when and how long with its badges, two of what it's about (or of what went wrong). */
        private fun drawAbout(c: Canvas, row: Row, focused: LiveRecordings.Rec?) {
            val g = Ui.grown()
            val now = System.currentTimeMillis()
            val x = (sideLeft() + 8) * k
            val wide = (SIDE - 16) * k
            val base = (TOP + PICTURE + 24 + 40 * g) * k
            val name = titleOf(row)
            val size = big.textSize
            big.textSize = size * Math.max(0.72f, Math.min(1f, wide / Math.max(1f, big.measureText(name) + 1)))
            Marquee.line(c, name, x, base, wide, big, k, true, this)
            big.textSize = size
            val y = base + 48 * k * g
            val one = focused ?: if (row.recs.size == 1 && row.rule == null) row.rec else null
            val any = one ?: row.rec
            val words = any?.about ?: row.item?.about ?: ""
            val line = LiveLibrary.episodeLine(words)
            val ep = if (one == null && row.item == null) null else LiveEpisode.cached(line)
            var tx = x
            val number = ep?.label()?.replace(" · ", " ") ?: ""
            if (number.isNotEmpty()) {
                c.drawText(number, tx, y, metaBold)
                tx += metaBold.measureText(number) + 14 * k
            }
            show.title = row.title
            show.about = words
            val badges = ArrayList<String>()
            val age = if (row.title.isEmpty()) 0 else LiveTmdb.rating(context, show, null)
            if (age > 0) badges.add(LiveRating.label(age, true))
            view.badgeOf(row.ch)?.let { if (it.isNotEmpty()) badges.add(it) }
            var bw = 0f
            for (b in badges) bw += LiveBadge.width(b, meta, k)
            val it = row.item
            val said = if (one != null) day(one.start, now) + "  ·  " + lasts(one.end - one.start)
                else if (it != null) day(it.start, now) + "  ·  " + lasts(it.end - it.start)
                else (if (row.recs.isEmpty()) "" else episodes(row.recs.size)) +
                    (if (ruleOf(row.title) == null) "" else (if (row.recs.isEmpty()) "" else "  ·  ") + (if (ruleOf(row.title)!!.newOnly) Ui.tr("Grava os episódios novos", "Records new episodes") else Ui.tr("Grava todos os episódios", "Records every episode")))
            meta.color = LiveTheme.fg2()
            tx += Marquee.line(c, said, tx, y, wide - (tx - x) - bw, meta, k, true, this)
            meta.color = LiveTheme.fg()
            for (b in badges) tx = LiveBadge.drawInline(c, b, tx + 12 * k, y, meta, k)
            val clash = it != null && clashing.contains(it.key())
            val plain = LiveNames.about(context, row.title, LiveEpisode.aboutWithout(words, line)) ?: ""
            val part = ep?.title ?: ""
            val text = if (clash) Ui.tr("Sem canal livre junto com: ", "No stream to spare with: ") + against(it!!).joinToString(", ") { o -> nameOf(o) }
                else if (one != null && troubled(one)) whatHappened(one)
                else if (part.isEmpty()) plain else if (plain.isEmpty()) part else "$part  ·  $plain"
            if (text.isEmpty()) return
            if (storyIs == null || storyFor != text) {
                storyFor = text
                storyIs = StaticLayout.Builder.obtain(text, 0, text.length, story, Math.round(wide)).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, 1.12f).setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
            }
            c.save()
            c.translate(x, y + 20 * k * g)
            storyIs!!.draw(c)
            c.restore()
        }
    }

    companion object {
        /** In px of 1920, as the channel list's columns. */
        private const val NAV = 312f
        private const val NAV_GAP = 28f
        private const val NAV_TOP = 140f
        private const val NAV_ROW = 66f
        private const val NAV_STEP = 70f
        private const val SIDE = 664f
        private const val SIDE_GAP = 40f
        private const val TOP = 60f
        private const val PICTURE = SIDE * 9 / 16
        private const val HEAD_Y = 92f
        private const val ROWS = 124f
        private const val ROW = 116f
        private const val STEP = 120f
        private const val HEAD = 58f
        private const val ART_W = 164f
        private const val ART_H = 92f
        private const val ACT = 68f
        /** Channel up / down: this many rows. */
        private const val PAGE = 6

        private const val AMBER = 0xFFFFB84D.toInt()
        /** A mark in the text's own color. */
        private const val PLAIN = 1
        /** For an icon: the dot of one not watched. */
        private const val DOT = "•"
    }
}
