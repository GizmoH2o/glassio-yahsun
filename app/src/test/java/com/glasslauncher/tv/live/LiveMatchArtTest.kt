package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A match picture's pill (never a result on a listing that isn't on now) and when a crest needs a light glow. */
class LiveMatchArtTest {
    companion object {
        private fun match(state: String): LiveMatchCards.Match {
            val m = LiveMatchCards.Match()
            m.state = state
            m.homeScore = 2
            m.awayScore = 3
            m.clock = if (state == "post") "Final" else "63'"
            return m
        }
    }

    @Test
    fun theScoreOnlyWhileTheListingIsOn() {
        assertEquals("LIVE  ·  2–3 · 63'", LiveMatchArt.pill(match("in"), true))
        assertEquals("Final 2–3", LiveMatchArt.pill(match("post"), true))
    }

    /** A replay still to come, or a catch-up of a finished game: no result given away. */
    @Test
    fun noResultOnAReplayOrACatchUp() {
        assertEquals("", LiveMatchArt.pill(match("post"), false))
        assertEquals("", LiveMatchArt.pill(match("in"), false))
    }

    /** Luminance 0..1 of a crest's colour against its half's: too close, it gets a light glow instead of a shadow. */
    @Test
    fun aDarkCrestOnADarkHalfGlows() {
        assertTrue(LiveMatchArt.needsGlow(0xFF0B1F3A.toInt(), 0xFF041E42.toInt()))     // navy crest, navy half
        assertFalse(LiveMatchArt.needsGlow(0xFFF5F5F5.toInt(), 0xFF041E42.toInt()))    // white crest, navy half
        assertTrue(LiveMatchArt.needsGlow(0xFFC8102E.toInt(), 0xFFC8102E.toInt()))     // red on red
    }
}
