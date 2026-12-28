package com.glasslauncher.tv.live

import android.content.Context
import android.os.PowerManager
import com.glasslauncher.tv.GlassApp
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Looks for what's worth telling, in the home screen's process, whatever is in front: matches and first episodes starting
 * on your channels, goals and close games of the teams you follow, new episodes of the series in your library. Reminders
 * come by their own alarms (ScheduleReceiver).
 */
internal object AlertWatch {
    private const val EVERY = 60_000L
    /** An episode is news for a day. */
    private const val EPISODE_DAY = 24 * 3600_000L

    @Volatile private var started = false

    fun start(app: GlassApp) {
        if (started) return
        started = true
        Thread({
            Thread.sleep(20_000)       // after the home screen's own start
            while (true) {
                runCatching { look(app) }.onFailure { AppLog.w("alerts: $it") }
                Thread.sleep(EVERY)
            }
        }, "alert-watch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    private fun look(app: GlassApp) {
        val on = (app.getSystemService(Context.POWER_SERVICE) as PowerManager?)?.isInteractive != false
        LiveOptions.reread(app)
        listen(app, on && LiveOptions.scores(app) && LiveFollow.all(app).isNotEmpty())
        if (!on) return
        for (s in LiveStarts.due(app)) {
            val a = LiveAlert(if (s.match) LiveAlert.MATCH else LiveAlert.SHOW, if (s.match) LiveMatchDay.teams(s.p.title) else s.p.title).on(app, s.ch)
            a.start = s.p.start
            a.until = s.p.end
            a.key = s.key
            AlertCentre.tell(app, a)
        }
        episodes(app)
    }

    // ---- Scores

    private var listening = false

    private fun listen(app: GlassApp, on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) LiveScores.get(app).watch(scores) else LiveScores.get(app).unwatch(scores)
    }

    private val scores = object : LiveScores.Listener {
        override fun changed() {}

        override fun goal(s: LiveScores.Score, forHome: Boolean) {
            val team = if (forHome) s.homeName.ifEmpty { s.home } else s.awayName.ifEmpty { s.away }
            tell(LiveAlert.GOAL, s, (if (s.goals()) Ui.tr("Gol, ", "Goal, ") else Ui.tr("Ponto, ", "Score, ")) + team)
        }

        override fun news(s: LiveScores.Score, line: String) = tell(LiveAlert.NEWS, s, line.substringBefore("  ·  "))     // (the card has the score)

        override fun close(s: LiveScores.Score) = tell(LiveAlert.CLOSE, s, Ui.tr("Jogo apertado", "Close game"))
    }

    private fun tell(kind: String, s: LiveScores.Score, line: String) {
        val app = GlassApp.of() ?: return
        Thread({
            // Watching it (live or its catch-up): seen there.
            if (LiveAlerts.watching(app, s, showOn(app))) return@Thread
            val a = LiveAlert(kind, s.homeName.ifEmpty { s.home } + " v " + s.awayName.ifEmpty { s.away })
            val ch = LiveAlerts.channelFor(app, s)
            a.on(app, ch)
            a.line = line
            a.home = s.homeName.ifEmpty { s.home }
            a.away = s.awayName.ifEmpty { s.away }
            a.homeScore = s.homeScore
            a.awayScore = s.awayScore
            a.clock = s.clock
            a.start = s.start
            a.until = System.currentTimeMillis() + 60 * 60_000L
            a.term = s.term
            a.key = s.event + ":" + s.homeScore + ":" + s.awayScore + ":" + line
            AlertCentre.tell(app, a)
        }, "alert-score").start()
    }

    // ---- New episodes

    private fun episodes(app: GlassApp) {
        if (!app.settings.alertEpisodes) return
        val now = System.currentTimeMillis()
        val sp = app.getSharedPreferences("glass_alerts", Context.MODE_PRIVATE)
        val told = sp.getStringSet("episodes", null)
        val out = app.shelf.airing.value.filter { news(it.episode.released, now) }
        if (out.isEmpty()) return
        val keys = out.associateBy { it.item.key + "|" + it.episode.season + "|" + it.episode.episode + "|" + it.episode.released }
        val fresh = keys.filterKeys { told == null || it !in told }
        if (fresh.isEmpty()) return
        sp.edit().putStringSet("episodes", (told.orEmpty() + fresh.keys).filter { now - (it.substringAfterLast('|').toLongOrNull() ?: 0L) < 3 * EPISODE_DAY }.toSet()).apply()
        for ((key, e) in fresh) {
            val a = LiveAlert(LiveAlert.EPISODE, e.item.name)
            a.note = "S" + e.episode.season + " E" + e.episode.episode + (if (e.episode.title.isBlank()) "" else ", " + e.episode.title)
            a.item = e.item.key
            a.picture = e.item.background.ifBlank { e.item.poster }
            a.key = key
            AlertCentre.tell(app, a)
        }
    }

    /** Whether an episode out at `released` is today's news. Pure. */
    fun news(released: Long, now: Long): Boolean = released in (now - EPISODE_DAY)..now

    // ---- What's being watched

    /** Whether what `a` is about is on in Live TV now: its channel, or the same match on another. */
    fun watching(c: Context, a: LiveAlert): Boolean {
        if (a.channel < 0 || a.kind == LiveAlert.RECORDING) return false
        if (Live.watching(c, a.channel) && (LiveAlertRules.starts(a.kind) || a.kind == LiveAlert.REMINDER)) return true
        if (a.kind != LiveAlert.MATCH) return false
        val g = LiveMatchGroup.of(a.title, a.start) ?: return false
        return g.same(LiveMatchGroup.of(showOn(c), a.start), null)
    }

    /** The show on in Live TV (a catch-up's too), "" when there's none. */
    private fun showOn(c: Context): String {
        val f = File(c.filesDir, Live.SHOW_FILE)
        if (!f.exists()) return ""
        return try {
            FileInputStream(f).use { Xtream.read(it) }.trim()
        } catch (e: IOException) {
            ""
        }
    }
}
