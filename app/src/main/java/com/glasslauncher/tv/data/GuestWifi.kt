package com.glasslauncher.tv.data

import android.content.Context

/**
 * A QR code that puts a guest's phone on the Wi-Fi (the text is upstream Glassio's: WIFI:T:WPA;S:name;P:password;;).
 * No app can read the TV's own Wi-Fi password, so it's typed once. It stays on this TV: its own file, left out of
 * backups (Backup.names) and never synced, in a report or in the log.
 */
object GuestWifi {
    const val FILE = "tv_guest_wifi"
    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun name(ctx: Context): String = sp(ctx).getString("name", "").orEmpty()
    fun hasPassword(ctx: Context): Boolean = !sp(ctx).getString("pass", "").isNullOrEmpty()
    fun open(ctx: Context): Boolean = sp(ctx).getBoolean("open", false)
    fun setName(ctx: Context, v: String) = sp(ctx).edit().putString("name", v).apply()
    fun setPassword(ctx: Context, v: String) = sp(ctx).edit().putString("pass", v).apply()
    fun setOpen(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("open", v).apply()

    /** The code's text, null until the network's name (and its password, unless it has none) is set. */
    fun code(ctx: Context): String? = text(name(ctx), sp(ctx).getString("pass", "").orEmpty(), open(ctx))

    /** (WPA, WPA2 and WPA3 are all "WPA" there.) Pure. */
    fun text(name: String, pass: String, open: Boolean): String? = when {
        name.isBlank() -> null
        open -> "WIFI:T:nopass;S:${esc(name)};;"
        pass.isEmpty() -> null
        else -> "WIFI:T:WPA;S:${esc(name)};P:${esc(pass)};;"
    }

    /** The format's own marks inside a name or a password get a backslash. */
    private fun esc(s: String) = buildString { for (c in s) { if (c in "\\;,:\"") append('\\'); append(c) } }
}
