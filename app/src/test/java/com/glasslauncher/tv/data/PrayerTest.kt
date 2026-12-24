package com.glasslauncher.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prayer times against aladhan.com's for the same place and method (the numbers are upstream Glassio's test's), and the guest Wi-Fi's code. */
class PrayerTest {
    private val d = java.time.LocalDate.of(2026, 12, 1)
    private fun check(method: String, hanafi: Boolean, want: List<String>) {
        val got = Prayer.times(d, 31.04, 46.26, 3.0, Prayer.method(method), hanafi).map { Prayer.clock(it, true) }
        for (i in want.indices) {
            val (a, b) = listOf(want[i], got[i]).map { it.split(':').let { (h, m) -> h.toInt() * 60 + m.toInt() } }
            assertTrue("$method ${Prayer.NAMES[i]}: $got against $want", kotlin.math.abs(a - b) <= 1)
        }
    }

    @Test fun `the methods`() {
        check("mwl", false, listOf("05:10", "06:35", "11:44", "14:34", "16:52", "18:13"))
        check("makkah", false, listOf("05:07", "06:35", "11:44", "14:34", "16:52", "18:22"))
        check("tehran", false, listOf("05:11", "06:35", "11:44", "14:34", "17:11", "17:58"))
        check("mwl", true, listOf("05:10", "06:35", "11:44", "15:16", "16:52", "18:13"))
        check("turkey", false, listOf("05:10", "06:28", "11:49", "14:38", "16:59", "18:13"))
    }

    @Test fun `the next one, past midnight too, and never sunrise`() {
        val t = listOf<Double?>(310.0, 395.0, 704.0, 874.0, 1012.0, 1093.0)
        assertEquals(2 to 384.0, Prayer.next(t, 311.0, 320.0))
        assertEquals(6 to 311.0 + 40.0, Prayer.next(t, 311.0, 1400.0))
        assertNull(Prayer.next(List(6) { null }, null, 10.0))
        assertEquals("20 min", Prayer.left(19.2)); assertEquals("1 h", Prayer.left(60.0)); assertEquals("1 h 20 min", Prayer.left(80.0)); assertEquals("1 min", Prayer.left(0.1))
    }

    @Test fun `the guest Wi-Fi's code`() {
        assertEquals("WIFI:T:WPA;S:Home;P:secret 1;;", GuestWifi.text("Home", "secret 1", false))
        assertEquals("WIFI:T:WPA;S:a\\;b\\:c;P:x\\\\y\\,\\\"z;;", GuestWifi.text("a;b:c", "x\\y,\"z", false))
        assertEquals("WIFI:T:nopass;S:Home;;", GuestWifi.text("Home", "left over", true))
        assertNull(GuestWifi.text("Home", "", false)); assertNull(GuestWifi.text(" ", "x", false))
    }

    @Test fun `an app the TV needs is never on the unneeded list`() {
        for (a in Debloat.LIST) for (n in Debloat.NEVER)
            assertTrue(a.pkg, if (a.pkg.endsWith("*")) !n.startsWith(a.pkg.dropLast(1)) else n != a.pkg)
    }
}
