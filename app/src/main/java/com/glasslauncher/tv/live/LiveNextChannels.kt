package com.glasslauncher.tv.live

/**
 * The channels either side of the one on screen, made ready before ▲ ▼ gets to them: their guide, and the picture and
 * details of what's on. The guide is read channel by channel from the TV's storage, and its pictures are fetched, so
 * each channel came up empty and filled in a moment later.
 */
internal class LiveNextChannels(view: LiveView) : LivePart(view) {
    /** Those whose guide is on its way: their picture is asked for once it's here. */
    private val waiting: MutableSet<Int> = HashSet()
    private val redraw = Runnable { view.postInvalidate() }

    /** `list[at]` is on screen, reached going `dir`: the ones ▲ ▼ would show next. */
    fun ready(list: List<Xtream.Channel>, at: Int, dir: Int) {
        // The nearest last: the newest request is served first.
        for (i in around(list.size, at, dir).asReversed()) warm(list[i])
    }

    private val around = Runnable {
        val on = live.playing() ?: return@Runnable
        val list = lineup?.categories?.getOrNull(view.playCat)?.channels ?: return@Runnable
        // Only from the full guide, already on the TV: a provider isn't asked for two more channels at every change.
        if (!LiveOptions.fullGuide(context) || view.mode != LiveView.WATCH) return@Runnable
        val at = list.indexOfFirst { it.id == on.id }
        if (at >= 0) ready(list, at, 1)
    }

    /** A channel is playing: once it has been for a moment, the ones beside it, for the first ▲ or ▼. */
    fun settled() {
        view.removeCallbacks(around)
        view.postDelayed(around, SETTLED_MS)
    }

    /** A channel's guide has come (on the thread that read it). */
    fun arrived(ch: Xtream.Channel) {
        view.post { if (waiting.remove(ch.id)) warm(ch) }
    }

    private fun warm(ch: Xtream.Channel) {
        val list = view.guideShows.programs(ch)
        if (list == null) {
            waiting.add(ch.id)
            return
        }
        val now = System.currentTimeMillis()
        val p = list.firstOrNull { it.start <= now && it.end > now } ?: return
        val again = Runnable { arrivedPicture(p) }
        val known = LiveTmdb.of(context, p, again)
        view.opening.ahead(p, known)
        if (LiveOptions.infoPicture(context)) LiveLogos.get(context, pictureOf(context, p, known, again), redraw)
    }

    private fun arrivedPicture(p: Xtream.Program) {
        view.post {
            view.opening.ahead(p, LiveTmdb.known(context, p.title))
            if (LiveOptions.infoPicture(context)) LiveLogos.get(context, pictureOf(context, p, LiveTmdb.known(context, p.title), null), redraw)
        }
    }

    companion object {
        private const val SETTLED_MS = 1500L

        /** The two channels further on, then the one back, as places in a list that goes round. Pure. */
        @JvmStatic
        fun around(size: Int, at: Int, dir: Int): List<Int> {
            if (size < 2) return emptyList()
            val on = if (dir < 0) -1 else 1
            return listOf(on, 2 * on, -on).map { Math.floorMod(at + it, size) }.distinct().filter { it != at }
        }

        /** The show's picture: the guide's own, else its backdrop, else one found by name ("" for none yet). */
        @JvmStatic
        fun pictureOf(c: android.content.Context, p: Xtream.Program, known: LiveTmdb.Info?, again: Runnable?): String {
            if (p.icon.isNotEmpty()) return p.icon
            val backdrop = known?.backdrop ?: ""
            if (backdrop.isNotEmpty()) return backdrop
            // Its details are on their way, with the right picture: by name alone it can be another film's, which then changed.
            return if (known == null && LiveTmdb.asking(p.title)) "" else LiveArt.of(c, p, again)
        }
    }
}
