package com.glasslauncher.tv.live;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Which sport a guide event is, from the words in its title. Pure, for the Sport page's column and rows. */
public final class LiveSport {
    private LiveSport() {}

    public static final String OTHER = "Other";

    /** Checked in this order (American football before football); the words are whole words of the folded title. */
    static final String[][] SPORTS = {
        {"American football", "nfl", "college football", "ncaaf", "ncaa football", "high school football", "sec football",
            "big ten football", "big 12 football", "acc football", "pac 12 football"},
        {"Football", "premier league", "champions league", "la liga", "serie a", "bundesliga", "ligue 1", "football",
            "soccer", "fa cup", "europa league", "mls"},
        {"Basketball", "nba", "basketball", "wnba", "euroleague"},
        {"Baseball", "mlb", "baseball"},
        {"Hockey", "nhl", "hockey"},
        {"Formula 1", "formula 1", "grand prix", "f1"},
        {"MotoGP", "motogp"},
        {"Tennis", "tennis", "atp", "wta", "wimbledon"},
        {"Cricket", "cricket", "ipl"},
        {"Rugby", "rugby"},
        {"Golf", "golf", "pga"},
        {"Boxing", "boxing"},
        {"UFC", "ufc", "mma"},
    };

    /** "Football", "Basketball"…, or "Other". */
    public static String of(String title) {
        String f = " " + Xtream.fold(title) + " ";
        if (f.trim().isEmpty()) return OTHER;
        for (String[] s : SPORTS)
            for (int i = 1; i < s.length; i++)
                if (f.contains(" " + s[i] + " ")) return s[0];
        return OTHER;
    }

    /** The sports present, once each, in the page's order (Other last). */
    public static List<String> order(Collection<String> present) {
        List<String> out = new ArrayList<>();
        for (String[] s : SPORTS) if (present.contains(s[0])) out.add(s[0]);
        if (present.contains(OTHER)) out.add(OTHER);
        return out;
    }
}
