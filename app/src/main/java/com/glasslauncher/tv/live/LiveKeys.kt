package com.glasslauncher.tv.live

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent

/**
 * What the remote's buttons do while watching (Live TV's settings, Remote buttons, TiviMate's way): each button and
 * its long press is a slot, each slot one action. The defaults are TiviMate's, with ← for the channel list.
 */
internal object LiveKeys {
    const val NONE = 0
    const val CONTROLS = 1
    const val INFO = 2
    const val CHANNEL_LIST = 3
    const val GROUPS = 4
    const val GUIDE = 5
    const val LAST = 6
    const val NEXT_INFO = 7
    const val PREV_INFO = 8
    const val CH_UP = 9
    const val CH_DOWN = 10
    const val MENU = 11
    const val HISTORY = 12
    const val SEARCH = 13
    const val RECORD = 14
    const val START_OVER = 15
    const val FAVORITE = 16
    const val SETTINGS = 17
    const val REWIND = 18
    const val EXIT = 19
    const val MULTIVIEW = 20
    const val SLEEP = 21

    /** The order ← → step through them in the settings. */
    @JvmField
    val ACTIONS = intArrayOf(CONTROLS, INFO, CHANNEL_LIST, GROUPS, GUIDE, LAST, NEXT_INFO, PREV_INFO, CH_UP, CH_DOWN,
        MENU, HISTORY, SEARCH, RECORD, START_OVER, FAVORITE, SETTINGS, REWIND, MULTIVIEW, SLEEP, EXIT, NONE)

    @JvmField
    val SLOTS = arrayOf("ok", "long_ok", "left", "long_left", "right", "long_right", "up", "long_up", "down",
        "long_down", "menu", "long_menu", "red", "green", "yellow", "blue")

    private fun byDefault(slot: String): Int {
        return when (slot) {
            "ok" -> CONTROLS
            "long_ok" -> MENU
            "left", "long_left" -> CHANNEL_LIST
            "right", "long_right" -> LAST
            "up" -> NEXT_INFO
            "long_up" -> HISTORY
            "down" -> PREV_INFO
            "long_down" -> SEARCH
            "menu" -> MENU
            "long_menu" -> GUIDE
            "red" -> GUIDE
            "green" -> GROUPS
            "yellow" -> CONTROLS
            "blue" -> SETTINGS
            else -> NONE
        }
    }

    private fun sp(c: Context): SharedPreferences = c.getSharedPreferences("live-keys", Context.MODE_PRIVATE)

    @JvmStatic
    fun action(c: Context, slot: String): Int = sp(c).getInt(slot, byDefault(slot))

    @JvmStatic
    fun set(c: Context, slot: String?, action: Int) {
        sp(c).edit().putInt(slot, action).apply()
    }

    /** The slot of key `code` (held: its long press), or null for a key that isn't mapped. */
    @JvmStatic
    fun slotOf(code: Int, held: Boolean): String? {
        val s: String = when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "ok"
            KeyEvent.KEYCODE_DPAD_LEFT -> "left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
            KeyEvent.KEYCODE_DPAD_UP -> "up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "down"
            KeyEvent.KEYCODE_MENU -> "menu"
            KeyEvent.KEYCODE_PROG_RED -> return if (held) null else "red"
            KeyEvent.KEYCODE_PROG_GREEN -> return if (held) null else "green"
            KeyEvent.KEYCODE_PROG_YELLOW -> return if (held) null else "yellow"
            KeyEvent.KEYCODE_PROG_BLUE -> return if (held) null else "blue"
            else -> return null
        }
        return if (held) "long_$s" else s
    }

    @JvmStatic
    fun slotName(slot: String): String {
        val held = slot.startsWith("long_")
        val key: String = when (if (held) slot.substring(5) else slot) {
            "ok" -> "OK"
            "left" -> "◀"
            "right" -> "▶"
            "up" -> "▲"
            "down" -> "▼"
            "menu" -> Ui.tr("Menu", "Menu")
            "red" -> Ui.tr("Vermelho", "Red")
            "green" -> Ui.tr("Verde", "Green")
            "yellow" -> Ui.tr("Amarelo", "Yellow")
            else -> Ui.tr("Azul", "Blue")
        }
        return if (held) key + "  " + Ui.tr("(segurar)", "(hold)") else key
    }

    @JvmStatic
    fun actionName(a: Int): String {
        return when (a) {
            CONTROLS -> Ui.tr("Info e botões", "Info and buttons")
            INFO -> Ui.tr("Info do programa", "Show info")
            CHANNEL_LIST -> Ui.tr("Lista de canais", "Channels list")
            GROUPS -> Ui.tr("Categorias", "Categories")
            GUIDE -> Ui.tr("Guia de TV", "TV guide")
            LAST -> Ui.tr("Último canal", "Last channel")
            NEXT_INFO -> Ui.tr("Info do próximo canal", "Next channel's info")
            PREV_INFO -> Ui.tr("Info do canal anterior", "Previous channel's info")
            CH_UP -> Ui.tr("Próximo canal", "Next channel")
            CH_DOWN -> Ui.tr("Canal anterior", "Previous channel")
            MENU -> Ui.tr("Menu", "Menu")
            HISTORY -> Ui.tr("Histórico", "History")
            SEARCH -> Ui.tr("Buscar", "Search")
            RECORD -> Ui.tr("Gravar", "Record")
            START_OVER -> Ui.tr("Começar do início", "Start over")
            FAVORITE -> Ui.tr("Favorito", "Favorite")
            SETTINGS -> Ui.tr("Ajustes", "Settings")
            REWIND -> Ui.tr("Voltar 10 s", "Back 10 s")
            MULTIVIEW -> Ui.tr("Multivisão", "Multiview")
            SLEEP -> Ui.tr("Timer para dormir", "Sleep timer")
            EXIT -> Ui.tr("Sair da TV ao vivo", "Exit Live TV")
            else -> Ui.tr("Nada", "Nothing")
        }
    }
}
