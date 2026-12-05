package com.glasslauncher.tv.live;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** A match picture's pill (never a result on a listing that isn't on now) and when a crest needs a light glow. */
public class LiveMatchArtTest {
    private static LiveMatchCards.Match match(String state) {
        LiveMatchCards.Match m = new LiveMatchCards.Match();
        m.state = state;
        m.homeScore = 2;
        m.awayScore = 3;
        m.clock = state.equals("post") ? "Final" : "63'";
        return m;
    }

    @Test
    public void theScoreOnlyWhileTheListingIsOn() {
        assertEquals("LIVE  ·  2–3 · 63'", LiveMatchArt.pill(match("in"), true));
        assertEquals("Final 2–3", LiveMatchArt.pill(match("post"), true));
    }

    /** A replay still to come, or a catch-up of a finished game: no result given away. */
    @Test
    public void noResultOnAReplayOrACatchUp() {
        assertEquals("", LiveMatchArt.pill(match("post"), false));
        assertEquals("", LiveMatchArt.pill(match("in"), false));
    }

    /** Luminance 0..1 of a crest's colour against its half's: too close, it gets a light glow instead of a shadow. */
    @Test
    public void aDarkCrestOnADarkHalfGlows() {
        assertTrue(LiveMatchArt.needsGlow(0xFF0B1F3A, 0xFF041E42));     // navy crest, navy half
        assertFalse(LiveMatchArt.needsGlow(0xFFF5F5F5, 0xFF041E42));    // white crest, navy half
        assertTrue(LiveMatchArt.needsGlow(0xFFC8102E, 0xFFC8102E));     // red on red
    }
}
