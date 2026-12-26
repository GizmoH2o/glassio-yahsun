package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.text.StaticLayout
import android.text.TextPaint
import com.glasslauncher.tv.live.LiveView.Companion.WATCH

/** The channel's subtitles, in the size, colour and background picked in the settings. */
internal class LiveSubtitles(view: LiveView) : LivePart(view) {
    // The status line (errors, loading), the buffering spinner, the subtitle on screen.
    private var subtitle = ""
    var subtitleLayout: StaticLayout? = null
    var sampleLayout: StaticLayout? = null
    private var captionStyle = 0
    var subtitlePaint: TextPaint? = null

    /** What the subtitles say now ("" for nothing). */
    fun setSubtitle(text: String) {
        if (text == subtitle) return
        subtitle = text
        subtitleLayout = null
        invalidate()
    }

    /** The subtitle, centered, as the settings' Captions say: above the overlay while it shows. */
    fun drawSubtitle(c: Canvas) {
        if (view.mode != WATCH) return
        val over = view.overlay.trayOpen()
        if (subtitle.isEmpty()) {
            if (view.overlay.captionSample()) drawCaptionSample(c, w / 2f, LivePlayerTray.CAPTIONS_Y * k)
            return
        }
        if (subtitleLayout == null) subtitleLayout = captionLayout(subtitle)
        drawCaption(c, subtitleLayout!!, w / 2f, if (over) LivePlayerTray.CAPTIONS_Y * k else if (view.overlay.tall()) 500 * k else h - 64 * k)
    }

    /** A sample of the captions as set (the settings' Captions), centered on cx, its last line at `bottom`. */
    fun drawCaptionSample(c: Canvas, cx: Float, bottom: Float) {
        if (sampleLayout == null) {
            sampleLayout = captionLayout(Ui.tr("Assim ficam as legendas.", "This is how captions will look."))
        }
        drawCaption(c, sampleLayout!!, cx, bottom)
    }

    /** The captions' look changed: the paint and the lines are made again. */
    fun captionsChanged() {
        subtitlePaint = null
        sampleLayout = null
        subtitleLayout = null
        invalidate()
    }

    private fun captionLayout(text: String): StaticLayout {
        if (subtitlePaint == null) {
            val ctx = context
            captionStyle = LiveOptions.ccStyle(ctx)
            subtitlePaint = TextPaint(Ui.text(Ui.medium, LiveOptions.CC_SIZES[LiveOptions.ccSize(ctx)] * k,
                LiveOptions.CC_COLORS[LiveOptions.ccColor(ctx)]))
            subtitlePaint!!.strokeJoin = Paint.Join.ROUND
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, subtitlePaint!!, Math.round(1400 * k))
            .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setMaxLines(4).build()
    }

    /** Lines of captions: on a dark band, a black box, or outlined in black with nothing behind. */
    private fun drawCaption(c: Canvas, layout: StaticLayout, cx: Float, bottom: Float) {
        var widest = 0f
        for (i in 0 until layout.lineCount) widest = Math.max(widest, layout.getLineWidth(i))
        val top = bottom - layout.height
        if (captionStyle != LiveOptions.CC_OUTLINE) {
            fill.shader = null
            fill.color = if (captionStyle == LiveOptions.CC_BOX) 0xFF000000.toInt() else 0xB3000000.toInt()
            r.set(cx - widest / 2 - 20 * k, top - 10 * k, cx + widest / 2 + 20 * k, bottom + 10 * k)
            c.drawRoundRect(r, if (captionStyle == LiveOptions.CC_BOX) 4 * k else 12 * k, if (captionStyle == LiveOptions.CC_BOX) 4 * k else 12 * k, fill)
        }
        c.save()
        c.translate(cx - 700 * k, top)
        if (captionStyle == LiveOptions.CC_OUTLINE) {       // the outline first, the letters over it
            val p = subtitlePaint!!
            val color = p.color
            p.style = Paint.Style.STROKE
            p.strokeWidth = Math.max(3f, p.textSize / 7)
            p.color = 0xFF000000.toInt()
            layout.draw(c)
            p.style = Paint.Style.FILL
            p.color = color
        }
        layout.draw(c)
        c.restore()
    }
}
