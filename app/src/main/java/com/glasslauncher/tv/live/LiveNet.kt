package com.glasslauncher.tv.live

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** A stream stopped: whose fault? The home's own network, its internet, or (both answering) the provider. */
internal object LiveNet {
    const val FINE = 0
    /** The router answers, the internet behind it doesn't. */
    const val INTERNET = 1
    /** The TV isn't reaching the router. */
    const val NETWORK = 2
    /** What was seen this long ago still holds. */
    private const val FRESH_MS = 6_000L

    @Volatile private var seen = FINE
    @Volatile private var seenAt = 0L
    /** TestHook: as if the internet were gone until then (uptime ms). */
    @JvmField @Volatile var testUntil = 0L

    /** Pure. */
    @JvmStatic
    fun verdict(linked: Boolean, siteAnswers: Boolean, routerAnswers: Boolean): Int =
        if (siteAnswers) FINE else if (linked && routerAnswers) INTERNET else NETWORK

    /** Asks now (background thread; some 20 ms when all is well, up to 4 s when not). */
    @JvmStatic
    fun look(c: Context): Int {
        val now = if (SystemClock.uptimeMillis() < testUntil) INTERNET else ask(c)
        seen = now
        seenAt = SystemClock.uptimeMillis()
        return now
    }

    /** Whether it was asked just now. */
    @JvmStatic
    fun known(): Boolean = seenAt > 0 && SystemClock.uptimeMillis() - seenAt < FRESH_MS

    /** Whether the home's own connection was down just now, as last asked. */
    @JvmStatic
    fun down(): Boolean = known() && seen != FINE

    private fun ask(c: Context): Int {
        val cm = c.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return FINE
        val net = cm.activeNetwork ?: return NETWORK
        val linked = cm.getNetworkCapabilities(net)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        // One of two, by address and by name: a home may block either.
        if (answers("1.1.1.1", 443, 1500) || answers("connectivitycheck.gstatic.com", 443, 1500)) return FINE
        val router = cm.getLinkProperties(net)?.routes?.firstOrNull { it.isDefaultRoute && it.gateway?.isAnyLocalAddress == false }?.gateway
        return verdict(linked, false, router != null && reaches(router))
    }

    private fun answers(host: String, port: Int, ms: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), ms) }
        true
    } catch (e: IOException) {
        false
    }

    /** Turning a call down is an answer too. */
    private fun reaches(a: InetAddress): Boolean {
        try {
            if (a.isReachable(700)) return true
        } catch (ignored: IOException) {
        }
        return try {
            Socket().use { it.connect(InetSocketAddress(a, 53), 700) }
            true
        } catch (e: ConnectException) {
            e.message?.contains("refused", true) == true
        } catch (e: IOException) {
            false
        }
    }
}
