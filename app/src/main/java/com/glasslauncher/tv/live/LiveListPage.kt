package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import com.glasslauncher.tv.live.LiveGuideLayout.C3_CH_STEP
import com.glasslauncher.tv.live.LiveGuideLayout.CH_W
import com.glasslauncher.tv.live.LiveGuideLayout.C_STEP
import com.glasslauncher.tv.live.LiveView.Companion.C3_PANEL
import com.glasslauncher.tv.live.LiveView.Companion.DAY
import com.glasslauncher.tv.live.LiveView.Companion.DIM
import com.glasslauncher.tv.live.LiveView.Companion.GR_STEP
import com.glasslauncher.tv.live.LiveView.Companion.GR_TOP
import com.glasslauncher.tv.live.LiveView.Companion.GR_W
import com.glasslauncher.tv.live.LiveView.Companion.LIST
import com.glasslauncher.tv.live.LiveView.Companion.SEARCH
import com.glasslauncher.tv.live.LiveView.Companion.SETTINGS_ROW
import com.glasslauncher.tv.live.LiveView.Companion.WATCH
import com.glasslauncher.tv.live.LiveView.Companion.WHITE
import com.glasslauncher.tv.live.LiveView.Companion.accent
import com.glasslauncher.tv.live.LiveView.Companion.fold
import com.glasslauncher.tv.live.LiveView.Companion.ok
import com.glasslauncher.tv.live.LiveView.Companion.programAt
import com.glasslauncher.tv.live.LiveView.Companion.replayable
import com.glasslauncher.tv.live.LiveView.Companion.scroll
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import java.util.Locale

/** The channel list: the categories, the channels with what's on, the focused one's day beside them; and its search. */
internal class LiveListPage(view: LiveView) : LivePart(view) {
    companion object {
        private const val C_TOP = 76f
        private const val SC_W = 520f
        private const val C3_CATS = 324f
        private const val C3_CAT_TOP = 87f
        private const val C3_CAT_STEP = 63f
        private const val C3_CH_TOP = 107f

        /** The TV's own days since 1970 (one after the other over New Year too). */
        private fun dayOf(cal: java.util.Calendar, t: Long): Int {
            cal.timeInMillis = t
            return Math.floorDiv(t + cal.get(java.util.Calendar.ZONE_OFFSET) + cal.get(java.util.Calendar.DST_OFFSET), 24 * 3600_000L).toInt()
        }
    }

    /** The focused category (SETTINGS_ROW: the Settings row, drawn first, above Favorites), the playing one. */
    var column = 1
    var cat = 0
    private var catTop = 0
    var ch = 0
    var chTop = 0
    val lCat = Spring.select()
    val lCh = Spring.select()
    val lCol = Spring(0.24f, 1f, 1f)
    val lCatTop = Spring.scroll()
    val lChTop = Spring.scroll()

    val search = Xtream.Category()
    var query = ""
    var lName: Paint? = null
    private lateinit var lShow: Paint
    private lateinit var lHead: Paint
    private lateinit var lSmall: Paint
    lateinit var lNum: Paint
    lateinit var lGroup: Paint
    private lateinit var lTime: Paint
    private lateinit var lTitle: Paint
    private lateinit var lCardTitle: TextPaint
    private lateinit var lCardAbout: TextPaint
    private lateinit var lCardEpisode: Paint
    private var cardTitle: StaticLayout? = null
    private var cardAbout: StaticLayout? = null
    private var cardTitleText = ""
    private var cardAboutText = ""
    private val listCal = java.util.Calendar.getInstance()
    /** The list came from the guide (its Back): Back there leaves Live TV (twice); from watching, back to the video. */
    var listFromGuide = false
    /** With the focus in the schedule (column 2, → from a channel): the focused program's place in its programs. */
    private var sIdx = 0

    fun openList() {
        if (lineup == null) return
        live.setPreview(false)
        view.enter(LIST)
        listFromGuide = false
        view.refreshHistory()
        column = 1
        cat = view.playCat
        val playing = live.playing()
        val list = channels()
        ch = 0
        var i = 0
        while (playing != null && i < list.size) {
            if (list[i].id == playing.id) ch = i
            i++
        }
        keepVisible()
        aimList(true)
        announce()
        invalidate()
    }

    /**
     * The channel list over the video, TiviMate's way: the category's channels in a panel at the left (logo, name,
     * what's on now and how far it is), the focused channel's schedule beside it and its show's details in a card at
     * the right, over the video. ← brings the categories in from the left (the channels move over, the schedule
     * goes). The focus is a red tile; the rows and the panels move on springs.
     */
    fun drawList(c: Canvas) {
        if (lineup == null) return
        if (lName == null) makeListPaints()
        if (LiveTheme.cinema()) {
            drawListGlassio3(c)
            return
        }
        val a = Ui.clamp(view.appear.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        c.translate(-(1 - a) * 90 * k, 0f)
        val col = Ui.clamp(lCol.value)       // 1: the channels in front; 0: the categories beside them
        val gx = -GR_W * col * k
        val cx = gx + GR_W * k
        val list = channels()
        // The categories (sliding out to the left while the channels are in front).
        if (col < 0.995f) {
            // Frosted: dark glass over the video (it shows through faintly), a fine light edge at its side.
            fill.shader = null
            fill.color = (LiveTheme.bg and 0x00FFFFFF) or 0xE6000000.toInt()
            c.drawRect(gx, 0f, gx + GR_W * k, h.toFloat(), fill)
            fill.color = 0x14FFFFFF
            c.drawRect(gx + GR_W * k - 1.5f * k, 0f, gx + GR_W * k, h.toFloat(), fill)
            drawCategories(c, gx)
        }
        // The channels' panel, as the design has it (LiveTheme.listPanel): its header (the category, how many), then the rows.
        drawListPanel(c, cx)
        val heading = if (cat >= 0 && cat < lineup!!.categories.size) lineup!!.categories[cat].name else Ui.tr("Ajustes", "Settings")
        var count = if (list === view.recordings.channels)
            list.size.toString() + " " + (if (list.size == 1) Ui.tr("gravação", "recording") else Ui.tr("gravações", "recordings"))
        else list.size.toString() + Ui.tr(" canais", " channels")
        if (searchingShows && list === search.channels) count = Ui.tr("buscando…", "searching…")
        val countW = lSmall.measureText(count)
        Marquee.line(c, heading, cx + 32 * k, C_TOP / 2 * k + Ui.halfCap(lHead), (CH_W - 90) * k - countW, lHead, k, true)
        c.drawText(count, cx + (CH_W - 28) * k - countW, C_TOP / 2 * k + Ui.halfCap(lSmall), lSmall)
        c.save()
        c.clipRect(cx, C_TOP * k, cx + CH_W * k, h.toFloat())
        drawChannels(c, list, cx, col)
        c.restore()
        if (list.isEmpty() && cat >= 0 && cat < lineup!!.categories.size) {
            val empty = if (lineup!!.categories[cat] === view.recordings)
                Ui.tr("Segure OK num programa do guia para gravar.", "Hold OK on a show in the guide to record it.")
            else if (lineup!!.categories[cat] === view.history) Ui.tr("Os canais que você assistir aparecem aqui.", "Channels you watch show up here.")
            else if (lineup!!.categories[cat] !== search) Ui.tr("Nenhum canal aqui.", "No channels here.")
            else if (query.jtrim().isEmpty()) Ui.tr("Aperte OK e digite o nome ou o número de um canal.", "Press OK and type a channel's name or number.")
            else Ui.tr("Nenhum canal com esse nome.", "No channels match.")
            Marquee.line(c, empty, cx + 32 * k, (C_TOP + 60) * k, (CH_W - 64) * k, lSmall, k, true)
        }
        // The focused channel's schedule and its show (with the channels in front).
        if (col > 0.01f && ch < list.size && list !== view.recordings.channels) {
            val layer = if (col < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * col)) else c.save()
            drawSchedule(c, list[ch], cx + CH_W * k)
            c.restoreToCount(layer)
        }
        c.restoreToCount(save)
        if (list === view.recordings.channels) {     // the list follows while one is recording
            view.refreshRecordings()
            view.postInvalidateDelayed(2000)
        } else {
            view.postInvalidateDelayed(30_000 - System.currentTimeMillis() % 30_000)   // the progress bars move on
        }
    }

    var c3Group: Paint? = null
    private lateinit var c3GroupOn: Paint
    private lateinit var c3GroupHead: Paint
    private lateinit var c3Head: Paint
    private lateinit var c3Name: Paint
    private lateinit var c3Sub: Paint
    private lateinit var c3Num: Paint
    private lateinit var c3Pill: Paint
    private lateinit var c3Playing: Paint
    private lateinit var c3Title: Paint
    private lateinit var c3Hint: Paint
    var c3Shade: Shader? = null

    /** The categories and channels on one dark panel at the left; the channel playing shows at the right, and what OK does. */
    private fun drawListGlassio3(c: Canvas) {
        if (c3Group == null) {
            c3Group = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(WHITE))
            c3GroupOn = Ui.text(Ui.semibold, 21 * k, LiveTheme.pg(WHITE))
            c3GroupHead = Ui.text(Ui.semibold, 19.5f * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            c3Head = Ui.text(Ui.displaySemibold, 33 * k, LiveTheme.pg(WHITE))
            c3Name = Ui.text(Ui.semibold, 22.5f * k, LiveTheme.pg(WHITE))
            c3Sub = Ui.text(Ui.regular, 18 * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            c3Num = Ui.numbers(Ui.medium, 19.5f * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            c3Pill = Ui.badge(Ui.semibold, 16.5f * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            c3Playing = Ui.text(Ui.medium, 19.5f * k, LiveTheme.pg(0xFFE8E8EC.toInt()))
            c3Title = Ui.text(Ui.displaySemibold, 45 * k, LiveTheme.pg(WHITE))
            c3Hint = Ui.text(Ui.regular, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
        }
        val a = Ui.clamp(view.appear.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        fill.shader = null
        fill.color = LiveTheme.bg
        c.drawRect(0f, 0f, C3_PANEL * k, h.toFloat(), fill)
        fill.color = LiveTheme.cellPast
        c.drawRect(0f, 0f, C3_CATS * k, h.toFloat(), fill)
        c.save()
        c.clipRect(0f, 0f, C3_CATS * k, h.toFloat())
        drawCategoriesGlassio3(c)
        c.restore()
        val list = channels()
        val cx = C3_CATS * k
        val heading = if (cat >= 0 && cat < lineup!!.categories.size) lineup!!.categories[cat].name else Ui.tr("Ajustes", "Settings")
        view.textAndTag(c, view.nameOfCategory(heading), view.tagOfCategory(heading), cx + 30 * k, 74 * k, c3Head, (C3_PANEL - C3_CATS - 72) * k)
        c.save()
        c.clipRect(cx, (C3_CH_TOP - 6) * k, C3_PANEL * k, h.toFloat())
        drawChannelsGlassio3(c, list, cx)
        c.restore()
        if (list.isEmpty() && cat >= 0 && cat < lineup!!.categories.size) {
            val empty = if (lineup!!.categories[cat] === view.recordings)
                Ui.tr("Segure OK num programa do guia para gravar.", "Hold OK on a show in the guide to record it.")
            else if (lineup!!.categories[cat] === view.history) Ui.tr("Os canais que você assistir aparecem aqui.", "Channels you watch show up here.")
            else if (lineup!!.categories[cat] !== search) Ui.tr("Nenhum canal aqui.", "No channels here.")
            else if (query.jtrim().isEmpty()) Ui.tr("Aperte OK e digite o nome ou o número de um canal.", "Press OK and type a channel's name or number.")
            else Ui.tr("Nenhum canal com esse nome.", "No channels match.")
            Marquee.line(c, empty, cx + 30 * k, (C3_CH_TOP + 30) * k, (C3_PANEL - C3_CATS - 72) * k, c3Sub, k, true)
        }
        if (column == 2 && ch < list.size) drawSchedule(c, list[ch], C3_PANEL * k)       // Right: the channel's schedule
        else drawPlayingGlassio3(c, list)
        c.restoreToCount(save)
        if (list === view.recordings.channels) {     // the list follows while one is recording
            view.refreshRecordings()
            view.postInvalidateDelayed(2000)
        } else {
            view.postInvalidateDelayed(30_000 - System.currentTimeMillis() % 30_000)   // the progress bars move on
        }
    }

    private fun drawCategoriesGlassio3(c: Canvas) {
        c.drawText(Ui.tr("Categorias", "Categories"), 42 * k, 61 * k, c3GroupHead)
        val n = lineup!!.categories.size
        val top = lCatTop.value
        val first = Math.max(0, Math.floor(top.toDouble()).toInt())
        val last = Math.min(n, first + catRows() + 2)
        catRow(0f, lCat.value, top, view.focusRect)
        fill.color = if (column == 0) LiveTheme.tile else LiveTheme.pg(0x33FFFFFF)
        val rr = 15 * k * LiveTheme.rounding()
        if (view.focusRect.bottom > 70 * k) c.drawRoundRect(view.focusRect, rr, rr, fill)
        for (i in first until last) {
            catRow(0f, i.toFloat(), top, r)
            if (r.top < 72 * k) continue      // scrolled up under the heading
            val chosen = i == cat
            val p = if (chosen) c3GroupOn else c3Group!!
            p.color = if (chosen && column == 0) LiveTheme.ink else LiveTheme.pg(WHITE)
            val cg = lineup!!.categories[i]
            var tx = r.left + 18 * k
            if (cg === search) {
                drawMagnifier(c, tx + 8 * k, r.centerY(), 9 * k, p.color)
                tx += 28 * k
            }
            view.textAndTag(c, view.nameOfCategory(cg.name), view.tagOfCategory(cg.name), tx, r.centerY() + Ui.halfCap(p), p, r.right - 12 * k - tx, column == 0 && i == cat)
        }
    }

    private fun drawChannelsGlassio3(c: Canvas, list: List<Xtream.Channel>, cx: Float) {
        val top = lChTop.value
        val first = Math.max(0, Math.floor(top.toDouble()).toInt())
        val last = Math.min(list.size, first + chRows() + 2)
        val rr = 18 * k * LiveTheme.rounding()
        for (i in first until last) {
            chRow(cx, i.toFloat(), top, r)
            fill.color = LiveTheme.cellLater
            c.drawRoundRect(r, rr, rr, fill)
        }
        if (!list.isEmpty()) {
            chRow(cx, lCh.value, top, view.focusRect)
            fill.color = if (column == 1) LiveTheme.tile else if (column == 2) LiveTheme.pg(0x26FFFFFF) else LiveTheme.cellLater
            c.drawRoundRect(view.focusRect, rr, rr, fill)
        }
        val playing = live.playing()
        val now = System.currentTimeMillis()
        for (i in first until last) {
            val channel = list[i]
            chRow(cx, i.toFloat(), top, r)
            val on = column == 1 && i == ch
            val ink = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
            val sub = if (on) LiveTheme.inkSoft() else LiveTheme.pg(0xFFB3B3B8.toInt())
            c3Name.color = ink
            c3Sub.color = sub
            c3Num.color = sub
            val mark = LiveOptions.channelMark(context)
            val num = if (channel.num > 0 && mark != LiveOptions.MARK_LOGO) channel.num.toString() else ""
            var x = r.left + 21 * k + 72 * k + 12 * k
            val right = r.right - 21 * k
            if (mark == LiveOptions.MARK_NUMBER) {
                c.drawText(view.ellipsize(num, c3Num, 72 * k), r.left + 21 * k, r.centerY() + Ui.halfCap(c3Num), c3Num)
            } else {
                view.guideCells.markBox.set(r.left + 15 * k, r.centerY() - 32 * k, r.left + 105 * k, r.centerY() + 32 * k)
                view.drawLogoBare(c, channel, view.guideCells.markBox, 1f, on, false)      // its resolution badge goes after the country
                x = view.guideCells.markBox.right + 15 * k
            }
            // At the right: how far the show is, then what's special about the channel.
            val second: String?
            var f = -1f
            if (list === search.channels && found[channel.id] != null) {
                second = found[channel.id]
            } else if (list === view.recordings.channels) {
                second = view.recNote[channel.id]
            } else {
                val p = view.onNow(channel, now)
                second = if (p == null) "" else p.title
                if (p != null) f = Ui.clamp((now - p.start) / (p.end - p.start).toFloat())
            }
            var mx = right
            if (f >= 0) {
                val by = r.centerY() - 3 * k
                val bl = right - 66 * k
                fill.color = if (on) Ui.alpha(LiveTheme.ink, 0.2f) else 0x38FFFFFF
                c.drawRoundRect(bl, by, right, by + 6 * k, 3 * k, 3 * k, fill)
                fill.color = accent(on)
                if (f > 0) c.drawRoundRect(bl, by, bl + 66 * k * f, by + 6 * k, 3 * k, 3 * k, fill)
                mx = bl - 18 * k
            }
            val my = r.centerY()
            if (playing != null && playing.id == channel.id) {
                view.drawPlayMark(c, mx - 10 * k, my, 10 * k, ink)
                mx -= 32 * k
            }
            if (Xtream.isFavorite(lineup, channel.id)) {
                view.drawHeart(c, mx - 10 * k, my, 18 * k, accent(on))
                mx -= 32 * k
            }
            if (channel.archive > 0 && channel.id > 0) {
                view.drawReplay(c, mx - 10 * k, my, 10 * k, sub)
                mx -= 32 * k
            }
            val two = second != null && !second.isEmpty()
            val nameY = if (two) r.centerY() - 5 * k else r.centerY() + Ui.halfCap(c3Name)
            var nameX = x
            if (mark == LiveOptions.MARK_BOTH && !num.isEmpty()) {     // on the name's line
                c.drawText(num, x, nameY, c3Num)
                nameX += c3Num.measureText(num) + 12 * k
            }
            view.textTagBadge(c, view.nameOf(channel), view.tagOf(channel), view.badgeOf(channel), nameX, nameY, c3Name, mx - nameX, i == ch)
            if (two && i == ch) listMarquee.draw(c, second!!, x, r.centerY() + 24 * k, mx - x, c3Sub, k)
            else if (two) c.drawText(view.ellipsize(second, c3Sub, mx - x), x, r.centerY() + 24 * k, c3Sub)
        }
    }

    private var c3ShadeBg = 0

    /** Over the video at the right: the channel playing, its show, and what OK does on the channel in focus. */
    private fun drawPlayingGlassio3(c: Canvas, list: List<Xtream.Channel>) {
        val left = C3_PANEL * k
        val shadeTop = h - 390 * k
        if (c3Shade == null || c3ShadeBg != LiveTheme.bg) {
            c3ShadeBg = LiveTheme.bg
            c3Shade = LinearGradient(0f, shadeTop, 0f, h.toFloat(), c3ShadeBg and 0x00FFFFFF, (c3ShadeBg and 0x00FFFFFF) or 0xEB000000.toInt(), Shader.TileMode.CLAMP)
        }
        fill.shader = c3Shade
        c.drawRect(left, shadeTop, w.toFloat(), h.toFloat(), fill)
        fill.shader = null
        val playing = live.playing()
        val x = left + 60 * k
        val room = w - x - 60 * k
        // Up from the bottom: the hint, the title, the channel.
        var y = h - 54 * k
        if (column == 1 && ch < list.size && list !== view.recordings.channels && list !== search.channels) {
            val focused = list[ch]
            val hold = Ui.tr("  ·  Segure OK para o menu", "  ·  Hold OK for its menu")
            val hint: String
            if (playing != null && focused.id == playing.id) {
                hint = Ui.tr("OK volta para ele", "OK goes back to it") + hold
            } else {
                val p = view.onNow(focused, System.currentTimeMillis())
                val where = view.numberAndName(focused, " ")
                hint = if (p == null || p.title.isEmpty()) Ui.tr("OK muda para ", "OK switches to ") + where + hold
                else Ui.tr("OK muda para ", "OK switches to ") + p.title + Ui.tr(" em ", " on ") + where + hold
            }
            Marquee.line(c, hint, x, y, room, c3Hint, k, true)
            y -= 48 * k
        }
        if (playing == null) return
        val show = view.playingShow()
        val title = if (show == null || show.title.isEmpty()) view.nameWithCountry(playing) else show.title
        Marquee.line(c, title, x, y, room, c3Title, k, true)
        y -= 66 * k
        val pill = Ui.tr("TOCANDO", "PLAYING")
        val pw = c3Pill.measureText(pill) + 21 * k
        val ph = 30 * k
        r.set(x, y - ph + 7 * k, x + pw, y + 7 * k)
        fill.color = LiveTheme.accent
        c.drawRoundRect(r, 7.5f * k, 7.5f * k, fill)
        c.drawText(pill, x + 10.5f * k, r.centerY() + Ui.halfCap(c3Pill), c3Pill)
        val where = (if (playing.num > 0) playing.num.toString() + " " else "") + view.nameOf(playing)
        view.textAndTag(c, where, view.tagOf(playing), r.right + 15 * k, r.centerY() + Ui.halfCap(c3Playing), c3Playing, room - pw - 15 * k)
    }

    var ringPaint: Paint? = null
    var listShade: Shader? = null
    private val listShadeAt = android.graphics.Matrix()

    /**
     * The channels' panel at `cx`: the dark slab with its header band and a fine edge; Apple TV's and Disney+'s a
     * floating card of glass with a light edge; Sky's, Sling's, Plex's and Pluto TV's a solid band with a line of the
     * focus color at its edge; Netflix's, Max's and Hulu's the design's dark from the left, fading out past the list.
     */
    private fun drawListPanel(c: Canvas, cx: Float) {
        fill.shader = null
        when (LiveTheme.listPanel()) {
            LiveTheme.LIST_GLASS -> {
                r.set(cx + 6 * k, 16 * k, cx + (CH_W - 6) * k, h - 16 * k)
                val rr = LiveTheme.panelRound(36 * k)
                fill.color = (LiveTheme.bg and 0x00FFFFFF) or 0xE0000000.toInt()
                c.drawRoundRect(r, rr, rr, fill)
                fill.color = LiveTheme.surface
                c.drawRoundRect(r, rr, rr, fill)
                if (view.guideCells.rimPaint == null) {
                    view.guideCells.rimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    view.guideCells.rimPaint!!.style = Paint.Style.STROKE
                }
                view.guideCells.rimPaint!!.strokeWidth = 1.5f * k
                view.guideCells.rimPaint!!.color = if (LiveTheme.rim != 0) LiveTheme.rim else 0x2EFFFFFF
                c.drawRoundRect(r, rr, rr, view.guideCells.rimPaint!!)
            }
            LiveTheme.LIST_BAND -> {
                fill.color = (LiveTheme.bg and 0x00FFFFFF) or 0xF5000000.toInt()
                c.drawRect(cx, 0f, cx + CH_W * k, h.toFloat(), fill)
                fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xE6000000.toInt()
                c.drawRect(cx, 0f, cx + CH_W * k, C_TOP * k, fill)
                fill.color = LiveTheme.tile
                c.drawRect(cx + CH_W * k - 4 * k, 0f, cx + CH_W * k, h.toFloat(), fill)
            }
            LiveTheme.LIST_SHADE -> {
                val wide = CH_W * 1.35f * k
                if (listShade == null) {
                    val base = LiveTheme.bg and 0x00FFFFFF
                    listShade = LinearGradient(0f, 0f, wide, 0f, intArrayOf(base or 0xF2000000.toInt(), base or 0xE6000000.toInt(), base),
                        floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
                }
                listShadeAt.setTranslate(cx, 0f)
                listShade!!.setLocalMatrix(listShadeAt)
                fill.shader = listShade
                c.drawRect(cx, 0f, cx + wide, h.toFloat(), fill)
                fill.shader = null
            }
            else -> {
                fill.color = (LiveTheme.bg and 0x00FFFFFF) or 0xDE000000.toInt()
                c.drawRect(cx, 0f, cx + CH_W * k, h.toFloat(), fill)
                fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xB3000000.toInt()
                c.drawRect(cx, 0f, cx + CH_W * k, C_TOP * k, fill)
                fill.color = 0x14FFFFFF
                c.drawRect(cx + CH_W * k - 1.5f * k, 0f, cx + CH_W * k, h.toFloat(), fill)
            }
        }
    }

    fun makeListPaints() {
        lName = Ui.text(Ui.medium, 30 * k, LiveTheme.pg(WHITE))
        lShow = Ui.text(Ui.regular, 27 * k, LiveTheme.text)
        lHead = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(WHITE))
        lSmall = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(DIM))
        lNum = Ui.numbers(Ui.medium, 24 * k, LiveTheme.pg(0x80FFFFFF.toInt()))
        lGroup = Ui.text(Ui.medium, 32 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        lTime = Ui.numbers(Ui.regular, 27 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
        lTitle = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        lCardTitle = TextPaint(Ui.text(Ui.semibold, 38 * k, LiveTheme.pg(WHITE)))
        lCardAbout = TextPaint(Ui.text(Ui.regular, 26 * k, LiveTheme.pg(0xB3FFFFFF.toInt())))
        lCardEpisode = Ui.text(Ui.medium, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        cardAbout = null
        cardTitle = null
        cardAboutText = ""
        cardTitleText = ""
    }

    /** The categories, each with how many channels; the theme's tile on the focused one. */
    private fun drawCategories(c: Canvas, gx: Float) {
        val n = lineup!!.categories.size
        val rows = catRows()
        val top = lCatTop.value
        val first = Math.max(0, Math.floor(top.toDouble()).toInt())
        val last = Math.min(n, first + rows + 2)
        // The focus (or, with the channels in front, the chosen category's soft tile).
        catRow(gx, lCat.value, top, view.focusRect)
        if (column == 0) {
            view.drawFocus(c, view.focusRect, 14 * k * LiveTheme.round, 1f)
        } else {
            fill.color = LiveTheme.surface
            c.drawRoundRect(view.focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
        }
        val ring = LiveTheme.ringFocus()
        for (i in first until last) {
            catRow(gx, i.toFloat(), top, r)
            val onTile = column == 0 && i == cat && !ring
            lGroup.color = if (onTile) LiveTheme.ink else LiveTheme.pg(0xE6FFFFFF.toInt())
            lNum.color = if (onTile) Ui.alpha(LiveTheme.ink, 0.6f) else LiveTheme.pg(0x80FFFFFF.toInt())
            val base = r.centerY() + Ui.halfCap(lGroup)
            val cg = lineup!!.categories[i]
            val size = if (cg === search && query.jtrim().isEmpty()) "" else cg.channels.size.toString()
            c.drawText(size, r.right - 24 * k - lNum.measureText(size), r.centerY() + Ui.halfCap(lNum), lNum)
            var tx = r.left + 28 * k
            if (cg === search) {
                drawMagnifier(c, tx + 12 * k, r.centerY(), 13 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
                tx += 40 * k
            }
            view.textAndTag(c, view.nameOfCategory(cg.name), view.tagOfCategory(cg.name), tx, base, lGroup, r.right - 24 * k - tx - 20 * k - lNum.measureText(size), onTile)
        }
        lGroup.color = LiveTheme.pg(0xE6FFFFFF.toInt())
        lNum.color = LiveTheme.pg(0x80FFFFFF.toInt())
    }

    /**
     * The channels: logo, number and name, what's on now (red) and a thin bar of how far it is; at the right ▶ on the
     * one playing, the catch-up mark, the heart of a favorite. The red tile on the focused one (with the channels in
     * front; `col` fades it).
     */
    private fun drawChannels(c: Canvas, list: List<Xtream.Channel>, cx: Float, col: Float) {
        val rows = chRows()
        val top = lChTop.value
        val first = Math.max(0, Math.floor(top.toDouble()).toInt())
        val last = Math.min(list.size, first + rows + 2)
        val ring = LiveTheme.ringFocus()
        if (!list.isEmpty()) {
            chRow(cx, lCh.value, top, view.focusRect)
            if (column == 2) {
                fill.shader = null
                fill.color = Ui.alpha(LiveTheme.pg(0x33FFFFFF), col)
                c.drawRoundRect(view.focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
            } else {
                view.drawFocus(c, view.focusRect, 14 * k * LiveTheme.round, col)
            }
        }
        val playing = live.playing()
        val now = System.currentTimeMillis()
        for (i in first until last) {
            val channel = list[i]
            chRow(cx, i.toFloat(), top, r)
            val onTile = if (column != 2 && i == ch && !ring) col else 0f     // on a ring, the text stays as it is
            lName!!.color = LiveTheme.onTile(LiveTheme.pg(WHITE), onTile)
            lNum.color = LiveTheme.onTile(LiveTheme.pg(0x80FFFFFF.toInt()), onTile)
            lShow.color = LiveTheme.onTile(LiveTheme.text, onTile)
            val rs = C_STEP / 126f
            val half = Math.min(34f, 34 * rs)
            view.dst.set(r.left + 20 * k, r.centerY() - half * k, r.left + (20 + half * 104 / 34) * k, r.centerY() + half * k)
            view.drawLogoBare(c, channel, view.dst, 1f, onTile > 0.5f && LiveTheme.plateOnFocus(), false)     // its badge: after the country
            val x = r.left + (42 + half * 104 / 34) * k
            val right = r.right - 22 * k
            // The marks at the top right: playing, catch-up, favorite.
            var mx = right - 14 * k
            val my = r.top + 36 * rs * k
            if (playing != null && playing.id == channel.id) {
                view.drawPlayMark(c, mx, my, 13 * k, LiveTheme.onTile(LiveTheme.text, onTile))
                mx -= 40 * k
            }
            if (channel.archive > 0 && channel.id > 0) {
                view.drawReplay(c, mx, my, 13 * k, LiveTheme.pg(0xCCFFFFFF.toInt()))
                mx -= 40 * k
            }
            if (Xtream.isFavorite(lineup, channel.id)) {
                view.drawHeart(c, mx, my, 22 * k, LiveTheme.accent)
                mx -= 40 * k
            }
            // Second line: what's on now (or what search found, or the recording's show).
            val second: String?
            var f = -1f
            if (list === search.channels && found[channel.id] != null) {
                second = found[channel.id]
            } else if (list === view.recordings.channels) {
                second = view.recNote[channel.id]
            } else {
                val p = view.onNow(channel, now)
                second = if (p == null) "" else p.title
                if (p != null) f = Ui.clamp((now - p.start) / (p.end - p.start).toFloat())
            }
            val two = second != null && !second.isEmpty()
            val num = if (channel.num > 0) channel.num.toString() + "  " else ""
            val nameY = if (two) r.top + 46 * rs * k else r.centerY() + Ui.halfCap(lName!!)     // alone: in the middle
            c.drawText(num, x, nameY, lNum)
            val nx = x + lNum.measureText(num)
            view.textTagBadge(c, view.nameOf(channel), view.tagOf(channel), view.badgeOf(channel), nx, nameY, lName!!, mx + 14 * k - nx - 10 * k, i == ch)
            if (two && i == ch) listMarquee.draw(c, second!!, x, r.top + 86 * rs * k, right - x, lShow, k)
            else if (two) c.drawText(view.ellipsize(second, lShow, right - x), x, r.top + 86 * rs * k, lShow)
            if (f >= 0) {
                val by = r.top + 104 * rs * k
                fill.color = LiveTheme.pg(0x33FFFFFF)
                c.drawRect(x, by, right, by + 4 * k, fill)
                fill.color = if (LiveTheme.cinema()) LiveTheme.accent else LiveTheme.pg(0xB3FFFFFF.toInt())
                c.drawRect(x, by, x + (right - x) * f, by + 4 * k, fill)
            }
        }
    }

    /**
     * Beside the channels: the focused channel's header (logo, name, its category) and its schedule (time and title,
     * the show on now in red, a heading where a day starts); further right, the show on now's details in a card.
     */
    private fun drawSchedule(c: Canvas, channel: Xtream.Channel, x0: Float) {
        val sw = SC_W * k
        fill.shader = null
        fill.color = (LiveTheme.pane and 0x00FFFFFF) or 0xEB000000.toInt()
        c.drawRect(x0, 0f, x0 + sw, h.toFloat(), fill)
        box.set(x0 + 24 * k, 30 * k, x0 + 124 * k, 94 * k)
        view.drawLogoBare(c, channel, box, 1f, false, false)
        val tx = box.right + 22 * k
        view.textTagBadge(c, view.nameOf(channel), view.tagOf(channel), view.badgeOf(channel), tx, 56 * k, lHead, x0 + sw - 24 * k - tx)
        val where = if (channel.category == null) "" else view.nameOfCategory(view.categoryName(channel.category!!))
        Marquee.line(c, where, tx, 92 * k, x0 + sw - 24 * k - tx, lSmall, k, true)
        if (channel.id <= 0) return
        val now = System.currentTimeMillis()
        val list = guideShows.programs(channel)
        var y = 170 * k
        val step = 72 * k
        if (list == null || list.isEmpty()) {
            c.drawText(if (list == null) Ui.tr("Carregando o guia…", "Loading the guide…") else Ui.tr("Sem guia para este canal", "No guide for this channel"),
                x0 + 28 * k, y, lSmall)
            return
        }
        val nowAt = programAt(list, now)
        val inside = column == 2
        val focused = if (inside) Math.max(0, Math.min(list.size - 1, sIdx)) else nowAt
        val from = Math.max(0, (if (focused < 0) 0 else focused) - 3)
        val cal = listCal
        val today = dayOf(cal, now)
        var lastDay = if (from > 0) dayOf(cal, list[from - 1].start) else today
        val timeW = lTime.measureText("00:00 PM") + 24 * k
        val shown = if (focused >= 0) list[focused] else null
        var i = from
        while (i < list.size && y < h - 20 * k) {
            val p = list[i]
            val day = dayOf(cal, p.start)
            if (day != lastDay) {       // a day starts: its name
                lastDay = day
                val name = if (day == today) Ui.tr("Hoje", "Today") else if (day == today + 1) Ui.tr("Amanhã", "Tomorrow")
                else if (day == today - 1) Ui.tr("Ontem", "Yesterday") else view.dayFormat.format(java.util.Date(p.start))
                c.drawText(name, x0 + 28 * k, y, lShow)
                y += step
                if (y >= h - 20 * k) break
            }
            val focusHere = inside && i == focused
            if (focusHere) {     // the focus, in the schedule
                r.set(x0 + 12 * k, y - 48 * k, x0 + sw - 12 * k, y + 22 * k)
                fill.color = LiveTheme.tile
                c.drawRoundRect(r, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
            }
            val on = i == nowAt
            lShow.color = if (focusHere) LiveTheme.ink else LiveTheme.text
            lTime.color = if (focusHere) LiveTheme.ink else LiveTheme.pg(0x99FFFFFF.toInt())
            lTitle.color = if (focusHere) LiveTheme.ink else LiveTheme.pg(0xE6FFFFFF.toInt())
            val tp = if (on) lShow else lTime
            val np = if (on) lShow else lTitle
            var end = x0 + sw - 24 * k
            if (p.end <= now && replayable(channel, p, now)) {      // over, in the catch-up: it plays
                view.drawReplay(c, end - 12 * k, y - 10 * k, 12 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
                end -= 40 * k
            }
            c.drawText(Ui.time(p.start), x0 + 28 * k, y, tp)
            Marquee.line(c, p.title, x0 + 28 * k + timeW, y, end - (x0 + 28 * k + timeW), np, k, focusHere)
            y += step
            i++
        }
        if (shown != null && !LiveTheme.cinema()) drawShowCard(c, shown, x0 + sw + 30 * k, now)
    }

    /** The show's card at the right, over the video: title, times with a small bar and the minutes left, synopsis. */
    private fun drawShowCard(c: Canvas, p: Xtream.Program, x: Float, now: Long) {
        val cw = (1872 * k) - x
        val pad = 32 * k
        val inner = Math.max(1f, cw - 2 * pad)
        if (cw < 200 * k) return
        if (p.title != cardTitleText || cardTitle == null || cardTitle!!.width != Math.round(inner)) {
            cardTitleText = p.title
            cardTitle = StaticLayout.Builder.obtain(p.title, 0, p.title.length, lCardTitle, Math.round(inner))
                .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        // The episode (its season and number on a chip, then its title) on its own line, the synopsis without it.
        val ep = LiveEpisode.of(context, p, true, Runnable { view.postInvalidate() })
        val epH = if (ep == null) 0f else 50 * k
        @Suppress("SENSELESS_COMPARISON")
        var about = if (p.about == null) "" else if (ep == null) p.about else LiveEpisode.aboutWithout(p.about, p.sub)
        about = LiveNames.about(context, p.title, about)!!
        if (about != cardAboutText || (cardAbout == null && !about.isEmpty()) || cardAbout != null && cardAbout!!.width != Math.round(inner)) {
            cardAboutText = about
            cardAbout = if (about.isEmpty()) null else StaticLayout.Builder.obtain(about, 0, about.length, lCardAbout, Math.round(inner))
                .setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.05f).build()
        }
        val art = view.artOf(p)
        val artH = if (art == null) 0f else Math.min(cw * 9 / 16, 300 * k)
        var top = 48 * k
        val hgt = artH + pad + cardTitle!!.height + 64 * k + epH + (if (cardAbout == null) 0f else cardAbout!!.height + 16 * k) + pad
        r.set(x, top, x + cw, top + hgt)
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xEB000000.toInt()
        c.drawRoundRect(r, 18 * k * LiveTheme.round, 18 * k * LiveTheme.round, fill)
        if (art != null) {      // the show's picture across the card's top, fading into it
            view.artRect.set(x, top, x + cw, top + artH)
            view.drawCropped(c, art, view.artRect, 18 * k)
            cardFade.shader = cardFadeShader(top + artH * 0.55f, top + artH)
            c.drawRect(x, top + artH * 0.55f, x + cw, top + artH, cardFade)
            top += artH
        }
        c.save()
        c.translate(x + pad, top + pad)
        cardTitle!!.draw(c)
        c.restore()
        val y = top + pad + cardTitle!!.height + 44 * k
        val times = Ui.time(p.start) + " – " + Ui.time(p.end)
        c.drawText(times, x + pad, y, lTime)
        val bx = x + pad + lTime.measureText(times) + 24 * k
        val bw = 90 * k
        if (p.start > now || p.end <= now) {     // not on now: its day instead of how far it is
            val d = dayOf(listCal, p.start) - dayOf(listCal, now)     // the TV's own days
            val `when` = if (p.end <= now) Ui.tr("Já passou", "Ended") else if (d == 0) Ui.tr("Hoje", "Today")
            else if (d == 1) Ui.tr("Amanhã", "Tomorrow") else view.dayFormat.format(java.util.Date(p.start))
            c.drawText(`when`, x + pad + lTime.measureText(times) + 28 * k, y, lTime)
            drawCardAbout(c, ep, x + pad, y, inner, epH)
            return
        }
        val f = Ui.clamp((now - p.start) / Math.max(1L, p.end - p.start).toFloat())
        fill.color = 0x40FFFFFF
        c.drawRoundRect(bx, y - 12 * k, bx + bw, y - 6 * k, 3 * k, 3 * k, fill)
        fill.color = WHITE
        c.drawRoundRect(bx, y - 12 * k, bx + bw * f, y - 6 * k, 3 * k, 3 * k, fill)
        c.drawText(LiveView.minutesLeft(Math.max(1L, Math.round((p.end - now) / 60_000.0)).toInt()), bx + bw + 24 * k, y, lTime)
        drawCardAbout(c, ep, x + pad, y, inner, epH)
    }

    /** The show card's episode line (when there's one) and its synopsis, under its times at `y`. */
    private fun drawCardAbout(c: Canvas, ep: LiveEpisode?, x: Float, y: Float, room: Float, epH: Float) {
        if (ep != null) LiveEpisode.draw(c, ep, x, y + 46 * k, lCardEpisode, room, k)
        if (cardAbout == null) return
        c.save()
        c.translate(x, y + 24 * k + epH)
        cardAbout!!.draw(c)
        c.restore()
    }
    private val cardFade = Paint()
    var cardFadeShader: Shader? = null
    private var cardFadeFrom = -1f
    private var cardFadeTo = -1f

    /** The card's fade from its picture into it (made again only when the card moves). */
    fun cardFadeShader(from: Float, to: Float): Shader {
        if (cardFadeShader == null || from != cardFadeFrom || to != cardFadeTo) {
            cardFadeFrom = from
            cardFadeTo = to
            cardFadeShader = LinearGradient(0f, from, 0f, to, LiveTheme.card and 0x00FFFFFF, LiveTheme.card, Shader.TileMode.CLAMP)
        }
        return cardFadeShader!!
    }

    /** The rect of category row `row` (a fraction while gliding), the column at `gx`, scrolled to `top`. */
    private fun catRow(gx: Float, row: Float, top: Float, out: RectF) {
        if (LiveTheme.cinema()) {
            val y3 = (C3_CAT_TOP + (row - top) * C3_CAT_STEP) * k
            out.set(30 * k, y3, (C3_CATS - 18) * k, y3 + 57 * k)
            return
        }
        val y = (GR_TOP + (row - top) * GR_STEP) * k
        out.set(gx + 24 * k, y, gx + (GR_W - 24) * k, y + (GR_STEP - 8) * k)
    }

    /** The rect of channel row `row`, the panel at `cx`, scrolled to `top`. */
    private fun chRow(cx: Float, row: Float, top: Float, out: RectF) {
        if (LiveTheme.cinema()) {
            val y3 = (C3_CH_TOP + (row - top) * C3_CH_STEP) * k
            out.set(cx + 30 * k, y3, cx + (C3_PANEL - C3_CATS - 42) * k, y3 + 93 * k)
            return
        }
        val y = (C_TOP + 10 + (row - top) * C_STEP) * k
        out.set(cx + 12 * k, y, cx + (CH_W - 12) * k, y + (C_STEP - 8) * k)
    }

    /** Sets the list's springs to the focus (snap: no movement). */
    fun aimList(snap: Boolean) {
        lCat.target = cat.toFloat()
        lCh.target = ch.toFloat()
        lCol.target = Math.min(1, column).toFloat()
        lCatTop.target = catTop.toFloat()
        lChTop.target = chTop.toFloat()
        if (snap) {
            lCat.snap(cat.toFloat())
            lCh.snap(ch.toFloat())
            lCol.snap(Math.min(1, column).toFloat())
            lCatTop.snap(catTop.toFloat())
            lChTop.snap(chTop.toFloat())
        }
    }

    /** History (the channels watched lately), in the list. */
    fun openHistory() {
        view.refreshHistory()
        openCategory(view.history)
    }

    /** The list on category `cg`, its channels in front. */
    private fun openCategory(cg: Xtream.Category) {
        openList()
        val at = lineup!!.categories.indexOf(cg)
        if (at < 0) return
        cat = at
        ch = 0
        chTop = 0
        column = if (channels().isEmpty()) 0 else 1
        keepVisible()
        aimList(true)
        announce()
    }

    /** Back in the list: from watching, back to the video; from the guide, the categories, then (twice) out. */
    fun listBack() {
        if (column == 2) {      // the schedule: back to the channels
            column = 1
            aimList(false)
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

    // MARK: - Search

    /** Search (the remote's Search key, the menu's Search): Glassio's Search page, on Live TV's results. */
    fun openSearch() {
        view.searchFor("")
    }

    /**
     * The channels whose names have every word typed (ignoring case and accents), the ones starting with it first;
     * or the channel with that number.
     */
    fun runSearch() {
        search.id = SEARCH
        val q = fold(query)
        search.name = if (q.isEmpty()) Ui.tr("Buscar", "Search") else Ui.tr("Buscar", "Search") + ": " + query.jtrim()
        search.channels.clear()
        if (lineup == null || q.isEmpty()) return
        val words = q.jsplit(" ")
        val rest: MutableList<Xtream.Channel> = ArrayList()
        for (channel in lineup!!.all()) {
            val name = channel.key
            var match = true
            for (word in words) if (!name.contains(word)) match = false
            if (!match && q != channel.num.toString()) continue
            if (name.startsWith(words[0])) search.channels.add(channel) else rest.add(channel)
            if (search.channels.size + rest.size >= 500) break
        }
        search.channels.addAll(rest)
        searchShows(words)
    }

    // Shows found by search (the full guide): what each channel's row says after its name.
    private val found: MutableMap<Int, String> = HashMap()
    private var searchGen = 0
    /** The full guide is being searched for shows (the list's header says so meanwhile). */
    private var searchingShows = false

    /**
     * Then the channels airing a show with that title (now or in the days ahead), after the ones found by name:
     * looked up in the full guide on a background thread, the newest search only.
     */
    private fun searchShows(words: Array<String>) {
        found.clear()
        val gen = ++searchGen
        val c = context
        searchingShows = false
        if (!LiveOptions.fullGuide(c) || query.jtrim().length < 3) return
        searchingShows = true
        val now = System.currentTimeMillis()
        val to = now + LiveOptions.daysAhead(c) * DAY
        guideShows.epgIo.execute {
            val shows = XmltvStore.find(c, words, now, to, 200)
            view.post(Runnable {
                if (gen != searchGen || lineup == null) return@Runnable
                searchingShows = false
                invalidate()
                val have: MutableSet<Int> = HashSet()
                for (ch in search.channels) have.add(ch.id)
                for (ch in lineup!!.all()) {
                    if (ch.epg == null || ch.epg!!.isEmpty() || have.contains(ch.id)) continue
                    val f = shows[ch.epg!!.lowercase(Locale.ROOT)] ?: continue
                    have.add(ch.id)
                    search.channels.add(ch)
                    found[ch.id] = f.title + "  ·  " + (if (f.start <= now) Ui.tr("agora", "now") else Ui.time(f.start))
                }
                invalidate()
            })
        }
    }

    /** A magnifying glass about `s` across, centered at (cx, cy): Search's mark. */
    private fun drawMagnifier(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        line.color = color
        line.strokeWidth = 0.22f * s
        c.drawCircle(cx - 0.12f * s, cy - 0.12f * s, 0.5f * s, line)
        c.drawLine(cx + 0.25f * s, cy + 0.25f * s, cx + 0.7f * s, cy + 0.7f * s, line)
    }

    fun listKey(code: Int) {
        val list = channels()
        if (column == 2) {
            scheduleKey(code, list)
            return
        }
        var jump = false     // went round the categories: no gliding through all of them
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_CHANNEL_UP) {
            if (column == 0) jump = moveCategory(-1) else ch = Math.max(0, ch - (if (code == KeyEvent.KEYCODE_CHANNEL_UP) chRows() else 1))
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            if (column == 0) jump = moveCategory(1)
            else ch = Math.min(Math.max(0, list.size - 1), ch + (if (code == KeyEvent.KEYCODE_CHANNEL_DOWN) chRows() else 1))
        } else if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            column = 0
        } else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (column == 0) {
                if (cat >= 0 && !list.isEmpty()) column = 1
            } else if (ch < list.size && list !== view.recordings.channels && list[ch].id > 0) {
                // Into the channel's schedule, on the show on now (TiviMate's).
                val progs = guideShows.programs(list[ch])
                if (progs != null && !progs.isEmpty()) {
                    val at = programAt(progs, System.currentTimeMillis())
                    sIdx = if (at >= 0) at else 0
                    column = 2
                }
            }
        } else if (ok(code)) {
            if (column == 0 && cat == SETTINGS_ROW) {
                view.openSettings()
                return
            } else if (column == 0 && lineup!!.categories[cat] === search) {
                openSearch()
            } else if (column == 0 && lineup!!.categories[cat] === view.recordings) {
                if (!list.isEmpty()) column = 1     // no guide for recordings: their list
            } else if (column == 1 && lineup!!.categories[cat] === view.recordings) {
                val r = if (ch < list.size) view.recById[list[ch].id] else null
                if (r != null) {
                    live.playRecording(r)
                    view.leave(WATCH)
                }
            } else if (column == 0) {
                if (!list.isEmpty()) column = 1     // a category: its channels
            } else if (ch < list.size) {
                view.playCat = cat
                live.play(list[ch])
                view.leave(WATCH)
            }
        }
        keepVisible()
        aimList(jump)
        announce()
    }

    /**
     * The focus in the channel's schedule: ↑ ↓ through its programs, ← back to the channels; OK on the show on now
     * watches it, on one that's over plays it from the catch-up, on one later offers a reminder or a recording.
     */
    private fun scheduleKey(code: Int, list: List<Xtream.Channel>) {
        val channel = if (ch < list.size) list[ch] else null
        val progs = if (channel == null) null else guideShows.programs(channel)
        if (progs == null || progs.isEmpty()) {
            column = 1
            aimList(false)
            return
        }
        val last = progs.size - 1
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> sIdx = Math.max(0, sIdx - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> sIdx = Math.min(last, sIdx + 1)
            KeyEvent.KEYCODE_CHANNEL_UP -> sIdx = Math.max(0, sIdx - 6)
            KeyEvent.KEYCODE_CHANNEL_DOWN -> sIdx = Math.min(last, sIdx + 6)
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                column = 1
                aimList(false)
            }
            else -> if (ok(code)) {
                val p = progs[Math.max(0, Math.min(last, sIdx))]
                val now = System.currentTimeMillis()
                if (p.start <= now && p.end > now) {
                    view.playCat = cat
                    live.play(channel!!)
                    view.leave(WATCH)
                } else if (p.end <= now) {
                    if (!replayable(channel!!, p, now)) {
                        notices.flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
                    } else {
                        view.playCat = cat
                        guideShows.resumes = LiveResume.positions(context)
                        view.guidePage.playPast(channel, p, Runnable { view.leave(WATCH) })
                    }
                } else {
                    showMenus.laterMenu(channel!!, p, Runnable {
                        view.playCat = cat
                        live.play(channel)
                        view.leave(WATCH)
                    })
                }
            }
        }
        val p = progs[Math.max(0, Math.min(last, sIdx))]
        LiveSpeech.say(view, Ui.time(p.start) + ", " + p.title)
    }

    /** One row up or down through the categories, round at the ends; true when it went round. */
    private fun moveCategory(dir: Int): Boolean {
        val n = lineup!!.categories.size
        val row = cat
        if (n == 0) return false
        val next = (row + dir + n) % n
        if (next == row) return false
        val round = Math.abs(next - row) > 1
        cat = next
        ch = 0
        chTop = 0
        lCh.snap(0f)       // another category's channels: they start at the top
        lChTop.snap(0f)
        return round
    }
    private val listMarquee = Marquee()

    /** OK on a channel in the list acts when let go (it plays); held, its menu: the favorite, out of History. */
    fun channelOk(e: KeyEvent, down: Boolean): Boolean {
        if (down) {
            if (e.repeatCount == 0) {
                view.okDown = true
                view.okHeld = false
            } else if (view.okDown && !view.okHeld) {
                view.okHeld = true
                showMenus.channelMenu()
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

    /** OK on a recording acts when let go (it plays); held, its menu: stop it (while recording), delete it. */
    fun recordingOk(e: KeyEvent, down: Boolean): Boolean {
        if (down) {
            if (e.repeatCount == 0) {
                view.okDown = true
                view.okHeld = false
            } else if (view.okDown && !view.okHeld) {
                view.okHeld = true
                showMenus.recordingMenu()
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

    // MARK: - Helpers

    fun channels(): List<Xtream.Channel> {
        if (lineup == null || cat < 0 || cat >= lineup!!.categories.size) return Collections.emptyList()
        return lineup!!.categories[cat].channels
    }

    private fun catRows(): Int {
        if (LiveTheme.cinema()) return ((1080 - C3_CAT_TOP) / C3_CAT_STEP).toInt()
        return ((1080 - GR_TOP) / GR_STEP).toInt()
    }

    private fun chRows(): Int {
        if (LiveTheme.cinema()) return ((1080 - C3_CH_TOP) / C3_CH_STEP).toInt()
        return ((1080 - C_TOP - 10) / C_STEP).toInt()
    }

    /** Scrolls each column so its focused row stays in view, a row in from the edges while there's more. */
    fun keepVisible() {
        catTop = scroll(cat, catTop, catRows(), if (lineup == null) 0 else lineup!!.categories.size)
        chTop = scroll(ch, chTop, chRows(), channels().size)
    }

    /** TalkBack reads the focused row. */
    fun announce() {
        if (lineup == null) return
        var text: String
        if (column == 0) {
            text = if (cat < 0 || cat >= lineup!!.categories.size) Ui.tr("Ajustes", "Settings")
            else lineup!!.categories[cat].name + ", " + lineup!!.categories[cat].channels.size + Ui.tr(" canais", " channels")
        } else {
            val list = channels()
            text = ""
            if (ch < list.size) {
                val c = list[ch]
                val on = view.onNow(c, System.currentTimeMillis())
                text = LiveSpeech.join(view.spoken(c), if (on == null) "" else Ui.tr("agora: ", "now: ") + on.title,
                    if (Xtream.isFavorite(lineup, c.id)) Ui.tr("favorito", "favorite") else "")
            }
        }
        if (!text.isEmpty()) LiveSpeech.say(view, text)
    }
}
