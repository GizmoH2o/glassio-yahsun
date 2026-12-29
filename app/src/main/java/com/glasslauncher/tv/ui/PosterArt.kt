package com.glasslauncher.tv.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** A poster's forms: upright, wide, and what goes over a wide picture that moves or is the card's own (with the genre and rating, or without: the card says something of its own there). */
enum class PosterShape(val w: Int, val h: Int) {
    TALL(330, 495), WIDE(640, 360), OVER(640, 360), OVER_BARE(640, 360),
    /** For You's large card: its lettering at the left, room under it for why it's there; only the rating at the right. */
    LARGE(640, 360);
    val wide: Boolean get() = this != TALL
    /** Nothing under it but what it's drawn over. */
    val clear: Boolean get() = this == OVER || this == OVER_BARE
}

/**
 * Every poster in Glassio, in the streaming apps' own style: the picture without its own lettering, its age rating at
 * the top right, and at the foot, over a dark shade, the service's logo (none: nothing) above the title's (else its name), its
 * genre | ★ rating, and a thin edge in the picture's colour. Its place in a chart is the card's own ([PosterRank]).
 *
 * Each is painted once, off the main thread, into one picture, and kept (in memory, and on disk for next time): a card
 * then draws one picture as before. Drawn live, the shades and text over every poster cost a TV's graphics chip far
 * more than the poster itself.
 */
object PosterArt {
    /** Bumped when the look changes: older pictures on disk are then made again. */
    private const val LOOK = 8

    private val mem = android.util.LruCache<String, ImageBitmap>(48)
    private val gate = Semaphore(2)
    private val failed = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** The painted edge's corners, by the poster's width (22 of Home's 250 px): it follows the card's own ([cornerOf]). */
    const val CORNER = 0.088f
    const val KIDS_CORNER = 0.154f

    /** The corners of a poster [w] wide (×scale): the pictures' own (Ds.R_CARD). In hundredths, so near widths share one. */
    fun cornerOf(w: Float, radius: Float = Ds.R_CARD): Float = Math.round(radius / w * 100f) / 100f

    private fun key(item: HeroItem, service: Boolean, corner: Float, shape: PosterShape) = "${item.key}|$service|$LOOK|${shape.name}|$corner|${Lang.code.value}"

    /** Already made, in memory (no waiting): for a card's first frame. */
    fun cached(item: HeroItem, service: Boolean, corner: Float = CORNER, shape: PosterShape = PosterShape.TALL): ImageBitmap? = mem.get(key(item, service, corner, shape))

    /** The poster for [item]: from memory, else from disk, else made now (background). Null if it can't be made. */
    suspend fun get(app: GlassApp, item: HeroItem, service: Boolean, corner: Float = CORNER, shape: PosterShape = PosterShape.TALL): ImageBitmap? {
        val k = key(item, service, corner, shape)
        mem.get(k)?.let { return it }
        // Not made a minute ago (no picture, no connection): not asked again straight away.
        failed[k]?.let { if (System.currentTimeMillis() - it < 60_000L) return null }
        return withContext(Dispatchers.IO) {
            gate.withPermit {
                mem.get(k)?.let { return@withPermit it }
                val file = File(File(app.cacheDir, "posters").apply { mkdirs() }, hash(k) + ".webp")
                val fromDisk = runCatching { android.graphics.BitmapFactory.decodeFile(file.path) }.getOrNull()
                val made = fromDisk ?: runCatching {
                    // Interrupted (its card left the page, or the row was made again): neither failed nor kept half made
                    // (without its name's picture); the card asks again when it's back.
                    make(app, app.shelf.filled(item), service, corner, shape).also { currentCoroutineContext().ensureActive() }
                }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    .onFailure { com.glasslauncher.tv.data.Glog.w("Posters: ${item.name}", it) }.getOrNull()
                    ?.also { b -> runCatching { file.outputStream().use { b.compress(webp(), 88, it) } }; if (++written % 40 == 0) prune(file.parentFile) }
                if (made == null) {
                    failed[k] = System.currentTimeMillis()
                    com.glasslauncher.tv.data.Glog.w("Posters: no picture for ${item.name} ($k)")
                    return@withPermit null
                }
                made.prepareToDraw()
                made.asImageBitmap().also { mem.put(k, it) }
            }
        }
    }

    private var written = 0

    /** Keeps the newest posters on disk, so the folder doesn't grow for ever. */
    private fun prune(dir: File?) = runCatching {
        val all = dir?.listFiles()?.sortedByDescending { it.lastModified() } ?: return@runCatching
        all.drop(700).forEach { it.delete() }
    }

    /** Forgets every made poster (a setting changed what's on them). */
    fun clear(app: GlassApp) {
        mem.evictAll(); failed.clear()
        runCatching { File(app.cacheDir, "posters").listFiles()?.forEach { it.delete() } }
    }

    @Suppress("DEPRECATION")
    private fun webp() = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    private fun hash(s: String) = java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }.take(24)

    private suspend fun load(app: GlassApp, url: String, w: Int, h: Int): Bitmap? {
        if (url.isBlank()) return null
        val r = coil3.SingletonImageLoader.get(app).execute(ImageRequest.Builder(app).data(url).size(w, h).allowHardware(false).build())
        return (r as? SuccessResult)?.image?.toBitmap()
    }

    /** Genres as a poster has room for them. Pure. */
    internal fun genre(item: HeroItem): String = item.genres.firstOrNull()?.substringBefore(" & ")?.trim().orEmpty().let { if (it.equals("Science Fiction", true)) "Sci-Fi" else it }

    /** Its rating, "" for none. Pure. */
    internal fun rating(item: HeroItem): String = item.rating.trim().takeIf { it.isNotEmpty() && it != "0" && it != "0.0" }.orEmpty()

    /** How big a logo [lw]×[lh] is in a space of [boxW]×[boxH]: all of about the same weight, wide or tall. Pure. */
    internal fun fitLogo(lw: Int, lh: Int, boxW: Float, boxH: Float): Pair<Float, Float> = cardLogo(lw.toFloat() / lh.coerceAtLeast(1), boxW, boxH)

    /** A picture's own lettering, without the empty edges some logos come with; null for one with nothing in it. */
    private fun trimmed(b: Bitmap): Bitmap? {
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        var l = b.width; var t = b.height; var r = -1; var bt = -1
        for (y in 0 until b.height) for (x in 0 until b.width) if (px[y * b.width + x] ushr 24 > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > bt) bt = y }
        if (r - l < 4 || bt - t < 4) return null
        return if (l == 0 && t == 0 && r == b.width - 1 && bt == b.height - 1) b else Bitmap.createBitmap(b, l, t, r - l + 1, bt - t + 1)
    }

    /** How much of [b] is filled in, and whether that's mostly black. */
    private fun ink(b: Bitmap): Pair<Float, Boolean> {
        val small = Bitmap.createScaledBitmap(b, 48, 24, true)
        val px = IntArray(48 * 24).also { small.getPixels(it, 0, 48, 0, 0, 48, 24) }
        val filled = px.count { it ushr 24 > 128 } / px.size.toFloat()
        // (Mostly filled in, it has a ground of its own: painted white it would be a white block.)
        return filled to (filled < 0.6f && (logoIsDark(px) || logoIsDim(px)))
    }

    /** A picture with next to nothing in it but black: a logo someone filed as a poster without lettering. */
    private fun bare(b: Bitmap): Boolean {
        val small = Bitmap.createScaledBitmap(b, 32, 48, true)
        val px = IntArray(32 * 48).also { small.getPixels(it, 0, 32, 0, 0, 32, 48) }
        return px.count { maxOf((it shr 16) and 255, (it shr 8) and 255, it and 255) < 6 } > px.size * 0.75f
    }

    private val WHITE = android.graphics.PorterDuffColorFilter(AColor.WHITE, android.graphics.PorterDuff.Mode.SRC_IN)

    /** What a block of the poster draws: how big it is, and it drawn with its middle at [Mark.draw]'s x, from its y down. */
    private class Mark(val w: Float, val h: Float, val draw: (Canvas, Float, Float) -> Unit)

    private fun picture(b: Bitmap, boxW: Float, boxH: Float, white: Boolean): Mark {
        val (lw, lh) = fitLogo(b.width, b.height, boxW, boxH)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { if (white) colorFilter = WHITE }
        return Mark(lw, lh) { c, mid, y -> c.drawBitmap(b, null, RectF(mid - lw / 2f, y, mid + lw / 2f, y + lh), p) }
    }

    private fun words(text: String, size: Float, boxW: Float, lines: Int, face: Typeface): Mark {
        val t = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textSize = size; color = AColor.WHITE; setShadowLayer(size * 0.12f, 0f, size * 0.04f, AColor.argb(160, 0, 0, 0)) }
        // (A long word makes it smaller, rather than being cut in two.)
        val longest = text.split(' ').maxOf { t.measureText(it) }
        if (longest > boxW) t.textSize = size * boxW / longest
        val l = android.text.StaticLayout.Builder.obtain(text, 0, text.length, t, boxW.toInt()).setAlignment(android.text.Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(lines).setEllipsize(android.text.TextUtils.TruncateAt.END).setLineSpacing(0f, 0.94f).setIncludePad(false).build()
        val wide = (0 until l.lineCount).maxOf { l.getLineWidth(it) }
        return Mark(wide, l.height.toFloat()) { c, mid, y -> c.save(); c.translate(mid - boxW.toInt() / 2f, y); l.draw(c); c.restore() }
    }

    /** Paints the poster. Background thread. */
    private suspend fun make(app: GlassApp, item: HeroItem, service: Boolean, corner: Float, shape: PosterShape): Bitmap? {
        val w = shape.w.toFloat(); val h = shape.h.toFloat()
        // The picture: without its own lettering when TMDB has one; else the catalog's poster (which has its name on it,
        // so the name isn't painted a second time). A wide one is the title's own wide picture, which has no lettering.
        val (textless, tmdbLogo) = app.recs.posterImages(item)
        val wide = item.background.takeIf { it != item.poster }.orEmpty()
        val clean = if (shape.wide) load(app, wide, if (shape.clear) 96 else shape.w, if (shape.clear) 54 else shape.h) else load(app, textless, shape.w, shape.h)?.takeUnless(::bare)
        val pic = clean ?: load(app, item.poster.ifBlank { item.background }, shape.w, shape.h) ?: return null
        // (The catalog's poster has the name on it already.)
        val ownName = clean != null
        suspend fun logo(url: String, w: Int, h: Int) = if (url.isBlank()) null else runCatching { load(app, url, w, h)?.let { trimmed(it) } }.getOrNull()
        val title = if (!ownName) null else logo(item.logo.ifBlank { tmdbLogo }, 600, 260) ?: logo(tmdbLogo, 600, 260)
        val cert = runCatching { app.recs.extras(item).cert }.getOrDefault("")

        val out = Bitmap.createBitmap(shape.w, shape.h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // The picture, filling the poster.
        if (!shape.clear) {
            val sc = maxOf(w / pic.width, h / pic.height)
            c.drawBitmap(pic, android.graphics.Matrix().apply { setScale(sc, sc); postTranslate((w - pic.width * sc) / 2f, (h - pic.height * sc) / 2f) }, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        // Shades: a little at the top (the number, the badge), dark at the foot.
        val shade = Paint(Paint.DITHER_FLAG)
        shade.shader = LinearGradient(0f, 0f, 0f, h * 0.3f, AColor.argb(105, 0, 0, 0), 0, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h * 0.3f, shade)
        shade.shader = if (shape.wide) LinearGradient(0f, h * 0.34f, 0f, h, 0, AColor.argb(230, 4, 6, 8), Shader.TileMode.CLAMP)
            else LinearGradient(0f, h * 0.42f, 0f, h, intArrayOf(0, AColor.argb(220, 4, 6, 8), AColor.argb(255, 4, 6, 8)), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * (if (shape.wide) 0.34f else 0.42f), w, h, shade)
        if (shape.wide) {
            shade.shader = LinearGradient(0f, 0f, w * 0.55f, 0f, AColor.argb(120, 4, 6, 8), 0, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w * 0.55f, h, shade)
        }

        val bold = Typeface.create("sans-serif", Typeface.BOLD)
        // Its age rating at the top right, in a gold outline.
        if (cert.isNotBlank()) {
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textSize = w * (if (shape.wide) 0.04f else 0.064f); color = AColor.rgb(0xF3, 0xC0, 0x4F); letterSpacing = 0.05f }
            val tw = t.measureText(cert); val padX = t.textSize * 0.6f; val bh = t.textSize * 1.72f
            val right = w * (if (shape.wide) 0.035f else 0.055f)
            val r = RectF(w - right - tw - padX * 2, right, w - right, right + bh)
            c.drawRoundRect(r, bh * 0.26f, bh * 0.26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AColor.argb(200, 10, 14, 22) })
            c.drawRoundRect(r, bh * 0.26f, bh * 0.26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = t.textSize * 0.075f; color = AColor.rgb(0xA2, 0x7A, 0x26) })
            c.drawText(cert, r.left + padX, r.centerY() + t.textSize * 0.36f, t)
        }
        // The line: genre | ★ rating. Under the logo in the middle; on a wide one at the bottom right.
        val lineY = h - w * (if (shape.wide) 0.06f else 0.135f)
        val large = shape == PosterShape.LARGE
        val g = genre(item).let { if (it.isEmpty() || large) "" else Lang.tr(it) }; val rated = rating(item)
        if (shape != PosterShape.OVER_BARE && (g.isNotEmpty() || rated.isNotEmpty())) {
            val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold; textSize = w * (if (shape.wide) 0.045f else 0.073f); color = AColor.WHITE; setShadowLayer(4f, 0f, 1f, AColor.argb(140, 0, 0, 0)) }
            val room = w * (if (shape.wide) 0.42f else 0.88f)
            fun total() = t.measureText(g) + (if (rated.isEmpty()) 0f else t.measureText("★ $rated")) + (if (g.isEmpty() || rated.isEmpty()) 0f else t.textSize * 0.9f)
            if (total() > room) t.textSize *= room / total()
            val gap = t.textSize * 0.45f
            var x = if (shape.wide) w * 0.945f - total() else (w - total()) / 2f
            c.drawText(g, x, lineY, t); x += t.measureText(g)
            if (g.isNotEmpty() && rated.isNotEmpty()) {
                x += gap
                c.drawLine(x, lineY - t.textSize * 0.84f, x, lineY + t.textSize * 0.14f, Paint().apply { color = AColor.argb(130, 255, 255, 255); strokeWidth = t.textSize * 0.08f })
                x += gap
            }
            if (rated.isNotEmpty()) {
                c.drawText("★ ", x, lineY, Paint(t).apply { color = AColor.rgb(0xF6, 0xB5, 0x26) })
                c.drawText(rated, x + t.measureText("★ "), lineY, t)
            }
        }
        // The service's logo over the title's, their middles in line; a name where there's no logo.
        if (ownName) {
            val boxW = w * (if (large) 0.5f else if (shape.wide) 0.43f else 0.86f)
            val name = title?.let { b -> picture(b, boxW, if (shape.wide) h * 0.27f else h * 0.19f, ink(b).second) }
                ?: words(item.name, w * (if (shape.wide) 0.062f else 0.115f), boxW, 2, bold)
            val svc = if (!service) null else runCatching {
                val named = item.platform.ifBlank { app.recs.service(item) }
                val b = logo(app.recs.serviceLogo(item, named), 400, 160)
                // (White, as they are over a picture; one that's a filled-in block says nothing in white. No logo: nothing there.)
                if (b != null && ink(b).first < 0.82f) picture(b, w * (if (shape.wide) 0.2f else 0.34f), w * (if (shape.wide) 0.058f else 0.1f), white = true)
                else null
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            val foot = if (large) h * 0.79f else if (shape.wide) h - w * 0.055f else lineY - w * 0.13f
            val mid = if (shape.wide) w * 0.05f + maxOf(name.w, svc?.w ?: 0f) / 2f else w / 2f
            name.draw(c, if (large) w * 0.056f + name.w / 2f else mid, foot - name.h)
            svc?.draw?.invoke(c, if (large) w * 0.056f + svc.w / 2f else mid, foot - name.h - w * (if (shape.wide) 0.024f else 0.045f) - svc.h)
        }
        // The edge, in the picture's colour (brightened so it reads against the page).
        val tint = com.glasslauncher.tv.ui.BackdropTint.of(pic)
        val edge = tint?.let { val hsv = FloatArray(3); AColor.colorToHSV(it, hsv); hsv[1] = hsv[1].coerceIn(0.25f, 0.6f); hsv[2] = 0.55f; AColor.HSVToColor(hsv) }
            ?: AColor.argb(90, 255, 255, 255)
        val sw = w * (if (shape.wide) 0.006f else 0.012f); val rad = w * corner
        c.drawRoundRect(RectF(sw / 2f, sw / 2f, w - sw / 2f, h - sw / 2f), rad, rad,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = sw; color = edge })
        return out
    }
}

/** [item]'s poster as it's painted ([PosterArt]); null until it's made. */
@Composable
internal fun rememberPoster(item: HeroItem, shape: PosterShape = PosterShape.TALL, corner: Float = PosterArt.CORNER, on: Boolean = true): ImageBitmap? {
    val app = LocalContext.current.applicationContext as GlassApp
    val service = app.settings.posterService; val lang = Lang.code.value
    return produceState(if (on) PosterArt.cached(item, service, corner, shape) else null, item.key, service, corner, shape, lang, on) {
        value = if (on) PosterArt.cached(item, service, corner, shape) ?: PosterArt.get(app, item, service, corner, shape) else null
    }.value
}

/** The place on a chart's poster at [i]: the first twenty have one (what a chart holds). Pure. */
internal fun chartPlace(i: Int): Int = if (i in 0..19) i + 1 else 0

/** Its place in a chart, big at the top left ([w]: the card's width; 0: none, or turned off in Settings); [grown]: how much bigger, on a card that opens wide. */
@Composable
internal fun BoxScope.PosterRank(place: Int, w: Float, wide: Boolean, s: Float, grown: () -> Float = { 1f }) {
    val app = LocalContext.current.applicationContext as GlassApp
    if (place <= 0 || !app.settings.posterRank) return
    val size = w * (if (wide) 0.13f else 0.21f)
    RawText("$place", color = Color.White, fontSize = (size * s).sp, lineHeight = (size * s).sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
        modifier = Modifier.align(Alignment.TopStart)
            .graphicsLayer { val k = grown(); scaleX = k; scaleY = k; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f) }
            .padding(start = (w * (if (wide) 0.035f else 0.06f) * s).dp, top = (w * (if (wide) 0.012f else 0.02f) * s).dp))
}

/**
 * What a wide poster has over the card's own picture ([art]: an OVER one). Until it's made, a shade, and the title's name
 * when it takes long: usually it's there in under half a second, and the name before it was a flash of other lettering.
 */
@Composable
internal fun BoxScope.PosterOver(art: ImageBitmap?, h: HeroItem, w: Float, s: Float, modifier: Modifier = Modifier) {
    val had = remember { art != null }
    val shown = remember { androidx.compose.animation.core.Animatable(if (had) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(art != null) { if (art != null) shown.animateTo(1f, androidx.compose.animation.core.tween(140)) }
    var late by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); late = true }
    if (art != null) Image(art, h.name, contentScale = ContentScale.Crop, modifier = modifier.fillMaxSize().graphicsLayer { alpha = shown.value })
    if (art != null) return
    Box(modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
    if (late) RawText(h.name, color = Color.White, fontSize = (w * 0.058f * s).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = modifier.align(Alignment.BottomStart).padding(start = (w * 0.05f * s).dp, bottom = (w * 0.055f * s).dp).width((w * 0.43f * s).dp))
}

/** A wide poster's own words, where its genre and rating would be. */
@Composable
internal fun BoxScope.PosterNote(w: Float, s: Float, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    androidx.compose.foundation.layout.Row(Modifier.align(Alignment.BottomEnd).padding(end = (w * 0.055f * s).dp, bottom = (w * 0.05f * s).dp).widthIn(max = (w * 0.42f * s).dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

/** A title's wide poster, as a card: Search's chart. [place]: its place in it. */
@Composable
internal fun WidePoster(h: HeroItem, place: Int, w: Float, s: Float, modifier: Modifier, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val art = rememberPoster(h, PosterShape.WIDE, PosterArt.cornerOf(w))
    Box(
        modifier.width((w * s).dp).height((w * 9 / 16 * s).dp).onFocusChanged { focused = it.isFocused }
            .tvPress(onLong = onLong, onKey = backKey(), onClick = onClick).cardFocus(s, focused, apple = appleLook()).background(Color(0xFF24282E)).loadingSweep(art == null).watchedBar(h.key, s),
        contentAlignment = Alignment.Center,
    ) {
        if (art != null) Image(art, h.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else {
            RawText(h.name, color = Color.White, fontSize = (14.5f * s).sp, fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.padding((10 * s).dp))
            h.background.ifBlank { h.poster }.takeIf { it.isNotBlank() }?.let { Art(it, 500, 281) }
        }
        PosterRank(place, w, true, s)
    }
}
