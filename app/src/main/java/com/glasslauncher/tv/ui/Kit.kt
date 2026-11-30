package com.glasslauncher.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The theme's building blocks: what every screen draws its ground, panels and controls with, so each looks the same in
 * whichever theme is picked. Glass: the picture behind shows through; Black: solid greys on black; Light: white on
 * off-white. Selected: lifts a little and turns white (near-black on the light look), as everywhere in Glassio.
 */

/** A control's colours: background to text. Selected: the theme's selection; at rest: its surface and ink. Pure. */
fun selColors(t: GlassioTheme, focused: Boolean): Pair<Color, Color> = if (focused) t.sel to t.selInk else t.surface to t.ink

/** Lifts what's selected (not with Reduce motion); a picture also gets an outline in the theme's ink. */
fun Modifier.themeSelected(focused: Boolean, picture: Boolean = false, radius: Dp = Ds.R_CARD.dp): Modifier = composed {
    val still = LocalReduceMotion.current
    val k by animateFloatAsState(if (focused && !still) 1.06f else 1f, tween(160, easing = Motion.EaseOut), label = "themeSelected")
    val t = LocalTheme.current
    graphicsLayer { scaleX = k; scaleY = k }
        .then(if (picture && focused) Modifier.border(2.dp, t.ink, RoundedCornerShape(radius)) else Modifier)
}

/** A control's own plate in the theme: its selection or its surface, the fine rim at rest. */
fun Modifier.themeSurface(shape: Shape, focused: Boolean = false): Modifier = composed {
    val t = LocalTheme.current
    val bg by animateColorAsState(selColors(t, focused).first, tween(140), label = "themeSurface")
    clip(shape).background(bg).then(if (focused) Modifier else Modifier.border(0.6.dp, t.rim, shape))
}

/**
 * A whole page's ground. Glass: [art] (the title's picture) or else the home screen's own picture, frosted for Frosted
 * Glass and Clear, sharper for the glass-like-glass themes, darkened so text reads on it. Black and Light: flat.
 */
@Composable
fun ThemePage(modifier: Modifier = Modifier, art: ImageBitmap? = null, content: @Composable BoxScope.() -> Unit) {
    val t = LocalTheme.current
    Box(modifier.fillMaxSize().background(t.bg)) {
        if (t.glass) {
            val env = LocalGlassEnv.current
            val frosted = t.style == "liquid" || t.style == "clear"
            val pic = art ?: if (frosted) (env.heavy ?: env.bmp) else (env.bmp ?: env.sharp)
            if (pic != null) Image(
                pic, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                colorFilter = ColorFilter.tint(Color.Black.copy(alpha = if (art != null) 0.35f else if (frosted) 0.45f else 0.58f), BlendMode.SrcAtop),
            )
        }
        content()
    }
}

/** A panel (a list, a column, a card of settings): glass in the glass themes, solid in Black and Light. */
@Composable
fun ThemePanel(modifier: Modifier = Modifier, radius: Dp = Ds.R_PANEL.dp, darken: Float = 0.35f, content: @Composable BoxScope.() -> Unit) {
    val t = LocalTheme.current
    val shape = RoundedCornerShape(radius)
    when (t.look) {
        ThemeLook.GLASS -> GlassPanel(modifier, radius, style = t.style, darken = darken, refract = false, content = content)
        ThemeLook.BLACK -> Box(modifier.clip(shape).background(t.surface).border(0.6.dp, t.rim, shape), content = content)
        ThemeLook.LIGHT -> Box(modifier.shadow(1.dp, shape).clip(shape).background(t.surface).border(0.6.dp, t.rim, shape), content = content)
    }
}

/** A button: the theme's plate, white (near-black on Light) with dark (white) text when selected. */
@Composable
fun ThemeButton(text: String, s: Float, modifier: Modifier = Modifier, icon: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val t = LocalTheme.current
    val shape = RoundedCornerShape((Ds.R_CONTROL * s).dp)
    Row(
        modifier.themeSelected(focused).themeSurface(shape, focused)
            .onFocusChanged { focused = it.isFocused }.clickable(onClick = onClick)
            .padding(horizontal = (16 * s).dp, vertical = (9 * s).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { icon(); Box(Modifier.width((8 * s).dp)) }
        Text(text, color = selColors(t, focused).second, fontSize = (14 * s).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A small tag (10+, HD, a genre): faint plate, quieter text. */
@Composable
fun ThemeChip(text: String, s: Float, modifier: Modifier = Modifier) {
    val t = LocalTheme.current
    Text(
        text, color = t.ink, fontSize = (11 * s).sp, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape((4 * s).dp)).background(t.surfaceHi).padding(horizontal = (6 * s).dp, vertical = (2 * s).dp),
    )
}

/** An on/off switch in the theme ([onSel]: drawn on a selected row, whose plate is the selection colour). */
@Composable
fun ThemeSwitch(on: Boolean, s: Float, onSel: Boolean = false) {
    val t = LocalTheme.current
    val knob by animateFloatAsState(if (on) 1f else 0f, tween(160), label = "themeSwitch")
    val off = if (onSel) t.selInk.copy(alpha = 0.25f) else if (t.light) Color(0xFFD1D1D6) else Ds.OffTrack
    Box(Modifier.width((38 * s).dp).height((22 * s).dp).clip(CircleShape).background(if (on) Ds.On else off)) {
        Box(Modifier.padding((2 * s).dp).offset(x = (16 * s * knob).dp).size((18 * s).dp).clip(CircleShape).background(Color.White))
    }
}

/** A hairline between rows. */
@Composable
fun ThemeDivider(s: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height((0.6f * s).coerceAtLeast(0.5f).dp).background(LocalTheme.current.rim))
}
