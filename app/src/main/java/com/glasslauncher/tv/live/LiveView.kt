package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import com.glasslauncher.tv.live.LiveGuideLayout.G_ABOUT_LINES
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
import com.glasslauncher.tv.live.LiveGuideLayout.applyLayout
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.Locale

/**
 * Live TV's screens, drawn over the video (Live), dark like the home screen:
 *  - signing in: the server, username and password, typed on the TV;
 *  - watching, with TiviMate's keys: OK shows what's playing with its buttons (Guide, Start over, Record, LIVE, the
 *    favorite, audio, subtitles…, LiveOverlay); ↑ ↓ show the next and previous channel's info (OK tunes it); the
 *    channel buttons change channel; ◀ the channel list, ▶ the last channel; on the player's bar (OK) ◀ ▶ seek
 *    (◀ live: back into the catch-up), ↓ its buttons; Back the guide; held: OK the menu, ↑ History, ↓ Search;
 *  - the guide (Back): the category's channels as rows, their programs along a time line, the playing channel in a
 *    window at the top right; ◀ held goes into the catch-up (Back: now again); Back goes back to the channel full
 *    screen (before anything plays, it brings the categories); ◀ from now brings the menu
 *    rail and the groups beside it (TiviMate's), and Back there goes back to the guide (with nothing playing, twice
 *    leaves Live TV); held Back, back to the video;
 *  - the channel list (←), TiviMate's: the channels with what's on now, the focused one's schedule and show beside
 *    them, ← the categories; Search (or the remote's Search key) finds channels by name or number;
 *  - the number keys tune a channel by its number (a box at the top right shows which, as you type);
 *  - catch-up: on channels the provider records, the guide goes back in time (←) and OK plays a past program, which
 *    ◀ ▶ skip through and OK pauses.
 * Everything moves on springs (Spring), as on Apple TV and YouTube TV: one white focus glides from item to item (the
 * text under it turns dark exactly where it covers it) and grows a little with a soft shadow; the rows and the time
 * line scroll smoothly; the guide fades in as its grid rises, the list slides in from the left, the player slides up;
 * a new channel fades in from black on its first frame. Nothing is redrawn while nothing moves.
 * Measurements in a 1920×1080 space (k = width / 1920).
 *
 * Each screen is a part in a file of its own (LivePart): LiveSignIn, LiveListPage, the guide (LiveGuidePage, its rows in
 * LiveGuideCells, the categories beside it in LiveGuideGroups, each channel's shows in LiveGuideShows, where it all goes
 * in LiveGuideLayout); and what comes over them: LiveShowMenus, LiveNotices, LiveSubtitles, LiveSleep, LiveVoiceAsk.
 * Here: which one shows, the keys to it, the channels (sorted, hidden, by number) and their logos and names.
 */
internal class LiveView(a: Live) : View(a) {
    companion object {
        private const val SIGN_IN = 0
        const val WATCH = 1
        const val LIST = 2
        const val GUIDE = 3
        const val SETTINGS = 4
        private const val MARGIN = 80f
        // The channel list (TiviMate's): the categories' column, the channels' panel and its header, the schedule beside it.
        const val GR_W = 500f
        const val GR_TOP = 40f
        const val GR_STEP = 78f
        private const val EXIT_MS = 2000L
        const val WHITE = 0xFFF5F5F7.toInt()
        const val DIM = 0x99FFFFFF.toInt()
        private const val DIGITS_MS = 1600L
        const val DAY = 24 * 3600_000L
        private const val SKIP_BACK = 10_000L
        private const val SKIP_AHEAD = 30_000L
        /** Search, over the channel list's categories. */
        const val SEARCH_ROW = -1
        const val GP_W = 600f

        private fun folded(ch: Xtream.Channel): String {
            return ch.key
        }

        private const val STILL_AFTER_MS = 12_000L
        private const val KEEP_OPENING_MS = 6_000L

        /** Glassio's ease-out (cubic-bezier 0.2, 0.8, 0.2, 1), for its page change's timing. Pure. */
        @JvmStatic
        fun pageEase(t: Float): Float {
            if (t <= 0f) return 0f
            if (t >= 1f) return 1f
            var lo = 0f
            var hi = 1f
            var u = t
            for (i in 0 until 18) {      // the curve's u for x = t
                u = (lo + hi) / 2f
                val x = 3 * (1 - u) * (1 - u) * u * 0.2f + 3 * (1 - u) * u * u * 0.2f + u * u * u
                if (x < t) lo = u else hi = u
            }
            return 3 * (1 - u) * (1 - u) * u * 0.8f + 3 * (1 - u) * u * u * 1f + u * u * u
        }

        /** 1:05:09, or 05:09 under an hour. */
        @JvmStatic
        fun clock(ms: Long): String {
            val s = Math.max(0L, ms / 1000)
            val h = s / 3600
            val m = s / 60 % 60
            val mm = (if (m < 10) "0" else "") + m
            val ss = (if (s % 60 < 10) "0" else "") + s % 60
            return if (h > 0) "$h:$mm:$ss" else "$mm:$ss"
        }

        // Glassio 3's list: categories and channels side by side, in the 1920 space.

        /** What's red on the screens: on a red focus, the focus's text color. */
        fun accent(onFocus: Boolean): Int {
            return if (onFocus && LiveTheme.redFocus()) LiveTheme.ink else LiveTheme.accent
        }

        /** The keys with a long press while watching (TiviMate's): they act when let go, or held, at once. */
        private fun holdable(code: Int): Boolean {
            return ok(code) || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_MENU
        }

        fun ok(code: Int): Boolean {
            return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        }

        /** 0 to 9 for the number keys (the remote's and a keyboard's number pad), else -1. */
        private fun digit(code: Int): Int {
            if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) return code - KeyEvent.KEYCODE_0
            if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) return code - KeyEvent.KEYCODE_NUMPAD_0
            return -1
        }

        fun fold(s: String?): String {
            return Xtream.fold(s)
        }

        /** A show's own page; another airing on it opens that one's choices (on now: watched). */
        /** A guide title as words to search for: without "New:" / "Live:" in front, or a year or episode after it. Pure. */
        @JvmStatic
        fun searchName(title: String?): String {
            var t = title?.jtrim() ?: ""
            t = t.replaceFirst(Regex("(?i)^(new|live|premiere|movie|film)\\s*[:\\-]\\s*"), "")
            t = t.replaceFirst(Regex("\\s*\\((19|20)\\d\\d\\)\\s*$"), "")
            t = t.replaceFirst(Regex("(?i)\\s+[\\-:]?\\s*S\\d{1,2}\\s*\\.?\\s*E\\d{1,4}\\b.*$"), "")
            return if (t.jtrim().isEmpty()) (title?.jtrim() ?: "") else t.jtrim()
        }
        const val HOUR = 3600_000L

        /**
         * The guide's filters (Sling's, YouTube TV's): All, then Favorites, Sports, Movies, News, Kids across every
         * channel; gChips while the focus is on them (↑ from the top row), gFiltered the channels the filter keeps.
         */
        const val F_ALL = 0

        /** The focus's fill and line where it's soft: grey, its edge in the theme's colour. */
        const val SOFT = 0xFF3A3A40.toInt()

        /** The program on at `time` (or, before any starts, the first one), as an index; -1 = none. */
        fun programAt(list: List<Xtream.Program>?, time: Long): Int {
            if (list == null) return -1
            for (i in 0 until list.size) if (list[i].end > time) return i
            return -1
        }

        /** How far back the channel's catch-up goes: its days, or now (none). */
        fun catchupFrom(channel: Xtream.Channel, now: Long): Long {
            return if (channel.archive > 0) now - channel.archive * DAY else now
        }

        /** Whether program `p` (over) can play from the channel's catch-up. */
        @JvmStatic
        fun replayable(channel: Xtream.Channel, p: Xtream.Program, now: Long): Boolean {
            return channel.archive > 0 && p.end <= now && p.start >= catchupFrom(channel, now)
        }

        @JvmStatic
        fun minutesLeft(minutes: Int): String {
            val h = if (minutes >= 60) (minutes / 60).toString() + "" else ""
            val m = (minutes % 60).toString() + ""
            if (Ui.ru) return "Осталось " + (if (h.isEmpty()) "" else "$h ч ") + m + " мин"
            if (Ui.es) return "Quedan " + (if (h.isEmpty()) "" else "$h h ") + m + " min"
            if (Ui.de) return "Noch " + (if (h.isEmpty()) "" else "$h Std. ") + m + " Min."
            if (Ui.fr) return "Encore " + (if (h.isEmpty()) "" else "$h h ") + m + " min"
            if (Ui.it) return "Mancano " + (if (h.isEmpty()) "" else "$h h ") + m + " min"
            if (Ui.en) return (if (h.isEmpty()) "" else "$h h ") + m + " min left"
            return "Faltam " + (if (h.isEmpty()) "" else "$h h ") + m + " min"
        }

        @JvmStatic
        fun item(kind: String?, channel: Xtream.Channel?, p: Xtream.Program): LiveSchedule.Item {
            val it = LiveSchedule.Item()
            it.kind = kind
            it.ch = channel
            it.start = p.start
            it.end = p.end
            it.title = p.title
            it.about = p.about
            return it
        }

        /** Matches for `typed` among the guide's channels ({id, name, source}), at most `max`. Pure. */
        @JvmStatic
        fun guideSearch(typed: String?, all: List<Array<String>>, max: Int): MutableList<Array<String>> {
            val out: MutableList<Array<String>> = ArrayList()
            val q = Xtream.fold(typed ?: "").jtrim()
            if (q.isEmpty()) return out
            for (g in all) {
                if (Xtream.fold(g[1]).contains(q) || g[0].contains(q.replace(' ', '.')) || g[0].contains(q)) {
                    out.add(g)
                    if (out.size >= max) break
                }
            }
            return out
        }

        fun scroll(focus: Int, top: Int, rows: Int, size: Int): Int {
            var top = top
            if (focus < top + 1) top = focus - 1
            else if (focus > top + rows - 2) top = focus - rows + 2
            return Math.max(0, Math.min(Math.max(0, size - rows), top))
        }

        /** A channel's letters where there's no logo, its country aside ("CAR: TRINITY TV" is TR). */
        fun initials(name: String?): String {
            val n = LiveCountry.splitCached(name, false).name.replace(Regex("[^\\p{L}\\p{N} ]"), " ").jtrim()
            if (n.isEmpty()) return "TV"
            val words = n.jsplit("\\s+")
            var s = words[0].substring(0, Math.min(2, words[0].length))
            if (words.size > 1 && s.length == 1) s += words[1][0]
            return s.uppercase(java.util.Locale.ROOT)
        }
    }

    val live: Live = a
    /** The guide. */
    @JvmField val guidePage = LiveGuidePage(this)
    /** The guide's rows, drawn. */
    @JvmField val guideCells = LiveGuideCells(this)
    /** The categories beside the guide. */
    @JvmField val guideGroups = LiveGuideGroups(this)
    /** The channel list. */
    @JvmField val listPage = LiveListPage(this)
    /** Each channel's shows. */
    @JvmField val guideShows = LiveGuideShows(this)
    val nextChannels = LiveNextChannels(this)
    /** A channel's and a show's menus. */
    @JvmField val showMenus = LiveShowMenus(this)
    @JvmField val menus = LiveMenus(this)
    /** Asked by voice. */
    @JvmField val voiceAsk = LiveVoiceAsk(this)
    /** The subtitles on screen. */
    @JvmField val subtitles = LiveSubtitles(this)
    /** Messages and cards over the picture. */
    @JvmField val notices = LiveNotices(this)
    /** The sleep timer. */
    @JvmField val sleepTimer = LiveSleep(this)
    /** Signing in. */
    @JvmField val signInPage = LiveSignIn(this)
    /** Going into Live TV, until its first picture. */
    @JvmField val opening = LiveOpening(this)
    var mode = WATCH
    var k = 1f
    var w = 0
    var h = 0

    // Motion: the screen coming in (0 → 1) or going (→ 0, then `closingTo`); a new channel fading in from black.
    val appear = Spring.enter(1f)
    private val dip = Spring(0.24f, 1f, 0f)
    var closingTo = -1
    private var lastFrame: Long = 0

    // The list: which column has the focus (0 categories, 1 channels), each one's focused row and first visible row;
    // the springs that slide the focus (row, column) and scroll each column.
    var lineup: Xtream.Lineup? = null
    var playCat = 0
    @JvmField var status = ""
    private var buffering = false
    private var spinAt: Long = 0
    private var backAt: Long = 0

    // Typing a channel number: the digits so far and the channel they tune (shown as you type), when the last came.
    private var digits = ""
    private var digitsChannel: Xtream.Channel? = null
    private var digitsAt: Long = 0
    private val digitsDone = Runnable { commitDigits() }
    // Recordings: a category of its own (after Search), a stand-in channel per recording (its id below zero).
    /** The rows made from rules (LiveSmart), when there are any. */
    private val smartGroup = Xtream.Category()
    // History: the channels watched lately (the remote's long ↑, TiviMate's), after Recordings.
    val history = Xtream.Category()

    // OK in the guide acts when it's let go (held: in or out of the favorites); only if it was pressed there.
    var okDown = false
    var okHeld = false

    private lateinit var title: Paint
    lateinit var bigTitle: Paint
    private lateinit var warn: Paint
    lateinit var label: Paint
    lateinit var labelOn: Paint
    lateinit var small: Paint
    lateinit var number: Paint
    lateinit var numberOn: Paint
    private lateinit var pillText: Paint
    lateinit var fill: Paint
    lateinit var glow: Paint
    private lateinit var spinner: Paint
    lateinit var line: Paint
    private lateinit var typed: Paint
    val dayFormat = java.text.SimpleDateFormat("EEEE, d MMM", Ui.locale())
    /** The guide's day, short (Sun, 25 Oct), in the language's own order. */
    val dayShort = java.text.SimpleDateFormat(
        android.text.format.DateFormat.getBestDateTimePattern(Ui.locale(), "EEEdMMM"), Ui.locale())
    /** The screen the settings were opened from (WATCH, GUIDE or LIST), to go back to. */
    private var settingsFrom = LIST
    /** A key held while watching (TiviMate's long presses): which, and whether its long press already acted. */
    var pressCode = -1
    var pressLong = false
    private var backLong = false
    lateinit var fit: TextPaint
    val r = RectF()
    val box = RectF()
    val dst = RectF()
    val focusRect = RectF()

    /** Live TV's own settings (the categories' last row), drawn here when mode is SETTINGS. */
    val settings: LiveSettings
    /** What's playing and its buttons, over the video while watching. */
    @JvmField val overlay: LiveOverlay
    /** Play all moments, one after another. */
    @JvmField val highlights = LiveHighlights(this)
    /** Every category, the hidden ones too (lineup.categories leaves those out). */
    private val allCategories: MutableList<Xtream.Category> = ArrayList()

    fun release() {
        guideShows.epgIo.shutdownNow()
        guideShows.afterRows.shutdownNow()
    }

    // MARK: - What Live tells it

    fun showSignIn() {
        // Shown at once, whatever was fading out: Add a playlist closes the settings first, and that fade, still going,
        // took the screen back to the (now empty) player when it ended, a black screen.
        closingTo = -1
        appear.snap(1f)
        appear.target = 1f
        mode = SIGN_IN
        signInPage.field = 0
        signInPage.sField.snap(0f)
        signInPage.signKind = Xtream.kind(context)
        signInPage.server = Xtream.server(context)
        signInPage.user = Xtream.second(context)
        signInPage.pass = ""
        status = ""
        invalidate()
    }

    fun setLineup(l: Xtream.Lineup, categoryId: String?, again: Boolean) {
        // The same playlist's list, read again (`again`): where the guide and the list were, to be put back.
        val had = again && lineup != null
        val guideId = if (had) idAt(guidePage.gCat) else null
        val guideCh = if (had) guidePage.guideChannels().getOrNull(guidePage.gRow)?.id else null
        val listCat = listPage.cat
        val listId = if (had) idAt(listCat) else null
        val listCh = if (had && listCat >= 0) listPage.channels().getOrNull(listPage.ch)?.id else null
        val listAt = listPage.ch
        val playId = if (had) idAt(playCat) else null
        lineup = l
        categoryCountry = l.countries ?: LiveCountry.categories(l)     // made with the list, off this thread
        val forHome = categoryCountry
        val app = context.applicationContext
        Thread({ LiveCountry.saveCategories(app, forHome) }, "live-countries").start()
        history.id = "history"
        history.name = Ui.tr("Histórico", "History")
        if (!l.categories.contains(history)) l.categories.add(Math.min(2, l.categories.size), history)
        refreshHistory()
        smartGroup.id = "smart"
        smartGroup.name = Ui.tr("Canais inteligentes", "Smart channels")
        smartGroup.channels.clear()
        smartGroup.channels.addAll(LiveSmart.channels(context))
        for (ch in smartGroup.channels) l.byId[ch.id] = ch
        l.categories.remove(smartGroup)
        if (!smartGroup.channels.isEmpty()) l.categories.add(Math.min(3, l.categories.size), smartGroup)
        providerOrder.clear()
        providerOrder.addAll(l.categories)
        val every = l.every()
        position.clear()
        for (i in 0 until every.size) position[every[i]] = i
        sort()
        // The saved category; without one, Favorites when there are any, else all channels.
        var at = if (!l.categories.isEmpty() && !l.categories[0].channels.isEmpty()) 0 else Math.min(1, l.categories.size - 1)
        for (i in 0 until l.categories.size) if (l.categories[i].id == shownId(categoryId)) at = i
        listPage.cat = Math.max(0, at)
        playCat = listPage.cat
        val playing = live.playing()
        listPage.ch = 0
        if (playing != null) {
            val list = l.categories[listPage.cat].channels
            for (i in 0 until list.size) if (list[i].id == playing.id) listPage.ch = i
        }
        if (had) {
            playCat = indexOf(playId)
            guidePage.relisted(indexOf(guideId), guideCh)
            if (mode == LIST) {
                if (listCat < 0) listPage.cat = listCat
                else {
                    listPage.cat = indexOf(listId)
                    val list = listPage.channels()
                    val i = list.indexOfFirst { it.id == listCh }
                    listPage.ch = if (i >= 0) i else Math.max(0, Math.min(listAt, list.size - 1))
                }
            }
        }
        if (mode == SIGN_IN) mode = WATCH
        listPage.keepVisible()
        listPage.aimList(true)
        invalidate()
    }

    // The provider's order of the categories and of the channels (their place in All channels), for sorting back.
    private val providerOrder: MutableList<Xtream.Category> = ArrayList()
    private val position: MutableMap<Xtream.Channel, Int> = HashMap()

    /**
     * The categories and their channels in the order picked in the settings (by name, by number, or the provider's);
     * Favorites keep the order they were put in. Each country's categories go together, when that's on. Then the hidden
     * categories leave.
     */
    private fun sort() {
        val byChannel = LiveOptions.channelSort(context)
        val byCategory = LiveOptions.categorySort(context)
        allCategories.clear()
        val mine: MutableList<Xtream.Category> = ArrayList()
        for (i in 0 until providerOrder.size) {
            val cg = providerOrder[i]
            if (i < 2 || cg === history || cg === smartGroup) allCategories.add(cg) else mine.add(cg)
        }
        if (byCategory == LiveOptions.BY_NAME) {
            // Each one's key once, not twice per comparison (LiveCountry.categorySortKey).
            val key: MutableMap<Xtream.Category, String> = java.util.IdentityHashMap()
            for (cg in mine) key[cg] = LiveCountry.categorySortKey(cg.name)
            Collections.sort(mine) { a, b -> key[a]!!.compareTo(key[b]!!) }
        }
        if (LiveOptions.byCountry(context)) {        // your own groups, then each country's together
            val yours = mine.filter { LiveGroups.isOne(it) }
            val theirs = mine.filter { !LiveGroups.isOne(it) }
            val name: ((String) -> String)? = if (byCategory == LiveOptions.BY_NAME) { code -> LiveListRules.country(code, Ui.locale()) } else null
            allCategories.addAll(yours)
            val own = LiveCountry.code(java.util.Locale.getDefault().country, false) ?: ""
            for (i in LiveListRules.byCountry(theirs.map { categoryCountry[it.id] ?: "" }, own, name)) allCategories.add(theirs[i])
        } else {
            allCategories.addAll(mine)
        }
        val order: Comparator<Xtream.Channel>
        if (byChannel == LiveOptions.BY_NAME) {
            order = Comparator { a, b ->
                val c = folded(a).compareTo(folded(b))
                if (c != 0) c else Integer.compare(place(a), place(b))
            }
        } else if (byChannel == LiveOptions.BY_NUMBER) {    // channels without a number last
            order = Comparator { a, b ->
                if (a.num == b.num) Integer.compare(place(a), place(b))
                else if (a.num <= 0) 1 else if (b.num <= 0) -1 else Integer.compare(a.num, b.num)
            }
        } else {
            order = Comparator { a, b -> Integer.compare(place(a), place(b)) }
        }
        for (i in 1 until providerOrder.size) {
            val cg = providerOrder[i]
            if (cg !== history) Collections.sort(cg.channels, order)
        }
        channelOrder = order
        joinedCountry.clear()
        joinIds = LiveJoin.ids(providerOrder.filter { isProviders(it) })
        filterHidden()
    }

    private fun place(ch: Xtream.Channel): Int {
        val p = position[ch]
        return p ?: Int.MAX_VALUE
    }


    /** The sort changed in the settings: everything in the new order, the focus on the same channels. */
    fun sortChanged() {
        if (lineup == null) return
        val catId = idAt(listPage.cat)
        val playId = idAt(playCat)
        val guideId = idAt(guidePage.gCat)
        var list = listPage.channels()
        var rows = guidePage.guideChannels()
        val focused = if (listPage.ch < list.size) list[listPage.ch] else null
        val guideRow = if (guidePage.gRow < rows.size) rows[guidePage.gRow] else null
        sort()
        if (listPage.cat >= 0) listPage.cat = indexOf(catId)
        playCat = indexOf(playId)
        guidePage.gCat = indexOf(guideId)
        list = listPage.channels()
        listPage.ch = Math.max(0, list.indexOf(focused))
        rows = guidePage.guideChannels()
        guidePage.gRow = Math.max(0, rows.indexOf(guideRow))
        invalidate()
    }

    /** The country a category stands under in the channel list and the guide: "" for none, null where there are no countries (your own, or the setting off). */
    fun countryGroup(cg: Xtream.Category): String? {
        if (cg === history || cg === smartGroup || LiveGroups.isOne(cg) || !LiveOptions.byCountry(context)) return null
        if (cg === allCategories.getOrNull(0) || cg === allCategories.getOrNull(1)) return null
        return codeOf(cg)
    }

    /** A country's heading over its categories (the channel list's, the guide's). */
    fun countryHeading(code: String): String = if (code.isEmpty()) Ui.tr("Outras", "Other")
        else if (code == LiveCountry.ARABIC) Ui.tr("Árabe", "Arabic") else if (code == LiveCountry.CARIBBEAN) Ui.tr("Caribe", "Caribbean") else LiveListRules.country(code, Ui.locale())

    /** A category's name without its country, for under that heading. */
    fun plainCategory(name: String?): String = LiveCountry.splitCached(name ?: "", true).name.ifEmpty { name ?: "" }

    /** History's channels: the ones watched lately, as the lineup shows them (the latest first). */
    fun refreshHistory() {
        history.channels.clear()
        if (lineup == null) return
        for (r in Xtream.recent(context)) {
            val ch = lineup!!.find(r.id)
            if (ch != null && !lineup!!.away.contains(ch.id) && !history.channels.contains(ch)) history.channels.add(ch)
        }
    }

    /** The lineup without the categories hidden in the settings (Favorites, All channels and Search always stay; LiveHide empties those of their channels). */
    private fun filterHidden() {
        val hidden = LiveOptions.hidden(context)
        val shown = ArrayList<Xtream.Category>()
        for (i in 0 until allCategories.size) {
            val cg = allCategories[i]
            if (i < 2 || cg === history || cg === smartGroup || !hidden.contains(cg.id)) shown.add(cg)
        }
        joinedInto.clear()
        lineup!!.categories.clear()
        lineup!!.categories.addAll(if (LiveOptions.joinCategories(context)) LiveJoin.join(shown, LiveOptions.apartCategories(context), { isProviders(it) }, joinIds) else shown)
        for (cg in lineup!!.categories) if (cg is LiveJoin.Joined) {
            for (m in cg.members) joinedInto[m.id!!] = cg.id!!
            categoryCountry[cg.members[0].id]?.let { code -> if (categoryCountry[cg.id] != code) joinedCountry[cg.id!!] = code }
            if (LiveOptions.channelSort(context) != LiveOptions.PROVIDER) Collections.sort(cg.channels, channelOrder)
        }
        catsStamp++
    }

    /** What a joined category's pieces go by now (their ids to its own), and its country when its id is another's. */
    private val joinedInto = HashMap<String, String>()
    private val joinedCountry = HashMap<String, String>()
    private var joinIds: Map<String, String> = emptyMap()
    private var channelOrder: Comparator<Xtream.Channel> = Comparator { _, _ -> 0 }
    /** The categories changed: the lines they stand in are made again (LiveCats). */
    var catsStamp = 0
        private set

    /** The id a category is shown under: a joined one's for its pieces. */
    fun shownId(id: String?): String? = joinedInto[id] ?: id

    /** One of the provider's, not Glassio's own or a group of yours. */
    fun isProviders(cg: Xtream.Category): Boolean = cg !== allCategories.getOrNull(0) && cg !== allCategories.getOrNull(1) && cg !== history && cg !== smartGroup && !LiveGroups.isOne(cg)

    /** The key of the ones `cg` was joined with, now shown apart by choice; null when it wasn't. */
    fun apartKey(cg: Xtream.Category): String? {
        if (!LiveOptions.joinCategories(context) || !isProviders(cg)) return null
        val apart = LiveOptions.apartCategories(context)
        return if (apart.isEmpty()) null else LiveJoin.keysOf(cg.name ?: "").firstOrNull { apart.contains(it) }
    }

    private fun codeOf(cg: Xtream.Category): String = joinedCountry[cg.id] ?: categoryCountry[cg.id] ?: ""

    /** The pinned ones in this order: all there are (pins()), the ones not shown now (hidden, another playlist's) too. */
    fun setPins(ids: List<String>) {
        LiveOptions.setPins(context, ids)
        catsStamp++
    }

    /** The groups in this order, picked by moving one; the ones another playlist has keep theirs, after them. */
    fun setGroupOrder(ids: List<String>) {
        LiveOptions.setGroupOrder(context, ids + LiveOptions.groupOrder(context).filter { !ids.contains(it) })
        LiveOptions.setGroupSort(context, LiveFold.YOURS)
        catsStamp++
    }

    /** The pinned categories (and groups) as they're shown now, in their order. */
    fun pins(): List<String> = LiveOptions.pins(context).map { shownId(it)!! }.distinct()

    /** The categories in the lines the channel list (`search`: Search over them) and the guide show them in. */
    fun foldCategories(search: Boolean, pins: List<String>, order: List<String>? = null): LiveFold.Group {
        val country = LiveOptions.byCountry(context)
        val items = lineup!!.categories.mapIndexed { i, cg -> LiveFold.Item(i, cg.id ?: "", if (!isProviders(cg)) null else if (country) codeOf(cg) else "", cg.name ?: "") }
        return LiveFold.build(items, pins, LiveCountry.code(java.util.Locale.getDefault().country, false) ?: "", country && LiveOptions.foldCategories(context), search,
            if (order != null) LiveFold.YOURS else LiveOptions.groupSort(context), order ?: LiveOptions.groupOrder(context), ::groupName)
    }

    /** What's over some categories: a country, what's pinned, or the rest. */
    fun categoryHeading(heading: String): String = when (heading) {
        LiveFold.PINNED -> Ui.tr("Fixadas", "Pinned")
        LiveFold.BROWSE -> Ui.tr("Explorar", "Browse")
        else -> countryHeading(heading)
    }

    /** A folded group's name. */
    fun groupName(key: String): String = when (key) {
        LiveFold.COUNTRIES -> Ui.tr("Outros países", "Other countries")
        LiveFold.ALL_DAY -> Ui.tr("Canais 24/7", "24/7 channels")
        LiveFold.LEAGUES -> Ui.tr("Ligas", "Leagues")
        LiveFold.SPORTS -> Ui.tr("Mais esportes", "More sports")
        LiveFold.STREAMING -> Ui.tr("Streaming", "Streaming")
        LiveFold.EVENTS -> Ui.tr("Eventos e rádio", "Events and radio")
        LiveFold.REST -> Ui.tr("Outras", "Other")
        "w:Local" -> Ui.tr("Emissoras locais", "Local stations")
        else -> if (key.startsWith("c:")) countryHeading(key.substring(2)) else key.substringAfter(':')
    }

    /** The country of a group that's in that country's ("Local stations" of the US), for its tag. */
    fun groupTag(g: LiveFold.Group): String = if (g.id != g.key && g.id.startsWith("c:")) g.id.substring(2).substringBefore('\t') else ""

    /** A category by itself: its name without the provider's own words before it, and its country's tag. */
    fun shortCategory(cg: Xtream.Category): String =
        if (!isProviders(cg) || !LiveCountry.on(context)) nameOfCategory(cg.name) else LiveFold.label(cg.name ?: "", "")

    fun shortTag(cg: Xtream.Category): String = if (!isProviders(cg) || !LiveCountry.on(context)) "" else codeOf(cg)

    /** A category was hidden or shown, joined, or pinned: the list changes, the focus stays on the same categories (by id). */
    fun hiddenChanged() {
        if (lineup == null) return
        val catId = idAt(listPage.cat)
        val playId = idAt(playCat)
        val guideId = idAt(guidePage.gCat)
        filterHidden()
        if (listPage.cat >= 0) listPage.cat = indexOf(catId)
        playCat = indexOf(playId)
        guidePage.gCat = indexOf(guideId)
        listPage.listChanged()
        guideGroups.changed()
        invalidate()
    }

    /** Hides `ch`: out of every list at once, the focus on the next; the saved list, the home screen and the alerts follow (syncHidden). */
    fun hideChannel(ch: Xtream.Channel) {
        val l = lineup ?: return
        LiveOptions.hideChannel(context, ch, ch.name ?: "")
        if (live.playing()?.id == ch.id) {
            goneId = ch.id
            goneAt = l.categories.getOrNull(playCat)?.channels?.indexOfFirst { it.id == ch.id } ?: -1
        }
        val ids = setOf(ch.id)
        if (l.everyone == null) l.everyone = ArrayList(l.all())
        l.away = HashSet(l.away).apply { add(ch.id) }
        for (list in listOf(allCategories, providerOrder)) LiveHide.takeOut(list, ids) { it === history || it === smartGroup }
        history.channels.removeAll { it.id == ch.id }
        hiddenChanged()
        guidePage.relisted(guidePage.gCat, null)
        settings.syncHidden()
    }

    // The playing channel, hidden: where it was in the list ↑ ↓ go through, so they go on from there.
    private var goneId = -1
    private var goneAt = -1

    private fun idAt(i: Int): String? {
        return if (i >= 0 && i < lineup!!.categories.size) lineup!!.categories[i].id else ""
    }

    /** The category with `id` (a hidden one: All channels). */
    private fun indexOf(wanted: String?): Int {
        val id = shownId(wanted)
        for (i in 0 until lineup!!.categories.size) if (lineup!!.categories[i].id!! == id) return i
        return Math.min(1, lineup!!.categories.size - 1)
    }

    /** The provider's own categories, hidden ones too: what the settings list. */
    fun providerCategories(): MutableList<Xtream.Category> {
        val out: MutableList<Xtream.Category> = ArrayList()
        for (i in 2 until allCategories.size) {
            val cg = allCategories[i]
            if (cg !== history) out.add(cg)
        }
        return out
    }

    fun lineup(): Xtream.Lineup? {
        return lineup
    }

    /** The channels ↑ ↓ go through, and the guide opens on: category `id` (Favorites, from the home screen's row). */
    fun useCategory(wanted: String?) {
        if (lineup == null) return
        val id = shownId(wanted)
        for (i in 0 until lineup!!.categories.size) if (lineup!!.categories[i].id!! == id) playCat = i
    }

    /** The category the playing channel was picked from (saved with it). */
    /**
     * A channel plays: its own group (the provider's category it's in) becomes the one the guide, the list and
     * channel up / down follow, wherever it was picked (Favorites, History, Search); one hidden: as it was.
     */
    fun followGroup(ch: Xtream.Channel?) {
        if (lineup == null || ch == null || ch.category == null || ch.category!!.isEmpty()) return
        for (i in 2 until lineup!!.categories.size) {
            val cg = lineup!!.categories[i]
            if (cg === history) continue
            if (shownId(ch.category) == cg.id) {
                playCat = i
                return
            }
        }
    }

    fun categoryId(): String? {
        return if (lineup == null || playCat >= lineup!!.categories.size) "" else lineup!!.categories[playCat].id
    }

    /** A channel (or program) starts, or a key while watching: what's playing shows over the video. */
    fun showBanner(c: Xtream.Channel?) {
        val past = live.catchup()
        LiveSpeech.say(this, LiveSpeech.join(spoken(c), if (past == null) "" else past.title))
        if (opening.on() || opening.takes()) {       // the channel and what's on are on it already
            if (mode == WATCH && overlay.visible()) overlay.hide()
            menus.channelChanged()
            invalidate()
            return
        }
        overlay.brief()     // drawn only while watching: from the guide or the list, it shows as they go
        invalidate()
    }

    /** The player's tracks changed: the overlay's buttons (audio, subtitles) and the stream's tags follow. */
    fun tracksChanged() {
        overlay.refresh()
    }

    /** A channel starts: the video goes to black until its first frame (tuned), so nothing half-decoded shows. */
    fun tuning() {
        opening.tuning()
        dip.snap(1f)
        tunedAt = 0
        tuningAt = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** The new channel's first frame is on screen: it fades in. */
    fun tuned() {
        dip.target = 0f
        opening.arrived()
        if (dip.value > 0.5f) tunedAt = android.os.SystemClock.uptimeMillis()
        removeCallbacks(keepOpening)
        postDelayed(keepOpening, KEEP_OPENING_MS)
        nextChannels.settled()
        invalidate()
    }

    /** Once it's been on for a moment: what Live TV opens with next time. */
    private val keepOpening = Runnable { opening.keep() }

    fun isBuffering(): Boolean = buffering

    /** The player's bar, a menu or a number is up: nothing covers the screen behind it. */
    fun busyOver(): Boolean = overlay.tall() || overlay.peeking() != null || menus.beside() || !digits.isEmpty()

    fun loadingWords(): String = Ui.tr("Carregando os canais…", "Loading channels…")

    fun setStatus(s: String?) {
        status = s ?: ""
        if (!status.isEmpty()) LiveSpeech.say(this, status)
        invalidate()
    }

    /** A channel that keeps loading: since when (its retries in between count as the same wait), and for which channel. */
    private var troubleSince: Long = 0
    private var bufferEnded: Long = 0
    private var troubleFor: Xtream.Channel? = null

    /** Under the spinner, once a channel has kept you waiting: what's happening and the way out. */
    private fun drawStillTrying(c: Canvas, cx: Float, y: Float, up: Long) {
        val on = live.playing()
        if (on !== troubleFor) {
            troubleFor = on
            troubleSince = up
        }
        if (up - troubleSince < STILL_AFTER_MS) return
        var s = Ui.tr("Ainda tentando este canal  ·  ▲ ▼ para outro", "Still trying this channel  ·  ▲ ▼ for another")
        if (mode == GUIDE || mode == LIST || menus.beside()) s = Ui.tr("Ainda tentando este canal", "Still trying this channel")      // ▲ ▼ move along there
        small.textAlign = Paint.Align.LEFT
        c.drawText(s, cx - small.measureText(s) / 2, y, small)
    }

    fun setBuffering(on: Boolean) {
        if (on == buffering) return
        buffering = on
        val nowUp = SystemClock.uptimeMillis()
        if (!on) bufferEnded = nowUp
        else if (nowUp - bufferEnded > 3000) troubleSince = nowUp
        spinAt = SystemClock.uptimeMillis()
        invalidate()
    }

    /** Another screen comes in: it fades (and slides) in from nothing. */
    /**
     * Settings left for another screen, whichever way (Back, or Home and then a channel picked there): the video comes
     * out of their window. Only Back did it, and a channel opened over them played on in the small window.
     */
    private fun leftSettings(next: Int) {
        live.setBeside(if (next == LIST) LiveListPage.window() else null)
        if (mode != SETTINGS || next == SETTINGS) return
        settings.closed()
        settingsFromHome = false
    }

    fun enter(next: Int) {
        leftSettings(next)
        if (mode != next || closingTo >= 0) appear.snap(0f)
        appear.target = 1f
        closingTo = -1
        mode = next
    }

    /** The screen goes (fading out), then `next` takes over. */
    fun leave(next: Int) {
        leftSettings(next)
        closingTo = next
        appear.target = 0f
        invalidate()
    }

    // MARK: - Size and paints

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        w = width
        h = height
        k = w / 1920f
        Ui.unit = k
        title = Ui.text(Ui.displaySemibold, 46 * k, WHITE)
        bigTitle = Ui.text(Ui.displaySemibold, 64 * k, WHITE)
        warn = Ui.text(Ui.regular, 24 * k, 0xFFFFC266.toInt())
        label = Ui.text(Ui.medium, 28 * k, 0xCCFFFFFF.toInt())
        labelOn = Ui.text(Ui.semibold, 28 * k, WHITE)
        small = Ui.text(Ui.regular, 23 * k, DIM)
        number = Ui.numbers(Ui.medium, 25 * k, DIM)
        numberOn = Ui.numbers(Ui.semibold, 25 * k, 0xCCFFFFFF.toInt())
        pillText = Ui.badge(Ui.semibold, 19 * k, 0xFFFFFFFF.toInt())
        pillText.letterSpacing = 0.08f
        fit = TextPaint()
        fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // The focus: white with a soft shadow below (it "rises").
        glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.color = WHITE
        spinner = Paint(Paint.ANTI_ALIAS_FLAG)
        spinner.style = Paint.Style.STROKE
        spinner.strokeCap = Paint.Cap.ROUND
        spinner.strokeWidth = 5 * k
        spinner.color = 0xE6FFFFFF.toInt()
        line = Paint(Paint.ANTI_ALIAS_FLAG)
        line.style = Paint.Style.STROKE
        line.strokeCap = Paint.Cap.ROUND
        line.strokeJoin = Paint.Join.ROUND
        typed = Ui.numbers(Ui.semibold, 76 * k, WHITE)
        LiveTheme.overVideo { overlay.size(k, w, h) }
        highlights.size(k)
        opening.restyle()
        styledWith = LiveTheme.loads
        subtitles.captionsChanged()
        guideCells.gTitle = null     // the guide's paints, for the new size
        listPage.styleChanged()      // and the list's
        guideGroups.gText = null
        settings.size(k)
        listPage.keepVisible()
        listPage.aimList(true)
    }

    // MARK: - Drawing

    /** One frame of every spring; true while any of them moves. */
    private fun step(): Boolean {
        val now = SystemClock.uptimeMillis()
        val gap = now - lastFrame
        val dt = if (lastFrame == 0L || gap > 100) 1 / 60f else gap / 1000f    // after a pause, no jump
        lastFrame = now
        var moving = appear.step(dt) or dip.step(dt) or signInPage.sField.step(dt) or (tunedAt > 0) or (dip.value > 0.5f && android.os.SystemClock.uptimeMillis() - tuningAt < 400)
        moving = moving or listPage.step(dt)
        moving = moving or (guidePage.fRow.step(dt) or guidePage.fA.step(dt) or guidePage.fB.step(dt) or guidePage.fCol.step(dt) or guidePage.gRowsTop.step(dt) or guidePage.gTimeOff.step(dt) or guidePage.info.step(dt))
        guideGroups.gRailOpen.target = if (guideGroups.gGroups && guideGroups.gRail) 1f else 0f
        guideGroups.gRailRow.target = guideGroups.gRailIdx.toFloat()
        moving = moving or (settings.step(dt) or overlay.step(dt) or highlights.step(dt) or guideGroups.gPanel.step(dt) or guideGroups.step(dt) or guideGroups.gGroupRow.step(dt) or guideGroups.gGroupTop.step(dt)
            or guideGroups.gRailOpen.step(dt) or guideGroups.gRailRow.step(dt))
        if (closingTo >= 0 && appear.value <= 0.01f) {    // the screen has gone: the next one is there already
            mode = closingTo
            closingTo = -1
            appear.snap(1f)
            moving = true
        }
        return moving
    }

    /**
     * The test broadcast's plain picture behind everything (the video can't be captured): null when off. It covers the
     * video, so it never outlasts a test: off by itself after two minutes, and as Live TV is left.
     */
    private var standIn: android.graphics.Paint? = null
    private val standInOver = Runnable { testStandIn(false) }

    fun testStandIn(on: Boolean) {
        removeCallbacks(standInOver)
        if (on) postDelayed(standInOver, 120_000L)
        standIn = if (on) android.graphics.Paint() else null
        if (on) standIn!!.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF1A2238.toInt(), 0xFF0C0F1A.toInt(), android.graphics.Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (mode != GUIDE) live.aimPreview(null, null)
        if (w == 0) return
        if (standIn != null) c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), standIn!!)
        Marquee.moving = false
        Spring.aimed = false
        var moving = step()
        val up = SystemClock.uptimeMillis()
        if (mode == SIGN_IN) {
            signInPage.drawSignIn(c)
        } else {
            if (opening.draw(c)) moving = true
            if (!opening.on()) drawDip(c)
            if (mode == GUIDE) guidePage.drawGuide(c, up)
            else if (mode == LIST) listPage.drawList(c)
            else if (mode == SETTINGS) settings.draw(c, Ui.clamp(appear.value), w, h)
            else {
                LiveTheme.overVideo { overlay.draw(c, up); highlights.draw(c) }
                overlay.drawPage(c)
            }
            if (mode == WATCH && !overlay.paged()) {
                if (live.catchup() == null && !nextCard.any()) nextCard.hide()        // another channel, live
                nextCard.draw(c, k, overlay.tall())
                trouble.on(live.playing(), live.catchup() == null)
                if (troubleClear()) trouble.draw(c, k)
            }
            subtitles.drawSubtitle(c)
            if (buffering && status.isEmpty() && mode != SETTINGS && !opening.loading()) {
                // Over the video: its window's middle in the guide and the list, else the screen's.
                val win = if (mode == LIST) LiveListPage.window() else if (mode == WATCH && overlay.paged()) LivePlayerMatch.window() else null
                val cx = if (mode == GUIDE) (P_X + P_W / 2 + guidePage.gShift()) * k else if (win != null) (win[0] + win[2] / 2) * k else w / 2f
                val cy = if (mode == GUIDE) (P_Y + P_H / 2) * k else if (mode == WATCH && overlay.tall()) 380 * k else if (win != null) (win[1] + win[3] / 2) * k else h / 2f   // above the overlay
                Ui.spinner(c, cx, cy, (if (mode == GUIDE || win != null) 22 else 30) * k, (up - spinAt) / 1000f * 1.3f, spinner)
                moving = true
                drawStillTrying(c, cx, cy + (if (mode == GUIDE || win != null) 60 else 76) * k, up)
            }
            if (!opening.loading()) drawStatus(c)
            if (drawDigits(c, up)) moving = true
            if (notices.drawGoal(c, up)) moving = true
        }
        if (notices.drawNotice(c)) moving = true
        if (moving || Marquee.moving || Spring.aimed) postInvalidateOnAnimation()     // a long title scrolling
    }

    private val trouble = LiveTroubleCard(this)

    /** Nothing else is where the card for a channel that keeps stopping goes. */
    private fun troubleClear(): Boolean {
        return !overlay.tall() && overlay.peeking() == null && !overlay.cardShowing() && !nextCard.showing()
    }

    fun trouble(): LiveTroubleCard {
        return trouble
    }

    /** Black over the video while a channel starts, fading out on its first frame (only the window in the guide). */
    private fun drawDip(c: Canvas) {
        // Glassio's page change (380 ms, its ease-out): the black goes as the new channel comes, its number and name
        // rising 20 dp and fading in over it, as a Glassio page does. With Reduce motion: the plain spring fade.
        val cover: Float
        if (tunedAt > 0 && !Spring.still) {
            val t = Math.min(1f, (android.os.SystemClock.uptimeMillis() - tunedAt) / 380f)
            cover = 1f - pageEase(t)
            if (t >= 1f) { tunedAt = 0; dip.snap(0f) }
        } else cover = Ui.clamp(dip.value)
        if (cover <= 0.004f) return
        fill.shader = null
        fill.color = Ui.alpha(0xFF000000.toInt(), cover)
        if (mode == GUIDE) { c.drawRect((P_X + guidePage.gShift()) * k, P_Y * k, (P_X + P_W + guidePage.gShift()) * k, (P_Y + P_H) * k, fill); return }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
        // The channel, centred: in while the picture is coming, out with the black.
        val ch = live.playing()
        if (mode != WATCH || ch == null) return
        val `in` = if (Spring.still) 1f else Math.min(1f, (android.os.SystemClock.uptimeMillis() - tuningAt) / 380f)
        val a = Math.min(cover * 1.4f, 1f) * pageEase(`in`)
        identName.typeface = Ui.semibold
        identName.textSize = Ui.step(44 * k)
        identName.color = Ui.alpha(0xFFFFFFFF.toInt(), a)
        identNum.typeface = Ui.medium
        identNum.textSize = Ui.step(26 * k)
        identNum.color = Ui.alpha(0xFFB3B3B8.toInt(), a)
        val rise = (1f - pageEase(`in`)) * 20 * k
        val name = ellipsize(nameOf(ch), identName, 1200 * k)
        val num = if (ch.num > 0) ch.num.toString() else ""
        // Above the spinner (which sits at the middle while it loads).
        val on = if (live.catchup() != null) live.catchup() else onNow(ch, System.currentTimeMillis())
        var show = if (on == null || on.title == ch.name) "" else on.title
        val base = (if (overlay.tall()) 380 * k else h / 2f) - (if (show.isEmpty()) 80 else 128) * k
        c.drawText(name, w / 2f - identName.measureText(name) / 2, base + rise, identName)
        if (!num.isEmpty()) c.drawText(num, w / 2f - identNum.measureText(num) / 2, base - 56 * k + rise, identNum)
        if (!show.isEmpty()) {      // what's on it
            if (live.catchup() == null) show += "  ·  " + minutesLeft(Math.max(1L, Math.round((on!!.end - System.currentTimeMillis()) / 60_000.0)).toInt())
            show = ellipsize(show, identNum, 1200 * k)
            c.drawText(show, w / 2f - identNum.measureText(show) / 2, base + 48 * k + rise, identNum)
        }
    }

    private val identName = Paint(Paint.ANTI_ALIAS_FLAG)
    private val identNum = Paint(Paint.ANTI_ALIAS_FLAG)
    /** When the new channel's first frame came (uptime ms; 0: not fading in). */
    private var tunedAt: Long = 0
    private var tuningAt: Long = 0

    /**
     * The number being typed, at the top right: the digits, the channel they'd tune (its logo and name) and a line
     * that runs out until it tunes. True while it shows (the line moves).
     */
    private fun drawDigits(c: Canvas, up: Long): Boolean {
        if (digits.isEmpty()) return false
        val right = (1920 - MARGIN) * k
        val top = 60 * k
        val bw = 600 * k
        val bh = 150 * k
        r.set(right - bw, top, right, top + bh)
        fill.shader = null
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF2000000.toInt()
        LiveGlass.card(c, r, LiveTheme.panelRound(28 * k), fill)
        box.set(r.left + 24 * k, r.top + 26 * k, r.left + 24 * k + 176 * k, r.bottom - 26 * k)
        if (digitsChannel != null) drawLogo(c, digitsChannel!!, box, 1f)
        val x = if (digitsChannel != null) box.right + 28 * k else r.left + 34 * k
        c.drawText(digits, x, r.top + 84 * k, typed)
        val name = if (digitsChannel != null) digitsChannel!!.name else Ui.tr("Nenhum canal", "No channel")
        Marquee.line(c, name, x, r.top + 122 * k, r.right - 30 * k - x, small, k, true)
        val f = 1 - Ui.clamp((up - digitsAt) / DIGITS_MS.toFloat())
        fill.color = 0x33FFFFFF
        c.drawRect(r.left + 28 * k, r.bottom - 6 * k, r.right - 28 * k, r.bottom - 3 * k, fill)
        fill.color = WHITE
        c.drawRect(r.left + 28 * k, r.bottom - 6 * k, r.left + 28 * k + (bw - 56 * k) * f, r.bottom - 3 * k, fill)
        return true
    }


    /** The list's paints (made once per size). */
    /** History's number of channels changed in the settings. */
    fun historyChanged() {
        refreshHistory()
        invalidate()
    }

    /** A new theme: the paints with its color made again (on the next frame). */
    fun themeChanged() {
        guidePage.liftPaint = null
        listPage.styleChanged()
        guideGroups.gText = null
        guideCells.gTitle = null
        invalidate()
    }

    /** The title of what's on now on `channel` ("" unknown). */
    fun nowTitle(channel: Xtream.Channel?): String {
        val p = if (channel == null) null else onNow(channel, System.currentTimeMillis())
        return if (p == null) "" else p.title
    }

    /** The program on now on `channel` from what's loaded (asks for its guide when it isn't), or null. */
    fun onNow(channel: Xtream.Channel, now: Long): Xtream.Program? {
        if (channel.id <= 0) return null
        val list = guideShows.programs(channel) ?: return null
        val at = programAt(list, now)
        return if (at >= 0) list[at] else null
    }

    /** The category's name for an id (the provider's), or "". */
    fun categoryName(id: String): String? {
        for (cg in allCategories) if (id == cg.id) return cg.name
        return ""
    }

    // MARK: - Country tags

    /** Each category's country (from its name: "US | Entertainment"), for the channels whose names don't say. */
    var categoryCountry: MutableMap<String, String> = java.util.HashMap()
    val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** `ch`'s country tag: "" with the tags off (Live TV's settings) or none known. */
    fun tagOf(ch: Xtream.Channel?): String {
        return if (ch == null || !LiveCountry.on(context)) "" else LiveCountry.of(ch, categoryCountry)
    }

    /** `text` with a country tag at its end (a menu's line), or as it is with none. */
    fun withTag(text: String, tag: String): CharSequence {
        if (tag.isEmpty()) return text
        val b = android.text.SpannableStringBuilder(text).append('￼')
        b.setSpan(LiveCountry.Span(tag, k), text.length, b.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return b
    }

    /** `ch`'s name as shown: without its country when the tag shows it ("US: TLC" → "TLC"). */
    fun nameOf(ch: Xtream.Channel?): String {
        if (ch == null || ch.name == null) return ""
        if (!LiveCountry.on(context)) return ch.name!!
        return LiveCountry.shownName(ch, categoryCountry)
    }

    /** `ch`'s name with its country in words ("Sky Sports News UK"), for plain text where no tag can be drawn. */
    fun nameWithCountry(ch: Xtream.Channel?): String? {
        return LiveCountry.withCode(nameOf(ch), tagOf(ch))
    }

    /** As nameWithCountry, its number first ("622  Sky Sports News UK"). */
    fun numberAndName(ch: Xtream.Channel?, gap: String): String {
        return if (ch == null) "" else (if (ch.num > 0) ch.num.toString() + gap else "") + nameWithCountry(ch)
    }

    /** A category's tag and its name as shown ("US | Entertainment" → US, "Entertainment"). */
    fun tagOfCategory(name: String?): String {
        return if (name == null || !LiveCountry.on(context)) "" else LiveCountry.splitCached(name, true).code
    }

    fun nameOfCategory(name: String?): String {
        if (name == null) return ""
        if (!LiveCountry.on(context)) return name
        val n = LiveCountry.splitCached(name, true).name
        return if (n.isEmpty()) name else n
    }

    /** `text` at `x`, then its tag; both within `room` (the text cut short, never the tag). Returns where they end. */
    fun textAndTag(c: Canvas, text: String?, tag: String, x: Float, base: Float, p: Paint, room: Float, on: Boolean = true): Float {
        LiveCountry.label(p, tagPaint)
        val tagW = LiveCountry.tagWidth(tag, p, tagPaint, k)
        val end = x + Marquee.line(c, text, x, base, Math.max(1f, room - tagW), p, k, on)
        if (tag.isEmpty()) return end
        return LiveCountry.drawTag(c, tag, end + 12 * k, base, p, tagPaint, k)
    }

    /**
     * As textAndTag, then the channel's resolution badge after the tag ("" none): the name cut short first, never the
     * tag or the badge. Returns where they end.
     */
    fun textTagBadge(c: Canvas, text: String?, tag: String, badge: String?, x: Float, base: Float, p: Paint, room: Float, on: Boolean = true): Float {
        val bw = LiveBadge.width(badge, p, k)
        val end = textAndTag(c, text, tag, x, base, p, room - bw, on)
        return if (badge!!.isEmpty()) end else LiveBadge.drawInline(c, badge, end + 12 * k, base, p, k)
    }

    /** How wide textAndTag draws (its text cut to `room` as it would be). */
    fun textAndTagWidth(text: String?, tag: String, p: Paint, room: Float): Float {
        LiveCountry.label(p, tagPaint)
        val tagW = LiveCountry.tagWidth(tag, p, tagPaint, k)
        return p.measureText(ellipsize(text, p, Math.max(1f, room - tagW))) + tagW
    }

    // MARK: - The shows' pictures

    val artRect = RectF()
    private val artMatrix = android.graphics.Matrix()
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var artBitmap: Bitmap? = null
    private var artShader: BitmapShader? = null

    /** The show's picture (the full guide's, else TMDB's), null while there's none. */
    fun artOf(p: Xtream.Program?): Bitmap? {
        // A match (Match cards on): its teams' colours and crests, the league, the score; everywhere a show's picture goes.
        if (p != null && LiveMatchArt.on(context)) {
            LiveMatchArt.keepFresh(context, Runnable { postInvalidate() })
            val now = System.currentTimeMillis()
            val match = LiveMatchArt.of(context, LiveMatchCards.find(p.title, p.start), p.start <= now && now < p.end, Runnable { postInvalidate() })
            if (match != null) return match
        }
        val url = LiveArt.of(context, p, Runnable { postInvalidate() })
        return if (url.isEmpty()) null else LiveLogos.get(context, url, Runnable { postInvalidate() })
    }

    /** `b` filling `dst` (cropped to it, centered), its corners rounded `radius`. */
    fun drawCropped(c: Canvas, b: Bitmap, dst: RectF, radius: Float) {
        if (b !== artBitmap) {
            artBitmap = b
            artShader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val s = Math.max(dst.width() / b.width, dst.height() / b.height)
        artMatrix.setScale(s, s)
        artMatrix.postTranslate(dst.centerX() - b.width * s / 2, dst.centerY() - b.height * s / 2)
        artShader!!.setLocalMatrix(artMatrix)
        artPaint.shader = artShader
        c.drawRoundRect(dst, radius, radius, artPaint)
    }

    /** A small ▶: the channel playing. */
    fun drawPlayMark(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        heart.reset()
        heart.moveTo(cx - s * 0.7f, cy - s)
        heart.lineTo(cx + s, cy)
        heart.lineTo(cx - s * 0.7f, cy + s)
        heart.close()
        fill.color = color
        c.drawPath(heart, fill)
    }

    /** The channel's logo fit inside `box` on a soft tile; without one, its first letters. */
    fun drawLogo(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float) {
        drawLogo(c, channel, box, alpha, false)
    }

    /**
     * The channel's logo fit inside `box`, as it is (its own transparency, no tile behind it); `onLight`: it's under
     * the white focus, so it gets a dark tile (a white logo would vanish). Without a logo, its first letters on a tile.
     */
    fun drawLogo(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float, onLight: Boolean) {
        drawLogo(c, channel, box, alpha, onLight, false)
    }

    /** As above; `left`: at the box's left (the guide's column, set so), else in its middle. */
    fun drawLogo(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float, onLight: Boolean, left: Boolean) {
        drawLogoOnly(c, channel, box, alpha, onLight, left)
        drawBadge(c, channel, if (left && logo(channel.logo) == null) tileBox else box, alpha)
    }

    /** The logo alone, no resolution badge on it: where the badge goes beside the name and country instead. Where it ends. */
    fun drawLogoBare(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float, onLight: Boolean, left: Boolean, close: Boolean = false): Float =
        drawLogoOnly(c, channel, box, alpha, onLight, left, close)

    /** The channel's resolution badge text, "" when unknown or Resolution badges is off (LiveBadge). */
    fun badgeOf(channel: Xtream.Channel?): String? {
        return LiveBadge.of(context, channel)
    }

    /** Settings › Channels › Resolution badges: at the top right of the logo's `box` (screens not listed below). */
    private fun drawBadge(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float) {
        LiveBadge.drawCorner(c, badgeOf(channel), box, alpha, k)
    }

    /** How wide the inline badge is for `t` beside a line in `text` (0: none), with the gap before it. */
    fun badgeWidth(t: String?, text: Paint): Float {
        return LiveBadge.width(t, text, k)
    }

    /** The badge on a text line (the country tag's height), at x on baseline y; returns where it ends. */
    fun drawBadgeInline(c: Canvas, t: String?, x: Float, baseline: Float, text: Paint): Float {
        return LiveBadge.drawInline(c, t, x, baseline, text, k)
    }

    private fun drawLogoOnly(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float, onLight: Boolean, left: Boolean, close: Boolean = false): Float {
        var box = box
        var b = logo(channel.logo)
        // Another source's logo that can't be had (gone from its site): the provider's own.
        if (b == null && LiveLogos.failed(channel.logo) && channel.providerLogo != null && !channel.providerLogo!!.isEmpty()
            && channel.providerLogo != channel.logo) b = logo(channel.providerLogo)
        if (left && b == null) {        // its letters on a tile at the left, a logo's shape, not across the whole box
            tileBox.set(box.left, box.top, Math.min(box.right, box.left + box.height() * 1.7f), box.bottom)
            box = tileBox
        }
        fill.shader = null
        if (close && b != null && onLight && !LiveLogos.isDark(b)) {      // the tile only as wide as the logo
            val across = Math.min(box.width(), (box.height() - 12 * k) * b.width / b.height + 12 * k)
            tileBox.set(box.left, box.top, box.left + across, box.bottom)
            box = tileBox
        }
        if (b == null || onLight && !LiveLogos.isDark(b)) {
            // On the white focus: a dark tile (a white logo would vanish; a dark one shows on the white); else the style's card.
            fill.color = Ui.alpha(if (onLight) 0xFF2C2C2E.toInt() else LiveTheme.card, alpha)
            c.drawRoundRect(box, 10 * k * LiveTheme.round, 10 * k * LiveTheme.round, fill)
        }
        if (b != null) {
            val pad = 6 * k
            val bw = box.width() - 2 * pad
            val bh = box.height() - 2 * pad
            val s = Math.min(bw / b.width, bh / b.height)
            val dw = b.width * s
            val dh = b.height * s
            val lx = if (left) box.left + pad else box.centerX() - dw / 2
            logoRect.set(lx, box.centerY() - dh / 2, lx + dw, box.centerY() + dh / 2)
            if (!onLight && LiveLogos.isDark(b)) {      // a dark logo on a light plate, so it shows
                markRect.set(logoRect.left - pad, logoRect.top - pad, logoRect.right + pad, logoRect.bottom + pad)
                fill.color = Ui.alpha(0xE6E8E8ED.toInt(), alpha)
                c.drawRoundRect(markRect, 8 * k * LiveTheme.round, 8 * k * LiveTheme.round, fill)
                fill.color = 0xFFFFFFFF.toInt()
            }
            fill.alpha = Math.round(255 * alpha)
            c.drawBitmap(b, null, logoRect, fill)
            fill.alpha = 255
            return if (onLight && !LiveLogos.isDark(b)) box.right else logoRect.right
        }
        val letters = initials(channel.name)
        pillText.alpha = Math.round(0xB3 * alpha)
        c.drawText(letters, box.centerX() - pillText.measureText(letters) / 2, box.centerY() + Ui.halfCap(pillText), pillText)
        pillText.alpha = 255
        return box.right
    }

    val logoRect = RectF()
    private val markRect = RectF()
    private val tileBox = RectF()

    private val statusEdge = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun drawStatus(c: Canvas) {
        if (status.isEmpty()) return
        val win = if (mode == LIST) LiveListPage.window() else if (mode == WATCH && overlay.paged()) LivePlayerMatch.window() else null
        val cx = if (win != null) (win[0] + win[2] / 2) * k else w / 2f
        val s = ellipsize(status, label, (if (win != null) win[2] - 100 else 900f) * k)
        val tw = label.measureText(s)
        // Watching with the player up: above it, clear of the title. The design's card and edge.
        val cy = if (mode == WATCH && overlay.tall()) 380 * k else if (win != null) (win[1] + win[3] / 2) * k else h / 2f
        r.set(cx - tw / 2 - 34 * k, cy - 38 * k, cx + tw / 2 + 34 * k, cy + 38 * k)
        fill.shader = null
        fill.color = LiveTheme.sheet()
        val rr = LiveTheme.rowRound(k, 26f)
        LiveGlass.card(c, r, rr, fill)
        if (LiveTheme.sheetRim() != 0) {
            statusEdge.style = Paint.Style.STROKE
            statusEdge.strokeWidth = 1.5f * k
            statusEdge.color = LiveTheme.sheetRim()
            c.drawRoundRect(r, rr, rr, statusEdge)
        }
        c.drawText(s, cx - tw / 2, r.centerY() + Ui.halfCap(label), label)
    }

    fun drawStatusAt(c: Canvas, x: Float, y: Float) {
        if (status.isEmpty()) return
        Marquee.line(c, status, x, y, 790 * k, warn, k, true)
    }

    // MARK: - Keys

    fun onKey(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (closingTo >= 0 && down) {    // a key while a screen goes: it's gone
            mode = closingTo
            closingTo = -1
            appear.snap(1f)
        }
        if (code == KeyEvent.KEYCODE_BACK) {
            // Back: watching, the guide (TiviMate's); the guide, back to the video (before anything plays, the
            // categories, then twice out of Live TV). Held: watching, out of Live TV. It acts when let go (held: once, at once).
            if (down) {
                if (e.repeatCount == 0) {
                    backLong = false
                } else if (!backLong && digits.isEmpty() && (mode == WATCH || mode == GUIDE)) {
                    backLong = true
                    if (mode == GUIDE && live.playing() != null) guidePage.closeGuide() else if (mode == WATCH) live.finish()
                }
                return true
            }
            if (backLong || e.isCanceled) {
                backLong = false
                return true
            }
            if (mode == SIGN_IN && live.cancelAdding()) return true     // adding a playlist: back to the one before
            if (!digits.isEmpty()) {    // a number half typed: Back forgets it
                clearDigits()
                return true
            }
            if (mode == WATCH && nextCard.showing() && !overlay.tall()) {     // Not now
                nextCard.back()
                return true
            }
            if (mode == WATCH && trouble.showing() && troubleClear()) {
                trouble.back()
                return true
            }
            if (mode == WATCH && overlay.cardShowing()) {     // the Up next card goes first
                overlay.closeCard()
                return true
            }
            if (mode == WATCH && highlights.on() && !overlay.visible()) {     // the show goes on from here
                highlights.stop()
                return true
            }
            if (mode == WATCH && overlay.visible()) {    // the overlay goes first
                overlay.back()
                return true
            }
            // A past program, or live TV behind: Back goes to its channel live.
            if (mode == WATCH && (live.catchup() != null || live.shifted()) && !live.asLive()) {
                live.backToLive()
                return true
            }
            if (mode == GUIDE && guideGroups.gGroups) {      // the guide's groups: back to the guide (nothing playing: twice, out)
                if (guideGroups.back()) return true
                if (live.playing() != null) guideGroups.closeGuideGroups() else exitPress()
                invalidate()
                return true
            }
            // In the guide's past: Back comes to now first.
            if (mode == GUIDE && guidePage.gCol == 1 && guidePage.inPast()) {
                guidePage.gTime = System.currentTimeMillis()
                guidePage.guideMoved()
                invalidate()
                return true
            }
            if (mode == SETTINGS) {
                settings.back()
                return true
            }
            if (mode == LIST && lineup != null) {
                listPage.listBack()
                return true
            }
            if (mode == GUIDE && live.playing() != null) {      // the guide: back to the channel, full screen
                guidePage.closeGuide()
                return true
            }
            if (mode == GUIDE && lineup != null) {      // nothing playing yet: the groups beside the guide (TiviMate's)
                guideGroups.openGuideGroups()
                return true
            }
            if (mode == WATCH && live.playing() != null && lineup != null) {
                guidePage.openGuide(playCat)
                return true
            }
            live.finish()      // signing in, or nothing to watch: out of Live TV
            return true
        }
        val ours = isOurs(code)
        if (!ours) return false
        if (mode == WATCH && digits.isEmpty() && opening.key(e)) return true
        if (mode == WATCH && !overlay.tall() && digits.isEmpty() && nextCard.key(e)) return true
        if (mode == WATCH && digits.isEmpty() && trouble.key(e, troubleClear())) return true
        // A goal card offering the match: OK goes there.
        if (ok(code) && (notices.offering() || notices.goalPressed)) {
            if (down && e.repeatCount == 0) {
                notices.goalPressed = true
                val act = notices.goalAct
                notices.goalAct = null
                notices.goalOffer = null
                notices.goalAt = 0
                act!!.run()
            } else if (!down) {
                notices.goalPressed = false
            }
            return true
        }
        // The channel stopped and gave up connecting (its status says so): OK tries again.
        if (mode == WATCH && !buffering && !status.isEmpty() && live.playing() != null && !overlay.visible()
            && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            if (down && e.repeatCount == 0) live.retryNow()
            return true
        }
        if (mode == WATCH && digits.isEmpty() && lineup != null && holdable(code)) return watchPress(e, down)
        if (mode == GUIDE && guideGroups.gGroups && digits.isEmpty()) {
            if (guideGroups.gRail && guideGroups.gRailIdx == 0 && ok(code) && LivePlaylists.all(context).size > 1) {     // Home: held, the playlists
                if (down && e.repeatCount == 0) {
                    guideGroups.railDown = true
                    guideGroups.railHeld = false
                } else if (down && guideGroups.railDown && !guideGroups.railHeld) {
                    guideGroups.railHeld = true
                    live.quickSwitch()
                } else if (!down && guideGroups.railDown) {
                    guideGroups.railDown = false
                    if (!guideGroups.railHeld && !e.isCanceled) guideGroups.guideGroupsKey(code)
                }
                return true
            }
            if (ok(code) && guideGroups.heldOk(code, e.repeatCount == 0, down, e.isCanceled)) return true
            if (down) guideGroups.guideGroupsKey(code)
            return true
        }
        if (mode == GUIDE && code == KeyEvent.KEYCODE_DPAD_LEFT && digits.isEmpty()) return guidePage.guideLeft(e, down)
        if (mode == GUIDE && ok(code) && digits.isEmpty()) return guidePage.guideOk(e, down)
        if (mode == GUIDE && (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || code == KeyEvent.KEYCODE_MEDIA_REWIND)
            && digits.isEmpty()) {
            return guidePage.guideSkip(e, down)
        }
        if (mode == LIST && ok(code) && digits.isEmpty() && listPage.holds()) return listPage.heldOk(e, down)
        if (!down) return true
        val digit = digit(code)
        if (digit >= 0) {
            typeDigit(digit)
            return true
        }
        if (!digits.isEmpty() && ok(code)) {   // OK tunes the typed number now
            commitDigits()
            return true
        }
        if (code == KeyEvent.KEYCODE_SEARCH) {
            if (mode != SIGN_IN) listPage.openSearch()
            return true
        }
        if (code == KeyEvent.KEYCODE_VOICE_ASSIST && mode != SIGN_IN && lineup != null) {     // a remote's voice key: say it
            live.voiceSearch(java.util.function.Consumer { said ->
                @Suppress("SENSELESS_COMPARISON")
                if (said == null || said.jtrim().isEmpty() || voiceAsk.voiceWatch(said)) return@Consumer
                overlay.hide()
                // Glassio's Search (Settings › Mic opens Glassio's search): everything, Live TV's channels among it.
                val glassio = context.applicationContext.getSharedPreferences("glass", android.content.Context.MODE_MULTI_PROCESS)
                    .getBoolean("micSearch", true)
                if (glassio) {
                    try {
                        context.startActivity(android.content.Intent(context, com.glasslauncher.tv.MainActivity::class.java)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra("open_search", said.jtrim()).putExtra("open_search_filter", "all").putExtra("open_search_back", "live"))
                        return@Consumer
                    } catch (ignored: RuntimeException) {
                    }
                }
                LiveSearch.open(context, said.jtrim())
            })
            return true
        }
        if (code == KeyEvent.KEYCODE_MENU && mode != SIGN_IN && lineup != null) {   // the remote's Menu: the settings
            if (mode != SETTINGS) openSettings()
            else settings.key(code)        // the remote page finds it
            return true
        }
        when (mode) {
            SIGN_IN -> signInPage.signInKey(code)
            LIST -> listPage.listKey(code)
            GUIDE -> guidePage.guideKey(code)
            SETTINGS -> settings.key(code)
            else -> watchKey(code)
        }
        invalidate()
        return true
    }

    private fun isOurs(code: Int): Boolean {
        if (digit(code) >= 0) return mode != SIGN_IN
        if (mode == SETTINGS && (code == KeyEvent.KEYCODE_PROG_RED || code == KeyEvent.KEYCODE_PROG_GREEN
                || code == KeyEvent.KEYCODE_PROG_YELLOW || code == KeyEvent.KEYCODE_PROG_BLUE)) return true     // the remote page finds them
        val playing = live.playing()
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PREVIOUS ->     // start over, on a channel with catch-up
                return mode == WATCH && playing != null && playing.archive > 0
            KeyEvent.KEYCODE_CAPTIONS ->     // the remote's CC: the subtitles
                return mode == WATCH && playing != null
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE ->
                return mode == WATCH && playing != null        // live TV pauses too
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->     // in the guide: two hours on
                return mode == GUIDE || (live.catchup() != null || live.shifted()) && mode == WATCH
            KeyEvent.KEYCODE_MEDIA_REWIND ->     // live, on a channel with catch-up: back a little; in the guide: back
                return mode == GUIDE || mode == WATCH && (live.catchup() != null || live.shifted() || live.rolling() || playing != null && playing.archive > 0)
            KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_LAST_CHANNEL, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE ->
                return true
            KeyEvent.KEYCODE_MEDIA_RECORD ->
                return mode == WATCH
            KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_PROG_GREEN, KeyEvent.KEYCODE_PROG_YELLOW, KeyEvent.KEYCODE_PROG_BLUE ->      // TiviMate's color keys
                return mode == WATCH || mode == GUIDE
            else ->
                return false
        }
    }

    private fun watchPress(e: KeyEvent, down: Boolean): Boolean {
        if (overlay.armed() && !ok(e.keyCode)) {     // the player's bar and buttons: at once, held repeats
            if (down) {
                watchKey(e.keyCode)
                invalidate()
            }
            return true
        }
        if (down) {
            if (e.repeatCount == 0) {
                pressCode = e.keyCode
                pressLong = false
            } else if (pressCode == e.keyCode && !pressLong) {
                pressLong = true
                watchLong(pressCode)
                invalidate()
            }
            return true
        }
        val act = pressCode == e.keyCode && !pressLong && !e.isCanceled
        pressCode = -1
        pressLong = false
        if (act) {
            watchKey(e.keyCode)
            invalidate()
        }
        return true
    }

    /** A key held while watching: as set in Remote buttons (by default OK the menu, ▶ the last channel, ↑ History…). */
    private fun watchLong(code: Int) {
        val slot = LiveKeys.slotOf(code, true)
        if (slot != null) act(LiveKeys.action(context, slot))
    }

    // MARK: - Up next

    @JvmField val nextCard = LiveNextCard(this)

    /** Back twice within 2 s: out of Live TV (the first one says so). */
    fun exitPress() {
        val now = SystemClock.uptimeMillis()
        if (now - backAt < EXIT_MS) {
            live.finish()
            return
        }
        backAt = now
        val again = Ui.tr("Aperte Voltar de novo para sair", "Press Back again to exit")
        setStatus(again)
        postDelayed({ if (status == again) setStatus("") }, EXIT_MS)
    }

    /** ↑ ↓ while watching: the next (or previous) channel's info, without tuning it (OK does). */
    private fun peekNext(dir: Int) {
        val from = if (overlay.peeking() != null) overlay.peeking() else live.playing()
        if (from == null || playCat >= lineup!!.categories.size) return
        val list = lineup!!.categories[playCat].channels
        if (list.isEmpty()) return
        var at = 0
        for (i in 0 until list.size) if (list[i].id == from.id) at = i
        at = (at + dir + list.size) % list.size
        val next = list[at]
        nextChannels.ready(list, at, dir)
        guideShows.programs(next)     // its guide, if it isn't here yet
        overlay.peek(next)
        LiveSpeech.say(this, spoken(next))
    }

    // MARK: - Channel numbers

    /** One more digit of a channel number (also from the home screen's number keys, through Live). */
    fun typeDigit(d: Int) {
        if (lineup == null || mode == SIGN_IN || mode == SETTINGS) return
        if (digits.length >= 5) digits = ""
        digits += d
        digitsChannel = byNumber(Integer.parseInt(digits))
        digitsAt = SystemClock.uptimeMillis()
        removeCallbacks(digitsDone)
        postDelayed(digitsDone, DIGITS_MS)
        LiveSpeech.say(this, LiveSpeech.join(digits, if (digitsChannel == null) "" else LiveSpeech.channel(0, nameOf(digitsChannel), tagOf(digitsChannel))))
        invalidate()
    }

    private fun clearDigits() {
        removeCallbacks(digitsDone)
        digits = ""
        digitsChannel = null
        invalidate()
    }

    fun byNumber(n: Int): Xtream.Channel? {
        for (ch in lineup!!.all()) if (ch.num == n) return ch
        for (ch in lineup!!.every()) if (ch.num == n) return ch      // a hidden one, asked for by its number
        for (ch in lineup!!.every()) {      // a merged channel's other sources keep their numbers
            if (ch.sources != null) for (s in ch.sources!!) if (s.num == n) return ch
        }
        return null
    }

    /**
     * The typed number tunes its channel. In the guide the focus goes to its row when the category has it, in the
     * channel list to it likewise; otherwise it plays, full screen.
     */
    private fun commitDigits() {
        val typedNumber = digits
        val target = digitsChannel
        clearDigits()
        if (typedNumber.isEmpty() || lineup == null) return
        if (target == null) {
            notices.flash(Ui.tr("Nenhum canal ", "No channel ") + typedNumber)
            return
        }
        if (mode == GUIDE) {
            val rows = guidePage.guideChannels()
            for (i in 0 until rows.size) {
                if (rows[i].id != target.id) continue
                guidePage.gRow = i
                guidePage.gCol = 1
                guidePage.gTime = System.currentTimeMillis()
                guidePage.guideMoved()
                return
            }
        } else if (mode == LIST && listPage.column == 1) {
            val list = listPage.channels()
            for (i in 0 until list.size) {
                if (list[i].id != target.id) continue
                listPage.ch = i
                listPage.keepVisible()
                listPage.aimList(false)
                listPage.announce()
                return
            }
        }
        tune(target)
        if (mode == GUIDE) guidePage.closeGuide()
        else if (mode == LIST) leave(WATCH)
    }

    /** Plays `target` live; ↑ ↓ then go through the same category when it's in it, else all channels. */
    fun tune(target: Xtream.Channel) {
        var inCategory = false
        if (playCat < lineup!!.categories.size) for (c in lineup!!.categories[playCat].channels) if (c.id == target.id) inCategory = true
        if (!inCategory) playCat = Math.min(1, lineup!!.categories.size - 1)
        live.play(target)
    }

    /** A Smart channel's row, tuned to: the real channel with what's on it now, else what comes next is said. */
    fun tuneSmart(smart: Xtream.Channel) {
        val row = guideShows.programs(smart)
        val now = System.currentTimeMillis()
        val on = LiveSmart.onNow(row, now)
        if (on != null && on.via != null) {
            tune(on.via!!)
            return
        }
        val next = LiveSmart.next(row, now)
        notices.flash(if (next == null) Ui.tr("Nada no guia por enquanto", "Nothing in the guide for now")
        else Ui.tr("Nada agora. A seguir: ", "Nothing on now. Next: ") + next.title + " · " + Ui.time(next.start))
    }

    // MARK: - The parental PIN

    /** Asks for the PIN: `ok` when it's right; a wrong one (or Cancel) runs `cancel` (may be null). */
    /** The parental PIN asked (the number pad): `ok` once it's right, `cancel` when left. */
    fun askPin(ok: Runnable, cancel: Runnable?) {
        opening.end()
        LivePinPad.ask(context, Ui.tr("PIN dos pais", "Parental PIN"), Ui.tr("Digite o PIN", "Enter the PIN"), true, LivePinPad.Done { pin ->
            if (!LiveOptions.checkPin(context, pin)) return@Done false
            ok.run()
            invalidate()
            true
        }, cancel)
    }

    /** A new PIN, typed twice (4 to 8 digits); `done` once it's kept. */
    fun askNewPin(done: Runnable) {
        askDigits(Ui.tr("Novo PIN", "New PIN"), Typed { first ->
            if (first.length < 4 || first.length > 8) {
                notices.flash(Ui.tr("O PIN tem de 4 a 8 números", "The PIN needs 4 to 8 digits"))
                return@Typed
            }
            askDigits(Ui.tr("O mesmo PIN de novo", "The same PIN again"), Typed { second ->
                if (second != first) {
                    notices.flash(Ui.tr("Os PINs não batem", "The PINs don't match"))
                    return@Typed
                }
                LiveOptions.setPin(context, first)
                done.run()
                invalidate()
            })
        })
    }

    private fun interface Typed {
        fun got(text: String)
    }

    /** A new PIN's numbers (the number pad), on OK. */
    private fun askDigits(title: String, then: Typed) {
        LivePinPad.ask(context, title, Ui.tr("4 a 8 números", "4 to 8 digits"), false, LivePinPad.Done { pin ->
            then.got(pin)
            true
        }, null)
    }

    /** Search, with words already typed (a voice command that found nothing, the phone's Search). */
    fun searchFor(words: String?) {
        overlay.hide()
        LiveSearch.open(context, words)
    }

    /** Who's watching? (the profiles). */
    fun openProfiles() {
        overlay.hide()
        opening.end()
        LiveProfilesPage(context, this, live).show()
    }

    /** Home: the home screen's Live TV tab (what was Live TV's own Home: on now, sports, starting soon). */
    fun openHome() {
        overlay.hide()
        try {
            context.startActivity(android.content.Intent(context, com.glasslauncher.tv.MainActivity::class.java)
                .putExtra("open_live", true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            AppLog.w("live: couldn't open the home screen: " + e.message)
        }
    }

    /** Full screen on a channel (not in the guide, a list or the settings). */
    fun full(): Boolean {
        return mode == WATCH
    }

    /** Recordings, the page (recording now, recorded, set for later). */
    fun openRecordings() {
        if (lineup == null) return
        overlay.hide()
        LiveRecordingsPage(context, this, live).show()
    }

    /** A recording picked on its page: it plays, full screen. */
    fun playFromRecordings(r: LiveRecordings.Rec, fromStart: Boolean = false) {
        if (fromStart) live.playRecording(r, 0) else live.playRecording(r)
        if (mode != WATCH) leave(WATCH)
        invalidate()
    }

    /** History's channels (the search page with nothing typed). */
    fun historyChannels(): MutableList<Xtream.Channel> {
        refreshHistory()
        return ArrayList(history.channels)
    }

    /** Shows ending after `from` whose titles have every word, in the guide already loaded: {channel, program}, by start. */
    fun loadedShows(words: Array<String>, max: Int, from: Long): MutableList<Array<Any>> {
        val out: MutableList<Array<Any>> = ArrayList()
        if (lineup == null) return out
        synchronized(guideShows.epg) {
            for (e in guideShows.epg.entries) {
                val channel = lineup!!.find(e.key) ?: continue
                var found = 0
                for (p in e.value) {
                    if (p.end <= from) continue
                    val t = fold(p.title)
                    var match = true
                    for (w in words) if (!t.contains(w)) match = false
                    if (match) {
                        out.add(arrayOf(channel, p))
                        if (++found >= 8) break        // a few airings per channel
                    }
                }
                if (out.size >= max) break
            }
        }
        Collections.sort(out) { a, b -> java.lang.Long.compare((a[1] as Xtream.Program).start, (b[1] as Xtream.Program).start) }
        return out
    }

    /** The details of one real match (the test broadcast's). */
    fun testMatchCentre(event: String?, locked: Boolean) {
        overlay.testCentre(event, locked)
    }

    /** Something from outside Live TV (a card, search) starts playing: full screen, whatever was left open. */
    fun toVideo() {
        if (guideGroups.gGroups) guideGroups.closeGuideGroups()
        live.setPreview(false)
        if (mode != WATCH) leave(WATCH)
        invalidate()
    }

    /** A channel picked in search: on, full screen. */
    fun watchFromSearch(channel: Xtream.Channel) {
        live.play(channel)
        if (mode != WATCH) leave(WATCH)
        invalidate()
    }

    /**
     * Keys while watching, TiviMate's: OK what's playing with its buttons; ← the channel list; → the last channel;
     * ↑ ↓ the next and previous channel's info (OK tunes it); the channel buttons change channel; Menu the menu; Guide
     * and red the guide, green the categories, yellow the buttons, blue the settings.
     */
    private fun watchKey(code: Int) {
        if (lineup == null) return
        if (overlay.armed() && overlay.key(code)) return
        if (highlights.key(code)) return
        if (overlay.cardShowing() && overlay.cardKey(code)) return     // the Up next card: ◀ ▶ and OK
        val peek = overlay.peeking()
        // The channel shown with ↑ ↓ (Sky's mini guide): ◀ ▶ its later shows; OK tunes it, or on a later show, remind
        // or record it.
        if (peek != null && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            overlay.peekStep(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
            return
        }
        if (ok(code) && peek != null) {
            val p = overlay.peekProgram()
            if (p != null && p.start > System.currentTimeMillis()) {
                showMenus.laterMenu(peek, p, Runnable {
                    overlay.hide()
                    live.play(peek)
                })
                return
            }
            overlay.hide()
            live.play(peek)
            return
        }
        // A past program or live TV behind: the media keys skip and pause; live TV: play/pause pauses it.
        val pauseKey = code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_MEDIA_PAUSE
            || code == KeyEvent.KEYCODE_MEDIA_PLAY
        if ((live.catchup() != null || live.shifted() || pauseKey) && catchupKey(code)) return
        when (code) {     // the buttons with one meaning
            KeyEvent.KEYCODE_MEDIA_REWIND -> {     // live: back a little, as ◀ on the bar (⏮ starts the show over)
                rewindLive()
                return
            }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                startOver(live.playing())
                return
            }
            KeyEvent.KEYCODE_LAST_CHANNEL -> {
                if (live.previous() != null) tune(live.previous()!!)
                return
            }
            KeyEvent.KEYCODE_CHANNEL_UP -> { zap(1); return }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(-1); return }
            KeyEvent.KEYCODE_INFO -> {
                menus.player()
                return
            }
            KeyEvent.KEYCODE_GUIDE -> { guidePage.openGuide(playCat); return }
            KeyEvent.KEYCODE_MEDIA_RECORD -> { toggleRecording(); return }
            KeyEvent.KEYCODE_CAPTIONS -> {
                if (live.trackNames(androidx.media3.common.C.TRACK_TYPE_TEXT).isEmpty()) {
                    notices.flash(if (live.tracksKnown()) Ui.tr("Sem legendas neste canal", "No subtitles on this channel") else Ui.tr("Aparece quando o canal tocar", "Shown once the channel plays"))
                } else {
                    menus.setting(LiveMenus.CAPTIONS)
                }
                return
            }
            else -> {}
        }
        val slot = LiveKeys.slotOf(code, false)     // the rest: as set in Remote buttons
        if (slot != null) act(LiveKeys.action(context, slot))
    }

    /** What a button does while watching (LiveKeys). */
    private fun act(action: Int) {
        val playing = live.playing()
        when (action) {
            LiveKeys.CONTROLS -> if (playing != null) overlay.show(true)
            LiveKeys.INFO -> menus.player()
            LiveKeys.CHANNEL_LIST -> listPage.openList()
            LiveKeys.GROUPS -> {
                listPage.openCategories(playCat, false)
            }
            LiveKeys.GUIDE -> guidePage.openGuide(playCat)
            LiveKeys.LAST -> if (live.previous() != null) tune(live.previous()!!)
            LiveKeys.NEXT_INFO -> peekNext(1)
            LiveKeys.PREV_INFO -> peekNext(-1)
            LiveKeys.CH_UP -> zap(1)
            LiveKeys.CH_DOWN -> zap(-1)
            LiveKeys.MENU -> menus.go()
            LiveKeys.HISTORY -> listPage.openHistory()
            LiveKeys.SEARCH -> listPage.openSearch()
            LiveKeys.RECORD -> toggleRecording()
            LiveKeys.START_OVER -> startOver(playing)
            LiveKeys.FAVORITE -> if (playing != null) toggleFavorite(playing)
            LiveKeys.SETTINGS -> if (playing != null && LiveOptions.settingsTray(context)) menus.player(LiveMenus.CAPTIONS) else openSettings()
            LiveKeys.REWIND -> seek(-SKIP_BACK)
            LiveKeys.MULTIVIEW -> live.openMultiview()
            LiveKeys.SLEEP -> menus.setting(LiveMenus.SLEEP)
            LiveKeys.EXIT -> live.finish()
            else -> {}
        }
    }

    /** The show on now on `channel`, from its start (catch-up); false when there's none to start over. */
    fun startOver(channel: Xtream.Channel?): Boolean {
        if (channel == null || channel.archive <= 0) return false
        val now = System.currentTimeMillis()
        val list = guideShows.programs(channel)
        if (list == null) {
            notices.flash(Ui.tr("Carregando o guia…", "Loading the guide…"))
            return false
        }
        val at = programAt(list, now)
        val p = if (at >= 0) list[at] else null
        if (p == null || p.start > now || p.start < catchupFrom(channel, now)) {
            notices.flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
            return false
        }
        live.playCatchup(channel, p)
        return true
    }

    /** A past program, the overlay hidden: rewind and fast-forward skip, play/pause pauses; the rest as on live TV. */
    private fun catchupKey(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_REWIND ->
                if (!live.skip(-SKIP_BACK)) notices.flash(Ui.tr("Este programa não deixa voltar nem avançar", "This program can't skip back or ahead"))
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                if (!live.skip(SKIP_AHEAD)) notices.flash(Ui.tr("Este programa não deixa voltar nem avançar", "This program can't skip back or ahead"))
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                live.togglePause()
            KeyEvent.KEYCODE_MEDIA_PLAY ->
                if (live.paused()) live.togglePause()
            KeyEvent.KEYCODE_MEDIA_PAUSE ->
                if (!live.paused()) live.togglePause()
            else ->
                return false
        }
        overlay.show(true)      // the player: where it is on the line, and that it's paused
        return true
    }

    /** The next (or previous) channel in the category it was picked from, going round at the ends. */
    private fun zap(dir: Int) {
        val to = zapTarget(dir) ?: return
        opening.flip()
        live.play(to)
    }

    /** The channel after the one playing, in its category (`dir` -1: before); null for none. */
    fun zapTarget(dir: Int): Xtream.Channel? {
        val playing = live.playing()
        if (playing == null || lineup == null || playCat >= lineup!!.categories.size) return null
        val list = lineup!!.categories[playCat].channels
        if (list.isEmpty()) return null
        var at = list.indexOfFirst { it.id == playing.id }
        if (at < 0) at = if (playing.id != goneId || goneAt < 0) 0 else if (dir > 0) goneAt - 1 else goneAt
        return list[(at + dir + list.size) % list.size]
    }

    /** What's playing: the past program (catch-up, a recording), else the show on now; null without a guide. */
    fun playingShow(): Xtream.Program? {
        val channel = live.playing() ?: return null
        val past = live.catchup()
        if (past != null) return past
        val list = guideShows.programs(channel)
        val at = if (list == null) -1 else programAt(list, System.currentTimeMillis())
        return if (at >= 0) list!![at] else null
    }

    /** The player's About the show: what's playing on its own page, with what can be done with it. */
    /** Series choices for the show on now (asked for by voice). */
    fun seriesPlaying(p: Xtream.Program) {
        val channel = live.playing()
        if (channel != null) showMenus.seriesMenu(channel, p)
    }

    fun testUpNext() {
        overlay.testUpNext()
    }

    /** The Channels row, open (TestHook). */
    fun testChannels() {
        overlay.cardChannels()
        invalidate()
    }

    fun testMoments(count: Int, locked: Boolean) {
        overlay.testMoments(count, locked)
    }

    /** One of Glassio's Settings is open here (a list, a design, something it asks): closing it goes back there. */
    private var settingsFromHome = false

    fun settingsFromHome(): Boolean = settingsFromHome && mode == SETTINGS

    /** Glassio's Settings: setting [row] ([section]: the remote's buttons), Back going back to Glassio. */
    fun openSettingsFromHome(section: Int, row: Int) {
        if (row < 0 && section != LiveRows.KEYS_SECTION) {
            openSettings()
            return
        }
        if (mode != SETTINGS) settingsFrom = mode
        live.setPreview(false)
        enter(SETTINGS)
        settingsFromHome = true
        if (row >= 0) settings.openRow(row) else settings.openKeys()
        invalidate()
    }

    /**
     * The settings closed for something Live TV does next (a playlist added or switched, the profiles, a channel): it
     * stays open, also when they came from Glassio's Settings. Going back there first closed Live TV under it, with the
     * playlist already put aside and its sign-in page never seen.
     */
    fun leaveSettings() {
        settingsFromHome = false
        closeSettings()
    }

    /** Live TV's settings: in Glassio's, on their page; Back from them comes back here. */
    fun openSettings() {
        try {
            context.startActivity(android.content.Intent(context, com.glasslauncher.tv.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("open_settings", com.glasslauncher.tv.ui.SettingsPages.at("Live TV")).putExtra("open_settings_back", "live"))
        } catch (e: RuntimeException) {
            AppLog.w("live: settings: $e")
        }
    }

    /** From a setting back where it was opened: Glassio's Settings, else watching, the guide, or the categories (on the playing channel's). */
    fun closeSettings() {
        if (mode != SETTINGS) return
        if (settingsFromHome && context is android.app.Activity) {     // back to Glassio's Settings
            settingsFromHome = false
            live.backToSettings = true
            settings.closed()
            (context as android.app.Activity).finish()
            return
        }
        settings.closed()      // where it was, for next time
        if (settingsFrom == WATCH && live.playing() != null) {
            leave(WATCH)
            return
        }
        if (settingsFrom == GUIDE && lineup != null && !lineup!!.categories.isEmpty()) {
            enter(GUIDE)       // where it was (the settings may have hidden channels: kept in range)
            guidePage.gCat = Math.max(0, Math.min(lineup!!.categories.size - 1, guidePage.gCat))
            val rows = guidePage.guideChannels().size
            guidePage.gRow = Math.max(0, Math.min(rows - 1, guidePage.gRow))
            guidePage.gTop = scroll(guidePage.gRow, guidePage.gTop, G_ROWS, rows)
            guidePage.aimGuide(true)
            live.setPreview(true)
            guidePage.announceGuide()
            invalidate()
            return
        }
        enter(LIST)
        listPage.openCategories(playCat, listPage.listFromGuide)
    }

    fun confirmSignOut() {
        val others = LivePlaylists.all(context).size > 1
        LiveSheet.menu(context)
            .setTitle(Ui.tr("Sair da conta", "Sign out"))
            .setMessage(if (others)
                Ui.tr("Sair desta conta? Os favoritos, o Histórico e os lembretes dela somem; a TV ao vivo passa para a outra lista.",
                    "Sign out of this account? Its favorites, History and reminders go; Live TV moves to your other playlist.")
            else Ui.tr("Sair do seu provedor de IPTV nesta TV? Os canais somem até você entrar de novo.",
                "Sign out of your IPTV provider on this TV? The channels go away until you sign in again."))
            .setPositiveButton(Ui.tr("Sair", "Sign out"), android.content.DialogInterface.OnClickListener { _, _ -> live.signOut() })
            .setNegativeButton(Ui.tr("Cancelar", "Cancel"), null)
            .setIcons("exit", "close")
            .show()
    }

    private var mini: Paint? = null
    private val miniRect = RectF()

    /**
     * The guide in miniature, as the style on screen draws it (Settings > Style): its background, where the video and
     * the details are, the filters, the rows and the focus, at `width` from (left, top). Bars stand for the text.
     */
    fun drawStylePreview(c: Canvas, left: Float, top: Float, width: Float) {
        if (mini == null) mini = Paint(Paint.ANTI_ALIAS_FLAG)
        val mini = mini!!
        val s = width / 1920f
        val rr = 10 * LiveTheme.round
        c.save()
        c.translate(left, top)
        c.scale(s, s)
        miniRect.set(0f, 0f, 1920f, 1080f)
        c.clipRect(miniRect)
        LiveTheme.background(c, 1920, 1080, 1f)
        // The video and its progress.
        mini.color = 0xFF000000.toInt()
        miniRect.set(P_X, P_Y, P_X + P_W, P_Y + P_H)
        c.drawRoundRect(miniRect, 14f, 14f, mini)
        mini.color = LiveTheme.text
        c.drawRect(P_X, P_Y + P_H + 4, P_X + P_W * 0.4f, P_Y + P_H + 12, mini)
        // The details: title, time, synopsis.
        val ix = G_INFO_X
        val iw = Math.min(G_INFO_R - G_INFO_X, 1100f)
        mini.color = LiveTheme.pg(0xF2FFFFFF.toInt())
        c.drawRoundRect(ix, 66f, ix + iw * 0.5f, 110f, 12f, 12f, mini)
        mini.color = LiveTheme.pg(0x80FFFFFF.toInt())
        c.drawRoundRect(ix, 140f, ix + iw * 0.35f, 164f, 10f, 10f, mini)
        for (i in 0 until G_ABOUT_LINES) c.drawRoundRect(ix, 196f + i * 40, ix + iw * (if (i == G_ABOUT_LINES - 1) 0.6f else 0.95f), 216f + i * 40, 8f, 8f, mini)
        // The rows: a logo, the name, the programs; the focus on the fourth row's first one.
        val cell = (G_GRID_R - G_GRID_X) / (G_MINUTES / 30f)
        mini.color = LiveTheme.text
        c.drawRect(G_GRID_X + cell * 0.4f, G_TIMES_BASE + 10, G_GRID_X + cell * 0.4f + 4, 1080f, mini)
        for (r in 0 until G_ROWS) {
            val y = G_TOP + r * G_ROW_STEP
            if (y > 1080) break
            val colMid = (G_LOGO_X + G_COL_R - G_MARKS_W) / 2
            mini.color = LiveTheme.surface
            c.drawRoundRect(colMid - 60, y + 8, colMid + 60, y + G_ROW_H - 30, 10f, 10f, mini)
            mini.color = if (r == 3) LiveTheme.text else LiveTheme.pg(0x99FFFFFF.toInt())
            c.drawRoundRect(colMid - 70, y + G_ROW_H - 20, colMid + 70, y + G_ROW_H - 10, 5f, 5f, mini)
            var x = G_GRID_X
            var i = 0
            while (x < G_GRID_R - 20) {
                val cw = cell * (if ((r + i) % 3 == 0) 2 else 1) - 4
                val right = Math.min(G_GRID_R, x + cw)
                val focus = r == 3 && i == 0
                mini.color = if (focus) LiveTheme.tile else LiveTheme.cell(if (i == 0) LiveTheme.cellNow else LiveTheme.cellLater)
                miniRect.set(x, y, right, y + G_ROW_H)
                c.drawRoundRect(miniRect, rr, rr, mini)
                mini.color = if (focus) LiveTheme.ink else LiveTheme.pg(0xB3FFFFFF.toInt())
                c.drawRoundRect(x + 20, y + G_ROW_H / 2 - 9, x + Math.min(cw - 40, 220f), y + G_ROW_H / 2 + 9, 8f, 8f, mini)
                x += cw + 4
                i++
            }
        }
        c.restore()
        // Its frame.
        mini.style = Paint.Style.STROKE
        mini.strokeWidth = 2 * k
        mini.color = 0x33FFFFFF
        miniRect.set(left, top, left + width, top + width * 9 / 16)
        c.drawRoundRect(miniRect, 12 * k, 12 * k, mini)
        mini.style = Paint.Style.FILL
    }

    /** The style changed: its layout, lettering and colors, everywhere at once (the video moves with the guide's). */
    /** The reading of the look (LiveTheme.loads) its texts were made with. */
    var styledWith = 0
        private set

    fun restyle() {
        applyLayout()
        if (w > 0) onSizeChanged(w, h, w, h)
        guidePage.gChip_text = null
        guidePage.gAbout = null
        themeChanged()
        live.layoutChanged()
        if (mode == GUIDE) {
            val rows = guidePage.guideChannels()
            guidePage.gTop = scroll(guidePage.gRow, 0, G_ROWS, rows.size)
            guidePage.gRowsTop.snap(guidePage.gTop.toFloat())
        }
    }

    /** The channel's programs, or null while they load (asked for the first time, or again when old). */
    /** Watching full screen, nothing over it (the Up next card's place). */
    fun watching(): Boolean {
        return mode == WATCH && lineup != null
    }

    /** The category ↑ ↓ go through now, or null. */
    fun playingCategory(): Xtream.Category? {
        return if (lineup == null || playCat >= lineup!!.categories.size) null else lineup!!.categories[playCat]
    }

    /** The rail's OK: that channel, live. */
    fun tuneFromPlayer(channel: Xtream.Channel) {
        overlay.hide()
        tune(channel)
    }

    /** Moments: to that place in the show, into the catch-up when it's on now. */
    fun goToMoment(p: Xtream.Program, at: Long) {
        val channel = live.playing() ?: return
        if (live.catchup() != null) live.jump(at)
        else live.playCatchup(channel, p, at)
    }

    /** The playing channel's show on now, from its start (the overlay's Start over). */
    fun startOverPlaying() {
        startOver(live.playing())
    }

    /** A new full guide is in use: every channel's programs are read again (from it). */
    /** Another playlist: its groups are others. */
    fun closeMenu() {
        if (guideGroups.gGroups) guideGroups.closeGuideGroups()
        if (mode == GUIDE) guidePage.closeGuide()        // its channel full screen (the guide again when it has none)
    }

    /** A circular arrow about `s` across, centered at (cx, cy): catch-up's mark. */
    fun drawReplay(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        line.color = color
        line.strokeWidth = 0.24f * s
        markRect.set(cx - s * 0.6f, cy - s * 0.6f, cx + s * 0.6f, cy + s * 0.6f)     // its own: callers keep theirs in r
        c.drawArc(markRect, -60f, 300f, false, line)
        val ax = cx + s * 0.3f
        val ay = cy - s * 0.52f
        c.drawLine(ax, ay, ax - s * 0.42f, ay - s * 0.22f, line)
        c.drawLine(ax, ay, ax - s * 0.12f, ay + s * 0.4f, line)
    }

    /** In or out of the favorites: the Favorites category changes now, the file (read by the home screen) after. */
    fun toggleFavorite(channel: Xtream.Channel) {
        if (lineup == null || lineup!!.categories.isEmpty()) return
        val on = !Xtream.isFavorite(lineup, channel.id)
        if (on && lineup!!.away.contains(channel.id) && LiveOptions.hiddenChannels(context).contains(channel.id)) {      // hidden while it plays: wanted after all
            LiveOptions.showChannel(context, listOf(channel.id))
            live.relist()
        }
        val favs = lineup!!.categories[0].channels
        if (on) favs.add(channel)
        else for (i in favs.size - 1 downTo 0) if (favs[i].id == channel.id) favs.removeAt(i)
        val ch = channel
        val app = context.applicationContext
        LiveSave.run { Xtream.setFavorite(app, ch, on) }      // in the order pressed, also when Live TV closes right after
        LiveSpeech.say(this, if (on) Ui.tr("Nos favoritos", "Added to favorites") else Ui.tr("Fora dos favoritos", "Removed from favorites"))
        invalidate()
    }

    private val heart = android.graphics.Path()

    /** A heart about `s` wide, centered at (cx, cy): the favorites' mark. */
    fun drawHeart(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        heart.reset()
        heart.moveTo(cx, cy + s * 0.42f)
        heart.cubicTo(cx - s * 0.95f, cy - s * 0.1f, cx - s * 0.48f, cy - s * 0.78f, cx, cy - s * 0.28f)
        heart.cubicTo(cx + s * 0.48f, cy - s * 0.78f, cx + s * 0.95f, cy - s * 0.1f, cx, cy + s * 0.42f)
        heart.close()
        fill.shader = null
        fill.color = color
        c.drawPath(heart, fill)
    }

    // MARK: - Recording from the player

    /** The show on now on the channel playing live (what Record records), or null. */
    fun recordable(): Xtream.Program? {
        val ch = live.playing()
        if (ch == null || ch.id <= 0 || live.catchup() != null) return null
        return onNow(ch, System.currentTimeMillis())
    }

    /** Whether the show on now is being recorded. */
    fun recordingNow(): Boolean {
        val p = recordable()
        return p != null && LiveRecordings.recording(context, live.playing()!!.id, p.start)
    }

    /** Record (the player's button, the remote's Record key): the show on now from now to its end, or stop it. */
    fun toggleRecording() {
        if (live.growing() != null) {       // watching a recording as it's made: that one
            RecordService.stop(context, live.growing())
            notices.flash(Ui.tr("Gravação parada", "Recording stopped"))
            postDelayed({ overlay.refresh() }, 1500)
            return
        }
        val p = recordable()
        val ch = live.playing()
        if (p == null) {
            notices.flash(Ui.tr("Sem guia: não dá para saber até quando gravar", "No guide: there's no telling when the show ends"))
            return
        }
        val c = context
        if (LiveRecordings.recording(c, ch!!.id, p.start)) {
            RecordService.stop(c, LiveRecordings.idOf(ch.id, p.start))
            notices.flash(Ui.tr("Gravação parada", "Recording stopped"))
        } else {
            live.recordNow(item(LiveSchedule.RECORD, ch, p))
        }
        guideShows.marksAt = 0
        postDelayed({ overlay.refresh() }, 1500)     // its mark, once the recorder has started (or stopped)
    }

    /** Whether the player's bar seeks: a past program or a recording, or a live channel with catch-up (◀ goes back). */
    fun canSeek(): Boolean {
        val ch = live.playing()
        return live.catchup() != null || live.shifted() || live.rolling() || ch != null && ch.archive > 0
    }

    private var rewindAt: Long = 0

    /** When the buffer (Rewind any channel) starts, 0 without one. */
    fun bufferFrom(now: Long): Long {
        if (!live.rolling()) return 0
        val at = now - live.length()      // its length comes in steps: the time shown doesn't go to and fro
        if (Math.abs(at - rewindAt) > 20_000) rewindAt = at
        return rewindAt
    }

    /** From moment `at` (the buffer's start) `by` further back, in the catch-up; false when it doesn't go there. */
    fun rewindInto(at: Long, by: Long): Boolean {
        val ch = live.playing()
        val now = System.currentTimeMillis()
        if (ch == null || ch.archive <= 0 || !LiveOptions.rewindInto(context)) return false
        // The minute being made isn't in the catch-up yet.
        val to = Math.min(at, now - 60_000) - by
        val list = guideShows.programs(ch)
        val i = if (list == null) -1 else programAt(list, to)
        if (i < 0 || list!![i].start < catchupFrom(ch, now)) return false
        val p = list[i]
        live.playCatchup(ch, p, to - p.start)
        overlay.show(true)
        return true
    }

    /** To that moment of the channel playing live, from its catch-up (the player's line); says why when it doesn't go there. */
    fun goBackTo(at: Long) {
        val ch = live.playing() ?: return
        val now = System.currentTimeMillis()
        val to = Math.min(at, now - 60_000)      // the minute being made isn't in the catch-up yet
        val list = guideShows.programs(ch)
        val i = if (list == null) -1 else programAt(list, to)
        val p = if (i >= 0) list!![i] else aroundNow(ch, now)
        if (ch.archive <= 0 || p.start < catchupFrom(ch, now)) {
            notices.flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
            return
        }
        live.playCatchup(ch, p, Math.max(0L, to - p.start))
    }

    /** How far back the catch-up goes for what's on `ch` now, 0 for nowhere. */
    fun catchupReach(ch: Xtream.Channel, now: Long): Long {
        if (ch.archive <= 0) return 0
        val start = (onNow(ch, now) ?: aroundNow(ch, now)).start
        return if (start < catchupFrom(ch, now)) 0 else start
    }

    /** A channel without a guide: an hour around now stands in for the show. */
    private fun aroundNow(ch: Xtream.Channel, now: Long): Xtream.Program {
        val p = Xtream.Program()
        p.start = (now - HOUR) / 60_000 * 60_000
        p.end = p.start + 2 * HOUR
        p.title = ch.name ?: ""
        return p
    }

    /** A channel's picture is on its way (the screen's black, its name on it). */
    fun tuningNow(): Boolean {
        return mode == WATCH && dip.target > 0.5f
    }

    /** How far back ◀ goes on `channel` live, no earlier than the start of `p` (on now); 0: it can't. */
    fun rewindFrom(channel: Xtream.Channel, p: Xtream.Program, now: Long): Long {
        val past = channel.archive > 0 && p.start >= catchupFrom(channel, now)
        if (live.rolling() && !(past && LiveOptions.rewindInto(context))) return Math.max(p.start, bufferFrom(now))
        return if (past) p.start else 0
    }

    /** The remote's ⏪, and ◀ ▶ where the player's line can't go: `ms` back or ahead; live, back into the catch-up (ahead is live already). */
    fun seek(ms: Long) {
        if (live.catchup() != null || live.shifted()) {
            if (!live.skip(ms)) notices.flash(Ui.tr("Este programa não deixa voltar nem avançar", "This program can't skip back or ahead"))
        } else if (ms < 0) {
            rewindLive()
        } else {
            notices.flash(Ui.tr("Já está ao vivo", "You're watching it live"))
        }
    }

    /**
     * ◀ (or ⏪) on a live channel with catch-up: back into it, a minute or so before now. Not just the 10 seconds: the
     * provider keeps its catch-up a minute at a time, and the one being made isn't there yet (it would end at once,
     * back to live).
     */
    private fun rewindLive() {
        val ch = live.playing()
        // Rewind any channel: the TV's own buffer, to the second (and on channels without catch-up).
        if (live.rolling()) {
            live.skip(-SKIP_BACK)
            showBanner(ch)
            return
        }
        if (ch == null || ch.archive <= 0) {
            notices.flash(Ui.tr("Este canal não deixa voltar", "This channel can't rewind"))
            return
        }
        val now = System.currentTimeMillis()
        val p = onNow(ch, now) ?: aroundNow(ch, now)
        if (p.start < catchupFrom(ch, now)) {
            notices.flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
            return
        }
        live.playCatchup(ch, p, Math.max(0L, now - p.start - Math.max(SKIP_BACK, 60_000L)))
    }

    /** A channel as TalkBack says it: its number, its name as shown, its country. */
    fun spoken(c: Xtream.Channel?): String {
        return if (c == null) "" else LiveSpeech.channel(c.num, nameOf(c), tagOf(c))
    }

    fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    fun logo(url: String?): Bitmap? {
        return LiveLogos.get(context, url, Runnable { postInvalidate() })
    }

    init {
        settings = LiveSettings(this, a)
        overlay = LiveOverlay(this, a)
        isFocusable = true
        contentDescription = Ui.tr("TV ao vivo", "Live TV")
    }
}
