package com.glasslauncher.tv.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {
    @Test fun `an app paused in the background isn't a freeze`() {
        assertTrue(CrashLog.paused(16_800))
        assertTrue(CrashLog.paused(5_500))
    }

    @Test fun `a watcher that slept as long as it asked to goes on counting`() {
        assertFalse(CrashLog.paused(2_000))
        assertFalse(CrashLog.paused(3_200))     // a busy TV wakes it a little late
    }
}
