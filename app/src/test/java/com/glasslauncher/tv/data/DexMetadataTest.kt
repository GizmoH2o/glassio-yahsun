package com.glasslauncher.tv.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** An update's dex metadata: the profile, as Android's installer looks for it (a zip with primary.prof, stored). */
class DexMetadataTest {
    @Test fun `the profile goes in as primary dot prof, stored`() {
        val prof = File.createTempFile("prof", ".prof").apply { writeBytes(byteArrayOf(0x70, 0x72, 0x6f, 0, 0x30, 0x31, 0x35, 0, 1, 2, 3)) }
        val dm = File.createTempFile("update", ".dm")
        DexMetadata.zip(prof, dm)
        ZipFile(dm).use { z ->
            val entries = z.entries().toList()
            assertEquals(listOf("primary.prof"), entries.map { it.name })
            assertEquals(ZipEntry.STORED, entries[0].method)
            assertArrayEquals(prof.readBytes(), z.getInputStream(entries[0]).readBytes())
        }
    }

    @Test fun `its name goes with the APK's`() {
        assertEquals("glass-update.dm", DexMetadata.nameFor("glass-update.apk"))
        assertEquals("base.dm", DexMetadata.nameFor("base.apk"))
    }
}
