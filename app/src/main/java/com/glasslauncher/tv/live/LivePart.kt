package com.glasslauncher.tv.live

/**
 * One of LiveView's screens or jobs, in a file of its own: it keeps its own state and draws and takes keys when LiveView
 * asks. Here is what they all share, so each reads as it did inside LiveView. Made once, with the view.
 */
internal abstract class LivePart(protected val view: LiveView) {
    protected val live get() = view.live
    protected val context: android.content.Context get() = view.context
    protected val lineup get() = view.lineup

    /** A 1920×1080 pixel, on this screen; its width and height. */
    protected val k get() = view.k
    protected val w get() = view.w
    protected val h get() = view.h

    /** Paints and boxes every screen uses, each for the moment only. */
    protected val fill get() = view.fill
    protected val line get() = view.line
    protected val fit get() = view.fit
    protected val r get() = view.r
    protected val box get() = view.box

    // the parts
    protected val guidePage get() = view.guidePage
    protected val guideCells get() = view.guideCells
    protected val guideGroups get() = view.guideGroups
    protected val listPage get() = view.listPage
    protected val guideShows get() = view.guideShows
    protected val showMenus get() = view.showMenus
    protected val voiceAsk get() = view.voiceAsk
    protected val subtitles get() = view.subtitles
    protected val notices get() = view.notices
    protected val sleepTimer get() = view.sleepTimer
    protected val signInPage get() = view.signInPage

    protected fun invalidate() = view.invalidate()
}
