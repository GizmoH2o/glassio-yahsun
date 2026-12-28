package com.glasslauncher.tv.live

import androidx.media3.common.C
import com.glasslauncher.tv.live.LiveMenu.Page
import com.glasslauncher.tv.live.LiveMenu.Row
import com.glasslauncher.tv.live.LiveMenu.Tile
import com.glasslauncher.tv.live.LiveView.Companion.WATCH
import com.glasslauncher.tv.live.LiveView.Companion.catchupFrom
import com.glasslauncher.tv.live.LiveView.Companion.replayable
import java.util.function.Supplier

/**
 * What's in Live TV's menus ([LiveMenu]): where to go (OK held while watching), the show on and the player's settings
 * (••• and the remote's Info), a show of the guide's (OK held on it, or OK on one
 * still to come), and a channel (OK held on it).
 */
internal class LiveMenus(view: LiveView) : LivePart(view) {
    private var menu: LiveMenu? = null
    /** Of what's playing (beside which its name and progress stay), and the channel it came up on. */
    private var playing = false
    private var on: Int? = null

    fun open(): Boolean = menu?.let { it.isShowing && !it.leaving() } ?: false

    /** The show on and its settings are up, at the right. */
    fun beside(): Boolean = playing && open()

    /** Where to go is up, at the left. */
    fun places(): Boolean = placesOpen && open()
    private var placesOpen = false

    /** On a size of the captions: the picture shows how they look. */
    fun captionSize(): Boolean = beside() && menu?.on(SIZE) == true

    fun close() {
        if (open()) menu?.dismiss()
    }

    /** Another channel came on by itself: the settings were the last one's. */
    fun channelChanged() {
        if (beside() && live.playing()?.id != on) close()
    }

    private fun show(side: Int, page: Supplier<Page>, start: String = "", of: Boolean = false, back: Runnable? = null) {
        if (LiveDialog.gone(context)) return
        close()
        val m = LiveMenu(context, side, page).startOn(start)
        m.setOnCancelListener { back?.run() }
        menu = m
        playing = of
        placesOpen = side == LiveMenu.LEFT
        on = live.playing()?.id
        m.show()
        invalidate()
    }

    private fun page(title: String, rows: List<Row>, aside: String = "") = Page(title, aside, null, emptyList(), rows)

    // MARK: - Where to go

    fun go() {
        view.overlay.hide()
        show(LiveMenu.LEFT, Supplier {
            val fresh = LiveRecordings.fresh(context)
            page(Ui.tr("TV ao vivo", "Live TV"), listOf(
                Row.go(Ui.tr("Guia de TV", "TV guide"), "guide") { guidePage.openGuide(view.playCat) },
                Row.go(Ui.tr("Canais", "Channels"), "list") { listPage.openList() },
                Row.go(Ui.tr("Buscar", "Search"), "search") { listPage.openSearch() },
                Row.go(Ui.tr("Gravações", "Recordings"), "recordings", if (fresh > 0) fresh.toString() + Ui.tr(" novas", " new") else "") { view.openRecordings() },
                Row.go(Ui.tr("Multivisão", "Multiview"), "multiview") { live.openMultiview() },
                Row.go(Ui.tr("Histórico", "History"), "history") { listPage.openHistory() },
                Row.rule(),
                Row.go(Ui.tr("Início", "Home"), "home") { view.openHome() },
                Row.go(Ui.tr("Perfil", "Profile"), "profiles", LiveProfiles.active(context).name ?: "") { view.openProfiles() },
                Row.go(Ui.tr("Ajustes", "Settings"), "settings") { view.openSettings() },
                Row.rule(),
                Row.go(Ui.tr("Sair da TV ao vivo", "Exit Live TV"), "exit") { live.finish() }), Ui.time(System.currentTimeMillis()))
        })
    }

    // MARK: - The show on, and the player

    /** ••• : the show on now, and what the player is set to; `start`: on that setting's line. */
    fun player(start: String = "") {
        if (live.playing() == null) return
        val vod = Found(view.playingShow())
        besideBar { show(LiveMenu.RIGHT, Supplier { playerPage(vod) }, start, true, it) }
    }

    /** One setting straight away (its button on the bar, the remote's): Back is the picture, or the bar it came from. */
    fun setting(tag: String) {
        if (live.playing() == null) return
        besideBar { show(LiveMenu.RIGHT, settingPage(tag), "", true, it) }
    }

    fun stream() {
        if (live.playing() == null) return
        besideBar { show(LiveMenu.RIGHT, streamPage(), "", true, it) }
    }

    /** The player's bar gives its place to the show's name while a menu is up, and is back when that closes. */
    private fun besideBar(open: (Runnable) -> Unit) {
        val alone = !view.overlay.armed()
        if (alone) view.overlay.show(true)
        open(Runnable { view.overlay.menuClosed(alone) })
    }

    private fun settingPage(tag: String): Supplier<Page> = when (tag) {
        CAPTIONS -> Supplier { captionsPage() }
        SOUND -> Supplier { soundPage() }
        PICTURE -> Supplier { picturePage() }
        SOURCE -> Supplier { sourcePage() }
        else -> Supplier { sleepPage() }
    }

    private fun playerPage(vod: Found): Page {
        val ch = live.playing() ?: return page(Ui.tr("TV ao vivo", "Live TV"), listOf(Row.note(Ui.tr("Nenhum canal", "No channel"))))
        val p = view.playingShow()
        val past = live.catchup() != null
        val overlay = view.overlay
        val tiles = ArrayList<Tile>()
        if (!past && overlay.can(LiveOverlay.START_OVER)) tiles.add(Tile(Ui.tr("Começar do início", "Start over"), "start_over") {
            overlay.hide()
            view.startOverPlaying()
        })
        if (live.growing() != null) tiles.add(Tile(Ui.tr("Parar", "Stop"), "stop", true, true) { view.toggleRecording() })
        else if (p != null && view.recordable() != null) tiles.add(recordTile(ch, p))
        vod.now(p)?.let { v ->
            tiles.add(Tile(Ui.tr("Sob demanda", "On demand"), "demand") {
                overlay.hide()
                VodOpen.play(context, v)
            })
        }
        if (p != null && !past) followTile(p)?.let { tiles.add(it) }
        val fav = Xtream.isFavorite(lineup, ch.id)
        tiles.add(Tile(Ui.tr("Favorito", "Favorite"), "heart", fav, true) {
            view.toggleFavorite(ch)
            overlay.refresh()
        })
        val rows = ArrayList<Row>()
        for (b in LiveOptions.playerOrder(context)) {       // what the bar hasn't of its own, and no line here does
            if (b != LiveOverlay.LAST && b != LiveOverlay.MATCH && b != LiveOverlay.MOMENTS || overlay.onBar(b) || !overlay.can(b)) continue
            rows.add(Row.go(LiveOverlay.barName(b), overlay.icon(b)) { overlay.press(b) })
        }
        if (!past) later(ch).firstOrNull()?.let { n ->
            rows.add(Row.open(Ui.tr("Depois: ", "Next: ") + nameOf(ch, n), "schedule", Ui.time(n.start), "next", Supplier { laterPage(ch) }))
        }
        if (rows.isNotEmpty()) rows.add(Row.rule())
        val sleep = sleepTimer.sleepAt()
        rows.add(Row.open(Ui.tr("Legendas", "Captions"), "captions", captionsNow(), CAPTIONS, settingPage(CAPTIONS)))
        rows.add(Row.open(Ui.tr("Som", "Sound"), "volume", soundNow(), SOUND, settingPage(SOUND)))
        rows.add(Row.open(Ui.tr("Imagem", "Picture"), "tv", LiveOverlay.pictureName(live.aspectMode()), PICTURE, settingPage(PICTURE)))
        if (overlay.can(LiveOverlay.SOURCE)) rows.add(Row.open(Ui.tr("Fonte", "Source"), "swap",
            if (live.autoSource()) Ui.tr("Automático", "Automatic") else live.source()?.let { LiveMerge.label(it) } ?: "", SOURCE, settingPage(SOURCE)))
        rows.add(Row.open(Ui.tr("Timer para dormir", "Sleep timer"), "bedtime", if (sleep > 0) Ui.time(sleep) else Ui.tr("Desligado", "Off"), SLEEP, settingPage(SLEEP)))
        rows.add(Row.open(Ui.tr("Canal e sinal", "Channel and stream"), "…", "", STREAM, Supplier { channelAndStreamPage(ch) }))
        return Page("", "", showOf(ch, p, if (p == null) null else Runnable {
            overlay.hide()
            showMenus.aboutPlaying()
        }), tiles, rows)
    }

    /** The show at a menu's top: on now, how far it is and what's left; later or past, when. */
    private fun showOf(ch: Xtream.Channel, p: Xtream.Program?, press: Runnable?): LiveMenu.Show {
        if (p == null) return LiveMenu.Show(view.nameOf(ch), if (ch.num > 0) ch.num.toString() else "", "", -1f, "", ch, press)
        val now = System.currentTimeMillis()
        val on = p.start <= now && p.end > now
        val at = now - (if (on && live.playing()?.id == ch.id && live.shifted()) live.behind() else 0L)
        val ep = LiveEpisode.of(context, p, true, null)
        val line = if (ep == null) "" else LiveMenus.words(ep.label(), ep.title)
        val days = LiveCatchup.daysAgo(p.start, now)
        val day = if (days == 0) "" else (if (p.start > now) LiveCatchup.comingDay(p.start, now) else LiveCatchup.dayName(p.start, now)) + "  ·  "
        val foot = if (on) LiveView.minutesLeft(Math.max(1L, Math.round((p.end - at) / 60_000.0)).toInt()) else day + Ui.time(p.start) + " – " + Ui.time(p.end)
        var picture = ""
        if (LiveOptions.infoPicture(context)) {
            picture = p.icon ?: ""
            if (picture.isEmpty()) picture = LiveTmdb.of(context, p, null)?.backdrop ?: ""
            if (picture.isEmpty()) picture = LiveArt.of(context, p, null)
        }
        return LiveMenu.Show(p.title.ifEmpty { view.nameOf(ch) }, line, foot, if (on) LivePeekCard.part(p.start, p.end, at) else -1f, picture, ch, press)
    }

    /** What's on demand of a show: looked up once as its menu opens (a blink), then only when the answer has come. */
    private inner class Found(private val first: Xtream.Program?) {
        private val start = VodOpen.of(context, first)
        fun now(p: Xtream.Program?): VodPlay? = if (p != null && p === first && start != null) start else VodOpen.ready(context, p)
    }

    /** A later show's name; its episode when it's the show that's on (a day of one series). */
    private fun nameOf(ch: Xtream.Channel, p: Xtream.Program): String {
        val ep = if (p.title == view.playingShow()?.title) LiveEpisode.of(context, p, true, null) else null
        return (if (ep == null) "" else words(ep.label(), ep.title)).ifEmpty { p.title }.ifEmpty { view.nameOf(ch) }
    }

    /** The next shows on `ch`. */
    private fun later(ch: Xtream.Channel): List<Xtream.Program> {
        val now = System.currentTimeMillis()
        return guideShows.programsOf(ch)?.filter { it.start > now }?.take(LATER) ?: emptyList()
    }

    private fun laterPage(ch: Xtream.Channel): Page = page(Ui.tr("Mais tarde", "Later on"), later(ch).map { p ->
        val mark = if (LiveSchedule.has(context, LiveSchedule.RECORD, ch.id, p.start)) "record" else if (LiveSchedule.has(context, LiveSchedule.REMIND, ch.id, p.start)) "bell" else ""
        val vod by lazy { Found(p) }
        Row.open(nameOf(ch, p), mark, Ui.time(p.start), p.start.toString(), Supplier { showPage(ch, p, vod, null) })
    }.ifEmpty { listOf(Row.note(Ui.tr("Sem guia para este canal", "No guide for this channel"))) }, view.nameOf(ch))

    // MARK: - Settings

    private fun choices(names: List<String>, now: Int, tag: String, about: List<String>? = null, pick: (Int) -> Unit): List<Row> =
        names.mapIndexed { i, n -> Row.choice(n, i == now, about?.get(i) ?: "", tag) { pick(i) } }

    private fun wait(): String? = if (live.tracksKnown()) null else Ui.tr("Aparece quando o canal tocar", "Shown once the channel plays")

    /** The channel keeps its own sound and captions: one line, OK turns it on or off. */
    private fun keep(): List<Row> {
        val on = LiveOptions.keepChannelTracks(context)
        return listOf(Row.rule(), Row.act(Ui.tr("Lembrar neste canal", "Remember for this channel"), "", if (on) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off"), KEEP) {
            LiveOptions.setKeepChannelTracks(context, !on)
        })
    }

    /** The channel's tracks: "English · 5.1", the sound at the right. */
    private fun tracks(type: Int, tag: String): List<Row> {
        val now = live.selectedTrack(type)
        return live.trackNames(type).mapIndexed { i, n -> Row.choice(n.substringBefore(" · "), i == now, n.substringAfter(" · ", ""), tag) { live.selectTrack(type, i) } }
    }

    private fun captionsNow(): String {
        val now = live.selectedTrack(C.TRACK_TYPE_TEXT)
        return live.trackNames(C.TRACK_TYPE_TEXT).getOrNull(now) ?: Ui.tr("Desligado", "Off")
    }

    private fun captionsPage(): Page {
        val rows = ArrayList<Row>()
        val words = tracks(C.TRACK_TYPE_TEXT, CAPTIONS)
        if (words.isEmpty()) rows.add(Row.note(wait() ?: Ui.tr("Sem legendas neste canal", "No subtitles on this channel")))
        else {
            rows.add(Row.choice(Ui.tr("Desligadas", "Off"), words.none { it.chosen }, "", CAPTIONS) { live.selectTrack(C.TRACK_TYPE_TEXT, -1) })
            rows.addAll(words)
            if (live.captionsSilent()) rows.add(Row.note(LiveOverlay.noCaptionsYet()))
        }
        rows.add(Row.head(Ui.tr("Tamanho", "Size")))
        rows.addAll(choices(LiveOverlay.SIZES.toList(), LiveOptions.ccSize(context), SIZE) {
            LiveOptions.setCaptions(context, it, LiveOptions.ccColor(context), LiveOptions.ccStyle(context))
            subtitles.captionsChanged()
        })
        rows.addAll(keep())
        return page(Ui.tr("Legendas", "Captions"), rows)
    }

    private fun night(): Boolean = NightMode.now(context) || LiveOptions.nightSound(context)

    private fun soundNow(): String {
        val names = live.trackNames(C.TRACK_TYPE_AUDIO)
        return names.getOrNull(live.selectedTrack(C.TRACK_TYPE_AUDIO))?.substringBefore(" · ") ?: if (night()) Ui.tr("Modo noturno", "Night mode") else Ui.tr("Normal", "Normal")
    }

    private fun soundPage(): Page {
        val rows = ArrayList<Row>()
        rows.add(Row.head(Ui.tr("Idioma do áudio", "Audio language")))
        rows.addAll(tracks(C.TRACK_TYPE_AUDIO, SOUND).ifEmpty { listOf(Row.note(wait() ?: Ui.tr("Nada para escolher neste canal", "Nothing to choose on this channel"))) })
        rows.add(Row.head(Ui.tr("Modo noturno", "Night mode")))
        // Its hours (Settings) keep it on: that's said, and isn't for changing then.
        if (NightMode.now(context)) rows.add(Row.note(Ui.tr("Ligado agora, pelo horário dele", "On now, by its hours")))
        else rows.addAll(choices(listOf(Ui.tr("Desligado", "Off"), Ui.tr("Ligado", "On")), if (night()) 1 else 0, NIGHT,
            listOf("", Ui.tr("Cenas altas mais suaves", "Softer loud scenes"))) { live.setNightSound(it == 1) })
        rows.addAll(keep())
        return page(Ui.tr("Som", "Sound"), rows)
    }

    private fun picturePage(): Page {
        val modes = intArrayOf(Live.FIT, Live.ZOOM, Live.STRETCH)
        return page(Ui.tr("Imagem", "Picture"), choices(modes.map { LiveOverlay.pictureName(it) }, modes.indexOf(live.aspectMode()), PICTURE,
            listOf(Ui.tr("A imagem inteira", "The whole picture"), Ui.tr("Sem barras, corta as bordas", "No bars, edges cut"), Ui.tr("Sem barras, distorce", "No bars, out of shape"))) { live.setAspect(modes[it]) })
    }

    private fun sourcePage(): Page {
        val list = live.sources() ?: emptyList()
        val now = live.source()
        val auto = live.autoSource() || list.none { it.id == now?.id }
        val rows = ArrayList<Row>()
        if (list.isEmpty()) rows.add(Row.note(Ui.tr("Só uma neste canal", "Only one on this channel")))
        else {
            rows.add(Row.choice(Ui.tr("Automático", "Automatic"), auto, Ui.tr("A melhor para a sua internet", "The best for your internet"), SOURCE) { live.chooseSource(-1) })
            for (s in list) rows.add(Row.choice(LiveMerge.label(s), !auto && s.id == now?.id, live.sourceLabel(s), SOURCE) { live.chooseSource(s.id) })
        }
        return page(Ui.tr("Fonte", "Source"), rows)
    }

    private fun sleepPage(): Page = page(Ui.tr("Timer para dormir", "Sleep timer"), sleepTimer.choices(SLEEP))

    private val bufferNames get() = LiveOptions.BUFFERS.map { LiveRows.bufferName(it) }
    private val buffers = LiveOptions.BUFFERS.toList()

    private fun bufferPage(): Page = page(Ui.tr("Buffer", "Buffer"), choices(bufferNames, buffers.indexOf(LiveOptions.buffer(context)), BUFFER,
        listOf(Ui.tr("O mais rápido ao trocar de canal; pode parar mais", "Fastest zapping; may stop more often"), Ui.tr("Bom para quase todos", "Right for most"), Ui.tr("Para internet lenta", "For slow internet"), Ui.tr("O mais estável", "The steadiest"))) {
        if (buffers[it] != LiveOptions.buffer(context)) {        // the stream starts again with it
            LiveOptions.setBuffer(context, buffers[it])
            live.playbackChanged()
        }
    })

    private fun streamPage(): Supplier<Page> = Supplier {
        page(Ui.tr("Sobre o sinal", "Stream info"), live.streamInfo().jsplit("\n").filter { it.isNotEmpty() }.map { Row.note(it) })
    }

    private fun channelAndStreamPage(ch: Xtream.Channel): Page {
        val rows = ArrayList<Row>()
        rows.add(Row.open(Ui.tr("Buffer", "Buffer"), "timer", bufferNames.getOrElse(buffers.indexOf(LiveOptions.buffer(context))) { "" }, BUFFER, Supplier { bufferPage() }))
        rows.add(Row.open(Ui.tr("Sobre o sinal", "Stream info"), "info", "", "", streamPage()))
        rows.add(channelSettings(ch))
        rows.add(Row.rule())
        rows.add(Row.go(Ui.tr("Ver no início", "Watch on Home"), "tv") {
            view.overlay.hide()
            live.watchOnHome()
        })
        rows.add(Row.go(Ui.tr("Todos os ajustes", "All settings"), "settings") {
            view.overlay.hide()
            view.openSettings()
        })
        return page(Ui.tr("Canal e sinal", "Channel and stream"), rows)
    }

    // MARK: - A show of the guide's

    /**
     * The show `p` on `ch` (null: the channel alone); `watch`: how its channel is watched from here, null when it's what's
     * on; `back`: where Back goes, when it's not just away.
     */
    fun show(ch: Xtream.Channel, p: Xtream.Program?, watch: Runnable?, back: Runnable? = null) {
        if (p == null) {
            channel(ch, watch)
            return
        }
        val vod = Found(p)
        show(if (view.mode == WATCH && back == null) LiveMenu.RIGHT else LiveMenu.RIGHT_PAGE, Supplier { showPage(ch, p, vod, watch) }, back = back)
    }

    private fun showPage(ch: Xtream.Channel, p: Xtream.Program, vod: Found, watch: Runnable?): Page {
        val rows = ArrayList<Row>()
        val now = System.currentTimeMillis()
        val later = p.start > now
        val over = p.end <= now
        val tiles = ArrayList<Tile>()
        if (later) {
            val set = LiveSchedule.has(context, LiveSchedule.REMIND, ch.id, p.start)
            tiles.add(Tile(Ui.tr("Lembrar", "Remind me"), if (set) "check" else "bell", stays = true) { showMenus.toggleRemind(ch, p) })
        } else if (!over && ch.archive > 0 && p.start >= catchupFrom(ch, now)) {
            tiles.add(Tile(Ui.tr("Começar do início", "Start over"), "start_over") { showMenus.startOver(ch) })
        }
        if (!over) {
            tiles.add(recordTile(ch, p))
            tiles.add(Tile(if (Ui.de) "Serie" else Ui.tr("Episódios", "Episodes"), "series", opens = Supplier { seriesPage(ch, p) }))
            followTile(p)?.let { tiles.add(it) }
        }
        vod.now(p)?.let { v -> rows.add(Row.go(Ui.tr("Assistir sob demanda", "Watch on demand"), "demand") { VodOpen.play(context, v) }) }
        if (watch != null) {
            if (!over) rows.add(Row.go(Ui.tr("Assistir este canal agora", "Watch this channel now"), "play", press = watch))
            else if (replayable(ch, p, now)) rows.add(Row.go(Ui.tr("Assistir de novo", "Watch again"), "play", press = watch))
        }
        rows.add(Row.rule())
        rows.add(Row.name(view.nameWithCountry(ch) ?: "", if (ch.num > 0) ch.num.toString() else ""))
        rows.add(favoriteRow(ch))
        rows.add(channelSettings(ch))
        hideRow(ch, Ui.tr("Ocultar este canal", "Hide this channel"))?.let { rows.add(it) }
        return Page("", "", showOf(ch, p, Runnable { showMenus.about(ch, p, watch) }), tiles, rows)
    }

    /** The channel out of every list (the settings bring it back); not from a Kids profile: it goes for everyone. */
    private fun hideRow(ch: Xtream.Channel, label: String): Row? = if (LiveProfiles.kids(context) || lineup?.away?.contains(ch.id) == true) null else Row.go(label, "hide") {
        view.hideChannel(lineup?.find(ch.id) ?: ch)
        notices.flash(Ui.tr("Oculto. Volta em Ajustes › Canais ocultos", "Hidden. It's back in Settings › Hidden channels"))
    }

    private fun favoriteRow(ch: Xtream.Channel): Row {
        val fav = Xtream.isFavorite(lineup, ch.id)
        return Row.act(if (fav) Ui.tr("Tirar dos favoritos", "Remove from favorites") else Ui.tr("Pôr nos favoritos", "Add to favorites"), if (fav) "heart_off" else "heart", tag = "favorite") {
            view.toggleFavorite(ch)
        }
    }

    private fun recordTile(ch: Xtream.Channel, p: Xtream.Program): Tile {
        val on = showMenus.recordSet(ch, p) || LiveSeries.find(context, LiveSchedule.RECORD, ch.id, showMenus.seriesName(ch, p)) != null
        return Tile(Ui.tr("Gravar", "Record"), if (on) "check" else "record", true, opens = Supplier { recordPage(ch, p) })
    }

    private fun followTile(p: Xtream.Program): Tile? {
        val terms = LiveFollow.choices(p.title)
        if (terms.isEmpty()) return null
        return Tile(Ui.tr("Seguir", "Follow"), if (terms.any { LiveFollow.follows(context, it) }) "check" else "add", opens = Supplier { followPage(p) })
    }

    /** Record asks: this one, or the series. */
    private fun recordPage(ch: Xtream.Channel, p: Xtream.Program): Page {
        val rows = ArrayList<Row>()
        rows.add(Row.choice(Ui.tr("Só este", "This one"), showMenus.recordSet(ch, p), Ui.time(p.start) + " – " + Ui.time(p.end), RECORD) { showMenus.toggleRecord(ch, p) })
        rows.addAll(series(LiveSchedule.RECORD, ch, p, false))
        return page(Ui.tr("Gravar", "Record"), rows, p.title)
    }

    private fun seriesPage(ch: Xtream.Channel, p: Xtream.Program): Page = page(Ui.tr("Episódios", "Episodes"),
        listOf(Row.head(Ui.tr("Lembrar", "Remind me"))) + series(LiveSchedule.REMIND, ch, p, true) +
            Row.head(Ui.tr("Gravar", "Record")) + series(LiveSchedule.RECORD, ch, p, true), showMenus.seriesName(ch, p))

    /** Every airing on this channel, or only the new episodes; `none`: with Off, else OK on what's set turns it off. */
    private fun series(kind: String, ch: Xtream.Channel, p: Xtream.Program, none: Boolean): List<Row> {
        val rule = LiveSeries.find(context, kind, ch.id, showMenus.seriesName(ch, p))
        val rows = ArrayList<Row>()
        if (none) rows.add(Row.choice(Ui.tr("Desligado", "Off"), rule == null, "", kind) { if (rule != null) showMenus.setSeries(kind, ch, p, null) })
        rows.add(Row.choice(Ui.tr("Todos os episódios", "Every episode"), rule != null && !rule.newOnly, "", kind) {
            showMenus.setSeries(kind, ch, p, if (rule != null && !rule.newOnly && !none) null else false)
        })
        rows.add(Row.choice(Ui.tr("Só os episódios novos", "New episodes only"), rule != null && rule.newOnly, "", kind) {
            showMenus.setSeries(kind, ch, p, if (rule != null && rule.newOnly && !none) null else true)
        })
        return rows
    }

    /** What to follow from a show: a match's teams and competition, or the show; a tick at those followed. */
    private fun followPage(p: Xtream.Program): Page = page(Ui.tr("Seguir", "Follow"),
        LiveFollow.choices(p.title).map { t -> Row.choice(t, LiveFollow.follows(context, t), "", "follow") { showMenus.toggleFollow(t) } } +
            Row.note(Ui.tr("Um alerta cada vez que passa, em qualquer canal (Alertas de jogos, nos Ajustes).", "An alert each time it's on, on any channel (Match alerts, in Settings).")))

    /** The same pages on their own, from a show's page. */
    fun follow(p: Xtream.Program, back: Runnable?) {
        if (LiveFollow.choices(p.title).isNotEmpty()) show(LiveMenu.RIGHT_PAGE, Supplier { followPage(p) }, back = back)
    }

    fun series(ch: Xtream.Channel, p: Xtream.Program, back: Runnable?) = show(LiveMenu.RIGHT_PAGE, Supplier { seriesPage(ch, p) }, back = back)

    // MARK: - A channel

    /** The channel `of` (OK held on it in the channel list or the guide); `watch`: how it's watched from there. */
    fun channel(of: Xtream.Channel, watch: Runnable?, inHistory: Boolean = false) {
        if (of.smart) show(LiveMenu.RIGHT_PAGE, Supplier { smartPage(of, watch) })
        else show(LiveMenu.RIGHT_PAGE, Supplier { channelPage(lineup?.find(of.id) ?: of, watch, inHistory) })
    }

    /**
     * A category (OK held on it, in the channel list or beside the guide): to the top or not, hidden, behind the PIN, a
     * joined one in its pieces. `move` picks a pinned one up; `leaving` runs before it's hidden.
     */
    fun category(cg: Xtream.Category, move: Runnable, leaving: Runnable) = show(LiveMenu.RIGHT_PAGE, Supplier { categoryPage(cg, move, leaving) })

    private fun categoryPage(cg: Xtream.Category, move: Runnable, leaving: Runnable): Page {
        val rows = ArrayList<Row>()
        val id = cg.id ?: ""
        val ids = if (cg is LiveJoin.Joined) cg.members.map { it.id ?: "" } else listOf(id)
        val pins = view.pins()
        if (pins.contains(id)) {
            if (pinned() > 1) rows.add(Row.go(Ui.tr("Mover", "Move"), "move", press = move))
            rows.add(Row.go(Ui.tr("Desafixar", "Unpin"), "pin") {
                view.setPins(pins.filter { it != id })
                view.hiddenChanged()
            })
        } else rows.add(Row.go(Ui.tr("Fixar no topo", "Pin to the top"), "pin") {
            view.setPins(pins + id)
            view.hiddenChanged()
            notices.flash(Ui.tr("Fixada no topo", "Pinned to the top"))
        })
        rows.add(Row.go(Ui.tr("Ocultar", "Hide"), "hide") {
            leaving.run()
            for (i in ids) LiveOptions.setHidden(context, i, true)
            view.hiddenChanged()
            view.settings.syncHidden()
            notices.flash(Ui.tr("Oculta. Volta em Ajustes › Categorias ocultas", "Hidden. It's back in Settings › Hidden categories"))
        })
        val locked = LiveOptions.locked(context).containsAll(ids)
        rows.add(Row.act(Ui.tr("Pedir o PIN", "Ask for the PIN"), "lock", if (locked) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off"), "lock") {
            val change = Runnable { for (i in ids) LiveOptions.setLocked(context, i, !locked) }
            if (!LiveOptions.hasPin(context)) view.askNewPin(change)
            else if (locked && !live.isUnlocked()) view.askPin(change, null)
            else change.run()
        })
        if (cg is LiveJoin.Joined) rows.add(Row.go(Ui.tr("Mostrar em listas separadas", "Show as separate lists"), "list") {
            LiveOptions.setApart(context, cg.key, true)
            view.hiddenChanged()
        }) else view.apartKey(cg)?.let { key ->
            rows.add(Row.go(Ui.tr("Juntar de novo", "Join them again"), "list") {
                LiveOptions.setApart(context, key, false)
                view.hiddenChanged()
            })
        }
        val n = cg.channels.size
        val tag = view.shortTag(cg)
        return page(view.shortCategory(cg) + (if (tag.isEmpty()) "" else " $tag"), rows, n.toString() + (if (n == 1) Ui.tr(" canal", " channel") else Ui.tr(" canais", " channels")))
    }

    /** How many lines are pinned, as they're shown now. */
    private fun pinned(): Int = view.foldCategories(false, view.pins()).rows.count { it.pinned }

    /** A folded group (OK held on it, there too): to the top or not, elsewhere among the others, and how they're all sorted. `line`: its row. */
    fun group(line: LiveFold.Row, move: Runnable) = show(LiveMenu.RIGHT_PAGE, Supplier { groupPage(line, move) })

    private fun groupPage(line: LiveFold.Row, move: Runnable): Page {
        val g = line.group!!
        val rows = ArrayList<Row>()
        val id = LiveFold.pinOf(g)
        val pins = view.pins()
        if (pins.contains(id)) {
            if (line.pinned && pinned() > 1) rows.add(Row.go(Ui.tr("Mover", "Move"), "move", press = move))
            rows.add(Row.go(Ui.tr("Desafixar", "Unpin"), "pin") {
                view.setPins(pins.filter { it != id })
                view.hiddenChanged()
            })
        } else {
            rows.add(Row.go(Ui.tr("Fixar no topo", "Pin to the top"), "pin") {
                view.setPins(pins + id)
                view.hiddenChanged()
                notices.flash(Ui.tr("Fixada no topo", "Pinned to the top"))
            })
            if (line.id.isNotEmpty()) rows.add(Row.go(Ui.tr("Mover", "Move"), "move", press = move))
        }
        rows.add(Row.open(Ui.tr("Ordenar grupos", "Sort groups"), "list", LiveRows.groupSortName(LiveOptions.groupSort(context)), "sort", Supplier {
            page(Ui.tr("Ordenar grupos", "Sort groups"), choices(List(4) { LiveRows.groupSortName(it) }, LiveOptions.groupSort(context), "sort") {
                LiveOptions.setGroupSort(context, it)
                view.hiddenChanged()
            })
        }))
        val tag = view.groupTag(g)
        return page(view.groupName(g.key) + (if (tag.isEmpty()) "" else " $tag"), rows,
            g.size.toString() + if (g.key == LiveFold.COUNTRIES) Ui.tr(" países", " countries") else Ui.tr(" categorias", " categories"))
    }

    private fun card(ch: Xtream.Channel, line: String, watch: Runnable?) =
        LiveMenu.Show(view.nameWithCountry(ch) ?: "", line, if (watch == null) "" else Ui.tr("Assistir agora", "Watch now"), -1f, "", ch, watch)

    private fun channelPage(ch: Xtream.Channel, watch: Runnable?, inHistory: Boolean): Page {
        val tiles = listOf(
            Tile(Ui.tr("Favorito", "Favorite"), "heart", Xtream.isFavorite(lineup, ch.id), true) {
                view.toggleFavorite(ch)
                listPage.listChanged()
            },
            Tile(Ui.tr("Grupos", "Groups"), "folder", opens = Supplier { groupsPage(ch) }),
            Tile(Ui.tr("Renomear", "Rename"), "edit") { showMenus.rename(ch) },
            Tile(Ui.tr("Número", "Number"), "number") { showMenus.renumber(ch) })
        val rows = ArrayList<Row>()
        val p = view.onNow(ch, System.currentTimeMillis())
        if (p != null && p.title.isNotEmpty()) {
            val vod by lazy { Found(p) }
            rows.add(Row.open(p.title, "info", if (LiveFollow.choices(p.title).isEmpty()) Ui.tr("Gravar", "Record") else Ui.tr("Gravar, seguir", "Record, follow"), "show", Supplier { showPage(ch, p, vod, null) }))
        }
        later(ch).firstOrNull()?.let { n ->
            rows.add(Row.open(Ui.tr("Depois: ", "Next: ") + n.title, "schedule", Ui.time(n.start), "next", Supplier { laterPage(ch) }))
        }
        if (rows.isNotEmpty()) rows.add(Row.rule())
        rows.addAll(channelRows(ch))
        if (!LiveProfiles.kids(context) && LiveProfiles.anyKids(context)) rows.add(kidsRow(ch))
        hideRow(ch, Ui.tr("Ocultar", "Hide"))?.let { rows.add(it) }
        if (LiveChannelEdits.edited(context, ch.id)) rows.add(Row.act(Ui.tr("Nome e número do provedor", "Provider's name and number"), "history") {
            LiveChannelEdits.clear(context, ch.id)
            notices.flash(Ui.tr("Como o provedor o chama", "As your provider calls it"))
            live.relist()
        })
        if (inHistory) rows.add(Row.go(Ui.tr("Tirar do Histórico", "Remove from History"), "delete") {
            view.history.channels.removeAll { it.id == ch.id }       // at once; the file after
            val app = context.applicationContext
            LiveSave.run { Xtream.removeRecent(app, ch.id) }
            notices.flash(Ui.tr("Tirado do Histórico", "Removed from History"))
            listPage.listChanged()
        })
        return Page("", "", card(ch, if (ch.num > 0) ch.num.toString() else "", watch), tiles, rows)
    }

    /** Family Mode: the parents' say on whether Kids profiles have the channel. */
    private fun kidsRow(ch: Xtream.Channel): Row {
        val hidden = LiveFamily.hidden(context).contains(ch.id)
        val allowed = LiveFamily.allowed(context).contains(ch.id)
        val byWords = lineup != null && LiveProfiles.kidsByWords(lineup!!, ch)
        val sees = allowed || byWords && !hidden
        return Row.act(Ui.tr("Perfis Kids", "Kids profiles"), "kids", if (sees) Ui.tr("Aparece", "Shown") else Ui.tr("Escondido", "Hidden"), "kids") {
            val change = Runnable {
                if (hidden) LiveFamily.setHidden(context, ch.id, false)
                else if (allowed) LiveFamily.setAllowed(context, ch.id, false)
                else if (byWords) LiveFamily.setHidden(context, ch.id, true)
                else LiveFamily.setAllowed(context, ch.id, true)
            }
            if (LiveOptions.hasPin(context) && !live.isUnlocked()) view.askPin(Runnable { live.unlock(); change.run() }, null)
            else change.run()
        }
    }

    /** Your own groups: the channel in or out of each, or in a new one. */
    private fun groupsPage(ch: Xtream.Channel): Page {
        val rows = LiveGroups.names(context).map { name ->
            Row.choice(name, LiveGroups.has(context, name, ch.id), "", "group:$name") {
                val now = LiveGroups.toggle(context, name, ch.id)
                notices.flash((if (now) Ui.tr("Agora em ", "Now in ") else Ui.tr("Fora de ", "Out of ")) + name)
                live.relist()
            }
        } + Row.go(Ui.tr("Novo grupo…", "New group…"), "add") { showMenus.newGroup(ch) }
        return page(Ui.tr("Grupos", "Groups"), rows, view.nameOf(ch))
    }

    /** A Smart channel: it can go (a ready-made one can be turned on again in the settings). */
    private fun smartPage(smart: Xtream.Channel, watch: Runnable?): Page = Page("", "", card(smart, "", watch), emptyList(),
        listOf(Row.go(Ui.tr("Remover este canal", "Remove this channel"), "delete") { showMenus.removeSmart(smart) }))

    // MARK: - A channel's own settings

    private fun channelSettings(ch: Xtream.Channel): Row =
        Row.open(Ui.tr("Ajustes do canal", "Channel settings"), "tune", Ui.tr("Logo, guia", "Logo, guide"), "channel", Supplier { page(Ui.tr("Ajustes do canal", "Channel settings"), channelRows(ch), view.nameOf(ch)) })

    private fun channelRows(ch: Xtream.Channel): List<Row> {
        val rows = ArrayList<Row>()
        rows.add(Row.open(Ui.tr("Logo", "Logo"), "tv", logoNames().getOrElse(logoSources.indexOf(LiveLogoChoice.pick(context, ch.id))) { "" }, LOGO, Supplier { logoPage(ch) }))
        rows.add(Row.go(Ui.tr("Guia", "Guide"), "guide", if (LiveChannelEdits.guide(context, ch.id).isEmpty()) Ui.tr("Automático", "Automatic") else Ui.tr("Escolhido por você", "Chosen by you")) {
            view.overlay.hide()
            showMenus.guideMenu(ch)
        })
        if (ch.id > 0) rows.add(Row.go(Ui.tr("Abrir em outro player", "Open in another player"), "exit") {      // for a channel Glassio's player can't play
            view.overlay.hide()
            live.openElsewhere(ch)
        })
        if (ch.group != null && LiveOptions.merge(context)) {      // a merged channel shown as its sources, or one of those merged again
            val merged = ch.sources != null
            rows.add(Row.go(if (merged) Ui.tr("Mostrar as fontes separadas", "Show sources separately") else Ui.tr("Juntar com os canais parecidos", "Merge with similar channels"), "swap") {
                LiveOptions.setSeparate(context, ch.group, ch.name, merged)
                notices.flash(if (merged) Ui.tr("Fontes separadas: ", "Sources shown separately: ") + ch.name else Ui.tr("Juntado de novo", "Merged again"))
                live.relist()
            })
        }
        return rows
    }

    private val logoSources = listOf(-1, LiveOptions.LOGOS_PROVIDER, LiveOptions.LOGOS_GUIDE, LiveOptions.LOGOS_PUBLIC)
    private fun logoNames() = listOf(Ui.tr("Como nos ajustes", "As in Settings"), Ui.tr("Do provedor", "Provider's"),
        Ui.tr("Do guia (EPG)", "TV guide's (EPG)"), Ui.tr("Da base pública", "Public database's"))

    /** Which logo `ch` shows: as the setting says, or its provider's, the guide's or the public database's. */
    private fun logoPage(ch: Xtream.Channel): Page = page(Ui.tr("Logo", "Logo"),
        choices(logoNames(), Math.max(0, logoSources.indexOf(LiveLogoChoice.pick(context, ch.id))), LOGO) {
            LiveLogoChoice.setPick(context, ch.id, logoSources[it])
            live.logoSourceChanged()
            notices.flash(if (logoSources[it] == LiveOptions.LOGOS_PUBLIC) Ui.tr("Buscando o logo da base pública…", "Fetching the public database's logo…") else Ui.tr("Logo trocado", "Logo changed"))
        } + Row.note(Ui.tr("Sem logo na escolhida, as outras completam.", "Where the one picked has none, the others fill in.")), view.nameOf(ch))

    companion object {
        const val CAPTIONS = "captions"
        const val SIZE = "size"
        const val SOUND = "sound"
        const val PICTURE = "picture"
        const val SOURCE = "source"
        const val SLEEP = "sleep"
        private const val NIGHT = "night"
        private const val KEEP = "keep"
        private const val BUFFER = "buffer"
        private const val STREAM = "stream"
        private const val RECORD = "record"
        private const val LOGO = "logo"
        private const val LATER = 10

        /** "S1 E6 · Halden": the parts there are, "" for none. Pure. */
        @JvmStatic
        fun words(vararg parts: String?): String = parts.filter { !it.isNullOrEmpty() }.joinToString("  ·  ")
    }
}
