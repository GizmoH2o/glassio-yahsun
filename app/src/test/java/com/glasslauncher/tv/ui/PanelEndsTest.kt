package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which rows of a page of settings start and end a panel (Motion › Apple TV). */
class PanelEndsTest {
    private val breaks = listOf(false, false, true, false, true, true, false, false)
    @Test fun ends() = assertEquals(listOf(true to false, false to true, true to true, true to false, false to true),
        listOf(0, 1, 3, 6, 7).map { panelEnds(breaks, it) })
}
