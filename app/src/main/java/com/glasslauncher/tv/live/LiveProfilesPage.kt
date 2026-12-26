package com.glasslauncher.tv.live

import android.content.Context
import android.content.DialogInterface
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import kotlin.math.abs

/**
 * Who's watching? (Apple TV's, Netflix's): each profile a colored circle with its initial and name, a Kids one marked,
 * then Add profile. OK switches (leaving a Kids profile asks for the parental PIN); held OK (or Menu) renames or
 * removes one; Back closes.
 */
internal class LiveProfilesPage(c: Context, private val view: LiveView, private val live: Live) : LiveDialog(c) {
    private lateinit var profiles: List<LiveProfiles.Profile>
    private var focus = 0
    private var okDown = false
    private var okHeld = false
    private val page: Page = Page(c)

    init {
        reload()
        val active = LiveProfiles.active(c).id
        for (i in profiles.indices) if (profiles[i].id.equals(active)) focus = i
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(page)
        val w = window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(0))
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        page.isFocusable = true
        page.requestFocus()
        LiveSpeech.say(page, Ui.tr("Quem está assistindo?", "Who's watching?"))
    }

    private fun reload() {
        profiles = LiveProfiles.all(context)
        focus = Math.max(0, Math.min(focus, profiles.size))
        page.invalidate()
    }

    // MARK: - Keys

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!down && !e.isCanceled) dismiss()
            return true
        }
        if (code == KeyEvent.KEYCODE_HOME) return super.dispatchKeyEvent(e)
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (down) {     // OK acts when let go; held, the profile's choices
                if (e.repeatCount == 0) {
                    okDown = true
                    okHeld = false
                } else if (okDown && !okHeld) {
                    okHeld = true
                    choices()
                }
            } else {
                if (okDown && !okHeld && !e.isCanceled) pick()
                okDown = false
                okHeld = false
            }
            return true
        }
        if (!down) return true
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> focus = Math.max(0, focus - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> focus = Math.min(profiles.size, focus + 1)
            KeyEvent.KEYCODE_MENU -> choices()
            else -> {}
        }
        LiveSpeech.say(page, if (focus < profiles.size) profiles[focus].name else Ui.tr("Adicionar perfil", "Add profile"))
        page.invalidate()
        return true
    }

    /** OK: that profile watches (from Kids, after the PIN); on Add profile, a new one. */
    private fun pick() {
        if (focus >= profiles.size) {
            add()
            return
        }
        val to = profiles[focus]
        val c = context
        val now = LiveProfiles.active(c)
        if (to.id.equals(now.id)) {
            dismiss()
            return
        }
        val go = Runnable {
            dismiss()
            live.switchProfile(to.id)
            view.notices.flash(Ui.tr("Assistindo como ", "Watching as ") + to.name)
        }
        if (now.kids && LiveOptions.hasPin(c)) view.askPin(go, null)       // Kids can't leave on its own
        else go.run()
    }

    /** Add profile: an ordinary one or a Kids one, then its name. */
    private fun add() {
        LiveSheet.menu(context)
            .setTitle(Ui.tr("Adicionar perfil", "Add profile"))
            .setIcons("person", "kids")
            .setItems(arrayOf<CharSequence>(Ui.tr("Perfil", "Profile"), Ui.tr("Perfil infantil", "Kids profile")),
                DialogInterface.OnClickListener { _, which -> askName(null, which == 1) })
            .show()
    }

    /** The name, typed (a new profile when `p` is null, else `p` renamed). */
    private fun askName(p: LiveProfiles.Profile?, kids: Boolean) {
        val c = context
        val start = if (p != null) p.name else if (kids) Ui.tr("Crianças", "Kids") else ""
        LiveNamePad.ask(c, if (p != null) Ui.tr("Renomear", "Rename") else Ui.tr("Nome do perfil", "Profile name"), start) { typed ->
            val name = if (typed.isEmpty()) (if (kids) Ui.tr("Crianças", "Kids") else Ui.tr("Perfil ", "Profile ") + (profiles.size + 1)) else typed
            if (p != null) {
                LiveProfiles.rename(c, p.id, name)
            } else {
                LiveProfiles.add(c, name, kids)
                focus = profiles.size
                // A Kids profile is only shut with a PIN: set one now when there's none.
                if (kids && !LiveOptions.hasPin(c)) {
                    view.askNewPin { view.notices.flash(Ui.tr("PIN pronto: sair do perfil infantil pede ele", "PIN set: leaving the Kids profile asks for it")) }
                }
            }
            reload()
        }
    }

    /** Held OK on a profile: rename it, or remove it (not the one watching). */
    private fun choices() {
        if (focus >= profiles.size) return
        val p = profiles[focus]
        val c = context
        val watching = p.id.equals(LiveProfiles.active(c).id)
        val items: Array<CharSequence> = if (watching) arrayOf(Ui.tr("Renomear", "Rename")) else arrayOf(Ui.tr("Renomear", "Rename"), Ui.tr("Remover", "Remove"))
        LiveSheet.menu(c)
            .setTitle(p.name)
            .setMessage(if (watching) Ui.tr("Assistindo agora", "Watching now") else "")
            .setIcons("edit", "delete")
            .setItems(items, DialogInterface.OnClickListener { _, which ->
                if (which == 0) {
                    askName(p, p.kids)
                } else {
                    LiveProfiles.remove(c, p.id!!)
                    view.notices.flash(Ui.tr("Perfil removido", "Profile removed"))
                    reload()
                }
            })
            .show()
    }

    // MARK: - Drawing

    /** The page, drawn by hand (1920 × 1080 space, k = width / 1920). */
    private inner class Page(c: Context) : View(c) {
        private val fit = TextPaint()
        private val appear = Spring.enter()
        private val at = Spring.select()
        private val lifted = RectF()
        private var fill: Paint? = null
        private lateinit var ring: Paint
        private lateinit var titleP: Paint
        private lateinit var initial: Paint
        private lateinit var nameP: Paint
        private lateinit var nameOn: Paint
        private lateinit var pill: Paint
        private lateinit var hintP: Paint
        private var k = 0f
        private var last = 0L

        init {
            appear.target = 1f
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            k = w / 1920f
            fill = Paint(Paint.ANTI_ALIAS_FLAG)
            ring = Paint(Paint.ANTI_ALIAS_FLAG)
            ring.style = Paint.Style.STROKE
            ring.strokeWidth = 6 * k
            titleP = Ui.text(Ui.displaySemibold, 64 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            titleP.textAlign = Paint.Align.CENTER
            initial = Ui.text(Ui.displaySemibold, 92 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            initial.textAlign = Paint.Align.CENTER
            nameP = Ui.text(Ui.medium, 30 * k, LiveTheme.pg(0x99FFFFFF.toInt()))
            nameP.textAlign = Paint.Align.CENTER
            nameOn = Ui.text(Ui.semibold, 30 * k, LiveTheme.pg(0xFFF5F5F7.toInt()))
            nameOn.textAlign = Paint.Align.CENTER
            pill = Ui.badge(Ui.semibold, 18 * k, LiveTheme.pg(0xFFFFFFFF.toInt()))
            hintP = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(0x80FFFFFF.toInt()))
            hintP.textAlign = Paint.Align.CENTER
        }

        override fun onDraw(c: Canvas) {
            val fill = fill ?: return
            val up = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 1 / 60f else Math.min(0.05f, (up - last) / 1000f)
            last = up
            at.target = focus.toFloat()
            val moving = appear.step(dt) or at.step(dt)
            val a = Ui.clamp(appear.value)
            val w = width.toFloat()
            LiveTheme.background(c, width, height, a)
            c.save()
            c.translate(0f, (1 - a) * 40 * k)
            c.drawText(Ui.tr("Quem está assistindo?", "Who's watching?"), w / 2, 300 * k, titleP)
            val n = profiles.size + 1
            val total = n * D + (n - 1) * GAP
            val x0 = (1920 - total) / 2 + D / 2
            val active = LiveProfiles.active(context).id
            for (i in 0 until n) {
                val cx = (x0 + i * (D + GAP)) * k
                val cy = CY * k
                val on = Math.max(0f, 1 - abs(at.value - i))     // 1 on the focused one, gliding
                val r = (D / 2) * k * (1 + 0.1f * on)
                val add = i == profiles.size
                val p = if (add) null else profiles[i]
                fill.color = if (add) LiveTheme.surface or 0x05000000 else p!!.color
                // The Apple TV look: the one selected lifts with its shadow under it, no ring round it.
                val lift = LiveTheme.apple() && on > 0.01f
                if (lift) {
                    lifted.set(cx - r, cy - r, cx + r, cy + r)
                    SoftShadow.draw(c, lifted, r, 26 * k, 12 * k * on, Ui.alpha(0xA6000000.toInt(), on))
                }
                c.drawCircle(cx, cy, r, fill)
                if (add && lift) {      // see-through, its own shadow darkened it: it takes the focus' color, as every button
                    fill.color = Ui.alpha(LiveTheme.tile, on)
                    c.drawCircle(cx, cy, r, fill)
                }
                if (on > 0.01f && !lift) {
                    ring.color = Ui.alpha(LiveTheme.tile, on)     // the focus in the style's color
                    c.drawCircle(cx, cy, r + 10 * k, ring)
                }
                if (add) {
                    Symbols.draw(context, c, "add", cx, cy, 72 * k, if (lift && on > 0.5f) LiveTheme.ink else LiveTheme.pg(0xE6FFFFFF.toInt()))
                } else {
                    val letter = if (p!!.name!!.isEmpty()) "?" else p.name!!.substring(0, 1).uppercase(Ui.locale())
                    c.drawText(letter, cx, cy + Ui.halfCap(initial), initial)
                }
                val np = if (i == focus) nameOn else nameP
                val label = if (add) Ui.tr("Adicionar perfil", "Add profile") else p!!.name
                Marquee.line(c, label, cx, cy + r + 56 * k, (D + GAP - 10) * k, np, k, i == focus, this)
                var tagY = cy + r + 76 * k
                if (!add && p!!.kids) tagY = drawPill(c, Ui.tr("INFANTIL", "KIDS"), cx, tagY, 0xFFF2A100.toInt(), fill)
                if (!add && p!!.id.equals(active)) drawPill(c, Ui.tr("ASSISTINDO", "WATCHING"), cx, tagY, LiveTheme.pg(0x33FFFFFF), fill)
            }
            c.drawText(Ui.tr("Segure OK num perfil para renomear ou remover", "Hold OK on a profile to rename or remove it"),
                w / 2, 960 * k, hintP)
            c.restore()
            if (moving) postInvalidateOnAnimation() else last = 0
        }

        /** A small tag centered on cx, its top at y; returns where the next one goes. */
        private fun drawPill(c: Canvas, text: String, cx: Float, y: Float, color: Int, fill: Paint): Float {
            val tw = pill.measureText(text)
            val pw = tw + 22 * k
            val ph = 30 * k
            fill.color = color
            c.drawRoundRect(cx - pw / 2, y, cx + pw / 2, y + ph, 8 * k, 8 * k, fill)
            c.drawText(text, cx - tw / 2, y + ph / 2 + Ui.halfCap(pill), pill)
            return y + ph + 10 * k
        }

    }

    companion object {
        private const val D = 200f
        private const val GAP = 72f
        private const val CY = 540f
    }
}
