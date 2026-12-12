package com.glasslauncher.tv.live

/** Which sport a guide event is, from the words in its title. Pure, for the Sport page's column and rows. */
object LiveSport {
    const val OTHER = "Other"

    /** Checked in this order (American football before football); the words are whole words of the folded title. */
    @JvmField
    val SPORTS: Array<Array<String>> = arrayOf(
        arrayOf("American football", "nfl", "college football", "ncaaf", "ncaa football", "high school football", "sec football",
            "big ten football", "big 12 football", "acc football", "pac 12 football"),
        arrayOf("Football", "premier league", "champions league", "la liga", "serie a", "bundesliga", "ligue 1", "football",
            "soccer", "fa cup", "europa league", "mls"),
        arrayOf("Basketball", "nba", "basketball", "wnba", "euroleague"),
        arrayOf("Baseball", "mlb", "baseball"),
        arrayOf("Hockey", "nhl", "hockey"),
        arrayOf("Formula 1", "formula 1", "grand prix", "f1"),
        arrayOf("MotoGP", "motogp"),
        arrayOf("Tennis", "tennis", "atp", "wta", "wimbledon"),
        arrayOf("Cricket", "cricket", "ipl"),
        arrayOf("Rugby", "rugby"),
        arrayOf("Golf", "golf", "pga"),
        arrayOf("Boxing", "boxing"),
        arrayOf("UFC", "ufc", "mma"),
    )

    /** "Football", "Basketball"…, or "Other". */
    @JvmStatic
    fun of(title: String?): String {
        val f = " " + Xtream.fold(title) + " "
        if (f.jtrim().isEmpty()) return OTHER
        for (s in SPORTS)
            for (i in 1 until s.size)
                if (f.contains(" " + s[i] + " ")) return s[0]
        return OTHER
    }

    /** The sports present, once each, in the page's order (Other last). */
    @JvmStatic
    fun order(present: Collection<String>): MutableList<String> {
        val out = ArrayList<String>()
        for (s in SPORTS) if (present.contains(s[0])) out.add(s[0])
        if (present.contains(OTHER)) out.add(OTHER)
        return out
    }
}
