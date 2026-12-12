package com.glasslauncher.tv.live

import android.content.Context
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.Calendar

/**
 * Night mode (Settings › Look &amp; motion): from an hour until 7 in the morning, Glassio and Live TV dim, and Live TV plays
 * quieter. In a file: the home screen's process sets it, Live TV's reads it.
 */
object NightMode {
    const val DIM_PERCENT = 35
    const val VOLUME_PERCENT = 60
    const val UNTIL = 7

    private fun file(c: Context): File = File(c.filesDir, "ui_night")

    /** The hour it starts (21 to 23), 0: off. */
    @JvmStatic
    fun from(c: Context): Int {
        return try {
            Integer.parseInt(String(Files.readAllBytes(file(c).toPath()), Charset.defaultCharset()).jtrim())
        } catch (e: Exception) {
            0
        }
    }

    @JvmStatic
    fun setFrom(c: Context, hour: Int) {
        val f = file(c)
        try {
            if (hour <= 0) {
                f.delete()
            } else {
                Files.write(f.toPath(), hour.toString().toByteArray(Charset.defaultCharset()))
            }
        } catch (e: Exception) {
            AppLog.w("night mode: couldn't save")
        }
    }

    /** Whether it's on at this hour, starting at `from` (0: never). Pure. */
    @JvmStatic
    fun on(from: Int, hour: Int): Boolean = from > 0 && (hour >= from || hour < UNTIL)

    @JvmStatic
    fun now(c: Context): Boolean = on(from(c), Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
}
