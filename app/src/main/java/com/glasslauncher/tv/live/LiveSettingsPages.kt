package com.glasslauncher.tv.live

import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import java.util.Locale

/**
 * Settings' two pages of their own: the connection check (what the last 20 seconds and the week say, and what to
 * change) and the Guide page (how much of the list has a guide, whether it's on time, and what's missing).
 */
internal class LiveSettingsPages(
    private val live: Live,
    private val view: LiveView,
    private val cards: LiveSettingsHome,
    private val shift: Shift,
) {
    private val check: LiveCheck = LiveCheck(live, view)
    private val r = RectF()
    private val fit = TextPaint()
    private lateinit var title: Paint
    private lateinit var big: Paint
    private lateinit var label: Paint
    private lateinit var value: Paint
    private lateinit var small: Paint
    private lateinit var words: TextPaint
    private var k = 1f
    private var focus = 0
    /** What the check's suggestion replaced, for Undo; applied or not. */
    private var oldBuffer = 0
    private var oldFormat: String? = null
    private var applied = false
    /** The guide's numbers, worked out away from the screen: channels, those with a guide, those without. */
    @Volatile
    private var total = 0
    @Volatile
    private var have = 0
    @Volatile
    private var missing: List<String> = ArrayList()

    /** A guide offset of `dir` steps, in the settings. */
    fun interface Shift {
        fun by(dir: Int)
    }

    fun size(scale: Float) {
        k = scale
        title = Ui.text(Ui.displaySemibold, 62 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        big = Ui.text(Ui.displaySemibold, 74 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        label = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        value = Ui.text(Ui.medium, 28 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
        value.textAlign = Paint.Align.RIGHT
        small = Ui.text(Ui.medium, 26 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        words = TextPaint(Ui.text(Ui.regular, 28 * k, LiveTheme.pg(0xFFFFFFFF.toInt())))
    }

    /** The guide's numbers, off the main thread; the home screen's card reads them too. */
    fun countGuide() {
        val lineup = view.lineup() ?: return
        Thread({
            val guided = XmltvStore.guided(live)
            val all = lineup.all()
            val without = ArrayList<String>()
            val locked = LiveOptions.locked(live)      // never by name on this page, PIN or not
            locked.addAll(LiveOptions.adultIds(lineup.categories))
            val groups = HashMap<String, String>()
            for (g in lineup.categories) groups[g.id!!] = g.name!!
            var with = 0
            var expected = 0
            for (ch in ArrayList(all)) {
                if (ch.epg != null && guided.contains(ch.epg!!.lowercase(Locale.ROOT))) {
                    with++
                    expected++
                } else if (LiveGuideMatch.expectsGuide(groups[ch.category], ch.name)) {
                    expected++
                    if (!isIn(locked, ch)) without.add(view.numberAndName(ch, "  "))
                }
            }
            total = expected
            have = with
            missing = without
            view.postInvalidate()
        }, "settings-guide").start()
    }

    fun guideKnown(): Boolean {
        return total > 0 && have > 0
    }

    fun guidePercent(): Int {
        return LiveCheck.percent(have, total)
    }

    fun guideMissing(): Int {
        return total - have
    }

    // MARK: - Connection check

    fun openCheck() {
        focus = 0
        applied = false
        check.start()
    }

    fun closeCheck() {
        check.stop()
    }

    fun drawCheck(c: Canvas) {
        c.drawText(Ui.tr("Verificar a conexão", "Connection check"), 96 * k, 130 * k, title)
        val on = live.playing()
        val a = check.advice()
        val under = if (on == null) Ui.tr("Comece um canal primeiro: a verificação usa o que está passando.", "Start a channel first: the check uses what's playing.")
            else if (check.running()) Ui.tr("Testando em ", "Testing on ") + view.nameWithCountry(on) + "…  " + check.secondsDone() + " / " + LiveCheck.SECONDS + " s"
            else Ui.tr("Testado em ", "Tested on ") + view.nameWithCountry(on) + Ui.tr(" por 20 segundos. O canal continuou passando.", " for 20 seconds. The channel kept playing.")
        c.drawText(ellipsize(under, small, 1720 * k), 96 * k, 184 * k, small)
        if (on == null) return
        val rows = arrayOf(
            arrayOf(Ui.tr("Velocidade do canal", "Stream speed"), if (check.mbps() > 0) String.format(Locale.ROOT, "%.1f Mbps", check.mbps()) else "—"),
            arrayOf(Ui.tr("Menor reserva", "Lowest reserve"), String.format(Locale.ROOT, "%.1f s", check.lowest() / 1000f)),
            arrayOf(Ui.tr("Paradas agora", "Stops during the check"), check.stopsNow().toString()),
            arrayOf(Ui.tr("Paradas nesta semana", "Stops this week"), check.channelStops().toString() + Ui.tr(" aqui", " here") + "  ·  " + check.weekStops() + Ui.tr(" em todos os canais", " on all channels")),
            arrayOf(Ui.tr("Paradas evitadas nesta semana", "Stops avoided this week"), LiveHealth.bridgedWeek(live).toString()),
            arrayOf(Ui.tr("Sua internet", "Your internet"), when (check.net()) {
                LiveNet.FINE -> Ui.tr("Respondendo", "Answering")
                LiveNet.INTERNET -> Ui.tr("Sem internet", "No internet")
                LiveNet.NETWORK -> Ui.tr("Sem rede", "No network")
                else -> "—"
            } + (LiveHealth.homeWeek(live).let { if (it > 0) "  ·  " + it + (if (it == 1) Ui.tr(" queda na semana", " drop this week") else Ui.tr(" quedas na semana", " drops this week")) else "" })))
        var y = 236f
        for (row in rows) {
            r.set(96 * k, y * k, 1020 * k, (y + 112) * k)
            cards.card(c, r, false, 18f)
            c.drawText(row[0], r.left + 30 * k, r.centerY() + Ui.halfCap(label), label)
            c.drawText(row[1], r.right - 30 * k, r.centerY() + Ui.halfCap(value), value)
            y += 130
        }
        if (a == null) return
        r.set(1060 * k, 236 * k, 1824 * k, 1000 * k)
        cards.card(c, r, false, 26f)
        val x = r.left + 40 * k
        val width = r.width() - 80 * k
        val head = if (a.good) Ui.tr("Tudo certo", "All good") else Ui.tr("Sugerimos uma mudança", "We suggest a change")
        label.color = if (a.good) LiveSettingsHome.GOOD else LiveSettingsHome.WARN
        c.drawText(head, x, r.top + 66 * k, label)
        label.color = LiveTheme.pg(0xFFFFFFFF.toInt())
        val advised = if (a.good) Ui.tr("O sinal ficou estável. Nada a mudar.", "The stream stayed steady. There's nothing to change.")
            else if (LiveCheck.troubleNow(check.stopsNow(), check.lowest()))
                Ui.tr("O canal parou ou ficou com pouca reserva. Mais buffer ajuda, com uma espera um pouco maior ao trocar de canal.",
                    "The stream stopped or ran low on reserve. More buffer helps, with a slightly longer wait when you change channel.")
            else Ui.tr("O canal foi bem agora, mas parou muitas vezes nesta semana. Mais buffer ajuda, com uma espera um pouco maior ao trocar de canal.",
                "This channel played smoothly just now, but it has stopped often this week. More buffer helps, with a slightly longer wait when you change channel.")
        val whose = when (check.whose()) {
            LiveCheck.HOME_NOW -> Ui.tr("Sua internet não está respondendo: veja o roteador. Não é o provedor.", "Your internet isn't answering: check the router. It's not your provider.") + " "
            LiveCheck.HOME_OFTEN -> Ui.tr("Sua internet caiu várias vezes nesta semana: isso é da casa, não do provedor.", "Your internet dropped several times this week: that's at home, not your provider.") + " "
            LiveCheck.PROVIDER -> Ui.tr("Sua internet está respondendo: as paradas parecem ser do provedor.", "Your internet is answering: the stops look like your provider's.") + " "
            else -> ""
        }
        val text = whose + advised
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, words, Math.max(1, Math.round(width)))
            .setLineSpacing(0f, 1.15f).setMaxLines(8).setEllipsize(TextUtils.TruncateAt.END).build()
        c.save()
        c.translate(x, r.top + 96 * k)
        layout.draw(c)
        c.restore()
        var at = r.top + 110 * k + layout.height + 34 * k
        if (!a.good) {
            at = change(c, Ui.tr("Buffer", "Buffer"), bufferName(if (applied) oldBuffer else LiveOptions.buffer(live)), bufferName(a.buffer), x, r.right - 40 * k, at)
            if (a.format!! != oldOrNow()) at = change(c, Ui.tr("Formato", "Stream format"), formatName(oldOrNow()), formatName(a.format), x, r.right - 40 * k, at)
        }
        val by = r.bottom - 184 * k
        if (!a.good) {
            button(c, if (applied) Ui.tr("Feito. Desfazer", "Done. Undo") else Ui.tr("Usar estes", "Use these"), x, by, width, focus == 0)
            button(c, Ui.tr("Voltar", "Back"), x, by + 84 * k, width, focus == 1)
        } else {
            button(c, Ui.tr("Voltar", "Back"), x, by + 84 * k, width, true)
        }
    }

    private fun oldOrNow(): String? {
        return if (applied) oldFormat else LiveOptions.format(live)
    }

    private fun change(c: Canvas, name: String, from: String, to: String, left: Float, right: Float, y: Float): Float {
        c.drawText(name, left, y, label)
        c.drawText(if (from == to) to else "$from → $to", right, y, value)
        return y + 50 * k
    }

    private fun button(c: Canvas, text: String, x: Float, y: Float, width: Float, on: Boolean) {
        r.set(x, y, x + width, y + 72 * k)
        cards.card(c, r, on, if (LiveTheme.pills()) 36f else 16f)     // the design language: a pill (half its 72)
        label.color = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
        c.drawText(text, r.centerX() - label.measureText(text) / 2, r.centerY() + Ui.halfCap(label), label)
        label.color = LiveTheme.pg(0xFFFFFFFF.toInt())
    }

    /** ▲ ▼ between the buttons, OK presses; false: Back, on OK when nothing's left to do. */
    fun checkKey(code: Int, back: Runnable): Boolean {
        val a = check.advice()
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (a != null && !a.good) focus = if (code == KeyEvent.KEYCODE_DPAD_UP) 0 else 1
            view.invalidate()
            return true
        }
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (!ok || a == null) return true
        if (a.good || focus == 1) {
            back.run()
            return true
        }
        if (applied) {
            LiveOptions.setBuffer(live, oldBuffer)
            LiveOptions.setFormat(live, oldFormat)
        } else {
            oldBuffer = LiveOptions.buffer(live)
            oldFormat = LiveOptions.format(live)
            LiveOptions.setBuffer(live, a.buffer)
            LiveOptions.setFormat(live, a.format)
        }
        applied = !applied
        live.playbackChanged()
        view.invalidate()
        return true
    }

    // MARK: - Guide page

    fun openGuide() {
        focus = UPDATE
        countGuide()
    }

    fun drawGuide(c: Canvas) {
        c.drawText(Ui.tr("Guia", "Guide"), 96 * k, 130 * k, title)
        r.set(96 * k, 170 * k, 700 * k, 470 * k)
        cards.card(c, r, false, 24f)
        val known = guideKnown()
        c.drawText(if (known) guidePercent().toString() + "%" else "—", r.left + 32 * k, r.top + 104 * k, big)
        c.drawText(if (known) Ui.tr("dos seus canais de TV têm guia", "of your TV channels have a guide")
            else Ui.tr("Ligue o guia completo para ver", "Turn on the full guide to see this"), r.left + 32 * k, r.top + 156 * k, small)
        val bar = r.left + 32 * k
        val barW = r.width() - 64 * k
        val barY = r.top + 200 * k
        cards.card(c, bar(bar, barY, barW), false, 4f)
        if (known) {
            r.set(bar, barY, bar + barW * guidePercent() / 100f, barY + 12 * k)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = LiveSettingsHome.GOOD
            c.drawRoundRect(r, 6 * k, 6 * k, p)
        }
        val at = XmltvStore.updatedAt(live)
        r.set(96 * k, 490 * k, 700 * k, 760 * k)
        cards.card(c, r, false, 24f)
        val left = r.left + 32 * k
        val right = r.right - 32 * k
        val y = r.top + 66 * k
        line(c, Ui.tr("Atualizado", "Last update"), if (at == 0L) Ui.tr("Ainda não", "Not yet") else Ui.time(at), left, right, y)
        line(c, Ui.tr("Programas", "Shows"), XmltvStore.count(live).toString(), left, right, y + 64 * k)
        line(c, Ui.tr("Dias à frente", "Days ahead"), LiveOptions.daysAhead(live).toString(), left, right, y + 128 * k)
        val now = onNow()
        r.set(96 * k, 780 * k, 700 * k, 1000 * k)
        cards.card(c, r, false, 24f)
        c.drawText(Ui.tr("O guia está na hora certa?", "Is the guide on time?"), r.left + 32 * k, r.top + 60 * k, label)
        c.drawText(ellipsize(Ui.tr("Passando agora: ", "On now: ") + now, small, r.width() - 64 * k), r.left + 32 * k, r.top + 112 * k, small)
        c.drawText(Ui.tr("Se não for isso, ajuste abaixo.", "If that's wrong, move the guide."), r.left + 32 * k, r.top + 160 * k, small)
        val names = arrayOf(if (XmltvStore.running()) Ui.tr("Atualizando…", "Updating…") else Ui.tr("Atualizar agora", "Update now"),
            Ui.tr("Ajustar o horário do guia", "Guide time offset"),
            Ui.tr("Canais sem guia", "Channels without a guide"),
            Ui.tr("Esconder canais sem guia", "Hide channels with no guide"))
        val values = arrayOf("", "◀  " + LiveOptions.shiftName(LiveOptions.guideShiftMinutes(live)) + "  ▶",
            if (known) guideMissing().toString() else "—", if (LiveOptions.hideNoGuide(live)) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off"))
        for (i in 0 until ROWS) {
            val top = (170 + i * 112).toFloat()
            r.set(740 * k, top * k, 1824 * k, (top + 96) * k)
            val on = i == focus
            cards.card(c, r, on, 16f)
            label.color = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
            value.color = if (on) LiveTheme.ink else LiveTheme.pg(0xFFFFFFFF.toInt())
            c.drawText(names[i], r.left + 30 * k, r.centerY() + Ui.halfCap(label), label)
            c.drawText(values[i], r.right - 30 * k, r.centerY() + Ui.halfCap(value), value)
        }
        label.color = LiveTheme.pg(0xFFFFFFFF.toInt())
        value.color = LiveTheme.pg(0xFFFFFFFF.toInt())
        if (XmltvStore.running()) view.postInvalidateDelayed(500)
    }

    private fun bar(x: Float, y: Float, width: Float): RectF {
        r.set(x, y, x + width, y + 12 * k)
        return r
    }

    private fun line(c: Canvas, name: String, text: String, left: Float, right: Float, y: Float) {
        c.drawText(name, left, y, label)
        c.drawText(text, right, y, value)
    }

    private fun onNow(): String? {
        val p = view.playingShow()
        return if (p == null) "—" else p.title
    }

    /** ▲ ▼ between the rows, ◀ ▶ the offset, OK presses. */
    fun guideKey(code: Int) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> focus = Math.max(0, focus - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> focus = Math.min(ROWS - 1, focus + 1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
                if (focus == OFFSET) shift.by(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> press()
            else -> {}
        }
        view.invalidate()
    }

    private fun press() {
        if (focus == UPDATE) {
            if (!LiveOptions.fullGuide(live)) view.notices.flash(Ui.tr("Primeiro ligue o guia completo.", "Turn on the full guide first."))
            else if (!XmltvStore.running()) live.updateGuide(true)
        } else if (focus == OFFSET) {
            shift.by(1)
        } else if (focus == MISSING) {
            val list = missing
            if (list.isEmpty()) return
            LiveSheet.menu(view.context).asList().setTitle(Ui.tr("Canais sem guia", "Channels without a guide"))
                .setItems(list.subList(0, Math.min(300, list.size)).toTypedArray(), DialogInterface.OnClickListener { _, _ -> })
                .show()
        } else {
            LiveOptions.setHideNoGuide(live, !LiveOptions.hideNoGuide(live))
            live.relist()
        }
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    companion object {
        private const val UPDATE = 0
        private const val OFFSET = 1
        private const val MISSING = 2
        private const val HIDE = 3
        private const val ROWS = 4

        private fun isIn(categories: Set<String>, ch: Xtream.Channel): Boolean {
            if (categories.contains(ch.category)) return true
            if (ch.sources != null) for (s in ch.sources) if (categories.contains(s.category)) return true
            return false
        }

        private fun bufferName(b: Int): String {
            return if (b == LiveOptions.EXTRA) Ui.tr("Extra grande", "Extra large") else if (b == LiveOptions.LARGE) Ui.tr("Grande", "Large") else Ui.tr("Normal", "Normal")
        }

        private fun formatName(f: String?): String {
            return if (LiveOptions.HLS == f) "HLS" else if (LiveOptions.TS == f) "TS" else Ui.tr("Automático", "Auto")
        }
    }
}
