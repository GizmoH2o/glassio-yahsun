package com.glasslauncher.tv.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * A page asked for from Live TV (More info on a programme): the home screen comes to the front for it, and Home showed
 * until the title was read and its page came in. A page's ground covers Home meanwhile, at once, with the title's name
 * if it takes a while; the page then comes in over it, as from any other page. Main thread.
 */
internal object Handover {
    enum class Step {
        /** Over everything: what's asked for is being read. */
        WAIT,
        /** Under the page, coming in. */
        OPEN,
        /** Over everything: going back to Live TV. */
        LEAVE,
    }
    data class Asked(val id: Int, val name: String, val step: Step)

    /** Read for this long, then Search for its name instead. */
    const val READ_MS = 8_000L
    /** Until what comes over it (a page, Live TV) has all come in. */
    const val COVER_MS = 900L
    private const val NAME_AFTER_MS = 500L

    val now = mutableStateOf<Asked?>(null)
    private var last = 0

    /** Covers Home; its number, for [takes]. */
    fun ask(name: String): Int {
        now.value = Asked(++last, name, Step.WAIT)
        return last
    }

    /** What was read for [id] is still wanted (Back, or Home, may have been pressed meanwhile). */
    fun takes(id: Int): Boolean = now.value?.let { it.id == id && it.step == Step.WAIT } == true

    fun waiting(): Boolean = now.value?.step == Step.WAIT

    /** The page is coming in: under it now. */
    fun opened() = step(Step.OPEN)

    fun leave() = step(Step.LEAVE)

    fun clear() { now.value = null }

    private fun step(to: Step) { now.value = now.value?.takeIf { it.step == Step.WAIT }?.copy(step = to) ?: now.value }

    /** The ground, where the layers call for it: [over] everything, or under the page coming in. */
    @Composable
    fun Cover(over: Boolean, s: Float) {
        val a = now.value ?: return
        if ((a.step != Step.OPEN) != over) return
        LaunchedEffect(a) {
            delay(if (a.step == Step.WAIT) READ_MS + 4_000 else COVER_MS)
            if (now.value == a) now.value = null
        }
        Box(Modifier.fillMaxSize().background(LocalTheme.current.bg), contentAlignment = Alignment.Center) {
            if (a.step == Step.WAIT && a.name.isNotBlank()) {
                val shown = remember { Animatable(0f) }
                LaunchedEffect(Unit) { delay(NAME_AFTER_MS); shown.animateTo(1f, tween(Motion.EXIT_MS)) }
                Text(a.name, Modifier.padding(horizontal = (120 * s).dp).graphicsLayer { alpha = shown.value }, color = LocalTheme.current.ink,
                    fontSize = (34 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}
