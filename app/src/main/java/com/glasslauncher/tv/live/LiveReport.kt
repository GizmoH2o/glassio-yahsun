package com.glasslauncher.tv.live

import android.content.Context
import kotlin.math.min

/** Live TV's part of a problem report: its guide, its connection and the channels with the most trouble. */
object LiveReport {
    private const val TROUBLE_SHOWN = 10

    @JvmStatic
    fun text(c: Context): String {
        val b = StringBuilder()
        val at = XmltvStore.updatedAt(c)
        b.append("Guide: ").append(XmltvStore.count(c)).append(" shows, ")
            .append(c.getDatabasePath("live-guide.db").length() / 1_000_000).append(" MB, ")
            .append(if (at <= 0) "never updated" else "${(System.currentTimeMillis() - at) / 60_000} min since it updated").append('\n')
        b.append("Connection: ").append(LiveMerge.speed(c)).append(" kbit/s as last measured\n")
        b.append("Home's picture behind pages: ").append(LiveOptions.homeGround(c)).append(", drawn: ").append(LiveTheme.hasGround()).append('\n')
        b.append("Bridge short drops: ").append(LiveOptions.bridgeDrops(c)).append(", ").append(LiveHealth.bridgedWeek(c)).append(" this week; home connection down: ").append(LiveHealth.homeWeek(c)).append('\n')
        b.append("Passing over failing sources: ").append(LiveOptions.avoidBadSources(c)).append('\n')
        val week = LiveHealth.week(c)
        b.append("Channels with trouble this week: ").append(week.size).append('\n')
        for (i in 0 until min(TROUBLE_SHOWN, week.size)) {
            b.append("  ").append(week[i].name).append(": ").append(LiveHealth.describe(week[i])).append('\n')
        }
        return b.toString()
    }
}
