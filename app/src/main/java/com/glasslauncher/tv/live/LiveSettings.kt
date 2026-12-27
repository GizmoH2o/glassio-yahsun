package com.glasslauncher.tv.live

import android.content.Context
import android.content.ContextWrapper
import android.content.DialogInterface
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.InputType
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.SparseArray
import android.view.KeyEvent
import android.widget.EditText
import android.widget.ImageView
import java.io.File
import java.io.IOException
import java.io.UnsupportedEncodingException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.function.Consumer

/**
 * What Glassio's Settings opens in Live TV, drawn over the video like the channel list (LiveView hands it the screen):
 * the lists (categories hidden and locked, the favorites' order, the player's and the remote's buttons, what's set to
 * record), the designs, the connection check, and the settings that ask something. Each list has one white focus gliding between rows (the text under it turns dark), on springs.
 * Measurements in a 1920×1080 space (k = width / 1920).
 */
internal class LiveSettings(private val view: LiveView, private val live: Live) : LiveRows() {
    override val on = object : On {
        override val context: Context get() = view.context
        override fun favorites(): List<Xtream.Channel> = this@LiveSettings.favorites()
        override fun providerCategories(): List<Xtream.Category> = view.providerCategories()
        override fun flash(text: String?) = view.notices.flash(text)
        override fun invalidate() = view.invalidate()
        override fun postDelayed(r: Runnable, ms: Long) { view.postDelayed(r, ms) }
        override fun restyle() = view.restyle()
        override fun themeChanged() = view.themeChanged()
        override fun guideReplaced() = view.guideShows.guideReplaced()
        override fun historyChanged() = view.historyChanged()
        override fun sortChanged() = view.sortChanged()
        override fun captionsChanged() = view.subtitles.captionsChanged()
        override fun askNewPin(done: Runnable) = view.askNewPin(done)
        override fun askPin(ok: Runnable, cancel: Runnable?) = view.askPin(ok, cancel)
        override fun isUnlocked(): Boolean = live.isUnlocked()
        override fun unlock() = live.unlock()
        override fun playbackChanged() = live.playbackChanged()
        override fun relist() = live.relist()
        override fun logoSourceChanged() = live.logoSourceChanged()
        override fun updateGuide(now: Boolean) = live.updateGuide(now)
        override fun recreate() = live.recreate()
        override fun clearAudioLanguage() = live.clearAudioLanguage()
        override fun setSubtitlesOn(on: Boolean) = live.setSubtitlesOn(on)
    }

    companion object {
        // ONE: the setting opened, by itself (what it asks or says is over it); KEYS: the remote's buttons; the rest: lists.
        private const val ONE = 0
        private const val HIDDEN = 1
        private const val ORDER = 2
        private const val LOCKED = 3
        private const val SCHEDULE = 4
        private const val SEPARATE = 5
        private const val KEYS = 7
        private const val SERIES = 8
        private const val CHECK = 11
        private const val GUIDE_PAGE = 12
        private const val GALLERY = 13
        private const val BUTTONS = 14
        private const val HIDDEN_CHANNELS = 15
    }

    /** The section open (ROWS). */

    private var screen = ONE
    /** The setting opened. */
    private var one = -1
    private var focus = 0
    private var top = 0
    private val window = Path()
    private val windowBox = RectF()
    private lateinit var panelTitle: Paint
    private lateinit var panelText: TextPaint
    private var panelLayout: StaticLayout? = null
    private var panelShown: String? = null
    private val home = LiveSettingsCards()
    private val pages: LiveSettingsPages = LiveSettingsPages(live, view, home, LiveSettingsPages.Shift { dir ->
        val c = context()
        shiftGuide(c, LiveOptions.step(LiveOptions.GUIDE_SHIFTS, LiveOptions.guideShiftMinutes(c), dir))
    })
    private val gallery: LiveSettingsGallery = LiveSettingsGallery(view, home, object : LiveSettingsGallery.Host {
        override fun use(style: Int) {
            val c = context()
            LiveTheme.setStyle(c, style)
            restyled(c)
            view.invalidate()
        }

        override fun timeRow(row: Int) {
            choose(context(), if (row == 0) MORNING_ROW else if (row == 1) NIGHT_ROW else LATE_ROW)
        }

        override fun moreOptions() = back()      // they're where it was opened from
    })
    /** In the favorites' order: the focused one is picked up (↑ ↓ move it). */
    private var carrying = false
    private val row = Spring.select()
    private val scroll = Spring.scroll()

    private var k = 0f
    private var styleHint: TextPaint? = null
    private var styleHintLayout: StaticLayout? = null
    private var styleHintText: String? = null
    private var plainHint: TextPaint? = null
    private var plainHintLayout: StaticLayout? = null
    private var plainHintText: String? = null
    private lateinit var heading: Paint
    private lateinit var label: Paint
    private lateinit var labelOn: Paint
    private lateinit var value: Paint
    private lateinit var valueOn: Paint
    private lateinit var hint: Paint
    private lateinit var fill: Paint
    private lateinit var glow: Paint
    private lateinit var railLabel: Paint
    private lateinit var detailTitle: Paint
    private lateinit var previewLabel: Paint
    private lateinit var previewValue: Paint
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        stroke.style = Paint.Style.STROKE
    }

    private lateinit var detailText: TextPaint
    private val fit = TextPaint()
    private val r = RectF()
    private val focusRect = RectF()

    fun size(scale: Float) {
        k = scale
        home.size(scale)
        pages.size(scale)
        gallery.size(scale)
        frame()
        panelTitle = Ui.text(Ui.displaySemibold, 36 * k, LiveTheme.pg(WHITE))
        panelText = TextPaint(Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xF2FFFFFF.toInt())))
        panelLayout = null
        styleHint = null       // the style's lettering may have changed
        styleHintLayout = null
        plainHint = null
        plainHintLayout = null
        heading = Ui.text(Ui.displaySemibold, 44 * k, LiveTheme.pg(WHITE))
        label = Ui.text(Ui.medium, 28 * k, LiveTheme.pg(0xF2FFFFFF.toInt()))
        labelOn = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(WHITE))
        value = Ui.text(Ui.medium, 26 * k, LiveTheme.pg(0xBFFFFFFF.toInt()))
        value.textAlign = Paint.Align.RIGHT
        valueOn = Ui.text(Ui.semibold, 26 * k, LiveTheme.pg(0xEBFFFFFF.toInt()))
        valueOn.textAlign = Paint.Align.RIGHT
        hint = Ui.text(Ui.regular, 24 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        fill = Paint(Paint.ANTI_ALIAS_FLAG)
        glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.color = WHITE
        railLabel = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(WHITE))
        detailTitle = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(WHITE))
        detailText = TextPaint(Ui.text(Ui.regular, 29 * k, LiveTheme.pg(0xCCFFFFFF.toInt())))
        previewLabel = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        previewValue = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        previewValue.textAlign = Paint.Align.RIGHT
    }

    /** Opening: where it was left last time (its section, and inside one the row), else the first list's first row. */

    /** The gap in the background for the live window, where this screen has it. */
    private fun frame() {
        val box = if (screen == GALLERY) LiveSettingsGallery.BOX else floatArrayOf(WIN_X, WIN_Y, WIN_W, WIN_H)
        windowBox.set(box[0] * k, box[1] * k, (box[0] + box[2]) * k, (box[1] + box[3]) * k)
        window.reset()
        window.addRoundRect(windowBox, 20 * k, 20 * k, Path.Direction.CW)
    }

    fun step(dt: Float): Boolean {
        return row.step(dt) or scroll.step(dt)
    }

    // MARK: - The lists

    private fun count(): Int {
        return when (screen) {
            HIDDEN, LOCKED -> view.providerCategories().size
            BUTTONS -> LiveOverlay.BAR.size
            ORDER -> favorites().size
            SCHEDULE -> scheduled.size
            SERIES -> series.size
            SEPARATE -> separate.size
            HIDDEN_CHANNELS -> hiddenOnes.size
            KEYS -> LiveKeys.SLOTS.size
            else -> 0
        }
    }

    /** Reminders and recordings set for later (read when their list opens). */
    private var scheduled: MutableList<LiveSchedule.Item> = ArrayList()
    /** The schedule and series lists open on the recordings (else the reminders). */
    private var listRecordings = false

    /** The series (read when their list opens). */
    private var series: MutableList<LiveSeries.Rule> = ArrayList()
    /** The channels kept apart from their similar ones, {group, name} (read when their list opens). */
    private var separate: MutableList<Array<String>> = ArrayList()
    /** The channels hidden one by one (read when their list opens). */
    private var hiddenOnes: List<LiveOptions.HiddenChannel> = emptyList()

    private fun favorites(): MutableList<Xtream.Channel> {
        val l = view.lineup()
        return if (l == null || l.categories.isEmpty()) ArrayList() else l.categories[0].channels
    }

    private fun title(): String {
        return when (screen) {
            HIDDEN -> Ui.tr("Categorias ocultas", "Hidden categories")
            BUTTONS -> Ui.tr("Botões do player", "Player buttons")
            ORDER -> Ui.tr("Ordem dos favoritos", "Favorites order")
            LOCKED -> Ui.tr("Categorias bloqueadas", "Locked categories")
            SCHEDULE -> if (listRecordings) Ui.tr("Gravações marcadas", "Scheduled recordings") else Ui.tr("Lembretes marcados", "Reminders set")
            SERIES -> if (listRecordings) Ui.tr("Gravações de séries", "Series recordings") else Ui.tr("Lembretes de séries", "Series reminders")
            SEPARATE -> Ui.tr("Mantidos separados", "Kept separate")
            HIDDEN_CHANNELS -> Ui.tr("Canais ocultos", "Hidden channels")
            KEYS -> sectionName(KEYS_SECTION)
            else -> rowLabel(one)
        }
    }

    private fun label(i: Int): String? {
        if (screen == HIDDEN || screen == LOCKED) return view.providerCategories()[i].name
        if (screen == SCHEDULE) {
            val it = scheduled[i]
            return if (it.title.isEmpty()) view.nameWithCountry(it.ch) else it.title
        }
        if (screen == BUTTONS) return LiveOverlay.barName(LiveOptions.playerOrder(context())[i])
        if (screen == SEPARATE) return separate[i][1]
        if (screen == HIDDEN_CHANNELS) {
            val ch = view.lineup()?.find(hiddenOnes[i].ids[0])      // gone from the provider's list: its name as it was
            return if (ch == null) hiddenOnes[i].name else view.numberAndName(ch, "   ")
        }
        if (screen == SERIES) return series[i].title
        if (screen == ORDER) {
            val ch = favorites()[i]
            return view.numberAndName(ch, "   ")
        }
        if (screen == KEYS) return LiveKeys.slotName(LiveKeys.SLOTS[i])
        return ""
    }

    private fun value(i: Int): String {
        val c = context()
        if (screen == SCHEDULE) {
            val it = scheduled[i]
            val day = SimpleDateFormat("EEE d", Ui.locale())
            return (if (LiveSchedule.reminder(it)) Ui.tr("Lembrete", "Reminder") else Ui.tr("Gravação", "Recording")) +
                "  ·  " + day.format(Date(it.start)) + ", " + Ui.time(it.start) + "  ·  " + view.nameWithCountry(it.ch)
        }
        if (screen == BUTTONS) return if (carrying && i == focus) "▲ ▼" else if ((LiveOptions.playerButtons(c) and (1 shl LiveOptions.playerOrder(c)[i])) != 0) Ui.tr("Na barra", "On the bar") else Ui.tr("Nos menus", "In the menus")
        if (screen == SEPARATE) return Ui.tr("Separado", "Separate")
        if (screen == HIDDEN_CHANNELS) return Ui.tr("Oculto", "Hidden")
        if (screen == SERIES) {
            val r = series[i]
            return (if (r.kind!! == LiveSchedule.REMIND) Ui.tr("Lembrete", "Reminder") else Ui.tr("Gravação", "Recording")) +
                "  ·  " + (if (r.newOnly) Ui.tr("Episódios novos", "New episodes") else Ui.tr("Todos os episódios", "Every episode")) +
                "  ·  " + view.nameWithCountry(r.ch)
        }
        if (screen == HIDDEN) {
            return if (LiveOptions.hidden(c).contains(view.providerCategories()[i].id)) Ui.tr("Oculta", "Hidden") else Ui.tr("Visível", "Shown")
        }
        if (screen == LOCKED) {
            return if (LiveOptions.locked(c).contains(view.providerCategories()[i].id)) Ui.tr("Bloqueada", "Locked") else "—"
        }
        if (screen == ORDER) return if (carrying && i == focus) "▲ ▼" else (i + 1).toString()
        if (screen == KEYS) return LiveKeys.actionName(LiveKeys.action(c, LiveKeys.SLOTS[i]))
        return ""
    }

    // Some values read files (the schedule, what's followed): drawn every frame, they're kept a second, and dropped on
    // any key (a change shows at once).
    private val valueCache = SparseArray<String>()
    private var valueCacheAt: Long = 0

    private fun rowValue(id: Int): String {
        val now = SystemClock.uptimeMillis()
        if (now - valueCacheAt > 1000) {
            valueCache.clear()
            valueCacheAt = now
        }
        var v: String? = valueCache.get(id)
        if (v == null) {
            v = computeRowValue(id)
            valueCache.put(id, v)
        }
        return v
    }

    /** What the focused line does, beside the list. */
    private fun hint(): String {
        when (screen) {
            SCHEDULE -> return Ui.tr("OK cancela o que está em foco. Segure OK num programa do guia para marcar.",
                "OK cancels the one in focus. Hold OK on a show in the guide to set one.")
            SERIES -> return Ui.tr("OK para a série em foco (os episódios já marcados saem também).",
                "OK stops the series in focus (with its airings already set).")
            SEPARATE -> return Ui.tr("OK junta o canal em foco com os parecidos de novo.",
                "OK merges the one in focus with its similar channels again.")
            HIDDEN_CHANNELS -> return Ui.tr("OK mostra o canal em foco de novo.", "OK shows the one in focus again.")
            BUTTONS -> return if (carrying) Ui.tr("▲ ▼ movem o botão, OK solta.", "▲ ▼ move the button, OK puts it down.")
            else Ui.tr("OK põe o botão na barra ou nos menus; ▶ pega para mudar a ordem. Só aparecem os que servem para o canal.", "OK puts the button on the bar or in the menus; ▶ picks it up to move it. Only those that work on the channel show.")
            HIDDEN -> return Ui.tr("As ocultas saem da lista e do guia; os canais continuam em Todos os canais.",
                "Hidden ones leave the list and the guide, with their channels (Hide everywhere: search and All channels too).")
            LOCKED -> return Ui.tr("Os canais delas pedem o PIN, uma vez a cada vez que a TV ao vivo abre.",
                "Their channels ask for the PIN, once each time Live TV opens.")
            ORDER -> return if (carrying) Ui.tr("▲ ▼ movem o canal, OK solta.", "▲ ▼ move the channel, OK puts it down.")
            else Ui.tr("OK pega um canal. A fileira do Início segue esta ordem.", "OK picks a channel up. The home screen's row follows this order.")
            KEYS -> return Ui.tr("← → trocam o que o botão faz enquanto você assiste. Segurar é outro botão.",
                "← → change what the button does while you watch. Holding it is its own button.")
            else -> return hintRow(one)
        }
    }

    private fun lockAdult() {
        val c = context()
        val lock = Runnable {
            val found = adultCategories()
            for (cg in found) LiveOptions.setLocked(c, cg.id, true)
            view.notices.flash(found.size.toString() + Ui.tr(" categorias bloqueadas", " categories locked"))
            announce()
        }
        if (LiveOptions.hasPin(c)) lock.run()
        else view.askNewPin(lock)
    }

    // MARK: - Designs to keep and share (LiveDesigns)

    private fun myDesigns() {
        val c = context()
        val list = LiveDesigns.mine(c)
        if (list.isEmpty()) {
            view.notices.flash(Ui.tr("Nenhum ainda: guarde um com Guardar este design", "None yet: keep one with Save this design"))
            return
        }
        val names = arrayOfNulls<String>(list.size)
        for (i in names.indices) names[i] = list[i].name + "  ·  " + list[i].code
        LiveSheet.menu(c).setTitle(Ui.tr("Meus designs", "My designs")).setItems(names, DialogInterface.OnClickListener { d, i -> designMenu(i, list[i]) }).asList().show()
    }

    private fun designMenu(i: Int, d: LiveDesigns.Design) {
        val c = context()
        LiveSheet.menu(c).setTitle(d.name).setItems(arrayOf(Ui.tr("Usar", "Use"), Ui.tr("Compartilhar", "Share"), Ui.tr("Renomear", "Rename"),
            Ui.tr("Apagar", "Delete")), DialogInterface.OnClickListener { dlg, which ->
            if (which == 0) useDesign(d.code, d.name)
            else if (which == 1) shareDesign(d.name, d.code)
            else if (which == 2) LiveNamePad.ask(c, Ui.tr("Renomear", "Rename"), d.name, LiveNamePad.Done { name ->
                LiveDesigns.rename(c, i, name)
                view.invalidate()
            })
            else {
                LiveDesigns.remove(c, i)
                view.notices.flash(Ui.tr("Apagado: ", "Deleted: ") + d.name)
                view.invalidate()
            }
        }).show()
    }

    private fun useDesign(code: String, name: String) {
        val c = context()
        if (!LiveTheme.useCode(c, code)) return
        LiveTheme.applyFonts(c)
        view.restyle()
        view.notices.flash(name + Ui.tr(" está aplicado", " is on"))
        view.invalidate()
    }

    /** A design's QR code: its page on this TV's phone page when Phone remote is on, else its name and code as text. */
    private fun shareDesign(name: String, code: String) {
        val c = context()
        val glass = c.applicationContext.getSharedPreferences("glass", Context.MODE_PRIVATE)
        val ip = if (glass.getBoolean("phoneRemote", false)) com.glasslauncher.tv.net.Net.localIp() else null
        var text: String
        try {
            text = if (ip != null) "http://" + ip + ":9090/design?d=" + code + "&n=" + URLEncoder.encode(name, "UTF-8")
            else "Glassio Yahsun design \"" + name + "\": " + code
        } catch (e: UnsupportedEncodingException) {
            text = code
        }
        val qr = ImageView(c)
        qr.setImageBitmap(com.glasslauncher.tv.net.Net.qr(text, 480))
        val pad = Math.round(24 * c.resources.displayMetrics.density)
        qr.setPadding(pad, pad, pad, pad)
        LiveTheme.dialog(c).setTitle(name + "  ·  " + code.substring(0, 4) + " " + code.substring(4))
            .setMessage(if (ip != null) Ui.tr("Leia com o celular: abre a página do design.", "Scan it with your phone: it opens the design's page.")
            else Ui.tr("Leia com o celular, ou digite o código na outra TV.", "Scan it with your phone, or type the code on the other TV."))
            .setView(qr).setPositiveButton("OK", null).show()
    }

    private fun communityDesigns() {
        val c = context()
        if (!LiveOptions.communityDesigns(c)) {
            view.notices.flash(Ui.tr("Ligue Mostrar os designs da comunidade primeiro", "Turn on Show community designs first"))
            return
        }
        view.notices.flash(Ui.tr("Lendo os designs da comunidade…", "Reading the community designs…"))
        Thread({
            val list = LiveDesigns.community(c)
            view.post {
                if (list.isEmpty()) {
                    view.notices.flash(Ui.tr("Não deu para ler os designs da comunidade agora", "Couldn't read the community designs just now"))
                    return@post
                }
                val names = arrayOfNulls<String>(list.size)
                for (i in names.indices) {
                    val d = list[i]
                    names[i] = d.name + (if (d.author.isEmpty()) "" else "  ·  " + d.author)
                }
                LiveSheet.menu(c).setTitle(Ui.tr("Designs da comunidade", "Community designs")).setItems(names, DialogInterface.OnClickListener { dlg, i ->
                    val d = list[i]
                    LiveSheet.menu(c).setTitle(d.name).setItems(arrayOf(Ui.tr("Usar", "Use"), Ui.tr("Guardar em Meus designs", "Keep in My designs"),
                        Ui.tr("Compartilhar", "Share")), DialogInterface.OnClickListener { dlg2, which ->
                        if (which == 0) useDesign(d.code, d.name)
                        else if (which == 1) view.notices.flash(if (LiveDesigns.keep(c, d.name, d.code)) Ui.tr("Guardado em Meus designs", "Kept in My designs")
                        else Ui.tr("Meus designs está cheio (20): apague um", "My designs is full (20): delete one"))
                        else shareDesign(d.name, d.code)
                    }).show()
                }).asList().show()
            }
        }, "community-designs").start()
    }

    // MARK: - Drawing

    fun draw(c: Canvas, a: Float, w: Int, h: Int) {
        val save = if (a < 0.995f) c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), Math.round(255 * a)) else c.save()
        c.translate(-(1 - a) * 40 * k, 0f)
        val framed = screen != CHECK && screen != GUIDE_PAGE && screen != ONE
        c.save()       // the style's background, as see-through as set; in a section, around the live window
        if (framed) c.clipOutPath(window)
        c.save()
        c.translate(-90 * k, 0f)
        LiveTheme.background(c, Math.round(w + 180 * k), h, opacity / 100f)
        c.restore()
        fill.shader = null
        // (On Home's picture, already dark, only as much as the channel shows through.)
        fill.color = if (LiveTheme.lightPage()) 0xF5F2F2F5.toInt() else if (LiveTheme.hasGround()) Ui.alpha(0xB3000000.toInt(), 1 - opacity / 100f) else 0xB3000000.toInt()      // whatever's playing stays behind, dim enough to read over
        c.drawRect(-90 * k, 0f, w + 90 * k, h.toFloat(), fill)
        c.restore()
        if (screen == GALLERY) {
            drawGallery(c)
            c.restoreToCount(save)
            return
        }
        if (!framed) {
            if (screen == ONE) drawOne(c)
            else if (screen == CHECK) pages.drawCheck(c)
            else pages.drawGuide(c)
            c.restoreToCount(save)
            return
        }
        if (screen == KEYS) drawRemote(c)
        c.drawText(title(), left() * k, 118 * k, heading)
        val n = count()
        val rows = visibleRows()
        c.save()
        c.clipRect((left() - 20) * k, (TOP - 12) * k, (R + 20) * k, (TOP + rows * STEP) * k)
        if (LiveTheme.appleGlass() && n > 0) {       // on a glass panel of their own, moving with them
            rowRect(0f, r)
            val from = r.top
            rowRect((n - 1).toFloat(), r)
            r.set(r.left - 10 * k, from - 9 * k, r.right + 10 * k, r.bottom + 9 * k)
            LiveSettingsCards.glass(c, r, k, fill)
        }
        rowRect(row.value, focusRect)
        grow(focusRect)
        glow.color = LiveTheme.tile      // the focus in the theme's color, its text in the style's ink
        if (n > 0) {
            SoftShadow.draw(c, focusRect, LiveTheme.rowRound(k, 16f), 26 * k, 10 * k, 0x80000000.toInt())
            c.drawRoundRect(focusRect, LiveTheme.rowRound(k, 16f), LiveTheme.rowRound(k, 16f), glow)
        }
        labelOn.color = LiveTheme.ink
        valueOn.color = Ui.alpha(LiveTheme.ink, 0.92f)
        c.save()
        c.clipOutRect(focusRect)       // the plain text around the focus only: under it, just the bold (no double text)
        drawRows(c, n, false)
        c.restore()
        c.save()
        c.clipRect(focusRect)
        drawRows(c, n, true)
        c.restore()
        c.restore()
        drawPanel(c, n)
        c.restoreToCount(save)
        if (XmltvStore.running()) view.postInvalidateDelayed(500)   // the full guide's progress moves on
    }

    private fun drawGallery(c: Canvas) {
        if (live.playing() == null) {
            fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xFF000000.toInt()
            c.drawRoundRect(windowBox, 20 * k, 20 * k, fill)
        }
        val p = view.playingShow()
        val ch = live.playing()
        val show = if (p != null) p.title else if (ch != null) view.nameOf(ch) else Ui.tr("TV ao vivo", "Live TV")
        val sub = if (p == null) "" else Ui.time(p.start) + " – " + Ui.time(p.end)
        gallery.draw(c, windowBox, show, sub, arrayOf(rowValue(MORNING_ROW), rowValue(NIGHT_ROW), rowValue(LATE_ROW)))
    }

    /** The remote, the button being set lit, in the column's place. */
    private fun drawRemote(c: Canvas) {
        val cx = (RAIL_X + RAIL_R) / 2 * k
        val top = 96 * k
        r.set(cx - 150 * k, top, cx + 150 * k, 1000 * k)
        fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xF0000000.toInt()
        c.drawRoundRect(r, 70 * k, 70 * k, fill)
        fill.color = LiveTheme.pg(0x24FFFFFF)
        c.drawCircle(cx, top + 170 * k, 120 * k, fill)
        val slot = if (focus < LiveKeys.SLOTS.size) LiveKeys.SLOTS[focus].replace("long_", "") else ""
        remoteKey(c, "OK", "ok", cx, top + 170 * k, slot, 0)
        remoteKey(c, "▲", "up", cx, top + 88 * k, slot, 0)
        remoteKey(c, "▼", "down", cx, top + 252 * k, slot, 0)
        remoteKey(c, "◀", "left", cx - 82 * k, top + 170 * k, slot, 0)
        remoteKey(c, "▶", "right", cx + 82 * k, top + 170 * k, slot, 0)
        remoteKey(c, "≡", "menu", cx, top + 380 * k, slot, 0)
        remoteKey(c, "", "red", cx - 84 * k, top + 520 * k, slot, 0xFFE53935.toInt())
        remoteKey(c, "", "green", cx - 28 * k, top + 520 * k, slot, 0xFF43A047.toInt())
        remoteKey(c, "", "yellow", cx + 28 * k, top + 520 * k, slot, 0xFFFDD835.toInt())
        remoteKey(c, "", "blue", cx + 84 * k, top + 520 * k, slot, 0xFF1E88E5.toInt())
        hint.textAlign = Paint.Align.CENTER
        val held = focus < LiveKeys.SLOTS.size && LiveKeys.SLOTS[focus].startsWith("long_")
        c.drawText(if (held) Ui.tr("Segurando", "Held") else Ui.tr("Apertando", "Pressed"), cx, top + 640 * k, hint)
        c.drawText(Ui.tr("Aperte Menu ou uma cor", "Press Menu or a colour"), cx, top + 700 * k, hint)
        c.drawText(Ui.tr("para ir até ele", "to go to it"), cx, top + 736 * k, hint)
        hint.textAlign = Paint.Align.LEFT
    }

    private fun remoteKey(c: Canvas, mark: String, id: String, x: Float, y: Float, slot: String, color: Int) {
        val on = id == slot
        val rad = (if (color != 0) 22 else 34) * k
        if (on) {
            fill.color = LiveTheme.tile
            c.drawCircle(x, y, rad + 8 * k, fill)
        }
        fill.color = if (color != 0) color else if (on) LiveTheme.tile else 0xFF3A3A40.toInt()
        c.drawCircle(x, y, rad, fill)
        if (mark.isEmpty()) return
        labelOn.color = if (on) LiveTheme.ink else LiveTheme.pg(WHITE)
        c.drawText(mark, x - labelOn.measureText(mark) / 2, y + Ui.halfCap(labelOn), labelOn)
    }

    /** At the right of a section: the live window (a sample of the captions on it), the focused row's name and what it does. */
    private fun drawPanel(c: Canvas, n: Int) {
        if (live.playing() == null) {
            fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xFF000000.toInt()
            c.drawRoundRect(windowBox, 20 * k, 20 * k, fill)
        }
        val x = WIN_X * k
        val y = (WIN_Y + WIN_H + 62) * k
        val width = WIN_W * k
        if (n > 0) Marquee.line(c, label(focus), x, y, width, panelTitle, k)
        val text = if (n == 0) Ui.tr("Nada aqui ainda.", "Nothing here yet.") else hint()
        if (panelLayout == null || text != panelShown) {
            panelShown = text
            panelLayout = StaticLayout.Builder.obtain(text, 0, text.length, panelText, Math.max(1, Math.round(width)))
                .setLineSpacing(0f, 1.14f).setMaxLines(7).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        val pl = panelLayout!!
        c.save()
        c.translate(x, y + 26 * k)
        pl.draw(c)
        c.restore()
    }

    private fun drawRows(c: Canvas, n: Int, ink: Boolean) {
        val rows = visibleRows()
        val first = Math.max(0, Math.floor(scroll.value.toDouble()).toInt())
        val last = Math.min(n, first + rows + 2)
        for (i in first until last) {
            rowRect(i.toFloat(), r)
            val p = if (ink) labelOn else label
            val v = if (ink) valueOn else value
            val base = r.centerY() + Ui.halfCap(p)
            val valueW = Marquee.line(c, value(i), r.right - 22 * k, base, r.width() * 0.6f, v, k, ink && i == focus)
            Marquee.line(c, label(i), r.left + 22 * k, base, r.width() - 80 * k - valueW, p, k, ink && i == focus)
        }
    }

    /** What's hidden changed: the match alerts again without it, once the toggling is over. */
    /** Hidden from the list itself: what goes by the saved list follows, in a while. */
    fun syncHidden() {
        view.removeCallbacks(hideSync)
        view.postDelayed(hideSync, 4000)
    }

    private val hideSync: Runnable = Runnable {
        val app = view.context.applicationContext
        live.relist()
        Thread({ LiveFollow.sync(app) }, "hide-sync").start()
    }

    /** Where the list starts: the remote is drawn beside its buttons; the others have the whole side. */
    private fun left(): Float = if (screen == KEYS) X else RAIL_X

    private fun rowRect(i: Float, out: RectF) {
        val y = (TOP + (i - scroll.value) * STEP) * k
        out.set(left() * k, y, R * k, y + ROW_H * k)
    }

    // MARK: - Keys

    /** The setting by itself: its name, what it does and how it is, in the middle; what it asks or says comes over it. */
    private fun drawOne(c: Canvas) {
        val cx = c.width / 2f / c.width * 1920 * k
        val y = 430 * k
        heading.textAlign = Paint.Align.CENTER
        c.drawText(rowLabel(one), cx, y, heading)
        heading.textAlign = Paint.Align.LEFT
        val now = rowValue(one).replace("›", "").jtrim()
        value.textAlign = Paint.Align.CENTER
        if (now.isNotEmpty() && now != "—") c.drawText(now, cx, y + 52 * k, value)
        value.textAlign = Paint.Align.RIGHT
        val text = hint()
        if (panelLayout == null || text != panelShown) {
            panelShown = text
            panelLayout = StaticLayout.Builder.obtain(text, 0, text.length, panelText, Math.round(900 * k))
                .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.14f).setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).build()
        }
        c.save()
        c.translate(cx - 450 * k, y + 88 * k)
        panelLayout!!.draw(c)
        c.restore()
    }

    // MARK: - Opened from Glassio's Settings, one thing at a time

    /** Setting `id` of Glassio's Settings: its list, or what it asks. */
    fun openRow(id: Int) {
        opened()
        one = id
        show(ONE, 0)
        activate()
    }

    /** What the remote's buttons do. */
    fun openKeys() {
        opened()
        one = -1
        show(KEYS, 0)
    }

    private fun opened() {
        carrying = false
        row.snap(0f)
        scroll.snap(0f)
        opacity = LiveOptions.panelOpacity(context())
        noSubscription = !Xtream.kind(context()).equals(Xtream.XTREAM)
        for (i in SECTION_ROWS.indices) if (`in`(SECTION_ROWS[i], one)) section = i
    }

    /** The setting's own page again (its list came out empty): it says so, then goes back. */
    private fun showRow(id: Int) {
        one = id
        show(ONE, 0)
        leaveWhenDone()
    }

    /** Back: putting down what's being moved, then to where it was opened from. */
    fun back() {
        if (screen == ORDER && carrying) saveOrder()
        view.closeSettings()
    }

    /** Closing. */
    fun closed() {
        view.removeCallbacks(leaving)
        if (screen == CHECK) pages.closeCheck()
        live.setWindow(null)
        screen = ONE
    }

    // On a setting's own page: back by itself once its question is answered or its message has gone.
    private var asked = false
    private var quietSince = 0L

    private fun leaveWhenDone() {
        asked = false
        quietSince = 0L
        view.removeCallbacks(leaving)
        view.postDelayed(leaving, 300)
    }

    private val leaving: Runnable = object : Runnable {
        override fun run() {
            if (screen != ONE || view.mode != LiveView.SETTINGS) return
            val now = SystemClock.uptimeMillis()
            val busy = !view.hasWindowFocus() || view.notices.showing()
            if (busy) { asked = true; quietSince = 0L }
            else if (asked) {
                if (quietSince == 0L) quietSince = now
                // (These go on by themselves after the question, and say how it went.)
                val wait = if (one == IMPORT_ROW || one == SUBSCRIPTION_ROW || one == EXPORT_ROW) 4000 else 500
                if (now - quietSince >= wait) { back(); return }
            }
            view.postDelayed(this, 150)
        }
    }

    /** A key (down) while the settings show. */
    fun key(code: Int) {
        valueCache.clear()
        val n = count()
        if (screen == ONE) {
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) activate()
            else if (code == KeyEvent.KEYCODE_DPAD_LEFT) back()
            return
        }
        if (screen == GALLERY) {
            gallery.key(code)
            return
        }
        if (screen == CHECK) {
            pages.checkKey(code, Runnable { back() })
            return
        }
        if (screen == GUIDE_PAGE) {
            pages.guideKey(code)
            return
        }
        if (screen == KEYS) {       // a button with no other job here: straight to it
            val slot = if (code == KeyEvent.KEYCODE_MENU) "menu" else if (code == KeyEvent.KEYCODE_PROG_RED) "red"
            else if (code == KeyEvent.KEYCODE_PROG_GREEN) "green" else if (code == KeyEvent.KEYCODE_PROG_YELLOW) "yellow"
            else if (code == KeyEvent.KEYCODE_PROG_BLUE) "blue" else null
            var i = 0
            while (slot != null && i < LiveKeys.SLOTS.size) {
                if (LiveKeys.SLOTS[i] != slot) { i++; continue }
                focus = i
                aim(false)
                announce()
                view.invalidate()
                return
            }
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> move(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (screen == KEYS) cycleKey(-1)
                else if (screen != ORDER) back()
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (screen == KEYS) cycleKey(1)
                else if (screen == BUTTONS) {
                    carrying = !carrying
                    announce()
                }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (n > 0) activate()
            }
            else -> {
            }
        }
        view.invalidate()
    }

    /** ← → (and OK) on a button: what it does next. */
    private fun cycleKey(dir: Int) {
        val slot = LiveKeys.SLOTS[focus]
        val actions = LiveKeys.ACTIONS
        val now = LiveKeys.action(context(), slot)
        var at = 0
        for (i in actions.indices) if (actions[i] == now) at = i
        LiveKeys.set(context(), slot, actions[(at + dir + actions.size) % actions.size])
        announce()
        view.invalidate()
    }

    private fun move(dir: Int) {
        val n = count()
        if (n == 0) return
        val next = Math.max(0, Math.min(n - 1, focus + dir))
        if (next == focus) return
        if (screen == ORDER && carrying) {     // the channel picked up moves with the focus
            val list = favorites()
            val ch = list.removeAt(focus)
            list.add(next, ch)
        }
        if (screen == BUTTONS && carrying) {
            val o = LiveOptions.playerOrder(context())
            val b = o[focus]
            o[focus] = o[next]
            o[next] = b
            LiveOptions.setPlayerOrder(context(), o)
        }
        focus = next
        aim(false)
        announce()
    }

    private fun show(next: Int, at: Int) {
        screen = next
        carrying = false
        panelShown = null
        frame()
        live.setWindow(if (next == ONE || next == CHECK || next == GUIDE_PAGE) null else if (screen == GALLERY) LiveSettingsGallery.BOX else floatArrayOf(WIN_X, WIN_Y, WIN_W, WIN_H))
        focus = Math.max(0, Math.min(at, count() - 1))
        top = 0
        aim(true)
        announce()
        view.invalidate()
    }

    private fun aim(snap: Boolean) {
        val rows = visibleRows()
        val n = count()
        if (focus < top + 1) top = focus - 1
        else if (focus > top + rows - 2) top = focus - rows + 2
        top = Math.max(0, Math.min(Math.max(0, n - rows), top))
        row.target = focus.toFloat()
        scroll.target = top.toFloat()
        if (snap) {
            row.snap(focus.toFloat())
            scroll.snap(top.toFloat())
        }
    }

    /** The designs for row `id`, each with its picture: the first few and those in use, More designs last; `all`: every one. */
    private fun chooseStyle(c: Context, id: Int, all: Boolean) {
        // The times of day start with "the same" (the style shown before them then).
        val inherit = if (id == LATE_ROW) (if (LiveTheme.nightStyle() >= 0) LiveTheme.nightStyle() else LiveTheme.style()) else LiveTheme.style()
        val listed = LiveTheme.listed(all, LiveTheme.used())
        val styles = (if (id == STYLE_ROW) listOf() else listOf(-1)) + listed.toList() + (if (all) listOf() else listOf(MORE_DESIGNS))
        val labels = arrayOfNulls<String>(styles.size)
        val about = arrayOfNulls<String>(styles.size)
        for (i in styles.indices) {
            val s = styles[i]
            labels[i] = if (s == MORE_DESIGNS) Ui.tr("Mais designs", "More designs")
                else if (s < 0) (if (id == LATE_ROW) Ui.tr("Como à noite", "Like the night") else Ui.tr("O mesmo", "The same")) else LiveTheme.styleName(s)
            about[i] = if (s == MORE_DESIGNS) moreDesigns() else if (s < 0) "" else LiveTheme.styleAbout(s)
        }
        val chosen = if (id == STYLE_ROW) LiveTheme.style() else if (id == MORNING_ROW) LiveTheme.morningStyle()
            else if (id == NIGHT_ROW) LiveTheme.nightStyle() else LiveTheme.lateStyle()
        // Three designs a row, big enough to see each one's guide; the rows scroll.
        LiveChooser.show(c, rowLabel(id), labels, about, Math.max(0, styles.indexOf(chosen)), 3, 16 / 9f, LiveChooser.Picture { cv, r, i ->
            val s = styles[i]
            if (s == MORE_DESIGNS) LiveSettingsGallery.drawMore(cv, r)
            else LiveTheme.asStyle(if (s < 0) inherit else s, Runnable { view.drawStylePreview(cv, r.left, r.top, r.width()) })
        }, LiveChooser.Picked { i ->
            val s = styles[i]
            if (s == MORE_DESIGNS) {
                view.post { chooseStyle(c, id, true) }
                return@Picked
            }
            if (id == STYLE_ROW) LiveTheme.setStyle(c, s)
            else if (id == MORNING_ROW) LiveTheme.setMorning(c, s)
            else if (id == NIGHT_ROW) LiveTheme.setNight(c, s)
            else LiveTheme.setLate(c, s)
            restyled(c)
        })
    }

    /** ← → (and OK) step the row's value: playback ones start the player again with it; sorts re-sort the lists. */
    /**
     * OK on a theme setting: all its choices at once, each with its picture (LiveChooser), instead of stepping through
     * them with ← →. False for the other rows.
     */
    private fun choose(c: Context, id: Int): Boolean {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (id) {
            STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW -> {
                chooseStyle(c, id, false)
                return true
            }
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> {
                // Every design for that part, each picture Custom with it: the guide (colors, focus, corners, guide),
                // or a line of the lettering.
                val part = partOf(id)
                val labels = arrayOfNulls<String>(LiveTheme.SOURCES.size)
                for (i in labels.indices) labels[i] = LiveTheme.styleName(LiveTheme.SOURCES[i])
                LiveChooser.show(c, rowLabel(id), labels, LiveTheme.sourceIndex(LiveTheme.customPart(part)), 3, 16 / 9f,
                    LiveChooser.Picture { cv, r, i ->
                        LiveTheme.asCustomPart(part, LiveTheme.SOURCES[i], Runnable {
                            if (part == LiveTheme.LETTERS) drawLettering(c, cv, r, LiveTheme.SOURCES[i], p)
                            else view.drawStylePreview(cv, r.left, r.top, r.width())
                        })
                    },
                    LiveChooser.Picked { i ->
                        LiveTheme.setCustomPart(c, part, LiveTheme.SOURCES[i])
                        restyled(c)
                    })
                return true
            }
            else -> return false
        }
    }

    /** Stream health: the channels with the most trouble this week (OK watches one), and Clear. */
    private fun healthList(c: Context) {
        val list = LiveHealth.week(c)
        if (list.isEmpty()) {
            view.notices.flash(Ui.tr("Nenhum canal com problemas nos últimos 7 dias", "No channel had trouble in the last 7 days"))
            return
        }
        val n = Math.min(10, list.size)
        val items = arrayOfNulls<String>(n + 1)
        val icons = arrayOfNulls<String>(n + 1)
        for (i in 0 until n) {
            val e = list[i]
            items[i] = e.name + "  —  " + LiveHealth.describe(e)
            icons[i] = "play"
        }
        items[n] = Ui.tr("Limpar a lista", "Clear the list")
        icons[n] = "delete"
        LiveSheet.menu(c)
            .asList()
            .setTitle(Ui.tr("Saúde dos canais", "Stream health"))
            .setMessage(Ui.tr("Últimos 7 dias, os com mais problemas primeiro. OK assiste ao canal.",
                "The last 7 days, the most trouble first. OK watches the channel."))
            .setIcons(*icons)
            .setItems(items, DialogInterface.OnClickListener { d, which ->
                if (which == n) {
                    LiveHealth.clear(c)
                    view.notices.flash(Ui.tr("Lista limpa", "List cleared"))
                    view.invalidate()
                    return@OnClickListener
                }
                val l = view.lineup()
                val ch = l?.find(list[which].id)
                if (ch == null) {
                    view.notices.flash(Ui.tr("Esse canal não está mais na lista", "That channel isn't in the list any more"))
                    return@OnClickListener
                }
                view.leaveSettings()
                live.play(ch)
            })
            .show()
    }

    private fun activate() {
        val c = context()
        if (screen == ONE) leaveWhenDone()
        if (screen == ONE && one == STYLE_ROW) {
            gallery.open()
            show(GALLERY, 0)
            return
        }
        if (screen == ONE && choose(c, one)) return
        if (screen == SERIES) {     // stop it
            LiveSeries.remove(c, series[focus])
            view.notices.flash(Ui.tr("Série parada", "Series stopped"))
            series = series(c, listRecordings)
            if (series.isEmpty()) showRow(if (listRecordings) SERIES_RECORD_ROW else SERIES_ROW)
            else show(SERIES, Math.min(focus, series.size - 1))
            return
        }
        if (screen == SCHEDULE) {       // cancel it
            val it = scheduled[focus]
            LiveSchedule.cancel(c, it.key())
            view.notices.flash(if (LiveSchedule.reminder(it)) Ui.tr("Lembrete cancelado", "Reminder cancelled")
            else Ui.tr("Gravação cancelada", "Recording cancelled"))
            scheduled = scheduled(c, listRecordings)
            if (scheduled.isEmpty()) showRow(if (listRecordings) RECORD_LIST_ROW else SCHEDULE_ROW)
            else show(SCHEDULE, Math.min(focus, scheduled.size - 1))
            return
        }
        if (screen == SEPARATE) {       // merged again
            val e = separate[focus]
            LiveOptions.setSeparate(c, e[0], e[1], false)
            view.notices.flash(Ui.tr("Juntado de novo", "Merged again") + ": " + e[1])
            live.relist()
            separate = LiveOptions.separate(c)
            if (separate.isEmpty()) showRow(SEPARATE_ROW)
            else show(SEPARATE, Math.min(focus, separate.size - 1))
            return
        }
        if (screen == HIDDEN_CHANNELS) {       // shown again
            val one = hiddenOnes[focus]
            view.notices.flash(Ui.tr("De volta: ", "Shown again: ") + label(focus))
            LiveOptions.showChannel(c, one.ids)
            view.removeCallbacks(hideSync)
            live.relist()
            view.postDelayed(hideSync, 4000)
            hiddenOnes = LiveOptions.hiddenOnes(c)
            if (hiddenOnes.isEmpty()) showRow(HIDDEN_CHANNELS_ROW)
            else show(HIDDEN_CHANNELS, Math.min(focus, hiddenOnes.size - 1))
            return
        }
        if (screen == BUTTONS) {
            if (carrying) carrying = false
            else LiveOptions.setPlayerButtons(c, LiveOptions.playerButtons(c) xor (1 shl LiveOptions.playerOrder(c)[focus]))
            view.invalidate()
            announce()
            return
        }
        if (screen == HIDDEN) {
            val cat = view.providerCategories()[focus]
            LiveOptions.setHidden(c, cat.id, !LiveOptions.hidden(c).contains(cat.id))
            view.hiddenChanged()
            view.removeCallbacks(hideSync)
            view.postDelayed(hideSync, 4000)
            announce()
            return
        }
        if (screen == LOCKED) {
            val cat = view.providerCategories()[focus]
            LiveOptions.setLocked(c, cat.id, !LiveOptions.locked(c).contains(cat.id))
            view.invalidate()
            announce()
            return
        }
        if (screen == ORDER) {
            if (carrying) saveOrder()
            carrying = !carrying
            announce()
            return
        }
        if (screen == KEYS) {
            cycleKey(1)
            return
        }
        when (one) {
            CHECK_ROW -> {
                pages.openCheck()
                show(CHECK, 0)
            }
            GUIDE_PAGE_ROW -> {
                pages.openGuide()
                show(GUIDE_PAGE, 0)
            }
            SMART_ADD_ROW -> {
                askSmart()
                return
            }
            GUIDE_SOURCE_ROW -> {
                guideSources(false)
                return
            }
            GUIDE_NOW_ROW -> {
                if (!LiveOptions.fullGuide(c)) view.notices.flash(Ui.tr("Primeiro ligue o guia completo.", "Turn on the full guide first."))
                else if (!XmltvStore.running()) live.updateGuide(true)
            }
            SERIES_ROW, SERIES_RECORD_ROW -> {
                listRecordings = one == SERIES_RECORD_ROW
                series = series(c, listRecordings)
                if (series.isEmpty()) view.notices.flash(Ui.tr("Nenhuma série: OK num programa futuro no guia → Todos os episódios…",
                    "No series yet: OK on a later show in the guide → Every episode…"))
                else show(SERIES, 0)
            }
            SCHEDULE_ROW, RECORD_LIST_ROW -> {
                listRecordings = one == RECORD_LIST_ROW
                if (!listRecordings) {
                    LiveRemindersPage(c, view).show()
                } else {
                    scheduled = scheduled(c, listRecordings)
                    if (scheduled.isEmpty()) view.notices.flash(Ui.tr("Nada marcado: segure OK num programa do guia.", "Nothing set: hold OK on a show in the guide."))
                    else show(SCHEDULE, 0)
                }
            }
            RECORDINGS_ROW -> view.openRecordings()
            SEPARATE_ROW -> {
                separate = LiveOptions.separate(c)
                if (!LiveOptions.merge(c)) view.notices.flash(Ui.tr("Primeiro ligue Juntar canais parecidos.", "Turn on Merge similar channels first."))
                else if (separate.isEmpty()) view.notices.flash(Ui.tr("Nenhum: segure OK num canal juntado no guia.", "None: hold OK on a merged channel in the guide."))
                else show(SEPARATE, 0)
            }
            LOCK_ADULT_ROW -> lockAdult()
            PLAYER_BUTTONS_ROW -> show(BUTTONS, 0)
            HIDDEN_ROW -> show(HIDDEN, 0)
            HIDDEN_CHANNELS_ROW -> {
                hiddenOnes = LiveOptions.hiddenOnes(c)
                if (hiddenOnes.isEmpty()) view.notices.flash(Ui.tr("Nenhum: segure OK num canal, depois Ocultar.", "None: hold OK on a channel, then Hide."))
                else show(HIDDEN_CHANNELS, 0)
            }
            HAND_GUIDES_ROW -> {
                if (LiveChannelEdits.guided(c).isEmpty()) {
                    view.notices.flash(Ui.tr("Nenhum guia escolhido à mão", "No guides chosen by hand"))
                } else {
                    LiveSheet.menu(c)
                        .setTitle(Ui.tr("Todos automáticos de novo?", "All automatic again?"))
                        .setIcons("history", "close")
                        .setItems(arrayOf(Ui.tr("Sim, automáticos", "Yes, automatic"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                            if (which != 0) return@OnClickListener
                            LiveChannelEdits.clearGuides(c)
                            live.relistAndGuide(false)
                            view.notices.flash(Ui.tr("Guias automáticos de novo", "Guides automatic again"))
                            view.invalidate()
                        })
                        .show()
                }
            }
            CLEAR_HISTORY_ROW -> {
                if (Xtream.recent(c).isEmpty()) {
                    view.notices.flash(Ui.tr("O Histórico já está vazio", "History is already empty"))
                } else {
                    LiveSheet.menu(c)
                        .setTitle(Ui.tr("Limpar o Histórico?", "Clear History?"))
                        .setIcons("delete", "close")
                        .setItems(arrayOf(Ui.tr("Limpar", "Clear"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                            if (which != 0) return@OnClickListener
                            Xtream.clearRecent(c)
                            view.historyChanged()
                            view.notices.flash(Ui.tr("Histórico limpo", "History cleared"))
                        })
                        .show()
                }
            }
            EXPORT_ROW -> {
                if (LiveBackup.available()) {
                    val favs: List<Xtream.Channel> = ArrayList(favorites())
                    Thread({
                        var msg: String
                        try {
                            LiveBackup.exportAll(c, favs)
                            msg = Ui.tr("Backup salvo em Downloads", "Backup saved to Downloads") + ": " + LiveBackup.FULL
                        } catch (e: IOException) {
                            AppLog.w("live: backup: " + e.message)
                            msg = Ui.tr("Não deu para fazer o backup", "Couldn't make the backup")
                        } catch (e: RuntimeException) {
                            AppLog.w("live: backup: " + e.message)
                            msg = Ui.tr("Não deu para fazer o backup", "Couldn't make the backup")
                        }
                        val m = msg
                        view.post { view.notices.flash(m) }
                    }, "backup").start()
                }
            }
            IMPORT_ROW -> {
                val l = view.lineup()
                if (LiveBackup.available() && l != null && l.categories.size >= 2) {
                    val all: List<Xtream.Channel> = ArrayList(l.every())
                    LiveSheet.menu(c)
                        .setTitle(Ui.tr("Restaurar o backup?", "Restore the backup?"))
                        .setMessage(Ui.tr("Os ajustes, favoritos, perfis e lembretes de agora dão lugar aos do backup.",
                            "Your settings, favorites, profiles and reminders now are replaced by the backup's."))
                        .setIcons("history", "close")
                        .setItems(arrayOf(Ui.tr("Restaurar", "Restore"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                            if (which != 0) return@OnClickListener
                            Thread({
                                var ok: Boolean
                                try {
                                    ok = LiveBackup.restoreAll(c, all)
                                } catch (e: IOException) {
                                    AppLog.w("live: restore: " + e.message)
                                    ok = false
                                } catch (e: RuntimeException) {
                                    AppLog.w("live: restore: " + e.message)
                                    ok = false
                                }
                                val done = ok
                                view.post {
                                    if (!done) {
                                        view.notices.flash(Ui.tr("Nenhum backup em Downloads", "No backup in Downloads"))
                                        return@post
                                    }
                                    view.notices.flash(Ui.tr("Backup restaurado", "Backup restored"))
                                    live.restored()
                                }
                            }, "restore").start()
                        })
                        .show()
                }
            }
            ORDER_ROW -> {
                if (favorites().isEmpty()) view.notices.flash(Ui.tr("Nenhum favorito ainda: segure OK num programa do guia.",
                    "No favorites yet: hold OK on a show in the guide."))
                else show(ORDER, 0)
            }
            PIN_ROW -> {
                if (!LiveOptions.hasPin(c)) {
                    view.askNewPin {
                        live.unlock()
                        view.notices.flash(Ui.tr("PIN ligado", "PIN on"))
                    }
                } else {
                    view.askPin({ pinChoices() }, null)
                }
            }
            LOCKED_ROW -> {
                if (!LiveOptions.hasPin(c)) view.notices.flash(Ui.tr("Primeiro ligue o PIN dos pais.", "Turn on the parental PIN first."))
                else if (live.isUnlocked()) show(LOCKED, 0)
                else view.askPin({ live.unlock(); show(LOCKED, 0) }, null)
            }
            HEALTH_ROW -> healthList(c)
            SAVE_DESIGN_ROW -> {
                if (LiveTheme.style() != LiveTheme.CUSTOM) {
                    view.notices.flash(Ui.tr("Escolha Personalizado (ou um código de design) primeiro", "Choose Custom (or a design code) first"))
                } else {
                    val code = LiveTheme.code()
                    LiveNamePad.ask(c, Ui.tr("Nome do design", "Name this design"), "", LiveNamePad.Done { name ->
                        if (LiveDesigns.keep(c, name, code)) view.notices.flash(Ui.tr("Guardado em Meus designs", "Kept in My designs"))
                        else view.notices.flash(Ui.tr("Meus designs está cheio (20): apague um", "My designs is full (20): delete one"))
                        view.invalidate()
                    })
                }
            }
            MY_DESIGNS_ROW -> myDesigns()
            COMMUNITY_ROW -> communityDesigns()
            CODE_ROW ->      // another TV's design, by its code
                LivePinPad.askNumber(c, Ui.tr("Código do design", "Design code"), Ui.tr("Os 8 números de outra TV", "The 8 digits from another TV"), LivePinPad.Done { typed ->
                    if (!LiveTheme.useCode(c, typed)) return@Done false
                    LiveTheme.applyFonts(c)
                    view.restyle()
                    showRow(CODE_ROW)      // Custom's rows came in above it: the focus stays on it
                    view.notices.flash(Ui.tr("Design da outra TV aplicado", "The other TV's design is on"))
                    true
                })
            SUBSCRIPTION_ROW -> {
                view.notices.flash(Ui.tr("Perguntando ao provedor…", "Asking your provider…"))
                val app = c.applicationContext
                Thread({
                    val a = Xtream.account(app)
                    view.post {
                        view.notices.flash(if (a == null) Ui.tr("O provedor não respondeu", "Your provider didn't answer") else Ui.tr("Assinatura atualizada", "Subscription checked"))
                        view.invalidate()
                    }
                }, "account").start()
            }
            PROFILES_ROW -> {
                view.leaveSettings()
                view.openProfiles()
            }
            PLAYLISTS_ROW -> LivePlaylistsPage(c, view, live).show()
            ADD_PLAYLIST_ROW -> {
                view.leaveSettings()
                live.addPlaylist()
            }
            SIGN_OUT_ROW -> {
                // With a PIN, signing out asks for it too (otherwise it'd be a way around the lock).
                if (LiveOptions.hasPin(c) && !live.isUnlocked()) view.askPin({ live.unlock(); view.confirmSignOut() }, null)
                else view.confirmSignOut()
            }
            else -> view.closeSettings()      // nothing here for it
        }
    }

    /** A Smart channel of your own: the words it looks for, which also name it. */
    private fun askSmart() {
        val c = context()
        LiveNamePad.ask(c, Ui.tr("Canal inteligente", "Smart channel"), "", LiveNamePad.Done { name ->
            if (name.jtrim().isEmpty()) return@Done
            LiveSmart.add(c, name)
            live.relist()
            view.notices.flash(Ui.tr("Adicionado: ", "Added: ") + name.jtrim())
        })
    }

    /**
     * Guide sources: the provider's guide on or off, your links (each with how its last update went), and Add a link….
     * Leaving it with something changed fetches the full guide again.
     */
    private fun guideSources(changed: Boolean) {
        val c = context()
        val links = LiveGuideSources.links(c)
        val n = links.size
        val items = arrayOfNulls<CharSequence>(n + 2)
        val icons = arrayOfNulls<String>(n + 2)
        val provider = Xtream.xmltvUrl(c)
        val providerStatus = if (provider == null || provider.isEmpty()) "" else LiveGuideSources.status(c, provider)!!
        items[0] = Ui.tr("Guia do provedor", "Provider's guide") + " · " +
            (if (LiveGuideSources.provider(c)) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")) +
            (if (providerStatus.isEmpty()) "" else " · $providerStatus")
        icons[0] = "toggle"
        for (i in 0 until n) {
            val l = links[i]
            val status = LiveGuideSources.status(c, l.url!!)!!
            items[i + 1] = (i + 1).toString() + ". " + LiveGuideSources.site(l.url) + " · " + (if (l.on) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")) +
                (if (status.isEmpty()) "" else " · $status")
            icons[i + 1] = "guide"
        }
        items[n + 1] = Ui.tr("Adicionar um link…", "Add a link…")
        icons[n + 1] = "add"
        LiveSheet.menu(c).asList()
            .setTitle(Ui.tr("Fontes do guia", "Guide sources"))
            .setIcons(*icons)
            .setItems(items, DialogInterface.OnClickListener { d, which ->
                if (which == 0) {
                    LiveGuideSources.setProvider(c, !LiveGuideSources.provider(c))
                    guideSources(true)
                } else if (which == n + 1) {
                    askGuideLink(changed)
                } else {
                    guideLink(links, which - 1, changed)
                }
                view.invalidate()
            })
            .setOnCancelListener(DialogInterface.OnCancelListener { d ->
                if (changed) refetchGuide()
                view.invalidate()
            })
            .show()
    }

    /** One link: on or off, up, down, or remove. */
    private fun guideLink(links: List<LiveGuideSources.Link>, i: Int, changed: Boolean) {
        val c = context()
        val l = links[i]
        val items: MutableList<CharSequence> = ArrayList()
        val icons: MutableList<String> = ArrayList()
        val acts: MutableList<Int> = ArrayList()
        items.add(if (l.on) Ui.tr("Desligar", "Turn off") else Ui.tr("Ligar", "Turn on"))
        icons.add("toggle")
        acts.add(0)
        if (i > 0) {
            items.add(Ui.tr("Subir", "Move up"))
            icons.add("swap")
            acts.add(1)
        }
        if (i < links.size - 1) {
            items.add(Ui.tr("Descer", "Move down"))
            icons.add("chevron_down")
            acts.add(2)
        }
        items.add(Ui.tr("Remover", "Remove"))
        icons.add("delete")
        acts.add(3)
        LiveSheet.menu(c)
            .setTitle(LiveGuideSources.site(l.url))
            .setIcons(*icons.toTypedArray())
            .setItems(items.toTypedArray(), DialogInterface.OnClickListener { d, which ->
                var next: MutableList<LiveGuideSources.Link> = ArrayList(links)
                when (acts[which]) {
                    0 -> next[i] = LiveGuideSources.Link(l.url, !l.on)
                    1 -> next = LiveGuideSources.moved(links, i, -1)
                    2 -> next = LiveGuideSources.moved(links, i, 1)
                    else -> next.removeAt(i)
                }
                LiveGuideSources.setLinks(c, next)
                guideSources(true)
            })
            .setOnCancelListener(DialogInterface.OnCancelListener { d -> guideSources(changed) })
            .show()
    }

    /** A link to add, typed with the TV's keyboard (http or https; .xml or .xml.gz). */
    private fun askGuideLink(changed: Boolean) {
        val c = context()
        val input = EditText(c)
        input.isSingleLine = true
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        input.hint = "https://…/guide.xml.gz"
        LiveTextEntry.show(c, Ui.tr("Adicionar um link", "Add a link"),
            Ui.tr("Um link XMLTV (.xml ou .xml.gz).", "An XMLTV link (.xml or .xml.gz)."), input, Consumer { typed ->
                val url = typed.jtrim()
                if (url.isEmpty()) {
                    guideSources(changed)
                    return@Consumer
                }
                if (!LiveGuideSources.valid(url)) {
                    view.notices.flash(Ui.tr("O link precisa começar com http:// ou https://", "The link needs to start with http:// or https://"))
                    guideSources(changed)
                    return@Consumer
                }
                val next: MutableList<LiveGuideSources.Link> = ArrayList(LiveGuideSources.links(c))
                for (l in next) {
                    if (l.url!! == url) {
                        view.notices.flash(Ui.tr("Esse link já está na lista", "That link is already in the list"))
                        guideSources(changed)
                        return@Consumer
                    }
                }
                next.add(LiveGuideSources.Link(url, true))
                LiveGuideSources.setLinks(c, next)
                guideSources(true)
            })
    }

    /** The sources changed: the full guide again (when it's on). */
    private fun refetchGuide() {
        if (LiveOptions.fullGuide(context()) && !XmltvStore.running()) live.updateGuide(true)
    }

    /** The PIN typed: change it, or turn the lock off. */
    private fun pinChoices() {
        live.unlock()
        LiveSheet.menu(context())
            .setTitle(Ui.tr("PIN dos pais", "Parental PIN"))
            .setIcons("person", "close")
            .setItems(arrayOf(Ui.tr("Trocar o PIN", "Change the PIN"), Ui.tr("Desligar o PIN", "Turn the PIN off")), DialogInterface.OnClickListener { d, which ->
                if (which == 0) {
                    view.askNewPin { view.notices.flash(Ui.tr("PIN trocado", "PIN changed")) }
                } else {
                    LiveOptions.setPin(context(), null)
                    view.notices.flash(Ui.tr("PIN desligado", "PIN off"))
                }
                view.invalidate()
            })
            .show()
    }

    /** The favorites as moved, in their file (the home screen reads it). */
    private fun saveOrder() {
        val list: List<Xtream.Channel> = ArrayList(favorites())
        val app = context().applicationContext
        LiveSave.run {
            val hidden = LiveOptions.hiddenChannels(app)      // hidden favorites aren't in the list: they stay, after the others
            Xtream.saveFavorites(app, list + Xtream.favorites(app).filter { f -> hidden.contains(f.id) && list.none { it.id == f.id } })
        }
    }

    /** TalkBack reads the focused row and its value. */
    override fun announce() {
        if (screen == ONE) { LiveSpeech.say(view, rowLabel(one)); return }
        if (count() == 0 || screen == CHECK || screen == GUIDE_PAGE || screen == GALLERY) return
        LiveSpeech.say(view, label(focus) + ", " + value(focus))
    }
}
