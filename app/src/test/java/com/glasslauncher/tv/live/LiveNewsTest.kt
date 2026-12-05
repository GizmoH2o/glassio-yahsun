package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which channels are news channels, and one card per channel however many copies the playlist has. */
class LiveNewsTest {
    @Test fun newsChannels() {
        assertTrue(LiveNews.isNews("UK: Sky News HD", ""))
        assertTrue(LiveNews.isNews("CNN International", ""))
        assertTrue(LiveNews.isNews("Al Jazeera English", ""))
        assertTrue(LiveNews.isNews("Channel 4", "UK | News"))
        assertFalse(LiveNews.isNews("Sky Sports News", ""))
        assertFalse(LiveNews.isNews("Sky Cinema", "UK | Movies"))
        assertFalse(LiveNews.isNews("Newcastle TV", ""))
        // Radio stations in the playlist: no picture, nothing to watch.
        assertFalse(LiveNews.isNews("Radio: FOX News Channel", ""))
        assertFalse(LiveNews.isNews("BBC Radio 5 Live", ""))
        assertFalse(LiveNews.isNews("CNBC", "Radio | USA"))
    }

    @Test fun oneCardPerChannel() {
        assertEquals(LiveNews.key("UK: Sky News HD"), LiveNews.key("Sky News FHD"))
        assertEquals(LiveNews.key("|UK| BBC NEWS 4K"), LiveNews.key("BBC News"))
        assertFalse(LiveNews.key("BBC News") == LiveNews.key("BBC World News"))
    }
}
