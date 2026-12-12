package com.glasslauncher.tv.live

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.glasslauncher.tv.data.LocalShell
import com.glasslauncher.tv.data.StandbyReceiver
import java.io.File
import java.io.IOException

/**
 * The TV turned off while something records. Some TVs (TCL's) take every wake lock away a few minutes into standby and
 * the recording stops with them, so the TV is turned on again with a black screen (RecordOffActivity: first asked, or at
 * once, or not at all, LiveOptions.recordOff) until the recordings are over, and goes to sleep then. Turned off again
 * from there, it stays off. The recorder's process watches the screen and shows the black screen.
 */
internal object RecordOff {
    const val BLACK = "com.glasslauncher.tv.live.extra.BLACK"
    /** A recording starting this soon after the last one: the TV stays on for it. */
    const val NEXT_MS = 10 * 60_000L

    /** What to do as the screen goes off. Pure. */
    const val NOTHING = 0
    const val LET_GO = 1
    const val WAKE = 2

    @JvmStatic
    fun screenOff(option: Int, recording: Boolean, shown: Boolean, letGo: Boolean): Int {
        if (shown) return LET_GO       // off again, from the black screen or its question
        return if (!recording || letGo || option == LiveOptions.OFF_TURNS_OFF) NOTHING else WAKE
    }

    /** Whether the black screen goes on with nothing recording now: a recording at `next` (0: none) is close. Pure. */
    @JvmStatic
    fun waits(next: Long, now: Long): Boolean = next > 0 && next - now <= NEXT_MS

    /** Turned off for real: left alone until the TV comes on again (the recorder's process). */
    @JvmField @Volatile var letGo = false
    /** The black screen, while it's up (the recorder's process). */
    @JvmField @Volatile var shown: RecordOffActivity? = null

    private fun mark(c: Context): File = File(c.applicationContext.filesDir, "record-off")

    /** The TV was woken for a recording, or is black for one, right now: nothing else opens over it. Any process. */
    @JvmStatic
    fun on(c: Context): Boolean {
        val age = System.currentTimeMillis() - mark(c).lastModified()
        return age >= 0 && age < 15_000
    }

    @JvmStatic
    fun touch(c: Context) {
        val f = mark(c)
        try {
            if (!f.createNewFile() && !f.setLastModified(System.currentTimeMillis())) AppLog.w("live: record-off mark")
        } catch (e: IOException) {
            AppLog.w("live: record-off mark: " + e.message)
        }
    }

    @JvmStatic
    fun untouch(c: Context) {
        mark(c).delete()
    }

    /** The show being recorded that ends last, or null. Any process. */
    @JvmStatic
    fun recording(c: Context): LiveRecordings.Rec? {
        val now = System.currentTimeMillis()
        var last: LiveRecordings.Rec? = null
        for (r in LiveRecordings.all(c)) {
            if (LiveRecordings.RECORDING != r.state || r.waiting || LiveRecordings.interrupted(r, now)) continue
            if (last == null || r.end > last.end) last = r
        }
        return last
    }

    /** When the next recording set for later starts, or 0. */
    @JvmStatic
    fun next(c: Context): Long {
        val now = System.currentTimeMillis()
        for (it in LiveSchedule.all(c)) if (LiveSchedule.RECORD == it.kind && it.start > now) return it.start
        return 0
    }

    /** A sleep timer's time, with something recording: the black screen instead (true), nothing asked. Any process. */
    @JvmStatic
    fun instead(c: Context): Boolean {
        if (LiveOptions.recordOff(c) == LiveOptions.OFF_TURNS_OFF || recording(c) == null) return false
        AppLog.w("live: recording, a black screen instead of sleep")
        return open(c, true)
    }

    private fun open(c: Context, black: Boolean): Boolean {
        return try {
            c.startActivity(Intent(c, RecordOffActivity::class.java).putExtra(BLACK, black)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            true
        } catch (e: RuntimeException) {
            AppLog.w("live: the black screen: " + e.message)
            false
        }
    }

    /** The screen on again, with the question (or black at once). */
    @JvmStatic
    fun wake(c: Context) {
        val ask = LiveOptions.recordOff(c) == LiveOptions.OFF_ASKS
        AppLog.w("live: turned off while recording: on again, " + if (ask) "asking" else "black")
        light(c, ask, 0)
    }

    /**
     * The black screen's window turns the screen on (a wake lock didn't, on a TCL). That TV takes no wake for two
     * seconds after the screen went off: again, a few times, until it's on.
     */
    private fun light(c: Context, ask: Boolean, tries: Int) {
        if (letGo) return
        touch(c)
        val opened = open(c, !ask)
        Handler(Looper.getMainLooper()).postDelayed({
            if (letGo) return@postDelayed
            val lit = (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
            if (lit && shown != null || lit && !on(c)) return@postDelayed      // on (or left already)
            if (opened && tries < 4) {
                light(c, ask, tries + 1)
                return@postDelayed
            }
            AppLog.w("live: the TV didn't come on again for the recording")
            val a = shown
            a?.gone()
            untouch(c)
            if (lit) {      // on, without the black screen: never left on by itself
                letGo = true
                sleep(c, null)
            }
        }, 2_000)
    }

    /** The TV to standby: its sleep key through its debugging connection, else the key service's; `failed`: neither could. */
    @JvmStatic
    fun sleep(c: Context, failed: Runnable?) {
        val app = c.applicationContext
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        Thread({
            val asked = LocalShell.runCommand(app, "input keyevent KEYCODE_SLEEP")
            if (asked) SystemClock.sleep(4000)
            if (!pm.isInteractive) return@Thread
            app.sendBroadcast(Intent(app, StandbyReceiver::class.java))
            SystemClock.sleep(4000)
            if (!pm.isInteractive) return@Thread
            AppLog.w("live: couldn't put the TV to sleep")
            if (failed != null) Handler(Looper.getMainLooper()).post(failed)
        }, "record-off-sleep").start()
    }
}
