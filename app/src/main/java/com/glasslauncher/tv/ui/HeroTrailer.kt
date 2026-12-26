package com.glasslauncher.tv.ui

import android.annotation.SuppressLint
import android.graphics.Color as AColor
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.glasslauncher.tv.GlassApp
import com.glasslauncher.tv.data.HeroItem

/**
 * A title's trailers on YouTube (Cinemeta's trailerStreams and trailers), comma-separated in order, or null for none.
 * Blocking; kept a week.
 */
fun trailerOf(app: GlassApp, item: HeroItem): String? = runCatching {
    if (!item.id.matches(Regex("tt\\d{6,10}"))) return null
    val type = if (item.type.equals("movie", true)) "movie" else "series"
    val meta = app.http.json("https://v3-cinemeta.strem.io/meta/$type/${item.id}.json", 7L * 24 * 3600 * 1000).optJSONObject("meta") ?: return null
    val ids = LinkedHashSet<String>()
    meta.optJSONArray("trailerStreams")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.optString("ytId")?.let { ids += it } }
    meta.optJSONArray("trailers")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.optString("source")?.let { ids += it } }
    ids.filter { it.matches(Regex("[\\w-]{11}")) }.take(6).joinToString(",").ifBlank { null }
}.getOrNull()

/** Called from YouTube's page (the trailer playing, over or stopped, or one that won't play here), on the main thread. */
private class TrailerBridge(val onPlaying: () -> Unit, val onEnded: () -> Unit, val onProgress: (Float) -> Unit, val onFailed: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    /** How far through it is, 0 to 1, twice a second. */
    @JavascriptInterface fun progress(p: Float) { main.post { onProgress(p.coerceIn(0f, 1f)) } }
    @JavascriptInterface fun playing() { main.post(onPlaying) }
    @JavascriptInterface fun ended() { main.post(onEnded) }
    @JavascriptInterface fun failed() { main.post(onFailed) }
    /** What it plays (its size and quality), in the timing log (--ez timing true). */
    @JavascriptInterface fun quality(t: String) { if (com.glasslauncher.tv.data.Glog.timing) com.glasslauncher.tv.data.Glog.i("Trailer playing $t") }
}

/**
 * The quality to ask YouTube for, for a player [heightPx] tall on the screen (its real pixels): the smallest at least
 * half as tall again (a step up from just filling it), at most 1080p. YouTube would pick from the page's size in CSS
 * pixels, half the real ones on a TV, so a full-screen trailer came in well below the screen. Pure.
 */
internal fun youTubeQuality(heightPx: Int, smallTv: Boolean = false): String {
    val need = heightPx * 1.5f
    val q = listOf(240 to "small", 360 to "medium", 480 to "large", 720 to "hd720").firstOrNull { it.first >= need }?.second ?: "hd1080"
    // A TV with little memory (under 2.5 GB): 720p at most. A 1080p trailer's web view (about 200 MB) left a 1.8 GB TV
    // without memory, and Android closed Glassio with it.
    return if (smallTv && q == "hd1080") "hd720" else q
}

/** Under 2.5 GB of memory in all: trailers come at 720p (youTubeQuality). */
internal fun smallMemoryTv(ctx: android.content.Context): Boolean = runCatching {
    val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    mi.totalMem < 2_500L * 1024 * 1024
}.getOrDefault(false)

/** Everything of YouTube's over its video: hidden from the page's start, and again once it has loaded (it builds its head afresh). */
private const val HIDE_CSS = "*{visibility:hidden!important}video{visibility:visible!important}html,body{background:#000!important}"

/**
 * Watches YouTube's own player page once it's loaded: its video playing or over, an error screen (a trailer its owner
 * won't let play outside YouTube, or nothing playing in 20 s). Paused by anything but its end (the TV taking the video
 * away a moment, say) it's over too: never left on screen still, with YouTube's pause screen.
 */
private const val WATCH = """(function(){
var Q='%QUALITY%';
function ask(){var p=document.querySelector('#movie_player');if(p&&p.setPlaybackQualityRange){try{p.setPlaybackQualityRange(Q,Q)}catch(e){}}}
var s=document.createElement('style');s.textContent='$HIDE_CSS';document.head.appendChild(s);
var seen=false,done=false,n=0,V=null,vol=0,going=false;
function over(){if(!done){done=true;clearInterval(t);Glassio.ended()}}
function ramp(to,ms){if(!V||V.muted)return;clearInterval(vol);var from=V.volume,st=Date.now();vol=setInterval(function(){var k=Math.min(1,(Date.now()-st)/ms);V.volume=from+(to-from)*k;if(k>=1)clearInterval(vol)},40)}
window.glassioQuiet=function(){ramp(0,280)};
var t=setInterval(function(){n++;
 if(!s.isConnected)document.head.appendChild(s);
 if(document.querySelector('.ytp-error')){clearInterval(t);Glassio.failed();return}
 var v=document.querySelector('video');
 if(v&&!seen){seen=true;V=v;v.muted=true;if(!v.muted)v.volume=0;
  v.addEventListener('playing',function(){Glassio.playing();ask();if(!going)ramp(1,1200)});
  ask();
  setTimeout(function(){var p=document.querySelector('#movie_player');Glassio.quality(v.videoWidth+'x'+v.videoHeight+' ('+(p&&p.getPlaybackQuality?p.getPlaybackQuality():'?')+', asked '+Q+')')},6000);
  v.addEventListener('ended',over);
  v.addEventListener('pause',function(){setTimeout(function(){if(v.paused&&!v.ended)over()},1500)});
  if(!v.paused&&v.currentTime>0)Glassio.playing();
  v.play().catch(function(){});}
 if(v&&v.duration>0){Glassio.progress(v.currentTime/v.duration);if(!going&&v.duration-v.currentTime<1.8){going=true;ramp(0,1500)}}
 if(n>40&&!(v&&v.currentTime>0)){clearInterval(t);Glassio.failed()}
},500)})()"""

/**
 * Before YouTube's own scripts: no VP9 or AV1 (H.264 instead), as Realtek's TVs hand those to the web view as compressed
 * frames that crash its graphics driver (eglCreateImageKHR) within seconds; and everything of YouTube's over the video
 * hidden from the first moment (title, logo, play and pause symbols, More videos, the end screen), loading included.
 */
private const val H264 = """(function(){
var st=document.createElement('style');st.textContent='$HIDE_CSS';
(document.head||document.documentElement).appendChild(st);
var no=function(t){return /vp0?9|vp8|av01|av1/i.test(String(t))};
if(window.MediaSource){var s=MediaSource.isTypeSupported.bind(MediaSource);MediaSource.isTypeSupported=function(t){return no(t)?false:s(t)}}
var c=HTMLMediaElement.prototype.canPlayType;HTMLMediaElement.prototype.canPlayType=function(t){return no(t)?'':c.call(this,t)};
if(navigator.mediaCapabilities){var d=navigator.mediaCapabilities.decodingInfo.bind(navigator.mediaCapabilities);
 navigator.mediaCapabilities.decodingInfo=function(o){return o&&o.video&&no(o.video.contentType)?Promise.resolve({supported:false,smooth:false,powerEfficient:false}):d(o)}}
})()"""

/** Trailers can play here: without a script before YouTube's own (an older web view) they'd come as VP9 (above). */
val trailersPlay by lazy { runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false) }

/**
 * Keeps a TV whose graphics driver or web view can't take trailers working: armed while one is on screen. Glassio coming
 * back up still armed means it went down during one (a driver crash leaves nothing else to see); a web view renderer
 * that dies counts too. Two in a row, with Trailers on Auto: no more trailers on this TV. One that plays well clears it.
 */
object TrailerGuard {
    private fun sp(ctx: android.content.Context) = ctx.getSharedPreferences("glass_trailer", android.content.Context.MODE_PRIVATE)
    /** Once, as Glassio starts. */
    fun started(ctx: android.content.Context) {
        val p = sp(ctx)
        // Armed by this version: it went down during one. By another: an update took it down, no fault of the trailer's.
        if (p.getBoolean("armed", false)) p.edit().putBoolean("armed", false).putInt("fails", p.getInt("fails", 0) + (if (p.getInt("armedBy", 0) == com.glasslauncher.tv.BuildConfig.VERSION_CODE) 1 else 0)).apply()
    }
    fun arm(ctx: android.content.Context) { sp(ctx).edit().putBoolean("armed", true).putInt("armedBy", com.glasslauncher.tv.BuildConfig.VERSION_CODE).apply() }
    fun disarm(ctx: android.content.Context) { sp(ctx).edit().putBoolean("armed", false).apply() }
    fun failed(ctx: android.content.Context) { sp(ctx).let { it.edit().putBoolean("armed", false).putInt("fails", it.getInt("fails", 0) + 1).apply() } }
    fun playedWell(ctx: android.content.Context) { sp(ctx).edit().putInt("fails", 0).apply() }
    fun tripped(ctx: android.content.Context) = sp(ctx).getInt("fails", 0) >= 2
    /** Should trailers play? Settings › Home › Trailers: off, on (even after failures), or auto. */
    fun allowed(ctx: android.content.Context, mode: String): Boolean {
        if (mode == "off") return false
        // (Only the web engine needs WebView's support: asking it starts all of WebView, which took this TV 200 ms on the
        // screen's thread as Home first showed, for Glassio's own player, which doesn't use it.)
        if (!nativeTrailers(ctx) && !trailersPlay) return false
        if (mode == "on") return true
        val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        return !tripped(ctx) && !am.isLowRamDevice
    }
}

/** The web view with YouTube's page in it, [muted] or not, in the shape both players need. */
@SuppressLint("SetJavaScriptEnabled")
private fun trailerView(ctx: android.content.Context, ids: String, muted: Boolean, onPlaying: () -> Unit, onWaiting: () -> Unit, onEnded: () -> Unit,
                        onProgress: (Float) -> Unit = {}): WebView = WebView(ctx).apply {
    val list = ids.split(',')
    var at = 0
    val mute = if (muted) 1 else 0
    fun load() = loadUrl(
        "https://www.youtube.com/embed/${list[at]}?autoplay=1&mute=$mute&controls=0&disablekb=1&fs=0&iv_load_policy=3&modestbranding=1&rel=0&playsinline=1",
        mapOf("Referer" to "https://glassio.tv/"),
    )
    // The whole screen (wrapping its content, YouTube's page sizes its player to a height of 0).
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    setBackgroundColor(AColor.BLACK)
    isFocusable = false; isFocusableInTouchMode = false
    // The trailer's web view process may be closed on its own when the TV runs short of memory (it then just ends, see
    // onRenderProcessGone). Bound to Glassio's priority, as it was, Android closed Glassio with it: a crash to the eye.
    // (The web view raises it again while its video plays, so TrailerMemory stops it first when memory is critical.)
    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
    TrailerMemory.playing[this] = Runnable { onPause(); stopLoading(); loadUrl("about:blank"); onEnded() }
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.mediaPlaybackRequiresUserGesture = false
    webChromeClient = WebChromeClient()
    webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
            // Its quality asked for by the player's size on the screen (youTubeQuality), not the page's CSS one.
            val watch = WATCH.replace("%QUALITY%", youTubeQuality(view.height.takeIf { it > 0 } ?: view.resources.displayMetrics.heightPixels, smallMemoryTv(view.context)))
            if (url.contains("youtube.com/embed/")) view.evaluateJavascript(if (muted) watch else watch.replace("v.muted=true;", "v.muted=false;"), null)
        }
        // Its renderer gone (out of memory, a driver): this trailer is over, Glassio stays up. Unhandled, it takes the app down.
        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            TrailerGuard.failed(view.context)
            onEnded()
            return true
        }
    }
    WebViewCompat.addDocumentStartJavaScript(this, H264, setOf("https://www.youtube.com"))
    val played = Handler(Looper.getMainLooper())
    addJavascriptInterface(TrailerBridge({
        onPlaying()
        // Half a minute on screen without trouble: this TV takes trailers.
        played.removeCallbacksAndMessages(null)
        played.postDelayed({ TrailerGuard.playedWell(context) }, 30_000)
    }, onEnded, onProgress) {
        at++
        // The next one: the picture back over it while it loads (YouTube's loading screen never shows).
        if (at < list.size) { onWaiting(); load() } else onEnded()
    }, "Glassio")
    TrailerGuard.arm(context)
    load()
}

/** Glassio's own player (the default), or YouTube's page in a web view (Settings › Home › Trailer player). */
private fun nativeTrailers(ctx: android.content.Context): Boolean =
    (ctx.applicationContext as? GlassApp)?.settings?.trailerEngine != "web"

/** A trailer's view as the setting has it: Glassio's player ([texture]: one that fades with its window) or the web view. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun trailerViewOf(ctx: android.content.Context, ids: String, muted: Boolean, texture: Boolean, onPlaying: () -> Unit, onWaiting: () -> Unit,
                          onEnded: () -> Unit, onProgress: (Float) -> Unit = {}): android.view.View =
    if (nativeTrailers(ctx)) NativeTrailer(ctx, ids, muted, texture, onPlaying, onWaiting, onEnded, onProgress)
    else trailerView(ctx, ids, muted, onPlaying, onWaiting, onEnded, onProgress)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun releaseAny(v: android.view.View) {
    when (v) {
        is NativeTrailer -> v.release()
        is WebView -> releaseTrailer(v)
    }
}

private fun releaseTrailer(v: WebView) {
    TrailerMemory.playing.remove(v)
    TrailerGuard.disarm(v.context)
    // Its sound fades away (a quarter of a second) rather than cutting off, then it goes.
    runCatching { v.evaluateJavascript("window.glassioQuiet&&glassioQuiet()", null) }
    Handler(Looper.getMainLooper()).postDelayed({ runCatching { v.stopLoading(); v.loadUrl("about:blank"); v.destroy() } }, 300)
}

/** A trailer full screen with its sound (a title page's Trailer). Back, or its end, closes it. */
@Composable
fun TrailerPlayer(ids: String, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler { onClose() }
    AndroidView(
        factory = { ctx ->
            var played = false
            trailerViewOf(ctx, ids, muted = false, texture = false, onPlaying = { played = true }, onWaiting = {}, onEnded = {
                // None of its trailers would play (their owners keep them on YouTube, say): say so, not just back again.
                if (!played) toast(ctx, "This trailer won't play on the TV")
                onClose()
            })
        },
        onRelease = { releaseAny(it) },
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * A trailer in an opened poster card's picture (Settings › Home › Trailer in the open card): muted, in a small window of
 * its own laid over the picture ([modifier]'s place), [insetPx] inside it (the card's focus outline stays seen), its fade
 * into [fadeColor] at the bottom; it fades in once it plays.
 *
 * Its own plain window, not part of the page: there, through the card's rounded clip and layers, the web view drew every
 * video frame itself and the whole home screen with it (a TV managed 9 to 17 frames a second of a 24 one, and dropped a
 * fifth). In a rectangle of its own, unclipped, the TV's video hardware shows it (the web view's overlay): every frame,
 * nothing redrawn. Its corners are square for that: a rounded clip puts it back on the slow path.
 */
@Composable
fun CardTrailer(ids: String, modifier: Modifier, insetPx: Int, fadeColor: Int, onPlaying: () -> Unit, onEnded: () -> Unit,
    /** Follow the TV's animation speed for its fade (HomeMotion), not its own 300 ms. */
    followTv: Boolean = false,
    /** With sound (the wide card, Settings › Home › Trailer sound in the card), else muted. */
    muted: Boolean = true,
    /** It fills the whole card (the wide card): inside the outline at the bottom too. */
    full: Boolean = false) {
    val host = androidx.compose.ui.platform.LocalView.current
    val playing = androidx.compose.runtime.rememberUpdatedState(onPlaying)
    val ended = androidx.compose.runtime.rememberUpdatedState(onEnded)
    key(ids, muted) {
        val w = androidx.compose.runtime.remember { CardTrailerWindow(host, ids, insetPx, fadeColor, { playing.value() }, { ended.value() }, followTv, muted, full) }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { w.close() } }
        Box(modifier.onGloballyPositioned { w.place(it.boundsInRoot()) })
    }
}

/** The card trailer's window: the web view, the fade at its bottom, at the card picture's place. */
private class CardTrailerWindow(private val host: android.view.View, ids: String, private val inset: Int, fadeColor: Int,
    onPlaying: () -> Unit, onEnded: () -> Unit, followTv: Boolean, muted: Boolean, private val full: Boolean) {
    private val ctx = host.context
    // Unseen until it plays (the web view is black while it loads), then faded in.
    private val frame = android.widget.FrameLayout(ctx).apply { alpha = 0f }
    private val web = trailerViewOf(ctx, ids, muted = muted, texture = true, onPlaying = {
        // The picture (its title logo with it) gives way to the video in 300 ms, as on the streaming apps.
        frame.animate().alpha(1f).setDuration(if (followTv) 300 else ownViewDuration(300, tvAnimationScale(ctx))).start()
        onPlaying()
    }, onWaiting = {}, onEnded = onEnded)
    private val popup: android.widget.PopupWindow
    private var closed = false

    init {
        val match = android.widget.FrameLayout.LayoutParams.MATCH_PARENT
        frame.addView(web, android.widget.FrameLayout.LayoutParams(match, match))
        // The picture's own fade into the card below it, over the video as over the picture.
        frame.addView(android.view.View(ctx).apply {
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0, 0, fadeColor))
        }, android.widget.FrameLayout.LayoutParams(match, match))
        popup = android.widget.PopupWindow(frame, 1, 1, false).apply {
            isTouchable = false; isFocusable = false; isOutsideTouchable = false
            isClippingEnabled = false; animationStyle = 0
            setBackgroundDrawable(null)
        }
    }

    fun place(r: androidx.compose.ui.geometry.Rect) {
        if (closed || r.width < 2 || r.height < 2 || !host.isAttachedToWindow) return
        val loc = IntArray(2).also { host.getLocationOnScreen(it) }
        // Inside the card's outline at the top and sides; its bottom meets the details.
        val x = loc[0] + r.left.toInt() + inset; val y = loc[1] + r.top.toInt() + inset
        val w = r.width.toInt() - 2 * inset; val h = r.height.toInt() - (if (full) 2 else 1) * inset
        if (!popup.isShowing) {
            popup.width = w; popup.height = h
            popup.showAtLocation(host, android.view.Gravity.TOP or android.view.Gravity.START, x, y)
        } else popup.update(x, y, w, h)
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { popup.dismiss() }
        releaseAny(web)
    }
}

/**
 * The trailer behind the big picture: YouTube's player page loaded as it is, muted and without its overlays, under the
 * same shades as the backdrops so the text stays readable. Drawn under the page's picture, which fades away once it
 * plays ([shown], 0 to 1): the video is the TV's own video plane, under the app, seen through the web view's hole (made
 * see-through any other way, the web view draws it itself, through the graphics driver that fails). [ids]: the
 * title's trailers in turn (one that won't play here, the next); [onPlaying] once it really plays, [onWaiting] while
 * the next loads; [onEnded] when it's over, stopped, or none plays.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HeroTrailer(ids: String, shown: () -> Float, onPlaying: () -> Unit, onWaiting: () -> Unit,
                muted: Boolean = true, shade: () -> Float = { 1f }, onProgress: (Float) -> Unit = {}, onEnded: () -> Unit) {
    key(ids, muted) {
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx -> trailerViewOf(ctx, ids, muted, false, onPlaying, onWaiting, onEnded, onProgress) },
                onRelease = { releaseAny(it) },
                modifier = Modifier.fillMaxSize(),
            )
            // The backdrops' own shades (baked into them, so gone as they fade): dark at the left (the text) and the bottom.
            // (Cinematic: they go with the page, so the trailer has the screen to itself.)
            // (Stretched masks, not live gradients: a TV's graphics chip pays a picture copy, not a gradient per pixel.)
            Box(Modifier.fillMaxSize()
                .stretchedShade(true, listOf(0f to 0.78f, 0.45f to 0.25f, 0.7f to 0f, 1f to 0f), { Color.Black }, { shown() * shade() })
                .stretchedShade(false, listOf(0f to 0f, 0.55f to 0f, 1f to 0.7f), { Color.Black }, { shown() * shade() }))
        }
    }
}

/**
 * Over a cinematic trailer, as the streaming apps show it: a thin line along the bottom for how far through it is, and
 * a round sound symbol at the bottom right (it plays with sound). [alpha]: shown with the cinematic view.
 */
@Composable
fun CinematicChrome(progress: () -> Float, alpha: () -> Float, s: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().graphicsLayer { this.alpha = alpha() }) {
        Box(Modifier.align(Alignment.BottomEnd).padding(end = (EDGE * s * 0.7f).dp, bottom = (24 * s).dp).size((22 * s).dp)
            .clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size((11 * s).dp)) {
                val w = size.width; val h = size.height
                val body = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, h * 0.36f); lineTo(w * 0.22f, h * 0.36f); lineTo(w * 0.5f, h * 0.12f)
                    lineTo(w * 0.5f, h * 0.88f); lineTo(w * 0.22f, h * 0.64f); lineTo(0f, h * 0.64f); close()
                }
                drawPath(body, Color.White)
                val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.08f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawArc(Color.White, -45f, 90f, false, topLeft = androidx.compose.ui.geometry.Offset(w * 0.38f, h * 0.3f), size = androidx.compose.ui.geometry.Size(w * 0.4f, h * 0.4f), style = stroke)
                drawArc(Color.White, -45f, 90f, false, topLeft = androidx.compose.ui.geometry.Offset(w * 0.3f, h * 0.12f), size = androidx.compose.ui.geometry.Size(w * 0.76f, h * 0.76f), style = stroke)
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height((1.6f * s).dp).background(Color.White.copy(alpha = 0.18f)))
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height((1.6f * s).dp).graphicsLayer {
            scaleX = progress().coerceIn(0f, 1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
        }.background(Color.White.copy(alpha = 0.75f)))
    }
}

/**
 * The trailers on screen, each with how to end it. A small TV (1.8 GB) ran out of memory with a trailer playing, and
 * Android closed Glassio with it (a crash to the eye). When Android says memory is critical (GlassApp.onTrimMemory), the
 * trailers end first: about 200 MB back, the picture again where the trailer was, Glassio still up. They end too as
 * something else opens over the page (MainActivity.onPause): on they played, with sound, under a film.
 */
object TrailerMemory {
    /** Each trailer's view (web view or Glassio's player), with how to end it (taken out as it's released). Main thread only. */
    val playing = java.util.WeakHashMap<Any, Runnable>()

    /** Ends every trailer playing; true when there was one. On the main thread. */
    fun endAll(): Boolean {
        if (playing.isEmpty()) return false
        val all = playing.values.toList()
        playing.clear()
        all.forEach { runCatching { it.run() } }
        return true
    }
}
