package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which channels go on playing as you leave Live TV (LiveKeep). */
class LiveKeepTest {
    private fun keeps(on: Boolean = true, screenOn: Boolean = true, buffer: Boolean = true, live: Boolean = true, guarded: Boolean = false, blocked: Boolean = false) =
        LiveKeep.keepable(on, screenOn, buffer, live, guarded, blocked)

    @Test fun `a channel at live through the buffer goes on`() = assertTrue(keeps())

    @Test fun `anything that should stop with the screen does`() {
        assertFalse("turned off in Settings", keeps(on = false))
        assertFalse("the TV going to sleep", keeps(screenOn = false))
        assertFalse("played straight, not through the buffer", keeps(buffer = false))
        assertFalse("paused or behind live", keeps(live = false))
        assertFalse("behind a PIN, a Kids profile, a past show", keeps(guarded = true))
        assertFalse("Multiview needs the streams", keeps(blocked = true))
    }

    @Test fun `only the screen just left counts`() {
        assertTrue(LiveKeep.fresh(1_000, 1_500))
        assertFalse(LiveKeep.fresh(1_000, 60_000))
        assertFalse("before a restart", LiveKeep.fresh(90_000, 1_000))
    }

    @Test fun `sound the TV has one way out for isn't played twice`() {
        assertTrue(LiveKeep.overlaps("audio/mp4a-latm"))
        assertTrue("no sound, or not known yet", LiveKeep.overlaps(null))
        assertFalse("Dolby, sent on as it is", LiveKeep.overlaps("audio/ac3"))
    }

    @Test fun `more to run through unseen, more time for it`() {
        assertEquals("on a whole picture already", 0, LiveKeep.leadMore(0))
        assertTrue(LiveKeep.leadMore(2_000) > LiveKeep.leadMore(500))
    }

    @Test fun `it goes on from what was on screen, with a little in hand and never far behind`() {
        assertEquals("a second on", 91_000, LiveKeep.goOnAt(90_000, 1_000, 0, 100_000))
        assertEquals("not past what's in hand", 96_000, LiveKeep.goOnAt(99_000, 3_000, 0, 100_000))
        assertEquals("half a minute behind: none of it skipped", 71_000, LiveKeep.goOnAt(70_000, 1_000, 0, 100_000))
        assertEquals("not minutes behind", 140_000, LiveKeep.goOnAt(30_000, 1_000, 0, 200_000))
        assertEquals("only just started: from its beginning", 0, LiveKeep.goOnAt(500, 200, 0, 1_000))
    }
}
