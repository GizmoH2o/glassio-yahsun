package com.glasslauncher.tv.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

class HaPictureTest {
    private val ha = "http://ha.local:8123"

    @Test fun `the token goes to Home Assistant only`() {
        assertEquals("$ha/api/image_proxy/image.x?token=1" to true, HaPicture.where("$ha/", "/api/image_proxy/image.x?token=1"))
        assertEquals(true, HaPicture.where(ha, "http://HA.local:8123/a.jpg")!!.second)
        for (other in listOf("http://ha.local.evil.example:8123/a", "http://ha.local/a", "https://ha.local:8123/a", "http://ha.local:81234/a", "http://ha.local:8123@evil.example/a", "http://x@ha.local:8123/a"))
            assertTrue(other, HaPicture.where(ha, other)?.second != true)
    }

    @Test fun `what isn't an address`() {
        for (bad in listOf("", "door.jpg", "file:///data/x", "//evil.example/a", "rtsp://cam/1", "javascript:1")) assertNull(bad, HaPicture.where(ha, bad))
        assertNull(HaPicture.where("", "/api/image"))
        assertEquals("https://example.com/a.jpg" to false, HaPicture.where("", "https://example.com/a.jpg"))
    }

    /** A pretend ONVIF camera: what it's asked, and whether the sign-in is right. */
    @Test fun `a camera is moved, stopped and sent to a preset`() {
        val asked = CopyOnWriteArrayList<String>()
        val s = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        val at = "http://127.0.0.1:${s.localPort}"
        Thread {
            while (true) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                c.use {
                    val i = it.getInputStream().buffered()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) head.append(i.read().toChar())
                    val n = Regex("(?i)content-length: (\\d+)").find(head)!!.groupValues[1].toInt()
                    val body = String(i.readNBytes(n))
                    fun tag(t: String) = Regex("<$t[^>]*>([^<]*)</$t>").find(body)?.groupValues?.get(1)
                    val made = tag("Created")
                    if (made != null) {
                        val d = MessageDigest.getInstance("SHA-1").digest(Base64.getDecoder().decode(tag("Nonce")) + made.toByteArray() + "p@ss".toByteArray())
                        asked += if (tag("Username") == "admin" && tag("Password") == Base64.getEncoder().encodeToString(d)) "signed" else "BAD SIGN-IN"
                    }
                    asked += body.substringAfter("<s:Body>").substringBefore("</s:Body>")
                    val out = when {
                        "GetSystemDateAndTime" in body -> "<tt:UTCDateTime><tt:Time><tt:Hour>10</tt:Hour><tt:Minute>5</tt:Minute><tt:Second>1</tt:Second></tt:Time><tt:Date><tt:Year>2026</tt:Year><tt:Month>1</tt:Month><tt:Day>2</tt:Day></tt:Date></tt:UTCDateTime>"
                        "GetCapabilities" in body -> "<tt:Media><tt:XAddr>$at/media</tt:XAddr></tt:Media><tt:PTZ><tt:XAddr>$at/ptz</tt:XAddr></tt:PTZ>"
                        "GetProfiles" in body -> "<trt:Profiles token=\"P1\"><tt:PTZConfiguration/></trt:Profiles>"
                        "GetPresets" in body -> "<tptz:Preset token=\"7\"><tt:Name>Gate</tt:Name></tptz:Preset>"
                        else -> "<ok/>"
                    }.toByteArray()
                    it.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(out); flush() }
                }
            }
        }.apply { isDaemon = true }.start()
        s.use {
            val o = Ptz.Onvif.of("rtsp://admin:p%40ss@127.0.0.1:554/s1?onvif=${s.localPort}")!!
            o.connect()
            assertEquals(listOf("7" to "Gate"), o.presets())
            o.move(-0.5f, 0f, 0f); o.stop(); o.preset("7")
        }
        assertTrue(asked.toString(), "BAD SIGN-IN" !in asked && "signed" in asked)
        assertTrue(asked.any { "ContinuousMove" in it && "<tptz:ProfileToken>P1" in it && "x=\"-0.5\" y=\"0.0\"" in it })
        assertTrue(asked.any { it.startsWith("<tptz:Stop>") } && asked.any { "GotoPreset" in it && "PresetToken>7<" in it })
    }
}
