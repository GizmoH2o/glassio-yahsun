package com.glasslauncher.tv.live

import android.text.InputType
import android.widget.EditText
import com.glasslauncher.tv.live.LiveView.Companion.GUIDE
import com.glasslauncher.tv.live.LiveView.Companion.LIST
import com.glasslauncher.tv.live.LiveView.Companion.WATCH
import com.glasslauncher.tv.live.LiveView.Companion.catchupFrom
import com.glasslauncher.tv.live.LiveView.Companion.guideSearch
import com.glasslauncher.tv.live.LiveView.Companion.item
import com.glasslauncher.tv.live.LiveView.Companion.programAt
import com.glasslauncher.tv.live.LiveView.Companion.replayable
import com.glasslauncher.tv.live.LiveView.Companion.searchName
import java.util.ArrayList
import java.util.Locale

/** The menus of a channel and of a show: remind, record, follow, groups, which guide a channel takes, a show's page. */
internal class LiveShowMenus(view: LiveView) : LivePart(view) {
    companion object {
        /** "BBC One · bbc1.uk", and where from when there's more than one source. */
        private fun guideLabel(g: Array<String>): String {
            return g[1] + " · " + g[0] + (if (LiveGuideSources.isProvider(g[2])) "" else " · " + g[2])
        }
    }

    /** The show's page a menu is opening from: Back on that menu shows it again. Null from anywhere else. */
    private var from: Runnable? = null

    /** `act` with its menu going back to `page`. */
    private fun under(page: Runnable?, act: Runnable) {
        from = page
        act.run()
        from = null
    }

    private fun onBack(page: Runnable?): android.content.DialogInterface.OnCancelListener? =
        if (page == null) null else android.content.DialogInterface.OnCancelListener { page.run() }

    /** OK in a Smart channel's row: on now, its channel, full screen; later, a reminder or a recording on its channel. */
    fun smartOk(smart: Xtream.Channel, p: Xtream.Program?) {
        val now = System.currentTimeMillis()
        if (p == null || p.via == null || p.start <= now) {
            val on = (p != null && p.via != null) || LiveSmart.onNow(view.guideShows.programs(smart), now) != null
            if (p != null && p.via != null) view.tune(p.via!!)
            else view.tuneSmart(smart)
            if (on) view.guidePage.closeGuide()
            return
        }
        val real = p.via!!
        laterMenu(real, p, Runnable {
            view.tune(real)
            view.guidePage.closeGuide()
        })
    }

    /** Hold OK on a Smart channel's row: it goes (a ready-made one can be turned on again in the settings). */
    private fun smartMenu(smart: Xtream.Channel) {
        val c = context
        LiveSheet.menu(c)
            .setTitle(smart.name)
            .setIcons("close")
            .setItems(arrayOf<String?>(Ui.tr("Remover este canal", "Remove this channel")), android.content.DialogInterface.OnClickListener { _, _ ->
                val rule = LiveSmart.ruleOf(smart.id)
                if (rule == LiveSmart.FOLLOWING) LiveOptions.setSmartFollowing(c, false)
                else if (rule == LiveSmart.NEW) LiveOptions.setSmartNew(c, false)
                else LiveSmart.remove(c, rule)
                notices.flash(Ui.tr("Removido: ", "Removed: ") + smart.name)
                view.guidePage.gRow = 0
                live.relist()
            })
            .show()
    }

    /** A show later on: be reminded, or record it (each a toggle), or watch the channel now (TiviMate's). */
    fun laterMenu(channel: Xtream.Channel, p: Xtream.Program, watch: Runnable) {
        val c = context
        val page = from
        val today = LiveCatchup.daysAgo(p.start, System.currentTimeMillis()) == 0
        val day = if (today) "" else LiveCatchup.comingDay(p.start, System.currentTimeMillis()) + "  ·  "
        val remind = LiveSchedule.has(c, LiveSchedule.REMIND, channel.id, p.start)
        val record = LiveSchedule.has(c, LiveSchedule.RECORD, channel.id, p.start)
        val items = arrayOf<String?>(if (remind) Ui.tr("Cancelar o lembrete", "Cancel the reminder") else Ui.tr("Lembrar", "Remind me"),
            if (record) Ui.tr("Cancelar a gravação", "Cancel the recording") else Ui.tr("Gravar", "Record"),
            Ui.tr("Todos os episódios…", "Every episode…"),
            Ui.tr("Seguir…", "Follow…"),
            Ui.tr("Assistir agora", "Watch now"),
            Ui.tr("Sobre o programa", "About the show"))
        LiveSheet.menu(c)
            .setTitle(if (p.title.isEmpty()) channel.name else p.title)
            .setOnCancelListener(onBack(page))
            .setMessage(view.withTag(day + Ui.time(p.start) + " – " + Ui.time(p.end) + "  ·  " + view.nameOf(channel), view.tagOf(channel)))
            .setIcons(if (remind) "close" else "bell", if (record) "stop" else "record", "series", "add", "play", "info")
            .setItems(items, android.content.DialogInterface.OnClickListener { _, which ->
                if (which == 5) {       // its page, with these same choices as buttons
                    val l: MutableList<String> = ArrayList()
                    val i: MutableList<String> = ArrayList()
                    val a: MutableList<Runnable> = ArrayList()
                    l.add(items[0]!!)
                    i.add(if (remind) "close" else "bell")
                    a.add(Runnable {
                        if (remind) LiveSchedule.cancel(c, LiveSchedule.REMIND + ":" + channel.id + ":" + p.start)
                        else LiveSchedule.add(c, item(LiveSchedule.REMIND, channel, p))
                        notices.flash(if (remind) Ui.tr("Lembrete cancelado", "Reminder cancelled") else Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                        view.guideShows.marksAt = 0
                        invalidate()
                    })
                    l.add(items[1]!!)
                    i.add(if (record) "stop" else "record")
                    a.add(Runnable {
                        if (record) LiveSchedule.cancel(c, LiveSchedule.RECORD + ":" + channel.id + ":" + p.start)
                        else LiveSchedule.add(c, item(LiveSchedule.RECORD, channel, p))
                        notices.flash(if (record) Ui.tr("Gravação cancelada", "Recording cancelled") else Ui.tr("Grava às ", "Records at ") + Ui.time(p.start))
                        view.guideShows.marksAt = 0
                        invalidate()
                    })
                    l.add(items[2]!!)
                    i.add("series")
                    a.add(Runnable { seriesMenu(channel, p) })
                    l.add(items[3]!!)
                    i.add("add")
                    a.add(Runnable { followMenu(p) })
                    l.add(items[4]!!)
                    i.add("play")
                    a.add(watch)
                    openShowPage(channel, p, l, i, a)
                    return@OnClickListener
                }
                if (which == 4) {
                    watch.run()
                    return@OnClickListener
                }
                if (which == 3) {
                    under(page, Runnable { followMenu(p) })
                    return@OnClickListener
                }
                if (which == 2) {
                    under(page, Runnable { seriesMenu(channel, p) })
                    return@OnClickListener
                }
                if (which == 0) {
                    if (remind) LiveSchedule.cancel(c, LiveSchedule.REMIND + ":" + channel.id + ":" + p.start)
                    else LiveSchedule.add(c, item(LiveSchedule.REMIND, channel, p))
                    notices.flash(if (remind) Ui.tr("Lembrete cancelado", "Reminder cancelled") else Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                } else {
                    if (record) LiveSchedule.cancel(c, LiveSchedule.RECORD + ":" + channel.id + ":" + p.start)
                    else LiveSchedule.add(c, item(LiveSchedule.RECORD, channel, p))
                    notices.flash(if (record) Ui.tr("Gravação cancelada", "Recording cancelled") else Ui.tr("Grava às ", "Records at ") + Ui.time(p.start))
                }
                view.guideShows.marksAt = 0
                invalidate()
            })
            .show()
    }

    /** What to follow from a show: a match's teams and competition, or the show; one followed already: stop. */
    fun followMenu(p: Xtream.Program) {
        val c = context
        val terms = LiveFollow.choices(p.title)
        if (terms.isEmpty()) return
        val labels = arrayOfNulls<String>(terms.size)
        val icons = arrayOfNulls<String>(terms.size)
        for (i in 0 until labels.size) {
            val on = LiveFollow.follows(c, terms[i])
            labels[i] = terms[i]       // the title says Follow; one followed already has a check (OK: stop)
            icons[i] = if (on) "check" else "add"
        }
        LiveSheet.menu(c)
            .setTitle(Ui.tr("Seguir", "Follow"))
            .setOnCancelListener(onBack(from))
            .setMessage(Ui.tr("Um alerta cada vez que passa, em qualquer canal (Alertas de jogos, nos Ajustes).",
                "An alert each time it's on, on any channel (Match alerts, in Settings)."))
            .setIcons(*icons)
            .setItems(labels, android.content.DialogInterface.OnClickListener { _, which ->
                val term = terms[which]
                if (LiveFollow.follows(c, term)) {
                    LiveFollow.remove(c, term)
                    notices.flash(Ui.tr("Deixou de seguir ", "Not following ") + term)
                } else {
                    LiveFollow.add(c, term)
                    notices.flash(Ui.tr("Seguindo ", "Following ") + term)
                }
                view.guideShows.marksAt = 0
                invalidate()
            })
            .show()
    }

    /** Whether the show called `title` is known to have a title page (More info) in Glassio. */
    fun hasTitlePage(title: String?): Boolean = (LiveTmdb.known(context, title)?.id ?: 0) != 0

    /** More info on what's playing: its title page, or About the show where it has none (news, sport). */
    fun moreInfoPlaying() {
        val p = view.playingShow()
        if (p == null || !openTitlePage(p)) aboutPlaying()
    }

    /** The home screen's page for the show; false when it isn't known to have one. */
    private fun openTitlePage(p: Xtream.Program): Boolean {
        val info = LiveTmdb.known(context, p.title)
        if (info == null || info.id == 0) return false
        try {
            context.startActivity(android.content.Intent(context, com.glasslauncher.tv.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("open_tmdb", info.id).putExtra("open_tmdb_tv", info.tv)
                .putExtra("open_tmdb_name", p.title).putExtra("open_tmdb_year", info.year).putExtra("open_tmdb_back", "live"))
        } catch (e: RuntimeException) {
            AppLog.w("live: couldn't open the title page: " + e.message)
        }
        return true
    }

    fun aboutPlaying() {
        val channel = live.playing()
        val p = view.playingShow()
        if (channel == null) return
        if (p == null) {        // nothing in the guide: what's known is the stream
            streamInfo()
            return
        }
        val now = System.currentTimeMillis()
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (live.catchup() == null && channel.archive > 0 && p.start >= catchupFrom(channel, now)) {
            labels.add(Ui.tr("Assistir do início", "Watch from start"))
            icons.add("start_over")
            actions.add(Runnable { view.startOver(channel) })
        }
        if (view.recordable() != null) {
            val set = view.recordingNow()
            labels.add(if (set) Ui.tr("Parar de gravar", "Stop recording") else Ui.tr("Gravar", "Record"))
            icons.add(if (set) "stop" else "record")
            actions.add(Runnable { view.toggleRecording() })
        }
        labels.add(Ui.tr("Todos os episódios…", "Every episode…"))
        icons.add("series")
        actions.add(Runnable { seriesMenu(channel, p) })
        if (!LiveFollow.choices(p.title).isEmpty()) {
            labels.add(Ui.tr("Seguir…", "Follow…"))
            icons.add("add")
            actions.add(Runnable { followMenu(p) })
        }
        openShowPage(channel, p, labels, icons, actions)
    }

    /** What the stream is: for working out why a channel looks bad. */
    fun streamInfo() {
        val page = from
        LiveSheet.menu(context)
            .setTitle(Ui.tr("Sobre o sinal", "Stream info"))
            .setMessage(live.streamInfo())
            .setOnCancelListener(onBack(page))
            .setItems(arrayOf<String?>(Ui.tr("Fechar", "Close")), android.content.DialogInterface.OnClickListener { _, _ -> page?.run() })
            .show()
    }

    /** Your own groups: this channel in or out of one, or in a new one. */
    private fun groupMenu(channel: Xtream.Channel) {
        val c = context
        val names = LiveGroups.names(c)
        val labels = arrayOfNulls<String>(names.size + 1)
        val icons = arrayOfNulls<String>(labels.size)
        for (i in 0 until names.size) {
            labels[i] = names[i]
            icons[i] = if (LiveGroups.has(c, names[i], channel.id)) "check" else "add"
        }
        labels[names.size] = Ui.tr("Novo grupo…", "New group…")
        icons[names.size] = "edit"
        LiveSheet.menu(c)
            .setTitle(Ui.tr("Grupos", "Groups"))
            .setIcons(*icons)
            .setItems(labels, android.content.DialogInterface.OnClickListener { _, which ->
                if (which < names.size) {
                    val `in` = LiveGroups.toggle(c, names[which], channel.id)
                    notices.flash((if (`in`) Ui.tr("Agora em ", "Now in ") else Ui.tr("Fora de ", "Out of ")) + names[which])
                    live.relist()
                    return@OnClickListener
                }
                LiveNamePad.ask(c, Ui.tr("Nome do grupo", "Group name"), "", LiveNamePad.Done { name ->
                    if (name.jtrim().isEmpty()) return@Done
                    LiveGroups.toggle(c, name.jtrim(), channel.id)
                    notices.flash(Ui.tr("Agora em ", "Now in ") + name.jtrim())
                    live.relist()
                })
            })
            .show()
    }

    private fun openShowPage(channel: Xtream.Channel, p: Xtream.Program, labels: List<String>, icons: List<String>, actions: List<Runnable>) {
        // The same title page as the home screen's (More info): its seasons, cast, where else to watch it.
        val labels: MutableList<String> = java.util.ArrayList(labels)
        val icons: MutableList<String> = java.util.ArrayList(icons)
        val actions: MutableList<Runnable> = java.util.ArrayList(actions)
        val play = icons.indexOf("play")
        if (p.start > System.currentTimeMillis() && play >= 0) {       // still to come: being reminded is what it's opened for, the channel last
            labels.removeAt(play)
            labels.add(Ui.tr("Assistir o canal", "Watch the channel"))
            icons.add(icons.removeAt(play))
            actions.add(actions.removeAt(play))
        }
        val every = icons.indexOf("series")
        if (every >= 0) labels[every] = Ui.tr("Todos os episódios", "All episodes")
        VodOpen.of(context, p)?.let { v ->
            val at = Math.min(1, icons.size)      // beside its main button
            labels.add(at, Ui.tr("Assistir sob demanda", "Watch on demand"))
            icons.add(at, "demand")
            actions.add(at, Runnable { VodOpen.play(context, v) })
        }
        // (No title page known, nor being looked for: the button says what it does, a search for the name.)
        val titled = hasTitlePage(p.title) || LiveTmdb.asking(p.title)
        labels.add(if (titled) Ui.tr("Mais informações", "More info") else Ui.tr("Buscar", "Search"))
        icons.add(if (titled) "info" else "search")
        actions.add(Runnable {
            if (!openTitlePage(p)) {
                // No title page of its own: Glassio's Search for its name (Titles), where it may be found all the same.
                val name = searchName(p.title)
                try {
                    context.startActivity(android.content.Intent(context, com.glasslauncher.tv.MainActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("open_search", name).putExtra("open_search_back", "live"))
                } catch (e: RuntimeException) {
                    notices.flash(Ui.tr("Sem página para este programa", "No title page for this programme"))
                }
            }
        })
        val order = icons.indices.sortedBy { LiveShowRules.round(icons[it]) }      // the ones with only their icon, last
        val names = object : LiveShowPage.Names {
            override fun name(ch: Xtream.Channel): String { return view.nameOf(ch) }
            override fun tag(ch: Xtream.Channel): String { return view.tagOf(ch) }
        }
        var page: LiveShowPage? = null
        val again = Runnable { page?.show() }
        val acts: List<Runnable> = order.map { a -> Runnable { under(again, actions[a]) } }
        page = LiveShowPage(context, lineup, channel, p, order.map { labels[it] }, order.map { icons[it] }, acts, names, LiveShowPage.Airing { ch, show ->
            val now = System.currentTimeMillis()
            val watch = Runnable {
                if (view.mode == GUIDE) view.guidePage.closeGuide()
                live.play(ch)
            }
            if (show.end <= now) {      // Watch again: from the catch-up
                view.guidePage.playPast(ch, show, Runnable {
                    if (view.mode == GUIDE) view.guidePage.closeGuide()
                    else if (view.mode == LIST) view.leave(WATCH)
                })
            } else if (show.start <= now) watch.run()
            else under(again, Runnable { laterMenu(ch, show, watch) })
        }, java.util.function.Consumer { rec ->
            live.playRecording(rec)
            if (view.mode == GUIDE) view.guidePage.closeGuide()
            else if (view.mode == LIST) view.leave(WATCH)
        })
        page.show()
    }

    /**
     * Every airing of this show on this channel: reminded or recorded, all of them or only the new episodes (TiviMate's
     * series); or that series stopped.
     */
    fun seriesMenu(channel: Xtream.Channel, p: Xtream.Program) {
        val c = context
        val title = if (p.title.isEmpty()) channel.name else p.title
        val remind = LiveSeries.find(c, LiveSchedule.REMIND, channel.id, title)
        val record = LiveSeries.find(c, LiveSchedule.RECORD, channel.id, title)
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (remind != null) {
            labels.add(Ui.tr("Parar os lembretes da série", "Stop the series' reminders"))
            icons.add("stop")
            actions.add(Runnable {
                LiveSeries.remove(c, remind)
                notices.flash(Ui.tr("Lembretes da série parados", "Series reminders stopped"))
            })
        } else {
            labels.add(Ui.tr("Lembrar todos os episódios", "Remind me of every episode"))
            icons.add("bell")
            actions.add(Runnable { setSeries(LiveSchedule.REMIND, channel, title, false) })
            labels.add(Ui.tr("Lembrar só os episódios novos", "Remind me of new episodes only"))
            icons.add("bell")
            actions.add(Runnable { setSeries(LiveSchedule.REMIND, channel, title, true) })
        }
        if (record != null) {
            labels.add(Ui.tr("Parar de gravar a série", "Stop recording the series"))
            icons.add("stop")
            actions.add(Runnable {
                LiveSeries.remove(c, record)
                notices.flash(Ui.tr("Gravação da série parada", "Series recording stopped"))
            })
        } else {
            labels.add(Ui.tr("Gravar todos os episódios", "Record every episode"))
            icons.add("record")
            actions.add(Runnable { setSeries(LiveSchedule.RECORD, channel, title, false) })
            labels.add(Ui.tr("Gravar só os episódios novos", "Record new episodes only"))
            icons.add("record")
            actions.add(Runnable { setSeries(LiveSchedule.RECORD, channel, title, true) })
        }
        LiveSheet.menu(c)
            .setTitle(title)
            .setOnCancelListener(onBack(from))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                actions[which].run()
                view.guideShows.marksAt = 0
                invalidate()
            })
            .show()
    }

    private fun setSeries(kind: String, channel: Xtream.Channel, title: String?, newOnly: Boolean) {
        val r = LiveSeries.Rule()
        r.kind = kind
        r.ch = channel
        r.title = title
        r.newOnly = newOnly
        LiveSeries.add(context, r)
        // What the guide already has for this channel, now (the rest as it loads).
        val list: List<Xtream.Program>? = synchronized(view.guideShows.epg) {
            view.guideShows.epg[channel.id]
        }
        if (list != null) {
            val had: List<Xtream.Program> = ArrayList(list)
            view.guideShows.epgIo.execute {
                LiveSeries.match(context, channel, had)
                LiveFollow.match(context, channel, had)
                view.guideShows.marksAt = 0
                view.postInvalidate()
            }
        }
        notices.flash(if (kind == LiveSchedule.REMIND)
            (if (newOnly) Ui.tr("Lembrete dos episódios novos", "Reminding you of new episodes") else Ui.tr("Lembrete de todos os episódios", "Reminding you of every episode"))
        else (if (newOnly) Ui.tr("Gravando os episódios novos", "Recording new episodes") else Ui.tr("Gravando todos os episódios", "Recording every episode")))
    }

    /** Test hooks: Settings › Guide sources, and a channel's Guide…. */
    fun testGuideSources() {
        view.openSettingsFromHome(-1, LiveRows.GUIDE_SOURCE_ROW)
    }

    fun testGuidePick(channel: Xtream.Channel) {
        guideMenu(channel)
    }

    fun testGuideSearch(channel: Xtream.Channel) {
        val app = context.applicationContext
        val named = LiveCountry.withCode(channel.name, LiveCountry.of(channel, view.categoryCountry))
        view.guideShows.epgIo.execute {
            val all = XmltvStore.allChannels(app)
            val like = LiveGuideMatch.suggest(named, all, 7)
            view.post { searchGuide(channel, all, like, if (channel.epg == null) "" else channel.epg!!.lowercase(java.util.Locale.ROOT)) }
        }
    }

    /** Info's later shows: remind or record one. */
    fun laterPlaying(channel: Xtream.Channel, p: Xtream.Program) {
        laterMenu(channel, p, Runnable {
            view.overlay.hide()
            view.tune(channel)
        })
    }

    /** OK going down on a show in the guide: whether it's on demand is looked up, for the menu or page it opens. */
    fun prepare() {
        if (view.guidePage.gCol != 1) return
        val channel = view.guidePage.guideChannels().getOrNull(view.guidePage.gRow) ?: return
        if (channel.smart) return
        val list = view.guideShows.programs(channel)
        val at = programAt(list, view.guidePage.gTime)
        if (at >= 0) VodOpen.prepare(context, list!![at])
    }

    /**
     * OK held in the guide: on the show on now of a channel with catch-up, a choice of starting it over or the
     * favorites; anywhere else, straight in or out of the favorites.
     */
    fun heldOk(asPage: Boolean) {
        val rows = view.guidePage.guideChannels()
        if (view.guidePage.gRow >= rows.size) return
        val channel = rows[view.guidePage.gRow]
        if (channel.smart) {
            smartMenu(channel)
            return
        }
        val now = System.currentTimeMillis()
        val list = view.guideShows.programs(channel)
        val at = programAt(list, view.guidePage.gTime)
        val p = if (at >= 0) list!![at] else null
        val c = context
        val show = view.guidePage.gCol == 1 && p != null
        val onNow = show && p!!.start <= now && p.end > now
        val later = show && p!!.start > now
        // What can be done with this show: start it over, be reminded, record it; and the channel's favorite.
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val actions: MutableList<Runnable> = ArrayList()
        if (onNow && channel.archive > 0 && p!!.start >= catchupFrom(channel, now)) {
            labels.add(Ui.tr("Começar do início", "Start over"))
            icons.add("start_over")
            actions.add(Runnable {
                view.playCat = view.guidePage.gCat
                if (view.startOver(channel)) view.guidePage.closeGuide()
            })
        }
        if (later) {
            val set = LiveSchedule.has(c, LiveSchedule.REMIND, channel.id, p!!.start)
            labels.add(if (set) Ui.tr("Cancelar o lembrete", "Cancel the reminder") else Ui.tr("Lembrar", "Remind me"))
            icons.add(if (set) "close" else "bell")
            actions.add(Runnable {
                if (set) LiveSchedule.cancel(c, LiveSchedule.REMIND + ":" + channel.id + ":" + p.start)
                else LiveSchedule.add(c, item(LiveSchedule.REMIND, channel, p))
                notices.flash(if (set) Ui.tr("Lembrete cancelado", "Reminder cancelled") else Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                view.guideShows.marksAt = 0
            })
        }
        if (onNow || later) {
            val set = if (later) LiveSchedule.has(c, LiveSchedule.RECORD, channel.id, p!!.start) else LiveRecordings.recording(c, channel.id, p!!.start)
            labels.add(if (set) (if (later) Ui.tr("Cancelar a gravação", "Cancel the recording") else Ui.tr("Parar de gravar", "Stop recording"))
            else Ui.tr("Gravar", "Record"))
            icons.add(if (set) "stop" else "record")
            actions.add(Runnable {
                if (later && set) {
                    LiveSchedule.cancel(c, LiveSchedule.RECORD + ":" + channel.id + ":" + p.start)
                    notices.flash(Ui.tr("Gravação cancelada", "Recording cancelled"))
                } else if (later) {
                    LiveSchedule.add(c, item(LiveSchedule.RECORD, channel, p))
                    notices.flash(Ui.tr("Grava às ", "Records at ") + Ui.time(p.start))
                } else if (set) {
                    RecordService.stop(c, LiveRecordings.idOf(channel.id, p.start))
                    notices.flash(Ui.tr("Gravação parada", "Recording stopped"))
                } else {
                    live.recordNow(item(LiveSchedule.RECORD, channel, p))
                }
                view.guideShows.marksAt = 0
            })
        }
        if (onNow || later) {
            labels.add(Ui.tr("Todos os episódios…", "Every episode…"))
            icons.add("series")
            actions.add(Runnable { seriesMenu(channel, p!!) })
        }
        val grouped = channel.group != null && LiveOptions.merge(c)
        if (show && asPage) {       // its page: watching it first, then what the sheet would offer
            if (icons.firstOrNull() == "start_over") labels[0] = Ui.tr("Assistir do início", "Watch from start")
            if (onNow || p!!.end <= now && replayable(channel, p, now) || later) {
                val first = if (icons.firstOrNull() == "start_over") 1 else 0
                labels.add(first, if (later) Ui.tr("Assistir o canal", "Watch the channel") else Ui.tr("Assistir", "Watch"))
                icons.add(first, "play")
                actions.add(first, Runnable {
                    view.playCat = view.guidePage.gCat
                    if (p!!.end <= now) {
                        view.guidePage.playPast(channel, p, Runnable { view.guidePage.closeGuide() })
                    } else {
                        live.play(channel)
                        view.guidePage.closeGuide()
                    }
                })
            }
            if ((onNow || later) && !LiveFollow.choices(p!!.title).isEmpty()) {
                labels.add(Ui.tr("Seguir…", "Follow…"))
                icons.add("add")
                actions.add(Runnable { followMenu(p) })
            }
            openShowPage(channel, p!!, labels, icons, actions)
            return
        }
        if (show) {     // its page, first in the sheet
            val pl: MutableList<String> = ArrayList(labels)
            val pi: MutableList<String> = ArrayList(icons)
            val pa: MutableList<Runnable> = ArrayList(actions)
            labels.add(0, Ui.tr("Sobre o programa", "About the show"))
            icons.add(0, "info")
            actions.add(0, Runnable {
                if (onNow) {
                    pl.add(0, Ui.tr("Assistir", "Watch"))
                    pi.add(0, "play")
                    pa.add(0, Runnable {
                        view.playCat = view.guidePage.gCat
                        live.play(channel)
                        view.guidePage.closeGuide()
                    })
                }
                openShowPage(channel, p!!, pl, pi, pa)
            })
            VodOpen.of(c, p)?.let { v ->
                labels.add(1, Ui.tr("Assistir sob demanda", "Watch on demand"))
                icons.add(1, "demand")
                actions.add(1, Runnable { VodOpen.play(c, v) })
            }
        }
        labels.add(if (Xtream.isFavorite(lineup, channel.id)) Ui.tr("Tirar dos favoritos", "Remove from favorites")
        else Ui.tr("Pôr nos favoritos", "Add to favorites"))
        icons.add(if (Xtream.isFavorite(lineup, channel.id)) "heart_off" else "heart")
        actions.add(Runnable { favoriteRow() })
        labels.add(Ui.tr("Logo", "Logo"))
        icons.add("tv")
        actions.add(Runnable { logoMenu(channel) })
        labels.add(Ui.tr("Guia…", "Guide…"))
        icons.add("guide")
        actions.add(Runnable { guideMenu(channel) })
        if (channel.id > 0) {      // for a channel Glassio's player can't play
            labels.add(Ui.tr("Abrir em outro player", "Open in another player"))
            icons.add("exit")
            actions.add(Runnable { live.openElsewhere(channel) })
        }
        if (grouped) {      // a merged channel shown as its sources, or one of those merged again
            val merged = channel.sources != null
            labels.add(if (merged) Ui.tr("Mostrar as fontes separadas", "Show sources separately")
            else Ui.tr("Juntar com os canais parecidos", "Merge with similar channels"))
            icons.add("swap")
            actions.add(Runnable {
                LiveOptions.setSeparate(c, channel.group, channel.name, merged)
                notices.flash(if (merged) Ui.tr("Fontes separadas: ", "Sources shown separately: ") + channel.name
                else Ui.tr("Juntado de novo", "Merged again"))
                live.relist()
            })
        }
        LiveSheet.menu(c)
            .setTitle(if (p == null || p.title.isEmpty()) channel.name else p.title)
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                actions[which].run()
                invalidate()
            })
            .show()
    }

    fun channelMenu() {
        val list = view.listPage.channels()
        if (view.listPage.ch >= list.size) return
        channelMenu(list[view.listPage.ch], lineup!!.categories[view.listPage.cat] === view.history)
    }

    /** Which logo `channel` shows: as the setting says, or its provider's, the guide's or the public database's. */
    private fun logoMenu(channel: Xtream.Channel) {
        val c = context
        val now = LiveLogoChoice.pick(c, channel.id)
        val sources = intArrayOf(-1, LiveOptions.LOGOS_PROVIDER, LiveOptions.LOGOS_GUIDE, LiveOptions.LOGOS_PUBLIC)
        val labels = arrayOf<String?>(Ui.tr("Como nos ajustes", "As in Settings"), Ui.tr("Do provedor", "Provider's"),
            Ui.tr("Do guia (EPG)", "TV guide's (EPG)"), Ui.tr("Da base pública", "Public database's"))
        var checked = 0
        for (i in 0 until sources.size) if (sources[i] == now) checked = i
        LiveSheet.menu(c)
            .setTitle(Ui.tr("Logo de ", "Logo for ") + view.nameWithCountry(channel))
            .setMessage(Ui.tr("Sem logo na escolhida, as outras completam.", "Where the one picked has none, the others fill in."))
            .setIcons("settings", "tv", "guide", "search")
            .setSingleChoiceItems(labels, checked, android.content.DialogInterface.OnClickListener { _, which ->
                LiveLogoChoice.setPick(c, channel.id, sources[which])
                live.logoSourceChanged()
                notices.flash(if (sources[which] == LiveOptions.LOGOS_PUBLIC) Ui.tr("Buscando o logo da base pública…", "Fetching the public database's logo…")
                else Ui.tr("Logo trocado", "Logo changed"))
            })
            .show()
    }

    /** Guide…: the guide channel this channel takes its listings from, chosen by hand (the guide's channels, read first). */
    private fun guideMenu(channel: Xtream.Channel) {
        val c = context
        if (!LiveOptions.fullGuide(c)) {
            notices.flash(Ui.tr("Primeiro ligue o guia completo.", "Turn on the full guide first."))
            return
        }
        val app = c.applicationContext
        val named = LiveCountry.withCode(channel.name, LiveCountry.of(channel, view.categoryCountry))
        view.guideShows.epgIo.execute {      // tens of thousands of guide channels: read and ranked off the screen's thread
            val all = XmltvStore.allChannels(app)
            val like = LiveGuideMatch.suggest(named, all, 7)
            view.post { guideChoices(channel, all, like) }
        }
    }

    private fun guideChoices(channel: Xtream.Channel, all: List<Array<String>>, like: MutableList<Array<String>>) {
        val c = context
        val hand = LiveChannelEdits.guide(c, channel.id)
        val now = if (channel.epg == null) "" else channel.epg!!.lowercase(java.util.Locale.ROOT)
        var nowName: String? = null
        for (g in all) {
            if (g[0] == now) {
                nowName = g[1]
                break
            }
        }
        val message = if (now.isEmpty()) Ui.tr("Sem guia agora.", "No guide now.")
        else Ui.tr("Agora: ", "Now: ") + (if (nowName != null) "$nowName · " else "") + now +
            (if (hand.isEmpty()) "" else " · " + Ui.tr("escolhido à mão", "chosen by hand"))
        if (all.isEmpty()) notices.flash(Ui.tr("Atualize o guia para ver os canais dele.", "Update the guide to see its channels."))
        if (LiveOptions.guidePanel(c)) {        // the panel at the right (Settings › Guide panel), else the list below
            val s = LiveGuidePanel.Spec()
            s.number = if (channel.num > 0) channel.num.toString() else ""
            s.name = view.nameOf(channel)
            s.country = view.tagOf(channel)
            s.logoUrl = channel.logo ?: ""
            s.nowId = now
            s.nowName = nowName
            s.byHand = !hand.isEmpty()
            s.how = if (!hand.isEmpty()) Ui.tr("escolhido à mão", "chosen by hand")
            else if (XmltvStore.matchedByName(channel.id)) Ui.tr("achado pelo nome", "matched by name")
            else if (now.isEmpty()) "" else Ui.tr("da sua lista", "from your playlist")
            s.suggestions = like
            s.onPick = java.util.function.Consumer { g -> chooseGuide(channel, g[0], g[1]) }
            s.onSearch = if (all.isEmpty()) null else Runnable { searchGuide(channel, all, like, now) }
            s.onType = Runnable { typeGuide(channel, now) }
            s.onAuto = Runnable {
                LiveChannelEdits.clearGuide(c, channel.id)
                notices.flash(Ui.tr("O guia volta a ser automático", "The guide is automatic again"))
                live.relistAndGuide(false)
            }
            LiveGuidePanel(c, s).show()
            return
        }
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Runnable> = ArrayList()
        labels.add(message)        // the list has no room for a message: what it is now, first (OK just closes)
        icons.add("info")
        acts.add(Runnable { })
        var shown = 0
        for (g in like) {
            if (g[0] == now || shown == 6) continue
            shown++
            labels.add(guideLabel(g))
            icons.add("guide")
            acts.add(Runnable { chooseGuide(channel, g[0], g[1]) })
        }
        if (!all.isEmpty()) {
            labels.add(Ui.tr("Buscar nos canais do guia…", "Search the guide's channels…"))
            icons.add("search")
            acts.add(Runnable { searchGuide(channel, all, like, now) })
        }
        labels.add(Ui.tr("Digitar um ID…", "Type an ID…"))
        icons.add("edit")
        acts.add(Runnable { typeGuide(channel, now) })
        if (!hand.isEmpty()) {
            labels.add(Ui.tr("Automático de novo", "Automatic again"))
            icons.add("history")
            acts.add(Runnable {
                LiveChannelEdits.clearGuide(c, channel.id)
                notices.flash(Ui.tr("O guia volta a ser automático", "The guide is automatic again"))
                live.relistAndGuide(false)
            })
        }
        LiveSheet.menu(c).asList()
            .setTitle(Ui.tr("Guia · ", "Guide · ") + view.numberAndName(channel, "  "))
            .setIcons(*icons.toTypedArray())
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                acts[which].run()
                invalidate()
            })
            .show()
    }

    /** The guide's channels with what's typed in their name or ID. */
    private fun searchGuide(channel: Xtream.Channel, all: List<Array<String>>, like: List<Array<String>>, now: String?) {
        val c = context
        if (LiveOptions.guideSearchFull(c)) {       // full screen (Settings › Guide search), else the box below
            LiveGuideSearch(c, view.numberAndName(channel, "  "), "", now, all, like,
                LiveGuideSearch.Voice { done -> live.voiceSearch(java.util.function.Consumer { s -> done.accept(s) }) },
                java.util.function.Consumer { g -> chooseGuide(channel, g[0], g[1]) }).show()
            return
        }
        val input = android.widget.EditText(c)
        input.setSingleLine(true)
        input.setText(channel.name)
        input.selectAll()
        LiveTextEntry.show(c, Ui.tr("Buscar no guia", "Search the guide"), Ui.tr("Parte do nome ou do ID.", "Part of the name or the ID."), input, java.util.function.Consumer { typed ->
            view.guideShows.epgIo.execute {
                val found = guideSearch(typed, all, 80)
                view.post { guideFound(channel, typed, found) }
            }
        })
    }

    /** What the search found, to choose from. */
    private fun guideFound(channel: Xtream.Channel, typed: String, found: List<Array<String>>) {
        if (found.isEmpty()) {
            notices.flash(Ui.tr("Nada encontrado", "Nothing found"))
            return
        }
        val labels = arrayOfNulls<String>(found.size)
        val icons = arrayOfNulls<String>(found.size)
        for (i in 0 until found.size) {
            labels[i] = guideLabel(found[i])
            icons[i] = "guide"
        }
        LiveSheet.menu(context).asList()
            .setTitle(Ui.tr("Guia · ", "Guide · ") + typed.jtrim())
            .setIcons(*icons)
            .setItems(labels, android.content.DialogInterface.OnClickListener { _, which ->
                chooseGuide(channel, found[which][0], found[which][1])
                invalidate()
            })
            .show()
    }

    /** A guide ID typed as it is in the guide (bbc1.uk). */
    private fun typeGuide(channel: Xtream.Channel, now: String) {
        val c = context
        val input = android.widget.EditText(c)
        input.setSingleLine(true)
        input.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.setText(now)
        input.selectAll()
        LiveTextEntry.show(c, Ui.tr("ID do guia", "Guide ID"), Ui.tr("Como no guia, por exemplo bbc1.uk", "As in the guide, for example bbc1.uk"), input, java.util.function.Consumer { typed ->
            val id = typed.jtrim()
            if (!id.isEmpty()) chooseGuide(channel, id, id)
        })
    }

    /** Kept (it wins over the playlist's and matching by name), and the guide fetched again when it has no listings for it yet. */
    private fun chooseGuide(channel: Xtream.Channel, id: String, name: String?) {
        val c = context
        LiveChannelEdits.setGuide(c, channel.id, id)
        notices.flash(Ui.tr("Guia: ", "Guide: ") + name)
        val app = c.applicationContext
        view.guideShows.epgIo.execute {       // the guide's channels: read from the database the first time, off the screen's thread
            val listed = XmltvStore.guided(app).contains(id.lowercase(java.util.Locale.ROOT))
            view.post { live.relistAndGuide(!listed) }
        }
    }

    /** A channel's choices: favorite, rename, renumber (the provider's again), out of History. */
    fun channelMenu(channel: Xtream.Channel, inHistory: Boolean) {
        if (channel.smart) {
            smartMenu(channel)
            return
        }
        val c = context
        val edited = LiveChannelEdits.edited(c, channel.id)
        val labels: MutableList<String> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Runnable> = ArrayList()
        val fav = Xtream.isFavorite(lineup, channel.id)
        labels.add(if (fav) Ui.tr("Tirar dos favoritos", "Remove from favorites") else Ui.tr("Pôr nos favoritos", "Add to favorites"))
        icons.add(if (fav) "heart_off" else "heart")
        acts.add(Runnable { view.toggleFavorite(channel) })
        labels.add(Ui.tr("Grupos…", "Groups…"))
        icons.add("list")
        acts.add(Runnable { groupMenu(channel) })
        labels.add(Ui.tr("Renomear", "Rename"))
        icons.add("edit")
        acts.add(Runnable {
            LiveNamePad.ask(c, Ui.tr("Nome do canal", "Channel name"), channel.name, LiveNamePad.Done { name ->
                if (name.isEmpty()) return@Done
                LiveChannelEdits.setName(c, channel.id, name)
                notices.flash(Ui.tr("Agora se chama ", "Now called ") + name)
                live.relist()
            })
        })
        labels.add(Ui.tr("Mudar o número", "Change number"))
        icons.add("list")
        acts.add(Runnable {
            LivePinPad.askNumber(c, Ui.tr("Número do canal", "Channel number"), Ui.tr("1 a 5 números", "1 to 5 digits"), LivePinPad.Done { typed ->
                val n: Int = try {
                    Integer.parseInt(typed)
                } catch (e: NumberFormatException) {
                    return@Done false
                }
                if (n <= 0 || n > 99999) return@Done false
                LiveChannelEdits.setNumber(c, channel.id, n)
                notices.flash(Ui.tr("Agora é o ", "Now number ") + n)
                live.relist()
                true
            })
        })
        if (edited) {
            labels.add(Ui.tr("Nome e número do provedor", "Provider's name and number"))
            icons.add("history")
            acts.add(Runnable {
                LiveChannelEdits.clear(c, channel.id)
                notices.flash(Ui.tr("Como o provedor o chama", "As your provider calls it"))
                live.relist()
            })
        }
        labels.add(Ui.tr("Logo", "Logo"))
        icons.add("tv")
        acts.add(Runnable { logoMenu(channel) })
        labels.add(Ui.tr("Guia…", "Guide…"))
        icons.add("guide")
        acts.add(Runnable { guideMenu(channel) })
        if (!LiveProfiles.kids(c) && LiveProfiles.anyKids(c)) {        // Family Mode: the parents' say on Kids profiles
            val hidden = LiveFamily.hidden(c).contains(channel.id)
            val allowed = LiveFamily.allowed(c).contains(channel.id)
            val byWords = lineup != null && LiveProfiles.kidsByWords(lineup!!, channel)
            labels.add(if (hidden) Ui.tr("Mostrar nos perfis Kids", "Show on Kids profiles")
            else if (allowed) Ui.tr("Tirar dos perfis Kids", "Take off Kids profiles")
            else if (byWords) Ui.tr("Esconder dos perfis Kids", "Hide from Kids profiles")
            else Ui.tr("Permitir nos perfis Kids", "Allow on Kids profiles"))
            icons.add("kids")
            acts.add(Runnable {
                val change = Runnable {
                    if (hidden) LiveFamily.setHidden(c, channel.id, false)
                    else if (allowed) LiveFamily.setAllowed(c, channel.id, false)
                    else if (byWords) LiveFamily.setHidden(c, channel.id, true)
                    else LiveFamily.setAllowed(c, channel.id, true)
                    val sees = if (hidden || allowed) byWords else !byWords       // what Kids profiles see now
                    notices.flash(if (sees) Ui.tr("Agora nos perfis Kids", "Now on Kids profiles") else Ui.tr("Fora dos perfis Kids", "Not on Kids profiles"))
                }
                if (LiveOptions.hasPin(c) && !live.isUnlocked()) view.askPin(Runnable { live.unlock(); change.run() }, null)
                else change.run()
            })
        }
        if (inHistory) {
            labels.add(Ui.tr("Tirar do Histórico", "Remove from History"))
            icons.add("delete")
            acts.add(Runnable {
                view.history.channels.remove(channel)       // at once; the file after
                val app = c.applicationContext
                LiveSave.run { Xtream.removeRecent(app, channel.id) }
                notices.flash(Ui.tr("Tirado do Histórico", "Removed from History"))
            })
        }
        LiveSheet.menu(c)
            .setIcons(*icons.toTypedArray())
            .setTitle(view.numberAndName(channel, "  "))
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                acts[which].run()
                if (view.mode == LIST) {
                    view.listPage.ch = Math.min(view.listPage.ch, Math.max(0, view.listPage.channels().size - 1))
                    view.listPage.keepVisible()
                    view.listPage.aimList(false)
                }
                invalidate()
            })
            .show()
    }

    fun recordingMenu() {
        val list = view.listPage.channels()
        val r = (if (view.listPage.ch < list.size) view.recById[list[view.listPage.ch].id] else null) ?: return
        val on = LiveRecordings.RECORDING == r.state
        val labels: MutableList<String> = ArrayList()
        if (on) labels.add(Ui.tr("Parar de gravar", "Stop recording"))
        labels.add(Ui.tr("Apagar", "Delete"))
        LiveSheet.menu(context)
            .setIcons(*(if (on) arrayOf("stop", "delete") else arrayOf("delete")))
            .setTitle(if (r.title.isEmpty()) r.ch!!.name else r.title)
            .setItems(labels.toTypedArray(), android.content.DialogInterface.OnClickListener { _, which ->
                if (on && which == 0) {
                    RecordService.stop(context, r.id)
                    notices.flash(Ui.tr("Gravação parada", "Recording stopped"))
                } else {
                    if (on) RecordService.stop(context, r.id)
                    val app = context.applicationContext
                    LiveSave.run { LiveRecordings.delete(app, r.id) }
                    notices.flash(Ui.tr("Gravação apagada", "Recording deleted"))
                }
                view.postDelayed({
                    view.recStamp = -1
                    view.refreshRecordings()
                    view.listPage.ch = Math.min(view.listPage.ch, Math.max(0, view.listPage.channels().size - 1))
                    view.listPage.keepVisible()
                    view.listPage.aimList(false)
                    invalidate()
                }, 600)
            })
            .show()
    }

    /** The focused row's channel in or out of the favorites (the row may go, in Favorites). */
    fun favoriteRow() {
        var rows = view.guidePage.guideChannels()
        if (view.guidePage.gRow >= rows.size) return
        view.toggleFavorite(rows[view.guidePage.gRow])
        rows = view.guidePage.guideChannels()
        if (rows.isEmpty()) {
            view.guidePage.aimGuide(false)
            return
        }
        view.guidePage.gRow = Math.min(view.guidePage.gRow, rows.size - 1)
        view.guidePage.guideMoved()
    }
}
