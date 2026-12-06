package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picture cache's size: what it holds is only added up when the TV is short of space. */
class StorageTest {
    private val gb = 1024L * 1024 * 1024

    @Test fun `room enough gives the chosen size, without adding up the cache`() {
        var walked = false
        assertEquals(gb, Storage.cacheLimit(gb, free = 10 * gb) { walked = true; 0L })
        assertFalse(walked)
    }

    @Test fun `short of space, what it holds counts, never under 256 MB`() {
        var walked = false
        assertEquals(gb / 2, Storage.cacheLimit(gb, free = Storage.RESERVE + gb / 4) { walked = true; gb / 4 })
        assertTrue(walked)
        assertEquals(256L * 1024 * 1024, Storage.cacheLimit(gb, free = Storage.RESERVE) { 0L })
    }
}
