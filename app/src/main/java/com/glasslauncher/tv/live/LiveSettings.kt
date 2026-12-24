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
 * Live TV's own settings, drawn over the video like the channel list (LiveView hands it the screen): the stream
 * format, the buffer, the categories hidden, the favorites' order, the parental PIN and the categories it locks, and
 * signing out. Each list has one white focus gliding between rows (the text under it turns dark), on springs.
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

    /** ◀ ▶ (or OK) on the row in focus. */
    private fun cycle(dir: Int) = change(id(), dir)

    private fun steps(): Boolean = changes(id())

    override fun shortChanged() = showRow(SHORT_ROW)

    /** Straight to setting `id` (Glassio's Settings: one that opens something). */
    fun openRow(id: Int) {
        direct = true
        showRow(id)
        // Lists and pickers open at once; what acts (clear, reset, sign out…) waits for its own OK.
        if (id == CHECK_ROW || id == GUIDE_PAGE_ROW || id == STYLE_ROW || id == HIDDEN_ROW || id == ORDER_ROW || id == PLAYER_BUTTONS_ROW ||
            id == GUIDE_SOURCE_ROW || id == MORNING_ROW || id == NIGHT_ROW || id == LATE_ROW || id == MY_DESIGNS_ROW) activate()
    }

    companion object {
        // MAIN: the sections; ROWS: a section's settings; KEYS: the remote's buttons; the rest, lists a setting opens.
        private const val MAIN = 0
        private const val HIDDEN = 1
        private const val ORDER = 2
        private const val LOCKED = 3
        private const val SCHEDULE = 4
        private const val SEPARATE = 5
        private const val ROWS = 6
        private const val KEYS = 7
        private const val SERIES = 8
        private const val FOLLOWING = 10
        private const val CHECK = 11
        private const val GUIDE_PAGE = 12
        private const val GALLERY = 13
        private const val BUTTONS = 14
        // The first list: playback, the lists' order, the guide, opening by itself (all of these step with ← → and OK),
        // then the lists that open (hidden, favorites), the PIN, signing out.
    }
    /** The group open in the section (its rows), MORE_ROW, or 0: the section's own list. */
    private var group = 0
    /** The rows on screen (shown), read as they open: a row changed stays where it is. */
    private var shownRows: IntArray? = null
    private var shownFor = -1

    private fun isShort(): Boolean {
        return LiveOptions.shortSettings(context()) && section < SHORT.size && SHORT[section] != null
    }

    private fun shown(): IntArray {
        val all = rowsOf(section)
        if (!isShort()) return all
        val key = section * 1000 + group + (if (LiveTheme.style() == LiveTheme.CUSTOM) 500_000 else 0)
        if (shownRows == null || shownFor != key) {
            shownFor = key
            shownRows = if (group == MORE_ROW) moreRows(all, SHORT[section]!!) else if (group != 0) members(group) else shortRows(all, SHORT[section]!!, changed())
        }
        return shownRows!!
    }




    /** Changed, or a group with something changed in it. */
    private fun dotted(id: Int): Boolean {
        val m = members(id) ?: return changed.contains(id)
        for (x in m) if (changed.contains(x)) return true
        return false
    }



    /** The section open (ROWS). */

    private var screen = MAIN
    private var focus = 0
    private var top = 0
    /** On the first screen: where the focus is (LiveSettingsHome). */
    private var homeFocus = LiveSettingsHome.FIRST_SECTION
    /** In a section: the focus on the list of sections (Back from the rows), ▲ ▼ going through them. */
    private var onRail = false
    private val window = Path()
    private val windowBox = RectF()
    private lateinit var panelTitle: Paint
    private lateinit var panelText: TextPaint
    private var panelLayout: StaticLayout? = null
    private var panelShown: String? = null
    private val home = LiveSettingsHome()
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

        override fun moreOptions() {
            section = DESIGN_SECTION
            show(ROWS, 1)
        }
    })
    /** The gallery was opened from Look's rows (Back goes there), not the first screen. */
    private var galleryFromRows = false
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
        glow.setShadowLayer(26 * k, 0f, 10 * k, 0x80000000.toInt())
        railLabel = Ui.text(Ui.semibold, 28 * k, LiveTheme.pg(WHITE))
        detailTitle = Ui.text(Ui.displaySemibold, 54 * k, LiveTheme.pg(WHITE))
        detailText = TextPaint(Ui.text(Ui.regular, 29 * k, LiveTheme.pg(0xCCFFFFFF.toInt())))
        previewLabel = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xE6FFFFFF.toInt()))
        previewValue = Ui.text(Ui.regular, 27 * k, LiveTheme.pg(0xB3FFFFFF.toInt()))
        previewValue.textAlign = Paint.Align.RIGHT
    }

    /** Opening: where it was left last time (its section, and inside one the row), else the first list's first row. */
    /** Opened right on a section (from Glassio's Settings): Back from it closes the settings. */
    private var direct = false

    /** Straight to section [s] (Glassio's Settings › Live TV). */
    fun openAt(s: Int) {
        direct = true
        openSection(Math.max(0, Math.min(SECTION_ROWS.size - 1, s)), 0)
    }

    fun open() {
        direct = false
        screen = MAIN
        top = 0
        focus = top
        carrying = false
        onSearch = false
        row.snap(0f)
        scroll.snap(0f)
        opacity = LiveOptions.panelOpacity(context())
        noSubscription = !Xtream.kind(context()).equals(Xtream.XTREAM)
        val sec = context().getSharedPreferences("live-ui", Context.MODE_PRIVATE).getInt("settingsPage", 0)
        homeFocus = LiveSettingsHome.FIRST_SECTION + Math.max(0, Math.min(SECTION_ROWS.size - 1, sec))
        pages.countGuide()
        Thread({       // the week's stops, for the Connection card
            weekStops = LiveCheck(live, view).weekStops()
            view.postInvalidate()
        }, "settings-health").start()
        announce()
    }

    @Volatile
    private var weekStops = -1

    /** The gap in the background for the live window, where this screen has it. */
    private fun frame() {
        val box = if (screen == GALLERY) LiveSettingsGallery.BOX else floatArrayOf(WIN_X, WIN_Y, WIN_W, WIN_H)
        windowBox.set(box[0] * k, box[1] * k, (box[0] + box[2]) * k, (box[1] + box[3]) * k)
        window.reset()
        window.addRoundRect(windowBox, 20 * k, 20 * k, Path.Direction.CW)
    }

    /** On a whole-screen page (no column beside it): messages go in the middle of the screen. */
    fun wide(): Boolean {
        return screen == MAIN || screen == CHECK || screen == GUIDE_PAGE
    }

    /** Closing: where it is, for next time. */
    fun closed() {
        pages.closeCheck()
        live.setWindow(null)
        val sec = if (screen == MAIN) Math.max(0, homeFocus - LiveSettingsHome.FIRST_SECTION) else marked()
        context().getSharedPreferences("live-ui", Context.MODE_PRIVATE).edit().putInt("settingsPage", sec).apply()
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
            FOLLOWING -> following.size
            SEPARATE -> separate.size
            ROWS -> shown().size
            KEYS -> LiveKeys.SLOTS.size
            else -> SECTION_ROWS.size
        }
    }

    /** Reminders and recordings set for later (read when their list opens). */
    private var scheduled: MutableList<LiveSchedule.Item> = ArrayList()
    /** The schedule and series lists open on the recordings (else the reminders). */
    private var listRecordings = false

    /** The series (read when their list opens). */
    private var series: MutableList<LiveSeries.Rule> = ArrayList()
    private var following: MutableList<String> = ArrayList()
    /** The channels kept apart from their similar ones, {group, name} (read when their list opens). */
    private var separate: MutableList<Array<String>> = ArrayList()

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
            FOLLOWING -> Ui.tr("Seguindo", "Following")
            SEPARATE -> Ui.tr("Mantidos separados", "Kept separate")
            ROWS -> if (isShort() && group != 0) sectionName(section) + "  ›  " + groupLabel(group) else sectionName(section)
            KEYS -> sectionName(KEYS_SECTION)
            else -> Ui.tr("Ajustes da TV ao vivo", "Live TV settings")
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
        if (screen == SERIES) return series[i].title
        if (screen == FOLLOWING) return following[i]
        if (screen == ORDER) {
            val ch = favorites()[i]
            return view.numberAndName(ch, "   ")
        }
        if (screen == MAIN) return sectionName(i)
        if (screen == KEYS) return LiveKeys.slotName(LiveKeys.SLOTS[i])
        return rowLabel(shown()[i])
    }


    private fun value(i: Int): String {
        val c = context()
        if (screen == SCHEDULE) {
            val it = scheduled[i]
            val day = SimpleDateFormat("EEE d", Ui.locale())
            return (if (LiveSchedule.reminder(it)) Ui.tr("Lembrete", "Reminder") else Ui.tr("Gravação", "Recording")) +
                "  ·  " + day.format(Date(it.start)) + ", " + Ui.time(it.start) + "  ·  " + view.nameWithCountry(it.ch)
        }
        if (screen == BUTTONS) return if (carrying && i == focus) "▲ ▼" else if ((LiveOptions.playerButtons(c) and (1 shl LiveOptions.playerOrder(c)[i])) != 0) Ui.tr("Na barra", "On the bar") else Ui.tr("Em Mais", "Under More")
        if (screen == SEPARATE) return Ui.tr("Separado", "Separate")
        if (screen == FOLLOWING) return Ui.tr("Lembretes", "Reminders")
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
        if (screen == MAIN) return "›"
        if (screen == KEYS) return LiveKeys.actionName(LiveKeys.action(c, LiveKeys.SLOTS[i]))
        return rowValue(shown()[i])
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



    private fun hintRaw(): String {
        when (screen) {
            SCHEDULE -> return Ui.tr("OK cancela o que está em foco. Segure OK num programa do guia para marcar.",
                "OK cancels the one in focus. Hold OK on a show in the guide to set one.")
            SERIES -> return Ui.tr("OK para a série em foco (os episódios já marcados saem também).",
                "OK stops the series in focus (with its airings already set).")
            FOLLOWING -> return Ui.tr("OK deixa de seguir (os lembretes que ele marcou saem também).",
                "OK stops following it (with the reminders it set).")
            SEPARATE -> return Ui.tr("OK junta o canal em foco com os parecidos de novo.",
                "OK merges the one in focus with its similar channels again.")
            BUTTONS -> return if (carrying) Ui.tr("▲ ▼ movem o botão, OK solta.", "▲ ▼ move the button, OK puts it down.")
            else Ui.tr("OK põe o botão na barra ou em Mais; ▶ pega para mudar a ordem. Só aparecem os que servem para o canal.", "OK puts the button on the bar or under More; ▶ picks it up to move it. Only those that work on the channel show.")
            HIDDEN -> return Ui.tr("As ocultas saem da lista e do guia; os canais continuam em Todos os canais.",
                "Hidden ones leave the list and the guide, with their channels (Hide everywhere: search and All channels too).")
            LOCKED -> return Ui.tr("Os canais delas pedem o PIN, uma vez a cada vez que a TV ao vivo abre.",
                "Their channels ask for the PIN, once each time Live TV opens.")
            ORDER -> return if (carrying) Ui.tr("▲ ▼ movem o canal, OK solta.", "▲ ▼ move the channel, OK puts it down.")
            else Ui.tr("OK pega um canal. A fileira do Início segue esta ordem.", "OK picks a channel up. The home screen's row follows this order.")
            MAIN -> return when (focus) {
                0 -> Ui.tr("Formato, buffer, taxa de quadros, áudio, canais juntados.", "Format, buffer, frame rate, sound, merged channels.")
                1 -> Ui.tr("A ordem dos canais e categorias, as ocultas, os favoritos.", "The order of channels and categories, hidden ones, favorites.")
                2 -> Ui.tr("Quando o guia atualiza, quantos dias, o guia completo.", "When the guide updates, how many days, the full guide.")
                DESIGN_SECTION -> Ui.tr("A aparência da TV ao vivo: o design (até por hora do dia), o fundo dos ajustes, o logo no player.",
                    "How Live TV looks: its design (by time of day too), the settings' background, the logo in the player.")
                KEYS_SECTION -> Ui.tr("O que cada botão faz enquanto você assiste.", "What each button does while you watch.")
                REMINDERS_SECTION -> Ui.tr("Os lembretes, os times e programas seguidos, os alertas de jogo e o placar ao vivo.",
                    "Reminders, the teams and shows you follow, match alerts and live scores.")
                RECORDINGS_SECTION -> Ui.tr("O que vai ser gravado, as séries gravadas e o que já foi gravado.",
                    "What's set to record, series recordings, and what's been recorded.")
                PARENTAL_SECTION -> Ui.tr("Um PIN e as categorias que ele bloqueia.", "A PIN and the categories it locks.")
                else -> Ui.tr("Perfis, suas listas e sair do seu provedor de IPTV.", "Profiles, your playlists, and signing out of your IPTV provider.")
            }
            KEYS -> return Ui.tr("← → trocam o que o botão faz enquanto você assiste. Segurar é outro botão.",
                "← → change what the button does while you watch. Holding it is its own button.")
            else -> return hintRow(id())
        }
    }

    /** What the focused row does, under the list. */
    private fun hint(): String {
        var t = hintRaw()
        if (screen != ROWS || !pickable(id())) return t
        t = t.replace(Regex("\\s*\\([^)]*←[^)]*\\)"), "").replace(Regex("^←[^;.]*[;.]\\s*"), "").jtrim()
        if (!t.isEmpty() && !t.endsWith(".")) t += "."
        // What's left of "← → to change it; the sample…" starts mid-sentence: a capital, as a sentence of its own.
        if (!t.isEmpty()) t = t.substring(0, 1).uppercase(Ui.locale()) + t.substring(1)
        return (if (t.isEmpty()) "" else "$t ") + Ui.tr("OK mostra as opções.", "OK shows the choices.")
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
        val framed = !wide()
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
            if (screen == MAIN) drawHome(c)
            else if (screen == CHECK) pages.drawCheck(c)
            else pages.drawGuide(c)
            c.restoreToCount(save)
            return
        }
        if (screen == KEYS && !onRail) drawRemote(c)       // the focus on the list of sections: the list
        else drawRail(c)
        c.drawText(title(), X * k, 118 * k, heading)
        val n = count()
        val rows = visibleRows()
        c.save()
        c.clipRect((X - 20) * k, (TOP - 12) * k, (R + 20) * k, (TOP + rows * STEP) * k)
        if (LiveTheme.appleGlass()) drawPanels(c, n)
        rowRect(row.value, focusRect)
        grow(focusRect)
        glow.color = LiveTheme.tile      // the focus in the theme's color, its text in the style's ink
        if (onRail) focusRect.setEmpty()   // on the list of sections: no row has it
        else if (n > 0) c.drawRoundRect(focusRect, LiveTheme.rowRound(k, 16f), LiveTheme.rowRound(k, 16f), glow)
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

    private fun openGallery(fromRows: Boolean) {
        galleryFromRows = fromRows
        section = DESIGN_SECTION
        gallery.open()
        show(GALLERY, 0)
    }

    /** The first screen, from what's set now. */
    private fun drawHome(c: Canvas) {
        val ctx = context()
        val status = arrayOfNulls<Array<String?>>(3)
        val dots = IntArray(3)
        val stops = weekStops
        val kbps = live.kbps()
        status[0] = arrayOf(Ui.tr("Conexão", "Connection"),
            if (stops < 0) "—" else if (stops < 5) Ui.tr("Estável", "Steady") else stops.toString() + Ui.tr(" paradas nesta semana", " stops this week"),
            if (kbps > 0) String.format(Locale.ROOT, "%.1f Mbps", kbps / 1000f) + "  ·  " + Ui.tr("Verificar", "Run a check") else Ui.tr("Verificar", "Run a check"))
        dots[0] = if (stops < 0) LiveSettingsHome.NONE else if (stops < 5) LiveSettingsHome.GOOD else LiveSettingsHome.WARN
        val known = pages.guideKnown()
        status[1] = arrayOf(Ui.tr("Guia", "Guide"),
            if (known) pages.guidePercent().toString() + Ui.tr("% dos canais", "% of channels") else Ui.tr("Guia do provedor", "Provider's guide"),
            rowValue(GUIDE_NOW_ROW) + (if (known) "  ·  " + pages.guideMissing() + Ui.tr(" sem guia", " missing") else ""))
        dots[1] = if (!known) LiveSettingsHome.NONE else if (pages.guidePercent() >= 98) LiveSettingsHome.GOOD else LiveSettingsHome.WARN
        val a = if (noSubscription) null else Xtream.savedAccount(ctx)
        val left = if (a == null || a.expires <= 0) -1L else (a.expires - System.currentTimeMillis()) / (24 * 3600_000L)
        status[2] = arrayOf(Ui.tr("Assinatura", "Subscription"),
            if (left < 0) (if (a == null) Ui.tr("Lista própria", "Your own playlist") else Ui.tr("Sem data de fim", "No end date")) else left.toString() + Ui.tr(" dias restantes", " days left"),
            if (a != null && a.max > 0) a.active.toString() + Ui.tr(" de ", " of ") + a.max + Ui.tr(" telas em uso", " screens in use") else "")
        dots[2] = if (left < 0) LiveSettingsHome.NONE else if (left > 14) LiveSettingsHome.GOOD else if (left > 3) LiveSettingsHome.WARN else LiveSettingsHome.BAD
        val names = arrayOfNulls<String>(SECTION_ROWS.size)
        val notes = arrayOfNulls<String>(SECTION_ROWS.size)
        for (i in names.indices) {
            names[i] = sectionName(i)
            notes[i] = sectionNote(i)
        }
        @Suppress("UNCHECKED_CAST")
        home.draw(c, homeFocus, status as Array<Array<String?>>, dots, names, notes, sectionInside(homeFocus - LiveSettingsHome.FIRST_SECTION))
    }

    /** What section `s` has, in words: its rows' names (the remote: what it's for). */
    private fun sectionInside(s: Int): String {
        if (s < 0 || s >= SECTION_ROWS.size) return ""
        if (s == KEYS_SECTION) return sectionNote(s)
        val names = ArrayList<String>()
        for (id in SHORT[s] ?: rowsOf(s)) if (!head(id)) names.add(rowLabel(id))
        return names.joinToString("\n")
    }

    /** A section's one line on the first screen: how it's set. */
    private fun sectionNote(s: Int): String {
        val c = context()
        when (s) {
            0 -> return rowValue(FORMAT_ROW) + "  ·  " + rowLabel(BUFFER_ROW) + ": " + rowValue(BUFFER_ROW)
            1 -> {
                val l = view.lineup()
                return (if (l == null) 0 else l.all().size).toString() + Ui.tr(" canais", " channels")
            }
            2 -> return rowLabel(DAYS_AHEAD_ROW) + ": " + rowValue(DAYS_AHEAD_ROW)
            DESIGN_SECTION -> return LiveTheme.styleName(LiveTheme.style())
            REMINDERS_SECTION -> return Ui.tr("Seguindo ", "Following ") + LiveFollow.all(c).size
            RECORDINGS_SECTION -> return rowLabel(KEEP_DAYS_ROW) + ": " + rowValue(KEEP_DAYS_ROW)
            PARENTAL_SECTION -> return (if (LiveOptions.hasPin(c)) Ui.tr("PIN ligado", "PIN on") else Ui.tr("Sem PIN", "No PIN")) + "  ·  " + LiveProfiles.all(c).size + (if (LiveProfiles.all(c).size == 1) Ui.tr(" perfil", " profile") else Ui.tr(" perfis", " profiles"))
            KEYS_SECTION -> return Ui.tr("O que cada botão faz", "What each button does")
            else -> {
                val n = LivePlaylists.all(c).size
                return n.toString() + (if (n == 1) Ui.tr(" lista", " playlist") else Ui.tr(" listas", " playlists"))
            }
        }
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

    /** The section a page belongs to (the one marked in the column). */
    private fun marked(): Int {
        return when (screen) {
            ROWS -> section
            KEYS -> KEYS_SECTION
            HIDDEN, ORDER -> 1
            SEPARATE, BUTTONS, CHECK -> 0
            GUIDE_PAGE -> 2
            LOCKED -> PARENTAL_SECTION
            SCHEDULE, SERIES -> if (listRecordings) RECORDINGS_SECTION else REMINDERS_SECTION
            FOLLOWING -> REMINDERS_SECTION
            else -> section
        }
    }

    /** At the right of a section: the live window (a sample of the captions on it), the focused row's name and what it does. */
    private fun drawPanel(c: Canvas, n: Int) {
        val id = id()
        if (live.playing() == null) {
            fill.color = (LiveTheme.card and 0x00FFFFFF) or 0xFF000000.toInt()
            c.drawRoundRect(windowBox, 20 * k, 20 * k, fill)
        }
        if (id >= CC_ON_ROW && id <= CC_COLOR_ROW) {
            c.save()
            c.clipRect(windowBox)
            view.subtitles.drawCaptionSample(c, windowBox.centerX(), windowBox.bottom - 18 * k)
            c.restore()
        }
        val x = WIN_X * k
        val y = (WIN_Y + WIN_H + 62) * k
        val width = WIN_W * k
        val name = if (n == 0) "" else ellipsize(label(focus), panelTitle, width)
        c.drawText(name, x, y, panelTitle)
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
        if (id == STYLE_ROW || id == NIGHT_ROW || id == MORNING_ROW || id == LATE_ROW || id >= CUSTOM_BG_ROW && id <= CODE_ROW || partOf(id) >= 0) {
            val top = y + 26 * k + pl.height + 28 * k
            val pw = Math.min(width, (1040 * k - top) * 16 / 9)
            if (pw < 200 * k) return
            val top0 = top
            val pw0 = pw
            val shown = if (id == NIGHT_ROW) LiveTheme.styleAt(LiveTheme.EVENING) else if (id == MORNING_ROW) LiveTheme.styleAt(LiveTheme.MORNING)
            else if (id == LATE_ROW) LiveTheme.styleAt(LiveTheme.LATE) else LiveTheme.style()
            LiveTheme.asStyle(shown, Runnable { view.drawStylePreview(c, x, top0, pw0) })
        }
    }

    /** At the left of a section: Settings, then the sections; the one open marked, the focus' color when the focus is here. */
    private fun drawRail(c: Canvas) {
        c.drawText(Ui.tr("Ajustes", "Settings"), RAIL_X * k, 118 * k, heading)
        val marked = marked()
        for (i in SECTION_ROWS.indices) {
            val y = (RAIL_TOP + i * RAIL_STEP) * k
            r.set(RAIL_X * k, y, RAIL_R * k, y + RAIL_H * k)
            val on = i == marked
            if (on) {
                fill.color = if (onRail) LiveTheme.tile else LiveTheme.surface or 0x05000000
                val rr = LiveTheme.button(r.height(), LiveTheme.panelRound(14 * k))
                c.drawRoundRect(r, rr, rr, fill)
            }
            railLabel.color = if (on) (if (onRail) LiveTheme.ink else LiveTheme.pg(WHITE)) else LiveTheme.pg(0xCCFFFFFF.toInt())
            c.drawText(ellipsize(sectionName(i), railLabel, r.width() - 44 * k), r.left + 22 * k, r.centerY() + Ui.halfCap(railLabel), railLabel)
        }
    }

    /** The Apple TV look: each group of rows (from one heading to the next) on its own glass panel, moving with them. */
    private fun drawPanels(c: Canvas, n: Int) {
        var from = -1
        for (i in 0..n) {
            val gap = i == n || screen == ROWS && head(shown()[i])
            if (!gap && from < 0) from = i
            if (!gap || from < 0) continue
            rowRect(from.toFloat(), r)
            val top = r.top
            rowRect((i - 1).toFloat(), r)
            r.set(r.left - 10 * k, top - 9 * k, r.right + 10 * k, r.bottom + 9 * k)
            LiveSettingsHome.glass(c, r, k, fill)
            from = -1
        }
    }

    private fun drawRows(c: Canvas, n: Int, ink: Boolean) {
        val rows = visibleRows()
        val first = Math.max(0, Math.floor(scroll.value.toDouble()).toInt())
        val last = Math.min(n, first + rows + 2)
        val lockedOff = screen == ROWS && !LiveOptions.hasPin(context())
        for (i in first until last) {
            rowRect(i.toFloat(), r)
            if (screen == ROWS && head(shown()[i])) {       // a group's heading: never focused
                hint.color = LiveTheme.pg(0xCCFFFFFF.toInt())
                c.drawText(rowLabel(shown()[i]), r.left + 22 * k, r.bottom - 14 * k, hint)
                continue
            }
            val p = if (ink) labelOn else label
            val v = if (ink) valueOn else value
            val base = r.centerY() + Ui.halfCap(p)
            if (screen == ROWS && isShort() && dotted(shown()[i])) {       // not as it first is
                fill.color = 0xFF64D2FF.toInt()
                c.drawCircle(r.left + 10 * k, r.centerY(), 4.5f * k, fill)
            }
            val dim = lockedOff && shown()[i] == LOCKED_ROW
            if (dim && !ink) p.alpha = 0x66
            val sw: Boolean? = if (screen == ROWS) switchState(shown()[i]) else null
            val valueW: Float
            if (sw != null) {
                valueW = drawSwitch(c, r.right - 22 * k, r.centerY(), sw, switchUsable(shown()[i]), ink, 1f)
            } else {
                val v0 = ellipsize(value(i), v, r.width() * 0.6f)
                c.drawText(v0, r.right - 22 * k, base, v)
                valueW = v.measureText(v0)
            }
            c.drawText(ellipsize(label(i), p, r.width() - 80 * k - valueW), r.left + 22 * k, base, p)
            p.alpha = if (ink) 255 else 0xCC
        }
    }

    /** What's hidden changed: the match alerts again without it, once the toggling is over. */
    private val hideSync: Runnable = Runnable {
        val app = view.context.applicationContext
        live.relist()
        Thread({ LiveFollow.sync(app) }, "hide-sync").start()
    }



    private val switchPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val switchRect = RectF()

    /**
     * A switch with its right edge at `right`, centered on `cy`, `scale` of a row's size; returns how wide it is.
     * `ink`: on the focus' plate.
     */
    private fun drawSwitch(c: Canvas, right: Float, cy: Float, on: Boolean, usable: Boolean, ink: Boolean, scale: Float): Float {
        val w = 76 * k * scale
        val h = 44 * k * scale
        val pad = 6 * k * scale
        val knob = h - 2 * pad
        switchRect.set(right - w, cy - h / 2, right, cy + h / 2)
        val lightPlate = ink && ((LiveTheme.ink ushr 16 and 255) < 128)     // dark text on the focus: a light plate
        val off = if (lightPlate) 0x33000000 else if (ink) 0x47FFFFFF      // (the light look's dark plate)
        else LiveTheme.pg(0x38FFFFFF)
        var track = if (on) switchOn() else off
        if (!usable) track = (track and 0x00FFFFFF) or 0x59000000
        switchPaint.style = Paint.Style.FILL
        switchPaint.color = track
        c.drawRoundRect(switchRect, h / 2, h / 2, switchPaint)
        val kx = if (on) switchRect.right - pad - knob / 2 else switchRect.left + pad + knob / 2
        switchPaint.color = if (usable) 0xFFFFFFFF.toInt() else 0xB3FFFFFF.toInt()
        c.drawCircle(kx, cy, knob / 2, switchPaint)
        if (lightPlate) {        // a fine edge, so the white knob reads on the white plate
            switchPaint.style = Paint.Style.STROKE
            switchPaint.strokeWidth = Math.max(1f, 1.2f * k)
            switchPaint.color = 0x26000000
            c.drawCircle(kx, cy, knob / 2, switchPaint)
            switchPaint.style = Paint.Style.FILL
        }
        return w
    }

    private fun rowRect(i: Float, out: RectF) {
        val y = (TOP + (i - scroll.value) * STEP) * k
        out.set(X * k, y, R * k, y + ROW_H * k)
    }

    private fun ellipsize(s: String?, p: Paint, width: Float): String {
        fit.set(p)
        return TextUtils.ellipsize(s ?: "", fit, Math.max(1f, width), TextUtils.TruncateAt.END).toString()
    }

    // MARK: - Keys

    /** On the first list, the Search pill (↑ from the first section) has the focus. */
    private var onSearch = false
    /** The section last left for the column, and its row then. */
    private var leftSection = -1
    private var leftRow = 0

    /** A key (down) while the settings show. */
    fun key(code: Int) {
        valueCache.clear()
        val n = count()
        if (screen == MAIN) {
            homeKey(code)
            view.invalidate()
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
        if (onRail) {
            railKey(code)
            view.invalidate()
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
                if (screen == ROWS && steps()) cycle(-1)
                else if (screen == KEYS) cycleKey(-1)
                else if (screen != MAIN && screen != ORDER) back()      // out to the sections (a list: to its row)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (screen == ROWS && group(id())) openGroup(id())
                else if (screen == ROWS && steps()) cycle(1)
                else if (screen == KEYS) cycleKey(1)
                else if (screen == BUTTONS) {
                    carrying = !carrying
                    announce()
                }
                else if (screen == MAIN && n > 0) activate()      // into the section, as its › says
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (n > 0) activate()
            }
            else -> {
            }
        }
        view.invalidate()
    }

    /** The list of sections: ▲ ▼ open the next, ▶ or OK go into its rows. */
    private fun railKey(code: Int) {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val to = marked() + (if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                if (to < 0 || to >= SECTION_ROWS.size) return
                openSection(to, 0)
                onRail = true
                LiveSpeech.say(view, sectionName(to))
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                onRail = false
                announce()
            }
            else -> {
            }
        }
    }

    private fun openSection(s: Int, at: Int) {
        group = 0
        if (s == KEYS_SECTION) {
            show(KEYS, 0)
        } else {
            section = s
            show(ROWS, at)
        }
    }

    /** A key on the first screen. */
    private fun homeKey(code: Int) {
        val was = homeFocus
        // The Apple TV look: one list, ▲ ▼ through it, ▶ into what's in focus.
        if (LiveTheme.appleGlass()) when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> homeFocus = LiveSettingsHome.moveList(homeFocus, -1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> homeFocus = LiveSettingsHome.moveList(homeFocus, 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> return
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (homeFocus != LiveSettingsHome.SEARCH) homePress()
                return
            }
        }
        if (homeFocus == was) when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> homeFocus = LiveSettingsHome.move(homeFocus, 0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> homeFocus = LiveSettingsHome.move(homeFocus, 0, 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> homeFocus = LiveSettingsHome.move(homeFocus, -1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> homeFocus = LiveSettingsHome.move(homeFocus, 1, 0)
            KeyEvent.KEYCODE_SEARCH -> {
                search()
                return
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                homePress()
                return
            }
            else -> return
        }
        if (homeFocus != was) LiveSpeech.say(view, if (homeFocus == LiveSettingsHome.SEARCH) Ui.tr("Buscar", "Search")
        else if (homeFocus >= LiveSettingsHome.FIRST_SECTION) sectionName(homeFocus - LiveSettingsHome.FIRST_SECTION) else "")
    }

    private fun homePress() {
        if (homeFocus == LiveSettingsHome.SEARCH) {
            search()
        } else if (homeFocus == 0) {
            pages.openCheck()
            show(CHECK, 0)
        } else if (homeFocus == 1) {
            pages.openGuide()
            show(GUIDE_PAGE, 0)
        } else {
            val s = if (homeFocus == 2) KEYS_SECTION + 1 else homeFocus - LiveSettingsHome.FIRST_SECTION
            if (s == DESIGN_SECTION) openGallery(false)
            else openSection(s, if (s == leftSection && leftRow < rowsOf(s).size) leftRow else 0)
        }
    }

    /** Back: from a list to the first one (putting down a channel being moved), from the first to the categories. */
    fun back() {
        if (screen == ROWS && !onRail && group != 0) {      // out of a group: its row
            val from = group
            group = 0
            shownRows = null
            var at = 0
            for (i in 0 until shown().size) if (shown()[i] == from) at = i
            show(ROWS, at)
            return
        }
        if (screen == MAIN || (direct && !onRail && (screen == ROWS || screen == KEYS))) {
            direct = false
            view.closeSettings()
            return
        }
        if (screen == GALLERY) {
            if (galleryFromRows) {
                section = DESIGN_SECTION
                show(ROWS, 0)
            } else {
                show(MAIN, DESIGN_SECTION)
            }
            return
        }
        if (onRail) {       // from the list of sections: the first screen
            show(MAIN, marked())
            return
        }
        if (screen == ROWS) {       // from the rows: the list of sections beside them
            leftSection = section
            leftRow = focus
            onRail = true
            view.invalidate()
            return
        }
        if (screen == CHECK) {
            pages.closeCheck()
            show(MAIN, -1)
            return
        }
        if (screen == GUIDE_PAGE) {
            show(MAIN, -2)
            return
        }
        if (screen == KEYS) {
            onRail = true
            view.invalidate()
            return
        }
        if (screen == ORDER && carrying) saveOrder()
        val from = if (screen == HIDDEN) HIDDEN_ROW else if (screen == ORDER) ORDER_ROW
        else if (screen == SCHEDULE) (if (listRecordings) RECORD_LIST_ROW else SCHEDULE_ROW)
        else if (screen == SERIES) (if (listRecordings) SERIES_RECORD_ROW else SERIES_ROW) else if (screen == FOLLOWING) FOLLOW_ROW
        else if (screen == SEPARATE) SEPARATE_ROW else if (screen == BUTTONS) PLAYER_BUTTONS_ROW else LOCKED_ROW
        showRow(from)
    }

    /** The setting row in focus (ROWS). */
    private fun id(): Int {
        return if (screen == ROWS && focus < shown().size) shown()[focus] else -1
    }


    /** Setting row `id`, in its section, in focus. */
    private fun showRow(id: Int) {
        for (s in SECTION_ROWS.indices) {
            for (i in 0 until rowsOf(s).size) {
                if (rowsOf(s)[i] != id) continue
                section = s
                group = 0
                shownRows = null
                if (isShort() && !`in`(shown(), id)) {        // in one of its groups, or under More settings
                    group = MORE_ROW
                    for (g in SHORT[s]!!) if (members(g) != null && `in`(members(g)!!, id)) group = g
                    shownRows = null
                }
                var at = 0
                for (j in 0 until shown().size) if (shown()[j] == id) at = j
                show(ROWS, at)
                return
            }
        }
        show(MAIN, 0)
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
        var next = Math.max(0, Math.min(n - 1, focus + dir))
        if (screen == ROWS && head(shown()[next])) {        // a heading: the row past it
            next += dir
            if (next < 0 || next >= n) return
        }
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
        shownRows = null       // what's changed since: in the short list
        carrying = false
        onRail = false
        panelShown = null
        frame()
        live.setWindow(if (wide()) null else if (screen == GALLERY) LiveSettingsGallery.BOX else floatArrayOf(WIN_X, WIN_Y, WIN_W, WIN_H))
        if (next == MAIN) homeFocus = if (at == -1) 0 else if (at == -2) 1 else LiveSettingsHome.FIRST_SECTION + at
        focus = Math.max(0, Math.min(at, count() - 1))
        if (next == ROWS && focus < count() - 1 && head(shown()[focus])) focus++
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
                // the info bar over a picture, or a line of the lettering.
                val part = partOf(id)
                val labels = arrayOfNulls<String>(LiveTheme.SOURCES.size)
                for (i in labels.indices) labels[i] = LiveTheme.styleName(LiveTheme.SOURCES[i])
                LiveChooser.show(c, rowLabel(id), labels, LiveTheme.sourceIndex(LiveTheme.customPart(part)), 3, 16 / 9f,
                    LiveChooser.Picture { cv, r, i ->
                        LiveTheme.asCustomPart(part, LiveTheme.SOURCES[i], Runnable {
                            if (part == LiveTheme.INFO) LiveTheme.drawInfoSample(cv, r, p)
                            else if (part == LiveTheme.LETTERS) drawLettering(c, cv, r, LiveTheme.SOURCES[i], p)
                            else view.drawStylePreview(cv, r.left, r.top, r.width())
                        })
                    },
                    LiveChooser.Picked { i ->
                        LiveTheme.setCustomPart(c, part, LiveTheme.SOURCES[i])
                        restyled(c)
                    })
                return true
            }
            THEME_ROW -> {
                if (!ownColor()) return false      // the message, from cycle
                val labels = arrayOfNulls<String>(LiveTheme.COUNT)
                for (i in labels.indices) labels[i] = LiveTheme.name(i)
                LiveChooser.show(c, rowLabel(id), labels, LiveTheme.current(), 4, 16 / 9f, LiveChooser.Picture { cv, r, i ->
                    // A focused tile in that color, among quiet ones, on the background in use.
                    p.color = LiveTheme.bg
                    cv.drawRect(r, p)
                    val u = r.width() / 12
                    val h = r.height() / 5
                    for (j in 0 until 3) {
                        val y = r.top + h * (0.8f + j * 1.3f)
                        val tile = LiveTheme.tileOf(i)
                        val lum = ((tile shr 16) and 255) * 3 + ((tile shr 8) and 255) * 6 + (tile and 255)
                        p.color = if (j == 1) tile else LiveTheme.pg(0x1FFFFFFF)
                        cv.drawRoundRect(r.left + u, y, r.right - u, y + h, h / 3, h / 3, p)
                        p.color = if (j == 1) (if (lum > 1700) 0xFF1C1C1E.toInt() else LiveTheme.pg(0xFFF5F5F7.toInt())) else LiveTheme.pg(0x99FFFFFF.toInt())
                        cv.drawRoundRect(r.left + u * 1.6f, y + h * 0.4f, r.left + u * 6, y + h * 0.6f, h / 10, h / 10, p)
                    }
                }, LiveChooser.Picked { i ->
                    LiveTheme.set(c, i)
                    restyled(c)
                })
                return true
            }
            CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> {
                // Captions: each choice as a sample line, as it would look over the picture.
                val n = if (id == CC_SIZE_ROW) LiveOptions.CC_SIZES.size else if (id == CC_COLOR_ROW) LiveOptions.CC_COLORS.size else LiveOptions.CC_STYLES
                val labels = arrayOfNulls<String>(n)
                val now = if (id == CC_SIZE_ROW) LiveOptions.ccSize(c) else if (id == CC_COLOR_ROW) LiveOptions.ccColor(c) else LiveOptions.ccStyle(c)
                for (i in 0 until n) labels[i] = ccName(id, i)
                LiveChooser.show(c, rowLabel(id), labels, now, Math.min(4, n), 16 / 9f, LiveChooser.Picture { cv, r, i ->
                    val size = if (id == CC_SIZE_ROW) i else LiveOptions.ccSize(c)
                    val color = if (id == CC_COLOR_ROW) i else LiveOptions.ccColor(c)
                    val style = if (id == CC_STYLE_ROW) i else LiveOptions.ccStyle(c)
                    p.shader = LinearGradient(0f, r.top, 0f, r.bottom, 0xFF3A4A5C.toInt(), 0xFF1A2230.toInt(), Shader.TileMode.CLAMP)
                    cv.drawRect(r, p)
                    p.shader = null
                    val s = r.width() / 1920 * 2.2f
                    val t = TextPaint(Ui.text(Ui.medium, LiveOptions.CC_SIZES[size] * s, LiveOptions.CC_COLORS[color]))
                    t.textAlign = Paint.Align.CENTER
                    val sample = Ui.tr("Legendas assim", "Captions like this")
                    val tw = t.measureText(sample)
                    val cy = r.bottom - r.height() * 0.28f
                    if (style == LiveOptions.CC_BAND) {
                        p.color = 0xB3000000.toInt()
                        cv.drawRect(r.left, cy - t.textSize, r.right, cy + t.textSize * 0.4f, p)
                    } else if (style == LiveOptions.CC_BOX) {
                        p.color = 0xFF000000.toInt()
                        cv.drawRect(r.centerX() - tw / 2 - 8 * s, cy - t.textSize, r.centerX() + tw / 2 + 8 * s, cy + t.textSize * 0.4f, p)
                    } else {
                        t.style = Paint.Style.STROKE
                        t.strokeWidth = t.textSize * 0.12f
                        val keep = t.color
                        t.color = 0xFF000000.toInt()
                        cv.drawText(sample, r.centerX(), cy, t)
                        t.style = Paint.Style.FILL
                        t.color = keep
                    }
                    cv.drawText(sample, r.centerX(), cy, t)
                }, LiveChooser.Picked { i ->
                    var size = LiveOptions.ccSize(c)
                    var color = LiveOptions.ccColor(c)
                    var style = LiveOptions.ccStyle(c)
                    if (id == CC_SIZE_ROW) size = i else if (id == CC_COLOR_ROW) color = i else style = i
                    LiveOptions.setCaptions(c, size, color, style)
                    view.subtitles.captionsChanged()
                    announce()
                })
                return true
            }
            else -> return words(c, id)
        }
    }

    /**
     * The settings with a few choices that are words or numbers (the format, the buffer, how often, how many, how
     * long…): all of them as tiles. On/off ones stay a press of OK. False for the rest.
     */
    private fun words(c: Context, id: Int): Boolean {
        var labels: Array<String?>?
        var now: Int
        val values: IntArray?
        when (id) {
            FORMAT_ROW -> {
                labels = arrayOf(Ui.tr("Automático", "Automatic"), "MPEG-TS", "HLS")
                now = Math.max(0, Arrays.asList(*FORMATS).indexOf(LiveOptions.format(c)))
                values = null
            }
            BUFFER_ROW -> {
                labels = arrayOf(Ui.tr("Normal", "Normal"), Ui.tr("Grande", "Large"), Ui.tr("Extra grande", "Extra large"))
                now = LiveOptions.buffer(c)
                values = null
            }
            CHANNEL_SORT_ROW -> {
                labels = arrayOf(Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por número", "By number"), Ui.tr("Por nome (A–Z)", "By name (A–Z)"))
                now = LiveOptions.channelSort(c)
                values = null
            }
            CATEGORY_SORT_ROW -> {
                labels = arrayOf(Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por nome (A–Z)", "By name (A–Z)"))
                now = if (LiveOptions.categorySort(c) == LiveOptions.BY_NAME) 1 else 0
                values = null
            }
            REMIND_AUTO_ROW -> {
                labels = arrayOf(Ui.tr("Perguntar", "Ask"), Ui.tr("Mudar de canal sozinho", "Switch automatically"))
                now = if (LiveOptions.remindAuto(c)) 1 else 0
                values = null
            }
            HOME_ROW -> {
                labels = arrayOf(Ui.tr("Último canal", "Last channel"), Ui.tr("Início", "Home"))
                now = if (LiveOptions.homeOnStart(c)) 1 else 0
                values = null
            }
            MATCH_ROW -> {
                labels = arrayOf(Ui.tr("Só ao vivo", "Live events only"), Ui.tr("Todas as exibições", "All airings"))
                now = if (LiveOptions.followAll(c)) 1 else 0
                values = null
            }
            GUIDE_FOCUS_ROW -> {
                labels = arrayOf(Ui.tr("Suave", "Soft"), Ui.tr("Cheio", "Filled"))
                now = if (LiveOptions.guideSoft(c)) 0 else 1
                values = null
            }
            GUIDE_LOGOS_ROW -> {
                labels = arrayOf(Ui.tr("Grandes", "Large"), Ui.tr("Pequenos", "Small"))
                now = if (LiveOptions.guideBigLogos(c)) 0 else 1
                values = null
            }
            GUIDE_SIZE_ROW -> {
                labels = arrayOf(Ui.tr("Confortável", "Comfortable"), Ui.tr("Compacto", "Compact"))
                now = if (LiveOptions.guideCompact(c)) 1 else 0
                values = null
            }
            GUIDE_ALIGN_ROW -> {
                labels = arrayOf(Ui.tr("À esquerda", "Left"), Ui.tr("No centro", "Centered"))
                now = if (LiveOptions.guideLogosLeft(c)) 0 else 1
                values = null
            }
            PLAYER_LOGO_ROW -> {
                labels = arrayOf(Ui.tr("No centro, fixo", "Centered, steady"), Ui.tr("Junto ao texto", "With the text"))
                now = if (LiveOptions.playerLogoSteady(c)) 0 else 1
                values = null
            }
            CATCHUP_BAR_ROW -> {
                labels = arrayOf(Ui.tr("Nova", "New"), Ui.tr("Clássica", "Classic"))
                now = if (LiveOptions.catchupBar(c)) 0 else 1
                values = null
            }
            MULTI_OK_ROW -> {
                labels = arrayOf(Ui.tr("Tela cheia", "Full screen"), Ui.tr("Escolher o canal", "Pick a channel"))
                now = if (LiveOptions.multiOkFull(c)) 0 else 1
                values = null
            }
            MISSED_ROW -> {
                labels = arrayOf(missedName(0), missedName(1), missedName(2))
                now = LiveOptions.missedShows(c)
                values = null
            }
            LIMIT_ROW -> {
                labels = arrayOf(limitName(0), limitName(1), limitName(2))
                now = LiveOptions.streamLimit(c)
                values = null
            }
            RECORD_OFF_ROW -> {
                labels = arrayOf(recordOffName(0), recordOffName(1), recordOffName(2))
                now = LiveOptions.recordOff(c)
                values = null
            }
            CATCHUP_NEXT_ROW -> {
                labels = arrayOf(catchupNextName(0), catchupNextName(1), catchupNextName(2))
                now = LiveOptions.catchupNext(c)
                values = null
            }
            CHANNEL_MARK_ROW -> {
                labels = arrayOf(channelMarkName(LiveOptions.MARK_LOGO), channelMarkName(LiveOptions.MARK_NUMBER),
                    channelMarkName(LiveOptions.MARK_BOTH))
                now = LiveOptions.channelMark(c)
                values = null
            }
            LOGO_SOURCE_ROW -> {
                labels = arrayOf(logoSourceName(LiveOptions.LOGOS_PROVIDER), logoSourceName(LiveOptions.LOGOS_GUIDE),
                    logoSourceName(LiveOptions.LOGOS_PUBLIC))
                now = LiveOptions.logoSource(c)
                values = null
            }
            MATCH_STYLE_ROW -> {
                labels = arrayOf(Ui.tr("Todos os canais", "Every channel"), Ui.tr("Um aviso", "A card"))
                now = if (LiveOptions.matchCard(c)) 1 else 0
                values = null
            }
            GUIDE_HOURS_ROW -> { values = LiveOptions.GUIDE_HOURS; now = LiveOptions.guideHours(c); labels = null }
            PAST_DAYS_ROW -> { values = LiveOptions.PAST_DAYS; now = LiveOptions.pastDays(c); labels = null }
            DAYS_AHEAD_ROW -> { values = LiveOptions.DAYS_AHEAD; now = LiveOptions.daysAhead(c); labels = null }
            GUIDE_SHIFT_ROW -> { values = LiveOptions.GUIDE_SHIFTS; now = LiveOptions.guideShiftMinutes(c); labels = null }
            REMIND_LEAD_ROW -> { values = LiveOptions.REMIND_LEAD; now = LiveOptions.remindLead(c); labels = null }
            RECORD_EARLY_ROW -> { values = LiveOptions.RECORD_EARLY; now = LiveOptions.recordEarly(c); labels = null }
            RECORD_LATE_ROW -> { values = LiveOptions.RECORD_LATE; now = LiveOptions.recordLate(c); labels = null }
            KEEP_DAYS_ROW -> { values = LiveOptions.KEEP_DAYS; now = LiveOptions.keepDays(c); labels = null }
            KEEP_SHOW_ROW -> { values = LiveOptions.KEEP_SHOW; now = LiveOptions.keepPerShow(c); labels = null }
            HISTORY_ROW -> { values = LiveOptions.HISTORY_MAX; now = LiveOptions.historyMax(c); labels = null }
            OPACITY_ROW -> { values = LiveOptions.PANEL_OPACITY; now = LiveOptions.panelOpacity(c); labels = null }
            TEXT_SCALE_ROW -> { values = LiveOptions.TEXT_SCALES; now = LiveOptions.textChoice(c); labels = null }
            AGE_ROW -> { values = LiveOptions.AGE_LOCKS; now = LiveOptions.ageLock(c); labels = null }
            KIDS_LIMIT_ROW -> { values = LiveFamily.LIMITS; now = LiveFamily.limit(c); labels = null }
            KIDS_BEDTIME_ROW -> { values = LiveFamily.BEDTIMES; now = LiveFamily.bedtime(c); labels = null }
            KIDS_AGE_ROW -> { values = LiveFamily.KIDS_AGES; now = LiveFamily.kidsAge(c); labels = null }
            else -> return false
        }
        if (values != null) {       // numbers: each one worded as the row words it, the one in use found by value
            labels = arrayOfNulls(values.size)
            var at = 0
            for (i in values.indices) {
                labels[i] = numberName(id, values[i])
                if (values[i] == now) at = i
            }
            now = at
        }
        LiveChooser.showWords(c, rowLabel(id), labels!!, details(id), now, false, LiveChooser.Picked { i ->
            when (id) {
                FORMAT_ROW -> { LiveOptions.setFormat(c, FORMATS[i]); live.playbackChanged() }
                BUFFER_ROW -> { LiveOptions.setBuffer(c, i); live.playbackChanged() }
                CHANNEL_SORT_ROW -> { LiveOptions.setChannelSort(c, i); view.sortChanged() }
                CATEGORY_SORT_ROW -> { LiveOptions.setCategorySort(c, if (i == 1) LiveOptions.BY_NAME else LiveOptions.PROVIDER); view.sortChanged() }
                REMIND_AUTO_ROW -> LiveOptions.setRemind(c, LiveOptions.remindLead(c), i == 1)
                HOME_ROW -> LiveOptions.setHomeOnStart(c, i == 1)
                MATCH_ROW -> setMatchAlerts(c, i == 1)
                MATCH_STYLE_ROW -> LiveOptions.setMatchCard(c, i == 1)
                GUIDE_FOCUS_ROW -> guideLook(c, "guideSoft", i == 0)
                GUIDE_LOGOS_ROW -> guideLook(c, "guideBigLogos", i == 0)
                GUIDE_SIZE_ROW -> sizeGuide(c, i == 1)
                GUIDE_ALIGN_ROW -> { LiveOptions.setGuideLogosLeft(c, i == 0); view.invalidate() }
                PLAYER_LOGO_ROW -> { LiveOptions.setPlayerLogoSteady(c, i == 0); view.invalidate() }
                CATCHUP_BAR_ROW -> { LiveOptions.setCatchupBar(c, i == 0); view.invalidate() }
                MULTI_OK_ROW -> LiveOptions.setMultiOkFull(c, i == 0)
                MISSED_ROW -> LiveOptions.setMissedShows(c, i)
                LIMIT_ROW -> LiveOptions.setStreamLimit(c, i)
                RECORD_OFF_ROW -> LiveOptions.setRecordOff(c, i)
                CATCHUP_NEXT_ROW -> LiveOptions.setCatchupNext(c, i)
                LOGO_SOURCE_ROW -> setLogoSource(c, i)
                CHANNEL_MARK_ROW -> { LiveOptions.setChannelMark(c, i); view.invalidate() }
                GUIDE_HOURS_ROW -> LiveOptions.setGuideHours(c, values!![i])
                PAST_DAYS_ROW -> LiveOptions.setPastDays(c, values!![i])
                DAYS_AHEAD_ROW -> LiveOptions.setDaysAhead(c, values!![i])
                GUIDE_SHIFT_ROW -> shiftGuide(c, values!![i])
                REMIND_LEAD_ROW -> {
                    LiveOptions.setRemind(c, values!![i], LiveOptions.remindAuto(c))
                    LiveSchedule.armAll(c)
                }
                RECORD_EARLY_ROW -> {
                    LiveOptions.setRecordPadding(c, values!![i], LiveOptions.recordLate(c))
                    LiveSchedule.armAll(c)     // the recordings set: their alarms that much earlier
                }
                RECORD_LATE_ROW -> LiveOptions.setRecordPadding(c, LiveOptions.recordEarly(c), values!![i])
                KEEP_DAYS_ROW -> LiveOptions.setKeepDays(c, values!![i])
                KEEP_SHOW_ROW -> LiveOptions.setKeepPerShow(c, values!![i])
                HISTORY_ROW -> {
                    LiveOptions.setHistoryMax(c, values!![i])
                    Xtream.trimRecent(c)
                    view.historyChanged()
                }
                OPACITY_ROW -> {
                    LiveOptions.setPanelOpacity(c, values!![i])
                    opacity = LiveOptions.panelOpacity(c)
                }
                TEXT_SCALE_ROW -> { textScale(values!![i]); return@Picked }
                KIDS_LIMIT_ROW -> { val v = values!![i]; family(Runnable { LiveFamily.setLimit(context(), v) }); return@Picked }
                KIDS_BEDTIME_ROW -> { val v = values!![i]; family(Runnable { LiveFamily.setBedtime(context(), v) }); return@Picked }
                KIDS_AGE_ROW -> { val v = values!![i]; family(Runnable { LiveFamily.setKidsAge(context(), v) }); return@Picked }
                else -> {      // AGE_ROW: a lock needs the parents' PIN; set one first when there's none
                    val age = values!![i]
                    if (age > 0 && !LiveOptions.hasPin(c)) {
                        view.askNewPin {
                            LiveOptions.setAgeLock(context(), age)
                            announce()
                            view.invalidate()
                        }
                        return@Picked
                    }
                    LiveOptions.setAgeLock(c, age)
                }
            }
            announce()
            view.invalidate()
        })
        return true
    }


    /**
     * Search: a few letters, then the settings whose name (or section's) has them; one goes straight there, several
     * are listed ("Section  ›  Setting") to pick from.
     */
    private fun search() {
        val c = context()
        LiveNamePad.ask(c, Ui.tr("Buscar nos ajustes", "Search settings"), "", LiveNamePad.Done { typed ->
            val q = Xtream.fold(typed)
            if (q.isEmpty()) return@Done
            val ids: MutableList<Int> = ArrayList()
            val names: MutableList<String> = ArrayList()
            for (s in SECTION_ROWS.indices) {
                var group = ""
                for (id in rowsOf(s)) {
                    if (head(id)) group = rowLabel(id)
                    if (id == RESET_ROW || head(id) || ids.contains(id)) continue
                    val label = rowLabel(id)
                    if (!LiveSettingsHome.found(q, label, sectionName(s), group)) continue
                    ids.add(id)
                    names.add(sectionName(s) + "  ›  " + label)
                }
            }
            if (ids.isEmpty()) {
                view.notices.flash(Ui.tr("Nenhum ajuste com esse nome", "No setting by that name"))
                return@Done
            }
            onSearch = false
            if (ids.size == 1) {
                showRow(ids[0])
                view.invalidate()
                return@Done
            }
            LiveSheet.menu(c).asList()
                .setTitle(Ui.tr("Ajustes encontrados", "Settings found"))
                .setItems(names.toTypedArray(), DialogInterface.OnClickListener { d, which ->
                    showRow(ids[which])
                    view.invalidate()
                })
                .show()
        })
    }





    private fun askReset(c: Context, s: Int) {
        LiveSheet.menu(c)
            .setTitle(sectionName(s))
            .setMessage(Ui.tr("Os ajustes desta seção voltam a como eram. O PIN, as contas e as listas ficam.",
                "This section's settings go back to how they first were. Your PIN, accounts and lists stay."))
            .setIcons("history", "close")
            .setItems(arrayOf(Ui.tr("Voltar ao padrão", "Reset"), Ui.tr("Cancelar", "Cancel")), DialogInterface.OnClickListener { d, which ->
                if (which != 0) return@OnClickListener
                reset(c, s)
                view.notices.flash(Ui.tr("Seção de volta ao padrão", "Section reset"))
                view.invalidate()
            })
            .show()
    }

    private fun reset(c: Context, s: Int) {
        when (s) {
            0 -> {     // Playback
                LiveOptions.forget(c, "format", "buffer", "liveReserve", "growReserve", "rewindAny", "bridgeDrops", "frameRate", "passthrough", "audioLanguage", "tunneling", "merge")
                live.playbackChanged()
                live.relist()
                LiveOptions.forget(c, "playerButtons", "okOnBar", "streamLine", "streamDetails", "titleScroll", "troubleHelp", "playerStays", "playerOrder", "rewindInto", "catchUpSpeed", "smallPicture", "tuneCard", "pastButtons")
                LiveOptions.forget(c, "multiOkFull", "multiFreeze", "catchupBar", "catchupNext", "homeOnStart", "ccSize", "ccColor", "ccStyle")
                LiveOptions.setStartOnBoot(c, false)
                LiveOptions.setStartOnWake(c, false)
                LiveOptions.setHomePreviews(c, true)
                live.setSubtitlesOn(false)
                view.subtitles.captionsChanged()
            }
            1 -> {     // Channels and categories
                LiveOptions.forget(c, "channelSort", "categorySort", "suggestFavorites")
                LiveOptions.setCountryTags(c, true)
                LiveOptions.setVoiceChannels(c, true)
                LiveOptions.setResolutionBadges(c, true)
                if (LiveOptions.logoSource(c) != LiveOptions.LOGOS_PROVIDER) setLogoSource(c, LiveOptions.LOGOS_PROVIDER)
                view.sortChanged()
            }
            2 -> {     // Guide
                LiveOptions.forget(c, "guideHours", "pastDays", "fullGuide", "daysAhead", "guideOnStart", "guideLogosLeft", "guideSoft", "guideBigLogos", "guideGrey", "guideStatus", "guideTags", "workOutRepeats", "correctTags", "premieres")
                view.restyle()
                if (LiveOptions.guideShiftMinutes(c) != 0) shiftGuide(c, 0)
                if (LiveOptions.guideCompact(c)) sizeGuide(c, false)
                view.guideShows.guideReplaced()
            }
            DESIGN_SECTION -> {
                LiveTheme.resetAll(c)
                LiveOptions.forget(c, "panelOpacity", "playerLogoSteady", "shortSettings", "homeGround")
                LiveTheme.groundOn = true
                opacity = LiveOptions.panelOpacity(c)
                LiveTheme.applyFonts(c)
                view.restyle()
            }
            REMINDERS_SECTION -> {
                LiveOptions.setRemind(c, 1, false)
                setMatchAlerts(c, false)
                LiveOptions.setMatchCard(c, false)
                LiveOptions.setRemindWatching(c, false)
                LiveOptions.setScores(c, true)
                LiveOptions.setGoalAlerts(c, true)
                LiveSchedule.armAll(c)
            }
            RECORDINGS_SECTION -> {     // the recordings' times (never the recordings)
                LiveOptions.setRecordPadding(c, 0, 2)
                LiveOptions.forget(c, "recordOff", "streamLimit", "attention", "missedShows")
                LiveSchedule.armAll(c)
            }
            PARENTAL_SECTION -> {     // the age lock and the profiles' options (never the PIN)
                LiveOptions.forget(c, "ageLock", "askProfile", "historyMax")
                view.historyChanged()
            }
            else -> {
            }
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


    /** Into a group, or More settings. */
    private fun openGroup(id: Int) {
        group = id
        show(ROWS, 0)
    }

    private fun activate() {
        val c = context()
        if (screen == ROWS && group(id())) {
            openGroup(id())
            return
        }
        if (id() == STYLE_ROW) {
            openGallery(true)
            return
        }
        if (screen == ROWS && choose(c, id())) return
        if (screen == FOLLOWING) {      // stop following it
            val term = following[focus]
            LiveFollow.remove(c, term)
            view.notices.flash(Ui.tr("Deixou de seguir ", "Not following ") + term)
            following = LiveFollow.all(c)
            if (following.isEmpty()) showRow(FOLLOW_ROW)
            else show(FOLLOWING, Math.min(focus, following.size - 1))
            return
        }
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
        when (id()) {
            CHECK_ROW -> {
                pages.openCheck()
                show(CHECK, 0)
            }
            GUIDE_PAGE_ROW -> {
                pages.openGuide()
                show(GUIDE_PAGE, 0)
            }
            FORMAT_ROW, BUFFER_ROW, FRAME_RATE_ROW, REWIND_ANY_ROW, PASSTHROUGH_ROW, AUDIO_LANG_ROW, TUNNELING_ROW, MERGE_ROW,
            CHANNEL_SORT_ROW, CATEGORY_SORT_ROW, COUNTRY_ROW, HIDE_NO_GUIDE_ROW, KEEP_PAST_ROW, BREAKS_ROW, BREAKS_AUTO_ROW,
            PREVIEW_CHANNEL_ROW, MULTI_CHIP_ROW, CLOSE_GAMES_ROW, ALERTS_HOME_ROW, ALERTS_QUIET_ROW, MATCH_CENTRE_ROW, SMART_ROW,
            SMART_FOLLOW_ROW, SMART_NEW_ROW, CATCHUP_TABLE_ROW, MATCH_NAMES_ROW, HD_TWINS_ROW, AVOID_BAD_ROW, BRIDGE_ROW, GROW_ROW, CLASHES_ROW,
            RECORD_DRIVE_ROW, VOICE_ROW, VOICE_COMMANDS_ROW, RES_BADGE_ROW, STREAM_BADGES_ROW, BADGE_LOOK_ROW, GUIDE_SEARCH_ROW,
            GUIDE_PANEL_ROW, HIGH_CONTRAST_ROW, HOME_GROUND_ROW, UNRATED_ROW, COMMUNITY_ON_ROW, GUIDE_ALIGN_ROW, CATCHUP_BAR_ROW, CATCHUP_NEXT_ROW,
            RECORD_OFF_ROW, LIMIT_ROW, ATTENTION_ROW, MISSED_ROW, MULTI_OK_ROW, MULTI_FREEZE_ROW, SHORT_ROW, SUGGEST_ROW,
            OK_OPENS_ROW, STREAM_LINE_ROW, TROUBLE_ROW, REWIND_INTO_ROW, SMALL_PIC_ROW, TUNE_CARD_ROW, PAST_BUTTONS_ROW, SPEED_ROW,
            RESERVE_ROW, TITLE_ROW, PLAYER_STAYS_ROW, HIDE_ALL_ROW, TAGS_ROW, REPEATS_ROW, CORRECT_ROW, FIRSTS_ROW, SNOOZE_ROW,
            BEST_ROW, WARN_ROW, TELL_ROW, PLAYER_LOGO_ROW, LOGO_SOURCE_ROW, CHANNEL_MARK_ROW, GUIDE_HOURS_ROW, PAST_DAYS_ROW,
            GUIDE_START_ROW, FULL_GUIDE_ROW, DAYS_AHEAD_ROW, GUIDE_SHIFT_ROW, BOOT_ROW, WAKE_ROW, HOME_ROW, MATCH_ROW,
            MATCH_STYLE_ROW, REMIND_WATCHING_ROW, SCORES_ROW, SPOILER_GUARD_ROW, MOMENTS_TIMING_ROW, UP_NEXT_ROW, GOALS_ROW,
            MATCH_NEWS_ROW, RED_CARD_ROW, GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_GREY_ROW, GUIDE_STATUS_ROW,
            AGE_ROW, KIDS_LIMIT_ROW, KIDS_BEDTIME_ROW, KIDS_AGE_ROW, PREVIEW_ROW, REMIND_LEAD_ROW, RECORD_EARLY_ROW,
            RECORD_LATE_ROW, KEEP_DAYS_ROW, KEEP_SHOW_ROW, REMIND_AUTO_ROW, THEME_ROW, STYLE_ROW, NIGHT_ROW, CUSTOM_BG_ROW,
            CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW, MORNING_ROW, LATE_ROW,
            OPACITY_ROW, TEXT_SCALE_ROW, HISTORY_ROW, CC_ON_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> cycle(1)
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
            FOLLOW_ROW -> {
                following = LiveFollow.all(c)
                if (following.isEmpty()) view.notices.flash(Ui.tr("Nada seguido: busque um time ou programa e escolha Seguir.",
                    "Nothing followed yet: search for a team or a show and pick Follow."))
                else show(FOLLOWING, 0)
            }
            SERIES_ROW, SERIES_RECORD_ROW -> {
                listRecordings = id() == SERIES_RECORD_ROW
                series = series(c, listRecordings)
                if (series.isEmpty()) view.notices.flash(Ui.tr("Nenhuma série: OK num programa futuro no guia → Todos os episódios…",
                    "No series yet: OK on a later show in the guide → Every episode…"))
                else show(SERIES, 0)
            }
            SCHEDULE_ROW, RECORD_LIST_ROW -> {
                listRecordings = id() == RECORD_LIST_ROW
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
            RESET_ROW -> askReset(c, section)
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
            ASK_PROFILE_ROW -> {
                LiveOptions.setAskProfile(c, !LiveOptions.askProfile(c))
                announce()
            }
            PLAYLISTS_ROW -> LivePlaylistsPage(c, view, live).show()
            ADD_PLAYLIST_ROW -> {
                view.leaveSettings()
                live.addPlaylist()
            }
            else -> {
                // With a PIN, signing out asks for it too (otherwise it'd be a way around the lock).
                if (LiveOptions.hasPin(c) && !live.isUnlocked()) view.askPin({ live.unlock(); view.confirmSignOut() }, null)
                else view.confirmSignOut()
            }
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

    /** Test hook: the Guide sources menu. */
    fun testGuideSources() {
        guideSources(false)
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
        Thread { Xtream.saveFavorites(app, list) }.start()
    }

    /** TalkBack reads the focused row and its value. */
    override fun announce() {
        if (screen == ROWS && firstValues != null && count() > 0) {     // its dot, at once
            val first: String? = firstValues!!.get(id())
            if (first != null && first == computeRowValue(id())) changed.remove(id())
            else if (first != null) changed.add(id())
        }
        if (count() == 0 || screen == MAIN || screen == CHECK || screen == GUIDE_PAGE || screen == GALLERY) return
        LiveSpeech.say(view, label(focus) + ", " + value(focus))
    }
}
