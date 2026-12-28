package com.glasslauncher.tv.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as MaterialText
import java.io.File
import java.util.Locale

/**
 * Glassio's language (Settings › Look & motion): English, Portuguese, Spanish, German, French, Italian or Russian, the ones Live TV has.
 * The copy stays in the code in English; each language is a table of it in assets/i18n, read when it's chosen. In a file,
 * not the preferences: Live TV's process reads it too. A title's or channel's own name is drawn with [RawText], never looked up.
 */
object Lang {
    val CHOICES = listOf("auto" to "Auto", "en" to "English", "pt" to "Português", "es" to "Español", "de" to "Deutsch", "fr" to "Français", "it" to "Italiano", "ru" to "Русский")
    private val HAVE = setOf("pt", "es", "de", "ru", "fr", "it")

    /** What's on ("en", "es"…): Compose reads it, so a change redraws every text. */
    val code = mutableStateOf("en")
    /** What Settings shows: "auto" or a language. */
    val choice = mutableStateOf("auto")
    private var exact: Map<String, String> = emptyMap()
    private var patterns: List<Pair<Regex, String>> = emptyList()
    private val found = HashMap<String, String>()

    private fun file(ctx: Context) = File(ctx.filesDir, "ui_language")

    private fun chosen(ctx: Context): String = runCatching { file(ctx).readText().trim() }.getOrNull()?.ifBlank { null } ?: "auto"

    /** As Glassio starts. */
    fun load(ctx: Context) = apply(ctx, chosen(ctx))

    /** The TV's language, when it has changed and "auto" is on. */
    fun follow(ctx: Context) {
        if (choice.value != "auto" || of("auto") == code.value) return
        load(ctx)
        com.glasslauncher.tv.live.LiveHome.languageChanged()
    }

    private fun of(choice: String): String = (if (choice == "auto") Locale.getDefault().language else choice).takeIf { it in HAVE } ?: "en"

    fun choose(ctx: Context, choice: String) {
        runCatching { file(ctx).writeText(choice) }
        apply(ctx, choice)
        com.glasslauncher.tv.live.LiveHome.languageChanged()
    }

    private fun apply(ctx: Context, choice: String) {
        this.choice.value = choice
        val lang = of(choice)
        val table = if (lang == "en") emptyList() else runCatching {
            ctx.assets.open("i18n/$lang.txt").bufferedReader().use { it.readLines() }
        }.getOrDefault(emptyList())
        set(lang, table)
    }

    /** From a table's lines, "English<tab>translation". [ ] %s and %d in the English stand for what's filled in; the longest that fits is used. Pure but for the state. */
    internal fun set(lang: String, table: List<String>) {
        val plain = HashMap<String, String>()
        val pat = ArrayList<Pair<Regex, String>>()
        for (line in table) {
            val at = line.indexOf('\t')
            if (at <= 0) continue
            val en = line.substring(0, at)
            val tr = line.substring(at + 1)
            if (en.contains("%s") || en.contains("%d")) pat += patternOf(en) to tr else plain[en] = tr
        }
        synchronized(found) { found.clear(); exact = plain; patterns = pat.sortedByDescending { it.first.pattern.length } }
        code.value = lang
    }

    private val SLOT = Regex("%[sd]")
    /** A row under another's ("  · Size") or a ticked value ("✓  On"): the words after the mark are what's looked up. */
    private val MARK = Regex("^\\s*[·✓]\\s+")

    private fun patternOf(en: String): Regex {
        val out = StringBuilder("^")
        var last = 0
        for (m in SLOT.findAll(en)) {
            out.append(Regex.escape(en.substring(last, m.range.first)))
            out.append(if (m.value == "%d") "(\\d+)" else "(.+)")
            last = m.range.last + 1
        }
        return Regex(out.append(Regex.escape(en.substring(last))).append('$').toString())
    }

    /** [english] in the language on; as it is when the table doesn't have it. */
    fun tr(english: String): String {
        if (exact.isEmpty() && patterns.isEmpty()) return english
        synchronized(found) {
            found[english]?.let { return it }
            val done = exact[english] ?: marked(english) ?: fill(english) ?: english
            if (found.size > 4000) found.clear()
            found[english] = done
            return done
        }
    }

    private fun marked(english: String): String? {
        val mark = MARK.find(english)?.value ?: return null
        val words = english.substring(mark.length)
        return (exact[words] ?: fill(words))?.let { mark + it }
    }

    private fun fill(english: String): String? {
        for ((re, to) in patterns) {
            val m = re.find(english) ?: continue
            val values = m.groupValues.drop(1).iterator()
            return SLOT.replace(to) { if (values.hasNext()) values.next() else "" }
        }
        return null
    }

    /** A weather word: its own table entries, as "Clear" alone means something else. */
    fun weather(english: String): String = tr("weather:$english").removePrefix("weather:")

    /** A word for several of them, where its table entry alone is one ("Series", also a card's kind). */
    fun many(english: String): String = tr("many:$english").removePrefix("many:")

    /** For dates and day names. */
    fun locale(): Locale = when (code.value) {
        "pt" -> Locale("pt", "BR")
        "es" -> Locale("es", "ES")
        "de" -> Locale.GERMANY
        "ru" -> Locale("ru", "RU")
        "fr" -> Locale.FRANCE
        "it" -> Locale.ITALY
        else -> Locale.ENGLISH
    }
}

/** Text in the language on. Every screen of Glassio's own draws its words with this. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    Lang.code.value
    val unit = screenUnit()
    MaterialText(
        Lang.tr(text), modifier = if (maxLines == 1 && overflow == TextOverflow.Ellipsis) modifier.scrollLong() else modifier, color = color, fontSize = legibleSize(fontSize, unit), fontStyle = fontStyle, fontWeight = fontWeight, fontFamily = fontFamily,
        letterSpacing = letterSpacing, textDecoration = textDecoration, textAlign = textAlign, lineHeight = legibleLine(lineHeight, fontSize, unit), overflow = overflow,
        softWrap = softWrap, maxLines = maxLines, minLines = minLines, onTextLayout = onTextLayout, style = style,
    )
}

/** A title's, channel's or person's own name: drawn as it is. */
@Composable
fun RawText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val unit = screenUnit()
    MaterialText(text, modifier = if (maxLines == 1 && overflow == TextOverflow.Ellipsis) modifier.scrollLong() else modifier, color = color, fontSize = legibleSize(fontSize, unit), fontWeight = fontWeight, letterSpacing = letterSpacing, textAlign = textAlign,
        lineHeight = legibleLine(lineHeight, fontSize, unit), overflow = overflow, maxLines = maxLines, onTextLayout = onTextLayout)
}

/** The screens' unit [s] (their width over 960 dp), which every size is written in. */
@Composable
private fun screenUnit(): Float = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 960f

/**
 * How much larger text is drawn than written: Settings › Home › Text size, times the TV's own font size (1 at Normal).
 * Boxes that are sized for the text in them grow by it, so a larger text size doesn't cut their words or buttons.
 */
@Composable
internal fun textGrow(): Float = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.5f)

/** Under this size (in the screens' unit [s]) text is lifted toward it before its step is picked. */
internal const val LEGIBLE_FROM = 13f

/**
 * The sizes text comes in, everywhere in Glassio (in [s]; twice that in pixels at 1080p: 23, 25, 29, 31, 38, 48, 57,
 * 76), as Apple TV's text styles. Live TV's are the same (Ui.STEPS). Above the last (a clock) a size is as written.
 */
internal val TEXT_STEPS = floatArrayOf(11.5f, 12.5f, 14.5f, 15.5f, 19f, 24f, 28.5f, 38f)

/** Written under this it's lettering in a badge (IMDb, HD, a country's), part of its drawing: not a step. */
internal const val BADGE_UNDER = 6f

/**
 * Small text made readable from the sofa: a size under [LEGIBLE_FROM] (in [s], the screens' unit) is lifted halfway
 * toward it, then every size is the nearest of [TEXT_STEPS]: a page's lines match every other page's. At 1080p the
 * smallest labels were 11 to 15 px, well under the ~24 px a TV seen from across a room needs. Text size (Settings ›
 * Home) still scales it all after this. Sizes not in sp are left as they are. Pure.
 */
internal fun legibleSp(size: Float, s: Float): Float {
    if (s <= 0f) return size
    val x = size / s
    val lifted = if (x >= LEGIBLE_FROM) x else x + (LEGIBLE_FROM - x) * 0.5f
    if (x < BADGE_UNDER || lifted > TEXT_STEPS.last()) return lifted * s
    return TEXT_STEPS.minBy { kotlin.math.abs(it - lifted) } * s
}

internal fun legibleSize(size: TextUnit, s: Float): TextUnit =
    if (size.type != androidx.compose.ui.unit.TextUnitType.Sp) size else androidx.compose.ui.unit.TextUnit(legibleSp(size.value, s), androidx.compose.ui.unit.TextUnitType.Sp)

/** A line height written for [size]: grown as much as the text, so lines don't run into each other. */
private fun legibleLine(line: TextUnit, size: TextUnit, s: Float): TextUnit {
    if (line.type != androidx.compose.ui.unit.TextUnitType.Sp || size.type != androidx.compose.ui.unit.TextUnitType.Sp || size.value <= 0f) return line
    return androidx.compose.ui.unit.TextUnit(line.value * legibleSp(size.value, s) / size.value, androidx.compose.ui.unit.TextUnitType.Sp)
}
