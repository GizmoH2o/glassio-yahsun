package com.glasslauncher.tv.live;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Match cards (Settings › Home › Match cards): a card whose show is a match ("Atalanta v Kairat") drawn in its teams'
 * colours with their crests, and its score. The day's matches come from ESPN's public boards (the ones Live scores
 * reads), read now and then while a page with cards is open: every ten minutes, every minute while one is being played.
 * A show is that match when both of its sides are its two teams, by any of their names.
 */
public final class LiveMatchCards {
    private LiveMatchCards() {}

    /** A match on the boards: its teams (names, crests, colours) and how it stands. */
    public static final class Match {
        public String homeName = "", awayName = "", home = "", away = "", homeLogo = "", awayLogo = "";
        /** The colours to draw each half in (ARGB), told apart from each other (distinct()). */
        public int homeColor, awayColor;
        public int homeScore, awayScore;
        /** pre, in or post; the clock (63', HT, FT) or the kick-off time. */
        public String state = "pre", clock = "";
        public long start;
        /** A team kept spoiler-free plays: no score shown. */
        public boolean quiet;
        /** Its league: ESPN's id, its name ("LALIGA", "NFL") and logo; "" when not known. */
        public String leagueId = "", league = "", leagueLogo = "";
        /** Every name of each team, as compared (folded, without club words). */
        final List<String> homeKeys = new ArrayList<>(), awayKeys = new ArrayList<>();

        /** Both crests: the card can be drawn (else it stays as it was). */
        public boolean drawable() {
            return !homeLogo.isEmpty() && !awayLogo.isEmpty();
        }

        /** The pill: 2–1 · 63', FT 4–4, or Starts 7:30 PM; "" when it would give a spoiler-free match away. */
        public String pill() {
            if (state.equals("pre")) return start > 0 ? Ui.tr("Começa ", "Starts ") + Ui.time(start) : "";
            if (quiet) return "";
            if (state.equals("post")) return clock.isEmpty() ? homeScore + "–" + awayScore : clock + " " + homeScore + "–" + awayScore;
            return homeScore + "–" + awayScore + (clock.isEmpty() ? "" : " · " + clock);
        }
    }

    private static final String[] BOARDS = {"soccer/all", "football/nfl", "basketball/nba", "hockey/nhl", "baseball/mlb",
            // College and women's games, and rugby's leagues (by ESPN's id): Premiership, URC, Top 14, Super Rugby,
            // Champions Cup, Six Nations.
            "football/college-football", "basketball/mens-college-basketball", "basketball/wnba",
            "rugby/267979", "rugby/270557", "rugby/270559", "rugby/242041", "rugby/271937", "rugby/180659"};
    private static final long EVERY = 10 * 60_000L, LIVE_EVERY = 60_000L;
    private static volatile List<Match> matches = new ArrayList<>();
    private static long readAt;
    /** ESPN's soccer leagues: each league's id to its short name and logo. */
    private static final String LEAGUES = "https://site.web.api.espn.com/apis/site/v2/leagues/dropdown?sport=soccer&limit=300";
    private static volatile java.util.Map<String, String[]> soccerLeagues = new java.util.HashMap<>();
    private static long leaguesAt;

    /** Days of boards read around today: the catch-up's past days, today, and the guide's days ahead. */
    static final int DAYS_BACK = 3, DAYS_AHEAD = 2;
    /** Each board's day as read: "board|yyyyMMdd" to {when it was read (Long), its matches}. */
    private static final java.util.Map<String, Object[]> days = new java.util.HashMap<>();

    /**
     * The boards read again when it's time (background thread); true when any was. Today's every ten minutes (every
     * minute while a match is on), the days ahead every hour, the past days once (each kept half a day).
     */
    public static synchronized boolean refresh(Context c) {
        long now = System.currentTimeMillis();
        boolean playing = false;
        for (Match m : matches) if (m.state.equals("in")) playing = true;
        if (now - readAt < (playing ? LIVE_EVERY : 60_000L)) return false;
        readAt = now;
        // Soccer's leagues (their names and logos), read once a day: the boards give only each match's league id.
        if (soccerLeagues.isEmpty() || now - leaguesAt > 24 * 3600_000L) {
            try {
                java.util.Map<String, String[]> l = leagues(LiveScores.text(LEAGUES));
                if (!l.isEmpty()) { soccerLeagues = l; leaguesAt = now; }
            } catch (Exception e) {
                AppLog.w("match cards: leagues: " + e.getMessage());
            }
        }
        boolean read = false;
        int failed = 0;     // in a row: three, and the internet is down (each try can take half a minute): next time
        java.util.Set<String> wanted = new java.util.HashSet<>();
        boards:
        for (String board : BOARDS) {
            String[] own = boardLeague(board);
            for (int d = -DAYS_BACK; d <= DAYS_AHEAD; d++) {
                String day = day(now + d * 86_400_000L), key = board + "|" + day;
                wanted.add(key);
                Object[] got = days.get(key);
                long every = d == 0 ? (playing ? LIVE_EVERY : EVERY) : d < 0 ? 12 * 3600_000L : 3600_000L;
                if (got != null && now - (Long) got[0] < every) continue;
                List<Match> list = new ArrayList<>();
                try {
                    JSONObject json = new JSONObject(LiveScores.text(LiveScores.base() + board + "/scoreboard?dates=" + day));
                    JSONArray events = json.optJSONArray("events");
                    String[] named = boardLeagueOf(json);
                    String[] ownHere = named != null ? named : own;
                    for (int i = 0; events != null && i < events.length(); i++) {
                        Match m = read(events.optJSONObject(i));
                        if (m == null) continue;
                        String[] l = ownHere != null ? ownHere : soccerLeagues.get(m.leagueId);
                        if (l != null) {
                            if (!l[0].isEmpty()) m.league = l[0];
                            m.leagueLogo = l[1];
                        }
                        list.add(m);
                    }
                    days.put(key, new Object[] {now, list});
                    read = true;
                    failed = 0;
                } catch (Exception e) {
                    // A day that couldn't be read keeps what it had; tried again next time.
                    AppLog.w("match cards: " + key + ": " + e.getMessage());
                    if (got != null) got[0] = now - every + 5 * 60_000L;
                    if (++failed >= 3) {
                        for (String b : BOARDS) for (int dd = -DAYS_BACK; dd <= DAYS_AHEAD; dd++) wanted.add(b + "|" + day(now + dd * 86_400_000L));
                        break boards;
                    }
                }
            }
        }
        days.keySet().retainAll(wanted);
        if (!read) return false;
        Set<String> quiet = LiveOptions.spoilerFree(c);
        List<Match> out = new ArrayList<>();
        for (Object[] got : days.values()) {
            @SuppressWarnings("unchecked") List<Match> list = (List<Match>) got[1];
            for (Match m : list) {
                m.quiet = quiet.contains(LiveNames.key(m.homeName)) || quiet.contains(LiveNames.key(m.awayName));
                out.add(m);
            }
        }
        matches = out;
        synchronized (FOUND) {
            FOUND.clear();
        }
        return true;
    }

    /** A day as ESPN's boards take it (yyyyMMdd, their own time zone, US Eastern). */
    static String day(long t) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("America/New_York"));
        return f.format(new java.util.Date(t));
    }

    /** The match a show is (its title), the one nearest its start when the same two teams play more than once; or null. */
    public static Match find(String title, long start) {
        if (title == null) return null;
        // Asked for every picture drawn (the guide's, each frame): each listing's answer kept until the boards change.
        String memo = title + "@" + start;
        synchronized (FOUND) {
            if (FOUND.containsKey(memo)) return FOUND.get(memo);
        }
        String key = LiveHome.teamsKey(title);
        Match m = null;
        if (key != null) {
            int bar = key.indexOf('|');
            m = nearest(matches, key.substring(0, bar), key.substring(bar + 1), start);
        }
        synchronized (FOUND) {
            FOUND.put(memo, m);
        }
        return m;
    }

    private static final java.util.Map<String, Match> FOUND = new java.util.LinkedHashMap<String, Match>(256, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Match> eldest) {
            return size() > 1000;
        }
    };

    /** Of `list`, the match of teams a and b nearest `start` (3 hours before kick-off to 12 after; any, with no start known). */
    static Match nearest(List<Match> list, String a, String b, long start) {
        Match best = null;
        long gap = Long.MAX_VALUE;
        for (Match m : list) {
            if (!is(m, a, b)) continue;
            long g = start <= 0 || m.start <= 0 ? 0 : Math.abs(m.start - start);
            // From three hours before kick-off (the build-up) to twelve after (a catch-up): further off it's another
            // programme (a classic of the same two teams the night before had the coming game's picture).
            if (start > 0 && m.start > 0 && (start < m.start - 3 * 3600_000L || start > m.start + 12 * 3600_000L)) continue;
            if (g < gap) { gap = g; best = m; }
        }
        return best;
    }

    /** The match a show is (its title), or null. */
    public static Match find(String title) {
        return find(title, 0);
    }

    // MARK: - Pure

    /** An event of a board as a match, or null (not two teams). */
    static Match read(JSONObject ev) {
        if (ev == null) return null;
        JSONArray comps = ev.optJSONArray("competitions");
        JSONObject comp = comps == null ? null : comps.optJSONObject(0);
        JSONArray teams = comp == null ? null : comp.optJSONArray("competitors");
        if (teams == null || teams.length() != 2) return null;
        Match m = new Match();
        int homeAlt = 0, awayAlt = 0;
        for (int i = 0; i < 2; i++) {
            JSONObject t = teams.optJSONObject(i), team = t == null ? null : t.optJSONObject("team");
            if (team == null) return null;
            boolean home = "home".equals(t.optString("homeAway")) || i == 0 && !"away".equals(t.optString("homeAway"));
            String name = team.optString("displayName"), abbr = team.optString("abbreviation", team.optString("shortDisplayName"));
            String logo = team.optString("logo");
            if (logo.isEmpty() && team.optJSONArray("logos") != null && team.optJSONArray("logos").optJSONObject(0) != null) {
                logo = team.optJSONArray("logos").optJSONObject(0).optString("href");
            }
            int color = colour(team.optString("color")), alt = colour(team.optString("alternateColor"));
            List<String> keys = home ? m.homeKeys : m.awayKeys;
            for (String k : new String[] {"displayName", "shortDisplayName", "name", "location"}) {
                String s = key(team.optString(k));
                if (s.length() >= 3 && !keys.contains(s)) keys.add(s);
            }
            if (home) {
                m.homeName = name; m.home = abbr; m.homeLogo = logo; m.homeColor = color; homeAlt = alt;
                m.homeScore = parse(t.optString("score"));
            } else {
                m.awayName = name; m.away = abbr; m.awayLogo = logo; m.awayColor = color; awayAlt = alt;
                m.awayScore = parse(t.optString("score"));
            }
        }
        int[] two = distinct(m.homeColor, homeAlt, m.awayColor, awayAlt);
        m.homeColor = two[0];
        m.awayColor = two[1];
        // Its league: the id in the uid (s:600~l:775~e:401), the name in the note under it, without the round.
        String uid = ev.optString("uid");
        int at = uid.indexOf("~l:");
        if (at >= 0) {
            int end = uid.indexOf('~', at + 3);
            m.leagueId = end < 0 ? uid.substring(at + 3) : uid.substring(at + 3, end);
        }
        String note = comp.optString("altGameNote");
        int comma = note.indexOf(", ");
        m.league = (comma > 0 ? note.substring(0, comma) : note).trim();
        JSONObject status = ev.optJSONObject("status"), type = status == null ? null : status.optJSONObject("type");
        m.state = type == null ? "pre" : type.optString("state", "pre");
        m.start = LiveScores.when(ev.optString("date"));
        if (m.state.equals("in")) {
            String detail = type.optString("shortDetail");
            m.clock = detail.isEmpty() ? status.optString("displayClock") : detail;
        } else if (m.state.equals("post")) {
            m.clock = type.optString("shortDetail", "FT");
        }
        return m;
    }

    /** ESPN's league list: each league's id to {short name, logo} ("" for one it lacks). */
    static java.util.Map<String, String[]> leagues(String json) {
        java.util.Map<String, String[]> out = new java.util.HashMap<>();
        try {
            JSONArray a = new JSONObject(json).optJSONArray("leagues");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject l = a.optJSONObject(i);
                if (l == null || l.optString("id").isEmpty()) continue;
                JSONArray logos = l.optJSONArray("logos");
                String logo = logos != null && logos.optJSONObject(0) != null ? logos.optJSONObject(0).optString("href") : "";
                out.put(l.optString("id"), new String[] {l.optString("abbreviation", l.optString("name")), logo});
            }
        } catch (org.json.JSONException ignored) {      // not the list: no leagues
        }
        return out;
    }

    /** The league a board names (its first league's short name and logo), or null (soccer's board of every league). */
    static String[] boardLeagueOf(JSONObject board) {
        JSONArray leagues = board == null ? null : board.optJSONArray("leagues");
        JSONObject l = leagues == null ? null : leagues.optJSONObject(0);
        if (l == null) return null;
        String name = l.optString("abbreviation", l.optString("name"));
        if (name.isEmpty()) return null;
        JSONArray logos = l.optJSONArray("logos");
        String logo = logos != null && logos.optJSONObject(0) != null ? logos.optJSONObject(0).optString("href") : "";
        return new String[] {name, logo};
    }

    /** A board that is one league (NFL, NBA, NHL, MLB): {name, logo}; null for soccer's, whose matches each have theirs. */
    static String[] boardLeague(String board) {
        int slash = board.indexOf('/');
        String league = slash < 0 ? "" : board.substring(slash + 1);
        if (board.startsWith("soccer") || league.isEmpty()) return null;
        return new String[] {league.toUpperCase(java.util.Locale.ROOT), "https://a.espncdn.com/i/teamlogos/leagues/500/" + league + ".png"};
    }

    /** A team's name as compared: folded, without club words, by its main name (as the guide's sides are). */
    static String key(String name) {
        String key = LiveHome.teamsKey("x v " + (name == null ? "" : name));      // the same reading as the titles get
        if (key == null) return "";
        int bar = key.indexOf('|');
        String a = key.substring(0, bar), b = key.substring(bar + 1);
        return a.equals("x") ? b : a;
    }

    /** Whether a show's two sides (as compared) are this match's teams, either way round. */
    static boolean is(Match m, String a, String b) {
        return named(a, m.homeKeys) && named(b, m.awayKeys) || named(a, m.awayKeys) && named(b, m.homeKeys);
    }

    /** Whether a side is one of a team's names: the same, or one is the other with words before or after it. */
    static boolean named(String side, List<String> names) {
        if (side.isEmpty()) return false;
        for (String n : names) {
            if (n.equals(side)) return true;
            String shorter = n.length() < side.length() ? n : side, longer = shorter == n ? side : n;
            if (shorter.length() >= 4 && (" " + longer + " ").contains(" " + shorter + " ")) return true;
        }
        return false;
    }

    /** ESPN's colour ("1e4fa0") as ARGB; 0 none. */
    static int colour(String hex) {
        if (hex == null) return 0;
        String h = hex.trim().replace("#", "");
        if (!h.matches("(?i)[0-9a-f]{6}")) return 0;
        return 0xFF000000 | Integer.parseInt(h, 16);
    }

    /**
     * The two halves' colours, told apart: the away team's second colour when its first is too close to the home
     * team's (or missing), else the home team's second; a neutral grey for one that has none.
     */
    static int[] distinct(int home, int homeAlt, int away, int awayAlt) {
        // A near-black colour (Juventus's 000000) hides a dark crest on it, and the card's dark: its second colour.
        if (home != 0 && dark(home) && homeAlt != 0 && !dark(homeAlt)) home = homeAlt;
        if (away != 0 && dark(away) && awayAlt != 0 && !dark(awayAlt)) away = awayAlt;
        if (home == 0) home = homeAlt != 0 ? homeAlt : 0xFF2C2C30;
        if (away == 0) away = awayAlt != 0 ? awayAlt : 0xFF3A3A40;
        if (distance(home, away) < 90) {
            if (awayAlt != 0 && distance(home, awayAlt) >= 90) away = awayAlt;
            else if (homeAlt != 0 && distance(homeAlt, away) >= 90) home = homeAlt;
        }
        return new int[] {home, away};
    }

    /** Whether a colour is near black (its brightest channel under 40). */
    static boolean dark(int c) {
        return Math.max(c >> 16 & 0xFF, Math.max(c >> 8 & 0xFF, c & 0xFF)) < 40;
    }

    static int distance(int a, int b) {
        int dr = (a >> 16 & 0xFF) - (b >> 16 & 0xFF), dg = (a >> 8 & 0xFF) - (b >> 8 & 0xFF), db = (a & 0xFF) - (b & 0xFF);
        return (int) Math.sqrt(dr * dr + dg * dg + db * db);
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
