package com.glasslauncher.tv.live

/** Where the guide's and the channel list's pieces are, for the design on screen (a 1920×1080 space). */
internal object LiveGuideLayout {
    /** The channel list's width and row pitch by style (applyLayout): YouTube TV's wide and tall, Sky's and Sling's slim. */
    var CH_W = 600f
    var C_STEP = 126f
    const val C3_CH_STEP = 105f
    var ART_X = 1180f
    var ART_H = 410f

    // TiviMate's guide: the channels' column (logo, name, marks), the programs' grid beside it.
    /** The channels' column (the logo over its name, the marks at its end), then the programs' grid. */
    var G_LOGO_X = 32f
    var G_COL_R = 296f
    var G_MARKS_W = 36f
    var G_GRID_X = 308f
    var G_GRID_R = 1900f
    var G_TIMES_BASE = 448f
    var G_TOP = 476f
    var G_ROW_H = 80f
    var G_ROW_STEP = 88f
    var G_MINUTES = 120f
    /** The playing channel's window, at the top left (Live puts the video there while the guide is open). */
    @JvmField var P_X = 32f
    @JvmField var P_Y = 24f
    @JvmField var P_W = 640f
    @JvmField var P_H = 360f
    /** The focused program's details, right of the window. */
    var G_INFO_X = 716f
    var G_INFO_R = 1872f
    var G_ROWS = 6
    /** The synopsis' lines in the guide's details; the show's picture behind them (only with the video at the left). */
    var G_ABOUT_LINES = 3
    var G_ART = true

    /**
     * The guide's layout for the design on screen: where the video is and how big, the details beside it, how tall
     * the rows are, how many show and how many hours across (Sky Q's video at the right and slim rows, YouTube TV's
     * compact top and tall rows, NOW's big picture, Sling's small one, Hulu's, Max's and Netflix's large ones at the
     * right, Disney+'s at the right with tall rows, Prime Video's at the left with the show's picture, Plex's small one
     * and three hours, Pluto TV's slim rows and an hour and a half).
     */
    /** Compact guide rows (Settings > Guide > Guide size): set before applyLayout. */
    @JvmField var compact = false

    @JvmStatic
    fun applyLayout() {
        var px = 32f
        var pw = 640f
        var ph = 360f
        var infoX = 716f
        var infoR = 1872f
        var chipY = 350f
        var times = 448f
        var top = 476f
        var rowH = 80f
        var step = 88f
        var minutes = 120f
        var artX = 1180f
        var artH = 410f
        var rows = 6
        var lines = 3
        var art = true
        when (LiveTheme.layoutStyle()) {
            LiveTheme.SKY -> {
                px = 1248f; infoX = 32f; infoR = 1216f; rowH = 66f; step = 72f; rows = 8; minutes = 90f; art = false
            }
            LiveTheme.YOUTUBE -> {
                pw = 480f; ph = 270f; infoX = 544f; lines = 1; chipY = 286f; times = 384f; top = 412f; rowH = 88f; step = 96f
                rows = 7; minutes = 150f; artH = 330f
            }
            LiveTheme.NOW -> {
                pw = 800f; ph = 450f; infoX = 864f; lines = 4; chipY = 386f; times = 528f; top = 556f; artX = 1300f; artH = 470f
            }
            LiveTheme.SLING -> {
                px = 1440f; pw = 448f; ph = 252f; infoX = 32f; infoR = 1408f; lines = 1; chipY = 286f; times = 384f; top = 412f
                rowH = 68f; step = 74f; rows = 9; art = false
            }
            LiveTheme.HULU -> {
                px = 1152f; pw = 736f; ph = 414f; infoX = 32f; infoR = 1120f; lines = 4; chipY = 386f; times = 492f; top = 520f
                rowH = 84f; step = 92f; art = false
            }
            LiveTheme.NETFLIX -> {     // the biggest picture, at the right, the details beside it
                px = 1040f; pw = 848f; ph = 477f; infoX = 32f; infoR = 1000f; lines = 4; chipY = 386f; art = false
            }
            LiveTheme.PRIME -> {       // the video at the left with the show's picture, slim rows
                pw = 576f; ph = 324f; infoX = 640f; lines = 2; chipY = 312f; rowH = 72f; artX = 1240f; artH = 360f
            }
            LiveTheme.DISNEY -> {      // the video at the right, tall rows
                px = 1184f; pw = 704f; ph = 396f; infoX = 32f; infoR = 1152f; chipY = 350f; rowH = 84f; art = false
            }
            LiveTheme.MAX -> {         // the large picture at the right, 2½ hours across
                px = 1120f; pw = 768f; ph = 432f; infoX = 32f; infoR = 1088f; chipY = 350f; rowH = 76f; minutes = 150f; art = false
            }
            LiveTheme.PLEX -> {        // a small video, 3 hours across and many rows
                pw = 432f; ph = 243f; infoX = 496f; lines = 1; chipY = 286f; rowH = 66f; minutes = 180f; artX = 1300f; artH = 300f
            }
            LiveTheme.CINEMA -> {      // the details at the left, the video at the right, room for the rows
                px = 1320f; pw = 528f; ph = 297f; infoX = 72f; infoR = 1200f; lines = 3; chipY = 340f; rowH = 96f; art = false
            }
            LiveTheme.PLUTO -> {       // a guide first: slim rows, 1½ hours across
                pw = 592f; ph = 333f; infoX = 656f; lines = 2; chipY = 312f; rowH = 64f; minutes = 90f; art = false
            }
            else -> {
            }
        }
        // The filters are gone: the time line sits under the video or the details, whichever ends lower.
        times = Math.max(chipY, P_Y + ph) + 50
        top = times + 28
        if (compact) rowH = Math.round(rowH * 0.76f).toFloat()
        step = rowH + (if (LiveTheme.cinema()) 9 else 4)
        val c3 = LiveTheme.cinema()
        P_Y = if (c3) 45f else 24f
        G_LOGO_X = if (c3) 72f else 32f
        G_COL_R = if (c3) 423f else 296f       // Glassio 3: room for a logo and the name
        G_GRID_X = if (c3) 432f else 308f
        G_GRID_R = if (c3) 1920f else 1900f
        if (c3) {       // the mockup's places: the hours across at 391, the rows from 420, half an hour 387 wide
            times = 391f
            top = 420f
        }
        if (LiveTheme.appleGlass()) {       // the Apple TV look: on the pages' edge, six channels of 92
            infoX = 80f
            px = 1312f
            G_LOGO_X = 80f
            G_COL_R = 431f
            G_GRID_X = 440f
            if (!compact) { rowH = 92f; step = 100f }
        }
        rows = Math.max(4, ((1080 - 12 - top) / step).toInt())
        P_X = px
        P_W = pw
        P_H = ph
        G_INFO_X = infoX
        G_INFO_R = infoR
        CHIP_Y = chipY
        G_TIMES_BASE = times
        G_TOP = top
        G_ROW_H = rowH
        G_ROW_STEP = step
        G_ROWS = rows
        G_MINUTES = minutes
        G_ABOUT_LINES = lines
        G_ART = art
        when (LiveTheme.layoutStyle()) {
            LiveTheme.YOUTUBE -> { CH_W = 680f; C_STEP = 144f }
            LiveTheme.HULU, LiveTheme.DISNEY, LiveTheme.MAX -> { CH_W = 640f; C_STEP = 134f }
            LiveTheme.SKY, LiveTheme.SLING, LiveTheme.PLEX, LiveTheme.PLUTO -> { CH_W = 560f; C_STEP = 104f }
            LiveTheme.CINEMA -> { CH_W = 696f; C_STEP = C3_CH_STEP }
            else -> { CH_W = 600f; C_STEP = 126f }
        }
        ART_X = artX
        ART_H = artH
    }
    var CHIP_Y = 350f

    fun videoRight(): Boolean {
        return P_X > 960
    }
}
