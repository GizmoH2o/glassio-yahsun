package com.glasslauncher.tv.net

import android.content.Context
import android.os.SystemClock
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.AppsWatching
import com.glasslauncher.tv.data.HeroItem
import com.glasslauncher.tv.data.HeroPicks
import com.glasslauncher.tv.data.HomeShelf
import com.glasslauncher.tv.data.HomeSleep
import com.glasslauncher.tv.data.LiveCards
import com.glasslauncher.tv.data.LocalShell
import com.glasslauncher.tv.data.NowPlaying
import com.glasslauncher.tv.data.NuvioLaunch
import com.glasslauncher.tv.data.PhonePad
import com.glasslauncher.tv.data.TitleDetails
import com.glasslauncher.tv.data.VodCards
import com.glasslauncher.tv.live.LiveHome
import com.glasslauncher.tv.live.PhoneLink
import com.glasslauncher.tv.live.VodOpen
import com.glasslauncher.tv.ui.OnTv
import com.glasslauncher.tv.ui.Screen
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * The phone remote as the TV's second screen: what's on it this moment (a title selected, what plays, the channel, a
 * text box waiting for words) and what the phone does with it. Worked out only when a phone asks; with "Phone remote
 * follows the TV" off, only what the plain remote needs.
 */
internal class PhoneNow(private val app: GlassApp, private val api: PhoneRemoteApi) {
    /** Titles and shows the phone was told of, by their keys: what it can then ask to play or open. */
    private val told = object : LinkedHashMap<String, HeroItem>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, HeroItem>) = size > 400
    }
    private val shows = object : LinkedHashMap<String, LiveHome.Airing>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, LiveHome.Airing>) = size > 200
    }

    // MARK: - What's on

    fun now(): JSONObject {
        val me = app.profiles.current()
        val out = JSONObject().put("name", com.glasslauncher.tv.data.LanSync.myName(app)).put("who", who(me))
            .put("look", com.glasslauncher.tv.ui.lookOf(app.settings.theme, app.settings.dockStyle).name.lowercase()).put("sleep", HomeSleep.at(app))
        val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        out.put("volume", am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC))
        val track = NowPlaying.track.value?.takeIf { it.title.isNotBlank() }
        if (track != null) out.put("music", JSONObject().put("title", track.title).put("sub", track.artist).put("app", api.appName(track.pkg))
            .put("art", if (track.art != null) "/api/now/art?k=" + track.key.hashCode() else "").put("pos", track.positionNow()).put("dur", track.duration).put("paused", !track.playing))
        val on = when {
            !(app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive -> JSONObject().put("mode", "off")
            !app.settings.phoneFollow -> JSONObject().put("mode", "plain")
            OnTv.front -> home()
            else -> PhoneLink.ask(app, "now")?.also { player(it) } ?: elsewhere()
        }
        for (k in on.keys()) out.put(k, on.get(k))
        return out
    }

    private fun who(p: com.glasslauncher.tv.data.HomeProfiles.Profile) = JSONObject().put("id", p.id).put("name", p.name).put("kids", p.kids)
        .put("color", String.format("#%06x", com.glasslauncher.tv.ui.accentArgb(app.profiles.accentOf(p)) and 0xFFFFFF))

    private fun home(): JSONObject {
        val out = JSONObject().put("mode", "home").put("screen", OnTv.screen.name)
        PhonePad.now()?.let { out.put("typing", PhonePad.json(it)) }
        OnTv.now()?.let { out.put("item", title(filled(it))) }
        return out
    }

    /** What the player said, made ready for the phone: pictures it can open. */
    private fun player(o: JSONObject) {
        val art = o.optString("art")
        if (art.isNotEmpty() && !art.startsWith("http")) o.put("art", "")
    }

    @Volatile private var peeked = 0L
    @Volatile private var front = ""
    @Volatile private var keyboard = false

    /** Another app: which, and whether it waits for words. Asked of the TV's shell, every second and a half at most. */
    private fun elsewhere(): JSONObject {
        val up = SystemClock.elapsedRealtime()
        if (up - peeked > PEEK_MS) {
            peeked = up
            LocalShell.run(app, "dumpsys input_method | grep -m1 -o 'mInputShown=[a-z]*'; dumpsys activity activities | grep -m1 -o 'topResumedActivity=.*'; true").getOrNull()?.let {
                front = frontOf(it); keyboard = keyboardOf(it)
            }
        }
        val out = JSONObject().put("mode", "app").put("pkg", front).put("title", if (front == app.packageName) "Glassio" else api.appName(front))
        if (keyboard) out.put("typing", JSONObject().put("title", "").put("secret", false).put("other", true))
        return out
    }

    // MARK: - Titles

    private fun filled(h: HeroItem): HeroItem = app.catalogs.resolve(app.shelf.filled(h))

    private fun tell(h: HeroItem) { synchronized(told) { told[h.key] = h } }

    private fun known(key: String): HeroItem = synchronized(told) { told[key] } ?: api.kept().firstOrNull { it.key == key } ?: error("Look it up again")

    private fun mine(h: HeroItem) = com.glasslauncher.tv.data.Library.among(app.library.mine.value, h)

    private fun web(u: String) = u.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""

    /** A title as the phone shows it. */
    private fun title(h: HeroItem): JSONObject {
        tell(h)
        val live = LiveCards.isLive(h)
        val going = h.takeIf { it.progress >= 0f } ?: app.cw.items.value.firstOrNull { it.key == h.key }
        return JSONObject().put("key", h.key).put("title", h.name).put("logo", web(h.logo)).put("poster", web(h.poster))
            .put("art", web(h.background).ifEmpty { if (h.background.startsWith("file:")) "/api/keep/art?key=" + java.net.URLEncoder.encode(h.key, "UTF-8") else "" })
            .put("live", live).put("film", h.type.equals("movie", true)).put("own", !live && !AppsWatching.isIt(h)).put("mine", mine(h))
            .put("meta", facts(h, going, live)).put("progress", (going?.progress ?: -1f).toDouble()).put("act", act(going, live))
    }

    /** Play, wherever it's watched, as OK on the TV's own Play would. */
    fun play(key: String): String = api.onMain {
        val h = known(key)
        val going = api.kept().firstOrNull { it.key == h.key } ?: h
        com.glasslauncher.tv.ui.OnTv.front.let { if (!it) api.bringHome() }
        when {
            LiveCards.isLive(going) -> LiveCards.open(app, going)
            AppsWatching.isIt(going) -> AppsWatching.open(app, going)
            VodCards.isIt(going) -> VodCards.resume(app, going) { app.requestTitle.value = h }
            NuvioLaunch.playable(app, app.settings) -> NuvioLaunch.resume(app, app.settings, app.http, going)
            else -> VodCards.resume(app, going) { app.requestTitle.value = h }      // in the provider's library, or its page
        }
        "Opening ${h.name}"
    }

    /** Its page, on the TV. */
    fun open(key: String): String = api.onMain {
        val h = known(key)
        api.bringHome()
        app.requestTitle.value = h
        "${h.name} is on the TV"
    }

    /** Into My List, or out of it. */
    fun list(key: String, on: Boolean): String = api.onMain {
        val h = known(key)
        if (on) app.library.add(h) else app.library.takeOut(h) { }
        if (on) "Added to My List" else "Removed from My List"
    }

    /** A title's page on the phone: its story and its episodes. Blocking. */
    fun page(key: String): JSONObject {
        val h = known(key)
        val d = TitleDetails.load(app.http, h)
        if (app.settings.tmdbKey.isNotBlank()) runCatching { runBlocking { app.catalogs.enrich(h) } }
        val rich = filled(h).let {
            it.copy(overview = it.overview.ifBlank { d.overview }, background = it.background.ifBlank { d.background }, logo = it.logo.ifBlank { d.logo }, rating = it.rating.ifBlank { d.rating },
                year = it.year.ifBlank { d.year }, genres = it.genres.ifEmpty { d.genres }, runtime = it.runtime.ifBlank { d.runtime })
        }
        val out = title(rich).put("story", rich.overview).put("cast", d.cast.joinToString(", "))
        val n = d.seasons.keys.count { it > 0 }
        out.put("facts", listOf(if (rich.type.equals("movie", true)) "Film" else "Series", rich.year.take(4), rich.genres.firstOrNull().orEmpty(),
            if (n > 0) "$n season" + (if (n > 1) "s" else "") else rich.runtime, if (rich.rating.isBlank()) "" else "IMDb " + rich.rating).filter { it.isNotBlank() }.joinToString(" · "))
        val at = (app.cw.items.value.firstOrNull { it.key == h.key } ?: h).sub.let { HomeShelf.episodeOf(it) }
        if (at != null) out.put("season", at.first).put("episode", at.second)
        val seasons = JSONArray()
        val today = System.currentTimeMillis()
        for ((s, list) in d.seasons) {
            val eps = JSONArray()
            for (e in list) if (e.released <= today) eps.put(JSONObject().put("n", e.number).put("name", e.name).put("thumb", web(e.thumb)))
            if (eps.length() > 0) seasons.put(JSONObject().put("n", s).put("episodes", eps))
        }
        return out.put("seasons", seasons)
    }

    /** One of its episodes on the TV: on demand where it was watched so, else in the app for titles, else on demand. */
    fun episode(key: String, season: Int, number: Int, name: String): String {
        val h = known(key)
        val going = app.cw.items.value.firstOrNull { it.key == h.key }
        val apps = NuvioLaunch.playable(app, app.settings)
        val v = if (apps && (going == null || !VodCards.isIt(going))) null else VodCards.find(app, h)
        api.onMain {
            api.bringHome()
            if (v != null) VodOpen.play(app, v.at(season, number, name))
            else { check(apps) { "Nothing on the TV plays it" }; NuvioLaunch.openEpisode(app, app.settings, app.http, h, season, number) }
        }
        return "Opening S$season E$number"
    }

    // MARK: - Finding

    /** [part]: "titles" (films, series and people) or "live" (channels, on now, later). Blocking. */
    fun find(q: String, part: String): JSONObject {
        val words = q.trim().take(100)
        val out = JSONObject().put("q", q)
        val kids = app.settings.kidsMode
        if (words.length < 2) return out
        if (part == "titles") {
            val list = JSONArray()
            app.recs.search(words).filter { !kids || HeroPicks.isKids(it) }.distinctBy { it.key }.take(20).forEach { list.put(title(filled(it))) }
            val people = JSONArray()
            if (!kids && words.length > 2) app.recs.searchPeople(words).distinctBy { it.id }.take(10).forEach {
                people.put(JSONObject().put("id", it.id).put("name", it.name).put("role", it.role).put("photo", web(it.photo)))
            }
            return out.put("titles", list).put("people", people)
        }
        if (!app.settings.phoneLive) return out
        val now = System.currentTimeMillis()
        val channels = runCatching { LiveHome.findChannels(app, words, 8) }.getOrDefault(mutableListOf())
        val found = runCatching { LiveHome.findShows(app, words, 30) }.getOrDefault(mutableListOf())
        return out.put("channels", airings(channels.distinctBy { it.channel })).put("on", airings(found.filter { it.onNow(now) }.take(8)))
            .put("later", airings(found.filter { it.start > now }.take(12)))
    }

    fun person(id: Int): JSONObject {
        val list = JSONArray()
        if (!app.settings.kidsMode) app.recs.titlesOf(id).distinctBy { it.key }.take(30).forEach { list.put(title(filled(it))) }
        return JSONObject().put("titles", list)
    }

    private fun airings(l: List<LiveHome.Airing>): JSONArray {
        val out = JSONArray()
        for (a in l) {
            synchronized(shows) { shows[a.channel.toString() + ":" + a.start] = a }
            out.put(JSONObject().put("id", a.channel).put("num", a.number).put("name", a.channelName).put("title", a.title).put("start", a.start).put("end", a.end)
                .put("art", web(a.art)).put("logo", api.logo(a.channel, a.logo)).put("remind", a.remind))
        }
        return out
    }

    /** A reminder on the TV for a show found, or it's taken off again. */
    fun remind(id: Int, start: Long): JSONObject {
        check(app.settings.phoneLive) { "Live TV on the phone page is off: Settings › Remote and devices › Phone remote" }
        val a = synchronized(shows) { shows["$id:$start"] } ?: error("Look it up again")
        val said = LiveHome.toggle(app, a, true)
        return JSONObject().put("message", said).put("remind", a.remind)
    }

    // MARK: - The TV

    /** Your TV: the profiles, the sleep timer, the inputs. */
    fun tv(): JSONObject {
        val me = app.profiles.current()
        val all = JSONArray()
        app.profiles.all().forEach { all.put(who(it).put("on", it.id == me.id)) }
        val inputs = JSONArray()
        com.glasslauncher.tv.ui.tvInputs(app).forEach { inputs.put(JSONObject().put("id", it.id).put("name", it.label).put("under", if (it.empty) "Nothing on it" else it.under)) }
        return JSONObject().put("profiles", all).put("sleep", HomeSleep.at(app)).put("minutes", HomeSleep.minutes(app)).put("inputs", inputs)
    }

    fun sleep(minutes: Int): String {
        HomeSleep.set(app, minutes.coerceIn(0, 12 * 60))
        return if (minutes <= 0) "The sleep timer is off" else "The TV sleeps in $minutes minutes"
    }

    fun input(id: String): String = api.onMain {
        check(!app.settings.kidsMode) { "Kids mode: change it on the TV" }
        val i = com.glasslauncher.tv.ui.tvInputs(app).firstOrNull { it.id == id } ?: error("That input isn’t there any more")
        i.open()
        i.label + " is on the TV"
    }

    /** The TV's own picture or sound page, on the TV. */
    fun settings(which: String): String = api.onMain {
        check(!app.settings.kidsMode) { "Kids mode: change it on the TV" }
        com.glasslauncher.tv.ui.tvPage(app, if (which == "sound") android.provider.Settings.ACTION_SOUND_SETTINGS else android.provider.Settings.ACTION_DISPLAY_SETTINGS)
        "Use the touchpad to change it"
    }

    // MARK: - Doing

    /** What plays: [what] of it. [press]: a button of the remote, for what no player of Glassio's takes. */
    fun player(what: String, with: JSONObject, press: (String) -> Unit): JSONObject {
        val said = if (OnTv.front) null else PhoneLink.ask(app, what, with)
        if (said != null && !said.optBoolean("arrow")) return said.also { player(it) }
        when (what) {
            "side" -> press(if (with.optLong("ms") < 0) "left" else "right")
            "by" -> press(if (with.optLong("ms") < 0) "rew" else "ff")
            "toggle" -> if (NowPlaying.track.value != null) api.onMain { NowPlaying.playPause() } else press("playpause")
            "tracks", "episodes" -> return JSONObject()
        }
        return JSONObject()
    }

    /**
     * The words typed on the phone, on the TV: whole in a text box of Glassio's; for another app's, what changed since
     * [was], through the TV's own keyboard. [go]: and then its Search or Done.
     */
    fun type(was: String, text: String, go: Boolean, clear: Boolean, shell: (String) -> Unit): String {
        val t = text.take(500)
        if (OnTv.front) {
            val done = api.onMain { PhonePad.now()?.let { it.set(t); if (go) it.done(); true } ?: false }
            if (done) return ""
        } else if (PhoneLink.ask(app, "type", JSONObject().put("text", t).put("go", go))?.optBoolean("typed") == true) return ""
        val (out, more) = PhonePad.change(was, t)
        val rub = if (clear) maxOf(out, CLEAR) else out
        if (rub > 0) shell("input keyevent" + " 67".repeat(rub.coerceAtMost(200)))
        val plain = more.filter { it in ' '..'~' }
        for (line in typeCommands(plain)) shell(line)
        if (go) shell("input keyevent 66")
        return if (PhonePad.plain(more)) "" else "This app only takes plain letters from the phone"
    }

    companion object {
        private const val PEEK_MS = 1500L
        private const val CLEAR = 80

        /** The app in front, from what the shell said. Pure. */
        fun frontOf(said: String): String = Regex("""topResumedActivity=\S+ \S+ ([\w.]+)/""").find(said)?.groupValues?.get(1).orEmpty()

        fun keyboardOf(said: String): Boolean = "mInputShown=true" in said

        /** What the button under a title says. Pure. */
        fun act(going: HeroItem?, live: Boolean): String = if (live) "Watch" else if (going != null && going.progress > 0f && !going.upNext) "Resume" else "Play"

        /** The line under a title: where you are in it, or its year, kind and length. Pure. */
        fun facts(h: HeroItem, going: HeroItem?, live: Boolean): String =
            if (live) listOf(h.sub, h.country).filter { it.isNotBlank() }.joinToString(" · ")
            else if (going != null && going.sub.isNotBlank()) listOf(going.sub.replace(" · E", " E"), going.episodeTitle).filter { it.isNotBlank() }.joinToString(" · ")
            else listOf(h.year.take(4), h.genres.firstOrNull().orEmpty(), h.runtime).filter { it.isNotBlank() }.joinToString(" · ")

        /**
         * The shell's lines that type [t]: single quotes kept as they are, a space as the TV's own %s, and a real "%s" in
         * two goes (in one it would come out as a space). Pure.
         */
        fun typeCommands(t: String): List<String> {
            if (t.isEmpty()) return emptyList()
            return t.replace("%s", "%\u0000s").split('\u0000').map { "input text '" + it.replace("'", "'\\''").replace(" ", "%s") + "'" }
        }
    }
}
