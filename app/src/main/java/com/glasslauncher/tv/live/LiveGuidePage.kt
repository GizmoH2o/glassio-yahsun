package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextUtils
import android.view.KeyEvent
import com.glasslauncher.tv.live.LiveGuideLayout.ART_H
import com.glasslauncher.tv.live.LiveGuideLayout.ART_X
import com.glasslauncher.tv.live.LiveGuideLayout.CHIP_Y
import com.glasslauncher.tv.live.LiveGuideLayout.G_ABOUT_LINES
import com.glasslauncher.tv.live.LiveGuideLayout.G_ART
import com.glasslauncher.tv.live.LiveGuideLayout.G_COL_R
import com.glasslauncher.tv.live.LiveGuideLayout.G_GRID_R
import com.glasslauncher.tv.live.LiveGuideLayout.G_GRID_X
import com.glasslauncher.tv.live.LiveGuideLayout.G_INFO_R
import com.glasslauncher.tv.live.LiveGuideLayout.G_INFO_X
import com.glasslauncher.tv.live.LiveGuideLayout.G_LOGO_X
import com.glasslauncher.tv.live.LiveGuideLayout.G_MARKS_W
import com.glasslauncher.tv.live.LiveGuideLayout.G_MINUTES
import com.glasslauncher.tv.live.LiveGuideLayout.G_ROWS
import com.glasslauncher.tv.live.LiveGuideLayout.G_ROW_H
import com.glasslauncher.tv.live.LiveGuideLayout.G_ROW_STEP
import com.glasslauncher.tv.live.LiveGuideLayout.G_TIMES_BASE
import com.glasslauncher.tv.live.LiveGuideLayout.G_TOP
import com.glasslauncher.tv.live.LiveGuideLayout.P_H
import com.glasslauncher.tv.live.LiveGuideLayout.P_W
import com.glasslauncher.tv.live.LiveGuideLayout.P_X
import com.glasslauncher.tv.live.LiveGuideLayout.P_Y
import com.glasslauncher.tv.live.LiveGuideLayout.compact
import com.glasslauncher.tv.live.LiveGuideLayout.videoRight
import com.glasslauncher.tv.live.LiveView.Companion.DAY
import com.glasslauncher.tv.live.LiveView.Companion.F_ALL
import com.glasslauncher.tv.live.LiveView.Companion.GP_W
import com.glasslauncher.tv.live.LiveView.Companion.GUIDE
import com.glasslauncher.tv.live.LiveView.Companion.HOUR
import com.glasslauncher.tv.live.LiveView.Companion.SOFT
import com.glasslauncher.tv.live.LiveView.Companion.WATCH
import com.glasslauncher.tv.live.LiveView.Companion.WHITE
import com.glasslauncher.tv.live.LiveView.Companion.catchupFrom
import com.glasslauncher.tv.live.LiveView.Companion.clock
import com.glasslauncher.tv.live.LiveView.Companion.minutesLeft
import com.glasslauncher.tv.live.LiveView.Companion.ok
import com.glasslauncher.tv.live.LiveView.Companion.programAt
import com.glasslauncher.tv.live.LiveView.Companion.replayable
import com.glasslauncher.tv.live.LiveView.Companion.scroll
import java.io.IOException
import java.util.ArrayList
import java.util.Collections

/** The guide: the channels' shows along a time line, the channel on in a window, the focused show's details; its keys. */
internal class LiveGuidePage(view: LiveView) : LivePart(view) {
    companion object {
        private const val PAST = 0xFF64D2FF.toInt()
        private const val REST_MS = 350L

        private val CLEARS = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT)
        private const val HALF_HOUR = 30 * 60_000L
        private const val G_AHEAD = 8
        private const val F_FAVORITES = 1
        private const val F_SPORTS = 2
        private const val F_MOVIES = 3
        private const val F_NEWS = 4
        private const val F_KIDS = 5
        private const val FILTERS = 6
        private const val CHIP_H = 48f

        private fun filterName(f: Int): String {
            return when (f) {
                F_FAVORITES -> Ui.tr("Favoritos", "Favorites")
                F_SPORTS -> Ui.tr("Esportes", "Sports")
                F_MOVIES -> Ui.tr("Filmes", "Movies")
                F_NEWS -> Ui.tr("Notícias", "News")
                F_KIDS -> Ui.tr("Infantil", "Kids")
                else -> Ui.tr("Tudo", "All")
            }
        }

        /** What's about the past (catch-up, already aired): Glassio 3 keeps it grey, with one accent on the page. */
        private fun pastColor(): Int {
            return if (LiveTheme.cinema()) LiveTheme.pg(0xFFB3B3B8.toInt()) else PAST
        }

        /** Today's or tomorrow's hour `h` (0-23), from now on. */
        private fun nextHour(now: Long, h: Int, tomorrow: Boolean): Long {
            val cal = java.util.Calendar.getInstance()
            cal.timeInMillis = now
            if (tomorrow) cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
            cal.set(java.util.Calendar.HOUR_OF_DAY, h)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
    }

    var artFadeLeft: Shader? = null
    var artFadeDown: Shader? = null
    var artFadeTop: Shader? = null

    /** A past show from a page (Recordings), full screen. */
    fun playPast(ch: Xtream.Channel, p: Xtream.Program) {
        live.playCatchup(ch, p, 0)
        if (view.mode != WATCH) view.leave(WATCH)
        invalidate()
    }

    var gCat = 0
    var gRow = 0
    var gTop = 0
    var gCol = 1   // gCol: 0 the logos, 1 the programs
    var gFilter = 0
    private var gChip = 0
    var gChips = false
    var gFiltered: List<Xtream.Channel>? = null
    var gTime: Long = 0
    private var gStart: Long = 0
    private var gBase: Long = 0         // the focused moment; the grid's left edge; where the minutes count from
    val fRow = Spring.select()
    val fA = Spring.select()
    val fB = Spring.select()
    val fCol = Spring(0.24f, 1f, 1f)
    val gRowsTop = Spring.scroll()
    val gTimeOff = Spring(0.34f, 1f, 0f)
    val info = Spring(0.26f, 1f, 1f)
    private var infoKey = Long.MIN_VALUE
    var gAbout: StaticLayout? = null
    var gAboutText = ""
    /** The lines the details' synopsis was laid out for (one fewer under an episode). */
    private var gAboutMax = 0
    /** The episode's title in the details, beside its season and number. */
    lateinit var gEpisode: Paint
    private val preview = RectF()
    val cell = RectF()

    /** The status line: what's recording and the streams in use (amber: none to spare), no connection, the guide's age. */
    var gStatus: String? = null
    private var gStatusDim = ""
    private var gStatusColor = 0
    private var gStatusAt: Long = 0

    private fun readStatus() {
        val up = SystemClock.uptimeMillis()
        if (gStatus != null && up - gStatusAt < 2000) return
        gStatusAt = up
        val c = context
        val recs = LiveStreams.recording(c).size
        val max = Xtream.knownMax(c)
        val used = recs + (if (live.streaming()) 1 else 0)
        val online = true == com.glasslauncher.tv.data.Online.up.value
        gStatusColor = 0xFFD0D0D4.toInt()
        if (!online) {
            gStatus = Ui.tr("Sem conexão", "No connection")
            gStatusColor = 0xFFFFB340.toInt()
        } else if (recs > 0) {
            gStatus = Ui.tr("Gravando ", "Recording ") + recs
            if (max > 0) {
                gStatus = gStatus + "  ·  " + LiveStreams.inUse(used, max)
                if (used >= max) gStatusColor = 0xFFFFB340.toInt()
            }
        } else {
            gStatus = ""
        }
        gStatusDim = ""
        if (LiveOptions.fullGuide(c)) {
            val at = XmltvStore.updatedAt(c)
            val age = System.currentTimeMillis() - at
            if (XmltvStore.running()) gStatusDim = Ui.tr("Atualizando o guia…", "Updating the guide…")
            else if (at > 0 && age > 36 * 3600_000L) gStatusDim = Ui.tr("Guia de ", "Guide from ") + view.dayShort.format(java.util.Date(at))
            else if (at > 0) gStatusDim = Ui.tr("Guia atualizado às ", "Guide updated ") + Ui.time(at)
        }
    }

    private fun drawGuideStatus(c: Canvas) {
        if (!guideCells.statusLine) return
        val c3 = LiveTheme.cinema()
        val y = if (c3) 336 * k else (CHIP_Y - 8) * k
        if (!c3 && (CHIP_Y < 340 || G_ABOUT_LINES > 3)) return       // no room in this look
        readStatus()
        var x = G_INFO_X * k
        var room = (G_INFO_R - G_INFO_X) * k
        val p = guideCells.gSub
        val was = p.color
        if (gStatus!!.startsWith(Ui.tr("Gravando ", "Recording "))) {
            fill.shader = null
            fill.color = LiveTheme.REC
            c.drawCircle(x + 7 * k, y - Ui.halfCap(p), 6 * k, fill)
            x += 24 * k
            room -= 24 * k
        }
        p.color = gStatusColor
        val sw = Marquee.line(c, gStatus, x, y, room, p, k)
        p.color = LiveTheme.pg(0xFFB3B3B8.toInt())
        if (!gStatusDim.isEmpty() && room - sw > 160 * k) Marquee.line(c, (if (sw > 0) "  ·  " else "") + gStatusDim, x + sw, y, room - sw, p, k, true)
        p.color = was
    }

    /** Opens the guide on category `category`, the playing channel's row focused at the current time. */
    fun openGuide(category: Int) {
        if (lineup == null || lineup!!.categories.isEmpty()) return
        guideShows.resumes = LiveResume.positions(context)      // where past programs were left (small: read here)
        view.enter(GUIDE)
        guideGroups.gRail = false
        guideGroups.gGroups = false
        guideGroups.gPanel.snap(0f)
        live.shiftPreview(0f)
        gFilter = F_ALL        // a category chosen: no filter
        gFiltered = null
        gChips = false
        gHead = 0
        gCat = Math.max(0, Math.min(lineup!!.categories.size - 1, category))
        val rows = guideChannels()
        val playing = live.playing()
        gRow = 0
        var i = 0
        while (playing != null && i < rows.size) {
            if (rows[i].id == playing.id) gRow = i
            i++
        }
        gCol = 1
        val now = System.currentTimeMillis()
        gTime = now
        gStart = now - now % HALF_HOUR
        gBase = gStart
        gTop = scroll(gRow, 0, G_ROWS, rows.size)
        aimGuide(true)
        live.setPreview(true)
        announceGuide()
        invalidate()
    }

    /** The channels were read again: the guide on category `category`, on channel `id`'s row (gone: the row there). */
    fun relisted(category: Int, id: Int?) {
        gCat = category
        val rows = guideChannels()
        val i = rows.indexOfFirst { it.id == id }
        gRow = if (i >= 0) i else Math.max(0, Math.min(gRow, rows.size - 1))
        gTop = scroll(gRow, gTop, G_ROWS, rows.size)
        guideGroups.relisted()
        if (view.mode == GUIDE) aimGuide(true)
    }

    /** The guide on the category the playing channel came from (Live: the first time, to pick a channel). */
    fun openGuide() {
        openGuide(view.playCat)
    }

    /**
     * A past program from the catch-up: left partway before, asked first (Resume from 23:10, or From the start);
     * `after` once it plays (the screen it was picked on goes).
     */
    fun playPast(ch: Xtream.Channel, p: Xtream.Program, after: Runnable) {
        val r = guideShows.resumeOf(ch, p)
        if (r == null) {
            live.playCatchup(ch, p)
            after.run()
            return
        }
        LiveSheet.menu(context)
            .setTitle(if (p.title.isEmpty()) ch.name else p.title)
            .setMessage(Ui.tr("Você parou em ", "You stopped at ") + clock(r[0]) + (if (r[1] > 0) " / " + clock(r[1]) else ""))
            .setIcons("play", "start_over")
            .setItems(arrayOf<String?>(Ui.tr("Continuar de ", "Resume from ") + clock(r[0]), Ui.tr("Do início", "From the start")),
                android.content.DialogInterface.OnClickListener { _, which ->
                    live.playCatchup(ch, p, if (which == 0) r[0] else 0)
                    after.run()
                })
            .show()
    }

    fun closeGuide() {
        if (guideGroups.gGroups) guideGroups.closeGuideGroups()
        live.setPreview(false)     // the video grows back as the guide fades out
        view.leave(WATCH)
    }

    /** From the guide: the categories (and their channels) on the left. */
    private fun openCategories() {
        listPage.openCategories(gCat, true)
    }

    fun guideChannels(): List<Xtream.Channel> {
        if (lineup == null || gCat >= lineup!!.categories.size) return Collections.emptyList()
        if (gFilter != F_ALL && gFiltered != null) return gFiltered!!
        return lineup!!.categories[gCat].channels
    }

    /** The filters' row, at the right above the time line: the one on (white), the focus (the theme's tile). */
    private fun drawChips(c: Canvas) {
        var x = G_INFO_X * k
        val y = CHIP_Y * k
        for (i in 0 until FILTERS) {
            val name = filterName(i)
            val tw = gChip_text!!.measureText(name)
            val cw = tw + 44 * k
            r.set(x, y, x + cw, y + CHIP_H * k)
            val on = gFilter == i
            val focused = gChips && gChip == i
            if (focused) {
                r.inset(-4 * k, -4 * k)
                LiveFocus.plate(c, r, r.height() / 2, k)
            } else {
                fill.color = if (on) 0xFFF5F5F7.toInt() else 0x1FFFFFFF
                fill.shader = null
                c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill)
            }
            gChip_text!!.color = if (focused) LiveTheme.ink else if (on) 0xFF1C1C1E.toInt() else 0xD9FFFFFF.toInt()
            c.drawText(name, r.centerX() - tw / 2, r.centerY() + Ui.halfCap(gChip_text!!), gChip_text!!)
            x += cw + 14 * k
        }
    }

    var gChip_text: Paint? = null

    /** Whether the guide's focus is on a program that's over. */
    fun inPast(): Boolean {
        val rows = guideChannels()
        if (gRow >= rows.size) return false
        val list = guideShows.programs(rows[gRow])
        val at = programAt(list, gTime)
        return at >= 0 && list!![at].end <= System.currentTimeMillis()
    }

    fun minutes(t: Long): Float {
        return (t - gBase) / 60_000f
    }

    /** The x of minute `m` (from gBase) with the time line where its spring is now. */
    fun timeX(m: Float): Float {
        return (G_GRID_X + (m - gTimeOff.value) * ((G_GRID_R - G_GRID_X) / G_MINUTES)) * k
    }

    /** The top of row `row` (a fraction while gliding) with the rows where their spring is now; `rise`: coming in. */
    private fun rowY(row: Float, rise: Float): Float {
        return (G_TOP + (row - gRowsTop.value) * G_ROW_STEP) * k + rise
    }

    /** Sets the guide's springs to the focus (snap: no movement), and fades the details up for a new program. */
    fun aimGuide(snap: Boolean) {
        val rows = guideChannels()
        gRowsTop.target = gTop.toFloat()
        gTimeOff.target = minutes(gStart)
        fRow.target = gRow.toFloat()
        fCol.target = gCol.toFloat()
        val winA = gTimeOff.target
        val winB = winA + G_MINUTES
        val list = if (gRow < rows.size) guideShows.programs(rows[gRow]) else null
        val at = programAt(list, gTime)
        val p = if (at >= 0) list!![at] else null
        fA.target = if (p == null) winA else Math.max(winA, minutes(p.start))
        fB.target = if (p == null) winB else Math.min(winB, minutes(p.end))
        if (snap) {
            gRowsTop.snap(gRowsTop.target)
            gTimeOff.snap(gTimeOff.target)
            fRow.snap(fRow.target)
            fCol.snap(fCol.target)
            fA.snap(fA.target)
            fB.snap(fB.target)
        }
        val key = gRow * 1_000_003L + (if (gCol == 0) -1L else if (p == null) 0L else p.start / 60_000)
        if (key != infoKey) {
            infoKey = key
            if (snap) info.snap(1f) else info.snap(0f)
            info.target = 1f
        }
    }

    /**
     * How far the guide is moved over by its groups (1920 space). With the video at the right (Sky's, Sling's, Hulu's
     * layouts) it stays and the groups come in over it (Sky Q's), so the video doesn't leave the screen.
     */
    fun gShift(): Float {
        return if (videoRight()) 0f else GP_W * Ui.clamp(guideGroups.gPanel.value)
    }

    fun drawGuide(c: Canvas, up: Long) {
        val dx = gShift() * k
        val panel = GP_W * Ui.clamp(guideGroups.gPanel.value) * k
        c.save()
        c.translate(dx, 0f)
        drawGuideBody(c, up)
        c.restore()
        if (guideGroups.gPanel.value > 0.004f) {
            if (dx == 0f) {      // over the guide: it darkens behind the groups
                fill.shader = null
                fill.color = Ui.alpha(0x99000000.toInt(), Ui.clamp(guideGroups.gPanel.value))
                c.drawRect(panel, 0f, w.toFloat(), h.toFloat(), fill)
            }
            guideGroups.drawGuideGroups(c, panel)
        }
    }

    private fun enterGuideCatchup() {
        val rows = guideChannels()
        if (gRow >= rows.size) return
        val channel = rows[gRow]
        if (channel.archive <= 0) {
            notices.flash(Ui.tr("Este canal não tem reprise", "This channel has no catch-up"))
            return
        }
        val list = guideShows.programs(channel)
        val now = System.currentTimeMillis()
        val at = programAt(list, now)
        val p = if (list != null && at > 0) list[at - 1] else null
        if (p == null && list != null && !guideShows.pastAsked.contains(channel.id)) {
            // The guide in use has nothing before now (a full guide often starts today): the provider's own, once.
            guideShows.pastAsked.add(channel.id)
            notices.flash(Ui.tr("Carregando a reprise…", "Loading the catch-up…"))
            val c = context
            val had: List<Xtream.Program> = list
            guideShows.epgIo.execute {
                val past: List<Xtream.Program> = try {
                    Xtream.guide(c, channel, 12)
                } catch (e: IOException) {
                    view.post {        // asked for again the next time ◀ is held
                        guideShows.pastAsked.remove(channel.id)
                        notices.flash(Ui.tr("Não deu para carregar a reprise. Tente de novo.", "Couldn't load the catch-up. Try again."))
                    }
                    return@execute
                } catch (e: RuntimeException) {
                    view.post {        // asked for again the next time ◀ is held
                        guideShows.pastAsked.remove(channel.id)
                        notices.flash(Ui.tr("Não deu para carregar a reprise. Tente de novo.", "Couldn't load the catch-up. Try again."))
                    }
                    return@execute
                }
                val merged: MutableList<Xtream.Program> = ArrayList()
                val first = if (had.isEmpty()) Long.MAX_VALUE else had[0].start
                for (q in past) if (q.end <= first && q.end <= now) merged.add(q)
                merged.addAll(had)
                view.post {
                    synchronized(guideShows.epg) {
                        if (guideShows.epg[channel.id] === had) guideShows.epg[channel.id] = merged
                    }
                    val now2 = guideChannels()
                    if (view.mode == GUIDE && gRow < now2.size && now2[gRow].id == channel.id) enterGuideCatchup()
                    invalidate()
                }
            }
            return
        }
        if (p == null || !replayable(channel, p, now)) {
            notices.flash(Ui.tr("Nada na reprise ainda", "Nothing in the catch-up yet"))
            return
        }
        gCol = 1
        gTime = p.start
        guideMoved()
        notices.flash(Ui.tr("Reprise: ◀ ▶ entre os programas, Voltar para agora", "Catch-up: ◀ ▶ through the shows, Back for now"))
    }

    /** ◀ in the guide: in the past (catch-up), at once and held repeating; else held, into the catch-up. */
    fun guideLeft(e: KeyEvent, down: Boolean): Boolean {
        // Still held after it went into the catch-up: the rest of that press does nothing (not on into older shows).
        if (view.pressCode == KeyEvent.KEYCODE_DPAD_LEFT && view.pressLong) {
            if (!down) {
                view.pressCode = -1
                view.pressLong = false
            }
            return true
        }
        if (inPast() || gHead > 0) {
            if (down) {
                guideKey(KeyEvent.KEYCODE_DPAD_LEFT)
                invalidate()
            }
            return true
        }
        if (down) {
            if (e.repeatCount == 0) {
                view.pressCode = KeyEvent.KEYCODE_DPAD_LEFT
                view.pressLong = false
            } else if (view.pressCode == KeyEvent.KEYCODE_DPAD_LEFT && !view.pressLong) {
                view.pressLong = true
                enterGuideCatchup()
                invalidate()
            }
            return true
        }
        val act = view.pressCode == KeyEvent.KEYCODE_DPAD_LEFT && !view.pressLong && !e.isCanceled
        view.pressCode = -1
        view.pressLong = false
        if (act) {
            guideKey(KeyEvent.KEYCODE_DPAD_LEFT)
            invalidate()
        }
        return true
    }

    private fun drawGuideBody(c: Canvas, up: Long) {
        if (guideCells.gTitle == null) guideCells.makeGuidePaints()
        val now = System.currentTimeMillis()
        view.postInvalidateDelayed(60_000 - now % 60_000)   // the clock and the "now" line move on
        aimGuide(false)    // the focused row's programs may have just arrived
        guideShows.refreshMarks()
        val a = Ui.clamp(view.appear.value)
        val rise = (1 - a) * (1 - a) * 70 * k
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        // Dark everywhere but the preview window, where the video shows through.
        preview.set(P_X * k, P_Y * k, (P_X + P_W) * k, (P_Y + P_H) * k)
        val resting = guideChannels()
        val clear = LiveTheme.clear()      // the guide on the picture itself: no window for it
        live.aimPreview(if (!clear && !guideGroups.gGroups && view.closingTo < 0 && gRow < resting.size) resting[gRow] else null, preview)
        c.save()
        if (clear) {
        } else if (LiveTheme.cinema()) {       // its corners as round as the home screen's pictures
            previewHole.rewind()
            previewHole.addRoundRect(preview, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), android.graphics.Path.Direction.CW)
            c.clipOutPath(previewHole)
        } else {
            c.clipOutRect(preview)
        }
        if (clear && live.playing() != null) {
            if (veilH != h) {
                veilH = h
                veil.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xB8060A0D.toInt(), 0xDB060A0D.toInt(), 0xF0060A0D.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), veil)
        } else LiveTheme.background(c, w, h, 1f)
        c.restore()
        if (LiveTheme.moves()) view.postInvalidateDelayed(250)
        val rows = guideChannels()
        val focus = if (gRow < rows.size) rows[gRow] else null
        val fp = if (focus == null) null else guideShows.programs(focus)
        val fi = programAt(fp, if (gCol == 1) gTime else now)
        val lit = if (fi >= 0) fp!![fi] else null
        drawGuideInfo(c, focus, lit, fp == null, now)
        if (lit !== rested) {
            rested = lit
            view.removeCallbacks(lookUp)
            if (lit != null && gCol == 1) view.postDelayed(lookUp, REST_MS)
        }
        drawGuideStatus(c)
        drawPreviewFrame(c, now)
        c.translate(0f, rise)
        // The time line.
        val across = gTimeOff.value
        val from = gBase + (Math.floor((across / 30).toDouble()) * HALF_HOUR).toLong()
        val to = gBase + ((across + G_MINUTES) * 60_000L).toLong()
        c.save()
        c.clipRect(G_GRID_X * k, 0f, w.toFloat(), h.toFloat())
        var t = from
        // The Apple TV look: the time now as a red tag among them (the hour it would cover left out).
        val glass = LiveTheme.appleGlass()
        val tagText = Ui.time(now)
        val tagW = if (glass) guideCells.gClock.measureText(tagText) + 28 * k else 0f
        val lineX = timeX(minutes(now))
        val tagged = glass && lineX >= G_GRID_X * k && lineX <= G_GRID_R * k
        val tagX = Math.max(G_GRID_X * k, Math.min(1840 * k - tagW, lineX - tagW / 2))
        guideCells.nowLine = if (tagged) lineX else -1f
        while (t < to) {
            val hx = timeX(minutes(t)) + 4 * k
            if (tagged && hx < tagX + tagW + 10 * k && hx + guideCells.gTimeText.measureText(Ui.time(t)) > tagX - 10 * k) {
                t += HALF_HOUR
                continue
            }
            c.drawText(Ui.time(t), timeX(minutes(t)) + 4 * k, G_TIMES_BASE * k, guideCells.gTimeText)
            t += HALF_HOUR
        }
        c.restore()
        if (tagged) {
            fill.shader = null
            fill.color = LiveTheme.live()
            val mid = G_TIMES_BASE * k - Ui.halfCap(guideCells.gClock)
            c.drawRoundRect(tagX, mid - 18 * k, tagX + tagW, mid + 18 * k, 18 * k, 18 * k, fill)
            val was = guideCells.gClock.color
            guideCells.gClock.color = LiveTheme.liveInk()
            c.drawText(tagText, tagX + 14 * k, G_TIMES_BASE * k, guideCells.gClock)
            guideCells.gClock.color = was
            // Its line between the rows; each show draws its own piece, under its name.
            c.drawRect(lineX - 1.25f * k, mid + 18 * k, lineX + 1.25f * k, h.toFloat(), fill)
        }
        val c3 = LiveTheme.cinema()
        // The day over the channels (the hour too when it fits), then two buttons: the categories, a time to go to.
        val bcy = (G_TIMES_BASE - 9) * k
        val b2 = (G_COL_R - 20) * k
        val b1 = b2 - 50 * k
        // The day on screen: the time line's (another day once moved there), the hour only for today.
        val shown = gBase + (across * 60_000L).toLong()
        val day = view.dayShort.format(java.util.Date(shown))
        val today = day == view.dayShort.format(java.util.Date(now))
        val withTime = if (today) day + "  " + Ui.time(now) else day
        val roomDay = b1 - 26 * k - G_LOGO_X * k
        if (c3 && gHead == 0) {     // over the channels: where you are; another day when the hours have moved there
            val cat = if (gFilter != F_ALL) filterName(gFilter)
            else if (lineup == null || gCat >= lineup!!.categories.size) "" else view.nameOfCategory(lineup!!.categories[gCat].name)
            val back = "  ·  ◀ " + Ui.tr("Categorias", "Categories")
            val colW = (G_COL_R - G_LOGO_X) * k
            val head = if (!today) day else view.ellipsize(cat, guideCells.gClock, Math.max(60 * k, colW - guideCells.gClock.measureText(back))) + back
            c.drawText(view.ellipsize(head, guideCells.gClock, colW), G_LOGO_X * k, G_TIMES_BASE * k, guideCells.gClock)
        } else {
            if (!c3) c.drawText(view.ellipsize(if (guideCells.gClock.measureText(withTime) <= roomDay) withTime else day, guideCells.gClock, roomDay), G_LOGO_X * k, G_TIMES_BASE * k, guideCells.gClock)
            drawHeadButton(c, "list", b1, bcy, gHead == 1)
            drawHeadButton(c, "schedule", b2, bcy, gHead == 2)
        }
        fill.shader = null
        if (!c3) {
            fill.color = LiveTheme.pg(0x26FFFFFF)
            c.drawRect(G_LOGO_X * k, (G_TIMES_BASE + 16) * k, w.toFloat(), (G_TIMES_BASE + 18) * k, fill)
        }
        // The rows: the logos' focus (fading out as it moves into the programs), the logos and the cells.
        c.save()
        c.clipRect(0f, (G_TOP - 16) * k, w.toFloat(), h.toFloat())
        val col = Ui.clamp(fCol.value)
        val fy = rowY(fRow.value, 0f)
        val away = if (gHead > 0) 0.3f else 1f     // a header button has the focus: the row's focus faint
        // Nothing in this category (no favorites yet): it says so, with no row to light up.
        if (rows.isEmpty() && lineup != null && gCat < lineup!!.categories.size) {
            val empty = if (gCat == 0 && gFilter == F_ALL) Ui.tr("Nenhum favorito ainda: segure OK num programa do guia.", "No favorites yet: hold OK on a show in the guide.")
            else if (lineup!!.categories[gCat] === view.history) Ui.tr("Os canais que você assistir aparecem aqui.", "Channels you watch show up here.")
            else Ui.tr("Nenhum canal aqui.", "No channels here.")
            Marquee.line(c, empty, G_LOGO_X * k, rowY(0f, 0f) + G_ROW_H / 2 * k + Ui.halfCap(guideCells.gSub!!), (G_GRID_R - G_LOGO_X) * k, guideCells.gSub!!, k, true)
        }
        if (col < 0.99f && !c3 && rows.isNotEmpty()) {      // the channels' column has the focus: a red tile on the row
            view.focusRect.set((G_LOGO_X - 14) * k, fy, G_COL_R * k, fy + G_ROW_H * k)
            LiveFocus.plate(c, view.focusRect, 14 * k * LiveTheme.round, k, (1 - col) * away)
        }
        val first = Math.max(0, Math.floor(gRowsTop.value.toDouble()).toInt())
        val last = Math.min(rows.size, first + G_ROWS + 2)
        c.save()
        if (clear && col > 0.5f && gHead == 0 && rows.isNotEmpty()) {     // its names are written once, on the plate: that's see-through
            val x1 = Math.max(G_GRID_X * k, timeX(fA.value))
            c.clipOutRect(x1, fy, Math.max(x1 + 12 * k, Math.min(G_GRID_R * k, timeX(fB.value)) - 9 * k), fy + G_ROW_H * k)
        }
        val playing = live.playing()
        if (guideCells.bigLogos) guideCells.sameTag(rows)
        for (r in first until last) {
            val channel = rows[r]
            val y = rowY(r.toFloat(), 0f)
            val cy = y + G_ROW_H / 2 * k
            val onTile = if (r == gRow) 1 - col else 0f
            if (c3) {
                guideCells.drawGuideChannelGlassio3(c, channel, y, onTile * away, playing)
                guideCells.drawRowCells(c, channel, y, now, false)
                continue
            }
            // The logo, and the channel's number and name small under it, both centered in the column (a long name is
            // cut at its end: the number always shows).
            val left = G_LOGO_X * k
            var right = (G_COL_R - G_MARKS_W) * k
            var mid = (left + right) / 2
            val atLeft = LiveOptions.guideLogosLeft(context)
            cell.set(left + 8 * k, y + 5 * k, right - 8 * k, y + (G_ROW_H - (if (compact) 23 else 28)) * k)
            view.drawLogoBare(c, channel, cell, 1f, onTile > 0.5f && LiveTheme.plateOnFocus(), atLeft)
            val np = if (r == gRow) guideCells.gNameOn else guideCells.gName
            np.color = if (r == gRow) LiveTheme.onTile(LiveTheme.text, onTile) else LiveTheme.pg(0xB3FFFFFF.toInt())
            val nm = view.nameOf(channel)
            val label = if (channel.num > 0) channel.num.toString() + "  " + nm else nm
            val tag = view.tagOf(channel)
            val badge = view.badgeOf(channel)!!
            val tail = !tag.isEmpty() || !badge.isEmpty()
            // The country tag at the column's bottom right, then its resolution badge at the end, under the marks; the
            // name keeps clear of them.
            val base = y + (G_ROW_H - (if (compact) 7 else 9)) * k
            var tagTop = y + G_ROW_H * k
            if (tail) {
                LiveCountry.label(np, view.tagPaint)
                val end = (G_COL_R - 4) * k
                var start = end
                if (!badge.isEmpty()) start = end - (LiveBadge.width(badge, np, k) - 12 * k)
                if (!tag.isEmpty()) start -= LiveCountry.tagWidth(tag, np, view.tagPaint, k) - (if (badge.isEmpty()) 12 * k else 0f)
                val bx = if (tag.isEmpty()) start else LiveCountry.drawTag(c, tag, start, base, np, view.tagPaint, k) + 12 * k
                if (!badge.isEmpty()) LiveBadge.drawInline(c, badge, bx, base, np, k)
                tagTop = LiveCountry.tagTop(np, base, k)
                right = Math.min(right, start - 8 * k)
                mid = (left + right) / 2
            }
            val room = right - left - 8 * k
            val tw = view.textAndTagWidth(label, "", np, room)
            view.textAndTag(c, label, "", if (atLeft) left + 8 * k else mid - tw / 2, base, np, room)
            // The marks at the column's end, one over the other: ▶ the one playing, catch-up's arrow, the heart; above
            // the tag when there's one (smaller when three don't fit there).
            val marks = (if (playing != null && playing.id == channel.id) 1 else 0) + (if (channel.archive > 0) 1 else 0) +
                (if (Xtream.isFavorite(lineup, channel.id)) 1 else 0)
            val mx = (G_COL_R - G_MARKS_W / 2 - 4) * k
            var gap = 24 * k
            var my = cy - (marks - 1) * 12 * k
            var ms = 1f
            if (tail && marks > 0) {
                val top = y + 4 * k
                val bottom = tagTop - 3 * k
                ms = Math.min(1f, (bottom - top) / (marks * gap))
                gap *= ms
                my = (top + bottom) / 2 - (marks - 1) * gap / 2
            }
            if (playing != null && playing.id == channel.id) {
                view.drawPlayMark(c, mx, my, 10 * k * ms, LiveTheme.onTile(LiveTheme.text, onTile))
                my += gap
            }
            if (channel.archive > 0) {
                view.drawReplay(c, mx, my, 10 * k * ms, LiveTheme.onTile(LiveTheme.pg(0xCCFFFFFF.toInt()), onTile))
                my += gap
            }
            if (Xtream.isFavorite(lineup, channel.id)) view.drawHeart(c, mx, my, 17 * k * ms, LiveTheme.live())
            guideCells.drawRowCells(c, channel, y, now, false)
        }
        c.restore()
        // The programs' focus: one white tile gliding along the row and between rows, a little bigger, raised.
        if (col > 0.01f && rows.isNotEmpty()) {
            val x1 = Math.max(G_GRID_X * k, timeX(fA.value))
            val x2 = Math.min(G_GRID_R * k, timeX(fB.value)) - (if (c3) 9 else 6) * k
            view.focusRect.set(x1, fy, Math.max(x1 + 12 * k, x2), fy + G_ROW_H * k)
            fill.shader = null
            if (LiveTheme.cinema() && gHead == 0) {     // lifted off the page, as a card on the home screen
                view.focusRect.inset(-3 * k, -3 * k)
                if (!LiveTheme.clear()) {       // nothing of the show under it comes through
                    if (liftPaint == null) {
                        liftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                        liftPaint!!.color = 0xFF000000.toInt()
                    }
                    if (LiveTheme.shadow == LiveLook.SOFT) SoftShadow.draw(c, view.focusRect, LiveTheme.cellRound(k), 26 * k, 10 * k, 0xA6000000.toInt())
                    c.drawRoundRect(view.focusRect, LiveTheme.cellRound(k), LiveTheme.cellRound(k), liftPaint!!)
                }
            }
            val focusR = if (c3) LiveTheme.cellRound(k) else 10 * k * LiveTheme.round
            if (guideCells.softFocus) {
                fill.color = Ui.alpha(SOFT, col * away)
                c.drawRoundRect(view.focusRect, focusR, focusR, fill)
                guideCells.drawOutline(c, view.focusRect, focusR, col * away)
            } else LiveFocus.plate(c, view.focusRect, focusR, k, col * away)
            if (col > 0.5f && gHead == 0) {    // the titles again over the red (where it covers them)
                c.save()
                c.clipRect(view.focusRect)
                val r0 = Math.max(first, Math.floor(fRow.value.toDouble()).toInt())
                val r1 = Math.min(last - 1, Math.ceil(fRow.value.toDouble()).toInt())
                for (r in r0..r1) guideCells.drawRowCells(c, rows[r], rowY(r.toFloat(), 0f), now, true)
                c.restore()
            }
        }
        c.restore()
        // The "now" line last, in front of the programs and the focus, its dot in the time line.
        val nowX = timeX(minutes(now))
        if (!glass && nowX >= G_GRID_X * k && nowX <= G_GRID_R * k) {
            fill.shader = null
            fill.color = LiveTheme.live()
            c.drawRect(nowX - 1.25f * k, (G_TIMES_BASE + 17) * k, nowX + 1.25f * k, h.toFloat(), fill)
            if (c3) {       // the line alone
                c.restoreToCount(save)
                for (r in gTop + G_ROWS + 1 until Math.min(rows.size, gTop + G_ROWS + 1 + G_AHEAD)) guideShows.programs(rows[r])
                return
            }
            val ty = (G_TIMES_BASE + 10) * k
            nowMark.rewind()
            nowMark.moveTo(nowX - 9 * k, ty)
            nowMark.lineTo(nowX + 9 * k, ty)
            nowMark.lineTo(nowX, ty + 12 * k)
            nowMark.close()
            c.drawPath(nowMark, fill)
        }
        c.restoreToCount(save)
        // Prefetch the rows just below, so scrolling down doesn't wait.
        for (r in gTop + G_ROWS + 1 until Math.min(rows.size, gTop + G_ROWS + 1 + G_AHEAD)) guideShows.programs(rows[r])
    }

    /** A round button in the guide's header: the theme's tile when focused, faint glass otherwise. */
    /** The show the highlight is on; after a moment there, whether it's on demand is looked up, for the menu OK opens. */
    private var rested: Xtream.Program? = null
    private val lookUp = Runnable { VodOpen.look(view.context, rested) }

    private fun drawHeadButton(c: Canvas, symbol: String, cx: Float, cy: Float, focused: Boolean) {
        fill.shader = null
        fill.color = LiveTheme.pg(0x1FFFFFFF)
        val r = (if (focused) 23 else 20) * k
        if (focused) LiveFocus.circle(c, cx, cy, r, k) else c.drawCircle(cx, cy, r, fill)
        Symbols.draw(context, c, symbol, cx, cy, 24 * k, if (focused) LiveTheme.ink else LiveTheme.pg(0xD9FFFFFF.toInt()))
    }

    /** The header button with the focus: 0 none (the rows), 1 the categories, 2 a time to go to. */
    var gHead = 0

    private fun headName(): String {
        return if (gHead == 1) Ui.tr("Categorias", "Categories") else Ui.tr("Ir para um horário", "Go to a time")
    }

    /** The guide at time `t` (on the focused row), the time line starting at its half hour. */
    private fun jumpGuide(t: Long) {
        val rows = guideChannels()
        if (rows.isEmpty()) return
        gRow = Math.min(gRow, rows.size - 1)
        val now = System.currentTimeMillis()
        val last = now + LiveOptions.daysAhead(context) * DAY - 2 * HOUR
        gCol = 1
        gTime = Math.max(guideShows.guideFloor(rows[gRow], now), Math.min(last, t))
        gStart = gTime - gTime % HALF_HOUR
        guideMoved()
        invalidate()
    }

    /** The header's time button: now, two hours on, tonight, tomorrow morning and evening. */
    private fun timeMenu() {
        val now = System.currentTimeMillis()
        val from = if (gCol == 1) gTime else now
        val later = from + 2 * HOUR - (from + 2 * HOUR) % HALF_HOUR
        val tonight = nextHour(now, 20, false)
        val morning = nextHour(now, 8, true)
        val evening = nextHour(now, 20, true)
        val labels: MutableList<String> = ArrayList()
        val times: MutableList<Long> = ArrayList()
        labels.add(Ui.tr("Agora", "Now"))
        times.add(now)
        labels.add(Ui.tr("2 horas depois", "2 hours later") + "  ·  " + Ui.time(later))
        times.add(later)
        if (tonight > now + HOUR) {
            labels.add(Ui.tr("Hoje à noite", "Tonight") + "  ·  " + Ui.time(tonight))
            times.add(tonight)
        }
        labels.add(Ui.tr("Amanhã de manhã", "Tomorrow morning") + "  ·  " + Ui.time(morning))
        times.add(morning)
        labels.add(Ui.tr("Amanhã à noite", "Tomorrow evening") + "  ·  " + Ui.time(evening))
        times.add(evening)
        LiveSheet.menu(context)
            .setTitle(Ui.tr("Ir para", "Go to"))
            .asList()
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which -> jumpGuide(times[which]) })
            .show()
    }

    /** ⏩ ⏪ in the guide: two hours on or back; held, tonight (tomorrow morning once it's late) or now. */
    fun guideSkip(e: KeyEvent, down: Boolean): Boolean {
        if (!down || guideChannels().isEmpty()) return true
        val ahead = e.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        val now = System.currentTimeMillis()
        if (e.repeatCount == 0) {
            jumpGuide((if (gCol == 1) gTime else now) + (if (ahead) 2 else -2) * HOUR)
        } else if (e.repeatCount == 1) {
            val tonight = nextHour(now, 20, false)
            jumpGuide(if (!ahead) now else if (tonight > now + HOUR) tonight else nextHour(now, 8, true))
            notices.flash(Ui.tr("Guia: ", "Guide: ") + view.dayShort.format(java.util.Date(gTime)) + "  " + Ui.time(gTime))
        }
        return true
    }
    private val nowMark = android.graphics.Path()

    /** The focused program: title, how long is left (or when it starts), the time and channel, the synopsis. */
    private fun drawGuideInfo(c: Canvas, channel: Xtream.Channel?, p: Xtream.Program?, loading: Boolean, now: Long) {
        val x = G_INFO_X * k
        var room = (G_INFO_R - G_INFO_X) * k
        if (channel == null) return
        val a = Ui.clamp(info.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(x - 10 * k, 0f, w.toFloat(), (CHIP_Y + 10) * k, Math.round(255 * a)) else c.save()
        // The show's picture only while nothing plays (with a channel on, its video is the picture).
        val art = if (!G_ART || gCol == 0 || live.playing() != null) null else view.artOf(p)
        if (art != null) {      // YouTube TV's: the show behind its details, at the right, fading out to the left and down
            view.artRect.set(ART_X * k, 0f, w.toFloat(), ART_H * k)
            // On Home's picture there's no one colour to fade into: the show's picture itself goes clear.
            val over = LiveTheme.hasGround()
            val layer = if (over) c.saveLayer(view.artRect, null) else 0
            view.drawCropped(c, art, view.artRect, 0f)
            if (over) fill.xfermode = CLEARS
            fill.shader = artFadeLeft
            c.drawRect(view.artRect, fill)
            fill.shader = artFadeDown
            c.drawRect(view.artRect, fill)
            fill.shader = artFadeTop      // the category's name at the top right stays readable over it
            c.drawRect(view.artRect.left, 0f, view.artRect.right, 110 * k, fill)
            fill.shader = null
            if (over) {
                fill.xfermode = null
                c.restoreToCount(layer)
            }
            room = Math.min(room, (ART_X + 300 - G_INFO_X) * k)      // the text over the faded part
        }
        // The category at the top right (TiviMate's "provider · group").
        val catRaw = if (gFilter != F_ALL) filterName(gFilter) + "  ·  " + guideChannels().size
        else if (lineup == null || gCat >= lineup!!.categories.size) "" else lineup!!.categories[gCat].name
        val catTag = if (gFilter != F_ALL) "" else view.tagOfCategory(catRaw)
        val cats = if (gFilter != F_ALL) catRaw else view.nameOfCategory(catRaw)
        var cw = 0f
        if (!LiveTheme.cinema()) {       // Glassio 3: over the channels, beside the hours
            cw = view.textAndTagWidth(cats, catTag, guideCells.gMeta, 900 * k)
            view.textAndTag(c, cats, catTag, G_INFO_R * k - cw, 60 * k, guideCells.gMeta, 900 * k)
        }
        if (art != null) cw = 0f      // over the picture, the title has its own room
        c.translate(0f, (1 - a) * 16 * k)
        if (gCol == 0) {    // on a logo: what OK does there
            c.drawText(Ui.tr("Favorito, nome, número", "Favorite, name, number"), x, 104 * k, guideCells.gTitle!!)
            view.textAndTag(c, (if (channel.num > 0) channel.num.toString() + "  " else "") + view.nameOf(channel), view.tagOf(channel), x, 160 * k, guideCells.gMeta, room)
            guideCells.gAboutPaint.alpha = 0x99
            c.drawText(Ui.tr("OK para pôr nos favoritos, renomear ou mudar o número (o vermelho: favorito).",
                "OK to favorite it, rename it or change its number (red: favorite)."), x, 212 * k, guideCells.gAboutPaint)
            c.restoreToCount(save)
            return
        }
        val titleText = if (p == null || p.title.isEmpty()) channel.name else p.title
        val badged = p != null && LiveTags.tag(p, guideCells.guideTags) != 0 && LiveTags.tag(p, guideCells.guideTags) != LiveTags.REPEAT_TAG
        if (LiveTheme.cinema()) {
            drawCinemaInfo(c, channel, p, titleText, badged, loading, now, x, room, cw, save)
            return
        }
        // With the groups open the guide slides right: the title loses that much room at the screen's edge.
        val titleRoom = room - cw - 30 * k - (if (badged) 140 * k else 0f) - (if (art == null) gShift() * k else 0f)
        val drawn = guideCells.guideMarquee.draw(c, titleText, x, 104 * k, titleRoom, guideCells.gTitle!!, k)
        if (badged) {
            guideCells.drawBadge(c, p!!, x + drawn + 20 * k, 104 * k - Ui.halfCap(guideCells.gTitle!!), false)
            guideCells.drawPendingBadge(c)
        }
        val y = 160 * k
        if (p != null && p.start <= now && p.end > now) {
            val bar = 120 * k
            val f = (now - p.start) / (p.end - p.start).toFloat()
            fill.shader = null
            fill.color = LiveTheme.pg(0x40FFFFFF)
            c.drawRoundRect(x, y - 6 * k, x + bar, y, 3 * k, 3 * k, fill)
            fill.color = WHITE
            c.drawRoundRect(x, y - 6 * k, x + Math.max(6 * k, bar * f), y, 3 * k, 3 * k, fill)
            val left = minutesLeft(Math.max(1L, Math.round((p.end - now) / 60_000.0)).toInt())
            c.drawText(left, x + bar + 18 * k, y + 2 * k, guideCells.gLeft)
            if (channel.archive > 0 && p.start >= catchupFrom(channel, now)) {    // it can start over
                guideCells.gLeft.color = pastColor()
                c.drawText("·  " + Ui.tr("Segure OK para começar do início", "Hold OK to start over"),
                    x + bar + 18 * k + guideCells.gLeft.measureText(left) + 16 * k, y + 2 * k, guideCells.gLeft)
                guideCells.gLeft.color = LiveTheme.liveText()
            }
        } else if (p != null && p.end <= now) {
            guideCells.gLeft.color = pastColor()
            val r = if (replayable(channel, p, now)) guideShows.resumeOf(channel, p) else null
            c.drawText(if (r != null) Ui.tr("Reprise  ·  Você parou em ", "Catch-up  ·  You stopped at ") + clock(r[0]) + Ui.tr("  ·  OK para continuar", "  ·  OK to resume")
            else if (replayable(channel, p, now)) Ui.tr("Reprise  ·  OK para assistir", "Catch-up  ·  Press OK to watch")
            else Ui.tr("Já passou", "Already aired"), x, y + 2 * k, guideCells.gLeft)
            guideCells.gLeft.color = LiveTheme.liveText()
        } else if (p != null) {
            c.drawText(Ui.tr("Começa às ", "Starts at ") + Ui.time(p.start), x, y + 2 * k, guideCells.gLeft)
        }
        val `when` = if (p == null) (if (loading) "" else Ui.tr("Sem guia para este canal", "No guide for this channel"))
        else Ui.time(p.start) + " – " + Ui.time(p.end) +
            (if (LiveTags.tag(p, guideCells.guideTags) == LiveTags.REPEAT_TAG) "  ·  " + Ui.tr("Reprise", "Repeat") else "")
        view.textAndTag(c, (if (`when`.isEmpty()) "" else `when` + "  ·  ") + (if (channel.num > 0) channel.num.toString() + "  " else "") + view.nameOf(channel), view.tagOf(channel),
            x, 212 * k, guideCells.gMeta, room)
        // The episode (its season and number on a chip, then its title) first, the synopsis in the lines left.
        val ep = LiveEpisode.of(context, p, true, Runnable { view.postInvalidate() })
        var about = if (p == null) "" else if (ep == null) p.about else LiveEpisode.aboutWithout(p.about, p.sub)
        if (p != null) about = LiveNames.about(context, p.title, about)!!
        var aboutTop = 236 * k
        var lines = G_ABOUT_LINES
        if (ep != null) {
            LiveEpisode.draw(c, ep, x, 236 * k + gEpisode.textSize, gEpisode, room, k)
            aboutTop += gEpisode.textSize * 1.55f
            lines--
        }
        if (lines <= 0) about = ""
        if (about != gAboutText || gAbout == null || gAbout!!.width != Math.max(1, Math.round(room)) || gAboutMax != lines) {
            gAboutText = about
            gAboutMax = lines
            gAbout = if (about.isEmpty()) null else StaticLayout.Builder.obtain(about, 0, about.length, guideCells.gAboutPaint,
                Math.max(1, Math.round(room))).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
                .setLineSpacing(0f, 1.08f).build()
        }
        if (gAbout != null) {
            c.translate(x, aboutTop)
            gAbout!!.draw(c)
        }
        c.restoreToCount(save)
    }

    /**
     * Glassio 3's details: when it's on as a red line over the title (Hold OK to start over beside it, when it can),
     * then the title, the channel's line and the synopsis. The category stays at the top right, by the video.
     */
    private fun drawCinemaInfo(c: Canvas, channel: Xtream.Channel, p: Xtream.Program?, titleText: String?, badged: Boolean, loading: Boolean,
                               now: Long, x: Float, room: Float, cw: Float, save: Int) {
        var kick = ""
        var extra = ""
        if (p != null && p.start <= now && p.end > now) {
            kick = Ui.tr("AGORA", "NOW") + "  ·  " + minutesLeft(Math.max(1L, Math.round((p.end - now) / 60_000.0)).toInt()).uppercase(Ui.locale())
            if (channel.archive > 0 && p.start >= catchupFrom(channel, now)) extra = "·  " + Ui.tr("Segure OK para começar do início", "Hold OK to start over")
        } else if (p != null && p.end <= now) {
            val r = if (replayable(channel, p, now)) guideShows.resumeOf(channel, p) else null
            extra = if (r != null) Ui.tr("Reprise  ·  Você parou em ", "Catch-up  ·  You stopped at ") + clock(r[0]) + Ui.tr("  ·  OK para continuar", "  ·  OK to resume")
            else if (replayable(channel, p, now)) Ui.tr("Reprise  ·  OK para assistir", "Catch-up  ·  Press OK to watch") else Ui.tr("Já passou", "Already aired")
        } else if (p != null) {
            extra = Ui.tr("Começa às ", "Starts at ") + Ui.time(p.start)
        }
        guideCells.gLeft.color = LiveTheme.liveText()
        val kickY = (63 - 60 * (Ui.grown() - 1)) * k        // larger text: clear of the title under it
        c.drawText(kick, x, kickY, guideCells.gLeft)
        if (!extra.isEmpty()) {
            guideCells.gLeft.color = pastColor()
            val kw = if (kick.isEmpty()) 0f else guideCells.gLeft.measureText(kick) + 16 * k
            Marquee.line(c, extra, x + kw, kickY, room - cw - kw - 30 * k, guideCells.gLeft, k, true)
            guideCells.gLeft.color = LiveTheme.liveText()
        }
        val titleRoom = room - (if (badged) 140 * k else 0f) - gShift() * k
        val drawn = guideCells.guideMarquee.draw(c, LiveTheme.title(titleText ?: ""), x, 126 * k, titleRoom, guideCells.gTitle!!, k)
        if (badged) {
            guideCells.drawBadge(c, p!!, x + drawn + 20 * k, 126 * k - Ui.halfCap(guideCells.gTitle!!), false)
            guideCells.drawPendingBadge(c)
        }
        val `when` = if (p == null) (if (loading) "" else Ui.tr("Sem guia para este canal", "No guide for this channel"))
        else Ui.time(p.start) + " – " + Ui.time(p.end) +
            (if (LiveTags.tag(p, guideCells.guideTags) == LiveTags.REPEAT_TAG) "  ·  " + Ui.tr("Reprise", "Repeat") else "")
        view.textAndTag(c, (if (`when`.isEmpty()) "" else `when` + "  ·  ") + (if (channel.num > 0) channel.num.toString() + "  " else "") + view.nameOf(channel), view.tagOf(channel),
            x, 172 * k, guideCells.gMeta, room)
        val ep = LiveEpisode.of(context, p, true, Runnable { view.postInvalidate() })
        var about = if (p == null) "" else if (ep == null) p.about else LiveEpisode.aboutWithout(p.about, p.sub)
        if (p != null) about = LiveNames.about(context, p.title, about)!!
        var aboutTop = 190 * k
        var lines = G_ABOUT_LINES
        if (ep != null) {
            LiveEpisode.draw(c, ep, x, 190 * k + gEpisode.textSize, gEpisode, room, k)
            aboutTop += gEpisode.textSize * 1.55f
            lines--
        }
        if (Ui.grown() > 1.05f && lines > 1) lines--      // larger text: clear of the line under it
        if (lines <= 0) about = ""
        if (about != gAboutText || gAbout == null || gAbout!!.width != Math.max(1, Math.round(room)) || gAboutMax != lines) {
            gAboutText = about
            gAboutMax = lines
            gAbout = if (about.isEmpty()) null else StaticLayout.Builder.obtain(about, 0, about.length, guideCells.gAboutPaint,
                Math.max(1, Math.round(room))).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
                .setLineSpacing(0f, 1.08f).build()
        }
        if (gAbout != null) {
            c.translate(x, aboutTop)
            gAbout!!.draw(c)
        }
        c.restoreToCount(save)
    }

    private val previewHole = android.graphics.Path()
    /** Dark over the picture that's playing (Only the picture). */
    private val veil by lazy { Paint(Paint.DITHER_FLAG) }
    private var veilH = 0
    var liftPaint: Paint? = null

    /** Under the playing channel's window, how far its current program is. */
    private fun drawPreviewFrame(c: Canvas, now: Long) {
        val playing = live.playing()
        fill.shader = null
        if (LiveTheme.cinema() && playing != null || LiveTheme.clear()) return      // the video alone
        if (playing == null) {
            fill.color = LiveTheme.card
            c.drawRoundRect(preview, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
            return
        }
        val list = guideShows.programs(playing)
        val i = programAt(list, now)
        if (i >= 0 && list!![i].start <= now) {
            val p = list[i]
            val f = (now - p.start) / (p.end - p.start).toFloat()
            fill.color = 0x40FFFFFF
            c.drawRect(preview.left, preview.bottom + 4 * k, preview.right, preview.bottom + 9 * k, fill)
            fill.color = if (LiveTheme.cinema()) LiveTheme.live() else LiveTheme.text
            c.drawRect(preview.left, preview.bottom + 4 * k, preview.left + preview.width() * Ui.clamp(f), preview.bottom + 9 * k, fill)
        }
    }

    /** OK in the guide acts when let go; held, it puts the row's channel in or out of the favorites. */
    fun guideOk(e: KeyEvent, down: Boolean): Boolean {
        if (down) {
            if (e.repeatCount == 0) {
                view.okDown = true
                view.okHeld = false
                showMenus.prepare()
            } else if (view.okDown && !view.okHeld) {
                view.okHeld = true
                showMenus.heldOk(false)
                invalidate()
            }
            return true
        }
        val act = view.okDown && !view.okHeld && !e.isCanceled
        view.okHeld = false
        view.okDown = false
        if (act) {
            guideKey(e.keyCode)
            invalidate()
        }
        return true
    }

    fun guideKey(code: Int) {
        if (gHead > 0) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> gHead = 1
                KeyEvent.KEYCODE_DPAD_RIGHT -> gHead = 2
                KeyEvent.KEYCODE_DPAD_DOWN -> gHead = 0
                KeyEvent.KEYCODE_DPAD_UP -> {}
                else ->
                    if (ok(code)) {
                        val which = gHead
                        gHead = 0
                        if (which == 1) guideGroups.openGuideGroups() else timeMenu()
                        invalidate()
                        return
                    }
            }
            if (gHead > 0) LiveSpeech.say(view, headName())
            invalidate()
            return
        }
        val rows = guideChannels()
        val now = System.currentTimeMillis()
        if (code == KeyEvent.KEYCODE_DPAD_UP && (rows.isEmpty() || gRow == 0)) {      // above the top row: the header
            gHead = 1
            LiveSpeech.say(view, headName())
            invalidate()
            return
        }
        if (rows.isEmpty()) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) guideGroups.openGuideGroups()
            return
        }
        gRow = Math.min(gRow, rows.size - 1)      // fewer rows than a moment ago (a favorite gone, the list read again)
        val list = if (gRow < rows.size) guideShows.programs(rows[gRow]) else null
        val at = programAt(list, gTime)
        if (rows[gRow].smart && (ok(code) || code == KeyEvent.KEYCODE_INFO)) {
            showMenus.smartOk(rows[gRow], if (gCol == 1 && at >= 0) list!![at] else null)
            return
        }
        val floor = guideShows.guideFloor(rows[gRow], now)
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> gRow = Math.max(0, gRow - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> gRow = Math.min(rows.size - 1, gRow + 1)
            KeyEvent.KEYCODE_CHANNEL_UP -> gRow = Math.max(0, gRow - G_ROWS)
            KeyEvent.KEYCODE_CHANNEL_DOWN -> gRow = Math.min(rows.size - 1, gRow + G_ROWS)
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                // Back along the row to the show on now, then the groups: into the past (catch-up) is ◀ held
                // (enterGuideCatchup). In the past, on as far as the guide goes.
                val past = inPast()
                val prev = if (list != null && at > 0) list[at - 1] else null
                if (gCol == 1 && prev != null && prev.end > floor && (past || prev.end > now)) {
                    gTime = Math.max(floor, prev.start)
                } else if (!past) {
                    guideGroups.openGuideGroups()
                    return
                }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT ->
                if (gCol == 0) {
                    gCol = 1
                    gTime = now
                } else if (list != null && at >= 0 && at + 1 < list.size) {
                    gTime = list[at + 1].start
                }
            KeyEvent.KEYCODE_INFO -> {     // on a show: its page
                if (gCol == 1 && at >= 0) {
                    showMenus.heldOk(true)
                    return
                }
                openCategories()
                return
            }
            KeyEvent.KEYCODE_MENU -> {
                openCategories()
                return
            }
            KeyEvent.KEYCODE_GUIDE -> {    // the remote's Guide button again: back to the show
                if (live.playing() != null) closeGuide()
                return
            }
            KeyEvent.KEYCODE_PROG_RED -> {     // TiviMate's: red the favorite, green the categories, blue the settings
                showMenus.favoriteRow()
                return
            }
            KeyEvent.KEYCODE_PROG_GREEN -> {
                openCategories()
                return
            }
            KeyEvent.KEYCODE_PROG_BLUE -> {
                view.openSettings()
                return
            }
            KeyEvent.KEYCODE_PROG_YELLOW ->
                return
            else -> {
                if (gCol == 0) {    // OK on the logo: its choices (favorite, rename, renumber)
                    showMenus.heldOk(false)
                    return
                }
                val p = if (list != null && at >= 0) list[at] else null
                if (p != null && p.end <= now) {   // a program that's over: from the catch-up
                    if (!replayable(rows[gRow], p, now)) {
                        notices.flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
                        return
                    }
                    view.playCat = gCat
                    playPast(rows[gRow], p, Runnable { closeGuide() })      // left partway: Resume or From the start
                    return
                }
                val row = rows[gRow]
                if (p != null && p.start > now) {     // a show later on: remind, record, or the channel now
                    showMenus.laterMenu(row, p, Runnable {
                        view.playCat = gCat
                        live.play(row)
                        closeGuide()
                    })
                    return
                }
                view.playCat = gCat     // OK on a program: that channel, full screen
                live.play(row)
                closeGuide()
                return
            }
        }
        guideMoved()
    }

    /**
     * After the focus moved: never before what the row allows (now, or its catch-up), the time line following in
     * half-hour steps (not before the row's first half hour), the rows scrolled to it.
     */
    fun guideMoved() {
        val rows = guideChannels()
        if (rows.isEmpty()) return
        gRow = Math.min(gRow, rows.size - 1)
        val now = System.currentTimeMillis()
        val floor = guideShows.guideFloor(rows[gRow], now)
        if (gTime < floor) gTime = floor
        val firstHalf = floor - floor % HALF_HOUR
        while (gTime >= gStart + G_MINUTES.toLong() * 60_000L - HALF_HOUR) gStart += HALF_HOUR
        while (gTime < gStart && gStart > firstHalf) gStart -= HALF_HOUR
        if (gStart < firstHalf) gStart = firstHalf
        gTop = scroll(gRow, gTop, G_ROWS, rows.size)
        aimGuide(false)
        announceGuide()
    }

    /** A show's state, said after it: on now, a reminder or a recording set, recording now. */
    private fun states(c: Xtream.Channel, p: Xtream.Program): Array<String> {
        val ctx = context
        val now = System.currentTimeMillis()
        val on = p.start <= now && p.end > now
        return arrayOf(if (on) Ui.tr("agora", "on now") else "",
            if (LiveSchedule.has(ctx, LiveSchedule.REMIND, c.id, p.start)) Ui.tr("lembrete marcado", "reminder set") else "",
            if (LiveSchedule.has(ctx, LiveSchedule.RECORD, c.id, p.start)) Ui.tr("gravação marcada", "recording set") else "",
            if (on && LiveRecordings.recording(ctx, c.id, p.start)) Ui.tr("gravando", "recording") else "")
    }

    /** TalkBack reads the focused channel and program. */
    fun announceGuide() {
        val rows = guideChannels()
        if (gRow >= rows.size) return
        val channel = rows[gRow]
        val list = guideShows.programs(channel)
        val i = programAt(list, if (gCol == 1) gTime else System.currentTimeMillis())
        var text = view.spoken(channel)
        if (i >= 0) {
            val p = list!![i]
            text = LiveSpeech.show(Ui.time(p.start) + " – " + Ui.time(p.end), p.title, text, *states(channel, p))
        }
        LiveSpeech.say(view, text)
    }
}
