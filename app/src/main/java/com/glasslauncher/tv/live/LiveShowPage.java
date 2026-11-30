package com.glasslauncher.tv.live;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A show's own page (Apple TV's, Sky's): its picture across the screen, the name, year, genres, age rating and TMDB
 * score, the synopsis and cast, its buttons (watch, record, remind, every episode: what the guide offers for it),
 * then when it's on again on any channel. OK on another airing opens that one's choices; Back closes.
 */
final class LiveShowPage extends LiveDialog {
    /** Another airing picked: the guide's choices for it (watch it on now, else remind or record). */
    interface Airing {
        void open(Xtream.Channel channel, Xtream.Program p);
    }

    /** A channel as Live TV shows it: its name without the country, and that country's tag ("" for none, or tags off). */
    interface Names {
        String name(Xtream.Channel ch);
        String tag(Xtream.Channel ch);
    }

    private static final int MAX_AIRINGS = 6, MAX_NOW = 8;
    private final Xtream.Channel channel;
    private final Xtream.Program show;
    private final List<String> labels, icons;
    private final List<Runnable> actions;
    private final Airing airing;
    private final java.util.function.Consumer<LiveRecordings.Rec> recording;
    private final Names names;
    /** Watch again: what's over and can still be seen, newest first; a recording's Rec (else null: the catch-up). */
    private final List<Xtream.Channel> pastChannels = new ArrayList<>();
    private final List<Xtream.Program> pastShows = new ArrayList<>();
    private final List<LiveRecordings.Rec> pastRecs = new ArrayList<>();
    /** Glassio 3's page: the airings split: on now on other channels, and still to come. */
    private final List<Xtream.Channel> nowChannels = new ArrayList<>(), nextChannels = new ArrayList<>();
    private final List<Xtream.Program> nowShows = new ArrayList<>(), nextShows = new ArrayList<>();
    /** Which row has the focus (0 buttons, 1 On now, 2 Coming up, 3 Watch again) and where in each. */
    private int nowAt, airAt, pastAt;
    private final Page page;
    private final List<Xtream.Channel> airChannels = new ArrayList<>();
    private final List<Xtream.Program> airShows = new ArrayList<>();
    private LiveTmdb.Info info;
    /** A repeat: when it was first on. */
    private String firstOn = "";
    private boolean searched;
    /** 0: the buttons; 1 on: the airings (1 is the first). */
    private int row, button;

    LiveShowPage(Context c, Xtream.Lineup lineup, Xtream.Channel channel, Xtream.Program show, List<String> labels,
            List<String> icons, List<Runnable> actions, Names names, Airing airing, java.util.function.Consumer<LiveRecordings.Rec> recording) {
        super(c);
        this.channel = channel;
        this.show = show;
        this.labels = labels;
        this.icons = icons;
        this.actions = actions;
        this.airing = airing;
        this.recording = recording;
        this.names = names;
        page = new Page(c);
        info = LiveTmdb.of(c, show, () -> page.post(() -> {
            info = LiveTmdb.known(getContext(), show.title);
            page.invalidate();
        }));
        findAirings(c, lineup);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(page);
        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        page.setFocusable(true);
        page.requestFocus();
        LiveSpeech.say(page, show.title);
    }

    /** When it's on again (the full guide, the next week), on the channels of the list. */
    private void findAirings(Context c, final Xtream.Lineup lineup) {
        final String folded = Xtream.fold(LiveArt.name(show.title));
        final Context app = c.getApplicationContext();
        if (folded.isEmpty() || lineup == null || !LiveOptions.fullGuide(app)) {
            searched = true;
            return;
        }
        new Thread(() -> {
            Object[] first = show.repeat ? LiveTags.firstOn(app, channel.epg, show) : null;
            if (first != null && (Long) first[0] < show.start) {
                String by = "";
                for (Xtream.Channel ch : lineup.all()) {
                    if (!((String) first[1]).equalsIgnoreCase(ch.epg)) continue;
                    by = ", " + names.name(ch);
                    break;
                }
                final String line = Ui.tr("Passou ", "Earlier: ") + new java.text.SimpleDateFormat("EEE d MMM", Ui.locale()).format(new java.util.Date((Long) first[0]))
                        + ", " + Ui.time((Long) first[0]) + by;
                page.post(() -> {
                    firstOn = line;
                    page.invalidate();
                });
            }
            long now = System.currentTimeMillis();
            List<XmltvStore.Found> found = XmltvStore.findAll(app, folded.split(" "), now, now + 7 * 24 * 3600_000L, 200);
            Map<String, Xtream.Channel> byEpg = new HashMap<>();
            // This channel first: another one with the same guide (the same feed, in another category) would list this
            // very airing as another, under the other's number.
            if (channel.epg != null && !channel.epg.isEmpty()) byEpg.put(channel.epg.toLowerCase(Locale.ROOT), channel);
            java.util.Set<Integer> hide = LiveHide.away(app, lineup, false);
            for (Xtream.Channel ch : lineup.all()) {
                if (ch.epg == null || ch.epg.isEmpty() || hide.contains(ch.id)) continue;
                String id = ch.epg.toLowerCase(Locale.ROOT);
                if (!byEpg.containsKey(id)) byEpg.put(id, ch);
            }
            final List<Xtream.Channel> chs = new ArrayList<>();
            final List<Xtream.Program> ps = new ArrayList<>();
            final List<Object[]> over = pastOf(app, folded, byEpg, now);
            int nowN = 0, nextN = 0;
            for (XmltvStore.Found f : found) {
                if (nextN >= MAX_AIRINGS) break;
                if (f.start <= now && nowN >= MAX_NOW) continue;
                Xtream.Channel ch = f.epg == null ? null : byEpg.get(f.epg.toLowerCase(Locale.ROOT));
                if (ch == null || !Xtream.fold(LiveArt.name(f.title)).equals(folded)) continue;
                if (ch.id == channel.id && f.start == show.start) continue;        // this one
                if (f.end <= now) continue;                                         // over already
                Xtream.Program p = new Xtream.Program();
                p.title = f.title;
                p.start = f.start;
                p.end = f.end;
                p.icon = f.icon == null ? "" : f.icon;
                p.sub = f.sub;
                p.about = f.about;
                Xtream.mark(p);
                LiveTags.apply(app, p, f.tags);
                if (f.start <= now) nowN++;
                else nextN++;
                chs.add(ch);
                ps.add(p);
            }
            page.post(() -> {
                airChannels.addAll(chs);
                airShows.addAll(ps);
                long at = System.currentTimeMillis();
                for (int i = 0; i < ps.size(); i++) {
                    boolean on = ps.get(i).start <= at;
                    (on ? nowChannels : nextChannels).add(chs.get(i));
                    (on ? nowShows : nextShows).add(ps.get(i));
                }
                for (Object[] o : over) {
                    pastChannels.add((Xtream.Channel) o[0]);
                    pastShows.add((Xtream.Program) o[1]);
                    pastRecs.add((LiveRecordings.Rec) o[2]);
                }
                searched = true;
                page.invalidate();
            });
        }, "airings").start();
    }

    private static final int MAX_PAST = 12;

    /** This show's past airings still on the provider's catch-up, and its recordings: newest first, each {channel, show, recording or null}. */
    private List<Object[]> pastOf(Context app, String folded, Map<String, Xtream.Channel> byEpg, long now) {
        List<Object[]> out = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (LiveRecordings.Rec r : LiveRecordings.all(app)) {
            if (!LiveRecordings.DONE.equals(r.state) || r.ch == null || !Xtream.fold(LiveArt.name(r.title)).equals(folded)) continue;
            Xtream.Program p = new Xtream.Program();
            p.title = r.title;
            p.about = r.about == null ? "" : r.about;
            p.start = r.start;
            p.end = r.end;
            seen.add(r.start);
            out.add(new Object[] {r.ch, p, r});
        }
        for (XmltvStore.Found f : XmltvStore.findAll(app, folded.split(" "), now - 14 * 24 * 3600_000L, now, 200)) {
            Xtream.Channel ch = f.epg == null ? null : byEpg.get(f.epg.toLowerCase(Locale.ROOT));
            if (ch == null || ch.archive <= 0 || f.end > now || f.start < now - ch.archive * 24 * 3600_000L) continue;
            if (!Xtream.fold(LiveArt.name(f.title)).equals(folded) || !seen.add(f.start)) continue;
            Xtream.Program p = new Xtream.Program();
            p.title = f.title;
            p.start = f.start;
            p.end = f.end;
            p.icon = f.icon == null ? "" : f.icon;
            p.sub = f.sub;
                p.about = f.about;
            Xtream.mark(p);
            LiveTags.apply(app, p, f.tags);
            out.add(new Object[] {ch, p, null});
        }
        java.util.Collections.sort(out, (a, b) -> Long.compare(((Xtream.Program) b[1]).start, ((Xtream.Program) a[1]).start));
        return out.size() > MAX_PAST ? new ArrayList<>(out.subList(0, MAX_PAST)) : out;
    }

    private boolean rowHas(int r) {
        return r == 0 ? !labels.isEmpty() : r == 1 ? !nowShows.isEmpty() : r == 2 ? !nextShows.isEmpty() : !pastShows.isEmpty();
    }

    /** Glassio 3's keys: ◀ ▶ along a row, ▲ ▼ between the rows that have something. */
    private void glassio3Key(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (row == 0) button = Math.max(0, button - 1);
                else if (row == 1) nowAt = Math.max(0, nowAt - 1);
                else if (row == 2) airAt = Math.max(0, airAt - 1);
                else pastAt = Math.max(0, pastAt - 1);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (row == 0) button = Math.min(labels.size() - 1, button + 1);
                else if (row == 1) nowAt = Math.min(nowShows.size() - 1, nowAt + 1);
                else if (row == 2) airAt = Math.min(nextShows.size() - 1, airAt + 1);
                else pastAt = Math.min(pastShows.size() - 1, pastAt + 1);
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                for (int r = row - 1; r >= 0; r--) {
                    if (rowHas(r)) {
                        row = r;
                        break;
                    }
                }
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                for (int r = row + 1; r <= 3; r++) {
                    if (rowHas(r)) {
                        row = r;
                        break;
                    }
                }
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (e.getRepeatCount() != 0) return;
                if (row == 0) {
                    if (button < actions.size()) {
                        dismiss();
                        actions.get(button).run();
                    }
                } else if (row == 1 && nowAt < nowShows.size()) {
                    dismiss();
                    airing.open(nowChannels.get(nowAt), nowShows.get(nowAt));
                } else if (row == 2 && airAt < nextShows.size()) {
                    dismiss();
                    airing.open(nextChannels.get(airAt), nextShows.get(airAt));
                } else if (row == 3 && pastAt < pastShows.size()) {
                    dismiss();
                    if (pastRecs.get(pastAt) != null) recording.accept(pastRecs.get(pastAt));
                    else airing.open(pastChannels.get(pastAt), pastShows.get(pastAt));
                }
                return;
            default:
                return;
        }
        if (row == 0 && !labels.isEmpty()) LiveSpeech.say(page, labels.get(button));
        else if (row == 1 && nowAt < nowShows.size()) LiveSpeech.say(page, names.name(nowChannels.get(nowAt)) + ", " + nowShows.get(nowAt).title);
        else if (row == 2 && airAt < nextShows.size()) LiveSpeech.say(page, nextShows.get(airAt).title + ", " + when(nextShows.get(airAt)));
        else if (row == 3 && pastAt < pastShows.size()) LiveSpeech.say(page, pastShows.get(pastAt).title + ", " + day(pastShows.get(pastAt).start));
        page.invalidate();
    }

    // MARK: - Keys

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down && !e.isCanceled()) dismiss();
            return true;
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e);
        if (!down) return true;
        if (LiveTheme.cinema()) {
            glassio3Key(code, e);
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (row == 0) button = Math.max(0, button - 1);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (row == 0) button = Math.min(labels.size() - 1, button + 1);
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                row = Math.max(labels.isEmpty() ? 1 : 0, row - 1);
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                row = Math.min(airShows.size(), row + 1);
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (e.getRepeatCount() == 0) pick();
                return true;
            default:
                return true;
        }
        if (row == 0 && !labels.isEmpty()) LiveSpeech.say(page, labels.get(button));
        else if (row > 0) LiveSpeech.say(page, airingLine(row - 1));
        page.invalidate();
        return true;
    }

    private void pick() {
        if (row == 0) {
            if (button >= actions.size()) return;
            dismiss();
            actions.get(button).run();
        } else if (row - 1 < airShows.size()) {
            dismiss();
            airing.open(airChannels.get(row - 1), airShows.get(row - 1));
        }
    }

    private String airingLine(int i) {
        Xtream.Program p = airShows.get(i);
        return when(p) + "  ·  " + names.name(airChannels.get(i));
    }

    /** An airing's day and time ("Tomorrow  12:10 AM"), or "On now" (OK watches it). */
    private static String when(Xtream.Program p) {
        long now = System.currentTimeMillis();
        return p.start <= now && p.end > now ? Ui.tr("Passando agora", "On now") : day(p.start) + "  " + Ui.time(p.start);
    }

    /** Today, Tomorrow, else the weekday. */
    private static String day(long at) {
        long now = System.currentTimeMillis();
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        String d = f.format(new Date(at));
        if (d.equals(f.format(new Date(now)))) return Ui.tr("Hoje", "Today");
        if (d.equals(f.format(new Date(now + 24 * 3600_000L)))) return Ui.tr("Amanhã", "Tomorrow");
        return new SimpleDateFormat("EEE d MMM", Ui.locale()).format(new Date(at));
    }

    private static boolean isToday(long at) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        return f.format(new Date(at)).equals(f.format(new Date()));
    }

    /** "Today  ·  20:45". */
    private static String whenLine(Xtream.Program p) {
        return day(p.start) + "  ·  " + Ui.time(p.start);
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private final class Page extends View {
        private static final float LEFT = 120, TEXT_W = 980;
        private final TextPaint fit = new TextPaint();
        private final Spring in = new Spring(0.32f, 0.9f, 0), at = new Spring(0.28f, 0.9f, 0);
        private final Rect src = new Rect();
        private final RectF box = new RectF();
        private final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Paint fill, image, shadeLeft, shadeBottom, kicker, title, meta, pill, star, body, label, labelOn, head, airTime, airName, episode;
        private TextPaint aboutPaint;
        private StaticLayout about;
        private String aboutText;
        private float k;
        private long last;

        Page(Context c) {
            super(c);
            in.target = 1;
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            k = w / 1920f;
            fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            image = new Paint(Paint.FILTER_BITMAP_FLAG);
            shadeLeft = new Paint();
            // Over the picture's own edges (it fills the right 72% and the top 78%), so none of them shows.
            float left = w * 0.28f;
            int pane = LiveTheme.pane;      // the style's dark (Glassio's black, Apple TV's deep blue...)
            shadeLeft.setShader(new LinearGradient(left, 0, left + w * 0.5f, 0, new int[] {pane, (pane & 0x00FFFFFF) | 0xB3000000, pane & 0x00FFFFFF},
                    new float[] {0, 0.45f, 1}, Shader.TileMode.CLAMP));
            shadeBottom = new Paint();
            shadeBottom.setShader(new LinearGradient(0, h * 0.4f, 0, h * 0.78f, pane & 0x00FFFFFF, pane, Shader.TileMode.CLAMP));
            kicker = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xB3FFFFFF));
            title = Ui.text(Ui.displaySemibold, 76 * k, LiveTheme.pg(0xFFF5F5F7));
            meta = Ui.text(Ui.medium, 28 * k, LiveTheme.pg(0xCCFFFFFF));
            episode = Ui.text(Ui.medium, 30 * k, LiveTheme.pg(0xF2FFFFFF));
            pill = Ui.text(Ui.semibold, 22 * k, LiveTheme.pg(0xFFFFFFFF));
            star = Ui.text(Ui.semibold, 28 * k, 0xFFF5C518);
            aboutPaint = new TextPaint(Ui.text(Ui.regular, 28 * k, LiveTheme.pg(0xD9FFFFFF)));
            body = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(0x99FFFFFF));
            label = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xFFF5F5F7));
            labelOn = Ui.text(Ui.semibold, 26 * k, LiveTheme.ink);
            head = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(0xFFF5F5F7));
            airTime = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xFFF5F5F7));
            airName = Ui.text(Ui.regular, 26 * k, LiveTheme.pg(0x99FFFFFF));
            about = null;
            g3Shade = null;
            g3RingPaint = null;
        }

        // Glassio 3's page, in the 1920 space.
        private Paint g3Where;
        private Paint g3Shade, g3Bottom, g3Kicker, g3Title, g3Meta, g3Button, g3ButtonOn, g3Head, g3When, g3Ep, g3Ch, g3EpOn, g3WhenOn, g3ChOn;
        private TextPaint g3About;
        private StaticLayout g3AboutLayout;
        private String g3AboutText;
        private final Spring g3Buttons = new Spring(0.28f, 0.9f, 0), g3Now = new Spring(0.28f, 0.9f, 0), g3Air = new Spring(0.28f, 0.9f, 0),
                g3Past = new Spring(0.28f, 0.9f, 0), g3Page = new Spring(0.28f, 0.9f, 0);
        private final android.graphics.Path g3Clip = new android.graphics.Path();
                private static final float G3_LEFT = 72, G3_IMG_W = 1350, G3_IMG_H = 690;

        /** The picture's shades, into the page's colour [bg] (the design's, or the picture's tint). */
        private void g3Shades(float w, int bg) {
            float ix = w - G3_IMG_W * k;
            g3Shade = new Paint();
            g3Shade.setShader(new LinearGradient(ix, 0, w, 0, new int[] {bg, (bg & 0x00FFFFFF) | 0x8C000000, bg & 0x00FFFFFF}, new float[] {0, 0.45f, 1}, Shader.TileMode.CLAMP));
            g3Bottom = new Paint();
            g3Bottom.setShader(new LinearGradient(0, 450 * k, 0, G3_IMG_H * k, bg & 0x00FFFFFF, bg, Shader.TileMode.CLAMP));
            g3ShadedFor = bg;
        }

        /** The page's colour from its picture, as Glassio's title pages have it (0: none), fading in. */
        private Bitmap g3TintOf;
        private int g3Tint, g3ShadedFor;
        private float g3TintIn;

        private static int blend(int from, int to, float t) {
            int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
            int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
            int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }

        private void g3Paints(float w) {
            g3Shades(w, LiveTheme.bg);
            g3Kicker = Ui.text(Ui.semibold, 18 * k, LiveTheme.accent);
            g3Kicker.setLetterSpacing(0.08f);
            g3Where = Ui.text(Ui.semibold, 20 * k, LiveTheme.pg(0xFFFFFFFF));
            g3Title = Ui.text(Ui.displaySemibold, 66 * k, LiveTheme.pg(0xFFFFFFFF));
            g3Meta = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFD0D0D4));
            g3About = new TextPaint(Ui.text(Ui.regular, 22.5f * k, LiveTheme.pg(0xFFD0D0D4)));
            g3Button = Ui.text(Ui.medium, 24 * k, LiveTheme.pg(0xFFFFFFFF));
            g3ButtonOn = Ui.text(Ui.semibold, 24 * k, LiveTheme.ink);
            g3Head = Ui.text(Ui.semibold, 27 * k, LiveTheme.pg(0xFFFFFFFF));
            g3When = Ui.text(Ui.semibold, 18 * k, LiveTheme.pg(0xFFB3B3B8));
            g3Ep = Ui.text(Ui.medium, 21 * k, LiveTheme.pg(0xFFFFFFFF));
            g3Ch = Ui.text(Ui.regular, 18 * k, LiveTheme.pg(0xFFB3B3B8));
            g3WhenOn = Ui.text(Ui.semibold, 18 * k, LiveTheme.inkSoft());
            g3EpOn = Ui.text(Ui.medium, 21 * k, LiveTheme.ink);
            g3ChOn = Ui.text(Ui.regular, 18 * k, LiveTheme.inkSoft());
        }

        /** "S2 · E7  The Signal Box", or the show's name without an episode. */
        private String episodeLine(Xtream.Program p) {
            LiveEpisode ep = LiveEpisode.of(getContext(), p, false, this::postInvalidate);
            if (ep == null) return p.title.isEmpty() ? channel.name : p.title;
            String n = (ep.season > 0 ? "S" + ep.season + " · " : "") + (ep.episode > 0 ? "E" + ep.episode : "");
            return ep.title == null || ep.title.isEmpty() ? n : n + "  " + ep.title;
        }

        /** The picture filling `to` with round corners; none: the panel's colour. */
        private void g3Picture(Canvas c, Bitmap b, RectF to, float radius0) {
            float radius = radius0 * LiveTheme.rounding();
            fill.setShader(null);
            fill.setColor(LiveTheme.cellLater);
            c.drawRoundRect(to, radius, radius, fill);
            if (b == null) return;
            float s = Math.max(to.width() / b.getWidth(), to.height() / b.getHeight());
            float cw = to.width() / s, chh = to.height() / s;
            src.set((int) ((b.getWidth() - cw) / 2), (int) ((b.getHeight() - chh) / 2), (int) ((b.getWidth() + cw) / 2), (int) ((b.getHeight() + chh) / 2));
            c.save();
            g3Clip.reset();
            g3Clip.addRoundRect(to, radius, radius, android.graphics.Path.Direction.CW);
            c.clipPath(g3Clip);
            c.drawBitmap(b, src, to, image);
            c.restore();
        }

        /** The mockup's page: the picture at the top right, the words and buttons over it, Coming up, then Watch again. */
        private void drawGlassio3(Canvas c) {
            long up = SystemClock.uptimeMillis(), now = System.currentTimeMillis();
            float dt = last == 0 ? 1 / 60f : Math.min(0.05f, (up - last) / 1000f);
            last = up;
            float w = getWidth(), h = getHeight();
            if (g3Shade == null) g3Paints(w);
            boolean moving = in.step(dt) | g3Page.step(dt);
            float a = Ui.clamp(in.value);
            String url = !show.icon.isEmpty() ? show.icon : info != null ? info.backdrop : "";
            Bitmap hero = url.isEmpty() ? null : LiveLogos.get(getContext(), url, this::postInvalidate);
            // The page takes its picture's colour (dark), as Glassio's title pages do; fading in over 0.6 s.
            if (hero != null && hero != g3TintOf) {
                g3TintOf = hero;
                Integer t = com.glasslauncher.tv.ui.BackdropTint.INSTANCE.of(hero);
                g3Tint = t == null ? 0 : t;
                g3TintIn = 0;
            }
            if (g3Tint != 0 && g3TintIn < 1) { g3TintIn = Math.min(1, g3TintIn + dt / 0.6f); moving = true; }
            float te = 1 - (1 - g3TintIn) * (1 - g3TintIn);
            int pageBg = g3Tint == 0 ? LiveTheme.bg : blend(LiveTheme.bg, g3Tint, te);
            if (pageBg != g3ShadedFor) g3Shades(w, pageBg);
            c.drawColor(pageBg);
            c.save();
            c.translate(0, -g3Page.value);      // more rows than fit: the page moves up to the one in focus
            if (hero != null) {
                box.set(w - G3_IMG_W * k, 0, w, G3_IMG_H * k);
                float s = Math.max(box.width() / hero.getWidth(), box.height() / hero.getHeight());
                float cw = box.width() / s, chh = box.height() / s;
                src.set((int) ((hero.getWidth() - cw) / 2), (int) ((hero.getHeight() - chh) / 2), (int) ((hero.getWidth() + cw) / 2), (int) ((hero.getHeight() + chh) / 2));
                image.setAlpha(Math.round(255 * a));
                c.drawBitmap(hero, src, box, image);
                image.setAlpha(255);
                c.drawRect(box, g3Shade);
                c.drawRect(box, g3Bottom);
            }
            float x = G3_LEFT * k, tw = 960 * k;
            boolean onNow = show.start <= now && show.end > now, past = show.end <= now;
            String when = onNow ? Ui.tr("AGORA", "ON NOW")
                    : past ? Ui.tr("Exibido", "Aired").toUpperCase(Ui.locale()) + "  ·  " + day(show.start).toUpperCase(Ui.locale()) + "  ·  " + Ui.time(show.start)
                    : isToday(show.start) ? Ui.tr("ÀS ", "ON AT ") + Ui.time(show.start)
                    : day(show.start).toUpperCase(Ui.locale()) + "  ·  " + Ui.time(show.start);
            String where = (channel.num > 0 ? channel.num + " " : "") + names.name(channel);
            String tag = names.tag(channel), badge = LiveBadge.of(getContext(), channel);
            LiveCountry.label(g3Ch, tagPaint);      // its lettering grey, not the line's red
            int shownTag = past ? 0 : LiveTags.tag(show, LiveOptions.guideTags(getContext()));
            float kx;
            if (onNow) {
                // On now: a grey pill, the red LIVE one when it's a live broadcast; the channel after it in white.
                float px = drawPillG3(c, shownTag == LiveTags.LIVE_TAG ? LiveTags.text(shownTag) : when, shownTag == LiveTags.LIVE_TAG ? LiveTheme.accent : LiveTheme.pg(0x59FFFFFF), x, 72 * k, k) + 12 * k;
                String line = ellipsize(where, g3Where, tw - (px - x) - LiveCountry.tagWidth(tag, g3Ch, tagPaint, k) - LiveBadge.width(badge, g3Ch, k));
                c.drawText(line, px, 72 * k, g3Where);
                kx = px + g3Where.measureText(line);
            } else {
                String kickerLine = ellipsize(when + "  ·  " + where.toUpperCase(Ui.locale()), g3Kicker,
                        tw - LiveCountry.tagWidth(tag, g3Ch, tagPaint, k) - LiveBadge.width(badge, g3Ch, k));
                c.drawText(kickerLine, x, 72 * k, g3Kicker);
                kx = x + g3Kicker.measureText(kickerLine);
            }
            if (!tag.isEmpty()) kx = LiveCountry.drawTag(c, tag, kx + 12 * k, 72 * k, g3Ch, tagPaint, k);
            LiveBadge.drawInline(c, badge, kx + 12 * k, 72 * k, g3Ch, k);
            if (shownTag != 0 && !(onNow && shownTag == LiveTags.LIVE_TAG)) {       // NEW, REPEAT, PREMIERE…
                float after = drawPillG3(c, LiveTags.text(shownTag), shownTag == LiveTags.REPEAT_TAG ? LiveTheme.pg(0x59FFFFFF) : shownTag >= LiveTags.PREMIERE_TAG ? 0xFF9A6A00 : LiveTheme.accent,
                        kx + 12 * k + LiveBadge.width(badge, g3Ch, k) + (badge.isEmpty() ? 0 : 12 * k), 72 * k, k);
                if (shownTag == LiveTags.REPEAT_TAG && !firstOn.isEmpty()) c.drawText(ellipsize(firstOn, g3Meta, 620 * k), after + 14 * k, 72 * k, g3Meta);
            }
            String name = show.title.isEmpty() ? channel.name : show.title;
            // The lines below the top one spaced by the text size (Live TV's, or Glassio's it follows), so none overlap.
            float ts = Math.max(1f, Ui.textScale / 100f), titleBase = 72 * k + 75 * k * ts;
            // Its title's logo, as Glassio's pages have it (the name until it has come, or when there's none).
            Bitmap logo = info == null || info.logo.isEmpty() ? null : LiveLogos.get(getContext(), info.logo, this::postInvalidate);
            if (logo != null && logo.getWidth() > 0 && logo.getHeight() > 0) {
                float maxW = 560 * k, maxH = 78 * k, sc = Math.min(maxW / logo.getWidth(), maxH / logo.getHeight());
                float lw = logo.getWidth() * sc, lh = logo.getHeight() * sc, bottom = titleBase + 21 * k;
                box.set(x, bottom - lh, x + lw, bottom);
                image.setAlpha(Math.round(255 * a));
                c.drawBitmap(logo, null, box, image);
            } else c.drawText(ellipsize(name, g3Title, 1500 * k), x, titleBase, g3Title);
            // Year, genres, the episode, how long, the age, the score.
            LiveEpisode ep = LiveEpisode.of(getContext(), show, true, this::postInvalidate);
            StringBuilder m = new StringBuilder();
            if (info != null && !info.year.isEmpty()) m.append(info.year);
            if (info != null && !info.genres.isEmpty()) m.append(m.length() > 0 ? "  ·  " : "").append(info.genres);
            if (ep != null && (ep.season > 0 || ep.episode > 0)) {
                m.append(m.length() > 0 ? "  ·  " : "").append(ep.season > 0 ? "S" + ep.season + " · " : "").append(ep.episode > 0 ? "E" + ep.episode : "");
            }
            long mins = (show.end - show.start) / 60_000;
            if (mins > 0) m.append(m.length() > 0 ? "  ·  " : "").append(mins).append(" min");
            int age = LiveTmdb.age(getContext(), show);
            if (age > 0) m.append("  ·  ").append(age).append("+");
            boolean imdb = info != null && !info.imdb.isEmpty();
            if (!imdb && info != null && info.votes >= 5 && info.score > 0) m.append("  ·  ★ ").append(String.format(Locale.ROOT, "%.1f", info.score));
            float y = titleBase + 50 * k * ts;
            // IMDb's rating first, as Glassio's pages have it (its yellow badge, the figure after).
            float mx = imdb ? drawImdb(c, info.imdb, x, y, g3Meta.getTextSize(), k) + 16 * k : x;
            if (m.length() > 0) c.drawText(ellipsize(m.toString(), g3Meta, tw - (mx - x)), mx, y, g3Meta);
            y += 21 * k;
            String own = LiveNames.about(getContext(), show.title, ep == null ? show.about : LiveEpisode.aboutWithout(show.about, show.sub));
            String text = !own.isEmpty() ? own : info != null ? info.overview : "";
            if (!text.equals(g3AboutText)) {
                g3AboutText = text;
                g3AboutLayout = text.isEmpty() ? null : StaticLayout.Builder.obtain(text, 0, text.length(), g3About, Math.round(tw))
                        .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(6 * k, 1).build();
            }
            if (g3AboutLayout != null) {
                c.save();
                c.translate(x, y);
                g3AboutLayout.draw(c);
                c.restore();
                y += g3AboutLayout.getHeight();
            }
            // The buttons, the one in focus white; along the row when they don't fit.
            float by = y + 20 * k, bh = 68 * k * ts, gap = 15 * k;
            float focusEnd = 0, bx = 0;
            for (int i = 0; i < labels.size(); i++) {
                float bw = g3Button.measureText(labels.get(i)) + 66 * k;
                if (i == button) focusEnd = bx + bw;
                bx += bw + gap;
            }
            g3Buttons.target = Math.max(0, focusEnd - (w - x - 72 * k));
            moving |= g3Buttons.step(dt);
            bx = x - g3Buttons.value;
            for (int i = 0; i < labels.size(); i++) {
                String l = labels.get(i);
                float bw = g3Button.measureText(l) + 66 * k;
                boolean on = row == 0 && i == button;
                box.set(bx, by, bx + bw, by + bh);
                fill.setShader(null);
                fill.setColor(on ? LiveTheme.tile : LiveTheme.pg(0x2EFFFFFF));
                c.drawRoundRect(box, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), fill);
                c.drawText(l, bx + 33 * k, by + bh / 2 + Ui.halfCap(g3Button), on ? g3ButtonOn : g3Button);
                bx += bw + gap;
            }
            float sy = Math.max(450 * k, by + bh + 34 * k), focusBottom = 0;
            // On now: the same show on other channels at this moment.
            if (!nowShows.isEmpty()) {
                c.drawText(Ui.tr("Passando agora", "On now"), x, sy + 22 * k, g3Head);
                g3Now.target = Math.max(0, (nowAt + 1) * (438 * k) - (w - x - 72 * k));
                moving |= g3Now.step(dt);
                g3Cards(c, nowShows, nowChannels, row == 1 ? nowAt : -1, x - g3Now.value, sy + 45 * k, true);
                if (row == 1) focusBottom = sy + 163 * k;
                sy += 198 * k;
            }
            // Coming up.
            c.drawText(Ui.tr("Em breve", "Coming up"), x, sy + 22 * k, g3Head);
            if (nextShows.isEmpty()) {
                c.drawText(searched ? Ui.tr("Não passa de novo nos próximos dias", "Not on again in the next few days")
                        : Ui.tr("Procurando…", "Looking…"), x, sy + 75 * k, g3Ch);
                sy += 112 * k;
            } else {
                g3Air.target = Math.max(0, (airAt + 1) * (438 * k) - (w - x - 72 * k));
                moving |= g3Air.step(dt);
                g3Cards(c, nextShows, nextChannels, row == 2 ? airAt : -1, x - g3Air.value, sy + 45 * k, false);
                if (row == 2) focusBottom = sy + 163 * k;
                sy += 198 * k;
            }
            // Watch again: what can still be seen, from the catch-up or a recording.
            if (!pastShows.isEmpty()) {
                c.drawText(Ui.tr("Assistir de novo", "Watch again"), x, sy + 22 * k, g3Head);
                float py = sy + 45 * k, pw = 384 * k, ph = 216 * k, pstep = pw + 24 * k;
                if (row == 3) focusBottom = py + ph + 80 * k;
                g3Past.target = Math.max(0, (pastAt + 1) * pstep - (w - x - 72 * k));
                moving |= g3Past.step(dt);
                for (int i = 0; i < pastShows.size(); i++) {
                    float px = x + i * pstep - g3Past.value;
                    if (px > w || px + pw < 0) continue;
                    Xtream.Program p = pastShows.get(i);
                    boolean on = row == 3 && i == pastAt;
                    String art = !p.icon.isEmpty() ? p.icon : info != null ? info.backdrop : "";
                    box.set(px, py, px + pw, py + ph);
                    g3Picture(c, art.isEmpty() ? null : LiveLogos.get(getContext(), art, this::postInvalidate), box, 18 * k);
                    if (on) {
                        Paint ring = g3Ring();
                        box.inset(2.25f * k, 2.25f * k);
                        c.drawRoundRect(box, 16 * k, 16 * k, ring);
                    }
                    c.drawText(ellipsize(episodeLine(p), g3Ep, pw), px, py + ph + 36 * k, g3Ep);
                    String how = pastRecs.get(i) != null ? Ui.tr("Gravado", "Recorded") : Ui.tr("Reprise", "Catch-up");
                    c.drawText(ellipsize(day(p.start) + "  " + Ui.time(p.start) + "  ·  " + how, g3Ch, pw), px, py + ph + 63 * k, g3Ch);
                }
            }
            c.restore();
            g3Page.target = row == 0 ? 0 : Math.max(0, focusBottom - h + 36 * k);
            if (moving || Math.abs(g3Page.target - g3Page.value) > 0.5f) postInvalidateOnAnimation(); else last = 0;
        }

        /** A row of airings' cards from x at y; `focus` the white one (-1: none). Airing now: their times, else their day and time. */
        private void g3Cards(Canvas c, List<Xtream.Program> shows, List<Xtream.Channel> chs, int focus, float x, float y, boolean running) {
            float cw3 = 420 * k, ch3 = 118 * k, step = cw3 + 18 * k, w = getWidth();
            for (int i = 0; i < shows.size(); i++) {
                float cx = x + i * step;
                if (cx > w || cx + cw3 < 0) continue;
                boolean on = i == focus;
                box.set(cx, y, cx + cw3, y + ch3);
                fill.setShader(null);
                fill.setColor(on ? LiveTheme.tile : LiveTheme.cellLater);
                c.drawRoundRect(box, 18 * k * LiveTheme.rounding(), 18 * k * LiveTheme.rounding(), fill);
                Xtream.Program p = shows.get(i);
                Xtream.Channel ac = chs.get(i);
                float tx = cx + 21 * k, room = cw3 - 42 * k;
                String top = running ? Ui.time(p.start) + " – " + Ui.time(p.end) : whenLine(p);
                c.drawText(ellipsize(top, on ? g3WhenOn : g3When, room), tx, y + 36 * k, on ? g3WhenOn : g3When);
                c.drawText(ellipsize(episodeLine(p), on ? g3EpOn : g3Ep, room), tx, y + 68 * k, on ? g3EpOn : g3Ep);
                textAndTag(c, (ac.num > 0 ? ac.num + " " : "") + names.name(ac), names.tag(ac), LiveBadge.of(getContext(), ac), tx, y + 97 * k, on ? g3ChOn : g3Ch, room);
            }
        }

        private Paint g3RingPaint;

        private Paint g3Ring() {
            if (g3RingPaint == null) {
                g3RingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                g3RingPaint.setStyle(Paint.Style.STROKE);
                g3RingPaint.setColor(LiveTheme.tile);
                g3RingPaint.setStrokeWidth(4.5f * k);
            }
            return g3RingPaint;
        }

        @Override protected void onDraw(Canvas c) {
            if (fill == null) return;
            if (LiveTheme.cinema()) {
                drawGlassio3(c);
                return;
            }
            long up = SystemClock.uptimeMillis(), now = System.currentTimeMillis();
            float dt = last == 0 ? 1 / 60f : Math.min(0.05f, (up - last) / 1000f);
            last = up;
            at.target = row;
            boolean moving = in.step(dt) | at.step(dt);
            float a = Ui.clamp(in.value), w = getWidth(), h = getHeight();
            c.drawColor(LiveTheme.pane);

            // The picture: the guide's, else TMDB's, filling the right of the screen.
            String url = !show.icon.isEmpty() ? show.icon : info != null ? info.backdrop : "";
            Bitmap b = url.isEmpty() ? null : LiveLogos.get(getContext(), url, this::postInvalidate);
            if (b != null) {
                float iw = w * 0.72f, ih = h * 0.78f, s = Math.max(iw / b.getWidth(), ih / b.getHeight());
                float cw = iw / s, chh = ih / s;
                src.set((int) ((b.getWidth() - cw) / 2), (int) ((b.getHeight() - chh) / 2),
                        (int) ((b.getWidth() + cw) / 2), (int) ((b.getHeight() + chh) / 2));
                box.set(w - iw, 0, w, ih);
                image.setAlpha(Math.round(255 * a));
                c.drawBitmap(b, src, box, image);
                c.drawRect(box, shadeLeft);
                c.drawRect(box, shadeBottom);
            }

            c.save();
            c.translate(0, (1 - a) * 40 * k);
            float x = LEFT * k, y = 150 * k;
            boolean onNow = show.start <= now && show.end > now, past = show.end <= now;
            String when = (onNow ? Ui.tr("Agora", "Now") : day(show.start)) + "  ·  " + Ui.time(show.start) + " – " + Ui.time(show.end);
            // The channel and its country tag, then when: the name cut short first, never the tag or the time.
            String rest = "  ·  " + when;
            float lineEnd = textAndTag(c, (channel.num > 0 ? channel.num + "  " : "") + names.name(channel), names.tag(channel), LiveBadge.of(getContext(), channel), x, y, kicker,
                    TEXT_W * k - kicker.measureText(rest));
            c.drawText(ellipsize(rest, kicker, x + TEXT_W * k - lineEnd), lineEnd, y, kicker);
            y += 92 * k;
            String name = show.title.isEmpty() ? channel.name : show.title;
            c.drawText(ellipsize(name, title, 1500 * k), x, y, title);

            // Pills and facts: LIVE / LATER / CATCH-UP, year, genres, rating, TMDB score.
            y += 62 * k;
            float px = x;
            px = drawPill(c, onNow ? Ui.tr("AGORA", "ON NOW") : past ? Ui.tr("REPRISE", "CATCH-UP") : Ui.tr("DEPOIS", "LATER"), px, y,
                    onNow ? LiveTheme.accent : past ? 0xFF2F6FED : LiveTheme.pg(0x40FFFFFF)) + 14 * k;
            int age = LiveTmdb.age(getContext(), show);
            if (age > 0) px = drawPill(c, age + "+", px, y, LiveTheme.chip()) + 14 * k;
            int tag = past && show.live ? 0 : LiveTags.tag(show, LiveOptions.guideTags(getContext()));
            if (tag != 0) px = drawPill(c, LiveTags.text(tag), px, y, tag == LiveTags.LIVE_TAG ? 0xFFE0352B : tag >= LiveTags.PREMIERE_TAG ? 0xFF9A6A00 : LiveTheme.chip()) + 14 * k;
            StringBuilder facts = new StringBuilder();
            if (tag == LiveTags.REPEAT_TAG && !firstOn.isEmpty()) facts.append(firstOn);
            if (info != null && !info.year.isEmpty()) facts.append(facts.length() > 0 ? "  ·  " : "").append(info.year);
            if (info != null && !info.genres.isEmpty()) facts.append(facts.length() > 0 ? "  ·  " : "").append(info.genres);
            if (facts.length() > 0) {
                String f = facts.toString();
                c.drawText(ellipsize(f, meta, 760 * k), px + 4 * k, y + 15 * k + Ui.halfCap(meta), meta);
                px += Math.min(760 * k, meta.measureText(f)) + 28 * k;
            }
            if (info != null && !info.imdb.isEmpty()) {
                drawImdb(c, info.imdb, px, y + 15 * k + Ui.halfCap(star), star.getTextSize(), k);
            } else if (info != null && info.votes >= 5 && info.score > 0) {
                String s = "★ " + String.format(Locale.ROOT, "%.1f", info.score);
                c.drawText(s, px, y + 15 * k + Ui.halfCap(star), star);
                px += star.measureText(s) + 10 * k;
                c.drawText("TMDB", px, y + 15 * k + Ui.halfCap(body), body);
            }

            // The episode (its season and number on a chip, then its title), the synopsis (the guide's, else TMDB's) up
            // to five lines, the cast under it.
            y += 70 * k;
            LiveEpisode ep = LiveEpisode.of(getContext(), show, true, this::postInvalidate);
            if (ep != null) {
                LiveEpisode.draw(c, ep, x, y + episode.getTextSize() * 0.8f, episode, TEXT_W * k, k);
                y += episode.getTextSize() * 1.9f;
            }
            String own = LiveNames.about(getContext(), show.title, ep == null ? show.about : LiveEpisode.aboutWithout(show.about, show.sub));
            String text = !own.isEmpty() ? own : info != null ? info.overview : "";
            if (!text.equals(aboutText)) {
                aboutText = text;
                about = text.isEmpty() ? null : StaticLayout.Builder.obtain(text, 0, text.length(), aboutPaint, Math.round(TEXT_W * k))
                        .setMaxLines(5).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(6 * k, 1)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
            }
            if (about != null) {
                c.save();
                c.translate(x, y);
                about.draw(c);
                c.restore();
                y += about.getHeight() + 20 * k;
            } else if (info == null && !searched) {
                y += 20 * k;
            }
            if (info != null && !info.cast.isEmpty()) {
                y += 28 * k;
                c.drawText(ellipsize(Ui.tr("Elenco: ", "Starring: ") + info.cast, body, TEXT_W * k), x, y, body);
            }

            // The buttons.
            float by = Math.max(y + 56 * k, 640 * k), bh = 76 * k;
            float bx = x;
            for (int i = 0; i < labels.size(); i++) {
                boolean on = row == 0 && i == button;
                String l = labels.get(i);
                float tw = label.measureText(l), bw = tw + 108 * k;
                box.set(bx, by, bx + bw, by + bh);
                fill.setColor(on ? LiveTheme.tile : LiveTheme.surface | 0x0A000000);
                c.drawRoundRect(box, bh / 2 * Math.min(1, LiveTheme.round), bh / 2 * Math.min(1, LiveTheme.round), fill);
                Symbols.draw(getContext(), c, icons.get(i), bx + 46 * k, by + bh / 2, 30 * k, on ? LiveTheme.ink : LiveTheme.pg(0xFFF5F5F7));
                c.drawText(l, bx + 76 * k, by + bh / 2 + Ui.halfCap(label), on ? labelOn : label);
                bx += bw + 18 * k;
                if (bx > 1800 * k) break;
            }

            // When it's on again.
            float ay = by + bh + 76 * k;
            c.drawText(Ui.tr("Outras vezes na grade", "More airings"), x, ay, head);
            ay += 22 * k;
            if (airShows.isEmpty()) {
                c.drawText(searched ? Ui.tr("Não passa de novo nos próximos dias", "Not on again in the next few days")
                        : Ui.tr("Procurando…", "Looking…"), x, ay + 40 * k, body);
            }
            float rh = 58 * k;
            int fits = Math.max(1, (int) ((h - 30 * k - ay) / rh)), first = Math.max(0, row - fits);     // scrolled to the focus
            for (int i = first; i < airShows.size() && i < first + fits; i++) {
                float ry = ay + (i - first) * rh;
                float on = row == i + 1 ? 1 : 0;
                if (on > 0.01f) {
                    box.set(x - 20 * k, ry, x + TEXT_W * k, ry + rh - 6 * k);
                    fill.setColor(Ui.alpha(LiveTheme.surface | 0x0A000000, on));
                    c.drawRoundRect(box, 14 * k * LiveTheme.round, 14 * k * LiveTheme.round, fill);
                }
                Xtream.Program p = airShows.get(i);
                float ty = ry + (rh - 6 * k) / 2 + Ui.halfCap(airTime);
                c.drawText(when(p), x, ty, airTime);
                Xtream.Channel ch = airChannels.get(i);
                textAndTag(c, (ch.num > 0 ? ch.num + "  " : "") + names.name(ch), names.tag(ch), LiveBadge.of(getContext(), ch), x + 360 * k, ty, airName, 560 * k);
            }
            c.restore();
            if (moving) postInvalidateOnAnimation(); else last = 0;
        }

        /** A small tag at x (its top at y); returns its right edge. */
        private float drawPill(Canvas c, String text, float x, float y, int color) {
            float tw = pill.measureText(text), pw = tw + 26 * k, ph = 34 * k;
            fill.setColor(color);
            c.drawRoundRect(x, y, x + pw, y + ph, 8 * k, 8 * k, fill);
            c.drawText(text, x + 13 * k, y + ph / 2 + Ui.halfCap(pill), pill);
            return x + pw;
        }

        /**
         * `text` at `x`, then its country tag, then the channel's resolution badge ("" none); all within `room` (the text
         * cut short, never the tag or the badge). Returns where they end.
         */
        private float textAndTag(Canvas c, String text, String tag, String badge, float x, float base, Paint p, float room) {
            LiveCountry.label(p, tagPaint);
            float tagW = LiveCountry.tagWidth(tag, p, tagPaint, k) + LiveBadge.width(badge, p, k);
            String t = ellipsize(text, p, Math.max(1, room - tagW));
            c.drawText(t, x, base, p);
            float end = x + p.measureText(t);
            if (!tag.isEmpty()) end = LiveCountry.drawTag(c, tag, end + 12 * k, base, p, tagPaint, k);
            return badge.isEmpty() ? end : LiveBadge.drawInline(c, badge, end + 12 * k, base, p, k);
        }

        private String ellipsize(String s, Paint p, float width) {
            fit.set(p);
            return TextUtils.ellipsize(s, fit, Math.max(1, width), TextUtils.TruncateAt.END).toString();
        }
    }

    private static final Paint IMDB_BOX = new Paint(Paint.ANTI_ALIAS_FLAG), IMDB_WORD = new Paint(Paint.ANTI_ALIAS_FLAG),
            IMDB_SCORE = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * IMDb's badge as Glassio draws it (a yellow "IMDb" box, the rating after it in white), its text on [baseline] at the
     * size of the line it sits in. Returns where it ends.
     */
    static float drawImdb(android.graphics.Canvas c, String score, float x, float baseline, float size, float k) {
        IMDB_WORD.setTypeface(Ui.semibold); IMDB_WORD.setFakeBoldText(true);
        IMDB_WORD.setTextSize(size * 0.68f);
        IMDB_WORD.setColor(0xFF000000);
        IMDB_BOX.setColor(0xFFF5C518);
        IMDB_SCORE.setTypeface(Ui.semibold);
        IMDB_SCORE.setTextSize(size);
        IMDB_SCORE.setColor(LiveTheme.pg(0xFFFFFFFF));
        float padX = 6 * k, w = IMDB_WORD.measureText("IMDb") + padX * 2, cap = size * 0.72f, h = cap + 8 * k;
        float top = baseline - cap - (h - cap) / 2;
        c.drawRoundRect(x, top, x + w, top + h, 5 * k, 5 * k, IMDB_BOX);
        c.drawText("IMDb", x + padX, top + h / 2 + Ui.halfCap(IMDB_WORD), IMDB_WORD);
        float sx = x + w + 8 * k;
        c.drawText(score, sx, baseline, IMDB_SCORE);
        return sx + IMDB_SCORE.measureText(score);
    }

    private static final Paint LIVE_FILL = new Paint(Paint.ANTI_ALIAS_FLAG), LIVE_WORD = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Glassio's LIVE pill (red, white lettering), its text on [baseline]. Returns where it ends. */
    static float drawPillG3(android.graphics.Canvas c, String w, int color, float x, float baseline, float k) {
        LIVE_FILL.setColor(color);
        LIVE_WORD.setTypeface(Ui.semibold);
        LIVE_WORD.setFakeBoldText(true);
        LIVE_WORD.setTextSize(15 * k);
        LIVE_WORD.setLetterSpacing(0.06f);
        LIVE_WORD.setColor(LiveTheme.pg(0xFFFFFFFF));
        float padX = 9 * k, h = 26 * k, cap = 15 * k * 0.72f, wd = LIVE_WORD.measureText(w) + padX * 2;
        float top = baseline - cap - (h - cap) / 2;
        c.drawRoundRect(x, top, x + wd, top + h, 6 * k, 6 * k, LIVE_FILL);
        c.drawText(w, x + padX, top + h / 2 + Ui.halfCap(LIVE_WORD), LIVE_WORD);
        return x + wd;
    }
}
