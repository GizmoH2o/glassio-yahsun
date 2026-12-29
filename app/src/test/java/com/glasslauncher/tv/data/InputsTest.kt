package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** What Home's Inputs row says of each. */
class InputsTest {
    @Test fun `the picture is of what's plugged in`() {
        val by = mapOf("PlayStation 5" to "game", "Xbox Series X" to "game", "Apple TV" to "box", "Sky Q" to "box", "UBP-X700" to "disc", "Soundbar" to "sound",
            "Denon AVR" to "sound", "MacBook" to "computer", "HDMI 1" to "plug", "" to "plug")
        for ((name, kind) in by) assertEquals(name, kind, Inputs.kind(name))
    }

    @Test fun `and whether it's on`() {
        assertEquals(listOf("Ready", "Asleep", "Nothing plugged in", ""), listOf(0, 1, 2, null).map(Inputs::stateWords))
    }

    @Test fun `its socket by its name`() {
        assertEquals(listOf(2, 1, 3, null), listOf("HDMI 2", "hdmi1", "HDMI3 (ARC)", "PlayStation 5").map(Inputs::portOf))
    }

    private val report = """
  mDeviceInfos:
    CEC: logical_address: 0x00 device_type: 0 cec_version: 5 vendor_id: 1 display_name: The TV power_status: 0 physical_address: 0x0000 port_id: 0
    CEC: logical_address: 0x05 device_type: 5 cec_version: 5 vendor_id: 2 display_name: Bar 500 power_status: 1 physical_address: 0x3000 port_id: 3
    CEC: logical_address: 0x04 device_type: 4 cec_version: 5 vendor_id: 3 display_name: Apple TV power_status: 1 physical_address: 0x3100 port_id: 3
  mCecSwitches:
"""
    private val ports = listOf(Inputs.Input("tv:a", "HDMI 1", 1), Inputs.Input("tv:b", "Den", 2), Inputs.Input("tv:c", "HDMI 3", 3))

    @Test fun `a socket is named after what's in it, the player before the soundbar it goes through`() {
        val seen = Inputs.cecList(report)
        assertEquals(listOf("Bar 500" to "sound", "Apple TV" to "box"), seen.map { it.label to it.what })
        val got = Inputs.named(ports, seen, emptyList()) { 0 }
        assertEquals(listOf("HDMI 1", "Den", "Apple TV"), got.map { it.label })
        assertEquals(listOf("tv:a", "tv:b", "tv:c"), got.map { it.id })
        assertEquals("sound", Inputs.kind("V20x", "sound"))
    }

    @Test fun `a sleeping device keeps its name, an empty socket doesn't`() {
        val known = listOf(Inputs.Input("tv:a", "PS5", 1, "box"))
        fun one(state: Int?, seen: List<Inputs.Input>) = Inputs.named(ports, seen, known) { state }[0].label
        val other = Inputs.cecList(report)
        assertEquals("PS5", one(1, other))
        assertEquals("PS5", one(0, emptyList()))
        assertEquals("HDMI 1", one(0, other))
        assertEquals("HDMI 1", one(2, emptyList()))
    }
}
