package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** An apps row's place on the page is kept through float noise, so the page's move isn't restarted every frame. */
class KeepRowTest {
    @Test fun `a new row is kept`() {
        val rows = HashMap<Int, Pair<Float, Float>>()
        keepRow(rows, 5, 3386f, 3621f)
        assertEquals(3386f to 3621f, rows[5])
    }

    @Test fun `noise from adding the page's offset back changes nothing`() {
        val rows = HashMap<Int, Pair<Float, Float>>()
        keepRow(rows, 5, 3385.9998f, 3620.9998f)
        val kept = rows[5]
        keepRow(rows, 5, 3386.0002f, 3621.0002f)
        keepRow(rows, 5, 3386.0f, 3621.0f)
        assertSame(kept, rows[5])
    }

    @Test fun `a row that really moved is updated`() {
        val rows = HashMap<Int, Pair<Float, Float>>()
        keepRow(rows, 5, 3386f, 3621f)
        keepRow(rows, 5, 3629f, 3864f)
        assertEquals(3629f to 3864f, rows[5])
        keepRow(rows, 5, 3629f, 3866f)      // a taller row: its bottom alone moved
        assertEquals(3629f to 3866f, rows[5])
    }
}
