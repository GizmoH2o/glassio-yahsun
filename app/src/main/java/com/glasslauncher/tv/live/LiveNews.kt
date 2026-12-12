package com.glasslauncher.tv.live

/** The News page's channels: which channels are news, and one card per channel however many copies a playlist has. */
object LiveNews {
    /** Words in a channel's name (whole words) that make it a news channel. */
    private val NAMES = arrayOf("news", "cnn", "msnbc", "cnbc", "bloomberg", "euronews", "al jazeera", "aljazeera", "c span",
        "cspan", "newsmax", "france 24", "dw", "sky news", "gb news", "fox business", "abc news", "cbs news", "nbc news", "trt world",
        "cgtn", "nhk world", "wion", "rt news", "newsnation", "bbc world")
    /** Its group's words. */
    private val GROUPS = arrayOf("news", "noticias", "nachrichten", "infos", "notizie")
    /** A news channel's name that isn't one. */
    private val NOT = arrayOf("sports news", "sport news", "racing news", "golf news", "nfl news", "nba news")

    private val NOT_LETTERS = Regex("[^a-z0-9]+")
    private val SPACES = Regex(" +")

    @JvmStatic
    fun fold(s: String?): String =
        " " + (if (s == null) "" else s.lowercase().replace(NOT_LETTERS, " ").jtrim()) + " "

    @JvmStatic
    fun isNews(name: String?, group: String?): Boolean {
        val n = fold(name)
        // Radio stations in the playlist ("Radio: FOX News Channel"): no picture, nothing to watch.
        if (n.contains(" radio ") || fold(group).contains(" radio ")) return false
        for (w in NOT) if (n.contains(" $w ")) return false
        for (w in NAMES) if (n.contains(" $w ")) return true
        val g = fold(group)
        if (g.contains(" sport")) return false
        for (w in GROUPS) if (g.contains(" $w ")) return true
        return false
    }

    /** Quality and country marks that copies of a channel differ by. */
    private val MARKS = arrayOf("uk", "us", "usa", "ca", "au", "ie", "my", "in", "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc",
        "h265", "backup", "raw", "vip", "live", "50fps", "60fps")

    /** The same for "UK: Sky News HD" and "Sky News FHD": one card each. */
    @JvmStatic
    fun key(name: String?): String {
        var n = fold(name)
        for (i in 0 until 3) for (m in MARKS) n = n.replace(" $m ", " ")
        return n.jtrim().replace(SPACES, " ")
    }
}
