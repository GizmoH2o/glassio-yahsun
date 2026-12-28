package com.glasslauncher.tv.live

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.HomeKeyService
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.VodCards
import com.glasslauncher.tv.ui.MiniLive
import com.glasslauncher.tv.ui.Notice
import org.json.JSONException
import org.json.JSONObject

/** What an alert's card can do, and what it needs to know for it. */
internal object AlertActs {
    enum class Act { WATCH, SMALL, LATER, MUTE, PLAY, MORE, RECORD, RECORDINGS, SWITCH, CLOSE }

    class On(@JvmField val id: Int, @JvmField val num: Int, @JvmField val name: String, @JvmField val country: String)

    /** Looked up while the card's up: the channels showing it, its crests, its show (for a picture), another airing to record. */
    class Plan {
        @JvmField var channels: List<On> = emptyList()
        @JvmField var match: LiveMatchCards.Match? = null
        @JvmField val matches = HashMap<LiveAlert, LiveMatchCards.Match>()
        @JvmField var show: Xtream.Program? = null
        @JvmField var bitmap: Bitmap? = null
        @JvmField var record: LiveSchedule.Item? = null
        /** A small picture can play: a stream to spare for it. */
        @JvmField var small = false
    }

    /** Blocking. */
    fun plan(app: GlassApp, alerts: List<LiveAlert>): Plan {
        val out = Plan()
        if (alerts.any { it.kind == LiveAlert.MATCH || it.kind == LiveAlert.REMINDER || LiveAlertRules.scored(it.kind) }) {
            for (a in alerts) LiveMatchCards.find(a.title, a.start)?.let { out.matches[a] = it }
            if (out.matches.size < alerts.size) {
                runCatching { LiveMatchCards.refresh(app) }
                for (a in alerts) LiveMatchCards.find(a.title, a.start)?.let { out.matches[a] = it }
            }
        }
        val a = alerts[0]
        out.match = out.matches[a]
        if (alerts.size > 1) return out
        if (a.kind == LiveAlert.WORDS) {
            if (a.picture.isNotEmpty()) out.bitmap = com.glasslauncher.tv.net.HaPicture.read(app.settings, a.picture)
            return out
        }
        if (a.kind == LiveAlert.RECORDING) out.record = again(app, a)
        if (a.channel < 0 || a.playlist.isNotEmpty()) return out
        out.show = Xtream.Program().also { it.title = a.title; it.start = a.start; it.end = a.until }
        val it = item(app, a) ?: return out
        if (!LiveAlertRules.scored(a.kind) && a.kind != LiveAlert.RECORDING) {
            val all = if (LiveFollow.isAlert(it)) LiveFollow.airing(app, it) else LiveFollow.showing(app, it)
            val theirs = if (app.settings.kidsMode || LiveProfiles.kids(app)) Xtream.saved(app)?.let { l -> LiveProfiles.kidsOnly(app, l) } else null
            out.channels = all.mapNotNull { row -> row[0] as? Xtream.Channel }.filter { ch -> theirs == null || theirs.find(ch.id) != null }.distinctBy { ch -> ch.id }
                .map { ch -> On(ch.id, ch.num, LiveHome.shownName(app, ch), LiveHome.countryOf(app, ch)) }
        }
        out.small = spare(app)
        return out
    }

    /** Whether the playlist has a stream left for a small picture beside what's playing. */
    private fun spare(app: GlassApp): Boolean {
        if (Notice.front) return true
        if (!HomeKeyService.connected) return false
        return Xtream.knownMax(app) != 1 || HomeKeyService.frontPkg != app.packageName
    }

    /** The reminder it came from, or the same made of what it says. */
    private fun item(c: Context, a: LiveAlert): LiveSchedule.Item? {
        if (a.set.isNotEmpty()) try {
            return LiveSchedule.Item.of(JSONObject(a.set))
        } catch (e: JSONException) {
            return null
        }
        val it = LiveSchedule.Item()
        it.kind = LiveSchedule.REMIND
        it.ch = Xtream.saved(c)?.find(a.channel) ?: return null
        it.title = a.title
        it.start = a.start
        it.end = a.until
        return it
    }

    /** A recording that went wrong: its next airing, on its own channel or another; null when the guide has none. */
    private fun again(c: Context, a: LiveAlert): LiveSchedule.Item? {
        val key = Xtream.fold(a.title)
        if (key.length < 3) return null
        val l = Xtream.saved(c) ?: return null
        val now = System.currentTimeMillis()
        val hide = LiveHide.away(c, l, false)
        val found = XmltvStore.findAll(c, key.split(' ').toTypedArray(), now, now + 7 * 24 * 3600_000L, 40).filter { it.start > now + 60_000L && Xtream.fold(it.title) == key }
        for (f in found.sortedBy { it.start }) {
            val all = l.all().filter { it.epg.equals(f.epg, true) && it.id !in hide && !LiveOptions.isLockedAnyProcess(c, it.category) }
            val ch = all.firstOrNull { it.id == a.channel } ?: all.firstOrNull() ?: continue
            return LiveSchedule.Item().also { it.kind = LiveSchedule.RECORD; it.ch = ch; it.title = f.title ?: a.title; it.about = f.about; it.start = f.start; it.end = f.end }
        }
        return null
    }

    /** The opened card's buttons, the first the one it's for. */
    fun acts(app: GlassApp, a: LiveAlert, p: Plan?): List<Act> {
        val out = ArrayList<Act>()
        when (a.kind) {
            LiveAlert.MATCH, LiveAlert.SHOW, LiveAlert.REMINDER, LiveAlert.GOAL, LiveAlert.CLOSE, LiveAlert.NEWS -> {
                if (a.playlist.isNotEmpty()) return listOf(Act.SWITCH, Act.CLOSE)
                if (a.channel < 0) return out
                out.add(Act.WATCH)
                if (p?.small == true) out.add(Act.SMALL)
                if (a.kind == LiveAlert.REMINDER && LiveOptions.snooze(app) > 0) out.add(Act.LATER)
                if (a.kind != LiveAlert.REMINDER) out.add(Act.MUTE)
            }
            LiveAlert.EPISODE -> {
                out.add(Act.PLAY)
                out.add(Act.MORE)
                out.add(Act.MUTE)
            }
            LiveAlert.RECORDING -> {
                if (p?.record != null) out.add(Act.RECORD)
                out.add(Act.RECORDINGS)
            }
            LiveAlert.SUBSCRIPTION -> out.add(Act.CLOSE)
        }
        return out
    }

    fun name(act: Act, a: LiveAlert, p: Plan?): String = when (act) {
        Act.WATCH -> Ui.tr("Assistir", "Watch")
        Act.SMALL -> Ui.tr("Imagem pequena", "Small picture")
        Act.LATER -> Ui.tr("Em ", "In ") + GlassApp.of()?.let { LiveOptions.snooze(it) } + Ui.min()
        Act.MUTE -> if (a.kind == LiveAlert.SHOW || a.kind == LiveAlert.EPISODE) Ui.tr("Este programa não", "Not this show") else Ui.tr("Este jogo não", "Not this match")
        Act.PLAY -> Ui.tr("Reproduzir", "Play")
        Act.MORE -> Ui.tr("Mais informações", "More info")
        Act.RECORD -> Ui.tr("Gravar às ", "Record at ") + (p?.record?.let { AlertWords.day(it.start) + Ui.time(it.start) } ?: "")
        Act.RECORDINGS -> Ui.tr("Ver gravações", "See recordings")
        Act.SWITCH -> Ui.tr("Mudar agora", "Switch now")
        Act.CLOSE -> if (a.playlist.isNotEmpty()) Ui.tr("Agora não", "Not now") else Ui.tr("Fechar", "Close")
    }

    // ---- Done (main thread)

    fun run(app: GlassApp, a: LiveAlert, act: Act, p: Plan?, channel: Int) {
        when (act) {
            Act.WATCH -> watch(app, a, channel)
            Act.SMALL -> small(app, a, channel)
            Act.LATER -> later(app, a)
            Act.MUTE -> {
                stay(app, a)
                AlertMutes.mute(app, a)
            }
            Act.PLAY -> episode(app, a, true)
            Act.MORE -> episode(app, a, false)
            Act.RECORD -> p?.record?.let { r -> off { LiveSchedule.add(app, r) } }
            Act.RECORDINGS -> go(app, HomeApps.liveIntent(app, -1, false).putExtra(Live.EXTRA_RECORDING, ""))
            Act.SWITCH -> go(app, HomeApps.liveIntent(app, -1, false).putExtra(Live.EXTRA_PLAYLIST, a.playlist))
            Act.CLOSE -> stay(app, a)
        }
    }

    /** One of several on a card, or one from the day's list: where it leads. */
    fun open(app: GlassApp, a: LiveAlert) {
        when {
            a.playlist.isNotEmpty() -> run(app, a, Act.SWITCH, null, -1)
            a.kind == LiveAlert.EPISODE -> episode(app, a, false)
            a.kind == LiveAlert.RECORDING -> run(app, a, Act.RECORDINGS, null, -1)
            a.channel >= 0 -> watch(app, a, a.channel)
        }
    }

    fun watch(app: GlassApp, a: LiveAlert, channel: Int) {
        stay(app, a)
        SmallPicture.close()
        go(app, HomeApps.liveIntent(app, channel, false))
    }

    /** No changing channel as it starts, after all. */
    fun stay(app: GlassApp, a: LiveAlert) {
        val it = (if (a.set.isEmpty()) null else item(app, a)) ?: return
        off { LiveSchedule.remove(app, it.`as`(LiveSchedule.SWITCH).key()) }
    }

    private fun later(app: GlassApp, a: LiveAlert) {
        val it = item(app, a)?.`as`(LiveSchedule.REMIND) ?: return
        it.at = System.currentTimeMillis() + LiveOptions.snooze(app) * 60_000L
        off {
            LiveSchedule.remove(app, it.`as`(LiveSchedule.SWITCH).key())
            LiveSchedule.add(app, it)
        }
    }

    private fun small(app: GlassApp, a: LiveAlert, channel: Int) {
        stay(app, a)
        off {
            val m = runCatching { LiveHome.miniFor(app, channel) }.getOrNull()
            Handler(Looper.getMainLooper()).post {
                val service = HomeKeyService.instance
                if (m == null) AppLog.w("alert: no address for the small picture")
                else if (Notice.front) MiniLive.now.value = m
                else if (service != null) SmallPicture.show(service, m)
            }
        }
    }

    private fun episode(app: GlassApp, a: LiveAlert, play: Boolean) {
        val h = app.shelf.airing.value.firstOrNull { it.item.key == a.item }?.item ?: return
        val going = app.cw.items.value.firstOrNull { it.key == h.key } ?: h
        val page = { app.requestTitle.value = h }
        if (!play || !NuvioLaunch.playable(app, app.settings) || VodCards.isIt(going)) home(app)
        if (!play) page()
        else if (!VodCards.isIt(going) && NuvioLaunch.playable(app, app.settings)) NuvioLaunch.resume(app, app.settings, app.http, going)
        else VodCards.resume(app, going) { page() }
    }

    private fun home(app: GlassApp) {
        if (!Notice.front) go(app, Intent(app, com.glasslauncher.tv.MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .putExtra(HomeKeyService.EXTRA_BY_KEY, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    private fun go(c: Context, i: Intent) {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            AppLog.w("alert: couldn't open: " + e.message)
        }
    }

    private fun off(work: () -> Unit) = Thread({ runCatching(work).onFailure { AppLog.w("alert: $it") } }, "alert-act").start()

    // ---- Made (any process)

    /** A reminder due: the show's, or a followed match's. `playlist`: it's set on that one, put aside. */
    fun remind(c: Context, it: LiveSchedule.Item, playlist: String) {
        val now = System.currentTimeMillis()
        val match = playlist.isEmpty() && LiveFollow.isAlert(it)
        val a = LiveAlert(if (match) LiveAlert.MATCH else LiveAlert.REMINDER, if (match) LiveMatchDay.teams(it.title) else it.title).on(c, it.ch)
        a.start = it.start
        a.until = it.end
        a.set = try { it.json().toString() } catch (e: JSONException) { "" }
        a.key = it.key() + ":" + it.at
        if (match) a.term = it.series!!.substring(LiveFollow.SERIES.length)
        if (playlist.isNotEmpty()) {
            a.playlist = playlist
            a.note = Ui.tr("Na outra lista: ", "On your other playlist: ") + LivePlaylists.nameOf(c, playlist)
        }
        // A match that's followed always asks: it mustn't cut into what's on by itself.
        val auto = playlist.isEmpty() && it.at == 0L && !match && (it.auto || LiveOptions.remindAuto(c))
        if (auto && it.start - now <= AlertCard.COUNTDOWN + 5_000) {
            a.changes = true
            a.key = "change:" + a.key
        } else if (auto) {
            LiveSchedule.add(c, it.`as`(LiveSchedule.SWITCH))
            a.note = Ui.tr("Muda de canal quando começar", "Changes channel when it starts")
        }
        AlertCentre.tell(c, a)
    }

    /** A recording that failed, was cut short or was missed: `head` says which. */
    fun recording(c: Context, r: LiveRecordings.Rec, head: String) {
        val a = LiveAlert(LiveAlert.RECORDING, r.title.ifEmpty { r.ch?.name ?: "" }).on(c, r.ch)
        a.line = head
        a.note = (r.why ?: "").replaceFirstChar { it.uppercase() }
        a.key = r.id + ":" + r.start
        AlertCentre.tell(c, a)
    }

    /** The subscription ending within a week (Xtream's account): once a day. */
    fun subscription(c: Context, acc: Xtream.Account) {
        val now = System.currentTimeMillis()
        val left = acc.expires - now
        if (acc.expires <= 0 || left > 7 * 24 * 3600_000L) return
        val days = (left / (24 * 3600_000L)).coerceAtLeast(0)
        val a = LiveAlert(LiveAlert.SUBSCRIPTION, if (left <= 0) Ui.tr("Sua assinatura de IPTV acabou", "Your IPTV subscription has ended")
            else Ui.tr("Sua assinatura de IPTV acaba em ", "Your IPTV subscription ends in ") + (if (days <= 0) Ui.tr("menos de um dia", "under a day")
            else days.toString() + (if (days == 1L) Ui.tr(" dia", " day") else Ui.tr(" dias", " days"))))
        a.line = java.text.SimpleDateFormat("EEE d MMM", Ui.locale()).format(java.util.Date(acc.expires))
        a.key = "sub:" + java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(java.util.Date(now))
        AlertCentre.tell(c, a)
    }

    /** Home Assistant's words, with a picture or not. */
    fun words(c: Context, title: String, message: String, seconds: Int, picture: String) {
        val a = LiveAlert(LiveAlert.WORDS, title)
        a.note = message
        a.seconds = seconds
        a.picture = picture
        AlertCentre.tell(c, a)
    }
}

/** What the cards and the day's list say. */
internal object AlertWords {
    /** The line over the title. */
    fun line(a: LiveAlert, now: Long): String {
        val on = if (a.name.isEmpty()) "" else Ui.tr(", em ", ", on ") + a.name
        return when (a.kind) {
            LiveAlert.MATCH, LiveAlert.SHOW -> if (a.start > now + 30_000) Ui.tr("Começa às ", "Starts at ") + Ui.time(a.start) + on
                else (if (a.kind == LiveAlert.SHOW) Ui.tr("Estreia, começou agora", "First episode, just started") else Ui.tr("Começou agora", "Just started")) + on
            LiveAlert.REMINDER -> if (a.start > now + 90_000 && !a.changes) Ui.tr("Seu lembrete, às ", "Your reminder, at ") + Ui.time(a.start) + on
                else Ui.tr("Seu lembrete", "Your reminder") + on
            LiveAlert.EPISODE -> Ui.tr("Episódio novo, saiu hoje", "New episode, out today")
            else -> a.line
        }
    }

    fun changing(a: LiveAlert, now: Long): String {
        val s = ((a.start - now + 999) / 1000).coerceAtLeast(0)
        return Ui.tr("Mudando de canal em ", "Changing channel in ") + s + (if (s == 1L) Ui.tr(" segundo", " second") else Ui.tr(" segundos", " seconds"))
    }

    /** 63' as 63 min; HT and FT in words. */
    fun clock(c: String): String = when {
        c.endsWith("'") -> c.dropLast(1).trimEnd('\'') + Ui.min()
        c == "HT" -> Ui.tr("Intervalo", "Half-time")
        c == "FT" -> Ui.tr("Fim de jogo", "Full-time")
        else -> c
    }

    fun several(all: List<LiveAlert>): String = all.size.toString() + when (all[0].kind) {
        LiveAlert.MATCH -> Ui.tr(" jogos começaram agora", " matches just started")
        LiveAlert.SHOW -> Ui.tr(" programas novos começaram agora", " new shows just started")
        else -> Ui.tr(" episódios novos", " new episodes")
    }

    fun channels(n: Int): String = Ui.tr("Passa em ", "Showing on ") + n + Ui.tr(" canais", " channels")

    fun where(a: LiveAlert): String = if (a.kind == LiveAlert.EPISODE || a.name.isEmpty()) a.note else (if (a.num > 0) a.num.toString() + "  " else "") + a.name

    fun homeDoes(a: LiveAlert, group: Boolean): String = when {
        group -> Ui.tr("Início abre a lista", "Home opens the list")
        a.changes -> Ui.tr("Início vai agora", "Home goes now")
        LiveAlertRules.scored(a.kind) -> Ui.tr("Início vai para o jogo", "Home goes to the match")
        else -> Ui.tr("Início abre", "Home opens it")
    }

    /** Its line in the day's list. */
    fun past(a: LiveAlert): String = when (a.kind) {
        LiveAlert.GOAL, LiveAlert.CLOSE, LiveAlert.NEWS -> a.line + "  ·  " + a.homeScore + "–" + a.awayScore + (if (a.name.isEmpty()) "" else "  ·  " + a.name)
        LiveAlert.EPISODE -> Ui.tr("Episódio novo", "New episode") + "  ·  " + a.note
        LiveAlert.RECORDING -> a.line + (if (a.note.isEmpty()) "" else "  ·  " + a.note)
        LiveAlert.SUBSCRIPTION -> a.line
        else -> (if (a.kind == LiveAlert.REMINDER) Ui.tr("Seu lembrete", "Your reminder") else if (a.kind == LiveAlert.SHOW) Ui.tr("Estreia", "First episode")
            else Ui.tr("Começou às ", "Started at ") + Ui.time(a.start)) + (if (a.name.isEmpty()) "" else "  ·  " + a.name)
    }

    /** "" today, else the day's short name with a space. */
    fun day(at: Long): String {
        val f = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT)
        return if (f.format(java.util.Date(at)) == f.format(java.util.Date())) "" else java.text.SimpleDateFormat("EEE ", Ui.locale()).format(java.util.Date(at))
    }
}
