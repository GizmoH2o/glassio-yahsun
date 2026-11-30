package com.glasslauncher.tv

/**
 * The Home-button service in the TV's list of switched-on accessibility services ("app/Class:app/Class").
 *
 * When Glassio's process is stopped (an update, a restart), Android can keep the service as "crashed": still in the
 * list and taking every remote press first, but never handing them over. Each press then waits Android's 500 ms for
 * the service and comes through held down, so it repeats: one tap moved the selection 4 cards. Switching the service
 * off and on again clears that. Pure.
 */
object HomeServiceSetting {
    /** How long after Glassio starts its service may still be connecting. */
    const val GRACE_MS = 4_000L

    private fun parts(cur: String) = cur.split(':').filter { it.isNotBlank() }

    private fun isMine(entry: String, pkg: String, cls: String): Boolean {
        val c = entry.trim()
        val p = c.substringBefore('/'); val n = c.substringAfter('/', "")
        return p == pkg && (n == cls || (n.startsWith(".") && pkg + n == cls))
    }

    fun isListed(cur: String, pkg: String, cls: String): Boolean = parts(cur).any { isMine(it, pkg, cls) }

    fun without(cur: String, pkg: String, cls: String): String = parts(cur).filterNot { isMine(it, pkg, cls) }.joinToString(":")

    fun with(cur: String, pkg: String, cls: String): String =
        if (isListed(cur, pkg, cls)) cur else (parts(cur) + "$pkg/$cls").joinToString(":")

    /** Switch it off and on: it's switched on, hasn't connected [GRACE_MS] after the start, and this wasn't tried yet. */
    fun needsRebind(listed: Boolean, connected: Boolean, msSinceStart: Long, tried: Boolean): Boolean =
        listed && !connected && msSinceStart >= GRACE_MS && !tried
}
