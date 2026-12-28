package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import com.glasslauncher.tv.live.LiveView.Companion.LIST
import com.glasslauncher.tv.live.LiveView.Companion.SEARCH_ROW
import com.glasslauncher.tv.live.LiveView.Companion.WATCH
import com.glasslauncher.tv.live.LiveView.Companion.minutesLeft
import com.glasslauncher.tv.live.LiveView.Companion.ok
import com.glasslauncher.tv.live.LiveView.Companion.programAt
import com.glasslauncher.tv.live.LiveView.Companion.replayable
import com.glasslauncher.tv.live.LiveView.Companion.scroll

/**
 * The channel list: the categories, by country, at the left; the channels, each by what's on it now; at the right what
 * you're watching, still playing, and under it the show on the channel in focus and what's on later there. ◀ is the
 * categories, ▶ goes into what's on later.
 */
internal class LiveListPage(view: LiveView) : LivePart(view) {
    companion object {
        /** In px of 1920: the columns, from the page's sides in. */
        private const val CATS = 312f
        private const val CATS_GAP = 28f
        private const val SIDE = 664f
        private const val SIDE_GAP = 40f
        private const val TOP = 60f
        private const val PICTURE = SIDE * 9 / 16
        /** A category and a heading over some; how many show past the one in focus. */
        private const val CAT = 66f
        private const val CAT_STEP = 70f
        private const val CAT_HEAD = 56f
        private const val CAT_MORE = 100f
        private const val CAT_TITLE = 78f
        /** The channels: the category's name, then the rows. */
        private const val HEAD = 92f
        private const val ROWS = 140f
        /** The pieces of a joined category, over its channels. */
        private const val PARTS = 72f
        private const val ROW = 112f
        private const val ROW_STEP = 118f
        private const val LOGO_W = 112f
        private const val LOGO_H = 72f
        /** What's on later. */
        private const val LATER = 74f

        /** Where the picture is, while the list is open: left, top, width, height. */
        fun window(): FloatArray = floatArrayOf(LiveTheme.right() - SIDE, TOP, SIDE, PICTURE)
    }

    /** What has the focus: 0 the categories, 1 the channels, 2 what's on later. */
    var column = 1
    /** The category chosen (SEARCH_ROW: Search, over them all), the channel in it. */
    var cat = 0
    /** The categories' lines: Search, what's pinned, a country's or a kind's group… */
    private val cats = LiveCats(view, CAT_STEP, CAT_HEAD, CAT_TITLE, true)
    private var catTop = 0f
    /** Which piece of a joined category (0: all of it), and whether the focus is up there. */
    private var part = 0
    private var onParts = false
    var ch = 0
    var chTop = 0
    /** In what's on later: when the show in focus starts. */
    private var showAt = 0L

    private val catPlate = Spring.select()
    private val catScroll = Spring.scroll()
    private val plate = Spring.select()
    private val chScroll = Spring.scroll()
    private val laterPlate = Spring.select()
    private val laterScroll = Spring.scroll()
    private val onCats = Spring.select()
    private val onList = Spring.select(1f)
    private val onLater = Spring.select()
    /** The words about another show, coming in. */
    private val about = Spring.enter(1f)
    private val springs = arrayOf(catPlate, catScroll, plate, chScroll, laterPlate, laterScroll, onCats, onList, onLater, about, cats.slide)

    /** The list came from the guide (its Back): Back there leaves Live TV (twice); from watching, back to the video. */
    var listFromGuide = false

    private var catText: Paint? = null
    private lateinit var catHead: Paint
    private lateinit var catCount: Paint
    private lateinit var head: Paint
    private lateinit var headCount: Paint
    private lateinit var title: Paint
    private lateinit var sub: Paint
    private lateinit var time: Paint
    private lateinit var big: Paint
    private lateinit var meta: Paint
    private lateinit var metaBold: Paint
    private lateinit var laterHead: Paint
    private lateinit var laterTime: Paint
    private lateinit var laterTitle: Paint
    private lateinit var label: Paint
    private lateinit var story: TextPaint
    private var storyFor = ""
    private var storyIs: StaticLayout? = null

    fun step(dt: Float): Boolean {
        var moving = false
        for (s in springs) moving = s.step(dt) || moving
        return moving
    }

    /** Another size or look: its texts are made again. */
    fun styleChanged() {
        catText = null
        storyIs = null
    }

    private fun makePaints() {
        catText = Ui.text(Ui.semibold, 28 * k, -1)
        catHead = Ui.text(Ui.semibold, 24 * k, LiveTheme.fg2())
        catCount = Ui.numbers(Ui.medium, 24 * k, -1)
        catCount.textAlign = Paint.Align.RIGHT
        head = Ui.text(Ui.displaySemibold, 40 * k, LiveTheme.fg())
        headCount = Ui.numbers(Ui.medium, 26 * k, LiveTheme.fg2())
        headCount.textAlign = Paint.Align.RIGHT
        title = Ui.text(Ui.semibold, 29 * k, -1)
        sub = Ui.numbers(Ui.medium, 25 * k, -1)
        time = Ui.numbers(Ui.medium, 24 * k, -1)
        time.textAlign = Paint.Align.RIGHT
        big = Ui.text(Ui.displaySemibold, 44 * k, LiveTheme.fg())
        meta = Ui.numbers(Ui.medium, 26 * k, LiveTheme.fg2())
        metaBold = Ui.numbers(Ui.semibold, 26 * k, LiveTheme.fg())
        laterHead = Ui.text(Ui.semibold, 25 * k, LiveTheme.fg2())
        laterTime = Ui.numbers(Ui.medium, 26 * k, -1)
        laterTitle = Ui.text(Ui.semibold, 28 * k, -1)
        label = Ui.text(Ui.semibold, 24 * k, LiveTheme.fgOver())
        story = TextPaint(Ui.text(Ui.regular, 26 * k, LiveTheme.fg2()))
        storyIs = null
        // Larger text: a later show's time takes the room it needs.
        val late = java.util.Calendar.getInstance()
        late.set(java.util.Calendar.HOUR_OF_DAY, 22)
        timeRoom = Math.max(136 * k, laterTime.measureText(Ui.time(late.timeInMillis)) + 24 * k)
    }

    private var timeRoom = 0f

    // MARK: - Opening it

    fun openList() {
        if (lineup == null) return
        live.setPreview(false)
        view.enter(LIST)
        listFromGuide = false
        view.refreshHistory()
        column = 1
        cat = view.playCat
        val playing = live.playing()
        ch = if (playing == null) 0 else Math.max(0, channels().indexOfFirst { it.id == playing.id })
        chTop = Math.max(0, ch - chRows() / 2)
        settle()
    }

    /** As it is now, at once. */
    private fun settle() {
        part = 0
        onParts = false
        cats.open(cat)
        keepVisible()
        aimList(true)
        announce()
        invalidate()
    }

    /** The categories in front, on `category` (the guide's, the one playing). */
    fun openCategories(category: Int, fromGuide: Boolean) {
        if (lineup == null) return
        live.setPreview(false)
        view.enter(LIST)
        listFromGuide = fromGuide
        column = 0
        cat = Math.max(0, Math.min(category, lineup!!.categories.size - 1))
        ch = 0
        chTop = 0
        settle()
    }

    /** History (the channels watched lately), in the list. */
    fun openHistory() {
        if (lineup == null) return
        openList()
        val at = lineup!!.categories.indexOf(view.history)
        if (at < 0) return
        cat = at
        ch = 0
        chTop = 0
        column = if (channels().isEmpty()) 0 else 1
        settle()
    }

    /** Search (the remote's Search key, the menu's Search): Glassio's Search page, on Live TV's results. */
    fun openSearch() {
        view.searchFor("")
    }

    // MARK: - Where everything is

    fun channels(): List<Xtream.Channel> {
        if (lineup == null || cat < 0 || cat >= lineup!!.categories.size) return emptyList()
        val cg = lineup!!.categories[cat]
        return if (part == 0) cg.channels else parts().getOrNull(part - 1)?.channels ?: cg.channels
    }

    private fun parts(): List<LiveJoin.Part> = (lineup?.categories?.getOrNull(cat) as? LiveJoin.Joined)?.parts ?: emptyList()

    private fun left(): Float = LiveTheme.edge()
    private fun chLeft(): Float = left() + CATS + CATS_GAP
    private fun sideLeft(): Float = LiveTheme.right() - SIDE
    private fun chRight(): Float = sideLeft() - SIDE_GAP
    private fun rowsTop(): Float = if (parts().isEmpty()) ROWS else ROWS + PARTS
    private fun chRows(): Int = ((1080 - rowsTop()) / ROW_STEP).toInt()
    /** The top of what's on later: under the words about the show, which take more in larger text. */
    private fun laterTop(): Float = TOP + PICTURE + 24 + 250 * Ui.grown() + 6
    private fun laterRows(): Int = Math.max(1, ((1080 - 16 - laterTop()) / LATER).toInt())

    /** Scrolls each column so its focused row stays in view, a row in from the edges while there's more. */
    fun keepVisible() {
        cats.refresh(cat)
        cat = cats.row?.cat ?: 0
        if (part > parts().size) part = 0
        if (parts().isEmpty()) onParts = false
        val top = cats.tops[cats.at]
        catTop = LiveListRules.scrollTo(top - cats.over(), top + CAT, catTop, 1080 - TOP, cats.tops[cats.tops.size - 1] + 20, CAT_MORE)
        chTop = scroll(ch, chTop, chRows(), channels().size)
    }

    /** Sets the list's springs to the focus (snap: no movement). */
    fun aimList(snap: Boolean) {
        catPlate.target = cats.tops[Math.min(cats.at, cats.tops.size - 1)]
        catScroll.target = catTop
        plate.target = ch.toFloat()
        chScroll.target = chTop.toFloat()
        onCats.target = if (column == 0) 1f else 0f
        onList.target = if (column == 1 && !onParts) 1f else 0f
        onLater.target = if (column == 2) 1f else 0f
        if (snap) for (s in springs) s.snap(s.target)
    }

    // MARK: - Drawing

    private val hole = Path()
    private val picture = RectF()

    fun drawList(c: Canvas) {
        if (lineup == null) return
        if (catText == null) makePaints()
        view.postInvalidateDelayed(30_000 - System.currentTimeMillis() % 30_000)      // the bars move on
        guideShows.refreshMarks()
        val a = Ui.clamp(view.appear.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        val at = window()
        picture.set(at[0] * k, at[1] * k, (at[0] + at[2]) * k, (at[1] + at[3]) * k)
        val round = 22 * k * LiveTheme.rounding()
        val playing = live.playing()
        c.save()
        hole.rewind()
        hole.addRoundRect(picture, round, round, Path.Direction.CW)
        c.clipOutPath(hole)
        LiveTheme.background(c, w, h, 1f)
        c.restore()
        val list = channels()
        val focused = list.getOrNull(ch)
        if (playing == null) {      // nothing on yet: the channel in focus
            fill.shader = null
            fill.color = LiveTheme.card
            c.drawRect(picture, fill)
            if (focused != null) {
                box.set(picture.centerX() - 150 * k, picture.centerY() - 84 * k, picture.centerX() + 150 * k, picture.centerY() + 84 * k)
                view.drawLogoBare(c, focused, box, 1f, false, false)
            }
        } else {
            drawPlaying(c, playing)
        }
        c.translate(0f, (1 - a) * 30 * k)
        drawCategories(c)
        val group = cats.row?.group
        if (group != null) drawGroup(c, group)
        else {
            val dim = if (cats.moving) c.saveLayerAlpha(chLeft() * k, 0f, (chRight() + 10) * k, h.toFloat(), 90) else c.save()
            drawChannels(c, list)
            c.restoreToCount(dim)
        }
        if (cats.moving) drawMoving(c)
        else if (focused != null) drawSide(c, focused)
        c.restoreToCount(save)
    }

    /** On the picture: which channel it is. */
    private fun drawPlaying(c: Canvas, playing: Xtream.Channel) {
        val name = view.nameWithCountry(playing) ?: ""
        val tw = Math.min(label.measureText(name), picture.width() - 120 * k)
        val high = 48 * k * Ui.grown()
        r.set(picture.left + 20 * k, picture.bottom - 20 * k - high, picture.left + 20 * k + tw + 64 * k, picture.bottom - 20 * k)
        fill.shader = null
        fill.color = 0xD60A1013.toInt()
        val round = 14 * k * LiveTheme.rounding()
        c.drawRoundRect(r, round, round, fill)
        val x = r.left
        val y = r.centerY()
        view.drawPlayMark(c, x + 25 * k, y, 9 * k, LiveTheme.fgOver())
        Marquee.line(c, name, x + 46 * k, y + Ui.halfCap(label), tw, label, k, true)
    }

    private fun drawCategories(c: Canvas) {
        val x0 = left() * k
        val x1 = (left() + CATS) * k
        val y0 = TOP - catScroll.value
        val on = Ui.clamp(onCats.value)
        val rows = cats.rows
        val tops = cats.tops
        val come = Ui.clamp(cats.slide.value)
        val save = if (come < 0.995f) c.saveLayerAlpha(0f, 0f, x1 + 10 * k, h.toFloat(), Math.round(255 * come)) else c.save()
        c.clipRect(0f, 0f, x1 + 10 * k, h.toFloat())
        c.translate((1 - come) * cats.way * 40 * k, 0f)
        if (cats.inside) {      // the open group, and the way back
            val cy = (y0 + 33) * k
            Symbols.draw(context, c, "chevron_left", x0 + 15 * k, cy, 27 * k, LiveTheme.fg())
            catText!!.color = LiveTheme.fg()
            Marquee.line(c, view.groupName(cats.group.key), x0 + 38 * k, cy + Ui.halfCap(catText!!), x1 - x0 - 50 * k, catText!!, k, column == 0)
        }
        r.set(x0, (y0 + catPlate.value) * k, x1, (y0 + catPlate.value + CAT) * k)
        val round = LiveTheme.button(r.height(), LiveTheme.rowRound(k, 20f)).coerceAtMost(LiveTheme.rowRound(k, 20f))
        drawPlate(c, r, round, on)
        for (i in rows.indices) {
            val row = rows[i]
            val y = y0 + tops[i]
            if (y > 1080 + CAT_HEAD || y + CAT < -10) continue
            if (row.heading != null) Marquee.line(c, view.categoryHeading(row.heading), x0 + 22 * k, (y - 14) * k, x1 - x0 - 44 * k, catHead, k, false)
            val chosen = i == cats.at
            val near = Ui.clamp(1 - Math.abs(catPlate.value - tops[i]) / CAT_STEP) * on
            val ink = LiveTheme.onTile(LiveTheme.fg(), near)
            val cy = (y + CAT / 2) * k
            catText!!.color = ink
            catCount.color = if (near > 0.5f) LiveTheme.inkSoft() else LiveTheme.fg2()
            var x = x0 + 22 * k
            val cg = lineup!!.categories.getOrNull(row.cat)
            val icon = if (chosen && cats.moving) "move" else if (row.cat == SEARCH_ROW) "search" else if (row.cat == 0) "heart" else if (cg != null && cg === view.history) "history" else ""
            if (icon.isNotEmpty()) {
                Symbols.draw(context, c, icon, x + 15 * k, cy, 27 * k, ink)
                x += 48 * k
            }
            var end = x1 - 22 * k
            if (row.group != null) {
                Symbols.draw(context, c, "chevron_right", end - 2 * k, cy, 21 * k, catCount.color)
                end -= 20 * k
            }
            var name = cats.name(row)
            val tag = cats.tag(row)
            val size = cats.count(row)
            val sizeRoom = if (size.isEmpty()) 0f else catCount.measureText(size) + 14 * k
            if (catText!!.measureText(name) > end - x - sizeRoom) name = LiveListRules.tail(name)
            // (How many goes where the name leaves room for it; it's over the channels too.)
            val tagged = if (tag.isEmpty()) 0f else 52 * k
            if (size.isNotEmpty() && catText!!.measureText(name) + tagged <= end - x - sizeRoom) {
                c.drawText(size, end, cy + Ui.halfCap(catCount), catCount)
                end -= sizeRoom
            }
            view.textAndTag(c, name, tag, x, cy + Ui.halfCap(catText!!), catText!!, end - x, chosen && column == 0)
        }
        c.restoreToCount(save)
    }

    /** A group in focus: what's in it, where the channels go. */
    private fun drawGroup(c: Canvas, group: LiveFold.Group) {
        val x0 = chLeft()
        val x1 = chRight()
        val count = cats.size(group)
        c.drawText(count, (x1 - 12) * k, HEAD * k + Ui.halfCap(headCount), headCount)
        Marquee.line(c, view.groupName(group.key), (x0 + 12) * k, HEAD * k + Ui.halfCap(head), (x1 - x0 - 48) * k - headCount.measureText(count), head, k, true)
        title.color = LiveTheme.fg()
        time.color = LiveTheme.fg2()
        val step = 74 * Ui.grown()
        var y = ROWS
        for (row in group.rows) {
            if (y + step > 1080 - 20) break
            val cy = (y + step / 2) * k
            val size = cats.count(row)
            c.drawText(size, (x1 - 12) * k, cy + Ui.halfCap(time), time)
            val cg = lineup!!.categories.getOrNull(row.cat)
            val name = if (row.group != null) view.groupName(row.group.key) else LiveFold.label(cg?.name ?: "", group.key)
            view.textAndTag(c, name, if (row.group == null && cg != null && group.key == LiveFold.COUNTRIES) view.shortTag(cg) else "", (x0 + 12) * k, cy + Ui.halfCap(title), title, (x1 - x0 - 48) * k - time.measureText(size), false)
            y += step
        }
    }

    /** A pinned category or a group being moved: how, and the order as it is. */
    private fun drawMoving(c: Canvas) {
        val g = Ui.grown()
        val x = (sideLeft() + 8) * k
        val room = (SIDE - 16) * k
        var y = (TOP + PICTURE + 24 + 40 * g) * k
        Marquee.line(c, cats.row?.let { cats.name(it) } ?: "", x, y, room, big, k, true)
        y += 48 * k * g
        meta.color = LiveTheme.fg2()
        Marquee.line(c, Ui.tr("▲ ▼ movem, OK solta, Voltar deixa onde estava.", "▲ ▼ move it, OK puts it down, Back leaves it where it was."), x, y, room, meta, k, true)
        y += 66 * k * g
        laterTitle.color = LiveTheme.fg()
        val pinned = cats.row?.pinned == true
        val all = cats.rows.filter { it.pinned == pinned && it.id.isNotEmpty() }
        // As many as fit, the one on its way always among them.
        val fit = ((h - 20 * k - y) / (60 * k * g)).toInt() + 1
        val from = (all.indexOf(cats.row) - fit + 2).coerceIn(0, Math.max(0, all.size - fit))
        for (n in from until Math.min(all.size, from + fit)) {
            val row = all[n]
            meta.color = LiveTheme.fg2()
            c.drawText((n + 1).toString(), x, y, meta)
            view.textAndTag(c, cats.name(row), cats.tag(row), x + 48 * k * g, y, laterTitle, room - 48 * k * g, false)
            y += 60 * k * g
        }
    }

    /** What the focus is on: the theme's tile as far as the column has it, else a soft one that stays. */
    private fun drawPlate(c: Canvas, at: RectF, round: Float, on: Float) {
        fill.shader = null
        fill.color = LiveTheme.pg(0x24FFFFFF)
        if (on < 1f) c.drawRoundRect(at, round, round, fill)
        fill.color = Ui.alpha(LiveTheme.tile, on)
        if (on > 0f) c.drawRoundRect(at, round, round, fill)
    }

    private fun drawChannels(c: Canvas, list: List<Xtream.Channel>) {
        val x0 = chLeft()
        val x1 = chRight()
        val cg = lineup!!.categories.getOrNull(cat)
        val count = if (cg == null) "" else list.size.toString() + (if (list.size == 1) Ui.tr(" canal", " channel") else Ui.tr(" canais", " channels"))
        val name = if (cg == null) Ui.tr("Buscar", "Search") else view.shortCategory(cg)
        c.drawText(count, (x1 - 12) * k, HEAD * k + Ui.halfCap(headCount), headCount)
        view.textAndTag(c, name, if (cg == null) "" else view.shortTag(cg), (x0 + 12) * k, HEAD * k + Ui.halfCap(head), head, (x1 - x0 - 48) * k - headCount.measureText(count))
        if (list.isEmpty()) {
            val words = if (cg == null) Ui.tr("Canais, programas e o que vem depois.", "Channels, shows and what's on later.")
                else if (cg === view.history) Ui.tr("Os canais que você assistir aparecem aqui.", "Channels you watch show up here.")
                else if (cat == 0) Ui.tr("Segure OK num canal para pôr nos favoritos.", "Hold OK on a channel to add it to favorites.")
                else Ui.tr("Nenhum canal aqui.", "No channels here.")
            meta.color = LiveTheme.fg2()
            Marquee.line(c, words, (x0 + 12) * k, (ROWS + 50) * k, (x1 - x0 - 24) * k, meta, k, true)
            return
        }
        drawParts(c, x0, x1)
        c.save()
        c.clipRect(0f, (rowsTop() - 8) * k, (x1 + 10) * k, h.toFloat())
        val y0 = rowsTop() - chScroll.value * ROW_STEP
        val on = Ui.clamp(onList.value)
        if (column > 0 && !onParts || on > 0.01f) {
            r.set(x0 * k, (y0 + plate.value * ROW_STEP) * k, x1 * k, (y0 + plate.value * ROW_STEP + ROW) * k)
            drawPlate(c, r, LiveTheme.rowRound(k, 26f), on)
        }
        val first = Math.max(0, Math.floor(chScroll.value.toDouble()).toInt())
        val last = Math.min(list.size, first + chRows() + 2)
        val now = System.currentTimeMillis()
        for (i in first until last) drawChannel(c, list[i], x0, y0 + i * ROW_STEP, x1, Ui.clamp(1 - Math.abs(plate.value - i)) * on, i == ch && column == 1 && !onParts, now)
        c.restore()
    }

    /** A joined category's pieces: all of it, then each. */
    private fun drawParts(c: Canvas, x0: Float, x1: Float) {
        val parts = parts()
        if (parts.isEmpty()) return
        val high = 56 * k
        val y = (ROWS + 2) * k
        val names = ArrayList<String>()
        names.add(Ui.tr("Todos", "All") + " " + parts.sumOf { it.channels.size })
        for (p in parts) names.add(partName(p) + " " + p.channels.size)
        val gap = 12 * k
        val pad = 24 * k
        var wide = 0f
        for (n in names) wide += sub.measureText(n) + 2 * pad + gap
        // (More than fit: as far along as the chosen one needs.)
        val room = (x1 - x0) * k
        var before = 0f
        for (i in 0 until part) before += sub.measureText(names[i]) + 2 * pad + gap
        val end = before + sub.measureText(names[part]) + 2 * pad
        val off = if (wide <= room) 0f else Math.max(0f, Math.min(wide - room, end - room * 0.7f))
        c.save()
        c.clipRect(x0 * k, 0f, x1 * k, h.toFloat())
        var x = x0 * k - off
        for (i in names.indices) {
            val w1 = sub.measureText(names[i]) + 2 * pad
            r.set(x, y, x + w1, y + high)
            val focus = i == part && onParts && column == 1
            fill.shader = null
            fill.color = if (focus) LiveTheme.tile else if (i == part) LiveTheme.pg(0x3DFFFFFF) else LiveTheme.pg(0x1AFFFFFF)
            val round = LiveTheme.button(high, 28 * k)
            c.drawRoundRect(r, round, round, fill)
            sub.color = if (focus) LiveTheme.ink else LiveTheme.fg()
            c.drawText(names[i], x + pad, r.centerY() + Ui.halfCap(sub), sub)
            x += w1 + gap
        }
        c.restore()
    }

    private fun partName(p: LiveJoin.Part): String = when (p.name.lowercase(java.util.Locale.ROOT)) {
        "" -> if (LiveFold.isLeague(lineup?.categories?.getOrNull(cat)?.name ?: "")) Ui.tr("Jogos", "Games") else Ui.tr("Principal", "Main")
        "teams" -> Ui.tr("Times", "Teams")
        "replays" -> Ui.tr("Reprises", "Replays")
        "matches" -> Ui.tr("Partidas", "Matches")
        "games" -> Ui.tr("Jogos", "Games")
        "events" -> Ui.tr("Eventos", "Events")
        else -> p.name
    }

    /** A channel by what's on it: the show, then the channel's number and name; at the right what's left of it. */
    private fun drawChannel(c: Canvas, channel: Xtream.Channel, x0: Float, y: Float, x1: Float, near: Float, reads: Boolean, now: Long) {
        val ink = LiveTheme.onTile(LiveTheme.fg(), near)
        val quiet = if (near > 0.5f) LiveTheme.inkSoft() else LiveTheme.fg2()
        val mid = (y + ROW / 2) * k
        title.color = ink
        sub.color = quiet
        time.color = quiet
        val mark = LiveOptions.channelMark(context)
        val num = if (channel.num > 0) channel.num.toString() else ""
        box.set((x0 + 20) * k, mid - LOGO_H / 2 * k, (x0 + 20 + LOGO_W) * k, mid + LOGO_H / 2 * k)
        if (mark == LiveOptions.MARK_NUMBER && num.isNotEmpty()) {
            title.textAlign = Paint.Align.CENTER
            c.drawText(num, box.centerX(), mid + Ui.halfCap(title), title)
            title.textAlign = Paint.Align.LEFT
        } else {
            LiveBoxPicker.logo(context, c, channel, box, k, near > 0.5f && LiveTheme.plateOnFocus()) { view.postInvalidate() }
        }
        val x = (x0 + 20 + LOGO_W + 22) * k
        var end = (x1 - 24) * k
        val p = shownOn(channel, now)
        if (p != null) {        // what's left, over how far it is
            val left = timeLeft(p, now)
            c.drawText(left, end, mid - 8 * k + Ui.halfCap(time) - 6 * k, time)
            val bw = 120 * k
            val by = mid + 19 * k * Ui.grown()
            fill.shader = null
            fill.color = Ui.alpha(ink, 0.22f)
            c.drawRoundRect(end - bw, by, end, by + 6 * k, 3 * k, 3 * k, fill)
            fill.color = if (near > 0.5f && !LiveTheme.redFocus()) LiveTheme.accent else ink
            c.drawRoundRect(end - bw, by, end - bw + Math.max(6 * k, bw * Ui.clamp((now - p.start) / Math.max(1L, p.end - p.start).toFloat())), by + 6 * k, 3 * k, 3 * k, fill)
            end -= Math.max(bw, time.measureText(left)) + 22 * k
        }
        if (live.playing()?.id == channel.id) {
            view.drawPlayMark(c, end - 12 * k, mid, 11 * k, ink)
            end -= 42 * k
        }
        // (The category's own country is over the list already.)
        val tag = view.tagOf(channel).takeIf { it != lineup?.categories?.getOrNull(cat)?.let { cg -> view.shortTag(cg) } } ?: ""
        val badge = view.badgeOf(channel)
        val number = if (mark == LiveOptions.MARK_NUMBER) "" else num
        if (p == null) {        // no guide: the channel itself
            val alone = number.isEmpty()
            view.textTagBadge(c, view.nameOf(channel), tag, badge, x, if (alone) mid + Ui.halfCap(title) else mid - 8 * k, title, end - x, reads)
            if (!alone) c.drawText(number, x, mid + 10 * k + 20 * k * Ui.grown(), sub)
            return
        }
        Marquee.line(c, p.title, x, mid - 8 * k, end - x, title, k, reads)
        val base = mid + 10 * k + 20 * k * Ui.grown()
        var marks = 0f
        val fav = cat != 0 && Xtream.isFavorite(lineup, channel.id)
        if (fav) marks = 34 * k
        val nx = view.textTagBadge(c, (if (number.isEmpty()) "" else "$number  ") + view.nameOf(channel), tag, badge, x, base, sub, end - x - marks, reads)
        if (fav) view.drawHeart(c, nx + 22 * k, base - Ui.halfCap(sub), 20 * k, quiet)
    }

    /** What's on `channel` now, as its row says it; null when the guide doesn't know. */
    private fun shownOn(channel: Xtream.Channel, now: Long): Xtream.Program? {
        val list = programs(channel) ?: return null
        val at = programAt(list, now)
        return if (at >= 0 && list[at].start <= now && list[at].end > now && list[at].title.isNotEmpty()) list[at] else null
    }

    private fun programs(channel: Xtream.Channel): List<Xtream.Program>? = if (channel.id > 0 || channel.smart) guideShows.programs(channel) else null

    private fun timeLeft(p: Xtream.Program, now: Long): String {
        val m = Math.max(1L, Math.round((p.end - now) / 60_000.0)).toInt()
        val s = minutesLeft(m)
        if (time.measureText(s) <= 210 * k) return s
        return if (m >= 60) (m / 60).toString() + " h " + m % 60 else m.toString() + Ui.min()      // (larger text, or longer words)
    }

    // MARK: - The channel in focus: its show, and what's on later

    private var laterOf = 0
    private var aboutKey = ""

    private fun drawSide(c: Canvas, channel: Xtream.Channel) {
        val now = System.currentTimeMillis()
        val list = programs(channel)
        val next = if (list == null) 0 else LiveListRules.nextOf(list, now)
        val first = if (list == null) 0 else LiveListRules.firstOf(list, channel, now)
        val at = if (column == 2 && list != null) programAt(list, showAt) else -1
        val p = if (at >= 0) list!![at] else shownOn(channel, now)
        val key = channel.id.toString() + ":" + (p?.start ?: 0)
        if (key != aboutKey) {
            aboutKey = key
            about.snap(0f)
            about.target = 1f
        }
        val a = Ui.clamp(about.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(sideLeft() * k, picture.bottom, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        drawAbout(c, channel, p, list == null, now)
        c.restoreToCount(save)
        if (list == null || next >= list.size && at < 0) return
        // The rows: from the next show; in it, as far back as the catch-up goes.
        var top = next
        if (at >= 0) {
            val rows = laterRows()
            top = laterScroll.target.toInt().coerceIn(first, Math.max(first, list.size - 1))
            if (at < top) top = at
            if (at >= top + rows) top = at - rows + 1
        }
        laterScroll.target = top.toFloat()
        laterPlate.target = (if (at >= 0) at else next).toFloat()
        if (laterOf != channel.id) {
            laterOf = channel.id
            laterScroll.snap(laterScroll.target)
            laterPlate.snap(laterPlate.target)
        }
        val y1 = laterTop()
        val x = sideLeft() * k
        c.drawText(if (at >= 0 && list[at].start <= now) Ui.tr("Neste canal", "On this channel") else Ui.tr("Mais tarde neste canal", "Later on this channel"), x + 8 * k, (y1 - 16) * k, laterHead)
        c.save()
        c.clipRect(x - 20 * k, (y1 - 4) * k, w.toFloat(), h.toFloat())
        val on = Ui.clamp(onLater.value)
        val y0 = y1 - laterScroll.value * LATER
        if (on > 0f) {
            r.set(x - 12 * k, (y0 + laterPlate.value * LATER) * k, x + SIDE * k, (y0 + laterPlate.value * LATER + LATER) * k)
            fill.shader = null
            fill.color = Ui.alpha(LiveTheme.tile, on)
            c.drawRoundRect(r, LiveTheme.rowRound(k, 22f), LiveTheme.rowRound(k, 22f), fill)
        }
        val from = Math.max(first, Math.floor(laterScroll.value.toDouble()).toInt())
        for (i in from until list.size) {
            val y = y0 + i * LATER
            if (y > 1080) break
            if (y + LATER > 1080 + 30 && column != 2) break       // (no half row at the foot of a list that isn't in use)
            drawLater(c, channel, list, i, x, y, Ui.clamp(1 - Math.abs(laterPlate.value - i)) * on, i == at, now)
        }
        c.restore()
    }

    private fun drawLater(c: Canvas, channel: Xtream.Channel, list: List<Xtream.Program>, i: Int, x: Float, y: Float, near: Float, reads: Boolean, now: Long) {
        val p = list[i]
        val ink = LiveTheme.onTile(LiveTheme.fg(), near)
        val quiet = if (near > 0.5f) LiveTheme.inkSoft() else LiveTheme.fg2()
        val cy = (y + LATER / 2) * k
        laterTime.color = quiet
        laterTitle.color = ink
        val onNow = p.start <= now && p.end > now
        c.drawText(if (onNow) Ui.tr("Agora", "Now") else Ui.time(p.start), x + 8 * k, cy + Ui.halfCap(laterTime), laterTime)
        var end = x + (SIDE - 24) * k
        val key = (p.via ?: channel).id.toString() + ":" + p.start
        if (guideShows.recorded.contains(key)) {
            fill.color = if (near > 0.5f && LiveTheme.redFocus()) ink else LiveTheme.accent
            c.drawCircle(end - 10 * k, cy, 8 * k, fill)
            end -= 38 * k
        }
        if (guideShows.reminded.contains(key)) {
            Symbols.draw(context, c, "bell", end - 13 * k, cy, 24 * k, ink)
            end -= 42 * k
        }
        if (p.end <= now) {
            view.drawReplay(c, end - 13 * k, cy, 12 * k, quiet)
            end -= 42 * k
        }
        // Where another day starts, which.
        if (p.start > now && LiveCatchup.daysAgo(p.start, now) != LiveCatchup.daysAgo(if (i > 0) list[i - 1].start else now, now)) {
            time.color = quiet
            val day = LiveCatchup.comingDay(p.start, now)
            c.drawText(day, end, cy + Ui.halfCap(time), time)
            end -= time.measureText(day) + 20 * k
        }
        val tx = x + 8 * k + timeRoom
        // (A day of one series: which episode.)
        val same = p.title == list.getOrNull(i - 1)?.title || p.title == list.getOrNull(i + 1)?.title
        val ep = if (same) LiveEpisode.of(context, p, true) { view.postInvalidate() } else null
        val said = if (ep == null) "" else LiveMenus.words(ep.label().replace(" · ", " "), ep.title)
        Marquee.line(c, said.ifEmpty { p.title }, tx, cy + Ui.halfCap(laterTitle), end - tx, laterTitle, k, reads)
    }

    /** The show: its title, its episode, when it's on and its badges, two lines of what it's about. */
    private fun drawAbout(c: Canvas, channel: Xtream.Channel, p: Xtream.Program?, loading: Boolean, now: Long) {
        val g = Ui.grown()
        val x = (sideLeft() + 8) * k
        val room = (SIDE - 16) * k
        val y0 = (TOP + PICTURE + 24) * k
        val base = y0 + 40 * k * g
        if (p == null) {
            view.textTagBadge(c, view.nameOf(channel), view.tagOf(channel), view.badgeOf(channel), x, base, big, room)
            meta.color = LiveTheme.fg2()
            Marquee.line(c, if (loading && channel.id > 0) Ui.tr("Carregando o guia…", "Loading the guide…") else Ui.tr("Sem guia para este canal", "No guide for this channel"), x, base + 48 * k * g, room, meta, k, true)
            return
        }
        // (A little too long, it's smaller, so it doesn't run beside the row's own.)
        val name = p.title.ifEmpty { view.nameOf(channel) }
        val size = big.textSize
        big.textSize = size * Math.max(0.72f, Math.min(1f, room / Math.max(1f, big.measureText(name) + 1)))
        Marquee.line(c, name, x, base, room, big, k, true)
        big.textSize = size
        val again = Runnable { view.postInvalidate() }
        val ep = LiveEpisode.of(context, p, true, again)
        val y = base + 48 * k * g
        val badges = ArrayList<String>()
        val age = LiveTmdb.rating(context, p, null)
        if (age > 0) badges.add(LiveRating.label(age, true))
        if (p.start <= now && p.end > now) view.badgeOf(channel)?.let { if (it.isNotEmpty()) badges.add(it) }
        var bw = 0f
        for (b in badges) bw += LiveBadge.width(b, meta, k)
        var tx = x
        val number = ep?.label()?.replace(" · ", " ") ?: ""
        if (number.isNotEmpty()) {
            c.drawText(number, tx, y, metaBold)
            tx += metaBold.measureText(number) + 14 * k
        }
        val days = LiveCatchup.daysAgo(p.start, now)
        val day = if (days == 0) "" else (if (p.start > now) LiveCatchup.comingDay(p.start, now) else LiveCatchup.dayName(p.start, now)) + "  "
        val left = if (p.end <= now && replayable(channel, p, now)) guideShows.resumeOf(channel, p) else null
        val note = if (left != null) "  ·  " + Ui.tr("Você parou em ", "You stopped at ") + LiveView.clock(left[0]) else ""
        meta.color = LiveTheme.fg2()
        tx += Marquee.line(c, day + Ui.time(p.start) + " – " + Ui.time(p.end) + note, tx, y, room - (tx - x) - bw, meta, k, true)
        meta.color = LiveTheme.fg()
        for (b in badges) tx = LiveBadge.drawInline(c, b, tx + 12 * k, y, meta, k)
        meta.color = LiveTheme.fg2()
        val words = LiveNames.about(context, p.title, if (ep == null) p.about else LiveEpisode.aboutWithout(p.about, p.sub)) ?: ""
        val part = ep?.title ?: ""
        val said = if (part.isEmpty()) words else if (words.isEmpty()) part else "$part  ·  $words"
        if (said.isEmpty()) return
        val wide = Math.round(room)
        if (storyIs == null || storyFor != said || storyIs!!.width != wide) {
            storyFor = said
            storyIs = StaticLayout.Builder.obtain(said, 0, said.length, story, wide).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.12f).setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        c.save()
        c.translate(x, y + 20 * k * g)
        storyIs!!.draw(c)
        c.restore()
    }

    // MARK: - Keys

    /** Back in the list: from what's on later, the channels; from watching, back to the video; from the guide, the categories, then (twice) out. */
    fun listBack() {
        if (cats.moving || column == 0 && cats.inside) {
            if (cats.moving) cats.drop(false) else cats.up()
            changedLine(false)
        } else if (column == 2) {
            column = 1
            aimList(false)
            announce()
            invalidate()
        } else if (listFromGuide && column == 1) {
            column = 0
            keepVisible()
            aimList(false)
            announce()
            invalidate()
        } else if (listFromGuide || live.playing() == null) {
            view.exitPress()
        } else {
            view.leave(WATCH)
        }
    }

    fun listKey(code: Int) {
        if (lineup == null) return
        val list = channels()
        if (column == 2) {
            laterKey(code, list.getOrNull(ch))
            return
        }
        if (cats.moving) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> cats.carryBy(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> cats.carryBy(1)
                else -> if (ok(code)) cats.drop(true)
            }
            changedLine(false)
            return
        }
        if (column == 1 && onParts) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (part > 0) choosePart(part - 1) else {
                    onParts = false
                    column = 0
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> choosePart(Math.min(parts().size, part + 1))
                KeyEvent.KEYCODE_DPAD_UP -> {}
                else -> if (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_CHANNEL_DOWN || ok(code)) onParts = false
            }
            keepVisible()
            aimList(false)
            announce()
            return
        }
        var jump = false     // went round the categories: no gliding through all of them
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP ->
                if (column == 0) jump = moveCategory(-1)
                else if (ch == 0 && parts().isNotEmpty()) onParts = true
                else ch = Math.max(0, ch - (if (code == KeyEvent.KEYCODE_CHANNEL_UP) chRows() else 1))
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN ->
                if (column == 0) jump = moveCategory(1)
                else ch = Math.min(Math.max(0, list.size - 1), ch + (if (code == KeyEvent.KEYCODE_CHANNEL_DOWN) chRows() else 1))
            KeyEvent.KEYCODE_DPAD_LEFT -> if (column == 0) {
                if (!cats.up()) return
                changedLine(true)
                return
            } else column = 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (column == 0) {
                if (cats.enter()) {
                    changedLine(true)
                    return
                }
                toChannels()
            } else toLater(list.getOrNull(ch))
            else -> if (ok(code)) {
                if (column == 0) {
                    if (cat == SEARCH_ROW) {
                        openSearch()
                        return
                    }
                    if (cats.enter()) {
                        changedLine(true)
                        return
                    }
                    toChannels()
                } else if (ch < list.size) {
                    watch(list[ch])
                }
            }
        }
        keepVisible()
        aimList(jump)
        announce()
    }

    private fun toChannels() {
        if (channels().isNotEmpty()) column = 1
    }

    private fun watch(channel: Xtream.Channel) {
        view.playCat = cat
        live.play(channel)
        view.leave(WATCH)
    }

    /** Into what's on later: on the next show, or the one on when there's nothing after it. */
    private fun toLater(channel: Xtream.Channel?) {
        val progs = (if (channel == null) null else programs(channel)) ?: return
        val now = System.currentTimeMillis()
        val at = Math.min(LiveListRules.nextOf(progs, now), progs.size - 1)
        if (at < LiveListRules.firstOf(progs, channel!!, now)) return
        showAt = progs[at].start
        column = 2
    }

    /** What has the focus in what's on later: its channel's shows and which. */
    private fun laterShow(): Pair<Xtream.Channel, Xtream.Program>? {
        val channel = channels().getOrNull(ch) ?: return null
        val progs = programs(channel) ?: return null
        val at = programAt(progs, showAt)
        return if (at < 0) null else Pair(channel, progs[at])
    }

    /**
     * What's on later: ↑ ↓ through the shows (up past the one on, into the catch-up), ← back to the channels; OK on the
     * show on watches it, on one that's over plays it from the catch-up, on one later opens its menu.
     */
    private fun laterKey(code: Int, channel: Xtream.Channel?) {
        val progs = if (channel == null) null else programs(channel)
        val now = System.currentTimeMillis()
        val at = if (progs == null) -1 else programAt(progs, showAt)
        if (at < 0 || code == KeyEvent.KEYCODE_DPAD_LEFT) {
            column = 1
            aimList(false)
            announce()
            return
        }
        val first = Math.min(at, LiveListRules.firstOf(progs!!, channel!!, now))
        val to = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> at - 1
            KeyEvent.KEYCODE_DPAD_DOWN -> at + 1
            KeyEvent.KEYCODE_CHANNEL_UP -> at - laterRows()
            KeyEvent.KEYCODE_CHANNEL_DOWN -> at + laterRows()
            else -> at
        }.coerceIn(first, progs.size - 1)
        showAt = progs[to].start
        if (ok(code)) {
            val p = progs[at]
            if (p.start <= now && p.end > now) watch(channel)
            else if (p.end <= now) watchAgain(channel, p, now)
            else showMenus.laterMenu(p.via ?: channel, p, Runnable { watch(channel) })
            return
        }
        LiveSpeech.say(view, Ui.time(progs[to].start) + ", " + progs[to].title)
    }

    private fun watchAgain(channel: Xtream.Channel, p: Xtream.Program, now: Long) {
        if (!replayable(channel, p, now)) {
            notices.flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
            return
        }
        view.playCat = cat
        guideShows.resumes = LiveResume.positions(context)
        guidePage.playPast(channel, p, Runnable { view.leave(WATCH) })
    }

    /** One row up or down through the categories and Search, round at the ends; true when it went round. */
    private fun moveCategory(dir: Int): Boolean {
        val was = cats.at
        val round = cats.move(dir, true)
        if (cats.at == was) return false
        cat = cats.row!!.cat
        fromTop()
        return round
    }

    /** Another category's channels: they start at the top. */
    private fun fromTop() {
        ch = 0
        chTop = 0
        part = 0
        onParts = false
        plate.snap(0f)
        chScroll.snap(0f)
    }

    private fun choosePart(to: Int) {
        if (to == part) return
        fromTop()
        part = to
        onParts = true
    }

    /** The focus is on another line, or the lines are others: a group opened or left (`at once`), one moved. */
    private fun changedLine(atOnce: Boolean) {
        val was = cat
        cat = cats.row?.cat ?: 0
        if (cat != was) fromTop()
        keepVisible()
        aimList(false)
        if (atOnce) {
            catPlate.snap(catPlate.target)
            catScroll.snap(catScroll.target)
        }
        announce()
        invalidate()
    }

    /** Whether OK, held, has something to say where the focus is. */
    fun holds(): Boolean = column == 2 || column == 1 && !onParts || column == 0 && !cats.moving && (cats.row?.group != null || held(cats.row) != null)

    private fun held(row: LiveFold.Row?): Xtream.Category? = if (row == null || row.group != null) null else lineup?.categories?.getOrNull(row.cat)?.takeIf { view.isProviders(it) }

    /** The category menu's: `cg` picked up, to be put elsewhere among the pinned. */
    private fun carry(cg: Xtream.Category) {
        cats.refresh(cat)
        cats.carry(cg.id!!)
        changedLine(true)
    }

    private fun carry(line: LiveFold.Row) {
        cats.refresh(cat)
        if (line.pinned) cats.carry(line.id) else cats.carryGroup(line.id)
        changedLine(true)
    }

    /** OK on a channel or a show acts when let go; held, its menu. */
    fun heldOk(e: KeyEvent, down: Boolean): Boolean {
        if (down) {
            if (e.repeatCount == 0) {
                view.okDown = true
                view.okHeld = false
            } else if (view.okDown && !view.okHeld) {
                view.okHeld = true
                held()
            }
            return true
        }
        val act = view.okDown && !view.okHeld && !e.isCanceled
        view.okHeld = false
        view.okDown = false
        if (act) {
            listKey(e.keyCode)
            invalidate()
        }
        return true
    }

    private fun held() {
        if (column == 2) {
            val (channel, p) = laterShow() ?: return
            val now = System.currentTimeMillis()
            view.menus.show(p.via ?: channel, p, Runnable { if (p.end <= now) watchAgain(channel, p, now) else watch(channel) })
            return
        }
        if (column == 0) {
            val line = cats.row
            if (line?.group != null) {
                view.menus.group(line, Runnable { carry(line) })
                return
            }
            val cg = held(line) ?: return
            view.menus.category(cg, Runnable { carry(cg) }, Runnable {        // hidden: the focus on the next
                val next = cats.neighbour()
                if (next >= 0) cat = next
            })
            return
        }
        val channel = channels().getOrNull(ch) ?: return
        view.menus.channel(channel, Runnable { watch(channel) }, lineup!!.categories[cat] === view.history)
    }

    /** Something was done with a channel in its menu: the list may be shorter now. */
    fun listChanged() {
        if (view.mode != LIST) return
        ch = Math.min(ch, Math.max(0, channels().size - 1))
        if (channels().isEmpty() && column > 0) column = 0
        keepVisible()
        aimList(false)
        invalidate()
    }

    /** TalkBack reads the focused row. */
    fun announce() {
        if (lineup == null) return
        if (column == 0) {
            LiveSpeech.say(view, cats.spoken())
            return
        }
        if (onParts) {
            LiveSpeech.say(view, if (part == 0) Ui.tr("Todos", "All") else partName(parts()[part - 1]))
            return
        }
        val c = channels().getOrNull(ch) ?: return
        val on = shownOn(c, System.currentTimeMillis())
        LiveSpeech.say(view, LiveSpeech.join(view.spoken(c), if (on == null) "" else Ui.tr("agora: ", "now: ") + on.title,
            if (Xtream.isFavorite(lineup, c.id)) Ui.tr("favorito", "favorite") else ""))
    }
}
