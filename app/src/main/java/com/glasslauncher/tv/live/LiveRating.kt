package com.glasslauncher.tv.live

/**
 * The age lock's decision (Live TV › Settings › Family › Lock shows rated, and Kids profiles' own): a show's rating is the
 * guide's, else TMDB's (asked in the background, LiveTmdb.rating); a show nobody rated plays unless the parents chose
 * "Shows with no rating: Need the PIN". Pure.
 */
internal object LiveRating {
    /** A rating still being asked of TMDB. */
    const val ASKING = -2
    /** None known (the guide has none, TMDB none or no TMDB token). */
    const val NONE = -1
    /** How long an unknown show's start waits for TMDB's answer. */
    const val WAIT_MS = 3_000L

    /** Whether a show rated `rated` asks for the PIN under the lock at `age` (0: off). */
    @JvmStatic
    fun locked(age: Int, rated: Int, unratedNeedsPin: Boolean): Boolean {
        if (age <= 0) return false
        if (rated < 0) return unratedNeedsPin
        return rated >= age
    }

    /** Whether a show's start waits for its rating: the lock on and TMDB being asked. */
    @JvmStatic
    fun waitFor(age: Int, rated: Int): Boolean = age > 0 && rated == ASKING

    /** The countries whose ratings are taken, in turn: yours (the setting, else the TV's), then the English-speaking ones. */
    @JvmStatic
    fun regions(setting: String, tvCountry: String?): Array<String> {
        val out = LinkedHashSet<String>()
        val mine = gb(if (setting.jtrim().isEmpty()) tvCountry else setting)
        if (!mine.isEmpty()) out.add(mine)
        for (r in arrayOf("GB", "US", "IE", "CA", "AU")) out.add(r)
        return out.toTypedArray()
    }

    private fun gb(code: String?): String {
        val c = if (code == null) "" else code.jtrim().uppercase()
        return if (c == "UK") "GB" else c
    }

    /** The rating as the info bar says it ("12+"); "No rating" only with the lock on; "" while asking. */
    @JvmStatic
    fun label(rated: Int, lockOn: Boolean): String {
        if (rated == ASKING) return ""
        if (rated == NONE) return if (lockOn) Ui.tr("Sem classificação", "No rating") else ""
        if (rated == 0) return Ui.tr("Livre", "All ages")
        return "$rated+"
    }
}
