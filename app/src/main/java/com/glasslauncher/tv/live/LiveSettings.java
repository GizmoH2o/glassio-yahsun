package com.glasslauncher.tv.live;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Live TV's own settings, drawn over the video like the channel list (LiveView hands it the screen): the stream
 * format, the buffer, the categories hidden, the favorites' order, the parental PIN and the categories it locks, and
 * signing out. Each list has one white focus gliding between rows (the text under it turns dark), on springs.
 * Measurements in a 1920×1080 space (k = width / 1920).
 */
final class LiveSettings {
    // MAIN: the sections; ROWS: a section's settings; KEYS: the remote's buttons; the rest, lists a setting opens.
    private static final int MAIN = 0, HIDDEN = 1, ORDER = 2, LOCKED = 3, SCHEDULE = 4, SEPARATE = 5, ROWS = 6, KEYS = 7,
            SERIES = 8, FOLLOWING = 10, CHECK = 11, GUIDE_PAGE = 12, GALLERY = 13, BUTTONS = 14;
    // The first list: playback, the lists' order, the guide, opening by itself (all of these step with ← → and OK),
    // then the lists that open (hidden, favorites), the PIN, signing out.
    private static final int FORMAT_ROW = 0, BUFFER_ROW = 1, FRAME_RATE_ROW = 2, PASSTHROUGH_ROW = 3, TUNNELING_ROW = 4,
            MERGE_ROW = 5, CHANNEL_SORT_ROW = 6, CATEGORY_SORT_ROW = 7, GUIDE_HOURS_ROW = 8, PAST_DAYS_ROW = 9,
            GUIDE_START_ROW = 10, FULL_GUIDE_ROW = 11, DAYS_AHEAD_ROW = 12, GUIDE_SOURCE_ROW = 13, GUIDE_NOW_ROW = 14,
            BOOT_ROW = 15, WAKE_ROW = 16, PREVIEW_ROW = 17, SCHEDULE_ROW = 18, SEPARATE_ROW = 19, HIDDEN_ROW = 20,
            ORDER_ROW = 21, PIN_ROW = 22, LOCKED_ROW = 23, SIGN_OUT_ROW = 24, REMIND_LEAD_ROW = 25, REMIND_AUTO_ROW = 26,
            SERIES_ROW = 27, THEME_ROW = 28, HISTORY_ROW = 29, CLEAR_HISTORY_ROW = 30, EXPORT_ROW = 31, IMPORT_ROW = 32,
            PLAYLISTS_ROW = 33, ADD_PLAYLIST_ROW = 34, OPACITY_ROW = 35, CC_ON_ROW = 36, CC_SIZE_ROW = 37,
            CC_STYLE_ROW = 38, CC_COLOR_ROW = 39, AUDIO_LANG_ROW = 40, HOME_ROW = 41, PROFILES_ROW = 42, ASK_PROFILE_ROW = 43,
            FOLLOW_ROW = 44, AGE_ROW = 45, SUBSCRIPTION_ROW = 46, HEALTH_ROW = 47, STYLE_ROW = 48, NIGHT_ROW = 49,
            CUSTOM_BG_ROW = 50, CUSTOM_ROUND_ROW = 51, CUSTOM_LAYOUT_ROW = 52, MORNING_ROW = 53, LATE_ROW = 54, CODE_ROW = 55,
            RESET_ROW = 56, MATCH_ROW = 57, MATCH_STYLE_ROW = 58, REMIND_WATCHING_ROW = 59, GUIDE_SHIFT_ROW = 60, GUIDE_SIZE_ROW = 61, SCORES_ROW = 62, GOALS_ROW = 63, RECORD_LIST_ROW = 64, RECORDINGS_ROW = 65,
            SERIES_RECORD_ROW = 66, RECORD_EARLY_ROW = 67, RECORD_LATE_ROW = 68, COUNTRY_ROW = 69,
            VOICE_ROW = 70, GUIDE_ALIGN_ROW = 71, PLAYER_LOGO_ROW = 72, LOGO_SOURCE_ROW = 73,
            CUSTOM_FOCUS_ROW = 74, CUSTOM_INFO_ROW = 75, CUSTOM_FONT_ROW = 76, REWIND_ANY_ROW = 77,
            KEEP_DAYS_ROW = 79, KEEP_SHOW_ROW = 80, HIDE_NO_GUIDE_ROW = 81, LOCK_ADULT_ROW = 82, MATCH_NEWS_ROW = 83, RED_CARD_ROW = 84, CHANNEL_MARK_ROW = 85, SPOILER_GUARD_ROW = 86, UP_NEXT_ROW = 87, CHECK_ROW = 88, GUIDE_PAGE_ROW = 89, KEEP_PAST_ROW = 190, CATCHUP_TABLE_ROW = 191, MATCH_NAMES_ROW = 192, HD_TWINS_ROW = 193, AVOID_BAD_ROW = 194, CLASHES_ROW = 195, RECORD_DRIVE_ROW = 196, SMART_ROW = 197, SMART_FOLLOW_ROW = 198, SMART_NEW_ROW = 199, SMART_ADD_ROW = 200, MATCH_CENTRE_ROW = 201, CLOSE_GAMES_ROW = 202, ALERTS_HOME_ROW = 203, ALERTS_QUIET_ROW = 204, MULTI_CHIP_ROW = 205, PREVIEW_CHANNEL_ROW = 206, BREAKS_ROW = 207, BREAKS_AUTO_ROW = 208, KIDS_LIMIT_ROW = 209, KIDS_BEDTIME_ROW = 210, KIDS_AGE_ROW = 211, VOICE_COMMANDS_ROW = 212, UNRATED_ROW = 213, TEXT_SCALE_ROW = 214, HIGH_CONTRAST_ROW = 215, SAVE_DESIGN_ROW = 216, MY_DESIGNS_ROW = 217, COMMUNITY_ROW = 218, COMMUNITY_ON_ROW = 219, RES_BADGE_ROW = 220, STREAM_BADGES_ROW = 221, HAND_GUIDES_ROW = 222, GUIDE_SEARCH_ROW = 223, GUIDE_PANEL_ROW = 224, MOMENTS_TIMING_ROW = 225, CATCHUP_BAR_ROW = 226, CATCHUP_NEXT_ROW = 227, RECORD_OFF_ROW = 228, LIMIT_ROW = 229, GUIDE_FOCUS_ROW = 230, GUIDE_LOGOS_ROW = 231, GUIDE_GREY_ROW = 232, GUIDE_STATUS_ROW = 233, ATTENTION_ROW = 234, MISSED_ROW = 235, MULTI_OK_ROW = 236, MULTI_FREEZE_ROW = 237, SHORT_ROW = 238, SUGGEST_ROW = 239,
            // Rows that open some of the others (short settings).
            G_CAPTIONS = 240, G_MULTI = 241, G_CATCHUP = 242, G_OPEN = 243, G_LOOK = 244, G_PAST = 245, G_SMART = 246, G_TIMES = 247, G_SCORES = 248, MORE_ROW = 250, SNOOZE_ROW = 251, BEST_ROW = 252, WARN_ROW = 253, TELL_ROW = 254, TAGS_ROW = 255, REPEATS_ROW = 256, CORRECT_ROW = 257, FIRSTS_ROW = 258, HIDE_ALL_ROW = 259, PLAYER_BUTTONS_ROW = 260, OK_OPENS_ROW = 261, STREAM_LINE_ROW = 262, TROUBLE_ROW = 263, PLAYER_STAYS_ROW = 264, SPEED_ROW = 266, REWIND_INTO_ROW = 265, SMALL_PIC_ROW = 268, TUNE_CARD_ROW = 269, PAST_BUTTONS_ROW = 270, RESERVE_ROW = 271, TITLE_ROW = 272, BADGE_LOOK_ROW = 273, G_PLAYER = 249,
            HEAD_STREAM = 90, HEAD_SOUND = 91, HEAD_START = 92, HEAD_PARENTAL = 93, HEAD_PROFILES = 94, MAIN_ROWS = 94;
    // The sections in a column at the left (each with its symbol); the page at the right: on the first list, the
    // focused section's details and its settings, in a section its rows (the launcher settings' layout).
    private static final float X = 440, R = 1180, TOP = 170, ROW_H = 66, STEP = 74;
    /** The live window and the words under it, at the right of a section. */
    private static final float WIN_X = 1224, WIN_Y = 56, WIN_W = 600, WIN_H = 338;
    private static final float RAIL_X = 96, RAIL_R = 396, RAIL_TOP = 170, RAIL_H = 58, RAIL_STEP = 66;
    private static final int DESIGN_SECTION = 3, REMINDERS_SECTION = 4, RECORDINGS_SECTION = 5, PARENTAL_SECTION = 6;
    private static final int INK = 0xFF1C1C1E, WHITE = 0xFFF5F5F7;
    private static final String[] FORMATS = {LiveOptions.AUTO, LiveOptions.TS, LiveOptions.HLS};
    /** Each section's settings (the remote's buttons have their own list). */
    private static final int KEYS_SECTION = 7;
    /** Design without Custom's own rows (the design isn't Custom). */
    private static final int[] THEME_PLAIN = {STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, THEME_ROW, CODE_ROW, SAVE_DESIGN_ROW, MY_DESIGNS_ROW,
            COMMUNITY_ROW, COMMUNITY_ON_ROW, OPACITY_ROW,
            TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, SHORT_ROW, RESET_ROW};

    /** A section's rows (Custom's parts only while Custom is the design). */
    /** An M3U or MAG playlist in use: no subscription to show (set as the settings open). */
    private static boolean noSubscription;
    private static int[] withoutSubscription;

    private static int[] rowsOf(int s) {
        int[] rows = SECTION_ROWS[s];
        if (noSubscription && rows.length > 0 && rows[0] == SUBSCRIPTION_ROW) {
            if (withoutSubscription == null) withoutSubscription = java.util.Arrays.copyOfRange(rows, 1, rows.length);
            return withoutSubscription;
        }
        if (LiveTheme.style() == LiveTheme.CUSTOM) return rows;
        for (int id : rows) if (id == CUSTOM_BG_ROW) return THEME_PLAIN;
        return rows;
    }

    /** Whether the focus color picked shows: the design's focus is Glassio's (Glassio, or Custom with Glassio's focus). */
    private static boolean ownColor() {
        return LiveTheme.style() == LiveTheme.ZERO || LiveTheme.style() == LiveTheme.CUSTOM && LiveTheme.customPart(LiveTheme.FOCUS) == LiveTheme.ZERO;
    }

    /** The part of Custom row `id` picks (LiveTheme.COLORS…), -1: not one of them. */
    private static int partOf(int id) {
        switch (id) {
            case CUSTOM_BG_ROW: return LiveTheme.COLORS;
            case CUSTOM_FOCUS_ROW: return LiveTheme.FOCUS;
            case CUSTOM_ROUND_ROW: return LiveTheme.CORNERS;
            case CUSTOM_LAYOUT_ROW: return LiveTheme.GUIDE;
            case CUSTOM_INFO_ROW: return LiveTheme.INFO;
            case CUSTOM_FONT_ROW: return LiveTheme.LETTERS;
            default: return -1;
        }
    }

    private static final int[][] SECTION_ROWS = {
            {HEAD_STREAM, CHECK_ROW, FORMAT_ROW, BUFFER_ROW, RESERVE_ROW, REWIND_ANY_ROW, PLAYER_BUTTONS_ROW, OK_OPENS_ROW, STREAM_LINE_ROW, TITLE_ROW, TROUBLE_ROW, PLAYER_STAYS_ROW, REWIND_INTO_ROW, SPEED_ROW, SMALL_PIC_ROW, TUNE_CARD_ROW, PAST_BUTTONS_ROW, CATCHUP_BAR_ROW, CATCHUP_NEXT_ROW, FRAME_RATE_ROW, TUNNELING_ROW, MULTI_CHIP_ROW, MULTI_OK_ROW, MULTI_FREEZE_ROW, MERGE_ROW, HD_TWINS_ROW, AVOID_BAD_ROW, SEPARATE_ROW, HEALTH_ROW,
                    HEAD_SOUND, PASSTHROUGH_ROW, AUDIO_LANG_ROW, CC_ON_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW,
                    HEAD_START, BOOT_ROW, WAKE_ROW, PREVIEW_ROW, RESET_ROW},
            {SUGGEST_ROW, CHANNEL_SORT_ROW, CATEGORY_SORT_ROW, CHANNEL_MARK_ROW, RES_BADGE_ROW, STREAM_BADGES_ROW, BADGE_LOOK_ROW, LOGO_SOURCE_ROW, COUNTRY_ROW, VOICE_ROW, VOICE_COMMANDS_ROW, HIDE_NO_GUIDE_ROW, HISTORY_ROW, CLEAR_HISTORY_ROW, HIDDEN_ROW, HIDE_ALL_ROW, ORDER_ROW,
                    RESET_ROW},
            {GUIDE_PAGE_ROW, GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_GREY_ROW, GUIDE_STATUS_ROW, TAGS_ROW, REPEATS_ROW, CORRECT_ROW, FIRSTS_ROW, GUIDE_HOURS_ROW, PAST_DAYS_ROW, KEEP_PAST_ROW, CATCHUP_TABLE_ROW, MATCH_NAMES_ROW, HAND_GUIDES_ROW, GUIDE_PANEL_ROW, GUIDE_SEARCH_ROW, GUIDE_START_ROW, FULL_GUIDE_ROW, DAYS_AHEAD_ROW, GUIDE_SOURCE_ROW, GUIDE_SHIFT_ROW, GUIDE_NOW_ROW,
                    PREVIEW_CHANNEL_ROW, SMART_ROW, SMART_FOLLOW_ROW, SMART_NEW_ROW, SMART_ADD_ROW, RESET_ROW},
            {STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, THEME_ROW, CUSTOM_ROUND_ROW,
                    CUSTOM_INFO_ROW, CUSTOM_FONT_ROW, CODE_ROW, SAVE_DESIGN_ROW, MY_DESIGNS_ROW, COMMUNITY_ROW, COMMUNITY_ON_ROW, OPACITY_ROW, TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, SHORT_ROW, RESET_ROW},
            {REMIND_LEAD_ROW, REMIND_AUTO_ROW, SNOOZE_ROW, BEST_ROW, REMIND_WATCHING_ROW, SCHEDULE_ROW, SERIES_ROW, FOLLOW_ROW, MATCH_ROW, MATCH_STYLE_ROW, UP_NEXT_ROW, SCORES_ROW, MATCH_CENTRE_ROW, SPOILER_GUARD_ROW, MOMENTS_TIMING_ROW, GOALS_ROW, CLOSE_GAMES_ROW, MATCH_NEWS_ROW, RED_CARD_ROW, ALERTS_HOME_ROW, ALERTS_QUIET_ROW,
                    RESET_ROW},
            {RECORD_EARLY_ROW, RECORD_LATE_ROW, RECORD_OFF_ROW, LIMIT_ROW, ATTENTION_ROW, MISSED_ROW, RECORD_LIST_ROW, SERIES_RECORD_ROW, RECORDINGS_ROW, CLASHES_ROW, RECORD_DRIVE_ROW, BREAKS_ROW, BREAKS_AUTO_ROW, KEEP_DAYS_ROW, KEEP_SHOW_ROW, RESET_ROW},
            {HEAD_PARENTAL, PIN_ROW, LOCKED_ROW, LOCK_ADULT_ROW, AGE_ROW, UNRATED_ROW, HEAD_PROFILES, PROFILES_ROW, ASK_PROFILE_ROW, KIDS_LIMIT_ROW, KIDS_BEDTIME_ROW, KIDS_AGE_ROW, RESET_ROW},
            {},
            {SUBSCRIPTION_ROW, EXPORT_ROW, IMPORT_ROW, PLAYLISTS_ROW, ADD_PLAYLIST_ROW, WARN_ROW, TELL_ROW, SIGN_OUT_ROW}};

    // MARK: - Short settings: what's changed most, the rest behind More settings

    /** Each section's short list (groups among them); null: all its rows, as they are. */
    private static final int[][] SHORT = {
            {CHECK_ROW, REWIND_ANY_ROW, BUFFER_ROW, RESERVE_ROW, AUDIO_LANG_ROW, G_PLAYER, G_CAPTIONS, G_CATCHUP, G_MULTI, G_OPEN},
            {SUGGEST_ROW, CHANNEL_SORT_ROW, CHANNEL_MARK_ROW, COUNTRY_ROW, RES_BADGE_ROW, HIDDEN_ROW, HIDE_ALL_ROW, ORDER_ROW},
            {GUIDE_PAGE_ROW, G_LOOK, DAYS_AHEAD_ROW, GUIDE_SOURCE_ROW, GUIDE_NOW_ROW, G_PAST, PREVIEW_CHANNEL_ROW, G_SMART},
            {STYLE_ROW, G_TIMES, THEME_ROW, TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, MY_DESIGNS_ROW, COMMUNITY_ROW, SHORT_ROW},
            {REMIND_LEAD_ROW, REMIND_AUTO_ROW, SCHEDULE_ROW, FOLLOW_ROW, MATCH_ROW, G_SCORES, ALERTS_HOME_ROW, SERIES_ROW},
            {RECORD_EARLY_ROW, RECORD_LATE_ROW, RECORD_LIST_ROW, RECORDINGS_ROW, LIMIT_ROW, RECORD_OFF_ROW, MISSED_ROW, KEEP_DAYS_ROW},
            null, null, null};

    private static int[] members(int group) {
        switch (group) {
            case G_CAPTIONS: return new int[] {CC_ON_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW};
            case G_MULTI: return new int[] {MULTI_CHIP_ROW, MULTI_OK_ROW, MULTI_FREEZE_ROW};
            case G_PLAYER: return new int[] {PLAYER_BUTTONS_ROW, OK_OPENS_ROW, STREAM_LINE_ROW, TITLE_ROW, TROUBLE_ROW, PLAYER_STAYS_ROW, REWIND_INTO_ROW, SPEED_ROW, SMALL_PIC_ROW, TUNE_CARD_ROW, PAST_BUTTONS_ROW};
            case G_CATCHUP: return new int[] {CATCHUP_BAR_ROW, CATCHUP_NEXT_ROW};
            case G_OPEN: return new int[] {BOOT_ROW, WAKE_ROW};
            case G_LOOK: return new int[] {GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_GREY_ROW, GUIDE_STATUS_ROW, TAGS_ROW};
            case G_PAST: return new int[] {PAST_DAYS_ROW, KEEP_PAST_ROW, CATCHUP_TABLE_ROW};
            case G_SMART: return new int[] {SMART_ROW, SMART_FOLLOW_ROW, SMART_NEW_ROW, SMART_ADD_ROW};
            case G_TIMES: return new int[] {MORNING_ROW, NIGHT_ROW, LATE_ROW};
            case G_SCORES: return new int[] {SCORES_ROW, MATCH_CENTRE_ROW, SPOILER_GUARD_ROW, MOMENTS_TIMING_ROW, GOALS_ROW, CLOSE_GAMES_ROW, MATCH_NEWS_ROW, RED_CARD_ROW};
            default: return null;
        }
    }

    private static boolean group(int id) {
        return id >= G_CAPTIONS && id <= MORE_ROW;
    }

    private static boolean in(int[] a, int id) {
        for (int x : a) if (x == id) return true;
        return false;
    }

    /** The rows a section shows: its short list, then what's been changed, then More settings. Pure. */
    static int[] shortRows(int[] all, int[] first, java.util.Set<Integer> changed) {
        List<Integer> o = new ArrayList<>();
        for (int id : first) if (group(id) || in(all, id)) o.add(id);
        boolean more = false;
        for (int id : all) {
            if (head(id) || o.contains(id) || inGroups(first, id)) continue;
            if (changed.contains(id)) o.add(id);
            else if (id != RESET_ROW) more = true;
        }
        if (more) o.add(MORE_ROW);
        else if (in(all, RESET_ROW)) o.add(RESET_ROW);
        return ints(o);
    }

    /** More settings: every row not in the short list itself or one of its groups (what's changed too). Pure. */
    static int[] moreRows(int[] all, int[] first) {
        List<Integer> o = new ArrayList<>();
        for (int id : all) if (!head(id) && !in(first, id) && !inGroups(first, id)) o.add(id);
        return ints(o);
    }

    private static boolean inGroups(int[] first, int id) {
        for (int g : first) {
            int[] m = members(g);
            if (m != null && in(m, id)) return true;
        }
        return false;
    }

    private static int[] ints(List<Integer> l) {
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    /** The group open in the section (its rows), MORE_ROW, or 0: the section's own list. */
    private int group;
    /** The rows on screen (shown), read as they open: a row changed stays where it is. */
    private int[] shownRows;
    private int shownFor = -1;

    private boolean isShort() {
        return LiveOptions.shortSettings(context()) && section < SHORT.length && SHORT[section] != null;
    }

    private int[] shown() {
        int[] all = rowsOf(section);
        if (!isShort()) return all;
        int key = section * 1000 + group + (LiveTheme.style() == LiveTheme.CUSTOM ? 500_000 : 0);
        if (shownRows == null || shownFor != key) {
            shownFor = key;
            shownRows = group == MORE_ROW ? moreRows(all, SHORT[section]) : group != 0 ? members(group) : shortRows(all, SHORT[section], changed());
        }
        return shownRows;
    }

    /** The settings not as they first are. */
    private final java.util.Set<Integer> changed = new java.util.HashSet<>();
    private android.util.SparseArray<String> firstValues;
    /** Reading the first values: this in place of the app's own (nothing saved in it). */
    private Context fresh;

    private java.util.Set<Integer> changed() {
        if (firstValues == null) {
            firstValues = new android.util.SparseArray<>();
            fresh = new Fresh(view.getContext());
            try {
                for (int[] rows : SECTION_ROWS) for (int id : rows) {
                    if (head(id) || !option(id)) continue;
                    try {
                        firstValues.put(id, computeRowValue(id));
                    } catch (RuntimeException ignored) {
                    }
                }
            } finally {
                fresh = null;
            }
        }
        changed.clear();
        for (int i = 0; i < firstValues.size(); i++) {
            int id = firstValues.keyAt(i);
            try {
                if (!firstValues.valueAt(i).equals(computeRowValue(id))) changed.add(id);
            } catch (RuntimeException ignored) {
            }
        }
        return changed;
    }

    /** Settings with a first value to compare (not lists, pages, nor the design's, which are kept elsewhere). */
    private static boolean option(int id) {
        switch (id) {
            case STYLE_ROW: case MORNING_ROW: case NIGHT_ROW: case LATE_ROW: case THEME_ROW: case TEXT_SCALE_ROW: case HIGH_CONTRAST_ROW: case OPACITY_ROW:
            case MY_DESIGNS_ROW: case COMMUNITY_ROW: case CODE_ROW: case SAVE_DESIGN_ROW: case CHECK_ROW: case HEALTH_ROW: case SEPARATE_ROW:
            case HIDDEN_ROW: case ORDER_ROW: case CLEAR_HISTORY_ROW: case GUIDE_PAGE_ROW: case GUIDE_SOURCE_ROW: case GUIDE_NOW_ROW: case HAND_GUIDES_ROW:
            case SMART_ADD_ROW: case SCHEDULE_ROW: case SERIES_ROW: case FOLLOW_ROW: case RECORD_LIST_ROW: case SERIES_RECORD_ROW: case RECORDINGS_ROW:
            case CC_ON_ROW: case RECORD_DRIVE_ROW: case RESET_ROW: case SUBSCRIPTION_ROW: case EXPORT_ROW: case IMPORT_ROW: case PLAYLISTS_ROW:
            case ADD_PLAYLIST_ROW: case SIGN_OUT_ROW: case PROFILES_ROW: case PIN_ROW: case LOCKED_ROW:
                return false;
            default:
                return partOf(id) < 0;
        }
    }

    /** The app as on its first day: its settings' files and flags empty. */
    private static final class Fresh extends android.content.ContextWrapper {
        Fresh(Context c) {
            super(c.getApplicationContext());
        }

        @Override public Context getApplicationContext() {
            return this;
        }

        @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
            return super.getSharedPreferences(name.startsWith("live-") ? "first-day" : name, mode);
        }

        @Override public java.io.File getFilesDir() {
            java.io.File dir = new java.io.File(getCacheDir(), "first-day");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            return dir;
        }
    }

    /** Changed, or a group with something changed in it. */
    private boolean dotted(int id) {
        int[] m = members(id);
        if (m == null) return changed.contains(id);
        for (int x : m) if (changed.contains(x)) return true;
        return false;
    }

    private String groupLabel(int id) {
        switch (id) {
            case G_CAPTIONS: return Ui.tr("Legendas", "Captions");
            case G_MULTI: return Ui.tr("Multivisão", "Multiview");
            case G_PLAYER: return Ui.tr("Player", "Player");
            case G_CATCHUP: return Ui.tr("Reprises", "Catch-up");
            case G_OPEN: return Ui.tr("Abrir a TV ao vivo sozinha", "Open Live TV by itself");
            case G_LOOK: return Ui.tr("Aparência do guia", "Guide look");
            case G_PAST: return Ui.tr("Programas passados", "Past shows");
            case G_SMART: return Ui.tr("Canais inteligentes", "Smart channels");
            case G_TIMES: return Ui.tr("Design por hora do dia", "Design by time of day");
            case G_SCORES: return Ui.tr("Placar e jogos", "Scores and matches");
            default: return Ui.tr("Mais ajustes", "More settings");
        }
    }

    /** What's in a group, for the panel beside it. */
    private String groupNames(int id) {
        int[] rows = id == MORE_ROW ? moreRows(rowsOf(section), SHORT[section]) : members(id);
        StringBuilder s = new StringBuilder();
        for (int r : rows) if (r != RESET_ROW) s.append(s.length() > 0 ? ", " : "").append(rowLabel(r));
        return s + ".";
    }

    private static boolean head(int id) {
        return id >= HEAD_STREAM && id <= HEAD_PROFILES;
    }

    /** The section open (ROWS). */
    private int section;

    private final LiveView view;
    private final Live live;
    private int screen = MAIN, focus, top;
    /** On the first screen: where the focus is (LiveSettingsHome). */
    private int homeFocus = LiveSettingsHome.FIRST_SECTION;
    /** In a section: the focus on the list of sections (Back from the rows), ▲ ▼ going through them. */
    private boolean onRail;
    private final android.graphics.Path window = new android.graphics.Path();
    private final RectF windowBox = new RectF();
    private Paint panelTitle;
    private TextPaint panelText;
    private android.text.StaticLayout panelLayout;
    private String panelShown;
    private final LiveSettingsHome home = new LiveSettingsHome();
    private final LiveSettingsPages pages;
    private final LiveSettingsGallery gallery;
    /** The gallery was opened from Look's rows (Back goes there), not the first screen. */
    private boolean galleryFromRows;
    /** In the favorites' order: the focused one is picked up (↑ ↓ move it). */
    private boolean carrying;
    private final Spring row = new Spring(0.22f, 0.86f, 0), scroll = new Spring(0.3f, 1f, 0);

    private float k;
    private android.text.TextPaint styleHint;
    private android.text.StaticLayout styleHintLayout;
    private String styleHintText;
    private android.text.TextPaint plainHint;
    private android.text.StaticLayout plainHintLayout;
    private String plainHintText;
    private Paint heading, label, labelOn, value, valueOn, hint, fill, glow, railLabel, detailTitle, previewLabel, previewValue;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    {
        stroke.setStyle(Paint.Style.STROKE);
    }
    private TextPaint detailText;
    /** The background's opacity in percent (Settings background), read when the settings open. */
    private int opacity = 50;
    private final TextPaint fit = new TextPaint();
    private final RectF r = new RectF(), focusRect = new RectF();

    LiveSettings(LiveView view, Live live) {
        this.view = view;
        this.live = live;
        pages = new LiveSettingsPages(live, view, home, dir -> {
            Context c = context();
            shiftGuide(c, LiveOptions.step(LiveOptions.GUIDE_SHIFTS, LiveOptions.guideShiftMinutes(c), dir));
        });
        gallery = new LiveSettingsGallery(view, home, new LiveSettingsGallery.Host() {
            @Override public void use(int style) {
                Context c = context();
                LiveTheme.setStyle(c, style);
                restyled(c);
                view.invalidate();
            }

            @Override public void timeRow(int row) {
                choose(context(), row == 0 ? MORNING_ROW : row == 1 ? NIGHT_ROW : LATE_ROW);
            }

            @Override public void moreOptions() {
                section = DESIGN_SECTION;
                show(ROWS, 1);
            }
        });
    }

    void size(float scale) {
        k = scale;
        home.size(scale);
        pages.size(scale);
        gallery.size(scale);
        frame();
        panelTitle = Ui.text(Ui.displaySemibold, 36 * k, LiveTheme.pg(WHITE));
        panelText = new TextPaint(Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xF2FFFFFF)));
        panelLayout = null;
        styleHint = null;       // the style's lettering may have changed
        styleHintLayout = null;
        plainHint = null;
        plainHintLayout = null;
        heading = Ui.text(Ui.displaySemibold, 44 * k, LiveTheme.pg(WHITE));
        label = Ui.text(Ui.medium, 28 * k, LiveTheme.pg(0xF2FFFFFF));
        labelOn = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(WHITE));
        value = Ui.text(Ui.medium, 26 * k, LiveTheme.pg(0xBFFFFFFF));
        value.setTextAlign(Paint.Align.RIGHT);
        valueOn = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xEBFFFFFF));
        valueOn.setTextAlign(Paint.Align.RIGHT);
        hint = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(0xB3FFFFFF));
        fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setColor(WHITE);
        glow.setShadowLayer(26 * k, 0, 10 * k, 0x80000000);
        railLabel = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(WHITE));
        detailTitle = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(WHITE));
        detailText = new TextPaint(Ui.text(Ui.regular, 29 * k, LiveTheme.pg(0xCCFFFFFF)));
        previewLabel = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xE6FFFFFF));
        previewValue = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF));
        previewValue.setTextAlign(Paint.Align.RIGHT);
    }

    /** Opening: where it was left last time (its section, and inside one the row), else the first list's first row. */
    /** Opened right on a section (from Glassio's Settings): Back from it closes the settings. */
    private boolean direct;

    /** Straight to section [s] (Glassio's Settings › Live TV). */
    void openAt(int s) {
        direct = true;
        openSection(Math.max(0, Math.min(SECTION_ROWS.length - 1, s)), 0);
    }

    void open() {
        direct = false;
        screen = MAIN;
        focus = top = 0;
        carrying = false;
        onSearch = false;
        row.snap(0);
        scroll.snap(0);
        opacity = LiveOptions.panelOpacity(context());
        noSubscription = !Xtream.kind(context()).equals(Xtream.XTREAM);
        int sec = context().getSharedPreferences("live-ui", Context.MODE_PRIVATE).getInt("settingsPage", 0);
        homeFocus = LiveSettingsHome.FIRST_SECTION + Math.max(0, Math.min(SECTION_ROWS.length - 1, sec));
        pages.countGuide();
        new Thread(() -> {       // the week's stops, for the Connection card
            weekStops = new LiveCheck(live, view).weekStops();
            view.postInvalidate();
        }, "settings-health").start();
        announce();
    }

    private volatile int weekStops = -1;

    /** The gap in the background for the live window, where this screen has it. */
    private void frame() {
        float[] box = screen == GALLERY ? LiveSettingsGallery.BOX : new float[] {WIN_X, WIN_Y, WIN_W, WIN_H};
        windowBox.set(box[0] * k, box[1] * k, (box[0] + box[2]) * k, (box[1] + box[3]) * k);
        window.reset();
        window.addRoundRect(windowBox, 20 * k, 20 * k, android.graphics.Path.Direction.CW);
    }

    /** On a whole-screen page (no column beside it): messages go in the middle of the screen. */
    boolean wide() {
        return screen == MAIN || screen == CHECK || screen == GUIDE_PAGE;
    }

    /** Closing: where it is, for next time. */
    void closed() {
        pages.closeCheck();
        live.setWindow(null);
        int sec = screen == MAIN ? Math.max(0, homeFocus - LiveSettingsHome.FIRST_SECTION) : marked();
        context().getSharedPreferences("live-ui", Context.MODE_PRIVATE).edit().putInt("settingsPage", sec).apply();
    }

    boolean step(float dt) {
        return row.step(dt) | scroll.step(dt);
    }

    private Context context() {
        return fresh != null ? fresh : view.getContext();
    }

    // MARK: - The lists

    private int count() {
        switch (screen) {
            case HIDDEN:
            case LOCKED: return view.providerCategories().size();
            case BUTTONS: return LiveOverlay.BAR.length;
            case ORDER: return favorites().size();
            case SCHEDULE: return scheduled.size();
            case SERIES: return series.size();
            case FOLLOWING: return following.size();
            case SEPARATE: return separate.size();
            case ROWS: return shown().length;
            case KEYS: return LiveKeys.SLOTS.length;
            default: return SECTION_ROWS.length;
        }
    }

    /** Reminders and recordings set for later (read when their list opens). */
    private List<LiveSchedule.Item> scheduled = new ArrayList<>();
    /** The schedule and series lists open on the recordings (else the reminders). */
    private boolean listRecordings;

    /** What's set for later: the recordings, or everything else (reminders and their switches). */
    private static List<LiveSchedule.Item> scheduled(Context c, boolean recordings) {
        List<LiveSchedule.Item> out = new ArrayList<>();
        for (LiveSchedule.Item it : LiveSchedule.all(c)) if (it.kind.equals(LiveSchedule.RECORD) == recordings) out.add(it);
        return out;
    }

    /** The series rules: the recording ones, or the reminder ones. */
    private static List<LiveSeries.Rule> series(Context c, boolean recordings) {
        List<LiveSeries.Rule> out = new ArrayList<>();
        for (LiveSeries.Rule r : LiveSeries.all(c)) if (r.kind.equals(LiveSchedule.RECORD) == recordings) out.add(r);
        return out;
    }
    /** The series (read when their list opens). */
    private List<LiveSeries.Rule> series = new ArrayList<>();
    private List<String> following = new ArrayList<>();
    /** The channels kept apart from their similar ones, {group, name} (read when their list opens). */
    private List<String[]> separate = new ArrayList<>();

    private List<Xtream.Channel> favorites() {
        Xtream.Lineup l = view.lineup();
        return l == null || l.categories.isEmpty() ? new ArrayList<>() : l.categories.get(0).channels;
    }

    private String title() {
        switch (screen) {
            case HIDDEN: return Ui.tr("Categorias ocultas", "Hidden categories");
            case BUTTONS: return Ui.tr("Botões do player", "Player buttons");
            case ORDER: return Ui.tr("Ordem dos favoritos", "Favorites order");
            case LOCKED: return Ui.tr("Categorias bloqueadas", "Locked categories");
            case SCHEDULE: return listRecordings ? Ui.tr("Gravações marcadas", "Scheduled recordings") : Ui.tr("Lembretes marcados", "Reminders set");
            case SERIES: return listRecordings ? Ui.tr("Gravações de séries", "Series recordings") : Ui.tr("Lembretes de séries", "Series reminders");
            case FOLLOWING: return Ui.tr("Seguindo", "Following");
            case SEPARATE: return Ui.tr("Mantidos separados", "Kept separate");
            case ROWS: return isShort() && group != 0 ? sectionName(section) + "  ›  " + groupLabel(group) : sectionName(section);
            case KEYS: return sectionName(KEYS_SECTION);
            default: return Ui.tr("Ajustes da TV ao vivo", "Live TV settings");
        }
    }

    private String label(int i) {
        if (screen == HIDDEN || screen == LOCKED) return view.providerCategories().get(i).name;
        if (screen == SCHEDULE) {
            LiveSchedule.Item it = scheduled.get(i);
            return it.title.isEmpty() ? view.nameWithCountry(it.ch) : it.title;
        }
        if (screen == BUTTONS) return LiveOverlay.barName(LiveOptions.playerOrder(context())[i]);
        if (screen == SEPARATE) return separate.get(i)[1];
        if (screen == SERIES) return series.get(i).title;
        if (screen == FOLLOWING) return following.get(i);
        if (screen == ORDER) {
            Xtream.Channel ch = favorites().get(i);
            return view.numberAndName(ch, "   ");
        }
        if (screen == MAIN) return sectionName(i);
        if (screen == KEYS) return LiveKeys.slotName(LiveKeys.SLOTS[i]);
        return rowLabel(shown()[i]);
    }

    private static String sectionName(int s) {
        switch (s) {
            case 0: return Ui.tr("Assistindo", "Watching");
            case 1: return Ui.tr("Canais", "Channels");
            case 2: return Ui.tr("Guia", "Guide");
            case DESIGN_SECTION: return Ui.tr("Aparência", "Look");
            case REMINDERS_SECTION: return Ui.tr("Alertas", "Alerts");
            case RECORDINGS_SECTION: return Ui.tr("Gravações", "Recordings");
            case PARENTAL_SECTION: return Ui.tr("Família", "Family");
            case KEYS_SECTION: return Ui.tr("Controle remoto", "Remote");
            default: return Ui.tr("Conta", "Account");
        }
    }

    /** The setting row `i` (a section's ROWS id). */
    private String rowLabel(int i) {
        if (group(i)) return groupLabel(i);
        switch (i) {
            case PLAYER_BUTTONS_ROW: return Ui.tr("Botões do player", "Player buttons");
            case OK_OPENS_ROW: return Ui.tr("OK abre em", "OK opens on");
            case STREAM_LINE_ROW: return Ui.tr("Detalhes do sinal na barra", "Stream details on the bar");
            case TROUBLE_ROW: return Ui.tr("Ajuda quando um canal fica parando", "Help when a channel keeps stopping");
            case REWIND_INTO_ROW: return Ui.tr("Voltar até a reprise", "Rewind into catch-up");
            case SMALL_PIC_ROW: return Ui.tr("Imagem menor ao lado dos cartões", "Smaller picture beside cards");
            case TUNE_CARD_ROW: return Ui.tr("Cartão do canal ao sintonizar", "Channel card after tuning");
            case PAST_BUTTONS_ROW: return Ui.tr("Os mesmos botões nas reprises", "Same buttons on past shows");
            case SPEED_ROW: return Ui.tr("Alcançar o ao vivo mais rápido", "Catch up faster");
            case RESERVE_ROW: return Ui.tr("Reserva ao vivo", "Live reserve");
            case TITLE_ROW: return Ui.tr("Títulos longos", "Long titles");
            case PLAYER_STAYS_ROW: return Ui.tr("O player fica na tela", "Player stays up");
            case HIDE_ALL_ROW: return Ui.tr("Ocultar em todo lugar", "Hide everywhere");
            case TAGS_ROW: return Ui.tr("Etiquetas do guia", "Guide tags");
            case REPEATS_ROW: return Ui.tr("Descobrir as reprises", "Work out repeats");
            case CORRECT_ROW: return Ui.tr("Corrigir etiquetas erradas", "Correct wrong tags");
            case FIRSTS_ROW: return Ui.tr("Estreias e finais", "Premieres and finales");
            case SNOOZE_ROW: return Ui.tr("Adiar um lembrete", "Reminder snooze");
            case BEST_ROW: return Ui.tr("O melhor canal para os jogos", "Best channel for matches");
            case WARN_ROW: return Ui.tr("Avisar antes de mudar de lista", "Warn before switching");
            case TELL_ROW: return Ui.tr("Avisar das outras listas", "Tell me about other playlists");
            case SHORT_ROW: return Ui.tr("Ajustes curtos", "Short settings");
            case SUGGEST_ROW: return Ui.tr("Sugerir favoritos", "Suggest favorites");
            case FORMAT_ROW: return Ui.tr("Formato do vídeo", "Stream format");
            case BUFFER_ROW: return Ui.tr("Buffer", "Buffer");
            case FRAME_RATE_ROW: return Ui.tr("Taxa de quadros automática", "Auto frame rate");
            case REWIND_ANY_ROW: return Ui.tr("Voltar em qualquer canal", "Rewind any channel");
            case PASSTHROUGH_ROW: return Ui.tr("Áudio direto (passthrough)", "Audio passthrough");
            case AUDIO_LANG_ROW: return Ui.tr("Idioma do áudio", "Audio language");
            case TUNNELING_ROW: return Ui.tr("Reprodução em túnel", "Tunneled playback");
            case MERGE_ROW: return Ui.tr("Juntar canais parecidos", "Merge similar channels");
            case GUIDE_HOURS_ROW: return Ui.tr("Atualizar o guia a cada", "Update the guide every");
            case PAST_DAYS_ROW: return Ui.tr("Dias passados no guia", "Past days to keep in the guide");
            case GUIDE_START_ROW: return Ui.tr("Atualizar o guia ao abrir", "Update the guide on start");
            case FULL_GUIDE_ROW: return Ui.tr("Guia completo (XMLTV)", "Full guide (XMLTV)");
            case MATCH_CENTRE_ROW: return Ui.tr("Central da partida", "Match Centre");
            case SMART_ROW: return Ui.tr("Canais inteligentes", "Smart channels");
            case SMART_FOLLOW_ROW: return Ui.tr("Ao vivo dos times que você segue", "Live from teams you follow");
            case SMART_NEW_ROW: return Ui.tr("Episódios novos hoje", "New episodes tonight");
            case SMART_ADD_ROW: return Ui.tr("Adicionar um canal inteligente", "Add a Smart channel");
            case KEEP_PAST_ROW: return Ui.tr("Guardar programas passados", "Keep past shows through updates");
            case CATCHUP_TABLE_ROW: return Ui.tr("Mais passado nos canais com reprise", "Older shows on catch-up channels");
            case MATCH_NAMES_ROW: return Ui.tr("Achar o guia pelo nome", "Find guides by channel name");
            case HD_TWINS_ROW: return Ui.tr("Versão HD dos canais SD", "HD versions of SD channels");
            case AVOID_BAD_ROW: return Ui.tr("Evitar fontes com problemas", "Avoid sources that keep failing");
            case CLASHES_ROW: return Ui.tr("Avisar sobre conflitos de gravação", "Warn about recording clashes");
            case RECORD_DRIVE_ROW: return Ui.tr("Gravar no drive USB", "Record to a USB drive");
            case DAYS_AHEAD_ROW: return Ui.tr("Dias à frente no guia", "Days ahead in the guide");
            case GUIDE_SHIFT_ROW: return Ui.tr("Ajustar o horário do guia", "Guide time offset");
            case GUIDE_FOCUS_ROW: return Ui.tr("Foco do guia", "Guide focus");
            case GUIDE_LOGOS_ROW: return Ui.tr("Logos do guia", "Guide logos");
            case GUIDE_GREY_ROW: return Ui.tr("Espaços cinza no guia", "Grey placeholders");
            case GUIDE_STATUS_ROW: return Ui.tr("Linha de estado do guia", "Guide status line");
            case GUIDE_SIZE_ROW: return Ui.tr("Tamanho do guia", "Guide size");
            case GUIDE_ALIGN_ROW: return Ui.tr("Logos e nomes no guia", "Logos and names in the guide");
            case PLAYER_LOGO_ROW: return Ui.tr("Logo no player", "Logo in the player");
            case CATCHUP_BAR_ROW: return Ui.tr("Barra do player nas reprises", "Catch-up player bar");
            case CATCHUP_NEXT_ROW: return Ui.tr("A seguir nas reprises", "Up next on catch-up");
            case ATTENTION_ROW: return Ui.tr("Fileira Precisam de atenção", "Needs attention row");
            case MISSED_ROW: return Ui.tr("Gravações perdidas", "Missed recordings");
            case LIMIT_ROW: return Ui.tr("Sem canal livre na conta", "When there's no stream to spare");
            case RECORD_OFF_ROW: return Ui.tr("TV desligada durante uma gravação", "TV turned off while recording");
            case LOGO_SOURCE_ROW: return Ui.tr("Logos dos canais", "Channel logos");
            case CHANNEL_MARK_ROW: return Ui.tr("Ao lado do nome do canal", "Beside the channel's name");
            case GUIDE_SOURCE_ROW: return Ui.tr("Fontes do guia", "Guide sources");
            case GUIDE_NOW_ROW: return Ui.tr("Atualizar o guia completo agora", "Update the full guide now");
            case BOOT_ROW: return Ui.tr("Abrir quando a TV liga", "Open when the TV starts");
            case WAKE_ROW: return Ui.tr("Abrir quando a TV acorda", "Open when the TV wakes up");
            case HOME_ROW: return Ui.tr("Abrir em", "Open on");
            case PREVIEW_ROW: return Ui.tr("Prévias no Início", "Previews on the home screen");
            case CHANNEL_SORT_ROW: return Ui.tr("Ordenar canais", "Sort channels");
            case CATEGORY_SORT_ROW: return Ui.tr("Ordenar categorias", "Sort categories");
            case COUNTRY_ROW: return Ui.tr("Etiquetas de país", "Country tags");
            case VOICE_ROW: return Ui.tr("Canais por voz e na busca da TV", "Channels by voice and TV search");
            case VOICE_COMMANDS_ROW: return Ui.tr("Comandos de voz", "Voice commands");
            case RES_BADGE_ROW: return Ui.tr("Selos de resolução", "Resolution badges");
            case STREAM_BADGES_ROW: return Ui.tr("Selos do sinal em figuras", "Stream badges as pictures");
            case BADGE_LOOK_ROW: return Ui.tr("Selos na cor da aparência", "Badges in the look's colour");
            case HAND_GUIDES_ROW: return Ui.tr("Guias escolhidos à mão", "Guides chosen by hand");
            case GUIDE_SEARCH_ROW: return Ui.tr("Busca do guia", "Guide search");
            case GUIDE_PANEL_ROW: return Ui.tr("Painel do guia", "Guide panel");
            case SCHEDULE_ROW: return Ui.tr("Lembretes marcados", "Reminders set");
            case RECORD_LIST_ROW: return Ui.tr("Gravações marcadas", "Scheduled recordings");
            case RECORDINGS_ROW: return Ui.tr("Programas gravados", "Recorded shows");
            case REMIND_LEAD_ROW: return Ui.tr("Lembrar antes", "Remind me before");
            case RECORD_EARLY_ROW: return Ui.tr("Começar a gravar", "Start recordings");
            case RECORD_LATE_ROW: return Ui.tr("Continuar gravando", "Keep recording");
            case KEEP_DAYS_ROW: return Ui.tr("Apagar gravações antigas", "Delete old recordings");
            case KEEP_SHOW_ROW: return Ui.tr("Guardar por programa", "Keep per show");
            case HIDE_NO_GUIDE_ROW: return Ui.tr("Ocultar canais sem guia", "Hide channels with no guide");
            case LOCK_ADULT_ROW: return Ui.tr("Bloquear categorias adultas", "Lock adult categories");
            case SERIES_ROW: return Ui.tr("Lembretes de séries", "Series reminders");
            case SERIES_RECORD_ROW: return Ui.tr("Gravações de séries", "Series recordings");
            case FOLLOW_ROW: return Ui.tr("Seguindo", "Following");
            case MATCH_ROW: return Ui.tr("Alertas de jogos", "Match alerts");
            case MATCH_STYLE_ROW: return Ui.tr("Alerta de jogo mostra", "A match alert shows");
            case REMIND_WATCHING_ROW: return Ui.tr("Lembrar no canal que estou vendo", "Remind me on the channel I'm watching");
            case SCORES_ROW: return Ui.tr("Placar ao vivo", "Live scores");
            case SPOILER_GUARD_ROW: return Ui.tr("Esconder placar nas reprises", "Hide scores on catch-up");
            case MOMENTS_TIMING_ROW: return Ui.tr("Momentos: quando", "Moments timing");
            case UP_NEXT_ROW: return Ui.tr("Cartão A seguir", "Up next card");
            case BREAKS_ROW: return Ui.tr("Achar os intervalos comerciais", "Find ad breaks");
            case BREAKS_AUTO_ROW: return Ui.tr("Pular os intervalos sozinho", "Skip ad breaks by themselves");
            case PREVIEW_CHANNEL_ROW: return Ui.tr("Prévia do canal no guia", "Channel preview in the guide");
            case MULTI_OK_ROW: return Ui.tr("OK na Multivisão", "OK in Multiview");
            case MULTI_FREEZE_ROW: return Ui.tr("Reconectar imagens paradas", "Reconnect frozen pictures");
            case MULTI_CHIP_ROW: return Ui.tr("Multivisão no chip de vídeo", "Multiview on the video chip");
            case CLOSE_GAMES_ROW: return Ui.tr("Jogos apertados", "Close games");
            case ALERTS_HOME_ROW: return Ui.tr("Avisos na tela inicial", "Alerts on the home screen");
            case ALERTS_QUIET_ROW: return Ui.tr("Silêncio em jogos gravando", "Quiet for matches being recorded");
            case GOALS_ROW: return Ui.tr("Avisos de gol", "Goal alerts");
            case MATCH_NEWS_ROW: return Ui.tr("Intervalo e fim de jogo", "Half-time and full-time");
            case RED_CARD_ROW: return Ui.tr("Cartões vermelhos", "Red cards");
            case THEME_ROW: return Ui.tr("Cor do foco", "Focus color");
            case STYLE_ROW: return Ui.tr("Design", "Design");
            case NIGHT_ROW: return Ui.tr("Design à noite", "Design at night");
            case MORNING_ROW: return Ui.tr("Design de manhã", "Design in the morning");
            case LATE_ROW: return Ui.tr("Design de madrugada", "Design late at night");
            case CODE_ROW: return Ui.tr("Código do design", "Design code");
            case SAVE_DESIGN_ROW: return Ui.tr("Guardar este design", "Save this design");
            case MY_DESIGNS_ROW: return Ui.tr("Meus designs", "My designs");
            case COMMUNITY_ROW: return Ui.tr("Designs da comunidade", "Community designs");
            case COMMUNITY_ON_ROW: return Ui.tr("Mostrar os designs da comunidade", "Show community designs");
            case RESET_ROW: return Ui.tr("Voltar ao padrão desta seção", "Reset this section");
            case CHECK_ROW: return Ui.tr("Verificar a conexão", "Connection check");
            case GUIDE_PAGE_ROW: return Ui.tr("Saúde do guia", "Guide health");
            case HEAD_STREAM: return Ui.tr("Sinal", "Stream");
            case HEAD_SOUND: return Ui.tr("Som e legendas", "Sound and subtitles");
            case HEAD_START: return Ui.tr("Abertura", "Start-up");
            case HEAD_PARENTAL: return Ui.tr("Controle dos pais", "Parental controls");
            case HEAD_PROFILES: return Ui.tr("Perfis", "Profiles");
            case CUSTOM_BG_ROW:
            case CUSTOM_FOCUS_ROW:
            case CUSTOM_ROUND_ROW:
            case CUSTOM_LAYOUT_ROW:
            case CUSTOM_INFO_ROW:
            case CUSTOM_FONT_ROW: return LiveTheme.partName(partOf(i));
            case OPACITY_ROW: return Ui.tr("Fundo dos ajustes", "Settings background");
            case TEXT_SCALE_ROW: return Ui.tr("Tamanho do texto", "Text size");
            case HIGH_CONTRAST_ROW: return Ui.tr("Alto contraste", "High contrast");
            case CC_ON_ROW: return Ui.tr("Legendas", "Captions");
            case CC_SIZE_ROW: return Ui.tr("Tamanho", "Size");
            case CC_STYLE_ROW: return Ui.tr("Fundo", "Background");
            case CC_COLOR_ROW: return Ui.tr("Cor do texto", "Text color");
            case PLAYLISTS_ROW: return Ui.tr("Listas", "Playlists");
            case PROFILES_ROW: return Ui.tr("Perfis", "Profiles");
            case SUBSCRIPTION_ROW: return Ui.tr("Assinatura", "Subscription");
            case HEALTH_ROW: return Ui.tr("Saúde dos canais", "Stream health");
            case ASK_PROFILE_ROW: return Ui.tr("Perguntar quem está assistindo", "Ask who's watching");
            case ADD_PLAYLIST_ROW: return Ui.tr("Adicionar uma lista", "Add a playlist");
            case HISTORY_ROW: return Ui.tr("Canais no Histórico", "Channels in History");
            case CLEAR_HISTORY_ROW: return Ui.tr("Limpar o Histórico", "Clear History");
            case EXPORT_ROW: return Ui.tr("Fazer backup de tudo", "Back up everything");
            case IMPORT_ROW: return Ui.tr("Restaurar o backup", "Restore the backup");
            case REMIND_AUTO_ROW: return Ui.tr("Quando o programa começa", "When the show starts");
            case SEPARATE_ROW: return Ui.tr("Mantidos separados", "Kept separate");
            case HIDDEN_ROW: return Ui.tr("Categorias ocultas", "Hidden categories");
            case ORDER_ROW: return Ui.tr("Ordem dos favoritos", "Favorites order");
            case PIN_ROW: return Ui.tr("PIN dos pais", "Parental PIN");
            case LOCKED_ROW: return Ui.tr("Categorias bloqueadas", "Locked categories");
            case AGE_ROW: return Ui.tr("Bloquear programas para maiores de", "Lock shows rated");
            case UNRATED_ROW: return Ui.tr("Programas sem classificação pedem o PIN", "Shows with no rating need the PIN");
            case KIDS_LIMIT_ROW: return Ui.tr("Tempo por dia nos perfis Kids", "Kids profiles' time a day");
            case KIDS_BEDTIME_ROW: return Ui.tr("Hora de dormir nos perfis Kids", "Kids profiles' bedtime");
            case KIDS_AGE_ROW: return Ui.tr("Classificação nos perfis Kids", "Kids profiles' age rating");
            default: return Ui.tr("Sair da conta", "Sign out");
        }
    }

    private String value(int i) {
        Context c = context();
        if (screen == SCHEDULE) {
            LiveSchedule.Item it = scheduled.get(i);
            java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("EEE d", Ui.locale());
            return (LiveSchedule.reminder(it) ? Ui.tr("Lembrete", "Reminder") : Ui.tr("Gravação", "Recording"))
                    + "  ·  " + day.format(new java.util.Date(it.start)) + ", " + Ui.time(it.start) + "  ·  " + view.nameWithCountry(it.ch);
        }
        if (screen == BUTTONS) return carrying && i == focus ? "▲ ▼" : (LiveOptions.playerButtons(c) & 1 << LiveOptions.playerOrder(c)[i]) != 0 ? Ui.tr("Na barra", "On the bar") : Ui.tr("Em Mais", "Under More");
        if (screen == SEPARATE) return Ui.tr("Separado", "Separate");
        if (screen == FOLLOWING) return Ui.tr("Lembretes", "Reminders");
        if (screen == SERIES) {
            LiveSeries.Rule r = series.get(i);
            return (r.kind.equals(LiveSchedule.REMIND) ? Ui.tr("Lembrete", "Reminder") : Ui.tr("Gravação", "Recording"))
                    + "  ·  " + (r.newOnly ? Ui.tr("Episódios novos", "New episodes") : Ui.tr("Todos os episódios", "Every episode"))
                    + "  ·  " + view.nameWithCountry(r.ch);
        }
        if (screen == HIDDEN) {
            return LiveOptions.hidden(c).contains(view.providerCategories().get(i).id) ? Ui.tr("Oculta", "Hidden") : Ui.tr("Visível", "Shown");
        }
        if (screen == LOCKED) {
            return LiveOptions.locked(c).contains(view.providerCategories().get(i).id) ? Ui.tr("Bloqueada", "Locked") : "—";
        }
        if (screen == ORDER) return carrying && i == focus ? "▲ ▼" : String.valueOf(i + 1);
        if (screen == MAIN) return "›";
        if (screen == KEYS) return LiveKeys.actionName(LiveKeys.action(c, LiveKeys.SLOTS[i]));
        return rowValue(shown()[i]);
    }

    // Some values read files (the schedule, what's followed): drawn every frame, they're kept a second, and dropped on
    // any key (a change shows at once).
    private final android.util.SparseArray<String> valueCache = new android.util.SparseArray<>();
    private long valueCacheAt;

    private String rowValue(int id) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - valueCacheAt > 1000) {
            valueCache.clear();
            valueCacheAt = now;
        }
        String v = valueCache.get(id);
        if (v == null) {
            v = computeRowValue(id);
            valueCache.put(id, v);
        }
        return v;
    }

    private String computeRowValue(int i) {
        Context c = context();
        if (group(i)) {
            int n = i == MORE_ROW ? 0 : members(i).length;
            if (i == MORE_ROW) for (int id : moreRows(rowsOf(section), SHORT[section])) if (id != RESET_ROW) n++;
            return i == G_CAPTIONS ? rowValue(CC_ON_ROW) + "  ›" : n + "  ›";
        }
        switch (i) {
            case PLAYER_BUTTONS_ROW: return Integer.bitCount(LiveOptions.playerButtons(c)) + Ui.tr(" escolhidos", " chosen") + "  ›";
            case OK_OPENS_ROW: return LiveOptions.okOnBar(c) ? Ui.tr("Barra", "Bar") : Ui.tr("Botões", "Buttons");
            case STREAM_LINE_ROW: {
                int how = LiveOptions.streamDetails(c);
                return how == LiveOptions.DETAILS_OFF ? Ui.tr("Desligado", "Off") : how == LiveOptions.DETAILS_WORDS ? Ui.tr("Sob o título", "Under the title") : Ui.tr("Selos na linha", "Badges on the line");
            }
            case TITLE_ROW: return LiveOptions.titleLines(c) ? Ui.tr("Duas linhas", "Two lines") : Ui.tr("Rolando", "Scroll");
            case TROUBLE_ROW: return onOff(LiveOptions.troubleHelp(c));
            case REWIND_INTO_ROW: return onOff(LiveOptions.rewindInto(c));
            case SMALL_PIC_ROW: return onOff(LiveOptions.smallPicture(c));
            case TUNE_CARD_ROW: return onOff(LiveOptions.tuneCard(c));
            case PAST_BUTTONS_ROW: return onOff(LiveOptions.pastButtons(c));
            case SPEED_ROW: {
                int how = LiveOptions.catchUpSpeed(c);
                return how == LiveOptions.SPEED_OFF ? Ui.tr("Desligado", "Off") : how == LiveOptions.SPEED_ALWAYS ? Ui.tr("Sempre", "Always") : Ui.tr("Só o botão", "Button only");
            }
            case RESERVE_ROW: return LiveOptions.liveReserve(c) == 0 ? Ui.tr("Desligada", "Off") : LiveOptions.liveReserve(c) + " s";
            case PLAYER_STAYS_ROW: return LiveOptions.playerStays(c) + " s";
            case HIDE_ALL_ROW: return onOff(LiveOptions.hideEverywhere(c));
            case TAGS_ROW: return tagsName(LiveOptions.guideTags(c));
            case REPEATS_ROW: return onOff(LiveOptions.workOutRepeats(c));
            case CORRECT_ROW: return onOff(LiveOptions.correctTags(c));
            case FIRSTS_ROW: return onOff(LiveOptions.premieres(c));
            case SNOOZE_ROW: return snoozeName(LiveOptions.snooze(c));
            case BEST_ROW: return onOff(LiveOptions.bestChannel(c));
            case WARN_ROW: return onOff(LiveOptions.warnSwitch(c));
            case TELL_ROW: return onOff(LiveOptions.tellOthers(c));
            case SHORT_ROW: return onOff(LiveOptions.shortSettings(c));
            case SUGGEST_ROW: return onOff(LiveOptions.suggestFavorites(c));
            case FORMAT_ROW: {
                String f = LiveOptions.format(c);
                return f.equals(LiveOptions.TS) ? "MPEG-TS" : f.equals(LiveOptions.HLS) ? "HLS" : Ui.tr("Automático", "Automatic");
            }
            case BUFFER_ROW: {
                int b = LiveOptions.buffer(c);
                return b == LiveOptions.LARGE ? Ui.tr("Grande", "Large") : b == LiveOptions.EXTRA ? Ui.tr("Extra grande", "Extra large")
                        : Ui.tr("Normal", "Normal");
            }
            case FRAME_RATE_ROW: return onOff(LiveOptions.frameRate(c));
            case REWIND_ANY_ROW: return onOff(LiveOptions.rewindAny(c));
            case PASSTHROUGH_ROW: return onOff(LiveOptions.passthrough(c));
            case AUDIO_LANG_ROW: {
                String l = LiveOptions.audioLanguage(c);
                if (l.isEmpty()) return Ui.tr("Automático", "Automatic");
                String name = new java.util.Locale(l).getDisplayLanguage(Ui.locale());
                return name.isEmpty() ? l : Character.toUpperCase(name.charAt(0)) + name.substring(1);
            }
            case TUNNELING_ROW: return onOff(LiveOptions.tunneling(c));
            case MERGE_ROW: return onOff(LiveOptions.merge(c));
            case COUNTRY_ROW: return onOff(LiveOptions.countryTags(c));
            case VOICE_ROW: return onOff(LiveOptions.voiceChannels(c));
            case VOICE_COMMANDS_ROW: return onOff(LiveOptions.voiceCommands(c));
            case RES_BADGE_ROW: return onOff(LiveOptions.resolutionBadges(c));
            case STREAM_BADGES_ROW: return onOff(LiveOptions.streamBadgePictures(c));
            case BADGE_LOOK_ROW: return onOff(LiveOptions.badgesInLook(c));
            case GUIDE_PANEL_ROW: return LiveOptions.guidePanel(c) ? Ui.tr("Painel", "Panel") : Ui.tr("Lista", "List");
            case GUIDE_SEARCH_ROW: return LiveOptions.guideSearchFull(c) ? Ui.tr("Tela cheia", "Full screen") : Ui.tr("Caixa simples", "Simple box");
            case UNRATED_ROW: return onOff(LiveOptions.unratedNeedsPin(c));
            case REMIND_LEAD_ROW: {
                int m = LiveOptions.remindLead(c);
                return m == 0 ? Ui.tr("Na hora", "As it starts") : m + " min";
            }
            case RECORD_EARLY_ROW: return numberName(RECORD_EARLY_ROW, LiveOptions.recordEarly(c));
            case RECORD_LATE_ROW: return numberName(RECORD_LATE_ROW, LiveOptions.recordLate(c));
            case KEEP_DAYS_ROW: return numberName(KEEP_DAYS_ROW, LiveOptions.keepDays(c));
            case KEEP_SHOW_ROW: return numberName(KEEP_SHOW_ROW, LiveOptions.keepPerShow(c));
            case HIDE_NO_GUIDE_ROW: return onOff(LiveOptions.hideNoGuide(c));
            case LOCK_ADULT_ROW: return String.valueOf(adultCategories().size());
            case REMIND_AUTO_ROW:
                return LiveOptions.remindAuto(c) ? Ui.tr("Mudar de canal sozinho", "Switch automatically") : Ui.tr("Perguntar", "Ask");
            case GUIDE_HOURS_ROW: return LiveOptions.guideHours(c) + " h";
            case PAST_DAYS_ROW: {
                int d = LiveOptions.pastDays(c);
                return d == 0 ? Ui.tr("Nenhum", "None") : d + " " + (d == 1 ? Ui.tr("dia", "day") : Ui.tr("dias", "days"));
            }
            case GUIDE_START_ROW: return onOff(LiveOptions.guideOnStart(c));
            case FULL_GUIDE_ROW: return onOff(LiveOptions.fullGuide(c));
            case MATCH_CENTRE_ROW: return onOff(LiveOptions.matchCentre(c));
            case SMART_ROW: return onOff(LiveOptions.smartChannels(c));
            case SMART_FOLLOW_ROW: return onOff(LiveOptions.smartFollowing(c));
            case SMART_NEW_ROW: return onOff(LiveOptions.smartNew(c));
            case SMART_ADD_ROW: return "";
            case KEEP_PAST_ROW: return onOff(LiveOptions.keepPast(c));
            case CATCHUP_TABLE_ROW: return onOff(LiveOptions.catchupTable(c));
            case MATCH_NAMES_ROW: return onOff(LiveOptions.matchNames(c));
            case HD_TWINS_ROW: return onOff(LiveOptions.hdTwins(c));
            case AVOID_BAD_ROW: return onOff(LiveOptions.avoidBadSources(c));
            case CLASHES_ROW: return onOff(LiveOptions.recordClashes(c));
            case RECORD_DRIVE_ROW: return !LiveRecordings.hasDrive(c) ? Ui.tr("Nenhum drive", "No drive") : onOff(LiveOptions.recordToDrive(c));
            case DAYS_AHEAD_ROW: {
                int d = LiveOptions.daysAhead(c);
                return d + " " + (d == 1 ? Ui.tr("dia", "day") : Ui.tr("dias", "days"));
            }
            case GUIDE_SHIFT_ROW: return LiveOptions.shiftName(LiveOptions.guideShiftMinutes(c));
            case GUIDE_FOCUS_ROW: return LiveOptions.guideSoft(c) ? Ui.tr("Suave", "Soft") : Ui.tr("Cheio", "Filled");
            case GUIDE_LOGOS_ROW: return LiveOptions.guideBigLogos(c) ? Ui.tr("Grandes", "Large") : Ui.tr("Pequenos", "Small");
            case GUIDE_GREY_ROW: return onOff(LiveOptions.guideGrey(c));
            case GUIDE_STATUS_ROW: return onOff(LiveOptions.guideStatus(c));
            case GUIDE_SIZE_ROW: return LiveOptions.guideCompact(c) ? Ui.tr("Compacto", "Compact") : Ui.tr("Confortável", "Comfortable");
            case GUIDE_ALIGN_ROW: return LiveOptions.guideLogosLeft(c) ? Ui.tr("À esquerda", "Left") : Ui.tr("No centro", "Centered");
            case PLAYER_LOGO_ROW: return LiveOptions.playerLogoSteady(c) ? Ui.tr("No centro, fixo", "Centered, steady")
                    : Ui.tr("Junto ao texto", "With the text");
            case CATCHUP_BAR_ROW: return LiveOptions.catchupBar(c) ? Ui.tr("Nova", "New") : Ui.tr("Clássica", "Classic");
            case CATCHUP_NEXT_ROW: return catchupNextName(LiveOptions.catchupNext(c));
            case ATTENTION_ROW: return onOff(LiveOptions.attention(c));
            case MISSED_ROW: return missedName(LiveOptions.missedShows(c));
            case LIMIT_ROW: return limitName(LiveOptions.streamLimit(c));
            case RECORD_OFF_ROW: return recordOffName(LiveOptions.recordOff(c));
            case LOGO_SOURCE_ROW: return logoSourceName(LiveOptions.logoSource(c));
            case CHANNEL_MARK_ROW: return channelMarkName(LiveOptions.channelMark(c));
            case GUIDE_SOURCE_ROW:
                return guideSourcesValue(c);
            case GUIDE_NOW_ROW: {
                if (!LiveOptions.fullGuide(c)) return "—";
                if (XmltvStore.running()) {
                    String p = XmltvStore.progress();
                    return Ui.tr("Atualizando…", "Updating…") + (p.isEmpty() ? "" : " " + p);
                }
                String p = XmltvStore.progress();
                if (!p.isEmpty()) return p;      // the last try failed: why
                long at = XmltvStore.updatedAt(c);
                return at == 0 ? Ui.tr("Ainda não", "Not yet") : Ui.tr("Atualizado ", "Updated ") + Ui.time(at);
            }
            case BOOT_ROW: return onOff(LiveOptions.startOnBoot(c));
            case WAKE_ROW: return onOff(LiveOptions.startOnWake(c));
            case HOME_ROW: return LiveOptions.homeOnStart(c) ? Ui.tr("Início", "Home") : Ui.tr("Último canal", "Last channel");
            case MATCH_ROW: return LiveOptions.followAll(c) ? Ui.tr("Todas as exibições", "All airings") : Ui.tr("Só ao vivo", "Live events only");
            case MATCH_STYLE_ROW: return LiveOptions.matchCard(c) ? Ui.tr("Um aviso", "A card") : Ui.tr("Todos os canais", "Every channel");
            case REMIND_WATCHING_ROW: return onOff(LiveOptions.remindWatching(c));
            case SCORES_ROW: return onOff(LiveOptions.scores(c));
            case SPOILER_GUARD_ROW: return onOff(LiveOptions.spoilerGuard(c));
            case MOMENTS_TIMING_ROW: {
                int sec = LiveOptions.momentsShift(c);
                return sec == 0 ? Ui.tr("Exato", "Exact") : sec < 60 ? "+" + sec + " s" : "+" + sec / 60 + " min";
            }
            case UP_NEXT_ROW: return onOff(LiveOptions.upNextCard(c));
            case BREAKS_ROW: return onOff(LiveOptions.adBreaks(c));
            case BREAKS_AUTO_ROW: return LiveOptions.adBreaks(c) ? onOff(LiveOptions.adBreaksAuto(c)) : "—";
            case PREVIEW_CHANNEL_ROW: return onOff(LiveOptions.channelPreview(c));
            case MULTI_OK_ROW: return LiveOptions.multiOkFull(c) ? Ui.tr("Tela cheia", "Full screen") : Ui.tr("Escolher o canal", "Pick a channel");
            case MULTI_FREEZE_ROW: return onOff(LiveOptions.multiFreeze(c));
            case MULTI_CHIP_ROW: return onOff(LiveOptions.multiviewHardware(c));
            case CLOSE_GAMES_ROW: return LiveOptions.scores(c) ? onOff(LiveOptions.closeGames(c)) : "—";
            case ALERTS_HOME_ROW: return LiveOptions.scores(c) ? onOff(LiveOptions.alertsOnHome(c)) : "—";
            case ALERTS_QUIET_ROW: return onOff(LiveOptions.alertsQuietRecording(c));
            case GOALS_ROW: return LiveOptions.scores(c) ? onOff(LiveOptions.goalAlerts(c)) : "—";
            case MATCH_NEWS_ROW: return LiveOptions.scores(c) ? onOff(LiveOptions.matchNews(c)) : "—";
            case RED_CARD_ROW: return LiveOptions.scores(c) ? onOff(LiveOptions.redCardAlerts(c)) : "—";
            case PREVIEW_ROW: return onOff(LiveOptions.homePreviews(c));
            case CHANNEL_SORT_ROW: {
                int s = LiveOptions.channelSort(c);
                return s == LiveOptions.BY_NUMBER ? Ui.tr("Por número", "By number") : s == LiveOptions.BY_NAME
                        ? Ui.tr("Por nome (A–Z)", "By name (A–Z)") : Ui.tr("Ordem do provedor", "Provider's order");
            }
            case CATEGORY_SORT_ROW:
                return LiveOptions.categorySort(c) == LiveOptions.BY_NAME ? Ui.tr("Por nome (A–Z)", "By name (A–Z)")
                        : Ui.tr("Ordem do provedor", "Provider's order");
            case SCHEDULE_ROW:
            case RECORD_LIST_ROW: {
                int n = scheduled(c, i == RECORD_LIST_ROW).size();
                return n == 0 ? Ui.tr("Nenhum", "None") : String.valueOf(n);
            }
            case RECORDINGS_ROW: {
                int n = LiveRecordings.all(c).size();
                if (n == 0) return Ui.tr("Nenhum", "None");
                long bytes = LiveRecordings.bytes(c);
                return n + "  ·  " + (bytes >= 1L << 30 ? String.format(Ui.locale(), "%.1f GB", bytes / (double) (1L << 30))
                        : (bytes >> 20) + " MB");
            }
            case THEME_ROW: return ownColor() ? LiveTheme.name(LiveTheme.current()) : Ui.tr("Do design", "From the design");
            case CUSTOM_BG_ROW:
            case CUSTOM_FOCUS_ROW:
            case CUSTOM_ROUND_ROW:
            case CUSTOM_LAYOUT_ROW:
            case CUSTOM_INFO_ROW:
            case CUSTOM_FONT_ROW: return LiveTheme.styleName(LiveTheme.customPart(partOf(i)));
            case STYLE_ROW: return LiveTheme.styleName(LiveTheme.style());
            case NIGHT_ROW: return LiveTheme.nightStyle() < 0 ? Ui.tr("O mesmo", "The same") : LiveTheme.styleName(LiveTheme.nightStyle());
            case MORNING_ROW: return LiveTheme.morningStyle() < 0 ? Ui.tr("O mesmo", "The same") : LiveTheme.styleName(LiveTheme.morningStyle());
            case LATE_ROW: return LiveTheme.lateStyle() < 0 ? Ui.tr("Como à noite", "Like the night") : LiveTheme.styleName(LiveTheme.lateStyle());
            case CODE_ROW: return LiveTheme.style() == LiveTheme.CUSTOM ? LiveTheme.code() : Ui.tr("Digitar um", "Type one in");
            case SAVE_DESIGN_ROW: return "";
            case MY_DESIGNS_ROW: {
                int n = LiveDesigns.mine(c).size();
                return n == 0 ? Ui.tr("Nenhum", "None") : String.valueOf(n);
            }
            case COMMUNITY_ROW: return LiveOptions.communityDesigns(c) ? "›" : "—";
            case COMMUNITY_ON_ROW: return onOff(LiveOptions.communityDesigns(c));
            case RESET_ROW:
            case HEAD_STREAM:
            case HEAD_SOUND:
            case HEAD_START:
            case HEAD_PARENTAL:
            case HEAD_PROFILES: return "";
            case CHECK_ROW:
            case GUIDE_PAGE_ROW: return "›";
            case CC_ON_ROW: return onOff(LiveOptions.subtitles(c));
            case CC_SIZE_ROW: {
                int s = LiveOptions.ccSize(c);
                return s == 0 ? Ui.tr("Pequeno", "Small") : s == 1 ? Ui.tr("Médio", "Medium") : s == 2 ? Ui.tr("Grande", "Large")
                        : Ui.tr("Muito grande", "Extra large");
            }
            case CC_STYLE_ROW: {
                int s = LiveOptions.ccStyle(c);
                return s == LiveOptions.CC_BAND ? Ui.tr("Faixa escura", "Dark band") : s == LiveOptions.CC_BOX ? Ui.tr("Caixa preta", "Black box")
                        : Ui.tr("Contorno", "Outline");
            }
            case CC_COLOR_ROW: {
                int s = LiveOptions.ccColor(c);
                return s == 0 ? Ui.tr("Branco", "White") : s == 1 ? Ui.tr("Amarelo", "Yellow") : Ui.tr("Ciano", "Cyan");
            }
            case OPACITY_ROW: {
                int pct = LiveOptions.panelOpacity(c);
                return pct >= 100 ? Ui.tr("Sólido", "Solid") : pct + "%";
            }
            case TEXT_SCALE_ROW: return numberName(TEXT_SCALE_ROW, LiveOptions.textChoice(c));
            case HIGH_CONTRAST_ROW: return onOff(LiveOptions.highContrast(c));
            case HEALTH_ROW: {
                int n = LiveHealth.week(c).size();
                return n == 0 ? Ui.tr("Tudo bem esta semana", "All good this week")
                        : n + (n == 1 ? Ui.tr(" canal com problemas", " channel with trouble") : Ui.tr(" canais com problemas", " channels with trouble"));
            }
            case SUBSCRIPTION_ROW: {
                Xtream.Account a = Xtream.savedAccount(c);
                if (a == null) return "—";
                if (a.expires <= 0) return Ui.tr("Sem data de fim", "No end date");
                String when = new java.text.SimpleDateFormat("d MMM yyyy", Ui.locale()).format(new java.util.Date(a.expires));
                return (a.expires < System.currentTimeMillis() ? Ui.tr("Acabou em ", "Ended ") : Ui.tr("Acaba em ", "Ends ")) + when;
            }
            case PROFILES_ROW: {
                int n = LiveProfiles.all(c).size();
                return LiveProfiles.active(c).name + (n > 1 ? "  ·  " + n : "");
            }
            case ASK_PROFILE_ROW: return onOff(LiveOptions.askProfile(c));
            case PLAYLISTS_ROW: {
                int n = LivePlaylists.all(c).size();
                return n <= 1 ? Xtream.user(c) : n + Ui.tr(" listas", " playlists");
            }
            case ADD_PLAYLIST_ROW: return "";
            case HISTORY_ROW: return String.valueOf(LiveOptions.historyMax(c));
            case HAND_GUIDES_ROW: {
                int n = LiveChannelEdits.guided(c).size();
                return n == 0 ? Ui.tr("Nenhum", "None") : n + Ui.tr(" canais", " channels");
            }
            case CLEAR_HISTORY_ROW: {
                int n = Xtream.recent(c).size();
                return n == 0 ? Ui.tr("Vazio", "Empty") : n + Ui.tr(" canais", " channels");
            }
            case EXPORT_ROW:
            case IMPORT_ROW: return LiveBackup.available() ? Ui.tr("Downloads", "Downloads") : "—";
            case SERIES_ROW:
            case SERIES_RECORD_ROW: {
                int n = series(c, i == SERIES_RECORD_ROW).size();
                return n == 0 ? Ui.tr("Nenhuma", "None") : String.valueOf(n);
            }
            case AGE_ROW: {
                int age = LiveOptions.ageLock(c);
                return age <= 0 ? Ui.tr("Desligado", "Off") : age + "+";
            }
            case KIDS_LIMIT_ROW: return numberName(KIDS_LIMIT_ROW, LiveFamily.limit(c));
            case KIDS_BEDTIME_ROW: return numberName(KIDS_BEDTIME_ROW, LiveFamily.bedtime(c));
            case KIDS_AGE_ROW: return numberName(KIDS_AGE_ROW, LiveFamily.kidsAge(c));
            case FOLLOW_ROW: {
                List<String> f = LiveFollow.all(c);
                return f.isEmpty() ? Ui.tr("Nada", "Nothing") : f.size() == 1 ? f.get(0) : f.get(0) + " +" + (f.size() - 1);
            }
            case SEPARATE_ROW: {
                if (!LiveOptions.merge(c)) return "—";
                int n = LiveOptions.separate(c).size();
                return n == 0 ? Ui.tr("Nenhum", "None") : String.valueOf(n);
            }
            case HIDDEN_ROW: return countOf(LiveOptions.hidden(c));
            case ORDER_ROW: return favorites().size() + Ui.tr(" canais", " channels");
            case PIN_ROW: return LiveOptions.hasPin(c) ? Ui.tr("Ligado", "On") : Ui.tr("Desligado", "Off");
            case LOCKED_ROW: return LiveOptions.hasPin(c) ? countOf(LiveOptions.locked(c)) : "—";
            default: return "";
        }
    }

    /** How many of the provider's categories are in `ids` (a category it dropped no longer counts). */
    private String countOf(Set<String> ids) {
        int n = 0;
        for (Xtream.Category cat : view.providerCategories()) if (ids.contains(cat.id)) n++;
        return n == 0 ? Ui.tr("Nenhuma", "None") : String.valueOf(n);
    }

    /** What the focused row does, under the list. */
    private String hint() {
        String t = hintRaw();
        if (screen != ROWS || !pickable(id())) return t;
        t = t.replaceAll("\\s*\\([^)]*←[^)]*\\)", "").replaceAll("^←[^;.]*[;.]\\s*", "").trim();
        if (!t.isEmpty() && !t.endsWith(".")) t += ".";
        // What's left of "← → to change it; the sample…" starts mid-sentence: a capital, as a sentence of its own.
        if (!t.isEmpty()) t = t.substring(0, 1).toUpperCase(Ui.locale()) + t.substring(1);
        return (t.isEmpty() ? "" : t + " ") + Ui.tr("OK mostra as opções.", "OK shows the choices.");
    }

    /** Design `d`'s lettering in `r`: a big "Aa" and a line of a guide, on the background in use. */
    private static void drawLettering(Context c, android.graphics.Canvas cv, android.graphics.RectF r, int d, android.graphics.Paint p) {
        p.setShader(null);
        p.setColor(LiveTheme.bg);
        cv.drawRect(r, p);
        String family = LiveTheme.family(d);
        p.setColor(LiveTheme.pg(0xFFF5F5F7));
        p.setTypeface(Ui.sample(c, family, 600 + LiveTheme.bolder(d)));
        p.setTextSize(r.height() * 0.34f);
        cv.drawText("Aa", r.left + r.width() * 0.08f, r.top + r.height() * 0.5f, p);
        p.setColor(LiveTheme.pg(0xB3FFFFFF));
        p.setTypeface(Ui.sample(c, family, 400 + LiveTheme.bolder(d)));
        p.setTextSize(r.height() * 0.13f);
        cv.drawText(Ui.time(System.currentTimeMillis()) + "  " + Ui.tr("Notícias", "News"), r.left + r.width() * 0.08f,
                r.top + r.height() * 0.78f, p);
        p.setTypeface(null);
    }

    /** Whether OK on row `id` opens a picker (choose / words). */
    /** The categories whose name says they're for adults. */
    private List<Xtream.Category> adultCategories() {
        List<Xtream.Category> out = new java.util.ArrayList<>();
        for (Xtream.Category cg : view.providerCategories()) if (LiveOptions.looksAdult(cg.name)) out.add(cg);
        return out;
    }

    private void lockAdult() {
        final android.content.Context c = context();
        Runnable lock = () -> {
            List<Xtream.Category> found = adultCategories();
            for (Xtream.Category cg : found) LiveOptions.setLocked(c, cg.id, true);
            view.flash(found.size() + Ui.tr(" categorias bloqueadas", " categories locked"));
            announce();
        };
        if (LiveOptions.hasPin(c)) lock.run();
        else view.askNewPin(lock);
    }

    // MARK: - Designs to keep and share (LiveDesigns)

    private void myDesigns() {
        final Context c = context();
        final List<LiveDesigns.Design> list = LiveDesigns.mine(c);
        if (list.isEmpty()) {
            view.flash(Ui.tr("Nenhum ainda: guarde um com Guardar este design", "None yet: keep one with Save this design"));
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name + "  ·  " + list.get(i).code;
        LiveSheet.menu(c).setTitle(Ui.tr("Meus designs", "My designs")).setItems(names, (d, i) -> designMenu(i, list.get(i))).asList().show();
    }

    private void designMenu(final int i, final LiveDesigns.Design d) {
        final Context c = context();
        LiveSheet.menu(c).setTitle(d.name).setItems(new String[] {Ui.tr("Usar", "Use"), Ui.tr("Compartilhar", "Share"), Ui.tr("Renomear", "Rename"),
                Ui.tr("Apagar", "Delete")}, (dlg, which) -> {
            if (which == 0) useDesign(d.code, d.name);
            else if (which == 1) shareDesign(d.name, d.code);
            else if (which == 2) LiveNamePad.ask(c, Ui.tr("Renomear", "Rename"), d.name, name -> {
                LiveDesigns.rename(c, i, name);
                view.invalidate();
            });
            else {
                LiveDesigns.remove(c, i);
                view.flash(Ui.tr("Apagado: ", "Deleted: ") + d.name);
                view.invalidate();
            }
        }).show();
    }

    private void useDesign(String code, String name) {
        Context c = context();
        if (!LiveTheme.useCode(c, code)) return;
        LiveTheme.applyFonts(c);
        view.restyle();
        view.flash(name + Ui.tr(" está aplicado", " is on"));
        view.invalidate();
    }

    /** A design's QR code: its page on this TV's phone page when Phone remote is on, else its name and code as text. */
    private void shareDesign(String name, String code) {
        Context c = context();
        android.content.SharedPreferences glass = c.getApplicationContext().getSharedPreferences("glass", Context.MODE_PRIVATE);
        String ip = glass.getBoolean("phoneRemote", false) ? com.glasslauncher.tv.net.Net.INSTANCE.localIp() : null;
        String text;
        try {
            text = ip != null ? "http://" + ip + ":9090/design?d=" + code + "&n=" + java.net.URLEncoder.encode(name, "UTF-8")
                    : "Glassio Yahsun design \"" + name + "\": " + code;
        } catch (java.io.UnsupportedEncodingException e) {
            text = code;
        }
        android.widget.ImageView qr = new android.widget.ImageView(c);
        qr.setImageBitmap(com.glasslauncher.tv.net.Net.INSTANCE.qr(text, 480));
        int pad = Math.round(24 * c.getResources().getDisplayMetrics().density);
        qr.setPadding(pad, pad, pad, pad);
        LiveTheme.dialog(c).setTitle(name + "  ·  " + code.substring(0, 4) + " " + code.substring(4))
                .setMessage(ip != null ? Ui.tr("Leia com o celular: abre a página do design.", "Scan it with your phone: it opens the design's page.")
                        : Ui.tr("Leia com o celular, ou digite o código na outra TV.", "Scan it with your phone, or type the code on the other TV."))
                .setView(qr).setPositiveButton("OK", null).show();
    }

    private void communityDesigns() {
        final Context c = context();
        if (!LiveOptions.communityDesigns(c)) {
            view.flash(Ui.tr("Ligue Mostrar os designs da comunidade primeiro", "Turn on Show community designs first"));
            return;
        }
        view.flash(Ui.tr("Lendo os designs da comunidade…", "Reading the community designs…"));
        new Thread(() -> {
            final List<LiveDesigns.Design> list = LiveDesigns.community(c);
            view.post(() -> {
                if (list.isEmpty()) {
                    view.flash(Ui.tr("Não deu para ler os designs da comunidade agora", "Couldn't read the community designs just now"));
                    return;
                }
                String[] names = new String[list.size()];
                for (int i = 0; i < names.length; i++) {
                    LiveDesigns.Design d = list.get(i);
                    names[i] = d.name + (d.author.isEmpty() ? "" : "  ·  " + d.author);
                }
                LiveSheet.menu(c).setTitle(Ui.tr("Designs da comunidade", "Community designs")).setItems(names, (dlg, i) -> {
                    final LiveDesigns.Design d = list.get(i);
                    LiveSheet.menu(c).setTitle(d.name).setItems(new String[] {Ui.tr("Usar", "Use"), Ui.tr("Guardar em Meus designs", "Keep in My designs"),
                            Ui.tr("Compartilhar", "Share")}, (dlg2, which) -> {
                        if (which == 0) useDesign(d.code, d.name);
                        else if (which == 1) view.flash(LiveDesigns.keep(c, d.name, d.code) ? Ui.tr("Guardado em Meus designs", "Kept in My designs")
                                : Ui.tr("Meus designs está cheio (20): apague um", "My designs is full (20): delete one"));
                        else shareDesign(d.name, d.code);
                    }).show();
                }).asList().show();
            });
        }, "community-designs").start();
    }

    /** Live TV's text at `pct` percent: Live TV opens again, every paint made at the new size. */
    private void textScale(int pct) {
        android.content.Context c = context();
        if (pct == LiveOptions.textChoice(c)) return;
        int was = LiveOptions.textScale(c);
        LiveOptions.setTextScale(c, pct);
        Ui.textScale = LiveOptions.textScale(c);
        if (Ui.textScale == was) { view.invalidate(); return; }     // the same size (Like Glassio, already at it)
        view.flash(Ui.tr("A TV ao vivo abre de novo com o novo tamanho", "Live TV opens again at the new size"));
        view.postDelayed(live::recreate, 900);
    }

    /**
     * A Family Mode setting changes only with the parents' PIN, so a Kids profile can't change its own (one set first
     * when there's none).
     */
    private void family(Runnable change) {
        Runnable done = () -> {
            change.run();
            announce();
            view.invalidate();
        };
        android.content.Context c = context();
        if (!LiveOptions.hasPin(c)) view.askNewPin(done);
        else if (!live.isUnlocked()) view.askPin(() -> { live.unlock(); done.run(); }, null);
        else done.run();
    }

    private boolean pickable(int id) {
        switch (id) {
            case STYLE_ROW: case MORNING_ROW: case NIGHT_ROW: case LATE_ROW: case CUSTOM_LAYOUT_ROW: case CUSTOM_BG_ROW:
            case CUSTOM_ROUND_ROW: case CUSTOM_FOCUS_ROW: case CUSTOM_INFO_ROW: case CUSTOM_FONT_ROW: case CC_SIZE_ROW: case CC_STYLE_ROW: case CC_COLOR_ROW: case FORMAT_ROW: case BUFFER_ROW:
            case CHANNEL_SORT_ROW: case CATEGORY_SORT_ROW: case REMIND_AUTO_ROW: case HOME_ROW: case MATCH_ROW: case MATCH_STYLE_ROW: case GUIDE_SIZE_ROW: case GUIDE_FOCUS_ROW: case GUIDE_LOGOS_ROW: case GUIDE_HOURS_ROW:
            case GUIDE_ALIGN_ROW: case PLAYER_LOGO_ROW: case LOGO_SOURCE_ROW: case CHANNEL_MARK_ROW: case CATCHUP_BAR_ROW: case CATCHUP_NEXT_ROW: case RECORD_OFF_ROW: case LIMIT_ROW: case MISSED_ROW: case MULTI_OK_ROW:
            case PAST_DAYS_ROW: case DAYS_AHEAD_ROW: case REMIND_LEAD_ROW: case HISTORY_ROW: case OPACITY_ROW: case AGE_ROW: case TEXT_SCALE_ROW:
            case KIDS_LIMIT_ROW: case KIDS_BEDTIME_ROW: case KIDS_AGE_ROW:
            case RECORD_EARLY_ROW: case RECORD_LATE_ROW: case KEEP_DAYS_ROW: case KEEP_SHOW_ROW:
            case GUIDE_SHIFT_ROW:
                return true;
            case THEME_ROW:
                return ownColor();
            default:
                return false;
        }
    }

    private String hintRaw() {
        if (screen == ROWS && group(id())) return groupNames(id());
        if (screen == ROWS && id() == PLAYER_BUTTONS_ROW) return Ui.tr("Os botões sob a barra ao vivo. Os outros ficam em Mais.", "The buttons under the live bar. The others are under More.");
        if (screen == ROWS && id() == OK_OPENS_ROW) return Ui.tr("Na barra, um segundo OK pausa. Nos botões, ▲ vai para a barra.", "On the bar, a second OK pauses. On the buttons, ▲ goes to the bar.");
        if (screen == ROWS && id() == STREAM_LINE_ROW) return Ui.tr("A resolução, os quadros e o som: em palavras sob o título, ou como selos ao lado do canal. Desligado: só em Info.",
                "The resolution, frame rate and sound: in words under the title, or as badges beside the channel. Off: in Info only.");
        if (screen == ROWS && id() == BADGE_LOOK_ROW) return Ui.tr("Os selos do sinal e o FHD e 4K na cor de destaque da aparência (o vermelho da Netflix), senão nas cores do conjunto.",
                "The stream badges, and FHD and 4K, in the look's focus colour (Netflix's red), else in the badge set's own colours.");
        if (screen == ROWS && id() == TITLE_ROW) return Ui.tr("Um título longo em duas linhas, a competição de um jogo acima dele; ou numa linha que rola.",
                "A long title on two lines, a match's competition above it; or on one line that scrolls across.");
        if (screen == ROWS && id() == TROUBLE_ROW) return Ui.tr("Na terceira parada em 5 minutos: outra fonte, qualidade menor ou o mesmo jogo noutro canal, o que houver. Nada muda sozinho.",
                "On the third stop in 5 minutes: another source, lower quality or the same match elsewhere, whichever there is. Nothing changes by itself.");
        if (screen == ROWS && id() == REWIND_INTO_ROW) return Ui.tr("No começo do que a TV guardou, ◀ de novo continua na reprise do provedor, nos canais que a têm.", "At the start of what the TV kept, ◀ again goes on into the provider's catch-up, on channels that have it.");
        if (screen == ROWS && id() == SMALL_PIC_ROW) return Ui.tr("Com Mais ou Áudio e legendas abertos, a imagem inteira ao lado.", "With More or Audio & Subtitles open, the whole picture beside it.");
        if (screen == ROWS && id() == TUNE_CARD_ROW) return Ui.tr("No canto, por um instante, quando a imagem chega.", "In the corner, for a moment, once the picture comes.");
        if (screen == ROWS && id() == PAST_BUTTONS_ROW) return Ui.tr("Canais e Mais também numa reprise, numa gravação e atrás do ao vivo.", "Channels and More on a past show, a recording and behind live too.");
        if (screen == ROWS && id() == SPEED_ROW) return Ui.tr("Atrás do ao vivo, 1,25× até alcançá-lo. Não funciona com a reprodução em túnel nem com Dolby enviado direto.", "Behind live, 1.25× until you're live. Not with Tunneled playback, nor with Dolby sent straight out.");
        if (screen == ROWS && id() == RESERVE_ROW) return Ui.tr("Se o canal ficar sem imagem, espera juntar isto antes de continuar; Ir ao vivo também deixa isto de folga. Mais: menos paradas, um pouco mais atrás do ao vivo.",
                "When a channel runs out, it waits for this much before going on; Go live leaves this much too. More: fewer stops, a little further behind live.");
        if (screen == ROWS && id() == PLAYER_STAYS_ROW) return Ui.tr("Quanto tempo a barra fica depois da última tecla.", "How long the bar stays after the last key.");
        if (screen == ROWS && id() == HIDE_ALL_ROW) return Ui.tr("Os canais das categorias ocultas saem também da busca, de Todos os canais, do Histórico e do Início. O número do canal ainda o abre.",
                "The hidden categories' channels are out of search, All channels, History and the home screen too. A channel's number still opens it.");
        if (screen == ROWS && id() == TAGS_ROW) return Ui.tr("As etiquetas nos programas do guia.", "The tags on the guide's shows.");
        if (screen == ROWS && id() == REPEATS_ROW) return Ui.tr("Um episódio que já passou há mais de 12 horas, pelo número da temporada e do episódio (lembrados por 60 dias). Canais 24 h ficam de fora.",
                "An episode on more than 12 hours before, by its season and episode numbers (remembered for 60 days). Looping channels are left out.");
        if (screen == ROWS && id() == CORRECT_ROW) return Ui.tr("NOVO num episódio que já passou e AO VIVO em melhores momentos ou num jogo repetido saem; os lembretes e as gravações seguem.",
                "NEW on an episode already shown, and LIVE on highlights or a match shown again, come off; reminders and recordings follow.");
        if (screen == ROWS && id() == FIRSTS_ROW) return Ui.tr("O primeiro episódio novo de uma temporada, e o último quando o guia diz.", "A season's first new episode, and its last when the guide says so.");
        if (screen == ROWS && id() == SNOOZE_ROW) return Ui.tr("O aviso de um lembrete volta depois desse tempo.", "A reminder's card comes again after this long.");
        if (screen == ROWS && id() == BEST_ROW) return Ui.tr("Um jogo em vários canais: lembrado no seu favorito, senão no que você mais assiste, e não num que anda falhando.",
                "A match on several channels: reminded of on your favorite, else the one you watch most, and not one that's been failing.");
        if (screen == ROWS && id() == WARN_ROW) return Ui.tr("Ao mudar de lista, o que está gravando ou vai gravar na próxima hora.", "As you switch playlists, what's recording or about to within the hour.");
        if (screen == ROWS && id() == TELL_ROW) return Ui.tr("Uma hora antes do que está marcado numa lista guardada, com Mudar agora.", "An hour before what's set on a playlist put aside, with Switch now.");
        if (screen == ROWS && id() == SHORT_ROW) return Ui.tr("O que mais se muda primeiro, o resto em Mais ajustes. O que você mudou fica na lista, com um ponto azul.",
                "What's changed most first, the rest in More settings. What you've changed stays in the list, with a blue dot.");
        if (screen == ROWS && id() == SUGGEST_ROW) return Ui.tr("Ao escolher favoritos, os canais que você mais assiste e os que mostram seus times. O tempo assistido é contado e fica só nesta TV.",
                "As you choose favorites, the channels you watch most and those that show your teams. Watch time is counted and stays on this TV.");
        switch (screen) {
            case SCHEDULE: return Ui.tr("OK cancela o que está em foco. Segure OK num programa do guia para marcar.",
                    "OK cancels the one in focus. Hold OK on a show in the guide to set one.");
            case SERIES: return Ui.tr("OK para a série em foco (os episódios já marcados saem também).",
                    "OK stops the series in focus (with its airings already set).");
            case FOLLOWING: return Ui.tr("OK deixa de seguir (os lembretes que ele marcou saem também).",
                    "OK stops following it (with the reminders it set).");
            case SEPARATE: return Ui.tr("OK junta o canal em foco com os parecidos de novo.",
                    "OK merges the one in focus with its similar channels again.");
            case BUTTONS: return carrying ? Ui.tr("▲ ▼ movem o botão, OK solta.", "▲ ▼ move the button, OK puts it down.")
                    : Ui.tr("OK põe o botão na barra ou em Mais; ▶ pega para mudar a ordem. Só aparecem os que servem para o canal.", "OK puts the button on the bar or under More; ▶ picks it up to move it. Only those that work on the channel show.");
            case HIDDEN: return Ui.tr("As ocultas saem da lista e do guia; os canais continuam em Todos os canais.",
                    "Hidden ones leave the list and the guide, with their channels (Hide everywhere: search and All channels too).");
            case LOCKED: return Ui.tr("Os canais delas pedem o PIN, uma vez a cada vez que a TV ao vivo abre.",
                    "Their channels ask for the PIN, once each time Live TV opens.");
            case ORDER: return carrying ? Ui.tr("▲ ▼ movem o canal, OK solta.", "▲ ▼ move the channel, OK puts it down.")
                    : Ui.tr("OK pega um canal. A fileira do Início segue esta ordem.", "OK picks a channel up. The home screen's row follows this order.");
            case MAIN:
                switch (focus) {
                    case 0: return Ui.tr("Formato, buffer, taxa de quadros, áudio, canais juntados.", "Format, buffer, frame rate, sound, merged channels.");
                    case 1: return Ui.tr("A ordem dos canais e categorias, as ocultas, os favoritos.", "The order of channels and categories, hidden ones, favorites.");
                    case 2: return Ui.tr("Quando o guia atualiza, quantos dias, o guia completo.", "When the guide updates, how many days, the full guide.");
                    case DESIGN_SECTION: return Ui.tr("A aparência da TV ao vivo: o design (até por hora do dia), o fundo dos ajustes, o logo no player.",
                            "How Live TV looks: its design (by time of day too), the settings' background, the logo in the player.");
                    case KEYS_SECTION: return Ui.tr("O que cada botão faz enquanto você assiste.", "What each button does while you watch.");
                    case REMINDERS_SECTION: return Ui.tr("Os lembretes, os times e programas seguidos, os alertas de jogo e o placar ao vivo.",
                            "Reminders, the teams and shows you follow, match alerts and live scores.");
                    case RECORDINGS_SECTION: return Ui.tr("O que vai ser gravado, as séries gravadas e o que já foi gravado.",
                            "What's set to record, series recordings, and what's been recorded.");
                    case PARENTAL_SECTION: return Ui.tr("Um PIN e as categorias que ele bloqueia.", "A PIN and the categories it locks.");
                    default: return Ui.tr("Perfis, suas listas e sair do seu provedor de IPTV.", "Profiles, your playlists, and signing out of your IPTV provider.");
                }
            case KEYS: return Ui.tr("← → trocam o que o botão faz enquanto você assiste. Segurar é outro botão.",
                    "← → change what the button does while you watch. Holding it is its own button.");
            default:
                switch (id()) {
                    case FORMAT_ROW: return Ui.tr("Automático usa o que o provedor prefere. Se canais não abrem, tente o outro.",
                            "Automatic uses what your provider prefers. If channels don't start, try the other one.");
                    case BUFFER_ROW: return Ui.tr("Maior: mais estável numa conexão lenta, demora um pouco mais para começar.",
                            "Larger: steadier on a slow connection, a little slower to start.");
                    case REWIND_ANY_ROW: return Ui.tr("Os últimos 15 minutos do canal ficam na TV: ◀ volta em qualquer canal, mesmo sem reprise. Começa um instante depois.",
                            "The channel's last 15 minutes are kept on the TV: ◀ goes back on any channel, even without catch-up. Starts a moment later.");
                    case FRAME_RATE_ROW: return Ui.tr("A tela muda para a taxa do vídeo (50 Hz, 24 Hz…), a do canal, ou a contada enquanto toca.",
                            "The screen switches to the video's rate (50 Hz, 24 Hz…): the channel's own, or counted as it plays.");
                    case AUDIO_LANG_ROW: return LiveOptions.audioLanguage(context()).isEmpty()
                            ? Ui.tr("Escolha um idioma no botão Áudio do player e todo canal começa nele.",
                                    "Pick a language with the player's Audio button and every channel starts in it.")
                            : Ui.tr("Todo canal que tem este idioma começa nele. OK volta para automático.",
                                    "Every channel that has this language starts in it. OK goes back to automatic.");
                    case PASSTHROUGH_ROW: return Ui.tr("Dolby e DTS vão direto para a soundbar. Sem som? Desligue.",
                            "Dolby and DTS go straight to your soundbar. No sound? Turn it off.");
                    case TUNNELING_ROW: return Ui.tr("Vídeo e som mais sincronizados em algumas TVs. Se o vídeo travar, desligue.",
                            "Smoother picture and sound in step on some TVs. If video stutters, turn it off.");
                    case MERGE_ROW: return Ui.tr("HD, FHD, 4K e HEVC do mesmo nome num canal só, no melhor que a sua internet aguenta.",
                            "HD, FHD, 4K and HEVC of one name as one channel, playing the best your internet carries.");
                    case COUNTRY_ROW: return Ui.tr("O país do canal (US, UK, CA…) numa etiqueta ao lado do nome, lido do nome ou da categoria.",
                            "The channel's country (US, UK, CA…) on a tag beside its name, read from its name or its category.");
                    case VOICE_ROW: return Ui.tr("\"Play TLC USA on Glassio Yahsun\" abre o canal. Os canais também podem aparecer na busca da TV.",
                            "\"Play TLC USA on Glassio Yahsun\" opens the channel. Channels can also show in the TV's search.");
                    case RES_BADGE_ROW: return Ui.tr("4K, 2K, FHD, HD ou SD junto a cada canal: como o canal tocou, senão pelo nome. Um canal juntado mostra a melhor das suas fontes.",
                            "4K, 2K, FHD, HD or SD beside each channel: as the channel played, else as its name says. A merged channel shows its best source.");
                    case STREAM_BADGES_ROW: return Ui.tr("No player: a resolução, o codec, o HDR e o som como figuras do conjunto de selos, senão em palavras.",
                            "In the player: the resolution, codec, HDR and sound as pictures from the badge set, else in words.");
                    case VOICE_COMMANDS_ROW: return Ui.tr("\"Coloca o jogo do Arsenal\", \"O que passa hoje à noite?\", \"Gravar esta série\".",
                            "\"Put the Arsenal game on\", \"What's on tonight?\", \"Record this series\".");
                    case GUIDE_HOURS_ROW: return Ui.tr("Quanto tempo o guia salvo de um canal vale antes de buscar de novo.",
                            "How long a channel's saved guide lasts before it's fetched again.");
                    case PAST_DAYS_ROW: return Ui.tr("Programas que já passaram ficam no guia (canais com reprise: pelo menos a reprise).",
                            "Shows that are over stay in the guide (catch-up channels: at least their catch-up; channels without it: up to a day).");
                    case MATCH_CENTRE_ROW: return Ui.tr("Uma aba no player com linha do tempo, estatísticas, escalações e tabela dos jogos de futebol.",
                            "A player tab with the timeline, stats, lineups and table of football matches.");
                    case BREAKS_ROW: return Ui.tr("Ouve as gravações para achar os intervalos; ao chegar num, OK pula. Pode errar alguns segundos.",
                            "Listens to recordings for their ad breaks; reaching one, OK skips it. It can be a few seconds out.");
                    case BREAKS_AUTO_ROW: return Ui.tr("Sem perguntar. Se ele errar, uma parte do programa pode ser pulada.",
                            "Without asking. If it's wrong, part of the show could be skipped.");
                    case PREVIEW_CHANNEL_ROW: return Ui.tr("Pare num canal do guia e ele aparece na janela, sem som. Usa uma conexão a mais do provedor.",
                            "Rest on a channel in the guide and it plays in the window, silently. It uses one more of your provider's streams.");
                    case SMART_ROW: return Ui.tr("Um grupo no guia com canais feitos por regras. OK vai ao canal que está passando o programa.",
                            "A guide group of channels made from rules. OK goes to the channel showing it.");
                    case SMART_FOLLOW_ROW: return Ui.tr("Jogos dos times e programas que você segue, de todos os canais.",
                            "Matches of the teams and shows you follow, from every channel.");
                    case SMART_NEW_ROW: return Ui.tr("Episódios novos nos seus favoritos e canais recentes.",
                            "New episodes on your favorites and recent channels.");
                    case SMART_ADD_ROW: return Ui.tr("Digite palavras, como Premier League. Segure OK no canal para removê-lo.",
                            "Type words, like Premier League. Hold OK on the channel to remove it.");
                    case KEEP_PAST_ROW: return Ui.tr("Cada atualização mantém o que já passou, até os dias acima. O guia ocupa mais espaço.",
                            "Each update keeps what's over, up to the days above. The guide takes more room.");
                    case CATCHUP_TABLE_ROW: return Ui.tr("Canais com reprise buscam programas mais antigos no provedor.",
                            "Catch-up channels ask your provider for older shows.");
                    case MATCH_NAMES_ROW: return Ui.tr("Um canal sem guia usa o de nome igual, se só um tiver esse nome.",
                            "A channel with no guide takes the one with its exact name, when only one has it.");
                    case CLASHES_ROW: return Ui.tr("Marca as gravações que passam do número de telas da sua conta.",
                            "Marks recordings that go past the screens your account allows.");
                    case RECORD_DRIVE_ROW: return Ui.tr("Novas gravações vão para o drive USB. Sem o drive, ficam na TV.",
                            "New recordings go to a USB drive. With no drive plugged in, they stay on the TV.");
                    case AVOID_BAD_ROW: return Ui.tr("Se uma fonte falhar várias vezes em poucas horas, o canal começa por outra. A fonte que você escolher não muda.",
                            "A source that fails a few times in a few hours is skipped when another is there. One you picked yourself stays.");
                    case HD_TWINS_ROW: return Ui.tr("Um canal SD toca a cópia HD de outra categoria quando o guia confirma que é o mesmo.",
                            "An SD channel plays the HD copy from another category when the guide shows it's the same channel.");
                    case FULL_GUIDE_ROW: return Ui.tr("O guia inteiro do provedor de uma vez: o guia abre na hora e a busca acha programas.",
                            "Your provider's whole guide at once: the guide fills instantly and search finds shows.");
                    case DAYS_AHEAD_ROW: return Ui.tr("Quantos dias à frente o guia completo guarda.", "How many days ahead the full guide keeps.");
                    case GUIDE_FOCUS_ROW: return Ui.tr("O programa em foco com um contorno, ou a ficha inteira na cor do tema. No Glassio 3.",
                            "The show in focus with an outline, or its whole tile in the theme's color. In Glassio 3.");
                    case GUIDE_LOGOS_ROW: return Ui.tr("Os logos dos canais grandes sobre um fundo, ou pequenos. No Glassio 3, com o guia confortável.",
                            "The channels' logos large on a plate, or small. In Glassio 3, with the comfortable guide.");
                    case GUIDE_GREY_ROW: return Ui.tr("Barras cinza enquanto o guia de um canal carrega, e um aviso tracejado quando não há.",
                            "Grey bars while a channel's guide loads, and a dashed note where there's none.");
                    case GUIDE_STATUS_ROW: return Ui.tr("O que está gravando, os canais em uso e quando o guia foi atualizado, sob os detalhes do programa.",
                            "What's recording, the streams in use and when the guide was updated, under the show's details.");
                    case GUIDE_SIZE_ROW: return Ui.tr("Linhas maiores e fáceis de ler, ou menores e mais canais na tela.",
                            "Bigger rows, easy to read from the couch, or smaller ones with more channels on screen.");
                    case GUIDE_ALIGN_ROW: return Ui.tr("O logo e o nome de cada canal na coluna do guia: à esquerda, alinhados, ou no centro.",
                            "Each channel's logo and name in the guide's column: at the left, lined up, or in the middle.");
                    case CATCHUP_BAR_ROW: return Ui.tr("Ao ver uma reprise ou gravação: o tempo visto e o que falta numa linha só, ou os botões de pular de antes.",
                            "Watching catch-up or a recording: the time gone and left on one line, or the skip buttons as before.");
                    case ATTENTION_ROW: return Ui.tr("Na página Gravações, o que deu errado primeiro, com o que fazer.",
                            "On the Recordings page, what went wrong first, with what to do about it.");
                    case MISSED_ROW: return Ui.tr("Um programa perdido que a reprise do canal ainda tem: oferecido, ou gravado de lá sozinho quando há um canal livre.",
                            "A missed show the channel's catch-up still has: offered, or recorded from there by itself when there's a stream.");
                    case LIMIT_ROW: return Ui.tr("Quando gravar ou assistir passaria dos canais que a sua conta toca ao mesmo tempo, e o provedor cortaria um.",
                            "When recording or watching would go past the streams your account plays at once, and the provider would cut one off.");
                    case RECORD_OFF_ROW: return Ui.tr("Algumas TVs param de gravar minutos depois de desligadas: a tela preta deixa a gravação terminar.",
                            "Some TVs stop recording minutes after they turn off: a black screen lets the recording finish.");
                    case CATCHUP_NEXT_ROW: return Ui.tr("No fim de uma reprise ou gravação: o próximo programa, num aviso no canto ou no painel grande.",
                            "At the end of catch-up or a recording: the next show, in a corner card or the full panel.");
                    case PLAYER_LOGO_ROW: return Ui.tr("Fixo no centro do seu espaço, ou centrado no texto ao lado (mexe quando há pouco texto).",
                            "Steady in the middle of its space, or centered on the text beside it (it moves when there's little text).");
                    case CHANNEL_MARK_ROW: return Ui.tr("No guia e na lista de canais. Digitar um número no controle continua funcionando.",
                            "In the guide and channel list. Typing a number on the remote still works.");
                    case LOGO_SOURCE_ROW: return Ui.tr("De onde vêm os logos; os outros completam os que faltam. Base pública: iptv-org, logos nítidos de mais de 30 mil canais.",
                            "Where logos come from; the others fill in the missing ones. Public database: iptv-org, sharp logos for over 30,000 channels.");
                    case GUIDE_SHIFT_ROW: return Ui.tr("Os programas começam antes ou depois do que o guia diz? Move o guia todo (só desta lista).",
                            "Shows start earlier or later than the guide says? Moves the whole guide (this playlist only).");
                    case GUIDE_SOURCE_ROW: return Ui.tr("O guia do seu provedor e links XMLTV seus, juntos num guia. Um canal em mais de um usa o primeiro.",
                            "Your provider's guide and XMLTV links of your own, together in one guide. A channel in more than one uses the first.");
                    case GUIDE_NOW_ROW: {
                        long n = XmltvStore.count(context());
                        return n > 0 ? String.format(Locale.ROOT, "%,d", n) + Ui.tr(" programas no guia.", " programs in the guide.")
                                : Ui.tr("Busca o guia completo agora.", "Fetches the full guide now.");
                    }
                    case GUIDE_START_ROW: return Ui.tr("Busca o guia de novo cada vez que a TV ao vivo abre.",
                            "Fetches the guide again each time Live TV opens.");
                    case BOOT_ROW: return Ui.tr("A TV ao vivo abre sozinha quando a TV liga (com o Glassio como Início).",
                            "Live TV opens by itself when the TV starts (with Glassio as the home screen).");
                    case PREVIEW_ROW: return Ui.tr("No Início, o canal em foco na fileira Passando agora toca, sem som.",
                            "On the home screen, the channel in focus on the On now row plays, muted.");
                    case HOME_ROW: return Ui.tr("A TV ao vivo abre no Início (o que passa nos seus canais) ou direto no último canal.",
                            "Live TV opens on Home (what's on your channels) or straight on the last channel.");
                    case WAKE_ROW: return Ui.tr("A TV ao vivo abre sozinha quando a TV sai do modo de espera.",
                            "Live TV opens by itself when the TV wakes up from standby.");
                    case CHANNEL_SORT_ROW: return Ui.tr("Em cada categoria e no guia. Os favoritos ficam na ordem que você escolheu.",
                            "In every category and the guide. Favorites keep the order you chose.");
                    case CATEGORY_SORT_ROW: return Ui.tr("Favoritos, Todos os canais e Buscar continuam primeiro.",
                            "Favorites, All channels and Search stay first.");
                    case SCHEDULE_ROW: return Ui.tr("Os lembretes marcados para depois. OK mostra e cancela.", "The reminders set for later. OK shows them, to cancel one.");
                    case RECORD_LIST_ROW: return Ui.tr("As gravações marcadas para depois. OK mostra e cancela.", "The recordings set for later. OK shows them, to cancel one.");
                    case RECORDINGS_ROW: return Ui.tr("O que já foi gravado e o espaço que ocupa. OK abre.", "What's been recorded and the room it takes. OK opens them.");
                    case SERIES_RECORD_ROW: return Ui.tr("Programas gravados sempre que passam (OK num programa futuro no guia → Todos os episódios…).",
                            "Shows recorded every time they air (OK on a later show in the guide → Every episode…).");
                    case GUIDE_PANEL_ROW: return Ui.tr("Guia… num canal: um painel à direita, com o guia em uso, o que passa agora e as sugestões, ou uma lista simples.",
                            "Guide… on a channel: a panel at the right with the guide in use, what's on now and the suggestions, or a plain list.");
                    case GUIDE_SEARCH_ROW: return Ui.tr("Guia… › Buscar: em tela cheia, com o teclado e os canais do guia filtrados a cada letra, ou numa caixa simples.",
                            "Guide… › Search: full screen, with the keyboard and the guide's channels narrowed with every letter, or in a simple box.");
                    case HAND_GUIDES_ROW: return Ui.tr("Canais cujo guia você escolheu (segure OK num canal › Guia…). OK os deixa todos automáticos de novo.",
                            "Channels whose guide you chose (hold OK on a channel › Guide…). OK makes them all automatic again.");
                    case CLEAR_HISTORY_ROW: return Ui.tr("Tira todos os canais do Histórico (um só: segure OK nele no Histórico).",
                            "Takes every channel out of History (just one: hold OK on it in History).");
                    case EXPORT_ROW: return Ui.tr("Favoritos, perfis, lembretes, séries e ajustes num arquivo em Downloads (sem o login nem o PIN).",
                            "Favorites, profiles, reminders, series and settings in a file in Downloads (not your login or PIN).");
                    case IMPORT_ROW: return Ui.tr("Tudo do backup volta, no lugar do que está agora; os favoritos achados pelo nome.",
                            "Everything in the backup comes back, in place of what's here now; favorites found by name.");
                    case HISTORY_ROW: return Ui.tr("Quantos canais assistidos por último o Histórico guarda (os mais antigos saem).",
                            "How many of the channels you watched last History keeps (the oldest go).");
                    case HEALTH_ROW: return Ui.tr("Canais que travaram ou reconectaram nos últimos 7 dias. OK para a lista.",
                            "Channels that froze or reconnected in the last 7 days. OK for the list.");
                    case SUBSCRIPTION_ROW: {
                        Xtream.Account a = Xtream.savedAccount(context());
                        if (a == null) return Ui.tr("OK pergunta ao provedor.", "OK asks your provider.");
                        String s = (a.status.isEmpty() ? "" : a.status + (a.trial ? Ui.tr(" (teste)", " (trial)") : "") + "  ·  ")
                                + (a.max > 0 ? a.active + Ui.tr(" de ", " of ") + a.max + Ui.tr(" conexões em uso", " connections in use") + "  ·  " : "")
                                + Ui.tr("visto às ", "checked at ") + Ui.time(a.at);
                        return s + Ui.tr("  ·  OK para ver de novo", "  ·  OK to check again");
                    }
                    case PROFILES_ROW: return Ui.tr("Cada pessoa com seus favoritos, Histórico e Continue assistindo; o infantil só com canais infantis.",
                            "Each person with their own favorites, History and Continue watching; a Kids one with children's channels only.");
                    case ASK_PROFILE_ROW: return Ui.tr("Ao abrir, a TV ao vivo pergunta quem está assistindo (com mais de um perfil).",
                            "On opening, Live TV asks who's watching (with more than one profile).");
                    case PLAYLISTS_ROW: return Ui.tr("Suas listas (Xtream, M3U ou MAG): cada uma com seus canais, favoritos, Histórico e guia.",
                            "Your playlists (Xtream, M3U or MAG): each with its own channels, favorites, History and guide.");
                    case ADD_PLAYLIST_ROW: return Ui.tr("Outra lista: Xtream, M3U ou MAG (Voltar na tela de entrada volta para esta).",
                            "Another playlist: Xtream, M3U or MAG (Back on the sign-in screen returns to this one).");
                    case CC_ON_ROW: return Ui.tr("Legendas em todo canal que tem (o botão CC do controle também troca).",
                            "Captions on every channel that has them (the remote's CC button switches them too).");
                    case CC_SIZE_ROW:
                    case CC_STYLE_ROW:
                    case CC_COLOR_ROW: return Ui.tr("← → para trocar; o exemplo acima mostra como ficam.",
                            "← → to change it; the sample above shows how they look.");
                    case TEXT_SCALE_ROW: return Ui.tr("O texto de toda a TV ao vivo: como o Tamanho do texto do Glassio, ou o seu próprio. A TV ao vivo abre de novo com ele.",
                            "All of Live TV's text: like Glassio's Text size, or its own. Live TV opens again with it.");
                    case HIGH_CONTRAST_ROW: return Ui.tr("Sobre qualquer design: preto e sólido, bordas brancas, foco amarelo. Como o do Início, até ser escolhido aqui.",
                            "Over any design: black and solid, white edges, a yellow focus. As Home's until it's chosen here.");
                    case OPACITY_ROW: return Ui.tr("Quanto o canal aparece atrás: menos é mais transparente (← → para trocar).",
                            "How much the channel shows through: lower is clearer (← → to change it).");
                    case CUSTOM_BG_ROW:
                    case CUSTOM_FOCUS_ROW:
                    case CUSTOM_ROUND_ROW:
                    case CUSTOM_LAYOUT_ROW:
                    case CUSTOM_INFO_ROW:
                    case CUSTOM_FONT_ROW: return LiveTheme.partAbout(partOf(id()));
                    case THEME_ROW: return ownColor()
                            ? Ui.tr("A cor do foco e dos destaques na TV ao vivo (← → para trocar).",
                                    "The color of the focus and the highlights in Live TV (← → to change it).")
                            : Ui.tr("Os outros designs têm o foco deles; o do Glassio (ou o Personalizado com o foco do Glassio) tem a cor que você escolhe.",
                                    "The other designs bring their own focus; Glassio's (or Custom with Glassio's focus) takes the color you pick.");
                    case STYLE_ROW: return LiveTheme.styleAbout(LiveTheme.style());
                    case NIGHT_ROW: return Ui.tr("Do pôr do sol ao nascer do sol, outro design (← → para trocar).",
                            "From sunset to sunrise, another design (← → to change it).");
                    case MORNING_ROW: return Ui.tr("Do nascer do sol ao meio-dia, outro design (← → para trocar).",
                            "From sunrise to noon, another design (← → to change it).");
                    case LATE_ROW: return Ui.tr("Da meia-noite ao nascer do sol, outro design (← → para trocar).",
                            "From midnight to sunrise, another design (← → to change it).");
                    case RESET_ROW: return Ui.tr("Os ajustes desta seção como eram no começo (o PIN, as contas e as listas ficam).",
                            "This section's settings as they first were (your PIN, accounts and lists stay).");
                    case SAVE_DESIGN_ROW: return Ui.tr("Guarda o Personalizado com um nome, para voltar a ele ou compartilhar.",
                            "Keeps your Custom design under a name, to go back to it or share it.");
                    case MY_DESIGNS_ROW: return Ui.tr("Seus designs guardados: usar, compartilhar com um QR code, renomear ou apagar.",
                            "Your kept designs: use one, share it with a QR code, rename or delete it.");
                    case COMMUNITY_ROW: return Ui.tr("Designs escolhidos pelo Glassio Yahsun no GitHub: experimente ou guarde.",
                            "Designs picked by Glassio Yahsun on GitHub: try one or keep it.");
                    case COMMUNITY_ON_ROW: return Ui.tr("Desligado, a lista não aparece e nada é buscado.", "Off, the list isn't shown and nothing is fetched.");
                    case CODE_ROW: return LiveTheme.style() == LiveTheme.CUSTOM
                            ? Ui.tr("O código do seu Personalizado: digite-o em outra TV para ter o mesmo. OK para digitar um.",
                                    "Your Custom design's code: type it on another TV to get the same. OK to type one in.")
                            : Ui.tr("OK para digitar o código de design de outra TV.", "OK to type a design code from another TV.");
                    case MATCH_ROW: return Ui.tr("Quando o que você segue tem lembrete: só quando passa ao vivo, ou também nas reprises.",
                            "When what you follow gets a reminder: only when it's on live, or for replays too.");
                    case MATCH_STYLE_ROW: return Ui.tr("Quando um time seguido começa: um painel com todos os canais que mostram o jogo, ou um aviso só.",
                            "When a team you follow comes on: a panel with every channel showing the match, or one card.");
                    case CHECK_ROW: return Ui.tr("Vinte segundos olhando o canal que está passando, e o que mudar se ele estiver parando.", "Twenty seconds watching what's playing, and what to change if it keeps stopping.");
                    case GUIDE_PAGE_ROW: return Ui.tr("Quantos canais têm guia, se ele está na hora certa e o que está faltando.", "How many channels have a guide, whether it's on time, and what's missing.");
                    case MOMENTS_TIMING_ROW: return Ui.tr("Os gols e cartões na barra ficam onde aconteceram. Se o seu sinal chega atrasado e eles aparecem antes do lance, mova-os para depois.",
                            "Goals and cards on the bar sit where they really happened. If your stream runs behind and they come before the action, move them later.");
                    case SPOILER_GUARD_ROW: return Ui.tr("Em um programa passado, o placar e os momentos do jogo ficam escondidos até você pedir.", "On a past show, the match's score and moments stay hidden until you ask.");
                    case UP_NEXT_ROW: return Ui.tr("Nos dois últimos minutos de um programa, mostra o que vem a seguir e o que mais começa nos seus favoritos.", "In a show's last two minutes, shows what's next and what else starts on your favorites.");
                    case SCORES_ROW: return Ui.tr("O placar e o tempo de jogo dos times que você segue, na barra do canal e no painel do jogo. Para esconder o placar de um time, segure OK nele em Seguindo.",
                            "The score and match minute for the teams you follow, on the info bar and the match panel. To hide one team's score, hold OK on it in Following.");
                    case MATCH_NEWS_ROW: return Ui.tr("Uma linha no intervalo e no fim do jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                            "A line at half-time and full-time of a team you follow, while Live TV is on.");
                    case RED_CARD_ROW: return Ui.tr("Uma linha quando há um cartão vermelho no jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                            "A line when there's a red card in a match of a team you follow, while Live TV is on.");
                    case MULTI_OK_ROW: return Ui.tr("OK num quadro abre o canal em tela cheia e Voltar fecha; ou OK escolhe o canal e Voltar abre em tela cheia.",
                            "OK on a box opens it full screen and Back closes; or OK picks its channel and Back opens it full screen.");
                    case MULTI_FREEZE_ROW: return Ui.tr("Um quadro da Multivisão com a imagem parada por 12 segundos abre de novo sozinho.",
                            "A Multiview box whose picture stands still for 12 seconds opens again by itself.");
                    case MULTI_CHIP_ROW: return Ui.tr("Todos os quadros usam o chip de vídeo, em movimento fluido. Desligue se a Multivisão travar.",
                            "Every box uses the video chip, for smooth motion. Turn it off if Multiview stutters.");
                    case CLOSE_GAMES_ROW: return Ui.tr("Um aviso a partir dos 80 minutos, com no máximo um gol de diferença. OK vai ao jogo.",
                            "A card from the 80th minute with one goal in it at most. OK goes to the match.");
                    case ALERTS_HOME_ROW: return Ui.tr("Gols e jogos apertados também aparecem na tela inicial do Glassio.",
                            "Goals and close games show on Glassio's home screen too.");
                    case ALERTS_QUIET_ROW: return Ui.tr("Sem avisos de um jogo que está sendo gravado, para não estragar.",
                            "No alerts for a match being recorded, so they don't spoil it.");
                    case GOALS_ROW: return Ui.tr("Um aviso quando sai um gol num jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                            "A card when there's a goal in a followed team's match, while Live TV is open.");
                    case REMIND_WATCHING_ROW: return Ui.tr("Um lembrete do canal que já está passando na TV ao vivo: aparece mesmo assim, ou não.",
                            "A reminder for the channel already on in Live TV: shows anyway, or not at all.");
                    case FOLLOW_ROW: return Ui.tr("Times e programas seguidos: um lembrete a cada vez que passam, em qualquer canal (Buscar → Seguir).",
                            "Teams and shows you follow: a reminder each time they're on, on any channel (Search → Follow).");
                    case SERIES_ROW: return Ui.tr("Programas lembrados sempre que passam (OK num programa futuro no guia → Todos os episódios…).",
                            "Shows you're reminded of every time they air (OK on a later show in the guide → Every episode…).");
                    case RECORD_EARLY_ROW: return Ui.tr("Quanto antes do programa a gravação começa, para não perder o começo.",
                            "How long before the show a recording starts, so the beginning isn't missed.");
                    case KEEP_DAYS_ROW: return Ui.tr("Apaga sozinho as gravações mais velhas que isto. Desligado: guarda tudo.",
                            "Deletes recordings older than this by itself. Off keeps everything.");
                    case KEEP_SHOW_ROW: return Ui.tr("Guarda só as últimas de cada programa e apaga as outras.",
                            "Keeps only the newest of each show and deletes the rest.");
                    case HIDE_NO_GUIDE_ROW: return Ui.tr("Tira das categorias os canais de que o guia não sabe nada. Os favoritos ficam.",
                            "Takes channels the guide knows nothing about out of the categories. Favorites stay.");
                    case LOCK_ADULT_ROW: return Ui.tr("Encontra as categorias com nome adulto e as bloqueia com o PIN. OK bloqueia.",
                            "Finds categories with an adult name and locks them behind the PIN. OK locks them.");
                    case RECORD_LATE_ROW: return Ui.tr("Quanto tempo a gravação continua depois do fim: um jogo com acréscimos ou prorrogação.",
                            "How long a recording keeps going after the end: for a match's stoppage time or extra time.");
                    case REMIND_LEAD_ROW: return Ui.tr("Quanto antes do programa o aviso aparece (OK num programa futuro no guia marca um).",
                            "How early before a show its reminder pops up (OK on a later show in the guide sets one).");
                    case REMIND_AUTO_ROW: return Ui.tr("Perguntar: Assistir ou Dispensar. Sozinho: a TV muda para o canal quando começa, a não ser que você dispense.",
                            "Ask: Watch or Dismiss. Automatically: the TV switches to the channel as it starts, unless you dismiss it.");
                    case SEPARATE_ROW: return Ui.tr("Canais juntados que você mostra separados (segure OK num canal no guia).",
                            "Merged channels you show separately (hold OK on a channel in the guide).");
                    case HIDDEN_ROW: return Ui.tr("Categorias do provedor que você não usa.", "Your provider's categories you don't use: out of the lists, the alerts and the suggestions. A favorite, or a channel in your own groups, stays.");
                    case ORDER_ROW: return Ui.tr("A ordem dos favoritos, aqui e no Início.", "Your favorites' order, here and on the home screen.");
                    case PIN_ROW: return Ui.tr("Um PIN para as categorias bloqueadas.", "A PIN for the locked categories.");
                    case AGE_ROW: return (Ui.tr("Programas com essa classificação ou mais pedem o PIN: a classificação do guia, senão a do TMDB.",
                            "Shows rated this age or older ask for the PIN: the guide's rating, else TMDB's.")
                            + (Prefs.tmdbKey(context()).isEmpty() ? " " + Ui.tr("Sem um token do TMDB (Ajustes do Início), só o guia.",
                            "Without a TMDB token (Home's Settings), only the guide's.") : ""));
                    case UNRATED_ROW: return Ui.tr("Os que nem o guia nem o TMDB classificam. Desligado, eles passam.",
                            "Shows neither the guide nor TMDB rates. Off, they play.");
                    case KIDS_LIMIT_ROW: return Ui.tr("Quanto de TV ao vivo cada perfil Kids assiste por dia. Mais tempo pede o PIN.",
                            "How much Live TV each Kids profile watches a day. More time needs the PIN.");
                    case KIDS_BEDTIME_ROW: return Ui.tr("A TV ao vivo para nessa hora nos perfis Kids e volta às 7h.",
                            "Live TV stops at this time on Kids profiles and comes back at 7 am.");
                    case KIDS_AGE_ROW: return Ui.tr("Nos perfis Kids, programas com essa classificação ou mais pedem o PIN.",
                            "On Kids profiles, shows rated this age or older ask for the PIN.");
                    case LOCKED_ROW: return LiveOptions.hasPin(context()) ? Ui.tr("Categorias que pedem o PIN.", "Categories that ask for the PIN.")
                            : Ui.tr("Primeiro ligue o PIN dos pais.", "Turn on the parental PIN first.");
                    default: return Ui.tr("Os canais somem até você entrar de novo.", "The channels go away until you sign in again.");
                }
        }
    }

    // MARK: - Drawing

    void draw(Canvas c, float a, int w, int h) {
        int save = a < 0.995f ? c.saveLayerAlpha(0, 0, w, h, Math.round(255 * a)) : c.save();
        c.translate(-(1 - a) * 40 * k, 0);
        boolean framed = !wide();
        c.save();       // the style's background, as see-through as set; in a section, around the live window
        if (framed) c.clipOutPath(window);
        c.save();
        c.translate(-90 * k, 0);
        LiveTheme.background(c, Math.round(w + 180 * k), h, opacity / 100f);
        c.restore();
        fill.setShader(null);
        fill.setColor(LiveTheme.lightPage() ? 0xC7F2F2F5 : 0xB3000000);      // whatever's playing stays behind, dim enough to read over
        c.drawRect(-90 * k, 0, w + 90 * k, h, fill);
        c.restore();
        if (screen == GALLERY) {
            drawGallery(c);
            c.restoreToCount(save);
            return;
        }
        if (!framed) {
            if (screen == MAIN) drawHome(c);
            else if (screen == CHECK) pages.drawCheck(c);
            else pages.drawGuide(c);
            c.restoreToCount(save);
            return;
        }
        if (screen == KEYS && !onRail) drawRemote(c);       // the focus on the list of sections: the list
        else drawRail(c);
        c.drawText(title(), X * k, 118 * k, heading);
        int n = count(), rows = visibleRows();
        c.save();
        c.clipRect((X - 20) * k, (TOP - 12) * k, (R + 20) * k, (TOP + rows * STEP) * k);
        rowRect(row.value, focusRect);
        grow(focusRect);
        glow.setColor(LiveTheme.tile);      // the focus in the theme's color, its text in the style's ink
        if (onRail) focusRect.setEmpty();   // on the list of sections: no row has it
        else if (n > 0) c.drawRoundRect(focusRect, 16 * k * LiveTheme.round, 16 * k * LiveTheme.round, glow);
        labelOn.setColor(LiveTheme.ink);
        valueOn.setColor(Ui.alpha(LiveTheme.ink, 0.92f));
        c.save();
        c.clipOutRect(focusRect);       // the plain text around the focus only: under it, just the bold (no double text)
        drawRows(c, n, false);
        c.restore();
        c.save();
        c.clipRect(focusRect);
        drawRows(c, n, true);
        c.restore();
        c.restore();
        drawPanel(c, n);
        c.restoreToCount(save);
        if (XmltvStore.running()) view.postInvalidateDelayed(500);   // the full guide's progress moves on
    }

    private void drawGallery(Canvas c) {
        if (live.playing() == null) {
            fill.setColor((LiveTheme.card & 0x00FFFFFF) | 0xFF000000);
            c.drawRoundRect(windowBox, 20 * k, 20 * k, fill);
        }
        Xtream.Program p = view.playingShow();
        Xtream.Channel ch = live.playing();
        String show = p != null ? p.title : ch != null ? view.nameOf(ch) : Ui.tr("TV ao vivo", "Live TV");
        String sub = p == null ? "" : Ui.time(p.start) + " – " + Ui.time(p.end);
        gallery.draw(c, windowBox, show, sub, new String[] {rowValue(MORNING_ROW), rowValue(NIGHT_ROW), rowValue(LATE_ROW)});
    }

    private void openGallery(boolean fromRows) {
        galleryFromRows = fromRows;
        section = DESIGN_SECTION;
        gallery.open();
        show(GALLERY, 0);
    }

    /** The first screen, from what's set now. */
    private void drawHome(Canvas c) {
        Context ctx = context();
        String[][] status = new String[3][];
        int[] dots = new int[3];
        int stops = weekStops;
        int kbps = live.kbps();
        status[0] = new String[] {Ui.tr("Conexão", "Connection"),
                stops < 0 ? "—" : stops < 5 ? Ui.tr("Estável", "Steady") : stops + Ui.tr(" paradas nesta semana", " stops this week"),
                kbps > 0 ? String.format(java.util.Locale.ROOT, "%.1f Mbps", kbps / 1000f) + "  ·  " + Ui.tr("Verificar", "Run a check") : Ui.tr("Verificar", "Run a check")};
        dots[0] = stops < 0 ? LiveSettingsHome.NONE : stops < 5 ? LiveSettingsHome.GOOD : LiveSettingsHome.WARN;
        boolean known = pages.guideKnown();
        status[1] = new String[] {Ui.tr("Guia", "Guide"),
                known ? pages.guidePercent() + Ui.tr("% dos canais", "% of channels") : Ui.tr("Guia do provedor", "Provider's guide"),
                rowValue(GUIDE_NOW_ROW) + (known ? "  ·  " + pages.guideMissing() + Ui.tr(" sem guia", " missing") : "")};
        dots[1] = !known ? LiveSettingsHome.NONE : pages.guidePercent() >= 98 ? LiveSettingsHome.GOOD : LiveSettingsHome.WARN;
        Xtream.Account a = noSubscription ? null : Xtream.savedAccount(ctx);
        long left = a == null || a.expires <= 0 ? -1 : (a.expires - System.currentTimeMillis()) / (24 * 3600_000L);
        status[2] = new String[] {Ui.tr("Assinatura", "Subscription"),
                left < 0 ? (a == null ? Ui.tr("Lista própria", "Your own playlist") : Ui.tr("Sem data de fim", "No end date")) : left + Ui.tr(" dias restantes", " days left"),
                a != null && a.max > 0 ? a.active + Ui.tr(" de ", " of ") + a.max + Ui.tr(" telas em uso", " screens in use") : ""};
        dots[2] = left < 0 ? LiveSettingsHome.NONE : left > 14 ? LiveSettingsHome.GOOD : left > 3 ? LiveSettingsHome.WARN : LiveSettingsHome.BAD;
        String[] names = new String[SECTION_ROWS.length], notes = new String[SECTION_ROWS.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = sectionName(i);
            notes[i] = sectionNote(i);
        }
        home.draw(c, homeFocus, status, dots, names, notes);
    }

    /** A section's one line on the first screen: how it's set. */
    private String sectionNote(int s) {
        Context c = context();
        switch (s) {
            case 0: return rowValue(FORMAT_ROW) + "  ·  " + rowLabel(BUFFER_ROW) + ": " + rowValue(BUFFER_ROW);
            case 1: {
                Xtream.Lineup l = view.lineup();
                return (l == null ? 0 : l.all().size()) + Ui.tr(" canais", " channels");
            }
            case 2: return rowLabel(DAYS_AHEAD_ROW) + ": " + rowValue(DAYS_AHEAD_ROW);
            case DESIGN_SECTION: return LiveTheme.styleName(LiveTheme.style());
            case REMINDERS_SECTION: return Ui.tr("Seguindo ", "Following ") + LiveFollow.all(c).size();
            case RECORDINGS_SECTION: return rowLabel(KEEP_DAYS_ROW) + ": " + rowValue(KEEP_DAYS_ROW);
            case PARENTAL_SECTION: return (LiveOptions.hasPin(c) ? Ui.tr("PIN ligado", "PIN on") : Ui.tr("Sem PIN", "No PIN")) + "  ·  " + LiveProfiles.all(c).size() + (LiveProfiles.all(c).size() == 1 ? Ui.tr(" perfil", " profile") : Ui.tr(" perfis", " profiles"));
            case KEYS_SECTION: return Ui.tr("O que cada botão faz", "What each button does");
            default: {
                int n = LivePlaylists.all(c).size();
                return n + (n == 1 ? Ui.tr(" lista", " playlist") : Ui.tr(" listas", " playlists"));
            }
        }
    }

    /** The remote, the button being set lit, in the column's place. */
    private void drawRemote(Canvas c) {
        float cx = (RAIL_X + RAIL_R) / 2 * k, top = 96 * k;
        r.set(cx - 150 * k, top, cx + 150 * k, 1000 * k);
        fill.setColor((LiveTheme.card & 0x00FFFFFF) | 0xF0000000);
        c.drawRoundRect(r, 70 * k, 70 * k, fill);
        fill.setColor(LiveTheme.pg(0x24FFFFFF));
        c.drawCircle(cx, top + 170 * k, 120 * k, fill);
        String slot = focus < LiveKeys.SLOTS.length ? LiveKeys.SLOTS[focus].replace("long_", "") : "";
        remoteKey(c, "OK", "ok", cx, top + 170 * k, slot, 0);
        remoteKey(c, "▲", "up", cx, top + 88 * k, slot, 0);
        remoteKey(c, "▼", "down", cx, top + 252 * k, slot, 0);
        remoteKey(c, "◀", "left", cx - 82 * k, top + 170 * k, slot, 0);
        remoteKey(c, "▶", "right", cx + 82 * k, top + 170 * k, slot, 0);
        remoteKey(c, "≡", "menu", cx, top + 380 * k, slot, 0);
        remoteKey(c, "", "red", cx - 84 * k, top + 520 * k, slot, 0xFFE53935);
        remoteKey(c, "", "green", cx - 28 * k, top + 520 * k, slot, 0xFF43A047);
        remoteKey(c, "", "yellow", cx + 28 * k, top + 520 * k, slot, 0xFFFDD835);
        remoteKey(c, "", "blue", cx + 84 * k, top + 520 * k, slot, 0xFF1E88E5);
        hint.setTextAlign(Paint.Align.CENTER);
        boolean held = focus < LiveKeys.SLOTS.length && LiveKeys.SLOTS[focus].startsWith("long_");
        c.drawText(held ? Ui.tr("Segurando", "Held") : Ui.tr("Apertando", "Pressed"), cx, top + 640 * k, hint);
        c.drawText(Ui.tr("Aperte Menu ou uma cor", "Press Menu or a colour"), cx, top + 700 * k, hint);
        c.drawText(Ui.tr("para ir até ele", "to go to it"), cx, top + 736 * k, hint);
        hint.setTextAlign(Paint.Align.LEFT);
    }

    private void remoteKey(Canvas c, String mark, String id, float x, float y, String slot, int color) {
        boolean on = id.equals(slot);
        float rad = (color != 0 ? 22 : 34) * k;
        if (on) {
            fill.setColor(LiveTheme.tile);
            c.drawCircle(x, y, rad + 8 * k, fill);
        }
        fill.setColor(color != 0 ? color : on ? LiveTheme.tile : 0xFF3A3A40);
        c.drawCircle(x, y, rad, fill);
        if (mark.isEmpty()) return;
        labelOn.setColor(on ? LiveTheme.ink : LiveTheme.pg(WHITE));
        c.drawText(mark, x - labelOn.measureText(mark) / 2, y + Ui.halfCap(labelOn), labelOn);
    }

    /** The section a page belongs to (the one marked in the column). */
    private int marked() {
        switch (screen) {
            case ROWS: return section;
            case KEYS: return KEYS_SECTION;
            case HIDDEN:
            case ORDER: return 1;
            case SEPARATE:
            case BUTTONS:
            case CHECK: return 0;
            case GUIDE_PAGE: return 2;
            case LOCKED: return PARENTAL_SECTION;
            case SCHEDULE:
            case SERIES: return listRecordings ? RECORDINGS_SECTION : REMINDERS_SECTION;
            case FOLLOWING: return REMINDERS_SECTION;
            default: return section;
        }
    }

    /** At the right of a section: the live window (a sample of the captions on it), the focused row's name and what it does. */
    private void drawPanel(Canvas c, int n) {
        int id = id();
        if (live.playing() == null) {
            fill.setColor((LiveTheme.card & 0x00FFFFFF) | 0xFF000000);
            c.drawRoundRect(windowBox, 20 * k, 20 * k, fill);
        }
        if (id >= CC_ON_ROW && id <= CC_COLOR_ROW) {
            c.save();
            c.clipRect(windowBox);
            view.drawCaptionSample(c, windowBox.centerX(), windowBox.bottom - 18 * k);
            c.restore();
        }
        float x = WIN_X * k, y = (WIN_Y + WIN_H + 62) * k, width = WIN_W * k;
        String name = n == 0 ? "" : ellipsize(label(focus), panelTitle, width);
        c.drawText(name, x, y, panelTitle);
        String text = n == 0 ? Ui.tr("Nada aqui ainda.", "Nothing here yet.") : hint();
        if (panelLayout == null || !text.equals(panelShown)) {
            panelShown = text;
            panelLayout = android.text.StaticLayout.Builder.obtain(text, 0, text.length(), panelText, Math.max(1, Math.round(width)))
                    .setLineSpacing(0, 1.14f).setMaxLines(7).setEllipsize(TextUtils.TruncateAt.END).build();
        }
        c.save();
        c.translate(x, y + 26 * k);
        panelLayout.draw(c);
        c.restore();
        if (id == STYLE_ROW || id == NIGHT_ROW || id == MORNING_ROW || id == LATE_ROW || id >= CUSTOM_BG_ROW && id <= CODE_ROW || partOf(id) >= 0) {
            float top = y + 26 * k + panelLayout.getHeight() + 28 * k, pw = Math.min(width, (1040 * k - top) * 16 / 9);
            if (pw < 200 * k) return;
            final float top0 = top, pw0 = pw;
            int shown = id == NIGHT_ROW ? LiveTheme.styleAt(LiveTheme.EVENING) : id == MORNING_ROW ? LiveTheme.styleAt(LiveTheme.MORNING)
                    : id == LATE_ROW ? LiveTheme.styleAt(LiveTheme.LATE) : LiveTheme.style();
            LiveTheme.asStyle(shown, () -> view.drawStylePreview(c, x, top0, pw0));
        }
    }

    /** At the left of a section: Settings, then the sections; the one open marked, the focus' color when the focus is here. */
    private void drawRail(Canvas c) {
        c.drawText(Ui.tr("Ajustes", "Settings"), RAIL_X * k, 118 * k, heading);
        int marked = marked();
        for (int i = 0; i < SECTION_ROWS.length; i++) {
            float y = (RAIL_TOP + i * RAIL_STEP) * k;
            r.set(RAIL_X * k, y, RAIL_R * k, y + RAIL_H * k);
            boolean on = i == marked;
            if (on) {
                fill.setColor(onRail ? LiveTheme.tile : LiveTheme.surface | 0x05000000);
                float rr = LiveTheme.panelRound(14 * k);
                c.drawRoundRect(r, rr, rr, fill);
            }
            railLabel.setColor(on ? (onRail ? LiveTheme.ink : LiveTheme.pg(WHITE)) : LiveTheme.pg(0xCCFFFFFF));
            c.drawText(ellipsize(sectionName(i), railLabel, r.width() - 44 * k), r.left + 22 * k, r.centerY() + Ui.halfCap(railLabel), railLabel);
        }
    }

    private void drawRows(Canvas c, int n, boolean ink) {
        int rows = visibleRows();
        int first = Math.max(0, (int) Math.floor(scroll.value)), last = Math.min(n, first + rows + 2);
        boolean lockedOff = screen == ROWS && !LiveOptions.hasPin(context());
        for (int i = first; i < last; i++) {
            rowRect(i, r);
            if (screen == ROWS && head(shown()[i])) {       // a group's heading: never focused
                hint.setColor(LiveTheme.pg(0xCCFFFFFF));
                c.drawText(rowLabel(shown()[i]), r.left + 22 * k, r.bottom - 14 * k, hint);
                continue;
            }
            Paint p = ink ? labelOn : label, v = ink ? valueOn : value;
            float base = r.centerY() + Ui.halfCap(p);
            if (screen == ROWS && isShort() && dotted(shown()[i])) {       // not as it first is
                fill.setColor(0xFF64D2FF);
                c.drawCircle(r.left + 10 * k, r.centerY(), 4.5f * k, fill);
            }
            boolean dim = lockedOff && shown()[i] == LOCKED_ROW;
            if (dim && !ink) p.setAlpha(0x66);
            Boolean sw = screen == ROWS ? switchState(shown()[i]) : null;
            float valueW;
            if (sw != null) {
                valueW = drawSwitch(c, r.right - 22 * k, r.centerY(), sw, switchUsable(shown()[i]), ink, 1);
            } else {
                String val = ellipsize(value(i), v, r.width() * 0.6f);
                c.drawText(val, r.right - 22 * k, base, v);
                valueW = v.measureText(val);
            }
            c.drawText(ellipsize(label(i), p, r.width() - 80 * k - valueW), r.left + 22 * k, base, p);
            p.setAlpha(ink ? 255 : 0xCC);
        }
    }

    /** What's hidden changed: the match alerts again without it, once the toggling is over. */
    private final Runnable hideSync = new Runnable() {
        @Override public void run() {
            final Context app = view.getContext().getApplicationContext();
            live.relist();
            new Thread(() -> LiveFollow.sync(app), "hide-sync").start();
        }
    };

    private static String tagsName(int which) {
        return which == 0 ? Ui.tr("Todas", "All") : which == 1 ? Ui.tr("Só ao vivo e novo", "Live and new only") : Ui.tr("Desligado", "Off");
    }

    private static String snoozeName(int minutes) {
        return minutes == 0 ? Ui.tr("Desligado", "Off") : minutes + " min";
    }

    private static String missedName(int how) {
        return how == LiveOptions.MISSED_FETCHES ? Ui.tr("Da reprise, sozinho", "Get from catch-up") : how == LiveOptions.MISSED_OFF ? Ui.tr("Desligado", "Off") : Ui.tr("Perguntar", "Ask");
    }

    private static String limitName(int how) {
        return how == LiveOptions.LIMIT_TELLS ? Ui.tr("Avisar", "Tell me") : how == LiveOptions.LIMIT_OFF ? Ui.tr("Desligado", "Off") : Ui.tr("Perguntar", "Ask");
    }

    private static String recordOffName(int how) {
        return how == LiveOptions.OFF_BLACK ? Ui.tr("Tela preta", "Black screen") : how == LiveOptions.OFF_TURNS_OFF ? Ui.tr("Desligar", "Turn off") : Ui.tr("Perguntar", "Ask");
    }

    private static String catchupNextName(int how) {
        return how == LiveOptions.NEXT_PANEL ? Ui.tr("Painel grande", "Full panel") : how == LiveOptions.NEXT_OFF ? Ui.tr("Desligado", "Off")
                : Ui.tr("Aviso no canto", "Corner card");
    }

    /** On or off, for a row that's a switch; null for the others (they show their value). */
    private Boolean switchState(int id) {
        Context c = context();
        switch (id) {
            case FRAME_RATE_ROW: return LiveOptions.frameRate(c);
            case REWIND_ANY_ROW: return LiveOptions.rewindAny(c);
            case PASSTHROUGH_ROW: return LiveOptions.passthrough(c);
            case TUNNELING_ROW: return LiveOptions.tunneling(c);
            case MERGE_ROW: return LiveOptions.merge(c);
            case GUIDE_START_ROW: return LiveOptions.guideOnStart(c);
            case FULL_GUIDE_ROW: return LiveOptions.fullGuide(c);
            case BREAKS_ROW: return LiveOptions.adBreaks(c);
            case BREAKS_AUTO_ROW: return LiveOptions.adBreaksAuto(c);
            case PREVIEW_CHANNEL_ROW: return LiveOptions.channelPreview(c);
            case TROUBLE_ROW: return LiveOptions.troubleHelp(c);
            case REWIND_INTO_ROW: return LiveOptions.rewindInto(c);
            case SMALL_PIC_ROW: return LiveOptions.smallPicture(c);
            case TUNE_CARD_ROW: return LiveOptions.tuneCard(c);
            case PAST_BUTTONS_ROW: return LiveOptions.pastButtons(c);
            case HIDE_ALL_ROW: return LiveOptions.hideEverywhere(c);
            case REPEATS_ROW: return LiveOptions.workOutRepeats(c);
            case CORRECT_ROW: return LiveOptions.correctTags(c);
            case FIRSTS_ROW: return LiveOptions.premieres(c);
            case BEST_ROW: return LiveOptions.bestChannel(c);
            case WARN_ROW: return LiveOptions.warnSwitch(c);
            case TELL_ROW: return LiveOptions.tellOthers(c);
            case SHORT_ROW: return LiveOptions.shortSettings(c);
            case SUGGEST_ROW: return LiveOptions.suggestFavorites(c);
            case MULTI_FREEZE_ROW: return LiveOptions.multiFreeze(c);
            case MULTI_CHIP_ROW: return LiveOptions.multiviewHardware(c);
            case CLOSE_GAMES_ROW: return LiveOptions.closeGames(c);
            case ALERTS_HOME_ROW: return LiveOptions.alertsOnHome(c);
            case ALERTS_QUIET_ROW: return LiveOptions.alertsQuietRecording(c);
            case MATCH_CENTRE_ROW: return LiveOptions.matchCentre(c);
            case SMART_ROW: return LiveOptions.smartChannels(c);
            case SMART_FOLLOW_ROW: return LiveOptions.smartFollowing(c);
            case SMART_NEW_ROW: return LiveOptions.smartNew(c);
            case KEEP_PAST_ROW: return LiveOptions.keepPast(c);
            case CATCHUP_TABLE_ROW: return LiveOptions.catchupTable(c);
            case MATCH_NAMES_ROW: return LiveOptions.matchNames(c);
            case HD_TWINS_ROW: return LiveOptions.hdTwins(c);
            case AVOID_BAD_ROW: return LiveOptions.avoidBadSources(c);
            case ATTENTION_ROW: return LiveOptions.attention(c);
            case GUIDE_GREY_ROW: return LiveOptions.guideGrey(c);
            case GUIDE_STATUS_ROW: return LiveOptions.guideStatus(c);
            case CLASHES_ROW: return LiveOptions.recordClashes(c);
            case RECORD_DRIVE_ROW: return LiveOptions.recordToDrive(c);
            case BOOT_ROW: return LiveOptions.startOnBoot(c);
            case WAKE_ROW: return LiveOptions.startOnWake(c);
            case PREVIEW_ROW: return LiveOptions.homePreviews(c);
            case REMIND_WATCHING_ROW: return LiveOptions.remindWatching(c);
            case SCORES_ROW: return LiveOptions.scores(c);
            case SPOILER_GUARD_ROW: return LiveOptions.spoilerGuard(c);
            case UP_NEXT_ROW: return LiveOptions.upNextCard(c);
            case GOALS_ROW: return LiveOptions.scores(c) && LiveOptions.goalAlerts(c);
            case MATCH_NEWS_ROW: return LiveOptions.scores(c) && LiveOptions.matchNews(c);
            case RED_CARD_ROW: return LiveOptions.scores(c) && LiveOptions.redCardAlerts(c);
            case CC_ON_ROW: return LiveOptions.subtitles(c);
            case ASK_PROFILE_ROW: return LiveOptions.askProfile(c);
            case PIN_ROW: return LiveOptions.hasPin(c);
            case COUNTRY_ROW: return LiveOptions.countryTags(c);
            case HIDE_NO_GUIDE_ROW: return LiveOptions.hideNoGuide(c);
            case VOICE_ROW: return LiveOptions.voiceChannels(c);
            case VOICE_COMMANDS_ROW: return LiveOptions.voiceCommands(c);
            case RES_BADGE_ROW: return LiveOptions.resolutionBadges(c);
            case STREAM_BADGES_ROW: return LiveOptions.streamBadgePictures(c);
            case BADGE_LOOK_ROW: return LiveOptions.badgesInLook(c);
            case HIGH_CONTRAST_ROW: return LiveOptions.highContrast(c);
            case COMMUNITY_ON_ROW: return LiveOptions.communityDesigns(c);
            case UNRATED_ROW: return LiveOptions.unratedNeedsPin(c);
            default: return null;
        }
    }

    /** A switch that can't change now (goal alerts without live scores) shows faint. */
    private boolean switchUsable(int id) {
        return id != GOALS_ROW && id != MATCH_NEWS_ROW && id != RED_CARD_ROW || LiveOptions.scores(context());
    }

    private final Paint switchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF switchRect = new RectF();
    /** Glassio's switch: its purple when on, faint when off, the white knob at the side it's set to. */
    private static int switchOn() { return 0xFF34C759; }

    /**
     * A switch with its right edge at `right`, centered on `cy`, `scale` of a row's size; returns how wide it is.
     * `ink`: on the focus' plate.
     */
    private float drawSwitch(Canvas c, float right, float cy, boolean on, boolean usable, boolean ink, float scale) {
        float w = 76 * k * scale, h = 44 * k * scale, pad = 6 * k * scale, knob = h - 2 * pad;
        switchRect.set(right - w, cy - h / 2, right, cy + h / 2);
        boolean lightPlate = ink && ((LiveTheme.ink >>> 16 & 255) < 128);     // dark text on the focus: a light plate
        int off = lightPlate ? 0x33000000 : LiveTheme.pg(0x38FFFFFF);
        int track = on ? switchOn() : off;
        if (!usable) track = (track & 0x00FFFFFF) | 0x59000000;
        switchPaint.setStyle(Paint.Style.FILL);
        switchPaint.setColor(track);
        c.drawRoundRect(switchRect, h / 2, h / 2, switchPaint);
        float kx = on ? switchRect.right - pad - knob / 2 : switchRect.left + pad + knob / 2;
        switchPaint.setColor(usable ? 0xFFFFFFFF : 0xB3FFFFFF);
        c.drawCircle(kx, cy, knob / 2, switchPaint);
        if (lightPlate) {        // a fine edge, so the white knob reads on the white plate
            switchPaint.setStyle(Paint.Style.STROKE);
            switchPaint.setStrokeWidth(Math.max(1, 1.2f * k));
            switchPaint.setColor(0x26000000);
            c.drawCircle(kx, cy, knob / 2, switchPaint);
            switchPaint.setStyle(Paint.Style.FILL);
        }
        return w;
    }

    private void rowRect(float i, RectF out) {
        float y = (TOP + (i - scroll.value) * STEP) * k;
        out.set(X * k, y, R * k, y + ROW_H * k);
    }

    private static void grow(RectF rect) {
        float dx = rect.width() * 0.0175f / 2, dy = rect.height() * 0.035f / 2;
        rect.inset(-dx, -dy);
    }

    private String ellipsize(String s, Paint p, float width) {
        fit.set(p);
        return TextUtils.ellipsize(s == null ? "" : s, fit, Math.max(1, width), TextUtils.TruncateAt.END).toString();
    }

    private static int visibleRows() {
        return (int) ((1040 - TOP) / STEP);
    }

    // MARK: - Keys

    /** On the first list, the Search pill (↑ from the first section) has the focus. */
    private boolean onSearch;
    /** The section last left for the column, and its row then. */
    private int leftSection = -1, leftRow;

    /** A key (down) while the settings show. */
    void key(int code) {
        valueCache.clear();
        int n = count();
        if (screen == MAIN) {
            homeKey(code);
            view.invalidate();
            return;
        }
        if (screen == GALLERY) {
            gallery.key(code);
            return;
        }
        if (screen == CHECK) {
            pages.checkKey(code, this::back);
            return;
        }
        if (screen == GUIDE_PAGE) {
            pages.guideKey(code);
            return;
        }
        if (onRail) {
            railKey(code);
            view.invalidate();
            return;
        }
        if (screen == KEYS) {       // a button with no other job here: straight to it
            String slot = code == KeyEvent.KEYCODE_MENU ? "menu" : code == KeyEvent.KEYCODE_PROG_RED ? "red"
                    : code == KeyEvent.KEYCODE_PROG_GREEN ? "green" : code == KeyEvent.KEYCODE_PROG_YELLOW ? "yellow"
                    : code == KeyEvent.KEYCODE_PROG_BLUE ? "blue" : null;
            for (int i = 0; slot != null && i < LiveKeys.SLOTS.length; i++) {
                if (!LiveKeys.SLOTS[i].equals(slot)) continue;
                focus = i;
                aim(false);
                announce();
                view.invalidate();
                return;
            }
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                move(-1);
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                move(1);
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (screen == ROWS && steps()) cycle(-1);
                else if (screen == KEYS) cycleKey(-1);
                else if (screen != MAIN && screen != ORDER) back();      // out to the sections (a list: to its row)
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (screen == ROWS && group(id())) openGroup(id());
                else if (screen == ROWS && steps()) cycle(1);
                else if (screen == KEYS) cycleKey(1);
                else if (screen == BUTTONS) {
                    carrying = !carrying;
                    announce();
                }
                else if (screen == MAIN && n > 0) activate();      // into the section, as its › says
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (n > 0) activate();
                break;
            default:
                break;
        }
        view.invalidate();
    }

    /** The list of sections: ▲ ▼ open the next, ▶ or OK go into its rows. */
    private void railKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                int to = marked() + (code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                if (to < 0 || to >= SECTION_ROWS.length) return;
                openSection(to, 0);
                onRail = true;
                LiveSpeech.say(view, sectionName(to));
                break;
            }
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                onRail = false;
                announce();
                break;
            default:
                break;
        }
    }

    private void openSection(int s, int at) {
        group = 0;
        if (s == KEYS_SECTION) {
            show(KEYS, 0);
        } else {
            section = s;
            show(ROWS, at);
        }
    }

    /** A key on the first screen. */
    private void homeKey(int code) {
        int was = homeFocus;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                homeFocus = LiveSettingsHome.move(homeFocus, 0, -1);
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                homeFocus = LiveSettingsHome.move(homeFocus, 0, 1);
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                homeFocus = LiveSettingsHome.move(homeFocus, -1, 0);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                homeFocus = LiveSettingsHome.move(homeFocus, 1, 0);
                break;
            case KeyEvent.KEYCODE_SEARCH:
                search();
                return;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                homePress();
                return;
            default:
                return;
        }
        if (homeFocus != was) LiveSpeech.say(view, homeFocus == LiveSettingsHome.SEARCH ? Ui.tr("Buscar", "Search")
                : homeFocus >= LiveSettingsHome.FIRST_SECTION ? sectionName(homeFocus - LiveSettingsHome.FIRST_SECTION) : "");
    }

    private void homePress() {
        if (homeFocus == LiveSettingsHome.SEARCH) {
            search();
        } else if (homeFocus == 0) {
            pages.openCheck();
            show(CHECK, 0);
        } else if (homeFocus == 1) {
            pages.openGuide();
            show(GUIDE_PAGE, 0);
        } else {
            int s = homeFocus == 2 ? KEYS_SECTION + 1 : homeFocus - LiveSettingsHome.FIRST_SECTION;
            if (s == DESIGN_SECTION) openGallery(false);
            else openSection(s, s == leftSection && leftRow < rowsOf(s).length ? leftRow : 0);
        }
    }

    /** Back: from a list to the first one (putting down a channel being moved), from the first to the categories. */
    void back() {
        if (screen == ROWS && !onRail && group != 0) {      // out of a group: its row
            int from = group;
            group = 0;
            shownRows = null;
            int at = 0;
            for (int i = 0; i < shown().length; i++) if (shown()[i] == from) at = i;
            show(ROWS, at);
            return;
        }
        if (screen == MAIN || (direct && !onRail && (screen == ROWS || screen == KEYS))) {
            direct = false;
            view.closeSettings();
            return;
        }
        if (screen == GALLERY) {
            if (galleryFromRows) {
                section = DESIGN_SECTION;
                show(ROWS, 0);
            } else {
                show(MAIN, DESIGN_SECTION);
            }
            return;
        }
        if (onRail) {       // from the list of sections: the first screen
            show(MAIN, marked());
            return;
        }
        if (screen == ROWS) {       // from the rows: the list of sections beside them
            leftSection = section;
            leftRow = focus;
            onRail = true;
            view.invalidate();
            return;
        }
        if (screen == CHECK) {
            pages.closeCheck();
            show(MAIN, -1);
            return;
        }
        if (screen == GUIDE_PAGE) {
            show(MAIN, -2);
            return;
        }
        if (screen == KEYS) {
            onRail = true;
            view.invalidate();
            return;
        }
        if (screen == ORDER && carrying) saveOrder();
        int from = screen == HIDDEN ? HIDDEN_ROW : screen == ORDER ? ORDER_ROW
                : screen == SCHEDULE ? (listRecordings ? RECORD_LIST_ROW : SCHEDULE_ROW)
                : screen == SERIES ? (listRecordings ? SERIES_RECORD_ROW : SERIES_ROW) : screen == FOLLOWING ? FOLLOW_ROW
                : screen == SEPARATE ? SEPARATE_ROW : screen == BUTTONS ? PLAYER_BUTTONS_ROW : LOCKED_ROW;
        showRow(from);
    }

    /** The setting row in focus (ROWS). */
    private int id() {
        return screen == ROWS && focus < shown().length ? shown()[focus] : -1;
    }

    /** Whether ← → step the focused setting (the rest open something). */
    private boolean steps() {
        int id = id();
        return id >= 0 && id <= PREVIEW_ROW && id != GUIDE_SOURCE_ROW && id != GUIDE_NOW_ROW || id == REMIND_LEAD_ROW || id == REMIND_AUTO_ROW
                || id == MATCH_NEWS_ROW || id == RED_CARD_ROW || id == RECORD_EARLY_ROW || id == RECORD_LATE_ROW || id == KEEP_DAYS_ROW || id == KEEP_SHOW_ROW || id == HIDE_NO_GUIDE_ROW
                || id == KEEP_PAST_ROW || id == BREAKS_ROW || id == BREAKS_AUTO_ROW || id == PREVIEW_CHANNEL_ROW || id == MULTI_CHIP_ROW || id == MULTI_OK_ROW || id == MULTI_FREEZE_ROW || id == SHORT_ROW || id == SUGGEST_ROW || id >= SNOOZE_ROW && id <= TITLE_ROW && id != PLAYER_BUTTONS_ROW || id == CLOSE_GAMES_ROW || id == ALERTS_HOME_ROW || id == ALERTS_QUIET_ROW || id == MATCH_CENTRE_ROW || id == SMART_ROW || id == SMART_FOLLOW_ROW || id == SMART_NEW_ROW || id == CATCHUP_TABLE_ROW || id == MATCH_NAMES_ROW || id == HD_TWINS_ROW || id == AVOID_BAD_ROW || id == CLASHES_ROW || id == RECORD_DRIVE_ROW
                || id == THEME_ROW || id == STYLE_ROW || id == NIGHT_ROW || id >= CUSTOM_BG_ROW && id <= LATE_ROW || partOf(id) >= 0
                || id == HISTORY_ROW || id == OPACITY_ROW || id == TEXT_SCALE_ROW || id == HIGH_CONTRAST_ROW || id >= CC_ON_ROW && id <= CC_COLOR_ROW || id == HOME_ROW
                || id == AGE_ROW || id == KIDS_LIMIT_ROW || id == KIDS_BEDTIME_ROW || id == KIDS_AGE_ROW || id == MATCH_ROW || id == MATCH_STYLE_ROW || id == REMIND_WATCHING_ROW || id == GUIDE_SIZE_ROW || id == GUIDE_FOCUS_ROW || id == GUIDE_LOGOS_ROW || id == GUIDE_GREY_ROW || id == GUIDE_STATUS_ROW || id == SCORES_ROW || id == SPOILER_GUARD_ROW || id == MOMENTS_TIMING_ROW || id == UP_NEXT_ROW || id == GOALS_ROW
                || id == COUNTRY_ROW || id == VOICE_ROW || id == VOICE_COMMANDS_ROW || id == RES_BADGE_ROW || id == STREAM_BADGES_ROW || id == BADGE_LOOK_ROW || id == GUIDE_SEARCH_ROW || id == GUIDE_PANEL_ROW || id == UNRATED_ROW || id == COMMUNITY_ON_ROW || id == GUIDE_ALIGN_ROW || id == CATCHUP_BAR_ROW || id == CATCHUP_NEXT_ROW || id == RECORD_OFF_ROW || id == LIMIT_ROW || id == ATTENTION_ROW || id == MISSED_ROW || id == PLAYER_LOGO_ROW || id == LOGO_SOURCE_ROW || id == CHANNEL_MARK_ROW;
    }

    /** Setting row `id`, in its section, in focus. */
    private void showRow(int id) {
        for (int s = 0; s < SECTION_ROWS.length; s++) {
            for (int i = 0; i < rowsOf(s).length; i++) {
                if (rowsOf(s)[i] != id) continue;
                section = s;
                group = 0;
                shownRows = null;
                if (isShort() && !in(shown(), id)) {        // in one of its groups, or under More settings
                    group = MORE_ROW;
                    for (int g : SHORT[s]) if (members(g) != null && in(members(g), id)) group = g;
                    shownRows = null;
                }
                int at = 0;
                for (int j = 0; j < shown().length; j++) if (shown()[j] == id) at = j;
                show(ROWS, at);
                return;
            }
        }
        show(MAIN, 0);
    }

    /** ← → (and OK) on a button: what it does next. */
    private void cycleKey(int dir) {
        String slot = LiveKeys.SLOTS[focus];
        int[] actions = LiveKeys.ACTIONS;
        int now = LiveKeys.action(context(), slot), at = 0;
        for (int i = 0; i < actions.length; i++) if (actions[i] == now) at = i;
        LiveKeys.set(context(), slot, actions[(at + dir + actions.length) % actions.length]);
        announce();
        view.invalidate();
    }

    private void move(int dir) {
        int n = count();
        if (n == 0) return;
        int next = Math.max(0, Math.min(n - 1, focus + dir));
        if (screen == ROWS && head(shown()[next])) {        // a heading: the row past it
            next += dir;
            if (next < 0 || next >= n) return;
        }
        if (next == focus) return;
        if (screen == ORDER && carrying) {     // the channel picked up moves with the focus
            List<Xtream.Channel> list = favorites();
            Xtream.Channel ch = list.remove(focus);
            list.add(next, ch);
        }
        if (screen == BUTTONS && carrying) {
            int[] o = LiveOptions.playerOrder(context());
            int b = o[focus];
            o[focus] = o[next];
            o[next] = b;
            LiveOptions.setPlayerOrder(context(), o);
        }
        focus = next;
        aim(false);
        announce();
    }

    private void show(int next, int at) {
        screen = next;
        shownRows = null;       // what's changed since: in the short list
        carrying = false;
        onRail = false;
        panelShown = null;
        frame();
        live.setWindow(wide() ? null : screen == GALLERY ? LiveSettingsGallery.BOX : new float[] {WIN_X, WIN_Y, WIN_W, WIN_H});
        if (next == MAIN) homeFocus = at == -1 ? 0 : at == -2 ? 1 : LiveSettingsHome.FIRST_SECTION + at;
        focus = Math.max(0, Math.min(at, count() - 1));
        if (next == ROWS && focus < count() - 1 && head(shown()[focus])) focus++;
        top = 0;
        aim(true);
        announce();
        view.invalidate();
    }

    private void aim(boolean snap) {
        int rows = visibleRows(), n = count();
        if (focus < top + 1) top = focus - 1;
        else if (focus > top + rows - 2) top = focus - rows + 2;
        top = Math.max(0, Math.min(Math.max(0, n - rows), top));
        row.target = focus;
        scroll.target = top;
        if (snap) {
            row.snap(focus);
            scroll.snap(top);
        }
    }

    /** ← → (and OK) step the row's value: playback ones start the player again with it; sorts re-sort the lists. */
    /**
     * OK on a theme setting: all its choices at once, each with its picture (LiveChooser), instead of stepping through
     * them with ← →. False for the other rows.
     */
    private boolean choose(final Context c, final int id) {
        final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        switch (id) {
            case STYLE_ROW:
            case MORNING_ROW:
            case NIGHT_ROW:
            case LATE_ROW: {
                // The styles; the times of day start with "the same" (the style shown before them then).
                final boolean timed = id != STYLE_ROW;
                final int inherit = id == LATE_ROW ? (LiveTheme.nightStyle() >= 0 ? LiveTheme.nightStyle() : LiveTheme.style()) : LiveTheme.style();
                // In the lists' order (Custom last): place i is LiveTheme.ordered(i), after "the same" for a time of day.
                int n = LiveTheme.STYLES + (timed ? 1 : 0);
                String[] labels = new String[n];
                for (int i = 0; i < n; i++) {
                    int s = timed ? (i == 0 ? -1 : LiveTheme.ordered(i - 1)) : LiveTheme.ordered(i);
                    labels[i] = s < 0 ? (id == LATE_ROW ? Ui.tr("Como à noite", "Like the night") : Ui.tr("O mesmo", "The same"))
                            : LiveTheme.styleName(s);
                }
                int chosen = id == STYLE_ROW ? LiveTheme.style() : id == MORNING_ROW ? LiveTheme.morningStyle()
                        : id == NIGHT_ROW ? LiveTheme.nightStyle() : LiveTheme.lateStyle();
                int now = timed ? (chosen < 0 ? 0 : LiveTheme.placeOf(chosen) + 1) : LiveTheme.placeOf(chosen);
                String[] about = new String[n];
                for (int i = 0; i < n; i++) {
                    int s = timed ? (i == 0 ? -1 : LiveTheme.ordered(i - 1)) : LiveTheme.ordered(i);
                    about[i] = s < 0 ? "" : LiveTheme.styleAbout(s);
                }
                // Three designs a row, big enough to see each one's guide; the rows scroll.
                LiveChooser.show(c, rowLabel(id), labels, about, now, 3, 16 / 9f, (cv, r, i) -> {
                    int s = timed ? (i == 0 ? -1 : LiveTheme.ordered(i - 1)) : LiveTheme.ordered(i);
                    final int shown = s < 0 ? inherit : s;
                    LiveTheme.asStyle(shown, () -> view.drawStylePreview(cv, r.left, r.top, r.width()));
                }, i -> {
                    int s = timed ? (i == 0 ? -1 : LiveTheme.ordered(i - 1)) : LiveTheme.ordered(i);
                    if (id == STYLE_ROW) LiveTheme.setStyle(c, s);
                    else if (id == MORNING_ROW) LiveTheme.setMorning(c, s);
                    else if (id == NIGHT_ROW) LiveTheme.setNight(c, s);
                    else LiveTheme.setLate(c, s);
                    restyled(c);
                });
                return true;
            }
            case CUSTOM_BG_ROW:
            case CUSTOM_FOCUS_ROW:
            case CUSTOM_ROUND_ROW:
            case CUSTOM_LAYOUT_ROW:
            case CUSTOM_INFO_ROW:
            case CUSTOM_FONT_ROW: {
                // Every design for that part, each picture Custom with it: the guide (colors, focus, corners, guide),
                // the info bar over a picture, or a line of the lettering.
                final int part = partOf(id);
                String[] labels = new String[LiveTheme.SOURCES.length];
                for (int i = 0; i < labels.length; i++) labels[i] = LiveTheme.styleName(LiveTheme.SOURCES[i]);
                LiveChooser.show(c, rowLabel(id), labels, LiveTheme.sourceIndex(LiveTheme.customPart(part)), 3, 16 / 9f,
                        (cv, r, i) -> LiveTheme.asCustomPart(part, LiveTheme.SOURCES[i], () -> {
                            if (part == LiveTheme.INFO) LiveTheme.drawInfoSample(cv, r, p);
                            else if (part == LiveTheme.LETTERS) drawLettering(c, cv, r, LiveTheme.SOURCES[i], p);
                            else view.drawStylePreview(cv, r.left, r.top, r.width());
                        }),
                        i -> {
                            LiveTheme.setCustomPart(c, part, LiveTheme.SOURCES[i]);
                            restyled(c);
                        });
                return true;
            }
            case THEME_ROW: {
                if (!ownColor()) return false;      // the message, from cycle
                String[] labels = new String[LiveTheme.COUNT];
                for (int i = 0; i < labels.length; i++) labels[i] = LiveTheme.name(i);
                LiveChooser.show(c, rowLabel(id), labels, LiveTheme.current(), 4, 16 / 9f, (cv, r, i) -> {
                    // A focused tile in that color, among quiet ones, on the background in use.
                    p.setColor(LiveTheme.bg);
                    cv.drawRect(r, p);
                    float u = r.width() / 12, h = r.height() / 5;
                    for (int j = 0; j < 3; j++) {
                        float y = r.top + h * (0.8f + j * 1.3f);
                        int tile = LiveTheme.tileOf(i);
                        int lum = ((tile >> 16) & 255) * 3 + ((tile >> 8) & 255) * 6 + (tile & 255);
                        p.setColor(j == 1 ? tile : LiveTheme.pg(0x1FFFFFFF));
                        cv.drawRoundRect(r.left + u, y, r.right - u, y + h, h / 3, h / 3, p);
                        p.setColor(j == 1 ? (lum > 1700 ? 0xFF1C1C1E : LiveTheme.pg(0xFFF5F5F7)) : LiveTheme.pg(0x99FFFFFF));
                        cv.drawRoundRect(r.left + u * 1.6f, y + h * 0.4f, r.left + u * 6, y + h * 0.6f, h / 10, h / 10, p);
                    }
                }, i -> {
                    LiveTheme.set(c, i);
                    restyled(c);
                });
                return true;
            }
            case CC_SIZE_ROW:
            case CC_STYLE_ROW:
            case CC_COLOR_ROW: {
                // Captions: each choice as a sample line, as it would look over the picture.
                final int n = id == CC_SIZE_ROW ? LiveOptions.CC_SIZES.length : id == CC_COLOR_ROW ? LiveOptions.CC_COLORS.length : LiveOptions.CC_STYLES;
                String[] labels = new String[n];
                int now = id == CC_SIZE_ROW ? LiveOptions.ccSize(c) : id == CC_COLOR_ROW ? LiveOptions.ccColor(c) : LiveOptions.ccStyle(c);
                for (int i = 0; i < n; i++) labels[i] = ccName(id, i);
                LiveChooser.show(c, rowLabel(id), labels, now, Math.min(4, n), 16 / 9f, (cv, r, i) -> {
                    int size = id == CC_SIZE_ROW ? i : LiveOptions.ccSize(c), color = id == CC_COLOR_ROW ? i : LiveOptions.ccColor(c);
                    int style = id == CC_STYLE_ROW ? i : LiveOptions.ccStyle(c);
                    p.setShader(new android.graphics.LinearGradient(0, r.top, 0, r.bottom, 0xFF3A4A5C, 0xFF1A2230, android.graphics.Shader.TileMode.CLAMP));
                    cv.drawRect(r, p);
                    p.setShader(null);
                    float s = r.width() / 1920 * 2.2f;
                    android.text.TextPaint t = new android.text.TextPaint(Ui.text(Ui.medium, LiveOptions.CC_SIZES[size] * s, LiveOptions.CC_COLORS[color]));
                    t.setTextAlign(Paint.Align.CENTER);
                    String sample = Ui.tr("Legendas assim", "Captions like this");
                    float tw = t.measureText(sample), cy = r.bottom - r.height() * 0.28f;
                    if (style == LiveOptions.CC_BAND) {
                        p.setColor(0xB3000000);
                        cv.drawRect(r.left, cy - t.getTextSize(), r.right, cy + t.getTextSize() * 0.4f, p);
                    } else if (style == LiveOptions.CC_BOX) {
                        p.setColor(0xFF000000);
                        cv.drawRect(r.centerX() - tw / 2 - 8 * s, cy - t.getTextSize(), r.centerX() + tw / 2 + 8 * s, cy + t.getTextSize() * 0.4f, p);
                    } else {
                        t.setStyle(Paint.Style.STROKE);
                        t.setStrokeWidth(t.getTextSize() * 0.12f);
                        int keep = t.getColor();
                        t.setColor(0xFF000000);
                        cv.drawText(sample, r.centerX(), cy, t);
                        t.setStyle(Paint.Style.FILL);
                        t.setColor(keep);
                    }
                    cv.drawText(sample, r.centerX(), cy, t);
                }, i -> {
                    int size = LiveOptions.ccSize(c), color = LiveOptions.ccColor(c), style = LiveOptions.ccStyle(c);
                    if (id == CC_SIZE_ROW) size = i; else if (id == CC_COLOR_ROW) color = i; else style = i;
                    LiveOptions.setCaptions(c, size, color, style);
                    view.captionsChanged();
                    announce();
                });
                return true;
            }
            default:
                return words(c, id);
        }
    }

    /** A caption setting's choice `i`, in words. */
    private static String ccName(int id, int i) {
        if (id == CC_SIZE_ROW) return i == 0 ? Ui.tr("Pequeno", "Small") : i == 1 ? Ui.tr("Médio", "Medium") : i == 2 ? Ui.tr("Grande", "Large")
                : Ui.tr("Muito grande", "Extra large");
        if (id == CC_COLOR_ROW) return i == 0 ? Ui.tr("Branco", "White") : i == 1 ? Ui.tr("Amarelo", "Yellow") : Ui.tr("Ciano", "Cyan");
        return i == LiveOptions.CC_BAND ? Ui.tr("Faixa escura", "Dark band") : i == LiveOptions.CC_BOX ? Ui.tr("Caixa preta", "Black box")
                : Ui.tr("Contorno", "Outline");
    }

    /**
     * The settings with a few choices that are words or numbers (the format, the buffer, how often, how many, how
     * long…): all of them as tiles. On/off ones stay a press of OK. False for the rest.
     */
    private boolean words(final Context c, final int id) {
        String[] labels;
        int now;
        final int[] values;
        switch (id) {
            case FORMAT_ROW:
                labels = new String[] {Ui.tr("Automático", "Automatic"), "MPEG-TS", "HLS"};
                now = Math.max(0, java.util.Arrays.asList(FORMATS).indexOf(LiveOptions.format(c)));
                values = null;
                break;
            case BUFFER_ROW:
                labels = new String[] {Ui.tr("Normal", "Normal"), Ui.tr("Grande", "Large"), Ui.tr("Extra grande", "Extra large")};
                now = LiveOptions.buffer(c);
                values = null;
                break;
            case CHANNEL_SORT_ROW:
                labels = new String[] {Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por número", "By number"), Ui.tr("Por nome (A–Z)", "By name (A–Z)")};
                now = LiveOptions.channelSort(c);
                values = null;
                break;
            case CATEGORY_SORT_ROW:
                labels = new String[] {Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por nome (A–Z)", "By name (A–Z)")};
                now = LiveOptions.categorySort(c) == LiveOptions.BY_NAME ? 1 : 0;
                values = null;
                break;
            case REMIND_AUTO_ROW:
                labels = new String[] {Ui.tr("Perguntar", "Ask"), Ui.tr("Mudar de canal sozinho", "Switch automatically")};
                now = LiveOptions.remindAuto(c) ? 1 : 0;
                values = null;
                break;
            case HOME_ROW:
                labels = new String[] {Ui.tr("Último canal", "Last channel"), Ui.tr("Início", "Home")};
                now = LiveOptions.homeOnStart(c) ? 1 : 0;
                values = null;
                break;
            case MATCH_ROW:
                labels = new String[] {Ui.tr("Só ao vivo", "Live events only"), Ui.tr("Todas as exibições", "All airings")};
                now = LiveOptions.followAll(c) ? 1 : 0;
                values = null;
                break;
            case GUIDE_FOCUS_ROW:
                labels = new String[] {Ui.tr("Suave", "Soft"), Ui.tr("Cheio", "Filled")};
                now = LiveOptions.guideSoft(c) ? 0 : 1;
                values = null;
                break;
            case GUIDE_LOGOS_ROW:
                labels = new String[] {Ui.tr("Grandes", "Large"), Ui.tr("Pequenos", "Small")};
                now = LiveOptions.guideBigLogos(c) ? 0 : 1;
                values = null;
                break;
            case GUIDE_SIZE_ROW:
                labels = new String[] {Ui.tr("Confortável", "Comfortable"), Ui.tr("Compacto", "Compact")};
                now = LiveOptions.guideCompact(c) ? 1 : 0;
                values = null;
                break;
            case GUIDE_ALIGN_ROW:
                labels = new String[] {Ui.tr("À esquerda", "Left"), Ui.tr("No centro", "Centered")};
                now = LiveOptions.guideLogosLeft(c) ? 0 : 1;
                values = null;
                break;
            case PLAYER_LOGO_ROW:
                labels = new String[] {Ui.tr("No centro, fixo", "Centered, steady"), Ui.tr("Junto ao texto", "With the text")};
                now = LiveOptions.playerLogoSteady(c) ? 0 : 1;
                values = null;
                break;
            case CATCHUP_BAR_ROW:
                labels = new String[] {Ui.tr("Nova", "New"), Ui.tr("Clássica", "Classic")};
                now = LiveOptions.catchupBar(c) ? 0 : 1;
                values = null;
                break;
            case MULTI_OK_ROW:
                labels = new String[] {Ui.tr("Tela cheia", "Full screen"), Ui.tr("Escolher o canal", "Pick a channel")};
                now = LiveOptions.multiOkFull(c) ? 0 : 1;
                values = null;
                break;
            case MISSED_ROW:
                labels = new String[] {missedName(0), missedName(1), missedName(2)};
                now = LiveOptions.missedShows(c);
                values = null;
                break;
            case LIMIT_ROW:
                labels = new String[] {limitName(0), limitName(1), limitName(2)};
                now = LiveOptions.streamLimit(c);
                values = null;
                break;
            case RECORD_OFF_ROW:
                labels = new String[] {recordOffName(0), recordOffName(1), recordOffName(2)};
                now = LiveOptions.recordOff(c);
                values = null;
                break;
            case CATCHUP_NEXT_ROW:
                labels = new String[] {catchupNextName(0), catchupNextName(1), catchupNextName(2)};
                now = LiveOptions.catchupNext(c);
                values = null;
                break;
            case CHANNEL_MARK_ROW:
                labels = new String[] {channelMarkName(LiveOptions.MARK_LOGO), channelMarkName(LiveOptions.MARK_NUMBER),
                        channelMarkName(LiveOptions.MARK_BOTH)};
                now = LiveOptions.channelMark(c);
                values = null;
                break;
            case LOGO_SOURCE_ROW:
                labels = new String[] {logoSourceName(LiveOptions.LOGOS_PROVIDER), logoSourceName(LiveOptions.LOGOS_GUIDE),
                        logoSourceName(LiveOptions.LOGOS_PUBLIC)};
                now = LiveOptions.logoSource(c);
                values = null;
                break;
            case MATCH_STYLE_ROW:
                labels = new String[] {Ui.tr("Todos os canais", "Every channel"), Ui.tr("Um aviso", "A card")};
                now = LiveOptions.matchCard(c) ? 1 : 0;
                values = null;
                break;
            case GUIDE_HOURS_ROW: values = LiveOptions.GUIDE_HOURS; now = LiveOptions.guideHours(c); labels = null; break;
            case PAST_DAYS_ROW: values = LiveOptions.PAST_DAYS; now = LiveOptions.pastDays(c); labels = null; break;
            case DAYS_AHEAD_ROW: values = LiveOptions.DAYS_AHEAD; now = LiveOptions.daysAhead(c); labels = null; break;
            case GUIDE_SHIFT_ROW: values = LiveOptions.GUIDE_SHIFTS; now = LiveOptions.guideShiftMinutes(c); labels = null; break;
            case REMIND_LEAD_ROW: values = LiveOptions.REMIND_LEAD; now = LiveOptions.remindLead(c); labels = null; break;
            case RECORD_EARLY_ROW: values = LiveOptions.RECORD_EARLY; now = LiveOptions.recordEarly(c); labels = null; break;
            case RECORD_LATE_ROW: values = LiveOptions.RECORD_LATE; now = LiveOptions.recordLate(c); labels = null; break;
            case KEEP_DAYS_ROW: values = LiveOptions.KEEP_DAYS; now = LiveOptions.keepDays(c); labels = null; break;
            case KEEP_SHOW_ROW: values = LiveOptions.KEEP_SHOW; now = LiveOptions.keepPerShow(c); labels = null; break;
            case HISTORY_ROW: values = LiveOptions.HISTORY_MAX; now = LiveOptions.historyMax(c); labels = null; break;
            case OPACITY_ROW: values = LiveOptions.PANEL_OPACITY; now = LiveOptions.panelOpacity(c); labels = null; break;
            case TEXT_SCALE_ROW: values = LiveOptions.TEXT_SCALES; now = LiveOptions.textChoice(c); labels = null; break;
            case AGE_ROW: values = LiveOptions.AGE_LOCKS; now = LiveOptions.ageLock(c); labels = null; break;
            case KIDS_LIMIT_ROW: values = LiveFamily.LIMITS; now = LiveFamily.limit(c); labels = null; break;
            case KIDS_BEDTIME_ROW: values = LiveFamily.BEDTIMES; now = LiveFamily.bedtime(c); labels = null; break;
            case KIDS_AGE_ROW: values = LiveFamily.KIDS_AGES; now = LiveFamily.kidsAge(c); labels = null; break;
            default:
                return false;
        }
        if (values != null) {       // numbers: each one worded as the row words it, the one in use found by value
            labels = new String[values.length];
            int at = 0;
            for (int i = 0; i < values.length; i++) {
                labels[i] = numberName(id, values[i]);
                if (values[i] == now) at = i;
            }
            now = at;
        }
        LiveChooser.showWords(c, rowLabel(id), labels, details(id), now, false, i -> {
            switch (id) {
                case FORMAT_ROW: LiveOptions.setFormat(c, FORMATS[i]); live.playbackChanged(); break;
                case BUFFER_ROW: LiveOptions.setBuffer(c, i); live.playbackChanged(); break;
                case CHANNEL_SORT_ROW: LiveOptions.setChannelSort(c, i); view.sortChanged(); break;
                case CATEGORY_SORT_ROW: LiveOptions.setCategorySort(c, i == 1 ? LiveOptions.BY_NAME : LiveOptions.PROVIDER); view.sortChanged(); break;
                case REMIND_AUTO_ROW: LiveOptions.setRemind(c, LiveOptions.remindLead(c), i == 1); break;
                case HOME_ROW: LiveOptions.setHomeOnStart(c, i == 1); break;
                case MATCH_ROW: setMatchAlerts(c, i == 1); break;
                case MATCH_STYLE_ROW: LiveOptions.setMatchCard(c, i == 1); break;
                case GUIDE_FOCUS_ROW: guideLook(c, "guideSoft", i == 0); break;
                case GUIDE_LOGOS_ROW: guideLook(c, "guideBigLogos", i == 0); break;
                case GUIDE_SIZE_ROW: sizeGuide(c, i == 1); break;
                case GUIDE_ALIGN_ROW: LiveOptions.setGuideLogosLeft(c, i == 0); view.invalidate(); break;
                case PLAYER_LOGO_ROW: LiveOptions.setPlayerLogoSteady(c, i == 0); view.invalidate(); break;
                case CATCHUP_BAR_ROW: LiveOptions.setCatchupBar(c, i == 0); view.invalidate(); break;
                case MULTI_OK_ROW: LiveOptions.setMultiOkFull(c, i == 0); break;
                case MISSED_ROW: LiveOptions.setMissedShows(c, i); break;
                case LIMIT_ROW: LiveOptions.setStreamLimit(c, i); break;
                case RECORD_OFF_ROW: LiveOptions.setRecordOff(c, i); break;
                case CATCHUP_NEXT_ROW: LiveOptions.setCatchupNext(c, i); break;
                case LOGO_SOURCE_ROW: setLogoSource(c, i); break;
                case CHANNEL_MARK_ROW: LiveOptions.setChannelMark(c, i); view.invalidate(); break;
                case GUIDE_HOURS_ROW: LiveOptions.setGuideHours(c, values[i]); break;
                case PAST_DAYS_ROW: LiveOptions.setPastDays(c, values[i]); break;
                case DAYS_AHEAD_ROW: LiveOptions.setDaysAhead(c, values[i]); break;
                case GUIDE_SHIFT_ROW: shiftGuide(c, values[i]); break;
                case REMIND_LEAD_ROW:
                    LiveOptions.setRemind(c, values[i], LiveOptions.remindAuto(c));
                    LiveSchedule.armAll(c);
                    break;
                case RECORD_EARLY_ROW:
                    LiveOptions.setRecordPadding(c, values[i], LiveOptions.recordLate(c));
                    LiveSchedule.armAll(c);     // the recordings set: their alarms that much earlier
                    break;
                case RECORD_LATE_ROW: LiveOptions.setRecordPadding(c, LiveOptions.recordEarly(c), values[i]); break;
                case KEEP_DAYS_ROW: LiveOptions.setKeepDays(c, values[i]); break;
                case KEEP_SHOW_ROW: LiveOptions.setKeepPerShow(c, values[i]); break;
                case HISTORY_ROW:
                    LiveOptions.setHistoryMax(c, values[i]);
                    Xtream.trimRecent(c);
                    view.historyChanged();
                    break;
                case OPACITY_ROW:
                    LiveOptions.setPanelOpacity(c, values[i]);
                    opacity = LiveOptions.panelOpacity(c);
                    break;
                case TEXT_SCALE_ROW: textScale(values[i]); return;
                case KIDS_LIMIT_ROW: { final int v = values[i]; family(() -> LiveFamily.setLimit(context(), v)); return; }
                case KIDS_BEDTIME_ROW: { final int v = values[i]; family(() -> LiveFamily.setBedtime(context(), v)); return; }
                case KIDS_AGE_ROW: { final int v = values[i]; family(() -> LiveFamily.setKidsAge(context(), v)); return; }
                default: {      // AGE_ROW: a lock needs the parents' PIN; set one first when there's none
                    final int age = values[i];
                    if (age > 0 && !LiveOptions.hasPin(c)) {
                        view.askNewPin(() -> {
                            LiveOptions.setAgeLock(context(), age);
                            announce();
                            view.invalidate();
                        });
                        return;
                    }
                    LiveOptions.setAgeLock(c, age);
                    break;
                }
            }
            announce();
            view.invalidate();
        });
        return true;
    }

    /** What each choice of a words setting does (null when the names say it all). */
    private static String[] details(int id) {
        switch (id) {
            case FORMAT_ROW: return new String[] {Ui.tr("O que o seu provedor prefere", "What your provider prefers"),
                    Ui.tr("Estável, funciona com quase todos", "Steady, works with most providers"),
                    Ui.tr("Ajusta-se à internet; alguns canais demoram mais", "Adapts to your internet; some channels start slower")};
            case BUFFER_ROW: return new String[] {Ui.tr("Começa mais rápido", "Starts fastest"),
                    Ui.tr("Mais estável numa internet lenta", "Steadier on slow internet"),
                    Ui.tr("O mais estável; alguns segundos a mais para começar", "Steadiest; a few seconds slower to start")};
            case CHANNEL_SORT_ROW: return new String[] {Ui.tr("Como o provedor lista", "As your provider lists them"),
                    "1, 2, 3…", Ui.tr("De A a Z", "A to Z")};
            case CATEGORY_SORT_ROW: return new String[] {Ui.tr("Como o provedor lista", "As your provider lists them"), Ui.tr("De A a Z; o mesmo nome, pelo país", "A to Z; the same name by country")};
            case REMIND_AUTO_ROW: return new String[] {Ui.tr("Um aviso pergunta antes de mudar de canal", "A card asks before changing channel"),
                    Ui.tr("Muda de canal sozinho quando começa", "Changes channel by itself when it starts")};
            case MATCH_ROW: return new String[] {Ui.tr("Um lembrete quando o jogo passa ao vivo", "A reminder when the game is on live"),
                    Ui.tr("Também nas reprises e destaques", "For replays and highlights too")};
            case GUIDE_FOCUS_ROW: return new String[] {Ui.tr("Mais claro, com um contorno", "Lighter, with an outline"), Ui.tr("A ficha inteira na cor do tema", "The whole tile in the theme's color")};
            case GUIDE_LOGOS_ROW: return new String[] {Ui.tr("O nome ao lado, em duas linhas", "The name beside it, on two lines"), Ui.tr("O nome numa linha", "The name on one line")};
            case GUIDE_SIZE_ROW: return new String[] {Ui.tr("Linhas maiores, fáceis de ler de longe", "Bigger rows, easy to read from afar"),
                    Ui.tr("Linhas menores: mais canais na tela", "Smaller rows: more channels on screen")};
            case GUIDE_ALIGN_ROW: return new String[] {Ui.tr("Logos e nomes alinhados à esquerda da coluna", "Logos and names lined up at the column's left"),
                    Ui.tr("Logos e nomes no meio da coluna", "Logos and names in the middle of the column")};
            case PLAYER_LOGO_ROW: return new String[] {Ui.tr("Sempre no mesmo lugar, centrado", "Always in the same place, centered"),
                    Ui.tr("Centrado no título e na sinopse ao lado", "Centered on the title and synopsis beside it")};
            case CATCHUP_BAR_ROW: return new String[] {Ui.tr("O tempo visto e o que falta, Começar do início e Próximo programa", "Time gone and left, Start over and Next show"),
                    Ui.tr("Os botões de pular e as horas, como antes", "The skip buttons and clock times, as before")};
            case MULTI_OK_ROW: return new String[] {Ui.tr("Voltar fecha a Multivisão", "Back closes Multiview"), Ui.tr("Voltar abre em tela cheia", "Back opens it full screen")};
            case MISSED_ROW: return new String[] {Ui.tr("Oferece na página Gravações", "Offers it on the Recordings page"),
                    Ui.tr("Grava da reprise quando há um canal livre", "Records it from catch-up when there's a stream"),
                    Ui.tr("Não oferece", "Doesn't offer it")};
            case LIMIT_ROW: return new String[] {Ui.tr("Pergunta o que fazer", "Asks what gives way"),
                    Ui.tr("Um aviso curto, e segue", "A short notice, then it goes ahead"),
                    Ui.tr("Segue sem avisar", "Goes ahead without a word")};
            case RECORD_OFF_ROW: return new String[] {Ui.tr("A TV volta a ligar e pergunta; em 8 segundos, tela preta", "The TV comes back on and asks; black after 8 seconds"),
                    Ui.tr("Preta na hora; a TV desliga quando a gravação termina", "Black at once; the TV turns off when the recording ends"),
                    Ui.tr("A gravação pode parar", "The recording may stop")};
            case CATCHUP_NEXT_ROW: return new String[] {Ui.tr("Nos últimos 10 segundos, sem cobrir a imagem", "In the last 10 seconds, without covering the picture"),
                    Ui.tr("No fim, na parte de baixo da tela", "At the end, across the bottom of the screen"),
                    Ui.tr("No fim, o canal ao vivo", "At the end, the channel live")};
            case LOGO_SOURCE_ROW: return new String[] {Ui.tr("Os logos que o seu provedor manda", "The logos your provider sends"),
                    Ui.tr("Os do guia completo (XMLTV), quando ligado", "The full guide's (XMLTV), when it's on"),
                    Ui.tr("iptv-org: nítidos, pelo nome e país do canal; baixa uns 14 MB por semana",
                            "iptv-org: sharp, found by the channel's name and country; fetches about 14 MB a week")};
            case MATCH_STYLE_ROW: return new String[] {Ui.tr("Um painel com cada canal que mostra o jogo agora, para escolher",
                    "A panel with each channel showing the match now, to pick one"),
                    Ui.tr("Um aviso com o canal do jogo, como os lembretes", "A card with the match's channel, as reminders are")};
            case HOME_ROW: return new String[] {Ui.tr("Abre no que você assistia por último", "Opens on what you watched last"),
                    Ui.tr("Abre na página Início da TV ao vivo", "Opens on Live TV's Home page")};
            default: return null;
        }
    }

    /** A number setting's value `v` in words, as its row shows it. */
    private static String numberName(int id, int v) {
        switch (id) {
            case GUIDE_HOURS_ROW: return v + " h";
            case PAST_DAYS_ROW: return v == 0 ? Ui.tr("Nenhum", "None") : v + " " + (v == 1 ? Ui.tr("dia", "day") : Ui.tr("dias", "days"));
            case DAYS_AHEAD_ROW: return v + " " + (v == 1 ? Ui.tr("dia", "day") : Ui.tr("dias", "days"));
            case GUIDE_SHIFT_ROW: return LiveOptions.shiftName(v);
            case REMIND_LEAD_ROW: return v == 0 ? Ui.tr("Na hora", "As it starts") : v + " min";
            case RECORD_EARLY_ROW: return v == 0 ? Ui.tr("Na hora", "On time") : v + Ui.tr(" min antes", " min early");
            case RECORD_LATE_ROW: return v == 0 ? Ui.tr("Até o fim", "Until the end") : v + Ui.tr(" min depois", " min after");
            case KEEP_DAYS_ROW: return v == 0 ? Ui.tr("Desligado", "Off") : v + " " + Ui.tr("dias", "days");
            case KEEP_SHOW_ROW: return v == 0 ? Ui.tr("Todas", "All") : String.valueOf(v);
            case OPACITY_ROW: return v >= 100 ? Ui.tr("Sólido", "Solid") : v + "%";
            case TEXT_SCALE_ROW: return v <= 0 ? Ui.tr("Como no Glassio", "Like Glassio") : v >= 130 ? Ui.tr("Maior", "Larger") : v >= 115 ? Ui.tr("Grande", "Large") : Ui.tr("Normal", "Normal");
            case AGE_ROW: return v <= 0 ? Ui.tr("Desligado", "Off") : v + "+";
            case KIDS_LIMIT_ROW:
                if (v <= 0) return Ui.tr("Sem limite", "No limit");
                return v < 60 ? v + " min" : v % 60 == 0 ? v / 60 + " h" : v / 60 + " h " + v % 60 + " min";
            case KIDS_BEDTIME_ROW: {
                if (v <= 0) return Ui.tr("Desligado", "Off");
                java.util.Calendar at = java.util.Calendar.getInstance();
                at.set(java.util.Calendar.HOUR_OF_DAY, v);
                at.set(java.util.Calendar.MINUTE, 0);
                return Ui.time(at.getTimeInMillis());
            }
            case KIDS_AGE_ROW: return v <= 0 ? Ui.tr("Como o perfil principal", "As the main lock") : v + "+";
            default: return String.valueOf(v);
        }
    }

    /** A theme choice made: lettering, layout and colors again, and the row reads it out. */
    private void restyled(Context c) {
        LiveTheme.applyFonts(c);
        view.restyle();
        announce();
    }

    /**
     * Search: a few letters, then the settings whose name (or section's) has them; one goes straight there, several
     * are listed ("Section  ›  Setting") to pick from.
     */
    private void search() {
        final Context c = context();
        LiveNamePad.ask(c, Ui.tr("Buscar nos ajustes", "Search settings"), "", typed -> {
            String q = Xtream.fold(typed);
            if (q.isEmpty()) return;
            final List<Integer> ids = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (int s = 0; s < SECTION_ROWS.length; s++) {
                String group = "";
                for (int id : rowsOf(s)) {
                    if (head(id)) group = rowLabel(id);
                    if (id == RESET_ROW || head(id) || ids.contains(id)) continue;
                    String label = rowLabel(id);
                    if (!LiveSettingsHome.found(q, label, sectionName(s), group)) continue;
                    ids.add(id);
                    names.add(sectionName(s) + "  ›  " + label);
                }
            }
            if (ids.isEmpty()) {
                view.flash(Ui.tr("Nenhum ajuste com esse nome", "No setting by that name"));
                return;
            }
            onSearch = false;
            if (ids.size() == 1) {
                showRow(ids.get(0));
                view.invalidate();
                return;
            }
            LiveSheet.menu(c).asList()
                    .setTitle(Ui.tr("Ajustes encontrados", "Settings found"))
                    .setItems(names.toArray(new String[0]), (d, which) -> {
                        showRow(ids.get(which));
                        view.invalidate();
                    })
                    .show();
        });
    }

    /** Reset this section: asked first, then its settings as they first were. */
    /**
     * A new guide offset: the channels' saved guides (moved by the old one) are dropped and fetched again, and the
     * guide redrawn. Reminders and recordings already set keep their times.
     */
    /** Compact or comfortable rows: the layout again, at once. */
    private static String channelMarkName(int mark) {
        return mark == LiveOptions.MARK_NUMBER ? Ui.tr("Número", "Number")
                : mark == LiveOptions.MARK_BOTH ? Ui.tr("Logo e número", "Logo and number") : Ui.tr("Logo", "Logo");
    }

    private static String logoSourceName(int source) {
        switch (source) {
            case LiveOptions.LOGOS_GUIDE: return Ui.tr("Guia (EPG)", "TV guide (EPG)");
            case LiveOptions.LOGOS_PUBLIC: return Ui.tr("Base pública", "Public database");
            default: return Ui.tr("Provedor", "Provider");
        }
    }

    /** Channel logos from `source` from now on, the list's at once (the public database's a moment later). */
    private void setLogoSource(Context c, int source) {
        LiveOptions.setLogoSource(c, source);
        live.logoSourceChanged();
        if (source == LiveOptions.LOGOS_PUBLIC) view.flash(Ui.tr("Buscando os logos da base pública…", "Fetching the public database's logos…"));
    }

    private void guideLook(Context c, String which, boolean on) {
        LiveOptions.setGuideLook(c, which, on);
        view.restyle();
    }

    private void sizeGuide(Context c, boolean compact) {
        LiveOptions.setGuideCompact(c, compact);
        LiveView.compact = compact;
        view.restyle();
    }

    private void shiftGuide(Context c, int minutes) {
        LiveOptions.setGuideShift(c, minutes);
        Xtream.clearGuides(c);
        view.guideReplaced();
    }

    private void askReset(final Context c, final int s) {
        LiveSheet.menu(c)
                .setTitle(sectionName(s))
                .setMessage(Ui.tr("Os ajustes desta seção voltam a como eram. O PIN, as contas e as listas ficam.",
                        "This section's settings go back to how they first were. Your PIN, accounts and lists stay."))
                .setIcons("history", "close")
                .setItems(new String[] {Ui.tr("Voltar ao padrão", "Reset"), Ui.tr("Cancelar", "Cancel")}, (d, which) -> {
                    if (which != 0) return;
                    reset(c, s);
                    view.flash(Ui.tr("Seção de volta ao padrão", "Section reset"));
                    view.invalidate();
                })
                .show();
    }

    private void reset(Context c, int s) {
        switch (s) {
            case 0:     // Playback
                LiveOptions.forget(c, "format", "buffer", "liveReserve", "rewindAny", "frameRate", "passthrough", "audioLanguage", "tunneling", "merge");
                live.playbackChanged();
                live.relist();
                LiveOptions.forget(c, "playerButtons", "okOnBar", "streamLine", "streamDetails", "titleScroll", "troubleHelp", "playerStays", "playerOrder", "rewindInto", "catchUpSpeed", "smallPicture", "tuneCard", "pastButtons");
                LiveOptions.forget(c, "multiOkFull", "multiFreeze", "catchupBar", "catchupNext", "homeOnStart", "ccSize", "ccColor", "ccStyle");
                LiveOptions.setStartOnBoot(c, false);
                LiveOptions.setStartOnWake(c, false);
                LiveOptions.setHomePreviews(c, true);
                live.setSubtitlesOn(false);
                view.captionsChanged();
                break;
            case 1:     // Channels and categories
                LiveOptions.forget(c, "channelSort", "categorySort", "suggestFavorites");
                LiveOptions.setCountryTags(c, true);
                LiveOptions.setVoiceChannels(c, true);
                LiveOptions.setResolutionBadges(c, true);
                if (LiveOptions.logoSource(c) != LiveOptions.LOGOS_PROVIDER) setLogoSource(c, LiveOptions.LOGOS_PROVIDER);
                view.sortChanged();
                break;
            case 2:     // Guide
                LiveOptions.forget(c, "guideHours", "pastDays", "fullGuide", "daysAhead", "guideOnStart", "guideLogosLeft", "guideSoft", "guideBigLogos", "guideGrey", "guideStatus", "guideTags", "workOutRepeats", "correctTags", "premieres");
                view.restyle();
                if (LiveOptions.guideShiftMinutes(c) != 0) shiftGuide(c, 0);
                if (LiveOptions.guideCompact(c)) sizeGuide(c, false);
                view.guideReplaced();
                break;
            case DESIGN_SECTION:
                LiveTheme.resetAll(c);
                LiveOptions.forget(c, "panelOpacity", "playerLogoSteady", "shortSettings");
                opacity = LiveOptions.panelOpacity(c);
                LiveTheme.applyFonts(c);
                view.restyle();
                break;
            case REMINDERS_SECTION:
                LiveOptions.setRemind(c, 1, false);
                setMatchAlerts(c, false);
                LiveOptions.setMatchCard(c, false);
                LiveOptions.setRemindWatching(c, false);
                LiveOptions.setScores(c, true);
                LiveOptions.setGoalAlerts(c, true);
                LiveSchedule.armAll(c);
                break;
            case RECORDINGS_SECTION:     // the recordings' times (never the recordings)
                LiveOptions.setRecordPadding(c, 0, 2);
                LiveOptions.forget(c, "recordOff", "streamLimit", "attention", "missedShows");
                LiveSchedule.armAll(c);
                break;
            case PARENTAL_SECTION:     // the age lock and the profiles' options (never the PIN)
                LiveOptions.forget(c, "ageLock", "askProfile", "historyMax");
                view.historyChanged();
                break;
            default:
                break;
        }
    }

    /** Stream health: the channels with the most trouble this week (OK watches one), and Clear. */
    private void healthList(final Context c) {
        final List<LiveHealth.Entry> list = LiveHealth.week(c);
        if (list.isEmpty()) {
            view.flash(Ui.tr("Nenhum canal com problemas nos últimos 7 dias", "No channel had trouble in the last 7 days"));
            return;
        }
        int n = Math.min(10, list.size());
        String[] items = new String[n + 1], icons = new String[n + 1];
        for (int i = 0; i < n; i++) {
            LiveHealth.Entry e = list.get(i);
            items[i] = e.name + "  —  " + LiveHealth.describe(e);
            icons[i] = "play";
        }
        items[n] = Ui.tr("Limpar a lista", "Clear the list");
        icons[n] = "delete";
        LiveSheet.menu(c)
                .asList()
                .setTitle(Ui.tr("Saúde dos canais", "Stream health"))
                .setMessage(Ui.tr("Últimos 7 dias, os com mais problemas primeiro. OK assiste ao canal.",
                        "The last 7 days, the most trouble first. OK watches the channel."))
                .setIcons(icons)
                .setItems(items, (d, which) -> {
                    if (which == n) {
                        LiveHealth.clear(c);
                        view.flash(Ui.tr("Lista limpa", "List cleared"));
                        view.invalidate();
                        return;
                    }
                    Xtream.Lineup l = view.lineup();
                    Xtream.Channel ch = l == null ? null : l.find(list.get(which).id);
                    if (ch == null) {
                        view.flash(Ui.tr("Esse canal não está mais na lista", "That channel isn't in the list any more"));
                        return;
                    }
                    view.closeSettings();
                    live.play(ch);
                })
                .show();
    }

    private void cycle(int dir) {
        Context c = context();
        int focus = id();
        switch (focus) {
            case FRAME_RATE_ROW: LiveOptions.setFrameRate(c, !LiveOptions.frameRate(c)); live.playbackChanged(); announce(); return;
            case REWIND_ANY_ROW: LiveOptions.setRewindAny(c, !LiveOptions.rewindAny(c)); live.playbackChanged(); announce(); return;
            case PASSTHROUGH_ROW: LiveOptions.setPassthrough(c, !LiveOptions.passthrough(c)); live.playbackChanged(); announce(); return;
            case AUDIO_LANG_ROW:
                if (!LiveOptions.audioLanguage(c).isEmpty()) {
                    live.clearAudioLanguage();
                    announce();
                }
                return;
            case TUNNELING_ROW: LiveOptions.setTunneling(c, !LiveOptions.tunneling(c)); live.playbackChanged(); announce(); return;
            case MERGE_ROW: LiveOptions.setMerge(c, !LiveOptions.merge(c)); live.relist(); announce(); return;
            case COUNTRY_ROW: LiveOptions.setCountryTags(c, !LiveOptions.countryTags(c)); view.invalidate(); announce(); return;
            case HIDE_NO_GUIDE_ROW: LiveOptions.setHideNoGuide(c, !LiveOptions.hideNoGuide(c)); live.relist(); announce(); return;
            case BREAKS_ROW: LiveOptions.setAdBreaks(c, !LiveOptions.adBreaks(c)); announce(); return;
            case BREAKS_AUTO_ROW: LiveOptions.setAdBreaksAuto(c, !LiveOptions.adBreaksAuto(c)); announce(); return;
            case PREVIEW_CHANNEL_ROW: LiveOptions.setChannelPreview(c, !LiveOptions.channelPreview(c)); announce(); return;
            case MULTI_OK_ROW: LiveOptions.setMultiOkFull(c, !LiveOptions.multiOkFull(c)); announce(); return;
            case OK_OPENS_ROW: LiveOptions.setFlagOption(c, "okOnBar", !LiveOptions.okOnBar(c)); announce(); return;
            case STREAM_LINE_ROW: LiveOptions.setStreamDetails(c, (LiveOptions.streamDetails(c) + dir + 3) % 3); announce(); return;
            case TITLE_ROW: LiveOptions.setFlagOption(c, "titleScroll", LiveOptions.titleLines(c)); announce(); return;
            case TROUBLE_ROW: LiveOptions.setFlagOption(c, "troubleHelp", !LiveOptions.troubleHelp(c)); announce(); return;
            case REWIND_INTO_ROW: LiveOptions.setFlagOption(c, "rewindInto", !LiveOptions.rewindInto(c)); announce(); return;
            case SMALL_PIC_ROW: LiveOptions.setFlagOption(c, "smallPicture", !LiveOptions.smallPicture(c)); announce(); return;
            case TUNE_CARD_ROW: LiveOptions.setFlagOption(c, "tuneCard", !LiveOptions.tuneCard(c)); announce(); return;
            case PAST_BUTTONS_ROW: LiveOptions.setFlagOption(c, "pastButtons", !LiveOptions.pastButtons(c)); announce(); return;
            case SPEED_ROW: LiveOptions.setCatchUpSpeed(c, (LiveOptions.catchUpSpeed(c) + dir + 3) % 3); announce(); return;
            case RESERVE_ROW: LiveOptions.setLiveReserve(c, LiveOptions.step(LiveOptions.RESERVES, LiveOptions.liveReserve(c), dir)); announce(); return;
            case PLAYER_STAYS_ROW: LiveOptions.setPlayerStays(c, LiveOptions.step(LiveOptions.STAYS, LiveOptions.playerStays(c), dir)); announce(); return;
            case HIDE_ALL_ROW:
                LiveOptions.setFlagOption(c, "hideEverywhere", !LiveOptions.hideEverywhere(c));
                live.relist();
                announce();
                return;
            case TAGS_ROW: LiveOptions.setGuideTags(c, (LiveOptions.guideTags(c) + dir + 3) % 3); view.restyle(); announce(); return;
            case REPEATS_ROW: LiveOptions.setFlagOption(c, "workOutRepeats", !LiveOptions.workOutRepeats(c)); view.guideReplaced(); announce(); return;
            case CORRECT_ROW: LiveOptions.setFlagOption(c, "correctTags", !LiveOptions.correctTags(c)); view.guideReplaced(); announce(); return;
            case FIRSTS_ROW: LiveOptions.setFlagOption(c, "premieres", !LiveOptions.premieres(c)); view.guideReplaced(); announce(); return;
            case SNOOZE_ROW: LiveOptions.setSnooze(c, LiveOptions.step(LiveOptions.SNOOZE, LiveOptions.snooze(c), dir)); announce(); return;
            case BEST_ROW: LiveOptions.setFlagOption(c, "bestChannel", !LiveOptions.bestChannel(c)); announce(); return;
            case WARN_ROW: LiveOptions.setFlagOption(c, "warnSwitch", !LiveOptions.warnSwitch(c)); announce(); return;
            case TELL_ROW:
                LiveOptions.setFlagOption(c, "tellOthers", !LiveOptions.tellOthers(c));
                LivePlaylists.armOthers(c);
                announce();
                return;
            case SHORT_ROW:
                LiveOptions.setShortSettings(c, !LiveOptions.shortSettings(c));
                showRow(SHORT_ROW);
                return;
            case SUGGEST_ROW: LiveOptions.setSuggestFavorites(c, !LiveOptions.suggestFavorites(c)); announce(); return;
            case MULTI_FREEZE_ROW: LiveOptions.setMultiFreeze(c, !LiveOptions.multiFreeze(c)); announce(); return;
            case MULTI_CHIP_ROW: LiveOptions.setMultiviewHardware(c, !LiveOptions.multiviewHardware(c)); announce(); return;
            case CLOSE_GAMES_ROW: LiveOptions.setCloseGames(c, !LiveOptions.closeGames(c)); announce(); return;
            case ALERTS_HOME_ROW: LiveOptions.setAlertsOnHome(c, !LiveOptions.alertsOnHome(c)); announce(); return;
            case ALERTS_QUIET_ROW: LiveOptions.setAlertsQuietRecording(c, !LiveOptions.alertsQuietRecording(c)); announce(); return;
            case MATCH_CENTRE_ROW: LiveOptions.setMatchCentre(c, !LiveOptions.matchCentre(c)); announce(); return;
            case SMART_ROW: LiveOptions.setSmartChannels(c, !LiveOptions.smartChannels(c)); live.relist(); announce(); return;
            case SMART_FOLLOW_ROW: LiveOptions.setSmartFollowing(c, !LiveOptions.smartFollowing(c)); live.relist(); announce(); return;
            case SMART_NEW_ROW: LiveOptions.setSmartNew(c, !LiveOptions.smartNew(c)); live.relist(); announce(); return;
            case KEEP_PAST_ROW: LiveOptions.setKeepPast(c, !LiveOptions.keepPast(c)); announce(); return;
            case CATCHUP_TABLE_ROW: LiveOptions.setCatchupTable(c, !LiveOptions.catchupTable(c)); announce(); return;
            case MATCH_NAMES_ROW: LiveOptions.setMatchNames(c, !LiveOptions.matchNames(c)); live.relist(); announce(); return;
            case HD_TWINS_ROW: LiveOptions.setHdTwins(c, !LiveOptions.hdTwins(c)); live.relist(); announce(); return;
            case AVOID_BAD_ROW: LiveOptions.setAvoidBadSources(c, !LiveOptions.avoidBadSources(c)); announce(); return;
            case CLASHES_ROW: LiveOptions.setRecordClashes(c, !LiveOptions.recordClashes(c)); announce(); return;
            case RECORD_DRIVE_ROW:
                if (!LiveRecordings.hasDrive(c)) {
                    view.flash(Ui.tr("Nenhum drive USB conectado", "No USB drive plugged in"));
                    return;
                }
                LiveOptions.setRecordToDrive(c, !LiveOptions.recordToDrive(c));
                announce();
                return;
            case KEEP_DAYS_ROW: LiveOptions.setKeepDays(c, LiveOptions.step(LiveOptions.KEEP_DAYS, LiveOptions.keepDays(c), dir)); announce(); return;
            case KEEP_SHOW_ROW: LiveOptions.setKeepPerShow(c, LiveOptions.step(LiveOptions.KEEP_SHOW, LiveOptions.keepPerShow(c), dir)); announce(); return;
            case GUIDE_ALIGN_ROW: LiveOptions.setGuideLogosLeft(c, !LiveOptions.guideLogosLeft(c)); view.invalidate(); announce(); return;
            case CATCHUP_BAR_ROW: LiveOptions.setCatchupBar(c, !LiveOptions.catchupBar(c)); view.invalidate(); announce(); return;
            case ATTENTION_ROW: LiveOptions.setAttention(c, !LiveOptions.attention(c)); announce(); return;
            case MISSED_ROW: LiveOptions.setMissedShows(c, Math.floorMod(LiveOptions.missedShows(c) + dir, 3)); announce(); return;
            case LIMIT_ROW: LiveOptions.setStreamLimit(c, Math.floorMod(LiveOptions.streamLimit(c) + dir, 3)); announce(); return;
            case RECORD_OFF_ROW: LiveOptions.setRecordOff(c, Math.floorMod(LiveOptions.recordOff(c) + dir, 3)); announce(); return;
            case CATCHUP_NEXT_ROW: LiveOptions.setCatchupNext(c, Math.floorMod(LiveOptions.catchupNext(c) + dir, 3)); announce(); return;
            case PLAYER_LOGO_ROW: LiveOptions.setPlayerLogoSteady(c, !LiveOptions.playerLogoSteady(c)); view.invalidate(); announce(); return;
            case LOGO_SOURCE_ROW: setLogoSource(c, (LiveOptions.logoSource(c) + dir + 3) % 3); announce(); return;
            case CHANNEL_MARK_ROW: LiveOptions.setChannelMark(c, (LiveOptions.channelMark(c) + dir + 3) % 3); view.invalidate(); announce(); return;
            case VOICE_ROW: LiveOptions.setVoiceChannels(c, !LiveOptions.voiceChannels(c)); announce(); return;
            case VOICE_COMMANDS_ROW: LiveOptions.setVoiceCommands(c, !LiveOptions.voiceCommands(c)); announce(); return;
            case RES_BADGE_ROW: LiveOptions.setResolutionBadges(c, !LiveOptions.resolutionBadges(c)); view.invalidate(); announce(); return;
            case STREAM_BADGES_ROW: LiveOptions.setStreamBadgePictures(c, !LiveOptions.streamBadgePictures(c)); view.invalidate(); announce(); return;
            case BADGE_LOOK_ROW: LiveOptions.setBadgesInLook(c, !LiveOptions.badgesInLook(c)); view.invalidate(); announce(); return;
            case GUIDE_PANEL_ROW: LiveOptions.setGuidePanel(c, !LiveOptions.guidePanel(c)); announce(); return;
            case GUIDE_SEARCH_ROW: LiveOptions.setGuideSearchFull(c, !LiveOptions.guideSearchFull(c)); announce(); return;
            case COMMUNITY_ON_ROW: LiveOptions.setCommunityDesigns(c, !LiveOptions.communityDesigns(c)); announce(); return;
            case UNRATED_ROW: {
                final boolean on = !LiveOptions.unratedNeedsPin(c);
                family(() -> LiveOptions.setUnratedNeedsPin(context(), on));
                return;
            }
            case RECORD_EARLY_ROW:
                LiveOptions.setRecordPadding(c, LiveOptions.step(LiveOptions.RECORD_EARLY, LiveOptions.recordEarly(c), dir), LiveOptions.recordLate(c));
                LiveSchedule.armAll(c);
                announce();
                return;
            case RECORD_LATE_ROW:
                LiveOptions.setRecordPadding(c, LiveOptions.recordEarly(c), LiveOptions.step(LiveOptions.RECORD_LATE, LiveOptions.recordLate(c), dir));
                announce();
                return;
            case REMIND_LEAD_ROW:
                LiveOptions.setRemind(c, LiveOptions.step(LiveOptions.REMIND_LEAD, LiveOptions.remindLead(c), dir), LiveOptions.remindAuto(c));
                LiveSchedule.armAll(c);      // the alarms move with it
                announce();
                return;
            case REMIND_AUTO_ROW: LiveOptions.setRemind(c, LiveOptions.remindLead(c), !LiveOptions.remindAuto(c)); announce(); return;
            case HISTORY_ROW:
                LiveOptions.setHistoryMax(c, LiveOptions.step(LiveOptions.HISTORY_MAX, LiveOptions.historyMax(c), dir));
                Xtream.trimRecent(c);
                view.historyChanged();
                announce();
                return;
            case CC_ON_ROW:
                live.setSubtitlesOn(!LiveOptions.subtitles(c));
                announce();
                return;
            case CC_SIZE_ROW:
            case CC_STYLE_ROW:
            case CC_COLOR_ROW: {
                int size = LiveOptions.ccSize(c), color = LiveOptions.ccColor(c), style = LiveOptions.ccStyle(c);
                if (focus == CC_SIZE_ROW) size = (size + dir + LiveOptions.CC_SIZES.length) % LiveOptions.CC_SIZES.length;
                else if (focus == CC_COLOR_ROW) color = (color + dir + LiveOptions.CC_COLORS.length) % LiveOptions.CC_COLORS.length;
                else style = (style + dir + LiveOptions.CC_STYLES) % LiveOptions.CC_STYLES;
                LiveOptions.setCaptions(c, size, color, style);
                view.captionsChanged();
                announce();
                return;
            }
            case TEXT_SCALE_ROW: textScale(LiveOptions.step(LiveOptions.TEXT_SCALES, LiveOptions.textChoice(c), dir)); return;
            case HIGH_CONTRAST_ROW: {
                boolean on = !LiveOptions.highContrast(c);
                LiveOptions.setHighContrast(c, on);
                LiveTheme.contrast(on);
                view.themeChanged();
                view.restyle();
                announce();
                return;
            }
            case OPACITY_ROW:
                LiveOptions.setPanelOpacity(c, LiveOptions.step(LiveOptions.PANEL_OPACITY, LiveOptions.panelOpacity(c), dir));
                opacity = LiveOptions.panelOpacity(c);
                announce();
                return;
            case THEME_ROW:
                if (!ownColor()) {
                    view.flash(Ui.tr("Escolha o design Glassio, ou o foco do Glassio no Personalizado, para escolher uma cor",
                            "Pick the Glassio design, or Glassio's focus in Custom, to choose a color"));
                    return;
                }
                LiveTheme.set(c, (LiveTheme.current() + dir + LiveTheme.COUNT) % LiveTheme.COUNT);
                view.restyle();
                announce();
                return;
            case STYLE_ROW:
                LiveTheme.setStyle(c, LiveTheme.step(LiveTheme.style(), dir, false));
                LiveTheme.applyFonts(c);
                view.restyle();
                announce();
                return;
            case CUSTOM_BG_ROW:
            case CUSTOM_FOCUS_ROW:
            case CUSTOM_ROUND_ROW:
            case CUSTOM_LAYOUT_ROW:
            case CUSTOM_INFO_ROW:
            case CUSTOM_FONT_ROW: {     // the next design for that part, in the lists' order, round
                int part = partOf(focus), n = LiveTheme.SOURCES.length;
                LiveTheme.setCustomPart(c, part, LiveTheme.SOURCES[(LiveTheme.sourceIndex(LiveTheme.customPart(part)) + dir + n) % n]);
                restyled(c);
                return;
            }
            case MORNING_ROW: {
                LiveTheme.setMorning(c, LiveTheme.step(LiveTheme.morningStyle(), dir, true));
                LiveTheme.applyFonts(c);
                view.restyle();
                announce();
                return;
            }
            case LATE_ROW: {
                LiveTheme.setLate(c, LiveTheme.step(LiveTheme.lateStyle(), dir, true));
                LiveTheme.applyFonts(c);
                view.restyle();
                announce();
                return;
            }
            case NIGHT_ROW: {       // the same, or one of the designs in the lists' order, round
                LiveTheme.setNight(c, LiveTheme.step(LiveTheme.nightStyle(), dir, true));
                LiveTheme.applyFonts(c);
                view.restyle();
                announce();
                return;
            }
            case GUIDE_HOURS_ROW: LiveOptions.setGuideHours(c, LiveOptions.step(LiveOptions.GUIDE_HOURS, LiveOptions.guideHours(c), dir)); announce(); return;
            case PAST_DAYS_ROW: LiveOptions.setPastDays(c, LiveOptions.step(LiveOptions.PAST_DAYS, LiveOptions.pastDays(c), dir)); announce(); return;
            case GUIDE_START_ROW: LiveOptions.setGuideOnStart(c, !LiveOptions.guideOnStart(c)); announce(); return;
            case FULL_GUIDE_ROW:
                LiveOptions.setFullGuide(c, !LiveOptions.fullGuide(c));
                if (LiveOptions.fullGuide(c)) live.updateGuide(false);
                view.guideReplaced();
                announce();
                return;
            case DAYS_AHEAD_ROW: LiveOptions.setDaysAhead(c, LiveOptions.step(LiveOptions.DAYS_AHEAD, LiveOptions.daysAhead(c), dir)); announce(); return;
            case GUIDE_SHIFT_ROW: shiftGuide(c, LiveOptions.step(LiveOptions.GUIDE_SHIFTS, LiveOptions.guideShiftMinutes(c), dir)); announce(); return;
            case BOOT_ROW: LiveOptions.setStartOnBoot(c, !LiveOptions.startOnBoot(c)); announce(); return;
            case WAKE_ROW: LiveOptions.setStartOnWake(c, !LiveOptions.startOnWake(c)); announce(); return;
            case HOME_ROW: LiveOptions.setHomeOnStart(c, !LiveOptions.homeOnStart(c)); announce(); return;
            case MATCH_ROW: setMatchAlerts(c, !LiveOptions.followAll(c)); announce(); return;
            case MATCH_STYLE_ROW: LiveOptions.setMatchCard(c, !LiveOptions.matchCard(c)); announce(); return;
            case GUIDE_FOCUS_ROW: guideLook(c, "guideSoft", !LiveOptions.guideSoft(c)); announce(); return;
            case GUIDE_LOGOS_ROW: guideLook(c, "guideBigLogos", !LiveOptions.guideBigLogos(c)); announce(); return;
            case GUIDE_GREY_ROW: guideLook(c, "guideGrey", !LiveOptions.guideGrey(c)); announce(); return;
            case GUIDE_STATUS_ROW: guideLook(c, "guideStatus", !LiveOptions.guideStatus(c)); announce(); return;
            case GUIDE_SIZE_ROW: sizeGuide(c, !LiveOptions.guideCompact(c)); announce(); return;
            case REMIND_WATCHING_ROW: LiveOptions.setRemindWatching(c, !LiveOptions.remindWatching(c)); announce(); return;
            case SCORES_ROW: LiveOptions.setScores(c, !LiveOptions.scores(c)); announce(); return;
            case SPOILER_GUARD_ROW: LiveOptions.setSpoilerGuard(c, !LiveOptions.spoilerGuard(c)); announce(); return;
            case MOMENTS_TIMING_ROW:
                LiveOptions.setMomentsShift(c, LiveOptions.step(LiveOptions.MOMENTS_SHIFT, LiveOptions.momentsShift(c), dir));
                announce();
                return;
            case UP_NEXT_ROW: LiveOptions.setUpNextCard(c, !LiveOptions.upNextCard(c)); announce(); return;
            case GOALS_ROW:
                if (LiveOptions.scores(c)) LiveOptions.setGoalAlerts(c, !LiveOptions.goalAlerts(c));
                announce();
                return;
            case MATCH_NEWS_ROW:
                if (LiveOptions.scores(c)) LiveOptions.setMatchNews(c, !LiveOptions.matchNews(c));
                announce();
                return;
            case RED_CARD_ROW:
                if (LiveOptions.scores(c)) LiveOptions.setRedCardAlerts(c, !LiveOptions.redCardAlerts(c));
                announce();
                return;
            case KIDS_LIMIT_ROW: { final int v = LiveOptions.step(LiveFamily.LIMITS, LiveFamily.limit(c), dir); family(() -> LiveFamily.setLimit(context(), v)); return; }
            case KIDS_BEDTIME_ROW: { final int v = LiveOptions.step(LiveFamily.BEDTIMES, LiveFamily.bedtime(c), dir); family(() -> LiveFamily.setBedtime(context(), v)); return; }
            case KIDS_AGE_ROW: { final int v = LiveOptions.step(LiveFamily.KIDS_AGES, LiveFamily.kidsAge(c), dir); family(() -> LiveFamily.setKidsAge(context(), v)); return; }
            case AGE_ROW: {
                final int age = LiveOptions.step(LiveOptions.AGE_LOCKS, LiveOptions.ageLock(c), dir);
                if (age > 0 && !LiveOptions.hasPin(c)) {     // the lock needs a PIN: one now
                    view.askNewPin(() -> {
                        LiveOptions.setAgeLock(context(), age);
                        announce();
                        view.invalidate();
                    });
                    return;
                }
                LiveOptions.setAgeLock(c, age);
                if (age > 0 && !LiveOptions.fullGuide(c)) view.flash(Ui.tr("As classificações vêm do guia completo: ligue-o em Guia.",
                        "Ratings come from the full guide: turn it on in Guide."));
                announce();
                return;
            }
            case PREVIEW_ROW: LiveOptions.setHomePreviews(c, !LiveOptions.homePreviews(c)); announce(); return;
            default: break;
        }
        if (focus == CHANNEL_SORT_ROW) {
            LiveOptions.setChannelSort(c, (LiveOptions.channelSort(c) + dir + 3) % 3);
            view.sortChanged();
            announce();
            return;
        }
        if (focus == CATEGORY_SORT_ROW) {
            boolean byName = LiveOptions.categorySort(c) == LiveOptions.BY_NAME;
            LiveOptions.setCategorySort(c, byName ? LiveOptions.PROVIDER : LiveOptions.BY_NAME);
            view.sortChanged();
            announce();
            return;
        }
        if (focus == FORMAT_ROW) {
            int at = java.util.Arrays.asList(FORMATS).indexOf(LiveOptions.format(c));
            LiveOptions.setFormat(c, FORMATS[(Math.max(0, at) + dir + FORMATS.length) % FORMATS.length]);
        } else {
            LiveOptions.setBuffer(c, (LiveOptions.buffer(c) + dir + 3) % 3);
        }
        live.playbackChanged();
        announce();
    }

    /** Into a group, or More settings. */
    private void openGroup(int id) {
        group = id;
        show(ROWS, 0);
    }

    private void activate() {
        Context c = context();
        if (screen == ROWS && group(id())) {
            openGroup(id());
            return;
        }
        if (id() == STYLE_ROW) {
            openGallery(true);
            return;
        }
        if (screen == ROWS && choose(c, id())) return;
        if (screen == FOLLOWING) {      // stop following it
            String term = following.get(focus);
            LiveFollow.remove(c, term);
            view.flash(Ui.tr("Deixou de seguir ", "Not following ") + term);
            following = LiveFollow.all(c);
            if (following.isEmpty()) showRow(FOLLOW_ROW);
            else show(FOLLOWING, Math.min(focus, following.size() - 1));
            return;
        }
        if (screen == SERIES) {     // stop it
            LiveSeries.remove(c, series.get(focus));
            view.flash(Ui.tr("Série parada", "Series stopped"));
            series = series(c, listRecordings);
            if (series.isEmpty()) showRow(listRecordings ? SERIES_RECORD_ROW : SERIES_ROW);
            else show(SERIES, Math.min(focus, series.size() - 1));
            return;
        }
        if (screen == SCHEDULE) {       // cancel it
            LiveSchedule.Item it = scheduled.get(focus);
            LiveSchedule.cancel(c, it.key());
            view.flash(LiveSchedule.reminder(it) ? Ui.tr("Lembrete cancelado", "Reminder cancelled")
                    : Ui.tr("Gravação cancelada", "Recording cancelled"));
            scheduled = scheduled(c, listRecordings);
            if (scheduled.isEmpty()) showRow(listRecordings ? RECORD_LIST_ROW : SCHEDULE_ROW);
            else show(SCHEDULE, Math.min(focus, scheduled.size() - 1));
            return;
        }
        if (screen == SEPARATE) {       // merged again
            String[] e = separate.get(focus);
            LiveOptions.setSeparate(c, e[0], e[1], false);
            view.flash(Ui.tr("Juntado de novo", "Merged again") + ": " + e[1]);
            live.relist();
            separate = LiveOptions.separate(c);
            if (separate.isEmpty()) showRow(SEPARATE_ROW);
            else show(SEPARATE, Math.min(focus, separate.size() - 1));
            return;
        }
        if (screen == BUTTONS) {
            if (carrying) carrying = false;
            else LiveOptions.setPlayerButtons(c, LiveOptions.playerButtons(c) ^ 1 << LiveOptions.playerOrder(c)[focus]);
            view.invalidate();
            announce();
            return;
        }
        if (screen == HIDDEN) {
            Xtream.Category cat = view.providerCategories().get(focus);
            LiveOptions.setHidden(c, cat.id, !LiveOptions.hidden(c).contains(cat.id));
            view.hiddenChanged();
            view.removeCallbacks(hideSync);
            view.postDelayed(hideSync, 4000);
            announce();
            return;
        }
        if (screen == LOCKED) {
            Xtream.Category cat = view.providerCategories().get(focus);
            LiveOptions.setLocked(c, cat.id, !LiveOptions.locked(c).contains(cat.id));
            view.invalidate();
            announce();
            return;
        }
        if (screen == ORDER) {
            if (carrying) saveOrder();
            carrying = !carrying;
            announce();
            return;
        }
        if (screen == KEYS) {
            cycleKey(1);
            return;
        }
        switch (id()) {
            case CHECK_ROW:
                pages.openCheck();
                show(CHECK, 0);
                break;
            case GUIDE_PAGE_ROW:
                pages.openGuide();
                show(GUIDE_PAGE, 0);
                break;
            case FORMAT_ROW:
            case BUFFER_ROW:
            case FRAME_RATE_ROW:
            case REWIND_ANY_ROW:
            case PASSTHROUGH_ROW:
            case AUDIO_LANG_ROW:
            case TUNNELING_ROW:
            case MERGE_ROW:
            case CHANNEL_SORT_ROW:
            case CATEGORY_SORT_ROW:
            case COUNTRY_ROW:
            case HIDE_NO_GUIDE_ROW:
            case KEEP_PAST_ROW:
            case BREAKS_ROW:
            case BREAKS_AUTO_ROW:
            case PREVIEW_CHANNEL_ROW:
            case MULTI_CHIP_ROW:
            case CLOSE_GAMES_ROW:
            case ALERTS_HOME_ROW:
            case ALERTS_QUIET_ROW:
            case MATCH_CENTRE_ROW:
            case SMART_ROW:
            case SMART_FOLLOW_ROW:
            case SMART_NEW_ROW:
            case CATCHUP_TABLE_ROW:
            case MATCH_NAMES_ROW:
            case HD_TWINS_ROW:
            case AVOID_BAD_ROW:
            case CLASHES_ROW:
            case RECORD_DRIVE_ROW:
            case VOICE_ROW:
            case VOICE_COMMANDS_ROW:
            case RES_BADGE_ROW:
            case STREAM_BADGES_ROW:
            case BADGE_LOOK_ROW:
            case GUIDE_SEARCH_ROW:
            case GUIDE_PANEL_ROW:
            case HIGH_CONTRAST_ROW:
            case UNRATED_ROW:
            case COMMUNITY_ON_ROW:
            case GUIDE_ALIGN_ROW:
            case CATCHUP_BAR_ROW:
            case CATCHUP_NEXT_ROW:
            case RECORD_OFF_ROW:
            case LIMIT_ROW:
            case ATTENTION_ROW:
            case MISSED_ROW:
            case MULTI_OK_ROW:
            case MULTI_FREEZE_ROW:
            case SHORT_ROW:
            case SUGGEST_ROW:
            case OK_OPENS_ROW:
            case STREAM_LINE_ROW:
            case TROUBLE_ROW:
            case REWIND_INTO_ROW:
            case SMALL_PIC_ROW:
            case TUNE_CARD_ROW:
            case PAST_BUTTONS_ROW:
            case SPEED_ROW:
            case RESERVE_ROW:
            case TITLE_ROW:
            case PLAYER_STAYS_ROW:
            case HIDE_ALL_ROW:
            case TAGS_ROW:
            case REPEATS_ROW:
            case CORRECT_ROW:
            case FIRSTS_ROW:
            case SNOOZE_ROW:
            case BEST_ROW:
            case WARN_ROW:
            case TELL_ROW:
            case PLAYER_LOGO_ROW:
            case LOGO_SOURCE_ROW:
            case CHANNEL_MARK_ROW:
            case GUIDE_HOURS_ROW:
            case PAST_DAYS_ROW:
            case GUIDE_START_ROW:
            case FULL_GUIDE_ROW:
            case DAYS_AHEAD_ROW:
            case GUIDE_SHIFT_ROW:
            case BOOT_ROW:
            case WAKE_ROW:
            case HOME_ROW:
            case MATCH_ROW:
            case MATCH_STYLE_ROW:
            case REMIND_WATCHING_ROW:
            case SCORES_ROW:
            case SPOILER_GUARD_ROW:
            case MOMENTS_TIMING_ROW:
            case UP_NEXT_ROW:
            case GOALS_ROW:
            case MATCH_NEWS_ROW:
            case RED_CARD_ROW:
            case GUIDE_SIZE_ROW:
            case GUIDE_FOCUS_ROW:
            case GUIDE_LOGOS_ROW:
            case GUIDE_GREY_ROW:
            case GUIDE_STATUS_ROW:
            case AGE_ROW:
            case KIDS_LIMIT_ROW:
            case KIDS_BEDTIME_ROW:
            case KIDS_AGE_ROW:
            case PREVIEW_ROW:
            case REMIND_LEAD_ROW:
            case RECORD_EARLY_ROW:
            case RECORD_LATE_ROW:
            case KEEP_DAYS_ROW:
            case KEEP_SHOW_ROW:
            case REMIND_AUTO_ROW:
            case THEME_ROW:
            case STYLE_ROW:
            case NIGHT_ROW:
            case CUSTOM_BG_ROW:
            case CUSTOM_FOCUS_ROW:
            case CUSTOM_ROUND_ROW:
            case CUSTOM_LAYOUT_ROW:
            case CUSTOM_INFO_ROW:
            case CUSTOM_FONT_ROW:
            case MORNING_ROW:
            case LATE_ROW:
            case OPACITY_ROW:
            case TEXT_SCALE_ROW:
            case HISTORY_ROW:
            case CC_ON_ROW:
            case CC_SIZE_ROW:
            case CC_STYLE_ROW:
            case CC_COLOR_ROW:
                cycle(1);
                break;
            case SMART_ADD_ROW:
                askSmart();
                return;
            case GUIDE_SOURCE_ROW:
                guideSources(false);
                return;
            case GUIDE_NOW_ROW:
                if (!LiveOptions.fullGuide(c)) view.flash(Ui.tr("Primeiro ligue o guia completo.", "Turn on the full guide first."));
                else if (!XmltvStore.running()) live.updateGuide(true);
                break;
            case FOLLOW_ROW:
                following = LiveFollow.all(c);
                if (following.isEmpty()) view.flash(Ui.tr("Nada seguido: busque um time ou programa e escolha Seguir.",
                        "Nothing followed yet: search for a team or a show and pick Follow."));
                else show(FOLLOWING, 0);
                break;
            case SERIES_ROW:
            case SERIES_RECORD_ROW:
                listRecordings = id() == SERIES_RECORD_ROW;
                series = series(c, listRecordings);
                if (series.isEmpty()) view.flash(Ui.tr("Nenhuma série: OK num programa futuro no guia → Todos os episódios…",
                        "No series yet: OK on a later show in the guide → Every episode…"));
                else show(SERIES, 0);
                break;
            case SCHEDULE_ROW:
            case RECORD_LIST_ROW:
                listRecordings = id() == RECORD_LIST_ROW;
                if (!listRecordings) {
                    new LiveRemindersPage(c, view).show();
                    break;
                }
                scheduled = scheduled(c, listRecordings);
                if (scheduled.isEmpty()) view.flash(Ui.tr("Nada marcado: segure OK num programa do guia.", "Nothing set: hold OK on a show in the guide."));
                else show(SCHEDULE, 0);
                break;
            case RECORDINGS_ROW:
                view.openRecordings();
                break;
            case SEPARATE_ROW:
                separate = LiveOptions.separate(c);
                if (!LiveOptions.merge(c)) view.flash(Ui.tr("Primeiro ligue Juntar canais parecidos.", "Turn on Merge similar channels first."));
                else if (separate.isEmpty()) view.flash(Ui.tr("Nenhum: segure OK num canal juntado no guia.", "None: hold OK on a merged channel in the guide."));
                else show(SEPARATE, 0);
                break;
            case LOCK_ADULT_ROW:
                lockAdult();
                break;
            case PLAYER_BUTTONS_ROW:
                show(BUTTONS, 0);
                break;
            case HIDDEN_ROW:
                show(HIDDEN, 0);
                break;
            case HAND_GUIDES_ROW:
                if (LiveChannelEdits.guided(c).isEmpty()) {
                    view.flash(Ui.tr("Nenhum guia escolhido à mão", "No guides chosen by hand"));
                    break;
                }
                LiveSheet.menu(c)
                        .setTitle(Ui.tr("Todos automáticos de novo?", "All automatic again?"))
                        .setIcons("history", "close")
                        .setItems(new String[] {Ui.tr("Sim, automáticos", "Yes, automatic"), Ui.tr("Cancelar", "Cancel")}, (d, which) -> {
                            if (which != 0) return;
                            LiveChannelEdits.clearGuides(c);
                            live.relistAndGuide(false);
                            view.flash(Ui.tr("Guias automáticos de novo", "Guides automatic again"));
                            view.invalidate();
                        })
                        .show();
                break;
            case CLEAR_HISTORY_ROW:
                if (Xtream.recent(c).isEmpty()) {
                    view.flash(Ui.tr("O Histórico já está vazio", "History is already empty"));
                    break;
                }
                LiveSheet.menu(c)
                        .setTitle(Ui.tr("Limpar o Histórico?", "Clear History?"))
                        .setIcons("delete", "close")
                        .setItems(new String[] {Ui.tr("Limpar", "Clear"), Ui.tr("Cancelar", "Cancel")}, (d, which) -> {
                            if (which != 0) return;
                            Xtream.clearRecent(c);
                            view.historyChanged();
                            view.flash(Ui.tr("Histórico limpo", "History cleared"));
                        })
                        .show();
                break;
            case EXPORT_ROW: {
                if (!LiveBackup.available()) break;
                final List<Xtream.Channel> favs = new ArrayList<>(favorites());
                new Thread(() -> {
                    String msg;
                    try {
                        LiveBackup.exportAll(c, favs);
                        msg = Ui.tr("Backup salvo em Downloads", "Backup saved to Downloads") + ": " + LiveBackup.FULL;
                    } catch (IOException | RuntimeException e) {
                        AppLog.w("live: backup: " + e.getMessage());
                        msg = Ui.tr("Não deu para fazer o backup", "Couldn't make the backup");
                    }
                    final String m = msg;
                    view.post(() -> view.flash(m));
                }, "backup").start();
                break;
            }
            case IMPORT_ROW: {
                Xtream.Lineup l = view.lineup();
                if (!LiveBackup.available() || l == null || l.categories.size() < 2) break;
                final List<Xtream.Channel> all = new ArrayList<>(l.every());
                LiveSheet.menu(c)
                        .setTitle(Ui.tr("Restaurar o backup?", "Restore the backup?"))
                        .setMessage(Ui.tr("Os ajustes, favoritos, perfis e lembretes de agora dão lugar aos do backup.",
                                "Your settings, favorites, profiles and reminders now are replaced by the backup's."))
                        .setIcons("history", "close")
                        .setItems(new String[] {Ui.tr("Restaurar", "Restore"), Ui.tr("Cancelar", "Cancel")}, (d, which) -> {
                            if (which != 0) return;
                            new Thread(() -> {
                                boolean ok;
                                try {
                                    ok = LiveBackup.restoreAll(c, all);
                                } catch (IOException | RuntimeException e) {
                                    AppLog.w("live: restore: " + e.getMessage());
                                    ok = false;
                                }
                                final boolean done = ok;
                                view.post(() -> {
                                    if (!done) {
                                        view.flash(Ui.tr("Nenhum backup em Downloads", "No backup in Downloads"));
                                        return;
                                    }
                                    view.flash(Ui.tr("Backup restaurado", "Backup restored"));
                                    live.restored();
                                });
                            }, "restore").start();
                        })
                        .show();
                break;
            }
            case ORDER_ROW:
                if (favorites().isEmpty()) view.flash(Ui.tr("Nenhum favorito ainda: segure OK num programa do guia.",
                        "No favorites yet: hold OK on a show in the guide."));
                else show(ORDER, 0);
                break;
            case PIN_ROW:
                if (!LiveOptions.hasPin(c)) {
                    view.askNewPin(() -> {
                        live.unlock();
                        view.flash(Ui.tr("PIN ligado", "PIN on"));
                    });
                } else {
                    view.askPin(this::pinChoices, null);
                }
                break;
            case LOCKED_ROW:
                if (!LiveOptions.hasPin(c)) view.flash(Ui.tr("Primeiro ligue o PIN dos pais.", "Turn on the parental PIN first."));
                else if (live.isUnlocked()) show(LOCKED, 0);
                else view.askPin(() -> { live.unlock(); show(LOCKED, 0); }, null);
                break;
            case HEALTH_ROW: {
                healthList(c);
                break;
            }
            case RESET_ROW:
                askReset(c, section);
                break;
            case SAVE_DESIGN_ROW: {
                if (LiveTheme.style() != LiveTheme.CUSTOM) {
                    view.flash(Ui.tr("Escolha Personalizado (ou um código de design) primeiro", "Choose Custom (or a design code) first"));
                    break;
                }
                final String code = LiveTheme.code();
                LiveNamePad.ask(c, Ui.tr("Nome do design", "Name this design"), "", name -> {
                    if (LiveDesigns.keep(c, name, code)) view.flash(Ui.tr("Guardado em Meus designs", "Kept in My designs"));
                    else view.flash(Ui.tr("Meus designs está cheio (20): apague um", "My designs is full (20): delete one"));
                    view.invalidate();
                });
                break;
            }
            case MY_DESIGNS_ROW: myDesigns(); break;
            case COMMUNITY_ROW: communityDesigns(); break;
            case CODE_ROW:      // another TV's design, by its code
                LivePinPad.askNumber(c, Ui.tr("Código do design", "Design code"), Ui.tr("Os 8 números de outra TV", "The 8 digits from another TV"), typed -> {
                    if (!LiveTheme.useCode(c, typed)) return false;
                    LiveTheme.applyFonts(c);
                    view.restyle();
                    showRow(CODE_ROW);      // Custom's rows came in above it: the focus stays on it
                    view.flash(Ui.tr("Design da outra TV aplicado", "The other TV's design is on"));
                    return true;
                });
                break;
            case SUBSCRIPTION_ROW: {
                view.flash(Ui.tr("Perguntando ao provedor…", "Asking your provider…"));
                final Context app = c.getApplicationContext();
                new Thread(() -> {
                    Xtream.Account a = Xtream.account(app);
                    view.post(() -> {
                        view.flash(a == null ? Ui.tr("O provedor não respondeu", "Your provider didn't answer") : Ui.tr("Assinatura atualizada", "Subscription checked"));
                        view.invalidate();
                    });
                }, "account").start();
                break;
            }
            case PROFILES_ROW:
                view.closeSettings();
                view.openProfiles();
                break;
            case ASK_PROFILE_ROW:
                LiveOptions.setAskProfile(c, !LiveOptions.askProfile(c));
                announce();
                break;
            case PLAYLISTS_ROW:
                new LivePlaylistsPage(c, view, live).show();
                break;
            case ADD_PLAYLIST_ROW:
                view.closeSettings();
                live.addPlaylist();
                break;
            default:
                // With a PIN, signing out asks for it too (otherwise it'd be a way around the lock).
                if (LiveOptions.hasPin(c) && !live.isUnlocked()) view.askPin(() -> { live.unlock(); view.confirmSignOut(); }, null);
                else view.confirmSignOut();
                break;
        }
    }

    /** Match alerts set: the followed reminders made again for it (off the screen's thread). */
    private void setMatchAlerts(Context c, boolean all) {
        if (all == LiveOptions.followAll(c)) return;
        LiveOptions.setFollowAll(c, all);
        final Context app = c.getApplicationContext();
        new Thread(() -> LiveFollow.redo(app), "follow-redo").start();
    }

    private static String onOff(boolean on) {
        return on ? Ui.tr("Ligado", "On") : Ui.tr("Desligado", "Off");
    }

    /** A Smart channel of your own: the words it looks for, which also name it. */
    private void askSmart() {
        final Context c = context();
        LiveNamePad.ask(c, Ui.tr("Canal inteligente", "Smart channel"), "", name -> {
            if (name.trim().isEmpty()) return;
            LiveSmart.add(c, name);
            live.relist();
            view.flash(Ui.tr("Adicionado: ", "Added: ") + name.trim());
        });
    }

    /** Test hook: the Guide sources menu. */
    void testGuideSources() {
        guideSources(false);
    }

    /** The row's value: what's on ("Provider + 2 links"). */
    private static String guideSourcesValue(Context c) {
        boolean provider = LiveGuideSources.provider(c);
        int on = 0;
        for (LiveGuideSources.Link l : LiveGuideSources.links(c)) if (l.on) on++;
        String links = on == 0 ? "" : on + " " + (on == 1 ? Ui.tr("link", "link") : Ui.tr("links", "links"));
        if (provider && on > 0) return Ui.tr("Provedor", "Provider") + " + " + links;
        if (provider) return Ui.tr("Provedor", "Provider");
        return on > 0 ? links : Ui.tr("Nenhuma", "None");
    }

    /**
     * Guide sources: the provider's guide on or off, your links (each with how its last update went), and Add a link….
     * Leaving it with something changed fetches the full guide again.
     */
    private void guideSources(boolean changed) {
        final Context c = context();
        final List<LiveGuideSources.Link> links = LiveGuideSources.links(c);
        final int n = links.size();
        CharSequence[] items = new CharSequence[n + 2];
        String[] icons = new String[n + 2];
        String provider = Xtream.xmltvUrl(c), providerStatus = provider == null || provider.isEmpty() ? "" : LiveGuideSources.status(c, provider);
        items[0] = Ui.tr("Guia do provedor", "Provider's guide") + " · "
                + (LiveGuideSources.provider(c) ? Ui.tr("Ligado", "On") : Ui.tr("Desligado", "Off"))
                + (providerStatus.isEmpty() ? "" : " · " + providerStatus);
        icons[0] = "toggle";
        for (int i = 0; i < n; i++) {
            LiveGuideSources.Link l = links.get(i);
            String status = LiveGuideSources.status(c, l.url);
            items[i + 1] = (i + 1) + ". " + LiveGuideSources.site(l.url) + " · " + (l.on ? Ui.tr("Ligado", "On") : Ui.tr("Desligado", "Off"))
                    + (status.isEmpty() ? "" : " · " + status);
            icons[i + 1] = "guide";
        }
        items[n + 1] = Ui.tr("Adicionar um link…", "Add a link…");
        icons[n + 1] = "add";
        LiveSheet.menu(c).asList()
                .setTitle(Ui.tr("Fontes do guia", "Guide sources"))
                .setIcons(icons)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        LiveGuideSources.setProvider(c, !LiveGuideSources.provider(c));
                        guideSources(true);
                    } else if (which == n + 1) {
                        askGuideLink(changed);
                    } else {
                        guideLink(links, which - 1, changed);
                    }
                    view.invalidate();
                })
                .setOnCancelListener(d -> {
                    if (changed) refetchGuide();
                    view.invalidate();
                })
                .show();
    }

    /** One link: on or off, up, down, or remove. */
    private void guideLink(List<LiveGuideSources.Link> links, int i, boolean changed) {
        final Context c = context();
        final LiveGuideSources.Link l = links.get(i);
        List<CharSequence> items = new ArrayList<>();
        List<String> icons = new ArrayList<>();
        final List<Integer> acts = new ArrayList<>();
        items.add(l.on ? Ui.tr("Desligar", "Turn off") : Ui.tr("Ligar", "Turn on"));
        icons.add("toggle");
        acts.add(0);
        if (i > 0) {
            items.add(Ui.tr("Subir", "Move up"));
            icons.add("swap");
            acts.add(1);
        }
        if (i < links.size() - 1) {
            items.add(Ui.tr("Descer", "Move down"));
            icons.add("chevron_down");
            acts.add(2);
        }
        items.add(Ui.tr("Remover", "Remove"));
        icons.add("delete");
        acts.add(3);
        LiveSheet.menu(c)
                .setTitle(LiveGuideSources.site(l.url))
                .setIcons(icons.toArray(new String[0]))
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    List<LiveGuideSources.Link> next = new ArrayList<>(links);
                    switch (acts.get(which)) {
                        case 0: next.set(i, new LiveGuideSources.Link(l.url, !l.on)); break;
                        case 1: next = LiveGuideSources.moved(links, i, -1); break;
                        case 2: next = LiveGuideSources.moved(links, i, 1); break;
                        default: next.remove(i); break;
                    }
                    LiveGuideSources.setLinks(c, next);
                    guideSources(true);
                })
                .setOnCancelListener(d -> guideSources(changed))
                .show();
    }

    /** A link to add, typed with the TV's keyboard (http or https; .xml or .xml.gz). */
    private void askGuideLink(boolean changed) {
        final Context c = context();
        android.widget.EditText input = new android.widget.EditText(c);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://…/guide.xml.gz");
        LiveTextEntry.show(c, Ui.tr("Adicionar um link", "Add a link"),
                Ui.tr("Um link XMLTV (.xml ou .xml.gz).", "An XMLTV link (.xml or .xml.gz)."), input, typed -> {
                    String url = typed.trim();
                    if (url.isEmpty()) {
                        guideSources(changed);
                        return;
                    }
                    if (!LiveGuideSources.valid(url)) {
                        view.flash(Ui.tr("O link precisa começar com http:// ou https://", "The link needs to start with http:// or https://"));
                        guideSources(changed);
                        return;
                    }
                    List<LiveGuideSources.Link> next = new ArrayList<>(LiveGuideSources.links(c));
                    for (LiveGuideSources.Link l : next) {
                        if (l.url.equals(url)) {
                            view.flash(Ui.tr("Esse link já está na lista", "That link is already in the list"));
                            guideSources(changed);
                            return;
                        }
                    }
                    next.add(new LiveGuideSources.Link(url, true));
                    LiveGuideSources.setLinks(c, next);
                    guideSources(true);
                });
    }

    /** The sources changed: the full guide again (when it's on). */
    private void refetchGuide() {
        if (LiveOptions.fullGuide(context()) && !XmltvStore.running()) live.updateGuide(true);
    }

    /** The PIN typed: change it, or turn the lock off. */
    private void pinChoices() {
        live.unlock();
        LiveSheet.menu(context())
                .setTitle(Ui.tr("PIN dos pais", "Parental PIN"))
                .setIcons("person", "close")
                .setItems(new String[] {Ui.tr("Trocar o PIN", "Change the PIN"), Ui.tr("Desligar o PIN", "Turn the PIN off")}, (d, which) -> {
                    if (which == 0) {
                        view.askNewPin(() -> view.flash(Ui.tr("PIN trocado", "PIN changed")));
                    } else {
                        LiveOptions.setPin(context(), null);
                        view.flash(Ui.tr("PIN desligado", "PIN off"));
                    }
                    view.invalidate();
                })
                .show();
    }

    /** The favorites as moved, in their file (the home screen reads it). */
    private void saveOrder() {
        final List<Xtream.Channel> list = new ArrayList<>(favorites());
        final Context app = context().getApplicationContext();
        new Thread(() -> Xtream.saveFavorites(app, list)).start();
    }

    /** TalkBack reads the focused row and its value. */
    private void announce() {
        if (screen == ROWS && firstValues != null && count() > 0) {     // its dot, at once
            String first = firstValues.get(id());
            if (first != null && first.equals(computeRowValue(id()))) changed.remove(id());
            else if (first != null) changed.add(id());
        }
        if (count() == 0 || screen == MAIN || screen == CHECK || screen == GUIDE_PAGE || screen == GALLERY) return;
        LiveSpeech.say(view, label(focus) + ", " + value(focus));
    }
}
