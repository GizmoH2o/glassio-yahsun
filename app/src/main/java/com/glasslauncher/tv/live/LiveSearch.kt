package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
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
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale

/**
 * Live TV's search, as YouTube TV's and Apple TV's: the search bar across the top with the microphone at its end
 * (voice search: Google's voice input, or the remote's search key here), the keyboard at the left, and the results
 * at the right as rows of tiles, the channels (by name or number) then the shows (by title: the full guide, and the
 * guides on the TV), each with its picture, in three rows: on now, catch-up (over, on a channel that keeps it) and
 * later. The rows glide up so the focused one stays in view. Typed nothing yet: the channels watched lately.
 * ← → ↑ ↓ move between them, OK types a letter or picks; a remote's or a keyboard's letters and numbers type too.
 */
internal class LiveSearch(c: Context, private val view: LiveView, private val live: Live, start: String?) : LiveDialog(c) {
    private val page: Page
    private var query = ""
    private val channels: MutableList<Xtream.Channel> = ArrayList()

    /** A show found: its channel, the airing, and when (as shown under it). */
    private class Hit(@JvmField val ch: Xtream.Channel, @JvmField val p: Xtream.Program, @JvmField val `when`: String)

    // The shows found, in three rows: on now, catch-up (over, and its channel keeps it), coming up later.
    private val groups: List<MutableList<Hit>> = listOf(ArrayList(), ArrayList(), ArrayList())
    private var searchingShows = false
    private var gen = 0

    private var symbols = false
    /** Glassio's Settings › Search › Keyboard: One row, as on Apple TV (the keys in a line under the bar, results below). */
    private val rowMode: Boolean
    private var zone = KEYS
    private var key = 0
    private var chAt = 0
    /** In the bar: the focus on Follow (else on the microphone). */
    private var onFollow = false
    private val showAt = IntArray(GROUPS)
    private val rowBuf = IntArray(1 + GROUPS)

    init {
        rowMode = LiveTheme.rowKeys(c)
        page = Page(c)
        query = start ?: ""
        search()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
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
        LiveSpeech.say(page, Ui.tr("Buscar. Digite ou aperte o microfone para falar.", "Search. Type, or press the microphone to speak."))
    }

    // MARK: - Searching

    /** The query typed (or said): the channels now, the shows from the guide as they come. */
    fun setQuery(q: String?) {
        query = q ?: ""
        chAt = 0
        showAt.fill(0)
        search()
        if (zone >= CHANNELS && rowOf(zone) < 0) zone = KEYS     // that row has nothing now
        page.invalidate()
    }

    private fun search() {
        channels.clear()
        for (g in groups) g.clear()
        val mine = ++gen
        val lineup = view.lineup()
        val q = Xtream.fold(query)
        if (lineup == null) return
        if (q.isEmpty()) {      // nothing typed: what was watched lately
            channels.addAll(view.historyChannels())
            searchingShows = false
            return
        }
        val words = q.jsplit(" ")
        val rest: MutableList<Xtream.Channel> = ArrayList()
        for (ch in lineup.all()) {
            var match = true
            for (word in words) if (!ch.key.contains(word)) match = false
            if (!match && q != ch.num.toString()) continue
            if (ch.key.startsWith(words[0])) channels.add(ch) else rest.add(ch)
            if (channels.size + rest.size >= 60) break
        }
        channels.addAll(rest)
        // The shows: the guide already loaded at once, the full guide after (a background thread). Back as far as
        // the channels' catch-up goes.
        val seen: MutableSet<String> = HashSet()
        val now = System.currentTimeMillis()
        var archive = 0
        for (ch in lineup.all()) archive = Math.max(archive, ch.archive)
        val from = now - Math.min(14, archive) * 24 * 3600_000L
        for (f in view.loadedShows(words, 120, from)) addShow(f[0] as Xtream.Channel?, f[1] as Xtream.Program?, seen, now)
        sortGroups()
        if (query.jtrim().length < 3) {
            searchingShows = false
            return
        }
        searchingShows = true
        val app = context.applicationContext
        val to = now + LiveOptions.daysAhead(app) * 24 * 3600_000L
        val full = LiveOptions.fullGuide(app)
        Thread({
            // A known team under all its names: "Man Utd" finds Manchester United too.
            val names = LiveNames.of(app, Xtream.fold(query))
            val found: List<XmltvStore.Found> = if (!full) ArrayList() else if (names.isKnown())
                LiveNames.find(app, names, from, to, 300) else XmltvStore.findAll(app, words, from, to, 300)
            val saved = savedShows(app, lineup, words, from)
            page.post(Runnable {
                if (mine != gen) return@Runnable
                searchingShows = false
                val at = System.currentTimeMillis()
                for (f in saved) addShow(f[0] as Xtream.Channel, f[1] as Xtream.Program, seen, at)
                val l = view.lineup()
                if (l != null && !found.isEmpty()) {
                    val byEpg: MutableMap<String, MutableList<Xtream.Channel>> = HashMap()
                    for (ch in l.all()) {
                        if (ch.epg == null || ch.epg!!.isEmpty()) continue
                        val id = ch.epg!!.lowercase(Locale.ROOT)
                        var list = byEpg[id]
                        if (list == null) {
                            list = ArrayList()
                            byEpg[id] = list
                        }
                        list.add(ch)
                    }
                    for (f in found) {
                        val chs = (if (f.epg == null) null else byEpg[f.epg!!.lowercase(Locale.ROOT)]) ?: continue
                        val p = Xtream.Program()
                        p.title = f.title!!
                        p.start = f.start
                        p.end = f.end
                        p.icon = f.icon ?: ""
                        Xtream.mark(p)
                        LiveTags.apply(app, p, f.tags)
                        for (ch in chs) addShow(ch, p, seen, at)
                    }
                }
                sortGroups()
                page.invalidate()
            })
        }, "search").start()
    }

    /** Show `p` on `ch`, in its row: on now, catch-up (only when the channel keeps it), or later. */
    private fun addShow(ch: Xtream.Channel?, p: Xtream.Program?, seen: MutableSet<String>, now: Long) {
        if (ch == null || p == null) return
        val g = if (p.start <= now && p.end > now) ON_NOW else if (p.end <= now) CATCHUP else LATER
        if (g == CATCHUP && !LiveView.replayable(ch, p, now)) return
        val list = groups[g]
        if (list.size >= 40 || !seen.add(ch.id.toString() + ":" + p.start)) return
        // The same show on another copy of the channel (same name, other quality or list): once.
        if (!seen.add(ch.name!!.jtrim().lowercase(Locale.ROOT) + "|" + p.title + "|" + p.start)) return
        list.add(Hit(ch, p, whenOf(g, p, now)))
    }

    /** On now and later, soonest first; catch-up, the latest first. */
    private fun sortGroups() {
        Collections.sort(groups[ON_NOW]) { a, b -> java.lang.Long.compare(a.p.start, b.p.start) }
        Collections.sort(groups[CATCHUP]) { a, b -> java.lang.Long.compare(b.p.start, a.p.start) }
        Collections.sort(groups[LATER]) { a, b -> java.lang.Long.compare(a.p.start, b.p.start) }
    }

    /** The result rows on the page, top to bottom (their zones, in rowBuf): the channels, then each kind of show found. */
    private fun resultRows(): Int {
        var n = 0
        if (!channels.isEmpty()) rowBuf[n++] = CHANNELS
        for (g in 0 until GROUPS) if (!groups[g].isEmpty()) rowBuf[n++] = SHOWS + g
        return n
    }

    /** Where zone `z` is among the result rows (-1: not there). */
    private fun rowOf(z: Int): Int {
        val n = resultRows()
        for (i in 0 until n) if (rowBuf[i] == z) return i
        return -1
    }

    private fun countOf(z: Int): Int {
        return if (z == CHANNELS) channels.size else if (z >= SHOWS) groups[z - SHOWS].size else 0
    }

    private fun atOf(z: Int): Int {
        return if (z == CHANNELS) chAt else if (z >= SHOWS) showAt[z - SHOWS] else 0
    }

    private fun setAt(z: Int, i: Int) {
        if (z == CHANNELS) chAt = i
        else if (z >= SHOWS) showAt[z - SHOWS] = i
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) dismiss()
            return true
        }
        if (e.action != KeyEvent.ACTION_DOWN) return true
        if (code == KeyEvent.KEYCODE_SEARCH || code == KeyEvent.KEYCODE_VOICE_ASSIST) {
            listen()
            return true
        }
        if (code == KeyEvent.KEYCODE_DEL) {
            backspace()
            return true
        }
        val ch = e.unicodeChar
        if (ch > 0 && !Character.isISOControl(ch) && code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) {
            setQuery(query + ch.toChar())      // a remote's numbers, a keyboard's letters
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> { up(); LiveSpeech.say(page, focusSaid()) }
            KeyEvent.KEYCODE_DPAD_DOWN -> { down(); LiveSpeech.say(page, focusSaid()) }
            KeyEvent.KEYCODE_DPAD_LEFT -> { left(); LiveSpeech.say(page, focusSaid()) }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { right(); LiveSpeech.say(page, focusSaid()) }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (e.repeatCount == 0) press()
            }
            KeyEvent.KEYCODE_HOME -> return super.dispatchKeyEvent(e)
            else -> {}
        }
        page.invalidate()
        return true
    }

    /** What's focused, as TalkBack says it: the search line, a key, a channel or a show found. */
    private fun focusSaid(): String {
        if (zone == BAR) return if (onFollow) LiveSpeech.join(Ui.tr("Seguir", "Follow"), query) else LiveSpeech.join(Ui.tr("Buscar", "Search"), query)
        if (zone == KEYS) {
            if (key < CHARS) return chars()[key].toString()
            if (key == PAGE_KEY) return if (symbols) Ui.tr("Letras", "Letters") else Ui.tr("Símbolos", "Symbols")
            if (key == SPACE_KEY) return Ui.tr("Espaço", "Space")
            if (key == DELETE_KEY) return Ui.tr("Apagar", "Delete")
            return Ui.tr("Limpar", "Clear")
        }
        if (zone == CHANNELS) return if (chAt < channels.size) view.spoken(channels[chAt]) else ""
        if (zone >= SHOWS && zone - SHOWS < groups.size) {
            val list = groups[zone - SHOWS]
            val at = showAt[zone - SHOWS]
            if (at < list.size) {
                val h = list[at]
                return LiveSpeech.show(h.`when`, h.p.title, view.spoken(h.ch))
            }
        }
        return ""
    }

    private fun chars(): String {
        return if (symbols) SYMBOLS else LETTERS
    }

    private fun row(): Int {
        return if (key < CHARS) key / COLS else ROWS - 1
    }

    /** The column a key starts at (the bottom row's keys are wider). */
    private fun col(): Int {
        return if (key < CHARS) key % COLS else BOTTOM_COL[key - CHARS]
    }

    private fun keyAt(row: Int, col: Int) {
        if (row < ROWS - 1) {
            key = row * COLS + col
            return
        }
        var i = BOTTOM_COL.size - 1
        while (i > 0 && BOTTOM_COL[i] > col) i--
        key = CHARS + i
    }

    private fun up() {
        if (zone == KEYS) {
            if (rowMode || row() == 0) zone = BAR else keyAt(row() - 1, col())
        } else if (zone >= CHANNELS) {
            val i = rowOf(zone)
            zone = if (i > 0) rowBuf[i - 1] else if (rowMode) KEYS else BAR
        }
    }

    /** Whether what's typed can be followed (a team, a show: three letters or more). */
    private fun followable(): Boolean {
        return Xtream.fold(query).replace(" ", "").length >= 3
    }

    private fun down() {
        onFollow = false
        if (zone == BAR) zone = KEYS
        else if (zone == KEYS) {
            if (rowMode) { if (resultRows() > 0) zone = rowBuf[0] }
            else if (row() < ROWS - 1) keyAt(row() + 1, col())
        } else if (zone >= CHANNELS) {
            val i = rowOf(zone)
            val n = resultRows()
            if (i >= 0 && i + 1 < n) zone = rowBuf[i + 1]
        }
    }

    private fun left() {
        if (zone == BAR) {
            if (followable()) onFollow = true
            return
        }
        if (zone == KEYS) {
            if (rowMode) { if (key > 0) key-- }        // one line: the keys one after another
            else if (key >= CHARS) {
                if (key > CHARS) key--
            } else if (col() > 0) keyAt(row(), col() - 1)
        } else if (zone >= CHANNELS) {
            val at = atOf(zone)
            if (at > 0) setAt(zone, at - 1) else if (!rowMode) toKeys()
        }
    }

    private fun right() {
        if (zone == BAR) {
            onFollow = false
            return
        }
        if (zone == KEYS && rowMode) {
            if (key < CLEAR_KEY) key++
        } else if (zone == KEYS) {
            if (if (key >= CHARS) key < CLEAR_KEY else col() < COLS - 1) {
                if (key >= CHARS) key++ else keyAt(row(), col() + 1)
            } else if (resultRows() > 0) zone = rowBuf[0]
        } else if (zone >= CHANNELS) {
            setAt(zone, Math.max(0, Math.min(countOf(zone) - 1, atOf(zone) + 1)))
        }
    }

    private fun toKeys() {
        zone = KEYS
        keyAt(Math.min(row(), ROWS - 2), COLS - 1)
    }

    private fun press() {
        when (zone) {
            BAR -> {
                if (onFollow && followable()) toggleFollow() else listen()
                return
            }
            KEYS -> {
                if (key < CHARS) setQuery(query + chars()[key])
                else if (key == PAGE_KEY) {
                    symbols = !symbols
                    LiveSpeech.say(page, if (symbols) Ui.tr("Símbolos", "Symbols") else Ui.tr("Letras", "Letters"))
                } else if (key == SPACE_KEY) {
                    if (!query.isEmpty() && !query.endsWith(" ")) setQuery("$query ")
                } else if (key == DELETE_KEY) backspace()
                else setQuery("")
                return
            }
            CHANNELS -> {
                if (chAt < channels.size) {
                    val ch = channels[chAt]
                    dismiss()
                    view.watchFromSearch(ch)
                }
                return
            }
            else -> {
                val list = if (zone >= SHOWS) groups[zone - SHOWS] else null
                val at = atOf(zone)
                if (list != null && at < list.size) {
                    val hit = list[at]
                    dismiss()
                    view.showFromSearch(hit.ch, hit.p)
                }
            }
        }
    }

    /** Follow what's typed (every airing of it reminded, a row on Home), or stop following it. */
    private fun toggleFollow() {
        val c = context
        val term = query.jtrim()
        if (LiveFollow.follows(c, term)) {
            LiveFollow.remove(c, term)
            view.flash(Ui.tr("Deixou de seguir ", "Not following ") + term)
        } else {
            LiveFollow.add(c, term)
            view.flash(Ui.tr("Seguindo ", "Following ") + term + Ui.tr(": um lembrete a cada vez que passar", ": a reminder every time it's on"))
        }
        page.invalidate()
    }

    private fun backspace() {
        if (!query.isEmpty()) setQuery(query.substring(0, query.length - 1))
    }

    /** Google's voice input; what was said becomes the search. */
    private fun listen() {
        live.voiceSearch { said ->
            if (said != null && !said.jtrim().isEmpty()) {
                if (view.voiceWatch(said)) {        // "watch …": that channel, at once
                    dismiss()
                    return@voiceSearch
                }
                setQuery(said.jtrim())
                zone = if (resultRows() > 0) rowBuf[0] else KEYS
                page.invalidate()
            }
        }
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        /** Where the results start: beside the grid of keys, or under the one row of them (rowMode). */
        private val resX = if (rowMode) PAGE_X else 780f
        private val chTop = if (rowMode) PAGE_KEYS_TOP + PAGE_ROW_KEY_H + 120 else 268f
        /** The shows' cards by style (as Live TV's Home: bigger for YouTube TV, smaller for Sky). */
        private var shW = 304f
        private var shH = 171f
        private var shStep = 340f
        private val r = RectF()
        private val logo = RectF()
        private val img = RectF()
        private val fit = TextPaint()
        private val appear = Spring(0.32f, 0.9f, 0f)
        private val chScroll = Spring(0.3f, 1f, 0f)
        private val vScroll = Spring(0.3f, 1f, 0f)
        private val shScroll = arrayOf(Spring(0.3f, 1f, 0f), Spring(0.3f, 1f, 0f), Spring(0.3f, 1f, 0f))
        private var fill: Paint? = null
        private lateinit var stroke: Paint
        private lateinit var barText: Paint
        private lateinit var barHint: Paint
        private lateinit var keyText: Paint
        private lateinit var keyTextOn: Paint
        private lateinit var heading: Paint
        private lateinit var name: Paint
        private lateinit var nameOn: Paint
        private lateinit var sub: Paint
        private lateinit var emptyPaint: Paint
        private val path = Path()
        private var k = 0f
        private var last: Long = 0
        private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val nameMarquee = Marquee()
        private val titleMarquee = Marquee()
        private val subMarquee = Marquee()

        init {
            appear.target = 1f
            when (LiveTheme.layoutStyle()) {
                LiveTheme.APPLE, LiveTheme.DISNEY -> shW = 352f
                LiveTheme.YOUTUBE -> shW = 368f
                LiveTheme.NOW, LiveTheme.NETFLIX -> shW = 320f
                LiveTheme.SKY -> shW = 272f
                LiveTheme.SLING, LiveTheme.PLEX, LiveTheme.PLUTO -> shW = 288f
                LiveTheme.HULU, LiveTheme.MAX, LiveTheme.PRIME -> shW = 336f
                else -> {}
            }
            shH = shW * 9 / 16
            shStep = shH + 169
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            stroke = Paint(Paint.ANTI_ALIAS_FLAG)
            stroke.style = Paint.Style.STROKE
            stroke.strokeWidth = 3 * k
            stroke.strokeJoin = Paint.Join.ROUND
            barText = Ui.text(Ui.medium, 38 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            barHint = Ui.text(Ui.regular, 36 * k, LiveTheme.pg(0x80FFFFFF.toInt()))
            keyText = Ui.text(Ui.medium, 32 * k, LiveTheme.pg(0xD9FFFFFF.toInt()))
            keyText.textAlign = Paint.Align.CENTER
            keyTextOn = Ui.text(Ui.semibold, 34 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            keyTextOn.textAlign = Paint.Align.CENTER
            heading = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
            name = Ui.text(Ui.medium, 24 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
            nameOn = Ui.text(Ui.semibold, 24 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            sub = Ui.text(Ui.regular, 22 * k, LiveTheme.pg(0x80FFFFFF.toInt()))
            emptyPaint = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0x80FFFFFF.toInt()))
        }

        override fun onDraw(c: Canvas) {
            if (fill == null) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (now - last) / 1000f)
            last = now
            var moving = appear.step(dt) or chScroll.step(dt) or vScroll.step(dt)
            for (sc in shScroll) moving = moving or sc.step(dt)
            Marquee.moving = false
            val a = Ui.clamp(appear.value)
            LiveTheme.background(c, width, height, a)
            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            drawBar(c)
            drawKeys(c)
            drawResults(c, System.currentTimeMillis())
            c.restore()
            if (moving || Marquee.moving) postInvalidateOnAnimation() else last = 0
        }

        private fun drawBar(c: Canvas) {
            val fill = fill!!
            val micW = PAGE_BAR_H
            var chipR = PAGE_R - micW - 20
            // Follow (what's typed): a pill left of the microphone, while there's something to follow.
            if (followable()) {
                val following = LiveFollow.follows(context, query.jtrim())
                val on = zone == BAR && onFollow
                val label = if (following) Ui.tr("Seguindo", "Following") else Ui.tr("Seguir", "Follow")
                val cw = barText.measureText(label) / k + 110
                r.set((chipR - cw) * k, PAGE_BAR_TOP * k, chipR * k, (PAGE_BAR_TOP + PAGE_BAR_H) * k)
                if (on) r.inset(-4 * k, -4 * k)
                fill.color = if (on) LiveTheme.tile else if (following) LiveTheme.pg(0x33FFFFFF) else LiveTheme.surface
                c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill)
                Symbols.draw(context, c, if (following) "check" else "add", r.left + 44 * k, r.centerY(), 30 * k, if (on) LiveTheme.ink else LiveTheme.pg(0xE6FFFFFF.toInt()))
                barText.color = if (on) LiveTheme.ink else LiveTheme.pg(0xFFF5F5F7.toInt())
                c.drawText(label, r.left + 74 * k, r.centerY() + Ui.halfCap(barText), barText)
                barText.color = LiveTheme.pg(0xFFF5F5F7.toInt())
                chipR -= cw + 20
            }
            r.set(PAGE_X * k, PAGE_BAR_TOP * k, chipR * k, (PAGE_BAR_TOP + PAGE_BAR_H) * k)
            fill.color = LiveTheme.pg(0x1FFFFFFF)
            c.drawRoundRect(r, PAGE_BAR_H / 2 * k, PAGE_BAR_H / 2 * k, fill)
            Symbols.draw(context, c, "search", r.left + 52 * k, r.centerY(), 34 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
            val tx = r.left + 96 * k
            val room = r.width() - 130 * k
            if (query.isEmpty()) {
                c.drawText(Ui.tr("Busque canais e programas", "Search channels and shows"), tx, r.centerY() + Ui.halfCap(barHint), barHint)
            } else {
                val shown = ellipsizeStart(query, barText, room)
                c.drawText(shown, tx, r.centerY() + Ui.halfCap(barText), barText)
                // The caret, blinking.
                if ((SystemClock.uptimeMillis() / 530) % 2 == 0L) {
                    val cx = tx + barText.measureText(shown) + 6 * k
                    fill.color = LiveTheme.text
                    c.drawRect(cx, r.centerY() - 22 * k, cx + 3 * k, r.centerY() + 22 * k, fill)
                }
                postInvalidateDelayed(530)
            }
            // The microphone: voice search.
            val mx = (PAGE_R - micW / 2) * k
            val my = r.centerY()
            val on = zone == BAR && !(onFollow && followable())
            fill.color = if (on) LiveTheme.tile else LiveTheme.surface
            c.drawCircle(mx, my, (if (on) PAGE_BAR_H / 2 + 6 else PAGE_BAR_H / 2) * k, fill)
            Symbols.draw(context, c, "mic", mx, my, 36 * k, if (on) LiveTheme.ink else LiveTheme.pg(0xCCFFFFFF.toInt()))
            if (on) {
                sub.textAlign = Paint.Align.RIGHT
                c.drawText(Ui.tr("Busca por voz", "Voice search"), (PAGE_R - micW - 40) * k, (PAGE_BAR_TOP + PAGE_BAR_H + 40) * k, sub)
                sub.textAlign = Paint.Align.LEFT
            }
        }

        private fun drawKeys(c: Canvas) {
            if (rowMode) { drawKeyRow(c); return }
            val fill = fill!!
            val keys = chars()
            for (row in 0 until ROWS) {
                val cols = if (row < ROWS - 1) COLS else BOTTOM_COL.size
                for (i in 0 until cols) {
                    val startCol = if (row < ROWS - 1) i else BOTTOM_COL[i]
                    val span = if (row < ROWS - 1) 1 else BOTTOM_SPAN[i]
                    val x = (PAGE_X + startCol * (PAGE_KEY_W + PAGE_GAP)) * k
                    val y = (PAGE_KEYS_TOP + row * (PAGE_KEY_H + PAGE_GAP)) * k
                    r.set(x, y, x + (span * PAGE_KEY_W + (span - 1) * PAGE_GAP) * k, y + PAGE_KEY_H * k)
                    val index = if (row < ROWS - 1) row * COLS + i else CHARS + i
                    val on = zone == KEYS && key == index
                    if (on) r.inset(-4 * k, -4 * k)
                    fill.color = if (on) LiveTheme.tile else LiveTheme.surface
                    c.drawRoundRect(r, 16 * k * LiveTheme.round, 16 * k * LiveTheme.round, fill)
                    val color = if (on) LiveTheme.ink else LiveTheme.pg(0xD9FFFFFF.toInt())
                    val p = if (on) keyTextOn else keyText
                    keyTextOn.color = LiveTheme.ink
                    if (index < CHARS) {
                        c.drawText(keys, index, index + 1, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                    } else if (index == SPACE_KEY) {     // space: a bar
                        fill.color = color
                        c.drawRoundRect(r.centerX() - 36 * k, r.centerY() + 6 * k, r.centerX() + 36 * k, r.centerY() + 11 * k, 3 * k, 3 * k, fill)
                    } else if (index == DELETE_KEY) {
                        drawDelete(c, r.centerX(), r.centerY(), color)
                    } else {        // the page switch, clear: their names, smaller
                        val ts = p.textSize
                        p.textSize = 24 * k
                        val label = if (index == PAGE_KEY) (if (symbols) "abc" else "&?#") else Ui.tr("Limpar tudo", "Clear all")
                        c.drawText(ellipsize(label, p, r.width() - 12 * k), r.centerX(), r.centerY() + Ui.halfCap(p), p)
                        p.textSize = ts
                    }
                }
            }
        }

        /** One row of keys (Glassio's One row keyboard): the letters, then the page switch, space, delete and clear. */
        private fun drawKeyRow(c: Canvas) {
            val fill = fill!!
            val keys = chars()
            var x = PAGE_X
            for (index in 0..CLEAR_KEY) {
                val kw = if (index < CHARS) PAGE_ROW_KEY_W else PAGE_ROW_WIDE_W
                r.set(x * k, PAGE_KEYS_TOP * k, (x + kw) * k, (PAGE_KEYS_TOP + PAGE_ROW_KEY_H) * k)
                x += kw + PAGE_ROW_GAP
                val on = zone == KEYS && key == index
                if (on) r.inset(-4 * k, -4 * k)
                fill.color = if (on) LiveTheme.tile else LiveTheme.surface
                c.drawRoundRect(r, 12 * k * LiveTheme.round, 12 * k * LiveTheme.round, fill)
                val color = if (on) LiveTheme.ink else LiveTheme.pg(0xD9FFFFFF.toInt())
                val p = if (on) keyTextOn else keyText
                keyTextOn.color = LiveTheme.ink
                val ts = p.textSize
                p.textSize = (if (index < CHARS) 28 else 20) * k
                if (index < CHARS) c.drawText(keys, index, index + 1, r.centerX(), r.centerY() + Ui.halfCap(p), p)
                else if (index == SPACE_KEY) {
                    fill.color = color
                    c.drawRoundRect(r.centerX() - 22 * k, r.centerY() + 6 * k, r.centerX() + 22 * k, r.centerY() + 10 * k, 2 * k, 2 * k, fill)
                } else if (index == DELETE_KEY) drawDelete(c, r.centerX(), r.centerY(), color)
                else {
                    val label = if (index == PAGE_KEY) (if (symbols) "abc" else "&?#") else Ui.tr("Limpar", "Clear")
                    c.drawText(ellipsize(label, p, r.width() - 8 * k), r.centerX(), r.centerY() + Ui.halfCap(p), p)
                }
                p.textSize = ts
            }
        }

        /** ⌫: a key shape with an ×. */
        private fun drawDelete(c: Canvas, x: Float, y: Float, color: Int) {
            stroke.color = color
            val s = 15 * k
            path.reset()
            path.moveTo(x - s * 1.4f, y)
            path.lineTo(x - s * 0.6f, y - s)
            path.lineTo(x + s * 1.3f, y - s)
            path.lineTo(x + s * 1.3f, y + s)
            path.lineTo(x - s * 0.6f, y + s)
            path.close()
            c.drawPath(path, stroke)
            c.drawLine(x - s * 0.1f, y - s * 0.4f, x + s * 0.7f, y + s * 0.4f, stroke)
            c.drawLine(x + s * 0.7f, y - s * 0.4f, x - s * 0.1f, y + s * 0.4f, stroke)
        }

        private fun drawResults(c: Canvas, now: Long) {
            val x0 = resX * k
            val inner = (PAGE_R - resX) * k
            val typed = !Xtream.fold(query).isEmpty()
            // The blocks top to bottom: the channels, then each kind of show found (or one "Shows" saying why none).
            var shown = 0
            for (g in 0 until GROUPS) if (!groups[g].isEmpty()) shown++
            var focus = if (zone == CHANNELS) 0 else -1
            if (zone >= SHOWS) {
                focus = 1
                for (g in 0 until zone - SHOWS) if (!groups[g].isEmpty()) focus++
            }
            // The page glides up so the focused block is in view (back to the top at the search bar).
            var t = vScroll.target
            if (zone == BAR) t = 0f
            else if (focus >= 0) {
                val top = blockTop(focus)
                val bottom = top + (if (focus == 0) PAGE_CH_H + 60 else shH + 90)
                if (top - t < chTop) t = top - chTop
                if (bottom - t > 1060) t = bottom - 1060
            }
            vScroll.target = Math.max(0f, t)
            c.save()
            c.clipRect(x0 - 20 * k, (chTop - 72) * k, (PAGE_R + 40) * k, height.toFloat())
            c.translate(0f, -vScroll.value * k)
            val y = chTop
            c.drawText(if (typed) Ui.tr("Canais", "Channels") else Ui.tr("Assistidos por último", "Recently watched"),
                x0, (y - 24) * k, heading)
            if (channels.isEmpty()) {
                c.drawText(if (typed) Ui.tr("Nenhum canal com esse nome.", "No channels match.")
                    else Ui.tr("Os canais que você assistir aparecem aqui.", "Channels you watch show up here."), x0, (y + 60) * k, emptyPaint)
            } else {
                chScroll.target = scrollFor(chAt, PAGE_CH_W, chScroll.target, channels.size, inner)
                c.save()
                c.clipRect(x0 - 12 * k, (y - 12) * k, (PAGE_R + 40) * k, (y + PAGE_CH_H + 80) * k)
                for (i in channels.indices) {
                    val tx = x0 + (i * (PAGE_CH_W + PAGE_GAP * 2) - chScroll.value) * k
                    if (tx > (PAGE_R + 40) * k || tx + PAGE_CH_W * k < x0 - 20 * k) continue
                    val on = zone == CHANNELS && i == chAt
                    r.set(tx, y * k, tx + PAGE_CH_W * k, (y + PAGE_CH_H) * k)
                    if (on) r.inset(-6 * k, -6 * k)
                    tile(c, on)
                    logo.set(r)
                    logo.inset(28 * k, 22 * k)
                    val ch = channels[i]
                    view.drawLogoBare(c, ch, logo, 1f, false, false)
                    LiveBadge.drawTopRight(c, view.badgeOf(ch), r.right - 12 * k, r.top + 12 * k, name, k)
                    val p = if (on) nameOn else name
                    val label = (if (ch.num > 0) ch.num.toString() + "  " else "") + view.nameOf(ch)
                    nameAndTag(c, label, view.tagOf(ch), tx, (y + PAGE_CH_H + 36) * k, PAGE_CH_W * k, p, if (on) nameMarquee else null)
                }
                c.restore()
            }
            if (typed) {
                var block = 1
                for (g in 0 until GROUPS) {
                    if (groups[g].isEmpty()) continue
                    drawShows(c, g, blockTop(block++), x0, inner)
                }
                val last = blockTop(block)
                if (shown == 0) {
                    c.drawText(Ui.tr("Programas", "Shows"), x0, (last - 24) * k, heading)
                    c.drawText(if (searchingShows) Ui.tr("Buscando no guia…", "Searching the guide…")
                        else Ui.tr("Nenhum programa com esse nome no guia.", "No shows by that name in the guide."), x0, (last + 60) * k, emptyPaint)
                } else if (searchingShows) {
                    c.drawText(Ui.tr("Buscando no guia…", "Searching the guide…"), x0, (last - 24) * k, emptyPaint)
                }
            }
            c.restore()
        }

        /** Where block `i` starts (1920 units, before the page glides): the channels first, the shows' rows below. */
        private fun blockTop(i: Int): Float {
            return if (i == 0) chTop else chTop + PAGE_CH_STEP + (i - 1) * shStep
        }

        /** One kind of show (on now, catch-up, later): its name, then its tiles with each show's picture. */
        private fun drawShows(c: Canvas, g: Int, y: Float, x0: Float, inner: Float) {
            val list = groups[g]
            val head = if (g == ON_NOW) Ui.tr("Passando agora", "On now") else if (g == CATCHUP) Ui.tr("Para rever", "Catch-up")
                else Ui.tr("Mais tarde", "Later")
            c.drawText(head, x0, (y - 24) * k, heading)
            val at = showAt[g]
            val sc = shScroll[g]
            sc.target = scrollFor(at, shW, sc.target, list.size, inner)
            c.save()
            c.clipRect(x0 - 12 * k, (y - 12) * k, (PAGE_R + 40) * k, (y + shH + 110) * k)
            for (i in list.indices) {
                val tx = x0 + (i * (shW + PAGE_GAP * 2) - sc.value) * k
                if (tx > (PAGE_R + 40) * k || tx + shW * k < x0 - 20 * k) continue
                val on = zone == SHOWS + g && i == at
                val hit = list[i]
                r.set(tx, y * k, tx + shW * k, (y + shH) * k)
                if (on) r.inset(-6 * k, -6 * k)
                tile(c, on)
                val art = view.artOf(hit.p)
                if (art != null) {
                    img.set(r)
                    img.inset(if (on) 6 * k else 0f, if (on) 6 * k else 0f)
                    view.drawCropped(c, art, img, 14 * k)
                } else {
                    logo.set(r)
                    logo.inset(70 * k, 44 * k)
                    view.drawLogoBare(c, hit.ch, logo, 1f, false, false)
                }
                // The channel's resolution badge at the card's top right.
                LiveBadge.drawTopRight(c, view.badgeOf(hit.ch), r.right - 12 * k, r.top + 12 * k, name, k)
                val np = if (on) nameOn else name
                val line2 = hit.`when` + "  ·  " + view.nameOf(hit.ch)
                if (on) titleMarquee.draw(c, hit.p.title, tx, (y + shH + 36) * k, shW * k, np, k)       // focused: a long name scrolls across
                else c.drawText(ellipsize(hit.p.title, np, shW * k), tx, (y + shH + 36) * k, np)
                nameAndTag(c, line2, view.tagOf(hit.ch), tx, (y + shH + 68) * k, shW * k, sub, if (on) subMarquee else null)
            }
            c.restore()
        }

        /**
         * `text` within `room`, then the channel's country tag after it, as everywhere else (the text cut short, never
         * the tag); with a marquee (focused), a long text scrolls in the room the tag leaves.
         */
        private fun nameAndTag(c: Canvas, text: String, tag: String, x: Float, base: Float, room: Float, p: Paint, marquee: Marquee?) {
            LiveCountry.label(p, tagPaint)
            val tagW = LiveCountry.tagWidth(tag, p, tagPaint, k)
            val textRoom = Math.max(1f, room - tagW)
            val end: Float
            if (marquee != null) {
                marquee.draw(c, text, x, base, textRoom, p, k)
                end = x + Math.min(p.measureText(text), textRoom)
            } else {
                val t = ellipsize(text, p, textRoom)
                c.drawText(t, x, base, p)
                end = x + p.measureText(t)
            }
            if (!tag.isEmpty()) LiveCountry.drawTag(c, tag, end + 12 * k, base, p, tagPaint, k)
        }

        /** Tile `r`: the design's focus on it (filled, or a ring: LiveView.drawFocus), else at rest with its glass edge. */
        private fun tile(c: Canvas, on: Boolean) {
            val rr = 18 * k * LiveTheme.round
            if (on) {
                view.drawFocus(c, r, rr, 1f)
                return
            }
            val fill = fill!!
            fill.color = LiveTheme.surface
            c.drawRoundRect(r, rr, rr, fill)
            LiveTheme.rim(c, r, rr, 1.5f * k)
        }

        /** The row's scroll (in 1920 units) keeping tile `at` in view. */
        private fun scrollFor(at: Int, tileW: Float, now: Float, n: Int, inner: Float): Float {
            val step = tileW + PAGE_GAP * 2
            val x = at * step
            val room = inner / k
            var t = now
            if (x < t) t = x
            if (x + tileW > t + room) t = x + tileW - room
            return Math.max(0f, Math.min(t, Math.max(0f, n * step - PAGE_GAP * 2 - room)))
        }

        private fun ellipsize(s: String, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
        }

        /** A long search: its end shows (what's being typed). */
        private fun ellipsizeStart(s: String, p: Paint, width: Float): String {
            fit.set(p)
            return TextUtils.ellipsize(s, fit, Math.max(1f, width), TextUtils.TruncateAt.START).toString()
        }
    }

    companion object {
        private const val ON_NOW = 0
        private const val CATCHUP = 1
        private const val LATER = 2
        private const val GROUPS = 3

        // The focus: the microphone, the keyboard, the channels' row, a shows' row (SHOWS + its group).
        private const val BAR = 0
        private const val KEYS = 1
        private const val CHANNELS = 2
        private const val SHOWS = 3
        // Two pages of keys (letters and numbers; symbols), six rows of six, then the bottom row: the page switch, space,
        // delete, clear (BOTTOM_COL: where each starts, BOTTOM_SPAN: how many columns it takes).
        private const val LETTERS = "abcdefghijklmnopqrstuvwxyz1234567890"
        private const val SYMBOLS = "&'-.,:!?#+()/@*\"_;=%$€£~[]<>|^{}\\`°§"
        private const val COLS = 6
        private const val ROWS = 7
        private const val CHARS = 36
        private const val PAGE_KEY = CHARS
        private const val SPACE_KEY = CHARS + 1
        private const val DELETE_KEY = CHARS + 2
        private const val CLEAR_KEY = CHARS + 3
        private val BOTTOM_COL = intArrayOf(0, 1, 3, 4)
        private val BOTTOM_SPAN = intArrayOf(1, 2, 1, 2)

        // The page's layout, in 1920 × 1080 space.
        private const val PAGE_X = 80f
        private const val PAGE_R = 1840f
        private const val PAGE_BAR_TOP = 72f
        private const val PAGE_BAR_H = 96f
        private const val PAGE_KEY_W = 96f
        private const val PAGE_KEY_H = 76f
        private const val PAGE_GAP = 10f
        private const val PAGE_KEYS_TOP = 220f
        private const val PAGE_CH_W = 220f
        private const val PAGE_CH_H = 132f
        private const val PAGE_CH_STEP = 332f
        /** One row of keys: a letter's key, the wider ones at the end, and their height. */
        private const val PAGE_ROW_KEY_W = 34f
        private const val PAGE_ROW_WIDE_W = 72f
        private const val PAGE_ROW_KEY_H = 64f
        private const val PAGE_ROW_GAP = 6f

        /**
         * The guides saved on the TV (every channel browsed, kept between visits): shows ending after `from` with every
         * word, a few per channel, by start. Background thread.
         */
        @JvmStatic
        fun savedShows(c: Context, lineup: Xtream.Lineup, words: Array<String>, from: Long): MutableList<Array<Any>> {
            val out: MutableList<Array<Any>> = ArrayList()
            val files = File(c.cacheDir, "live-epg").listFiles()
            var i = 0
            while (files != null && i < files.size && out.size < 120) {
                val n = files[i++].name
                if (!n.endsWith(".json")) continue
                val id: Int
                try {
                    id = Integer.parseInt(n.substring(0, n.length - 5))
                } catch (e: NumberFormatException) {
                    continue
                }
                val ch = lineup.find(id)
                if (ch != null && lineup.away.contains(ch.id)) continue
                val g = (if (ch == null) null else Xtream.savedGuide(c, id)) ?: continue
                var found = 0
                for (p in g.programs) {
                    if (p.end <= from) continue
                    val t = Xtream.fold(p.title)
                    var match = true
                    for (w in words) if (!t.contains(w)) match = false
                    if (match) {
                        out.add(arrayOf(ch!!, p))
                        if (++found >= 8) break
                    }
                }
            }
            Collections.sort(out) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
            return out
        }

        /** Under a show: "Now", "Thu 22, 8:00 PM" (catch-up, or later on another day), "9:30 PM" (later today). */
        private fun whenOf(group: Int, p: Xtream.Program, now: Long): String {
            if (group == ON_NOW) return Ui.tr("Agora", "Now")
            val a = Calendar.getInstance()
            val b = Calendar.getInstance()
            a.timeInMillis = now
            b.timeInMillis = p.start
            val today = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
            if (group == LATER && today) return Ui.time(p.start)
            return SimpleDateFormat("EEE d", Ui.locale()).format(Date(p.start)) + ", " + Ui.time(p.start)
        }
    }
}
