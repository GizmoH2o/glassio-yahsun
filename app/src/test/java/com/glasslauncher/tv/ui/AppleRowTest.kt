package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Apple TV's motion: a row moves only as far as shows the whole selected card, the margin kept from either edge. */
class AppleRowTest {
    private fun move(at: Float, size: Float = 220f) = appleRowMove(at, size, 1920f, 80f)

    @Test fun aCardInViewDoesNotMoveTheRow() {
        assertEquals(0f, move(80f), 0f)
        assertEquals(0f, move(800f), 0f)
        assertEquals(0f, move(1620f), 0f)       // ends exactly at the margin
    }

    @Test fun aCardPastAnEdgeComesJustInsideIt() {
        assertEquals(200f, move(1820f), 0f)
        assertEquals(-256f, move(-176f), 0f)
    }

    @Test fun aCardWiderThanTheRowShowsItsStart() = assertEquals(20f, move(100f, 1900f), 0f)
}
