package com.glasslauncher.tv

/**
 * Pages asked for from outside the home screen (the phone remote, Live TV, a terminal). Two copies of the home screen
 * can be open: Home's own, and one an ordinary launch of Glassio started in its own task. Both watch for a search
 * asked for, so the one the launch went to says it is for it, and the other leaves it.
 */
internal object AskFor {
    /** On the phone remote's launches of the home screen (Ask for a show, a Keep watching title). */
    const val EXTRA_PHONE = "from_phone"

    /** On a launch handed over to the TV's own home screen (it asked for something: it holds, as the others do). */
    const val EXTRA_HANDED = "handed_to_home"

    /** The extras that ask for a page or a window: they hold for a moment against a late Home. */
    val REQUESTS = listOf("open_settings", "open_menu", "open_library", "open_live", "open_following", "open_today",
        "open_folder", "mini_live", "open_search", EXTRA_PHONE, EXTRA_HANDED)

    /**
     * Which home screen a request is for: the one [asked] (its launch went to it), else the one last in [front] (under
     * the screensaver, say: More info on a poster), so a copy out of sight never takes it. 0: none known.
     */
    fun owner(asked: Int, front: Int): Int = if (asked != 0) asked else front

    /**
     * A launch of the home screen without the Home category (Live TV, the TV's apps list, a terminal) would start a
     * second copy of it in a task of its own: it goes to the TV's own home screen instead, with what it asked for.
     */
    fun toHomeCopy(homeLaunch: Boolean): Boolean = !homeLaunch

    /** A request meant for the home screen [owner] (0: none named) is taken by the home screen [me]. */
    fun takes(owner: Int, me: Int): Boolean = owner == 0 || owner == me
}
