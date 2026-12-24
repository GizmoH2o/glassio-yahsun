package com.glasslauncher.tv.saver

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.request.allowHardware
import coil3.toBitmap
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.Glog
import com.glasslauncher.tv.data.HueSync
import com.glasslauncher.tv.ui.CustomBackground
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One picture of the photo screensaver: its link or file, what it shows and whose it is. */
internal data class SaverPhoto(val url: String, val place: String = "", val credit: String = "")

/** Where the photo screensaver's pictures come from. (The online lists: from upstream Glassio's photo sources.) */
internal object SaverPhotoSource {
    /** Blocking. The photos of [source]; Your photos with none in the folder yet: Bing's. */
    fun list(app: GlassApp, source: String): List<SaverPhoto> {
        val mine = if (source == "mine") CustomBackground.files(app, false).map { SaverPhoto("file://" + it.absolutePath) } else emptyList()
        return when {
            mine.isNotEmpty() -> mine
            source == "art" -> paintings(together((0..800 step 200).map { ART + it }) { app.http.json(it, 7L * 24 * 3600_000L) })
            else -> bing(together(MARKETS.flatMap { m -> listOf(0, 7).map { "$BING&idx=$it&mkt=$m" } }) { app.http.json(it, 6 * 3600_000L) })
        }
    }

    /** The answers of [links], asked at the same time (the first photo waits for all of them), in their order. */
    private fun together(links: List<String>, read: (String) -> JSONObject): List<JSONObject> = runBlocking(Dispatchers.IO) {
        links.map { async { runCatching { read(it) }.onFailure { e -> Glog.w("Photo screensaver: a list", e) }.getOrNull() } }.awaitAll().filterNotNull()
    }

    private const val BING = "https://www.bing.com/HPImageArchive.aspx?format=js&n=8"
    private val MARKETS = listOf("en-US", "en-GB", "de-DE", "fr-FR", "ja-JP", "en-AU")
    private const val ART = "https://openaccess-api.clevelandart.org/api/artworks/?cc0=1&has_image=1&type=Painting&limit=200&fields=title,creators,creation_date,images&skip="

    /** Bing's photos of the day: one of each (the same photo has a different name in each country). */
    fun bing(answers: List<JSONObject>): List<SaverPhoto> {
        val out = LinkedHashMap<String, SaverPhoto>()
        for (j in answers) {
            val a = j.optJSONArray("images") ?: continue
            for (k in 0 until a.length()) {
                val o = a.optJSONObject(k) ?: continue
                val base = o.optString("urlbase").takeIf { it.startsWith("/") } ?: continue
                val copy = o.optString("copyright")
                val by = copy.substringAfter("(©", "").substringBeforeLast(')').trim()
                out.putIfAbsent(base.substringAfter("OHR.").substringBefore('_'),
                    SaverPhoto("https://www.bing.com${base}_UHD.jpg", copy.substringBefore(" (©").trim().ifBlank { o.optString("title") }, if (by.isNotBlank()) "© $by" else "Bing"))
            }
        }
        return out.values.toList()
    }

    /** The Cleveland Museum of Art's public-domain paintings: the wide ones, large enough for the screen. */
    fun paintings(answers: List<JSONObject>): List<SaverPhoto> = answers.flatMap { j ->
        val a = j.optJSONArray("data") ?: return@flatMap emptyList()
        (0 until a.length()).mapNotNull { k ->
            val o = a.optJSONObject(k) ?: return@mapNotNull null
            val pic = o.optJSONObject("images")?.optJSONObject("print") ?: return@mapNotNull null
            val w = pic.optString("width").toIntOrNull() ?: 0; val h = pic.optString("height").toIntOrNull() ?: 0
            val url = pic.optString("url").takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            if (w < 2400 || w < h * 1.25f) return@mapNotNull null
            // "Robert S. Duncanson (American, 1821–1872)": the name.
            val who = o.optJSONArray("creators")?.optJSONObject(0)?.optString("description").orEmpty().substringBefore(" (").trim()
            val year = o.optString("creation_date").takeIf { it != "null" }.orEmpty()
            SaverPhoto(url, o.optString("title").take(90), (listOf(who, year).filter { it.isNotBlank() }.joinToString(", ") + " · Cleveland Museum of Art").removePrefix(" · "))
        }
    }

    /** An upright (or square) photo is shown whole instead of cut to the screen's shape; anything wider fills the screen. */
    fun showsWhole(w: Int, h: Int): Boolean = w * 4 < h * 5
}

/** A photo ready to show. [veil]: a tiny copy of an upright one, stretched soft over the screen behind it. */
private class Shot(val photo: SaverPhoto, val image: ImageBitmap, val veil: ImageBitmap?, val small: Bitmap)

/**
 * The photo screensaver: your own pictures (the backgrounds folder, sent from the phone page) or an online source, one
 * after another. The next one is got ready while this one shows. ◀ ▶ step through them. With none to show (no
 * internet), the posters stand in and it looks again after a while. [onPhoto]: the one that just came.
 */
@Composable
internal fun SaverPhotos(app: GlassApp, onPhoto: (SaverPhoto?) -> Unit) {
    val ctx = LocalContext.current
    val st = app.settings
    var shot by remember { mutableStateOf<Shot?>(null) }
    var none by remember { mutableStateOf(false) }
    val tell by rememberUpdatedState(onPhoto)
    LaunchedEffect(Unit) {
        val m = ctx.resources.displayMetrics
        SaverControl.step = 0
        SaverControl.currentUrl = null
        var wait = 60_000L
        while (true) {
            val list = withContext(Dispatchers.IO) { runCatching { SaverPhotoSource.list(app, st.saverPhotoSource) }.onFailure { Glog.w("Photo screensaver", it) }.getOrDefault(emptyList()) }.shuffled()
            Glog.i("Photo screensaver: ${list.size} photos from ${st.saverPhotoSource}")
            var i = 0; var dir = 1; var bad = 0
            var ahead: Deferred<Shot?>? = null; var aheadAt = -1
            while (list.isNotEmpty() && bad < list.size.coerceAtMost(8)) {
                val k = i.mod(list.size)
                val s = if (aheadAt == k) ahead?.await() else withContext(Dispatchers.IO) { ready(app, list[k], m.widthPixels, m.heightPixels) }
                if (s == null) { bad++; aheadAt = -1; i += dir; continue }
                bad = 0; wait = 60_000L; none = false
                shot = s; tell(s.photo)
                if (st.hueSaver && HueSync.ready(st)) withContext(Dispatchers.Default) { HueSync.showPicture(st, s.small) }
                if (list.size > 1) {
                    aheadAt = (i + 1).mod(list.size); val next = list[aheadAt]
                    ahead?.cancel(); ahead = async(Dispatchers.IO) { ready(app, next, m.widthPixels, m.heightPixels) }
                }
                // It stays its time, or until ◀ ▶.
                val until = android.os.SystemClock.uptimeMillis() + st.saverPhotoSec * 1000L
                dir = 1
                while (android.os.SystemClock.uptimeMillis() < until) {
                    if (SaverControl.step != 0) { dir = SaverControl.step; SaverControl.step = 0; break }
                    delay(100)
                }
                if (list.size > 1) i += dir
            }
            ahead?.cancel()
            none = true; tell(null)
            delay(wait); wait = (wait * 2).coerceAtMost(30 * 60_000L)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            SaverControl.step = 0; SaverControl.infoHidden.value = false
            com.glasslauncher.tv.ui.MusicUi.islandOpen.value = false; com.glasslauncher.tv.HomeKeyService.instance?.closeMulti()
        }
    }
    if (none) { Slideshow(app); return }
    Crossfade(shot, animationSpec = tween(1400), label = "saverPhoto") { s ->
        Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
            if (s?.veil != null) {
                Image(s.veil, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
                Image(s.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else if (s != null) {
                val z = remember { Animatable(1f) }
                LaunchedEffect(Unit) { if (st.saverPhotoZoom) z.animateTo(1.08f, tween(st.saverPhotoSec * 1000 + 1600, easing = LinearEasing)) }
                Image(s.image, null, Modifier.fillMaxSize().graphicsLayer { scaleX = z.value; scaleY = z.value }, contentScale = ContentScale.Crop)
            }
        }
    }
}

/** The photo read at the screen's size (Dispatchers.IO); null when it can't be shown. */
private suspend fun ready(app: GlassApp, p: SaverPhoto, w: Int, h: Int): Shot? = runCatching {
    val r = coil3.SingletonImageLoader.get(app).execute(coil3.request.ImageRequest.Builder(app).data(p.url).size(w, h).scale(coil3.size.Scale.FILL)
        .memoryCachePolicy(coil3.request.CachePolicy.DISABLED).allowHardware(false).build())
    val b = (r as? coil3.request.SuccessResult)?.image?.toBitmap() ?: throw ((r as? coil3.request.ErrorResult)?.throwable ?: IllegalStateException("no picture"))
    val small = Bitmap.createScaledBitmap(b, 64, (64 * b.height / b.width.coerceAtLeast(1)).coerceIn(1, 160), true)
    val veil = if (SaverPhotoSource.showsWhole(b.width, b.height)) Bitmap.createScaledBitmap(small, 12, (12 * small.height / 64).coerceAtLeast(1), true) else null
    // (Into graphics memory here, not on the first frame that draws it.)
    Shot(p, (runCatching { b.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: b).asImageBitmap(), veil?.asImageBitmap(), small)
}.onFailure {
    if (it is kotlinx.coroutines.CancellationException) throw it
    Glog.w("Photo screensaver: a photo", it)
}.getOrNull()
