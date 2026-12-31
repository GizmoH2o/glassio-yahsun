package com.glasslauncher.tv.live

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerBarTest {
    private fun live(chosen: Int, play: Boolean = false, can: (Int) -> Boolean = { true }) =
        LiveOverlay.bar(LiveOverlay.BAR, chosen, false, false, false, false, play) { can(it) }.toList()

    @Test fun theChosenOnesInTheirOrderThenMore() {
        assertEquals(listOf(LiveOverlay.MATCH, LiveOverlay.MOMENTS, LiveOverlay.START_OVER, LiveOverlay.RECORD, LiveOverlay.AUDIO, LiveOverlay.MORE), live(LiveOverlay.BAR_DEFAULT))
    }

    @Test fun notWhatTheChannelHasnt() {
        assertEquals(listOf(LiveOverlay.PLAY, LiveOverlay.AUDIO, LiveOverlay.MORE), live(LiveOverlay.BAR_DEFAULT, true) { it == LiveOverlay.AUDIO || it == LiveOverlay.SOURCE })
    }

    @Test fun noneChosenIsStillMore() {
        assertEquals(listOf(LiveOverlay.MORE), live(0))
    }

    @Test fun behindLiveGoToLiveIsFirst() {
        val row = LiveOverlay.bar(LiveOverlay.BAR, 1 shl LiveOverlay.AUDIO, true, true, false, false, false) { true }.toList()
        assertEquals(listOf(LiveOverlay.LIVE, LiveOverlay.SPEED, LiveOverlay.AUDIO, LiveOverlay.MORE), row)
    }

    @Test fun aPastShowHasItsOwn() {
        fun past(next: Boolean, match: Boolean) = LiveOverlay.bar(LiveOverlay.BAR, 0, true, false, true, next, false) { match }.toList()
        assertEquals(listOf(LiveOverlay.LIVE, LiveOverlay.START_OVER, LiveOverlay.NEXT, LiveOverlay.MATCH, LiveOverlay.MOMENTS, LiveOverlay.AUDIO, LiveOverlay.MORE), past(true, true))
        assertEquals(listOf(LiveOverlay.LIVE, LiveOverlay.START_OVER, LiveOverlay.AUDIO, LiveOverlay.MORE), past(false, false))
    }

    @Test fun theLastOnesThatDontFitGoUnderMore() {
        val row = { intArrayOf(1, 2, 3, LiveOverlay.MORE) }
        assertEquals(listOf(1, 2, 3, LiveOverlay.MORE), LiveOverlay.fit(row(), { 100f }, 10f, 430f).toList())
        assertEquals(listOf(1, 2, LiveOverlay.MORE), LiveOverlay.fit(row(), { 100f }, 10f, 429f).toList())
        assertEquals(listOf(LiveOverlay.MORE), LiveOverlay.fit(row(), { 100f }, 10f, 50f).toList())
    }

    @Test fun threeStopsInFiveMinutes() {
        var t = LiveTroubleCard.stop(listOf(), 0)
        t = LiveTroubleCard.stop(t, 5_000)       // its tries: the same stop
        assertEquals(1, t.size)
        t = LiveTroubleCard.stop(t, 60_000)
        t = LiveTroubleCard.stop(t, 299_000)
        assertEquals(3, t.size)
        assertEquals(2, LiveTroubleCard.stop(t, 350_000).size - 1)
    }

    @Test fun theOrderSavedThenTheRest() {
        assertEquals(LiveOverlay.BAR.toList(), LiveOverlay.order("").toList())
        val o = LiveOverlay.order("13,15,13,99,x").toList()
        assertEquals(listOf(13, 15), o.take(2))
        assertEquals(LiveOverlay.BAR.toSet(), o.toSet())
        assertEquals(LiveOverlay.BAR.size, o.size)
    }

    @Test fun sourceWhereChannelsWas() {
        val was = 1 shl 7 or (1 shl LiveOverlay.AUDIO)
        assertEquals(1 shl LiveOverlay.SOURCE or (1 shl LiveOverlay.AUDIO), LiveOverlay.chosen(was))
        assertEquals(1 shl LiveOverlay.AUDIO, LiveOverlay.chosen(1 shl LiveOverlay.AUDIO))       // Channels turned off: Source stays off
        assertEquals(LiveOverlay.BAR_DEFAULT, LiveOverlay.chosen(LiveOverlay.BAR_DEFAULT))
        assertEquals(listOf(LiveOverlay.AUDIO, LiveOverlay.SOURCE, LiveOverlay.LAST), LiveOverlay.order("8,7,16").take(3))
    }

    @Test fun aMatchsCompetitionAboveIt() {
        assertEquals(listOf("UEFA Champions League Football", "Feyenoord v FC Porto"), LiveOverlay.titleParts("UEFA Champions League Football : Feyenoord v FC Porto").toList())
        assertEquals(listOf("Formula 1", "Las Vegas Grand Prix"), LiveOverlay.titleParts("Formula 1: Las Vegas Grand Prix").toList())
        assertEquals(listOf("", "Joe Pera Talks With You"), LiveOverlay.titleParts("Joe Pera Talks With You").toList())
        assertEquals(listOf("", "Scoreline: Soc"), LiveOverlay.titleParts("Scoreline: Soc").toList())
    }
}
