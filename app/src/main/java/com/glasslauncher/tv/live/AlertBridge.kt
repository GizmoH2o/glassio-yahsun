package com.glasslauncher.tv.live

import android.content.Context
import com.glasslauncher.tv.GlassApp

/** The alerts, for the rest of Glassio: the remote's buttons, the phone, Home Assistant, the bell's page and Settings. */
object AlertBridge {
    fun start(app: GlassApp) = AlertWatch.start(app)

    fun takesHome(): Boolean = AlertCentre.takesHome()
    fun home() = AlertCentre.home()
    fun key(code: Int, down: Boolean, repeat: Int): Boolean = AlertCentre.key(code, down, repeat)
    fun phone(name: String): Boolean {
        if (name == "back" && SmallPicture.showing && !AlertCentre.up()) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { SmallPicture.close() }
            return true
        }
        return AlertCentre.phone(name)
    }

    private var backDown = false

    /** Back with the small picture up closes it; true: the press was its own. */
    fun pictureBack(down: Boolean, repeat: Int): Boolean {
        if (down) {
            if (repeat == 0) backDown = SmallPicture.showing
            return backDown
        }
        if (!backDown) return false
        backDown = false
        SmallPicture.close()
        return true
    }

    fun words(c: Context, title: String, message: String, seconds: Int, picture: String) = AlertActs.words(c, title, message, seconds, picture)

    /** One line of the day's list, for the bell's page. */
    class Told(val id: String, val title: String, val line: String, val at: Long, val on: Boolean, val picture: String, val logo: String,
               val homeLogo: String, val awayLogo: String, val homeColor: Int, val awayColor: Int, val seen: Boolean,
               /** The channel it's on ("": none) and when what it's about starts. */ val channel: Int = -1, val name: String = "", val start: Long = 0, val open: () -> Unit)

    /** What was told (or kept for later) within a day, the latest first. Blocking. */
    fun told(app: GlassApp): List<Told> {
        Ui.init(app)
        val now = System.currentTimeMillis()
        return AlertCentre.list(app).map { a ->
            val m = LiveMatchCards.find(a.title, a.start)
            val show = if (a.picture.isEmpty() && m == null && a.channel >= 0) Xtream.Program().also { it.title = a.title } else null
            Told(a.kind + ":" + a.key, a.title, AlertWords.past(a), a.at, LiveAlertRules.stillOn(a, now),
                a.picture.ifEmpty { if (show == null) "" else LiveArt.of(app, show, null) }, a.logo, m?.homeLogo ?: "", m?.awayLogo ?: "", m?.homeColor ?: 0, m?.awayColor ?: 0, a.seen, a.channel, a.name, a.start) { AlertActs.open(app, a) }
        }
    }

    // ---- Settings › Alerts

    fun teams(c: Context): List<String> = LiveFollow.all(c)
    /** 0 everything, 1 when it starts, 2 nothing. */
    fun team(app: GlassApp, name: String): Int = AlertMutes.team(app, name)
    fun setTeam(app: GlassApp, name: String, level: Int) = AlertMutes.setTeam(app, name, level)
    fun muted(app: GlassApp): Int = AlertMutes.shows(app.settings.alertOff)
}
