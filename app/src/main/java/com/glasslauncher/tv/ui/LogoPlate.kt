package com.glasslauncher.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil3.request.allowHardware
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp

/**
 * The ground a channel's logo stands on when its show has no picture (Settings › Home › Channel colours): the logo's own
 * colour, dark; a pale one under a logo that's mostly dark itself, which no dark ground would show.
 */
object LogoPlate {
    /** [color]: the card's ground (ARGB), [light] when it's the pale one; [deep]: the dark one of that colour, for a whole screen. */
    data class Plate(val color: Int, val deep: Int, val light: Boolean)

    private const val HUES = 12

    /** From a logo's pixels (ARGB, see-through where it has none), [w] across. */
    fun of(px: IntArray, w: Int): Plate {
        var seen = 0; var dark = 0; var bright = 0f
        var x0 = w; var x1 = -1; var y0 = px.size; var y1 = -1
        val weight = FloatArray(HUES); val count = IntArray(HUES)
        val sum = Array(HUES) { FloatArray(3) }
        for (i in px.indices) {
            val p = px[i]
            if (p ushr 24 < 128) continue
            seen++
            val x = i % w; val y = i / w
            x0 = minOf(x0, x); x1 = maxOf(x1, x); y0 = minOf(y0, y); y1 = maxOf(y1, y)
            val r = ((p shr 16) and 0xFF) / 255f; val g = ((p shr 8) and 0xFF) / 255f; val b = (p and 0xFF) / 255f
            val l = 0.2126f * r * r + 0.7152f * g * g + 0.0722f * b * b
            bright += l
            if (l < 0.045f) dark++
            val hi = maxOf(r, g, b); val span = hi - minOf(r, g, b)
            if (hi < 0.16f || span / hi < 0.3f) continue
            val hue = when (hi) { r -> (g - b) / span; g -> 2f + (b - r) / span; else -> 4f + (r - g) / span }
            // (Halves of a bin over, so red's two sides are one.)
            val h = Math.floorMod(Math.round(hue * HUES / 6f), HUES)
            weight[h] += span / hi; count[h]++
            sum[h][0] += r; sum[h][1] += g; sum[h][2] += b
        }
        // A logo with a ground of its own (it fills its box) needs no pale one under it.
        val filled = seen >= (x1 - x0 + 1) * (y1 - y0 + 1) * 0.9f
        var light = seen > 0 && dark > seen * 0.3f && !filled
        val best = weight.indices.maxByOrNull { weight[it] } ?: 0
        if (seen == 0 || count[best] < seen * 0.05f) return Plate(if (light) 0xFFE4E5EA.toInt() else 0xFF2B2D34.toInt(), 0xFF2B2D34.toInt(), light)
        val c = FloatArray(3) { sum[best][it] / count[best] }
        val hi = c.max(); val lo = c.min()
        // The colour's own proportions, no stronger than [most], at [bright].
        fun tone(bright: Float, most: Float): Int {
            val sat = (hi - lo) / hi
            val k = if (sat > most) most / sat else 1f
            fun part(v: Float) = Math.round((1f - (1f - v / hi) * k) * bright * 255f)
            return (0xFF shl 24) or (part(c[0]) shl 16) or (part(c[1]) shl 8) or part(c[2])
        }
        val deep = tone(0.36f, 0.78f)
        // Too close to its own dark shade to stand out on it (a deep red all over): the pale one as well.
        fun part(c: Int, by: Int) = ((c shr by) and 0xFF) / 255f
        val under = 0.2126f * part(deep, 16) * part(deep, 16) + 0.7152f * part(deep, 8) * part(deep, 8) + 0.0722f * part(deep, 0) * part(deep, 0)
        if (!filled && bright / seen + 0.05f < 3f * (under + 0.05f)) light = true
        return Plate(if (light) tone(0.93f, 0.13f) else deep, deep, light)
    }

    /** What's been worked out, by the logo's address. */
    private val known = android.util.LruCache<String, Plate>(300)

    /** [logo]'s ground: at once when known, else once it's read (null till then, without a logo, or with Channel colours off). */
    @Composable
    fun remembered(logo: String): Plate? {
        val ctx = LocalContext.current
        val on = (ctx.applicationContext as GlassApp).settings.channelColors
        if (!on || logo.isEmpty()) return null
        var plate by remember(logo) { mutableStateOf(known.get(logo)) }
        LaunchedEffect(logo) {
            if (plate != null) return@LaunchedEffect
            val r = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(logo).size(96, 96).allowHardware(false).build())
            val image = (r as? coil3.request.SuccessResult)?.image ?: return@LaunchedEffect
            plate = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching {
                    val b = image.toBitmap()
                    val soft = if (b.config == android.graphics.Bitmap.Config.ARGB_8888) b else b.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                    of(IntArray(soft.width * soft.height).also { soft.getPixels(it, 0, soft.width, 0, 0, soft.width, soft.height) }, soft.width)
                }.getOrNull()
            }?.also { known.put(logo, it) }
        }
        return plate
    }
}

/** The colour as Compose has it. */
internal val LogoPlate.Plate.ground: Color get() = Color(color)
