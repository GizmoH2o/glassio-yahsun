package com.glasslauncher.tv.live

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

/**
 * Family Mode for Kids profiles (Live TV › Settings › Parental): so much Live TV a day, a bedtime, and 30 minutes more
 * with the parents' PIN. Time counts only while something plays (live, catch-up, a recording), each Kids profile its own,
 * from nothing at midnight. The rules are pure; the profile's count is kept in Live TV's settings.
 */
internal object LiveFamily {
    /** Minutes of Live TV a day (0: no limit). */
    @JvmField val LIMITS = intArrayOf(0, 30, 60, 90, 120, 180)
    /** The hour watching stops (0: no bedtime); it may start again at WAKE. */
    @JvmField val BEDTIMES = intArrayOf(0, 19, 20, 21, 22)
    const val WAKE = 7
    /** A Kids profile's own age rating: shows rated this or older ask for the PIN (0: as the main one's). */
    @JvmField val KIDS_AGES = intArrayOf(0, 7, 10, 12, 14)

    const val WARN_MS = 5 * 60_000L
    const val MORE_MS = 30 * 60_000L
    /** The most one tick may count: longer since the last, the TV slept or nothing played. */
    const val TICK_MAX_MS = 20_000L

    const val NONE = 0
    const val LIMIT = 1
    const val BEDTIME = 2

    // MARK: - The rules (pure)

    /** The day `now` falls on, as yyyymmdd. */
    @JvmStatic
    fun day(now: Long, tz: TimeZone): Int {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        return c.get(Calendar.YEAR) * 10_000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }

    /** Time watched today: what was kept, if it was kept today. */
    @JvmStatic
    fun used(keptDay: Int, keptMs: Long, today: Int): Long = if (keptDay == today) max(0L, keptMs) else 0

    /** What a tick at `now` counts, the last at `last` (0: none yet). */
    @JvmStatic
    fun tick(last: Long, now: Long): Long {
        if (last <= 0 || now <= last) return 0
        return min(TICK_MAX_MS, now - last)
    }

    private fun hour(now: Long, tz: TimeZone): Int {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        return c.get(Calendar.HOUR_OF_DAY)
    }

    @JvmStatic
    fun inBedtime(now: Long, tz: TimeZone, bed: Int): Boolean {
        if (bed <= 0) return false
        val h = hour(now, tz)
        return h >= bed || h < WAKE
    }

    /** Why watching stops now (NONE, LIMIT or BEDTIME): `limit` minutes a day, `bed` an hour, `grace` extra time's end. */
    @JvmStatic
    fun stop(now: Long, tz: TimeZone, limit: Int, usedMs: Long, bed: Int, grace: Long): Int {
        if (now < grace) return NONE
        if (limit > 0 && usedMs >= limit * 60_000L) return LIMIT
        if (inBedtime(now, tz, bed)) return BEDTIME
        return NONE
    }

    /** How long until watching stops (Long.MAX_VALUE: it won't), counting watching from now on. */
    @JvmStatic
    fun left(now: Long, tz: TimeZone, limit: Int, usedMs: Long, bed: Int, grace: Long): Long {
        if (now < grace) {
            val more = grace - now
            if (stop(grace, tz, limit, usedMs + more, bed, 0) != NONE) return more
            // nothing stops when the extra time ends: as if it weren't there
        }
        var left = Long.MAX_VALUE
        if (limit > 0) left = max(0L, limit * 60_000L - usedMs)
        if (bed > 0) left = min(left, if (inBedtime(now, tz, bed)) 0 else untilHour(now, tz, bed))
        return left
    }

    private fun untilHour(now: Long, tz: TimeZone, hour: Int): Long {
        val c = Calendar.getInstance(tz)
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, hour)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis - now
    }

    /** Whether the 5-minute warning shows now (once: `warned` once it has). */
    @JvmStatic
    fun warnNow(left: Long, warned: Boolean): Boolean = !warned && left > 0 && left <= WARN_MS

    // MARK: - Kept, per profile

    private fun sp(c: Context): SharedPreferences = c.getSharedPreferences("live-family", Context.MODE_PRIVATE)

    @JvmStatic
    fun limit(c: Context): Int = sp(c).getInt("limit", 0)

    @JvmStatic
    fun setLimit(c: Context, minutes: Int) {
        sp(c).edit().putInt("limit", minutes).apply()
    }

    @JvmStatic
    fun bedtime(c: Context): Int = sp(c).getInt("bedtime", 0)

    @JvmStatic
    fun setBedtime(c: Context, hour: Int) {
        sp(c).edit().putInt("bedtime", hour).apply()
    }

    @JvmStatic
    fun kidsAge(c: Context): Int = sp(c).getInt("kidsAge", 0)

    @JvmStatic
    fun setKidsAge(c: Context, age: Int) {
        sp(c).edit().putInt("kidsAge", age).apply()
    }

    /** Whether any rule is set (Kids profiles only), so the clock needs to run. */
    @JvmStatic
    fun on(c: Context): Boolean = limit(c) > 0 || bedtime(c) > 0

    /** The profile's time watched today. */
    @JvmStatic
    fun usedToday(c: Context, profile: String?, now: Long): Long {
        val p = sp(c)
        return used(p.getInt("day.$profile", 0), p.getLong("used.$profile", 0), day(now, TimeZone.getDefault()))
    }

    /** Adds `ms` to the profile's time watched today. */
    @JvmStatic
    fun add(c: Context, profile: String?, now: Long, ms: Long) {
        if (ms <= 0) return
        val used = usedToday(c, profile, now) + ms
        sp(c).edit().putInt("day.$profile", day(now, TimeZone.getDefault())).putLong("used.$profile", used).apply()
    }

    /** The profile's time watched today becomes `ms` (the test hook). */
    @JvmStatic
    fun setUsed(c: Context, profile: String?, now: Long, ms: Long) {
        sp(c).edit().putInt("day.$profile", day(now, TimeZone.getDefault())).putLong("used.$profile", ms).apply()
    }

    @JvmStatic
    fun grace(c: Context, profile: String?): Long = sp(c).getLong("grace.$profile", 0)

    /** Extra time over (the test hook). */
    @JvmStatic
    fun endGrace(c: Context, profile: String?) {
        sp(c).edit().remove("grace.$profile").apply()
    }

    /** 30 minutes more from `now` (the parents' PIN given). */
    @JvmStatic
    fun more(c: Context, profile: String?, now: Long) {
        sp(c).edit().putLong("grace.$profile", now + MORE_MS).apply()
    }

    @JvmStatic
    fun stopNow(c: Context, profile: String?, now: Long): Int =
        stop(now, TimeZone.getDefault(), limit(c), usedToday(c, profile, now), bedtime(c), grace(c, profile))

    /** What stops watching next (LIMIT or BEDTIME; NONE when nothing will). */
    @JvmStatic
    fun nextStop(c: Context, profile: String?, now: Long): Int {
        val left = leftNow(c, profile, now)
        if (left == Long.MAX_VALUE) return NONE
        return stop(now + left, TimeZone.getDefault(), limit(c), usedToday(c, profile, now) + left, bedtime(c), 0)
    }

    @JvmStatic
    fun leftNow(c: Context, profile: String?, now: Long): Long =
        left(now, TimeZone.getDefault(), limit(c), usedToday(c, profile, now), bedtime(c), grace(c, profile))

    // MARK: - Channels for Kids profiles, set from the channel menu

    /** In a file, not the settings: the home screen's process reads them too (its cards for a Kids profile). */
    private const val FILE = "live-kids-channels.json"

    @JvmStatic
    fun allowed(c: Context): MutableSet<Int> = ids(rules(c).optString("allow", ""))

    @JvmStatic
    fun hidden(c: Context): MutableSet<Int> = ids(rules(c).optString("hide", ""))

    /** The age the PIN is asked from (a Kids profile's own when set); 0 with no lock or no PIN. */
    @JvmStatic
    fun lockAge(c: Context): Int {
        if (!LiveOptions.hasPin(c)) return 0
        val kids = kidsAge(c)
        return if (kids > 0 && LiveProfiles.kids(c)) kids else LiveOptions.ageLock(c)
    }

    /** Changes with the channels allowed and hidden. */
    @JvmStatic
    fun channelsStamp(c: Context): Long {
        val f = File(c.filesDir, FILE)
        return if (f.exists()) f.lastModified() * 31 + f.length() else 0L
    }

    private fun rules(c: Context): JSONObject {
        val f = File(c.filesDir, FILE)
        if (!f.exists()) return JSONObject()
        return try {
            FileInputStream(f).use { input -> JSONObject(Xtream.read(input)) }
        } catch (e: Exception) {
            JSONObject()
        }
    }

    /** Allows `id` on Kids profiles (or not): taking it out of the hidden ones. */
    @JvmStatic
    fun setAllowed(c: Context, id: Int, on: Boolean) {
        synchronized(this) {
            val allow = allowed(c)
            val hide = hidden(c)
            if (on) {
                allow.add(id)
                hide.remove(id)
            } else {
                allow.remove(id)
            }
            save(c, allow, hide)
        }
    }

    /** Hides `id` from Kids profiles (or not): taking it out of the allowed ones. */
    @JvmStatic
    fun setHidden(c: Context, id: Int, on: Boolean) {
        synchronized(this) {
            val allow = allowed(c)
            val hide = hidden(c)
            if (on) {
                hide.add(id)
                allow.remove(id)
            } else {
                hide.remove(id)
            }
            save(c, allow, hide)
        }
    }

    private fun save(c: Context, allow: Set<Int>, hide: Set<Int>) {
        try {
            Xtream.write(File(c.filesDir, FILE), JSONObject().put("allow", join(allow)).put("hide", join(hide)).toString())
        } catch (e: JSONException) {
            AppLog.w("live: couldn't keep the Kids channels")
        } catch (e: IOException) {
            AppLog.w("live: couldn't keep the Kids channels")
        }
    }

    @JvmStatic
    fun ids(s: String?): MutableSet<Int> {
        val out = HashSet<Int>()
        if (s == null) return out
        for (part in s.jsplit(",")) {
            try {
                if (!part.jtrim().isEmpty()) out.add(Integer.parseInt(part.jtrim()))
            } catch (ignored: NumberFormatException) {
            }
        }
        return out
    }

    private fun join(ids: Set<Int>): String {
        val b = StringBuilder()
        for (id in ids) b.append(if (b.length == 0) "" else ",").append(id)
        return b.toString()
    }
}
