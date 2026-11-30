package com.glasslauncher.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * The top bar (the tabs, the clock, the weather and the buttons) as on Apple TV: out of the way while you're in the
 * page, it comes down when you go up to it and goes again as you go down. Back from a page's content goes up to it
 * first. Settings › Home › Hide the top bar. Pure.
 */
object TopBarRules {
    fun shown(hide: Boolean, barFocused: Boolean): Boolean = !hide || barFocused
    fun backToBar(hide: Boolean, barFocused: Boolean): Boolean = hide && !barFocused
}

/** In and out as Apple TV's tab bar: down from above as it fades in, back up as it fades out (a fade only with Reduce motion). */
fun Modifier.topBarReveal(shown: Boolean, s: Float): Modifier = composed {
    val still = LocalReduceMotion.current
    val k by animateFloatAsState(if (shown) 1f else 0f,
        tween(if (still) Motion.PLAIN_MS else if (shown) 260 else 320, easing = Motion.EaseOut), label = "topBar")
    val rise = with(LocalDensity.current) { (26 * s).dp.toPx() }
    graphicsLayer {
        alpha = k
        if (!still) translationY = -(1f - k) * rise
    }
}
