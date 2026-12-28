package com.glasslauncher.tv.live

import android.view.View

/**
 * What TalkBack hears in Live TV, which is drawn by hand: every line goes through [say], which tells the screen reader
 * (and keeps it as the view's description, so it's read again when TalkBack lands on it). Channels are said as they show,
 * their country after them ("622, Sky Sports News, UK"); a show with its time, channel and state. The test broadcast's
 * speech mode logs each line (tag GlassioLive, "speech: …"), for checking without turning TalkBack on.
 */
internal object LiveSpeech {
    /** The test hook's: each line said is logged too. */
    @JvmField @Volatile var log: Boolean = false

    /** The parts that aren't empty, with commas. Pure. */
    @JvmStatic
    fun join(vararg parts: String?): String {
        val b = StringBuilder()
        for (p in parts) {
            if (p == null || p.jtrim().isEmpty()) continue
            if (b.length > 0) b.append(", ")
            b.append(p.jtrim())
        }
        return b.toString()
    }

    /** "622, Sky Sports News, UK". Pure. */
    @JvmStatic
    fun channel(num: Int, name: String?, country: String?): String {
        val cc = if (LiveCountry.ARABIC == country) "Arabic" else if (LiveCountry.CARIBBEAN == country) "Caribbean" else country
        return join(if (num > 0) num.toString() else "", name, cc)
    }

    /** "8:00 PM, Gogglebox, 622, Channel 4, UK, on now, reminder set". Pure. */
    @JvmStatic
    fun show(`when`: String?, title: String?, channel: String?, vararg states: String?): String {
        val all = arrayOfNulls<String>(3 + states.size)
        all[0] = `when`
        all[1] = title
        all[2] = channel
        System.arraycopy(states, 0, all, 3, states.size)
        return join(*all)
    }

    /** Says `text` from `v` (nothing for none). */
    @JvmStatic
    fun say(v: View?, text: CharSequence?) {
        if (v == null || text == null || text.length == 0) return
        val t = text.toString()
        if (log) AppLog.w("speech: $t")
        v.contentDescription = t
        v.announceForAccessibility(t)
    }
}
