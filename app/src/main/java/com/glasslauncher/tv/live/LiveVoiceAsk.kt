package com.glasslauncher.tv.live

import com.glasslauncher.tv.live.LiveView.Companion.fold
import com.glasslauncher.tv.live.LiveView.Companion.item
import java.util.ArrayList
import java.util.Collections
import java.util.HashMap
import java.util.HashSet
import java.util.Locale

/** What's asked by voice: a channel to watch, a game to find, what's on now or tonight. */
internal class LiveVoiceAsk(view: LiveView) : LivePart(view) {
    companion object {
        /** What a channel's name carries besides its name: a country, its picture's quality (left out when comparing). */
        private val NAME_TAGS: Set<String> = HashSet(java.util.Arrays.asList("uk", "us", "usa", "ca", "au", "ie",
            "fr", "de", "es", "it", "nl", "pt", "br", "4k", "uhd", "fhd", "hd", "sd", "hevc", "h265", "raw", "vip", "backup",
            "the", "channel", "tv"))

        private fun followed(follows: List<String>, title: String?): Boolean {
            for (f in follows) if (LiveFollow.matches(f, Xtream.fold(title))) return true
            return false
        }

        /** A name folded, without its country and quality tags ("UK: BBC One HD" → "bbc one"). */
        private fun core(name: String?): String {
            val b = StringBuilder()
            for (w in fold(name).jsplit(" ")) {
                if (w.isEmpty() || NAME_TAGS.contains(w)) continue
                if (b.length > 0) b.append(' ')
                b.append(w)
            }
            return b.toString()
        }
    }

    // MARK: - Voice: "watch …"

    /**
     * Said to search: "watch BBC One", "put on 302", "TLC USA", "assistir Globo"… tunes the channel it names at once
     * (its country's when one was said, else a favorite or one watched lately first), and "add TLC to favourites" /
     * "remove TLC from favourites" does that. Without a word like "watch" it's a search, even for a channel named
     * exactly. True when it did; anything else stays a search.
     */
    fun voiceWatch(said: String?): Boolean {
        if (lineup == null || said == null) return false
        if (voiceCommand(said)) return true
        val fav = LiveVoice.parseFavorite(said)
        if (fav != null) {
            var ch = voiceChannel(LiveVoice.parse(fav.channel))
            if (ch == null) ch = bestChannel(fav.channel)
            if (ch == null) {
                notices.flash(Ui.tr("Nenhum canal chamado ", "No channel called ") + fav.channel)
                return true
            }
            if (Xtream.isFavorite(lineup, ch.id) != fav.add) view.toggleFavorite(ch)
            AppLog.w("live: voice " + (if (fav.add) "adds " else "removes ") + ch.name + " (favorites)")
            notices.flash(view.nameWithCountry(ch) + (if (fav.add) Ui.tr(" está nos favoritos", " is in your favorites") else Ui.tr(" saiu dos favoritos", " is out of your favorites")))
            return true
        }
        // Only "watch …" (or "play …", "put on …") tunes: a channel's name said on its own is a search.
        var rest = LiveVoice.afterWatch(said)
        if (rest == null || rest.isEmpty()) return false
        for (lead in arrayOf("channel ", "the ", "canal ", "o canal ", "el canal ", "kanal ", "den ", "канал ")) {
            if (rest!!.startsWith(lead)) rest = rest.substring(lead.length)
        }
        var best = voiceChannel(LiveVoice.parse(rest))
        if (best == null) best = bestChannel(rest!!)
        if (best == null) return false
        AppLog.w("live: voice tunes " + best.name)
        view.watchFromSearch(best)
        return true
    }

    // MARK: - Voice commands (LiveVoiceCommand)

    /**
     * What was said, done when it's a command: a team's game put on (or a reminder, a recording), what's on tonight,
     * record this (series). True when it was one; a game not found becomes a search for the team.
     */
    fun voiceCommand(said: String?): Boolean {
        if (lineup == null || said == null || !LiveOptions.voiceCommands(context)) return false
        val cmd = LiveVoiceCommand.parse(said) ?: return false
        AppLog.w("live: voice command " + cmd.kind + (if (cmd.team.isEmpty()) "" else " for " + cmd.team))
        when (cmd.kind) {
            LiveVoiceCommand.TONIGHT, LiveVoiceCommand.TOMORROW, LiveVoiceCommand.NOW -> {
                whatsOn(cmd.kind)
                return true
            }
            LiveVoiceCommand.RECORD_THIS -> {
                if (live.playing() == null) notices.flash(Ui.tr("Nada passando para gravar", "Nothing on to record"))
                else if (view.recordingNow()) notices.flash(Ui.tr("Já está gravando", "Already recording"))
                else view.toggleRecording()
                return true
            }
            LiveVoiceCommand.RECORD_SERIES -> {
                val p = view.playingShow()
                if (live.playing() == null || p == null) notices.flash(Ui.tr("Sem guia para este programa", "No guide for this show"))
                else view.seriesPlaying(p)
                return true
            }
            else -> {
                findGame(cmd)
                return true
            }
        }
    }

    /** The guide's airings of the game asked for, then the best one done as asked (a search when there's none). */
    private fun findGame(cmd: LiveVoiceCommand.Command) {
        val app = context.applicationContext
        val l = lineup!!.still()
        val now = System.currentTimeMillis()
        val favs: MutableSet<Int> = HashSet()
        val lately: MutableSet<Int> = HashSet()
        if (!l.categories.isEmpty()) for (ch in l.categories[0].channels) favs.add(ch.id)
        for (ch in view.history.channels) lately.add(ch.id)
        val usual = view.tagOf(live.playing())
        val words = cmd.team.jsplit(" ")
        val loaded = view.loadedShows(words, 120, now)
        notices.flash(Ui.tr("Procurando ", "Looking for ") + cmd.team + (if (cmd.other.isEmpty()) "" else " – " + cmd.other) + "…")
        Thread({
            val team = LiveNames.of(app, cmd.team)
            val other = if (cmd.other.isEmpty()) null else LiveNames.of(app, cmd.other)
            val to = now + Math.max(1, LiveOptions.daysAhead(app)) * 24 * 3600_000L
            val all: MutableList<Array<Any>> = ArrayList(loaded)
            all.addAll(LiveSearch.savedShows(app, l, words, now))
            if (LiveOptions.fullGuide(app)) {
                val byEpg: MutableMap<String, MutableList<Xtream.Channel>> = java.util.HashMap()
                for (ch in l.all()) {
                    if (ch.epg == null || ch.epg!!.isEmpty()) continue
                    val id = ch.epg!!.lowercase(java.util.Locale.ROOT)
                    var list = byEpg[id]
                    if (list == null) {
                        list = ArrayList()
                        byEpg[id] = list
                    }
                    list.add(ch)
                }
                for (f in LiveNames.find(app, team, now, to, 300)) {
                    val chs = (if (f.epg == null) null else byEpg[f.epg!!.lowercase(java.util.Locale.ROOT)]) ?: continue
                    val p = Xtream.Program()
                    p.title = f.title!!
                    p.start = f.start
                    p.end = f.end
                    p.icon = f.icon ?: ""
                    for (ch in chs) all.add(arrayOf(ch, p))
                }
            }
            val found: MutableList<Array<Any>> = ArrayList()
            val cands: MutableList<LiveVoiceCommand.Candidate> = ArrayList()
            val seen: MutableSet<String> = HashSet()
            for (o in all) {
                val ch = o[0] as Xtream.Channel
                val p = o[1] as Xtream.Program
                val t = Xtream.fold(p.title)
                if (!team.`in`(t) || other != null && !other.`in`(t)) continue
                if (!seen.add(ch.id.toString() + ":" + p.start)) continue
                val country = LiveCountry.of(ch, view.categoryCountry)
                val score = (if (favs.contains(ch.id)) 20 else 0) + (if (lately.contains(ch.id)) 10 else 0) +
                    (if (!usual.isEmpty() && usual == country) 40 else 0)
                found.add(o)
                cands.add(LiveVoiceCommand.Candidate(p.title, p.start, p.end, score))
            }
            val at = LiveVoiceCommand.pick(cands, System.currentTimeMillis())
            view.post(Runnable {
                if (at < 0) {
                    notices.flash(Ui.tr("Nenhum jogo de ", "No game for ") + cmd.team + Ui.tr(" no guia", " in the guide"))
                    view.overlay.hide()
                    LiveSearch.open(context, cmd.team)
                    return@Runnable
                }
                doGame(cmd.kind, found[at][0] as Xtream.Channel, found[at][1] as Xtream.Program)
            })
        }, "voice-game").start()
    }

    /** The game found, done as asked: on now, it's put on (or recorded); later, a reminder (or a recording) is set. */
    private fun doGame(kind: Int, ch: Xtream.Channel, p: Xtream.Program) {
        val c = context
        val now = System.currentTimeMillis()
        val on = p.start <= now && p.end > now
        val where = view.nameWithCountry(ch)
        AppLog.w("live: voice game → " + ch.num + " " + ch.name + (if (on) " (on now)" else " at " + p.start))
        if (kind == LiveVoiceCommand.RECORD_GAME) {
            if (on) {
                if (!LiveRecordings.recording(c, ch.id, p.start)) live.recordNow(item(LiveSchedule.RECORD, ch, p))
                notices.flash(Ui.tr("Gravando ", "Recording ") + p.title + Ui.tr(" até ", " until ") + Ui.time(p.end))
            } else {
                if (!LiveSchedule.has(c, LiveSchedule.RECORD, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.RECORD, ch, p))
                notices.flash(Ui.tr("Grava ", "Records ") + p.title + "  ·  " + LiveCatchup.comingDay(p.start, now) + " " + Ui.time(p.start) + "  ·  " + where)
            }
            view.guideShows.marksAt = 0
            return
        }
        if (on) {
            if (kind == LiveVoiceCommand.REMIND_GAME) {      // nothing to wait for: it's on
                notices.card(p.title, Ui.tr("Agora", "Now") + "  ·  " + where, Ui.tr("OK para assistir", "OK to watch"), Runnable { view.watchFromSearch(ch) })
            } else {
                view.watchFromSearch(ch)
            }
            return
        }
        val `when` = LiveCatchup.comingDay(p.start, now) + " " + Ui.time(p.start) + "  ·  " + where
        if (kind == LiveVoiceCommand.REMIND_GAME) {
            if (!LiveSchedule.has(c, LiveSchedule.REMIND, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.REMIND, ch, p))
            notices.flash(Ui.tr("Lembrete: ", "Reminder: ") + p.title + "  ·  " + `when`)
            view.guideShows.marksAt = 0
            return
        }
        notices.card(p.title, `when`, Ui.tr("OK para lembrar", "OK for a reminder"), Runnable {
            if (!LiveSchedule.has(c, LiveSchedule.REMIND, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.REMIND, ch, p))
            notices.flash(Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
            view.guideShows.marksAt = 0
        })
    }

    /** What's on tonight (tomorrow night, now) on your channels: favorites, then the ones watched lately. */
    private fun whatsOn(kind: Int) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val w = LiveVoiceCommand.window(kind, now, java.util.TimeZone.getDefault())
        val mine: MutableList<Xtream.Channel> = ArrayList()
        val ids: MutableSet<Int> = HashSet()
        if (!lineup!!.categories.isEmpty()) for (ch in lineup!!.categories[0].channels) if (ids.add(ch.id)) mine.add(ch)
        for (ch in view.history.channels) if (mine.size < 40 && ids.add(ch.id)) mine.add(ch)
        if (mine.isEmpty()) {
            notices.flash(Ui.tr("Ponha canais nos favoritos para ver o que passa neles", "Add favorites to see what's on them"))
            return
        }
        val have: MutableMap<Int, MutableList<Xtream.Program>> = java.util.HashMap()
        for (ch in mine) {
            val list = view.guideShows.programs(ch)
            if (list != null) have[ch.id] = ArrayList(list)
        }
        Thread({
            val follows = LiveFollow.all(app)
            val out: MutableList<Array<Any>> = ArrayList()
            for (ch in mine) {
                var list: List<Xtream.Program>? = have[ch.id]
                // Not browsed yet: the full guide first, as the guide itself reads it. Only the shows saved a channel at a
                // time were looked at, and with a full guide those are hardly ever there: "nothing in your guide".
                if (list.isNullOrEmpty() && LiveOptions.fullGuide(app)) list = XmltvStore.programs(app, ch.epg, w[0], w[1])
                if (list.isNullOrEmpty()) {
                    val g = Xtream.savedGuide(app, ch.id)
                    list = if (g == null) null else g.programs
                }
                if (list == null) continue
                var per = 0
                for (p in list) {
                    val `in` = if (kind == LiveVoiceCommand.NOW) p.start <= now && p.end > now else p.end > w[0] && p.start < w[1]
                    @Suppress("SENSELESS_COMPARISON")
                    if (!`in` || p.title == null || p.title.isEmpty()) continue
                    out.add(arrayOf(ch, p))
                    if (++per >= (if (kind == LiveVoiceCommand.NOW) 1 else 2)) break
                }
            }
            java.util.Collections.sort(out) { a, b ->
                val pa = a[1] as Xtream.Program
                val pb = b[1] as Xtream.Program
                val fa = followed(follows, pa.title)
                val fb = followed(follows, pb.title)
                if (fa != fb) (if (fa) -1 else 1)
                else java.lang.Long.compare(Math.max(pa.start, w[0]), Math.max(pb.start, w[0]))
            }
            val shown: List<Array<Any>> = if (out.size > 10) ArrayList(out.subList(0, 10)) else out
            view.post { showWhatsOn(kind, shown) }
        }, "voice-whats-on").start()
    }

    private fun showWhatsOn(kind: Int, shows: List<Array<Any>>) {
        val head = if (kind == LiveVoiceCommand.NOW) Ui.tr("Agora nos seus canais", "On now on your channels")
        else if (kind == LiveVoiceCommand.TOMORROW) Ui.tr("Amanhã à noite nos seus canais", "Tomorrow night on your channels")
        else Ui.tr("Hoje à noite nos seus canais", "Tonight on your channels")
        if (shows.isEmpty()) {
            notices.flash(Ui.tr("Nada no guia dos seus canais", "Nothing in your channels' guide"))
            return
        }
        val now = System.currentTimeMillis()
        val items = arrayOfNulls<String>(shows.size)
        for (i in 0 until shows.size) {
            val ch = shows[i][0] as Xtream.Channel
            val p = shows[i][1] as Xtream.Program
            val on = p.start <= now && p.end > now
            items[i] = (if (on) Ui.tr("Agora", "Now") else Ui.time(p.start)) + "   " + p.title + "  ·  " + view.nameWithCountry(ch)
        }
        view.overlay.hide()
        LiveSheet.menu(context)
            .setTitle(head)
            .setMessage(Ui.tr("OK assiste o que está passando ou lembra do que vem depois.", "OK watches what's on, or sets a reminder for what's later."))
            .asList()
            .setItems(items, android.content.DialogInterface.OnClickListener { _, which ->
                val ch = shows[which][0] as Xtream.Channel
                val p = shows[which][1] as Xtream.Program
                val at = System.currentTimeMillis()
                if (p.start <= at && p.end > at) {
                    view.watchFromSearch(ch)
                    return@OnClickListener
                }
                val c = context
                if (!LiveSchedule.has(c, LiveSchedule.REMIND, ch.id, p.start)) LiveSchedule.add(c, item(LiveSchedule.REMIND, ch, p))
                notices.flash(Ui.tr("Lembrete às ", "Reminder at ") + Ui.time(p.start))
                view.guideShows.marksAt = 0
            })
            .show()
    }

    /** The channel `q` names (its country's first when one was said; a favorite, then one watched lately), or null. */
    private fun voiceChannel(q: LiveVoice.Query): Xtream.Channel? {
        val favs: MutableSet<Int> = HashSet()
        val lately: MutableSet<Int> = HashSet()
        if (!lineup!!.categories.isEmpty()) for (ch in lineup!!.categories[0].channels) favs.add(ch.id)
        for (ch in view.history.channels) lately.add(ch.id)
        return LiveVoice.best(lineup!!.all(), q, java.util.function.Function { ch -> LiveCountry.of(ch, view.categoryCountry) },
            java.util.function.ToIntFunction { ch -> if (favs.contains(ch.id)) 20 else if (lately.contains(ch.id)) 10 else 0 })
    }

    /** The channel `words` names best (a number: that channel), or null when none matches all of them. */
    private fun bestChannel(words: String): Xtream.Channel? {
        val digitsOnly = words.replace(" ", "")
        if (digitsOnly.matches(Regex("\\d{1,5}"))) {
            val n = Integer.parseInt(digitsOnly)
            return view.byNumber(n)
        }
        val want = core(words)
        if (want.isEmpty()) return null
        val parts = want.jsplit(" ")
        val yours: MutableSet<Int> = HashSet()
        if (!lineup!!.categories.isEmpty()) for (ch in lineup!!.categories[0].channels) yours.add(ch.id)
        for (ch in view.history.channels) yours.add(ch.id)
        var best: Xtream.Channel? = null
        var bestScore = 0
        var bestLen = Int.MAX_VALUE
        for (ch in lineup!!.all()) {
            val name = core(ch.name)
            var score: Int
            if (name == want) score = 100
            else if (name.startsWith("$want ")) score = 80
            else {
                var all = true
                for (p in parts) if (!(" $name ").contains(" $p ")) all = false
                score = if (all) 60 else 0
            }
            if (score == 0) continue
            if (yours.contains(ch.id)) score += 15
            if (score > bestScore || score == bestScore && name.length < bestLen) {
                best = ch
                bestScore = score
                bestLen = name.length
            }
        }
        return best
    }
}
