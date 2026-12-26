package com.glasslauncher.tv.live

import android.content.DialogInterface
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Calendar
import java.util.Date
import java.util.function.IntConsumer
import java.util.function.IntPredicate
import java.util.function.LongConsumer
import java.util.function.Supplier

/**
 * What's playing, over the video: the channel and the clock at the top; at the bottom LIVE (or CATCH-UP), the score and
 * what the stream is, the show's big title, its times, a bar across the width and round buttons at the
 * right of the title, and the channels' row at the foot (LiveRail). The rest is on cards (LivePlayerPanel, LivePlayerInfo) and, for settings, along the bottom (LivePlayerTray). A new channel only brings a small banner; near a show's end, a card says what's next. Every design
 * shares this layout: its colors, focus, corners and lettering are its own.
 * It slides up and fades in on a spring, one focus glides between the tabs, and it goes by itself a few seconds after
 * the last key (not while a past program is paused, or a card is open).
 * Measurements in a 1920×1080 space (k = width / 1920).
 */
internal class LiveOverlay(private val view: LiveView, private val live: Live) {
    companion object {
        /** Closed captions are on, but the channel sends none. */
        fun noCaptionsYet(): String = Ui.tr("Ainda não veio nenhuma legenda deste canal", "No captions have come from this channel yet")

        const val PLAY = 1
        const val LIVE = 4
        const val START_OVER = 5
        const val INFO = 6
        const val AUDIO = 8
        const val MOMENTS = 9
        const val SKIP_BACK = 11
        const val SKIP_AHEAD = 12
        const val MATCH = 13
        const val NEXT = 14
        const val RECORD = 15
        const val LAST = 16
        const val MORE = 17
        const val FAVORITE = 18
        const val SLEEP = 19
        const val MULTI = 20
        const val PICTURE = 21
        const val GUIDE = 22
        const val SPEED = 23
        const val SOURCE = 24
        /** What Source took the place of (the channels are always at the foot of the player), in what was saved. */
        private const val WAS_CHANNELS = 7
        /** What can be on the live bar (Player buttons), in its order there; what isn't is under More. */
        @JvmField val BAR = intArrayOf(START_OVER, RECORD, AUDIO, SOURCE, LAST, MATCH, MOMENTS, INFO, FAVORITE, SLEEP, PICTURE, MULTI, GUIDE)
        /** The settings along the bottom: their tiles, in order. */
        const val TRAY_CAPTIONS = 0
        const val TRAY_SOURCE = 2
        const val TRAY_PICTURE = 3
        const val TRAY_SLEEP = 4
        private val SIZES = arrayOf("S", "M", "L", "XL")

        const val BAR_DEFAULT = 1 shl START_OVER or (1 shl RECORD) or (1 shl AUDIO) or (1 shl SOURCE) or (1 shl LAST) or (1 shl MATCH)

        /** The buttons saved (a bit each), Source where Channels was. Pure. */
        @JvmStatic
        fun chosen(bits: Int): Int = if ((bits and (1 shl WAS_CHANNELS)) == 0) bits else bits and (1 shl WAS_CHANNELS).inv() or (1 shl SOURCE)

        /** The order saved ("5,15,8"): those known, once each, then the ones it hasn't. Pure. */
        @JvmStatic
        fun order(saved: String): IntArray {
            val o = IntArray(BAR.size)
            var n = 0
            for (s in saved.jsplit(",")) {
                for (b in BAR) {
                    if (s != b.toString() && !(b == SOURCE && s == WAS_CHANNELS.toString())) continue
                    var had = false
                    for (i in 0 until n) had = had or (o[i] == b)
                    if (!had) o[n++] = b
                }
            }
            for (b in BAR) {
                var had = false
                for (i in 0 until n) had = had or (o[i] == b)
                if (!had) o[n++] = b
            }
            return o
        }

        /** `row` of a past show (Back to live at its end) with Source and More before that, the ones there's room for. Pure. */
        @JvmStatic
        fun withMore(row0: IntArray, source: Boolean, width: Width, gap: Float, room: Float): IntArray {
            var row = row0
            var all = -gap
            for (b in row) all += width.of(b) + gap
            for (add in intArrayOf(SOURCE, MORE)) {
                if (add == SOURCE && (!source || all + width.of(SOURCE) + width.of(MORE) + 2 * gap > room)) continue
                if (all + width.of(add) + gap > room) continue
                all += width.of(add) + gap
                val with = Arrays.copyOf(row, row.size + 1)
                with[row.size] = row[row.size - 1]
                with[row.size - 1] = add
                row = with
            }
            return row
        }

        /** How much higher it all stands for the channel row; the round buttons. */
        private const val JOINED_LIFT = 188f
        private const val ROUND = 76f
        private const val ROUND_GAP = 16f
        private const val ROUND_ROOM = 960f
        const val JOIN_SCORE = 0
        const val JOIN_BUTTONS = 1
        const val JOIN_BAR = 2
        const val JOIN_ROW = 3

        /** Where ▲ ▼ go from [at]; the same place: nowhere. Pure. */
        @JvmStatic
        fun joinedStep(at: Int, down: Boolean, score: Boolean, bar: Boolean): Int = when {
            down && at == JOIN_SCORE -> JOIN_BUTTONS
            down && at == JOIN_BUTTONS -> if (bar) JOIN_BAR else JOIN_ROW
            down -> JOIN_ROW
            at == JOIN_ROW -> if (bar) JOIN_BAR else JOIN_BUTTONS
            at == JOIN_BAR -> JOIN_BUTTONS
            at == JOIN_BUTTONS && score -> JOIN_SCORE
            else -> at
        }

        /** A past show's lines stand this much higher: the skip's label goes between them and the bar. */
        private const val PAST_LIFT = 38f
        /** On a later show (◀ ▶ in the peek) it stays up longer, to read it (Back closes it). */
        private const val PEEK_LATER_MS = 20_000L
        private const val BRIEF_MS = 3500L
        private val X: Float get() = LiveTheme.edge()
        private val R: Float get() = LiveTheme.right()
        private const val GAP = 12f
        private const val TOP_Y = 668f
        private const val TITLE_Y = 748f
        private const val SUB_Y = 800f
        private const val BAR_Y = 880f
        private const val LABEL_Y = 920f
        private const val TAB_H = 64f
        private const val INK = 0xFF1C1C1E.toInt()
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val SCORE = 0xE6202A36.toInt()       // the score's pill: dark, the white numbers on it
        private const val MARK = 0xFFFFB340.toInt()        // a goal or a card on the bar

        private fun nowIndex(list: List<Xtream.Program>?): Int {
            if (list == null) return -1
            val now = System.currentTimeMillis()
            for (i in list.indices) if (list[i].start <= now && list[i].end > now) return i
            return -1
        }

        /** The live row: Play when there's no bar for that, those chosen (a bit each) that can, More. Pure. */
        @JvmStatic
        fun liveBar(chosen: Int, play: Boolean, can: IntPredicate): IntArray {
            return liveBar(BAR, chosen, play, can)
        }

        @JvmStatic
        fun liveBar(order: IntArray, chosen: Int, play: Boolean, can: IntPredicate): IntArray {
            val row = IntArray(BAR.size + 2)
            var n = 0
            if (play) row[n++] = PLAY
            for (b in order) if ((chosen and (1 shl b)) != 0 && can.test(b)) row[n++] = b
            row[n++] = MORE
            return Arrays.copyOf(row, n)
        }

        /** `row` (More at its end) without its last ones that don't fit in `room`. Pure. */
        @JvmStatic
        fun fit(row0: IntArray, width: Width, gap: Float, room: Float): IntArray {
            var row = row0
            var all = -gap
            for (b in row) all += width.of(b) + gap
            while (all > room && row.size > 1) {
                val at = row.size - 2
                all -= width.of(row[at]) + gap
                row[at] = row[at + 1]
                row = Arrays.copyOf(row, row.size - 1)
            }
            return row
        }

        /** The new bar's tabs: ◀ ▶ on the line skip, so there are none for that. Pure. */
        @JvmStatic
        fun pastTabs(next: Boolean, moments: Boolean, centre: Boolean): IntArray {
            val row = IntArray(6)
            var n = 0
            row[n++] = START_OVER
            if (next) row[n++] = NEXT
            if (centre) row[n++] = MATCH
            if (moments) row[n++] = MOMENTS
            row[n++] = AUDIO
            row[n++] = LIVE
            return Arrays.copyOf(row, n)
        }

        /** The row of tabs: a past show has its own, the skips first, Back to live at the far right. Pure. */
        @JvmStatic
        fun tabs(past: Boolean, canSeek: Boolean, channel: Boolean, moments: Boolean, archive: Boolean): IntArray {
            return tabs(past, canSeek, channel, moments, archive, false)
        }

        /** `centre`: the show is a match Match Centre can read. */
        @JvmStatic
        fun tabs(past: Boolean, canSeek: Boolean, channel: Boolean, moments: Boolean, archive: Boolean, centre: Boolean): IntArray {
            val row = IntArray(7)
            var n = 0
            if (past) {
                row[n++] = SKIP_BACK
                row[n++] = SKIP_AHEAD
                if (centre) row[n++] = MATCH
                if (moments) row[n++] = MOMENTS
                row[n++] = AUDIO
                row[n++] = LIVE
            } else {
                if (!canSeek && channel) row[n++] = PLAY       // no bar to press OK on
                row[n++] = INFO
                row[n++] = AUDIO
                if (centre) row[n++] = MATCH
                if (moments) row[n++] = MOMENTS
                if (archive) row[n++] = START_OVER
            }
            return Arrays.copyOf(row, n)
        }

        private const val ICON = 30f
        private const val ICON_ROOM = 46f

        /** A button's name (the settings' Player buttons too). */
        @JvmStatic
        fun barName(b: Int): String {
            return when (b) {
                INFO -> Ui.tr("Info", "Info")
                AUDIO -> Ui.tr("Áudio e legendas", "Audio & Subtitles")
                MOMENTS -> Ui.tr("Momentos", "Moments")
                MATCH -> Ui.tr("Partida", "Match")
                RECORD -> Ui.tr("Gravar", "Record")
                SOURCE -> Ui.tr("Fonte", "Source")
                LAST -> Ui.tr("Último canal", "Last channel")
                FAVORITE -> Ui.tr("Favorito", "Favorite")
                SLEEP -> Ui.tr("Timer para dormir", "Sleep timer")
                MULTI -> Ui.tr("Multivisão", "Multiview")
                PICTURE -> Ui.tr("Imagem", "Picture")
                GUIDE -> Ui.tr("Guia de TV", "TV guide")
                MORE -> Ui.tr("Mais", "More")
                else -> Ui.tr("Começar do início", "Start over")
            }
        }

        /** "Competition : Match" in its two parts ({"", title} when it isn't one). Pure. */
        @JvmStatic
        fun titleParts(title: String): Array<String> {
            var at = title.indexOf(" : ")
            if (at < 0) at = title.indexOf(": ")
            if (at <= 0) return arrayOf("", title)
            val kicker = title.substring(0, at).jtrim()
            val main = title.substring(title.indexOf(':', at) + 1).jtrim()
            if (main.isEmpty() || kicker.length > 60 || main.length < 4) return arrayOf("", title)
            return arrayOf(kicker, main)
        }

        /** How long until a banner shown at `shownAt` has had its time, and a little over. Pure. */
        @JvmStatic
        fun briefWake(shownAt: Long, now: Long): Long {
            return Math.max(0L, shownAt + BRIEF_MS - now) + 50
        }

        /** A place on the card's row after ◀ or ▶: the `tiles`, then its two buttons. Pure. */
        @JvmStatic
        fun cardMove(focus: Int, dir: Int, tiles: Int): Int {
            return Math.max(0, Math.min(tiles + 1, focus + dir))
        }

        /** The same place on the card's row once there are more `tiles`: a button stays that button. Pure. */
        @JvmStatic
        fun cardRefocus(focus: Int, had: Int, tiles: Int): Int {
            return if (focus >= had) focus - had + tiles else focus
        }

        private fun showKey(p: Xtream.Program): String {
            return p.start.toString() + "|" + p.title
        }

        /**
         * When a later show starts: "Starts in 25 min", "Starts in 1 h 5 min" (under 2 h), else the time ("Starts at
         * 3:00 AM" today, "Tomorrow  1:00 AM", "Sat  9:00 PM").
         */
        @JvmStatic
        fun startsIn(start: Long, now: Long): String {
            val `in` = Math.max(1L, Math.round((start - now) / 60_000.0))
            if (`in` < 60) return Ui.tr("Começa em ", "Starts in ") + `in` + Ui.min()
            if (`in` < 120) return Ui.tr("Começa em ", "Starts in ") + "1" + Ui.hr() + (if (`in` % 60 > 0) " " + `in` % 60 + Ui.min() else "")
            val a = Calendar.getInstance()
            val b = Calendar.getInstance()
            a.timeInMillis = now
            b.timeInMillis = start
            if (a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR))
                return Ui.tr("Começa às ", "Starts at ") + Ui.time(start)
            a.add(Calendar.DAY_OF_YEAR, 1)
            val tomorrow = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
            val day = if (tomorrow) Ui.tr("Amanhã", "Tomorrow") else SimpleDateFormat("EEE", Ui.locale()).format(Date(start))
            return day + "  " + Ui.time(start)
        }

        @JvmStatic
        fun pictureName(mode: Int): String {
            return if (mode == Live.ZOOM) Ui.tr("Ampliar", "Zoom") else if (mode == Live.STRETCH) Ui.tr("Esticar", "Stretch") else Ui.tr("Ajustar", "Fit")
        }
    }

    private val titleMarquee = Marquee()
    private var healthFor: Xtream.Channel? = null
    private var scoreFor: Xtream.Program? = null
    private var scoreTitle = ""
    private var scoreLine: String? = null
    private var scoreAt: Long = 0
    private var healthAt: Long = 0
    private var unstable = false
    private var ratedFor: Xtream.Program? = null
    private var ratedAge = -1
    private var ratedAt: Long = 0
    private val appear = Spring.enter()
    private val focusX = Spring.select()
    private val focusW = Spring.select(120f)
    private val buttons = IntArray(18)
    private var count = 0
    private var focus = 0
    /** The first tab at the row's right end (Start over, Back to live), `count` for none. */
    private var rightFrom = 0
    /** Just tuned: the small banner, not the whole overlay. */
    private var brief = false
    private val panel: LivePlayerPanel = LivePlayerPanel(view)
    private val tray: LivePlayerTray = LivePlayerTray(view)
    /** The settings came up by themselves (a button of the remote's, not the bar's): Back goes to the picture. */
    private var trayAlone = false
    private var trayFor: Int? = null      // the channel they were opened on
    private val moments: LivePlayerMoments = LivePlayerMoments(view)
    private val centre: LivePlayerMatch = LivePlayerMatch(view)
    private val info: LivePlayerInfo = LivePlayerInfo(view)
    private val rail: LiveRail = LiveRail(view, live)
    /** The match the show is (LiveMoments), found by its title; which show was asked to show it. */
    private var match: LiveMoments.Match? = null
    private var matchFor: Xtream.Program? = null
    private var matchAt: Long = 0
    private var revealed = ""
    private lateinit var bubble: Paint
    private lateinit var thumbTime: Paint
    /** Up next: the show (null: none, or not live); its bell. */
    private var upNext: Xtream.Program? = null
    private var upNextBell = false
    private var upNextAt: Long = 0
    /** As of the last rebuild: whether the show's being recorded, the channel a favorite. */
    private var recNow = false
    private var favNow = false
    /** On the Score hidden button, above the bar. */
    private var onScore = false
    /** A stand-in match (the test broadcast's), instead of ESPN's. */
    private var testMatch: LiveMoments.Match? = null
    /** The Up next card: the show it's for, the show it was closed on, what else starts then; the check's running. */
    private var cardFor: Xtream.Program? = null
    private var cardClosed = ""

    /** Another show starting then: where it's on, and why it's offered. */
    private class Also(@JvmField val channel: Xtream.Channel, @JvmField val title: String?, @JvmField val why: String)

    private val alsoOn = ArrayList<Also>()
    /** On the card: the tiles, then Stay here, then What else is on. */
    private var cardFocus = 0
    /** The card as if a show were ending (the test broadcast's). */
    private var testCard = false
    private lateinit var cardShade: Shader
    private lateinit var alsoHead: Paint
    private lateinit var alsoWhy: Paint
    private lateinit var alsoTitle: Paint
    private lateinit var cardButton: Paint
    private lateinit var cardMeta: Paint
    private var checking = false
    private var lastKey: Long = 0
    /** Showing; and its buttons taking keys (shown by OK: not just after a channel changed). */
    private var showing = false
    private var armed = false
    /** The focus on the progress bar (◀ ▶ seek there; ↓ goes to the buttons, ↑ back), not on a button. */
    private var onBar = false
    /** Another channel's info (↑ ↓ while watching, TiviMate's way): OK tunes it; null for what's playing. */
    private var peek: Xtream.Channel? = null
    /** In the peek (Sky's mini guide): how many shows after the one on now it shows (◀ ▶), 0 the one on now. */
    private var peekAhead = 0

    private var k = 1f
    private var w = 0
    private var h = 0
    private lateinit var title: Paint
    private lateinit var meta: Paint
    private lateinit var small: Paint
    private lateinit var badge: Paint
    private lateinit var clockPaint: Paint
    private lateinit var fill: Paint
    private lateinit var glow: Paint
    private lateinit var cardTitle: Paint
    private val fit = TextPaint()
    private lateinit var topShade: Shader
    private lateinit var bottomShade: Shader
    private val r = RectF()
    private val box = RectF()
    private lateinit var stroke: Paint

    fun size(scale: Float, width: Int, height: Int) {
        k = scale
        w = width
        h = height
        panel.size(scale, width, height)
        tray.size(scale, width, height)
        moments.size(scale)
        centre.size(scale)
        info.size(scale, width, height)
        rail.size(scale)
        if (!checking) {
            checking = true
            view.postDelayed(check, 5000)
        }
        title = Ui.text(Ui.displaySemibold, 72 * k, WHITE)
        cardTitle = Ui.text(Ui.displaySemibold, 42 * k, WHITE)
        // Glassio 3: the words stay readable over the brightest picture (with the stronger shade below).
        // Every design: solid white on a dark fade, each word with a soft shadow, to read over the brightest picture.
        meta = Ui.text(Ui.medium, 30 * k, 0xFFFFFFFF.toInt())
        small = Ui.text(Ui.medium, 26 * k, 0xFFFFFFFF.toInt())
        title.letterSpacing = 0.008f
        title.setShadowLayer(10 * k, 0f, 3 * k, 0xB3000000.toInt())
        meta.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        small.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        badge = Ui.text(Ui.semibold, 22 * k, 0xFFFFFFFF.toInt())
        badge.letterSpacing = 0.04f
        bubble = Ui.text(Ui.semibold, 26 * k, INK)
        thumbTime = Ui.numbers(Ui.semibold, 26 * k, 0xFFFFFFFF.toInt())
        thumbTime.textAlign = Paint.Align.CENTER
        thumbTime.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        clockPaint = Ui.numbers(Ui.displaySemibold, 46 * k, WHITE)
        clockPaint.textAlign = Paint.Align.RIGHT
        clockPaint.setShadowLayer(8 * k, 0f, 2 * k, 0xCC000000.toInt())
        fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.color = WHITE
        stroke = Paint(Paint.ANTI_ALIAS_FLAG)
        stroke.style = Paint.Style.STROKE
        stroke.strokeCap = Paint.Cap.ROUND
        topShade = LinearGradient(0f, 0f, 0f, 240 * k, 0xD9000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        cardShade = LinearGradient(0f, 480 * k, 0f, h.toFloat(), intArrayOf(0x00000000, 0xB8000000.toInt(), 0xEB000000.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        alsoHead = Ui.text(Ui.semibold, 26 * k, WHITE)
        alsoHead.setShadowLayer(7 * k, 0f, 2 * k, 0xCC000000.toInt())
        alsoWhy = Ui.text(Ui.semibold, 22 * k, WHITE)
        alsoTitle = Ui.text(Ui.semibold, 26 * k, WHITE)
        cardButton = Ui.text(Ui.semibold, 26 * k, WHITE)
        cardButton.textAlign = Paint.Align.CENTER
        cardMeta = Ui.text(Ui.medium, 25 * k, 0xFFFFFFFF.toInt())
        // The fade under the text, into the style's own background (black for Glassio's).
        val base = LiveTheme.bg and 0x00FFFFFF
        // Dark well before the pills start (about y 640), nearly solid under the tabs.
        bottomShade = LinearGradient(0f, 480 * k, 0f, h.toFloat(),
            intArrayOf(base, 0xE6000000.toInt() or base, 0xF5000000.toInt() or base, 0xFC000000.toInt() or base),
            floatArrayOf(0f, 0.25f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }

    // MARK: - Showing

    /**
     * Shows it (or keeps it up) for a few more seconds, its buttons for what's playing now. `user`: asked for (OK), so
     * the buttons take keys at once; shown by itself (a new channel), the first OK or ◀ ▶ only brings the focus.
     */
    fun show(user: Boolean) {
        peek = null
        val wasBrief = brief
        brief = false
        rebuild()
        if (wasBrief) {        // from the small banner: as if it had just come up
            showing = false
        }
        if (!showing) {
            tray.close()        // still going away
            focus = if (count > 1 && (buttons[1] == SKIP_AHEAD || buttons[0] == RECORD)) 1 else 0      // never on Record: an OK too many
            if (newBar() && count > 1 && buttons[1] == NEXT) focus = 1       // not on Start over: a ▼ OK too many would lose the place
            focusX.snap(buttonX(focus))
            focusW.snap(buttonW(focus))
            armed = user
            onBar = user && view.canSeek() && LiveOptions.okOnBar(live)     // OK: the focus on the bar first (YouTube's, Apple TV's)
        } else if (user && !armed) {
            armed = true
            onBar = view.canSeek() && LiveOptions.okOnBar(live)
        }
        showing = true
        appear.target = 1f
        lastKey = SystemClock.uptimeMillis()
        view.invalidate()
    }

    /** Just tuned: the small banner for a moment; the whole overlay stays if it's up and in use. */
    fun brief() {
        if (tray.open() && live.playing()?.id != trayFor) leaveTray()       // its settings were the last channel's
        if (showing && !brief) {
            show(false)
            return
        }
        peek = null
        brief = true
        armed = false
        showing = true
        appear.target = 1f
        lastKey = SystemClock.uptimeMillis()
        view.invalidate()
    }

    /** The buttons again (the tracks changed), without keeping it up longer. */
    fun refresh() {
        if (!showing) return
        rebuild()
        view.invalidate()
    }

    /** Shows `ch`'s info (on now, next), without its buttons, for a few seconds: OK tunes it. */
    fun peek(ch: Xtream.Channel?) {
        peek = ch
        brief = false
        peekAhead = 0
        armed = false
        showing = true
        appear.target = 1f
        lastKey = SystemClock.uptimeMillis()
        view.invalidate()
    }

    /** ◀ ▶ in the peek: the channel's later shows (back to the one on now); false when there are none that way. */
    fun peekStep(dir: Int): Boolean {
        if (!showing || peek == null) return false
        val list = view.guideShows.programsOf(peek!!)
        val now = nowIndex(list)
        if (now < 0) return false
        val to = Math.max(0, Math.min(list!!.size - 1 - now, peekAhead + dir))
        lastKey = SystemClock.uptimeMillis()
        if (to == peekAhead) return false
        peekAhead = to
        val p = list[now + to]
        LiveSpeech.say(view, Ui.time(p.start) + ", " + p.title)
        view.invalidate()
        return true
    }

    /** The show the peek is on (on now, or a later one with ◀ ▶), or null. */
    fun peekProgram(): Xtream.Program? {
        return if (showing) peekShow() else null
    }

    /** The peek's show, also while it fades out (what's drawn until it's gone). */
    private fun peekShow(): Xtream.Program? {
        if (peek == null) return null
        val list = view.guideShows.programsOf(peek!!)
        val now = nowIndex(list)
        return if (now < 0 || now + peekAhead >= list!!.size) null else list[now + peekAhead]
    }

    /** The channel shown instead of what's playing (↑ ↓), or null. */
    fun peeking(): Xtream.Channel? {
        return if (showing) peek else null
    }

    /** Its buttons take keys (OK brought it). */
    fun armed(): Boolean {
        return showing && armed && peek == null
    }

    fun hide() {
        // The peek stays until it has faded out (step): cleared now, the fade showed what's playing instead, its
        // buttons and all, turning see-through over the show you were reading.
        showing = false
        appear.target = 0f
        panel.close()          // (the settings stay as they are while they go: the bar would show in their place)
        moments.close()
        centre.close()
        info.close()
        rail.close()
        onScore = false
        view.invalidate()
    }

    /** Back: an open card or the rail closes, back to the tabs; else it all goes. */
    fun back() {
        lastKey = SystemClock.uptimeMillis()
        if (tray.open()) {
            if (trayAlone) hide() else tray.close()
        } else if (panel.open()) panel.close()
        else if (moments.open()) moments.close()
        else if (centre.open()) centre.close()
        else if (info.open()) info.close()
        else if (rail.open()) rail.close()
        else hide()
        view.invalidate()
    }

    /** Live TV left, or another channel on: the settings don't wait there for the next time. */
    fun leaveTray() {
        if (!tray.open()) return
        tray.close()
        if (!trayAlone) return
        showing = false
        appear.snap(0f)
        view.invalidate()
    }

    fun visible(): Boolean {
        return showing
    }

    /** The whole overlay is up (not the small banner): what's over the video moves up out of its way. */
    fun tall(): Boolean {
        return showing && !brief
    }

    fun step(dt: Float): Boolean {
        val hold = if (brief) BRIEF_MS else if (peek != null && peekAhead > 0) PEEK_LATER_MS else LiveOptions.playerStays(live) * 1000L
        val paused = !brief && (live.catchup() != null || live.shifted()) && live.paused()
        if (showing && SystemClock.uptimeMillis() - lastKey > hold && !paused && !tray.open() && !panel.open() && !moments.open() && !centre.open() && !info.open() && !rail.open()) hide()
        live.setSmall(showing && panel.open() && LiveOptions.smallPicture(live))
        if (brief && showing && view.tuningNow()) {     // its name is in the middle meanwhile
            if (LiveOptions.tuneCard(live)) lastKey = SystemClock.uptimeMillis()
            else hide()
        }
        if (joined()) {
            val up = if (armed || rail.open()) 1f else 0f
            if (up > 0 && rise.target != up) rail.ready()
            rise.target = up
            if (appear.value <= 0.004f) rise.snap(up)
        }
        val moving = appear.step(dt) or rise.step(dt) or focusX.step(dt) or focusW.step(dt) or panel.step(dt) or tray.step(dt) or moments.step(dt) or centre.step(dt) or info.step(dt) or rail.step(dt)
        if (!showing && !moving && appear.value <= 0.004f) {     // gone (settled, not on a bounce): the peek with it
            peek = null
            peekAhead = 0
            brief = false
            tray.close()
        }
        return moving
    }

    /** The tabs for what's playing, then at the right end Start over, or Back to live on a past program. */
    private fun rebuild() {
        val ch = live.playing()
        val hasMoments = match != null && !match!!.moments.isEmpty()
        val hasCentre = match != null && !match!!.event.isEmpty() && LiveOptions.matchCentre(live)
        var row: IntArray? = if (newBar()) pastTabs(live.hasFollowing(), hasMoments, hasCentre)
            else if (live.catchup() != null || live.shifted()) tabs(true, view.canSeek(), ch != null, hasMoments, ch != null && ch.archive > 0, hasCentre)
            else null
        recNow = view.recordingNow()
        favNow = ch != null && Xtream.isFavorite(view.lineup(), ch.id)
        if (row == null) row = fit(liveBar(LiveOptions.playerOrder(live), LiveOptions.playerButtons(live), !view.canSeek() && ch != null, IntPredicate { can(it) }), Width { widthOf(it) }, if (joined()) ROUND_GAP else GAP, if (joined()) ROUND_ROOM else R - X)
        else {
            if (live.shifted() && LiveOptions.catchUpSpeed(live) != LiveOptions.SPEED_OFF && (live.canSpeed() || live.speeding())) {
                val with = IntArray(row.size + 1)       // after the skips
                System.arraycopy(row, 0, with, 0, 2)
                with[2] = SPEED
                System.arraycopy(row, 2, with, 3, row.size - 2)
                row = with
            }
            if (LiveOptions.pastButtons(live)) row = withMore(row, can(SOURCE), Width { widthOf(it) }, if (joined()) ROUND_GAP else GAP, if (joined()) ROUND_ROOM else R - X)
        }
        val was = if (count > 0) buttons[focus] else 0
        count = row.size
        rightFrom = count
        for (i in 0 until count) {
            buttons[i] = row[i]
            if (row[i] == LIVE) rightFrom = i      // at the far right
        }
        for (i in 0 until count) if (buttons[i] == was) focus = i       // the same one, wherever it is now
        // The focus goes where its tab is now (the row changes between live and a past program).
        focus = Math.min(focus, count - 1)
        if (buttons[focus] == RECORD && was != RECORD && count > 1) focus = if (focus == 0) 1 else focus - 1      // never left on Record: an OK too many
        focusX.target = buttonX(focus)
        focusW.target = buttonW(focus)
    }

    /** Whether button `b` does anything on what's playing live. */
    private fun can(b: Int): Boolean {
        val ch = live.playing() ?: return false
        return when (b) {
            START_OVER -> ch.archive > 0
            RECORD -> view.recordable() != null
            LAST -> live.previous() != null && live.previous()!!.id != ch.id
            SOURCE -> live.sources() != null
            MATCH -> match != null && !match!!.event.isEmpty() && LiveOptions.matchCentre(live)
            MOMENTS -> match != null && !match!!.moments.isEmpty()
            else -> true
        }
    }

    fun interface Width {
        fun of(button: Int): Float
    }

    /** A past show or a recording, with the new bar (Catch-up player bar). */
    private fun newBar(): Boolean {
        return live.catchup() != null && !live.shifted() && LiveOptions.catchupBar(live)
    }

    private fun buttonW(i: Int): Float {
        return pillWidth(i)
    }

    private fun buttonX(i: Int): Float {
        val joined = joined()
        if (joined || i >= rightFrom) {
            val gap = if (joined) ROUND_GAP else GAP
            var x = if (joined) R else R
            for (j in count - 1 downTo i) x -= buttonW(j) + (if (j < count - 1) gap else 0f)
            return x
        }
        var x = X
        for (j in 0 until i) x += buttonW(j) + GAP
        return x
    }

    private var pillText: Paint? = null

    /**
     * In every look: the buttons round, at the right of the show's name; the progress line under both; under it the
     * channel row, once the buttons take keys. All of it rises for the row ([rise], 0..1).
     */
    private fun joined(): Boolean = peek == null
    private val rise = Spring.select()

    /** A tab's width in the 1920 space: its longest name, so it doesn't change size as it changes state. */
    private fun pillWidth(i: Int): Float {
        return widthOf(buttons[i])
    }

    private fun widthOf(b: Int): Float {
        if (joined() && !icon(b).isEmpty()) return ROUND
        if (pillText == null) pillText = Ui.text(Ui.semibold, 29f, WHITE)
        pillText!!.textSize = 29f
        var wd = pillText!!.measureText(name(b, false))
        if (b == PLAY) wd = Math.max(wd, pillText!!.measureText(name(PLAY, true)))
        return wd + 56 + (if (icon(b).isEmpty()) 0f else ICON_ROOM)
    }

    /** Its picture, "" for none ("…": More's dots). */
    private fun icon(b: Int): String {
        return when (b) {
            INFO -> "info"
            SOURCE -> "tune"
            AUDIO -> "captions"
            MOMENTS -> "sparkles"
            MATCH -> "trophy"
            NEXT -> "chevron_right"
            LIVE -> "live_tv"
            RECORD -> if (recNow) "stop" else "record"
            LAST -> "swap"
            FAVORITE -> if (favNow) "heart_off" else "heart"
            SLEEP -> "bedtime"
            MULTI -> "multiview"
            PICTURE -> "tv"
            GUIDE -> "guide"
            START_OVER -> "start_over"
            MORE -> "…"
            SPEED -> "timer"
            else -> ""
        }
    }

    /** A tab's name ([other]: its other state, for measuring). */
    private fun name(b: Int, other: Boolean): String {
        return when (b) {
            RECORD -> if (recNow) Ui.tr("Parar de gravar", "Stop recording") else barName(b)
            NEXT -> Ui.tr("Próximo programa", "Next show")
            SKIP_BACK -> "◀ " + (if (live.minuteSkips()) "1 min" else "10 s")
            SKIP_AHEAD -> (if (live.minuteSkips()) "1 min" else "30 s") + " ▶"
            PLAY -> if (live.paused() != other) Ui.tr("Continuar", "Play") else Ui.tr("Pausar", "Pause")
            LIVE -> if (live.shifted()) Ui.tr("Ir ao vivo", "Go live") else Ui.tr("Voltar ao vivo", "Back to live")
            SPEED -> if (live.speeding()) Ui.tr("Velocidade normal", "Normal speed") else Ui.tr("Alcançar a 1,25×", "Catch up at 1.25×")
            else -> barName(b)
        }
    }

    // MARK: - Drawing

    /** True while it moves (and, while it shows, the clock and the progress do: a redraw each second). */
    fun draw(c: Canvas, up: Long): Boolean {
        val now = System.currentTimeMillis()
        val a = Ui.clamp(appear.value)
        if (a <= 0.004f) {
            drawUpNext(c, now)
            return false
        }
        val other = peek
        if (other != null) {
            upNext = null
            drawPeek(c, other, now, a)
            return false
        }
        val ch: Xtream.Channel = live.playing() ?: return false
        val past: Xtream.Program? = live.catchup()
        val behind = live.shifted()     // live TV paused, or playing behind
        val list: List<Xtream.Program>? = view.guideShows.programsOf(ch)
        var onNow: Xtream.Program? = null
        var next: Xtream.Program? = null
        if (list != null) {
            for (i in list.indices) {
                val p = list[i]
                if (p.start <= now && p.end > now) {
                    onNow = p
                    if (i + 1 < list.size) next = list[i + 1]
                }
            }
        }
        val shown: Xtream.Program? = past ?: onNow
        val plain = past == null && !behind
        // A long title on two lines (a match's competition above it, smaller), everything above it that much higher.
        val head: String? = if (shown == null || shown.title.isEmpty()) ch.name else shown.title
        var extra = 0f
        if (LiveOptions.titleLines(live)) {
            titleLayout(head!!)
            extra = titleExtra
        } else {
            titleLines = null
        }
        if ((if (plain) next else null) !== upNext) {
            upNext = if (plain) next else null
            upNextAt = 0
        }
        val joined = joined()
        val lift = if (joined) JOINED_LIFT * k * Ui.clamp(rise.value) else 0f
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        if (brief) {
            if (!view.tuningNow()) drawBrief(c, ch, shown, past != null, now, (1 - a) * (1 - a))
            c.restoreToCount(save)
            // Only a frame looks at the clock (step), and once the picture's on nothing else may ask for one.
            if (showing) view.postInvalidateDelayed(briefWake(lastKey, SystemClock.uptimeMillis()))
            return false
        }
        if (tray.open()) {        // the picture stays clear above them
            tray.draw(c)
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        if (info.open() && !panel.open()) {
            info.draw(c)
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        if (panel.open()) {        // the video stays clear beside the card (Info's More: Info is back when it closes)
            panel.draw(c)
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        if (centre.open()) {        // the top of the picture stays clear
            shade(c, bottomShade, 0f, 240 * k, w.toFloat(), h.toFloat())
            centre.draw(c)
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        if (moments.open()) {       // the picture stays clear above them
            shade(c, bottomShade, 0f, 480 * k, w.toFloat(), h.toFloat())
            val length = if (past != null) live.length() else if (onNow != null) onNow.end - onNow.start else 0L
            val at = if (past != null) live.position() else if (onNow != null) now - onNow.start - (if (behind) live.behind() else 0L) else 0L
            moments.draw(c, if (length > 0) Ui.clamp(at / length.toFloat()) else 0f, length)
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        if (past == null) shade(c, topShade, 0f, 0f, w.toFloat(), 240 * k)
        c.translate(0f, -lift - extra)
        shade(c, bottomShade, 0f, 480 * k, w.toFloat(), h + lift + extra)
        c.translate(0f, lift + extra)
        if (past == null) drawTop(c, ch, now)
        // Only as the buttons take keys: the bar shown by itself keeps its times and Up next there.
        if (joined) rail.drawUnder(c, Ui.clamp(rise.value))
        c.translate(0f, (1 - a) * (1 - a) * 60 * k - lift)

        // LIVE (or what it is instead), the score, then what the stream is.
        val raise = if (past != null) PAST_LIFT else 0f
        var x = X * k
        val y = (TOP_Y - raise) * k - extra
        var pill = if (past == null) Ui.tr("AO VIVO", "LIVE") else if (live.recorded()) Ui.tr("GRAVADO", "RECORDED") else Ui.tr("REPRISE", "CATCH-UP")
        if (live.paused()) pill = Ui.tr("PAUSADO", "PAUSED")
        else if (behind) pill = Ui.tr("ATRASADO", "BEHIND") + " −" + LiveView.clock(live.behind())
        val lit = past == null && !behind && !live.paused()
        x = drawPill(c, pill, x, y, if (lit) LiveTheme.accent else if (past != null) LiveTheme.tile else (LiveTheme.text and 0x00FFFFFF) or 0x59000000,
            if (past != null && !lit) LiveTheme.ink else 0xFFFFFFFF.toInt(), true) + 16 * k
        if (past != null) {        // when it was, and where
            val `when` = LiveCatchup.dayName(past.start, now) + (if (newBar()) " " + Ui.time(past.start) else "") + "  ·  " + view.nameWithCountry(ch)
            Marquee.line(c, `when`, x, y, 760 * k, small, k)
            x += Math.min(760 * k, small.measureText(`when`)) + 16 * k
        }
        if (past == null) {     // the channel, its logo first, on the same line
            val mid = y - Ui.halfCap(meta)
            box.set(x, mid - 22 * k, x + 78 * k, mid + 22 * k)
            view.drawLogoBare(c, ch, box, 1f, false, true)
            x += 78 * k + 14 * k
            x = drawNameAndTag(c, (if (ch.num > 0) ch.num.toString() + "  " else "") + view.nameOf(ch), view.tagOf(ch), if (LiveOptions.streamLine(live)) "" else view.badgeOf(ch), x, y, 760 * k) + 20 * k
        }
        // A followed team's match on live: its score (Live scores), looked up again every second.
        if (shown !== scoreFor || up - scoreAt > 1000) {
            if (shown !== scoreFor) scoreTitle = if (shown == null) "" else Xtream.fold(shown.title)
            scoreFor = shown
            scoreAt = up
            val s = if (past == null && LiveOptions.scores(live)) LiveScores.get(live).forTitle(scoreTitle) else null
            scoreLine = if (s == null || s.state == "pre") null else s.line()
        }
        if (shown !== matchFor || up - matchAt > 5000) {        // the match this show is, for Moments
            val changed = shown !== matchFor
            matchFor = shown
            matchAt = up
            val found = if (testMatch != null) testMatch else LiveMoments.get(live, shown, Runnable {
                    view.post {
                        matchAt = 0        // found: looked at on the next frame, not in five seconds
                        refresh()
                    }
                })
            if (found !== match || changed) {
                match = found
                rebuild()
            }
        }
        val hidden = matchHidden(shown, past != null)
        val m = match
        if (past != null && m != null) {       // a button: OK shows it, and hides it again
            val on = armed() && onScore
            x = drawPill(c, if (hidden) Ui.tr("Placar escondido", "Score hidden") else m.result() + " · FT", x, y,
                if (on) LiveTheme.tile else SCORE, if (on) LiveTheme.ink else 0xFFFFFFFF.toInt(), true) + 14 * k
        } else if (scoreLine != null) {
            x = drawPill(c, scoreLine!!, x, y, SCORE, true) + 14 * k
        }
        if (shown !== ratedFor || (ratedAge < 0 && up - ratedAt > 2000)) {     // its rating: the guide's, else TMDB's
            ratedFor = shown
            ratedAt = up
            ratedAge = LiveTmdb.rating(live, shown, null)
        }
        if (past == null && (ratedAge > 0 || ratedAge == LiveRating.NONE && shown != null && live.lockAge() > 0)) {
            x = drawPill(c, LiveRating.label(ratedAge, true), x, y, if (LiveBadge.inLook) LiveTheme.tile or 0xFF000000.toInt() else LiveTheme.chip(),
                if (LiveBadge.inLook) LiveTheme.ink else 0xFFFFFFFF.toInt(), false) + 10 * k     // "12+"; "No rating" under the lock
        }
        // Trouble first (it matters more than the quality tags), then the tags that fit.
        if (ch !== healthFor || up - healthAt > 3000) {
            healthFor = ch
            healthAt = up
            unstable = ch.id > 0 && LiveHealth.recent(live, ch.id, 10 * 60_000L) > 0
        }
        if (unstable) x = drawPill(c, Ui.tr("INSTÁVEL", "UNSTABLE"), x, y, 0xCCC77800.toInt(), false) + 10 * k
        if (past == null && LiveOptions.streamDetails(live) == LiveOptions.DETAILS_BADGES) {        // what the stream is: the badge set's pictures (Stream badges), else in words
            if (LiveOptions.streamBadgePictures(live)) {
                var bx = x + 2 * k
                val mid = y - Ui.halfCap(small)
                val bh = 36 * k
                for (t in live.streamTags()) {
                    var tw = LiveBadgeArt.width(live, t, bh, k, Runnable { view.postInvalidate() })
                    if (tw < 0 && t.words!!.isEmpty()) continue
                    if (tw < 0) tw = LiveBadgeArt.wordsWidth(t.words, bh)
                    if (bx + tw > (if (joined) buttonX(0) - 40 else R) * k) break        // the ones that fit, in order
                    // No picture for it (the frame rate), or not here yet: its words on the same white tag.
                    if (LiveBadgeArt.draw(live, c, t, bx, mid, bh, k, Runnable { view.postInvalidate() }) < 0) LiveBadgeArt.wordsTag(live, c, t.words, bx, mid, bh, k)
                    bx += tw + 12 * k
                }
            } else {
                val tech = TextUtils.join("  ·  ", live.badges())
                if (x + small.measureText(tech) <= (if (joined) buttonX(0) - 40 else R) * k) c.drawText(tech, x + 2 * k, y, small)
            }
        }

        // What TMDB knows of the show: IMDb's rating, a picture (asked for once; a redraw when it comes).
        val known = if (shown == null) null else LiveTmdb.of(live, shown, Runnable { view.postInvalidate() })
        val textR = if (joined) buttonX(0) - 40 else R
        // The show's title, big (its words, not its logo): on two lines, or scrolling across.
        if (titleLines != null) drawTitle(c, (TITLE_Y - raise) * k)
        else titleMarquee.draw(c, head, X * k, (TITLE_Y - raise) * k, (textR - X) * k, title, k)

        // How far it is: the show on now, or the past show's position.
        var f = 0f
        var at: Long = 0
        var length: Long = 0
        var base = Long.MIN_VALUE
        var rightText = ""
        var startText = ""
        var endText = ""
        if (past != null) {
            at = live.position()
            length = live.length()
            f = if (length > 0) Ui.clamp(at / length.toFloat()) else 0f
            rightText = (Math.max(0L, at) / 60_000).toString() + Ui.tr(" min vistos", " min in") + "  ·  " + LiveView.minutesLeft(Math.max(0L, (length - at) / 60_000).toInt())
            if (newBar()) {      // on the line's two ends instead; paused, when it would end
                rightText = if (live.paused() && length > at) Ui.tr("Termina às ", "Ends ") + Ui.time(now + length - at) +
                    Ui.tr(" se continuar agora", " if you resume now") else ""
            } else {
                startText = Ui.time(past.start)
                endText = Ui.time(past.end)
            }
        } else if (behind) {        // the buffer from its oldest to now; how far behind live
            at = live.position()
            length = live.length()
            f = if (length > 0) Ui.clamp(at / length.toFloat()) else 0f
            rightText = if (live.paused() && live.behind() < 2000) Ui.tr("Pausado", "Paused") else ""      // how far behind: on its pill
            if (live.speeding()) rightText += (if (rightText.isEmpty()) "" else "  ·  ") + Ui.tr("ao vivo de novo em ", "live again in ") + Math.max(1, Math.round(live.behind() * 4 / 60_000f)) + Ui.min()
            if (onNow != null && live.rolling() && now - length >= onNow.start - 15_000_000L && now - live.behind() >= onNow.start) {
                base = now - length - onNow.start      // the buffer's start, in the show
                at = now - live.behind() - onNow.start
                length = onNow.end - onNow.start
                f = Ui.clamp(at / Math.max(1L, length).toFloat())
                startText = Ui.time(onNow.start)
                endText = Ui.time(onNow.end)
            }
        } else if (onNow != null) {
            f = Ui.clamp((now - onNow.start) / (onNow.end - onNow.start).toFloat())
            rightText = LiveView.minutesLeft(Math.max(1L, Math.round((onNow.end - now) / 60_000.0)).toInt())
            startText = Ui.time(onNow.start)
            endText = Ui.time(onNow.end)
            at = now - onNow.start
            length = onNow.end - onNow.start
        }

        // Under the title: the episode, the times, how long is left.
        val ep = LiveEpisode.of(live, shown, true, Runnable { view.postInvalidate() })
        val sub = StringBuilder()
        if (ep != null && !ep.label().isEmpty()) sub.append(ep.label())
        if (shown != null && past == null) sub.append(if (sub.length > 0) "  ·  " else "").append(Ui.time(shown.start)).append(" – ").append(Ui.time(shown.end))
        if (!rightText.isEmpty()) sub.append(if (sub.length > 0) "  ·  " else "").append(rightText)
        if (past == null && LiveOptions.streamDetails(live) == LiveOptions.DETAILS_WORDS && !live.badges().isEmpty()) {
            sub.append(if (sub.length > 0) "  ·  " else "").append(TextUtils.join(" · ", live.badges()))
        }
        var subX = X * k
        if (known != null && !known.imdb.isEmpty()) subX = LiveShowPage.drawImdb(c, known.imdb, subX, (SUB_Y - raise) * k, meta.textSize * 0.9f, k) + 18 * k
        Marquee.line(c, sub.toString(), subX, (SUB_Y - raise) * k, textR * k - subX, meta, k, true)

        // The bar, its marks, the place in it, and where stacked skips will land.
        var target = live.skipTarget()
        if (target >= 0) {      // while skips are stacked the thumb stays where it is; the ring goes
            at = live.skipStart()
            if (base != Long.MIN_VALUE) {
                at = Math.max(0L, at + base)
                target = Math.max(0L, target + base)
            }
            f = if (length > 0) Ui.clamp(at / length.toFloat()) else 0f
        }
        val barY = BAR_Y * k
        var barL = X * k
        var barR = R * k
        val fresh = past != null && newBar()
        if (fresh) {        // the time gone, the line, the time left (where the skips will land, as they're pressed)
            val gone = LiveView.clock(at)
            val remains = "−" + LiveView.clock(Math.max(0L, length - (if (target >= 0) target else at)))
            val sideW = thumbTime.measureText(if (length >= 3600_000L) "−0:00:00" else "−00:00") + 28 * k
            val was = thumbTime.textAlign
            thumbTime.textAlign = Paint.Align.LEFT
            c.drawText(gone, barL, barY + Ui.halfCap(thumbTime), thumbTime)
            thumbTime.textAlign = Paint.Align.RIGHT
            c.drawText(remains, barR, barY + Ui.halfCap(thumbTime), thumbTime)
            thumbTime.textAlign = was
            barL += sideW
            barR -= sideW
        }
        val line = plain || base != Long.MIN_VALUE
        val rewind = if (line && onNow != null) view.rewindFrom(ch, onNow, now) else 0L
        val buffer = if (line && onNow != null) view.bufferFrom(now) else 0L
        val focused = armed() && onBar && !(joined && rail.open())
        val half = 5 * k
        fill.color = 0x42F5F5F7
        c.drawRoundRect(barL, barY - half, barR, barY + half, half, half, fill)
        if (past != null || behind || onNow != null) {
            val end = barL + (barR - barL) * f
            // Live, when ◀ doesn't go back to its start: the part before fainter.
            var from = if (rewind > 0 && onNow != null && length > 0) Math.min(end, barL + (barR - barL) * Ui.clamp((rewind - onNow.start) / length.toFloat())) else barL
            if (from > barL + 2 * half) {
                fill.color = 0x59F5F5F7
                c.drawRoundRect(barL, barY - half, end, barY + half, half, half, fill)
            }
            val kept = if (buffer > 0 && rewind > 0 && length > 0) Math.min(end, barL + (barR - barL) * Ui.clamp((buffer - onNow!!.start) / length.toFloat())) else from
            if (kept > from + 2 * half) {       // the provider's catch-up, softer than what's on the TV
                fill.color = 0xA6F5F5F7.toInt()
                c.drawRoundRect(from, barY - half, end, barY + half, half, half, fill)
                from = kept
            }
            if (base != Long.MIN_VALUE) {       // to live, and where live is
                val lv = barL + (barR - barL) * Ui.clamp((now - onNow!!.start) / Math.max(1L, length).toFloat())
                fill.color = 0x80F5F5F7.toInt()
                c.drawRect(end, barY - half, lv, barY + half, fill)
                fill.color = LiveTheme.accent
                c.drawRect(lv - 2 * k, barY - 10 * k, lv + 2 * k, barY + 10 * k, fill)
            }
            fill.color = LiveTheme.text
            c.drawRoundRect(from, barY - half, Math.max(from + 2 * half, end), barY + half, half, half, fill)
            if (match != null && !hidden && length > 0) {
                fill.color = MARK
                for (mo in match!!.moments) {
                    if (mo.at > length) continue
                    val mx = barL + (barR - barL) * mo.at / length
                    c.drawRoundRect(mx - 6 * k, barY - 12 * k, mx + 6 * k, barY + 12 * k, 6 * k, 6 * k, fill)
                }
            }
            if (target >= 0 && length > 0) drawSpan(c, target, length, end, barL, barR, barY)
            fill.color = WHITE
            glow.color = WHITE       // the tabs leave it in the focus color
            if (focused) {
                r.set(end - 16 * k, barY - 16 * k, end + 16 * k, barY + 16 * k)
                SoftShadow.draw(c, r, 16 * k, 24 * k, 8 * k, 0x80000000.toInt())
                c.drawCircle(end, barY, 16 * k, glow)
            } else c.drawCircle(end, barY, 13 * k, fill)
            if (target >= 0 && length > 0) {
                drawTarget(c, target, at, length, past, barL, barR, barY)
            } else if (fresh) {
                // (its time is at the line's end)
            } else if (past != null) {
                drawBubble(c, Ui.tr("Agora", "Now") + " " + Ui.time(past.start + at), end, barL, barR, barY)
            } else {       // the time at the thumb
                val tx = Math.max(barL + 60 * k, Math.min(barR - 60 * k, end))
                c.drawText(Ui.time(now - (if (behind) live.behind() else 0L)), tx, barY - 34 * k, thumbTime)
            }
        }
        small.textAlign = Paint.Align.LEFT
        val labelY = LABEL_Y * k
        // How far back it goes: under the bar at its left, where that is (in place of when the show began).
        val back = target < 0 && !fresh && past == null && (base != Long.MIN_VALUE || !behind) && rewind > 0 && now - rewind > 30_000
        if (back) startText = "◀ " + Ui.tr("Volta até ", "Rewind to ") + Ui.time(rewind)
        if (!startText.isEmpty()) c.drawText(startText, barL, labelY, small)
        val hint = if (fresh) "" else if (target >= 0) Ui.tr("Parou de apertar? Vai para aqui em 1 s", "Stopped pressing? It jumps here in 1 s")
            else if (past != null || behind && base == Long.MIN_VALUE) Ui.tr("◀ ▶ some os saltos", "◀ ▶ add up skips")
            else if (back) "" else if (focused) Ui.tr("◀ Voltar", "◀ Rewind") else ""
        small.textAlign = Paint.Align.CENTER
        c.drawText(hint, (barL + barR) / 2, labelY, small)
        small.textAlign = Paint.Align.RIGHT
        if (!endText.isEmpty()) c.drawText(endText, barR, labelY, small)
        small.textAlign = Paint.Align.LEFT

        drawTabs(c, TITLE_Y - 18 - raise)
        if (upNext != null) drawUpNextWords(c, ch, up)
        c.restoreToCount(save)
        if (showing) view.postInvalidateDelayed(1000 - now % 1000)
        return false
    }

    /** A long title's lines (null: it scrolls), the line above it (a match's competition, "" none), how much higher it all goes. */
    private var titleLines: StaticLayout? = null
    private var titleOf = ""
    private var titleKicker = ""
    private var titleExtra = 0f
    private var titleFor = -1f
    private var titleRoom = -1f
    private val titleFit = TextPaint()

    private fun titleLayout(head: String) {
        val room = if (joined()) buttonX(0) - 40 else R
        if (head == titleOf && titleFor == k && titleRoom == room && titleLines != null) return
        titleRoom = room
        titleOf = head
        titleFor = k
        val parts = titleParts(head)
        titleKicker = parts[0]
        val width = Math.max(1, Math.round((room - X) * k))
        titleFit.set(title)
        titleFit.setShadowLayer(10 * k, 0f, 3 * k, 0xB3000000.toInt())
        var l = lines(parts[1], width)
        if (l.lineCount > 2 || l.lineCount == 2 && l.getEllipsisCount(1) > 0) {       // a little smaller first
            titleFit.textSize = title.textSize * 0.82f
            l = lines(parts[1], width)
        }
        titleLines = l
        val line = if (l.lineCount > 1) (l.getLineBottom(0) - l.getLineTop(0)).toFloat() else 0f
        // (Larger text: the line above the name stands that much higher, clear of the channel's.)
        titleExtra = line + (if (titleKicker.isEmpty()) 0f else 50 * k * Ui.grown() + 64 * k * (Ui.grown() - 1))
    }

    private fun lines(s: String, width: Int): StaticLayout {
        return StaticLayout.Builder.obtain(s, 0, s.length, titleFit, width).setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 0.95f).build()
    }

    /** The title's lines, its last on `baseline`; the competition above them. */
    private fun drawTitle(c: Canvas, baseline: Float) {
        val tl = titleLines!!
        val last = tl.lineCount - 1
        val top = baseline - tl.getLineBaseline(last)
        c.save()
        c.translate(X * k, top)
        tl.draw(c)
        c.restore()
        if (titleKicker.isEmpty()) return
        val was = small.color
        small.color = 0xD9FFFFFF.toInt()
        Marquee.line(c, titleKicker, X * k, top + tl.getLineTop(0) + 4 * k, (R - X) * k, small, k, true)
        small.color = was
    }

    /** The channel at the top left, the clock and what's going on (recording, the sleep timer) at the top right. */
    private fun drawTop(c: Canvas, ch: Xtream.Channel, now: Long) {
        // Its logo, number and name are on the line with LIVE.
        c.drawText(Ui.time(now), (1920 - X) * k, 92 * k, clockPaint)
        val end = (1920 - X) * k - clockPaint.measureText(Ui.time(now)) - 26 * k
        if (view.recordingNow()) {
            val rec = Ui.tr("GRAVANDO", "REC")
            val pw = badge.measureText(rec) + 54 * k
            r.set(end - pw, 54 * k, end, 90 * k)
            fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xE6000000.toInt()
            c.drawRoundRect(r, 18 * k, 18 * k, fill)
            fill.color = LiveTheme.REC
            c.drawCircle(r.left + 22 * k, r.centerY(), 8 * k, fill)
            c.drawText(rec, r.left + 40 * k, r.centerY() + Ui.halfCap(badge), badge)
        }
        val sleep = view.sleepTimer.sleepAt()
        if (sleep > 0) {
            small.textAlign = Paint.Align.RIGHT
            c.drawText(Ui.tr("Dorme às ", "Sleeps at ") + Ui.time(sleep), (1920 - X) * k, 132 * k, small)
            small.textAlign = Paint.Align.LEFT
        }
    }

    /** The stretch the stacked skips cover, lighter than what's been watched. */
    private fun drawSpan(c: Canvas, target: Long, length: Long, end: Float, barL: Float, barR: Float, barY: Float) {
        val tx = barL + (barR - barL) * Ui.clamp(target / length.toFloat())
        fill.color = 0x80F5F5F7.toInt()
        c.drawRect(Math.min(end, tx), barY - 5 * k, Math.max(end, tx), barY + 5 * k, fill)
    }

    /** Where the skips pressed so far will land: a ring on the bar and, over it, by how much and when. */
    private fun drawTarget(c: Canvas, target: Long, at: Long, length: Long, past: Xtream.Program?, barL: Float, barR: Float, barY: Float) {
        val tx = barL + (barR - barL) * Ui.clamp(target / length.toFloat())
        stroke.strokeWidth = 4 * k
        stroke.color = WHITE
        fill.color = INK
        c.drawCircle(tx, barY, 16 * k, fill)
        c.drawCircle(tx, barY, 16 * k, stroke)
        val t = if (past != null && newBar()) LiveView.clock(target) + "  ·  " + LiveCatchup.skipLabel(target, at)
            else LiveCatchup.skipLabel(target, at) + (if (past == null) "" else " · " + Ui.time(past.start + target))
        drawBubble(c, t, tx, barL, barR, barY)
    }

    /** A label over the bar at x, in the design's focus; it stays on the bar's width. */
    private fun drawBubble(c: Canvas, t: String, x: Float, barL: Float, barR: Float, barY: Float) {
        val tw = bubble.measureText(t)
        val pw = tw + 40 * k
        val ph = 52 * k
        val left = Math.max(barL, Math.min(barR - pw, x - pw / 2))
        val top = barY - 97 * k
        r.set(left, top, left + pw, top + ph)
        fill.color = LiveTheme.tile
        val rr = LiveTheme.button(ph, LiveTheme.panelRound(14 * k))
        c.drawRoundRect(r, rr, rr, fill)
        bubble.color = LiveTheme.ink
        c.drawText(t, left + 20 * k, r.centerY() + Ui.halfCap(bubble), bubble)
    }

    private val artSrc = Rect()
    private val artClip = Path()
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Another channel's card (▲ ▼): what's on, or the later show ◀ ▶ went to; its shows in a row under it. */
    private fun drawPeek(c: Canvas, ch: Xtream.Channel, now: Long, a: Float) {
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        shade(c, topShade, 0f, 0f, w.toFloat(), 240 * k)
        drawTop(c, ch, now)
        // Made again each second and as something comes in, not on every frame of a title scrolling by.
        val up = SystemClock.uptimeMillis()
        var n = peekCard
        val shows = view.guideShows.programsOf(ch)
        if (n == null || n.channel !== ch || peekShows !== shows || peekCardAhead != peekAhead || up - peekCardAt >= 1000) {
            n = peekContent(ch, now)
            peekShows = shows
            peekCard = n
            peekCardAhead = peekAhead
            peekCardAt = up
        }
        info.drawPeek(c, n, if (shows == null) -1 else peekAhead - LivePlayerInfo.firstShown(peekAhead), peekHint, a) { y ->
            val mid = y - Ui.halfCap(meta)
            box.set(X * k, mid - 22 * k, (X + 78) * k, mid + 22 * k)
            view.drawLogoBare(c, ch, box, 1f, false, true)
            drawNameAndTag(c, (if (ch.num > 0) ch.num.toString() + "  " else "") + view.nameOf(ch), view.tagOf(ch), view.badgeOf(ch), (X + 92) * k, y, 1000 * k)
        }
        c.restoreToCount(save)
        if (showing) view.postInvalidateDelayed(1000 - now % 1000)
    }

    private var peekCard: LivePlayerInfo.Content? = null
    /** The shows the card was made from: others (they've come, or changed) and it's made again at once. */
    private var peekShows: List<Xtream.Program>? = null
    private var peekCardAhead = 0
    private var peekCardAt = 0L
    private var peekHint = ""

    private fun peekContent(ch: Xtream.Channel, now: Long): LivePlayerInfo.Content {
        val list = view.guideShows.programsOf(ch)
        val at = nowIndex(list)
        val p = peekShow()
        val n = LivePlayerInfo.Content(ch)
        val again = Runnable {
            view.post {
                peekCard = null
                view.invalidate()
            }
        }
        val ahead = p != null && p.start > now
        n.show = (if (p == null) view.nameOf(ch) else p.title) ?: ""
        n.tag = if (ahead) Ui.tr("DEPOIS", "LATER") else Ui.tr("AO VIVO", "LIVE")
        n.tagColor = if (ahead) 0x59F5F5F7 else LiveTheme.accent
        n.pictured = LiveOptions.infoPicture(live)
        if (p != null) {
            val known = LiveTmdb.of(live, p, again)
            val ep = LiveEpisode.of(live, p, true, again)
            val meta: MutableList<String> = ArrayList()
            val score = if (!ahead && LiveOptions.scores(live)) LiveScores.get(live).forTitle(Xtream.fold(p.title)) else null
            if (score != null && score.state != "pre") meta.add(score.line())
            if (ep != null && !ep.label().isEmpty()) meta.add(ep.label())
            meta.add(if (ahead) startsIn(p.start, now) else LiveView.minutesLeft(Math.max(1L, Math.round((p.end - now) / 60_000.0)).toInt()))
            val age = LiveTmdb.rating(live, p, null)
            if (age > 0 || age == LiveRating.NONE && live.lockAge() > 0) meta.add(LiveRating.label(age, true))
            n.meta = TextUtils.join("  ·  ", meta)
            n.imdb = known?.imdb ?: ""
            n.start = p.start
            n.end = p.end
            n.at = now
            n.body = LiveNames.about(live, p.title, if (ep == null) p.about else LiveEpisode.aboutWithout(p.about, p.sub)) ?: ""
            if (n.pictured) n.picture = LiveNextChannels.pictureOf(live, p, known, again)
        }
        val first = LivePlayerInfo.firstShown(peekAhead)
        val row: MutableList<LivePlayerInfo.Later> = ArrayList()
        if (list != null && at >= 0) for (i in at + first until Math.min(list.size, at + first + LivePlayerInfo.PEEK_SHOWS)) row.add(showCard(ch, list[i], i == at))
        // Its guide still on its way: the row's places, so the card doesn't move when it comes.
        if (list == null) for (i in 0 until LivePlayerInfo.PEEK_SHOWS) row.add(LivePlayerInfo.Later("", "", "", Runnable { }))
        n.later = row
        peekHint = if (ahead) Ui.tr("OK para lembrar ou gravar   ·   ◀ ▶ outros programas", "OK to remind or record   ·   ◀ ▶ other shows")
            else if (list != null && row.size > 1) Ui.tr("OK para assistir   ·   ▶ mais tarde", "OK to watch   ·   ▶ later shows") else Ui.tr("OK para assistir", "OK to watch")
        return n
    }

    /** A show as a card in the row: when, its title, what's set for it; OK asks what to do with it. */
    private fun showCard(ch: Xtream.Channel, p: Xtream.Program, onNow: Boolean): LivePlayerInfo.Later {
        val mark = if (LiveSchedule.has(live, LiveSchedule.RECORD, ch.id, p.start)) "record"
            else if (LiveSchedule.has(live, LiveSchedule.REMIND, ch.id, p.start)) "bell" else ""
        return LivePlayerInfo.Later(if (onNow) Ui.tr("Agora", "Now") else Ui.time(p.start), p.title, mark, Runnable { view.showMenus.laterPlaying(ch, p) })
    }

    /** Just tuned: a small card at the top left with the channel and its show, gone in a moment. */
    private fun drawBrief(c: Canvas, ch: Xtream.Channel, shown: Xtream.Program?, past: Boolean, now: Long, off: Float) {
        val left = 72 * k
        val top = (56 - off * 40) * k
        val ht = 128 * k
        val textX = left + 204 * k
        val name = (if (ch.num > 0) ch.num.toString() + "  " else "") + view.nameOf(ch)
        val show: String = if (shown == null) "" else shown.title
        val note = if (shown == null) "" else if (past) (if (live.recorded()) Ui.tr("GRAVADO", "RECORDED") else Ui.tr("REPRISE", "CATCH-UP"))
            else LiveView.minutesLeft(Math.max(1L, Math.round((shown.end - now) / 60_000.0)).toInt())
        val briefTag = view.tagOf(ch)
        val briefBadge = view.badgeOf(ch)
        LiveCountry.label(meta, tagLabel)
        val nameW = meta.measureText(name) + LiveCountry.tagWidth(briefTag, meta, tagLabel, k) + view.badgeWidth(briefBadge, meta)
        val textW = Math.min(760 * k, Math.max(Math.max(nameW, meta.measureText(show)), small.measureText(note)))
        r.set(left, top, textX + textW + 36 * k, top + ht)
        val rr = LiveTheme.rowRound(k, 24f)
        fill.color = LiveTheme.sheet()
        SoftShadow.draw(c, r, rr, 26 * k, 10 * k, 0x80000000.toInt())
        c.drawRoundRect(r, rr, rr, fill)
        if (LiveTheme.sheetRim() != 0) {
            stroke.strokeWidth = 1.5f * k
            stroke.color = LiveTheme.sheetRim()
            c.drawRoundRect(r, rr, rr, stroke)
        }
        box.set(left + 22 * k, top + 26 * k, left + 182 * k, top + 102 * k)
        view.drawLogoBare(c, ch, box, 1f, false, false)
        if (show.isEmpty()) {       // no guide: the channel alone, in the middle
            drawNameAndTag(c, name, briefTag, briefBadge, textX, top + ht / 2 + Ui.halfCap(meta), textW)
            return
        }
        drawNameAndTag(c, name, briefTag, briefBadge, textX, top + 42 * k, textW)
        Marquee.line(c, show, textX, top + 80 * k, textW, meta, k, true)
        Marquee.line(c, note, textX, top + 112 * k, textW, small, k, true)
    }

    /**
     * A fade over the video. A shader takes its paint's alpha, and `fill` keeps whatever was drawn last (the tabs'
     * faint light would leave the next frame's fade nearly gone), so it's made opaque first.
     */
    private fun shade(c: Canvas, shader: Shader, left: Float, top: Float, right: Float, bottom: Float) {
        fill.color = 0xFF000000.toInt()
        fill.shader = shader
        c.drawRect(left, top, right, bottom, fill)
        fill.shader = null
    }

    /** Whether the Up next card is on screen (nothing else is, and a show's about to end). */
    fun cardShowing(): Boolean {
        return cardFor != null && !showing && view.watching()
    }

    /** Back on the card: gone, for this show. */
    fun closeCard() {
        if (cardFor != null) cardClosed = showKey(cardFor!!)
        cardFor = null
        testCard = false
        view.invalidate()
    }

    /** ◀ ▶ and OK on the card; false for the rest, which do what they do while watching. */
    fun cardKey(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                cardFocus = cardMove(cardFocus, if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1, alsoOn.size)
                view.invalidate()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (cardFocus < alsoOn.size) {
                    val to = alsoOn[cardFocus].channel
                    closeCard()
                    view.tuneFromPlayer(to)
                } else if (cardFocus == alsoOn.size) {
                    closeCard()
                } else {
                    cardChannels()
                }
                return true
            }
            else -> return false
        }
    }

    /** The card now, on whatever's on (the test broadcast's). */
    fun testUpNext() {
        testCard = true
        cardClosed = ""
        cardFor = dueCard(System.currentTimeMillis())
        AppLog.w("live: test: up next " + (if (cardFor == null) "none" else cardFor!!.title) + ", also " + alsoOn.size +
            ", controls " + (if (showing) "up" else "down") + ", watching " + view.watching() + ", option " + LiveOptions.upNextCard(live) +
            ", guide " + (if (live.playing() == null || view.guideShows.programsOf(live.playing()!!) == null) "none" else view.guideShows.programsOf(live.playing()!!)!!.size.toString()))
        view.invalidate()
    }

    /** What else is on, Favorites first. */
    fun cardChannels() {
        closeCard()
        show(true)
        rail.show(true)
    }

    /** Every few seconds: whether the Up next card comes or goes. */
    private val check: Runnable = object : Runnable {
        override fun run() {
            if (!view.isAttachedToWindow) {
                checking = false
                return
            }
            val was = cardFor
            cardFor = dueCard(System.currentTimeMillis())
            if (cardFor !== was) view.invalidate()
            view.postDelayed(this, 5000)
        }
    }

    /** The show the card is for: on a channel watched live, in its last two minutes, with a show after it. */
    private fun dueCard(now: Long): Xtream.Program? {
        val ch = live.playing()
        if (ch == null || live.catchup() != null || live.shifted() || !LiveOptions.upNextCard(live) || !view.watching()) return null
        val list = view.guideShows.programsOf(ch) ?: return null
        var i = 0
        while (i + 1 < list.size) {
            val p = list[i]
            if (p.start > now || p.end <= now) { i++; continue }
            if (!testCard && !LiveRail.upNextDue(now, p.end) || showKey(p) == cardClosed) return null
            // Again until it has its three: the other channels' guides are still loading the first time.
            if (p !== cardFor || alsoOn.size < 3) findAlsoOn(list[i + 1], p !== cardFor)
            return p
        }
        return null
    }

    /** Up to three other shows starting then: on a favorite channel first, then a recent one. */
    private fun findAlsoOn(next: Xtream.Program, fresh: Boolean) {
        val had = alsoOn.size
        alsoOn.clear()
        val lineup = view.lineup()
        if (lineup != null && !lineup.categories.isEmpty()) {
            addAlso(lineup.categories[0].channels, next, Ui.tr("Favorito", "Favorite"))
        }
        addAlso(view.historyChannels(), next, Ui.tr("Recentes", "Recent"))
        cardFocus = if (fresh) alsoOn.size else cardRefocus(cardFocus, had, alsoOn.size)      // Stay here to begin with
        view.invalidate()
    }

    private fun addAlso(channels: List<Xtream.Channel>, next: Xtream.Program, why: String) {
        val on = live.playing()
        var i = 0
        while (i < channels.size && i < 40 && alsoOn.size < 3) {
            val ch = channels[i]
            i++
            if (on != null && ch.id == on.id || hasAlso(ch)) continue
            val shows = view.guideShows.programsOf(ch) ?: continue
            for (p in shows) {
                if (Math.abs(p.start - next.start) > 5 * 60_000L) continue
                alsoOn.add(Also(ch, p.title, if (followed(p.title)) Ui.tr("Seguindo", "Following") else why))
                break
            }
        }
    }

    private fun hasAlso(ch: Xtream.Channel): Boolean {
        for (a in alsoOn) if (a.channel.id == ch.id) return true
        return false
    }

    private fun followed(title: String?): Boolean {
        val folded = Xtream.fold(title)
        for (term in LiveFollow.all(live)) if (LiveNames.of(live, Xtream.fold(term)).`in`(folded)) return true
        return false
    }

    private fun drawUpNext(c: Canvas, now: Long) {
        if (!cardShowing()) return
        val ch = live.playing()
        val list: List<Xtream.Program>? = if (ch == null) null else view.guideShows.programsOf(ch)
        val at = list?.indexOf(cardFor!!) ?: -1
        if (at < 0 || at + 1 >= list!!.size) return
        val next = list[at + 1]
        shade(c, cardShade, 0f, 480 * k, w.toFloat(), h.toFloat())
        drawAlso(c, next)
        // Its picture (the guide's, else TMDB's), across the card's top as Glassio's Up next card has one.
        val nextInfo = LiveTmdb.of(live, next, Runnable { view.postInvalidate() })
        val nextPic = if (!next.icon.isEmpty()) next.icon else if (nextInfo != null) nextInfo.backdrop else ""
        val nextArt: Bitmap? = if (nextPic.isEmpty()) null else LiveLogos.get(live, nextPic, Runnable { view.postInvalidate() })
        val picH = if (nextArt != null && nextArt.width > 0) 200 * k else 0f
        // The card: 600 wide, its bottom at 1008.
        val wd = 600 * k
        val pad = 32 * k
        val ht = 312 * k + (if (picH > 0) picH + 20 * k else 0f)
        val right = R * k
        val bottom = 1008 * k
        val left = right - wd
        val top = bottom - ht
        r.set(left, top, right, bottom)
        val rr = LiveTheme.sheetRound(k, 28f)
        fill.color = LiveTheme.sheet()
        SoftShadow.draw(c, r, rr, 34 * k, 14 * k, 0x99000000.toInt())
        c.drawRoundRect(r, rr, rr, fill)
        if (LiveTheme.sheetRim() != 0) {
            stroke.strokeWidth = 1.5f * k
            stroke.color = LiveTheme.sheetRim()
            c.drawRoundRect(r, rr, rr, stroke)
        }
        val room = wd - 2 * pad
        val x = left + pad
        var y = top + 56 * k
        if (picH > 0) {
            val art = nextArt!!
            r.set(left + 14 * k, top + 14 * k, right - 14 * k, top + 14 * k + picH)
            val pr = LiveTheme.panelRound(18 * k)
            val sc = Math.max(r.width() / art.width, r.height() / art.height)
            val sw = r.width() / sc
            val sh = r.height() / sc
            artSrc.set(Math.round((art.width - sw) / 2), Math.round((art.height - sh) / 2), Math.round((art.width + sw) / 2), Math.round((art.height + sh) / 2))
            val keep = c.save()
            artClip.reset()
            artClip.addRoundRect(r, pr, pr, Path.Direction.CW)
            c.clipPath(artClip)
            c.drawBitmap(art, artSrc, r, artPaint)
            c.restoreToCount(keep)
            y += picH + 20 * k
        }
        val card = cardFor!!
        val seconds = Math.max(0L, card.end - now) / 1000
        val `in` = Ui.tr("em ", "in ") + seconds / 60 + ":" + (if (seconds % 60 < 10) "0" else "") + seconds % 60
        val metaColor = cardMeta.color
        cardMeta.color = LiveTheme.liveText()        // its line in the profile's colour, as Glassio's Up next card
        Marquee.line(c, (Ui.tr("A seguir em ", "Next on ") + view.nameWithCountry(ch)).uppercase(Ui.locale()), x, y, room - cardMeta.measureText(`in`) - 20 * k, cardMeta, k, true)
        cardMeta.color = metaColor
        cardMeta.textAlign = Paint.Align.RIGHT
        c.drawText(`in`, right - pad, y, cardMeta)
        cardMeta.textAlign = Paint.Align.LEFT
        y += 60 * k
        Marquee.line(c, next.title, x, y, room, cardTitle, k, true)
        y += 44 * k
        c.drawText(Ui.time(next.start) + " – " + Ui.time(next.end), x, y, cardMeta)
        // How near it is.
        y += 24 * k
        val played = Ui.clamp(1 - (card.end - now) / 120_000f)
        fill.color = 0x3DF5F5F7
        c.drawRoundRect(x, y, x + room, y + 6 * k, 3 * k, 3 * k, fill)
        fill.color = LiveTheme.text
        c.drawRoundRect(x, y, x + Math.max(6 * k, room * played), y + 6 * k, 3 * k, 3 * k, fill)
        y += 28 * k
        val buttonW = (room - 12 * k) / 2
        val buttonH = 64 * k
        drawCardButton(c, Ui.tr("Ficar aqui", "Stay here"), x, y, buttonW, buttonH, cardFocus == alsoOn.size)
        drawCardButton(c, Ui.tr("O que mais está passando", "What else is on"), x + buttonW + 12 * k, y, buttonW, buttonH, cardFocus == alsoOn.size + 1)
        view.postInvalidateDelayed(1000 - now % 1000)
    }

    private fun drawCardButton(c: Canvas, text: String, x: Float, y: Float, width: Float, height: Float, on: Boolean) {
        r.set(x, y, x + width, y + height)
        val rr = LiveTheme.button(height, LiveTheme.panelRound(14 * k))
        if (on) {
            glow.color = LiveTheme.tile
            SoftShadow.draw(c, r, rr, 24 * k, 8 * k, 0x80000000.toInt())
            c.drawRoundRect(r, rr, rr, glow)
        } else {
            fill.color = 0x24F5F5F7
            c.drawRoundRect(r, rr, rr, fill)
        }
        cardButton.color = if (on) LiveTheme.ink else WHITE
        c.drawText(ellipsize(text, cardButton, width - 16 * k), r.centerX(), r.centerY() + Ui.halfCap(cardButton), cardButton)
    }

    /** What else starts then: three tiles at the left; OK tunes the one in focus. */
    private fun drawAlso(c: Canvas, next: Xtream.Program) {
        if (alsoOn.isEmpty()) return
        val gap = 18 * k
        val width = (1000 * k - 2 * gap) / 3
        val height = 118 * k
        val bottom = 1008 * k
        val top = bottom - height
        val round = LiveTheme.panelRound(18 * k)
        c.drawText(Ui.tr("Também começando às ", "Also starting at ") + Ui.time(next.start), X * k, top - 22 * k, alsoHead)
        for (i in alsoOn.indices) {
            val a = alsoOn[i]
            val on = i == cardFocus
            val left = (X * k) + i * (width + gap)
            r.set(left, top, left + width, bottom)
            val save = c.save()
            if (on) {
                // (Prime Video's motion: no growing; the outline, below.)
                if (!Prefs.primeMotion()) c.scale(LiveTheme.LIFT, LiveTheme.LIFT, r.centerX(), r.centerY())
                glow.color = LiveTheme.tile
                SoftShadow.draw(c, r, round, 24 * k, 8 * k, 0x80000000.toInt())
                c.drawRoundRect(r, round, round, glow)
            } else {
                fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
                c.drawRoundRect(r, round, round, fill)
                fill.color = 0x1FFFFFFF
                c.drawRoundRect(r, round, round, fill)
                LiveTheme.rim(c, r, round, 1.5f * k)
            }
            val ink = if (on) LiveTheme.ink else WHITE
            alsoWhy.color = (ink and 0x00FFFFFF) or 0xE6000000.toInt()
            alsoTitle.color = ink
            val x = left + 20 * k
            val room = width - 40 * k
            Marquee.line(c, view.nameWithCountry(a.channel) + " · " + a.why, x, top + 44 * k, room, alsoWhy, k, on)
            Marquee.line(c, a.title, x, top + 86 * k, room, alsoTitle, k, on)
            if (on && Prefs.primeMotion()) Prefs.primeOutline(c, r, round, k)
            c.restoreToCount(save)
        }
    }

    /** Whether the match stays hidden on `shown` for now (the guard, a team kept spoiler-free), until it's asked for. */
    private fun matchHidden(shown: Xtream.Program?, past: Boolean): Boolean {
        return shown != null && LiveMoments.hidden(LiveOptions.spoilerGuard(live), LiveNames.spoiled(live, shown.title),
            revealed == showKey(shown), past)
    }

    /** A rounded tag (filled with `color`) at x, on the line at baseline y; returns where it ends. */
    private val tagLabel = Paint(Paint.ANTI_ALIAS_FLAG)

    /** The channel's line, then its country tag (LiveCountry); returns where it ends. */
    private fun drawNameAndTag(c: Canvas, line: String, tag: String, x: Float, y: Float, room: Float): Float {
        return drawNameAndTag(c, line, tag, "", x, y, room)
    }

    /** As above, then its resolution badge (`badge`, "" none) after the tag. */
    private fun drawNameAndTag(c: Canvas, line: String, tag: String, badge: String?, x: Float, y: Float, room: Float): Float {
        LiveCountry.label(meta, tagLabel)
        val tagW = LiveCountry.tagWidth(tag, meta, tagLabel, k) + view.badgeWidth(badge, meta)
        var end = x + Marquee.line(c, line, x, y, Math.max(1f, room - tagW), meta, k)
        if (!tag.isEmpty()) end = LiveCountry.drawTag(c, tag, end + 12 * k, y, meta, tagLabel, k)
        return if (badge == null || badge.isEmpty()) end else view.drawBadgeInline(c, badge, end + 12 * k, y, meta)
    }

    private fun drawPill(c: Canvas, text: String, x: Float, baseline: Float, color: Int, big: Boolean): Float {
        return drawPill(c, text, x, baseline, color, 0xFFFFFFFF.toInt(), big)
    }

    private fun drawPill(c: Canvas, text: String, x: Float, baseline: Float, color: Int, ink: Int, big: Boolean): Float {
        val p = badge
        val tw = p.measureText(text)
        val ph = (if (big) 40 else 36) * k
        val pw = tw + (if (big) 30 else 24) * k
        val top = baseline - ph / 2 - Ui.halfCap(meta) + 2 * k
        r.set(x, top, x + pw, top + ph)
        fill.color = color
        val rr = LiveTheme.panelRound(8 * k)
        c.drawRoundRect(r, rr, rr, fill)
        p.color = ink
        c.drawText(text, x + (pw - tw) / 2, r.centerY() + Ui.halfCap(p), p)
        p.color = 0xFFFFFFFF.toInt()
        return r.right
    }

    /** The named tabs; the focused one in the design's focus, a little bigger. */
    private fun drawTabs(c: Canvas, y: Float) {
        val joined = joined()
        val cy = y * k
        val rad = (if (joined) ROUND else TAB_H) / 2 * k
        val rr = if (joined) rad else LiveTheme.button(2 * rad, LiveTheme.panelRound(14 * k))      // round in every design
        val focused = armed && !onBar && !(joined && rail.open())
        if (pillText == null) pillText = Ui.text(Ui.semibold, 29f, WHITE)
        val pt = pillText!!
        pt.textSize = Ui.step(29 * k)
        if (focused) {
            val fx = focusX.value * k
            val fw = focusW.value * k
            val grow = 4 * k
            r.set(fx - grow, cy - rad - grow, fx + fw + grow, cy + rad + grow)
            glow.color = LiveTheme.tile
            SoftShadow.draw(c, r, rr + grow, 24 * k, 8 * k, 0x80000000.toInt())
            c.drawRoundRect(r, rr + grow, rr + grow, glow)
        }
        for (i in 0 until count) {
            val bx = buttonX(i) * k
            val bw = buttonW(i) * k
            val on = focused && i == focus && Math.abs(focusX.value - buttonX(i)) < 40
            r.set(bx, cy - rad, bx + bw, cy + rad)
            if (!on && buttons[i] == LIVE && newBar()) {      // outlined: not the loudest thing on the screen
                stroke.strokeWidth = 2.5f * k
                stroke.color = 0x8CFFFFFF.toInt()
                c.drawRoundRect(r, rr, rr, stroke)
            } else if (!on && buttons[i] == LIVE) {
                fill.color = LiveTheme.accent
                c.drawRoundRect(r, rr, rr, fill)
            } else if (!on) {
                fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()      // solid enough to read over any picture
                c.drawRoundRect(r, rr, rr, fill)
                fill.color = 0x1FFFFFFF
                c.drawRoundRect(r, rr, rr, fill)
                LiveTheme.rim(c, r, rr, 1.5f * k)
            }
            pt.textSize = Ui.step(29 * k)       // buttonX measured with it, in the 1920 space
            pt.color = if (on) LiveTheme.ink else WHITE
            val pic = icon(buttons[i])
            if (joined && !pic.isEmpty()) {     // its picture alone; the focused one's name under it
                val mid = bx + bw / 2
                val ink = pt.color
                if (pic == "…") {
                    fill.color = ink
                    for (d in -1..1) c.drawCircle(mid + d * 12 * k, cy, 4.5f * k, fill)
                } else {
                    Symbols.draw(view.context, c, pic, mid, cy, 34 * k, if (buttons[i] == RECORD && !on) 0xFFFF6961.toInt() else ink)
                }
                if (on) {
                    val label = name(buttons[i], false)
                    val half = small.measureText(label) / 2
                    small.textAlign = Paint.Align.CENTER
                    c.drawText(label, Math.min(mid, R * k - half), cy + rad + 38 * k, small)
                    small.textAlign = Paint.Align.LEFT
                }
                continue
            }
            val tw = pt.measureText(name(buttons[i], false))
            val sideW = if (pic.isEmpty()) 0f else ICON_ROOM * k
            val at = bx + (bw - tw - sideW) / 2
            val ink = pt.color
            c.drawText(name(buttons[i], false), at + sideW, cy + Ui.halfCap(pt), pt)
            if (pic == "…") {
                fill.color = ink
                for (d in 0 until 3) c.drawCircle(at + (6 + d * 11) * k, cy, 4 * k, fill)
            } else if (!pic.isEmpty()) {
                Symbols.draw(view.context, c, pic, at + 16 * k, cy, ICON * k, if (buttons[i] == RECORD && !on) 0xFFFF6961.toInt() else ink)
            }
        }
    }

    /** The Apple TV look: what's next in words at the right, on the channel groups' line. */
    private fun drawUpNextWords(c: Canvas, ch: Xtream.Channel, up: Long) {
        val un = upNext!!
        if (upNextAt == 0L || up - upNextAt > 1000) {
            upNextAt = up
            upNextBell = LiveSchedule.has(live, LiveSchedule.REMIND, ch.id, un.start)
        }
        val y = (LABEL_Y + 52) * k + Ui.halfCap(small)
        val text = ellipsize(Ui.tr("A seguir", "Up next") + "  ·  " + Ui.time(un.start) + "  ·  " + un.title, small, 760 * k)
        small.textAlign = Paint.Align.RIGHT
        c.drawText(text, R * k, y, small)
        small.textAlign = Paint.Align.LEFT
        if (upNextBell) Symbols.draw(view.context, c, "bell", R * k - small.measureText(text) - 24 * k, y - Ui.halfCap(small), 24 * k, WHITE)
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    // MARK: - Keys

    /** A key (down) while it shows: ◀ ▶ move between the buttons, OK presses one; false for the rest. */
    fun key(code: Int): Boolean {
        lastKey = SystemClock.uptimeMillis()
        if (!armed()) return false     // shown by itself: the keys do what they do while watching
        if (tray.open()) return tray.key(code)
        if (panel.open()) return panel.key(code)
        if (moments.open()) return moments.key(code)
        if (centre.open()) return centre.key(code)
        if (info.open()) return info.key(code)
        if (rail.open()) {
            if (!joined() || code != KeyEvent.KEYCODE_DPAD_UP || !rail.top()) return rail.key(code)
            rail.close()        // from its first group, up to the progress line
            onBar = view.canSeek()
            if (!onBar) LiveSpeech.say(view, name(buttons[focus], false))
            view.invalidate()
            return true
        }
        if (joined() && joinedUpDown(code)) return true
        if (onScore) {      // above the bar: OK shows the score, or hides it again
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> onScore = false
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    val p = view.playingShow()
                    if (p != null) revealed = if (revealed == showKey(p)) "" else showKey(p)
                }
                else -> {
                }
            }
            view.invalidate()
            return true
        }
        if (onBar) {        // the progress bar: ◀ ▶ seek, ↓ the buttons, OK play/pause (a past program)
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (live.catchup() == null || match == null) return false
                    onScore = true
                    view.invalidate()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    view.seek(LiveCatchup.skipStep(live.minuteSkips(), code == KeyEvent.KEYCODE_DPAD_LEFT))
                    rebuild()
                    view.invalidate()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    onBar = false
                    LiveSpeech.say(view, name(buttons[focus], false))
                    view.invalidate()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    live.togglePause()     // live TV too: it pauses (the TV keeps it from there)
                    rebuild()
                    view.invalidate()
                    return true
                }
                else -> return false
            }
        }
        if (code == KeyEvent.KEYCODE_DPAD_UP && view.canSeek()) {      // back up to the bar
            onBar = true
            view.invalidate()
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                moveFocus(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                moveFocus(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                press(buttons[focus])
                return true
            }
            else -> return false
        }
    }

    /**
     * The Apple TV look, from the top: a match's score, the buttons, the progress line, the channel row. ▲ ▼ go one at a
     * time; ▲ over the first isn't taken (the next channel's info, as ever).
     */
    private fun joinedUpDown(code: Int): Boolean {
        val down = code == KeyEvent.KEYCODE_DPAD_DOWN
        if (!down && code != KeyEvent.KEYCODE_DPAD_UP) return false
        val at = if (onScore) JOIN_SCORE else if (onBar) JOIN_BAR else JOIN_BUTTONS
        val to = joinedStep(at, down, live.catchup() != null && match != null, view.canSeek())
        if (to == at) return false
        onScore = to == JOIN_SCORE
        onBar = to == JOIN_BAR
        if (to == JOIN_ROW) rail.show(false)
        else if (to == JOIN_BUTTONS) LiveSpeech.say(view, name(buttons[focus], false))
        view.invalidate()
        return true
    }

    private fun moveFocus(dir: Int) {
        val next = Math.max(0, Math.min(count - 1, focus + dir))
        if (next == focus) return
        focus = next
        focusX.target = buttonX(focus)
        focusW.target = buttonW(focus)
        LiveSpeech.say(view, name(buttons[focus], false))
        view.invalidate()
    }

    private fun press(b: Int) {
        val ch = live.playing() ?: return
        when (b) {
            INFO -> {
                openInfo(ch)
                return
            }
            SOURCE -> {
                openTray(TRAY_SOURCE)
                return
            }
            AUDIO -> {
                openTray(TRAY_CAPTIONS)
                return
            }
            MATCH -> {
                openCentre()
                return
            }
            MOMENTS -> {
                openMoments()
                return
            }
            MORE -> {
                panel.show(name(MORE, false), Supplier { moreRows() })
                return
            }
            RECORD -> view.toggleRecording()
            SPEED -> live.setSpeeding(!live.speeding())
            LAST -> {
                if (live.previous() != null) view.tuneFromPlayer(live.previous()!!)
                return
            }
            FAVORITE -> view.toggleFavorite(ch)
            SLEEP -> {
                openTray(TRAY_SLEEP)
                return
            }
            PICTURE -> {
                openTray(TRAY_PICTURE)
                return
            }
            MULTI -> {
                hide()
                live.openMultiview()
                return
            }
            GUIDE -> {
                hide()
                view.guidePage.openGuide()
                return
            }
            SKIP_BACK, SKIP_AHEAD -> view.seek(LiveCatchup.skipStep(live.minuteSkips(), b == SKIP_BACK))
            PLAY -> live.togglePause()
            NEXT -> {
                focus = 0
                live.playFollowing()
                return
            }
            START_OVER -> {
                focus = 0
                if (newBar()) {     // the past show itself, not what's on now
                    onBar = true
                    live.jump(0)
                } else {
                    view.startOverPlaying()
                }
                return
            }
            LIVE -> {
                focus = 0      // first: playing it live shows the live tabs, the focus on the first
                live.backToLive()
                return
            }
            else -> {
                focus = 0
                view.startOverPlaying()
                return
            }
        }
        rebuild()
        view.invalidate()
    }

    /** More: what isn't on the bar, then the rest of what the player does. */
    private fun moreRows(): List<LivePlayerPanel.Row> {
        val rows: MutableList<LivePlayerPanel.Row> = ArrayList()
        val ch = live.playing()
        val p = view.playingShow()
        if (ch == null) return rows
        val past = live.catchup() != null
        rows.add(more(Ui.tr("Ajustes do player", "Player settings"), Runnable { openTray(TRAY_CAPTIONS) }))
        for (b in LiveOptions.playerOrder(live)) {
            var there = b == AUDIO || b == SOURCE || b == PICTURE || b == SLEEP || !can(b) || past && (b == START_OVER || b == INFO || b == RECORD)
            for (i in 0 until count) there = there or (buttons[i] == b)
            if (there) continue
            val row = LivePlayerPanel.Row(name(b, false), Runnable {
                if (b != FAVORITE) panel.close()
                press(b)
            })
            rows.add(if (b == FAVORITE) row.toggle(favNow) else row)
        }
        if (p != null && view.recordable() != null) rows.add(more(Ui.tr("Gravar série", "Record series"), Runnable { view.seriesPlaying(p) }))
        if (p != null && !past && !LiveFollow.choices(p.title).isEmpty()) rows.add(more(Ui.tr("Seguir…", "Follow…"), Runnable { view.followPlaying() }))
        rows.add(more(Ui.tr("Sobre o sinal", "Stream info"), Runnable { view.showMenus.streamInfo() }))
        if (p != null) rows.add(more(Ui.tr("Sobre o programa", "About the show"), Runnable {
            hide()
            view.showMenus.aboutPlaying()
        }))
        return rows
    }

    private fun more(text: String, act: Runnable): LivePlayerPanel.Row {
        return LivePlayerPanel.Row(text, Runnable {
            panel.close()
            act.run()
        })
    }

    /** Info: the show, what can be done with it and what's later on the channel. */
    private fun openInfo(ch: Xtream.Channel) {
        info.show(Supplier { infoContent(live.playing() ?: ch) })
    }

    /** What Info shows now; its tabs are its own short row, whatever's on the bar. */
    private fun infoContent(ch: Xtream.Channel): LivePlayerInfo.Content {
        val p = view.playingShow()
        val out = LivePlayerInfo.Content(ch)
        val tabs: MutableList<LivePlayerInfo.Item> = ArrayList()
        for (b in tabs(false, true, true, can(MOMENTS), false, can(MATCH))) {
            if (b == INFO) out.tabOn = tabs.size
            tabs.add(LivePlayerInfo.Item(name(b, false), icon(b), Runnable {
                info.close()
                press(b)
            }))
        }
        out.tabs = tabs
        val now = System.currentTimeMillis()
        val behind = live.shifted()
        out.show = (if (p == null) view.nameOf(ch) else p.title) ?: ""
        out.tag = if (behind) Ui.tr("ATRASADO", "BEHIND") + " −" + LiveView.clock(live.behind()) else Ui.tr("AO VIVO", "LIVE")
        out.tagColor = if (behind) 0x59F5F5F7 else LiveTheme.accent
        val meta: MutableList<String> = ArrayList()
        val ep = LiveEpisode.of(live, p, true, Runnable { view.postInvalidate() })
        if (ep != null && !ep.label().isEmpty()) meta.add(ep.label())
        if (p != null) {
            meta.add(view.nameWithCountry(ch) ?: "")
            out.at = now - (if (behind) live.behind() else 0L)
            out.start = p.start
            out.end = p.end
            meta.add(LiveView.minutesLeft(Math.max(1L, Math.round((p.end - out.at) / 60_000.0)).toInt()))
            out.body = LiveNames.about(live, p.title, p.about) ?: ""
        } else if (!view.tagOf(ch).isEmpty()) {
            meta.add(view.tagOf(ch))
        }
        if (!LiveOptions.streamLine(live)) meta.addAll(live.badges())       // off the bar: here instead
        out.meta = TextUtils.join("  ·  ", meta)
        out.pictured = LiveOptions.infoPicture(live)
        if (out.pictured && p != null) {
            val again = Runnable { view.postInvalidate() }
            out.picture = p.icon
            if (out.picture.isEmpty()) out.picture = LiveTmdb.of(live, p, again)?.backdrop ?: ""
            if (out.picture.isEmpty()) out.picture = LiveArt.of(live, p, again)
        }
        out.items = infoActions(ch, p)
        out.later = laterOn(ch)
        return out
    }

    /** What's done most from Info; the rest is under its More. */
    private fun infoActions(ch: Xtream.Channel, p: Xtream.Program?): List<LivePlayerInfo.Item> {
        val items: MutableList<LivePlayerInfo.Item> = ArrayList()
        if (p != null) {
            LiveTmdb.of(live, p, null)      // looked up now, so its page is known by the time it's asked for
            items.add(LivePlayerInfo.Item(Ui.tr("Mais informações", "More info"), "info", Runnable {
                hide()
                view.showMenus.moreInfoPlaying()
            }))
        }
        if (view.recordable() != null) {
            val on = view.recordingNow()
            items.add(LivePlayerInfo.Item(if (on) Ui.tr("Parar de gravar", "Stop recording") else Ui.tr("Gravar", "Record"), if (on) "stop" else "record",
                Runnable { view.toggleRecording() }))
        }
        val fav = Xtream.isFavorite(view.lineup(), ch.id)
        items.add(LivePlayerInfo.Item(Ui.tr("Favorito", "Favorite") + (if (fav) "  ✓" else ""), if (fav) "heart_off" else "heart", Runnable { view.toggleFavorite(ch) }))
        if (p != null && !LiveFollow.choices(p.title).isEmpty()) {
            items.add(LivePlayerInfo.Item(Ui.tr("Seguir…", "Follow…"), "add", Runnable { view.followPlaying() }))
        }
        if (can(SOURCE)) {
            val s = live.source()
            items.add(LivePlayerInfo.Item(barName(SOURCE) + (if (s == null) "" else ": " + LiveMerge.label(s)), icon(SOURCE), Runnable { openTray(TRAY_SOURCE) }))
        }
        if (can(START_OVER)) items.add(LivePlayerInfo.Item(barName(START_OVER), "start_over", Runnable {
            info.close()
            press(START_OVER)
        }))
        items.add(LivePlayerInfo.Item(Ui.tr("Timer para dormir", "Sleep timer") +
            (if (view.sleepTimer.sleepAt() > 0) "  ·  " + Ui.time(view.sleepTimer.sleepAt()) else ""), "bedtime", Runnable { openTray(TRAY_SLEEP) }))
        items.add(LivePlayerInfo.Item(Ui.tr("Multivisão", "Multiview"), "multiview", Runnable {
            hide()
            live.openMultiview()
        }))
        items.add(LivePlayerInfo.Item(barName(MORE), "…", Runnable { panel.show(barName(MORE), Supplier { infoMore() }) }))
        return items
    }

    /** Info's More, over it: Back returns to Info. */
    private fun infoMore(): List<LivePlayerPanel.Row> {
        val rows: MutableList<LivePlayerPanel.Row> = ArrayList()
        val p = view.playingShow()
        if (p != null && view.recordable() != null) rows.add(more(Ui.tr("Gravar série", "Record series"), Runnable { view.seriesPlaying(p) }))
        rows.add(more(Ui.tr("Ajustes do player", "Player settings"), Runnable { openTray(TRAY_CAPTIONS) }))
        rows.add(more(Ui.tr("Sobre o sinal", "Stream info"), Runnable { view.showMenus.streamInfo() }))
        rows.add(more(Ui.tr("Guia de TV", "TV guide"), Runnable {
            hide()
            view.guidePage.openGuide()
        }))
        // (Without a title page, Info's own More info is this already.)
        if (p != null && view.showMenus.hasTitlePage(p.title)) rows.add(more(Ui.tr("Sobre o programa", "About the show"), Runnable {
            hide()
            view.showMenus.aboutPlaying()
        }))
        return rows
    }

    /** The next shows on the channel, with what's set for each; OK offers to remind, record or watch. */
    private fun laterOn(ch: Xtream.Channel): List<LivePlayerInfo.Later> {
        val out: MutableList<LivePlayerInfo.Later> = ArrayList()
        val list: List<Xtream.Program>? = view.guideShows.programsOf(ch)
        val now = System.currentTimeMillis()
        var i = 0
        while (list != null && i < list.size && out.size < LivePlayerInfo.LATERS) {
            val later = list[i]
            i++
            if (later.start <= now) continue
            out.add(showCard(ch, later, false))
        }
        return out
    }

    /** Whether the settings along the bottom are up. */
    fun trayOpen(): Boolean = showing && tray.open()

    /** On the captions' size there: the picture shows how they look, when nothing's being said. */
    fun captionSample(): Boolean = showing && tray.on(TRAY_CAPTIONS, 1)

    /** The player's settings along the bottom, on `tile`; `choosing`: straight on its choices. */
    fun openTray(tile: Int, choosing: Boolean = false) {
        if (live.playing() == null) return
        if (!armed()) {
            trayAlone = true
            show(true)
        } else {
            trayAlone = false
        }
        lastKey = SystemClock.uptimeMillis()
        trayFor = live.playing()?.id
        tray.show(tile, choosing, Supplier { trayTiles() })
    }

    private fun trayTiles(): List<LivePlayerTray.Tile> {
        val off = Ui.tr("Desligado", "Off")
        val captions = trackChoices(androidx.media3.common.C.TRACK_TYPE_TEXT)
        val sound = trackChoices(androidx.media3.common.C.TRACK_TYPE_AUDIO)
        val size = LiveOptions.ccSize(live)
        val wait = if (live.tracksKnown()) null else Ui.tr("Aparece quando o canal tocar", "Shown once the channel plays")
        val keep = onOff(Ui.tr("Lembrar neste canal", "Remember for this channel"), LiveOptions.keepChannelTracks(live)) { LiveOptions.setKeepChannelTracks(live, it) }
        val list = ArrayList<LivePlayerTray.Tile>()
        list.add(LivePlayerTray.Tile(Ui.tr("Legendas", "Captions"), "captions",
            captions.firstOrNull { it.chosen }.let { if (it == null || captions[0].chosen) off else it.text + ", " + SIZES[size] }, listOf(
                LivePlayerTray.Group(Ui.tr("Legendas", "Captions"), captions, wait ?: if (captions.isEmpty()) Ui.tr("Sem legendas neste canal", "No subtitles on this channel")
                    else if (live.captionsSilent()) noCaptionsYet() else ""),
                LivePlayerTray.Group(Ui.tr("Tamanho", "Size"), SIZES.mapIndexed { i, s ->
                    LivePlayerTray.Choice(s, i == size, "") {
                        LiveOptions.setCaptions(live, i, LiveOptions.ccColor(live), LiveOptions.ccStyle(live))
                        view.subtitles.captionsChanged()
                    }
                }), keep)))
        // Night mode's hours (Settings) keep it on: that's said, and isn't for changing then.
        val hours = NightMode.now(live)
        val night = hours || LiveOptions.nightSound(live)
        val nightName = Ui.tr("Modo noturno", "Night mode")
        list.add(LivePlayerTray.Tile(Ui.tr("Som", "Sound"), "volume",
            (sound.firstOrNull { it.chosen }?.text ?: Ui.tr("Normal", "Normal")) + (if (night) ", " + nightName.lowercase(Ui.locale()) else ""), listOf(
                LivePlayerTray.Group(Ui.tr("Idioma do áudio", "Audio language"), sound, wait ?: Ui.tr("Nada para escolher neste canal", "Nothing to choose on this channel")),
                if (hours) LivePlayerTray.Group(nightName, emptyList(), Ui.tr("Ligado agora, pelo horário dele", "On now, by its hours"))
                else onOff(nightName, night) { live.setNightSound(it) }, keep)))
        list.add(LivePlayerTray.Tile(Ui.tr("Fonte", "Source"), "tune", live.source()?.let { LiveMerge.label(it) } ?: Ui.tr("Automático", "Automatic"),
            listOf(LivePlayerTray.Group(Ui.tr("Fonte", "Source"), sourceChoices(), Ui.tr("Só uma neste canal", "Only one on this channel")),
                LivePlayerTray.Group(Ui.tr("Buffer", "Buffer"), bufferChoices()))))
        val fit = live.aspectMode()
        list.add(LivePlayerTray.Tile(Ui.tr("Imagem", "Picture"), "tv", pictureName(fit), listOf(
            LivePlayerTray.Group(Ui.tr("Imagem", "Picture"), intArrayOf(Live.FIT, Live.ZOOM, Live.STRETCH).map { m ->
                LivePlayerTray.Choice(pictureName(m), m == fit, "") { live.setAspect(m) }
            }))))
        val sleep = view.sleepTimer.sleepAt()
        list.add(LivePlayerTray.Tile(if (Ui.es) "Temporizador" else if (Ui.it) "Timer" else Ui.tr("Timer para dormir", "Sleep timer"), "bedtime", if (sleep > 0) Ui.time(sleep) else off,
            listOf(LivePlayerTray.Group(Ui.tr("Timer para dormir", "Sleep timer"), view.sleepTimer.choices()))))
        list.add(LivePlayerTray.Tile(Ui.tr("Todos os ajustes", "All settings"), "settings", Ui.tr("TV ao vivo", "Live TV"), emptyList(), Runnable {
            hide()
            view.openSettings()
        }))
        return list
    }

    private fun onOff(name: String, on: Boolean, set: (Boolean) -> Unit): LivePlayerTray.Group = LivePlayerTray.Group(name, listOf(
        LivePlayerTray.Choice(Ui.tr("Desligado", "Off"), !on, "") { set(false) },
        LivePlayerTray.Choice(Ui.tr("Ligado", "On"), on, "") { set(true) }))

    /** The channel's audio tracks, or its subtitles with Off first; none: an empty list. */
    private fun trackChoices(type: Int): List<LivePlayerTray.Choice> {
        val names = live.trackNames(type)
        if (names.isEmpty()) return emptyList()
        val now = live.selectedTrack(type)
        val out = ArrayList<LivePlayerTray.Choice>()
        if (type == androidx.media3.common.C.TRACK_TYPE_TEXT) out.add(LivePlayerTray.Choice(Ui.tr("Desligadas", "Off"), now < 0, "") { live.selectTrack(type, -1) })
        for (i in names.indices) out.add(LivePlayerTray.Choice(names[i], i == now, "") { live.selectTrack(type, i) })
        return out
    }

    /** The channel's sources, the best for the connection first; each one's own name while it's selected. */
    private fun sourceChoices(): List<LivePlayerTray.Choice> {
        val list: List<Xtream.Channel> = live.sources() ?: return emptyList()
        val now = live.source()
        val auto = live.autoSource() || list.none { it.id == now?.id }
        val out = ArrayList<LivePlayerTray.Choice>()
        out.add(LivePlayerTray.Choice(Ui.tr("Automático", "Automatic"), auto, Ui.tr("Automática (a melhor para a sua internet)", "Automatic (the best for your internet)")) {
            live.chooseSource(-1)
        })
        for (s in list) out.add(LivePlayerTray.Choice(LiveMerge.label(s), !auto && s.id == now?.id, live.sourceLabel(s)) { live.chooseSource(s.id) })
        return out
    }

    private fun bufferChoices(): List<LivePlayerTray.Choice> {
        val now = LiveOptions.buffer(live)
        val about = arrayOf(Ui.tr("Começa mais rápido", "Starts fastest"), Ui.tr("Mais estável numa internet lenta", "Steadier on slow internet"),
            Ui.tr("O mais estável; alguns segundos a mais para começar", "Steadiest; a few seconds slower to start"))
        val names = arrayOf(Ui.tr("Normal", "Normal"), Ui.tr("Grande", "Large"), Ui.tr("Extra grande", "Extra large"))
        return intArrayOf(LiveOptions.NORMAL, LiveOptions.LARGE, LiveOptions.EXTRA).mapIndexed { i, b ->
            LivePlayerTray.Choice(names[i], b == now, about[i]) {
                if (b != LiveOptions.buffer(live)) {        // the stream starts again with it
                    LiveOptions.setBuffer(live, b)
                    live.playbackChanged()
                }
            }
        }
    }

    /** Moments: asked for first when they'd spoil the match, then each goal and red card; OK goes to it. */
    private fun openMoments() {
        val p = view.playingShow()
        val m = match
        if (m == null || p == null) return
        val past = live.catchup() != null
        val canGo = past || live.playing() != null && live.playing()!!.archive > 0
        moments.show(m, matchHidden(p, past), Runnable {
            revealed = showKey(p)
            moments.unlock()
        }, if (canGo) LongConsumer { at ->
            hide()
            view.goToMoment(p, Math.max(0L, at - 60_000))
        } else null)
    }

    /** Match Centre: asked for first when it would spoil the match, as Moments is. */
    private fun openCentre() {
        val p = view.playingShow()
        val m = match
        if (m == null || p == null || m.event.isEmpty()) return
        centre.show(m.event, matchHidden(p, live.catchup() != null), Runnable {
            revealed = showKey(p)
            centre.unlock()
        })
    }

    /** Info, for looking at it on the TV (the test broadcast's). */
    fun testInfo() {
        val ch = live.playing() ?: return
        show(true)
        openInfo(ch)
    }

    /** Match Centre on one real match by ESPN's event id, for looking at it on the TV (the test broadcast's). */
    fun testCentre(event: String?, locked: Boolean) {
        show(true)
        centre.show(event, locked, Runnable { centre.unlock() })
    }

    /** A stand-in match, for looking at Moments on the TV without one on (the test broadcast's). */
    fun testMoments(count: Int, locked: Boolean) {
        val p = view.playingShow()
        val length = if (live.catchup() != null) live.length() else if (p == null) 60 * 60_000L else p.end - p.start
        testMatch = if (count > 0) LiveMoments.sample(count, length) else null
        match = testMatch
        show(true)
        if (testMatch != null) moments.show(testMatch!!, locked, Runnable { moments.unlock() }, null)
    }
}
