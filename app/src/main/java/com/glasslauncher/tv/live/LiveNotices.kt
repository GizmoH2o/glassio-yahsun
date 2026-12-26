package com.glasslauncher.tv.live

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import com.glasslauncher.tv.live.LiveView.Companion.WATCH
import com.glasslauncher.tv.live.LiveView.Companion.WHITE
import java.util.Locale

/** What comes up over the picture for a moment: a message, a goal or an alert, what plays next, a subscription ending. */
internal class LiveNotices(view: LiveView) : LivePart(view) {
    companion object {
        private const val UP_NEXT_S = 10

        private const val NOTICE_IN = 260L
        private const val NOTICE_HOLD = 2600L
        private const val NOTICE_OUT = 220L

        private fun easeOut(x: Float): Float { val v = Math.max(0f, Math.min(1f, x)); return 1 - (1 - v) * (1 - v) * (1 - v) }
        private fun easeIn(x: Float): Float { val v = Math.max(0f, Math.min(1f, x)); return v * v * v }

        private const val GOAL_MS = 6000L
        private const val GOAL_OFFER_MS = 10_000L
        /** The card's widest. */
        private const val GOAL_W = 760f
    }

    private var upNextCard: LiveSheet? = null
    private var upNextLeft = 0
    private var upNextPlay: Runnable? = null
    private var upNextTick: Runnable? = null

    /**
     * The card at the end of a past program or a recording: what's next, playing in UP_NEXT_S seconds (counting down),
     * or now; dismissed (Back, or the other button), `cancel` (the channel live).
     */
    fun upNext(title: String?, sub: String?, playLabel: String?, play: Runnable?, cancel: Runnable?) {
        dismissUpNext()
        upNextLeft = UP_NEXT_S
        upNextPlay = play
        val done = arrayOf<Runnable?>(null)
        upNextCard = LiveSheet.menu(context)
            .setTitle(Ui.tr("A seguir: ", "Up next: ") + title)
            .setMessage(upNextText(sub))
            .setIcons("play", "close")
            .setItems(arrayOf<String?>(playLabel, Ui.tr("Agora não", "Not now")), android.content.DialogInterface.OnClickListener { _, which ->
                val r = if (which == 0) upNextPlay else cancel
                dismissUpNext()
                r!!.run()
            })
            .setOnCancelListener(android.content.DialogInterface.OnCancelListener {     // Back: no
                dismissUpNext()
                cancel!!.run()
            })
            .create()
        upNextCard!!.show()
        upNextTick = Runnable {
            if (upNextCard == null) return@Runnable
            if (--upNextLeft <= 0) {
                val r = upNextPlay
                dismissUpNext()
                r!!.run()
                return@Runnable
            }
            upNextCard!!.setMessage(upNextText(sub))
            view.postDelayed(upNextTick, 1000)
        }
        view.postDelayed(upNextTick, 1000)
    }

    private fun upNextText(sub: String?): String {
        return sub + "  ·  " + Ui.tr("Começa em ", "Plays in ") + upNextLeft + " s"
    }

    fun dismissUpNext() {
        if (upNextTick != null) view.removeCallbacks(upNextTick)
        upNextTick = null
        if (upNextCard != null) {
            upNextCard!!.setOnCancelListener(null)
            upNextCard!!.dismiss()
        }
        upNextCard = null
    }

    /** A message for two seconds. */
    fun flash(message: String?) {
        // As Glassio's notice: a pill at the top that slides down, then goes (not a box in the middle of the picture).
        notice = message ?: ""
        noticeAt = android.os.SystemClock.uptimeMillis()
        noticeTop = if (view.mode == LiveView.WATCH && view.overlay.tall()) 84f else 168f     // over the name of a channel that's loading
        if (!notice.isEmpty()) LiveSpeech.say(view, notice)
        invalidate()
    }

    /** Whether a message is up. */
    fun showing(): Boolean = notice.isNotEmpty() && android.os.SystemClock.uptimeMillis() - noticeAt <= NOTICE_IN + NOTICE_HOLD + NOTICE_OUT

    private var notice = ""
    private var noticeAt: Long = 0
    private var noticeTop = 168f
    private val noticeFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noticeRim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noticeText = Paint(Paint.ANTI_ALIAS_FLAG)
    private val noticeBox = RectF()

    /** The flash message, as Glassio's notice (its look, place and motion). True while it's moving or up. */
    fun drawNotice(c: Canvas): Boolean {
        if (notice.isEmpty()) return false
        val t = android.os.SystemClock.uptimeMillis() - noticeAt
        if (t > NOTICE_IN + NOTICE_HOLD + NOTICE_OUT) { notice = ""; return false }
        val a = if (t < NOTICE_IN) easeOut(t / NOTICE_IN.toFloat())
        else if (t < NOTICE_IN + NOTICE_HOLD) 1f else 1f - easeIn((t - NOTICE_IN - NOTICE_HOLD) / NOTICE_OUT.toFloat())
        noticeText.typeface = Ui.medium
        noticeText.textSize = Ui.step(26 * k)
        noticeText.color = 0xFFFFFFFF.toInt()
        val s = view.ellipsize(notice, noticeText, 1200 * k)
        val tw = noticeText.measureText(s)
        val padX = 44 * k
        val hh = 26 * k * 0.72f + 44 * k
        val top = noticeTop * k - (1f - a) * 44 * k
        noticeBox.set(w / 2f - tw / 2 - padX, top, w / 2f + tw / 2 + padX, top + hh)
        val alpha = Math.round(255 * a)
        noticeFill.color = 0xFF232327.toInt()
        noticeFill.alpha = alpha
        c.drawRoundRect(noticeBox, hh / 2, hh / 2, noticeFill)
        noticeRim.style = Paint.Style.STROKE
        noticeRim.strokeWidth = 1.2f * k
        noticeRim.color = 0x1AFFFFFF
        noticeRim.alpha = Math.round(0x1A * a)
        c.drawRoundRect(noticeBox, hh / 2, hh / 2, noticeRim)
        noticeText.alpha = alpha
        c.drawText(s, w / 2f - tw / 2, noticeBox.centerY() + Ui.halfCap(noticeText), noticeText)
        return true
    }

    // MARK: - Subscription

    /** The subscription ends within a week: a card says so (once a day). */
    fun subscriptionEnding(a: Xtream.Account) {
        val now = System.currentTimeMillis()
        val left = a.expires - now
        if (a.expires <= 0 || left > 7 * 24 * 3600_000L) return
        val p = context.getSharedPreferences("live-ui", android.content.Context.MODE_PRIVATE)
        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT).format(java.util.Date(now))
        if (today == p.getString("subscriptionWarned", "")) return
        p.edit().putString("subscriptionWarned", today).apply()
        val days = Math.max(0L, left / (24 * 3600_000L))
        val `when` = java.text.SimpleDateFormat("EEE d MMM", Ui.locale()).format(java.util.Date(a.expires))
        LiveSheet.menu(context)
            .setTitle(if (left <= 0) Ui.tr("Sua assinatura de IPTV acabou", "Your IPTV subscription has ended")
            else Ui.tr("Sua assinatura de IPTV acaba em ", "Your IPTV subscription ends in ") + (if (days <= 0) Ui.tr("menos de um dia", "under a day")
            else days.toString() + (if (days == 1L) Ui.tr(" dia", " day") else Ui.tr(" dias", " days"))))
            .setMessage(`when` + "  ·  " + Ui.tr("Renove com o seu provedor para continuar assistindo.", "Renew with your provider to keep watching."))
            .setIcons("check")
            .setItems(arrayOf<String?>("OK"), android.content.DialogInterface.OnClickListener { _, _ -> })
            .show()
    }

    private var goalTeam: String? = ""
    private var goalLine: String? = ""
    var goalAt: Long = 0
    private var goalBig: Paint? = null
    private var goalSmall: Paint? = null
    /** What OK does while the card's up (going to the match, skipping a break), and its line; null for nothing. */
    var goalAct: Runnable? = null
    var goalOffer: String? = null
    /** OK went to the card: its release isn't anything else's press. */
    var goalPressed = false

    /** A goal in a followed team's match (Goal alerts): a card at the top right for a few seconds. */
    fun goal(team: String?, line: String?) {
        card(Ui.tr("GOL!  ", "GOAL!  ") + team, line)
    }

    /** A card at the top right for a few seconds: a goal, a recording that failed. */
    fun card(head: String?, line: String?) {
        card(head, line, null)
    }

    /** The same; with `to`, it stays longer and OK goes to that channel. */
    fun card(head: String?, line: String?, to: Xtream.Channel?) {
        card(head, line, if (to == null) null else Ui.tr("OK para assistir", "OK to watch") + "  ·  " + view.nameWithCountry(to), if (to == null) null else Runnable { view.tune(to) })
    }

    /** A card whose OK does `act` (said by `offer`) while it's up, for longer than a plain one. */
    fun card(head: String?, line: String?, offer: String?, act: Runnable?) {
        goalTeam = head
        goalLine = line
        goalOffer = if (act == null) null else offer
        goalAct = act
        goalAt = SystemClock.uptimeMillis()
        LiveSpeech.say(view, head + ", " + line + (if (goalOffer == null) "" else ", " + goalOffer))
        invalidate()
    }

    private fun goalMs(): Long {
        return if (goalAct != null) GOAL_OFFER_MS else GOAL_MS
    }

    /** Whether the card's up offering something, with nothing else on screen to take OK. */
    fun offering(): Boolean {
        return goalAct != null && goalAt != 0L && SystemClock.uptimeMillis() - goalAt <= goalMs() && view.mode == WATCH && !view.overlay.visible()
    }

    /** The goal card, sliding in and out; true while it's on screen. */
    fun drawGoal(c: Canvas, up: Long): Boolean {
        val t = up - goalAt
        val length = goalMs()
        if (goalAt == 0L || t > length) return false
        if (goalBig == null || goalBig!!.textSize != 40 * k) {
            goalBig = Ui.text(Ui.displaySemibold, 40 * k, LiveTheme.pg(WHITE))
            goalSmall = Ui.text(Ui.medium, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        }
        val a = Ui.clamp(Math.min(t / 300f, (length - t) / 400f))
        val head = goalTeam
        var offer = goalOffer
        var cw = Math.max(goalBig!!.measureText(head!!), goalSmall!!.measureText(goalLine!!)) + 80 * k
        cw = Math.min(cw, w - 96 * k)
        if (offer != null) {
            cw = Math.min(GOAL_W * k, Math.max(cw, goalSmall!!.measureText(offer) + 80 * k))
            offer = TextUtils.ellipsize(offer, TextPaint(goalSmall), cw - 80 * k, TextUtils.TruncateAt.END).toString()
        }
        val right = w - 48 * k + (1 - a) * 60 * k
        val top = 48 * k
        r.set(right - cw, top, right, top + (if (offer != null) 190 else 140) * k)
        val save = c.saveLayerAlpha(r.left - 2, r.top - 2, r.right + 2, r.bottom + 2, Math.round(255 * a))
        fill.shader = null
        // Glassio: its dark glass, but solid: it sits on the info bar's clock, which showed through it.
        fill.color = LiveTheme.sheet() or 0xFF000000.toInt()
        c.drawRoundRect(r, LiveTheme.rowRound(k, 24f), LiveTheme.rowRound(k, 24f), fill)
        fill.color = LiveTheme.accent
        c.drawRoundRect(r.left + 18 * k, r.top + 26 * k, r.left + 24 * k, r.bottom - 26 * k, 3 * k, 3 * k, fill)
        // Longer than the card: they scroll across it.
        Marquee.line(c, head, r.left + 44 * k, r.top + 62 * k, cw - 72 * k, goalBig!!, k, true)
        Marquee.line(c, goalLine!!, r.left + 44 * k, r.top + 108 * k, cw - 72 * k, goalSmall!!, k, true)
        if (offer != null) c.drawText(offer, r.left + 44 * k, r.top + 156 * k, goalSmall!!)
        c.restoreToCount(save)
        return true
    }
}
