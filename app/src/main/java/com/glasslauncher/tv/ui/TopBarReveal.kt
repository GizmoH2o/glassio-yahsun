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
 * The top bar (the tabs, the clock, the weather and the buttons) while you're in the page (Settings › Home › Tabs and Control
 * Center › Going down the page): "fold" closes the tabs to the page's own name and takes the rest away, "hide" takes it all away
 * as on Apple TV, "stay" leaves it. It's all there again when you go up to it; unless it stays, Back from a page's content goes
 * up to it first. Pure.
 */
object TopBarRules {
    const val FOLD = "fold"
    const val HIDE = "hide"
    const val STAY = "stay"
    /** The whole bar. */
    fun shown(mode: String, barFocused: Boolean): Boolean = mode == STAY || barFocused
    /** The tabs, whole or folded. */
    fun tabs(mode: String, barFocused: Boolean): Boolean = mode != HIDE || barFocused
    fun folded(mode: String, barFocused: Boolean): Boolean = mode != STAY && mode != HIDE && !barFocused
    fun backToBar(mode: String, barFocused: Boolean): Boolean = mode != STAY && !barFocused
    /** How it was set before Fold: hidden, or not. */
    fun from(autoHide: Boolean): String = if (autoHide) FOLD else STAY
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
