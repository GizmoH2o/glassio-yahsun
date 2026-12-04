package com.glasslauncher.tv.data

import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Light and dark by themselves (Settings › Look & motion › Light and dark), as Apple TV's Automatic: the light look
 * (Black on white) by day and your own look at night, from the sun where the TV is (the weather's city) or from hours
 * you set. Pure: the times and the choice; the app switches the look.
 */
object AutoLook {
    /** The light look the day switches to. */
    const val LIGHT = "bow"

    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun norm(v: Double, m: Double) = ((v % m) + m) % m

    /**
     * Sunrise and sunset at [lat], [lon] on that day, in minutes after midnight UTC; null where the sun doesn't rise or
     * doesn't set that day (the poles' winters and summers). The almanac's sunrise equation (a minute or two out).
     */
    fun sunTimesUtc(lat: Double, lon: Double, year: Int, month: Int, day: Int): Pair<Int, Int>? {
        val n1 = floor(275.0 * month / 9)
        val n2 = floor((month + 9) / 12.0)
        val n3 = 1 + floor((year - 4 * floor(year / 4.0) + 2) / 3)
        val n = n1 - n2 * n3 + day - 30
        val lngHour = lon / 15
        fun at(rising: Boolean): Double? {
            val t = n + ((if (rising) 6 else 18) - lngHour) / 24
            val m = 0.9856 * t - 3.289
            val l = norm(m + 1.916 * sin(rad(m)) + 0.020 * sin(rad(2 * m)) + 282.634, 360.0)
            var ra = norm(deg(atan(0.91764 * tan(rad(l)))), 360.0)
            ra = (ra + (floor(l / 90) * 90 - floor(ra / 90) * 90)) / 15
            val sinDec = 0.39782 * sin(rad(l))
            val cosDec = cos(asin(sinDec))
            val cosH = (cos(rad(90.833)) - sinDec * sin(rad(lat))) / (cosDec * cos(rad(lat)))
            if (cosH > 1 || cosH < -1) return null
            val h = (if (rising) 360 - deg(acos(cosH)) else deg(acos(cosH))) / 15
            val tt = h + ra - 0.06571 * t - 6.622
            return norm(tt - lngHour, 24.0)
        }
        val rise = at(true) ?: return null
        val set = at(false) ?: return null
        return Math.round(rise * 60).toInt() to Math.round(set * 60).toInt()
    }

    /** Whether it's day at [now] (minutes after midnight) with light from [lightFrom] to [darkFrom]; over midnight too. */
    fun isDay(now: Int, lightFrom: Int, darkFrom: Int): Boolean =
        if (lightFrom <= darkFrom) now in lightFrom until darkFrom else now >= lightFrom || now < darkFrom

    /** The look for the time: the light one by day, your own [dark] one at night. */
    fun wanted(day: Boolean, dark: String): String = if (day) LIGHT else dark
}
