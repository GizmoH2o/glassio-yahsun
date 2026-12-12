package com.glasslauncher.tv.live

import java.util.regex.Pattern

// Java's own String behaviour, for code brought over from Java: Kotlin's trim() and split() differ at the edges.

/** Java's String.trim(): takes off every char up to and including the space (control chars too), and nothing else. */
internal fun String.jtrim(): String = trim { it <= ' ' }

/** Java's String.split(regex): trailing empty strings dropped. */
internal fun String.jsplit(regex: String): Array<String> = Pattern.compile(regex).split(this)
