package com.glasslauncher.tv.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which menu choices read red: what removes or can't simply be undone, not what Show undoes. */
class DestructiveChoiceTest {
    @Test fun `removing, deleting and signing out read red`() {
        for (l in listOf("Remove from My List", "Delete recording", "Sign out", "Clear recent searches", "Uninstall", "Stop following")) assertTrue(l, destructiveChoice(l))
    }

    @Test fun `hiding doesn't, nor the plain choices`() {
        for (l in listOf("Hide", "Hide from dock", "Hide this row", "Show in dock", "App info", "Move", "Lock")) assertFalse(l, destructiveChoice(l))
    }
}
