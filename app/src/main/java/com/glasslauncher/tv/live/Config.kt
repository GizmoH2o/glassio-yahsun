package com.glasslauncher.tv.live

/** Live TV's fixed values (Zero's came from config.properties; Glassio has none of its own for these). */
internal object Config {
    /** Which country's age ratings TMDB is asked for first (then the US's and the UK's). */
    const val TMDB_REGION = "US"
}
