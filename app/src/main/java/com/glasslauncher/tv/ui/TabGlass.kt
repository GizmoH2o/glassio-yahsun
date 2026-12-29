package com.glasslauncher.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the tabs' glass shows on a page with a picture of its own (My List's stage, Live TV's): that picture blurred, not
 * Home's. A page says which it has with [Page]; the bar over it is put in [Over].
 */
internal object TabGlass {
    private val pictures = mutableStateMapOf<Screen, Pair<String, ImageBitmap>>()

    /** [page] stands on [picture] ("": on Home's). */
    @Composable
    fun Page(page: Screen, picture: String) {
        val ctx = LocalContext.current
        val glass = LocalTheme.current.glass
        LaunchedEffect(page, picture, glass) {
            if (picture.isBlank() || !glass) { pictures.remove(page); return@LaunchedEffect }
            if (pictures[page]?.first == picture) return@LaunchedEffect
            val r = coil3.SingletonImageLoader.get(ctx).execute(ImageRequest.Builder(ctx).data(picture).size(320, 180).allowHardware(false).build())
            val b = (r as? SuccessResult)?.image?.toBitmap() ?: return@LaunchedEffect
            val soft = withContext(Dispatchers.Default) { runCatching { blurredBackdrop(b, 60) }.getOrNull() } ?: return@LaunchedEffect
            pictures[page] = picture to soft
        }
    }

    /** [page] stands on two sides' colours, with a slanted seam (a match). */
    @Composable
    fun Page(page: Screen, home: Int, away: Int) {
        val glass = LocalTheme.current.glass
        LaunchedEffect(page, home, away, glass) {
            if (!glass) { pictures.remove(page); return@LaunchedEffect }
            val key = "$home $away"
            if (pictures[page]?.first == key) return@LaunchedEffect
            pictures[page] = key to withContext(Dispatchers.Default) {
                val b = android.graphics.Bitmap.createBitmap(160, 90, android.graphics.Bitmap.Config.ARGB_8888)
                for (y in 0 until 90) { val seam = 88 - y * 17 / 90; for (x in 0 until 160) b.setPixel(x, y, (if (x < seam) home else away) or (0xFF shl 24)) }
                b.asImageBitmap()
            }
        }
        androidx.compose.runtime.DisposableEffect(page) { onDispose { pictures.remove(page) } }
    }

    @Composable
    fun Over(page: Screen, content: @Composable () -> Unit) {
        val env = LocalGlassEnv.current
        val outer = rememberUpdatedState(env.pics)
        val pics = remember(page) { derivedStateOf { pictures[page]?.second?.let { GlassPics(bmp = it, sharp = it, heavy = it) } ?: outer.value.value } }
        CompositionLocalProvider(LocalGlassEnv provides env.copy(pics = pics), content = content)
    }
}
