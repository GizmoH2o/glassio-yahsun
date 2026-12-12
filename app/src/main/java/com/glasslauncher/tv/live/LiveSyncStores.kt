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
