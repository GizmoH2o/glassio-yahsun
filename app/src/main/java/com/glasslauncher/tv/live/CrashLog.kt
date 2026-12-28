package com.glasslauncher.tv.live

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What went wrong, kept for afterwards (the TV's own log is tiny and lost on a restart): a crash in any process, and
 * Live TV's screen not answering for a while (a freeze), with the threads' stacks. In the app's external files
 * folder, which adb can read (adb shell cat /sdcard/Android/data/com.glassioyahsun.tv/files/problems.txt). Web addresses are
 * taken out (a stream's carries the login); the newest problems are kept, the file stays small.
 */
internal object CrashLog {
    private const val MAX_BYTES = 64 * 1024L
    private const val FREEZE_MS = 8_000L
    private const val LOOK_MS = 2_000L
    private val ADDRESS = Regex("(?i)\\b(?:https?|rtmp|rtsp)://\\S+")

    /** Records crashes in this process, then lets them go on as before. */
    @JvmStatic
    fun install(c: Context) {
        val app = c.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val s = StringWriter()
                error.printStackTrace(PrintWriter(s))
                write(app, "crash in thread " + thread.name, s.toString())
            } catch (ignored: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /**
     * Whether the whole app was paused while the watcher slept [slept] ms: Android stops an app that's out of sight,
     * every thread of it, and the screen's hadn't a chance to answer. The watcher overslept too, which it doesn't when
     * only the screen's thread is stuck. Pure.
     */
    fun paused(slept: Long): Boolean = slept > LOOK_MS * 2

    /** Watches the screen's thread (Live TV's): stuck for FREEZE_MS, every thread's stack is recorded, once a freeze. */
    @JvmStatic
    fun watchFreezes(c: Context) {
        val app = c.applicationContext
        val main = Handler(Looper.getMainLooper())
        val answered = longArrayOf(SystemClock.uptimeMillis())
        val t = Thread({
            var reported = false
            while (true) {
                main.post { answered[0] = SystemClock.uptimeMillis() }
                val before = SystemClock.uptimeMillis()
                try {
                    Thread.sleep(LOOK_MS)
                } catch (e: InterruptedException) {
                    return@Thread
                }
                if (paused(SystemClock.uptimeMillis() - before)) {
                    answered[0] = SystemClock.uptimeMillis()        // counted from here again
                    continue
                }
                val late = SystemClock.uptimeMillis() - answered[0]
                if (late < FREEZE_MS) {
                    reported = false
                    continue
                }
                if (reported) continue
                reported = true
                val s = StringBuilder()
                for ((th, stack) in Thread.getAllStackTraces()) {
                    if (th !== Looper.getMainLooper().thread && stack.size == 0) continue
                    s.append(if (th === Looper.getMainLooper().thread) "MAIN " else "").append(th.name)
                        .append(" (").append(th.state).append(")\n")
                    for (el in stack) s.append("    at ").append(el).append('\n')
                }
                write(app, "screen not answering for " + late / 1000 + " s", s.toString())
            }
        }, "freeze-watch")
        t.isDaemon = true
        t.start()
    }

    @Synchronized
    private fun write(c: Context, what: String, detail: String) {
        val dir = c.getExternalFilesDir(null) ?: return
        val f = File(dir, "problems.txt")
        val process = Application.getProcessName()
        val text = "=== " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date()) + "  " + process +
            "  " + what + "\n" + detail.replace(ADDRESS, "<address>") + "\n"
        try {
            if (f.length() > MAX_BYTES) {       // the older half goes
                val all = Files.readAllBytes(f.toPath())
                Files.write(f.toPath(), all.copyOfRange(all.size / 2, all.size))
            }
            FileOutputStream(f, true).use { out -> out.write(text.toByteArray(StandardCharsets.UTF_8)) }
        } catch (ignored: IOException) {
        }
        AppLog.w("problem recorded: $what")
    }
}
