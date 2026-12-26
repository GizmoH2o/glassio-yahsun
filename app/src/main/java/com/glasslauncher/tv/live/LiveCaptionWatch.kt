package com.glasslauncher.tv.live

/**
 * Whether the captions that are on carry anything: a channel's stream offers closed captions even when it has none, so
 * only a while of playing without a word tells. Counts the time it plays, not the time it loads or is paused.
 */
class LiveCaptionWatch {
    private var channel = 0
    private var track = -1
    private var heard = false
    private var counted = 0L
    private var since = -1L
    private var asked = false

    /** What's on: the channel, its caption track (-1: off, or not known yet) and whether it plays. */
    fun on(channel: Int, track: Int, playing: Boolean, now: Long) {
        if (channel != this.channel) asked = false
        if (channel != this.channel || (track >= 0 && track != this.track)) {
            this.channel = channel
            this.track = track
            heard = false
            counted = 0
            since = -1
        }
        val runs = playing && track >= 0
        if (runs && since < 0) since = now
        else if (!runs && since >= 0) {
            counted += now - since
            since = -1
        }
    }

    /** A caption came. */
    fun came() {
        heard = true
        asked = false
    }

    /** Turned on by hand: worth telling when nothing comes (once, tell). */
    fun asked() {
        asked = !heard
    }

    fun asking(): Boolean = asked

    /** They're on, and in all this time nothing has come. */
    fun silent(now: Long): Boolean = !heard && since >= 0 && counted + now - since >= WAIT

    /** Whether to say so now; once each time they're turned on. */
    fun tell(now: Long): Boolean {
        if (!asked || !silent(now)) return false
        asked = false
        return true
    }

    companion object {
        /** Longer than a pause between two lines, a song's start or most of an ad. */
        const val WAIT = 60_000L
    }
}
