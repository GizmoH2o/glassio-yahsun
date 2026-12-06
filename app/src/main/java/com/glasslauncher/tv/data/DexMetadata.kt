package com.glasslauncher.tv.data

import android.content.Context
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * An update installed with its compile profile, so Android compiles Glassio as it installs it (as the Play Store's apps
 * are: "install-dm"). Installed without one, Glassio ran uncompiled ("verify") until Android's background compile,
 * which waits for the TV to sit idle and on this TV had never once run: a title's page then took this TV twice as
 * long to make (1.8 s of work on the screen's thread against 1.1 s compiled, its worst frame 490 ms against 238).
 *
 * The profile is the one in the APK (assets/dexopt/baseline.prof, Compose's and Glassio's own), put in this TV's
 * format by the profile installer's own writer, in a zip named as the APK (glass-update.apk: glass-update.dm).
 */
object DexMetadata {
    /** The .dm for [apk] (a downloaded update), next to it; null where the TV can't take one (or nothing came of it). */
    fun make(ctx: Context, apk: File): File? = runCatching {
        val pm = ctx.packageManager
        val ai = pm.getPackageArchiveInfo(apk.path, 0)?.applicationInfo ?: return null
        ai.sourceDir = apk.path; ai.publicSourceDir = apk.path
        val assets = pm.getResourcesForApplication(ai).assets
        val prof = File(apk.parentFile, apk.nameWithoutExtension + ".prof").apply { delete(); createNewFile() }
        val log = object : androidx.profileinstaller.ProfileInstaller.DiagnosticsCallback {
            override fun onDiagnosticReceived(code: Int, data: Any?) {}
            override fun onResultReceived(code: Int, data: Any?) { if (code > 2) Glog.w("Update profile: result $code ${data ?: ""}") }
        }
        // (The writer's own: it reads the APK's profile and puts it in the format this TV's Android reads.)
        @Suppress("RestrictedApi")
        val w = androidx.profileinstaller.DeviceProfileWriter(assets, { it.run() }, log, "base.apk",
            "dexopt/baseline.prof", "dexopt/baseline.profm", prof)
        @Suppress("RestrictedApi")
        if (!w.deviceAllowsProfileInstallerAotWrites() || !w.read().transcodeIfNeeded().write() || prof.length() == 0L) { prof.delete(); return null }
        val dm = File(apk.parentFile, nameFor(apk.name))
        zip(prof, dm)
        prof.delete()
        Glog.i("Update profile: ${dm.length()} bytes")
        dm
    }.onFailure { Glog.w("Update profile: ${it.javaClass.simpleName} ${it.message}") }.getOrNull()

    /** The .dm's name for an APK's: Android's installer pairs them by name. Pure. */
    fun nameFor(apkName: String): String = apkName.removeSuffix(".apk") + ".dm"

    /** [prof] as the .dm's one entry, primary.prof, stored (not compressed). */
    fun zip(prof: File, dm: File) {
        val bytes = prof.readBytes()
        val crc = CRC32().apply { update(bytes) }
        ZipOutputStream(dm.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("primary.prof").apply {
                method = ZipEntry.STORED; size = bytes.size.toLong(); compressedSize = bytes.size.toLong(); this.crc = crc.value
            })
            z.write(bytes)
            z.closeEntry()
        }
    }
}
