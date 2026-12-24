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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
    Box(modifier.fillMaxSize().themeGround(art), content = content)
}

/**
 * Draws the page's ground behind what it's on (see [ThemePage]). The pictures are read while drawing, so a new one
 * behind only redraws it.
 */
fun Modifier.themeGround(art: ImageBitmap? = null): Modifier = composed {
    val t = LocalTheme.current
    if (!t.glass) return@composed background(t.bg)
    val env = LocalGlassEnv.current
    val frosted = t.style == "liquid" || t.style == "clear"
    val least = if (art != null) 0.35f else if (frosted) 0.45f else 0.58f
    drawBehind {
        drawRect(t.bg)
        val pic = art ?: if (frosted) (env.heavy ?: env.bmp) else (env.bmp ?: env.sharp)
        if (pic != null) {
            // Cropped to fill, as ContentScale.Crop.
            val k = maxOf(size.width / pic.width, size.height / pic.height)
            val sw = size.width / k; val sh = size.height / k
            drawImage(
                pic, srcOffset = androidx.compose.ui.unit.IntOffset(((pic.width - sw) / 2f).toInt(), ((pic.height - sh) / 2f).toInt()),
                srcSize = androidx.compose.ui.unit.IntSize(sw.toInt(), sh.toInt()),
                dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
            )
            drawRect(Color.Black, alpha = GroundDim.of(pic, least))
        }
    }
}

/**
 * How dark a page's picture is made: always a little, and a bright one as much as its text needs. One amount for every
 * picture left the grey lines unreadable over a pale sky.
 */
internal object GroundDim {
    /** The brightest the ground may be (of 255) for the theme's grey text to read on it (4.5 to 1). */
    private const val CEILING = 66f
    private val known = java.util.WeakHashMap<ImageBitmap, Int>()

    /** The black to lay over a picture whose bright parts are [bright] (0 to 255), [least] at least. Pure. */
    fun over(bright: Int, least: Float): Float = maxOf(least, if (bright <= 0) 0f else 1f - CEILING / bright).coerceIn(0f, 1f)

    /** How bright a picture's bright parts are: the level nine tenths of it are under. [pixels] are ARGB. Pure. */
    fun bright(pixels: IntArray): Int {
        if (pixels.isEmpty()) return 0
        val l = IntArray(pixels.size) { val p = pixels[it]; (((p shr 16) and 0xFF) * 54 + ((p shr 8) and 0xFF) * 183 + (p and 0xFF) * 19) shr 8 }
        l.sort()
        return l[(l.size - 1) * 9 / 10]
    }

    fun of(pic: ImageBitmap, least: Float): Float = over(known.getOrPut(pic) {
        runCatching {
            val b = pic.asAndroidBitmap()
            val soft = if (b.config == android.graphics.Bitmap.Config.HARDWARE) b.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else b
            val small = android.graphics.Bitmap.createScaledBitmap(soft, 32, 18, true)
            bright(IntArray(32 * 18).also { small.getPixels(it, 0, 32, 0, 0, 32, 18) })
        }.getOrDefault(0)
    }, least)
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

/** Whether a control's plate is light (white when selected on a dark look, white at rest on the light one): green and red then take their darker shades. */
fun onLightPlate(t: GlassioTheme, focused: Boolean): Boolean = focused != t.light

/** A small tag (10+, HD, a genre): faint plate, quieter text. */
@Composable
fun ThemeChip(text: String, s: Float, modifier: Modifier = Modifier) {
    val t = LocalTheme.current
    Text(
        text, color = t.ink, fontSize = (11 * s).sp, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape((4 * s).dp)).background(t.surfaceHi).padding(horizontal = (6 * s).dp, vertical = (2 * s).dp),
    )
}

/** A hairline between rows. */
@Composable
fun ThemeDivider(s: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height((0.6f * s).coerceAtLeast(0.5f).dp).background(LocalTheme.current.rim))
}

/** A copy of [img] with black at [alpha] painted over it, once (a tint drawn every frame cost the TV a full-screen pass). */
fun darkened(img: ImageBitmap, alpha: Float): ImageBitmap {
    val src = img.asAndroidBitmap()
    val out = src.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
    android.graphics.Canvas(out).drawColor(android.graphics.Color.argb((alpha * 255).toInt(), 0, 0, 0))
    out.setHasAlpha(false)
    return out.asImageBitmap()
}

/** Settings › Page look (My List, Live TV, Sport, Search): the Apple TV app's (the default), else Classic. */
@Composable
internal fun appleLook(): Boolean =
    (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.glasslauncher.tv.GlassApp).settings.pageLook != "classic"

/** The Apple TV look's sheen on a selected card: light from its top edge, fading down. */
internal val AppleSheen = androidx.compose.ui.graphics.Brush.verticalGradient(
    0f to androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f), 0.45f to androidx.compose.ui.graphics.Color.Transparent)

/** Text cards on a page in the Apple TV look (Search's results): selected without an outline, as its posters. */
internal val LocalAppleCards = androidx.compose.runtime.staticCompositionLocalOf { false }
