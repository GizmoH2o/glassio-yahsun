package com.glasslauncher.tv.live

import com.glasslauncher.tv.live.LiveOverlay.Companion.JOIN_BAR
import com.glasslauncher.tv.live.LiveOverlay.Companion.JOIN_BUTTONS
import com.glasslauncher.tv.live.LiveOverlay.Companion.JOIN_ROW
import com.glasslauncher.tv.live.LiveOverlay.Companion.JOIN_SCORE
import com.glasslauncher.tv.live.LiveOverlay.Companion.joinedStep
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Apple TV look's player: where Up and Down go between its buttons, its progress line and its channel row. */
class LiveJoinedPlayerTest {
    private fun walk(from: Int, down: Boolean, score: Boolean, bar: Boolean): List<Int> {
        val out = arrayListOf(from)
        while (true) {
            val to = joinedStep(out.last(), down, score, bar)
            if (to == out.last()) return out
            out.add(to)
        }
    }

    @Test fun `down goes through everything to the row, and up all the way back`() {
        val all = listOf(JOIN_SCORE, JOIN_BUTTONS, JOIN_BAR, JOIN_ROW)
        assertEquals(all, walk(JOIN_SCORE, true, true, true))
        assertEquals(all.reversed(), walk(JOIN_ROW, false, true, true))
    }

    @Test fun `without a line to go along it is left out`() {
        assertEquals(listOf(JOIN_BUTTONS, JOIN_ROW), walk(JOIN_BUTTONS, true, false, false))
        assertEquals(listOf(JOIN_ROW, JOIN_BUTTONS), walk(JOIN_ROW, false, false, false))
    }
}
