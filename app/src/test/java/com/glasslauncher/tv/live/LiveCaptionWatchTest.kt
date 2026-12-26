package com.glasslauncher.tv.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveCaptionWatchTest {
    private val wait = LiveCaptionWatch.WAIT

    @Test fun saysSoOnlyAfterAWhileOfPlaying() {
        val w = LiveCaptionWatch()
        w.on(1, 0, true, 1000)
        assertFalse(w.silent(1000 + wait - 1))
        assertTrue(w.silent(1000 + wait))
    }

    @Test fun loadingAndPausesDoNotCount() {
        val w = LiveCaptionWatch()
        w.on(1, 0, true, 0)
        w.on(1, 0, false, 10_000)
        assertFalse(w.silent(500_000))
        w.on(1, 0, true, 500_000)
        assertFalse(w.silent(500_000 + wait - 10_001))
        assertTrue(w.silent(500_000 + wait - 10_000))
    }

    @Test fun oneCaptionIsEnoughForTheChannel() {
        val w = LiveCaptionWatch()
        w.on(1, 0, true, 0)
        w.came()
        assertFalse(w.silent(10 * wait))
        w.on(1, -1, false, 10 * wait)       // the stream starts again: still the channel that has them
        w.on(1, 0, true, 10 * wait)
        assertFalse(w.silent(20 * wait))
        w.on(2, 0, true, 20 * wait)         // another channel: from the start
        assertFalse(w.silent(20 * wait + 1))
        assertTrue(w.silent(21 * wait))
    }

    @Test fun offIsNeverSilent() {
        val w = LiveCaptionWatch()
        w.on(1, -1, true, 0)
        assertFalse(w.silent(10 * wait))
    }

    @Test fun toldOnceAndOnlyWhenTurnedOnByHand() {
        val w = LiveCaptionWatch()
        w.on(1, 0, true, 0)
        assertFalse(w.tell(wait))
        w.asked()
        assertFalse(w.tell(wait - 1))
        assertTrue(w.tell(wait))
        assertFalse(w.tell(wait + 1))
        w.asked()
        w.on(2, 0, true, 2 * wait)          // moved on
        assertFalse(w.tell(10 * wait))
    }
}
