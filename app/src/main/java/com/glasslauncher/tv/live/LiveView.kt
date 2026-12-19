package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import java.io.IOException
import java.text.Normalizer
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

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
 */
internal class LiveView(a: Live) : View(a) {
    companion object {
        private const val SIGN_IN = 0
        private const val WATCH = 1
        private const val LIST = 2
        private const val GUIDE = 3
        private const val SETTINGS = 4
        private const val MARGIN = 80f
        private const val ROW_H = 64f
        private const val ROW_STEP = 70f
        private const val LIST_TOP = 200f
        private const val CAT_X = 80f
        private const val CAT_W = 400f
        private const val CH_X = 520f
        private const val PANEL_W = 1280f
        // The channel list (TiviMate's): the categories' column, the channels' panel and its header, the schedule beside it.
        private const val GR_W = 500f
        private const val GR_TOP = 40f
        private const val GR_STEP = 78f
        private const val C_TOP = 76f
        private const val SC_W = 520f
        /** The channel list's width and row pitch by style (applyLayout): YouTube TV's wide and tall, Sky's and Sling's slim. */
        private var CH_W = 600f
        private var C_STEP = 126f
        private const val EXIT_MS = 2000L
        private const val INK = 0xFF1C1C1E.toInt()
        private const val WHITE = 0xFFF5F5F7.toInt()
        private const val DIM = 0x99FFFFFF.toInt()
        private const val LIVE_RED = 0xFFFF453A.toInt()
        private const val PAST = 0xFF64D2FF.toInt()
        private const val DIGITS_MS = 1600L
        private const val DAY = 24 * 3600_000L
        private const val SKIP_BACK = 10_000L
        private const val SKIP_AHEAD = 30_000L
        /** The focus grows this much (the tvOS focus), with a shadow below it. */
        private const val GROW = 0.035f
        private const val SETTINGS_ROW = -1
        // Search: a category of its own (third, after All channels), the channels whose names match what was typed.
        private const val SEARCH = "search"
        private const val GP_RAIL = 110f
        private const val GP_W = 600f
        private val RAIL_ICONS = arrayOf("home", "search", "list", "recordings", "history", "settings")

        private fun folded(ch: Xtream.Channel): String {
            return ch.key
        }

        private const val STILL_AFTER_MS = 12_000L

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

        private fun kindName(kind: String): String {
            return if (kind == Xtream.M3U) Ui.tr("Link M3U", "M3U link") else if (kind == Xtream.MAG) Ui.tr("Portal MAG", "MAG portal") else "Xtream Codes"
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
        private const val C3_PANEL = 1020f
        private const val C3_CATS = 324f
        private const val C3_CAT_TOP = 87f
        private const val C3_CAT_STEP = 63f
        private const val C3_CH_TOP = 107f
        private const val C3_CH_STEP = 105f

        /** What's red on the screens: on a red focus, the focus's text color. */
        private fun accent(onFocus: Boolean): Int {
            return if (onFocus && LiveTheme.redFocus()) LiveTheme.ink else LIVE_RED
        }

        private fun dayOf(cal: java.util.Calendar, t: Long): Int {
            cal.timeInMillis = t
            return cal.get(java.util.Calendar.YEAR) * 400 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        }

        private var ART_X = 1180f
        private var ART_H = 410f

        /** Grows `rect` by `by` (a fraction) around its center: the tvOS focus. */
        private fun grow(rect: RectF, by: Float) {
            val dx = rect.width() * by / 2
            val dy = rect.height() * by / 2
            rect.inset(-dx, -dy)
        }

        /** The keys with a long press while watching (TiviMate's): they act when let go, or held, at once. */
        private fun holdable(code: Int): Boolean {
            return ok(code) || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_MENU
        }

        private const val SLEEP_WARNING = 60_000L
        private const val UP_NEXT_S = 10

        private fun ok(code: Int): Boolean {
            return code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        }

        /** 0 to 9 for the number keys (the remote's and a keyboard's number pad), else -1. */
        private fun digit(code: Int): Int {
            if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) return code - KeyEvent.KEYCODE_0
            if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) return code - KeyEvent.KEYCODE_NUMPAD_0
            return -1
        }

        private const val NOTICE_IN = 260L
        private const val NOTICE_HOLD = 2600L
        private const val NOTICE_OUT = 220L

        private fun easeOut(x: Float): Float { val v = Math.max(0f, Math.min(1f, x)); return 1 - (1 - v) * (1 - v) * (1 - v) }
        private fun easeIn(x: Float): Float { val v = Math.max(0f, Math.min(1f, x)); return v * v * v }

        /** What a channel's name carries besides its name: a country, its picture's quality (left out when comparing). */
        private val NAME_TAGS: Set<String> = HashSet(java.util.Arrays.asList("uk", "us", "usa", "ca", "au", "ie",
            "fr", "de", "es", "it", "nl", "pt", "br", "4k", "uhd", "fhd", "hd", "sd", "hevc", "h265", "raw", "vip", "backup",
            "the", "channel", "tv"))

        private fun followed(follows: List<String>, title: String?): Boolean {
            for (f in follows) if (LiveFollow.matches(f, Xtream.fold(title))) return true
            return false
        }

        /** A name folded, without its country and quality tags ("UK: BBC One HD" → "bbc one"). */
        private fun core(name: String?): String {
            val b = StringBuilder()
            for (w in fold(name).jsplit(" ")) {
                if (w.isEmpty() || NAME_TAGS.contains(w)) continue
                if (b.length > 0) b.append(' ')
                b.append(w)
            }
            return b.toString()
        }

        private fun fold(s: String?): String {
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

        // TiviMate's guide: the channels' column (logo, name, marks), the programs' grid beside it.
        /** The channels' column (the logo over its name, the marks at its end), then the programs' grid. */
        private var G_LOGO_X = 32f
        private var G_COL_R = 296f
        private var G_MARKS_W = 36f
        private var G_GRID_X = 308f
        private var G_GRID_R = 1900f
        private var G_TIMES_BASE = 448f
        private var G_TOP = 476f
        private var G_ROW_H = 80f
        private var G_ROW_STEP = 88f
        private var G_MINUTES = 120f
        /** The playing channel's window, at the top left (Live puts the video there while the guide is open). */
        @JvmField var P_X = 32f
        @JvmField var P_Y = 24f
        @JvmField var P_W = 640f
        @JvmField var P_H = 360f
        /** The focused program's details, right of the window. */
        private var G_INFO_X = 716f
        private var G_INFO_R = 1872f
        private const val HALF_HOUR = 30 * 60_000L
        private const val HOUR = 3600_000L
        private var G_ROWS = 6
        private const val G_AHEAD = 8
        /** The synopsis' lines in the guide's details; the show's picture behind them (only with the video at the left). */
        private var G_ABOUT_LINES = 3
        private var G_ART = true

        /**
         * The guide's layout for the design on screen: where the video is and how big, the details beside it, how tall
         * the rows are, how many show and how many hours across (Sky Q's video at the right and slim rows, YouTube TV's
         * compact top and tall rows, NOW's big picture, Sling's small one, Hulu's, Max's and Netflix's large ones at the
         * right, Disney+'s at the right with tall rows, Prime Video's at the left with the show's picture, Plex's small one
         * and three hours, Pluto TV's slim rows and an hour and a half).
         */
        /** Compact guide rows (Settings > Guide > Guide size): set before applyLayout. */
        @JvmField var compact = false

        @JvmStatic
        fun applyLayout() {
            var px = 32f
            var pw = 640f
            var ph = 360f
            var infoX = 716f
            var infoR = 1872f
            var chipY = 350f
            var times = 448f
            var top = 476f
            var rowH = 80f
            var step = 88f
            var minutes = 120f
            var artX = 1180f
            var artH = 410f
            var rows = 6
            var lines = 3
            var art = true
            when (LiveTheme.layoutStyle()) {
                LiveTheme.SKY -> {
                    px = 1248f; infoX = 32f; infoR = 1216f; rowH = 66f; step = 72f; rows = 8; minutes = 90f; art = false
                }
                LiveTheme.YOUTUBE -> {
                    pw = 480f; ph = 270f; infoX = 544f; lines = 1; chipY = 286f; times = 384f; top = 412f; rowH = 88f; step = 96f
                    rows = 7; minutes = 150f; artH = 330f
                }
                LiveTheme.NOW -> {
                    pw = 800f; ph = 450f; infoX = 864f; lines = 4; chipY = 386f; times = 528f; top = 556f; artX = 1300f; artH = 470f
                }
                LiveTheme.SLING -> {
                    px = 1440f; pw = 448f; ph = 252f; infoX = 32f; infoR = 1408f; lines = 1; chipY = 286f; times = 384f; top = 412f
                    rowH = 68f; step = 74f; rows = 9; art = false
                }
                LiveTheme.HULU -> {
                    px = 1152f; pw = 736f; ph = 414f; infoX = 32f; infoR = 1120f; lines = 4; chipY = 386f; times = 492f; top = 520f
                    rowH = 84f; step = 92f; art = false
                }
                LiveTheme.NETFLIX -> {     // the biggest picture, at the right, the details beside it
                    px = 1040f; pw = 848f; ph = 477f; infoX = 32f; infoR = 1000f; lines = 4; chipY = 386f; art = false
                }
                LiveTheme.PRIME -> {       // the video at the left with the show's picture, slim rows
                    pw = 576f; ph = 324f; infoX = 640f; lines = 2; chipY = 312f; rowH = 72f; artX = 1240f; artH = 360f
                }
                LiveTheme.DISNEY -> {      // the video at the right, tall rows
                    px = 1184f; pw = 704f; ph = 396f; infoX = 32f; infoR = 1152f; chipY = 350f; rowH = 84f; art = false
                }
                LiveTheme.MAX -> {         // the large picture at the right, 2½ hours across
                    px = 1120f; pw = 768f; ph = 432f; infoX = 32f; infoR = 1088f; chipY = 350f; rowH = 76f; minutes = 150f; art = false
                }
                LiveTheme.PLEX -> {        // a small video, 3 hours across and many rows
                    pw = 432f; ph = 243f; infoX = 496f; lines = 1; chipY = 286f; rowH = 66f; minutes = 180f; artX = 1300f; artH = 300f
                }
                LiveTheme.CINEMA -> {      // the details at the left, the video at the right, room for the rows
                    px = 1320f; pw = 528f; ph = 297f; infoX = 72f; infoR = 1200f; lines = 3; chipY = 340f; rowH = 96f; art = false
                }
                LiveTheme.PLUTO -> {       // a guide first: slim rows, 1½ hours across
                    pw = 592f; ph = 333f; infoX = 656f; lines = 2; chipY = 312f; rowH = 64f; minutes = 90f; art = false
                }
                else -> {
                }
            }
            // The filters are gone: the time line sits under the video or the details, whichever ends lower.
            times = Math.max(chipY, P_Y + ph) + 50
            top = times + 28
            if (compact) rowH = Math.round(rowH * 0.76f).toFloat()
            step = rowH + (if (LiveTheme.cinema()) 9 else 4)
            val c3 = LiveTheme.cinema()
            P_Y = if (c3) 45f else 24f
            G_LOGO_X = if (c3) 72f else 32f
            G_COL_R = if (c3) 423f else 296f       // Glassio 3: room for a logo and the name
            G_GRID_X = if (c3) 432f else 308f
            G_GRID_R = if (c3) 1920f else 1900f
            if (c3) {       // the mockup's places: the hours across at 391, the rows from 420, half an hour 387 wide
                times = 391f
                top = 420f
            }
            rows = Math.max(4, ((1080 - 12 - top) / step).toInt())
            P_X = px
            P_W = pw
            P_H = ph
            G_INFO_X = infoX
            G_INFO_R = infoR
            CHIP_Y = chipY
            G_TIMES_BASE = times
            G_TOP = top
            G_ROW_H = rowH
            G_ROW_STEP = step
            G_ROWS = rows
            G_MINUTES = minutes
            G_ABOUT_LINES = lines
            G_ART = art
            when (LiveTheme.layoutStyle()) {
                LiveTheme.YOUTUBE -> { CH_W = 680f; C_STEP = 144f }
                LiveTheme.HULU, LiveTheme.DISNEY, LiveTheme.MAX -> { CH_W = 640f; C_STEP = 134f }
                LiveTheme.SKY, LiveTheme.SLING, LiveTheme.PLEX, LiveTheme.PLUTO -> { CH_W = 560f; C_STEP = 104f }
                LiveTheme.CINEMA -> { CH_W = 696f; C_STEP = C3_CH_STEP }
                else -> { CH_W = 600f; C_STEP = 126f }
            }
            ART_X = artX
            ART_H = artH
        }

        /**
         * The guide's filters (Sling's, YouTube TV's): All, then Favorites, Sports, Movies, News, Kids across every
         * channel; gChips while the focus is on them (↑ from the top row), gFiltered the channels the filter keeps.
         */
        private const val F_ALL = 0
        private const val F_FAVORITES = 1
        private const val F_SPORTS = 2
        private const val F_MOVIES = 3
        private const val F_NEWS = 4
        private const val F_KIDS = 5
        private const val FILTERS = 6
        private var CHIP_Y = 350f
        private const val CHIP_H = 48f

        /** The focus's fill and line where it's soft: grey, its edge in the theme's colour. */
        private const val SOFT = 0xFF3A3A40.toInt()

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

        // What each filter looks for in a channel's name and its group's (folded), and in the show on now's title (sports).
        private val FILTER_WORDS: Array<Array<String>> = arrayOf(arrayOf(), arrayOf(),
            arrayOf("sport", "espn", "dazn", "tnt sports", "bein", "eurosport", "f1", "nfl", "nba", "mlb", "nhl", "golf", "racing",
                "premier league", "laliga", "fox soccer", "tennis", "fight", "ufc", "wwe", "fanduel", "bally"),
            arrayOf("movie", "cinema", "film", "hbo", "showtime", "starz", "cinemax", "tcm", "amc", "fx movie", "epix", "mgm",
                "hallmark movies", "lifetime movies", "paramount", "kino"),
            arrayOf("news", "cnn", "msnbc", "fox business", "cnbc", "bloomberg", "euronews", "al jazeera", "c-span", "cspan",
                "newsmax", "weather", "france 24", "dw ", "nbc now"),
            arrayOf("kids", "kid", "cartoon", "nick", "disney", "boomerang", "cbbc", "cbeebies", "baby", "junior", "pbs kids",
                "nicktoons", "toon", "discovery family", "pop", "tiny pop", "jr"))
        private val SPORTS_TITLES = arrayOf("football", "soccer", "nfl", "nba", "mlb", "nhl", "cricket", "rugby", "golf",
            "tennis", "grand prix", "formula 1", "boxing", "ufc", "racing", "premier league", "champions league", "serie a",
            "laliga", "bundesliga", "match", " v ", " vs ")

        /** A channel's guide that didn't come is asked for again after this long. */
        private const val GUIDE_AGAIN = 3 * 60_000L

        /** The program on at `time` (or, before any starts, the first one), as an index; -1 = none. */
        private fun programAt(list: List<Xtream.Program>?, time: Long): Int {
            if (list == null) return -1
            for (i in 0 until list.size) if (list[i].end > time) return i
            return -1
        }

        /** How far back the channel's catch-up goes: its days, or now (none). */
        private fun catchupFrom(channel: Xtream.Channel, now: Long): Long {
            return if (channel.archive > 0) now - channel.archive * DAY else now
        }

        /** Whether program `p` (over) can play from the channel's catch-up. */
        @JvmStatic
        fun replayable(channel: Xtream.Channel, p: Xtream.Program, now: Long): Boolean {
            return channel.archive > 0 && p.end <= now && p.start >= catchupFrom(channel, now)
        }

        private fun videoRight(): Boolean {
            return P_X > 960
        }

        private const val RAIL_OPEN_W = 400f

        private const val TAG_NEW = 0xFF2E9E5B.toInt()
        private const val TAG_REPEAT = 0xFF4E6B82.toInt()
        private const val TAG_FIRST = 0xFF9A6A00.toInt()

        /** NEW: Glassio 3's is the same red as on Home. */
        private fun newTag(): Int {
            return if (LiveTheme.cinema()) LIVE_RED else TAG_NEW
        }

        /** What's about the past (catch-up, already aired): Glassio 3 keeps it grey, with one accent on the page. */
        private fun pastColor(): Int {
            return if (LiveTheme.cinema()) LiveTheme.pg(0xFFB3B3B8.toInt()) else PAST
        }

        private const val GOAL_MS = 6000L
        private const val GOAL_OFFER_MS = 10_000L
        /** The card's widest. */
        private const val GOAL_W = 760f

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

        @JvmStatic
        fun minutesLeft(minutes: Int): String {
            val h = if (minutes >= 60) (minutes / 60).toString() + "" else ""
            val m = (minutes % 60).toString() + ""
            if (Ui.ru) return "Осталось " + (if (h.isEmpty()) "" else "$h ч ") + m + " мин"
            if (Ui.es) return "Quedan " + (if (h.isEmpty()) "" else "$h h ") + m + " min"
            if (Ui.de) return "Noch " + (if (h.isEmpty()) "" else "$h Std. ") + m + " Min."
            if (Ui.fr) return "Encore " + (if (h.isEmpty()) "" else "$h h ") + m + " min"
            if (Ui.it) return "Mancano " + (if (h.isEmpty()) "" else "$h h ") + m + " min"
            if (Ui.en) return (if (h.isEmpty()) "" else "${h}h ") + m + " min left"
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

        /** "BBC One · bbc1.uk", and where from when there's more than one source. */
        private fun guideLabel(g: Array<String>): String {
            return g[1] + " · " + g[0] + (if (LiveGuideSources.isProvider(g[2])) "" else " · " + g[2])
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

        private fun scroll(focus: Int, top: Int, rows: Int, size: Int): Int {
            var top = top
            if (focus < top + 1) top = focus - 1
            else if (focus > top + rows - 2) top = focus - rows + 2
            return Math.max(0, Math.min(Math.max(0, size - rows), top))
        }

        private fun initials(name: String?): String {
            val n = name?.replace(Regex("[^\\p{L}\\p{N} ]"), " ")?.jtrim() ?: ""
            if (n.isEmpty()) return "TV"
            val words = n.jsplit("\\s+")
            var s = words[0].substring(0, Math.min(2, words[0].length))
            if (words.size > 1 && s.length == 1) s += words[1][0]
            return s.uppercase(java.util.Locale.ROOT)
        }
    }

    private val live: Live = a
    private var mode = WATCH
    private var k = 1f
    private var w = 0
    private var h = 0

    // Motion: the screen coming in (0 → 1) or going (→ 0, then `closingTo`); a new channel fading in from black.
    private val appear = Spring(0.38f, 1f, 1f)
    private val dip = Spring(0.24f, 1f, 0f)
    private var closingTo = -1
    private var lastFrame: Long = 0

    // Signing in: the rows (0 server, 1 username, 2 password, 3 the button), what was typed, the focus's row.
    private var field = 0
    private var server = ""
    private var user = ""
    private var pass = ""
    /** The sign-in's kind of playlist (Xtream.XTREAM, M3U, MAG): its fields follow. */
    private var signKind = Xtream.XTREAM
    private val sField = Spring(0.22f, 0.86f, 0f)

    // The list: which column has the focus (0 categories, 1 channels), each one's focused row and first visible row;
    // the springs that slide the focus (row, column) and scroll each column.
    private var lineup: Xtream.Lineup? = null
    /** The focused category (SETTINGS_ROW: the Settings row, drawn first, above Favorites), the playing one. */
    private var column = 1
    private var cat = 0
    private var catTop = 0
    private var ch = 0
    private var chTop = 0
    private var playCat = 0
    private val lCat = Spring(0.22f, 0.86f, 0f)
    private val lCh = Spring(0.22f, 0.86f, 0f)
    private val lCol = Spring(0.24f, 1f, 1f)
    private val lCatTop = Spring(0.3f, 1f, 0f)
    private val lChTop = Spring(0.3f, 1f, 0f)

    // The status line (errors, loading), the buffering spinner, the subtitle on screen.
    private var subtitle = ""
    private var subtitleLayout: StaticLayout? = null
    private var sampleLayout: StaticLayout? = null
    private var captionStyle = 0
    private var subtitlePaint: TextPaint? = null
    private var status = ""
    private var buffering = false
    private var spinAt: Long = 0
    private var backAt: Long = 0

    // Typing a channel number: the digits so far and the channel they tune (shown as you type), when the last came.
    private var digits = ""
    private var digitsChannel: Xtream.Channel? = null
    private var digitsAt: Long = 0
    private val digitsDone = Runnable { commitDigits() }

    private val search = Xtream.Category()
    // Recordings: a category of its own (after Search), a stand-in channel per recording (its id below zero).
    private val recordings = Xtream.Category()
    /** The rows made from rules (LiveSmart), when there are any. */
    private val smartGroup = Xtream.Category()
    private val recById: MutableMap<Int, LiveRecordings.Rec> = HashMap()
    private val recNote: MutableMap<Int, String?> = HashMap()
    // History: the channels watched lately (the remote's long ↑, TiviMate's), after Recordings.
    private val history = Xtream.Category()
    private var recStamp: Long = -1
    private var query = ""

    // OK in the guide acts when it's let go (held: in or out of the favorites); only if it was pressed there.
    private var okDown = false
    private var okHeld = false

    private lateinit var title: Paint
    private lateinit var bigTitle: Paint
    private lateinit var warn: Paint
    private lateinit var label: Paint
    private lateinit var labelOn: Paint
    private lateinit var small: Paint
    private lateinit var number: Paint
    private lateinit var numberOn: Paint
    private lateinit var pillText: Paint
    private lateinit var fill: Paint
    private lateinit var glow: Paint
    private lateinit var spinner: Paint
    private lateinit var line: Paint
    private lateinit var typed: Paint
    private var lName: Paint? = null
    private lateinit var lShow: Paint
    private lateinit var lHead: Paint
    private lateinit var lSmall: Paint
    private lateinit var lNum: Paint
    private lateinit var lGroup: Paint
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
    private val dayFormat = java.text.SimpleDateFormat("EEEE, d MMM", Ui.locale())
    /** The guide's day, short (Sun, 25 Oct), in the language's own order. */
    private val dayShort = java.text.SimpleDateFormat(
        android.text.format.DateFormat.getBestDateTimePattern(Ui.locale(), "EEEdMMM"), Ui.locale())
    /** The list came from the guide (its Back): Back there leaves Live TV (twice); from watching, back to the video. */
    private var listFromGuide = false
    /** The screen the settings were opened from (WATCH, GUIDE or LIST), to go back to. */
    private var settingsFrom = LIST
    /** A key held while watching (TiviMate's long presses): which, and whether its long press already acted. */
    private var pressCode = -1
    private var pressLong = false
    private var backLong = false
    /** With the focus in the schedule (column 2, → from a channel): the focused program's place in its programs. */
    private var sIdx = 0
    // The guide's groups (◀ in the guide, TiviMate's): the menu rail and the categories beside the guide, which
    // moves over; ↑ ↓ pick the category (the guide follows), ← the rail, → or OK back to the guide.
    private var gGroups = false
    private var gRail = false
    private var railDown = false
    private var railHeld = false
    private var gRailIdx = 0
    private var gGroupIdx = 0
    private var gGroupTopI = 0
    private val panelCats: MutableList<Int> = ArrayList()
    private val gPanel = Spring(0.26f, 1f, 0f)
    private val gGroupRow = Spring(0.22f, 0.86f, 0f)
    private val gGroupTop = Spring(0.3f, 1f, 0f)
    /** The rail opening (1: its names beside its icons, YouTube TV's side menu) while it has the focus. */
    private val gRailOpen = Spring(0.26f, 1f, 0f)
    private val gRailRow = Spring(0.22f, 0.86f, 0f)
    private lateinit var fit: TextPaint
    private val r = RectF()
    private val box = RectF()
    private val dst = RectF()
    private val focusRect = RectF()
    private var panelShade: Shader? = null

    /** Live TV's own settings (the categories' last row), drawn here when mode is SETTINGS. */
    private val settings: LiveSettings
    /** What's playing and its buttons, over the video while watching. */
    private val overlay: LiveOverlay
    /** Every category, the hidden ones too (lineup.categories leaves those out). */
    private val allCategories: MutableList<Xtream.Category> = ArrayList()

    fun release() {
        epgIo.shutdownNow()
        afterRows.shutdownNow()
    }

    // MARK: - What Live tells it

    fun showSignIn() {
        // Shown at once, whatever was fading out: Add a playlist closes the settings first, and that fade, still going,
        // took the screen back to the (now empty) player when it ended, a black screen.
        closingTo = -1
        appear.snap(1f)
        appear.target = 1f
        mode = SIGN_IN
        field = 0
        sField.snap(0f)
        signKind = Xtream.kind(context)
        server = Xtream.server(context)
        user = Xtream.second(context)
        pass = ""
        status = ""
        invalidate()
    }

    fun setLineup(l: Xtream.Lineup, categoryId: String?) {
        lineup = l
        categoryCountry = l.countries ?: LiveCountry.categories(l)     // made with the list, off this thread
        val forHome = categoryCountry
        val app = context.applicationContext
        Thread({ LiveCountry.saveCategories(app, forHome) }, "live-countries").start()
        // Search and Recordings are pages of their own (the menu, the rail), not rows in the list.
        recordings.id = "recordings"
        recordings.name = Ui.tr("Gravações", "Recordings")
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
        recStamp = -1
        refreshRecordings()
        runSearch()
        providerOrder.clear()
        providerOrder.addAll(l.categories)
        val every = l.every()
        position.clear()
        for (i in 0 until every.size) position[every[i]] = i
        sort()
        // The saved category; without one, Favorites when there are any, else all channels.
        var at = if (!l.categories.isEmpty() && !l.categories[0].channels.isEmpty()) 0 else Math.min(1, l.categories.size - 1)
        // (Not Search: what was typed is gone.)
        for (i in 0 until l.categories.size) if (l.categories[i].id == categoryId && l.categories[i] !== search) at = i
        cat = Math.max(0, at)
        playCat = cat
        val playing = live.playing()
        ch = 0
        if (playing != null) {
            val list = l.categories[cat].channels
            for (i in 0 until list.size) if (list[i].id == playing.id) ch = i
        }
        if (mode == SIGN_IN) mode = WATCH
        keepVisible()
        aimList(true)
        invalidate()
    }

    // The provider's order of the categories and of the channels (their place in All channels), for sorting back.
    private val providerOrder: MutableList<Xtream.Category> = ArrayList()
    private val position: MutableMap<Xtream.Channel, Int> = HashMap()

    /**
     * The categories and their channels in the order picked in the settings (by name, by number, or the provider's);
     * Favorites keep the order they were put in and Search its own. Then the hidden categories leave.
     */
    private fun sort() {
        val byChannel = LiveOptions.channelSort(context)
        val byCategory = LiveOptions.categorySort(context)
        allCategories.clear()
        val mine: MutableList<Xtream.Category> = ArrayList()
        for (i in 0 until providerOrder.size) {
            val cg = providerOrder[i]
            if (i < 2 || cg === search || cg === recordings || cg === history || cg === smartGroup) allCategories.add(cg) else mine.add(cg)
        }
        if (byCategory == LiveOptions.BY_NAME) {
            // Each one's key once, not twice per comparison (LiveCountry.categorySortKey).
            val key: MutableMap<Xtream.Category, String> = java.util.IdentityHashMap()
            for (cg in mine) key[cg] = LiveCountry.categorySortKey(cg.name)
            Collections.sort(mine) { a, b -> key[a]!!.compareTo(key[b]!!) }
        }
        allCategories.addAll(mine)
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
            if (cg !== search && cg !== recordings && cg !== history) Collections.sort(cg.channels, order)
        }
        filterHidden()
    }

    private fun place(ch: Xtream.Channel): Int {
        val p = position[ch]
        return p ?: Int.MAX_VALUE
    }


    /** The sort changed in the settings: everything in the new order, the focus on the same channels. */
    fun sortChanged() {
        if (lineup == null) return
        val catId = idAt(cat)
        val playId = idAt(playCat)
        val guideId = idAt(gCat)
        var list = channels()
        var rows = guideChannels()
        val focused = if (ch < list.size) list[ch] else null
        val guideRow = if (gRow < rows.size) rows[gRow] else null
        sort()
        if (cat != SETTINGS_ROW) cat = indexOf(catId)
        playCat = indexOf(playId)
        gCat = indexOf(guideId)
        list = channels()
        ch = Math.max(0, list.indexOf(focused))
        rows = guideChannels()
        gRow = Math.max(0, rows.indexOf(guideRow))
        invalidate()
    }

    /**
     * The Recordings category's rows, again when the recordings changed (one is recording, one was deleted): each a
     * stand-in channel (the channel's logo, when and how long) with the show's title before it.
     */
    private fun refreshRecordings() {
        val stamp = LiveRecordings.stamp(context)
        if (stamp == recStamp) return
        recStamp = stamp
        recordings.channels.clear()
        recById.clear()
        recNote.clear()
        val day = java.text.SimpleDateFormat("EEE d MMM", Ui.locale())
        val all = LiveRecordings.all(context)
        for (i in 0 until all.size) {
            val r = all[i]
            val pc = Xtream.Channel()
            pc.id = -(i + 1)
            pc.logo = r.ch!!.logo
            pc.category = r.ch!!.category
            val minutes = Math.max(1L, (Math.min(r.end, System.currentTimeMillis()) - r.start) / 60_000)
            pc.name = day.format(java.util.Date(r.start)) + ", " + Ui.time(r.start) + "  ·  " + minutes + " min"
            recordings.channels.add(pc)
            recById[pc.id] = r
            val title = if (r.title.isEmpty()) r.ch!!.name else r.title
            recNote[pc.id] = if (LiveRecordings.RECORDING == r.state) "● " + title
                else if (LiveRecordings.FAILED == r.state) title + " (" + Ui.tr("falhou", "failed") + ")" else title
        }
    }

    /** History's channels: the ones watched lately, as the lineup shows them (the latest first). */
    private fun refreshHistory() {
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
        lineup!!.categories.clear()
        for (i in 0 until allCategories.size) {
            val cg = allCategories[i]
            if (i < 2 || cg === search || cg === recordings || cg === history || cg === smartGroup || !hidden.contains(cg.id)) lineup!!.categories.add(cg)
        }
    }

    /** A category was hidden or shown: the list changes, the focus stays on the same categories (by id). */
    fun hiddenChanged() {
        if (lineup == null) return
        val catId = idAt(cat)
        val playId = idAt(playCat)
        val guideId = idAt(gCat)
        filterHidden()
        if (cat != SETTINGS_ROW) cat = indexOf(catId)
        playCat = indexOf(playId)
        gCat = indexOf(guideId)
        invalidate()
    }

    private fun idAt(i: Int): String? {
        return if (i >= 0 && i < lineup!!.categories.size) lineup!!.categories[i].id else ""
    }

    /** The category with `id` (a hidden one: All channels). */
    private fun indexOf(id: String?): Int {
        for (i in 0 until lineup!!.categories.size) if (lineup!!.categories[i].id!! == id) return i
        return Math.min(1, lineup!!.categories.size - 1)
    }

    /** The provider's own categories, hidden ones too: what the settings list. */
    fun providerCategories(): MutableList<Xtream.Category> {
        val out: MutableList<Xtream.Category> = ArrayList()
        for (i in 2 until allCategories.size) {
            val cg = allCategories[i]
            if (cg !== search && cg !== recordings && cg !== history) out.add(cg)
        }
        return out
    }

    fun lineup(): Xtream.Lineup? {
        return lineup
    }

    /** The channels ↑ ↓ go through, and the guide opens on: category `id` (Favorites, from the home screen's row). */
    fun useCategory(id: String?) {
        if (lineup == null) return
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
            if (cg === search || cg === recordings || cg === history) continue
            if (ch.category!! == cg.id) {
                playCat = i
                return
            }
        }
    }

    fun categoryId(): String? {
        return if (lineup == null || playCat >= lineup!!.categories.size) "" else lineup!!.categories[playCat].id
    }

    fun openList() {
        if (lineup == null) return
        live.setPreview(false)
        enter(LIST)
        listFromGuide = false
        refreshHistory()
        column = 1
        cat = playCat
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

    /** A channel (or program) starts, or a key while watching: what's playing shows over the video. */
    fun showBanner(c: Xtream.Channel?) {
        val past = live.catchup()
        LiveSpeech.say(this, LiveSpeech.join(spoken(c), if (past == null) "" else past.title))
        overlay.brief()     // drawn only while watching: from the guide or the list, it shows as they go
        invalidate()
    }

    /** The player's tracks changed: the overlay's buttons (audio, subtitles) and the stream's tags follow. */
    fun tracksChanged() {
        overlay.refresh()
    }

    /** What the subtitles say now ("" for nothing). */
    fun setSubtitle(text: String) {
        if (text == subtitle) return
        subtitle = text
        subtitleLayout = null
        invalidate()
    }

    /** The subtitle, centered, as the settings' Captions say: above the overlay while it shows. */
    private fun drawSubtitle(c: Canvas) {
        if (subtitle.isEmpty() || mode != WATCH) return
        if (subtitleLayout == null) subtitleLayout = captionLayout(subtitle)
        drawCaption(c, subtitleLayout!!, w / 2f, if (overlay.tall()) 500 * k else h - 64 * k)
    }

    /** A sample of the captions as set (the settings' Captions), centered on cx, its last line at `bottom`. */
    fun drawCaptionSample(c: Canvas, cx: Float, bottom: Float) {
        if (sampleLayout == null) {
            sampleLayout = captionLayout(Ui.tr("Assim ficam as legendas.", "This is how captions will look."))
        }
        drawCaption(c, sampleLayout!!, cx, bottom)
    }

    /** The captions' look changed: the paint and the lines are made again. */
    fun captionsChanged() {
        subtitlePaint = null
        sampleLayout = null
        subtitleLayout = null
        invalidate()
    }

    private fun captionLayout(text: String): StaticLayout {
        if (subtitlePaint == null) {
            val ctx = context
            captionStyle = LiveOptions.ccStyle(ctx)
            subtitlePaint = TextPaint(Ui.text(Ui.medium, LiveOptions.CC_SIZES[LiveOptions.ccSize(ctx)] * k,
                LiveOptions.CC_COLORS[LiveOptions.ccColor(ctx)]))
            subtitlePaint!!.strokeJoin = Paint.Join.ROUND
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, subtitlePaint!!, Math.round(1400 * k))
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setMaxLines(4).build()
    }

    /** Lines of captions: on a dark band, a black box, or outlined in black with nothing behind. */
    private fun drawCaption(c: Canvas, layout: StaticLayout, cx: Float, bottom: Float) {
        var widest = 0f
        for (i in 0 until layout.lineCount) widest = Math.max(widest, layout.getLineWidth(i))
        val top = bottom - layout.height
        if (captionStyle != LiveOptions.CC_OUTLINE) {
            fill.shader = null
            fill.color = if (captionStyle == LiveOptions.CC_BOX) 0xFF000000.toInt() else 0xB3000000.toInt()
            r.set(cx - widest / 2 - 20 * k, top - 10 * k, cx + widest / 2 + 20 * k, bottom + 10 * k)
            c.drawRoundRect(r, if (captionStyle == LiveOptions.CC_BOX) 4 * k else 12 * k, if (captionStyle == LiveOptions.CC_BOX) 4 * k else 12 * k, fill)
        }
        c.save()
        c.translate(cx - 700 * k, top)
        if (captionStyle == LiveOptions.CC_OUTLINE) {       // the outline first, the letters over it
            val p = subtitlePaint!!
            val color = p.color
            p.style = Paint.Style.STROKE
            p.strokeWidth = Math.max(3f, p.textSize / 7)
            p.color = 0xFF000000.toInt()
            layout.draw(c)
            p.style = Paint.Style.FILL
            p.color = color
        }
        layout.draw(c)
        c.restore()
    }

    /** A channel starts: the video goes to black until its first frame (tuned), so nothing half-decoded shows. */
    fun tuning() {
        dip.snap(1f)
        tunedAt = 0
        tuningAt = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

    /** The new channel's first frame is on screen: it fades in. */
    fun tuned() {
        dip.target = 0f
        if (dip.value > 0.5f) tunedAt = android.os.SystemClock.uptimeMillis()
        invalidate()
    }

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
        if (mode == GUIDE) s = Ui.tr("Ainda tentando este canal", "Still trying this channel")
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
        if (mode != SETTINGS || next == SETTINGS) return
        settings.closed()
        settingsFromHome = false
    }

    private fun enter(next: Int) {
        leftSettings(next)
        if (mode != next || closingTo >= 0) appear.snap(0f)
        appear.target = 1f
        closingTo = -1
        mode = next
    }

    /** The screen goes (fading out), then `next` takes over. */
    private fun leave(next: Int) {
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
        title = Ui.text(Ui.displaySemibold, 46 * k, WHITE)
        bigTitle = Ui.text(Ui.displaySemibold, 64 * k, WHITE)
        warn = Ui.text(Ui.regular, 24 * k, 0xFFFFC266.toInt())
        label = Ui.text(Ui.medium, 28 * k, 0xCCFFFFFF.toInt())
        labelOn = Ui.text(Ui.semibold, 28 * k, WHITE)
        small = Ui.text(Ui.regular, 23 * k, DIM)
        number = Ui.numbers(Ui.medium, 25 * k, DIM)
        numberOn = Ui.numbers(Ui.semibold, 25 * k, 0xCCFFFFFF.toInt())
        pillText = Ui.text(Ui.semibold, 19 * k, 0xFFFFFFFF.toInt())
        pillText.letterSpacing = 0.08f
        fit = TextPaint()
        fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // The focus: white with a soft shadow below (it "rises").
        glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.color = WHITE
        glow.setShadowLayer(26 * k, 0f, 10 * k, 0x80000000.toInt())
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
        val ps = LiveTheme.pane and 0x00FFFFFF
        panelShade = LinearGradient(0f, 0f, PANEL_W * k, 0f, intArrayOf(0xF5000000.toInt() or ps, 0xEB000000.toInt() or ps, ps),
            floatArrayOf(0f, 0.8f, 1f), Shader.TileMode.CLAMP)
        overlay.size(k, w, h)
        subtitlePaint = null
        sampleLayout = null
        subtitleLayout = null
        gTitle = null     // the guide's paints, for the new size
        lName = null      // and the list's
        settings.size(k)
        keepVisible()
        aimList(true)
    }

    // MARK: - Drawing

    /** One frame of every spring; true while any of them moves. */
    private fun step(): Boolean {
        val now = SystemClock.uptimeMillis()
        val gap = now - lastFrame
        val dt = if (lastFrame == 0L || gap > 100) 1 / 60f else gap / 1000f    // after a pause, no jump
        lastFrame = now
        var moving = appear.step(dt) or dip.step(dt) or sField.step(dt) or (tunedAt > 0) or (dip.value > 0.5f && android.os.SystemClock.uptimeMillis() - tuningAt < 400)
        moving = moving or (lCat.step(dt) or lCh.step(dt) or lCol.step(dt) or lCatTop.step(dt) or lChTop.step(dt))
        moving = moving or (fRow.step(dt) or fA.step(dt) or fB.step(dt) or fCol.step(dt) or gRowsTop.step(dt) or gTimeOff.step(dt) or info.step(dt))
        gRailOpen.target = if (gGroups && gRail) 1f else 0f
        gRailRow.target = gRailIdx.toFloat()
        moving = moving or (settings.step(dt) or overlay.step(dt) or gPanel.step(dt) or gGroupRow.step(dt) or gGroupTop.step(dt)
            or gRailOpen.step(dt) or gRailRow.step(dt))
        if (closingTo >= 0 && appear.value <= 0.01f) {    // the screen has gone: the next one is there already
            mode = closingTo
            closingTo = -1
            appear.snap(1f)
            moving = true
        }
        return moving
    }

    /** The test broadcast's plain picture behind everything (the video can't be captured): null when off. */
    private var standIn: android.graphics.Paint? = null

    fun testStandIn(on: Boolean) {
        standIn = if (on) android.graphics.Paint() else null
        if (on) standIn!!.shader = android.graphics.LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF1A2238.toInt(), 0xFF0C0F1A.toInt(), android.graphics.Shader.TileMode.CLAMP)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (mode != GUIDE) live.aimPreview(null, null)
        if (w == 0) return
        if (standIn != null) c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), standIn!!)
        Marquee.moving = false
        var moving = step()
        val up = SystemClock.uptimeMillis()
        if (mode == SIGN_IN) {
            drawSignIn(c)
        } else {
            drawDip(c)
            if (mode == GUIDE) drawGuide(c, up)
            else if (mode == LIST) drawList(c)
            else if (mode == SETTINGS) settings.draw(c, Ui.clamp(appear.value), w, h)
            else overlay.draw(c, up)
            if (mode == WATCH) {
                if (live.catchup() == null && !nextCard.any()) nextCard.hide()        // another channel, live
                nextCard.draw(c, k, overlay.tall())
                trouble.on(live.playing(), live.catchup() == null)
                if (troubleClear()) trouble.draw(c, k)
            }
            drawSubtitle(c)
            if (buffering && status.isEmpty() && mode != SETTINGS) {
                // Over the video: the preview's middle in the guide, the right side beside the list, else the screen's.
                val cx = if (mode == GUIDE) (P_X + P_W / 2 + gShift()) * k else if (mode == LIST) ((if (LiveTheme.cinema()) C3_PANEL else PANEL_W) + 1920) / 2f * k else w / 2f
                val cy = if (mode == GUIDE) (P_Y + P_H / 2) * k else if (mode == WATCH && overlay.tall()) 380 * k else if (mode == LIST) h - 150 * k else h / 2f   // above the overlay; under the list's show card
                Ui.spinner(c, cx, cy, (if (mode == GUIDE) 22 else 30) * k, (up - spinAt) / 1000f * 1.3f, spinner)
                moving = true
                drawStillTrying(c, cx, cy + (if (mode == GUIDE) 60 else 76) * k, up)
            }
            drawStatus(c)
            if (drawDigits(c, up)) moving = true
            if (drawGoal(c, up)) moving = true
        }
        if (drawNotice(c)) moving = true
        if (moving || Marquee.moving) postInvalidateOnAnimation()     // a long title scrolling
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
        if (mode == GUIDE) { c.drawRect((P_X + gShift()) * k, P_Y * k, (P_X + P_W + gShift()) * k, (P_Y + P_H) * k, fill); return }
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill)
        // The channel, centred: in while the picture is coming, out with the black.
        val ch = live.playing()
        if (mode != WATCH || ch == null) return
        val `in` = if (Spring.still) 1f else Math.min(1f, (android.os.SystemClock.uptimeMillis() - tuningAt) / 380f)
        val a = Math.min(cover * 1.4f, 1f) * pageEase(`in`)
        identName.typeface = Ui.semibold
        identName.textSize = 44 * k
        identName.color = Ui.alpha(0xFFFFFFFF.toInt(), a)
        identNum.typeface = Ui.medium
        identNum.textSize = 26 * k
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

    private fun drawSignIn(c: Canvas) {
        LiveTheme.background(c, w, h, 1f)
        val x = 160 * k
        Symbols.draw(context, c, "live_tv", x + 60 * k, 360 * k, 120 * k, 0xEBFFFFFF.toInt())
        c.drawText(Ui.tr("TV ao vivo", "Live TV"), x, 500 * k, bigTitle)
        c.drawText(Ui.tr("Entre com os dados do seu provedor de IPTV:", "Sign in with your IPTV provider's details:"), x, 556 * k, small)
        c.drawText(Ui.tr("Xtream Codes, um link M3U ou um portal MAG.", "Xtream Codes, an M3U link or a MAG portal."), x, 592 * k, small)
        c.drawText(Ui.tr("Eles ficam só nesta TV.", "They stay on this TV only."), x, 628 * k, small)
        val names = fieldNames()
        val fields = names.size
        val rows = fields + 2
        val labels = arrayOfNulls<String>(fields + 1)
        val values = arrayOfNulls<String>(fields + 1)
        labels[0] = Ui.tr("Tipo de lista", "Playlist type")
        values[0] = kindName(signKind)
        val typed = arrayOf(server, user, pass)
        for (i in 0 until fields) {
            labels[i + 1] = names[i]
            val secret = signKind == Xtream.XTREAM && i == 2
            values[i + 1] = if (typed[i].isEmpty()) (if (optional(i)) Ui.tr("Opcional", "Optional") else "—") else if (secret) "••••••••" else typed[i]
        }
        val left = 1000 * k
        val right = 1824 * k
        val top = 300 * k
        val step = 82 * k
        val rowH = 72 * k
        // Every row on faint glass (Glassio's rows), the button a little brighter, then the focus gliding over them.
        fill.shader = null
        for (i in 0 until rows) {
            r.set(left, top + i * step, right, top + i * step + rowH)
            fill.color = if (i == rows - 1) 0x24FFFFFF else 0x0FFFFFFF
            c.drawRoundRect(r, 18 * k, 18 * k, fill)
        }
        val fy = top + sField.value * step
        focusRect.set(left, fy, right, fy + rowH)
        grow(focusRect, GROW / 2)
        glow.color = LiveTheme.tile      // the focus in the theme's color, its text in the style's ink
        c.drawRoundRect(focusRect, 18 * k, 18 * k, glow)
        labelOn.color = LiveTheme.ink
        numberOn.color = Ui.alpha(LiveTheme.ink, 0.8f)
        for (pass in 0 until 2) {
            c.save()
            if (pass == 1) c.clipRect(focusRect)
            else c.clipOutRect(focusRect)      // under the focus only the bold text (no double text)
            for (i in 0 until rows) {
                val y = top + i * step
                r.set(left, y, right, y + rowH)
                val p = if (pass == 1) labelOn else label
                val base = r.centerY() + Ui.halfCap(p)
                if (i == rows - 1) {
                    val s = Ui.tr("Entrar", "Sign in")
                    c.drawText(s, r.centerX() - p.measureText(s) / 2, base, p)
                    continue
                }
                c.drawText(labels[i]!!, r.left + 30 * k, base, p)
                val v = if (pass == 1) numberOn else number
                val value = ellipsize(values[i], v, 480 * k)
                c.drawText(value, r.right - 30 * k - v.measureText(value), base, v)
            }
            c.restore()
        }
        drawStatusAt(c, left + 30 * k, top + rows * step + 46 * k)
    }

    /** The fields for the sign-in's kind of playlist. */
    private fun fieldNames(): Array<String> {
        if (signKind == Xtream.M3U) return arrayOf(Ui.tr("Link da lista", "Playlist link"), Ui.tr("Link do guia", "Guide link"))
        if (signKind == Xtream.MAG) return arrayOf(Ui.tr("Endereço do portal", "Portal address"), Ui.tr("Endereço MAC", "MAC address"))
        return arrayOf(Ui.tr("Servidor", "Server"), Ui.tr("Usuário", "Username"), Ui.tr("Senha", "Password"))
    }

    /** M3U's guide link may stay empty (the list's own, or none). */
    private fun optional(field: Int): Boolean {
        return signKind == Xtream.M3U && field == 1
    }

    /** The kinds of playlist to pick from, each saying what it asks for. */
    private fun chooseKind() {
        val kinds = arrayOf(Xtream.XTREAM, Xtream.M3U, Xtream.MAG)
        val labels = arrayOfNulls<String>(kinds.size)
        for (i in 0 until kinds.size) labels[i] = kindName(kinds[i])
        val details = arrayOf<String?>(Ui.tr("Servidor, usuário e senha", "Server, username and password"),
            Ui.tr("Um link .m3u ou .m3u8", "An .m3u or .m3u8 link"),
            Ui.tr("O portal e o MAC registrado", "The portal and the MAC it knows"))
        LiveChooser.showWords(context, Ui.tr("Tipo de lista", "Playlist type"), labels, details,
            java.util.Arrays.asList(*kinds).indexOf(signKind), false, LiveChooser.Picked { i ->
                if (kinds[i] == signKind) return@Picked
                signKind = kinds[i]
                server = ""
                user = ""
                pass = ""
                if (signKind == Xtream.MAG) user = "00:1A:79:"      // MAG boxes' own prefix, to finish typing
                status = ""
                field = 1
                sField.target = field.toFloat()
                invalidate()
            })
    }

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
        c.drawRoundRect(r, LiveTheme.panelRound(28 * k), LiveTheme.panelRound(28 * k), fill)
        box.set(r.left + 24 * k, r.top + 26 * k, r.left + 24 * k + 176 * k, r.bottom - 26 * k)
        if (digitsChannel != null) drawLogo(c, digitsChannel!!, box, 1f)
        val x = if (digitsChannel != null) box.right + 28 * k else r.left + 34 * k
        c.drawText(digits, x, r.top + 84 * k, typed)
        val name = if (digitsChannel != null) digitsChannel!!.name else Ui.tr("Nenhum canal", "No channel")
        c.drawText(ellipsize(name, small, r.right - 30 * k - x), x, r.top + 122 * k, small)
        val f = 1 - Ui.clamp((up - digitsAt) / DIGITS_MS.toFloat())
        fill.color = 0x33FFFFFF
        c.drawRect(r.left + 28 * k, r.bottom - 6 * k, r.right - 28 * k, r.bottom - 3 * k, fill)
        fill.color = WHITE
        c.drawRect(r.left + 28 * k, r.bottom - 6 * k, r.left + 28 * k + (bw - 56 * k) * f, r.bottom - 3 * k, fill)
        return true
    }

    /**
     * The channel list over the video, TiviMate's way: the category's channels in a panel at the left (logo, name,
     * what's on now and how far it is), the focused channel's schedule beside it and its show's details in a card at
     * the right, over the video. ← brings the categories in from the left (the channels move over, the schedule
     * goes). The focus is a red tile; the rows and the panels move on springs.
     */
    private fun drawList(c: Canvas) {
        if (lineup == null) return
        if (lName == null) makeListPaints()
        if (LiveTheme.cinema()) {
            drawListGlassio3(c)
            return
        }
        val a = Ui.clamp(appear.value)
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
        var count = if (list === recordings.channels)
            list.size.toString() + " " + (if (list.size == 1) Ui.tr("gravação", "recording") else Ui.tr("gravações", "recordings"))
        else list.size.toString() + Ui.tr(" canais", " channels")
        if (searchingShows && list === search.channels) count = Ui.tr("buscando…", "searching…")
        val countW = lSmall.measureText(count)
        c.drawText(ellipsize(heading, lHead, (CH_W - 90) * k - countW), cx + 32 * k, C_TOP / 2 * k + Ui.halfCap(lHead), lHead)
        c.drawText(count, cx + (CH_W - 28) * k - countW, C_TOP / 2 * k + Ui.halfCap(lSmall), lSmall)
        c.save()
        c.clipRect(cx, C_TOP * k, cx + CH_W * k, h.toFloat())
        drawChannels(c, list, cx, col)
        c.restore()
        if (list.isEmpty() && cat >= 0 && cat < lineup!!.categories.size) {
            val empty = if (lineup!!.categories[cat] === recordings)
                Ui.tr("Segure OK num programa do guia para gravar.", "Hold OK on a show in the guide to record it.")
            else if (lineup!!.categories[cat] === history) Ui.tr("Os canais que você assistir aparecem aqui.", "Channels you watch show up here.")
            else if (lineup!!.categories[cat] !== search) Ui.tr("Nenhum canal aqui.", "No channels here.")
            else if (query.jtrim().isEmpty()) Ui.tr("Aperte OK e digite o nome ou o número de um canal.", "Press OK and type a channel's name or number.")
            else Ui.tr("Nenhum canal com esse nome.", "No channels match.")
            c.drawText(ellipsize(empty, lSmall, (CH_W - 64) * k), cx + 32 * k, (C_TOP + 60) * k, lSmall)
        }
        // The focused channel's schedule and its show (with the channels in front).
        if (col > 0.01f && ch < list.size && list !== recordings.channels) {
            val layer = if (col < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * col)) else c.save()
            drawSchedule(c, list[ch], cx + CH_W * k)
            c.restoreToCount(layer)
        }
        c.restoreToCount(save)
        if (list === recordings.channels) {     // the list follows while one is recording
            refreshRecordings()
            postInvalidateDelayed(2000)
        } else {
            postInvalidateDelayed(30_000 - System.currentTimeMillis() % 30_000)   // the progress bars move on
        }
    }

    private var c3Group: Paint? = null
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
    private var c3Shade: Shader? = null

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
            c3Pill = Ui.text(Ui.semibold, 16.5f * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            c3Playing = Ui.text(Ui.medium, 19.5f * k, LiveTheme.pg(0xFFE8E8EC.toInt()))
            c3Title = Ui.text(Ui.displaySemibold, 45 * k, LiveTheme.pg(WHITE))
            c3Hint = Ui.text(Ui.regular, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
        }
        val a = Ui.clamp(appear.value)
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
        textAndTag(c, nameOfCategory(heading), tagOfCategory(heading), cx + 30 * k, 74 * k, c3Head, (C3_PANEL - C3_CATS - 72) * k)
        c.save()
        c.clipRect(cx, (C3_CH_TOP - 6) * k, C3_PANEL * k, h.toFloat())
        drawChannelsGlassio3(c, list, cx)
        c.restore()
        if (list.isEmpty() && cat >= 0 && cat < lineup!!.categories.size) {
            val empty = if (lineup!!.categories[cat] === recordings)
                Ui.tr("Segure OK num programa do guia para gravar.", "Hold OK on a show in the guide to record it.")
            else if (lineup!!.categories[cat] === history) Ui.tr("Os canais que você assistir aparecem aqui.", "Channels you watch show up here.")
            else if (lineup!!.categories[cat] !== search) Ui.tr("Nenhum canal aqui.", "No channels here.")
            else if (query.jtrim().isEmpty()) Ui.tr("Aperte OK e digite o nome ou o número de um canal.", "Press OK and type a channel's name or number.")
            else Ui.tr("Nenhum canal com esse nome.", "No channels match.")
            c.drawText(ellipsize(empty, c3Sub, (C3_PANEL - C3_CATS - 72) * k), cx + 30 * k, (C3_CH_TOP + 30) * k, c3Sub)
        }
        if (column == 2 && ch < list.size) drawSchedule(c, list[ch], C3_PANEL * k)       // Right: the channel's schedule
        else drawPlayingGlassio3(c, list)
        c.restoreToCount(save)
        if (list === recordings.channels) {     // the list follows while one is recording
            refreshRecordings()
            postInvalidateDelayed(2000)
        } else {
            postInvalidateDelayed(30_000 - System.currentTimeMillis() % 30_000)   // the progress bars move on
        }
    }

    private fun drawCategoriesGlassio3(c: Canvas) {
        c.drawText(Ui.tr("Categorias", "Categories"), 42 * k, 61 * k, c3GroupHead)
        val n = lineup!!.categories.size
        val top = lCatTop.value
        val first = Math.max(0, Math.floor(top.toDouble()).toInt())
        val last = Math.min(n, first + catRows() + 2)
        catRow(0f, lCat.value, top, focusRect)
        fill.color = if (column == 0) LiveTheme.tile else LiveTheme.pg(0x33FFFFFF)
        val rr = 15 * k * LiveTheme.rounding()
        if (focusRect.bottom > 70 * k) c.drawRoundRect(focusRect, rr, rr, fill)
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
            textAndTag(c, nameOfCategory(cg.name), tagOfCategory(cg.name), tx, r.centerY() + Ui.halfCap(p), p, r.right - 12 * k - tx)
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
            chRow(cx, lCh.value, top, focusRect)
            fill.color = if (column == 1) LiveTheme.tile else if (column == 2) LiveTheme.pg(0x26FFFFFF) else LiveTheme.cellLater
            c.drawRoundRect(focusRect, rr, rr, fill)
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
                c.drawText(ellipsize(num, c3Num, 72 * k), r.left + 21 * k, r.centerY() + Ui.halfCap(c3Num), c3Num)
            } else {
                markBox.set(r.left + 15 * k, r.centerY() - 32 * k, r.left + 105 * k, r.centerY() + 32 * k)
                drawLogoBare(c, channel, markBox, 1f, on, false)      // its resolution badge goes after the country
                x = markBox.right + 15 * k
            }
            // At the right: how far the show is, then what's special about the channel.
            val second: String?
            var f = -1f
            if (list === search.channels && found[channel.id] != null) {
                second = found[channel.id]
            } else if (list === recordings.channels) {
                second = recNote[channel.id]
            } else {
                val p = onNow(channel, now)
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
                drawPlayMark(c, mx - 10 * k, my, 10 * k, ink)
                mx -= 32 * k
            }
            if (Xtream.isFavorite(lineup, channel.id)) {
                drawHeart(c, mx - 10 * k, my, 18 * k, accent(on))
                mx -= 32 * k
            }
            if (channel.archive > 0 && channel.id > 0) {
                drawReplay(c, mx - 10 * k, my, 10 * k, sub)
                mx -= 32 * k
            }
            val two = second != null && !second.isEmpty()
            val nameY = if (two) r.centerY() - 5 * k else r.centerY() + Ui.halfCap(c3Name)
            var nameX = x
            if (mark == LiveOptions.MARK_BOTH && !num.isEmpty()) {     // on the name's line
                c.drawText(num, x, nameY, c3Num)
                nameX += c3Num.measureText(num) + 12 * k
            }
            textTagBadge(c, nameOf(channel), tagOf(channel), badgeOf(channel), nameX, nameY, c3Name, mx - nameX)
            if (two && i == ch) listMarquee.draw(c, second!!, x, r.centerY() + 24 * k, mx - x, c3Sub, k)
            else if (two) c.drawText(ellipsize(second, c3Sub, mx - x), x, r.centerY() + 24 * k, c3Sub)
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
        if (column == 1 && ch < list.size && list !== recordings.channels && list !== search.channels) {
            val focused = list[ch]
            val hold = Ui.tr("  ·  Segure OK para o menu", "  ·  Hold OK for its menu")
            val hint: String
            if (playing != null && focused.id == playing.id) {
                hint = Ui.tr("OK volta para ele", "OK goes back to it") + hold
            } else {
                val p = onNow(focused, System.currentTimeMillis())
                val where = numberAndName(focused, " ")
                hint = if (p == null || p.title.isEmpty()) Ui.tr("OK muda para ", "OK switches to ") + where + hold
                else Ui.tr("OK muda para ", "OK switches to ") + p.title + Ui.tr(" em ", " on ") + where + hold
            }
            c.drawText(ellipsize(hint, c3Hint, room), x, y, c3Hint)
            y -= 48 * k
        }
        if (playing == null) return
        val show = playingShow()
        val title = if (show == null || show.title.isEmpty()) nameWithCountry(playing) else show.title
        c.drawText(ellipsize(title, c3Title, room), x, y, c3Title)
        y -= 66 * k
        val pill = Ui.tr("TOCANDO", "PLAYING")
        val pw = c3Pill.measureText(pill) + 21 * k
        val ph = 30 * k
        r.set(x, y - ph + 7 * k, x + pw, y + 7 * k)
        fill.color = LIVE_RED
        c.drawRoundRect(r, 7.5f * k, 7.5f * k, fill)
        c.drawText(pill, x + 10.5f * k, r.centerY() + Ui.halfCap(c3Pill), c3Pill)
        val where = (if (playing.num > 0) playing.num.toString() + " " else "") + nameOf(playing)
        textAndTag(c, where, tagOf(playing), r.right + 15 * k, r.centerY() + Ui.halfCap(c3Playing), c3Playing, room - pw - 15 * k)
    }

    private var ringPaint: Paint? = null
    private var listShade: Shader? = null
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
                if (rimPaint == null) {
                    rimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    rimPaint!!.style = Paint.Style.STROKE
                }
                rimPaint!!.strokeWidth = 1.5f * k
                rimPaint!!.color = if (LiveTheme.rim != 0) LiveTheme.rim else 0x2EFFFFFF
                c.drawRoundRect(r, rr, rr, rimPaint!!)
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

    /**
     * The focus on a row or a tile: filled with the focus color, or (Netflix's, Max's, Plex's: LiveTheme.ringFocus) a
     * lit tile with a ring of it. `a` fades it.
     */
    fun drawFocus(c: Canvas, at: RectF, radius: Float, a: Float) {
        fill.shader = null
        if (!LiveTheme.ringFocus()) {
            fill.color = Ui.alpha(LiveTheme.tile, a)
            c.drawRoundRect(at, radius, radius, fill)
            return
        }
        fill.color = Ui.alpha(0x38FFFFFF, a)
        c.drawRoundRect(at, radius, radius, fill)
        if (ringPaint == null) {
            ringPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            ringPaint!!.style = Paint.Style.STROKE
        }
        val wdt = 3.5f * k
        ringPaint!!.strokeWidth = wdt
        ringPaint!!.color = Ui.alpha(LiveTheme.tile, a)
        ringR.set(at)
        ringR.inset(wdt / 2, wdt / 2)
        c.drawRoundRect(ringR, radius, radius, ringPaint!!)
    }

    private val ringR = RectF()

    /** The list's paints (made once per size). */
    /** History's number of channels changed in the settings. */
    fun historyChanged() {
        refreshHistory()
        invalidate()
    }

    /** A new theme: the paints with its color made again (on the next frame). */
    fun themeChanged() {
        c3Group = null
        c3Shade = null
        liftPaint = null
        lName = null
        listShade = null
        gTitle = null
        invalidate()
    }

    private fun makeListPaints() {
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
        catRow(gx, lCat.value, top, focusRect)
        if (column == 0) {
            drawFocus(c, focusRect, 14 * k * LiveTheme.round, 1f)
        } else {
            fill.color = LiveTheme.surface
            c.drawRoundRect(focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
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
            textAndTag(c, nameOfCategory(cg.name), tagOfCategory(cg.name), tx, base, lGroup, r.right - 24 * k - tx - 20 * k - lNum.measureText(size))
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
            chRow(cx, lCh.value, top, focusRect)
            if (column == 2) {
                fill.shader = null
                fill.color = Ui.alpha(LiveTheme.pg(0x33FFFFFF), col)
                c.drawRoundRect(focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
            } else {
                drawFocus(c, focusRect, 14 * k * LiveTheme.round, col)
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
            dst.set(r.left + 20 * k, r.centerY() - half * k, r.left + (20 + half * 104 / 34) * k, r.centerY() + half * k)
            drawLogoBare(c, channel, dst, 1f, onTile > 0.5f && LiveTheme.lightFocus(), false)     // its badge: after the country
            val x = r.left + (42 + half * 104 / 34) * k
            val right = r.right - 22 * k
            // The marks at the top right: playing, catch-up, favorite.
            var mx = right - 14 * k
            val my = r.top + 36 * rs * k
            if (playing != null && playing.id == channel.id) {
                drawPlayMark(c, mx, my, 13 * k, LiveTheme.onTile(LiveTheme.text, onTile))
                mx -= 40 * k
            }
            if (channel.archive > 0 && channel.id > 0) {
                drawReplay(c, mx, my, 13 * k, LiveTheme.pg(0xCCFFFFFF.toInt()))
                mx -= 40 * k
            }
            if (Xtream.isFavorite(lineup, channel.id)) {
                drawHeart(c, mx, my, 22 * k, LIVE_RED)
                mx -= 40 * k
            }
            // Second line: what's on now (or what search found, or the recording's show).
            val second: String?
            var f = -1f
            if (list === search.channels && found[channel.id] != null) {
                second = found[channel.id]
            } else if (list === recordings.channels) {
                second = recNote[channel.id]
            } else {
                val p = onNow(channel, now)
                second = if (p == null) "" else p.title
                if (p != null) f = Ui.clamp((now - p.start) / (p.end - p.start).toFloat())
            }
            val two = second != null && !second.isEmpty()
            val num = if (channel.num > 0) channel.num.toString() + "  " else ""
            val nameY = if (two) r.top + 46 * rs * k else r.centerY() + Ui.halfCap(lName!!)     // alone: in the middle
            c.drawText(num, x, nameY, lNum)
            val nx = x + lNum.measureText(num)
            textTagBadge(c, nameOf(channel), tagOf(channel), badgeOf(channel), nx, nameY, lName!!, mx + 14 * k - nx - 10 * k)
            if (two && i == ch) listMarquee.draw(c, second!!, x, r.top + 86 * rs * k, right - x, lShow, k)
            else if (two) c.drawText(ellipsize(second, lShow, right - x), x, r.top + 86 * rs * k, lShow)
            if (f >= 0) {
                val by = r.top + 104 * rs * k
                fill.color = LiveTheme.pg(0x33FFFFFF)
                c.drawRect(x, by, right, by + 4 * k, fill)
                fill.color = if (LiveTheme.cinema()) LIVE_RED else LiveTheme.pg(0xB3FFFFFF.toInt())
                c.drawRect(x, by, x + (right - x) * f, by + 4 * k, fill)
            }
        }
    }

    /** The title of what's on now on `channel` ("" unknown). */
    fun nowTitle(channel: Xtream.Channel?): String {
        val p = if (channel == null) null else onNow(channel, System.currentTimeMillis())
        return if (p == null) "" else p.title
    }

    /** The program on now on `channel` from what's loaded (asks for its guide when it isn't), or null. */
    private fun onNow(channel: Xtream.Channel, now: Long): Xtream.Program? {
        if (channel.id <= 0) return null
        val list = programs(channel) ?: return null
        val at = programAt(list, now)
        return if (at >= 0) list[at] else null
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
        drawLogoBare(c, channel, box, 1f, false, false)
        val tx = box.right + 22 * k
        textTagBadge(c, nameOf(channel), tagOf(channel), badgeOf(channel), tx, 56 * k, lHead, x0 + sw - 24 * k - tx)
        val where = if (channel.category == null) "" else nameOfCategory(categoryName(channel.category!!))
        c.drawText(ellipsize(where, lSmall, x0 + sw - 24 * k - tx), tx, 92 * k, lSmall)
        if (channel.id <= 0) return
        val now = System.currentTimeMillis()
        val list = programs(channel)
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
                else if (day == today - 1) Ui.tr("Ontem", "Yesterday") else dayFormat.format(java.util.Date(p.start))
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
                drawReplay(c, end - 12 * k, y - 10 * k, 12 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
                end -= 40 * k
            }
            c.drawText(Ui.time(p.start), x0 + 28 * k, y, tp)
            c.drawText(ellipsize(p.title, np, end - (x0 + 28 * k + timeW)), x0 + 28 * k + timeW, y, np)
            y += step
            i++
        }
        if (shown != null && !LiveTheme.cinema()) drawShowCard(c, shown, x0 + sw + 30 * k, now)
    }

    /** The category's name for an id (the provider's), or "". */
    private fun categoryName(id: String): String? {
        for (cg in allCategories) if (id == cg.id) return cg.name
        return ""
    }

    // MARK: - Country tags

    /** Each category's country (from its name: "US | Entertainment"), for the channels whose names don't say. */
    private var categoryCountry: MutableMap<String, String> = java.util.HashMap()
    private val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** `ch`'s country tag: "" with the tags off (Live TV's settings) or none known. */
    fun tagOf(ch: Xtream.Channel?): String {
        return if (ch == null || !LiveCountry.on(context)) "" else LiveCountry.of(ch, categoryCountry)
    }

    /** `text` with a country tag at its end (a menu's line), or as it is with none. */
    private fun withTag(text: String, tag: String): CharSequence {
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
    private fun tagOfCategory(name: String?): String {
        return if (name == null || !LiveCountry.on(context)) "" else LiveCountry.splitCached(name, true).code
    }

    private fun nameOfCategory(name: String?): String {
        if (name == null) return ""
        if (!LiveCountry.on(context)) return name
        val n = LiveCountry.splitCached(name, true).name
        return if (n.isEmpty()) name else n
    }

    /** `text` at `x`, then its tag; both within `room` (the text cut short, never the tag). Returns where they end. */
    private fun textAndTag(c: Canvas, text: String?, tag: String, x: Float, base: Float, p: Paint, room: Float): Float {
        LiveCountry.label(p, tagPaint)
        val tagW = LiveCountry.tagWidth(tag, p, tagPaint, k)
        val t = ellipsize(text, p, Math.max(1f, room - tagW))
        c.drawText(t, x, base, p)
        val end = x + p.measureText(t)
        if (tag.isEmpty()) return end
        return LiveCountry.drawTag(c, tag, end + 12 * k, base, p, tagPaint, k)
    }

    /**
     * As textAndTag, then the channel's resolution badge after the tag ("" none): the name cut short first, never the
     * tag or the badge. Returns where they end.
     */
    private fun textTagBadge(c: Canvas, text: String?, tag: String, badge: String?, x: Float, base: Float, p: Paint, room: Float): Float {
        val bw = LiveBadge.width(badge, p, k)
        val end = textAndTag(c, text, tag, x, base, p, room - bw)
        return if (badge!!.isEmpty()) end else LiveBadge.drawInline(c, badge, end + 12 * k, base, p, k)
    }

    /** How wide textAndTag draws (its text cut to `room` as it would be). */
    private fun textAndTagWidth(text: String?, tag: String, p: Paint, room: Float): Float {
        LiveCountry.label(p, tagPaint)
        val tagW = LiveCountry.tagWidth(tag, p, tagPaint, k)
        return p.measureText(ellipsize(text, p, Math.max(1f, room - tagW))) + tagW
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
        val ep = LiveEpisode.of(context, p, true, Runnable { postInvalidate() })
        val epH = if (ep == null) 0f else 50 * k
        @Suppress("SENSELESS_COMPARISON")
        var about = if (p.about == null) "" else if (ep == null) p.about else LiveEpisode.aboutWithout(p.about, p.sub)
        about = LiveNames.about(context, p.title, about)!!
        if (about != cardAboutText || (cardAbout == null && !about.isEmpty()) || cardAbout != null && cardAbout!!.width != Math.round(inner)) {
            cardAboutText = about
            cardAbout = if (about.isEmpty()) null else StaticLayout.Builder.obtain(about, 0, about.length, lCardAbout, Math.round(inner))
                .setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0f, 1.05f).build()
        }
        val art = artOf(p)
        val artH = if (art == null) 0f else Math.min(cw * 9 / 16, 300 * k)
        var top = 48 * k
        val hgt = artH + pad + cardTitle!!.height + 64 * k + epH + (if (cardAbout == null) 0f else cardAbout!!.height + 16 * k) + pad
        r.set(x, top, x + cw, top + hgt)
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xEB000000.toInt()
        c.drawRoundRect(r, 18 * k * LiveTheme.round, 18 * k * LiveTheme.round, fill)
        if (art != null) {      // the show's picture across the card's top, fading into it
            artRect.set(x, top, x + cw, top + artH)
            drawCropped(c, art, artRect, 18 * k)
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
            else if (d == 1) Ui.tr("Amanhã", "Tomorrow") else dayFormat.format(java.util.Date(p.start))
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

    // MARK: - The shows' pictures

    private val artRect = RectF()
    private val artMatrix = android.graphics.Matrix()
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val cardFade = Paint()
    private var artBitmap: Bitmap? = null
    private var artShader: BitmapShader? = null
    private var artFadeLeft: Shader? = null
    private var artFadeDown: Shader? = null
    private var artFadeTop: Shader? = null
    private var cardFadeShader: Shader? = null
    private var cardFadeFrom = -1f
    private var cardFadeTo = -1f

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

    /** The card's fade from its picture into it (made again only when the card moves). */
    private fun cardFadeShader(from: Float, to: Float): Shader {
        if (cardFadeShader == null || from != cardFadeFrom || to != cardFadeTo) {
            cardFadeFrom = from
            cardFadeTo = to
            cardFadeShader = LinearGradient(0f, from, 0f, to, LiveTheme.card and 0x00FFFFFF, LiveTheme.card, Shader.TileMode.CLAMP)
        }
        return cardFadeShader!!
    }

    /** A small ▶: the channel playing. */
    private fun drawPlayMark(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        heart.reset()
        heart.moveTo(cx - s * 0.7f, cy - s)
        heart.lineTo(cx + s, cy)
        heart.lineTo(cx - s * 0.7f, cy + s)
        heart.close()
        fill.color = color
        c.drawPath(heart, fill)
    }

    /** A row of the guide's categories panel, whose column starts at `x`. Its own: Glassio 3's list has other columns. */
    private fun groupRow(x: Float, row: Float, top: Float, out: RectF) {
        val y = (GR_TOP + (row - top) * GR_STEP) * k
        out.set(x, y, x + (GR_W - 24) * k, y + (GR_STEP - 8) * k)
    }

    private fun groupRows(): Int {
        return ((1080 - GR_TOP) / GR_STEP).toInt()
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
    private fun aimList(snap: Boolean) {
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

    /** The logo alone, no resolution badge on it: where the badge goes beside the name and country instead. */
    fun drawLogoBare(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float, onLight: Boolean, left: Boolean) {
        drawLogoOnly(c, channel, box, alpha, onLight, left)
    }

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

    private fun drawLogoOnly(c: Canvas, channel: Xtream.Channel, box: RectF, alpha: Float, onLight: Boolean, left: Boolean) {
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
            return
        }
        val letters = initials(channel.name)
        pillText.alpha = Math.round(0xB3 * alpha)
        c.drawText(letters, box.centerX() - pillText.measureText(letters) / 2, box.centerY() + Ui.halfCap(pillText), pillText)
        pillText.alpha = 255
    }

    private val logoRect = RectF()
    private val markRect = RectF()
    private val tileBox = RectF()

    private val statusEdge = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun drawStatus(c: Canvas) {
        if (status.isEmpty()) return
        val beside = mode == LIST
        val cx = if (beside) ((if (LiveTheme.cinema()) C3_PANEL else PANEL_W) + 1920) / 2f * k else w / 2f
        val s = ellipsize(status, label, 900 * k)
        val tw = label.measureText(s)
        // Watching with the player up: above it, clear of the title. The design's card and edge.
        val cy = if (mode == WATCH && overlay.tall()) 380 * k else h / 2f
        r.set(cx - tw / 2 - 34 * k, cy - 38 * k, cx + tw / 2 + 34 * k, cy + 38 * k)
        fill.shader = null
        fill.color = LiveTheme.sheet()
        val rr = LiveTheme.panelRound(26 * k)
        c.drawRoundRect(r, rr, rr, fill)
        if (LiveTheme.sheetRim() != 0) {
            statusEdge.style = Paint.Style.STROKE
            statusEdge.strokeWidth = 1.5f * k
            statusEdge.color = LiveTheme.sheetRim()
            c.drawRoundRect(r, rr, rr, statusEdge)
        }
        c.drawText(s, cx - tw / 2, r.centerY() + Ui.halfCap(label), label)
    }

    private fun drawStatusAt(c: Canvas, x: Float, y: Float) {
        if (status.isEmpty()) return
        c.drawText(ellipsize(status, warn, 790 * k), x, y, warn)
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
                    if (mode == GUIDE && live.playing() != null) closeGuide() else if (mode == WATCH) live.finish()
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
            if (mode == WATCH && overlay.visible()) {    // the overlay goes first
                overlay.back()
                return true
            }
            // A past program, or live TV behind: Back goes to its channel live.
            if (mode == WATCH && (live.catchup() != null || live.shifted()) && !live.asLive()) {
                live.backToLive()
                return true
            }
            if (mode == GUIDE && gGroups) {      // the guide's groups: back to the guide (nothing playing: twice, out)
                if (live.playing() != null) closeGuideGroups() else exitPress()
                invalidate()
                return true
            }
            // In the guide's past: Back comes to now first.
            if (mode == GUIDE && gCol == 1 && inPast()) {
                gTime = System.currentTimeMillis()
                guideMoved()
                invalidate()
                return true
            }
            if (mode == SETTINGS) {
                settings.back()
                return true
            }
            if (mode == LIST && lineup != null) {
                listBack()
                return true
            }
            if (mode == GUIDE && live.playing() != null) {      // the guide: back to the channel, full screen
                closeGuide()
                return true
            }
            if (mode == GUIDE && lineup != null) {      // nothing playing yet: the groups beside the guide (TiviMate's)
                openGuideGroups()
                return true
            }
            if (mode == WATCH && live.playing() != null && lineup != null) {
                openGuide(playCat)
                return true
            }
            live.finish()      // signing in, or nothing to watch: out of Live TV
            return true
        }
        val ours = isOurs(code)
        if (!ours) return false
        if (mode == WATCH && !overlay.tall() && digits.isEmpty() && nextCard.key(e)) return true
        if (mode == WATCH && digits.isEmpty() && trouble.key(e, troubleClear())) return true
        // A goal card offering the match: OK goes there.
        if (ok(code) && (offering() || goalPressed)) {
            if (down && e.repeatCount == 0) {
                goalPressed = true
                val act = goalAct
                goalAct = null
                goalOffer = null
                goalAt = 0
                act!!.run()
            } else if (!down) {
                goalPressed = false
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
        if (mode == GUIDE && gGroups && digits.isEmpty()) {
            if (gRail && gRailIdx == 0 && ok(code) && LivePlaylists.all(context).size > 1) {     // Home: held, the playlists
                if (down && e.repeatCount == 0) {
                    railDown = true
                    railHeld = false
                } else if (down && railDown && !railHeld) {
                    railHeld = true
                    live.quickSwitch()
                } else if (!down && railDown) {
                    railDown = false
                    if (!railHeld && !e.isCanceled) guideGroupsKey(code)
                }
                return true
            }
            if (down) guideGroupsKey(code)
            return true
        }
        if (mode == GUIDE && code == KeyEvent.KEYCODE_DPAD_LEFT && digits.isEmpty()) return guideLeft(e, down)
        if (mode == GUIDE && ok(code) && digits.isEmpty()) return guideOk(e, down)
        if (mode == GUIDE && (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || code == KeyEvent.KEYCODE_MEDIA_REWIND)
            && digits.isEmpty()) {
            return guideSkip(e, down)
        }
        if (mode == LIST && ok(code) && digits.isEmpty() && column == 1 && cat >= 0 && cat < lineup!!.categories.size
            && lineup!!.categories[cat] === recordings) {
            return recordingOk(e, down)
        }
        if (mode == LIST && ok(code) && digits.isEmpty() && column == 1 && cat >= 0 && cat < lineup!!.categories.size
            && lineup!!.categories[cat] !== search) {
            return channelOk(e, down)
        }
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
            if (mode != SIGN_IN) openSearch()
            return true
        }
        if (code == KeyEvent.KEYCODE_VOICE_ASSIST && mode != SIGN_IN && lineup != null) {     // a remote's voice key: say it
            live.voiceSearch(java.util.function.Consumer { said ->
                @Suppress("SENSELESS_COMPARISON")
                if (said == null || said.jtrim().isEmpty() || voiceWatch(said)) return@Consumer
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
            SIGN_IN -> signInKey(code)
            LIST -> listKey(code)
            GUIDE -> guideKey(code)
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

    /** The menu (long OK or Menu while watching): where to go. */
    private fun showMenu() {
        val sleep = Ui.tr("Timer para dormir", "Sleep timer") + (if (sleepAt > 0) "  ·  " + Ui.time(sleepAt) else "")
        val items = arrayOf<String?>(Ui.tr("Início", "Home"), Ui.tr("Ver no início", "Watch on Home"), Ui.tr("Buscar", "Search"), Ui.tr("Lista de canais", "Channels list"), Ui.tr("Histórico", "History"),
            Ui.tr("Perfis", "Profiles"),
            Ui.tr("Gravações", "Recordings"), Ui.tr("Guia de TV", "TV guide"), Ui.tr("Multivisão", "Multiview"),
            sleep, Ui.tr("Ajustes", "Settings"), Ui.tr("Sair da TV ao vivo", "Exit Live TV"))
        overlay.hide()
        // The channel on, and its show, at the top.
        val on = live.playing()
        val progs = if (on == null) null else programs(on)
        val at = if (progs == null) -1 else programAt(progs, System.currentTimeMillis())
        LiveSheet.menu(context)
            .setTitle(if (on == null) Ui.tr("TV ao vivo", "Live TV") else numberAndName(on, "  "))
            .setMessage(if (at >= 0) progs!![at].title else "")
            .setIcons("home", "tv", "search", "list", "history", "profiles", "recordings", "guide", "multiview", "bedtime", "settings", "exit")
            .setItems(items, android.content.DialogInterface.OnClickListener { _, which ->
                when (which) {
                    0 -> openHome()
                    1 -> live.watchOnHome()     // the channel in a small window on the home screen
                    2 -> openSearch()
                    3 -> openList()
                    4 -> openHistory()
                    5 -> openProfiles()
                    6 -> openRecordings()
                    7 -> openGuide(playCat)
                    8 -> live.openMultiview()
                    9 -> sleepMenu()
                    10 -> openSettings()
                    else -> live.finish()
                }
                invalidate()
            })
            .show()
    }

    // MARK: - Sleep timer

    /** When the TV goes to sleep (wall clock), 0 when the timer is off. */
    private var sleepAt: Long = 0
    private var sleepCard: LiveSheet? = null
    private val sleepTick = Runnable { sleepTick() }

    /** When the sleep timer goes off (0: it's off); the player shows it. */
    fun sleepAt(): Long {
        return sleepAt
    }

    /** In so many minutes, or at the end of the show on now; or the timer off. */
    fun sleepMenu() {
        val now = System.currentTimeMillis()
        val playing = live.playing()
        val progs = if (playing == null) null else programs(playing)
        val at = if (progs == null) -1 else programAt(progs, now)
        val show = if (at >= 0) progs!![at] else null
        val labels: MutableList<String> = ArrayList()
        val times: MutableList<Long> = ArrayList()
        if (sleepAt > 0) {
            labels.add(Ui.tr("Desligar o timer", "Turn the timer off") + "  ·  " + Ui.time(sleepAt))
            times.add(0L)
        }
        for (m in intArrayOf(15, 30, 60, 90, 120)) {
            labels.add(if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60} h" else "${m / 60} h ${m % 60} min")
            times.add(now + m * 60_000L)
        }
        if (show != null && show.end > now + SLEEP_WARNING) {
            labels.add(Ui.tr("No fim deste programa", "At the end of this show") + "  ·  " + Ui.time(show.end))
            times.add(show.end)
        }
        val icons = arrayOfNulls<String>(labels.size)
        for (i in 0 until icons.size) icons[i] = if (times[i] == 0L) "close" else if (i == icons.size - 1 && show != null
            && times[i] == show.end) "schedule" else "timer"
        LiveSheet.menu(context)
            .setTitle(Ui.tr("Timer para dormir", "Sleep timer"))
            .setIcons(*icons)
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which -> setSleep(times[which]) })
            .show()
    }

    private fun setSleep(at: Long) {
        sleepAt = at
        removeCallbacks(sleepTick)
        if (sleepCard != null) {
            sleepCard!!.dismiss()
            sleepCard = null
        }
        if (at <= 0) {
            flash(Ui.tr("Timer desligado", "Sleep timer off"))
            return
        }
        // The card a minute before (straight away when that's sooner).
        postDelayed(sleepTick, Math.max(0L, at - SLEEP_WARNING - System.currentTimeMillis()))
        flash(Ui.tr("A TV dorme às ", "The TV sleeps at ") + Ui.time(at))
    }

    // MARK: - Up next

    @JvmField val nextCard = LiveNextCard(this)
    private var upNextCard: LiveSheet? = null
    private var upNextLeft = 0
    private var upNextPlay: Runnable? = null
    private var upNextTick: Runnable? = null

    /**
     * The card at the end of a past program or a recording: what's next, playing in UP_NEXT_S seconds (counting down),
     * or now; dismissed (Back, or the other button), `cancel` (the channel live).
     */
    fun upNext(title: String?, sub: String?, playLabel: String?, play: Runnable?, cancel: Runnable?) {
        dismissUpNext()
        upNextLeft = UP_NEXT_S
        upNextPlay = play
        val done = arrayOf<Runnable?>(null)
        upNextCard = LiveSheet.menu(context)
            .setTitle(Ui.tr("A seguir: ", "Up next: ") + title)
            .setMessage(upNextText(sub))
            .setIcons("play", "close")
            .setItems(arrayOf<String?>(playLabel, Ui.tr("Agora não", "Not now")), android.content.DialogInterface.OnClickListener { _, which ->
                val r = if (which == 0) upNextPlay else cancel
                dismissUpNext()
                r!!.run()
            })
            .setOnCancelListener(android.content.DialogInterface.OnCancelListener {     // Back: no
                dismissUpNext()
                cancel!!.run()
            })
            .create()
        upNextCard!!.show()
        upNextTick = Runnable {
            if (upNextCard == null) return@Runnable
            if (--upNextLeft <= 0) {
                val r = upNextPlay
                dismissUpNext()
                r!!.run()
                return@Runnable
            }
            upNextCard!!.setMessage(upNextText(sub))
            postDelayed(upNextTick, 1000)
        }
        postDelayed(upNextTick, 1000)
    }

    private fun upNextText(sub: String?): String {
        return sub + "  ·  " + Ui.tr("Começa em ", "Plays in ") + upNextLeft + " s"
    }

    private fun dismissUpNext() {
        if (upNextTick != null) removeCallbacks(upNextTick)
        upNextTick = null
        if (upNextCard != null) {
            upNextCard!!.setOnCancelListener(null)
            upNextCard!!.dismiss()
        }
        upNextCard = null
    }

    /** Live TV left the screen (Home, another app): the timer goes off quietly, its card with it. */
    fun cancelSleep() {
        dismissUpNext()        // an Up next card goes with the screen too
        nextCard.hide()
        if (sleepAt <= 0 && sleepCard == null) return
        sleepAt = 0
        removeCallbacks(sleepTick)
        if (sleepCard != null) {
            sleepCard!!.setOnCancelListener(null)
            sleepCard!!.dismiss()
            sleepCard = null
        }
    }

    /** The last minute: a card counting down (Keep watching, Sleep now); then the TV goes to sleep. */
    private fun sleepTick() {
        if (sleepAt <= 0) return
        val left = sleepAt - System.currentTimeMillis()
        if (left <= 0) {
            if (sleepCard != null) sleepCard!!.dismiss()
            sleepCard = null
            sleepAt = 0
            goToSleep()
            return
        }
        val text = Ui.tr("A TV vai dormir em ", "The TV goes to sleep in ") + ((left + 999) / 1000) + " s."
        if (sleepCard == null) {
            sleepCard = LiveSheet.menu(context)
                .setTitle(Ui.tr("Timer para dormir", "Sleep timer"))
                .setMessage(text)
                .setPositiveButton(Ui.tr("Continuar assistindo", "Keep watching"), android.content.DialogInterface.OnClickListener { _, _ ->
                    sleepCard = null
                    setSleep(0)
                })
                .setNegativeButton(Ui.tr("Dormir agora", "Sleep now"), android.content.DialogInterface.OnClickListener { _, _ ->
                    sleepCard = null
                    sleepAt = 0
                    removeCallbacks(sleepTick)
                    goToSleep()
                })
                .setOnCancelListener(android.content.DialogInterface.OnCancelListener {      // Back: as Keep watching
                    sleepCard = null
                    setSleep(0)
                })
                .setIcons("play", "bedtime")
                .create()
            sleepCard!!.show()
        } else {
            sleepCard!!.setMessage(text)
        }
        postDelayed(sleepTick, 1000)
    }

    /**
     * The TV's own sleep key, through the TV's ADB (the connection the home screen's switch uses), then Live TV
     * closes (the stream stops). Without that connection Live TV only closes and the TV sleeps by its own settings.
     */
    private fun goToSleep() {
        val app = context.applicationContext
        if (RecordOff.instead(app)) {
            live.finish()
            return
        }
        Thread({
            if (!com.glasslauncher.tv.data.LocalShell.runCommand(app, "input keyevent KEYCODE_SLEEP")) {
                AppLog.w("live: couldn't put the TV to sleep")
            }
            post { live.finish() }
        }, "sleep").start()
    }

    /** History (the channels watched lately), in the list. */
    private fun openHistory() {
        refreshHistory()
        openCategory(history)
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
    private fun listBack() {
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
            exitPress()
        } else {
            leave(WATCH)
        }
    }

    /** Back twice within 2 s: out of Live TV (the first one says so). */
    private fun exitPress() {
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
        val next = list[(at + dir + list.size) % list.size]
        programs(next)     // its guide, if it isn't here yet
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

    private fun byNumber(n: Int): Xtream.Channel? {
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
            flash(Ui.tr("Nenhum canal ", "No channel ") + typedNumber)
            return
        }
        if (mode == GUIDE) {
            val rows = guideChannels()
            for (i in 0 until rows.size) {
                if (rows[i].id != target.id) continue
                gRow = i
                gCol = 1
                gTime = System.currentTimeMillis()
                guideMoved()
                return
            }
        } else if (mode == LIST && column == 1) {
            val list = channels()
            for (i in 0 until list.size) {
                if (list[i].id != target.id) continue
                ch = i
                keepVisible()
                aimList(false)
                announce()
                return
            }
        }
        tune(target)
        if (mode == GUIDE) closeGuide()
        else if (mode == LIST) leave(WATCH)
    }

    /** Plays `target` live; ↑ ↓ then go through the same category when it's in it, else all channels. */
    private fun tune(target: Xtream.Channel) {
        var inCategory = false
        if (playCat < lineup!!.categories.size) for (c in lineup!!.categories[playCat].channels) if (c.id == target.id) inCategory = true
        if (!inCategory) playCat = Math.min(1, lineup!!.categories.size - 1)
        live.play(target)
    }

    /** A Smart channel's row, tuned to: the real channel with what's on it now, else what comes next is said. */
    fun tuneSmart(smart: Xtream.Channel) {
        val row = programs(smart)
        val now = System.currentTimeMillis()
        val on = LiveSmart.onNow(row, now)
        if (on != null && on.via != null) {
            tune(on.via!!)
            return
        }
        val next = LiveSmart.next(row, now)
        flash(if (next == null) Ui.tr("Nada no guia por enquanto", "Nothing in the guide for now")
        else Ui.tr("Nada agora. A seguir: ", "Nothing on now. Next: ") + next.title + " · " + Ui.time(next.start))
    }

    /** OK in a Smart channel's row: on now, its channel, full screen; later, a reminder or a recording on its channel. */
    private fun smartOk(smart: Xtream.Channel, p: Xtream.Program?) {
        val now = System.currentTimeMillis()
        if (p == null || p.via == null || p.start <= now) {
            val on = (p != null && p.via != null) || LiveSmart.onNow(programs(smart), now) != null
            if (p != null && p.via != null) tune(p.via!!)
            else tuneSmart(smart)
            if (on) closeGuide()
            return
        }
        val real = p.via!!
        laterMenu(real, p, Runnable {
            tune(real)
            closeGuide()
        })
    }

    /** Hold OK on a Smart channel's row: it goes (a ready-made one can be turned on again in the settings). */
    private fun smartMenu(smart: Xtream.Channel) {
        val c = context
        LiveSheet.menu(c)
            .setTitle(smart.name)
            .setIcons("close")
            .setItems(arrayOf<String?>(Ui.tr("Remover este canal", "Remove this channel")), android.content.DialogInterface.OnClickListener { _, _ ->
                val rule = LiveSmart.ruleOf(smart.id)
                if (rule == LiveSmart.FOLLOWING) LiveOptions.setSmartFollowing(c, false)
                else if (rule == LiveSmart.NEW) LiveOptions.setSmartNew(c, false)
                else LiveSmart.remove(c, rule)
                flash(Ui.tr("Removido: ", "Removed: ") + smart.name)
                gRow = 0
                live.relist()
            })
            .show()
    }

    /** A message for two seconds. */
    fun flash(message: String?) {
        // As Glassio's notice: a pill at the top that slides down, then goes (not a box in the middle of the picture).
        notice = message ?: ""
        noticeAt = android.os.SystemClock.uptimeMillis()
        if (!notice.isEmpty()) LiveSpeech.say(this, notice)
        invalidate()
    }

    private var notice = ""
    private var noticeAt: Long = 0
    private val noticeFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noticeRim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noticeText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noticeBox = RectF()

    /** The flash message, as Glassio's notice (its look, place and motion). True while it's moving or up. */
    private fun drawNotice(c: Canvas): Boolean {
        if (notice.isEmpty()) return false
        val t = android.os.SystemClock.uptimeMillis() - noticeAt
        if (t > NOTICE_IN + NOTICE_HOLD + NOTICE_OUT) { notice = ""; return false }
        val a = if (t < NOTICE_IN) easeOut(t / NOTICE_IN.toFloat())
        else if (t < NOTICE_IN + NOTICE_HOLD) 1f else 1f - easeIn((t - NOTICE_IN - NOTICE_HOLD) / NOTICE_OUT.toFloat())
        noticeText.typeface = Ui.medium
        noticeText.textSize = 26 * k
        noticeText.color = 0xFFFFFFFF.toInt()
        val s = ellipsize(notice, noticeText, 1200 * k)
        val tw = noticeText.measureText(s)
        val padX = 44 * k
        val hh = 26 * k * 0.72f + 44 * k
        val top = 168 * k - (1f - a) * 44 * k
        noticeBox.set(w / 2f - tw / 2 - padX, top, w / 2f + tw / 2 + padX, top + hh)
        val alpha = Math.round(255 * a)
        noticeFill.color = 0xFF232327.toInt()
        noticeFill.alpha = alpha
        c.drawRoundRect(noticeBox, hh / 2, hh / 2, noticeFill)
        noticeRim.style = Paint.Style.STROKE
        noticeRim.strokeWidth = 1.2f * k
        noticeRim.color = 0x1AFFFFFF
        noticeRim.alpha = Math.round(0x1A * a)
        c.drawRoundRect(noticeBox, hh / 2, hh / 2, noticeRim)
        noticeText.alpha = alpha
        c.drawText(s, w / 2f - tw / 2, noticeBox.centerY() + Ui.halfCap(noticeText), noticeText)
        return true
    }

    // MARK: - The parental PIN

    /** Asks for the PIN: `ok` when it's right; a wrong one (or Cancel) runs `cancel` (may be null). */
    /** The parental PIN asked (the number pad): `ok` once it's right, `cancel` when left. */
    fun askPin(ok: Runnable, cancel: Runnable?) {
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
                flash(Ui.tr("O PIN tem de 4 a 8 números", "The PIN needs 4 to 8 digits"))
                return@Typed
            }
            askDigits(Ui.tr("O mesmo PIN de novo", "The same PIN again"), Typed { second ->
                if (second != first) {
                    flash(Ui.tr("Os PINs não batem", "The PINs don't match"))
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

    // MARK: - Search

    /** Search (the remote's Search key, the menu's Search): Glassio's Search page, on Live TV's results. */
    private fun openSearch() {
        searchFor("")
    }

    /** Search, with words already typed (a voice command that found nothing, the phone's Search). */
    fun searchFor(words: String?) {
        overlay.hide()
        LiveSearch.open(context, words)
    }

    /** Who's watching? (the profiles). */
    fun openProfiles() {
        overlay.hide()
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

    /** A past show from a page (Recordings), full screen. */
    fun playPast(ch: Xtream.Channel, p: Xtream.Program) {
        live.playCatchup(ch, p, 0)
        if (mode != WATCH) leave(WATCH)
        invalidate()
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
    fun playFromRecordings(r: LiveRecordings.Rec) {
        live.playRecording(r)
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
        synchronized(epg) {
            for (e in epg.entries) {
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

    // MARK: - Subscription

    /** The subscription ends within a week: a card says so (once a day). */
    fun subscriptionEnding(a: Xtream.Account) {
        val now = System.currentTimeMillis()
        val left = a.expires - now
        if (a.expires <= 0 || left > 7 * 24 * 3600_000L) return
        val p = context.getSharedPreferences("live-ui", android.content.Context.MODE_PRIVATE)
        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(java.util.Date(now))
        if (today == p.getString("subscriptionWarned", "")) return
        p.edit().putString("subscriptionWarned", today).apply()
        val days = Math.max(0L, left / (24 * 3600_000L))
        val `when` = java.text.SimpleDateFormat("EEE d MMM", Ui.locale()).format(java.util.Date(a.expires))
        LiveSheet.menu(context)
            .setTitle(if (left <= 0) Ui.tr("Sua assinatura de IPTV acabou", "Your IPTV subscription has ended")
            else Ui.tr("Sua assinatura de IPTV acaba em ", "Your IPTV subscription ends in ") + (if (days <= 0) Ui.tr("menos de um dia", "under a day")
            else days.toString() + (if (days == 1L) Ui.tr(" dia", " day") else Ui.tr(" dias", " days"))))
            .setMessage(`when` + "  ·  " + Ui.tr("Renove com o seu provedor para continuar assistindo.", "Renew with your provider to keep watching."))
            .setIcons("check")
            .setItems(arrayOf<String?>("OK"), android.content.DialogInterface.OnClickListener { _, _ -> })
            .show()
    }

    // MARK: - Voice: "watch …"

    /**
     * Said to search: "watch BBC One", "put on 302", "TLC USA", "assistir Globo"… tunes the channel it names at once
     * (its country's when one was said, else a favorite or one watched lately first), and "add TLC to favourites" /
     * "remove TLC from favourites" does that. Without a word like "watch" it's a search, even for a channel named
     * exactly. True when it did; anything else stays a search.
     */
    fun voiceWatch(said: String?): Boolean {
        if (lineup == null || said == null) return false
        if (voiceCommand(said)) return true
        val fav = LiveVoice.parseFavorite(said)
        if (fav != null) {
            var ch = voiceChannel(LiveVoice.parse(fav.channel))
            if (ch == null) ch = bestChannel(fav.channel)
            if (ch == null) {
                flash(Ui.tr("Nenhum canal chamado ", "No channel called ") + fav.channel)
                return true
            }
            if (Xtream.isFavorite(lineup, ch.id) != fav.add) toggleFavorite(ch)
            AppLog.w("live: voice " + (if (fav.add) "adds " else "removes ") + ch.name + " (favorites)")
            flash(nameWithCountry(ch) + (if (fav.add) Ui.tr(" está nos favoritos", " is in your favorites") else Ui.tr(" saiu dos favoritos", " is out of your favorites")))
            return true
        }
        // Only "watch …" (or "play …", "put on …") tunes: a channel's name said on its own is a search.
        var rest = LiveVoice.afterWatch(said)
        if (rest == null || rest.isEmpty()) return false
        for (lead in arrayOf("channel ", "the ", "canal ", "o canal ", "el canal ", "kanal ", "den ", "канал ")) {
            if (rest!!.startsWith(lead)) rest = rest.substring(lead.length)
        }
        var best = voiceChannel(LiveVoice.parse(rest))
        if (best == null) best = bestChannel(rest!!)
        if (best == null) return false
        AppLog.w("live: voice tunes " + best.name)
        watchFromSearch(best)
        return true
    }

    // MARK: - Voice commands (LiveVoiceCommand)

    /**
     * What was said, done when it's a command: a team's game put on (or a reminder, a recording), what's on tonight,
     * record this (series). True when it was one; a game not found becomes a search for the team.
     */
    fun voiceCommand(said: String?): Boolean {
        if (lineup == null || said == null || !LiveOptions.voiceCommands(context)) return false
        val cmd = LiveVoiceCommand.parse(said) ?: return false
        AppLog.w("live: voice command " + cmd.kind + (if (cmd.team.isEmpty()) "" else " for " + cmd.team))
        when (cmd.kind) {
            LiveVoiceCommand.TONIGHT, LiveVoiceCommand.TOMORROW, LiveVoiceCommand.NOW -> {
                whatsOn(cmd.kind)
                return true
            }
            LiveVoiceCommand.RECORD_THIS -> {
                if (live.playing() == null) flash(Ui.tr("Nada passando para gravar", "Nothing on to record"))
                else if (recordingNow()) flash(Ui.tr("Já está gravando", "Already recording"))
                else toggleRecording()
                return true
            }
            LiveVoiceCommand.RECORD_SERIES -> {
                val p = playingShow()
                if (live.playing() == null || p == null) flash(Ui.tr("Sem guia para este programa", "No guide for this show"))
                else seriesPlaying(p)
                return true
            }
            else -> {
                findGame(cmd)
                return true
            }
        }
    }

    /** The guide's airings of the game asked for, then the best one done as asked (a search when there's none). */
    private fun findGame(cmd: LiveVoiceCommand.Command) {
        val app = context.applicationContext
        val l = lineup!!
        val now = System.currentTimeMillis()
        val favs: MutableSet<Int> = HashSet()
        val lately: MutableSet<Int> = HashSet()
        if (!l.categories.isEmpty()) for (ch in l.categories[0].channels) favs.add(ch.id)
        for (ch in history.channels) lately.add(ch.id)
        val usual = tagOf(live.playing())
        val words = cmd.team.jsplit(" ")
        val loaded = loadedShows(words, 120, now)
        flash(Ui.tr("Procurando ", "Looking for ") + cmd.team + (if (cmd.other.isEmpty()) "" else " – " + cmd.other) + "…")
        Thread({
            val team = LiveNames.of(app, cmd.team)
            val other = if (cmd.other.isEmpty()) null else LiveNames.of(app, cmd.other)
            val to = now + Math.max(1, LiveOptions.daysAhead(app)) * 24 * 3600_000L
            val all: MutableList<Array<Any>> = ArrayList(loaded)
            all.addAll(LiveSearch.savedShows(app, l, words, now))
            if (LiveOptions.fullGuide(app)) {
                val byEpg: MutableMap<String, MutableList<Xtream.Channel>> = java.util.HashMap()
                for (ch in l.all()) {
                    if (ch.epg == null || ch.epg!!.isEmpty()) continue
                    val id = ch.epg!!.lowercase(java.util.Locale.ROOT)
                    var list = byEpg[id]
                    if (list == null) {
                        list = ArrayList()
                        byEpg[id] = list
                    }
                    list.add(ch)
                }
                for (f in LiveNames.find(app, team, now, to, 300)) {
                    val chs = (if (f.epg == null) null else byEpg[f.epg!!.lowercase(java.util.Locale.ROOT)]) ?: continue
                    val p = Xtream.Program()
                    p.title = f.title!!
                    p.start = f.start
                    p.end = f.end
                    p.icon = f.icon ?: ""
                    for (ch in chs) all.add(arrayOf(ch, p))
                }
            }
            val found: MutableList<Array<Any>> = ArrayList()
            val cands: MutableList<LiveVoiceCommand.Candidate> = ArrayList()
            val seen: MutableSet<String> = HashSet()
            for (o in all) {
                val ch = o[0] as Xtream.Channel
                val p = o[1] as Xtream.Program
                val t = Xtream.fold(p.title)
                if (!team.`in`(t) || other != null && !other.`in`(t)) continue
                if (!seen.add(ch.id.toString() + ":" + p.start)) continue
                val country = LiveCountry.of(ch, categoryCountry)
                val score = (if (favs.contains(ch.id)) 20 else 0) + (if (lately.contains(ch.id)) 10 else 0) +
                    (if (!usual.isEmpty() && usual == country) 40 else 0)
                found.add(o)
                cands.add(LiveVoiceCommand.Candidate(p.title, p.start, p.end, score))
            }
            val at = LiveVoiceCommand.pick(cands, System.currentTimeMillis())
            post(Runnable {
                if (at < 0) {
                    flash(Ui.tr("Nenhum jogo de ", "No game for ") + cmd.team + Ui.tr(" no guia", " in the guide"))
                    overlay.hide()
                    LiveSearch.open(context, cmd.team)
                    return@Runnable
                }
                doGame(cmd.kind, found[at][0] as Xtream.Channel, found[at][1] as Xtream.Program)
            })
        }, "voice-game").start()
    }

    /** The game found, done as asked: on now, it's put on (or recorded); later, a reminder (or a recording) is set. */
    private fun doGame(kind: Int, ch: Xtream.Channel, p: Xtream.Program) {
        val c = context
        val now = System.currentTimeMillis()
        val on = p.start <= now && p.end > now
        val where = nameWithCountry(ch)
        AppLog.w("live: voice game → " + ch.num + " " + ch.name + (if (on) " (on now)" else " at " + p.start))
        if (kind == LiveVoiceCommand.RECORD_GAME) {
            if (on) {
                if (!LiveRecordings.recording(c, ch.id, p.start)) live.recordNow(item(LiveSchedule.RECORD, ch, p))
                flash(Ui.tr("Gravando ", "Recording ") + p.title + Ui.tr(" até ", " until ") + Ui.time(p.end))
            } else {
                if (!LiveSchedule.has(c, LiveSchedule.RECORD, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.RECORD, ch, p))
                flash(Ui.tr("Grava ", "Records ") + p.title + "  ·  " + LiveCatchup.dayName(p.start, now) + " " + Ui.time(p.start) + "  ·  " + where)
            }
            marksAt = 0
            return
        }
        if (on) {
            if (kind == LiveVoiceCommand.REMIND_GAME) {      // nothing to wait for: it's on
                card(p.title, Ui.tr("Agora", "Now") + "  ·  " + where, Ui.tr("OK para assistir", "OK to watch"), Runnable { watchFromSearch(ch) })
            } else {
                watchFromSearch(ch)
            }
            return
        }
        val `when` = LiveCatchup.dayName(p.start, now) + " " + Ui.time(p.start) + "  ·  " + where
        if (kind == LiveVoiceCommand.REMIND_GAME) {
            if (!LiveSchedule.has(c, LiveSchedule.REMIND, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.REMIND, ch, p))
            flash(Ui.tr("Lembrete: ", "Reminder: ") + p.title + "  ·  " + `when`)
            marksAt = 0
            return
        }
        card(p.title, `when`, Ui.tr("OK para lembrar", "OK for a reminder"), Runnable {
            if (!LiveSchedule.has(c, LiveSchedule.REMIND, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.REMIND, ch, p))
            flash(Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
            marksAt = 0
        })
    }

    /** What's on tonight (tomorrow night, now) on your channels: favorites, then the ones watched lately. */
    private fun whatsOn(kind: Int) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val w = LiveVoiceCommand.window(kind, now, java.util.TimeZone.getDefault())
        val mine: MutableList<Xtream.Channel> = ArrayList()
        val ids: MutableSet<Int> = HashSet()
        if (!lineup!!.categories.isEmpty()) for (ch in lineup!!.categories[0].channels) if (ids.add(ch.id)) mine.add(ch)
        for (ch in history.channels) if (mine.size < 40 && ids.add(ch.id)) mine.add(ch)
        if (mine.isEmpty()) {
            flash(Ui.tr("Ponha canais nos favoritos para ver o que passa neles", "Add favorites to see what's on them"))
            return
        }
        val have: MutableMap<Int, MutableList<Xtream.Program>> = java.util.HashMap()
        for (ch in mine) {
            val list = programs(ch)
            if (list != null) have[ch.id] = ArrayList(list)
        }
        Thread({
            val follows = LiveFollow.all(app)
            val out: MutableList<Array<Any>> = ArrayList()
            for (ch in mine) {
                var list: List<Xtream.Program>? = have[ch.id]
                if (list == null) {
                    val g = Xtream.savedGuide(app, ch.id)
                    list = if (g == null) null else g.programs
                }
                if (list == null) continue
                var per = 0
                for (p in list) {
                    val `in` = if (kind == LiveVoiceCommand.NOW) p.start <= now && p.end > now else p.end > w[0] && p.start < w[1]
                    @Suppress("SENSELESS_COMPARISON")
                    if (!`in` || p.title == null || p.title.isEmpty()) continue
                    out.add(arrayOf(ch, p))
                    if (++per >= (if (kind == LiveVoiceCommand.NOW) 1 else 2)) break
                }
            }
            java.util.Collections.sort(out) { a, b ->
                val pa = a[1] as Xtream.Program
                val pb = b[1] as Xtream.Program
                val fa = followed(follows, pa.title)
                val fb = followed(follows, pb.title)
                if (fa != fb) (if (fa) -1 else 1)
                else java.lang.Long.compare(Math.max(pa.start, w[0]), Math.max(pb.start, w[0]))
            }
            val shown: List<Array<Any>> = if (out.size > 10) ArrayList(out.subList(0, 10)) else out
            post { showWhatsOn(kind, shown) }
        }, "voice-whats-on").start()
    }

    private fun showWhatsOn(kind: Int, shows: List<Array<Any>>) {
        val head = if (kind == LiveVoiceCommand.NOW) Ui.tr("Agora nos seus canais", "On now on your channels")
        else if (kind == LiveVoiceCommand.TOMORROW) Ui.tr("Amanhã à noite nos seus canais", "Tomorrow night on your channels")
        else Ui.tr("Hoje à noite nos seus canais", "Tonight on your channels")
        if (shows.isEmpty()) {
            flash(Ui.tr("Nada no guia dos seus canais", "Nothing in your channels' guide"))
            return
        }
        val now = System.currentTimeMillis()
        val items = arrayOfNulls<String>(shows.size)
        for (i in 0 until shows.size) {
            val ch = shows[i][0] as Xtream.Channel
            val p = shows[i][1] as Xtream.Program
            val on = p.start <= now && p.end > now
            items[i] = (if (on) Ui.tr("Agora", "Now") else Ui.time(p.start)) + "   " + p.title + "  ·  " + nameWithCountry(ch)
        }
        overlay.hide()
        LiveSheet.menu(context)
            .setTitle(head)
            .setMessage(Ui.tr("OK assiste o que está passando ou lembra do que vem depois.", "OK watches what's on, or sets a reminder for what's later."))
            .asList()
            .setItems(items, android.content.DialogInterface.OnClickListener { _, which ->
                val ch = shows[which][0] as Xtream.Channel
                val p = shows[which][1] as Xtream.Program
                val at = System.currentTimeMillis()
                if (p.start <= at && p.end > at) {
                    watchFromSearch(ch)
                    return@OnClickListener
                }
                val c = context
                if (!LiveSchedule.has(c, LiveSchedule.REMIND, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.REMIND, ch, p))
                flash(Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                marksAt = 0
            })
            .show()
    }

    /** The channel `q` names (its country's first when one was said; a favorite, then one watched lately), or null. */
    private fun voiceChannel(q: LiveVoice.Query): Xtream.Channel? {
        val favs: MutableSet<Int> = HashSet()
        val lately: MutableSet<Int> = HashSet()
        if (!lineup!!.categories.isEmpty()) for (ch in lineup!!.categories[0].channels) favs.add(ch.id)
        for (ch in history.channels) lately.add(ch.id)
        return LiveVoice.best(lineup!!.all(), q, java.util.function.Function { ch -> LiveCountry.of(ch, categoryCountry) },
            java.util.function.ToIntFunction { ch -> if (favs.contains(ch.id)) 20 else if (lately.contains(ch.id)) 10 else 0 })
    }

    /** The channel `words` names best (a number: that channel), or null when none matches all of them. */
    private fun bestChannel(words: String): Xtream.Channel? {
        val digitsOnly = words.replace(" ", "")
        if (digitsOnly.matches(Regex("\\d{1,5}"))) {
            val n = Integer.parseInt(digitsOnly)
            return byNumber(n)
        }
        val want = core(words)
        if (want.isEmpty()) return null
        val parts = want.jsplit(" ")
        val yours: MutableSet<Int> = HashSet()
        if (!lineup!!.categories.isEmpty()) for (ch in lineup!!.categories[0].channels) yours.add(ch.id)
        for (ch in history.channels) yours.add(ch.id)
        var best: Xtream.Channel? = null
        var bestScore = 0
        var bestLen = Int.MAX_VALUE
        for (ch in lineup!!.all()) {
            val name = core(ch.name)
            var score: Int
            if (name == want) score = 100
            else if (name.startsWith("$want ")) score = 80
            else {
                var all = true
                for (p in parts) if (!(" $name ").contains(" $p ")) all = false
                score = if (all) 60 else 0
            }
            if (score == 0) continue
            if (yours.contains(ch.id)) score += 15
            if (score > bestScore || score == bestScore && name.length < bestLen) {
                best = ch
                bestScore = score
                bestLen = name.length
            }
        }
        return best
    }

    /** Match Centre on one real match (the test broadcast's). */
    fun testMatchCentre(event: String?, locked: Boolean) {
        overlay.testCentre(event, locked)
    }

    /** Something from outside Live TV (a card, search) starts playing: full screen, whatever was left open. */
    fun toVideo() {
        if (gGroups) closeGuideGroups()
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
     * The channels whose names have every word typed (ignoring case and accents), the ones starting with it first;
     * or the channel with that number.
     */
    private fun runSearch() {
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
        epgIo.execute {
            val shows = XmltvStore.find(c, words, now, to, 200)
            post(Runnable {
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

    private fun signInKey(code: Int) {
        val last = fieldNames().size + 1     // the type, the fields, then Sign in
        if (code == KeyEvent.KEYCODE_DPAD_UP) field = Math.max(0, field - 1)
        else if (code == KeyEvent.KEYCODE_DPAD_DOWN) field = Math.min(last, field + 1)
        else if (ok(code)) {
            if (field == last) live.signIn(signKind, server, user, pass)
            else if (field == 0) chooseKind()
            else ask(field - 1)
        }
        sField.target = field.toFloat()
    }

    /** Types a field with the TV's keyboard. */
    private fun ask(which: Int) {
        val input = EditText(context)
        input.setSingleLine(true)
        val m3u = signKind == Xtream.M3U
        val mag = signKind == Xtream.MAG
        if (which == 0) {
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            input.hint = if (m3u) "http://provider.tv/playlist.m3u" else if (mag) "http://portal.tv:8080/c/" else "http://provider.tv:8080"
            input.setText(server)
        } else if (which == 1) {
            input.inputType = InputType.TYPE_CLASS_TEXT or (if (m3u) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
            if (m3u) input.hint = "http://provider.tv/guide.xml"
            if (mag) input.hint = "00:1A:79:12:34:56"
            input.setText(user)
            input.setSelection(input.text.length)
        } else {
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        LiveTextEntry.show(context, fieldNames()[which], null, input, java.util.function.Consumer { text -> typed(which, text) })
    }

    private fun typed(which: Int, text: String) {
        if (which == 0) server = text.jtrim()
        else if (which == 1) user = text.jtrim()
        else pass = text
        field = Math.min(fieldNames().size + 1, which + 2)
        sField.target = field.toFloat()
        status = ""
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
                laterMenu(peek, p, Runnable {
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
                if (live.playing() != null) overlay.show(false)
                return
            }
            KeyEvent.KEYCODE_GUIDE -> { openGuide(playCat); return }
            KeyEvent.KEYCODE_MEDIA_RECORD -> { toggleRecording(); return }
            KeyEvent.KEYCODE_CAPTIONS -> {
                if (live.trackNames(androidx.media3.common.C.TRACK_TYPE_TEXT).isEmpty()) {
                    flash(Ui.tr("Sem legendas neste canal", "No subtitles on this channel"))
                } else {
                    overlay.chooseSubtitles()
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
            LiveKeys.INFO -> if (playing != null) overlay.show(false)
            LiveKeys.CHANNEL_LIST -> openList()
            LiveKeys.GROUPS -> {
                openList()
                column = 0
                keepVisible()
                aimList(true)
            }
            LiveKeys.GUIDE -> openGuide(playCat)
            LiveKeys.LAST -> if (live.previous() != null) tune(live.previous()!!)
            LiveKeys.NEXT_INFO -> peekNext(1)
            LiveKeys.PREV_INFO -> peekNext(-1)
            LiveKeys.CH_UP -> zap(1)
            LiveKeys.CH_DOWN -> zap(-1)
            LiveKeys.MENU -> showMenu()
            LiveKeys.HISTORY -> openHistory()
            LiveKeys.SEARCH -> openSearch()
            LiveKeys.RECORD -> toggleRecording()
            LiveKeys.START_OVER -> startOver(playing)
            LiveKeys.FAVORITE -> if (playing != null) toggleFavorite(playing)
            LiveKeys.SETTINGS -> openSettings()
            LiveKeys.REWIND -> seek(-SKIP_BACK)
            LiveKeys.MULTIVIEW -> live.openMultiview()
            LiveKeys.SLEEP -> sleepMenu()
            LiveKeys.EXIT -> live.finish()
            else -> {}
        }
    }

    /** The show on now on `channel`, from its start (catch-up); false when there's none to start over. */
    private fun startOver(channel: Xtream.Channel?): Boolean {
        if (channel == null || channel.archive <= 0) return false
        val now = System.currentTimeMillis()
        val list = programs(channel)
        if (list == null) {
            flash(Ui.tr("Carregando o guia…", "Loading the guide…"))
            return false
        }
        val at = programAt(list, now)
        val p = if (at >= 0) list[at] else null
        if (p == null || p.start > now || p.start < catchupFrom(channel, now)) {
            flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
            return false
        }
        live.playCatchup(channel, p)
        return true
    }

    /** A past program, the overlay hidden: rewind and fast-forward skip, play/pause pauses; the rest as on live TV. */
    private fun catchupKey(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_REWIND ->
                if (!live.skip(-SKIP_BACK)) flash(Ui.tr("Este programa não deixa voltar nem avançar", "This program can't skip back or ahead"))
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                if (!live.skip(SKIP_AHEAD)) flash(Ui.tr("Este programa não deixa voltar nem avançar", "This program can't skip back or ahead"))
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                live.togglePause()
            KeyEvent.KEYCODE_MEDIA_PLAY ->
                if (live.paused()) live.togglePause()
            KeyEvent.KEYCODE_MEDIA_PAUSE ->
                if (!live.paused()) live.togglePause()
            else ->
                return false
        }
        showBanner(live.playing())
        return true
    }

    /** The next (or previous) channel in the category it was picked from, going round at the ends. */
    private fun zap(dir: Int) {
        val playing = live.playing()
        if (playing == null || playCat >= lineup!!.categories.size) return
        val list = lineup!!.categories[playCat].channels
        if (list.isEmpty()) return
        var at = 0
        for (i in 0 until list.size) if (list[i].id == playing.id) at = i
        live.play(list[(at + dir + list.size) % list.size])
    }

    private fun listKey(code: Int) {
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
            } else if (ch < list.size && list !== recordings.channels && list[ch].id > 0) {
                // Into the channel's schedule, on the show on now (TiviMate's).
                val progs = programs(list[ch])
                if (progs != null && !progs.isEmpty()) {
                    val at = programAt(progs, System.currentTimeMillis())
                    sIdx = if (at >= 0) at else 0
                    column = 2
                }
            }
        } else if (ok(code)) {
            if (column == 0 && cat == SETTINGS_ROW) {
                openSettings()
                return
            } else if (column == 0 && lineup!!.categories[cat] === search) {
                openSearch()
            } else if (column == 0 && lineup!!.categories[cat] === recordings) {
                if (!list.isEmpty()) column = 1     // no guide for recordings: their list
            } else if (column == 1 && lineup!!.categories[cat] === recordings) {
                val r = if (ch < list.size) recById[list[ch].id] else null
                if (r != null) {
                    live.playRecording(r)
                    leave(WATCH)
                }
            } else if (column == 0) {
                if (!list.isEmpty()) column = 1     // a category: its channels
            } else if (ch < list.size) {
                playCat = cat
                live.play(list[ch])
                leave(WATCH)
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
        val progs = if (channel == null) null else programs(channel)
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
                    playCat = cat
                    live.play(channel!!)
                    leave(WATCH)
                } else if (p.end <= now) {
                    if (!replayable(channel!!, p, now)) {
                        flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
                    } else {
                        playCat = cat
                        resumes = LiveResume.positions(context)
                        playPast(channel, p, Runnable { leave(WATCH) })
                    }
                } else {
                    laterMenu(channel!!, p, Runnable {
                        playCat = cat
                        live.play(channel)
                        leave(WATCH)
                    })
                }
            }
        }
        val p = progs[Math.max(0, Math.min(last, sIdx))]
        LiveSpeech.say(this, Ui.time(p.start) + ", " + p.title)
    }

    /** A show later on: be reminded, or record it (each a toggle), or watch the channel now (TiviMate's). */
    private fun laterMenu(channel: Xtream.Channel, p: Xtream.Program, watch: Runnable) {
        val c = context
        val remind = LiveSchedule.has(c, LiveSchedule.REMIND, channel.id, p.start)
        val record = LiveSchedule.has(c, LiveSchedule.RECORD, channel.id, p.start)
        val items = arrayOf<String?>(if (remind) Ui.tr("Cancelar o lembrete", "Cancel the reminder") else Ui.tr("Lembrar", "Remind me"),
            if (record) Ui.tr("Cancelar a gravação", "Cancel the recording") else Ui.tr("Gravar", "Record"),
            Ui.tr("Todos os episódios…", "Every episode…"),
            Ui.tr("Seguir…", "Follow…"),
            Ui.tr("Assistir agora", "Watch now"),
            Ui.tr("Sobre o programa", "About the show"))
        LiveSheet.menu(c)
            .setTitle(if (p.title.isEmpty()) channel.name else p.title)
            .setMessage(withTag(Ui.time(p.start) + " – " + Ui.time(p.end) + "  ·  " + nameOf(channel), tagOf(channel)))
            .setIcons(if (remind) "close" else "bell", if (record) "stop" else "record", "series", "add", "play", "info")
            .setItems(items, android.content.DialogInterface.OnClickListener { _, which ->
                if (which == 5) {       // its page, with these same choices as buttons
                    val l: MutableList<String> = ArrayList()
                    val i: MutableList<String> = ArrayList()
                    val a: MutableList<Runnable> = ArrayList()
                    l.add(items[0]!!)
                    i.add(if (remind) "close" else "bell")
                    a.add(Runnable {
                        if (remind) LiveSchedule.cancel(c, LiveSchedule.REMIND + ":" + channel.id + ":" + p.start)
                        else LiveSchedule.add(c, item(LiveSchedule.REMIND, channel, p))
                        flash(if (remind) Ui.tr("Lembrete cancelado", "Reminder cancelled") else Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                        marksAt = 0
                        invalidate()
                    })
                    l.add(items[1]!!)
                    i.add(if (record) "stop" else "record")
                    a.add(Runnable {
                        if (record) LiveSchedule.cancel(c, LiveSchedule.RECORD + ":" + channel.id + ":" + p.start)
                        else LiveSchedule.add(c, item(LiveSchedule.RECORD, channel, p))
                        flash(if (record) Ui.tr("Gravação cancelada", "Recording cancelled") else Ui.tr("Grava às ", "Records at ") + Ui.time(p.start))
                        marksAt = 0
                        invalidate()
                    })
                    l.add(items[2]!!)
                    i.add("series")
                    a.add(Runnable { seriesMenu(channel, p) })
                    l.add(items[3]!!)
                    i.add("add")
                    a.add(Runnable { followMenu(p) })
                    l.add(items[4]!!)
                    i.add("play")
                    a.add(watch)
                    openShowPage(channel, p, l, i, a)
                    return@OnClickListener
                }
                if (which == 4) {
                    watch.run()
                    return@OnClickListener
                }
                if (which == 3) {
                    followMenu(p)
                    return@OnClickListener
                }
                if (which == 2) {
                    seriesMenu(channel, p)
                    return@OnClickListener
                }
                if (which == 0) {
                    if (remind) LiveSchedule.cancel(c, LiveSchedule.REMIND + ":" + channel.id + ":" + p.start)
                    else LiveSchedule.add(c, item(LiveSchedule.REMIND, channel, p))
                    flash(if (remind) Ui.tr("Lembrete cancelado", "Reminder cancelled") else Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                } else {
                    if (record) LiveSchedule.cancel(c, LiveSchedule.RECORD + ":" + channel.id + ":" + p.start)
                    else LiveSchedule.add(c, item(LiveSchedule.RECORD, channel, p))
                    flash(if (record) Ui.tr("Gravação cancelada", "Recording cancelled") else Ui.tr("Grava às ", "Records at ") + Ui.time(p.start))
                }
                marksAt = 0
                invalidate()
            })
            .show()
    }

    /** What to follow from a show: a match's teams and competition, or the show; one followed already: stop. */
    private fun followMenu(p: Xtream.Program) {
        val c = context
        val terms = LiveFollow.choices(p.title)
        if (terms.isEmpty()) return
        val labels = arrayOfNulls<String>(terms.size)
        val icons = arrayOfNulls<String>(terms.size)
        for (i in 0 until labels.size) {
            val on = LiveFollow.follows(c, terms[i])
            labels[i] = terms[i]       // the title says Follow; one followed already has a check (OK: stop)
            icons[i] = if (on) "check" else "add"
        }
        LiveSheet.menu(c)
            .setTitle(Ui.tr("Seguir", "Follow"))
            .setMessage(Ui.tr("Um alerta cada vez que passa, em qualquer canal (Alertas de jogos, nos Ajustes).",
                "An alert each time it's on, on any channel (Match alerts, in Settings)."))
            .setIcons(*icons)
            .setItems(labels, android.content.DialogInterface.OnClickListener { _, which ->
                val term = terms[which]
                if (LiveFollow.follows(c, term)) {
                    LiveFollow.remove(c, term)
                    flash(Ui.tr("Deixou de seguir ", "Not following ") + term)
                } else {
                    LiveFollow.add(c, term)
                    flash(Ui.tr("Seguindo ", "Following ") + term)
                }
                marksAt = 0
                invalidate()
            })
            .show()
    }

    /** What's playing: the past program (catch-up, a recording), else the show on now; null without a guide. */
    fun playingShow(): Xtream.Program? {
        val channel = live.playing() ?: return null
        val past = live.catchup()
        if (past != null) return past
        val list = programs(channel)
        val at = if (list == null) -1 else programAt(list, System.currentTimeMillis())
        return if (at >= 0) list!![at] else null
    }

    /** The player's About the show: what's playing on its own page, with what can be done with it. */
    /** Series choices for the show on now (Info's Record series). */
    fun seriesPlaying(p: Xtream.Program) {
        val channel = live.playing()
        if (channel != null) seriesMenu(channel, p)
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

    fun aboutPlaying() {
        val channel = live.playing()
        val p = playingShow()
        if (channel == null) return
        if (p == null) {        // nothing in the guide: what's known is the stream
            streamInfo()
            return
        }
        val now = System.currentTimeMillis()
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (live.catchup() == null && channel.archive > 0 && p.start >= catchupFrom(channel, now)) {
            labels.add(Ui.tr("Começar do início", "Start over"))
            icons.add("start_over")
            actions.add(Runnable { startOver(channel) })
        }
        labels.add(Ui.tr("Todos os episódios…", "Every episode…"))
        icons.add("series")
        actions.add(Runnable { seriesMenu(channel, p) })
        if (!LiveFollow.choices(p.title).isEmpty()) {
            labels.add(Ui.tr("Seguir…", "Follow…"))
            icons.add("add")
            actions.add(Runnable { followMenu(p) })
        }
        labels.add(Ui.tr("Sobre o sinal", "Stream info"))
        icons.add("list")
        actions.add(Runnable { streamInfo() })
        openShowPage(channel, p, labels, icons, actions)
    }

    /** What the stream is: for working out why a channel looks bad. */
    fun streamInfo() {
        LiveSheet.menu(context)
            .setTitle(Ui.tr("Sobre o sinal", "Stream info"))
            .setMessage(live.streamInfo())
            .setItems(arrayOf<String?>(Ui.tr("Fechar", "Close")), android.content.DialogInterface.OnClickListener { _, _ -> })
            .show()
    }

    /** Your own groups: this channel in or out of one, or in a new one. */
    private fun groupMenu(channel: Xtream.Channel) {
        val c = context
        val names = LiveGroups.names(c)
        val labels = arrayOfNulls<String>(names.size + 1)
        val icons = arrayOfNulls<String>(labels.size)
        for (i in 0 until names.size) {
            labels[i] = names[i]
            icons[i] = if (LiveGroups.has(c, names[i], channel.id)) "check" else "add"
        }
        labels[names.size] = Ui.tr("Novo grupo…", "New group…")
        icons[names.size] = "edit"
        LiveSheet.menu(c)
            .setTitle(Ui.tr("Grupos", "Groups"))
            .setIcons(*icons)
            .setItems(labels, android.content.DialogInterface.OnClickListener { _, which ->
                if (which < names.size) {
                    val `in` = LiveGroups.toggle(c, names[which], channel.id)
                    flash((if (`in`) Ui.tr("Agora em ", "Now in ") else Ui.tr("Fora de ", "Out of ")) + names[which])
                    live.relist()
                    return@OnClickListener
                }
                LiveNamePad.ask(c, Ui.tr("Nome do grupo", "Group name"), "", LiveNamePad.Done { name ->
                    if (name.jtrim().isEmpty()) return@Done
                    LiveGroups.toggle(c, name.jtrim(), channel.id)
                    flash(Ui.tr("Agora em ", "Now in ") + name.jtrim())
                    live.relist()
                })
            })
            .show()
    }

    private fun openShowPage(channel: Xtream.Channel, p: Xtream.Program, labels: List<String>, icons: List<String>, actions: List<Runnable>) {
        // The same title page as the home screen's (More info): its seasons, cast, where else to watch it.
        val labels: MutableList<String> = java.util.ArrayList(labels)
        val icons: MutableList<String> = java.util.ArrayList(icons)
        val actions: MutableList<Runnable> = java.util.ArrayList(actions)
        labels.add(Ui.tr("Mais informações", "More info"))
        icons.add("info")
        actions.add(Runnable {
            val info = LiveTmdb.known(context, p.title)
            if (info == null || info.id == 0) {
                // No title page of its own: Glassio's Search for its name (Titles), where it may be found all the same.
                val name = searchName(p.title)
                try {
                    context.startActivity(android.content.Intent(context, com.glasslauncher.tv.MainActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("open_search", name))
                } catch (e: RuntimeException) {
                    flash(Ui.tr("Sem página para este programa", "No title page for this programme"))
                }
                return@Runnable
            }
            try {
                context.startActivity(android.content.Intent(context, com.glasslauncher.tv.MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("open_tmdb", info.id).putExtra("open_tmdb_tv", info.tv)
                    .putExtra("open_tmdb_name", p.title).putExtra("open_tmdb_year", info.year))
            } catch (e: RuntimeException) {
                AppLog.w("live: couldn't open the title page: " + e.message)
            }
        })
        val names = object : LiveShowPage.Names {
            override fun name(ch: Xtream.Channel): String { return nameOf(ch) }
            override fun tag(ch: Xtream.Channel): String { return tagOf(ch) }
        }
        LiveShowPage(context, lineup, channel, p, labels, icons, actions, names, LiveShowPage.Airing { ch, show ->
            val now = System.currentTimeMillis()
            val watch = Runnable {
                if (mode == GUIDE) closeGuide()
                live.play(ch)
            }
            if (show.end <= now) {      // Watch again: from the catch-up
                playPast(ch, show, Runnable {
                    if (mode == GUIDE) closeGuide()
                    else if (mode == LIST) leave(WATCH)
                })
            } else if (show.start <= now) watch.run()
            else laterMenu(ch, show, watch)
        }, java.util.function.Consumer { rec ->
            live.playRecording(rec)
            if (mode == GUIDE) closeGuide()
            else if (mode == LIST) leave(WATCH)
        }).show()
    }

    /**
     * Every airing of this show on this channel: reminded or recorded, all of them or only the new episodes (TiviMate's
     * series); or that series stopped.
     */
    private fun seriesMenu(channel: Xtream.Channel, p: Xtream.Program) {
        val c = context
        val title = if (p.title.isEmpty()) channel.name else p.title
        val remind = LiveSeries.find(c, LiveSchedule.REMIND, channel.id, title)
        val record = LiveSeries.find(c, LiveSchedule.RECORD, channel.id, title)
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (remind != null) {
            labels.add(Ui.tr("Parar os lembretes da série", "Stop the series' reminders"))
            icons.add("stop")
            actions.add(Runnable {
                LiveSeries.remove(c, remind)
                flash(Ui.tr("Lembretes da série parados", "Series reminders stopped"))
            })
        } else {
            labels.add(Ui.tr("Lembrar todos os episódios", "Remind me of every episode"))
            icons.add("bell")
            actions.add(Runnable { setSeries(LiveSchedule.REMIND, channel, title, false) })
            labels.add(Ui.tr("Lembrar só os episódios novos", "Remind me of new episodes only"))
            icons.add("bell")
            actions.add(Runnable { setSeries(LiveSchedule.REMIND, channel, title, true) })
        }
        if (record != null) {
            labels.add(Ui.tr("Parar de gravar a série", "Stop recording the series"))
            icons.add("stop")
            actions.add(Runnable {
                LiveSeries.remove(c, record)
                flash(Ui.tr("Gravação da série parada", "Series recording stopped"))
            })
        } else {
            labels.add(Ui.tr("Gravar todos os episódios", "Record every episode"))
            icons.add("record")
            actions.add(Runnable { setSeries(LiveSchedule.RECORD, channel, title, false) })
            labels.add(Ui.tr("Gravar só os episódios novos", "Record new episodes only"))
            icons.add("record")
            actions.add(Runnable { setSeries(LiveSchedule.RECORD, channel, title, true) })
        }
        LiveSheet.menu(c)
            .setTitle(title)
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                actions[which].run()
                marksAt = 0
                invalidate()
            })
            .show()
    }

    private fun setSeries(kind: String, channel: Xtream.Channel, title: String?, newOnly: Boolean) {
        val r = LiveSeries.Rule()
        r.kind = kind
        r.ch = channel
        r.title = title
        r.newOnly = newOnly
        LiveSeries.add(context, r)
        // What the guide already has for this channel, now (the rest as it loads).
        val list: List<Xtream.Program>? = synchronized(epg) {
            epg[channel.id]
        }
        if (list != null) {
            val had: List<Xtream.Program> = ArrayList(list)
            epgIo.execute {
                LiveSeries.match(context, channel, had)
                LiveFollow.match(context, channel, had)
                marksAt = 0
                postInvalidate()
            }
        }
        flash(if (kind == LiveSchedule.REMIND)
            (if (newOnly) Ui.tr("Lembrete dos episódios novos", "Reminding you of new episodes") else Ui.tr("Lembrete de todos os episódios", "Reminding you of every episode"))
        else (if (newOnly) Ui.tr("Gravando os episódios novos", "Recording new episodes") else Ui.tr("Gravando todos os episódios", "Recording every episode")))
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

    /** Test hooks: Settings › Guide sources, and a channel's Guide…. */
    fun testGuideSources() {
        openSettings()
        settings.testGuideSources()
    }

    fun testGuidePick(channel: Xtream.Channel) {
        guideMenu(channel)
    }

    fun testGuideSearch(channel: Xtream.Channel) {
        val app = context.applicationContext
        val named = LiveCountry.withCode(channel.name, LiveCountry.of(channel, categoryCountry))
        epgIo.execute {
            val all = XmltvStore.allChannels(app)
            val like = LiveGuideMatch.suggest(named, all, 7)
            post { searchGuide(channel, all, like, if (channel.epg == null) "" else channel.epg!!.lowercase(java.util.Locale.ROOT)) }
        }
    }

    /** Live TV's settings, over the video; closing them goes back to where they were opened from. */
    /** Opened from Glassio's Settings: closing them goes back there (Live TV closes). */
    private var settingsFromHome = false

    /** Glassio's Settings › Live TV: the settings ([section]; -1 the first screen), Back going back to Glassio. */
    fun openSettingsFromHome(section: Int) {
        settingsFromHome = true
        if (mode == SETTINGS) {
            enter(SETTINGS)        // also when they were just going
            settings.open()
        } else {
            openSettings()
        }
        if (section >= 0) settings.openAt(section)
        invalidate()
    }

    private fun openSettings() {
        if (mode == SETTINGS) return
        settingsFrom = mode
        live.setPreview(false)
        enter(SETTINGS)
        settings.open()
        invalidate()
    }

    /** From the settings back where they were opened: watching, the guide, or the categories (on the playing channel's). */
    fun closeSettings() {
        if (mode != SETTINGS) return
        if (settingsFromHome && context is android.app.Activity) {     // back to Glassio's Settings
            settingsFromHome = false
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
            gCat = Math.max(0, Math.min(lineup!!.categories.size - 1, gCat))
            val rows = guideChannels().size
            gRow = Math.max(0, Math.min(rows - 1, gRow))
            gTop = scroll(gRow, gTop, G_ROWS, rows)
            aimGuide(true)
            live.setPreview(true)
            announceGuide()
            invalidate()
            return
        }
        enter(LIST)
        column = 0
        cat = if (lineup == null) 0 else Math.max(0, Math.min(playCat, lineup!!.categories.size - 1))
        ch = 0
        chTop = 0
        keepVisible()
        aimList(true)
        announce()
        invalidate()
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

    /** When this Live TV started: guides saved before it are fetched again ("update the guide on start"). */
    private val sessionAt = System.currentTimeMillis()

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
                mini.color = if (focus) LiveTheme.tile else if (i == 0) LiveTheme.cellNow else LiveTheme.cellLater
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
    fun restyle() {
        applyLayout()
        cardFadeShader = null
        if (w > 0) onSizeChanged(w, h, w, h)
        gChip_text = null
        gAbout = null
        themeChanged()
        live.layoutChanged()
        if (mode == GUIDE) {
            val rows = guideChannels()
            gTop = scroll(gRow, 0, G_ROWS, rows.size)
            gRowsTop.snap(gTop.toFloat())
        }
    }

    private var gCat = 0
    private var gRow = 0
    private var gTop = 0
    private var gCol = 1   // gCol: 0 the logos, 1 the programs
    private var gFilter = 0
    private var gChip = 0
    private var gChips = false
    private var gFiltered: List<Xtream.Channel>? = null
    private var gTime: Long = 0
    private var gStart: Long = 0
    private var gBase: Long = 0         // the focused moment; the grid's left edge; where the minutes count from
    private val fRow = Spring(0.22f, 0.86f, 0f)
    private val fA = Spring(0.22f, 0.86f, 0f)
    private val fB = Spring(0.22f, 0.86f, 0f)
    private val fCol = Spring(0.24f, 1f, 1f)
    private val gRowsTop = Spring(0.3f, 1f, 0f)
    private val gTimeOff = Spring(0.34f, 1f, 0f)
    private val info = Spring(0.26f, 1f, 1f)
    private var infoKey = Long.MIN_VALUE
    private val epg: MutableMap<Int, List<Xtream.Program>> = HashMap()
    private val epgAt: MutableMap<Int, Long> = HashMap()
    private val epgPending: MutableSet<Int> = HashSet()
    /** When each channel's programs were last asked for (drawn): the ones scrolled past aren't fetched. */
    private val epgWanted: MutableMap<Int, Long> = HashMap()
    // The newest request first (the rows on screen now, not the ones scrolled past on the way).
    /** The work a row's shows set off once it's drawn (what's followed, series, older catch-up), one at a time. */
    private val afterRows: ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "guide-after").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    /** `r` on afterRows; nothing once Live TV has let go of it (a row then isn't marked as failed). */
    private fun afterRow(r: Runnable) {
        try {
            afterRows.execute(r)
        } catch (ignored: java.util.concurrent.RejectedExecutionException) {
        }
    }
    private val epgIo: ExecutorService = java.util.concurrent.ThreadPoolExecutor(3, 3, 30, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() {
            override fun offer(r: Runnable): Boolean {
                return offerFirst(r)
            }
        })
    private var gAbout: StaticLayout? = null
    private var gAboutText = ""
    /** The lines the details' synopsis was laid out for (one fewer under an episode). */
    private var gAboutMax = 0
    /** The episode's title in the details, beside its season and number. */
    private lateinit var gEpisode: Paint
    private val preview = RectF()
    private val cell = RectF()
    private var gTitle: Paint? = null
    private lateinit var gClock: Paint
    private lateinit var gMeta: Paint
    private lateinit var gCell: Paint
    private lateinit var gCellOn: Paint
    private lateinit var gTimeText: Paint
    private lateinit var gLeft: Paint
    private lateinit var gName: Paint
    private lateinit var gNameOn: Paint
    private lateinit var gBadge: Paint
    private val badgeRect = RectF()
    private var pendingBadge = 0       // 1 NEW, 2 LIVE: drawn on the next tile (over it)
    private var pendingBadgeText = ""
    private var badgeNew = "NEW"
    private var badgeLive = "LIVE"
    private var badgeRepeat = "REPEAT"
    private var guideTags = 0
    private lateinit var gAboutPaint: TextPaint

    /** The guide's look (Settings > Guide): read as its paints are made. */
    private var softFocus = false
    private var bigLogos = false
    private var greyRows = false
    private var statusLine = false
    private lateinit var outline: Paint
    private lateinit var dashes: Paint
    private lateinit var gNameBig: Paint
    private val nameLines = java.util.HashMap<Int, Array<String>>()

    private fun readGuideLook() {
        val c = context
        val c3 = LiveTheme.cinema()
        softFocus = c3 && LiveOptions.guideSoft(c) && !LiveTheme.highContrast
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
        gStatus = null
    }

    private fun drawSoft(c: Canvas, r: RectF, rr: Float, a: Float) {
        fill.shader = null
        fill.color = Ui.alpha(SOFT, a)
        c.drawRoundRect(r, rr, rr, fill)
    }

    private fun drawOutline(c: Canvas, r: RectF, rr: Float, a: Float) {
        outline.color = Ui.alpha(LiveTheme.tile, a)
        val `in` = 1.5f * k
        c.drawRoundRect(r.left + `in`, r.top + `in`, r.right - `in`, r.bottom - `in`, rr - `in`, rr - `in`, outline)
    }

    /** A channel's name on one line or two (`room` wide), kept. */
    private fun linesOf(channel: Xtream.Channel, room: Float): Array<String> {
        val name = nameOf(channel)
        var l = nameLines[channel.id]
        if (l != null && l[0] == name) return l
        var a = name
        var b = ""
        if (gNameBig.measureText(name) > room) {
            val n = gNameBig.breakText(name, true, room, null)
            val space = name.lastIndexOf(' ', n)
            val at = if (space > 0) space else n
            a = name.substring(0, at)
            b = ellipsize(name.substring(at).jtrim(), gNameBig, room)
        }
        l = arrayOf(name, a, b)
        if (nameLines.size > 600) nameLines.clear()
        nameLines[channel.id] = l
        return l
    }

    // Every channel of the list from one country: its tag on each says nothing.
    private var oneTagFor: List<Xtream.Channel>? = null
    private var oneTag = false

    private fun sameTag(rows: List<Xtream.Channel>): Boolean {
        if (rows === oneTagFor) return oneTag
        oneTagFor = rows
        oneTag = rows.size > 1
        val t = if (rows.isEmpty()) "" else tagOf(rows[0])
        var i = 1
        while (oneTag && i < rows.size && i < 2000) {
            oneTag = t == tagOf(rows[i])
            i++
        }
        return oneTag
    }

    /** The status line: what's recording and the streams in use (amber: none to spare), no connection, the guide's age. */
    private var gStatus: String? = null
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
            else if (at > 0 && age > 36 * 3600_000L) gStatusDim = Ui.tr("Guia de ", "Guide from ") + dayShort.format(java.util.Date(at))
            else if (at > 0) gStatusDim = Ui.tr("Guia atualizado às ", "Guide updated ") + Ui.time(at)
        }
    }

    private fun drawGuideStatus(c: Canvas) {
        if (!statusLine) return
        val c3 = LiveTheme.cinema()
        val y = if (c3) 336 * k else (CHIP_Y - 8) * k
        if (!c3 && (CHIP_Y < 340 || G_ABOUT_LINES > 3)) return       // no room in this look
        readStatus()
        var x = G_INFO_X * k
        var room = (G_INFO_R - G_INFO_X) * k
        val p = gSub
        val was = p.color
        if (gStatus!!.startsWith(Ui.tr("Gravando ", "Recording "))) {
            fill.shader = null
            fill.color = LIVE_RED
            c.drawCircle(x + 7 * k, y - Ui.halfCap(p), 6 * k, fill)
            x += 24 * k
            room -= 24 * k
        }
        p.color = gStatusColor
        val s = ellipsize(gStatus, p, room)
        c.drawText(s, x, y, p)
        val sw = if (gStatus!!.isEmpty()) 0f else p.measureText(s)
        p.color = 0xFF8E8E93.toInt()
        if (!gStatusDim.isEmpty() && room - sw > 160 * k) c.drawText(ellipsize((if (sw > 0) "  ·  " else "") + gStatusDim, p, room - sw), x + sw, y, p)
        p.color = was
    }

    private fun makeGuidePaints() {
        readGuideLook()
        if (LiveTheme.cinema()) {
            val s3 = if (compact) 0.92f else 1f
            gTitle = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(WHITE))
            gClock = Ui.text(Ui.semibold, 19.5f * k, LiveTheme.pg(WHITE))
            gMeta = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
            gAboutPaint = TextPaint(Ui.text(Ui.regular, 21 * k, LiveTheme.pg(0xFFB3B3B8.toInt())))
            gEpisode = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFD0D0D4.toInt()))
            gCell = Ui.text(Ui.medium, 21 * s3 * k, LiveTheme.pg(WHITE))
            gCellOn = Ui.text(Ui.medium, 21 * s3 * k, LiveTheme.ink)
            gTimeText = Ui.numbers(Ui.medium, 19.5f * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            gLeft = Ui.text(Ui.semibold, 18 * k, LIVE_RED)
            gLeft.letterSpacing = 0.08f
            gName = Ui.text(Ui.semibold, 21 * s3 * k, LiveTheme.pg(WHITE))
            gSub = Ui.text(Ui.regular, 18 * s3 * k, LiveTheme.pg(0xFFB3B3B8.toInt()))
            gSubOn = Ui.text(Ui.regular, 18 * s3 * k, LiveTheme.inkSoft())
            makeGuideRest()
            return
        }
        gTitle = Ui.text(Ui.displaySemibold, 46 * k, LiveTheme.pg(WHITE))
        gClock = Ui.numbers(Ui.medium, 24 * k, LiveTheme.text)
        gMeta = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        gAboutPaint = TextPaint(Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0x99FFFFFF.toInt())))
        gEpisode = Ui.text(Ui.medium, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        val cs = if (compact) 0.88f else 1f     // compact rows: smaller lettering in the grid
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
        val cs = if (compact) 0.88f else 1f
        val top = LiveTheme.bgTop      // the picture fades into the page's own background
        artFadeLeft = LinearGradient(ART_X * k, 0f, (ART_X + 420) * k, 0f, top, top and 0x00FFFFFF, Shader.TileMode.CLAMP)
        artFadeDown = LinearGradient(0f, (ART_H - 150) * k, 0f, ART_H * k, top and 0x00FFFFFF, top, Shader.TileMode.CLAMP)
        artFadeTop = LinearGradient(0f, 0f, 0f, 110 * k, (top and 0x00FFFFFF) or 0xCC000000.toInt(), top and 0x00FFFFFF, Shader.TileMode.CLAMP)
        gNameOn = Ui.text(Ui.medium, 19 * cs * k, LiveTheme.text)
        gBadge = Ui.text(Ui.semibold, 16 * cs * k, LiveTheme.pg(WHITE))
        badgeRepeat = Ui.tr("REPRISE", "REPEAT")
        guideTags = LiveOptions.guideTags(context)
        badgeNew = Ui.tr("NOVO", "NEW")
        badgeLive = Ui.tr("AO VIVO", "LIVE")
        gAboutText = ""
        gAbout = null
    }

    /** Opens the guide on category `category`, the playing channel's row focused at the current time. */
    fun openGuide(category: Int) {
        if (lineup == null || lineup!!.categories.isEmpty()) return
        resumes = LiveResume.positions(context)      // where past programs were left (small: read here)
        enter(GUIDE)
        gRail = false
        gGroups = false
        gPanel.snap(0f)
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

    /** The guide on the category the playing channel came from (Live: the first time, to pick a channel). */
    fun openGuide() {
        openGuide(playCat)
    }

    /** Past programs left partway: "channel id:start" → {position, length} (LiveResume), read as the guide opens. */
    private var resumes: Map<String, LongArray> = java.util.Collections.emptyMap()

    /** Where past program `p` of `ch` was left, or null (never watched, or watched to the end). */
    private fun resumeOf(ch: Xtream.Channel?, p: Xtream.Program?): LongArray? {
        return if (ch == null || p == null) null else resumes[ch.id.toString() + ":" + p.start]
    }

    /**
     * A past program from the catch-up: left partway before, asked first (Resume from 23:10, or From the start);
     * `after` once it plays (the screen it was picked on goes).
     */
    private fun playPast(ch: Xtream.Channel, p: Xtream.Program, after: Runnable) {
        val r = resumeOf(ch, p)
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

    private fun closeGuide() {
        if (gGroups) closeGuideGroups()
        live.setPreview(false)     // the video grows back as the guide fades out
        leave(WATCH)
    }

    /** From the guide: the categories (and their channels) on the left. */
    private fun openCategories() {
        live.setPreview(false)
        enter(LIST)
        listFromGuide = true
        column = 0
        cat = gCat
        ch = 0
        chTop = 0
        keepVisible()
        aimList(true)
        announce()
    }

    private fun guideChannels(): List<Xtream.Channel> {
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
                fill.color = LiveTheme.tile
            } else {
                fill.color = if (on) 0xFFF5F5F7.toInt() else 0x1FFFFFFF
            }
            fill.shader = null
            c.drawRoundRect(r, r.height() / 2, r.height() / 2, fill)
            gChip_text!!.color = if (focused) LiveTheme.ink else if (on) 0xFF1C1C1E.toInt() else 0xD9FFFFFF.toInt()
            c.drawText(name, r.centerX() - tw / 2, r.centerY() + Ui.halfCap(gChip_text!!), gChip_text!!)
            x += cw + 14 * k
        }
    }

    private var gChip_text: Paint? = null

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

    /** Info's Follow…: what to follow from what's playing. */
    fun followPlaying() {
        val p = playingShow()
        if (p != null) followMenu(p)
    }

    /** Info's later shows: remind or record one. */
    fun laterPlaying(channel: Xtream.Channel, p: Xtream.Program) {
        laterMenu(channel, p, Runnable {
            overlay.hide()
            tune(channel)
        })
    }

    /** Moments: to that place in the show, into the catch-up when it's on now. */
    fun goToMoment(p: Xtream.Program, at: Long) {
        val channel = live.playing() ?: return
        if (live.catchup() != null) live.jump(at)
        else live.playCatchup(channel, p, at)
    }

    /** The channel's programs for the overlay (null while they load). */
    fun programsOf(channel: Xtream.Channel): List<Xtream.Program>? {
        return programs(channel)
    }

    /** The playing channel's show on now, from its start (the overlay's Start over). */
    fun startOverPlaying() {
        startOver(live.playing())
    }

    private fun programs(channel: Xtream.Channel): List<Xtream.Program>? {
        val now = System.currentTimeMillis()
        synchronized(epg) {
            val list = epg[channel.id]
            val at = epgAt[channel.id]
            val stale = at == null || !fresh(at, list, now)
            epgWanted[channel.id] = now
            val again = epgAgain[channel.id]
            if ((list == null || stale) && (again == null || now >= again) && epgPending.add(channel.id)) {
                val chan = channel
                val had = list
                epgIo.execute { loadGuide(chan, had) }
            }
            return list
        }
    }

    /**
     * A channel's guide, on a background thread: the one saved on the TV while it's fresh, else the provider's,
     * with the programs that are over kept from before (the past days picked in the settings), then saved.
     */
    private fun loadGuide(channel: Xtream.Channel, had: List<Xtream.Program>?) {
        synchronized(epg) {
            val wanted = epgWanted[channel.id]
            if (wanted == null || System.currentTimeMillis() - wanted > 3000) {     // scrolled past: asked again when seen
                epgPending.remove(channel.id)
                postInvalidate()
                return
            }
        }
        try {
            fetchGuide(channel, had)
        } catch (e: RuntimeException) {      // a reply it can't read: the row shows the channel, not "…" for good
            AppLog.w("guide " + channel.id + ": " + e)
            synchronized(epg) {
                epgPending.remove(channel.id)
                epgAt[channel.id] = System.currentTimeMillis()
                if (!epg.containsKey(channel.id)) epg[channel.id] = ArrayList()
            }
            postInvalidate()
        }
    }

    private fun fetchGuide(channel: Xtream.Channel, had: List<Xtream.Program>?) {
        val c = context
        val now = System.currentTimeMillis()
        if (channel.smart) {
            val row = LiveSmart.schedule(c, channel)
            synchronized(epg) {
                epgPending.remove(channel.id)
                epgAt[channel.id] = now
                epg[channel.id] = row
            }
            postInvalidate()
            return
        }
        var got: List<Xtream.Program>? = null
        var before: List<Xtream.Program>? = had
        var at = now
        // The full guide first, when it has this channel.
        if (LiveOptions.fullGuide(c)) {
            val full = XmltvStore.programs(c, channel.epg, guideFloor(channel, now), now + LiveOptions.daysAhead(c) * DAY)
            if (full != null && !full.isEmpty()) {
                synchronized(epg) {
                    epgPending.remove(channel.id)
                    epgAt[channel.id] = now
                    epg[channel.id] = full
                }
                postInvalidate()
                // What's followed, the series' rules and the older catch-up (perhaps the provider's, over the network) on a
                // thread of their own: on this one the next rows waited for them, about a tenth of a second each.
                afterRow {
                    LiveSeries.match(c, channel, full)
                    LiveFollow.match(c, channel, full)
                    addOlder(channel, full, now)
                }
                return
            }
        }
        if (had == null) {
            val saved = Xtream.savedGuide(c, channel.id)
            if (saved != null && fresh(saved.at, saved.programs, now)) {
                got = saved.programs
                at = saved.at
            } else if (saved != null) {
                before = saved.programs
            }
        }
        if (got == null) {
            try {
                got = keepPast(channel, before, Xtream.guide(c, channel, 12), now)
                Xtream.saveGuide(c, channel.id, got, now)
            } catch (e: IOException) {
                got = before     // the provider can't be reached: what there was, asked for again in a few minutes
                at = 0
                synchronized(epg) {
                    epgAgain[channel.id] = now + GUIDE_AGAIN
                }
            }
        }
        synchronized(epg) {
            epgPending.remove(channel.id)
            epgAt[channel.id] = at
            epg[channel.id] = got ?: ArrayList()
        }
        postInvalidate()
        val rows = got
        afterRow {      // as above: not on the rows' threads
            LiveSeries.match(c, channel, rows)
            LiveFollow.match(c, channel, rows)
        }
    }

    /**
     * A catch-up channel whose full guide stops short of its catch-up: the shows before that, from the provider's table
     * (saved like any channel's), behind what's showing already.
     */
    private fun addOlder(channel: Xtream.Channel, full: List<Xtream.Program>, now: Long) {
        val c = context
        if (!LiveOptions.catchupTable(c) || Xtream.kind(c) != Xtream.XTREAM
            || !LiveCatchup.wantsOlder(channel.archive, full[0].start, now)) return
        val saved = Xtream.savedGuide(c, channel.id)
        var older: List<Xtream.Program>? = if (saved != null && now - saved.at <= LiveOptions.guideHours(c) * HOUR) saved.programs else null
        if (older == null) {
            try {
                // What the table has stopped listing stays, as the full guide's past does.
                older = keepPast(channel, if (saved == null) null else saved.programs, Xtream.guide(c, channel, 12), now)
                Xtream.saveGuide(c, channel.id, older, now)
            } catch (e: IOException) {
                older = if (saved == null) null else saved.programs      // the provider can't be reached: what there was
            }
        }
        val joined = LiveCatchup.joinPast(older, full)
        if (joined === full) return
        AppLog.w("guide " + channel.name + ": " + (joined.size - full.size) + " older shows from the provider's table, " +
            (full[0].start - joined[0].start) / HOUR + " h further back, " + channel.archive + " days of catch-up")
        synchronized(epg) {
            if (epg[channel.id] === full) epg[channel.id] = joined
        }
        postInvalidate()
    }

    /** A new full guide is in use: every channel's programs are read again (from it). */
    /** Another playlist: its groups are others. */
    fun closeMenu() {
        if (gGroups) closeGuideGroups()
        if (mode == GUIDE) closeGuide()        // its channel full screen (the guide again when it has none)
    }

    fun guideReplaced() {
        synchronized(epg) {
            epg.clear()
            epgAt.clear()
            epgAgain.clear()
        }
        if (!query.jtrim().isEmpty()) runSearch()
        invalidate()
    }

    /**
     * Whether a guide fetched at `at` will do: not older than the hours picked, not from before this Live TV when it
     * updates on start, and with programs for at least the next hour (the short guide runs out).
     */
    private fun fresh(at: Long, list: List<Xtream.Program>?, now: Long): Boolean {
        val c = context
        if (now - at > LiveOptions.guideHours(c) * HOUR || at > now) return false
        // Nothing: perhaps only for now (the provider busy, its guide still on its way): "No guide" stayed for hours.
        if (list == null || list.isEmpty()) return now - at < GUIDE_AGAIN
        if (LiveOptions.guideOnStart(c) && at < sessionAt) return false
        return list[list.size - 1].end > now + HOUR
    }

    /** The channels whose guide couldn't be fetched, and when it may be asked for again (not at every redraw). */
    private val epgAgain: MutableMap<Int, Long> = java.util.HashMap()

    /** The new programs, after the ones from `before` that are over and still within the days kept. */
    private fun keepPast(channel: Xtream.Channel, before: List<Xtream.Program>?, fresh: List<Xtream.Program>, now: Long): MutableList<Xtream.Program> {
        val from = guideFloor(channel, now)
        val out: MutableList<Xtream.Program> = ArrayList()
        val firstNew = if (fresh.isEmpty()) Long.MAX_VALUE else fresh[0].start
        if (before != null) for (p in before) if (p.end > from && p.end <= firstNew && p.end <= now) out.add(p)
        for (p in fresh) if (p.end > from) out.add(p)
        return out
    }

    /** How far back the guide goes on `channel`: its catch-up days, or the past days kept, whichever is more. */
    private fun guideFloor(channel: Xtream.Channel, now: Long): Long {
        return now - Math.max(channel.archive, LiveOptions.pastDays(context)) * DAY
    }

    /** Whether the guide's focus is on a program that's over. */
    private fun inPast(): Boolean {
        val rows = guideChannels()
        if (gRow >= rows.size) return false
        val list = programs(rows[gRow])
        val at = programAt(list, gTime)
        return at >= 0 && list!![at].end <= System.currentTimeMillis()
    }

    private fun minutes(t: Long): Float {
        return (t - gBase) / 60_000f
    }

    /** The x of minute `m` (from gBase) with the time line where its spring is now. */
    private fun timeX(m: Float): Float {
        return (G_GRID_X + (m - gTimeOff.value) * ((G_GRID_R - G_GRID_X) / G_MINUTES)) * k
    }

    /** The top of row `row` (a fraction while gliding) with the rows where their spring is now; `rise`: coming in. */
    private fun rowY(row: Float, rise: Float): Float {
        return (G_TOP + (row - gRowsTop.value) * G_ROW_STEP) * k + rise
    }

    /** Sets the guide's springs to the focus (snap: no movement), and fades the details up for a new program. */
    private fun aimGuide(snap: Boolean) {
        val rows = guideChannels()
        gRowsTop.target = gTop.toFloat()
        gTimeOff.target = minutes(gStart)
        fRow.target = gRow.toFloat()
        fCol.target = gCol.toFloat()
        val winA = gTimeOff.target
        val winB = winA + G_MINUTES
        val list = if (gRow < rows.size) programs(rows[gRow]) else null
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
    private fun gShift(): Float {
        return if (videoRight()) 0f else GP_W * Ui.clamp(gPanel.value)
    }

    private fun drawGuide(c: Canvas, up: Long) {
        val dx = gShift() * k
        val panel = GP_W * Ui.clamp(gPanel.value) * k
        c.save()
        c.translate(dx, 0f)
        drawGuideBody(c, up)
        c.restore()
        if (gPanel.value > 0.004f) {
            if (dx == 0f) {      // over the guide: it darkens behind the groups
                fill.shader = null
                fill.color = Ui.alpha(0x99000000.toInt(), Ui.clamp(gPanel.value))
                c.drawRect(panel, 0f, w.toFloat(), h.toFloat(), fill)
            }
            drawGuideGroups(c, panel)
        }
    }

    /** The rail (Search, the channel list, Recordings, History, Settings) and the categories, sliding in at the left. */
    private fun drawGuideGroups(c: Canvas, dx: Float) {
        if (lName == null) makeListPaints()
        val x0 = dx - GP_W * k
        val a = Ui.clamp(appear.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        fill.shader = null
        fill.color = LiveTheme.railColor     // the style's: Glassio's greys, the others from their background
        c.drawRect(x0, 0f, x0 + GP_RAIL * k, h.toFloat(), fill)
        fill.color = LiveTheme.column
        c.drawRect(x0 + GP_RAIL * k, 0f, dx, h.toFloat(), fill)
        // The categories, the focused one (or the guide's, from the rail) on a tile.
        val rows = groupRows()
        val top = gGroupTop.value
        val first = Math.max(0, Math.floor(top.toDouble()).toInt())
        val last = Math.min(panelCats.size, first + rows + 2)
        groupRow(x0 + GP_RAIL * k, gGroupRow.value, top, focusRect)
        focusRect.right = dx - 24 * k
        fill.color = if (gRail) LiveTheme.surface else LiveTheme.tile
        c.drawRoundRect(focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
        for (i in first until last) {
            val cg = lineup!!.categories[panelCats[i]]
            groupRow(x0 + GP_RAIL * k, i.toFloat(), top, r)
            r.right = dx - 24 * k
            val onTile = !gRail && i == Math.round(gGroupRow.value)
            lGroup.color = if (onTile) LiveTheme.ink else LiveTheme.pg(0xE6FFFFFF.toInt())
            lNum.color = if (onTile) Ui.alpha(LiveTheme.ink, 0.6f) else LiveTheme.pg(0x80FFFFFF.toInt())
            val size = cg.channels.size.toString()
            c.drawText(size, r.right - 24 * k - lNum.measureText(size), r.centerY() + Ui.halfCap(lNum), lNum)
            textAndTag(c, nameOfCategory(cg.name), tagOfCategory(cg.name), r.left + 28 * k, r.centerY() + Ui.halfCap(lGroup), lGroup,
                r.width() - 80 * k - lNum.measureText(size))
        }
        lGroup.color = LiveTheme.pg(0xE6FFFFFF.toInt())
        lNum.color = LiveTheme.pg(0x80FFFFFF.toInt())
        drawRail(c, x0)
        c.restoreToCount(save)
    }

    /**
     * The rail: its icons in a column (Search, the channel list, Recordings, History; Settings at the foot). With the
     * focus it opens over the categories, YouTube TV's side menu: each icon with its name, the focused one on the
     * theme's tile; without it, a soft mark on none and the icons alone.
     */
    private fun drawRail(c: Canvas, x0: Float) {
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
                val was = lGroup.color
                lGroup.color = if (on) LiveTheme.ink else was      // on the focus: its ink (dark on a white one)
                lGroup.alpha = Math.round(255 * open * (if (on) 1f else 0.75f))
                c.drawText(ellipsize(names[i], lGroup, wide - (GP_RAIL + 30) * k), x0 + (GP_RAIL - 4) * k, cy + Ui.halfCap(lGroup), lGroup)
                lGroup.color = was
            }
        }
    }

    /** Rail item `i`'s middle (a fraction while gliding): the first four from the top, Settings at the foot. */
    private fun railY(i: Float): Float {
        if (i <= 4) return (260 + i * 100) * k
        return (660 + (i - 4) * 340) * k
    }

    /** ◀ in the guide (or Back before anything plays): the rail and the categories beside it, the focus on the guide's category. */
    private fun openGuideGroups() {
        panelCats.clear()
        for (i in 0 until lineup!!.categories.size) {
            val cg = lineup!!.categories[i]
            if (cg !== search && cg !== recordings) panelCats.add(i)
        }
        if (panelCats.isEmpty()) return
        gGroups = true
        gRail = false
        gGroupIdx = Math.max(0, panelCats.indexOf(gCat))
        gGroupTopI = scroll(gGroupIdx, Math.max(0, gGroupIdx - groupRows() / 2), groupRows(), panelCats.size)
        gGroupRow.snap(gGroupIdx.toFloat())
        gGroupTop.snap(gGroupTopI.toFloat())
        gPanel.target = 1f
        live.shiftPreview(if (videoRight()) 0f else GP_W)       // the window moves over with the guide (TiviMate's)
        LiveSpeech.say(this, lineup!!.categories[gCat].name)
        invalidate()
    }

    private fun closeGuideGroups() {
        gRail = false
        gGroups = false
        gPanel.target = 0f
        live.shiftPreview(0f)
        invalidate()
    }

    /** Keys with the guide's groups beside it. */
    private fun guideGroupsKey(code: Int) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                val d = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else if (code == KeyEvent.KEYCODE_DPAD_DOWN) 1
                else if (code == KeyEvent.KEYCODE_CHANNEL_UP) -groupRows() else groupRows()
                if (gRail) {
                    gRailIdx = Math.max(0, Math.min(RAIL_ICONS.size - 1, gRailIdx + (if (d > 0) 1 else -1)))
                } else {
                    gGroupIdx = Math.max(0, Math.min(panelCats.size - 1, gGroupIdx + d))
                    useGuideCategory(panelCats[gGroupIdx])
                    gGroupTopI = scroll(gGroupIdx, gGroupTopI, groupRows(), panelCats.size)
                    gGroupRow.target = gGroupIdx.toFloat()
                    gGroupTop.target = gGroupTopI.toFloat()
                    LiveSpeech.say(this, lineup!!.categories[gCat].name)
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
                        0 -> openHome()
                        1 -> openSearch()
                        2 -> openList()
                        3 -> openRecordings()
                        4 -> openHistory()
                        else -> openSettings()
                    }
                }
            }
        }
        invalidate()
    }

    /** The guide on category `index` (from its groups): its rows from the top, the playing channel's if it has it. */
    private fun useGuideCategory(index: Int) {
        gFilter = F_ALL
        gFiltered = null
        gChips = false
        gHead = 0
        gCat = index
        val rows = guideChannels()
        val playing = live.playing()
        gRow = 0
        var i = 0
        while (playing != null && i < rows.size) {
            if (rows[i].id == playing.id) gRow = i
            i++
        }
        gTop = scroll(gRow, 0, G_ROWS, rows.size)
        val now = System.currentTimeMillis()
        if (gTime < now) gTime = now
        aimGuide(true)
    }

    /**
     * ◀ held in the guide: into the row's catch-up, on the program before the one on now (◀ ▶ then go through the
     * past; Back comes back to now).
     */
    /** Channels whose past was asked of the provider for the catch-up (once each). */
    private val pastAsked: MutableSet<Int> = java.util.HashSet()

    private fun enterGuideCatchup() {
        val rows = guideChannels()
        if (gRow >= rows.size) return
        val channel = rows[gRow]
        if (channel.archive <= 0) {
            flash(Ui.tr("Este canal não tem reprise", "This channel has no catch-up"))
            return
        }
        val list = programs(channel)
        val now = System.currentTimeMillis()
        val at = programAt(list, now)
        val p = if (list != null && at > 0) list[at - 1] else null
        if (p == null && list != null && !pastAsked.contains(channel.id)) {
            // The guide in use has nothing before now (a full guide often starts today): the provider's own, once.
            pastAsked.add(channel.id)
            flash(Ui.tr("Carregando a reprise…", "Loading the catch-up…"))
            val c = context
            val had: List<Xtream.Program> = list
            epgIo.execute {
                val past: List<Xtream.Program> = try {
                    Xtream.guide(c, channel, 12)
                } catch (e: IOException) {
                    post {        // asked for again the next time ◀ is held
                        pastAsked.remove(channel.id)
                        flash(Ui.tr("Não deu para carregar a reprise. Tente de novo.", "Couldn't load the catch-up. Try again."))
                    }
                    return@execute
                } catch (e: RuntimeException) {
                    post {        // asked for again the next time ◀ is held
                        pastAsked.remove(channel.id)
                        flash(Ui.tr("Não deu para carregar a reprise. Tente de novo.", "Couldn't load the catch-up. Try again."))
                    }
                    return@execute
                }
                val merged: MutableList<Xtream.Program> = ArrayList()
                val first = if (had.isEmpty()) Long.MAX_VALUE else had[0].start
                for (q in past) if (q.end <= first && q.end <= now) merged.add(q)
                merged.addAll(had)
                post {
                    synchronized(epg) {
                        if (epg[channel.id] === had) epg[channel.id] = merged
                    }
                    val now2 = guideChannels()
                    if (mode == GUIDE && gRow < now2.size && now2[gRow].id == channel.id) enterGuideCatchup()
                    invalidate()
                }
            }
            return
        }
        if (p == null || !replayable(channel, p, now)) {
            flash(Ui.tr("Nada na reprise ainda", "Nothing in the catch-up yet"))
            return
        }
        gCol = 1
        gTime = p.start
        guideMoved()
        flash(Ui.tr("Reprise: ◀ ▶ entre os programas, Voltar para agora", "Catch-up: ◀ ▶ through the shows, Back for now"))
    }

    /** ◀ in the guide: in the past (catch-up), at once and held repeating; else held, into the catch-up. */
    private fun guideLeft(e: KeyEvent, down: Boolean): Boolean {
        // Still held after it went into the catch-up: the rest of that press does nothing (not on into older shows).
        if (pressCode == KeyEvent.KEYCODE_DPAD_LEFT && pressLong) {
            if (!down) {
                pressCode = -1
                pressLong = false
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
                pressCode = KeyEvent.KEYCODE_DPAD_LEFT
                pressLong = false
            } else if (pressCode == KeyEvent.KEYCODE_DPAD_LEFT && !pressLong) {
                pressLong = true
                enterGuideCatchup()
                invalidate()
            }
            return true
        }
        val act = pressCode == KeyEvent.KEYCODE_DPAD_LEFT && !pressLong && !e.isCanceled
        pressCode = -1
        pressLong = false
        if (act) {
            guideKey(KeyEvent.KEYCODE_DPAD_LEFT)
            invalidate()
        }
        return true
    }

    private fun drawGuideBody(c: Canvas, up: Long) {
        if (gTitle == null) makeGuidePaints()
        val now = System.currentTimeMillis()
        postInvalidateDelayed(60_000 - now % 60_000)   // the clock and the "now" line move on
        aimGuide(false)    // the focused row's programs may have just arrived
        refreshMarks()
        val a = Ui.clamp(appear.value)
        val rise = (1 - a) * (1 - a) * 70 * k
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        // Dark everywhere but the preview window, where the video shows through.
        preview.set(P_X * k, P_Y * k, (P_X + P_W) * k, (P_Y + P_H) * k)
        val resting = guideChannels()
        live.aimPreview(if (!gGroups && closingTo < 0 && gRow < resting.size) resting[gRow] else null, preview)
        c.save()
        if (LiveTheme.cinema()) {       // its corners as round as the home screen's pictures
            previewHole.rewind()
            previewHole.addRoundRect(preview, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), android.graphics.Path.Direction.CW)
            c.clipOutPath(previewHole)
        } else {
            c.clipOutRect(preview)
        }
        LiveTheme.background(c, w, h, 1f)
        c.restore()
        val rows = guideChannels()
        val focus = if (gRow < rows.size) rows[gRow] else null
        val fp = if (focus == null) null else programs(focus)
        val fi = programAt(fp, if (gCol == 1) gTime else now)
        drawGuideInfo(c, focus, if (fi >= 0) fp!![fi] else null, fp == null, now)
        drawGuideStatus(c)
        drawPreviewFrame(c, now)
        c.translate(0f, rise)
        // The time line.
        val view = gTimeOff.value
        val from = gBase + (Math.floor((view / 30).toDouble()) * HALF_HOUR).toLong()
        val to = gBase + ((view + G_MINUTES) * 60_000L).toLong()
        c.save()
        c.clipRect(G_GRID_X * k, 0f, w.toFloat(), h.toFloat())
        var t = from
        while (t < to) {
            c.drawText(Ui.time(t), timeX(minutes(t)) + 4 * k, G_TIMES_BASE * k, gTimeText)
            t += HALF_HOUR
        }
        c.restore()
        val c3 = LiveTheme.cinema()
        // The day over the channels (the hour too when it fits), then two buttons: the categories, a time to go to.
        val bcy = (G_TIMES_BASE - 9) * k
        val b2 = (G_COL_R - 20) * k
        val b1 = b2 - 50 * k
        // The day on screen: the time line's (another day once moved there), the hour only for today.
        val shown = gBase + (view * 60_000L).toLong()
        val day = dayShort.format(java.util.Date(shown))
        val today = day == dayShort.format(java.util.Date(now))
        val withTime = if (today) day + "  " + Ui.time(now) else day
        val roomDay = b1 - 26 * k - G_LOGO_X * k
        if (c3 && gHead == 0) {     // over the channels: where you are; another day when the hours have moved there
            val cat = if (gFilter != F_ALL) filterName(gFilter)
            else if (lineup == null || gCat >= lineup!!.categories.size) "" else nameOfCategory(lineup!!.categories[gCat].name)
            val back = "  ·  ◀ " + Ui.tr("Categorias", "Categories")
            val colW = (G_COL_R - G_LOGO_X) * k
            val head = if (!today) day else ellipsize(cat, gClock, Math.max(60 * k, colW - gClock.measureText(back))) + back
            c.drawText(ellipsize(head, gClock, colW), G_LOGO_X * k, G_TIMES_BASE * k, gClock)
        } else {
            if (!c3) c.drawText(ellipsize(if (gClock.measureText(withTime) <= roomDay) withTime else day, gClock, roomDay), G_LOGO_X * k, G_TIMES_BASE * k, gClock)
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
        if (col < 0.99f && !c3) {      // the channels' column has the focus: a red tile on the row
            focusRect.set((G_LOGO_X - 14) * k, fy, G_COL_R * k, fy + G_ROW_H * k)
            fill.shader = null
            fill.color = Ui.alpha(LiveTheme.tile, (1 - col) * away)
            c.drawRoundRect(focusRect, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
        }
        val first = Math.max(0, Math.floor(gRowsTop.value.toDouble()).toInt())
        val last = Math.min(rows.size, first + G_ROWS + 2)
        val playing = live.playing()
        if (bigLogos) sameTag(rows)
        for (r in first until last) {
            val channel = rows[r]
            val y = rowY(r.toFloat(), 0f)
            val cy = y + G_ROW_H / 2 * k
            val onTile = if (r == gRow) 1 - col else 0f
            if (c3) {
                drawGuideChannelGlassio3(c, channel, y, onTile * away, playing)
                drawRowCells(c, channel, y, now, false)
                continue
            }
            // The logo, and the channel's number and name small under it, both centered in the column (a long name is
            // cut at its end: the number always shows).
            val left = G_LOGO_X * k
            var right = (G_COL_R - G_MARKS_W) * k
            var mid = (left + right) / 2
            val atLeft = LiveOptions.guideLogosLeft(context)
            cell.set(left + 8 * k, y + 5 * k, right - 8 * k, y + (G_ROW_H - (if (compact) 23 else 28)) * k)
            drawLogoBare(c, channel, cell, 1f, onTile > 0.5f && LiveTheme.lightFocus(), atLeft)
            val np = if (r == gRow) gNameOn else gName
            np.color = if (r == gRow) LiveTheme.onTile(LiveTheme.text, onTile) else LiveTheme.pg(0xB3FFFFFF.toInt())
            val nm = nameOf(channel)
            val label = if (channel.num > 0) channel.num.toString() + "  " + nm else nm
            val tag = tagOf(channel)
            val badge = badgeOf(channel)!!
            val tail = !tag.isEmpty() || !badge.isEmpty()
            // The country tag at the column's bottom right, then its resolution badge at the end, under the marks; the
            // name keeps clear of them.
            val base = y + (G_ROW_H - (if (compact) 7 else 9)) * k
            var tagTop = y + G_ROW_H * k
            if (tail) {
                LiveCountry.label(np, tagPaint)
                val end = (G_COL_R - 4) * k
                var start = end
                if (!badge.isEmpty()) start = end - (LiveBadge.width(badge, np, k) - 12 * k)
                if (!tag.isEmpty()) start -= LiveCountry.tagWidth(tag, np, tagPaint, k) - (if (badge.isEmpty()) 12 * k else 0f)
                val bx = if (tag.isEmpty()) start else LiveCountry.drawTag(c, tag, start, base, np, tagPaint, k) + 12 * k
                if (!badge.isEmpty()) LiveBadge.drawInline(c, badge, bx, base, np, k)
                tagTop = LiveCountry.tagTop(np, base, k)
                right = Math.min(right, start - 8 * k)
                mid = (left + right) / 2
            }
            val room = right - left - 8 * k
            val tw = textAndTagWidth(label, "", np, room)
            textAndTag(c, label, "", if (atLeft) left + 8 * k else mid - tw / 2, base, np, room)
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
                drawPlayMark(c, mx, my, 10 * k * ms, LiveTheme.onTile(LiveTheme.text, onTile))
                my += gap
            }
            if (channel.archive > 0) {
                drawReplay(c, mx, my, 10 * k * ms, LiveTheme.onTile(LiveTheme.pg(0xCCFFFFFF.toInt()), onTile))
                my += gap
            }
            if (Xtream.isFavorite(lineup, channel.id)) drawHeart(c, mx, my, 17 * k * ms, LIVE_RED)
            drawRowCells(c, channel, y, now, false)
        }
        // The programs' focus: one white tile gliding along the row and between rows, a little bigger, raised.
        if (col > 0.01f) {
            val x1 = Math.max(G_GRID_X * k, timeX(fA.value))
            val x2 = Math.min(G_GRID_R * k, timeX(fB.value)) - (if (c3) 9 else 6) * k
            focusRect.set(x1, fy, Math.max(x1 + 12 * k, x2), fy + G_ROW_H * k)
            fill.shader = null
            fill.color = Ui.alpha(if (softFocus) SOFT else LiveTheme.tile, col * away)
            if (LiveTheme.cinema() && gHead == 0) {     // lifted off the page, as a card on the home screen
                focusRect.inset(-3 * k, -3 * k)
                if (liftPaint == null) {
                    liftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    liftPaint!!.color = 0xFF000000.toInt()
                    liftPaint!!.setShadowLayer(26 * k, 0f, 10 * k, 0xA6000000.toInt())
                }
                c.drawRoundRect(focusRect, 15 * k * LiveTheme.rounding(), 15 * k * LiveTheme.rounding(), liftPaint!!)
                fill.color = Ui.alpha(if (softFocus) SOFT else LiveTheme.tile, col * away)
            }
            val focusR = if (c3) 15 * k * LiveTheme.rounding() else 10 * k * LiveTheme.round
            c.drawRoundRect(focusRect, focusR, focusR, fill)
            if (softFocus) drawOutline(c, focusRect, focusR, col * away)
            if (col > 0.5f && gHead == 0) {    // the titles again over the red (where it covers them)
                c.save()
                c.clipRect(focusRect)
                val r0 = Math.max(first, Math.floor(fRow.value.toDouble()).toInt())
                val r1 = Math.min(last - 1, Math.ceil(fRow.value.toDouble()).toInt())
                for (r in r0..r1) drawRowCells(c, rows[r], rowY(r.toFloat(), 0f), now, true)
                c.restore()
            }
        }
        c.restore()
        // The "now" line last, in front of the programs and the focus, its dot in the time line.
        val nowX = timeX(minutes(now))
        if (nowX >= G_GRID_X * k && nowX <= G_GRID_R * k) {
            fill.shader = null
            fill.color = LIVE_RED
            c.drawRect(nowX - 1.25f * k, (G_TIMES_BASE + 17) * k, nowX + 1.25f * k, h.toFloat(), fill)
            if (c3) {       // the line alone
                c.restoreToCount(save)
                for (r in gTop + G_ROWS + 1 until Math.min(rows.size, gTop + G_ROWS + 1 + G_AHEAD)) programs(rows[r])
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
        for (r in gTop + G_ROWS + 1 until Math.min(rows.size, gTop + G_ROWS + 1 + G_AHEAD)) programs(rows[r])
    }

    /** Glassio 3's channel: a dark card, the number and name on a line; under them its country and what's special about it. */
    private fun drawGuideChannelGlassio3(c: Canvas, channel: Xtream.Channel, y: Float, onTile: Float, playing: Xtream.Channel?) {
        cell.set(G_LOGO_X * k, y, G_COL_R * k, y + G_ROW_H * k)
        fill.shader = null
        val rr = 15 * k * LiveTheme.rounding()
        fill.color = LiveTheme.cellPast
        c.drawRoundRect(cell, rr, rr, fill)
        if (onTile > 0.01f && softFocus) {
            drawSoft(c, cell, rr, onTile)
            drawOutline(c, cell, rr, onTile)
        } else if (onTile > 0.01f) {
            fill.color = Ui.alpha(LiveTheme.tile, onTile)
            c.drawRoundRect(cell, rr, rr, fill)
        }
        val on = onTile > 0.5f && !softFocus
        if (bigLogos) {
            drawChannelBig(c, channel, on, playing)
            return
        }
        val ink = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
        val sub = if (on) LiveTheme.inkSoft() else 0xFFB3B3B8.toInt()
        val tag = tagOf(channel)
        val badge = badgeOf(channel)!!
        val isPlaying = playing != null && playing.id == channel.id
        val fav = Xtream.isFavorite(lineup, channel.id)
        val second = !tag.isEmpty() || !badge.isEmpty() || isPlaying || fav || channel.archive > 0
        var x = cell.left + 18 * k
        val right = cell.right - 15 * k
        val cy = cell.centerY()
        val base = if (second) cy - 3 * k else cy + Ui.halfCap(gName)
        val mark = LiveOptions.channelMark(context)
        if (mark != LiveOptions.MARK_NUMBER) {
            markBox.set(cell.left + 12 * k, cy - 30 * k, cell.left + 96 * k, cy + 30 * k)
            drawLogoBare(c, channel, markBox, 1f, on, false)      // its badge: after the country, under the name
            x = markBox.right + 12 * k
        }
        val num = if (channel.num > 0 && mark != LiveOptions.MARK_LOGO) channel.num.toString() else ""
        gSub.color = sub
        c.drawText(num, x, base, gSub)
        val nx = if (num.isEmpty()) x else x + gSub.measureText(num) + 12 * k
        gName.color = ink
        c.drawText(ellipsize(nameOf(channel), gName, right - nx), nx, base, gName)
        gSub.color = LiveTheme.pg(0xFFB3B3B8.toInt())
        if (!second) return
        val my = cy + 21 * k
        var mx = x
        if (!tag.isEmpty()) {
            LiveCountry.label(gSub, tagPaint)
            mx = LiveCountry.drawTag(c, tag, x, my + 7 * k, gSub, tagPaint, k) + 12 * k
        }
        if (!badge.isEmpty()) mx = LiveBadge.drawInline(c, badge, mx, my + 7 * k, gSub, k) + 12 * k
        if (isPlaying) {
            drawPlayMark(c, mx + 8 * k, my, 9 * k, ink)
            mx += 28 * k
        }
        if (channel.archive > 0) {
            drawReplay(c, mx + 8 * k, my, 9 * k, sub)
            mx += 28 * k
        }
        if (fav) drawHeart(c, mx + 8 * k, my, 15 * k, accent(on))
    }

    private val markBox = RectF()

    /** The channel with its logo large on an even plate, its name beside it (two lines), its number and the rest under. */
    private fun drawChannelBig(c: Canvas, channel: Xtream.Channel, on: Boolean, playing: Xtream.Channel?) {
        val cy = cell.centerY()
        val half = Math.min(36 * k, cell.height() / 2 - 5 * k)
        markBox.set(cell.left + 8 * k, cy - half, cell.left + 128 * k, cy + half)
        val b = logo(channel.logo)
        val pr = 11 * k * LiveTheme.rounding()
        fill.shader = null
        fill.color = if (b != null && LiveLogos.isDark(b)) 0xFFE8E8ED.toInt() else 0xFF28282D.toInt()
        c.drawRoundRect(markBox, pr, pr, fill)
        if (b != null) {
            val pad = 7 * k
            val s = Math.min((markBox.width() - 2 * pad) / b.width, (markBox.height() - 2 * pad) / b.height)
            val dw = b.width * s
            val dh = b.height * s
            logoRect.set(markBox.centerX() - dw / 2, cy - dh / 2, markBox.centerX() + dw / 2, cy + dh / 2)
            fill.color = LiveTheme.pg(0xFFFFFFFF.toInt())
            c.drawBitmap(b, null, logoRect, fill)
        } else {
            drawLogoBare(c, channel, markBox, 1f, false, false)      // another source's, else its letters
        }
        val ink = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
        val sub = if (on) LiveTheme.inkSoft() else 0xFFB3B3B8.toInt()
        val x = markBox.right + 12 * k
        val room = cell.right - 10 * k - x
        val l = linesOf(channel, room)
        val two = !l[2].isEmpty()
        gNameBig.color = ink
        val tag = if (oneTag) "" else tagOf(channel)
        val badge = badgeOf(channel)!!
        val numbered = channel.num > 0 && LiveOptions.channelMark(context) != LiveOptions.MARK_LOGO
        val under = numbered || !tag.isEmpty() || !badge.isEmpty() || channel.archive > 0 || Xtream.isFavorite(lineup, channel.id)
            || playing != null && playing.id == channel.id
        val step = gNameBig.textSize * 1.2f
        val base = cy + Ui.halfCap(gNameBig) - ((if (two) 1 else 0) + (if (under) 1 else 0)) * step / 2
        c.drawText(l[1], x, base, gNameBig)
        if (two) c.drawText(l[2], x, base + step, gNameBig)
        val my = base + (if (two) 2 else 1) * step + 3 * k
        var mx = x
        val end = cell.right - 8 * k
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
            LiveCountry.label(gSub, tagPaint)
            if (mx + LiveCountry.tagWidth(tag, gSub, tagPaint, k) < end) mx = LiveCountry.drawTag(c, tag, mx, my, gSub, tagPaint, k) + 8 * k
        }
        if (!badge.isEmpty() && mx + LiveBadge.width(badge, gSub, k) < end) mx = LiveBadge.drawInline(c, badge, mx, my, gSub, k) + 8 * k
        if (playing != null && playing.id == channel.id && mx + 20 * k < end) {
            drawPlayMark(c, mx + 8 * k, mid, 8 * k, ink)
            mx += 26 * k
        }
        if (channel.archive > 0 && mx + 20 * k < end) {
            drawReplay(c, mx + 8 * k, mid, 8 * k, sub)
            mx += 26 * k
        }
        if (Xtream.isFavorite(lineup, channel.id) && mx + 20 * k < end) drawHeart(c, mx + 8 * k, mid, 14 * k, accent(on))
    }

    /** Glassio 3's programme: its title, under it its times and what kind it is; a recording's dot and the bell at the title's end. */
    private fun drawTileGlassio3(c: Canvas, title: String?, p: Xtream.Program?, ink: Boolean, color: Int, indent: Float, tag: Int, score: String?, rec: Boolean, bell: Boolean) {
        var ink = ink
        if (!ink) {
            fill.shader = null
            fill.color = color
            c.drawRoundRect(cell, 15 * k * LiveTheme.rounding(), 15 * k * LiveTheme.rounding(), fill)
        }
        val x = cell.left + 21 * k + indent
        val room = cell.right - 15 * k - x
        if (room < 24 * k) return
        val over = ink       // over the focus (its long title moves), whose colours may be the plain ones
        if (softFocus) ink = false
        val tp = if (ink) gCellOn else gCell
        val sp = if (ink) gSubOn else gSub
        if (p == null) {
            c.drawText(ellipsize(title, tp, room), x, cell.centerY() + Ui.halfCap(tp), tp)
            return
        }
        val marks = (if (rec) 22 * k else 0f) + (if (bell) 28 * k else 0f)
        val titleRoom = if (room - marks > 70 * k) room - marks else room
        val base = cell.centerY() - 5 * k
        val fits = tp.breakText(title!!, true, titleRoom, null)
        if (fits < Math.min(title.length, 3)) return
        val tw: Float
        if (over && fits < title.length && cell.contains(focusRect.centerX(), focusRect.centerY())) {
            cellMarquee.draw(c, title, x, base, titleRoom, tp, k)
            tw = titleRoom
        } else {
            val shown = ellipsize(title, tp, titleRoom)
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
            if (bell) Symbols.draw(context, c, "bell", tx + 9 * k, mid, 19 * k, if (ink) LiveTheme.ink else LiveTheme.pg(0xCCFFFFFF.toInt()))
        }
        val kind = score ?: LiveTags.text(tag)
        var times = Ui.time(p.start) + " – " + Ui.time(p.end)
        val line = cell.centerY() + 22 * k
        if (kind == null) {
            c.drawText(ellipsize(times, sp, room), x, line, sp)
            return
        }
        // Its badge after the times; on a narrow tile first, with the start beside it: it's what would be cut off.
        val bw = gBadge.measureText(kind) + 14 * k
        val tx = sp.measureText(times)
        val mid = line - Ui.halfCap(sp)
        val fits2 = tx + 10 * k + bw <= room
        if (!fits2) times = Ui.time(p.start)
        if (fits2) c.drawText(times, x, line, sp)
        val bx = if (fits2) x + tx + 10 * k else x
        if (bw <= room) {
            badgeRect.set(bx, mid - 12 * k, bx + bw, mid + 12 * k)
            fill.shader = null
            val quiet = tag != 1 && tag != 2 && tag != 4 && tag != LiveTags.PREMIERE_TAG && tag != LiveTags.FINALE_TAG      // a repeat, a match that's over: grey, on the focus's white too
            fill.color = if (tag == LiveTags.PREMIERE_TAG || tag == LiveTags.FINALE_TAG) TAG_FIRST else if (!quiet) accent(ink) else if (ink) 0x26000000 else LiveTheme.pg(0x59FFFFFF)
            c.drawRoundRect(badgeRect, 5 * k, 5 * k, fill)
            gBadge.color = if (tag == LiveTags.PREMIERE_TAG || tag == LiveTags.FINALE_TAG) LiveTheme.pg(WHITE) else if (quiet && ink) LiveTheme.ink else if (!quiet && ink && LiveTheme.redFocus()) LiveTheme.tile else LiveTheme.pg(WHITE)
            c.drawText(kind, bx + 7 * k, mid + Ui.halfCap(gBadge), gBadge)
            gBadge.color = LiveTheme.pg(WHITE)
        }
        if (!fits2 && room - bw - 10 * k >= 40 * k) c.drawText(ellipsize(times, sp, room - bw - 10 * k), x + bw + 10 * k, line, sp)
    }

    /** A row whose guide is on its way: its half hours, with bars where the titles will be. */
    private fun drawGreyRow(c: Canvas, y: Float, ink: Boolean) {
        if (ink) return
        val rr = if (LiveTheme.cinema()) 15 * k * LiveTheme.rounding() else tileRadius()
        val gridL = G_GRID_X * k
        val gridR = G_GRID_R * k
        val m0 = gTimeOff.value
        val gap = (if (LiveTheme.cinema()) 9 else 4) * k
        fill.shader = null
        var m = Math.floor((m0 / 60).toDouble()).toFloat() * 60 - 60
        while (true) {
            m += 60
            if (!(m < m0 + G_MINUTES)) break
            val x1 = Math.max(gridL, timeX(m))
            val x2 = Math.min(gridR, timeX(m + 60)) - gap
            if (x2 - x1 < 40 * k) continue
            fill.color = LiveTheme.cellLater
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
        val rr = if (LiveTheme.cinema()) 15 * k * LiveTheme.rounding() else tileRadius()
        val x = cell.left + 21 * k
        val `in` = k
        val dark = ink && !softFocus
        if (!ink) c.drawRoundRect(cell.left + `in`, cell.top + `in`, cell.right - `in`, cell.bottom - `in`, rr, rr, dashes)
        val tp = if (dark) gCellOn else gCell
        val sp = if (dark) gSubOn else gSub
        val a = tp.alpha
        if (!ink) tp.alpha = Math.round(a * 0.65f)
        c.drawText(Ui.tr("Sem guia para este canal", "No guide for this channel"), x, cell.centerY() - 5 * k, tp)
        tp.alpha = a
        c.drawText(Ui.tr("OK para assistir", "OK to watch"), x, cell.centerY() + 22 * k, sp)
    }

    /** A row's programs: the tiles and their titles (`ink`: only the titles, dark, for under the focus). */
    private fun drawRowCells(c: Canvas, channel: Xtream.Channel, y: Float, now: Long, ink: Boolean) {
        val gridL = G_GRID_X * k
        val gridR = G_GRID_R * k
        val y2 = y + G_ROW_H * k
        val list = programs(channel)
        if (list == null || list.isEmpty()) {
            // Still loading, or no guide for this channel: one tile with its name.
            cell.set(gridL, y, gridR - 4 * k, y2)
            if (greyRows) {
                if (list == null) drawGreyRow(c, y, ink)
                else drawNoGuide(c, ink)
                return
            }
            drawTile(c, if (list == null) "…" else channel.name, null, ink, LiveTheme.cellLater, 0f, 0, null, false, false)
            return
        }
        val m0 = gTimeOff.value
        val m1 = m0 + G_MINUTES
        for (i in 0 until list.size) {
            val p = list[i]
            val a = minutes(p.start)
            val b = minutes(p.end)
            if (b <= m0 || a >= m1) continue
            val x1 = Math.max(gridL, timeX(a))
            val x2 = Math.min(gridR, timeX(b)) - (if (LiveTheme.cinema()) 9 else 4) * k
            if (x2 - x1 < 6 * k) continue
            cell.set(x1, y, x2, y2)
            val text = if (p.title.isEmpty()) channel.name else p.title
            var tag = LiveTags.tag(p, guideTags)
            val score = scoreTag(p)     // a followed team's match: its score instead of the tag
            if (score != null) tag = if (score.startsWith("FT")) 5 else 4
            if (p.end > now) {
                val key = channel.id.toString() + ":" + p.start
                drawTile(c, text, p, ink, if (p.start <= now) LiveTheme.cellNow else LiveTheme.cellLater, 0f, tag, score,
                    recorded.contains(key), reminded.contains(key))
                continue
            }
            // Over: in the catch-up (it plays), as bright as later ones with the replay mark in the theme's color;
            // gone, darker.
            val replay = replayable(channel, p, now)
            val mark = replay && x2 - x1 > 70 * k
            drawTile(c, text, p, ink, if (replay) LiveTheme.cellLater else LiveTheme.cellPast, if (mark) 30 * k else 0f, if (tag == 1) 0 else tag, score, false, false)
            if (mark) drawReplay(c, cell.left + 26 * k, if (LiveTheme.cinema()) cell.centerY() - 12 * k else if (!p.sub.isEmpty()) cell.centerY() - 14 * k else cell.centerY(), 12 * k,
                if (ink) LiveTheme.ink else LiveTheme.text)
        }
    }

    /**
     * The program's badge (LIVE, else NEW: YouTube TV's), its left edge at x and centered on y; how much room it
     * takes. It's drawn with the tile (drawCell, right after the tile itself), so it shows over the focus too.
     */
    private fun drawBadge(c: Canvas, p: Xtream.Program, x: Float, y: Float, ink: Boolean): Float {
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

    private fun drawPendingBadge(c: Canvas) {
        if (pendingBadge == 0) return
        fill.shader = null
        fill.color = if (pendingBadge == 2) LIVE_RED else if (pendingBadge == 3) TAG_FIRST else newTag()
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
            fill.color = color
            c.drawRoundRect(cell, tileRadius(), tileRadius(), fill)
            if (LiveTheme.rim != 0) {       // glass: a light edge
                if (rimPaint == null) {
                    rimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                    rimPaint!!.style = Paint.Style.STROKE
                }
                rimPaint!!.strokeWidth = 1.5f * k
                LiveTheme.drawRim(c, cell, 5 * k * LiveTheme.round, rimPaint!!)
            }
        }
        val x = cell.left + 16 * k + indent
        val room = cell.right - 12 * k - x
        if (room < 24 * k) return
        val tp = if (ink) gCellOn else gCell
        val rs = cell.height() / (80 * k)       // the row's size against the comfortable one
        val sub = if (p == null) "" else p.sub
        val two = !sub.isEmpty() && cell.height() >= 56 * k
        val base = if (two) cell.centerY() - 5 * k * rs else cell.centerY() + Ui.halfCap(tp)
        // The tags' room: kept only when the title still has a fair share.
        val tagText = score ?: LiveTags.text(tag)
        val tagW = if (tagText == null) 0f else gBadge.measureText(tagText) + 14 * k
        var tagsW = (if (tagText == null) 0f else tagW + 10 * k) + (if (rec) 22 * k else 0f) + (if (bell) 28 * k else 0f)
        if (room - tagsW < 70 * k) tagsW = 0f
        val titleRoom = room - tagsW
        val fits = tp.breakText(title!!, true, titleRoom, null)
        if (fits < Math.min(title.length, 3)) return     // too narrow for a name: blank, not a lone "…"
        val tw: Float
        if (ink && fits < title.length && cell.contains(focusRect.centerX(), focusRect.centerY())) {
            cellMarquee.draw(c, title, x, base, titleRoom, tp, k)
            tw = titleRoom
        } else {
            val shown = ellipsize(title, tp, titleRoom)
            c.drawText(shown, x, base, tp)
            tw = tp.measureText(shown)
        }
        if (tagsW > 0) {
            var tx = x + tw + 10 * k
            val mid = base - Ui.halfCap(tp)
            if (tagText != null) {
                badgeRect.set(tx, mid - 12 * k * Math.min(1f, rs + 0.1f), tx + tagW, mid + 12 * k * Math.min(1f, rs + 0.1f))
                fill.shader = null
                fill.color = if (tag == 1 || tag == 4) LIVE_RED else if (tag == 2) newTag() else if (tag >= LiveTags.PREMIERE_TAG) TAG_FIRST else if (LiveTheme.cinema()) LiveTheme.pg(0x59FFFFFF) else TAG_REPEAT
                c.drawRoundRect(badgeRect, 5 * k, 5 * k, fill)
                c.drawText(tagText, tx + 7 * k, mid + Ui.halfCap(gBadge), gBadge)
                tx += tagW + 10 * k
            }
            if (rec) {
                fill.shader = null
                fill.color = LIVE_RED
                c.drawCircle(tx + 7 * k, mid, 7 * k, fill)
                tx += 22 * k
            }
            if (bell) Symbols.draw(context, c, "bell", tx + 9 * k, mid, 19 * k, if (ink) LiveTheme.ink else LiveTheme.pg(0xCCFFFFFF.toInt()))
        }
        if (two) {      // the episode: its season and number on a small chip, then its title
            val sp = if (ink) gSubOn else gSub
            val ep = LiveEpisode.of(context, p, false, null)      // TMDB's numbers only when known
            val sx = cell.left + 16 * k
            val sy = cell.centerY() + 25 * k * rs
            if (ep != null) LiveEpisode.draw(c, ep, sx, sy, sp, room + indent, k)
            else c.drawText(ellipsize(sub, sp, room + indent), sx, sy, sp)
        }
    }

    /** A program tile's corners. */
    private fun tileRadius(): Float {
        return if (LiveTheme.cinema()) 12 * k else 5 * k * LiveTheme.round
    }

    private var goalTeam: String? = ""
    private var goalLine: String? = ""
    private var goalAt: Long = 0
    private var goalBig: Paint? = null
    private var goalSmall: Paint? = null
    /** What OK does while the card's up (going to the match, skipping a break), and its line; null for nothing. */
    private var goalAct: Runnable? = null
    private var goalOffer: String? = null
    /** OK went to the card: its release isn't anything else's press. */
    private var goalPressed = false

    /** A goal in a followed team's match (Goal alerts): a card at the top right for a few seconds. */
    fun goal(team: String?, line: String?) {
        card(Ui.tr("GOL!  ", "GOAL!  ") + team, line)
    }

    /** A card at the top right for a few seconds: a goal, a recording that failed. */
    fun card(head: String?, line: String?) {
        card(head, line, null)
    }

    /** The same; with `to`, it stays longer and OK goes to that channel. */
    fun card(head: String?, line: String?, to: Xtream.Channel?) {
        card(head, line, if (to == null) null else Ui.tr("OK para assistir", "OK to watch") + "  ·  " + nameWithCountry(to), if (to == null) null else Runnable { tune(to) })
    }

    /** A card whose OK does `act` (said by `offer`) while it's up, for longer than a plain one. */
    fun card(head: String?, line: String?, offer: String?, act: Runnable?) {
        goalTeam = head
        goalLine = line
        goalOffer = if (act == null) null else offer
        goalAct = act
        goalAt = SystemClock.uptimeMillis()
        LiveSpeech.say(this, head + ", " + line + (if (goalOffer == null) "" else ", " + goalOffer))
        invalidate()
    }

    private fun goalMs(): Long {
        return if (goalAct != null) GOAL_OFFER_MS else GOAL_MS
    }

    /** Whether the card's up offering something, with nothing else on screen to take OK. */
    private fun offering(): Boolean {
        return goalAct != null && goalAt != 0L && SystemClock.uptimeMillis() - goalAt <= goalMs() && mode == WATCH && !overlay.visible()
    }

    /** The goal card, sliding in and out; true while it's on screen. */
    private fun drawGoal(c: Canvas, up: Long): Boolean {
        val t = up - goalAt
        val length = goalMs()
        if (goalAt == 0L || t > length) return false
        if (goalBig == null || goalBig!!.textSize != 40 * k) {
            goalBig = Ui.text(Ui.displaySemibold, 40 * k, LiveTheme.pg(WHITE))
            goalSmall = Ui.text(Ui.medium, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        }
        val a = Ui.clamp(Math.min(t / 300f, (length - t) / 400f))
        val head = goalTeam
        var offer = goalOffer
        var cw = Math.max(goalBig!!.measureText(head!!), goalSmall!!.measureText(goalLine!!)) + 80 * k
        if (offer != null) {
            cw = Math.min(GOAL_W * k, Math.max(cw, goalSmall!!.measureText(offer) + 80 * k))
            offer = TextUtils.ellipsize(offer, TextPaint(goalSmall), cw - 80 * k, TextUtils.TruncateAt.END).toString()
        }
        val right = w - 48 * k + (1 - a) * 60 * k
        val top = 48 * k
        r.set(right - cw, top, right, top + (if (offer != null) 190 else 140) * k)
        val save = c.saveLayerAlpha(r.left - 2, r.top - 2, r.right + 2, r.bottom + 2, Math.round(255 * a))
        fill.shader = null
        // Glassio: its dark glass, but solid: it sits on the info bar's clock, which showed through it.
        fill.color = LiveTheme.sheet() or 0xFF000000.toInt()
        c.drawRoundRect(r, LiveTheme.panelRound(24 * k), LiveTheme.panelRound(24 * k), fill)
        fill.color = LIVE_RED
        c.drawRoundRect(r.left + 18 * k, r.top + 26 * k, r.left + 24 * k, r.bottom - 26 * k, 3 * k, 3 * k, fill)
        c.drawText(head, r.left + 44 * k, r.top + 62 * k, goalBig!!)
        c.drawText(goalLine!!, r.left + 44 * k, r.top + 108 * k, goalSmall!!)
        if (offer != null) c.drawText(offer, r.left + 44 * k, r.top + 156 * k, goalSmall!!)
        c.restoreToCount(save)
        return true
    }

    /** Each program's score tag (a followed team's match, Live scores), "" for none; kept until the scores change. */
    private val scoreTags: MutableMap<Xtream.Program, String> = java.util.IdentityHashMap()

    private fun scoreTag(p: Xtream.Program): String? {
        val scores = LiveScores.get(context)
        if (!scores.any()) return null
        var t = scoreTags[p]
        if (t == null) {
            t = ""
            val s = scores.forTitle(Xtream.fold(p.title))
            // That match's own airing (not a replay later on): it starts around the kick-off.
            if (s != null && s.state != "pre" && s.start > 0 && p.start <= s.start + 2 * HOUR && p.end > s.start) {
                t = if (s.state == "in") s.homeScore.toString() + "–" + s.awayScore + "  " + s.clock else "FT  " + s.homeScore + "–" + s.awayScore
            }
            scoreTags[p] = t
        }
        return if (t.isEmpty()) null else t
    }

    /** New live scores: the info bar and the guide show them. */
    fun scoresChanged() {
        scoreTags.clear()
        overlay.refresh()
        invalidate()
    }

    /** A round button in the guide's header: the theme's tile when focused, faint glass otherwise. */
    private fun drawHeadButton(c: Canvas, symbol: String, cx: Float, cy: Float, focused: Boolean) {
        fill.shader = null
        fill.color = if (focused) LiveTheme.tile else LiveTheme.pg(0x1FFFFFFF)
        val r = (if (focused) 23 else 20) * k
        c.drawCircle(cx, cy, r, fill)
        Symbols.draw(context, c, symbol, cx, cy, 24 * k, if (focused) LiveTheme.ink else LiveTheme.pg(0xD9FFFFFF.toInt()))
    }

    /** The header button with the focus: 0 none (the rows), 1 the categories, 2 a time to go to. */
    private var gHead = 0

    private fun headName(): String {
        return if (gHead == 1) Ui.tr("Categorias", "Categories") else Ui.tr("Ir para um horário", "Go to a time")
    }

    /** The guide at time `t` (on the focused row), the time line starting at its half hour. */
    private fun jumpGuide(t: Long) {
        val rows = guideChannels()
        if (rows.isEmpty()) return
        val now = System.currentTimeMillis()
        val last = now + LiveOptions.daysAhead(context) * DAY - 2 * HOUR
        gCol = 1
        gTime = Math.max(guideFloor(rows[gRow], now), Math.min(last, t))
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
    private fun guideSkip(e: KeyEvent, down: Boolean): Boolean {
        if (!down || guideChannels().isEmpty()) return true
        val ahead = e.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        val now = System.currentTimeMillis()
        if (e.repeatCount == 0) {
            jumpGuide((if (gCol == 1) gTime else now) + (if (ahead) 2 else -2) * HOUR)
        } else if (e.repeatCount == 1) {
            val tonight = nextHour(now, 20, false)
            jumpGuide(if (!ahead) now else if (tonight > now + HOUR) tonight else nextHour(now, 8, true))
            flash(Ui.tr("Guia: ", "Guide: ") + dayShort.format(java.util.Date(gTime)) + "  " + Ui.time(gTime))
        }
        return true
    }
    private val nowMark = android.graphics.Path()
    private lateinit var gSub: Paint
    private lateinit var gSubOn: Paint

    private var rimPaint: Paint? = null
    private val cellMarquee = Marquee()
    private val guideMarquee = Marquee()
    private val listMarquee = Marquee()

    /** A circular arrow about `s` across, centered at (cx, cy): catch-up's mark. */
    private fun drawReplay(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        line.color = color
        line.strokeWidth = 0.24f * s
        markRect.set(cx - s * 0.6f, cy - s * 0.6f, cx + s * 0.6f, cy + s * 0.6f)     // its own: callers keep theirs in r
        c.drawArc(markRect, -60f, 300f, false, line)
        val ax = cx + s * 0.3f
        val ay = cy - s * 0.52f
        c.drawLine(ax, ay, ax - s * 0.42f, ay - s * 0.22f, line)
        c.drawLine(ax, ay, ax - s * 0.12f, ay + s * 0.4f, line)
    }

    /** The focused program: title, how long is left (or when it starts), the time and channel, the synopsis. */
    private fun drawGuideInfo(c: Canvas, channel: Xtream.Channel?, p: Xtream.Program?, loading: Boolean, now: Long) {
        val x = G_INFO_X * k
        var room = (G_INFO_R - G_INFO_X) * k
        if (channel == null) return
        val a = Ui.clamp(info.value)
        val save = if (a < 0.995f) c.saveLayerAlpha(x - 10 * k, 0f, w.toFloat(), (CHIP_Y + 10) * k, Math.round(255 * a)) else c.save()
        // The show's picture only while nothing plays (with a channel on, its video is the picture).
        val art = if (!G_ART || gCol == 0 || live.playing() != null) null else artOf(p)
        if (art != null) {      // YouTube TV's: the show behind its details, at the right, fading out to the left and down
            artRect.set(ART_X * k, 0f, w.toFloat(), ART_H * k)
            drawCropped(c, art, artRect, 0f)
            fill.shader = artFadeLeft
            c.drawRect(artRect, fill)
            fill.shader = artFadeDown
            c.drawRect(artRect, fill)
            fill.shader = artFadeTop      // the category's name at the top right stays readable over it
            c.drawRect(artRect.left, 0f, artRect.right, 110 * k, fill)
            fill.shader = null
            room = Math.min(room, (ART_X + 300 - G_INFO_X) * k)      // the text over the faded part
        }
        // The category at the top right (TiviMate's "provider · group").
        val catRaw = if (gFilter != F_ALL) filterName(gFilter) + "  ·  " + guideChannels().size
        else if (lineup == null || gCat >= lineup!!.categories.size) "" else lineup!!.categories[gCat].name
        val catTag = if (gFilter != F_ALL) "" else tagOfCategory(catRaw)
        val cats = if (gFilter != F_ALL) catRaw else nameOfCategory(catRaw)
        var cw = 0f
        if (!LiveTheme.cinema()) {       // Glassio 3: over the channels, beside the hours
            cw = textAndTagWidth(cats, catTag, gMeta, 900 * k)
            textAndTag(c, cats, catTag, G_INFO_R * k - cw, 60 * k, gMeta, 900 * k)
        }
        if (art != null) cw = 0f      // over the picture, the title has its own room
        c.translate(0f, (1 - a) * 16 * k)
        if (gCol == 0) {    // on a logo: what OK does there
            c.drawText(Ui.tr("Favorito, nome, número", "Favorite, name, number"), x, 104 * k, gTitle!!)
            textAndTag(c, (if (channel.num > 0) channel.num.toString() + "  " else "") + nameOf(channel), tagOf(channel), x, 160 * k, gMeta, room)
            gAboutPaint.alpha = 0x99
            c.drawText(Ui.tr("OK para pôr nos favoritos, renomear ou mudar o número (o vermelho: favorito).",
                "OK to favorite it, rename it or change its number (red: favorite)."), x, 212 * k, gAboutPaint)
            c.restoreToCount(save)
            return
        }
        val titleText = if (p == null || p.title.isEmpty()) channel.name else p.title
        val badged = p != null && LiveTags.tag(p, guideTags) != 0 && LiveTags.tag(p, guideTags) != LiveTags.REPEAT_TAG
        if (LiveTheme.cinema()) {
            drawCinemaInfo(c, channel, p, titleText, badged, loading, now, x, room, cw, save)
            return
        }
        // With the groups open the guide slides right: the title loses that much room at the screen's edge.
        val titleRoom = room - cw - 30 * k - (if (badged) 140 * k else 0f) - (if (art == null) gShift() * k else 0f)
        val drawn = guideMarquee.draw(c, titleText, x, 104 * k, titleRoom, gTitle!!, k)
        if (badged) {
            drawBadge(c, p!!, x + drawn + 20 * k, 104 * k - Ui.halfCap(gTitle!!), false)
            drawPendingBadge(c)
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
            c.drawText(left, x + bar + 18 * k, y + 2 * k, gLeft)
            if (channel.archive > 0 && p.start >= catchupFrom(channel, now)) {    // it can start over
                gLeft.color = pastColor()
                c.drawText("·  " + Ui.tr("Segure OK para começar do início", "Hold OK to start over"),
                    x + bar + 18 * k + gLeft.measureText(left) + 16 * k, y + 2 * k, gLeft)
                gLeft.color = LIVE_RED
            }
        } else if (p != null && p.end <= now) {
            gLeft.color = pastColor()
            val r = if (replayable(channel, p, now)) resumeOf(channel, p) else null
            c.drawText(if (r != null) Ui.tr("Reprise  ·  Você parou em ", "Catch-up  ·  You stopped at ") + clock(r[0]) + Ui.tr("  ·  OK para continuar", "  ·  OK to resume")
            else if (replayable(channel, p, now)) Ui.tr("Reprise  ·  OK para assistir", "Catch-up  ·  Press OK to watch")
            else Ui.tr("Já passou", "Already aired"), x, y + 2 * k, gLeft)
            gLeft.color = LIVE_RED
        } else if (p != null) {
            c.drawText(Ui.tr("Começa às ", "Starts at ") + Ui.time(p.start), x, y + 2 * k, gLeft)
        }
        val `when` = if (p == null) (if (loading) "" else Ui.tr("Sem guia para este canal", "No guide for this channel"))
        else Ui.time(p.start) + " – " + Ui.time(p.end)
        textAndTag(c, (if (`when`.isEmpty()) "" else `when` + "  ·  ") + (if (channel.num > 0) channel.num.toString() + "  " else "") + nameOf(channel), tagOf(channel),
            x, 212 * k, gMeta, room)
        // The episode (its season and number on a chip, then its title) first, the synopsis in the lines left.
        val ep = LiveEpisode.of(context, p, true, Runnable { postInvalidate() })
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
            gAbout = if (about.isEmpty()) null else StaticLayout.Builder.obtain(about, 0, about.length, gAboutPaint,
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
            val r = if (replayable(channel, p, now)) resumeOf(channel, p) else null
            extra = if (r != null) Ui.tr("Reprise  ·  Você parou em ", "Catch-up  ·  You stopped at ") + clock(r[0]) + Ui.tr("  ·  OK para continuar", "  ·  OK to resume")
            else if (replayable(channel, p, now)) Ui.tr("Reprise  ·  OK para assistir", "Catch-up  ·  Press OK to watch") else Ui.tr("Já passou", "Already aired")
        } else if (p != null) {
            extra = Ui.tr("Começa às ", "Starts at ") + Ui.time(p.start)
        }
        gLeft.color = LIVE_RED
        c.drawText(kick, x, 63 * k, gLeft)
        if (!extra.isEmpty()) {
            gLeft.color = pastColor()
            val kw = if (kick.isEmpty()) 0f else gLeft.measureText(kick) + 16 * k
            c.drawText(ellipsize(extra, gLeft, room - cw - kw - 30 * k), x + kw, 63 * k, gLeft)
            gLeft.color = LIVE_RED
        }
        val titleRoom = room - (if (badged) 140 * k else 0f) - gShift() * k
        val drawn = guideMarquee.draw(c, titleText, x, 126 * k, titleRoom, gTitle!!, k)
        if (badged) {
            drawBadge(c, p!!, x + drawn + 20 * k, 126 * k - Ui.halfCap(gTitle!!), false)
            drawPendingBadge(c)
        }
        val `when` = if (p == null) (if (loading) "" else Ui.tr("Sem guia para este canal", "No guide for this channel"))
        else Ui.time(p.start) + " – " + Ui.time(p.end)
        textAndTag(c, (if (`when`.isEmpty()) "" else `when` + "  ·  ") + (if (channel.num > 0) channel.num.toString() + "  " else "") + nameOf(channel), tagOf(channel),
            x, 172 * k, gMeta, room)
        val ep = LiveEpisode.of(context, p, true, Runnable { postInvalidate() })
        var about = if (p == null) "" else if (ep == null) p.about else LiveEpisode.aboutWithout(p.about, p.sub)
        if (p != null) about = LiveNames.about(context, p.title, about)!!
        var aboutTop = 190 * k
        var lines = G_ABOUT_LINES
        if (ep != null) {
            LiveEpisode.draw(c, ep, x, 190 * k + gEpisode.textSize, gEpisode, room, k)
            aboutTop += gEpisode.textSize * 1.55f
            lines--
        }
        if (lines <= 0) about = ""
        if (about != gAboutText || gAbout == null || gAbout!!.width != Math.max(1, Math.round(room)) || gAboutMax != lines) {
            gAboutText = about
            gAboutMax = lines
            gAbout = if (about.isEmpty()) null else StaticLayout.Builder.obtain(about, 0, about.length, gAboutPaint,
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
    private var liftPaint: Paint? = null

    /** Under the playing channel's window, how far its current program is. */
    private fun drawPreviewFrame(c: Canvas, now: Long) {
        val playing = live.playing()
        fill.shader = null
        if (LiveTheme.cinema() && playing != null) return      // the video alone
        if (playing == null) {
            fill.color = LiveTheme.card
            c.drawRoundRect(preview, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill)
            return
        }
        val list = programs(playing)
        val i = programAt(list, now)
        if (i >= 0 && list!![i].start <= now) {
            val p = list[i]
            val f = (now - p.start) / (p.end - p.start).toFloat()
            fill.color = 0x40FFFFFF
            c.drawRect(preview.left, preview.bottom + 4 * k, preview.right, preview.bottom + 9 * k, fill)
            fill.color = if (LiveTheme.cinema()) LIVE_RED else LiveTheme.text
            c.drawRect(preview.left, preview.bottom + 4 * k, preview.left + preview.width() * Ui.clamp(f), preview.bottom + 9 * k, fill)
        }
    }

    /** In or out of the favorites: the Favorites category changes now, the file (read by the home screen) after. */
    fun toggleFavorite(channel: Xtream.Channel) {
        if (lineup == null || lineup!!.categories.isEmpty()) return
        val on = !Xtream.isFavorite(lineup, channel.id)
        val favs = lineup!!.categories[0].channels
        if (on) favs.add(channel)
        else for (i in favs.size - 1 downTo 0) if (favs[i].id == channel.id) favs.removeAt(i)
        val ch = channel
        epgIo.execute { Xtream.setFavorite(context, ch, on) }
        LiveSpeech.say(this, if (on) Ui.tr("Nos favoritos", "Added to favorites") else Ui.tr("Fora dos favoritos", "Removed from favorites"))
        invalidate()
    }

    private val heart = android.graphics.Path()

    /** A heart about `s` wide, centered at (cx, cy): the favorites' mark. */
    private fun drawHeart(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        heart.reset()
        heart.moveTo(cx, cy + s * 0.42f)
        heart.cubicTo(cx - s * 0.95f, cy - s * 0.1f, cx - s * 0.48f, cy - s * 0.78f, cx, cy - s * 0.28f)
        heart.cubicTo(cx + s * 0.48f, cy - s * 0.78f, cx + s * 0.95f, cy - s * 0.1f, cx, cy + s * 0.42f)
        heart.close()
        fill.shader = null
        fill.color = color
        c.drawPath(heart, fill)
    }

    /** OK in the guide acts when let go; held, it puts the row's channel in or out of the favorites. */
    private fun guideOk(e: KeyEvent, down: Boolean): Boolean {
        if (down) {
            if (e.repeatCount == 0) {
                okDown = true
                okHeld = false
            } else if (okDown && !okHeld) {
                okHeld = true
                heldOk(false)
                invalidate()
            }
            return true
        }
        val act = okDown && !okHeld && !e.isCanceled
        okHeld = false
        okDown = false
        if (act) {
            guideKey(e.keyCode)
            invalidate()
        }
        return true
    }

    /**
     * OK held in the guide: on the show on now of a channel with catch-up, a choice of starting it over or the
     * favorites; anywhere else, straight in or out of the favorites.
     */
    private fun heldOk(asPage: Boolean) {
        val rows = guideChannels()
        if (gRow >= rows.size) return
        val channel = rows[gRow]
        if (channel.smart) {
            smartMenu(channel)
            return
        }
        val now = System.currentTimeMillis()
        val list = programs(channel)
        val at = programAt(list, gTime)
        val p = if (at >= 0) list!![at] else null
        val c = context
        val show = gCol == 1 && p != null
        val onNow = show && p!!.start <= now && p.end > now
        val later = show && p!!.start > now
        // What can be done with this show: start it over, be reminded, record it; and the channel's favorite.
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (onNow && channel.archive > 0 && p!!.start >= catchupFrom(channel, now)) {
            labels.add(Ui.tr("Começar do início", "Start over"))
            icons.add("start_over")
            actions.add(Runnable {
                playCat = gCat
                if (startOver(channel)) closeGuide()
            })
        }
        if (later) {
            val set = LiveSchedule.has(c, LiveSchedule.REMIND, channel.id, p!!.start)
            labels.add(if (set) Ui.tr("Cancelar o lembrete", "Cancel the reminder") else Ui.tr("Lembrar", "Remind me"))
            icons.add(if (set) "close" else "bell")
            actions.add(Runnable {
                if (set) LiveSchedule.cancel(c, LiveSchedule.REMIND + ":" + channel.id + ":" + p.start)
                else LiveSchedule.add(c, item(LiveSchedule.REMIND, channel, p))
                flash(if (set) Ui.tr("Lembrete cancelado", "Reminder cancelled") else Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                marksAt = 0
            })
        }
        if (onNow || later) {
            val set = if (later) LiveSchedule.has(c, LiveSchedule.RECORD, channel.id, p!!.start) else LiveRecordings.recording(c, channel.id, p!!.start)
            labels.add(if (set) (if (later) Ui.tr("Cancelar a gravação", "Cancel the recording") else Ui.tr("Parar de gravar", "Stop recording"))
            else Ui.tr("Gravar", "Record"))
            icons.add(if (set) "stop" else "record")
            actions.add(Runnable {
                if (later && set) {
                    LiveSchedule.cancel(c, LiveSchedule.RECORD + ":" + channel.id + ":" + p.start)
                    flash(Ui.tr("Gravação cancelada", "Recording cancelled"))
                } else if (later) {
                    LiveSchedule.add(c, item(LiveSchedule.RECORD, channel, p))
                    flash(Ui.tr("Grava às ", "Records at ") + Ui.time(p.start))
                } else if (set) {
                    RecordService.stop(c, LiveRecordings.idOf(channel.id, p.start))
                    flash(Ui.tr("Gravação parada", "Recording stopped"))
                } else {
                    live.recordNow(item(LiveSchedule.RECORD, channel, p))
                }
                marksAt = 0
            })
        }
        if (onNow || later) {
            labels.add(Ui.tr("Todos os episódios…", "Every episode…"))
            icons.add("series")
            actions.add(Runnable { seriesMenu(channel, p!!) })
        }
        val grouped = channel.group != null && LiveOptions.merge(c)
        if (show && asPage) {       // its page: watching it first, then what the sheet would offer
            if (onNow || p!!.end <= now && replayable(channel, p, now) || later) {
                labels.add(0, if (later) Ui.tr("Assistir o canal", "Watch the channel") else Ui.tr("Assistir", "Watch"))
                icons.add(0, "play")
                actions.add(0, Runnable {
                    playCat = gCat
                    if (p!!.end <= now) {
                        playPast(channel, p, Runnable { closeGuide() })
                    } else {
                        live.play(channel)
                        closeGuide()
                    }
                })
            }
            openShowPage(channel, p!!, labels, icons, actions)
            return
        }
        if (show) {     // its page, first in the sheet
            val pl: MutableList<String> = ArrayList(labels)
            val pi: MutableList<String> = ArrayList(icons)
            val pa: MutableList<Runnable> = ArrayList(actions)
            labels.add(0, Ui.tr("Sobre o programa", "About the show"))
            icons.add(0, "info")
            actions.add(0, Runnable {
                if (onNow) {
                    pl.add(0, Ui.tr("Assistir", "Watch"))
                    pi.add(0, "play")
                    pa.add(0, Runnable {
                        playCat = gCat
                        live.play(channel)
                        closeGuide()
                    })
                }
                openShowPage(channel, p!!, pl, pi, pa)
            })
        }
        labels.add(if (Xtream.isFavorite(lineup, channel.id)) Ui.tr("Tirar dos favoritos", "Remove from favorites")
        else Ui.tr("Pôr nos favoritos", "Add to favorites"))
        icons.add(if (Xtream.isFavorite(lineup, channel.id)) "heart_off" else "heart")
        actions.add(Runnable { favoriteRow() })
        labels.add(Ui.tr("Logo", "Logo"))
        icons.add("tv")
        actions.add(Runnable { logoMenu(channel) })
        labels.add(Ui.tr("Guia…", "Guide…"))
        icons.add("guide")
        actions.add(Runnable { guideMenu(channel) })
        if (channel.id > 0) {      // for a channel Glassio's player can't play
            labels.add(Ui.tr("Abrir em outro player", "Open in another player"))
            icons.add("exit")
            actions.add(Runnable { live.openElsewhere(channel) })
        }
        if (grouped) {      // a merged channel shown as its sources, or one of those merged again
            val merged = channel.sources != null
            labels.add(if (merged) Ui.tr("Mostrar as fontes separadas", "Show sources separately")
            else Ui.tr("Juntar com os canais parecidos", "Merge with similar channels"))
            icons.add("swap")
            actions.add(Runnable {
                LiveOptions.setSeparate(c, channel.group, channel.name, merged)
                flash(if (merged) Ui.tr("Fontes separadas: ", "Sources shown separately: ") + channel.name
                else Ui.tr("Juntado de novo", "Merged again"))
                live.relist()
            })
        }
        LiveSheet.menu(c)
            .setTitle(if (p == null || p.title.isEmpty()) channel.name else p.title)
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                actions[which].run()
                invalidate()
            })
            .show()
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
            flash(Ui.tr("Gravação parada", "Recording stopped"))
            postDelayed({ overlay.refresh() }, 1500)
            return
        }
        val p = recordable()
        val ch = live.playing()
        if (p == null) {
            flash(Ui.tr("Sem guia: não dá para saber até quando gravar", "No guide: there's no telling when the show ends"))
            return
        }
        val c = context
        if (LiveRecordings.recording(c, ch!!.id, p.start)) {
            RecordService.stop(c, LiveRecordings.idOf(ch.id, p.start))
            flash(Ui.tr("Gravação parada", "Recording stopped"))
        } else {
            live.recordNow(item(LiveSchedule.RECORD, ch, p))
        }
        marksAt = 0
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
        val list = programs(ch)
        val i = if (list == null) -1 else programAt(list, to)
        if (i < 0 || list!![i].start < catchupFrom(ch, now)) return false
        val p = list[i]
        live.playCatchup(ch, p, to - p.start)
        overlay.show(true)
        return true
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

    /** ◀ ▶ on the player's bar: `ms` back or ahead; live, back into the catch-up (ahead is live already). */
    fun seek(ms: Long) {
        if (live.catchup() != null || live.shifted()) {
            if (!live.skip(ms)) flash(Ui.tr("Este programa não deixa voltar nem avançar", "This program can't skip back or ahead"))
        } else if (ms < 0) {
            rewindLive()
        } else {
            flash(Ui.tr("Já está ao vivo", "You're watching it live"))
        }
    }

    /**
     * ◀ (or ⏪) on a live channel with catch-up: back into it, a minute or so before now. Not just the 10 seconds: the
     * provider keeps its catch-up a minute at a time, and the one being made isn't there yet (it would end at once,
     * back to live). A channel without a guide: an hour around now stands in for the show.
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
            flash(Ui.tr("Este canal não deixa voltar", "This channel can't rewind"))
            return
        }
        val now = System.currentTimeMillis()
        var p = onNow(ch, now)
        if (p == null) {
            p = Xtream.Program()
            p.start = (now - HOUR) / 60_000 * 60_000
            p.end = p.start + 2 * HOUR
            p.title = ch.name!!
        }
        if (p.start < catchupFrom(ch, now)) {
            flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
            return
        }
        live.playCatchup(ch, p, Math.max(0L, now - p.start - Math.max(SKIP_BACK, 60_000L)))
    }

    // The guide's marks: a bell on the shows with a reminder, a red dot on the ones being (or to be) recorded.
    private val reminded: MutableSet<String> = HashSet()
    private val recorded: MutableSet<String> = HashSet()
    private var marksAt: Long = 0

    /** The marks, again at most once a second (the schedule and the recordings are small files). */
    private fun refreshMarks() {
        val now = SystemClock.uptimeMillis()
        if (now - marksAt < 1000) return
        marksAt = now
        reminded.clear()
        recorded.clear()
        for (it in LiveSchedule.all(context)) {
            (if (LiveSchedule.reminder(it)) reminded else recorded).add(it.ch!!.id.toString() + ":" + it.start)
        }
        for (r in LiveRecordings.all(context)) {
            if (LiveRecordings.RECORDING == r.state) recorded.add(r.id!!.substring(4))     // "rec:" + channel:start
        }
    }

    /** OK on a channel in the list acts when let go (it plays); held, its menu: the favorite, out of History. */
    private fun channelOk(e: KeyEvent, down: Boolean): Boolean {
        if (down) {
            if (e.repeatCount == 0) {
                okDown = true
                okHeld = false
            } else if (okDown && !okHeld) {
                okHeld = true
                channelMenu()
            }
            return true
        }
        val act = okDown && !okHeld && !e.isCanceled
        okHeld = false
        okDown = false
        if (act) {
            listKey(e.keyCode)
            invalidate()
        }
        return true
    }

    private fun channelMenu() {
        val list = channels()
        if (ch >= list.size) return
        channelMenu(list[ch], lineup!!.categories[cat] === history)
    }

    /** Which logo `channel` shows: as the setting says, or its provider's, the guide's or the public database's. */
    private fun logoMenu(channel: Xtream.Channel) {
        val c = context
        val now = LiveLogoChoice.pick(c, channel.id)
        val sources = intArrayOf(-1, LiveOptions.LOGOS_PROVIDER, LiveOptions.LOGOS_GUIDE, LiveOptions.LOGOS_PUBLIC)
        val labels = arrayOf<String?>(Ui.tr("Como nos ajustes", "As in Settings"), Ui.tr("Do provedor", "Provider's"),
            Ui.tr("Do guia (EPG)", "TV guide's (EPG)"), Ui.tr("Da base pública", "Public database's"))
        var checked = 0
        for (i in 0 until sources.size) if (sources[i] == now) checked = i
        LiveSheet.menu(c)
            .setTitle(Ui.tr("Logo de ", "Logo for ") + nameWithCountry(channel))
            .setMessage(Ui.tr("Sem logo na escolhida, as outras completam.", "Where the one picked has none, the others fill in."))
            .setIcons("settings", "tv", "guide", "search")
            .setSingleChoiceItems(labels, checked, android.content.DialogInterface.OnClickListener { _, which ->
                LiveLogoChoice.setPick(c, channel.id, sources[which])
                live.logoSourceChanged()
                flash(if (sources[which] == LiveOptions.LOGOS_PUBLIC) Ui.tr("Buscando o logo da base pública…", "Fetching the public database's logo…")
                else Ui.tr("Logo trocado", "Logo changed"))
            })
            .show()
    }

    /** Guide…: the guide channel this channel takes its listings from, chosen by hand (the guide's channels, read first). */
    private fun guideMenu(channel: Xtream.Channel) {
        val c = context
        if (!LiveOptions.fullGuide(c)) {
            flash(Ui.tr("Primeiro ligue o guia completo.", "Turn on the full guide first."))
            return
        }
        val app = c.applicationContext
        val named = LiveCountry.withCode(channel.name, LiveCountry.of(channel, categoryCountry))
        epgIo.execute {      // tens of thousands of guide channels: read and ranked off the screen's thread
            val all = XmltvStore.allChannels(app)
            val like = LiveGuideMatch.suggest(named, all, 7)
            post { guideChoices(channel, all, like) }
        }
    }

    private fun guideChoices(channel: Xtream.Channel, all: List<Array<String>>, like: MutableList<Array<String>>) {
        val c = context
        val hand = LiveChannelEdits.guide(c, channel.id)
        val now = if (channel.epg == null) "" else channel.epg!!.lowercase(java.util.Locale.ROOT)
        var nowName: String? = null
        for (g in all) {
            if (g[0] == now) {
                nowName = g[1]
                break
            }
        }
        val message = if (now.isEmpty()) Ui.tr("Sem guia agora.", "No guide now.")
        else Ui.tr("Agora: ", "Now: ") + (if (nowName != null) "$nowName · " else "") + now +
            (if (hand.isEmpty()) "" else " · " + Ui.tr("escolhido à mão", "chosen by hand"))
        if (all.isEmpty()) flash(Ui.tr("Atualize o guia para ver os canais dele.", "Update the guide to see its channels."))
        if (LiveOptions.guidePanel(c)) {        // the panel at the right (Settings › Guide panel), else the list below
            val s = LiveGuidePanel.Spec()
            s.number = if (channel.num > 0) channel.num.toString() else ""
            s.name = nameOf(channel)
            s.country = tagOf(channel)
            s.logoUrl = channel.logo ?: ""
            s.nowId = now
            s.nowName = nowName
            s.byHand = !hand.isEmpty()
            s.how = if (!hand.isEmpty()) Ui.tr("escolhido à mão", "chosen by hand")
            else if (XmltvStore.matchedByName(channel.id)) Ui.tr("achado pelo nome", "matched by name")
            else if (now.isEmpty()) "" else Ui.tr("da sua lista", "from your playlist")
            s.suggestions = like
            s.onPick = java.util.function.Consumer { g -> chooseGuide(channel, g[0], g[1]) }
            s.onSearch = if (all.isEmpty()) null else Runnable { searchGuide(channel, all, like, now) }
            s.onType = Runnable { typeGuide(channel, now) }
            s.onAuto = Runnable {
                LiveChannelEdits.clearGuide(c, channel.id)
                flash(Ui.tr("O guia volta a ser automático", "The guide is automatic again"))
                live.relistAndGuide(false)
            }
            LiveGuidePanel(c, s).show()
            return
        }
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Runnable> = ArrayList()
        labels.add(message)        // the list has no room for a message: what it is now, first (OK just closes)
        icons.add("info")
        acts.add(Runnable { })
        var shown = 0
        for (g in like) {
            if (g[0] == now || shown == 6) continue
            shown++
            labels.add(guideLabel(g))
            icons.add("guide")
            acts.add(Runnable { chooseGuide(channel, g[0], g[1]) })
        }
        if (!all.isEmpty()) {
            labels.add(Ui.tr("Buscar nos canais do guia…", "Search the guide's channels…"))
            icons.add("search")
            acts.add(Runnable { searchGuide(channel, all, like, now) })
        }
        labels.add(Ui.tr("Digitar um ID…", "Type an ID…"))
        icons.add("edit")
        acts.add(Runnable { typeGuide(channel, now) })
        if (!hand.isEmpty()) {
            labels.add(Ui.tr("Automático de novo", "Automatic again"))
            icons.add("history")
            acts.add(Runnable {
                LiveChannelEdits.clearGuide(c, channel.id)
                flash(Ui.tr("O guia volta a ser automático", "The guide is automatic again"))
                live.relistAndGuide(false)
            })
        }
        LiveSheet.menu(c).asList()
            .setTitle(Ui.tr("Guia · ", "Guide · ") + numberAndName(channel, "  "))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                acts[which].run()
                invalidate()
            })
            .show()
    }

    /** The guide's channels with what's typed in their name or ID. */
    private fun searchGuide(channel: Xtream.Channel, all: List<Array<String>>, like: List<Array<String>>, now: String?) {
        val c = context
        if (LiveOptions.guideSearchFull(c)) {       // full screen (Settings › Guide search), else the box below
            LiveGuideSearch(c, numberAndName(channel, "  "), "", now, all, like,
                LiveGuideSearch.Voice { done -> live.voiceSearch(java.util.function.Consumer { s -> done.accept(s) }) },
                java.util.function.Consumer { g -> chooseGuide(channel, g[0], g[1]) }).show()
            return
        }
        val input = android.widget.EditText(c)
        input.setSingleLine(true)
        input.setText(channel.name)
        input.selectAll()
        LiveTextEntry.show(c, Ui.tr("Buscar no guia", "Search the guide"), Ui.tr("Parte do nome ou do ID.", "Part of the name or the ID."), input, java.util.function.Consumer { typed ->
            epgIo.execute {
                val found = guideSearch(typed, all, 80)
                post { guideFound(channel, typed, found) }
            }
        })
    }

    /** What the search found, to choose from. */
    private fun guideFound(channel: Xtream.Channel, typed: String, found: List<Array<String>>) {
        if (found.isEmpty()) {
            flash(Ui.tr("Nada encontrado", "Nothing found"))
            return
        }
        val labels = arrayOfNulls<String>(found.size)
        val icons = arrayOfNulls<String>(found.size)
        for (i in 0 until found.size) {
            labels[i] = guideLabel(found[i])
            icons[i] = "guide"
        }
        LiveSheet.menu(context).asList()
            .setTitle(Ui.tr("Guia · ", "Guide · ") + typed.jtrim())
            .setIcons(*icons)
            .setItems(labels, android.content.DialogInterface.OnClickListener { _, which ->
                chooseGuide(channel, found[which][0], found[which][1])
                invalidate()
            })
            .show()
    }

    /** A guide ID typed as it is in the guide (bbc1.uk). */
    private fun typeGuide(channel: Xtream.Channel, now: String) {
        val c = context
        val input = android.widget.EditText(c)
        input.setSingleLine(true)
        input.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.setText(now)
        input.selectAll()
        LiveTextEntry.show(c, Ui.tr("ID do guia", "Guide ID"), Ui.tr("Como no guia, por exemplo bbc1.uk", "As in the guide, for example bbc1.uk"), input, java.util.function.Consumer { typed ->
            val id = typed.jtrim()
            if (!id.isEmpty()) chooseGuide(channel, id, id)
        })
    }

    /** Kept (it wins over the playlist's and matching by name), and the guide fetched again when it has no listings for it yet. */
    private fun chooseGuide(channel: Xtream.Channel, id: String, name: String?) {
        val c = context
        LiveChannelEdits.setGuide(c, channel.id, id)
        flash(Ui.tr("Guia: ", "Guide: ") + name)
        val app = c.applicationContext
        epgIo.execute {       // the guide's channels: read from the database the first time, off the screen's thread
            val listed = XmltvStore.guided(app).contains(id.lowercase(java.util.Locale.ROOT))
            post { live.relistAndGuide(!listed) }
        }
    }

    /** A channel's choices: favorite, rename, renumber (the provider's again), out of History. */
    private fun channelMenu(channel: Xtream.Channel, inHistory: Boolean) {
        if (channel.smart) {
            smartMenu(channel)
            return
        }
        val c = context
        val edited = LiveChannelEdits.edited(c, channel.id)
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Runnable> = ArrayList()
        val fav = Xtream.isFavorite(lineup, channel.id)
        labels.add(if (fav) Ui.tr("Tirar dos favoritos", "Remove from favorites") else Ui.tr("Pôr nos favoritos", "Add to favorites"))
        icons.add(if (fav) "heart_off" else "heart")
        acts.add(Runnable { toggleFavorite(channel) })
        labels.add(Ui.tr("Grupos…", "Groups…"))
        icons.add("list")
        acts.add(Runnable { groupMenu(channel) })
        labels.add(Ui.tr("Renomear", "Rename"))
        icons.add("edit")
        acts.add(Runnable {
            LiveNamePad.ask(c, Ui.tr("Nome do canal", "Channel name"), channel.name, LiveNamePad.Done { name ->
                if (name.isEmpty()) return@Done
                LiveChannelEdits.setName(c, channel.id, name)
                flash(Ui.tr("Agora se chama ", "Now called ") + name)
                live.relist()
            })
        })
        labels.add(Ui.tr("Mudar o número", "Change number"))
        icons.add("list")
        acts.add(Runnable {
            LivePinPad.askNumber(c, Ui.tr("Número do canal", "Channel number"), Ui.tr("1 a 5 números", "1 to 5 digits"), LivePinPad.Done { typed ->
                val n: Int = try {
                    Integer.parseInt(typed)
                } catch (e: NumberFormatException) {
                    return@Done false
                }
                if (n <= 0 || n > 99999) return@Done false
                LiveChannelEdits.setNumber(c, channel.id, n)
                flash(Ui.tr("Agora é o ", "Now number ") + n)
                live.relist()
                true
            })
        })
        if (edited) {
            labels.add(Ui.tr("Nome e número do provedor", "Provider's name and number"))
            icons.add("history")
            acts.add(Runnable {
                LiveChannelEdits.clear(c, channel.id)
                flash(Ui.tr("Como o provedor o chama", "As your provider calls it"))
                live.relist()
            })
        }
        labels.add(Ui.tr("Logo", "Logo"))
        icons.add("tv")
        acts.add(Runnable { logoMenu(channel) })
        labels.add(Ui.tr("Guia…", "Guide…"))
        icons.add("guide")
        acts.add(Runnable { guideMenu(channel) })
        if (!LiveProfiles.kids(c) && LiveProfiles.anyKids(c)) {        // Family Mode: the parents' say on Kids profiles
            val hidden = LiveFamily.hidden(c).contains(channel.id)
            val allowed = LiveFamily.allowed(c).contains(channel.id)
            val byWords = lineup != null && LiveProfiles.kidsByWords(lineup!!, channel)
            labels.add(if (hidden) Ui.tr("Mostrar nos perfis Kids", "Show on Kids profiles")
            else if (allowed) Ui.tr("Tirar dos perfis Kids", "Take off Kids profiles")
            else if (byWords) Ui.tr("Esconder dos perfis Kids", "Hide from Kids profiles")
            else Ui.tr("Permitir nos perfis Kids", "Allow on Kids profiles"))
            icons.add("kids")
            acts.add(Runnable {
                val change = Runnable {
                    if (hidden) LiveFamily.setHidden(c, channel.id, false)
                    else if (allowed) LiveFamily.setAllowed(c, channel.id, false)
                    else if (byWords) LiveFamily.setHidden(c, channel.id, true)
                    else LiveFamily.setAllowed(c, channel.id, true)
                    val sees = if (hidden || allowed) byWords else !byWords       // what Kids profiles see now
                    flash(if (sees) Ui.tr("Agora nos perfis Kids", "Now on Kids profiles") else Ui.tr("Fora dos perfis Kids", "Not on Kids profiles"))
                }
                if (LiveOptions.hasPin(c) && !live.isUnlocked()) askPin(Runnable { live.unlock(); change.run() }, null)
                else change.run()
            })
        }
        if (inHistory) {
            labels.add(Ui.tr("Tirar do Histórico", "Remove from History"))
            icons.add("delete")
            acts.add(Runnable {
                history.channels.remove(channel)       // at once; the file after
                val app = c.applicationContext
                epgIo.execute { Xtream.removeRecent(app, channel.id) }
                flash(Ui.tr("Tirado do Histórico", "Removed from History"))
            })
        }
        LiveSheet.menu(c)
            .setIcons(*icons.toTypedArray())
            .setTitle(numberAndName(channel, "  "))
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                acts[which].run()
                if (mode == LIST) {
                    ch = Math.min(ch, Math.max(0, channels().size - 1))
                    keepVisible()
                    aimList(false)
                }
                invalidate()
            })
            .show()
    }

    /** OK on a recording acts when let go (it plays); held, its menu: stop it (while recording), delete it. */
    private fun recordingOk(e: KeyEvent, down: Boolean): Boolean {
        if (down) {
            if (e.repeatCount == 0) {
                okDown = true
                okHeld = false
            } else if (okDown && !okHeld) {
                okHeld = true
                recordingMenu()
            }
            return true
        }
        val act = okDown && !okHeld && !e.isCanceled
        okHeld = false
        okDown = false
        if (act) {
            listKey(e.keyCode)
            invalidate()
        }
        return true
    }

    private fun recordingMenu() {
        val list = channels()
        val r = (if (ch < list.size) recById[list[ch].id] else null) ?: return
        val on = LiveRecordings.RECORDING == r.state
        val labels: MutableList<String> = ArrayList()
        if (on) labels.add(Ui.tr("Parar de gravar", "Stop recording"))
        labels.add(Ui.tr("Apagar", "Delete"))
        LiveSheet.menu(context)
            .setIcons(*(if (on) arrayOf("stop", "delete") else arrayOf("delete")))
            .setTitle(if (r.title.isEmpty()) r.ch!!.name else r.title)
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                if (on && which == 0) {
                    RecordService.stop(context, r.id)
                    flash(Ui.tr("Gravação parada", "Recording stopped"))
                } else {
                    if (on) RecordService.stop(context, r.id)
                    val app = context.applicationContext
                    epgIo.execute { LiveRecordings.delete(app, r.id) }
                    flash(Ui.tr("Gravação apagada", "Recording deleted"))
                }
                postDelayed({
                    recStamp = -1
                    refreshRecordings()
                    ch = Math.min(ch, Math.max(0, channels().size - 1))
                    keepVisible()
                    aimList(false)
                    invalidate()
                }, 600)
            })
            .show()
    }

    /** The focused row's channel in or out of the favorites (the row may go, in Favorites). */
    private fun favoriteRow() {
        var rows = guideChannels()
        if (gRow >= rows.size) return
        toggleFavorite(rows[gRow])
        rows = guideChannels()
        if (rows.isEmpty()) {
            aimGuide(false)
            return
        }
        gRow = Math.min(gRow, rows.size - 1)
        guideMoved()
    }

    private fun guideKey(code: Int) {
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
                        if (which == 1) openGuideGroups() else timeMenu()
                        invalidate()
                        return
                    }
            }
            if (gHead > 0) LiveSpeech.say(this, headName())
            invalidate()
            return
        }
        val rows = guideChannels()
        val now = System.currentTimeMillis()
        if (code == KeyEvent.KEYCODE_DPAD_UP && (rows.isEmpty() || gRow == 0)) {      // above the top row: the header
            gHead = 1
            LiveSpeech.say(this, headName())
            invalidate()
            return
        }
        if (rows.isEmpty()) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) openGuideGroups()
            return
        }
        val list = if (gRow < rows.size) programs(rows[gRow]) else null
        val at = programAt(list, gTime)
        if (rows[gRow].smart && (ok(code) || code == KeyEvent.KEYCODE_INFO)) {
            smartOk(rows[gRow], if (gCol == 1 && at >= 0) list!![at] else null)
            return
        }
        val floor = guideFloor(rows[gRow], now)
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
                    openGuideGroups()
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
                    heldOk(true)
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
                favoriteRow()
                return
            }
            KeyEvent.KEYCODE_PROG_GREEN -> {
                openCategories()
                return
            }
            KeyEvent.KEYCODE_PROG_BLUE -> {
                openSettings()
                return
            }
            KeyEvent.KEYCODE_PROG_YELLOW ->
                return
            else -> {
                if (gCol == 0) {    // OK on the logo: its choices (favorite, rename, renumber)
                    channelMenu(rows[gRow], false)
                    return
                }
                val p = if (list != null && at >= 0) list[at] else null
                if (p != null && p.end <= now) {   // a program that's over: from the catch-up
                    if (!replayable(rows[gRow], p, now)) {
                        flash(Ui.tr("Este programa não está na reprise", "This program isn't in the catch-up"))
                        return
                    }
                    playCat = gCat
                    playPast(rows[gRow], p, Runnable { closeGuide() })      // left partway: Resume or From the start
                    return
                }
                val row = rows[gRow]
                if (p != null && p.start > now) {     // a show later on: remind, record, or the channel now
                    laterMenu(row, p, Runnable {
                        playCat = gCat
                        live.play(row)
                        closeGuide()
                    })
                    return
                }
                playCat = gCat     // OK on a program: that channel, full screen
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
    private fun guideMoved() {
        val rows = guideChannels()
        if (rows.isEmpty()) return
        val now = System.currentTimeMillis()
        val floor = guideFloor(rows[gRow], now)
        if (gTime < floor) gTime = floor
        val firstHalf = floor - floor % HALF_HOUR
        while (gTime >= gStart + G_MINUTES.toLong() * 60_000L - HALF_HOUR) gStart += HALF_HOUR
        while (gTime < gStart && gStart > firstHalf) gStart -= HALF_HOUR
        if (gStart < firstHalf) gStart = firstHalf
        gTop = scroll(gRow, gTop, G_ROWS, rows.size)
        aimGuide(false)
        announceGuide()
    }

    /** A channel as TalkBack says it: its number, its name as shown, its country. */
    fun spoken(c: Xtream.Channel?): String {
        return if (c == null) "" else LiveSpeech.channel(c.num, nameOf(c), tagOf(c))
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
    private fun announceGuide() {
        val rows = guideChannels()
        if (gRow >= rows.size) return
        val channel = rows[gRow]
        val list = programs(channel)
        val i = programAt(list, if (gCol == 1) gTime else System.currentTimeMillis())
        var text = spoken(channel)
        if (i >= 0) {
            val p = list!![i]
            text = LiveSpeech.show(Ui.time(p.start) + " – " + Ui.time(p.end), p.title, text, *states(channel, p))
        }
        LiveSpeech.say(this, text)
    }

    // MARK: - Helpers

    private fun channels(): List<Xtream.Channel> {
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
    private fun keepVisible() {
        catTop = scroll(cat, catTop, catRows(), if (lineup == null) 0 else lineup!!.categories.size)
        chTop = scroll(ch, chTop, chRows(), channels().size)
    }

    /** TalkBack reads the focused row. */
    private fun announce() {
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
                val on = onNow(c, System.currentTimeMillis())
                text = LiveSpeech.join(spoken(c), if (on == null) "" else Ui.tr("agora: ", "now: ") + on.title,
                    if (Xtream.isFavorite(lineup, c.id)) Ui.tr("favorito", "favorite") else "")
            }
        }
        if (!text.isEmpty()) LiveSpeech.say(this, text)
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    private fun logo(url: String?): Bitmap? {
        return LiveLogos.get(context, url, Runnable { postInvalidate() })
    }

    init {
        settings = LiveSettings(this, a)
        overlay = LiveOverlay(this, a)
        isFocusable = true
        contentDescription = Ui.tr("TV ao vivo", "Live TV")
    }
}
