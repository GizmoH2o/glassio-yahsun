package com.glasslauncher.tv.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files

/**
 * What Live TV reads from Glassio's own settings ("glass" preferences, written by the home screen). Read in every
 * process: Live TV's (:live) sees the value as it was when that process started.
 */
internal object Prefs {
    private var app: Context? = null

    @JvmStatic
    fun init(c: Context) {
        val a = c.applicationContext
        app = a
        Ui.applyLanguage()
        Spring.still = File(a.filesDir, "ui_still").exists()
        Marquee.off = File(a.filesDir, Marquee.OFF_FILE).exists()
    }

    /** Prime Video's selected card: a white outline 3 thick, 2 outside the card ([r], its corners [round]); it doesn't grow. */
    @JvmStatic
    fun primeOutline(c: Canvas, r: RectF, round: Float, k: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3 * k
        p.color = 0xFFFFFFFF.toInt()
        val g = 3.5f * k
        c.drawRoundRect(r.left - g, r.top - g, r.right + g, r.bottom + g, round + g, round + g, p)
    }

    /** Settings › Home › Motion is Prime Video (its rows move as Prime Video's). Read each time (a file's there or not). */
    @JvmStatic
    fun primeMotion(): Boolean {
        val a = app
        return a != null && File(a.filesDir, "ui_prime").exists()
    }

    /** Settings › Home › Motion is Apple TV (with the Glassio design and its Apple TV page look). */
    @JvmStatic
    fun appleMotion(): Boolean {
        val a = app
        return a != null && LiveTheme.apple() && File(a.filesDir, "ui_apple").exists()
    }

    /** Live TV reads as Glassio does (Settings › Look & motion). "auto": the TV's own language. */
    @JvmStatic
    fun language(): String {
        return try {
            val v = String(Files.readAllBytes(File(app!!.filesDir, "ui_language").toPath()), Charset.defaultCharset()).jtrim()
            if (v.isEmpty()) "auto" else v
        } catch (e: Exception) {
            "auto"
        }
    }

    /** The TMDB token for the shows' pictures and pages: the one typed in Glassio's settings (Accounts), else the one built in (Settings.tmdbKey). */
    @JvmStatic
    fun tmdbKey(c: Context?): String {
        val ctx = if (c != null) c.applicationContext else app
        if (ctx == null) return ""
        val v = ctx.getSharedPreferences("glass", Context.MODE_PRIVATE).getString("tmdbToken", "")
        return (v?.jtrim() ?: "").ifEmpty { com.glasslauncher.tv.BuildConfig.TMDB_READ_TOKEN }
    }
}
