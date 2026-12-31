package com.glasslauncher.tv.live

import android.content.Context
import org.json.JSONException
import org.json.JSONObject

/**
 * A look and how Live TV behaves, switched on together. Its four lines (the look, the guide, the player, the sound) can
 * each be left as they are; what it changed is kept, and one press puts all of it back.
 */
internal class LiveSetup private constructor(
    @JvmField val id: String, @JvmField val look: Int,
    /** By [GUIDE], [PLAYER] and [SOUND]: the settings each line sets (LiveOptions' own names; "!…": a file that turns one off). */
    private val sets: Array<Map<String, Any?>>) {

    fun name(): String = when (id) {
        "everyday" -> Ui.tr("Todo dia", "Everyday")
        "match" -> Ui.tr("Dia de jogo", "Match day")
        "news" -> Ui.tr("Redação", "News desk")
        "film" -> Ui.tr("Noite de filme", "Film night")
        "late" -> Ui.tr("Tarde da noite", "Late at night")
        "hop" -> Ui.tr("Troca rápida", "Channel hopping")
        "kids" -> Ui.tr("Crianças", "Children")
        else -> Ui.tr("Fácil de ler", "Easy to read")
    }

    fun about(): String = when (id) {
        "everyday" -> Ui.tr("Como vem de fábrica: calmo e igual ao Início.", "How it comes: calm, and it matches Home.")
        "match" -> Ui.tr("O placar à frente, e um caminho de volta a cada gol.", "Scores up front, and a way back to every goal.")
        "news" -> Ui.tr("Mais canais de uma vez, e um player que sai logo da frente.", "More channels at once, and a player that's soon out of the way.")
        "film" -> Ui.tr("A imagem, e quase nada por cima dela.", "The picture, and almost nothing over it.")
        "late" -> Ui.tr("Quente e fraco, e sem sustos entre os canais.", "Warm and dim, and no jolts between channels.")
        "hop" -> Ui.tr("Rápido: o próximo canal abre antes de você pedir.", "Fast: the next channel is on before you ask.")
        "kids" -> Ui.tr("Grande, redondo e simples.", "Big, round and simple.")
        else -> Ui.tr("As maiores palavras, o maior contraste.", "The largest words, the strongest contrast.")
    }

    /** What line `line` does, in a few words. */
    fun words(line: Int): String {
        if (line == LOOK) return LiveTheme.styleName(look)
        val small = Ui.tr("Linhas pequenas: mais canais", "Small rows, more channels")
        val roomy = Ui.tr("Linhas espaçosas", "Roomy rows")
        val large = Ui.tr("Quatro linhas grandes", "Four large rows")
        val sent = Ui.tr("O som como o canal manda", "Sound as the channel sends it")
        val quiet = Ui.tr("Modo noturno: as partes altas mais baixas", "Night mode: loud parts lower")
        return when (id) {
            "everyday" -> arrayOf(roomy, Ui.tr("Os cinco botões, 6 segundos", "The five buttons, 6 seconds"), sent)
            "match" -> arrayOf(Ui.tr("Os jogos dos seus times num grupo só deles", "Your teams' matches in a group of their own"), Ui.tr("Detalhes da partida e momentos primeiro, placar ligado", "Match details and moments first, scores on"), Ui.tr("Avisos de gol dos outros jogos", "Goal alerts from other matches"))
            "news" -> arrayOf(small, Ui.tr("O player some depois de 4 segundos", "The player goes after 4 seconds"), Ui.tr("Legendas ligadas", "Captions on"))
            "film" -> arrayOf(Ui.tr("Linhas espaçosas, estreias marcadas", "Roomy rows, premieres marked"), Ui.tr("O player some depois de 4 segundos, sem selos", "The player goes after 4 seconds, no badges"), Ui.tr("Surround direto para a soundbar", "Surround straight to the soundbar"))
            "late" -> arrayOf(roomy, Ui.tr("Uma tela calma entre os canais", "A calm screen between channels"), quiet)
            "hop" -> arrayOf(Ui.tr("Linhas pequenas, a imagem do canal no guia", "Small rows, the channel's picture in the guide"), Ui.tr("Buffer pequeno, sem tela entre os canais", "Small buffer, no screen between channels"), sent)
            "kids" -> arrayOf(large, Ui.tr("Só legendas e som, sem selos", "Captions and sound only, no badges"), quiet)
            else -> arrayOf(large, Ui.tr("O player fica 15 segundos, sem selos", "The player stays 15 seconds, no badges"), Ui.tr("Legendas grandes numa caixa preta", "Large captions on a black box"))
        }[line - 1]
    }

    /** Those lines of it on (`lines`: a bit each), what they change kept first; one already on is undone before. The settings that changed. */
    fun use(c: Context, lines: Int): Set<String> {
        val undone = undo(c)
        val after = LinkedHashMap<String, Any?>()
        for (l in GUIDE..SOUND) if (lines and (1 shl l) != 0) after.putAll(sets[l - 1])
        val before = now(c, after.keys)
        val kept = LiveTheme.kept()
        if (lines and (1 shl LOOK) != 0) LiveTheme.choose(c, LiveTheme.DAY, look.toString())
        val changed = put(c, after)
        val o = JSONObject().put("id", id).put("lines", lines).put("before", json(before)).put("after", json(after))
        if (lines and (1 shl LOOK) != 0) o.put("theme", kept).put("theme2", LiveTheme.kept())
        LiveOptions.putRaw(c, mapOf(KEPT to o.toString()))
        return undone + changed
    }

    companion object {
        const val LOOK = 0
        const val GUIDE = 1
        const val PLAYER = 2
        const val SOUND = 3
        const val ALL_LINES = 15
        private const val KEPT = "setup"

        private fun s(id: String, look: Int, guide: Map<String, Any?>, player: Map<String, Any?>, sound: Map<String, Any?>) = LiveSetup(id, look, arrayOf(guide, player, sound))

        private fun buttons(vararg b: Int) = b.fold(0) { a, x -> a or (1 shl x) }

        @JvmField val ALL: List<LiveSetup> = listOf(
            s("everyday", LiveTheme.CINEMA, mapOf("guideSize" to LiveOptions.ROWS_MEDIUM), mapOf("playerButtons" to null, "playerOrder" to null, "playerStays" to null, "streamBadges" to null, "changeScreen" to null, "buffer" to null),
                mapOf("nightSound" to false)),
            s("match", LiveTheme.SCOREBOARD, mapOf("smartChannels" to true, "smartFollowing" to true), mapOf("matchCentre" to true, "!live-scores-off" to true, "playerButtons" to null, "playerOrder" to LiveOverlay.MATCH.toString() + "," + LiveOverlay.MOMENTS),
                mapOf("!live-goals-off" to true, "closeGames" to true)),
            s("news", LiveTheme.BROADCAST, mapOf("guideSize" to LiveOptions.ROWS_SMALL), mapOf("playerStays" to 4), mapOf("subtitles" to true)),
            s("film", LiveTheme.NETFLIX, mapOf("guideSize" to LiveOptions.ROWS_MEDIUM, "premieres" to true), mapOf("playerStays" to 4, "streamBadges" to LiveOptions.BADGES_OFF), mapOf("passthrough" to true, "nightSound" to false)),
            s("late", LiveTheme.CANDLE, mapOf("guideSize" to LiveOptions.ROWS_MEDIUM), mapOf("changeScreen" to true), mapOf("nightSound" to true)),
            s("hop", LiveTheme.SLING, mapOf("guideSize" to LiveOptions.ROWS_SMALL, "channelPreview" to true), mapOf("buffer" to LiveOptions.SMALL, "changeScreen" to false, "playerStays" to 4), mapOf("nightSound" to false)),
            s("kids", LiveTheme.CRAYON, mapOf("guideSize" to LiveOptions.ROWS_LARGE), mapOf("playerButtons" to buttons(LiveOverlay.AUDIO), "streamBadges" to LiveOptions.BADGES_OFF), mapOf("nightSound" to true)),
            s("easy", LiveTheme.EASY, mapOf("guideSize" to LiveOptions.ROWS_LARGE), mapOf("playerStays" to 15, "streamBadges" to LiveOptions.BADGES_OFF),
                mapOf("subtitles" to true, "ccSize" to LiveOptions.CC_SIZES.size - 1, "ccStyle" to LiveOptions.CC_BOX, "ccColor" to 0)))

        /** The one on, and which of its lines; null: none (or it was undone). */
        fun on(c: Context): Pair<LiveSetup, Int>? {
            val o = saved(c) ?: return null
            val s = ALL.firstOrNull { it.id == o.optString("id") } ?: return null
            return s to o.optInt("lines", ALL_LINES)
        }

        /** What the setup on changed, back as it was; what was changed since by hand stays. The settings that changed. */
        fun undo(c: Context): Set<String> {
            val o = saved(c) ?: return emptySet()
            val back = back(map(o.optJSONObject("before")), map(o.optJSONObject("after")), now(c, map(o.optJSONObject("after")).keys))
            val changed = put(c, back)
            val was = o.optString("theme")
            if (was.isNotEmpty() && o.optString("theme2") == LiveTheme.kept()) LiveTheme.putBack(c, was)
            forget(c)
            return changed
        }

        fun forget(c: Context) = LiveOptions.putRaw(c, mapOf(KEPT to null))

        /** Of what a setup changed (`before` to `after`), what to put back with things as they are `now`: only what's still as it left it. Pure. */
        fun back(before: Map<String, Any?>, after: Map<String, Any?>, now: Map<String, Any?>): Map<String, Any?> = before.filter { (k, _) -> now[k] == after[k] }

        private fun saved(c: Context): JSONObject? = try {
            (LiveOptions.raw(c, listOf(KEPT))[KEPT] as? String)?.let { JSONObject(it) }
        } catch (e: JSONException) { null }

        private fun now(c: Context, keys: Collection<String>): Map<String, Any?> =
            LiveOptions.raw(c, keys.filter { it[0] != '!' }) + keys.filter { it[0] == '!' }.associateWith { !LiveOptions.offFile(c, it.substring(1)) }

        private fun put(c: Context, values: Map<String, Any?>): Set<String> {
            val was = now(c, values.keys)
            LiveOptions.putRaw(c, values.filterKeys { it[0] != '!' })
            for ((k, v) in values) if (k[0] == '!') LiveOptions.setOffFile(c, k.substring(1), v != true)
            return values.filter { (k, v) -> was[k] != v }.keys
        }

        private fun json(m: Map<String, Any?>): JSONObject = JSONObject().also { for ((k, v) in m) it.put(k, v ?: JSONObject.NULL) }

        private fun map(o: JSONObject?): Map<String, Any?> = if (o == null) emptyMap() else o.keys().asSequence().associateWith { k -> o.get(k).let { if (it === JSONObject.NULL) null else it } }
    }
}
