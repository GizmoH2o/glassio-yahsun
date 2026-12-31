package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Calendar
import java.util.Date
import java.util.function.IntPredicate
import java.util.function.LongConsumer

/**
 * What's playing, over the lower part of the picture: the channel, the show's name in big plain words (a match: its teams
 * and the score) and what there is to know of it; the schedule as a line (PlayerLine); under it buttons with their names;
 * and ▼ from those, the channels (LiveRail) in place of it all. Captions and sound are in a small panel over the buttons
 * (PlayerTracks), the rest in the menu at the right (LiveMenus). A new channel only brings a small banner; near a show's
 * end, a card says what's next. Every design and look shares this layout: its colors, focus, corners and lettering are
 * its own (PlayerLook).
 * It slides up and fades in on a spring, one focus glides between the buttons, and it goes by itself a few seconds after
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
        const val AUDIO = 8
        const val MOMENTS = 9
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
        /** What can be on the live bar (Player buttons), in its order there; what isn't is in the menus. */
        @JvmField val BAR = intArrayOf(MATCH, MOMENTS, START_OVER, RECORD, AUDIO, SOURCE, LAST, FAVORITE, SLEEP, PICTURE, MULTI, GUIDE)
        val SIZES = arrayOf("S", "M", "L", "XL")

        const val BAR_DEFAULT = 1 shl MATCH or (1 shl MOMENTS) or (1 shl START_OVER) or (1 shl RECORD) or (1 shl AUDIO)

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

        const val JOIN_SCORE = 0
        const val JOIN_BAR = 1
        const val JOIN_BUTTONS = 2
        const val JOIN_ROW = 3

        /** Where ▲ ▼ go from [at]: the score's button, the line, the buttons, the channels; the same place: nowhere. Pure. */
        @JvmStatic
        fun joinedStep(at: Int, down: Boolean, score: Boolean, bar: Boolean): Int = when {
            down && at == JOIN_SCORE -> if (bar) JOIN_BAR else JOIN_BUTTONS
            down && at == JOIN_BAR -> JOIN_BUTTONS
            down -> JOIN_ROW
            at == JOIN_ROW -> JOIN_BUTTONS
            at == JOIN_BUTTONS && bar -> JOIN_BAR
            (at == JOIN_BUTTONS || at == JOIN_BAR) && score -> JOIN_SCORE
            else -> at
        }

        /** On a later show (◀ ▶ in the peek) it stays up longer, to read it (Back closes it). */
        private const val PEEK_LATER_MS = 20_000L
        private const val BRIEF_MS = 3500L
        private val X: Float get() = LiveTheme.edge()
        private val R: Float get() = LiveTheme.right()
        /** The buttons, as on demand's (VodOverlay): their top, how tall, the space between and at each end. */
        private const val ROW_Y = 962f
        private const val BUTTON = 76f
        private const val GAP = 16f
        private const val PAD = 32f
        private const val ICON_ROOM = 50f
        /** From the line up: what there is to know, the name (their baselines), the middle of the channel's line. */
        private const val FACTS_Y = 808f
        private const val NAME_Y = 736f
        private const val CHANNEL_Y = 626f
        private const val INK = 0xFF1C1C1E.toInt()
        private const val WHITE = 0xFFF5F5F7.toInt()

        private fun nowIndex(list: List<Xtream.Program>?): Int {
            if (list == null) return -1
            val now = System.currentTimeMillis()
            for (i in list.indices) if (list[i].start <= now && list[i].end > now) return i
            return -1
        }

        /**
         * The buttons: `back`, Go to live first; `speed`, to catch up. A show that's over (`past`): Start over, the next one,
         * its match, Captions and sound. Else Play when there's no line for that, those chosen (a bit each) that can. More
         * at the end. Pure.
         */
        @JvmStatic
        fun bar(order: IntArray, chosen: Int, back: Boolean, speed: Boolean, past: Boolean, next: Boolean, play: Boolean, can: IntPredicate): IntArray {
            val row = ArrayList<Int>()
            if (back) row.add(LIVE)
            if (speed) row.add(SPEED)
            if (past) {
                row.add(START_OVER)
                if (next) row.add(NEXT)
                for (b in intArrayOf(MATCH, MOMENTS)) if (can.test(b)) row.add(b)
                row.add(AUDIO)
            } else {
                if (play) row.add(PLAY)
                for (b in order) if ((chosen and (1 shl b)) != 0 && can.test(b)) row.add(b)
            }
            row.add(MORE)
            return row.toIntArray()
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

        /** A button's name (the settings' Player buttons too). */
        @JvmStatic
        fun barName(b: Int): String {
            return when (b) {
                AUDIO -> Ui.tr("Legendas e som", "Captions and sound")
                MOMENTS -> Ui.tr("Momentos", "Moments")
                MATCH -> Ui.tr("Detalhes da partida", "Match details")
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

    private var healthFor: Xtream.Channel? = null
    private var scoreFor: Xtream.Program? = null
    private var scoreTitle = ""
    private var score: LiveScores.Score? = null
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
    /** Just tuned: the small banner, not the whole overlay. */
    private var brief = false
    private val moments: LivePlayerMoments = LivePlayerMoments(view)
    private val centre: LivePlayerMatch = LivePlayerMatch(view)
    private val peekPlace: LivePeekCard = LivePeekCard(view)
    private val rail: LiveRail = LiveRail(view, live)
    private val tracks: PlayerTracks = PlayerTracks(view, live)
    private val line: PlayerLine = PlayerLine(view, live) {
        lastKey = SystemClock.uptimeMillis()
        rebuild()
    }
    /** How far the channels are up, in place of the rest. */
    private val rise = Spring.enter()
    /** The match the show is (LiveMoments), found by its title; which show was asked to show it. */
    private var match: LiveMoments.Match? = null
    private var matchFor: Xtream.Program? = null
    private var matchAt: Long = 0
    private var revealed = ""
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
    private lateinit var look: PlayerLook
    private lateinit var name: Paint
    private lateinit var channel: Paint
    private lateinit var facts: Paint
    private lateinit var label: Paint
    private lateinit var state: Paint
    private lateinit var team: Paint
    private lateinit var points: Paint
    private lateinit var topShade: Shader
    /** Under the player, and stronger under the channels. */
    private lateinit var foot: Shader
    private lateinit var rowShade: Shader
    private lateinit var bottomShade: Shader
    private val r = RectF()
    private val box = RectF()
    private lateinit var stroke: Paint

    fun size(scale: Float, width: Int, height: Int) {
        k = scale
        w = width
        h = height
        moments.size(scale)
        centre.size(scale)
        peekPlace.size(scale, width, height)
        look = PlayerLook.now()
        rail.size(scale, look)
        tracks.size(scale, look)
        line.size(scale, look)
        name = look.over(Ui.text(Ui.displaySemibold, 76 * k, look.ink), 12 * k)
        channel = look.over(Ui.text(Ui.semibold, 28 * k, look.ink), 7 * k)
        facts = look.over(Ui.text(Ui.medium, 30 * k, look.ink), 7 * k)
        label = Ui.text(Ui.semibold, 28 * k, look.ink)
        state = Ui.text(Ui.semibold, 25 * k, look.focusInk)
        if (count > 0) {        // another look's letters: the highlight where its button is now
            focusX.snap(buttonX(focus))
            focusW.snap(buttonW(focus))
        }
        team = look.over(Ui.text(Ui.displaySemibold, 52 * k, look.ink), 10 * k)
        points = look.over(Ui.numbers(Ui.displaySemibold, 92 * k, look.ink), 12 * k)
        points.textAlign = Paint.Align.CENTER
        foot = look.shade(h.toFloat(), 90 * k * (Ui.grown() - 1))
        rowShade = LinearGradient(0f, 0.32f * h, 0f, h.toFloat(), intArrayOf(0, Ui.alpha(look.under(), 0.5f), look.under()), floatArrayOf(0f, 0.3f, 0.8f), Shader.TileMode.CLAMP)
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
        clockPaint = Ui.numbers(Ui.displaySemibold, 36 * k, WHITE)
        clockPaint.textAlign = Paint.Align.RIGHT
        clockPaint.setShadowLayer(8 * k, 0f, 2 * k, 0xCC000000.toInt())
        fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.color = WHITE
        stroke = Paint(Paint.ANTI_ALIAS_FLAG)
        stroke.style = Paint.Style.STROKE
        stroke.strokeCap = Paint.Cap.ROUND
        topShade = LinearGradient(0f, 0f, 0f, 240 * k, 0xA6000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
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
            focus = if (count > 1 && buttons[0] == RECORD) 1 else 0      // never on Record: an OK too many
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
        view.menus.channelChanged()
        if (line.aiming()) line.cancel()        // that was the other channel's
        tracks.close()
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
        moments.close()
        centre.close()
        rail.close()
        tracks.close()
        if (line.aiming()) line.cancel()
        onScore = false
        view.invalidate()
    }

    /** Back: going along the line, it stays where it was; an open card or the channels close, back to the buttons; else it all goes. */
    fun back() {
        lastKey = SystemClock.uptimeMillis()
        if (centre.open()) centre.close()        // (over Moments, when it came from there)
        else if (moments.open()) moments.close()
        else if (tracks.open()) tracks.close()
        else if (rail.open()) rail.close()
        else if (line.aiming()) line.cancel()
        else hide()
        view.invalidate()
    }

    /** The menu closed by Back: the bar it came from is back, or the picture (`alone`: it came from none). */
    fun menuClosed(alone: Boolean) {
        lastKey = SystemClock.uptimeMillis()
        if (alone) hide()
        view.invalidate()
    }

    fun visible(): Boolean {
        return showing
    }

    /** The whole overlay is up (not the small banner): what's over the video moves up out of its way. */
    fun tall(): Boolean {
        return showing && !brief
    }

    /** How low what's over the video can stand clear of it (the captions), in the 1920 space. */
    fun floor(): Float = if (tracks.open()) tracks.top() - 24 else if (rail.open()) 560f - 60 * (Ui.grown() - 1)
        else if (line.aiming()) 730f - 40 * (Ui.grown() - 1) else CHANNEL_Y - 56 - 112 * (Ui.grown() - 1)

    fun step(dt: Float): Boolean {
        val hold = if (brief) BRIEF_MS else if (peek != null && peekAhead > 0) PEEK_LATER_MS else if (testStays > 0) testStays * 1000L else LiveOptions.playerStays(live) * 1000L
        val paused = !brief && (live.catchup() != null || live.shifted()) && live.paused()
        if (showing && SystemClock.uptimeMillis() - lastKey > hold && !paused && !view.menus.beside() && !moments.open() && !centre.open() && !rail.open() && !tracks.open() && !line.aiming()) hide()
        live.setMatch(if (centre.open() && view.watching()) LivePlayerMatch.window() else null)
        live.setSmall(view.menus.beside() && LiveOptions.smallPicture(live))
        if (brief && showing && view.tuningNow()) {     // its name is in the middle meanwhile
            if (LiveOptions.tuneCard(live)) lastKey = SystemClock.uptimeMillis()
            else hide()
        }
        rise.target = if (rail.open()) 1f else 0f
        if (appear.value <= 0.004f) rise.snap(rise.target)
        val moving = appear.step(dt) or rise.step(dt) or focusX.step(dt) or focusW.step(dt) or moments.step(dt) or centre.step(dt) or rail.step(dt) or tracks.step(dt) or line.step(dt)
        if (!showing && !moving && appear.value <= 0.004f) {     // gone (settled, not on a bounce): the peek with it
            peek = null
            peekAhead = 0
            brief = false
        }
        return moving
    }

    /** The buttons for what's playing: those there's room for beside Channels, the others under More. */
    private fun rebuild() {
        val ch = live.playing()
        recNow = view.recordingNow()
        favNow = ch != null && Xtream.isFavorite(view.lineup(), ch.id)
        val past = live.catchup()
        val over = past != null && !line.read(System.currentTimeMillis()).clock
        val speed = live.shifted() && LiveOptions.catchUpSpeed(live) != LiveOptions.SPEED_OFF && (live.canSpeed() || live.speeding())
        val row = fit(bar(LiveOptions.playerOrder(live), LiveOptions.playerButtons(live), (past != null || live.shifted()) && !live.asLive(), speed,
            over, over && live.hasFollowing(), !view.canSeek() && ch != null, IntPredicate { can(it) }), Width { widthOf(it) }, GAP, R - X - channelsW() - 40)
        val was = if (count > 0) buttons[focus] else 0
        count = row.size
        for (i in 0 until count) buttons[i] = row[i]
        for (i in 0 until count) if (buttons[i] == was) focus = i       // the same one, wherever it is now
        // The focus goes where its tab is now (the row changes between live and a past program).
        focus = Math.min(focus, count - 1)
        if (buttons[focus] == RECORD && was != RECORD && count > 1) focus = if (focus == 0) 1 else focus - 1      // never left on Record: an OK too many
        focusX.target = buttonX(focus)
        focusW.target = buttonW(focus)
    }

    /** Whether button `b` does anything on what's playing live. */
    fun can(b: Int): Boolean {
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

    /** A past show or a recording: the time gone and left on the line's two ends, Start over and Next show. */
    private fun pastShow(): Boolean {
        return live.catchup() != null && !live.shifted()
    }

    private fun buttonW(i: Int): Float = widthOf(buttons[i])

    private fun buttonX(i: Int): Float {
        var x = X
        for (j in 0 until i) x += buttonW(j) + GAP
        return x
    }

    /** In the 1920 space. */
    private fun widthOf(b: Int): Float = if (!::label.isInitialized) BUTTON else label.measureText(name(b)) / k + 2 * PAD + ICON_ROOM

    /** The channels' word at the right end of the buttons, with its arrow. */
    private fun channelsW(): Float = if (!::label.isInitialized) 0f else label.measureText(Ui.tr("Canais", "Channels")) / k + 42

    /** Its picture, "" for none ("…": More's dots). */
    fun icon(b: Int): String {
        return when (b) {
            SOURCE -> "tune"
            AUDIO -> "captions"
            MOMENTS -> "sparkles"
            MATCH -> "trophy"
            NEXT -> "chevron_right"
            PLAY -> if (live.paused()) "play" else "pause"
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

    /** A button's name. */
    private fun name(b: Int): String {
        return when (b) {
            RECORD -> if (recNow) Ui.tr("Parar de gravar", "Stop recording") else barName(b)
            NEXT -> if (live.catchup()?.sub.isNullOrEmpty()) Ui.tr("Próximo programa", "Next show") else Ui.tr("Próximo episódio", "Next episode")
            PLAY -> if (live.paused()) Ui.tr("Continuar", "Play") else Ui.tr("Pausar", "Pause")
            LIVE -> Ui.tr("Ir para o ao vivo", "Go to live")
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
        val p = line.read(now)
        val shown: Xtream.Program? = p.shown()
        val next = if (past == null && !behind && !p.whole) p.next else null
        if (next !== upNext) {
            upNext = next
            upNextAt = 0
        }
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        if (brief) {
            if (!view.tuningNow()) drawBrief(c, ch, shown, past != null, now, (1 - a) * (1 - a))
            c.restoreToCount(save)
            // Only a frame looks at the clock (step), and once the picture's on nothing else may ask for one.
            if (showing) view.postInvalidateDelayed(briefWake(lastKey, SystemClock.uptimeMillis()))
            return false
        }
        if (view.menus.beside()) {        // the menu's at the right: what's on, at the left
            shade(c, bottomShade, 0f, 480 * k, w.toFloat(), h.toFloat())
            drawBeside(c, ch, shown, past != null, behind, now)
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        if (centre.open() && centre.whole()) {        // a page of its own (drawPage), over all of this
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        if (moments.open()) {       // the picture stays clear above them
            shade(c, bottomShade, 0f, 480 * k, w.toFloat(), h.toFloat())
            moments.draw(c)
            c.restoreToCount(save)
            if (showing) view.postInvalidateDelayed(1000 - now % 1000)
            return false
        }
        val up1 = Ui.clamp(rise.value)
        shade(c, topShade, 0f, 0f, w.toFloat(), 240 * k)
        shade(c, foot, 0f, 0f, w.toFloat(), h.toFloat())
        if (up1 > 0.004f) {
            fill.color = Ui.alpha(0xFF000000.toInt(), up1)
            fill.shader = rowShade
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
            fill.shader = null
        }
        drawTop(c, ch, now)
        // A followed team's match on live: its score (Live scores), looked up again every second.
        if (shown !== scoreFor || up - scoreAt > 1000) {
            if (shown !== scoreFor) scoreTitle = if (shown == null) "" else Xtream.fold(shown.title)
            scoreFor = shown
            scoreAt = up
            val s = if (past == null && LiveOptions.scores(live)) LiveScores.get(live).forTitle(scoreTitle) else null
            score = if (s == null || s.state == "pre") null else s
        }
        if (shown !== matchFor || up - matchAt > 5000) {        // the match this show is, for its score and Moments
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
        if (upNext != null && (upNextAt == 0L || up - upNextAt > 1000)) {
            upNextAt = up
            upNextBell = LiveSchedule.has(live, LiveSchedule.REMIND, ch.id, upNext!!.start)
        }
        val hidden = matchHidden(shown, past != null)
        val aimed = line.share()
        val panel = tracks.share()
        c.translate(0f, (1 - a) * (1 - a) * 60 * k)
        c.save()
        c.translate(0f, -40 * up1 * k)
        part(c, (1 - aimed) * (1 - panel) * (1 - up1)) { drawShow(c, ch, p, hidden, now, up) }
        part(c, (1 - panel) * (1 - up1)) { line.draw(c, p, armed() && onBar && !tracks.open() && !rail.open(), if (hidden) null else match, upNext != null && upNextBell) }
        part(c, (1 - aimed) * (1 - up1)) { drawButtons(c) }
        c.restore()
        tracks.draw(c)
        rail.draw(c, up1)
        c.restoreToCount(save)
        if (showing) view.postInvalidateDelayed(1000 - now % 1000)
        return false
    }

    /** A part of it, as solid as [a]. */
    private inline fun part(c: Canvas, a: Float, draw: () -> Unit) {
        if (a <= 0.004f) return
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        draw()
        c.restoreToCount(save)
    }

    /** Two sides of a match, in the name's place. */
    private class Sides(@JvmField val home: String, @JvmField val away: String, @JvmField val homeIn: String, @JvmField val awayIn: String,
                        @JvmField val homeLogo: String, @JvmField val awayLogo: String, @JvmField val homeColor: Int, @JvmField val awayColor: Int,
                        @JvmField val score: String, @JvmField val facts: List<String>)

    /** The match on, null when it isn't one (or it would be spoiled). Played late, the score is the one it had then. */
    private fun sides(p: PlayerLine.Place, hidden: Boolean): Sides? {
        val shown = p.shown()
        if (shown == null || hidden) return null
        val cards = LiveMatchArt.on(live)
        if (cards) LiveMatchArt.keepFresh(live, Runnable { view.postInvalidate() })
        val card = if (cards) LiveMatchCards.find(shown.title, shown.start) else null
        val m = match
        if (m != null && m.homeName.isNotEmpty() && m.awayName.isNotEmpty()) {
            val into = if (p.clock) p.at - shown.start else p.at
            val seen = if (p.behind) LiveMoments.seen(m, into) else m.moments
            val s = score
            val fresh = !p.behind && p.past == null && s != null && s.home == m.home && s.away == m.away
            val last = seen.lastOrNull { it.kind == LiveMoments.GOAL }
            val h = if (fresh) s!!.homeScore else if (p.behind) last?.homeScore ?: 0 else m.homeScore
            val g = if (fresh) s!!.awayScore else if (p.behind) last?.awayScore ?: 0 else m.awayScore
            val clock = if (p.past != null && !p.behind) "FT" else if (p.behind) "" else if (fresh) s!!.clock else if (card != null && card.state != "pre") card.clock else ""
            val goals = seen.filter { it.kind == LiveMoments.GOAL && it.player.isNotEmpty() }.joinToString(", ") { it.player + " " + it.base + (if (it.extra > 0) "+" + it.extra else "") + "'" }
            return Sides(m.homeName, m.awayName, m.home, m.away, m.homeLogo, m.awayLogo, m.homeColor, m.awayColor,
                if (p.clock && into < m.kickOff) "v" else "$h – $g", listOf(clock, card?.league ?: "", goals))
        }
        // The other sports, as Match cards has them: live only.
        if (card == null || card.quiet || !card.drawable() || p.past != null || p.behind || card.state == "post") return null
        return Sides(card.homeName, card.awayName, card.home, card.away, card.homeLogo, card.awayLogo, card.homeColor, card.awayColor,
            if (card.state == "pre") "v" else card.homeScore.toString() + " – " + card.awayScore,
            listOf(if (card.state == "pre") card.pill() else card.clock, card.league))
    }

    /** The channel, the show's name (or the match) and what there is to know of it, over the line. */
    private fun drawShow(c: Canvas, ch: Xtream.Channel, p: PlayerLine.Place, hidden: Boolean, now: Long, up: Long) {
        val more = Ui.grown() - 1
        val shown = p.shown()
        val x = X * k
        val room = (R - X) * k
        val sides = sides(p, hidden)
        drawChannel(c, ch, p, sides != null, hidden, (CHANNEL_Y - 112 * more) * k, now, up)
        // "Competition: A v B": the match is its name, the competition is said under it.
        val whole = if (shown == null || shown.title.isEmpty()) view.nameOf(ch) else shown.title
        val parts = titleParts(whole)
        val isMatch = parts[0].isNotEmpty() && LiveHome.teamsKey(parts[1]) != null
        if (sides != null) drawSides(c, sides, x, (NAME_Y - 26 - 36 * more) * k, room)
        else Marquee.line(c, if (isMatch) parts[1] else whole, x, (NAME_Y - 36 * more) * k, room, name, k, true)

        val words = ArrayList<String>()
        if (sides != null) words.addAll(sides.facts)
        else {
            if (isMatch) words.add(parts[0])
            val ep = LiveEpisode.of(live, shown, true, Runnable { view.postInvalidate() })
            if (ep != null) words.add(ep.label())
        }
        val left = p.end - p.at
        if (p.ofShow || !p.clock) {
            if (live.paused()) words.add(Ui.tr("Termina às ", "Ends ") + Ui.time(now + left) + Ui.tr(" se continuar agora", " if you resume now"))
            else if (!p.clock) words.add(Ui.tr("Termina às ", "Ends ") + Ui.time(now + left))
            else words.add(LiveView.minutesLeft(Math.max(1L, Math.round(left / 60_000.0)).toInt()))
        }
        if (live.speeding()) words.add(Ui.tr("ao vivo de novo em ", "live again in ") + Math.max(1, Math.round(live.behind() * 4 / 60_000f)) + Ui.min())
        val y = FACTS_Y * k
        var fx = x
        if (shown !== ratedFor || (ratedAge < 0 && up - ratedAt > 2000)) {     // its rating: the guide's, else TMDB's
            ratedFor = shown
            ratedAt = up
            ratedAge = LiveTmdb.rating(live, shown, null)
        }
        // What TMDB knows of the show: IMDb's rating, a picture (asked for once; a redraw when it comes).
        val known = if (shown == null || sides != null) null else LiveTmdb.of(live, shown, Runnable { view.postInvalidate() })
        if (known != null && !known.imdb.isEmpty()) fx = LiveShowPage.drawImdb(c, known.imdb, fx, y, facts.textSize * 0.9f, k, look.ink) + 18 * k
        if (sides == null && (ratedAge > 0 || ratedAge == LiveRating.NONE && shown != null && live.lockAge() > 0)) {
            fx = LiveBadge.one(c, LiveRating.label(ratedAge, true), fx, y - Ui.halfCap(facts), 36 * k * (1 + more), look.ink, k) + 18 * k     // "12+"; "No rating" under the lock
        }
        Marquee.line(c, LiveMenus.words(*words.toTypedArray()), fx, y, x + room - fx, facts, k, true)
    }

    /** Its logo, number and name, what the stream is, and how it's played: paused, behind live, when it was. */
    private fun drawChannel(c: Canvas, ch: Xtream.Channel, p: PlayerLine.Place, scored: Boolean, hidden: Boolean, mid: Float, now: Long, up: Long) {
        val y = mid + Ui.halfCap(channel)
        val right = R * k
        var x = X * k
        box.set(x - 6 * k, mid - 27 * k, x + 96 * k, mid + 27 * k)
        x = view.drawLogoBare(c, ch, box, 1f, look.light, true, true) + 18 * k
        val line = (if (ch.num > 0) ch.num.toString() + "  " else "") + view.nameOf(ch)
        val tag = view.tagOf(ch)
        LiveCountry.label(channel, tagLabel)
        x += Marquee.line(c, line, x, y, 620 * k, channel, k)
        if (tag.isNotEmpty()) x = LiveCountry.drawTag(c, tag, x + 12 * k, y, channel, tagLabel, k)
        val how = LiveOptions.streamBadges(live)
        if (how != LiveOptions.BADGES_OFF) {
            val all = live.badges()
            val one = view.badgeOf(ch).orEmpty().ifEmpty { all.firstOrNull() ?: "" }
            val tall = 36 * k * Ui.grown()
            for (b in if (how == LiveOptions.BADGES_ALL && all.isNotEmpty()) all else listOf(one)) if (b.isNotEmpty() && x < right - 700 * k) x = LiveBadge.one(c, b, x + 14 * k, mid, tall, look.ink, k)
        }
        x += 20 * k
        val past = p.past
        val said = ArrayList<String>()
        if (live.paused()) said.add(Ui.tr("Pausado", "Paused"))
        if (p.behind && p.late() >= (if (live.paused()) 60_000 else 5_000)) said.add(PlayerLine.late(p.late()))
        if (past != null && !p.clock) said.add((if (live.recorded()) Ui.tr("Gravado", "Recorded") + ", " else "") + LiveCatchup.dayName(past.start, now) + ", " + Ui.time(past.start))
        if (said.isNotEmpty()) x = pill(c, said.joinToString(", "), x, mid, look.ink, if (look.light) WHITE else INK, false) + 14 * k
        if (past != null && match != null) {       // a button: OK shows the score, and hides it again
            val on = armed() && onScore
            x = pill(c, if (hidden) Ui.tr("Placar escondido", "Score hidden") else Ui.tr("Esconder placar", "Hide score"), x, mid, if (on) look.focus else 0, if (on) look.focusInk else look.ink, on) + 14 * k
        } else if (!scored && score != null && !p.behind) x = pill(c, score!!.line(), x, mid, 0, look.ink, false) + 14 * k
        if (ch !== healthFor || up - healthAt > 3000) {
            healthFor = ch
            healthAt = up
            unstable = ch.id > 0 && LiveHealth.recent(live, ch.id, 10 * 60_000L) > 0
        }
        if (unstable) pill(c, Ui.tr("Instável", "Unstable"), x, mid, 0xFFC77800.toInt(), 0xFF1A1206.toInt(), false)
    }

    /** Words on a pill in `color` (0: a button's plate) at x; returns where it ends. */
    private fun pill(c: Canvas, text: String, x: Float, mid: Float, color: Int, ink: Int, on: Boolean): Float {
        val half = 22 * k * Ui.grown()
        r.set(x, mid - half, x + state.measureText(text) + 36 * k, mid + half)
        if (on) SoftShadow.draw(c, r, half, 18 * k, 6 * k, 0x80000000.toInt())
        if (color == 0) look.plate(c, r, half, k, fill)
        else {
            fill.color = color
            c.drawRoundRect(r, half, half, fill)
        }
        state.color = ink
        c.drawText(text, x + 18 * k, mid + Ui.halfCap(state), state)
        return r.right
    }

    /** The two crests with their names, the score between. */
    private fun drawSides(c: Canvas, s: Sides, x0: Float, mid: Float, room: Float) {
        val crest = 96 * k
        val gap = 28 * k
        val between = points.measureText(s.score) + 2 * 42 * k
        val each = (room - between - 2 * (crest + gap)) / 2
        fun fits(name: String): Boolean = team.measureText(name) <= each
        val short = !fits(s.home) || !fits(s.away)
        val home = if (short && s.homeIn.isNotEmpty()) s.homeIn else s.home
        val away = if (short && s.awayIn.isNotEmpty()) s.awayIn else s.away
        val ground = if (look.light) 0xFFF6F7F9.toInt() else 0xFF14181B.toInt()
        val base = mid + Ui.halfCap(team)
        val redraw = Runnable { view.postInvalidate() }
        var x = x0
        LiveCrest.draw(c, view.context, s.homeLogo, s.homeIn, s.homeColor, x + crest / 2, mid, crest, ground, redraw)
        x += crest + gap
        x += Marquee.line(c, home, x, base, each, team, k, true)
        c.drawText(s.score, x + between / 2, mid + Ui.halfCap(points), points)
        x += between
        x += Marquee.line(c, away, x, base, each, team, k, true) + gap
        LiveCrest.draw(c, view.context, s.awayLogo, s.awayIn, s.awayColor, x + crest / 2, mid, crest, ground, redraw)
    }

    /** The buttons with their names, the focus gliding between them; Channels, under them, said at the right. */
    private fun drawButtons(c: Canvas) {
        val top = ROW_Y * k
        val ht = BUTTON * k
        val mid = top + ht / 2
        val round = LiveTheme.button(ht, LiveTheme.panelRound(16 * k))
        val focused = armed() && !onBar && !onScore && !rail.open()
        for (i in 0 until count) {
            r.set(buttonX(i) * k, top, (buttonX(i) + buttonW(i)) * k, top + ht)
            if (!(focused && i == focus)) look.plate(c, r, round, k, fill)
        }
        if (focused) {
            r.set(focusX.value * k, top, (focusX.value + focusW.value) * k, top + ht)
            SoftShadow.draw(c, r, round, 24 * k, 8 * k, 0x80000000.toInt())
            fill.color = look.focus
            c.drawRoundRect(r, round, round, fill)
        }
        for (i in 0 until count) {
            val b = buttons[i]
            val on = focused && i == focus && Math.abs(focusX.value - buttonX(i)) < 60
            val ink = if (on) look.focusInk else look.ink
            val at = (buttonX(i) + PAD + 17) * k
            val pic = icon(b)
            if (pic == "…") {
                fill.color = ink
                for (d in -1..1) c.drawCircle(at + d * 11 * k, mid, 4 * k, fill)
            } else if (pic == "pause") {
                fill.color = ink
                for (d in 0..1) c.drawRoundRect(at + (-11 + 14 * d) * k, mid - 13 * k, at + (-3 + 14 * d) * k, mid + 13 * k, 2 * k, 2 * k, fill)
            } else Symbols.draw(view.context, c, pic, at, mid, 34 * k, if (b == RECORD && !on) (if (look.light) 0xFFC4231E.toInt() else 0xFFFF6961.toInt()) else ink)
            label.color = ink
            c.drawText(name(b), (buttonX(i) + PAD + ICON_ROOM) * k, mid + Ui.halfCap(label), label)
        }
        label.color = look.ink
        val x = (R - channelsW()) * k
        look.over(label, 7 * k)
        c.drawText(Ui.tr("Canais", "Channels"), x, mid + Ui.halfCap(label), label)
        label.clearShadowLayer()
        stroke.strokeWidth = 3.4f * k
        stroke.color = look.ink
        val ax = (R - 15) * k
        c.drawLine(ax - 10 * k, mid - 4 * k, ax, mid + 6 * k, stroke)
        c.drawLine(ax, mid + 6 * k, ax + 10 * k, mid - 4 * k, stroke)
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
            LiveGlass.card(c, r, 18 * k, fill)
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
        peekPlace.drawPeek(c, n, if (shows == null) -1 else peekAhead - LivePeekCard.firstShown(peekAhead), peekHint, a) { y ->
            val mid = y - Ui.halfCap(meta)
            box.set((X - 6) * k, mid - 25 * k, (X + 90) * k, mid + 25 * k)
            val after = view.drawLogoBare(c, ch, box, 1f, false, true) + 16 * k
            drawNameAndTag(c, (if (ch.num > 0) ch.num.toString() + "  " else "") + view.nameOf(ch), view.tagOf(ch), view.badgeOf(ch), after, y, 1000 * k)
        }
        c.restoreToCount(save)
        if (showing) view.postInvalidateDelayed(1000 - now % 1000)
    }

    private var peekCard: LivePeekCard.Content? = null
    /** The shows the card was made from: others (they've come, or changed) and it's made again at once. */
    private var peekShows: List<Xtream.Program>? = null
    private var peekCardAhead = 0
    private var peekCardAt = 0L
    private var peekHint = ""

    private fun peekContent(ch: Xtream.Channel, now: Long): LivePeekCard.Content {
        val list = view.guideShows.programsOf(ch)
        val at = nowIndex(list)
        val p = peekShow()
        val n = LivePeekCard.Content(ch)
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
        val first = LivePeekCard.firstShown(peekAhead)
        val row: MutableList<LivePeekCard.Later> = ArrayList()
        if (list != null && at >= 0) for (i in at + first until Math.min(list.size, at + first + LivePeekCard.PEEK_SHOWS)) row.add(showCard(ch, list[i], i == at))
        // Its guide still on its way: the row's places, so the card doesn't move when it comes.
        if (list == null) for (i in 0 until LivePeekCard.PEEK_SHOWS) row.add(LivePeekCard.Later("", "", ""))
        n.later = row
        peekHint = if (ahead) Ui.tr("OK para lembrar ou gravar   ·   ◀ ▶ outros programas", "OK to remind or record   ·   ◀ ▶ other shows")
            else if (list != null && row.size > 1) Ui.tr("OK para assistir   ·   ▶ mais tarde", "OK to watch   ·   ▶ later shows") else Ui.tr("OK para assistir", "OK to watch")
        return n
    }

    /** A show as a card in the row: when, its title, what's set for it; OK asks what to do with it. */
    private fun showCard(ch: Xtream.Channel, p: Xtream.Program, onNow: Boolean): LivePeekCard.Later {
        val mark = if (LiveSchedule.has(live, LiveSchedule.RECORD, ch.id, p.start)) "record"
            else if (LiveSchedule.has(live, LiveSchedule.REMIND, ch.id, p.start)) "bell" else ""
        return LivePeekCard.Later(if (onNow) Ui.tr("Agora", "Now") else Ui.time(p.start), p.title, mark)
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
        LiveGlass.card(c, r, rr, fill)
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

    /** Beside the menu, at the picture's foot: the channel, the show and how far it is. */
    private fun drawBeside(c: Canvas, ch: Xtream.Channel, shown: Xtream.Program?, past: Boolean, behind: Boolean, now: Long) {
        val left = X * k
        val room = (1920 - LiveMenu.EDGE - LiveMenu.W - 48) * k - left
        val said = if (past) (if (live.recorded()) Ui.tr("GRAVADO", "RECORDED") else Ui.tr("REPRISE", "CATCH-UP"))
            else if (behind) Ui.tr("ATRASADO", "BEHIND") else Ui.tr("AO VIVO", "LIVE")
        val base = 880 * k
        val wide = badge.measureText(said) + 24 * k
        r.set(left, base - Ui.halfCap(meta) - 20 * k, left + wide, base - Ui.halfCap(meta) + 20 * k)
        fill.color = if (past || behind) 0x59F5F5F7 else LiveTheme.accent
        val round = LiveTheme.panelRound(8 * k)
        c.drawRoundRect(r, round, round, fill)
        c.drawText(said, left + 12 * k, r.centerY() + Ui.halfCap(badge), badge)
        drawNameAndTag(c, (if (ch.num > 0) ch.num.toString() + "  " else "") + view.nameOf(ch), view.tagOf(ch), view.badgeOf(ch), r.right + 16 * k, base, room - wide - 16 * k)
        val name = if (shown == null || shown.title.isEmpty()) return else shown.title
        Marquee.line(c, name, left, 968 * k, room, title, k, true)
        val length = if (past) live.length() else shown.end - shown.start
        val at = if (past) live.position() else now - shown.start - (if (behind) live.behind() else 0L)
        if (length <= 0) return
        fill.color = 0x4DF5F5F7
        c.drawRoundRect(left, 1000 * k, left + room, 1008 * k, 4 * k, 4 * k, fill)
        fill.color = WHITE
        c.drawRoundRect(left, 1000 * k, left + Math.max(8 * k, room * Ui.clamp(at / length.toFloat())), 1008 * k, 4 * k, 4 * k, fill)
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
        LiveGlass.card(c, r, rr, fill)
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
                LiveGlass.card(c, r, round, fill)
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

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    // MARK: - Keys

    /** A key (down) while it shows: ◀ ▶ move between the buttons, OK presses one; false for the rest. */
    fun key(code: Int): Boolean {
        lastKey = SystemClock.uptimeMillis()
        if (!armed()) return false     // shown by itself: the keys do what they do while watching
        if (centre.open()) return centre.key(code)
        if (moments.open()) return moments.key(code)
        if (tracks.open()) return tracks.key(code)
        if (rail.open()) {
            if (rail.key(code)) return true
            if (code != KeyEvent.KEYCODE_DPAD_UP) return false
            rail.close()        // over the groups' names: back to the buttons
            LiveSpeech.say(view, name(buttons[focus]))
            view.invalidate()
            return true
        }
        if (line.aiming()) {        // going along the line: OK (or play) goes there, Back stays (back())
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> line.along(-1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> line.along(1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> line.there()
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {}
                else -> return false
            }
            return true
        }
        if (upDown(code)) return true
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
        if (onBar) {        // the line: ◀ ▶ along it, OK play/pause
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> line.along(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    live.togglePause()     // live TV too: it pauses (the TV keeps it from there)
                    rebuild()
                    view.invalidate()
                }
                else -> return false
            }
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
     * From the top: a match's score, the line, the buttons, the channels. ▲ ▼ go one at a time; ▲ over the first isn't
     * taken (the next channel's info, as ever).
     */
    private fun upDown(code: Int): Boolean {
        val down = code == KeyEvent.KEYCODE_DPAD_DOWN
        if (!down && code != KeyEvent.KEYCODE_DPAD_UP) return false
        val at = if (onScore) JOIN_SCORE else if (onBar) JOIN_BAR else JOIN_BUTTONS
        val to = joinedStep(at, down, live.catchup() != null && match != null, view.canSeek())
        if (to == at) return false
        onScore = to == JOIN_SCORE
        onBar = to == JOIN_BAR
        if (to == JOIN_ROW) rail.show(false)
        else if (to == JOIN_BUTTONS) LiveSpeech.say(view, name(buttons[focus]))
        view.invalidate()
        return true
    }

    private fun moveFocus(dir: Int) {
        val next = Math.max(0, Math.min(count - 1, focus + dir))
        if (next == focus) return
        focus = next
        focusX.target = buttonX(focus)
        focusW.target = buttonW(focus)
        LiveSpeech.say(view, name(buttons[focus]))
        view.invalidate()
    }

    /** Whether button `b` is on the bar now. */
    fun onBar(b: Int): Boolean = (0 until count).any { buttons[it] == b }

    fun press(b: Int) {
        val ch = live.playing() ?: return
        when (b) {
            SOURCE -> {
                view.menus.setting(LiveMenus.SOURCE)
                return
            }
            AUDIO -> {
                tracks.show()
                view.invalidate()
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
                view.menus.player()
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
                view.menus.setting(LiveMenus.SLEEP)
                return
            }
            PICTURE -> {
                view.menus.setting(LiveMenus.PICTURE)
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
            PLAY -> live.togglePause()
            NEXT -> {
                focus = 0
                live.playFollowing()
                return
            }
            START_OVER -> {
                focus = 0
                if (pastShow()) {     // the past show itself, not what's on now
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

    /** Whether what's on can go to a moment of its show: a past show, or a channel with catch-up. */
    private fun goesBack(): Boolean = live.catchup() != null || live.playing() != null && live.playing()!!.archive > 0

    /** How far into show `p` the picture is. */
    private fun placeIn(p: Xtream.Program): Long =
        if (live.catchup() != null) live.position()
        else System.currentTimeMillis() - p.start - (if (live.shifted()) live.behind() else 0L)

    /** Moments: each goal and red card, only those already watched while the rest would spoil the match; OK goes to it. */
    private fun openMoments(guarded: Boolean = false) {
        val p = view.playingShow()
        val m = match
        if (m == null || p == null) return
        val back = goesBack()
        moments.show(m, if (m.homeName.isEmpty() || m.awayName.isEmpty()) p.title else m.homeName + " v " + m.awayName,
            guarded || matchHidden(p, live.catchup() != null), { placeIn(p) }, Runnable {
                revealed = showKey(p)
                moments.unlock()
            }, if (back) LongConsumer { at ->
                hide()
                view.goToMoment(p, Math.max(0L, at - 60_000))
            } else null, if (back) Runnable {
                hide()
                view.highlights.start(m, p)
            } else null, if (!m.event.isEmpty() && LiveOptions.matchCentre(live)) Runnable { openCentre() } else null)
    }

    /** The match's details: asked for first when they'd spoil it. OK in its story plays from there. */
    private fun openCentre() {
        val p = view.playingShow()
        val m = match
        if (m == null || p == null || m.event.isEmpty()) return
        centre.show(m.event, matchHidden(p, live.catchup() != null), Runnable {
            revealed = showKey(p)
            centre.unlock()
            if (moments.open()) moments.unlock()
        }, if (goesBack()) LongConsumer { at ->
            val to = at - p.start + LiveOptions.momentsShift(live) * 1000L - 60_000
            if (at < p.end) {
                hide()
                view.goToMoment(p, Math.max(0L, to))
            }
        } else null)
    }

    /** The match's page, over everything else of the player's, in the look's own colours; it fades out as it closes. */
    fun drawPage(c: Canvas) {
        if (centre.drawn() && view.watching()) centre.draw(c)
    }

    /** The match's page is open: the picture is in its window. */
    fun paged(): Boolean = centre.open()

    /** The match's details for one real match by ESPN's event id, for looking at it on the TV (the test broadcast's). */
    fun testCentre(event: String?, locked: Boolean) {
        show(true)
        centre.show(event, locked, Runnable { centre.unlock() }, null)
    }

    /** The player stays up for so many seconds, to look at it (the test broadcast's; 0: as set). */
    @JvmField var testStays = 0

    /** A stand-in match, for looking at Moments on the TV without one on (the test broadcast's). */
    fun testMoments(count: Int, locked: Boolean) {
        val p = view.playingShow()
        val length = if (live.catchup() != null) live.length() else if (p == null) 60 * 60_000L else p.end - p.start
        testMatch = if (count > 0) LiveMoments.sample(count, length) else null
        match = testMatch
        show(true)
        if (testMatch != null) openMoments(locked)
    }
}
