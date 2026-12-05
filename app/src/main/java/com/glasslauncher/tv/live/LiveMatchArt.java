package com.glasslauncher.tv.live;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A match's picture (Settings › Home › Match cards), wherever a listing is a match: Live TV's cards, the Sport page, the
 * guide, catch-up, search and recordings. Split on a slant in its teams' colours with each crest on its half, the
 * league's logo and name at the top left, and a pill at the bottom: LIVE and the score while it's on, the result after,
 * when it starts before (none for a team kept spoiler-free). Drawn once per state, kept a while.
 */
public final class LiveMatchArt {
    private LiveMatchArt() {}

    public static final int W = 640, H = 360;

    private static final Map<String, Bitmap> MEMORY = new LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > 16;     // about 0.9 MB each: kept small, in each of the two processes
        }
    };

    /**
     * The match drawn for a listing (`onNow`: the listing is on now), or null while its crests load (`loaded` runs, on a
     * background thread, when one comes in).
     */
    public static Bitmap of(Context c, LiveMatchCards.Match m, boolean onNow, Runnable loaded) {
        if (m == null || !m.drawable()) return null;
        Bitmap home = LiveLogos.get(c, m.homeLogo, loaded), away = LiveLogos.get(c, m.awayLogo, loaded);
        if (home == null || away == null) return null;
        Bitmap league = m.leagueLogo.isEmpty() ? null : LiveLogos.get(c, m.leagueLogo, loaded);
        String pill = pill(m, onNow);
        String key = m.homeLogo + "|" + m.awayLogo + "|" + m.homeColor + "|" + m.awayColor + "|" + pill + "|" + m.league + "|" + (league != null);
        synchronized (MEMORY) {
            Bitmap b = MEMORY.get(key);
            if (b != null) return b;
        }
        Bitmap b = draw(m, home, away, league, pill);
        synchronized (MEMORY) {
            MEMORY.put(key, b);
        }
        return b;
    }

    /**
     * The pill's words: LIVE · 2–1 · 63' while it's on, FT 2–1 after, Starts 7:30 PM before; "" for none. A score only
     * on a listing that is on now: a replay still to come, or a catch-up of a finished game, never gives the result away.
     */
    public static String pill(LiveMatchCards.Match m, boolean onNow) {
        if (!m.state.equals("pre") && !onNow) return "";
        String p = m.pill();
        if (p.isEmpty()) return "";
        return m.state.equals("in") ? Ui.tr("AO VIVO", "LIVE") + "  ·  " + p : p;
    }

    /** Whether a crest (its colour) is too close to its half's to stand out: it gets a light glow, not a dark shadow. */
    static boolean needsGlow(int crest, int half) {
        return Math.abs(luma(crest) - luma(half)) < 0.3f;
    }

    private static float luma(int c) {
        return (0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255)) / 255f;
    }

    /** A crest's colour: the average of what's drawn (its see-through parts left out), sampled on a grid. */
    private static int colourOf(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), n = 0;
        long r = 0, g = 0, bl = 0;
        for (int gy = 0; gy < 20; gy++) {
            for (int gx = 0; gx < 20; gx++) {
                int px = b.getPixel(Math.min(w - 1, gx * w / 20 + w / 40), Math.min(h - 1, gy * h / 20 + h / 40));
                if ((px >>> 24) < 128) continue;
                r += (px >> 16) & 255; g += (px >> 8) & 255; bl += px & 255; n++;
            }
        }
        return n == 0 ? 0xFFFFFFFF : 0xFF000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (bl / n);
    }

    private static Bitmap draw(LiveMatchCards.Match m, Bitmap home, Bitmap away, Bitmap league, String pill) {
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        // The two halves, the seam on a slant (as the mock-up: 57% across at the top, 43% at the bottom).
        c.drawColor(m.homeColor | 0xFF000000);
        Path awayHalf = new Path();
        awayHalf.moveTo(W * 0.57f, 0);
        awayHalf.lineTo(W, 0);
        awayHalf.lineTo(W, H);
        awayHalf.lineTo(W * 0.43f, H);
        awayHalf.close();
        p.setColor(m.awayColor | 0xFF000000);
        c.drawPath(awayHalf, p);
        c.drawColor(0x26000000);      // a touch darker, so the crests, the league and the pill stay clear
        // The crests, each on its half, a little below the middle.
        // Round each a soft dark shadow; a crest too close to its half's colour (Washington's navy on navy, Liverpool's red
        // on red) a soft light glow instead, so it still stands out.
        float crest = H * 0.40f;
        crest(c, home, m.homeColor, W * 0.25f, crest, p);
        crest(c, away, m.awayColor, W * 0.75f, crest, p);
        // The league at the top left: its logo on a small white disc, then its name.
        float x = W * 0.05f, top = H * 0.07f, disc = H * 0.12f;
        if (league != null) {
            p.setColor(Color.WHITE);
            c.drawCircle(x + disc / 2, top + disc / 2, disc / 2, p);
            fit(c, league, x + disc / 2, top + disc / 2, disc * 0.70f, p);
            x += disc + H * 0.025f;
        }
        if (!m.league.isEmpty()) {
            p.setColor(Color.WHITE);
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(H * 0.062f);
            p.setShadowLayer(H * 0.012f, 0, 0, 0x80000000);
            String name = ellipsize(m.league, p, W * 0.80f - x);
            c.drawText(name, x, top + disc / 2 - (p.ascent() + p.descent()) / 2, p);
            p.clearShadowLayer();
        }
        // The pill at the bottom, in the middle.
        if (!pill.isEmpty()) {
            p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(H * 0.058f);
            float tw = p.measureText(pill), ph = H * 0.105f, pw = tw + ph * 0.9f;
            RectF r = new RectF(W / 2f - pw / 2, H * 0.92f - ph, W / 2f + pw / 2, H * 0.92f);
            p.setColor(m.state.equals("in") ? 0xFFA32D2D : 0x99000000);
            c.drawRoundRect(r, ph / 2, ph / 2, p);
            p.setColor(Color.WHITE);
            c.drawText(pill, r.centerX() - tw / 2, r.centerY() - (p.ascent() + p.descent()) / 2, p);
        }
        return out;
    }

    private static void crest(Canvas c, Bitmap b, int half, float cx, float size, Paint p) {
        // A halo under it: the crest's own shape blurred, in white (a crest in its half's colour) or black. Drawn by hand:
        // a paint's shadow layer isn't drawn for a picture, so neither showed (Buffalo's blue bull on blue was lost).
        boolean glow = needsGlow(colourOf(b), half);
        float cy = H * 0.55f, k = Math.min(size / b.getWidth(), size / b.getHeight());
        float radius = H * (glow ? 0.045f : 0.03f) / k;      // in the crest's own pixels
        Paint blur = new Paint();
        blur.setMaskFilter(new android.graphics.BlurMaskFilter(Math.max(1f, radius), android.graphics.BlurMaskFilter.Blur.NORMAL));
        int[] off = new int[2];
        Bitmap halo = b.extractAlpha(blur, off);
        float w = b.getWidth() * k, h = b.getHeight() * k, left = cx - w / 2 + off[0] * k, top = cy - h / 2 + off[1] * k + (glow ? 0 : H * 0.008f);
        RectF dst = new RectF(left, top, left + halo.getWidth() * k, top + halo.getHeight() * k);
        Paint hp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        hp.setColor(glow ? 0xF0FFFFFF : 0xB0000000);
        c.drawBitmap(halo, null, dst, hp);
        if (glow) c.drawBitmap(halo, null, dst, hp);      // twice: strong enough round a crest in its half's colour
        halo.recycle();
        fit(c, b, cx, cy, size, p);
    }

    /** `b` fitted into a `size` square centred on (cx, cy), keeping its shape. */
    private static void fit(Canvas c, Bitmap b, float cx, float cy, float size, Paint p) {
        float k = Math.min(size / b.getWidth(), size / b.getHeight()), w = b.getWidth() * k, h = b.getHeight() * k;
        p.setColor(Color.WHITE);
        c.drawBitmap(b, null, new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), p);
    }

    private static String ellipsize(String s, Paint p, float room) {
        if (p.measureText(s) <= room) return s;
        String e = "…";
        int n = s.length();
        while (n > 1 && p.measureText(s, 0, n) + p.measureText(e) > room) n--;
        return s.substring(0, n).trim() + e;
    }

    // MARK: - Kept up to date

    private static volatile long askedAt;
    private static volatile boolean reading;

    /**
     * The boards read again when it's time, on a background thread (any page that shows listings asks; at most once a
     * minute); `read` runs when they were, so the pictures redraw.
     */
    public static void keepFresh(Context c, Runnable read) {
        long now = System.currentTimeMillis();
        if (reading || now - askedAt < 60_000L) return;
        askedAt = now;
        reading = true;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                if (LiveMatchCards.refresh(app) && read != null) read.run();
            } catch (RuntimeException e) {
                AppLog.w("match art: " + e.getMessage());
            } finally {
                reading = false;
            }
        }, "match-art").start();
    }

    /** Match pictures on (Settings › Home › Match cards: Team colours), read in either process. */
    public static boolean on(Context c) {
        return c.getSharedPreferences("glass", Context.MODE_PRIVATE).getBoolean("matchCards", true);
    }
}
