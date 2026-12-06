package com.glasslauncher.tv.data

/**
 * Glassio's start, in the log: each step once, with how long after the process began ("Start: picture shown at 8400
 * ms"). To see what the first screen waits for.
 */
object StartLog {
    private val seen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun mark(what: String) {
        if (!seen.add(what)) return
        val since = android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()
        Glog.i("Start: $what at $since ms")
    }
}
