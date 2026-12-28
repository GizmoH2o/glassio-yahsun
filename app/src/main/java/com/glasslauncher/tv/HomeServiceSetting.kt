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
    /** How long the service may take to connect: after Glassio starts, and after it was put back or switched off and on. */
    const val GRACE_MS = 4_000L

    /**
     * When it's looked at after Glassio starts. More than once: after an update Android can take the service off the
     * list seconds after Glassio put it back, and Home then went to Google TV till Glassio was opened again.
     */
    val LOOKS = longArrayOf(4_000, 8_000, 14_000, 22_000, 35_000, 60_000)

    /** The most times it's switched off and on in one start: a TV that never connects it is left alone. */
    const val MAX_REBINDS = 3

    enum class Repair { NONE, PUT_BACK, REBIND }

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

    /** How long after Glassio was stopped or updated its start is a suspect one, and when such a start is seen to. */
    const val SUSPECT_MS = 60_000L
    const val SETTLED_MS = 8_000L

    /**
     * What it needs now: put back on the list, or (on it, but not connected in [GRACE_MS]) switched off and on.
     * `suspect`: Glassio was stopped or updated just before this start. Android can then keep its old connection beside
     * the new one and hand over no button at all, with the service on and connected as far as Glassio can see: so it's
     * switched off and on once, when both have had time to connect.
     */
    fun repair(listed: Boolean, connected: Boolean, suspect: Boolean, msSinceChange: Long, rebinds: Int): Repair = when {
        !listed -> Repair.PUT_BACK
        connected && suspect && rebinds == 0 && msSinceChange >= SETTLED_MS -> Repair.REBIND
        !connected && msSinceChange >= GRACE_MS && rebinds < MAX_REBINDS -> Repair.REBIND
        else -> Repair.NONE
    }
}
