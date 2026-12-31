package com.glasslauncher.tv.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.StaticLayout
import com.glasslauncher.tv.live.LiveView.Companion.WATCH

/** The channel's subtitles, in the size, colour and background picked in the settings. */
internal class LiveSubtitles(view: LiveView) : LivePart(view) {
    // The status line (errors, loading), the buffering spinner, the subtitle on screen.
    private var subtitle = ""
    var subtitleLayout: StaticLayout? = null
    var sampleLayout: StaticLayout? = null
    private val captions = LiveCaptions(view.context)

    /** What the subtitles say now ("" for nothing). */
    fun setSubtitle(text: String) {
        if (text == subtitle) return
        subtitle = text
        subtitleLayout = null
        invalidate()
    }

    /** A subtitle that comes as a picture, and the part of the video it takes (LiveSubtitlePlace). */
    class Picture(val bitmap: Bitmap, val part: FloatArray)

    private var pictures: List<Picture> = emptyList()
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** The channel's word to take a picture away can get lost: it isn't left up. */
    private val tooLong = Runnable { setPictures(emptyList()) }

    fun setPictures(list: List<Picture>) {
        if (list.isEmpty() && pictures.isEmpty()) return
        pictures = list
        view.removeCallbacks(tooLong)
        if (list.isNotEmpty()) view.postDelayed(tooLong, LONGEST)
        invalidate()
    }

    /** Nothing more to show: off, or the channel is left. */
    fun clear() {
        setSubtitle("")
        setPictures(emptyList())
    }

    /** They have their own letters and colours; the captions' size is theirs too. */
    private fun drawPictures(c: Canvas) {
        val scale = LiveOptions.CC_SIZES[LiveOptions.ccSize(context)] / LiveOptions.CC_SIZES[1]
        val floor = if (view.menus.beside()) BESIDE * k else if (view.overlay.tall()) view.overlay.floor() * k else h.toFloat()
        val at = LiveSubtitlePlace.places(pictures.map { it.part }, view.live.videoPlace(), w.toFloat(), h.toFloat(), scale, floor)
        for (i in at.indices) {
            r.set(at[i][0], at[i][1], at[i][2], at[i][3])
            c.drawBitmap(pictures[i].bitmap, null, r, smooth)
        }
    }

    /** The subtitle, centered, as the settings' Captions say: above the overlay while it shows. */
    fun drawSubtitle(c: Canvas) {
        if (view.mode != WATCH || view.overlay.paged()) return
        // A menu down one side: in the middle of what's left of the picture, over the show's name.
        val over = view.menus.beside()
        val beside = over || view.menus.places()
        val cx = (if (over) ROOM / 2 else if (beside) 1920 - ROOM / 2 else 960f) * k
        if (beside != narrow) {
            narrow = beside
            subtitleLayout = null
            sampleLayout = null
        }
        if (pictures.isNotEmpty()) drawPictures(c)
        if (subtitle.isEmpty()) {
            if (pictures.isNotEmpty()) return
            if (view.menus.captionSize()) drawCaptionSample(c, cx, BESIDE * k)
            return
        }
        if (subtitleLayout == null) subtitleLayout = captions.layout(subtitle, k, if (beside) ROOM - 120 else WIDE)
        captions.draw(c, subtitleLayout!!, cx, if (over) BESIDE * k else if (view.overlay.tall()) view.overlay.floor() * k else if (view.highlights.carded()) 780 * k else h - 64 * k, k)
    }

    /** A sample of the captions as set (the settings' Captions), centered on cx, its last line at `bottom`. */
    fun drawCaptionSample(c: Canvas, cx: Float, bottom: Float) {
        if (sampleLayout == null) {
            sampleLayout = captions.layout(Ui.tr("Assim ficam as legendas.", "This is how captions will look."), k, if (narrow) ROOM - 120 else WIDE)
        }
        captions.draw(c, sampleLayout!!, cx, bottom, k)
    }

    /** The captions' look changed: the paint and the lines are made again. */
    fun captionsChanged() {
        captions.changed()
        sampleLayout = null
        subtitleLayout = null
        invalidate()
    }

    private var narrow = false

    private companion object {
        /** Beside a menu: how wide what's left of the picture is, and the captions' foot, over the show's name there. */
        const val ROOM = 1920 - LiveMenu.EDGE - LiveMenu.W
        const val BESIDE = 820f
        /** Across the whole picture. */
        const val WIDE = 1400f
        /** Longer than any line is up to be read. */
        const val LONGEST = 30_000L
    }
}
