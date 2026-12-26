package com.glasslauncher.tv.live

import com.glasslauncher.tv.live.LiveView.Companion.programAt
import java.util.ArrayList

/** The sleep timer: its choices, the card before it goes off, and Live TV going to sleep. */
internal class LiveSleep(view: LiveView) : LivePart(view) {
    companion object {
        private const val SLEEP_WARNING = 60_000L
    }

    // MARK: - Sleep timer

    /** When the TV goes to sleep (wall clock), 0 when the timer is off. */
    var sleepAt: Long = 0
    private var sleepCard: LiveSheet? = null
    private val sleepTick = Runnable { sleepTick() }

    /** When the sleep timer goes off (0: it's off); the player shows it. */
    fun sleepAt(): Long {
        return sleepAt
    }

    /** Off, the time it's set for, in so many minutes, or at the end of the show on now. */
    fun choices(): List<LivePlayerTray.Choice> {
        val now = System.currentTimeMillis()
        val playing = live.playing()
        val progs = if (playing == null) null else view.guideShows.programs(playing)
        val at = if (progs == null) -1 else programAt(progs, now)
        val end = if (at >= 0) progs!![at].end else 0L
        val out: MutableList<LivePlayerTray.Choice> = ArrayList()
        out.add(LivePlayerTray.Choice(Ui.tr("Desligado", "Off"), sleepAt <= 0, "") { setSleep(0) })
        if (sleepAt > 0 && sleepAt != end) out.add(LivePlayerTray.Choice(Ui.time(sleepAt), true, "") {})
        for (m in intArrayOf(15, 30, 60, 90, 120)) {
            out.add(LivePlayerTray.Choice(if (m < 60) "$m" + Ui.min() else if (m % 60 == 0) "${m / 60}" + Ui.hr() else "${m / 60}" + Ui.hr() + " ${m % 60}" + Ui.min(), false, "") {
                setSleep(System.currentTimeMillis() + m * 60_000L)
            })
        }
        if (end > now + SLEEP_WARNING) {
            out.add(LivePlayerTray.Choice(Ui.tr("No fim deste programa", "At the end of this show") + "  ·  " + Ui.time(end), sleepAt == end, "") { setSleep(end) })
        }
        return out
    }

    private fun setSleep(at: Long) {
        sleepAt = at
        view.removeCallbacks(sleepTick)
        if (sleepCard != null) {
            sleepCard!!.dismiss()
            sleepCard = null
        }
        if (at <= 0) {
            view.notices.flash(Ui.tr("Timer desligado", "Sleep timer off"))
            return
        }
        // The card a minute before (straight away when that's sooner).
        view.postDelayed(sleepTick, Math.max(0L, at - SLEEP_WARNING - System.currentTimeMillis()))
        view.notices.flash(Ui.tr("A TV dorme às ", "The TV sleeps at ") + Ui.time(at))
    }

    /** Live TV left the screen (Home, another app): the timer goes off quietly, its card with it. */
    fun cancelSleep() {
        view.notices.dismissUpNext()        // an Up next card goes with the screen too
        view.nextCard.hide()
        if (sleepAt <= 0 && sleepCard == null) return
        sleepAt = 0
        view.removeCallbacks(sleepTick)
        if (sleepCard != null) {
            sleepCard!!.setOnCancelListener(null)
            sleepCard!!.dismiss()
            sleepCard = null
        }
    }

    /** The last minute: a card counting down (Keep watching, Sleep now); then the TV goes to sleep. */
    private fun sleepTick() {
        if (sleepAt <= 0) return
        val left = sleepAt - System.currentTimeMillis()
        if (left <= 0) {
            if (sleepCard != null) sleepCard!!.dismiss()
            sleepCard = null
            sleepAt = 0
            goToSleep()
            return
        }
        val text = Ui.tr("A TV vai dormir em ", "The TV goes to sleep in ") + ((left + 999) / 1000) + " s."
        if (sleepCard == null) {
            sleepCard = LiveSheet.menu(context)
                .setTitle(Ui.tr("Timer para dormir", "Sleep timer"))
                .setMessage(text)
                .setPositiveButton(Ui.tr("Continuar assistindo", "Keep watching"), android.content.DialogInterface.OnClickListener { _, _ ->
                    sleepCard = null
                    setSleep(0)
                })
                .setNegativeButton(Ui.tr("Dormir agora", "Sleep now"), android.content.DialogInterface.OnClickListener { _, _ ->
                    sleepCard = null
                    sleepAt = 0
                    view.removeCallbacks(sleepTick)
                    goToSleep()
                })
                .setOnCancelListener(android.content.DialogInterface.OnCancelListener {      // Back: as Keep watching
                    sleepCard = null
                    setSleep(0)
                })
                .setIcons("play", "bedtime")
                .create()
            sleepCard!!.show()
        } else {
            sleepCard!!.setMessage(text)
        }
        view.postDelayed(sleepTick, 1000)
    }

    /**
     * The TV's own sleep key, through the TV's ADB (the connection the home screen's switch uses), then Live TV
     * closes (the stream stops). Without that connection Live TV only closes and the TV sleeps by its own settings.
     */
    private fun goToSleep() {
        val app = context.applicationContext
        if (RecordOff.instead(app)) {
            live.finish()
            return
        }
        Thread({
            if (!com.glasslauncher.tv.data.LocalShell.runCommand(app, "input keyevent KEYCODE_SLEEP")) {
                AppLog.w("live: couldn't put the TV to sleep")
            }
            view.post { live.finish() }
        }, "sleep").start()
    }
}
