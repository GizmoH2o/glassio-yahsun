package com.glasslauncher.tv.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.glasslauncher.tv.data.Glog
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * The ground of every dialog, menu and sheet (clip it first). In the glass looks: glass, a small blurred copy of what
 * was on the screen as it opened, darkened for its words. TVs can't blur behind a window themselves, which left these
 * plain grey whatever the glass. In Black, Light and High contrast: the theme's solid sheet.
 */
fun Modifier.sheetGlass(): Modifier = composed {
    val th = LocalTheme.current
    if (!th.glass || LocalHighContrast.current) return@composed background(if (th.glass) th.sheet.copy(alpha = 1f) else th.sheet)
    val ctx = LocalContext.current
    val view = LocalView.current
    val still = LocalReduceMotion.current
    var pic by remember { mutableStateOf<ImageBitmap?>(null) }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        pic = Behind.take(ctx, th.style) ?: return@LaunchedEffect
        if (still) shown.snapTo(1f) else shown.animateTo(1f, tween(140))
    }
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val at = remember { IntArray(2) }
    onGloballyPositioned { place[0] = it }.drawBehind {
        drawRect(th.sheet.copy(alpha = 1f))
        val p = pic ?: return@drawBehind
        val c = place[0]?.takeIf { it.isAttached } ?: return@drawBehind
        view.rootView.getLocationOnScreen(at)
        val o = c.localToWindow(Offset.Zero)
        val m = view.resources.displayMetrics
        val a = shown.value
        drawImage(p, dstOffset = IntOffset(-(o.x + at[0]).roundToInt(), -(o.y + at[1]).roundToInt()), dstSize = IntSize(m.widthPixels, m.heightPixels),
            alpha = a, filterQuality = FilterQuality.Low)
        drawRect(Color.Black, alpha = a * GroundDim.of(p, 0.34f))
        drawRect(Color.White, alpha = a * if (th.style == "clear") 0.10f else 0.07f)      // it stands off the dimmed page around it
    }
}

/** A small, blurred copy of the app's own screen, without the window that asks for it. */
internal object Behind {
    private const val W = 320
    private const val H = 180

    /** How much it's blurred: Frosted Glass the most; never so little that words behind can be read. Pure. */
    fun blur(style: String): Int = when (style) { "liquid" -> 62; "clear" -> 50; else -> 38 }

    suspend fun take(ctx: Context, style: String): ImageBitmap? {
        val window = activity(ctx)?.window ?: return null
        val copy = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val got = suspendCancellableCoroutine { k ->
            runCatching { PixelCopy.request(window, copy, { r -> if (k.isActive) k.resumeWith(Result.success(r == PixelCopy.SUCCESS)) }, Handler(Looper.getMainLooper())) }
                .onFailure { if (k.isActive) k.resumeWith(Result.success(false)) }
        }
        if (!got) return null
        return withContext(Dispatchers.Default) { runCatching { blurredBackdrop(copy, blur(style)) }.onFailure { Glog.w("Sheet glass", it) }.getOrNull() }
    }

    private fun activity(ctx: Context): Activity? {
        var c: Context? = ctx
        while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
        return null
    }
}
