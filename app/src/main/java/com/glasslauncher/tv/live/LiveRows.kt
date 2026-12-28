package com.glasslauncher.tv.live

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.SparseArray
import java.io.File
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Live TV's settings themselves: each one's name, value, what it does and how it changes, by section, without any screen.
 * Live TV draws them its own way (LiveSettings) and Glassio's Settings lists them among its own (LiveRowsService): one
 * set of rows, so the two can't differ. What a change needs of the screen goes through [on].
 */
internal abstract class LiveRows {
    /** What the rows ask of the screen they're on; with none (Glassio's Settings), nothing but what's saved changes. */
    interface On {
        val context: Context
        fun favorites(): List<Xtream.Channel>
        fun providerCategories(): List<Xtream.Category>
        fun flash(text: String?)
        fun invalidate() {}
        fun postDelayed(r: Runnable, ms: Long) {}
        fun restyle() {}
        fun themeChanged() {}
        fun guideReplaced() {}
        fun historyChanged() {}
        fun sortChanged() {}
        fun captionsChanged() {}
        fun askNewPin(done: Runnable)
        fun askPin(ok: Runnable, cancel: Runnable?)
        fun isUnlocked(): Boolean = false
        fun unlock() {}
        fun playbackChanged() {}
        fun relist() {}
        fun logoSourceChanged() {}
        fun updateGuide(now: Boolean) {}
        fun recreate() {}
        fun clearAudioLanguage()
        fun setSubtitlesOn(on: Boolean)
    }

    protected abstract val on: On
    protected var section = 0
    /** The background's opacity in percent (Settings background), read when the settings open. */
    protected var opacity = 50

    /** Whether `id` changes with ◀ ▶ (a few do without being steps in Live TV's own list). */
    protected fun changesHere(id: Int): Boolean = changes(id) || id == AUDIO_LANG_ROW || id == GUIDE_SHIFT_ROW || id == REWIND_ANY_ROW || id == ASK_PROFILE_ROW

    /** Settings that open something in Live TV: the designs with their pictures. */
    protected fun opens(id: Int): Boolean = id == STYLE_ROW || id == MORNING_ROW || id == NIGHT_ROW || id == LATE_ROW || partOf(id) >= 0 || id == RESET_ROW || id == THEME_ROW && !ownColor()

    /** Settings only the parents' PIN changes: a Kids profile can't loosen its own. */
    protected fun behindPin(id: Int): Boolean = id == AGE_ROW || id == UNRATED_ROW || id == KIDS_LIMIT_ROW || id == KIDS_BEDTIME_ROW || id == KIDS_AGE_ROW

    /** All of setting `id`'s choices in words, in the order change() goes through them (computeRowValue is one of them); none for an on/off one. */
    protected fun choices(id: Int): List<String> {
        fun names(n: Int, name: (Int) -> String) = List(n, name)
        fun numbers(values: IntArray) = values.map { numberName(id, it) }
        val off = Ui.tr("Desligado", "Off")
        return when (id) {
            OK_OPENS_ROW -> listOf(Ui.tr("Barra", "Bar"), Ui.tr("Botões", "Buttons"))
            STREAM_LINE_ROW -> names(3) { streamLineName(it) }
            TITLE_ROW -> listOf(Ui.tr("Duas linhas", "Two lines"), Ui.tr("Rolando", "Scroll"))
            SPEED_ROW -> names(3) { speedName(it) }
            RESERVE_ROW -> LiveOptions.RESERVES.map { if (it == 0) Ui.tr("Desligada", "Off") else "$it s" }
            PLAYER_STAYS_ROW -> LiveOptions.STAYS.map { "$it s" }
            TAGS_ROW -> names(3) { tagsName(it) }
            SNOOZE_ROW -> LiveOptions.SNOOZE.map { snoozeName(it) }
            FORMAT_ROW -> listOf(Ui.tr("Automático", "Automatic"), "MPEG-TS", "HLS")
            BUFFER_ROW -> LiveOptions.BUFFERS.map { bufferName(it) }
            CHANNEL_SORT_ROW -> listOf(Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por número", "By number"), Ui.tr("Por nome (A–Z)", "By name (A–Z)"))
            CATEGORY_SORT_ROW -> listOf(Ui.tr("Ordem do provedor", "Provider's order"), Ui.tr("Por nome (A–Z)", "By name (A–Z)"))
            GROUP_SORT_ROW -> names(4) { groupSortName(it) }
            REMIND_AUTO_ROW -> listOf(Ui.tr("Perguntar", "Ask"), Ui.tr("Mudar de canal sozinho", "Switch automatically"))
            HOME_ROW -> listOf(Ui.tr("Último canal", "Last channel"), Ui.tr("Início", "Home"))
            MATCH_ROW -> listOf(Ui.tr("Só ao vivo", "Live events only"), Ui.tr("Todas as exibições", "All airings"))
            MATCH_STYLE_ROW -> listOf(Ui.tr("Todos os canais", "Every channel"), Ui.tr("Um aviso", "A card"))
            GUIDE_FOCUS_ROW -> listOf(Ui.tr("Suave", "Soft"), Ui.tr("Cheio", "Filled"))
            GUIDE_LOGOS_ROW -> listOf(Ui.tr("Grandes", "Large"), Ui.tr("Pequenos", "Small"))
            GUIDE_SIZE_ROW -> listOf(Ui.tr("Confortável", "Comfortable"), Ui.tr("Compacto", "Compact"))
            GUIDE_ALIGN_ROW -> listOf(Ui.tr("À esquerda", "Left"), Ui.tr("No centro", "Centered"))
            GUIDE_PANEL_ROW -> listOf(Ui.tr("Painel", "Panel"), Ui.tr("Lista", "List"))
            GUIDE_SEARCH_ROW -> listOf(Ui.tr("Tela cheia", "Full screen"), Ui.tr("Caixa simples", "Simple box"))
            PLAYER_LOGO_ROW -> listOf(Ui.tr("No centro, fixo", "Centered, steady"), Ui.tr("Junto ao texto", "With the text"))
            CATCHUP_NEXT_ROW -> names(3) { catchupNextName(it) }
            MULTI_OK_ROW -> listOf(Ui.tr("Tela cheia", "Full screen"), Ui.tr("Escolher o canal", "Pick a channel"))
            MISSED_ROW -> names(3) { missedName(it) }
            LIMIT_ROW -> names(3) { limitName(it) }
            RECORD_OFF_ROW -> names(3) { recordOffName(it) }
            CHANNEL_MARK_ROW -> names(3) { channelMarkName(it) }
            LOGO_SOURCE_ROW -> names(3) { logoSourceName(it) }
            MOMENTS_TIMING_ROW -> LiveOptions.MOMENTS_SHIFT.map { momentsName(it) }
            AUDIO_LANG_ROW -> listOf(Ui.tr("Automático", "Automatic"), computeRowValue(id)).distinct()
            CC_SIZE_ROW -> names(LiveOptions.CC_SIZES.size) { ccName(id, it) }
            CC_COLOR_ROW -> names(LiveOptions.CC_COLORS.size) { ccName(id, it) }
            CC_STYLE_ROW -> names(LiveOptions.CC_STYLES) { ccName(id, it) }
            THEME_ROW -> if (ownColor()) names(LiveTheme.COUNT) { LiveTheme.name(it) } else emptyList()
            GUIDE_HOURS_ROW -> numbers(LiveOptions.GUIDE_HOURS)
            PAST_DAYS_ROW -> numbers(LiveOptions.PAST_DAYS)
            DAYS_AHEAD_ROW -> numbers(LiveOptions.DAYS_AHEAD)
            GUIDE_SHIFT_ROW -> numbers(LiveOptions.GUIDE_SHIFTS)
            REMIND_LEAD_ROW -> numbers(LiveOptions.REMIND_LEAD)
            RECORD_EARLY_ROW -> numbers(LiveOptions.RECORD_EARLY)
            RECORD_LATE_ROW -> numbers(LiveOptions.RECORD_LATE)
            KEEP_DAYS_ROW -> numbers(LiveOptions.KEEP_DAYS)
            KEEP_SHOW_ROW -> numbers(LiveOptions.KEEP_SHOW)
            HISTORY_ROW -> numbers(LiveOptions.HISTORY_MAX)
            OPACITY_ROW -> numbers(LiveOptions.PANEL_OPACITY)
            TEXT_SCALE_ROW -> numbers(LiveOptions.TEXT_SCALES)
            AGE_ROW -> LiveOptions.AGE_LOCKS.map { if (it <= 0) off else "$it+" }
            KIDS_LIMIT_ROW -> numbers(LiveFamily.LIMITS)
            KIDS_BEDTIME_ROW -> numbers(LiveFamily.BEDTIMES)
            KIDS_AGE_ROW -> numbers(LiveFamily.KIDS_AGES)
            else -> emptyList()
        }
    }

    /** A setting changed: said, its dot kept right. */
    protected open fun announce() {}

    /** Reading the first values: this in place of the app's own (nothing saved in it). */
    protected var fresh: Context? = null

    /** The app as on its first day: its settings' files and flags empty. */
    private class Fresh(c: Context) : ContextWrapper(c.applicationContext) {
        override fun getApplicationContext(): Context {
            return this
        }

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            return super.getSharedPreferences(if (name.startsWith("live-")) "first-day" else name, mode)
        }

        override fun getFilesDir(): File {
            val dir = File(cacheDir, "first-day")
            dir.mkdirs()
            return dir
        }
    }

    /** The setting row `i` (a section's ROWS id). */
    protected fun rowLabel(i: Int): String {
        return when (i) {
            PLAYER_BUTTONS_ROW -> Ui.tr("Botões do player", "Player buttons")
            OK_OPENS_ROW -> Ui.tr("OK abre em", "OK opens on")
            STREAM_LINE_ROW -> Ui.tr("Detalhes do sinal na barra", "Stream details on the bar")
            SETTINGS_TRAY_ROW -> Ui.tr("Botão de ajustes abre os do player", "Settings button opens the player's")
            INFO_PICTURE_ROW -> Ui.tr("Foto do programa nos menus", "Show's picture in menus")
            TROUBLE_ROW -> Ui.tr("Ajuda quando um canal fica parando", "Help when a channel keeps stopping")
            REWIND_INTO_ROW -> Ui.tr("Voltar até a reprise", "Rewind into catch-up")
            SMALL_PIC_ROW -> Ui.tr("Imagem menor ao lado do menu", "Smaller picture beside the menu")
            OPENING_ROW -> Ui.tr("Tela de abertura", "Loading screen")
            CHANGE_ROW -> Ui.tr("Tela ao trocar de canal", "Loading screen between channels")
            TUNE_CARD_ROW -> Ui.tr("Cartão do canal ao sintonizar", "Channel card after tuning")
            PAST_BUTTONS_ROW -> Ui.tr("Os mesmos botões nas reprises", "Same buttons on past shows")
            SPEED_ROW -> Ui.tr("Alcançar o ao vivo mais rápido", "Catch up faster")
            RESERVE_ROW -> Ui.tr("Reserva ao vivo", "Live reserve")
            TITLE_ROW -> Ui.tr("Títulos longos", "Long titles")
            PLAYER_STAYS_ROW -> Ui.tr("O player fica na tela", "Player stays up")
            HIDE_ALL_ROW -> Ui.tr("Ocultar em todo lugar", "Hide everywhere")
            TAGS_ROW -> Ui.tr("Etiquetas do guia", "Guide tags")
            REPEATS_ROW -> Ui.tr("Descobrir as reprises", "Work out repeats")
            CORRECT_ROW -> Ui.tr("Corrigir etiquetas erradas", "Correct wrong tags")
            DATES_ROW -> Ui.tr("Conferir as datas de estreia", "Check air dates")
            KICKS_ROW -> Ui.tr("AO VIVO pela hora do jogo", "Live by kick-off time")
            FIRSTS_ROW -> Ui.tr("Estreias e finais", "Premieres and finales")
            SNOOZE_ROW -> Ui.tr("Adiar um lembrete", "Reminder snooze")
            BEST_ROW -> Ui.tr("O melhor canal para os jogos", "Best channel for matches")
            WARN_ROW -> Ui.tr("Avisar antes de mudar de lista", "Warn before switching")
            TELL_ROW -> Ui.tr("Avisar das outras listas", "Tell me about other playlists")

            SUGGEST_ROW -> Ui.tr("Sugerir favoritos", "Suggest favorites")
            FORMAT_ROW -> Ui.tr("Formato do vídeo", "Stream format")
            BUFFER_ROW -> Ui.tr("Buffer", "Buffer")
            FRAME_RATE_ROW -> Ui.tr("Taxa de quadros automática", "Auto frame rate")
            REWIND_ANY_ROW -> Ui.tr("Voltar em qualquer canal", "Rewind any channel")
            PASSTHROUGH_ROW -> Ui.tr("Áudio direto (passthrough)", "Audio passthrough")
            AUDIO_LANG_ROW -> Ui.tr("Idioma do áudio", "Audio language")
            TUNNELING_ROW -> Ui.tr("Reprodução em túnel", "Tunneled playback")
            MERGE_ROW -> Ui.tr("Juntar canais parecidos", "Merge similar channels")
            GUIDE_HOURS_ROW -> Ui.tr("Atualizar o guia a cada", "Update the guide every")
            PAST_DAYS_ROW -> Ui.tr("Dias passados no guia", "Past days to keep in the guide")
            GUIDE_START_ROW -> Ui.tr("Atualizar o guia ao abrir", "Update the guide on start")
            FULL_GUIDE_ROW -> Ui.tr("Guia completo (XMLTV)", "Full guide (XMLTV)")
            MATCH_CENTRE_ROW -> Ui.tr("Central da partida", "Match Centre")
            SMART_ROW -> Ui.tr("Canais inteligentes", "Smart channels")
            SMART_FOLLOW_ROW -> Ui.tr("Ao vivo dos times que você segue", "Live from teams you follow")
            SMART_NEW_ROW -> Ui.tr("Episódios novos hoje", "New episodes tonight")
            SMART_ADD_ROW -> Ui.tr("Adicionar um canal inteligente", "Add a Smart channel")
            KEEP_PAST_ROW -> Ui.tr("Guardar programas passados", "Keep past shows through updates")
            CATCHUP_TABLE_ROW -> Ui.tr("Mais passado nos canais com reprise", "Older shows on catch-up channels")
            FAST_GUIDE_ROW -> Ui.tr("Leitor rápido do guia", "Fast guide reader")
            MATCH_NAMES_ROW -> Ui.tr("Achar o guia pelo nome", "Find guides by channel name")
            HD_TWINS_ROW -> Ui.tr("Versão HD dos canais SD", "HD versions of SD channels")
            GROW_ROW -> Ui.tr("Reserva maior após paradas", "Longer reserve after stops")
            BRIDGE_ROW -> Ui.tr("Emendar quedas curtas", "Bridge short drops")
            AVOID_BAD_ROW -> Ui.tr("Evitar fontes com problemas", "Avoid sources that keep failing")
            CLASHES_ROW -> Ui.tr("Avisar sobre conflitos de gravação", "Warn about recording clashes")
            RECORD_DRIVE_ROW -> Ui.tr("Gravar no drive USB", "Record to a USB drive")
            DAYS_AHEAD_ROW -> Ui.tr("Dias à frente no guia", "Days ahead in the guide")
            GUIDE_SHIFT_ROW -> Ui.tr("Ajustar o horário do guia", "Guide time offset")
            GUIDE_FOCUS_ROW -> Ui.tr("Foco do guia", "Guide focus")
            GUIDE_LOGOS_ROW -> Ui.tr("Logos do guia", "Guide logos")
            GUIDE_GREY_ROW -> Ui.tr("Espaços cinza no guia", "Grey placeholders")
            GUIDE_STATUS_ROW -> Ui.tr("Linha de estado do guia", "Guide status line")
            GUIDE_SIZE_ROW -> Ui.tr("Tamanho do guia", "Guide size")
            GUIDE_ALIGN_ROW -> Ui.tr("Logos e nomes no guia", "Logos and names in the guide")
            PLAYER_LOGO_ROW -> Ui.tr("Logo no player", "Logo in the player")
            CATCHUP_NEXT_ROW -> Ui.tr("A seguir nas reprises", "Up next on catch-up")
            ATTENTION_ROW -> Ui.tr("Problemas em Gravações", "Problems in Recordings")
            PLACES_ROW -> Ui.tr("Continuar gravações de onde parou", "Resume recordings")
            MISSED_ROW -> Ui.tr("Gravações perdidas", "Missed recordings")
            LIMIT_ROW -> Ui.tr("Sem canal livre na conta", "When there's no stream to spare")
            RECORD_OFF_ROW -> Ui.tr("TV desligada durante uma gravação", "TV turned off while recording")
            LOGO_SOURCE_ROW -> Ui.tr("Logos dos canais", "Channel logos")
            CHANNEL_MARK_ROW -> Ui.tr("Ao lado do nome do canal", "Beside the channel's name")
            GUIDE_SOURCE_ROW -> Ui.tr("Fontes do guia", "Guide sources")
            GUIDE_NOW_ROW -> Ui.tr("Atualizar o guia completo agora", "Update the full guide now")
            BOOT_ROW -> Ui.tr("Abrir quando a TV liga", "Open when the TV starts")
            WAKE_ROW -> Ui.tr("Abrir quando a TV acorda", "Open when the TV wakes up")
            HOME_ROW -> Ui.tr("Abrir em", "Open on")
            PREVIEW_ROW -> Ui.tr("Prévias no Início", "Previews on the home screen")
            CHANNEL_SORT_ROW -> Ui.tr("Ordenar canais", "Sort channels")
            CATEGORY_SORT_ROW -> Ui.tr("Ordenar categorias", "Sort categories")
            COUNTRY_ROW -> Ui.tr("Etiquetas de país", "Country tags")
            BY_COUNTRY_ROW -> Ui.tr("Categorias por país", "Categories by country")
            FOLD_ROW -> Ui.tr("Recolher categorias", "Fold categories")
            GROUP_SORT_ROW -> Ui.tr("Ordenar grupos", "Sort groups")
            JOIN_ROW -> Ui.tr("Juntar categorias repetidas", "Join duplicate categories")
            VOICE_ROW -> Ui.tr("Canais por voz e na busca da TV", "Channels by voice and TV search")
            VOICE_COMMANDS_ROW -> Ui.tr("Comandos de voz", "Voice commands")
            RES_BADGE_ROW -> Ui.tr("Selos de resolução", "Resolution badges")
            HAND_GUIDES_ROW -> Ui.tr("Guias escolhidos à mão", "Guides chosen by hand")
            GUIDE_SEARCH_ROW -> Ui.tr("Busca do guia", "Guide search")
            GUIDE_PANEL_ROW -> Ui.tr("Painel do guia", "Guide panel")
            SCHEDULE_ROW -> Ui.tr("Lembretes marcados", "Reminders set")
            RECORD_LIST_ROW -> Ui.tr("Gravações marcadas", "Scheduled recordings")
            RECORDINGS_ROW -> Ui.tr("Programas gravados", "Recorded shows")
            REMIND_LEAD_ROW -> Ui.tr("Lembrar antes", "Remind me before")
            RECORD_EARLY_ROW -> Ui.tr("Começar a gravar", "Start recordings")
            RECORD_LATE_ROW -> Ui.tr("Continuar gravando", "Keep recording")
            KEEP_DAYS_ROW -> Ui.tr("Apagar gravações antigas", "Delete old recordings")
            KEEP_SHOW_ROW -> Ui.tr("Guardar por programa", "Keep per show")
            HIDE_NO_GUIDE_ROW -> Ui.tr("Ocultar canais sem guia", "Hide channels with no guide")
            LOCK_ADULT_ROW -> Ui.tr("Bloquear categorias adultas", "Lock adult categories")
            SERIES_ROW -> Ui.tr("Lembretes de séries", "Series reminders")
            SERIES_RECORD_ROW -> Ui.tr("Gravações de séries", "Series recordings")
            FOLLOW_ROW -> Ui.tr("Seguindo", "Following")
            MATCH_ROW -> Ui.tr("Alertas de jogos", "Match alerts")
            MATCH_STYLE_ROW -> Ui.tr("Alerta de jogo mostra", "A match alert shows")
            REMIND_WATCHING_ROW -> Ui.tr("Lembrar no canal que estou vendo", "Remind me on the channel I'm watching")
            SCORES_ROW -> Ui.tr("Placar ao vivo", "Live scores")
            SPOILER_GUARD_ROW -> Ui.tr("Esconder placar nas reprises", "Hide scores on catch-up")
            MOMENTS_TIMING_ROW -> Ui.tr("Momentos: quando", "Moments timing")
            UP_NEXT_ROW -> Ui.tr("Cartão A seguir", "Up next card")
            BREAKS_ROW -> Ui.tr("Achar os intervalos comerciais", "Find ad breaks")
            BREAKS_AUTO_ROW -> Ui.tr("Pular os intervalos sozinho", "Skip ad breaks by themselves")
            PREVIEW_CHANNEL_ROW -> Ui.tr("Prévia do canal no guia", "Channel preview in the guide")
            MULTI_OK_ROW -> Ui.tr("OK na Multivisão", "OK in Multiview")
            MULTI_FREEZE_ROW -> Ui.tr("Reconectar imagens paradas", "Reconnect frozen pictures")
            MULTI_CHIP_ROW -> Ui.tr("Multivisão no chip de vídeo", "Multiview on the video chip")
            CLOSE_GAMES_ROW -> Ui.tr("Jogos apertados", "Close games")
            LIVE_MATCHES_ROW -> Ui.tr("Jogos ao vivo nos seus canais", "Live matches on your channels")
            NEW_SHOWS_ROW -> Ui.tr("Programas novos nos seus canais", "New shows on your channels")
            ALERTS_HOME_ROW -> Ui.tr("Avisos na tela inicial", "Alerts on the home screen")
            ALERTS_QUIET_ROW -> Ui.tr("Silêncio em jogos gravando", "Quiet for matches being recorded")
            GOALS_ROW -> Ui.tr("Avisos de gol", "Goal alerts")
            MATCH_NEWS_ROW -> Ui.tr("Intervalo e fim de jogo", "Half-time and full-time")
            RED_CARD_ROW -> Ui.tr("Cartões vermelhos", "Red cards")
            THEME_ROW -> Ui.tr("Cor do foco", "Focus color")
            STYLE_ROW -> Ui.tr("Design", "Design")
            NIGHT_ROW -> Ui.tr("Design à noite", "Design at night")
            MORNING_ROW -> Ui.tr("Design de manhã", "Design in the morning")
            LATE_ROW -> Ui.tr("Design de madrugada", "Design late at night")
            CODE_ROW -> Ui.tr("Código do design", "Design code")
            SAVE_DESIGN_ROW -> Ui.tr("Guardar este design", "Save this design")
            MY_DESIGNS_ROW -> Ui.tr("Meus designs", "My designs")
            COMMUNITY_ROW -> Ui.tr("Designs da comunidade", "Community designs")
            COMMUNITY_ON_ROW -> Ui.tr("Mostrar os designs da comunidade", "Show community designs")
            RESET_ROW -> Ui.tr("Voltar ao padrão desta seção", "Reset this section")
            CHECK_ROW -> Ui.tr("Verificar a conexão", "Connection check")
            GUIDE_PAGE_ROW -> Ui.tr("Saúde do guia", "Guide health")
            HEAD_STREAM -> Ui.tr("Sinal", "Stream")
            HEAD_SOUND -> Ui.tr("Som e legendas", "Sound and subtitles")
            HEAD_START -> Ui.tr("Abertura", "Start-up")
            HEAD_PARENTAL -> Ui.tr("Controle dos pais", "Parental controls")
            HEAD_PROFILES -> Ui.tr("Perfis", "Profiles")
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> LiveTheme.partName(partOf(i))
            OPACITY_ROW -> Ui.tr("Fundo dos ajustes", "Settings background")
            TEXT_SCALE_ROW -> Ui.tr("Tamanho do texto", "Text size")
            HOME_GROUND_ROW -> Ui.tr("Imagem do Início atrás das páginas", "Home's picture behind pages")
            HIGH_CONTRAST_ROW -> Ui.tr("Alto contraste", "High contrast")
            CC_ON_ROW -> Ui.tr("Legendas", "Captions")
            CC_SIZE_ROW -> Ui.tr("Tamanho", "Size")
            CC_STYLE_ROW -> Ui.tr("Fundo", "Background")
            CC_COLOR_ROW -> Ui.tr("Cor do texto", "Text color")
            PLAYLISTS_ROW -> Ui.tr("Listas", "Playlists")
            PROFILES_ROW -> Ui.tr("Perfis", "Profiles")
            SUBSCRIPTION_ROW -> Ui.tr("Assinatura", "Subscription")
            HEALTH_ROW -> Ui.tr("Saúde dos canais", "Stream health")
            ASK_PROFILE_ROW -> Ui.tr("Perguntar quem está assistindo", "Ask who's watching")
            ADD_PLAYLIST_ROW -> Ui.tr("Adicionar uma lista", "Add a playlist")
            HISTORY_ROW -> Ui.tr("Canais no Histórico", "Channels in History")
            CLEAR_HISTORY_ROW -> Ui.tr("Limpar o Histórico", "Clear History")
            EXPORT_ROW -> Ui.tr("Fazer backup de tudo", "Back up everything")
            IMPORT_ROW -> Ui.tr("Restaurar o backup", "Restore the backup")
            REMIND_AUTO_ROW -> Ui.tr("Quando o programa começa", "When the show starts")
            SEPARATE_ROW -> Ui.tr("Mantidos separados", "Kept separate")
            HIDDEN_ROW -> Ui.tr("Categorias ocultas", "Hidden categories")
            HIDDEN_CHANNELS_ROW -> Ui.tr("Canais ocultos", "Hidden channels")
            ORDER_ROW -> Ui.tr("Ordem dos favoritos", "Favorites order")
            PIN_ROW -> Ui.tr("PIN dos pais", "Parental PIN")
            LOCKED_ROW -> Ui.tr("Categorias bloqueadas", "Locked categories")
            AGE_ROW -> Ui.tr("Bloquear programas para maiores de", "Lock shows rated")
            UNRATED_ROW -> Ui.tr("Programas sem classificação pedem o PIN", "Shows with no rating need the PIN")
            KIDS_LIMIT_ROW -> Ui.tr("Tempo por dia nos perfis Kids", "Kids profiles' time a day")
            KIDS_BEDTIME_ROW -> Ui.tr("Hora de dormir nos perfis Kids", "Kids profiles' bedtime")
            KIDS_AGE_ROW -> Ui.tr("Classificação nos perfis Kids", "Kids profiles' age rating")
            else -> Ui.tr("Sair da conta", "Sign out")
        }
    }

    protected fun computeRowValue(i: Int): String {
        val c = context()
        when (i) {
            PLAYER_BUTTONS_ROW -> return Integer.bitCount(LiveOptions.playerButtons(c)).toString() + Ui.tr(" escolhidos", " chosen") + "  ›"
            OK_OPENS_ROW -> return if (LiveOptions.okOnBar(c)) Ui.tr("Barra", "Bar") else Ui.tr("Botões", "Buttons")
            STREAM_LINE_ROW -> return streamLineName(LiveOptions.streamDetails(c))
            TITLE_ROW -> return if (LiveOptions.titleLines(c)) Ui.tr("Duas linhas", "Two lines") else Ui.tr("Rolando", "Scroll")
            SETTINGS_TRAY_ROW -> return onOff(LiveOptions.settingsTray(c))
            INFO_PICTURE_ROW -> return onOff(LiveOptions.infoPicture(c))
            TROUBLE_ROW -> return onOff(LiveOptions.troubleHelp(c))
            REWIND_INTO_ROW -> return onOff(LiveOptions.rewindInto(c))
            SMALL_PIC_ROW -> return onOff(LiveOptions.smallPicture(c))
            OPENING_ROW -> return onOff(LiveOptions.openingScreen(c))
            CHANGE_ROW -> return onOff(LiveOptions.changeScreen(c))
            TUNE_CARD_ROW -> return onOff(LiveOptions.tuneCard(c))
            PAST_BUTTONS_ROW -> return onOff(LiveOptions.pastButtons(c))
            SPEED_ROW -> return speedName(LiveOptions.catchUpSpeed(c))
            RESERVE_ROW -> return if (LiveOptions.liveReserve(c) == 0) Ui.tr("Desligada", "Off") else LiveOptions.liveReserve(c).toString() + " s"
            PLAYER_STAYS_ROW -> return LiveOptions.playerStays(c).toString() + " s"
            HIDE_ALL_ROW -> return onOff(LiveOptions.hideEverywhere(c))
            TAGS_ROW -> return tagsName(LiveOptions.guideTags(c))
            REPEATS_ROW -> return onOff(LiveOptions.workOutRepeats(c))
            CORRECT_ROW -> return onOff(LiveOptions.correctTags(c))
            DATES_ROW -> return onOff(LiveOptions.dateTags(c))
            KICKS_ROW -> return onOff(LiveOptions.kickTags(c))
            FIRSTS_ROW -> return onOff(LiveOptions.premieres(c))
            SNOOZE_ROW -> return snoozeName(LiveOptions.snooze(c))
            BEST_ROW -> return onOff(LiveOptions.bestChannel(c))
            WARN_ROW -> return onOff(LiveOptions.warnSwitch(c))
            TELL_ROW -> return onOff(LiveOptions.tellOthers(c))

            SUGGEST_ROW -> return onOff(LiveOptions.suggestFavorites(c))
            FORMAT_ROW -> {
                val f = LiveOptions.format(c)
                return if (f == LiveOptions.TS) "MPEG-TS" else if (f == LiveOptions.HLS) "HLS" else Ui.tr("Automático", "Automatic")
            }
            BUFFER_ROW -> return bufferName(LiveOptions.buffer(c))
            FRAME_RATE_ROW -> return onOff(LiveOptions.frameRate(c))
            REWIND_ANY_ROW -> return onOff(LiveOptions.rewindAny(c))
            PASSTHROUGH_ROW -> return onOff(LiveOptions.passthrough(c))
            AUDIO_LANG_ROW -> {
                val l = LiveOptions.audioLanguage(c)
                if (l.isEmpty()) return Ui.tr("Automático", "Automatic")
                val name = LiveTrackNames.language(l)
                return if (name.isEmpty()) l else name
            }
            TUNNELING_ROW -> return onOff(LiveOptions.tunneling(c))
            MERGE_ROW -> return onOff(LiveOptions.merge(c))
            COUNTRY_ROW -> return onOff(LiveOptions.countryTags(c))
            BY_COUNTRY_ROW -> return onOff(LiveOptions.byCountry(c))
            FOLD_ROW -> return onOff(LiveOptions.foldCategories(c))
            GROUP_SORT_ROW -> return groupSortName(LiveOptions.groupSort(c))
            JOIN_ROW -> return onOff(LiveOptions.joinCategories(c))
            VOICE_ROW -> return onOff(LiveOptions.voiceChannels(c))
            VOICE_COMMANDS_ROW -> return onOff(LiveOptions.voiceCommands(c))
            RES_BADGE_ROW -> return onOff(LiveOptions.resolutionBadges(c))
            GUIDE_PANEL_ROW -> return if (LiveOptions.guidePanel(c)) Ui.tr("Painel", "Panel") else Ui.tr("Lista", "List")
            GUIDE_SEARCH_ROW -> return if (LiveOptions.guideSearchFull(c)) Ui.tr("Tela cheia", "Full screen") else Ui.tr("Caixa simples", "Simple box")
            UNRATED_ROW -> return onOff(LiveOptions.unratedNeedsPin(c))
            REMIND_LEAD_ROW -> {
                val m = LiveOptions.remindLead(c)
                return if (m == 0) Ui.tr("Na hora", "As it starts") else "$m min"
            }
            RECORD_EARLY_ROW -> return numberName(RECORD_EARLY_ROW, LiveOptions.recordEarly(c))
            RECORD_LATE_ROW -> return numberName(RECORD_LATE_ROW, LiveOptions.recordLate(c))
            KEEP_DAYS_ROW -> return numberName(KEEP_DAYS_ROW, LiveOptions.keepDays(c))
            KEEP_SHOW_ROW -> return numberName(KEEP_SHOW_ROW, LiveOptions.keepPerShow(c))
            HIDE_NO_GUIDE_ROW -> return onOff(LiveOptions.hideNoGuide(c))
            LOCK_ADULT_ROW -> return adultCategories().size.toString()
            REMIND_AUTO_ROW ->
                return if (LiveOptions.remindAuto(c)) Ui.tr("Mudar de canal sozinho", "Switch automatically") else Ui.tr("Perguntar", "Ask")
            GUIDE_HOURS_ROW -> return LiveOptions.guideHours(c).toString() + " h"
            PAST_DAYS_ROW -> {
                val d = LiveOptions.pastDays(c)
                return if (d == 0) Ui.tr("Nenhum", "None") else d.toString() + " " + (if (d == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
            }
            GUIDE_START_ROW -> return onOff(LiveOptions.guideOnStart(c))
            FULL_GUIDE_ROW -> return onOff(LiveOptions.fullGuide(c))
            MATCH_CENTRE_ROW -> return onOff(LiveOptions.matchCentre(c))
            SMART_ROW -> return onOff(LiveOptions.smartChannels(c))
            SMART_FOLLOW_ROW -> return onOff(LiveOptions.smartFollowing(c))
            SMART_NEW_ROW -> return onOff(LiveOptions.smartNew(c))
            SMART_ADD_ROW -> return ""
            KEEP_PAST_ROW -> return onOff(LiveOptions.keepPast(c))
            CATCHUP_TABLE_ROW -> return onOff(LiveOptions.catchupTable(c))
            FAST_GUIDE_ROW -> return onOff(LiveOptions.fastGuide(c))
            MATCH_NAMES_ROW -> return onOff(LiveOptions.matchNames(c))
            HD_TWINS_ROW -> return onOff(LiveOptions.hdTwins(c))
            GROW_ROW -> return onOff(LiveOptions.growReserve(c))
            BRIDGE_ROW -> return onOff(LiveOptions.bridgeDrops(c))
            AVOID_BAD_ROW -> return onOff(LiveOptions.avoidBadSources(c))
            CLASHES_ROW -> return onOff(LiveOptions.recordClashes(c))
            RECORD_DRIVE_ROW -> return if (!LiveRecordings.hasDrive(c)) Ui.tr("Nenhum drive", "No drive") else onOff(LiveOptions.recordToDrive(c))
            DAYS_AHEAD_ROW -> {
                val d = LiveOptions.daysAhead(c)
                return d.toString() + " " + (if (d == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
            }
            GUIDE_SHIFT_ROW -> return LiveOptions.shiftName(LiveOptions.guideShiftMinutes(c))
            GUIDE_FOCUS_ROW -> return if (LiveOptions.guideSoft(c)) Ui.tr("Suave", "Soft") else Ui.tr("Cheio", "Filled")
            GUIDE_LOGOS_ROW -> return if (LiveOptions.guideBigLogos(c)) Ui.tr("Grandes", "Large") else Ui.tr("Pequenos", "Small")
            GUIDE_GREY_ROW -> return onOff(LiveOptions.guideGrey(c))
            GUIDE_STATUS_ROW -> return onOff(LiveOptions.guideStatus(c))
            GUIDE_SIZE_ROW -> return if (LiveOptions.guideCompact(c)) Ui.tr("Compacto", "Compact") else Ui.tr("Confortável", "Comfortable")
            GUIDE_ALIGN_ROW -> return if (LiveOptions.guideLogosLeft(c)) Ui.tr("À esquerda", "Left") else Ui.tr("No centro", "Centered")
            PLAYER_LOGO_ROW -> return if (LiveOptions.playerLogoSteady(c)) Ui.tr("No centro, fixo", "Centered, steady")
            else Ui.tr("Junto ao texto", "With the text")
            CATCHUP_NEXT_ROW -> return catchupNextName(LiveOptions.catchupNext(c))
            ATTENTION_ROW -> return onOff(LiveOptions.attention(c))
            PLACES_ROW -> return onOff(LiveOptions.recordPlaces(c))
            MISSED_ROW -> return missedName(LiveOptions.missedShows(c))
            LIMIT_ROW -> return limitName(LiveOptions.streamLimit(c))
            RECORD_OFF_ROW -> return recordOffName(LiveOptions.recordOff(c))
            LOGO_SOURCE_ROW -> return logoSourceName(LiveOptions.logoSource(c))
            CHANNEL_MARK_ROW -> return channelMarkName(LiveOptions.channelMark(c))
            GUIDE_SOURCE_ROW ->
                return guideSourcesValue(c)
            GUIDE_NOW_ROW -> {
                if (!LiveOptions.fullGuide(c)) return "—"
                if (XmltvStore.running()) {
                    val p = XmltvStore.progress()
                    return Ui.tr("Atualizando…", "Updating…") + (if (p.isEmpty()) "" else " $p")
                }
                val p = XmltvStore.progress()
                if (!p.isEmpty()) return p      // the last try failed: why
                val at = XmltvStore.updatedAt(c)
                return if (at == 0L) Ui.tr("Ainda não", "Not yet") else Ui.tr("Atualizado ", "Updated ") + Ui.time(at)
            }
            BOOT_ROW -> return onOff(LiveOptions.startOnBoot(c))
            WAKE_ROW -> return onOff(LiveOptions.startOnWake(c))
            HOME_ROW -> return if (LiveOptions.homeOnStart(c)) Ui.tr("Início", "Home") else Ui.tr("Último canal", "Last channel")
            MATCH_ROW -> return if (LiveOptions.followAll(c)) Ui.tr("Todas as exibições", "All airings") else Ui.tr("Só ao vivo", "Live events only")
            MATCH_STYLE_ROW -> return if (LiveOptions.matchCard(c)) Ui.tr("Um aviso", "A card") else Ui.tr("Todos os canais", "Every channel")
            REMIND_WATCHING_ROW -> return onOff(LiveOptions.remindWatching(c))
            SCORES_ROW -> return onOff(LiveOptions.scores(c))
            SPOILER_GUARD_ROW -> return onOff(LiveOptions.spoilerGuard(c))
            MOMENTS_TIMING_ROW -> return momentsName(LiveOptions.momentsShift(c))
            UP_NEXT_ROW -> return onOff(LiveOptions.upNextCard(c))
            BREAKS_ROW -> return onOff(LiveOptions.adBreaks(c))
            BREAKS_AUTO_ROW -> return if (LiveOptions.adBreaks(c)) onOff(LiveOptions.adBreaksAuto(c)) else "—"
            PREVIEW_CHANNEL_ROW -> return onOff(LiveOptions.channelPreview(c))
            MULTI_OK_ROW -> return if (LiveOptions.multiOkFull(c)) Ui.tr("Tela cheia", "Full screen") else Ui.tr("Escolher o canal", "Pick a channel")
            MULTI_FREEZE_ROW -> return onOff(LiveOptions.multiFreeze(c))
            MULTI_CHIP_ROW -> return onOff(LiveOptions.multiviewHardware(c))
            CLOSE_GAMES_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.closeGames(c)) else "—"
            LIVE_MATCHES_ROW -> return onOff(LiveOptions.liveMatchAlerts(c))
            NEW_SHOWS_ROW -> return onOff(LiveOptions.newShowAlerts(c))
            ALERTS_HOME_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.alertsOnHome(c)) else "—"
            ALERTS_QUIET_ROW -> return onOff(LiveOptions.alertsQuietRecording(c))
            GOALS_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.goalAlerts(c)) else "—"
            MATCH_NEWS_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.matchNews(c)) else "—"
            RED_CARD_ROW -> return if (LiveOptions.scores(c)) onOff(LiveOptions.redCardAlerts(c)) else "—"
            PREVIEW_ROW -> return onOff(LiveOptions.homePreviews(c))
            CHANNEL_SORT_ROW -> {
                val s = LiveOptions.channelSort(c)
                return if (s == LiveOptions.BY_NUMBER) Ui.tr("Por número", "By number") else if (s == LiveOptions.BY_NAME)
                    Ui.tr("Por nome (A–Z)", "By name (A–Z)") else Ui.tr("Ordem do provedor", "Provider's order")
            }
            CATEGORY_SORT_ROW ->
                return if (LiveOptions.categorySort(c) == LiveOptions.BY_NAME) Ui.tr("Por nome (A–Z)", "By name (A–Z)")
                else Ui.tr("Ordem do provedor", "Provider's order")
            SCHEDULE_ROW, RECORD_LIST_ROW -> {
                val n = scheduled(c, i == RECORD_LIST_ROW).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString()
            }
            RECORDINGS_ROW -> {
                val n = LiveRecordings.all(c).size
                if (n == 0) return Ui.tr("Nenhum", "None")
                val bytes = LiveRecordings.bytes(c)
                return n.toString() + "  ·  " + (if (bytes >= (1L shl 30)) String.format(Ui.locale(), "%.1f GB", bytes / (1L shl 30).toDouble())
                else (bytes shr 20).toString() + " MB")
            }
            THEME_ROW -> return if (ownColor()) LiveTheme.name(LiveTheme.current()) else Ui.tr("Do design", "From the design")
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> return LiveTheme.styleName(LiveTheme.customPart(partOf(i)))
            STYLE_ROW -> return LiveTheme.styleName(LiveTheme.style())
            NIGHT_ROW -> return if (LiveTheme.nightStyle() < 0) Ui.tr("O mesmo", "The same") else LiveTheme.styleName(LiveTheme.nightStyle())
            MORNING_ROW -> return if (LiveTheme.morningStyle() < 0) Ui.tr("O mesmo", "The same") else LiveTheme.styleName(LiveTheme.morningStyle())
            LATE_ROW -> return if (LiveTheme.lateStyle() < 0) Ui.tr("Como à noite", "Like the night") else LiveTheme.styleName(LiveTheme.lateStyle())
            CODE_ROW -> return if (LiveTheme.style() == LiveTheme.CUSTOM) LiveTheme.code() else Ui.tr("Digitar um", "Type one in")
            SAVE_DESIGN_ROW -> return ""
            MY_DESIGNS_ROW -> {
                val n = LiveDesigns.mine(c).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString()
            }
            COMMUNITY_ROW -> return if (LiveOptions.communityDesigns(c)) "›" else "—"
            COMMUNITY_ON_ROW -> return onOff(LiveOptions.communityDesigns(c))
            RESET_ROW, HEAD_STREAM, HEAD_SOUND, HEAD_START, HEAD_PARENTAL, HEAD_PROFILES -> return ""
            CHECK_ROW, GUIDE_PAGE_ROW -> return "›"
            CC_ON_ROW -> return onOff(LiveOptions.subtitles(c))
            CC_SIZE_ROW -> {
                val s = LiveOptions.ccSize(c)
                return if (s == 0) Ui.tr("Pequeno", "Small") else if (s == 1) Ui.tr("Médio", "Medium") else if (s == 2) Ui.tr("Grande", "Large")
                else Ui.tr("Muito grande", "Extra large")
            }
            CC_STYLE_ROW -> {
                val s = LiveOptions.ccStyle(c)
                return if (s == LiveOptions.CC_BAND) Ui.tr("Faixa escura", "Dark band") else if (s == LiveOptions.CC_BOX) Ui.tr("Caixa preta", "Black box")
                else Ui.tr("Contorno", "Outline")
            }
            CC_COLOR_ROW -> {
                val s = LiveOptions.ccColor(c)
                return if (s == 0) Ui.tr("Branco", "White") else if (s == 1) Ui.tr("Amarelo", "Yellow") else Ui.tr("Ciano", "Cyan")
            }
            OPACITY_ROW -> {
                val pct = LiveOptions.panelOpacity(c)
                return if (pct >= 100) Ui.tr("Sólido", "Solid") else "$pct%"
            }
            TEXT_SCALE_ROW -> return numberName(TEXT_SCALE_ROW, LiveOptions.textChoice(c))
            HOME_GROUND_ROW -> return onOff(LiveOptions.homeGround(c))
            HIGH_CONTRAST_ROW -> return onOff(LiveOptions.highContrast(c))
            HEALTH_ROW -> {
                val n = LiveHealth.week(c).size
                return if (n == 0) Ui.tr("Tudo bem esta semana", "All good this week")
                else n.toString() + (if (n == 1) Ui.tr(" canal com problemas", " channel with trouble") else Ui.tr(" canais com problemas", " channels with trouble"))
            }
            SUBSCRIPTION_ROW -> {
                val a = Xtream.savedAccount(c) ?: return "—"
                if (a.expires <= 0) return Ui.tr("Sem data de fim", "No end date")
                val `when` = SimpleDateFormat("d MMM yyyy", Ui.locale()).format(Date(a.expires))
                return (if (a.expires < System.currentTimeMillis()) Ui.tr("Acabou em ", "Ended ") else Ui.tr("Acaba em ", "Ends ")) + `when`
            }
            PROFILES_ROW -> {
                val n = LiveProfiles.all(c).size
                return LiveProfiles.active(c).name + (if (n > 1) "  ·  $n" else "")
            }
            ASK_PROFILE_ROW -> return onOff(LiveOptions.askProfile(c))
            PLAYLISTS_ROW -> {
                val n = LivePlaylists.all(c).size
                return if (n <= 1) Xtream.user(c) else n.toString() + Ui.tr(" listas", " playlists")
            }
            ADD_PLAYLIST_ROW -> return ""
            HISTORY_ROW -> return LiveOptions.historyMax(c).toString()
            HAND_GUIDES_ROW -> {
                val n = LiveChannelEdits.guided(c).size
                return if (n == 0) Ui.tr("Nenhum", "None") else channels(n)
            }
            CLEAR_HISTORY_ROW -> {
                val n = Xtream.recent(c).size
                return if (n == 0) Ui.tr("Vazio", "Empty") else channels(n)
            }
            EXPORT_ROW, IMPORT_ROW -> return if (LiveBackup.available()) Ui.tr("Downloads", "Downloads") else "—"
            SERIES_ROW, SERIES_RECORD_ROW -> {
                val n = series(c, i == SERIES_RECORD_ROW).size
                return if (n == 0) Ui.tr("Nenhuma", "None") else n.toString()
            }
            AGE_ROW -> {
                val age = LiveOptions.ageLock(c)
                return if (age <= 0) Ui.tr("Desligado", "Off") else "$age+"
            }
            KIDS_LIMIT_ROW -> return numberName(KIDS_LIMIT_ROW, LiveFamily.limit(c))
            KIDS_BEDTIME_ROW -> return numberName(KIDS_BEDTIME_ROW, LiveFamily.bedtime(c))
            KIDS_AGE_ROW -> return numberName(KIDS_AGE_ROW, LiveFamily.kidsAge(c))
            FOLLOW_ROW -> {
                val f = LiveFollow.all(c)
                return if (f.isEmpty()) Ui.tr("Nada", "Nothing") else if (f.size == 1) f[0] else f[0] + " +" + (f.size - 1)
            }
            SEPARATE_ROW -> {
                if (!LiveOptions.merge(c)) return "—"
                val n = LiveOptions.separate(c).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString()
            }
            HIDDEN_ROW -> return countOf(LiveOptions.hidden(c))
            HIDDEN_CHANNELS_ROW -> {
                val n = LiveOptions.hiddenOnes(c).size
                return if (n == 0) Ui.tr("Nenhum", "None") else n.toString()
            }
            ORDER_ROW -> return channels(on.favorites().size)
            PIN_ROW -> return if (LiveOptions.hasPin(c)) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")
            LOCKED_ROW -> return if (LiveOptions.hasPin(c)) countOf(LiveOptions.locked(c)) else "—"
            else -> return ""
        }
    }

    private fun channels(n: Int): String = n.toString() + (if (n == 1) Ui.tr(" canal", " channel") else Ui.tr(" canais", " channels"))

    /** How many of the provider's categories are in `ids` (a category it dropped no longer counts). */
    protected fun countOf(ids: Set<String>): String {
        var n = 0
        for (cat in on.providerCategories()) if (ids.contains(cat.id)) n++
        return if (n == 0) Ui.tr("Nenhuma", "None") else n.toString()
    }

    /** Whether OK on row `id` opens a picker (choose / words). */
    /** The categories whose name says they're for adults. */
    protected fun adultCategories(): MutableList<Xtream.Category> {
        val out: MutableList<Xtream.Category> = ArrayList()
        for (cg in on.providerCategories()) if (LiveOptions.looksAdult(cg.name)) out.add(cg)
        return out
    }

    /** Live TV's text at `pct` percent: Live TV opens again, every paint made at the new size. */
    protected fun textScale(pct: Int) {
        val c = context()
        if (pct == LiveOptions.textChoice(c)) return
        val was = LiveOptions.textScale(c)
        LiveOptions.setTextScale(c, pct)
        Ui.textScale = LiveOptions.textScale(c)
        if (Ui.textScale == was) { on.invalidate(); return }     // the same size (Like Glassio, already at it)
        on.flash(Ui.tr("A TV ao vivo abre de novo com o novo tamanho", "Live TV opens again at the new size"))
        on.postDelayed({ on.recreate() }, 900)
    }

    /**
     * A Family Mode setting changes only with the parents' PIN, so a Kids profile can't change its own (one set first
     * when there's none).
     */
    protected fun family(change: Runnable) {
        val done = Runnable {
            change.run()
            announce()
            on.invalidate()
        }
        val c = context()
        if (!LiveOptions.hasPin(c)) on.askNewPin(done)
        else if (!on.isUnlocked()) on.askPin({ on.unlock(); done.run() }, null)
        else done.run()
    }

    /** What setting `id` does. */
    protected fun hintRow(id: Int): String {
        if (id == PLAYER_BUTTONS_ROW) return Ui.tr("Os botões da barra ao vivo. Os outros ficam nos menus: em ••• e segurando OK.", "The buttons on the live bar. The others are in the menus: under ••• and by holding OK.")
        if (id == OK_OPENS_ROW) return Ui.tr("Na barra, um segundo OK pausa. Nos botões, ▲ vai para a barra.", "On the bar, a second OK pauses. On the buttons, ▲ goes to the bar.")
        if (id == STREAM_LINE_ROW) return Ui.tr("A resolução, os quadros e o som: em palavras sob o título, ou como selos ao lado do canal. Desligado: só no menu ••• (Canal e sinal).",
            "The resolution, frame rate and sound: in words under the title, or as badges beside the channel. Off: only in the ••• menu (Channel and stream).")
        if (id == TITLE_ROW) return Ui.tr("Um título longo em duas linhas, a competição de um jogo acima dele; ou numa linha que rola.",
            "A long title on two lines, a match's competition above it; or on one line that scrolls across.")
        if (id == SETTINGS_TRAY_ROW) return Ui.tr("O azul do controle, assistindo: legendas, som, imagem, fonte e timer ao lado da imagem. Desligado, abre os Ajustes.",
            "The remote's blue button while watching: captions, sound, picture, source and sleep timer beside the picture. Off, it opens Settings.")
        if (id == INFO_PICTURE_ROW) return Ui.tr("No alto do menu de um programa e nos canais que ▲ ▼ mostram; o logo do canal quando o programa não tem foto.",
            "At the top of a show's menu and on the channels ▲ ▼ show; the channel's logo when the show has no picture.")
        if (id == TROUBLE_ROW) return Ui.tr("Na terceira parada em 5 minutos: outra fonte, qualidade menor ou o mesmo jogo noutro canal, o que houver. Nada muda sozinho.",
            "On the third stop in 5 minutes: another source, lower quality or the same match elsewhere, whichever there is. Nothing changes by itself.")
        if (id == REWIND_INTO_ROW) return Ui.tr("No começo do que a TV guardou, ◀ de novo continua na reprise do provedor, nos canais que a têm.", "At the start of what the TV kept, ◀ again goes on into the provider's catch-up, on channels that have it.")
        if (id == SMALL_PIC_ROW) return Ui.tr("Com ••• aberto, a imagem inteira ao lado, em vez de atrás dele.", "With ••• open, the whole picture beside it instead of behind it.")
        if (id == OPENING_ROW) return Ui.tr("Ao entrar na TV ao vivo: o que está passando, com o nome se enchendo até a imagem chegar.", "Going into Live TV: what's on, its name filling up until the picture comes.")
        if (id == CHANGE_ROW) return Ui.tr("Ao trocar de canal: o que está passando no novo, com o nome se enchendo até a imagem chegar.", "Changing channels: what's on the new one, its name filling up until the picture comes.")
        if (id == TUNE_CARD_ROW) return Ui.tr("No canto, por um instante, quando a imagem chega.", "In the corner, for a moment, once the picture comes.")
        if (id == PAST_BUTTONS_ROW) return Ui.tr("Canais e Mais também numa reprise, numa gravação e atrás do ao vivo.", "Channels and More on a past show, a recording and behind live too.")
        if (id == SPEED_ROW) return Ui.tr("Atrás do ao vivo, 1,25× até alcançá-lo. Não funciona com a reprodução em túnel nem com Dolby enviado direto.", "Behind live, 1.25× until you're on. Not with Tunneled playback, nor with Dolby sent straight out.")
        if (id == RESERVE_ROW) return Ui.tr("Se o canal ficar sem imagem, espera juntar isto antes de continuar; Ir ao vivo também deixa isto de folga. Mais: menos paradas, um pouco mais atrás do ao vivo.",
            "When a channel runs out, it waits for this much before going on; Go live leaves this much too. More: fewer stops, a little further behind on.")
        if (id == PLAYER_STAYS_ROW) return Ui.tr("Quanto tempo a barra fica depois da última tecla.", "How long the bar stays after the last key.")
        if (id == HIDE_ALL_ROW) return Ui.tr("Os canais das categorias ocultas saem também da busca, de Todos os canais, do Histórico e do Início. O número do canal ainda o abre.",
            "The hidden categories' channels are out of search, All channels, History and the home screen too. A channel's number still opens it.")
        if (id == TAGS_ROW) return Ui.tr("As etiquetas nos programas do guia.", "The tags on the guide's shows.")
        if (id == REPEATS_ROW) return Ui.tr("Um episódio que já passou há mais de 12 horas, pelo número da temporada e do episódio (lembrados por 60 dias). Canais 24 h ficam de fora.",
            "An episode on more than 12 hours before, by its season and episode numbers (remembered for 60 days). Looping channels are left out.")
        if (id == CORRECT_ROW) return Ui.tr("NOVO num episódio que já passou e AO VIVO em melhores momentos ou num jogo repetido saem; os lembretes e as gravações seguem.",
            "NEW on an episode already shown, and LIVE on highlights or a match shown again, come off; reminders and recordings follow.")
        if (id == DATES_ROW) return Ui.tr("NOVO e REPRISE corrigidos pelo dia em que o episódio passou pela primeira vez (TMDB), nos programas na tela e nos favoritos. Precisa de uma chave TMDB.",
            "NEW and REPEAT put right by the day the episode first aired (TMDB), for shows on screen and your favorites. Needs a TMDB key.")
        if (id == KICKS_ROW) return Ui.tr("Um jogo é AO VIVO na sua hora real de início, e REPRISE horas depois (a agenda da ESPN, três dias para trás e dois à frente).",
            "A match is LIVE when it's on at its real kick-off, and a REPEAT hours after it (ESPN's schedule, three days back and two ahead).")
        if (id == FIRSTS_ROW) return Ui.tr("O primeiro episódio novo de uma temporada, e o último quando o guia diz.", "A season's first new episode, and its last when the guide says so.")
        if (id == SNOOZE_ROW) return Ui.tr("O aviso de um lembrete volta depois desse tempo.", "A reminder's card comes again after this long.")
        if (id == BEST_ROW) return Ui.tr("Um jogo em vários canais: lembrado no seu favorito, senão no que você mais assiste, e não num que anda falhando.",
            "A match on several channels: reminded of on your favorite, else the one you watch most, and not one that's been failing.")
        if (id == WARN_ROW) return Ui.tr("Ao mudar de lista, o que está gravando ou vai gravar na próxima hora.", "As you switch playlists, what's recording or about to within the hour.")
        if (id == TELL_ROW) return Ui.tr("Uma hora antes do que está marcado numa lista guardada, com Mudar agora.", "An hour before what's set on a playlist put aside, with Switch now.")
        if (id == SUGGEST_ROW) return Ui.tr("Ao escolher favoritos, os canais que você mais assiste e os que mostram seus times. O tempo assistido é contado e fica só nesta TV.",
            "As you choose favorites, the channels you watch most and those that show your teams. Watch time is counted and stays on this TV.")
        when (id) {
                FORMAT_ROW -> return Ui.tr("Automático usa o que o provedor prefere. Se canais não abrem, tente o outro.",
                    "Automatic uses what your provider prefers. If channels don't start, try the other one.")
                BUFFER_ROW -> return Ui.tr("Pequeno: os canais abrem mais rápido ao trocar, mas podem parar mais. Maior: mais estável numa conexão lenta, demora um pouco mais para começar.",
                    "Small: channels open faster as you zap, but may stop more. Larger: steadier on a slow connection, a little slower to start.")
                REWIND_ANY_ROW -> return Ui.tr("Os últimos 15 minutos do canal ficam na TV: ◀ volta em qualquer canal, mesmo sem reprise. Começa um instante depois.",
                    "The channel's last 15 minutes are kept on the TV: ◀ goes back on any channel, even without catch-up. Starts a moment later.")
                FRAME_RATE_ROW -> return Ui.tr("A tela muda para a taxa do vídeo (50 Hz, 24 Hz…), a do canal, ou a contada enquanto toca.",
                    "The screen switches to the video's rate (50 Hz, 24 Hz…): the channel's own, or counted as it plays.")
                AUDIO_LANG_ROW -> return if (LiveOptions.audioLanguage(context()).isEmpty())
                    Ui.tr("Escolha um idioma em Som, no player, e todo canal começa nele.",
                        "Pick a language under Sound in the player and every channel starts in it.")
                else Ui.tr("Todo canal que tem este idioma começa nele. OK volta para automático.",
                    "Every channel that has this language starts in it. OK goes back to automatic.")
                PASSTHROUGH_ROW -> return Ui.tr("Dolby e DTS vão direto para a soundbar. Sem som? Desligue.",
                    "Dolby and DTS go straight to your soundbar. No sound? Turn it off.")
                TUNNELING_ROW -> return Ui.tr("Vídeo e som mais sincronizados em algumas TVs. Se o vídeo travar, desligue.",
                    "Smoother picture and sound in step on some TVs. If video stutters, turn it off.")
                MERGE_ROW -> return Ui.tr("HD, FHD, 4K e HEVC do mesmo nome num canal só, no melhor que a sua internet aguenta.",
                    "HD, FHD, 4K and HEVC of one name as one channel, playing the best your internet carries.")
                BY_COUNTRY_ROW -> return Ui.tr("As categorias de cada país juntas, sob o nome dele na lista de canais e no guia. Desligado: na ordem escolhida acima.",
                    "Each country's categories together, under its name in the channel list and the guide. Off: in the order chosen above.")
                FOLD_ROW -> return Ui.tr("Cada país, as ligas, os canais 24/7… numa linha só, que OK abre. As fixadas ficam no topo. Precisa de Categorias por país.",
                    "Each country, the leagues, 24/7 channels… on one line that OK opens. Pinned ones stay at the top. Needs Categories by country.")
                GROUP_SORT_ROW -> return Ui.tr("As linhas das categorias recolhidas. Segure OK numa para fixá-la no topo ou movê-la, na lista de canais e no guia.",
                    "The lines the folded categories stand behind. Hold OK on one to pin it to the top or move it, in the channel list and the guide.")
                JOIN_ROW -> return Ui.tr("\"MLB\", \"MLB (2)\" e \"MLB Teams\" numa categoria só, com as partes em cima dos canais. Segure OK numa para separar.",
                    "\"MLB\", \"MLB (2)\" and \"MLB Teams\" as one category, its parts over the channels. Hold OK on one to split it.")
                COUNTRY_ROW -> return Ui.tr("O país do canal (US, UK, CA…) numa etiqueta ao lado do nome, lido do nome ou da categoria.",
                    "The channel's country (US, UK, CA…) on a tag beside its name, read from its name or its category.")
                VOICE_ROW -> return Ui.tr("\"Play TLC USA on Glassio Yahsun\" abre o canal. Os canais também podem aparecer na busca da TV.",
                    "\"Play TLC USA on Glassio Yahsun\" opens the channel. Channels can also show in the TV's search.")
                RES_BADGE_ROW -> return Ui.tr("4K, 2K, FHD, HD ou SD junto a cada canal: como o canal tocou, senão pelo nome. Um canal juntado mostra a melhor das suas fontes.",
                    "4K, 2K, FHD, HD or SD beside each channel: as the channel played, else as its name says. A merged channel shows its best source.")
                VOICE_COMMANDS_ROW -> return Ui.tr("\"Coloca o jogo do Arsenal\", \"O que passa hoje à noite?\", \"Gravar esta série\".",
                    "\"Put the Arsenal game on\", \"What's on tonight?\", \"Record this series\".")
                GUIDE_HOURS_ROW -> return Ui.tr("Quanto tempo o guia salvo de um canal vale antes de buscar de novo.",
                    "How long a channel's saved guide lasts before it's fetched again.")
                PAST_DAYS_ROW -> return Ui.tr("Programas que já passaram ficam no guia (canais com reprise: pelo menos a reprise).",
                    "Shows that are over stay in the guide (catch-up channels: at least their catch-up; channels without it: up to a day).")
                MATCH_CENTRE_ROW -> return Ui.tr("Uma aba no player com linha do tempo, estatísticas, escalações e tabela dos jogos de futebol.",
                    "A player tab with the timeline, stats, lineups and table of football matches.")
                BREAKS_ROW -> return Ui.tr("Ouve as gravações para achar os intervalos; ao chegar num, OK pula. Pode errar alguns segundos.",
                    "Listens to recordings for their ad breaks; reaching one, OK skips it. It can be a few seconds out.")
                BREAKS_AUTO_ROW -> return Ui.tr("Sem perguntar. Se ele errar, uma parte do programa pode ser pulada.",
                    "Without asking. If it's wrong, part of the show could be skipped.")
                PREVIEW_CHANNEL_ROW -> return Ui.tr("Pare num canal do guia e ele aparece na janela, sem som. Usa uma conexão a mais do provedor.",
                    "Rest on a channel in the guide and it plays in the window, silently. It uses one more of your provider's streams.")
                SMART_ROW -> return Ui.tr("Um grupo no guia com canais feitos por regras. OK vai ao canal que está passando o programa.",
                    "A guide group of channels made from rules. OK goes to the channel showing it.")
                SMART_FOLLOW_ROW -> return Ui.tr("Jogos dos times e programas que você segue, de todos os canais.",
                    "Matches of the teams and shows you follow, from every channel.")
                SMART_NEW_ROW -> return Ui.tr("Episódios novos nos seus favoritos e canais recentes.",
                    "New episodes on your favorites and recent channels.")
                SMART_ADD_ROW -> return Ui.tr("Digite palavras, como Premier League. Segure OK no canal para removê-lo.",
                    "Type words, like Premier League. Hold OK on the channel to remove it.")
                KEEP_PAST_ROW -> return Ui.tr("Cada atualização mantém o que já passou, até os dias acima. O guia ocupa mais espaço.",
                    "Each update keeps what's over, up to the days above. The guide takes more room.")
                CATCHUP_TABLE_ROW -> return Ui.tr("Canais com reprise buscam programas mais antigos no provedor.",
                    "Catch-up channels ask your provider for older shows.")
                FAST_GUIDE_ROW -> return Ui.tr("Lê o guia completo com menos trabalho para a TV. Desligue se faltar algo no guia.",
                    "Reads the full guide with less work for the TV. Turn it off if anything is missing from the guide.")
                MATCH_NAMES_ROW -> return Ui.tr("Um canal sem guia usa o de nome igual, se só um tiver esse nome.",
                    "A channel with no guide takes the one with its exact name, when only one has it.")
                CLASHES_ROW -> return Ui.tr("Marca as gravações que passam do número de telas da sua conta.",
                    "Marks recordings that go past the screens your account allows.")
                RECORD_DRIVE_ROW -> return Ui.tr("Novas gravações vão para o drive USB. Sem o drive, ficam na TV.",
                    "New recordings go to a USB drive. With no drive plugged in, they stay on the TV.")
                GROW_ROW -> return Ui.tr("Se o canal parar de novo em poucos minutos, a TV junta mais antes de continuar (até 24 s): uma espera maior em vez de várias.",
                    "If a channel stops again within a few minutes, the TV gathers more before going on (up to 24 s): one longer wait instead of many.")
                BRIDGE_ROW -> return Ui.tr("Quando o sinal cai por um momento, a TV conecta de novo e continua de onde parou, antes de a imagem parar. Com Voltar em qualquer canal ligado, e nas gravações.",
                    "When the stream drops for a moment, the TV connects again and carries on where it broke off, before the picture stops. With Rewind any channel on, and in recordings.")
                AVOID_BAD_ROW -> return Ui.tr("Se uma fonte falhar várias vezes em poucas horas, ou quase sempre neste horário, o canal começa por outra. A fonte que você escolher não muda.",
                    "A source that fails a few times in a few hours, or most days around this time, is skipped when another is there. One you picked yourself stays.")
                HD_TWINS_ROW -> return Ui.tr("Um canal SD toca a cópia HD de outra categoria quando o guia confirma que é o mesmo.",
                    "An SD channel plays the HD copy from another category when the guide shows it's the same channel.")
                FULL_GUIDE_ROW -> return Ui.tr("O guia inteiro do provedor de uma vez: o guia abre na hora e a busca acha programas.",
                    "Your provider's whole guide at once: the guide fills instantly and search finds shows.")
                DAYS_AHEAD_ROW -> return Ui.tr("Quantos dias à frente o guia completo guarda.", "How many days ahead the full guide keeps.")
                GUIDE_FOCUS_ROW -> return Ui.tr("O programa em foco com um contorno, ou a ficha inteira na cor do tema. No Glassio 3.",
                    "The show in focus with an outline, or its whole tile in the theme's color. In Glassio 3.")
                GUIDE_LOGOS_ROW -> return Ui.tr("Os logos dos canais grandes sobre um fundo, ou pequenos. No Glassio 3, com o guia confortável.",
                    "The channels' logos large on a plate, or small. In Glassio 3, with the comfortable guide.")
                GUIDE_GREY_ROW -> return Ui.tr("Barras cinza enquanto o guia de um canal carrega, e um aviso tracejado quando não há.",
                    "Grey bars while a channel's guide loads, and a dashed note where there's none.")
                GUIDE_STATUS_ROW -> return Ui.tr("O que está gravando, os canais em uso e quando o guia foi atualizado, sob os detalhes do programa.",
                    "What's recording, the streams in use and when the guide was updated, under the show's details.")
                GUIDE_SIZE_ROW -> return Ui.tr("Linhas maiores e fáceis de ler, ou menores e mais canais na tela.",
                    "Bigger rows, easy to read from the couch, or smaller ones with more channels on screen.")
                GUIDE_ALIGN_ROW -> return Ui.tr("O logo e o nome de cada canal na coluna do guia: à esquerda, alinhados, ou no centro.",
                    "Each channel's logo and name in the guide's column: at the left, lined up, or in the middle.")
                ATTENTION_ROW -> return Ui.tr("Na página Gravações, o que deu errado num lugar só, com o que fazer.",
                    "On the Recordings page, what went wrong in a place of its own, with what to do about it.")
                PLACES_ROW -> return Ui.tr("Uma gravação continua de onde você parou, e a página Gravações mostra o que já foi visto. Desligado: sempre do começo.",
                    "A recording goes on from where you stopped, and the Recordings page shows what's been watched. Off: always from the start.")
                MISSED_ROW -> return Ui.tr("Um programa perdido que a reprise do canal ainda tem: oferecido, ou gravado de lá sozinho quando há um canal livre.",
                    "A missed show the channel's catch-up still has: offered, or recorded from there by itself when there's a stream.")
                LIMIT_ROW -> return Ui.tr("Quando gravar ou assistir passaria dos canais que a sua conta toca ao mesmo tempo, e o provedor cortaria um.",
                    "When recording or watching would go past the streams your account plays at once, and the provider would cut one off.")
                RECORD_OFF_ROW -> return Ui.tr("Algumas TVs param de gravar minutos depois de desligadas: a tela preta deixa a gravação terminar.",
                    "Some TVs stop recording minutes after they turn off: a black screen lets the recording finish.")
                CATCHUP_NEXT_ROW -> return Ui.tr("No fim de uma reprise ou gravação: o próximo programa, num aviso no canto ou no painel grande.",
                    "At the end of catch-up or a recording: the next show, in a corner card or the full panel.")
                PLAYER_LOGO_ROW -> return Ui.tr("Fixo no centro do seu espaço, ou centrado no texto ao lado (mexe quando há pouco texto).",
                    "Steady in the middle of its space, or centered on the text beside it (it moves when there's little text).")
                CHANNEL_MARK_ROW -> return Ui.tr("No guia. A lista de canais tem os dois, ou só o número. Digitar um número no controle continua funcionando.",
                    "In the guide. The channel list has both, or the number alone. Typing a number on the remote still works.")
                LOGO_SOURCE_ROW -> return Ui.tr("De onde vêm os logos; os outros completam os que faltam. Base pública: iptv-org, logos nítidos de mais de 30 mil canais.",
                    "Where logos come from; the others fill in the missing ones. Public database: iptv-org, sharp logos for over 30,000 channels.")
                GUIDE_SHIFT_ROW -> return Ui.tr("Os programas começam antes ou depois do que o guia diz? Move o guia todo (só desta lista).",
                    "Shows start earlier or later than the guide says? Moves the whole guide (this playlist only).")
                GUIDE_SOURCE_ROW -> return Ui.tr("O guia do seu provedor e links XMLTV seus, juntos num guia. Um canal em mais de um usa o primeiro.",
                    "Your provider's guide and XMLTV links of your own, together in one guide. A channel in more than one uses the first.")
                GUIDE_NOW_ROW -> {
                    val n = XmltvStore.count(context())
                    return if (n > 0) String.format(Locale.ROOT, "%,d", n) + Ui.tr(" programas no guia.", " programs in the guide.")
                    else Ui.tr("Busca o guia completo agora.", "Fetches the full guide now.")
                }
                GUIDE_START_ROW -> return Ui.tr("Busca o guia de novo cada vez que a TV ao vivo abre.",
                    "Fetches the guide again each time Live TV opens.")
                BOOT_ROW -> return Ui.tr("A TV ao vivo abre sozinha quando a TV liga (com o Glassio como Início).",
                    "Live TV opens by itself when the TV starts (with Glassio as the home screen).")
                PREVIEW_ROW -> return Ui.tr("No Início, o canal em foco na fileira Passando agora toca, sem som.",
                    "On the home screen, the channel in focus on the On now row plays, muted.")
                HOME_ROW -> return Ui.tr("A TV ao vivo abre no Início (o que passa nos seus canais) ou direto no último canal.",
                    "Live TV opens on Home (what's on your channels) or straight on the last channel.")
                WAKE_ROW -> return Ui.tr("A TV ao vivo abre sozinha quando a TV sai do modo de espera.",
                    "Live TV opens by itself when the TV wakes up from standby.")
                CHANNEL_SORT_ROW -> return Ui.tr("Em cada categoria e no guia. Os favoritos ficam na ordem que você escolheu.",
                    "In every category and the guide. Favorites keep the order you chose.")
                CATEGORY_SORT_ROW -> return Ui.tr("Favoritos, Todos os canais e Buscar continuam primeiro.",
                    "Favorites, All channels and Search stay first.")
                SCHEDULE_ROW -> return Ui.tr("Os lembretes marcados para depois. OK mostra e cancela.", "The reminders set for later. OK shows them, to cancel one.")
                RECORD_LIST_ROW -> return Ui.tr("As gravações marcadas para depois. OK mostra e cancela.", "The recordings set for later. OK shows them, to cancel one.")
                RECORDINGS_ROW -> return Ui.tr("O que já foi gravado e o espaço que ocupa. OK abre.", "What's been recorded and the room it takes. OK opens them.")
                SERIES_RECORD_ROW -> return Ui.tr("Programas gravados sempre que passam (OK num programa futuro no guia → Todos os episódios…).",
                    "Shows recorded every time they air (OK on a later show in the guide → Every episode…).")
                GUIDE_PANEL_ROW -> return Ui.tr("Guia… num canal: um painel à direita, com o guia em uso, o que passa agora e as sugestões, ou uma lista simples.",
                    "Guide… on a channel: a panel at the right with the guide in use, what's on now and the suggestions, or a plain list.")
                GUIDE_SEARCH_ROW -> return Ui.tr("Guia… › Buscar: em tela cheia, com o teclado e os canais do guia filtrados a cada letra, ou numa caixa simples.",
                    "Guide… › Search: full screen, with the keyboard and the guide's channels narrowed with every letter, or in a simple box.")
                HAND_GUIDES_ROW -> return Ui.tr("Canais cujo guia você escolheu (segure OK num canal › Guia…). OK os deixa todos automáticos de novo.",
                    "Channels whose guide you chose (hold OK on a channel › Guide…). OK makes them all automatic again.")
                CLEAR_HISTORY_ROW -> return Ui.tr("Tira todos os canais do Histórico (um só: segure OK nele no Histórico).",
                    "Takes every channel out of History (just one: hold OK on it in History).")
                EXPORT_ROW -> return Ui.tr("Favoritos, perfis, lembretes, séries e ajustes num arquivo em Downloads (sem o login nem o PIN).",
                    "Favorites, profiles, reminders, series and settings in a file in Downloads (not your login or PIN).")
                IMPORT_ROW -> return Ui.tr("Tudo do backup volta, no lugar do que está agora; os favoritos achados pelo nome.",
                    "Everything in the backup comes back, in place of what's here now; favorites found by name.")
                HISTORY_ROW -> return Ui.tr("Quantos canais assistidos por último o Histórico guarda (os mais antigos saem).",
                    "How many of the channels you watched last History keeps (the oldest go).")
                HEALTH_ROW -> return Ui.tr("Canais que travaram ou reconectaram nos últimos 7 dias. OK para a lista.",
                    "Channels that froze or reconnected in the last 7 days. OK for the list.")
                SUBSCRIPTION_ROW -> {
                    val a = Xtream.savedAccount(context()) ?: return Ui.tr("OK pergunta ao provedor.", "OK asks your provider.")
                    val s = (if (a.status.isEmpty()) "" else a.status + (if (a.trial) Ui.tr(" (teste)", " (trial)") else "") + "  ·  ") +
                        (if (a.max > 0) a.active.toString() + Ui.tr(" de ", " of ") + a.max + Ui.tr(" conexões em uso", " connections in use") + "  ·  " else "") +
                        Ui.tr("visto às ", "checked at ") + Ui.time(a.at)
                    return s + Ui.tr("  ·  OK para ver de novo", "  ·  OK to check again")
                }
                PROFILES_ROW -> return Ui.tr("Cada pessoa com seus favoritos, Histórico e Continue assistindo; o infantil só com canais infantis.",
                    "Each person with their own favorites, History and Continue watching; a Kids one with children's channels only.")
                ASK_PROFILE_ROW -> return Ui.tr("Ao abrir, a TV ao vivo pergunta quem está assistindo (com mais de um perfil).",
                    "On opening, Live TV asks who's watching (with more than one profile).")
                PLAYLISTS_ROW -> return Ui.tr("Suas listas (Xtream, M3U ou MAG): cada uma com seus canais, favoritos, Histórico e guia.",
                    "Your playlists (Xtream, M3U or MAG): each with its own channels, favorites, History and guide.")
                ADD_PLAYLIST_ROW -> return Ui.tr("Outra lista: Xtream, M3U ou MAG (Voltar na tela de entrada volta para esta).",
                    "Another playlist: Xtream, M3U or MAG (Back on the sign-in screen returns to this one).")
                CC_ON_ROW -> return Ui.tr("Legendas em todo canal que tem (o botão CC do controle também troca).",
                    "Captions on every channel that has them (the remote's CC button switches them too).")
                CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> return Ui.tr("← → para trocar; o exemplo acima mostra como ficam.",
                    "← → to change it; the sample above shows how they look.")
                TEXT_SCALE_ROW -> return Ui.tr("O texto de toda a TV ao vivo: como o Tamanho do texto do Glassio, ou o seu próprio. A TV ao vivo abre de novo com ele.",
                    "All of Live TV's text: like Glassio's Text size, or its own. Live TV opens again with it.")
                HOME_GROUND_ROW -> return Ui.tr("O guia e as páginas da TV ao vivo sobre a mesma imagem suave do resto do Glassio. No design Tema do Glassio, com um tema de vidro.",
                    "The guide and Live TV's pages over the same soft picture as the rest of Glassio. In the Glassio theme design, with a glass theme.")
                HIGH_CONTRAST_ROW -> return Ui.tr("Sobre qualquer design: preto e sólido, bordas brancas, foco amarelo. Como o do Início, até ser escolhido aqui.",
                    "Over any design: black and solid, white edges, a yellow focus. As Home's until it's chosen here.")
                OPACITY_ROW -> return Ui.tr("Quanto o canal aparece atrás: menos é mais transparente (← → para trocar).",
                    "How much the channel shows through: lower is clearer (← → to change it).")
                CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> return LiveTheme.partAbout(partOf(id))
                THEME_ROW -> return if (ownColor())
                    Ui.tr("A cor do foco e dos destaques na TV ao vivo (← → para trocar).",
                        "The color of the focus and the highlights in Live TV (← → to change it).")
                else Ui.tr("Os outros designs têm o foco deles; o do Glassio (ou o Personalizado com o foco do Glassio) tem a cor que você escolhe.",
                    "The other designs bring their own focus; Glassio's (or Custom with Glassio's focus) takes the color you pick.")
                STYLE_ROW -> return LiveTheme.styleAbout(LiveTheme.style())
                NIGHT_ROW -> return Ui.tr("Do pôr do sol ao nascer do sol, outro design (← → para trocar).",
                    "From sunset to sunrise, another design (← → to change it).")
                MORNING_ROW -> return Ui.tr("Do nascer do sol ao meio-dia, outro design (← → para trocar).",
                    "From sunrise to noon, another design (← → to change it).")
                LATE_ROW -> return Ui.tr("Da meia-noite ao nascer do sol, outro design (← → para trocar).",
                    "From midnight to sunrise, another design (← → to change it).")
                RESET_ROW -> return Ui.tr("Os ajustes desta seção como eram no começo (o PIN, as contas e as listas ficam).",
                    "This section's settings as they first were (your PIN, accounts and lists stay).")
                SAVE_DESIGN_ROW -> return Ui.tr("Guarda o Personalizado com um nome, para voltar a ele ou compartilhar.",
                    "Keeps your Custom design under a name, to go back to it or share it.")
                MY_DESIGNS_ROW -> return Ui.tr("Seus designs guardados: usar, compartilhar com um QR code, renomear ou apagar.",
                    "Your kept designs: use one, share it with a QR code, rename or delete it.")
                COMMUNITY_ROW -> return Ui.tr("Designs escolhidos pelo Glassio Yahsun no GitHub: experimente ou guarde.",
                    "Designs picked by Glassio Yahsun on GitHub: try one or keep it.")
                COMMUNITY_ON_ROW -> return Ui.tr("Desligado, a lista não aparece e nada é buscado.", "Off, the list isn't shown and nothing is fetched.")
                CODE_ROW -> return if (LiveTheme.style() == LiveTheme.CUSTOM)
                    Ui.tr("O código do seu Personalizado: digite-o em outra TV para ter o mesmo. OK para digitar um.",
                        "Your Custom design's code: type it on another TV to get the same. OK to type one in.")
                else Ui.tr("OK para digitar o código de design de outra TV.", "OK to type a design code from another TV.")
                MATCH_ROW -> return Ui.tr("Quando o que você segue tem lembrete: só quando passa ao vivo, ou também nas reprises.",
                    "When what you follow gets a reminder: only when it's on live, or for replays too.")
                MATCH_STYLE_ROW -> return Ui.tr("Quando um time seguido começa: um painel com todos os canais que mostram o jogo, ou um aviso só.",
                    "When a team you follow comes on: a panel with every channel showing the match, or one card.")
                CHECK_ROW -> return Ui.tr("Vinte segundos olhando o canal que está passando, e o que mudar se ele estiver parando.", "Twenty seconds watching what's playing, and what to change if it keeps stopping.")
                GUIDE_PAGE_ROW -> return Ui.tr("Quantos canais têm guia, se ele está na hora certa e o que está faltando.", "How many channels have a guide, whether it's on time, and what's missing.")
                MOMENTS_TIMING_ROW -> return Ui.tr("Os gols e cartões na barra ficam onde aconteceram. Se o seu sinal chega atrasado e eles aparecem antes do lance, mova-os para depois.",
                    "Goals and cards on the bar sit where they really happened. If your stream runs behind and they come before the action, move them later.")
                SPOILER_GUARD_ROW -> return Ui.tr("Em um programa passado, o placar e os momentos do jogo ficam escondidos até você pedir.", "On a past show, the match's score and moments stay hidden until you ask.")
                UP_NEXT_ROW -> return Ui.tr("Nos dois últimos minutos de um programa, mostra o que vem a seguir e o que mais começa nos seus favoritos.", "In a show's last two minutes, shows what's next and what else starts on your favorites.")
                SCORES_ROW -> return Ui.tr("O placar e o tempo de jogo dos times que você segue, na barra do canal e no painel do jogo. Para esconder o placar de um time, segure OK nele em Seguindo.",
                    "The score and match minute for the teams you follow, on the info bar and the match panel. To hide one team's score, hold OK on it in Following.")
                MATCH_NEWS_ROW -> return Ui.tr("Uma linha no intervalo e no fim do jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                    "A line at half-time and full-time of a team you follow, while Live TV is on.")
                RED_CARD_ROW -> return Ui.tr("Uma linha quando há um cartão vermelho no jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                    "A line when there's a red card in a match of a team you follow, while Live TV is on.")
                MULTI_OK_ROW -> return Ui.tr("OK num quadro abre o canal em tela cheia e Voltar fecha; ou OK escolhe o canal e Voltar abre em tela cheia.",
                    "OK on a box opens it full screen and Back closes; or OK picks its channel and Back opens it full screen.")
                MULTI_FREEZE_ROW -> return Ui.tr("Um quadro da Multivisão com a imagem parada por 12 segundos abre de novo sozinho.",
                    "A Multiview box whose picture stands still for 12 seconds opens again by itself.")
                MULTI_CHIP_ROW -> return Ui.tr("Todos os quadros usam o chip de vídeo, em movimento fluido. Desligue se a Multivisão travar.",
                    "Every box uses the video chip, for smooth motion. Turn it off if Multiview stutters.")
                CLOSE_GAMES_ROW -> return Ui.tr("Um aviso a partir dos 80 minutos, com no máximo um gol de diferença. OK vai ao jogo.",
                    "A card from the 80th minute with one goal in it at most. OK goes to the match.")
                LIVE_MATCHES_ROW -> return Ui.tr("Um aviso quando um jogo começa ao vivo nos seus favoritos e canais recentes, na tela inicial do Glassio e na TV ao vivo.",
                    "A card when a live match starts on your favorites and recent channels, on Glassio's home screen and in Live TV.")
                NEW_SHOWS_ROW -> return Ui.tr("Um aviso quando o primeiro episódio de uma série ou temporada começa nos seus favoritos e canais recentes, na tela inicial do Glassio e na TV ao vivo.",
                    "A card when the first episode of a series or season starts on your favorites and recent channels, on Glassio's home screen and in Live TV.")
                ALERTS_HOME_ROW -> return Ui.tr("Gols e jogos apertados também aparecem na tela inicial do Glassio.",
                    "Goals and close games show on Glassio's home screen too.")
                ALERTS_QUIET_ROW -> return Ui.tr("Sem avisos de um jogo que está sendo gravado, para não estragar.",
                    "No alerts for a match being recorded, so they don't spoil it.")
                GOALS_ROW -> return Ui.tr("Um aviso quando sai um gol num jogo de um time que você segue, enquanto a TV ao vivo está aberta.",
                    "A card when there's a goal in a followed team's match, while Live TV is open.")
                REMIND_WATCHING_ROW -> return Ui.tr("Um lembrete do canal que já está passando na TV ao vivo: aparece mesmo assim, ou não.",
                    "A reminder for the channel already on in Live TV: shows anyway, or not at all.")
                FOLLOW_ROW -> return Ui.tr("Times e programas seguidos: um lembrete a cada vez que passam, em qualquer canal (Buscar → Seguir).",
                    "Teams and shows you follow: a reminder each time they're on, on any channel (Search → Follow).")
                SERIES_ROW -> return Ui.tr("Programas lembrados sempre que passam (OK num programa futuro no guia → Todos os episódios…).",
                    "Shows you're reminded of every time they air (OK on a later show in the guide → Every episode…).")
                RECORD_EARLY_ROW -> return Ui.tr("Quanto antes do programa a gravação começa, para não perder o começo.",
                    "How long before the show a recording starts, so the beginning isn't missed.")
                KEEP_DAYS_ROW -> return Ui.tr("Apaga sozinho as gravações mais velhas que isto. Desligado: guarda tudo.",
                    "Deletes recordings older than this by itself. Off keeps everything.")
                KEEP_SHOW_ROW -> return Ui.tr("Guarda só as últimas de cada programa e apaga as outras.",
                    "Keeps only the newest of each show and deletes the rest.")
                HIDE_NO_GUIDE_ROW -> return Ui.tr("Tira das categorias os canais de que o guia não sabe nada. Os favoritos ficam.",
                    "Takes channels the guide knows nothing about out of the categories. Favorites stay.")
                LOCK_ADULT_ROW -> return Ui.tr("Encontra as categorias com nome adulto e as bloqueia com o PIN. OK bloqueia.",
                    "Finds categories with an adult name and locks them behind the PIN. OK locks them.")
                RECORD_LATE_ROW -> return Ui.tr("Quanto tempo a gravação continua depois do fim: um jogo com acréscimos ou prorrogação.",
                    "How long a recording keeps going after the end: for a match's stoppage time or extra time.")
                REMIND_LEAD_ROW -> return Ui.tr("Quanto antes do programa o aviso aparece (OK num programa futuro no guia marca um).",
                    "How early before a show its reminder pops up (OK on a later show in the guide sets one).")
                REMIND_AUTO_ROW -> return Ui.tr("Perguntar: Assistir ou Dispensar. Sozinho: a TV muda para o canal quando começa, a não ser que você dispense.",
                    "Ask: Watch or Dismiss. Automatically: the TV switches to the channel as it starts, unless you dismiss it.")
                SEPARATE_ROW -> return Ui.tr("Canais juntados que você mostra separados (segure OK num canal no guia).",
                    "Merged channels you show separately (hold OK on a channel in the guide).")
                HIDDEN_ROW -> return Ui.tr("Categorias do provedor que você não usa.", "Your provider's categories you don't use: out of the lists, the alerts and the suggestions. A favorite, or a channel in your own groups, stays.")
                HIDDEN_CHANNELS_ROW -> return Ui.tr("Canais ocultados um a um (segure OK num canal, depois Ocultar): fora de todas as listas, da busca e do Início. O número do canal ainda o abre.",
                    "Channels hidden one by one (hold OK on a channel, then Hide): out of every list, search and Home. Typing the channel's number still opens it.")
                ORDER_ROW -> return Ui.tr("A ordem dos favoritos, aqui e no Início.", "Your favorites' order, here and on the home screen.")
                PIN_ROW -> return Ui.tr("Um PIN para as categorias bloqueadas.", "A PIN for the locked categories.")
                AGE_ROW -> return (Ui.tr("Programas com essa classificação ou mais pedem o PIN: a classificação do guia, senão a do TMDB.",
                    "Shows rated this age or older ask for the PIN: the guide's rating, else TMDB's.") +
                    (if (Prefs.tmdbKey(context()).isEmpty()) " " + Ui.tr("Sem um token do TMDB (Ajustes do Início), só o guia.",
                        "Without a TMDB token (Home's Settings), only the guide's.") else ""))
                UNRATED_ROW -> return Ui.tr("Os que nem o guia nem o TMDB classificam. Desligado, eles passam.",
                    "Shows neither the guide nor TMDB rates. Off, they play.")
                KIDS_LIMIT_ROW -> return Ui.tr("Quanto de TV ao vivo cada perfil Kids assiste por dia. Mais tempo pede o PIN.",
                    "How much Live TV each Kids profile watches a day. More time needs the PIN.")
                KIDS_BEDTIME_ROW -> return Ui.tr("A TV ao vivo para nessa hora nos perfis Kids e volta às 7h.",
                    "Live TV stops at this time on Kids profiles and comes back at 7 am.")
                KIDS_AGE_ROW -> return Ui.tr("Nos perfis Kids, programas com essa classificação ou mais pedem o PIN.",
                    "On Kids profiles, shows rated this age or older ask for the PIN.")
                LOCKED_ROW -> return if (LiveOptions.hasPin(context())) Ui.tr("Categorias que pedem o PIN.", "Categories that ask for the PIN.")
                else Ui.tr("Primeiro ligue o PIN dos pais.", "Turn on the parental PIN first.")
                else -> return Ui.tr("Os canais somem até você entrar de novo.", "The channels go away until you sign in again.")
            }
    }

    /** On or off, for a row that's a switch; null for the others (they show their value). */
    protected fun switchState(id: Int): Boolean? {
        val c = context()
        return when (id) {
            FRAME_RATE_ROW -> LiveOptions.frameRate(c)
            REWIND_ANY_ROW -> LiveOptions.rewindAny(c)
            PASSTHROUGH_ROW -> LiveOptions.passthrough(c)
            TUNNELING_ROW -> LiveOptions.tunneling(c)
            MERGE_ROW -> LiveOptions.merge(c)
            GUIDE_START_ROW -> LiveOptions.guideOnStart(c)
            FULL_GUIDE_ROW -> LiveOptions.fullGuide(c)
            BREAKS_ROW -> LiveOptions.adBreaks(c)
            BREAKS_AUTO_ROW -> LiveOptions.adBreaksAuto(c)
            PREVIEW_CHANNEL_ROW -> LiveOptions.channelPreview(c)
            SETTINGS_TRAY_ROW -> LiveOptions.settingsTray(c)
            INFO_PICTURE_ROW -> LiveOptions.infoPicture(c)
            TROUBLE_ROW -> LiveOptions.troubleHelp(c)
            REWIND_INTO_ROW -> LiveOptions.rewindInto(c)
            SMALL_PIC_ROW -> LiveOptions.smallPicture(c)
            OPENING_ROW -> LiveOptions.openingScreen(c)
            CHANGE_ROW -> LiveOptions.changeScreen(c)
            TUNE_CARD_ROW -> LiveOptions.tuneCard(c)
            PAST_BUTTONS_ROW -> LiveOptions.pastButtons(c)
            HIDE_ALL_ROW -> LiveOptions.hideEverywhere(c)
            REPEATS_ROW -> LiveOptions.workOutRepeats(c)
            CORRECT_ROW -> LiveOptions.correctTags(c)
            DATES_ROW -> LiveOptions.dateTags(c)
            KICKS_ROW -> LiveOptions.kickTags(c)
            FIRSTS_ROW -> LiveOptions.premieres(c)
            BEST_ROW -> LiveOptions.bestChannel(c)
            WARN_ROW -> LiveOptions.warnSwitch(c)
            TELL_ROW -> LiveOptions.tellOthers(c)

            SUGGEST_ROW -> LiveOptions.suggestFavorites(c)
            MULTI_FREEZE_ROW -> LiveOptions.multiFreeze(c)
            MULTI_CHIP_ROW -> LiveOptions.multiviewHardware(c)
            CLOSE_GAMES_ROW -> LiveOptions.closeGames(c)
            ALERTS_HOME_ROW -> LiveOptions.alertsOnHome(c)
            LIVE_MATCHES_ROW -> LiveOptions.liveMatchAlerts(c)
            NEW_SHOWS_ROW -> LiveOptions.newShowAlerts(c)
            ALERTS_QUIET_ROW -> LiveOptions.alertsQuietRecording(c)
            MATCH_CENTRE_ROW -> LiveOptions.matchCentre(c)
            SMART_ROW -> LiveOptions.smartChannels(c)
            SMART_FOLLOW_ROW -> LiveOptions.smartFollowing(c)
            SMART_NEW_ROW -> LiveOptions.smartNew(c)
            KEEP_PAST_ROW -> LiveOptions.keepPast(c)
            CATCHUP_TABLE_ROW -> LiveOptions.catchupTable(c)
            FAST_GUIDE_ROW -> LiveOptions.fastGuide(c)
            MATCH_NAMES_ROW -> LiveOptions.matchNames(c)
            HD_TWINS_ROW -> LiveOptions.hdTwins(c)
            GROW_ROW -> LiveOptions.growReserve(c)
            BRIDGE_ROW -> LiveOptions.bridgeDrops(c)
            AVOID_BAD_ROW -> LiveOptions.avoidBadSources(c)
            ATTENTION_ROW -> LiveOptions.attention(c)
            PLACES_ROW -> LiveOptions.recordPlaces(c)
            GUIDE_GREY_ROW -> LiveOptions.guideGrey(c)
            GUIDE_STATUS_ROW -> LiveOptions.guideStatus(c)
            CLASHES_ROW -> LiveOptions.recordClashes(c)
            RECORD_DRIVE_ROW -> LiveOptions.recordToDrive(c)
            BOOT_ROW -> LiveOptions.startOnBoot(c)
            WAKE_ROW -> LiveOptions.startOnWake(c)
            PREVIEW_ROW -> LiveOptions.homePreviews(c)
            REMIND_WATCHING_ROW -> LiveOptions.remindWatching(c)
            SCORES_ROW -> LiveOptions.scores(c)
            SPOILER_GUARD_ROW -> LiveOptions.spoilerGuard(c)
            UP_NEXT_ROW -> LiveOptions.upNextCard(c)
            GOALS_ROW -> LiveOptions.scores(c) && LiveOptions.goalAlerts(c)
            MATCH_NEWS_ROW -> LiveOptions.scores(c) && LiveOptions.matchNews(c)
            RED_CARD_ROW -> LiveOptions.scores(c) && LiveOptions.redCardAlerts(c)
            CC_ON_ROW -> LiveOptions.subtitles(c)
            ASK_PROFILE_ROW -> LiveOptions.askProfile(c)
            PIN_ROW -> LiveOptions.hasPin(c)
            COUNTRY_ROW -> LiveOptions.countryTags(c)
            BY_COUNTRY_ROW -> LiveOptions.byCountry(c)
            FOLD_ROW -> LiveOptions.foldCategories(c)
            JOIN_ROW -> LiveOptions.joinCategories(c)
            HIDE_NO_GUIDE_ROW -> LiveOptions.hideNoGuide(c)
            VOICE_ROW -> LiveOptions.voiceChannels(c)
            VOICE_COMMANDS_ROW -> LiveOptions.voiceCommands(c)
            RES_BADGE_ROW -> LiveOptions.resolutionBadges(c)
            HOME_GROUND_ROW -> LiveOptions.homeGround(c)
            HIGH_CONTRAST_ROW -> LiveOptions.highContrast(c)
            COMMUNITY_ON_ROW -> LiveOptions.communityDesigns(c)
            UNRATED_ROW -> LiveOptions.unratedNeedsPin(c)
            else -> null
        }
    }

    /** A switch that can't change now (goal alerts without live scores) shows faint. */
    protected fun switchUsable(id: Int): Boolean {
        return id != GOALS_ROW && id != MATCH_NEWS_ROW && id != RED_CARD_ROW || LiveOptions.scores(context())
    }

    /** Whether ← → step the focused setting (the rest open something). */
    /** Whether setting `id` changes in place (◀ ▶), rather than opening something. */
    protected fun changes(id: Int): Boolean {
        return id >= 0 && id <= PREVIEW_ROW && id != GUIDE_SOURCE_ROW && id != GUIDE_NOW_ROW || id == REMIND_LEAD_ROW || id == REMIND_AUTO_ROW ||
            id == LIVE_MATCHES_ROW || id == NEW_SHOWS_ROW || id == MATCH_NEWS_ROW || id == RED_CARD_ROW || id == RECORD_EARLY_ROW || id == RECORD_LATE_ROW || id == KEEP_DAYS_ROW || id == KEEP_SHOW_ROW || id == HIDE_NO_GUIDE_ROW ||
            id == KEEP_PAST_ROW || id == BREAKS_ROW || id == BREAKS_AUTO_ROW || id == PREVIEW_CHANNEL_ROW || id == MULTI_CHIP_ROW || id == MULTI_OK_ROW || id == MULTI_FREEZE_ROW || id == SUGGEST_ROW || id >= SNOOZE_ROW && id <= TITLE_ROW && id != PLAYER_BUTTONS_ROW || id == CLOSE_GAMES_ROW || id == ALERTS_HOME_ROW || id == ALERTS_QUIET_ROW || id == MATCH_CENTRE_ROW || id == SMART_ROW || id == SMART_FOLLOW_ROW || id == SMART_NEW_ROW || id == CATCHUP_TABLE_ROW || id == MATCH_NAMES_ROW || id == FAST_GUIDE_ROW || id == DATES_ROW || id == KICKS_ROW || id == HD_TWINS_ROW || id == AVOID_BAD_ROW || id == BRIDGE_ROW || id == GROW_ROW || id == INFO_PICTURE_ROW || id == SETTINGS_TRAY_ROW || id == CLASHES_ROW || id == RECORD_DRIVE_ROW ||
            id == THEME_ROW || id == STYLE_ROW || id == NIGHT_ROW || id >= CUSTOM_BG_ROW && id <= LATE_ROW || partOf(id) >= 0 ||
            id == HISTORY_ROW || id == OPACITY_ROW || id == TEXT_SCALE_ROW || id == HIGH_CONTRAST_ROW || id == HOME_GROUND_ROW || id >= CC_ON_ROW && id <= CC_COLOR_ROW || id == HOME_ROW ||
            id == AGE_ROW || id == KIDS_LIMIT_ROW || id == KIDS_BEDTIME_ROW || id == KIDS_AGE_ROW || id == MATCH_ROW || id == MATCH_STYLE_ROW || id == REMIND_WATCHING_ROW || id == GUIDE_SIZE_ROW || id == GUIDE_FOCUS_ROW || id == GUIDE_LOGOS_ROW || id == GUIDE_GREY_ROW || id == GUIDE_STATUS_ROW || id == SCORES_ROW || id == SPOILER_GUARD_ROW || id == MOMENTS_TIMING_ROW || id == UP_NEXT_ROW || id == GOALS_ROW ||
            id == COUNTRY_ROW || id == OPENING_ROW || id == CHANGE_ROW || id == BY_COUNTRY_ROW || id == FOLD_ROW || id == GROUP_SORT_ROW || id == JOIN_ROW || id == VOICE_ROW || id == VOICE_COMMANDS_ROW || id == RES_BADGE_ROW || id == GUIDE_SEARCH_ROW || id == GUIDE_PANEL_ROW || id == UNRATED_ROW || id == COMMUNITY_ON_ROW || id == GUIDE_ALIGN_ROW || id == CATCHUP_NEXT_ROW || id == RECORD_OFF_ROW || id == LIMIT_ROW || id == ATTENTION_ROW || id == PLACES_ROW || id == MISSED_ROW || id == PLAYER_LOGO_ROW || id == LOGO_SOURCE_ROW || id == CHANNEL_MARK_ROW
    }

    /** A theme choice made: lettering, layout and colors again, and the row reads it out. */
    protected fun restyled(c: Context) {
        LiveTheme.applyFonts(c)
        on.restyle()
        announce()
    }

    /** Channel logos from `source` from now on, the list's at once (the public database's a moment later). */
    protected fun setLogoSource(c: Context, source: Int) {
        LiveOptions.setLogoSource(c, source)
        on.logoSourceChanged()
        if (source == LiveOptions.LOGOS_PUBLIC) on.flash(Ui.tr("Buscando os logos da base pública…", "Fetching the public database's logos…"))
    }

    protected fun guideLook(c: Context, which: String, on: Boolean) {
        LiveOptions.setGuideLook(c, which, on)
        this.on.restyle()
    }

    protected fun sizeGuide(c: Context, compact: Boolean) {
        LiveOptions.setGuideCompact(c, compact)
        LiveGuideLayout.compact = compact
        on.restyle()
    }

    protected fun shiftGuide(c: Context, minutes: Int) {
        LiveOptions.setGuideShift(c, minutes)
        Xtream.clearGuides(c)
        on.guideReplaced()
    }

    /** ◀ ▶ (or OK) on setting `focus`: its next value. */
    protected fun change(focus: Int, dir: Int) {
        val c = context()
        when (focus) {
            FRAME_RATE_ROW -> { LiveOptions.setFrameRate(c, !LiveOptions.frameRate(c)); on.playbackChanged(); announce(); return }
            REWIND_ANY_ROW -> { LiveOptions.setRewindAny(c, !LiveOptions.rewindAny(c)); on.playbackChanged(); announce(); return }
            PASSTHROUGH_ROW -> { LiveOptions.setPassthrough(c, !LiveOptions.passthrough(c)); on.playbackChanged(); announce(); return }
            AUDIO_LANG_ROW -> {
                if (!LiveOptions.audioLanguage(c).isEmpty()) {
                    on.clearAudioLanguage()
                    announce()
                }
                return
            }
            TUNNELING_ROW -> { LiveOptions.setTunneling(c, !LiveOptions.tunneling(c)); on.playbackChanged(); announce(); return }
            MERGE_ROW -> { LiveOptions.setMerge(c, !LiveOptions.merge(c)); on.relist(); announce(); return }
            BY_COUNTRY_ROW -> { LiveOptions.setByCountry(c, !LiveOptions.byCountry(c)); on.sortChanged(); announce(); return }
            FOLD_ROW -> { LiveOptions.setFoldCategories(c, !LiveOptions.foldCategories(c)); on.sortChanged(); announce(); return }
            GROUP_SORT_ROW -> { LiveOptions.setGroupSort(c, (LiveOptions.groupSort(c) + dir + 4) % 4); on.sortChanged(); announce(); return }
            JOIN_ROW -> { LiveOptions.setJoinCategories(c, !LiveOptions.joinCategories(c)); on.sortChanged(); announce(); return }
            COUNTRY_ROW -> { LiveOptions.setCountryTags(c, !LiveOptions.countryTags(c)); on.invalidate(); announce(); return }
            HIDE_NO_GUIDE_ROW -> { LiveOptions.setHideNoGuide(c, !LiveOptions.hideNoGuide(c)); on.relist(); announce(); return }
            BREAKS_ROW -> { LiveOptions.setAdBreaks(c, !LiveOptions.adBreaks(c)); announce(); return }
            BREAKS_AUTO_ROW -> { LiveOptions.setAdBreaksAuto(c, !LiveOptions.adBreaksAuto(c)); announce(); return }
            PREVIEW_CHANNEL_ROW -> { LiveOptions.setChannelPreview(c, !LiveOptions.channelPreview(c)); announce(); return }
            MULTI_OK_ROW -> { LiveOptions.setMultiOkFull(c, !LiveOptions.multiOkFull(c)); announce(); return }
            OK_OPENS_ROW -> { LiveOptions.setFlagOption(c, "okOnBar", !LiveOptions.okOnBar(c)); announce(); return }
            STREAM_LINE_ROW -> { LiveOptions.setStreamDetails(c, (LiveOptions.streamDetails(c) + dir + 3) % 3); announce(); return }
            TITLE_ROW -> { LiveOptions.setFlagOption(c, "titleScroll", LiveOptions.titleLines(c)); announce(); return }
            SETTINGS_TRAY_ROW -> { LiveOptions.setFlagOption(c, "settingsTray", !LiveOptions.settingsTray(c)); announce(); return }
            INFO_PICTURE_ROW -> { LiveOptions.setFlagOption(c, "infoPicture", !LiveOptions.infoPicture(c)); announce(); return }
            TROUBLE_ROW -> { LiveOptions.setFlagOption(c, "troubleHelp", !LiveOptions.troubleHelp(c)); announce(); return }
            REWIND_INTO_ROW -> { LiveOptions.setFlagOption(c, "rewindInto", !LiveOptions.rewindInto(c)); announce(); return }
            SMALL_PIC_ROW -> { LiveOptions.setFlagOption(c, "smallPicture", !LiveOptions.smallPicture(c)); announce(); return }
            OPENING_ROW -> { LiveOptions.setFlagOption(c, "openingScreen", !LiveOptions.openingScreen(c)); announce(); return }
            CHANGE_ROW -> { LiveOptions.setFlagOption(c, "changeScreen", !LiveOptions.changeScreen(c)); announce(); return }
            TUNE_CARD_ROW -> { LiveOptions.setFlagOption(c, "tuneCard", !LiveOptions.tuneCard(c)); announce(); return }
            PAST_BUTTONS_ROW -> { LiveOptions.setFlagOption(c, "pastButtons", !LiveOptions.pastButtons(c)); announce(); return }
            SPEED_ROW -> { LiveOptions.setCatchUpSpeed(c, (LiveOptions.catchUpSpeed(c) + dir + 3) % 3); announce(); return }
            RESERVE_ROW -> { LiveOptions.setLiveReserve(c, LiveOptions.step(LiveOptions.RESERVES, LiveOptions.liveReserve(c), dir)); announce(); return }
            PLAYER_STAYS_ROW -> { LiveOptions.setPlayerStays(c, LiveOptions.step(LiveOptions.STAYS, LiveOptions.playerStays(c), dir)); announce(); return }
            HIDE_ALL_ROW -> {
                LiveOptions.setFlagOption(c, "hideEverywhere", !LiveOptions.hideEverywhere(c))
                on.relist()
                announce()
                return
            }
            TAGS_ROW -> { LiveOptions.setGuideTags(c, (LiveOptions.guideTags(c) + dir + 3) % 3); on.restyle(); announce(); return }
            REPEATS_ROW -> { LiveOptions.setFlagOption(c, "workOutRepeats", !LiveOptions.workOutRepeats(c)); on.guideReplaced(); announce(); return }
            CORRECT_ROW -> { LiveOptions.setFlagOption(c, "correctTags", !LiveOptions.correctTags(c)); on.guideReplaced(); announce(); return }
            DATES_ROW -> { LiveOptions.setFlagOption(c, "dateTags", !LiveOptions.dateTags(c)); LiveFacts.use(c); on.guideReplaced(); announce(); return }
            KICKS_ROW -> { LiveOptions.setFlagOption(c, "kickTags", !LiveOptions.kickTags(c)); LiveFacts.use(c); on.guideReplaced(); announce(); return }
            FIRSTS_ROW -> { LiveOptions.setFlagOption(c, "premieres", !LiveOptions.premieres(c)); on.guideReplaced(); announce(); return }
            SNOOZE_ROW -> { LiveOptions.setSnooze(c, LiveOptions.step(LiveOptions.SNOOZE, LiveOptions.snooze(c), dir)); announce(); return }
            BEST_ROW -> { LiveOptions.setFlagOption(c, "bestChannel", !LiveOptions.bestChannel(c)); announce(); return }
            WARN_ROW -> { LiveOptions.setFlagOption(c, "warnSwitch", !LiveOptions.warnSwitch(c)); announce(); return }
            ASK_PROFILE_ROW -> { LiveOptions.setAskProfile(c, !LiveOptions.askProfile(c)); announce(); return }
            TELL_ROW -> {
                LiveOptions.setFlagOption(c, "tellOthers", !LiveOptions.tellOthers(c))
                LivePlaylists.armOthers(c)
                announce()
                return
            }
            SUGGEST_ROW -> { LiveOptions.setSuggestFavorites(c, !LiveOptions.suggestFavorites(c)); announce(); return }
            MULTI_FREEZE_ROW -> { LiveOptions.setMultiFreeze(c, !LiveOptions.multiFreeze(c)); announce(); return }
            MULTI_CHIP_ROW -> { LiveOptions.setMultiviewHardware(c, !LiveOptions.multiviewHardware(c)); announce(); return }
            CLOSE_GAMES_ROW -> { LiveOptions.setCloseGames(c, !LiveOptions.closeGames(c)); announce(); return }
            LIVE_MATCHES_ROW -> { LiveOptions.setLiveMatchAlerts(c, !LiveOptions.liveMatchAlerts(c)); announce(); return }
            NEW_SHOWS_ROW -> { LiveOptions.setNewShowAlerts(c, !LiveOptions.newShowAlerts(c)); announce(); return }
            ALERTS_HOME_ROW -> { LiveOptions.setAlertsOnHome(c, !LiveOptions.alertsOnHome(c)); announce(); return }
            ALERTS_QUIET_ROW -> { LiveOptions.setAlertsQuietRecording(c, !LiveOptions.alertsQuietRecording(c)); announce(); return }
            MATCH_CENTRE_ROW -> { LiveOptions.setMatchCentre(c, !LiveOptions.matchCentre(c)); announce(); return }
            SMART_ROW -> { LiveOptions.setSmartChannels(c, !LiveOptions.smartChannels(c)); on.relist(); announce(); return }
            SMART_FOLLOW_ROW -> { LiveOptions.setSmartFollowing(c, !LiveOptions.smartFollowing(c)); on.relist(); announce(); return }
            SMART_NEW_ROW -> { LiveOptions.setSmartNew(c, !LiveOptions.smartNew(c)); on.relist(); announce(); return }
            KEEP_PAST_ROW -> { LiveOptions.setKeepPast(c, !LiveOptions.keepPast(c)); announce(); return }
            CATCHUP_TABLE_ROW -> { LiveOptions.setCatchupTable(c, !LiveOptions.catchupTable(c)); announce(); return }
            FAST_GUIDE_ROW -> { LiveOptions.setFlagOption(c, "fastGuide", !LiveOptions.fastGuide(c)); announce(); return }
            MATCH_NAMES_ROW -> { LiveOptions.setMatchNames(c, !LiveOptions.matchNames(c)); on.relist(); announce(); return }
            HD_TWINS_ROW -> { LiveOptions.setHdTwins(c, !LiveOptions.hdTwins(c)); on.relist(); announce(); return }
            GROW_ROW -> { LiveOptions.setFlagOption(c, "growReserve", !LiveOptions.growReserve(c)); announce(); return }
            BRIDGE_ROW -> { LiveOptions.setFlagOption(c, "bridgeDrops", !LiveOptions.bridgeDrops(c)); announce(); return }
            AVOID_BAD_ROW -> { LiveOptions.setAvoidBadSources(c, !LiveOptions.avoidBadSources(c)); announce(); return }
            CLASHES_ROW -> { LiveOptions.setRecordClashes(c, !LiveOptions.recordClashes(c)); announce(); return }
            RECORD_DRIVE_ROW -> {
                if (!LiveRecordings.hasDrive(c)) {
                    on.flash(Ui.tr("Nenhum drive USB conectado", "No USB drive plugged in"))
                    return
                }
                LiveOptions.setRecordToDrive(c, !LiveOptions.recordToDrive(c))
                announce()
                return
            }
            KEEP_DAYS_ROW -> { LiveOptions.setKeepDays(c, LiveOptions.step(LiveOptions.KEEP_DAYS, LiveOptions.keepDays(c), dir)); announce(); return }
            KEEP_SHOW_ROW -> { LiveOptions.setKeepPerShow(c, LiveOptions.step(LiveOptions.KEEP_SHOW, LiveOptions.keepPerShow(c), dir)); announce(); return }
            GUIDE_ALIGN_ROW -> { LiveOptions.setGuideLogosLeft(c, !LiveOptions.guideLogosLeft(c)); on.invalidate(); announce(); return }
            PLACES_ROW -> { LiveOptions.setRecordPlaces(c, !LiveOptions.recordPlaces(c)); announce(); return }
            ATTENTION_ROW -> { LiveOptions.setAttention(c, !LiveOptions.attention(c)); announce(); return }
            MISSED_ROW -> { LiveOptions.setMissedShows(c, Math.floorMod(LiveOptions.missedShows(c) + dir, 3)); announce(); return }
            LIMIT_ROW -> { LiveOptions.setStreamLimit(c, Math.floorMod(LiveOptions.streamLimit(c) + dir, 3)); announce(); return }
            RECORD_OFF_ROW -> { LiveOptions.setRecordOff(c, Math.floorMod(LiveOptions.recordOff(c) + dir, 3)); announce(); return }
            CATCHUP_NEXT_ROW -> { LiveOptions.setCatchupNext(c, Math.floorMod(LiveOptions.catchupNext(c) + dir, 3)); announce(); return }
            PLAYER_LOGO_ROW -> { LiveOptions.setPlayerLogoSteady(c, !LiveOptions.playerLogoSteady(c)); on.invalidate(); announce(); return }
            LOGO_SOURCE_ROW -> { setLogoSource(c, (LiveOptions.logoSource(c) + dir + 3) % 3); announce(); return }
            CHANNEL_MARK_ROW -> { LiveOptions.setChannelMark(c, (LiveOptions.channelMark(c) + dir + 3) % 3); on.invalidate(); announce(); return }
            VOICE_ROW -> { LiveOptions.setVoiceChannels(c, !LiveOptions.voiceChannels(c)); announce(); return }
            VOICE_COMMANDS_ROW -> { LiveOptions.setVoiceCommands(c, !LiveOptions.voiceCommands(c)); announce(); return }
            RES_BADGE_ROW -> { LiveOptions.setResolutionBadges(c, !LiveOptions.resolutionBadges(c)); on.invalidate(); announce(); return }
            GUIDE_PANEL_ROW -> { LiveOptions.setGuidePanel(c, !LiveOptions.guidePanel(c)); announce(); return }
            GUIDE_SEARCH_ROW -> { LiveOptions.setGuideSearchFull(c, !LiveOptions.guideSearchFull(c)); announce(); return }
            COMMUNITY_ON_ROW -> { LiveOptions.setCommunityDesigns(c, !LiveOptions.communityDesigns(c)); announce(); return }
            UNRATED_ROW -> {
                val on = !LiveOptions.unratedNeedsPin(c)
                family(Runnable { LiveOptions.setUnratedNeedsPin(context(), on) })
                return
            }
            RECORD_EARLY_ROW -> {
                LiveOptions.setRecordPadding(c, LiveOptions.step(LiveOptions.RECORD_EARLY, LiveOptions.recordEarly(c), dir), LiveOptions.recordLate(c))
                LiveSchedule.armAll(c)
                announce()
                return
            }
            RECORD_LATE_ROW -> {
                LiveOptions.setRecordPadding(c, LiveOptions.recordEarly(c), LiveOptions.step(LiveOptions.RECORD_LATE, LiveOptions.recordLate(c), dir))
                announce()
                return
            }
            REMIND_LEAD_ROW -> {
                LiveOptions.setRemind(c, LiveOptions.step(LiveOptions.REMIND_LEAD, LiveOptions.remindLead(c), dir), LiveOptions.remindAuto(c))
                LiveSchedule.armAll(c)      // the alarms move with it
                announce()
                return
            }
            REMIND_AUTO_ROW -> { LiveOptions.setRemind(c, LiveOptions.remindLead(c), !LiveOptions.remindAuto(c)); announce(); return }
            HISTORY_ROW -> {
                LiveOptions.setHistoryMax(c, LiveOptions.step(LiveOptions.HISTORY_MAX, LiveOptions.historyMax(c), dir))
                Xtream.trimRecent(c)
                on.historyChanged()
                announce()
                return
            }
            CC_ON_ROW -> {
                on.setSubtitlesOn(!LiveOptions.subtitles(c))
                announce()
                return
            }
            CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW -> {
                var size = LiveOptions.ccSize(c)
                var color = LiveOptions.ccColor(c)
                var style = LiveOptions.ccStyle(c)
                if (focus == CC_SIZE_ROW) size = (size + dir + LiveOptions.CC_SIZES.size) % LiveOptions.CC_SIZES.size
                else if (focus == CC_COLOR_ROW) color = (color + dir + LiveOptions.CC_COLORS.size) % LiveOptions.CC_COLORS.size
                else style = (style + dir + LiveOptions.CC_STYLES) % LiveOptions.CC_STYLES
                LiveOptions.setCaptions(c, size, color, style)
                on.captionsChanged()
                announce()
                return
            }
            TEXT_SCALE_ROW -> { textScale(LiveOptions.step(LiveOptions.TEXT_SCALES, LiveOptions.textChoice(c), dir)); return }
            HOME_GROUND_ROW -> {
                LiveOptions.setFlagOption(c, "homeGround", !LiveOptions.homeGround(c))
                LiveTheme.groundOn = LiveOptions.homeGround(c)
                on.restyle()
                announce()
                return
            }
            HIGH_CONTRAST_ROW -> {
                val on = !LiveOptions.highContrast(c)
                LiveOptions.setHighContrast(c, on)
                LiveTheme.contrast(on)
                this.on.themeChanged()
                this.on.restyle()
                announce()
                return
            }
            OPACITY_ROW -> {
                LiveOptions.setPanelOpacity(c, LiveOptions.step(LiveOptions.PANEL_OPACITY, LiveOptions.panelOpacity(c), dir))
                opacity = LiveOptions.panelOpacity(c)
                announce()
                return
            }
            THEME_ROW -> {
                if (!ownColor()) {
                    on.flash(Ui.tr("Escolha o design Glassio, ou o foco do Glassio no Personalizado, para escolher uma cor",
                        "Pick the Glassio design, or Glassio's focus in Custom, to choose a color"))
                    return
                }
                LiveTheme.set(c, (LiveTheme.current() + dir + LiveTheme.COUNT) % LiveTheme.COUNT)
                on.restyle()
                announce()
                return
            }
            STYLE_ROW -> {
                LiveTheme.setStyle(c, LiveTheme.step(LiveTheme.style(), dir, false, LiveTheme.listed(false, LiveTheme.used())))
                LiveTheme.applyFonts(c)
                on.restyle()
                announce()
                return
            }
            CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, CUSTOM_ROUND_ROW, CUSTOM_LAYOUT_ROW, CUSTOM_INFO_ROW, CUSTOM_FONT_ROW -> {     // the next design for that part, in the lists' order, round
                val part = partOf(focus)
                val n = LiveTheme.SOURCES.size
                LiveTheme.setCustomPart(c, part, LiveTheme.SOURCES[(LiveTheme.sourceIndex(LiveTheme.customPart(part)) + dir + n) % n])
                restyled(c)
                return
            }
            MORNING_ROW -> {
                LiveTheme.setMorning(c, LiveTheme.step(LiveTheme.morningStyle(), dir, true, LiveTheme.listed(false, LiveTheme.used())))
                LiveTheme.applyFonts(c)
                on.restyle()
                announce()
                return
            }
            LATE_ROW -> {
                LiveTheme.setLate(c, LiveTheme.step(LiveTheme.lateStyle(), dir, true, LiveTheme.listed(false, LiveTheme.used())))
                LiveTheme.applyFonts(c)
                on.restyle()
                announce()
                return
            }
            NIGHT_ROW -> {       // the same, or one of the designs in the lists' order, round
                LiveTheme.setNight(c, LiveTheme.step(LiveTheme.nightStyle(), dir, true, LiveTheme.listed(false, LiveTheme.used())))
                LiveTheme.applyFonts(c)
                on.restyle()
                announce()
                return
            }
            GUIDE_HOURS_ROW -> { LiveOptions.setGuideHours(c, LiveOptions.step(LiveOptions.GUIDE_HOURS, LiveOptions.guideHours(c), dir)); announce(); return }
            PAST_DAYS_ROW -> { LiveOptions.setPastDays(c, LiveOptions.step(LiveOptions.PAST_DAYS, LiveOptions.pastDays(c), dir)); announce(); return }
            GUIDE_START_ROW -> { LiveOptions.setGuideOnStart(c, !LiveOptions.guideOnStart(c)); announce(); return }
            FULL_GUIDE_ROW -> {
                LiveOptions.setFullGuide(c, !LiveOptions.fullGuide(c))
                if (LiveOptions.fullGuide(c)) on.updateGuide(false)
                on.guideReplaced()
                announce()
                return
            }
            DAYS_AHEAD_ROW -> { LiveOptions.setDaysAhead(c, LiveOptions.step(LiveOptions.DAYS_AHEAD, LiveOptions.daysAhead(c), dir)); announce(); return }
            GUIDE_SHIFT_ROW -> { shiftGuide(c, LiveOptions.step(LiveOptions.GUIDE_SHIFTS, LiveOptions.guideShiftMinutes(c), dir)); announce(); return }
            BOOT_ROW -> { LiveOptions.setStartOnBoot(c, !LiveOptions.startOnBoot(c)); announce(); return }
            WAKE_ROW -> { LiveOptions.setStartOnWake(c, !LiveOptions.startOnWake(c)); announce(); return }
            HOME_ROW -> { LiveOptions.setHomeOnStart(c, !LiveOptions.homeOnStart(c)); announce(); return }
            MATCH_ROW -> { setMatchAlerts(c, !LiveOptions.followAll(c)); announce(); return }
            MATCH_STYLE_ROW -> { LiveOptions.setMatchCard(c, !LiveOptions.matchCard(c)); announce(); return }
            GUIDE_FOCUS_ROW -> { guideLook(c, "guideSoft", !LiveOptions.guideSoft(c)); announce(); return }
            GUIDE_LOGOS_ROW -> { guideLook(c, "guideBigLogos", !LiveOptions.guideBigLogos(c)); announce(); return }
            GUIDE_GREY_ROW -> { guideLook(c, "guideGrey", !LiveOptions.guideGrey(c)); announce(); return }
            GUIDE_STATUS_ROW -> { guideLook(c, "guideStatus", !LiveOptions.guideStatus(c)); announce(); return }
            GUIDE_SIZE_ROW -> { sizeGuide(c, !LiveOptions.guideCompact(c)); announce(); return }
            REMIND_WATCHING_ROW -> { LiveOptions.setRemindWatching(c, !LiveOptions.remindWatching(c)); announce(); return }
            SCORES_ROW -> { LiveOptions.setScores(c, !LiveOptions.scores(c)); announce(); return }
            SPOILER_GUARD_ROW -> { LiveOptions.setSpoilerGuard(c, !LiveOptions.spoilerGuard(c)); announce(); return }
            MOMENTS_TIMING_ROW -> {
                LiveOptions.setMomentsShift(c, LiveOptions.step(LiveOptions.MOMENTS_SHIFT, LiveOptions.momentsShift(c), dir))
                announce()
                return
            }
            UP_NEXT_ROW -> { LiveOptions.setUpNextCard(c, !LiveOptions.upNextCard(c)); announce(); return }
            GOALS_ROW -> {
                if (LiveOptions.scores(c)) LiveOptions.setGoalAlerts(c, !LiveOptions.goalAlerts(c))
                announce()
                return
            }
            MATCH_NEWS_ROW -> {
                if (LiveOptions.scores(c)) LiveOptions.setMatchNews(c, !LiveOptions.matchNews(c))
                announce()
                return
            }
            RED_CARD_ROW -> {
                if (LiveOptions.scores(c)) LiveOptions.setRedCardAlerts(c, !LiveOptions.redCardAlerts(c))
                announce()
                return
            }
            KIDS_LIMIT_ROW -> { val v = LiveOptions.step(LiveFamily.LIMITS, LiveFamily.limit(c), dir); family(Runnable { LiveFamily.setLimit(context(), v) }); return }
            KIDS_BEDTIME_ROW -> { val v = LiveOptions.step(LiveFamily.BEDTIMES, LiveFamily.bedtime(c), dir); family(Runnable { LiveFamily.setBedtime(context(), v) }); return }
            KIDS_AGE_ROW -> { val v = LiveOptions.step(LiveFamily.KIDS_AGES, LiveFamily.kidsAge(c), dir); family(Runnable { LiveFamily.setKidsAge(context(), v) }); return }
            AGE_ROW -> {
                val age = LiveOptions.step(LiveOptions.AGE_LOCKS, LiveOptions.ageLock(c), dir)
                if (age > 0 && !LiveOptions.hasPin(c)) {     // the lock needs a PIN: one now
                    on.askNewPin {
                        LiveOptions.setAgeLock(context(), age)
                        announce()
                        on.invalidate()
                    }
                    return
                }
                LiveOptions.setAgeLock(c, age)
                if (age > 0 && !LiveOptions.fullGuide(c)) on.flash(Ui.tr("As classificações vêm do guia completo: ligue-o em Guia.",
                    "Ratings come from the full guide: turn it on in Guide."))
                announce()
                return
            }
            PREVIEW_ROW -> { LiveOptions.setHomePreviews(c, !LiveOptions.homePreviews(c)); announce(); return }
            else -> {
            }
        }
        if (focus == CHANNEL_SORT_ROW) {
            LiveOptions.setChannelSort(c, (LiveOptions.channelSort(c) + dir + 3) % 3)
            on.sortChanged()
            announce()
            return
        }
        if (focus == CATEGORY_SORT_ROW) {
            val byName = LiveOptions.categorySort(c) == LiveOptions.BY_NAME
            LiveOptions.setCategorySort(c, if (byName) LiveOptions.PROVIDER else LiveOptions.BY_NAME)
            on.sortChanged()
            announce()
            return
        }
        if (focus == FORMAT_ROW) {
            val at = Arrays.asList(*FORMATS).indexOf(LiveOptions.format(c))
            LiveOptions.setFormat(c, FORMATS[(Math.max(0, at) + dir + FORMATS.size) % FORMATS.size])
        } else {
            LiveOptions.setBuffer(c, LiveOptions.nextBuffer(LiveOptions.buffer(c), dir))
        }
        on.playbackChanged()
        announce()
    }

    /** Match alerts set: the followed reminders made again for it (off the screen's thread). */
    protected fun setMatchAlerts(c: Context, all: Boolean) {
        if (all == LiveOptions.followAll(c)) return
        LiveOptions.setFollowAll(c, all)
        val app = c.applicationContext
        Thread({ LiveFollow.redo(app) }, "follow-redo").start()
    }

    /** Section [s]'s settings as they first were (never the PIN, the accounts nor the lists). */
    protected fun reset(c: Context, s: Int) {
        when (s) {
            0 -> {     // Playback
                LiveOptions.forget(c, "format", "buffer", "liveReserve", "growReserve", "rewindAny", "bridgeDrops", "frameRate", "passthrough", "audioLanguage", "tunneling", "merge")
                on.playbackChanged()
                on.relist()
                LiveOptions.forget(c, "playerButtons", "okOnBar", "streamLine", "streamDetails", "titleScroll", "infoPicture", "settingsTray", "troubleHelp", "playerStays", "playerOrder", "rewindInto", "catchUpSpeed", "smallPicture", "openingScreen", "changeScreen", "tuneCard", "pastButtons")
                LiveOptions.forget(c, "multiOkFull", "multiFreeze", "catchupNext", "homeOnStart", "ccSize", "ccColor", "ccStyle")
                LiveOptions.setStartOnBoot(c, false)
                LiveOptions.setStartOnWake(c, false)
                LiveOptions.setHomePreviews(c, true)
                on.setSubtitlesOn(false)
                on.captionsChanged()
            }
            1 -> {     // Channels and categories
                LiveOptions.forget(c, "channelSort", "categorySort", "byCountry", "foldCategories", "groupSort", "joinCategories", "apartCategories", "suggestFavorites")
                LiveOptions.setCountryTags(c, true)
                LiveOptions.setVoiceChannels(c, true)
                LiveOptions.setResolutionBadges(c, true)
                if (LiveOptions.logoSource(c) != LiveOptions.LOGOS_PROVIDER) setLogoSource(c, LiveOptions.LOGOS_PROVIDER)
                on.sortChanged()
            }
            2 -> {     // Guide
                LiveOptions.forget(c, "guideHours", "pastDays", "fullGuide", "fastGuide", "daysAhead", "guideOnStart", "guideLogosLeft", "guideSoft", "guideBigLogos", "guideGrey", "guideStatus", "guideTags", "workOutRepeats", "correctTags", "dateTags", "kickTags", "premieres")
                on.restyle()
                if (LiveOptions.guideShiftMinutes(c) != 0) shiftGuide(c, 0)
                if (LiveOptions.guideCompact(c)) sizeGuide(c, false)
                on.guideReplaced()
            }
            DESIGN_SECTION -> {
                LiveTheme.resetAll(c)
                LiveOptions.forget(c, "panelOpacity", "playerLogoSteady", "homeGround")
                LiveTheme.groundOn = true
                opacity = LiveOptions.panelOpacity(c)
                LiveTheme.applyFonts(c)
                on.restyle()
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
                LiveOptions.forget(c, "recordOff", "streamLimit", "attention", "missedShows", "recordPlaces")
                LiveSchedule.armAll(c)
            }
            PARENTAL_SECTION -> {     // the age lock and the profiles' options (never the PIN)
                LiveOptions.forget(c, "ageLock", "askProfile", "historyMax")
                on.historyChanged()
            }
            else -> {
            }
        }
    }

    protected fun context(): Context {
        return fresh ?: on.context
    }

    companion object {
        internal const val FORMAT_ROW = 0
        internal const val BUFFER_ROW = 1
        internal const val FRAME_RATE_ROW = 2
        internal const val PASSTHROUGH_ROW = 3
        internal const val TUNNELING_ROW = 4
        internal const val MERGE_ROW = 5
        internal const val CHANNEL_SORT_ROW = 6
        internal const val CATEGORY_SORT_ROW = 7
        internal const val GUIDE_HOURS_ROW = 8
        internal const val PAST_DAYS_ROW = 9
        internal const val GUIDE_START_ROW = 10
        internal const val FULL_GUIDE_ROW = 11
        internal const val DAYS_AHEAD_ROW = 12
        internal const val GUIDE_SOURCE_ROW = 13
        internal const val GUIDE_NOW_ROW = 14
        internal const val BOOT_ROW = 15
        internal const val WAKE_ROW = 16
        internal const val PREVIEW_ROW = 17
        internal const val SCHEDULE_ROW = 18
        internal const val SEPARATE_ROW = 19
        internal const val HIDDEN_ROW = 20
        internal const val ORDER_ROW = 21
        internal const val PIN_ROW = 22
        internal const val LOCKED_ROW = 23
        internal const val SIGN_OUT_ROW = 24
        internal const val REMIND_LEAD_ROW = 25
        internal const val REMIND_AUTO_ROW = 26
        internal const val SERIES_ROW = 27
        internal const val THEME_ROW = 28
        internal const val HISTORY_ROW = 29
        internal const val CLEAR_HISTORY_ROW = 30
        internal const val EXPORT_ROW = 31
        internal const val IMPORT_ROW = 32
        internal const val PLAYLISTS_ROW = 33
        internal const val ADD_PLAYLIST_ROW = 34
        internal const val OPACITY_ROW = 35
        internal const val CC_ON_ROW = 36
        internal const val CC_SIZE_ROW = 37
        internal const val CC_STYLE_ROW = 38
        internal const val CC_COLOR_ROW = 39
        internal const val AUDIO_LANG_ROW = 40
        internal const val HOME_ROW = 41
        internal const val PROFILES_ROW = 42
        internal const val ASK_PROFILE_ROW = 43
        internal const val FOLLOW_ROW = 44
        internal const val AGE_ROW = 45
        internal const val SUBSCRIPTION_ROW = 46
        internal const val HEALTH_ROW = 47
        internal const val STYLE_ROW = 48
        internal const val NIGHT_ROW = 49
        internal const val CUSTOM_BG_ROW = 50
        internal const val CUSTOM_ROUND_ROW = 51
        internal const val CUSTOM_LAYOUT_ROW = 52
        internal const val MORNING_ROW = 53
        internal const val LATE_ROW = 54
        internal const val CODE_ROW = 55
        internal const val RESET_ROW = 56
        internal const val MATCH_ROW = 57
        internal const val MATCH_STYLE_ROW = 58
        internal const val REMIND_WATCHING_ROW = 59
        internal const val GUIDE_SHIFT_ROW = 60
        internal const val GUIDE_SIZE_ROW = 61
        internal const val SCORES_ROW = 62
        internal const val GOALS_ROW = 63
        internal const val RECORD_LIST_ROW = 64
        internal const val RECORDINGS_ROW = 65
        internal const val SERIES_RECORD_ROW = 66
        internal const val RECORD_EARLY_ROW = 67
        internal const val RECORD_LATE_ROW = 68
        internal const val COUNTRY_ROW = 69
        internal const val VOICE_ROW = 70
        internal const val GUIDE_ALIGN_ROW = 71
        internal const val PLAYER_LOGO_ROW = 72
        internal const val LOGO_SOURCE_ROW = 73
        internal const val CUSTOM_FOCUS_ROW = 74
        internal const val CUSTOM_INFO_ROW = 75
        internal const val CUSTOM_FONT_ROW = 76
        internal const val REWIND_ANY_ROW = 77
        internal const val KEEP_DAYS_ROW = 79
        internal const val KEEP_SHOW_ROW = 80
        internal const val HIDE_NO_GUIDE_ROW = 81
        internal const val LOCK_ADULT_ROW = 82
        internal const val MATCH_NEWS_ROW = 83
        internal const val RED_CARD_ROW = 84
        internal const val CHANNEL_MARK_ROW = 85
        internal const val SPOILER_GUARD_ROW = 86
        internal const val UP_NEXT_ROW = 87
        internal const val CHECK_ROW = 88
        internal const val GUIDE_PAGE_ROW = 89
        internal const val KEEP_PAST_ROW = 190
        internal const val CATCHUP_TABLE_ROW = 191
        internal const val MATCH_NAMES_ROW = 192
        internal const val HD_TWINS_ROW = 193
        internal const val AVOID_BAD_ROW = 194
        internal const val CLASHES_ROW = 195
        internal const val RECORD_DRIVE_ROW = 196
        internal const val SMART_ROW = 197
        internal const val SMART_FOLLOW_ROW = 198
        internal const val SMART_NEW_ROW = 199
        internal const val SMART_ADD_ROW = 200
        internal const val MATCH_CENTRE_ROW = 201
        internal const val CLOSE_GAMES_ROW = 202
        internal const val ALERTS_HOME_ROW = 203
        internal const val ALERTS_QUIET_ROW = 204
        internal const val MULTI_CHIP_ROW = 205
        internal const val PREVIEW_CHANNEL_ROW = 206
        internal const val BREAKS_ROW = 207
        internal const val BREAKS_AUTO_ROW = 208
        internal const val KIDS_LIMIT_ROW = 209
        internal const val KIDS_BEDTIME_ROW = 210
        internal const val KIDS_AGE_ROW = 211
        internal const val VOICE_COMMANDS_ROW = 212
        internal const val UNRATED_ROW = 213
        internal const val TEXT_SCALE_ROW = 214
        internal const val HIGH_CONTRAST_ROW = 215
        internal const val SAVE_DESIGN_ROW = 216
        internal const val MY_DESIGNS_ROW = 217
        internal const val COMMUNITY_ROW = 218
        internal const val COMMUNITY_ON_ROW = 219
        internal const val RES_BADGE_ROW = 220
        internal const val HAND_GUIDES_ROW = 222
        internal const val GUIDE_SEARCH_ROW = 223
        internal const val GUIDE_PANEL_ROW = 224
        internal const val MOMENTS_TIMING_ROW = 225
        internal const val CATCHUP_NEXT_ROW = 227
        internal const val RECORD_OFF_ROW = 228
        internal const val LIMIT_ROW = 229
        internal const val GUIDE_FOCUS_ROW = 230
        internal const val GUIDE_LOGOS_ROW = 231
        internal const val GUIDE_GREY_ROW = 232
        internal const val GUIDE_STATUS_ROW = 233
        internal const val ATTENTION_ROW = 234
        internal const val MISSED_ROW = 235
        internal const val MULTI_OK_ROW = 236
        internal const val MULTI_FREEZE_ROW = 237
        internal const val SUGGEST_ROW = 239
        // Rows that open some of the others (short settings).
        internal const val SNOOZE_ROW = 251
        internal const val BEST_ROW = 252
        internal const val WARN_ROW = 253
        internal const val TELL_ROW = 254
        internal const val TAGS_ROW = 255
        internal const val REPEATS_ROW = 256
        internal const val CORRECT_ROW = 257
        internal const val FIRSTS_ROW = 258
        internal const val HIDE_ALL_ROW = 259
        internal const val PLAYER_BUTTONS_ROW = 260
        internal const val OK_OPENS_ROW = 261
        internal const val STREAM_LINE_ROW = 262
        internal const val TROUBLE_ROW = 263
        internal const val PLAYER_STAYS_ROW = 264
        internal const val SPEED_ROW = 266
        internal const val REWIND_INTO_ROW = 265
        internal const val SMALL_PIC_ROW = 268
        internal const val TUNE_CARD_ROW = 269
        internal const val PAST_BUTTONS_ROW = 270
        internal const val RESERVE_ROW = 271
        internal const val TITLE_ROW = 272
        internal const val INFO_PICTURE_ROW = 277
        internal const val FAST_GUIDE_ROW = 278
        internal const val SETTINGS_TRAY_ROW = 279
        internal const val BRIDGE_ROW = 274
        internal const val GROW_ROW = 275
        internal const val HOME_GROUND_ROW = 276
        internal const val DATES_ROW = 290
        internal const val KICKS_ROW = 291
        internal const val BY_COUNTRY_ROW = 292
        internal const val PLACES_ROW = 293
        internal const val FOLD_ROW = 294
        internal const val JOIN_ROW = 295
        internal const val HIDDEN_CHANNELS_ROW = 296
        internal const val OPENING_ROW = 297
        internal const val CHANGE_ROW = 298
        internal const val GROUP_SORT_ROW = 299
        internal const val LIVE_MATCHES_ROW = 300
        internal const val NEW_SHOWS_ROW = 301
        internal const val HEAD_STREAM = 90
        internal const val HEAD_SOUND = 91
        internal const val HEAD_START = 92
        internal const val HEAD_PARENTAL = 93
        internal const val HEAD_PROFILES = 94
        internal const val MAIN_ROWS = 94
        // A list at the left, the live window at its right.
        internal const val X = 440f
        internal const val R = 1180f
        internal const val TOP = 170f
        internal const val ROW_H = 66f
        internal const val STEP = 74f
        /** The live window and the words under it, at the right of a section. */
        internal val WIN_X: Float get() = if (LiveTheme.ownSizes()) 1240f else 1224f
        internal const val WIN_Y = 56f
        internal const val WIN_W = 600f
        internal const val WIN_H = 338f
        internal val RAIL_X: Float get() = LiveTheme.edge()
        internal const val RAIL_R = 396f
        internal const val RAIL_TOP = 170f
        internal const val RAIL_H = 58f
        internal const val RAIL_STEP = 66f
        internal const val DESIGN_SECTION = 3
        internal const val REMINDERS_SECTION = 4
        internal const val RECORDINGS_SECTION = 5
        internal const val PARENTAL_SECTION = 6
        internal const val INK = 0xFF1C1C1E.toInt()
        internal const val WHITE = 0xFFF5F5F7.toInt()
        internal val FORMATS = arrayOf(LiveOptions.AUTO, LiveOptions.TS, LiveOptions.HLS)
        /** Each section's settings (the remote's buttons have their own list). */
        internal const val KEYS_SECTION = 7
        /** Design without Custom's own rows (the design isn't Custom). */
        internal val THEME_PLAIN = intArrayOf(STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, THEME_ROW, CODE_ROW, SAVE_DESIGN_ROW, MY_DESIGNS_ROW,
            COMMUNITY_ROW, COMMUNITY_ON_ROW, OPACITY_ROW,
            HOME_GROUND_ROW, TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, RESET_ROW)

        /** A section's rows (Custom's parts only while Custom is the design). */
        /** An M3U or MAG playlist in use: no subscription to show (set as the settings open). */
        internal var noSubscription = false
        internal var withoutSubscription: IntArray? = null

        internal fun rowsOf(s: Int): IntArray {
            val rows = SECTION_ROWS[s]
            if (noSubscription && rows.size > 0 && rows[0] == SUBSCRIPTION_ROW) {
                if (withoutSubscription == null) withoutSubscription = Arrays.copyOfRange(rows, 1, rows.size)
                return withoutSubscription!!
            }
            if (LiveTheme.style() == LiveTheme.CUSTOM) {
                // (One player for every design: no info bar to pick.)
                return if (rows.contains(CUSTOM_INFO_ROW)) rows.filter { it != CUSTOM_INFO_ROW }.toIntArray() else rows
            }
            for (id in rows) if (id == CUSTOM_BG_ROW) return THEME_PLAIN
            return rows
        }

        /** Whether the focus color picked shows: the design's focus is Glassio's (Glassio, or Custom with Glassio's focus). */
        internal fun ownColor(): Boolean {
            return LiveTheme.style() == LiveTheme.ZERO || LiveTheme.style() == LiveTheme.CUSTOM && LiveTheme.customPart(LiveTheme.FOCUS) == LiveTheme.ZERO
        }

        /** The part of Custom row `id` picks (LiveTheme.COLORS…), -1: not one of them. */
        internal fun partOf(id: Int): Int {
            return when (id) {
                CUSTOM_BG_ROW -> LiveTheme.COLORS
                CUSTOM_FOCUS_ROW -> LiveTheme.FOCUS
                CUSTOM_ROUND_ROW -> LiveTheme.CORNERS
                CUSTOM_LAYOUT_ROW -> LiveTheme.GUIDE
                CUSTOM_INFO_ROW -> LiveTheme.INFO
                CUSTOM_FONT_ROW -> LiveTheme.LETTERS
                else -> -1
            }
        }

        internal val SECTION_ROWS: Array<IntArray> = arrayOf(
            intArrayOf(HEAD_STREAM, CHECK_ROW, FORMAT_ROW, BUFFER_ROW, RESERVE_ROW, GROW_ROW, REWIND_ANY_ROW, BRIDGE_ROW, PLAYER_BUTTONS_ROW, OK_OPENS_ROW, SETTINGS_TRAY_ROW, STREAM_LINE_ROW, TITLE_ROW, INFO_PICTURE_ROW, TROUBLE_ROW, PLAYER_STAYS_ROW, REWIND_INTO_ROW, SPEED_ROW, SMALL_PIC_ROW, CHANGE_ROW, TUNE_CARD_ROW, PAST_BUTTONS_ROW, CATCHUP_NEXT_ROW, FRAME_RATE_ROW, TUNNELING_ROW, MULTI_CHIP_ROW, MULTI_OK_ROW, MULTI_FREEZE_ROW, MERGE_ROW, HD_TWINS_ROW, AVOID_BAD_ROW, SEPARATE_ROW, HEALTH_ROW,
                HEAD_SOUND, PASSTHROUGH_ROW, AUDIO_LANG_ROW, CC_ON_ROW, CC_SIZE_ROW, CC_STYLE_ROW, CC_COLOR_ROW,
                HEAD_START, BOOT_ROW, WAKE_ROW, OPENING_ROW, PREVIEW_ROW, RESET_ROW),
            intArrayOf(SUGGEST_ROW, CHANNEL_SORT_ROW, CATEGORY_SORT_ROW, BY_COUNTRY_ROW, FOLD_ROW, GROUP_SORT_ROW, JOIN_ROW, CHANNEL_MARK_ROW, RES_BADGE_ROW, LOGO_SOURCE_ROW, COUNTRY_ROW, VOICE_ROW, VOICE_COMMANDS_ROW, HIDE_NO_GUIDE_ROW, HISTORY_ROW, CLEAR_HISTORY_ROW, HIDDEN_ROW, HIDE_ALL_ROW, HIDDEN_CHANNELS_ROW, ORDER_ROW,
                RESET_ROW),
            intArrayOf(GUIDE_PAGE_ROW, GUIDE_SIZE_ROW, GUIDE_FOCUS_ROW, GUIDE_LOGOS_ROW, GUIDE_GREY_ROW, GUIDE_STATUS_ROW, TAGS_ROW, REPEATS_ROW, CORRECT_ROW, DATES_ROW, KICKS_ROW, FIRSTS_ROW, GUIDE_HOURS_ROW, PAST_DAYS_ROW, KEEP_PAST_ROW, CATCHUP_TABLE_ROW, MATCH_NAMES_ROW, HAND_GUIDES_ROW, GUIDE_PANEL_ROW, GUIDE_SEARCH_ROW, GUIDE_START_ROW, FULL_GUIDE_ROW, FAST_GUIDE_ROW, DAYS_AHEAD_ROW, GUIDE_SOURCE_ROW, GUIDE_SHIFT_ROW, GUIDE_NOW_ROW,
                PREVIEW_CHANNEL_ROW, SMART_ROW, SMART_FOLLOW_ROW, SMART_NEW_ROW, SMART_ADD_ROW, RESET_ROW),
            intArrayOf(STYLE_ROW, MORNING_ROW, NIGHT_ROW, LATE_ROW, CUSTOM_BG_ROW, CUSTOM_FOCUS_ROW, THEME_ROW, CUSTOM_ROUND_ROW,
                CUSTOM_INFO_ROW, CUSTOM_FONT_ROW, CODE_ROW, SAVE_DESIGN_ROW, MY_DESIGNS_ROW, COMMUNITY_ROW, COMMUNITY_ON_ROW, OPACITY_ROW, HOME_GROUND_ROW, TEXT_SCALE_ROW, HIGH_CONTRAST_ROW, RESET_ROW),
            intArrayOf(REMIND_LEAD_ROW, REMIND_AUTO_ROW, SNOOZE_ROW, BEST_ROW, REMIND_WATCHING_ROW, SCHEDULE_ROW, SERIES_ROW, FOLLOW_ROW, MATCH_ROW, MATCH_STYLE_ROW, LIVE_MATCHES_ROW, NEW_SHOWS_ROW, UP_NEXT_ROW, SCORES_ROW, MATCH_CENTRE_ROW, SPOILER_GUARD_ROW, MOMENTS_TIMING_ROW, GOALS_ROW, CLOSE_GAMES_ROW, MATCH_NEWS_ROW, RED_CARD_ROW, ALERTS_HOME_ROW, ALERTS_QUIET_ROW,
                RESET_ROW),
            intArrayOf(RECORD_EARLY_ROW, RECORD_LATE_ROW, RECORD_OFF_ROW, LIMIT_ROW, ATTENTION_ROW, MISSED_ROW, RECORD_LIST_ROW, SERIES_RECORD_ROW, RECORDINGS_ROW, PLACES_ROW, CLASHES_ROW, RECORD_DRIVE_ROW, BREAKS_ROW, BREAKS_AUTO_ROW, KEEP_DAYS_ROW, KEEP_SHOW_ROW, RESET_ROW),
            intArrayOf(HEAD_PARENTAL, PIN_ROW, LOCKED_ROW, LOCK_ADULT_ROW, AGE_ROW, UNRATED_ROW, HEAD_PROFILES, PROFILES_ROW, ASK_PROFILE_ROW, KIDS_LIMIT_ROW, KIDS_BEDTIME_ROW, KIDS_AGE_ROW, RESET_ROW),
            intArrayOf(),
            intArrayOf(SUBSCRIPTION_ROW, EXPORT_ROW, IMPORT_ROW, PLAYLISTS_ROW, ADD_PLAYLIST_ROW, WARN_ROW, TELL_ROW, SIGN_OUT_ROW))

        // MARK: - Short settings: what's changed most, the rest behind More settings

        internal fun `in`(a: IntArray, id: Int): Boolean {
            for (x in a) if (x == id) return true
            return false
        }

        internal fun head(id: Int): Boolean {
            return id >= HEAD_STREAM && id <= HEAD_PROFILES
        }

        /** What's set for later: the recordings, or everything else (reminders and their switches). */
        internal fun scheduled(c: Context, recordings: Boolean): MutableList<LiveSchedule.Item> {
            val out: MutableList<LiveSchedule.Item> = ArrayList()
            for (it in LiveSchedule.all(c)) if ((it.kind!! == LiveSchedule.RECORD) == recordings) out.add(it)
            return out
        }

        /** The series rules: the recording ones, or the reminder ones. */
        internal fun series(c: Context, recordings: Boolean): MutableList<LiveSeries.Rule> {
            val out: MutableList<LiveSeries.Rule> = ArrayList()
            for (r in LiveSeries.all(c)) if ((r.kind!! == LiveSchedule.RECORD) == recordings) out.add(r)
            return out
        }

        internal fun sectionName(s: Int): String {
            return when (s) {
                0 -> Ui.tr("Assistindo", "Watching")
                1 -> Ui.tr("Canais", "Channels")
                2 -> Ui.tr("Guia", "Guide")
                DESIGN_SECTION -> Ui.tr("Aparência", "Look")
                REMINDERS_SECTION -> Ui.tr("Alertas", "Alerts")
                RECORDINGS_SECTION -> Ui.tr("Gravações", "Recordings")
                PARENTAL_SECTION -> Ui.tr("Família", "Family")
                KEYS_SECTION -> Ui.tr("Controle remoto", "Remote")
                else -> Ui.tr("Conta", "Account")
            }
        }

        /** Design `d`'s lettering in `r`: a big "Aa" and a line of a guide, on the background in use. */
        internal fun drawLettering(c: Context, cv: Canvas, r: RectF, d: Int, p: Paint) {
            p.shader = null
            p.color = LiveTheme.bg
            cv.drawRect(r, p)
            val family = LiveTheme.family(d)
            p.color = LiveTheme.pg(0xFFF5F5F7.toInt())
            p.typeface = Ui.sample(c, family, 600 + LiveTheme.bolder(d))
            p.textSize = r.height() * 0.34f
            cv.drawText("Aa", r.left + r.width() * 0.08f, r.top + r.height() * 0.5f, p)
            p.color = LiveTheme.pg(0xB3FFFFFF.toInt())
            p.typeface = Ui.sample(c, family, 400 + LiveTheme.bolder(d))
            p.textSize = r.height() * 0.13f
            cv.drawText(Ui.time(System.currentTimeMillis()) + "  " + Ui.tr("Notícias", "News"), r.left + r.width() * 0.08f,
                r.top + r.height() * 0.78f, p)
            p.typeface = null
        }

        /** How the folded groups are sorted, in words. */
        internal fun groupSortName(s: Int): String = when (s) {
            LiveFold.BY_NAME -> Ui.tr("Por nome (A–Z)", "By name (A–Z)")
            LiveFold.BY_SIZE -> Ui.tr("Por tamanho", "By size")
            LiveFold.YOURS -> Ui.tr("Sua ordem", "Your order")
            else -> Ui.tr("Inteligente", "Smart")
        }

        internal fun tagsName(which: Int): String {
            return if (which == 0) Ui.tr("Todas", "All") else if (which == 1) Ui.tr("Só ao vivo e novo", "Live and new only") else Ui.tr("Desligado", "Off")
        }

        internal fun streamLineName(how: Int): String =
            if (how == LiveOptions.DETAILS_OFF) Ui.tr("Desligado", "Off") else if (how == LiveOptions.DETAILS_WORDS) Ui.tr("Sob o título", "Under the title") else Ui.tr("Selos na linha", "Badges on the line")

        internal fun speedName(how: Int): String =
            if (how == LiveOptions.SPEED_OFF) Ui.tr("Desligado", "Off") else if (how == LiveOptions.SPEED_ALWAYS) Ui.tr("Sempre", "Always") else Ui.tr("Só o botão", "Button only")

        internal fun momentsName(sec: Int): String = if (sec == 0) Ui.tr("Exato", "Exact") else if (sec < 60) "+$sec s" else "+" + sec / 60 + Ui.min()

        internal fun snoozeName(minutes: Int): String {
            return if (minutes == 0) Ui.tr("Desligado", "Off") else "$minutes min"
        }

        internal fun missedName(how: Int): String {
            return if (how == LiveOptions.MISSED_FETCHES) Ui.tr("Da reprise, sozinho", "Get from catch-up") else if (how == LiveOptions.MISSED_OFF) Ui.tr("Desligado", "Off") else Ui.tr("Perguntar", "Ask")
        }

        internal fun limitName(how: Int): String {
            return if (how == LiveOptions.LIMIT_TELLS) Ui.tr("Avisar", "Tell me") else if (how == LiveOptions.LIMIT_OFF) Ui.tr("Desligado", "Off") else Ui.tr("Perguntar", "Ask")
        }

        internal fun recordOffName(how: Int): String {
            return if (how == LiveOptions.OFF_BLACK) Ui.tr("Tela preta", "Black screen") else if (how == LiveOptions.OFF_TURNS_OFF) Ui.tr("Desligar", "Turn off") else Ui.tr("Perguntar", "Ask")
        }

        internal fun catchupNextName(how: Int): String {
            return if (how == LiveOptions.NEXT_PANEL) Ui.tr("Painel grande", "Full panel") else if (how == LiveOptions.NEXT_OFF) Ui.tr("Desligado", "Off")
            else Ui.tr("Aviso no canto", "Corner card")
        }

        /** Glassio's switch: its purple when on, faint when off, the white knob at the side it's set to. */
        internal fun switchOn(): Int { return 0xFF34C759.toInt() }

        internal fun grow(rect: RectF) {
            val dx = rect.width() * 0.0175f / 2
            val dy = rect.height() * 0.035f / 2
            rect.inset(-dx, -dy)
        }

        internal fun visibleRows(): Int {
            return ((1040 - TOP) / STEP).toInt()
        }

        /** A caption setting's choice `i`, in words. */
        internal fun ccName(id: Int, i: Int): String {
            if (id == CC_SIZE_ROW) return if (i == 0) Ui.tr("Pequeno", "Small") else if (i == 1) Ui.tr("Médio", "Medium") else if (i == 2) Ui.tr("Grande", "Large")
            else Ui.tr("Muito grande", "Extra large")
            if (id == CC_COLOR_ROW) return if (i == 0) Ui.tr("Branco", "White") else if (i == 1) Ui.tr("Amarelo", "Yellow") else Ui.tr("Ciano", "Cyan")
            return if (i == LiveOptions.CC_BAND) Ui.tr("Faixa escura", "Dark band") else if (i == LiveOptions.CC_BOX) Ui.tr("Caixa preta", "Black box")
            else Ui.tr("Contorno", "Outline")
        }

        /** A buffer's name, the same wherever it's picked. */
        @JvmStatic
        fun bufferName(b: Int): String = when (b) {
            LiveOptions.SMALL -> Ui.tr("Pequeno", "Small")
            LiveOptions.LARGE -> Ui.tr("Grande", "Large")
            LiveOptions.EXTRA -> Ui.tr("Extra grande", "Extra large")
            else -> Ui.tr("Normal", "Normal")
        }

        /** What each choice of a words setting does (null when the names say it all). */
        internal fun details(id: Int): Array<String?>? {
            return when (id) {
                FORMAT_ROW -> arrayOf(Ui.tr("O que o seu provedor prefere", "What your provider prefers"),
                    Ui.tr("Estável, funciona com quase todos", "Steady, works with most providers"),
                    Ui.tr("Ajusta-se à internet; alguns canais demoram mais", "Adapts to your internet; some channels start slower"))
                BUFFER_ROW -> arrayOf(Ui.tr("O mais rápido ao trocar de canal; pode parar mais", "Fastest zapping; may stop more often"),
                    Ui.tr("Bom para quase todos", "Right for most"),
                    Ui.tr("Mais estável numa internet lenta", "Steadier on slow internet"),
                    Ui.tr("O mais estável; alguns segundos a mais para começar", "Steadiest; a few seconds slower to start"))
                CHANNEL_SORT_ROW -> arrayOf(Ui.tr("Como o provedor lista", "As your provider lists them"),
                    "1, 2, 3…", Ui.tr("De A a Z", "A to Z"))
                CATEGORY_SORT_ROW -> arrayOf(Ui.tr("Como o provedor lista", "As your provider lists them"), Ui.tr("De A a Z; o mesmo nome, pelo país", "A to Z; the same name by country"))
                GROUP_SORT_ROW -> arrayOf(Ui.tr("O seu país primeiro, depois os outros e cada tipo", "Your country first, then the others and each kind"), Ui.tr("De A a Z", "A to Z"),
                    Ui.tr("As com mais categorias primeiro", "The ones with the most categories first"), Ui.tr("Como você as moveu", "As you moved them"))
                REMIND_AUTO_ROW -> arrayOf(Ui.tr("Um aviso pergunta antes de mudar de canal", "A card asks before changing channel"),
                    Ui.tr("Muda de canal sozinho quando começa", "Changes channel by itself when it starts"))
                MATCH_ROW -> arrayOf(Ui.tr("Um lembrete quando o jogo passa ao vivo", "A reminder when the game is on live"),
                    Ui.tr("Também nas reprises e destaques", "For replays and highlights too"))
                GUIDE_FOCUS_ROW -> arrayOf(Ui.tr("Mais claro, com um contorno", "Lighter, with an outline"), Ui.tr("A ficha inteira na cor do tema", "The whole tile in the theme's color"))
                GUIDE_LOGOS_ROW -> arrayOf(Ui.tr("O nome ao lado, em duas linhas", "The name beside it, on two lines"), Ui.tr("O nome numa linha", "The name on one line"))
                GUIDE_SIZE_ROW -> arrayOf(Ui.tr("Linhas maiores, fáceis de ler de longe", "Bigger rows, easy to read from afar"),
                    Ui.tr("Linhas menores: mais canais na tela", "Smaller rows: more channels on screen"))
                GUIDE_ALIGN_ROW -> arrayOf(Ui.tr("Logos e nomes alinhados à esquerda da coluna", "Logos and names lined up at the column's left"),
                    Ui.tr("Logos e nomes no meio da coluna", "Logos and names in the middle of the column"))
                PLAYER_LOGO_ROW -> arrayOf(Ui.tr("Sempre no mesmo lugar, centrado", "Always in the same place, centered"),
                    Ui.tr("Centrado no título e na sinopse ao lado", "Centered on the title and synopsis beside it"))
                MULTI_OK_ROW -> arrayOf(Ui.tr("Voltar fecha a Multivisão", "Back closes Multiview"), Ui.tr("Voltar abre em tela cheia", "Back opens it full screen"))
                MISSED_ROW -> arrayOf(Ui.tr("Oferece na página Gravações", "Offers it on the Recordings page"),
                    Ui.tr("Grava da reprise quando há um canal livre", "Records it from catch-up when there's a stream"),
                    Ui.tr("Não oferece", "Doesn't offer it"))
                LIMIT_ROW -> arrayOf(Ui.tr("Pergunta o que fazer", "Asks what gives way"),
                    Ui.tr("Um aviso curto, e segue", "A short notice, then it goes ahead"),
                    Ui.tr("Segue sem avisar", "Goes ahead without a word"))
                RECORD_OFF_ROW -> arrayOf(Ui.tr("A TV volta a ligar e pergunta; em 8 segundos, tela preta", "The TV comes back on and asks; black after 8 seconds"),
                    Ui.tr("Preta na hora; a TV desliga quando a gravação termina", "Black at once; the TV turns off when the recording ends"),
                    Ui.tr("A gravação pode parar", "The recording may stop"))
                CATCHUP_NEXT_ROW -> arrayOf(Ui.tr("Nos últimos 10 segundos, sem cobrir a imagem", "In the last 10 seconds, without covering the picture"),
                    Ui.tr("No fim, na parte de baixo da tela", "At the end, across the bottom of the screen"),
                    Ui.tr("No fim, o canal ao vivo", "At the end, the channel live"))
                LOGO_SOURCE_ROW -> arrayOf(Ui.tr("Os logos que o seu provedor manda", "The logos your provider sends"),
                    Ui.tr("Os do guia completo (XMLTV), quando ligado", "The full guide's (XMLTV), when it's on"),
                    Ui.tr("iptv-org: nítidos, pelo nome e país do canal; baixa uns 14 MB por semana",
                        "iptv-org: sharp, found by the channel's name and country; fetches about 14 MB a week"))
                MATCH_STYLE_ROW -> arrayOf(Ui.tr("Um painel com cada canal que mostra o jogo agora, para escolher",
                    "A panel with each channel showing the match now, to pick one"),
                    Ui.tr("Um aviso com o canal do jogo, como os lembretes", "A card with the match's channel, as reminders are"))
                HOME_ROW -> arrayOf(Ui.tr("Abre no que você assistia por último", "Opens on what you watched last"),
                    Ui.tr("Abre na página Início da TV ao vivo", "Opens on Live TV's Home page"))
                else -> null
            }
        }

        /** A number setting's value `v` in words, as its row shows it. */
        internal fun numberName(id: Int, v: Int): String {
            when (id) {
                GUIDE_HOURS_ROW -> return "$v h"
                PAST_DAYS_ROW -> return if (v == 0) Ui.tr("Nenhum", "None") else v.toString() + " " + (if (v == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
                DAYS_AHEAD_ROW -> return v.toString() + " " + (if (v == 1) Ui.tr("dia", "day") else Ui.tr("dias", "days"))
                GUIDE_SHIFT_ROW -> return LiveOptions.shiftName(v)
                REMIND_LEAD_ROW -> return if (v == 0) Ui.tr("Na hora", "As it starts") else "$v min"
                RECORD_EARLY_ROW -> return if (v == 0) Ui.tr("Na hora", "On time") else v.toString() + Ui.tr(" min antes", " min early")
                RECORD_LATE_ROW -> return if (v == 0) Ui.tr("Até o fim", "Until the end") else v.toString() + Ui.tr(" min depois", " min after")
                KEEP_DAYS_ROW -> return if (v == 0) Ui.tr("Desligado", "Off") else v.toString() + " " + Ui.tr("dias", "days")
                KEEP_SHOW_ROW -> return if (v == 0) Ui.tr("Todas", "All") else v.toString()
                OPACITY_ROW -> return if (v >= 100) Ui.tr("Sólido", "Solid") else "$v%"
                TEXT_SCALE_ROW -> return if (v <= 0) Ui.tr("Como no Glassio", "Like Glassio") else if (v >= 130) Ui.tr("Maior", "Larger") else if (v >= 115) Ui.tr("Grande", "Large") else Ui.tr("Normal", "Normal")
                AGE_ROW -> return if (v <= 0) Ui.tr("Desligado", "Off") else "$v+"
                KIDS_LIMIT_ROW -> {
                    if (v <= 0) return Ui.tr("Sem limite", "No limit")
                    return if (v < 60) "$v" + Ui.min() else if (v % 60 == 0) (v / 60).toString() + Ui.hr() else (v / 60).toString() + Ui.hr() + " " + v % 60 + Ui.min()
                }
                KIDS_BEDTIME_ROW -> {
                    if (v <= 0) return Ui.tr("Desligado", "Off")
                    val at = Calendar.getInstance()
                    at.set(Calendar.HOUR_OF_DAY, v)
                    at.set(Calendar.MINUTE, 0)
                    return Ui.time(at.timeInMillis)
                }
                KIDS_AGE_ROW -> return if (v <= 0) Ui.tr("Como o perfil principal", "As the main lock") else "$v+"
                else -> return v.toString()
            }
        }

        /** Reset this section: asked first, then its settings as they first were. */
        /**
         * A new guide offset: the channels' saved guides (moved by the old one) are dropped and fetched again, and the
         * guide redrawn. Reminders and recordings already set keep their times.
         */
        /** Compact or comfortable rows: the layout again, at once. */
        internal fun channelMarkName(mark: Int): String {
            return if (mark == LiveOptions.MARK_NUMBER) Ui.tr("Número", "Number")
            else if (mark == LiveOptions.MARK_BOTH) Ui.tr("Logo e número", "Logo and number") else Ui.tr("Logo", "Logo")
        }

        internal fun logoSourceName(source: Int): String {
            return when (source) {
                LiveOptions.LOGOS_GUIDE -> Ui.tr("Guia (EPG)", "TV guide (EPG)")
                LiveOptions.LOGOS_PUBLIC -> Ui.tr("Base pública", "Public database")
                else -> Ui.tr("Provedor", "Provider")
            }
        }

        internal fun onOff(on: Boolean): String {
            return if (on) Ui.tr("Ligado", "On") else Ui.tr("Desligado", "Off")
        }

        /** The row's value: what's on ("Provider + 2 links"). */
        internal fun guideSourcesValue(c: Context): String {
            val provider = LiveGuideSources.provider(c)
            var on = 0
            for (l in LiveGuideSources.links(c)) if (l.on) on++
            val links = if (on == 0) "" else on.toString() + " " + (if (on == 1) Ui.tr("link", "link") else Ui.tr("links", "links"))
            if (provider && on > 0) return Ui.tr("Provedor", "Provider") + " + " + links
            if (provider) return Ui.tr("Provedor", "Provider")
            return if (on > 0) links else Ui.tr("Nenhuma", "None")
        }
    }
}
