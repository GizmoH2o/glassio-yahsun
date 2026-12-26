package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.RectF
import android.text.InputType
import android.view.KeyEvent
import android.widget.EditText
import com.glasslauncher.tv.live.LiveView.Companion.ok

/** Signing in: the server, username and password (or a link, or a portal), typed on the TV. */
internal class LiveSignIn(view: LiveView) : LivePart(view) {
    companion object {
        /** The focus grows this much (the tvOS focus), with a shadow below it. */
        private const val GROW = 0.035f

        private fun kindName(kind: String): String {
            return if (kind == Xtream.M3U) Ui.tr("Link M3U", "M3U link") else if (kind == Xtream.MAG) Ui.tr("Portal MAG", "MAG portal") else "Xtream Codes"
        }

        /** Grows `rect` by `by` (a fraction) around its center: the tvOS focus. */
        private fun grow(rect: RectF, by: Float) {
            val dx = rect.width() * by / 2
            val dy = rect.height() * by / 2
            rect.inset(-dx, -dy)
        }
    }

    // Signing in: the rows (0 server, 1 username, 2 password, 3 the button), what was typed, the focus's row.
    var field = 0
    var server = ""
    var user = ""
    var pass = ""
    /** The sign-in's kind of playlist (Xtream.XTREAM, M3U, MAG): its fields follow. */
    var signKind = Xtream.XTREAM
    val sField = Spring.select()

    /** Dark in the light look too: its words are the player's white ones, and were gone on a white page. */
    fun drawSignIn(c: Canvas) {
        LiveTheme.overVideo { page(c) }
        view.labelOn.color = LiveTheme.ink      // (shared with other pages: back to the look's own)
        view.numberOn.color = Ui.alpha(LiveTheme.ink, 0.8f)
        view.glow.color = LiveTheme.tile
    }

    private fun page(c: Canvas) {
        LiveTheme.background(c, w, h, 1f)
        val x = (if (LiveTheme.ownSizes()) LiveTheme.edge() else 160f) * k
        Symbols.draw(context, c, "live_tv", x + 60 * k, 360 * k, 120 * k, Ui.alpha(LiveTheme.text, 0.92f))
        c.drawText(Ui.tr("TV ao vivo", "Live TV"), x, 500 * k, view.bigTitle)
        c.drawText(Ui.tr("Entre com os dados do seu provedor de IPTV:", "Sign in with your IPTV provider's details:"), x, 556 * k, view.small)
        c.drawText(Ui.tr("Xtream Codes, um link M3U ou um portal MAG.", "Xtream Codes, an M3U link or a MAG portal."), x, 592 * k, view.small)
        c.drawText(Ui.tr("Eles ficam só nesta TV.", "They stay on this TV only."), x, 628 * k, view.small)
        val names = fieldNames()
        val fields = names.size
        val rows = fields + 2
        val labels = arrayOfNulls<String>(fields + 1)
        val values = arrayOfNulls<String>(fields + 1)
        labels[0] = Ui.tr("Tipo de lista", "Playlist type")
        values[0] = kindName(signKind)
        val typed = arrayOf(server, user, pass)
        for (i in 0 until fields) {
            labels[i + 1] = names[i]
            val secret = signKind == Xtream.XTREAM && i == 2
            values[i + 1] = if (typed[i].isEmpty()) (if (optional(i)) Ui.tr("Opcional", "Optional") else "—") else if (secret) "••••••••" else typed[i]
        }
        val left = 1000 * k
        val right = LiveTheme.right() * k
        val top = 300 * k
        val step = 82 * k
        val rowH = 72 * k
        val row = LiveTheme.rowRound(k, 18f)
        val button = LiveTheme.button(rowH, 18 * k)      // Sign in: a pill, as every button
        // Every row on faint glass (Glassio's rows), the button a little brighter, then the focus gliding over them.
        fill.shader = null
        for (i in 0 until rows) {
            r.set(left, top + i * step, right, top + i * step + rowH)
            fill.color = if (i == rows - 1) 0x24FFFFFF else 0x0FFFFFFF
            val round = if (i == rows - 1) button else row
            c.drawRoundRect(r, round, round, fill)
        }
        val fy = top + sField.value * step
        view.focusRect.set(left, fy, right, fy + rowH)
        grow(view.focusRect, GROW / 2)
        view.glow.color = LiveTheme.tile      // the focus in the theme's color, its text in the style's ink
        val near = Ui.clamp(sField.value - (rows - 2))      // on its way to the button, its corners grow to the pill's
        val round = row + (LiveTheme.button(view.focusRect.height(), 18 * k) - row) * near
        SoftShadow.draw(c, view.focusRect, round, 26 * k, 10 * k, 0x80000000.toInt())
        c.drawRoundRect(view.focusRect, round, round, view.glow)
        view.labelOn.color = LiveTheme.ink
        view.numberOn.color = Ui.alpha(LiveTheme.ink, 0.8f)
        for (pass in 0 until 2) {
            c.save()
            if (pass == 1) c.clipRect(view.focusRect)
            else c.clipOutRect(view.focusRect)      // under the focus only the bold text (no double text)
            for (i in 0 until rows) {
                val y = top + i * step
                r.set(left, y, right, y + rowH)
                val p = if (pass == 1) view.labelOn else view.label
                val base = r.centerY() + Ui.halfCap(p)
                if (i == rows - 1) {
                    val s = Ui.tr("Entrar", "Sign in")
                    c.drawText(s, r.centerX() - p.measureText(s) / 2, base, p)
                    continue
                }
                c.drawText(labels[i]!!, r.left + 30 * k, base, p)
                val v = if (pass == 1) view.numberOn else view.number
                val value = view.ellipsize(values[i], v, 480 * k)
                c.drawText(value, r.right - 30 * k - v.measureText(value), base, v)
            }
            c.restore()
        }
        view.drawStatusAt(c, left + 30 * k, top + rows * step + 46 * k)
    }

    /** The fields for the sign-in's kind of playlist. */
    private fun fieldNames(): Array<String> {
        if (signKind == Xtream.M3U) return arrayOf(Ui.tr("Link da lista", "Playlist link"), Ui.tr("Link do guia", "Guide link"))
        if (signKind == Xtream.MAG) return arrayOf(Ui.tr("Endereço do portal", "Portal address"), Ui.tr("Endereço MAC", "MAC address"))
        return arrayOf(Ui.tr("Servidor", "Server"), Ui.tr("Usuário", "Username"), Ui.tr("Senha", "Password"))
    }

    /** M3U's guide link may stay empty (the list's own, or none). */
    private fun optional(field: Int): Boolean {
        return signKind == Xtream.M3U && field == 1
    }

    /** The kinds of playlist to pick from, each saying what it asks for. */
    private fun chooseKind() {
        val kinds = arrayOf(Xtream.XTREAM, Xtream.M3U, Xtream.MAG)
        val labels = arrayOfNulls<String>(kinds.size)
        for (i in 0 until kinds.size) labels[i] = kindName(kinds[i])
        val details = arrayOf<String?>(Ui.tr("Servidor, usuário e senha", "Server, username and password"),
            Ui.tr("Um link .m3u ou .m3u8", "An .m3u or .m3u8 link"),
            Ui.tr("O portal e o MAC registrado", "The portal and the MAC it knows"))
        LiveChooser.showWords(context, Ui.tr("Tipo de lista", "Playlist type"), labels, details,
            java.util.Arrays.asList(*kinds).indexOf(signKind), false, LiveChooser.Picked { i ->
                if (kinds[i] == signKind) return@Picked
                signKind = kinds[i]
                server = ""
                user = ""
                pass = ""
                if (signKind == Xtream.MAG) user = "00:1A:79:"      // MAG boxes' own prefix, to finish typing
                view.status = ""
                field = 1
                sField.target = field.toFloat()
                invalidate()
            })
    }

    fun signInKey(code: Int) {
        val last = fieldNames().size + 1     // the type, the fields, then Sign in
        if (code == KeyEvent.KEYCODE_DPAD_UP) field = Math.max(0, field - 1)
        else if (code == KeyEvent.KEYCODE_DPAD_DOWN) field = Math.min(last, field + 1)
        else if (ok(code)) {
            if (field == last) live.signIn(signKind, server, user, pass)
            else if (field == 0) chooseKind()
            else ask(field - 1)
        }
        sField.target = field.toFloat()
    }

    /** Types a field with the TV's keyboard. */
    private fun ask(which: Int) {
        val input = EditText(context)
        input.setSingleLine(true)
        val m3u = signKind == Xtream.M3U
        val mag = signKind == Xtream.MAG
        if (which == 0) {
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            input.hint = if (m3u) "http://provider.tv/playlist.m3u" else if (mag) "http://portal.tv:8080/c/" else "http://provider.tv:8080"
            input.setText(server)
        } else if (which == 1) {
            input.inputType = InputType.TYPE_CLASS_TEXT or (if (m3u) InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
            if (m3u) input.hint = "http://provider.tv/guide.xml"
            if (mag) input.hint = "00:1A:79:12:34:56"
            input.setText(user)
            input.setSelection(input.text.length)
        } else {
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        LiveTextEntry.show(context, fieldNames()[which], null, input, java.util.function.Consumer { text -> typed(which, text) })
    }

    private fun typed(which: Int, text: String) {
        if (which == 0) server = text.jtrim()
        else if (which == 1) user = text.jtrim()
        else pass = text
        field = Math.min(fieldNames().size + 1, which + 2)
        sField.target = field.toFloat()
        view.status = ""
        invalidate()
    }
}
