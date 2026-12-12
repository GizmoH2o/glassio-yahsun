package com.glasslauncher.tv.live

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlin.math.abs

/**
 * Opens Live TV by itself, when its settings say so: when the TV starts (the home screen's first showing after it
 * booted) and when it wakes up from standby (the screen comes on). It runs in the home screen's process (:home): as
 * the TV's home app, Glassio may open an activity from the background, which other apps can't since Android 10.
 */
internal object LiveStart {
    /** The home screen is showing: the first time since the TV started, Live TV opens (when on). */
    @JvmStatic
    fun homeShown(c: Context) {
        val boot = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val f = File(c.filesDir, "live-last-boot")
        var last = 0L
        try {
            FileInputStream(f).use { input ->
                val b = ByteArray(32)
                val n = input.read(b)
                if (n > 0) last = java.lang.Long.parseLong(String(b, 0, n, StandardCharsets.UTF_8).jtrim())
            }
        } catch (ignored: IOException) {
        } catch (ignored: NumberFormatException) {
        }
        if (abs(boot - last) < 120_000) return    // this boot was seen (the clock may have moved a little)
        try {
            FileOutputStream(f).use { out -> out.write(boot.toString().toByteArray(StandardCharsets.UTF_8)) }
        } catch (ignored: IOException) {
        }
        // Recorded even when off: turning it on later waits for the next start.
        if (LiveOptions.startOnBoot(c)) open(c, "start")
    }

    /** Listens for the TV waking up (the screen coming on), while this process lives. */
    @JvmStatic
    fun watchWake(app: Application) {
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (LiveOptions.startOnWake(c) && !RecordOff.on(c)) open(c, "wake")
            }
        }, IntentFilter(Intent.ACTION_SCREEN_ON))
    }

    private fun open(c: Context, why: String) {
        if (!Xtream.ready(c)) return    // not signed in to a provider: nothing to open on
        try {
            c.startActivity(HomeApps.liveIntent(c, -1, false))
            AppLog.w("live: opened on $why")
        } catch (e: RuntimeException) {
            AppLog.w("live: couldn't open on " + why + ": " + e.message)
        }
    }
}
