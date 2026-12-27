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
import java.util.ArrayList

/** The guide's groups (left from now): the menu rail and the categories beside the guide. */
internal class LiveGuideGroups(view: LiveView) : LivePart(view) {
    companion object {
        private const val GP_RAIL = 110f
        private val RAIL_ICONS = arrayOf("home", "search", "list", "recordings", "history", "settings")

        private const val RAIL_OPEN_W = 400f
        /** Room for a country's name over its categories, and what shows past the focus. */
        private const val HEAD = 60f
        private const val MORE = 80f
    }

    // The guide's groups (◀ in the guide, TiviMate's): the menu rail and the categories beside the guide, which
    // moves over; ↑ ↓ pick the category (the guide follows), ← the rail, → or OK back to the guide.
    var gGroups = false
    var gRail = false
    var railDown = false
    var railHeld = false
    var gRailIdx = 0
    private var gGroupIdx = 0
    private var gGroupAt = 0f
    /** The countries over the categories, and each row's top (one more: where they end), as the channel list has them. */
    private var headings: List<String?> = emptyList()
    private var tops = FloatArray(1)
    private lateinit var gHead: android.graphics.Paint
    private val panelCats: MutableList<Int> = ArrayList()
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
        val over = if (headings.getOrNull(gGroupIdx) != null) HEAD else 0f
        gGroupAt = LiveListRules.scrollTo(tops[gGroupIdx] - over, tops[gGroupIdx] + GR_STEP, gGroupAt, 1080 - GR_TOP, tops[tops.size - 1] + 20, MORE)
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
        c.drawRect(x0, 0f, x0 + GP_RAIL * k, h.toFloat(), fill)
        fill.color = LiveTheme.column
        c.drawRect(x0 + GP_RAIL * k, 0f, dx, h.toFloat(), fill)
        // The categories, the focused one (or the guide's, from the rail) on a tile.
        val top = gGroupTop.value
        val byCountry = headings.any { it != null }
        groupRow(x0 + GP_RAIL * k, gGroupRow.value, top, view.focusRect)
        view.focusRect.right = dx - 24 * k
        fill.color = if (gRail) LiveTheme.surface else LiveTheme.tile
        c.drawRoundRect(view.focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
        for (i in panelCats.indices) {
            val cg = lineup!!.categories[panelCats[i]]
            groupRow(x0 + GP_RAIL * k, tops[i], top, r)
            if (r.top > h + HEAD * k || r.bottom < 0) continue
            r.right = dx - 24 * k
            val heading = headings.getOrNull(i)
            if (heading != null) Marquee.line(c, view.countryHeading(heading), r.left + 28 * k, r.top - 14 * k, r.width() - 56 * k, gHead, k, false)
            val grouped = byCountry && view.countryGroup(cg) != null        // under its country it needs no tag
            val onTile = !gRail && Math.abs(gGroupRow.value - tops[i]) < GR_STEP / 2
            text.color = if (onTile) LiveTheme.ink else LiveTheme.pg(0xE6FFFFFF.toInt())
            gCount.color = if (onTile) Ui.alpha(LiveTheme.ink, 0.6f) else LiveTheme.pg(0x80FFFFFF.toInt())
            val size = cg.channels.size.toString()
            c.drawText(size, r.right - 24 * k - gCount.measureText(size), r.centerY() + Ui.halfCap(gCount), gCount)
            view.textAndTag(c, if (grouped) view.plainCategory(cg.name) else view.nameOfCategory(cg.name), if (grouped) "" else view.tagOfCategory(cg.name), r.left + 28 * k, r.centerY() + Ui.halfCap(text), text,
                r.width() - 80 * k - gCount.measureText(size), onTile)
        }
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
        c.drawRect(x0, 0f, x0 + wide, h.toFloat(), fill)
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
        listGroups()
        if (panelCats.isEmpty()) return
        gGroups = true
        gRail = false
        gGroupIdx = Math.max(0, panelCats.indexOf(view.guidePage.gCat))
        gGroupAt = tops[gGroupIdx] - (1080 - GR_TOP) / 2       // in the middle
        showGroup()
        gGroupRow.snap(tops[gGroupIdx])
        gGroupTop.snap(gGroupAt)
        gPanel.target = 1f
        live.shiftPreview(if (videoRight()) 0f else GP_W)       // the window moves over with the guide (TiviMate's)
        LiveSpeech.say(view, lineup!!.categories[view.guidePage.gCat].name)
        invalidate()
    }

    private fun listGroups() {
        panelCats.clear()
        for (i in 0 until lineup!!.categories.size) {
            panelCats.add(i)
        }
        headings = LiveListRules.headings(panelCats.map { view.countryGroup(lineup!!.categories[it]) })
        // (The rules leave the first row to the channel list's Search.)
        val all = LiveListRules.tops(headings, GR_STEP, HEAD)
        tops = FloatArray(all.size - 1) { all[it + 1] - GR_STEP }
    }

    /** The channels were read again: the groups as they are now, the guide's own in focus. */
    fun relisted() {
        if (panelCats.isEmpty()) return
        listGroups()
        if (panelCats.isEmpty()) {
            if (gGroups) closeGuideGroups()
            return
        }
        gGroupIdx = Math.max(0, panelCats.indexOf(view.guidePage.gCat))
        showGroup()
        gGroupRow.snap(tops[gGroupIdx])
        gGroupTop.snap(gGroupAt)
    }

    fun closeGuideGroups() {
        gRail = false
        gGroups = false
        gPanel.target = 0f
        live.shiftPreview(0f)
        invalidate()
    }

    /** Keys with the guide's groups beside it. */
    fun guideGroupsKey(code: Int) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                val d = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else if (code == KeyEvent.KEYCODE_DPAD_DOWN) 1
                else if (code == KeyEvent.KEYCODE_CHANNEL_UP) -groupRows() else groupRows()
                if (gRail) {
                    gRailIdx = Math.max(0, Math.min(RAIL_ICONS.size - 1, gRailIdx + (if (d > 0) 1 else -1)))
                } else {
                    gGroupIdx = Math.max(0, Math.min(panelCats.size - 1, gGroupIdx + d))
                    useGuideCategory(panelCats[gGroupIdx])
                    showGroup()
                    gGroupRow.target = tops[gGroupIdx]
                    gGroupTop.target = gGroupAt
                    LiveSpeech.say(view, lineup!!.categories[view.guidePage.gCat].name)
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT ->
                gRail = true
            KeyEvent.KEYCODE_DPAD_RIGHT ->
                if (gRail) gRail = false else closeGuideGroups()
            else -> if (ok(code)) {
                if (!gRail) {
                    closeGuideGroups()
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
