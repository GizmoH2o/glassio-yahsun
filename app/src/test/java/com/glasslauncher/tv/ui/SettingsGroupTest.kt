package com.glasslauncher.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Settings' list: a heading where each group of pages starts, none inside one. */
class SettingsGroupTest {
    @Test fun `each group starts with its heading`() {
        assertEquals("Home & look", settingsGroup("Home"))
        assertEquals("Watching", settingsGroup("Catalogs"))
        assertEquals("Accounts & this TV", settingsGroup("Accounts & Home Assistant"))
        assertEquals("Extras", settingsGroup("Cameras"))
    }

    @Test fun `pages inside a group have none`() {
        for (t in listOf("Look & motion", "Channels", "System", "Music", "About")) assertNull(t, settingsGroup(t))
    }
}
