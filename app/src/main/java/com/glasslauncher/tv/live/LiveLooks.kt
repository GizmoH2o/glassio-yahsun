package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import kotlin.math.max
import kotlin.math.min

/**
 * Live TV's look (Settings › Live TV look): the looks in a row with the one in focus large over them, its guide or its
 * player as it would be on this TV; one look for each part of the day; the setups (a look and how Live TV behaves); and
 * one's own, made of the others' parts. Measurements in a 1920×1080 space.
 */
internal class LiveLooks(private val view: LiveView, private val live: Live, private val host: Host) {
    interface Host {
        /** The look, or what it stands on, changed: everything again. */
        fun restyled()

        /** A setup changed these settings (LiveOptions' names): whatever has read them reads them again. */
        fun behaves(changed: Set<String>)
    }

    private val art = LiveLookArt(view, live)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var k = 1f
    private lateinit var title: Paint
    private lateinit var name: Paint
    private lateinit var label: Paint
    private lateinit var small: Paint
    private lateinit var tag: Paint
    private lateinit var body: TextPaint
    private var column = 0f

    private var page = CHOOSE
    /** Where Back goes from here; none: out. */
    private val from = ArrayList<Int>()

    private class Item(val look: String?, val name: String, val about: String, val tag: String, val make: Boolean = false)

    private var items: List<Item> = emptyList()
    private var place = 0
    private val slide = Spring.scroll()
    /** The preview coming in over the one before. */
    private val fade = Spring.enter(1f)
    private var shown = ""
    private var shownPlayer = false
    private var before = ""
    private var beforePlayer = false
    private var player = false
    /** The part of the day a look is chosen for. */
    private var part = LiveTheme.DAY
    /** What was in use before the last one used here, for Undo (LiveTheme.kept, its name). */
    private var undo: String? = null
    private var undoName = ""

    private var column4 = 1
    private var setup = 0
    private val setupsTop = Spring.scroll()
    private var lines = LiveSetup.ALL_LINES
    private var row = 0
    private var making = IntArray(LiveTheme.PARTS + 1)

    fun size(scale: Float) {
        k = scale
        val white = LiveTheme.pg(WHITE)
        val soft = LiveTheme.fg2()
        title = Ui.text(Ui.displaySemibold, 44 * k, white)
        name = Ui.text(Ui.displaySemibold, 54 * k, white)
        label = Ui.text(Ui.semibold, 28 * k, white)
        small = Ui.text(Ui.medium, 25 * k, soft)
        tag = Ui.text(Ui.semibold, 25 * k, LiveTheme.readable(LiveTheme.text, LiveTheme.bg))
        body = TextPaint(Ui.text(Ui.regular, 27 * k, soft))
        about = null
        art.forget()
    }

    fun step(dt: Float): Boolean = slide.step(dt) or fade.step(dt) or setupsTop.step(dt)

    // MARK: - Opening

    fun open(p: Int) {
        from.clear()
        part = LiveTheme.DAY
        go(p)
    }

    private fun go(p: Int) {
        page = p
        row = 0
        when (p) {
            CHOOSE -> choosing()
            SETUPS -> LiveSetup.on(context)?.let { on -> setup = LiveSetup.ALL.indexOf(on.first) }
            SETUP -> {
                val on = LiveSetup.on(context)
                lines = if (on?.first === LiveSetup.ALL[setup]) on.second else LiveSetup.ALL_LINES
                row = SETUP_LINES
            }
            MAKE -> making = LiveTheme.partsIn(LiveTheme.shownAt(part))
        }
        if (p == SETUPS) setupsTop.snap(setupsAt())
        fade.snap(1f)
        shown = ""
        art.forget()
        window()
        say()
        view.invalidate()
    }

    private fun into(p: Int) {
        from.add(page)
        go(p)
    }

    /** Back: whether it went to the page before. */
    fun back(): Boolean {
        val p = from.removeLastOrNull() ?: return false
        if (p == TIMES) column4 = max(0, TIMES_OF.indexOf(part))
        go(p)
        return true
    }

    private fun choosing() {
        val c = context
        val out = ArrayList<Item>()
        val now = LiveTheme.chosen(part)
        if (part != LiveTheme.DAY) out.add(Item(null, if (part == LiveTheme.LATE) Ui.tr("Como à noite", "Like the night") else Ui.tr("Como de dia", "Like the day"),
            Ui.tr("Nenhum visual só para esta hora.", "No look of its own for this time."), ""))
        val mine = LiveDesigns.mine(c)
        for (d in mine) {
            val code = LiveTheme.partsOf(d.code)?.let { LiveTheme.codeOf(it) } ?: continue      // (one from before, in today's digits)
            if (out.none { it.look == code }) out.add(Item(code, d.name, LiveTheme.styleAbout(LiveTheme.CUSTOM), Ui.tr("Seu", "Yours")))
        }
        if (now != null && now.length > 2 && out.none { it.look == now }) out.add(Item(now, LiveTheme.styleName(LiveTheme.CUSTOM), LiveTheme.styleAbout(LiveTheme.CUSTOM), Ui.tr("Seu", "Yours")))
        for (d in LiveTheme.ORDER) if (d != LiveTheme.CUSTOM) out.add(Item(d.toString(), LiveTheme.styleName(d), LiveTheme.styleAbout(d),
            if (d == LiveTheme.CINEMA) Ui.tr("Igual ao Início", "Matches Home") else if (d >= LiveTheme.GOOGLE) Ui.tr("Novo", "New") else ""))
        out.add(Item(null, Ui.tr("Faça o seu", "Make your own"), LiveTheme.styleAbout(LiveTheme.CUSTOM), "", make = true))
        items = out
        place = max(0, items.indexOfFirst { it.look == now && !it.make })
        slide.snap(firstShown())
        if (undo != null && LiveTheme.kept() == undo) undo = null
    }

    private val context: Context get() = view.context

    // MARK: - Keys

    fun key(code: Int) {
        val dx = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else 0
        val dy = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else if (code == KeyEvent.KEYCODE_DPAD_DOWN) 1 else 0
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (dx == 0 && dy == 0 && !ok) return
        when (page) {
            CHOOSE -> chooseKey(dx, dy, ok)
            TIMES -> if (ok) { part = TIMES_OF[column4]; undo = null; into(CHOOSE) } else move { column4 = (column4 + dx).coerceIn(0, 3) }
            SETUPS -> if (ok) into(SETUP) else move {
                val to = setup + dx + dy * SETUPS_ACROSS
                if (to in LiveSetup.ALL.indices && (dx == 0 || to / SETUPS_ACROSS == setup / SETUPS_ACROSS)) setup = to
                setupsTop.target = setupsAt()
            }
            SETUP -> setupKey(dy, ok)
            MAKE -> makeKey(dx, dy, ok)
        }
        view.invalidate()
    }

    /** How far the setups are scrolled: the last row ends at the foot of the screen. */
    private fun setupsAt(): Float = min((setup / SETUPS_ACROSS).toFloat(), (LiveSetup.ALL.size - 1) / SETUPS_ACROSS - 0.38f)

    private inline fun move(how: () -> Unit) {
        val was = column4 * 100 + setup
        how()
        if (column4 * 100 + setup != was) say()
    }

    private fun chooseKey(dx: Int, dy: Int, ok: Boolean) {
        if (dy != 0) {
            player = !player
            window()
            LiveSpeech.say(view, half())
        } else if (dx != 0) {
            val to = (place + dx).coerceIn(0, items.size - 1)
            if (to == place) return
            place = to
            slide.target = firstShown()
            window()
            say()
        } else if (ok) {
            val it = items[place]
            if (it.make) { into(MAKE); return }
            val now = LiveTheme.chosen(part)
            if (it.look != now) {
                undoName = lookName(LiveTheme.shownAt(part))
                undo = LiveTheme.kept()
                LiveTheme.choose(context, part, it.look)
            } else {
                val u = undo ?: return
                undo = null
                LiveTheme.putBack(context, u)
                place = max(0, items.indexOfFirst { x -> x.look == LiveTheme.chosen(part) && !x.make })
                slide.target = firstShown()
            }
            host.restyled()
            window()
            LiveSpeech.say(view, LiveSpeech.join(items[place].name, useWords()))
        }
    }

    private fun setupKey(dy: Int, ok: Boolean) {
        val s = LiveSetup.ALL[setup]
        if (dy != 0) {
            row = (row + dy).coerceIn(0, SETUP_LINES)
            say()
            return
        }
        if (!ok) return
        val on = LiveSetup.on(context)
        if (row < SETUP_LINES) {
            if (on?.first === s) { view.notices.flash(Ui.tr("Desfaça primeiro para mudar o que ela faz", "Undo it first to change what it does")); return }
            lines = lines xor (1 shl row)
            window()
            say()
            return
        }
        if (on?.first !== s && lines == 0) return
        host.behaves(if (on?.first === s) LiveSetup.undo(context) else s.use(context, lines))
        window()
        say()
    }

    private fun makeKey(dx: Int, dy: Int, ok: Boolean) {
        if (dy != 0) {
            row = (row + dy).coerceIn(0, MADE.size)
            say()
            return
        }
        if (row < MADE.size) {
            val p = MADE[row]
            val list = LiveTheme.sources(p)
            val at = max(0, list.indexOf(making[p]))
            making[p] = list[(at + (if (ok) 1 else dx) + list.size) % list.size]
            say()
            return
        }
        if (ok) save()
    }

    private fun save() {
        val c = context
        val code = LiveTheme.codeOf(making)
        LiveNamePad.ask(c, Ui.tr("Nome do visual", "Name this look"), "", LiveNamePad.Done { named ->
            if (!LiveDesigns.keep(c, named, code)) {
                view.notices.flash(Ui.tr("Meus visuais está cheio (20): apague um", "My looks is full (20): delete one"))
                return@Done
            }
            undoName = lookName(LiveTheme.shownAt(part))
            undo = LiveTheme.kept()
            // Its row size is part of it: the guide goes back to the look's own.
            LiveOptions.setGuideRows(c, LiveOptions.ROWS_LOOK)
            LiveGuideLayout.size = LiveOptions.ROWS_LOOK
            LiveTheme.choose(c, part, code)
            host.restyled()
            if (from.lastOrNull() == CHOOSE) from.removeLastOrNull()
            go(CHOOSE)
        })
    }

    private fun half(): String = if (player) Ui.tr("Player", "Player") else Ui.tr("Guia", "Guide")

    /** What's in focus, read out. */
    private fun say() {
        LiveSpeech.say(view, when (page) {
            CHOOSE -> items.getOrNull(place)?.let { LiveSpeech.join(it.name, it.about, useWords()) } ?: ""
            TIMES -> LiveSpeech.join(partName(TIMES_OF[column4]), partHours(TIMES_OF[column4]), lookName(LiveTheme.shownAt(TIMES_OF[column4])))
            SETUPS -> LiveSetup.ALL[setup].let { LiveSpeech.join(it.name(), it.about()) }
            SETUP -> LiveSetup.ALL[setup].let { s -> if (row == SETUP_LINES) LiveSpeech.join(s.name(), setupWords()) else LiveSpeech.join(lineName(row), s.words(row), if (lines and (1 shl row) != 0) Ui.tr("Ligado", "On") else Ui.tr("Como está", "Left as it is")) }
            else -> if (row == MADE.size) Ui.tr("Guardar como meu visual", "Save as my look") else LiveSpeech.join(LiveTheme.partName(MADE[row]), madeName(MADE[row]))
        })
    }

    // MARK: - The preview, and the video in it

    private fun boxLeft(): Float = LiveTheme.right() - BOX_W

    /** The look drawn large, and whether the video shows through it (where one plays). */
    private fun look(): String = when (page) {
        CHOOSE -> items.getOrNull(place)?.let { if (it.make) null else it.look ?: LiveTheme.shownAt(if (part == LiveTheme.LATE && LiveTheme.chosen(LiveTheme.EVENING) != null) LiveTheme.EVENING else LiveTheme.DAY) } ?: LiveTheme.codeOf(LiveTheme.partsIn(LiveTheme.shownAt(part)))
        SETUP -> if (lines and 1 != 0) LiveSetup.ALL[setup].look.toString() else LiveTheme.shownAt(LiveTheme.DAY)
        else -> LiveTheme.codeOf(making)
    }

    private fun large(): Boolean = page == CHOOSE || page == SETUP
    private fun asPlayer(): Boolean = page == SETUP || player

    /** Where the video is, in 1920×1080; null: not on this page. */
    fun window(): FloatArray? {
        val x = boxLeft()
        var box: FloatArray? = null
        if (large()) {
            box = floatArrayOf(x, BOX_Y, BOX_W, BOX_H)
            if (!asPlayer()) LiveTheme.asLook(look(), Runnable {
                val s = BOX_W / 1920
                if (!LiveTheme.clear()) box = floatArrayOf(x + LiveGuideLayout.P_X * s, BOX_Y + LiveGuideLayout.P_Y * s, LiveGuideLayout.P_W * s, LiveGuideLayout.P_H * s)
            })
        }
        live.setWindow(box)
        return box
    }

    /** What the page leaves open for the preview: nothing without one. */
    fun hole(out: RectF): Boolean {
        if (!large() || live.playing() == null) return false
        out.set(boxLeft() * k, BOX_Y * k, (boxLeft() + BOX_W) * k, (BOX_Y + BOX_H) * k)
        return true
    }

    private fun drawPreview(c: Canvas) {
        r.set(boxLeft() * k, BOX_Y * k, (boxLeft() + BOX_W) * k, (BOX_Y + BOX_H) * k)
        val box = RectF(r)
        val now = look()
        val p = asPlayer()
        val video = live.playing() != null
        if (page == MAKE) {
            art.rounded(c, box, 22 * k) { art.drawOwn(c, now, false, box) }
        } else {
            if (now != shown || p != shownPlayer) {
                before = shown
                beforePlayer = shownPlayer
                shown = now
                shownPlayer = p
                if (before.isNotEmpty()) { fade.snap(0f); fade.target = 1f }
            }
            val a = Ui.clamp(fade.value)
            art.rounded(c, box, 22 * k) {
                if (a < 0.995f) art.draw(c, before, beforePlayer, video, box, if (beforePlayer != p) 1 - a else 1f)
                art.draw(c, now, p, video, box, a)
            }
        }
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 1.5f * k
        fill.color = LiveTheme.pg(0x33FFFFFF)
        c.drawRoundRect(box, 22 * k, 22 * k, fill)
        fill.style = Paint.Style.FILL
    }

    // MARK: - Drawing

    fun draw(c: Canvas) {
        if (art.read()) view.postInvalidateOnAnimation()
        val x = LiveTheme.edge()
        column = (boxLeft() - 48 - x) * k
        when (page) {
            CHOOSE -> drawChoose(c, x)
            TIMES -> drawTimes(c, x)
            SETUPS -> drawSetups(c, x)
            SETUP -> drawSetup(c, x)
            else -> drawMake(c, x)
        }
        view.postInvalidateDelayed(2000)      // the guide's own shows, as they come
    }

    private var about: StaticLayout? = null
    private var aboutText = ""

    private fun words(c: Canvas, text: String, x: Float, top: Float, width: Float, most: Int): Float {
        if (about == null || aboutText != text || about!!.width != Math.round(width)) {
            aboutText = text
            about = layout(text, width, most)
        }
        c.save()
        c.translate(x, top)
        about!!.draw(c)
        c.restore()
        return top + about!!.height
    }

    private fun layout(text: String, width: Float, most: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, body, max(1, Math.round(width))).setLineSpacing(0f, 1.12f).setMaxLines(most).setEllipsize(TextUtils.TruncateAt.END).build()

    /** A pill with words: `on` as what's selected. Its right end. */
    private fun pill(c: Canvas, text: String, left: Float, top: Float, h: Float, on: Boolean): Float {
        r.set(left, top, left + label.measureText(text) + 56 * k, top + h)
        val rr = LiveTheme.button(h, LiveTheme.panelRound(16 * k))
        if (on) LiveFocus.plate(c, r, rr, k, shadow = true) else plate(c, rr)
        label.color = if (on) LiveTheme.ink else LiveTheme.pg(WHITE)
        c.drawText(text, r.left + 28 * k, r.centerY() + Ui.halfCap(label), label)
        label.color = LiveTheme.pg(WHITE)
        return r.right
    }

    private fun plate(c: Canvas, rr: Float) {
        fill.color = if (LiveTheme.lightPage()) LiveTheme.pg(0x14FFFFFF) else (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
        c.drawRoundRect(r, rr, rr, fill)
        LiveTheme.rim(c, r, rr, 1.5f * k)
    }

    private fun useWords(): String {
        val it = items[place]
        return if (it.make) Ui.tr("Começar", "Start") else if (it.look != LiveTheme.chosen(part)) Ui.tr("Usar este visual", "Use this look") else if (undo != null) Ui.tr("Desfazer", "Undo") else Ui.tr("Em uso", "In use")
    }

    private fun drawChoose(c: Canvas, x: Float) {
        c.drawText(if (part == LiveTheme.DAY && from.isEmpty()) Ui.tr("Visual da TV ao vivo", "Live TV look") else partName(part), x * k, 100 * k, title)
        // Which half of it is shown: ▲ ▼.
        var right = LiveTheme.right() * k
        for (p in booleanArrayOf(true, false)) {
            val t = if (p) Ui.tr("Player", "Player") else Ui.tr("Guia", "Guide")
            val w = label.measureText(t) + 56 * k
            r.set(right - w, 56 * k, right, 112 * k)
            val rr = r.height() / 2
            if (p == player) { fill.color = LiveTheme.pg(0xE6FFFFFF.toInt()); c.drawRoundRect(r, rr, rr, fill) }
            label.color = if (p == player) LiveTheme.bg or 0xFF000000.toInt() else LiveTheme.pg(WHITE)
            c.drawText(t, r.left + 28 * k, r.centerY() + Ui.halfCap(label), label)
            right = r.left - 8 * k
        }
        label.color = LiveTheme.pg(WHITE)
        c.drawText("▲ ▼", right - small.measureText("▲ ▼") - 8 * k, 84 * k + Ui.halfCap(small), small)
        drawPreview(c)
        val it = items[place]
        val left = x * k
        if (it.tag.isNotEmpty()) c.drawText(it.tag, left, (186 - 14 * (Ui.grown() - 1f) / 0.3f) * k, tag)
        Marquee.line(c, it.name, left, 252 * k, column, name, k, true)
        val end = words(c, it.about, left, 282 * k, column, 6)
        val top = max(end + 34 * k, 420 * k)
        pill(c, useWords(), left, top, 76 * k, true)
        val now = LiveTheme.chosen(part)
        val said = if (it.make) "" else if (it.look == now) {
            if (LiveTheme.shownAt(part) != LiveTheme.shownAt(partNow())) Ui.tr("Aparece na hora dele; agora é ", "It shows at its own time; now it's ") + lookName(LiveTheme.shownAt(partNow())) + "."
            else if (undo != null) Ui.tr("Toda a TV ao vivo já está com ele. Antes: ", "All of Live TV has it now. Before: ") + undoName + "."
            else Ui.tr("É o que você tem.", "This is the one you have.")
        } else Ui.tr("Você tem ", "You have ") + lookName(LiveTheme.shownAt(part)) + "."
        if (said.isNotEmpty()) {
            val l = layout(said, column, 3)
            c.save()
            c.translate(left, top + 100 * k)
            l.draw(c)
            c.restore()
        }
        val first = slide.value
        for (i in items.indices) {
            val tx = x + (i - first) * TILE_STEP
            if (tx > 1920 || tx + TILE_W < 0) continue
            drawTile(c, i, tx, now)
        }
    }

    private fun drawTile(c: Canvas, i: Int, tx: Float, now: String?) {
        val it = items[i]
        r.set(tx * k, TILE_Y * k, (tx + TILE_W) * k, (TILE_Y + TILE_H) * k)
        val box = RectF(r)
        val rr = 18 * k
        if (i == place) {
            SoftShadow.draw(c, box, rr, 26 * k, 10 * k, 0x80000000.toInt())
            LiveFocus.frame(c, box, rr, 6 * k)
        }
        if (it.look != null) art.rounded(c, box, rr) { art.drawSmall(c, it.look, box) }
        else {
            plate(c, rr)
            Symbols.draw(context, c, if (it.make) "tune" else "schedule", box.centerX(), box.centerY(), 54 * k, LiveTheme.pg(WHITE))
        }
        val used = it.look == now && !it.make
        val base = box.bottom + 40 * k
        small.color = if (i == place) LiveTheme.pg(WHITE) else LiveTheme.fg2()
        Marquee.line(c, it.name, box.left, base, box.width(), small, k, i == place)
        small.color = LiveTheme.fg2()
        if (used) c.drawText(Ui.tr("Em uso", "In use"), box.left, base + 36 * k, tag)
    }

    private fun firstShown(): Float = min(max(0, items.size - VISIBLE), max(0, place - 2)).toFloat()

    private fun drawTimes(c: Canvas, x: Float) {
        c.drawText(Ui.tr("Conforme a hora do dia", "By the time of day"), x * k, 100 * k, title)
        words(c, Ui.tr("Um visual o dia todo, ou um para cada parte dele. Ele muda entre um programa e outro, nunca no meio de um.",
            "One look all day, or one for each part of it. It changes between shows, never in the middle of one."), x * k, 124 * k, 1500 * k, 2)
        val gap = 24f
        val w = (LiveTheme.right() - x - 3 * gap) / 4
        val h = w * 9 / 16
        for (i in 0..3) {
            val p = TIMES_OF[i]
            val left = x + i * (w + gap)
            val on = i == column4
            Symbols.draw(context, c, TIME_ICONS[i], (left + 19) * k, 258 * k, 38 * k, LiveTheme.pg(WHITE))
            c.drawText(partName(p), (left + 52) * k, 258 * k + Ui.halfCap(label), label)
            c.drawText(partHours(p), left * k, 316 * k, small)
            val a = RectF(left * k, 350 * k, (left + w) * k, (350 + h) * k)
            val b = RectF(a.left, a.bottom + 14 * k, a.right, a.bottom + (14 + h) * k)
            if (on) {
                r.set(a.left - 12 * k, a.top - 12 * k, a.right + 12 * k, b.bottom + 12 * k)
                LiveFocus.frame(c, r, 26 * k, 6 * k)
            }
            val look = LiveTheme.shownAt(p)
            art.rounded(c, a, 16 * k) { art.draw(c, look, false, false, a) }
            art.rounded(c, b, 16 * k) { art.draw(c, look, true, false, b) }
            Marquee.line(c, lookName(look), left * k, b.bottom + 58 * k, w * k, label, k, on)
            if (LiveTheme.chosen(p) == null) c.drawText(if (p == LiveTheme.LATE && LiveTheme.chosen(LiveTheme.EVENING) != null) Ui.tr("Como à noite", "Like the night") else Ui.tr("Como de dia", "Like the day"), left * k, b.bottom + 96 * k, small)
        }
        c.drawText(Ui.tr("OK escolhe o visual desta parte do dia", "OK chooses the look for this part of the day"), x * k, 1000 * k, small)
    }

    private fun drawSetups(c: Canvas, x: Float) {
        val gap = 24f
        val w = (LiveTheme.right() - x - (SETUPS_ACROSS - 1) * gap) / SETUPS_ACROSS
        val h = w * 9 / 16
        val used = LiveSetup.on(context)?.first
        c.drawText(Ui.tr("Conjuntos", "Setups"), x * k, 100 * k, title)
        words(c, Ui.tr("Um visual e o jeito da TV ao vivo, ligados juntos. Cada linha pode ficar como está, e um aperto desfaz tudo.",
            "A look and how Live TV behaves, switched on together. Each line can be left as you have it, and one press undoes the whole thing."), x * k, 124 * k, 1640 * k, 2)
        c.save()
        c.clipRect(0f, 206 * k, 1920 * k, 1080 * k)
        for (i in LiveSetup.ALL.indices) {
            val s = LiveSetup.ALL[i]
            val left = x + i % SETUPS_ACROSS * (w + gap)
            val top = 226 + (i / SETUPS_ACROSS - setupsTop.value) * SETUP_STEP
            if (top > 1080 || top + SETUP_STEP < 206) continue
            val a = RectF(left * k, top * k, (left + w) * k, (top + h) * k)
            val on = i == setup
            if (on) {
                SoftShadow.draw(c, a, 16 * k, 26 * k, 10 * k, 0x80000000.toInt())
                LiveFocus.frame(c, a, 16 * k, 6 * k)
            }
            art.rounded(c, a, 16 * k) { art.draw(c, s.look.toString(), true, false, a) }
            var y = a.bottom + 48 * k
            val mark = if (s === used) Ui.tr("Em uso", "In use") else ""
            val room = w * k - if (mark.isEmpty()) 0f else tag.measureText(mark) + 14 * k
            Marquee.line(c, s.name(), left * k, y, room, label, k, on)
            if (mark.isNotEmpty()) c.drawText(mark, left * k + min(room, label.measureText(s.name())) + 14 * k, y, tag)
            y += 14 * k
            val l = layout(s.about(), w * k, 2)
            c.save(); c.translate(left * k, y); l.draw(c); c.restore()
            y += max(104 * k, body.fontSpacing * 2.24f + 36 * k)       // (two lines' room, though one has only one)
            for (n in 0 until SETUP_LINES) {
                Symbols.draw(context, c, LINE_ICONS[n], left * k + 13 * k, y - Ui.halfCap(small), 26 * k, LiveTheme.fg2())
                Marquee.line(c, s.words(n), (left + 40) * k, y, (w - 40) * k, small, k, on)
                y += 42 * k
            }
        }
        c.restore()
    }

    private fun lineName(n: Int): String = when (n) { 0 -> Ui.tr("Visual", "Look"); 1 -> Ui.tr("Guia", "Guide"); 2 -> Ui.tr("Player", "Player"); else -> Ui.tr("Som e legendas", "Sound and captions") }

    private fun setupWords(): String = if (LiveSetup.on(context)?.first === LiveSetup.ALL[setup]) Ui.tr("Desfazer tudo", "Undo it all") else Ui.tr("Usar este conjunto", "Use this setup")

    private fun drawSetup(c: Canvas, x: Float) {
        val s = LiveSetup.ALL[setup]
        drawPreview(c)
        Marquee.line(c, s.name(), x * k, 196 * k, column, name, k, true)
        words(c, s.about(), x * k, 222 * k, column, 2)
        for (n in 0 until SETUP_LINES) {
            val top = 316f + n * 104
            r.set(x * k, top * k, x * k + column, (top + 92) * k)
            val on = row == n
            val rr = LiveTheme.rowRound(k, 16f)
            if (on) LiveFocus.plate(c, r, rr, k, shadow = true) else plate(c, rr)
            val ink = if (on) LiveTheme.ink else LiveTheme.pg(WHITE)
            val yes = lines and (1 shl n) != 0
            Symbols.draw(context, c, LINE_ICONS[n], r.left + 42 * k, r.centerY(), 32 * k, ink)
            small.color = if (on) LiveTheme.inkSoft() else LiveTheme.fg2()
            c.drawText(lineName(n) + if (yes) "" else "  ·  " + Ui.tr("Como está", "Left as it is"), r.left + 82 * k, r.top + 36 * k, small)
            label.color = if (yes) ink else Ui.alpha(ink, 0.5f)
            Marquee.line(c, s.words(n), r.left + 82 * k, r.top + 71 * k, r.width() - 146 * k, label, k, on)
            if (yes) Symbols.draw(context, c, "check", r.right - 36 * k, r.centerY(), 30 * k, ink)
        }
        small.color = LiveTheme.fg2()
        label.color = LiveTheme.pg(WHITE)
        pill(c, setupWords(), x * k, 748 * k, 76 * k, row == SETUP_LINES)
        val said = if (LiveSetup.on(context)?.first === s) Ui.tr("Em uso. Desfazer volta o que ele mudou ao que era.", "In use. Undo puts back what it changed.") else Ui.tr("OK numa linha a deixa como você tem.", "OK on a line leaves it as you have it.")
        val l = layout(said, 1400 * k, 2)
        c.save(); c.translate(x * k, 850 * k); l.draw(c); c.restore()
    }

    private fun madeName(p: Int): String = if (p == LiveTheme.GUIDE) LiveRows.guideSizeName(LiveLook.of(making[p]).rows + 1) else LiveTheme.styleName(making[p])

    private fun drawMake(c: Canvas, x: Float) {
        c.drawText(Ui.tr("Faça o seu", "Make your own"), x * k, 100 * k, title)
        drawPreview(c)
        for (i in MADE.indices) {
            val top = BOX_Y + i * 110
            r.set(x * k, top * k, x * k + column, (top + 98) * k)
            val on = row == i
            val rr = LiveTheme.rowRound(k, 16f)
            if (on) LiveFocus.plate(c, r, rr, k, shadow = true) else plate(c, rr)
            val ink = if (on) LiveTheme.ink else LiveTheme.pg(WHITE)
            small.color = if (on) LiveTheme.inkSoft() else LiveTheme.fg2()
            c.drawText(LiveTheme.partName(MADE[i]), r.left + 26 * k, r.top + 39 * k, small)
            label.color = ink
            Marquee.line(c, madeName(MADE[i]), r.left + 26 * k, r.top + 76 * k, r.width() - 130 * k, label, k, on)
            if (on) {
                Symbols.draw(context, c, "chevron_left", r.right - 72 * k, r.centerY(), 30 * k, ink)
                Symbols.draw(context, c, "chevron_right", r.right - 34 * k, r.centerY(), 30 * k, ink)
            }
        }
        small.color = LiveTheme.fg2()
        label.color = LiveTheme.pg(WHITE)
        pill(c, Ui.tr("Guardar como meu visual", "Save as my look"), x * k, (BOX_Y + 570) * k, 76 * k, row == MADE.size)
        words(c, Ui.tr("◀ ▶ trazem essa parte de outro visual, e o guia ao lado acompanha. Os guardados vêm primeiro na fileira, podem ser compartilhados com um código e enviados do celular.",
            "◀ ▶ take that part from another look, and the guide beside it follows. Saved ones stand first in the row, can be shared with a code, and can be sent from your phone."), boxLeft() * k, 812 * k, BOX_W * k, 3)
    }

    private fun lookName(look: String): String = if (look.length <= 2) LiveTheme.styleName(look.toInt())
        else mineNamed(look) ?: LiveTheme.styleName(LiveTheme.CUSTOM)

    private var named: Map<String, String>? = null
    private var namedFor = ""

    private fun mineNamed(code: String): String? {
        if (named == null || namedFor != LiveTheme.kept()) {
            namedFor = LiveTheme.kept()
            named = LiveDesigns.names(context)
        }
        return named!![code]
    }

    private fun partNow(): Int = LiveTheme.partNow()

    companion object {
        const val CHOOSE = 0
        const val TIMES = 1
        const val SETUPS = 2
        const val SETUP = 3
        const val MAKE = 4

        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val BOX_Y = 140f
        private const val BOX_W = 1120f
        private const val BOX_H = 630f
        private const val TILE_W = 250f
        private const val TILE_H = 141f
        private const val TILE_STEP = 276f
        private const val TILE_Y = 822f
        private const val VISIBLE = 6
        private const val SETUPS_ACROSS = 4
        private const val SETUP_STEP = 610f
        private const val SETUP_LINES = 4
        private val TIMES_OF = intArrayOf(LiveTheme.MORNING, LiveTheme.DAY, LiveTheme.EVENING, LiveTheme.LATE)
        private val TIME_ICONS = arrayOf("sunrise", "sunny", "sunset", "bedtime")
        private val LINE_ICONS = arrayOf("tune", "guide", "play", "volume")
        private val MADE = intArrayOf(LiveTheme.COLORS, LiveTheme.FOCUS, LiveTheme.CORNERS, LiveTheme.LETTERS, LiveTheme.GUIDE)

        fun partName(p: Int): String = when (p) {
            LiveTheme.MORNING -> Ui.tr("De manhã", "Morning")
            LiveTheme.EVENING -> Ui.tr("À noite", "Night")
            LiveTheme.LATE -> Ui.tr("De madrugada", "Late night")
            else -> Ui.tr("De dia", "Day")
        }

        fun partHours(p: Int): String = when (p) {
            LiveTheme.MORNING -> Ui.tr("Das 6 ao meio-dia", "6 AM to noon")
            LiveTheme.EVENING -> Ui.tr("Das 18 à meia-noite", "6 PM to midnight")
            LiveTheme.LATE -> Ui.tr("Da meia-noite às 6", "Midnight to 6 AM")
            else -> Ui.tr("Do meio-dia às 18", "Noon to 6 PM")
        }
    }
}
