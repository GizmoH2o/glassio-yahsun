package com.glasslauncher.tv.live

import android.app.Activity
import android.content.DialogInterface

/** A series' episodes as the provider has them: a season's list, how far each was watched, the other seasons at its top. */
internal object VodPicker {
    fun show(a: Activity, play: VodPlay, episodes: List<VodEpisode>, season: Int, cancel: () -> Unit = {}, picked: (VodEpisode) -> Unit) {
        val seasons = episodes.map { it.season }.distinct().sortedBy { if (it == 0) Int.MAX_VALUE else it }      // the specials last
        if (seasons.isEmpty()) return
        val now = if (season in seasons) season else seasons[0]
        val list = episodes.filter { it.season == now }.sortedBy { it.number }
        val places = VodPlaces.all(a)
        val others = if (seasons.size > 1) 1 else 0
        val labels = Array(list.size + others) { i ->
            if (i < others) Ui.tr("Outra temporada…", "Another season…")
            else VodPlay.label(list[i - others].season, list[i - others].number, list[i - others].title) + seen(places, play, list[i - others])
        }
        LiveSheet.menu(a)
            .setTitle(play.name)
            .setMessage(name(now))
            .setIcons(*Array(labels.size) { if (it < others) "list" else "play" })
            .setSingleChoiceItems(labels, list.indexOfFirst { it.season == play.season && it.number == play.episode }.let { if (it < 0) -1 else it + others },
                DialogInterface.OnClickListener { d, which ->
                    d.dismiss()
                    if (which >= others) picked(list[which - others])
                    else LiveSheet.menu(a).setTitle(play.name)
                        .setSingleChoiceItems(Array(seasons.size) { name(seasons[it]) }, seasons.indexOf(now), DialogInterface.OnClickListener { s, i ->
                            s.dismiss()
                            show(a, play, episodes, seasons[i], cancel, picked)
                        }).setOnCancelListener(DialogInterface.OnCancelListener { show(a, play, episodes, now, cancel, picked) })
                        .setIcons(*Array(seasons.size) { "series" }).asList().show()
                }).setOnCancelListener(DialogInterface.OnCancelListener { cancel() }).asList().show()
    }

    private fun seen(places: Map<String, VodPlaces.Place>, play: VodPlay, e: VodEpisode): String {
        val p = places[play.with(e).key()] ?: return ""
        return if (p.done || p.percent >= VodPlay.FINISHED) "  ·  " + Ui.tr("Visto", "Watched") else if (p.percent > 1) "  ·  " + p.percent + "%" else ""
    }

    fun name(season: Int): String = if (season == 0) Ui.tr("Especiais", "Specials") else Ui.tr("Temporada ", "Season ") + season
}
