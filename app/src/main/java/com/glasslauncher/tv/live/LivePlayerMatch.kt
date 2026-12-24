package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent

/**
 * The player's Match Centre: over the lower part of the picture, the score, then the match's timeline, stats, lineups
 * and table; ◀ ▶ change section, ▲ ▼ move along a long one, Back closes. Read once a minute while it's open. While it
 * would spoil the match it asks first, showing no score. The design's colors, corners and focus.
 */
internal class LivePlayerMatch(private val view: LiveView) {
    private val slide = Spring.enter()
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fit = TextPaint()
    private lateinit var score: Paint
    private lateinit var teams: Paint
    private lateinit var small: Paint
    private lateinit var row: Paint
    private lateinit var rowSoft: Paint
    private lateinit var head: Paint
    private lateinit var pill: Paint
    private lateinit var ask: Paint
    private lateinit var say: Paint
    private lateinit var button: Paint
    private var k = 1f
    private var opened = false
    private var locked = false
    private var asking = false
    private var event: String? = ""
    private var reveal: Runnable? = null
    private var data: LiveMatchCentre.Data? = null
    private var sections = IntArray(0)
    private var section = 0
    private var first = 0
    private var readAt = 0L

    fun size(scale: Float) {
        k = scale
        score = Ui.text(Ui.displaySemibold, 56 * k, TEXT)
        teams = Ui.text(Ui.displaySemibold, 36 * k, TEXT)
        small = Ui.text(Ui.medium, 24 * k, SOFT)
        row = Ui.text(Ui.medium, 28 * k, TEXT)
        rowSoft = Ui.text(Ui.medium, 26 * k, SOFT)
        head = Ui.text(Ui.semibold, 22 * k, SOFT)
        pill = Ui.text(Ui.semibold, 26 * k, TEXT)
        ask = Ui.text(Ui.displaySemibold, 34 * k, TEXT)
        say = Ui.text(Ui.medium, 26 * k, SOFT)
        button = Ui.text(Ui.semibold, 28 * k, TEXT)
    }

    fun open(): Boolean {
        return opened
    }

    /** `locked`: asks first, and OK runs `reveal`. */
    fun show(event: String?, locked: Boolean, reveal: Runnable?) {
        this.event = event
        this.locked = locked
        this.reveal = reveal
        data = null
        sections = IntArray(0)
        first = 0
        section = first
        readAt = 0
        slide.snap(0f)
        slide.target = 1f
        opened = true
        read()
        LiveSpeech.say(view, Ui.tr("Central da partida", "Match Centre"))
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
        LiveMatchCentre.load(view.context, event) { d ->
            view.post {
                asking = false
                if (!opened || d == null) {
                    view.invalidate()
                    return@post
                }
                val firstRead = data == null
                val was = if (sections.size == 0) -1 else sections[Math.min(section, sections.size - 1)]
                data = d
                sections = LiveMatchCentre.sections(d)
                section = 0
                for (i in sections.indices) if (sections[i] == was) section = i
                if (firstRead) first = landing()
                view.invalidate()
            }
        }
    }

    private fun current(): Int {
        return if (sections.size == 0) -1 else sections[Math.min(section, sections.size - 1)]
    }

    /** Where a section opens: the table on the match's own sides, the rest at the top. */
    private fun landing(): Int {
        return if (current() == LiveMatchCentre.TABLE) Math.max(0, LiveMatchCentre.firstMine(data!!.table) - 2) else 0
    }

    /** How many rows the section has, and how many fit. */
    private fun count(): Int {
        val s = current()
        return if (s == LiveMatchCentre.TIMELINE) data!!.events.size else if (s == LiveMatchCentre.TABLE) data!!.table.size else 0
    }

    fun step(dt: Float): Boolean {
        if (opened && !locked && !asking && System.currentTimeMillis() - readAt > EVERY) read()
        return slide.step(dt)
    }

    /** ◀ ▶ ▲ ▼ and OK; true for those, so they don't reach what's under it. */
    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (locked || sections.size == 0) return true
                val to = stepSection(section, if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, sections.size)
                if (to != section) {
                    section = to
                    first = landing()
                    LiveSpeech.say(view, name(current()))
                    view.invalidate()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (locked || data == null) return true
                first = LiveMatchCentre.top(first + (if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1), room(), count())
                view.invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (locked) reveal!!.run()
                return true
            }
            else -> return false
        }
    }

    fun draw(c: Canvas) {
        val a = Ui.clamp(slide.value)
        c.save()
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)
        r.set(X * k, TOP * k, R * k, BOTTOM * k)
        val round = LiveTheme.sheetRound(k, 28f)
        fill.color = if (LiveTheme.appleGlass()) LiveTheme.sheet() else (LiveTheme.card and 0x00FFFFFF) or 0xF2000000.toInt()
        c.drawRoundRect(r, round, round, fill)
        LiveTheme.rim(c, r, round, 1.5f * k)
        if (locked) drawAsk(c)
        else if (data == null) drawNote(c, if (asking) Ui.tr("Carregando a partida…", "Loading the match…") else Ui.tr("Não foi possível ler a partida", "Couldn't read this match"))
        else {
            drawHeader(c)
            if (sections.size == 0) drawNote(c, Ui.tr("Mais detalhes no início da partida", "More details at kick-off"))
            else {
                drawPills(c)
                when (current()) {
                    LiveMatchCentre.TIMELINE -> drawTimeline(c)
                    LiveMatchCentre.STATS -> drawStats(c)
                    LiveMatchCentre.LINEUPS -> drawLineups(c)
                    else -> drawTable(c)
                }
            }
        }
        c.restore()
    }

    private fun drawNote(c: Canvas, words: String) {
        c.drawText(words, (X + PAD) * k, (TOP + 200) * k, say)
    }

    private fun drawHeader(c: Canvas) {
        val d = data!!
        val y = (TOP + 74) * k
        var x = (X + PAD) * k
        val line = if (d.state == "pre") d.home + " v " + d.away else d.home + "  " + d.homeScore + "–" + d.awayScore + "  " + d.away
        c.drawText(line, x, y, score)
        x += score.measureText(line) + 32 * k
        c.drawText(ellipsize(d.clock + (if (d.league.isEmpty()) "" else "  ·  " + d.league), small, (R - PAD) * k - x), x, y, small)
    }

    private fun drawPills(c: Canvas) {
        var x = (X + PAD) * k
        val y = (TOP + 106) * k
        val h = 52 * k
        for (i in sections.indices) {
            val words = name(sections[i])
            val w = pill.measureText(words) + 44 * k
            r.set(x, y, x + w, y + h)
            val on = i == section
            fill.color = if (on) LiveTheme.tile else 0x1FFFFFFF
            c.drawRoundRect(r, h / 2, h / 2, fill)
            pill.color = if (on) LiveTheme.ink else TEXT
            c.drawText(words, x + 22 * k, y + h / 2 + Ui.halfCap(pill), pill)
            x += w + 14 * k
        }
        val more = count() - room()
        if (more > 0) {
            head.textAlign = Paint.Align.RIGHT
            c.drawText(Ui.tr("▲ ▼ para rolar", "▲ ▼ to scroll"), (R - PAD) * k, y + h / 2 + Ui.halfCap(head), head)
            head.textAlign = Paint.Align.LEFT
        }
    }

    private fun bodyTop(): Float {
        return (TOP + 190) * k
    }

    private fun drawTimeline(c: Canvas) {
        val list = data!!.events
        val y = bodyTop()
        val mid = (X + R) / 2 * k
        val show = Math.min(list.size, first + room())
        for (i in first until show) {
            val e = list[i]
            val line = y + (i - first + 1) * LINE * k - 10 * k
            val half = 330 * k
            val dot = if (e.home) mid - 60 * k else mid + 60 * k
            fill.color = if (e.kind == LiveMatchCentre.GOAL) GOAL else if (e.kind == LiveMatchCentre.YELLOW) YELLOW else if (e.kind == LiveMatchCentre.RED) RED else 0x66FFFFFF
            c.drawCircle(dot, line - 9 * k, 9 * k, fill)
            rowSoft.textAlign = Paint.Align.CENTER
            c.drawText(e.minute, mid, line, rowSoft)
            rowSoft.textAlign = Paint.Align.LEFT
            val who = (if (e.kind == LiveMatchCentre.GOAL) Ui.tr("Gol: ", "Goal: ") else if (e.kind == LiveMatchCentre.CHANGE) "" else if (e.kind == LiveMatchCentre.RED) Ui.tr("Vermelho: ", "Red: ") else "") + e.who
            row.textAlign = if (e.home) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(ellipsize(who, row, half + 180 * k), if (e.home) mid - 84 * k else mid + 84 * k, line, row)
            row.textAlign = Paint.Align.LEFT
        }
    }

    private fun drawStats(c: Canvas) {
        val list = data!!.stats
        val y = bodyTop()
        val left = (X + PAD) * k
        val right = (R - PAD) * k
        val mid = (left + right) / 2
        val step = 54 * k
        val barL = left + 90 * k
        val barR = right - 90 * k
        val labelW = 150 * k
        val rows = Math.min(list.size, 9)
        for (i in 0 until rows) {
            val s = list[i]
            val line = y + (i + 1) * step - 16 * k
            val share = LiveMatchCentre.share(s.home, s.away)
            c.drawText(s.home, left, line, row)
            row.textAlign = Paint.Align.RIGHT
            c.drawText(s.away, right, line, row)
            row.textAlign = Paint.Align.LEFT
            rowSoft.textAlign = Paint.Align.CENTER
            c.drawText(Ui.tr(pt(s.label), s.label), mid, line, rowSoft)
            rowSoft.textAlign = Paint.Align.LEFT
            val t = line - 8 * k
            val b = line + 2 * k
            val homeEnd = mid - labelW
            val awayStart = mid + labelW
            fill.color = 0x1FFFFFFF
            c.drawRoundRect(barL, t, homeEnd, b, 5 * k, 5 * k, fill)
            c.drawRoundRect(awayStart, t, barR, b, 5 * k, 5 * k, fill)
            if (LiveMatchCentre.none(s)) continue      // 0–0: bars that say so, not half each
            fill.color = LiveTheme.tile
            val len = homeEnd - barL
            c.drawRoundRect(homeEnd - len * share, t, homeEnd, b, 5 * k, 5 * k, fill)
            fill.color = TEXT
            c.drawRoundRect(awayStart, t, awayStart + (barR - awayStart) * (1 - share), b, 5 * k, 5 * k, fill)
        }
    }

    private fun drawLineups(c: Canvas) {
        val d = data!!
        val mid = (X + R) / 2 * k
        drawSide(c, d.homeName, d.homeLine, (X + PAD) * k, mid - 20 * k)
        drawSide(c, d.awayName, d.awayLine, mid + 20 * k, (R - PAD) * k)
    }

    private fun drawSide(c: Canvas, team: String, line: LiveMatchCentre.Lineup, left: Float, right: Float) {
        val y = bodyTop() + 22 * k
        val step = 40 * k
        val title = team + (if (line.formation.isEmpty()) "" else "  ·  " + line.formation)
        c.drawText(ellipsize(title, head, right - left), left, y, head)
        // Two columns of six and five: all eleven fit under the title.
        val half = (line.starters.size + 1) / 2
        val width = (right - left) / 2
        for (i in line.starters.indices) {
            val p = line.starters[i]
            val col = if (i < half) 0 else 1
            val at = if (i < half) i else i - half
            val x = left + col * width
            val ly = y + (at + 1) * step + 12 * k
            rowSoft.textAlign = Paint.Align.RIGHT
            c.drawText(p.number, x + 44 * k, ly, rowSoft)
            rowSoft.textAlign = Paint.Align.LEFT
            c.drawText(ellipsize(p.name, row, width - 70 * k), x + 60 * k, ly, row)
        }
    }

    private fun drawTable(c: Canvas) {
        val d = data!!
        val left = (X + PAD) * k
        val right = (R - PAD) * k
        val y = bodyTop() + 22 * k
        val cols = floatArrayOf(right - 480 * k, right - 400 * k, right - 320 * k, right - 240 * k, right - 150 * k, right)
        val names = arrayOf("P", "W", "D", "L", "GD", "Pts")
        head.textAlign = Paint.Align.RIGHT
        for (i in cols.indices) c.drawText(names[i], cols[i], y, head)
        head.textAlign = Paint.Align.LEFT
        val show = Math.min(d.table.size, first + room())
        for (i in first until show) {
            val t = d.table[i]
            val line = y + (i - first + 1) * LINE * k
            if (t.mine) {
                fill.color = 0x1FFFFFFF
                r.set(left - 16 * k, line - 36 * k, right + 16 * k, line + 12 * k)
                c.drawRoundRect(r, 12 * k, 12 * k, fill)
            }
            rowSoft.textAlign = Paint.Align.RIGHT
            c.drawText(t.rank, left + 34 * k, line, rowSoft)
            rowSoft.textAlign = Paint.Align.LEFT
            c.drawText(ellipsize(t.team, row, cols[0] - left - 150 * k), left + 56 * k, line, row)
            val vals = arrayOf(t.played, t.won, t.drawn, t.lost, t.difference, t.points)
            row.textAlign = Paint.Align.RIGHT
            for (j in vals.indices) c.drawText(vals[j], cols[j], line, row)
            row.textAlign = Paint.Align.LEFT
        }
    }

    /** Asked first, so opening it never spoils the match. */
    private fun drawAsk(c: Canvas) {
        val left = (X + PAD) * k
        val y = (TOP + 150) * k
        c.drawText(Ui.tr("A central da partida pode estragar o jogo", "Match Centre can spoil the match"), left, y, ask)
        c.drawText(Ui.tr("O placar e os lances ficam escondidos até você pedir.", "The score and events stay hidden until you say so."), left, y + 48 * k, say)
        val words = Ui.tr("Mostrar a partida", "Show the match")
        val w = button.measureText(words) + 64 * k
        r.set(left, y + 90 * k, left + w, y + 170 * k)
        fill.color = LiveTheme.tile
        val round = LiveTheme.button(80 * k, LiveTheme.panelRound(16 * k))
        c.drawRoundRect(r, round, round, fill)
        button.color = LiveTheme.ink
        c.drawText(words, r.left + 32 * k, r.centerY() + Ui.halfCap(button), button)
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        private val X: Float get() = LiveTheme.edge()
        private val R: Float get() = LiveTheme.right()
        private const val TOP = 330f
        private const val BOTTOM = 1040f
        private const val PAD = 40f
        private const val BODY = 500f
        private const val LINE = 50f
        private const val TEXT = 0xFFF5F5F7.toInt()
        private const val SOFT = 0xB3F5F5F7.toInt()
        private const val GOAL = 0xFF30D158.toInt()
        private const val YELLOW = 0xFFFFD60A.toInt()
        private const val RED = 0xFFFF453A.toInt()
        private const val EVERY = 60_000L

        private fun room(): Int {
            return ((BODY - 44) / LINE).toInt()
        }

        /** The section a press lands on. Pure. */
        @JvmStatic
        fun stepSection(section: Int, dir: Int, count: Int): Int {
            return if (count == 0) 0 else Math.max(0, Math.min(count - 1, section + dir))
        }

        private fun name(s: Int): String {
            return when (s) {
                LiveMatchCentre.TIMELINE -> Ui.tr("Linha do tempo", "Timeline")
                LiveMatchCentre.STATS -> Ui.tr("Estatísticas", "Stats")
                LiveMatchCentre.LINEUPS -> Ui.tr("Escalações", "Lineups")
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
