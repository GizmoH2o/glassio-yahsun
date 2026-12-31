package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import com.glasslauncher.tv.live.LiveGuideLayout.ART_H
import com.glasslauncher.tv.live.LiveGuideLayout.ART_X
import com.glasslauncher.tv.live.LiveGuideLayout.G_COL_R
import com.glasslauncher.tv.live.LiveGuideLayout.G_GRID_R
import com.glasslauncher.tv.live.LiveGuideLayout.G_GRID_X
import com.glasslauncher.tv.live.LiveGuideLayout.G_LOGO_X
import com.glasslauncher.tv.live.LiveGuideLayout.G_MINUTES
import com.glasslauncher.tv.live.LiveGuideLayout.G_ROW_H
import com.glasslauncher.tv.live.LiveGuideLayout.compact
import com.glasslauncher.tv.live.LiveGuideLayout.large
import com.glasslauncher.tv.live.LiveView.Companion.SOFT
import com.glasslauncher.tv.live.LiveView.Companion.WHITE
import com.glasslauncher.tv.live.LiveView.Companion.accent
import com.glasslauncher.tv.live.LiveView.Companion.replayable
import java.util.HashMap

/** The guide's rows, drawn: a channel, its shows' tiles, their tags, and the paints they take. */
internal class LiveGuideCells(view: LiveView) : LivePart(view) {
    companion object {
        private const val TAG_NEW = 0xFF2E9E5B.toInt()
        private const val TAG_REPEAT = 0xFF4E6B82.toInt()
        private const val TAG_FIRST = 0xFF9A6A00.toInt()

        /** NEW: Glassio 3's is the same red as on Home. */
        private fun newTag(): Int {
            return if (LiveTheme.cinema()) LiveTheme.live() else TAG_NEW
        }
    }

    var gTitle: Paint? = null
    lateinit var gClock: Paint
    lateinit var gMeta: Paint
    private lateinit var gCell: Paint
    private lateinit var gCellOn: Paint
    lateinit var gTimeText: Paint
    lateinit var gLeft: Paint
    lateinit var gName: Paint
    lateinit var gNameOn: Paint
    private lateinit var gBadge: Paint
    private lateinit var gRepeat: Paint
    private val badgeRect = RectF()
    private var pendingBadge = 0       // 1 NEW, 2 LIVE: drawn on the next tile (over it)
    private var pendingBadgeText = ""
    private var badgeNew = "NEW"
    private var badgeLive = "LIVE"
    /** A repeat's mark: the word's first letter, as printed listings have it. */
    private var repeatMark = "R"
    var guideTags = 0
    private val redraw = Runnable { view.postInvalidate() }
    lateinit var gAboutPaint: TextPaint

    /** The guide's look (Settings > Guide): read as its paints are made. */
    var softFocus = false
    var bigLogos = false
    private var greyRows = false
    var statusLine = false
    private lateinit var outline: Paint
    private lateinit var dashes: Paint
    private lateinit var gNameBig: Paint
    private val nameLines = java.util.HashMap<Int, Array<String>>()

    private fun readGuideLook() {
        val c = context
        val c3 = LiveTheme.cinema()
        softFocus = LiveTheme.part(LiveTheme.COLORS) == LiveTheme.CINEMA && LiveTheme.part(LiveTheme.FOCUS) == LiveTheme.CINEMA && LiveOptions.guideSoft(c) && !LiveTheme.highContrast
        bigLogos = c3 && !compact && LiveOptions.guideBigLogos(c) && LiveOptions.channelMark(c) != LiveOptions.MARK_NUMBER
        greyRows = LiveOptions.guideGrey(c)
        statusLine = LiveOptions.guideStatus(c)
        outline = Paint(Paint.ANTI_ALIAS_FLAG)
        outline.style = Paint.Style.STROKE
        outline.strokeWidth = 3 * k
        dashes = Paint(Paint.ANTI_ALIAS_FLAG)
        dashes.style = Paint.Style.STROKE
        dashes.strokeWidth = 2 * k
        dashes.color = 0x38FFFFFF
        dashes.pathEffect = android.graphics.DashPathEffect(floatArrayOf(10 * k, 8 * k), 0f)
        gNameBig = Ui.text(Ui.semibold, 18.5f * k, WHITE)
        nameLines.clear()
        view.guidePage.gStatus = null
    }

    private fun drawSoft(c: Canvas, r: RectF, rr: Float, a: Float) {
        fill.shader = null
        fill.color = Ui.alpha(SOFT, a)
        c.drawRoundRect(r, rr, rr, fill)
    }

    fun drawOutline(c: Canvas, r: RectF, rr: Float, a: Float) {
        outline.color = Ui.alpha(LiveTheme.edgeOn(), a)
        val `in` = 1.5f * k
        c.drawRoundRect(r.left + `in`, r.top + `in`, r.right - `in`, r.bottom - `in`, rr - `in`, rr - `in`, outline)
    }

    /** A channel's name on one line or two (`room` wide), kept. */
    private fun linesOf(channel: Xtream.Channel, room: Float): Array<String> {
        val name = view.nameOf(channel)
        var l = nameLines[channel.id]
        if (l != null && l[0] == name) return l
        var a = name
        var b = ""
        if (gNameBig.measureText(name) > room) {
            val n = gNameBig.breakText(name, true, room, null)
            val space = name.lastIndexOf(' ', n)
            val at = if (space > 0) space else n
            a = name.substring(0, at)
            b = view.ellipsize(name.substring(at).jtrim(), gNameBig, room)
        }
        l = arrayOf(name, a, b)
        if (nameLines.size > 600) nameLines.clear()
        nameLines[channel.id] = l
        return l
    }

    // Every channel of the list from one country: its tag on each says nothing.
    private var oneTagFor: List<Xtream.Channel>? = null
    private var oneTag = false

    fun sameTag(rows: List<Xtream.Channel>): Boolean {
        if (rows === oneTagFor) return oneTag
        oneTagFor = rows
        oneTag = rows.size > 1
        val t = if (rows.isEmpty()) "" else view.tagOf(rows[0])
        var i = 1
        while (oneTag && i < rows.size && i < 2000) {
            oneTag = t == view.tagOf(rows[i])
            i++
        }
        return oneTag
    }

    fun makeGuidePaints() {
        readGuideLook()
        if (LiveTheme.cinema()) {
            val s3 = if (compact) 0.92f else 1f
            // (Lettering has a smallest size: the large rows' is given whole.)
            fun of(size: Float, big: Float) = if (large) big * k else size * s3 * k
            gTitle = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(WHITE))
            gClock = Ui.text(Ui.semibold, 19.5f * k, LiveTheme.pg(WHITE))
            gMeta = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
            gAboutPaint = TextPaint(Ui.text(Ui.regular, 21 * k, LiveTheme.pg(0xFFB3B3B8.toInt())))
            view.guidePage.gEpisode = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
            gCell = Ui.text(Ui.medium, of(21f, 34f), LiveTheme.pg(WHITE))
            gCellOn = Ui.text(Ui.medium, of(21f, 34f), LiveTheme.ink)
            gTimeText = Ui.numbers(Ui.medium, 19.5f * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            gLeft = Ui.text(Ui.semibold, 18 * k, LiveTheme.liveText())
            gLeft.letterSpacing = 0.08f
            gName = Ui.text(Ui.semibold, of(21f, 29f), LiveTheme.pg(WHITE))
            gSub = Ui.text(Ui.regular, of(18f, 27f), LiveTheme.pg(0xFFB3B3B8.toInt()))
            gSubOn = Ui.text(Ui.regular, of(18f, 27f), LiveTheme.inkSoft())
            makeGuideRest()
            return
        }
        gTitle = Ui.text(Ui.displaySemibold, 46 * k, LiveTheme.pg(WHITE))
        gClock = Ui.numbers(Ui.medium, 24 * k, LiveTheme.text)
        gMeta = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        gAboutPaint = TextPaint(Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0x99FFFFFF.toInt())))
        view.guidePage.gEpisode = Ui.text(Ui.medium, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        val cs = if (compact) 0.88f else if (large) 1.34f else 1f     // compact rows: smaller lettering in the grid
        gCell = Ui.text(Ui.regular, 26 * cs * k, LiveTheme.pg(0xCCFFFFFF.toInt()))
        gCellOn = Ui.text(Ui.medium, 26 * cs * k, LiveTheme.ink)      // over the focus
        gTimeText = Ui.numbers(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        gLeft = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        gName = Ui.text(Ui.medium, 19 * cs * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        gSub = Ui.text(Ui.regular, 21 * cs * k, LiveTheme.pg(0x99FFFFFF.toInt()))
        gSubOn = Ui.text(Ui.regular, 21 * cs * k, Ui.alpha(LiveTheme.ink, 0.75f))
        makeGuideRest()
    }

    /** What's the same in every design's guide. */
    private fun makeGuideRest() {
        val cs = if (compact) 0.88f else if (large) 1.34f else 1f
        val top = LiveTheme.bgTop      // the picture fades into the page's own background
        view.guidePage.artFadeLeft = LinearGradient(ART_X * k, 0f, (ART_X + 420) * k, 0f, top, top and 0x00FFFFFF, Shader.TileMode.CLAMP)
        view.guidePage.artFadeDown = LinearGradient(0f, (ART_H - 150) * k, 0f, ART_H * k, top and 0x00FFFFFF, top, Shader.TileMode.CLAMP)
        view.guidePage.artFadeTop = LinearGradient(0f, 0f, 0f, 110 * k, (top and 0x00FFFFFF) or 0xCC000000.toInt(), top and 0x00FFFFFF, Shader.TileMode.CLAMP)
        gNameOn = Ui.text(Ui.medium, 19 * cs * k, LiveTheme.text)
        gBadge = Ui.text(Ui.semibold, 16 * cs * k, LiveTheme.pg(WHITE))
        gRepeat = Paint(gBadge)
        gRepeat.textSize = gBadge.textSize * 0.72f      // a badge's letters: under the smallest size words may have
        repeatMark = LiveTags.text(LiveTags.REPEAT_TAG)!!.take(1)
        guideTags = LiveOptions.guideTags(context)
        badgeNew = Ui.tr("NOVO", "NEW")
        badgeLive = Ui.tr("AO VIVO", "LIVE")
        view.guidePage.gAboutText = ""
        view.guidePage.gAbout = null
    }

    /** Glassio 3's channel: a dark card, the number and name on a line; under them its country and what's special about it. */
    fun drawGuideChannelGlassio3(c: Canvas, channel: Xtream.Channel, y: Float, onTile: Float, playing: Xtream.Channel?) {
        view.guidePage.cell.set(G_LOGO_X * k, y, G_COL_R * k, y + G_ROW_H * k)
        fill.shader = null
        val rr = LiveTheme.cellRound(k)
        fill.color = LiveTheme.cell(LiveTheme.cellPast)
        c.drawRoundRect(view.guidePage.cell, rr, rr, fill)
        if (onTile > 0.01f && softFocus) {
            drawSoft(c, view.guidePage.cell, rr, onTile)
            drawOutline(c, view.guidePage.cell, rr, onTile)
        } else if (onTile > 0.01f) {
            LiveFocus.plate(c, view.guidePage.cell, rr, k, onTile)
        }
        val on = onTile > 0.5f && !softFocus
        if (bigLogos) {
            drawChannelBig(c, channel, on, playing)
            return
        }
        val ink = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
        val sub = if (on) LiveTheme.inkSoft() else 0xFFB3B3B8.toInt()
        val tag = view.tagOf(channel)
        val badge = view.badgeOf(channel)!!
        val isPlaying = playing != null && playing.id == channel.id
        val fav = Xtream.isFavorite(lineup, channel.id)
        val second = !tag.isEmpty() || !badge.isEmpty() || isPlaying || fav || channel.archive > 0
        var x = view.guidePage.cell.left + 18 * k
        val right = view.guidePage.cell.right - 15 * k
        val cy = view.guidePage.cell.centerY()
        val base = if (second) cy - 3 * k else cy + Ui.halfCap(gName)
        val mark = LiveOptions.channelMark(context)
        if (mark != LiveOptions.MARK_NUMBER) {
            markBox.set(view.guidePage.cell.left + 12 * k, cy - 30 * k, view.guidePage.cell.left + 96 * k, cy + 30 * k)
            view.drawLogoBare(c, channel, markBox, 1f, on, false)      // its badge: after the country, under the name
            x = markBox.right + 12 * k
        }
        val num = if (channel.num > 0 && mark != LiveOptions.MARK_LOGO) channel.num.toString() else ""
        gSub.color = sub
        c.drawText(num, x, base, gSub)
        val nx = if (num.isEmpty()) x else x + gSub.measureText(num) + 12 * k
        gName.color = ink
        Marquee.line(c, view.nameOf(channel), nx, base, right - nx, gName, k, on)
        gSub.color = LiveTheme.pg(0xFFB3B3B8.toInt())
        if (!second) return
        val my = cy + (if (large) 29 else 21) * k
        var mx = x
        if (!tag.isEmpty()) {
            LiveCountry.label(gSub, view.tagPaint)
            mx = LiveCountry.drawTag(c, tag, x, my + 7 * k, gSub, view.tagPaint, k) + 12 * k
        }
        if (!badge.isEmpty()) mx = LiveBadge.drawInline(c, badge, mx, my + 7 * k, gSub, k) + 12 * k
        if (isPlaying) {
            view.drawPlayMark(c, mx + 8 * k, my, 9 * k, ink)
            mx += 28 * k
        }
        if (channel.archive > 0) {
            view.drawReplay(c, mx + 8 * k, my, 9 * k, sub)
            mx += 28 * k
        }
        if (fav) view.drawHeart(c, mx + 8 * k, my, 15 * k, accent(on))
    }

    val markBox = RectF()

    /** The channel with its logo large on an even plate, its name beside it (two lines), its number and the rest under. */
    private fun drawChannelBig(c: Canvas, channel: Xtream.Channel, on: Boolean, playing: Xtream.Channel?) {
        val cy = view.guidePage.cell.centerY()
        val half = Math.min(36 * k, view.guidePage.cell.height() / 2 - 5 * k)
        markBox.set(view.guidePage.cell.left + 8 * k, cy - half, view.guidePage.cell.left + 128 * k, cy + half)
        val b = view.logo(channel.logo)
        val pr = 11 * k * LiveTheme.rounding()
        fill.shader = null
        fill.color = if (b != null && LiveLogos.isDark(b)) 0xFFE8E8ED.toInt() else 0xFF28282D.toInt()
        c.drawRoundRect(markBox, pr, pr, fill)
        if (b != null) {
            val pad = 7 * k
            val s = Math.min((markBox.width() - 2 * pad) / b.width, (markBox.height() - 2 * pad) / b.height)
            val dw = b.width * s
            val dh = b.height * s
            view.logoRect.set(markBox.centerX() - dw / 2, cy - dh / 2, markBox.centerX() + dw / 2, cy + dh / 2)
            fill.color = LiveTheme.pg(0xFFFFFFFF.toInt())
            c.drawBitmap(b, null, view.logoRect, fill)
        } else {
            view.drawLogoBare(c, channel, markBox, 1f, false, false)      // another source's, else its letters
        }
        val ink = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
        val sub = if (on) LiveTheme.inkSoft() else LiveTheme.fg2()
        val x = markBox.right + 12 * k
        val room = view.guidePage.cell.right - 10 * k - x
        val l = linesOf(channel, room)
        val two = !l[2].isEmpty()
        gNameBig.color = ink
        val tag = if (oneTag) "" else view.tagOf(channel)
        val badge = view.badgeOf(channel)!!
        val numbered = channel.num > 0 && LiveOptions.channelMark(context) != LiveOptions.MARK_LOGO
        val under = numbered || !tag.isEmpty() || !badge.isEmpty() || channel.archive > 0 || Xtream.isFavorite(lineup, channel.id)
            || playing != null && playing.id == channel.id
        // (Two lines and the rest under them in larger text: the name a little smaller, or the row wouldn't hold it.)
        val size = gNameBig.textSize
        if (two && under) gNameBig.textSize = size * Ui.clamp((view.guidePage.cell.height() - 4 * k) / (size * 3.6f))
        val step = gNameBig.textSize * 1.2f
        val base = cy + Ui.halfCap(gNameBig) - ((if (two) 1 else 0) + (if (under) 1 else 0)) * step / 2
        c.drawText(l[1], x, base, gNameBig)
        if (two) c.drawText(l[2], x, base + step, gNameBig)
        gNameBig.textSize = size
        val my = base + (if (two) 2 else 1) * step + 3 * k
        var mx = x
        val end = view.guidePage.cell.right - 8 * k
        val mid = my - Ui.halfCap(gSub)
        val was = gSub.color
        gSub.color = sub
        if (numbered) {
            val num = channel.num.toString()
            c.drawText(num, mx, my, gSub)
            mx += gSub.measureText(num) + 10 * k
        }
        gSub.color = was
        if (!tag.isEmpty()) {
            LiveCountry.label(gSub, view.tagPaint)
            if (mx + LiveCountry.tagWidth(tag, gSub, view.tagPaint, k) < end) mx = LiveCountry.drawTag(c, tag, mx, my, gSub, view.tagPaint, k) + 8 * k
        }
        if (!badge.isEmpty() && mx + LiveBadge.width(badge, gSub, k) < end) mx = LiveBadge.drawInline(c, badge, mx, my, gSub, k) + 8 * k
        if (playing != null && playing.id == channel.id && mx + 20 * k < end) {
            view.drawPlayMark(c, mx + 8 * k, mid, 8 * k, ink)
            mx += 26 * k
        }
        if (channel.archive > 0 && mx + 20 * k < end) {
            view.drawReplay(c, mx + 8 * k, mid, 8 * k, sub)
            mx += 26 * k
        }
        if (Xtream.isFavorite(lineup, channel.id) && mx + 20 * k < end) view.drawHeart(c, mx + 8 * k, mid, 14 * k, accent(on))
    }

    /** Glassio 3's programme: its title, under it its times and what kind it is; a recording's dot and the bell at the title's end. */
    /** Where the line of the time now is (the Apple TV look draws it under the shows' names); outside the grid: none. */
    var nowLine = -1f

    private fun drawTileGlassio3(c: Canvas, title: String?, p: Xtream.Program?, ink: Boolean, color: Int, indent: Float, tag: Int, score: String?, rec: Boolean, bell: Boolean) {
        var ink = ink
        if (!ink) {
            fill.shader = null
            fill.color = LiveTheme.cell(color)
            c.drawRoundRect(view.guidePage.cell, LiveTheme.cellRound(k), LiveTheme.cellRound(k), fill)
            if (LiveTheme.part(LiveTheme.COLORS) != LiveTheme.CINEMA) LiveTheme.rim(c, view.guidePage.cell, LiveTheme.cellRound(k), (if (large) 3f else 1.5f) * k)
            // The time now, over the tile and under its name.
            if (nowLine > view.guidePage.cell.left && nowLine < view.guidePage.cell.right) {
                fill.color = LiveTheme.live()
                c.drawRect(nowLine - 1.25f * k, view.guidePage.cell.top, nowLine + 1.25f * k, view.guidePage.cell.bottom, fill)
            }
        }
        val x = view.guidePage.cell.left + 21 * k + indent
        val room = view.guidePage.cell.right - 15 * k - x
        if (room < 24 * k) return
        val over = ink       // over the focus (its long title moves), whose colours may be the plain ones
        if (softFocus) ink = false
        val tp = if (ink) gCellOn else gCell
        val sp = if (ink) gSubOn else gSub
        if (p == null) {
            c.drawText(view.ellipsize(title, tp, room), x, view.guidePage.cell.centerY() + Ui.halfCap(tp), tp)
            return
        }
        val repeat = score == null && tag == LiveTags.REPEAT_TAG
        // The Apple TV look: the episode under the name, not the times (the selected show's are in the header).
        val glass = LiveTheme.appleGlass()
        val beside = repeat && glass && p.sub.isEmpty()       // no line under the name: the mark goes after it
        val marks = (if (rec) 22 * k else 0f) + (if (bell) 28 * k else 0f) + (if (beside) repeatWidth() + 10 * k else 0f)
        val titleRoom = if (room - marks > 70 * k) room - marks else room
        val kind = if (repeat) null else score ?: LiveTags.text(tag)
        var times = if (glass) p.sub else Ui.time(p.start) + " – " + Ui.time(p.end)
        val alone = glass && kind == null && times.isEmpty()
        val base = if (alone) view.guidePage.cell.centerY() + Ui.halfCap(tp) else view.guidePage.cell.centerY() - (if (large) 7 else 5) * k * Ui.grown()
        val fits = tp.breakText(title!!, true, titleRoom, null)
        if (fits < Math.min(title.length, 3)) return
        val tw: Float
        val picked = over && view.guidePage.cell.contains(view.focusRect.centerX(), view.focusRect.centerY())
        if (picked && fits < title.length) {
            cellMarquee.draw(c, title, x, base, titleRoom, tp, k)
            tw = titleRoom
        } else {
            val shown = view.ellipsize(title, tp, titleRoom)
            c.drawText(shown, x, base, tp)
            tw = tp.measureText(shown)
        }
        if (titleRoom < room) {
            var tx = x + tw + 10 * k
            val mid = base - Ui.halfCap(tp)
            if (rec) {
                fill.shader = null
                fill.color = accent(ink)
                c.drawCircle(tx + 7 * k, mid, 7 * k, fill)
                tx += 22 * k
            }
            if (bell) {
                Symbols.draw(context, c, "bell", tx + 9 * k, mid, 19 * k, if (ink) LiveTheme.ink else LiveTheme.pg(0xCCFFFFFF.toInt()))
                tx += 28 * k
            }
            if (beside) drawRepeat(c, tx, mid, sp.color)
        }
        if (alone) return
        val line = view.guidePage.cell.centerY() + (if (large) 34 else 22) * k * Ui.grown()     // larger text: further apart, not into each other
        if (kind == null) {
            // A repeat's mark after them, never in their place: a tile too narrow for both goes without it.
            val rw = if (repeat && !beside && room > repeatWidth() + 90 * k) repeatWidth() + 10 * k else 0f
            Marquee.line(c, times, x, line, room - rw, sp, k, picked)
            if (rw > 0f) drawRepeat(c, x + Math.min(sp.measureText(times), room - rw) + 10 * k, line - Ui.halfCap(sp), sp.color)
            return
        }
        // Its badge after the times; on a narrow tile first, with the start beside it: it's what would be cut off.
        val bw = gBadge.measureText(kind) + 14 * k
        val tx = if (times.isEmpty()) -10 * k else sp.measureText(times)
        val mid = line - Ui.halfCap(sp)
        val fits2 = tx + 10 * k + bw <= room
        if (!fits2 && !glass) times = Ui.time(p.start)
        if (fits2) c.drawText(times, x, line, sp)
        val bx = if (fits2) x + tx + 10 * k else x
        if (bw <= room) {
            badgeRect.set(bx, mid - 12 * k, bx + bw, mid + 12 * k)
            fill.shader = null
            val quiet = tag != 1 && tag != 2 && tag != 4 && tag != LiveTags.PREMIERE_TAG && tag != LiveTags.FINALE_TAG      // a repeat, a match that's over: grey, on the focus's white too
            fill.color = if (tag == LiveTags.PREMIERE_TAG || tag == LiveTags.FINALE_TAG) TAG_FIRST else if (!quiet) accent(ink) else if (ink) 0x26000000 else LiveTheme.pg(0x59FFFFFF)
            c.drawRoundRect(badgeRect, 5 * k, 5 * k, fill)
            gBadge.color = if (tag == LiveTags.PREMIERE_TAG || tag == LiveTags.FINALE_TAG) LiveTheme.pg(WHITE) else if (quiet && ink) LiveTheme.ink else if (!quiet && ink && LiveTheme.redFocus()) LiveTheme.tileSolid() else if (!quiet) LiveTheme.liveInk() else LiveTheme.pg(WHITE)
            c.drawText(kind, bx + 7 * k, mid + Ui.halfCap(gBadge), gBadge)
            gBadge.color = LiveTheme.pg(WHITE)
        }
        if (!fits2 && room - bw - 10 * k >= 40 * k) Marquee.line(c, times, x + bw + 10 * k, line, room - bw - 10 * k, sp, k, picked)
    }

    /** A row whose guide is on its way: its half hours, with bars where the titles will be. */
    private fun drawGreyRow(c: Canvas, y: Float, ink: Boolean) {
        if (ink) return
        val rr = if (LiveTheme.cinema()) LiveTheme.cellRound(k) else tileRadius()
        val gridL = G_GRID_X * k
        val gridR = G_GRID_R * k
        val m0 = view.guidePage.gTimeOff.value
        val gap = (if (LiveTheme.cinema()) 9 else 4) * k
        fill.shader = null
        var m = Math.floor((m0 / 60).toDouble()).toFloat() * 60 - 60
        while (true) {
            m += 60
            if (!(m < m0 + G_MINUTES)) break
            val x1 = Math.max(gridL, view.guidePage.timeX(m))
            val x2 = Math.min(gridR, view.guidePage.timeX(m + 60)) - gap
            if (x2 - x1 < 40 * k) continue
            fill.color = LiveTheme.cell(LiveTheme.cellLater)
            c.drawRoundRect(x1, y, x2, y + G_ROW_H * k, rr, rr, fill)
            fill.color = LiveTheme.pg(0x17FFFFFF)
            val bx = x1 + 21 * k
            val cy = y + G_ROW_H / 2 * k
            val w2 = x2 - 21 * k - bx
            if (w2 < 30 * k) continue
            c.drawRoundRect(bx, cy - 19 * k, bx + w2 * 0.6f, cy - 5 * k, 7 * k, 7 * k, fill)
            c.drawRoundRect(bx, cy + 7 * k, bx + w2 * 0.32f, cy + 17 * k, 5 * k, 5 * k, fill)
        }
    }

    /** A channel without a guide: said once, dashed around. */
    private fun drawNoGuide(c: Canvas, ink: Boolean) {
        val rr = if (LiveTheme.cinema()) LiveTheme.cellRound(k) else tileRadius()
        val x = view.guidePage.cell.left + 21 * k
        val `in` = k
        val dark = ink && !softFocus
        if (!ink) c.drawRoundRect(view.guidePage.cell.left + `in`, view.guidePage.cell.top + `in`, view.guidePage.cell.right - `in`, view.guidePage.cell.bottom - `in`, rr, rr, dashes)
        val tp = if (dark) gCellOn else gCell
        val sp = if (dark) gSubOn else gSub
        val a = tp.alpha
        if (!ink) tp.alpha = Math.round(a * 0.65f)
        c.drawText(Ui.tr("Sem guia para este canal", "No guide for this channel"), x, view.guidePage.cell.centerY() - 5 * k, tp)
        tp.alpha = a
        c.drawText(Ui.tr("OK para assistir", "OK to watch"), x, view.guidePage.cell.centerY() + 22 * k, sp)
    }

    /** A row's programs: the tiles and their titles (`ink`: only the titles, dark, for under the focus). */
    fun drawRowCells(c: Canvas, channel: Xtream.Channel, y: Float, now: Long, ink: Boolean) {
        val gridL = G_GRID_X * k
        val gridR = G_GRID_R * k
        val y2 = y + G_ROW_H * k
        val list = guideShows.programs(channel)
        if (list == null || list.isEmpty()) {
            // Still loading, or no guide for this channel: one tile with its name.
            view.guidePage.cell.set(gridL, y, gridR - 4 * k, y2)
            if (greyRows) {
                if (list == null) drawGreyRow(c, y, ink)
                else drawNoGuide(c, ink)
                return
            }
            drawTile(c, if (list == null) "…" else channel.name, null, ink, LiveTheme.cellLater, 0f, 0, null, false, false)
            return
        }
        val m0 = view.guidePage.gTimeOff.value
        val m1 = m0 + G_MINUTES
        for (i in 0 until list.size) {
            val p = list[i]
            val a = view.guidePage.minutes(p.start)
            val b = view.guidePage.minutes(p.end)
            if (b <= m0 || a >= m1) continue
            val x1 = Math.max(gridL, view.guidePage.timeX(a))
            val x2 = Math.min(gridR, view.guidePage.timeX(b)) - (if (LiveTheme.cinema()) 9 else 4) * k
            if (x2 - x1 < 6 * k) continue
            view.guidePage.cell.set(x1, y, x2, y2)
            val text = if (p.title.isEmpty()) channel.name else p.title
            if (guideTags != 2) LiveFacts.want(context, p, redraw)
            var tag = LiveTags.tag(p, guideTags)
            val score = guideShows.scoreTag(p)     // a followed team's match: its score instead of the tag
            if (score != null) tag = if (score.startsWith("FT")) 5 else 4
            if (p.end > now) {
                val key = channel.id.toString() + ":" + p.start
                drawTile(c, text, p, ink, if (p.start <= now) LiveTheme.cellNow else LiveTheme.cellLater, 0f, tag, score,
                    guideShows.recorded.contains(key), guideShows.reminded.contains(key))
                continue
            }
            // Over: in the catch-up (it plays), as bright as later ones with the replay mark in the theme's color;
            // gone, darker.
            val replay = replayable(channel, p, now)
            val mark = replay && x2 - x1 > 70 * k
            drawTile(c, text, p, ink, if (replay) LiveTheme.cellLater else LiveTheme.cellPast, if (mark) 30 * k else 0f, if (tag == 1) 0 else tag, score, false, false)
            if (mark) view.drawReplay(c, view.guidePage.cell.left + 26 * k, if (LiveTheme.cinema()) view.guidePage.cell.centerY() - 12 * k else if (!p.sub.isEmpty()) view.guidePage.cell.centerY() - 14 * k else view.guidePage.cell.centerY(), 12 * k,
                if (ink) LiveTheme.ink else LiveTheme.text)
        }
    }

    /**
     * The program's badge (LIVE, else NEW: YouTube TV's), its left edge at x and centered on y; how much room it
     * takes. It's drawn with the tile (drawCell, right after the tile itself), so it shows over the focus too.
     */
    fun drawBadge(c: Canvas, p: Xtream.Program, x: Float, y: Float, ink: Boolean): Float {
        val tag = LiveTags.tag(p, guideTags)
        val s = LiveTags.text(tag)
        val tw = gBadge.measureText(s!!)
        val bw = tw + 20 * k
        val bh = 30 * k
        badgeRect.set(x, y - bh / 2, x + bw, y + bh / 2)
        pendingBadge = if (tag == LiveTags.LIVE_TAG) 2 else if (tag == LiveTags.NEW_TAG) 1 else 3
        pendingBadgeText = s
        return bw + 12 * k
    }

    fun drawPendingBadge(c: Canvas) {
        if (pendingBadge == 0) return
        fill.shader = null
        fill.color = if (pendingBadge == 2) LiveTheme.live() else if (pendingBadge == 3) TAG_FIRST else newTag()
        c.drawRoundRect(badgeRect, 6 * k, 6 * k, fill)
        c.drawText(pendingBadgeText, badgeRect.left + 10 * k, badgeRect.centerY() + Ui.halfCap(gBadge), gBadge)
        pendingBadge = 0
    }

    /**
     * One program tile, TiviMate's way: the title, its tag after it (`tag` 1 LIVE, 2 NEW, 3 REPEAT), the recording's
     * dot and the reminder's bell, and the episode (`sub`) small under it; without one, the title alone, centered.
     * `ink`: only the text, dark, for under the focus. `indent`: room kept at the start (catch-up's arrow).
     */
    private fun drawTile(c: Canvas, title: String?, p: Xtream.Program?, ink: Boolean, color: Int, indent: Float, tag: Int, score: String?,
                         rec: Boolean, bell: Boolean) {
        if (LiveTheme.cinema()) {
            drawTileGlassio3(c, title, p, ink, color, indent, tag, score, rec, bell)
            return
        }
        if (!ink) {
            fill.shader = null
            fill.color = LiveTheme.cell(color)
            c.drawRoundRect(view.guidePage.cell, tileRadius(), tileRadius(), fill)
            if (LiveTheme.rim != 0) {       // glass: a light edge
                if (rimPaint == null) {
                    rimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    rimPaint!!.style = Paint.Style.STROKE
                }
                rimPaint!!.strokeWidth = 1.5f * k
                LiveTheme.drawRim(c, view.guidePage.cell, 5 * k * LiveTheme.round, rimPaint!!)
            }
        }
        val x = view.guidePage.cell.left + 16 * k + indent
        val room = view.guidePage.cell.right - 12 * k - x
        if (room < 24 * k) return
        val tp = if (ink) gCellOn else gCell
        val rs = view.guidePage.cell.height() / (80 * k)       // the row's size against the comfortable one
        val sub = if (p == null) "" else p.sub
        val two = !sub.isEmpty() && view.guidePage.cell.height() >= 56 * k
        val base = if (two) view.guidePage.cell.centerY() - 5 * k * rs else view.guidePage.cell.centerY() + Ui.halfCap(tp)
        // The tags' room: kept only when the title still has a fair share.
        val repeat = score == null && tag == LiveTags.REPEAT_TAG
        val tagText = if (repeat) repeatMark else score ?: LiveTags.text(tag)
        val tagW = if (tagText == null) 0f else if (repeat) repeatWidth() else gBadge.measureText(tagText) + 14 * k
        var tagsW = (if (tagText == null) 0f else tagW + 10 * k) + (if (rec) 22 * k else 0f) + (if (bell) 28 * k else 0f)
        if (room - tagsW < 70 * k) tagsW = 0f
        val titleRoom = room - tagsW
        val fits = tp.breakText(title!!, true, titleRoom, null)
        if (fits < Math.min(title.length, 3)) return     // too narrow for a name: blank, not a lone "…"
        val tw: Float
        val picked = ink && view.guidePage.cell.contains(view.focusRect.centerX(), view.focusRect.centerY())
        if (picked && fits < title.length) {
            cellMarquee.draw(c, title, x, base, titleRoom, tp, k)
            tw = titleRoom
        } else {
            val shown = view.ellipsize(title, tp, titleRoom)
            c.drawText(shown, x, base, tp)
            tw = tp.measureText(shown)
        }
        if (tagsW > 0) {
            var tx = x + tw + 10 * k
            val mid = base - Ui.halfCap(tp)
            if (repeat) {
                drawRepeat(c, tx, mid, if (ink) gSubOn.color else gSub.color)
                tx += tagW + 10 * k
            } else if (tagText != null) {
                badgeRect.set(tx, mid - 12 * k * Math.min(1f, rs + 0.1f), tx + tagW, mid + 12 * k * Math.min(1f, rs + 0.1f))
                fill.shader = null
                fill.color = if (tag == 1 || tag == 4) LiveTheme.live() else if (tag == 2) newTag() else if (tag >= LiveTags.PREMIERE_TAG) TAG_FIRST else if (LiveTheme.cinema()) LiveTheme.pg(0x59FFFFFF) else TAG_REPEAT
                c.drawRoundRect(badgeRect, 5 * k, 5 * k, fill)
                c.drawText(tagText, tx + 7 * k, mid + Ui.halfCap(gBadge), gBadge)
                tx += tagW + 10 * k
            }
            if (rec) {
                fill.shader = null
                fill.color = LiveTheme.REC
                c.drawCircle(tx + 7 * k, mid, 7 * k, fill)
                tx += 22 * k
            }
            if (bell) Symbols.draw(context, c, "bell", tx + 9 * k, mid, 19 * k, if (ink) LiveTheme.ink else LiveTheme.pg(0xCCFFFFFF.toInt()))
        }
        if (two) {      // the episode: its season and number on a small chip, then its title
            val sp = if (ink) gSubOn else gSub
            val ep = LiveEpisode.of(context, p, false, null)      // TMDB's numbers only when known
            val sx = view.guidePage.cell.left + 16 * k
            val sy = view.guidePage.cell.centerY() + 25 * k * rs
            if (ep != null) LiveEpisode.draw(c, ep, sx, sy, sp, room + indent, k, picked)
            else Marquee.line(c, sub, sx, sy, room + indent, sp, k, picked)
        }
    }

    private fun repeatWidth(): Float = gRepeat.measureText(repeatMark) + gRepeat.textSize * 0.9f

    /** A repeat's quiet mark at `x`, `mid` its middle: its letter in a thin outline, smaller and softer than the words by it. */
    private fun drawRepeat(c: Canvas, x: Float, mid: Float, ink: Int) {
        val hh = gRepeat.textSize * 0.72f
        gRepeat.color = Ui.alpha(ink, 0.8f)
        badgeRect.set(x, mid - hh, x + repeatWidth(), mid + hh)
        LiveBadge.outline(c, badgeRect, gRepeat.color, k)
        c.drawText(repeatMark, badgeRect.centerX() - gRepeat.measureText(repeatMark) / 2, mid + Ui.halfCap(gRepeat), gRepeat)
    }

    /** A program tile's corners. */
    private fun tileRadius(): Float {
        return if (LiveTheme.cinema()) 12 * k else 5 * k * LiveTheme.round
    }
    lateinit var gSub: Paint
    private lateinit var gSubOn: Paint

    var rimPaint: Paint? = null
    private val cellMarquee = Marquee()
    val guideMarquee = Marquee()
}
