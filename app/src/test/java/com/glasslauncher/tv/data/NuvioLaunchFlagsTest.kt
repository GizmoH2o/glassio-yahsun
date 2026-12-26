package com.glasslauncher.tv.data

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test

class NuvioLaunchFlagsTest {
    private val afresh = setOf("official", "stremio")

    @Test fun `the official Nuvio and Stremio start their screen afresh, as they ignore a link while on a title's page`() {
        for (t in afresh) assertEquals(t, Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK, NuvioLaunch.flagsFor(t))
    }

    @Test fun `every other app is brought forward as it is`() {
        for (t in NuvioLaunch.TARGETS.keys - afresh)
            assertEquals(t, Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP, NuvioLaunch.flagsFor(t))
    }
}
