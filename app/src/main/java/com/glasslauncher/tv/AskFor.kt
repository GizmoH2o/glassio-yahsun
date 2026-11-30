package com.glasslauncher.tv

/**
 * Pages asked for from outside the home screen (the phone remote, Live TV, a terminal). Two copies of the home screen
 * can be open: Home's own, and one an ordinary launch of Glassio started in its own task. Both watch for a search
 * asked for, so the one the launch went to says it is for it, and the other leaves it.
 */
internal object AskFor {
    /** On the phone remote's launches of the home screen (Ask for a show, a Keep watching title). */
    const val EXTRA_PHONE = "from_phone"

    /** The extras that ask for a page or a window: they hold for a moment against a late Home. */
    val REQUESTS = listOf("open_settings", "open_menu", "open_library", "open_live", "open_following", "open_today",
        "open_folder", "mini_live", "open_search", EXTRA_PHONE)

    /** A request meant for the home screen [owner] (0: none named) is taken by the home screen [me]. */
    fun takes(owner: Int, me: Int): Boolean = owner == 0 || owner == me
}
