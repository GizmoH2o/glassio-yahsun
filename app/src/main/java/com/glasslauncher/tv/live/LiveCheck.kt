package com.glasslauncher.tv.live

import kotlin.math.min

/**
 * Settings' connection check: 20 seconds of watching what's playing (how fast it arrives, how much is held in reserve,
 * whether it stops), with the week's stops, and what to change. It can't tell the provider from the home internet
 * apart: a live stream only arrives as fast as it plays, so it judges how steady the stream is, not a top speed.
 */
internal class LiveCheck(private val live: Live, private val view: LiveView) {
    class Advice {
        @JvmField var good = false
        @JvmField var buffer = 0
        @JvmField var format: String? = null
    }

    // The check under way.

    private var seconds = 0
    private var stopsNow = 0
    private var kbpsSum = 0
    private var kbpsCount = 0
    private var lowest = Long.MAX_VALUE
    private var running = false
    private var wasStopped = false
    private var advice: Advice? = null
    /** The home's own connection, asked as the check starts (LiveNet; -1: not known yet). */
    @Volatile private var net = -1

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!running) return
            val reserve = live.bufferedMs()
            val stopped = reserve < 200
            if (stopped && !wasStopped) stopsNow++
            wasStopped = stopped
            lowest = min(lowest, reserve)
            val kbps = live.kbps()
            if (kbps > 0) {
                kbpsSum += kbps
                kbpsCount++
            }
            if (++seconds >= SECONDS) {
                running = false
                advice = advise(channelStops(), stopsNow, lowest, LiveOptions.buffer(live), LiveOptions.format(live))
            } else {
                view.postDelayed(this, 1000)
            }
            view.invalidate()
        }
    }

    fun start() {
        stop()
        seconds = 0
        stopsNow = 0
        kbpsSum = 0
        kbpsCount = 0
        lowest = Long.MAX_VALUE
        wasStopped = false
        advice = null
        net = -1
        running = live.playing() != null
        if (running) Thread({ net = LiveNet.look(live.applicationContext) }, "whose-fault").start()
        if (running) view.postDelayed(tick, 1000)
    }

    fun stop() {
        running = false
        view.removeCallbacks(tick)
    }

    fun running(): Boolean = running

    fun advice(): Advice? = advice

    fun secondsDone(): Int = seconds

    fun stopsNow(): Int = stopsNow

    fun lowest(): Long = if (lowest == Long.MAX_VALUE) 0 else lowest

    /** The stream's speed through the check, Mbps. */
    fun mbps(): Float = if (kbpsCount == 0) 0f else kbpsSum / kbpsCount.toFloat() / 1000f

    /** This week's stops on what's playing: the others' trouble isn't this channel's. */
    fun channelStops(): Int {
        val ch = live.playing()
        return if (ch == null) 0 else LiveHealth.recent(live, ch.id, 7 * 24 * 3600_000L)
    }

    fun net(): Int = net

    /** Whose the trouble seems to be (OK, HOME_NOW, HOME_OFTEN, PROVIDER). */
    fun whose(): Int = whose(net, channelStops(), LiveHealth.homeWeek(live), stopsNow)

    fun weekStops(): Int {
        var n = 0
        val week = ArrayList(LiveHealth.week(live))
        for (e in week) n += e.total()
        return n
    }

    companion object {
        private const val STOPS_A_WEEK = 5
        private const val LOW_RESERVE_MS = 1500L
        private const val THIN_RESERVE_MS = 3000L
        const val SECONDS = 20

        /** What to change, from the stops this week and during the check and the lowest reserve seen. Pure. */
        @JvmStatic
        fun advise(stopsWeek: Int, stopsNow: Int, lowestMs: Long, buffer: Int, format: String?): Advice {
            val a = Advice()
            a.buffer = buffer
            a.format = format
            a.good = stopsWeek < STOPS_A_WEEK && stopsNow == 0 && lowestMs >= THIN_RESERVE_MS
            if (a.good) return a
            a.buffer = min(LiveOptions.EXTRA, buffer + 1)
            if (lowestMs < LOW_RESERVE_MS && LiveOptions.HLS != format) a.format = LiveOptions.HLS
            return a
        }

        const val NOBODY = 0
        const val HOME_NOW = 1
        const val HOME_OFTEN = 2
        const val PROVIDER = 3

        /** Whose the trouble seems to be: the home's connection now, or as often as the channel stopped; else the provider's. Pure. */
        @JvmStatic
        fun whose(net: Int, stopsWeek: Int, homeWeek: Int, stopsNow: Int): Int = when {
            net > LiveNet.FINE -> HOME_NOW
            stopsWeek == 0 && stopsNow == 0 && homeWeek < 3 -> NOBODY
            homeWeek >= 3 && homeWeek * 2 >= stopsWeek -> HOME_OFTEN
            net == LiveNet.FINE && (stopsWeek >= STOPS_A_WEEK || stopsNow > 0) -> PROVIDER
            else -> NOBODY
        }

        /** Whether the check itself saw trouble, not just the week. Pure. */
        @JvmStatic
        fun troubleNow(stopsNow: Int, lowestMs: Long): Boolean = stopsNow > 0 || lowestMs < THIN_RESERVE_MS

        /** How much of `total` is covered, in percent: 100 only when all of it is. Pure. */
        @JvmStatic
        fun percent(have: Int, total: Int): Int {
            if (total <= 0) return 0
            return if (have >= total) 100 else min(99, Math.round(have * 100f / total))
        }
    }
}
