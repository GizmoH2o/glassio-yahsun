package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import java.util.function.LongConsumer
import kotlin.math.max
import kotlin.math.min

/**
 * The player's match details: a page with the picture going on at its left, the crests and the score under it, and at the
 * right the match's story, stats, teams and table. ◀ ▶ change section, ▲ ▼ move along it, OK in the story plays from
 * there (a channel or a show that goes back), Back closes. Read once a minute while it's open. While it would spoil the
 * match it asks first, with no score. In the look's own colours, light too.
 */
internal class LivePlayerMatch(private val view: LiveView) {
    private val slide = Spring.enter()
    private val roll = Spring.scroll()
    private val r = RectF()
    private val hole = Path()
    private val clip = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var score: Paint
    private lateinit var clock: Paint
    private lateinit var team: Paint
    private lateinit var soft: Paint
    private lateinit var tab: Paint
    private lateinit var name: Paint
    private lateinit var number: Paint
    private lateinit var value: Paint
    private lateinit var shirt: Paint
    private lateinit var under: Paint
    private lateinit var ask: Paint
    private var k = 1f
    private var opened = false
    private var locked = false
    private var asking = false
    private var event: String? = ""
    private var reveal: Runnable? = null
    private var go: LongConsumer? = null
    private var data: LiveMatchCentre.Data? = null
    private var story: List<LiveMatchCentre.Line> = emptyList()
    private var sections = IntArray(0)
    private var section = 0
    /** The story's line in focus, and the table's first row. */
    private var focus = 0
    private var first = 0
    private var readAt = 0L
    private val redraw = Runnable { view.postInvalidate() }

    fun size(scale: Float) {
        k = scale
        score = Ui.numbers(Ui.displaySemibold, 132 * k, 0)
        clock = Ui.numbers(Ui.semibold, 30 * k, 0)
        team = Ui.text(Ui.displaySemibold, 34 * k, 0)
        soft = Ui.numbers(Ui.medium, 25 * k, 0)
        tab = Ui.text(Ui.semibold, 26 * k, 0)
        name = Ui.text(Ui.semibold, 30 * k, 0)
        number = Ui.numbers(Ui.medium, 28 * k, 0)
        value = Ui.numbers(Ui.displaySemibold, 36 * k, 0)
        shirt = Ui.numbers(Ui.semibold, 24 * k, 0)
        under = Ui.text(Ui.semibold, 24 * k, 0)
        ask = Ui.text(Ui.displaySemibold, 38 * k, 0)
    }

    fun open(): Boolean = opened

    /** Something of it is on screen: open, or fading out. */
    fun drawn(): Boolean = opened || slide.value > 0.004f

    /** It covers everything under it by now (it has faded in). */
    fun whole(): Boolean = slide.value > 0.995f

    /** `locked`: asks first, and OK runs `reveal`. `go`: plays from that time of day; null where the show can't go back. */
    fun show(event: String?, locked: Boolean, reveal: Runnable?, go: LongConsumer?) {
        this.event = event
        this.locked = locked
        this.reveal = reveal
        this.go = go
        data = null
        story = emptyList()
        sections = IntArray(0)
        section = 0
        focus = 0
        first = 0
        readAt = 0
        roll.snap(0f)
        slide.snap(0f)
        slide.target = 1f
        opened = true
        read()
        LiveSpeech.say(view, Ui.tr("Detalhes da partida", "Match details") + (if (locked) ", " + spoils() + ", " + showIt() else ""))
        view.invalidate()
    }

    fun unlock() {
        locked = false
        view.invalidate()
    }

    fun close() {
        opened = false
        slide.target = 0f
    }

    private fun read() {
        if (asking) return
        asking = true
        readAt = System.currentTimeMillis()
        val want = event
        LiveMatchCentre.load(view.context, want) { d ->
            view.post {
                asking = false
                if (opened && want != event) {      // another match's was opened meanwhile
                    read()
                    return@post
                }
                if (!opened || d == null) {
                    view.invalidate()
                    return@post
                }
                val firstRead = data == null
                val was = current()
                val on = story.getOrNull(focus)?.event
                data = d
                story = LiveMatchCentre.story(d)
                sections = LiveMatchCentre.sections(d)
                section = max(0, sections.indexOf(was))
                // The line in focus stays in focus as new ones come in over it; the newest stays the newest.
                if (focus > 0 && on != null) focus = max(0, story.indexOfFirst { val e = it.event; e != null && e.minute == on.minute && e.who == on.who && e.kind == on.kind })
                focus = min(focus, max(0, story.size - 1))
                if (firstRead) land()
                aim(firstRead)
                view.invalidate()
            }
        }
    }

    private fun current(): Int = if (sections.isEmpty()) -1 else sections[min(section, sections.size - 1)]

    /** Where a section opens: the table on the match's own sides, the story on the latest. */
    private fun land() {
        first = if (current() == LiveMatchCentre.TABLE) LiveMatchCentre.opensAt(data!!.table, ROWS) else 0
        focus = if (story.firstOrNull()?.event == null && story.size > 1) 1 else 0
    }

    /** The scroll's place for what's in focus. */
    private fun aim(at: Boolean = false) {
        val to = when (current()) {
            LiveMatchCentre.TABLE -> first * ROW
            LiveMatchCentre.TIMELINE -> scroll(IntArray(story.size) { heightOf(it) }, focus, BODY)
            else -> 0f
        }
        if (at) roll.snap(to)
        roll.target = to
    }

    private fun heightOf(i: Int): Int = if (story[i].event == null) HALF else LINE

    fun step(dt: Float): Boolean {
        if (opened && System.currentTimeMillis() - readAt > EVERY) read()
        return slide.step(dt) or roll.step(dt)
    }

    /** ◀ ▶ ▲ ▼ and OK; true for those, so they don't reach what's under it. */
    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (locked || sections.isEmpty()) return true
                val to = stepSection(section, if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, sections.size)
                if (to != section) {
                    section = to
                    land()
                    aim(true)
                    LiveSpeech.say(view, nameOf(current()))
                    view.invalidate()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (locked || data == null) return true
                val dir = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (current() == LiveMatchCentre.TABLE) first = LiveMatchCentre.top(first + dir, ROWS, data!!.table.size)
                else if (current() == LiveMatchCentre.TIMELINE) {
                    val to = stepLine(story, focus, dir)
                    if (to != focus) {
                        focus = to
                        val e = story[to].event!!
                        LiveSpeech.say(view, e.minute + " " + e.who + ", " + kindOf(e) + (if (e.score.isEmpty()) "" else ", " + e.score))
                    }
                }
                aim()
                view.invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (locked) reveal?.run()
                else if (current() == LiveMatchCentre.TIMELINE) {
                    val e = story.getOrNull(focus)?.event
                    if (e != null && e.at > 0) go?.accept(e.at)
                }
                return true
            }
            else -> return false
        }
    }

    // MARK: - Drawing

    fun draw(c: Canvas) {
        val a = Ui.clamp(slide.value)
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w, h, Math.round(255 * a)) else c.save()
        val at = window()
        r.set(at[0] * k, at[1] * k, (at[0] + at[2]) * k, (at[1] + at[3]) * k)
        val round = LiveTheme.sheetRound(k, 28f)
        hole.rewind()
        hole.addRoundRect(r, round, round, Path.Direction.CW)
        val page = c.save()
        c.clipOutPath(hole)
        LiveTheme.background(c, view.width, view.height, 1f)
        c.restoreToCount(page)
        c.translate(0f, (1 - a) * 30 * k)
        val d = data
        if (d != null) drawBoard(c, d, at[1] + at[3] + 48)
        if (locked) drawAsk(c)
        else if (d == null) drawNote(c, if (asking) Ui.tr("Carregando a partida…", "Loading the match…") else Ui.tr("Não foi possível ler a partida", "Couldn't read this match"))
        else if (sections.isEmpty()) drawNote(c, Ui.tr("Mais detalhes no início da partida", "More details at kick-off"))
        else {
            drawTabs(c)
            val body = c.save()
            c.clipRect((COL() - 8) * k, (TOP - 4) * k, (LiveTheme.right() + 8) * k, (TOP + BODY + 4) * k)
            when (current()) {
                LiveMatchCentre.TIMELINE -> drawStory(c, d)
                LiveMatchCentre.STATS -> drawStats(c, d)
                LiveMatchCentre.LINEUPS -> drawTeams(c, d)
                else -> drawTable(c, d)
            }
            c.restoreToCount(body)
        }
        c.restoreToCount(save)
    }

    private fun drawNote(c: Canvas, words: String) {
        soft.color = LiveTheme.fg2()
        Marquee.line(c, words, COL() * k, (TOP + 40) * k, WIDE * k, soft, k)
    }

    /** The crests, the names and the score, under the picture. */
    private fun drawBoard(c: Canvas, d: LiveMatchCentre.Data, top: Float) {
        val left = LiveTheme.edge()
        val right = COL() - GAP
        val mid = (left + right) / 2
        val pre = d.state == "pre"
        for (home in booleanArrayOf(true, false)) {
            val cx = (if (home) left + SIDE / 2 else right - SIDE / 2) * k
            LiveCrest.draw(c, view.context, if (home) d.homeLogo else d.awayLogo, if (home) d.home else d.away, if (home) d.homeColor else d.awayColor,
                cx, (top + 60) * k, 116 * k, LiveTheme.bg, redraw)
            team.color = LiveTheme.fg()
            centred(c, if (home) d.homeShort else d.awayShort, cx, (top + 166) * k, SIDE * k, team)
            soft.color = LiveTheme.fg2()
            val line = if (pre) rank(LiveMatchCentre.rank(d, home)) else if (locked) "" else LiveMatchCentre.scorers(d, home)
            if (line.isNotEmpty()) centred(c, line, cx, (top + 206) * k, SIDE * k, soft)
        }
        val cx = mid * k
        val room = (right - left - 2 * SIDE - 24) * k
        val big = if (pre) Ui.time(d.start) else if (locked) "–" else d.homeScore.toString() + " – " + d.awayScore
        score.color = LiveTheme.fg()
        val full = score.textSize
        if (pre) score.textSize = full * 0.62f
        val wide = score.measureText(big)
        if (wide > room) score.textSize *= room / wide
        centred(c, big, cx, (top + 66) * k + Ui.halfCap(score), room + 2, score)
        score.textSize = full
        clock.color = LiveTheme.fg()
        val state = if (pre) untilStart(d.start, System.currentTimeMillis()) else if (locked) "" else clockOf(d)
        if (state.isNotEmpty()) centred(c, state, cx, (top + 166) * k, room, clock)
        soft.color = LiveTheme.fg2()
        centred(c, d.league, cx, (top + 206) * k, room, soft)
    }

    private fun centred(c: Canvas, s: String, cx: Float, y: Float, room: Float, p: Paint) {
        val wide = min(room, p.measureText(s) + 1)
        Marquee.line(c, s, cx - wide / 2, y, wide, p, k)
    }

    private fun drawTabs(c: Canvas) {
        val words = Array(sections.size) { nameOf(sections[it]) }
        val full = tab.textSize
        val room = (WIDE - 8 * (words.size - 1)) * k
        var text = 0f
        for (s in words) text += tab.measureText(s)
        val least = 18 * k * 2 * words.size
        if (text + least > room) {
            tab.textSize = full * (room - least) / text
            text *= (room - least) / text
        }
        val pad = min(44 * k, (room - text) / words.size / 2)
        var x = COL() * k
        val high = 68 * k
        for (i in words.indices) {
            val wide = tab.measureText(words[i]) + 2 * pad
            r.set(x, TABS * k, x + wide, TABS * k + high)
            val on = i == section
            fill.color = if (on) LiveTheme.tile else LiveTheme.pg(0x1AFFFFFF)
            val round = LiveTheme.button(high, LiveTheme.panelRound(16 * k))
            c.drawRoundRect(r, round, round, fill)
            if (on && Prefs.primeMotion()) Prefs.primeOutline(c, r, round, k)
            tab.color = if (on) LiveTheme.ink else LiveTheme.fg()
            c.drawText(words[i], x + pad, r.centerY() + Ui.halfCap(tab), tab)
            x += wide + 8 * k
        }
        tab.textSize = full
    }

    private fun drawStory(c: Canvas, d: LiveMatchCentre.Data) {
        var y = TOP * k - roll.value * k
        val left = COL() * k
        val right = LiveTheme.right() * k
        for (i in story.indices) {
            val high = heightOf(i) * k
            val e = story[i].event
            if (y + high > TOP * k && y < (TOP + BODY) * k) {
                if (e == null) {
                    soft.color = LiveTheme.fg2()
                    c.drawText(Ui.tr("Intervalo", "Half-time") + (if (story[i].score.isEmpty()) "" else ", " + story[i].score), left + 24 * k, y + high / 2 + Ui.halfCap(soft), soft)
                } else drawLine(c, d, e, i == focus, left, right, y, high)
            }
            y += high
        }
    }

    private fun drawLine(c: Canvas, d: LiveMatchCentre.Data, e: LiveMatchCentre.Event, on: Boolean, left: Float, right: Float, y: Float, high: Float) {
        if (on) {
            r.set(left, y + 2 * k, right, y + high - 2 * k)
            fill.color = LiveTheme.tile
            val round = LiveTheme.rowRound(k, 24f)
            c.drawRoundRect(r, round, round, fill)
            if (Prefs.primeMotion()) Prefs.primeOutline(c, r, round, k)
        }
        val ink = if (on) LiveTheme.ink else LiveTheme.fg()
        val quiet = if (on) LiveTheme.inkSoft() else LiveTheme.fg2()
        val cy = y + high / 2
        number.color = ink
        // ("90+7" in the room of "63": the stoppage time small after it.)
        val base = if (e.base > 0) e.base.toString() else e.minute.replace("'", "")
        c.drawText(base, left + 24 * k, cy + Ui.halfCap(number), number)
        if (e.extra > 0) {
            val full = number.textSize
            val x = left + 24 * k + number.measureText(base)
            number.textSize = full * 0.68f
            number.color = quiet
            c.drawText("+" + e.extra, x + 2 * k, cy + Ui.halfCap(number), number)
            number.textSize = full
        }
        mark(c, e.kind, left + 122 * k, cy, ink)
        val x = left + 158 * k
        val room = right - 96 * k - x
        name.color = ink
        Marquee.line(c, e.who.ifEmpty { if (e.home) d.homeShort else d.awayShort }, x, cy - 6 * k, room, name, k, on)
        soft.color = quiet
        Marquee.line(c, kindOf(e) + (if (e.score.isEmpty()) "" else ", " + e.score), x, cy + 32 * k, room, soft, k, on)
        LiveCrest.draw(c, view.context, if (e.home) d.homeLogo else d.awayLogo, if (e.home) d.home else d.away, if (e.home) d.homeColor else d.awayColor,
            right - 50 * k, cy, 50 * k, if (on) LiveTheme.tile else LiveTheme.bg, redraw)
    }

    /** A goal's ball, a card, or a change's two arrows. */
    private fun mark(c: Canvas, kind: Int, cx: Float, cy: Float, ink: Int) {
        when (kind) {
            LiveMatchCentre.GOAL -> {
                fill.color = ink
                fill.style = Paint.Style.STROKE
                fill.strokeWidth = 2.6f * k
                c.drawCircle(cx, cy, 13 * k, fill)
                fill.style = Paint.Style.FILL
                clip.rewind()       // its pentagon
                for (i in 0 until 5) {
                    val turn = Math.toRadians(-90.0 + 72 * i)
                    val px = cx + (6.4 * k * Math.cos(turn)).toFloat()
                    val py = cy + (6.4 * k * Math.sin(turn)).toFloat()
                    if (i == 0) clip.moveTo(px, py) else clip.lineTo(px, py)
                }
                clip.close()
                c.drawPath(clip, fill)
            }
            LiveMatchCentre.CHANGE -> Symbols.draw(view.context, c, "swap", cx, cy, 28 * k, ink)
            else -> card(c, fill, kind == LiveMatchCentre.RED, cx, cy, 28 * k)
        }
    }

    private fun drawStats(c: Canvas, d: LiveMatchCentre.Data) {
        val left = COL() * k
        val right = LiveTheme.right() * k
        val step = min(122f, BODY / d.stats.size) * k
        val hc = LiveTheme.readable(d.homeColor, LiveTheme.bg)
        val ac = LiveTheme.readable(d.awayColor, LiveTheme.bg)
        for (i in d.stats.indices) {
            val s = d.stats[i]
            val top = TOP * k + i * step
            val line = top + 38 * k
            value.color = LiveTheme.fg()
            c.drawText(s.home, left, line, value)
            c.drawText(s.away, right - value.measureText(s.away), line, value)
            soft.color = LiveTheme.fg2()
            centred(c, Ui.tr(pt(s.label), s.label), (left + right) / 2, line - 2 * k, 340 * k, soft)
            val y = top + 56 * k
            val high = 12 * k
            if (LiveMatchCentre.none(s)) {      // 0–0: a bar that says so, not half each
                fill.color = LiveTheme.pg(0x24FFFFFF)
                c.drawRoundRect(left, y, right, y + high, high / 2, high / 2, fill)
                continue
            }
            val share = LiveMatchCentre.share(s.home, s.away)
            val cut = if (share <= 0f || share >= 1f) 0f else 6 * k
            val at = left + (right - left - cut) * share
            fill.color = hc
            if (share > 0f) c.drawRoundRect(left, y, at, y + high, high / 2, high / 2, fill)
            fill.color = ac
            if (share < 1f) c.drawRoundRect(at + cut, y, right, y + high, high / 2, high / 2, fill)
        }
    }

    /** Both teams on a pitch, the home side from the top, each player in their place. */
    private fun drawTeams(c: Canvas, d: LiveMatchCentre.Data) {
        val left = COL() * k
        val right = LiveTheme.right() * k
        val top = TOP * k
        val foot = (TOP + BODY) * k
        val mid = (top + foot) / 2
        val cx = (left + right) / 2
        r.set(left, top, right, foot)
        val round = LiveTheme.sheetRound(k, 28f)
        val save = c.save()
        clip.rewind()
        clip.addRoundRect(r, round, round, Path.Direction.CW)
        c.clipPath(clip)
        fill.color = 0xFF24573A.toInt()
        c.drawRect(r, fill)
        fill.color = 0x47FFFFFF
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 3 * k
        c.drawLine(left, mid, right, mid, fill)
        c.drawCircle(cx, mid, 86 * k, fill)
        c.drawRect(cx - 130 * k, top - 4 * k, cx + 130 * k, top + 92 * k, fill)
        c.drawRect(cx - 130 * k, foot - 92 * k, cx + 130 * k, foot + 4 * k, fill)
        fill.style = Paint.Style.FILL
        under.color = 0xFFFFFFFF.toInt()
        c.drawText(d.homeLine.formation, left + 24 * k, top + 40 * k, under)
        c.drawText(d.awayLine.formation, left + 24 * k, foot - 22 * k, under)
        side(c, LiveMatchCentre.rows(d.homeLine), true, d.homeColor, left, right, top + 6 * k, mid)
        side(c, LiveMatchCentre.rows(d.awayLine), false, d.awayColor, left, right, mid, foot - 6 * k)
        c.restoreToCount(save)
    }

    private fun side(c: Canvas, rows: List<List<LiveMatchCentre.Player>>, home: Boolean, color: Int, left: Float, right: Float, top: Float, foot: Float) {
        if (rows.isEmpty()) return
        val step = (foot - top) / rows.size
        val rad = min(24 * k, step * 0.27f)
        for (i in rows.indices) {
            val at = if (home) i else rows.size - 1 - i
            val y = top + at * step + rad + 6 * k
            // Coming down the pitch, their left is the screen's right.
            val row = if (home) rows[i].reversed() else rows[i]
            val wide = (right - left) / row.size
            for (j in row.indices) {
                val x = left + (j + 0.5f) * wide
                fill.color = color or 0xFF000000.toInt()
                c.drawCircle(x, y, rad, fill)
                shirt.color = LiveCrest.ink(color)
                c.drawText(row[j].number, x - shirt.measureText(row[j].number) / 2, y + Ui.halfCap(shirt), shirt)
                // Never two names into each other: smaller first, then cut short.
                val full = under.textSize
                val room = min(wide, 190 * k) - 10 * k
                val w = under.measureText(row[j].short)
                if (w > room) under.textSize = full * max(0.8f, room / w)
                val fits = min(room, under.measureText(row[j].short) + 1)
                Marquee.line(c, row[j].short, x - fits / 2, y + rad + 26 * k, fits, under, k, false)
                under.textSize = full
            }
        }
    }

    private fun drawTable(c: Canvas, d: LiveMatchCentre.Data) {
        val left = COL() * k
        val right = LiveTheme.right() * k
        val cols = floatArrayOf(right - 188 * k, right - 100 * k, right - 22 * k)
        soft.color = LiveTheme.fg2()
        val heads = arrayOf(Ui.tr("J", "P"), Ui.tr("SG", "GD"), Ui.tr("Pts", "Pts"))
        for (i in heads.indices) c.drawText(heads[i], cols[i] - soft.measureText(heads[i]), (TOP + 32) * k, soft)
        val top = (TOP + HEAD) * k
        c.clipRect(left, top, right, top + ROWS * ROW * k)
        for (i in d.table.indices) {
            val y = top + (i * ROW - roll.value) * k
            if (y + ROW * k < top || y > (TOP + BODY) * k) continue
            val t = d.table[i]
            if (t.mine) {
                r.set(left, y + 2 * k, right, y + (ROW - 2) * k)
                fill.color = LiveTheme.pg(0x1AFFFFFF)
                val round = LiveTheme.rowRound(k, 22f)
                c.drawRoundRect(r, round, round, fill)
            }
            val cy = y + ROW * k / 2
            number.color = LiveTheme.fg2()
            c.drawText(t.rank, left + 52 * k - number.measureText(t.rank), cy + Ui.halfCap(number), number)
            LiveCrest.draw(c, view.context, t.logo, "", 0, left + 90 * k, cy, 42 * k, LiveTheme.bg, redraw)
            val p = if (t.mine) name else number
            p.color = LiveTheme.fg()
            // A long name a little smaller before it's cut.
            val size = p.textSize
            val room = cols[0] - 46 * k - left - 120 * k
            val wide = p.measureText(t.team)
            if (wide > room) p.textSize = size * max(0.8f, (room - 1) / wide)
            Marquee.line(c, t.team, left + 120 * k, cy + Ui.halfCap(p), room, p, k, t.mine)
            p.textSize = size
            number.color = LiveTheme.fg()
            c.drawText(t.played, cols[0] - number.measureText(t.played), cy + Ui.halfCap(number), number)
            c.drawText(t.difference, cols[1] - number.measureText(t.difference), cy + Ui.halfCap(number), number)
            val bold = number.typeface
            number.typeface = Ui.semibold
            c.drawText(t.points, cols[2] - number.measureText(t.points), cy + Ui.halfCap(number), number)
            number.typeface = bold
        }
    }

    private fun spoils(): String = Ui.tr("Os detalhes podem estragar o jogo", "Match details can spoil the match")
    private fun showIt(): String = Ui.tr("Mostrar a partida", "Show the match")

    /** Asked first, so opening it never spoils the match. */
    private fun drawAsk(c: Canvas) {
        val left = COL() * k
        var y = (TABS + 40) * k
        ask.color = LiveTheme.fg()
        y = lines(c, spoils(), left, y, ask, 48 * k)
        soft.color = LiveTheme.fg2()
        y = lines(c, Ui.tr("O placar e os lances ficam escondidos até você pedir.", "The score and events stay hidden until you say so."), left, y + 14 * k, soft, 36 * k)
        val words = showIt()
        val high = 72 * k
        r.set(left, y + 10 * k, left + tab.measureText(words) + 64 * k, y + 10 * k + high)
        fill.color = LiveTheme.tile
        val round = LiveTheme.button(high, LiveTheme.panelRound(16 * k))
        c.drawRoundRect(r, round, round, fill)
        if (Prefs.primeMotion()) Prefs.primeOutline(c, r, round, k)
        tab.color = LiveTheme.ink
        c.drawText(words, left + 32 * k, r.centerY() + Ui.halfCap(tab), tab)
    }

    /** Words over as many lines as they need; returns the next one's baseline. */
    private fun lines(c: Canvas, words: String, x: Float, y0: Float, p: Paint, step: Float): Float {
        var y = y0
        var line = ""
        for (w in words.jsplit(" ")) {
            val more = if (line.isEmpty()) w else "$line $w"
            if (line.isNotEmpty() && p.measureText(more) > WIDE * k) {
                c.drawText(line, x, y, p)
                y += step * Ui.grown()
                line = w
            } else line = more
        }
        c.drawText(line, x, y, p)
        return y + step * Ui.grown()
    }

    private fun kindOf(e: LiveMatchCentre.Event): String = when (e.kind) {
        LiveMatchCentre.GOAL -> if (e.ownGoal) Ui.tr("Gol contra", "Own goal") else Ui.tr("Gol", "Goal")
        LiveMatchCentre.RED -> Ui.tr("Cartão vermelho", "Red card")
        LiveMatchCentre.YELLOW -> Ui.tr("Cartão amarelo", "Yellow card")
        else -> Ui.tr("Substituição", "Change")
    }

    companion object {
        private const val WIDE = 600f
        private const val GAP = 48f
        private const val TABS = 64f
        private const val TOP = 164f
        private const val BODY = 852f
        private const val SIDE = 330f
        private const val LINE = 104
        private const val HALF = 72
        private const val HEAD = 52f
        private const val ROW = 80f
        private const val ROWS = 10
        private const val EVERY = 60_000L

        /** Where the column at the right starts. */
        private fun COL(): Float = LiveTheme.right() - WIDE

        /** Where the picture is, while it's open: left, top, width, height. */
        fun window(): FloatArray {
            val wide = COL() - GAP - LiveTheme.edge()
            return floatArrayOf(LiveTheme.edge(), TABS, wide, wide * 9 / 16)
        }

        /** The section a press lands on. Pure. */
        @JvmStatic
        fun stepSection(section: Int, dir: Int, count: Int): Int {
            return if (count == 0) 0 else Math.max(0, Math.min(count - 1, section + dir))
        }

        /** The story's line a press lands on: half-time is passed over; the same at either end. Pure. */
        @JvmStatic
        fun stepLine(story: List<LiveMatchCentre.Line>, focus: Int, dir: Int): Int {
            var to = focus + dir
            while (to in story.indices && story[to].event == null) to += dir
            return if (to in story.indices) to else focus
        }

        /** How far lines that high are scrolled with `focus` in the middle, never past either end. Pure. */
        @JvmStatic
        fun scroll(heights: IntArray, focus: Int, room: Float): Float {
            val all = heights.sum()
            if (all <= room || focus !in heights.indices) return 0f
            val mid = heights.take(focus).sum() + heights[focus] / 2f
            return max(0f, min(all - room, mid - room / 2))
        }

        /** How long until kick-off, in words. */
        fun untilStart(start: Long, now: Long): String {
            if (start <= 0) return ""
            val min = (start - now + 59_999) / 60_000
            if (min <= 0) return Ui.tr("Prestes a começar", "About to kick off")
            if (min >= 24 * 60) return ""
            return Ui.tr("Começa em ", "Kicks off in ") + (if (min < 60) "$min" + Ui.min() else "${min / 60}" + Ui.hr() + (if (min % 60 > 0) " ${min % 60}" + Ui.min() else ""))
        }

        /** The match's clock: "78 min", "Half-time", "Full-time", or as ESPN has it. */
        private fun clockOf(d: LiveMatchCentre.Data): String {
            val s = d.clock
            if (s == "HT") return Ui.tr("Intervalo", "Half-time")
            if (s == "FT") return Ui.tr("Fim de jogo", "Full-time")
            return if (s.endsWith("'")) s.replace("'", "") + Ui.min() else s
        }

        private fun rank(n: String): String = if (n.isEmpty()) "" else Ui.tr("Posição ", "Place ") + n

        /** A yellow or red card, `high` tall. */
        fun card(c: Canvas, p: Paint, red: Boolean, cx: Float, cy: Float, high: Float) {
            p.color = if (red) 0xFFD8232F.toInt() else 0xFFF2CF4A.toInt()
            c.drawRoundRect(cx - high * 0.36f, cy - high / 2, cx + high * 0.36f, cy + high / 2, high * 0.14f, high * 0.14f, p)
        }

        private fun nameOf(s: Int): String {
            return when (s) {
                LiveMatchCentre.TIMELINE -> Ui.tr("História", "Story")
                LiveMatchCentre.STATS -> Ui.tr("Estatísticas", "Stats")
                LiveMatchCentre.LINEUPS -> Ui.tr("Times", "Teams")
                else -> Ui.tr("Tabela", "Table")
            }
        }

        private fun pt(label: String): String {
            return when (label) {
                "Possession" -> "Posse de bola"
                "Shots" -> "Finalizações"
                "On target" -> "No alvo"
                "Corners" -> "Escanteios"
                "Saves" -> "Defesas"
                "Fouls" -> "Faltas"
                "Yellow cards" -> "Cartões amarelos"
                "Red cards" -> "Cartões vermelhos"
                "Offsides" -> "Impedimentos"
                else -> label
            }
        }
    }
}
