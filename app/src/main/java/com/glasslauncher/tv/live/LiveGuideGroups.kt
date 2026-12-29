package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.RectF
import android.view.KeyEvent
import com.glasslauncher.tv.live.LiveGuideLayout.G_ROWS
import com.glasslauncher.tv.live.LiveGuideLayout.videoRight
import com.glasslauncher.tv.live.LiveView.Companion.F_ALL
import com.glasslauncher.tv.live.LiveView.Companion.GP_W
import com.glasslauncher.tv.live.LiveView.Companion.GR_STEP
import com.glasslauncher.tv.live.LiveView.Companion.GR_TOP
import com.glasslauncher.tv.live.LiveView.Companion.GR_W
import com.glasslauncher.tv.live.LiveView.Companion.ok
import com.glasslauncher.tv.live.LiveView.Companion.scroll

/** The guide's groups (left from now): the menu rail and the categories beside the guide. */
internal class LiveGuideGroups(view: LiveView) : LivePart(view) {
    companion object {
        private const val RAIL_SHADE = 0x40000000
        private const val GP_RAIL = 110f
        private val RAIL_ICONS = arrayOf("home", "search", "list", "recordings", "history", "settings")

        private const val RAIL_OPEN_W = 400f
        /** Room for a country's name over its categories, and what shows past the focus. */
        private const val HEAD = 60f
        private const val MORE = 80f
        private const val TITLE = 84f
    }

    // The guide's groups (◀ in the guide, TiviMate's): the menu rail and the categories beside the guide, which
    // moves over; ↑ ↓ pick the category (the guide follows), ← the rail, → or OK back to the guide.
    var gGroups = false
    var gRail = false
    var railDown = false
    var railHeld = false
    var gRailIdx = 0
    private var gGroupAt = 0f
    /** The categories' lines, as the channel list has them (Search is on the rail). */
    private val cats = LiveCats(view, GR_STEP, HEAD, TITLE, false)
    private lateinit var gHead: android.graphics.Paint
    val gPanel = Spring(0.26f, 1f, 0f)
    val gGroupRow = Spring.select()
    val gGroupTop = Spring.scroll()
    /** The rail opening (1: its names beside its icons, YouTube TV's side menu) while it has the focus. */
    val gRailOpen = Spring(0.26f, 1f, 0f)
    val gRailRow = Spring.select()
    /** Its names and counts (null: made again, for another size or look). */
    var gText: android.graphics.Paint? = null
    private lateinit var gCount: android.graphics.Paint

    /** A row of the guide's categories panel, whose column starts at `x`, `at` down the list. */
    private fun groupRow(x: Float, at: Float, scrolled: Float, out: RectF) {
        val y = (GR_TOP + at - scrolled) * k
        out.set(x, y, x + (GR_W - 24) * k, y + (GR_STEP - 8) * k)
    }

    private fun groupRows(): Int {
        return ((1080 - GR_TOP) / GR_STEP).toInt()
    }

    /** Scrolls so the focused category shows (its country's name with it, when it's the first). */
    private fun showGroup() {
        val top = cats.tops[cats.at]
        gGroupAt = LiveListRules.scrollTo(top - cats.over(), top + GR_STEP, gGroupAt, 1080 - GR_TOP, cats.tops[cats.tops.size - 1] + 20, MORE)
    }

    private val sideBox = android.graphics.RectF()

    /** A panel the screen's height from [l] to [r], in the pen's colour; glass in the glass looks, [shade] of black on it. */
    private fun side(c: Canvas, l: Float, r: Float, shade: Int) {
        sideBox.set(l, 0f, r, h.toFloat())
        LiveGlass.card(c, sideBox, 0f, fill)
        if (shade == 0 || !LiveTheme.hasGround()) return
        fill.color = shade
        c.drawRect(sideBox, fill)
    }

    /** The rail (Search, the channel list, Recordings, History, Settings) and the categories, sliding in at the left. */
    fun drawGuideGroups(c: Canvas, dx: Float) {
        if (gText == null) {
            gText = Ui.text(Ui.medium, 32 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
            gCount = Ui.numbers(Ui.medium, 24 * k, LiveTheme.pg(0x80FFFFFF.toInt()))
            gHead = Ui.text(Ui.semibold, 25 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
        }
        val text = gText!!
        val x0 = dx - GP_W * k
        val a = Ui.clamp(view.appear.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        fill.shader = null
        fill.color = LiveTheme.railColor     // the style's: Glassio's greys, the others from their background
        side(c, x0, x0 + GP_RAIL * k, RAIL_SHADE)
        fill.color = LiveTheme.column
        side(c, x0 + GP_RAIL * k, dx, 0)
        // The categories, the focused one (or the guide's, from the rail) on a tile.
        val top = gGroupTop.value
        val rows = cats.rows
        val tops = cats.tops
        groupRow(x0 + GP_RAIL * k, gGroupRow.value, top, view.focusRect)
        view.focusRect.right = dx - 24 * k
        fill.color = if (gRail) LiveTheme.surface else LiveTheme.tile
        val come = Ui.clamp(cats.slide.value)
        val inner = if (come < 0.995f) c.saveLayerAlpha(x0 + GP_RAIL * k, 0f, dx, h.toFloat(), Math.round(255 * come)) else c.save()
        c.clipRect(x0 + GP_RAIL * k, 0f, dx, h.toFloat())
        c.translate((1 - come) * cats.way * 40 * k, 0f)
        c.drawRoundRect(view.focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
        if (cats.inside) {      // the open group, and the way back
            val cy = (GR_TOP + 36 - top) * k
            val x = x0 + GP_RAIL * k + 28 * k
            text.color = LiveTheme.pg(0xE6FFFFFF.toInt())
            Symbols.draw(context, c, "chevron_left", x + 8 * k, cy, 28 * k, text.color)
            Marquee.line(c, view.groupName(cats.group.key), x + 36 * k, cy + Ui.halfCap(text), dx - x - 70 * k, text, k, false)
        }
        for (i in rows.indices) {
            val row = rows[i]
            groupRow(x0 + GP_RAIL * k, tops[i], top, r)
            if (r.top > h + HEAD * k || r.bottom < 0) continue
            r.right = dx - 24 * k
            if (row.heading != null) Marquee.line(c, view.categoryHeading(row.heading), r.left + 28 * k, r.top - 14 * k, r.width() - 56 * k, gHead, k, false)
            val onTile = !gRail && Math.abs(gGroupRow.value - tops[i]) < GR_STEP / 2
            text.color = if (onTile) LiveTheme.ink else LiveTheme.pg(0xE6FFFFFF.toInt())
            gCount.color = if (onTile) Ui.alpha(LiveTheme.ink, 0.6f) else LiveTheme.pg(0x80FFFFFF.toInt())
            var end = r.right - 24 * k
            if (row.group != null) {
                Symbols.draw(context, c, "chevron_right", end - 6 * k, r.centerY(), 23 * k, gCount.color)
                end -= 26 * k
            }
            val size = cats.count(row)
            c.drawText(size, end - gCount.measureText(size), r.centerY() + Ui.halfCap(gCount), gCount)
            var x = r.left + 28 * k
            if (cats.moving && i == cats.at) {
                Symbols.draw(context, c, "move", x + 12 * k, r.centerY(), 27 * k, text.color)
                x += 44 * k
            }
            view.textAndTag(c, cats.name(row), cats.tag(row), x, r.centerY() + Ui.halfCap(text), text, end - gCount.measureText(size) - 18 * k - x, onTile)
        }
        c.restoreToCount(inner)
        text.color = LiveTheme.pg(0xE6FFFFFF.toInt())
        gCount.color = LiveTheme.pg(0x80FFFFFF.toInt())
        drawRail(c, x0)
        c.restoreToCount(save)
    }

    /**
     * The rail: its icons in a column (Search, the channel list, Recordings, History; Settings at the foot). With the
     * focus it opens over the categories, YouTube TV's side menu: each icon with its name, the focused one on the
     * theme's tile; without it, a soft mark on none and the icons alone.
     */
    private fun drawRail(c: Canvas, x0: Float) {
        val text = gText!!
        val open = Ui.clamp(gRailOpen.value)
        val wide = (GP_RAIL + (RAIL_OPEN_W - GP_RAIL) * open) * k
        if (open > 0.01f) {     // the panel opening over the categories, a shadow at its edge
            fill.shader = null
            fill.color = Ui.alpha(0x99000000.toInt(), open)
            c.drawRect(x0 + wide, 0f, x0 + GP_W * k, h.toFloat(), fill)
        }
        fill.color = LiveTheme.railColor
        side(c, x0, x0 + wide, RAIL_SHADE)
        fill.color = LiveTheme.pg(0x14FFFFFF)
        c.drawRect(x0 + wide - 1.5f * k, 0f, x0 + wide, h.toFloat(), fill)
        val names = arrayOf(Ui.tr("Início", "Home"), Ui.tr("Buscar", "Search"), Ui.tr("Lista de canais", "Channels list"),
            Ui.tr("Gravações", "Recordings"), Ui.tr("Histórico", "History"), Ui.tr("Ajustes", "Settings"))
        if (gRail) {        // the focus, gliding between the items
            val fy = railY(gRailRow.value)
            r.set(x0 + 18 * k, fy - 38 * k, x0 + wide - 18 * k, fy + 38 * k)
            fill.color = LiveTheme.tile
            c.drawRoundRect(r, 20 * k * LiveTheme.round, 20 * k * LiveTheme.round, fill)
        }
        for (i in 0 until RAIL_ICONS.size) {
            val cy = railY(i.toFloat())
            val cx = x0 + GP_RAIL / 2 * k
            val on = gRail && i == gRailIdx
            Symbols.draw(context, c, RAIL_ICONS[i], cx, cy, 30 * k, if (on) LiveTheme.ink else LiveTheme.pg(0xB3FFFFFF.toInt()))
            if (open > 0.05f) {
                val was = text.color
                text.color = if (on) LiveTheme.ink else was      // on the focus: its ink (dark on a white one)
                text.alpha = Math.round(255 * open * (if (on) 1f else 0.75f))
                Marquee.line(c, names[i], x0 + (GP_RAIL - 4) * k, cy + Ui.halfCap(text), wide - (GP_RAIL + 30) * k, text, k, on)
                text.color = was
            }
        }
    }

    /** Rail item `i`'s middle (a fraction while gliding): the first four from the top, Settings at the foot. */
    private fun railY(i: Float): Float {
        if (i <= 4) return (260 + i * 100) * k
        return (660 + (i - 4) * 340) * k
    }

    /** ◀ in the guide (or Back before anything plays): the rail and the categories beside it, the focus on the guide's category. */
    fun openGuideGroups() {
        cats.open(view.guidePage.gCat)
        if (cats.rows.isEmpty()) return
        gGroups = true
        gRail = false
        gGroupAt = cats.tops[cats.at] - (1080 - GR_TOP) / 2       // in the middle
        showGroup()
        gGroupRow.snap(cats.tops[cats.at])
        gGroupTop.snap(gGroupAt)
        gPanel.target = 1f
        live.shiftPreview(if (videoRight()) 0f else GP_W)       // the window moves over with the guide (TiviMate's)
        LiveSpeech.say(view, cats.spoken())
        invalidate()
    }

    /** The channels were read again: the groups as they are now, the focus where it was. */
    fun relisted() {
        if (!gGroups) return
        cats.refresh(if (cats.row?.group != null) LiveFold.GROUP else view.guidePage.gCat)
        showGroup()
        gGroupRow.snap(cats.tops[cats.at])
        gGroupTop.snap(gGroupAt)
    }

    /** What opens or closes comes in. */
    fun step(dt: Float): Boolean = cats.slide.step(dt)

    /** On line `cats.at`: the guide follows it (a group leaves the guide as it is); `snap`: other lines than before. */
    private fun onLine(snap: Boolean) {
        val row = cats.row ?: return
        if (row.group == null && row.cat >= 0 && row.cat != view.guidePage.gCat) useGuideCategory(row.cat)
        showGroup()
        gGroupRow.target = cats.tops[cats.at]
        gGroupTop.target = gGroupAt
        if (snap) {
            gGroupRow.snap(gGroupRow.target)
            gGroupTop.snap(gGroupTop.target)
        }
        LiveSpeech.say(view, cats.spoken())
        invalidate()
    }

    /** Back: what's being moved stays where it was, else out of the open group; false when there's neither. */
    fun back(): Boolean {
        if (gRail) return false
        if (cats.moving) cats.drop(false)
        else if (!cats.up()) return false
        onLine(true)
        return true
    }

    private var okDown = false
    private var okHeld = false

    /** OK on a category acts when let go; held, its menu. False: not here. */
    fun heldOk(code: Int, first: Boolean, down: Boolean, canceled: Boolean): Boolean {
        val row = cats.row
        val line = if (gRail || cats.moving || row?.group == null) null else row
        val cg = if (gRail || cats.moving || row == null || row.group != null) null else lineup?.categories?.getOrNull(row.cat)?.takeIf { view.isProviders(it) }
        if (cg == null && line == null && !okDown) return false
        if (down) {
            if (first) {
                okDown = true
                okHeld = false
            } else if (okDown && !okHeld && line != null) {
                okHeld = true
                view.menus.group(line, Runnable {
                    cats.refresh(LiveFold.GROUP)
                    if (line.pinned) cats.carry(line.id) else cats.carryGroup(line.id)
                    onLine(true)
                    notices.flash(Ui.tr("▲ ▼ movem, OK solta", "▲ ▼ move it, OK puts it down"))
                })
            } else if (okDown && !okHeld && cg != null) {
                okHeld = true
                view.menus.category(cg, Runnable {
                    cats.refresh(row!!.cat)
                    cats.carry(cg.id!!)
                    onLine(true)
                    notices.flash(Ui.tr("▲ ▼ movem, OK solta", "▲ ▼ move it, OK puts it down"))
                }, Runnable {
                    val next = cats.neighbour()
                    if (next >= 0) useGuideCategory(next)
                })
            }
            return true
        }
        val act = okDown && !okHeld && !canceled
        okDown = false
        okHeld = false
        if (act) guideGroupsKey(code)
        return true
    }

    /** The categories changed (one hidden, joined or pinned). */
    fun changed() = relisted()

    fun closeGuideGroups() {
        gRail = false
        gGroups = false
        gPanel.target = 0f
        live.shiftPreview(0f)
        invalidate()
    }

    /** Keys with the guide's groups beside it. */
    fun guideGroupsKey(code: Int) {
        if (cats.moving && !gRail) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> cats.carryBy(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> cats.carryBy(1)
                else -> if (ok(code)) cats.drop(true)
            }
            onLine(false)
            return
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                val d = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else if (code == KeyEvent.KEYCODE_DPAD_DOWN) 1
                else if (code == KeyEvent.KEYCODE_CHANNEL_UP) -groupRows() else groupRows()
                if (gRail) {
                    gRailIdx = Math.max(0, Math.min(RAIL_ICONS.size - 1, gRailIdx + (if (d > 0) 1 else -1)))
                } else {
                    cats.move(d, false)
                    onLine(false)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT ->
                if (gRail || !cats.up()) gRail = true else onLine(true)
            KeyEvent.KEYCODE_DPAD_RIGHT ->
                if (gRail) gRail = false else if (cats.enter()) onLine(true) else closeGuideGroups()
            else -> if (ok(code)) {
                if (!gRail) {
                    if (cats.enter()) onLine(true) else closeGuideGroups()
                } else {
                    val which = gRailIdx
                    closeGuideGroups()
                    when (which) {
                        0 -> view.openHome()
                        1 -> listPage.openSearch()
                        2 -> listPage.openList()
                        3 -> view.openRecordings()
                        4 -> listPage.openHistory()
                        else -> view.openSettings()
                    }
                }
            }
        }
        invalidate()
    }

    /** The guide on category `index` (from its groups): its rows from the top, the playing channel's if it has it. */
    private fun useGuideCategory(index: Int) {
        view.guidePage.gFilter = F_ALL
        view.guidePage.gFiltered = null
        view.guidePage.gChips = false
        view.guidePage.gHead = 0
        view.guidePage.gCat = index
        val rows = view.guidePage.guideChannels()
        val playing = live.playing()
        view.guidePage.gRow = 0
        var i = 0
        while (playing != null && i < rows.size) {
            if (rows[i].id == playing.id) view.guidePage.gRow = i
            i++
        }
        view.guidePage.gTop = scroll(view.guidePage.gRow, 0, G_ROWS, rows.size)
        val now = System.currentTimeMillis()
        if (view.guidePage.gTime < now) view.guidePage.gTime = now
        view.guidePage.aimGuide(true)
    }
}
