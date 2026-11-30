package com.glasslauncher.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import coil3.request.allowHardware
import coil3.toBitmap

/**
 * The page's colour from a title's backdrop (Settings › Look & motion › Colour from the picture): the average of the
 * picture's colourful parts, the more colourful the more they count, darkened until white text reads on it at any
 * strength. Null, for the usual neutral page, when too little of the picture has any colour.
 */
object BackdropTint {
    /** The tint's brightest channel, out of 255. */
    private const val TOP = 44f
    /** Darker than this a pixel's colour can't be told; greyer than this it has none. */
    private const val MIN_BRIGHT = 40
    private const val MIN_COLOUR = 0.25f
    /** How much of the picture has to have colour. */
    private const val MIN_SHARE = 0.08f

    /** [pixels] are ARGB; the result is opaque ARGB. */
    fun of(pixels: IntArray): Int? {
        var red = 0f; var green = 0f; var blue = 0f
        var colourful = 0
        for (p in pixels) {
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val hi = maxOf(r, g, b)
            if (hi < MIN_BRIGHT) continue
            val colour = (hi - minOf(r, g, b)) / hi.toFloat()
            if (colour < MIN_COLOUR) continue
            // By their share of the brightest channel, so a dim part counts as much as a bright one of that colour.
            red += r * colour / hi; green += g * colour / hi; blue += b * colour / hi
            colourful++
        }
        if (colourful == 0 || colourful < pixels.size * MIN_SHARE) return null
        val scale = TOP / maxOf(red, green, blue)
        fun part(v: Float) = Math.round(v * scale)
        return (0xFF shl 24) or (part(red) shl 16) or (part(green) shl 8) or part(blue)
    }

    /** From a picture, read small (off the main thread). */
    fun of(picture: android.graphics.Bitmap): Int? = runCatching {
        val soft = if (picture.config == android.graphics.Bitmap.Config.HARDWARE) picture.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else picture
        val small = android.graphics.Bitmap.createScaledBitmap(soft, 32, 18, true)
        of(IntArray(32 * 18).also { small.getPixels(it, 0, 32, 0, 0, 32, 18) })
    }.getOrNull()
}

/**
 * A page's colour from the picture selected on it (My List, Search), as a title's page takes its own: Glassio's dark
 * ground until one is read, then a slow change to its tint. With Reduce motion, or nothing selected: the ground.
 */
@androidx.compose.runtime.Composable
fun rememberPageTint(picture: String?): androidx.compose.ui.graphics.Color = rememberPageTintState(picture).value

/** The same, as the animated value itself: read it while drawing and its change repaints, without rebuilding the page. */
@androidx.compose.runtime.Composable
fun rememberPageTintState(picture: String?): androidx.compose.runtime.State<androidx.compose.ui.graphics.Color> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tint by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    androidx.compose.runtime.LaunchedEffect(picture) {
        if (picture.isNullOrBlank()) return@LaunchedEffect
        kotlinx.coroutines.delay(350)       // not for every card passed along a row
        val r = coil3.SingletonImageLoader.get(ctx).execute(coil3.request.ImageRequest.Builder(ctx).data(picture).size(64, 96)
            .allowHardware(false).build())
        val bmp = (r as? coil3.request.SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
        tint = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BackdropTint.of(bmp) }
    }
    val t = LocalTheme.current
    val target = when {
        t.light -> t.bg
        tint != null -> androidx.compose.ui.graphics.Color(tint!!).let { if (t.glass) it.copy(alpha = 0.55f) else it }
        t.glass -> androidx.compose.ui.graphics.Color.Transparent
        else -> t.bg
    }
    return androidx.compose.animation.animateColorAsState(target, androidx.compose.animation.core.tween(900), label = "pageTint")
}
