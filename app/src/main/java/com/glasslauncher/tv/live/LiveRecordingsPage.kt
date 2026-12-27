package com.glasslauncher.tv.live

import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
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
 * Recordings, a page of their own (YouTube TV's library, Apple TV's rows): the ones recording now, those recorded,
 * those set for later (one by one, or every episode), as rows of tiles with each show's picture, its day and time,
 * how long it is and its channel. OK plays one (recording now: from its start), held OK (or Menu) its choices:
 * play, stop recording, delete; on one set for later, cancel it. ← → ↑ ↓ move, Back closes.
 */
internal class LiveRecordingsPage(c: Context, private val view: LiveView, private val live: Live) : LiveDialog(c) {
    private val page: Page
    // The rows: recording now, recorded, set for later (a failed one is with the recorded, marked).
    private val now: MutableList<LiveRecordings.Rec> = ArrayList()
    private val done: MutableList<LiveRecordings.Rec> = ArrayList()
    private val over: MutableList<LiveRecordings.Rec> = ArrayList()
    private val later: MutableList<LiveSchedule.Item> = ArrayList()
    private val rows: MutableList<Int> = ArrayList()       // which rows there are, in order: NOW, DONE, LATER
    /** What went wrong (recordings), then later ones that won't fit (the schedule's): the first row. */
    private val attention: MutableList<Any> = ArrayList()
    private var row = 0
    private var at = 0
    private val atOf = IntArray(4)
    private var size: Long = 0
    private var free: Long = 0
    private var okDown = false
    private var okHeld = false

    /** Later recordings that won't fit the account's streams, by key; the streams once the account has said. */
    private val clashing: MutableSet<String> = HashSet()
    @Volatile private var streams = 1

    /** Marks what won't fit: the ones recording now take their streams first. */
    private fun findClashes() {
        clashing.clear()
        if (!LiveOptions.recordClashes(context)) {
            arrange()
            return
        }
        val times: MutableList<LongArray> = ArrayList()
        val now = System.currentTimeMillis()
        for (r in this.now) times.add(longArrayOf(now, now + 3600_000L))
        val first = times.size
        for (it in later) times.add(longArrayOf(it.start, it.end))
        for (i in LiveSchedule.clashes(times, streams)) if (i >= first) clashing.add(later[i - first].key())
        arrange()
    }

    /** The rows, with the first one (Needs attention) when there's something for it. */
    private fun arrange() {
        val on = LiveOptions.attention(context)
        attention.clear()
        done.clear()
        for (r in over) {
            if (on && LiveRecordings.trouble(r)) attention.add(r) else done.add(r)
        }
        if (on) for (it in later) if (clashing.contains(it.key())) attention.add(it)
        rows.clear()
        if (!attention.isEmpty()) rows.add(ATTENTION)
        if (!now.isEmpty()) rows.add(NOW)
        if (!done.isEmpty()) rows.add(DONE)
        if (!later.isEmpty()) rows.add(LATER)
        row = Math.max(0, Math.min(row, rows.size - 1))
        for (r in 0 until 4) atOf[r] = Math.max(0, Math.min(atOf[r], count(r) - 1))
        at = if (rows.isEmpty()) 0 else Math.max(0, Math.min(at, count(rows[row]) - 1))
    }

    init {
        page = Page(c)
        reload()
        Thread({        // the account's streams: it may ask the server
            val max = Xtream.maxConnections(context)
            page.post {
                streams = Math.max(1, max)
                findClashes()
                page.invalidate()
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
        LiveSpeech.say(page, if (rows.isEmpty()) LiveSpeech.join(Ui.tr("Gravações", "Recordings"), Ui.tr("Nenhuma gravação ainda.", "No recordings yet."), openGuide()) else Ui.tr("Gravações", "Recordings"))
    }

    /** The recordings and the schedule's recordings, read again (one stopped, deleted, cancelled). */
    private fun reload() {
        val c = context
        now.clear()
        over.clear()
        later.clear()
        size = 0
        free = LiveRecordings.folder(c).usableSpace
        val all = LiveRecordings.all(c)
        for (i in all.size - 1 downTo 0) {     // the newest first
            val r = all[i]
            size += r.size
            if (LiveRecordings.RECORDING == r.state) now.add(r) else over.add(r)
        }
        for (it in LiveSchedule.all(c)) if (LiveSchedule.RECORD == it.kind) later.add(it)
        findClashes()
        page.invalidate()
    }

    private fun count(kind: Int): Int {
        return if (kind == NOW) now.size else if (kind == DONE) done.size else if (kind == ATTENTION) attention.size else later.size
    }

    private fun kind(): Int {
        return if (rows.isEmpty()) -1 else rows[row]
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down && !e.isCanceled) dismiss()
            return true
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            // OK acts when let go; held, the choices.
            if (down) {
                if (e.repeatCount == 0) {
                    okDown = true
                    okHeld = false
                } else if (okDown && !okHeld) {
                    okHeld = true
                    choices()
                }
            } else {
                if (okDown && !okHeld && !e.isCanceled) pick()
                okHeld = false
                okDown = false
            }
            return true
        }
        if (!down) return true
        when (code) {
            KeyEvent.KEYCODE_MENU -> choices()
            KeyEvent.KEYCODE_DPAD_UP -> if (row > 0) {
                atOf[kind()] = at
                row--
                at = atOf[kind()]
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row < rows.size - 1) {
                atOf[kind()] = at
                row++
                at = atOf[kind()]
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> at = Math.max(0, at - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (kind() >= 0) at = Math.min(count(kind()) - 1, at + 1)
            KeyEvent.KEYCODE_HOME -> return super.dispatchKeyEvent(e)
            else -> {}
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            LiveSpeech.say(page, focusSaid())
        }
        page.invalidate()
        return true
    }

    /** The focused recording (or one set for later), as TalkBack says it. */
    private fun focusSaid(): String {
        if (rows.isEmpty()) return openGuide()
        val r = rec()
        if (r != null) return LiveSpeech.join(if (r.title.isEmpty()) view.nameWithCountry(r.ch) else r.title, `when`(r.start, r.end), view.nameWithCountry(r.ch),
            if (r.state == LiveRecordings.RECORDING) Ui.tr("gravando", "recording") else "")
        val it = item()
        if (it != null) {
            return LiveSpeech.join(it.title, `when`(it.start, it.end), view.nameWithCountry(it.ch), Ui.tr("gravação marcada", "recording set"))
        }
        return ""
    }

    /** The empty page's button. */
    private fun openGuide(): String = Ui.tr("Abrir o guia de TV", "Open the TV guide")

    /** OK: a recording plays; one set for later, or with something wrong, its choices. */
    private fun pick() {
        if (rows.isEmpty()) {       // nothing here yet: to the guide, to pick something
            dismiss()
            view.guidePage.openGuide(view.playCat)
            return
        }
        val kind = kind()
        if (kind == LATER || kind == ATTENTION) {
            choices()
            return
        }
        val r = rec() ?: return
        if (empty(r)) {     // missed, or nothing came: its menu (why, and Delete), nothing to play
            choices()
            return
        }
        dismiss()
        view.playFromRecordings(r)
    }

    private fun rec(): LiveRecordings.Rec? {
        val kind = kind()
        if (kind == ATTENTION) return if (at < attention.size && attention[at] is LiveRecordings.Rec) attention[at] as LiveRecordings.Rec else null
        val list = if (kind == NOW) now else if (kind == DONE) done else null
        return if (list == null || at >= list.size) null else list[at]
    }

    /** Held OK: play, stop recording, delete; on one set for later, cancel it. */
    /** The one set for later in focus, or null. */
    private fun item(): LiveSchedule.Item? {
        if (kind() == LATER) return if (at < later.size) later[at] else null
        return if (kind() == ATTENTION && at < attention.size && attention[at] is LiveSchedule.Item) attention[at] as LiveSchedule.Item else null
    }

    /** What recording `it` clashes with: those on at the same time, now and later. */
    private fun against(it: LiveSchedule.Item): MutableList<Any> {
        val o: MutableList<Any> = ArrayList()
        for (r in now) if (!r.fetch && r.end > it.start) o.add(r)
        for (x in later) if (x.key() != it.key() && x.start < it.end && x.end > it.start) o.add(x)
        return o
    }

    /** The next showing of `title` in the guides (its own channel's first when they start together), or null. Background thread. */
    private fun nextShowing(ch: Xtream.Channel?, title: String): Array<Any?>? {
        val c = context
        val from = System.currentTimeMillis() + 60_000
        val key = Xtream.fold(title)
        if (key.isEmpty()) return null
        var best: Array<Any?>? = null
        val own = view.guideShows.programsOf(ch!!)
        if (own != null) for (p in own) {
            if (p.start > from && Xtream.fold(p.title) == key && (best == null || p.start < (best[1] as Xtream.Program).start)) best = arrayOf(ch, p)
        }
        if (LiveOptions.fullGuide(c)) {
            val l = Xtream.saved(c)
            for (f in LiveNames.find(c, LiveNames.of(c, key), from, from + 7 * 24 * 3600_000L, 60)) {
                if (f.epg == null || Xtream.fold(f.title) != key || best != null && f.start >= (best[1] as Xtream.Program).start || l == null) continue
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

    /** What went wrong, and what can be done about it; the next showing is looked for first. */
    private fun attend() {
        val r = rec()
        val clash = item()
        if (r == null && clash == null) return
        val ch = if (r != null) r.ch else clash!!.ch
        val title = if (r != null) r.title else clash!!.title
        val next = arrayOfNulls<Any>(1)
        val shown = BooleanArray(1)
        val show = Runnable {
            if (shown[0] || !isShowing) return@Runnable
            shown[0] = true
            if (r != null) attendTo(r, next[0] as Array<Any?>?) else attendTo(clash!!, next[0] as Array<Any?>?)
        }
        Thread({
            try {
                next[0] = nextShowing(ch, title)
            } catch (e: RuntimeException) {
                AppLog.w("recordings: " + e.message)
            }
            page.post(show)
        }, "next-showing").start()
        page.postDelayed(show, 2500)       // a long guide: without it
    }

    private fun dayTime(t: Long): String {
        val near = t - System.currentTimeMillis() < 20 * 3600_000L
        return (if (near) "" else SimpleDateFormat("EEE ", Ui.locale()).format(Date(t))) + Ui.time(t)
    }

    private fun addNext(next: Array<Any?>?, labels: MutableList<String>, icons: MutableList<String>, acts: MutableList<Runnable>) {
        if (next == null) return
        val ch = next[0] as Xtream.Channel
        val p = next[1] as Xtream.Program
        val c = context
        if (LiveSchedule.has(c, LiveSchedule.RECORD, ch.id, p.start)) return
        labels.add(Ui.tr("Gravar de novo ", "Record next showing ") + dayTime(p.start))
        icons.add("record")
        acts.add(Runnable {
            LiveSchedule.add(c, LiveView.item(LiveSchedule.RECORD, ch, p))
            view.notices.flash(Ui.tr("Grava às ", "Records at ") + dayTime(p.start))
            reload()
        })
    }

    private fun attendTo(r: LiveRecordings.Rec, next: Array<Any?>?) {
        val c = context
        val nowMs = System.currentTimeMillis()
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Runnable> = ArrayList()
        if (r.showEnd() > nowMs + 60_000 && !r.fetch) {
            labels.add(Ui.tr("Gravar o resto", "Record the rest"))
            icons.add("record")
            acts.add(Runnable {
                dismiss()
                live.recordNow(LiveRecordings.itemOf(r))
            })
        }
        val archive = live.archiveOf(r.ch!!)
        if (LiveRecordings.inCatchup(r.showStart(), r.showEnd(), archive, nowMs) && LiveOptions.missedShows(c) != LiveOptions.MISSED_OFF) {
            val have = LiveRecordings.find(c, LiveRecordings.fetchId(r.ch!!.id, r.showStart()))
            if (have == null || LiveRecordings.trouble(have)) {
                labels.add(Ui.tr("Pegar da reprise", "Get it from catch-up"))
                icons.add("history")
                acts.add(Runnable {
                    val it = LiveRecordings.itemOf(r)
                    it.ch = live.channelOf(r.ch!!)
                    if (r.fetch) LiveRecordings.delete(c, r.id)
                    RecordService.fetch(c, it)
                    view.notices.flash(Ui.tr("Da reprise, assim que houver um canal livre", "From catch-up, as soon as there's a stream"))
                    page.postDelayed({ reload() }, 1200)
                })
            }
        }
        if (LiveRecordings.inCatchup(r.showStart(), r.showEnd(), archive, nowMs)) {
            labels.add(Ui.tr("Ver a reprise", "Watch catch-up"))
            icons.add("play")
            acts.add(Runnable {
                val p = Xtream.Program()
                p.title = r.title
                p.about = r.about
                p.start = r.showStart()
                p.end = r.showEnd()
                dismiss()
                view.guidePage.playPast(live.channelOf(r.ch!!), p)
            })
        }
        if (!empty(r)) {
            labels.add(Ui.tr("Assistir o que há", "Watch what there is"))
            icons.add("play")
            acts.add(Runnable {
                dismiss()
                view.playFromRecordings(r)
            })
        }
        addNext(next, labels, icons, acts)
        labels.add(Ui.tr("Dispensar", "Dismiss"))
        icons.add("close")
        acts.add(Runnable {
            LiveRecordings.dismiss(c, r.id)
            reload()
        })
        labels.add(Ui.tr("Apagar", "Delete"))
        icons.add("delete")
        acts.add(Runnable {
            LiveRecordings.delete(c, r.id)
            reload()
        })
        LiveSheet.menu(c).setTitle(LiveStreams.name(r))
            .setMessage(whatHappened(r) + "  ·  " + `when`(r.showStart(), r.showEnd()) + "  ·  " + view.nameWithCountry(r.ch))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray()) { _, w -> acts[w].run() }.show()
    }

    private fun attendTo(it: LiveSchedule.Item, next: Array<Any?>?) {
        val c = context
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Runnable> = ArrayList()
        val other = against(it)
        for (o in other.subList(0, Math.min(3, other.size))) {
            labels.add((if (o is LiveRecordings.Rec) Ui.tr("Parar ", "Stop ") else Ui.tr("Cancelar ", "Cancel ")) + nameOf(o))
            icons.add(if (o is LiveRecordings.Rec) "stop" else "close")
            acts.add(Runnable {
                if (o is LiveRecordings.Rec) RecordService.stop(c, o.id)
                else LiveSchedule.cancel(c, (o as LiveSchedule.Item).key())
                page.postDelayed({ reload() }, 800)
            })
        }
        labels.add(Ui.tr("Cancelar esta", "Cancel this one"))
        icons.add("close")
        acts.add(Runnable {
            LiveSchedule.cancel(c, it.key())
            view.notices.flash(Ui.tr("Gravação cancelada", "Recording cancelled"))
            reload()
        })
        addNext(next, labels, icons, acts)
        val names = StringBuilder()
        for (o in other) names.append(if (names.length > 0) ", " else "").append(nameOf(o))
        LiveSheet.menu(c).setTitle(nameOf(it))
            .setMessage(Ui.tr("Sem canal livre junto com: ", "No stream to spare with: ") + names + "  ·  " + `when`(it.start, it.end))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray()) { _, w -> acts[w].run() }.show()
    }

    private fun choices() {
        val c = context
        if (kind() == ATTENTION) {
            attend()
            return
        }
        if (kind() == LATER) {
            if (at >= later.size) return
            val it = later[at]
            LiveSheet.menu(c)
                .setTitle(if (it.title.isEmpty()) it.ch!!.name else it.title)
                .setMessage(`when`(it.start, it.end) + "  ·  " + view.nameWithCountry(it.ch))
                .setIcons("close")
                .setItems(arrayOf(Ui.tr("Cancelar a gravação", "Cancel the recording"))) { _, _ ->
                    LiveSchedule.cancel(c, it.key())
                    view.notices.flash(Ui.tr("Gravação cancelada", "Recording cancelled"))
                    reload()
                }
                .show()
            return
        }
        val r = rec() ?: return
        val on = LiveRecordings.RECORDING == r.state
        val playable = on || !empty(r)
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        if (playable) {
            labels.add(Ui.tr("Assistir", "Watch"))
            icons.add("play")
        }
        if (on) {
            labels.add(Ui.tr("Parar de gravar", "Stop recording"))
            icons.add("stop")
        }
        labels.add(Ui.tr("Apagar", "Delete"))
        icons.add("delete")
        LiveSheet.menu(c)
            .setTitle(if (r.title.isEmpty()) r.ch!!.name else r.title)
            .setMessage((if (r.why.isEmpty()) "" else Character.toUpperCase(r.why[0]).toString() + r.why.substring(1) + "  ·  ") +
                `when`(r.start, r.end) + "  ·  " + view.nameWithCountry(r.ch))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray()) { _: DialogInterface?, which: Int ->
                if (playable && which == 0) {
                    dismiss()
                    view.playFromRecordings(r)
                } else if (on && which == 1) {
                    RecordService.stop(c, r.id)
                    view.notices.flash(Ui.tr("Gravação parada", "Recording stopped"))
                    page.postDelayed({ reload() }, 800)
                } else {
                    if (on) RecordService.stop(c, r.id)
                    val app = c.applicationContext
                    Thread({
                        LiveRecordings.delete(app, r.id)
                        page.post { reload() }
                    }, "delete").start()
                    view.notices.flash(Ui.tr("Gravação apagada", "Recording deleted"))
                }
            }
            .show()
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private val r = RectF()
        private val img = RectF()
        private val logo = RectF()
        private val fit = TextPaint()
        private val appear = Spring.enter()
        private val rowY = Spring.scroll()
        private val scroll = arrayOf(Spring.scroll(), Spring.scroll(), Spring.scroll(), Spring.scroll())
        private val line = Paint(Paint.ANTI_ALIAS_FLAG)
        private var soft = false
        private var stampAt: Long = 0
        private var stampSeen: Long = 0
        private var fill: Paint? = null
        private lateinit var title: Paint
        private lateinit var meta: Paint
        private lateinit var heading: Paint
        private lateinit var name: Paint
        private lateinit var nameOn: Paint
        private lateinit var sub: Paint
        private lateinit var emptyPaint: Paint
        private lateinit var buttonPaint: Paint
        private lateinit var pill: Paint
        private var k = 0f
        private var last: Long = 0
        private val show = Xtream.Program()

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            title = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            meta = Ui.text(Ui.regular, 26 * k, LiveTheme.pg(0x8CFFFFFF.toInt()))
            heading = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
            name = Ui.text(Ui.medium, 26 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
            nameOn = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            sub = Ui.text(Ui.regular, 22 * k, LiveTheme.pg(0x80FFFFFF.toInt()))
            buttonPaint = Ui.text(Ui.semibold, 28 * k, LiveTheme.ink)
            emptyPaint = Ui.text(Ui.regular, 30 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
            pill = Ui.badge(Ui.semibold, 18 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val nowMs = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (nowMs - last) / 1000f)
            last = nowMs
            var moving = appear.step(dt) or rowY.step(dt)
            for (s in scroll) moving = moving or s.step(dt)
            val a = Ui.clamp(appear.value)
            LiveTheme.background(c, width, height, a)
            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            c.drawText(Ui.tr("Gravações", "Recordings"), PAGE_X * k, PAGE_TITLE_Y * k, title)
            val total = now.size + over.size
            val info = total.toString() + " " + (if (total == 1) Ui.tr("gravação", "recording") else Ui.tr("gravações", "recordings")) +
                (if (size > 0) "  ·  " + sizeOf(size) else "") + (if (later.isEmpty()) "" else "  ·  " + later.size + Ui.tr(" marcadas", " set for later")) +
                "  ·  " + sizeOf(free) + Ui.tr(" livres", " free") +
                (if (clashing.isEmpty()) "" else "  ·  " + clashing.size + Ui.tr(" com conflito", " won't fit"))
            c.drawText(info, PAGE_X * k + title.measureText(Ui.tr("Gravações", "Recordings")) + 28 * k, PAGE_TITLE_Y * k, meta)
            // How full the recordings' place is, at the right.
            val room = LiveRecordings.folder(context).totalSpace
            if (room > 0) {
                val bw = 240 * k
                val bx = PAGE_R * k - bw
                val by = PAGE_TITLE_Y * k - 16 * k
                fill.color = LiveTheme.pg(0x26FFFFFF)
                c.drawRoundRect(bx, by, bx + bw, by + 10 * k, 5 * k, 5 * k, fill)
                fill.color = if (free < 2_000_000_000L) 0xFFFFB340.toInt() else 0xFF8E8E93.toInt()
                c.drawRoundRect(bx, by, bx + Math.max(10 * k, bw * Ui.clamp(1 - free / room.toFloat())), by + 10 * k, 5 * k, 5 * k, fill)
            }
            if (rows.isEmpty()) {
                // In the middle of the page: what's missing and how to get it.
                val mid = width / 2f
                val top = height * 0.36f
                Symbols.draw(context, c, "recordings", mid, top, 72 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
                val none = Ui.tr("Nenhuma gravação ainda.", "No recordings yet.")
                c.drawText(none, mid - emptyPaint.measureText(none) / 2, top + 96 * k, emptyPaint)
                val how = Ui.tr("No guia, aperte OK num programa e escolha Gravar; ou o botão vermelho do player.",
                    "In the guide, press OK on a show and choose Record; or the player's red button.")
                c.drawText(how, mid - sub.measureText(how) / 2, top + 144 * k, sub)
                val go = openGuide()
                val gw = buttonPaint.measureText(go)
                val bh = 76 * k * Ui.grown()
                val by = top + 196 * k
                val round = LiveTheme.button(bh, 18 * k * LiveTheme.rounding())
                fill.color = LiveTheme.tile
                c.drawRoundRect(mid - gw / 2 - 40 * k, by, mid + gw / 2 + 40 * k, by + bh, round, round, fill)
                c.drawText(go, mid - gw / 2, by + bh / 2 + Ui.halfCap(buttonPaint), buttonPaint)
                c.restore()
                if (moving) postInvalidateOnAnimation() else last = 0     // the page still fading in
                return
            }
            // The rows glide up so the focused one stays in view (three fit).
            rowY.target = Math.max(0, row - 1).toFloat()
            c.save()
            c.clipRect(0f, (PAGE_TOP - 60) * k, width.toFloat(), height.toFloat())
            for (i in rows.indices) {
                val y = (PAGE_TOP + (i - rowY.value) * PAGE_ROW_STEP) * k
                if (y > height || y + PAGE_ROW_STEP * k < (PAGE_TOP - 80) * k) continue
                drawRow(c, rows[i], y, i == row)
            }
            c.restore()
            c.restore()
            val stamp = if (nowMs - stampAt < 2000) stampSeen else LiveRecordings.stamp(context)
            if (nowMs - stampAt >= 2000) stampAt = nowMs
            if (stampSeen != 0L && stamp != stampSeen) post { reload() }       // further on, or over
            stampSeen = stamp
            if (moving) postInvalidateOnAnimation()
            else {
                last = 0
                if (!now.isEmpty()) postInvalidateDelayed(1000)
            }
        }

        private fun drawRow(c: Canvas, kind: Int, y: Float, focused: Boolean) {
            val fill = fill!!
            val head = if (kind == ATTENTION) Ui.tr("Precisam de atenção", "Needs attention") + "  ·  " + attention.size else if (kind == NOW) Ui.tr("Gravando agora", "Recording now") else if (kind == DONE) Ui.tr("Gravados", "Recorded")
                else Ui.tr("Marcadas para depois", "Set for later")
            c.drawText(head, PAGE_X * k, y, heading)
            val n = count(kind)
            val focus = if (focused) at else atOf[kind]
            val inner = (PAGE_R - PAGE_X) / 1
            val step = PAGE_TILE_W + PAGE_GAP
            var t = scroll[kind].target
            val fx = focus * step
            if (fx < t) t = fx
            if (fx + PAGE_TILE_W > t + inner) t = fx + PAGE_TILE_W - inner
            scroll[kind].target = Math.max(0f, Math.min(t, Math.max(0f, n * step - PAGE_GAP - inner)))
            val top = y + 28 * k
            val nowMs = System.currentTimeMillis()
            for (i in 0 until n) {
                val tx = (PAGE_X + i * step - scroll[kind].value) * k
                if (tx > width || tx + PAGE_TILE_W * k < 0) continue
                val on = focused && i == at
                val t1: String
                val t2: String
                val ch: Xtream.Channel?
                val start: Long
                val end: Long
                var recording = false
                var failed = false
                var why = ""
                var missed = false
                val one: Any = if (kind == ATTENTION) attention[i] else if (kind == LATER) later[i] else (if (kind == NOW) now else done)[i]
                val whole = if (one is LiveRecordings.Rec) one else null
                if (whole == null) {
                    val it = one as LiveSchedule.Item
                    t1 = if (it.title.isEmpty()) it.ch!!.name!! else it.title
                    ch = it.ch
                    start = it.start
                    end = it.end
                } else {
                    val rec: LiveRecordings.Rec = whole
                    t1 = if (rec.title.isEmpty()) rec.ch!!.name!! else rec.title
                    ch = rec.ch
                    start = rec.start
                    end = rec.end
                    recording = kind == NOW
                    failed = LiveRecordings.FAILED == rec.state || !rec.why.isEmpty() && !recording
                    why = rec.why
                    missed = rec.file!!.isEmpty()
                }
                if (whole != null && recording && whole.fetch) {
                    t2 = (if (whole.waiting) Ui.tr("Esperando um canal livre", "Waiting for a stream")
                        else Ui.tr("Da reprise  ·  ", "From catch-up  ·  ") + Math.min(99L, 100 * whole.got / Math.max(1L, end - start)) + "%") + "  ·  " + view.nameWithCountry(ch)
                } else if (whole != null && recording && !whole.gaps.isEmpty()) {
                    t2 = Ui.tr("Até ", "Until ") + Ui.time(end) + "  ·  " + gapsOf(whole)
                } else if (kind == ATTENTION && whole == null) {
                    val o = against(one as LiveSchedule.Item)
                    t2 = dayTime(start) + "  ·  " + Ui.tr("Sem canal livre", "No stream to spare") + (if (o.isEmpty()) "" else Ui.tr(" com ", " with ") + (if (o.size == 1) nameOf(o[0]) else o.size.toString() + Ui.tr(" outras", " others")))
                } else if (kind == ATTENTION) {
                    t2 = whatHappened(whole!!) + (if (LiveRecordings.inCatchup(whole.showStart(), whole.showEnd(), live.archiveOf(ch!!), nowMs))
                        "  ·  " + Ui.tr("A reprise tem", "Catch-up has it") else "")
                } else
                t2 = if (!why.isEmpty()) Character.toUpperCase(why[0]).toString() + why.substring(1) + "  ·  " + view.nameWithCountry(ch)
                    else `when`(start, end) + "  ·  " + view.nameWithCountry(ch)
                r.set(tx, top, tx + PAGE_TILE_W * k, top + PAGE_TILE_H * k)
                if (on) r.inset(-8 * k, -8 * k)
                soft = LiveTheme.cinema() && LiveOptions.guideSoft(context) && !LiveTheme.highContrast
                fill.color = if (on) (if (soft) 0xFF3A3A40.toInt() else LiveTheme.tile) else LiveTheme.surface
                c.drawRoundRect(r, 20 * k * LiveTheme.round, 20 * k * LiveTheme.round, fill)
                if (!on) LiveTheme.rim(c, r, 20 * k * LiveTheme.round, 1.5f * k)
                show.title = t1
                show.icon = ""
                val art = view.artOf(show)
                if (art != null) {
                    img.set(r)
                    if (on) img.inset(7 * k, 7 * k)
                    view.drawCropped(c, art, img, 16 * k * LiveTheme.round)
                } else {
                    logo.set(r)
                    logo.inset(90 * k, 60 * k)
                    view.drawLogo(c, ch!!, logo, 1f)
                }
                if (on && soft) {
                    line.style = Paint.Style.STROKE
                    line.strokeWidth = 4 * k
                    line.color = LiveTheme.tile
                    val rr = 20 * k * LiveTheme.round
                    c.drawRoundRect(r, rr, rr, line)
                }
                if (whole != null && !whole.gaps.isEmpty() && !recording) drawHoles(c, whole, start, end)
                if (kind == ATTENTION && whole == null) {
                    drawPill(c, Ui.tr("CONFLITO", "CLASH"), r.left + 16 * k, r.top + 16 * k, LiveTheme.REC)
                } else if (kind == ATTENTION && why.isEmpty()) {
                    drawPill(c, if (whole!!.gaps.size == 1) Ui.tr("1 FALHA", "1 GAP") else whole.gaps.size.toString() + Ui.tr(" FALHAS", " GAPS"), r.left + 16 * k, r.top + 16 * k, 0xE6854F0B.toInt())
                } else if (recording && whole!!.fetch) {
                    drawPill(c, Ui.tr("REPRISE", "CATCH-UP"), r.left + 16 * k, r.top + 16 * k, 0xCC3A3A3C.toInt())
                    bar(c, 0f, 1f, 0x66000000)
                    bar(c, 0f, Ui.clamp(whole.got / Math.max(1L, end - start).toFloat()), LiveTheme.pg(0xFFF5F5F7.toInt()))
                } else if (recording && !whole!!.gaps.isEmpty()) {
                    drawPill(c, "REC", r.left + 16 * k, r.top + 16 * k, LiveTheme.REC)
                    drawHoles(c, whole, start, end)
                } else if (recording) {        // REC, and how far it's got
                    drawPill(c, "REC", r.left + 16 * k, r.top + 16 * k, LiveTheme.REC)
                    val f = Ui.clamp((nowMs - start) / Math.max(1L, end - start).toFloat())
                    fill.color = 0x66000000
                    c.drawRect(r.left + 16 * k, r.bottom - 22 * k, r.right - 16 * k, r.bottom - 16 * k, fill)
                    fill.color = LiveTheme.REC
                    c.drawRect(r.left + 16 * k, r.bottom - 22 * k, r.left + 16 * k + (r.width() - 32 * k) * f, r.bottom - 16 * k, fill)
                } else if (failed) {
                    drawPill(c, if (missed) Ui.tr("PERDIDA", "MISSED") else Ui.tr("INCOMPLETA", "INCOMPLETE"), r.left + 16 * k, r.top + 16 * k,
                        if (missed) 0xCCC0392B.toInt() else 0xCC3A3A3C.toInt())
                } else if (kind == LATER) {
                    if (clashing.contains(later[i].key())) drawPill(c, Ui.tr("CONFLITO", "CLASH"), r.left + 16 * k, r.top + 56 * k, LiveTheme.REC)
                    drawPill(c, if (start - nowMs < 24 * 3600_000L) Ui.time(start) else Ui.tr("MARCADA", "SET"), r.left + 16 * k, r.top + 16 * k, 0xCC3A3A3C.toInt())
                }
                val np = if (on) nameOn else name
                Marquee.line(c, t1, tx, top + (PAGE_TILE_H + 42) * k, PAGE_TILE_W * k, np, k, on, this)
                Marquee.line(c, t2, tx, top + (PAGE_TILE_H + 74) * k, PAGE_TILE_W * k, sub, k, on, this)
            }
        }

        private fun bar(c: Canvas, from: Float, to: Float, color: Int) {
            val fill = fill!!
            fill.color = color
            val x0 = r.left + 16 * k
            val bw = r.width() - 32 * k
            c.drawRect(x0 + bw * Ui.clamp(from), r.bottom - 22 * k, x0 + bw * Ui.clamp(to), r.bottom - 16 * k, fill)
        }

        /** The recording as far as it's got, with its holes. */
        private fun drawHoles(c: Canvas, rec: LiveRecordings.Rec, start: Long, end: Long) {
            val all = Math.max(1L, end - start).toFloat()
            val to = Math.min(end, if (LiveRecordings.RECORDING == rec.state) System.currentTimeMillis() else end)
            var from = start
            bar(c, 0f, 1f, 0x66000000)
            for (g in rec.gaps) {
                if (g[0] > from) bar(c, (from - start) / all, (Math.min(to, g[0]) - start) / all, LiveTheme.REC)
                from = Math.max(from, g[1])
            }
            if (to > from) bar(c, (from - start) / all, (to - start) / all, LiveTheme.REC)
        }

        private fun drawPill(c: Canvas, text: String, x: Float, y: Float, color: Int) {
            val fill = fill!!
            val w = pill.measureText(text) + 22 * k
            val h = 32 * k
            fill.color = color
            c.drawRoundRect(x, y, x + w, y + h, LiveTheme.button(h, 8 * k), LiveTheme.button(h, 8 * k), fill)
            c.drawText(text, x + 11 * k, y + h / 2 + Ui.halfCap(pill), pill)
        }

    }

    companion object {
        private const val NOW = 0
        private const val DONE = 1
        private const val LATER = 2
        private const val ATTENTION = 3

        // The page's layout, in 1920 × 1080 space.
        private val PAGE_X: Float get() = LiveTheme.edge()
        private val PAGE_R: Float get() = LiveTheme.right()
        private const val PAGE_TITLE_Y = 132f
        private const val PAGE_TOP = 230f
        private const val PAGE_ROW_STEP = 384f
        private const val PAGE_TILE_W = 384f
        private const val PAGE_TILE_H = 216f
        private const val PAGE_GAP = 24f

        /** Nothing to play: missed (no file), or the file is gone. */
        private fun empty(r: LiveRecordings.Rec): Boolean {
            return r.file!!.isEmpty() || !File(r.file).exists()
        }

        private fun nameOf(o: Any): String? {
            if (o is LiveRecordings.Rec) return LiveStreams.name(o)
            val it = o as LiveSchedule.Item
            return if (it.title.isEmpty()) it.ch!!.name else it.title
        }

        /** "Missed: the TV was off", "2 gaps, 4 min missing". */
        private fun whatHappened(r: LiveRecordings.Rec): String {
            val s = StringBuilder()
            if (!r.why.isEmpty()) s.append(Character.toUpperCase(r.why[0])).append(r.why.substring(1))
            if (r.missing() > LiveRecordings.GAPS_MATTER_MS) s.append(if (s.length > 0) "  ·  " else "").append(gapsOf(r))
            return s.toString()
        }

        private fun gapsOf(r: LiveRecordings.Rec): String {
            val sec = r.missing() / 1000
            val much = if (sec < 60) "$sec s" else Math.round(sec / 60.0).toString() + Ui.min()
            return (if (r.gaps.size == 1) Ui.tr("Parou uma vez, faltam ", "Stopped once, missing ") else Ui.tr("Parou ", "Stopped ") + r.gaps.size +
                Ui.tr(" vezes, faltam ", " times, missing ")) + much
        }

        /** "Thu 22, 8:00 PM · 1 h 5 min". */
        private fun `when`(start: Long, end: Long): String {
            val day = SimpleDateFormat("EEE d", Ui.locale())
            val min = Math.max(1L, Math.round((end - start) / 60_000.0))
            val length = if (min >= 60) (min / 60).toString() + Ui.hr() + (if (min % 60 > 0) " " + (min % 60) + Ui.min() else "") else "$min" + Ui.min()
            return day.format(Date(start)) + ", " + Ui.time(start) + "  ·  " + length
        }

        private fun sizeOf(bytes: Long): String {
            if (bytes >= 1_000_000_000L) return String.format(Ui.locale(), "%.1f GB", bytes / 1e9)
            return Math.max(1L, bytes / 1_000_000).toString() + " MB"
        }
    }
}
