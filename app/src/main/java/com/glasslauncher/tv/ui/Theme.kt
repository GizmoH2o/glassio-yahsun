package com.glasslauncher.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * The theme picked in Settings (or the side menu's Themes) styles every screen, as the big streaming apps do: one look
 * everywhere. The six themes are three looks; the glass ones differ only in how their glass is drawn ([style]).
 */
enum class ThemeLook { GLASS, BLACK, LIGHT }

/** The look of a theme key; a Custom theme (blank: dock, tiles and menu picked one by one) follows the dock's. Pure. */
fun lookOf(theme: String, dockStyle: String): ThemeLook = when (theme.ifBlank { dockStyle }) {
    "bow" -> ThemeLook.LIGHT
    "amoled" -> ThemeLook.BLACK
    else -> ThemeLook.GLASS
}

/**
 * The theme's colours by role. [bg]: the page's ground (under the picture, in the glass look); [surface]/[surfaceHi]:
 * cards and controls at rest; [ink]: text on the page; [text2]: quieter text; [sel]/[selInk]: what's selected and the
 * text on it; [rim]: a panel's fine edge.
 */
@Immutable
data class GlassioTheme(
    val look: ThemeLook,
    val style: String,
    val bg: Color,
    val surface: Color,
    val surfaceHi: Color,
    val ink: Color,
    val text2: Color,
    val sel: Color,
    val selInk: Color,
    val rim: Color,
) {
    val glass: Boolean get() = look == ThemeLook.GLASS
    /** A dialog's or a floating panel's card: dark glass (the page blurs behind it), solid grey, or white. */
    val sheet: Color get() = when (look) {
        ThemeLook.GLASS -> Color(0xE6232327)
        ThemeLook.BLACK -> Color(0xFF1C1C1F)
        ThemeLook.LIGHT -> Color.White
    }
    val light: Boolean get() = look == ThemeLook.LIGHT

    /** The colours for what's on a selected row or button: its text dark on the white (light on the light look's black). */
    fun onSelected(): GlassioTheme = copy(ink = selInk, text2 = selInk.copy(alpha = 0.66f), surface = selInk.copy(alpha = 0.08f),
        surfaceHi = selInk.copy(alpha = 0.14f), sel = ink, selInk = sel)
}

/** The theme for these settings. Pure. */
fun themeFor(theme: String, dockStyle: String, highContrast: Boolean): GlassioTheme {
    val look = lookOf(theme, dockStyle)
    val style = theme.ifBlank { dockStyle }
    return when (look) {
        ThemeLook.LIGHT -> GlassioTheme(
            look, style, bg = Color(0xFFF2F2F5), surface = Color(0xFFFFFFFF), surfaceHi = Color(0xFFE5E5EA),
            ink = Color(0xFF111114), text2 = if (highContrast) Color(0xFF000000) else Color(0xFF5A5A60),
            sel = Color(0xFF111114), selInk = Color.White, rim = Color(0x14000000),
        )
        ThemeLook.BLACK -> GlassioTheme(
            look, style, bg = Color(0xFF000000), surface = Color(0xFF1C1C1F), surfaceHi = Color(0xFF2A2A2F),
            ink = Color.White, text2 = if (highContrast) Color(0xFFEDEDF0) else Color(0xFFB3B3B8),
            sel = Color.White, selInk = Color(0xFF0B0B0D), rim = Color(0x14FFFFFF),
        )
        ThemeLook.GLASS -> GlassioTheme(
            look, style, bg = Color(0xFF0B0B0D), surface = Color(0x1FFFFFFF), surfaceHi = Color(0x33FFFFFF),
            ink = Color.White, text2 = if (highContrast) Color(0xFFEDEDF0) else Color(0xFFB3B3B8),
            sel = Color.White, selInk = Color(0xFF0B0B0D), rim = Color(0x1AFFFFFF),
        )
    }
}

val LocalTheme = staticCompositionLocalOf { themeFor("water_still", "water_still", false) }

/**
 * The theme from the app's settings for everything inside. Settings' reads are observed, so changing the theme
 * recomposes every screen at once. Outside the app (no settings yet) the default theme.
 */
@Composable
fun ProvideTheme(content: @Composable () -> Unit) {
    val st = (LocalContext.current.applicationContext as? com.glasslauncher.tv.GlassApp)
        ?.takeIf { runCatching { it.settings }.isSuccess }?.settings
    val t = if (st == null) LocalTheme.current else themeFor(st.theme, st.dockStyle, st.highContrast)
    CompositionLocalProvider(LocalTheme provides t, content = content)
}

/**
 * A surface's own style setting with "theme" (Follow theme, the default) resolved: the glass theme's own style, or
 * "amoled" / "bow" for the black and light looks. A style picked by hand stays. Pure.
 */
fun resolveStyle(choice: String, t: GlassioTheme): String = if (choice != "theme") choice else when (t.look) {
    ThemeLook.GLASS -> t.style
    ThemeLook.BLACK -> "amoled"
    ThemeLook.LIGHT -> "bow"
}

/** What Live TV (its own process) reads to follow the theme: "glass,liquid", "black,amoled", "light,bow". Pure. */
fun themeFileText(t: GlassioTheme, page: String? = null): String = t.look.name.lowercase() + "," + t.style + (page?.let { ",$it" } ?: "")

/**
 * Home's own page (the big picture and the rows over it): cinematic and dark in every look, as Apple TV's top shelf
 * is in its light mode. On the light look it takes the black look's colours; the others keep their own.
 */
@Composable
fun homeTheme(): GlassioTheme {
    val t = LocalTheme.current
    return if (t.light) themeFor("amoled", "amoled", LocalHighContrast.current) else t
}

/** A card floating over whatever is on (the small picture, a match starting): the glass look's sheet, solid, white text on it in every look. */
val FLOAT = Color(0xFF232327)
