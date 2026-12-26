package com.glasslauncher.tv.ui

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/**
 * A line too long for its room scrolls across it instead of ending in "…" (Apple TV's focused titles, and Live TV's
 * Marquee): a card's once it's selected (tvPress tells the text in it), any other text as it comes up. Every one-line
 * [Text] and [RawText] that would be cut does. Settings › Look & motion › Scroll long text; not with Reduce motion.
 */
internal object ScrollText {
    val on = mutableStateOf(true)
}

/** The long lines in here scroll while [selected]. For a card whose words aren't inside what takes the focus. */
@Composable
internal fun Modifier.scrollWhen(selected: Boolean): Modifier = scrollWhen(rememberUpdatedState(selected))

/** On a card's column when only its picture takes the focus: the words under it scroll with it. */
@Composable
internal fun Modifier.scrollInside(): Modifier {
    val on = remember { mutableStateOf(false) }
    return onFocusChanged { on.value = it.hasFocus }.scrollWhen(on)
}

internal fun Modifier.scrollWhen(selected: State<Boolean>): Modifier = this then CardElement(selected)

/** On a text's own modifier: its line scrolls when it should. It's no work until then. */
@Composable
internal fun Modifier.scrollLong(): Modifier {
    if (!ScrollText.on.value || LocalReduceMotion.current) return this
    // 0 still, 1 its card is selected, 2 in no card.
    val now = remember { mutableStateOf(0) }
    val told = this then SelectedElement(now)
    return when (now.value) {
        0 -> told
        else -> told.basicMarquee(iterations = if (now.value == 1) Int.MAX_VALUE else 3, initialDelayMillis = 1500, repeatDelayMillis = 1500,
            spacing = MarqueeSpacing(45.dp), velocity = 35.dp)
    }
}

/**
 * A name on up to two lines: when even those cut it, it goes on one that scrolls while its card is selected, in the
 * same room (nothing under it moves). For names, not for descriptions.
 */
@Composable
internal fun CardTitle(
    text: String, color: Color, fontSize: TextUnit, modifier: Modifier = Modifier, fontWeight: FontWeight? = null, lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null, maxLines: Int = 2,
) {
    if (maxLines == 1 || !ScrollText.on.value || LocalReduceMotion.current) {
        RawText(text, modifier, color, fontSize, fontWeight, textAlign = textAlign, lineHeight = lineHeight, overflow = TextOverflow.Ellipsis, maxLines = maxLines)
        return
    }
    val now = remember { mutableStateOf(0) }
    var cut by remember(text) { mutableStateOf(false) }
    var tall by remember(text) { mutableStateOf(0) }
    val go = cut && now.value == 1
    val box = if (go) Modifier.heightIn(min = with(LocalDensity.current) { tall.toDp() }) else Modifier.onSizeChanged { tall = it.height }
    Box(modifier.then(SelectedElement(now)).then(box), contentAlignment = if (textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart) {
        RawText(text, Modifier, color, fontSize, fontWeight, textAlign = textAlign, lineHeight = lineHeight, overflow = TextOverflow.Ellipsis, maxLines = if (go) 1 else maxLines,
            onTextLayout = { if (!go) cut = it.hasVisualOverflow })
    }
}

/** Marks a card, and says whether it's selected: the texts in it look up for the nearest. */
private data class CardElement(val selected: State<Boolean>) : ModifierNodeElement<CardNode>() {
    override fun create() = CardNode(selected)
    override fun update(node: CardNode) { node.selected = selected }
    override fun InspectorInfo.inspectableProperties() { name = "scrollWhen" }
}

private class CardNode(selected: State<Boolean>) : Modifier.Node(), TraversableNode {
    var selected by mutableStateOf(selected)
    override val traverseKey: Any get() = CardNode
    companion object
}

private data class SelectedElement(val now: MutableState<Int>) : ModifierNodeElement<SelectedNode>() {
    override fun create() = SelectedNode(now)
    override fun update(node: SelectedNode) { node.now = now; node.look() }
    override fun InspectorInfo.inspectableProperties() { name = "scrollLong" }
}

private class SelectedNode(var now: MutableState<Int>) : Modifier.Node(), ObserverModifierNode {
    override fun onAttach() = look()
    override fun onObservedReadsChanged() = look()
    fun look() {
        var v = 2
        observeReads { traverseAncestors(CardNode) { v = if ((it as CardNode).selected.value) 1 else 0; false } }
        if (now.value != v) now.value = v
    }
}
