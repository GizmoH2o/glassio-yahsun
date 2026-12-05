package com.glasslauncher.tv.live;

import java.util.Locale;

/** The News page's channels: which channels are news, and one card per channel however many copies a playlist has. */
public final class LiveNews {
    private LiveNews() {}

    /** Words in a channel's name (whole words) that make it a news channel. */
    private static final String[] NAMES = {"news", "cnn", "msnbc", "cnbc", "bloomberg", "euronews", "al jazeera", "aljazeera", "c span",
            "cspan", "newsmax", "france 24", "dw", "sky news", "gb news", "fox business", "abc news", "cbs news", "nbc news", "trt world",
            "cgtn", "nhk world", "wion", "rt news", "newsnation", "bbc world"};
    /** Its group's words. */
    private static final String[] GROUPS = {"news", "noticias", "nachrichten", "infos", "notizie"};
    /** A news channel's name that isn't one. */
    private static final String[] NOT = {"sports news", "sport news", "racing news", "golf news", "nfl news", "nba news"};

    static String fold(String s) {
        return " " + (s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim()) + " ";
    }

    public static boolean isNews(String name, String group) {
        String n = fold(name);
        // Radio stations in the playlist ("Radio: FOX News Channel"): no picture, nothing to watch.
        if (n.contains(" radio ") || fold(group).contains(" radio ")) return false;
        for (String w : NOT) if (n.contains(" " + w + " ")) return false;
        for (String w : NAMES) if (n.contains(" " + w + " ")) return true;
        String g = fold(group);
        if (g.contains(" sport")) return false;
        for (String w : GROUPS) if (g.contains(" " + w + " ")) return true;
        return false;
    }

    /** Quality and country marks that copies of a channel differ by. */
    private static final String[] MARKS = {"uk", "us", "usa", "ca", "au", "ie", "my", "in", "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc",
            "h265", "backup", "raw", "vip", "live", "50fps", "60fps"};

    /** The same for "UK: Sky News HD" and "Sky News FHD": one card each. */
    public static String key(String name) {
        String n = fold(name);
        for (int i = 0; i < 3; i++) for (String m : MARKS) n = n.replace(" " + m + " ", " ");
        return n.trim().replaceAll(" +", " ");
    }
}
