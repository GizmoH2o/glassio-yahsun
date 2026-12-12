package com.glasslauncher.tv.live

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The app's log (adb logcat -s ZeroTV). Never logs keys. Live TV keeps the last of it in a small file too, for a problem
 * report: the TV's own log can be gone within a minute.
 */
internal object AppLog {
    private const val KEEP = 96 * 1024
    private val IO: ExecutorService = Executors.newSingleThreadExecutor { r ->
        val t = Thread(r, "app-log")
        t.isDaemon = true
        t
    }
    @Volatile private var file: File? = null

    /** From now on, this process's lines go to `f` as well. */
    @JvmStatic
    fun keepIn(f: File?) {
        file = f
    }

    @JvmStatic
    fun w(message: String?) {
        try {
            Log.i("GlassioLive", message!!)     // none: an NPE, as Log.i throws for null, caught
        } catch (ignored: RuntimeException) {      // no Android here: the unit tests
        }
        val f = file ?: return
        val line = SimpleDateFormat("MMM d HH:mm:ss", Locale.US).format(Date()) + "  " + message + "\n"
        IO.execute {
            try {
                OutputStreamWriter(FileOutputStream(f, true), StandardCharsets.UTF_8).use { out -> out.write(line) }
                if (f.length() > KEEP * 2L) {
                    val all = String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)
                    Files.write(f.toPath(), tail(all, KEEP).toByteArray(StandardCharsets.UTF_8))
                }
            } catch (ignored: IOException) {     // only a log
            }
        }
    }

    /** The last of `text`, at most `most` characters, whole lines only. Pure. */
    @JvmStatic
    fun tail(text: String, most: Int): String {
        if (text.length <= most) return text
        val cut = text.indexOf('\n', text.length - most - 1)
        return if (cut < 0) "" else text.substring(cut + 1)
    }
}
