package com.glasslauncher.tv.live

import android.content.Context
import android.content.ContextWrapper
import android.content.DialogInterface
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.InputType
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.SparseArray
import android.view.KeyEvent
import android.widget.EditText
import android.widget.ImageView
import java.io.File
import java.io.IOException
import java.io.UnsupportedEncodingException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.function.Consumer

/**
 * Live TV's own settings, drawn over the video like the channel list (LiveView hands it the screen): the stream
 * format, the buffer, the categories hidden, the favorites' order, the parental PIN and the categories it locks, and
 * signing out. Each list has one white focus gliding between rows (the text under it turns dark), on springs.
 * Measurements in a 1920×1080 space (k = width / 1920).
 */
internal class LiveSettings(private val view: LiveView, private val live: Live) {
    companion object {
        // MAIN: the sections; ROWS: a section's settings; KEYS: the remote's buttons; the rest, lists a setting opens.
        private const val MAIN = 0
        private const val HIDDEN = 1
        private const val ORDER = 2
        private const val LOCKED = 3
        private const val SCHEDULE = 4
        private const val SEPARATE = 5
        private const val ROWS = 6
        private const val KEYS = 7
        private const val SERIES = 8
        private const val FOLLOWING = 10
        private const val CHECK = 11
        private const val GUIDE_PAGE = 12
        private const val GALLERY = 13
        private const val BUTTONS = 14
        // The first list: playback, the lists' order, the guide, opening by itself (all of these step with ← → and OK),
        // then the lists that open (hidden, favorites), the PIN, signing out.
        private const val FORMAT_ROW = 0
        private const val BUFFER_ROW = 1
        private const val FRAME_RATE_ROW = 2
        private const val PASSTHROUGH_ROW = 3
        private const val TUNNELING_ROW = 4
        private const val MERGE_ROW = 5
        private const val CHANNEL_SORT_ROW = 6
        private const val CATEGORY_SORT_ROW = 7
        private const val GUIDE_HOURS_ROW = 8
        private const val PAST_DAYS_ROW = 9
        private const val GUIDE_START_ROW = 10
        private const val FULL_GUIDE_ROW = 11
        private const val DAYS_AHEAD_ROW = 12
        private const val GUIDE_SOURCE_ROW = 13
        private const val GUIDE_NOW_ROW = 14
        private const val BOOT_ROW = 15
        private const val WAKE_ROW = 16
        private const val PREVIEW_ROW = 17
        private const val SCHEDULE_ROW = 18
        private const val SEPARATE_ROW = 19
        private const val HIDDEN_ROW = 20
        private const val ORDER_ROW = 21
        private const val PIN_ROW = 22
        private const val LOCKED_ROW = 23
        private const val SIGN_OUT_ROW = 24
        private const val REMIND_LEAD_ROW = 25
        private const val REMIND_AUTO_ROW = 26
        private const val SERIES_ROW = 27
        private const val THEME_ROW = 28
        private const val HISTORY_ROW = 29
        private const val CLEAR_HISTORY_ROW = 30
        private const val EXPORT_ROW = 31
        private const val IMPORT_ROW = 32
        private const val PLAYLISTS_ROW = 33
        private const val ADD_PLAYLIST_ROW = 34
        private const val OPACITY_ROW = 35
        private const val CC_ON_ROW = 36
        private const val CC_SIZE_ROW = 37
        private const val CC_STYLE_ROW = 38
        private const val CC_COLOR_ROW = 39
        private const val AUDIO_LANG_ROW = 40
        private const val HOME_ROW = 41
        private const val PROFILES_ROW = 42
        private const val ASK_PROFILE_ROW = 43
        private const val FOLLOW_ROW = 44
        private const val AGE_ROW = 45
        private const val SUBSCRIPTION_ROW = 46
        private const val HEALTH_ROW = 47
        private const val STYLE_ROW = 48
        private const val NIGHT_ROW = 49
        private const val CUSTOM_BG_ROW = 50
        private const val CUSTOM_ROUND_ROW = 51
        private const val CUSTOM_LAYOUT_ROW = 52
        private const val MORNING_ROW = 53
        private const val LATE_ROW = 54
        private const val CODE_ROW = 55
        private const val RESET_ROW = 56
        private const val MATCH_ROW = 57
        private const val MATCH_STYLE_ROW = 58
        private const val REMIND_WATCHING_ROW = 59
        private const val GUIDE_SHIFT_ROW = 60
        private const val GUIDE_SIZE_ROW = 61
        private const val SCORES_ROW = 62
        private const val GOALS_ROW = 63
        private const val RECORD_LIST_ROW = 64
        private const val RECORDINGS_ROW = 65
        private const val SERIES_RECORD_ROW = 66
        private const val RECORD_EARLY_ROW = 67
        private const val RECORD_LATE_ROW = 68
        private const val COUNTRY_ROW = 69
        private const val VOICE_ROW = 70
        private const val GUIDE_ALIGN_ROW = 71
        private const val PLAYER_LOGO_ROW = 72
        private const val LOGO_SOURCE_ROW = 73
        private const val CUSTOM_FOCUS_ROW = 74
        private const val CUSTOM_INFO_ROW = 75
        private const val CUSTOM_FONT_ROW = 76
        private const val REWIND_ANY_ROW = 77
        private const val KEEP_DAYS_ROW = 79
        private const val KEEP_SHOW_ROW = 80
        private const val HIDE_NO_GUIDE_ROW = 81
        private const val LOCK_ADULT_ROW = 82
        private const val MATCH_NEWS_ROW = 83
        private const val RED_CARD_ROW = 84
        private const val CHANNEL_MARK_ROW = 85
        private const val SPOILER_GUARD_ROW = 86
        private const val UP_NEXT_ROW = 87
        private const val CHECK_ROW = 88
        private const val GUIDE_PAGE_ROW = 89
        private const val KEEP_PAST_ROW = 190
        private const val CATCHUP_TABLE_ROW = 191
        private const val MATCH_NAMES_ROW = 192
        private const val HD_TWINS_ROW = 193
        private const val AVOID_BAD_ROW = 194
        private const val CLASHES_ROW = 195
        private const val RECORD_DRIVE_ROW = 196
        private const val SMART_ROW = 197
        private const val SMART_FOLLOW_ROW = 198
        private const val SMART_NEW_ROW = 199
        private const val SMART_ADD_ROW = 200
        private const val MATCH_CENTRE_ROW = 201
        private const val CLOSE_GAMES_ROW = 202
        private const val ALERTS_HOME_ROW = 203
        private const val ALERTS_QUIET_ROW = 204
        private const val MULTI_CHIP_ROW = 205
        private const val PREVIEW_CHANNEL_ROW = 206
        private const val BREAKS_ROW = 207
        private const val BREAKS_AUTO_ROW = 208
        private const val KIDS_LIMIT_ROW = 209
        private const val KIDS_BEDTIME_ROW = 210
        private const val KIDS_AGE_ROW = 211
        private const val VOICE_COMMANDS_ROW = 212
        private const val UNRATED_ROW = 213
        private const val TEXT_SCALE_ROW = 214
        private const val HIGH_CONTRAST_ROW = 215
        private const val SAVE_DESIGN_ROW = 216
        private const val MY_DESIGNS_ROW = 217
        private const val COMMUNITY_ROW = 218
        private const val COMMUNITY_ON_ROW = 219
        private const val RES_BADGE_ROW = 220
        private const val STREAM_BADGES_ROW = 221
        private const val HAND_GUIDES_ROW = 222
        private const val GUIDE_SEARCH_ROW = 223
        private const val GUIDE_PANEL_ROW = 224
        private const val MOMENTS_TIMING_ROW = 225
        private const val CATCHUP_BAR_ROW = 226
        private const val CATCHUP_NEXT_ROW = 227
        private const val RECORD_OFF_ROW = 228
        private const val LIMIT_ROW = 229
        private const val GUIDE_FOCUS_ROW = 230
        private const val GUIDE_LOGOS_ROW = 231
        private const val GUIDE_GREY_ROW = 232
        private const val GUIDE_STATUS_ROW = 233
        private const val ATTENTION_ROW = 234
        private const val MISSED_ROW = 235
        private const val MULTI_OK_ROW = 236
        private const val MULTI_FREEZE_ROW = 237
        private const val SHORT_ROW = 238
        private const val SUGGEST_ROW = 239
        // Rows that open some of the others (short settings).
        private const val G_CAPTIONS = 240
        private const val G_MULTI = 241
        private const val G_CATCHUP = 242
        private const val G_OPEN = 243
        private const val G_LOOK = 244
        private const val G_PAST = 245
        private const val G_SMART = 246
        private const val G_TIMES = 247
        private const val G_SCORES = 248
        private const val MORE_ROW = 250
        private const val SNOOZE_ROW = 251
        private const val BEST_ROW = 252
        private const val WARN_ROW = 253
        private const val TELL_ROW = 254
        private const val TAGS_ROW = 255
        private const val REPEATS_ROW = 256
        private const val CORRECT_ROW = 257
        private const val FIRSTS_ROW = 258
        private const val HIDE_ALL_ROW = 259
        private const val PLAYER_BUTTONS_ROW = 260
        private const val OK_OPENS_ROW = 261
        private const val STREAM_LINE_ROW = 262
        private const val TROUBLE_ROW = 263
        private const val PLAYER_STAYS_ROW = 264
        private const val SPEED_ROW = 266
        private const val REWIND_INTO_ROW = 265
        private const val SMALL_PIC_ROW = 268
        private const val TUNE_CARD_ROW = 269
        private const val PAST_BUTTONS_ROW = 270
        private const val RESERVE_ROW = 271
        private const val TITLE_ROW = 272
        private const val BADGE_LOOK_ROW = 273
        private const val G_PLAYER = 249
        private const val HEAD_STREAM = 90
        private const val HEAD_SOUND = 91
        private const val HEAD_START = 92
        private const val HEAD_PARENTAL = 93
        private const val HEAD_PROFILES = 94
        private const val MAIN_ROWS = 94
        // The sections in a column at the left (each with its symbol); the page at the right: on the first list, the
        // focused section's details and its settings, in a section its rows (the launcher settings' layout).
        private const val X = 440f
        private const val R = 1180f
        private const val TOP = 170f
        private const val ROW_H = 66f
        private const val STEP = 74f
        /** The live window and the words under it, at the right of a section. */
        private const val WIN_X = 1224f
        private const val WIN_Y = 56f
        private const val WIN_W = 600f
        private const val WIN_H = 338f
        private const val RAIL_X = 96f
        private const val RAIL_R = 396f
        private const val RAIL_TOP = 170f
        private const val RAIL_H = 58f
        private const val RAIL_STEP = 66f
        private const val DESIGN_SECTION = 3
        private const val REMINDERS_SECTION = 4
        private const val RECORDINGS_SECTION = 5
        private const val PARENTAL_SECTION = 6
        private const val INK = 0xFF1C1C1E.toInt()
        private const val WHITE = 0xFFF5F5F7.toInt()
        private val FORMATS = arrayOf(LiveOptions.AUTO, LiveOptions.TS, LiveOptions.HLS)
        /** Each section's settings (the remote's buttons have their own list). */
        private const val KEYS_SECTION = 7
        /** Design without Custom's own rows (the design isn't Custom). */
        private val THEME_PLAIN = intArrayOf(STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, THEME_ROW, CODE_ROW, SAVE_DESIGN_ROW, MY_DESIGNS_ROW,
            COMMUNITY_ROW, COMMUNITY_ON_ROW, OPACITY_ROW,
            TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, SHORT_ROW, RESET_ROW)

        /** A section's rows (Custom's parts only while Custom is the design). */
        /** An M3U or MAG playlist in use: no subscription to show (set as the settings open). */
        private var noSubscription = false
        private var withoutSubscription: IntArray? = null

        private fun rowsOf(s: Int): IntArray {
            val rows = SECTION_ROWS[s]
            if (noSubscription && rows.size > 0 && rows[0] == SUBSCRIPTION_ROW) {
                if (withoutSubscription == null) withoutSubscription = Arrays.copyOfRange(rows, 1, rows.size)
                return withoutSubscription!!
            }
            if (LiveTheme.style() == LiveTheme.CUSTOM) return rows
            for (id in rows) if (id == CUSTOM_BG_ROW) return THEME_PLAIN
            return rows
        }

        /** Whether the focus color picked shows: the design's focus is Glassio's (Glassio, or Custom with Glassio's focus). */
        private fun ownColor(): Boolean {
            return LiveTheme.style() == LiveTheme.ZERO || LiveTheme.style() == LiveTheme.CUSTOM && LiveTheme.customPart(LiveTheme.FOCUS) == LiveTheme.ZERO
        }

        /** The part of Custom row `id` picks (LiveTheme.COLORS…), -1: not one of them. */
        private fun partOf(id: Int): Int {
            return when (id) {
                CUSTOM_BG_ROW -> LiveTheme.COLORS
                CUSTOM_FOCUS_ROW -> LiveTheme.FOCUS
                CUSTOM_ROUND_ROW -> LiveTheme.CORNERS
                CUSTOM_LAYOUT_ROW -> LiveTheme.GUIDE
                CUSTOM_INFO_ROW -> LiveTheme.INFO
                CUSTOM_FONT_ROW -> LiveTheme.LETTERS
                else -> -1
            }
        }

        private val SECTION_ROWS: Array<IntArray> = arrayOf(
            intArrayOf(HEAD_STREAM, CHECK_ROW, FORMAT_ROW, BUFFER_ROW, RESERVE_ROW, REWIND_ANY_ROW, PLAYER_BUTTONS_ROW, OK_OPENS_ROW, STREAM_LINE_ROW, TITLE_ROW, TROUBLE_ROW, PLAYER_STAYS_ROW, REWIND_INTO_ROW, SPEED_ROW, SMALL_PIC_ROW, TUNE_CARD_ROW, PAST_BUTTONS_ROW, CATCHUP_BAR_ROW, CATCHUP_NEXT_ROW, FRAME_RATE_ROW, TUNNELING_ROW, MULTI_CHIP_ROW, MULTI_OK_ROW, MULTI_FREEZE_ROW, MERGE_ROW, HD_TWINS_ROW, AVOID_BAD_ROW, SEPARATE_ROW, HEALTH_ROW,
                HEAD_SOUND, PASSTHROUGH_ROW, AUDIO_LANG_ROW, CC_ON_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW,
                HEAD_START, BOOT_ROW, WAKE_ROW, PREVIEW_ROW, RESET_ROW),
            intArrayOf(SUGGEST_ROW, CHANNEL_SORT_ROW, CATEGORY_SORT_ROW, CHANNEL_MARK_ROW, RES_BADGE_ROW, STREAM_BADGES_ROW, BADGE_LOOK_ROW, LOGO_SOURCE_ROW, COUNTRY_ROW, VOICE_ROW, VOICE_COMMANDS_ROW, HIDE_NO_GUIDE_ROW, HISTORY_ROW, CLEAR_HISTORY_ROW, HIDDEN_ROW, HIDE_ALL_ROW, ORDER_ROW,
                RESET_ROW),
            intArrayOf(GUIDE_PAGE_ROW, GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_GREY_ROW, GUIDE_STATUS_ROW, TAGS_ROW, REPEATS_ROW, CORRECT_ROW, FIRSTS_ROW, GUIDE_HOURS_ROW, PAST_DAYS_ROW, KEEP_PAST_ROW, CATCHUP_TABLE_ROW, MATCH_NAMES_ROW, HAND_GUIDES_ROW, GUIDE_PANEL_ROW, GUIDE_SEARCH_ROW, GUIDE_START_ROW, FULL_GUIDE_ROW, DAYS_AHEAD_ROW, GUIDE_SOURCE_ROW, GUIDE_SHIFT_ROW, GUIDE_NOW_ROW,
                PREVIEW_CHANNEL_ROW, SMART_ROW, SMART_FOLLOW_ROW, SMART_NEW_ROW, SMART_ADD_ROW, RESET_ROW),
            intArrayOf(STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, THEME_ROW, CUSTOM_ROUND_ROW,
                CUSTOM_INFO_ROW, CUSTOM_FONT_ROW, CODE_ROW, SAVE_DESIGN_ROW, MY_DESIGNS_ROW, COMMUNITY_ROW, COMMUNITY_ON_ROW, OPACITY_ROW, TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, SHORT_ROW, RESET_ROW),
            intArrayOf(REMIND_LEAD_ROW, REMIND_AUTO_ROW, SNOOZE_ROW, BEST_ROW, REMIND_WATCHING_ROW, SCHEDULE_ROW, SERIES_ROW, FOLLOW_ROW, MATCH_ROW, MATCH_STYLE_ROW, UP_NEXT_ROW, SCORES_ROW, MATCH_CENTRE_ROW, SPOILER_GUARD_ROW, MOMENTS_TIMING_ROW, GOALS_ROW, CLOSE_GAMES_ROW, MATCH_NEWS_ROW, RED_CARD_ROW, ALERTS_HOME_ROW, ALERTS_QUIET_ROW,
                RESET_ROW),
            intArrayOf(RECORD_EARLY_ROW, RECORD_LATE_ROW, RECORD_OFF_ROW, LIMIT_ROW, ATTENTION_ROW, MISSED_ROW, RECORD_LIST_ROW, SERIES_RECORD_ROW, RECORDINGS_ROW, CLASHES_ROW, RECORD_DRIVE_ROW, BREAKS_ROW, BREAKS_AUTO_ROW, KEEP_DAYS_ROW, KEEP_SHOW_ROW, RESET_ROW),
            intArrayOf(HEAD_PARENTAL, PIN_ROW, LOCKED_ROW, LOCK_ADULT_ROW, AGE_ROW, UNRATED_ROW, HEAD_PROFILES, PROFILES_ROW, ASK_PROFILE_ROW, KIDS_LIMIT_ROW, KIDS_BEDTIME_ROW, KIDS_AGE_ROW, RESET_ROW),
            intArrayOf(),
            intArrayOf(SUBSCRIPTION_ROW, EXPORT_ROW, IMPORT_ROW, PLAYLISTS_ROW, ADD_PLAYLIST_ROW, WARN_ROW, TELL_ROW, SIGN_OUT_ROW))

        // MARK: - Short settings: what's changed most, the rest behind More settings

        /** Each section's short list (groups among them); null: all its rows, as they are. */
        private val SHORT: Array<IntArray?> = arrayOf(
            intArrayOf(CHECK_ROW, REWIND_ANY_ROW, BUFFER_ROW, RESERVE_ROW, AUDIO_LANG_ROW, G_PLAYER, G_CAPTIONS, G_CATCHUP, G_MULTI, G_OPEN),
            intArrayOf(SUGGEST_ROW, CHANNEL_SORT_ROW, CHANNEL_MARK_ROW, COUNTRY_ROW, RES_BADGE_ROW, HIDDEN_ROW, HIDE_ALL_ROW, ORDER_ROW),
            intArrayOf(GUIDE_PAGE_ROW, G_LOOK, DAYS_AHEAD_ROW, GUIDE_SOURCE_ROW, GUIDE_NOW_ROW, G_PAST, PREVIEW_CHANNEL_ROW, G_SMART),
            intArrayOf(STYLE_ROW, G_TIMES, THEME_ROW, TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, MY_DESIGNS_ROW, COMMUNITY_ROW, SHORT_ROW),
            intArrayOf(REMIND_LEAD_ROW, REMIND_AUTO_ROW, SCHEDULE_ROW, FOLLOW_ROW, MATCH_ROW, G_SCORES, ALERTS_HOME_ROW, SERIES_ROW),
            intArrayOf(RECORD_EARLY_ROW, RECORD_LATE_ROW, RECORD_LIST_ROW, RECORDINGS_ROW, LIMIT_ROW, RECORD_OFF_ROW, MISSED_ROW, KEEP_DAYS_ROW),
            null, null, null)

        private fun members(group: Int): IntArray? {
            return when (group) {
                G_CAPTIONS -> intArrayOf(CC_ON_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW)
                G_MULTI -> intArrayOf(MULTI_CHIP_ROW, MULTI_OK_ROW, MULTI_FREEZE_ROW)
                G_PLAYER -> intArrayOf(PLAYER_BUTTONS_ROW, OK_OPENS_ROW, STREAM_LINE_ROW, TITLE_ROW, TROUBLE_ROW, PLAYER_STAYS_ROW, REWIND_INTO_ROW, SPEED_ROW, SMALL_PIC_ROW, TUNE_CARD_ROW, PAST_BUTTONS_ROW)
                G_CATCHUP -> intArrayOf(CATCHUP_BAR_ROW, CATCHUP_NEXT_ROW)
                G_OPEN -> intArrayOf(BOOT_ROW, WAKE_ROW)
                G_LOOK -> intArrayOf(GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_GREY_ROW, GUIDE_STATUS_ROW, TAGS_ROW)
                G_PAST -> intArrayOf(PAST_DAYS_ROW, KEEP_PAST_ROW, CATCHUP_TABLE_ROW)
                G_SMART -> intArrayOf(SMART_ROW, SMART_FOLLOW_ROW, SMART_NEW_ROW, SMART_ADD_ROW)
                G_TIMES -> intArrayOf(MORNING_ROW, NIGHT_ROW, LATE_ROW)
                G_SCORES -> intArrayOf(SCORES_ROW, MATCH_CENTRE_ROW, SPOILER_GUARD_ROW, MOMENTS_TIMING_ROW, GOALS_ROW, CLOSE_GAMES_ROW, MATCH_NEWS_ROW, RED_CARD_ROW)
                else -> null
            }
        }

        private fun group(id: Int): Boolean {
            return id >= G_CAPTIONS && id <= MORE_ROW
        }

        private fun `in`(a: IntArray, id: Int): Boolean {
            for (x in a) if (x == id) return true
            return false
        }

        /** The rows a section shows: its short list, then what's been changed, then More settings. Pure. */
        @JvmStatic
        fun shortRows(all: IntArray, first: IntArray, changed: Set<Int>): IntArray {
            val o: MutableList<Int> = ArrayList()
            for (id in first) if (group(id) || `in`(all, id)) o.add(id)
            var more = false
            for (id in all) {
                if (head(id) || o.contains(id) || inGroups(first, id)) continue
                if (changed.contains(id)) o.add(id)
                else if (id != RESET_ROW) more = true
            }
            if (more) o.add(MORE_ROW)
            else if (`in`(all, RESET_ROW)) o.add(RESET_ROW)
            return ints(o)
        }

        /** More settings: every row not in the short list itself or one of its groups (what's changed too). Pure. */
        @JvmStatic
        fun moreRows(all: IntArray, first: IntArray): IntArray {
            val o: MutableList<Int> = ArrayList()
            for (id in all) if (!head(id) && !`in`(first, id) && !inGroups(first, id)) o.add(id)
            return ints(o)
        }

        private fun inGroups(first: IntArray, id: Int): Boolean {
            for (g in first) {
                val m = members(g)
                if (m != null && `in`(m, id)) return true
            }
            return false
        }

        private fun ints(l: List<Int>): IntArray {
            val a = IntArray(l.size)
            for (i in a.indices) a[i] = l[i]
            return a
        }

        /** Settings with a first value to compare (not lists, pages, nor the design's, which are kept elsewhere). */
        private fun option(id: Int): Boolean {
            return when (id) {
                STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, THEME_ROW, TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, OPACITY_ROW,
                MY_DESIGNS_ROW, COMMUNITY_ROW, CODE_ROW, SAVE_DESIGN_ROW, CHECK_ROW, HEALTH_ROW, SEPARATE_ROW,
                HIDDEN_ROW, ORDER_ROW, CLEAR_HISTORY_ROW, GUIDE_PAGE_ROW, GUIDE_SOURCE_ROW, GUIDE_NOW_ROW, HAND_GUIDES_ROW,
                SMART_ADD_ROW, SCHEDULE_ROW, SERIES_ROW, FOLLOW_ROW, RECORD_LIST_ROW, SERIES_RECORD_ROW, RECORDINGS_ROW,
                CC_ON_ROW, RECORD_DRIVE_ROW, RESET_ROW, SUBSCRIPTION_ROW, EXPORT_ROW, IMPORT_ROW, PLAYLISTS_ROW,
                ADD_PLAYLIST_ROW, SIGN_OUT_ROW, PROFILES_ROW, PIN_ROW, LOCKED_ROW -> false
                else -> partOf(id) < 0
            }
        }

        private fun head(id: Int): Boolean {
            return id >= HEAD_STREAM && id <= HEAD_PROFILES
        }

        /** What's set for later: the recordings, or everything else (reminders and their switches). */
        private fun scheduled(c: Context, recordings: Boolean): MutableList<LiveSchedule.Item> {
            val out: MutableList<LiveSchedule.Item> = ArrayList()
            for (it in LiveSchedule.all(c)) if ((it.kind!! == LiveSchedule.RECORD) == recordings) out.add(it)
            return out
        }

        /** The series rules: the recording ones, or the reminder ones. */
        private fun series(c: Context, recordings: Boolean): MutableList<LiveSeries.Rule> {
            val out: MutableList<LiveSeries.Rule> = ArrayList()
            for (r in LiveSeries.all(c)) if ((r.kind!! == LiveSchedule.RECORD) == recordings) out.add(r)
            return out
        }

        private fun sectionName(s: Int): String {
            return when (s) {
                0 -> Ui.tr("Assistindo", "Watching")
                1 -> Ui.tr("Canais", "Channels")
                2 -> Ui.tr("Guia", "Guide")
                DESIGN_SECTION -> Ui.tr("Aparência", "Look")
                REMINDERS_SECTION -> Ui.tr("Alertas", "Alerts")
                RECORDINGS_SECTION -> Ui.tr("Gravações", "Recordings")
                PARENTAL_SECTION -> Ui.tr("Família", "Family")
                KEYS_SECTION -> Ui.tr("Controle remoto", "Remote")
                else -> Ui.tr("Conta", "Account")
            }
        }

        /** Design `d`'s lettering in `r`: a big "Aa" and a line of a guide, on the background in use. */
        private fun drawLettering(c: Context, cv: Canvas, r: RectF, d: Int, p: Paint) {
            p.shader = null
            p.color = LiveTheme.bg
            cv.drawRect(r, p)
            val family = LiveTheme.family(d)
            p.color = LiveTheme.pg(0xFFF5F5F7.toInt())
            p.typeface = Ui.sample(c, family, 600 + LiveTheme.bolder(d))
            p.textSize = r.height() * 0.34f
            cv.drawText("Aa", r.left + r.width() * 0.08f, r.top + r.height() * 0.5f, p)
            p.color = LiveTheme.pg(0xB3FFFFFF.toInt())
            p.typeface = Ui.sample(c, family, 400 + LiveTheme.bolder(d))
            p.textSize = r.height() * 0.13f
            cv.drawText(Ui.time(System.currentTimeMillis()) + "  " + Ui.tr("Notícias", "News"), r.left + r.width() * 0.08f,
                r.top + r.height() * 0.78f, p)
            p.typeface = null
        }

        private fun tagsName(which: Int): String {
            return if (which == 0) Ui.tr("Todas", "All") else if (which == 1) Ui.tr("Só ao vivo e novo", "Live and new only") else Ui.tr("Desligado", "Off")
        }

        private fun snoozeName(minutes: Int): String {
            return if (minutes == 0) Ui.tr("Desligado", "Off") else "$minutes min"
        }

        private fun missedName(how: Int): String {
            return if (how == LiveOptions.MISSED_FETCHES) Ui.tr("Da reprise, sozinho", "Get from catch-up") else if (how == LiveOptions.MISSED_OFF) Ui.tr("Desligado", "Off") else Ui.tr("Perguntar", "Ask")
        }

        private fun limitName(how: Int): String {
            return if (how == LiveOptions.LIMIT_TELLS) Ui.tr("Avisar", "Tell me") else if (how == LiveOptions.LIMIT_OFF) Ui.tr("Desligado", "Off") else Ui.tr("Perguntar", "Ask")
        }

        private fun recordOffName(how: Int): String {
            return if (how == LiveOptions.OFF_BLACK) Ui.tr("Tela preta", "Black screen") else if (how == LiveOptions.OFF_TURNS_OFF) Ui.tr("Desligar", "Turn off") else Ui.tr("Perguntar", "Ask")
        }

        private fun catchupNextName(how: Int): String {
            return if (how == LiveOptions.NEXT_PANEL) Ui.tr("Painel grande", "Full panel") else if (how == LiveOptions.NEXT_OFF) Ui.tr("Desligado", "Off")
            else Ui.tr("Aviso no canto", "Corner card")
        }

        /** Glassio's switch: its purple when on, faint when off, the white knob at the side it's set to. */
        private fun switchOn(): Int { return 0xFF34C759.toInt() }

        private fun grow(rect: RectF) {
            val dx = rect.width() * 0.0175f / 2
            val dy = rect.height() * 0.035f / 2
            rect.inset(-dx, -dy)
        }

        private fun visibleRows(): Int {
            return ((1040 - TOP) / STEP).toInt()
        }

        /** A caption setting's choice `i`, in words. */
        private fun ccName(id: Int, i: Int): String {
            if (id == CC_SIZE_ROW) return if (i == 0) Ui.tr("Pequeno", "Small") else if (i == 1) Ui.tr("Médio", "Medium") else if (i == 2) Ui.tr("Grande", "Large")
            else Ui.tr("Muito grande", "Extra large")
            if (id == CC_COLOR_ROW) return if (i == 0) Ui.tr("Branco", "White") else if (i == 1) Ui.tr("Amarelo", "Yellow") else Ui.tr("Ciano", "Cyan")
            return if (i == LiveOptions.CC_BAND) Ui.tr("Faixa escura", "Dark band") else if (i == LiveOptions.CC_BOX) Ui.tr("Caixa preta", "Black box")
            else Ui.tr("Contorno", "Outline")
        }

        /** What each choice of a words setting does (null when the names say it all). */
        private fun details(id: Int): Array<String?>? {
            return when (id) {
                FORMAT_ROW -> arrayOf(Ui.tr("O que o seu provedor prefere", "What your provider prefers"),
                    Ui.tr("Estável, funciona com quase todos", "Steady, works with most providers"),
                    Ui.tr("Ajusta-se à internet; alguns canais demoram mais", "Adapts to your internet; some channels start slower"))
                BUFFER_ROW -> arrayOf(Ui.tr("Começa mais rápido", "Starts fastest"),
                    Ui.tr("Mais estável numa internet lenta", "Steadier on slow internet"),
                    Ui.tr("O mais estável; alguns segundos a mais para começar", "Steadiest; a few seconds slower to start"))
                CHANNEL_SORT_ROW -> arrayOf(Ui.tr("Como o provedor lista", "As your provider lists them"),
                    "1, 2, 3…", Ui.tr("De A a Z", "A to Z"))
                CATEGORY_SORT_ROW -> arrayOf(Ui.tr("Como o provedor lista", "As your provider lists them"), Ui.tr("De A a Z; o mesmo nome, pelo país", "A to Z; the same name by country"))
                REMIND_AUTO_ROW -> arrayOf(Ui.tr("Um aviso pergunta antes de mudar de canal", "A card asks before changing channel"),
                    Ui.tr("Muda de canal sozinho quando começa", "Changes channel by itself when it starts"))
                MATCH_ROW -> arrayOf(Ui.tr("Um lembrete quando o jogo passa ao vivo", "A reminder when the game is on live"),
                    Ui.tr("Também nas reprises e destaques", "For replays and highlights too"))
                GUIDE_FOCUS_ROW -> arrayOf(Ui.tr("Mais claro, com um contorno", "Lighter, with an outline"), Ui.tr("A ficha inteira na cor do tema", "The whole tile in the theme's color"))
                GUIDE_LOGOS_ROW -> arrayOf(Ui.tr("O nome ao lado, em duas linhas", "The name beside it, on two lines"), Ui.tr("O nome numa linha", "The name on one line"))
                GUIDE_SIZE_ROW -> arrayOf(Ui.tr("Linhas maiores, fáceis de ler de longe", "Bigger rows, easy to read from afar"),
                    Ui.tr("Linhas menores: mais canais na tela", "Smaller rows: more channels on screen"))
                GUIDE_ALIGN_ROW -> arrayOf(Ui.tr("Logos e nomes alinhados à esquerda da coluna", "Logos and names lined up at the column's left"),
                    Ui.tr("Logos e nomes no meio da coluna", "Logos and names in the middle of the column"))
                PLAYER_LOGO_ROW -> arrayOf(Ui.tr("Sempre no mesmo lugar, centrado", "Always in the same place, centered"),
                    Ui.tr("Centrado no título e na sinopse ao lado", "Centered on the title and synopsis beside it"))
                CATCHUP_BAR_ROW -> arrayOf(Ui.tr("O tempo visto e o que falta, Começar do início e Próximo programa", "Time gone and left, Start over and Next show"),
                    Ui.tr("Os botões de pular e as horas, como antes", "The skip buttons and clock times, as before"))
                MULTI_OK_ROW -> arrayOf(Ui.tr("Voltar fecha a Multivisão", "Back closes Multiview"), Ui.tr("Voltar abre em tela cheia", "Back opens it full screen"))
                MISSED_ROW -> arrayOf(Ui.tr("Oferece na página Gravações", "Offers it on the Recordings page"),
                    Ui.tr("Grava da reprise quando há um canal livre", "Records it from catch-up when there's a stream"),
                    Ui.tr("Não oferece", "Doesn't offer it"))
                LIMIT_ROW -> arrayOf(Ui.tr("Pergunta o que fazer", "Asks what gives way"),
                    Ui.tr("Um aviso curto, e segue", "A short notice, then it goes ahead"),
                    Ui.tr("Segue sem avisar", "Goes ahead without a word"))
                RECORD_OFF_ROW -> arrayOf(Ui.tr("A TV volta a ligar e pergunta; em 8 segundos, tela preta", "The TV comes back on and asks; black after 8 seconds"),
                    Ui.tr("Preta na hora; a TV desliga quando a gravação termina", "Black at once; the TV turns off when the recording ends"),
                    Ui.tr("A gravação pode parar", "The recording may stop"))
                CATCHUP_NEXT_ROW -> arrayOf(Ui.tr("Nos últimos 10 segundos, sem cobrir a imagem", "In the last 10 seconds, without covering the picture"),
                    Ui.tr("No fim, na parte de baixo da tela", "At the end, across the bottom of the screen"),
                    Ui.tr("No fim, o canal ao vivo", "At the end, the channel live"))
                LOGO_SOURCE_ROW -> arrayOf(Ui.tr("Os logos que o seu provedor manda", "The logos your provider sends"),
                    Ui.tr("Os do guia completo (XMLTV), quando ligado", "The full guide's (XMLTV), when it's on"),
                    Ui.tr("iptv-org: nítidos, pelo nome e país do canal; baixa uns 14 MB por semana",
                        "iptv-org: sharp, found by the channel's name and country; fetches about 14 MB a week"))
                MATCH_STYLE_ROW -> arrayOf(Ui.tr("Um painel com cada canal que mostra o jogo agora, para escolher",
                    "A panel with each channel showing the match now, to pick one"),
                    Ui.tr("Um aviso com o canal do jogo, como os lembretes", "A card with the match's channel, as reminders are"))
                HOME_ROW -> arrayOf(Ui.tr("Abre no que você assistia por último", "Opens on what you watched last"),
                    Ui.tr("Abre na página Início da TV ao vivo", "Opens on Live TV's Home page"))
                else -> null
            }
        }

        /** A number setting's value `v` in words, as its row shows it. */
        private fun numberName(id: Int, v: Int): String {
            when (id) {
                GUIDE_HOURS_ROW -> return "$v h"
                PAST_DAYS_ROW -> return if (v == 0) Ui.tr("Nenhum", "None") else v.toString() + " " + (if (v == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
                DAYS_AHEAD_ROW -> return v.toString() + " " + (if (v == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
                GUIDE_SHIFT_ROW -> return LiveOptions.shiftName(v)
                REMIND_LEAD_ROW -> return if (v == 0) Ui.tr("Na hora", "As it starts") else "$v min"
                RECORD_EARLY_ROW -> return if (v == 0) Ui.tr("Na hora", "On time") else v.toString() + Ui.tr(" min antes", " min early")
                RECORD_LATE_ROW -> return if (v == 0) Ui.tr("Até o fim", "Until the end") else v.toString() + Ui.tr(" min depois", " min after")
                KEEP_DAYS_ROW -> return if (v == 0) Ui.tr("Desligado", "Off") else v.toString() + " " + Ui.tr("dias", "days")
                KEEP_SHOW_ROW -> return if (v == 0) Ui.tr("Todas", "All") else v.toString()
                OPACITY_ROW -> return if (v >= 100) Ui.tr("Sólido", "Solid") else "$v%"
                TEXT_SCALE_ROW -> return if (v <= 0) Ui.tr("Como no Glassio", "Like Glassio") else if (v >= 130) Ui.tr("Maior", "Larger") else if (v >= 115) Ui.tr("Grande", "Large") else Ui.tr("Normal", "Normal")
                AGE_ROW -> return if (v <= 0) Ui.tr("Desligado", "Off") else "$v+"
                KIDS_LIMIT_ROW -> {
                    if (v <= 0) return Ui.tr("Sem limite", "No limit")
                    return if (v < 60) "$v min" else if (v % 60 == 0) (v / 60).toString() + " h" else (v / 60).toString() + " h " + v % 60 + " min"
                }
                KIDS_BEDTIME_ROW -> {
                    if (v <= 0) return Ui.tr("Desligado", "Off")
                    val at = Calendar.getInstance()
                    at.set(Calendar.HOUR_OF_DAY, v)
                    at.set(Calendar.MINUTE, 0)
                    return Ui.time(at.timeInMillis)
                }
                KIDS_AGE_ROW -> return if (v <= 0) Ui.tr("Como o perfil principal", "As the main lock") else "$v+"
                else -> return v.toString()
            }
        }

        /** Reset this section: asked first, then its settings as they first were. */
        /**
         * A new guide offset: the channels' saved guides (moved by the old one) are dropped and fetched again, and the
         * guide redrawn. Reminders and recordings already set keep their times.
         */
        /** Compact or comfortable rows: the layout again, at once. */
        private fun channelMarkName(mark: Int): String {
            return if (mark == LiveOptions.MARK_NUMBER) Ui.tr("Número", "Number")
            else if (mark == LiveOptions.MARK_BOTH) Ui.tr("Logo e número", "Logo and number") else Ui.tr("Logo", "Logo")
        }

        private fun logoSourceName(source: Int): String {
            return when (source) {
                LiveOptions.LOGOS_GUIDE -> Ui.tr("Guia (EPG)", "TV guide (EPG)")
                LiveOptions.LOGOS_PUBLIC -> Ui.tr("Base pública", "Public database")
                else -> Ui.tr("Provedor", "Provider")
            }
        }

        private fun onOff(on: Boolean): String {
            return if (on) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")
        }

        /** The row's value: what's on ("Provider + 2 links"). */
        private fun guideSourcesValue(c: Context): String {
            val provider = LiveGuideSources.provider(c)
            var on = 0
            for (l in LiveGuideSources.links(c)) if (l.on) on++
            val links = if (on == 0) "" else on.toString() + " " + (if (on == 1) Ui.tr("link", "link") else Ui.tr("links", "links"))
            if (provider && on > 0) return Ui.tr("Provedor", "Provider") + " + " + links
            if (provider) return Ui.tr("Provedor", "Provider")
            return if (on > 0) links else Ui.tr("Nenhuma", "None")
        }
    }
    /** The group open in the section (its rows), MORE_ROW, or 0: the section's own list. */
    private var group = 0
    /** The rows on screen (shown), read as they open: a row changed stays where it is. */
    private var shownRows: IntArray? = null
    private var shownFor = -1

    private fun isShort(): Boolean {
        return LiveOptions.shortSettings(context()) && section < SHORT.size && SHORT[section] != null
    }

    private fun shown(): IntArray {
        val all = rowsOf(section)
        if (!isShort()) return all
        val key = section * 1000 + group + (if (LiveTheme.style() == LiveTheme.CUSTOM) 500_000 else 0)
        if (shownRows == null || shownFor != key) {
            shownFor = key
            shownRows = if (group == MORE_ROW) moreRows(all, SHORT[section]!!) else if (group != 0) members(group) else shortRows(all, SHORT[section]!!, changed())
        }
        return shownRows!!
    }

    /** The settings not as they first are. */
    private val changed: MutableSet<Int> = HashSet()
    private var firstValues: SparseArray<String>? = null
    /** Reading the first values: this in place of the app's own (nothing saved in it). */
    private var fresh: Context? = null

    private fun changed(): MutableSet<Int> {
        if (firstValues == null) {
            firstValues = SparseArray()
            fresh = Fresh(view.context)
            try {
                for (rows in SECTION_ROWS) for (id in rows) {
                    if (head(id) || !option(id)) continue
                    try {
                        firstValues!!.put(id, computeRowValue(id))
                    } catch (ignored: RuntimeException) {
                    }
                }
            } finally {
                fresh = null
            }
        }
        changed.clear()
        val fv = firstValues!!
        for (i in 0 until fv.size()) {
            val id = fv.keyAt(i)
            try {
                if (!fv.valueAt(i).equals(computeRowValue(id))) changed.add(id)
            } catch (ignored: RuntimeException) {
            }
        }
        return changed
    }

    /** The app as on its first day: its settings' files and flags empty. */
    private class Fresh(c: Context) : ContextWrapper(c.applicationContext) {
        override fun getApplicationContext(): Context {
            return this
        }

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            return super.getSharedPreferences(if (name.startsWith("live-")) "first-day" else name, mode)
        }

        override fun getFilesDir(): File {
            val dir = File(cacheDir, "first-day")
            dir.mkdirs()
            return dir
        }
    }

    /** Changed, or a group with something changed in it. */
    private fun dotted(id: Int): Boolean {
        val m = members(id) ?: return changed.contains(id)
        for (x in m) if (changed.contains(x)) return true
        return false
    }

    private fun groupLabel(id: Int): String {
        return when (id) {
            G_CAPTIONS -> Ui.tr("Legendas", "Captions")
            G_MULTI -> Ui.tr("Multivisão", "Multiview")
            G_PLAYER -> Ui.tr("Player", "Player")
            G_CATCHUP -> Ui.tr("Reprises", "Catch-up")
            G_OPEN -> Ui.tr("Abrir a TV ao vivo sozinha", "Open Live TV by itself")
            G_LOOK -> Ui.tr("Aparência do guia", "Guide look")
            G_PAST -> Ui.tr("Programas passados", "Past shows")
            G_SMART -> Ui.tr("Canais inteligentes", "Smart channels")
            G_TIMES -> Ui.tr("Design por hora do dia", "Design by time of day")
            G_SCORES -> Ui.tr("Placar e jogos", "Scores and matches")
            else -> Ui.tr("Mais ajustes", "More settings")
        }
    }

    /** What's in a group, for the panel beside it. */
    private fun groupNames(id: Int): String {
        val rows = if (id == MORE_ROW) moreRows(rowsOf(section), SHORT[section]!!) else members(id)!!
        val s = StringBuilder()
        for (r in rows) if (r != RESET_ROW) s.append(if (s.length > 0) ", " else "").append(rowLabel(r))
        return s.toString() + "."
    }

    /** The section open (ROWS). */
    private var section = 0

    private var screen = MAIN
    private var focus = 0
    private var top = 0
    /** On the first screen: where the focus is (LiveSettingsHome). */
    private var homeFocus = LiveSettingsHome.FIRST_SECTION
    /** In a section: the focus on the list of sections (Back from the rows), ▲ ▼ going through them. */
    private var onRail = false
    private val window = Path()
    private val windowBox = RectF()
    private lateinit var panelTitle: Paint
    private lateinit var panelText: TextPaint
    private var panelLayout: StaticLayout? = null
    private var panelShown: String? = null
    private val home = LiveSettingsHome()
    private val pages: LiveSettingsPages = LiveSettingsPages(live, view, home, LiveSettingsPages.Shift { dir ->
        val c = context()
        shiftGuide(c, LiveOptions.step(LiveOptions.GUIDE_SHIFTS, LiveOptions.guideShiftMinutes(c), dir))
    })
    private val gallery: LiveSettingsGallery = LiveSettingsGallery(view, home, object : LiveSettingsGallery.Host {
        override fun use(style: Int) {
            val c = context()
            LiveTheme.setStyle(c, style)
            restyled(c)
            view.invalidate()
        }

        override fun timeRow(row: Int) {
            choose(context(), if (row == 0) MORNING_ROW else if (row == 1) NIGHT_ROW else LATE_ROW)
        }

        override fun moreOptions() {
            section = DESIGN_SECTION
            show(ROWS, 1)
        }
    })
    /** The gallery was opened from Look's rows (Back goes there), not the first screen. */
    private var galleryFromRows = false
    /** In the favorites' order: the focused one is picked up (↑ ↓ move it). */
    private var carrying = false
    private val row = Spring(0.22f, 0.86f, 0f)
    private val scroll = Spring(0.3f, 1f, 0f)

    private var k = 0f
    private var styleHint: TextPaint? = null
    private var styleHintLayout: StaticLayout? = null
    private var styleHintText: String? = null
    private var plainHint: TextPaint? = null
    private var plainHintLayout: StaticLayout? = null
    private var plainHintText: String? = null
    private lateinit var heading: Paint
    private lateinit var label: Paint
    private lateinit var labelOn: Paint
    private lateinit var value: Paint
    private lateinit var valueOn: Paint
    private lateinit var hint: Paint
    private lateinit var fill: Paint
    private lateinit var glow: Paint
    private lateinit var railLabel: Paint
    private lateinit var detailTitle: Paint
    private lateinit var previewLabel: Paint
    private lateinit var previewValue: Paint
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        stroke.style = Paint.Style.STROKE
    }

    private lateinit var detailText: TextPaint
    /** The background's opacity in percent (Settings background), read when the settings open. */
    private var opacity = 50
    private val fit = TextPaint()
    private val r = RectF()
    private val focusRect = RectF()

    fun size(scale: Float) {
        k = scale
        home.size(scale)
        pages.size(scale)
        gallery.size(scale)
        frame()
        panelTitle = Ui.text(Ui.displaySemibold, 36 * k, LiveTheme.pg(WHITE))
        panelText = TextPaint(Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xF2FFFFFF.toInt())))
        panelLayout = null
        styleHint = null       // the style's lettering may have changed
        styleHintLayout = null
        plainHint = null
        plainHintLayout = null
        heading = Ui.text(Ui.displaySemibold, 44 * k, LiveTheme.pg(WHITE))
        label = Ui.text(Ui.medium, 28 * k, LiveTheme.pg(0xF2FFFFFF.toInt()))
        labelOn = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(WHITE))
        value = Ui.text(Ui.medium, 26 * k, LiveTheme.pg(0xBFFFFFFF.toInt()))
        value.textAlign = Paint.Align.RIGHT
        valueOn = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xEBFFFFFF.toInt()))
        valueOn.textAlign = Paint.Align.RIGHT
        hint = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        fill = Paint(Paint.ANTI_ALIAS_FLAG)
        glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.color = WHITE
        glow.setShadowLayer(26 * k, 0f, 10 * k, 0x80000000.toInt())
        railLabel = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(WHITE))
        detailTitle = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(WHITE))
        detailText = TextPaint(Ui.text(Ui.regular, 29 * k, LiveTheme.pg(0xCCFFFFFF.toInt())))
        previewLabel = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        previewValue = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        previewValue.textAlign = Paint.Align.RIGHT
    }

    /** Opening: where it was left last time (its section, and inside one the row), else the first list's first row. */
    /** Opened right on a section (from Glassio's Settings): Back from it closes the settings. */
    private var direct = false

    /** Straight to section [s] (Glassio's Settings › Live TV). */
    fun openAt(s: Int) {
        direct = true
        openSection(Math.max(0, Math.min(SECTION_ROWS.size - 1, s)), 0)
    }

    fun open() {
        direct = false
        screen = MAIN
        top = 0
        focus = top
        carrying = false
        onSearch = false
        row.snap(0f)
        scroll.snap(0f)
        opacity = LiveOptions.panelOpacity(context())
        noSubscription = !Xtream.kind(context()).equals(Xtream.XTREAM)
        val sec = context().getSharedPreferences("live-ui", Context.MODE_PRIVATE).getInt("settingsPage", 0)
        homeFocus = LiveSettingsHome.FIRST_SECTION + Math.max(0, Math.min(SECTION_ROWS.size - 1, sec))
        pages.countGuide()
        Thread({       // the week's stops, for the Connection card
            weekStops = LiveCheck(live, view).weekStops()
            view.postInvalidate()
        }, "settings-health").start()
        announce()
    }

    @Volatile
    private var weekStops = -1

    /** The gap in the background for the live window, where this screen has it. */
    private fun frame() {
        val box = if (screen == GALLERY) LiveSettingsGallery.BOX else floatArrayOf(WIN_X, WIN_Y, WIN_W, WIN_H)
        windowBox.set(box[0] * k, box[1] * k, (box[0] + box[2]) * k, (box[1] + box[3]) * k)
        window.reset()
        window.addRoundRect(windowBox, 20 * k, 20 * k, Path.Direction.CW)
    }

    /** On a whole-screen page (no column beside it): messages go in the middle of the screen. */
    fun wide(): Boolean {
        return screen == MAIN || screen == CHECK || screen == GUIDE_PAGE
    }

    /** Closing: where it is, for next time. */
    fun closed() {
        pages.closeCheck()
        live.setWindow(null)
        val sec = if (screen == MAIN) Math.max(0, homeFocus - LiveSettingsHome.FIRST_SECTION) else marked()
        context().getSharedPreferences("live-ui", Context.MODE_PRIVATE).edit().putInt("settingsPage", sec).apply()
    }

    fun step(dt: Float): Boolean {
        return row.step(dt) or scroll.step(dt)
    }

    private fun context(): Context {
        return fresh ?: view.context
    }

    // MARK: - The lists

    private fun count(): Int {
        return when (screen) {
            HIDDEN, LOCKED -> view.providerCategories().size
            BUTTONS -> LiveOverlay.BAR.size
            ORDER -> favorites().size
            SCHEDULE -> scheduled.size
            SERIES -> series.size
            FOLLOWING -> following.size
            SEPARATE -> separate.size
            ROWS -> shown().size
            KEYS -> LiveKeys.SLOTS.size
            else -> SECTION_ROWS.size
        }
    }

    /** Reminders and recordings set for later (read when their list opens). */
    private var scheduled: MutableList<LiveSchedule.Item> = ArrayList()
    /** The schedule and series lists open on the recordings (else the reminders). */
    private var listRecordings = false

    /** The series (read when their list opens). */
    private var series: MutableList<LiveSeries.Rule> = ArrayList()
    private var following: MutableList<String> = ArrayList()
    /** The channels kept apart from their similar ones, {group, name} (read when their list opens). */
    private var separate: MutableList<Array<String>> = ArrayList()

    private fun favorites(): MutableList<Xtream.Channel> {
        val l = view.lineup()
        return if (l == null || l.categories.isEmpty()) ArrayList() else l.categories[0].channels
    }

    private fun title(): String {
        return when (screen) {
            HIDDEN -> Ui.tr("Categorias ocultas", "Hidden categories")
            BUTTONS -> Ui.tr("Botões do player", "Player buttons")
            ORDER -> Ui.tr("Ordem dos favoritos", "Favorites order")
            LOCKED -> Ui.tr("Categorias bloqueadas", "Locked categories")
            SCHEDULE -> if (listRecordings) Ui.tr("Gravações marcadas", "Scheduled recordings") else Ui.tr("Lembretes marcados", "Reminders set")
            SERIES -> if (listRecordings) Ui.tr("Gravações de séries", "Series recordings") else Ui.tr("Lembretes de séries", "Series reminders")
            FOLLOWING -> Ui.tr("Seguindo", "Following")
            SEPARATE -> Ui.tr("Mantidos separados", "Kept separate")
            ROWS -> if (isShort() && group != 0) sectionName(section) + "  ›  " + groupLabel(group) else sectionName(section)
            KEYS -> sectionName(KEYS_SECTION)
            else -> Ui.tr("Ajustes da TV ao vivo", "Live TV settings")
        }
    }

    private fun label(i: Int): String? {
        if (screen == HIDDEN || screen == LOCKED) return view.providerCategories()[i].name
        if (screen == SCHEDULE) {
            val it = scheduled[i]
            return if (it.title.isEmpty()) view.nameWithCountry(it.ch) else it.title
        }
        if (screen == BUTTONS) return LiveOverlay.barName(LiveOptions.playerOrder(context())[i])
        if (screen == SEPARATE) return separate[i][1]
        if (screen == SERIES) return series[i].title
        if (screen == FOLLOWING) return following[i]
        if (screen == ORDER) {
            val ch = favorites()[i]
            return view.numberAndName(ch, "   ")
        }
        if (screen == MAIN) return sectionName(i)
        if (screen == KEYS) return LiveKeys.slotName(LiveKeys.SLOTS[i])
        return rowLabel(shown()[i])
    }

    /** The setting row `i` (a section's ROWS id). */
    private fun rowLabel(i: Int): String {
        if (group(i)) return groupLabel(i)
        return when (i) {
            PLAYER_BUTTONS_ROW -> Ui.tr("Botões do player", "Player buttons")
            OK_OPENS_ROW -> Ui.tr("OK abre em", "OK opens on")
            STREAM_LINE_ROW -> Ui.tr("Detalhes do sinal na barra", "Stream details on the bar")
            TROUBLE_ROW -> Ui.tr("Ajuda quando um canal fica parando", "Help when a channel keeps stopping")
            REWIND_INTO_ROW -> Ui.tr("Voltar até a reprise", "Rewind into catch-up")
            SMALL_PIC_ROW -> Ui.tr("Imagem menor ao lado dos cartões", "Smaller picture beside cards")
            TUNE_CARD_ROW -> Ui.tr("Cartão do canal ao sintonizar", "Channel card after tuning")
            PAST_BUTTONS_ROW -> Ui.tr("Os mesmos botões nas reprises", "Same buttons on past shows")
            SPEED_ROW -> Ui.tr("Alcançar o ao vivo mais rápido", "Catch up faster")
            RESERVE_ROW -> Ui.tr("Reserva ao vivo", "Live reserve")
            TITLE_ROW -> Ui.tr("Títulos longos", "Long titles")
            PLAYER_STAYS_ROW -> Ui.tr("O player fica na tela", "Player stays up")
            HIDE_ALL_ROW -> Ui.tr("Ocultar em todo lugar", "Hide everywhere")
            TAGS_ROW -> Ui.tr("Etiquetas do guia", "Guide tags")
            REPEATS_ROW -> Ui.tr("Descobrir as reprises", "Work out repeats")
            CORRECT_ROW -> Ui.tr("Corrigir etiquetas erradas", "Correct wrong tags")
            FIRSTS_ROW -> Ui.tr("Estreias e finais", "Premieres and finales")
            SNOOZE_ROW -> Ui.tr("Adiar um lembrete", "Reminder snooze")
            BEST_ROW -> Ui.tr("O melhor canal para os jogos", "Best channel for matches")
            WARN_ROW -> Ui.tr("Avisar antes de mudar de lista", "Warn before switching")
            TELL_ROW -> Ui.tr("Avisar das outras listas", "Tell me about other playlists")
            SHORT_ROW -> Ui.tr("Ajustes curtos", "Short settings")
            SUGGEST_ROW -> Ui.tr("Sugerir favoritos", "Suggest favorites")
            FORMAT_ROW -> Ui.tr("Formato do vídeo", "Stream format")
            BUFFER_ROW -> Ui.tr("Buffer", "Buffer")
            FRAME_RATE_ROW -> Ui.tr("Taxa de quadros automática", "Auto frame rate")
            REWIND_ANY_ROW -> Ui.tr("Voltar em qualquer canal", "Rewind any channel")
            PASSTHROUGH_ROW -> Ui.tr("Áudio direto (passthrough)", "Audio passthrough")
            AUDIO_LANG_ROW -> Ui.tr("Idioma do áudio", "Audio language")
            TUNNELING_ROW -> Ui.tr("Reprodução em túnel", "Tunneled playback")
            MERGE_ROW -> Ui.tr("Juntar canais parecidos", "Merge similar channels")
            GUIDE_HOURS_ROW -> Ui.tr("Atualizar o guia a cada", "Update the guide every")
            PAST_DAYS_ROW -> Ui.tr("Dias passados no guia", "Past days to keep in the guide")
            GUIDE_START_ROW -> Ui.tr("Atualizar o guia ao abrir", "Update the guide on start")
            FULL_GUIDE_ROW -> Ui.tr("Guia completo (XMLTV)", "Full guide (XMLTV)")
            MATCH_CENTRE_ROW -> Ui.tr("Central da partida", "Match Centre")
            SMART_ROW -> Ui.tr("Canais inteligentes", "Smart channels")
            SMART_FOLLOW_ROW -> Ui.tr("Ao vivo dos times que você segue", "Live from teams you follow")
            SMART_NEW_ROW -> Ui.tr("Episódios novos hoje", "New episodes tonight")
            SMART_ADD_ROW -> Ui.tr("Adicionar um canal inteligente", "Add a Smart channel")
            KEEP_PAST_ROW -> Ui.tr("Guardar programas passados", "Keep past shows through updates")
            CATCHUP_TABLE_ROW -> Ui.tr("Mais passado nos canais com reprise", "Older shows on catch-up channels")
            MATCH_NAMES_ROW -> Ui.tr("Achar o guia pelo nome", "Find guides by channel name")
            HD_TWINS_ROW -> Ui.tr("Versão HD dos canais SD", "HD versions of SD channels")
            AVOID_BAD_ROW -> Ui.tr("Evitar fontes com problemas", "Avoid sources that keep failing")
            CLASHES_ROW -> Ui.tr("Avisar sobre conflitos de gravação", "Warn about recording clashes")
            RECORD_DRIVE_ROW -> Ui.tr("Gravar no drive USB", "Record to a USB drive")
            DAYS_AHEAD_ROW -> Ui.tr("Dias à frente no guia", "Days ahead in the guide")
            GUIDE_SHIFT_ROW -> Ui.tr("Ajustar o horário do guia", "Guide time offset")
            GUIDE_FOCUS_ROW -> Ui.tr("Foco do guia", "Guide focus")
            GUIDE_LOGOS_ROW -> Ui.tr("Logos do guia", "Guide logos")
            GUIDE_GREY_ROW -> Ui.tr("Espaços cinza no guia", "Grey placeholders")
            GUIDE_STATUS_ROW -> Ui.tr("Linha de estado do guia", "Guide status line")
            GUIDE_SIZE_ROW -> Ui.tr("Tamanho do guia", "Guide size")
            GUIDE_ALIGN_ROW -> Ui.tr("Logos e nomes no guia", "Logos and names in the guide")
            PLAYER_LOGO_ROW -> Ui.tr("Logo no player", "Logo in the player")
            CATCHUP_BAR_ROW -> Ui.tr("Barra do player nas reprises", "Catch-up player bar")
            CATCHUP_NEXT_ROW -> Ui.tr("A seguir nas reprises", "Up next on catch-up")
            ATTENTION_ROW -> Ui.tr("Fileira Precisam de atenção", "Needs attention row")
            MISSED_ROW -> Ui.tr("Gravações perdidas", "Missed recordings")
            LIMIT_ROW -> Ui.tr("Sem canal livre na conta", "When there's no stream to spare")
            RECORD_OFF_ROW -> Ui.tr("TV desligada durante uma gravação", "TV turned off while recording")
            LOGO_SOURCE_ROW -> Ui.tr("Logos dos canais", "Channel logos")
            CHANNEL_MARK_ROW -> Ui.tr("Ao lado do nome do canal", "Beside the channel's name")
            GUIDE_SOURCE_ROW -> Ui.tr("Fontes do guia", "Guide sources")
            GUIDE_NOW_ROW -> Ui.tr("Atualizar o guia completo agora", "Update the full guide now")
            BOOT_ROW -> Ui.tr("Abrir quando a TV liga", "Open when the TV starts")
            WAKE_ROW -> Ui.tr("Abrir quando a TV acorda", "Open when the TV wakes up")
            HOME_ROW -> Ui.tr("Abrir em", "Open on")
            PREVIEW_ROW -> Ui.tr("Prévias no Início", "Previews on the home screen")
            CHANNEL_SORT_ROW -> Ui.tr("Ordenar canais", "Sort channels")
            CATEGORY_SORT_ROW -> Ui.tr("Ordenar categorias", "Sort categories")
            COUNTRY_ROW -> Ui.tr("Etiquetas de país", "Country tags")
            VOICE_ROW -> Ui.tr("Canais por voz e na busca da TV", "Channels by voice and TV search")
            VOICE_COMMANDS_ROW -> Ui.tr("Comandos de voz", "Voice commands")
            RES_BADGE_ROW -> Ui.tr("Selos de resolução", "Resolution badges")
            STREAM_BADGES_ROW -> Ui.tr("Selos do sinal em figuras", "Stream badges as pictures")
            BADGE_LOOK_ROW -> Ui.tr("Selos na cor da aparência", "Badges in the look's colour")
            HAND_GUIDES_ROW -> Ui.tr("Guias escolhidos à mão", "Guides chosen by hand")
            GUIDE_SEARCH_ROW -> Ui.tr("Busca do guia", "Guide search")
            GUIDE_PANEL_ROW -> Ui.tr("Painel do guia", "Guide panel")
            SCHEDULE_ROW -> Ui.tr("Lembretes marcados", "Reminders set")
            RECORD_LIST_ROW -> Ui.tr("Gravações marcadas", "Scheduled recordings")
            RECORDINGS_ROW -> Ui.tr("Programas gravados", "Recorded shows")
            REMIND_LEAD_ROW -> Ui.tr("Lembrar antes", "Remind me before")
            RECORD_EARLY_ROW -> Ui.tr("Começar a gravar", "Start recordings")
            RECORD_LATE_ROW -> Ui.tr("Continuar gravando", "Keep recording")
            KEEP_DAYS_ROW -> Ui.tr("Apagar gravações antigas", "Delete old recordings")
            KEEP_SHOW_ROW -> Ui.tr("Guardar por programa", "Keep per show")
            HIDE_NO_GUIDE_ROW -> Ui.tr("Ocultar canais sem guia", "Hide channels with no guide")
            LOCK_ADULT_ROW -> Ui.tr("Bloquear categorias adultas", "Lock adult categories")
            SERIES_ROW -> Ui.tr("Lembretes de séries", "Series reminders")
            SERIES_RECORD_ROW -> Ui.tr("Gravações de séries", "Series recordings")
            FOLLOW_ROW -> Ui.tr("Seguindo", "Following")
            MATCH_ROW -> Ui.tr("Alertas de jogos", "Match alerts")
            MATCH_STYLE_ROW -> Ui.tr("Alerta de jogo mostra", "A match alert shows")
            REMIND_WATCHING_ROW -> Ui.tr("Lembrar no canal que estou vendo", "Remind me on the channel I'm watching")
            SCORES_ROW -> Ui.tr("Placar ao vivo", "Live scores")
            SPOILER_GUARD_ROW -> Ui.tr("Esconder placar nas reprises", "Hide scores on catch-up")
            MOMENTS_TIMING_ROW -> Ui.tr("Momentos: quando", "Moments timing")
            UP_NEXT_ROW -> Ui.tr("Cartão A seguir", "Up next card")
            BREAKS_ROW -> Ui.tr("Achar os intervalos comerciais", "Find ad breaks")
            BREAKS_AUTO_ROW -> Ui.tr("Pular os intervalos sozinho", "Skip ad breaks by themselves")
            PREVIEW_CHANNEL_ROW -> Ui.tr("Prévia do canal no guia", "Channel preview in the guide")
            MULTI_OK_ROW -> Ui.tr("OK na Multivisão", "OK in Multiview")
            MULTI_FREEZE_ROW -> Ui.tr("Reconectar imagens paradas", "Reconnect frozen pictures")
            MULTI_CHIP_ROW -> Ui.tr("Multivisão no chip de vídeo", "Multiview on the video chip")
            CLOSE_GAMES_ROW -> Ui.tr("Jogos apertados", "Close games")
            ALERTS_HOME_ROW -> Ui.tr("Avisos na tela inicial", "Alerts on the home screen")
            ALERTS_QUIET_ROW -> Ui.tr("Silêncio em jogos gravando", "Quiet for matches being recorded")
            GOALS_ROW -> Ui.tr("Avisos de gol", "Goal alerts")
            MATCH_NEWS_ROW -> Ui.tr("Intervalo e fim de jogo", "Half-time and full-time")
            RED_CARD_ROW -> Ui.tr("Cartões vermelhos", "Red cards")
            THEME_ROW -> Ui.tr("Cor do foco", "Focus color")
            STYLE_ROW -> Ui.tr("Design", "Design")
            NIGHT_ROW -> Ui.tr("Design à noite", "Design at night")
            MORNING_ROW -> Ui.tr("Design de manhã", "Design in the morning")
            LATE_ROW -> Ui.tr("Design de madrugada", "Design late at night")
            CODE_ROW -> Ui.tr("Código do design", "Design code")
            SAVE_DESIGN_ROW -> Ui.tr("Guardar este design", "Save this design")
            MY_DESIGNS_ROW -> Ui.tr("Meus designs", "My designs")
            COMMUNITY_ROW -> Ui.tr("Designs da comunidade", "Community designs")
            COMMUNITY_ON_ROW -> Ui.tr("Mostrar os designs da comunidade", "Show community designs")
            RESET_ROW -> Ui.tr("Voltar ao padrão desta seção", "Reset this section")
            CHECK_ROW -> Ui.tr("Verificar a conexão", "Connection check")
            GUIDE_PAGE_ROW -> Ui.tr("Saúde do guia", "Guide health")
            HEAD_STREAM -> Ui.tr("Sinal", "Stream")
            HEAD_SOUND -> Ui.tr("Som e legendas", "Sound and subtitles")
            HEAD_START -> Ui.tr("Abertura", "Start-up")
            HEAD_PARENTAL -> Ui.tr("Controle dos pais", "Parental controls")
            HEAD_PROFILES -> Ui.tr("Perfis", "Profiles")
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> LiveTheme.partName(partOf(i))
            OPACITY_ROW -> Ui.tr("Fundo dos ajustes", "Settings background")
            TEXT_SCALE_ROW -> Ui.tr("Tamanho do texto", "Text size")
            HIGH_CONTRAST_ROW -> Ui.tr("Alto contraste", "High contrast")
            CC_ON_ROW -> Ui.tr("Legendas", "Captions")
            CC_SIZE_ROW -> Ui.tr("Tamanho", "Size")
            CC_STYLE_ROW -> Ui.tr("Fundo", "Background")
            CC_COLOR_ROW -> Ui.tr("Cor do texto", "Text color")
            PLAYLISTS_ROW -> Ui.tr("Listas", "Playlists")
            PROFILES_ROW -> Ui.tr("Perfis", "Profiles")
            SUBSCRIPTION_ROW -> Ui.tr("Assinatura", "Subscription")
            HEALTH_ROW -> Ui.tr("Saúde dos canais", "Stream health")
            ASK_PROFILE_ROW -> Ui.tr("Perguntar quem está assistindo", "Ask who's watching")
            ADD_PLAYLIST_ROW -> Ui.tr("Adicionar uma lista", "Add a playlist")
            HISTORY_ROW -> Ui.tr("Canais no Histórico", "Channels in History")
            CLEAR_HISTORY_ROW -> Ui.tr("Limpar o Histórico", "Clear History")
            EXPORT_ROW -> Ui.tr("Fazer backup de tudo", "Back up everything")
            IMPORT_ROW -> Ui.tr("Restaurar o backup", "Restore the backup")
            REMIND_AUTO_ROW -> Ui.tr("Quando o programa começa", "When the show starts")
            SEPARATE_ROW -> Ui.tr("Mantidos separados", "Kept separate")
            HIDDEN_ROW -> Ui.tr("Categorias ocultas", "Hidden categories")
            ORDER_ROW -> Ui.tr("Ordem dos favoritos", "Favorites order")
            PIN_ROW -> Ui.tr("PIN dos pais", "Parental PIN")
            LOCKED_ROW -> Ui.tr("Categorias bloqueadas", "Locked categories")
            AGE_ROW -> Ui.tr("Bloquear programas para maiores de", "Lock shows rated")
            UNRATED_ROW -> Ui.tr("Programas sem classificação pedem o PIN", "Shows with no rating need the PIN")
            KIDS_LIMIT_ROW -> Ui.tr("Tempo por dia nos perfis Kids", "Kids profiles' time a day")
            KIDS_BEDTIME_ROW -> Ui.tr("Hora de dormir nos perfis Kids", "Kids profiles' bedtime")
            KIDS_AGE_ROW -> Ui.tr("Classificação nos perfis Kids", "Kids profiles' age rating")
            else -> Ui.tr("Sair da conta", "Sign out")
        }
    }

    private fun value(i: Int): String {
        val c = context()
        if (screen == SCHEDULE) {
            val it = scheduled[i]
            val day = SimpleDateFormat("EEE d", Ui.locale())
            return (if (LiveSchedule.reminder(it)) Ui.tr("Lembrete", "Reminder") else Ui.tr("Gravação", "Recording")) +
                "  ·  " + day.format(Date(it.start)) + ", " + Ui.time(it.start) + "  ·  " + view.nameWithCountry(it.ch)
        }
        if (screen == BUTTONS) return if (carrying && i == focus) "▲ ▼" else if ((LiveOptions.playerButtons(c) and (1 shl LiveOptions.playerOrder(c)[i])) != 0) Ui.tr("Na barra", "On the bar") else Ui.tr("Em Mais", "Under More")
        if (screen == SEPARATE) return Ui.tr("Separado", "Separate")
        if (screen == FOLLOWING) return Ui.tr("Lembretes", "Reminders")
        if (screen == SERIES) {
            val r = series[i]
            return (if (r.kind!! == LiveSchedule.REMIND) Ui.tr("Lembrete", "Reminder") else Ui.tr("Gravação", "Recording")) +
                "  ·  " + (if (r.newOnly) Ui.tr("Episódios novos", "New episodes") else Ui.tr("Todos os episódios", "Every episode")) +
                "  ·  " + view.nameWithCountry(r.ch)
        }
        if (screen == HIDDEN) {
            return if (LiveOptions.hidden(c).contains(view.providerCategories()[i].id)) Ui.tr("Oculta", "Hidden") else Ui.tr("Visível", "Shown")
        }
        if (screen == LOCKED) {
            return if (LiveOptions.locked(c).contains(view.providerCategories()[i].id)) Ui.tr("Bloqueada", "Locked") else "—"
        }
        if (screen == ORDER) return if (carrying && i == focus) "▲ ▼" else (i + 1).toString()
        if (screen == MAIN) return "›"
        if (screen == KEYS) return LiveKeys.actionName(LiveKeys.action(c, LiveKeys.SLOTS[i]))
        return rowValue(shown()[i])
    }

    // Some values read files (the schedule, what's followed): drawn every frame, they're kept a second, and dropped on
    // any key (a change shows at once).
    private val valueCache = SparseArray<String>()
    private var valueCacheAt: Long = 0

    private fun rowValue(id: Int): String {
        val now = SystemClock.uptimeMillis()
        if (now - valueCacheAt > 1000) {
            valueCache.clear()
            valueCacheAt = now
        }
        var v: String? = valueCache.get(id)
        if (v == null) {
            v = computeRowValue(id)
            valueCache.put(id, v)
        }
        return v
    }

    private fun computeRowValue(i: Int): String {
        val c = context()
        if (group(i)) {
            var n = if (i == MORE_ROW) 0 else members(i)!!.size
            if (i == MORE_ROW) for (id in moreRows(rowsOf(section), SHORT[section]!!)) if (id != RESET_ROW) n++
            return if (i == G_CAPTIONS) rowValue(CC_ON_ROW) + "  ›" else "$n  ›"
        }
        when (i) {
            PLAYER_BUTTONS_ROW -> return Integer.bitCount(LiveOptions.playerButtons(c)).toString() + Ui.tr(" escolhidos", " chosen") + "  ›"
            OK_OPENS_ROW -> return if (LiveOptions.okOnBar(c)) Ui.tr("Barra", "Bar") else Ui.tr("Botões", "Buttons")
            STREAM_LINE_ROW -> {
                val how = LiveOptions.streamDetails(c)
                return if (how == LiveOptions.DETAILS_OFF) Ui.tr("Desligado", "Off") else if (how == LiveOptions.DETAILS_WORDS) Ui.tr("Sob o título", "Under the title") else Ui.tr("Selos na linha", "Badges on the line")
            }
            TITLE_ROW -> return if (LiveOptions.titleLines(c)) Ui.tr("Duas linhas", "Two lines") else Ui.tr("Rolando", "Scroll")
            TROUBLE_ROW -> return onOff(LiveOptions.troubleHelp(c))
            REWIND_INTO_ROW -> return onOff(LiveOptions.rewindInto(c))
            SMALL_PIC_ROW -> return onOff(LiveOptions.smallPicture(c))
            TUNE_CARD_ROW -> return onOff(LiveOptions.tuneCard(c))
            PAST_BUTTONS_ROW -> return onOff(LiveOptions.pastButtons(c))
            SPEED_ROW -> {
                val how = LiveOptions.catchUpSpeed(c)
                return if (how == LiveOptions.SPEED_OFF) Ui.tr("Desligado", "Off") else if (how == LiveOptions.SPEED_ALWAYS) Ui.tr("Sempre", "Always") else Ui.tr("Só o botão", "Button only")
            }
            RESERVE_ROW -> return if (LiveOptions.liveReserve(c) == 0) Ui.tr("Desligada", "Off") else LiveOptions.liveReserve(c).toString() + " s"
            PLAYER_STAYS_ROW -> return LiveOptions.playerStays(c).toString() + " s"
            HIDE_ALL_ROW -> return onOff(LiveOptions.hideEverywhere(c))
            TAGS_ROW -> return tagsName(LiveOptions.guideTags(c))
            REPEATS_ROW -> return onOff(LiveOptions.workOutRepeats(c))
            CORRECT_ROW -> return onOff(LiveOptions.correctTags(c))
            FIRSTS_ROW -> return onOff(LiveOptions.premieres(c))
            SNOOZE_ROW -> return snoozeName(LiveOptions.snooze(c))
            BEST_ROW -> return onOff(LiveOptions.bestChannel(c))
            WARN_ROW -> return onOff(LiveOptions.warnSwitch(c))
            TELL_ROW -> return onOff(LiveOptions.tellOthers(c))
            SHORT_ROW -> return onOff(LiveOptions.shortSettings(c))
            SUGGEST_ROW -> return onOff(LiveOptions.suggestFavorites(c))
            FORMAT_ROW -> {
                val f = LiveOptions.format(c)
                return if (f == LiveOptions.TS) "MPEG-TS" else if (f == LiveOptions.HLS) "HLS" else Ui.tr("Automático", "Automatic")
            }
            BUFFER_ROW -> {
                val b = LiveOptions.buffer(c)
                return if (b == LiveOptions.LARGE) Ui.tr("Grande", "Large") else if (b == LiveOptions.EXTRA) Ui.tr("Extra grande", "Extra large")
                else Ui.tr("Normal", "Normal")
            }
            FRAME_RATE_ROW -> return onOff(LiveOptions.frameRate(c))
            REWIND_ANY_ROW -> return onOff(LiveOptions.rewindAny(c))
            PASSTHROUGH_ROW -> return onOff(LiveOptions.passthrough(c))
            AUDIO_LANG_ROW -> {
                val l = LiveOptions.audioLanguage(c)
                if (l.isEmpty()) return Ui.tr("Automático", "Automatic")
                val name = Locale(l).getDisplayLanguage(Ui.locale())
                return if (name.isEmpty()) l else Character.toUpperCase(name[0]).toString() + name.substring(1)
            }
            TUNNELING_ROW -> return onOff(LiveOptions.tunneling(c))
            MERGE_ROW -> return onOff(LiveOptions.merge(c))
            COUNTRY_ROW -> return onOff(LiveOptions.countryTags(c))
            VOICE_ROW -> return onOff(LiveOptions.voiceChannels(c))
            VOICE_COMMANDS_ROW -> return onOff(LiveOptions.voiceCommands(c))
            RES_BADGE_ROW -> return onOff(LiveOptions.resolutionBadges(c))
            STREAM_BADGES_ROW -> return onOff(LiveOptions.streamBadgePictures(c))
            BADGE_LOOK_ROW -> return onOff(LiveOptions.badgesInLook(c))
            GUIDE_PANEL_ROW -> return if (LiveOptions.guidePanel(c)) Ui.tr("Painel", "Panel") else Ui.tr("Lista", "List")
            GUIDE_SEARCH_ROW -> return if (LiveOptions.guideSearchFull(c)) Ui.tr("Tela cheia", "Full screen") else Ui.tr("Caixa simples", "Simple box")
            UNRATED_ROW -> return onOff(LiveOptions.unratedNeedsPin(c))
            REMIND_LEAD_ROW -> {
                val m = LiveOptions.remindLead(c)
                return if (m == 0) Ui.tr("Na hora", "As it starts") else "$m min"
            }
            RECORD_EARLY_ROW -> return numberName(RECORD_EARLY_ROW, LiveOptions.recordEarly(c))
            RECORD_LATE_ROW -> return numberName(RECORD_LATE_ROW, LiveOptions.recordLate(c))
            KEEP_DAYS_ROW -> return numberName(KEEP_DAYS_ROW, LiveOptions.keepDays(c))
            KEEP_SHOW_ROW -> return numberName(KEEP_SHOW_ROW, LiveOptions.keepPerShow(c))
            HIDE_NO_GUIDE_ROW -> return onOff(LiveOptions.hideNoGuide(c))
            LOCK_ADULT_ROW -> return adultCategories().size.toString()
            REMIND_AUTO_ROW ->
                return if (LiveOptions.remindAuto(c)) Ui.tr("Mudar de canal sozinho", "Switch automatically") else Ui.tr("Perguntar", "Ask")
            GUIDE_HOURS_ROW -> return LiveOptions.guideHours(c).toString() + " h"
            PAST_DAYS_ROW -> {
                val d = LiveOptions.pastDays(c)
                return if (d == 0) Ui.tr("Nenhum", "None") else d.toString() + " " + (if (d == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
            }
            GUIDE_START_ROW -> return onOff(LiveOptions.guideOnStart(c))
            FULL_GUIDE_ROW -> return onOff(LiveOptions.fullGuide(c))
            MATCH_CENTRE_ROW -> return onOff(LiveOptions.matchCentre(c))
            SMART_ROW -> return onOff(LiveOptions.smartChannels(c))
            SMART_FOLLOW_ROW -> return onOff(LiveOptions.smartFollowing(c))
            SMART_NEW_ROW -> return onOff(LiveOptions.smartNew(c))
            SMART_ADD_ROW -> return ""
            KEEP_PAST_ROW -> return onOff(LiveOptions.keepPast(c))
            CATCHUP_TABLE_ROW -> return onOff(LiveOptions.catchupTable(c))
            MATCH_NAMES_ROW -> return onOff(LiveOptions.matchNames(c))
            HD_TWINS_ROW -> return onOff(LiveOptions.hdTwins(c))
            AVOID_BAD_ROW -> return onOff(LiveOptions.avoidBadSources(c))
            CLASHES_ROW -> return onOff(LiveOptions.recordClashes(c))
            RECORD_DRIVE_ROW -> return if (!LiveRecordings.hasDrive(c)) Ui.tr("Nenhum drive", "No drive") else onOff(LiveOptions.recordToDrive(c))
            DAYS_AHEAD_ROW -> {
                val d = LiveOptions.daysAhead(c)
                return d.toString() + " " + (if (d == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
            }
            GUIDE_SHIFT_ROW -> return LiveOptions.shiftName(LiveOptions.guideShiftMinutes(c))
            GUIDE_FOCUS_ROW -> return if (LiveOptions.guideSoft(c)) Ui.tr("Suave", "Soft") else Ui.tr("Cheio", "Filled")
            GUIDE_LOGOS_ROW -> return if (LiveOptions.guideBigLogos(c)) Ui.tr("Grandes", "Large") else Ui.tr("Pequenos", "Small")
            GUIDE_GREY_ROW -> return onOff(LiveOptions.guideGrey(c))
            GUIDE_STATUS_ROW -> return onOff(LiveOptions.guideStatus(c))
            GUIDE_SIZE_ROW -> return if (LiveOptions.guideCompact(c)) Ui.tr("Compacto", "Compact") else Ui.tr("Confortável", "Comfortable")
            GUIDE_ALIGN_ROW -> return if (LiveOptions.guideLogosLeft(c)) Ui.tr("À esquerda", "Left") else Ui.tr("No centro", "Centered")
            PLAYER_LOGO_ROW -> return if (LiveOptions.playerLogoSteady(c)) Ui.tr("No centro, fixo", "Centered, steady")
            else Ui.tr("Junto ao texto", "With the text")
            CATCHUP_BAR_ROW -> return if (LiveOptions.catchupBar(c)) Ui.tr("Nova", "New") else Ui.tr("Clássica", "Classic")
            CATCHUP_NEXT_ROW -> return catchupNextName(LiveOptions.catchupNext(c))
            ATTENTION_ROW -> return onOff(LiveOptions.attention(c))
            MISSED_ROW -> return missedName(LiveOptions.missedShows(c))
            LIMIT_ROW -> return limitName(LiveOptions.streamLimit(c))
            RECORD_OFF_ROW -> return recordOffName(LiveOptions.recordOff(c))
            LOGO_SOURCE_ROW -> return logoSourceName(LiveOptions.logoSource(c))
            CHANNEL_MARK_ROW -> return channelMarkName(LiveOptions.channelMark(c))
            GUIDE_SOURCE_ROW ->
                return guideSourcesValue(c)
            GUIDE_NOW_ROW -> {
                if (!LiveOptions.fullGuide(c)) return "—"
                if (XmltvStore.running()) {
                    val p = XmltvStore.progress()
                    return Ui.tr("Atualizando…", "Updating…") + (if (p.isEmpty()) "" else " $p")
                }
                val p = XmltvStore.progress()
                if (!p.isEmpty()) return p      // the last try failed: why
                val at = XmltvStore.updatedAt(c)
                return if (at == 0L) Ui.tr("Ainda não", "Not yet") else Ui.tr("Atualizado ", "Updated ") + Ui.time(at)
            }
            BOOT_ROW -> return onOff(LiveOptions.startOnBoot(c))
            WAKE_ROW -> return onOff(LiveOptions.startOnWake(c))
            HOME_ROW -> return if (LiveOptions.homeOnStart(c)) Ui.tr("Início", "Home") else Ui.tr("Último canal", "Last channel")
            MATCH_ROW -> return if (LiveOptions.followAll(c)) Ui.tr("Todas as exibições", "All airings") else Ui.tr("Só ao vivo", "Live events only")
            MATCH_STYLE_ROW -> return if (LiveOptions.matchCard(c)) Ui.tr("Um aviso", "A card") else Ui.tr("Todos os canais", "Every channel")
            REMIND_WATCHING_ROW -> return onOff(LiveOptions.remindWatching(c))
            SCORES_ROW -> return onOff(LiveOptions.scores(c))
            SPOILER_GUARD_ROW -> return onOff(LiveOptions.spoilerGuard(c))
            MOMENTS_TIMING_ROW -> {
                val sec = LiveOptions.momentsShift(c)
                return if (sec == 0) Ui.tr("Exato", "Exact") else if (sec < 60) "+$sec s" else "+" + sec / 60 + " min"
            }
            UP_NEXT_ROW -> return onOff(LiveOptions.upNextCard(c))
            BREAKS_ROW -> return onOff(LiveOptions.adBreaks(c))
            BREAKS_AUTO_ROW -> return if (LiveOptions.adBreaks(c)) onOff(LiveOptions.adBreaksAuto(c)) else "—"
            PREVIEW_CHANNEL_ROW -> return onOff(LiveOptions.channelPreview(c))
            MULTI_OK_ROW -> return if (LiveOptions.multiOkFull(c)) Ui.tr("Tela cheia", "Full screen") else Ui.tr("Escolher o canal", "Pick a channel")
            MULTI_FREEZE_ROW -> return onOff(LiveOptions.multiFreeze(c))
            MULTI_CHIP_ROW -> return onOff(LiveOptions.multiviewHardware(c))
            CLOSE_GAMES_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.closeGames(c)) else "—"
            ALERTS_HOME_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.alertsOnHome(c)) else "—"
            ALERTS_QUIET_ROW -> return onOff(LiveOptions.alertsQuietRecording(c))
            GOALS_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.goalAlerts(c)) else "—"
            MATCH_NEWS_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.matchNews(c)) else "—"
            RED_CARD_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.redCardAlerts(c)) else "—"
            PREVIEW_ROW -> return onOff(LiveOptions.homePreviews(c))
            CHANNEL_SORT_ROW -> {
                val s = LiveOptions.channelSort(c)
                return if (s == LiveOptions.BY_NUMBER) Ui.tr("Por número", "By number") else if (s == LiveOptions.BY_NAME)
                    Ui.tr("Por nome (A–Z)", "By name (A–Z)") else Ui.tr("Ordem do provedor", "Provider's order")
            }
            CATEGORY_SORT_ROW ->
                return if (LiveOptions.categorySort(c) == LiveOptions.BY_NAME) Ui.tr("Por nome (A–Z)", "By name (A–Z)")
                else Ui.tr("Ordem do provedor", "Provider's order")
            SCHEDULE_ROW, RECORD_LIST_ROW -> {
                val n = scheduled(c, i == RECORD_LIST_ROW).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString()
            }
            RECORDINGS_ROW -> {
                val n = LiveRecordings.all(c).size
                if (n == 0) return Ui.tr("Nenhum", "None")
                val bytes = LiveRecordings.bytes(c)
                return n.toString() + "  ·  " + (if (bytes >= (1L shl 30)) String.format(Ui.locale(), "%.1f GB", bytes / (1L shl 30).toDouble())
                else (bytes shr 20).toString() + " MB")
            }
            THEME_ROW -> return if (ownColor()) LiveTheme.name(LiveTheme.current()) else Ui.tr("Do design", "From the design")
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> return LiveTheme.styleName(LiveTheme.customPart(partOf(i)))
            STYLE_ROW -> return LiveTheme.styleName(LiveTheme.style())
            NIGHT_ROW -> return if (LiveTheme.nightStyle() < 0) Ui.tr("O mesmo", "The same") else LiveTheme.styleName(LiveTheme.nightStyle())
            MORNING_ROW -> return if (LiveTheme.morningStyle() < 0) Ui.tr("O mesmo", "The same") else LiveTheme.styleName(LiveTheme.morningStyle())
            LATE_ROW -> return if (LiveTheme.lateStyle() < 0) Ui.tr("Como à noite", "Like the night") else LiveTheme.styleName(LiveTheme.lateStyle())
            CODE_ROW -> return if (LiveTheme.style() == LiveTheme.CUSTOM) LiveTheme.code() else Ui.tr("Digitar um", "Type one in")
            SAVE_DESIGN_ROW -> return ""
            MY_DESIGNS_ROW -> {
                val n = LiveDesigns.mine(c).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString()
            }
            COMMUNITY_ROW -> return if (LiveOptions.communityDesigns(c)) "›" else "—"
            COMMUNITY_ON_ROW -> return onOff(LiveOptions.communityDesigns(c))
            RESET_ROW, HEAD_STREAM, HEAD_SOUND, HEAD_START, HEAD_PARENTAL, HEAD_PROFILES -> return ""
            CHECK_ROW, GUIDE_PAGE_ROW -> return "›"
            CC_ON_ROW -> return onOff(LiveOptions.subtitles(c))
            CC_SIZE_ROW -> {
                val s = LiveOptions.ccSize(c)
                return if (s == 0) Ui.tr("Pequeno", "Small") else if (s == 1) Ui.tr("Médio", "Medium") else if (s == 2) Ui.tr("Grande", "Large")
                else Ui.tr("Muito grande", "Extra large")
            }
            CC_STYLE_ROW -> {
                val s = LiveOptions.ccStyle(c)
                return if (s == LiveOptions.CC_BAND) Ui.tr("Faixa escura", "Dark band") else if (s == LiveOptions.CC_BOX) Ui.tr("Caixa preta", "Black box")
                else Ui.tr("Contorno", "Outline")
            }
            CC_COLOR_ROW -> {
                val s = LiveOptions.ccColor(c)
                return if (s == 0) Ui.tr("Branco", "White") else if (s == 1) Ui.tr("Amarelo", "Yellow") else Ui.tr("Ciano", "Cyan")
            }
            OPACITY_ROW -> {
                val pct = LiveOptions.panelOpacity(c)
                return if (pct >= 100) Ui.tr("Sólido", "Solid") else "$pct%"
            }
            TEXT_SCALE_ROW -> return numberName(TEXT_SCALE_ROW, LiveOptions.textChoice(c))
            HIGH_CONTRAST_ROW -> return onOff(LiveOptions.highContrast(c))
            HEALTH_ROW -> {
                val n = LiveHealth.week(c).size
                return if (n == 0) Ui.tr("Tudo bem esta semana", "All good this week")
                else n.toString() + (if (n == 1) Ui.tr(" canal com problemas", " channel with trouble") else Ui.tr(" canais com problemas", " channels with trouble"))
            }
            SUBSCRIPTION_ROW -> {
                val a = Xtream.savedAccount(c) ?: return "—"
                if (a.expires <= 0) return Ui.tr("Sem data de fim", "No end date")
                val `when` = SimpleDateFormat("d MMM yyyy", Ui.locale()).format(Date(a.expires))
                return (if (a.expires < System.currentTimeMillis()) Ui.tr("Acabou em ", "Ended ") else Ui.tr("Acaba em ", "Ends ")) + `when`
            }
            PROFILES_ROW -> {
                val n = LiveProfiles.all(c).size
                return LiveProfiles.active(c).name + (if (n > 1) "  ·  $n" else "")
            }
            ASK_PROFILE_ROW -> return onOff(LiveOptions.askProfile(c))
            PLAYLISTS_ROW -> {
                val n = LivePlaylists.all(c).size
                return if (n <= 1) Xtream.user(c) else n.toString() + Ui.tr(" listas", " playlists")
            }
            ADD_PLAYLIST_ROW -> return ""
            HISTORY_ROW -> return LiveOptions.historyMax(c).toString()
            HAND_GUIDES_ROW -> {
                val n = LiveChannelEdits.guided(c).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString() + Ui.tr(" canais", " channels")
            }
            CLEAR_HISTORY_ROW -> {
                val n = Xtream.recent(c).size
                return if (n == 0) Ui.tr("Vazio", "Empty") else n.toString() + Ui.tr(" canais", " channels")
            }
            EXPORT_ROW, IMPORT_ROW -> return if (LiveBackup.available()) Ui.tr("Downloads", "Downloads") else "—"
            SERIES_ROW, SERIES_RECORD_ROW -> {
                val n = series(c, i == SERIES_RECORD_ROW).size
                return if (n == 0) Ui.tr("Nenhuma", "None") else n.toString()
            }
            AGE_ROW -> {
                val age = LiveOptions.ageLock(c)
                return if (age <= 0) Ui.tr("Desligado", "Off") else "$age+"
            }
            KIDS_LIMIT_ROW -> return numberName(KIDS_LIMIT_ROW, LiveFamily.limit(c))
            KIDS_BEDTIME_ROW -> return numberName(KIDS_BEDTIME_ROW, LiveFamily.bedtime(c))
            KIDS_AGE_ROW -> return numberName(KIDS_AGE_ROW, LiveFamily.kidsAge(c))
            FOLLOW_ROW -> {
                val f = LiveFollow.all(c)
                return if (f.isEmpty()) Ui.tr("Nada", "Nothing") else if (f.size == 1) f[0] else f[0] + " +" + (f.size - 1)
            }
            SEPARATE_ROW -> {
                if (!LiveOptions.merge(c)) return "—"
                val n = LiveOptions.separate(c).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString()
            }
            HIDDEN_ROW -> return countOf(LiveOptions.hidden(c))
            ORDER_ROW -> return favorites().size.toString() + Ui.tr(" canais", " channels")
            PIN_ROW -> return if (LiveOptions.hasPin(c)) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")
            LOCKED_ROW -> return if (LiveOptions.hasPin(c)) countOf(LiveOptions.locked(c)) else "—"
            else -> return ""
        }
    }

    /** How many of the provider's categories are in `ids` (a category it dropped no longer counts). */
    private fun countOf(ids: Set<String>): String {
        var n = 0
        for (cat in view.providerCategories()) if (ids.contains(cat.id)) n++
        return if (n == 0) Ui.tr("Nenhuma", "None") else n.toString()
    }

    /** What the focused row does, under the list. */
    private fun hint(): String {
        var t = hintRaw()
        if (screen != ROWS || !pickable(id())) return t
        t = t.replace(Regex("\\s*\\([^)]*←[^)]*\\)"), "").replace(Regex("^←[^;.]*[;.]\\s*"), "").jtrim()
        if (!t.isEmpty() && !t.endsWith(".")) t += "."
        // What's left of "← → to change it; the sample…" starts mid-sentence: a capital, as a sentence of its own.
        if (!t.isEmpty()) t = t.substring(0, 1).uppercase(Ui.locale()) + t.substring(1)
        return (if (t.isEmpty()) "" else "$t ") + Ui.tr("OK mostra as opções.", "OK shows the choices.")
    }

    /** Whether OK on row `id` opens a picker (choose / words). */
    /** The categories whose name says they're for adults. */
    private fun adultCategories(): MutableList<Xtream.Category> {
        val out: MutableList<Xtream.Category> = ArrayList()
        for (cg in view.providerCategories()) if (LiveOptions.looksAdult(cg.name)) out.add(cg)
        return out
    }

    private fun lockAdult() {
        val c = context()
        val lock = Runnable {
            val found = adultCategories()
            for (cg in found) LiveOptions.setLocked(c, cg.id, true)
            view.flash(found.size.toString() + Ui.tr(" categorias bloqueadas", " categories locked"))
            announce()
        }
        if (LiveOptions.hasPin(c)) lock.run()
        else view.askNewPin(lock)
    }

    // MARK: - Designs to keep and share (LiveDesigns)

    private fun myDesigns() {
        val c = context()
        val list = LiveDesigns.mine(c)
        if (list.isEmpty()) {
            view.flash(Ui.tr("Nenhum ainda: guarde um com Guardar este design", "None yet: keep one with Save this design"))
            return
        }
        val names = arrayOfNulls<String>(list.size)
        for (i in names.indices) names[i] = list[i].name + "  ·  " + list[i].code
        LiveSheet.menu(c).setTitle(Ui.tr("Meus designs", "My designs")).setItems(names, DialogInterface.OnClickListener { d, i -> designMenu(i, list[i]) }).asList().show()
    }

    private fun designMenu(i: Int, d: LiveDesigns.Design) {
        val c = context()
        LiveSheet.menu(c).setTitle(d.name).setItems(arrayOf(Ui.tr("Usar", "Use"), Ui.tr("Compartilhar", "Share"), Ui.tr("Renomear", "Rename"),
            Ui.tr("Apagar", "Delete")), DialogInterface.OnClickListener { dlg, which ->
            if (which == 0) useDesign(d.code, d.name)
            else if (which == 1) shareDesign(d.name, d.code)
            else if (which == 2) LiveNamePad.ask(c, Ui.tr("Renomear", "Rename"), d.name, LiveNamePad.Done { name ->
                LiveDesigns.rename(c, i, name)
                view.invalidate()
            })
            else {
                LiveDesigns.remove(c, i)
                view.flash(Ui.tr("Apagado: ", "Deleted: ") + d.name)
                view.invalidate()
            }
        }).show()
    }

    private fun useDesign(code: String, name: String) {
        val c = context()
        if (!LiveTheme.useCode(c, code)) return
        LiveTheme.applyFonts(c)
        view.restyle()
        view.flash(name + Ui.tr(" está aplicado", " is on"))
        view.invalidate()
    }

    /** A design's QR code: its page on this TV's phone page when Phone remote is on, else its name and code as text. */
    private fun shareDesign(name: String, code: String) {
        val c = context()
        val glass = c.applicationContext.getSharedPreferences("glass", Context.MODE_PRIVATE)
        val ip = if (glass.getBoolean("phoneRemote", false)) com.glasslauncher.tv.net.Net.localIp() else null
        var text: String
        try {
            text = if (ip != null) "http://" + ip + ":9090/design?d=" + code + "&n=" + URLEncoder.encode(name, "UTF-8")
            else "Glassio Yahsun design \"" + name + "\": " + code
        } catch (e: UnsupportedEncodingException) {
            text = code
        }
        val qr = ImageView(c)
        qr.setImageBitmap(com.glasslauncher.tv.net.Net.qr(text, 480))
        val pad = Math.round(24 * c.resources.displayMetrics.density)
        qr.setPadding(pad, pad, pad, pad)
        LiveTheme.dialog(c).setTitle(name + "  ·  " + code.substring(0, 4) + " " + code.substring(4))
            .setMessage(if (ip != null) Ui.tr("Leia com o celular: abre a página do design.", "Scan it with your phone: it opens the design's page.")
            else Ui.tr("Leia com o celular, ou digite o código na outra TV.", "Scan it with your phone, or type the code on the other TV."))
            .setView(qr).setPositiveButton("OK", null).show()
    }

    private fun communityDesigns() {
        val c = context()
        if (!LiveOptions.communityDesigns(c)) {
            view.flash(Ui.tr("Ligue Mostrar os designs da comunidade primeiro", "Turn on Show community designs first"))
            return
        }
        view.flash(Ui.tr("Lendo os designs da comunidade…", "Reading the community designs…"))
        Thread({
            val list = LiveDesigns.community(c)
            view.post {
                if (list.isEmpty()) {
                    view.flash(Ui.tr("Não deu para ler os designs da comunidade agora", "Couldn't read the community designs just now"))
                    return@post
                }
                val names = arrayOfNulls<String>(list.size)
                for (i in names.indices) {
                    val d = list[i]
                    names[i] = d.name + (if (d.author.isEmpty()) "" else "  ·  " + d.author)
                }
                LiveSheet.menu(c).setTitle(Ui.tr("Designs da comunidade", "Community designs")).setItems(names, DialogInterface.OnClickListener { dlg, i ->
                    val d = list[i]
                    LiveSheet.menu(c).setTitle(d.name).setItems(arrayOf(Ui.tr("Usar", "Use"), Ui.tr("Guardar em Meus designs", "Keep in My designs"),
                        Ui.tr("Compartilhar", "Share")), DialogInterface.OnClickListener { dlg2, which ->
                        if (which == 0) useDesign(d.code, d.name)
                        else if (which == 1) view.flash(if (LiveDesigns.keep(c, d.name, d.code)) Ui.tr("Guardado em Meus designs", "Kept in My designs")
                        else Ui.tr("Meus designs está cheio (20): apague um", "My designs is full (20): delete one"))
                        else shareDesign(d.name, d.code)
                    }).show()
                }).asList().show()
            }
        }, "community-designs").start()
    }

    /** Live TV's text at `pct` percent: Live TV opens again, every paint made at the new size. */
    private fun textScale(pct: Int) {
        val c = context()
        if (pct == LiveOptions.textChoice(c)) return
        val was = LiveOptions.textScale(c)
        LiveOptions.setTextScale(c, pct)
        Ui.textScale = LiveOptions.textScale(c)
        if (Ui.textScale == was) { view.invalidate(); return }     // the same size (Like Glassio, already at it)
        view.flash(Ui.tr("A TV ao vivo abre de novo com o novo tamanho", "Live TV opens again at the new size"))
        view.postDelayed({ live.recreate() }, 900)
    }

    /**
     * A Family Mode setting changes only with the parents' PIN, so a Kids profile can't change its own (one set first
     * when there's none).
     */
    private fun family(change: Runnable) {
        val done = Runnable {
            change.run()
            announce()
            view.invalidate()
        }
        val c = context()
        if (!LiveOptions.hasPin(c)) view.askNewPin(done)
        else if (!live.isUnlocked()) view.askPin({ live.unlock(); done.run() }, null)
        else done.run()
    }

    private fun pickable(id: Int): Boolean {
        return when (id) {
            STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_BG_ROW,
            CUSTOM_ROUND_ROW, CUSTOM_FOCUS_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW, FORMAT_ROW, BUFFER_ROW,
            CHANNEL_SORT_ROW, CATEGORY_SORT_ROW, REMIND_AUTO_ROW, HOME_ROW, MATCH_ROW, MATCH_STYLE_ROW, GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_HOURS_ROW,
            GUIDE_ALIGN_ROW, PLAYER_LOGO_ROW, LOGO_SOURCE_ROW, CHANNEL_MARK_ROW, CATCHUP_BAR_ROW, CATCHUP_NEXT_ROW, RECORD_OFF_ROW, LIMIT_ROW, MISSED_ROW, MULTI_OK_ROW,
            PAST_DAYS_ROW, DAYS_AHEAD_ROW, REMIND_LEAD_ROW, HISTORY_ROW, OPACITY_ROW, AGE_ROW, TEXT_SCALE_ROW,
            KIDS_LIMIT_ROW, KIDS_BEDTIME_ROW, KIDS_AGE_ROW,
            RECORD_EARLY_ROW, RECORD_LATE_ROW, KEEP_DAYS_ROW, KEEP_SHOW_ROW,
            GUIDE_SHIFT_ROW -> true
            THEME_ROW -> ownColor()
            else -> false
        }
    }

    private fun hintRaw(): String {
        if (screen == ROWS && group(id())) return groupNames(id())
        if (screen == ROWS && id() == PLAYER_BUTTONS_ROW) return Ui.tr("Os botões sob a barra ao vivo. Os outros ficam em Mais.", "The buttons under the live bar. The others are under More.")
        if (screen == ROWS && id() == OK_OPENS_ROW) return Ui.tr("Na barra, um segundo OK pausa. Nos botões, ▲ vai para a barra.", "On the bar, a second OK pauses. On the buttons, ▲ goes to the bar.")
        if (screen == ROWS && id() == STREAM_LINE_ROW) return Ui.tr("A resolução, os quadros e o som: em palavras sob o título, ou como selos ao lado do canal. Desligado: só em Info.",
            "The resolution, frame rate and sound: in words under the title, or as badges beside the channel. Off: in Info only.")
        if (screen == ROWS && id() == BADGE_LOOK_ROW) return Ui.tr("Os selos do sinal e o FHD e 4K na cor de destaque da aparência (o vermelho da Netflix), senão nas cores do conjunto.",
            "The stream badges, and FHD and 4K, in the look's focus colour (Netflix's red), else in the badge set's own colours.")
        if (screen == ROWS && id() == TITLE_ROW) return Ui.tr("Um título longo em duas linhas, a competição de um jogo acima dele; ou numa linha que rola.",
            "A long title on two lines, a match's competition above it; or on one line that scrolls across.")
        if (screen == ROWS && id() == TROUBLE_ROW) return Ui.tr("Na terceira parada em 5 minutos: outra fonte, qualidade menor ou o mesmo jogo noutro canal, o que houver. Nada muda sozinho.",
            "On the third stop in 5 minutes: another source, lower quality or the same match elsewhere, whichever there is. Nothing changes by itself.")
        if (screen == ROWS && id() == REWIND_INTO_ROW) return Ui.tr("No começo do que a TV guardou, ◀ de novo continua na reprise do provedor, nos canais que a têm.", "At the start of what the TV kept, ◀ again goes on into the provider's catch-up, on channels that have it.")
        if (screen == ROWS && id() == SMALL_PIC_ROW) return Ui.tr("Com Mais ou Áudio e legendas abertos, a imagem inteira ao lado.", "With More or Audio & Subtitles open, the whole picture beside it.")
        if (screen == ROWS && id() == TUNE_CARD_ROW) return Ui.tr("No canto, por um instante, quando a imagem chega.", "In the corner, for a moment, once the picture comes.")
        if (screen == ROWS && id() == PAST_BUTTONS_ROW) return Ui.tr("Canais e Mais também numa reprise, numa gravação e atrás do ao vivo.", "Channels and More on a past show, a recording and behind live too.")
        if (screen == ROWS && id() == SPEED_ROW) return Ui.tr("Atrás do ao vivo, 1,25× até alcançá-lo. Não funciona com a reprodução em túnel nem com Dolby enviado direto.", "Behind live, 1.25× until you're live. Not with Tunneled playback, nor with Dolby sent straight out.")
        if (screen == ROWS && id() == RESERVE_ROW) return Ui.tr("Se o canal ficar sem imagem, espera juntar isto antes de continuar; Ir ao vivo também deixa isto de folga. Mais: menos paradas, um pouco mais atrás do ao vivo.",
            "When a channel runs out, it waits for this much before going on; Go live leaves this much too. More: fewer stops, a little further behind live.")
        if (screen == ROWS && id() == PLAYER_STAYS_ROW) return Ui.tr("Quanto tempo a barra fica depois da última tecla.", "How long the bar stays after the last key.")
        if (screen == ROWS && id() == HIDE_ALL_ROW) return Ui.tr("Os canais das categorias ocultas saem também da busca, de Todos os canais, do Histórico e do Início. O número do canal ainda o abre.",
            "The hidden categories' channels are out of search, All channels, History and the home screen too. A channel's number still opens it.")
        if (screen == ROWS && id() == TAGS_ROW) return Ui.tr("As etiquetas nos programas do guia.", "The tags on the guide's shows.")
        if (screen == ROWS && id() == REPEATS_ROW) return Ui.tr("Um episódio que já passou há mais de 12 horas, pelo número da temporada e do episódio (lembrados por 60 dias). Canais 24 h ficam de fora.",
            "An episode on more than 12 hours before, by its season and episode numbers (remembered for 60 days). Looping channels are left out.")
        if (screen == ROWS && id() == CORRECT_ROW) return Ui.tr("NOVO num episódio que já passou e AO VIVO em melhores momentos ou num jogo repetido saem; os lembretes e as gravações seguem.",
            "NEW on an episode already shown, and LIVE on highlights or a match shown again, come off; reminders and recordings follow.")
        if (screen == ROWS && id() == FIRSTS_ROW) return Ui.tr("O primeiro episódio novo de uma temporada, e o último quando o guia diz.", "A season's first new episode, and its last when the guide says so.")
        if (screen == ROWS && id() == SNOOZE_ROW) return Ui.tr("O aviso de um lembrete volta depois desse tempo.", "A reminder's card comes again after this long.")
        if (screen == ROWS && id() == BEST_ROW) return Ui.tr("Um jogo em vários canais: lembrado no seu favorito, senão no que você mais assiste, e não num que anda falhando.",
            "A match on several channels: reminded of on your favorite, else the one you watch most, and not one that's been failing.")
        if (screen == ROWS && id() == WARN_ROW) return Ui.tr("Ao mudar de lista, o que está gravando ou vai gravar na próxima hora.", "As you switch playlists, what's recording or about to within the hour.")
        if (screen == ROWS && id() == TELL_ROW) return Ui.tr("Uma hora antes do que está marcado numa lista guardada, com Mudar agora.", "An hour before what's set on a playlist put aside, with Switch now.")
        if (screen == ROWS && id() == SHORT_ROW) return Ui.tr("O que mais se muda primeiro, o resto em Mais ajustes. O que você mudou fica na lista, com um ponto azul.",
            "What's changed most first, the rest in More settings. What you've changed stays in the list, with a blue dot.")
        if (screen == ROWS && id() == SUGGEST_ROW) return Ui.tr("Ao escolher favoritos, os canais que você mais assiste e os que mostram seus times. O tempo assistido é contado e fica só nesta TV.",
            "As you choose favorites, the channels you watch most and those that show your teams. Watch time is counted and stays on this TV.")
        when (screen) {
            SCHEDULE -> return Ui.tr("OK cancela o que está em foco. Segure OK num programa do guia para marcar.",
                "OK cancels the one in focus. Hold OK on a show in the guide to set one.")
            SERIES -> return Ui.tr("OK para a série em foco (os episódios já marcados saem também).",
                "OK stops the series in focus (with its airings already set).")
            FOLLOWING -> return Ui.tr("OK deixa de seguir (os lembretes que ele marcou saem também).",
                "OK stops following it (with the reminders it set).")
            SEPARATE -> return Ui.tr("OK junta o canal em foco com os parecidos de novo.",
                "OK merges the one in focus with its similar channels again.")
            BUTTONS -> return if (carrying) Ui.tr("▲ ▼ movem o botão, OK solta.", "▲ ▼ move the button, OK puts it down.")
            else Ui.tr("OK põe o botão na barra ou em Mais; ▶ pega para mudar a ordem. Só aparecem os que servem para o canal.", "OK puts the button on the bar or under More; ▶ picks it up to move it. Only those that work on the channel show.")
            HIDDEN -> return Ui.tr("As ocultas saem da lista e do guia; os canais continuam em Todos os canais.",
                "Hidden ones leave the list and the guide, with their channels (Hide everywhere: search and All channels too).")
            LOCKED -> return Ui.tr("Os canais delas pedem o PIN, uma vez a cada vez que a TV ao vivo abre.",
                "Their channels ask for the PIN, once each time Live TV opens.")
            ORDER -> return if (carrying) Ui.tr("▲ ▼ movem o canal, OK solta.", "▲ ▼ move the channel, OK puts it down.")
            else Ui.tr("OK pega um canal. A fileira do Início segue esta ordem.", "OK picks a channel up. The home screen's row follows this order.")
            MAIN -> return when (focus) {
                0 -> Ui.tr("Formato, buffer, taxa de quadros, áudio, canais juntados.", "Format, buffer, frame rate, sound, merged channels.")
                1 -> Ui.tr("A ordem dos canais e categorias, as ocultas, os favoritos.", "The order of channels and categories, hidden ones, favorites.")
                2 -> Ui.tr("Quando o guia atualiza, quantos dias, o guia completo.", "When the guide updates, how many days, the full guide.")
                DESIGN_SECTION -> Ui.tr("A aparência da TV ao vivo: o design (até por hora do dia), o fundo dos ajustes, o logo no player.",
                    "How Live TV looks: its design (by time of day too), the settings' background, the logo in the player.")
                KEYS_SECTION -> Ui.tr("O que cada botão faz enquanto você assiste.", "What each button does while you watch.")
                REMINDERS_SECTION -> Ui.tr("Os lembretes, os times e programas seguidos, os alertas de jogo e o placar ao vivo.",
                    "Reminders, the teams and shows you follow, match alerts and live scores.")
                RECORDINGS_SECTION -> Ui.tr("O que vai ser gravado, as séries gravadas e o que já foi gravado.",
                    "What's set to record, series recordings, and what's been recorded.")
                PARENTAL_SECTION -> Ui.tr("Um PIN e as categorias que ele bloqueia.", "A PIN and the categories it locks.")
                else -> Ui.tr("Perfis, suas listas e sair do seu provedor de IPTV.", "Profiles, your playlists, and signing out of your IPTV provider.")
            }
            KEYS -> return Ui.tr("← → trocam o que o botão faz enquanto você assiste. Segurar é outro botão.",
                "← → change what the button does while you watch. Holding it is its own button.")
            else -> when (id()) {
                FORMAT_ROW -> return Ui.tr("Automático usa o que o provedor prefere. Se canais não abrem, tente o outro.",
                    "Automatic uses what your provider prefers. If channels don't start, try the other one.")
                BUFFER_ROW -> return Ui.tr("Maior: mais estável numa conexão lenta, demora um pouco mais para começar.",
                    "Larger: steadier on a slow connection, a little slower to start.")
                REWIND_ANY_ROW -> return Ui.tr("Os últimos 15 minutos do canal ficam na TV: ◀ volta em qualquer canal, mesmo sem reprise. Começa um instante depois.",
                    "The channel's last 15 minutes are kept on the TV: ◀ goes back on any channel, even without catch-up. Starts a moment later.")
                FRAME_RATE_ROW -> return Ui.tr("A tela muda para a taxa do vídeo (50 Hz, 24 Hz…), a do canal, ou a contada enquanto toca.",
                    "The screen switches to the video's rate (50 Hz, 24 Hz…): the channel's own, or counted as it plays.")
                AUDIO_LANG_ROW -> return if (LiveOptions.audioLanguage(context()).isEmpty())
                    Ui.tr("Escolha um idioma no botão Áudio do player e todo canal começa nele.",
                        "Pick a language with the player's Audio button and every channel starts in it.")
                else Ui.tr("Todo canal que tem este idioma começa nele. OK volta para automático.",
                    "Every channel that has this language starts in it. OK goes back to automatic.")
                PASSTHROUGH_ROW -> return Ui.tr("Dolby e DTS vão direto para a soundbar. Sem som? Desligue.",
                    "Dolby and DTS go straight to your soundbar. No sound? Turn it off.")
                TUNNELING_ROW -> return Ui.tr("Vídeo e som mais sincronizados em algumas TVs. Se o vídeo travar, desligue.",
                    "Smoother picture and sound in step on some TVs. If video stutters, turn it off.")
                MERGE_ROW -> return Ui.tr("HD, FHD, 4K e HEVC do mesmo nome num canal só, no melhor que a sua internet aguenta.",
                    "HD, FHD, 4K and HEVC of one name as one channel, playing the best your internet carries.")
                COUNTRY_ROW -> return Ui.tr("O país do canal (US, UK, CA…) numa etiqueta ao lado do nome, lido do nome ou da categoria.",
                    "The channel's country (US, UK, CA…) on a tag beside its name, read from its name or its category.")
                VOICE_ROW -> return Ui.tr("\"Play TLC USA on Glassio Yahsun\" abre o canal. Os canais também podem aparecer na busca da TV.",
                    "\"Play TLC USA on Glassio Yahsun\" opens the channel. Channels can also show in the TV's search.")
                RES_BADGE_ROW -> return Ui.tr("4K, 2K, FHD, HD ou SD junto a cada canal: como o canal tocou, senão pelo nome. Um canal juntado mostra a melhor das suas fontes.",
                    "4K, 2K, FHD, HD or SD beside each channel: as the channel played, else as its name says. A merged channel shows its best source.")
                STREAM_BADGES_ROW -> return Ui.tr("No player: a resolução, o codec, o HDR e o som como figuras do conjunto de selos, senão em palavras.",
                    "In the player: the resolution, codec, HDR and sound as pictures from the badge set, else in words.")
                VOICE_COMMANDS_ROW -> return Ui.tr("\"Coloca o jogo do Arsenal\", \"O que passa hoje à noite?\", \"Gravar esta série\".",
                    "\"Put the Arsenal game on\", \"What's on tonight?\", \"Record this series\".")
                GUIDE_HOURS_ROW -> return Ui.tr("Quanto tempo o guia salvo de um canal vale antes de buscar de novo.",
                    "How long a channel's saved guide lasts before it's fetched again.")
                PAST_DAYS_ROW -> return Ui.tr("Programas que já passaram ficam no guia (canais com reprise: pelo menos a reprise).",
                    "Shows that are over stay in the guide (catch-up channels: at least their catch-up; channels without it: up to a day).")
                MATCH_CENTRE_ROW -> return Ui.tr("Uma aba no player com linha do tempo, estatísticas, escalações e tabela dos jogos de futebol.",
                    "A player tab with the timeline, stats, lineups and table of football matches.")
                BREAKS_ROW -> return Ui.tr("Ouve as gravações para achar os intervalos; ao chegar num, OK pula. Pode errar alguns segundos.",
                    "Listens to recordings for their ad breaks; reaching one, OK skips it. It can be a few seconds out.")
                BREAKS_AUTO_ROW -> return Ui.tr("Sem perguntar. Se ele errar, uma parte do programa pode ser pulada.",
                    "Without asking. If it's wrong, part of the show could be skipped.")
                PREVIEW_CHANNEL_ROW -> return Ui.tr("Pare num canal do guia e ele aparece na janela, sem som. Usa uma conexão a mais do provedor.",
                    "Rest on a channel in the guide and it plays in the window, silently. It uses one more of your provider's streams.")
                SMART_ROW -> return Ui.tr("Um grupo no guia com canais feitos por regras. OK vai ao canal que está passando o programa.",
                    "A guide group of channels made from rules. OK goes to the channel showing it.")
                SMART_FOLLOW_ROW -> return Ui.tr("Jogos dos times e programas que você segue, de todos os canais.",
                    "Matches of the teams and shows you follow, from every channel.")
                SMART_NEW_ROW -> return Ui.tr("Episódios novos nos seus favoritos e canais recentes.",
                    "New episodes on your favorites and recent channels.")
                SMART_ADD_ROW -> return Ui.tr("Digite palavras, como Premier League. Segure OK no canal para removê-lo.",
                    "Type words, like Premier League. Hold OK on the channel to remove it.")
                KEEP_PAST_ROW -> return Ui.tr("Cada atualização mantém o que já passou, até os dias acima. O guia ocupa mais espaço.",
                    "Each update keeps what's over, up to the days above. The guide takes more room.")
                CATCHUP_TABLE_ROW -> return Ui.tr("Canais com reprise buscam programas mais antigos no provedor.",
                    "Catch-up channels ask your provider for older shows.")
                MATCH_NAMES_ROW -> return Ui.tr("Um canal sem guia usa o de nome igual, se só um tiver esse nome.",
                    "A channel with no guide takes the one with its exact name, when only one has it.")
                CLASHES_ROW -> return Ui.tr("Marca as gravações que passam do número de telas da sua conta.",
                    "Marks recordings that go past the screens your account allows.")
                RECORD_DRIVE_ROW -> return Ui.tr("Novas gravações vão para o drive USB. Sem o drive, ficam na TV.",
                    "New recordings go to a USB drive. With no drive plugged in, they stay on the TV.")
                AVOID_BAD_ROW -> return Ui.tr("Se uma fonte falhar várias vezes em poucas horas, o canal começa por outra. A fonte que você escolher não muda.",
                    "A source that fails a few times in a few hours is skipped when another is there. One you picked yourself stays.")
                HD_TWINS_ROW -> return Ui.tr("Um canal SD toca a cópia HD de outra categoria quando o guia confirma que é o mesmo.",
                    "An SD channel plays the HD copy from another category when the guide shows it's the same channel.")
                FULL_GUIDE_ROW -> return Ui.tr("O guia inteiro do provedor de uma vez: o guia abre na hora e a busca acha programas.",
                    "Your provider's whole guide at once: the guide fills instantly and search finds shows.")
                DAYS_AHEAD_ROW -> return Ui.tr("Quantos dias à frente o guia completo guarda.", "How many days ahead the full guide keeps.")
                GUIDE_FOCUS_ROW -> return Ui.tr("O programa em foco com um contorno, ou a ficha inteira na cor do tema. No Glassio 3.",
                    "The show in focus with an outline, or its whole tile in the theme's color. In Glassio 3.")
                GUIDE_LOGOS_ROW -> return Ui.tr("Os logos dos canais grandes sobre um fundo, ou pequenos. No Glassio 3, com o guia confortável.",
                    "The channels' logos large on a plate, or small. In Glassio 3, with the comfortable guide.")
                GUIDE_GREY_ROW -> return Ui.tr("Barras cinza enquanto o guia de um canal carrega, e um aviso tracejado quando não há.",
                    "Grey bars while a channel's guide loads, and a dashed note where there's none.")
                GUIDE_STATUS_ROW -> return Ui.tr("O que está gravando, os canais em uso e quando o guia foi atualizado, sob os detalhes do programa.",
                    "What's recording, the streams in use and when the guide was updated, under the show's details.")
                GUIDE_SIZE_ROW -> return Ui.tr("Linhas maiores e fáceis de ler, ou menores e mais canais na tela.",
                    "Bigger rows, easy to read from the couch, or smaller ones with more channels on screen.")
                GUIDE_ALIGN_ROW -> return Ui.tr("O logo e o nome de cada canal na coluna do guia: à esquerda, alinhados, ou no centro.",
                    "Each channel's logo and name in the guide's column: at the left, lined up, or in the middle.")
                CATCHUP_BAR_ROW -> return Ui.tr("Ao ver uma reprise ou gravação: o tempo visto e o que falta numa linha só, ou os botões de pular de antes.",
                    "Watching catch-up or a recording: the time gone and left on one line, or the skip buttons as before.")
                ATTENTION_ROW -> return Ui.tr("Na página Gravações, o que deu errado primeiro, com o que fazer.",
                    "On the Recordings page, what went wrong first, with what to do about it.")
                MISSED_ROW -> return Ui.tr("Um programa perdido que a reprise do canal ainda tem: oferecido, ou gravado de lá sozinho quando há um canal livre.",
                    "A missed show the channel's catch-up still has: offered, or recorded from there by itself when there's a stream.")
                LIMIT_ROW -> return Ui.tr("Quando gravar ou assistir passaria dos canais que a sua conta toca ao mesmo tempo, e o provedor cortaria um.",
                    "When recording or watching would go past the streams your account plays at once, and the provider would cut one off.")
                RECORD_OFF_ROW -> return Ui.tr("Algumas TVs param de gravar minutos depois de desligadas: a tela preta deixa a gravação terminar.",
                    "Some TVs stop recording minutes after they turn off: a black screen lets the recording finish.")
                CATCHUP_NEXT_ROW -> return Ui.tr("No fim de uma reprise ou gravação: o próximo programa, num aviso no canto ou no painel grande.",
                    "At the end of catch-up or a recording: the next show, in a corner card or the full panel.")
                PLAYER_LOGO_ROW -> return Ui.tr("Fixo no centro do seu espaço, ou centrado no texto ao lado (mexe quando há pouco texto).",
                    "Steady in the middle of its space, or centered on the text beside it (it moves when there's little text).")
                CHANNEL_MARK_ROW -> return Ui.tr("No guia e na lista de canais. Digitar um número no controle continua funcionando.",
                    "In the guide and channel list. Typing a number on the remote still works.")
                LOGO_SOURCE_ROW -> return Ui.tr("De onde vêm os logos; os outros completam os que faltam. Base pública: iptv-org, logos nítidos de mais de 30 mil canais.",
                    "Where logos come from; the others fill in the missing ones. Public database: iptv-org, sharp logos for over 30,000 channels.")
                GUIDE_SHIFT_ROW -> return Ui.tr("Os programas começam antes ou depois do que o guia diz? Move o guia todo (só desta lista).",
                    "Shows start earlier or later than the guide says? Moves the whole guide (this playlist only).")
                GUIDE_SOURCE_ROW -> return Ui.tr("O guia do seu provedor e links XMLTV seus, juntos num guia. Um canal em mais de um usa o primeiro.",
                    "Your provider's guide and XMLTV links of your own, together in one guide. A channel in more than one uses the first.")
                GUIDE_NOW_ROW -> {
                    val n = XmltvStore.count(context())
                    return if (n > 0) String.format(Locale.ROOT, "%,d", n) + Ui.tr(" programas no guia.", " programs in the guide.")
                    else Ui.tr("Busca o guia completo agora.", "Fetches the full guide now.")
                }
                GUIDE_START_ROW -> return Ui.tr("Busca o guia de novo cada vez que a TV ao vivo abre.",
                    "Fetches the guide again each time Live TV opens.")
                BOOT_ROW -> return Ui.tr("A TV ao vivo abre sozinha quando a TV liga (com o Glassio como Início).",
                    "Live TV opens by itself when the TV starts (with Glassio as the home screen).")
                PREVIEW_ROW -> return Ui.tr("No Início, o canal em foco na fileira Passando agora toca, sem som.",
                    "On the home screen, the channel in focus on the On now row plays, muted.")
                HOME_ROW -> return Ui.tr("A TV ao vivo abre no Início (o que passa nos seus canais) ou direto no último canal.",
                    "Live TV opens on Home (what's on your channels) or straight on the last channel.")
                WAKE_ROW -> return Ui.tr("A TV ao vivo abre sozinha quando a TV sai do modo de espera.",
                    "Live TV opens by itself when the TV wakes up from standby.")
                CHANNEL_SORT_ROW -> return Ui.tr("Em cada categoria e no guia. Os favoritos ficam na ordem que você escolheu.",
                    "In every category and the guide. Favorites keep the order you chose.")
                CATEGORY_SORT_ROW -> return Ui.tr("Favoritos, Todos os canais e Buscar continuam primeiro.",
                    "Favorites, All channels and Search stay first.")
                SCHEDULE_ROW -> return Ui.tr("Os lembretes marcados para depois. OK mostra e cancela.", "The reminders set for later. OK shows them, to cancel one.")
                RECORD_LIST_ROW -> return Ui.tr("As gravações marcadas para depois. OK mostra e cancela.", "The recordings set for later. OK shows them, to cancel one.")
                RECORDINGS_ROW -> return Ui.tr("O que já foi gravado e o espaço que ocupa. OK abre.", "What's been recorded and the room it takes. OK opens them.")
                SERIES_RECORD_ROW -> return Ui.tr("Programas gravados sempre que passam (OK num programa futuro no guia → Todos os episódios…).",
                    "Shows recorded every time they air (OK on a later show in the guide → Every episode…).")
                GUIDE_PANEL_ROW -> return Ui.tr("Guia… num canal: um painel à direita, com o guia em uso, o que passa agora e as sugestões, ou uma lista simples.",
                    "Guide… on a channel: a panel at the right with the guide in use, what's on now and the suggestions, or a plain list.")
                GUIDE_SEARCH_ROW -> return Ui.tr("Guia… › Buscar: em tela cheia, com o teclado e os canais do guia filtrados a cada letra, ou numa caixa simples.",
                    "Guide… › Search: full screen, with the keyboard and the guide's channels narrowed with every letter, or in a simple box.")
                HAND_GUIDES_ROW -> return Ui.tr("Canais cujo guia você escolheu (segure OK num canal › Guia…). OK os deixa todos automáticos de novo.",
                    "Channels whose guide you chose (hold OK on a channel › Guide…). OK makes them all automatic again.")
                CLEAR_HISTORY_ROW -> return Ui.tr("Tira todos os canais do Histórico (um só: segure OK nele no Histórico).",
                    "Takes every channel out of History (just one: hold OK on it in History).")
                EXPORT_ROW -> return Ui.tr("Favoritos, perfis, lembretes, séries e ajustes num arquivo em Downloads (sem o login nem o PIN).",
                    "Favorites, profiles, reminders, series and settings in a file in Downloads (not your login or PIN).")
                IMPORT_ROW -> return Ui.tr("Tudo do backup volta, no lugar do que está agora; os favoritos achados pelo nome.",
                    "Everything in the backup comes back, in place of what's here now; favorites found by name.")
                HISTORY_ROW -> return Ui.tr("Quantos canais assistidos por último o Histórico guarda (os mais antigos saem).",
                    "How many of the channels you watched last History keeps (the oldest go).")
                HEALTH_ROW -> return Ui.tr("Canais que travaram ou reconectaram nos últimos 7 dias. OK para a lista.",
                    "Channels that froze or reconnected in the last 7 days. OK for the list.")
                SUBSCRIPTION_ROW -> {
                    val a = Xtream.savedAccount(context()) ?: return Ui.tr("OK pergunta ao provedor.", "OK asks your provider.")
                    val s = (if (a.status.isEmpty()) "" else a.status + (if (a.trial) Ui.tr(" (teste)", " (trial)") else "") + "  ·  ") +
                        (if (a.max > 0) a.active.toString() + Ui.tr(" de ", " of ") + a.max + Ui.tr(" conexões em uso", " connections in use") + "  ·  " else "") +
                        Ui.tr("visto às ", "checked at ") + Ui.time(a.at)
                    return s + Ui.tr("  ·  OK para ver de novo", "  ·  OK to check again")
                }
                PROFILES_ROW -> return Ui.tr("Cada pessoa com seus favoritos, Histórico e Continue assistindo; o infantil só com canais infantis.",
                    "Each person with their own favorites, History and Continue watching; a Kids one with children's channels only.")
                ASK_PROFILE_ROW -> return Ui.tr("Ao abrir, a TV ao vivo pergunta quem está assistindo (com mais de um perfil).",
                    "On opening, Live TV asks who's watching (with more than one profile).")
                PLAYLISTS_ROW -> return Ui.tr("Suas listas (Xtream, M3U ou MAG): cada uma com seus canais, favoritos, Histórico e guia.",
                    "Your playlists (Xtream, M3U or MAG): each with its own channels, favorites, History and guide.")
                ADD_PLAYLIST_ROW -> return Ui.tr("Outra lista: Xtream, M3U ou MAG (Voltar na tela de entrada volta para esta).",
                    "Another playlist: Xtream, M3U or MAG (Back on the sign-in screen returns to this one).")
                CC_ON_ROW -> return Ui.tr("Legendas em todo canal que tem (o botão CC do controle também troca).",
                    "Captions on every channel that has them (the remote's CC button switches them too).")
                CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> return Ui.tr("← → para trocar; o exemplo acima mostra como ficam.",
                    "← → to change it; the sample above shows how they look.")
                TEXT_SCALE_ROW -> return Ui.tr("O texto de toda a TV ao vivo: como o Tamanho do texto do Glassio, ou o seu próprio. A TV ao vivo abre de novo com ele.",
                    "All of Live TV's text: like Glassio's Text size, or its own. Live TV opens again with it.")
                HIGH_CONTRAST_ROW -> return Ui.tr("Sobre qualquer design: preto e sólido, bordas brancas, foco amarelo. Como o do Início, até ser escolhido aqui.",
                    "Over any design: black and solid, white edges, a yellow focus. As Home's until it's chosen here.")
                OPACITY_ROW -> return Ui.tr("Quanto o canal aparece atrás: menos é mais transparente (← → para trocar).",
                    "How much the channel shows through: lower is clearer (← → to change it).")
                CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> return LiveTheme.partAbout(partOf(id()))
                THEME_ROW -> return if (ownColor())
                    Ui.tr("A cor do foco e dos destaques na TV ao vivo (← → para trocar).",
                        "The color of the focus and the highlights in Live TV (← → to change it).")
                else Ui.tr("Os outros designs têm o foco deles; o do Glassio (ou o Personalizado com o foco do Glassio) tem a cor que você escolhe.",
                    "The other designs bring their own focus; Glassio's (or Custom with Glassio's focus) takes the color you pick.")
                STYLE_ROW -> return LiveTheme.styleAbout(LiveTheme.style())
                NIGHT_ROW -> return Ui.tr("Do pôr do sol ao nascer do sol, outro design (← → para trocar).",
                    "From sunset to sunrise, another design (← → to change it).")
                MORNING_ROW -> return Ui.tr("Do nascer do sol ao meio-dia, outro design (← → para trocar).",
                    "From sunrise to noon, another design (← → to change it).")
                LATE_ROW -> return Ui.tr("Da meia-noite ao nascer do sol, outro design (← → para trocar).",
                    "From midnight to sunrise, another design (← → to change it).")
                RESET_ROW -> return Ui.tr("Os ajustes desta seção como eram no começo (o PIN, as contas e as listas ficam).",
                    "This section's settings as they first were (your PIN, accounts and lists stay).")
                SAVE_DESIGN_ROW -> return Ui.tr("Guarda o Personalizado com um nome, para voltar a ele ou compartilhar.",
                    "Keeps your Custom design under a name, to go back to it or share it.")
                MY_DESIGNS_ROW -> return Ui.tr("Seus designs guardados: usar, compartilhar com um QR code, renomear ou apagar.",
                    "Your kept designs: use one, share it with a QR code, rename or delete it.")
                COMMUNITY_ROW -> return Ui.tr("Designs escolhidos pelo Glassio Yahsun no GitHub: experimente ou guarde.",
                    "Designs picked by Glassio Yahsun on GitHub: try one or keep it.")
                COMMUNITY_ON_ROW -> return Ui.tr("Desligado, a lista não aparece e nada é buscado.", "Off, the list isn't shown and nothing is fetched.")
                CODE_ROW -> return if (LiveTheme.style() == LiveTheme.CUSTOM)
                    Ui.tr("O código do seu Personalizado: digite-o em outra TV para ter o mesmo. OK para digitar um.",
                        "Your Custom design's code: type it on another TV to get the same. OK to type one in.")
                else Ui.tr("OK para digitar o código de design de outra TV.", "OK to type a design code from another TV.")
                MATCH_ROW -> return Ui.tr("Quando o que você segue tem lembrete: só quando passa ao vivo, ou também nas reprises.",
                    "When what you follow gets a reminder: only when it's on live, or for replays too.")
                MATCH_STYLE_ROW -> return Ui.tr("Quando um time seguido começa: um painel com todos os canais que mostram o jogo, ou um aviso só.",
                    "When a team you follow comes on: a panel with every channel showing the match, or one card.")
                CHECK_ROW -> return Ui.tr("Vinte segundos olhando o canal que está passando, e o que mudar se ele estiver parando.", "Twenty seconds watching what's playing, and what to change if it keeps stopping.")
                GUIDE_PAGE_ROW -> return Ui.tr("Quantos canais têm guia, se ele está na hora certa e o que está faltando.", "How many channels have a guide, whether it's on time, and what's missing.")
                MOMENTS_TIMING_ROW -> return Ui.tr("Os gols e cartões na barra ficam onde aconteceram. Se o seu sinal chega atrasado e eles aparecem antes do lance, mova-os para depois.",
                    "Goals and cards on the bar sit where they really happened. If your stream runs behind and they come before the action, move them later.")
                SPOILER_GUARD_ROW -> return Ui.tr("Em um programa passado, o placar e os momentos do jogo ficam escondidos até você pedir.", "On a past show, the match's score and moments stay hidden until you ask.")
                UP_NEXT_ROW -> return Ui.tr("Nos dois últimos minutos de um programa, mostra o que vem a seguir e o que mais começa nos seus favoritos.", "In a show's last two minutes, shows what's next and what else starts on your favorites.")
                SCORES_ROW -> return Ui.tr("O placar e o tempo de jogo dos times que você segue, na barra do canal e no painel do jogo. Para esconder o placar de um time, segure OK nele em Seguindo.",
                    "The score and match minute for the teams you follow, on the info bar and the match panel. To hide one team's score, hold OK on it in Following.")
                MATCH_NEWS_ROW -> return Ui.tr("Uma linha no intervalo e no fim do jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                    "A line at half-time and full-time of a team you follow, while Live TV is on.")
                RED_CARD_ROW -> return Ui.tr("Uma linha quando há um cartão vermelho no jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                    "A line when there's a red card in a match of a team you follow, while Live TV is on.")
                MULTI_OK_ROW -> return Ui.tr("OK num quadro abre o canal em tela cheia e Voltar fecha; ou OK escolhe o canal e Voltar abre em tela cheia.",
                    "OK on a box opens it full screen and Back closes; or OK picks its channel and Back opens it full screen.")
                MULTI_FREEZE_ROW -> return Ui.tr("Um quadro da Multivisão com a imagem parada por 12 segundos abre de novo sozinho.",
                    "A Multiview box whose picture stands still for 12 seconds opens again by itself.")
                MULTI_CHIP_ROW -> return Ui.tr("Todos os quadros usam o chip de vídeo, em movimento fluido. Desligue se a Multivisão travar.",
                    "Every box uses the video chip, for smooth motion. Turn it off if Multiview stutters.")
                CLOSE_GAMES_ROW -> return Ui.tr("Um aviso a partir dos 80 minutos, com no máximo um gol de diferença. OK vai ao jogo.",
                    "A card from the 80th minute with one goal in it at most. OK goes to the match.")
                ALERTS_HOME_ROW -> return Ui.tr("Gols e jogos apertados também aparecem na tela inicial do Glassio.",
                    "Goals and close games show on Glassio's home screen too.")
                ALERTS_QUIET_ROW -> return Ui.tr("Sem avisos de um jogo que está sendo gravado, para não estragar.",
                    "No alerts for a match being recorded, so they don't spoil it.")
                GOALS_ROW -> return Ui.tr("Um aviso quando sai um gol num jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                    "A card when there's a goal in a followed team's match, while Live TV is open.")
                REMIND_WATCHING_ROW -> return Ui.tr("Um lembrete do canal que já está passando na TV ao vivo: aparece mesmo assim, ou não.",
                    "A reminder for the channel already on in Live TV: shows anyway, or not at all.")
                FOLLOW_ROW -> return Ui.tr("Times e programas seguidos: um lembrete a cada vez que passam, em qualquer canal (Buscar → Seguir).",
                    "Teams and shows you follow: a reminder each time they're on, on any channel (Search → Follow).")
                SERIES_ROW -> return Ui.tr("Programas lembrados sempre que passam (OK num programa futuro no guia → Todos os episódios…).",
                    "Shows you're reminded of every time they air (OK on a later show in the guide → Every episode…).")
                RECORD_EARLY_ROW -> return Ui.tr("Quanto antes do programa a gravação começa, para não perder o começo.",
                    "How long before the show a recording starts, so the beginning isn't missed.")
                KEEP_DAYS_ROW -> return Ui.tr("Apaga sozinho as gravações mais velhas que isto. Desligado: guarda tudo.",
                    "Deletes recordings older than this by itself. Off keeps everything.")
                KEEP_SHOW_ROW -> return Ui.tr("Guarda só as últimas de cada programa e apaga as outras.",
                    "Keeps only the newest of each show and deletes the rest.")
                HIDE_NO_GUIDE_ROW -> return Ui.tr("Tira das categorias os canais de que o guia não sabe nada. Os favoritos ficam.",
                    "Takes channels the guide knows nothing about out of the categories. Favorites stay.")
                LOCK_ADULT_ROW -> return Ui.tr("Encontra as categorias com nome adulto e as bloqueia com o PIN. OK bloqueia.",
                    "Finds categories with an adult name and locks them behind the PIN. OK locks them.")
                RECORD_LATE_ROW -> return Ui.tr("Quanto tempo a gravação continua depois do fim: um jogo com acréscimos ou prorrogação.",
                    "How long a recording keeps going after the end: for a match's stoppage time or extra time.")
                REMIND_LEAD_ROW -> return Ui.tr("Quanto antes do programa o aviso aparece (OK num programa futuro no guia marca um).",
                    "How early before a show its reminder pops up (OK on a later show in the guide sets one).")
                REMIND_AUTO_ROW -> return Ui.tr("Perguntar: Assistir ou Dispensar. Sozinho: a TV muda para o canal quando começa, a não ser que você dispense.",
                    "Ask: Watch or Dismiss. Automatically: the TV switches to the channel as it starts, unless you dismiss it.")
                SEPARATE_ROW -> return Ui.tr("Canais juntados que você mostra separados (segure OK num canal no guia).",
                    "Merged channels you show separately (hold OK on a channel in the guide).")
                HIDDEN_ROW -> return Ui.tr("Categorias do provedor que você não usa.", "Your provider's categories you don't use: out of the lists, the alerts and the suggestions. A favorite, or a channel in your own groups, stays.")
                ORDER_ROW -> return Ui.tr("A ordem dos favoritos, aqui e no Início.", "Your favorites' order, here and on the home screen.")
                PIN_ROW -> return Ui.tr("Um PIN para as categorias bloqueadas.", "A PIN for the locked categories.")
                AGE_ROW -> return (Ui.tr("Programas com essa classificação ou mais pedem o PIN: a classificação do guia, senão a do TMDB.",
                    "Shows rated this age or older ask for the PIN: the guide's rating, else TMDB's.") +
                    (if (Prefs.tmdbKey(context()).isEmpty()) " " + Ui.tr("Sem um token do TMDB (Ajustes do Início), só o guia.",
                        "Without a TMDB token (Home's Settings), only the guide's.") else ""))
                UNRATED_ROW -> return Ui.tr("Os que nem o guia nem o TMDB classificam. Desligado, eles passam.",
                    "Shows neither the guide nor TMDB rates. Off, they play.")
                KIDS_LIMIT_ROW -> return Ui.tr("Quanto de TV ao vivo cada perfil Kids assiste por dia. Mais tempo pede o PIN.",
                    "How much Live TV each Kids profile watches a day. More time needs the PIN.")
                KIDS_BEDTIME_ROW -> return Ui.tr("A TV ao vivo para nessa hora nos perfis Kids e volta às 7h.",
                    "Live TV stops at this time on Kids profiles and comes back at 7 am.")
                KIDS_AGE_ROW -> return Ui.tr("Nos perfis Kids, programas com essa classificação ou mais pedem o PIN.",
                    "On Kids profiles, shows rated this age or older ask for the PIN.")
                LOCKED_ROW -> return if (LiveOptions.hasPin(context())) Ui.tr("Categorias que pedem o PIN.", "Categories that ask for the PIN.")
                else Ui.tr("Primeiro ligue o PIN dos pais.", "Turn on the parental PIN first.")
                else -> return Ui.tr("Os canais somem até você entrar de novo.", "The channels go away until you sign in again.")
            }
        }
    }

    // MARK: - Drawing

    fun draw(c: Canvas, a: Float, w: Int, h: Int) {
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        c.translate(-(1 - a) * 40 * k, 0f)
        val framed = !wide()
        c.save()       // the style's background, as see-through as set; in a section, around the live window
        if (framed) c.clipOutPath(window)
        c.save()
        c.translate(-90 * k, 0f)
        LiveTheme.background(c, Math.round(w + 180 * k), h, opacity / 100f)
        c.restore()
        fill.shader = null
        fill.color = if (LiveTheme.lightPage()) 0xC7F2F2F5.toInt() else 0xB3000000.toInt()      // whatever's playing stays behind, dim enough to read over
        c.drawRect(-90 * k, 0f, w + 90 * k, h.toFloat(), fill)
        c.restore()
        if (screen == GALLERY) {
            drawGallery(c)
            c.restoreToCount(save)
            return
        }
        if (!framed) {
            if (screen == MAIN) drawHome(c)
            else if (screen == CHECK) pages.drawCheck(c)
            else pages.drawGuide(c)
            c.restoreToCount(save)
            return
        }
        if (screen == KEYS && !onRail) drawRemote(c)       // the focus on the list of sections: the list
        else drawRail(c)
        c.drawText(title(), X * k, 118 * k, heading)
        val n = count()
        val rows = visibleRows()
        c.save()
        c.clipRect((X - 20) * k, (TOP - 12) * k, (R + 20) * k, (TOP + rows * STEP) * k)
        rowRect(row.value, focusRect)
        grow(focusRect)
        glow.color = LiveTheme.tile      // the focus in the theme's color, its text in the style's ink
        if (onRail) focusRect.setEmpty()   // on the list of sections: no row has it
        else if (n > 0) c.drawRoundRect(focusRect, 16 * k * LiveTheme.round, 16 * k * LiveTheme.round, glow)
        labelOn.color = LiveTheme.ink
        valueOn.color = Ui.alpha(LiveTheme.ink, 0.92f)
        c.save()
        c.clipOutRect(focusRect)       // the plain text around the focus only: under it, just the bold (no double text)
        drawRows(c, n, false)
        c.restore()
        c.save()
        c.clipRect(focusRect)
        drawRows(c, n, true)
        c.restore()
        c.restore()
        drawPanel(c, n)
        c.restoreToCount(save)
        if (XmltvStore.running()) view.postInvalidateDelayed(500)   // the full guide's progress moves on
    }

    private fun drawGallery(c: Canvas) {
        if (live.playing() == null) {
            fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xFF000000.toInt()
            c.drawRoundRect(windowBox, 20 * k, 20 * k, fill)
        }
        val p = view.playingShow()
        val ch = live.playing()
        val show = if (p != null) p.title else if (ch != null) view.nameOf(ch) else Ui.tr("TV ao vivo", "Live TV")
        val sub = if (p == null) "" else Ui.time(p.start) + " – " + Ui.time(p.end)
        gallery.draw(c, windowBox, show, sub, arrayOf(rowValue(MORNING_ROW), rowValue(NIGHT_ROW), rowValue(LATE_ROW)))
    }

    private fun openGallery(fromRows: Boolean) {
        galleryFromRows = fromRows
        section = DESIGN_SECTION
        gallery.open()
        show(GALLERY, 0)
    }

    /** The first screen, from what's set now. */
    private fun drawHome(c: Canvas) {
        val ctx = context()
        val status = arrayOfNulls<Array<String?>>(3)
        val dots = IntArray(3)
        val stops = weekStops
        val kbps = live.kbps()
        status[0] = arrayOf(Ui.tr("Conexão", "Connection"),
            if (stops < 0) "—" else if (stops < 5) Ui.tr("Estável", "Steady") else stops.toString() + Ui.tr(" paradas nesta semana", " stops this week"),
            if (kbps > 0) String.format(Locale.ROOT, "%.1f Mbps", kbps / 1000f) + "  ·  " + Ui.tr("Verificar", "Run a check") else Ui.tr("Verificar", "Run a check"))
        dots[0] = if (stops < 0) LiveSettingsHome.NONE else if (stops < 5) LiveSettingsHome.GOOD else LiveSettingsHome.WARN
        val known = pages.guideKnown()
        status[1] = arrayOf(Ui.tr("Guia", "Guide"),
            if (known) pages.guidePercent().toString() + Ui.tr("% dos canais", "% of channels") else Ui.tr("Guia do provedor", "Provider's guide"),
            rowValue(GUIDE_NOW_ROW) + (if (known) "  ·  " + pages.guideMissing() + Ui.tr(" sem guia", " missing") else ""))
        dots[1] = if (!known) LiveSettingsHome.NONE else if (pages.guidePercent() >= 98) LiveSettingsHome.GOOD else LiveSettingsHome.WARN
        val a = if (noSubscription) null else Xtream.savedAccount(ctx)
        val left = if (a == null || a.expires <= 0) -1L else (a.expires - System.currentTimeMillis()) / (24 * 3600_000L)
        status[2] = arrayOf(Ui.tr("Assinatura", "Subscription"),
            if (left < 0) (if (a == null) Ui.tr("Lista própria", "Your own playlist") else Ui.tr("Sem data de fim", "No end date")) else left.toString() + Ui.tr(" dias restantes", " days left"),
            if (a != null && a.max > 0) a.active.toString() + Ui.tr(" de ", " of ") + a.max + Ui.tr(" telas em uso", " screens in use") else "")
        dots[2] = if (left < 0) LiveSettingsHome.NONE else if (left > 14) LiveSettingsHome.GOOD else if (left > 3) LiveSettingsHome.WARN else LiveSettingsHome.BAD
        val names = arrayOfNulls<String>(SECTION_ROWS.size)
        val notes = arrayOfNulls<String>(SECTION_ROWS.size)
        for (i in names.indices) {
            names[i] = sectionName(i)
            notes[i] = sectionNote(i)
        }
        @Suppress("UNCHECKED_CAST")
        home.draw(c, homeFocus, status as Array<Array<String?>>, dots, names, notes)
    }

    /** A section's one line on the first screen: how it's set. */
    private fun sectionNote(s: Int): String {
        val c = context()
        when (s) {
            0 -> return rowValue(FORMAT_ROW) + "  ·  " + rowLabel(BUFFER_ROW) + ": " + rowValue(BUFFER_ROW)
            1 -> {
                val l = view.lineup()
                return (if (l == null) 0 else l.all().size).toString() + Ui.tr(" canais", " channels")
            }
            2 -> return rowLabel(DAYS_AHEAD_ROW) + ": " + rowValue(DAYS_AHEAD_ROW)
            DESIGN_SECTION -> return LiveTheme.styleName(LiveTheme.style())
            REMINDERS_SECTION -> return Ui.tr("Seguindo ", "Following ") + LiveFollow.all(c).size
            RECORDINGS_SECTION -> return rowLabel(KEEP_DAYS_ROW) + ": " + rowValue(KEEP_DAYS_ROW)
            PARENTAL_SECTION -> return (if (LiveOptions.hasPin(c)) Ui.tr("PIN ligado", "PIN on") else Ui.tr("Sem PIN", "No PIN")) + "  ·  " + LiveProfiles.all(c).size + (if (LiveProfiles.all(c).size == 1) Ui.tr(" perfil", " profile") else Ui.tr(" perfis", " profiles"))
            KEYS_SECTION -> return Ui.tr("O que cada botão faz", "What each button does")
            else -> {
                val n = LivePlaylists.all(c).size
                return n.toString() + (if (n == 1) Ui.tr(" lista", " playlist") else Ui.tr(" listas", " playlists"))
            }
        }
    }

    /** The remote, the button being set lit, in the column's place. */
    private fun drawRemote(c: Canvas) {
        val cx = (RAIL_X + RAIL_R) / 2 * k
        val top = 96 * k
        r.set(cx - 150 * k, top, cx + 150 * k, 1000 * k)
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
        c.drawRoundRect(r, 70 * k, 70 * k, fill)
        fill.color = LiveTheme.pg(0x24FFFFFF)
        c.drawCircle(cx, top + 170 * k, 120 * k, fill)
        val slot = if (focus < LiveKeys.SLOTS.size) LiveKeys.SLOTS[focus].replace("long_", "") else ""
        remoteKey(c, "OK", "ok", cx, top + 170 * k, slot, 0)
        remoteKey(c, "▲", "up", cx, top + 88 * k, slot, 0)
        remoteKey(c, "▼", "down", cx, top + 252 * k, slot, 0)
        remoteKey(c, "◀", "left", cx - 82 * k, top + 170 * k, slot, 0)
        remoteKey(c, "▶", "right", cx + 82 * k, top + 170 * k, slot, 0)
        remoteKey(c, "≡", "menu", cx, top + 380 * k, slot, 0)
        remoteKey(c, "", "red", cx - 84 * k, top + 520 * k, slot, 0xFFE53935.toInt())
        remoteKey(c, "", "green", cx - 28 * k, top + 520 * k, slot, 0xFF43A047.toInt())
        remoteKey(c, "", "yellow", cx + 28 * k, top + 520 * k, slot, 0xFFFDD835.toInt())
        remoteKey(c, "", "blue", cx + 84 * k, top + 520 * k, slot, 0xFF1E88E5.toInt())
        hint.textAlign = Paint.Align.CENTER
        val held = focus < LiveKeys.SLOTS.size && LiveKeys.SLOTS[focus].startsWith("long_")
        c.drawText(if (held) Ui.tr("Segurando", "Held") else Ui.tr("Apertando", "Pressed"), cx, top + 640 * k, hint)
        c.drawText(Ui.tr("Aperte Menu ou uma cor", "Press Menu or a colour"), cx, top + 700 * k, hint)
        c.drawText(Ui.tr("para ir até ele", "to go to it"), cx, top + 736 * k, hint)
        hint.textAlign = Paint.Align.LEFT
    }

    private fun remoteKey(c: Canvas, mark: String, id: String, x: Float, y: Float, slot: String, color: Int) {
        val on = id == slot
        val rad = (if (color != 0) 22 else 34) * k
        if (on) {
            fill.color = LiveTheme.tile
            c.drawCircle(x, y, rad + 8 * k, fill)
        }
        fill.color = if (color != 0) color else if (on) LiveTheme.tile else 0xFF3A3A40.toInt()
        c.drawCircle(x, y, rad, fill)
        if (mark.isEmpty()) return
        labelOn.color = if (on) LiveTheme.ink else LiveTheme.pg(WHITE)
        c.drawText(mark, x - labelOn.measureText(mark) / 2, y + Ui.halfCap(labelOn), labelOn)
    }

    /** The section a page belongs to (the one marked in the column). */
    private fun marked(): Int {
        return when (screen) {
            ROWS -> section
            KEYS -> KEYS_SECTION
            HIDDEN, ORDER -> 1
            SEPARATE, BUTTONS, CHECK -> 0
            GUIDE_PAGE -> 2
            LOCKED -> PARENTAL_SECTION
            SCHEDULE, SERIES -> if (listRecordings) RECORDINGS_SECTION else REMINDERS_SECTION
            FOLLOWING -> REMINDERS_SECTION
            else -> section
        }
    }

    /** At the right of a section: the live window (a sample of the captions on it), the focused row's name and what it does. */
    private fun drawPanel(c: Canvas, n: Int) {
        val id = id()
        if (live.playing() == null) {
            fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xFF000000.toInt()
            c.drawRoundRect(windowBox, 20 * k, 20 * k, fill)
        }
        if (id >= CC_ON_ROW && id <= CC_COLOR_ROW) {
            c.save()
            c.clipRect(windowBox)
            view.drawCaptionSample(c, windowBox.centerX(), windowBox.bottom - 18 * k)
            c.restore()
        }
        val x = WIN_X * k
        val y = (WIN_Y + WIN_H + 62) * k
        val width = WIN_W * k
        val name = if (n == 0) "" else ellipsize(label(focus), panelTitle, width)
        c.drawText(name, x, y, panelTitle)
        val text = if (n == 0) Ui.tr("Nada aqui ainda.", "Nothing here yet.") else hint()
        if (panelLayout == null || text != panelShown) {
            panelShown = text
            panelLayout = StaticLayout.Builder.obtain(text, 0, text.length, panelText, Math.max(1, Math.round(width)))
                .setLineSpacing(0f, 1.14f).setMaxLines(7).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        val pl = panelLayout!!
        c.save()
        c.translate(x, y + 26 * k)
        pl.draw(c)
        c.restore()
        if (id == STYLE_ROW || id == NIGHT_ROW || id == MORNING_ROW || id == LATE_ROW || id >= CUSTOM_BG_ROW && id <= CODE_ROW || partOf(id) >= 0) {
            val top = y + 26 * k + pl.height + 28 * k
            val pw = Math.min(width, (1040 * k - top) * 16 / 9)
            if (pw < 200 * k) return
            val top0 = top
            val pw0 = pw
            val shown = if (id == NIGHT_ROW) LiveTheme.styleAt(LiveTheme.EVENING) else if (id == MORNING_ROW) LiveTheme.styleAt(LiveTheme.MORNING)
            else if (id == LATE_ROW) LiveTheme.styleAt(LiveTheme.LATE) else LiveTheme.style()
            LiveTheme.asStyle(shown, Runnable { view.drawStylePreview(c, x, top0, pw0) })
        }
    }

    /** At the left of a section: Settings, then the sections; the one open marked, the focus' color when the focus is here. */
    private fun drawRail(c: Canvas) {
        c.drawText(Ui.tr("Ajustes", "Settings"), RAIL_X * k, 118 * k, heading)
        val marked = marked()
        for (i in SECTION_ROWS.indices) {
            val y = (RAIL_TOP + i * RAIL_STEP) * k
            r.set(RAIL_X * k, y, RAIL_R * k, y + RAIL_H * k)
            val on = i == marked
            if (on) {
                fill.color = if (onRail) LiveTheme.tile else LiveTheme.surface or 0x05000000
                val rr = LiveTheme.panelRound(14 * k)
                c.drawRoundRect(r, rr, rr, fill)
            }
            railLabel.color = if (on) (if (onRail) LiveTheme.ink else LiveTheme.pg(WHITE)) else LiveTheme.pg(0xCCFFFFFF.toInt())
            c.drawText(ellipsize(sectionName(i), railLabel, r.width() - 44 * k), r.left + 22 * k, r.centerY() + Ui.halfCap(railLabel), railLabel)
        }
    }

    private fun drawRows(c: Canvas, n: Int, ink: Boolean) {
        val rows = visibleRows()
        val first = Math.max(0, Math.floor(scroll.value.toDouble()).toInt())
        val last = Math.min(n, first + rows + 2)
        val lockedOff = screen == ROWS && !LiveOptions.hasPin(context())
        for (i in first until last) {
            rowRect(i.toFloat(), r)
            if (screen == ROWS && head(shown()[i])) {       // a group's heading: never focused
                hint.color = LiveTheme.pg(0xCCFFFFFF.toInt())
                c.drawText(rowLabel(shown()[i]), r.left + 22 * k, r.bottom - 14 * k, hint)
                continue
            }
            val p = if (ink) labelOn else label
            val v = if (ink) valueOn else value
            val base = r.centerY() + Ui.halfCap(p)
            if (screen == ROWS && isShort() && dotted(shown()[i])) {       // not as it first is
                fill.color = 0xFF64D2FF.toInt()
                c.drawCircle(r.left + 10 * k, r.centerY(), 4.5f * k, fill)
            }
            val dim = lockedOff && shown()[i] == LOCKED_ROW
            if (dim && !ink) p.alpha = 0x66
            val sw: Boolean? = if (screen == ROWS) switchState(shown()[i]) else null
            val valueW: Float
            if (sw != null) {
                valueW = drawSwitch(c, r.right - 22 * k, r.centerY(), sw, switchUsable(shown()[i]), ink, 1f)
            } else {
                val v0 = ellipsize(value(i), v, r.width() * 0.6f)
                c.drawText(v0, r.right - 22 * k, base, v)
                valueW = v.measureText(v0)
            }
            c.drawText(ellipsize(label(i), p, r.width() - 80 * k - valueW), r.left + 22 * k, base, p)
            p.alpha = if (ink) 255 else 0xCC
        }
    }

    /** What's hidden changed: the match alerts again without it, once the toggling is over. */
    private val hideSync: Runnable = Runnable {
        val app = view.context.applicationContext
        live.relist()
        Thread({ LiveFollow.sync(app) }, "hide-sync").start()
    }

    /** On or off, for a row that's a switch; null for the others (they show their value). */
    private fun switchState(id: Int): Boolean? {
        val c = context()
        return when (id) {
            FRAME_RATE_ROW -> LiveOptions.frameRate(c)
            REWIND_ANY_ROW -> LiveOptions.rewindAny(c)
            PASSTHROUGH_ROW -> LiveOptions.passthrough(c)
            TUNNELING_ROW -> LiveOptions.tunneling(c)
            MERGE_ROW -> LiveOptions.merge(c)
            GUIDE_START_ROW -> LiveOptions.guideOnStart(c)
            FULL_GUIDE_ROW -> LiveOptions.fullGuide(c)
            BREAKS_ROW -> LiveOptions.adBreaks(c)
            BREAKS_AUTO_ROW -> LiveOptions.adBreaksAuto(c)
            PREVIEW_CHANNEL_ROW -> LiveOptions.channelPreview(c)
            TROUBLE_ROW -> LiveOptions.troubleHelp(c)
            REWIND_INTO_ROW -> LiveOptions.rewindInto(c)
            SMALL_PIC_ROW -> LiveOptions.smallPicture(c)
            TUNE_CARD_ROW -> LiveOptions.tuneCard(c)
            PAST_BUTTONS_ROW -> LiveOptions.pastButtons(c)
            HIDE_ALL_ROW -> LiveOptions.hideEverywhere(c)
            REPEATS_ROW -> LiveOptions.workOutRepeats(c)
            CORRECT_ROW -> LiveOptions.correctTags(c)
            FIRSTS_ROW -> LiveOptions.premieres(c)
            BEST_ROW -> LiveOptions.bestChannel(c)
            WARN_ROW -> LiveOptions.warnSwitch(c)
            TELL_ROW -> LiveOptions.tellOthers(c)
            SHORT_ROW -> LiveOptions.shortSettings(c)
            SUGGEST_ROW -> LiveOptions.suggestFavorites(c)
            MULTI_FREEZE_ROW -> LiveOptions.multiFreeze(c)
            MULTI_CHIP_ROW -> LiveOptions.multiviewHardware(c)
            CLOSE_GAMES_ROW -> LiveOptions.closeGames(c)
            ALERTS_HOME_ROW -> LiveOptions.alertsOnHome(c)
            ALERTS_QUIET_ROW -> LiveOptions.alertsQuietRecording(c)
            MATCH_CENTRE_ROW -> LiveOptions.matchCentre(c)
            SMART_ROW -> LiveOptions.smartChannels(c)
            SMART_FOLLOW_ROW -> LiveOptions.smartFollowing(c)
            SMART_NEW_ROW -> LiveOptions.smartNew(c)
            KEEP_PAST_ROW -> LiveOptions.keepPast(c)
            CATCHUP_TABLE_ROW -> LiveOptions.catchupTable(c)
            MATCH_NAMES_ROW -> LiveOptions.matchNames(c)
            HD_TWINS_ROW -> LiveOptions.hdTwins(c)
            AVOID_BAD_ROW -> LiveOptions.avoidBadSources(c)
            ATTENTION_ROW -> LiveOptions.attention(c)
            GUIDE_GREY_ROW -> LiveOptions.guideGrey(c)
            GUIDE_STATUS_ROW -> LiveOptions.guideStatus(c)
            CLASHES_ROW -> LiveOptions.recordClashes(c)
            RECORD_DRIVE_ROW -> LiveOptions.recordToDrive(c)
            BOOT_ROW -> LiveOptions.startOnBoot(c)
            WAKE_ROW -> LiveOptions.startOnWake(c)
            PREVIEW_ROW -> LiveOptions.homePreviews(c)
            REMIND_WATCHING_ROW -> LiveOptions.remindWatching(c)
            SCORES_ROW -> LiveOptions.scores(c)
            SPOILER_GUARD_ROW -> LiveOptions.spoilerGuard(c)
            UP_NEXT_ROW -> LiveOptions.upNextCard(c)
            GOALS_ROW -> LiveOptions.scores(c) && LiveOptions.goalAlerts(c)
            MATCH_NEWS_ROW -> LiveOptions.scores(c) && LiveOptions.matchNews(c)
            RED_CARD_ROW -> LiveOptions.scores(c) && LiveOptions.redCardAlerts(c)
            CC_ON_ROW -> LiveOptions.subtitles(c)
            ASK_PROFILE_ROW -> LiveOptions.askProfile(c)
            PIN_ROW -> LiveOptions.hasPin(c)
            COUNTRY_ROW -> LiveOptions.countryTags(c)
            HIDE_NO_GUIDE_ROW -> LiveOptions.hideNoGuide(c)
            VOICE_ROW -> LiveOptions.voiceChannels(c)
            VOICE_COMMANDS_ROW -> LiveOptions.voiceCommands(c)
            RES_BADGE_ROW -> LiveOptions.resolutionBadges(c)
            STREAM_BADGES_ROW -> LiveOptions.streamBadgePictures(c)
            BADGE_LOOK_ROW -> LiveOptions.badgesInLook(c)
            HIGH_CONTRAST_ROW -> LiveOptions.highContrast(c)
            COMMUNITY_ON_ROW -> LiveOptions.communityDesigns(c)
            UNRATED_ROW -> LiveOptions.unratedNeedsPin(c)
            else -> null
        }
    }

    /** A switch that can't change now (goal alerts without live scores) shows faint. */
    private fun switchUsable(id: Int): Boolean {
        return id != GOALS_ROW && id != MATCH_NEWS_ROW && id != RED_CARD_ROW || LiveOptions.scores(context())
    }

    private val switchPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val switchRect = RectF()

    /**
     * A switch with its right edge at `right`, centered on `cy`, `scale` of a row's size; returns how wide it is.
     * `ink`: on the focus' plate.
     */
    private fun drawSwitch(c: Canvas, right: Float, cy: Float, on: Boolean, usable: Boolean, ink: Boolean, scale: Float): Float {
        val w = 76 * k * scale
        val h = 44 * k * scale
        val pad = 6 * k * scale
        val knob = h - 2 * pad
        switchRect.set(right - w, cy - h / 2, right, cy + h / 2)
        val lightPlate = ink && ((LiveTheme.ink ushr 16 and 255) < 128)     // dark text on the focus: a light plate
        val off = if (lightPlate) 0x33000000 else LiveTheme.pg(0x38FFFFFF)
        var track = if (on) switchOn() else off
        if (!usable) track = (track and 0x00FFFFFF) or 0x59000000
        switchPaint.style = Paint.Style.FILL
        switchPaint.color = track
        c.drawRoundRect(switchRect, h / 2, h / 2, switchPaint)
        val kx = if (on) switchRect.right - pad - knob / 2 else switchRect.left + pad + knob / 2
        switchPaint.color = if (usable) 0xFFFFFFFF.toInt() else 0xB3FFFFFF.toInt()
        c.drawCircle(kx, cy, knob / 2, switchPaint)
        if (lightPlate) {        // a fine edge, so the white knob reads on the white plate
            switchPaint.style = Paint.Style.STROKE
            switchPaint.strokeWidth = Math.max(1f, 1.2f * k)
            switchPaint.color = 0x26000000
            c.drawCircle(kx, cy, knob / 2, switchPaint)
            switchPaint.style = Paint.Style.FILL
        }
        return w
    }

    private fun rowRect(i: Float, out: RectF) {
        val y = (TOP + (i - scroll.value) * STEP) * k
        out.set(X * k, y, R * k, y + ROW_H * k)
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    // MARK: - Keys

    /** On the first list, the Search pill (↑ from the first section) has the focus. */
    private var onSearch = false
    /** The section last left for the column, and its row then. */
    private var leftSection = -1
    private var leftRow = 0

    /** A key (down) while the settings show. */
    fun key(code: Int) {
        valueCache.clear()
        val n = count()
        if (screen == MAIN) {
            homeKey(code)
            view.invalidate()
            return
        }
        if (screen == GALLERY) {
            gallery.key(code)
            return
        }
        if (screen == CHECK) {
            pages.checkKey(code, Runnable { back() })
            return
        }
        if (screen == GUIDE_PAGE) {
            pages.guideKey(code)
            return
        }
        if (onRail) {
            railKey(code)
            view.invalidate()
            return
        }
        if (screen == KEYS) {       // a button with no other job here: straight to it
            val slot = if (code == KeyEvent.KEYCODE_MENU) "menu" else if (code == KeyEvent.KEYCODE_PROG_RED) "red"
            else if (code == KeyEvent.KEYCODE_PROG_GREEN) "green" else if (code == KeyEvent.KEYCODE_PROG_YELLOW) "yellow"
            else if (code == KeyEvent.KEYCODE_PROG_BLUE) "blue" else null
            var i = 0
            while (slot != null && i < LiveKeys.SLOTS.size) {
                if (LiveKeys.SLOTS[i] != slot) { i++; continue }
                focus = i
                aim(false)
                announce()
                view.invalidate()
                return
            }
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> move(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (screen == ROWS && steps()) cycle(-1)
                else if (screen == KEYS) cycleKey(-1)
                else if (screen != MAIN && screen != ORDER) back()      // out to the sections (a list: to its row)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (screen == ROWS && group(id())) openGroup(id())
                else if (screen == ROWS && steps()) cycle(1)
                else if (screen == KEYS) cycleKey(1)
                else if (screen == BUTTONS) {
                    carrying = !carrying
                    announce()
                }
                else if (screen == MAIN && n > 0) activate()      // into the section, as its › says
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (n > 0) activate()
            }
            else -> {
            }
        }
        view.invalidate()
    }

    /** The list of sections: ▲ ▼ open the next, ▶ or OK go into its rows. */
    private fun railKey(code: Int) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val to = marked() + (if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                if (to < 0 || to >= SECTION_ROWS.size) return
                openSection(to, 0)
                onRail = true
                LiveSpeech.say(view, sectionName(to))
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                onRail = false
                announce()
            }
            else -> {
            }
        }
    }

    private fun openSection(s: Int, at: Int) {
        group = 0
        if (s == KEYS_SECTION) {
            show(KEYS, 0)
        } else {
            section = s
            show(ROWS, at)
        }
    }

    /** A key on the first screen. */
    private fun homeKey(code: Int) {
        val was = homeFocus
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> homeFocus = LiveSettingsHome.move(homeFocus, 0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> homeFocus = LiveSettingsHome.move(homeFocus, 0, 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> homeFocus = LiveSettingsHome.move(homeFocus, -1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> homeFocus = LiveSettingsHome.move(homeFocus, 1, 0)
            KeyEvent.KEYCODE_SEARCH -> {
                search()
                return
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                homePress()
                return
            }
            else -> return
        }
        if (homeFocus != was) LiveSpeech.say(view, if (homeFocus == LiveSettingsHome.SEARCH) Ui.tr("Buscar", "Search")
        else if (homeFocus >= LiveSettingsHome.FIRST_SECTION) sectionName(homeFocus - LiveSettingsHome.FIRST_SECTION) else "")
    }

    private fun homePress() {
        if (homeFocus == LiveSettingsHome.SEARCH) {
            search()
        } else if (homeFocus == 0) {
            pages.openCheck()
            show(CHECK, 0)
        } else if (homeFocus == 1) {
            pages.openGuide()
            show(GUIDE_PAGE, 0)
        } else {
            val s = if (homeFocus == 2) KEYS_SECTION + 1 else homeFocus - LiveSettingsHome.FIRST_SECTION
            if (s == DESIGN_SECTION) openGallery(false)
            else openSection(s, if (s == leftSection && leftRow < rowsOf(s).size) leftRow else 0)
        }
    }

    /** Back: from a list to the first one (putting down a channel being moved), from the first to the categories. */
    fun back() {
        if (screen == ROWS && !onRail && group != 0) {      // out of a group: its row
            val from = group
            group = 0
            shownRows = null
            var at = 0
            for (i in 0 until shown().size) if (shown()[i] == from) at = i
            show(ROWS, at)
            return
        }
        if (screen == MAIN || (direct && !onRail && (screen == ROWS || screen == KEYS))) {
            direct = false
            view.closeSettings()
            return
        }
        if (screen == GALLERY) {
            if (galleryFromRows) {
                section = DESIGN_SECTION
                show(ROWS, 0)
            } else {
                show(MAIN, DESIGN_SECTION)
            }
            return
        }
        if (onRail) {       // from the list of sections: the first screen
            show(MAIN, marked())
            return
        }
        if (screen == ROWS) {       // from the rows: the list of sections beside them
            leftSection = section
            leftRow = focus
            onRail = true
            view.invalidate()
            return
        }
        if (screen == CHECK) {
            pages.closeCheck()
            show(MAIN, -1)
            return
        }
        if (screen == GUIDE_PAGE) {
            show(MAIN, -2)
            return
        }
        if (screen == KEYS) {
            onRail = true
            view.invalidate()
            return
        }
        if (screen == ORDER && carrying) saveOrder()
        val from = if (screen == HIDDEN) HIDDEN_ROW else if (screen == ORDER) ORDER_ROW
        else if (screen == SCHEDULE) (if (listRecordings) RECORD_LIST_ROW else SCHEDULE_ROW)
        else if (screen == SERIES) (if (listRecordings) SERIES_RECORD_ROW else SERIES_ROW) else if (screen == FOLLOWING) FOLLOW_ROW
        else if (screen == SEPARATE) SEPARATE_ROW else if (screen == BUTTONS) PLAYER_BUTTONS_ROW else LOCKED_ROW
        showRow(from)
    }

    /** The setting row in focus (ROWS). */
    private fun id(): Int {
        return if (screen == ROWS && focus < shown().size) shown()[focus] else -1
    }

    /** Whether ← → step the focused setting (the rest open something). */
    private fun steps(): Boolean {
        val id = id()
        return id >= 0 && id <= PREVIEW_ROW && id != GUIDE_SOURCE_ROW && id != GUIDE_NOW_ROW || id == REMIND_LEAD_ROW || id == REMIND_AUTO_ROW ||
            id == MATCH_NEWS_ROW || id == RED_CARD_ROW || id == RECORD_EARLY_ROW || id == RECORD_LATE_ROW || id == KEEP_DAYS_ROW || id == KEEP_SHOW_ROW || id == HIDE_NO_GUIDE_ROW ||
            id == KEEP_PAST_ROW || id == BREAKS_ROW || id == BREAKS_AUTO_ROW || id == PREVIEW_CHANNEL_ROW || id == MULTI_CHIP_ROW || id == MULTI_OK_ROW || id == MULTI_FREEZE_ROW || id == SHORT_ROW || id == SUGGEST_ROW || id >= SNOOZE_ROW && id <= TITLE_ROW && id != PLAYER_BUTTONS_ROW || id == CLOSE_GAMES_ROW || id == ALERTS_HOME_ROW || id == ALERTS_QUIET_ROW || id == MATCH_CENTRE_ROW || id == SMART_ROW || id == SMART_FOLLOW_ROW || id == SMART_NEW_ROW || id == CATCHUP_TABLE_ROW || id == MATCH_NAMES_ROW || id == HD_TWINS_ROW || id == AVOID_BAD_ROW || id == CLASHES_ROW || id == RECORD_DRIVE_ROW ||
            id == THEME_ROW || id == STYLE_ROW || id == NIGHT_ROW || id >= CUSTOM_BG_ROW && id <= LATE_ROW || partOf(id) >= 0 ||
            id == HISTORY_ROW || id == OPACITY_ROW || id == TEXT_SCALE_ROW || id == HIGH_CONTRAST_ROW || id >= CC_ON_ROW && id <= CC_COLOR_ROW || id == HOME_ROW ||
            id == AGE_ROW || id == KIDS_LIMIT_ROW || id == KIDS_BEDTIME_ROW || id == KIDS_AGE_ROW || id == MATCH_ROW || id == MATCH_STYLE_ROW || id == REMIND_WATCHING_ROW || id == GUIDE_SIZE_ROW || id == GUIDE_FOCUS_ROW || id == GUIDE_LOGOS_ROW || id == GUIDE_GREY_ROW || id == GUIDE_STATUS_ROW || id == SCORES_ROW || id == SPOILER_GUARD_ROW || id == MOMENTS_TIMING_ROW || id == UP_NEXT_ROW || id == GOALS_ROW ||
            id == COUNTRY_ROW || id == VOICE_ROW || id == VOICE_COMMANDS_ROW || id == RES_BADGE_ROW || id == STREAM_BADGES_ROW || id == BADGE_LOOK_ROW || id == GUIDE_SEARCH_ROW || id == GUIDE_PANEL_ROW || id == UNRATED_ROW || id == COMMUNITY_ON_ROW || id == GUIDE_ALIGN_ROW || id == CATCHUP_BAR_ROW || id == CATCHUP_NEXT_ROW || id == RECORD_OFF_ROW || id == LIMIT_ROW || id == ATTENTION_ROW || id == MISSED_ROW || id == PLAYER_LOGO_ROW || id == LOGO_SOURCE_ROW || id == CHANNEL_MARK_ROW
    }

    /** Setting row `id`, in its section, in focus. */
    private fun showRow(id: Int) {
        for (s in SECTION_ROWS.indices) {
            for (i in 0 until rowsOf(s).size) {
                if (rowsOf(s)[i] != id) continue
                section = s
                group = 0
                shownRows = null
                if (isShort() && !`in`(shown(), id)) {        // in one of its groups, or under More settings
                    group = MORE_ROW
                    for (g in SHORT[s]!!) if (members(g) != null && `in`(members(g)!!, id)) group = g
                    shownRows = null
                }
                var at = 0
                for (j in 0 until shown().size) if (shown()[j] == id) at = j
                show(ROWS, at)
                return
            }
        }
        show(MAIN, 0)
    }

    /** ← → (and OK) on a button: what it does next. */
    private fun cycleKey(dir: Int) {
        val slot = LiveKeys.SLOTS[focus]
        val actions = LiveKeys.ACTIONS
        val now = LiveKeys.action(context(), slot)
        var at = 0
        for (i in actions.indices) if (actions[i] == now) at = i
        LiveKeys.set(context(), slot, actions[(at + dir + actions.size) % actions.size])
        announce()
        view.invalidate()
    }

    private fun move(dir: Int) {
        val n = count()
        if (n == 0) return
        var next = Math.max(0, Math.min(n - 1, focus + dir))
        if (screen == ROWS && head(shown()[next])) {        // a heading: the row past it
            next += dir
            if (next < 0 || next >= n) return
        }
        if (next == focus) return
        if (screen == ORDER && carrying) {     // the channel picked up moves with the focus
            val list = favorites()
            val ch = list.removeAt(focus)
            list.add(next, ch)
        }
        if (screen == BUTTONS && carrying) {
            val o = LiveOptions.playerOrder(context())
            val b = o[focus]
            o[focus] = o[next]
            o[next] = b
            LiveOptions.setPlayerOrder(context(), o)
        }
        focus = next
        aim(false)
        announce()
    }

    private fun show(next: Int, at: Int) {
        screen = next
        shownRows = null       // what's changed since: in the short list
        carrying = false
        onRail = false
        panelShown = null
        frame()
        live.setWindow(if (wide()) null else if (screen == GALLERY) LiveSettingsGallery.BOX else floatArrayOf(WIN_X, WIN_Y, WIN_W, WIN_H))
        if (next == MAIN) homeFocus = if (at == -1) 0 else if (at == -2) 1 else LiveSettingsHome.FIRST_SECTION + at
        focus = Math.max(0, Math.min(at, count() - 1))
        if (next == ROWS && focus < count() - 1 && head(shown()[focus])) focus++
        top = 0
        aim(true)
        announce()
        view.invalidate()
    }

    private fun aim(snap: Boolean) {
        val rows = visibleRows()
        val n = count()
        if (focus < top + 1) top = focus - 1
        else if (focus > top + rows - 2) top = focus - rows + 2
        top = Math.max(0, Math.min(Math.max(0, n - rows), top))
        row.target = focus.toFloat()
        scroll.target = top.toFloat()
        if (snap) {
            row.snap(focus.toFloat())
            scroll.snap(top.toFloat())
        }
    }

    /** ← → (and OK) step the row's value: playback ones start the player again with it; sorts re-sort the lists. */
    /**
     * OK on a theme setting: all its choices at once, each with its picture (LiveChooser), instead of stepping through
     * them with ← →. False for the other rows.
     */
    private fun choose(c: Context, id: Int): Boolean {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (id) {
            STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW -> {
                // The styles; the times of day start with "the same" (the style shown before them then).
                val timed = id != STYLE_ROW
                val inherit = if (id == LATE_ROW) (if (LiveTheme.nightStyle() >= 0) LiveTheme.nightStyle() else LiveTheme.style()) else LiveTheme.style()
                // In the lists' order (Custom last): place i is LiveTheme.ordered(i), after "the same" for a time of day.
                val n = LiveTheme.STYLES + (if (timed) 1 else 0)
                val labels = arrayOfNulls<String>(n)
                for (i in 0 until n) {
                    val s = if (timed) (if (i == 0) -1 else LiveTheme.ordered(i - 1)) else LiveTheme.ordered(i)
                    labels[i] = if (s < 0) (if (id == LATE_ROW) Ui.tr("Como à noite", "Like the night") else Ui.tr("O mesmo", "The same"))
                    else LiveTheme.styleName(s)
                }
                val chosen = if (id == STYLE_ROW) LiveTheme.style() else if (id == MORNING_ROW) LiveTheme.morningStyle()
                else if (id == NIGHT_ROW) LiveTheme.nightStyle() else LiveTheme.lateStyle()
                val now = if (timed) (if (chosen < 0) 0 else LiveTheme.placeOf(chosen) + 1) else LiveTheme.placeOf(chosen)
                val about = arrayOfNulls<String>(n)
                for (i in 0 until n) {
                    val s = if (timed) (if (i == 0) -1 else LiveTheme.ordered(i - 1)) else LiveTheme.ordered(i)
                    about[i] = if (s < 0) "" else LiveTheme.styleAbout(s)
                }
                // Three designs a row, big enough to see each one's guide; the rows scroll.
                LiveChooser.show(c, rowLabel(id), labels, about, now, 3, 16 / 9f, LiveChooser.Picture { cv, r, i ->
                    val s = if (timed) (if (i == 0) -1 else LiveTheme.ordered(i - 1)) else LiveTheme.ordered(i)
                    val shown = if (s < 0) inherit else s
                    LiveTheme.asStyle(shown, Runnable { view.drawStylePreview(cv, r.left, r.top, r.width()) })
                }, LiveChooser.Picked { i ->
                    val s = if (timed) (if (i == 0) -1 else LiveTheme.ordered(i - 1)) else LiveTheme.ordered(i)
                    if (id == STYLE_ROW) LiveTheme.setStyle(c, s)
                    else if (id == MORNING_ROW) LiveTheme.setMorning(c, s)
                    else if (id == NIGHT_ROW) LiveTheme.setNight(c, s)
                    else LiveTheme.setLate(c, s)
                    restyled(c)
                })
                return true
            }
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> {
                // Every design for that part, each picture Custom with it: the guide (colors, focus, corners, guide),
                // the info bar over a picture, or a line of the lettering.
                val part = partOf(id)
                val labels = arrayOfNulls<String>(LiveTheme.SOURCES.size)
                for (i in labels.indices) labels[i] = LiveTheme.styleName(LiveTheme.SOURCES[i])
                LiveChooser.show(c, rowLabel(id), labels, LiveTheme.sourceIndex(LiveTheme.customPart(part)), 3, 16 / 9f,
                    LiveChooser.Picture { cv, r, i ->
                        LiveTheme.asCustomPart(part, LiveTheme.SOURCES[i], Runnable {
                            if (part == LiveTheme.INFO) LiveTheme.drawInfoSample(cv, r, p)
                            else if (part == LiveTheme.LETTERS) drawLettering(c, cv, r, LiveTheme.SOURCES[i], p)
                            else view.drawStylePreview(cv, r.left, r.top, r.width())
                        })
                    },
                    LiveChooser.Picked { i ->
                        LiveTheme.setCustomPart(c, part, LiveTheme.SOURCES[i])
                        restyled(c)
                    })
                return true
            }
            THEME_ROW -> {
                if (!ownColor()) return false      // the message, from cycle
                val labels = arrayOfNulls<String>(LiveTheme.COUNT)
                for (i in labels.indices) labels[i] = LiveTheme.name(i)
                LiveChooser.show(c, rowLabel(id), labels, LiveTheme.current(), 4, 16 / 9f, LiveChooser.Picture { cv, r, i ->
                    // A focused tile in that color, among quiet ones, on the background in use.
                    p.color = LiveTheme.bg
                    cv.drawRect(r, p)
                    val u = r.width() / 12
                    val h = r.height() / 5
                    for (j in 0 until 3) {
                        val y = r.top + h * (0.8f + j * 1.3f)
                        val tile = LiveTheme.tileOf(i)
                        val lum = ((tile shr 16) and 255) * 3 + ((tile shr 8) and 255) * 6 + (tile and 255)
                        p.color = if (j == 1) tile else LiveTheme.pg(0x1FFFFFFF)
                        cv.drawRoundRect(r.left + u, y, r.right - u, y + h, h / 3, h / 3, p)
                        p.color = if (j == 1) (if (lum > 1700) 0xFF1C1C1E.toInt() else LiveTheme.pg(0xFFF5F5F7.toInt())) else LiveTheme.pg(0x99FFFFFF.toInt())
                        cv.drawRoundRect(r.left + u * 1.6f, y + h * 0.4f, r.left + u * 6, y + h * 0.6f, h / 10, h / 10, p)
                    }
                }, LiveChooser.Picked { i ->
                    LiveTheme.set(c, i)
                    restyled(c)
                })
                return true
            }
            CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> {
                // Captions: each choice as a sample line, as it would look over the picture.
                val n = if (id == CC_SIZE_ROW) LiveOptions.CC_SIZES.size else if (id == CC_COLOR_ROW) LiveOptions.CC_COLORS.size else LiveOptions.CC_STYLES
                val labels = arrayOfNulls<String>(n)
                val now = if (id == CC_SIZE_ROW) LiveOptions.ccSize(c) else if (id == CC_COLOR_ROW) LiveOptions.ccColor(c) else LiveOptions.ccStyle(c)
                for (i in 0 until n) labels[i] = ccName(id, i)
                LiveChooser.show(c, rowLabel(id), labels, now, Math.min(4, n), 16 / 9f, LiveChooser.Picture { cv, r, i ->
                    val size = if (id == CC_SIZE_ROW) i else LiveOptions.ccSize(c)
                    val color = if (id == CC_COLOR_ROW) i else LiveOptions.ccColor(c)
                    val style = if (id == CC_STYLE_ROW) i else LiveOptions.ccStyle(c)
                    p.shader = LinearGradient(0f, r.top, 0f, r.bottom, 0xFF3A4A5C.toInt(), 0xFF1A2230.toInt(), Shader.TileMode.CLAMP)
                    cv.drawRect(r, p)
                    p.shader = null
                    val s = r.width() / 1920 * 2.2f
                    val t = TextPaint(Ui.text(Ui.medium, LiveOptions.CC_SIZES[size] * s, LiveOptions.CC_COLORS[color]))
                    t.textAlign = Paint.Align.CENTER
                    val sample = Ui.tr("Legendas assim", "Captions like this")
                    val tw = t.measureText(sample)
                    val cy = r.bottom - r.height() * 0.28f
                    if (style == LiveOptions.CC_BAND) {
                        p.color = 0xB3000000.toInt()
                        cv.drawRect(r.left, cy - t.textSize, r.right, cy + t.textSize * 0.4f, p)
                    } else if (style == LiveOptions.CC_BOX) {
                        p.color = 0xFF000000.toInt()
                        cv.drawRect(r.centerX() - tw / 2 - 8 * s, cy - t.textSize, r.centerX() + tw / 2 + 8 * s, cy + t.textSize * 0.4f, p)
                    } else {
                        t.style = Paint.Style.STROKE
                        t.strokeWidth = t.textSize * 0.12f
                        val keep = t.color
                        t.color = 0xFF000000.toInt()
                        cv.drawText(sample, r.centerX(), cy, t)
                        t.style = Paint.Style.FILL
                        t.color = keep
                    }
                    cv.drawText(sample, r.centerX(), cy, t)
                }, LiveChooser.Picked { i ->
                    var size = LiveOptions.ccSize(c)
                    var color = LiveOptions.ccColor(c)
                    var style = LiveOptions.ccStyle(c)
                    if (id == CC_SIZE_ROW) size = i else if (id == CC_COLOR_ROW) color = i else style = i
                    LiveOptions.setCaptions(c, size, color, style)
                    view.captionsChanged()
                    announce()
                })
                return true
            }
            else -> return words(c, id)
        }
    }

    /**
     * The settings with a few choices that are words or numbers (the format, the buffer, how often, how many, how
     * long…): all of them as tiles. On/off ones stay a press of OK. False for the rest.
     */
    private fun words(c: Context, id: Int): Boolean {
        var labels: Array<String?>?
        var now: Int
        val values: IntArray?
        when (id) {
            FORMAT_ROW -> {
                labels = arrayOf(Ui.tr("Automático", "Automatic"), "MPEG-TS", "HLS")
                now = Math.max(0, Arrays.asList(*FORMATS).indexOf(LiveOptions.format(c)))
                values = null
            }
            BUFFER_ROW -> {
                labels = arrayOf(Ui.tr("Normal", "Normal"), Ui.tr("Grande", "Large"), Ui.tr("Extra grande", "Extra large"))
                now = LiveOptions.buffer(c)
                values = null
            }
            CHANNEL_SORT_ROW -> {
                labels = arrayOf(Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por número", "By number"), Ui.tr("Por nome (A–Z)", "By name (A–Z)"))
                now = LiveOptions.channelSort(c)
                values = null
            }
            CATEGORY_SORT_ROW -> {
                labels = arrayOf(Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por nome (A–Z)", "By name (A–Z)"))
                now = if (LiveOptions.categorySort(c) == LiveOptions.BY_NAME) 1 else 0
                values = null
            }
            REMIND_AUTO_ROW -> {
                labels = arrayOf(Ui.tr("Perguntar", "Ask"), Ui.tr("Mudar de canal sozinho", "Switch automatically"))
                now = if (LiveOptions.remindAuto(c)) 1 else 0
                values = null
            }
            HOME_ROW -> {
                labels = arrayOf(Ui.tr("Último canal", "Last channel"), Ui.tr("Início", "Home"))
                now = if (LiveOptions.homeOnStart(c)) 1 else 0
                values = null
            }
            MATCH_ROW -> {
                labels = arrayOf(Ui.tr("Só ao vivo", "Live events only"), Ui.tr("Todas as exibições", "All airings"))
                now = if (LiveOptions.followAll(c)) 1 else 0
                values = null
            }
            GUIDE_FOCUS_ROW -> {
                labels = arrayOf(Ui.tr("Suave", "Soft"), Ui.tr("Cheio", "Filled"))
                now = if (LiveOptions.guideSoft(c)) 0 else 1
                values = null
            }
            GUIDE_LOGOS_ROW -> {
                labels = arrayOf(Ui.tr("Grandes", "Large"), Ui.tr("Pequenos", "Small"))
                now = if (LiveOptions.guideBigLogos(c)) 0 else 1
                values = null
            }
            GUIDE_SIZE_ROW -> {
                labels = arrayOf(Ui.tr("Confortável", "Comfortable"), Ui.tr("Compacto", "Compact"))
                now = if (LiveOptions.guideCompact(c)) 1 else 0
                values = null
            }
            GUIDE_ALIGN_ROW -> {
                labels = arrayOf(Ui.tr("À esquerda", "Left"), Ui.tr("No centro", "Centered"))
                now = if (LiveOptions.guideLogosLeft(c)) 0 else 1
                values = null
            }
            PLAYER_LOGO_ROW -> {
                labels = arrayOf(Ui.tr("No centro, fixo", "Centered, steady"), Ui.tr("Junto ao texto", "With the text"))
                now = if (LiveOptions.playerLogoSteady(c)) 0 else 1
                values = null
            }
            CATCHUP_BAR_ROW -> {
                labels = arrayOf(Ui.tr("Nova", "New"), Ui.tr("Clássica", "Classic"))
                now = if (LiveOptions.catchupBar(c)) 0 else 1
                values = null
            }
            MULTI_OK_ROW -> {
                labels = arrayOf(Ui.tr("Tela cheia", "Full screen"), Ui.tr("Escolher o canal", "Pick a channel"))
                now = if (LiveOptions.multiOkFull(c)) 0 else 1
                values = null
            }
            MISSED_ROW -> {
                labels = arrayOf(missedName(0), missedName(1), missedName(2))
                now = LiveOptions.missedShows(c)
                values = null
            }
            LIMIT_ROW -> {
                labels = arrayOf(limitName(0), limitName(1), limitName(2))
                now = LiveOptions.streamLimit(c)
                values = null
            }
            RECORD_OFF_ROW -> {
                labels = arrayOf(recordOffName(0), recordOffName(1), recordOffName(2))
                now = LiveOptions.recordOff(c)
                values = null
            }
            CATCHUP_NEXT_ROW -> {
                labels = arrayOf(catchupNextName(0), catchupNextName(1), catchupNextName(2))
                now = LiveOptions.catchupNext(c)
                values = null
            }
            CHANNEL_MARK_ROW -> {
                labels = arrayOf(channelMarkName(LiveOptions.MARK_LOGO), channelMarkName(LiveOptions.MARK_NUMBER),
                    channelMarkName(LiveOptions.MARK_BOTH))
                now = LiveOptions.channelMark(c)
                values = null
            }
            LOGO_SOURCE_ROW -> {
                labels = arrayOf(logoSourceName(LiveOptions.LOGOS_PROVIDER), logoSourceName(LiveOptions.LOGOS_GUIDE),
                    logoSourceName(LiveOptions.LOGOS_PUBLIC))
                now = LiveOptions.logoSource(c)
                values = null
            }
            MATCH_STYLE_ROW -> {
                labels = arrayOf(Ui.tr("Todos os canais", "Every channel"), Ui.tr("Um aviso", "A card"))
                now = if (LiveOptions.matchCard(c)) 1 else 0
                values = null
            }
            GUIDE_HOURS_ROW -> { values = LiveOptions.GUIDE_HOURS; now = LiveOptions.guideHours(c); labels = null }
            PAST_DAYS_ROW -> { values = LiveOptions.PAST_DAYS; now = LiveOptions.pastDays(c); labels = null }
            DAYS_AHEAD_ROW -> { values = LiveOptions.DAYS_AHEAD; now = LiveOptions.daysAhead(c); labels = null }
            GUIDE_SHIFT_ROW -> { values = LiveOptions.GUIDE_SHIFTS; now = LiveOptions.guideShiftMinutes(c); labels = null }
            REMIND_LEAD_ROW -> { values = LiveOptions.REMIND_LEAD; now = LiveOptions.remindLead(c); labels = null }
            RECORD_EARLY_ROW -> { values = LiveOptions.RECORD_EARLY; now = LiveOptions.recordEarly(c); labels = null }
            RECORD_LATE_ROW -> { values = LiveOptions.RECORD_LATE; now = LiveOptions.recordLate(c); labels = null }
            KEEP_DAYS_ROW -> { values = LiveOptions.KEEP_DAYS; now = LiveOptions.keepDays(c); labels = null }
            KEEP_SHOW_ROW -> { values = LiveOptions.KEEP_SHOW; now = LiveOptions.keepPerShow(c); labels = null }
            HISTORY_ROW -> { values = LiveOptions.HISTORY_MAX; now = LiveOptions.historyMax(c); labels = null }
            OPACITY_ROW -> { values = LiveOptions.PANEL_OPACITY; now = LiveOptions.panelOpacity(c); labels = null }
            TEXT_SCALE_ROW -> { values = LiveOptions.TEXT_SCALES; now = LiveOptions.textChoice(c); labels = null }
            AGE_ROW -> { values = LiveOptions.AGE_LOCKS; now = LiveOptions.ageLock(c); labels = null }
            KIDS_LIMIT_ROW -> { values = LiveFamily.LIMITS; now = LiveFamily.limit(c); labels = null }
            KIDS_BEDTIME_ROW -> { values = LiveFamily.BEDTIMES; now = LiveFamily.bedtime(c); labels = null }
            KIDS_AGE_ROW -> { values = LiveFamily.KIDS_AGES; now = LiveFamily.kidsAge(c); labels = null }
            else -> return false
        }
        if (values != null) {       // numbers: each one worded as the row words it, the one in use found by value
            labels = arrayOfNulls(values.size)
            var at = 0
            for (i in values.indices) {
                labels[i] = numberName(id, values[i])
                if (values[i] == now) at = i
            }
            now = at
        }
        LiveChooser.showWords(c, rowLabel(id), labels!!, details(id), now, false, LiveChooser.Picked { i ->
            when (id) {
                FORMAT_ROW -> { LiveOptions.setFormat(c, FORMATS[i]); live.playbackChanged() }
                BUFFER_ROW -> { LiveOptions.setBuffer(c, i); live.playbackChanged() }
                CHANNEL_SORT_ROW -> { LiveOptions.setChannelSort(c, i); view.sortChanged() }
                CATEGORY_SORT_ROW -> { LiveOptions.setCategorySort(c, if (i == 1) LiveOptions.BY_NAME else LiveOptions.PROVIDER); view.sortChanged() }
                REMIND_AUTO_ROW -> LiveOptions.setRemind(c, LiveOptions.remindLead(c), i == 1)
                HOME_ROW -> LiveOptions.setHomeOnStart(c, i == 1)
                MATCH_ROW -> setMatchAlerts(c, i == 1)
                MATCH_STYLE_ROW -> LiveOptions.setMatchCard(c, i == 1)
                GUIDE_FOCUS_ROW -> guideLook(c, "guideSoft", i == 0)
                GUIDE_LOGOS_ROW -> guideLook(c, "guideBigLogos", i == 0)
                GUIDE_SIZE_ROW -> sizeGuide(c, i == 1)
                GUIDE_ALIGN_ROW -> { LiveOptions.setGuideLogosLeft(c, i == 0); view.invalidate() }
                PLAYER_LOGO_ROW -> { LiveOptions.setPlayerLogoSteady(c, i == 0); view.invalidate() }
                CATCHUP_BAR_ROW -> { LiveOptions.setCatchupBar(c, i == 0); view.invalidate() }
                MULTI_OK_ROW -> LiveOptions.setMultiOkFull(c, i == 0)
                MISSED_ROW -> LiveOptions.setMissedShows(c, i)
                LIMIT_ROW -> LiveOptions.setStreamLimit(c, i)
                RECORD_OFF_ROW -> LiveOptions.setRecordOff(c, i)
                CATCHUP_NEXT_ROW -> LiveOptions.setCatchupNext(c, i)
                LOGO_SOURCE_ROW -> setLogoSource(c, i)
                CHANNEL_MARK_ROW -> { LiveOptions.setChannelMark(c, i); view.invalidate() }
                GUIDE_HOURS_ROW -> LiveOptions.setGuideHours(c, values!![i])
                PAST_DAYS_ROW -> LiveOptions.setPastDays(c, values!![i])
                DAYS_AHEAD_ROW -> LiveOptions.setDaysAhead(c, values!![i])
                GUIDE_SHIFT_ROW -> shiftGuide(c, values!![i])
                REMIND_LEAD_ROW -> {
                    LiveOptions.setRemind(c, values!![i], LiveOptions.remindAuto(c))
                    LiveSchedule.armAll(c)
                }
                RECORD_EARLY_ROW -> {
                    LiveOptions.setRecordPadding(c, values!![i], LiveOptions.recordLate(c))
                    LiveSchedule.armAll(c)     // the recordings set: their alarms that much earlier
                }
                RECORD_LATE_ROW -> LiveOptions.setRecordPadding(c, LiveOptions.recordEarly(c), values!![i])
                KEEP_DAYS_ROW -> LiveOptions.setKeepDays(c, values!![i])
                KEEP_SHOW_ROW -> LiveOptions.setKeepPerShow(c, values!![i])
                HISTORY_ROW -> {
                    LiveOptions.setHistoryMax(c, values!![i])
                    Xtream.trimRecent(c)
                    view.historyChanged()
                }
                OPACITY_ROW -> {
                    LiveOptions.setPanelOpacity(c, values!![i])
                    opacity = LiveOptions.panelOpacity(c)
                }
                TEXT_SCALE_ROW -> { textScale(values!![i]); return@Picked }
                KIDS_LIMIT_ROW -> { val v = values!![i]; family(Runnable { LiveFamily.setLimit(context(), v) }); return@Picked }
                KIDS_BEDTIME_ROW -> { val v = values!![i]; family(Runnable { LiveFamily.setBedtime(context(), v) }); return@Picked }
                KIDS_AGE_ROW -> { val v = values!![i]; family(Runnable { LiveFamily.setKidsAge(context(), v) }); return@Picked }
                else -> {      // AGE_ROW: a lock needs the parents' PIN; set one first when there's none
                    val age = values!![i]
                    if (age > 0 && !LiveOptions.hasPin(c)) {
                        view.askNewPin {
                            LiveOptions.setAgeLock(context(), age)
                            announce()
                            view.invalidate()
                        }
                        return@Picked
                    }
                    LiveOptions.setAgeLock(c, age)
                }
            }
            announce()
            view.invalidate()
        })
        return true
    }

    /** A theme choice made: lettering, layout and colors again, and the row reads it out. */
    private fun restyled(c: Context) {
        LiveTheme.applyFonts(c)
        view.restyle()
        announce()
    }

    /**
     * Search: a few letters, then the settings whose name (or section's) has them; one goes straight there, several
     * are listed ("Section  ›  Setting") to pick from.
     */
    private fun search() {
        val c = context()
        LiveNamePad.ask(c, Ui.tr("Buscar nos ajustes", "Search settings"), "", LiveNamePad.Done { typed ->
            val q = Xtream.fold(typed)
            if (q.isEmpty()) return@Done
            val ids: MutableList<Int> = ArrayList()
            val names: MutableList<String> = ArrayList()
            for (s in SECTION_ROWS.indices) {
                var group = ""
                for (id in rowsOf(s)) {
                    if (head(id)) group = rowLabel(id)
                    if (id == RESET_ROW || head(id) || ids.contains(id)) continue
                    val label = rowLabel(id)
                    if (!LiveSettingsHome.found(q, label, sectionName(s), group)) continue
                    ids.add(id)
                    names.add(sectionName(s) + "  ›  " + label)
                }
            }
            if (ids.isEmpty()) {
                view.flash(Ui.tr("Nenhum ajuste com esse nome", "No setting by that name"))
                return@Done
            }
            onSearch = false
            if (ids.size == 1) {
                showRow(ids[0])
                view.invalidate()
                return@Done
            }
            LiveSheet.menu(c).asList()
                .setTitle(Ui.tr("Ajustes encontrados", "Settings found"))
                .setItems(names.toTypedArray(), DialogInterface.OnClickListener { d, which ->
                    showRow(ids[which])
                    view.invalidate()
                })
                .show()
        })
    }

    /** Channel logos from `source` from now on, the list's at once (the public database's a moment later). */
    private fun setLogoSource(c: Context, source: Int) {
        LiveOptions.setLogoSource(c, source)
        live.logoSourceChanged()
        if (source == LiveOptions.LOGOS_PUBLIC) view.flash(Ui.tr("Buscando os logos da base pública…", "Fetching the public database's logos…"))
    }

    private fun guideLook(c: Context, which: String, on: Boolean) {
        LiveOptions.setGuideLook(c, which, on)
        view.restyle()
    }

    private fun sizeGuide(c: Context, compact: Boolean) {
        LiveOptions.setGuideCompact(c, compact)
        LiveView.compact = compact
        view.restyle()
    }

    private fun shiftGuide(c: Context, minutes: Int) {
        LiveOptions.setGuideShift(c, minutes)
        Xtream.clearGuides(c)
        view.guideReplaced()
    }

    private fun askReset(c: Context, s: Int) {
        LiveSheet.menu(c)
            .setTitle(sectionName(s))
            .setMessage(Ui.tr("Os ajustes desta seção voltam a como eram. O PIN, as contas e as listas ficam.",
                "This section's settings go back to how they first were. Your PIN, accounts and lists stay."))
            .setIcons("history", "close")
            .setItems(arrayOf(Ui.tr("Voltar ao padrão", "Reset"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                if (which != 0) return@OnClickListener
                reset(c, s)
                view.flash(Ui.tr("Seção de volta ao padrão", "Section reset"))
                view.invalidate()
            })
            .show()
    }

    private fun reset(c: Context, s: Int) {
        when (s) {
            0 -> {     // Playback
                LiveOptions.forget(c, "format", "buffer", "liveReserve", "rewindAny", "frameRate", "passthrough", "audioLanguage", "tunneling", "merge")
                live.playbackChanged()
                live.relist()
                LiveOptions.forget(c, "playerButtons", "okOnBar", "streamLine", "streamDetails", "titleScroll", "troubleHelp", "playerStays", "playerOrder", "rewindInto", "catchUpSpeed", "smallPicture", "tuneCard", "pastButtons")
                LiveOptions.forget(c, "multiOkFull", "multiFreeze", "catchupBar", "catchupNext", "homeOnStart", "ccSize", "ccColor", "ccStyle")
                LiveOptions.setStartOnBoot(c, false)
                LiveOptions.setStartOnWake(c, false)
                LiveOptions.setHomePreviews(c, true)
                live.setSubtitlesOn(false)
                view.captionsChanged()
            }
            1 -> {     // Channels and categories
                LiveOptions.forget(c, "channelSort", "categorySort", "suggestFavorites")
                LiveOptions.setCountryTags(c, true)
                LiveOptions.setVoiceChannels(c, true)
                LiveOptions.setResolutionBadges(c, true)
                if (LiveOptions.logoSource(c) != LiveOptions.LOGOS_PROVIDER) setLogoSource(c, LiveOptions.LOGOS_PROVIDER)
                view.sortChanged()
            }
            2 -> {     // Guide
                LiveOptions.forget(c, "guideHours", "pastDays", "fullGuide", "daysAhead", "guideOnStart", "guideLogosLeft", "guideSoft", "guideBigLogos", "guideGrey", "guideStatus", "guideTags", "workOutRepeats", "correctTags", "premieres")
                view.restyle()
                if (LiveOptions.guideShiftMinutes(c) != 0) shiftGuide(c, 0)
                if (LiveOptions.guideCompact(c)) sizeGuide(c, false)
                view.guideReplaced()
            }
            DESIGN_SECTION -> {
                LiveTheme.resetAll(c)
                LiveOptions.forget(c, "panelOpacity", "playerLogoSteady", "shortSettings")
                opacity = LiveOptions.panelOpacity(c)
                LiveTheme.applyFonts(c)
                view.restyle()
            }
            REMINDERS_SECTION -> {
                LiveOptions.setRemind(c, 1, false)
                setMatchAlerts(c, false)
                LiveOptions.setMatchCard(c, false)
                LiveOptions.setRemindWatching(c, false)
                LiveOptions.setScores(c, true)
                LiveOptions.setGoalAlerts(c, true)
                LiveSchedule.armAll(c)
            }
            RECORDINGS_SECTION -> {     // the recordings' times (never the recordings)
                LiveOptions.setRecordPadding(c, 0, 2)
                LiveOptions.forget(c, "recordOff", "streamLimit", "attention", "missedShows")
                LiveSchedule.armAll(c)
            }
            PARENTAL_SECTION -> {     // the age lock and the profiles' options (never the PIN)
                LiveOptions.forget(c, "ageLock", "askProfile", "historyMax")
                view.historyChanged()
            }
            else -> {
            }
        }
    }

    /** Stream health: the channels with the most trouble this week (OK watches one), and Clear. */
    private fun healthList(c: Context) {
        val list = LiveHealth.week(c)
        if (list.isEmpty()) {
            view.flash(Ui.tr("Nenhum canal com problemas nos últimos 7 dias", "No channel had trouble in the last 7 days"))
            return
        }
        val n = Math.min(10, list.size)
        val items = arrayOfNulls<String>(n + 1)
        val icons = arrayOfNulls<String>(n + 1)
        for (i in 0 until n) {
            val e = list[i]
            items[i] = e.name + "  —  " + LiveHealth.describe(e)
            icons[i] = "play"
        }
        items[n] = Ui.tr("Limpar a lista", "Clear the list")
        icons[n] = "delete"
        LiveSheet.menu(c)
            .asList()
            .setTitle(Ui.tr("Saúde dos canais", "Stream health"))
            .setMessage(Ui.tr("Últimos 7 dias, os com mais problemas primeiro. OK assiste ao canal.",
                "The last 7 days, the most trouble first. OK watches the channel."))
            .setIcons(*icons)
            .setItems(items, DialogInterface.OnClickListener { d, which ->
                if (which == n) {
                    LiveHealth.clear(c)
                    view.flash(Ui.tr("Lista limpa", "List cleared"))
                    view.invalidate()
                    return@OnClickListener
                }
                val l = view.lineup()
                val ch = l?.find(list[which].id)
                if (ch == null) {
                    view.flash(Ui.tr("Esse canal não está mais na lista", "That channel isn't in the list any more"))
                    return@OnClickListener
                }
                view.closeSettings()
                live.play(ch)
            })
            .show()
    }

    private fun cycle(dir: Int) {
        val c = context()
        val focus = id()
        when (focus) {
            FRAME_RATE_ROW -> { LiveOptions.setFrameRate(c, !LiveOptions.frameRate(c)); live.playbackChanged(); announce(); return }
            REWIND_ANY_ROW -> { LiveOptions.setRewindAny(c, !LiveOptions.rewindAny(c)); live.playbackChanged(); announce(); return }
            PASSTHROUGH_ROW -> { LiveOptions.setPassthrough(c, !LiveOptions.passthrough(c)); live.playbackChanged(); announce(); return }
            AUDIO_LANG_ROW -> {
                if (!LiveOptions.audioLanguage(c).isEmpty()) {
                    live.clearAudioLanguage()
                    announce()
                }
                return
            }
            TUNNELING_ROW -> { LiveOptions.setTunneling(c, !LiveOptions.tunneling(c)); live.playbackChanged(); announce(); return }
            MERGE_ROW -> { LiveOptions.setMerge(c, !LiveOptions.merge(c)); live.relist(); announce(); return }
            COUNTRY_ROW -> { LiveOptions.setCountryTags(c, !LiveOptions.countryTags(c)); view.invalidate(); announce(); return }
            HIDE_NO_GUIDE_ROW -> { LiveOptions.setHideNoGuide(c, !LiveOptions.hideNoGuide(c)); live.relist(); announce(); return }
            BREAKS_ROW -> { LiveOptions.setAdBreaks(c, !LiveOptions.adBreaks(c)); announce(); return }
            BREAKS_AUTO_ROW -> { LiveOptions.setAdBreaksAuto(c, !LiveOptions.adBreaksAuto(c)); announce(); return }
            PREVIEW_CHANNEL_ROW -> { LiveOptions.setChannelPreview(c, !LiveOptions.channelPreview(c)); announce(); return }
            MULTI_OK_ROW -> { LiveOptions.setMultiOkFull(c, !LiveOptions.multiOkFull(c)); announce(); return }
            OK_OPENS_ROW -> { LiveOptions.setFlagOption(c, "okOnBar", !LiveOptions.okOnBar(c)); announce(); return }
            STREAM_LINE_ROW -> { LiveOptions.setStreamDetails(c, (LiveOptions.streamDetails(c) + dir + 3) % 3); announce(); return }
            TITLE_ROW -> { LiveOptions.setFlagOption(c, "titleScroll", LiveOptions.titleLines(c)); announce(); return }
            TROUBLE_ROW -> { LiveOptions.setFlagOption(c, "troubleHelp", !LiveOptions.troubleHelp(c)); announce(); return }
            REWIND_INTO_ROW -> { LiveOptions.setFlagOption(c, "rewindInto", !LiveOptions.rewindInto(c)); announce(); return }
            SMALL_PIC_ROW -> { LiveOptions.setFlagOption(c, "smallPicture", !LiveOptions.smallPicture(c)); announce(); return }
            TUNE_CARD_ROW -> { LiveOptions.setFlagOption(c, "tuneCard", !LiveOptions.tuneCard(c)); announce(); return }
            PAST_BUTTONS_ROW -> { LiveOptions.setFlagOption(c, "pastButtons", !LiveOptions.pastButtons(c)); announce(); return }
            SPEED_ROW -> { LiveOptions.setCatchUpSpeed(c, (LiveOptions.catchUpSpeed(c) + dir + 3) % 3); announce(); return }
            RESERVE_ROW -> { LiveOptions.setLiveReserve(c, LiveOptions.step(LiveOptions.RESERVES, LiveOptions.liveReserve(c), dir)); announce(); return }
            PLAYER_STAYS_ROW -> { LiveOptions.setPlayerStays(c, LiveOptions.step(LiveOptions.STAYS, LiveOptions.playerStays(c), dir)); announce(); return }
            HIDE_ALL_ROW -> {
                LiveOptions.setFlagOption(c, "hideEverywhere", !LiveOptions.hideEverywhere(c))
                live.relist()
                announce()
                return
            }
            TAGS_ROW -> { LiveOptions.setGuideTags(c, (LiveOptions.guideTags(c) + dir + 3) % 3); view.restyle(); announce(); return }
            REPEATS_ROW -> { LiveOptions.setFlagOption(c, "workOutRepeats", !LiveOptions.workOutRepeats(c)); view.guideReplaced(); announce(); return }
            CORRECT_ROW -> { LiveOptions.setFlagOption(c, "correctTags", !LiveOptions.correctTags(c)); view.guideReplaced(); announce(); return }
            FIRSTS_ROW -> { LiveOptions.setFlagOption(c, "premieres", !LiveOptions.premieres(c)); view.guideReplaced(); announce(); return }
            SNOOZE_ROW -> { LiveOptions.setSnooze(c, LiveOptions.step(LiveOptions.SNOOZE, LiveOptions.snooze(c), dir)); announce(); return }
            BEST_ROW -> { LiveOptions.setFlagOption(c, "bestChannel", !LiveOptions.bestChannel(c)); announce(); return }
            WARN_ROW -> { LiveOptions.setFlagOption(c, "warnSwitch", !LiveOptions.warnSwitch(c)); announce(); return }
            TELL_ROW -> {
                LiveOptions.setFlagOption(c, "tellOthers", !LiveOptions.tellOthers(c))
                LivePlaylists.armOthers(c)
                announce()
                return
            }
            SHORT_ROW -> {
                LiveOptions.setShortSettings(c, !LiveOptions.shortSettings(c))
                showRow(SHORT_ROW)
                return
            }
            SUGGEST_ROW -> { LiveOptions.setSuggestFavorites(c, !LiveOptions.suggestFavorites(c)); announce(); return }
            MULTI_FREEZE_ROW -> { LiveOptions.setMultiFreeze(c, !LiveOptions.multiFreeze(c)); announce(); return }
            MULTI_CHIP_ROW -> { LiveOptions.setMultiviewHardware(c, !LiveOptions.multiviewHardware(c)); announce(); return }
            CLOSE_GAMES_ROW -> { LiveOptions.setCloseGames(c, !LiveOptions.closeGames(c)); announce(); return }
            ALERTS_HOME_ROW -> { LiveOptions.setAlertsOnHome(c, !LiveOptions.alertsOnHome(c)); announce(); return }
            ALERTS_QUIET_ROW -> { LiveOptions.setAlertsQuietRecording(c, !LiveOptions.alertsQuietRecording(c)); announce(); return }
            MATCH_CENTRE_ROW -> { LiveOptions.setMatchCentre(c, !LiveOptions.matchCentre(c)); announce(); return }
            SMART_ROW -> { LiveOptions.setSmartChannels(c, !LiveOptions.smartChannels(c)); live.relist(); announce(); return }
            SMART_FOLLOW_ROW -> { LiveOptions.setSmartFollowing(c, !LiveOptions.smartFollowing(c)); live.relist(); announce(); return }
            SMART_NEW_ROW -> { LiveOptions.setSmartNew(c, !LiveOptions.smartNew(c)); live.relist(); announce(); return }
            KEEP_PAST_ROW -> { LiveOptions.setKeepPast(c, !LiveOptions.keepPast(c)); announce(); return }
            CATCHUP_TABLE_ROW -> { LiveOptions.setCatchupTable(c, !LiveOptions.catchupTable(c)); announce(); return }
            MATCH_NAMES_ROW -> { LiveOptions.setMatchNames(c, !LiveOptions.matchNames(c)); live.relist(); announce(); return }
            HD_TWINS_ROW -> { LiveOptions.setHdTwins(c, !LiveOptions.hdTwins(c)); live.relist(); announce(); return }
            AVOID_BAD_ROW -> { LiveOptions.setAvoidBadSources(c, !LiveOptions.avoidBadSources(c)); announce(); return }
            CLASHES_ROW -> { LiveOptions.setRecordClashes(c, !LiveOptions.recordClashes(c)); announce(); return }
            RECORD_DRIVE_ROW -> {
                if (!LiveRecordings.hasDrive(c)) {
                    view.flash(Ui.tr("Nenhum drive USB conectado", "No USB drive plugged in"))
                    return
                }
                LiveOptions.setRecordToDrive(c, !LiveOptions.recordToDrive(c))
                announce()
                return
            }
            KEEP_DAYS_ROW -> { LiveOptions.setKeepDays(c, LiveOptions.step(LiveOptions.KEEP_DAYS, LiveOptions.keepDays(c), dir)); announce(); return }
            KEEP_SHOW_ROW -> { LiveOptions.setKeepPerShow(c, LiveOptions.step(LiveOptions.KEEP_SHOW, LiveOptions.keepPerShow(c), dir)); announce(); return }
            GUIDE_ALIGN_ROW -> { LiveOptions.setGuideLogosLeft(c, !LiveOptions.guideLogosLeft(c)); view.invalidate(); announce(); return }
            CATCHUP_BAR_ROW -> { LiveOptions.setCatchupBar(c, !LiveOptions.catchupBar(c)); view.invalidate(); announce(); return }
            ATTENTION_ROW -> { LiveOptions.setAttention(c, !LiveOptions.attention(c)); announce(); return }
            MISSED_ROW -> { LiveOptions.setMissedShows(c, Math.floorMod(LiveOptions.missedShows(c) + dir, 3)); announce(); return }
            LIMIT_ROW -> { LiveOptions.setStreamLimit(c, Math.floorMod(LiveOptions.streamLimit(c) + dir, 3)); announce(); return }
            RECORD_OFF_ROW -> { LiveOptions.setRecordOff(c, Math.floorMod(LiveOptions.recordOff(c) + dir, 3)); announce(); return }
            CATCHUP_NEXT_ROW -> { LiveOptions.setCatchupNext(c, Math.floorMod(LiveOptions.catchupNext(c) + dir, 3)); announce(); return }
            PLAYER_LOGO_ROW -> { LiveOptions.setPlayerLogoSteady(c, !LiveOptions.playerLogoSteady(c)); view.invalidate(); announce(); return }
            LOGO_SOURCE_ROW -> { setLogoSource(c, (LiveOptions.logoSource(c) + dir + 3) % 3); announce(); return }
            CHANNEL_MARK_ROW -> { LiveOptions.setChannelMark(c, (LiveOptions.channelMark(c) + dir + 3) % 3); view.invalidate(); announce(); return }
            VOICE_ROW -> { LiveOptions.setVoiceChannels(c, !LiveOptions.voiceChannels(c)); announce(); return }
            VOICE_COMMANDS_ROW -> { LiveOptions.setVoiceCommands(c, !LiveOptions.voiceCommands(c)); announce(); return }
            RES_BADGE_ROW -> { LiveOptions.setResolutionBadges(c, !LiveOptions.resolutionBadges(c)); view.invalidate(); announce(); return }
            STREAM_BADGES_ROW -> { LiveOptions.setStreamBadgePictures(c, !LiveOptions.streamBadgePictures(c)); view.invalidate(); announce(); return }
            BADGE_LOOK_ROW -> { LiveOptions.setBadgesInLook(c, !LiveOptions.badgesInLook(c)); view.invalidate(); announce(); return }
            GUIDE_PANEL_ROW -> { LiveOptions.setGuidePanel(c, !LiveOptions.guidePanel(c)); announce(); return }
            GUIDE_SEARCH_ROW -> { LiveOptions.setGuideSearchFull(c, !LiveOptions.guideSearchFull(c)); announce(); return }
            COMMUNITY_ON_ROW -> { LiveOptions.setCommunityDesigns(c, !LiveOptions.communityDesigns(c)); announce(); return }
            UNRATED_ROW -> {
                val on = !LiveOptions.unratedNeedsPin(c)
                family(Runnable { LiveOptions.setUnratedNeedsPin(context(), on) })
                return
            }
            RECORD_EARLY_ROW -> {
                LiveOptions.setRecordPadding(c, LiveOptions.step(LiveOptions.RECORD_EARLY, LiveOptions.recordEarly(c), dir), LiveOptions.recordLate(c))
                LiveSchedule.armAll(c)
                announce()
                return
            }
            RECORD_LATE_ROW -> {
                LiveOptions.setRecordPadding(c, LiveOptions.recordEarly(c), LiveOptions.step(LiveOptions.RECORD_LATE, LiveOptions.recordLate(c), dir))
                announce()
                return
            }
            REMIND_LEAD_ROW -> {
                LiveOptions.setRemind(c, LiveOptions.step(LiveOptions.REMIND_LEAD, LiveOptions.remindLead(c), dir), LiveOptions.remindAuto(c))
                LiveSchedule.armAll(c)      // the alarms move with it
                announce()
                return
            }
            REMIND_AUTO_ROW -> { LiveOptions.setRemind(c, LiveOptions.remindLead(c), !LiveOptions.remindAuto(c)); announce(); return }
            HISTORY_ROW -> {
                LiveOptions.setHistoryMax(c, LiveOptions.step(LiveOptions.HISTORY_MAX, LiveOptions.historyMax(c), dir))
                Xtream.trimRecent(c)
                view.historyChanged()
                announce()
                return
            }
            CC_ON_ROW -> {
                live.setSubtitlesOn(!LiveOptions.subtitles(c))
                announce()
                return
            }
            CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> {
                var size = LiveOptions.ccSize(c)
                var color = LiveOptions.ccColor(c)
                var style = LiveOptions.ccStyle(c)
                if (focus == CC_SIZE_ROW) size = (size + dir + LiveOptions.CC_SIZES.size) % LiveOptions.CC_SIZES.size
                else if (focus == CC_COLOR_ROW) color = (color + dir + LiveOptions.CC_COLORS.size) % LiveOptions.CC_COLORS.size
                else style = (style + dir + LiveOptions.CC_STYLES) % LiveOptions.CC_STYLES
                LiveOptions.setCaptions(c, size, color, style)
                view.captionsChanged()
                announce()
                return
            }
            TEXT_SCALE_ROW -> { textScale(LiveOptions.step(LiveOptions.TEXT_SCALES, LiveOptions.textChoice(c), dir)); return }
            HIGH_CONTRAST_ROW -> {
                val on = !LiveOptions.highContrast(c)
                LiveOptions.setHighContrast(c, on)
                LiveTheme.contrast(on)
                view.themeChanged()
                view.restyle()
                announce()
                return
            }
            OPACITY_ROW -> {
                LiveOptions.setPanelOpacity(c, LiveOptions.step(LiveOptions.PANEL_OPACITY, LiveOptions.panelOpacity(c), dir))
                opacity = LiveOptions.panelOpacity(c)
                announce()
                return
            }
            THEME_ROW -> {
                if (!ownColor()) {
                    view.flash(Ui.tr("Escolha o design Glassio, ou o foco do Glassio no Personalizado, para escolher uma cor",
                        "Pick the Glassio design, or Glassio's focus in Custom, to choose a color"))
                    return
                }
                LiveTheme.set(c, (LiveTheme.current() + dir + LiveTheme.COUNT) % LiveTheme.COUNT)
                view.restyle()
                announce()
                return
            }
            STYLE_ROW -> {
                LiveTheme.setStyle(c, LiveTheme.step(LiveTheme.style(), dir, false))
                LiveTheme.applyFonts(c)
                view.restyle()
                announce()
                return
            }
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> {     // the next design for that part, in the lists' order, round
                val part = partOf(focus)
                val n = LiveTheme.SOURCES.size
                LiveTheme.setCustomPart(c, part, LiveTheme.SOURCES[(LiveTheme.sourceIndex(LiveTheme.customPart(part)) + dir + n) % n])
                restyled(c)
                return
            }
            MORNING_ROW -> {
                LiveTheme.setMorning(c, LiveTheme.step(LiveTheme.morningStyle(), dir, true))
                LiveTheme.applyFonts(c)
                view.restyle()
                announce()
                return
            }
            LATE_ROW -> {
                LiveTheme.setLate(c, LiveTheme.step(LiveTheme.lateStyle(), dir, true))
                LiveTheme.applyFonts(c)
                view.restyle()
                announce()
                return
            }
            NIGHT_ROW -> {       // the same, or one of the designs in the lists' order, round
                LiveTheme.setNight(c, LiveTheme.step(LiveTheme.nightStyle(), dir, true))
                LiveTheme.applyFonts(c)
                view.restyle()
                announce()
                return
            }
            GUIDE_HOURS_ROW -> { LiveOptions.setGuideHours(c, LiveOptions.step(LiveOptions.GUIDE_HOURS, LiveOptions.guideHours(c), dir)); announce(); return }
            PAST_DAYS_ROW -> { LiveOptions.setPastDays(c, LiveOptions.step(LiveOptions.PAST_DAYS, LiveOptions.pastDays(c), dir)); announce(); return }
            GUIDE_START_ROW -> { LiveOptions.setGuideOnStart(c, !LiveOptions.guideOnStart(c)); announce(); return }
            FULL_GUIDE_ROW -> {
                LiveOptions.setFullGuide(c, !LiveOptions.fullGuide(c))
                if (LiveOptions.fullGuide(c)) live.updateGuide(false)
                view.guideReplaced()
                announce()
                return
            }
            DAYS_AHEAD_ROW -> { LiveOptions.setDaysAhead(c, LiveOptions.step(LiveOptions.DAYS_AHEAD, LiveOptions.daysAhead(c), dir)); announce(); return }
            GUIDE_SHIFT_ROW -> { shiftGuide(c, LiveOptions.step(LiveOptions.GUIDE_SHIFTS, LiveOptions.guideShiftMinutes(c), dir)); announce(); return }
            BOOT_ROW -> { LiveOptions.setStartOnBoot(c, !LiveOptions.startOnBoot(c)); announce(); return }
            WAKE_ROW -> { LiveOptions.setStartOnWake(c, !LiveOptions.startOnWake(c)); announce(); return }
            HOME_ROW -> { LiveOptions.setHomeOnStart(c, !LiveOptions.homeOnStart(c)); announce(); return }
            MATCH_ROW -> { setMatchAlerts(c, !LiveOptions.followAll(c)); announce(); return }
            MATCH_STYLE_ROW -> { LiveOptions.setMatchCard(c, !LiveOptions.matchCard(c)); announce(); return }
            GUIDE_FOCUS_ROW -> { guideLook(c, "guideSoft", !LiveOptions.guideSoft(c)); announce(); return }
            GUIDE_LOGOS_ROW -> { guideLook(c, "guideBigLogos", !LiveOptions.guideBigLogos(c)); announce(); return }
            GUIDE_GREY_ROW -> { guideLook(c, "guideGrey", !LiveOptions.guideGrey(c)); announce(); return }
            GUIDE_STATUS_ROW -> { guideLook(c, "guideStatus", !LiveOptions.guideStatus(c)); announce(); return }
            GUIDE_SIZE_ROW -> { sizeGuide(c, !LiveOptions.guideCompact(c)); announce(); return }
            REMIND_WATCHING_ROW -> { LiveOptions.setRemindWatching(c, !LiveOptions.remindWatching(c)); announce(); return }
            SCORES_ROW -> { LiveOptions.setScores(c, !LiveOptions.scores(c)); announce(); return }
            SPOILER_GUARD_ROW -> { LiveOptions.setSpoilerGuard(c, !LiveOptions.spoilerGuard(c)); announce(); return }
            MOMENTS_TIMING_ROW -> {
                LiveOptions.setMomentsShift(c, LiveOptions.step(LiveOptions.MOMENTS_SHIFT, LiveOptions.momentsShift(c), dir))
                announce()
                return
            }
            UP_NEXT_ROW -> { LiveOptions.setUpNextCard(c, !LiveOptions.upNextCard(c)); announce(); return }
            GOALS_ROW -> {
                if (LiveOptions.scores(c)) LiveOptions.setGoalAlerts(c, !LiveOptions.goalAlerts(c))
                announce()
                return
            }
            MATCH_NEWS_ROW -> {
                if (LiveOptions.scores(c)) LiveOptions.setMatchNews(c, !LiveOptions.matchNews(c))
                announce()
                return
            }
            RED_CARD_ROW -> {
                if (LiveOptions.scores(c)) LiveOptions.setRedCardAlerts(c, !LiveOptions.redCardAlerts(c))
                announce()
                return
            }
            KIDS_LIMIT_ROW -> { val v = LiveOptions.step(LiveFamily.LIMITS, LiveFamily.limit(c), dir); family(Runnable { LiveFamily.setLimit(context(), v) }); return }
            KIDS_BEDTIME_ROW -> { val v = LiveOptions.step(LiveFamily.BEDTIMES, LiveFamily.bedtime(c), dir); family(Runnable { LiveFamily.setBedtime(context(), v) }); return }
            KIDS_AGE_ROW -> { val v = LiveOptions.step(LiveFamily.KIDS_AGES, LiveFamily.kidsAge(c), dir); family(Runnable { LiveFamily.setKidsAge(context(), v) }); return }
            AGE_ROW -> {
                val age = LiveOptions.step(LiveOptions.AGE_LOCKS, LiveOptions.ageLock(c), dir)
                if (age > 0 && !LiveOptions.hasPin(c)) {     // the lock needs a PIN: one now
                    view.askNewPin {
                        LiveOptions.setAgeLock(context(), age)
                        announce()
                        view.invalidate()
                    }
                    return
                }
                LiveOptions.setAgeLock(c, age)
                if (age > 0 && !LiveOptions.fullGuide(c)) view.flash(Ui.tr("As classificações vêm do guia completo: ligue-o em Guia.",
                    "Ratings come from the full guide: turn it on in Guide."))
                announce()
                return
            }
            PREVIEW_ROW -> { LiveOptions.setHomePreviews(c, !LiveOptions.homePreviews(c)); announce(); return }
            else -> {
            }
        }
        if (focus == CHANNEL_SORT_ROW) {
            LiveOptions.setChannelSort(c, (LiveOptions.channelSort(c) + dir + 3) % 3)
            view.sortChanged()
            announce()
            return
        }
        if (focus == CATEGORY_SORT_ROW) {
            val byName = LiveOptions.categorySort(c) == LiveOptions.BY_NAME
            LiveOptions.setCategorySort(c, if (byName) LiveOptions.PROVIDER else LiveOptions.BY_NAME)
            view.sortChanged()
            announce()
            return
        }
        if (focus == FORMAT_ROW) {
            val at = Arrays.asList(*FORMATS).indexOf(LiveOptions.format(c))
            LiveOptions.setFormat(c, FORMATS[(Math.max(0, at) + dir + FORMATS.size) % FORMATS.size])
        } else {
            LiveOptions.setBuffer(c, (LiveOptions.buffer(c) + dir + 3) % 3)
        }
        live.playbackChanged()
        announce()
    }

    /** Into a group, or More settings. */
    private fun openGroup(id: Int) {
        group = id
        show(ROWS, 0)
    }

    private fun activate() {
        val c = context()
        if (screen == ROWS && group(id())) {
            openGroup(id())
            return
        }
        if (id() == STYLE_ROW) {
            openGallery(true)
            return
        }
        if (screen == ROWS && choose(c, id())) return
        if (screen == FOLLOWING) {      // stop following it
            val term = following[focus]
            LiveFollow.remove(c, term)
            view.flash(Ui.tr("Deixou de seguir ", "Not following ") + term)
            following = LiveFollow.all(c)
            if (following.isEmpty()) showRow(FOLLOW_ROW)
            else show(FOLLOWING, Math.min(focus, following.size - 1))
            return
        }
        if (screen == SERIES) {     // stop it
            LiveSeries.remove(c, series[focus])
            view.flash(Ui.tr("Série parada", "Series stopped"))
            series = series(c, listRecordings)
            if (series.isEmpty()) showRow(if (listRecordings) SERIES_RECORD_ROW else SERIES_ROW)
            else show(SERIES, Math.min(focus, series.size - 1))
            return
        }
        if (screen == SCHEDULE) {       // cancel it
            val it = scheduled[focus]
            LiveSchedule.cancel(c, it.key())
            view.flash(if (LiveSchedule.reminder(it)) Ui.tr("Lembrete cancelado", "Reminder cancelled")
            else Ui.tr("Gravação cancelada", "Recording cancelled"))
            scheduled = scheduled(c, listRecordings)
            if (scheduled.isEmpty()) showRow(if (listRecordings) RECORD_LIST_ROW else SCHEDULE_ROW)
            else show(SCHEDULE, Math.min(focus, scheduled.size - 1))
            return
        }
        if (screen == SEPARATE) {       // merged again
            val e = separate[focus]
            LiveOptions.setSeparate(c, e[0], e[1], false)
            view.flash(Ui.tr("Juntado de novo", "Merged again") + ": " + e[1])
            live.relist()
            separate = LiveOptions.separate(c)
            if (separate.isEmpty()) showRow(SEPARATE_ROW)
            else show(SEPARATE, Math.min(focus, separate.size - 1))
            return
        }
        if (screen == BUTTONS) {
            if (carrying) carrying = false
            else LiveOptions.setPlayerButtons(c, LiveOptions.playerButtons(c) xor (1 shl LiveOptions.playerOrder(c)[focus]))
            view.invalidate()
            announce()
            return
        }
        if (screen == HIDDEN) {
            val cat = view.providerCategories()[focus]
            LiveOptions.setHidden(c, cat.id, !LiveOptions.hidden(c).contains(cat.id))
            view.hiddenChanged()
            view.removeCallbacks(hideSync)
            view.postDelayed(hideSync, 4000)
            announce()
            return
        }
        if (screen == LOCKED) {
            val cat = view.providerCategories()[focus]
            LiveOptions.setLocked(c, cat.id, !LiveOptions.locked(c).contains(cat.id))
            view.invalidate()
            announce()
            return
        }
        if (screen == ORDER) {
            if (carrying) saveOrder()
            carrying = !carrying
            announce()
            return
        }
        if (screen == KEYS) {
            cycleKey(1)
            return
        }
        when (id()) {
            CHECK_ROW -> {
                pages.openCheck()
                show(CHECK, 0)
            }
            GUIDE_PAGE_ROW -> {
                pages.openGuide()
                show(GUIDE_PAGE, 0)
            }
            FORMAT_ROW, BUFFER_ROW, FRAME_RATE_ROW, REWIND_ANY_ROW, PASSTHROUGH_ROW, AUDIO_LANG_ROW, TUNNELING_ROW, MERGE_ROW,
            CHANNEL_SORT_ROW, CATEGORY_SORT_ROW, COUNTRY_ROW, HIDE_NO_GUIDE_ROW, KEEP_PAST_ROW, BREAKS_ROW, BREAKS_AUTO_ROW,
            PREVIEW_CHANNEL_ROW, MULTI_CHIP_ROW, CLOSE_GAMES_ROW, ALERTS_HOME_ROW, ALERTS_QUIET_ROW, MATCH_CENTRE_ROW, SMART_ROW,
            SMART_FOLLOW_ROW, SMART_NEW_ROW, CATCHUP_TABLE_ROW, MATCH_NAMES_ROW, HD_TWINS_ROW, AVOID_BAD_ROW, CLASHES_ROW,
            RECORD_DRIVE_ROW, VOICE_ROW, VOICE_COMMANDS_ROW, RES_BADGE_ROW, STREAM_BADGES_ROW, BADGE_LOOK_ROW, GUIDE_SEARCH_ROW,
            GUIDE_PANEL_ROW, HIGH_CONTRAST_ROW, UNRATED_ROW, COMMUNITY_ON_ROW, GUIDE_ALIGN_ROW, CATCHUP_BAR_ROW, CATCHUP_NEXT_ROW,
            RECORD_OFF_ROW, LIMIT_ROW, ATTENTION_ROW, MISSED_ROW, MULTI_OK_ROW, MULTI_FREEZE_ROW, SHORT_ROW, SUGGEST_ROW,
            OK_OPENS_ROW, STREAM_LINE_ROW, TROUBLE_ROW, REWIND_INTO_ROW, SMALL_PIC_ROW, TUNE_CARD_ROW, PAST_BUTTONS_ROW, SPEED_ROW,
            RESERVE_ROW, TITLE_ROW, PLAYER_STAYS_ROW, HIDE_ALL_ROW, TAGS_ROW, REPEATS_ROW, CORRECT_ROW, FIRSTS_ROW, SNOOZE_ROW,
            BEST_ROW, WARN_ROW, TELL_ROW, PLAYER_LOGO_ROW, LOGO_SOURCE_ROW, CHANNEL_MARK_ROW, GUIDE_HOURS_ROW, PAST_DAYS_ROW,
            GUIDE_START_ROW, FULL_GUIDE_ROW, DAYS_AHEAD_ROW, GUIDE_SHIFT_ROW, BOOT_ROW, WAKE_ROW, HOME_ROW, MATCH_ROW,
            MATCH_STYLE_ROW, REMIND_WATCHING_ROW, SCORES_ROW, SPOILER_GUARD_ROW, MOMENTS_TIMING_ROW, UP_NEXT_ROW, GOALS_ROW,
            MATCH_NEWS_ROW, RED_CARD_ROW, GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_GREY_ROW, GUIDE_STATUS_ROW,
            AGE_ROW, KIDS_LIMIT_ROW, KIDS_BEDTIME_ROW, KIDS_AGE_ROW, PREVIEW_ROW, REMIND_LEAD_ROW, RECORD_EARLY_ROW,
            RECORD_LATE_ROW, KEEP_DAYS_ROW, KEEP_SHOW_ROW, REMIND_AUTO_ROW, THEME_ROW, STYLE_ROW, NIGHT_ROW, CUSTOM_BG_ROW,
            CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW, MORNING_ROW, LATE_ROW,
            OPACITY_ROW, TEXT_SCALE_ROW, HISTORY_ROW, CC_ON_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> cycle(1)
            SMART_ADD_ROW -> {
                askSmart()
                return
            }
            GUIDE_SOURCE_ROW -> {
                guideSources(false)
                return
            }
            GUIDE_NOW_ROW -> {
                if (!LiveOptions.fullGuide(c)) view.flash(Ui.tr("Primeiro ligue o guia completo.", "Turn on the full guide first."))
                else if (!XmltvStore.running()) live.updateGuide(true)
            }
            FOLLOW_ROW -> {
                following = LiveFollow.all(c)
                if (following.isEmpty()) view.flash(Ui.tr("Nada seguido: busque um time ou programa e escolha Seguir.",
                    "Nothing followed yet: search for a team or a show and pick Follow."))
                else show(FOLLOWING, 0)
            }
            SERIES_ROW, SERIES_RECORD_ROW -> {
                listRecordings = id() == SERIES_RECORD_ROW
                series = series(c, listRecordings)
                if (series.isEmpty()) view.flash(Ui.tr("Nenhuma série: OK num programa futuro no guia → Todos os episódios…",
                    "No series yet: OK on a later show in the guide → Every episode…"))
                else show(SERIES, 0)
            }
            SCHEDULE_ROW, RECORD_LIST_ROW -> {
                listRecordings = id() == RECORD_LIST_ROW
                if (!listRecordings) {
                    LiveRemindersPage(c, view).show()
                } else {
                    scheduled = scheduled(c, listRecordings)
                    if (scheduled.isEmpty()) view.flash(Ui.tr("Nada marcado: segure OK num programa do guia.", "Nothing set: hold OK on a show in the guide."))
                    else show(SCHEDULE, 0)
                }
            }
            RECORDINGS_ROW -> view.openRecordings()
            SEPARATE_ROW -> {
                separate = LiveOptions.separate(c)
                if (!LiveOptions.merge(c)) view.flash(Ui.tr("Primeiro ligue Juntar canais parecidos.", "Turn on Merge similar channels first."))
                else if (separate.isEmpty()) view.flash(Ui.tr("Nenhum: segure OK num canal juntado no guia.", "None: hold OK on a merged channel in the guide."))
                else show(SEPARATE, 0)
            }
            LOCK_ADULT_ROW -> lockAdult()
            PLAYER_BUTTONS_ROW -> show(BUTTONS, 0)
            HIDDEN_ROW -> show(HIDDEN, 0)
            HAND_GUIDES_ROW -> {
                if (LiveChannelEdits.guided(c).isEmpty()) {
                    view.flash(Ui.tr("Nenhum guia escolhido à mão", "No guides chosen by hand"))
                } else {
                    LiveSheet.menu(c)
                        .setTitle(Ui.tr("Todos automáticos de novo?", "All automatic again?"))
                        .setIcons("history", "close")
                        .setItems(arrayOf(Ui.tr("Sim, automáticos", "Yes, automatic"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                            if (which != 0) return@OnClickListener
                            LiveChannelEdits.clearGuides(c)
                            live.relistAndGuide(false)
                            view.flash(Ui.tr("Guias automáticos de novo", "Guides automatic again"))
                            view.invalidate()
                        })
                        .show()
                }
            }
            CLEAR_HISTORY_ROW -> {
                if (Xtream.recent(c).isEmpty()) {
                    view.flash(Ui.tr("O Histórico já está vazio", "History is already empty"))
                } else {
                    LiveSheet.menu(c)
                        .setTitle(Ui.tr("Limpar o Histórico?", "Clear History?"))
                        .setIcons("delete", "close")
                        .setItems(arrayOf(Ui.tr("Limpar", "Clear"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                            if (which != 0) return@OnClickListener
                            Xtream.clearRecent(c)
                            view.historyChanged()
                            view.flash(Ui.tr("Histórico limpo", "History cleared"))
                        })
                        .show()
                }
            }
            EXPORT_ROW -> {
                if (LiveBackup.available()) {
                    val favs: List<Xtream.Channel> = ArrayList(favorites())
                    Thread({
                        var msg: String
                        try {
                            LiveBackup.exportAll(c, favs)
                            msg = Ui.tr("Backup salvo em Downloads", "Backup saved to Downloads") + ": " + LiveBackup.FULL
                        } catch (e: IOException) {
                            AppLog.w("live: backup: " + e.message)
                            msg = Ui.tr("Não deu para fazer o backup", "Couldn't make the backup")
                        } catch (e: RuntimeException) {
                            AppLog.w("live: backup: " + e.message)
                            msg = Ui.tr("Não deu para fazer o backup", "Couldn't make the backup")
                        }
                        val m = msg
                        view.post { view.flash(m) }
                    }, "backup").start()
                }
            }
            IMPORT_ROW -> {
                val l = view.lineup()
                if (LiveBackup.available() && l != null && l.categories.size >= 2) {
                    val all: List<Xtream.Channel> = ArrayList(l.every())
                    LiveSheet.menu(c)
                        .setTitle(Ui.tr("Restaurar o backup?", "Restore the backup?"))
                        .setMessage(Ui.tr("Os ajustes, favoritos, perfis e lembretes de agora dão lugar aos do backup.",
                            "Your settings, favorites, profiles and reminders now are replaced by the backup's."))
                        .setIcons("history", "close")
                        .setItems(arrayOf(Ui.tr("Restaurar", "Restore"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                            if (which != 0) return@OnClickListener
                            Thread({
                                var ok: Boolean
                                try {
                                    ok = LiveBackup.restoreAll(c, all)
                                } catch (e: IOException) {
                                    AppLog.w("live: restore: " + e.message)
                                    ok = false
                                } catch (e: RuntimeException) {
                                    AppLog.w("live: restore: " + e.message)
                                    ok = false
                                }
                                val done = ok
                                view.post {
                                    if (!done) {
                                        view.flash(Ui.tr("Nenhum backup em Downloads", "No backup in Downloads"))
                                        return@post
                                    }
                                    view.flash(Ui.tr("Backup restaurado", "Backup restored"))
                                    live.restored()
                                }
                            }, "restore").start()
                        })
                        .show()
                }
            }
            ORDER_ROW -> {
                if (favorites().isEmpty()) view.flash(Ui.tr("Nenhum favorito ainda: segure OK num programa do guia.",
                    "No favorites yet: hold OK on a show in the guide."))
                else show(ORDER, 0)
            }
            PIN_ROW -> {
                if (!LiveOptions.hasPin(c)) {
                    view.askNewPin {
                        live.unlock()
                        view.flash(Ui.tr("PIN ligado", "PIN on"))
                    }
                } else {
                    view.askPin({ pinChoices() }, null)
                }
            }
            LOCKED_ROW -> {
                if (!LiveOptions.hasPin(c)) view.flash(Ui.tr("Primeiro ligue o PIN dos pais.", "Turn on the parental PIN first."))
                else if (live.isUnlocked()) show(LOCKED, 0)
                else view.askPin({ live.unlock(); show(LOCKED, 0) }, null)
            }
            HEALTH_ROW -> healthList(c)
            RESET_ROW -> askReset(c, section)
            SAVE_DESIGN_ROW -> {
                if (LiveTheme.style() != LiveTheme.CUSTOM) {
                    view.flash(Ui.tr("Escolha Personalizado (ou um código de design) primeiro", "Choose Custom (or a design code) first"))
                } else {
                    val code = LiveTheme.code()
                    LiveNamePad.ask(c, Ui.tr("Nome do design", "Name this design"), "", LiveNamePad.Done { name ->
                        if (LiveDesigns.keep(c, name, code)) view.flash(Ui.tr("Guardado em Meus designs", "Kept in My designs"))
                        else view.flash(Ui.tr("Meus designs está cheio (20): apague um", "My designs is full (20): delete one"))
                        view.invalidate()
                    })
                }
            }
            MY_DESIGNS_ROW -> myDesigns()
            COMMUNITY_ROW -> communityDesigns()
            CODE_ROW ->      // another TV's design, by its code
                LivePinPad.askNumber(c, Ui.tr("Código do design", "Design code"), Ui.tr("Os 8 números de outra TV", "The 8 digits from another TV"), LivePinPad.Done { typed ->
                    if (!LiveTheme.useCode(c, typed)) return@Done false
                    LiveTheme.applyFonts(c)
                    view.restyle()
                    showRow(CODE_ROW)      // Custom's rows came in above it: the focus stays on it
                    view.flash(Ui.tr("Design da outra TV aplicado", "The other TV's design is on"))
                    true
                })
            SUBSCRIPTION_ROW -> {
                view.flash(Ui.tr("Perguntando ao provedor…", "Asking your provider…"))
                val app = c.applicationContext
                Thread({
                    val a = Xtream.account(app)
                    view.post {
                        view.flash(if (a == null) Ui.tr("O provedor não respondeu", "Your provider didn't answer") else Ui.tr("Assinatura atualizada", "Subscription checked"))
                        view.invalidate()
                    }
                }, "account").start()
            }
            PROFILES_ROW -> {
                view.closeSettings()
                view.openProfiles()
            }
            ASK_PROFILE_ROW -> {
                LiveOptions.setAskProfile(c, !LiveOptions.askProfile(c))
                announce()
            }
            PLAYLISTS_ROW -> LivePlaylistsPage(c, view, live).show()
            ADD_PLAYLIST_ROW -> {
                view.closeSettings()
                live.addPlaylist()
            }
            else -> {
                // With a PIN, signing out asks for it too (otherwise it'd be a way around the lock).
                if (LiveOptions.hasPin(c) && !live.isUnlocked()) view.askPin({ live.unlock(); view.confirmSignOut() }, null)
                else view.confirmSignOut()
            }
        }
    }

    /** Match alerts set: the followed reminders made again for it (off the screen's thread). */
    private fun setMatchAlerts(c: Context, all: Boolean) {
        if (all == LiveOptions.followAll(c)) return
        LiveOptions.setFollowAll(c, all)
        val app = c.applicationContext
        Thread({ LiveFollow.redo(app) }, "follow-redo").start()
    }

    /** A Smart channel of your own: the words it looks for, which also name it. */
    private fun askSmart() {
        val c = context()
        LiveNamePad.ask(c, Ui.tr("Canal inteligente", "Smart channel"), "", LiveNamePad.Done { name ->
            if (name.jtrim().isEmpty()) return@Done
            LiveSmart.add(c, name)
            live.relist()
            view.flash(Ui.tr("Adicionado: ", "Added: ") + name.jtrim())
        })
    }

    /** Test hook: the Guide sources menu. */
    fun testGuideSources() {
        guideSources(false)
    }

    /**
     * Guide sources: the provider's guide on or off, your links (each with how its last update went), and Add a link….
     * Leaving it with something changed fetches the full guide again.
     */
    private fun guideSources(changed: Boolean) {
        val c = context()
        val links = LiveGuideSources.links(c)
        val n = links.size
        val items = arrayOfNulls<CharSequence>(n + 2)
        val icons = arrayOfNulls<String>(n + 2)
        val provider = Xtream.xmltvUrl(c)
        val providerStatus = if (provider == null || provider.isEmpty()) "" else LiveGuideSources.status(c, provider)!!
        items[0] = Ui.tr("Guia do provedor", "Provider's guide") + " · " +
            (if (LiveGuideSources.provider(c)) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")) +
            (if (providerStatus.isEmpty()) "" else " · $providerStatus")
        icons[0] = "toggle"
        for (i in 0 until n) {
            val l = links[i]
            val status = LiveGuideSources.status(c, l.url!!)!!
            items[i + 1] = (i + 1).toString() + ". " + LiveGuideSources.site(l.url) + " · " + (if (l.on) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")) +
                (if (status.isEmpty()) "" else " · $status")
            icons[i + 1] = "guide"
        }
        items[n + 1] = Ui.tr("Adicionar um link…", "Add a link…")
        icons[n + 1] = "add"
        LiveSheet.menu(c).asList()
            .setTitle(Ui.tr("Fontes do guia", "Guide sources"))
            .setIcons(*icons)
            .setItems(items, DialogInterface.OnClickListener { d, which ->
                if (which == 0) {
                    LiveGuideSources.setProvider(c, !LiveGuideSources.provider(c))
                    guideSources(true)
                } else if (which == n + 1) {
                    askGuideLink(changed)
                } else {
                    guideLink(links, which - 1, changed)
                }
                view.invalidate()
            })
            .setOnCancelListener(DialogInterface.OnCancelListener { d ->
                if (changed) refetchGuide()
                view.invalidate()
            })
            .show()
    }

    /** One link: on or off, up, down, or remove. */
    private fun guideLink(links: List<LiveGuideSources.Link>, i: Int, changed: Boolean) {
        val c = context()
        val l = links[i]
        val items: MutableList<CharSequence> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Int> = ArrayList()
        items.add(if (l.on) Ui.tr("Desligar", "Turn off") else Ui.tr("Ligar", "Turn on"))
        icons.add("toggle")
        acts.add(0)
        if (i > 0) {
            items.add(Ui.tr("Subir", "Move up"))
            icons.add("swap")
            acts.add(1)
        }
        if (i < links.size - 1) {
            items.add(Ui.tr("Descer", "Move down"))
            icons.add("chevron_down")
            acts.add(2)
        }
        items.add(Ui.tr("Remover", "Remove"))
        icons.add("delete")
        acts.add(3)
        LiveSheet.menu(c)
            .setTitle(LiveGuideSources.site(l.url))
            .setIcons(*icons.toTypedArray())
            .setItems(items.toTypedArray(), DialogInterface.OnClickListener { d, which ->
                var next: MutableList<LiveGuideSources.Link> = ArrayList(links)
                when (acts[which]) {
                    0 -> next[i] = LiveGuideSources.Link(l.url, !l.on)
                    1 -> next = LiveGuideSources.moved(links, i, -1)
                    2 -> next = LiveGuideSources.moved(links, i, 1)
                    else -> next.removeAt(i)
                }
                LiveGuideSources.setLinks(c, next)
                guideSources(true)
            })
            .setOnCancelListener(DialogInterface.OnCancelListener { d -> guideSources(changed) })
            .show()
    }

    /** A link to add, typed with the TV's keyboard (http or https; .xml or .xml.gz). */
    private fun askGuideLink(changed: Boolean) {
        val c = context()
        val input = EditText(c)
        input.isSingleLine = true
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        input.hint = "https://…/guide.xml.gz"
        LiveTextEntry.show(c, Ui.tr("Adicionar um link", "Add a link"),
            Ui.tr("Um link XMLTV (.xml ou .xml.gz).", "An XMLTV link (.xml or .xml.gz)."), input, Consumer { typed ->
                val url = typed.jtrim()
                if (url.isEmpty()) {
                    guideSources(changed)
                    return@Consumer
                }
                if (!LiveGuideSources.valid(url)) {
                    view.flash(Ui.tr("O link precisa começar com http:// ou https://", "The link needs to start with http:// or https://"))
                    guideSources(changed)
                    return@Consumer
                }
                val next: MutableList<LiveGuideSources.Link> = ArrayList(LiveGuideSources.links(c))
                for (l in next) {
                    if (l.url!! == url) {
                        view.flash(Ui.tr("Esse link já está na lista", "That link is already in the list"))
                        guideSources(changed)
                        return@Consumer
                    }
                }
                next.add(LiveGuideSources.Link(url, true))
                LiveGuideSources.setLinks(c, next)
                guideSources(true)
            })
    }

    /** The sources changed: the full guide again (when it's on). */
    private fun refetchGuide() {
        if (LiveOptions.fullGuide(context()) && !XmltvStore.running()) live.updateGuide(true)
    }

    /** The PIN typed: change it, or turn the lock off. */
    private fun pinChoices() {
        live.unlock()
        LiveSheet.menu(context())
            .setTitle(Ui.tr("PIN dos pais", "Parental PIN"))
            .setIcons("person", "close")
            .setItems(arrayOf(Ui.tr("Trocar o PIN", "Change the PIN"), Ui.tr("Desligar o PIN", "Turn the PIN off")), DialogInterface.OnClickListener { d, which ->
                if (which == 0) {
                    view.askNewPin { view.flash(Ui.tr("PIN trocado", "PIN changed")) }
                } else {
                    LiveOptions.setPin(context(), null)
                    view.flash(Ui.tr("PIN desligado", "PIN off"))
                }
                view.invalidate()
            })
            .show()
    }

    /** The favorites as moved, in their file (the home screen reads it). */
    private fun saveOrder() {
        val list: List<Xtream.Channel> = ArrayList(favorites())
        val app = context().applicationContext
        Thread { Xtream.saveFavorites(app, list) }.start()
    }

    /** TalkBack reads the focused row and its value. */
    private fun announce() {
        if (screen == ROWS && firstValues != null && count() > 0) {     // its dot, at once
            val first: String? = firstValues!!.get(id())
            if (first != null && first == computeRowValue(id())) changed.remove(id())
            else if (first != null) changed.add(id())
        }
        if (count() == 0 || screen == MAIN || screen == CHECK || screen == GUIDE_PAGE || screen == GALLERY) return
        LiveSpeech.say(view, label(focus) + ", " + value(focus))
    }
}
