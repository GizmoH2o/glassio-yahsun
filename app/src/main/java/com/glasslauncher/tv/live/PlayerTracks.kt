package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.KeyEvent
import androidx.media3.common.C

/**
 * The live player's Captions and sound: one small panel over its buttons, the captions at the left and the sound at the
 * right, a tick at what's on. ◀ ▶ ▲ ▼ move, OK picks with the panel still there, Back closes it. How the captions look is
 * in the menu at the right.
 */
internal class PlayerTracks(private val view: LiveView, private val live: Live) {
    /** A line of it: `side` said after it; without `press`, only said. */
    private class Item(@JvmField val text: String, @JvmField val side: String, @JvmField val chosen: Boolean, @JvmField val press: (() -> Unit)?)

    private var cols: List<List<Item>> = listOf(emptyList(), emptyList())
    private var col = 0
    private val at = IntArray(2)
    private val first = IntArray(2)
    private var opened = false
    private var readAt = 0L
    private val enter = Spring.enter()
    private val fx = Spring.select()
    private val fy = Spring.select()
    private var k = 1f
    private lateinit var look: PlayerLook
    private lateinit var head: Paint
    private lateinit var text: Paint
    private lateinit var side: Paint
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    fun size(scale: Float, look: PlayerLook) {
        k = scale
        this.look = look
        head = Ui.text(Ui.semibold, 26 * k, look.soft)
        text = Ui.text(Ui.semibold, 28 * k, look.ink)
        side = Ui.text(Ui.medium, 26 * k, look.ink)
    }

    fun open(): Boolean = opened

    /** How far it's there, 0..1. */
    fun share(): Float = Ui.clamp(enter.value)

    fun show() {
        read()
        for (i in 0..1) {
            at[i] = cols[i].indexOfFirst { it.chosen && it.press != null }
            if (at[i] < 0) at[i] = cols[i].indexOfFirst { it.press != null }
            first[i] = LiveRail.window(maxOf(0, at[i]), cols[i].size, ROWS, 0)
        }
        col = if (at[0] >= 0) 0 else 1
        opened = true
        enter.target = 1f
        aim(true)
        LiveSpeech.say(view, LiveSpeech.join(LiveOverlay.barName(LiveOverlay.AUDIO), said()))
    }

    fun close() {
        opened = false
        enter.target = 0f
    }

    fun step(dt: Float): Boolean = enter.step(dt) or fx.step(dt) or fy.step(dt)

    /** Its top, for what's over the video. */
    fun top(): Float = BOTTOM - height()

    private fun rows(): Int = maxOf(1, minOf(ROWS, maxOf(cols[0].size, cols[1].size)))
    private fun height(): Float = HEAD + rows() * ROW + FOOT

    private fun said(): String = cols[col].getOrNull(at[col])?.let { LiveSpeech.join(it.text, it.side, if (it.chosen) Ui.tr("Ligado", "On") else "") } ?: ""

    private fun onOff(on: Boolean) = if (on) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")

    private fun read() {
        readAt = SystemClock.uptimeMillis()
        val c = view.context
        val wait = if (live.tracksKnown()) null else Ui.tr("Aparece quando o canal tocar", "Shown once the channel plays")
        fun tracks(type: Int): List<Item> {
            val now = live.selectedTrack(type)
            return live.trackNames(type).mapIndexed { i, n -> Item(n.substringBefore(" · "), n.substringAfter(" · ", ""), i == now) { live.selectTrack(type, i) } }
        }
        val words = ArrayList<Item>()
        val subs = tracks(C.TRACK_TYPE_TEXT)
        if (subs.isEmpty()) words.add(Item(wait ?: Ui.tr("Sem legendas neste canal", "No subtitles on this channel"), "", false, null))
        else {
            words.add(Item(Ui.tr("Desligadas", "Off"), "", subs.none { it.chosen }) { live.selectTrack(C.TRACK_TYPE_TEXT, -1) })
            words.addAll(subs)
        }
        words.add(Item(Ui.tr("Como elas aparecem", "How they look"), "›", false) {
            close()
            view.menus.setting(LiveMenus.CAPTIONS)
        })
        val sound = ArrayList<Item>()
        sound.addAll(tracks(C.TRACK_TYPE_AUDIO).ifEmpty { listOf(Item(wait ?: Ui.tr("Nada para escolher neste canal", "Nothing to choose on this channel"), "", false, null)) })
        // Its hours (Settings) keep it on: that's said, and isn't for changing then.
        val night = LiveOptions.nightSound(c)
        if (NightMode.now(c)) sound.add(Item(Ui.tr("Modo noturno", "Night mode"), Ui.tr("Ligado agora, pelo horário dele", "On now, by its hours"), false, null))
        else sound.add(Item(Ui.tr("Modo noturno", "Night mode"), onOff(night), false) { live.setNightSound(!night) })
        val keep = LiveOptions.keepChannelTracks(c)
        sound.add(Item(Ui.tr("Lembrar neste canal", "Remember for this channel"), onOff(keep), false) { LiveOptions.setKeepChannelTracks(c, !keep) })
        cols = listOf(words, sound)
        for (i in 0..1) if (at[i] >= cols[i].size) at[i] = cols[i].indexOfLast { it.press != null }
    }

    private fun aim(snap: Boolean) {
        fx.target = col.toFloat()
        fy.target = (at[col] - first[col]).toFloat()
        if (snap) {
            fx.snap(fx.target)
            fy.snap(fy.target)
        }
    }

    fun key(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val dir = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                var to = at[col] + dir
                while (to in cols[col].indices && cols[col][to].press == null) to += dir
                if (to !in cols[col].indices) return true
                at[col] = to
                first[col] = LiveRail.window(to, cols[col].size, ROWS, first[col])
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val to = if (code == KeyEvent.KEYCODE_DPAD_LEFT) 0 else 1
                if (to == col || at[to] < 0) return true
                col = to
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                cols[col].getOrNull(at[col])?.press?.invoke()
                readAt = 0      // what it says, again (the track comes a moment later: again each second)
            }
            else -> return false
        }
        aim(false)
        if (readAt == 0L) read()
        LiveSpeech.say(view, said())
        view.invalidate()
        return true
    }

    fun draw(c: Canvas) {
        val a = share()
        if (a <= 0.004f) return
        if (SystemClock.uptimeMillis() - readAt > 700) read()
        val left = LiveTheme.edge() * k
        val w = WIDE * k
        val top = top() * k
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, top - 90 * k, left + w + 120 * k, c.height.toFloat(), Math.round(255 * a)) else c.save()
        c.translate(0f, (1 - a) * 30 * k)
        r.set(left, top, left + w, BOTTOM * k)
        val round = LiveTheme.sheetRound(k, 28f)
        SoftShadow.draw(c, r, round, 40 * k, 16 * k, 0x80000000.toInt())
        fill.color = look.sheet
        c.drawRoundRect(r, round, round, fill)
        if (look.sheetEdge != 0) look.outline(c, r, round, look.sheetEdge, 1.5f * k)
        val inner = (WIDE - 3 * PAD) / 2
        fun x(i: Float) = left + (PAD + i * (inner + PAD)) * k
        val list = top + HEAD * k
        val rr = LiveTheme.panelRound(18 * k)
        if (at[col] >= 0) {
            r.set(x(fx.value), list + fy.value * ROW * k, x(fx.value) + inner * k, list + (fy.value + 1) * ROW * k)
            fill.color = look.focus
            c.drawRoundRect(r, rr, rr, fill)
        }
        for (i in 0..1) {
            val x0 = x(i.toFloat()) + 24 * k
            val room = (inner - 48) * k
            c.drawText(if (i == 0) Ui.tr("Legendas", "Captions") else Ui.tr("Som", "Sound"), x0, top + 56 * k, head)
            for (n in first[i] until minOf(cols[i].size, first[i] + ROWS)) {
                val one = cols[i][n]
                val on = i == col && n == at[i]
                val mid = list + (n - first[i] + 0.5f) * ROW * k
                val ink = if (on) look.focusInk else if (one.press == null) look.soft else look.ink
                text.color = ink
                side.color = ink
                val base = mid + Ui.halfCap(text)
                val tick = if (one.chosen) 46 * k else 0f
                val sw = if (one.side.isEmpty()) 0f else minOf(room * 0.55f, side.measureText(one.side))
                Marquee.line(c, one.text, x0, base, room - tick - (if (sw > 0) sw + 20 * k else 0f), text, k, on)
                if (sw > 0) Marquee.line(c, one.side, x0 + room - tick - sw, base, sw, side, k, on)
                if (one.chosen) Symbols.draw(view.context, c, "check", x0 + room - 15 * k, mid, 30 * k, ink)
            }
        }
        c.restoreToCount(save)
    }

    private companion object {
        const val WIDE = 1080f
        const val PAD = 28f
        const val HEAD = 84f
        const val ROW = 70f
        const val FOOT = 28f
        const val ROWS = 6
        /** Clear of the buttons. */
        const val BOTTOM = 938f
    }
}
