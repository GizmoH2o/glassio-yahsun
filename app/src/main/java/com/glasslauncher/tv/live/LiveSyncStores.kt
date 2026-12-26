package com.glasslauncher.tv.live

import android.content.Context
import android.content.Intent
import org.json.JSONException
import org.json.JSONObject

/**
 * Live TV's side of Sync with other TVs (LanSync): its reminders as the sync sees them ("remind:" + their key → their
 * JSON; recordings stay on the TV that made them), a reminder put in or taken out with its alarm, and Live TV told to read
 * what changed again.
 */
object LiveSyncStores {
    /** Sent (to Glassio only) when the sync wrote something: Live TV reads its lists again. */
    const val SYNCED = "com.glasslauncher.tv.live.action.SYNCED"

    @JvmStatic
    fun activeProfile(c: Context): String? = LiveProfiles.active(c).id

    /** Which playlist is in use, the same on every TV with that account, without saying which; null with none (signing in). */
    fun playlistTag(c: Context): String? {
        if (LivePlaylists.active(c) == null || !Xtream.signedIn(c)) return null
        return tag(Xtream.server(c), Xtream.user(c))
    }

    /** By the provider's host and the user (http or https, whatever the port), or a list's whole link. Pure. */
    fun tag(server: String, user: String): String {
        val p = LivePlaylists.Playlist()
        p.server = server
        val what = if (user == "M3U") server.trim() else p.host().lowercase(java.util.Locale.ROOT) + "|" + user
        return java.security.MessageDigest.getInstance("SHA-256").digest(what.toByteArray()).take(6)
            .joinToString("") { String.format(java.util.Locale.ROOT, "%02x", it.toInt() and 0xff) }
    }

    /** [work] with Live TV's files still: no playlist switched halfway through reading them. */
    fun <T> whole(c: Context, work: () -> T): T {
        var out: Result<T>? = null
        LiveLock.run(c) { out = runCatching(work) }
        return (out ?: runCatching(work)).getOrThrow()
    }

    @JvmStatic
    fun reminders(c: Context): MutableMap<String, String> {
        val out = HashMap<String, String>()
        for (item in LiveSchedule.all(c)) {
            if (item.ch == null || !LiveSchedule.reminder(item)) continue
            try {
                out["remind:" + item.key()] = item.json().toString()
            } catch (ignored: JSONException) {
            }
        }
        return out
    }

    @JvmStatic
    fun putReminder(c: Context, json: String?) {
        try {
            val item = LiveSchedule.Item.of(JSONObject(json))
            if (item == null || item.ch == null || !LiveSchedule.reminder(item)) return
            if (item.end <= System.currentTimeMillis() || LiveSchedule.find(c, item.key()) != null) return
            LiveSchedule.add(c, item)
        } catch (e: JSONException) {
            AppLog.w("live: a synced reminder was unreadable")
        }
    }

    @JvmStatic
    fun cancelReminder(c: Context, key: String?) {
        if (LiveSchedule.find(c, key) != null) LiveSchedule.cancel(c, key)
    }

    @JvmStatic
    fun refreshLive(c: Context) {
        c.sendBroadcast(Intent(SYNCED).setPackage(c.packageName))
    }
}
